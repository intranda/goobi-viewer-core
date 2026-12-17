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
package io.goobi.viewer.model.iiif.search;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;


import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.goobi.viewer.MockedSearchIndex;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.SolrTools;

/**
 * Tests for the ANNOTATION branch of the IIIF search. Needs no Solr: the search index is a mock.
 */
class IIIFSearchBuilderAnnotationTest {

    private final ApiUrls urls = new ApiUrls("");
    private MockedSearchIndex index;

    @BeforeEach
    void setUp() throws Exception {
        index = MockedSearchIndex.install();
        // The access condition of requests is computed from the licence types; an empty list needs no database
        DataManager.getInstance().injectDao(mock(IDAO.class));
        DataManager.getInstance().getLicenseTypeCache().invalidate();
    }

    @AfterEach
    void tearDown() {
        index.restore();
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    private ArgumentCaptor<String> stubSearch(SolrDocumentList result) throws Exception {
        SolrSearchIndex mock = index.getMock();
        QueryResponse response = mock(QueryResponse.class);
        when(response.getResults()).thenReturn(result);
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        when(mock.search(query.capture(), anyInt(), anyInt(), anyList(), isNull(), anyList(), anyList(), isNull())).thenReturn(response);
        return query;
    }

    /**
     * @see IIIFSearchBuilder#searchAnnotations(String, String, int, int, jakarta.servlet.http.HttpServletRequest)
     * @verifies query published annotation docs
     */
    @Test
    void searchAnnotations_shouldQueryPublishedAnnotationDocs() throws Exception {
        ArgumentCaptor<String> query = stubSearch(new SolrDocumentList());

        new IIIFSearchBuilder(urls, "hello", "PPN1", null).searchAnnotations("hello", "PPN1", 0, 20, null);

        String q = query.getValue();
        Assertions.assertTrue(q.contains("+ANNOTATION_STATUS:PUBLISHED +ANNOTATION_TEXT:(hello)"), q);
        Assertions.assertTrue(q.contains("+DOCTYPE:ANNOTATION -ANNOTATION_GENERATOR:\"https://goobi.io/ns/annotation/generator/comments\""), q);
        Assertions.assertFalse(q.contains("ANNOTATION_CAMPAIGN_ID"), q);
        Assertions.assertTrue(q.contains("+PI_TOPSTRUCT:\"PPN1\""), q);
        Assertions.assertFalse(q.contains("UGC"), q);
    }

    /**
     * @see IIIFSearchBuilder#searchAnnotations(String, String, int, int, jakarta.servlet.http.HttpServletRequest)
     * @verifies not let user input break the query
     */
    @Test
    void searchAnnotations_shouldNotLetUserInputBreakTheQuery() throws Exception {
        ArgumentCaptor<String> query = stubSearch(new SolrDocumentList());

        String evil = "x) OR (DOCTYPE:ANNOTATION -ANNOTATION_STATUS:PUBLISHED \"";
        new IIIFSearchBuilder(urls, evil, "PPN1\" OR PI:*", null).searchAnnotations(evil, "PPN1\" OR PI:*", 0, 20, null);

        String q = query.getValue();
        Assertions.assertTrue(q.contains("+ANNOTATION_TEXT:(x\\) \"OR\" \\(DOCTYPE\\:ANNOTATION \\-ANNOTATION_STATUS\\:PUBLISHED \\\")"), q);
        Assertions.assertTrue(q.contains("+PI_TOPSTRUCT:\"PPN1\\\" OR PI:*\""), q);
    }

    /**
     * @see IIIFSearchBuilder#searchAnnotations(String, String, int, int, jakarta.servlet.http.HttpServletRequest)
     * @verifies keep truncation and neutralize operator words
     */
    @Test
    void searchAnnotations_shouldKeepTruncationAndNeutralizeOperatorWords() throws Exception {
        ArgumentCaptor<String> query = stubSearch(new SolrDocumentList());

        new IIIFSearchBuilder(urls, "hel* OR wor?d", "PPN1", null).searchAnnotations("hel* OR wor?d", "PPN1", 0, 20, null);

        Assertions.assertTrue(query.getValue().contains("+ANNOTATION_TEXT:(hel* \"OR\" wor\\?d)"), query.getValue());
    }

    /**
     * @see IIIFSearchBuilder#searchAnnotations(String, String, int, int, jakarta.servlet.http.HttpServletRequest)
     * @verifies restrict annotation docs to non-comment annotations
     */
    @Test
    void searchAnnotations_shouldRestrictAnnotationDocsToNonCommentAnnotations() throws Exception {
        ArgumentCaptor<String> query = stubSearch(new SolrDocumentList());

        new IIIFSearchBuilder(urls, "hello", "PPN1", null).searchAnnotations("hello", "PPN1", 0, 20, null);

        Assertions.assertTrue(query.getValue().contains(SolrAnnotationLister.displayAnnotationsQuery()), query.getValue());
    }

    /**
     * @see IIIFSearchBuilder#getAnnotationSearchQuery(String, String)
     * @verifies use display query without ugc
     */
    @Test
    void getAnnotationSearchQuery_shouldUseDisplayQueryWithoutUgc() {
        Assertions.assertEquals("+PI_TOPSTRUCT:\"PPN1\" +DOCTYPE:ANNOTATION -ANNOTATION_GENERATOR:\"https://goobi.io/ns/annotation/generator/comments\""
                + " +ANNOTATION_STATUS:PUBLISHED +ANNOTATION_TEXT:(hello)", IIIFSearchBuilder.getAnnotationSearchQuery("PPN1", "hello"));
    }

    /**
     * @see IIIFSearchBuilder#escapeSearchTerms(List, boolean)
     * @verifies survive clean up of the query
     */
    @Test
    void escapeSearchTerms_shouldSurviveCleanUpOfTheQuery() {
        String[] inputs = { "{a}(", "{ }\"", "A{ }\" B{ }) { }) { }( { }(the", "{!join from=PI to=PI}x", "}(", "{", "a WLP0\0b", "a WLP1\0b", "a\u3000NOT\u3000b",
                "a\u3000OR\u3000b" };
        String reference = IIIFSearchBuilder.getAnnotationSearchQuery("PPN1", "hello");
        String prefix = reference.substring(0, reference.indexOf("ANNOTATION_TEXT:(") + "ANNOTATION_TEXT:(".length());
        for (String input : inputs) {
            String raw = IIIFSearchBuilder.getAnnotationSearchQuery("PPN1",
                    IIIFSearchBuilder.escapeSearchTerms(IIIFSearchBuilder.splitSearchTerms(input), false));
            String q = SolrTools.cleanUpQuery(raw);
            Assertions.assertTrue(q.startsWith(prefix), input + " -> " + q);
            Assertions.assertTrue(q.contains("+ANNOTATION_STATUS:PUBLISHED +ANNOTATION_TEXT:("), input + " -> " + q);
            Assertions.assertFalse(q.contains("UGC"), input + " -> " + q);
            Assertions.assertTrue(q.contains("+PI_TOPSTRUCT:\"PPN1\""), input + " -> " + q);
            Assertions.assertEquals(0, balance(q), input + " -> " + q);
            Assertions.assertFalse(q.contains("{!"), input + " -> " + q);
            Assertions.assertFalse(q.contains("\0"), input + " -> " + q);
            if (input.contains("NOT") || input.contains("OR")) {
                Assertions.assertFalse(q.matches(".*[^\"]\\b(NOT|OR)\\b[^\"].*"), input + " -> " + q);
                Assertions.assertTrue(q.contains("\"NOT\"") || q.contains("\"OR\""), input + " -> " + q);
            }
        }
    }

    /** Number of unescaped opening minus closing parentheses outside of quotes. */
    private static int balance(String q) {
        int b = 0;
        boolean quoted = false;
        for (int i = 0; i < q.length(); i++) {
            char c = q.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (!quoted && c == '(') {
                b++;
            } else if (!quoted && c == ')') {
                b--;
            }
        }
        return b;
    }

    /**
     * @see IIIFSearchBuilder#searchAnnotations(String, String, int, int, jakarta.servlet.http.HttpServletRequest)
     * @verifies return hit for annotation doc
     */
    @Test
    void searchAnnotations_shouldReturnHitForAnnotationDoc() throws Exception {
        SolrDocumentList docs = new SolrDocumentList();
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.DOCTYPE, "ANNOTATION");
        doc.setField(SolrConstants.PI_TOPSTRUCT, "PPN1");
        doc.setField(SolrConstants.ANNOTATION_TEXT, "a hello world");
        doc.setField(SolrConstants.ANNOTATION_JSON,
                "{\"id\":\"https://example.org/annotations/annotation/u-1/\",\"type\":\"Annotation\",\"motivation\":\"describing\","
                        + "\"body\":{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"a hello world\"},"
                        + "\"target\":{\"type\":\"SpecificResource\",\"selector\":{\"type\":\"FragmentSelector\",\"value\":\"xywh=1,2,3,4\"},"
                        + "\"source\":\"https://example.org/records/PPN1/pages/2/canvas/\"}}");
        doc.setField(SolrConstants.ORDER, 2);
        docs.add(doc);
        stubSearch(docs);

        var result = new IIIFSearchBuilder(urls, "hello", "PPN1", null).searchAnnotations("hello", "PPN1", 0, 20, null);

        Assertions.assertEquals(1, result.getNumHits());
        var anno = (de.intranda.api.annotation.oa.OpenAnnotation) result.getAnnotations().get(0);
        Assertions.assertTrue(anno.getId().toString().contains("u-1"), anno.getId().toString());
        Assertions.assertNotNull(anno.getTarget());
    }

    /**
     * @see IIIFSearchBuilder#autoSuggestAnnotations(String, String, jakarta.servlet.http.HttpServletRequest)
     * @verifies query published annotation docs with truncation
     */
    @Test
    void autoSuggestAnnotations_shouldQueryPublishedAnnotationDocsWithTruncation() throws Exception {
        SolrDocumentList docs = new SolrDocumentList();
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.DOCTYPE, "ANNOTATION");
        doc.setField(SolrConstants.ANNOTATION_TEXT, "a helicopter flies");
        docs.add(doc);
        ArgumentCaptor<String> query = stubSearch(docs);

        new IIIFSearchBuilder(urls, "heli", "PPN1", null).autoSuggestAnnotations("heli", "PPN1", null);

        Assertions.assertTrue(query.getValue().contains("+ANNOTATION_STATUS:PUBLISHED +ANNOTATION_TEXT:(heli*)"),
                query.getValue());
    }
}
