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
 * named by the index.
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
     * The DFG viewer requests the file with its own extension; the servlet redirects to the indexed file with the same base name.
     *
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies redirect to indexed name of base name
     */
    @Test
    void doGet_shouldRedirectToIndexedNameOfBaseName() throws ServletException, IOException {
        String location = redirect("/" + MediaTestRecords.OPEN_PI + "/" + WIDTH + "/0/00000015.jpg");
        assertEquals(configuredApiUrl() + "records/" + MediaTestRecords.OPEN_PI + "/files/images/" + MediaTestRecords.NAME_TIF + IMAGE_SUFFIX,
                location);
        try (Response response = get(location)) {
            assertEquals(200, response.getStatus());
            assertEquals("image/jpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("private, max-age=77", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies redirect to encoded indexed name for space in file name
     */
    @Test
    void doGet_shouldRedirectToEncodedIndexedNameForSpaceInFileName() throws ServletException, IOException {
        String location = redirect("/" + MediaTestRecords.OPEN_PI + "/" + WIDTH + "/0/" + MediaTestRecords.NAME_SPACE);
        assertEquals(configuredApiUrl() + "records/" + MediaTestRecords.OPEN_PI + "/files/images/seite+01.jpg" + IMAGE_SUFFIX, location);
        try (Response response = get(location)) {
            assertEquals(200, response.getStatus());
            assertEquals("image/jpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("private, max-age=77", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies redirect to indexed name of page order
     */
    @Test
    void doGet_shouldRedirectToIndexedNameOfPageOrder() throws ServletException, IOException {
        String location = redirect("/" + MediaTestRecords.OPEN_PI + "/" + WIDTH + "/0/00000002.jpg");
        assertEquals(configuredApiUrl() + "records/" + MediaTestRecords.OPEN_PI + "/files/images/+00000002.jpg" + IMAGE_SUFFIX, location);
        try (Response response = get(location)) {
            assertEquals(200, response.getStatus());
        }
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 403 without location for restricted record
     */
    @Test
    void doGet_shouldReturn403WithoutLocationForRestrictedRecord() throws ServletException, IOException {
        for (String name : new String[] { MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_COMMA, "00000002.jpg" }) {
            HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
            Mockito.when(request.getPathInfo()).thenReturn("/" + MediaTestRecords.RESTRICTED_PI + "/" + WIDTH + "/0/" + name);
            new DFGViewerImage().doGet(request, response);
            Mockito.verify(response).sendError(Mockito.eq(HttpServletResponse.SC_FORBIDDEN), Mockito.anyString());
            Mockito.verify(response, Mockito.never()).sendRedirect(Mockito.anyString());
            Mockito.verify(response, Mockito.never()).setHeader(Mockito.eq(HttpHeaders.LOCATION), Mockito.anyString());
        }
    }

    /**
     * For a comma in the file name the servlet redirects once, directly to the indexed file name.
     *
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies redirect once to indexed name for comma in file name
     */
    @Test
    void doGet_shouldRedirectOnceToIndexedNameForCommaInFileName() throws ServletException, IOException {
        String location = redirect("/" + MediaTestRecords.OPEN_PI + "/" + WIDTH + "/0/" + MediaTestRecords.NAME_COMMA);
        assertEquals(configuredApiUrl() + "records/" + MediaTestRecords.OPEN_PI + "/files/images/a%2Cb_03.jpg" + IMAGE_SUFFIX, location);
        try (Response response = get(location)) {
            assertEquals(200, response.getStatus());
        }
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies not match wildcard names
     */
    @Test
    void doGet_shouldNotMatchWildcardNames() throws ServletException, IOException {
        for (String pi : new String[] { MediaTestRecords.OPEN_PI, MediaTestRecords.RESTRICTED_PI }) {
            for (String name : new String[] { "seite*.jpg", "a*.jpg", "*.jpg", "x OR PI_TOPSTRUCT:*.jpg", "9999.jpg" }) {
                HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
                HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
                Mockito.when(request.getPathInfo()).thenReturn("/" + pi + "/800/0/" + name);
                new DFGViewerImage().doGet(request, response);
                Mockito.verify(response).sendError(HttpServletResponse.SC_NOT_FOUND, "Image not found");
                Mockito.verify(response, Mockito.never()).sendRedirect(Mockito.anyString());
            }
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
    private Response get(String location) {
        assertTrue(location.startsWith(configuredApiUrl()), location);
        String path = "/" + location.substring(configuredApiUrl().length());
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }
}
