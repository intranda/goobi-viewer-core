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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CHANGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CHANGES_PAGE;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the IIIF change discovery endpoints, using the synthetic index test records.
 */
@Tag("characterization")
class ChangeDiscoveryResourceCharacterizationIT extends AbstractCharacterizationRestTest {

    private static final String FILTER = "DC:" + IndexTestRecords.COLLECTION;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    private JSONObject getJson(String url) {
        try (Response response = target(url).request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            return new JSONObject(entity);
        }
    }

    /**
     * Returns the number of the page the given collection names as its last one.
     */
    private static int lastPageNo(JSONObject collection) {
        String lastId = collection.getJSONObject("last").getString("id");
        String path = lastId.substring(0, lastId.indexOf('?') < 0 ? lastId.length() : lastId.indexOf('?'));
        String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return Integer.parseInt(trimmed.substring(trimmed.lastIndexOf('/') + 1));
    }

    /**
     * @see ChangeDiscoveryResource#getAllChanges(String, String)
     * @see ChangeDiscoveryResource#getPage(int, String, String)
     * @verifies list open record
     */
    @Test
    void getAllChanges_shouldListOpenRecord() {
        JSONObject collection = getJson(urls.path(RECORDS_CHANGES).build());
        assertTrue(collection.getInt("totalItems") > 0);
        String openManifest = "/records/" + OPEN + "/manifest/";
        boolean found = false;
        for (int page = 0; page <= lastPageNo(collection) && !found; page++) {
            JSONArray items = getJson(urls.path(RECORDS_CHANGES, RECORDS_CHANGES_PAGE).params(page).build()).getJSONArray("orderedItems");
            for (int i = 0; i < items.length(); i++) {
                if (items.getJSONObject(i).getJSONObject("object").getString("id").endsWith(openManifest)) {
                    found = true;
                    break;
                }
            }
        }
        assertTrue(found, "No activity for " + OPEN);
    }

    /**
     * @see ChangeDiscoveryResource#getAllChanges(String, String)
     * @see ChangeDiscoveryResource#getPage(int, String, String)
     * @verifies accept configured filter value
     */
    @Test
    void getAllChanges_shouldAcceptConfiguredFilterValue() {
        try (Response response = target(urls.path(RECORDS_CHANGES).build()).queryParam("filter", FILTER).request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            assertTrue(new JSONObject(entity).getInt("totalItems") > 0);
        }
    }
}
