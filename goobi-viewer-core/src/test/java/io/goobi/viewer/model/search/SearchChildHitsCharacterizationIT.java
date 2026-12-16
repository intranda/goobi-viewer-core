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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_CHAPTER_LOGID;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_PAGE_3_CHAPTER_LOGID;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_PAGE_3_ORDER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_COINED_WORD;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_OPEN_CHAPTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the child hits (sections and pages) that the aggregated main search returns under a work hit, using the synthetic index test
 * records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class SearchChildHitsCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final int HITS_PER_PAGE = 50;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, OPEN_WORK_RESTRICTED_CHAPTER, RESTRICTED_WORK_OPEN_CHAPTER));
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

    private static Search aggregatedSearch(String token) throws Exception {
        Search search = new Search(SearchHelper.SEARCH_TYPE_REGULAR, null, new ArrayList<>(List.of(SearchResultGroup.createDefaultGroup())), List.of());
        search.setQuery("FULLTEXT:" + token);
        search.setExpandQuery("FULLTEXT:" + token);
        search.setPage(1);
        search.execute(new SearchFacets(), null, HITS_PER_PAGE, Locale.ENGLISH, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        return search;
    }

    private static Map<String, SearchHit> hitsByPi(Search search) {
        Map<String, SearchHit> hits = new HashMap<>();
        for (SearchHit hit : search.getHits()) {
            hits.put(hit.getBrowseElement().getPi(), hit);
        }
        return hits;
    }

    private static void populate(SearchHit hit) throws Exception {
        hit.populateChildren(HITS_PER_PAGE, 0, Locale.ENGLISH, AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL));
    }

    private static SearchHit section(SearchHit work, String logId) {
        List<SearchHit> sections = work.getChildren().stream().filter(c -> logId.equals(c.getBrowseElement().getLogId())).toList();
        assertEquals(1, sections.size(), work.getChildren().toString());
        return sections.get(0);
    }

    private static Set<Integer> pageOrders(SearchHit hit) {
        Set<Integer> orders = new TreeSet<>();
        for (SolrDocument child : hit.getChildDocs()) {
            assertEquals("PAGE", child.getFieldValue(SolrConstants.DOCTYPE));
            orders.add((Integer) child.getFieldValue(SolrConstants.ORDER));
        }
        return orders;
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies return open sections and pages as child hits
     */
    @Test
    void execute_shouldReturnOpenSectionsAndPagesAsChildHits() throws Exception {
        Search search = aggregatedSearch(TOKEN_COINED_WORD);
        Map<String, SearchHit> hits = hitsByPi(search);
        assertEquals(Set.of(OPEN), hits.keySet());
        SearchHit hit = hits.get(OPEN);
        assertEquals(1, hit.getChildDocs().size(), hit.getChildDocs().toString());
        SolrDocument page = hit.getChildDocs().get(0);
        assertEquals(OPEN_PAGE_3_ORDER, page.getFieldValue(SolrConstants.ORDER));
        assertEquals(OPEN_PAGE_3_CHAPTER_LOGID, page.getFieldValue(SolrConstants.LOGID));
        assertEquals(OPEN, page.getFieldValue(SolrConstants.PI_TOPSTRUCT));

        populate(hit);
        assertEquals(1, hit.getChildren().size(), hit.getChildren().toString());
        SearchHit section = section(hit, OPEN_PAGE_3_CHAPTER_LOGID);
        assertEquals(1, section.getChildren().size(), section.getChildren().toString());
        assertEquals(OPEN_PAGE_3_ORDER, section.getChildren().get(0).getBrowseElement().getImageNo());
    }

    /**
     * @see Search#execute(SearchFacets, java.util.Map, int, Locale, boolean, SearchAggregationType)
     * @verifies return open pages of work with inaccessible section as child hits
     */
    @Test
    void execute_shouldReturnOpenPagesOfWorkWithInaccessibleSectionAsChildHits() throws Exception {
        Map<String, SearchHit> hits = hitsByPi(aggregatedSearch(TOKEN_OPEN_CHAPTER));
        assertEquals(Set.of(OPEN_WORK_RESTRICTED_CHAPTER), hits.keySet());
        SearchHit hit = hits.get(OPEN_WORK_RESTRICTED_CHAPTER);
        assertEquals(Set.of(1, 2), pageOrders(hit));
        for (SolrDocument child : hit.getChildDocs()) {
            assertEquals(OPEN_CHAPTER_LOGID, child.getFieldValue(SolrConstants.LOGID));
        }
        populate(hit);
        SearchHit section = section(hit, OPEN_CHAPTER_LOGID);
        Set<Integer> populatedPages = new TreeSet<>();
        for (SearchHit page : section.getChildren()) {
            populatedPages.add(page.getBrowseElement().getImageNo());
        }
        assertEquals(Set.of(1, 2), populatedPages);

        use(AccessScenario.SUPERUSER);
        Map<String, SearchHit> control = hitsByPi(aggregatedSearch(TOKEN_OPEN_CHAPTER));
        assertEquals(Set.of(OPEN_WORK_RESTRICTED_CHAPTER, RESTRICTED_WORK_OPEN_CHAPTER), control.keySet());
    }

    /**
     * @see SearchHelper#searchWithAggregation(String, int, int, List, List, List, java.util.Map, java.util.Map, List, String, Locale, boolean, int,
     *      io.goobi.viewer.model.security.user.User)
     * @verifies attach child hits of owner only
     */
    @Test
    void searchWithAggregation_shouldAttachChildHitsOfOwnerOnly() throws Exception {
        use(AccessScenario.SUPERUSER);
        Map<String, SearchHit> hits = hitsByPi(aggregatedSearch(TOKEN_OPEN_CHAPTER));
        assertEquals(2, hits.size());
        for (Map.Entry<String, SearchHit> entry : hits.entrySet()) {
            assertNotNull(entry.getValue().getChildDocs());
            assertFalse(entry.getValue().getChildDocs().isEmpty(), entry.getKey());
            for (SolrDocument child : entry.getValue().getChildDocs()) {
                assertEquals(entry.getKey(), child.getFieldValue(SolrConstants.PI_TOPSTRUCT));
            }
        }
    }
}
