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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_ANNOTATIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_COMMENTS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LAYER;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LAYOUT_TAGS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LAYOUT_TAGS_INDEX;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_MANIFEST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_METADATA_SOURCE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_NER_TAGS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PODCAST_FEED;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RIS_FILE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RIS_TEXT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_TOC;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.apache.commons.lang3.reflect.FieldUtils;
import org.apache.solr.common.SolrDocument;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;

import de.intranda.api.annotation.wa.collection.AnnotationCollection;
import de.intranda.api.annotation.wa.collection.AnnotationPage;
import de.intranda.api.iiif.presentation.v2.Layer;
import io.goobi.viewer.api.rest.AnnotationIndexStub;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.PresentationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * @author florian
 *
 */
class RecordResourceTest extends AbstractRestApiTest {

    private static final String PI = "74241";
    private static final String PI_ANNOTATIONS = "PI_1";
    private static final String PI_NER = "PPN743674162";
    /** Access condition pdf_locked, for which the test database grants anonymous users no license. */
    private static final String PI_ACCESS_RESTRICTED = "PPNsas1_2_194";
    /** Open access record; its METS file is in src/test/resources/data/viewer/data/1/indexed_mets/ and has a PRESENTATION file group. */
    private static final String PI_WITH_METS_FILE = "PPN517154005";
    private static final Path METS_FIXTURE = Paths.get("src/test/resources/data/viewer/data/1/indexed_mets/PPN517154005.xml");

