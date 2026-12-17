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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.goobi.viewer.api.rest.v2.Application;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenarioFilter;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the IIIF Presentation 3 collection lists only works the request may list as items.
 */
class CollectionsResourceAccessIT extends AbstractCharacterizationRestTest {

    private static final Pattern MANIFEST_ID = Pattern.compile("/records/([^/]+)/manifest");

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

    private static Set<String> manifestPis(JSONObject collection) {
        JSONArray items = collection.getJSONArray("items");
        Set<String> pis = new HashSet<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if ("Manifest".equals(item.getString("type"))) {
                Matcher matcher = MANIFEST_ID.matcher(item.getString("id"));
                assertTrue(matcher.find(), item.getString("id"));
                pis.add(matcher.group(1));
            }
        }
        return pis;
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
     * @verifies list only accessible works as items
     */
    @Test
    void getCollection_shouldListOnlyAccessibleWorksAsItems() {
        JSONObject collection = getCollection();
        // IIIF Presentation 3 gives only child collections an access-filtered counter, so they serve as the scenario control
        assertEquals(1, containedWorksOfChild(collection, "idxtest.alpha"));
        assertEquals(3, containedWorksOfChild(collection, "idxtest.zeitung"));
        Set<String> pis = manifestPis(collection);
        assertTrue(pis.contains(OPEN), pis.toString());

        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, pis);
    }
}
