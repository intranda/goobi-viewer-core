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
package io.goobi.viewer.model.calendar;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the calendar view of a newspaper offers only years with issues the request may list.
 */
@ResourceLock("DataManager")
class CalendarViewAccessIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String GROUP_FIELD = "GROUPID_NEWSPAPER";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(ISSUE_1901_03_01, ISSUE_1902_01_02, NEWSPAPER_GROUP));
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    private static List<String> volumeYears(AccessScenario scenario) throws PresentationException, IndexUnreachableException, DAOException {
        AccessScenarios.reset();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
        return new CalendarView(NEWSPAPER_GROUP, NEWSPAPER_GROUP, GROUP_FIELD, null).getVolumeYears();
    }

    /**
     * @see CalendarView#getVolumeYears()
     * @verifies list only years of issues the request may list
     */
    @ParameterizedTest
    @EnumSource(value = AccessScenario.class, names = { "ANONYMOUS_EXTERNAL", "IP_RANGE" })
    void getVolumeYears_shouldListOnlyYearsOfIssuesTheRequestMayList(AccessScenario scenario) throws Exception {
        assertEquals(List.of("1901", "1902"), volumeYears(AccessScenario.SUPERUSER));

        assertEquals(List.of("1901"), volumeYears(scenario), "volume years for " + scenario);
    }

    /**
     * @see CalendarView#getVolumeYears()
     * @verifies list years of licensed issues for licensed user
     */
    @Test
    void getVolumeYears_shouldListYearsOfLicensedIssuesForLicensedUser() throws Exception {
        assertEquals(List.of("1901", "1902"), volumeYears(AccessScenario.USER_LICENSED));
    }
}
