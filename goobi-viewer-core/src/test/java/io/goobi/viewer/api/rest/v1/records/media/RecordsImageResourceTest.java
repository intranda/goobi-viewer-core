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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_IMAGE_IIIF;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;
import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;

class RecordsImageResourceTest extends AbstractRestApiTest {

    private static final String PI = "PPN743674162";

    /**
     * Sends the given values exactly as written (already percent-encoded), as an attacker would.
     */
    private int getStatus(String pi, String region) {
        String url = urls.path(RECORDS_RECORD, RECORDS_IMAGE_IIIF).paramsEncoded(pi, region, "max", "0", "default", "jpg").build();
        try (Response response = target(url).request().get()) {
            return response.getStatus();
        }
    }

    /**
     * @see RecordsImageResource#getImage(String, String, String, String, String)
     * @verifies return 400 for query string in iiif parameter
     */
    @Test
    void getImage_shouldReturn400ForQueryStringInIiifParameter() {
        // GVC-2026-33: "%3F" is decoded by JAX-RS and would start the query string of the internal forward
        assertEquals(400, getStatus(PI, "full.pdf%3Fimages=file:x.pdf%26x="));
    }

    /**
     * @see RecordsImageResource#getImage(String, String, String, String, String)
     * @verifies return 400 for encoded path traversal in iiif parameter
     */
    @Test
    void getImage_shouldReturn400ForEncodedPathTraversalInIiifParameter() {
        // GVC-2026-33: "%252E%252E%252F" arrives as "%2E%2E%2F" and would be decoded to "../" by the request dispatcher
        assertEquals(400, getStatus(PI, "%252E%252E%252F%252E%252E%252FWEB-INF%252Fweb.xml"));
    }

}
