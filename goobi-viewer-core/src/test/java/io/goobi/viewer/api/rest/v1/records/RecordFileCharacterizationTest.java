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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v1 record file routes (texts, transcripts, source, media, downloaded resources, MEI) and of the record level
 * text routes for the synthetic media test records.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index and their files in the data repository
 * named by the index. Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change.
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off; otherwise every access condition would be granted. The
 * delivery of binary files requires the file to lie within the viewer home; the test viewer home is a relative folder of the source tree while the
 * index names an absolute data repository, so the viewer home is widened to the root of the data repository's file system, as in an installation
 * where the data repositories lie below the viewer home. Downloaded external resources are read from a temporary folder.
 */
class RecordFileCharacterizationTest extends AbstractRestApiTest {

    private static final String CACHE_NO_STORE = "no-store";
    private static final String TEXT_XML = "text/xml;charset=UTF-8";
    private static final String TEXT_PLAIN = "text/plain;charset=UTF-8";
    private static final String APPLICATION_JSON = "application/json";

    /** Base name of the TIFF page of {@link MediaTestRecords#OPEN_PI}; its ALTO and plain text files carry the same base name. */
    private static final String BASE_TIF = "00000015";
    /** Page of {@link MediaTestRecords#RESTRICTED_PI} with ALTO and plain text. */
    private static final String BASE_RESTRICTED = "a,b_03";
    /** German CMDI file of {@link MediaTestRecords#OPEN_PI}. */
    private static final String CMDI_DE = "mediatest_open_de.xml";
    private static final String TASK_ID = "task1";
    private static final String RESOURCE_NAME = "datei.txt";
    private static final String RESOURCE_CONTENT = "mediatest resource";

