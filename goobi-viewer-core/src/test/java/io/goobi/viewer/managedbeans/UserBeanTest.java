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

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.authentication.AuthenticationProviderException;
import io.goobi.viewer.model.security.authentication.IAuthenticationProvider;
import io.goobi.viewer.model.security.authentication.LoginResult;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * @author Florian Alpers
 *
 */
class UserBeanTest extends AbstractDatabaseEnabledTest {

    UserBean bean = new UserBean();

    String userActive_nickname = "nick 1";
    String userActive_email = "1@users.org";
    String userActive_pwHash = "abcdef1";

    String userSuspended_nickname = "nick 3";
    String userSuspended_email = "3@users.org";
    String userSuspended_pwHash = "abcdef3";

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();

        bean.setAuthenticationProvider(new IAuthenticationProvider() {

            private User user = null;

            @Override
            public
                    void logout() throws AuthenticationProviderException {
                //
            }

            @Override
            public CompletableFuture<LoginResult> login(String loginName, String password) throws AuthenticationProviderException {
                LoginResult result;
                try {
                    user = DataManager.getInstance().getDao().getUserByEmail(loginName);
                    if (user != null && user.getPasswordHash().equals(password)) {
                        result = new LoginResult(null, null, Optional.ofNullable(user), false);
                    } else {
                        result = new LoginResult(null, null, Optional.empty(), true);
                    }
                } catch (DAOException e) {
                    throw new AuthenticationProviderException(e);
                }
                return CompletableFuture.completedFuture(result);
            }

            @Override
            public String getType() {
                return "test";
            }

            @Override
            public String getName() {
                return "test";
            }

            @Override
            public boolean allowsPasswordChange() {
                return false;
            }

            @Override
            public boolean allowsNicknameChange() {
                return true;
            }

            @Override
            public boolean allowsEmailChange() {
                return false;
            }

            @Override
            public List<String> getAddUserToGroups() {
                return Collections.emptyList();
            }

            @Override
            public
                    void setAddUserToGroups(List<String> addUserToGroups) {
                //
            }

            @Override
            public String getRedirectUrl() {
                return null;
            }

            @Override
            public
                    void setRedirectUrl(String redirectUrl) {
                //
            }
        });
    }

    /**
     * @verifies set active non suspended user after successful login
     * @see UserBean#login
     */
    @Test
    void login_shouldSetActiveNonSuspendedUserAfterSuccessfulLogin() throws IllegalStateException, AuthenticationProviderException, InterruptedException, ExecutionException {
        bean.setEmail(userActive_email);
        bean.setPassword(userActive_pwHash);
        Assertions.assertNull(bean.getUser());
        bean.login();
        Assertions.assertNotNull(bean.getUser());
        Assertions.assertTrue(bean.getUser().isActive());
        Assertions.assertFalse(bean.getUser().isSuspended());
    }

    /**
     * @verifies return null user when password is wrong
     * @see UserBean#login()
     */
    @Test
    void login_shouldReturnNullUserWhenPasswordIsWrong() throws IllegalStateException, AuthenticationProviderException, InterruptedException, ExecutionException {
        bean.setEmail(userActive_email);
        bean.setPassword(userSuspended_pwHash);
        Assertions.assertNull(bean.getUser());
        bean.login();
        Assertions.assertNull(bean.getUser());
    }

    /**
     * @verifies return null user when email is unknown
     * @see UserBean#login()
     */
    @Test
    void login_shouldReturnNullUserWhenEmailIsUnknown() throws IllegalStateException, AuthenticationProviderException, InterruptedException, ExecutionException {
        bean.setEmail(userActive_email + "test");
        bean.setPassword(userActive_pwHash);
        Assertions.assertNull(bean.getUser());
        bean.login();
        Assertions.assertNull(bean.getUser());
    }

    /**
     * @verifies return null user when account is suspended
     * @see UserBean#login()
     */
    @Test
    void login_shouldReturnNullUserWhenAccountIsSuspended() throws IllegalStateException, AuthenticationProviderException, InterruptedException, ExecutionException {
        
        bean.setEmail(userSuspended_email);
        bean.setPassword(userSuspended_pwHash);
        Assertions.assertNull(bean.getUser());
        bean.login();
        Assertions.assertNull(bean.getUser());
        //        Assertions.assertTrue(bean.getUser().isActive());
        //        Assertions.assertTrue(bean.getUser().isSuspended());
    }

    /**
     * @see UserBean#completeLogin(IAuthenticationProvider,
     *          LoginResult)
     * @verifies rotate session id after successful login
     */
    @Test
    void completeLogin_shouldRotateSessionIdAfterSuccessfulLogin()
            throws Exception {
        HttpSession mockSession =
                Mockito.mock(HttpSession.class);
        Mockito.when(mockSession.getId()).thenReturn("old-id");
        HttpServletRequest mockRequest =
                Mockito.mock(HttpServletRequest.class);
        Mockito.when(mockRequest.getSession(false))
                .thenReturn(mockSession);
        Mockito.when(mockRequest.changeSessionId())
                .thenReturn("new-id");
        HttpServletResponse mockResponse =
                Mockito.mock(HttpServletResponse.class);

        User user = DataManager.getInstance().getDao()
                .getUserByEmail(userActive_email);
        Assertions.assertNotNull(user);

        LoginResult result = new LoginResult(
                mockRequest, mockResponse,
                Optional.of(user), false);

        IAuthenticationProvider provider =
                bean.getAuthenticationProvider();
        bean.setAuthenticationProvider(new IAuthenticationProvider() {

            @Override
            public void logout()
                    throws AuthenticationProviderException {
            }

            @Override
            public CompletableFuture<LoginResult> login(
                    String loginName, String password)
                    throws AuthenticationProviderException {
                return CompletableFuture.completedFuture(result);
            }

            @Override
            public String getType() {
                return "test";
            }

            @Override
            public String getName() {
                return "test";
            }

            @Override
            public boolean allowsPasswordChange() {
                return false;
            }

            @Override
            public boolean allowsNicknameChange() {
                return false;
            }

            @Override
            public boolean allowsEmailChange() {
                return false;
            }

            @Override
            public List<String> getAddUserToGroups() {
                return Collections.emptyList();
            }

            @Override
            public void setAddUserToGroups(
                    List<String> addUserToGroups) {
            }

            @Override
            public String getRedirectUrl() {
                return null;
            }

            @Override
            public void setRedirectUrl(String redirectUrl) {
            }
        });

        bean.setEmail(userActive_email);
        bean.setPassword(userActive_pwHash);
        bean.login();

        Mockito.verify(mockRequest).changeSessionId();
    }

    /**
     * @see UserBean#completeLogin(IAuthenticationProvider, LoginResult)
     * @verifies not log session ids
     */
    @Test
    void completeLogin_shouldNotLogSessionIds() throws Exception {
        HttpSession mockSession = Mockito.mock(HttpSession.class);
        Mockito.when(mockSession.getId()).thenReturn("gvc89-old-session-id");
        HttpServletRequest mockRequest = Mockito.mock(HttpServletRequest.class);
        Mockito.when(mockRequest.getSession(false)).thenReturn(mockSession);
        Mockito.when(mockRequest.changeSessionId()).thenReturn("gvc89-new-session-id");

        User user = DataManager.getInstance().getDao().getUserByEmail(userActive_email);
        Assertions.assertNotNull(user);
        LoginResult result = new LoginResult(mockRequest, Mockito.mock(HttpServletResponse.class), Optional.of(user), false);

        IAuthenticationProvider provider = Mockito.mock(IAuthenticationProvider.class);
        Mockito.when(provider.getType()).thenReturn("test");
        Mockito.when(provider.getName()).thenReturn("test");
        Mockito.when(provider.getAddUserToGroups()).thenReturn(Collections.emptyList());
        Mockito.when(provider.login(Mockito.any(), Mockito.any())).thenReturn(CompletableFuture.completedFuture(result));
        bean.setAuthenticationProvider(provider);
        bean.setEmail(userActive_email);
        bean.setPassword(userActive_pwHash);

        String log = TestUtils.captureLog(UserBean.class, bean::login);

        Mockito.verify(mockRequest).changeSessionId();
        Assertions.assertTrue(log.contains("Session id rotated after login"), log);
        Assertions.assertFalse(log.contains("gvc89-old-session-id"), log);
        Assertions.assertFalse(log.contains("gvc89-new-session-id"), log);
    }

    /**
     * @see UserBean#setOrigin(String)
     * @verifies accept valid origin
     */
    @Test
    void setOrigin_shouldAcceptValidOrigin() {
        UserBean ub = new UserBean();
        ub.setOrigin("https://client.example.org:8443");
        Assertions.assertEquals("https://client.example.org:8443", ub.getOrigin());
        Assertions.assertTrue(ub.isCloseTabAfterLogin());
    }

    /**
     * @see UserBean#setOrigin(String)
     * @verifies reject origin with quotes or markup
     */
    @Test
    void setOrigin_shouldRejectOriginWithQuotesOrMarkup() {
        UserBean ub = new UserBean();
        for (String origin : List.of("x');alert(1);//", "https://a.org'</script>", "https://a.org\"", "javascript:alert(1)")) {
            ub.setOrigin("https://client.example.org");
            ub.setOrigin(origin);
            Assertions.assertNull(ub.getOrigin(), origin);
            Assertions.assertFalse(ub.isCloseTabAfterLogin(), origin);
        }
    }

    /**
     * @see UserBean#setOrigin(String)
     * @verifies reject origin with path
     */
    @Test
    void setOrigin_shouldRejectOriginWithPath() {
        UserBean ub = new UserBean();
        ub.setOrigin("https://client.example.org/path");
        Assertions.assertNull(ub.getOrigin());
    }

    /**
     * @see UserBean#consumeOrigin()
     * @verifies return origin and clear it
     */
    @Test
    void consumeOrigin_shouldReturnOriginAndClearIt() {
        UserBean ub = new UserBean();
        ub.setOrigin("http://localhost:8080");
        Assertions.assertEquals("http://localhost:8080", ub.consumeOrigin());
        Assertions.assertNull(ub.getOrigin());
        Assertions.assertNull(ub.consumeOrigin());
    }
}
