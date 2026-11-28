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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Method;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpSession;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.api.rest.v1.records.media.RecordsFilesImageResource;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;

class MediaFileResolverTest extends AbstractDatabaseAndSolrEnabledTest {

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
        lookup = Mockito.spy(new MediaIndexLookup(DataManager.getInstance().getSearchIndex()));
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
        String raw = names.stream().map(MediaFileResolverTest::encode).collect(Collectors.joining("$"));

        ResolvedMediaFile resolved = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_PDF, raw));

        assertEquals(names, resolved.indexedNames());
        assertEquals(names, resolved.paths().stream().map(p -> p.getFileName().toString()).toList());
        assertTrue(resolved.granted());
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
        assertFalse(resolver.resolve(request(MediaTestRecords.RESTRICTED_PI, MediaFileKind.TEI, encode(MediaTestRecords.RESTRICTED_PI + "_de.xml")))
                .granted());
    }

    /**
     * @see MediaFileResolver#resolve(MediaRequest)
     * @verifies confine non indexed kinds to folder
     */
    @Test
    void resolve_shouldConfineNonIndexedKindsToFolder() throws Exception {
        ResolvedMediaFile tei = resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, encode(TEI_FILE)));
        assertEquals(DataFileTools.getDataFolder(MediaTestRecords.OPEN_PI, DataManager.getInstance().getConfiguration().getTeiFolder())
                .resolve(TEI_FILE), tei.path());
        assertTrue(tei.granted());
        assertTrue(resolver.resolve(request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, MediaTestRecords.NAME_SOURCE_FILE)).granted());

        for (String raw : List.of("..", "..%2F" + TEI_FILE, "..%5C" + TEI_FILE)) {
            MediaRequest req = request(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, raw);
            assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(req), raw);
        }
        MediaRequest sourceEscape = request(MediaTestRecords.OPEN_PI, MediaFileKind.SOURCE, "..%2F..%2Fmedia%2Fmediatest_open%2Fseite+01.jpg");
        assertThrows(InvalidMediaFileNameException.class, () -> resolver.resolve(sourceEscape));
        assertNotFound(request(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, "fehlt.xml"));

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
        MockHttpSession session = new MockHttpSession();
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
     * @verifies throw illegal argument exception for external image
     */
    @Test
    void resolve_shouldThrowIllegalArgumentExceptionForExternalImage() throws Exception {
        MediaRequest req = request(null, MediaFileKind.EXTERNAL_IMAGE, "https%3A%2F%2Fexample.org%2Fa.jpg");
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(req));
    }
}
