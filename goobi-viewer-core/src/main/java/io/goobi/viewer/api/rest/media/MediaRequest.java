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

import java.lang.reflect.Method;
import java.util.Map;

import io.goobi.viewer.model.security.AccessContext;

/**
 * Describes a request for a media file as the resolution needs it.
 *
 * @param pi record identifier; null for kinds that do not belong to a record
 * @param kind kind of the requested file
 * @param rawParam raw, still percent-encoded file name parameter. For {@link MediaFileKind#PAGE_PDF} several names separated by
 *            <code>$</code>; for {@link MediaFileKind#EXTERNAL_RESOURCE} the path <code>taskId/segment/...</code>; for
 *            {@link MediaFileKind#OBJECT_3D_AUX} the model file name followed by the companion path (<code>model/subfolder/file</code>); for
 *            {@link MediaFileKind#TEMP_MEDIA} <code>folder/file</code>. Null for routes that name no file (see
 *            {@link MediaFileResolver#resolve(MediaRequest)})
 * @param decodedPathParams decoded path parameters of the matched route (e.g. IIIF region and size)
 * @param resourceMethod matched resource method; may be null
 * @param access on whose behalf the file is requested
 * @param imageInfo true if the image information is requested instead of image data, independent of the resource method; only for callers
 *            that need the access decision without delivering the file (the auth probe)
 * @param language decoded, still unchecked language code that selects the file of {@link MediaFileKind#TEI} and {@link MediaFileKind#CMDI};
 *            null for other kinds
 */
public record MediaRequest(String pi, MediaFileKind kind, String rawParam, Map<String, String> decodedPathParams, Method resourceMethod,
        AccessContext access, boolean imageInfo, String language) {

    /**
     * Creates a new MediaRequest instance; missing path parameters are replaced by an empty map.
     *
     * @param pi record identifier
     * @param kind kind of the requested file
     * @param rawParam raw file name parameter
     * @param decodedPathParams decoded path parameters; may be null
     * @param resourceMethod matched resource method; may be null
     * @param access on whose behalf the file is requested
     * @param imageInfo true if the image information is requested instead of image data
     * @param language language code that selects the file of language dependent kinds; may be null
     */
    public MediaRequest {
        decodedPathParams = decodedPathParams != null ? Map.copyOf(decodedPathParams) : Map.of();
    }

    /**
     * Creates a new MediaRequest instance without language.
     *
     * @param pi record identifier
     * @param kind kind of the requested file
     * @param rawParam raw file name parameter
     * @param decodedPathParams decoded path parameters; may be null
     * @param resourceMethod matched resource method; may be null
     * @param access on whose behalf the file is requested
     * @param imageInfo true if the image information is requested instead of image data
     */
    public MediaRequest(String pi, MediaFileKind kind, String rawParam, Map<String, String> decodedPathParams, Method resourceMethod,
            AccessContext access, boolean imageInfo) {
        this(pi, kind, rawParam, decodedPathParams, resourceMethod, access, imageInfo, null);
    }

    /**
     * Creates a new MediaRequest instance whose kind of access is derived from the resource method alone.
     *
     * @param pi record identifier
     * @param kind kind of the requested file
     * @param rawParam raw file name parameter
     * @param decodedPathParams decoded path parameters; may be null
     * @param resourceMethod matched resource method; may be null
     * @param access on whose behalf the file is requested
     */
    public MediaRequest(String pi, MediaFileKind kind, String rawParam, Map<String, String> decodedPathParams, Method resourceMethod,
            AccessContext access) {
        this(pi, kind, rawParam, decodedPathParams, resourceMethod, access, false);
    }

    /**
     * Returns a request for the image information of a page image, outside of an image information route.
     *
     * @param pi record identifier
     * @param rawParam raw file name parameter
     * @param access on whose behalf the file is requested
     * @return request of kind {@link MediaFileKind#PAGE_IMAGE} that requires the privileges of the image information routes
     */
    public static MediaRequest forImageInfo(String pi, String rawParam, AccessContext access) {
        return new MediaRequest(pi, MediaFileKind.PAGE_IMAGE, rawParam, null, null, access, true);
    }
}
