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
package io.goobi.viewer.api.rest.v1.crowdsourcing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import de.intranda.api.annotation.AgentType;
import de.intranda.api.annotation.wa.Agent;
import de.intranda.api.annotation.wa.Motivation;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.serialization.AnnotationConflictException;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign.StatisticMode;
import io.goobi.viewer.model.crowdsourcing.campaigns.CampaignItem;
import io.goobi.viewer.model.crowdsourcing.campaigns.CrowdsourcingStatus;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.WebApplicationException;

/**
 * Unit tests for {@link CampaignItemResource}. Annotations are read via a mocked {@link SolrAnnotationLister} and written via mocked
 * {@link AnnotationSaver}/{@link AnnotationDeleter}; the campaign comes from a mocked DAO. Nothing is written to a file store or search index.
 */
class CampaignItemResourceIT extends AbstractTest {

    private static final long CAMPAIGN_ID = 1L;
    private static final long QUESTION_ID = 10L;
    private static final long FOREIGN_CAMPAIGN_ID = 42L;
    private static final long FOREIGN_QUESTION_ID = 420L;

    private IDAO daoMock;
    private IDAO previousDao;
    private SolrAnnotationLister<CrowdsourcingAnnotation> lister;
    private AnnotationSaver saver;
    private AnnotationDeleter deleter;
    private Campaign campaign;

    /**
     * AbstractTest declares {@code @BeforeEach setUp()} (configuration reset) and a static {@code @BeforeAll setUpClass()} (RestApiManager
     * bootstrap). We extend the per-test setUp to also swap in a mockable DAO.
     */
    @SuppressWarnings("unchecked")
    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        previousDao = DataManager.getInstance().getDao();
        daoMock = mock(IDAO.class);
        DataManager.getInstance().injectDao(daoMock);
        lister = mock(SolrAnnotationLister.class);
        saver = mock(AnnotationSaver.class);
        deleter = mock(AnnotationDeleter.class);
        when(saver.save(any())).thenReturn(true);
        when(deleter.delete(any())).thenReturn(true);

