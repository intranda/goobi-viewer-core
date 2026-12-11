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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.HIDDEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_CHAPTER_LOGID;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_FULLTEXT;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_ALL_ISSUES;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_OPEN_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes which records the main search lists and counts per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class SearchCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String COLLECTION_QUERY = "+DC:" + IndexTestRecords.COLLECTION;
    private static final String CONFIG_RESULT_GROUPS_ENABLED = "search.resultGroups[@enabled]";
    private static final String COLLECTION_NEWSPAPER = IndexTestRecords.COLLECTION + ".zeitung";
    private static final int HITS_PER_PAGE = 50;

    private static final Set<String> ANONYMOUS_WORKS = Set.of(OPEN, ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01, RANK_TITLE, RANK_FULLTEXT);
    private static final Set<String> FREE_ISSUES = Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01);

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, OPEN_WORK_RESTRICTED_CHAPTER, IP_ONLY, ISSUE_1901_03_01, ISSUE_1901_03_02,
                ISSUE_1901_03_04, ISSUE_1901_04_01, ISSUE_1902_01_02, NEWSPAPER_GROUP, HIDDEN, RANK_TITLE, RANK_FULLTEXT));
    }

    private static boolean originalResultGroupsEnabled;

    @BeforeEach
    void startAsAnonymousExternal() throws Exception {
        originalResultGroupsEnabled = DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled();
        use(AccessScenario.ANONYMOUS_EXTERNAL);
    }

    @AfterEach
    void resetScenario() {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, originalResultGroupsEnabled);
        AccessScenarios.reset();
    }

    private static void use(AccessScenario scenario) throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
    }

    private static Set<String> expectedWorks(AccessScenario scenario) {
        Set<String> expected = new HashSet<>(ANONYMOUS_WORKS);
        switch (scenario) {
            case IP_RANGE:
                expected.add(IP_ONLY);
                break;
            case USER_LICENSED:
                expected.add(ISSUE_1901_03_02);
                expected.add(ISSUE_1902_01_02);
                break;
            case SUPERUSER:
            case LOCALHOST:
                expected.add(IP_ONLY);
                expected.add(ISSUE_1901_03_02);
                expected.add(ISSUE_1902_01_02);
                break;
            default:
                break;
        }
        return expected;
    }

    private static Search newSearch(List<String> facetFields) {
        return new Search(SearchHelper.SEARCH_TYPE_REGULAR, null, new ArrayList<>(List.of(SearchResultGroup.createDefaultGroup())), facetFields);
    }

    private static Search execute(String query, SearchAggregationType aggregationType, int hitsPerPage) throws Exception {
        Search search = newSearch(List.of());
        search.setQuery(query);
        search.setPage(1);
        search.execute(new SearchFacets(), null, hitsPerPage, Locale.ENGLISH, false, aggregationType);
        return search;
    }

    private static Set<String> pis(List<SearchHit> hits) {
        Set<String> pis = new HashSet<>();
        for (SearchHit hit : hits) {
            pis.add(hit.getBrowseElement().getPi());
        }
        return pis;
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies list only works accessible to the request
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void execute_shouldListOnlyAccessibleWorksOfCollectionPerScenario(AccessScenario scenario) throws Exception {
        use(scenario);
        Search search = execute(COLLECTION_QUERY, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT, HITS_PER_PAGE);
        assertEquals(expectedWorks(scenario), pis(search.getHits()), scenario.name());
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies count as many works as are listed
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void execute_shouldCountAsManyWorksAsListed(AccessScenario scenario) throws Exception {
        use(scenario);
        Search search = execute(COLLECTION_QUERY, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT, HITS_PER_PAGE);
        assertEquals(search.getHits().size(), search.getHitsCount(), scenario.name());
        assertEquals(expectedWorks(scenario).size(), search.getHitsCount(), scenario.name());
    }

    /**
     * @see SearchBean#searchAdvanced()
     * @verifies list only accessible works in advanced search
     */
    @Test
    void execute_shouldListOnlyAccessibleWorksInAdvancedSearch() throws Exception {
        NavigationHelper navigationHelper = Mockito.mock(NavigationHelper.class);
        Mockito.when(navigationHelper.getSubThemeDiscriminatorQuerySuffix()).thenReturn("");
        Mockito.when(navigationHelper.getLocale()).thenReturn(Locale.ENGLISH);
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, false);
        SearchBean searchBean = new SearchBean();
        searchBean.setNavigationHelper(navigationHelper);
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_ADVANCED);
        searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0).setField(SolrConstants.DC);
        searchBean.getAdvancedSearchQueryGroup().getQueryItems().get(0).setValue(IndexTestRecords.COLLECTION);

        searchBean.searchAdvanced(false);
        searchBean.executeSearch();

        assertEquals(ANONYMOUS_WORKS, pis(searchBean.getCurrentSearch().getHits()));
    }

    /**
     * @see SearchBean#getQueryResultCount(String)
     * @verifies not count work matched only in inaccessible section
     */
    @Test
    void getQueryResultCount_shouldNotCountWorkMatchedOnlyInInaccessibleSection() throws Exception {
        String query = SearchHelper.prepareQuery("FULLTEXT:" + TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK);
        assertEquals(0, new SearchBean().getQueryResultCount(query));
        use(AccessScenario.SUPERUSER);
        assertEquals(1, new SearchBean().getQueryResultCount(query));
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies list accessible sections without aggregation
     */
    @Test
    void execute_shouldListAccessibleSectionsWithoutAggregation() throws Exception {
        Search open = execute("FULLTEXT:" + TOKEN_OPEN_CHAPTER, SearchAggregationType.NO_AGGREGATION, HITS_PER_PAGE);
        assertTrue(open.getHits().stream().anyMatch(hit -> OPEN_WORK_RESTRICTED_CHAPTER.equals(hit.getBrowseElement().getPi())
                && OPEN_CHAPTER_LOGID.equals(hit.getBrowseElement().getLogId())), open.getHits().toString());
        Search restricted = execute("FULLTEXT:" + TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK, SearchAggregationType.NO_AGGREGATION, HITS_PER_PAGE);
        assertTrue(restricted.getHits().isEmpty(), pis(restricted.getHits()).toString());
        use(AccessScenario.SUPERUSER);
        Search control = execute("FULLTEXT:" + TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK, SearchAggregationType.NO_AGGREGATION, HITS_PER_PAGE);
        assertTrue(pis(control.getHits()).contains(OPEN_WORK_RESTRICTED_CHAPTER), control.getHits().toString());
    }

    /**
     * @see SearchHelper#searchWithAggregation(String, int, int, List, List, List, java.util.Map, java.util.Map, List, String, Locale, boolean, int)
     * @verifies return only accessible works
     */
    @Test
    void searchWithAggregation_shouldReturnOnlyAccessibleWorks() throws Exception {
        HttpServletRequest request = AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL);
        String query = SearchHelper.buildFinalQuery(COLLECTION_QUERY, true, request, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        List<SearchHit> hits = SearchHelper.searchWithAggregation(query, 0, HITS_PER_PAGE, null, null, new ArrayList<>(), new HashMap<>(),
                new HashMap<>(), null, null, Locale.ENGLISH, false, 0);
        assertEquals(ANONYMOUS_WORKS, pis(hits));
    }

    /**
     * @see SearchHelper#searchWithFulltext(String, int, int, List, List, List, java.util.Map, java.util.Map, List, Locale, int)
     * @verifies return pages of accessible works only
     */
    @Test
    void searchWithFulltext_shouldReturnPagesOfAccessibleWorksOnly() throws Exception {
        HttpServletRequest request = AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL);
        String query = SearchHelper.buildFinalQuery("FULLTEXT:" + TOKEN_ALL_ISSUES, false, request, SearchAggregationType.NO_AGGREGATION);
        List<SearchHit> hits = SearchHelper.searchWithFulltext(query, 0, HITS_PER_PAGE, null, null, new ArrayList<>(), new HashMap<>(),
                new HashMap<>(), null, Locale.ENGLISH, 0);
        assertEquals(FREE_ISSUES, pis(hits));
    }

    private static long facetCount(SearchFacets facets, String field, String value) {
        return facets.getAvailableFacets()
                .getOrDefault(field, List.of())
                .stream()
                .filter(item -> value.equals(item.getValue()))
                .mapToLong(IFacetItem::getCount)
                .sum();
    }

    private static SearchFacets executeWithFacets(String field) throws Exception {
        Search search = newSearch(List.of(field));
        search.setQuery(COLLECTION_QUERY);
        search.setPage(1);
        SearchFacets facets = new SearchFacets();
        search.execute(facets, null, HITS_PER_PAGE, Locale.ENGLISH, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        return facets;
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies count collection facet for accessible works
     */
    @Test
    void execute_shouldCountCollectionFacetForAccessibleWorks() throws Exception {
        assertEquals(3, facetCount(executeWithFacets(SolrConstants.DC), SolrConstants.DC, COLLECTION_NEWSPAPER));
        use(AccessScenario.USER_LICENSED);
        assertEquals(5, facetCount(executeWithFacets(SolrConstants.DC), SolrConstants.DC, COLLECTION_NEWSPAPER));
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies count docstruct facet for accessible works
     */
    @Test
    void execute_shouldCountDocstructFacetForAccessibleWorks() throws Exception {
        assertEquals(3, facetCount(executeWithFacets(SolrConstants.DOCSTRCT), SolrConstants.DOCSTRCT, "monograph"));
        use(AccessScenario.IP_RANGE);
        assertEquals(4, facetCount(executeWithFacets(SolrConstants.DOCSTRCT), SolrConstants.DOCSTRCT, "monograph"));
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies exclude hidden record for every scenario
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void execute_shouldExcludeHiddenRecordForEveryScenario(AccessScenario scenario) throws Exception {
        use(scenario);
        Search search = execute(COLLECTION_QUERY, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT, HITS_PER_PAGE);
        Set<String> listed = pis(search.getHits());
        assertTrue(listed.containsAll(expectedWorks(scenario)), scenario.name() + ": " + listed);
        assertFalse(listed.contains(HIDDEN), scenario.name());
    }

    /**
     * @see Search#getLastPage(int)
     * @verifies match hit count and page size
     */
    @Test
    void getLastPage_shouldMatchHitCountAndPageSize() throws Exception {
        Search search = execute(COLLECTION_QUERY, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT, 2);
        assertEquals(ANONYMOUS_WORKS.size(), search.getHitsCount());
        assertEquals((int) Math.ceil(ANONYMOUS_WORKS.size() / 2.0), search.getLastPage(2));
    }
}
