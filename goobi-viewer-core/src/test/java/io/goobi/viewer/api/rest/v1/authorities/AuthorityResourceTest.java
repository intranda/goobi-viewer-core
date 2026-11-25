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
package io.goobi.viewer.api.rest.v1.authorities;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;

class AuthorityResourceTest extends AbstractRestApiTest {

    private int getStatus(String id) {
        WebTarget target = target(ApiUrls.AUTHORITY + ApiUrls.AUTHORITY_RESOLVER);
        if (id != null) {
            target = target.queryParam("id", id);
        }
        try (Response response = target.queryParam("template", "_DEFAULT").request().get()) {
            return response.getStatus();
        }
    }

    /**
     * @see AuthorityResource#getIdentity(String, String, String)
     * @verifies return 400 for internal url
     */
    @Test
    void getIdentity_shouldReturn400ForInternalUrl() {
        // GVC-2026-41: refused before any outbound request is made
        assertEquals(400, getStatus("http://localhost:8983/solr/current/stream?expr=update(current,tuple(id=x))"));
        assertEquals(400, getStatus("http://127.0.0.1:8983/solr/admin/info/system"));
    }

    /**
     * @see AuthorityResource#getIdentity(String, String, String)
     * @verifies return 400 for escaped internal url
     */
    @Test
    void getIdentity_shouldReturn400ForEscapedInternalUrl() {
        // The resolver un-escapes U002F etc.; the check must run on the un-escaped url
        assertEquals(400, getStatus("http:U002FU002Flocalhost:8983U002FsolrU002Fcurrent"));
    }

    /**
     * @see AuthorityResource#getIdentity(String, String, String)
     * @verifies check only the first part of a dollar separated url
     */
    @Test
    void getIdentity_shouldCheckOnlyTheFirstPartOfADollarSeparatedUrl() {
        // Only the first part is fetched; an allowed second part must not let it through
        assertEquals(400, getStatus("http://127.0.0.1/$https://d-nb.info/gnd/118540238"));
    }

    /**
     * @see AuthorityResource#getIdentity(String, String, String)
     * @verifies return 400 for missing url
     */
    @Test
    void getIdentity_shouldReturn400ForMissingUrl() {
        assertEquals(400, getStatus(null));
    }
}
