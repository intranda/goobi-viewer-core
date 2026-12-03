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
package io.goobi.viewer.api.rest.v2.auth;

import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_ACCESS_TOKEN;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_LOGIN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.TestUtils;

import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;

/**
 * Endpoint tests for the IIIF Auth 2.0 token service of {@link AuthorizationFlowResource} (GVC-2026-42).
 */
class AuthorizationFlowResourceEndpointTest extends AbstractRestApiTest {

    private static final String SCRIPT_PAYLOAD = "</script><script>document.title='gvc42'</script>";

    private Response requestToken(String messageId, String origin) {
        String url = urls.path(AUTH, AUTH_ACCESS_TOKEN).build();
        var target = target(url).queryParam("messageId", messageId);
        if (origin != null) {
            target = target.queryParam("origin", origin);
        }
        return target.request().accept(MediaType.TEXT_HTML).get();
    }

    /**
     * @see AuthorizationFlowResource#accessTokenService(String, String)
     * @verifies return 400 for message id with markup
     */
    @Test
    void accessTokenService_shouldReturn400ForMessageIdWithMarkup() {
        try (Response response = requestToken(SCRIPT_PAYLOAD, null)) {
            String entity = response.readEntity(String.class);
            assertEquals(400, response.getStatus(), entity);
            assertFalse(entity.contains("</script><script>"), entity);
        }
    }

    /**
     * @see AuthorizationFlowResource#accessTokenService(String, String)
     * @verifies return 400 for message id with markup and valid origin
     */
    @Test
    void accessTokenService_shouldReturn400ForMessageIdWithMarkupAndValidOrigin() {
        try (Response response = requestToken(SCRIPT_PAYLOAD, "https://client.example")) {
            String entity = response.readEntity(String.class);
            assertEquals(400, response.getStatus(), entity);
            assertFalse(entity.contains("</script><script>"), entity);
        }
    }

    /**
     * @see AuthorizationFlowResource#accessTokenService(String, String)
     * @verifies echo valid message id in invalid request response
     */
    @Test
    void accessTokenService_shouldEchoValidMessageIdInInvalidRequestResponse() {
        try (Response response = requestToken("17", null)) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            assertTrue(response.getMediaType().isCompatible(MediaType.TEXT_HTML_TYPE), String.valueOf(response.getMediaType()));
            assertTrue(entity.contains("window.parent.postMessage("), entity);
            assertTrue(entity.contains("\"messageId\":\"17\""), entity);
            assertTrue(entity.contains("invalidRequest"), entity);
        }
    }

    /**
     * @see AuthorizationFlowResource#accessTokenService(String, String)
     * @verifies echo valid message id in invalid origin response
     */
    @Test
    void accessTokenService_shouldEchoValidMessageIdInInvalidOriginResponse() {
        try (Response response = requestToken("msg-1.a_b:2", "https://client.example")) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            assertTrue(entity.contains("\"messageId\":\"msg-1.a_b:2\""), entity);
            assertTrue(entity.contains("invalidOrigin"), entity);
        }
    }

    /**
     * @see AuthorizationFlowResource#accessTokenService(String,String)
     * @verifies set frame ancestors policy on missing aspect and invalid origin pages
     */
    @Test
    void accessTokenService_shouldSetFrameAncestorsPolicyOnMissingAspectAndInvalidOriginPages() throws Exception {
        String sessionId = startLoginSession("https://client.example");

        assertFrameAncestorsPage(requestToken("msg-1", "https://client.example", sessionId), "https://client.example", "missingAspect");
        assertFrameAncestorsPage(requestToken("msg-2", "https://other.example", sessionId), "https://other.example", "invalidOrigin");
    }

    /**
     * Calls the login service, which stores the given origin in a new session, and returns that session's ID.
     *
     * @param origin Client origin
     * @return ID of the session that holds the origin
     */
    private String startLoginSession(String origin) {
        String url = urls.path(AUTH, AUTH_LOGIN).build();
        try (Response response = target(url).queryParam("origin", origin)
                .property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .get()) {
            assertEquals(307, response.getStatus());
            String setCookie = response.getHeaderString("Set-Cookie");
            return setCookie.substring(setCookie.indexOf("JSESSIONID=") + "JSESSIONID=".length()).split(";")[0];
        }
    }

    private Response requestToken(String messageId, String origin, String sessionId) {
        String url = urls.path(AUTH, AUTH_ACCESS_TOKEN).build();
        return target(url).queryParam("messageId", messageId)
                .queryParam("origin", origin)
                .request()
                .accept(MediaType.TEXT_HTML)
                .cookie("JSESSIONID", sessionId)
                .get();
    }

    private static void assertFrameAncestorsPage(Response response, String origin, String profile) {
        try (response) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            assertTrue(entity.contains(profile), entity);
            assertTrue(entity.contains("postMessage"), entity);
            String csp = response.getHeaderString("Content-Security-Policy");
            assertEquals("frame-ancestors 'self' " + origin, csp);
            assertFalse(csp.contains("sandbox"), csp);
            assertNull(response.getHeaderString("Set-Cookie"));
        }
    }

    /**
     * @see AuthorizationFlowResource#loginService(String)
     * @verifies not log session id or cookie values
     */
    @Test
    void loginService_shouldNotLogSessionIdOrCookieValues() throws Exception {
        String url = urls.path(AUTH, AUTH_LOGIN).build();
        String[] setCookie = new String[1];

        String log = TestUtils.captureLog(AuthorizationFlowResource.class, () -> {
            try (Response response = target(url).queryParam("origin", "https://client.example")
                    .property(ClientProperties.FOLLOW_REDIRECTS, false)
                    .request()
                    .cookie("JSESSIONID", "gvc89-cookie-value")
                    .get()) {
                assertEquals(307, response.getStatus());
                setCookie[0] = response.getHeaderString("Set-Cookie");
            }
        });

        assertTrue(log.contains("loginService"), log);
        assertFalse(log.contains("gvc89-cookie-value"), log);
        String sessionId = setCookie[0].substring("JSESSIONID=".length()).split(";")[0];
        assertFalse(sessionId.isEmpty(), setCookie[0]);
        assertFalse(log.contains(sessionId), log);
    }
}
