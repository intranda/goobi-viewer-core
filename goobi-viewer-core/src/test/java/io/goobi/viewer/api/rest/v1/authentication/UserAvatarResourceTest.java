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

import static io.goobi.viewer.api.rest.v1.ApiUrls.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;

/**
 * @author florian
 *
 */
class UserAvatarResourceTest extends AbstractRestApiTest {

    /**
     * @verifies return 404 for missing avatar
     * @see UserAvatarResource#getMediaFileUrl(Long)
     */
    @Test
    void getMediaFileUrl_shouldReturn404ForMissingAvatar() {
        String url = urls.path(USERS_USER_AVATAR_IMAGE).params(1l).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(404, response.getStatus(), "Should return status 404");
        }
    }

    /**
     * Checks that the avatar resource offers no upload method.
     *
     * @see UserAvatarResource
     */
    @Test
    void post_shouldReturn405() {
        String url = urls.path(USERS_USER_AVATAR_IMAGE).params(1l).build();
        try (Response response = target(url)
                .request()
                .post(Entity.entity("x", MediaType.MULTIPART_FORM_DATA))) {
            assertEquals(405, response.getStatus());
        }
    }

    /**
     * @see UserAvatarResource#getAvatarFilePath(String, Long)
     * @verifies return path with canonical extension for image file name
     */
    @Test
    void getAvatarFilePath_shouldReturnPathWithCanonicalExtensionForImageFileName() {
        Path path = UserAvatarResource.getAvatarFilePath("Avatar.JPEG", 7L);
        assertEquals("user_7." + ImageFileFormat.JPG.getFileExtension(), path.getFileName().toString());
        assertEquals(UserAvatarResource.getUserAvatarFolder(), path.getParent());
    }

    /**
     * @see UserAvatarResource#getAvatarFilePath(String, Long)
     * @verifies throw IllegalArgumentException for non image extension
     */
    @Test
    void getAvatarFilePath_shouldThrowIllegalArgumentExceptionForNonImageExtension() {
        assertThrows(IllegalArgumentException.class, () -> UserAvatarResource.getAvatarFilePath("a.jsp", 7L));
        assertThrows(IllegalArgumentException.class, () -> UserAvatarResource.getAvatarFilePath("noextension", 7L));
        assertThrows(IllegalArgumentException.class, () -> UserAvatarResource.getAvatarFilePath(null, 7L));
    }

    /**
     * @see UserAvatarResource#getAvatarFilePath(String, Long)
     * @verifies throw IllegalArgumentException for supported non avatar format
     */
    @Test
    void getAvatarFilePath_shouldThrowIllegalArgumentExceptionForSupportedNonAvatarFormat() {
        assertThrows(IllegalArgumentException.class, () -> UserAvatarResource.getAvatarFilePath("a.pdf", 7L));
        assertThrows(IllegalArgumentException.class, () -> UserAvatarResource.getAvatarFilePath("a.gif", 7L));
    }

    /**
     * @see UserAvatarResource#UserAvatarResource
     * @verifies not extend the content server image resource
     */
    @Test
    void userAvatarResource_shouldNotExtendTheContentServerImageResource() {
        assertEquals(Object.class, UserAvatarResource.class.getSuperclass());
    }
}
