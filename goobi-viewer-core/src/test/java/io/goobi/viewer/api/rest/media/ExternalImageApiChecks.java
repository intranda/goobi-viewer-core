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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.http.config.RegistryBuilder;
import org.apache.http.conn.DnsResolver;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;

import de.unigoettingen.sub.commons.util.PublicHostPolicy;
import de.unigoettingen.sub.commons.util.StreamUtils;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.IIIFUrlHandler;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.IndexUnreachableException;

/**
 * Checks of the external image routes against the media file resolution, shared by the API versions. The routes of both versions have the same
 * paths below the API url.
 */
public final class ExternalImageApiChecks {

    /** Path of the external image routes below the API url. */
    public static final String EXTERNAL = "/images/external/";

    private static final String PUBLIC_LITERAL = "93.184.216.43";

    private static final List<String> OPERATIONS =
            List.of(RecordImageApiChecks.IMAGE, RecordImageApiChecks.INFO_JSON, RecordImageApiChecks.INFO_XML);

    private ExternalImageApiChecks() {
    }

    /**
     * Escapes an image url the way the viewer does in external image urls, with characters that are not allowed in a path segment
     * percent-encoded.
     *
     * @param url image url
     * @return the path segment
     */
    public static String escape(String url) {
        return StringTools.escapeCriticalUrlChracters(url, false).replace(" ", "%20").replace("[", "%5B").replace("]", "%5D");
    }

    private static Path cmsMediaFile(String name) {
        return CmsMediaApiChecks.cmsMediaFolder().resolve(name).toAbsolutePath();
    }

