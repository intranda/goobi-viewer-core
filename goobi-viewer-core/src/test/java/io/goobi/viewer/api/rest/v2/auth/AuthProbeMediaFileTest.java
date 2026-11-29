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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Collections;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.fasterxml.jackson.databind.JsonNode;

import de.intranda.api.iiif.auth.v2.AuthAccessToken2;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;

/**
 * Checks that the v2 IIIF authentication probes decide access to record files like the file routes, on behalf of the user of the session the
 * access token was issued for.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index. Requests are made from localhost, so full
 * access for localhost is switched off.
 */
class AuthProbeMediaFileTest extends AbstractRestApiTest {

    private static final String ORIGIN = "https://example.org";

    private AuthAccessToken2 anonymousToken;
    private AuthAccessToken2 superuserToken;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);

        HttpSession anonymousSession = Mockito.mock(HttpSession.class);
        Mockito.when(anonymousSession.getAttributeNames()).thenReturn(Collections.emptyEnumeration());
        anonymousToken = new AuthAccessToken2("anonymous", 300);
        DataManager.getInstance().getBearerTokenManager().addToken(anonymousToken, anonymousSession);

        User user = new User();
        user.setSuperuser(true);
        UserBean userBean = Mockito.mock(UserBean.class);
        Mockito.when(userBean.getUser()).thenReturn(user);
        HttpSession superuserSession = Mockito.mock(HttpSession.class);
        Mockito.when(superuserSession.getAttribute("userBean")).thenReturn(userBean);
        superuserToken = new AuthAccessToken2("superuser", 300);
        DataManager.getInstance().getBearerTokenManager().addToken(superuserToken, superuserSession);
    }

    @AfterEach
    @Override
    public void tearDown() throws Exception {
        for (AuthAccessToken2 token : new AuthAccessToken2[] { anonymousToken, superuserToken }) {
            DataManager.getInstance().getBearerTokenManager().getTokenMap().remove(token.getAccessToken());
            DataManager.getInstance().getBearerTokenManager().getTokenSessionMap().remove(token.getAccessToken());
        }
        super.tearDown();
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies grant restricted image to user of token session with the right
     */
    @Test
    void probeResource_shouldGrantRestrictedImageToUserOfTokenSessionWithTheRight() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, "a%2Cb_03.jpg", superuserToken), 200);
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies deny restricted image to anonymous token session
     */
    @Test
    void probeResource_shouldDenyRestrictedImageToAnonymousTokenSession() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, "a%2Cb_03.jpg", anonymousToken), 401);
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies grant open image to anonymous token session
     */
    @Test
    void probeResource_shouldGrantOpenImageToAnonymousTokenSession() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_TIF, anonymousToken), 200);
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies decide plus and percent encoded space alike
     */
    @Test
    void probeResource_shouldDecidePlusAndPercentEncodedSpaceAlike() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.OPEN_PI, "seite+01.jpg", anonymousToken), 200);
        assertProbeStatus(probe(MediaTestRecords.OPEN_PI, "seite%2001.jpg", anonymousToken), 200);
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, "seite+01.jpg", anonymousToken), 401);
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, "seite%2001.jpg", anonymousToken), 401);
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, "seite+01.jpg", superuserToken), 200);
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, "seite%2001.jpg", superuserToken), 200);
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies deny invalid or unknown names without error
     */
    @Test
    void probeResource_shouldDenyInvalidOrUnknownNamesWithoutError() throws IOException {
        String[] names = { "..U002F..U002Fconfig_viewer.xml", "a%22%20OR%20%22b.jpg", "*", "*.jpg", "%2E%2E", "a%25b.jpg", "%22", "a%3Fb.jpg",
                "%3F", "a%22b", "x.jpg%3F", 
                MediaTestRecords.NAME_MISSING_ON_DISK, "nicht_im_index.jpg", "00000015.xml", "00000001.txt", "clip.mp4" };
        for (String name : names) {
            for (AuthAccessToken2 token : new AuthAccessToken2[] { anonymousToken, superuserToken }) {
                assertProbeStatus(probe(MediaTestRecords.OPEN_PI, name, token), 401, name);
            }
        }
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies cache decision under canonical name
     */
    @Test
    void probeResource_shouldCacheDecisionUnderCanonicalName() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.OPEN_PI, "seite+01.jpg", anonymousToken), 200);
        assertEquals(Boolean.TRUE,
                anonymousToken.hasPermission(AuthorizationFlowResource.probeCacheKey("file", MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE)));
        assertEquals(1, anonymousToken.getPermissions().size());
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, "seite%2001.jpg", anonymousToken), 401);
        String restrictedKey = AuthorizationFlowResource.probeCacheKey("file", MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE);
        assertEquals(Boolean.FALSE, anonymousToken.hasPermission(restrictedKey));
        assertNotEquals(AuthorizationFlowResource.probeCacheKey("file", "a_b", "c.jpg"),
                AuthorizationFlowResource.probeCacheKey("file", "a", "b_c.jpg"));
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies not cache denial for names that cannot be resolved
     */
    @Test
    void probeResource_shouldNotCacheDenialForNamesThatCannotBeResolved() throws IOException {
        for (String name : new String[] { MediaTestRecords.NAME_MISSING_ON_DISK, "nicht_im_index.jpg", "a%25b.jpg", "00000015.xml", "*" }) {
            assertProbeStatus(probe(MediaTestRecords.OPEN_PI, name, anonymousToken), 401, name);
        }
        assertProbeStatus(probePdf(MediaTestRecords.OPEN_PI, "16", anonymousToken), 401);
        assertProbeStatus(probePdf(MediaTestRecords.OPEN_PI, "999", anonymousToken), 401);
        assertTrue(anonymousToken.getPermissions().isEmpty(), anonymousToken.getPermissions().toString());
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies deny without error for invalidated token session
     */
    @Test
    void probeResource_shouldDenyWithoutErrorForInvalidatedTokenSession() throws IOException {
        HttpSession invalidated = Mockito.mock(HttpSession.class);
        Mockito.when(invalidated.getAttribute(Mockito.anyString())).thenThrow(new IllegalStateException("invalidated"));
        Mockito.when(invalidated.getAttributeNames()).thenThrow(new IllegalStateException("invalidated"));
        Mockito.doThrow(new IllegalStateException("invalidated")).when(invalidated).setAttribute(Mockito.anyString(), Mockito.any());
        AuthAccessToken2 token = new AuthAccessToken2("loggedout", 300);
        DataManager.getInstance().getBearerTokenManager().addToken(token, invalidated);
        try {
            assertProbeStatus(probe(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_TIF, token), 401);
            assertProbeStatus(probePdf(MediaTestRecords.OPEN_PI, "2", token), 401);
            assertTrue(token.getPermissions().isEmpty());
        } finally {
            DataManager.getInstance().getBearerTokenManager().getTokenMap().remove(token.getAccessToken());
            DataManager.getInstance().getBearerTokenManager().getTokenSessionMap().remove(token.getAccessToken());
        }
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies require image information privileges for pdf file
     */
    @Test
    void probeResource_shouldRequireImageInformationPrivilegesForPdfFile() throws IOException {
        HttpSession session = DataManager.getInstance().getBearerTokenManager().getTokenSessionMap().get(anonymousToken.getAccessToken());
        assertProbeStatus(probe(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_DOWNLOAD_RESOURCE, anonymousToken), 200);
        Mockito.verify(session).setAttribute(Mockito.argThat(key -> isResolutionOf(key, "PAGE_IMAGE|VIEW_IMAGES|")), Mockito.any());
        Mockito.verify(session, Mockito.never())
                .setAttribute(Mockito.argThat(key -> isResolutionOf(key, IPrivilegeHolder.PRIV_DOWNLOAD_PDF)), Mockito.any());
    }

    private static boolean isResolutionOf(String sessionKey, String privilege) {
        return sessionKey.contains(MediaTestRecords.NAME_DOWNLOAD_RESOURCE) && sessionKey.contains(privilege);
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, int, String)
     * @verifies check requested page
     */
    @Test
    void probeResource_shouldCheckRequestedPage() throws IOException {
        assertProbeStatus(probePdf(MediaTestRecords.OPEN_PI, "2", anonymousToken), 200);
        // Page 16 is listed in the index, but its file is missing on disk
        assertProbeStatus(probePdf(MediaTestRecords.OPEN_PI, "16", anonymousToken), 401);
        assertProbeStatus(probePdf(MediaTestRecords.OPEN_PI, "999", anonymousToken), 401);
        assertProbeStatus(probePdf(MediaTestRecords.RESTRICTED_PI, "2", anonymousToken), 401);
        assertProbeStatus(probePdf(MediaTestRecords.RESTRICTED_PI, "2", superuserToken), 200);
        assertTrue(anonymousToken.getPermissions().containsKey(AuthorizationFlowResource.probeCacheKey("pdf", MediaTestRecords.OPEN_PI, "2")));
    }

    private void assertProbeStatus(Invocation.Builder request, int expectedStatus) throws IOException {
        assertProbeStatus(request, expectedStatus, "");
    }

    private void assertProbeStatus(Invocation.Builder request, int expectedStatus, String message) throws IOException {
        try (Response response = request.get()) {
            assertEquals(200, response.getStatus(), message);
            String body = response.readEntity(String.class);
            JsonNode result = mapper.readTree(body);
            assertEquals("AuthProbeResult2", result.get("type").asText(), message);
            assertEquals(expectedStatus, result.get("status").asInt(), message);
            assertFalse(body.contains("config_viewer") || body.contains("Exception"), message);
        }
    }

    private Invocation.Builder probe(String pi, String name, AuthAccessToken2 token) {
        return withToken(target("/auth/probe/" + pi + "/" + name), token);
    }

    private Invocation.Builder probePdf(String pi, String page, AuthAccessToken2 token) {
        return withToken(target("/auth/probe/pdf/" + pi + "/" + page), token);
    }

    private static Invocation.Builder withToken(WebTarget target, AuthAccessToken2 token) {
        return target.property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .header("Origin", ORIGIN)
                .header("Authorization", "Bearer " + token.getAccessToken());
    }
}
