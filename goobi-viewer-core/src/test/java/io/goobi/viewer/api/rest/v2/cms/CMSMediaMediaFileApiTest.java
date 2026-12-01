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

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.media.CmsMediaApiChecks;
import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;

/**
 * Checks the v2 CMS media image and file routes against the media file resolution, for the synthetic files in the test CMS media folder.
 */
class CMSMediaMediaFileApiTest extends AbstractRestApiTest {

    /**
     * @see CMSMediaImageResource3#getImage(String, String, String, String, String)
     * @verifies reject attack names with 400 or 404 on every operation
     */
    @Test
    void getImage_shouldRejectAttackNamesWith400Or404OnEveryOperation() throws Exception {
        CmsMediaApiChecks.assertImageAttacksRejected(getBaseUri());
    }

    /**
     * @see CMSMediaImageResource3#getGif()
     * @verifies return 404 for jpeg and gif bytes for gif
     */
    @Test
    void getGif_shouldReturn404ForJpegAndGifBytesForGif() throws Exception {
        CmsMediaApiChecks.assertGifOnlyForGifFiles(getBaseUri());
    }

    /**
     * @see CMSMediaResource#getPDFMediaItemContent(jakarta.ws.rs.container.ContainerRequestContext, jakarta.servlet.http.HttpServletResponse)
     * @verifies reject traversal on every file route and keep content type and sandbox headers
     */
    @Test
    void getPDFMediaItemContent_shouldRejectTraversalOnEveryFileRouteAndKeepContentTypeAndSandboxHeaders() throws Exception {
        CmsMediaApiChecks.assertFileRoutesConfined(getBaseUri());
    }
}