    /**
     * @throws java.lang.Exception
     */
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @throws java.lang.Exception
     */
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordResource#getRISAsFile()}.
     * 
     * @verifies return non null result
     * @see RecordResource#getRISAsFile
     */
    @Test
    void getRISAsFile_shouldReturnNonNullResult() {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_RIS_FILE).params(PI).build())
                .request()
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            assertTrue(entity.contains("TY  - BOOK"));
            assertTrue(entity.contains("CN  - 74241"));
            String fileName = PI + "_LOG_0000.ris";
            assertEquals("attachment; filename=\"" + fileName + "\"", response.getHeaderString("Content-Disposition"));
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordResource#getRISAsText()}.
     * 
     * @verifies return non null result
     * @see RecordResource#getRISAsText()
     */
    @Test
    void getRISAsText_shouldReturnNonNullResult() {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_RIS_TEXT).params(PI).build())
                .request()
                .accept(MediaType.TEXT_PLAIN)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            assertTrue(entity.contains("TY  - BOOK"));
            assertTrue(entity.contains("CN  - 74241"));
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordResource#getTOCAsText()}.
     * 
     * @verifies return non null result
     * @see RecordResource#getTOCAsText
     */
    @Test
    void getTOCAsText_shouldReturnNonNullResult() {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_TOC).params(PI).build())
                .request()
                .accept(MediaType.TEXT_PLAIN)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            assertTrue(entity.contains("NOBILTÀ PISANA OSSERVATA"));
            assertTrue(entity.contains("Wappen"));
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordResource#getAnnotationsForRecord(java.lang.String)}.
     *
     * @throws JsonProcessingException
     * @throws JsonMappingException
     * @verifies return non null result
     * @see RecordResource#getAnnotationsForRecord
     */
    @Test
    void getAnnotationsForRecord_shouldReturnNonNullResult() throws JsonMappingException, JsonProcessingException {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_ANNOTATIONS).params(PI_ANNOTATIONS).build())
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            AnnotationCollection collection = mapper.readValue(entity, AnnotationCollection.class);
            assertNotNull(collection);
            assertEquals(0l, collection.getTotalItems()); //no annotations indexed
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordResource#getCommentPageForRecord()}.
     *
     * @verifies return published comments of record
     * @see RecordResource#getCommentPageForRecord
     */
    @Test
    void getCommentPageForRecord_shouldReturnPublishedCommentsOfRecord() throws Exception {
        SolrDocument doc1 = AnnotationIndexStub.commentDoc(PI_ANNOTATIONS, 1);
        SolrDocument doc2 = AnnotationIndexStub.commentDoc(PI_ANNOTATIONS, 1);
        SolrDocument doc3 = AnnotationIndexStub.commentDoc(PI_ANNOTATIONS, 2);
        AnnotationIndexStub stub = AnnotationIndexStub.install(List.of(doc1, doc2, doc3));
        try {
            try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_COMMENTS).params(PI_ANNOTATIONS).build() + "1/")
                    .request()
                    .accept(MediaType.APPLICATION_JSON)
                    .get()) {
                assertEquals(200, response.getStatus(), "Should return status 200");
                AnnotationPage page = mapper.readValue(response.readEntity(String.class), AnnotationPage.class);
                assertEquals("AnnotationPage", page.getType());
                assertEquals(3, page.getItems().size());
                assertEquals(
                        List.of(AnnotationIndexStub.annotationId(doc1), AnnotationIndexStub.annotationId(doc2),
                                AnnotationIndexStub.annotationId(doc3)),
                        page.getItems().stream().map(a -> AnnotationIndexStub.lastSegment(a.getId())).toList());
            }
            List<String> queries = stub.annotationQueries();
            assertFalse(queries.isEmpty());
            queries.forEach(q -> assertTrue(AnnotationIndexStub.filtersPublished(q), q));
        } finally {
            stub.restore();
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordResource#getCommentPageForRecord()}.
     *
     * @verifies return 404 if record has no comments
     * @see RecordResource#getCommentPageForRecord
     */
    @Test
    void getCommentPageForRecord_shouldReturn404IfRecordHasNoComments() throws Exception {
        AnnotationIndexStub stub = AnnotationIndexStub.install(List.of());
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_COMMENTS).params(PI_ANNOTATIONS).build() + "1/")
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(404, response.getStatus(), "Should return status 404 for a record without comments");
        } finally {
            stub.restore();
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v1.records.RecordResource#getSource(java.lang.String)}.
     */
    //TODO: read some actual mets file from test index
    /**
     * @verifies return non null result
     * @see RecordResource#getSource
     */
    @Test
    void getSource_shouldReturnNonNullResult() {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_METADATA_SOURCE).params(PI).build())
                .request()
                .accept(MediaType.TEXT_XML)
                .get()) {
            assertEquals(404, response.getStatus(), "Should return status 404");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            assertNotNull(entity);
            JSONObject error = new JSONObject(entity);
            assertEquals("No source file found for 74241", error.getString("message"));
        }
    }

    /**
     * @verifies return 403 if metadata download is not allowed
     * @see RecordResource#getSource
     */
    @Test
    void getSource_shouldReturn403IfMetadataDownloadIsNotAllowed() {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_METADATA_SOURCE).params(PI_ACCESS_RESTRICTED).build())
                .request()
                .header("x-forwarded-for", "1.2.3.4")
                .accept(MediaType.TEXT_XML)
                .get()) {
            assertEquals(403, response.getStatus(), "Should return status 403");
            assertFalse(response.readEntity(String.class).contains("mets:"), "No METS content may be delivered");
        }
        // Control: an open access record passes the access check. Whether its source file exists depends on the machine (the test index points
        // it to /opt/digiverso/viewer/data/2), so the answer is 200 (filtered file) or 404, but never 403
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", "src/test/resources/xsl/");
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_METADATA_SOURCE).params(PI_WITH_METS_FILE).build())
                .request()
                .header("x-forwarded-for", "1.2.3.4")
                .accept(MediaType.TEXT_XML)
                .get()) {
            int status = response.getStatus();
            assertTrue(status == 200 || status == 404, "Open access record should pass the access check, but got " + status);
        }
    }

    /**
     * @verifies filter METS for non superuser
     * @see RecordResource#getSource
     */
    @Test
    void getSource_shouldFilterMETSForNonSuperuser() throws Exception {
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", "src/test/resources/xsl/");
        String entity;
        try (MockedStatic<DataFileTools> dataFileTools = mockSourceFilePath()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            createRecordResource(PI_WITH_METS_FILE).getSource().write(out);
            entity = out.toString(StandardCharsets.UTF_8);
        }
        assertTrue(Files.readString(METS_FIXTURE).contains("USE=\"PRESENTATION\""), "Fixture should contain a PRESENTATION file group");
        assertTrue(entity.contains("USE=\"DEFAULT\""), "Other file groups should be kept");
        assertFalse(entity.contains("USE=\"PRESENTATION\""), "PRESENTATION file group should be removed");
        assertFalse(entity.contains("FILEID=\"FILE_0000_PRESENTATION\""), "PRESENTATION file references should be removed");
    }

    /**
     * @verifies return 500 if METS filter fails
     * @see RecordResource#getSource
     */
    @Test
    void getSource_shouldReturn500IfMETSFilterFails() throws Exception {
        // The default test config folder (src/test/resources/) has no METS_filter.xsl; PresentationException is mapped to 500
        try (MockedStatic<DataFileTools> dataFileTools = mockSourceFilePath()) {
            RecordResource resource = createRecordResource(PI_WITH_METS_FILE);
            assertThrows(PresentationException.class, resource::getSource);
        }
    }

    /**
     * Static mocks only apply to the current thread, so tests that need a METS file on disk call the resource method directly instead of going
     * through the Jersey container. The test index points the record to a data repository that does not exist here.
     */
    private static MockedStatic<DataFileTools> mockSourceFilePath() {
        MockedStatic<DataFileTools> dataFileTools = Mockito.mockStatic(DataFileTools.class, Mockito.CALLS_REAL_METHODS);
        dataFileTools.when(() -> DataFileTools.getSourceFilePath(Mockito.eq(PI_WITH_METS_FILE + ".xml"), Mockito.any(), Mockito.anyString()))
                .thenReturn(METS_FIXTURE.toAbsolutePath().toString());
        return dataFileTools;
    }

    private static RecordResource createRecordResource(String pi) throws IllegalAccessException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        RecordResource resource = new RecordResource(request, pi);
        FieldUtils.writeField(resource, "servletRequest", request, true);
        return resource;
    }

    /**
     * @verifies return non null result
     * @see RecordResource#getManifest
     */
    @Test
    void getManifest_shouldReturnNonNullResult() {
        String url = urls.path(RECORDS_RECORD, RECORDS_MANIFEST).params(PI).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            assertNotNull(entity);
            JSONObject manifest = new JSONObject(entity);
            String id = manifest.getString("@id");
            assertEquals(url, id);

            //            Manifest manifest = mapper.readValue(entity, Manifest.class);
            //            assertEquals(URI.create(url), manifest.getId());
        }
    }

    /**
     * @verifies return non null result
     * @see RecordResource#getLayer
     */
    @Test
    void getLayer_shouldReturnNonNullResult() throws JsonMappingException, JsonProcessingException {
        String url = urls.path(RECORDS_RECORD, RECORDS_LAYER).params(PI, "ALTO").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            assertNotNull(entity);
            Layer layer = mapper.readValue(entity, Layer.class);
            assertEquals(URI.create(url), layer.getId());
        }
    }

    /**
     * @verifies return non null result
     * @see RecordResource#getNERTags
     */
    @Test
    void getNERTags_shouldReturnNonNullResult() {
        String url = urls.path(RECORDS_RECORD, RECORDS_NER_TAGS).params(PI_NER).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200: " + response.getStatusInfo().getReasonPhrase());
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            assertNotNull(entity);
            JSONObject doc = new JSONObject(entity);
            assertNotNull(doc.getJSONArray("pages"));
            assertEquals(322, doc.getJSONArray("pages").length());
        }
    }

    /**
     * @verifies return tag groups for record
     * @see RecordResource#getLayoutTags(Integer,Integer,Integer,String)
     */
    @Test
    void getLayoutTags_shouldReturnTagGroupsForRecord() {
        String url = urls.path(RECORDS_RECORD, RECORDS_LAYOUT_TAGS).params(PI_NER).build();
        try (Response response = target(url)
                .queryParam("start", 1)
                .queryParam("end", 3)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200: " + response.getStatusInfo().getReasonPhrase());
            String entity = response.readEntity(String.class);
            assertNotNull(entity);
            JSONObject doc = new JSONObject(entity);
            assertEquals(PI_NER, doc.getString("pi"));
            assertEquals(3, doc.getJSONArray("pages").length());
        }
    }

    /**
     * @verifies return 400 for step below one
     * @see RecordResource#getLayoutTags(Integer,Integer,Integer,String)
     */
    @Test
    void getLayoutTags_shouldReturn400ForStepBelowOne() {
        String url = urls.path(RECORDS_RECORD, RECORDS_LAYOUT_TAGS).params(PI_NER).build();
        try (Response response = target(url)
                .queryParam("step", 0)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(400, response.getStatus(), "Should return status 400: " + response.getStatusInfo().getReasonPhrase());
        }
    }

    /**
     * @verifies return index with page count
     * @see RecordResource#getLayoutTagIndex()
     */
    @Test
    void getLayoutTagIndex_shouldReturnIndexWithPageCount() {
        String url = urls.path(RECORDS_RECORD, RECORDS_LAYOUT_TAGS_INDEX).params(PI_NER).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200: " + response.getStatusInfo().getReasonPhrase());
            String entity = response.readEntity(String.class);
            assertNotNull(entity);
            JSONObject doc = new JSONObject(entity);
            assertEquals(PI_NER, doc.getString("pi"));
            assertEquals(322, doc.getInt("pageCount"));
            assertNotNull(doc.getJSONArray("tags"));
        }
    }

    /**
     * @verifies return 404 for unknown record
     * @see RecordResource#getLayoutTagIndex()
     */
    @Test
    void getLayoutTagIndex_shouldReturn404ForUnknownRecord() {
        String url = urls.path(RECORDS_RECORD, RECORDS_LAYOUT_TAGS_INDEX).params("PPN_does_not_exist").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(404, response.getStatus(), "Should return status 404: " + response.getStatusInfo().getReasonPhrase());
        }
    }

    //    @Test
    void testGetRequiredPrivilege() throws Exception {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURI()).thenReturn("/viewer/api/v1/records/PPN615391702/manifest/");
        Mockito.when(request.getRequestURL()).thenReturn(new StringBuffer("http://localhost:8082/viewer/api/v1/records/PPN615391702/manifest/"));

        ApiUrls urls = new ApiUrls("http://localhost:8082/viewer/api/v1");

        // Use a valid PI (non-empty, alphanumeric) to avoid IllegalRequestException from validatePi
        new RecordResource(request, "PPN615391702");
    }

    /**
     * Requests with PIs containing illegal characters must return HTTP 400. Characters in the PI blocklist (ILLEGAL_CHARS) should be rejected by
     * validatePi() in the constructor. Note: some characters like space (%20) or pipe (%7C) are rejected at the HTTP routing level before reaching
     * our constructor; we test characters that are valid in URL paths but in the PI blocklist and do reach the constructor.
     * 
     * @verifies invalid pi returns 400
     * @see RecordResource#try
     */
    @Test
    void try_shouldInvalidPiReturns400() {
        // exclamation mark - valid URL path character, in PI blocklist
        try (Response response = target("/records/invalid!pi/ris")
                .request()
                .get()) {
            assertEquals(400, response.getStatus(), "Exclamation mark in PI should return 400");
        }
        // at-sign - valid URL path character, in PI blocklist
        try (Response response = target("/records/invalid@pi/ris")
                .request()
                .get()) {
            assertEquals(400, response.getStatus(), "At-sign in PI should return 400");
        }
    }

    /**
     * Null PI must be rejected with BadRequestException, not silently accepted. This guards the fix that changed the condition from (pi != null &&
     * ...) to (pi == null || ...).
     * 
     * @verifies null pi throws bad request
     * @see RecordResource#validatePi
     */
    @Test
    void validatePi_shouldNullPiThrowsBadRequest() {
        assertThrows(jakarta.ws.rs.BadRequestException.class, () -> RecordResource.validatePi(null),
                "null PI should throw BadRequestException");
    }

    /**
     * Valid PIs must pass validatePi without throwing.
     * 
     * @verifies valid pi accepted
     * @see RecordResource#validatePi
     */
    @Test
    void validatePi_shouldValidPiAccepted() {
        assertDoesNotThrow(() -> RecordResource.validatePi("PPN615391702"));
        assertDoesNotThrow(() -> RecordResource.validatePi("valid_pi-1.0"));
    }

    /**
     * getRISAsFile() must return HTTP 404 (not 500) when the PI does not exist in the Solr index. This guards against getFirstDoc() returning null
     * and causing a NullPointerException.
     * 
     * @verifies return 404 when non existent pi
     * @see RecordResource#getRISAsFile
     */
    @Test
    void getRISAsFile_shouldReturn404WhenNonExistentPi() {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_RIS_FILE).params("NONEXISTENT_PI_99999").build())
                .request()
                .get()) {
            assertEquals(404, response.getStatus(), "Non-existent PI should return HTTP 404, not 500");
        }
    }

    /**
     * getRISAsText() must return HTTP 404 (not 500) when the PI does not exist in the Solr index. This guards against getFirstDoc() returning null
     * and causing a NullPointerException.
     * 
     * @verifies return 404 for given input
     * @see RecordResource#getRISAsText()
     */
    @Test
    void getRISAsText_shouldReturn404ForGivenInput() {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_RIS_TEXT).params("NONEXISTENT_PI_99999").build())
                .request()
                .accept(MediaType.TEXT_PLAIN)
                .get()) {
            assertEquals(404, response.getStatus(), "Non-existent PI should return HTTP 404, not 500");
        }
    }

    /**
     * @see RecordResource#getPodcastFeed()
     * @verifies return 404 for unknown show
     */
    @Test
    void getPodcastFeed_shouldReturn404ForUnknownShow() {
        try (Response response = target(urls.path(RECORDS_RECORD, RECORDS_PODCAST_FEED).params("NONEXISTENT_PODCAST_99999").build())
                .request()
                .get()) {
            assertEquals(404, response.getStatus());
            // Distinguishes the builder's 404 from Jersey's 404 for an unmapped path
            assertTrue(response.readEntity(String.class).contains("No podcast found"));
        }
    }

    /**
     * @verifies return 400 for start or end below one
     * @see RecordResource#getLayoutTags(Integer,Integer,Integer,String)
     */
    @Test
    void getLayoutTags_shouldReturn400ForStartOrEndBelowOne() {
        String url = urls.path(RECORDS_RECORD, RECORDS_LAYOUT_TAGS).params(PI_NER).build();
        try (Response response = target(url).queryParam("start", 0).request().accept(MediaType.APPLICATION_JSON).get()) {
            assertEquals(400, response.getStatus(), "Should return status 400: " + response.getStatusInfo().getReasonPhrase());
        }
        try (Response response = target(url).queryParam("end", -1).request().accept(MediaType.APPLICATION_JSON).get()) {
            assertEquals(400, response.getStatus(), "Should return status 400: " + response.getStatusInfo().getReasonPhrase());
        }
    }

    /**
     * @see RecordResource#getNERTags(Integer,Integer,Integer,String)
     */
    @Test
    void getNERTags_shouldReturn400ForStartEndOrStepBelowOne() {
        String url = urls.path(RECORDS_RECORD, RECORDS_NER_TAGS).params(PI_NER).build();
        for (String param : List.of("start", "end", "step")) {
            try (Response response = target(url).queryParam(param, 0).request().accept(MediaType.APPLICATION_JSON).get()) {
                assertEquals(400, response.getStatus(), param + "=0 should return status 400: " + response.getStatusInfo().getReasonPhrase());
            }
        }
    }

}
