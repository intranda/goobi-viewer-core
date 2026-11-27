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
package io.goobi.viewer.api.rest.filters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.image.v3.ImageInformation3;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;

class ImageApiResponseFilterTest {

    private static final String IMAGE_PATH = "records/PPN123/files/images/00000001.tif/full/max/0/default.png";

    private final HttpServletRequest servletRequest = Mockito.mock(HttpServletRequest.class);
    private final ImageApiResponseFilter filter = new ImageApiResponseFilter(servletRequest);
    private final MultivaluedMap<String, Object> headers = new MultivaluedHashMap<>();

    /**
     * @see ImageApiResponseFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies add the iiif 2 profile link for iiif 2 image information
     */
    @Test
    void filter_shouldAddTheIiif2ProfileLinkForIiif2ImageInformation() throws IOException {
        filter.filter(request(MediaType.APPLICATION_JSON, IMAGE_PATH), response(MediaType.APPLICATION_JSON, new ImageInformation()));

        assertEquals("<http://iiif.io/api/image/2/level2.json>;rel=\"profile\"", headers.getFirst("Link"));
        assertEquals(MediaType.APPLICATION_JSON, headers.getFirst("Content-Type"));
    }

    /**
     * @see ImageApiResponseFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies add the iiif 3 profile link and json ld content type for iiif 3 image information
     */
    @Test
    void filter_shouldAddTheIiif3ProfileLinkAndJsonLdContentTypeForIiif3ImageInformation() throws IOException {
        filter.filter(request(MediaType.APPLICATION_JSON, IMAGE_PATH), response(MediaType.APPLICATION_JSON, new ImageInformation3()));

        assertEquals("<http://iiif.io/api/image/3/level2.json>;rel=\"profile\"", headers.getFirst("Link"));
        assertEquals("application/ld+json;profile=\"http://iiif.io/api/image/3/context.json\"", headers.getFirst("Content-Type"));
    }

    /**
     * @see ImageApiResponseFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies set json ld content type when only json ld is accepted
     */
    @Test
    void filter_shouldSetJsonLdContentTypeWhenOnlyJsonLdIsAccepted() throws IOException {
        filter.filter(request("application/ld+json", IMAGE_PATH), response(MediaType.APPLICATION_JSON, new ImageInformation()));

        assertEquals("application/ld+json", headers.getFirst("Content-Type"));
    }

    /**
     * @see ImageApiResponseFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies set json content type when json is accepted
     */
    @Test
    void filter_shouldSetJsonContentTypeWhenJsonIsAccepted() throws IOException {
        filter.filter(request("application/ld+json, application/json", IMAGE_PATH),
                response("application/ld+json", new ImageInformation()));

        assertEquals(MediaType.APPLICATION_JSON, headers.getFirst("Content-Type"));
    }

    /**
     * @see ImageApiResponseFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies set the content type implied by the file extension for image responses
     */
    @Test
    void filter_shouldSetTheContentTypeImpliedByTheFileExtensionForImageResponses() throws IOException {
        filter.filter(request("*/*", IMAGE_PATH), response("image/jpeg", null));

        assertEquals("image/png", headers.getFirst("Content-Type"));
    }

    /**
     * @see ImageApiResponseFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies add the iiif 2 profile to an image of a v1 endpoint
     */
    @Test
    void filter_shouldAddTheIiif2ProfileToAnImageOfAV1Endpoint() throws IOException {
        filter.filter(request("*/*", IMAGE_PATH), response("image/jpeg", null));

        assertEquals("<http://iiif.io/api/image/2/level2.json>;rel=\"profile\"", headers.getFirst("Link"));
    }

    /**
     * @see ImageApiResponseFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies add the iiif 3 profile to an image of a v2 endpoint
     */
    @Test
    void filter_shouldAddTheIiif3ProfileToAnImageOfAV2Endpoint() throws IOException {
        Mockito.when(servletRequest.getAttribute("iiif_version")).thenReturn("3.0");
        filter.filter(request("*/*", IMAGE_PATH), response("image/jpeg", null));

        assertEquals("<http://iiif.io/api/image/3/level2.json>;rel=\"profile\"", headers.getFirst("Link"));
    }

    /**
     * @see ImageApiResponseFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies leave responses that are neither json nor image untouched
     */
    @Test
    void filter_shouldLeaveResponsesThatAreNeitherJsonNorImageUntouched() throws IOException {
        filter.filter(request("*/*", "records/PPN123/pdf/"), response("application/pdf", null));

        assertEquals("application/pdf", headers.getFirst("Content-Type"));
        assertNull(headers.getFirst("Link"));
    }

    private static ContainerRequestContext request(String accept, String path) {
        UriInfo uriInfo = Mockito.mock(UriInfo.class);
        Mockito.when(uriInfo.getPath()).thenReturn(path);
        ContainerRequestContext request = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(request.getHeaderString("Accept")).thenReturn(accept);
        Mockito.when(request.getUriInfo()).thenReturn(uriInfo);
        return request;
    }

    private ContainerResponseContext response(String contentType, Object entity) {
        headers.putSingle("Content-Type", contentType);
        ContainerResponseContext response = Mockito.mock(ContainerResponseContext.class);
        Mockito.when(response.getHeaderString("Content-Type")).thenReturn(contentType);
        Mockito.when(response.getHeaders()).thenReturn(headers);
        Mockito.when(response.getEntity()).thenReturn(entity);
        return response;
    }
}
