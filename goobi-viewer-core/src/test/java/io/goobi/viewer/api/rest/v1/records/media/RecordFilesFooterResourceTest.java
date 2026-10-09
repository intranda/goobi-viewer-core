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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import jakarta.ws.rs.core.Response;

class RecordFilesFooterResourceTest extends AbstractRestApiTest {

    private static final String FOOTER_URL = "/records/-/files/footer/-";

    /**
     * @see RecordFilesFooterResource#redirectToCanonicalImageInfo()
     * @verifies redirect to the info json url of the footer resource
     */
    @Test
    void redirectToCanonicalImageInfo_shouldRedirectToTheInfoJsonUrlOfTheFooterResource() {
        try (Response response = target(FOOTER_URL)
                .property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .get()) {
            assertEquals(303, response.getStatus());
            assertTrue(response.getHeaderString("Location").endsWith(FOOTER_URL + "/info.json"), response.getHeaderString("Location"));
        }
    }
}
