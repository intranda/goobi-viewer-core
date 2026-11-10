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
package io.goobi.viewer.model.annotation.comments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Set;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.notification.ChangeNotificator;
import io.goobi.viewer.model.annotation.serialization.AnnotationConflictException;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationLister;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;

/**
 *
 * @author florian
 *
 */
class CommentManagerTest extends AbstractDatabaseAndSolrEnabledTest {

    private static final PublicationStatus PUBLISHED = PublicationStatus.PUBLISHED;
    private static final String OPEN_ACCESS = "OPEN_ACCESS";
    private static final String COMMENT_TEXT = "My Test Comment 1";
    private static final String COMMENT_TEXT_EDIT = "My Test Comment 2";
    private static final String PI = "PI_TEST_1";
    private static final Integer page = 10;

    private CommentManager manager;
    private User user;
    private AnnotationSaver saver;
    private AnnotationDeleter deleter;
    private AnnotationLister<Comment> lister;
    private ChangeNotificator notificator;

    @SuppressWarnings("unchecked")
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        saver = mock(AnnotationSaver.class);
        deleter = mock(AnnotationDeleter.class);
        lister = mock(AnnotationLister.class);
        notificator = mock(ChangeNotificator.class);
        when(saver.save(any())).thenReturn(true);
        when(deleter.delete(any())).thenReturn(true);
        this.manager = new CommentManager(saver, deleter, lister, notificator);
        this.user = new User();
        this.user.setId(1L);
    }

    private Comment createLoadedComment() {
        Comment comment = new Comment(PI, page, user, COMMENT_TEXT, OPEN_ACCESS, PUBLISHED);
        comment.setAnnotationId("9b2f6a1e-3c4d-4e5f-8a9b-0c1d2e3f4a5b");
        comment.setLoadedVersion(LocalDateTime.of(2026, 1, 2, 3, 4, 5));
        return comment;
    }

    /**
     * @verifies save and notify
     */
    @Test
    void createComment_shouldSaveAndNotify() throws Exception {
        assertTrue(this.manager.createComment("x", this.user, PI, page, OPEN_ACCESS, PUBLISHED));

        verify(saver).save(ArgumentMatchers.<PersistentAnnotation> argThat(c -> ((Comment) c).getText().equals("x")));
        verify(notificator, times(1)).notifyCreation(any(), any(), any());
    }

    /**
     * @verifies return false if index pending
     */
    @Test
    void createComment_shouldReturnFalseIfIndexPending() throws Exception {
        when(saver.save(any())).thenReturn(false);
        assertFalse(this.manager.createComment("x", this.user, PI, page, OPEN_ACCESS, PUBLISHED));
        verify(notificator, times(1)).notifyCreation(any(), any(), any());
    }

    /**
     * @verifies modify
     * @see CommentManager#editComment
     */
    @Test
    void editComment_shouldModify() throws Exception {
        Comment comment = createLoadedComment();

        assertTrue(this.manager.editComment(comment, COMMENT_TEXT_EDIT, user, PUBLISHED));

        ArgumentCaptor<PersistentAnnotation> captor = ArgumentCaptor.forClass(PersistentAnnotation.class);
        verify(saver).save(captor.capture());
        Comment saved = (Comment) captor.getValue();
        assertNotSame(comment, saved);
        assertEquals(COMMENT_TEXT_EDIT, saved.getContentString());
        assertEquals(COMMENT_TEXT, comment.getContentString());
        assertEquals(comment.getAnnotationId(), saved.getAnnotationId());
        assertEquals(OPEN_ACCESS, saved.getAccessCondition());
        assertEquals(user.getId(), saved.getCreatorId());
        verify(notificator, times(1)).notifyEdit(any(), any(), any(), any());
    }

    /**
     * @verifies keep loaded version
     */
    @Test
    void editComment_shouldKeepLoadedVersion() throws Exception {
        Comment comment = createLoadedComment();

        this.manager.editComment(comment, COMMENT_TEXT_EDIT, user, PUBLISHED);

        ArgumentCaptor<PersistentAnnotation> captor = ArgumentCaptor.forClass(PersistentAnnotation.class);
        verify(saver).save(captor.capture());
        assertEquals(comment.getLoadedVersion(), captor.getValue().getLoadedVersion());
    }

    /**
     * @verifies propagate conflict
     */
    @Test
    void editComment_shouldPropagateConflict() throws Exception {
        when(saver.save(any())).thenThrow(new AnnotationConflictException("conflict"));
        Comment comment = createLoadedComment();

        assertThrows(AnnotationConflictException.class, () -> this.manager.editComment(comment, COMMENT_TEXT_EDIT, user, PUBLISHED));
        verify(notificator, never()).notifyEdit(any(), any(), any(), any());
    }

    /**
     * @verifies notify error if saving fails
     */
    @Test
    void editComment_shouldNotifyErrorIfSavingFails() throws Exception {
        when(saver.save(any())).thenThrow(new IOException("disk full"));

        assertTrue(this.manager.editComment(createLoadedComment(), COMMENT_TEXT_EDIT, user, PUBLISHED));
        verify(notificator, never()).notifyEdit(any(), any(), any(), any());
        verify(notificator, times(1)).notifyError(any(), any());
    }

    /**
     * @verifies delete
     * @see CommentManager#deleteComment
     */
    @Test
    void deleteComment_shouldDelete() throws Exception {
        Comment comment = createLoadedComment();

        assertTrue(this.manager.deleteComment(comment));

        verify(deleter).delete(comment);
        verify(notificator, times(1)).notifyDeletion(any(), any());
    }

    /**
     * @verifies return false if index pending
     */
    @Test
    void deleteComment_shouldReturnFalseIfIndexPending() throws Exception {
        when(deleter.delete(any())).thenReturn(false);
        assertFalse(this.manager.deleteComment(createLoadedComment()));
    }

    /**
     * @verifies get annotation from lister
     */
    @Test
    void getAnnotation_shouldGetAnnotationFromLister() {
        Comment comment = createLoadedComment();
        when(lister.getAnnotation(comment.getAnnotationId())).thenReturn(java.util.Optional.of(comment));
        assertEquals(comment, this.manager.getAnnotation(comment.getAnnotationId()).orElse(null));
    }

    /**
     * @see CommentManager#getNotificationUserGroupsForRecord(String)
     * @verifies return user groups for matching comment views
     */
    @Test
    void getNotificationUserGroupsForRecord_shouldReturnUserGroupsForMatchingCommentViews() throws Exception {
        Set<UserGroup> result = CommentManager.getNotificationUserGroupsForRecord("02008011811811");
        Assertions.assertNotNull(result);
        Assertions.assertEquals(2, result.size());
    }

    /**
     * @see CommentManager#isUserHasAccessToCommentGroups(User)
     * @verifies return false if user null
     */
    @Test
    void isUserHasAccessToCommentGroups_shouldReturnFalseIfUserNull() throws Exception {
        Assertions.assertFalse(CommentManager.isUserHasAccessToCommentGroups(null));
    }

    /**
     * @verifies return true if user admin
     */
    @Test
    void isUserHasAccessToCommentGroups_shouldReturnTrueIfUserAdmin() throws Exception {
        User admin = new User();
        admin.setSuperuser(true);
        Assertions.assertTrue(CommentManager.isUserHasAccessToCommentGroups(admin));
    }

    /**
     * @verifies return true if user owner of user group linked to comment group
     */
    @Test
    void isUserHasAccessToCommentGroups_shouldReturnTrueIfUserOwnerOfUserGroupLinkedToCommentGroup() throws Exception {
        User owner = DataManager.getInstance().getDao().getUser(1);
        Assertions.assertNotNull(owner);
        Assertions.assertTrue(CommentManager.isUserHasAccessToCommentGroups(owner));
    }

    /**
     * @verifies return true if user member of user group linked to comment group
     */
    @Test
    void isUserHasAccessToCommentGroups_shouldReturnTrueIfUserMemberOfUserGroupLinkedToCommentGroup() throws Exception {
        User member = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(member);
        Assertions.assertTrue(CommentManager.isUserHasAccessToCommentGroups(member));
    }

    /**
     * @verifies complete without exception
     * @see CommentManager#shutdown()
     */
    @Test
    void shutdown_shouldCompleteWithoutException() {
        // Verifies the notification executor shuts down cleanly
        Assertions.assertDoesNotThrow(CommentManager::shutdown);
    }

    /**
     * @see CommentManager#checkAndCleanScripts(String, User, String, Integer)
     * @verifies return null if text is null
     */
    @Test
    void checkAndCleanScripts_shouldReturnNullIfTextIsNull() {
        Assertions.assertNull(CommentManager.checkAndCleanScripts(null, null, "PI_TEST", 1));
    }

    /**
     * @see CommentManager#checkAndCleanScripts(String, User, String, Integer)
     * @verifies return text unchanged if already clean
     */
    @Test
    void checkAndCleanScripts_shouldReturnTextUnchangedIfAlreadyClean() {
        String plain = "This is a normal comment.";
        Assertions.assertEquals(plain, CommentManager.checkAndCleanScripts(plain, null, "PI_TEST", 1));
    }

    /**
     * @see CommentManager#checkAndCleanScripts(String, User, String, Integer)
     * @verifies remove script tags and log warning
     */
    @Test
    void checkAndCleanScripts_shouldRemoveScriptTagsAndLogWarning() {
        String dirty = "Hello <script>alert('xss')</script> world";
        String result = CommentManager.checkAndCleanScripts(dirty, null, "PI_TEST", 1);
        Assertions.assertFalse(result.contains("<script"), "script tag must be removed");
    }

    /**
     * @see CommentManager#checkAndCleanScripts(String, User, String, Integer)
     * @verifies remove onclick attributes and log warning
     */
    @Test
    void checkAndCleanScripts_shouldRemoveOnclickAttributesAndLogWarning() {
        String dirty = "<p onclick=\"alert('xss')\">Click me</p>";
        String result = CommentManager.checkAndCleanScripts(dirty, null, "PI_TEST", 1);
        Assertions.assertFalse(result.contains("onclick"), "onclick attribute must be removed");
    }
}
