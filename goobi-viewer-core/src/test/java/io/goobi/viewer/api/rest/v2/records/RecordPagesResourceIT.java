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

import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_ANNOTATIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_CANVAS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_COMMENTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.intranda.api.annotation.wa.collection.AnnotationPage;
import io.goobi.viewer.api.rest.AnnotationIndexStub;
import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * @author florian
 *
 */
class RecordPagesResourceIT extends AbstractRestApiTest {

    private static final String PI = "PPN743674162";
    private static final String PAGENO = "10";
    private static final String PI_ANNOTATIONS = "PI_1";
    private static final String PI_SPACE_IN_FILENAME = "4fda256e-70b3-11ea-b891-08606e6a464a";
    private static final String PAGENO_ANNOTATIONS = "1";

    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        SolrDocumentList solrDocs = new SolrDocumentList();
        solrDocs.add(new SolrDocument(Map.of(SolrConstants.ACCESSCONDITION, List.of(SolrConstants.OPEN_ACCESS_VALUE))));

        SolrSearchIndex defaultIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex mockedIndex = Mockito.spy(defaultIndex);
        // same query as AccessConditionUtils.getPageQuery (page documents only)
        String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + PI_ANNOTATIONS + " +" + SolrConstants.ORDER + ":" + PAGENO_ANNOTATIONS + " +"
                + SolrConstants.DOCTYPE + ":" + SolrConstants.DocType.PAGE.name();
        Mockito.when(mockedIndex.search(query, 1, null, Collections.singletonList(SolrConstants.ACCESSCONDITION), Collections.emptyList()))
                .thenReturn(solrDocs);

