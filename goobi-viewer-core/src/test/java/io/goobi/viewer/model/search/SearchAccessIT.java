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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_OPEN_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks the aggregated main search and its hit count for works whose sections carry different access conditions than the work.
 */
@ResourceLock("DataManager")
class SearchAccessIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final int HITS_PER_PAGE = 50;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN_WORK_RESTRICTED_CHAPTER, RESTRICTED_WORK_OPEN_CHAPTER));
    }

    @BeforeEach
    void startAsAnonymousExternal() throws Exception {
        use(AccessScenario.ANONYMOUS_EXTERNAL);
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    private static void use(AccessScenario scenario) throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
    }

    private static Search aggregatedSearch(String query) throws Exception {
        Search search =
                new Search(SearchHelper.SEARCH_TYPE_REGULAR, null, new ArrayList<>(List.of(SearchResultGroup.createDefaultGroup())), List.of());
        search.setQuery(query);
        search.setPage(1);
        search.execute(new SearchFacets(), null, HITS_PER_PAGE, Locale.ENGLISH, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        return search;
    }

    private static Set<String> pis(Search search) {
        Set<String> pis = new HashSet<>();
        for (SearchHit hit : search.getHits()) {
            pis.add(hit.getBrowseElement().getPi());
        }
        return pis;
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies not list work matched only in inaccessible section
     */
    @Test
    void execute_shouldNotListWorkMatchedOnlyInInaccessibleSection() throws Exception {
        use(AccessScenario.SUPERUSER);
        String query = "FULLTEXT:" + TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK;
        assertEquals(Set.of(OPEN_WORK_RESTRICTED_CHAPTER), pis(aggregatedSearch(query)));

        use(AccessScenario.ANONYMOUS_EXTERNAL);
        Set<String> openChapterPis = pis(aggregatedSearch("FULLTEXT:" + TOKEN_OPEN_CHAPTER));
        assertTrue(openChapterPis.contains(OPEN_WORK_RESTRICTED_CHAPTER), openChapterPis.toString());
        Search search = aggregatedSearch(query);
        assertTrue(search.getHits().isEmpty(), pis(search).toString());
        assertEquals(0, search.getHitsCount());
    }

    /**
     * @see SearchBean#getQueryResultCount(String)
     * @verifies not count inaccessible work with open section
     */
    @Test
    void getQueryResultCount_shouldNotCountInaccessibleWorkWithOpenSection() throws Exception {
        String query = SearchHelper.prepareQuery("DC:" + IndexTestRecords.COLLECTION_MIXED);
        use(AccessScenario.SUPERUSER);
        assertEquals(2, new SearchBean().getQueryResultCount(query));

        use(AccessScenario.ANONYMOUS_EXTERNAL);
        Search search = aggregatedSearch("DC:" + IndexTestRecords.COLLECTION_MIXED);
        assertEquals(Set.of(OPEN_WORK_RESTRICTED_CHAPTER), pis(search));
        long count = new SearchBean().getQueryResultCount(query);
        assertEquals(search.getHits().size(), count);
        assertEquals(1, count);
    }
}
