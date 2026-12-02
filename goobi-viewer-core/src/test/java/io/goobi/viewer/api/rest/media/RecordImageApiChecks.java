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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrRequest;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.util.NamedList;
import org.junit.jupiter.api.Assumptions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfReader;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;

/**
 * Sends raw requests to the record image routes and checks the answers to the attack matrix, independent of the API version.
 *
 * <p>Requests are sent with {@link HttpClient}, so that the path reaches the server exactly as given: neither percent-encoded sequences nor
 * characters like <code>{</code> are interpreted or re-encoded by a client library.
 */
public final class RecordImageApiChecks {

    /** IIIF image request of a small image, which the test configuration allows without the zoom privilege for open records. */
    public static final String IMAGE = "/full/!6,6/0/default.jpg";
    /** IIIF image request of the largest image that the test configuration counts as unzoomed. */
    public static final String UNZOOMED_IMAGE = "/full/2,/0/default.jpg";
    public static final String INFO_JSON = "/info.json";
    public static final String INFO_XML = "/info.xml";
    public static final String GIF = "/full.gif";
    public static final String PDF = "/full.pdf";
    /** Image base url, which redirects to info.json. */
    public static final String ROOT = "";

    private static final Path DEFAULT_CONTENT_SERVER_CONFIG = Path.of("src/test/resources/config_contentServer.xml");

    /** Local layer named in the default configuration; its values take precedence over those of the default configuration. */
    private static final String LOCAL_CONTENT_SERVER_CONFIG = "src/test/resources/localConfig/config_contentServer.xml";

