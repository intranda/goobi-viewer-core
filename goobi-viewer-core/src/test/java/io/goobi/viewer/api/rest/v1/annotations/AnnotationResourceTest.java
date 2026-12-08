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
package io.goobi.viewer.api.rest.v1.annotations;

import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_ALTO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_ANNOTATION;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES_CANVAS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import de.intranda.api.annotation.IAnnotation;
import de.intranda.api.annotation.IncomingAnnotation;
import de.intranda.api.annotation.wa.Agent;
import de.intranda.api.annotation.wa.TextualResource;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.iiif.presentation.v2.Canvas2;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.model.annotation.AnnotationGenerators;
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
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * @author florian
 *
 */
class AnnotationResourceTest extends AbstractRestApiTest {

    // PPN648829383 has ALTO data in the testing Solr (viewer-testing-index.goobi.io)
    // and in src/test/resources/data/viewer/data/1/alto/PPN648829383/
    private static final String PI_WITH_ALTO = "PPN648829383";
    // TextLine_214 exists in PPN648829383/00000001.xml
    private static final String ALTO_ELEMENT_ID = "TextLine_214";
    private static final int ALTO_PAGE_NO = 1;

    @SuppressWarnings("unchecked")
    private static <T extends PersistentAnnotation> SolrAnnotationLister<T> listerMock() {
        return mock(SolrAnnotationLister.class);
    }