        campaign = mock(Campaign.class);
        when(campaign.getId()).thenReturn(CAMPAIGN_ID);
        when(campaign.getStatisticMode()).thenReturn(StatisticMode.RECORD);
        Question question = mock(Question.class);
        when(question.getId()).thenReturn(QUESTION_ID);
        when(question.getOwner()).thenReturn(campaign);
        when(campaign.getQuestions()).thenReturn(List.of(question));
        when(daoMock.getCampaign(CAMPAIGN_ID)).thenReturn(campaign);
    }

    @AfterEach
    public void tearDown() {
        // Restore the original DAO so subsequent test classes are unaffected.
        DataManager.getInstance().injectDao(previousDao);
    }

    /**
     * @return a fresh resource for {@link #CAMPAIGN_ID} using the mocked lister, saver and deleter
     */
    private CampaignItemResource newResource() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        CampaignItemResource resource = new CampaignItemResource(request, CAMPAIGN_ID);
        resource.setLister(lister);
        resource.setSaver(saver);
        resource.setDeleter(deleter);
        return resource;
    }

    /**
     * Annotation URI as produced by {@code AbstractApiUrlManager.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION)} with the test config
     * ({@code <rest>http://localhost:8080/viewer/api/v1/</rest>}).
     */
    private static URI annotationUri(String id) {
        return URI.create("http://localhost:8080/viewer/api/v1/annotations/annotation/" + id + "/");
    }

    /**
     * Canvas target id matching {@code RECORDS_PAGES} / {@code RECORDS_PAGES_CANVAS}. The {@code setAnnotationsForManifest} loop parses
     * {@code {pageNo}} from this URI.
     */
    private static String canvasUri(String pi, int pageOrder) {
        return "http://localhost:8080/viewer/api/v1/records/" + pi + "/pages/" + pageOrder + "/canvas/";
    }

    private static URI questionUri(long campaignId, long questionId) {
        return URI.create("http://localhost:8080/viewer/api/v1/crowdsourcing/campaigns/" + campaignId + "/questions/" + questionId);
    }

    /**
     * @return an incoming web annotation of the question {@link #QUESTION_ID} of this campaign; id may be null for a new annotation
     */
    private static WebAnnotation incoming(String id) {
        WebAnnotation wa = new WebAnnotation(id != null ? annotationUri(id) : null);
        wa.setGenerator(new Agent(questionUri(CAMPAIGN_ID, QUESTION_ID), AgentType.SOFTWARE, "campaign"));
        return wa;
    }

    private static CampaignItemResource.AnnotationPage page(String pi, int pageOrder, WebAnnotation... annotations) {
        CampaignItemResource.AnnotationPage page = new CampaignItemResource.AnnotationPage();
        page.setId(canvasUri(pi, pageOrder));
        page.setAnnotations(new ArrayList<>(List.of(annotations)));
        return page;
    }

    private static CrowdsourcingAnnotation stored(String id, String pi, Integer page, long questionId) {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setAnnotationId(id);
        anno.setTargetPI(pi);
        anno.setTargetPageOrder(page);
        anno.setGeneratorId(questionId);
        anno.setPublicationStatus(PublicationStatus.CREATING);
        return anno;
    }

    private List<PersistentAnnotation> captureSaved() throws Exception {
        ArgumentCaptor<PersistentAnnotation[]> captor = ArgumentCaptor.forClass(PersistentAnnotation[].class);
        verify(saver, times(1)).save(captor.capture());
        return List.of(captor.getValue());
    }

    /**
     * Builds a {@link CampaignItemResource} for a mocked campaign whose query selects the given record only.
     *
     * @param campaignId the campaign id to register on the DAO mock
     * @param targetPi the only record matched by the campaign query
     * @return a fresh resource instance with API URLs
     * @throws Exception propagated DAO setup error
     */
    private CampaignItemResource newResourceWithTarget(long campaignId, String targetPi) throws Exception {
        Campaign campaign = mock(Campaign.class);
        when(campaign.getStatisticMode()).thenReturn(StatisticMode.RECORD);
        when(campaign.getSolrQuery()).thenReturn(SolrConstants.PI + ":" + targetPi);
        when(daoMock.getCampaign(campaignId)).thenReturn(campaign);
        HttpServletRequest request = mock(HttpServletRequest.class);
        return new CampaignItemResource(request, campaignId);
    }

    /**
     * @see CampaignItemResource#getItemForManifest(String, HttpServletRequest)
     * @verifies reject record outside campaign targets
     */
    @Test
    void getItemForManifest_shouldRejectRecordOutsideCampaignTargets() throws Exception {
        CampaignItemResource resource = newResourceWithTarget(1L, IndexTestRecords.IP_ONLY);
        HttpServletRequest request = mock(HttpServletRequest.class);
        assertThrows(ContentNotFoundException.class, () -> resource.getItemForManifest(IndexTestRecords.OPEN, request));
    }

    /**
     * @see CampaignItemResource#getItemForManifest(String, HttpServletRequest)
     * @verifies return item for target record
     */
    @Test
    void getItemForManifest_shouldReturnItemForTargetRecord() throws Exception {
        // The target is restricted; campaign participants work on it regardless of record access
        CampaignItemResource resource = newResourceWithTarget(1L, IndexTestRecords.IP_ONLY);
        HttpServletRequest request = mock(HttpServletRequest.class);
        CampaignItem item = resource.getItemForManifest(IndexTestRecords.IP_ONLY, request);
        assertEquals(IndexTestRecords.IP_ONLY, item.getRecordIdentifier());
        assertNotNull(item.getMetadata());
    }

    /**
     * @see CampaignItemResource#setItemForManifest(CampaignItem, String, int)
     * @verifies ignore creatorURI from body
     */
    @Test
    void setItemForManifest_shouldIgnoreCreatorUriFromBody() throws Exception {
        long bodyClaimedUserId = 999L;
        CampaignItem item = new CampaignItem();
        item.setRecordStatus(CrowdsourcingStatus.ANNOTATE);
        item.setCreatorURI(URI.create("https://example.test/users/" + bodyClaimedUserId));

        newResource().setItemForManifest(item, "PI_X", 0);

        // The body-URI lookup is gone - the DAO must never be asked to resolve that user id as a consequence of the request body.
        verify(daoMock, never()).getUser(bodyClaimedUserId);
    }

    /**
     * @see CampaignItemResource#setItemForManifest(CampaignItem, String, int)
     * @verifies publish all annotations of record in one save
     */
    @Test
    void setItemForManifest_shouldPublishAllAnnotationsOfRecordInOneSave() throws Exception {
        CrowdsourcingAnnotation a1 = stored("a1", "PI_X", 1, QUESTION_ID);
        CrowdsourcingAnnotation a2 = stored("a2", "PI_X", 2, QUESTION_ID);
        a2.setPublicationStatus(PublicationStatus.REVIEW);
        when(lister.getAnnotationsForCampaignAndWork(campaign, "PI_X")).thenReturn(List.of(a1, a2));
        when(campaign.isRestrictAnnotationAccess()).thenReturn(false);
        CampaignItem item = new CampaignItem();
        item.setRecordStatus(CrowdsourcingStatus.FINISHED);

        newResource().setItemForManifest(item, "PI_X", 0);

        List<PersistentAnnotation> saved = captureSaved();
        assertEquals(2, saved.size());
        for (PersistentAnnotation anno : saved) {
            assertEquals(PublicationStatus.PUBLISHED, anno.getPublicationStatus());
            assertEquals(SolrConstants.OPEN_ACCESS_VALUE, anno.getAccessCondition());
        }
        verify(daoMock).updateCampaign(campaign);
    }

    /**
     * @see CampaignItemResource#setItemForManifest(CampaignItem, String, int)
     * @verifies use the campaign access condition if annotation access is restricted
     */
    @Test
    void setItemForManifest_shouldUseCampaignAccessConditionForPageIfRestricted() throws Exception {
        when(campaign.getStatisticMode()).thenReturn(StatisticMode.PAGE);
        when(campaign.isRestrictAnnotationAccess()).thenReturn(true);
        when(campaign.getAccessConditionValue()).thenReturn("restricted");
        CrowdsourcingAnnotation a1 = stored("a1", "PI_X", 3, QUESTION_ID);
        when(lister.getAnnotationsForCampaignAndTarget(campaign, "PI_X", 3)).thenReturn(List.of(a1));
        CampaignItem item = new CampaignItem();
        item.setRecordStatus(CrowdsourcingStatus.FINISHED);

        newResource().setItemForManifest(item, "PI_X", 3);

        List<PersistentAnnotation> saved = captureSaved();
        assertSame(a1, saved.get(0));
        assertEquals(PublicationStatus.PUBLISHED, a1.getPublicationStatus());
        assertEquals("restricted", a1.getAccessCondition());
    }

    /**
     * @see CampaignItemResource#setItemForManifest(CampaignItem, String, int)
     * @verifies return 409 on conflict
     */
    @Test
    void setItemForManifest_shouldReturn409OnConflict() throws Exception {
        when(lister.getAnnotationsForCampaignAndWork(campaign, "PI_X")).thenReturn(List.of(stored("a1", "PI_X", 1, QUESTION_ID)));
        when(saver.save(any())).thenThrow(new AnnotationConflictException("conflict"));
        CampaignItem item = new CampaignItem();
        item.setRecordStatus(CrowdsourcingStatus.REVIEW);

        CampaignItemResource resource = newResource();
        WebApplicationException ex = assertThrows(WebApplicationException.class, () -> resource.setItemForManifest(item, "PI_X", 0));
        assertEquals(409, ex.getResponse().getStatus());
        verify(daoMock, never()).updateCampaign(any());
    }

    /**
     * @see CampaignItemResource#getAnnotationsForManifest(String, HttpServletRequest)
     * @verifies return annotations from lister and skip empty bodies
     */
    @Test
    void getAnnotationsForManifest_shouldReturnAnnotationsFromListerAndSkipEmptyBodies() throws Exception {
        CrowdsourcingAnnotation withBody = stored("a1", "PI_X", 1, QUESTION_ID);
        withBody.setBody("{\"type\":\"TextualBody\",\"value\":\"text\"}");
        CrowdsourcingAnnotation empty = stored("a2", "PI_X", 1, QUESTION_ID);
        when(lister.getAnnotationsForCampaignAndWork(campaign, "PI_X")).thenReturn(List.of(withBody, empty));

        List<WebAnnotation> result = newResource().getAnnotationsForManifest("PI_X", mock(HttpServletRequest.class));

        assertEquals(1, result.size());
        assertEquals(annotationUri("a1"), result.get(0).getId());
    }

    /**
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies reject annotation of other campaign
     */
    @Test
    void setAnnotationsForManifest_shouldRejectAnnotationOfOtherCampaign() throws Exception {
        CrowdsourcingAnnotation foreign = stored("victim", "PI_X", 0, FOREIGN_QUESTION_ID);
        when(lister.getAnnotation("victim")).thenReturn(Optional.of(foreign));

        CampaignItemResource resource = newResource();
        WebApplicationException ex = assertThrows(WebApplicationException.class,
                () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, incoming("victim"))), "PI_X"));
        assertEquals(403, ex.getResponse().getStatus());
        verifyNoInteractions(saver);
        verifyNoInteractions(deleter);
    }

    /**
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies reject annotation id that does not exist
     */
    @Test
    void setAnnotationsForManifest_shouldRejectAnnotationIdThatDoesNotExist() throws Exception {
        when(lister.getAnnotation("unknown")).thenReturn(Optional.empty());

        CampaignItemResource resource = newResource();
        WebApplicationException ex = assertThrows(WebApplicationException.class,
                () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, incoming("unknown"))), "PI_X"));
        assertEquals(403, ex.getResponse().getStatus());
        verifyNoInteractions(saver);
    }

    /**
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies reject annotation on other record or page
     */
    @Test
    void setAnnotationsForManifest_shouldRejectAnnotationOnOtherRecordOrPage() throws Exception {
        when(lister.getAnnotation("otherPi")).thenReturn(Optional.of(stored("otherPi", "OTHER_PI", 0, QUESTION_ID)));
        when(lister.getAnnotation("otherPage")).thenReturn(Optional.of(stored("otherPage", "PI_X", 5, QUESTION_ID)));

        CampaignItemResource resource = newResource();
        WebApplicationException ex1 = assertThrows(WebApplicationException.class,
                () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, incoming("otherPi"))), "PI_X"));
        assertEquals(403, ex1.getResponse().getStatus());
        WebApplicationException ex2 = assertThrows(WebApplicationException.class,
                () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, incoming("otherPage"))), "PI_X"));
        assertEquals(403, ex2.getResponse().getStatus());
        verifyNoInteractions(saver);
    }

    /**
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies reject new annotation with generator of other campaign
     */
    @Test
    void setAnnotationsForManifest_shouldRejectNewAnnotationWithGeneratorOfOtherCampaign() throws Exception {
        WebAnnotation wa = incoming(null);
        wa.setGenerator(new Agent(questionUri(FOREIGN_CAMPAIGN_ID, FOREIGN_QUESTION_ID), AgentType.SOFTWARE, "other"));

        CampaignItemResource resource = newResource();
        WebApplicationException ex =
                assertThrows(WebApplicationException.class, () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, wa)), "PI_X"));
        assertEquals(403, ex.getResponse().getStatus());
        verifyNoInteractions(saver);
    }

    /**
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies delete missing and save rest in one call
     */
    @Test
    void setAnnotationsForManifest_shouldDeleteMissingAndSaveRestInOneCall() throws Exception {
        CrowdsourcingAnnotation a1 = stored("a1", "PI_X", 0, QUESTION_ID);
        CrowdsourcingAnnotation a2 = stored("a2", "PI_X", 0, QUESTION_ID);
        when(lister.getAnnotationsForCampaignAndTarget(campaign, "PI_X", 0)).thenReturn(List.of(a1, a2));
        when(lister.getAnnotation("a1")).thenReturn(Optional.of(a1));
        LocalDateTime modified = LocalDateTime.of(2026, 1, 2, 3, 4, 5);
        WebAnnotation update = incoming("a1");
        update.setCreated(LocalDateTime.of(2026, 1, 1, 0, 0, 0));
        update.setModified(modified);
        WebAnnotation created = incoming(null);

        newResource().setAnnotationsForManifest(List.of(page("PI_X", 0, update, created)), "PI_X");

        verify(deleter).delete(a2);
        List<PersistentAnnotation> saved = captureSaved();
        assertEquals(2, saved.size());
        assertEquals("a1", saved.get(0).getAnnotationId());
        assertNull(saved.get(0).getLoadedVersion());
        assertNull(saved.get(1).getAnnotationId());
        for (PersistentAnnotation anno : saved) {
            assertEquals(CrowdsourcingAnnotation.class, anno.getClass());
            assertEquals("PI_X", anno.getTargetPI());
            assertEquals(0, anno.getTargetPageOrder());
            assertEquals(QUESTION_ID, anno.getGeneratorId());
            assertEquals(CrowdsourcingStatus.ANNOTATE.name(), anno.getAccessCondition());
            assertEquals(Motivation.DESCRIBING, anno.getMotivation());
        }
    }

    /**
     * A client must never publish an annotation by omitting or setting the status: the converter treats a missing status as PUBLISHED.
     *
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies never publish client input
     */
    @Test
    void setAnnotationsForManifest_shouldNeverPublishClientInput() throws Exception {
        WebAnnotation withoutStatus = incoming(null);
        WebAnnotation claimingPublished = incoming(null);
        claimingPublished.setStatus(PublicationStatus.PUBLISHED.name());

        newResource().setAnnotationsForManifest(List.of(page("PI_X", 0, withoutStatus, claimingPublished)), "PI_X");

        List<PersistentAnnotation> saved = captureSaved();
        assertEquals(2, saved.size());
        for (PersistentAnnotation anno : saved) {
            assertEquals(PublicationStatus.CREATING, anno.getPublicationStatus());
        }
    }

    /**
     * Campaign annotations are saved without version stamp, but a conflict reported by the saver is still mapped to 409.
     *
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies return 409 on conflict
     */
    @Test
    void setAnnotationsForManifest_shouldReturn409OnConflict() throws Exception {
        CrowdsourcingAnnotation a1 = stored("a1", "PI_X", 0, QUESTION_ID);
        when(lister.getAnnotationsForCampaignAndTarget(campaign, "PI_X", 0)).thenReturn(List.of(a1));
        when(lister.getAnnotation("a1")).thenReturn(Optional.of(a1));
        when(saver.save(any())).thenThrow(new AnnotationConflictException("conflict"));
        WebAnnotation update = incoming("a1");

        CampaignItemResource resource = newResource();
        WebApplicationException ex =
                assertThrows(WebApplicationException.class, () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, update)), "PI_X"));
        assertEquals(409, ex.getResponse().getStatus());
        verifyNoInteractions(deleter);
    }

    /**
     * The campaign client sets "modified" to its own clock when the text changes; this must not be used as version stamp.
     *
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies save edited annotation without conflict check
     */
    @Test
    void setAnnotationsForManifest_shouldSaveEditedAnnotationWithoutConflictCheck() throws Exception {
        CrowdsourcingAnnotation a1 = stored("a1", "PI_X", 0, QUESTION_ID);
        a1.setDateModified(LocalDateTime.of(2026, 1, 1, 10, 0, 0));
        when(lister.getAnnotationsForCampaignAndTarget(campaign, "PI_X", 0)).thenReturn(List.of(a1));
        when(lister.getAnnotation("a1")).thenReturn(Optional.of(a1));
        WebAnnotation edited = incoming("a1");
        edited.setCreated(LocalDateTime.of(2026, 1, 1, 9, 0, 0));
        // client clock at the time of the edit, differs from the stored modification date
        edited.setModified(LocalDateTime.of(2026, 1, 2, 11, 22, 33));

        newResource().setAnnotationsForManifest(List.of(page("PI_X", 0, edited)), "PI_X");

        List<PersistentAnnotation> saved = captureSaved();
        assertEquals(1, saved.size());
        assertEquals("a1", saved.get(0).getAnnotationId());
        assertNull(saved.get(0).getLoadedVersion());
        verifyNoInteractions(deleter);
    }

    /**
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies return 400 for invalid id
     */
    @Test
    void setAnnotationsForManifest_shouldReturn400ForInvalidId() throws Exception {
        WebAnnotation traversal = incoming(null);
        traversal.setId(URI.create("http://localhost:8080/viewer/api/v1/annotations/annotation/../x"));
        WebAnnotation foreign = incoming(null);
        foreign.setId(URI.create("https://example.org/somewhere/else/a1"));

        CampaignItemResource resource = newResource();
        WebApplicationException ex1 = assertThrows(WebApplicationException.class,
                () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, traversal)), "PI_X"));
        assertEquals(400, ex1.getResponse().getStatus());
        WebApplicationException ex2 = assertThrows(WebApplicationException.class,
                () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, foreign)), "PI_X"));
        assertEquals(400, ex2.getResponse().getStatus());
        verify(lister, never()).getAnnotation(any());
        verifyNoInteractions(saver);
        verifyNoInteractions(deleter);
    }

    /**
     * @see CampaignItemResource#setAnnotationsForManifest(java.util.List, String)
     * @verifies return 400 for invalid pi
     */
    @Test
    void setAnnotationsForManifest_shouldReturn400ForInvalidPi() throws Exception {
        CampaignItemResource resource = newResource();
        for (String pi : new String[] { "..", "a/b" }) {
            WebApplicationException ex = assertThrows(WebApplicationException.class,
                    () -> resource.setAnnotationsForManifest(List.of(page("PI_X", 0, incoming(null))), pi), pi);
            assertEquals(400, ex.getResponse().getStatus());
        }
        verifyNoInteractions(lister);
        verifyNoInteractions(saver);
        verifyNoInteractions(deleter);
    }
}
