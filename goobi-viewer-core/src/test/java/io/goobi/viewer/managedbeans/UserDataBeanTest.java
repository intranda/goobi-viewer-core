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

import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.xssf.model.Comments;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.security.user.User;

class UserDataBeanTest extends AbstractDatabaseEnabledTest {

    /**
     * @verifies return correct value
     */
    @Test
    void getAnnotationCount_shouldReturnCorrectValue() throws Exception {
        User user = new User();
        user.setId(1L);
        @SuppressWarnings("unchecked")
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = Mockito.mock(SolrAnnotationLister.class);
        Mockito.when(lister.getAnnotationCount(null, 1L, null)).thenReturn(1L);
        UserDataBean udb = new UserDataBean();
        UserBean ub = new UserBean();
        ub.setUser(user);
        udb.setBreadcrumbBean(ub);
        udb.setCampaignAnnotationLister(lister);

        Assertions.assertEquals(1, udb.getAnnotationCount());
    }

    /**
     * @see UserDataBean#getAnnotations()
     * @verifies return annotations of logged in user from lister
     */
    @Test
    void getAnnotations_shouldReturnAnnotationsOfLoggedInUserFromLister() throws Exception {
        User user = new User();
        user.setId(1L);
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setAnnotationId("a1");
        @SuppressWarnings("unchecked")
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = Mockito.mock(SolrAnnotationLister.class);
        Mockito.when(lister.getAnnotationsForUser(1L, null, null, false)).thenReturn(List.of(anno));
        UserDataBean udb = new UserDataBean();
        UserBean ub = new UserBean();
        ub.setUser(user);
        udb.setBreadcrumbBean(ub);
        udb.setCampaignAnnotationLister(lister);

        Assertions.assertEquals(List.of(anno), udb.getAnnotations());
    }

    /**
     * @verifies return the latest comments
     */
    @Test
    void getLatestComments_shouldReturnTheLatestComments() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(1);
        Assertions.assertNotNull(user);
        Comment c2 = createComment(user, "c2", LocalDateTime.of(2026, 1, 2, 12, 0), null);
        Comment c3 = createComment(user, "c3", LocalDateTime.of(2026, 1, 3, 12, 0), null);
        Comment c4 = createComment(user, "c4", LocalDateTime.of(2026, 1, 1, 12, 0), LocalDateTime.of(2026, 1, 4, 12, 0));
        @SuppressWarnings("unchecked")
        SolrAnnotationLister<Comment> lister = Mockito.mock(SolrAnnotationLister.class);
        Mockito.when(lister.getAnnotationsForUser(user.getId(), 2, "dateCreated", true)).thenReturn(List.of(c3, c2));
        Mockito.when(lister.getAnnotationsForUser(user.getId(), 2, "dateModified", true)).thenReturn(List.of(c4));
        UserDataBean udb = new UserDataBean();
        udb.setCommentLister(lister);
        List<Comment> comments = udb.getLatestComments(user, 2);
        Assertions.assertNotNull(comments);
        Assertions.assertEquals(2, comments.size());
        Assertions.assertEquals("c4", comments.get(0).getAnnotationId());
        Assertions.assertEquals("c3", comments.get(1).getAnnotationId());
    }

    private static Comment createComment(User user, String annotationId, LocalDateTime created, LocalDateTime modified) {
        Comment comment = new Comment("PI_1", 1, user, "text " + annotationId, null, PublicationStatus.PUBLISHED);
        comment.setAnnotationId(annotationId);
        comment.setDateCreated(created);
        comment.setDateModified(modified);
        return comment;
    }

    /**
     * @see UserDataBean#getLatestActivity(User, int)
     * @verifies return empty list if user null
     */
    @Test
    void getLatestActivity_shouldReturnEmptyListIfUserNull() throws Exception {
        UserDataBean udb = new UserDataBean();
        Assertions.assertTrue(udb.getLatestActivity(null, 6).isEmpty());
    }
}
