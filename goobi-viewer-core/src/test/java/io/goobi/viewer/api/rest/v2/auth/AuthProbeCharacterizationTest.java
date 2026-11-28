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
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v2 IIIF authentication probe route for the synthetic media test records.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index. Tests whose Javadoc says "pins current
 * behaviour" describe behaviour that is arguably defective and is expected to change.
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off. The probe reports its result in the JSON body; the http
 * status is 200 as long as no error occurs. Requests carry an access token registered for an http session without attributes, i.e. of an
 * anonymous user.
 */
class AuthProbeCharacterizationTest extends AbstractRestApiTest {

    private static final String ORIGIN = "https://example.org";

    private AuthAccessToken2 token;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttributeNames()).thenReturn(Collections.emptyEnumeration());
        token = new AuthAccessToken2("mediatest", 300);
        DataManager.getInstance().getBearerTokenManager().addToken(token, session);
    }

    @AfterEach
    @Override
    public void tearDown() throws Exception {
        DataManager.getInstance().getBearerTokenManager().getTokenMap().remove(token.getAccessToken());
        DataManager.getInstance().getBearerTokenManager().getTokenSessionMap().remove(token.getAccessToken());
        super.tearDown();
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies report 200 for open image
     */
    @Test
    void probeResource_shouldReport200ForOpenImage() throws IOException {
        for (String name : new String[] { MediaTestRecords.NAME_TIF, "seite%2001.jpg" }) {
            assertProbeStatus(probe(MediaTestRecords.OPEN_PI, name, true), 200, name);
        }
    }

    /**
     * Pins current behaviour: the space encoded as '+', as the viewer encodes it in image urls, is taken literally by the access check, which finds
     * no page and reports the open image as denied.
     *
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies report 401 for plus encoded space in file name of open image
     */
    @Test
    void probeResource_shouldReport401ForPlusEncodedSpaceInFileNameOfOpenImage() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.OPEN_PI, "seite+01.jpg", true), 401, "seite+01.jpg");
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies report 401 for restricted image
     */
    @Test
    void probeResource_shouldReport401ForRestrictedImage() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_COMMA, true), 401, MediaTestRecords.NAME_COMMA);
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies report 401 without access token
     */
    @Test
    void probeResource_shouldReport401WithoutAccessToken() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_TIF, false), 401, "no token");
    }

    /**
     * Pins current behaviour: for a file whose mime type does not allow image view (XML), no access is determined and the probe fails with an
     * unmapped server error.
     *
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies return 500 for xml file
     */
    @Test
    void probeResource_shouldReturn500ForXmlFile() {
        try (Response response = probe(MediaTestRecords.OPEN_PI, "00000015.xml", true).get()) {
            assertEquals(500, response.getStatus());
            assertTrue(response.readEntity(String.class).contains("NullPointerException"));
        }
    }

    /**
     * @see AuthorizationFlowResource#probeResource(String, String, String)
     * @verifies report record access for download resource
     */
    @Test
    void probeResource_shouldReportRecordAccessForDownloadResource() throws IOException {
        assertProbeStatus(probe(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_DOWNLOAD_RESOURCE, true), 200, MediaTestRecords.OPEN_PI);
        assertProbeStatus(probe(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_DOWNLOAD_RESOURCE, true), 401,
                MediaTestRecords.RESTRICTED_PI);
    }

    private void assertProbeStatus(Invocation.Builder request, int expectedStatus, String message) throws IOException {
        try (Response response = request.get()) {
            assertEquals(200, response.getStatus(), message);
            assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE), message);
            assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL), message);
            JsonNode result = mapper.readTree(response.readEntity(String.class));
            assertEquals("AuthProbeResult2", result.get("type").asText(), message);
            assertEquals(expectedStatus, result.get("status").asInt(), message);
        }
    }

    private Invocation.Builder probe(String pi, String name, boolean withToken) {
        Invocation.Builder request =
                target("/auth/probe/" + pi + "/" + name).property(ClientProperties.FOLLOW_REDIRECTS, false).request().header("Origin", ORIGIN);
        if (withToken) {
            request.header("Authorization", "Bearer " + token.getAccessToken());
        }
        return request;
    }
}
