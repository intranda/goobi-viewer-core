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
package io.goobi.viewer.api.rest.media;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.Test;

class MediaFileFilterRegistrationTest {

    private static AbstractBinder emptyBinder() {
        return new AbstractBinder() {

            @Override
            protected void configure() {
                // no bindings needed to list the registered classes
            }
        };
    }

    /**
     * @see io.goobi.viewer.api.rest.v1.Application
     * @see io.goobi.viewer.api.rest.v2.Application
     * @verifies contain media file resolution filter in v1 and v2
     */
    @Test
    void registration_shouldContainMediaFileResolutionFilterInV1AndV2() {
        ResourceConfig v1 = new io.goobi.viewer.api.rest.v1.Application(emptyBinder());
        ResourceConfig v2 = new io.goobi.viewer.api.rest.v2.Application(emptyBinder());
        assertTrue(v1.getClasses().contains(MediaFileResolutionFilter.class), "v1");
        assertTrue(v2.getClasses().contains(MediaFileResolutionFilter.class), "v2");
    }
}
