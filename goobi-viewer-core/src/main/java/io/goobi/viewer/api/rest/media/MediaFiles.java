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

import jakarta.ws.rs.container.ContainerRequestContext;

/**
 * Gives resources access to the media file that {@link MediaFileResolutionFilter} resolved for the current request.
 */
public final class MediaFiles {

    /** Name of the request context property that holds the {@link ResolvedMediaFile}. */
    public static final String PROPERTY = "io.goobi.viewer.media.resolved";

    private MediaFiles() {
    }

    /**
     * Returns the media file resolved for the request.
     *
     * <p>A missing property means that the resource is not bound to the resolution filter or the filter did not run; the request must then
     * fail instead of delivering an unchecked file.
     *
     * @param ctx request context
     * @return the resolved media file
     * @throws IllegalStateException if no file was resolved for the request
     * @should return resolved file
     * @should throw when not resolved
     */
    public static ResolvedMediaFile require(ContainerRequestContext ctx) {
        if (ctx != null && ctx.getProperty(PROPERTY) instanceof ResolvedMediaFile resolved) {
            return resolved;
        }
        throw new IllegalStateException("No media file was resolved for this request");
    }
}
