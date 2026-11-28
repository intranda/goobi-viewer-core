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
 *            {@link MediaFileKind#TEMP_MEDIA} <code>folder/file</code>
 * @param decodedPathParams decoded path parameters of the matched route (e.g. IIIF region and size)
 * @param resourceMethod matched resource method; may be null
 * @param access on whose behalf the file is requested
 */
public record MediaRequest(String pi, MediaFileKind kind, String rawParam, Map<String, String> decodedPathParams, Method resourceMethod,
        AccessContext access) {

    /**
     * Creates a new MediaRequest instance; missing path parameters are replaced by an empty map.
     *
     * @param pi record identifier
     * @param kind kind of the requested file
     * @param rawParam raw file name parameter
     * @param decodedPathParams decoded path parameters; may be null
     * @param resourceMethod matched resource method; may be null
     * @param access on whose behalf the file is requested
     */
    public MediaRequest {
        decodedPathParams = decodedPathParams != null ? Map.copyOf(decodedPathParams) : Map.of();
    }
}
