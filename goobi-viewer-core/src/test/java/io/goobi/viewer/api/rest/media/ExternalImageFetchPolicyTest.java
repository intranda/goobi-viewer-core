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
package io.goobi.viewer.api.rest.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;

import org.apache.http.config.RegistryBuilder;
import org.apache.http.conn.DnsResolver;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.unigoettingen.sub.commons.util.PublicHostPolicy;
import de.unigoettingen.sub.commons.util.StreamUtils;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers;

/**
 * Checks that the content server, which fetches the external images, keeps hosts that the external image check registered on public
 * addresses: redirects to internal addresses and internal addresses at connection time are refused.
 *
 * <p>Test servers can only listen on the loopback address, which the policy refuses for registered hosts. Hosts that stand for public hosts
 * are therefore resolved to the loopback address by a resolver that bypasses the policy for exactly these names; every other name is resolved
 * by the resolver of the policy, as in production. The resolver is installed in the connection pool of the content server for the duration of
 * each test.
 */
class ExternalImageFetchPolicyTest {

    /** Name that stands for a public host whose url the external image check allowed and registered. */
    private static final String PUBLIC_HOST = "public-images.test";
    /** Name that stands for a host of a configured image url, which the external image check does not register. */
    private static final String CONFIGURED_HOST = "configured-images.test";

    private Field connectionManagerField;
    private Object originalConnectionManager;
    private PoolingHttpClientConnectionManager testConnectionManager;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        DnsResolver resolver = host -> {
            if (PUBLIC_HOST.equals(host) || CONFIGURED_HOST.equals(host)) {
                return new InetAddress[] { InetAddress.getByAddress(host, new byte[] { 127, 0, 0, 1 }) };
            }
            return PublicHostPolicy.DNS_RESOLVER.resolve(host);
        };
        testConnectionManager = new PoolingHttpClientConnectionManager(
                RegistryBuilder.<ConnectionSocketFactory> create().register("http", PlainConnectionSocketFactory.getSocketFactory()).build(),
                null, resolver);
        connectionManagerField = StreamUtils.class.getDeclaredField("connectionManager");
        connectionManagerField.setAccessible(true);
        originalConnectionManager = connectionManagerField.get(null);
        connectionManagerField.set(null, testConnectionManager);
    }

    @AfterEach
    void tearDown() throws ReflectiveOperationException {
        connectionManagerField.set(null, originalConnectionManager);
        testConnectionManager.close();
        // The registrations of the policy are global; the loopback address registered here must not restrict later tests
        Method clear = PublicHostPolicy.class.getDeclaredMethod("clearRegistrations");
        clear.setAccessible(true);
        clear.invoke(null);
    }

    private static String read(URI uri) throws IOException, URISyntaxException {
        try (InputStream in = StreamUtils.getInputStreamFromUri(uri, null, null, null, null, null, 2000)) {
            return new String(in.readAllBytes());
        }
    }

    /**
     * @see MediaDeliveryHandlers#parseAllowedExternalImageUrl(String, String, Configuration)
     * @verifies keep redirects of registered hosts off internal addresses
     */
    @Test
    void parseAllowedExternalImageUrl_shouldKeepRedirectsOfRegisteredHostsOffInternalAddresses() throws Exception {
        // Control with separate servers, so that no pooled connection is shared: the redirect of a host that is not registered reaches the
        // internal server
        try (CountingHttpServer internal = CountingHttpServer.serving();
                CountingHttpServer configured = CountingHttpServer.redirectingTo("http://127.0.0.1:" + internal.port() + "/x.jpg")) {
            assertEquals("internal", read(URI.create("http://" + CONFIGURED_HOST + ":" + configured.port() + "/x.jpg")));
            assertEquals(1, internal.hits());
        }
        try (CountingHttpServer internal = CountingHttpServer.serving();
                CountingHttpServer allowed = CountingHttpServer.redirectingTo("http://127.0.0.1:" + internal.port() + "/x.jpg")) {
            // What the external image check does for an allowed url of a public host
            assertTrue(PublicHostPolicy.requirePublicAddresses(PUBLIC_HOST));
            URI url = URI.create("http://" + PUBLIC_HOST + ":" + allowed.port() + "/x.jpg");
            assertThrows(IOException.class, () -> read(url));
            assertEquals(1, allowed.hits());
            assertEquals(0, internal.hits());
        }
    }

    /**
     * @see MediaDeliveryHandlers#parseAllowedExternalImageUrl(String, String, Configuration)
     * @verifies refuse registered host that resolves to an internal address at connection time
     */
    @Test
    void parseAllowedExternalImageUrl_shouldRefuseRegisteredHostThatResolvesToAnInternalAddressAtConnectionTime() throws Exception {
        try (CountingHttpServer internal = CountingHttpServer.serving()) {
            // A host registered after a check that saw public addresses, resolved by the resolver of the policy when connecting
            assertTrue(PublicHostPolicy.requirePublicAddresses("127.0.0.1"));
            URI url = URI.create("http://127.0.0.1:" + internal.port() + "/x.jpg");
            assertThrows(IOException.class, () -> read(url));
            assertEquals(0, internal.hits());
        }
    }
}
