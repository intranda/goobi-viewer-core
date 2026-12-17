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
package io.goobi.viewer.model.annotation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Tests for {@link AnnotationAccess}. The access condition {@value #RESTRICTED} has no license type in the test database, so only superusers may view
 * annotations carrying it.
 */
class AnnotationAccessTestIT extends AbstractDatabaseEnabledTest {

    private static final String RESTRICTED = "restricted_by_page";

    private static CrowdsourcingAnnotation annotation(String id, String accessCondition) {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setAnnotationId(id);
        anno.setTargetPI("PI_1");
        anno.setAccessCondition(accessCondition);
        return anno;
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
     * @see AnnotationAccess#isAccessible(PersistentAnnotation, HttpServletRequest)
     * @verifies deny restricted annotation without view ugc privilege
     */
    @Test
    void isAccessible_shouldDenyRestrictedAnnotationWithoutViewUgcPrivilege() {
        assertFalse(AnnotationAccess.isAccessible(annotation("a1", RESTRICTED), mock(HttpServletRequest.class)));
        // without request (background jobs): no user, no ip address
        assertFalse(AnnotationAccess.isAccessible(annotation("a1", RESTRICTED), null));
    }

    /**
     * @see AnnotationAccess#isAccessible(PersistentAnnotation, HttpServletRequest)
     * @verifies grant restricted annotation with view ugc privilege
     */
    @Test
    void isAccessible_shouldGrantRestrictedAnnotationWithViewUgcPrivilege() {
        assertTrue(AnnotationAccess.isAccessible(annotation("a1", RESTRICTED), superuserRequest()));
    }

    /**
     * @see AnnotationAccess#isAccessible(PersistentAnnotation, HttpServletRequest)
     * @verifies grant open access and annotations without access condition
     */
    @Test
    void isAccessible_shouldGrantOpenAccessAndAnnotationsWithoutAccessCondition() {
        assertTrue(AnnotationAccess.isAccessible(annotation("a1", "OPENACCESS"), null));
        assertTrue(AnnotationAccess.isAccessible(annotation("a1", null), null));
        assertTrue(AnnotationAccess.isAccessible(annotation("a1", " "), null));
    }

    /**
     * @see AnnotationAccess#filterAccessible(List, HttpServletRequest)
     * @verifies keep only accessible annotations in order
     */
    @Test
    void filterAccessible_shouldKeepOnlyAccessibleAnnotationsInOrder() {
        CrowdsourcingAnnotation open1 = annotation("o1", "OPENACCESS");
        CrowdsourcingAnnotation restricted = annotation("r", RESTRICTED);
        CrowdsourcingAnnotation open2 = annotation("o2", null);
        List<CrowdsourcingAnnotation> all = List.of(open1, restricted, open2);

        assertEquals(List.of(open1, open2), AnnotationAccess.filterAccessible(all, mock(HttpServletRequest.class)));
        assertEquals(all, AnnotationAccess.filterAccessible(all, superuserRequest()));
        assertTrue(AnnotationAccess.filterAccessible(null, null).isEmpty());
    }

    /**
     * @see AnnotationAccess#getAccessQuery(String, String)
     * @verifies return null if pi or id blank
     */
    @Test
    void getAccessQuery_shouldReturnNullIfPiOrIdBlank() {
        assertNull(AnnotationAccess.getAccessQuery("PI_1", null));
        assertNull(AnnotationAccess.getAccessQuery(null, "a1"));
        assertNull(AnnotationAccess.getAccessQuery(" ", "a1"));
        assertEquals("+IDDOC:ANNOTATION_PI\\ 1_a\\-1", AnnotationAccess.getAccessQuery("PI 1", "a-1"));
    }
}
