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
 * <p>File urls are allowed only for files in the CMS media folder; the test viewer home is a relative folder of the source tree, so it is
 * replaced by its absolute path. Requests are made from localhost, so full access for localhost is switched off. The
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
     * With a configured maximum width for unzoomed images, image information of an external image offers zoom, since no record license
     * applies to it.
     *
     * @see ExternalImageResource#getInfoAsJson()
     * @verifies return info with tiles when unzoomed image width is limited
     */
    @Test
    void getInfoAsJson_shouldReturnInfoWithTilesWhenUnzoomedImageWidthIsLimited() {
        try (Response response = get(externalUrl(cmsFileUrl()) + INFO)) {
            assertEquals(200, response.getStatus());
            assertTrue(response.readEntity(String.class).contains("\"tiles\""));
        }
    }

    /**
     * @see ExternalImageResource#redirectToCanonicalImageInfo()
     * @verifies redirect to info json with status 303
     */
    @Test
    void redirectToCanonicalImageInfo_shouldRedirectToInfoJsonWithStatus303() {
        try (Response response = get(externalUrl(cmsFileUrl()))) {
            assertEquals(303, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals(getBaseUri().resolve(externalUrl(cmsFileUrl()) + INFO), response.getLocation());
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
     * A static theme image of the own host passes the check and is fetched over http; the test server serves no theme files, so the image
     * request ends as not found and the information request as server error, both without disclosing the url.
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
            assertFalse(response.readEntity(String.class).contains(themeImage));
        }
        try (Response response = get(externalUrl(themeImage) + INFO)) {
            assertEquals(500, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * @see ExternalImageResource#getImage(String, String, String, String, String)
     * @verifies return 403 for loopback url that is no static image
     */
    @Test
    void getImage_shouldReturn403ForLoopbackUrlThatIsNoStaticImage() {
        String loopback = "http://127.0.0.1:" + getBaseUri().getPort() + "/fehlt.jpg";
        try (Response response = get(externalUrl(loopback) + SMALL_IMAGE)) {
            assertEquals(403, response.getStatus());
            assertFalse(response.readEntity(String.class).contains(loopback));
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
