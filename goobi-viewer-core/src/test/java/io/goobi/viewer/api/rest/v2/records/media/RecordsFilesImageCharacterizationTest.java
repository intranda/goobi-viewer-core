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
package io.goobi.viewer.api.rest.v2.records.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.fasterxml.jackson.databind.JsonNode;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.PdfHandler;
import io.goobi.viewer.model.viewer.PhysicalElement;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v2 record image routes for the synthetic media test records.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index and their files in the data repository
 * named by the index. Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change.
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off; otherwise every access condition would be granted. The test
 * configuration limits delivered images to 6x7 pixels and sets the image cache lifetime to 77 seconds.
 */
class RecordsFilesImageCharacterizationTest extends AbstractRestApiTest {

    private static final String SMALL_IMAGE = "/full/!6,6/0/default.jpg";
    private static final String VIEWER_IMAGE = "/full/!400,400/0/default.jpg";
    private static final String INFO = "/info.json";
    private static final String PDF = "/full.pdf";
    private static final String GIF = "/full.gif";

    /** File name that no page of the mediatest records has. */
    private static final String NAME_NOT_INDEXED = "unbekannt_98.jpg";

    private static final String CACHE_IMAGE = "private, max-age=77";
    private static final String CACHE_INFO = "private, no-cache";
    private static final String CACHE_NO_STORE = "no-store";

