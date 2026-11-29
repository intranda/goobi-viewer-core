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
package io.goobi.viewer.api.rest.v2.cms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.controller.DataManager;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v2 CMS media file routes for the synthetic CMS media files in the test CMS media folder.
 *
 * <p>Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change. CMS media has no
 * access conditions, so there is no denied request apart from the PDF conversion. The test configuration limits delivered images to 6x7 pixels,
 * sets the image cache lifetime to 77 seconds and configures a maximum width for unzoomed images.
 */
class CMSMediaCharacterizationTest extends AbstractRestApiTest {

    private static final String CACHE_IMAGE = "private, max-age=77";
    private static final String CACHE_NO_STORE = "no-store";
    private static final String NAME_JPEG = "mediatest.jpg";
    private static final String NAME_GIF = "mediatest.gif";
    private static final String NAME_PDF = "mediatest.pdf";
    private static final String NAME_MISSING = "fehlt.jpg";
    private static final String FILES = "/cms/media/files/";

    /**
     * Checks that the synthetic fixtures exist in the configured CMS media folder.
     *
     * @see CMSMediaImageResource3#getImage(String, String, String, String, String)
     * @verifies find fixtures in configured cms media folder
     */
    @Test
    void getImage_shouldFindFixturesInConfiguredCmsMediaFolder() {
        Path folder = Path.of(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder());
        for (String name : new String[] { NAME_JPEG, NAME_GIF, NAME_PDF }) {
            assertTrue(Files.isRegularFile(folder.resolve(name)), name);
        }
    }

    /**
     * @see CMSMediaImageResource3#getImage(String, String, String, String, String)
     * @verifies return jpeg with image cache header
     */
    @Test
    void getImage_shouldReturnJpegWithImageCacheHeader() {
        try (Response response = get(FILES + NAME_JPEG + "/full/!6,6/0/default.jpg")) {
            assertEquals(200, response.getStatus());
            assertEquals("image/jpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_IMAGE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(startsWith(response.readEntity(byte[].class), "\u00ff\u00d8"));
        }
    }

    /**
     * @see CMSMediaImageResource3#getImage(String, String, String, String, String)
     * @verifies return 404 for missing file
     */
    @Test
    void getImage_shouldReturn404ForMissingFile() {
        try (Response response = get(FILES + NAME_MISSING + "/full/!6,6/0/default.jpg")) {
            assertEquals(404, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * @see CMSMediaImageResource3#getGif()
     * @verifies return gif bytes for gif file
     */
    @Test
    void getGif_shouldReturnGifBytesForGifFile() {
        try (Response response = get(FILES + NAME_GIF + "/full.gif")) {
            assertEquals(200, response.getStatus());
            assertEquals("image/gif", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_IMAGE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(startsWith(response.readEntity(byte[].class), "GIF8"));
        }
    }

    /**
     * Pins current behaviour: CMS media has no record for the PDF access check, so the PDF conversion is always denied.
     *
     * @see CMSMediaImageResource3#getPdf()
     * @verifies return 403 for cms image
     */
    @Test
    void getPdf_shouldReturn403ForCmsImage() {
        try (Response response = get(FILES + NAME_JPEG + "/full.pdf")) {
            assertEquals(403, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * Pins current behaviour: the redirect target is built from the request url, not from the configured API url.
     *
     * @see CMSMediaImageResource3#redirectToCanonicalImageInfo()
     * @verifies return 303 to info json of request url
     */
    @Test
    void redirectToCanonicalImageInfo_shouldReturn303ToInfoJsonOfRequestUrl() {
        try (Response response = get(FILES + NAME_JPEG)) {
            assertEquals(303, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals(getBaseUri().resolve(FILES + NAME_JPEG + "/info.json"), response.getLocation());
        }
    }

    /**
     * With a configured maximum width for unzoomed images, image information without a resolved record file offers no zoom.
     *
     * @see CMSMediaImageResource3#getInfoAsJson()
     * @verifies return info without tiles when unzoomed image width is limited
     */
    @Test
    void getInfoAsJson_shouldReturnInfoWithoutTilesWhenUnzoomedImageWidthIsLimited() {
        assertTrue(DataManager.getInstance().getConfiguration().getUnzoomedImageAccessMaxWidth() > 0);
        try (Response response = get(FILES + NAME_JPEG + "/info.json")) {
            assertEquals(200, response.getStatus());
            assertFalse(response.readEntity(String.class).contains("\"tiles\""));
        }
    }

    /**
     * @see CMSMediaResource#getPDFMediaItemContent(String, jakarta.servlet.http.HttpServletResponse)
     * @verifies return pdf file
     */
    @Test
    void getPDFMediaItemContent_shouldReturnPdfFile() {
        try (Response response = get(FILES + NAME_PDF)) {
            assertEquals(200, response.getStatus());
            assertEquals("application/pdf", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("private, no-cache", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(startsWith(response.readEntity(byte[].class), "%PDF"));
        }
    }

    /**
     * @see CMSMediaResource#getPDFMediaItemContent(String, jakarta.servlet.http.HttpServletResponse)
     * @verifies return 404 for missing file
     */
    @Test
    void getPDFMediaItemContent_shouldReturn404ForMissingFile() {
        try (Response response = get(FILES + "fehlt.pdf")) {
            assertEquals(404, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    private Response get(String path) {
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }

    private static boolean startsWith(byte[] body, String prefix) {
        byte[] expected = prefix.getBytes(StandardCharsets.ISO_8859_1);
        return body.length >= expected.length && Arrays.equals(Arrays.copyOf(body, expected.length), expected);
    }
}
