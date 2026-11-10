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
package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.crowdsourcing.campaigns.CampaignRecordStatistic;
import io.goobi.viewer.model.security.Role;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;
import io.goobi.viewer.model.security.user.UserRole;
import io.goobi.viewer.model.security.user.UserToolsTestSupport;
import io.goobi.viewer.model.translations.admin.TranslationGroup;

class AdminBeanTest extends AbstractDatabaseEnabledTest {

    @AfterEach
    void resetTranslationLock() {
        AdminBean.setTranslationGroupsEditorSession(null);
        UserToolsTestSupport.resetCommentStorage();
    }

    /**
     * Replaces the comment storage of UserTools with mocks; the lister returns one comment (id "c2") of the given user.
     */
    private record CommentStorage(Comment comment, SolrAnnotationLister<Comment> lister, AnnotationSaver saver, AnnotationDeleter deleter) {
    }

    @SuppressWarnings("unchecked")
    private static CommentStorage mockCommentStorage(User user) throws Exception {
        SolrAnnotationLister<Comment> lister = mock(SolrAnnotationLister.class);
        AnnotationSaver saver = mock(AnnotationSaver.class);
        AnnotationDeleter deleter = mock(AnnotationDeleter.class);
        when(saver.save(any())).thenReturn(true);
        when(deleter.delete(any())).thenReturn(true);
        Comment comment = new Comment("PI_1", 1, user, "text", null, PublicationStatus.PUBLISHED);
        comment.setAnnotationId("c2");
        when(lister.getAllAnnotationsForUserStrict(user.getId())).thenReturn(List.of(comment));
        UserToolsTestSupport.setCommentStorage(lister, saver, deleter);
        return new CommentStorage(comment, lister, saver, deleter);
    }

    /**
     * @see AdminBean#getConfiguredTranslationGroups()
     * @verifies not overwrite existing translation lock
     */
    @Test
    void getConfiguredTranslationGroups_shouldNotOverwriteExistingTranslationLock() {
        AdminBean.setTranslationGroupsEditorSession("session-A");

        new AdminBean().getConfiguredTranslationGroups();

        assertEquals("session-A", AdminBean.getTranslationGroupsEditorSession());
    }

    /**
     * @see AdminBean#getConfiguredTranslationGroups()
     * @verifies not set translation lock when none exists
     */
    @Test
    void getConfiguredTranslationGroups_shouldNotSetTranslationLockWhenNoneExists() {
        AdminBean.setTranslationGroupsEditorSession(null);

        new AdminBean().getConfiguredTranslationGroups();

        assertNull(AdminBean.getTranslationGroupsEditorSession());
    }

    /**
     * @see AdminBean#getConfiguredTranslationGroups()
     * @verifies return same instance on repeated calls
     */
    @Test
    void getConfiguredTranslationGroups_shouldReturnSameInstanceOnRepeatedCalls() {
        AdminBean bean = new AdminBean();
        List<TranslationGroup> first = bean.getConfiguredTranslationGroups();
        List<TranslationGroup> second = bean.getConfiguredTranslationGroups();
        Assertions.assertSame(first, second);
    }

    /**
     * @see AdminBean#resetTranslationGroups()
     * @verifies rebuild groups on next call
     */
    @Test
    void resetTranslationGroups_shouldRebuildGroupsOnNextCall() {
        AdminBean bean = new AdminBean();
        List<TranslationGroup> first = bean.getConfiguredTranslationGroups();
        bean.resetTranslationGroups();
        List<TranslationGroup> second = bean.getConfiguredTranslationGroups();
        Assertions.assertNotSame(first, second);
    }

    /**
     * @verifies return all users except given
     */
    @Test
    void getAllUsersExcept_shouldReturnAllUsersExceptGiven() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(1);
        Assertions.assertNotNull(user);

        AdminBean bean = new AdminBean();
        bean.init();

