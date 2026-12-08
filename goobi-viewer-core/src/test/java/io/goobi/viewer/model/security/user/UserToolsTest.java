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
package io.goobi.viewer.model.security.user;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import de.intranda.api.annotation.AgentType;
import de.intranda.api.annotation.wa.Agent;
import de.intranda.api.annotation.wa.FragmentSelector;
import de.intranda.api.annotation.wa.SpecificResource;
import de.intranda.api.annotation.wa.TextualResource;
import de.intranda.api.annotation.wa.WebAnnotation;
import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.AnnotationGenerators;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationFileStore;
import io.goobi.viewer.model.annotation.serialization.AnnotationIndexWriter;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.ReindexTrigger;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.crowdsourcing.campaigns.CampaignRecordStatistic;

class UserToolsTest extends AbstractDatabaseEnabledTest {

    private SolrAnnotationLister<Comment> commentLister;
    private AnnotationSaver commentSaver;
    private AnnotationDeleter commentDeleter;
    private SolrAnnotationLister<CrowdsourcingAnnotation> campaignLister;
    private AnnotationSaver campaignSaver;
    private AnnotationDeleter campaignDeleter;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUpCommentMocks() throws Exception {
        commentLister = mock(SolrAnnotationLister.class);
        commentSaver = mock(AnnotationSaver.class);
        commentDeleter = mock(AnnotationDeleter.class);
        when(commentSaver.save(any())).thenReturn(true);
        when(commentDeleter.delete(any())).thenReturn(true);
        UserTools.setCommentLister(commentLister);
        UserTools.setCommentSaver(commentSaver);
        UserTools.setCommentDeleter(commentDeleter);

        campaignLister = mock(SolrAnnotationLister.class);
        campaignSaver = mock(AnnotationSaver.class);
        campaignDeleter = mock(AnnotationDeleter.class);
        when(campaignLister.getAllAnnotationsForUserStrict(any())).thenReturn(List.of());
        when(campaignSaver.save(any())).thenReturn(true);
        when(campaignDeleter.delete(any())).thenReturn(true);
        UserTools.setCampaignAnnotationLister(campaignLister);
        UserTools.setCampaignAnnotationSaver(campaignSaver);
        UserTools.setCampaignAnnotationDeleter(campaignDeleter);
    }

    @AfterEach
    void resetCommentMocks() {
        UserTools.setCommentLister(null);
        UserTools.setCommentSaver(null);
        UserTools.setCommentDeleter(null);
        UserTools.setCampaignAnnotationLister(null);
        UserTools.setCampaignAnnotationSaver(null);
        UserTools.setCampaignAnnotationDeleter(null);
    }

    private static CrowdsourcingAnnotation createCampaignAnnotation(User owner, String annotationId) {
        CrowdsourcingAnnotation annotation = new CrowdsourcingAnnotation();
        annotation.setAnnotationId(annotationId);
        annotation.setCreatorId(owner.getId());
        // equals() ignores the annotation id, so make the instances distinguishable for mock matching
        annotation.setTargetPI("PI_" + annotationId);
        return annotation;
    }

    private static Comment createComment(User owner, String annotationId) {
        Comment comment = new Comment("PI_1", 1, owner, "text", null, PublicationStatus.PUBLISHED);
        comment.setAnnotationId(annotationId);
        return comment;
    }

    /**
     * @verifies delete comments via deleter
     */
    @Test
    void deleteUserPublicContributions_shouldDeleteCommentsViaDeleter() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        Comment c1 = createComment(user, "c1");
        Comment c2 = createComment(user, "c2");
        when(commentLister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(c1, c2));

        Assertions.assertTrue(UserTools.deleteUserPublicContributions(user));

