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
package io.goobi.viewer.api.rest.resourcebuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.intranda.api.annotation.IAnnotation;
import de.intranda.api.annotation.wa.Motivation;
import de.intranda.api.annotation.wa.collection.AnnotationCollection;
import de.intranda.api.annotation.wa.collection.AnnotationPage;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;

/**
 * Tests for {@link AnnotationsResourceBuilder}. The listers are mocked: the base lister answers with unpublished annotations, only the lister
 * obtained via {@link SolrAnnotationLister#publishedOnly()} answers with published ones.
 */
class AnnotationsResourceBuilderTest extends AbstractTest {

    private static final String PI = "PI_1";
    private static final URI COLLECTION_URI = URI.create("https://example.com/collection/");

    private AbstractApiUrlManager urls;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        urls = new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl());
    }

    @SuppressWarnings("unchecked")
    private static <T extends PersistentAnnotation> SolrAnnotationLister<T> listerMock() {
        return mock(SolrAnnotationLister.class);
    }

    private static <T extends PersistentAnnotation> T init(T anno, String id, PublicationStatus status) {
        anno.setAnnotationId(id);
        anno.setTargetPI(PI);
        anno.setTargetPageOrder(1);
        anno.setBody("{\"type\":\"TextualBody\",\"value\":\"text " + id + "\"}");
        anno.setPublicationStatus(status);
        return anno;
    }

    private static List<String> ids(List<? extends IAnnotation> annotations) {
        return annotations.stream().map(a -> a.getId().toString()).toList();
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationCollectionForPage(String, Integer, URI)
     * @verifies use published only listers
     */
    @Test
    void getWebAnnotationCollectionForPage_shouldUsePublishedOnlyListers() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        CrowdsourcingAnnotation pub = init(new CrowdsourcingAnnotation(), "a1", PublicationStatus.PUBLISHED);
        CrowdsourcingAnnotation review = init(new CrowdsourcingAnnotation(), "a2", PublicationStatus.REVIEW);
        when(lister.getAnnotationCountForTarget(PI, 1)).thenReturn(2L);
        when(lister.getAnnotationsForTarget(PI, 1)).thenReturn(List.of(pub, review));
        when(published.getAnnotationCountForTarget(PI, 1)).thenReturn(1L);
        when(published.getAnnotationsForTarget(PI, 1)).thenReturn(List.of(pub));

        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, null);
        builder.setCampaignAnnotationLister(lister);
        AnnotationCollection collection = builder.getWebAnnotationCollectionForPage(PI, 1, COLLECTION_URI);

        assertEquals(1L, collection.getTotalItems());
        AnnotationPage first = builder.getWebAnnotationPageForPage(PI, 1, COLLECTION_URI, 1);
        assertEquals(List.of(urls.path(ApiUrls.ANNOTATIONS, ApiUrls.ANNOTATIONS_ANNOTATION).params("a1").build()), ids(first.getItems()));
        assertEquals(1L, builder.countWebAnnotationsForPage(PI, 1));
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationCollectionForRecordComments(String, URI)
     * @verifies use published only lister
     */
    @Test
    void getWebAnnotationCollectionForRecordComments_shouldUsePublishedOnlyLister() throws Exception {
        SolrAnnotationLister<Comment> lister = listerMock();
        SolrAnnotationLister<Comment> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        Comment pub = init(new Comment(), "c1", PublicationStatus.PUBLISHED);
        pub.setMotivation(Motivation.COMMENTING);
        Comment review = init(new Comment(), "c2", PublicationStatus.REVIEW);
        when(lister.getAnnotationsForWork(PI)).thenReturn(List.of(pub, review));
        when(lister.getAnnotationCountForWork(PI)).thenReturn(2L);
        when(published.getAnnotationsForWork(PI)).thenReturn(List.of(pub));
        when(published.getAnnotationCountForWork(PI)).thenReturn(1L);

        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, null);
        builder.setCommentLister(lister);
        AnnotationCollection collection = builder.getWebAnnotationCollectionForRecordComments(PI, COLLECTION_URI);

        assertEquals(1L, collection.getTotalItems());
        assertEquals(List.of(urls.path(ApiUrls.ANNOTATIONS, ApiUrls.ANNOTATIONS_COMMENT).params("c1").build()),
                ids(collection.getFirst().getItems()));
        assertEquals(1L, builder.countWebAnnotationsforRecordComments(PI));
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationPage(Integer)
     * @verifies only return published annotations
     */
    @Test
    void getWebAnnotationPage_shouldOnlyReturnPublishedAnnotations() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        CrowdsourcingAnnotation pub = init(new CrowdsourcingAnnotation(), "a1", PublicationStatus.PUBLISHED);
        CrowdsourcingAnnotation review = init(new CrowdsourcingAnnotation(), "a2", PublicationStatus.REVIEW);
        when(lister.getAnnotations(anyInt(), anyInt(), anyString(), anyBoolean(), any(), any())).thenReturn(List.of(pub, review));
        when(lister.getAllAnnotations()).thenReturn(List.of(pub, review));
        when(published.getAnnotations(anyInt(), anyInt(), anyString(), anyBoolean(), any(), any())).thenReturn(List.of(pub));
        when(published.getAllAnnotations()).thenReturn(List.of(pub));

        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, null);
        builder.setCampaignAnnotationLister(lister);

        assertEquals(List.of(urls.path(ApiUrls.ANNOTATIONS, ApiUrls.ANNOTATIONS_ANNOTATION).params("a1").build()),
                ids(builder.getWebAnnotationPage(1).getItems()));
        assertEquals(1L, builder.getWebAnnotationCollection().getTotalItems());
    }
}
