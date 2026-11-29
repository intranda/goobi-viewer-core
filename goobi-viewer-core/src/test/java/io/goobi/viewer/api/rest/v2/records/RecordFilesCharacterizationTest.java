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
package io.goobi.viewer.api.rest.v2.records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v2 record file routes (ALTO, plain text, TEI, source, CMDI) for the synthetic media test records.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index and their files in the data repository
 * named by the index. Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change.
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off; otherwise every access condition would be granted. The
 * delivery of source files requires the file to lie within the viewer home; the test viewer home is a relative folder of the source tree while the
 * index names an absolute data repository, so the viewer home is widened to the root of the data repository's file system, as in an installation
 * where the data repositories lie below the viewer home.
 */
class RecordFilesCharacterizationTest extends AbstractRestApiTest {

    private static final String CACHE_NO_STORE = "no-store";
    private static final String TEXT_XML = "text/xml;charset=UTF-8";

    /** Base name of the TIFF page of {@link MediaTestRecords#OPEN_PI}; its ALTO and plain text files carry the same base name. */
    private static final String BASE_TIF = "00000015";
    /** Page of {@link MediaTestRecords#RESTRICTED_PI} with ALTO and plain text. */
    private static final String BASE_RESTRICTED = "a,b_03";
    /** German CMDI file of {@link MediaTestRecords#OPEN_PI}. */
    private static final String CMDI_DE = "mediatest_open_de.xml";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Path dataRepository = Path.of(DataFileTools.getDataRepositoryPathForRecord(MediaTestRecords.OPEN_PI));
        Mockito.doReturn(dataRepository.getRoot().toString()).when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see RecordFilesResource#getAlto(String)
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
     * @see RecordFilesResource#getAlto(String)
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
     * @see RecordFilesResource#getAlto(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getAlto_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "alto", BASE_RESTRICTED + ".xml"));
    }

    /**
     * The page named by its ALTO file name delivers the stored plain text file with the same base name instead of text converted from ALTO.
     *
     * @see RecordFilesResource#getPlaintext(String)
     * @verifies return stored text for alto file name
     */
    @Test
    void getPlaintext_shouldReturnStoredTextForAltoFileName() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "plaintext", BASE_TIF + ".xml"))) {
            assertEquals(200, response.getStatus());
            assertEquals("text/plain;charset=UTF-8", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("mediatestfulltext15", response.readEntity(String.class));
        }
    }

    /**
     * The indexer stores no plain text file name when ALTO exists; the plain text file name is found through the ALTO file name of its page.
     *
     * @see RecordFilesResource#getPlaintext(String)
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
     * @see RecordFilesResource#getPlaintext(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getPlaintext_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "plaintext", BASE_RESTRICTED + ".xml"));
    }

    /**
     * @see RecordFilesResource#getTEI(String)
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
     * @see RecordFilesResource#getTEI(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getTEI_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "tei", BASE_RESTRICTED + ".xml"));
    }

    /**
     * @see RecordFilesResource#getSourceFile(String)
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
     * @see RecordFilesResource#getSourceFile(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getSourceFile_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "source", MediaTestRecords.NAME_SOURCE_FILE));
    }

    /**
     * Pins current behaviour: the CMDI document is delivered as plain text although it is XML (v1 delivers it as octet stream). The file name
     * is the name of the CMDI file the language selects.
     *
     * @see RecordFilesResource#getCMDI(String, String)
     * @verifies return german cmdi as plain text for lang de
     */
    @Test
    void getCMDI_shouldReturnGermanCmdiAsPlainTextForLangDe() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "cmdi", CMDI_DE) + "?lang=de")) {
            assertEquals(200, response.getStatus());
            assertEquals("text/plain", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertTrue(response.readEntity(String.class).contains("<CMD"));
        }
    }

    /**
     * @see RecordFilesResource#getCMDI(String, String)
     * @verifies return 404 for page file name
     */
    @Test
    void getCMDI_shouldReturn404ForPageFileName() {
        try (Response response = get(files(MediaTestRecords.OPEN_PI, "cmdi", MediaTestRecords.NAME_TIF) + "?lang=de")) {
            assertEquals(404, response.getStatus());
        }
    }

    /**
     * @see RecordFilesResource#getCMDI(String, String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getCMDI_shouldReturn403ForRestrictedRecord() {
        assertDenied(files(MediaTestRecords.RESTRICTED_PI, "cmdi", MediaTestRecords.NAME_COMMA) + "?lang=de");
    }

    private void assertDenied(String url) {
        try (Response response = get(url)) {
            assertEquals(403, response.getStatus(), url);
            assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE), url);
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
