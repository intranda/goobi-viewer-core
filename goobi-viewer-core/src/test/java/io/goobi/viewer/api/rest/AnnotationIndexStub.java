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
package io.goobi.viewer.api.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.solr.SolrSearchIndex;

/**
 * Test helper for REST tests: answers the ANNOTATION queries of the annotation listers with fixed documents, using a Mockito spy on the
 * {@link SolrSearchIndex} of the {@link DataManager}. All other queries go to the real (read-only) index. Nothing is ever written to the index.
 * Call {@link #restore()} after each test.
 */
public class AnnotationIndexStub {

    private final SolrSearchIndex original;
    private final SolrSearchIndex spy;

    private AnnotationIndexStub(SolrSearchIndex original, SolrSearchIndex spy) {
        this.original = original;
        this.spy = spy;
    }

    /**
     * Installs a stub that answers every ANNOTATION query with the given documents. If the current index already is a spy (set up by the test
     * class), it is stubbed directly and stays in place after {@link #restore()}.
     *
     * @param docs documents returned for ANNOTATION queries
     * @return the installed stub
     * @throws Exception
     */
    public static AnnotationIndexStub install(List<SolrDocument> docs) throws Exception {
        SolrSearchIndex current = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex spy = Mockito.mockingDetails(current).isSpy() ? current : Mockito.spy(current);
        SolrDocumentList results = new SolrDocumentList();
        results.addAll(docs);
        results.setNumFound(docs.size());
        QueryResponse response = mock(QueryResponse.class);
        when(response.getResults()).thenReturn(results);
        doReturn(response).when(spy).search(argThat(AnnotationIndexStub::isAnnotationQuery), anyInt(), anyInt(), any(), any(), anyList(), any(), any());
        DataManager.getInstance().injectSearchIndex(spy);
        return new AnnotationIndexStub(current, spy);
    }

    /**
     * Only queries that require ANNOTATION documents (the lister queries start with a mandatory DOCTYPE clause). The status filter that every search
     * carries also mentions DOCTYPE:ANNOTATION, but as a prohibited clause, and must not be intercepted.
     */
    private static boolean isAnnotationQuery(String query) {
        return query != null && query.contains("+" + AnnotationIndexFields.DOCTYPE + ":" + AnnotationIndexFields.DOCTYPE_ANNOTATION);
    }

    /**
     * Puts the index back that was in place before {@link #install(List)}.
     */
    public void restore() {
        DataManager.getInstance().injectSearchIndex(original);
    }

    /**
     * @return all ANNOTATION queries sent to the index
     * @throws Exception
     */
    public List<String> annotationQueries() throws Exception {
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(spy, atLeastOnce()).search(query.capture(), anyInt(), anyInt(), any(), any(), anyList(), any(), any());
        return query.getAllValues().stream().filter(AnnotationIndexStub::isAnnotationQuery).toList();
    }

    /**
     * @param query a SOLR query
     * @return true if the query only matches published annotations
     */
    public static boolean filtersPublished(String query) {
        return query.contains("+" + AnnotationIndexFields.ANNOTATION_STATUS + ":" + AnnotationIndexFields.STATUS_PUBLISHED);
    }

    /**
     * @param pi record identifier
     * @param order page order
     * @return index document of a published comment with a new UUID
     * @throws Exception
     */
    public static SolrDocument commentDoc(String pi, int order) throws Exception {
        Comment comment = new Comment();
        comment.setText("Comment on " + pi + " page " + order);
        comment.setTarget(canvas(pi, order));
        return doc(comment, pi, order);
    }

    /**
     * @param pi record identifier
     * @param order page order
     * @return index document of a published campaign annotation with a new UUID
     * @throws Exception
     */
    public static SolrDocument campaignAnnotationDoc(String pi, int order) throws Exception {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setBody("{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"Annotation on " + pi + " page " + order + "\"}");
        anno.setTarget("{\"type\":\"SpecificResource\",\"source\":\"" + canvas(pi, order)
                + "\",\"selector\":{\"type\":\"FragmentSelector\",\"value\":\"xywh=1,2,3,4\"}}");
        anno.setMotivation("describing");
        anno.setAccessCondition("OPENACCESS");
        return doc(anno, pi, order);
    }

    private static SolrDocument doc(PersistentAnnotation anno, String pi, int order) throws Exception {
        AnnotationConverter converter = new AnnotationConverter(new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl()));
        anno.setAnnotationId(UUID.randomUUID().toString());
        anno.setTargetPI(pi);
        anno.setTargetPageOrder(order);
        anno.setPublicationStatus(PublicationStatus.PUBLISHED);
        SolrDocument doc = new SolrDocument();
        doc.setField(AnnotationIndexFields.ANNOTATION_ID, anno.getAnnotationId());
        doc.setField(AnnotationIndexFields.ANNOTATION_JSON, converter.getMapper().writeValueAsString(converter.getAsWebAnnotation(anno)));
        doc.setField(AnnotationIndexFields.PI_TOPSTRUCT, pi);
        doc.setField(AnnotationIndexFields.ORDER, order);
        return doc;
    }

    private static String canvas(String pi, int order) {
        return DataManager.getInstance().getConfiguration().getRestApiUrl() + "records/" + pi + "/pages/" + order + "/canvas/";
    }

    /**
     * @param doc an index document created by this stub
     * @return the annotation id (UUID) of the document
     */
    public static String annotationId(SolrDocument doc) {
        return (String) doc.getFirstValue(AnnotationIndexFields.ANNOTATION_ID);
    }

    /**
     * @param uri annotation URI
     * @return the last path segment of the URI (query and trailing slash ignored)
     */
    public static String lastSegment(URI uri) {
        return StringUtils.substringAfterLast(StringUtils.removeEnd(uri.getPath(), "/"), "/");
    }
}
