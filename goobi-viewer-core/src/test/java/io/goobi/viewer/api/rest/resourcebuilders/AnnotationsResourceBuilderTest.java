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
import static org.mockito.Mockito.verify;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import de.intranda.api.iiif.presentation.v2.AnnotationList;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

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
        when(lister.getFilteredAnnotations(anyInt(), anyInt(), anyString(), anyBoolean(), any())).thenReturn(List.of(pub, review));
        when(lister.getFilteredAnnotationCount(any())).thenReturn(2L);
        when(published.getFilteredAnnotations(anyInt(), anyInt(), anyString(), anyBoolean(), any())).thenReturn(List.of(pub));
        when(published.getFilteredAnnotationCount(any())).thenReturn(1L);

        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, null);
        builder.setCampaignAnnotationLister(lister);

        assertEquals(List.of(urls.path(ApiUrls.ANNOTATIONS, ApiUrls.ANNOTATIONS_ANNOTATION).params("a1").build()),
                ids(builder.getWebAnnotationPage(1).getItems()));
        assertEquals(1L, builder.getWebAnnotationCollection().getTotalItems());
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationPage(Integer)
     * @verifies page in solr with the access filter of the request
     */
    @Test
    void getWebAnnotationPage_shouldPageInSolrWithTheAccessFilterOfTheRequest() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getFilteredAnnotations(anyInt(), anyInt(), anyString(), anyBoolean(), any())).thenReturn(List.of());
        when(published.getFilteredAnnotationCount(any())).thenReturn(250L);

        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, null);
        builder.setCampaignAnnotationLister(lister);

        AnnotationPage page = builder.getWebAnnotationPage(2);
        verify(published).getFilteredAnnotations(100, 100, "annotationId", false, "+ACCESSCONDITION:\"OPENACCESS\"");
        // the total number is known, so the page links to the next one
        assertNotNull(page.getNext());
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationCollection()
     * @verifies count only annotations the request may view
     */
    @Test
    void getWebAnnotationCollection_shouldCountOnlyAnnotationsTheRequestMayView() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getFilteredAnnotationCount(any())).thenReturn(7L);

        // superusers may view everything: no filter
        AnnotationsResourceBuilder superuser = new AnnotationsResourceBuilder(urls, superuserRequest());
        superuser.setCampaignAnnotationLister(lister);
        assertEquals(7L, superuser.getWebAnnotationCollection().getTotalItems());
        verify(published).getFilteredAnnotationCount("");
        // without a request only open access
        assertEquals("+ACCESSCONDITION:\"OPENACCESS\"", new AnnotationsResourceBuilder(urls, null).getAccessFilterQuery());
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationCollectionForRecord(String, URI)
     * @verifies list campaign module and external annotations but no comments
     */
    @Test
    void getWebAnnotationCollectionForRecord_shouldListCampaignModuleAndExternalAnnotationsButNoComments() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        CrowdsourcingAnnotation campaign = init(new CrowdsourcingAnnotation(), "campaign", PublicationStatus.PUBLISHED);
        CrowdsourcingAnnotation module = init(new CrowdsourcingAnnotation(), "module", PublicationStatus.PUBLISHED);
        CrowdsourcingAnnotation external = init(new CrowdsourcingAnnotation(), "external", PublicationStatus.PUBLISHED);
        when(published.getAnnotationsForWork(PI)).thenReturn(List.of(campaign, module, external));
        when(published.getAnnotationCountForWork(PI)).thenReturn(3L);

        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, null);
        builder.setCampaignAnnotationLister(lister);
        AnnotationCollection collection = builder.getWebAnnotationCollectionForRecord(PI, COLLECTION_URI);

        assertEquals(3L, collection.getTotalItems());
        assertEquals(3, collection.getFirst().getItems().size());
        // the default lister selects every annotation except comments
        assertEquals(SolrAnnotationLister.displayAnnotationsQuery(),
                new AnnotationsResourceBuilder(urls, null).annotations().getBaseQuery());
    }

    /** Access condition without a license type in the test database: only superusers may view annotations carrying it. */
    private static final String RESTRICTED = "restricted_by_page";

    private static HttpServletRequest anonymousRequest() {
        // no session: anonymous user
        return mock(HttpServletRequest.class);
    }

    private static HttpServletRequest superuserRequest() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(request.getSession(false)).thenReturn(session);
        User user = new User();
        user.setId(1L);
        user.setSuperuser(true);
        UserBean userBean = new UserBean();
        userBean.setUser(user);
        when(session.getAttribute("userBean")).thenReturn(userBean);
        return request;
    }

    /**
     * Prepares a builder whose published lister returns an open and a restricted annotation for the record and for page 1.
     */
    private AnnotationsResourceBuilder builderWithOpenAndRestricted(HttpServletRequest request) {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        CrowdsourcingAnnotation open = init(new CrowdsourcingAnnotation(), "open", PublicationStatus.PUBLISHED);
        open.setAccessCondition("OPENACCESS");
        CrowdsourcingAnnotation restricted = init(new CrowdsourcingAnnotation(), "restricted", PublicationStatus.PUBLISHED);
        restricted.setAccessCondition(RESTRICTED);
        when(published.getAnnotationsForWork(PI)).thenReturn(List.of(open, restricted));
        when(published.getAnnotationCountForWork(PI)).thenReturn(2L);
        when(published.getAnnotationsForTarget(PI, 1)).thenReturn(List.of(open, restricted));
        when(published.getAnnotationCountForTarget(PI, 1)).thenReturn(2L);
        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, request);
        builder.setCampaignAnnotationLister(lister);
        return builder;
    }

    private String annotationUrl(String id) {
        return urls.path(ApiUrls.ANNOTATIONS, ApiUrls.ANNOTATIONS_ANNOTATION).params(id).build();
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationCollectionForRecord(String, URI)
     * @verifies omit annotations the request may not view
     */
    @Test
    void getWebAnnotationCollectionForRecord_shouldOmitAnnotationsTheRequestMayNotView() throws Exception {
        AnnotationsResourceBuilder builder = builderWithOpenAndRestricted(anonymousRequest());

        AnnotationCollection collection = builder.getWebAnnotationCollectionForRecord(PI, COLLECTION_URI);
        assertEquals(1L, collection.getTotalItems());
        assertEquals(List.of(annotationUrl("open")), ids(collection.getFirst().getItems()));
        assertEquals(List.of(annotationUrl("open")), ids(builder.getWebAnnotationPageForRecord(PI, COLLECTION_URI, 1).getItems()));
        assertEquals(1L, builder.countWebAnnotationsForRecord(PI));
        assertEquals(1, builder.getOAnnotationListForRecord(PI, COLLECTION_URI).getResources().size());
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationCollectionForRecord(String, URI)
     * @verifies include restricted annotations the request may view
     */
    @Test
    void getWebAnnotationCollectionForRecord_shouldIncludeRestrictedAnnotationsTheRequestMayView() throws Exception {
        AnnotationsResourceBuilder builder = builderWithOpenAndRestricted(superuserRequest());

        AnnotationCollection collection = builder.getWebAnnotationCollectionForRecord(PI, COLLECTION_URI);
        assertEquals(2L, collection.getTotalItems());
        assertEquals(List.of(annotationUrl("open"), annotationUrl("restricted")), ids(collection.getFirst().getItems()));
        assertEquals(2L, builder.countWebAnnotationsForRecord(PI));
        assertEquals(2, builder.getOAnnotationListForRecord(PI, COLLECTION_URI).getResources().size());
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationCollectionForPage(String, Integer, URI)
     * @verifies omit annotations the request may not view
     */
    @Test
    void getWebAnnotationCollectionForPage_shouldOmitAnnotationsTheRequestMayNotView() throws Exception {
        AnnotationsResourceBuilder builder = builderWithOpenAndRestricted(anonymousRequest());

        AnnotationCollection collection = builder.getWebAnnotationCollectionForPage(PI, 1, COLLECTION_URI);
        assertEquals(1L, collection.getTotalItems());
        assertEquals(List.of(annotationUrl("open")), ids(collection.getFirst().getItems()));
        assertEquals(List.of(annotationUrl("open")), ids(builder.getWebAnnotationPageForPage(PI, 1, COLLECTION_URI, 1).getItems()));
        assertEquals(1L, builder.countWebAnnotationsForPage(PI, 1));
        assertEquals(1, ((AnnotationList) builder.getOAnnotationListForPage(PI, 1, COLLECTION_URI)).getResources().size());
    }

    /**
     * @see AnnotationsResourceBuilder#getWebAnnotationCollectionForPage(String, Integer, URI)
     * @verifies include restricted annotations the request may view
     */
    @Test
    void getWebAnnotationCollectionForPage_shouldIncludeRestrictedAnnotationsTheRequestMayView() throws Exception {
        AnnotationsResourceBuilder builder = builderWithOpenAndRestricted(superuserRequest());

        AnnotationCollection collection = builder.getWebAnnotationCollectionForPage(PI, 1, COLLECTION_URI);
        assertEquals(2L, collection.getTotalItems());
        assertEquals(List.of(annotationUrl("open"), annotationUrl("restricted")), ids(collection.getFirst().getItems()));
        assertEquals(2, ((AnnotationList) builder.getOAnnotationListForPage(PI, 1, COLLECTION_URI)).getResources().size());
    }
}
