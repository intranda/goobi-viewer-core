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
package io.goobi.viewer.api.rest.v2.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ImageResource;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.container.ContainerRequestContext;

class ExternalImageResourceTest {

    private static final String FILE_URL = "file:///data/images/image.jpg";

    private static HttpServletRequest request(String url) {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURI()).thenReturn("/viewer/api/v2/images/external/" + url + "/info.json");
        Mockito.when(request.getScheme()).thenReturn("https");
        Mockito.when(request.getServerName()).thenReturn("viewer.example.org");
        Mockito.when(request.getServerPort()).thenReturn(443);
        Mockito.when(request.getContextPath()).thenReturn("/viewer");
        Mockito.when(request.getServletPath()).thenReturn("/api/v2");
        return request;
    }

    /**
     * @see ExternalImageResource#ExternalImageResource
     * @verifies not extend the content server image resource
     */
    @Test
    void externalImageResource_shouldNotExtendTheContentServerImageResource() {
        assertFalse(ImageResource.class.isAssignableFrom(ExternalImageResource.class));
    }

    /**
     * @see ExternalImageResource#redirectToCanonicalImageInfo()
     * @verifies redirect to info json with status 303
     */
    @Test
    void redirectToCanonicalImageInfo_shouldRedirectToInfoJsonWithStatus303() throws ContentLibException {
        ExternalImageResource resource = new ExternalImageResource(Mockito.mock(ContainerRequestContext.class),
                request("http%3A%2F%2Fexample.org%2Fimage.jpg"), Mockito.mock(HttpServletResponse.class), new ApiUrls(""),
                "http://example.org/image.jpg", null);
        assertEquals(303, resource.redirectToCanonicalImageInfo().getStatus());
    }

    /**
     * @see ExternalImageResource#getInfoAsJson()
     * @verifies throw access error for file url before checking existence
     */
    @Test
    void getInfoAsJson_shouldThrowAccessErrorForFileUrlBeforeCheckingExistence() {
        HttpServletRequest request = request("file%3A%2F%2F%2Fdata%2Fimages%2Fimage.jpg");
        Mockito.when(request.getAttribute("error")).thenReturn(new ServiceNotAllowedException("denied"));
        ExternalImageResource resource = new ExternalImageResource(Mockito.mock(ContainerRequestContext.class), request,
                Mockito.mock(HttpServletResponse.class), new ApiUrls(""), FILE_URL, null);
        assertThrows(ServiceNotAllowedException.class, resource::getInfoAsJson);
    }
}
