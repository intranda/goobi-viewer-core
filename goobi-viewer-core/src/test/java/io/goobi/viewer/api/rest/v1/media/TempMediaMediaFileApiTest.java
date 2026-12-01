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

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.CmsMediaApiChecks;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.SecurityManager;
import io.goobi.viewer.model.security.user.UserToken;

/**
 * Checks the v1 temporary media image routes against the media file resolution.
 *
 * <p>The viewer home is replaced by a temporary folder holding copies of the synthetic CMS images as temporary uploads. Administrators
 * authenticate with a bearer token of the superuser of the test database.
 */
class TempMediaMediaFileApiTest extends AbstractRestApiTest {

    private static final String BASE_URL = "/temp/files/upload/";
    private static final String ADMIN_TOKEN = "tempmedia-admin-token";
    private static final long ADMIN_USER_ID = 1L;

    @TempDir
    private Path viewerHome;

    private UserToken token;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Path cmsFolder = Path.of(config.getViewerHome(), config.getCmsMediaFolder());
        Path uploadFolder = Files.createDirectories(viewerHome.resolve(config.getTempMediaFolder()).resolve("upload"));
        Files.copy(cmsFolder.resolve("mediatest.jpg"), uploadFolder.resolve("bild.jpg"));
        Files.copy(cmsFolder.resolve("mediatest.gif"), uploadFolder.resolve("animiert.gif"));
        Files.copy(cmsFolder.resolve("mediatest.jpg"), uploadFolder.resolve("jpeg-als-gif.gif"));
        Mockito.doReturn(viewerHome + "/").when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);

        token = new UserToken();
        token.setUser(DataManager.getInstance().getDao().getUser(ADMIN_USER_ID));
        token.setTokenHash(SecurityManager.hashToken(ADMIN_TOKEN));
        token.setDateCreated(LocalDateTime.now());
        token.setExpirationDate(LocalDateTime.now().plusHours(1));
        token = DataManager.getInstance().getDao().addUserToken(token);
    }

    @AfterEach
    @Override
    public void tearDown() throws Exception {
        DataManager.getInstance().getDao().deleteUserToken(token);
        super.tearDown();
    }

    /**
     * @see TempMediaImageResource#getImage(String, String, String, String, String)
     * @verifies reject attack names for administrators and answer others with 401
     */
    @Test
    void getImage_shouldRejectAttackNamesForAdministratorsAndAnswerOthersWith401() throws Exception {
        List<String> paths = new ArrayList<>();
        for (String name : CmsMediaApiChecks.IMAGE_ATTACK_NAMES) {
            paths.add(BASE_URL + name);
        }
        paths.add("/temp/files/..%2F..%2Fetc/hostname.gif");
        paths.add("/temp/files/..U002F..U002Fetc/hostname.gif");
        paths.add("/temp/files/%2E%2E/" + "bild.jpg");
        List<String> failures = new ArrayList<>();
        for (String path : paths) {
            for (String operation : RecordImageApiChecks.OPERATIONS) {
                HttpResponse<String> admin = get(path + operation, true);
                if (admin.statusCode() != 400 && admin.statusCode() != 404 || admin.body().contains(viewerHome.toString())) {
                    failures.add("admin " + admin.statusCode() + " " + path + operation + ": " + admin.body());
                }
                HttpResponse<String> anonymous = get(path + operation, false);
                if (anonymous.statusCode() != 401) {
                    failures.add("anonymous " + anonymous.statusCode() + " " + path + operation);
                }
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
        assertEquals(200, get(BASE_URL + "bild.jpg" + RecordImageApiChecks.IMAGE, true).statusCode());
        assertEquals(401, get(BASE_URL + "bild.jpg" + RecordImageApiChecks.IMAGE, false).statusCode());
    }

    /**
     * @see TempMediaImageResource#getGif()
     * @verifies return 404 for jpeg and gif bytes for gif
     */
    @Test
    void getGif_shouldReturn404ForJpegAndGifBytesForGif() throws Exception {
        HttpResponse<String> gif = get(BASE_URL + "animiert.gif" + RecordImageApiChecks.GIF, true);
        assertEquals(200, gif.statusCode());
        assertTrue(gif.body().startsWith("GIF8"));
        assertEquals(404, get(BASE_URL + "bild.jpg" + RecordImageApiChecks.GIF, true).statusCode());
        assertEquals(404, get(BASE_URL + "jpeg-als-gif.gif" + RecordImageApiChecks.GIF, true).statusCode());
    }

    private HttpResponse<String> get(String rawPath, boolean admin) throws IOException, InterruptedException {
        String base = getBaseUri().toString().replaceAll("/+$", "");
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + rawPath)).GET();
        if (admin) {
            request.header("Authorization", "Bearer " + ADMIN_TOKEN);
        }
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.ISO_8859_1));
    }
}
