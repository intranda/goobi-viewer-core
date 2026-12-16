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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the new hits a saved search reports.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class SearchHitsNotifierCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String CONFIG_RESULT_GROUPS_ENABLED = "search.resultGroups[@enabled]";

    private static boolean originalResultGroupsEnabled;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        originalResultGroupsEnabled = DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled();
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    @AfterEach
    void resetConfiguration() {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, originalResultGroupsEnabled);
    }

    /**
     * @see SearchHitsNotifier#getNewHits(Search)
     * @verifies report open work among new hits of saved search with empty hit list
     */
    @Test
    void getNewHits_shouldReportOpenWorkAmongNewHitsOfSavedSearchWithEmptyHitList() throws Exception {
        TestUtils.mockFacesContext();
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, false);

        Search search = new Search();
        search.setQuery("+DC:" + IndexTestRecords.COLLECTION + ".alpha");
        search.setLastHitsCount(0);
        search.setPage(1);

        List<SearchHit> newHits = new SearchHitsNotifier().getNewHits(search);

        assertTrue(newHits.stream().anyMatch(hit -> OPEN.equals(hit.getBrowseElement().getPi())), "New hits do not contain " + OPEN);
    }
}
