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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.cms.collections.DynamicCollection;
import io.goobi.viewer.model.cms.collections.DynamicCollectionTranslation;
import io.goobi.viewer.solr.SolrConstants;

class SearchFacetsIT extends AbstractDatabaseAndSolrEnabledTest {

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractSolrEnabledTest.setUpClass();
    }

    /**
     * @see SearchFacets#resetActiveFacets()
     * @verifies reset active facet string to default dash value
     */
    @Test
    void resetActiveFacets_shouldResetActiveFacetStringToDefaultDashValue() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("foo:bar;;");
        Assertions.assertEquals("foo%3Abar%3B%3B", facets.getActiveFacetString());
        facets.resetActiveFacets();
        Assertions.assertEquals("-", facets.getActiveFacetString());
    }

    /**
     * @verifies encode slashed and backslashes
     */
    @Test
    void generateFacetPrefix_shouldEncodeSlashedAndBackslashes() {
        List<IFacetItem> list = new ArrayList<>();
        list.add(new FacetItem("FIELD:a/b\\c", false));
        Assertions.assertEquals("FIELD:a/b\\c;;", SearchFacets.generateFacetPrefix(list, null, false));
        Assertions.assertEquals("FIELD:aU002FbU005Cc;;", SearchFacets.generateFacetPrefix(list, null, true));
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,boolean)
     * @verifies fill list correctly
     */
    @Test
    void parseFacetString_shouldFillListCorrectly() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("DC:a;;DC:b;;MD_TITLE:word;;", facetItems, null);
        Assertions.assertEquals(3, facetItems.size());
        Assertions.assertEquals("DC", facetItems.get(0).getField());
        Assertions.assertEquals("DC", facetItems.get(1).getField());
        Assertions.assertEquals("b", facetItems.get(1).getValue());
        Assertions.assertEquals("MD_TITLE", facetItems.get(2).getField());
        Assertions.assertEquals("word", facetItems.get(2).getValue());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies resolve a query facet token to the dynamic collection's stored solr query
     */
    @Test
    void parseFacetString_shouldResolveQueryFacetForDynamicCollection() throws DAOException {
        io.goobi.viewer.model.cms.collections.DynamicCollection dc =
                new io.goobi.viewer.model.cms.collections.DynamicCollection("dyncol_parse_test");
        dc.setSolrQuery("DOCSTRCT:monograph");
        DataManager.getInstance().getDao().addDynamicCollection(dc);
        try {
            List<IFacetItem> facetItems = new ArrayList<>();
            SearchFacets.parseFacetString(SolrConstants.DC_DYNAMIC + ":dyncol_parse_test;;", facetItems, null);
            Assertions.assertEquals(1, facetItems.size());
            IFacetItem item = facetItems.get(0);
            Assertions.assertEquals(FacetItem.FacetType.QUERY, item.getType());
            Assertions.assertEquals(SolrConstants.DC_DYNAMIC, item.getField());
            Assertions.assertEquals("dyncol_parse_test", item.getValue());
            // The filter query is the stored solr query in parentheses, and the link round-trips as DC_DYNAMIC:<name>
            Assertions.assertEquals("(DOCSTRCT:monograph)", item.getQueryEscapedLink());
            Assertions.assertEquals(SolrConstants.DC_DYNAMIC + ":dyncol_parse_test", item.getLink());
        } finally {
            DataManager.getInstance().getDao().deleteDynamicCollection(dc);
        }
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies use the dynamic collection label as label for query facets
     */
    @Test
    void parseFacetString_shouldUseTheDynamicCollectionLabelAsLabelForQueryFacets() throws DAOException {
        DynamicCollection dc = new DynamicCollection("dyncol_label_test");
        dc.setSolrQuery("DOCSTRCT:monograph");
        dc.addLabel(new DynamicCollectionTranslation(BeanUtils.getLocale().getLanguage(), "Fine Collection"));
        DataManager.getInstance().getDao().addDynamicCollection(dc);
        try {
            List<IFacetItem> facetItems = new ArrayList<>();
            SearchFacets.parseFacetString(SolrConstants.DC_DYNAMIC + ":dyncol_label_test;;", facetItems, null);
            Assertions.assertEquals(1, facetItems.size());
            Assertions.assertEquals("Fine Collection", facetItems.get(0).getLabel());
            Assertions.assertEquals("Fine Collection", facetItems.get(0).getTranslatedLabel());
        } finally {
            DataManager.getInstance().getDao().deleteDynamicCollection(dc);
        }
    }

    /**
     * Collection listings link to the DC_DYNAMIC facet whether or not the facet is configured for display, so the pseudo field has to be resolved as
     * a query facet in any case; passing it on to Solr as a real field would fail.
     *
     * @see SearchFacets#isFieldQueryFacet(String)
     * @verifies return true for the dynamic collection field even if not configured as a facet
     */
    @Test
    void isFieldQueryFacet_shouldReturnTrueForTheDynamicCollectionFieldEvenIfNotConfiguredAsAFacet() {
        Configuration configuration = Mockito.mock(Configuration.class);
        Mockito.when(configuration.isQueryFacetField(Mockito.anyString())).thenReturn(false);
        DataManager.getInstance().injectConfiguration(configuration);

        Assertions.assertTrue(SearchFacets.isFieldQueryFacet(SolrConstants.DC_DYNAMIC));
        Assertions.assertFalse(SearchFacets.isFieldQueryFacet("MD_TITLE"));
    }

    /**
     * @see SearchFacets#isFacetListSizeSufficient(String)
     * @verifies show a query facet with a single value (unlike regular facets which need at least two)
     */
    @Test
    void isFacetListSizeSufficient_shouldReturnTrueForSingleValueQueryFacet() {
        SearchFacets facets = new SearchFacets();
        facets.getAvailableFacets()
                .put(SolrConstants.DC_DYNAMIC, new ArrayList<>(java.util.List.of(
                        FacetItem.buildQueryFacetItem(SolrConstants.DC_DYNAMIC, "col", "Col", "DOCSTRCT:monograph", 3))));
        Assertions.assertTrue(facets.isFacetListSizeSufficient(SolrConstants.DC_DYNAMIC));
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,boolean)
     * @verifies empty list before filling
     */
    @Test
    void parseFacetString_shouldEmptyListBeforeFilling() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("DC:a;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        SearchFacets.parseFacetString("DC:b;;MD_TITLE:word;;", facetItems, null);
        Assertions.assertEquals(2, facetItems.size());
        Assertions.assertEquals("DC", facetItems.get(0).getField());
        Assertions.assertEquals("b", facetItems.get(0).getValue());
        Assertions.assertEquals("MD_TITLE", facetItems.get(1).getField());
        Assertions.assertEquals("word", facetItems.get(1).getValue());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,boolean)
     * @verifies add DC field prefix if no field name is given
     */
    @Test
    void parseFacetString_shouldAddDCFieldPrefixIfNoFieldNameIsGiven() {
        List<IFacetItem> facetItems = new ArrayList<>(1);
        SearchFacets.parseFacetString("collection", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals(SolrConstants.DC, facetItems.get(0).getField());
        Assertions.assertEquals("collection", facetItems.get(0).getValue());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,boolean)
     * @verifies set hierarchical status correctly
     */
    @Test
    void parseFacetString_shouldSetHierarchicalStatusCorrectly() {
        List<IFacetItem> facetItems = new ArrayList<>(1);
        SearchFacets.parseFacetString("DC:a;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertTrue(facetItems.get(0).isHierarchial());
    }

    /**
     * @verifies use label from labelMap if available
     */
    @Test
    void parseFacetString_shouldUseLabelFromLabelMapIfAvailable() {
        List<IFacetItem> facetItems = new ArrayList<>(1);
        SearchFacets.parseFacetString("FOO:bar;;", facetItems, Collections.singletonMap("FOO:bar", "new label"));
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("new label", facetItems.get(0).getLabel());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies parse wildcard facets correctly
     */
    @Test
    void parseFacetString_shouldParseWildcardFacetsCorrectly() {
        List<IFacetItem> facetItems = new ArrayList<>(1);
        SearchFacets.parseFacetString("FOO:A*;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("A", facetItems.get(0).getLabel());
        Assertions.assertEquals("A*", facetItems.get(0).getValue());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies create multiple items from multiple instances of same field
     */
    @Test
    void parseFacetString_shouldCreateMultipleItemsFromMultipleInstancesOfSameField() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("YEAR:[a TO b];;YEAR:[c TO d]", facetItems, null);
        Assertions.assertEquals(2, facetItems.size());
        Assertions.assertEquals("YEAR", facetItems.get(0).getField());
        Assertions.assertEquals("YEAR", facetItems.get(1).getField());
        Assertions.assertEquals("a", facetItems.get(0).getValue());
        Assertions.assertEquals("b", facetItems.get(0).getValue2());
        Assertions.assertEquals("c", facetItems.get(1).getValue());
        Assertions.assertEquals("d", facetItems.get(1).getValue2());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies skip value pairs if field or value missing
     */
    @Test
    void parseFacetString_shouldSkipValuePairsIfFieldOrValueMissing() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("undefined;;:nofield;;NOVALUE:;;FOO:bar;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("FOO", facetItems.get(0).getField());
        Assertions.assertEquals("bar", facetItems.get(0).getValue());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies skip facet links whose field is not a plain field name
     */
    @Test
    void parseFacetString_shouldSkipFacetLinksWhoseFieldIsNotAPlainFieldName() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel;;" + FacetItem.EXCLUDE_PREFIX
                + "{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel;;_query_:\"x\" MD_TITLE:Siegel;;_val_:x;;MD_TITLE:word;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("MD_TITLE", facetItems.get(0).getField());
        Assertions.assertEquals("word", facetItems.get(0).getValue());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies skip hierarchical facet links whose value carries local parameters
     */
    @Test
    void parseFacetString_shouldSkipHierarchicalFacetLinksWhoseValueCarriesLocalParameters() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("DC:a OR {!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel;;DC:b OR _query_:\"x\";;DC:a.b;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("a.b", facetItems.get(0).getValue());
        Assertions.assertTrue(facetItems.get(0).isHierarchial());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies skip facet links whose value carries local parameters
     */
    @Test
    void parseFacetString_shouldSkipFacetLinksWhoseValueCarriesLocalParameters() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("DOCSTRCT_SUB:x _query_:\"\\u007B!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel\";;"
                + "MD_TITLE:a {!join from=PI_TOPSTRUCT to=PI}b;;DOCSTRCT_SUB:Chapter;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("Chapter", facetItems.get(0).getValue());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies skip facet links with leading semicolon caused by triple separators in URL
     */
    @Test
    void parseFacetString_shouldSkipFacetLinksWithLeadingSemicolonCausedByTripleSeparatorsInUrl() {
        // A triple semicolon ;;; in the facet string (e.g. from a bot-crawled URL generated
        // with a trailing ';' in one facet value) produces a leading ';' in the next field
        // after splitting on ';;'. That entry must be silently skipped.
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("MD_FIELD1:value1;;;MD_FIELD2:value2;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("MD_FIELD1", facetItems.get(0).getField());
        Assertions.assertEquals("value1", facetItems.get(0).getValue());
    }

    /**
     * @verifies contain queries from all FacetItems
     */
    @Test
    void getActiveFacetString_shouldContainQueriesFromAllFacetItems() throws Exception {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD0:value0;;FIELD1:value1;;FIELD2:value2;;");
        Assertions.assertEquals(3, facets.getActiveFacets().size());
        String facetString = facets.getActiveFacetString();
        try {
            facetString = URLDecoder.decode(facetString, SearchBean.URL_ENCODING);
        } catch (UnsupportedEncodingException e) {
            //
        }
        Assertions.assertNotSame("-", facetString);
        String[] facetStringSplit = facetString.split(";;");
        Assertions.assertEquals(3, facetStringSplit.length);
        for (int i = 0; i < 3; ++i) {
            Assertions.assertEquals("FIELD" + i + ":value" + i, facetStringSplit[i]);
        }
    }

    /**
     * @see SearchFacets#getActiveFacetString()
     * @verifies return hyphen if active facets empty
     */
    @Test
    void getActiveFacetString_shouldReturnHyphenIfActiveFacetsEmpty() {
        SearchFacets facets = new SearchFacets();
        String facetString = facets.getActiveFacetString();
        Assertions.assertEquals("-", facetString);
    }

    /**
     * @see SearchFacets#removeFacetAction(String,String)
     * @verifies remove only the exact matching facet without affecting similarly prefixed entries
     */
    @Test
    void removeFacetAction_shouldRemoveOnlyTheExactMatchingFacetWithoutAffectingSimilarlyPrefixedEntries() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("DOCSTRCT:a;;MD_TITLE:bob;;MD_TITLE:b;;");
        Assertions.assertEquals(3, facets.getActiveFacets().size());
        facets.removeFacetAction("MD_TITLE:b");
        Assertions.assertEquals(2, facets.getActiveFacets().size());
        // Make sure only "MD_TITLE:b" is removed but not facets starting with "MD_TITLE:b"
        Assertions.assertEquals("DOCSTRCT%3Aa%3B%3BMD_TITLE%3Abob%3B%3B", facets.getActiveFacetString());
    }

    /**
     * @see SearchFacets#removeFacetAction(String,String)
     * @verifies remove facet containing reserved chars
     */
    @Test
    void removeFacetAction_shouldRemoveFacetContainingReservedChars() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("DOCSTRCT:a;;MD_TITLE:bob;;MD_TITLE:{[b]};;");
        Assertions.assertEquals(3, facets.getActiveFacets().size());
        facets.removeFacetAction("MD_TITLE:{[b]}");
        Assertions.assertEquals(2, facets.getActiveFacets().size());
        Assertions.assertEquals("DOCSTRCT%3Aa%3B%3BMD_TITLE%3Abob%3B%3B", facets.getActiveFacetString());
    }

    /**
     * @verifies sanitize triple semicolons to double after removal
     */
    @Test
    void removeFacetAction_shouldSanitizeTripleSemicolonsToDoubleAfterRemoval() throws Exception {
        // A facet value ending with ';' causes ';;;' in the regenerated prefix string.
        // After removing another facet, the result must not contain ';;;'.
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("MD_FIELD1:normal;;MD_FIELD2:trailing_semicolon;");
        Assertions.assertEquals(2, facets.getActiveFacets().size());
        facets.removeFacetAction("MD_FIELD1:normal");
        String decoded = URLDecoder.decode(facets.getActiveFacetString(), SearchBean.URL_ENCODING);
        Assertions.assertFalse(decoded.contains(";;;"), "Facet string must not contain triple semicolons after removal");
    }

    /**
     * @see SearchFacets#setActiveFacetString(String)
     * @verifies create FacetItems from all links
     */
    @Test
    void setActiveFacetString_shouldCreateFacetItemsFromAllLinks() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD1:a;;FIELD2:b;;FIELD3:c");
        Assertions.assertEquals(3, facets.getActiveFacets().size());
        Assertions.assertEquals("FIELD1", facets.getActiveFacets().get(0).getField());
        Assertions.assertEquals("a", facets.getActiveFacets().get(0).getValue());
        Assertions.assertEquals("FIELD2", facets.getActiveFacets().get(1).getField());
        Assertions.assertEquals("b", facets.getActiveFacets().get(1).getValue());
        Assertions.assertEquals("FIELD3", facets.getActiveFacets().get(2).getField());
        Assertions.assertEquals("c", facets.getActiveFacets().get(2).getValue());
    }

    /**
     * @see SearchFacets#setActiveFacetString(String)
     * @verifies decode slashes and backslashes
     */
    @Test
    void setActiveFacetString_shouldDecodeSlashesAndBackslashes() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD:aU002FbU005Cc");
        Assertions.assertEquals(1, facets.getActiveFacets().size());
        Assertions.assertEquals("a/b\\c", facets.getActiveFacets().get(0).getValue());
    }

    /**
     * @see SearchFacets#generateSimpleFacetFilterQueries(boolean)
     * @verifies generate queries correctly
     */
    @Test
    void generateSimpleFacetFilterQueries_shouldGenerateQueriesCorrectly() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("MD_FIELD1:a;;FIELD2:b;;YEAR:[c TO d]");
        List<String> result = facets.generateSimpleFacetFilterQueries(true);
        Assertions.assertEquals(3, result.size());
        Assertions.assertEquals("FACET_FIELD1:a", result.get(0));
        Assertions.assertEquals("FIELD2:b", result.get(1));
        Assertions.assertEquals("YEAR:[c TO d]", result.get(2));
    }

    /**
     * @see SearchFacets#generateSimpleFacetFilterQueries(boolean)
     * @verifies return empty list if facet list empty
     */
    @Test
    void generateSimpleFacetFilterQueries_shouldReturnEmptyListIfFacetListEmpty() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertTrue(facets.generateSimpleFacetFilterQueries(true).isEmpty());
    }

    /**
     * @see SearchFacets#generateSimpleFacetFilterQueries(boolean)
     * @verifies skip range facet fields if so requested
     */
    @Test
    void generateSimpleFacetFilterQueries_shouldSkipRangeFacetFieldsIfSoRequested() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD1:a;;FIELD2:b;;YEAR:[c TO d]");
        List<String> result = facets.generateSimpleFacetFilterQueries(false);
        Assertions.assertEquals(2, result.size());
        Assertions.assertEquals("FIELD1:a", result.get(0));
        Assertions.assertEquals("FIELD2:b", result.get(1));
    }

    /**
     * @see SearchFacets#generateSimpleFacetFilterQueries(boolean)
     * @verifies skip subelement fields
     */
    @Test
    void generateSimpleFacetFilterQueries_shouldSkipSubelementFields() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD1:a;;FIELD2:b;;" + SolrConstants.DOCSTRCT_SUB + ":figure");
        List<String> result = facets.generateSimpleFacetFilterQueries(false);
        Assertions.assertEquals(2, result.size());
        Assertions.assertEquals("FIELD1:a", result.get(0));
        Assertions.assertEquals("FIELD2:b", result.get(1));
    }

    /**
     * @see SearchFacets#generateSimpleFacetFilterQueries(boolean)
     * @verifies skip hierarchical fields
     */
    @Test
    void generateSimpleFacetFilterQueries_shouldSkipHierarchicalFields() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD1:a;;FIELD2:b;;DC:foo.bar;;");
        List<String> result = facets.generateSimpleFacetFilterQueries(false);
        Assertions.assertEquals(2, result.size());
        Assertions.assertEquals("FIELD1:a", result.get(0));
        Assertions.assertEquals("FIELD2:b", result.get(1));
    }

    /**
     * @verifies combine facet queries if field name same
     */
    @Test
    void generateSimpleFacetFilterQueries_shouldCombineFacetQueriesIfFieldNameSame() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD1:a;;FIELD2:b;;YEAR:[c TO d];;YEAR:[e TO f]");
        List<String> result = facets.generateSimpleFacetFilterQueries(true);
        Assertions.assertEquals(3, result.size());
        Assertions.assertEquals("FIELD1:a", result.get(0));
        Assertions.assertEquals("FIELD2:b", result.get(1));
        Assertions.assertEquals("YEAR:[c TO d] AND YEAR:[e TO f]", result.get(2));

        DataManager.getInstance().getConfiguration().overrideValue("search.facets.template(0).field(1)[@multiValueOperator]", "OR");
        Assertions.assertEquals("OR", DataManager.getInstance().getConfiguration().getMultiValueOperatorForField("YEAR"));

        result = facets.generateSimpleFacetFilterQueries(true);
        Assertions.assertEquals(3, result.size());
        Assertions.assertEquals("FIELD1:a", result.get(0));
        Assertions.assertEquals("FIELD2:b", result.get(1));
        Assertions.assertEquals("YEAR:[c TO d] YEAR:[e TO f]", result.get(2));
    }

    /**
     * @see SearchFacets#generateSubElementFacetFilterQuery()
     * @verifies generate query correctly
     */
    @Test
    void generateSubElementFacetFilterQuery_shouldGenerateQueryCorrectly() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD1:a;;FIELD2:b;;" + SolrConstants.DOCSTRCT_SUB + ":article;;" + SolrConstants.DOCSTRCT_SUB + ":cover;;");
        Assertions.assertEquals("FACET_" + SolrConstants.DOCSTRCT_SUB + ":article AND " + "FACET_" + SolrConstants.DOCSTRCT_SUB + ":cover",
                facets.generateSubElementFacetFilterQuery());
    }

    /**
     * @see SearchFacets#getActiveFacetsForField(String)
     * @verifies return correct items
     */
    @Test
    void getActiveFacetsForField_shouldReturnCorrectItems() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD1:a;;FIELD2:b;;");
        List<IFacetItem> result = facets.getActiveFacetsForField("FIELD1");
        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals("FIELD1", result.get(0).getField());
        Assertions.assertEquals("a", result.get(0).getValue());
    }

    /**
     * @see SearchFacets#isFacetStringCurrentlyUsed(String)
     * @verifies return false for blank link
     */
    @Test
    void isFacetStringCurrentlyUsed_shouldReturnFalseForBlankLink() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertFalse(facets.isFacetStringCurrentlyUsed(null));
        Assertions.assertFalse(facets.isFacetStringCurrentlyUsed(""));
        Assertions.assertFalse(facets.isFacetStringCurrentlyUsed("  "));
    }

    /**
     * @verifies return correct value
     */
    @Test
    void isFacetCurrentlyUsed_shouldReturnCorrectValue() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("FIELD1:a;;");
        Assertions.assertTrue(facets.isFacetCurrentlyUsed(new FacetItem("FIELD1:a", false)));
        Assertions.assertFalse(facets.isFacetCurrentlyUsed(new FacetItem("FIELD1:b", false)));
    }

    /**
     * @see SearchFacets#isHasRangeFacets()
     * @verifies return correct value
     */
    @Test
    void isHasRangeFacets_shouldReturnCorrectValue() throws Exception {
        SearchFacets facets = new SearchFacets();
        Assertions.assertFalse(facets.isHasRangeFacets());
        facets.getMinValues().put(SolrConstants.YEAR, "1");
        facets.getMaxValues().put(SolrConstants.YEAR, "10");
        Assertions.assertTrue(facets.isHasRangeFacets());
    }

    /**
     * @see SearchFacets#isHasRangeFacets()
     * @verifies not throw NPE when map value is null
     */
    @Test
    void isHasRangeFacets_shouldNotThrowNPEWhenMapValueIsNull() throws Exception {
        // Simulates the race condition where resetSliderRange() clears the map between
        // containsKey() and get(), leaving the key with a null value in the map.
        SearchFacets facets = new SearchFacets();
        facets.getMinValues().put(SolrConstants.YEAR, null);
        facets.getMaxValues().put(SolrConstants.YEAR, null);
        Assertions.assertDoesNotThrow(facets::isHasRangeFacets);
        Assertions.assertFalse(facets.isHasRangeFacets());
    }

    /**
     * @see SearchFacets#generateHierarchicalFacetFilterQuery()
     * @verifies generate query correctly
     */
    @Test
    void generateHierarchicalFacetFilterQuery_shouldGenerateQueryCorrectly() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("MD_FOO:bar;;DC:a.b;;MD_CREATOR:bob;;");

        String result = facets.generateHierarchicalFacetFilterQuery();
        Assertions.assertEquals("(FACET_DC:\"a.b\" OR FACET_DC:a.b.*) AND (FACET_CREATOR:\"bob\" OR FACET_CREATOR:bob.*)", result);

    }

    /**
     * @see SearchFacets#generateHierarchicalFacetFilterQuery(int)
     * @verifies return null if facet list is empty
     */
    @Test
    void generateHierarchicalFacetFilterQuery_shouldReturnNullIfFacetListIsEmpty() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertNull(facets.generateHierarchicalFacetFilterQuery());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies parse exclusion marker correctly
     */
    @Test
    void parseFacetString_shouldParseExclusionMarkerCorrectly() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString(FacetItem.EXCLUDE_PREFIX + "DC:a;;DC:b;;", facetItems, null);
        Assertions.assertEquals(2, facetItems.size());
        Assertions.assertTrue(facetItems.get(0).isExcluded());
        Assertions.assertEquals("DC", facetItems.get(0).getField());
        Assertions.assertEquals("a", facetItems.get(0).getValue());
        Assertions.assertFalse(facetItems.get(1).isExcluded());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies skip invalid facet links carrying an exclusion marker
     */
    @Test
    void parseFacetString_shouldSkipInvalidFacetLinksCarryingAnExclusionMarker() {
        // The exclusion marker must be stripped before the invalid-link guard runs, otherwise
        // links like "!:foo" pass the guard and produce items with an empty field name.
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString(FacetItem.EXCLUDE_PREFIX + ":foo;;" + FacetItem.EXCLUDE_PREFIX + ";DC:a;;"
                + FacetItem.EXCLUDE_PREFIX + ";;MD_FIELD:value;;", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("MD_FIELD", facetItems.get(0).getField());
        Assertions.assertEquals("value", facetItems.get(0).getValue());
    }

    /**
     * @see SearchFacets#setActiveFacetString(String)
     * @verifies preserve exclusion marker through round trip
     */
    @Test
    void setActiveFacetString_shouldPreserveExclusionMarkerThroughRoundTrip() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString(FacetItem.EXCLUDE_PREFIX + "DC:a;;");
        Assertions.assertEquals(1, facets.getActiveFacets().size());
        Assertions.assertTrue(facets.getActiveFacets().get(0).isExcluded());
        Assertions.assertTrue(facets.getActiveFacetStringPrefix(null, false).contains(FacetItem.EXCLUDE_PREFIX + "DC:a"));
    }

    /**
     * @see SearchFacets#generateHierarchicalFacetFilterQuery()
     * @verifies negate excluded item and add positive base when all excluded
     */
    @Test
    void generateHierarchicalFacetFilterQuery_shouldNegateExcludedItemAndAddPositiveBaseWhenAllExcluded() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString(FacetItem.EXCLUDE_PREFIX + "DC:a;;");
        Assertions.assertEquals("*:* AND -(FACET_DC:\"a\" OR FACET_DC:a.*)", facets.generateHierarchicalFacetFilterQuery());
    }

    /**
     * @see SearchFacets#generateHierarchicalFacetFilterQuery()
     * @verifies not add positive base when include and exclude are mixed
     */
    @Test
    void generateHierarchicalFacetFilterQuery_shouldNotAddPositiveBaseWhenIncludeAndExcludeAreMixed() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("DC:a;;" + FacetItem.EXCLUDE_PREFIX + "DC:b;;");
        Assertions.assertEquals("(FACET_DC:\"a\" OR FACET_DC:a.*) AND -(FACET_DC:\"b\" OR FACET_DC:b.*)",
                facets.generateHierarchicalFacetFilterQuery());
    }

    /**
     * @see SearchFacets#isHasWrongLanguageCode(String,String)
     * @verifies return true if language code different
     */
    @Test
    void isHasWrongLanguageCode_shouldReturnTrueIfLanguageCodeDifferent() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertTrue(facets.isHasWrongLanguageCode("MD_TITLE_LANG_DE", "en"));
    }

    /**
     * @see SearchFacets#isHasWrongLanguageCode(String,String)
     * @verifies return false if language code same
     */
    @Test
    void isHasWrongLanguageCode_shouldReturnFalseIfLanguageCodeSame() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertFalse(facets.isHasWrongLanguageCode("MD_TITLE_LANG_DE", "de"));
    }

    /**
     * @see SearchFacets#isHasWrongLanguageCode(String,String)
     * @verifies return false if no language code
     */
    @Test
    void isHasWrongLanguageCode_shouldReturnFalseIfNoLanguageCode() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertFalse(facets.isHasWrongLanguageCode("MD_TITLE", "en"));
    }

    /**
     * @see SearchFacets#isHasWrongLanguageCode(String,String)
     * @verifies return false if language code different but active facet selected
     */
    @Test
    void isHasWrongLanguageCode_shouldReturnFalseIfLanguageCodeDifferentButActiveFacetSelected() {
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString("MD_TITLE_LANG_DE:somevalue;;");
        Assertions.assertFalse(facets.isHasWrongLanguageCode("MD_TITLE_LANG_DE", "en"));
    }

    /**
     * @verifies replace existing facet item value with parsed range values when field matches
     */
    @Test
    void updateFacetItem_shouldReplaceExistingFacetItemValueWithParsedRangeValuesWhenFieldMatches() {
        List<IFacetItem> items = new ArrayList<>(2);
        items.add(new FacetItem("FIELD1:foo", false));
        items.add(new FacetItem("FIELD2:bar", false));
        SearchFacets.updateFacetItem("FIELD2", "[foo TO bar]", items, false);
        Assertions.assertEquals(2, items.size());
        Assertions.assertEquals("FIELD2", items.get(1).getField());
        Assertions.assertEquals("foo", items.get(1).getValue());
        Assertions.assertEquals("bar", items.get(1).getValue2());
    }

    /**
     * @verifies append new facet item to list when no item with matching field exists
     */
    @Test
    void updateFacetItem_shouldAppendNewFacetItemToListWhenNoItemWithMatchingFieldExists() {
        List<IFacetItem> items = new ArrayList<>(2);
        items.add(new FacetItem("FIELD1:foo", false));
        SearchFacets.updateFacetItem("FIELD2", "bar", items, false);
        Assertions.assertEquals(2, items.size());
        Assertions.assertEquals("FIELD2", items.get(1).getField());
        Assertions.assertEquals("bar", items.get(1).getValue());
    }

    /**
     * @verifies populate values correctly
     */
    @Test
    void populateAbsoluteMinMaxValuesForField_shouldPopulateValuesCorrectly() throws Exception {
        SearchFacets facets = new SearchFacets();
        SortedMap<String, Long> values = new TreeMap<>(Map.of("-20", 1L, "-10", 1L, "10", 1L, "2018", 1L));
        facets.populateAbsoluteMinMaxValuesForField(SolrConstants.CALENDAR_YEAR, values);
        Assertions.assertEquals("-20", facets.getAbsoluteMinRangeValue(SolrConstants.CALENDAR_YEAR));
        Assertions.assertEquals("2018", facets.getAbsoluteMaxRangeValue(SolrConstants.CALENDAR_YEAR));
    }

    /**
     * @verifies add all values to list
     */
    @Test
    void populateAbsoluteMinMaxValuesForField_shouldAddAllValuesToList() throws Exception {
        SearchFacets facets = new SearchFacets();
        SortedMap<String, Long> values = new TreeMap<>(Map.of("-20", 1L, "-10", 1L, "10", 1L, "2018", 1L));
        facets.populateAbsoluteMinMaxValuesForField(SolrConstants.CALENDAR_YEAR, values);
        List<Integer> valueRange = facets.getValueRange(SolrConstants.CALENDAR_YEAR);
        Assertions.assertNotNull(valueRange);
        Assertions.assertEquals(4, valueRange.size());
        Assertions.assertArrayEquals(new Integer[] { -20, -10, 10, 2018 }, valueRange.toArray());
    }

    /**
     * @see SearchFacets#getValueRange(String)
     * @verifies return empty list when field not in valueRanges
     */
    @Test
    void getValueRange_shouldReturnEmptyListWhenFieldNotInValueRanges() throws Exception {
        SearchFacets facets = new SearchFacets();
        List<Integer> result = facets.getValueRange("NONEXISTENT_FIELD");
        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.isEmpty());
    }

    /**
     * @see SearchFacets#getValueRangeAsJsonMap(String)
     * @verifies return empty json when field not in valueRanges
     */
    @Test
    void getValueRangeAsJsonMap_shouldReturnEmptyJsonWhenFieldNotInValueRanges() {
        SearchFacets facets = new SearchFacets();
        String result = facets.getValueRangeAsJsonMap("NONEXISTENT_FIELD");
        Assertions.assertEquals("[]", result);
    }

    /**
     * @verifies use configured min max values correctly
     */
    @Test
    void populateAbsoluteMinMaxValuesForField_shouldUseConfiguredMinMaxValuesCorrectly() throws Exception {
        SearchFacets facets = new SearchFacets();
        SortedMap<String, Long> values = new TreeMap<>(Map.of("-1200", 1L, "-50", 1L, "10", 1L, "2024", 1L, "2051", 1L));
        facets.populateAbsoluteMinMaxValuesForField(SolrConstants.CALENDAR_YEAR, values);
        Assertions.assertEquals("-50", facets.getAbsoluteMinRangeValue(SolrConstants.CALENDAR_YEAR));
        Assertions.assertEquals("2024", facets.getAbsoluteMaxRangeValue(SolrConstants.CALENDAR_YEAR));
    }

    /**
     * @verifies facet escaping
     */
    @Test
    void getActiveFacetString_shouldFacetEscaping()
            throws UnsupportedEncodingException, PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        TestUtils.mockFacesContext();

        // geoJSON string as received from the geomap: a rectangle around Holzminden, where the monument 37889120 is located
        String geoJson =
                "{\"type\":\"rectangle\",\"vertices\":[[51.6,9.6],[52.0,9.6],[52.0,10.1],[51.6,10.1],[51.6,9.6]]}";

        // setGeoFacetFeature adds the GeoFacetItem to activeFacets internally
        SearchFacets facets = new SearchFacets();
        facets.setGeoFacetFeature(geoJson);

        //facet string written to url (escaped in browser)
        String urlFacetString = facets.getActiveFacetString();
        String browserFacetString = URLEncoder.encode(urlFacetString, "utf-8");
        //facet string set from url
        facets.setActiveFacetString(browserFacetString);

        String filterQueryString = facets.generateFacetFilterQueries(true).get(0);
        List<SearchHit> hits = SearchHelper.searchWithAggregation("BOOL_WKT_COORDS:*", 0, 100, null, null,
                Collections.singletonList(filterQueryString), null, null, null, null, Locale.GERMANY, false, 0);
        assertEquals(1, hits.size());
        assertEquals("37889120", hits.get(0).getBrowseElement().getPi());

    }

    /**
     * @verifies return null if field or value null
     * @see SearchFacets#getFacet(String, String)
     */
    @Test
    void getFacet_shouldReturnNullIfFieldOrValueNull() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertNull(facets.getFacet(null, "bar"));
        Assertions.assertNull(facets.getFacet("FOO", null));
    }

    /**
     * @verifies return correct facet item
     */
    @Test
    void getFacet_shouldReturnCorrectFacetItem() {
        SearchFacets facets = new SearchFacets();
        facets.getAvailableFacets().put("FOO", Collections.singletonList(new FacetItem("FOO:bar", false)));
        Assertions.assertNotNull(facets.getFacet("FOO", "bar"));
    }

    /**
     * @verifies return true if a facet field has selectable values
     */
    @Test
    void isUnselectedValuesAvailable_shouldReturnTrueIfAFacetFieldHasSelectableValues() {
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> facetItems = new ArrayList<>(2);
        facetItems.add(new FacetItem("FIELD:foo", "Foo", false));
        facetItems.add(new FacetItem("FIELD:bar", "Bar", false));
        facets.getAvailableFacets().put("FIELD", facetItems);
        Assertions.assertEquals(2, facets.getAvailableFacetsForField("FIELD", true).size());

        facets.setActiveFacetString("FIELD:foo;;");
        Assertions.assertEquals(1, facets.getAvailableFacetsForField("FIELD", true).size());
        Assertions.assertTrue(facets.isUnselectedValuesAvailable());
    }

    /**
     * @verifies return false of no selectable values found
     */
    @Test
    void isUnselectedValuesAvailable_shouldReturnFalseOfNoSelectableValuesFound() {
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> facetItems = new ArrayList<>(2);
        facetItems.add(new FacetItem("FIELD:foo", "Foo", false));
        facetItems.add(new FacetItem("FIELD:bar", "Bar", false));
        facets.getAvailableFacets().put("FIELD", facetItems);
        Assertions.assertEquals(2, facets.getAvailableFacetsForField("FIELD", true).size());

        facets.setActiveFacetString("FIELD:foo;;FIELD:bar;;");
        Assertions.assertFalse(facets.isUnselectedValuesAvailable());
    }

    /**
     * @verifies return zero for unknown field
     * @see SearchFacets#getAvailableFacetsListSizeForField(String)
     */
    @Test
    void getAvailableFacetsListSizeForField_shouldReturnZeroForUnknownField() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertEquals(0, facets.getAvailableFacetsListSizeForField("NONEXISTENT"));
    }

    /**
     * @verifies return correct size
     */
    @Test
    void getAvailableFacetsListSizeForField_shouldReturnCorrectSize() {
        SearchFacets facets = new SearchFacets();
        facets.getAvailableFacets().put("DC", new ArrayList<>(List.of(new FacetItem("DC:a", false), new FacetItem("DC:b", false))));
        Assertions.assertEquals(2, facets.getAvailableFacetsListSizeForField("DC"));
    }

    /**
     * @verifies return false for unknown field
     * @see SearchFacets#isFacetListSizeSufficient(String)
     */
    @Test
    void isFacetListSizeSufficient_shouldReturnFalseForUnknownField() {
        SearchFacets facets = new SearchFacets();
        Assertions.assertFalse(facets.isFacetListSizeSufficient("NONEXISTENT"));
    }

    /**
     * @verifies return false for single item field
     */
    @Test
    void isFacetListSizeSufficient_shouldReturnFalseForSingleItemField() {
        SearchFacets facets = new SearchFacets();
        facets.getAvailableFacets().put("DC", new ArrayList<>(Collections.singletonList(new FacetItem("DC:a", false))));
        Assertions.assertFalse(facets.isFacetListSizeSufficient("DC"));
    }

    /**
     * @verifies return true for field with two or more items
     */
    @Test
    void isFacetListSizeSufficient_shouldReturnTrueForFieldWithTwoOrMoreItems() {
        SearchFacets facets = new SearchFacets();
        facets.getAvailableFacets().put("DC", new ArrayList<>(List.of(new FacetItem("DC:a", false), new FacetItem("DC:b", false))));
        Assertions.assertTrue(facets.isFacetListSizeSufficient("DC"));
    }

    /**
     * @verifies return false if only range facets available
     */
    @Test
    void isUnselectedValuesAvailable_shouldReturnFalseIfOnlyRangeFacetsAvailable() {
        SearchFacets facets = new SearchFacets();
        facets.getAvailableFacets().put("FIELD", new ArrayList<>(Collections.singletonList(new FacetItem("FIELD:foo", "Foo", false))));
        facets.getAvailableFacets().put(SolrConstants.YEAR, new ArrayList<>(Collections.singletonList(new FacetItem("YEAR:1980", false))));

        facets.setActiveFacetString("FIELD:foo;;");
        Assertions.assertFalse(facets.isUnselectedValuesAvailable());
    }

    /**
     * @see SearchFacets#isFacetExpanded(String)
     * @verifies return false if value null
     */
    @Test
    void isFacetExpanded_shouldReturnFalseIfValueNull() {
        // Verify that isFacetExpanded returns false when the field has never been set (map returns null)
        SearchFacets facets = new SearchFacets();
        Assertions.assertFalse(facets.isFacetExpanded("NONEXISTENT_FIELD"));
    }

    /**
     * @see SearchFacets#isFacetExpanded(String)
     * @verifies return true if value true
     */
    @Test
    void isFacetExpanded_shouldReturnTrueIfValueTrue() {
        // Verify that isFacetExpanded returns true after expandFacet has been called for the field
        SearchFacets facets = new SearchFacets();
        facets.expandFacet("DC");
        Assertions.assertTrue(facets.isFacetExpanded("DC"));
    }

    /**
     * @see SearchFacets#updateFacetItem(String, String, List, boolean)
     * @verifies update facet item correctly
     */
    @Test
    void updateFacetItem_shouldUpdateFacetItemCorrectly() {
        // Verify that an existing facet item for the given field gets its value replaced
        List<IFacetItem> items = new ArrayList<>(1);
        items.add(new FacetItem("FIELD1:oldvalue", false));
        SearchFacets.updateFacetItem("FIELD1", "newvalue", items, false);
        Assertions.assertEquals(1, items.size());
        Assertions.assertEquals("FIELD1", items.get(0).getField());
        Assertions.assertEquals("newvalue", items.get(0).getValue());
    }

    /**
     * @see SearchFacets#updateFacetItem(String, String, List, boolean)
     * @verifies add new item correctly
     */
    @Test
    void updateFacetItem_shouldAddNewItemCorrectly() {
        // Verify that a new facet item is appended when no existing item matches the field
        List<IFacetItem> items = new ArrayList<>(1);
        items.add(new FacetItem("FIELD1:foo", false));
        SearchFacets.updateFacetItem("FIELD2", "bar", items, false);
        Assertions.assertEquals(2, items.size());
        Assertions.assertEquals("FIELD2", items.get(1).getField());
        Assertions.assertEquals("bar", items.get(1).getValue());
    }

    /**
     * @see SearchFacets#updateFacetItem(String, String, List, boolean)
     * @verifies preserve literal plus signs in percent encoded values
     */
    @Test
    void updateFacetItem_shouldPreserveLiteralPlusSignsInPercentEncodedValues() {
        List<IFacetItem> items = new ArrayList<>(1);
        SearchFacets.updateFacetItem("FIELD1", "M%20+%20M", items, false);
        Assertions.assertEquals(1, items.size());
        Assertions.assertEquals("M + M", items.get(0).getValue());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies preserve literal plus signs in percent encoded facet values
     */
    @Test
    void parseFacetString_shouldPreserveLiteralPlusSignsInPercentEncodedFacetValues() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("MD_ARTIST%3A%22M%20+%20M%20geb.%201994%22", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("MD_ARTIST:\"M + M geb. 1994\"", facetItems.get(0).getLink());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies preserve encoded plus signs in percent encoded facet values
     */
    @Test
    void parseFacetString_shouldPreserveEncodedPlusSignsInPercentEncodedFacetValues() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("MD_ARTIST%3A%22M%20%2B%20M%22", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("MD_ARTIST:\"M + M\"", facetItems.get(0).getLink());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies preserve escaped plus signs in viewer generated facet links
     */
    @Test
    void parseFacetString_shouldPreserveEscapedPlusSignsInViewerGeneratedFacetLinks() throws UnsupportedEncodingException {
        String link = URLEncoder.encode(BeanUtils.escapeCriticalUrlChracters("MD_ARTIST:M + M"), SearchBean.URL_ENCODING);
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString(link, facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("MD_ARTIST:M + M", facetItems.get(0).getLink());
    }

    /**
     * @see SearchFacets#parseFacetString(String,List,Map)
     * @verifies decode plus signs as spaces in form encoded facet values
     */
    @Test
    void parseFacetString_shouldDecodePlusSignsAsSpacesInFormEncodedFacetValues() {
        List<IFacetItem> facetItems = new ArrayList<>();
        SearchFacets.parseFacetString("MD_ARTIST%3Aa+b", facetItems, null);
        Assertions.assertEquals(1, facetItems.size());
        Assertions.assertEquals("MD_ARTIST:a b", facetItems.get(0).getLink());
    }

    /**
     * @see SearchFacets#decodeFacetString(String)
     * @verifies preserve literal plus signs if spaces are percent encoded
     */
    @Test
    void decodeFacetString_shouldPreserveLiteralPlusSignsIfSpacesArePercentEncoded() {
        Assertions.assertEquals("a + b", SearchFacets.decodeFacetString("a%20+%20b"));
        Assertions.assertEquals("a + b", SearchFacets.decodeFacetString("a + b"));
    }

    /**
     * @see SearchFacets#decodeFacetString(String)
     * @verifies decode plus signs as spaces if form encoded
     */
    @Test
    void decodeFacetString_shouldDecodePlusSignsAsSpacesIfFormEncoded() {
        Assertions.assertEquals("a b", SearchFacets.decodeFacetString("a+b"));
        // Double-encoded
        Assertions.assertEquals("a b", SearchFacets.decodeFacetString("a%2Bb"));
    }

    /**
     * @see SearchFacets#decodeFacetString(String)
     * @verifies restore escaped characters after decoding
     */
    @Test
    void decodeFacetString_shouldRestoreEscapedCharactersAfterDecoding() {
        Assertions.assertEquals("a+b/c", SearchFacets.decodeFacetString("aU002BbU002Fc"));
        Assertions.assertEquals("100%", SearchFacets.decodeFacetString("100U0025"));
    }

    /**
     * @see SearchFacets#decodeFacetString(String)
     * @verifies return undecoded string if malformed
     */
    @Test
    void decodeFacetString_shouldReturnUndecodedStringIfMalformed() {
        Assertions.assertEquals("100%", SearchFacets.decodeFacetString("100%"));
        // First pass succeeds, second pass fails on the resulting literal '%'
        Assertions.assertEquals("100%", SearchFacets.decodeFacetString("100%25"));
    }

    /**
     * Regression guard for the replacement of Collections.synchronizedMap with ConcurrentHashMap.
     * Verifies that concurrent reads and writes to availableFacets do not throw
     * ConcurrentModificationException or any other concurrency error.
     *
     * @see SearchFacets#getAvailableFacets()
     * @verifies not throw under concurrent access
     */
    @Test
    void getAvailableFacets_shouldNotThrowUnderConcurrentAccess() throws Exception {
        SearchFacets facets = new SearchFacets();
        int threads = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>();

        // 10 writers
        for (int i = 0; i < 10; i++) {
            final int idx = i;
            futures.add(executor.submit(() -> {
                facets.getAvailableFacets().put("FIELD_" + idx, new ArrayList<>());
            }));
        }
        // 10 readers iterating the full entry set
        for (int i = 0; i < 10; i++) {
            futures.add(executor.submit(() -> {
                new ArrayList<>(facets.getAvailableFacets().entrySet());
            }));
        }

        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        // f.get() rethrows any ExecutionException wrapping ConcurrentModificationException
        for (Future<?> f : futures) {
            f.get();
        }
    }

    // ====================== getLimitedFacetListForField tests ======================

    /**
     * @see SearchFacets#getLimitedFacetListForField(String)
     * @verifies return full DC facet list if expanded
     */
    @Test
    void getLimitedFacetListForField_shouldReturnFullDCFacetListIfExpanded() {
        // DC has initialElementNumber=4 in test config; put 6 items and expand
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            items.add(new FacetItem("DC:val" + i, false));
        }
        facets.getAvailableFacets().put(SolrConstants.DC, items);
        facets.expandFacet(SolrConstants.DC);

        List<IFacetItem> result = facets.getLimitedFacetListForField(SolrConstants.DC);
        Assertions.assertEquals(6, result.size());
    }

    /**
     * @see SearchFacets#getLimitedFacetListForField(String)
     * @verifies return full DC facet list if list size less than default
     */
    @Test
    void getLimitedFacetListForField_shouldReturnFullDCFacetListIfListSizeLessThanDefault() {
        // DC has initialElementNumber=4; put only 3 items (less than 4)
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            items.add(new FacetItem("DC:val" + i, false));
        }
        facets.getAvailableFacets().put(SolrConstants.DC, items);

        List<IFacetItem> result = facets.getLimitedFacetListForField(SolrConstants.DC);
        Assertions.assertEquals(3, result.size());
    }

    /**
     * @see SearchFacets#getLimitedFacetListForField(String)
     * @verifies return reduced DC facet list if list size larger than default
     */
    @Test
    void getLimitedFacetListForField_shouldReturnReducedDCFacetListIfListSizeLargerThanDefault() {
        // DC has initialElementNumber=4; put 6 items and do NOT expand
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            items.add(new FacetItem("DC:val" + i, false));
        }
        facets.getAvailableFacets().put(SolrConstants.DC, items);

        List<IFacetItem> result = facets.getLimitedFacetListForField(SolrConstants.DC);
        // Should be trimmed to initialElementNumber=4
        Assertions.assertEquals(4, result.size());
    }

    /**
     * @see SearchFacets#getLimitedFacetListForField(String)
     * @verifies return full facet list if expanded
     */
    @Test
    void getLimitedFacetListForField_shouldReturnFullFacetListIfExpanded() {
        // MD_PLACEPUBLISH has initialElementNumber=16; put 20 items and expand
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(new FacetItem("MD_PLACEPUBLISH:city" + i, false));
        }
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", items);
        facets.expandFacet("MD_PLACEPUBLISH");

        List<IFacetItem> result = facets.getLimitedFacetListForField("MD_PLACEPUBLISH");
        Assertions.assertEquals(20, result.size());
    }

    /**
     * @see SearchFacets#getLimitedFacetListForField(String)
     * @verifies return full facet list if list size less than default
     */
    @Test
    void getLimitedFacetListForField_shouldReturnFullFacetListIfListSizeLessThanDefault() {
        // MD_PLACEPUBLISH has initialElementNumber=16; put only 10 items
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            items.add(new FacetItem("MD_PLACEPUBLISH:city" + i, false));
        }
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", items);

        List<IFacetItem> result = facets.getLimitedFacetListForField("MD_PLACEPUBLISH");
        Assertions.assertEquals(10, result.size());
    }

    /**
     * @see SearchFacets#getLimitedFacetListForField(String)
     * @verifies return reduced facet list if list size larger than default
     */
    @Test
    void getLimitedFacetListForField_shouldReturnReducedFacetListIfListSizeLargerThanDefault() {
        // MD_PLACEPUBLISH has initialElementNumber=16; put 20 items, do NOT expand
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(new FacetItem("MD_PLACEPUBLISH:city" + i, false));
        }
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", items);

        List<IFacetItem> result = facets.getLimitedFacetListForField("MD_PLACEPUBLISH");
        // Should be trimmed to initialElementNumber=16
        Assertions.assertEquals(16, result.size());
    }

    /**
     * @see SearchFacets#getLimitedFacetListForField(String)
     * @verifies not contain currently used facets
     */
    @Test
    void getLimitedFacetListForField_shouldNotContainCurrentlyUsedFacets() {
        // Put 3 items in available facets and mark one as active
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        items.add(new FacetItem("MD_PLACEPUBLISH:cityA", false));
        items.add(new FacetItem("MD_PLACEPUBLISH:cityB", false));
        items.add(new FacetItem("MD_PLACEPUBLISH:cityC", false));
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", items);

        // Activate one facet so it becomes "currently used"
        facets.setActiveFacetString("MD_PLACEPUBLISH:cityB;;");

        List<IFacetItem> result = facets.getLimitedFacetListForField("MD_PLACEPUBLISH");
        // The active facet "cityB" should be removed from the available list
        Assertions.assertEquals(2, result.size());
        for (IFacetItem item : result) {
            Assertions.assertNotEquals("cityB", item.getValue());
        }
    }

    /**
     * Regression test for the production ArrayIndexOutOfBoundsException ("length -N is negative")
     * triggered by getAvailableFacetsForField mutating the shared list inside availableFacets.
     * Repeated calls must leave the underlying list untouched, otherwise concurrent render passes
     * on the session-scoped bean corrupt the ArrayList's internal state.
     *
     * @see SearchFacets#getAvailableFacetsForField(String, boolean)
     * @verifies not mutate the underlying list when excludeSelected is true
     */
    @Test
    void getAvailableFacetsForField_shouldNotMutateTheUnderlyingListWhenExcludeSelectedIsTrue() {
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        items.add(new FacetItem("MD_PLACEPUBLISH:cityA", false));
        items.add(new FacetItem("MD_PLACEPUBLISH:cityB", false));
        items.add(new FacetItem("MD_PLACEPUBLISH:cityC", false));
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", items);

        facets.setActiveFacetString("MD_PLACEPUBLISH:cityB;;");

        // Repeated calls used to permanently shrink the stored list (cityB removed each time).
        for (int i = 0; i < 5; i++) {
            facets.getAvailableFacetsForField("MD_PLACEPUBLISH", true);
        }

        Assertions.assertEquals(3, items.size(), "Underlying availableFacets list must not be mutated");
        Assertions.assertSame(items, facets.getAvailableFacets().get("MD_PLACEPUBLISH"));
    }

    // ====================== isDisplayFacetExpandLink tests ======================

    /**
     * @see SearchFacets#isDisplayFacetExpandLink(String)
     * @verifies return true if DC facet collapsed and has more elements than default
     */
    @Test
    void isDisplayFacetExpandLink_shouldReturnTrueIfDCFacetCollapsedAndHasMoreElementsThanDefault() {
        // DC has initialElementNumber=4; put 6 items, do NOT expand
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            items.add(new FacetItem("DC:val" + i, false));
        }
        facets.getAvailableFacets().put(SolrConstants.DC, items);

        Assertions.assertTrue(facets.isDisplayFacetExpandLink(SolrConstants.DC));
    }

    /**
     * @see SearchFacets#isDisplayFacetExpandLink(String)
     * @verifies return true if facet collapsed and has more elements than default
     */
    @Test
    void isDisplayFacetExpandLink_shouldReturnTrueIfFacetCollapsedAndHasMoreElementsThanDefault() {
        // MD_PLACEPUBLISH has initialElementNumber=16; put 20 items, do NOT expand
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(new FacetItem("MD_PLACEPUBLISH:city" + i, false));
        }
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", items);

        Assertions.assertTrue(facets.isDisplayFacetExpandLink("MD_PLACEPUBLISH"));
    }

    /**
     * @see SearchFacets#isDisplayFacetExpandLink(String)
     * @verifies return false if DC facet expanded
     */
    @Test
    void isDisplayFacetExpandLink_shouldReturnFalseIfDCFacetExpanded() {
        // DC has initialElementNumber=4; put 6 items, expand
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            items.add(new FacetItem("DC:val" + i, false));
        }
        facets.getAvailableFacets().put(SolrConstants.DC, items);
        facets.expandFacet(SolrConstants.DC);

        Assertions.assertFalse(facets.isDisplayFacetExpandLink(SolrConstants.DC));
    }

    /**
     * @see SearchFacets#isDisplayFacetExpandLink(String)
     * @verifies return false if facet expanded
     */
    @Test
    void isDisplayFacetExpandLink_shouldReturnFalseIfFacetExpanded() {
        // MD_PLACEPUBLISH has initialElementNumber=16; put 20 items, expand
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(new FacetItem("MD_PLACEPUBLISH:city" + i, false));
        }
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", items);
        facets.expandFacet("MD_PLACEPUBLISH");

        Assertions.assertFalse(facets.isDisplayFacetExpandLink("MD_PLACEPUBLISH"));
    }

    /**
     * @see SearchFacets#isDisplayFacetExpandLink(String)
     * @verifies return false if DC facet smaller than default
     */
    @Test
    void isDisplayFacetExpandLink_shouldReturnFalseIfDCFacetSmallerThanDefault() {
        // DC has initialElementNumber=4; put only 3 items
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            items.add(new FacetItem("DC:val" + i, false));
        }
        facets.getAvailableFacets().put(SolrConstants.DC, items);

        Assertions.assertFalse(facets.isDisplayFacetExpandLink(SolrConstants.DC));
    }

    /**
     * @see SearchFacets#isDisplayFacetExpandLink(String)
     * @verifies return false if facet smaller than default
     */
    @Test
    void isDisplayFacetExpandLink_shouldReturnFalseIfFacetSmallerThanDefault() {
        // MD_PLACEPUBLISH has initialElementNumber=16; put only 10 items
        SearchFacets facets = new SearchFacets();
        List<IFacetItem> items = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            items.add(new FacetItem("MD_PLACEPUBLISH:city" + i, false));
        }
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", items);

        Assertions.assertFalse(facets.isDisplayFacetExpandLink("MD_PLACEPUBLISH"));
    }

    // ====================== getAllFacetFields / getGeoFacetFields tests ======================

    /**
     * @see SearchFacets#getAllFacetFields()
     * @verifies return all configured facet fields in configuration order
     */
    @Test
    void getAllFacetFields_shouldReturnAllConfiguredFacetFieldsInConfigurationOrder() {
        SearchFacets facets = new SearchFacets();
        List<String> result = facets.getAllFacetFields();
        assertEquals(List.of("DC", "YEAR", "MD_CREATOR", "MD_PLACEPUBLISH", "WKT_COORDS", "MD_PERSON", "BOOL_HASIMAGES", "DC_DYNAMIC"), result);
    }

    /**
     * @see SearchFacets#getGeoFacetFields()
     * @verifies return all geo facet fields
     */
    @Test
    void getGeoFacetFields_shouldReturnAllGeoFacetFields() {
        SearchFacets facets = new SearchFacets();
        assertEquals(List.of("WKT_COORDS"), facets.getGeoFacetFields());
    }

    // ====================== getAllAvailableFacets tests ======================

    /**
     * @see SearchFacets#getAllAvailableFacets()
     * @verifies return all facet items in correct order
     */
    @Test
    void getAllAvailableFacets_shouldReturnAllFacetItemsInCorrectOrder() {
        // The test config defines these facet fields in order:
        // DC (hierarchical), YEAR (range), MD_CREATOR (hierarchical), MD_PLACEPUBLISH (regular),
        // WKT_COORDS (geo), MD_PERSON (skipInWidget), BOOL_HASIMAGES (boolean)
        // getAllAvailableFacets returns types "", "boolean", "hierarchical" and excludes skipInWidget.
        // So expected fields in order: DC, MD_CREATOR, MD_PLACEPUBLISH, BOOL_HASIMAGES
        SearchFacets facets = new SearchFacets();
        facets.getAvailableFacets().put(SolrConstants.DC, new ArrayList<>(Collections.singletonList(new FacetItem("DC:collection1", false))));
        facets.getAvailableFacets().put("YEAR", new ArrayList<>(Collections.singletonList(new FacetItem("YEAR:2020", false))));
        facets.getAvailableFacets().put("MD_CREATOR", new ArrayList<>(Collections.singletonList(new FacetItem("MD_CREATOR:author1", false))));
        facets.getAvailableFacets().put("MD_PLACEPUBLISH", new ArrayList<>(Collections.singletonList(new FacetItem("MD_PLACEPUBLISH:Berlin", false))));
        facets.getAvailableFacets().put("WKT_COORDS", new ArrayList<>(Collections.singletonList(new FacetItem("WKT_COORDS:point", false))));
        facets.getAvailableFacets().put("BOOL_HASIMAGES", new ArrayList<>(Collections.singletonList(new FacetItem("BOOL_HASIMAGES:true", false))));

        Map<String, List<IFacetItem>> result = facets.getAllAvailableFacets();

        // YEAR (range), WKT_COORDS (geo), and MD_PERSON (skipInWidget) should be excluded
        Assertions.assertFalse(result.containsKey("YEAR"), "Range field YEAR should not be included");
        Assertions.assertFalse(result.containsKey("WKT_COORDS"), "Geo field WKT_COORDS should not be included");

        // Verify the returned map contains the expected fields
        Assertions.assertTrue(result.containsKey(SolrConstants.DC));
        Assertions.assertTrue(result.containsKey("MD_CREATOR"));
        Assertions.assertTrue(result.containsKey("MD_PLACEPUBLISH"));
        Assertions.assertTrue(result.containsKey("BOOL_HASIMAGES"));

        // Verify the order matches the configuration order (LinkedHashMap preserves insertion order)
        List<String> keys = new ArrayList<>(result.keySet());
        Assertions.assertEquals(SolrConstants.DC, keys.get(0));
        Assertions.assertEquals("MD_CREATOR", keys.get(1));
        Assertions.assertEquals("MD_PLACEPUBLISH", keys.get(2));
        Assertions.assertEquals("BOOL_HASIMAGES", keys.get(3));
    }
}
