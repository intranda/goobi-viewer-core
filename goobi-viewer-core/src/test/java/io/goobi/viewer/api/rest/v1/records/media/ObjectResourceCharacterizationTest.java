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
package io.goobi.viewer.api.rest.v1.records.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.fasterxml.jackson.databind.JsonNode;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v1 3D object routes for the synthetic media test records.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index and their files in the data repository
 * named by the index. Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change.
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off; otherwise every access condition would be granted. The
 * delivery of the model file requires the file to lie within the viewer home; the test viewer home is a relative folder of the source tree while
 * the index names an absolute data repository, so the viewer home is widened to the root of the data repository's file system, as in an
 * installation where the data repositories lie below the viewer home.
 */
class ObjectResourceCharacterizationTest extends AbstractRestApiTest {

    private static final String CACHE_MEDIA = "private, no-cache";
    private static final String CACHE_NO_STORE = "no-store";
    private static final String OBJECT_URL = "/records/" + MediaTestRecords.OBJECT_PI + "/files/3d/" + MediaTestRecords.NAME_OBJECT;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Path dataRepository = Path.of(DataFileTools.getDataRepositoryPathForRecord(MediaTestRecords.OBJECT_PI));
        Mockito.doReturn(dataRepository.getRoot().toString()).when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see ObjectResource#getObject(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse)
     * @verifies return model file as attachment
     */
    @Test
    void getObject_shouldReturnModelFileAsAttachment() {
        try (Response response = get(OBJECT_URL)) {
            assertEquals(200, response.getStatus());
            assertEquals("text/plain", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_MEDIA, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"modell.obj\"; filename*=UTF-8''modell.obj", response.getHeaderString("Content-Disposition"));
            assertTrue(response.readEntity(String.class).contains("mtllib modell/modell.mtl"));
        }
    }

    /**
     * Lists the files of the companion folder below the model url, where the companion route serves them; the flat material file is only
     * listed if the companion folder has none, the flat texture is not listed.
     *
     * @see ObjectResource#getInfo(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse)
     * @verifies list model and companion files
     */
    @Test
    void getInfo_shouldListModelAndCompanionFiles() throws IOException {
        try (Response response = get(OBJECT_URL + "/info.json")) {
            assertEquals(200, response.getStatus());
            assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            JsonNode info = mapper.readTree(response.readEntity(String.class));
            assertEquals("OBJ", info.get("format").asText());
            assertEquals(OBJECT_URL, info.get("uri").asText());
            List<String> resources = new ArrayList<>();
            info.get("resources").forEach(resource -> resources.add(resource.asText()));
            assertEquals(List.of(OBJECT_URL + "/modell/modell.mtl", OBJECT_URL + "/modell/textur.jpg"), resources);
        }
        try (Response response = get(OBJECT_URL + "/" + MediaTestRecords.NAME_OBJECT_MATERIAL)) {
            assertEquals(404, response.getStatus());
        }
    }

    /**
     * @see ObjectResource#getObjectResource(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse, String, String,
     *      String)
     * @verifies return material and texture from companion folder
     */
    @Test
    void getObjectResource_shouldReturnMaterialAndTextureFromCompanionFolder() {
        for (String name : List.of(MediaTestRecords.NAME_OBJECT_MATERIAL, MediaTestRecords.NAME_OBJECT_TEXTURE)) {
            try (Response response = get(OBJECT_URL + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/" + name)) {
                assertEquals(200, response.getStatus(), name);
                assertEquals("application/octet-stream", response.getHeaderString(HttpHeaders.CONTENT_TYPE), name);
                assertEquals(CACHE_MEDIA, response.getHeaderString(HttpHeaders.CACHE_CONTROL), name);
                assertTrue(response.readEntity(byte[].class).length > 0, name);
            }
        }
    }

    /**
     * A companion file requested in place of the model is not listed as model of the record and is not found.
     *
     * @see ObjectResource#getObject(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse)
     * @verifies return 404 for companion file requested as object
     */
    @Test
    void getObject_shouldReturn404ForCompanionFileRequestedAsObject() {
        try (Response response = get("/records/" + MediaTestRecords.OBJECT_PI + "/files/3d/" + MediaTestRecords.NAME_OBJECT_MATERIAL)) {
            assertEquals(404, response.getStatus());
        }
    }

    /**
     * @see ObjectResource#getObject(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse)
     * @verifies return 403 for restricted record
     */
    @Test
    void getObject_shouldReturn403ForRestrictedRecord() throws DAOException {
        // A licence type for the open access condition restricts the open access 3D record to its privileges
        LicenseType openAccess = new LicenseType(SolrConstants.OPEN_ACCESS_VALUE);
        openAccess.getPrivileges().add(IPrivilegeHolder.PRIV_LIST);
        DataManager.getInstance().getDao().addLicenseType(openAccess);
        try {
            for (String url : List.of(OBJECT_URL, OBJECT_URL + "/info.json",
                    OBJECT_URL + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/" + MediaTestRecords.NAME_OBJECT_MATERIAL)) {
                assertDenied(url);
            }
        } finally {
            DataManager.getInstance().getDao().deleteLicenseType(DataManager.getInstance().getDao().getLicenseType(SolrConstants.OPEN_ACCESS_VALUE));
        }
    }

    private void assertDenied(String url) {
        try (Response response = get(url)) {
            assertEquals(403, response.getStatus(), url);
            assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE), url);
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), url);
        }
    }

    private Response get(String path) {
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }
}