        DataManager.getInstance().injectSearchIndex(mockedIndex);
    }

    /**
     * Jersey returns 400 Bad Request when it cannot convert a path parameter to the declared type (Integer). Verifies the
     * documented @ApiResponse(400) is reachable.
     * 
     * @verifies return 400 when invalid page no
     * @see RecordPagesResource#getCanvas
     */
    @Test
    void getCanvas_shouldReturn400WhenInvalidPageNo() {
        String url = urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(PI, "not-a-number").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(400, response.getStatus(), "Non-integer pageNo should return 400");
        }
    }

    /**
     * @verifies return non null result
     * @see RecordPagesResource#getCanvas
     */
    @Test
    void getCanvas_shouldReturnNonNullResult() {
        String url = urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(PI, PAGENO).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            String entity = response.readEntity(String.class);
            assertNotNull(entity);
            JSONObject canvas = new JSONObject(entity);
            assertEquals(url, canvas.getString("id"));
            assertEquals("Canvas", canvas.getString("type"));
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v2.records.RecordPagesResource#getAnnotationsForRecord()}.
     *
     * @verifies return published annotations of page with correct count
     * @see RecordPagesResource#getAnnotationsForRecord
     */
    @Test
    void getAnnotationsForRecord_shouldReturnPublishedAnnotationsOfPageWithCorrectCount() throws Exception {
        int order = Integer.parseInt(PAGENO_ANNOTATIONS);
        SolrDocument doc1 = AnnotationIndexStub.campaignAnnotationDoc(PI_ANNOTATIONS, order);
        SolrDocument doc2 = AnnotationIndexStub.campaignAnnotationDoc(PI_ANNOTATIONS, order);
        SolrDocument doc3 = AnnotationIndexStub.campaignAnnotationDoc(PI_ANNOTATIONS, order);
        AnnotationIndexStub stub = AnnotationIndexStub.install(List.of(doc1, doc2, doc3));
        try {
            try (Response response = target(urls.path(RECORDS_PAGES, RECORDS_PAGES_ANNOTATIONS).params(PI_ANNOTATIONS, PAGENO_ANNOTATIONS).build())
                    .request()
                    .accept(MediaType.APPLICATION_JSON)
                    .get()) {
                assertEquals(200, response.getStatus(), "Should return status 200");
                AnnotationPage annoPage = mapper.readValue(response.readEntity(String.class), AnnotationPage.class);
                assertEquals("AnnotationPage", annoPage.getType());
                assertEquals(3, annoPage.getItems().size());
                assertEquals(
                        List.of(AnnotationIndexStub.annotationId(doc1), AnnotationIndexStub.annotationId(doc2),
                                AnnotationIndexStub.annotationId(doc3)),
                        annoPage.getItems().stream().map(a -> AnnotationIndexStub.lastSegment(a.getId())).toList());
            }
            List<String> queries = stub.annotationQueries();
            assertFalse(queries.isEmpty());
            queries.forEach(q -> assertTrue(AnnotationIndexStub.filtersPublished(q), q));
        } finally {
            stub.restore();
        }
    }

    /**
     * Test method for {@link io.goobi.viewer.api.rest.v2.records.RecordPagesResource#getCommentsForPage()}.
     *
     * @verifies return published comments of page
     * @see RecordPagesResource#getCommentsForPage
     */
    @Test
    void getCommentsForPage_shouldReturnPublishedCommentsOfPage() throws Exception {
        int order = Integer.parseInt(PAGENO_ANNOTATIONS);
        SolrDocument doc1 = AnnotationIndexStub.commentDoc(PI_ANNOTATIONS, order);
        SolrDocument doc2 = AnnotationIndexStub.commentDoc(PI_ANNOTATIONS, order);
        AnnotationIndexStub stub = AnnotationIndexStub.install(List.of(doc1, doc2));
        try {
            try (Response response = target(urls.path(RECORDS_PAGES, RECORDS_PAGES_COMMENTS).params(PI_ANNOTATIONS, PAGENO_ANNOTATIONS).build())
                    .request()
                    .accept(MediaType.APPLICATION_JSON)
                    .get()) {
                assertEquals(200, response.getStatus(), "Should return status 200");
                AnnotationPage annoPage = mapper.readValue(response.readEntity(String.class), AnnotationPage.class);
                assertEquals("AnnotationPage", annoPage.getType());
                assertEquals(2, annoPage.getItems().size());
                assertEquals(List.of(AnnotationIndexStub.annotationId(doc1), AnnotationIndexStub.annotationId(doc2)),
                        annoPage.getItems().stream().map(a -> AnnotationIndexStub.lastSegment(a.getId())).toList());
            }
            List<String> queries = stub.annotationQueries();
            assertFalse(queries.isEmpty());
            queries.forEach(q -> assertTrue(AnnotationIndexStub.filtersPublished(q), q));
        } finally {
            stub.restore();
        }
    }

    /**
     * @verifies escape spaces in filenames in rendering urls
     */
    @Test
    void getCanvas_shouldEscapeSpacesInFilenamesInRenderingUrls() {
        DataManager.getInstance().getConfiguration().overrideValue("webapi.iiif.rendering.viewer[@enabled]", true);
        Assertions.assertTrue(DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingViewer());
        DataManager.getInstance().getConfiguration().overrideValue("webapi.iiif.rendering.pdf[@enabled]", true);
        Assertions.assertTrue(DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingPDF());

        String url = urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(PI_SPACE_IN_FILENAME, "1").build();
        try (Response response = target(url)
                .request()
                .get()) {
            assertEquals(200, response.getStatus(), response.getStatusInfo().getReasonPhrase());
            String entity = response.readEntity(String.class);
            assertNotNull(entity);
            JSONObject canvas = new JSONObject(entity);
            JSONArray renderings = canvas.getJSONArray("rendering");
            assertFalse(renderings.isEmpty());
            List linkList = renderings.toList();
            Map pdfLink = renderings.toList()
                    .stream()
                    .map(Map.class::cast)
                    .filter(map -> "Text".equals(map.get("type")))
                    .findAny()
                    .orElse(null);
            assertNotNull(pdfLink, "No PDF link in canvas");
            String id = (String) pdfLink.get("id");
            Assertions.assertTrue(id.contains("IMG+20200322+144253.jpg"), "Wrong filename in " + id);
        }
    }
}
