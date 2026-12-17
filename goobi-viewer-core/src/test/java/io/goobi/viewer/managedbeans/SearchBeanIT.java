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
package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.search.AdvancedSearchFieldConfiguration;
import io.goobi.viewer.model.search.AdvancedSearchOrigin;
import io.goobi.viewer.model.search.FacetItem;
import io.goobi.viewer.model.search.IFacetItem;
import io.goobi.viewer.model.search.Search;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchFacets;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.search.SearchQueryItem;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.model.search.SearchResultGroup;
import io.goobi.viewer.model.search.SearchSortingOption;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.ViewManager;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;

class SearchBeanIT extends AbstractDatabaseAndSolrEnabledTest {

    private SearchBean searchBean;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        searchBean = new SearchBean();
    }

    /**
     * @see SearchBean#hasGeoLocationHits()
     * @verifies return true if current search has geo location hits
     */
    @Test
    void hasGeoLocationHits_shouldReturnTrueIfCurrentSearchHasGeoLocationHits() {
        searchBean.setCurrentSearch(createSearchWithGeoLocationHits(true));
        Assertions.assertTrue(searchBean.hasGeoLocationHits());
    }

    /**
     * @see SearchBean#hasGeoLocationHits()
     * @verifies return false if current search has no geo location hits
     */
    @Test
    void hasGeoLocationHits_shouldReturnFalseIfCurrentSearchHasNoGeoLocationHits() {
        searchBean.setCurrentSearch(createSearchWithGeoLocationHits(false));
        Assertions.assertFalse(searchBean.hasGeoLocationHits());
    }

    private static Search createSearchWithGeoLocationHits(boolean hasGeoLocationHits) {
        SearchResultGroup group = new SearchResultGroup("_DEFAULT", "", 0);
        group.setHasGeoLocationHits(hasGeoLocationHits);
        Search search = new Search();
        search.setResultGroups(new ArrayList<>(List.of(group)));
        return search;
    }

    /**
     * @see SearchBean#clearSearchItemLists()
     * @verifies empty the advanced search select items map
     */
    @Test
    void clearSearchItemLists_shouldEmptyTheAdvancedSearchSelectItemsMap() throws Exception {
        searchBean.getAdvancedSearchSelectItems(SolrConstants.DOCSTRCT, "en", false);
        Assertions.assertFalse(searchBean.getAdvancedSearchSelectItems().isEmpty());
        searchBean.clearSearchItemLists();
        Assertions.assertTrue(searchBean.getAdvancedSearchSelectItems().isEmpty());
    }

    /**
     * @see SearchBean#resetSimpleSearchParameters()
     * @verifies clear searchString to empty and searchStringForUrl to dash
     */
    @Test
    void resetSimpleSearchParameters_shouldClearSearchStringToEmptyAndSearchStringForUrlToDash() {
        searchBean.setSearchString("test");
        assertEquals("test", searchBean.getSearchString());
        assertEquals("test", searchBean.getSearchStringForUrl());

        searchBean.resetSimpleSearchParameters();
        assertEquals("", searchBean.getSearchString());
        assertEquals("-", searchBean.getSearchStringForUrl());
    }

    /**
     * @see SearchBean#resetAdvancedSearchParameters()
     * @verifies reinitialize advanced search query group with three default query items
     */
    @Test
    void resetAdvancedSearchParameters_shouldReinitializeAdvancedSearchQueryGroupWithThreeDefaultQueryItems() {
        searchBean.resetAdvancedSearchParameters();
        assertEquals(3, searchBean.getAdvancedSearchQueryGroup().getQueryItems().size());
    }

    /**
     * @see SearchBean#resetAdvancedSearchParameters()
     * @verifies preserve active DC facet value in the DC query item after reset
     */
    @Test
    void resetAdvancedSearchParameters_shouldPreserveActiveDCFacetValueInTheDCQueryItemAfterReset() {
        searchBean.getFacets().setActiveFacetString("DC:col");

        searchBean.resetAdvancedSearchParameters();
        assertEquals(3, searchBean.getAdvancedSearchQueryGroup().getQueryItems().size());
        SearchQueryItem dcItem = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        for (SearchQueryItem item : searchBean.getAdvancedSearchQueryGroup().getQueryItems()) {
            if (SolrConstants.DC.equals(item.getField())) {
                dcItem = item;
                break;
            }
        }
        Assertions.assertNotNull(dcItem);
        assertEquals("col", dcItem.getValue());
    }

    /**
     * @see SearchBean#resetSearchInCurrentItemTerm()
     * @verifies clear the search in current item term
     */
    @Test
    void resetSearchInCurrentItemTerm_shouldClearTheSearchInCurrentItemTerm() {
        searchBean.resetAdvancedSearchParameters();
        assertEquals(3, searchBean.getAdvancedSearchQueryGroup().getQueryItems().size());
        searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1).setValue("foo");
        assertEquals("foo", searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1).getValue());

        searchBean.resetSearchInCurrentItemTerm();
        assertEquals("", searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1).getValue());
    }

    /**
     * @see SearchBean#setAdvancedSearchFieldTemplate(String)
     * @verifies not reset query items when template unchanged
     */
    @Test
    void setAdvancedSearchFieldTemplate_shouldNotResetQueryItemsWhenTemplateUnchanged() {
        // Establish the default template ("-" resolves to the default template name)
        searchBean.setAdvancedSearchFieldTemplate("-");
        // Enter a value into the first query item
        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setField("MD_TITLE");
        item.setValue("foo");

        // Returning to the advanced search form passes "-" again (see searchAdvanced2 mapping / back link).
        // Since the template is already the default, this must NOT wipe the entered query items.
        searchBean.setAdvancedSearchFieldTemplate("-");

        SearchQueryItem preserved = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        assertEquals("MD_TITLE", preserved.getField());
        assertEquals("foo", preserved.getValue());
    }

    /**
     * @see SearchBean#resetSearchAction()
     * @verifies return correct Pretty URL ID
     */
    @Test
    void resetSearchAction_shouldReturnCorrectPrettyURLID() {
        DataManager.getInstance().getConfiguration().overrideValue("search.advanced[@enabled]", true);
        DataManager.getInstance().getConfiguration().overrideValue("search.calendar[@enabled]", true);

        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_REGULAR);
        assertEquals("pretty:search", searchBean.resetSearchAction());
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_ADVANCED);
        assertEquals("pretty:searchadvanced", searchBean.resetSearchAction());
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_CALENDAR);
        assertEquals("pretty:searchcalendar", searchBean.resetSearchAction());
    }

    /**
     * @verifies set collection item correctly
     */
    @Test
    void mirrorAdvancedSearchCurrentCollection_shouldSetCollectionItemCorrectly() {
        searchBean.resetAdvancedSearchParameters();
        assertEquals(3, searchBean.getAdvancedSearchQueryGroup().getQueryItems().size());
        SearchQueryItem dcItem = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        for (SearchQueryItem item : searchBean.getAdvancedSearchQueryGroup().getQueryItems()) {
            if (SolrConstants.DC.equals(item.getField())) {
                dcItem = item;
                break;
            }
        }
        Assertions.assertNotNull(dcItem);
        assertTrue(StringUtils.isEmpty(dcItem.getValue()));

        searchBean.getFacets().setActiveFacetString("DC:a");
        searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();
        assertEquals("a", dcItem.getValue());
    }

    /**
     * @verifies reset collection item correctly
     */
    @Test
    void mirrorAdvancedSearchCurrentCollection_shouldResetCollectionItemCorrectly() {
        searchBean.resetAdvancedSearchParameters();
        assertEquals(3, searchBean.getAdvancedSearchQueryGroup().getQueryItems().size());
        SearchQueryItem dcItem = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        for (SearchQueryItem item : searchBean.getAdvancedSearchQueryGroup().getQueryItems()) {
            if (SolrConstants.DC.equals(item.getField())) {
                dcItem = item;
                break;
            }
        }
        Assertions.assertNotNull(dcItem);
        assertTrue(StringUtils.isEmpty(dcItem.getValue()));

        searchBean.getFacets().setActiveFacetString("DC:a");
        searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();
        assertEquals("a", dcItem.getValue());
        searchBean.getFacets().setActiveFacetString("-");
        searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();
        assertEquals(SolrConstants.DC, dcItem.getField());
        Assertions.assertNull(dcItem.getValue());
    }

    /**
     * @see SearchBean#mirrorAdvancedSearchCurrentHierarchicalFacets()
     * @verifies copy active hierarchical facet values into corresponding advanced search query items
     */
    @Test
    void mirrorAdvancedSearchCurrentHierarchicalFacets_shouldCopyActiveHierarchicalFacetValuesIntoCorrespondingAdvancedSearchQueryItems() {
        searchBean.resetAdvancedSearchParameters();
        assertEquals(3, searchBean.getAdvancedSearchQueryGroup().getQueryItems().size());
        SearchQueryItem item1 = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        SearchQueryItem item2 = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);

        item1.setField(SolrConstants.DC);
        searchBean.getFacets().setActiveFacetString("DC:a;;DC:b");
        searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();
        assertEquals(2, searchBean.getFacets().getActiveFacets().size());
        assertEquals(SolrConstants.DC, item1.getField());
        assertEquals("a", item1.getValue());
        assertEquals(SolrConstants.DC, item2.getField());
        assertEquals("b", item2.getValue());
    }

    /**
     * @see SearchBean#mirrorAdvancedSearchCurrentHierarchicalFacets()
     * @verifies not replace query items already in use
     */
    @Test
    void mirrorAdvancedSearchCurrentHierarchicalFacets_shouldNotReplaceQueryItemsAlreadyInUse() {
        searchBean.resetAdvancedSearchParameters();
        SearchQueryItem item1 = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        SearchQueryItem item2 = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
        SearchQueryItem item3 = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(2);

        item1.setField("MD_TITLE");
        item1.setValue("text");
        searchBean.getFacets().setActiveFacetString("DC:a;;DC:b");
        searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();
        assertEquals("MD_TITLE", item1.getField());
        assertEquals("text", item1.getValue());
        assertEquals(SolrConstants.DC, item2.getField());
        assertEquals("a", item2.getValue());
        assertEquals(SolrConstants.DC, item3.getField());
        assertEquals("b", item3.getValue());
    }

    /**
     * @see SearchBean#mirrorAdvancedSearchCurrentHierarchicalFacets()
     * @verifies not add identical hierarchical query items
     */
    @Test
    void mirrorAdvancedSearchCurrentHierarchicalFacets_shouldNotAddIdenticalHierarchicalQueryItems() {
        searchBean.resetAdvancedSearchParameters();
        SearchQueryItem item1 = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);

        item1.setField(SolrConstants.DC);
        item1.setValue("foo");
        searchBean.getFacets().setActiveFacetString("DC:foo;;DC:foo");
        searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();
        // There should be no second query item generated for the other DC:foo
        assertEquals(3, searchBean.getAdvancedSearchQueryGroup().getQueryItems().size());
        assertEquals(SolrConstants.DC, item1.getField());
        assertEquals("foo", item1.getValue());
    }

    /**
     * @verifies change nothing if facet already exists in query items
     */
    @Test
    void mirrorAdvancedSearchCurrentHierarchicalFacets_shouldChangeNothingIfFacetAlreadyExistsInQueryItems() {
        searchBean.resetAdvancedSearchParameters();
        SearchQueryItem item1 = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);

        // DC value in the first item
        item1.setField(SolrConstants.DC);
        item1.setValue("foo");
        searchBean.getFacets().setActiveFacetString("DC:foo");
        searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();

        // The other DC item should not have the value set
        SearchQueryItem dcItem = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        for (SearchQueryItem item : searchBean.getAdvancedSearchQueryGroup().getQueryItems()) {
            if (SolrConstants.DC.equals(item.getField()) && !item.equals(item1)) {
                dcItem = item;
                break;
            }
        }
        Assertions.assertNotNull(dcItem);
        assertTrue(StringUtils.isEmpty(dcItem.getValue()));
    }

    /**
     * @see SearchBean#mirrorAdvancedSearchCurrentHierarchicalFacets()
     * @verifies add extra search query item if all items full
     */
    @Test
    void mirrorAdvancedSearchCurrentHierarchicalFacets_shouldAddExtraSearchQueryItemIfAllItemsFull() {
        searchBean.resetAdvancedSearchParameters();
        List<SearchQueryItem> items = searchBean.getAdvancedSearchQueryGroup().getQueryItems();
        int initialSize = items.size();

        // Occupy all existing items so none can be re-used for a new facet
        for (SearchQueryItem item : new java.util.ArrayList<>(items)) {
            item.setField(SolrConstants.DC);
            item.setValue("occupied");
        }

        // One DC facet whose value does not match any occupied item → a new item must be created
        searchBean.getFacets().setActiveFacetString("DC:newValue");
        searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();

        assertEquals(initialSize + 1, searchBean.getAdvancedSearchQueryGroup().getQueryItems().size());
        SearchQueryItem newItem = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(initialSize);
        assertEquals(SolrConstants.DC, newItem.getField());
        assertEquals("newValue", newItem.getValue());
    }

    /**
     * @verifies not throw CME when called concurrently
     */
    @Test
    void mirrorAdvancedSearchCurrentHierarchicalFacets_shouldNotThrowCMEWhenCalledConcurrently() throws Exception {
        // SearchBean is @SessionScoped: multiple request threads share the same instance.
        // Before the fix, iterating the live queryItems list while another thread (or a prior
        // outer-loop iteration) added a new SearchQueryItem caused a ConcurrentModificationException.
        searchBean.resetAdvancedSearchParameters();

        // Occupy all existing items to force new item creation (the add path that caused the CME)
        for (SearchQueryItem item : new java.util.ArrayList<>(searchBean.getAdvancedSearchQueryGroup().getQueryItems())) {
            item.setField(SolrConstants.DC);
            item.setValue("occupied");
        }
        searchBean.getFacets().setActiveFacetString("DC:a;;DC:b;;DC:c;;DC:d;;DC:e");

        int threadCount = 10;
        AtomicReference<Throwable> caught = new AtomicReference<>();
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);

        for (int i = 0; i < threadCount; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets();
                } catch (Throwable t) {
                    caught.compareAndSet(null, t);
                }
            });
        }

        ready.await();
        start.countDown();
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.SECONDS);

        Assertions.assertNull(caught.get(), "mirrorAdvancedSearchCurrentHierarchicalFacets() must not throw under concurrent access");
    }

    /**
     * @see SearchBean#mirrorAdvancedSearchCurrentHierarchicalFacets()
     * @verifies not throw NPE when queryItems contains null elements
     */
    @Test
    void mirrorAdvancedSearchCurrentHierarchicalFacets_shouldNotThrowNPEWhenQueryItemsContainsNullElements() {
        searchBean.resetAdvancedSearchParameters();
        // Simulate the race condition in which init()'s clear() races with the ArrayList copy
        // constructor: clear() nulls backing-array slots before resetting size, so a concurrent
        // new ArrayList<>(list) can capture null elements. Inject one directly to reproduce the
        // failure path without needing actual thread-timing.
        searchBean.getAdvancedSearchQueryGroup().getQueryItems().add(null);
        searchBean.getFacets().setActiveFacetString("DC:a");
        Assertions.assertDoesNotThrow(() -> searchBean.mirrorAdvancedSearchCurrentHierarchicalFacets());
    }

    /**
     * @see SearchBean#generateSimpleSearchString(String)
     * @verifies generate phrase search query without filter correctly
     */
    @Test
    void generateSimpleSearchString_shouldGeneratePhraseSearchQueryWithoutFilterCorrectly() {
        searchBean.generateSimpleSearchString("\"foo bar\"");
        assertEquals(
                "SUPERDEFAULT:(\"foo bar\") OR SUPERFULLTEXT:(\"foo bar\") OR SUPERUGCTERMS:(\"foo bar\") OR SUPERSEARCHTERMS_ARCHIVE:(\"foo bar\")"
                        + " OR DEFAULT:(\"foo bar\") OR FULLTEXT:(\"foo bar\") OR NORMDATATERMS:(\"foo bar\") OR UGCTERMS:(\"foo bar\") OR ANNOTATION_TEXT:(\"foo bar\")"
                        + " OR SEARCHTERMS_ARCHIVE:(\"foo bar\") OR CMS_TEXT_ALL:(\"foo bar\")",
                searchBean.getSearchStringInternal());
    }

    /**
     * @see SearchBean#generateSimpleSearchString(String)
     * @verifies generate phrase search query with specific filter correctly
     */
    @Test
    void generateSimpleSearchString_shouldGeneratePhraseSearchQueryWithSpecificFilterCorrectly() {
        searchBean.setCurrentSearchFilterString("filter_FULLTEXT");
        searchBean.generateSimpleSearchString("\"foo bar\"");
        assertEquals("SUPERFULLTEXT:(\"foo bar\") OR FULLTEXT:(\"foo bar\")", searchBean.getSearchStringInternal());
    }

    /**
     * @see SearchBean#generateSimpleSearchString(String)
     * @verifies generate non-phrase search query without filter correctly
     */
    @Test
    void generateSimpleSearchString_shouldGenerateNonphraseSearchQueryWithoutFilterCorrectly() {
        searchBean.generateSimpleSearchString("foo bar");
        assertEquals(
                "SUPERDEFAULT:(foo AND bar) SUPERFULLTEXT:(foo AND bar) SUPERUGCTERMS:(foo AND bar) SUPERSEARCHTERMS_ARCHIVE:(foo AND bar)"
                        + " DEFAULT:(foo AND bar) FULLTEXT:(foo AND bar) NORMDATATERMS:(foo AND bar) UGCTERMS:(foo AND bar) ANNOTATION_TEXT:(foo AND bar)"
                        + " SEARCHTERMS_ARCHIVE:(foo AND bar) CMS_TEXT_ALL:(foo AND bar)",
                searchBean.getSearchStringInternal());
    }

    /**
     * @see SearchBean#generateSimpleSearchString(String)
     * @verifies generate non-phrase search query with specific filter correctly
     */
    @Test
    void generateSimpleSearchString_shouldGenerateNonphraseSearchQueryWithSpecificFilterCorrectly() {
        searchBean.setCurrentSearchFilterString("filter_FULLTEXT");
        searchBean.generateSimpleSearchString("foo bar");
        assertEquals("SUPERFULLTEXT:(foo AND bar) OR FULLTEXT:(foo AND bar)", searchBean.getSearchStringInternal());
    }

    /**
     * @see SearchBean#generateSimpleSearchString(String)
     * @verifies add proximity search token correctly
     */
    @Test
    void generateSimpleSearchString_shouldAddProximitySearchTokenCorrectly() {
        // All
        searchBean.generateSimpleSearchString("\"foo bar\"~20");
        Assertions.assertTrue(searchBean.getSearchStringInternal().contains("SUPERFULLTEXT:(\"foo bar\"~20)"));
        Assertions.assertTrue(searchBean.getSearchStringInternal().contains(" FULLTEXT:(\"foo bar\"~20)"));

        // Just full-text
        searchBean.setCurrentSearchFilterString("filter_FULLTEXT");
        searchBean.generateSimpleSearchString("\"foo bar\"~20");
        assertEquals("SUPERFULLTEXT:(\"foo bar\"~20) OR FULLTEXT:(\"foo bar\"~20)", searchBean.getSearchStringInternal());
    }

    /**
     * @see SearchBean#generateSimpleSearchString(String)
     * @verifies reset exactSearchString if input empty
     */
    @Test
    void generateSimpleSearchString_shouldResetExactSearchStringIfInputEmpty() {
        searchBean.setExactSearchString("PI:*");
        assertEquals("PI%3A*", searchBean.getExactSearchString());
        searchBean.generateSimpleSearchString("");
        assertEquals("-", searchBean.getExactSearchString());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery()
     * @verifies construct query correctly
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldConstructQueryCorrectly() {
        searchBean.resetAdvancedSearchParameters();

        // First group
        {
            // OR-operator, search in all fields
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
            item.setOperator(SearchItemOperator.OR);
            item.setField(SearchHelper.SEARCH_FILTER_ALL.getField());
            item.setValue("foo bar");
        }
        {
            // AND-operator, search in MD_TITLE with negation
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
            item.setOperator(SearchItemOperator.AND);
            item.setField("MD_TITLE");
            item.setValue("bla \"blup\" -nein");
        }

        assertEquals("((SUPERDEFAULT:(foo bar) SUPERFULLTEXT:(foo bar) SUPERUGCTERMS:(foo bar) SUPERSEARCHTERMS_ARCHIVE:(foo bar)"
                + " DEFAULT:(foo bar) FULLTEXT:(foo bar) NORMDATATERMS:(foo bar) UGCTERMS:(foo bar) ANNOTATION_TEXT:(foo bar) SEARCHTERMS_ARCHIVE:(foo bar)"
                + " CMS_TEXT_ALL:(foo bar)) +(MD_TITLE:(bla AND \\\"blup\\\" -nein)))",
                searchBean.generateAdvancedSearchMainQuery());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery()
     * @verifies build topstruct exclusion filter query for non-hierarchical NOT item
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldBuildTopstructExclusionForNonHierarchicalNOT() {
        searchBean.resetAdvancedSearchParameters();

        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setOperator(SearchItemOperator.NOT);
        item.setField("MD_TITLE");
        item.setValue("foo");

        String query = searchBean.generateAdvancedSearchMainQuery();
        // The inline negation stays in the stored query so the NOT operator round-trips on reload/bookmark
        Assertions.assertTrue(query.contains("-(MD_TITLE:(foo))"), query);
        // The actual work-level exclusion is a separate topstruct-join filter query
        assertEquals("(*:* -" + IndexAccess.filtered().joinQuery(SolrConstants.PI_TOPSTRUCT, SolrConstants.PI, "(MD_TITLE:(foo))") + ")",
                searchBean.getAdvancedSearchNegationFilterQuery());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery()
     * @verifies not build exclusion filter query when no NOT items present
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldNotBuildExclusionFilterQueryWhenNoNOTItems() {
        searchBean.resetAdvancedSearchParameters();

        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setOperator(SearchItemOperator.AND);
        item.setField("MD_TITLE");
        item.setValue("foo");

        searchBean.generateAdvancedSearchMainQuery();
        Assertions.assertNull(searchBean.getAdvancedSearchNegationFilterQuery());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery()
     * @verifies include only NOT items in exclusion filter query for a mixed group
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldIncludeOnlyNOTItemsInExclusionFilterQuery() {
        searchBean.resetAdvancedSearchParameters();

        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
            item.setOperator(SearchItemOperator.AND);
            item.setField("MD_TITLE");
            item.setValue("foo");
        }
        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
            item.setOperator(SearchItemOperator.NOT);
            item.setField("MD_AUTHOR");
            item.setValue("bar");
        }

        searchBean.generateAdvancedSearchMainQuery();
        assertEquals("(*:* -" + IndexAccess.filtered().joinQuery(SolrConstants.PI_TOPSTRUCT, SolrConstants.PI, "(MD_AUTHOR:(bar))") + ")",
                searchBean.getAdvancedSearchNegationFilterQuery());
        // The positive AND item must not leak into the exclusion filter query
        Assertions.assertFalse(searchBean.getAdvancedSearchNegationFilterQuery().contains("MD_TITLE"));
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery()
     * @verifies escape quotes in exclusion filter query for a phrase NOT item
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldEscapeQuotesInExclusionFilterQueryForPhrase() {
        searchBean.resetAdvancedSearchParameters();

        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setOperator(SearchItemOperator.NOT);
        item.setField("MD_TITLE");
        item.setValue("\"foo bar\"");

        searchBean.generateAdvancedSearchMainQuery();
        String negation = searchBean.getAdvancedSearchNegationFilterQuery();
        Assertions.assertTrue(negation.startsWith("(*:* -_query_:\"{!join from=PI_TOPSTRUCT to=PI}"), negation);
        // Inner double quotes from the phrase must be backslash-escaped so the _query_ string literal stays valid
        Assertions.assertTrue(negation.contains("\\\""), negation);
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies construct query info correctly
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldConstructQueryInfoCorrectly() {
        searchBean.resetAdvancedSearchParameters();

        // First group
        {
            // OR-operator, search in all fields
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
            item.setOperator(SearchItemOperator.OR);
            item.setField(SearchHelper.SEARCH_FILTER_ALL.getField());
            item.setValue("monograph"); // should NOT be translated
        }
        {
            // AND-operator, search in MD_TITLE with negation
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
            item.setOperator(SearchItemOperator.AND);
            item.setField("MD_TITLE");
            item.setValue("bla \"blup\" -nein");
        }
        {
            // NOT-operator, search in DOCSTRCT with negation
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(2);
            item.setOperator(SearchItemOperator.NOT);
            item.setField("DOCSTRCT");
            item.setValue("monograph"); // should be translated
        }

        searchBean.generateAdvancedSearchMainQuery();
        assertEquals("OR (Global search: monograph) AND (Title: bla &quot;blup&quot; -nein) NOT (Structure type: Monograph)",
                searchBean.getAdvancedSearchQueryInfo());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery()
     * @verifies include both range bounds in query info
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldIncludeBothRangeBoundsInQueryInfo() {
        searchBean.resetAdvancedSearchParameters();

        // CALENDAR_DAY is searched as a range even without range/datepicker config (e.g. calendar TocView search)
        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("01.01.1995");
        item.setValue2("31.12.1995");

        searchBean.generateAdvancedSearchMainQuery();
        String info = searchBean.getAdvancedSearchQueryInfo();
        Assertions.assertTrue(info.contains("[01.01.1995 - 31.12.1995]"), info);
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery()
     * @verifies include both range bounds in query info for NOT item
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldIncludeBothRangeBoundsInQueryInfoForNOTItem() {
        searchBean.resetAdvancedSearchParameters();

        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setOperator(SearchItemOperator.NOT);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("01.01.1995");
        item.setValue2("31.12.1995");

        searchBean.generateAdvancedSearchMainQuery();
        String info = searchBean.getAdvancedSearchQueryInfo();
        Assertions.assertTrue(info.contains("[01.01.1995 - 31.12.1995]"), info);
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies add multiple facets for the same field correctly
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldAddMultipleFacetsForTheSameFieldCorrectly() throws Exception {
        searchBean.resetAdvancedSearchParameters();

        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
            item.setField(SolrConstants.DC);
            item.setValue("foo");
            Assertions.assertTrue(item.isHierarchical());
        }
        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
            item.setField(SolrConstants.DC);
            item.setValue("bar");
            Assertions.assertTrue(item.isHierarchical());
        }
        searchBean.generateAdvancedSearchMainQuery();

        assertEquals(URLEncoder.encode(SolrConstants.DC + ":foo;;" + SolrConstants.DC + ":bar;;", StringTools.DEFAULT_ENCODING),
                searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies add hierarchical NOT item as an exclusion facet
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldAddHierarchicalNOTItemAsExclusionFacet() throws Exception {
        searchBean.resetAdvancedSearchParameters();

        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setOperator(SearchItemOperator.NOT);
        item.setField(SolrConstants.DC);
        item.setValue("foo");
        Assertions.assertTrue(item.isHierarchical());

        searchBean.generateAdvancedSearchMainQuery();

        assertEquals(URLEncoder.encode(FacetItem.EXCLUDE_PREFIX + SolrConstants.DC + ":foo;;", StringTools.DEFAULT_ENCODING),
                searchBean.getFacets().getActiveFacetString());
        List<IFacetItem> activeFacets = searchBean.getFacets().getActiveFacets();
        Assertions.assertEquals(1, activeFacets.size());
        Assertions.assertTrue(activeFacets.get(0).isExcluded());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies add multiple facets for the same field correctly if field already in active facets
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldAddMultipleFacetsForTheSameFieldCorrectlyIfFieldAlreadyInActiveFacets() throws Exception {
        searchBean.resetAdvancedSearchParameters();
        searchBean.getFacets().setActiveFacetString(SolrConstants.DC + ":foo;;"); // current facet string already contains this field

        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
            item.setField(SolrConstants.DC);
            item.setValue("foo");
            Assertions.assertTrue(item.isHierarchical());
        }
        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
            item.setField(SolrConstants.DC);
            item.setValue("bar");
            Assertions.assertTrue(item.isHierarchical());
        }
        searchBean.generateAdvancedSearchMainQuery();

        assertEquals(URLEncoder.encode(SolrConstants.DC + ":foo;;" + SolrConstants.DC + ":bar;;", StringTools.DEFAULT_ENCODING),
                searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies only add identical facets once
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldOnlyAddIdenticalFacetsOnce() throws Exception {
        searchBean.resetAdvancedSearchParameters();

        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
            item.setField(SolrConstants.DC);
            item.setValue("foo");
            Assertions.assertTrue(item.isHierarchical());
        }
        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
            item.setField(SolrConstants.DC);
            item.setValue("foo");
            Assertions.assertTrue(item.isHierarchical());
        }
        searchBean.generateAdvancedSearchMainQuery();

        assertEquals(URLEncoder.encode(SolrConstants.DC + ":foo;;", StringTools.DEFAULT_ENCODING),
                searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies not add more facets if field value combo already in active facets
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldNotAddMoreFacetsIfFieldValueComboAlreadyInActiveFacets() throws Exception {
        searchBean.resetAdvancedSearchParameters();

        searchBean.getFacets().setActiveFacetString(SolrConstants.DC + ":foo;;");

        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
            item.setField(SolrConstants.DC);
            item.setValue("foo");
            Assertions.assertTrue(item.isHierarchical());
        }
        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
            item.setField(SolrConstants.DC);
            item.setValue("foo");
            Assertions.assertTrue(item.isHierarchical());
        }
        searchBean.generateAdvancedSearchMainQuery();

        assertEquals(URLEncoder.encode(SolrConstants.DC + ":foo;;", StringTools.DEFAULT_ENCODING),
                searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies not replace obsolete facets with duplicates
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldNotReplaceObsoleteFacetsWithDuplicates() throws Exception {
        searchBean.resetAdvancedSearchParameters();

        // Current facets are DC:foo and DC:bar
        searchBean.getFacets().setActiveFacetString(SolrConstants.DC + ":foo;;" + SolrConstants.DC + ":bar;;");

        // Passing DC:foo and DC:foo from the advanced search
        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
            item.setField(SolrConstants.DC);
            item.setValue("foo");
            Assertions.assertTrue(item.isHierarchical());
        }
        {
            SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(1);
            item.setField(SolrConstants.DC);
            item.setValue("foo");
            Assertions.assertTrue(item.isHierarchical());
        }
        searchBean.generateAdvancedSearchMainQuery();

        // Only one DC:foo should be in the facets
        assertEquals(URLEncoder.encode(SolrConstants.DC + ":foo;;", StringTools.DEFAULT_ENCODING),
                searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies remove facets that are not matched among query items
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldRemoveFacetsThatAreNotMatchedAmongQueryItems() throws Exception {
        searchBean.resetAdvancedSearchParameters();

        searchBean.getFacets().setActiveFacetString(SolrConstants.DC + ":foo;;" + SolrConstants.DC + ":bar;;");
        assertEquals(2, searchBean.getFacets().getActiveFacets().size());
        Assertions.assertTrue(searchBean.getFacets().getActiveFacets().get(0).isHierarchial());

        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setField(SolrConstants.DC);
        item.setValue("foo");

        searchBean.generateAdvancedSearchMainQuery();

        assertEquals(URLEncoder.encode(SolrConstants.DC + ":foo;;", StringTools.DEFAULT_ENCODING),
                searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#generateAdvancedSearchMainQuery(boolean)
     * @verifies remove facets for hierarchical field when value is deselected
     */
    @Test
    void generateAdvancedSearchMainQuery_shouldRemoveFacetsForHierarchicalFieldWhenValueIsDeselected() throws Exception {
        searchBean.resetAdvancedSearchParameters();

        searchBean.getFacets().setActiveFacetString(SolrConstants.DC + ":foo;;");
        assertEquals(1, searchBean.getFacets().getActiveFacets().size());
        Assertions.assertTrue(searchBean.getFacets().getActiveFacets().get(0).isHierarchial());

        SearchQueryItem item = searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0);
        item.setField(SolrConstants.DC);
        item.setValue("");

        searchBean.generateAdvancedSearchMainQuery();

        assertEquals("-", searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#getSearchUrl()
     * @verifies return correct url
     */
    @Test
    void getSearchUrl_shouldReturnCorrectUrl() {
        NavigationHelper nh = new NavigationHelper();
        searchBean.setNavigationHelper(nh);

        searchBean.setActiveSearchTypeTest(SearchHelper.SEARCH_TYPE_ADVANCED);
        assertEquals(nh.getAdvancedSearchUrl(), searchBean.getSearchUrl());

        searchBean.setActiveSearchTypeTest(SearchHelper.SEARCH_TYPE_REGULAR);
        assertEquals(nh.getSearchUrl(), searchBean.getSearchUrl());
    }

    /**
     * @see SearchBean#getSearchUrl()
     * @verifies return null if navigationHelper is null
     */
    @Test
    void getSearchUrl_shouldReturnNullIfNavigationHelperIsNull() {
        Assertions.assertNull(searchBean.getSearchUrl());
    }

    /**
     * @see SearchBean#increaseCurrentHitIndex()
     * @verifies increase hit index by operand value within bounds
     */
    @Test
    void increaseCurrentHitIndex_shouldIncreaseHitIndexByOperandValueWithinBounds() {
        searchBean.setCurrentSearch(new Search());
        searchBean.getCurrentSearch().setHitsCount(10);

        // Regular case
        searchBean.setHitIndexOperand(1);
        searchBean.setCurrentHitIndex(6);
        searchBean.increaseCurrentHitIndex();
        assertEquals(7, searchBean.getCurrentHitIndex());

        // Edge case (min)
        searchBean.setHitIndexOperand(1);
        searchBean.setCurrentHitIndex(0);
        searchBean.increaseCurrentHitIndex();
        assertEquals(1, searchBean.getCurrentHitIndex());

        // Edge case (max)
        searchBean.setHitIndexOperand(1);
        searchBean.setCurrentHitIndex(8);
        searchBean.increaseCurrentHitIndex();
        assertEquals(9, searchBean.getCurrentHitIndex());
    }

    /**
     * @see SearchBean#increaseCurrentHitIndex()
     * @verifies decrease hit index by negative operand value within bounds
     */
    @Test
    void increaseCurrentHitIndex_shouldDecreaseHitIndexByNegativeOperandValueWithinBounds() {
        searchBean.setCurrentSearch(new Search());
        searchBean.getCurrentSearch().setHitsCount(10);

        // Regular case
        searchBean.setHitIndexOperand(-1);
        searchBean.setCurrentHitIndex(6);
        searchBean.increaseCurrentHitIndex();
        assertEquals(5, searchBean.getCurrentHitIndex());

        // Edge case (min)
        searchBean.setHitIndexOperand(-1);
        searchBean.setCurrentHitIndex(1);
        searchBean.increaseCurrentHitIndex();
        assertEquals(0, searchBean.getCurrentHitIndex());

        // Edge case (max)
        searchBean.setHitIndexOperand(-1);
        searchBean.setCurrentHitIndex(9);
        searchBean.increaseCurrentHitIndex();
        assertEquals(8, searchBean.getCurrentHitIndex());
    }

    /**
     * @see SearchBean#increaseCurrentHitIndex()
     * @verifies reset operand afterwards
     */
    @Test
    void increaseCurrentHitIndex_shouldResetOperandAfterwards() {
        searchBean.setCurrentSearch(new Search());
        searchBean.getCurrentSearch().setHitsCount(10);

        searchBean.setHitIndexOperand(1);
        searchBean.setCurrentHitIndex(6);
        assertEquals(1, searchBean.getHitIndexOperand());
        searchBean.increaseCurrentHitIndex();
        assertEquals(0, searchBean.getHitIndexOperand());
    }

    /**
     * @see SearchBean#increaseCurrentHitIndex()
     * @verifies do nothing if hit index at the last hit
     */
    @Test
    void increaseCurrentHitIndex_shouldDoNothingIfHitIndexAtTheLastHit() {
        searchBean.setCurrentSearch(new Search());
        searchBean.getCurrentSearch().setHitsCount(10);
        searchBean.setHitIndexOperand(1);
        searchBean.setCurrentHitIndex(9);

        searchBean.increaseCurrentHitIndex();
        assertEquals(9, searchBean.getCurrentHitIndex());
    }

    /**
     * @see SearchBean#increaseCurrentHitIndex()
     * @verifies do nothing if hit index at 0
     */
    @Test
    void increaseCurrentHitIndex_shouldDoNothingIfHitIndexAt0() {
        searchBean.setCurrentSearch(new Search());
        searchBean.getCurrentSearch().setHitsCount(10);
        searchBean.setHitIndexOperand(-1);
        searchBean.setCurrentHitIndex(0);

        searchBean.increaseCurrentHitIndex();
        assertEquals(0, searchBean.getCurrentHitIndex());
    }

    /**
     * @verifies extract hierarchical facet values from facet string
     */
    @Test
    void getHierarchicalFacets_shouldExtractHierarchicalFacetValuesFromFacetString() {
        String facetString = "DC:sonstiges.ocr.antiqua;;DOCSTRCT:monograph;;MD_TOPICS_UNTOKENIZED:schulbuch";
        List<String> hierarchicalFacetFields = Arrays.asList(new String[] { "A", "MD_TOPICS", "B", "DC", "C" });

        List<String> facets = SearchFacets.getHierarchicalFacets(facetString, hierarchicalFacetFields);
        assertEquals(2, facets.size());
        assertEquals("sonstiges.ocr.antiqua", facets.get(1));
        assertEquals("schulbuch", facets.get(0));
    }

    /**
     * @verifies omit languaged fields for other languages
     * @see SearchBean#getAdvancedSearchAllowedFields()
     */
    @Test
    void getAdvancedSearchAllowedFields_shouldOmitLanguagedFieldsForOtherLanguages() {
        List<AdvancedSearchFieldConfiguration> fields = SearchBean.getAdvancedSearchAllowedFields("en", StringConstants.DEFAULT_NAME, false);
        boolean en = false;
        boolean de = false;
        boolean es = false;
        for (AdvancedSearchFieldConfiguration field : fields) {
            switch (field.getField()) {
                case "MD_FOO_LANG_EN":
                    en = true;
                    break;
                case "MD_FOO_LANG_DE":
                    de = true;
                    break;
                case "MD_FOO_LANG_ES":
                    es = true;
                    break;
                default:
                    break;
            }
        }
        Assertions.assertTrue(en);
        Assertions.assertFalse(de);
        Assertions.assertFalse(es);
    }

    /**
     * @verifies addSearchFilters
     * @see SearchBean#getAdvancedSearchAllowedFields()
     */
    @Test
    void getAdvancedSearchAllowedFields_shouldAddSearchFilters() {
        List<AdvancedSearchFieldConfiguration> fields = SearchBean.getAdvancedSearchAllowedFields("en", StringConstants.DEFAULT_NAME, true);
        assertEquals(17, fields.size());
        assertEquals(SearchHelper.SEARCH_FILTER_ALL.getField(), fields.get(0).getField());
        assertEquals(SolrConstants.DEFAULT, fields.get(1).getField());
        assertEquals(SolrConstants.FULLTEXT, fields.get(2).getField());
        assertEquals(SolrConstants.NORMDATATERMS, fields.get(3).getField());
        assertEquals(SolrConstants.UGCTERMS, fields.get(4).getField());
        assertEquals(SolrConstants.SEARCHTERMS_ARCHIVE, fields.get(5).getField());
        assertEquals(SolrConstants.CMS_TEXT_ALL, fields.get(6).getField());
    }

    /**
     * @see SearchBean#findCurrentHitIndex(String,int,boolean)
     * @verifies set currentHitIndex to minus one if no search hits
     */
    @Test
    void findCurrentHitIndex_shouldSetCurrentHitIndexToMinusOneIfNoSearchHits() {
        searchBean.findCurrentHitIndex("PPN123", 1, true);
        assertEquals(-1, searchBean.getCurrentHitIndex());

        searchBean.setCurrentSearch(new Search());
        assertEquals(0, searchBean.getCurrentSearch().getHitsCount());
        searchBean.findCurrentHitIndex("PPN123", 1, true);
        assertEquals(-1, searchBean.getCurrentHitIndex());
    }

    /**
     * @verifies set currentHitIndex to the position of the given PI in the search result list
     */
    @Test
    void findCurrentHitIndex_shouldSetCurrentHitIndexToThePositionOfTheGivenPIInTheSearchResultList() throws Exception {
        AccessScenarios.bindFacesContext(AccessScenario.SUPERUSER);
        try {
            DataManager.getInstance().getConfiguration().overrideValue("search.resultGroups[@enabled]", false);
            searchBean.setCurrentSearch(new Search());
            searchBean.getCurrentSearch().setPage(1);
            String query = "+DC:dcimage* +ISWORK:true -IDDOC_PARENT:*";
            searchBean.getCurrentSearch().setQuery(query);
            searchBean.getCurrentSearch().setSortString("SORT_TITLE");
            searchBean.getCurrentSearch().execute(new SearchFacets(), null, 10, null, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
            assertEquals(DataManager.getInstance().getSearchIndex().getHitCount(query), searchBean.getCurrentSearch().getHitsCount());

            searchBean.findCurrentHitIndex("AC03456323", 1, true);
            assertEquals(0, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("PPN9462", 1, true);
            assertEquals(1, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("633114553", 1, true);
            assertEquals(2, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("PPN407465633d27302e312e312e27_40636c6173736e756d3d27312e27_407369673d27313527", 1, true);
            assertEquals(3, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("808996762", 1, true);
            assertEquals(4, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("AC16139576", 1, true);
            assertEquals(5, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("02008011811811", 1, true);
            assertEquals(6, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("ARVIErdm5", 1, true);
            assertEquals(7, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("iiif_test_image", 1, true);
            assertEquals(8, searchBean.getCurrentHitIndex());

            searchBean.findCurrentHitIndex("339471409", 1, true);
            assertEquals(9, searchBean.getCurrentHitIndex());
        } finally {
            AccessScenarios.reset();
        }
    }

    /**
     * @see SearchBean#searchSimple()
     * @verifies not reset facets
     */
    @Test
    void searchSimple_shouldNotResetFacets() throws Exception {
        searchBean.getFacets().setActiveFacetString("foo:bar");
        searchBean.searchSimple();
        assertEquals(URLEncoder.encode("foo:bar;;", SearchBean.URL_ENCODING), searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#searchSimple(boolean,boolean)
     * @verifies not reset facets if resetFacets false
     */
    @Test
    void searchSimple_shouldNotResetFacetsIfResetFacetsFalse() throws Exception {
        searchBean.getFacets().setActiveFacetString("foo:bar");
        searchBean.searchSimple(true, false);
        assertEquals(URLEncoder.encode("foo:bar;;", SearchBean.URL_ENCODING), searchBean.getFacets().getActiveFacetString());
    }

    /**
     * @see SearchBean#searchSimple(boolean,boolean)
     * @verifies not produce results if search terms not in index
     */
    @Test
    void searchSimple_shouldNotProduceResultsIfSearchTermsNotInIndex() throws Exception {
        searchBean.setNavigationHelper(new NavigationHelper());

        // Simulate search execution via the quick search widget
        searchBean.setInvisibleSearchString("1234xyz");
        searchBean.searchSimple(true, false);
        // TODO The double escaping that breaks the search cannot be reproduced with way, unfortunately - this test always passes
        searchBean.setExactSearchString(searchBean.getExactSearchString());
        searchBean.search();

        assertEquals(0, searchBean.getCurrentSearch().getHitsCount());
    }

    /**
     * @see SearchBean#getSearchStringInternal()
     * @verifies return the query parsed from the exact search string
     */
    @Test
    void getSearchStringInternal_shouldReturnTheQueryParsedFromTheExactSearchString() {
        searchBean.setExactSearchString("SUPERDEFAULT%3A%28berlin%29");
        assertEquals("SUPERDEFAULT:(berlin)", searchBean.getSearchStringInternal());
    }

    /**
     * @see SearchBean#getExactSearchString()
     * @verifies url escape string
     */
    @Test
    void getExactSearchString_shouldUrlEscapeString() {
        searchBean.setExactSearchString("PI:*");
        assertEquals("PI%3A*", searchBean.getExactSearchString());
    }

    /**
     * @see SearchBean#getExactSearchString()
     * @verifies escape critical chars
     */
    @Test
    void getExactSearchString_shouldEscapeCriticalChars() {
        searchBean.setExactSearchString("PI:foo/bar");
        assertEquals("PI%3Afoo" + StringTools.SLASH_REPLACEMENT + "bar", searchBean.getExactSearchString());
    }

    /**
     * @see SearchBean#setExactSearchString(String)
     * @verifies perform double unescaping if necessary
     */
    @Test
    void setExactSearchString_shouldPerformDoubleUnescapingIfNecessary() {
        searchBean.setExactSearchString("SUPERDEFAULT%25253A%2525281234xyz%252529");
        assertEquals("SUPERDEFAULT%3A%281234xyz%29", searchBean.getExactSearchString()); // getter should return single encoding
    }

    /**
     * @see SearchBean#getSearchSortingOptions()
     * @verifies return sorting options with language specific default field first
     */
    @Test
    void getSearchSortingOptions_shouldReturnSortingOptionsWithLanguageSpecificDefaultFieldFirst() {
        Collection<SearchSortingOption> options = searchBean.getSearchSortingOptions("en");
        String defaultSorting = DataManager.getInstance().getConfiguration().getDefaultSortField("en");
        assertEquals("SORT_TITLE_LANG_EN", defaultSorting);
        List<String> sortStrings = DataManager.getInstance().getConfiguration().getSortFields();
        assertEquals(sortStrings.size() * 2 - 4, options.size());
        Iterator<SearchSortingOption> iterator = options.iterator();
        assertEquals(defaultSorting, iterator.next().getField());
        //        assertEquals("Relevance", iterator.next().getLabel());
        //        assertEquals("Creator ascending", iterator.next().getLabel());
        //        assertEquals("Creator descending", iterator.next().getLabel());
    }

    /**
     * @see SearchBean#getSearchSortingOptions()
     * @verifies use current random seed option instead of default
     */
    @Test
    void getSearchSortingOptions_shouldUseCurrentRandomSeedOptionInsteadOfDefault() {
        searchBean.setSearchSortingOption(new SearchSortingOption("random_12345"));
        Collection<SearchSortingOption> options = searchBean.getSearchSortingOptions(null);
        Iterator<SearchSortingOption> iterator = options.iterator();
        boolean found = false;
        while (iterator.hasNext()) {
            if ("random_12345".equals(iterator.next().getField())) {
                found = true;
                break;
            }
        }
        assertTrue(found);
    }

    /**
     * @see SearchBean#searchAdvanced(boolean)
     * @verifies generate internal search string from advanced search query items
     */
    @Test
    void searchAdvanced_shouldGenerateInternalSearchStringFromAdvancedSearchQueryItems() {
        Assertions.assertTrue(StringUtils.isEmpty(searchBean.getSearchStringInternal()));
        searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0).setField(SolrConstants.PI);
        searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0).setValue(PI_KLEIUNIV);
        searchBean.searchAdvanced(false);
        assertEquals("((PI:(PPN517154005)))", searchBean.getSearchStringInternal()); // OR is configured for the first line of the default template
    }

    /**
     * @see SearchBean#searchAdvanced(boolean)
     * @verifies reset search parameters
     */
    @Test
    void searchAdvanced_shouldResetSearchParameters() {
        DataManager.getInstance().getConfiguration().overrideValue("search.advanced[@enabled]", true);
        searchBean.setActiveSearchType(1);
        assertEquals(1, searchBean.getActiveSearchType());
        searchBean.setCurrentPage(2);
        searchBean.searchAdvanced(true);
        assertEquals(1, searchBean.getCurrentPage());
    }

    /**
     * @see SearchBean#searchToday()
     * @verifies set search string starting with MONTHDAY field
     */
    @Test
    void searchToday_shouldSetSearchStringStartingWithMONTHDAYField() {
        searchBean.searchToday();
        Assertions.assertTrue(searchBean.getSearchStringInternal().startsWith(SolrConstants.MONTHDAY));
    }

    /**
     * @see SearchBean#setActiveResultGroupName(String)
     * @verifies store and return the given result group name
     */
    @Test
    void setActiveResultGroupName_shouldStoreAndReturnTheGivenResultGroupName() {
        SearchBean sb = new SearchBean();
        assertEquals("-", sb.getActiveResultGroupName());

        sb.setActiveResultGroupName("stories");
        assertEquals("stories", sb.getActiveResultGroupName());
    }

    /**
     * @see SearchBean#setActiveResultGroupName(String)
     * @verifies reset result group if new name not configured
     */
    @Test
    void setActiveResultGroupName_shouldResetResultGroupIfNewNameNotConfigured() {
        SearchBean sb = new SearchBean();
        sb.setActiveResultGroupName("stories");
        assertEquals("stories", sb.getActiveResultGroupName());

        sb.setActiveResultGroupName("notfound");
        assertEquals("-", sb.getActiveResultGroupName());
    }

    /**
     * @see SearchBean#setActiveResultGroupName(String)
     * @verifies reset result group if empty name given
     */
    @Test
    void setActiveResultGroupName_shouldResetResultGroupIfEmptyNameGiven() {
        SearchBean sb = new SearchBean();
        sb.setActiveResultGroupName("stories");
        assertEquals("stories", sb.getActiveResultGroupName());

        sb.setActiveResultGroupName("-");
        assertEquals("-", sb.getActiveResultGroupName());
    }

    /**
     * @verifies not change hitsPerPageSetterCalled value
     * @see SearchBean#setHitsPerPageNoTrigger(int)
     */
    @Test
    void setHitsPerPageNoTrigger_shouldNotChangeHitsPerPageSetterCalledValue() {
        SearchBean sb = new SearchBean();
        Assertions.assertFalse(sb.isHitsPerPageSetterCalled());

        sb.setHitsPerPageNoTrigger(5);
        Assertions.assertFalse(sb.isHitsPerPageSetterCalled());
    }

    /**
     * @verifies not throw NPE when called concurrently
     */
    @Test
    void resetSearchResults_shouldNotThrowNPEWhenCalledConcurrently() throws Exception {
        // SearchBean is @SessionScoped: multiple request threads (e.g. two browser tabs)
        // share the same instance. Before the fix, a TOCTOU race between the null-check
        // and the field access in resetSearchResults() caused a NullPointerException.
        int threadCount = 10;
        AtomicReference<Throwable> caught = new AtomicReference<>();
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);

        searchBean.setCurrentSearch(new Search());

        for (int i = 0; i < threadCount; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    // Reset and immediately re-set currentSearch to keep the race alive.
                    searchBean.setCurrentSearch(new Search());
                    searchBean.resetSearchResults();
                } catch (Throwable t) {
                    caught.compareAndSet(null, t);
                }
            });
        }

        ready.await();
        start.countDown();
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.SECONDS);

        Assertions.assertNull(caught.get(), "resetSearchResults() must not throw under concurrent access");
    }

    /**
     * @verifies return null if currentHitIndex is negative
     * @see SearchBean#getPreviousElement()
     */
    @Test
    void getPreviousElement_shouldReturnNullIfCurrentHitIndexIsNegative() throws Exception {
        // Default state: currentHitIndex == -1 (simulates a concurrent reset)
        Assertions.assertNull(searchBean.getPreviousElement());
    }

    /**
     * @verifies return null if currentSearch is null
     * @see SearchBean#getPreviousElement()
     */
    @Test
    void getPreviousElement_shouldReturnNullIfCurrentSearchIsNull() throws Exception {
        searchBean.setCurrentHitIndex(5);
        Assertions.assertNull(searchBean.getCurrentSearch());
        Assertions.assertNull(searchBean.getPreviousElement());
    }

    /**
     * @verifies return null if currentHitIndex is negative
     * @see SearchBean#getNextElement()
     */
    @Test
    void getNextElement_shouldReturnNullIfCurrentHitIndexIsNegative() throws Exception {
        // Default state: currentHitIndex == -1 (simulates a concurrent reset)
        Assertions.assertNull(searchBean.getNextElement());
    }

    /**
     * @verifies return null if currentSearch is null
     * @see SearchBean#getNextElement()
     */
    @Test
    void getNextElement_shouldReturnNullIfCurrentSearchIsNull() throws Exception {
        searchBean.setCurrentHitIndex(5);
        Assertions.assertNull(searchBean.getCurrentSearch());
        Assertions.assertNull(searchBean.getNextElement());
    }

    /**
     * @see SearchBean#searchInRecord(String, String, String, String)
     * @verifies reset CALENDAR_DAY query item when no dates are supplied
     */
    @Test
    void searchInRecord_shouldResetCalendarDayQueryItemWhenNoDatesAreSupplied() throws Exception {
        // Reproduces the leftover-restriction bug: a previous in-record search via the calendar
        // TocView populated queryItems[2] with a YEARMONTHDAY range. The user then types a word
        // into the search-in-current-item widget (no dates). Without the fix, the stale date
        // range would silently survive and restrict the new search.
        List<SearchQueryItem> items = Arrays.asList(new SearchQueryItem(), new SearchQueryItem(), new SearchQueryItem());
        searchBean.getAdvancedSearchQueryGroup().injectItems(items);
        items.get(2).setField(SolrConstants.CALENDAR_DAY);
        items.get(2).setValue("11.01.1895");
        items.get(2).setValue2("31.12.1895");

        searchBean.searchInRecord("PI_TOPSTRUCT", "PPN123");

        Assertions.assertNull(items.get(2).getField());
        Assertions.assertNull(items.get(2).getValue());
        Assertions.assertNull(items.get(2).getValue2());
    }

    /**
     * @see SearchBean#searchInRecord(String, String, String, String)
     * @verifies preserve freshly typed search term when no dates are supplied
     */
    @Test
    void searchInRecord_shouldPreserveFreshlyTypedSearchTermWhenNoDatesAreSupplied() throws Exception {
        // The widget's input field is bound to queryItems[1].value, so the freshly typed term
        // is already there when the action fires. The reset must not wipe it.
        List<SearchQueryItem> items = Arrays.asList(new SearchQueryItem(), new SearchQueryItem(), new SearchQueryItem());
        searchBean.getAdvancedSearchQueryGroup().injectItems(items);
        items.get(1).setValue("vaduz");

        searchBean.searchInRecord("PI_TOPSTRUCT", "PPN789");

        Assertions.assertEquals("vaduz", items.get(1).getValue());
        Assertions.assertEquals(SearchHelper.SEARCH_FILTER_ALL.getField(), items.get(1).getField());
    }

    /**
     * @see SearchBean#searchInRecord(String, String, String, String)
     * @verifies populate CALENDAR_DAY query item when both dates are supplied
     */
    @Test
    void searchInRecord_shouldPopulateCalendarDayQueryItemWhenBothDatesAreSupplied() throws Exception {
        // Calendar TocView path: dates are passed explicitly. The reset must not eliminate them
        // before they are written back into queryItems[2].
        List<SearchQueryItem> items = Arrays.asList(new SearchQueryItem(), new SearchQueryItem(), new SearchQueryItem());
        searchBean.getAdvancedSearchQueryGroup().injectItems(items);

        searchBean.searchInToc("PI_ANCHOR", "PPN456", "11.01.1895", "31.12.1895");

        Assertions.assertEquals(SolrConstants.CALENDAR_DAY, items.get(2).getField());
        Assertions.assertEquals("11.01.1895", items.get(2).getValue());
        Assertions.assertEquals("31.12.1895", items.get(2).getValue2());
        Assertions.assertEquals("PI_ANCHOR", items.get(0).getField());
        Assertions.assertEquals("PPN456", items.get(0).getValue());
    }

    /**
     * @see SearchBean#searchInRecord(String, String, String, String)
     * @verifies preserve freshly typed search term when called with dates from the calendar TocView
     */
    @Test
    void searchInRecord_shouldPreserveFreshlyTypedSearchTermWhenCalledWithDatesFromTheCalendarTocView() throws Exception {
        // The calendar TocView DOES have an input field bound to queryItems[1].value
        // (see calendarTocView.xhtml → newspaperSearchTerm). A user can combine a free-text
        // term with a date range, so the term must survive the reset just like in the widget path.
        List<SearchQueryItem> items = Arrays.asList(new SearchQueryItem(), new SearchQueryItem(), new SearchQueryItem());
        searchBean.getAdvancedSearchQueryGroup().injectItems(items);
        items.get(1).setValue("vaduz");

        searchBean.searchInToc("PI_ANCHOR", "PPN456", "11.01.2021", "23.05.2021");

        Assertions.assertEquals("vaduz", items.get(1).getValue());
        Assertions.assertEquals(SolrConstants.CALENDAR_DAY, items.get(2).getField());
    }

    /**
     * @verifies set advancedSearchOrigin with pi label and docstrct from active document
     * @see SearchBean#searchInRecord(String, String, String, String)
     */
    @Test
    void searchInRecord_shouldSetAdvancedSearchOriginWithRecordData() {
        try (MockedStatic<BeanUtils> mockedBeanUtils = mockStatic(BeanUtils.class)) {
            mockedBeanUtils.when(BeanUtils::getLocale).thenReturn(Locale.ENGLISH);
            searchBean.resetAdvancedSearchParameters();

            ActiveDocumentBean adb = mock(ActiveDocumentBean.class);
            ViewManager vm = mock(ViewManager.class);
            StructElement se = mock(StructElement.class);
            when(adb.getViewManager()).thenReturn(vm);
            when(vm.getTopStructElement()).thenReturn(se);
            when(se.getLabel()).thenReturn("Test Record");
            when(se.getDocStructType()).thenReturn("Monograph");
            mockedBeanUtils.when(BeanUtils::getActiveDocumentBean).thenReturn(adb);

            searchBean.searchInToc("PI_TOPSTRUCT", "PI_001", null, null);

            AdvancedSearchOrigin origin = searchBean.getAdvancedSearchOrigin();
            Assertions.assertNotNull(origin);
            Assertions.assertEquals("PI_001", origin.getPi());
            Assertions.assertTrue(origin.isRecordOrigin());
        }
    }

    /**
     * @verifies not set advancedSearchOrigin when pi is blank
     * @see SearchBean#searchInRecord(String, String, String, String)
     */
    @Test
    void searchInRecord_shouldNotSetAdvancedSearchOriginWhenPiIsBlank() {
        try (MockedStatic<BeanUtils> mockedBeanUtils = mockStatic(BeanUtils.class)) {
            mockedBeanUtils.when(BeanUtils::getLocale).thenReturn(Locale.ENGLISH);
            searchBean.resetAdvancedSearchParameters();

            ActiveDocumentBean adb = mock(ActiveDocumentBean.class);
            ViewManager vm = mock(ViewManager.class);
            StructElement se = mock(StructElement.class);
            when(adb.getViewManager()).thenReturn(vm);
            when(vm.getTopStructElement()).thenReturn(se);
            when(se.getLabel()).thenReturn("Test Record");
            when(se.getDocStructType()).thenReturn("Monograph");
            mockedBeanUtils.when(BeanUtils::getActiveDocumentBean).thenReturn(adb);

            // A crawler hitting the search-in-record action without a loaded record supplies a null PI;
            // the resulting origin has no target URL, so the bean must not expose it (would throw on render)
            searchBean.searchInRecord("PI_TOPSTRUCT", null);

            Assertions.assertNull(searchBean.getAdvancedSearchOrigin());
        }
    }

    /**
     * @verifies set advancedSearchOrigin from cms page when current page is a cms page
     * @see SearchBean#executeSearch()
     */
    @Test
    void executeSearch_shouldSetAdvancedSearchOriginWhenCurrentPageIsCmsPage() throws Exception {
        CMSPage page = new CMSPage();
        page.setId(42L);

        NavigationHelper navHelper = mock(NavigationHelper.class);
        when(navHelper.isCmsPage()).thenReturn(true);
        when(navHelper.getCurrentCMSPage()).thenReturn(page);
        when(navHelper.getSubThemeDiscriminatorQuerySuffix()).thenReturn("");
        when(navHelper.getLocale()).thenReturn(Locale.ENGLISH);
        searchBean.setNavigationHelper(navHelper);

        searchBean.executeSearch();

        AdvancedSearchOrigin origin = searchBean.getAdvancedSearchOrigin();
        Assertions.assertNotNull(origin);
        Assertions.assertEquals(42L, origin.getCmsPageId());
        Assertions.assertTrue(origin.isCmsPageOrigin());
    }

    /**
     * @verifies not set advancedSearchOrigin when cms page id is null
     * @see SearchBean#executeSearch()
     */
    @Test
    void executeSearch_shouldNotSetAdvancedSearchOriginWhenCmsPageIdIsNull() throws Exception {
        // A transient CMS page (id == null) cannot yield a resolvable back-link, so no origin must be recorded
        CMSPage page = new CMSPage();

        NavigationHelper navHelper = mock(NavigationHelper.class);
        when(navHelper.isCmsPage()).thenReturn(true);
        when(navHelper.getCurrentCMSPage()).thenReturn(page);
        when(navHelper.getSubThemeDiscriminatorQuerySuffix()).thenReturn("");
        when(navHelper.getLocale()).thenReturn(Locale.ENGLISH);
        searchBean.setNavigationHelper(navHelper);

        searchBean.executeSearch();

        Assertions.assertNull(searchBean.getAdvancedSearchOrigin());
    }

    /**
     * @verifies clear advancedSearchOrigin
     * @see SearchBean#resetSearchParameters()
     */
    @Test
    void resetSearchParameters_shouldClearAdvancedSearchOrigin() throws Exception {
        CMSPage page = new CMSPage();
        page.setId(42L);

        NavigationHelper navHelper = mock(NavigationHelper.class);
        when(navHelper.isCmsPage()).thenReturn(true);
        when(navHelper.getCurrentCMSPage()).thenReturn(page);
        when(navHelper.getSubThemeDiscriminatorQuerySuffix()).thenReturn("");
        when(navHelper.getLocale()).thenReturn(Locale.ENGLISH);
        searchBean.setNavigationHelper(navHelper);

        searchBean.executeSearch();
        Assertions.assertNotNull(searchBean.getAdvancedSearchOrigin());

        try (MockedStatic<BeanUtils> mockedBeanUtils = mockStatic(BeanUtils.class)) {
            mockedBeanUtils.when(BeanUtils::getLocale).thenReturn(Locale.ENGLISH);
            searchBean.resetSearchParameters();
        }

        Assertions.assertNull(searchBean.getAdvancedSearchOrigin());
    }

    /**
     * @see SearchBean#isExplicitSearchPerformed()
     * @verifies return true if search string set
     */
    @Test
    void isExplicitSearchPerformed_shouldReturnTrueIfSearchStringSet() {
        searchBean.setSearchString("test");
        Assertions.assertTrue(searchBean.isExplicitSearchPerformed());
    }

    /**
     * @see SearchBean#isExplicitSearchPerformed()
     * @verifies return false if search string empty
     */
    @Test
    void isExplicitSearchPerformed_shouldReturnFalseIfSearchStringEmpty() {
        searchBean.setSearchString("");
        Assertions.assertFalse(searchBean.isExplicitSearchPerformed());
    }

    /**
     * @see SearchBean#removeSearchTermAction()
     * @verifies reset searchString correctly
     */
    @Test
    void removeSearchTermAction_shouldResetSearchStringCorrectly() throws Exception {
        searchBean.setSearchString("test");
        searchBean.getFacets().setActiveFacetString("DC:sonstige");
        Assertions.assertEquals(1, searchBean.getFacets().getActiveFacets().size());

        searchBean.removeSearchTermAction();

        assertEquals("", searchBean.getSearchString());
        Assertions.assertFalse(searchBean.isExplicitSearchPerformed());
        // Active facets must remain untouched
        Assertions.assertEquals(1, searchBean.getFacets().getActiveFacets().size());
    }

    /**
     * @see SearchBean#resetAllActiveFiltersAction()
     * @verifies reset facets and searchString correctly
     */
    @Test
    void resetAllActiveFiltersAction_shouldResetFacetsAndSearchStringCorrectly() throws Exception {
        searchBean.setSearchString("test");
        searchBean.getFacets().setActiveFacetString("DC:sonstige");
        Assertions.assertEquals(1, searchBean.getFacets().getActiveFacets().size());

        searchBean.resetAllActiveFiltersAction();

        assertEquals("", searchBean.getSearchString());
        Assertions.assertFalse(searchBean.isExplicitSearchPerformed());
        Assertions.assertTrue(searchBean.getFacets().getActiveFacets().isEmpty());
    }

    /**
     * @see SearchBean#isHasAvailableFacetFields()
     * @verifies return false if no facet has content
     */
    @Test
    void isHasAvailableFacetFields_shouldReturnFalseIfNoFacetHasContent() {
        Assertions.assertFalse(searchBean.isHasAvailableFacetFields());
    }

    /**
     * @see SearchBean#isHasAvailableFacetFields()
     * @verifies return true if a field facet has sufficient values
     */
    @Test
    void isHasAvailableFacetFields_shouldReturnTrueIfAFieldFacetHasSufficientValues() {
        List<IFacetItem> items = new ArrayList<>(List.of(new FacetItem("MD_PLACEPUBLISH:a", false), new FacetItem("MD_PLACEPUBLISH:b", false)));
        searchBean.getFacets().getAvailableFacets().put("MD_PLACEPUBLISH", items);
        Assertions.assertTrue(searchBean.isHasAvailableFacetFields());
    }

    /**
     * @see SearchBean#isHasAvailableFacetFields()
     * @verifies return true if an active facet exists for a field
     */
    @Test
    void isHasAvailableFacetFields_shouldReturnTrueIfAnActiveFacetExistsForAField() {
        searchBean.getFacets().setActiveFacetString("MD_PLACEPUBLISH:foo");
        Assertions.assertTrue(searchBean.isHasAvailableFacetFields());
    }

    /**
     * @see SearchBean#isHasAvailableFacetFields()
     * @verifies return true if the geo facet map is available
     */
    @Test
    void isHasAvailableFacetFields_shouldReturnTrueIfTheGeoFacetMapIsAvailable() throws Exception {
        NavigationHelper navHelper = mock(NavigationHelper.class);
        when(navHelper.getSubThemeDiscriminatorQuerySuffix()).thenReturn("");
        when(navHelper.getLocale()).thenReturn(Locale.ENGLISH);
        searchBean.setNavigationHelper(navHelper);
        searchBean.executeSearch();

        String geoJson =
                "{\"type\":\"rectangle\",\"vertices\":[[52.27468490157105,12.831527289994273],[52.78227376368535,12.831527289994273],"
                        + "[52.78227376368535,13.864873763618117],[52.27468490157105,13.864873763618117],[52.27468490157105,12.831527289994273]]}";
        searchBean.getFacets().setGeoFacetFeature(geoJson);

        Assertions.assertTrue(searchBean.isHasAvailableFacetFields());
    }

    /**
     * @see SearchBean#setSortString(String)
     * @verifies use default sort for invalid sort string
     */
    @Test
    void setSortString_shouldUseDefaultSortForInvalidSortString() {
        SearchBean defaultBean = new SearchBean();
        defaultBean.setSortString("-");

        searchBean.setSortString("strdist(\"-sortmarker-\",PI_TOPSTRUCT,edit)");
        Assertions.assertEquals(defaultBean.getSortString(), searchBean.getSortString());
        Assertions.assertFalse(searchBean.getSortString().contains("\""));
        Assertions.assertTrue(searchBean.getSearchSortingOption() == null || searchBean.getSearchSortingOption().isDefaultOption());
    }

    /**
     * @see SearchBean#setSortString(String)
     * @verifies keep valid descending sort string
     */
    @Test
    void setSortString_shouldKeepValidDescendingSortString() {
        searchBean.setSortString("!SORT_TITLE");
        Assertions.assertEquals("!SORT_TITLE", searchBean.getSortString());
        Assertions.assertFalse(searchBean.getSearchSortingOption().isDefaultOption());
    }

    /**
     * @see SearchBean#getSortStringEncoded()
     * @verifies encode semicolons between sort fields
     */
    @Test
    void getSortStringEncoded_shouldEncodeSemicolonsBetweenSortFields() {
        searchBean.setSortString("SORT_TITLE;!SORT_CREATOR");
        Assertions.assertEquals("SORT_TITLE;!SORT_CREATOR", searchBean.getSortString());
        Assertions.assertEquals("SORT_TITLE%3B!SORT_CREATOR", searchBean.getSortStringEncoded());
    }

    /**
     * @see SearchBean#setAdvancedSearchFieldTemplate(String)
     * @verifies set configured template name
     */
    @Test
    void setAdvancedSearchFieldTemplate_shouldSetConfiguredTemplateName() {
        searchBean.setAdvancedSearchFieldTemplate("person");
        Assertions.assertEquals("person", searchBean.getAdvancedSearchFieldTemplate());
    }

    /**
     * @see SearchBean#setAdvancedSearchFieldTemplate(String)
     * @verifies ignore unknown template name
     */
    @Test
    void setAdvancedSearchFieldTemplate_shouldIgnoreUnknownTemplateName() {
        searchBean.setAdvancedSearchFieldTemplate("\"-alert(1)-\"");
        Assertions.assertEquals(DataManager.getInstance().getConfiguration().getAdvancedSearchDefaultTemplateName(),
                searchBean.getAdvancedSearchFieldTemplate());
    }
}
