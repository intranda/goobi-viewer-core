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
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.solr.client.solrj.response.FacetField.Count;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.model.calendar.CalendarItemDay;
import io.goobi.viewer.model.calendar.CalendarItemMonth;
import io.goobi.viewer.model.calendar.CalendarItemWeek;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes which issues the newspaper calendar counts and marks per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class CalendarBeanCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String YEAR = "1901";
    private static final String MARCH = "190103";
    private static final String APRIL = "190104";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(ISSUE_1901_03_01, ISSUE_1901_03_02, ISSUE_1901_03_04,
                ISSUE_1901_04_01, ISSUE_1902_01_02, NEWSPAPER_GROUP));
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

    private static boolean mayListRestrictedIssue(AccessScenario scenario) {
        return IndexTestRecords.expectedWorks(scenario).contains(ISSUE_1901_03_02);
    }

    private static Map<String, Long> counts(QueryResponse response, String field) {
        Map<String, Long> counts = new HashMap<>();
        for (Count count : response.getFacetField(field).getValues()) {
            counts.put(count.getName(), count.getCount());
        }
        return counts;
    }

    private static Map<Integer, Integer> dayHits(CalendarItemMonth month) {
        Map<Integer, Integer> hits = new HashMap<>();
        for (CalendarItemWeek week : month.getWeeksOfMonth()) {
            for (CalendarItemDay day : week.getDaysOfWeek()) {
                hits.put(day.getValue(), day.getHits());
            }
        }
        return hits;
    }

    /**
     * @see CalendarBean#populateMonthsWithDays(String, String, String)
     * @verifies mark days with issues accessible to the request
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void populateMonthsWithDays_shouldMarkDaysWithAccessibleIssues(AccessScenario scenario) throws Exception {
        use(scenario);

        List<CalendarItemMonth> months = CalendarBean.populateMonthsWithDays(YEAR, null, "");

        Map<Integer, Integer> march = dayHits(months.get(2));
        Map<Integer, Integer> april = dayHits(months.get(3));
        assertEquals(1, march.get(1), "1 March: positive control");
        assertEquals(1, march.get(4), "4 March: positive control");
        assertEquals(1, april.get(1), "1 April: positive control");
        assertEquals(mayListRestrictedIssue(scenario) ? 1 : 0, march.get(2), "2 March for " + scenario);
    }

    /**
     * @see CalendarBean#getFacetCounts(String...)
     * @verifies count accessible issues per month
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getFacetCounts_shouldCountAccessibleIssuesPerMonth(AccessScenario scenario) throws Exception {
        use(scenario);

        Map<String, Long> months = counts(new CalendarBean().getFacetCounts(SolrConstants.CALENDAR_MONTH), SolrConstants.CALENDAR_MONTH);

        assertEquals(1L, months.get(APRIL), "April: positive control");
        assertEquals(mayListRestrictedIssue(scenario) ? 3L : 2L, months.get(MARCH), "March for " + scenario);
    }

    /**
     * @see CalendarBean#getCountOfIncompleteData()
     * @verifies count accessible records without day
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getCountOfIncompleteData_shouldCountAccessibleRecordsWithoutDay(AccessScenario scenario) throws Exception {
        use(scenario);
        CalendarBean bean = new CalendarBean();
        bean.setSelectYear(YEAR);

        int visibleIssues = mayListRestrictedIssue(scenario) ? 4 : 3;
        int yearHits = bean.getAllActiveCenturies()
                .stream()
                .map(century -> century.getYear(1901))
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow()
                .getHits();
        assertEquals(visibleIssues, yearHits, "positive control: issues of 1901 for " + scenario);
        assertEquals(0, bean.getCountOfIncompleteData(), "incomplete data for " + scenario);
    }
}
