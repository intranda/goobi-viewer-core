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

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.solr.common.SolrDocument;

import io.goobi.viewer.api.rest.media.MediaAccessDecider.CachedResolution;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Resolves a requested media file to a confined path and decides access to it, in this order: canonicalization of the raw name, lookup in the
 * index (or the folder for kinds without index entries), confinement of the path built from the indexed name, access decision.
 *
 * <p>Resolutions of record files are cached in the session of the access context, keyed by kind, required privileges, record and canonical
 * requested name. Not found results are not cached.
 */
public class MediaFileResolver {

    private static final String MSG_NOT_FOUND = "Requested file not found";
    private static final String PLAINTEXT_EXTENSION = ".txt";
    private static final String ALTO_EXTENSION = ".xml";
    private static final String NAME_SEPARATOR_MULTI_FILE = "$";
    private static final String NAME_SEPARATOR_PATH = "/";

    private final MediaIndexLookup lookup;
    private final MediaAccessDecider decider;

    /**
     * Creates a new MediaFileResolver instance that uses the search index of the application.
     */
    public MediaFileResolver() {
        this(new MediaIndexLookup(DataManager.getInstance().getSearchIndex()), new MediaAccessDecider());
    }

    /**
     * Creates a new MediaFileResolver instance.
     *
     * @param lookup index lookup for kinds with index entries
     * @param decider access decision
     */
    public MediaFileResolver(MediaIndexLookup lookup, MediaAccessDecider decider) {
        this.lookup = lookup;
        this.decider = decider;
    }

