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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Set;

import org.apache.http.config.RegistryBuilder;
import org.apache.http.conn.DnsResolver;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.apache.http.impl.conn.SystemDefaultDnsResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.util.PublicHostPolicy;
import de.unigoettingen.sub.commons.util.StreamUtils;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers.ExternalImageSource;

/**
 * Checks that the sources which {@link MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)} returns are fetched by the
 * content server only from public addresses if they are marked public only: redirects to internal addresses and internal addresses at
 * connection time are refused. Sources are fetched like the delivery of the content server does, within a {@link PublicHostPolicy#publicOnly()}
 * scope for public only sources.
 *
 * <p>The urls name public address literals, which pass the check of the viewer without a name lookup. Test servers can only listen on the
 * loopback address, so the connection pool of the content server is given a resolver that connects these literals to the loopback address
 * (see {@link #install(DnsResolver)}); it is reset after each test.
 */
class ExternalImageFetchPolicyTest {

    private static final String VIEWER_BASE_URL = "https://viewer.example.org/viewer/";
    /** Public address literals the test resolver connects to the loopback address. */
    private static final Set<String> SIMULATED_PUBLIC_HOSTS = Set.of("93.184.216.40", "93.184.216.41", "93.184.216.42");

    private Configuration config;
    private Field connectionManagerField;
    private Object originalConnectionManager;
    private PoolingHttpClientConnectionManager testConnectionManager;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        config = Mockito.mock(Configuration.class);
        Mockito.when(config.getViewerHome()).thenReturn("/opt/digiverso/viewer/");
        Mockito.when(config.getCmsMediaFolder()).thenReturn("cms_media");
        Mockito.when(config.getTheme()).thenReturn("mytheme");
        connectionManagerField = StreamUtils.class.getDeclaredField("connectionManager");
        connectionManagerField.setAccessible(true);
        originalConnectionManager = connectionManagerField.get(null);
    }

    @AfterEach
    void tearDown() throws ReflectiveOperationException {
        connectionManagerField.set(null, originalConnectionManager);
        if (testConnectionManager != null) {
            testConnectionManager.close();
        }
    }

    /**
     * Installs a connection pool with the given resolver in the content server.
     */
    private void install(DnsResolver resolver) throws IllegalAccessException {
        testConnectionManager = new PoolingHttpClientConnectionManager(
                RegistryBuilder.<ConnectionSocketFactory> create().register("http", PlainConnectionSocketFactory.getSocketFactory()).build(),
                null, resolver);
        connectionManagerField.set(null, testConnectionManager);
    }

    /**
     * Connects the simulated public hosts to the loopback address and resolves everything else with the given resolver.
     */
    private static DnsResolver simulatingPublicHosts(DnsResolver others) {
        return host -> SIMULATED_PUBLIC_HOSTS.contains(host) ? new InetAddress[] { InetAddress.getByAddress(host, new byte[] { 127, 0, 0, 1 }) }
                : others.resolve(host);
    }

    /**
     * Reads a source the way the delivery of the content server does: public only sources within a public only scope.
     */
    private static String read(ExternalImageSource source) throws IOException, URISyntaxException {
        if (!source.publicOnly()) {
            return read(source.uri());
        }
        try (PublicHostPolicy.Scope scope = PublicHostPolicy.publicOnly()) {
            return read(source.uri());
        }
    }

    private static String read(URI uri) throws IOException, URISyntaxException {
        try (InputStream in = StreamUtils.getInputStreamFromUri(uri, null, null, null, null, null, 2000)) {
            return new String(in.readAllBytes());
        }
    }

    private ExternalImageSource check(String url) {
        return MediaDeliveryHandlers.checkExternalImageUrl(url, VIEWER_BASE_URL, config).orElseThrow();
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies keep redirects of public only sources off internal addresses
     */
    @Test
    void checkExternalImageUrl_shouldKeepRedirectsOfPublicOnlySourcesOffInternalAddresses() throws Exception {
        install(simulatingPublicHosts(PublicHostPolicy.DNS_RESOLVER));
        // Control with separate servers, so that no pooled connection is shared: the redirect of a configured url, which is not public only,
        // reaches the internal server
        try (CountingHttpServer internal = CountingHttpServer.serving();
                CountingHttpServer configured = CountingHttpServer.redirectingTo("http://127.0.0.1:" + internal.port() + "/x.jpg")) {
            Mockito.when(config.getRestrictedImageUrls()).thenReturn(List.of("http://93\\.184\\.216\\.41:" + configured.port() + "/.*"));
            ExternalImageSource source = check("http://93.184.216.41:" + configured.port() + "/x.jpg");
            assertFalse(source.publicOnly());
            assertEquals("internal", read(source));
            assertEquals(1, internal.hits());
        }
        try (CountingHttpServer internal = CountingHttpServer.serving();
                CountingHttpServer allowed = CountingHttpServer.redirectingTo("http://127.0.0.1:" + internal.port() + "/x.jpg")) {
            ExternalImageSource source = check("http://93.184.216.40:" + allowed.port() + "/x.jpg");
            assertTrue(source.publicOnly());
            assertThrows(IOException.class, () -> read(source));
            assertEquals(1, allowed.hits());
            assertEquals(0, internal.hits());
            assertFalse(PublicHostPolicy.isPublicAddressRequired("93.184.216.40"));
        }
    }

    /**
     * The resolver of the content server is given a name service that answers with the loopback address when the connection is made, after
     * the check of the viewer saw a public address.
     *
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies refuse public only source that resolves to an internal address at connection time
     */
    @Test
    void checkExternalImageUrl_shouldRefusePublicOnlySourceThatResolvesToAnInternalAddressAtConnectionTime() throws Exception {
        install(publicOnlyResolver(simulatingPublicHosts(SystemDefaultDnsResolver.INSTANCE)));
        try (CountingHttpServer internal = CountingHttpServer.serving()) {
            ExternalImageSource source = check("http://93.184.216.42:" + internal.port() + "/x.jpg");
            assertTrue(source.publicOnly());
            assertThrows(IOException.class, () -> read(source));
            assertEquals(0, internal.hits());
        }
    }

    /**
     * Returns the public only resolver of the content server on top of the given name service; the content server creates it with the system
     * name service only, which cannot be made to answer with a public address for a test server.
     */
    private static DnsResolver publicOnlyResolver(DnsResolver delegate) throws ReflectiveOperationException {
        Class<?> type = Class.forName(PublicHostPolicy.class.getName() + "$PublicOnlyDnsResolver");
        Constructor<?> constructor = type.getDeclaredConstructor(DnsResolver.class);
        constructor.setAccessible(true);
        return (DnsResolver) constructor.newInstance(delegate);
    }
}
