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

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.media.ExternalImageApiChecks;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;

/**
 * Checks the v1 external image routes against the media file resolution: urls that may not be fetched are rejected before anything is fetched,
 * and the urls the viewer builds are delivered.
 */
class ExternalImageMediaFileApiTest extends AbstractRestApiTest {

    /**
     * @see ExternalImageResource#getImage(String, String, String, String, String)
     * @verifies reject urls that may not be fetched with 400 or 403 on every operation without fetching them
     */
    @Test
    void getImage_shouldRejectUrlsThatMayNotBeFetchedWith400Or403OnEveryOperationWithoutFetchingThem() throws Exception {
        ExternalImageApiChecks.assertForbiddenUrlsRejected(getBaseUri());
    }

    /**
     * @see ExternalImageResource#getInfoAsJson()
     * @verifies return info with tiles when unzoomed image width is limited
     */
    @Test
    void getInfoAsJson_shouldReturnInfoWithTilesWhenUnzoomedImageWidthIsLimited() throws Exception {
        ExternalImageApiChecks.assertViewerUrlsDelivered(getBaseUri(), urls);
    }

    /**
     * @see ExternalImageResource#getImage(String, String, String, String, String)
     * @verifies take the own host from the configuration and not from the request
     */
    @Test
    void getImage_shouldTakeTheOwnHostFromTheConfigurationAndNotFromTheRequest() throws Exception {
        ExternalImageApiChecks.assertOwnHostNotTakenFromRequest(getBaseUri());
    }

    /**
     * @see ExternalImageResource#getImage(String, String, String, String, String)
     * @verifies answer an allowed host that redirects to an internal address with 404
     */
    @Test
    void getImage_shouldAnswerAnAllowedHostThatRedirectsToAnInternalAddressWith404() throws Exception {
        ExternalImageApiChecks.assertRefusedSourceAnswersNotFound(getBaseUri());
    }
}
