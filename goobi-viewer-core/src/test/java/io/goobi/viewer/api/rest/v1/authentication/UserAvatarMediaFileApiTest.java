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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;

/**
 * Checks the v1 user avatar image routes against the media file resolution.
 *
 * <p>The viewer home is replaced by a temporary folder holding a copy of the synthetic CMS image as avatar of user 2, and a symbolic link as
 * avatar of user 4 that points to the CMS image outside the avatar folder.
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
        Mockito.doReturn(viewerHome + "/").when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see UserAvatarResource#getImage(String, String, String, String, String)
     * @verifies deliver avatar of user and answer other users and links outside the avatar folder with 404
     */
    @Test
    void getImage_shouldDeliverAvatarOfUserAndAnswerOtherUsersAndLinksOutsideTheAvatarFolderWith404() throws Exception {
        for (String operation : List.of(RecordImageApiChecks.IMAGE, RecordImageApiChecks.INFO_JSON)) {
            assertEquals(200, RecordImageApiChecks.get(getBaseUri(), "/users/2/avatar" + operation).status(), operation);
            for (String user : List.of("3", "4")) {
                assertEquals(404, RecordImageApiChecks.get(getBaseUri(), "/users/" + user + "/avatar" + operation).status(), user + operation);
            }
            // User ids that are no positive numbers are rejected before any file is looked up
            for (String user : List.of("..%2F2", "2%2F..%2F..%2Fetc", "-2", "2.jpg")) {
                int status = RecordImageApiChecks.get(getBaseUri(), "/users/" + user + "/avatar" + operation).status();
                assertTrue(status == 400 || status == 404, status + " " + user + operation);
            }
        }
    }
}
