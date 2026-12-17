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
package io.goobi.viewer.api.rest.v1.collections;

import static io.goobi.viewer.api.rest.v1.ApiUrls.COLLECTIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.COLLECTIONS_COLLECTION;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the IIIF Presentation 2 collection lists only works the request may list as members.
 */
class CollectionsResourceAccessIT extends AbstractCharacterizationRestTest {

    private static final Pattern MANIFEST_ID = Pattern.compile("/records/([^/]+)/manifest");

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    private JSONObject getCollection() {
        try (Response response = target(urls.path(COLLECTIONS, COLLECTIONS_COLLECTION).params("DC", IndexTestRecords.COLLECTION).build()).request()
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            return new JSONObject(entity);
        }
    }

    private static Set<String> manifestPis(JSONObject collection) {
        JSONArray members = collection.getJSONArray("members");
        Set<String> pis = new HashSet<>();
        for (int i = 0; i < members.length(); i++) {
            JSONObject member = members.getJSONObject(i);
            if ("sc:Manifest".equals(member.getString("@type"))) {
                Matcher matcher = MANIFEST_ID.matcher(member.getString("@id"));
                assertTrue(matcher.find(), member.getString("@id"));
                pis.add(matcher.group(1));
            }
        }
        return pis;
    }

    /**
     * @see CollectionsResource#getCollection(String, String, String)
     * @verifies list only accessible works as members
     */
    @Test
    void getCollection_shouldListOnlyAccessibleWorksAsMembers() {
        JSONObject collection = getCollection();
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS.size(), collection.getJSONObject("service").getInt("containedWorks"));
        Set<String> pis = manifestPis(collection);
        assertTrue(pis.contains(OPEN), pis.toString());

        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, pis);
    }
}
