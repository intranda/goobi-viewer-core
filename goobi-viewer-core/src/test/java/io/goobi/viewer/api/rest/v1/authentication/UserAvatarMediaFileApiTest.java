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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;

/**
 * Checks the v1 user avatar image routes against the media file resolution.
 *
 * <p>The viewer home is replaced by a temporary folder holding a copy of the synthetic CMS image as avatar of user 2, and a symbolic link as
 * avatar of user 4 that points to the CMS image outside the avatar folder, and a copy of the synthetic CMS gif as avatar of user 5.
 */
class UserAvatarMediaFileApiTest extends AbstractRestApiTest {

    @TempDir
    private Path viewerHome;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Path image = Path.of(config.getViewerHome(), config.getCmsMediaFolder(), "mediatest.jpg").toAbsolutePath();
        Path avatarFolder = Files.createDirectories(viewerHome.resolve(config.getUserAvatarFolder()));
        Files.copy(image, avatarFolder.resolve("user_2.jpg"));
        Files.createSymbolicLink(avatarFolder.resolve("user_4.jpg"), image);
        Files.copy(image.resolveSibling("mediatest.gif"), avatarFolder.resolve("user_5.gif"));
        Mockito.doReturn(viewerHome + "/").when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see UserAvatarResource#getImage(String, String, String, String, String)
     * @verifies deliver avatar of user and answer other users and links outside the avatar folder with 404
     */
    @Test
    void getImage_shouldDeliverAvatarOfUserAndAnswerOtherUsersAndLinksOutsideTheAvatarFolderWith404() throws Exception {
        assertEquals(200, RecordImageApiChecks.get(getBaseUri(), "/users/2/avatar" + RecordImageApiChecks.IMAGE).status());
        assertEquals(200, RecordImageApiChecks.get(getBaseUri(), "/users/2/avatar" + RecordImageApiChecks.INFO_JSON).status());
        assertEquals(303, RecordImageApiChecks.get(getBaseUri(), "/users/2/avatar" + RecordImageApiChecks.ROOT).status());
        List<String> failures = new ArrayList<>();
        for (String operation : RecordImageApiChecks.OPERATIONS) {
            for (String user : List.of("3", "4")) {
                Answer answer = RecordImageApiChecks.get(getBaseUri(), "/users/" + user + "/avatar" + operation);
                if (answer.status() != 404) {
                    failures.add(answer.status() + " user " + user + operation);
                }
            }
            // User ids that are no positive numbers are rejected before any file is looked up
            for (String user : List.of("..%2F2", "2%2F..%2F..%2Fetc", "-2", "2.jpg")) {
                RecordImageApiChecks.checkRejected(getBaseUri(), "/users/" + user + "/avatar" + operation, failures);
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /**
     * @see UserAvatarResource#getGif()
     * @verifies return 404 for avatar that is no gif
     */
    @Test
    void getGif_shouldReturn404ForAvatarThatIsNoGif() throws Exception {
        assertEquals(404, RecordImageApiChecks.get(getBaseUri(), "/users/2/avatar" + RecordImageApiChecks.GIF).status());
        Answer gif = RecordImageApiChecks.get(getBaseUri(), "/users/5/avatar" + RecordImageApiChecks.GIF);
        assertEquals(200, gif.status());
        assertEquals("GIF8", new String(gif.body(), 0, 4, StandardCharsets.ISO_8859_1));
    }

    /**
     * @see UserAvatarResource#getUserAvatarFile(Long)
     * @verifies choose the file the avatar routes deliver
     */
    @Test
    void getUserAvatarFile_shouldChooseTheFileTheAvatarRoutesDeliver() throws Exception {
        Path avatarFolder = UserAvatarResource.getUserAvatarFolder();
        Path image = avatarFolder.resolve("user_2.jpg");
        Files.createDirectories(avatarFolder.resolve("user_9"));
        Files.copy(image, avatarFolder.resolve("user_9.png"));
        Files.copy(image, avatarFolder.resolve("user_9.jpg"));
        Path expected = MediaFileResolver.locateAvatarFile(avatarFolder, "9").orElseThrow();
        assertEquals("user_9.jpg", expected.getFileName().toString());
        for (int i = 0; i < 3; i++) {
            assertEquals(expected, UserAvatarResource.getUserAvatarFile(9L).orElseThrow());
        }
        assertEquals(200, RecordImageApiChecks.get(getBaseUri(), "/users/9/avatar" + RecordImageApiChecks.INFO_JSON).status());
    }
}