    /**
     * Resolves the requested file and decides access to it.
     *
     * @param req media request
     * @return the resolved file; access may be denied, which is no error
     * @throws InvalidMediaFileNameException if the raw name violates the canonicalization rules
     * @throws MediaFileNotFoundException if the file is not listed for the record, does not exist or lies outside its folder
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @throws DAOException if the license types cannot be loaded
     * @throws IOException if the file system fails other than by a missing file; the message may contain a path and must not be exposed
     * @throws IllegalArgumentException for {@link MediaFileKind#EXTERNAL_IMAGE}
     * @should resolve every real world name to its file
     * @should use indexed name for path
     * @should throw not found for name not in index
     * @should throw not found for name of other record
     * @should throw not found for indexed name missing on disk
     * @should throw not found for file on disk not in index
     * @should resolve each part of page range
     * @should throw not found if any part is unknown
     * @should return denied access for restricted record
     * @should confine non indexed kinds to folder
     * @should resolve 3d aux only inside model folder
     * @should resolve plain text of page listed by alto name
     * @should reuse cached resolution for same request
     * @should resolve cms media in its folder
     * @should throw illegal argument exception for external image
     */
    public ResolvedMediaFile resolve(MediaRequest req)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        MediaFileKind kind = req.kind();
        if (kind == MediaFileKind.EXTERNAL_IMAGE) {
            throw new IllegalArgumentException("External images are not resolved by the media file resolver");
        }
        List<String> names = canonicalNames(kind, req.rawParam());
        if (!kind.recordScoped()) {
            return resolveUnscoped(req, names);
        }
        if (!isValidPi(req.pi())) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }

        Configuration config = DataManager.getInstance().getConfiguration();
        RequiredPrivileges privileges = decider.requiredPrivileges(kind, req.resourceMethod(), req.decodedPathParams(), config);
        String key = MediaAccessDecider.cacheKey(kind, privileges, req.pi(),
                String.join(kind.multiFile() ? NAME_SEPARATOR_MULTI_FILE : NAME_SEPARATOR_PATH, names));
        Optional<CachedResolution> cached = decider.getCachedResolution(req.access().session(), req.pi(), key);
        if (cached.isPresent()) {
            CachedResolution c = cached.get();
            return new ResolvedMediaFile(req.pi(), kind, c.indexedNames(), c.paths().stream().map(Paths::get).toList(), null, c.access(),
                    privileges, c.zoomAllowed());
        }

        ResolvedMediaFile ret;
        if (kind.indexed()) {
            ret = resolveIndexed(req, names, privileges, config);
        } else if (kind == MediaFileKind.OBJECT_3D_AUX) {
            ret = resolveObjectCompanion(req, names, privileges, config);
        } else {
            ret = resolveInRecordFolder(req, names, privileges, config);
        }
        decider.cacheResolution(req.access().session(), key,
                new CachedResolution(ret.indexedNames(), ret.paths().stream().map(Path::toString).toList(), ret.access(), ret.zoomAllowed()));
        return ret;
    }

    private static List<String> canonicalNames(MediaFileKind kind, String rawParam) {
        if (kind.multiFile()) {
            return MediaFileName.canonicalizeMulti(rawParam);
        }
        if (kind.multiSegment() || kind == MediaFileKind.TEMP_MEDIA) {
            List<String> segments = MediaFileName.canonicalizePath(rawParam);
            int minSegments = kind == MediaFileKind.OBJECT_3D_AUX || kind == MediaFileKind.EXTERNAL_RESOURCE ? 2 : 1;
            if (segments.size() < minSegments || kind == MediaFileKind.TEMP_MEDIA && segments.size() != 2) {
                throw new MediaFileNotFoundException(MSG_NOT_FOUND);
            }
            return segments;
        }
        return List.of(MediaFileName.canonicalize(rawParam));
    }

    private static boolean isValidPi(String pi) {
        return PIValidator.validatePi(pi) && !StringUtils.containsAny(pi, '/', '\\');
    }

    private ResolvedMediaFile resolveIndexed(MediaRequest req, List<String> names, RequiredPrivileges privileges, Configuration config)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        MediaFileKind kind = req.kind();
        boolean thumbnailRequest = privileges.contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);
        List<IndexMatch> matches = new ArrayList<>(names.size());
        List<String> indexedNames = new ArrayList<>(names.size());
        List<Path> paths = new ArrayList<>(names.size());
        for (String name : names) {
            IndexMatch match = lookup.find(req.pi(), kind, name, thumbnailRequest).orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
            matches.add(match);
            indexedNames.add(match.indexedName());
            paths.add(locateIndexedFile(req.pi(), kind, match, config).orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND)));
        }

        AccessPermission access = null;
        for (IndexMatch match : matches) {
            AccessPermission matchAccess = decider.decide(req, match, privileges);
            if (access == null || access.isGranted() && !matchAccess.isGranted()) {
                access = matchAccess;
            }
        }

        boolean zoomAllowed = true;
        if (kind == MediaFileKind.PAGE_IMAGE && config.getUnzoomedImageAccessMaxWidth() > 0) {
            zoomAllowed = access.isGranted()
                    && (privileges.contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES) || decider.isZoomAllowed(req, matches.get(0)));
        }
        return new ResolvedMediaFile(req.pi(), kind, indexedNames, paths, null, access, privileges, zoomAllowed);
    }

    /**
     * Finds the file of an index match in the folders of its kind, the preferred folder first.
     *
     * @param pi record identifier
     * @param kind kind of the file
     * @param match index match
     * @param config viewer configuration
     * @return the confined path; empty if the file exists in none of the folders
     * @throws IOException on file system errors other than a missing file
     * @throws IndexUnreachableException if the data repository cannot be looked up
     * @throws PresentationException if the data repository cannot be looked up
     */
    private static Optional<Path> locateIndexedFile(String pi, MediaFileKind kind, IndexMatch match, Configuration config)
            throws IOException, PresentationException, IndexUnreachableException {
        boolean imageKind = kind == MediaFileKind.PAGE_IMAGE || kind == MediaFileKind.PAGE_PDF;
        for (String folderName : kind.folderNames(config)) {
            Path folder = DataFileTools.getDataFolder(pi, folderName);
            Optional<Path> path = imageKind ? MediaPaths.confineWithBaseNameFallback(folder, match.indexedName(), MediaPaths.IMAGE_EXTENSIONS)
                    : MediaPaths.confine(folder, List.of(match.indexedName()));
            if (path.isPresent()) {
                return path;
            }
        }
        if (kind == MediaFileKind.PLAINTEXT && match.indexedName().endsWith(PLAINTEXT_EXTENSION)) {
            // Plain text of pages with ALTO is generated from the ALTO file
            String altoName = match.indexedName().substring(0, match.indexedName().length() - PLAINTEXT_EXTENSION.length()) + ALTO_EXTENSION;
            if (match.documents().stream().anyMatch(doc -> hasValue(doc, SolrConstants.FILENAME_ALTO_SHORT, altoName))) {
                for (String folderName : MediaFileKind.ALTO.folderNames(config)) {
                    Optional<Path> path = MediaPaths.confine(DataFileTools.getDataFolder(pi, folderName), List.of(altoName));
                    if (path.isPresent()) {
                        return path;
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves a companion file of a 3D model. The model must be listed in the index; the companion file must lie in the companion folder
     * <code>&lt;media&gt;/&lt;pi&gt;/&lt;model base name&gt;/</code> or directly in <code>&lt;media&gt;/&lt;pi&gt;/</code>. A file directly in
     * the media folder that is listed in the index is no companion file; it is only delivered through its own route.
     */
    private ResolvedMediaFile resolveObjectCompanion(MediaRequest req, List<String> segments, RequiredPrivileges privileges, Configuration config)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        IndexMatch model = lookup.find(req.pi(), MediaFileKind.OBJECT_3D, segments.get(0), false)
                .orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
        List<String> companion = segments.subList(1, segments.size());
        if (companion.size() > 1 && !FilenameUtils.getBaseName(model.indexedName()).equals(companion.get(0))) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }

        Path folder = DataFileTools.getDataFolder(req.pi(), config.getMediaFolder());
        Optional<Path> path = companion.size() > 1 ? MediaPaths.confine(folder, companion) : Optional.empty();
        if (path.isEmpty() && companion.size() <= 2) {
            String flatName = companion.get(companion.size() - 1);
            path = MediaPaths.confine(folder, List.of(flatName));
            if (path.isPresent() && lookup.find(req.pi(), MediaFileKind.PAGE_IMAGE, flatName, false).isPresent()) {
                throw new MediaFileNotFoundException(MSG_NOT_FOUND);
            }
        }
        Path file = path.orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
        AccessPermission access = decider.decide(req, model, privileges);
        return new ResolvedMediaFile(req.pi(), req.kind(), List.of(model.indexedName()), List.of(file), null, access, privileges, true);
    }

    private ResolvedMediaFile resolveInRecordFolder(MediaRequest req, List<String> segments, RequiredPrivileges privileges, Configuration config)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        AccessPermission access = decider.decide(req, null, privileges);
        for (String folderName : req.kind().folderNames(config)) {
            Optional<Path> path = MediaPaths.confine(DataFileTools.getDataFolder(req.pi(), folderName), segments);
            if (path.isPresent()) {
                return new ResolvedMediaFile(req.pi(), req.kind(), List.of(String.join(NAME_SEPARATOR_PATH, segments)), List.of(path.get()), null,
                        access, privileges, true);
            }
        }
        throw new MediaFileNotFoundException(MSG_NOT_FOUND);
    }

    private static ResolvedMediaFile resolveUnscoped(MediaRequest req, List<String> segments) throws IOException {
        Configuration config = DataManager.getInstance().getConfiguration();
        for (String folderName : req.kind().folderNames(config)) {
            Optional<Path> path = MediaPaths.confine(Paths.get(config.getViewerHome(), folderName), segments);
            if (path.isPresent()) {
                return new ResolvedMediaFile(req.pi(), req.kind(), List.of(String.join(NAME_SEPARATOR_PATH, segments)), List.of(path.get()), null,
                        AccessPermission.granted(), RequiredPrivileges.of(), true);
            }
        }
        throw new MediaFileNotFoundException(MSG_NOT_FOUND);
    }

    private static boolean hasValue(SolrDocument doc, String field, String value) {
        Collection<Object> values = doc.getFieldValues(field);
        return values != null && values.stream().anyMatch(value::equals);
    }
}
