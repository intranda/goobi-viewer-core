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

import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_QUERY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_FULLTEXT;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import io.goobi.viewer.api.rest.v1.index.IndexResource;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes which works the supported query syntax finds in the simple search, the advanced search, the REST query endpoint and the
 * configured queries, using the synthetic index test records as an anonymous external request.
 */
@Tag("characterization")
class QuerySyntaxCharacterizationIT extends AbstractCharacterizationRestTest {

    private static final String CONFIG_RESULT_GROUPS_ENABLED = "search.resultGroups[@enabled]";
    private static final String RECORD_PI_PREFIX = "idxtest_";
    private static final int HITS_PER_PAGE = 100;
    private static final int MAX_COUNT = 200;

    private static final Set<String> NONE = Set.of();
    private static final Set<String> JUST_OPEN = Set.of(OPEN);
    private static final Set<String> FREE_ISSUES = Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01);
    private static final Set<String> OPEN_AND_FREE_ISSUES = Set.of(OPEN, ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01);
    // idxtest_sperrliste has the author too but lies in a blacklisted collection, which no search lists
    private static final Set<String> AUTHOR_WORKS = Set.of(OPEN, OPEN_WORK_RESTRICTED_CHAPTER, RANK_TITLE, RANK_FULLTEXT);
    private static final Set<String> AUTHOR_WORKS_WITHOUT_OPEN = Set.of(OPEN_WORK_RESTRICTED_CHAPTER, RANK_TITLE, RANK_FULLTEXT);

    private boolean originalResultGroupsEnabled;

    /**
     * One query syntax case.
     *
     * @param name readable case name
     * @param input query as the entry point takes it
     * @param expectedPis expected works of the index test records
     * @param fuzzy whether the fuzzy search switch is on
     */
    record SyntaxCase(String name, String input, Set<String> expectedPis, boolean fuzzy) {

        SyntaxCase(String name, String input, Set<String> expectedPis) {
            this(name, input, expectedPis, false);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * One line of the advanced search form.
     *
     * @param field index field
     * @param operator operator of the line
     * @param value value or lower range boundary
     * @param value2 upper range boundary or null
     */
    record AdvancedLine(String field, SearchItemOperator operator, String value, String value2) {
    }

    /**
     * One advanced search case.
     *
     * @param name readable case name
     * @param lines lines of the advanced search form
     * @param fuzzy whether the fuzzy search switch is on
     * @param expectedPis expected works of the index test records
     */
    record AdvancedCase(String name, List<AdvancedLine> lines, boolean fuzzy, Set<String> expectedPis) {

        @Override
        public String toString() {
            return name;
        }
    }

    @BeforeAll
    void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, OPEN_WORK_RESTRICTED_CHAPTER, IP_ONLY, ISSUE_1901_03_01, ISSUE_1901_03_02, ISSUE_1901_03_04,
                ISSUE_1901_04_01, ISSUE_1902_01_02, NEWSPAPER_GROUP, RANK_TITLE, RANK_FULLTEXT));
    }

    @BeforeEach
    void bindAnonymousExternal() throws Exception {
        originalResultGroupsEnabled = DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled();
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, false);
        AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
    }

    @AfterEach
    void resetConfiguration() {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, originalResultGroupsEnabled);
    }

    private static Set<String> recordsOf(Set<String> pis) {
        Set<String> records = new HashSet<>();
        for (String pi : pis) {
            if (pi != null && pi.startsWith(RECORD_PI_PREFIX) && !NEWSPAPER_GROUP.equals(pi)) {
                records.add(pi);
            }
        }
        return records;
    }

    private static Set<String> pis(List<SearchHit> hits) {
        Set<String> pis = new HashSet<>();
        for (SearchHit hit : hits) {
            pis.add(hit.getBrowseElement().getPi());
        }
        return recordsOf(pis);
    }

    private static SearchBean newSearchBean(boolean fuzzy) {
        NavigationHelper navigationHelper = Mockito.mock(NavigationHelper.class);
        Mockito.when(navigationHelper.getSubThemeDiscriminatorQuerySuffix()).thenReturn("");
        Mockito.when(navigationHelper.getLocale()).thenReturn(Locale.ENGLISH);
        SearchBean searchBean = new SearchBean();
        searchBean.setNavigationHelper(navigationHelper);
        searchBean.setHitsPerPage(HITS_PER_PAGE);
        searchBean.setFuzzySearchEnabled(fuzzy);
        return searchBean;
    }

    private static Set<String> simpleSearch(String input, boolean fuzzy) throws Exception {
        SearchBean searchBean = newSearchBean(fuzzy);
        searchBean.setSearchString(input);
        searchBean.searchSimple();
        searchBean.executeSearch();
        return pis(searchBean.getCurrentSearch().getHits());
    }

    private static Set<String> advancedSearch(AdvancedCase syntaxCase) throws Exception {
        SearchBean searchBean = newSearchBean(syntaxCase.fuzzy());
        searchBean.setActiveSearchType(SearchHelper.SEARCH_TYPE_ADVANCED);
        SearchQueryGroup group = searchBean.getAdvancedSearchQueryGroup();
        for (int i = 0; i < syntaxCase.lines().size(); i++) {
            AdvancedLine line = syntaxCase.lines().get(i);
            if (i > 0) {
                group.addNewQueryItem(line.field(), i - 1);
            }
            SearchQueryItem item = group.getQueryItems().get(i);
            item.setField(line.field());
            item.setOperator(line.operator());
            item.setValue(line.value());
            if (line.value2() != null) {
                item.setValue2(line.value2());
            }
        }
        searchBean.searchAdvanced(false);
        searchBean.executeSearch();
        return pis(searchBean.getCurrentSearch().getHits());
    }

    private Set<String> restQuery(String query) {
        RecordsRequestParameters params = new RecordsRequestParameters();
        params.setQuery(query);
        params.setCount(MAX_COUNT);
        params.setResultFields(List.of(SolrConstants.PI, SolrConstants.PI_TOPSTRUCT));
        try (Response response = target(urls.path(INDEX, INDEX_QUERY).build())
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.entity(params, MediaType.APPLICATION_JSON))) {
            assertEquals(200, response.getStatus());
            JSONArray docs = new JSONObject(response.readEntity(String.class)).getJSONArray("docs");
            Set<String> pis = new HashSet<>();
            for (int i = 0; i < docs.length(); i++) {
                JSONObject doc = docs.getJSONObject(i);
                pis.add(doc.optString(SolrConstants.PI_TOPSTRUCT, doc.optString(SolrConstants.PI)));
            }
            return recordsOf(pis);
        }
    }

    private static Set<String> executeSearch(String query) throws Exception {
        Search search = new Search(SearchHelper.SEARCH_TYPE_REGULAR, null, new ArrayList<>(List.of(SearchResultGroup.createDefaultGroup())),
                List.of());
        search.setQuery(query);
        search.setPage(1);
        search.execute(new SearchFacets(), null, HITS_PER_PAGE, Locale.ENGLISH, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        return pis(search.getHits());
    }

    private static AdvancedLine line(String field, String value) {
        return new AdvancedLine(field, SearchItemOperator.AND, value, null);
    }

    private static AdvancedLine orLine(String field, String value) {
        return new AdvancedLine(field, SearchItemOperator.OR, value, null);
    }

    private static AdvancedLine notLine(String field, String value) {
        return new AdvancedLine(field, SearchItemOperator.NOT, value, null);
    }

    static Stream<Arguments> simpleCases() {
        return Stream.of(
                new SyntaxCase("phrase", "\"silberne Lindenfrucht\"", JUST_OPEN),
                new SyntaxCase("phrase whose words do not follow each other", "\"silberne Linde\"", NONE),
                new SyntaxCase("fuzzy", "Nbelharfe", JUST_OPEN, true),
                new SyntaxCase("without fuzzy", "Nbelharfe", NONE),
                new SyntaxCase("phrase words separated", "silberne Lindenfrucht", JUST_OPEN),
                new SyntaxCase("truncation", "Moorpfad*", JUST_OPEN),
                new SyntaxCase("AND", "Kupferlot AND Glasmeister", JUST_OPEN),
                new SyntaxCase("AND of words from different works", "Nebelharfe AND Hafenbericht", NONE),
                new SyntaxCase("OR", "Nebelharfe OR Hafenbericht", OPEN_AND_FREE_ISSUES),
                new SyntaxCase("proximity 3", "\"Kupferlot Glasmeister\"~3", JUST_OPEN),
                new SyntaxCase("proximity 2", "\"Kupferlot Glasmeister\"~2", NONE),
                new SyntaxCase("proximity 8", "\"Kupferlot Glasmeister\"~8", JUST_OPEN),
                new SyntaxCase("diacritics folded", "Brule", JUST_OPEN),
                new SyntaxCase("diacritics", "Brûlé", JUST_OPEN),
                new SyntaxCase("hyphenated name", "Brûlé-Nørgaard", JUST_OPEN),
                new SyntaxCase("hyphenated name as phrase", "\"Brûlé-Nørgaard\"", JUST_OPEN),
                new SyntaxCase("hyphenated name as phrase with wrong part", "\"Brule-Nordgaard\"", NONE))
                .map(Arguments::of);
    }

    /**
     * @see SearchBean#searchSimple()
     * @verifies find expected works for query syntax
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("simpleCases")
    void searchSimple_shouldFindExpectedWorksForQuerySyntax(SyntaxCase syntaxCase) throws Exception {
        assertEquals(syntaxCase.expectedPis(), simpleSearch(syntaxCase.input(), syntaxCase.fuzzy()), syntaxCase.name());
    }

    static Stream<Arguments> advancedCases() {
        return Stream.of(
                new AdvancedCase("phrase", List.of(line("FULLTEXT", "\"silberne Lindenfrucht\"")), false, JUST_OPEN),
                new AdvancedCase("phrase whose words do not follow each other", List.of(line("FULLTEXT", "\"silberne Linde\"")), false, NONE),
                new AdvancedCase("truncation", List.of(line("FULLTEXT", "Moorpfad*")), false, JUST_OPEN),
                new AdvancedCase("field MD_AUTHOR", List.of(line("MD_AUTHOR", "Mustermann")), false, AUTHOR_WORKS),
                new AdvancedCase("year range", List.of(new AdvancedLine("MD_YEARPUBLISH", SearchItemOperator.AND, "1900", "1903")), false, FREE_ISSUES),
                new AdvancedCase("AND", List.of(line("FULLTEXT", "Kupferlot"), line("FULLTEXT", "Glasmeister")), false, JUST_OPEN),
                new AdvancedCase("AND of words from different works", List.of(line("FULLTEXT", "Nebelharfe"), line("FULLTEXT", "Hafenbericht")),
                        false, NONE),
                new AdvancedCase("OR", List.of(orLine("FULLTEXT", "Nebelharfe"), orLine("FULLTEXT", "Hafenbericht")), false,
                        OPEN_AND_FREE_ISSUES),
                new AdvancedCase("NOT line", List.of(line("MD_AUTHOR", "Mustermann"), notLine("FULLTEXT", "Nebelharfe")), false,
                        AUTHOR_WORKS_WITHOUT_OPEN),
                new AdvancedCase("NOT line of absent word", List.of(line("MD_AUTHOR", "Mustermann"), notLine("FULLTEXT", "Hafenbericht")), false,
                        AUTHOR_WORKS),
                new AdvancedCase("fuzzy", List.of(line("FULLTEXT", "Nbelharfe")), true, JUST_OPEN),
                new AdvancedCase("without fuzzy", List.of(line("FULLTEXT", "Nbelharfe")), false, NONE),
                new AdvancedCase("proximity 3", List.of(line("FULLTEXT", "\"Kupferlot Glasmeister\"~3")), false, JUST_OPEN),
                new AdvancedCase("proximity 2", List.of(line("FULLTEXT", "\"Kupferlot Glasmeister\"~2")), false, NONE),
                new AdvancedCase("proximity 8", List.of(line("FULLTEXT", "\"Kupferlot Glasmeister\"~8")), false, JUST_OPEN),
                new AdvancedCase("calendar day range",
                        List.of(new AdvancedLine(SolrConstants.CALENDAR_DAY, SearchItemOperator.AND, "19010301", "19010304")), false,
                        Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04)),
                new AdvancedCase("diacritics folded", List.of(line("FULLTEXT", "Brule")), false, JUST_OPEN),
                new AdvancedCase("diacritics", List.of(line("FULLTEXT", "Brûlé")), false, JUST_OPEN),
                new AdvancedCase("hyphenated name", List.of(line("FULLTEXT", "Brûlé-Nørgaard")), false, JUST_OPEN),
                new AdvancedCase("hyphenated name with wrong part", List.of(line("FULLTEXT", "Brule-Nordgaard")), false, NONE))
                .map(Arguments::of);
    }

    /**
     * @see SearchBean#searchAdvanced()
     * @verifies find expected works for query syntax
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("advancedCases")
    void searchAdvanced_shouldFindExpectedWorksForQuerySyntax(AdvancedCase syntaxCase) throws Exception {
        assertEquals(syntaxCase.expectedPis(), advancedSearch(syntaxCase), syntaxCase.name());
    }

    static Stream<Arguments> restCases() {
        return Stream.of(
                new SyntaxCase("phrase", "FULLTEXT:\"silberne Lindenfrucht\"", JUST_OPEN),
                new SyntaxCase("phrase with reversed words", "FULLTEXT:\"Lindenfrucht silberne\"", JUST_OPEN),
                new SyntaxCase("phrase whose words do not follow each other", "FULLTEXT:\"silberne Linde\"", NONE),
                new SyntaxCase("truncation", "FULLTEXT:Moorpfad*", JUST_OPEN),
                new SyntaxCase("field MD_AUTHOR", "MD_AUTHOR:\"Mustermann, Erika\"", AUTHOR_WORKS),
                new SyntaxCase("year range", "YEAR:[1900 TO 1903]", FREE_ISSUES),
                new SyntaxCase("AND", "FULLTEXT:Kupferlot AND FULLTEXT:Glasmeister", JUST_OPEN),
                new SyntaxCase("AND of words from different works", "FULLTEXT:Nebelharfe AND FULLTEXT:Hafenbericht", NONE),
                new SyntaxCase("OR", "FULLTEXT:Nebelharfe OR FULLTEXT:Hafenbericht", OPEN_AND_FREE_ISSUES),
                new SyntaxCase("NOT", "+MD_AUTHOR:Mustermann -SUPERFULLTEXT:Nebelharfe", AUTHOR_WORKS_WITHOUT_OPEN),
                new SyntaxCase("fuzzy", "FULLTEXT:Nbelharfe~1", JUST_OPEN),
                new SyntaxCase("without fuzzy", "FULLTEXT:Nbelharfe", NONE),
                new SyntaxCase("proximity 3", "FULLTEXT:\"Kupferlot Glasmeister\"~3", JUST_OPEN),
                new SyntaxCase("proximity 2", "FULLTEXT:\"Kupferlot Glasmeister\"~2", NONE),
                new SyntaxCase("proximity 8", "FULLTEXT:\"Kupferlot Glasmeister\"~8", JUST_OPEN),
                new SyntaxCase("calendar day range", "YEARMONTHDAY:[19010301 TO 19010304]", Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04)),
                new SyntaxCase("diacritics folded", "FULLTEXT:Brule", JUST_OPEN),
                new SyntaxCase("diacritics", "FULLTEXT:Brûlé", JUST_OPEN),
                new SyntaxCase("hyphenated name", "FULLTEXT:\"Brûlé-Nørgaard\"", JUST_OPEN),
                new SyntaxCase("hyphenated name with wrong part", "FULLTEXT:\"Brule-Nordgaard\"", NONE),
                new SyntaxCase("group boost", "(FULLTEXT:Nebelharfe FULLTEXT:Hafenbericht)^2", OPEN_AND_FREE_ISSUES),
                new SyntaxCase("boost inside group", "FULLTEXT:(Nebelharfe^2 Hafenbericht)", OPEN_AND_FREE_ISSUES))
                .map(Arguments::of);
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies find expected works for query syntax
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("restCases")
    void getRecordsForQuery_shouldFindExpectedWorksForQuerySyntax(SyntaxCase syntaxCase) {
        assertEquals(syntaxCase.expectedPis(), restQuery(syntaxCase.input()), syntaxCase.name());
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies find expected works for configured queries
     */
    @Test
    void execute_shouldFindExpectedWorksForConfiguredQueries() throws Exception {
        assertEquals(JUST_OPEN, executeSearch("+DC:" + IndexTestRecords.COLLECTION + ".alpha"));
        assertEquals(FREE_ISSUES, executeSearch("+DC:" + IndexTestRecords.COLLECTION + ".zeitung"));
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, executeSearch("DC:" + IndexTestRecords.COLLECTION + "*"));
    }

    /**
     * @see Campaign#getNumRecords()
     * @verifies count records matching campaign query
     */
    @Test
    void getNumRecords_shouldCountRecordsMatchingCampaignQuery() throws Exception {
        Campaign campaign = new Campaign();
        campaign.setSolrQuery("+DC:" + IndexTestRecords.COLLECTION + ".alpha");
        assertEquals(1, campaign.getNumRecords());
    }
}
