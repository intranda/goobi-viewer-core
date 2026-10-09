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

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import de.unigoettingen.sub.commons.contentlib.servlet.rest.ImageResource;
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
     * @see UserAvatarResource#UserAvatarResource
     * @verifies not extend the content server image resource
     */
    @Test
    void userAvatarResource_shouldNotExtendTheContentServerImageResource() {
        assertFalse(ImageResource.class.isAssignableFrom(UserAvatarResource.class));
    }
}
