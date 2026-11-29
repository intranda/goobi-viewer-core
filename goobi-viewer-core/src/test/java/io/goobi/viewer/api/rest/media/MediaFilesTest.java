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

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import jakarta.ws.rs.container.ContainerRequestContext;

class MediaFilesTest {

    /**
     * @see MediaFiles#require(ContainerRequestContext)
     * @verifies return resolved file
     */
    @Test
    void require_shouldReturnResolvedFile() {
        ResolvedMediaFile resolved = new ResolvedMediaFile("PPN1", MediaFileKind.PAGE_IMAGE, List.of("1.jpg"), List.of(), null,
                AccessPermission.granted(), RequiredPrivileges.of(), true);
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        when(ctx.getProperty(MediaFiles.PROPERTY)).thenReturn(resolved);
        assertSame(resolved, MediaFiles.require(ctx));
    }

    /**
     * @see MediaFiles#require(ContainerRequestContext)
     * @verifies throw when not resolved
     */
    @Test
    void require_shouldThrowWhenNotResolved() {
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        assertThrows(IllegalStateException.class, () -> MediaFiles.require(ctx));
        when(ctx.getProperty(MediaFiles.PROPERTY)).thenReturn("not a resolved file");
        assertThrows(IllegalStateException.class, () -> MediaFiles.require(ctx));
    }

    private static ResolvedMediaFile denied() {
        return new ResolvedMediaFile("PPN1", MediaFileKind.PAGE_IMAGE, List.of("1.jpg"), List.of(), null, AccessPermission.denied(),
                RequiredPrivileges.of(), true);
    }

    /**
     * @see MediaFiles#require(ContainerRequestContext)
     * @verifies throw when not granted
     */
    @Test
    void require_shouldThrowWhenNotGranted() {
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        when(ctx.getProperty(MediaFiles.PROPERTY)).thenReturn(denied());
        assertThrows(IllegalStateException.class, () -> MediaFiles.require(ctx));
    }

    /**
     * @see MediaFiles#requireForInfo(ContainerRequestContext)
     * @verifies return denied file
     */
    @Test
    void requireForInfo_shouldReturnDeniedFile() {
        ResolvedMediaFile resolved = denied();
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        when(ctx.getProperty(MediaFiles.PROPERTY)).thenReturn(resolved);
        assertSame(resolved, MediaFiles.requireForInfo(ctx));
    }

    /**
     * @see MediaFiles#requireForInfo(ContainerRequestContext)
     * @verifies throw when not resolved
     */
    @Test
    void requireForInfo_shouldThrowWhenNotResolved() {
        assertThrows(IllegalStateException.class, () -> MediaFiles.requireForInfo(mock(ContainerRequestContext.class)));
        assertThrows(IllegalStateException.class, () -> MediaFiles.requireForInfo(null));
    }
}
