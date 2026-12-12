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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.api.rest.model.statistics.index.CollectionStatistic;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the cached index statistics are kept apart per access filter.
 */
@ResourceLock("DataManager")
class IndexStatisticsServiceIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String FILTER = "DC:" + IndexTestRecords.COLLECTION;
    private static final int SIZE = 20;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY));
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

    private static Long countOfCollection(IndexStatisticsService service) throws StatisticsUnavailableException {
        for (CollectionStatistic statistic : service.getTopCollections(SIZE, Locale.ENGLISH, FILTER)) {
            if (IndexTestRecords.COLLECTION.equals(statistic.name())) {
                return statistic.count();
            }
        }
        return null;
    }

    /**
     * @see IndexStatisticsService#getTopCollections(int, Locale, String)
     * @verifies not share results between access filters
     */
    @Test
    void getTopCollections_shouldNotShareResultsBetweenAccessFilters() throws Exception {
        IndexStatisticsService service = new IndexStatisticsService();
        use(AccessScenario.SUPERUSER);
        assertEquals(IndexTestRecords.expectedWorks(AccessScenario.SUPERUSER).size(), countOfCollection(service));
        AccessScenarios.reset();

        use(AccessScenario.ANONYMOUS_EXTERNAL);

        assertEquals(IndexTestRecords.expectedWorks(AccessScenario.ANONYMOUS_EXTERNAL).size(), countOfCollection(service));
    }
}
