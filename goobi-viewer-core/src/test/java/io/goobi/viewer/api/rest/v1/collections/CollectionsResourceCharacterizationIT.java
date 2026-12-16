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

import java.util.List;

import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the IIIF Presentation 2 collection endpoint, using the synthetic index test records.
 */
@Tag("characterization")
class CollectionsResourceCharacterizationIT extends AbstractCharacterizationRestTest {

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

    private static int containedWorks(JSONObject collection) {
        return collection.getJSONObject("service").getInt("containedWorks");
    }

    private static int containedWorksOfChild(JSONObject collection, String childLabel) {
        JSONArray members = collection.getJSONArray("members");
        for (int i = 0; i < members.length(); i++) {
            JSONObject member = members.getJSONObject(i);
            if ("sc:Collection".equals(member.getString("@type")) && childLabel.equals(member.getString("label"))) {
                return containedWorks(member);
            }
        }
        throw new AssertionError("Child collection missing: " + childLabel);
    }

    /**
     * @see CollectionsResource#getCollection(String, String, String)
     * @verifies count accessible members
     */
    @Test
    void getCollection_shouldCountAccessibleMembers() {
        JSONObject anonymous = getCollection();
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS.size(), containedWorks(anonymous));
        assertEquals(1, containedWorksOfChild(anonymous, "idxtest.alpha"));
        assertEquals(3, containedWorksOfChild(anonymous, "idxtest.zeitung"));

        as(AccessScenario.SUPERUSER);
        JSONObject superuser = getCollection();
        assertEquals(IndexTestRecords.expectedWorks(AccessScenario.SUPERUSER).size(), containedWorks(superuser));
        assertEquals(1, containedWorksOfChild(superuser, "idxtest.alpha"));
        assertEquals(5, containedWorksOfChild(superuser, "idxtest.zeitung"));
    }
}
