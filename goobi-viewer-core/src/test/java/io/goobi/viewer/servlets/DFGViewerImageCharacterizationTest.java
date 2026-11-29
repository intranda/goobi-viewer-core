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
package io.goobi.viewer.servlets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the DFG viewer image redirect for the synthetic media test records, including the image request the redirect
 * leads to.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index and their files in the data repository
 * named by the index. Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change.
 *
 * <p>The redirect target is requested from the v1 REST API of the test container. Requests are made from localhost, so full access for localhost
 * is switched off. The test configuration limits delivered images to 6x7 pixels, so the DFG requests ask for a width of 5 pixels.
 */
class DFGViewerImageCharacterizationTest extends AbstractRestApiTest {

    private static final String WIDTH = "5";
    private static final String IMAGE_SUFFIX = "/full/" + WIDTH + ",/0/default.jpg";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * Pins current behaviour: the extension of the requested file is dropped; the base name {@code 00000015} is then read as page order 15, whose
     * file happens to be {@code 00000015.tif}, so the image is found through a second redirect.
     *
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies redirect to image url without extension
     */
    @Test
    void doGet_shouldRedirectToImageUrlWithoutExtension() throws ServletException, IOException {
        String location = redirect("/" + MediaTestRecords.OPEN_PI + "/" + WIDTH + "/0/00000015.jpg");
        assertEquals(configuredApiUrl() + "records/" + MediaTestRecords.OPEN_PI + "/files/images/00000015" + IMAGE_SUFFIX, location);
        String pageOrderUrl;
        try (Response response = get(location)) {
            assertEquals(302, response.getStatus());
            assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            pageOrderUrl = response.getLocation().getRawPath();
            assertEquals("/records/" + MediaTestRecords.OPEN_PI + "/files/images/" + MediaTestRecords.NAME_TIF + IMAGE_SUFFIX, pageOrderUrl);
        }
        try (Response response = target(pageOrderUrl).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get()) {
            assertEquals(200, response.getStatus());
            assertEquals("image/jpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("private, max-age=77", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * Pins current behaviour: the base name is encoded with '+' for the space and without extension; the image route redirects the base name to
     * the indexed file name, under which the image is delivered.
     *
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies deliver image found by base name for space in file name
     */
    @Test
    void doGet_shouldDeliverImageFoundByBaseNameForSpaceInFileName() throws ServletException, IOException {
        String location = redirect("/" + MediaTestRecords.OPEN_PI + "/" + WIDTH + "/0/" + MediaTestRecords.NAME_SPACE);
        assertEquals(configuredApiUrl() + "records/" + MediaTestRecords.OPEN_PI + "/files/images/seite+01" + IMAGE_SUFFIX, location);
        try (Response response = followIndexedNameRedirect(location, MediaTestRecords.OPEN_PI)) {
            assertEquals(200, response.getStatus());
            assertEquals("image/jpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("private, max-age=77", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies redirect to denied image for restricted record
     */
    @Test
    void doGet_shouldRedirectToDeniedImageForRestrictedRecord() throws ServletException, IOException {
        String location = redirect("/" + MediaTestRecords.RESTRICTED_PI + "/" + WIDTH + "/0/" + MediaTestRecords.NAME_SPACE);
        assertEquals(configuredApiUrl() + "records/" + MediaTestRecords.RESTRICTED_PI + "/files/images/seite+01" + IMAGE_SUFFIX, location);
        try (Response response = followIndexedNameRedirect(location, MediaTestRecords.RESTRICTED_PI)) {
            assertEquals(403, response.getStatus());
            assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * For a comma in the file name the image route redirects the base name to the indexed file name, which is denied for the restricted record.
     *
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies redirect to indexed name for comma in file name of restricted record
     */
    @Test
    void doGet_shouldRedirectToIndexedNameForCommaInFileNameOfRestrictedRecord() throws ServletException, IOException {
        String location = redirect("/" + MediaTestRecords.RESTRICTED_PI + "/" + WIDTH + "/0/" + MediaTestRecords.NAME_COMMA);
        String path = "/records/" + MediaTestRecords.RESTRICTED_PI + "/files/images/a%2Cb_03" + IMAGE_SUFFIX;
        assertEquals(configuredApiUrl() + path.substring(1), location);
        String indexedNamePath = "/records/" + MediaTestRecords.RESTRICTED_PI + "/files/images/a%2Cb_03.jpg" + IMAGE_SUFFIX;
        try (Response response = get(location)) {
            assertEquals(302, response.getStatus());
            assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals(indexedNamePath, response.getLocation().getRawPath());
        }
        try (Response response = target(indexedNamePath).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get()) {
            assertEquals(403, response.getStatus());
        }
    }

    /**
     * Calls the servlet with the given path info and returns the redirect target.
     */
    private static String redirect(String pathInfo) throws ServletException, IOException {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(request.getPathInfo()).thenReturn(pathInfo);
        new DFGViewerImage().doGet(request, response);
        ArgumentCaptor<String> location = ArgumentCaptor.forClass(String.class);
        Mockito.verify(response).sendRedirect(location.capture());
        return location.getValue();
    }

    private static String configuredApiUrl() {
        return DataManager.getInstance().getConfiguration().getIIIFApiUrl();
    }

    /**
     * Requests the given redirect target, which starts with the configured API url, from the test container.
     */
    /**
     * Requests the image url of a base name, which redirects to the indexed name {@link MediaTestRecords#NAME_SPACE}, and follows the redirect.
     */
    private Response followIndexedNameRedirect(String location, String pi) {
        String indexedNameUrl;
        try (Response response = get(location)) {
            assertEquals(302, response.getStatus());
            indexedNameUrl = response.getLocation().getRawPath();
            assertEquals("/records/" + pi + "/files/images/seite+01.jpg" + IMAGE_SUFFIX, indexedNameUrl);
        }
        return target(indexedNameUrl).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }

    private Response get(String location) {
        assertTrue(location.startsWith(configuredApiUrl()), location);
        String path = "/" + location.substring(configuredApiUrl().length());
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }
}
