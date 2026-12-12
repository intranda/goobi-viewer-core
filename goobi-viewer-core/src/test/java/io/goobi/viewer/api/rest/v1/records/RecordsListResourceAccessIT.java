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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LIST;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.HIDDEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the record list lists only works the request may list, also when the query matches other documents of a work.
 */
class RecordsListResourceAccessIT extends AbstractCharacterizationRestTest {

    private static final String COLLECTION_QUERY = "DC:" + IndexTestRecords.COLLECTION;
    private static final int MAX_COUNT = 100;
    private static final Pattern MANIFEST_ID = Pattern.compile("/records/([^/]+)/manifest/");

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, HIDDEN));
    }

    private Set<String> manifestPis(String query) {
        WebTarget target = target(urls.path(RECORDS_LIST).build()).queryParam("rows", MAX_COUNT);
        if (query != null) {
            target = target.queryParam("query", query);
        }
        try (Response response = target.request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            JSONArray items = new JSONObject(entity).getJSONArray("orderedItems");
            Set<String> pis = new HashSet<>();
            for (int i = 0; i < items.length(); i++) {
                Matcher matcher = MANIFEST_ID.matcher(items.getJSONObject(i).getString("@id"));
                assertTrue(matcher.find(), items.getJSONObject(i).getString("@id"));
                pis.add(matcher.group(1));
            }
            return pis;
        }
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies not list hidden work for query without work filter
     */
    @Test
    void listManifests_shouldNotListHiddenWorkForQueryWithoutWorkFilter() {
        Set<String> pis = manifestPis(COLLECTION_QUERY);
        assertTrue(pis.contains(OPEN), pis.toString());

        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, pis);
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies list open works for request without criteria
     */
    @Test
    void listManifests_shouldListOpenWorksForRequestWithoutCriteria() {
        Set<String> pis = manifestPis(null);
        assertTrue(pis.contains(OPEN), pis.toString());
        assertFalse(pis.contains(HIDDEN), pis.toString());
    }
}
