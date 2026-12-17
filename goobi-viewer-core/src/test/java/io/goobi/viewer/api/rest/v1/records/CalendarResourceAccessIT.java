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
package io.goobi.viewer.api.rest.v1.records;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CALENDAR;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CALENDAR_MONTHS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CALENDAR_YEAR;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the calendar endpoint lists only the issues the request may list.
 */
class CalendarResourceAccessIT extends AbstractCharacterizationRestTest {

    private static final int YEAR = 1901;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(ISSUE_1901_03_01, ISSUE_1901_03_02, ISSUE_1901_03_04, ISSUE_1901_04_01, NEWSPAPER_GROUP));
    }

    private Set<String> dates() {
        String url = urls.path(RECORDS_CALENDAR, RECORDS_CALENDAR_YEAR).params(NEWSPAPER_GROUP, YEAR).build();
        try (Response response = target(url).request().accept(MediaType.APPLICATION_JSON).get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            JSONArray entries = new JSONArray(entity);
            Set<String> dates = new HashSet<>();
            for (int i = 0; i < entries.length(); i++) {
                dates.add(entries.getJSONObject(i).getString("date"));
            }
            return dates;
        }
    }

    /**
     * @see CalendarResource#getCalendarEntries(int)
     * @verifies omit inaccessible issues anonymously
     */
    @Test
    void getCalendarEntries_shouldOmitInaccessibleIssuesAnonymously() {
        as(AccessScenario.SUPERUSER);
        assertEquals(Set.of("1901-03-01", "1901-03-02", "1901-03-04", "1901-04-01"), dates());

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        assertEquals(Set.of("1901-03-01", "1901-03-04", "1901-04-01"), dates());
    }

    private int status(String url) {
        try (Response response = target(url).request().accept(MediaType.APPLICATION_JSON).get()) {
            return response.getStatus();
        }
    }

    /**
     * @see CalendarResource#getCalendarEntries(int)
     * @verifies return 404 if record may not be listed
     */
    @Test
    void getCalendarEntries_shouldReturn404IfRecordMayNotBeListed() {
        String url = urls.path(RECORDS_CALENDAR, RECORDS_CALENDAR_YEAR).params(ISSUE_1901_03_02, YEAR).build();
        as(AccessScenario.SUPERUSER);
        assertEquals(200, status(url));

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        assertEquals(404, status(url));
    }

    /**
     * @see CalendarResource#getAvailableMonths()
     * @verifies return 404 if record may not be listed
     */
    @Test
    void getAvailableMonths_shouldReturn404IfRecordMayNotBeListed() {
        String url = urls.path(RECORDS_CALENDAR, RECORDS_CALENDAR_MONTHS).params(ISSUE_1901_03_02).build();
        as(AccessScenario.SUPERUSER);
        assertEquals(200, status(url));

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        assertEquals(404, status(url));
    }
}