        Assertions.assertEquals(3, bean.getAllUsers().size());
        List<User> result = bean.getAllUsersExcept(Collections.singleton(user));
        Assertions.assertEquals(2, result.size());
    }

    /**
     * @verifies remove user comments and campaign statistic entries when deleteContent flag is true
     */
    @Test
    void deleteUserAction_shouldRemoveUserCommentsAndCampaignStatisticEntriesWhenDeleteContentFlagIsTrue() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        CommentStorage storage = mockCommentStorage(user);
        AdminBean bean = new AdminBean();
        bean.setEmailConfirmation(user.getEmail());

        bean.deleteUserAction(user, true);

        // Comments
        verify(storage.deleter()).delete(storage.comment());

        // Campaign statistics
        List<CampaignRecordStatistic> statistics = DataManager.getInstance().getDao().getCampaignStatisticsForRecord("PI_1", null);
        Assertions.assertEquals(1, statistics.size());
        Assertions.assertTrue(statistics.get(0).getReviewers().isEmpty());
        Assertions.assertFalse(statistics.get(0).getReviewers().contains(user));
    }

    /**
     * @verifies reassign comments and statistics to different user when deleteContent flag is false
     */
    @Test
    void deleteUserAction_shouldReassignCommentsAndStatisticsToDifferentUserWhenDeleteContentFlagIsFalse() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        CommentStorage storage = mockCommentStorage(user);
        AdminBean bean = new AdminBean();
        bean.setEmailConfirmation(user.getEmail());

        bean.deleteUserAction(user, false);

        // Comments
        ArgumentCaptor<PersistentAnnotation> captor = ArgumentCaptor.forClass(PersistentAnnotation.class);
        verify(storage.saver()).save(captor.capture());
        Comment comment = (Comment) captor.getValue();
        Assertions.assertEquals("c2", comment.getAnnotationId());
        Assertions.assertNotNull(comment.getCreatorId());
        Assertions.assertNotEquals(user.getId(), comment.getCreatorId());

        // Campaign statistics
        List<CampaignRecordStatistic> statistics = DataManager.getInstance().getDao().getCampaignStatisticsForRecord("PI_1", null);
        Assertions.assertEquals(1, statistics.size());
        Assertions.assertEquals(1, statistics.get(0).getReviewers().size());
        Assertions.assertFalse(statistics.get(0).getReviewers().contains(user));
    }

    /**
     * @verifies keep user if comments cannot be deleted
     */
    @Test
    void deleteUserAction_shouldKeepUserIfCommentsCannotBeDeleted() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        CommentStorage storage = mockCommentStorage(user);
        when(storage.deleter().delete(any())).thenThrow(new IOException("disk full"));
        AdminBean bean = new AdminBean();
        bean.setEmailConfirmation(user.getEmail());

        Assertions.assertEquals("", bean.deleteUserAction(user, true));

        assertUserKept(user);
    }

    /**
     * Asserts that the user still exists and that nothing after the comment step was executed: the user keeps the group memberships (removed by
     * UserTools.deleteUser) and is still a reviewer in the campaign statistics (removed or anonymized otherwise).
     */
    private static void assertUserKept(User user) throws Exception {
        Assertions.assertNotNull(DataManager.getInstance().getDao().getUser(user.getId()));
        // UserTools.deleteUser removes the group memberships first
        Assertions.assertFalse(DataManager.getInstance().getDao().getUserRoles(null, user, null).isEmpty());
        List<CampaignRecordStatistic> statistics = DataManager.getInstance().getDao().getCampaignStatisticsForRecord("PI_1", null);
        Assertions.assertEquals(1, statistics.size());
        Assertions.assertTrue(statistics.get(0).getReviewers().contains(user));
    }

    /**
     * @verifies keep user if comments cannot be listed
     */
    @Test
    void deleteUserAction_shouldKeepUserIfCommentsCannotBeListed() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        CommentStorage storage = mockCommentStorage(user);
        when(storage.lister().getAllAnnotationsForUserStrict(user.getId())).thenThrow(new IndexUnreachableException("down"));
        AdminBean bean = new AdminBean();
        bean.setEmailConfirmation(user.getEmail());

        Assertions.assertEquals("", bean.deleteUserAction(user, true));
        assertUserKept(user);

        Assertions.assertEquals("", bean.deleteUserAction(user, false));
        assertUserKept(user);
    }

    /**
     * @verifies add user if not yet in group
     */
    @Test
    void addUserRoleAction_shouldAddUserIfNotYetInGroup() throws Exception {
        AdminBean bean = new AdminBean();
        bean.init();

        UserGroup group = new UserGroup();
        group.setName("group");

        User user = new User();
        Role role = DataManager.getInstance().getDao().getRole("member");
        UserRole userRole = new UserRole(group, user, role);

        bean.setCurrentUserGroup(group);
        bean.setCurrentUserRole(userRole);
        Assertions.assertFalse(group.getMembers().contains(user));

        bean.addUserRoleAction();
        Assertions.assertTrue(group.getMembers().contains(user));
    }

    /**
     * @verifies save dirty user roles to database so they become retrievable via DAO
     */
    @Test
    void updateUserRoles_shouldSaveDirtyUserRolesToDatabaseSoTheyBecomeRetrievableViaDAO() throws Exception {

        UserGroup group = DataManager.getInstance().getDao().getUserGroup(1);
        Assertions.assertNotNull(group);

        User user = DataManager.getInstance().getDao().getUser(3);
        Assertions.assertNotNull(user);

        Assertions.assertFalse(group.getMembers().contains(user));

        Role role = DataManager.getInstance().getDao().getRole("member");
        UserRole userRole = new UserRole(group, user, role);

        AdminBean bean = new AdminBean();
        bean.init();
        bean.setCurrentUserGroup(group);
        bean.setCurrentUserRole(userRole);

        Assertions.assertTrue(DataManager.getInstance().getDao().getUserRoles(group, user, role).isEmpty());

        bean.addUserRoleAction();
        Assertions.assertTrue(group.getMembers().contains(user));

        Assertions.assertTrue(bean.getUserRolesToSave().contains(userRole));
        bean.updateUserRoles();
        Assertions.assertFalse(DataManager.getInstance().getDao().getUserRoles(group, user, role).isEmpty());
    }

    /**
     * @verifies multiple roles added on new group
     */
    @Test
    void updateUserRoles_shouldMultipleRolesAddedOnNewGroup() throws Exception {
        AdminBean bean = new AdminBean();
        bean.init();

        User u1 = DataManager.getInstance().getDao().getUser(1l);
        User u2 = DataManager.getInstance().getDao().getUser(2l);

        UserGroup group = new UserGroup();
        group.setName("test");
        group.setOwner(u1);
        bean.setCurrentUserGroup(group);

        Role r1 = DataManager.getInstance().getDao().getRole("member");
        UserRole ur1 = new UserRole(group, u1, r1);
        bean.setCurrentUserRole(ur1);
        bean.addUserRoleAction();

        Role r2 = DataManager.getInstance().getDao().getRole("member");
        UserRole ur2 = new UserRole(group, u2, r2);
        bean.setCurrentUserRole(ur2);
        bean.addUserRoleAction();

        assertEquals(2, bean.getUserRolesToSave().size());
        assertTrue(bean.getUserRolesToSave().contains(ur1));
        assertTrue(bean.getUserRolesToSave().contains(ur2));

        bean.saveUserGroupAction();

        UserGroup loadedGroup = DataManager.getInstance().getDao().getUserGroup("test");
        assertEquals(group, loadedGroup);
        assertEquals(2, loadedGroup.getMemberships().size());
        assertTrue(loadedGroup.getMemberships().contains(ur1));
        assertTrue(loadedGroup.getMemberships().contains(ur2));
    }

    /**
     * @see AdminBean#deleteUserRoleAction(UserRole)
     * @verifies keep a pending added member when removing another member
     */
    @Test
    void deleteUserRoleAction_shouldKeepAddedMemberWhenRemovingAnother() throws Exception {
        UserGroup group = DataManager.getInstance().getDao().getUserGroup(1);
        Assertions.assertNotNull(group);

        User userA = DataManager.getInstance().getDao().getUser(3);
        User userB = DataManager.getInstance().getDao().getUser(2);
        Role role = DataManager.getInstance().getDao().getRole("member");

        AdminBean bean = new AdminBean();
        bean.init();
        bean.setCurrentUserGroup(group);

        // Group 1 already contains userB as a persisted member
        assertTrue(group.getMembers().contains(userB));

        // Add userA to the temporary list
        UserRole membershipA = new UserRole(group, userA, role);
        bean.setCurrentUserRole(membershipA);
        bean.addUserRoleAction();
        assertTrue(group.getMembers().contains(userA));

        // Remove userB from the temporary list
        UserRole membershipB = group.getMemberships().stream().filter(r -> userB.equals(r.getUser())).findFirst().orElse(null);
        Assertions.assertNotNull(membershipB);
        bean.deleteUserRoleAction(membershipB);

        // userA must still be present after removing userB
        assertTrue(group.getMembers().contains(userA));
        Assertions.assertFalse(group.getMembers().contains(userB));
        assertTrue(bean.getUserRolesToSave().contains(membershipA));
        assertTrue(bean.getUserRolesToDelete().contains(membershipB));

        assertDoesNotThrow(() -> bean.updateUserRoles());

        UserGroup reloaded = DataManager.getInstance().getDao().getUserGroup(1);
        assertTrue(reloaded.getMembers().contains(userA));
        Assertions.assertFalse(reloaded.getMembers().contains(userB));
    }

    /**
     * @see AdminBean#deleteUserRoleAction(UserRole)
     * @verifies cancel out adding and then removing the same unpersisted member
     */
    @Test
    void deleteUserRoleAction_shouldCancelOutAddThenRemoveOfSameMember() throws Exception {
        User owner = DataManager.getInstance().getDao().getUser(1);
        User userA = DataManager.getInstance().getDao().getUser(2);
        Role role = DataManager.getInstance().getDao().getRole("member");

        UserGroup group = new UserGroup();
        group.setName("addRemoveNoop");
        group.setOwner(owner);

        AdminBean bean = new AdminBean();
        bean.init();
        bean.setCurrentUserGroup(group);

        UserRole membershipA = new UserRole(group, userA, role);
        bean.setCurrentUserRole(membershipA);
        bean.addUserRoleAction();
        assertTrue(group.getMembers().contains(userA));
        assertEquals(1, bean.getUserRolesToSave().size());

        // Remove the just-added, unpersisted member again
        bean.deleteUserRoleAction(membershipA);
        assertTrue(bean.getUserRolesToSave().isEmpty());
        assertTrue(bean.getUserRolesToDelete().isEmpty());
        Assertions.assertFalse(group.getMembers().contains(userA));

        assertDoesNotThrow(() -> bean.updateUserRoles());
    }

    /**
     * @see AdminBean#unlockTranslation(String)
     * @verifies only unlock if sessionId matches current editor session
     */
    @Test
    void unlockTranslation_shouldOnlyUnlockForMatchingSession() {
        AdminBean.setTranslationGroupsEditorSession("session-owner");

        // Wrong session – should do nothing
        AdminBean.unlockTranslation("session-other");
        assertEquals("session-owner", AdminBean.getTranslationGroupsEditorSession());

        // Correct session – should release
        AdminBean.unlockTranslation("session-owner");
        assertNull(AdminBean.getTranslationGroupsEditorSession());
    }

    /**
     * @see AdminBean#unlockTranslation(String)
     * @verifies handle null session gracefully
     */
    @Test
    void unlockTranslation_shouldHandleNullSessionGracefully() {
        AdminBean.setTranslationGroupsEditorSession("session-owner");
        assertDoesNotThrow(() -> AdminBean.unlockTranslation(null));
        // Lock should remain (null doesn't match)
        assertEquals("session-owner", AdminBean.getTranslationGroupsEditorSession());
        // Cleanup
        AdminBean.setTranslationGroupsEditorSession(null);
    }
}
