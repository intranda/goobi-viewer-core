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

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.core.Response;

class CORSHeaderFilterTest extends AbstractRestApiTest {

    /**
     * @see CORSHeaderFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies add the configured cors header to responses of endpoints marked with CORSBinding
     */
    @Test
    void filter_shouldAddTheConfiguredCorsHeaderToResponsesOfEndpointsMarkedWithCORSBinding() {
        // The footer resource is marked with CORSBinding and rejects the invalid region before any index or file access
        try (Response response = target("/records/-/files/footer/-/invalid/full/0/default.jpg")
                .property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .get()) {
            assertEquals("*", response.getHeaderString("Access-Control-Allow-Origin"));
        }
    }
}
