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
package io.goobi.viewer.api.rest.v1.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.IIIFUrlHandler;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v1 external image routes.
 *
 * <p>Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change. File urls are
 * allowed only within the public media folders, which are compared with the absolute viewer home; the test viewer home is a relative folder of
 * the source tree, so it is replaced by its absolute path. Requests are made from localhost, so full access for localhost is switched off. The
 * test configuration limits delivered images to 6x7 pixels, sets the image cache lifetime to 77 seconds and configures a maximum width for
 * unzoomed images.
 */
class ExternalImageCharacterizationTest extends AbstractRestApiTest {

    private static final String SMALL_IMAGE = "/full/!6,6/0/default.jpg";
    private static final String INFO = "/info.json";
    private static final String CACHE_NO_STORE = "no-store";

    private String viewerHome;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        viewerHome = Path.of(config.getViewerHome()).toAbsolutePath() + "/";
        Mockito.doReturn(viewerHome).when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see ExternalImageResource#getImage(String, String, String, String, String)
     * @verifies return image for file url in cms media folder
     */
    @Test
    void getImage_shouldReturnImageForFileUrlInCmsMediaFolder() {
        String url = new IIIFUrlHandler(urls).getIIIFImageUrl(cmsFileUrl(), null, "full", "!6,6", "0", "default", "jpg");
        try (Response response = get(url)) {
            assertEquals(200, response.getStatus());
            assertEquals("image/jpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("private, max-age=77", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(byte[].class).length > 0);
        }
    }

    /**
     * With a configured maximum width for unzoomed images, image information without a resolved record file offers no zoom.
     *
     * @see ExternalImageResource#getInfoAsJson()
     * @verifies return info without tiles for file url in cms media folder when unzoomed image width is limited
     */
    @Test
    void getInfoAsJson_shouldReturnInfoWithoutTilesForFileUrlInCmsMediaFolderWhenUnzoomedImageWidthIsLimited() {
        try (Response response = get(externalUrl(cmsFileUrl()) + INFO)) {
            assertEquals(200, response.getStatus());
            assertFalse(response.readEntity(String.class).contains("\"tiles\""));
        }
    }

    /**
     * Pins current behaviour: the redirect drops the image url and points to {@code /images/external/info.json} of the request host.
     *
     * @see ExternalImageResource#redirectToCanonicalImageInfo()
     * @verifies return 303 to info json without image url
     */
    @Test
    void redirectToCanonicalImageInfo_shouldReturn303ToInfoJsonWithoutImageUrl() {
        try (Response response = get(externalUrl(cmsFileUrl()))) {
            assertEquals(303, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals(getBaseUri().resolve("/images/external/info.json"), response.getLocation());
        }
    }

    /**
     * @see ExternalImageResource#getImage(String, String, String, String, String)
     * @verifies return 403 for file url of record image
     */
    @Test
    void getImage_shouldReturn403ForFileUrlOfRecordImage() throws Exception {
        String fileUrl = DataFileTools.getMediaFolder(MediaTestRecords.OPEN_PI).resolve(MediaTestRecords.NAME_TIF).toUri().toString();
        for (String suffix : new String[] { SMALL_IMAGE, INFO }) {
            try (Response response = get(externalUrl(fileUrl) + suffix)) {
                assertEquals(403, response.getStatus(), suffix);
                assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE), suffix);
                assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), suffix);
            }
        }
    }

    /**
     * Pins current behaviour: a static theme image of the own host passes the access stage and is fetched over http; the test server serves no
     * theme files, so the image request ends as not found and the information request as server error.
     *
     * @see ExternalImageResource#getImage(String, String, String, String, String)
     * @verifies fetch static theme image of own host
     */
    @Test
    void getImage_shouldFetchStaticThemeImageOfOwnHost() {
        String themeImage = getBaseUri().resolve("/resources/themes/" + DataManager.getInstance().getConfiguration().getTheme() + "/images/logo.png")
                .toString();
        try (Response response = get(externalUrl(themeImage) + SMALL_IMAGE)) {
            assertEquals(404, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(String.class).contains("Unable to find resource: " + themeImage));
        }
        try (Response response = get(externalUrl(themeImage) + INFO)) {
            assertEquals(500, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * Pins current behaviour: the list of allowed external image urls is not applied; a loopback url that is no static theme image is fetched as
     * well.
     *
     * @see ExternalImageResource#getImage(String, String, String, String, String)
     * @verifies fetch loopback url that is no static image
     */
    @Test
    void getImage_shouldFetchLoopbackUrlThatIsNoStaticImage() {
        String loopback = "http://127.0.0.1:" + getBaseUri().getPort() + "/fehlt.jpg";
        try (Response response = get(externalUrl(loopback) + SMALL_IMAGE)) {
            assertEquals(404, response.getStatus());
            assertTrue(response.readEntity(String.class).contains("Unable to find resource: " + loopback));
        }
    }

    private String cmsFileUrl() {
        Configuration config = DataManager.getInstance().getConfiguration();
        return Path.of(viewerHome, config.getCmsMediaFolder(), "mediatest.jpg").toUri().toString();
    }

    /**
     * Builds the external image base url of the given image url with the escaping the viewer uses.
     */
    private static String externalUrl(String imageUrl) {
        return "/images/external/" + StringTools.escapeCriticalUrlChracters(imageUrl, false);
    }

    private Response get(String path) {
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }
}