    /**
     * Checks that urls the endpoint may not fetch are rejected with 400 or 403 on every operation, without disclosure, and that a server on
     * the loopback address is never contacted.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     * @throws PresentationException if the record folder cannot be determined
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public static void assertForbiddenUrlsRejected(URI baseUri)
            throws IOException, InterruptedException, PresentationException, IndexUnreachableException {
        Configuration config = DataManager.getInstance().getConfiguration();
        // Rejected because of its folder, whether the file exists or not
        Path tempFile = Paths.get(config.getViewerHome(), config.getTempMediaFolder(), "upload", "mediatest.jpg").toAbsolutePath();
        String recordFile = DataFileTools.getMediaFolder(MediaTestRecords.OPEN_PI).resolve(MediaTestRecords.NAME_TIF).toAbsolutePath().toUri()
                .toString();
        try (CountingHttpServer internal = CountingHttpServer.serving()) {
            String port = String.valueOf(internal.port());
            String own = baseUri.toString().replaceAll("/+$", "");
            List<String> forbidden = List.of(
                    escape("http://127.0.0.1:" + port + "/x.jpg"),
                    escape("http://localhost:" + port + "/x.jpg"),
                    escape("http://[::1]:" + port + "/x.jpg"),
                    "http:U002FU002F10.0.0.1U002Fx.jpg",
                    escape("http://169.254.169.254/latest/meta-data/x.jpg"),
                    escape("http://192.168.0.1/x.jpg"),
                    escape(own + "/records/" + MediaTestRecords.OPEN_PI + "/files/images/" + MediaTestRecords.NAME_TIF + "/full/max/0/default.jpg"),
                    escape(own + "/resources/themes/x/images/../../../records/x.jpg"),
                    escape(config.getViewerBaseUrl() + "api/v1/records/" + MediaTestRecords.OPEN_PI + "/files/images/" + MediaTestRecords.NAME_TIF
                            + "/full/max/0/default.jpg"),
                    escape(recordFile),
                    escape("file:///etc/hostname"),
                    escape(tempFile.toUri().toString()),
                    escape(cmsMediaFile("..").resolve("cmsMediaFolder_value").resolve("mediatest.jpg").toUri().toString()),
                    escape("ftp://127.0.0.1:" + port + "/x.jpg"),
                    escape("jar:file:///etc/x.jar!/x.jpg"));
            List<String> invalid = List.of(
                    "http:U0025U002FU002F127.0.0.1:" + port + "U002Fx.jpg",
                    "http:U00252FU00252F127.0.0.1:" + port + "U00252Fx.jpg",
                    "http:%252F%252F127.0.0.1:" + port + "%252Fx.jpg",
                    "http:U002FU002F127.0.0.1:" + port + "U002Fx%2500.jpg");
            List<String> failures = new ArrayList<>();
            for (String name : forbidden) {
                for (String operation : OPERATIONS) {
                    check(baseUri, EXTERNAL + name + operation, 403, failures);
                }
            }
            for (String name : invalid) {
                for (String operation : OPERATIONS) {
                    check(baseUri, EXTERNAL + name + operation, 400, failures);
                }
            }
            assertTrue(failures.isEmpty(), String.join("\n", failures));
            assertEquals(0, internal.hits());
        }
    }

    /**
     * Checks that the own instance is taken from the configuration, not from the Host header: a request whose Host header names another
     * server is rejected for a theme image url of that server, which is not fetched.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     */
    public static void assertOwnHostNotTakenFromRequest(URI baseUri) throws IOException {
        try (CountingHttpServer other = CountingHttpServer.serving()) {
            String otherHost = "127.0.0.1:" + other.port();
            String themeImage = "http://" + otherHost + "/resources/themes/" + DataManager.getInstance().getConfiguration().getTheme()
                    + "/images/x.jpg";
            String path = EXTERNAL + escape(themeImage) + RecordImageApiChecks.IMAGE;
            try (Socket socket = new Socket(baseUri.getHost(), baseUri.getPort())) {
                OutputStream out = socket.getOutputStream();
                out.write(("GET " + path + " HTTP/1.1\r\nHost: " + otherHost + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
                assertTrue(response.startsWith("HTTP/1.1 403"), StringUtils.abbreviate(response, 300));
            }
            assertEquals(0, other.hits());
        }
    }

    /**
     * Checks that an allowed public host whose answer redirects to the loopback address, and one that refuses the connection, are answered with
     * 404 and Cache-Control no-store on the image and both information documents, without disclosure, and that the internal server is never
     * contacted, although the host of the allowed url is not registered with the content server.
     *
     * <p>The public address literal is connected to the loopback address by a resolver installed in the connection pool of the content server
     * for the duration of the check.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     * @throws ReflectiveOperationException if the connection pool of the content server cannot be replaced
     */
    public static void assertRefusedSourceAnswersNotFound(URI baseUri)
            throws IOException, InterruptedException, ReflectiveOperationException {
        Field poolField = StreamUtils.class.getDeclaredField("connectionManager");
        poolField.setAccessible(true);
        Object original = poolField.get(null);
        DnsResolver resolver = host -> PUBLIC_LITERAL.equals(host)
                ? new InetAddress[] { InetAddress.getByAddress(host, new byte[] { 127, 0, 0, 1 }) }
                : PublicHostPolicy.DNS_RESOLVER.resolve(host);
        PoolingHttpClientConnectionManager pool = new PoolingHttpClientConnectionManager(
                RegistryBuilder.<ConnectionSocketFactory> create().register("http", PlainConnectionSocketFactory.getSocketFactory()).build(), null,
                resolver);
        poolField.set(null, pool);
        try (CountingHttpServer internal = CountingHttpServer.serving();
                CountingHttpServer allowed = CountingHttpServer.redirectingTo("http://127.0.0.1:" + internal.port() + "/x.jpg")) {
            String name = escape("http://" + PUBLIC_LITERAL + ":" + allowed.port() + "/x.jpg");
            List<String> failures = new ArrayList<>();
            for (String operation : OPERATIONS) {
                check(baseUri, EXTERNAL + name + operation, 404, failures);
                String noStore = RecordImageApiChecks.get(baseUri, EXTERNAL + name + operation).header("Cache-Control");
                if (noStore == null || !noStore.contains("no-store")) {
                    failures.add("cacheable " + operation + ": " + noStore);
                }
            }
            assertTrue(failures.isEmpty(), String.join("\n", failures));
            assertTrue(allowed.hits() > 0);
            assertEquals(0, internal.hits());
            // The delivery restricts its own fetches; no host is registered with the content server
            assertFalse(PublicHostPolicy.isPublicAddressRequired(PUBLIC_LITERAL));
            int closedPort;
            try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                closedPort = socket.getLocalPort();
            }
            String refused = escape("http://" + PUBLIC_LITERAL + ":" + closedPort + "/x.jpg");
            for (String operation : OPERATIONS) {
                check(baseUri, EXTERNAL + refused + operation, 404, failures);
            }
            assertTrue(failures.isEmpty(), String.join("\n", failures));
        } finally {
            poolField.set(null, original);
            pool.close();
        }
    }

    private static void check(URI baseUri, String path, int status, List<String> failures) throws IOException, InterruptedException {
        Answer answer = RecordImageApiChecks.get(baseUri, path);
        if (answer.status() != status) {
            failures.add(answer.status() + " " + path + ": " + StringUtils.abbreviate(answer.text(), 200));
        } else if (answer.text().contains("viewer/data") || answer.text().contains("Exception") || answer.text().contains("127.0.0.1")
                || answer.header("Content-Location") != null) {
            failures.add("disclosure " + path + ": " + answer.text());
        }
    }

    /**
     * Checks that the image urls the viewer builds for a CMS media file are delivered: the image, its information with tiles although a maximum
     * width for unzoomed images is configured, and the redirect to the information. The gif route does not exist for external images.
     *
     * @param baseUri base uri of the test container
     * @param urls url manager of the API version
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertViewerUrlsDelivered(URI baseUri, AbstractApiUrlManager urls) throws IOException, InterruptedException {
        assertTrue(DataManager.getInstance().getConfiguration().getUnzoomedImageAccessMaxWidth() > 0);
        String fileUrl = cmsMediaFile("mediatest.jpg").toUri().toString();
        String imageUrl = new IIIFUrlHandler(urls).getIIIFImageUrl(fileUrl, null, "full", "!6,6", "0", "default", "jpg");
        assertTrue(imageUrl.contains(EXTERNAL), imageUrl);
        String path = imageUrl.substring(imageUrl.indexOf(EXTERNAL));
        Answer image = RecordImageApiChecks.get(baseUri, path);
        assertEquals(200, image.status(), path);
        assertEquals("image/jpeg", image.header("Content-Type"));

        String base = path.substring(0, path.indexOf('/', EXTERNAL.length()));
        Answer info = RecordImageApiChecks.get(baseUri, base + RecordImageApiChecks.INFO_JSON);
        assertEquals(200, info.status(), info.text());
        assertTrue(info.text().contains("\"tiles\""), info.text());
        assertTrue(info.text().contains(base), info.text());

        Answer root = RecordImageApiChecks.get(baseUri, base);
        assertEquals(303, root.status());
        assertTrue(root.header("Location").endsWith(base + RecordImageApiChecks.INFO_JSON), root.header("Location"));

        assertEquals(404, RecordImageApiChecks.get(baseUri, base + RecordImageApiChecks.GIF).status());
        assertEquals(404, RecordImageApiChecks.get(baseUri, EXTERNAL + escape(cmsMediaFile("mediatest.gif").toUri().toString())
                + RecordImageApiChecks.GIF).status());
    }
}
