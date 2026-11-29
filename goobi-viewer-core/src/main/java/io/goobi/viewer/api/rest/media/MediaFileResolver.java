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
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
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
 * index (or the folder for kinds without index entries), check that the indexed file fits the requested kind, confinement of the path built
 * from the indexed name, access decision.
 *
 * <p>Resolutions of record files are cached in the session of the access context, keyed by kind, required privileges, record and canonical
 * requested name. A cached resolution is only used while its paths are still confined to their folders. Not found results are not cached.
 */
public class MediaFileResolver {

    private static final Logger logger = LogManager.getLogger(MediaFileResolver.class);

    /** Maximum number of files in one page range request. */
    public static final int MAX_PDF_PARTS = 500;

    private static final String MSG_NOT_FOUND = "Requested file not found";
    private static final String PLAINTEXT_EXTENSION = ".txt";
    private static final String ALTO_EXTENSION = ".xml";
    private static final String PDF_EXTENSION = "pdf";
    private static final String NAME_SEPARATOR_MULTI_FILE = "$";
    /** Characters the content server cannot take in the path of a page pdf file: the page separator and the plus sign. */
    private static final char[] PAGE_PDF_UNSAFE_CHARS = { '$', '+' };
    private static final String NAME_SEPARATOR_PATH = "/";
    private static final String MIMETYPE_PREFIX_AUDIO = "audio/";
    private static final String MIMETYPE_PREFIX_VIDEO = "video/";
    private static final Set<String> AUDIO_EXTENSIONS = Set.of("mp3", "mpga", "ogg", "oga", "opus", "wav", "m4a", "aac", "flac");
    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "m4v", "webm", "ogv", "mov", "mkv");

    private final MediaIndexLookup lookup;
    private final MediaAccessDecider decider;

    /**
     * Holds a resolved file together with the folder it is confined to.
     *
     * @param folder folder the file was confined to
     * @param path logical path of the file
     */
    private record Located(Path folder, Path path) {
    }

    /**
     * Holds a resolution together with the folders its paths are confined to.
     *
     * @param file resolved file
     * @param folders folder of each path
     */
    private record Resolution(ResolvedMediaFile file, List<Path> folders) {
    }

    /**
     * Loads the indexed files of a record at most once per resolution, however many names or candidates are checked against them.
     */
    private final class RecordFiles {

        private final String pi;
        private Optional<List<SolrDocument>> documents = Optional.empty();
        private boolean loaded = false;

        private RecordFiles(String pi) {
            this.pi = pi;
        }

        /**
         * @return the record documents; empty if the list cannot be complete
         * @throws IndexUnreachableException if the index cannot be reached
         * @throws PresentationException if the index rejects the query
         */
        private Optional<List<SolrDocument>> get() throws IndexUnreachableException, PresentationException {
            if (!loaded) {
                documents = lookup.findRecordFileDocuments(pi);
                loaded = true;
            }
            return documents;
        }
    }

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
     * @throws InvalidMediaFileNameException if the raw name violates the canonicalization rules or a page range has more than
     *             {@link #MAX_PDF_PARTS} parts
     * @throws MediaFileNotFoundException if the file is not listed for the record, does not fit the requested kind, does not exist or lies
     *             outside its folder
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
     * @should require download ticket if any part of page range requires one
     * @should throw not found for page pdf part whose path contains the separator or a plus sign
     * @should throw not found if any part is unknown
     * @should deduplicate and limit parts of page range
     * @should return denied access for restricted record
     * @should confine non indexed kinds to folder
     * @should resolve 3d aux only inside model folder
     * @should reject 3d companions that are files of the record
     * @should throw not found if indexed file does not fit kind
     * @should skip base name candidate listed for other page
     * @should query record files once per resolution
     * @should resolve plain text of page listed by alto name
     * @should reuse cached resolution for same request
     * @should resolve again if cached path is no longer confined
     * @should derive media download privilege from requested name
     * @should decide each part of page pdf with the privileges of its file type
     * @should resolve cms media in its folder
     * @should throw illegal argument exception for external image
     * @should require image privileges without pdf download for pdf page image on image routes of both api versions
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
        RequiredPrivileges privileges = kind == MediaFileKind.MEDIA_DOWNLOAD ? decider.mediaDownloadPrivileges(names.get(0))
                : decider.requiredPrivileges(req, config);
        String key = MediaAccessDecider.cacheKey(kind, privileges, req.pi(),
                String.join(kind.multiFile() ? NAME_SEPARATOR_MULTI_FILE : NAME_SEPARATOR_PATH, names));
        Optional<CachedResolution> cached = decider.getCachedResolution(req.access().session(), req.pi(), key);
        if (cached.isPresent() && isStillConfined(cached.get())) {
            CachedResolution c = cached.get();
            return new ResolvedMediaFile(req.pi(), kind, c.indexedNames(), c.paths().stream().map(Paths::get).toList(), null, c.access(),
                    privileges, c.zoomAllowed());
        }

        RecordFiles recordFiles = new RecordFiles(req.pi());
        Resolution resolution;
        if (kind.indexed()) {
            resolution = resolveIndexed(req, names, privileges, config, recordFiles);
        } else if (kind == MediaFileKind.OBJECT_3D_AUX) {
            resolution = resolveObjectCompanion(req, names, privileges, config, recordFiles);
        } else {
            resolution = resolveInRecordFolder(req, names, privileges, config);
        }
        ResolvedMediaFile ret = resolution.file();
        decider.cacheResolution(req.access().session(), key, new CachedResolution(ret.indexedNames(), toStrings(ret.paths()),
                toStrings(resolution.folders()), ret.access(), ret.zoomAllowed()));
        return ret;
    }

    private static List<String> canonicalNames(MediaFileKind kind, String rawParam) {
        if (kind.multiFile()) {
            List<String> parts = MediaFileName.canonicalizeMulti(rawParam);
            if (parts.size() > MAX_PDF_PARTS) {
                throw new InvalidMediaFileNameException("Too many files requested");
            }
            return List.copyOf(new LinkedHashSet<>(parts));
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

    /**
     * Checks whether every cached path still lies inside its folder.
     *
     * @param cached cached resolution
     * @return true if every path is still a readable regular file inside its folder
     * @throws IOException on file system errors other than a missing file
     */
    private static boolean isStillConfined(CachedResolution cached) throws IOException {
        if (cached.paths().size() != cached.folders().size()) {
            return false;
        }
        for (int i = 0; i < cached.paths().size(); i++) {
            Path folder = Paths.get(cached.folders().get(i));
            Path path = Paths.get(cached.paths().get(i));
            List<String> segments = new ArrayList<>();
            for (Path segment : folder.relativize(path)) {
                segments.add(segment.toString());
            }
            if (segments.isEmpty() || segments.contains("..") || !MediaPaths.confine(folder, segments).equals(Optional.of(path))) {
                return false;
            }
        }
        return true;
    }

    private Resolution resolveIndexed(MediaRequest req, List<String> names, RequiredPrivileges privileges, Configuration config,
            RecordFiles recordFiles) throws IndexUnreachableException, PresentationException, DAOException, IOException {
        MediaFileKind kind = req.kind();
        boolean thumbnailRequest = privileges.contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);
        List<IndexMatch> matches = new ArrayList<>(names.size());
        List<String> indexedNames = new ArrayList<>(names.size());
        List<Path> paths = new ArrayList<>(names.size());
        List<Path> folders = new ArrayList<>(names.size());
        for (String name : names) {
            IndexMatch match = lookup.find(req.pi(), kind, name, thumbnailRequest).orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
            if (!fitsKind(kind, match)) {
                throw new MediaFileNotFoundException(MSG_NOT_FOUND);
            }
            Located located = locateIndexedFile(req.pi(), kind, match, config, recordFiles)
                    .orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
            if (kind.multiFile() && StringUtils.containsAny(located.path().toString(), PAGE_PDF_UNSAFE_CHARS)) {
                // The content server receives the pages of a pdf joined by "$" and could not tell the parts apart; its image reader decodes
                // a "+" of the path to a space and would open another file
                logger.debug("Page pdf refused: the path of a page contains a character the content server cannot take");
                throw new MediaFileNotFoundException(MSG_NOT_FOUND);
            }
            matches.add(match);
            indexedNames.add(match.indexedName());
            paths.add(located.path());
            folders.add(located.folder());
        }

        AccessPermission access = null;
        boolean downloadTicketRequired = false;
        for (IndexMatch match : matches) {
            // Each page of a page pdf is decided with the privileges of its own file type
            RequiredPrivileges matchPrivileges =
                    kind == MediaFileKind.PAGE_PDF ? MediaAccessDecider.pagePdfPrivileges(match.indexedName()) : privileges;
            AccessPermission matchAccess = decider.decide(req, match, matchPrivileges);
            if (access == null || access.isGranted() && !matchAccess.isGranted()) {
                access = matchAccess;
            }
            downloadTicketRequired |= matchAccess.isGranted() && matchAccess.isDownloadTicketRequired();
        }
        if (access.isGranted() && downloadTicketRequired) {
            access.setDownloadTicketRequired(true);
        }

        boolean zoomAllowed = true;
        if (kind == MediaFileKind.PAGE_IMAGE && config.getUnzoomedImageAccessMaxWidth() > 0) {
            zoomAllowed = access.isGranted()
                    && (privileges.contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES) || decider.isZoomAllowed(req, matches.get(0)));
        }
        return new Resolution(new ResolvedMediaFile(req.pi(), kind, indexedNames, paths, null, access, privileges, zoomAllowed), folders);
    }

    /**
     * Checks whether the indexed file fits the requested kind, so that e.g. the audio route cannot deliver page images.
     *
     * @param kind requested kind
     * @param match index match
     * @return true if the file type of the match fits the kind
     */
    private static boolean fitsKind(MediaFileKind kind, IndexMatch match) {
        String extension = extension(match.indexedName());
        return switch (kind) {
            case PAGE_IMAGE, PAGE_PDF -> MediaPaths.IMAGE_EXTENSIONS.contains(extension) || PDF_EXTENSION.equals(extension);
            case AUDIO -> fitsMediaType(match, MIMETYPE_PREFIX_AUDIO, AUDIO_EXTENSIONS);
            case VIDEO -> fitsMediaType(match, MIMETYPE_PREFIX_VIDEO, VIDEO_EXTENSIONS);
            case OBJECT_3D -> MediaPaths.MODEL_EXTENSIONS.contains(extension);
            default -> true;
        };
    }

    /**
     * Checks the MIME type of the documents; only if none of them has one, the extension of the indexed name decides.
     */
    private static boolean fitsMediaType(IndexMatch match, String mimeTypePrefix, Set<String> extensions) {
        List<String> mimeTypes = match.documents()
                .stream()
                .map(doc -> doc.getFirstValue(SolrConstants.MIMETYPE))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .toList();
        if (!mimeTypes.isEmpty()) {
            return mimeTypes.stream().anyMatch(mimeType -> mimeType.toLowerCase(Locale.ROOT).startsWith(mimeTypePrefix));
        }
        return extensions.contains(extension(match.indexedName()));
    }

    /**
     * Finds the file of an index match in the folders of its kind, the preferred folder first.
     *
     * <p>For images, a file with the same base name stands in for a missing indexed file, unless that file is listed in the index for another
     * document, whose access conditions would then be bypassed.
     *
     * @param pi record identifier
     * @param kind kind of the file
     * @param match index match
     * @param config viewer configuration
     * @param recordFiles indexed files of the record
     * @return the confined path; empty if the file exists in none of the folders
     * @throws IOException on file system errors other than a missing file
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     */
    private Optional<Located> locateIndexedFile(String pi, MediaFileKind kind, IndexMatch match, Configuration config, RecordFiles recordFiles)
            throws IOException, PresentationException, IndexUnreachableException {
        boolean imageKind = kind == MediaFileKind.PAGE_IMAGE || kind == MediaFileKind.PAGE_PDF;
        for (String folderName : kind.folderNames(config)) {
            Path folder = DataFileTools.getDataFolder(pi, folderName);
            Optional<Path> path = MediaPaths.confine(folder, List.of(match.indexedName()));
            if (path.isEmpty() && imageKind) {
                path = confineBaseNameCandidate(pi, folder, match, recordFiles);
            }
            if (path.isPresent()) {
                return Optional.of(new Located(folder, path.get()));
            }
        }
        if (kind == MediaFileKind.PLAINTEXT && match.indexedName().endsWith(PLAINTEXT_EXTENSION)) {
            // Plain text of pages with ALTO is generated from the ALTO file
            String altoName = match.indexedName().substring(0, match.indexedName().length() - PLAINTEXT_EXTENSION.length()) + ALTO_EXTENSION;
            if (match.documents().stream().anyMatch(doc -> hasValue(doc, SolrConstants.FILENAME_ALTO_SHORT, altoName))) {
                for (String folderName : MediaFileKind.ALTO.folderNames(config)) {
                    Path folder = DataFileTools.getDataFolder(pi, folderName);
                    Optional<Path> path = MediaPaths.confine(folder, List.of(altoName));
                    if (path.isPresent()) {
                        return Optional.of(new Located(folder, path.get()));
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Path> confineBaseNameCandidate(String pi, Path folder, IndexMatch match, RecordFiles recordFiles)
            throws IOException, IndexUnreachableException, PresentationException {
        List<String> candidates = MediaPaths.baseNameCandidates(folder, match.indexedName(), MediaPaths.IMAGE_EXTENSIONS);
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        Optional<List<SolrDocument>> recordDocuments = recordFiles.get();
        if (recordDocuments.isEmpty()) {
            // Without the complete list of indexed files, a candidate could be the file of another document
            return Optional.empty();
        }
        Set<Object> matchIddocs = iddocs(match.documents());
        for (String candidate : candidates) {
            boolean listedElsewhere = recordDocuments.get()
                    .stream()
                    .filter(doc -> !matchIddocs.contains(doc.getFirstValue(SolrConstants.IDDOC)))
                    .anyMatch(doc -> fileNameValues(doc, pi).stream().anyMatch(candidate::equalsIgnoreCase));
            if (listedElsewhere) {
                continue;
            }
            Optional<Path> path = MediaPaths.confine(folder, List.of(candidate));
            if (path.isPresent()) {
                return path;
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves a companion file of a 3D model.
     *
     * <p>The model must be listed in the index and have a model extension. The companion file must have a companion or texture extension and
     * lie in the companion folder <code>&lt;media&gt;/&lt;pi&gt;/&lt;model base name&gt;/</code> or directly in
     * <code>&lt;media&gt;/&lt;pi&gt;/</code>. A file that belongs to the indexed files of the record (see
     * {@link #isFileOfRecord(String, String, IndexMatch, RecordFiles)}) is no companion file; it is only delivered through its own route, so
     * that its own access conditions apply.
     */
    private Resolution resolveObjectCompanion(MediaRequest req, List<String> segments, RequiredPrivileges privileges, Configuration config,
            RecordFiles recordFiles) throws IndexUnreachableException, PresentationException, DAOException, IOException {
        IndexMatch model = lookup.find(req.pi(), MediaFileKind.OBJECT_3D, segments.get(0), false)
                .orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
        if (!fitsKind(MediaFileKind.OBJECT_3D, model)) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }
        List<String> companion = segments.subList(1, segments.size());
        String fileName = companion.get(companion.size() - 1);
        String extension = extension(fileName);
        if (!MediaPaths.COMPANION_EXTENSIONS.contains(extension) && !MediaPaths.IMAGE_EXTENSIONS.contains(extension)
                || companion.size() > 1 && !FilenameUtils.getBaseName(model.indexedName()).equals(companion.get(0))) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }
        if (isFileOfRecord(req.pi(), fileName, model, recordFiles)) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }

        Path folder = DataFileTools.getDataFolder(req.pi(), config.getMediaFolder());
        Optional<Path> path = companion.size() > 1 ? MediaPaths.confine(folder, companion) : Optional.empty();
        if (path.isEmpty() && companion.size() <= 2) {
            path = MediaPaths.confine(folder, List.of(fileName));
        }
        Path file = path.orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
        AccessPermission access = decider.decide(req, model, privileges);
        return new Resolution(
                new ResolvedMediaFile(req.pi(), req.kind(), List.of(model.indexedName()), List.of(file), null, access, privileges, true),
                List.of(folder));
    }

    /**
     * Checks whether a requested companion file belongs to the indexed files of the record. That is the case if a document lists it (in any
     * <code>FILENAME*</code> field or as thumbnail, also of a group) or if a document other than the model lists a file with the same base
     * name, which the base name fallback could resolve to it. Names are compared ignoring case. If the indexed files of the record cannot be
     * listed completely, the file counts as belonging to the record.
     *
     * @param pi record identifier
     * @param fileName requested companion file name
     * @param model index match of the model
     * @param recordFiles indexed files of the record
     * @return true if the file must not be delivered as a companion file
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     */
    private static boolean isFileOfRecord(String pi, String fileName, IndexMatch model, RecordFiles recordFiles)
            throws IndexUnreachableException, PresentationException {
        Optional<List<SolrDocument>> recordDocuments = recordFiles.get();
        if (recordDocuments.isEmpty()) {
            return true;
        }
        Set<Object> modelIddocs = iddocs(model.documents());
        String baseName = FilenameUtils.getBaseName(fileName);
        for (SolrDocument doc : recordDocuments.get()) {
            boolean modelDocument = modelIddocs.contains(doc.getFirstValue(SolrConstants.IDDOC));
            for (String value : fileNameValues(doc, pi)) {
                if (value.equalsIgnoreCase(fileName) || !modelDocument && !value.equalsIgnoreCase(model.indexedName())
                        && FilenameUtils.getBaseName(value).equalsIgnoreCase(baseName)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the file names a document lists: all <code>FILENAME*</code> values and the thumbnail, a group thumbnail
     * <code>pi/name</code> as <code>name</code>.
     */
    private static Set<String> fileNameValues(SolrDocument doc, String pi) {
        Set<String> ret = new HashSet<>();
        for (String field : doc.getFieldNames()) {
            if (field.startsWith(SolrConstants.FILENAME) || field.equals(SolrConstants.THUMBNAIL)) {
                for (Object value : doc.getFieldValues(field)) {
                    String name = value.toString();
                    ret.add(name.startsWith(pi + "/") ? name.substring(pi.length() + 1) : name);
                }
            }
        }
        return ret;
    }

    private static Set<Object> iddocs(List<SolrDocument> documents) {
        Set<Object> ret = new HashSet<>();
        for (SolrDocument doc : documents) {
            ret.add(doc.getFirstValue(SolrConstants.IDDOC));
        }
        return ret;
    }

    private Resolution resolveInRecordFolder(MediaRequest req, List<String> segments, RequiredPrivileges privileges, Configuration config)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        AccessPermission access = decider.decide(req, null, privileges);
        for (String folderName : req.kind().folderNames(config)) {
            Path folder = DataFileTools.getDataFolder(req.pi(), folderName);
            Optional<Path> path = MediaPaths.confine(folder, segments);
            if (path.isPresent()) {
                return new Resolution(new ResolvedMediaFile(req.pi(), req.kind(), List.of(String.join(NAME_SEPARATOR_PATH, segments)),
                        List.of(path.get()), null, access, privileges, true), List.of(folder));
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

    private static String extension(String fileName) {
        return FilenameUtils.getExtension(fileName).toLowerCase(Locale.ROOT);
    }

    private static List<String> toStrings(List<Path> paths) {
        return paths.stream().map(Path::toString).toList();
    }

    private static boolean hasValue(SolrDocument doc, String field, String value) {
        Collection<Object> values = doc.getFieldValues(field);
        return values != null && values.stream().anyMatch(value::equals);
    }
}
