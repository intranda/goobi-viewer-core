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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the autosuggestion applies the anonymous access filter when no HTTP request is bound to the current thread.
 */
@ResourceLock("DataManager")
class SearchHelperRequestlessIT extends AbstractDatabaseAndSolrEnabledTest {

    /** Keyword that only occurs in the metadata of {@link IndexTestRecords#IP_ONLY}. */
    private static final String RESTRICTED_METADATA_TERM = "Lesesaal";
    /** Keyword from the metadata of {@link IndexTestRecords#OPEN}. */
    private static final String OPEN_METADATA_TERM = "Moorkunde";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY));
    }

    @BeforeEach
    void startWithoutRequest() {
        AccessScenarios.reset();
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    /**
     * @see SearchHelper#searchAutosuggestion(String, List)
     * @verifies not suggest term of inaccessible work
     */
    @Test
    void searchAutosuggestion_shouldNotSuggestTermOfInaccessibleWork() throws Exception {
        List<String> open = SearchHelper.searchAutosuggestion(OPEN_METADATA_TERM.substring(0, 5), null);
        assertTrue(open.stream().anyMatch(s -> s.equalsIgnoreCase(OPEN_METADATA_TERM)),
                "Suggestions do not contain " + OPEN_METADATA_TERM + ": " + open);

        List<String> suggestions = SearchHelper.searchAutosuggestion(RESTRICTED_METADATA_TERM.substring(0, 5), null);

        assertTrue(suggestions.stream().noneMatch(s -> s.equalsIgnoreCase(RESTRICTED_METADATA_TERM)),
                "Suggestions contain " + RESTRICTED_METADATA_TERM + " of " + IP_ONLY + ": " + suggestions);
    }
}
