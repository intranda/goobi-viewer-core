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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.HIDDEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes which terms the tag cloud offers for hidden records, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class TagCloudBeanCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String TITLE_WORD_OF_HIDDEN = "ausgeblendet";
    private static final String TITLE_WORD_OF_OPEN = "abhandlung";
    private static final int MAX_TAGS = 500;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, HIDDEN));
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    /**
     * @see TagCloudBean#getTags(String, boolean, int, String)
     * @verifies not contain term of hidden record
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getTags_shouldNotContainTermOfHiddenRecord(AccessScenario scenario) throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
        Set<String> names = new TagCloudBean().getTags("MD_TITLE", false, MAX_TAGS, " +DC:" + IndexTestRecords.COLLECTION)
                .stream()
                .map(tag -> tag.getName())
                .collect(Collectors.toSet());
        assertTrue(names.contains(TITLE_WORD_OF_OPEN), scenario.name());
        assertFalse(names.contains(TITLE_WORD_OF_HIDDEN), scenario.name());
    }
}