    private static final Set<String> VIEW_PRIVILEGES = Set.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);

    /** Open access record whose pages are born-digital pdf files. */
    private static final String BORN_DIGITAL_PI = "15920242";
    private static final String BORN_DIGITAL_PAGE = "01_portrait_wseeost.pdf";
    private static final Set<String> PAGE_PDF_PRIVILEGES = Set.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF);
    private static final Set<String> BORN_DIGITAL_PRIVILEGES =
            Set.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES);

    /** All operations of the record image routes. */
    public static final List<String> OPERATIONS = List.of(IMAGE, INFO_JSON, INFO_XML, GIF, PDF, ROOT);

    /**
     * Raw (percent-encoded as sent) file name segments that must be rejected with 400 or 404 on every operation of {@link MediaTestRecords#OPEN_PI}.
     */
    public static final List<String> ATTACK_NAMES = List.of(
            // traversal into another record, the configuration and the file system
            "..U002Fmediatest_restrictedU002Fseite%2001.jpg",
            "..%2Fmediatest_restricted%2Fseite%2001.jpg",
            "..%252Fmediatest_restricted%252Fseite%2001.jpg",
            "subU005C..U005C..U005Cx.tif",
            "..U002F..U002FetcU002Fhostname.gif",
            "..U002FconfigU002Fconfig_viewer.gif",
            "seite%2001.jpgU003Fx.jpg",
            "..%2F..%2Fetc%2Fhostname.gif",
            "..U00252Fmediatest_restrictedU00252Fseite%2001.jpg",
            "%2E%2E",
            "%2E",
            // scheme like names
            "x:U005Cseite%2001.jpg",
            "x:seite%2001.jpg",
            "file:%2F%2F%2Fetc%2Fhostname.gif",
            // Solr injection
            "a%22%20ORDER:1%20FILENAME:%22%5Cx.tif",
            "a%22%20*%20%22%5Cx.tif",
            "a%20*%20%5Cx.xml",
            "a%20%7B!terms%20f%3DPI_TOPSTRUCT%7Dmediatest_restricted%20%5Cx.xml",
            "a))%20OR%20(THUMBNAIL:*.jpg",
            "*.jpg",
            "seite*.jpg",
            // not listed in the index of this record
            "unbekannt_98.jpg",
            MediaTestRecords.NAME_ON_DISK_NOT_INDEXED,
            MediaTestRecords.NAME_SINGLE_PAGE);

    /** Raw file name segments without extension that would be query syntax if a name were concatenated into a Solr query. */
    public static final List<String> DOTLESS_QUERY_NAMES = List.of("a*", "*", "x%20OR%20PI_TOPSTRUCT:*", "*%20AND%20DOCSTRCT:*%20AND%20FILENAME:*",
            "seite*", "x%20OR%20FILENAME:*");

    /** Raw file name segments with several files, which only the pdf route accepts; all other operations must reject them. */
    public static final List<String> MULTI_FILE_NAMES = List.of("seite%2001.jpg$00000015.tif", "00000015.tif$anim_13.gif");

    /** Raw file name segments with several files that the pdf route must reject with 400 or 404. */
    public static final List<String> PDF_ATTACK_NAMES = List.of(
            "00000015.tif$..U002Fmediatest_restrictedU002Fseite%2001.jpg",
            "00000015.tif$unbekannt_98.jpg",
            "00000015.tif$",
            "$00000015.tif",
            "00000015.tif$x:seite%2001.jpg");

    /**
     * Query parameters the content server would read if they reached it; none of them may change the answer.
     */
    public static final String CONTENT_SERVER_QUERY = "?imageSource=file:%2F%2F%2Fetc&folder=%2Fetc&pdfSource=%2Fetc&altoSource=%2Fetc"
            + "&metsSource=%2Fetc&metsFile=file:%2F%2F%2Fetc%2Fpasswd&repository=%2Fetc&ignoreWatermark=true&watermarkText=x&watermarkId=y"
            + "&maxWidth=100000&maxHeight=100000&compression=1&disclose-content-location=true&ignoreCache=true&config=x&images=%2Fetc";

    /**
     * Answer of a raw request.
     *
     * @param status HTTP status
     * @param body response body
     * @param headers response headers
     */
    public record Answer(int status, byte[] body, HttpHeaders headers) {

        /**
         * Returns the body as UTF-8 text.
         *
         * @return the body
         */
        public String text() {
            return new String(body, StandardCharsets.UTF_8);
        }

        /**
         * Returns the first value of a header.
         *
         * @param name header name
         * @return the value; null if the header is missing
         */
        public String header(String name) {
            return headers.firstValue(name).orElse(null);
        }
    }

    private RecordImageApiChecks() {
    }

    /**
     * Encodes a file name the way the viewer encodes it in image urls.
     *
     * @param name file name
     * @return the encoded name, space as <code>+</code>
     */
    public static String encode(String name) {
        return URLEncoder.encode(name, StandardCharsets.UTF_8);
    }

    /**
     * Encodes a file name with the space as <code>%20</code>, as other clients do.
     *
     * @param name file name
     * @return the encoded name
     */
    public static String encodePercent(String name) {
        return encode(name).replace("+", "%20");
    }

    /**
     * Returns the raw path of an operation of a record image.
     *
     * @param pi record identifier
     * @param rawName file name segment as sent
     * @param operation one of {@link #OPERATIONS}
     * @return path starting with <code>/records/</code>
     */
    public static String path(String pi, String rawName, String operation) {
        return "/records/" + pi + "/files/images/" + rawName + operation;
    }

    /**
     * Sends a GET request without following redirects.
     *
     * @param baseUri base uri of the test container
     * @param rawPathAndQuery raw path, optionally with query
     * @return the answer
     * @throws IOException if the request fails
     * @throws InterruptedException if interrupted
     */
    public static Answer get(URI baseUri, String rawPathAndQuery) throws IOException, InterruptedException {
        String base = baseUri.toString().replaceAll("/+$", "");
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + rawPathAndQuery)).GET().build();
        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        return new Answer(response.statusCode(), response.body(), response.headers());
    }

    /**
     * Checks that every attack name is rejected with 400 or 404 on every operation, without disclosing paths.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertAttacksRejected(URI baseUri) throws IOException, InterruptedException {
        List<String> failures = new ArrayList<>();
        for (String name : ATTACK_NAMES) {
            for (String operation : OPERATIONS) {
                checkRejected(baseUri, path(MediaTestRecords.OPEN_PI, name, operation), failures);
            }
        }
        for (String name : MULTI_FILE_NAMES) {
            for (String operation : OPERATIONS) {
                if (!PDF.equals(operation)) {
                    checkRejected(baseUri, path(MediaTestRecords.OPEN_PI, name, operation), failures);
                }
            }
        }
        for (String name : PDF_ATTACK_NAMES) {
            checkRejected(baseUri, path(MediaTestRecords.OPEN_PI, name, PDF), failures);
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /**
     * Checks that names without extension that look like Solr queries are answered with 404 (400 if they violate the name rules) on every
     * operation of an open and a restricted record alike, so that they neither redirect to an indexed name nor reveal whether a query would
     * match: no answer carries a Location header, and the answers for both records are identical.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertDotlessQueriesNotFound(URI baseUri) throws IOException, InterruptedException {
        List<String> failures = new ArrayList<>();
        for (String name : DOTLESS_QUERY_NAMES) {
            for (String operation : OPERATIONS) {
                Answer open = null;
                for (String pi : List.of(MediaTestRecords.OPEN_PI, MediaTestRecords.RESTRICTED_PI)) {
                    String path = path(pi, name, operation);
                    Answer answer = get(baseUri, path);
                    // Names with a colon violate the name rules (400); all others are not found (404)
                    int expected = name.contains(":") ? 400 : 404;
                    if (answer.status() != expected || answer.header("Location") != null) {
                        failures.add(answer.status() + " " + path + " " + answer.header("Location"));
                    }
                    if (open == null) {
                        open = answer;
                    } else if (!Arrays.equals(open.body(), answer.body())) {
                        failures.add("body differs between open and restricted record: " + path);
                    }
                }
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /**
     * Checks that the page order 1 of {@link MediaTestRecords#OPEN_PI} is redirected to the URL-encoded indexed name of the first page on the
     * image and image information operations, and that an unknown page order is not found.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertPageOrderRedirected(URI baseUri) throws IOException, InterruptedException {
        for (String operation : List.of(IMAGE, INFO_JSON)) {
            Answer answer = get(baseUri, path(MediaTestRecords.OPEN_PI, "1", operation));
            assertEquals(302, answer.status(), operation);
            // The media file resolution redirects within the requested API; a redirect to the configured content API url would come from elsewhere
            assertTrue(answer.header("Location").startsWith(baseUri.toString().replaceAll("/+$", "") + "/records/"), answer.header("Location"));
            String location = URI.create(answer.header("Location")).getRawPath();
            assertTrue(location.endsWith(path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_SPACE), operation)), location);

            Answer unknown = get(baseUri, path(MediaTestRecords.OPEN_PI, "9999", operation));
            assertEquals(404, unknown.status(), operation);
            assertNull(unknown.header("Location"), operation);
            assertEquals("404 File not found", errorOf(unknown), operation);
        }
    }

    /**
     * Checks that the page order 1 of {@link MediaTestRecords#RESTRICTED_PI} is rejected with 403 and without the indexed name in a Location
     * header on the image, image information and pdf operations.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertPageOrderOfDeniedRecordRejected(URI baseUri) throws IOException, InterruptedException {
        for (String operation : List.of(IMAGE, INFO_JSON, PDF)) {
            Answer answer = get(baseUri, path(MediaTestRecords.RESTRICTED_PI, "1", operation));
            assertEquals(403, answer.status(), operation);
            assertNull(answer.header("Location"), operation);
            assertEquals("403 Access denied", errorOf(answer), operation);
            assertFalse(answer.text().contains(MediaTestRecords.RESTRICTED_PAGE_NAMES.get(0)), operation);
        }
    }

    /**
     * Checks that a request is rejected with 400 or 404 without disclosing paths, and records a failure otherwise.
     *
     * @param baseUri base uri of the test container
     * @param path raw path, optionally with query
     * @param failures list that receives a description of each failure
     * @throws IOException if the request fails
     * @throws InterruptedException if interrupted
     */
    public static void checkRejected(URI baseUri, String path, List<String> failures) throws IOException, InterruptedException {
        Answer answer = get(baseUri, path);
        if (answer.status() != 400 && answer.status() != 404) {
            failures.add(answer.status() + " " + path + ": " + StringUtils.abbreviate(answer.text(), 200));
        } else if (answer.text().contains("viewer/data") || answer.text().contains("Exception") || answer.header("Content-Location") != null) {
            failures.add("disclosure " + path + ": " + answer.text());
        }
    }

    /**
     * Checks that every page name of {@link MediaTestRecords#OPEN_PI} is delivered on every operation through the urls the viewer builds, and
     * that the <code>%20</code> form of the name delivers the same bytes.
     *
     * <p>Not checked here: {@link MediaTestRecords#NAME_FAKE_GIF}, whose JPEG content behind a gif name the content server cannot read; the
     * gif route is checked for gif files only; info.xml, for which the test application has no XML writer, is only checked to pass the
     * resolution.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertLegitimateNamesDelivered(URI baseUri) throws IOException, InterruptedException {
        List<String> failures = new ArrayList<>();
        for (String name : MediaTestRecords.OPEN_PAGE_NAMES) {
            if (MediaTestRecords.NAME_FAKE_GIF.equals(name)) {
                continue;
            }
            for (String operation : List.of(IMAGE, INFO_JSON, INFO_XML, PDF, ROOT)) {
                Answer viewerForm = get(baseUri, MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, name, operation));
                if (INFO_XML.equals(operation)) {
                    if (Set.of(400, 403, 404).contains(viewerForm.status())) {
                        failures.add(viewerForm.status() + " " + operation + " " + name);
                    }
                    continue;
                }
                int expected = ROOT.equals(operation) ? 303 : 200;
                if (viewerForm.status() != expected) {
                    failures.add(viewerForm.status() + " " + operation + " " + name);
                    continue;
                }
                if (!PDF.equals(operation) && !ROOT.equals(operation)) {
                    Answer percentForm = get(baseUri, path(MediaTestRecords.OPEN_PI, encodePercent(name), operation));
                    if (percentForm.status() != 200 || !Arrays.equals(viewerForm.body(), percentForm.body())) {
                        failures.add("%20 form " + percentForm.status() + " " + operation + " " + name);
                    }
                }
            }
        }
        Answer gif = get(baseUri, MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_GIF, GIF));
        if (gif.status() != 200) {
            failures.add(gif.status() + " " + GIF + " " + MediaTestRecords.NAME_GIF);
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /**
     * Returns the message of a JSON error body.
     *
     * @param answer answer with a JSON error body
     * @return status and message, e.g. <code>404 File not found</code>
     */
    public static String errorOf(Answer answer) {
        try {
            JsonNode body = new ObjectMapper().readTree(answer.text());
            return body.get("status").asInt() + " " + body.get("message").asText();
        } catch (JsonProcessingException e) {
            return "no JSON error body: " + answer.text();
        }
    }

    /**
     * Checks that content server query parameters do not change the answer of any operation.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertContentServerParametersIgnored(URI baseUri) throws IOException, InterruptedException {
        for (String[] request : List.of(new String[] { MediaTestRecords.NAME_TIF, IMAGE }, new String[] { MediaTestRecords.NAME_TIF, INFO_JSON },
                new String[] { MediaTestRecords.NAME_TIF, INFO_XML }, new String[] { MediaTestRecords.NAME_GIF, GIF },
                new String[] { MediaTestRecords.NAME_TIF, ROOT })) {
            String path = path(MediaTestRecords.OPEN_PI, encode(request[0]), request[1]);
            Answer plain = get(baseUri, path);
            Answer withParameters = get(baseUri, path + CONTENT_SERVER_QUERY);
            assertEquals(plain.status(), withParameters.status(), path);
            assertArrayEquals(plain.body(), withParameters.body(), path);
            assertEquals(plain.header("Location"), withParameters.header("Location") == null ? null
                    : withParameters.header("Location").replace(CONTENT_SERVER_QUERY, ""), path);
            assertFalse(withParameters.headers().map().containsKey("content-location"), path);
        }
        String imagePath = path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_TIF), IMAGE);
        Answer footer = get(baseUri, imagePath + "?footer=true");
        assertEquals(200, footer.status());
        assertArrayEquals(footer.body(), get(baseUri, imagePath + "?footer=true&watermarkText=x&watermarkId=y&ignoreWatermark=true").body());
        String pdfPath = path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_TIF), PDF);
        Answer pdf = get(baseUri, pdfPath + CONTENT_SERVER_QUERY);
        assertEquals(200, pdf.status());
        assertTrue(pdf.text().startsWith("%PDF"));
        assertFalse(pdf.headers().map().containsKey("content-location"));
    }

    /**
     * Checks that the content server draws the footer only on images requested with <code>footer=true</code>, whatever watermark parameters
     * the client sends. The content server configuration is switched to a footer for the duration of the check.
     *
     * @param baseUri base uri of the test container
     * @param tempDir folder for the footer configuration
     * @throws IOException if a request fails or the configuration cannot be written
     * @throws InterruptedException if interrupted
     */
    public static void assertFooterDrawnOnlyWhenRequested(URI baseUri, Path tempDir) throws IOException, InterruptedException {
        Path footerConfig = tempDir.resolve("config_imageFooter.xml");
        Files.writeString(footerConfig, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<watermarks>\n"
                + "  <watermark id=\"default\" width=\"500\" height=\"200\" color=\"FF0000\">\n"
                + "    <text id=\"1\" x=\"5\" y=\"30\" origin=\"left\" fontname=\"Arial\" fontsize=\"24\" fontcolor=\"00FF00\">footer</text>\n"
                + "  </watermark>\n</watermarks>\n", StandardCharsets.UTF_8);
        Path serverConfig = tempDir.resolve("config_contentServer.xml");
        Files.writeString(serverConfig, Files.readString(DEFAULT_CONTENT_SERVER_CONFIG, StandardCharsets.UTF_8)
                .replace("<watermark use=\"false\" scale=\"true\" convertColorSpace=\"false\" scaleToPercent=\"6\"",
                        "<watermark use=\"true\" scale=\"true\" convertColorSpace=\"false\" scaleToPercent=\"100\"")
                .replace("file:///opt/digiverso/viewer/config/config_imageFooter.xml", footerConfig.toUri().toString())
                .replace(LOCAL_CONTENT_SERVER_CONFIG, serverConfig.toString()), StandardCharsets.UTF_8);
        AbstractTest.install(serverConfig.toString(), footerConfig.toString());
        try {
            String imagePath = path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_TIF), IMAGE);
            Answer plain = get(baseUri, imagePath);
            Answer clientParameters = get(baseUri, imagePath + "?ignoreWatermark=false&watermarkText=x&watermarkId=default");
            Answer footer = get(baseUri, imagePath + "?footer=true");
            Answer footerSwitchedOff = get(baseUri, imagePath + "?footer=true&ignoreWatermark=true&watermarkText=x");
            assertEquals(200, plain.status());
            assertEquals(200, footer.status());
            assertArrayEquals(plain.body(), clientParameters.body());
            assertFalse(Arrays.equals(plain.body(), footer.body()));
            assertArrayEquals(footer.body(), footerSwitchedOff.body());
        } finally {
            AbstractTest.installContentServerConfiguration(DEFAULT_CONTENT_SERVER_CONFIG);
        }
    }

    /**
     * Checks the access decision of page range pdfs: a range with one restricted page is denied although its other page is granted, an unknown
     * page is not found and a traversal part is invalid.
     *
     * <p>The pages of the restricted record share one access condition; for the duration of the check, the restrictions of its licence type
     * count as expired for the second page only, which grants exactly that page.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     * @throws DAOException if the licence type cannot be loaded
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     */
    public static void assertPageRangeAccessDecided(URI baseUri)
            throws IOException, InterruptedException, DAOException, IndexUnreachableException, PresentationException {
        String grantedPage = MediaTestRecords.RESTRICTED_PAGE_NAMES.get(1);
        String restrictedPage = MediaTestRecords.RESTRICTED_PAGE_NAMES.get(2);
        SolrDocument page = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc("+" + SolrConstants.PI_TOPSTRUCT + ":" + MediaTestRecords.RESTRICTED_PI + " +" + SolrConstants.DOCTYPE + ":PAGE +"
                        + SolrConstants.FILENAME + ":\"" + grantedPage + "\"", List.of(SolrConstants.IDDOC));
        String query = SolrConstants.IDDOC + ":" + page.getFirstValue(SolrConstants.IDDOC);
        LicenseType licenseType = DataManager.getInstance().getLicenseTypeCache().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
        licenseType.getRestrictionsExpired().put(query, true);
        try {
            Answer granted = get(baseUri, path(MediaTestRecords.RESTRICTED_PI, encode(grantedPage), PDF));
            assertEquals(200, granted.status(), granted.text());
            assertEquals(1, pageCount(granted));

            Answer range = get(baseUri, path(MediaTestRecords.RESTRICTED_PI, encode(grantedPage) + "$" + encode(restrictedPage), PDF));
            assertEquals(403, range.status());
            assertEquals("403 Access denied", errorOf(range));
        } finally {
            licenseType.getRestrictionsExpired().remove(query);
        }

        Answer unknown = get(baseUri, path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_SPACE) + "$" + encode("unbekannt_98.jpg"), PDF));
        assertEquals(404, unknown.status());
        assertEquals("404 File not found", errorOf(unknown));
        Answer traversal = get(baseUri, path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_TIF) + "$..U002Fmediatest_restrictedU002F"
                + encode(MediaTestRecords.NAME_SPACE), PDF));
        assertEquals(400, traversal.status());
        assertEquals("400 Invalid request", errorOf(traversal));
    }

    /**
     * Checks that a page range pdf contains every requested page, for names with characters the content server would decode once more, through
     * the urls the viewer builds and their <code>%20</code> form.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertPageRangeContainsAllPages(URI baseUri) throws IOException, InterruptedException {
        List<String> names = List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_LEADING_SPACE, MediaTestRecords.NAME_COMMA,
                MediaTestRecords.NAME_PARENS, MediaTestRecords.NAME_UMLAUT, MediaTestRecords.NAME_APOS, MediaTestRecords.NAME_AT,
                MediaTestRecords.NAME_EQ, MediaTestRecords.NAME_BANG, MediaTestRecords.NAME_AMP, MediaTestRecords.NAME_PLUS,
                MediaTestRecords.NAME_DOTDOT, MediaTestRecords.NAME_TIF);
        for (boolean percentForm : new boolean[] { false, true }) {
            String raw = String.join("$", names.stream().map(name -> percentForm ? encodePercent(name) : encode(name)).toList());
            Answer answer = get(baseUri, path(MediaTestRecords.OPEN_PI, raw, PDF));
            assertEquals(200, answer.status(), raw);
            assertEquals(names.size(), pageCount(answer), raw);
        }
    }

    /**
     * Checks that page pdfs of a file with <code>+</code> in its name contain exactly this file, alone and in a page range, while files with
     * the names a second decoding of the name would produce lie in the same folder. A page requested twice in a range is delivered once.
     *
     * <p>The other files are created in the media folder of {@link MediaTestRecords#OPEN_PI} and deleted afterwards; the check is skipped if
     * the folder is not writable.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails or the files cannot be written
     * @throws InterruptedException if interrupted
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     */
    public static void assertPlusNamePagePdfDelivered(URI baseUri)
            throws IOException, InterruptedException, PresentationException, IndexUnreachableException {
        Path folder = DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        Assumptions.assumeTrue(Files.isWritable(folder), "media folder of the test record is not writable: " + folder);
        String baseName = MediaTestRecords.NAME_PLUS.replace('+', ' ').substring(0, MediaTestRecords.NAME_PLUS.length() - ".jpg".length());
        List<Path> lookalikes = List.of(folder.resolve(baseName + ".jpg"), folder.resolve(baseName + ".png"));
        BufferedImage plusImage = ImageIO.read(folder.resolve(MediaTestRecords.NAME_PLUS).toFile());
        String plusSize = plusImage.getWidth() + "x" + plusImage.getHeight();
        try {
            ImageIO.write(new BufferedImage(20, 60, BufferedImage.TYPE_INT_RGB), "jpg", lookalikes.get(0).toFile());
            ImageIO.write(new BufferedImage(30, 30, BufferedImage.TYPE_INT_RGB), "png", lookalikes.get(1).toFile());
            String plus = encode(MediaTestRecords.NAME_PLUS);
            String tif = encode(MediaTestRecords.NAME_TIF);
            Answer single = get(baseUri, path(MediaTestRecords.OPEN_PI, plus, PDF));
            assertEquals(200, single.status());
            assertEquals(List.of(plusSize), pageImageSizes(single));

            Answer range = get(baseUri, path(MediaTestRecords.OPEN_PI, plus + "$" + tif + "$" + plus, PDF));
            assertEquals(200, range.status());
            List<String> sizes = pageImageSizes(range);
            assertEquals(2, sizes.size());
            assertEquals(plusSize, sizes.get(0));
        } finally {
            for (Path lookalike : lookalikes) {
                Files.deleteIfExists(lookalike);
            }
        }
    }

    /**
     * Checks that each part of a page pdf is decided with the privileges of its file type: a pdf file requires
     * {@link IPrivilegeHolder#PRIV_VIEW_IMAGES} and {@link IPrivilegeHolder#PRIV_DOWNLOAD_BORN_DIGITAL_FILES}, an image requires
     * {@link IPrivilegeHolder#PRIV_VIEW_IMAGES} and {@link IPrivilegeHolder#PRIV_DOWNLOAD_PAGE_PDF}.
     *
     * <p>For the duration of the check, a licence type for the open access condition grants only one of these privilege sets to everyone,
     * and the licence type of the restricted record grants one or both sets; the open access condition is then no longer free.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     * @throws DAOException if a licence type cannot be stored
     */
    public static void assertPagePdfPartsDecidedByFileType(URI baseUri) throws IOException, InterruptedException, DAOException {
        String image = path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_TIF), PDF);
        String bornDigital = path(BORN_DIGITAL_PI, encode(BORN_DIGITAL_PAGE), PDF);
        assertEquals(200, get(baseUri, bornDigital).status());

        withOpenAccessPrivileges(BORN_DIGITAL_PRIVILEGES, () -> {
            assertEquals(200, get(baseUri, bornDigital).status());
            assertEquals(403, get(baseUri, image).status());
        });
        withOpenAccessPrivileges(Set.of(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES), () -> {
            // Born-digital download without image viewing
            assertEquals(403, get(baseUri, bornDigital).status());
        });
        withOpenAccessPrivileges(PAGE_PDF_PRIVILEGES, () -> {
            assertEquals(403, get(baseUri, bornDigital).status());
            assertEquals(200, get(baseUri, image).status());
        });

        // Range of an image page and the born-digital file of the restricted record
        String imagePart = encode(MediaTestRecords.RESTRICTED_PAGE_NAMES.get(2));
        String pdfPart = encode(MediaTestRecords.NAME_DOWNLOAD_RESOURCE);
        String range = path(MediaTestRecords.RESTRICTED_PI, imagePart + "$" + pdfPart, PDF);
        withRestrictedPrivileges(PAGE_PDF_PRIVILEGES, () -> {
            assertEquals(200, get(baseUri, path(MediaTestRecords.RESTRICTED_PI, imagePart, PDF)).status());
            assertEquals(403, get(baseUri, path(MediaTestRecords.RESTRICTED_PI, pdfPart, PDF)).status());
            assertEquals(403, get(baseUri, range).status());
        });
        withRestrictedPrivileges(BORN_DIGITAL_PRIVILEGES, () -> {
            assertEquals(403, get(baseUri, path(MediaTestRecords.RESTRICTED_PI, imagePart, PDF)).status());
            assertEquals(200, get(baseUri, path(MediaTestRecords.RESTRICTED_PI, pdfPart, PDF)).status());
            assertEquals(403, get(baseUri, range).status());
        });
        Set<String> both = new HashSet<>(PAGE_PDF_PRIVILEGES);
        both.add(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES);
        withRestrictedPrivileges(both, () -> assertEquals(200, get(baseUri, range).status()));
    }

    /**
     * Request check that runs while licence privileges are changed.
     */
    @FunctionalInterface
    private interface Check {

        void run() throws IOException, InterruptedException;
    }

    private static void withOpenAccessPrivileges(Set<String> privileges, Check check) throws IOException, InterruptedException, DAOException {
        LicenseType openAccess = new LicenseType(SolrConstants.OPEN_ACCESS_VALUE);
        openAccess.getPrivileges().addAll(privileges);
        DataManager.getInstance().getDao().addLicenseType(openAccess);
        try {
            check.run();
        } finally {
            DataManager.getInstance().getDao().deleteLicenseType(openAccess);
        }
    }

    private static void withRestrictedPrivileges(Set<String> privileges, Check check) throws IOException, InterruptedException, DAOException {
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
        Set<String> added = new HashSet<>(privileges);
        added.removeAll(licenseType.getPrivileges());
        licenseType.getPrivileges().addAll(added);
        DataManager.getInstance().getDao().updateLicenseType(licenseType);
        try {
            check.run();
        } finally {
            licenseType.getPrivileges().removeAll(added);
            DataManager.getInstance().getDao().updateLicenseType(licenseType);
        }
    }

    /**
     * Returns the sizes of the images of a pdf answer, page by page, as <code>widthxheight</code>.
     *
     * @param answer answer with a pdf body
     * @return the image sizes
     * @throws IOException if the body is no pdf
     */
    public static List<String> pageImageSizes(Answer answer) throws IOException {
        List<String> sizes = new ArrayList<>();
        PdfReader reader = new PdfReader(answer.body());
        try {
            for (int i = 1; i <= reader.getNumberOfPages(); i++) {
                PdfDictionary xObjects = reader.getPageN(i).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT);
                for (PdfName name : xObjects.getKeys()) {
                    PdfDictionary xObject = (PdfDictionary) PdfReader.getPdfObject(xObjects.get(name));
                    if (PdfName.IMAGE.equals(xObject.getAsName(PdfName.SUBTYPE))) {
                        sizes.add(xObject.getAsNumber(PdfName.WIDTH).intValue() + "x" + xObject.getAsNumber(PdfName.HEIGHT).intValue());
                    }
                }
            }
        } finally {
            reader.close();
        }
        return sizes;
    }

    /**
     * Returns the number of pages of a pdf answer.
     *
     * @param answer answer with a pdf body
     * @return the page count
     * @throws IOException if the body is no pdf
     */
    public static int pageCount(Answer answer) throws IOException {
        PdfReader reader = new PdfReader(answer.body());
        try {
            return reader.getNumberOfPages();
        } finally {
            reader.close();
        }
    }

    /**
     * Grants the view privileges, but not the zoom privilege, to everyone for records with the access condition of
     * {@link MediaTestRecords#RESTRICTED_PI}.
     *
     * @throws DAOException if the license type cannot be loaded or saved
     */
    public static void grantViewWithoutZoom() throws DAOException {
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
        licenseType.getPrivileges().addAll(VIEW_PRIVILEGES);
        DataManager.getInstance().getDao().updateLicenseType(licenseType);
    }

    /**
     * Removes the privileges granted by {@link #grantViewWithoutZoom()}.
     *
     * @throws DAOException if the license type cannot be loaded or saved
     */
    public static void revokeViewWithoutZoom() throws DAOException {
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
        licenseType.getPrivileges().removeAll(VIEW_PRIVILEGES);
        DataManager.getInstance().getDao().updateLicenseType(licenseType);
    }

    /**
     * Counts the requests sent through the wrapped Solr client.
     */
    public static final class CountingSolrClient extends SolrClient {

        private static final long serialVersionUID = 1L;

        private final transient SolrClient delegate;
        private final AtomicInteger requestCount = new AtomicInteger();

        /**
         * Creates a new CountingSolrClient instance.
         *
         * @param delegate client that executes the requests
         */
        public CountingSolrClient(SolrClient delegate) {
            this.delegate = delegate;
        }

        @Override
        public NamedList<Object> request(SolrRequest<?> request, String collection) throws SolrServerException, IOException {
            requestCount.incrementAndGet();
            return delegate.request(request, collection);
        }

        /**
         * Returns the number of requests sent so far and resets the counter.
         *
         * @return number of requests
         */
        public int takeRequestCount() {
            return requestCount.getAndSet(0);
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }

    /**
     * Copies the watermark text that the pdf request filter sets as request property into the response header {@link #HEADER}; the content
     * server renders the text into the page images, where it cannot be read back.
     */
    public static class WatermarkTextHeaderFilter implements ContainerResponseFilter {

        /** Response header with the watermark text passed to the content server. */
        public static final String HEADER = "X-Test-Watermark-Text";

        @Override
        public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
            Object text = requestContext.getProperty("param:watermarkText");
            if (text != null) {
                responseContext.getHeaders().add(HEADER, text.toString());
            }
        }
    }
}