    private static final String CONFIGURED_API_URL = "https://viewer.goobi.io/api/v2";
    /** The page order redirect of image information requests points to the v1 API. */
    private static final String CONFIGURED_V1_API_URL = "https://viewer.goobi.io/api/v1";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies return 200 with jpeg and image cache header for open record
     */
    @Test
    void getImage_shouldReturn200WithJpegAndImageCacheHeaderForOpenRecord() {
        for (String name : List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_TIF)) {
            try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, name, SMALL_IMAGE))) {
                assertEquals(200, response.getStatus(), name);
                assertEquals("image/jpeg", response.getMediaType().toString(), name);
                assertEquals(CACHE_IMAGE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), name);
                assertTrue(response.readEntity(byte[].class).length > 0, name);
            }
        }
    }

    /**
     * Pins current behaviour: the test configuration limits delivered images to 6x7 pixels, so the size the viewer requests is rejected.
     *
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies return 400 for viewer image size above configured maximum image size
     */
    @Test
    void getImage_shouldReturn400ForViewerImageSizeAboveConfiguredMaximumImageSize() {
        for (String name : List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_TIF)) {
            try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, name, VIEWER_IMAGE))) {
                assertEquals(400, response.getStatus(), name);
                assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), name);
            }
        }
    }

    /**
     * @see RecordsFilesImageResource#getInfoAsJson()
     * @verifies return sizes and tiles for open record
     */
    @Test
    void getInfoAsJson_shouldReturnSizesAndTilesForOpenRecord() throws IOException {
        try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_TIF, INFO))) {
            assertEquals(200, response.getStatus());
            assertEquals(CACHE_INFO, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            JsonNode info = mapper.readTree(response.readEntity(String.class));
            assertTrue(info.has("width"));
            assertTrue(info.has("height"));
            assertTrue(info.has("sizes"));
            assertTrue(info.has("tiles"));
            assertFalse(info.toString().contains("AuthProbeService2"));
        }
    }

    /**
     * Pins current behaviour: the viewer encodes the space as '+'; the access check sees the literal '+', finds no page and treats the open
     * image as restricted, while the content server decodes the '+' and finds the file.
     *
     * @see RecordsFilesImageResource#getInfoAsJson()
     * @verifies return info without tiles and with auth services for space in file name of open record
     */
    @Test
    void getInfoAsJson_shouldReturnInfoWithoutTilesAndWithAuthServicesForSpaceInFileNameOfOpenRecord() throws IOException {
        try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE, INFO))) {
            assertEquals(200, response.getStatus());
            assertEquals(CACHE_INFO, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            JsonNode info = mapper.readTree(response.readEntity(String.class));
            assertTrue(info.has("width"));
            assertTrue(info.has("height"));
            assertFalse(info.has("tiles"));
            assertTrue(info.toString().contains("AuthProbeService2"));
        }
    }

    /**
     * @see RecordsFilesImageResource#getInfoAsJson()
     * @verifies return 200 with auth services for restricted record
     */
    @Test
    void getInfoAsJson_shouldReturn200WithAuthServicesForRestrictedRecord() throws IOException {
        try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE, INFO))) {
            assertEquals(200, response.getStatus());
            assertEquals(CACHE_INFO, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            JsonNode info = mapper.readTree(response.readEntity(String.class));
            assertTrue(info.get("service").toString().contains("AuthProbeService2"));
        }
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getImage_shouldReturn403ForRestrictedRecord() {
        for (String suffix : List.of(SMALL_IMAGE, VIEWER_IMAGE)) {
            try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE, suffix))) {
                assertEquals(403, response.getStatus(), suffix);
                assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), suffix);
            }
        }
    }

    /**
     * @see RecordsFilesImageResource#getGif()
     * @verifies return gif bytes for gif file
     */
    @Test
    void getGif_shouldReturnGifBytesForGifFile() {
        try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_GIF, GIF))) {
            assertEquals(200, response.getStatus());
            assertEquals("image/gif", response.getMediaType().toString());
            assertEquals(CACHE_IMAGE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(startsWith(response.readEntity(byte[].class), "GIF8"));
        }
    }

    /**
     * @see RecordsFilesImageResource#getPdf()
     * @verifies return pdf for single page
     */
    @Test
    void getPdf_shouldReturnPdfForSinglePage() {
        try (Response response = get(pdfUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_TIF))) {
            assertEquals(200, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"mediatest_open_00000015.pdf\"", response.getHeaderString("Content-Disposition"));
            assertTrue(startsWith(response.readEntity(byte[].class), "%PDF"));
        }
    }

    /**
     * Pins current behaviour: the access check sees the literal '+' of the viewer url, finds no page and denies the open image.
     *
     * @see RecordsFilesImageResource#getPdf()
     * @verifies return 403 for space in file name of open record
     */
    @Test
    void getPdf_shouldReturn403ForSpaceInFileNameOfOpenRecord() {
        try (Response response = get(pdfUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE))) {
            assertEquals(403, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * @see RecordsFilesImageResource#getPdf()
     * @verifies return pdf for page range
     */
    @Test
    void getPdf_shouldReturnPdfForPageRange() {
        try (Response response = get(pdfUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_COMMA, MediaTestRecords.NAME_AT,
                MediaTestRecords.NAME_TIF))) {
            assertEquals(200, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(startsWith(response.readEntity(byte[].class), "%PDF"));
        }
    }

    /**
     * @see RecordsFilesImageResource#redirectToCanonicalImageInfo()
     * @verifies return 303 to info json
     */
    @Test
    void redirectToCanonicalImageInfo_shouldReturn303ToInfoJson() {
        for (String name : List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_TIF)) {
            String baseUrl = MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, name, "");
            try (Response response = get(baseUrl)) {
                assertEquals(303, response.getStatus(), name);
                assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), name);
                assertEquals(CONFIGURED_API_URL + baseUrl + INFO, response.getLocation().toString(), name);
            }
        }
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies redirect 302 when page order given
     */
    @Test
    void getImage_shouldRedirect302WhenPageOrderGiven() {
        int order = MediaTestRecords.OPEN_PAGE_NAMES.indexOf(MediaTestRecords.NAME_TIF) + 1;
        String url = "/records/" + MediaTestRecords.OPEN_PI + "/files/images/" + order + SMALL_IMAGE;
        try (Response response = get(url)) {
            assertEquals(302, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals(getBaseUri().resolve(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_TIF, SMALL_IMAGE)),
                    response.getLocation());
        }
    }

    /**
     * Pins current behaviour: the redirect url is built with the unencoded file name, which is not a valid URI; the redirect is dropped and
     * the page order number is looked up as file name.
     *
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies return 404 when page order resolves to file name with space
     */
    @Test
    void getImage_shouldReturn404WhenPageOrderResolvesToFileNameWithSpace() {
        try (Response response = get("/records/" + MediaTestRecords.OPEN_PI + "/files/images/1/full/max/0/default.jpg")) {
            assertEquals(404, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * Pins current behaviour: the redirect of a v2 request points to the v1 API and encodes the space as %20, unlike the urls the viewer
     * builds ('+').
     *
     * @see RecordsFilesImageResource#getInfoAsJson()
     * @verifies redirect 302 to v1 url with percent encoded file name when page order given
     */
    @Test
    void getInfoAsJson_shouldRedirect302ToV1UrlWithPercentEncodedFileNameWhenPageOrderGiven() {
        try (Response response = get("/records/" + MediaTestRecords.OPEN_PI + "/files/images/1" + INFO)) {
            assertEquals(302, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals(CONFIGURED_V1_API_URL + "/records/" + MediaTestRecords.OPEN_PI + "/files/images/seite%2001.jpg" + INFO,
                    response.getLocation().toString());
        }
    }

    /**
     * Pins current behaviour: a file name unknown to the index is reported as access denied instead of not found.
     *
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies return 403 for file name not in index of open record
     */
    @Test
    void getImage_shouldReturn403ForFileNameNotInIndexOfOpenRecord() {
        try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, NAME_NOT_INDEXED, SMALL_IMAGE))) {
            assertEquals(403, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * Pins current behaviour: the image information is not access checked, so an unknown file name ends as not found while the image
     * request reports access denied.
     *
     * @see RecordsFilesImageResource#getInfoAsJson()
     * @verifies return 404 for file name not in index of open record
     */
    @Test
    void getInfoAsJson_shouldReturn404ForFileNameNotInIndexOfOpenRecord() {
        try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, NAME_NOT_INDEXED, INFO))) {
            assertEquals(404, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * Pins current behaviour: the content server falls back to a file with the same base name and another extension.
     *
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies deliver file on disk for indexed name with other extension
     */
    @Test
    void getImage_shouldDeliverFileOnDiskForIndexedNameWithOtherExtension() {
        try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.FALLBACK_PI, MediaTestRecords.NAME_FALLBACK_INDEXED, SMALL_IMAGE))) {
            assertEquals(200, response.getStatus());
            assertTrue(response.getHeaderString("Content-Location").endsWith("/" + MediaTestRecords.NAME_FALLBACK_DISK));
        }
    }

    /**
     * Pins current behaviour: the id and the redirect target encode the comma twice ({@code a%252Cb_03.jpg}), unlike the urls the viewer builds
     * ({@code a%2Cb_03.jpg}).
     *
     * @see RecordsFilesImageResource#getInfoAsJson()
     * @verifies use double encoded comma in id and redirect target
     */
    @Test
    void getInfoAsJson_shouldUseDoubleEncodedCommaInIdAndRedirectTarget() throws IOException {
        String baseUrl = MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_COMMA, "");
        String doubleEncoded = CONFIGURED_API_URL + "/records/" + MediaTestRecords.OPEN_PI + "/files/images/a%252Cb_03.jpg";
        try (Response response = get(baseUrl + INFO)) {
            assertEquals(200, response.getStatus());
            JsonNode info = mapper.readTree(response.readEntity(String.class));
            assertEquals(doubleEncoded, info.get("id").asText());
        }
        try (Response response = get(baseUrl)) {
            assertEquals(303, response.getStatus());
            assertEquals(doubleEncoded + INFO, response.getLocation().toString());
        }
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies return 404 for indexed file missing on disk
     */
    @Test
    void getImage_shouldReturn404ForIndexedFileMissingOnDisk() {
        for (String suffix : List.of(SMALL_IMAGE, INFO)) {
            try (Response response = get(MediaTestRecords.imageUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_MISSING_ON_DISK, suffix))) {
                assertEquals(404, response.getStatus(), suffix);
                assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), suffix);
            }
        }
    }

    /**
     * @see RecordsFilesImageResource#getInfoAsJson()
     * @verifies use indexed name in id
     */
    @Test
    void getInfoAsJson_shouldUseIndexedNameInId() throws IOException {
        for (String[] record : List.of(new String[] { MediaTestRecords.FALLBACK_PI, MediaTestRecords.NAME_FALLBACK_INDEXED },
                new String[] { MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE })) {
            String baseUrl = MediaTestRecords.imageUrl(record[0], record[1], "");
            try (Response response = get(baseUrl + INFO)) {
                assertEquals(200, response.getStatus(), record[1]);
                JsonNode info = mapper.readTree(response.readEntity(String.class));
                assertEquals(CONFIGURED_API_URL + baseUrl, info.get("id").asText(), record[1]);
            }
            try (Response response = get(baseUrl)) {
                assertEquals(CONFIGURED_API_URL + baseUrl + INFO, response.getLocation().toString(), record[1]);
            }
        }
    }

    private Response get(String url) {
        URI uri = URI.create(url);
        WebTarget target = target(uri.getRawPath());
        if (uri.getRawQuery() != null) {
            for (String param : uri.getRawQuery().split("&")) {
                String[] keyValue = param.split("=", 2);
                target = target.queryParam(keyValue[0], keyValue[1]);
            }
        }
        return target.property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }

    /**
     * Builds the pdf url of the given pages the way the viewer builds it.
     */
    private String pdfUrl(String pi, String... names) {
        PhysicalElement[] pages = Arrays.stream(names).map(name -> {
            PhysicalElement page = Mockito.mock(PhysicalElement.class);
            Mockito.when(page.getPi()).thenReturn(pi);
            Mockito.when(page.getFileName()).thenReturn(name);
            return page;
        }).toArray(PhysicalElement[]::new);
        return new PdfHandler(null, urls).getPdfUrl(null, pages);
    }

    private static boolean startsWith(byte[] body, String prefix) {
        byte[] expected = prefix.getBytes(StandardCharsets.US_ASCII);
        return body.length >= expected.length && Arrays.equals(Arrays.copyOf(body, expected.length), expected);
    }
}
