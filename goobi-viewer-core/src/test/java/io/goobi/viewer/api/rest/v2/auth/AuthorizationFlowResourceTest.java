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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.TestUtils;

class AuthorizationFlowResourceTest {

    @Test
    void isValidOrigin_shouldAcceptWellFormedOrigins() {
        assertTrue(AuthorizationFlowResource.isValidOrigin("https://example.com"));
        assertTrue(AuthorizationFlowResource.isValidOrigin("http://sub.domain.example.com:8080"));
        assertTrue(AuthorizationFlowResource.isValidOrigin("https://localhost"));
        assertTrue(AuthorizationFlowResource.isValidOrigin("https://[2001:db8::1]:443"));
    }

    @Test
    void isValidOrigin_shouldRejectMalformedOrigins() {
        assertFalse(AuthorizationFlowResource.isValidOrigin(null));
        assertFalse(AuthorizationFlowResource.isValidOrigin("https://example.com/path"));
        assertFalse(AuthorizationFlowResource.isValidOrigin("javascript:alert(1)"));
        assertFalse(AuthorizationFlowResource.isValidOrigin("https://exa mple.com"));
        assertFalse(AuthorizationFlowResource.isValidOrigin("ftp://example.com"));
    }

    @Test
    void isValidOrigin_shouldHandleOverlongInputWithoutStackOverflow() {
        // Regression guard for the bounded-repetition fix (java:S5998): a pathologically long
        // multi-label host must be rejected quickly without throwing StackOverflowError.
        String origin = "https://a" + ".a".repeat(5000);
        assertFalse(AuthorizationFlowResource.isValidOrigin(origin));
    }

    /**
     * @see AuthorizationFlowResource#isValidMessageId(String)
     * @verifies accept common client message ids
     */
    @Test
    void isValidMessageId_shouldAcceptCommonClientMessageIds() {
        for (String messageId : new String[] { "17", "0.8456123", "1700000000000", "3f2504e0-4f89-41d3-9a0c-0305e82c3301", "msg:1-a_b",
                "a".repeat(128) }) {
            assertTrue(AuthorizationFlowResource.isValidMessageId(messageId), messageId);
        }
    }

    /**
     * @see AuthorizationFlowResource#isValidMessageId(String)
     * @verifies reject markup quotes whitespace and overlong values
     */
    @Test
    void isValidMessageId_shouldRejectMarkupQuotesWhitespaceAndOverlongValues() {
        for (String messageId : new String[] { "</script><script>x</script>", "a\"b", "a'b", "a b", "a\nb", "a&b", "a/b", "", "a".repeat(129),
                null }) {
            assertFalse(AuthorizationFlowResource.isValidMessageId(messageId), String.valueOf(messageId));
        }
    }

    /**
     * @see AuthorizationFlowResource#getTokenServiceResponseBody(String, String)
     * @verifies escape markup in json
     */
    @Test
    void getTokenServiceResponseBody_shouldEscapeMarkupInJson() {
        String body = AuthorizationFlowResource.getTokenServiceResponseBody("{\"messageId\":\"</script><script>x</script>\"}",
                "https://client.example");
        assertFalse(body.contains("</script><script>"), body);
        assertTrue(body.contains("\\u003c/script\\u003e\\u003cscript\\u003ex\\u003c/script\\u003e"), body);
        assertTrue(body.startsWith("<html><body><script>window.parent.postMessage({"), body);
        assertTrue(body.endsWith(",'https:\\/\\/client.example');</script></body></html>"), body);
    }

    /**
     * @see AuthorizationFlowResource#escapeForJsString(String)
     * @verifies escape line and paragraph separators
     */
    @Test
    void escapeForJsString_shouldEscapeLineAndParagraphSeparators() {
        assertEquals("a\\u2028b\\u2029c", AuthorizationFlowResource.escapeForJsString("a\u2028b\u2029c"));
    }

    /**
     * @see AuthorizationFlowResource#getTokenServiceResponseBody(String, String)
     * @verifies not log access token
     */
    @Test
    void getTokenServiceResponseBody_shouldNotLogAccessToken() throws Exception {
        String json = "{\"@context\":\"http://iiif.io/api/auth/2/context.json\",\"type\":\"AuthAccessToken2\","
                + "\"accessToken\":\"gvc89-access-token\",\"expiresIn\":300,\"messageId\":\"1\"}";
        String[] body = new String[1];

        String log = TestUtils.captureLog(AuthorizationFlowResource.class,
                () -> body[0] = AuthorizationFlowResource.getTokenServiceResponseBody(json, "https://example.org"));

        assertTrue(body[0].contains("gvc89-access-token"), body[0]);
        assertFalse(log.contains("gvc89-access-token"), log);
    }
}
