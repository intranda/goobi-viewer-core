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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.apache.commons.io.FilenameUtils;
import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.api.rest.v1.records.media.RecordsFilesImageResource;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.AccessContext;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpSession;

class MediaFileResolverIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String IP_ADDRESS = "192.0.2.1";
    private static final String NAME_NOT_INDEXED = "unbekannt_98.jpg";
    private static final String TEI_FILE = "mediatest_open_de.xml";
    private static final String TASK_ID = "task1";
    private static final String RESOURCE_NAME = "anlage.txt";

    @TempDir
    private Path downloadFolder;
    @TempDir
    private Path outsideFolder;

    private MediaIndexLookup lookup;
    private MediaFileResolver resolver;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Mockito.doReturn(downloadFolder.toString()).when(config).getDownloadFolder("resource");
        DataManager.getInstance().injectConfiguration(config);
        lookup = Mockito.spy(new MediaIndexLookup(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)));
        resolver = new MediaFileResolver(lookup, new MediaAccessDecider());
    }

    static Stream<String> openPageNames() {
        return MediaTestRecords.OPEN_PAGE_NAMES.stream();
    }

    private static AccessContext anonymous() {
        return new AccessContext(null, null, IP_ADDRESS, Optional.empty());
    }

    private static Method infoMethod() throws NoSuchMethodException {
        return RecordsFilesImageResource.class.getMethod("getInfoAsJson");
    }

    private static String encode(String name) {
        return URLEncoder.encode(name, StandardCharsets.UTF_8);
    }

    private static MediaRequest request(String pi, MediaFileKind kind, String rawParam) throws NoSuchMethodException {
        return new MediaRequest(pi, kind, rawParam, Map.of(), kind == MediaFileKind.PAGE_IMAGE ? infoMethod() : null, anonymous());
    }

    private static MediaRequest languageRequest(String pi, MediaFileKind kind, String rawParam, String language) {
        return new MediaRequest(pi, kind, rawParam, Map.of(), null, anonymous(), false, language);
    }

    private ResolvedMediaFile resolveImage(String pi, String name) throws Exception {
        return resolver.resolve(request(pi, MediaFileKind.PAGE_IMAGE, encode(name)));
    }

    private void assertNotFound(MediaRequest req) {
        MediaFileNotFoundException e = assertThrows(MediaFileNotFoundException.class, () -> resolver.resolve(req));
        assertFalse(e.getMessage().contains("/"));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve every real world name to its file
     */
    @ParameterizedTest
    @MethodSource("openPageNames")
    void resolve_shouldResolveEveryRealWorldNameToItsFile(String name) throws Exception {
        Path mediaFolder = DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        for (String raw : List.of(encode(name), encode(name).replace("+", "%20"))) {
            ResolvedMediaFile resolved = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, raw));
            assertEquals(List.of(name), resolved.indexedNames(), raw);
            assertEquals(mediaFolder.resolve(name), resolved.path(), raw);
            assertTrue(resolved.granted(), raw);
        }
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies require image privileges without pdf download for pdf page image on image routes of both api versions
     */
    @Test
    void resolve_shouldRequireImagePrivilegesWithoutPdfDownloadForPdfPageImageOnImageRoutesOfBothApiVersions() throws Exception {
        Class<?> v2 = io.goobi.viewer.api.rest.v2.records.media.RecordsFilesImageResource.class;
        Class<?>[] imageParams = { String.class, String.class, String.class, String.class, String.class };
        Map<Method, String[]> expected = Map.of(
                infoMethod(), new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES },
                v2.getMethod("getInfoAsJson"), new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES },
                RecordsFilesImageResource.class.getMethod("getImage", imageParams), new String[] { IPrivilegeHolder.PRIV_VIEW_THUMBNAILS },
                v2.getMethod("getImage", imageParams), new String[] { IPrivilegeHolder.PRIV_VIEW_THUMBNAILS });
        String raw = encode(MediaTestRecords.NAME_DOWNLOAD_RESOURCE);
        Map<String, String> thumbnail =
                Map.of("region", "full", "size", DataManager.getInstance().getConfiguration().getThumbnailImageAccessMaxWidth() + ",");
        for (Map.Entry<Method, String[]> entry : expected.entrySet()) {
            ResolvedMediaFile resolved = resolver.resolve(
                    new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, raw, thumbnail, entry.getKey(), anonymous()));
            assertArrayEquals(entry.getValue(), resolved.requiredPrivileges().getPrivileges(null), entry.getKey().toString());
        }
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies use indexed name for path
     */
    @Test
    void resolve_shouldUseIndexedNameForPath() throws Exception {
        ResolvedMediaFile resolved = resolveImage(MediaTestRecords.FALLBACK_PI, MediaTestRecords.NAME_FALLBACK_INDEXED);
        assertEquals(List.of(MediaTestRecords.NAME_FALLBACK_INDEXED), resolved.indexedNames());
        assertEquals(MediaTestRecords.NAME_FALLBACK_DISK, resolved.path().getFileName().toString());
        assertTrue(resolved.granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found for name not in index
     */
    @Test
    void resolve_shouldThrowNotFoundForNameNotInIndex() throws Exception {
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, encode(NAME_NOT_INDEXED)));
        assertNotFound(request("mediatest_unknown", MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_SPACE)));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found for name of other record
     */
    @Test
    void resolve_shouldThrowNotFoundForNameOfOtherRecord() throws Exception {
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_FALLBACK_INDEXED)));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_GROUP_THUMBNAIL)));
        assertNotFound(request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_UMLAUT)));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found for indexed name missing on disk
     */
    @Test
    void resolve_shouldThrowNotFoundForIndexedNameMissingOnDisk() throws Exception {
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_MISSING_ON_DISK, false).isPresent());
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_MISSING_ON_DISK)));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found for file on disk not in index
     */
    @Test
    void resolve_shouldThrowNotFoundForFileOnDiskNotInIndex() throws Exception {
        Path mediaFolder = DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        assertTrue(Files.isRegularFile(mediaFolder.resolve(MediaTestRecords.NAME_ON_DISK_NOT_INDEXED)));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_ON_DISK_NOT_INDEXED)));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve each part of page range
     */
    @Test
    void resolve_shouldResolveEachPartOfPageRange() throws Exception {
        List<String> names = List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_COMMA, MediaTestRecords.NAME_UMLAUT);
        String raw = names.stream().map(MediaFileResolverIT::encode).collect(Collectors.joining("$"));

        ResolvedMediaFile resolved = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, raw));

        assertEquals(names, resolved.indexedNames());
        assertEquals(names, resolved.paths().stream().map(p -> p.getFileName().toString()).toList());
        assertTrue(resolved.granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve page pdf part whose name contains a plus sign
     */
    @Test
    void resolve_shouldResolvePagePdfPartWhoseNameContainsAPlusSign() throws Exception {
        ResolvedMediaFile single = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, encode(MediaTestRecords.NAME_PLUS)));
        assertEquals(List.of(MediaTestRecords.NAME_PLUS), single.paths().stream().map(p -> p.getFileName().toString()).toList());
        assertTrue(single.granted());

        List<String> names = List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_PLUS);
        String raw = names.stream().map(MediaFileResolverIT::encode).collect(Collectors.joining("$"));
        ResolvedMediaFile range = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, raw));
        assertEquals(names, range.indexedNames());
        assertEquals(names, range.paths().stream().map(p -> p.getFileName().toString()).toList());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies decide each part of page pdf with the privileges of its file type
     */
    @Test
    void resolve_shouldDecideEachPartOfPagePdfWithThePrivilegesOfItsFileType() throws Exception {
        MediaAccessDecider decider = Mockito.spy(new MediaAccessDecider());
        ArgumentCaptor<IndexMatch> matches = ArgumentCaptor.forClass(IndexMatch.class);
        ArgumentCaptor<RequiredPrivileges> decided = ArgumentCaptor.forClass(RequiredPrivileges.class);
        String raw = encode(MediaTestRecords.NAME_COMMA) + "$" + encode(MediaTestRecords.NAME_DOWNLOAD_RESOURCE);

        ResolvedMediaFile resolved = new MediaFileResolver(lookup, decider).resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, raw));

        assertEquals(List.of(MediaTestRecords.NAME_COMMA, MediaTestRecords.NAME_DOWNLOAD_RESOURCE), resolved.indexedNames());
        Mockito.verify(decider, Mockito.times(2)).decide(Mockito.any(), matches.capture(), decided.capture());
        assertEquals(MediaTestRecords.NAME_COMMA, matches.getAllValues().get(0).indexedName());
        assertEquals(List.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF),
                List.of(decided.getAllValues().get(0).getPrivileges(DocType.PAGE)));
        assertEquals(List.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES),
                List.of(decided.getAllValues().get(1).getPrivileges(DocType.PAGE)));
        assertEquals(List.of(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES),
                List.of(decided.getAllValues().get(1).getPrivileges(DocType.DOWNLOAD_RESOURCE)));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies require download ticket if any part of page range requires one
     */
    @Test
    void resolve_shouldRequireDownloadTicketIfAnyPartOfPageRangeRequiresOne() throws Exception {
        MediaAccessDecider decider = Mockito.spy(new MediaAccessDecider());
        Mockito.doReturn(AccessPermission.granted(), AccessPermission.granted().setDownloadTicketRequired(true))
                .when(decider)
                .decide(Mockito.any(), Mockito.any(), Mockito.any());
        String raw = encode(MediaTestRecords.NAME_SPACE) + "$" + encode(MediaTestRecords.NAME_COMMA);

        ResolvedMediaFile resolved = new MediaFileResolver(lookup, decider).resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, raw));

        assertTrue(resolved.granted());
        assertTrue(resolved.access().isDownloadTicketRequired());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found if any part is unknown
     */
    @Test
    void resolve_shouldThrowNotFoundIfAnyPartIsUnknown() throws Exception {
        String raw = encode(MediaTestRecords.NAME_SPACE) + "$" + encode(NAME_NOT_INDEXED) + "$" + encode(MediaTestRecords.NAME_COMMA);
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, raw));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies deduplicate and limit parts of page range
     */
    @Test
    void resolve_shouldDeduplicateAndLimitPartsOfPageRange() throws Exception {
        String space = encode(MediaTestRecords.NAME_SPACE);
        String comma = encode(MediaTestRecords.NAME_COMMA);
        ResolvedMediaFile resolved =
                resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, space + "$" + comma + "$" + space + "$" + comma));
        assertEquals(List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_COMMA), resolved.indexedNames());
        assertEquals(2, resolved.paths().size());

        String maxParts = String.join("$", Collections.nCopies(MediaFileResolver.MAX_PDF_PARTS, space));
        assertEquals(1, resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, maxParts)).paths().size());
        MediaRequest tooMany = request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, maxParts + "$" + comma);
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(tooMany));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found if indexed file does not fit kind
     */
    @Test
    void resolve_shouldThrowNotFoundIfIndexedFileDoesNotFitKind() throws Exception {
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.OBJECT_3D, encode(MediaTestRecords.NAME_TIF)));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.AUDIO, encode(MediaTestRecords.NAME_SPACE)));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.VIDEO, encode(MediaTestRecords.NAME_SPACE)));
        assertNotFound(request(MediaTestRecords.AV_PI, MediaFileKind.VIDEO, encode(MediaTestRecords.NAME_AUDIO_MP3)));
        assertNotFound(request(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, encode(MediaTestRecords.NAME_VIDEO_MP4)));
        assertNotFound(request(MediaTestRecords.AV_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_VIDEO_MP4)));
        assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_OBJECT)));

        assertTrue(resolver.resolve(request(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, encode(MediaTestRecords.NAME_AUDIO_MP3))).granted());
        assertTrue(resolver.resolve(request(MediaTestRecords.AV_PI, MediaFileKind.VIDEO, encode(MediaTestRecords.NAME_VIDEO_WEBM))).granted());
        assertTrue(resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D, encode(MediaTestRecords.NAME_OBJECT))).granted());
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.MEDIA_DOWNLOAD, MediaTestRecords.NAME_DOWNLOAD_RESOURCE))
                .granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies skip base name candidate listed for other page
     */
    @Test
    void resolve_shouldSkipBaseNameCandidateListedForOtherPage() throws Exception {
        MediaRequest req = request(MediaTestRecords.FALLBACK_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_FALLBACK_INDEXED));
        Mockito.doReturn(Optional.of(List.of(recordDocument("other-page", SolrConstants.FILENAME, "00000001.JPG"))))
                .when(lookup)
                .findRecordFileDocuments(MediaTestRecords.FALLBACK_PI);
        assertNotFound(req);

        // An incomplete list of indexed files disables the fallback
        Mockito.doReturn(Optional.empty()).when(lookup).findRecordFileDocuments(MediaTestRecords.FALLBACK_PI);
        assertNotFound(req);
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies query record files once per resolution
     */
    @Test
    void resolve_shouldQueryRecordFilesOncePerResolution() throws Exception {
        IndexMatch fallback =
                lookup.find(MediaTestRecords.FALLBACK_PI, MediaFileKind.PAGE_PDF, MediaTestRecords.NAME_FALLBACK_INDEXED, false).orElseThrow();
        Mockito.doReturn(Optional.of(fallback))
                .when(lookup)
                .find(eq(MediaTestRecords.FALLBACK_PI), eq(MediaFileKind.PAGE_PDF), startsWith("p"), anyBoolean());
        String raw = IntStream.rangeClosed(1, MediaFileResolver.MAX_PDF_PARTS).mapToObj(i -> "p" + i + ".tif").collect(Collectors.joining("$"));

        ResolvedMediaFile resolved = resolver.resolve(request(MediaTestRecords.FALLBACK_PI, MediaFileKind.PAGE_PDF, raw));

        assertEquals(MediaFileResolver.MAX_PDF_PARTS, resolved.paths().size());
        assertTrue(resolved.paths().stream().allMatch(path -> path.endsWith(MediaTestRecords.NAME_FALLBACK_DISK)));
        verify(lookup, times(1)).findRecordFileDocuments(MediaTestRecords.FALLBACK_PI);
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies derive media download privilege from requested name
     */
    @Test
    void resolve_shouldDeriveMediaDownloadPrivilegeFromRequestedName() throws Exception {
        ResolvedMediaFile image = resolver.resolve(new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.MEDIA_DOWNLOAD,
                encode(MediaTestRecords.NAME_SPACE), Map.of("filename", "x.pdf"), null, anonymous()));
        assertTrue(image.requiredPrivileges().contains(IPrivilegeHolder.PRIV_DOWNLOAD_IMAGES));
        ResolvedMediaFile pdf = resolver.resolve(new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.MEDIA_DOWNLOAD,
                MediaTestRecords.NAME_DOWNLOAD_RESOURCE, Map.of("filename", "x.jpg"), null, anonymous()));
        assertTrue(pdf.requiredPrivileges().contains(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES));
        assertFalse(pdf.requiredPrivileges().contains(IPrivilegeHolder.PRIV_DOWNLOAD_IMAGES));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies return denied access for restricted record
     */
    @Test
    void resolve_shouldReturnDeniedAccessForRestrictedRecord() throws Exception {
        ResolvedMediaFile image = resolveImage(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE);
        assertFalse(image.granted());
        assertFalse(image.zoomAllowed());
        assertEquals(MediaTestRecords.NAME_SPACE, image.path().getFileName().toString());

        String range = encode(MediaTestRecords.NAME_SPACE) + "$" + encode(MediaTestRecords.NAME_COMMA);
        assertFalse(resolver.resolve(request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.PAGE_PDF, range)).granted());
        assertFalse(resolver.resolve(languageRequest(MediaTestRecords.RESTRICTED_PI, MediaFileKind.TEI,
                encode(MediaTestRecords.RESTRICTED_PI + "_de.xml"), "de")).granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies confine non indexed kinds to folder
     */
    @Test
    void resolve_shouldConfineNonIndexedKindsToFolder() throws Exception {
        ResolvedMediaFile tei = resolver.resolve(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, encode(TEI_FILE), "de"));
        assertEquals(DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, DataManager.getInstance().getConfiguration().getTeiFolder())
                .resolve(TEI_FILE), tei.path());
        assertTrue(tei.granted());
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, MediaTestRecords.NAME_SOURCE_FILE)).granted());

        for (String raw : List.of("..", "..%2F" + TEI_FILE, "..%5C" + TEI_FILE)) {
            MediaRequest req = languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, raw, "de");
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(req), raw);
        }
        MediaRequest sourceEscape = request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, "..%2F..%2Fmedia%2Fmediatest_open%2Fseite+01.jpg");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(sourceEscape));
        assertNotFound(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, "fehlt.xml", "de"));

        Path taskFolder = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI).resolve(TASK_ID));
        Files.writeString(taskFolder.resolve(RESOURCE_NAME), "content");
        Path outside = Files.writeString(outsideFolder.resolve("geheim.txt"), "secret");
        Files.createSymbolicLink(taskFolder.resolve("link.txt"), outside);

        ResolvedMediaFile resource =
                resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/" + RESOURCE_NAME));
        assertEquals(taskFolder.resolve(RESOURCE_NAME), resource.path());
        assertTrue(resource.granted());
        MediaRequest dotDot = request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/../../" + RESOURCE_NAME);
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(dotDot));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/link.txt"));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID));
    }

    private static MediaRequest mediaRequest(String pi, MediaFileKind kind, String name, String format, AccessContext access) {
        Map<String, String> params = format != null ? Map.of(MediaFileResolver.PARAM_MEDIA_FORMAT, format) : Map.of();
        return new MediaRequest(pi, kind, encode(name), params, null, access);
    }

    private String mediaType(MediaFileKind kind, String name, String format) throws Exception {
        return resolver.resolve(mediaRequest(MediaTestRecords.AV_PI, kind, name, format, anonymous())).mediaType();
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies take media type of audio and video files from index
     */
    @Test
    void resolve_shouldTakeMediaTypeOfAudioAndVideoFilesFromIndex() throws Exception {
        assertEquals("audio/mpeg", mediaType(MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_MP3, "mpeg"));
        assertEquals("audio/mpeg", mediaType(MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_MP3, "mp3"));
        assertEquals("audio/mpeg", mediaType(MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_MP3, "MPEG"));
        assertEquals("audio/mpeg", mediaType(MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_MP3, null));
        assertEquals("audio/ogg", mediaType(MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_OGG, "ogg"));
        assertEquals("video/mp4", mediaType(MediaFileKind.VIDEO, MediaTestRecords.NAME_VIDEO_MP4, "mp4"));
        assertEquals("video/webm", mediaType(MediaFileKind.VIDEO, MediaTestRecords.NAME_VIDEO_WEBM, "webm"));
        assertNull(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, MediaTestRecords.NAME_SOURCE_FILE)).mediaType());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw invalid name for media format of other type
     */
    @Test
    void resolve_shouldThrowInvalidNameForMediaFormatOfOtherType() {
        for (String[] request : List.of(new String[] { MediaTestRecords.NAME_AUDIO_MP3, "ogg" }, new String[] { MediaTestRecords.NAME_AUDIO_MP3,
                "html" }, new String[] { MediaTestRecords.NAME_AUDIO_OGG, "mp4" })) {
            MediaRequest req = mediaRequest(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, request[0], request[1], anonymous());
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(req), request[1]);
        }
        MediaRequest video = mediaRequest(MediaTestRecords.AV_PI, MediaFileKind.VIDEO, MediaTestRecords.NAME_VIDEO_MP4, "webm", anonymous());
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(video));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw invalid name for malformed media format
     */
    @Test
    void resolve_shouldThrowInvalidNameForMalformedMediaFormat() throws Exception {
        for (String format : List.of("text/html", "audio/mpeg", "mp\\eg", "mp\neg", "mp\0eg", "mp eg", "", "..", "-mpeg", "m".repeat(65))) {
            MediaRequest req = mediaRequest(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_MP3, format, anonymous());
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(req), format);
        }
        verify(lookup, Mockito.never()).find(anyString(), Mockito.any(), anyString(), anyBoolean());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies not reuse cached media type for other format
     */
    @Test
    void resolve_shouldNotReuseCachedMediaTypeForOtherFormat() throws Exception {
        AccessContext access = new AccessContext(TestUtils.mockHttpSession(), null, IP_ADDRESS, Optional.empty());
        MediaRequest ogg = mediaRequest(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_OGG, "ogg", access);
        assertEquals("audio/ogg", resolver.resolve(ogg).mediaType());
        // the second resolution of the same request comes from the session cache and keeps the media type
        assertEquals("audio/ogg", resolver.resolve(ogg).mediaType());
        verify(lookup, times(1)).find(eq(MediaTestRecords.AV_PI), eq(MediaFileKind.AUDIO), anyString(), anyBoolean());

        MediaRequest mpeg = mediaRequest(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_OGG, "mpeg", access);
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(mpeg));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies confine external resource to task folder
     */
    @Test
    void resolve_shouldConfineExternalResourceToTaskFolder() throws Exception {
        Path recordFolder = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI));
        Path taskFolder = Files.createDirectories(recordFolder.resolve(TASK_ID));
        Path otherTask = Files.createDirectories(recordFolder.resolve("task2"));
        Files.writeString(taskFolder.resolve(RESOURCE_NAME), "content");
        Files.writeString(otherTask.resolve("fremd.txt"), "other task");
        Files.createSymbolicLink(taskFolder.resolve("fremd.txt"), otherTask.resolve("fremd.txt"));
        Files.createSymbolicLink(taskFolder.resolve("aufgabe2"), otherTask);
        Files.createSymbolicLink(recordFolder.resolve("task3"), taskFolder);

        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/" + RESOURCE_NAME)).granted());
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, "task2/fremd.txt")).granted());
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/fremd.txt"));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/aufgabe2/fremd.txt"));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, "task3/" + RESOURCE_NAME));
        for (String raw : List.of(TASK_ID + "/..%2F" + RESOURCE_NAME, "%2E%2E/" + MediaTestRecords.OPEN_PI + "/" + RESOURCE_NAME,
                TASK_ID + "/a%2F" + RESOURCE_NAME)) {
            MediaRequest req = request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, raw);
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(req), raw);
        }
    }

    private Path useSourceFolder(Path folder) throws Exception {
        Mockito.doReturn(folder.toString()).when(DataManager.getInstance().getConfiguration()).getOrigContentFolder();
        return Files.createDirectories(folder.resolve(MediaTestRecords.OPEN_PI));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies deny source and external resource before looking for the file
     */
    @Test
    void resolve_shouldDenySourceAndExternalResourceBeforeLookingForTheFile() throws Exception {
        for (MediaRequest req : List.of(request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.SOURCE, "fehlt.pdf"),
                request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.SOURCE, MediaTestRecords.NAME_SOURCE_FILE),
                request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/fehlt.txt"))) {
            ResolvedMediaFile resolved = resolver.resolve(req);
            assertFalse(resolved.granted(), req.rawParam());
            assertTrue(resolved.paths().isEmpty(), req.rawParam());
        }
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found for symlinked file of streamed kind
     */
    @Test
    void resolve_shouldThrowNotFoundForSymlinkedFileOfStreamedKind() throws Exception {
        Path sourceFolder = useSourceFolder(outsideFolder.resolve("source"));
        Files.writeString(sourceFolder.resolve("mets.xml"), "<mets/>");
        Files.createSymbolicLink(sourceFolder.resolve("link.xml"), sourceFolder.resolve("mets.xml"));
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, "mets.xml")).granted());
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, "link.xml"));

        Path taskFolder = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI).resolve(TASK_ID));
        Files.writeString(taskFolder.resolve(RESOURCE_NAME), "content");
        Files.createSymbolicLink(taskFolder.resolve("link.txt"), taskFolder.resolve(RESOURCE_NAME));
        Files.createDirectories(taskFolder.resolve("sub"));
        Files.createSymbolicLink(taskFolder.resolve("sublink"), taskFolder.resolve("sub"));
        Files.writeString(taskFolder.resolve("sub").resolve(RESOURCE_NAME), "content");
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/sub/" + RESOURCE_NAME))
                .granted());
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/link.txt"));
        // A linked folder inside the task folder is no reason to refuse the file, as long as the file stays inside the task folder
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/sublink/" + RESOURCE_NAME))
                .granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve streamed files in linked record folder
     */
    @Test
    void resolve_shouldResolveStreamedFilesInLinkedRecordFolder() throws Exception {
        Path sourceRoot = outsideFolder.resolve("source");
        Path realSource = Files.createDirectories(sourceRoot.resolve(MediaTestRecords.OPEN_PI + "_real"));
        Files.writeString(realSource.resolve("mets.xml"), "<mets/>");
        Mockito.doReturn(sourceRoot.toString()).when(DataManager.getInstance().getConfiguration()).getOrigContentFolder();
        Files.createSymbolicLink(sourceRoot.resolve(MediaTestRecords.OPEN_PI), Path.of(MediaTestRecords.OPEN_PI + "_real"));
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, "mets.xml")).granted());

        Path mediaRoot = outsideFolder.resolve("media");
        Path realMedia = Files.createDirectories(mediaRoot.resolve(MediaTestRecords.AV_PI + "_real"));
        Files.copy(DataFileTools.getDataFolder(MediaTestRecords.AV_PI, DataManager.getInstance().getConfiguration().getMediaFolder())
                .resolve(MediaTestRecords.NAME_VIDEO_WEBM), realMedia.resolve(MediaTestRecords.NAME_VIDEO_WEBM));
        Mockito.doReturn(mediaRoot.toString()).when(DataManager.getInstance().getConfiguration()).getMediaFolder();
        Files.createSymbolicLink(mediaRoot.resolve(MediaTestRecords.AV_PI), Path.of(MediaTestRecords.AV_PI + "_real"));
        assertTrue(resolver.resolve(request(MediaTestRecords.AV_PI, MediaFileKind.MEDIA_DOWNLOAD, MediaTestRecords.NAME_VIDEO_WEBM)).granted());

        Path realTasks = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI + "_real").resolve(TASK_ID));
        Files.writeString(realTasks.resolve(RESOURCE_NAME), "content");
        Files.createSymbolicLink(downloadFolder.resolve(MediaTestRecords.OPEN_PI), Path.of(MediaTestRecords.OPEN_PI + "_real"));
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/" + RESOURCE_NAME)).granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies not cache external resources
     */
    @Test
    void resolve_shouldNotCacheExternalResources() throws Exception {
        Path recordFolder = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI));
        Path taskFolder = Files.createDirectories(recordFolder.resolve(TASK_ID));
        Files.writeString(taskFolder.resolve(RESOURCE_NAME), "content");
        MediaRequest req = new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/" + RESOURCE_NAME, Map.of(),
                null, new AccessContext(TestUtils.mockHttpSession(), null, IP_ADDRESS, Optional.empty()));
        assertTrue(resolver.resolve(req).granted());

        // A task folder replaced by a symbolic link still contains the file, but must not be used any more
        Path moved = Files.move(taskFolder, recordFolder.resolve("task1-moved"));
        Files.createSymbolicLink(taskFolder, moved);
        assertNotFound(req);
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve media download of audio and video derivatives
     */
    @Test
    void resolve_shouldResolveMediaDownloadOfAudioAndVideoDerivatives() throws Exception {
        for (String name : List.of(MediaTestRecords.NAME_VIDEO_WEBM, MediaTestRecords.NAME_AUDIO_OGG, MediaTestRecords.NAME_VIDEO_MP4)) {
            ResolvedMediaFile resolved = resolver.resolve(request(MediaTestRecords.AV_PI, MediaFileKind.MEDIA_DOWNLOAD, encode(name)));
            assertTrue(resolved.granted(), name);
            assertEquals(name, resolved.path().getFileName().toString());
            assertTrue(resolved.requiredPrivileges().contains(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES), name);
        }
        assertNotFound(request(MediaTestRecords.AV_PI, MediaFileKind.MEDIA_DOWNLOAD, "ton.wav"));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve media download of image format files
     */
    @Test
    void resolve_shouldResolveMediaDownloadOfImageFormatFiles() throws Exception {
        ResolvedMediaFile resolved =
                resolver.resolve(request(MediaTestRecords.GROUP_VOLUME_OPEN_PI, MediaFileKind.MEDIA_DOWNLOAD, MediaTestRecords.NAME_GROUP_THUMBNAIL));
        assertTrue(resolved.granted());
        assertEquals(MediaTestRecords.NAME_GROUP_THUMBNAIL, resolved.path().getFileName().toString());
        assertTrue(resolved.requiredPrivileges().contains(IPrivilegeHolder.PRIV_DOWNLOAD_IMAGES));
        assertEquals(1, resolved.requiredPrivileges().getPrivileges(null).length);
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies accept customer file names in file profile only
     */
    @Test
    void resolve_shouldAcceptCustomerFileNamesInFileProfileOnly() throws Exception {
        Path sourceFolder = useSourceFolder(outsideFolder.resolve("source"));
        for (String[] name : List.of(new String[] { "a+b.pdf", "a%2Bb.pdf" }, new String[] { "50%.pdf", "50%25.pdf" },
                new String[] { "x:y.pdf", "x:y.pdf" }, new String[] { "a$b.pdf", "a$b.pdf" })) {
            Files.writeString(sourceFolder.resolve(name[0]), name[0]);
            ResolvedMediaFile resolved = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, name[1]));
            assertEquals(sourceFolder.resolve(name[0]), resolved.path(), name[0]);
        }
        for (String raw : List.of("50%25.jpg", "x:y.jpg", "a$b.jpg")) {
            MediaRequest req = request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, raw);
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(req), raw);
        }
    }

    /**
     * @see MediaFileResolver#locateModelCompanions(ResolvedMediaFile)
     * @verifies list companion files of model only
     */
    @Test
    void locateModelCompanions_shouldListCompanionFilesOfModelOnly() throws Exception {
        ResolvedMediaFile model =
                resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.MEDIA_DOWNLOAD, encode(MediaTestRecords.NAME_OBJECT)));
        Path folder = DataFileTools.getDataFolder(MediaTestRecords.OBJECT_PI, DataManager.getInstance().getConfiguration().getMediaFolder())
                .resolve(MediaTestRecords.NAME_OBJECT_FOLDER);
        assertEquals(List.of(folder.resolve(MediaTestRecords.NAME_OBJECT_MATERIAL), folder.resolve(MediaTestRecords.NAME_OBJECT_TEXTURE)),
                resolver.locateModelCompanions(model));

        // A companion that is listed as file of the record is left out
        Mockito.doReturn(Optional.of(List.of(recordDocument("other-page", SolrConstants.FILENAME, MediaTestRecords.NAME_OBJECT_TEXTURE))))
                .when(lookup)
                .findRecordFileDocuments(MediaTestRecords.OBJECT_PI);
        assertEquals(List.of(folder.resolve(MediaTestRecords.NAME_OBJECT_MATERIAL)), resolver.locateModelCompanions(model));
    }

    /**
     * @see MediaFileResolver#locateModelCompanions(ResolvedMediaFile)
     * @verifies return empty list for file other than model
     */
    @Test
    void locateModelCompanions_shouldReturnEmptyListForFileOtherThanModel() throws Exception {
        ResolvedMediaFile pdf =
                resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.MEDIA_DOWNLOAD, MediaTestRecords.NAME_DOWNLOAD_RESOURCE));
        assertTrue(resolver.locateModelCompanions(pdf).isEmpty());
        ResolvedMediaFile object =
                resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D, encode(MediaTestRecords.NAME_OBJECT)));
        assertTrue(resolver.locateModelCompanions(object).isEmpty());
    }

    /**
     * @see MediaFileResolver#locateModelCompanions(ResolvedMediaFile)
     * @verifies leave out companion files that are symbolic links
     */
    @Test
    void locateModelCompanions_shouldLeaveOutCompanionFilesThatAreSymbolicLinks() throws Exception {
        Path original = DataFileTools.getDataFolder(MediaTestRecords.OBJECT_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        Path mediaRoot = outsideFolder.resolve("media");
        Path recordFolder = Files.createDirectories(mediaRoot.resolve(MediaTestRecords.OBJECT_PI));
        Path companions = Files.createDirectories(recordFolder.resolve(MediaTestRecords.NAME_OBJECT_FOLDER));
        Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT), recordFolder.resolve(MediaTestRecords.NAME_OBJECT));
        Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT_FOLDER).resolve(MediaTestRecords.NAME_OBJECT_MATERIAL),
                companions.resolve(MediaTestRecords.NAME_OBJECT_MATERIAL));
        Files.createSymbolicLink(companions.resolve(MediaTestRecords.NAME_OBJECT_TEXTURE),
                companions.resolve(MediaTestRecords.NAME_OBJECT_MATERIAL));
        Mockito.doReturn(mediaRoot.toString()).when(DataManager.getInstance().getConfiguration()).getMediaFolder();

        ResolvedMediaFile model =
                resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.MEDIA_DOWNLOAD, encode(MediaTestRecords.NAME_OBJECT)));
        assertEquals(List.of(companions.resolve(MediaTestRecords.NAME_OBJECT_MATERIAL)), resolver.locateModelCompanions(model));
    }

    /**
     * @see MediaFileResolver#mediaType(MediaFileKind, IndexMatch, String)
     * @verifies derive type from mimetype or format field
     */
    @Test
    void mediaType_shouldDeriveTypeFromMimetypeOrFormatField() {
        SolrDocument main = recordDocument("1", SolrConstants.FILENAME, "x.mp3");
        main.setField(SolrConstants.MIMETYPE, "Audio/MPEG");
        SolrDocument video = recordDocument("2", SolrConstants.FILENAME, "x.mp3");
        video.setField(SolrConstants.MIMETYPE, "video/mp4");
        SolrDocument format = recordDocument("3", SolrConstants.FILENAME_OGG, "x.mp3");
        IndexMatch match = new IndexMatch("x.mp3", List.of(video, main, format));

        assertEquals("audio/mpeg", MediaFileResolver.mediaType(MediaFileKind.AUDIO, match, null));
        assertEquals("audio/mpeg", MediaFileResolver.mediaType(MediaFileKind.AUDIO, match, "mpeg3"));
        assertEquals("audio/ogg", MediaFileResolver.mediaType(MediaFileKind.AUDIO, match, "ogg"));
        assertEquals("video/mp4", MediaFileResolver.mediaType(MediaFileKind.VIDEO, match, "mp4"));
        assertEquals("video/ogg", MediaFileResolver.mediaType(MediaFileKind.VIDEO, match, "ogg"));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileResolver.mediaType(MediaFileKind.VIDEO, match, "mpeg"));
        assertNull(MediaFileResolver.mediaType(MediaFileKind.AUDIO, new IndexMatch("y.mp3", List.of(main)), null));
    }

    /**
     * @see MediaFileResolver#mediaType(MediaFileKind, IndexMatch, String)
     * @verifies derive subtype from extension for bare main type
     */
    @Test
    void mediaType_shouldDeriveSubtypeFromExtensionForBareMainType() {
        SolrDocument audio = recordDocument("1", SolrConstants.FILENAME, "x.mp3");
        audio.setField(SolrConstants.MIMETYPE, "audio");
        SolrDocument video = recordDocument("2", SolrConstants.FILENAME, "y.webm");
        video.setField(SolrConstants.MIMETYPE, " Video ");

        assertEquals("audio/mpeg", MediaFileResolver.mediaType(MediaFileKind.AUDIO, new IndexMatch("x.mp3", List.of(audio)), null));
        assertEquals("audio/mpeg", MediaFileResolver.mediaType(MediaFileKind.AUDIO, new IndexMatch("x.mp3", List.of(audio)), "mp3"));
        assertEquals("video/webm", MediaFileResolver.mediaType(MediaFileKind.VIDEO, new IndexMatch("y.webm", List.of(video)), "webm"));
        assertNull(MediaFileResolver.mediaType(MediaFileKind.VIDEO, new IndexMatch("x.mp3", List.of(audio)), null));
    }

    /**
     * @see MediaFileResolver#fitsKind(MediaFileKind, IndexMatch)
     * @verifies accept page images with jpe extension
     */
    @Test
    void fitsKind_shouldAcceptPageImagesWithJpeExtension() {
        IndexMatch match = new IndexMatch("00000001.jpe", List.of(recordDocument("1", SolrConstants.FILENAME, "00000001.jpe")));
        assertTrue(MediaFileResolver.fitsKind(MediaFileKind.PAGE_IMAGE, match));
        assertTrue(MediaFileResolver.fitsKind(MediaFileKind.PAGE_PDF, match));
        assertFalse(MediaFileResolver.fitsKind(MediaFileKind.AUDIO, match));
    }

    /**
     * @see MediaFileResolver#fitsKind(MediaFileKind, IndexMatch)
     * @verifies accept audio and video files with bare main mimetype
     */
    @Test
    void fitsKind_shouldAcceptAudioAndVideoFilesWithBareMainMimetype() {
        SolrDocument audio = recordDocument("1", SolrConstants.FILENAME, "x.mp3");
        audio.setField(SolrConstants.MIMETYPE, "audio");
        SolrDocument video = recordDocument("2", SolrConstants.FILENAME, "y.mp4");
        video.setField(SolrConstants.MIMETYPE, "video");

        assertTrue(MediaFileResolver.fitsKind(MediaFileKind.AUDIO, new IndexMatch("x.mp3", List.of(audio))));
        assertTrue(MediaFileResolver.fitsKind(MediaFileKind.VIDEO, new IndexMatch("y.mp4", List.of(video))));
    }

    /**
     * @see MediaFileResolver#fitsKind(MediaFileKind, IndexMatch)
     * @verifies reject bare mimetype of other main type
     */
    @Test
    void fitsKind_shouldRejectBareMimetypeOfOtherMainType() {
        SolrDocument audio = recordDocument("1", SolrConstants.FILENAME, "x.mp4");
        audio.setField(SolrConstants.MIMETYPE, "audio");
        SolrDocument image = recordDocument("2", SolrConstants.FILENAME, "y.mp4");
        image.setField(SolrConstants.MIMETYPE, "image");

        assertFalse(MediaFileResolver.fitsKind(MediaFileKind.VIDEO, new IndexMatch("x.mp4", List.of(audio))));
        assertFalse(MediaFileResolver.fitsKind(MediaFileKind.VIDEO, new IndexMatch("y.mp4", List.of(image))));
        assertFalse(MediaFileResolver.fitsKind(MediaFileKind.AUDIO, new IndexMatch("y.mp4", List.of(image))));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve 3d aux only inside model folder
     */
    @Test
    void resolve_shouldResolve3dAuxOnlyInsideModelFolder() throws Exception {
        String model = MediaTestRecords.NAME_OBJECT;
        String folder = MediaTestRecords.NAME_OBJECT_FOLDER;
        ResolvedMediaFile texture = resolver.resolve(
                request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, model + "/" + folder + "/" + MediaTestRecords.NAME_OBJECT_TEXTURE));
        Path mediaFolder = DataFileTools.getDataFolder(MediaTestRecords.OBJECT_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        assertEquals(mediaFolder.resolve(folder).resolve(MediaTestRecords.NAME_OBJECT_TEXTURE), texture.path());
        assertEquals(List.of(model), texture.indexedNames());
        assertTrue(texture.granted());

        String textureName = MediaTestRecords.NAME_OBJECT_TEXTURE;
        assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, model + "/andere/" + textureName));
        assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, "unbekannt.obj/unbekannt/" + textureName));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.OBJECT_3D_AUX, model + "/" + folder + "/" + textureName));
        assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, model));
        MediaRequest escape = request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, model + "/" + folder + "/../" + model);
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(escape));
        // A page image of the record is no companion file of the model
        assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, model + "/" + folder + "/" + model));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies reject 3d companions that are files of the record
     */
    @Test
    void resolve_shouldReject3dCompanionsThatAreFilesOfTheRecord() throws Exception {
        String notIndexed = MediaTestRecords.NAME_ON_DISK_NOT_INDEXED;
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.OBJECT_3D_AUX,
                encode(MediaTestRecords.NAME_SPACE) + "/" + encode("seite 01") + "/" + notIndexed));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.OBJECT_3D_AUX, encode(MediaTestRecords.NAME_SPACE) + "/" + notIndexed));
        assertNotFound(request(MediaTestRecords.FALLBACK_PI, MediaFileKind.OBJECT_3D_AUX,
                MediaTestRecords.NAME_FALLBACK_INDEXED + "/00000001/" + MediaTestRecords.NAME_FALLBACK_DISK));
        assertNotFound(request(MediaTestRecords.FALLBACK_PI, MediaFileKind.OBJECT_3D_AUX,
                MediaTestRecords.NAME_FALLBACK_INDEXED + "/" + MediaTestRecords.NAME_FALLBACK_DISK));
        assertNotFound(request(MediaTestRecords.AV_PI, MediaFileKind.OBJECT_3D_AUX,
                MediaTestRecords.NAME_VIDEO_MP4 + "/clip/" + MediaTestRecords.NAME_VIDEO_WEBM));
        assertNotFound(request(MediaTestRecords.AV_PI, MediaFileKind.OBJECT_3D_AUX,
                MediaTestRecords.NAME_VIDEO_MP4 + "/" + MediaTestRecords.NAME_VIDEO_WEBM));

        String model = MediaTestRecords.NAME_OBJECT;
        String texture = model + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/" + MediaTestRecords.NAME_OBJECT_TEXTURE;
        assertNotFound(
                request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, model + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/notiz.txt"));
        assertTrue(resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX,
                model + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/" + MediaTestRecords.NAME_OBJECT_MATERIAL)).granted());

        // Companion names that belong to indexed files of the record, compared ignoring case
        String flatTexture = model + "/" + MediaTestRecords.NAME_OBJECT_TEXTURE;
        for (SolrDocument doc : List.of(recordDocument("other-page", SolrConstants.FILENAME, "Textur.tif"),
                recordDocument("other-page", "FILENAME_WEBP", "TEXTUR.JPG"),
                recordDocument("group", SolrConstants.THUMBNAIL, MediaTestRecords.OBJECT_PI + "/" + MediaTestRecords.NAME_OBJECT_TEXTURE))) {
            Mockito.reset(lookup);
            Mockito.doReturn(Optional.of(List.of(doc))).when(lookup).findRecordFileDocuments(MediaTestRecords.OBJECT_PI);
            assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, texture));
            assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, flatTexture));
        }
        // An incomplete list of indexed files fails closed
        Mockito.reset(lookup);
        Mockito.doReturn(Optional.empty()).when(lookup).findRecordFileDocuments(MediaTestRecords.OBJECT_PI);
        assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, texture));
    }

    /**
     * Copies the 3D model and its companion files into a media folder below {@link #outsideFolder} and uses it as media folder.
     *
     * @return the media folder of the 3D record in the copy
     */
    private Path useObjectMediaCopy() throws Exception {
        Path original = DataFileTools.getDataFolder(MediaTestRecords.OBJECT_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        Path mediaRoot = outsideFolder.resolve("media");
        Path record = Files.createDirectories(mediaRoot.resolve(MediaTestRecords.OBJECT_PI));
        Path companionFolder = Files.createDirectories(record.resolve(MediaTestRecords.NAME_OBJECT_FOLDER));
        Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT_FOLDER).resolve(MediaTestRecords.NAME_OBJECT_TEXTURE),
                companionFolder.resolve(MediaTestRecords.NAME_OBJECT_TEXTURE));
        Mockito.doReturn(mediaRoot.toString()).when(DataManager.getInstance().getConfiguration()).getMediaFolder();
        return record;
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies find 3d model in its companion folder
     */
    @Test
    void resolve_shouldFind3dModelInItsCompanionFolder() throws Exception {
        Path original = DataFileTools.getDataFolder(MediaTestRecords.OBJECT_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        Path record = useObjectMediaCopy();
        Path model = record.resolve(MediaTestRecords.NAME_OBJECT_FOLDER).resolve(MediaTestRecords.NAME_OBJECT);
        Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT), model);
        ResolvedMediaFile resolved =
                resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D, encode(MediaTestRecords.NAME_OBJECT)));
        assertEquals(model, resolved.path());
        assertEquals(List.of(MediaTestRecords.NAME_OBJECT), resolved.indexedNames());

        // The model next to the companion folder takes precedence
        Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT), record.resolve(MediaTestRecords.NAME_OBJECT));
        assertEquals(record.resolve(MediaTestRecords.NAME_OBJECT),
                resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D, encode(MediaTestRecords.NAME_OBJECT))).path());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found for symlinked 3d model or companion
     */
    @Test
    void resolve_shouldThrowNotFoundForSymlinked3dModelOrCompanion() throws Exception {
        Path original = DataFileTools.getDataFolder(MediaTestRecords.OBJECT_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        Path record = useObjectMediaCopy();
        Path companionFolder = record.resolve(MediaTestRecords.NAME_OBJECT_FOLDER);
        Path realModel = Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT), record.resolve("real.obj"));
        Files.createSymbolicLink(record.resolve(MediaTestRecords.NAME_OBJECT), realModel);
        assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D, encode(MediaTestRecords.NAME_OBJECT)));
        assertThrows(MediaFileNotFoundException.class, () -> resolver.findModel(MediaTestRecords.OBJECT_PI, MediaTestRecords.NAME_OBJECT));

        Files.createSymbolicLink(companionFolder.resolve("link.jpg"), companionFolder.resolve(MediaTestRecords.NAME_OBJECT_TEXTURE));
        assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX,
                MediaTestRecords.NAME_OBJECT + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/link.jpg"));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies deny 3d companion before looking for it
     */
    @Test
    void resolve_shouldDeny3dCompanionBeforeLookingForIt() throws Exception {
        MediaAccessDecider decider = Mockito.spy(new MediaAccessDecider());
        Mockito.doReturn(AccessPermission.denied()).when(decider).decide(Mockito.any(), Mockito.any(), Mockito.any());
        MediaFileResolver denying = new MediaFileResolver(lookup, decider);
        String prefix = MediaTestRecords.NAME_OBJECT + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/";
        for (String name : List.of(MediaTestRecords.NAME_OBJECT_TEXTURE, "fehlt.jpg", "notiz.txt")) {
            ResolvedMediaFile resolved = denying.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, prefix + name));
            assertFalse(resolved.granted(), name);
            assertTrue(resolved.paths().isEmpty(), name);
        }
        Mockito.verify(lookup, Mockito.never()).findRecordFileDocuments(Mockito.anyString());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve 3d textures of texture formats but no active content
     */
    @Test
    void resolve_shouldResolve3dTexturesOfTextureFormatsButNoActiveContent() throws Exception {
        Path companionFolder = useObjectMediaCopy().resolve(MediaTestRecords.NAME_OBJECT_FOLDER);
        String prefix = MediaTestRecords.NAME_OBJECT + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/";
        for (String name : List.of("t.ktx2", "t.dds", "t.TGA", "t.exr", "t.basis", "t.bmp", "t.hdr", "t.ktx")) {
            Files.writeString(companionFolder.resolve(name), "x");
            assertEquals(companionFolder.resolve(name),
                    resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, prefix + name)).path(), name);
        }
        for (String name : List.of("t.svg", "t.html", "t.xml")) {
            Files.writeString(companionFolder.resolve(name), "<x/>");
            assertNotFound(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX, prefix + name));
        }
    }

    /**
     * @see MediaFileResolver#listObjectCompanions(ResolvedMediaFile)
     * @verifies list only companion files the companion route delivers
     */
    @Test
    void listObjectCompanions_shouldListOnlyCompanionFilesTheCompanionRouteDelivers() throws Exception {
        Path original = DataFileTools.getDataFolder(MediaTestRecords.OBJECT_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        Path record = useObjectMediaCopy();
        Path companionFolder = record.resolve(MediaTestRecords.NAME_OBJECT_FOLDER);
        Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT), record.resolve(MediaTestRecords.NAME_OBJECT));
        Files.writeString(record.resolve("modell.mtl"), "flat");
        Files.writeString(companionFolder.resolve("t.ktx2"), "x");
        Files.writeString(companionFolder.resolve("t.svg"), "<svg/>");
        Files.writeString(companionFolder.resolve(".hidden.jpg"), "x");
        Files.createDirectories(companionFolder.resolve("sub.jpg"));
        Files.createSymbolicLink(companionFolder.resolve("link.jpg"), companionFolder.resolve(MediaTestRecords.NAME_OBJECT_TEXTURE));
        Files.createSymbolicLink(companionFolder.resolve("out.jpg"), Files.writeString(outsideFolder.resolve("geheim.jpg"), "x"));
        String prefix = MediaTestRecords.NAME_OBJECT_FOLDER + "/";

        ResolvedMediaFile model =
                resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D, encode(MediaTestRecords.NAME_OBJECT)));
        // The flat material is listed below the companion folder, where the companion route finds it
        List<String> expected = List.of(prefix + "modell.mtl", prefix + "t.ktx2", prefix + MediaTestRecords.NAME_OBJECT_TEXTURE);
        assertEquals(expected, resolver.listObjectCompanions(model));
        for (String companion : expected) {
            assertTrue(resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.OBJECT_3D_AUX,
                    MediaTestRecords.NAME_OBJECT + "/" + companion)).granted(), companion);
        }

        // A companion that is listed as file of the record is left out
        Mockito.doReturn(Optional.of(List.of(recordDocument("other-page", SolrConstants.FILENAME, MediaTestRecords.NAME_OBJECT_TEXTURE))))
                .when(lookup)
                .findRecordFileDocuments(MediaTestRecords.OBJECT_PI);
        assertEquals(List.of(prefix + "modell.mtl", prefix + "t.ktx2"), resolver.listObjectCompanions(model));

        ResolvedMediaFile download =
                resolver.resolve(request(MediaTestRecords.OBJECT_PI, MediaFileKind.MEDIA_DOWNLOAD, encode(MediaTestRecords.NAME_OBJECT)));
        assertTrue(resolver.listObjectCompanions(download).isEmpty());
    }

    /**
     * @see MediaFileResolver#findModel(String, String)
     * @verifies return indexed name of model
     */
    @Test
    void findModel_shouldReturnIndexedNameOfModel() throws Exception {
        assertEquals(MediaTestRecords.NAME_OBJECT, resolver.findModel(MediaTestRecords.OBJECT_PI, encode(MediaTestRecords.NAME_OBJECT)));
    }

    /**
     * @see MediaFileResolver#findModel(String, String)
     * @verifies throw not found for file other than model
     */
    @Test
    void findModel_shouldThrowNotFoundForFileOtherThanModel() throws Exception {
        for (String name : List.of(MediaTestRecords.NAME_OBJECT_TEXTURE, "andere.obj")) {
            assertThrows(MediaFileNotFoundException.class, () -> resolver.findModel(MediaTestRecords.OBJECT_PI, name), name);
        }
        assertThrows(MediaFileNotFoundException.class, () -> resolver.findModel(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_OBJECT));
        assertThrows(MediaFileNotFoundException.class, () -> resolver.findModel(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_TIF)));
        String escape = "..%2F" + MediaTestRecords.NAME_OBJECT;
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.findModel(MediaTestRecords.OBJECT_PI, escape));
    }

    private static SolrDocument recordDocument(String iddoc, String field, String value) {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, iddoc);
        doc.setField(field, value);
        return doc;
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve again if cached path is no longer confined
     */
    @Test
    void resolve_shouldResolveAgainIfCachedPathIsNoLongerConfined() throws Exception {
        Path taskFolder = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI).resolve(TASK_ID));
        Path file = Files.writeString(taskFolder.resolve(RESOURCE_NAME), "content");
        MediaRequest req = new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.EXTERNAL_RESOURCE, TASK_ID + "/" + RESOURCE_NAME, Map.of(),
                null, new AccessContext(TestUtils.mockHttpSession(), null, IP_ADDRESS, Optional.empty()));
        assertEquals(file, resolver.resolve(req).path());

        Files.delete(file);
        Files.createSymbolicLink(file, Files.writeString(outsideFolder.resolve("geheim.txt"), "secret"));

        assertNotFound(req);
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve plain text of page listed by alto name
     */
    @Test
    void resolve_shouldResolvePlainTextOfPageListedByAltoName() throws Exception {
        ResolvedMediaFile text = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, encode("seite 01.txt")));
        assertEquals(List.of("seite 01.txt"), text.indexedNames());
        assertEquals("seite 01.txt", text.path().getFileName().toString());
        assertTrue(text.granted());
        assertFalse(resolver.resolve(request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.ALTO, encode("seite 01.xml"))).granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies reuse cached resolution for same request
     */
    @Test
    void resolve_shouldReuseCachedResolutionForSameRequest() throws Exception {
        HttpSession session = TestUtils.mockHttpSession();
        MediaRequest req = new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, encode(MediaTestRecords.NAME_SPACE), Map.of(),
                infoMethod(), new AccessContext(session, null, IP_ADDRESS, Optional.empty()));

        ResolvedMediaFile first = resolver.resolve(req);
        ResolvedMediaFile second = resolver.resolve(req);

        verify(lookup, times(1)).find(eq(MediaTestRecords.OPEN_PI), eq(MediaFileKind.PAGE_IMAGE), anyString(), anyBoolean());
        assertEquals(first.path(), second.path());
        assertEquals(first.indexedNames(), second.indexedNames());
        assertEquals(first.granted(), second.granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve cms media in its folder
     */
    @Test
    void resolve_shouldResolveCmsMediaInItsFolder() throws Exception {
        ResolvedMediaFile cms = resolver.resolve(request(null, MediaFileKind.CMS_MEDIA, "mediatest.jpg"));
        assertEquals("mediatest.jpg", cms.path().getFileName().toString());
        assertTrue(cms.granted());
        MediaRequest escape = request(null, MediaFileKind.CMS_MEDIA, "..%2Fconfig_viewer.xml");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(escape));
        assertNotFound(request(null, MediaFileKind.CMS_MEDIA, "fehlt.jpg"));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve streamed cms media files with the file profile
     */
    @Test
    void resolve_shouldResolveStreamedCmsMediaFilesWithTheFileProfile() throws Exception {
        ResolvedMediaFile pdf = resolver.resolve(request(null, MediaFileKind.CMS_MEDIA_FILE, "mediatest.pdf"));
        assertEquals("mediatest.pdf", pdf.path().getFileName().toString());
        assertTrue(pdf.granted());
        assertTrue(pdf.zoomAllowed());
        // A percent sign is allowed in files the viewer streams itself, but not in images handed to the content server
        assertNotFound(request(null, MediaFileKind.CMS_MEDIA_FILE, "50%25.pdf"));
        MediaRequest percentImage = request(null, MediaFileKind.CMS_MEDIA, "50%25.jpg");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(percentImage));
        MediaRequest traversal = request(null, MediaFileKind.CMS_MEDIA_FILE, "..%2Fconfig_viewer.pdf");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(traversal));
        assertNotFound(request(null, MediaFileKind.CMS_MEDIA_FILE, "..U002F..U002Fconfig_viewer.pdf"));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found for symlinked streamed cms media file
     */
    @Test
    void resolve_shouldThrowNotFoundForSymlinkedStreamedCmsMediaFile() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        Path link = Paths.get(config.getViewerHome(), config.getCmsMediaFolder()).resolve("verweis.pdf");
        Files.createSymbolicLink(link, Path.of("mediatest.pdf"));
        try {
            assertNotFound(request(null, MediaFileKind.CMS_MEDIA_FILE, "verweis.pdf"));
            // The content server reads images itself; a link within the folder stays deliverable as image
            assertEquals(link, resolver.resolve(request(null, MediaFileKind.CMS_MEDIA, "verweis.pdf")).path());
        } finally {
            Files.deleteIfExists(link);
        }
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve avatar by user id
     */
    @Test
    void resolve_shouldResolveAvatarByUserId() throws Exception {
        Path avatars = avatarFolder();
        Files.writeString(avatars.resolve("user_12.png"), "x");
        Files.writeString(avatars.resolve("user_123.jpg"), "x");
        ResolvedMediaFile avatar = resolver.resolve(request(null, MediaFileKind.AVATAR, "12"));
        assertEquals("user_12.png", avatar.path().getFileName().toString());
        assertEquals(List.of("user_12.png"), avatar.indexedNames());
        assertTrue(avatar.granted());
        assertTrue(avatar.zoomAllowed());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw invalid name for avatar request without numeric user id
     */
    @Test
    void resolve_shouldThrowInvalidNameForAvatarRequestWithoutNumericUserId() throws Exception {
        Files.writeString(avatarFolder().resolve("user_x.png"), "x");
        for (String userId : List.of("x", "-1", "1.png", "..%2F1", "%2E%2E")) {
            MediaRequest req = request(null, MediaFileKind.AVATAR, userId);
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(req), userId);
        }
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found for user without avatar
     */
    @Test
    void resolve_shouldThrowNotFoundForUserWithoutAvatar() throws Exception {
        Path avatars = avatarFolder();
        Path outside = Files.writeString(outsideFolder.resolve("user_14.png"), "x");
        Files.createSymbolicLink(avatars.resolve("user_14.png"), outside);
        Files.createDirectories(avatars.resolve("user_15"));
        for (String userId : List.of("13", "14", "15")) {
            assertNotFound(request(null, MediaFileKind.AVATAR, userId));
        }
        // A folder of the same base name does not hide the avatar file
        Files.writeString(avatars.resolve("user_15.png"), "x");
        assertEquals("user_15.png", resolver.resolve(request(null, MediaFileKind.AVATAR, "15")).path().getFileName().toString());
    }

    /**
     * @see MediaFileResolver#locateAvatarFile(Path, String)
     * @verifies choose first confined file sorted by name
     */
    @Test
    void locateAvatarFile_shouldChooseFirstConfinedFileSortedByName() throws Exception {
        Path avatars = Files.createDirectories(outsideFolder.resolve("avatar-order"));
        Path outside = Files.writeString(outsideFolder.resolve("user_7.bmp"), "x");
        Files.createSymbolicLink(avatars.resolve("user_7.bmp"), outside);
        Files.createDirectories(avatars.resolve("user_7"));
        Files.writeString(avatars.resolve("user_7.png"), "x");
        Files.writeString(avatars.resolve("user_7.jpg"), "x");
        Files.writeString(avatars.resolve("user_70.gif"), "x");
        assertEquals(avatars.resolve("user_7.jpg"), MediaFileResolver.locateAvatarFile(avatars, "7").orElseThrow());
        assertTrue(MediaFileResolver.locateAvatarFile(avatars, "8").isEmpty());
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileResolver.locateAvatarFile(avatars, "x"));
    }

    /**
     * Points the avatar folder of the configuration to an empty folder.
     */
    private Path avatarFolder() throws IOException {
        Configuration config = DataManager.getInstance().getConfiguration();
        Path avatars = Files.createDirectories(outsideFolder.resolve("avatars"));
        Mockito.doReturn(Paths.get(config.getViewerHome()).toAbsolutePath().relativize(avatars).toString()).when(config).getUserAvatarFolder();
        return avatars;
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw illegal argument exception for external image
     */
    @Test
    void resolve_shouldThrowIllegalArgumentExceptionForExternalImage() throws Exception {
        MediaRequest req = request(null, MediaFileKind.EXTERNAL_IMAGE, "https%3A%2F%2Fexample.org%2Fa.jpg");
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(req));
    }

    private static Path cmsMediaFile(String name) {
        Configuration config = DataManager.getInstance().getConfiguration();
        return Paths.get(config.getViewerHome(), config.getCmsMediaFolder(), name).toAbsolutePath();
    }

    /**
     * @see MediaFileResolver#resolveExternalImage(MediaRequest)
     * @verifies grant checked uri of allowed url
     */
    @Test
    void resolveExternalImage_shouldGrantCheckedUriOfAllowedUrl() throws Exception {
        String escaped = cmsMediaFile("mediatest.jpg").toUri().toString().replace("/", "U002F");
        ResolvedMediaFile resolved = resolver.resolveExternalImage(request(null, MediaFileKind.EXTERNAL_IMAGE, escaped));
        assertTrue(resolved.granted());
        assertTrue(resolved.zoomAllowed());
        assertEquals(cmsMediaFile("mediatest.jpg").toUri(), resolved.externalUrl());
        assertEquals(List.of(resolved.externalUrl().toString()), resolved.indexedNames());
        assertTrue(resolved.paths().isEmpty());
        assertNull(resolved.pi());
    }

    /**
     * @see MediaFileResolver#resolveExternalImage(MediaRequest)
     * @verifies restrict only urls of other public hosts to public addresses
     */
    @Test
    void resolveExternalImage_shouldRestrictOnlyUrlsOfOtherPublicHostsToPublicAddresses() throws Exception {
        ResolvedMediaFile publicHost =
                resolver.resolveExternalImage(request(null, MediaFileKind.EXTERNAL_IMAGE, "http:U002FU002F93.184.216.34U002Fx.jpg"));
        assertTrue(publicHost.granted());
        assertTrue(publicHost.externalSource().publicOnly());
        String cmsFile = cmsMediaFile("mediatest.jpg").toUri().toString().replace("/", "U002F");
        for (String escaped : List.of(cmsFile, "http:U002FU002FexteralU002FrestrictedU002Fx.jpg")) {
            ResolvedMediaFile resolved = resolver.resolveExternalImage(request(null, MediaFileKind.EXTERNAL_IMAGE, escaped));
            assertTrue(resolved.granted(), escaped);
            assertFalse(resolved.externalSource().publicOnly(), escaped);
        }
    }

    /**
     * @see MediaFileResolver#resolveExternalImage(MediaRequest)
     * @verifies deny url that may not be delivered
     */
    @Test
    void resolveExternalImage_shouldDenyUrlThatMayNotBeDelivered() throws Exception {
        String recordFile = DataFileTools.getMediaFolder(MediaTestRecords.OPEN_PI).resolve(MediaTestRecords.NAME_TIF).toAbsolutePath().toUri()
                .toString();
        for (String escaped : List.of("http:U002FU002F127.0.0.1U002Fx.jpg", "http:U002FU002F10.0.0.1U002Fx.jpg", recordFile.replace("/", "U002F"),
                "s3:U002FU002FbucketU002Fx.jpg")) {
            ResolvedMediaFile resolved = resolver.resolveExternalImage(request(null, MediaFileKind.EXTERNAL_IMAGE, escaped));
            assertFalse(resolved.granted(), escaped);
            assertNull(resolved.externalUrl(), escaped);
        }
    }

    /**
     * @see MediaFileResolver#resolveExternalImage(MediaRequest)
     * @verifies throw invalid name for double escaped url
     */
    @Test
    void resolveExternalImage_shouldThrowInvalidNameForDoubleEscapedUrl() throws Exception {
        for (String escaped : List.of("http:U0025U002FU002F10.0.0.1U002Fx.jpg", "http:U00252FU00252F10.0.0.1U00252Fx.jpg",
                "http:%252F%252F10.0.0.1%252Fx.jpg")) {
            MediaRequest req = request(null, MediaFileKind.EXTERNAL_IMAGE, escaped);
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolveExternalImage(req), escaped);
        }
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve plain text requested by alto name to stored text file
     */
    @Test
    void resolve_shouldResolvePlainTextRequestedByAltoNameToStoredTextFile() throws Exception {
        Path fulltextFolder =
                DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, DataManager.getInstance().getConfiguration().getFulltextFolder());
        for (String raw : List.of(encode("seite 01.xml"), encode("seite 01.txt"), encode("x@7.xml"))) {
            ResolvedMediaFile text = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, raw));
            String expected = FilenameUtils.getBaseName(MediaFileName.canonicalize(raw)) + ".txt";
            assertEquals(fulltextFolder.resolve(expected), text.path(), raw);
            assertTrue(text.granted(), raw);
        }
        assertFalse(resolver.resolve(request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.PLAINTEXT, encode("a,b_03.xml"))).granted());
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, encode("a,b_03")));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve plain text to alto file if no stored text file exists
     */
    @Test
    void resolve_shouldResolvePlainTextToAltoFileIfNoStoredTextFileExists() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        Mockito.doReturn("fulltext_fehlt").when(config).getFulltextFolder();
        Mockito.doReturn("fulltext_crowd_fehlt").when(config).getFulltextCrowdsourcingFolder();
        Path altoFolder = DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, config.getAltoFolder());
        for (String name : List.of("seite 01.xml", "seite 01.txt")) {
            ResolvedMediaFile text = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, encode(name)));
            assertEquals(altoFolder.resolve("seite 01.xml"), text.path(), name);
        }
        // The restricted page is denied by the documents that list its ALTO file
        ResolvedMediaFile restricted = resolver.resolve(request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.PLAINTEXT, encode("a,b_03.txt")));
        assertEquals("a,b_03.xml", restricted.path().getFileName().toString());
        assertFalse(restricted.granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies reject transcript names with other extension
     */
    @Test
    void resolve_shouldRejectTranscriptNamesWithOtherExtension() throws Exception {
        MediaRequest json = request(MediaTestRecords.OPEN_PI, MediaFileKind.TRANSCRIPT_JSON, "00000001.vtt");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(json));
        MediaRequest vtt = request(MediaTestRecords.OPEN_PI, MediaFileKind.TRANSCRIPT_VTT, "00000001.json");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(vtt));
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.TRANSCRIPT_JSON, MediaTestRecords.NAME_TRANSCRIPT_JSON))
                .granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies decide record level texts on record
     */
    @Test
    void resolve_shouldDecideRecordLevelTextsOnRecord() throws Exception {
        for (MediaFileKind kind : List.of(MediaFileKind.ALTO, MediaFileKind.PLAINTEXT)) {
            ResolvedMediaFile open = resolver.resolve(request(MediaTestRecords.OPEN_PI, kind, null));
            assertTrue(open.granted(), kind.name());
            assertTrue(open.paths().isEmpty(), kind.name());
            assertTrue(open.requiredPrivileges().contains(IPrivilegeHolder.PRIV_VIEW_FULLTEXT), kind.name());
            assertFalse(resolver.resolve(request(MediaTestRecords.RESTRICTED_PI, kind, null)).granted(), kind.name());
            assertNotFound(request("mediatest_unbekannt", kind, null));
            assertNotFound(request("..", kind, null));
        }
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies select language file by language and not by requested name
     */
    @Test
    void resolve_shouldSelectLanguageFileByLanguageAndNotByRequestedName() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        Path teiFolder = DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, config.getTeiFolder());
        assertEquals(teiFolder.resolve("mediatest_open_de.xml"), resolver.resolve(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI,
                null, "de")).path());
        assertEquals(teiFolder.resolve("mediatest_open_en.xml"), resolver.resolve(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI,
                null, "EN")).path());
        assertEquals(teiFolder.resolve("mediatest_open_de.xml"), resolver.resolve(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI,
                null, "ger")).path());
        ResolvedMediaFile cmdi = resolver.resolve(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.CMDI, "mediatest_open_de.xml", "de"));
        assertEquals(DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, config.getCmdiFolder()).resolve("mediatest_open_de.xml"), cmdi.path());
        assertEquals(List.of("mediatest_open_de.xml"), cmdi.indexedNames());
        assertTrue(cmdi.granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw invalid name for unknown language
     */
    @Test
    void resolve_shouldThrowInvalidNameForUnknownLanguage() throws Exception {
        for (String language : new String[] { null, "", "xx", "d", "deu1", "de\"", "de]", "../de", "d e" }) {
            MediaRequest req = languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, null, language);
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(req), language);
        }
        MediaRequest cmdi = languageRequest(MediaTestRecords.RESTRICTED_PI, MediaFileKind.CMDI, null, "xx");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(cmdi));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found if requested name is not the language file
     */
    @Test
    void resolve_shouldThrowNotFoundIfRequestedNameIsNotTheLanguageFile() throws Exception {
        assertNotFound(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.CMDI, encode(MediaTestRecords.NAME_TIF), "de"));
        assertNotFound(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.CMDI, "mediatest_open_de.xml", "en"));
        assertNotFound(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.CMDI, "mediatest_restricted_de.xml", "de"));
        assertNotFound(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, "mediatest_open_en.xml", "de"));
        MediaRequest traversal = languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.CMDI, "..%2Fmediatest_open_de.xml", "de");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(traversal));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve tei without file if record has none in language
     */
    @Test
    void resolve_shouldResolveTeiWithoutFileIfRecordHasNoneInLanguage() throws Exception {
        ResolvedMediaFile tei = resolver.resolve(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, null, "fr"));
        assertTrue(tei.granted());
        assertTrue(tei.paths().isEmpty());
        assertTrue(tei.indexedNames().isEmpty());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies throw not found if record has no cmdi in language
     */
    @Test
    void resolve_shouldThrowNotFoundIfRecordHasNoCmdiInLanguage() throws Exception {
        assertNotFound(languageRequest(MediaTestRecords.OPEN_PI, MediaFileKind.CMDI, null, "en"));
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies deny language file of restricted record before looking for it
     */
    @Test
    void resolve_shouldDenyLanguageFileOfRestrictedRecordBeforeLookingForIt() throws Exception {
        ResolvedMediaFile cmdi = resolver.resolve(languageRequest(MediaTestRecords.RESTRICTED_PI, MediaFileKind.CMDI, "fehlt.xml", "fr"));
        assertFalse(cmdi.granted());
        assertTrue(cmdi.paths().isEmpty());
        assertFalse(resolver.resolve(languageRequest(MediaTestRecords.RESTRICTED_PI, MediaFileKind.TEI, null, "de")).granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies resolve mei named in index
     */
    @Test
    void resolve_shouldResolveMeiNamedInIndex() throws Exception {
        ResolvedMediaFile none = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.MEI, null));
        assertTrue(none.granted());
        assertTrue(none.paths().isEmpty());
        assertTrue(none.requiredPrivileges().contains(IPrivilegeHolder.PRIV_DOWNLOAD_METADATA));

        Path meiFolder = DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, "mei");
        boolean created = !Files.exists(meiFolder);
        Path meiFile = meiFolder.resolve("noten.xml");
        try {
            Files.createDirectories(meiFolder);
            Files.writeString(meiFile, "<mei/>");
            Mockito.doReturn(Optional.of("mei/" + MediaTestRecords.OPEN_PI + "/noten.xml")).when(lookup)
                    .findRecordFieldValue(MediaTestRecords.OPEN_PI, SolrConstants.FILENAME_MEI);
            assertEquals(meiFile, resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.MEI, null)).path());

            Mockito.doReturn(Optional.of("../../alto/" + MediaTestRecords.OPEN_PI + "/00000015.xml")).when(lookup)
                    .findRecordFieldValue(MediaTestRecords.OPEN_PI, SolrConstants.FILENAME_MEI);
            assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.MEI, null));
        } finally {
            Files.deleteIfExists(meiFile);
            if (created) {
                Files.deleteIfExists(meiFolder);
            }
        }
    }

    /**
     * @see MediaFileResolver#locateRecordFile(String, List, String)
     * @verifies find file in first folder that contains it
     */
    @Test
    void locateRecordFile_shouldFindFileInFirstFolderThatContainsIt() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        Path altoFolder = DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, config.getAltoFolder());
        assertEquals(Optional.of(altoFolder.resolve("x@7.xml")), MediaFileResolver.locateRecordFile(MediaTestRecords.OPEN_PI,
                List.of(config.getAltoCrowdsourcingFolder(), config.getAltoFolder()), "x@7.xml"));
        assertEquals(Optional.empty(), MediaFileResolver.locateRecordFile(MediaTestRecords.OPEN_PI, List.of(config.getAltoFolder()), "fehlt.xml"));
    }

    /**
     * @see MediaFileResolver#locateRecordFile(String, List, String)
     * @verifies not leave the folder
     */
    @Test
    void locateRecordFile_shouldNotLeaveTheFolder() throws Exception {
        String altoFolder = DataManager.getInstance().getConfiguration().getAltoFolder();
        for (String name : new String[] { "..", ".", "", "../mediatest_restricted/a,b_03.xml", "..\\mediatest_restricted\\a,b_03.xml" }) {
            assertEquals(Optional.empty(), MediaFileResolver.locateRecordFile(MediaTestRecords.OPEN_PI, List.of(altoFolder), name), name);
        }
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies decide plain text requested by alto name also by documents of the text file
     */
    @Test
    void resolve_shouldDecidePlainTextRequestedByAltoNameAlsoByDocumentsOfTheTextFile() throws Exception {
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, encode("seite 01.xml"))).granted());
        // A restricted document that lists the stored text file must deny it, although the page listing the ALTO name grants it
        List<SolrDocument> restricted =
                lookup.find(MediaTestRecords.RESTRICTED_PI, MediaFileKind.ALTO, "seite 01.xml", false).orElseThrow().documents();
        Mockito.doReturn(Optional.of(new IndexMatch("seite 01.txt", restricted))).when(lookup)
                .find(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, "seite 01.txt", false);
        assertFalse(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, encode("seite 01.xml"))).granted());
    }

    /**
     * @see MediaFileResolver#locateLanguageFile(String, MediaFileKind, String)
     * @verifies select confined language file
     */
    @Test
    void locateLanguageFile_shouldSelectConfinedLanguageFile() throws Exception {
        Path teiFolder = DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, DataManager.getInstance().getConfiguration().getTeiFolder());
        assertEquals(Optional.of(teiFolder.resolve("mediatest_open_de.xml")),
                MediaFileResolver.locateLanguageFile(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, "ger"));
        assertEquals(Optional.empty(), MediaFileResolver.locateLanguageFile(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, "fr"));
        assertThrows(InvalidMediaFileNameException.class,
                () -> MediaFileResolver.locateLanguageFile(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, "de\"]"));
        assertThrows(IllegalArgumentException.class, () -> MediaFileResolver.locateLanguageFile(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, "de"));
    }

    /**
     * @see MediaFileResolver#locateLanguageFile(String, MediaFileKind, String)
     * @verifies return empty for invalid pi
     */
    @Test
    void locateLanguageFile_shouldReturnEmptyForInvalidPi() throws Exception {
        for (String pi : new String[] { "..", "../" + MediaTestRecords.OPEN_PI, MediaTestRecords.OPEN_PI + "/..", "a\\b", "", null }) {
            assertEquals(Optional.empty(), MediaFileResolver.locateLanguageFile(pi, MediaFileKind.TEI, "ger"), String.valueOf(pi));
        }
    }
}
