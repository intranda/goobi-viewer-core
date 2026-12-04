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
package io.goobi.viewer.api.rest.v1.search;

import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;

/**
 * Endpoint tests for the error responses of the search export of {@link SearchResultResource}.
 */
class SearchResultResourceEndpointTest extends AbstractRestApiTest {

    private static final String MARKUP_FORMAT = "<svg onload=alert(1)>";

    /**
     * Requests the export with the given format name the way a browser navigation does ({@code Accept: text/html}).
     *
     * @param format export format name; encoded as a path segment
     * @return the response
     */
    private Response requestExport(String format) {
        return target(urls.path(SEARCH).build()).path("export").path(format).request().accept(MediaType.TEXT_HTML).get();
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies return text plain 404 for unknown format
     */
    @Test
    void getSearchResultsAsFormat_shouldReturnTextPlain404ForUnknownFormat() {
        try (Response response = requestExport(MARKUP_FORMAT)) {
            String entity = response.readEntity(String.class);
            assertEquals(404, response.getStatus(), entity);
            assertTrue(response.getMediaType().isCompatible(MediaType.TEXT_PLAIN_TYPE), String.valueOf(response.getMediaType()));
            assertFalse(response.getMediaType().isCompatible(MediaType.TEXT_HTML_TYPE), String.valueOf(response.getMediaType()));
        }
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies not echo unknown format name
     */
    @Test
    void getSearchResultsAsFormat_shouldNotEchoUnknownFormatName() {
        try (Response response = requestExport(MARKUP_FORMAT)) {
            String entity = response.readEntity(String.class);
            assertEquals(404, response.getStatus(), entity);
            assertEquals("Unknown export format", entity);
            assertFalse(entity.contains("<svg"), entity);
        }
    }
}
