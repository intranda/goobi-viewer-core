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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.comments.CommentGroup;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.security.user.User;

class AdminCommentBeanTest extends AbstractDatabaseEnabledTest {

    /**
     * @verifies sort lazyModelComments by dateCreated desc by default
     */
    @SuppressWarnings("unchecked")
    @Test
    void init_shouldSortLazyModelCommentsByDateCreatedDescByDefault() throws Exception {
        List<Comment> comments = new ArrayList<>();
        for (int i = 4; i > 0; i--) {
            Comment comment = new Comment("PI_1", i, null, "comment " + i, null, PublicationStatus.PUBLISHED);
            comment.setAnnotationId("c" + i);
            comment.setDateCreated(LocalDateTime.of(2026, 1, i, 12, 0));
            comments.add(comment);
        }
        SolrAnnotationLister<Comment> lister = mock(SolrAnnotationLister.class);
        when(lister.getAnnotations(anyInt(), anyInt(), eq("dateCreated"), eq(true), any(), isNull())).thenReturn(comments);
        when(lister.getAnnotationCount(any(), isNull(), isNull())).thenReturn(4L);

        AdminCommentBean bean = new AdminCommentBean();
        bean.setCommentLister(lister);
        bean.setUserBean(new UserBean());
        User admin = new User();
        admin.setSuperuser(true);
        bean.getUserBean().setUser(admin);
        bean.setCurrentCommentGroup(CommentGroup.createCommentGroupAll());

        bean.init();
        Assertions.assertNotNull(bean.getLazyModelComments());
        Assertions.assertEquals(4, bean.getLazyModelComments().getSizeOfDataList());
        LocalDateTime prevDate = null;
        for (Comment comment : bean.getLazyModelComments().getPaginatorList()) {
            if (prevDate != null && comment.getDateCreated() != null) {
                Assertions.assertTrue(DateTools.getMillisFromLocalDateTime(prevDate, false) >= DateTools
                        .getMillisFromLocalDateTime(comment.getDateCreated(), false));
            }
            prevDate = comment.getDateCreated();
        }
        verify(lister).getAnnotations(anyInt(), anyInt(), eq("dateCreated"), eq(true), any(), isNull());
    }
}
