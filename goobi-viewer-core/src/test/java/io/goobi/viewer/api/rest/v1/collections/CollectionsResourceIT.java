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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;

/**
 * @author florian
 *
 */
class CollectionsResourceIT extends AbstractRestApiTest {

    private static final String SOLR_FIELD = "DC";
    private static final String COLLECTION = "dctei";
    private static final String GROUP = "MD2_VIEWERSUBTHEME";

    /**
     * @throws java.lang.Exception
     */
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @throws java.lang.Exception
     */
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.collections.CollectionsResource#getAllCollections(java.lang.String)}.
     * 
     * @throws JsonProcessingException
     * @throws JsonMappingException
     * @verifies return non null result
     * @see CollectionsResource#getAllCollections
     */
    @Test
    void getAllCollections_shouldReturnNonNullResult() throws JsonMappingException, JsonProcessingException {
        String url = urls.path(COLLECTIONS).params(SOLR_FIELD).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
            assertNotNull(entity);
            JSONObject collection = new JSONObject(entity);
            assertEquals(url, collection.getString("@id"));
            assertTrue(collection.getJSONArray("members").length() > 0);
        }
    }

    /**
     * The IIIF collection endpoint (which backs the client-side accordion collection widget) must return the database-defined dynamic collections as
     * members for the DC_DYNAMIC pseudo field. Runs through the Grizzly container, i.e. without a FacesContext, so it also guards against the
     * regression where building the entry link via PrettyContext threw "FacesContext argument was null".
     *
     * @see CollectionsResource#getAllCollections
     * @verifies return dynamic collections for dc dynamic field
     */
    @Test
    void getAllCollections_shouldReturnDynamicCollections() throws Exception {
        io.goobi.viewer.model.cms.collections.DynamicCollection dc1 =
                new io.goobi.viewer.model.cms.collections.DynamicCollection("crt_dyncol_1");
        dc1.setSolrQuery("ISWORK:true");
        dc1.addLabel(new io.goobi.viewer.model.cms.collections.DynamicCollectionTranslation("en", "Dynamic REST one"));
        io.goobi.viewer.model.cms.collections.DynamicCollection dc2 =
                new io.goobi.viewer.model.cms.collections.DynamicCollection("crt_dyncol_2");
        dc2.setSolrQuery("DOCSTRCT:monograph");
        dc2.addLabel(new io.goobi.viewer.model.cms.collections.DynamicCollectionTranslation("en", "Dynamic REST two"));

        io.goobi.viewer.controller.DataManager.getInstance().getDao().addDynamicCollection(dc1);
        io.goobi.viewer.controller.DataManager.getInstance().getDao().addDynamicCollection(dc2);
        try {
            long expectedCollectionCount = io.goobi.viewer.controller.DataManager.getInstance()
                    .getDao()
                    .getAllDynamicCollections()
                    .stream()
                    .filter(dc -> dc.getSolrQuery() != null && !dc.getSolrQuery().isBlank())
                    .count();

            String url = urls.path(COLLECTIONS).params("DC_DYNAMIC").build();
            try (Response response = target(url)
                    .request()
                    .accept(MediaType.APPLICATION_JSON)
                    .get()) {
                String entity = response.readEntity(String.class);
                assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
                JSONObject collection = new JSONObject(entity);
                assertEquals(expectedCollectionCount, collection.getJSONArray("members").length(),
                        "Each dynamic collection should be one member");
            }
        } finally {
            io.goobi.viewer.controller.DataManager.getInstance().getDao().deleteDynamicCollection(dc1);
            io.goobi.viewer.controller.DataManager.getInstance().getDao().deleteDynamicCollection(dc2);
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.collections.CollectionsResource#getCollection(java.lang.String, java.lang.String)}.
     * @verifies return non null result
     * @see CollectionsResource#getCollection
     */
    @Test
    void getCollection_shouldReturnNonNullResult() {
        String url = urls.path(COLLECTIONS, COLLECTIONS_COLLECTION).params(SOLR_FIELD, COLLECTION).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
            assertNotNull(entity);
            JSONObject collection = new JSONObject(entity);
            assertEquals(url, collection.getString("@id"));
            assertEquals(4, collection.getJSONArray("members").length());
        }
    }

    /**
     * @see CollectionsResource#getAllCollections(String, String)
     * @verifies reject grouping fields that are not index fields
     */
    @Test
    void getAllCollections_shouldRejectGroupingFieldsThatAreNotIndexFields() {
        assertGroupingStatus(urls.path(COLLECTIONS).params(SOLR_FIELD).build(), "MD_NOSUCHFIELD", 400);
        assertGroupingStatus(urls.path(COLLECTIONS).params(SOLR_FIELD).build(), "DOCSTRCT", 200);
    }

    /**
     * @see CollectionsResource#getCollection(String, String, String)
     * @verifies reject grouping fields that are not index fields
     */
    @Test
    void getCollection_shouldRejectGroupingFieldsThatAreNotIndexFields() {
        assertGroupingStatus(urls.path(COLLECTIONS, COLLECTIONS_COLLECTION).params(SOLR_FIELD, COLLECTION).build(), "MD_NOSUCHFIELD", 400);
        assertGroupingStatus(urls.path(COLLECTIONS, COLLECTIONS_COLLECTION).params(SOLR_FIELD, COLLECTION).build(), "DOCSTRCT", 200);
    }

    private void assertGroupingStatus(String url, String grouping, int expectedStatus) {
        try (Response response = target(url).queryParam("grouping", grouping).request().accept(MediaType.APPLICATION_JSON).get()) {
            assertEquals(expectedStatus, response.getStatus(), grouping + ": " + response.readEntity(String.class));
        }
    }
}
