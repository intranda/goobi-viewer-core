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
package io.goobi.viewer.api.rest.v2.collections;

import static io.goobi.viewer.api.rest.v2.ApiUrls.COLLECTIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.COLLECTIONS_COLLECTION;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.goobi.viewer.api.rest.v2.Application;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarioFilter;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the IIIF Presentation 3 collection endpoint, using the synthetic index test records.
 */
@Tag("characterization")
class CollectionsResourceCharacterizationIT extends AbstractCharacterizationRestTest {

    private final ApiUrls urlsV2 = new ApiUrls("");

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    @Override
    protected DeploymentContext configureDeployment() {
        AbstractBinder binder = new AbstractBinder() {

            @Override
            protected void configure() {
                bind(urlsV2).to(AbstractApiUrlManager.class);
                bind(DataManager.getInstance().getConfiguration()).to(Configuration.class);
            }
        };
        return ServletDeploymentContext.forServlet(new ServletContainer(new Application(binder)))
                .addFilter(AccessScenarioFilter.class, "accessScenario")
                .build();
    }

    private JSONObject getCollection() {
        try (Response response =
                target(urlsV2.path(COLLECTIONS, COLLECTIONS_COLLECTION).params("DC", IndexTestRecords.COLLECTION).build()).request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            return new JSONObject(entity);
        }
    }

    private static int containedWorksOfChild(JSONObject collection, String childId) {
        JSONArray items = collection.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (item.getString("id").endsWith(childId)) {
                return item.getJSONArray("service").getJSONObject(0).getInt("containedWorks");
            }
        }
        throw new AssertionError("Child collection missing: " + childId);
    }

    /**
     * @see CollectionsResource#getCollection(String)
     * @verifies count accessible members v3
     */
    @Test
    void getCollection_shouldCountAccessibleMembersV3() {
        JSONObject anonymous = getCollection();
        assertEquals(1, containedWorksOfChild(anonymous, "idxtest.alpha"));
        assertEquals(3, containedWorksOfChild(anonymous, "idxtest.zeitung"));

        as(AccessScenario.SUPERUSER);
        JSONObject superuser = getCollection();
        assertEquals(1, containedWorksOfChild(superuser, "idxtest.alpha"));
        assertEquals(5, containedWorksOfChild(superuser, "idxtest.zeitung"));
    }
}
