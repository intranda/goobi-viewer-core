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
package io.goobi.viewer.model.statistics.index;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.api.rest.model.statistics.index.CollectionStatistic;
import io.goobi.viewer.api.rest.model.statistics.index.PublicationTypeStatistic;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the counts of the index statistics per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class IndexStatisticsServiceCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String FILTER = "DC:" + IndexTestRecords.COLLECTION;
    private static final int SIZE = 20;
    private static final String NEWSPAPER_PREFIX = "idxtest_zeitung_";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, ISSUE_1901_03_01));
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

    /**
     * @see IndexStatisticsService#getTopCollections(int, Locale, String)
     * @verifies count accessible works
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getTopCollections_shouldCountAccessibleWorks(AccessScenario scenario) throws Exception {
        use(scenario);
        Map<String, Long> counts = new HashMap<>();
        for (CollectionStatistic statistic : new IndexStatisticsService().getTopCollections(SIZE, Locale.ENGLISH, FILTER)) {
            counts.put(statistic.name(), statistic.count());
        }
        long issues = IndexTestRecords.expectedWorks(scenario).stream().filter(pi -> pi.startsWith(NEWSPAPER_PREFIX)).count();
        assertEquals(IndexTestRecords.expectedWorks(scenario).size(), counts.get(IndexTestRecords.COLLECTION), scenario.name());
        assertEquals(issues, counts.get(IndexTestRecords.COLLECTION + ".zeitung"), scenario.name());
    }

    /**
     * @see IndexStatisticsService#getPublicationTypes(Locale, String)
     * @verifies count accessible works
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getPublicationTypes_shouldCountAccessibleWorks(AccessScenario scenario) throws Exception {
        use(scenario);
        Map<String, Long> counts = new HashMap<>();
        for (PublicationTypeStatistic statistic : new IndexStatisticsService().getPublicationTypes(Locale.ENGLISH, FILTER)) {
            counts.put(statistic.query(), statistic.count());
        }
        long issues = IndexTestRecords.expectedWorks(scenario).stream().filter(pi -> pi.startsWith(NEWSPAPER_PREFIX)).count();
        assertEquals(IndexTestRecords.expectedWorks(scenario).size() - issues, counts.get("monograph"), scenario.name());
        assertEquals(issues, counts.get("issue"), scenario.name());
    }
}
