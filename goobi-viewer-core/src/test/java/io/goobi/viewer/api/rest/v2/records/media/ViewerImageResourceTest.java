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
package io.goobi.viewer.api.rest.v2.records.media;

import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_IMAGE;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_IMAGE_IIIF;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_IMAGE_INFO;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_IMAGE_PDF;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.client.ClientProperties;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;

/**
 * @author florian
 *
 */
class ViewerImageResourceTest extends AbstractRestApiTest {

    private static final String PI = "PPN743674162";
    private static final String FILENAME = "00000010";
    private static final String PI_SPECIAL_CHARACTERS = "4fda256e-70b3-11ea-b891-08606e6a464a";
    private static final String FILENAME_SPECIAL_CHARACTERS = "IMG 20200322 144253.jpg";
    private static final String REGION = "full";
    private static final String SIZE = "5,5";
    private static final String ROTATION = "0";
    private static final String QUALITY = "default";
    private static final String FORMAT = "jpg";

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @throws java.lang.Exception
     */
    @Override
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * @verifies return info json with id ending in image base url
     */
    @Test
    void getInfoAsJson_shouldReturnInfoJsonWithCorrectId() {
        String url = urls.path(RECORDS_FILES_IMAGE, RECORDS_FILES_IMAGE_INFO).params(PI, FILENAME + ".tif").build();
        String id = urls.path(RECORDS_FILES_IMAGE).params(PI, FILENAME + ".tif").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String responseString = response.readEntity(String.class);
            JSONObject info = new JSONObject(responseString);
            assertTrue(info.getString("id").endsWith(id));
        }
    }

    /**
     * @verifies redirect from base url to info json
     */
    @Test
    void redirectToCanonicalImageInfo_shouldRedirectFromBaseUrlToInfoJson() {
        String url = urls.path(RECORDS_FILES_IMAGE).params(PI, FILENAME).build();
        // The page order is redirected to the image base url of the indexed name, which redirects to its info.json
        String indexedUrl = "/records/" + PI + "/files/images/" + FILENAME + ".tif";
        try (Response response = target(url)
                .property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(302, response.getStatus(), "Should return status 302");
            assertTrue(response.getHeaderString("Location").endsWith(indexedUrl),
                    "Expected \"" + indexedUrl + "\". But was \"" + response.getHeaderString("Location") + "\"");
        }
        String id = urls.path(RECORDS_FILES_IMAGE_INFO).params(PI, FILENAME + ".tif").build();
        try (Response response = target(indexedUrl)
                .property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(303, response.getStatus(), "Should return status 303");
            assertTrue(response.getHeaderString("Location").endsWith(id),
                    "Expected \"" + id + "\". But was \"" + response.getHeaderString("Location") + "\"");
        }
    }

    /**
     * @verifies handle special characters in filename
     */
    @Test
    void getInfoAsJson_shouldHandleSpecialCharactersInFilename() {
        String url = urls.path(RECORDS_FILES_IMAGE, RECORDS_FILES_IMAGE_INFO).params(PI_SPECIAL_CHARACTERS, FILENAME_SPECIAL_CHARACTERS).build();
        String id = urls.path(RECORDS_FILES_IMAGE).params(PI_SPECIAL_CHARACTERS, FILENAME_SPECIAL_CHARACTERS).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String responseString = response.readEntity(String.class);
            JSONObject info = new JSONObject(responseString);
            assertTrue(info.getString("id").endsWith(id.replace("%20", "+")), info.getString("id") + " should end with " + id.replace("%20", "+"));
        }
    }

    /**
     * @verifies return image data for filename with special characters
     */
    @Test
    void getImage_shouldReturnImageDataForFilenameWithSpecialCharacters() {
        String url = urls.path(RECORDS_FILES_IMAGE, RECORDS_FILES_IMAGE_IIIF)
                .params(PI_SPECIAL_CHARACTERS, FILENAME_SPECIAL_CHARACTERS, REGION, SIZE, ROTATION, QUALITY, FORMAT)
                .build();
        try (Response response = target(url)
                .request()
                .accept("image")
                .get()) {
            int status = response.getStatus();
            String contentLocation = response.getHeaderString("Content-Location");
            byte[] entity = response.readEntity(byte[].class);
            assertEquals(200, status, "Should return status 200. Error message: " + new String(entity));
            assertNull(contentLocation);
            assertTrue(entity.length >= 5 * 5 * 8 * 3); //entity is at least as long as the image data
        }
    }

    /**
     * @verifies return image data without content location
     */
    @Test
    void getImage_shouldReturnImageDataWithoutContentLocation() {
        String url = urls.path(RECORDS_FILES_IMAGE, RECORDS_FILES_IMAGE_IIIF)
                .params(PI, FILENAME + ".tif", REGION, SIZE, ROTATION, QUALITY, FORMAT)
                .build();
        try (Response response = target(url)
                .request()
                .accept("image")
                .get()) {
            int status = response.getStatus();
            String contentLocation = response.getHeaderString("Content-Location");
            byte[] entity = response.readEntity(byte[].class);
            assertEquals(200, status, "Should return status 200. Error message: " + new String(entity));
            assertNull(contentLocation);
            assertTrue(entity.length >= 5 * 5 * 8 * 3); //entity is at least as long as the image data
        }
    }

    /**
     * @verifies return pdf with content disposition header
     */
    @Test
    void getPdf_shouldReturnPdfWithContentDispositionHeader() {
        String url = urls.path(RECORDS_FILES_IMAGE, RECORDS_FILES_IMAGE_PDF).params(PI, FILENAME).build();
        try (Response response = target(url)
                .request()
                .accept("application/pdf")
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            byte[] entity = response.readEntity(byte[].class);
            String contentDisposition = response.getHeaderString("Content-Disposition");
            String name = PI + "_" + FILENAME + ".pdf";
            assertEquals("attachment; filename=\"" + name + "\"; filename*=UTF-8''" + name, contentDisposition);
            assertTrue(entity.length >= 5 * 5 * 8 * 3); //entity is at least as long as the image data
        }
    }
}
