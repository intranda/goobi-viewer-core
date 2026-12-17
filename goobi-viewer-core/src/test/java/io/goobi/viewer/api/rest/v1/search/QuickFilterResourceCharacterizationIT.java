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
package io.goobi.viewer.api.rest.v1.search;

import static io.goobi.viewer.api.rest.v1.ApiUrls.QUICKFILTERS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.QUICKFILTERS_FACETS;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the facet counts of the quick filter endpoint per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
class QuickFilterResourceCharacterizationIT extends AbstractCharacterizationRestTest {

    private static final String NEWSPAPER_PREFIX = "idxtest_zeitung_";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, ISSUE_1901_03_01, ISSUE_1901_03_02, ISSUE_1902_01_02));
    }

    private Map<String, Long> facetCounts(String field) {
        try (Response response = target(urls.path(QUICKFILTERS, QUICKFILTERS_FACETS).build())
                .queryParam("field", field)
                .queryParam("lang", "en")
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus());
            JSONObject groups = new JSONObject(response.readEntity(String.class));
            Map<String, Long> counts = new HashMap<>();
            for (String group : groups.keySet()) {
                JSONArray entries = groups.getJSONArray(group);
                for (int i = 0; i < entries.length(); i++) {
                    counts.put(entries.getJSONObject(i).getString("value"), entries.getJSONObject(i).getLong("count"));
                }
            }
            return counts;
        }
    }

    /**
     * @see QuickFilterResource#getFacetValues(String, String, String)
     * @verifies count accessible works
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getFacetValues_shouldCountAccessibleWorks(AccessScenario scenario) {
        as(scenario);
        Map<String, Long> counts = facetCounts(SolrConstants.DC);
        long issues = IndexTestRecords.expectedWorks(scenario).stream().filter(pi -> pi.startsWith(NEWSPAPER_PREFIX)).count();
        assertEquals(issues, counts.get(IndexTestRecords.COLLECTION + ".zeitung"), scenario.name());
        assertEquals(1L, counts.get(IndexTestRecords.COLLECTION + ".alpha"), scenario.name());
    }
}
