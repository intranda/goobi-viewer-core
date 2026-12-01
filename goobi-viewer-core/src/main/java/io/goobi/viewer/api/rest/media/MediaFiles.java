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

    /** OpenAPI description of the file name parameter of routes whose files are listed in the index of the record. */
    public static final String DESCRIPTION_INDEXED_FILE_NAME = "Name of the file as listed in the record's index (URL-encoded)";
    /** OpenAPI description of the 404 response of routes whose files are listed in the index of the record. */
    public static final String DESCRIPTION_INDEXED_FILE_NOT_FOUND = "Record not found, or the file is not listed in the record's index";
    /** OpenAPI description of the 503 response of routes bound to the media file resolution. */
    public static final String DESCRIPTION_INDEX_UNREACHABLE = "Index unreachable";

    private MediaFiles() {
    }

    /**
     * Returns the media file resolved for the request, which must be granted.
     *
     * <p>A missing property means that the resource is not bound to the resolution filter or the filter did not run; the request must then
     * fail instead of delivering an unchecked file. A denied file is never returned, even if a filter let the request pass.
     *
     * @param ctx request context
     * @return the resolved and granted media file
     * @throws IllegalStateException if no file was resolved for the request or access to it is not granted
     * @should return resolved file
     * @should throw when not resolved
     * @should throw when not granted
     */
    public static ResolvedMediaFile require(ContainerRequestContext ctx) {
        ResolvedMediaFile resolved = requireForInfo(ctx);
        if (!resolved.granted()) {
            throw new IllegalStateException("Access to the media file of this request is not granted");
        }
        return resolved;
    }

    /**
     * Returns the media file resolved for an image information request, including a denied access decision.
     *
     * <p>Only for JSON image information routes, which answer a denied request with the IIIF authentication services instead of the
     * information; every other route uses {@link #require(ContainerRequestContext)}.
     *
     * @param ctx request context
     * @return the resolved media file; its access may be denied
     * @throws IllegalStateException if no file was resolved for the request
     * @should return denied file
     * @should throw when not resolved
     * @should only be called by json image information routes and root redirects
     */
    public static ResolvedMediaFile requireForInfo(ContainerRequestContext ctx) {
        if (ctx != null && ctx.getProperty(PROPERTY) instanceof ResolvedMediaFile resolved) {
            return resolved;
        }
        throw new IllegalStateException("No media file was resolved for this request");
    }
}