    @TempDir
    private Path downloadFolder;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Path dataRepository = Path.of(DataFileTools.getDataRepositoryPathForRecord(MediaTestRecords.OPEN_PI));
        Mockito.doReturn(dataRepository.getRoot().toString()).when(config).getViewerHome();
        Mockito.doReturn(downloadFolder.toString()).when(config).getDownloadFolder("resource");
        // The test configuration limits the record level texts to a size below the texts of the open record
        Mockito.doReturn(Integer.MAX_VALUE).when(config).getMaxAggregateAltoSize();
        Mockito.doReturn(Integer.MAX_VALUE).when(config).getMaxAggregateFulltextSize();
        DataManager.getInstance().injectConfiguration(config);
        for (String pi : List.of(MediaTestRecords.OPEN_PI, MediaTestRecords.RESTRICTED_PI)) {
            Path taskFolder = Files.createDirectories(downloadFolder.resolve(pi).resolve(TASK_ID));
            Files.writeString(taskFolder.resolve(RESOURCE_NAME), RESOURCE_CONTENT);
        }
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies return alto xml for open page
     */
    @Test
    void getAlto_shouldReturnAltoXmlForOpenPage() {
        for (String name : List.of(BASE_TIF + ".xml", "seite%2001.xml")) {
            try (Response response = get(files(MediaTestRecords.OPEN_PI, "alto", name))) {
                assertEquals(200, response.getStatus(), name);
                assertEquals(TEXT_XML, response.getHeaderString(HttpHeaders.CONTENT_TYPE), name);
                assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), name);
                assertTrue(response.readEntity(String.class).contains("<alto"), name);
            }
        }
    }

    /**
     * The space encoded as '+', as the viewer encodes it in image urls, is decoded like '%20'.
     *
     * @see RecordFileResource#getAlto(String)
     * @verifies return alto xml for plus encoded space in file name of open record
     */
    @Test
    void getAlto_shouldReturnAltoXmlForPlusEncodedSpaceInFileNameOfOpenRecord() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "alto", "seite+01.xml"))) {
            assertEquals(200, response.getStatus());
            assertTrue(response.readEntity(String.class).contains("<alto"));
        }
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getAlto_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "alto", BASE_RESTRICTED + ".xml"));
    }

    /**
     * The page named by its ALTO file name delivers the stored plain text file with the same base name instead of text converted from ALTO.
     *
     * @see RecordFileResource#getPlaintext(String)
     * @verifies return stored text for alto file name
     */
    @Test
    void getPlaintext_shouldReturnStoredTextForAltoFileName() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "plaintext", BASE_TIF + ".xml"))) {
            assertEquals(200, response.getStatus());
            assertEquals(TEXT_PLAIN, response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("mediatestfulltext15", response.readEntity(String.class));
        }
    }

    /**
     * The indexer stores no plain text file name when ALTO exists; the plain text file name is found through the ALTO file name of its page.
     *
     * @see RecordFileResource#getPlaintext(String)
     * @verifies return stored text for plain text file name of open record
     */
    @Test
    void getPlaintext_shouldReturnStoredTextForPlainTextFileNameOfOpenRecord() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "plaintext", BASE_TIF + ".txt"))) {
            assertEquals(200, response.getStatus());
            assertEquals("mediatestfulltext15", response.readEntity(String.class));
        }
    }

    /**
     * @see RecordFileResource#getPlaintext(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getPlaintext_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "plaintext", BASE_RESTRICTED + ".xml"));
    }

    /**
     * @see RecordFileResource#getTEI(String)
     * @verifies return tei xml for open page
     */
    @Test
    void getTEI_shouldReturnTeiXmlForOpenPage() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "tei", BASE_TIF + ".xml"))) {
            assertEquals(200, response.getStatus());
            assertEquals(TEXT_XML, response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(String.class).contains("<TEI"));
        }
    }

    /**
     * @see RecordFileResource#getTEI(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getTEI_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "tei", BASE_RESTRICTED + ".xml"));
    }

    /**
     * Pins current behaviour: the CMDI document is delivered as octet stream although it is XML. The file name is the name of the CMDI file the
     * language selects.
     *
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies return german cmdi as octet stream for lang de
     */
    @Test
    void getCMDI_shouldReturnGermanCmdiAsOctetStreamForLangDe() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "cmdi", CMDI_DE) + "?lang=de")) {
            assertEquals(200, response.getStatus());
            assertEquals("application/octet-stream", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(String.class).contains("<CMD"));
        }
    }

    /**
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies return 404 for page file name
     */
    @Test
    void getCMDI_shouldReturn404ForPageFileName() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "cmdi", MediaTestRecords.NAME_TIF) + "?lang=de")) {
            assertEquals(404, response.getStatus());
        }
    }

    /**
     * Pins current behaviour: without lang parameter the language of the request locale (English) is used, for which no CMDI file exists.
     *
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies return 404 without lang parameter
     */
    @Test
    void getCMDI_shouldReturn404WithoutLangParameter() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "cmdi", CMDI_DE))) {
            assertEquals(404, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getCMDI_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "cmdi", MediaTestRecords.NAME_COMMA) + "?lang=de");
    }

    /**
     * @see RecordFileResource#getTranscript(String)
     * @verifies return json transcript for open record
     */
    @Test
    void getTranscript_shouldReturnJsonTranscriptForOpenRecord() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "transcript", MediaTestRecords.NAME_TRANSCRIPT_JSON))) {
            assertEquals(200, response.getStatus());
            assertEquals("application/json;charset=UTF-8", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(String.class).contains("\"start\""));
        }
    }

    /**
     * @see RecordFileResource#getTranscript(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getTranscript_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "transcript", MediaTestRecords.NAME_TRANSCRIPT_JSON));
    }

    /**
     * @see RecordFileResource#getVttTranscript(String)
     * @verifies return converted transcript for open record
     */
    @Test
    void getVttTranscript_shouldReturnConvertedTranscriptForOpenRecord() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "transcript/vtt", MediaTestRecords.NAME_TRANSCRIPT_VTT))) {
            assertEquals(200, response.getStatus());
            assertEquals("application/json;charset=UTF-8", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(String.class).startsWith("[{\"start\""));
        }
    }

    /**
     * @see RecordFileResource#getVttTranscript(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getVttTranscript_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "transcript/vtt", MediaTestRecords.NAME_TRANSCRIPT_VTT));
    }

    /**
     * @see RecordFileResource#getSourceFile(String)
     * @verifies return source file as attachment for open record
     */
    @Test
    void getSourceFile_shouldReturnSourceFileAsAttachmentForOpenRecord() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "source", MediaTestRecords.NAME_SOURCE_FILE))) {
            assertEquals(200, response.getStatus());
            assertEquals("application/pdf", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"original.pdf\"; filename*=UTF-8''original.pdf", response.getHeaderString("Content-Disposition"));
            assertTrue(startsWith(response.readEntity(byte[].class), "%PDF"));
        }
    }

    /**
     * @see RecordFileResource#getSourceFile(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getSourceFile_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "source", MediaTestRecords.NAME_SOURCE_FILE));
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies return download resource as attachment for open record
     */
    @Test
    void getMediaFile_shouldReturnDownloadResourceAsAttachmentForOpenRecord() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "media", MediaTestRecords.NAME_DOWNLOAD_RESOURCE))) {
            assertEquals(200, response.getStatus());
            assertEquals("application/pdf", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"beilage.pdf\"; filename*=UTF-8''beilage.pdf", response.getHeaderString("Content-Disposition"));
            assertTrue(startsWith(response.readEntity(byte[].class), "%PDF"));
        }
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies return zip of model and companion folder for 3d object
     */
    @Test
    void getMediaFile_shouldReturnZipOfModelAndCompanionFolderFor3dObject() {
        try (Response response = get(files(MediaTestRecords.OBJECT_PI, "media", MediaTestRecords.NAME_OBJECT))) {
            assertEquals(200, response.getStatus());
            assertEquals("application/zip", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"modell.zip\"; filename*=UTF-8''modell.zip", response.getHeaderString("Content-Disposition"));
            assertTrue(startsWith(response.readEntity(byte[].class), "PK"));
        }
    }

    /**
     * @see RecordFileResource#getMediaFile(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getMediaFile_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "media", MediaTestRecords.NAME_DOWNLOAD_RESOURCE));
    }

    /**
     * @see RecordFileResource#getDownloadedResource(String, String)
     * @verifies return downloaded resource as attachment for open record
     */
    @Test
    void getDownloadedResource_shouldReturnDownloadedResourceAsAttachmentForOpenRecord() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "resources", TASK_ID + "/" + RESOURCE_NAME))) {
            assertEquals(200, response.getStatus());
            assertEquals("text/plain", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"datei.txt\"; filename*=UTF-8''datei.txt", response.getHeaderString("Content-Disposition"));
            assertEquals(RESOURCE_CONTENT, response.readEntity(String.class));
        }
    }

    /**
     * @see RecordFileResource#getDownloadedResource(String, String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getDownloadedResource_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "resources", TASK_ID + "/" + RESOURCE_NAME));
    }

    /**
     * @see RecordFileResource#getMEI()
     * @verifies return 204 for record without mei
     */
    @Test
    void getMEI_shouldReturn204ForRecordWithoutMei() {
        try (Response response = get("/records/" + MediaTestRecords.OPEN_PI + "/files/mei")) {
            assertEquals(204, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * @see RecordFileResource#getMEI()
     * @verifies return 403 for restricted record
     */
    @Test
    void getMEI_shouldReturn403ForRestrictedRecord() {
        assertDenied("/records/" + MediaTestRecords.RESTRICTED_PI + "/files/mei");
    }

    /**
     * The record level ALTO and plain text routes deliver the record although the file name {@code x@7.xml} of one page is no valid name for the
     * legacy file name check.
     *
     * @see RecordResource#getAlto()
     * @verifies deliver record with at sign in file name
     */
    @Test
    void getAlto_shouldDeliverRecordWithAtSignInFileName() {
        for (String route : List.of("/alto", "/alto.zip", "/plaintext", "/plaintext.zip")) {
            try (Response response = get("/records/" + MediaTestRecords.OPEN_PI + route)) {
                assertEquals(200, response.getStatus(), route);
            }
        }
        try (Response response = get("/records/" + MediaTestRecords.OPEN_PI + "/plaintext")) {
            assertTrue(response.readEntity(String.class).contains("mediatestalto7"));
        }
    }

    /**
     * @see RecordResource#getTeiLanguage(String)
     * @verifies return tei and cmdi of open record
     */
    @Test
    void getTeiLanguage_shouldReturnTeiAndCmdiOfOpenRecord() {
        for (String route : List.of("/tei", "/tei/de", "/cmdi/de")) {
            try (Response response = get("/records/" + MediaTestRecords.OPEN_PI + route)) {
                assertEquals(200, response.getStatus(), route);
                assertEquals(TEXT_XML, response.getHeaderString(HttpHeaders.CONTENT_TYPE), route);
                assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), route);
                assertTrue(response.readEntity(String.class).startsWith("<?xml"), route);
            }
        }
    }

    /**
     * @see RecordResource#getTeiAsZip(String)
     * @verifies return zip attachment of open record
     */
    @Test
    void getTeiAsZip_shouldReturnZipAttachmentOfOpenRecord() {
        try (Response response = get("/records/" + MediaTestRecords.OPEN_PI + "/tei.zip")) {
            assertEquals(200, response.getStatus());
            assertEquals("application/zip;charset=UTF-8", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"mediatest_open_tei.zip\"", response.getHeaderString("Content-Disposition"));
            assertTrue(startsWith(response.readEntity(byte[].class), "PK"));
        }
    }

    /**
     * @see RecordResource#getTei()
     * @verifies return 403 for restricted record
     */
    @Test
    void getTei_shouldReturn403ForRestrictedRecord() {
        for (String route : List.of("/plaintext", "/plaintext.zip", "/alto", "/alto.zip", "/tei", "/tei/de", "/tei.zip", "/cmdi/de")) {
            assertDenied("/records/" + MediaTestRecords.RESTRICTED_PI + route);
        }
    }

    private void assertDenied(String url) {
        try (Response response = get(url)) {
            assertEquals(403, response.getStatus(), url);
            assertEquals(APPLICATION_JSON, response.getHeaderString(HttpHeaders.CONTENT_TYPE), url);
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), url);
        }
    }

    private static String files(String pi, String route, String name) {
        return "/records/" + pi + "/files/" + route + "/" + name;
    }

    private Response get(String url) {
        URI uri = URI.create(url);
        WebTarget target = target(uri.getRawPath());
        if (uri.getRawQuery() != null) {
            for (String param : uri.getRawQuery().split("&")) {
                String[] keyValue = param.split("=", 2);
                target = target.queryParam(keyValue[0], keyValue[1]);
            }
        }
        return target.property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }

    private static boolean startsWith(byte[] body, String prefix) {
        byte[] expected = prefix.getBytes(StandardCharsets.US_ASCII);
        return body.length >= expected.length && Arrays.equals(Arrays.copyOf(body, expected.length), expected);
    }
}
