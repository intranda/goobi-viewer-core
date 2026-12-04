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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.container.ContainerRequestContext;

class ExternalImageResourceTest {

    private static final String ESCAPED_URL = "http:U002FU002Fexample.orgU002Fimage%20a.jpg";
    private static final String BASE = "https://viewer.example.org/viewer/api/v2/images/external/";

    private static HttpServletRequest request(String suffix) {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURL()).thenReturn(new StringBuffer(BASE + ESCAPED_URL + suffix));
        Mockito.when(request.getRequestURI()).thenReturn("/viewer/api/v2/images/external/" + ESCAPED_URL + suffix);
        return request;
    }

    private static ContainerRequestContext context(AccessPermission access) {
        URI url = URI.create("http://example.org/image%20a.jpg");
        ContainerRequestContext ret = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(ret.getProperty(MediaFiles.PROPERTY)).thenReturn(new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE,
                List.of(url.toString()), List.of(), url, access, RequiredPrivileges.of(), true));
        return ret;
    }

    private static ExternalImageResource resource(ContainerRequestContext context, String suffix) {
        return new ExternalImageResource(context, request(suffix), Mockito.mock(HttpServletResponse.class), new ApiUrls(""), ESCAPED_URL, null);
    }

    /**
     * @see ExternalImageResource#ExternalImageResource
     * @verifies not extend the content server image resource
     */
    @Test
    void externalImageResource_shouldNotExtendTheContentServerImageResource() {
        assertEquals(Object.class, ExternalImageResource.class.getSuperclass());
    }

    /**
     * @see ExternalImageResource#ExternalImageResource
     * @verifies build resource uri from request url including the image url
     */
    @Test
    void externalImageResource_shouldBuildResourceUriFromRequestUrlIncludingTheImageUrl() {
        for (String suffix : List.of("", "/", "/info.json", "/full/max/0/default.jpg")) {
            assertEquals(URI.create(BASE + ESCAPED_URL), resource(context(AccessPermission.granted()), suffix).getResourceURI(), suffix);
        }
    }

    /**
     * @see ExternalImageResource#redirectToCanonicalImageInfo()
     * @verifies redirect to info json with status 303
     */
    @Test
    void redirectToCanonicalImageInfo_shouldRedirectToInfoJsonWithStatus303() throws ContentLibException {
        var redirect = resource(context(AccessPermission.granted()), "").redirectToCanonicalImageInfo();
        assertEquals(303, redirect.getStatus());
        assertEquals(URI.create(BASE + ESCAPED_URL + "/info.json"), redirect.getLocation());
    }

    /**
     * A denied url never reaches the content server, even if a filter let the request pass.
     *
     * @see ExternalImageResource#getInfoAsJson()
     * @verifies not deliver denied or unresolved url
     */
    @Test
    void getInfoAsJson_shouldNotDeliverDeniedOrUnresolvedUrl() {
        ExternalImageResource unresolved = resource(Mockito.mock(ContainerRequestContext.class), "/info.json");
        assertThrows(IllegalStateException.class, unresolved::getInfoAsJson);
        ExternalImageResource denied = resource(context(AccessPermission.denied()), "/info.json");
        assertThrows(IllegalStateException.class, denied::getInfoAsJson);
    }
}
