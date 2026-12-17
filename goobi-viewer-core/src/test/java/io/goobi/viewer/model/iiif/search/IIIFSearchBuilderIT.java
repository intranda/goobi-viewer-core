/*
 * This file is part of the Goobi viewer - a content presentation and management
 * application for digitized objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation; either version 2 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.model.iiif.search;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import de.intranda.api.annotation.IAnnotation;
import de.intranda.api.annotation.wa.Motivation;
import de.intranda.api.iiif.search.AutoSuggestResult;
import de.intranda.api.iiif.search.SearchResult;
import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import io.goobi.viewer.model.security.IPrivilegeHolder;

class IIIFSearchBuilderIT extends AbstractDatabaseAndSolrEnabledTest {

    /** Open-access record with ALTO files on disk and fulltext pages in the test Solr. */
    private static final String PI_WITH_ALTO = "PPN648829383";
    private static final String QUERY = "der";
    private static final String METADATA_FIELDS = "webapi.iiif.metadataFields.field";

    private final ApiUrls urls = new ApiUrls("");

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractDatabaseAndSolrEnabledTest.setUpClass();
    }

    /**
     * @verifies not return fulltext hits when view fulltext access is denied
     */
    @Test
    void build_shouldNotReturnFulltextHitsWhenViewFulltextAccessDenied() throws Exception {
        // Baseline: with access granted the record must actually yield fulltext hits,
        // otherwise the security assertion below would be vacuous. Restricting the
        // motivation to painting isolates the fulltext branch (no metadata/comment hits).
        SearchResult granted = new IIIFSearchBuilder(urls, QUERY, PI_WITH_ALTO, null).setMotivation(Motivation.PAINTING).build();
        Assumptions.assumeTrue(granted.getResources() != null && !granted.getResources().isEmpty(),
                "Skipping: no fulltext search hits for " + PI_WITH_ALTO + " in the test Solr");

        // With VIEW_FULLTEXT denied the same search must not leak any fulltext annotation.
        try (MockedStatic<AccessConditionUtils> access =
                Mockito.mockStatic(AccessConditionUtils.class, invocation -> invocation.callRealMethod())) {
            access.when(() -> AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(
                    eq(PI_WITH_ALTO), isNull(), eq(IPrivilegeHolder.PRIV_VIEW_FULLTEXT), any()))
                    .thenReturn(AccessPermission.denied());

            SearchResult denied = new IIIFSearchBuilder(urls, QUERY, PI_WITH_ALTO, null).setMotivation(Motivation.PAINTING).build();
            Assertions.assertTrue(denied.getResources() == null || denied.getResources().isEmpty(),
                    "Fulltext search must not return hits when VIEW_FULLTEXT is denied");
        }
    }

    private static Comment comment(String pi, String id, String text, PublicationStatus status) {
        Comment comment = new Comment();
        comment.setAnnotationId(id);
        comment.setTargetPI(pi);
        comment.setTargetPageOrder(1);
        comment.setText(text);
        comment.setPublicationStatus(status);
        return comment;
    }

    /**
     * @see IIIFSearchBuilder#build()
     * @verifies only find published comments
     */
    @Test
    void build_shouldOnlyFindPublishedComments() throws Exception {
        String pi = "PI_WITHOUT_INDEX_DOCS";
        @SuppressWarnings("unchecked")
        SolrAnnotationLister<Comment> lister = mock(SolrAnnotationLister.class);
        @SuppressWarnings("unchecked")
        SolrAnnotationLister<Comment> published = mock(SolrAnnotationLister.class);
        when(lister.publishedOnly()).thenReturn(published);
        Comment pub = comment(pi, "c1", "hello published world", PublicationStatus.PUBLISHED);
        Comment review = comment(pi, "c2", "hello review world", PublicationStatus.REVIEW);
        // the unrestricted lister would also return the comment in review
        when(lister.getAnnotationsForWork(pi)).thenReturn(List.of(pub, review));
        when(published.getAnnotationsForWork(pi)).thenReturn(List.of(pub));

        IIIFSearchBuilder builder = new IIIFSearchBuilder(urls, "hello", pi, null).setMotivation(Motivation.DESCRIBING);
        builder.setCommentLister(lister);
        SearchResult result = builder.build();

        List<String> ids = result.getResources().stream().map(IAnnotation::getId).map(Object::toString).toList();
        Assertions.assertEquals(1, ids.size(), "Expected exactly one comment hit, got " + ids);
        Assertions.assertTrue(ids.get(0).contains("/annotations/comment/c1/"), ids.get(0));
    }

    /**
     * @see IIIFSearchBuilder#build()
     * @verifies not return hits outside annotation blocks in annotation scope
     */
    @Test
    void build_shouldNotReturnHitsOutsideAnnotationBlocksInAnnotationScope() throws Exception {
        // Baseline: the record's printed text must match, otherwise the scoped assertion below would be vacuous
        SearchResult unscoped = new IIIFSearchBuilder(urls, QUERY, PI_WITH_ALTO, null).setMotivation(Motivation.PAINTING).build();
        Assumptions.assumeTrue(unscoped.getResources() != null && !unscoped.getResources().isEmpty(),
                "Skipping: no fulltext search hits for " + PI_WITH_ALTO + " in the test Solr");

        // The record's ALTO has no annotation-tagged blocks, so nothing may match in annotation scope
        SearchResult scoped = new IIIFSearchBuilder(urls, QUERY, PI_WITH_ALTO, null).setScope(IIIFSearchBuilder.SCOPE_ANNOTATIONS).build();
        Assertions.assertTrue(scoped.getResources() == null || scoped.getResources().isEmpty(),
                "Annotation-scoped search must not return hits from printed text");
        // Paging links must keep the scope
        Assertions.assertTrue(String.valueOf(scoped.getWithin().getFirst()).contains("scope=" + IIIFSearchBuilder.SCOPE_ANNOTATIONS));
    }

    private int metadataHits(String query) throws Exception {
        SearchResult result = new IIIFSearchBuilder(urls, query, IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER, null)
                .setMotivation(Motivation.DESCRIBING)
                .build();
        return result.getResources() == null ? 0 : result.getResources().size();
    }

    /**
     * @see IIIFSearchBuilder#build()
     * @verifies not find metadata through query syntax in the words
     */
    @Test
    void build_shouldNotFindMetadataThroughQuerySyntaxInTheWords() throws Exception {
        Configuration configuration = DataManager.getInstance().getConfiguration();
        List<String> originalFields = configuration.getIIIFMetadataFields();
        configuration.overrideValue(METADATA_FIELDS, List.of("MD_TITLE"));
        try {
            String probe = "Beispielhafte AND _query_:\"{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:%s\"";
            Assertions.assertEquals(0, metadataHits(probe.formatted("Siegel")));
            Assertions.assertEquals(0, metadataHits(probe.formatted("Quatschwortxyz")));
            Assertions.assertTrue(metadataHits("Beispielhafte") > 0);
        } finally {
            configuration.overrideValue(METADATA_FIELDS, originalFields);
        }
    }

    /**
     * @see IIIFSearchBuilder#buildAutoSuggest()
     * @verifies treat query syntax in the words of annotation suggestions as values
     */
    @Test
    void buildAutoSuggest_shouldTreatQuerySyntaxInTheWordsOfAnnotationSuggestionsAsValues() throws Exception {
        // Sent as a query of its own, the words would make the index read a nested query field
        String probe = "_query_:Siegel";
        AutoSuggestResult result = Assertions.assertDoesNotThrow(
                () -> new IIIFSearchBuilder(urls, probe, IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER, null).setMotivation(Motivation.DESCRIBING)
                        .buildAutoSuggest());
        Assertions.assertTrue(result.getTerms().stream().noneMatch(term -> String.valueOf(term.getMatch()).contains("Siegel")),
                String.valueOf(result.getTerms()));
    }
}
