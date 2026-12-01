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
import java.net.URLEncoder;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.media.MediaAccessDecider;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.api.rest.media.MediaIndexLookup;
import io.goobi.viewer.api.rest.media.MediaRequest;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;

/**
 * @author florian
 *
 */
class DFGViewerImageTest extends AbstractTest {

    private static final String PI = "1574750503285_37";

    private DFGViewerImage servlet;
    private MediaIndexLookup lookup;
    private MediaFileResolver resolver;

    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        lookup = Mockito.mock(MediaIndexLookup.class);
        Mockito.when(lookup.findFileNameByBaseName(Mockito.anyString(), Mockito.anyString())).thenReturn(Optional.empty());
        Mockito.when(lookup.findFileNameByOrder(Mockito.anyString(), Mockito.anyInt())).thenReturn(Optional.empty());
        Mockito.when(lookup.findFileNameByBaseName(PI, "1575272395963")).thenReturn(Optional.of("1575272395963.tif"));
        resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(Mockito.any())).thenReturn(resolved(AccessPermission.granted()));
        servlet = new DFGViewerImage(lookup, resolver);
    }

    /**
     * @verifies forward to image api url
     * @see DFGViewerImage#doGet
     */
    @Test
    void doGet_shouldForwardToImageApiUrl() throws ServletException, IOException {

        String requestUrl = "/1574750503285_37/800/0/1575272395963.jpg";
        String expectedForwardUrl = DataManager.getInstance().getConfiguration().getIIIFApiUrl()
                + "records/1574750503285_37/files/images/1575272395963.tif/full/800,/0/default.jpg";

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

        Mockito.when(request.getPathInfo()).thenReturn(requestUrl);

        servlet.doGet(request, response);

        Mockito.verify(response).sendRedirect(expectedForwardUrl);
    }

    /**
     * @verifies forward to image api url non ascii characters
     */
    @Test
    public void doGet_shouldForwardToImageApiUrlNonAsciiCharacters() throws Exception {

        String filename = "Bilder für eine Ausstellung";
        Mockito.when(lookup.findFileNameByBaseName(PI, filename)).thenReturn(Optional.of(filename + ".tif"));
        String filenameEscaped = URLEncoder.encode(filename + ".tif", "utf-8");

        String requestUrl = "/1574750503285_37/800/0/" + filename + ".jpg";
        String expectedForwardUrl = DataManager.getInstance().getConfiguration().getIIIFApiUrl()
                + "records/1574750503285_37/files/images/" + filenameEscaped + "/full/800,/0/default.jpg";

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

        Mockito.when(request.getPathInfo()).thenReturn(requestUrl);

        servlet.doGet(request, response);

        Mockito.verify(response).sendRedirect(expectedForwardUrl);
    }

    /**
     * @verifies forward to image api url max width
     * @see DFGViewerImage#doGet
     */
    @Test
    public void doGet_shouldForwardToImageApiUrlMaxWidth() throws ServletException, IOException {

        String requestUrl = "/1574750503285_37/max/0/1575272395963.jpg";
        String expectedForwardUrl = DataManager.getInstance().getConfiguration().getIIIFApiUrl()
                + "records/1574750503285_37/files/images/1575272395963.tif/full/max/0/default.jpg";

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

        Mockito.when(request.getPathInfo()).thenReturn(requestUrl);

        servlet.doGet(request, response);

        Mockito.verify(response).sendRedirect(expectedForwardUrl);
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies forward to indexed name of page order
     */
    @Test
    void doGet_shouldForwardToIndexedNameOfPageOrder() throws Exception {
        Mockito.when(lookup.findFileNameByOrder(PI, 2)).thenReturn(Optional.of(" 00000002.jpg"));
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(request.getPathInfo()).thenReturn("/" + PI + "/800/0/00000002.jpg");

        servlet.doGet(request, response);

        Mockito.verify(response).sendRedirect(DataManager.getInstance().getConfiguration().getIIIFApiUrl()
                + "records/" + PI + "/files/images/+00000002.jpg/full/800,/0/default.jpg");
    }

    private static ResolvedMediaFile resolved(AccessPermission access) {
        return new ResolvedMediaFile(PI, MediaFileKind.PAGE_IMAGE, List.of("1575272395963.tif"), List.of(Path.of("/opt/data/1575272395963.tif")),
                null, access, RequiredPrivileges.of(), true);
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 403 when access to indexed file is denied
     */
    @Test
    void doGet_shouldReturn403WhenAccessToIndexedFileIsDenied() throws Exception {
        Mockito.when(resolver.resolve(Mockito.any())).thenReturn(resolved(AccessPermission.denied()));
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(request.getPathInfo()).thenReturn("/" + PI + "/800/0/1575272395963.jpg");

        servlet.doGet(request, response);

        Mockito.verify(response).sendError(HttpServletResponse.SC_FORBIDDEN, "Access denied");
        Mockito.verify(response, Mockito.never()).sendRedirect(Mockito.anyString());
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);
        Mockito.verify(resolver).resolve(captor.capture());
        assertEquals(MediaFileKind.PAGE_IMAGE, captor.getValue().kind());
        assertEquals("1575272395963.tif", captor.getValue().rawParam());
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies decide access for region and size of the redirect target
     */
    @Test
    void doGet_shouldDecideAccessForRegionAndSizeOfTheRedirectTarget() throws Exception {
        // The test configuration regards widths up to 1 as thumbnails and up to 2 as unzoomed
        MediaAccessDecider decider = new MediaAccessDecider();
        Configuration config = DataManager.getInstance().getConfiguration();
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);
        for (String width : List.of("1", "800", "max")) {
            HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
            Mockito.when(request.getPathInfo()).thenReturn("/" + PI + "/" + width + "/0/1575272395963.jpg");
            servlet.doGet(request, response);
            Mockito.verify(response).sendRedirect(Mockito.contains("/full/" + ("max".equals(width) ? "max" : width + ",") + "/0/"));
        }
        Mockito.verify(resolver, Mockito.times(3)).resolve(captor.capture());
        List<MediaRequest> requests = captor.getAllValues();
        assertEquals(Map.of("region", "full", "size", "1,"), requests.get(0).decodedPathParams());
        assertTrue(decider.requiredPrivileges(requests.get(0), config).contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
        assertEquals(Map.of("region", "full", "size", "800,"), requests.get(1).decodedPathParams());
        assertTrue(decider.requiredPrivileges(requests.get(1), config).contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
        assertEquals(Map.of("region", "full", "size", "max"), requests.get(2).decodedPathParams());
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 500 without exception message
     */
    @Test
    void doGet_shouldReturn500WithoutExceptionMessage() throws Exception {
        Mockito.when(resolver.resolve(Mockito.any())).thenThrow(new IOException("/opt/digiverso/viewer/data/secret"));
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(request.getPathInfo()).thenReturn("/" + PI + "/800/0/1575272395963.jpg");

        servlet.doGet(request, response);

        Mockito.verify(response).sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Image cannot be delivered");
        Mockito.verify(response, Mockito.never()).sendRedirect(Mockito.anyString());
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 404 for unknown file
     */
    @Test
    void doGet_shouldReturn404ForUnknownFile() throws Exception {
        for (String name : new String[] { "unknown.jpg", "seite*.jpg", "*.jpg", "9999.jpg", "99999999999.jpg", ".jpg" }) {
            HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
            Mockito.when(request.getPathInfo()).thenReturn("/" + PI + "/800/0/" + name);

            servlet.doGet(request, response);

            Mockito.verify(response).sendError(HttpServletResponse.SC_NOT_FOUND, "Image not found");
            Mockito.verify(response, Mockito.never()).sendRedirect(Mockito.anyString());
        }
        Mockito.verify(lookup).findFileNameByOrder(PI, 9999);
        Mockito.verify(lookup, Mockito.never()).findFileNameByOrder(Mockito.anyString(), Mockito.intThat(order -> order != 9999));
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 400 for invalid pi
     */
    @Test
    void doGet_shouldReturn400ForInvalidPi() throws Exception {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(request.getPathInfo()).thenReturn("/PPN*/800/0/1575272395963.jpg");

        servlet.doGet(request, response);

        Mockito.verify(response).sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid record identifier");
        Mockito.verifyNoInteractions(lookup);
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 400 when path info is blank
     */
    @Test
    void doGet_shouldReturn400WhenPathInfoIsBlank() throws ServletException, IOException {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(request.getPathInfo()).thenReturn(null);

        servlet.doGet(request, response);

        Mockito.verify(response).sendError(HttpServletResponse.SC_BAD_REQUEST, "Missing image path");
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 400 when path has wrong segment count
     */
    @Test
    void doGet_shouldReturn400WhenPathHasWrongSegmentCount() throws ServletException, IOException {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(request.getPathInfo()).thenReturn("/only/three/segments");

        servlet.doGet(request, response);

        Mockito.verify(response).sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid image path format");
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 400 for unsupported image format
     */
    @Test
    void doGet_shouldReturn400ForUnsupportedImageFormat() throws ServletException, IOException {
        for (String pathInfo : List.of("/" + PI + "/800/0/1575272395963.xyz", "/" + PI + "/800/0/1575272395963")) {
            HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
            Mockito.when(request.getPathInfo()).thenReturn(pathInfo);

            servlet.doGet(request, response);

            Mockito.verify(response).sendError(HttpServletResponse.SC_BAD_REQUEST, "Unsupported image format");
            Mockito.verify(response, Mockito.never()).sendRedirect(Mockito.anyString());
        }
        Mockito.verifyNoInteractions(lookup);
    }

    /**
     * @see DFGViewerImage#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies normalize traversal segments before processing
     */
    @Test
    void doGet_shouldNormalizeTraversalSegmentsBeforeProcessing() throws ServletException, IOException {
        // '/../PI/...' has 5 raw segments; without normalization getName(1) = "1574750503285_37"
        // is treated as widthString → IllegalRequestException → 400, no redirect.
        // With normalization the path collapses to 4 segments and redirect is correct.
        String requestUrl = "/../1574750503285_37/800/0/1575272395963.jpg";
        String expectedForwardUrl = DataManager.getInstance().getConfiguration().getIIIFApiUrl()
                + "records/1574750503285_37/files/images/1575272395963.tif/full/800,/0/default.jpg";

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(request.getPathInfo()).thenReturn(requestUrl);

        servlet.doGet(request, response);

        Mockito.verify(response).sendRedirect(expectedForwardUrl);
    }

}
