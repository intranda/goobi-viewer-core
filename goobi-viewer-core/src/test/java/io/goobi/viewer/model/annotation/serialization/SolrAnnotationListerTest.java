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
package io.goobi.viewer.model.annotation.serialization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.SolrTools;

class SolrAnnotationListerTest extends AbstractTest {

    private SolrSearchIndex index;
    private AnnotationConverter converter;
    private SolrAnnotationLister<Comment> comments;
    private SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotations;
    private SolrDocumentList results;

    @BeforeEach
    void setUpLister() throws Exception {
        index = mock(SolrSearchIndex.class);
        converter = new AnnotationConverter(new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl()));
        comments = new SolrAnnotationLister<>(index, converter, Comment.class, SolrAnnotationLister.commentsQuery(), false);
        campaignAnnotations =
                new SolrAnnotationLister<>(index, converter, CrowdsourcingAnnotation.class, SolrAnnotationLister.campaignAnnotationsQuery(), false);
        results = new SolrDocumentList();
        QueryResponse response = mock(QueryResponse.class);
        when(response.getResults()).thenReturn(results);
        when(index.search(anyString(), anyInt(), anyInt(), any(), any(), anyList(), any(), any())).thenReturn(response);
    }

    private String capturedQuery() throws Exception {
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(index).search(query.capture(), anyInt(), anyInt(), any(), any(), anyList(), any(), any());
        return query.getValue();
    }

    private static Question question(long campaignId, long questionId) {
        Campaign campaign = new Campaign(Locale.ENGLISH);
        campaign.setId(campaignId);
        Question question = new Question(campaign);
        question.setId(questionId);
        return question;
    }

    private SolrDocument commentDoc(String text) throws Exception {
        Comment comment = new Comment();
        comment.setAnnotationId("c-" + text.replace(' ', '-'));
        comment.setText(text);
        comment.setTarget(DataManager.getInstance().getConfiguration().getRestApiUrl() + "records/PPN1/pages/2/canvas/");
        comment.setTargetPI("PPN1");
        comment.setTargetPageOrder(2);
        comment.setPublicationStatus(PublicationStatus.PUBLISHED);
        SolrDocument doc = new SolrDocument();
        doc.setField(AnnotationIndexFields.ANNOTATION_JSON, converter.getMapper().writeValueAsString(converter.getAsWebAnnotation(comment)));
        doc.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        doc.setField(AnnotationIndexFields.ORDER, 2);
        return doc;
    }

    /**
     * @verifies query generator pi and order
     */
    @Test
    void comments_getAnnotationsForTarget_shouldQueryGeneratorPiAndOrder() throws Exception {
        comments.getAnnotationsForTarget("PPN1", 2);
        String query = capturedQuery();
        assertTrue(query.contains("+DOCTYPE:ANNOTATION"), query);
        assertTrue(query.contains("ANNOTATION_GENERATOR:\"https://goobi.io/ns/annotation/generator/comments\""), query);
        assertTrue(query.contains("PI_TOPSTRUCT:\"PPN1\""), query);
        assertTrue(query.contains("ORDER:2"), query);
    }

    /**
     * @verifies query missing order for null page
     */
    @Test
    void getAnnotationsForTarget_shouldQueryMissingOrderForNullPage() throws Exception {
        comments.getAnnotationsForTarget("PPN1", null);
        String query = capturedQuery();
        assertTrue(query.contains("-ORDER:[* TO *]"), query);
    }

    /**
     * @verifies add status clause
     */
    @Test
    void publishedOnly_shouldAddStatusClause() throws Exception {
        comments.getAnnotationsForWork("PPN1");
        comments.publishedOnly().getAnnotationsForWork("PPN1");

        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(index, times(2)).search(query.capture(), anyInt(), anyInt(), any(), any(), anyList(), any(), any());
        assertFalse(query.getAllValues().get(0).contains(AnnotationIndexFields.ANNOTATION_STATUS), query.getAllValues().get(0));
        assertTrue(query.getAllValues().get(1).contains("+ANNOTATION_STATUS:PUBLISHED"), query.getAllValues().get(1));
    }

    /**
     * @verifies or combined filter keys
     */
    @Test
    void getAnnotations_shouldOrCombinedFilterKeys() throws Exception {
        campaignAnnotations.getAnnotations(0, 10, null, false, Map.of("targetPI_body", "x"), null);
        String query = capturedQuery();
        assertTrue(query.contains("+(PI_TOPSTRUCT:*x* ANNOTATION_TEXT:(x))"), query);
    }

    /**
     * @verifies combine several filters with and and map null values to missing fields
     */
    @Test
    void getAnnotations_shouldAndSeveralFiltersAndMapNullToMissingField() throws Exception {
        campaignAnnotations.getAnnotations(0, 10, null, false, Map.of("motivation", "NULL", "creatorId", "7"), java.util.Set.of("PPN1"));
        String query = capturedQuery();
        assertTrue(query.contains("-ANNOTATION_MOTIVATION:[* TO *]"), query);
        assertTrue(query.contains("+(ANNOTATION_CREATOR:\"" + DataManager.getInstance().getConfiguration().getRestApiUrl() + "users/7\")"),
                query);
        assertFalse(query.contains("PI_TOPSTRUCT:(\"PPN1\")"), query);
        assertEquals(List.of("{!terms f=PI_TOPSTRUCT}PPN1"), capturedFilterQueries());
    }

    @SuppressWarnings("unchecked")
    private List<String> capturedFilterQueries() throws Exception {
        ArgumentCaptor<List<String>> fqs = ArgumentCaptor.forClass(List.class);
        verify(index).search(anyString(), anyInt(), anyInt(), any(), any(), anyList(), fqs.capture(), any());
        return fqs.getValue();
    }

    /**
     * @verifies use terms filter query for many target pis
     */
    @Test
    void getAnnotations_shouldUseTermsFilterQueryForManyTargetPis() throws Exception {
        Set<String> pis = new LinkedHashSet<>();
        for (int i = 0; i < 2000; i++) {
            pis.add("PPN" + i);
        }
        comments.getAnnotations(0, 10, null, false, null, pis);
        String query = capturedQuery();
        assertFalse(query.contains("PPN1999"), query);
        List<String> fqs = capturedFilterQueries();
        assertEquals(1, fqs.size());
        assertTrue(fqs.get(0).startsWith("{!terms f=PI_TOPSTRUCT}PPN0,PPN1,"), fqs.get(0));
        assertTrue(fqs.get(0).endsWith(",PPN1999"), fqs.get(0));
        assertFalse(fqs.get(0).contains("\""), "no OR clauses expected");
        assertEquals(fqs.get(0), SolrTools.cleanUpQuery(fqs.get(0)), "filter query must survive cleanUpQuery");
    }

    /**
     * @verifies use terms filter query for counting
     */
    @Test
    void getAnnotationCount_shouldUseTermsFilterQuery() throws Exception {
        comments.getAnnotationCount(null, null, Set.of("PPN1"));
        assertEquals(List.of("{!terms f=PI_TOPSTRUCT}PPN1"), capturedFilterQueries());
    }

    /**
     * @verifies match pis containing commas separately
     */
    @Test
    void targetPIsFilterQueries_shouldMatchPisContainingCommasSeparately() {
        List<String> plain = new ArrayList<>(List.of("A,B"));
        assertEquals(List.of("PI_TOPSTRUCT:(\"A,B\")"), SolrAnnotationLister.targetPIsFilterQueries(plain));
        List<String> mixed = new ArrayList<>(List.of("PPN1", "A,B", "PPN2"));
        assertEquals(List.of("PI_TOPSTRUCT:(\"A,B\") OR _query_:\"{!terms f=PI_TOPSTRUCT}PPN1,PPN2\""),
                SolrAnnotationLister.targetPIsFilterQueries(mixed));
        assertTrue(SolrAnnotationLister.targetPIsFilterQueries(null).isEmpty());
    }

    /**
     * @verifies throw index errors
     */
    @Test
    void getAllAnnotationsForUserStrict_shouldThrowIndexErrors() throws Exception {
        when(index.search(anyString(), anyInt(), anyInt(), any(), any(), anyList(), any(), any()))
                .thenThrow(new IndexUnreachableException("down"));
        assertThrows(IndexUnreachableException.class, () -> comments.getAllAnnotationsForUserStrict(7L));
        assertTrue(comments.getAnnotationsForUser(7L, null, null, false).isEmpty());
    }

    /**
     * @verifies map campaign id to question uris
     */
    @Test
    void getAnnotations_shouldMapCampaignIdToQuestionUris() throws Exception {
        Campaign campaign = new Campaign(Locale.ENGLISH);
        campaign.setId(5L);
        Question q1 = new Question(campaign);
        q1.setId(11L);
        Question q2 = new Question(campaign);
        q2.setId(12L);
        campaign.setQuestions(new ArrayList<>(List.of(q1, q2)));
        IDAO dao = mock(IDAO.class);
        when(dao.getCampaign(5L)).thenReturn(campaign);

        campaignAnnotations.withDao(dao).getAnnotations(0, 10, null, false, Map.of("generatorId", "5"), null);

        String query = capturedQuery();
        assertTrue(query.contains("ANNOTATION_GENERATOR:(\"" + q1.getIdAsURI() + "\" \"" + q2.getIdAsURI() + "\")"), query);
    }

    /**
     * @verifies return empty for campaign without questions
     */
    @Test
    void getAnnotationsForCampaignAndWork_shouldReturnEmptyForCampaignWithoutQuestions() throws Exception {
        Campaign campaign = new Campaign(Locale.ENGLISH);
        campaign.setId(5L);
        assertEquals(List.of(), campaignAnnotations.getAnnotationsForCampaignAndWork(campaign, "PPN1"));
        verifyNoInteractions(index);
    }

    /**
     * @verifies query question uris of campaign
     */
    @Test
    void getAnnotationsForCampaignAndTarget_shouldQueryQuestionUris() throws Exception {
        Question q = question(5, 11);
        q.getOwner().setQuestions(new ArrayList<>(List.of(q)));
        campaignAnnotations.getAnnotationsForCampaignAndTarget(q.getOwner(), "PPN1", 3);
        String query = capturedQuery();
        assertTrue(query.contains("+ANNOTATION_GENERATOR:(\"" + q.getIdAsURI() + "\")"), query);
        assertTrue(query.contains("+ORDER:3"), query);
    }

    /**
     * @verifies deserialize annotation json
     */
    @Test
    void shouldDeserializeAnnotationJson() throws Exception {
        results.add(commentDoc("Hallo Welt"));

        List<Comment> list = comments.getAnnotationsForWork("PPN1");

        assertEquals(1, list.size());
        Comment comment = list.get(0);
        assertEquals("PPN1", comment.getTargetPI());
        assertEquals(Integer.valueOf(2), comment.getTargetPageOrder());
        assertEquals("Hallo Welt", comment.getText());
        assertEquals("c-Hallo-Welt", comment.getAnnotationId());
    }

    /**
     * @verifies skip unreadable json
     */
    @Test
    void shouldSkipUnreadableJson() throws Exception {
        SolrDocument broken = new SolrDocument();
        broken.setField(AnnotationIndexFields.ANNOTATION_JSON, "{not json");
        broken.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        results.add(broken);
        results.add(commentDoc("ok"));

        assertEquals(1, comments.getAnnotationsForWork("PPN1").size());
        // a comment is not a campaign annotation
        assertEquals(0, campaignAnnotations.getAnnotationsForWork("PPN1").size());
    }

    /**
     * @verifies query annotation id
     */
    @Test
    void getAnnotation_shouldQueryAnnotationId() throws Exception {
        results.add(commentDoc("x"));
        Optional<Comment> comment = comments.getAnnotation("c-x");
        assertTrue(comment.isPresent());
        assertTrue(capturedQuery().contains("+ANNOTATION_ID:\"c-x\""));
    }

    /**
     * @verifies map sort fields
     */
    @Test
    void getAnnotationsForUser_shouldMapSortFieldAndCreator() throws Exception {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StringPair>> sort = ArgumentCaptor.forClass(List.class);
        comments.getAnnotationsForUser(3L, 5, "dateModified", true);
        verify(index).search(anyString(), eq(0), eq(5), sort.capture(), any(), anyList(), any(), any());
        assertEquals("DATEUPDATED", sort.getValue().get(0).getOne());
        assertEquals("desc", sort.getValue().get(0).getTwo());
        assertTrue(capturedQuery().contains("ANNOTATION_CREATOR:\"" + DataManager.getInstance().getConfiguration().getRestApiUrl() + "users/3\""));
    }

    /**
     * @verifies map annotationId sort field
     */
    @Test
    void getAnnotationsForUser_shouldMapAnnotationIdSortField() throws Exception {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StringPair>> sort = ArgumentCaptor.forClass(List.class);
        comments.getAnnotationsForUser(3L, 5, "annotationId", false);
        verify(index).search(anyString(), eq(0), eq(5), sort.capture(), any(), anyList(), any(), any());
        assertEquals(AnnotationIndexFields.ANNOTATION_ID, sort.getValue().get(0).getOne());
        assertEquals("asc", sort.getValue().get(0).getTwo());
    }
}
