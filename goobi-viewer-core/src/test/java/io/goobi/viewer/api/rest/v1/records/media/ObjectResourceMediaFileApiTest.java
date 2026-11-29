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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

/**
 * Checks the v1 3D object routes of {@link ObjectResource} against the media file resolution, for the synthetic 3D media test record (see
 * {@link MediaTestRecords}).
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off. The viewer home is widened to the root of the file system,
 * since the delivery of the model file requires the file to lie within the viewer home.
 */
class ObjectResourceMediaFileApiTest extends AbstractRestApiTest {

    private static final String OBJECT_URL = "/records/" + MediaTestRecords.OBJECT_PI + "/files/3d/" + MediaTestRecords.NAME_OBJECT;
    private static final String FOLDER = MediaTestRecords.NAME_OBJECT_FOLDER;
    private static final String FLAT_TEXTURE = "flach.jpg";
    private static final Set<Integer> REJECTED = Set.of(400, 404);

    @TempDir
    private Path mediaRoot;
    @TempDir
    private Path outsideFolder;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Mockito.doReturn(mediaRoot.getRoot().toString()).when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * Replaces the media folder by a copy of the media folder of the 3D record with a texture that lies only flat next to the model, and a
     * symbolic link in the companion folder that leads to a file outside of it.
     *
     * @return the media folder of the 3D record in the copy
     */
    private Path useMediaCopy() throws Exception {
        Path original = DataFileTools.getMediaFolder(MediaTestRecords.OBJECT_PI);
        Path record = Files.createDirectories(mediaRoot.resolve(MediaTestRecords.OBJECT_PI));
        Path companionFolder = Files.createDirectories(record.resolve(FOLDER));
        Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT), record.resolve(MediaTestRecords.NAME_OBJECT));
        for (String name : List.of(MediaTestRecords.NAME_OBJECT_MATERIAL, MediaTestRecords.NAME_OBJECT_TEXTURE)) {
            Files.copy(original.resolve(FOLDER).resolve(name), companionFolder.resolve(name));
        }
        Files.write(record.resolve(FLAT_TEXTURE), new byte[] { 1, 2, 3 });
        Path outside = Files.writeString(outsideFolder.resolve("geheim.jpg"), "secret");
        Files.createSymbolicLink(companionFolder.resolve("aussen.jpg"), outside);
        Files.createSymbolicLink(companionFolder.resolve("innen.jpg"), companionFolder.resolve(MediaTestRecords.NAME_OBJECT_TEXTURE));
        Mockito.doReturn(mediaRoot.toString()).when(DataManager.getInstance().getConfiguration()).getMediaFolder();
        return record;
    }

    /**
     * @see ObjectResource#getObject(HttpServletRequest, HttpServletResponse)
     * @verifies deliver model of open record and deny every route of restricted record
     */
    @Test
    void getObject_shouldDeliverModelOfOpenRecordAndDenyEveryRouteOfRestrictedRecord() throws Exception {
        Answer open = RecordImageApiChecks.get(getBaseUri(), OBJECT_URL);
        assertEquals(200, open.status());
        assertTrue(new String(open.body(), StandardCharsets.UTF_8).contains("mtllib"));

        // A licence type for the open access condition restricts open access records to its privileges
        LicenseType openAccess = new LicenseType(SolrConstants.OPEN_ACCESS_VALUE);
        openAccess.getPrivileges().add(IPrivilegeHolder.PRIV_LIST);
        DataManager.getInstance().getDao().addLicenseType(openAccess);
        try {
            for (String url : List.of(OBJECT_URL, OBJECT_URL + "/info.json", OBJECT_URL + "/scene.svx.json",
                    OBJECT_URL + "/" + FOLDER + "/" + MediaTestRecords.NAME_OBJECT_MATERIAL,
                    OBJECT_URL + "/" + FOLDER + "/" + MediaTestRecords.NAME_OBJECT_TEXTURE,
                    // Missing and unservable companion names are denied as well, so that they cannot be told from existing ones
                    OBJECT_URL + "/" + FOLDER + "/fehlt.jpg", OBJECT_URL + "/" + FOLDER + "/notiz.txt",
                    OBJECT_URL + "/" + FOLDER + "/sub/fehlt.jpg")) {
                Answer answer = RecordImageApiChecks.get(getBaseUri(), url);
                assertEquals(403, answer.status(), url);
                assertFalse(new String(answer.body(), StandardCharsets.UTF_8).contains(MediaTestRecords.OBJECT_PI), url);
            }
        } finally {
            DataManager.getInstance().getDao().deleteLicenseType(DataManager.getInstance().getDao().getLicenseType(SolrConstants.OPEN_ACCESS_VALUE));
        }
    }

    /**
     * @see ObjectResource#getObjectResource(HttpServletRequest, HttpServletResponse, String, String, String)
     * @verifies deliver companion files from companion folder and flat media folder
     */
    @Test
    void getObjectResource_shouldDeliverCompanionFilesFromCompanionFolderAndFlatMediaFolder() throws Exception {
        Path record = useMediaCopy();
        for (String name : List.of(MediaTestRecords.NAME_OBJECT_MATERIAL, MediaTestRecords.NAME_OBJECT_TEXTURE)) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), OBJECT_URL + "/" + FOLDER + "/" + name);
            assertEquals(200, answer.status(), name);
            assertArrayEquals(Files.readAllBytes(record.resolve(FOLDER).resolve(name)), answer.body(), name);
        }
        Answer flat = RecordImageApiChecks.get(getBaseUri(), OBJECT_URL + "/" + FOLDER + "/" + FLAT_TEXTURE);
        assertEquals(200, flat.status());
        assertArrayEquals(new byte[] { 1, 2, 3 }, flat.body());
    }

    /**
     * @see ObjectResource#getObjectResource(HttpServletRequest, HttpServletResponse, String, String, String)
     * @verifies return 404 for companion of other model or record
     */
    @Test
    void getObjectResource_shouldReturn404ForCompanionOfOtherModelOrRecord() throws Exception {
        String texture = MediaTestRecords.NAME_OBJECT_TEXTURE;
        for (String url : List.of(OBJECT_URL + "/andere/" + texture,
                "/records/" + MediaTestRecords.OBJECT_PI + "/files/3d/andere.obj/andere/" + texture,
                "/records/" + MediaTestRecords.OPEN_PI + "/files/3d/" + MediaTestRecords.NAME_OBJECT + "/" + FOLDER + "/" + texture,
                "/records/" + MediaTestRecords.OPEN_PI + "/files/3d/" + RecordImageApiChecks.encode(MediaTestRecords.NAME_SPACE) + "/seite%2001/"
                        + texture,
                // The model itself and other files of the record are no companion files
                OBJECT_URL + "/" + FOLDER + "/" + MediaTestRecords.NAME_OBJECT)) {
            assertEquals(404, RecordImageApiChecks.get(getBaseUri(), url).status(), url);
        }
    }

    /**
     * @see ObjectResource#getObjectResource(HttpServletRequest, HttpServletResponse, String, String, String)
     * @verifies reject parent directory segments with 400
     */
    @Test
    void getObjectResource_shouldRejectParentDirectorySegmentsWith400() throws Exception {
        for (String url : List.of(OBJECT_URL + "/" + FOLDER + "/..%2F" + MediaTestRecords.NAME_OBJECT,
                OBJECT_URL + "/%2E%2E/" + MediaTestRecords.NAME_OBJECT_TEXTURE,
                OBJECT_URL + "/" + FOLDER + "/%2E%2E/" + MediaTestRecords.NAME_OBJECT_TEXTURE,
                OBJECT_URL + "/" + FOLDER + "/..%2F..%2F" + MediaTestRecords.OPEN_PI + "%2Fseite%2001.jpg",
                "/records/" + MediaTestRecords.OBJECT_PI + "/files/3d/..%2F" + MediaTestRecords.OPEN_PI + "%2Fx.obj/x/"
                        + MediaTestRecords.NAME_OBJECT_TEXTURE)) {
            assertEquals(400, RecordImageApiChecks.get(getBaseUri(), url).status(), url);
        }
    }

    /**
     * @see ObjectResource#getObjectResource2(HttpServletRequest, HttpServletResponse, String, String, String)
     * @verifies never deliver files outside the companion scope for doubled slashes
     */
    @Test
    void getObjectResource2_shouldNeverDeliverFilesOutsideTheCompanionScopeForDoubledSlashes() throws Exception {
        Path record = useMediaCopy();
        byte[] texture = Files.readAllBytes(record.resolve(FOLDER).resolve(MediaTestRecords.NAME_OBJECT_TEXTURE));
        for (String url : List.of(OBJECT_URL + "//" + MediaTestRecords.NAME_OBJECT_TEXTURE,
                OBJECT_URL + "//" + FOLDER + "/" + MediaTestRecords.NAME_OBJECT_TEXTURE,
                OBJECT_URL + "/" + FOLDER + "//" + MediaTestRecords.NAME_OBJECT_TEXTURE,
                OBJECT_URL + "//" + FOLDER + "/sub/" + MediaTestRecords.NAME_OBJECT_TEXTURE)) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), url);
            if (answer.status() == 200) {
                assertArrayEquals(texture, answer.body(), url);
            } else {
                assertTrue(REJECTED.contains(answer.status()), url + ": " + answer.status());
            }
        }
        for (String url : List.of(OBJECT_URL + "//..%2F..%2F" + MediaTestRecords.OPEN_PI + "%2Fseite%2001.jpg",
                OBJECT_URL + "//" + FOLDER + "/..%2F..%2F" + MediaTestRecords.OPEN_PI + "%2Fseite%2001.jpg",
                OBJECT_URL + "/" + FOLDER + "//aussen.jpg")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), url);
            assertTrue(REJECTED.contains(answer.status()), url + ": " + answer.status());
        }
    }

    /**
     * @see ObjectResource#getObjectResource(HttpServletRequest, HttpServletResponse, String, String, String)
     * @verifies return 404 for companion files that are symbolic links
     */
    @Test
    void getObjectResource_shouldReturn404ForCompanionFilesThatAreSymbolicLinks() throws Exception {
        useMediaCopy();
        for (String name : List.of("aussen.jpg", "innen.jpg")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), OBJECT_URL + "/" + FOLDER + "/" + name);
            assertEquals(404, answer.status(), name);
            assertFalse(new String(answer.body(), StandardCharsets.UTF_8).contains("secret"), name);
        }
    }

    /**
     * @see ObjectResource#getScene()
     * @verifies fall back to built scene if stored scene is invalid
     */
    @Test
    void getScene_shouldFallBackToBuiltSceneIfStoredSceneIsInvalid() throws Exception {
        Path record = useMediaCopy();
        Files.writeString(record.resolve("modell.svx.json"), "{\"stored\": true}");
        Answer stored = RecordImageApiChecks.get(getBaseUri(), OBJECT_URL + "/scene.svx.json");
        assertEquals(200, stored.status());
        assertTrue(mapper.readTree(stored.body()).get("stored").asBoolean());

        Files.writeString(record.resolve("modell.svx.json"), "kein json");
        Answer built = RecordImageApiChecks.get(getBaseUri(), OBJECT_URL + "/scene.svx.json");
        assertEquals(200, built.status());
        assertTrue(new String(built.body(), StandardCharsets.UTF_8).contains(OBJECT_URL), new String(built.body(), StandardCharsets.UTF_8));
    }

    /**
     * @see ObjectResource#setScene(String)
     * @verifies write scene of indexed model into media folder of record
     */
    @Test
    void setScene_shouldWriteSceneOfIndexedModelIntoMediaFolderOfRecord() throws Exception {
        Path record = useMediaCopy();
        try (Response response = sceneResource(MediaTestRecords.OBJECT_PI, MediaTestRecords.NAME_OBJECT).setScene("{}")) {
            assertEquals(200, response.getStatus());
        }
        assertEquals("{}", Files.readString(record.resolve("modell.svx.json")));

        try (Response response = sceneResource(MediaTestRecords.OBJECT_PI, "..%2F" + MediaTestRecords.NAME_OBJECT).setScene("{}")) {
            assertEquals(400, response.getStatus());
        }
        for (String name : List.of("andere.obj", MediaTestRecords.NAME_OBJECT_TEXTURE)) {
            try (Response response = sceneResource(MediaTestRecords.OBJECT_PI, name).setScene("{}")) {
                assertEquals(404, response.getStatus(), name);
            }
        }
        try (Response response = sceneResource(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_OBJECT).setScene("{}")) {
            assertEquals(404, response.getStatus());
        }
    }

    /**
     * @see ObjectResource#setScene(String)
     * @verifies not write through symbolic link
     */
    @Test
    void setScene_shouldNotWriteThroughSymbolicLink() throws Exception {
        Path record = useMediaCopy();
        Path target = Files.writeString(outsideFolder.resolve("ziel.json"), "unchanged");
        Files.createSymbolicLink(record.resolve("modell.svx.json"), target);
        try (Response response = sceneResource(MediaTestRecords.OBJECT_PI, MediaTestRecords.NAME_OBJECT).setScene("{}")) {
            assertEquals(409, response.getStatus());
        }
        assertEquals("unchanged", Files.readString(target));
    }

    /**
     * @see ObjectResource#setScene(String)
     * @verifies reject request without admin login
     */
    @Test
    void setScene_shouldRejectRequestWithoutAdminLogin() throws Exception {
        Path record = useMediaCopy();
        try (Response response = target(OBJECT_URL + "/scene.svx.json").request().put(Entity.json("{}"))) {
            assertEquals(401, response.getStatus());
        }
        assertFalse(Files.exists(record.resolve("modell.svx.json")));
    }

    /**
     * @see ObjectResource#getInfo(HttpServletRequest, HttpServletResponse)
     * @verifies list only resources the companion routes deliver
     */
    @Test
    void getInfo_shouldListOnlyResourcesTheCompanionRoutesDeliver() throws Exception {
        Path record = useMediaCopy();
        Files.writeString(record.resolve(FOLDER).resolve("t.ktx2"), "x");
        Files.writeString(record.resolve(FOLDER).resolve("t.svg"), "<svg/>");
        Answer answer = RecordImageApiChecks.get(getBaseUri(), OBJECT_URL + "/info.json");
        assertEquals(200, answer.status());
        List<String> resources = new ArrayList<>();
        mapper.readTree(answer.body()).get("resources").forEach(resource -> resources.add(resource.asText()));
        assertEquals(List.of(OBJECT_URL + "/" + FOLDER + "/" + MediaTestRecords.NAME_OBJECT_MATERIAL, OBJECT_URL + "/" + FOLDER + "/t.ktx2",
                OBJECT_URL + "/" + FOLDER + "/" + MediaTestRecords.NAME_OBJECT_TEXTURE), resources);
        for (String resource : resources) {
            assertEquals(200, RecordImageApiChecks.get(getBaseUri(), resource).status(), resource);
        }
    }

    private static ObjectResource sceneResource(String pi, String rawName) {
        MultivaluedMap<String, String> rawParams = new MultivaluedHashMap<>();
        rawParams.add("pi", pi);
        rawParams.add("filename", rawName);
        UriInfo uriInfo = Mockito.mock(UriInfo.class);
        Mockito.when(uriInfo.getPathParameters(false)).thenReturn(rawParams);
        ContainerRequestContext context = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(context.getUriInfo()).thenReturn(uriInfo);
        return new ObjectResource(context, Mockito.mock(HttpServletRequest.class), Mockito.mock(HttpServletResponse.class), pi, rawName);
    }
}
