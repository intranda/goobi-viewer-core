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
package io.goobi.viewer.api.rest.v1;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.media.MediaFileResolutionFilter;
import io.goobi.viewer.api.rest.media.MediaFileRoutes;
import io.goobi.viewer.api.rest.media.MediaFileRoutes.Route;

/**
 * Requests every v1 route bound to the media file resolution with file names that cannot be resolved, see
 * {@link MediaFileRoutes#checkUnresolvableNames(java.net.URI, List, List)}.
 */
class MediaFileRouteRejectionApiTest extends AbstractRestApiTest {

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies reject unresolvable name
     */
    @Test
    void allBoundRoutes_shouldRejectUnresolvableName() throws Exception {
        List<Route> checked = new ArrayList<>();
        List<Route> routes = MediaFileRoutes.collect("v1", MediaFileRoutes.V1_PACKAGE);
        List<String> problems = MediaFileRoutes.checkUnresolvableNames(getBaseUri(), routes, checked);
        assertTrue(checked.size() > 30, "Too few bound routes found: " + checked.size());
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }
}
