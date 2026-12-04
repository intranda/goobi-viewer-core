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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.SecurityManager;
import io.goobi.viewer.model.security.user.UserToken;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v1 temporary media image routes.
 *
 * <p>Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change. The viewer home
 * is replaced by a temporary folder holding a copy of the synthetic CMS image as temporary upload. Administrators authenticate with a bearer token
 * of the superuser of the test database. The test configuration limits delivered images to 6x7 pixels, sets the image cache lifetime to 77
 * seconds and configures a maximum width for unzoomed images.
 */
class TempMediaImageCharacterizationTest extends AbstractRestApiTest {

    private static final String FOLDER = "upload";
    private static final String NAME = "bild.jpg";
    private static final String BASE_URL = "/temp/files/" + FOLDER + "/" + NAME;
    private static final String SMALL_IMAGE = "/full/!6,6/0/default.jpg";
    private static final String ADMIN_TOKEN = "mediatest-admin-token";
    private static final long ADMIN_USER_ID = 1L;

    @TempDir
    private Path viewerHome;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Path image = Path.of(config.getViewerHome(), config.getCmsMediaFolder(), "mediatest.jpg");
        Path uploadFolder = Files.createDirectories(viewerHome.resolve(config.getTempMediaFolder()).resolve(FOLDER));
        Files.copy(image, uploadFolder.resolve(NAME));
        Mockito.doReturn(viewerHome + "/").when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);

        UserToken token = new UserToken();
        token.setUser(DataManager.getInstance().getDao().getUser(ADMIN_USER_ID));
        token.setTokenHash(SecurityManager.hashToken(ADMIN_TOKEN));
        token.setDateCreated(LocalDateTime.now());
        token.setExpirationDate(LocalDateTime.now().plusHours(1));
        DataManager.getInstance().getDao().addUserToken(token);
    }

    /**
     * @see TempMediaImageResource#getImage(String, String, String, String, String)
     * @verifies return jpeg for administrator
     */
    @Test
    void getImage_shouldReturnJpegForAdministrator() {
        try (Response response = request(BASE_URL + SMALL_IMAGE).header("Authorization", "Bearer " + ADMIN_TOKEN).get()) {
            assertEquals(200, response.getStatus());
            assertEquals("image/jpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("private, max-age=77", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(byte[].class).length > 0);
        }
    }

    /**
     * @see TempMediaImageResource#getImage(String, String, String, String, String)
     * @verifies return 401 without administrator
     */
    @Test
    void getImage_shouldReturn401WithoutAdministrator() {
        try (Response response = request(BASE_URL + SMALL_IMAGE).get()) {
            assertEquals(401, response.getStatus());
            // The media file resolution answers errors of its routes with a fixed JSON message
            assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * With a configured maximum width for unzoomed images, image information of files that belong to no record still offers zoom: no record
     * license restricts them.
     *
     * @see TempMediaImageResource#getInfoAsJson()
     * @verifies return info with tiles for administrator when unzoomed image width is limited
     */
    @Test
    void getInfoAsJson_shouldReturnInfoWithTilesForAdministratorWhenUnzoomedImageWidthIsLimited() {
        try (Response response = request(BASE_URL + "/info.json").header("Authorization", "Bearer " + ADMIN_TOKEN).get()) {
            assertEquals(200, response.getStatus());
            assertTrue(response.readEntity(String.class).contains("\"tiles\""));
        }
    }

    private Invocation.Builder request(String path) {
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request();
    }
}
