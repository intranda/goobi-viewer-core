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
package io.goobi.viewer.model.security.authentication;

import java.io.IOException;
import java.util.concurrent.ExecutionException;

import jakarta.ws.rs.core.MediaType;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.TestServlet;

/**
 * @author florian
 *
 */
class LitteraProviderTest extends AbstractDatabaseEnabledTest {

    private static String user_id = "test";
    private static String user_id_invalid = "blub";
    private static String user_pw = "test";
    private static String user_pw_invalid = "bla";

    private static final String RESPONSE_USER_VALID =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + "<Response authenticationSuccessful=\"true\" />";
    private static final String RESPONSE_USER_INVALID =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + "<Response authenticationSuccessful=\"false\" />";

    private LitteraProvider provider;

    private static TestServlet server;

    @BeforeAll
    public static void startProxy() throws IOException {
        server = new TestServlet();

        //active user
        server.when(r -> isAuthRequest(r, user_id, user_pw), MediaType.TEXT_XML, RESPONSE_USER_VALID);

        //wrong login name
        server.when(r -> isAuthRequest(r, user_id_invalid, user_pw), MediaType.TEXT_XML, RESPONSE_USER_INVALID);

        //wrong password
        server.when(r -> isAuthRequest(r, user_id, user_pw_invalid), MediaType.TEXT_XML, RESPONSE_USER_INVALID);

    }

    private static boolean isAuthRequest(TestServlet.Request request, String id, String pw) {
        return "/externauth".equals(request.path()) && request.hasQueryParameter("id", id) && request.hasQueryParameter("pw", pw);
    }

    @AfterAll
    public static void stopProxy() {
        server.close();
    }

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        provider = new LitteraProvider("external", "", server.getBaseUrl() + "/externauth", "", 1000l);
    }

    /**
     * @verifies return true for given input
     * @see LitteraProvider#login
     */
    @Test
    void login_shouldReturnTrueForGivenInput() throws AuthenticationProviderException, InterruptedException, ExecutionException {
        Assertions.assertFalse(provider.login(user_id, user_pw).get().isRefused());
        Assertions.assertTrue(provider.login(user_id_invalid, user_pw).get().isRefused());
        Assertions.assertTrue(provider.login(user_id, user_pw_invalid).get().isRefused());
    }

    /**
     * @see LitteraProvider#deserialize(String)
     * @verifies return successful response if root attribute is true
     */
    @Test
    void deserialize_shouldReturnSuccessfulResponseIfRootAttributeIsTrue() throws IOException {
        Assertions.assertTrue(LitteraProvider.deserialize(RESPONSE_USER_VALID).isAuthenticationSuccessful());
    }

    /**
     * @see LitteraProvider#deserialize(String)
     * @verifies return unsuccessful response if root attribute is false
     */
    @Test
    void deserialize_shouldReturnUnsuccessfulResponseIfRootAttributeIsFalse() throws IOException {
        Assertions.assertFalse(LitteraProvider.deserialize(RESPONSE_USER_INVALID).isAuthenticationSuccessful());
    }

    /**
     * @see LitteraProvider#deserialize(String)
     * @verifies read flag from child element
     */
    @Test
    void deserialize_shouldReadFlagFromChildElement() throws IOException {
        Assertions.assertTrue(LitteraProvider.deserialize("<Response><authenticationSuccessful>true</authenticationSuccessful></Response>")
                .isAuthenticationSuccessful());
    }

    /**
     * @see LitteraProvider#deserialize(String)
     * @verifies return unsuccessful response if flag missing
     */
    @Test
    void deserialize_shouldReturnUnsuccessfulResponseIfFlagMissing() throws IOException {
        Assertions.assertFalse(LitteraProvider.deserialize("<Response />").isAuthenticationSuccessful());
    }

    /**
     * @see LitteraProvider#deserialize(String)
     * @verifies throw IOException if xml malformed
     */
    @Test
    void deserialize_shouldThrowIOExceptionIfXmlMalformed() {
        Assertions.assertThrows(IOException.class, () -> LitteraProvider.deserialize("<Response authenticationSuccessful=\"true\""));
    }

}
