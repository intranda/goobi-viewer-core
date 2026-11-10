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
package io.goobi.viewer.api.rest.v2.annotations;

import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS_ANNOTATION;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_CANVAS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.intranda.api.annotation.AgentType;
import de.intranda.api.annotation.IncomingAnnotation;
import de.intranda.api.annotation.wa.Agent;
import de.intranda.api.annotation.wa.TextualResource;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.iiif.presentation.v2.Canvas2;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Tests for the v2 {@link AnnotationResource}. Listers, saver and deleter are mocked; nothing is written to a file store or search index.
 */
class AnnotationResourceTest extends AbstractRestApiTest {

    private static final URI QUESTION_URI = URI.create("http://localhost:8080/viewer/api/v1/crowdsourcing/campaigns/1/questions/1");

    @SuppressWarnings("unchecked")
    private static <T extends PersistentAnnotation> SolrAnnotationLister<T> listerMock() {
        return mock(SolrAnnotationLister.class);
    }

    private static AbstractApiUrlManager contentUrls() {
        return DataManager.getInstance().getRestApiManager().getContentApiManager(Version.v2).orElseThrow();
    }

    private static AnnotationResource newResource(HttpServletRequest request) {
        return new AnnotationResource(contentUrls(), request);
    }

    private static HttpServletRequest requestWithUser(User user) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        if (user != null) {
            HttpSession session = mock(HttpSession.class);
            when(request.getSession(false)).thenReturn(session);
            UserBean userBean = new UserBean();
            userBean.setUser(user);
            when(session.getAttribute("userBean")).thenReturn(userBean);
        }
        // anonymous: no session
        return request;
    }

    private static CrowdsourcingAnnotation annotation(String id, User creator) {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setAnnotationId(id);
        anno.setTargetPI("PI_X");
        anno.setTargetPageOrder(1);
        anno.setBody("{\"type\":\"TextualBody\",\"value\":\"text\"}");
        anno.setPublicationStatus(PublicationStatus.PUBLISHED);
        if (creator != null) {
            anno.setCreator(creator);
        }
        return anno;
    }

    /**
     * @see AnnotationResource#getAnnotation(String)
     * @verifies return 404 for unpublished
     */
    @Test
    void getAnnotation_shouldReturn404ForUnpublished() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        CrowdsourcingAnnotation review = annotation("a1", null);
        review.setPublicationStatus(PublicationStatus.REVIEW);
        when(lister.getAnnotation("a1")).thenReturn(Optional.of(review));
        when(published.getAnnotation("a1")).thenReturn(Optional.empty());
        AnnotationResource resource = newResource(requestWithUser(null));
        resource.setAnnotationLister(lister);

        assertThrows(ContentNotFoundException.class, () -> resource.getAnnotation("a1"));
    }

    /**
     * @see AnnotationResource#getAnnotation(String)
     * @verifies return published annotation
     */
    @Test
    void getAnnotation_shouldReturnPublishedAnnotation() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getAnnotation("a1")).thenReturn(Optional.of(annotation("a1", null)));
        AnnotationResource resource = newResource(requestWithUser(null));
        resource.setAnnotationLister(lister);

        assertNotNull(resource.getAnnotation("a1"));
    }

    /**
     * @see AnnotationResource#getComment(String)
     * @verifies return 404 for unpublished
     */
    @Test
    void getComment_shouldReturn404ForUnpublished() throws Exception {
        SolrAnnotationLister<Comment> lister = listerMock();
        SolrAnnotationLister<Comment> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getAnnotation("c1")).thenReturn(Optional.empty());
        AnnotationResource resource = newResource(requestWithUser(null));
        resource.setCommentLister(lister);

        assertThrows(ContentNotFoundException.class, () -> resource.getComment("c1"));
    }

    /**
     * @see AnnotationResource#getAnnotation(String)
     * @verifies return 400 for invalid id
     */
    @Test
    void getAnnotation_shouldReturn400ForInvalidId() {
        String url = urls.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION).params("a~b").build();
        try (Response response = target(url).request().accept(MediaType.APPLICATION_JSON).get()) {
            assertEquals(400, response.getStatus(), "Invalid id should return 400 - url: " + url);
        }
    }

    /**
     * @see AnnotationResource#addAnnotation(IncomingAnnotation)
     * @verifies reject path traversal in pi
     */
    @Test
    void addAnnotation_shouldRejectPathTraversalInPi() throws Exception {
        URI canvas = contentUrls().path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params("PI_X", 1).buildURI();
        URI traversal = URI.create(canvas.toString().replace("/PI_X/", "/../"));
        assertTrue(traversal.toString().contains("/../"), traversal.toString());
        WebAnnotation wa = new WebAnnotation(null);
        wa.setTarget(new Canvas2(traversal));
        wa.setBody(new TextualResource("text"));
        wa.setGenerator(new Agent(QUESTION_URI, AgentType.SOFTWARE, "campaign"));
        AnnotationResource resource = newResource(requestWithUser(null));
        AnnotationSaver saver = mock(AnnotationSaver.class);
        resource.setSaver(saver);
        resource.setRecordExists(pi -> true);

        IncomingAnnotation incoming = new IncomingAnnotation(wa);
        assertThrows(BadRequestException.class, () -> resource.addAnnotation(incoming));
        verifyNoInteractions(saver);
    }

    /**
     * @see AnnotationResource#deleteAnnotation(String)
     * @verifies use file and solr deleter
     */
    @Test
    void deleteAnnotation_shouldUseFileAndSolrDeleter() throws Exception {
        assertInstanceOf(FileAndSolrAnnotationDeleter.class, newResource(requestWithUser(null)).getDeleter());

        User creator = new User();
        creator.setId(5L);
        CrowdsourcingAnnotation anno = annotation("a1", creator);
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        when(lister.getAnnotation("a1")).thenReturn(Optional.of(anno));
        AnnotationDeleter deleter = mock(AnnotationDeleter.class);
        AnnotationResource resource = newResource(requestWithUser(creator));
        resource.setAnnotationLister(lister);
        resource.setDeleter(deleter);

        assertNotNull(resource.deleteAnnotation("a1"));
        verify(deleter).delete(anno);
    }
}
