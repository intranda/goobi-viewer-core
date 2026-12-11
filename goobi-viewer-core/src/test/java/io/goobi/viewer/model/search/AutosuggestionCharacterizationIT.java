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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the suggestions the autocompletion offers.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class AutosuggestionCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    /** Keyword from the metadata of {@link IndexTestRecords#OPEN}; the suggestion source holds metadata, not full text. */
    private static final String METADATA_TERM = "Moorkunde";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    /**
     * @see SearchHelper#searchAutosuggestion(String, List)
     * @verifies suggest term of open work
     */
    @Test
    void searchAutosuggestion_shouldSuggestTermOfOpenWork() throws Exception {
        List<String> suggestions = SearchHelper.searchAutosuggestion(METADATA_TERM.substring(0, 5), null);

        assertTrue(suggestions.stream().anyMatch(s -> s.equalsIgnoreCase(METADATA_TERM)),
                "Suggestions do not contain " + METADATA_TERM + ": " + suggestions);
    }
}
