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
package io.goobi.viewer.model.annotation.serialization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrInputDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import de.intranda.api.annotation.wa.TextualResource;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import de.intranda.api.annotation.wa.index.AnnotationTargetContext;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;

class AnnotationIndexWriterTest {

    private IndexAccess index;
    private AnnotationIndexWriter writer;

    @BeforeEach
    void setUp() {
        index = mock(IndexAccess.class);
        writer = new AnnotationIndexWriter(index);
    }

    private static SolrDocument recordDoc() {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "100");
        doc.setField(SolrConstants.PI_ANCHOR, "ANCHOR1");
        doc.setField(SolrConstants.DOCSTRCT, "Monograph");
        doc.setField(SolrConstants.ACCESSCONDITION, List.of("RECORDCOND"));
        return doc;
    }

    private static SolrDocument pageDoc() {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "300");
        doc.setField(SolrConstants.DOCSTRCT_TOP, "Monograph");
        doc.setField(SolrConstants.ACCESSCONDITION, List.of("PAGECOND"));
        return doc;
    }

    private void stubRecord(SolrDocument doc) throws Exception {
        when(index.getFirstDoc(argThat(q -> q != null && q.startsWith("+PI:")), anyList())).thenReturn(doc);
    }

    private void stubPage(int order, SolrDocument doc) throws Exception {
        when(index.getFirstDoc(argThat(q -> q != null && q.contains("+ORDER:" + order + " ") && q.contains("+DOCTYPE:PAGE")), anyList()))
                .thenReturn(doc);
    }

    private static WebAnnotation annotation(String id, int order) {
        WebAnnotation a = new WebAnnotation(URI.create("https://viewer.example/api/v1/annotations/annotation/" + id));
        a.setMotivation("commenting");
        a.setBody(new TextualResource("text " + id));
        a.setTarget(new de.intranda.api.annotation.wa.SpecificResourceURI(
                URI.create("https://viewer.example/api/v1/records/PPN1/pages/" + order + "/canvas"), null));
        return a;
    }

    @Test
    void loadContext_shouldUsePageDocForPageTarget() throws Exception {
        stubRecord(recordDoc());
        stubPage(3, pageDoc());
        AnnotationTargetContext ctx = writer.loadContext("PPN1", 3).orElseThrow();
        assertEquals(3, ctx.order());
        assertEquals("300", ctx.ownerIddoc());
        assertEquals("ANCHOR1", ctx.anchorPi());
        assertEquals("Monograph", ctx.docstrctTop());
        assertEquals(List.of("PAGECOND"), ctx.inheritedAccessConditions());
    }

    @Test
    void loadContext_shouldFallBackToRecordIfPageMissing() throws Exception {
        stubRecord(recordDoc());
        AnnotationTargetContext ctx = writer.loadContext("PPN1", 3).orElseThrow();
        assertNull(ctx.order());
        assertEquals("100", ctx.ownerIddoc());
        assertEquals(List.of("RECORDCOND"), ctx.inheritedAccessConditions());
    }

    @Test
    void loadContext_shouldReturnEmptyIfRecordMissing() throws Exception {
        assertTrue(writer.loadContext("PPN1", 3).isEmpty());
    }

    @Test
    void loadContext_shouldCollectGroupIds() throws Exception {
        SolrDocument rec = recordDoc();
        rec.setField("GROUPID_SERIES", "abc");
        stubRecord(rec);
        AnnotationTargetContext ctx = writer.loadContext("PPN1", null).orElseThrow();
        assertEquals(Map.of("GROUPID_SERIES", "abc"), ctx.groupIds());
    }

    @Test
    @SuppressWarnings("unchecked")
    void write_shouldWriteOneBatch() throws Exception {
        stubRecord(recordDoc());
        stubPage(1, pageDoc());
        stubPage(2, pageDoc());
        writer.write("PPN1", List.of(annotation("u1", 1), annotation("u2", 2)));
        ArgumentCaptor<Collection<SolrInputDocument>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(index).writeDocuments(captor.capture());
        List<SolrInputDocument> docs = List.copyOf(captor.getValue());
        assertEquals(2, docs.size());
        assertEquals("ANNOTATION_PPN1_u1", docs.get(0).getFieldValue(SolrConstants.IDDOC));
        assertEquals("ANNOTATION_PPN1_u2", docs.get(1).getFieldValue(SolrConstants.IDDOC));
        assertEquals(1, docs.get(0).getFieldValue(SolrConstants.ORDER));
        assertEquals(2, docs.get(1).getFieldValue(SolrConstants.ORDER));
    }

    @Test
    void write_shouldSkipAnnotationsOfUnindexedRecord() throws Exception {
        writer.write("PPN1", List.of(annotation("u1", 1)));
        verify(index, never()).writeDocuments(any());
    }

    /**
     * @see AnnotationIndexWriter#write(String, Collection)
     * @verifies load context only once per page
     */
    @Test
    void write_shouldLoadContextOnlyOncePerPage() throws Exception {
        stubRecord(recordDoc());
        stubPage(1, pageDoc());
        writer.write("PPN1", List.of(annotation("u1", 1), annotation("u2", 1)));
        verify(index, times(1)).getFirstDoc(argThat(q -> q != null && q.startsWith("+PI:")), anyList());
        verify(index, times(1)).getFirstDoc(argThat(q -> q != null && q.contains("+DOCTYPE:PAGE")), anyList());
    }

    /**
     * @see AnnotationIndexWriter#write(String, Collection)
     * @verifies look up unindexed record only once
     */
    @Test
    void write_shouldLookUpUnindexedRecordOnlyOnce() throws Exception {
        writer.write("PPN1", List.of(annotation("u1", 1), annotation("u2", 1)));
        verify(index, times(1)).getFirstDoc(argThat(q -> q != null && q.startsWith("+PI:")), anyList());
        verify(index, never()).writeDocuments(any());
    }

    @Test
    void delete_shouldDeleteByIddoc() throws Exception {
        writer.delete("PPN1", List.of("a1"));
        verify(index).deleteDocuments(List.of(AnnotationIndexFields.iddoc("PPN1", "a1")));
        assertEquals("ANNOTATION_PPN1_a1", AnnotationIndexFields.iddoc("PPN1", "a1"));
    }

    /**
     * @verifies return true if record missing
     */
    @Test
    void isRecordMissing_shouldReturnTrueIfRecordMissing() throws Exception {
        when(index.getHitCount("+PI:\"PPN1\"")).thenReturn(0L);
        assertTrue(writer.isRecordMissing("PPN1"));
    }

    /**
     * @verifies return false if record exists
     */
    @Test
    void isRecordMissing_shouldReturnFalseIfRecordExists() throws Exception {
        when(index.getHitCount("+PI:\"PPN1\"")).thenReturn(1L);
        assertFalse(writer.isRecordMissing("PPN1"));
    }
}