        verify(commentDeleter).delete(c1, c2);
    }

    /**
     * @verifies return false if comments cannot be deleted
     */
    @Test
    void deleteUserPublicContributions_shouldReturnFalseIfCommentsCannotBeDeleted() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        when(commentLister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(createComment(user, "c1")));
        when(commentDeleter.delete(any())).thenThrow(new IOException("disk full"));

        Assertions.assertFalse(UserTools.deleteUserPublicContributions(user));
    }

    /**
     * @verifies return false if comments cannot be listed
     */
    @Test
    void deleteUserPublicContributions_shouldReturnFalseIfCommentsCannotBeListed() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        when(commentLister.getAllAnnotationsForUserStrict(user.getId())).thenThrow(new IndexUnreachableException("down"));

        Assertions.assertFalse(UserTools.deleteUserPublicContributions(user));
        verify(commentDeleter, never()).delete(any());
    }

    /**
     * @verifies return false if comments cannot be listed
     */
    @Test
    void anonymizeUserPublicContributions_shouldReturnFalseIfCommentsCannotBeListed() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        when(commentLister.getAllAnnotationsForUserStrict(user.getId())).thenThrow(new IndexUnreachableException("down"));

        Assertions.assertFalse(UserTools.anonymizeUserPublicContributions(user));
        verify(commentSaver, never()).save(any());
    }

    /**
     * @verifies rewrite comment creator
     */
    @Test
    void anonymizeUserPublicContributions_shouldRewriteCommentCreator() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        Comment c1 = createComment(user, "c1");
        when(commentLister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(c1));

        Assertions.assertTrue(UserTools.anonymizeUserPublicContributions(user));

        ArgumentCaptor<PersistentAnnotation> captor = ArgumentCaptor.forClass(PersistentAnnotation.class);
        verify(commentSaver).save(captor.capture());
        Comment saved = (Comment) captor.getValue();
        Assertions.assertEquals("c1", saved.getAnnotationId());
        Assertions.assertNotNull(saved.getCreatorId());
        Assertions.assertNotEquals(user.getId(), saved.getCreatorId());
        Assertions.assertEquals(UserTools.checkAndCreateAnonymousUser().getId(), saved.getCreatorId());
    }

    /**
     * @verifies delete campaign annotations of user
     */
    @Test
    void deleteUserPublicContributions_shouldDeleteCampaignAnnotationsOfUser() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        CrowdsourcingAnnotation a1 = createCampaignAnnotation(user, "a1");
        CrowdsourcingAnnotation a2 = createCampaignAnnotation(user, "a2");
        when(campaignLister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(a1, a2));

        Assertions.assertTrue(UserTools.deleteUserPublicContributions(user));

        verify(campaignDeleter).delete(a1, a2);
    }

    /**
     * @verifies return false if campaign annotations cannot be listed
     */
    @Test
    void deleteUserPublicContributions_shouldReturnFalseIfCampaignAnnotationsCannotBeListed() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        when(campaignLister.getAllAnnotationsForUserStrict(user.getId())).thenThrow(new IndexUnreachableException("down"));

        Assertions.assertFalse(UserTools.deleteUserPublicContributions(user));
        verify(campaignDeleter, never()).delete(any());
    }

    /**
     * @verifies rewrite campaign annotation creator
     */
    @Test
    void anonymizeUserPublicContributions_shouldRewriteCampaignAnnotationCreator() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        CrowdsourcingAnnotation a1 = createCampaignAnnotation(user, "a1");
        CrowdsourcingAnnotation a2 = createCampaignAnnotation(user, "a2");
        when(campaignLister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(a1, a2));

        Assertions.assertTrue(UserTools.anonymizeUserPublicContributions(user));

        ArgumentCaptor<PersistentAnnotation> captor = ArgumentCaptor.forClass(PersistentAnnotation.class);
        verify(campaignSaver, times(2)).save(captor.capture());
        Long anonId = UserTools.checkAndCreateAnonymousUser().getId();
        Assertions.assertEquals(2, captor.getAllValues().size());
        for (PersistentAnnotation saved : captor.getAllValues()) {
            Assertions.assertEquals(anonId, saved.getCreatorId());
        }
    }

    /**
     * @verifies continue if one campaign annotation cannot be saved
     */
    @Test
    void anonymizeUserPublicContributions_shouldContinueIfOneCampaignAnnotationCannotBeSaved() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        CrowdsourcingAnnotation a1 = createCampaignAnnotation(user, "a1");
        CrowdsourcingAnnotation a2 = createCampaignAnnotation(user, "a2");
        when(campaignLister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(a1, a2));
        when(campaignSaver.save(a1)).thenThrow(new IOException("question removed"));

        Assertions.assertFalse(UserTools.anonymizeUserPublicContributions(user));

        verify(campaignSaver).save(a1);
        verify(campaignSaver).save(a2);
    }

    /**
     * @verifies return false if campaign annotations cannot be listed
     */
    @Test
    void anonymizeUserPublicContributions_shouldReturnFalseIfCampaignAnnotationsCannotBeListed() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        when(campaignLister.getAllAnnotationsForUserStrict(user.getId())).thenThrow(new IndexUnreachableException("down"));

        Assertions.assertFalse(UserTools.anonymizeUserPublicContributions(user));
        verify(campaignSaver, never()).save(any());
    }

    /**
     * @verifies delete all bookmark lists owned by user
     */
    @Test
    void deleteBookmarkListsForUser_shouldDeleteAllBookmarkListsOwnedByUser() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(1);
        Assertions.assertNotNull(user);
        Assertions.assertFalse(DataManager.getInstance().getDao().getBookmarkLists(user).isEmpty());

        UserTools.deleteBookmarkListsForUser(user);
        Assertions.assertTrue(DataManager.getInstance().getDao().getBookmarkLists(user).isEmpty());
    }

    /**
     * @verifies delete all searches owned by user
     */
    @Test
    void deleteSearchesForUser_shouldDeleteAllSearchesOwnedByUser() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(1);
        Assertions.assertNotNull(user);
        Assertions.assertFalse(DataManager.getInstance().getDao().getSearches(user).isEmpty());

        UserTools.deleteSearchesForUser(user);
        Assertions.assertTrue(DataManager.getInstance().getDao().getSearches(user).isEmpty());
    }

    /**
     * @verifies delete all user groups owned by user
     */
    @Test
    void deleteUserGroupOwnedByUser_shouldDeleteAllUserGroupsOwnedByUser() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(1);
        Assertions.assertNotNull(user);
        Assertions.assertNotNull(DataManager.getInstance().getDao().getUserGroup(2));

        UserTools.deleteUserGroupOwnedByUser(user);
        Assertions.assertNull(DataManager.getInstance().getDao().getUserGroup(2));
        // TODO: This test only verifies that group 2 was deleted. User 1 owns additional groups
        // (e.g. "user group 1 name") whose deletion fails silently (ERROR log visible during test run).
        // Root cause: deleteUserGroup() returns false, likely due to an unresolved foreign key
        // dependency in the test data. The test should assert that ALL groups owned by the user
        // are deleted, and the method must properly clean up all dependencies beforehand.
    }

    /**
     * @verifies delete user comments and remove user from campaign record statistics
     */
    @Test
    void deleteUserPublicContributions_shouldDeleteUserCommentsAndRemoveUserFromCampaignRecordStatistics() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        UserTools.deleteUserPublicContributions(user);

        // Campaign statistics
        List<CampaignRecordStatistic> statistics = DataManager.getInstance().getDao().getCampaignStatisticsForRecord("PI_1", null);
        Assertions.assertEquals(1, statistics.size());
        Assertions.assertTrue(statistics.get(0).getReviewers().isEmpty());
        Assertions.assertFalse(statistics.get(0).getReviewers().contains(user));
    }

    /**
     * @verifies replace user as comment creator and campaign reviewer with anonymous identity
     */
    @Test
    void anonymizeUserPublicContributions_shouldReplaceUserAsCommentCreatorAndCampaignReviewerWithAnonymousIdentity() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        Assertions.assertTrue(UserTools.anonymizeUserPublicContributions(user));

        // Campaign statistics
        List<CampaignRecordStatistic> statistics = DataManager.getInstance().getDao().getCampaignStatisticsForRecord("PI_1", null);
        Assertions.assertEquals(1, statistics.size());
        Assertions.assertEquals(1, statistics.get(0).getReviewers().size());
        Assertions.assertFalse(statistics.get(0).getReviewers().contains(user));
    }

    /**
     * Writes an annotation file as the legacy export does for a row whose campaign question no longer exists and returns the annotation as the
     * lister reads it.
     */
    private static CrowdsourcingAnnotation writeDeletedQuestionAnnotation(AnnotationFileStore store, AnnotationConverter converter, User owner,
            String annotationId) throws IOException {
        String api = DataManager.getInstance().getConfiguration().getRestApiUrl();
        WebAnnotation wa = new WebAnnotation(URI.create(api + "annotations/annotation/" + annotationId + "/"));
        wa.setMotivation("describing");
        wa.setStatus("PUBLISHED");
        wa.setBody(new TextualResource("Leipzig"));
        wa.setTarget(new SpecificResource(URI.create(api + "records/PPN1/pages/1/canvas/"), new FragmentSelector("xywh=1,2,3,4")));
        wa.setCreator(new Agent(User.getIdAsURI(owner.getId()), AgentType.PERSON, null));
        wa.setGenerator(new Agent(AnnotationGenerators.DELETED_CAMPAIGN_QUESTION, AgentType.SOFTWARE, "Deleted campaign question 7"));
        wa.setCreated(LocalDateTime.of(2024, 1, 2, 3, 4, 5));
        wa.setLegacyId("12");
        store.write("PPN1", annotationId, converter.getMapper().writeValueAsString(wa));
        return (CrowdsourcingAnnotation) converter.getAsPersistentAnnotation(
                converter.getMapper().readValue(store.read("PPN1", annotationId).orElseThrow(), WebAnnotation.class), "PPN1", 1);
    }

    /**
     * @verifies list campaign annotations and annotations of deleted campaign questions
     */
    @Test
    void deleteUserPublicContributions_shouldListCampaignAnnotationsAndAnnotationsOfDeletedCampaignQuestions() {
        UserTools.setCampaignAnnotationLister(null);
        Assertions.assertEquals(SolrAnnotationLister.userContributionsQuery(), UserTools.getCampaignAnnotationLister().getBaseQuery());
    }

    /**
     * @verifies delete files of annotations of deleted campaign questions
     */
    @Test
    void deleteUserPublicContributions_shouldDeleteFilesOfAnnotationsOfDeletedCampaignQuestions(@TempDir Path tmp) throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        AnnotationFileStore store = new AnnotationFileStore(pi -> tmp.resolve(pi));
        AnnotationConverter converter = new AnnotationConverter(new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl()));
        CrowdsourcingAnnotation anno = writeDeletedQuestionAnnotation(store, converter, user, "d1");
        when(campaignLister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(anno));
        UserTools.setCampaignAnnotationDeleter(
                new FileAndSolrAnnotationDeleter(store, mock(AnnotationIndexWriter.class), mock(ReindexTrigger.class)));

        Assertions.assertTrue(UserTools.deleteUserPublicContributions(user));
        Assertions.assertFalse(Files.exists(store.getFile("PPN1", "d1")));
    }

    /**
     * @verifies rewrite creator and keep deleted campaign question generator
     */
    @Test
    void anonymizeUserPublicContributions_shouldRewriteCreatorAndKeepDeletedCampaignQuestionGenerator(@TempDir Path tmp) throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        AnnotationFileStore store = new AnnotationFileStore(pi -> tmp.resolve(pi));
        AnnotationConverter converter = new AnnotationConverter(new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl()));
        CrowdsourcingAnnotation anno = writeDeletedQuestionAnnotation(store, converter, user, "d1");
        when(campaignLister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(anno));
        UserTools.setCampaignAnnotationSaver(
                new FileAndSolrAnnotationSaver(store, mock(AnnotationIndexWriter.class), converter, mock(ReindexTrigger.class)));

        Assertions.assertTrue(UserTools.anonymizeUserPublicContributions(user));

        WebAnnotation saved = converter.getMapper().readValue(store.read("PPN1", "d1").orElseThrow(), WebAnnotation.class);
        Long anonId = UserTools.checkAndCreateAnonymousUser().getId();
        Assertions.assertEquals(User.getIdAsURI(anonId), saved.getCreator().getId());
        Assertions.assertEquals(AnnotationGenerators.DELETED_CAMPAIGN_QUESTION, saved.getGenerator().getId());
        Assertions.assertEquals("Deleted campaign question 7", saved.getGenerator().getName());
    }
}
