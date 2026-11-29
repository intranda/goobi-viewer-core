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
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import io.goobi.viewer.api.rest.media.MediaAccessDecider.CachedResolution;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.model.translations.language.Language;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Resolves a requested media file to a confined path and decides access to it, in this order: canonicalization of the raw name, lookup in the
 * index (or the folder for kinds without index entries), check that the indexed file fits the requested kind, confinement of the path built
 * from the indexed name, access decision.
 *
 * <p>Routes that name no file, and the language dependent kinds {@link MediaFileKind#TEI} and {@link MediaFileKind#CMDI}, are resolved on
 * record level instead (see {@link #resolve(MediaRequest)}).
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
    private static final String NAME_SEPARATOR_MULTI_FILE = "$";
    /** Characters the content server cannot take in the path of a page pdf file: the page separator and the plus sign. */
    private static final char[] PAGE_PDF_UNSAFE_CHARS = { '$', '+' };
    private static final String NAME_SEPARATOR_PATH = "/";
    private static final String MIMETYPE_PREFIX_AUDIO = "audio/";
    private static final String MIMETYPE_PREFIX_VIDEO = "video/";
    private static final Set<String> AUDIO_EXTENSIONS = Set.of("mp3", "mpga", "ogg", "oga", "opus", "wav", "m4a", "aac", "flac");
    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "m4v", "webm", "ogv", "mov", "mkv");
    /** Path parameter of the audio and video routes that names the MIME subtype the client asks for. */
    static final String PARAM_MEDIA_FORMAT = "mimetype";
    private static final Pattern MEDIA_FORMAT = Pattern.compile("[a-z0-9][a-z0-9.+-]{0,63}");
    /** Subtypes the viewer uses in audio urls for the MIME type <code>audio/mpeg</code>. */
    private static final Set<String> MPEG_AUDIO_ALIASES = Set.of("mp3", "mpeg3");
    private static final String MPEG_SUBTYPE = "mpeg";
    private static final String FILENAME_FIELD_PREFIX = SolrConstants.FILENAME + "_";
    /** Kinds whose files are streamed without following symbolic links. */
    private static final Set<MediaFileKind> STREAMED_WITHOUT_SYMLINKS =
            Set.of(MediaFileKind.SOURCE, MediaFileKind.MEDIA_DOWNLOAD, MediaFileKind.EXTERNAL_RESOURCE, MediaFileKind.OBJECT_3D,
                    MediaFileKind.OBJECT_3D_AUX, MediaFileKind.CMS_MEDIA_FILE);
    /** MIME subtypes of audio and video files by extension, for documents that name no MIME type. */
    private static final Map<String, String> MEDIA_SUBTYPES_BY_EXTENSION = Map.ofEntries(Map.entry("mp3", "mpeg"), Map.entry("mpga", "mpeg"),
            Map.entry("ogg", "ogg"), Map.entry("oga", "ogg"), Map.entry("opus", "ogg"), Map.entry("ogv", "ogg"), Map.entry("wav", "wav"),
            Map.entry("m4a", "mp4"), Map.entry("aac", "aac"), Map.entry("flac", "flac"), Map.entry("mp4", "mp4"), Map.entry("m4v", "mp4"),
            Map.entry("webm", "webm"), Map.entry("mov", "quicktime"), Map.entry("mkv", "x-matroska"));
    /** Kinds whose routes may name no file; see {@link #resolve(MediaRequest)}. */
    private static final Set<MediaFileKind> RECORD_LEVEL_KINDS =
            Set.of(MediaFileKind.ALTO, MediaFileKind.PLAINTEXT, MediaFileKind.TEI, MediaFileKind.CMDI, MediaFileKind.MEI);
    /** Base name of the avatar file of a user, followed by the user id. */
    private static final String AVATAR_BASE_NAME_PREFIX = "user_";
    private static final Pattern USER_ID = Pattern.compile("\\d{1,19}");
    /** Kinds whose file is chosen by the language of the request. */
    private static final Set<MediaFileKind> LANGUAGE_KINDS = Set.of(MediaFileKind.TEI, MediaFileKind.CMDI);
    private static final Pattern LANGUAGE_CODE = Pattern.compile("[a-z]{2,3}");
    private static final String LANGUAGE_FILE_SUFFIX = ".xml";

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
         * Returns the documents of the record that list files, querying the index on the first call only.
         *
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
     * <p>Some kinds are resolved on record level: access is decided for the record (see {@link MediaAccessDecider}), and only if it is granted
     * the file is looked up:
     * <ul>
     * <li>{@link MediaFileKind#ALTO} and {@link MediaFileKind#PLAINTEXT} without file name: no file; the route delivers the files of all pages
     * whose access is granted (see {@link #locateRecordFile(String, List, String)}).</li>
     * <li>{@link MediaFileKind#TEI} and {@link MediaFileKind#CMDI}: the file of the record for {@link MediaRequest#language()}, the first file in
     * the folder of the kind, sorted by name, that ends with <code>_&lt;ISO 639-2 code&gt;.xml</code>, else with
     * <code>_&lt;ISO 639-1 code&gt;.xml</code>. The language must be a language code of the language configuration (else
     * {@link InvalidMediaFileNameException}). A requested file name never selects the file; it must equal the name of the selected file. A
     * missing TEI file is no error (the route converts the full texts instead); a missing CMDI file is.</li>
     * <li>{@link MediaFileKind#MEI} without file name: the file named in {@link SolrConstants#FILENAME_MEI} of the record; none if the record
     * names none.</li>
     * </ul>
     *
     * <p>For {@link MediaFileKind#AUDIO} and {@link MediaFileKind#VIDEO}, the result carries the MIME type of the file as listed in the index
     * (see {@link #mediaType(MediaFileKind, IndexMatch, String)}). The path parameter {@value #PARAM_MEDIA_FORMAT}, if present, names the
     * subtype the client asks for; it must be a MIME subtype token and must name the type of the file, else the name counts as invalid.
     *
     * <p>{@link MediaFileKind#EXTERNAL_RESOURCE} files are confined to the folder of their task, which must not be a symbolic link.
     *
     * <p>Files of kinds that do not belong to a record ({@link MediaFileKind#CMS_MEDIA}, {@link MediaFileKind#CMS_MEDIA_FILE},
     * {@link MediaFileKind#TEMP_MEDIA}, {@link MediaFileKind#AVATAR}) are confined to their folder; access to them is always granted and zooming
     * allowed, since no record license applies to them. An {@link MediaFileKind#AVATAR} request names the user id instead of a file: the file
     * is the first file of the avatar folder, sorted by name, whose base name is <code>user_&lt;id&gt;</code>.
     *
     * <p>A {@link MediaFileKind#OBJECT_3D} model is looked up in the media folder of the record, else in its companion folder
     * <code>&lt;media&gt;/&lt;pi&gt;/&lt;model base name&gt;/</code>.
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
     * @throws IllegalArgumentException for {@link MediaFileKind#EXTERNAL_IMAGE}, which {@link #resolveExternalImage(MediaRequest)}
     *             resolves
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
     * @should resolve streamed cms media files with the file profile
     * @should throw not found for symlinked streamed cms media file
     * @should resolve avatar by user id
     * @should throw invalid name for avatar request without numeric user id
     * @should throw not found for user without avatar
     * @should throw illegal argument exception for external image
     * @should require image privileges without pdf download for pdf page image on image routes of both api versions
     * @should resolve plain text requested by alto name to stored text file
     * @should resolve plain text to alto file if no stored text file exists
     * @should reject transcript names with other extension
     * @should decide record level texts on record
     * @should select language file by language and not by requested name
     * @should throw invalid name for unknown language
     * @should throw not found if requested name is not the language file
     * @should resolve tei without file if record has none in language
     * @should throw not found if record has no cmdi in language
     * @should deny language file of restricted record before looking for it
     * @should resolve mei named in index
     * @should decide plain text requested by alto name also by documents of the text file
     * @should take media type of audio and video files from index
     * @should throw invalid name for media format of other type
     * @should throw invalid name for malformed media format
     * @should not reuse cached media type for other format
     * @should confine external resource to task folder
     * @should deny source and external resource before looking for the file
     * @should throw not found for symlinked file of streamed kind
     * @should resolve streamed files in linked record folder
     * @should not cache external resources
     * @should resolve media download of audio and video derivatives
     * @should resolve media download of image format files
     * @should accept customer file names in file profile only
     * @should find 3d model in its companion folder
     * @should throw not found for symlinked 3d model or companion
     * @should deny 3d companion before looking for it
     * @should resolve 3d textures of texture formats but no active content
     */
    public ResolvedMediaFile resolve(MediaRequest req)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        MediaFileKind kind = req.kind();
        if (kind == MediaFileKind.EXTERNAL_IMAGE) {
            throw new IllegalArgumentException("External images are not resolved by the media file resolver");
        }
        if (LANGUAGE_KINDS.contains(kind) || req.rawParam() == null && RECORD_LEVEL_KINDS.contains(kind)) {
            return resolveRecordLevel(req);
        }
        List<String> names = canonicalNames(kind, req.rawParam());
        String mediaFormat = requestedMediaFormat(req);
        if (!fitsTranscriptExtension(kind, names.get(0))) {
            throw new InvalidMediaFileNameException("File name does not fit the requested kind");
        }
        if (!kind.recordScoped()) {
            return resolveUnscoped(req, names);
        }
        if (!isValidPi(req.pi())) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }

        Configuration config = DataManager.getInstance().getConfiguration();
        RequiredPrivileges privileges = kind == MediaFileKind.MEDIA_DOWNLOAD ? decider.mediaDownloadPrivileges(names.get(0))
                : decider.requiredPrivileges(req, config);
        String cacheName = String.join(kind.multiFile() ? NAME_SEPARATOR_MULTI_FILE : NAME_SEPARATOR_PATH, names);
        if (mediaFormat != null) {
            // Neither a file name nor a valid format contains a slash, so the pair stays unambiguous
            cacheName += NAME_SEPARATOR_PATH + mediaFormat;
        }
        String key = MediaAccessDecider.cacheKey(kind, privileges, req.pi(), cacheName);
        // The confinement check of a cached resolution would not notice a task folder that became a symbolic link
        boolean cacheable = kind != MediaFileKind.EXTERNAL_RESOURCE;
        Optional<CachedResolution> cached =
                cacheable ? decider.getCachedResolution(req.access().session(), req.pi(), key) : Optional.empty();
        if (cached.isPresent() && isStillConfined(cached.get())) {
            CachedResolution c = cached.get();
            return requireNoSymlink(new ResolvedMediaFile(req.pi(), kind, c.indexedNames(), c.paths().stream().map(Paths::get).toList(), null,
                    c.access(), privileges, c.zoomAllowed(), c.mediaType()));
        }

        RecordFiles recordFiles = new RecordFiles(req.pi());
        Resolution resolution;
        if (kind.indexed()) {
            resolution = resolveIndexed(req, names, mediaFormat, privileges, config, recordFiles);
        } else if (kind == MediaFileKind.OBJECT_3D_AUX) {
            resolution = resolveObjectCompanion(req, names, privileges, config, recordFiles);
        } else if (kind == MediaFileKind.EXTERNAL_RESOURCE) {
            resolution = resolveExternalResource(req, names, privileges, config);
        } else {
            resolution = resolveInRecordFolder(req, names, privileges, config);
        }
        ResolvedMediaFile ret = requireNoSymlink(resolution.file());
        if (cacheable) {
            decider.cacheResolution(req.access().session(), key, new CachedResolution(ret.indexedNames(), toStrings(ret.paths()),
                    toStrings(resolution.folders()), ret.access(), ret.zoomAllowed(), ret.mediaType()));
        }
        return ret;
    }

    /**
     * Checks that the files of kinds that are streamed with {@link MediaPaths#openNoFollow(Path)} can be opened that way, so that such a file
     * is not found instead of failing while the response is written. Folders that are symbolic links, such as linked record folders, are
     * allowed.
     *
     * @param resolved resolved file
     * @return the resolved file
     * @throws MediaFileNotFoundException if a file of such a kind is itself a symbolic link
     */
    private static ResolvedMediaFile requireNoSymlink(ResolvedMediaFile resolved) {
        if (!STREAMED_WITHOUT_SYMLINKS.contains(resolved.kind())) {
            return resolved;
        }
        for (Path path : resolved.paths()) {
            if (Files.isSymbolicLink(path)) {
                throw new MediaFileNotFoundException(MSG_NOT_FOUND);
            }
        }
        return resolved;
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
            List<String> segments = MediaFileName.canonicalizePath(rawParam, kind.canonicalizationProfile());
            int minSegments = kind == MediaFileKind.OBJECT_3D_AUX || kind == MediaFileKind.EXTERNAL_RESOURCE ? 2 : 1;
            if (segments.size() < minSegments || kind == MediaFileKind.TEMP_MEDIA && segments.size() != 2) {
                throw new MediaFileNotFoundException(MSG_NOT_FOUND);
            }
            return segments;
        }
        return List.of(MediaFileName.canonicalize(rawParam, kind.canonicalizationProfile()));
    }

    /**
     * Returns the MIME subtype that an audio or video request names in the path parameter {@value #PARAM_MEDIA_FORMAT}.
     *
     * @param req media request
     * @return the subtype in lower case; null for other kinds or if the parameter is missing
     * @throws InvalidMediaFileNameException if the parameter is no MIME subtype token
     */
    private static String requestedMediaFormat(MediaRequest req) {
        if (req.kind() != MediaFileKind.AUDIO && req.kind() != MediaFileKind.VIDEO) {
            return null;
        }
        String format = req.decodedPathParams().get(PARAM_MEDIA_FORMAT);
        if (format == null) {
            return null;
        }
        String ret = format.toLowerCase(Locale.ROOT);
        if (!MEDIA_FORMAT.matcher(ret).matches()) {
            throw new InvalidMediaFileNameException("Invalid media format");
        }
        return ret;
    }

    /**
     * Returns the MIME type of an audio or video file as listed in the index.
     *
     * <p>Each document of the match contributes one MIME type for every file name field of the kind that lists the file: for
     * {@link SolrConstants#FILENAME} its {@link SolrConstants#MIMETYPE} (or, if it names none or only the main type as older indexes do, the
     * type the extension of the file stands for), for a format field <code>FILENAME_&lt;FORMAT&gt;</code> the main type
     * of the kind with the format as subtype. Only types of the main type of the kind count. The subtypes <code>mp3</code> and
     * <code>mpeg3</code> stand for <code>mpeg</code>, as the viewer builds audio urls with them.
     *
     * @param kind {@link MediaFileKind#AUDIO} or {@link MediaFileKind#VIDEO}
     * @param match index match of the file
     * @param requestedFormat subtype the client asks for, in lower case; null if the client names none
     * @return the type of the file whose subtype is the requested one, or the first type of the file if none is requested; null if the index
     *         lists no type of the kind for the file and none is requested
     * @throws InvalidMediaFileNameException if a subtype is requested that the index lists for the file under no type of the kind
     * @should derive type from mimetype or format field
     * @should derive subtype from extension for bare main type
     */
    static String mediaType(MediaFileKind kind, IndexMatch match, String requestedFormat) {
        String prefix = kind == MediaFileKind.AUDIO ? MIMETYPE_PREFIX_AUDIO : MIMETYPE_PREFIX_VIDEO;
        Set<String> types = new LinkedHashSet<>();
        for (SolrDocument doc : match.documents()) {
            for (String field : kind.indexFields()) {
                if (!hasValue(doc, field, match.indexedName())) {
                    continue;
                }
                String type = null;
                if (SolrConstants.FILENAME.equals(field)) {
                    if (doc.getFirstValue(SolrConstants.MIMETYPE) instanceof String mimeType) {
                        type = mimeType.trim().toLowerCase(Locale.ROOT);
                        if (type.equals(mainType(prefix))) {
                            type = typeByExtension(kind, prefix, match.indexedName());
                        }
                    } else {
                        type = typeByExtension(kind, prefix, match.indexedName());
                    }
                } else if (field.startsWith(FILENAME_FIELD_PREFIX)) {
                    type = prefix + normalizedSubtype(field.substring(FILENAME_FIELD_PREFIX.length()).toLowerCase(Locale.ROOT));
                }
                if (type != null && type.startsWith(prefix) && type.length() > prefix.length()) {
                    types.add(type);
                }
            }
        }
        if (requestedFormat == null) {
            return types.stream().findFirst().orElse(null);
        }
        String requested = normalizedSubtype(requestedFormat);
        return types.stream()
                .filter(type -> normalizedSubtype(type.substring(prefix.length())).equals(requested))
                .findFirst()
                .orElseThrow(() -> new InvalidMediaFileNameException("Media format does not fit the requested file"));
    }

    /**
     * Returns the MIME type of an audio or video file by its extension, for documents that name no MIME type; the same extensions decide
     * whether such a file fits the kind (see {@link #fitsKind(MediaFileKind, IndexMatch)}).
     */
    private static String typeByExtension(MediaFileKind kind, String prefix, String fileName) {
        String extension = extension(fileName);
        Set<String> extensions = kind == MediaFileKind.AUDIO ? AUDIO_EXTENSIONS : VIDEO_EXTENSIONS;
        String subtype = MEDIA_SUBTYPES_BY_EXTENSION.get(extension);
        return extensions.contains(extension) && subtype != null ? prefix + subtype : null;
    }

    /**
     * Returns the main type of a MIME type prefix, e.g. <code>audio</code> for <code>audio/</code>; indexes built before mid-2022 list only
     * the main type in {@link SolrConstants#MIMETYPE}.
     */
    private static String mainType(String prefix) {
        return prefix.substring(0, prefix.length() - 1);
    }

    private static String normalizedSubtype(String subtype) {
        return MPEG_AUDIO_ALIASES.contains(subtype) ? MPEG_SUBTYPE : subtype;
    }

    private static boolean isValidPi(String pi) {
        return PIValidator.validatePi(pi) && !StringUtils.containsAny(pi, '/', '\\');
    }

    private static boolean fitsTranscriptExtension(MediaFileKind kind, String name) {
        return switch (kind) {
            case TRANSCRIPT_JSON -> "json".equals(extension(name));
            case TRANSCRIPT_VTT -> "vtt".equals(extension(name));
            default -> true;
        };
    }

    /**
     * Resolves a request on record level; see {@link #resolve(MediaRequest)}. The result is not cached.
     */
    private ResolvedMediaFile resolveRecordLevel(MediaRequest req)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        MediaFileKind kind = req.kind();
        if (!isValidPi(req.pi())) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }
        Language language = LANGUAGE_KINDS.contains(kind) ? language(req.language()) : null;
        String requestedName = req.rawParam() != null ? MediaFileName.canonicalize(req.rawParam(), kind.canonicalizationProfile()) : null;
        Configuration config = DataManager.getInstance().getConfiguration();
        RequiredPrivileges privileges = decider.requiredPrivileges(req, config);
        AccessPermission access = decider.decideRecord(req, privileges);
        if (!access.isGranted()) {
            return new ResolvedMediaFile(req.pi(), kind, List.of(), List.of(), null, access, privileges, true);
        }

        Optional<Path> file = Optional.empty();
        if (language != null) {
            file = locateLanguageFile(req.pi(), kind, language, config);
            if (file.isEmpty() && (kind == MediaFileKind.CMDI || requestedName != null)) {
                throw new MediaFileNotFoundException(MSG_NOT_FOUND);
            }
        } else if (kind == MediaFileKind.MEI) {
            Optional<String> meiName = lookup.findRecordFieldValue(req.pi(), SolrConstants.FILENAME_MEI);
            if (meiName.isPresent()) {
                file = locateRecordFile(req.pi(), kind.folderNames(config), FilenameUtils.getName(meiName.get()));
                if (file.isEmpty()) {
                    throw new MediaFileNotFoundException(MSG_NOT_FOUND);
                }
            }
        }
        if (requestedName != null && (file.isEmpty() || !requestedName.equals(file.get().getFileName().toString()))) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }
        List<String> indexedNames = file.map(path -> List.of(path.getFileName().toString())).orElse(List.of());
        return new ResolvedMediaFile(req.pi(), kind, indexedNames, file.map(List::of).orElse(List.of()), null, access, privileges, true);
    }

    /**
     * Returns the language for a requested language code.
     *
     * @param code language code; compared ignoring case
     * @return the language of the language configuration
     * @throws InvalidMediaFileNameException if the code is no ISO 639 code of the language configuration
     */
    private static Language language(String code) {
        String lowerCode = code != null ? code.toLowerCase(Locale.ROOT) : null;
        if (lowerCode == null || !LANGUAGE_CODE.matcher(lowerCode).matches()) {
            throw new InvalidMediaFileNameException("Invalid language");
        }
        Language ret = DataManager.getInstance().getLanguageHelper().getLanguage(lowerCode);
        if (ret == null) {
            throw new InvalidMediaFileNameException("Unknown language");
        }
        return ret;
    }

    /**
     * Returns the file of a record in the given language for {@link MediaFileKind#TEI} or {@link MediaFileKind#CMDI}, selected and confined as
     * described in {@link #resolve(MediaRequest)}. Access is not decided here.
     *
     * @param pi record identifier
     * @param kind {@link MediaFileKind#TEI} or {@link MediaFileKind#CMDI}
     * @param languageCode language code; compared ignoring case
     * @return the confined file; empty if the record has none in that language or the identifier is no valid record identifier
     * @throws InvalidMediaFileNameException if the code is no language code of the language configuration
     * @throws IOException on file system errors other than a missing file; the message may contain a path and must not be exposed
     * @throws PresentationException if the data folder of the record cannot be determined
     * @throws IndexUnreachableException if the index cannot be reached
     * @should select confined language file
     * @should return empty for invalid pi
     */
    public static Optional<Path> locateLanguageFile(String pi, MediaFileKind kind, String languageCode)
            throws IOException, PresentationException, IndexUnreachableException {
        if (!LANGUAGE_KINDS.contains(kind)) {
            throw new IllegalArgumentException("Files of kind " + kind + " are not selected by language");
        }
        if (!isValidPi(pi)) {
            return Optional.empty();
        }
        return locateLanguageFile(pi, kind, language(languageCode), DataManager.getInstance().getConfiguration());
    }

    private static Optional<Path> locateLanguageFile(String pi, MediaFileKind kind, Language language, Configuration config)
            throws IOException, PresentationException, IndexUnreachableException {
        List<String> suffixes = new ArrayList<>(2);
        for (String code : new String[] { language.getIsoCode(), language.getIsoCodeOld() }) {
            if (StringUtils.isNotBlank(code)) {
                suffixes.add("_" + code + LANGUAGE_FILE_SUFFIX);
            }
        }
        for (String folderName : kind.folderNames(config)) {
            Path folder = DataFileTools.getDataFolder(pi, folderName);
            Optional<String> name = MediaPaths.firstNameWithSuffix(folder, suffixes);
            if (name.isPresent()) {
                Optional<Path> path = MediaPaths.confine(folder, List.of(name.get()));
                if (path.isPresent()) {
                    return path;
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Finds an indexed file of a record in the given data folders, confined to its folder.
     *
     * <p>For callers that deliver the files of all pages of a record; the names must come from the index, never from a client.
     *
     * @param pi record identifier
     * @param folderNames names of the data folders, the preferred folder first
     * @param indexedName file name as listed in the index
     * @return the logical path in the first folder that contains the file as a readable regular file; empty if there is none
     * @throws IOException on file system errors other than a missing file; the message may contain a path and must not be exposed
     * @throws PresentationException if the data folder of the record cannot be determined
     * @throws IndexUnreachableException if the index cannot be reached
     * @should find file in first folder that contains it
     * @should not leave the folder
     */
    public static Optional<Path> locateRecordFile(String pi, List<String> folderNames, String indexedName)
            throws IOException, PresentationException, IndexUnreachableException {
        if (StringUtils.isEmpty(indexedName) || StringUtils.containsAny(indexedName, '/', '\\')) {
            return Optional.empty();
        }
        for (String folderName : folderNames) {
            Optional<Path> path = MediaPaths.confine(DataFileTools.getDataFolder(pi, folderName), List.of(indexedName));
            if (path.isPresent()) {
                return path;
            }
        }
        return Optional.empty();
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

    private Resolution resolveIndexed(MediaRequest req, List<String> names, String mediaFormat, RequiredPrivileges privileges, Configuration config,
            RecordFiles recordFiles) throws IndexUnreachableException, PresentationException, DAOException, IOException {
        MediaFileKind kind = req.kind();
        boolean mediaKind = kind == MediaFileKind.AUDIO || kind == MediaFileKind.VIDEO;
        String mediaType = null;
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
            if (mediaKind) {
                mediaType = mediaType(kind, match, mediaFormat);
            }
            Located located = locateIndexedFile(req.pi(), kind, match, config, recordFiles)
                    .orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
            if (kind == MediaFileKind.PLAINTEXT) {
                match = withDocumentsOfReadFile(req.pi(), match, located.path());
            }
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
        return new Resolution(new ResolvedMediaFile(req.pi(), kind, indexedNames, paths, null, access, privileges, zoomAllowed, mediaType),
                folders);
    }

    /**
     * Checks whether the indexed file fits the requested kind, so that e.g. the audio route cannot deliver page images.
     *
     * @param kind requested kind
     * @param match index match
     * @return true if the file type of the match fits the kind
     * @should accept page images with jpe extension
     * @should accept audio and video files with bare main mimetype
     * @should reject bare mimetype of other main type
     */
    static boolean fitsKind(MediaFileKind kind, IndexMatch match) {
        String extension = extension(match.indexedName());
        return switch (kind) {
            case PAGE_IMAGE, PAGE_PDF -> MediaPaths.isPageFileName(match.indexedName());
            case AUDIO -> fitsMediaType(match, MIMETYPE_PREFIX_AUDIO, AUDIO_EXTENSIONS);
            case VIDEO -> fitsMediaType(match, MIMETYPE_PREFIX_VIDEO, VIDEO_EXTENSIONS);
            case OBJECT_3D -> MediaPaths.MODEL_EXTENSIONS.contains(extension);
            default -> true;
        };
    }

    /**
     * Checks the MIME type of the documents; only if none of them has one, the extension of the indexed name decides. A bare main type
     * (e.g. <code>video</code>) fits if it is the main type of the kind.
     */
    private static boolean fitsMediaType(IndexMatch match, String mimeTypePrefix, Set<String> extensions) {
        List<String> mimeTypes = match.documents()
                .stream()
                .map(doc -> doc.getFirstValue(SolrConstants.MIMETYPE))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .toList();
        if (!mimeTypes.isEmpty()) {
            return mimeTypes.stream()
                    .map(mimeType -> mimeType.trim().toLowerCase(Locale.ROOT))
                    .anyMatch(mimeType -> mimeType.startsWith(mimeTypePrefix) || mimeType.equals(mainType(mimeTypePrefix)));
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
        if (kind == MediaFileKind.PLAINTEXT) {
            return locatePlainText(pi, match, config);
        }
        boolean imageKind = kind == MediaFileKind.PAGE_IMAGE || kind == MediaFileKind.PAGE_PDF;
        for (String folderName : kind.folderNames(config)) {
            Path folder = DataFileTools.getDataFolder(pi, folderName);
            Optional<Path> path = MediaPaths.confine(folder, List.of(match.indexedName()));
            if (path.isEmpty() && imageKind) {
                path = confineBaseNameCandidate(pi, folder, match, recordFiles);
            }
            if (path.isEmpty() && kind == MediaFileKind.OBJECT_3D) {
                path = MediaPaths.confine(folder, List.of(FilenameUtils.getBaseName(match.indexedName()), match.indexedName()));
            }
            if (path.isPresent()) {
                return Optional.of(new Located(folder, path.get()));
            }
        }
        return Optional.empty();
    }

    /**
     * Adds the documents that list the plain text file actually read to a plain text match requested by ALTO name, so that access is decided by
     * the documents of both names.
     *
     * @param pi record identifier
     * @param match match of the requested name
     * @param read path of the file that is read
     * @return the match with the documents of the read file added; the match itself if the requested file is read
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     */
    private IndexMatch withDocumentsOfReadFile(String pi, IndexMatch match, Path read) throws IndexUnreachableException, PresentationException {
        String readName = read.getFileName().toString();
        if (readName.equals(match.indexedName()) || !readName.endsWith(PLAINTEXT_EXTENSION)) {
            return match;
        }
        Optional<IndexMatch> textMatch = lookup.find(pi, MediaFileKind.PLAINTEXT, readName, false);
        if (textMatch.isEmpty()) {
            return match;
        }
        Set<Object> iddocs = iddocs(match.documents());
        List<SolrDocument> documents = new ArrayList<>(match.documents());
        for (SolrDocument doc : textMatch.get().documents()) {
            if (iddocs.add(doc.getFirstValue(SolrConstants.IDDOC))) {
                documents.add(doc);
            }
        }
        return new IndexMatch(match.indexedName(), documents);
    }

    /**
     * Finds the plain text of a page: the stored text file in the plain text folders (<code>&lt;base name&gt;.txt</code> for a name requested as
     * ALTO name), else the ALTO file of the page if the documents of the match list it, from which the text is generated.
     */
    private static Optional<Located> locatePlainText(String pi, IndexMatch match, Configuration config)
            throws IOException, PresentationException, IndexUnreachableException {
        String name = match.indexedName();
        String textName = name.endsWith(ALTO_EXTENSION) ? name.substring(0, name.length() - ALTO_EXTENSION.length()) + PLAINTEXT_EXTENSION : name;
        Optional<Located> text = locateInFolders(pi, MediaFileKind.PLAINTEXT.folderNames(config), textName);
        if (text.isPresent()) {
            return text;
        }
        String altoName = MediaIndexLookup.altoNameForPlainText(name);
        if (altoName != null && match.documents().stream().anyMatch(doc -> hasValue(doc, SolrConstants.FILENAME_ALTO_SHORT, altoName))) {
            return locateInFolders(pi, MediaFileKind.ALTO.folderNames(config), altoName);
        }
        return Optional.empty();
    }

    private static Optional<Located> locateInFolders(String pi, List<String> folderNames, String name)
            throws IOException, PresentationException, IndexUnreachableException {
        for (String folderName : folderNames) {
            Path folder = DataFileTools.getDataFolder(pi, folderName);
            Optional<Path> path = MediaPaths.confine(folder, List.of(name));
            if (path.isPresent()) {
                return Optional.of(new Located(folder, path.get()));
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
     * <p>The model must be listed in the index and have a model extension. Access is decided for the model before the companion file is
     * looked at, so that a denied request cannot tell existing from missing companion files. The companion file must have a companion or
     * texture extension (see {@link MediaPaths#isCompanionFileName(String)}) and lie in the companion folder
     * <code>&lt;media&gt;/&lt;pi&gt;/&lt;model base name&gt;/</code> or directly in <code>&lt;media&gt;/&lt;pi&gt;/</code>. A file that
     * belongs to the indexed files of the record (see {@link #isFileOfRecord(String, String, IndexMatch, RecordFiles)}) is no companion file;
     * it is only delivered through its own route, so that its own access conditions apply.
     */
    private Resolution resolveObjectCompanion(MediaRequest req, List<String> segments, RequiredPrivileges privileges, Configuration config,
            RecordFiles recordFiles) throws IndexUnreachableException, PresentationException, DAOException, IOException {
        IndexMatch model = lookup.find(req.pi(), MediaFileKind.OBJECT_3D, segments.get(0), false)
                .orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
        if (!fitsKind(MediaFileKind.OBJECT_3D, model)) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }
        AccessPermission access = decider.decide(req, model, privileges);
        if (!access.isGranted()) {
            return new Resolution(new ResolvedMediaFile(req.pi(), req.kind(), List.of(model.indexedName()), List.of(), null, access, privileges,
                    true), List.of());
        }
        List<String> companion = segments.subList(1, segments.size());
        String fileName = companion.get(companion.size() - 1);
        if (!MediaPaths.isCompanionFileName(fileName)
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

    /**
     * Resolves a file of an external resource download task: the first segment names the task, the others the path below its folder
     * <code>&lt;download folder&gt;/&lt;pi&gt;/&lt;task&gt;/</code>. The file must lie in the real task folder, and the task folder must not be a
     * symbolic link, so that no task can deliver files of another task or of another record. Access is decided before the file is looked up.
     */
    private Resolution resolveExternalResource(MediaRequest req, List<String> segments, RequiredPrivileges privileges, Configuration config)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        AccessPermission access = decider.decide(req, null, privileges);
        if (!access.isGranted()) {
            return deniedWithoutFile(req, segments, access, privileges);
        }
        for (String folderName : req.kind().folderNames(config)) {
            Path taskFolder = DataFileTools.getDataFolder(req.pi(), folderName).resolve(segments.get(0));
            if (Files.isSymbolicLink(taskFolder)) {
                continue;
            }
            Optional<Path> path = MediaPaths.confine(taskFolder, segments.subList(1, segments.size()));
            if (path.isPresent()) {
                return new Resolution(new ResolvedMediaFile(req.pi(), req.kind(), List.of(String.join(NAME_SEPARATOR_PATH, segments)),
                        List.of(path.get()), null, access, privileges, true), List.of(taskFolder));
            }
        }
        throw new MediaFileNotFoundException(MSG_NOT_FOUND);
    }

    /**
     * Finds the indexed 3D model of a record the same way {@link #resolve(MediaRequest)} does for {@link MediaFileKind#OBJECT_3D}, without
     * deciding access; for routes whose access is authorized otherwise, such as writing the scene of a model as administrator.
     *
     * @param pi record identifier
     * @param rawName raw, still percent-encoded model file name
     * @return the file name of the model as listed in the index
     * @throws InvalidMediaFileNameException if the raw name violates the canonicalization rules
     * @throws MediaFileNotFoundException if the record lists no model of that name or the model file does not exist in its folder
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @throws IOException if the file system fails other than by a missing file; the message may contain a path and must not be exposed
     * @should return indexed name of model
     * @should throw not found for file other than model
     */
    public String findModel(String pi, String rawName) throws IndexUnreachableException, PresentationException, IOException {
        String name = MediaFileName.canonicalize(rawName, MediaFileKind.OBJECT_3D.canonicalizationProfile());
        if (!isValidPi(pi)) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }
        IndexMatch match = lookup.find(pi, MediaFileKind.OBJECT_3D, name, false).orElseThrow(() -> new MediaFileNotFoundException(MSG_NOT_FOUND));
        if (!fitsKind(MediaFileKind.OBJECT_3D, match)) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }
        Optional<Located> located =
                locateIndexedFile(pi, MediaFileKind.OBJECT_3D, match, DataManager.getInstance().getConfiguration(), new RecordFiles(pi));
        if (located.isEmpty() || Files.isSymbolicLink(located.get().path())) {
            throw new MediaFileNotFoundException(MSG_NOT_FOUND);
        }
        return match.indexedName();
    }

    /**
     * Returns the companion files that are delivered together with a 3D model downloaded as a media file: the files directly in the companion
     * folder <code>&lt;media&gt;/&lt;pi&gt;/&lt;model base name&gt;/</code> that the companion route of the model would deliver as well, i.e.
     * readable regular files inside that folder with a companion or texture extension that do not belong to the indexed files of the record.
     * Hidden files and files that are symbolic links are skipped.
     *
     * @param model resolved media download
     * @return the logical paths of the companion files sorted by name; empty if the resolved file is no 3D model listed in the index or has no
     *         companion files
     * @throws IOException on file system errors other than a missing folder; the message may contain a path and must not be exposed
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @should list companion files of model only
     * @should return empty list for file other than model
     * @should leave out companion files that are symbolic links
     */
    public List<Path> locateModelCompanions(ResolvedMediaFile model) throws IOException, IndexUnreachableException, PresentationException {
        if (model.kind() != MediaFileKind.MEDIA_DOWNLOAD) {
            return List.of();
        }
        Optional<IndexMatch> match = modelMatch(model);
        if (match.isEmpty()) {
            return List.of();
        }
        Path mediaFolder = DataFileTools.getDataFolder(model.pi(), DataManager.getInstance().getConfiguration().getMediaFolder());
        String companionFolder = FilenameUtils.getBaseName(match.get().indexedName());
        RecordFiles recordFiles = new RecordFiles(model.pi());
        List<Path> ret = new ArrayList<>();
        for (String name : MediaPaths.listNames(mediaFolder.resolve(companionFolder))) {
            if (!name.startsWith(".")) {
                confineCompanion(model.pi(), mediaFolder, List.of(companionFolder, name), match.get(), recordFiles).ifPresent(ret::add);
            }
        }
        return ret;
    }

    /**
     * Returns the companion files of a resolved 3D model as paths relative to the url of the model, for the resource list of the model: the
     * files of {@link #locateModelCompanions(ResolvedMediaFile)} as <code>&lt;model base name&gt;/&lt;name&gt;</code>, and the material file
     * <code>&lt;model base name&gt;.mtl</code> lying directly in the media folder as <code>&lt;model base name&gt;/&lt;model base name&gt;.mtl</code>
     * unless the companion folder has its own. Every listed path is delivered by the companion route of the model.
     *
     * @param model resolved 3D model
     * @return the relative paths sorted; empty if the resolved file is no 3D model listed in the index
     * @throws IOException on file system errors other than a missing folder; the message may contain a path and must not be exposed
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @should list only companion files the companion route delivers
     */
    public List<String> listObjectCompanions(ResolvedMediaFile model) throws IOException, IndexUnreachableException, PresentationException {
        if (model.kind() != MediaFileKind.OBJECT_3D) {
            return List.of();
        }
        Optional<IndexMatch> match = modelMatch(model);
        if (match.isEmpty()) {
            return List.of();
        }
        Path mediaFolder = DataFileTools.getDataFolder(model.pi(), DataManager.getInstance().getConfiguration().getMediaFolder());
        String companionFolder = FilenameUtils.getBaseName(match.get().indexedName());
        RecordFiles recordFiles = new RecordFiles(model.pi());
        List<String> ret = new ArrayList<>();
        for (String name : MediaPaths.listNames(mediaFolder.resolve(companionFolder))) {
            if (!name.startsWith(".")
                    && confineCompanion(model.pi(), mediaFolder, List.of(companionFolder, name), match.get(), recordFiles).isPresent()) {
                ret.add(companionFolder + NAME_SEPARATOR_PATH + name);
            }
        }
        String material = companionFolder + ".mtl";
        String materialPath = companionFolder + NAME_SEPARATOR_PATH + material;
        if (!ret.contains(materialPath) && confineCompanion(model.pi(), mediaFolder, List.of(material), match.get(), recordFiles).isPresent()) {
            ret.add(materialPath);
        }
        Collections.sort(ret);
        return ret;
    }

    /**
     * Returns the index match of a resolved file if it is a 3D model listed in the index.
     */
    private Optional<IndexMatch> modelMatch(ResolvedMediaFile model) throws IndexUnreachableException, PresentationException {
        if (model.indexedNames().size() != 1 || !isValidPi(model.pi())) {
            return Optional.empty();
        }
        String modelName = model.indexedNames().get(0);
        if (!MediaPaths.MODEL_EXTENSIONS.contains(extension(modelName))) {
            return Optional.empty();
        }
        Optional<IndexMatch> match = lookup.find(model.pi(), MediaFileKind.OBJECT_3D, modelName, false);
        if (match.isEmpty() || !fitsKind(MediaFileKind.OBJECT_3D, match.get())) {
            return Optional.empty();
        }
        return match;
    }

    /**
     * Confines a file below the media folder that the companion route of the model would deliver: a companion or texture extension, no file of
     * the record, and not a symbolic link, which could not be opened while the response is written.
     */
    private static Optional<Path> confineCompanion(String pi, Path mediaFolder, List<String> segments, IndexMatch model, RecordFiles recordFiles)
            throws IOException, IndexUnreachableException, PresentationException {
        String name = segments.get(segments.size() - 1);
        if (!MediaPaths.isCompanionFileName(name) || isFileOfRecord(pi, name, model, recordFiles)) {
            return Optional.empty();
        }
        return MediaPaths.confine(mediaFolder, segments).filter(path -> !Files.isSymbolicLink(path));
    }

    /**
     * Returns a denied resolution of a file that is decided on record level, without looking for the file, so that a denied request cannot tell
     * existing from missing files.
     */
    private static Resolution deniedWithoutFile(MediaRequest req, List<String> segments, AccessPermission access, RequiredPrivileges privileges) {
        return new Resolution(new ResolvedMediaFile(req.pi(), req.kind(), List.of(String.join(NAME_SEPARATOR_PATH, segments)), List.of(), null,
                access, privileges, true), List.of());
    }

    private Resolution resolveInRecordFolder(MediaRequest req, List<String> segments, RequiredPrivileges privileges, Configuration config)
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        AccessPermission access = decider.decide(req, null, privileges);
        if (!access.isGranted()) {
            return deniedWithoutFile(req, segments, access, privileges);
        }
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
            Path folder = Paths.get(config.getViewerHome(), folderName);
            boolean avatar = req.kind() == MediaFileKind.AVATAR;
            Optional<Path> path = avatar ? locateAvatarFile(folder, segments.get(0)) : MediaPaths.confine(folder, segments);
            if (path.isPresent()) {
                String name = avatar ? path.get().getFileName().toString() : String.join(NAME_SEPARATOR_PATH, segments);
                return requireNoSymlink(new ResolvedMediaFile(req.pi(), req.kind(), List.of(name), List.of(path.get()), null,
                        AccessPermission.granted(), RequiredPrivileges.of(), true));
            }
        }
        throw new MediaFileNotFoundException(MSG_NOT_FOUND);
    }

    /**
     * Resolves the image url of an {@link MediaFileKind#EXTERNAL_IMAGE} request and decides whether it may be delivered.
     *
     * <p>The raw url parameter is decoded and its escape sequences are resolved exactly once (see {@link MediaFileName#canonicalizeUrl(String)}),
     * then checked by {@link MediaDeliveryHandlers#parseAllowedExternalImageUrl(String, String, Configuration)} against the viewer base url of
     * the configuration, never against the host the request names. The checked uri is the
     * {@link ResolvedMediaFile#externalUrl()} of the result, the one url the content server may fetch. Access is granted for allowed urls and
     * denied for all others; zooming is allowed, since no record license applies to external images.
     *
     * @param req media request of kind {@link MediaFileKind#EXTERNAL_IMAGE}
     * @return the resolved external image; access is denied if the url may not be delivered
     * @throws InvalidMediaFileNameException if the url parameter is malformed
     * @should grant checked uri of allowed url
     * @should deny url that may not be delivered
     * @should throw invalid name for double escaped url
     */
    public ResolvedMediaFile resolveExternalImage(MediaRequest req) {
        String url = MediaFileName.canonicalizeUrl(req.rawParam());
        Configuration config = DataManager.getInstance().getConfiguration();
        Optional<URI> uri = MediaDeliveryHandlers.parseAllowedExternalImageUrl(url, config.getViewerBaseUrl(), config);
        if (uri.isEmpty()) {
            logger.debug("Rejected request for an external image url that may not be delivered");
            return new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE, List.of(), List.of(), null, AccessPermission.denied(),
                    RequiredPrivileges.of(), true);
        }
        return new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE, List.of(uri.get().toString()), List.of(), uri.get(),
                AccessPermission.granted(), RequiredPrivileges.of(), true);
    }

    /**
     * Returns the avatar file of a user: the first file of the avatar folder, sorted by name, whose base name is <code>user_&lt;id&gt;</code> and
     * that lies within the folder.
     *
     * @param folder avatar folder
     * @param userId user id
     * @return the logical, confined path of the avatar file; empty if the user has no avatar file
     * @throws InvalidMediaFileNameException if the user id is not numeric
     * @throws IOException if the folder cannot be read
     * @should choose first confined file sorted by name
     */
    public static Optional<Path> locateAvatarFile(Path folder, String userId) throws IOException {
        if (userId == null || !USER_ID.matcher(userId).matches()) {
            throw new InvalidMediaFileNameException("User id is not numeric");
        }
        String baseName = AVATAR_BASE_NAME_PREFIX + userId;
        for (String name : MediaPaths.listNames(folder)) {
            if (FilenameUtils.getBaseName(name).equals(baseName)) {
                Optional<Path> path = MediaPaths.confine(folder, List.of(name));
                if (path.isPresent()) {
                    return path;
                }
            }
        }
        return Optional.empty();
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