    /**
     * @return a resource using the content API urls of the test configuration and the given request
     */
    private static AnnotationResource newResource(HttpServletRequest request) {
        return new AnnotationResource(DataManager.getInstance().getRestApiManager().getContentApiManager().orElseThrow(), request);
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

    private static User user(long id, boolean superuser) {
        User user = new User();
        user.setId(id);
        user.setSuperuser(superuser);
        return user;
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
     * @verifies return published annotation
     */
    @Test
    void getAnnotation_shouldReturnPublishedAnnotation() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getAnnotation("a1")).thenReturn(Optional.of(annotation("a1", null)));
        AnnotationResource resource = newResource(requestWithUser(null));
        resource.setDisplayAnnotationLister(lister);

        IAnnotation result = resource.getAnnotation("a1");
        assertNotNull(result);
        assertTrue(result.getId().toString().endsWith("/annotations/annotation/a1/"), result.getId().toString());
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
        // only the unrestricted lister knows the annotation; the published-only lister does not list it
        when(lister.getAnnotation("a1")).thenReturn(Optional.of(review));
        when(published.getAnnotation("a1")).thenReturn(Optional.empty());
        AnnotationResource resource = newResource(requestWithUser(null));
        resource.setDisplayAnnotationLister(lister);

        assertThrows(ContentNotFoundException.class, () -> resource.getAnnotation("a1"));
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
     * @see AnnotationResource#deleteAnnotation(String)
     * @verifies use file and solr deleter
     */
    @Test
    void deleteAnnotation_shouldUseFileAndSolrDeleter() throws Exception {
        assertInstanceOf(FileAndSolrAnnotationDeleter.class, newResource(requestWithUser(null)).getDeleter());

        User creator = user(5L, false);
        CrowdsourcingAnnotation anno = annotation("a1", creator);
        anno.setPublicationStatus(PublicationStatus.CREATING);
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        when(lister.getAnnotation("a1")).thenReturn(Optional.of(anno));
        AnnotationDeleter deleter = mock(AnnotationDeleter.class);
        AnnotationResource resource = newResource(requestWithUser(creator));
        resource.setAnnotationLister(lister);
        resource.setDeleter(deleter);

        assertNotNull(resource.deleteAnnotation("a1"));
        verify(deleter).delete(anno);
    }

    /**
     * @see AnnotationResource#deleteAnnotation(String)
     * @verifies reject annotation of other user
     */
    @Test
    void deleteAnnotation_shouldRejectAnnotationOfOtherUser() throws Exception {
        CrowdsourcingAnnotation anno = annotation("a1", user(5L, false));
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        when(lister.getAnnotation("a1")).thenReturn(Optional.of(anno));
        AnnotationDeleter deleter = mock(AnnotationDeleter.class);
        AnnotationResource resource = newResource(requestWithUser(user(6L, false)));
        resource.setAnnotationLister(lister);
        resource.setDeleter(deleter);

        assertThrows(ServiceNotAllowedException.class, () -> resource.deleteAnnotation("a1"));
        verifyNoInteractions(deleter);
    }

    /**
     * Question 1 of campaign 1 exists in the test database.
     */
    private static final URI QUESTION_URI = URI.create("http://localhost:8080/viewer/api/v1/crowdsourcing/campaigns/1/questions/1");

    private static AbstractApiUrlManager contentUrls() {
        return DataManager.getInstance().getRestApiManager().getContentApiManager().orElseThrow();
    }

    /**
     * @return an incoming annotation on the given canvas of the test question, claiming to be created by user 99 and to have a foreign id
     */
    private static IncomingAnnotation incoming(URI canvas, URI generator) {
        WebAnnotation wa = new WebAnnotation(URI.create("https://example.org/foreign/annotation/x"));
        wa.setTarget(new Canvas2(canvas));
        wa.setBody(new TextualResource("text"));
        wa.setCreator(new Agent(User.getIdAsURI(99L), AgentType.PERSON, "claimed"));
        if (generator != null) {
            wa.setGenerator(new Agent(generator, AgentType.SOFTWARE, "campaign"));
        }
        return new IncomingAnnotation(wa);
    }

    private static URI canvas(String pi, int page) {
        return contentUrls().path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(pi, page).buildURI();
    }

    /**
     * @see AnnotationResource#createPersistentAnnotation(de.intranda.api.annotation.IAnnotation)
     * @verifies create new annotation as creating
     */
    @Test
    void createPersistentAnnotation_shouldCreateNewAnnotationAsCreating() throws Exception {
        AnnotationResource resource = newResource(requestWithUser(user(5L, false)));

        CrowdsourcingAnnotation created = resource.createPersistentAnnotation(incoming(canvas("PI_X", 3), QUESTION_URI));

        assertEquals(PublicationStatus.CREATING, created.getPublicationStatus());
        // the id of the incoming annotation is ignored; the saver assigns a new one
        assertNull(created.getAnnotationId());
        assertEquals("PI_X", created.getTargetPI());
        assertEquals(3, created.getTargetPageOrder());
        assertEquals(5L, created.getCreatorId());
    }

    /**
     * @see AnnotationResource#createPersistentAnnotation(de.intranda.api.annotation.IAnnotation)
     * @verifies ignore creator of anonymous request
     */
    @Test
    void createPersistentAnnotation_shouldIgnoreCreatorOfAnonymousRequest() throws Exception {
        AnnotationResource resource = newResource(requestWithUser(null));

        assertNull(resource.createPersistentAnnotation(incoming(canvas("PI_X", 3), QUESTION_URI)).getCreatorId());
    }

    /**
     * @see AnnotationResource#addAnnotation(IncomingAnnotation)
     * @verifies reject path traversal in pi
     */
    @Test
    void addAnnotation_shouldRejectPathTraversalInPi() throws Exception {
        URI traversal = URI.create(canvas("PI_X", 1).toString().replace("/PI_X/", "/../"));
        assertTrue(traversal.toString().contains("/records/../pages/1/canvas"), traversal.toString());
        AnnotationResource resource = newResource(requestWithUser(null));
        AnnotationSaver saver = mock(AnnotationSaver.class);
        resource.setSaver(saver);
        resource.setRecordExists(pi -> true);

        assertThrows(BadRequestException.class, () -> resource.addAnnotation(incoming(traversal, QUESTION_URI)));
        verifyNoInteractions(saver);
    }

    /**
     * @see AnnotationResource#addAnnotation(IncomingAnnotation)
     * @verifies not save if record does not exist
     */
    @Test
    void addAnnotation_shouldNotSaveIfRecordDoesNotExist() throws Exception {
        AnnotationResource resource = newResource(requestWithUser(null));
        AnnotationSaver saver = mock(AnnotationSaver.class);
        resource.setSaver(saver);
        resource.setRecordExists(pi -> false);

        assertThrows(BadRequestException.class, () -> resource.addAnnotation(incoming(canvas("NOT_A_RECORD", 1), QUESTION_URI)));
        verifyNoInteractions(saver);
    }

    /**
     * @see AnnotationResource#addAnnotation(IncomingAnnotation)
     * @verifies reject annotation without campaign question
     */
    @Test
    void addAnnotation_shouldRejectAnnotationWithoutCampaignQuestion() throws Exception {
        AnnotationResource resource = newResource(requestWithUser(null));
        AnnotationSaver saver = mock(AnnotationSaver.class);
        resource.setSaver(saver);
        resource.setRecordExists(pi -> true);

        assertThrows(BadRequestException.class, () -> resource.addAnnotation(incoming(canvas("PI_X", 1), null)));
        assertThrows(BadRequestException.class, () -> resource.addAnnotation(incoming(canvas("PI_X", 1), AnnotationGenerators.COMMENTS)));
        // IncomingAnnotation (iiif-api-model) never returns a generator, so even an existing question cannot be stated via POST
        assertThrows(BadRequestException.class, () -> resource.addAnnotation(incoming(canvas("PI_X", 1), QUESTION_URI)));
        verifyNoInteractions(saver);
    }

    /**
     * Verifies that an ALTO annotation URL with a non-existent PI returns 404 and does not throw a NumberFormatException (which would have caused a
     * 500 before this fix).
     * 
     * @verifies handle not found case
     * @see AnnotationResource#getAltoAnnotation
     */
    @Test
    void getAltoAnnotation_shouldHandleNotFoundCase() {
        String url = urls.path(ANNOTATIONS, ANNOTATIONS_ALTO).params("NONEXISTENT_PI", 1, "SomeElement").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(404, response.getStatus(), "Non-existent PI should return 404, not 500");
        }
    }

