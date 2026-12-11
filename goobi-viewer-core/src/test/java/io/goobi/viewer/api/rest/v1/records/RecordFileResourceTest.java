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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_ALTO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_MEDIA;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_PLAINTEXT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_SOURCE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_TEI;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_TRANSCRIPT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_TRANSCRIPT_VTT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;

import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.TestSolr;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.DataManager;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * @author florian
 *
 */
class RecordFileResourceTest extends AbstractRestApiTest {

    private static final String PI = "PPN743674162";
    private static final String FILENAME = "00000010";

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @throws java.lang.Exception
     */
    @Override
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordFileResource#getAlto(java.lang.String)}.
     * @verifies return HTTP 200 with non blank content
     * @see RecordFileResource#getAlto
     */
    @Test
    void getAlto_shouldReturnHttp200WithNonBlankContent() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_ALTO).params(PI, FILENAME + ".xml").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.TEXT_XML)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            String data = response.readEntity(String.class);
            assertTrue(StringUtils.isNotBlank(data));
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordFileResource#getPlaintext(java.lang.String)}.
     * @verifies return HTTP 200 with non blank content
     * @see RecordFileResource#getPlaintext
     */
    @Test
    void getPlaintext_shouldReturnHttp200WithNonBlankContent() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_PLAINTEXT).params(PI, FILENAME + ".xml").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.TEXT_PLAIN)
                .get()) {
            assertEquals(200, response.getStatus(), response.getStatusInfo().getReasonPhrase());
            String data = response.readEntity(String.class);
            assertTrue(StringUtils.isNotBlank(data));
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordFileResource#getTEI(java.lang.String)}.
     * @verifies return HTTP 200 with non blank content
     * @see RecordFileResource#getTEI
     */
    @Test
    void getTEI_shouldReturnHttp200WithNonBlankContent() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_TEI).params(PI, FILENAME + ".xml").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.TEXT_XML)
                .get()) {
            assertEquals(200, response.getStatus(), response.getStatusInfo().getReasonPhrase());
            String data = response.readEntity(String.class);
            assertTrue(StringUtils.isNotBlank(data));
        }
    }

    /**
     * @verifies return expected value
     * @see RecordFileResource#getSourceFile
     */
    @Test
    void getSourceFile_shouldReturnExpectedValue() {
        // Source files are delivered only from below the viewer home, where the data repositories of an installation live
        DataManager.getInstance().getConfiguration().overrideValue("viewerHome", TestSolr.dataDir().toString() + "/");
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_SOURCE).params("mediatest_open", "original.pdf").build();
        try (Response response = target(url)
                .request()
                .get()) {
            assertEquals(200, response.getStatus(), response.getStatusInfo().getReasonPhrase());
            String contentType = response.getHeaderString("Content-Type");
            byte[] entity = response.readEntity(byte[].class);
            assertEquals("application/pdf", contentType);
            assertEquals("%PDF", new String(entity, 0, 4, StandardCharsets.US_ASCII));
        }
    }

    /**
     * @verifies return 404 for missing source file
     * @see RecordFileResource#getSourceFile
     */
    @Test
    void getSourceFile_shouldReturn404ForMissingSourceFile() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_SOURCE).params(PI, "bla.txt").build();
        try (Response response = target(url)
                .request()
                .get()) {
            assertEquals(404, response.getStatus(), response.getStatusInfo().getReasonPhrase());
        }
    }

    /**
     * @verifies return 404 for path traversal attempt
     * @see RecordFileResource#getSourceFile
     */
    @Test
    void getSourceFile_shouldReturn404ForPathTraversalAttempt() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_SOURCE).paramsEncoded(PI, "/../../../../..//etc/passwd").build();
        try (Response response = target(url)
                .request()
                .get()) {
            assertEquals(404, response.getStatus(), "Should return status 404");
        }
    }

    /**
     * @verifies return 404 for path traversal attempt
     * @see RecordFileResource#getMediaFile
     */
    @Test
    void getMediaFile_shouldReturn404ForPathTraversalAttempt() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_MEDIA).paramsEncoded(PI, "/../../../../..//etc/passwd").build();
        try (Response response = target(url)
                .request()
                .get()) {
            assertEquals(404, response.getStatus(), "Should return status 404");
        }
    }

    /**
     * @verifies return 400 if file name is not a json file
     * @see RecordFileResource#getTranscript
     */
    @Test
    void getTranscript_shouldReturn400IfFileNameIsNotAJsonFile() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_TRANSCRIPT).params(PI, FILENAME + ".txt").build();
        try (Response response = target(url).request().get()) {
            assertEquals(400, response.getStatus(), response.getStatusInfo().getReasonPhrase());
        }
    }

    /**
     * @verifies return 404 if no page lists the file
     * @see RecordFileResource#getTranscript
     */
    @Test
    void getTranscript_shouldReturn404IfNoPageListsTheFile() {
        // The test index has no page with FILENAME_JSON for this record
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_TRANSCRIPT).params(PI, FILENAME + ".json").build();
        try (Response response = target(url).request().accept(MediaType.APPLICATION_JSON).get()) {
            assertEquals(404, response.getStatus(), response.getStatusInfo().getReasonPhrase());
        }
    }

    /**
     * @verifies return 404 for path traversal attempt
     * @see RecordFileResource#getTranscript
     */
    @Test
    void getTranscript_shouldReturn404ForPathTraversalAttempt() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_TRANSCRIPT).paramsEncoded(PI, "/../../../../..//etc/passwd.json").build();
        try (Response response = target(url).request().get()) {
            assertEquals(404, response.getStatus(), "Should return status 404");
        }
    }

    /**
     * @verifies return 400 if file name is not a vtt file
     * @see RecordFileResource#getVttTranscript
     */
    @Test
    void getVttTranscript_shouldReturn400IfFileNameIsNotAVttFile() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_TRANSCRIPT_VTT).params(PI, FILENAME + ".json").build();
        try (Response response = target(url).request().get()) {
            assertEquals(400, response.getStatus(), response.getStatusInfo().getReasonPhrase());
        }
    }

    /**
     * @verifies return 404 if no page lists the file
     * @see RecordFileResource#getVttTranscript
     */
    @Test
    void getVttTranscript_shouldReturn404IfNoPageListsTheFile() {
        // The test index has no page with FILENAME_VTT for this record
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_TRANSCRIPT_VTT).params(PI, FILENAME + ".vtt").build();
        try (Response response = target(url).request().accept(MediaType.APPLICATION_JSON).get()) {
            assertEquals(404, response.getStatus(), response.getStatusInfo().getReasonPhrase());
        }
    }

    /**
     * @verifies return 404 for path traversal attempt
     * @see RecordFileResource#getVttTranscript
     */
    @Test
    void getVttTranscript_shouldReturn404ForPathTraversalAttempt() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_TRANSCRIPT_VTT).paramsEncoded(PI, "/../../../../..//etc/passwd.vtt").build();
        try (Response response = target(url).request().get()) {
            assertEquals(404, response.getStatus(), "Should return status 404");
        }
    }
}
