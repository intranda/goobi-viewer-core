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
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Characterizes which records the sitelinks page lists per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class SitelinkBeanCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String CONFIG_FIELD = "sitelinks.sitelinksField";
    private static final String NEWSPAPER_PREFIX = "idxtest_zeitung_";
    private static final Set<String> ALL_ISSUES =
            Set.of(ISSUE_1901_03_01, ISSUE_1901_03_02, ISSUE_1901_03_04, ISSUE_1901_04_01, ISSUE_1902_01_02);

    private String originalField;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.copyOf(ALL_ISSUES));
    }

    @BeforeEach
    void configureSitelinksField() {
        Configuration configuration = DataManager.getInstance().getConfiguration();
        originalField = configuration.getSitelinksField();
        configuration.overrideValue(CONFIG_FIELD, SolrConstants.DC);
    }

    @AfterEach
    void resetScenario() {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_FIELD, originalField);
        AccessScenarios.reset();
    }

    /**
     * @see SitelinkBean#searchAction()
     * @verifies return accessible works
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void searchAction_shouldReturnAccessibleWorks(AccessScenario scenario) throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
        SitelinkBean bean = new SitelinkBean();
        bean.setValue(IndexTestRecords.COLLECTION + ".zeitung");
        bean.searchAction();

        Set<String> expected = new HashSet<>();
        for (String pi : IndexTestRecords.expectedWorks(scenario)) {
            if (pi.startsWith(NEWSPAPER_PREFIX)) {
                expected.add(pi);
            }
        }
        Set<String> actual = new HashSet<>();
        for (String pi : ALL_ISSUES) {
            if (bean.getHits().stream().anyMatch(hit -> hit.getTwo().contains("/" + pi + "/"))) {
                actual.add(pi);
            }
        }
        assertEquals(expected, actual, scenario.name());
        assertEquals(expected.size(), bean.getHits().size(), scenario.name());
    }
}
