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
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_FULLTEXT;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the order in which the main search lists the freely accessible works of the index test records when sorted by title or year.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class SortCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String COLLECTION_QUERY = "+DC:" + IndexTestRecords.COLLECTION;
    private static final String CONFIG_RESULT_GROUPS_ENABLED = "search.resultGroups[@enabled]";
    private static final int HITS_PER_PAGE = 50;

    /** Titles ascending: the three issues (April before March), then the open work, then the two ranking works. */
    private static final List<String> TITLE_ORDER =
            List.of(ISSUE_1901_04_01, ISSUE_1901_03_01, ISSUE_1901_03_04, OPEN, RANK_FULLTEXT, RANK_TITLE);
    private static final List<String> UNIQUE_YEAR_ORDER = List.of(OPEN, RANK_TITLE, RANK_FULLTEXT);
    private static final Set<String> ISSUES_OF_1901 = Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01);

    private boolean originalResultGroupsEnabled;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01, RANK_TITLE, RANK_FULLTEXT));
    }

    @BeforeEach
    void startAsAnonymousExternal() throws Exception {
        originalResultGroupsEnabled = DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled();
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
    }

    @AfterEach
    void resetScenario() {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, originalResultGroupsEnabled);
        AccessScenarios.reset();
    }

    private static List<String> sortedWorks(String sortString) throws Exception {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, false);
        Search search = new Search();
        search.setQuery(COLLECTION_QUERY);
        search.setPage(1);
        search.setSortString(sortString);
        search.execute(new SearchFacets(), null, HITS_PER_PAGE, Locale.ENGLISH, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        List<String> pis = new ArrayList<>();
        for (SearchHit hit : search.getHits()) {
            pis.add(hit.getBrowseElement().getPi());
        }
        return pis;
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies sort works by sort title ascending and descending
     */
    @Test
    void execute_shouldSortWorksBySortTitleAscAndDesc() throws Exception {
        List<String> ascending = sortedWorks("SORT_TITLE");
        assertEquals(TITLE_ORDER, ascending);

        List<String> descending = new ArrayList<>(TITLE_ORDER);
        Collections.reverse(descending);
        assertEquals(descending, sortedWorks("!SORT_TITLE"));
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies sort works by year ascending and descending
     */
    @Test
    void execute_shouldSortWorksByYearAscAndDesc() throws Exception {
        List<String> ascending = sortedWorks("SORTNUM_YEAR");
        assertEquals(UNIQUE_YEAR_ORDER, ascending.subList(0, 3));
        assertEquals(ISSUES_OF_1901, new HashSet<>(ascending.subList(3, 6)));

        List<String> descending = sortedWorks("!SORTNUM_YEAR");
        assertEquals(ISSUES_OF_1901, new HashSet<>(descending.subList(0, 3)));
        List<String> reversedUnique = new ArrayList<>(UNIQUE_YEAR_ORDER);
        Collections.reverse(reversedUnique);
        assertEquals(reversedUnique, descending.subList(3, 6));
    }
}
