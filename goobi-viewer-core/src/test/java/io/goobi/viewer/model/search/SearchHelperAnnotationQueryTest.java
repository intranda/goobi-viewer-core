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
package io.goobi.viewer.model.search;

import static org.mockito.Mockito.mock;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Tests for annotation related search query parts that need no Solr index.
 */
class SearchHelperAnnotationQueryTest extends AbstractTest {

    private static final String FILTER = " -(DOCTYPE:ANNOTATION -ANNOTATION_STATUS:PUBLISHED)";

    /**
     * Provides an empty licence type list, so that the access condition of requests is computed without a database.
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        DataManager.getInstance().injectDao(mock(IDAO.class));
        DataManager.getInstance().getLicenseTypeCache().invalidate();
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    /**
     * @verifies apply status filter inside join
     * @see SearchHelper#buildFinalQuery(String, boolean, jakarta.servlet.http.HttpServletRequest, SearchAggregationType)
     */
    @Test
    void buildFinalQuery_shouldApplyStatusFilterInsideJoinWithoutBoosting() {
        String finalQuery = SearchHelper.buildFinalQuery("DEFAULT:*", false, null, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        Assertions.assertTrue(finalQuery.startsWith(SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:*)" + FILTER + ")"), finalQuery);
    }

    /**
     * @verifies apply status filter inside join
     * @see SearchHelper#buildFinalQuery(String, boolean, jakarta.servlet.http.HttpServletRequest, SearchAggregationType)
     */
    @Test
    void buildFinalQuery_shouldApplyStatusFilterInsideEmbeddedJoinWhenBoosting() {
        String finalQuery = SearchHelper.buildFinalQuery("DEFAULT:*", true, null, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        String embedded = "_query_:\"" + SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:*)" + FILTER + ")";
        Assertions.assertTrue(finalQuery.startsWith("+(" + embedded), finalQuery);
    }

    /**
     * @verifies add annotation status filter
     * @see SearchHelper#getAllSuffixes(jakarta.servlet.http.HttpServletRequest, boolean, boolean, boolean, String)
     */
    @Test
    void getAllSuffixes_shouldStartWithAnnotationStatusFilter() {
        Assertions.assertTrue(SearchHelper.getAllSuffixes(null, false, false, false, IPrivilegeHolder.PRIV_LIST).startsWith(FILTER));
        Assertions.assertTrue(SearchHelper.getAllSuffixes(null, true, true, true, IPrivilegeHolder.PRIV_LIST).startsWith(FILTER));
    }

    /**
     * @verifies set or mode for annotation text
     * @see SearchHelper#generateAdvancedExpandQuery(SearchQueryGroup, boolean)
     */
    @Test
    void generateAdvancedExpandQuery_shouldUseOrModeForAnnotationText() {
        SearchQueryGroup group = new SearchQueryGroup(List.of(), null);
        group.getQueryItems().clear();
        SearchQueryItem item1 = new SearchQueryItem();
        item1.setOperator(SearchItemOperator.AND);
        item1.setField(SolrConstants.ANNOTATION_TEXT);
        item1.setValue("foo");
        SearchQueryItem item2 = new SearchQueryItem();
        item2.setOperator(SearchItemOperator.AND);
        item2.setField("MD_FIELD");
        item2.setValue("bar");
        group.getQueryItems().add(item1);
        group.getQueryItems().add(item2);

        String result = SearchHelper.generateAdvancedExpandQuery(group, false);
        Assertions.assertEquals(" +((ANNOTATION_TEXT:(foo)) (MD_FIELD:(bar)))", result);
    }

