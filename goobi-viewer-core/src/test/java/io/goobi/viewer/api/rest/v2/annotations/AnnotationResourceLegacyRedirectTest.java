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
package io.goobi.viewer.api.rest.v2.annotations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.controller.DataManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.Response;

class AnnotationResourceLegacyRedirectTest extends AbstractTest {

    private static AnnotationResource resource(String query) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getQueryString()).thenReturn(query);
        return new AnnotationResource(DataManager.getInstance().getRestApiManager().getContentApiManager(Version.v2).orElseThrow(), request);
    }

    /**
     * @see AnnotationResource#redirectLegacyAnnotation(long)
     * @verifies redirect to migrated annotation
     */
    @Test
    void redirectLegacyAnnotation_shouldRedirectToMigratedAnnotation() {
        Response response = resource(null).redirectLegacyAnnotation(123);
        assertEquals(Response.Status.MOVED_PERMANENTLY.getStatusCode(), response.getStatus());
        assertEquals("/annotations/annotation/54a9a401-248f-39bd-a39f-f72951f7d4ff/", pathOf(response));
    }

    /**
     * @see AnnotationResource#redirectLegacyAnnotation(long)
     * @verifies keep query string
     */
    @Test
    void redirectLegacyAnnotation_shouldKeepQueryString() {
        Response response = resource("format=oa").redirectLegacyAnnotation(123);
        assertEquals("format=oa", response.getLocation().getQuery());
    }

    /**
     * @see AnnotationResource#redirectLegacyComment(long)
     * @verifies redirect to migrated comment
     */
    @Test
    void redirectLegacyComment_shouldRedirectToMigratedComment() {
        Response response = resource(null).redirectLegacyComment(123);
        assertEquals(Response.Status.MOVED_PERMANENTLY.getStatusCode(), response.getStatus());
        assertEquals("/annotations/comment/2eac7074-a937-3603-99c8-2efe7474afaa/", pathOf(response));
    }

    /**
     * @return path of the redirect target below the API root
     */
    private static String pathOf(Response response) {
        String location = response.getLocation().toString();
        return location.substring(location.indexOf("/annotations/"));
    }
}
