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

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers.ExternalImageSource;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;

/**
 * Represents a requested media file after resolution and access decision.
 *
 * @param pi record identifier; null for kinds that do not belong to a record
 * @param kind kind of the file
 * @param indexedNames file names as listed in the index, in request order; for kinds without index entries the canonical requested names
 * @param paths logical, confined paths of the files in request order; empty for external images
 * @param externalUrl checked url of an external image; null for local files
 * @param access access decision; a denial is no error but this value
 * @param requiredPrivileges privileges the decision was made for
 * @param zoomAllowed true if zooming is allowed for the file or no zoom restriction applies
 * @param mediaType MIME type of the file as listed in the index, for {@link MediaFileKind#AUDIO} and {@link MediaFileKind#VIDEO}; null for
 *            other kinds
 * @param externalUnrestricted true if the external url may be fetched from any address; false if it, and every redirect it follows, may only
 *            be fetched from public addresses, which is the default so that an external url is never fetched unrestricted by mistake
 */
public record ResolvedMediaFile(String pi, MediaFileKind kind, List<String> indexedNames, List<Path> paths, URI externalUrl, AccessPermission access,
        RequiredPrivileges requiredPrivileges, boolean zoomAllowed, String mediaType, boolean externalUnrestricted) {

    /**
     * Creates a new ResolvedMediaFile instance with unmodifiable copies of the lists.
     *
     * @param pi record identifier
     * @param kind kind of the file
     * @param indexedNames file names as listed in the index
     * @param paths logical, confined paths
     * @param externalUrl checked url of an external image
     * @param access access decision
     * @param requiredPrivileges privileges the decision was made for
     * @param zoomAllowed true if zooming is allowed
     * @param mediaType MIME type of an audio or video file as listed in the index
     * @param externalUnrestricted true if the external url may be fetched from any address
     */
    public ResolvedMediaFile {
        indexedNames = List.copyOf(indexedNames);
        paths = List.copyOf(paths);
    }

    /**
     * Creates a new ResolvedMediaFile instance whose external url, if any, may only be fetched from public addresses.
     *
     * @param pi record identifier
     * @param kind kind of the file
     * @param indexedNames file names as listed in the index
     * @param paths logical, confined paths
     * @param externalUrl checked url of an external image
     * @param access access decision
     * @param requiredPrivileges privileges the decision was made for
     * @param zoomAllowed true if zooming is allowed
     * @param mediaType MIME type of an audio or video file as listed in the index
     */
    public ResolvedMediaFile(String pi, MediaFileKind kind, List<String> indexedNames, List<Path> paths, URI externalUrl, AccessPermission access,
            RequiredPrivileges requiredPrivileges, boolean zoomAllowed, String mediaType) {
        this(pi, kind, indexedNames, paths, externalUrl, access, requiredPrivileges, zoomAllowed, mediaType, false);
    }

    /**
     * Creates a new ResolvedMediaFile instance without MIME type, for kinds other than {@link MediaFileKind#AUDIO} and
     * {@link MediaFileKind#VIDEO}.
     *
     * @param pi record identifier
     * @param kind kind of the file
     * @param indexedNames file names as listed in the index
     * @param paths logical, confined paths
     * @param externalUrl checked url of an external image
     * @param access access decision
     * @param requiredPrivileges privileges the decision was made for
     * @param zoomAllowed true if zooming is allowed
     */
    public ResolvedMediaFile(String pi, MediaFileKind kind, List<String> indexedNames, List<Path> paths, URI externalUrl, AccessPermission access,
            RequiredPrivileges requiredPrivileges, boolean zoomAllowed) {
        this(pi, kind, indexedNames, paths, externalUrl, access, requiredPrivileges, zoomAllowed, null, false);
    }

    /**
     * Returns the first resolved path.
     *
     * @return the first path; null if there is none
     */
    public Path path() {
        return paths.isEmpty() ? null : paths.get(0);
    }

    /**
     * Returns the first resolved path for routes that only deliver a local file which must exist.
     *
     * @return the first path
     * @throws IllegalStateException if no local path was resolved, e.g. for an external image
     * @should return first path
     * @should throw when no path was resolved
     */
    public Path requiredPath() {
        if (paths.isEmpty()) {
            throw new IllegalStateException("No local path was resolved for this media file");
        }
        return paths.get(0);
    }

    /**
     * Returns the external url as the source to fetch, together with the restriction it is fetched under.
     *
     * @return the source of the external image; null for local files
     * @should keep sources public only unless they are explicitly unrestricted
     */
    public ExternalImageSource externalSource() {
        return externalUrl == null ? null : new ExternalImageSource(externalUrl, !externalUnrestricted);
    }

    /**
     * Returns whether access to the file is granted.
     *
     * @return true if the access decision grants access
     */
    public boolean granted() {
        return access != null && access.isGranted();
    }
}