    /**
     * Verifies that an existing ALTO element can be resolved as a Web Annotation. Uses PPN648829383 which has ALTO data in the testing Solr and test
     * resources.
     * 
     * @verifies return result when found
     * @see AnnotationResource#getAltoAnnotation
     */
    @Test
    void getAltoAnnotation_shouldReturnResultWhenFound() {
        String url = urls.path(ANNOTATIONS, ANNOTATIONS_ALTO).params(PI_WITH_ALTO, ALTO_PAGE_NO, ALTO_ELEMENT_ID).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(),
                    "Valid ALTO element should return 200 - url: " + url);
            String entity = response.readEntity(String.class);
            assertNotNull(entity, "Response body should not be null");
            assertTrue(entity.contains("Annotation"), "Response should be an annotation: " + entity);
        }
    }

    /**
     * Verifies that a valid PI/page with a non-existent element ID returns 404. Uses PPN648829383 page 1 which has a real ALTO file.
     * 
     * @verifies handle not found when element
     * @see AnnotationResource#getAltoAnnotation
     */
    @Test
    void getAltoAnnotation_shouldHandleNotFoundWhenElement() {
        String url = urls.path(ANNOTATIONS, ANNOTATIONS_ALTO).params(PI_WITH_ALTO, ALTO_PAGE_NO, "NONEXISTENT_ELEMENT").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(404, response.getStatus(), "Non-existent element ID should return 404");
        }
    }

    /**
     * @return JSON of an annotation with a plain text body on page 1 of a record
     */
    private static String annotationJson() {
        String canvas = DataManager.getInstance().getConfiguration().getRestApiUrl() + "records/PPN123/pages/1/canvas/";
        return "{\"type\":\"Annotation\",\"motivation\":\"commenting\",\"body\":{\"type\":\"TextualBody\",\"format\":\"text/plain\","
                + "\"value\":\"anonymous\"},\"target\":{\"id\":\"" + canvas + "\",\"type\":\"Canvas\"}}";
    }

    /**
     * @see AnnotationResource#addAnnotation(de.intranda.api.annotation.IncomingAnnotation)
     * @verifies return 401 for anonymous request
     */
    @Test
    void addAnnotation_shouldReturn401ForAnonymousRequest() {
        try (Response response = target(urls.path(ANNOTATIONS).build()).request().post(Entity.json(annotationJson()))) {
            assertEquals(401, response.getStatus(), response.readEntity(String.class));
        }
    }

    /**
     * @see AnnotationResource#getAnnotation(String)
     * @verifies return module and external annotation
     */
    @Test
    void getAnnotation_shouldReturnModuleAndExternalAnnotation() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getAnnotation("module-uuid")).thenReturn(Optional.of(annotation("module-uuid", null)));
        when(published.getAnnotation("external-1")).thenReturn(Optional.of(annotation("external-1", null)));
        AnnotationResource resource = newResource(requestWithUser(null));
        resource.setDisplayAnnotationLister(lister);

        assertNotNull(resource.getAnnotation("module-uuid"));
        assertNotNull(resource.getAnnotation("external-1"));
    }

    /**
     * @see AnnotationResource#deleteAnnotation(String)
     * @verifies not delete module or external annotation
     */
    @Test
    void deleteAnnotation_shouldNotDeleteModuleOrExternalAnnotation() throws Exception {
        // the campaign lister used for deleting does not know module or external annotations
        SolrAnnotationLister<CrowdsourcingAnnotation> campaignLister = listerMock();
        when(campaignLister.getAnnotation("module-uuid")).thenReturn(Optional.empty());
        when(campaignLister.getAnnotation("external-1")).thenReturn(Optional.empty());
        // the display lister does
        SolrAnnotationLister<CrowdsourcingAnnotation> displayLister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(displayLister.publishedOnly()).thenReturn(published);
        when(displayLister.getAnnotation("module-uuid")).thenReturn(Optional.of(annotation("module-uuid", null)));
        when(displayLister.getAnnotation("external-1")).thenReturn(Optional.of(annotation("external-1", null)));
        AnnotationDeleter deleter = mock(AnnotationDeleter.class);
        AnnotationResource resource = newResource(requestWithUser(null));
        resource.setAnnotationLister(campaignLister);
        resource.setDisplayAnnotationLister(displayLister);
        resource.setDeleter(deleter);

        assertThrows(ContentNotFoundException.class, () -> resource.deleteAnnotation("module-uuid"));
        assertThrows(ContentNotFoundException.class, () -> resource.deleteAnnotation("external-1"));
        verifyNoInteractions(deleter);
    }

    /**
     * @see AnnotationResource#getAnnotation(String)
     * @verifies return 404 if the request may not view the annotation
     */
    @Test
    void getAnnotation_shouldReturn404IfTheRequestMayNotViewTheAnnotation() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        CrowdsourcingAnnotation restricted = annotation("m1", null);
        // access condition inherited from a restricted page; no license type grants VIEW_UGC for it to anonymous users
        restricted.setAccessCondition("restricted_by_page");
        when(published.getAnnotation("m1")).thenReturn(Optional.of(restricted));
        AnnotationResource resource = newResource(requestWithUser(null));
        resource.setDisplayAnnotationLister(lister);

        assertThrows(ContentNotFoundException.class, () -> resource.getAnnotation("m1"));
    }

    /**
     * @see AnnotationResource#getAnnotation(String)
     * @verifies return restricted annotation if the request may view it
     */
    @Test
    void getAnnotation_shouldReturnRestrictedAnnotationIfTheRequestMayViewIt() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        CrowdsourcingAnnotation restricted = annotation("m1", null);
        restricted.setAccessCondition("restricted_by_page");
        when(published.getAnnotation("m1")).thenReturn(Optional.of(restricted));
        User admin = new User();
        admin.setId(99L);
        admin.setSuperuser(true);
        AnnotationResource resource = newResource(requestWithUser(admin));
        resource.setDisplayAnnotationLister(lister);

        assertNotNull(resource.getAnnotation("m1"));
    }
}
