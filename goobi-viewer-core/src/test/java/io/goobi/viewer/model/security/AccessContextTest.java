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
package io.goobi.viewer.model.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.TestUtils;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

class AccessContextTest {

    /**
     * @see AccessContext#of(jakarta.servlet.http.HttpServletRequest)
     * @verifies use existing session only
     */
    @Test
    void of_shouldUseExistingSessionOnly() {
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getRemoteAddr()).thenReturn("192.0.2.1");

        AccessContext context = AccessContext.of(request);

        assertNull(context.session());
        assertNull(request.getSession(false));
        assertNull(context.user());
        assertEquals("192.0.2.1", context.ipAddress());
        assertTrue(context.client().isEmpty());
    }

    /**
     * @see AccessContext#ofSession(jakarta.servlet.http.HttpSession, String)
     * @verifies read user from given session
     */
    @Test
    void ofSession_shouldReadUserFromGivenSession() {
        User user = new User();
        UserBean userBean = Mockito.mock(UserBean.class);
        Mockito.when(userBean.getUser()).thenReturn(user);
        HttpSession tokenSession = TestUtils.mockHttpSession();
        tokenSession.setAttribute("userBean", userBean);

        AccessContext context = AccessContext.ofSession(tokenSession, "192.0.2.2");

        assertSame(tokenSession, context.session());
        assertSame(user, context.user());
        assertEquals("192.0.2.2", context.ipAddress());
        assertNull(AccessContext.ofSession(null, "192.0.2.2").user());
    }
}