    /**
     * @verifies lowercase annotation text value
     * @see SearchQueryItem#generateQuery(Set, boolean, boolean)
     */
    @Test
    void generateQuery_shouldLowercaseAnnotationTextValue() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.ANNOTATION_TEXT);
        item.setValue("FooBar");
        Assertions.assertTrue(item.generateQuery(new HashSet<>(), false, false).contains("ANNOTATION_TEXT:(foobar)"));
    }

    /**
     * @verifies return true for annotation text
     * @see SearchHelper#hasTextSearchTerm(Map)
     */
    @Test
    void hasTextSearchTerm_shouldReturnTrueForAnnotationText() {
        Assertions.assertTrue(SearchHelper.hasTextSearchTerm(Map.of(SolrConstants.ANNOTATION_TEXT, Set.of("foo"))));
    }

    /**
     * @verifies add annotation text for all fields
     * @see SearchHelper#getExpandQueryFieldList(int, SearchFilter, SearchQueryGroup, List)
     */
    @Test
    void getExpandQueryFieldList_shouldAddAnnotationTextForAllFilter() {
        List<String> fields = SearchHelper.getExpandQueryFieldList(SearchHelper.SEARCH_TYPE_REGULAR, SearchHelper.SEARCH_FILTER_ALL, null, null);
        Assertions.assertTrue(fields.contains(SolrConstants.ANNOTATION_TEXT), fields.toString());

        SearchQueryGroup group = new SearchQueryGroup(List.of(), null);
        group.getQueryItems().clear();
        SearchQueryItem item = new SearchQueryItem();
        item.setField(SearchHelper.SEARCH_FILTER_ALL_FIELD);
        group.getQueryItems().add(item);
        fields = SearchHelper.getExpandQueryFieldList(SearchHelper.SEARCH_TYPE_ADVANCED, null, group, null);
        Assertions.assertTrue(fields.contains(SolrConstants.ANNOTATION_TEXT), fields.toString());
    }

    /**
     * @verifies recognize all fields query with and without annotation text
     * @see SearchHelper#parseSearchQueryGroupFromQuery(String, String, String, String)
     */
    @Test
    void parseSearchQueryGroupFromQuery_shouldRecognizeAllFieldsWithAndWithoutAnnotationText() {
        String base = "(+(SUPERDEFAULT:\"foo bar\" SUPERFULLTEXT:\"foo bar\" SUPERUGCTERMS:\"foo bar\" SUPERSEARCHTERMS_ARCHIVE:\"foo bar\""
                + " DEFAULT:\"foo bar\" FULLTEXT:\"foo bar\" NORMDATATERMS:\"foo bar\" UGCTERMS:\"foo bar\" %s"
                + "SEARCHTERMS_ARCHIVE:\"foo bar\" CMS_TEXT_ALL:\"foo bar\") +(SUPERFULLTEXT:\"bla blüp\" FULLTEXT:\"bla blüp\"))";
        for (String annotationPart : new String[] { "", "ANNOTATION_TEXT:\"foo bar\" " }) {
            SearchQueryGroup group = SearchHelper.parseSearchQueryGroupFromQuery(String.format(base, annotationPart), null, null, "en");
            Assertions.assertEquals(SearchHelper.SEARCH_FILTER_ALL.getField(), group.getQueryItems().get(0).getField(), annotationPart);
            Assertions.assertEquals("foo bar", group.getQueryItems().get(0).getValue(), annotationPart);
        }
    }

    /**
     * @verifies include annotation doctype
     * @see SearchHelper#getQueryForAccessCondition(String, boolean)
     */
    @Test
    void getQueryForAccessCondition_shouldIncludeAnnotationDoctype() {
        Assertions.assertEquals("+(ISWORK:true ISANCHOR:true DOCTYPE:(ANNOTATION METADATA ARCHIVE)) +ACCESSCONDITION:\"foo\"",
                SearchHelper.getQueryForAccessCondition("foo", false));
    }

    /**
     * @verifies return ugc for annotation docs regardless of motivation
     * @see SearchHelper#getHitType(org.apache.solr.common.SolrDocument)
     */
    @Test
    void getHitType_shouldReturnUgcForAnnotationDocsRegardlessOfMotivation() {
        org.apache.solr.common.SolrDocument doc = new org.apache.solr.common.SolrDocument();
        doc.setField(SolrConstants.DOCTYPE, SolrConstants.DocType.ANNOTATION.name());
        Assertions.assertEquals(HitType.UGC, SearchHelper.getHitType(doc));
        doc.setField(SolrConstants.ANNOTATION_MOTIVATION, "commenting");
        Assertions.assertEquals(HitType.UGC, SearchHelper.getHitType(doc));
    }
}
