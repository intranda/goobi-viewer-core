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
package io.goobi.viewer.api.rest.v1.authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v1 user avatar image routes.
 *
 * <p>Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change. Avatars have no
 * access conditions. The viewer home is replaced by a temporary folder holding a copy of the synthetic CMS image as avatar of user 2. The test
 * configuration limits delivered images to 6x7 pixels, sets the image cache lifetime to 77 seconds and configures a maximum width for unzoomed
 * images.
 */
class UserAvatarCharacterizationTest extends AbstractRestApiTest {

    private static final String SMALL_IMAGE = "/full/!6,6/0/default.jpg";
    private static final String AVATAR_URL = "/users/2/avatar";
    private static final String NO_AVATAR_URL = "/users/3/avatar";

    @TempDir
    private Path viewerHome;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Path image = Path.of(config.getViewerHome(), config.getCmsMediaFolder(), "mediatest.jpg");
        Path avatarFolder = Files.createDirectories(viewerHome.resolve(config.getUserAvatarFolder()));
        Files.copy(image, avatarFolder.resolve("user_2.jpg"));
        Mockito.doReturn(viewerHome + "/").when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see UserAvatarResource#getImage(String, String, String, String, String)
     * @verifies return jpeg for user with avatar
     */
    @Test
    void getImage_shouldReturnJpegForUserWithAvatar() {
        try (Response response = get(AVATAR_URL + SMALL_IMAGE)) {
            assertEquals(200, response.getStatus());
            assertEquals("image/jpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("private, max-age=77", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(byte[].class).length > 0);
        }
    }

    /**
     * @see UserAvatarResource#getImage(String, String, String, String, String)
     * @verifies return 404 for user without avatar
     */
    @Test
    void getImage_shouldReturn404ForUserWithoutAvatar() {
        try (Response response = get(NO_AVATAR_URL + SMALL_IMAGE)) {
            assertEquals(404, response.getStatus());
            assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * With a configured maximum width for unzoomed images, image information without a resolved record file offers no zoom.
     *
     * @see UserAvatarResource#getInfoAsJson()
     * @verifies return info without tiles when unzoomed image width is limited
     */
    @Test
    void getInfoAsJson_shouldReturnInfoWithoutTilesWhenUnzoomedImageWidthIsLimited() {
        try (Response response = get(AVATAR_URL + "/info.json")) {
            assertEquals(200, response.getStatus());
            assertFalse(response.readEntity(String.class).contains("\"tiles\""));
        }
    }

    private Response get(String path) {
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }
}
