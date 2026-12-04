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
package io.goobi.viewer.api.rest.v1.records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.api.rest.media.RecordTextApiChecks;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.Application;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.License;
import io.goobi.viewer.model.security.LicenseRightsHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import jakarta.annotation.Priority;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Context;

/**
 * Checks the v1 full-text file routes of {@link RecordFileResource} and the record level text routes of {@link RecordResource} against the
 * attack matrix of the media file resolution and the legitimate file names of the synthetic media test records (see {@link MediaTestRecords}).
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off. The size limits of the record level texts are lifted,
 * since the test configuration limits them below the texts of the open record.
 */
class RecordFileMediaFileApiTest extends AbstractRestApiTest {

    private static final String TASK_ID = "task1";
    private static final String RESOURCE_NAME = "datei.txt";
    /** IP range of the test database that contains the local address. */
    private static final long LOCAL_IP_RANGE_ID = 2;

    @TempDir
    private Path sourceFolder;
    @TempDir
    private Path downloadFolder;
    @TempDir
    private Path outsideFolder;
    @TempDir
    private Path textFolder;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Mockito.doReturn(Integer.MAX_VALUE).when(config).getMaxAggregateAltoSize();
        Mockito.doReturn(Integer.MAX_VALUE).when(config).getMaxAggregateFulltextSize();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getAlto_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "alto", "");
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies return 404 for name of other record
     */
    @Test
    void getAlto_shouldReturn404ForNameOfOtherRecord() throws Exception {
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "alto");
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies deliver names with plus or percent encoded space
     */
    @Test
    void getAlto_shouldDeliverNamesWithPlusOrPercentEncodedSpace() throws Exception {
        RecordTextApiChecks.assertAltoNamesDelivered(getBaseUri());
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies return 400 for invalid record identifier
     */
    @Test
    void getAlto_shouldReturn400ForInvalidRecordIdentifier() throws Exception {
        RecordTextApiChecks.assertInvalidPiRejected(getBaseUri(), "alto", "00000015.xml");
    }

    /**
     * @see RecordFileResource#getPlaintext(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getPlaintext_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "plaintext", "");
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "plaintext");
    }

    /**
     * @see RecordFileResource#getPlaintext(String)
     * @verifies prefer stored text file over alto
     */
    @Test
    void getPlaintext_shouldPreferStoredTextFileOverAlto() throws Exception {
        RecordTextApiChecks.assertStoredTextPreferred(getBaseUri(), textFolder);
    }

    /**
     * @see RecordFileResource#getPlaintext(String)
     * @verifies return 403 if alto page of text is restricted
     */
    @Test
    void getPlaintext_shouldReturn403IfAltoPageOfTextIsRestricted() throws Exception {
        RecordTextApiChecks.assertTextOfRestrictedPageDenied(getBaseUri(), "plaintext");
    }

    /**
     * @see RecordFileResource#getTEI(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getTEI_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "tei", "");
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "tei");
    }

    /**
     * @see RecordFileResource#getTEI(String)
     * @verifies return 403 if alto page of text is restricted
     */
    @Test
    void getTEI_shouldReturn403IfAltoPageOfTextIsRestricted() throws Exception {
        RecordTextApiChecks.assertTextOfRestrictedPageDenied(getBaseUri(), "tei");
    }

    /**
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getCMDI_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "cmdi", "?lang=de");
    }

    /**
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies return 404 for name other than the cmdi file of the language
     */
    @Test
    void getCMDI_shouldReturn404ForNameOtherThanTheCmdiFileOfTheLanguage() throws Exception {
        RecordTextApiChecks.assertOnlyCmdiFileOfLanguageDelivered(getBaseUri());
    }

    /**
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies return 400 for unknown language
     */
    @Test
    void getCMDI_shouldReturn400ForUnknownLanguage() throws Exception {
        RecordTextApiChecks.assertUnknownLanguageRejected(getBaseUri());
    }

    /**
     * @see RecordFileResource#getTranscript(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getTranscript_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "transcript", "");
    }

    /**
     * @see RecordFileResource#getVttTranscript(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getVttTranscript_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "transcript/vtt", "");
    }

    /**
     * @see RecordResource#getPlaintext()
     * @verifies deliver text of pages with at sign in file name
     */
    @Test
    void getPlaintext_shouldDeliverTextOfPagesWithAtSignInFileName() throws Exception {
        Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/plaintext");
        assertEquals(200, answer.status());
        assertTrue(answer.text().contains("mediatestalto7"));
        assertTrue(answer.text().contains("mediatestalto15"));
    }

    /**
     * @see RecordResource#getPlaintext()
     * @verifies return 403 for restricted record
     */
    @Test
    void getPlaintext_shouldReturn403ForRestrictedRecord() throws Exception {
        for (String route : List.of("/plaintext", "/plaintext.zip", "/alto", "/alto.zip")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + route);
            assertEquals(403, answer.status(), route);
            assertEquals("403 Access denied", RecordImageApiChecks.errorOf(answer), route);
        }
    }

    /**
     * @see RecordResource#getTeiLanguage(String)
     * @verifies return 400 for unknown language
     */
    @Test
    void getTeiLanguage_shouldReturn400ForUnknownLanguage() throws Exception {
        for (String language : List.of("xx", "de1", "a%22", "d")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/tei/" + language);
            assertEquals(400, answer.status(), language);
            assertEquals("400 Invalid request", RecordImageApiChecks.errorOf(answer), language);
        }
        assertEquals(400, RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/tei.zip?lang=xx").status());
        assertEquals(200, RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/tei/ger").status());
    }

    /**
     * @see RecordResource#getTeiLanguage(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getTeiLanguage_shouldReturn403ForRestrictedRecord() throws Exception {
        // French has no TEI file, so the full texts would be converted; the record decision comes first
        for (String route : List.of("/tei/de", "/tei/fr", "/tei.zip?lang=fr", "/cmdi/de")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + route);
            assertEquals(403, answer.status(), route);
            assertFalse(answer.text().contains("TEI"), route);
        }
    }

    /**
     * @see RecordResource#getTei()
     * @verifies return 403 for restricted record
     */
    @Test
    void getTei_shouldReturn403ForRestrictedRecord() throws Exception {
        Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + "/tei");
        assertEquals(403, answer.status());
        assertEquals("403 Access denied", RecordImageApiChecks.errorOf(answer));
    }

    /**
     * @see RecordResource#getCmdiLanguage(String)
     * @verifies return 400 for unknown language
     */
    @Test
    void getCmdiLanguage_shouldReturn400ForUnknownLanguage() throws Exception {
        for (String language : List.of("xx", "de1", "a%22")) {
            String path = "/records/" + MediaTestRecords.OPEN_PI + "/cmdi/" + language;
            assertEquals(400, RecordImageApiChecks.get(getBaseUri(), path).status(), language);
        }
        assertEquals(404, RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/cmdi/en").status());
    }

    /**
     * @see RecordResource#getPlaintext()
     * @verifies deliver text of pages that grant the full text when the record denies it
     */
    @Test
    void getPlaintext_shouldDeliverTextOfPagesThatGrantTheFullTextWhenTheRecordDeniesIt() throws Exception {
        String plaintext = "/records/" + MediaTestRecords.RESTRICTED_PI + "/plaintext";
        // The page access check of the record level texts evaluates every page with this query; granting it grants the pages, not the record
        String pageQuery = "+" + SolrConstants.PI_TOPSTRUCT + ":" + MediaTestRecords.RESTRICTED_PI + " +" + SolrConstants.DOCTYPE + ":"
                + DocType.PAGE;
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
        licenseType.getPrivileges().add(IPrivilegeHolder.PRIV_LIST);
        DataManager.getInstance().getDao().updateLicenseType(licenseType);
        try {
            Answer nothingGranted = RecordImageApiChecks.get(getBaseUri(), plaintext);
            assertEquals(200, nothingGranted.status());
            assertEquals("", nothingGranted.text());

            LicenseType cached = DataManager.getInstance().getLicenseTypeCache().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
            cached.getRestrictionsExpired().put(pageQuery, true);
            try {
                Answer pagesGranted = RecordImageApiChecks.get(getBaseUri(), plaintext);
                assertEquals(200, pagesGranted.status());
                assertTrue(pagesGranted.text().contains("mediatestalto3"), pagesGranted.text());
                assertEquals(403, RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + "/plaintext.zip").status());
            } finally {
                cached.getRestrictionsExpired().remove(pageQuery);
            }
        } finally {
            licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
            licenseType.getPrivileges().remove(IPrivilegeHolder.PRIV_LIST);
            DataManager.getInstance().getDao().updateLicenseType(licenseType);
        }
    }

    /**
     * @see RecordFileResource#getSourceFile(String)
     * @verifies return 400 for invalid name
     */
    @Test
    void getSourceFile_shouldReturn400ForInvalidName() throws Exception {
        RecordTextApiChecks.assertInvalidSourceNamesRejected(getBaseUri());
    }

    /**
     * @see RecordFileResource#getSourceFile(String)
     * @verifies return 404 for symlink leaving the source folder
     */
    @Test
    void getSourceFile_shouldReturn404ForSymlinkLeavingTheSourceFolder() throws Exception {
        deliverFilesOutsideViewerHome();
        Mockito.doReturn(sourceFolder.toString()).when(DataManager.getInstance().getConfiguration()).getOrigContentFolder();
        RecordTextApiChecks.assertSourceSymlinkNotFollowed(getBaseUri(), sourceFolder, outsideFolder);
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies return 404 for name not listed in index
     */
    @Test
    void getMediaFile_shouldReturn404ForNameNotListedInIndex() throws Exception {
        for (String name : List.of(MediaTestRecords.NAME_ON_DISK_NOT_INDEXED, "unbekannt_98.pdf", "BEILAGE.PDF")) {
            assertEquals(404, RecordImageApiChecks.get(getBaseUri(), RecordTextApiChecks.files(MediaTestRecords.OPEN_PI, "media", name)).status(),
                    name);
        }
        // Names of other records, other folders and the model companion files are not delivered through the media route
        for (String name : List.of("..%2Fmediatest_restricted%2Fbeilage.pdf", "%2E%2E", "modell%2Fmodell.mtl")) {
            assertEquals(400, RecordImageApiChecks.get(getBaseUri(), RecordTextApiChecks.files(MediaTestRecords.OPEN_PI, "media", name)).status(),
                    name);
        }
        assertEquals(404, RecordImageApiChecks.get(getBaseUri(),
                RecordTextApiChecks.files(MediaTestRecords.OBJECT_PI, "media", MediaTestRecords.NAME_OBJECT_MATERIAL)).status());
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies pack model and its companion files into zip
     */
    @Test
    void getMediaFile_shouldPackModelAndItsCompanionFilesIntoZip() throws Exception {
        deliverFilesOutsideViewerHome();
        Answer answer =
                RecordImageApiChecks.get(getBaseUri(), RecordTextApiChecks.files(MediaTestRecords.OBJECT_PI, "media", MediaTestRecords.NAME_OBJECT));
        assertEquals(200, answer.status());
        List<String> entries = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(answer.body()))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                entries.add(entry.getName());
            }
        }
        assertEquals(List.of(MediaTestRecords.NAME_OBJECT, MediaTestRecords.NAME_OBJECT_MATERIAL, MediaTestRecords.NAME_OBJECT_TEXTURE), entries);
    }

    /**
     * @see RecordFileResource#getDownloadedResource(String, String)
     * @verifies return 400 for traversal and encoded slash
     */
    @Test
    void getDownloadedResource_shouldReturn400ForTraversalAndEncodedSlash() throws Exception {
        deliverFilesOutsideViewerHome();
        Path taskFolder = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI).resolve(TASK_ID));
        Files.writeString(taskFolder.resolve(RESOURCE_NAME), "resource");
        Mockito.doReturn(downloadFolder.toString()).when(DataManager.getInstance().getConfiguration()).getDownloadFolder("resource");
        assertEquals(200, RecordImageApiChecks.get(getBaseUri(), resource(TASK_ID + "/" + RESOURCE_NAME)).status());
        for (String path : List.of(TASK_ID + "/..%2F..%2F" + MediaTestRecords.RESTRICTED_PI + "%2F" + TASK_ID + "%2F" + RESOURCE_NAME,
                TASK_ID + "/a%2F" + RESOURCE_NAME, "%2E%2E/" + RESOURCE_NAME, TASK_ID + "/%2E%2E/" + RESOURCE_NAME, TASK_ID + "/a%5C" + RESOURCE_NAME,
                TASK_ID + "%2F" + RESOURCE_NAME + "/x")) {
            assertEquals(400, RecordImageApiChecks.get(getBaseUri(), resource(path)).status(), path);
        }
    }

    /**
     * @see RecordFileResource#getDownloadedResource(String, String)
     * @verifies return 404 for symlink leaving the task folder
     */
    @Test
    void getDownloadedResource_shouldReturn404ForSymlinkLeavingTheTaskFolder() throws Exception {
        deliverFilesOutsideViewerHome();
        Path recordFolder = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI));
        Path taskFolder = Files.createDirectories(recordFolder.resolve(TASK_ID));
        Path otherTask = Files.createDirectories(recordFolder.resolve("task2"));
        Files.writeString(otherTask.resolve(RESOURCE_NAME), "other task");
        Path secret = Files.writeString(outsideFolder.resolve("geheim.txt"), "secret");
        Files.createSymbolicLink(taskFolder.resolve("fremd.txt"), otherTask.resolve(RESOURCE_NAME));
        Files.createSymbolicLink(taskFolder.resolve("geheim.txt"), secret);
        Files.createSymbolicLink(recordFolder.resolve("task3"), otherTask);
        Mockito.doReturn(downloadFolder.toString()).when(DataManager.getInstance().getConfiguration()).getDownloadFolder("resource");

        assertEquals(200, RecordImageApiChecks.get(getBaseUri(), resource("task2/" + RESOURCE_NAME)).status());
        for (String path : List.of(TASK_ID + "/fremd.txt", TASK_ID + "/geheim.txt", "task3/" + RESOURCE_NAME, TASK_ID + "/fehlt.txt")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), resource(path));
            assertEquals(404, answer.status(), path);
            assertFalse(answer.text().contains("secret"), path);
        }
    }

    private static String resource(String rawPath) {
        return "/records/" + MediaTestRecords.OPEN_PI + "/files/resources/" + rawPath;
    }

    /**
     * @see RecordFileResource#getSourceFile(String)
     * @verifies deliver files of linked record folder
     */
    @Test
    void getSourceFile_shouldDeliverFilesOfLinkedRecordFolder() throws Exception {
        deliverFilesOutsideViewerHome();
        Mockito.doReturn(sourceFolder.toString()).when(DataManager.getInstance().getConfiguration()).getOrigContentFolder();
        RecordTextApiChecks.assertLinkedRecordFolderDelivered(getBaseUri(), sourceFolder);
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies deliver files of linked record folder
     */
    @Test
    void getMediaFile_shouldDeliverFilesOfLinkedRecordFolder() throws Exception {
        deliverFilesOutsideViewerHome();
        Path mediaRoot = outsideFolder.resolve("media");
        Path realFolder = Files.createDirectories(mediaRoot.resolve(MediaTestRecords.AV_PI + "_001"));
        Path original = DataFileTools.getDataFolder(MediaTestRecords.AV_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        for (String name : List.of(MediaTestRecords.NAME_VIDEO_WEBM, MediaTestRecords.NAME_AUDIO_MP3)) {
            Files.copy(original.resolve(name), realFolder.resolve(name));
        }
        // An indexed name whose file is a symbolic link is not delivered
        Files.createSymbolicLink(realFolder.resolve(MediaTestRecords.NAME_AUDIO_OGG), realFolder.resolve(MediaTestRecords.NAME_VIDEO_WEBM));
        Mockito.doReturn(mediaRoot.toString()).when(DataManager.getInstance().getConfiguration()).getMediaFolder();
        Files.createSymbolicLink(mediaRoot.resolve(MediaTestRecords.AV_PI), Path.of(MediaTestRecords.AV_PI + "_001"));

        Answer media =
                RecordImageApiChecks.get(getBaseUri(), RecordTextApiChecks.files(MediaTestRecords.AV_PI, "media", MediaTestRecords.NAME_VIDEO_WEBM));
        assertEquals(200, media.status());
        assertEquals(Files.size(realFolder.resolve(MediaTestRecords.NAME_VIDEO_WEBM)), media.body().length);
        // Audio and video are streamed by the media delivery service, which also delivers web archives
        Answer audio = RecordImageApiChecks.get(getBaseUri(),
                "/records/" + MediaTestRecords.AV_PI + "/files/audio/mpeg/" + MediaTestRecords.NAME_AUDIO_MP3);
        assertEquals(200, audio.status());
        assertEquals(Files.size(realFolder.resolve(MediaTestRecords.NAME_AUDIO_MP3)), audio.body().length);
        assertEquals(404, RecordImageApiChecks.get(getBaseUri(),
                RecordTextApiChecks.files(MediaTestRecords.AV_PI, "media", MediaTestRecords.NAME_AUDIO_OGG)).status());
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies stream complete archive of large model
     */
    @Test
    void getMediaFile_shouldStreamCompleteArchiveOfLargeModel() throws Exception {
        deliverFilesOutsideViewerHome();
        Path original = DataFileTools.getDataFolder(MediaTestRecords.OBJECT_PI, DataManager.getInstance().getConfiguration().getMediaFolder());
        Path mediaRoot = outsideFolder.resolve("media");
        Path recordFolder = Files.createDirectories(mediaRoot.resolve(MediaTestRecords.OBJECT_PI));
        Path companions = Files.createDirectories(recordFolder.resolve(MediaTestRecords.NAME_OBJECT_FOLDER));
        // Vertices in random order compress badly, so that the archive is larger than the buffers of the container
        StringBuilder model = new StringBuilder();
        Random random = new Random(42);
        while (model.length() < 200_000) {
            model.append("v ").append(random.nextDouble()).append(' ').append(random.nextDouble()).append(' ').append(random.nextDouble())
                    .append('\n');
        }
        Files.writeString(recordFolder.resolve(MediaTestRecords.NAME_OBJECT), model);
        for (String name : List.of(MediaTestRecords.NAME_OBJECT_MATERIAL, MediaTestRecords.NAME_OBJECT_TEXTURE)) {
            Files.copy(original.resolve(MediaTestRecords.NAME_OBJECT_FOLDER).resolve(name), companions.resolve(name));
        }
        Mockito.doReturn(mediaRoot.toString()).when(DataManager.getInstance().getConfiguration()).getMediaFolder();

        Answer answer =
                RecordImageApiChecks.get(getBaseUri(), RecordTextApiChecks.files(MediaTestRecords.OBJECT_PI, "media", MediaTestRecords.NAME_OBJECT));
        assertEquals(200, answer.status());
        assertTrue(answer.headers().firstValue("Content-Length").map(length -> Long.parseLong(length) == answer.body().length).orElse(true));
        Map<String, Long> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(answer.body()))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                entries.put(entry.getName(), (long) zip.readAllBytes().length);
            }
        }
        assertEquals(List.of(MediaTestRecords.NAME_OBJECT, MediaTestRecords.NAME_OBJECT_MATERIAL, MediaTestRecords.NAME_OBJECT_TEXTURE),
                List.copyOf(entries.keySet()));
        assertEquals(Files.size(recordFolder.resolve(MediaTestRecords.NAME_OBJECT)), entries.get(MediaTestRecords.NAME_OBJECT));
        assertEquals(Files.size(companions.resolve(MediaTestRecords.NAME_OBJECT_TEXTURE)), entries.get(MediaTestRecords.NAME_OBJECT_TEXTURE));
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies deliver image format files
     */
    @Test
    void getMediaFile_shouldDeliverImageFormatFiles() throws Exception {
        deliverFilesOutsideViewerHome();
        Answer answer = RecordImageApiChecks.get(getBaseUri(),
                RecordTextApiChecks.files(MediaTestRecords.GROUP_VOLUME_OPEN_PI, "media", MediaTestRecords.NAME_GROUP_THUMBNAIL));
        assertEquals(200, answer.status());
        assertEquals("image/jpeg", answer.headers().firstValue("Content-Type").orElse(null));
    }

    /**
     * Lets binary deliveries read files outside of the test viewer home, which is a folder of the source tree, by moving the viewer home to the
     * file system root.
     */
    private void deliverFilesOutsideViewerHome() {
        Mockito.doReturn(sourceFolder.getRoot().toString()).when(DataManager.getInstance().getConfiguration()).getViewerHome();
    }

    /**
     * @see RecordFileResource#getSourceFile(String)
     * @verifies deliver customer file names
     */
    @Test
    void getSourceFile_shouldDeliverCustomerFileNames() throws Exception {
        deliverFilesOutsideViewerHome();
        Mockito.doReturn(sourceFolder.toString()).when(DataManager.getInstance().getConfiguration()).getOrigContentFolder();
        RecordTextApiChecks.assertCustomerNamedSourceFilesDelivered(getBaseUri(), sourceFolder);
        // Routes whose files are handed to the content server keep rejecting these characters
        for (String name : List.of("50%25.jpg", "x:y.jpg", "a$b.jpg")) {
            assertEquals(400, RecordImageApiChecks.get(getBaseUri(),
                    RecordImageApiChecks.path(MediaTestRecords.OPEN_PI, name, RecordImageApiChecks.INFO_JSON)).status(), name);
        }
    }

    /**
     * @see RecordFileResource#getDownloadedResource(String, String)
     * @verifies deliver customer file names
     */
    @Test
    void getDownloadedResource_shouldDeliverCustomerFileNames() throws Exception {
        deliverFilesOutsideViewerHome();
        Path taskFolder = Files.createDirectories(downloadFolder.resolve(MediaTestRecords.OPEN_PI).resolve(TASK_ID));
        Mockito.doReturn(downloadFolder.toString()).when(DataManager.getInstance().getConfiguration()).getDownloadFolder("resource");
        for (String[] name : RecordTextApiChecks.CUSTOMER_NAMES) {
            Files.writeString(taskFolder.resolve(name[1]), name[1]);
            Answer answer = RecordImageApiChecks.get(getBaseUri(), resource(TASK_ID + "/" + name[0]));
            assertEquals(200, answer.status(), name[1]);
            assertEquals(name[1], answer.text(), name[1]);
        }
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies deliver audio and video derivatives
     */
    @Test
    void getMediaFile_shouldDeliverAudioAndVideoDerivatives() throws Exception {
        deliverFilesOutsideViewerHome();
        for (String name : List.of(MediaTestRecords.NAME_VIDEO_WEBM, MediaTestRecords.NAME_AUDIO_OGG)) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), RecordTextApiChecks.files(MediaTestRecords.AV_PI, "media", name));
            assertEquals(200, answer.status(), name);
            assertTrue(answer.body().length > 100, name);
        }
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies return 403 without required download ticket
     */
    @Test
    void getMediaFile_shouldReturn403WithoutRequiredDownloadTicket() throws Exception {
        assertDownloadTicketRequired(RecordTextApiChecks.files(MediaTestRecords.RESTRICTED_PI, "media", MediaTestRecords.NAME_DOWNLOAD_RESOURCE));
    }

    /**
     * @see RecordFileResource#getSourceFile(String)
     * @verifies return 403 without required download ticket
     */
    @Test
    void getSourceFile_shouldReturn403WithoutRequiredDownloadTicket() throws Exception {
        assertDownloadTicketRequired(RecordTextApiChecks.files(MediaTestRecords.RESTRICTED_PI, "source", MediaTestRecords.NAME_SOURCE_FILE));
    }

    /**
     * Grants the download privileges of the restricted record to the local IP range with a licence that requires a download ticket, and checks
     * that the url is denied without ticket and delivered with one.
     */
    private void assertDownloadTicketRequired(String url) throws Exception {
        deliverFilesOutsideViewerHome();
        assertEquals(403, RecordImageApiChecks.get(getBaseUri(), url).status());
        License license = new License();
        license.setLicenseType(DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION));
        license.setPrivileges(
                new HashSet<>(Set.of(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES, IPrivilegeHolder.PRIV_DOWNLOAD_ORIGINAL_CONTENT)));
        license.setTicketRequired(true);
        LicenseRightsHolder holder = new LicenseRightsHolder(license);
        holder.setType(License.AccessType.IP_RANGE);
        holder.setIpRange(DataManager.getInstance().getDao().getIpRange(LOCAL_IP_RANGE_ID));
        license.getLicensees().add(holder);
        license = DataManager.getInstance().getDao().addLicense(license);
        try {
            Answer withoutTicket = RecordImageApiChecks.get(getBaseUri(), url);
            assertEquals(403, withoutTicket.status());
            HttpResponse<byte[]> withTicket = HttpClient.newHttpClient()
                    .send(HttpRequest.newBuilder(URI.create(getBaseUri().toString().replaceAll("/+$", "") + url))
                            .header(TicketFilter.HEADER, MediaTestRecords.RESTRICTED_PI)
                            .GET()
                            .build(), HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, withTicket.statusCode());
            assertTrue(withTicket.body().length > 0);
        } finally {
            DataManager.getInstance().getDao().deleteLicense(license);
        }
    }

    /**
     * Puts a download ticket for the record named in a request header into the session of the request, as the ticket dialog does, before the
     * media file resolution decides access.
     */
    @Priority(Priorities.AUTHENTICATION)
    public static class TicketFilter implements ContainerRequestFilter {

        static final String HEADER = "X-Test-Download-Ticket";

        @Context
        private HttpServletRequest servletRequest;

        @Override
        public void filter(ContainerRequestContext requestContext) {
            String pi = requestContext.getHeaderString(HEADER);
            if (pi != null) {
                AccessConditionUtils.addDownloadTicketToSession(pi, servletRequest.getSession(true));
            }
        }
    }

    @Override
    protected DeploymentContext configureDeployment() {
        AbstractBinder binder = new AbstractBinder() {

            @Override
            protected void configure() {
                bind(urls).to(AbstractApiUrlManager.class);
                bind(DataManager.getInstance().getConfiguration()).to(Configuration.class);
            }
        };
        ResourceConfig config = new Application(binder).register(TicketFilter.class);
        return ServletDeploymentContext.forServlet(new ServletContainer(config)).build();
    }
}
