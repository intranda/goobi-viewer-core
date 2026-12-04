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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers.ExternalImageSource;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;

class ResolvedMediaFileTest {

    private static final URI URL = URI.create("https://93.184.216.34/x.jpg");

    /**
     * @see ResolvedMediaFile#externalSource()
     * @verifies keep sources public only unless they are explicitly unrestricted
     */
    @Test
    void externalSource_shouldKeepSourcesPublicOnlyUnlessTheyAreExplicitlyUnrestricted() {
        ResolvedMediaFile shortForm = new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE, List.of(), List.of(), URL, AccessPermission.granted(),
                RequiredPrivileges.of(), true);
        assertTrue(shortForm.externalSource().publicOnly());
        ResolvedMediaFile withMediaType = new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE, List.of(), List.of(), URL,
                AccessPermission.granted(), RequiredPrivileges.of(), true, null);
        assertTrue(withMediaType.externalSource().publicOnly());
        ResolvedMediaFile unrestricted = new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE, List.of(), List.of(), URL,
                AccessPermission.granted(), RequiredPrivileges.of(), true, null, true);
        ExternalImageSource source = unrestricted.externalSource();
        assertFalse(source.publicOnly());
        assertEquals(URL, source.uri());
        assertNull(new ResolvedMediaFile("PPN1", MediaFileKind.PAGE_IMAGE, List.of("1.tif"), List.of(Path.of("/data/1.tif")), null,
                AccessPermission.granted(), RequiredPrivileges.of(), true).externalSource());
    }

    /**
     * @see ResolvedMediaFile#requiredPath()
     * @verifies return first path
     */
    @Test
    void requiredPath_shouldReturnFirstPath() {
        ResolvedMediaFile resolved = new ResolvedMediaFile("PPN1", MediaFileKind.PAGE_IMAGE, List.of("1.tif", "2.tif"),
                List.of(Path.of("/data/1.tif"), Path.of("/data/2.tif")), null, AccessPermission.granted(), RequiredPrivileges.of(), true);
        assertEquals(Path.of("/data/1.tif"), resolved.requiredPath());
    }

    /**
     * @see ResolvedMediaFile#requiredPath()
     * @verifies throw when no path was resolved
     */
    @Test
    void requiredPath_shouldThrowWhenNoPathWasResolved() {
        ResolvedMediaFile external = new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE, List.of(), List.of(), URL,
                AccessPermission.granted(), RequiredPrivileges.of(), true);
        assertThrows(IllegalStateException.class, external::requiredPath);
    }
}
