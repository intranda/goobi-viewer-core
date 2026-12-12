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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IllegalUrlParameterException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.search.FacetItem;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.search.SearchHit;
import io.goobi.viewer.model.search.SearchQueryGroup;
import io.goobi.viewer.model.search.SearchQueryItem;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Checks that the main search takes no local parameters from search links, keeps search links of earlier versions with date items working and
 * filters the inner side of the joins it builds from search items.
 */
@ResourceLock("DataManager")
class SearchQueryInputIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String CONFIG_RESULT_GROUPS_ENABLED = "search.resultGroups[@enabled]";
    private static final int HITS_PER_PAGE = 100;
    private static final String DATE_RANGE = SolrConstants.CALENDAR_DAY + ":[19010301 TO 19010304]";
    private static final String RESTRICTED_CHAPTER_TITLE_TERM = "Siegel";
    private static final String OPEN_CHAPTER_TITLE_TERM = "Weg";
    /** Collection of the work with the restricted chapter. */
    private static final String OPEN_WORK_COLLECTION = "idxmisch";

    private boolean originalResultGroupsEnabled;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN_WORK_RESTRICTED_CHAPTER, ISSUE_1901_03_01, ISSUE_1901_03_04));
    }

    @BeforeEach
    void startAsAnonymousExternal() throws Exception {
        originalResultGroupsEnabled = DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled();
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, false);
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
        FacesContext facesContext = AccessScenarios.bindFacesContext(scenario);
        storeAttributes((HttpServletRequest) facesContext.getExternalContext().getRequest());
    }

    /**
     * Lets the given mocked request store its attributes, as the search marks a rejected search string on its request.
     */
    private static void storeAttributes(HttpServletRequest request) {
        Map<String, Object> attributes = new HashMap<>();
        Mockito.when(request.getAttribute(Mockito.anyString())).thenAnswer(inv -> attributes.get(inv.<String> getArgument(0)));
        Mockito.doAnswer(inv -> attributes.put(inv.getArgument(0), inv.getArgument(1)))
                .when(request)
                .setAttribute(Mockito.anyString(), Mockito.any());
        Mockito.doAnswer(inv -> attributes.remove(inv.<String> getArgument(0))).when(request).removeAttribute(Mockito.anyString());
    }

    private static SearchBean newSearchBean() {
        NavigationHelper navigationHelper = Mockito.mock(NavigationHelper.class);
        Mockito.when(navigationHelper.getSubThemeDiscriminatorQuerySuffix()).thenReturn("");
        Mockito.when(navigationHelper.getLocale()).thenReturn(Locale.ENGLISH);
        Mockito.when(navigationHelper.getLocaleString()).thenReturn("en");
        SearchBean searchBean = new SearchBean();
        searchBean.setNavigationHelper(navigationHelper);
        searchBean.setHitsPerPage(HITS_PER_PAGE);
        return searchBean;
    }

    /**
     * Returns the search string segment that a search link carries for the given query.
     */
    private static String linkSegment(String query) {
        SearchBean searchBean = newSearchBean();
        searchBean.setSearchStringInternal(query);
        return searchBean.getExactSearchString();
    }

    /**
     * Opens the search link for the given query as the URL mapping does and returns the listed records.
     */
    private static Set<String> openLink(String query, int searchType) throws Exception {
        SearchBean searchBean = newSearchBean();
        searchBean.setActiveSearchType(searchType);
        searchBean.setExactSearchString(linkSegment(query));
        searchBean.search();
        return pis(searchBean);
    }

    private static Set<String> pis(SearchBean searchBean) {
        Set<String> pis = new HashSet<>();
        for (SearchHit hit : searchBean.getCurrentSearch().getHits()) {
            pis.add(hit.getBrowseElement().getPi());
        }
        return pis;
    }

    private static void assertRejected(String query, int searchType) {
        PresentationException e = assertThrows(PresentationException.class, () -> openLink(query, searchType), query);
        assertInstanceOf(IllegalUrlParameterException.class, e.getCause(), query);
    }

    /**
     * Returns the date item condition as {@code SearchQueryItem.generateQuery} wrote it before the join was added on execution.
     */
    private static String legacyDateItem(String dateClause) {
        return "(" + dateClause + " _query_:\"{!join from=" + SolrConstants.IDDOC + " to=" + SolrConstants.IDDOC_OWNER + "}" + dateClause + "\")";
    }

    /**
     * @see SearchBean#setExactSearchString(String)
     * @verifies reject local parameters in search string
     */
    @Test
    void setExactSearchString_shouldRejectLocalParametersInSearchString() throws Exception {
        String title = "MD_TITLE:" + RESTRICTED_CHAPTER_TITLE_TERM;
        use(AccessScenario.SUPERUSER);
        assertTrue(openLink(title, SearchHelper.SEARCH_TYPE_REGULAR).contains(OPEN_WORK_RESTRICTED_CHAPTER));

        use(AccessScenario.ANONYMOUS_EXTERNAL);
        assertFalse(openLink(title, SearchHelper.SEARCH_TYPE_REGULAR).contains(OPEN_WORK_RESTRICTED_CHAPTER));
        for (String query : List.of("{!join from=PI_TOPSTRUCT to=PI}" + title,
                "_query_:\"{!join from=PI_TOPSTRUCT to=PI}" + title + "\"",
                "{!join from=PI_TOPSTRUCT to=PI{!join from=PI_TOPSTRUCT to=PI}}" + title,
                "{!join from=EAD_NODE_ID to=EAD_NODE_ID}" + title,
                "{!join from=IDDOC to=IDDOC_OWNER}" + title)) {
            assertRejected(query, SearchHelper.SEARCH_TYPE_REGULAR);
            assertRejected(query, SearchHelper.SEARCH_TYPE_ADVANCED);
        }
    }

    /**
     * @see SearchBean#setExactSearchString(String)
     * @verifies find same hits for legacy date item link as for current form
     */
    @Test
    void setExactSearchString_shouldFindSameHitsForLegacyDateItemLinkAsForCurrentForm() throws Exception {
        Set<String> current = openLink("(+(" + DATE_RANGE + "))", SearchHelper.SEARCH_TYPE_ADVANCED);
        assertTrue(current.containsAll(Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04)), current.toString());
        assertEquals(current, openLink("(+" + legacyDateItem(DATE_RANGE) + ")", SearchHelper.SEARCH_TYPE_ADVANCED));
        assertEquals(current, openLink("(+" + legacyDateItem(DATE_RANGE) + ")", SearchHelper.SEARCH_TYPE_REGULAR));
    }

    /**
     * @see SearchBean#setExactSearchString(String)
     * @verifies reject altered legacy date item forms
     */
    @Test
    void setExactSearchString_shouldRejectAlteredLegacyDateItemForms() {
        for (String query : List.of(
                "(+(" + DATE_RANGE + " _query_:\"{!join from=PI_TOPSTRUCT to=PI}" + DATE_RANGE + "\"))",
                "(+(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER v=$q}" + DATE_RANGE + "\"))",
                "(+" + legacyDateItem(SolrConstants.CALENDAR_DAY + ":[1901030a TO 19010304]") + ")",
                "(+(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}" + DATE_RANGE + " OR PI:*\"))")) {
            assertRejected(query, SearchHelper.SEARCH_TYPE_ADVANCED);
        }
    }

    /**
     * @see SearchBean#search()
     * @verifies reject filter query parameter with local parameters
     */
    @Test
    void search_shouldRejectFilterQueryParameterWithLocalParameters() {
        SearchBean searchBean = Mockito.spy(newSearchBean());
        Mockito.doThrow(new IllegalArgumentException("Query syntax not allowed")).when(searchBean).getEffectiveFilterQuery();
        PresentationException e = assertThrows(PresentationException.class, searchBean::search);
        assertInstanceOf(IllegalUrlParameterException.class, e.getCause());
        assertEquals(null, searchBean.getCurrentSearch());
    }

    /**
     * Opens the search link of the given query with the given facet segment and returns the PIs of the hits.
     */
    private static Set<String> openLinkWithFacets(String query, String facets) throws Exception {
        SearchBean searchBean = newSearchBean();
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_REGULAR);
        searchBean.setExactSearchString(linkSegment(query));
        searchBean.getFacets().setActiveFacetString(facets);
        searchBean.search();
        assertTrue(searchBean.getFacets().generateFacetFilterQueries(true).stream().noneMatch(q -> q.contains("{!") || q.contains("_query_")),
                facets);
        return pis(searchBean);
    }

    /**
     * @see SearchBean#search()
     * @verifies ignore facet links whose field carries query syntax
     */
    @Test
    void search_shouldIgnoreFacetLinksWhoseFieldCarriesQuerySyntax() throws Exception {
        String work = "PI:" + OPEN_WORK_RESTRICTED_CHAPTER;
        String join = "{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:" + RESTRICTED_CHAPTER_TITLE_TERM;
        for (String facets : List.of(join, FacetItem.EXCLUDE_PREFIX + join, FacetItem.EXCLUDE_PREFIX + "_query_:\"" + join + "\"",
                SolrConstants.DC + ":a OR " + join)) {
            assertTrue(openLinkWithFacets(work, facets).contains(OPEN_WORK_RESTRICTED_CHAPTER), facets);
        }
        // Ordinary facets still filter
        assertTrue(openLinkWithFacets(work, SolrConstants.DC + ":" + OPEN_WORK_COLLECTION).contains(OPEN_WORK_RESTRICTED_CHAPTER));
        assertFalse(openLinkWithFacets(work, SolrConstants.DC + ":idxtest").contains(OPEN_WORK_RESTRICTED_CHAPTER));
        assertFalse(openLinkWithFacets(work, FacetItem.EXCLUDE_PREFIX + SolrConstants.DC + ":" + OPEN_WORK_COLLECTION)
                .contains(OPEN_WORK_RESTRICTED_CHAPTER));
    }

    /**
     * @see SearchBean#search()
     * @verifies ignore facet links whose value carries query syntax
     */
    @Test
    void search_shouldIgnoreFacetLinksWhoseValueCarriesQuerySyntax() throws Exception {
        String work = "PI:" + OPEN_WORK_RESTRICTED_CHAPTER;
        String probe = "DOCSTRCT_SUB:x _query_:\"\\u007B!join from=PI_TOPSTRUCT to=PI}MD_TITLE:%s\"";
        assertEquals(openLinkWithFacets(work, probe.formatted("Quatschwortxyz")),
                openLinkWithFacets(work, probe.formatted(RESTRICTED_CHAPTER_TITLE_TERM)));
    }

    /**
     * @see SearchBean#executeSearch()
     * @verifies reject only the search of the request with the rejected search string
     */
    @Test
    void executeSearch_shouldRejectOnlyTheSearchOfTheRequestWithTheRejectedSearchString() throws Exception {
        SearchBean searchBean = newSearchBean();
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_REGULAR);
        searchBean.setExactSearchString(linkSegment("{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:" + RESTRICTED_CHAPTER_TITLE_TERM));
        assertThrows(PresentationException.class, searchBean::search);
        // A later request that only carries facets searches normally
        searchBean.getFacets().setActiveFacetString(SolrConstants.DC + ":" + OPEN_WORK_COLLECTION);
        assertDoesNotThrow(() -> {
            searchBean.search();
        });
    }

    /**
     * @see SearchBean#executeSearch()
     * @verifies reject sort by a field the index does not know and reset the sort
     */
    @Test
    void executeSearch_shouldRejectSortByAFieldTheIndexDoesNotKnowAndResetTheSort() throws Exception {
        SearchBean searchBean = newSearchBean();
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_REGULAR);
        searchBean.setExactSearchString(linkSegment(SolrConstants.PI + ":" + OPEN_WORK_RESTRICTED_CHAPTER));
        searchBean.setSortString("!MD_NOT_IN_INDEX");
        PresentationException e = assertThrows(PresentationException.class, searchBean::search);
        assertInstanceOf(IllegalUrlParameterException.class, e.getCause());
        // The rejected sort does not stay in the session
        assertDoesNotThrow(() -> {
            searchBean.search();
        });
        searchBean.setSortString("!SORT_TITLE_LANG_DE");
        assertDoesNotThrow(() -> {
            searchBean.search();
        });
        assertEquals(Set.of(OPEN_WORK_RESTRICTED_CHAPTER), pis(searchBean));
    }

    /**
     * @see SearchBean#executeSearch()
     * @verifies search with a configured default sort field that no document has
     */
    @Test
    void executeSearch_shouldSearchWithAConfiguredDefaultSortFieldThatNoDocumentHas() throws Exception {
        String unfilledField = "SORT_NOT_FILLED_YET";
        Configuration configuration = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(List.of("RELEVANCE", "!" + unfilledField)).when(configuration).getSortFields();
        Mockito.doReturn("!" + unfilledField).when(configuration).getDefaultSortField(Mockito.any());
        DataManager.getInstance().injectConfiguration(configuration);

        SearchBean searchBean = newSearchBean();
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_REGULAR);
        searchBean.setExactSearchString(linkSegment(SolrConstants.PI + ":" + OPEN_WORK_RESTRICTED_CHAPTER));
        searchBean.setSortString("-");
        assertEquals("!" + unfilledField, searchBean.getSortString());
        assertDoesNotThrow(() -> {
            searchBean.search();
        });
        assertEquals(Set.of(OPEN_WORK_RESTRICTED_CHAPTER), pis(searchBean));
        // A sort by an unfilled field that is not configured comes from the URL and is still checked
        searchBean.setSortString("SORT_NOT_CONFIGURED_EITHER");
        assertThrows(PresentationException.class, searchBean::search);
    }

    /**
     * Runs an advanced search for works of the author without the given title term in a NOT line.
     */
    private static Set<String> authorWorksWithoutTitle(String titleTerm) throws Exception {
        SearchBean searchBean = newSearchBean();
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_ADVANCED);
        SearchQueryGroup group = searchBean.getAdvancedSearchQueryGroup();
        group.addNewQueryItem("MD_TITLE", 0);
        SearchQueryItem author = group.getQueryItems().get(0);
        author.setField("MD_AUTHOR");
        author.setOperator(SearchItemOperator.AND);
        author.setValue("Mustermann");
        SearchQueryItem title = group.getQueryItems().get(1);
        title.setField("MD_TITLE");
        title.setOperator(SearchItemOperator.NOT);
        title.setValue(titleTerm);
        searchBean.searchAdvanced(false);
        searchBean.executeSearch();
        return pis(searchBean);
    }

    /**
     * @see SearchBean#executeSearch()
     * @verifies not exclude a work for a NOT item that only matches a section the agent may not list
     */
    @Test
    void executeSearch_shouldNotExcludeAWorkForANOTItemThatOnlyMatchesASectionTheAgentMayNotList() throws Exception {
        Set<String> withoutRestrictedTitle = authorWorksWithoutTitle(RESTRICTED_CHAPTER_TITLE_TERM);
        assertTrue(withoutRestrictedTitle.contains(OPEN_WORK_RESTRICTED_CHAPTER), withoutRestrictedTitle.toString());
        Set<String> withoutOpenTitle = authorWorksWithoutTitle(OPEN_CHAPTER_TITLE_TERM);
        assertFalse(withoutOpenTitle.contains(OPEN_WORK_RESTRICTED_CHAPTER), withoutOpenTitle.toString());

        use(AccessScenario.SUPERUSER);
        Set<String> superuserWithoutRestrictedTitle = authorWorksWithoutTitle(RESTRICTED_CHAPTER_TITLE_TERM);
        assertFalse(superuserWithoutRestrictedTitle.contains(OPEN_WORK_RESTRICTED_CHAPTER), superuserWithoutRestrictedTitle.toString());
    }
}
