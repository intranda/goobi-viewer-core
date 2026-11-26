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
package io.goobi.viewer.filters;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import com.ocpsoft.pretty.PrettyContext;
import com.ocpsoft.pretty.faces.url.URL;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Execution(ExecutionMode.CONCURRENT)
class LoginFilterTest {

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return true for certain pretty uris
     */
    @Test
    void isRestrictedUri_shouldReturnTrueForCertainPrettyUris() throws Exception {
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/myactivity/"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/user/annotations/"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/user/searches/"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/user/bookmarks/show"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/viewer/user/bookmarks/show"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return true for crowdsourcing uris
     */
    @Test
    void isRestrictedUri_shouldReturnTrueForCrowdsourcingUris() throws Exception {
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/crowdMyAss/"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return false for crowdsourcing about page
     */
    @Test
    void isRestrictedUri_shouldReturnFalseForCrowdsourcingAboutPage() throws Exception {
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/crowdsourcing/about.xhtml"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return true for admin uris
     */
    @Test
    void isRestrictedUri_shouldReturnTrueForAdminUris() throws Exception {
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/adminMyAss.xhtml"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return true for user backend uris
     */
    @Test
    void isRestrictedUri_shouldReturnTrueForUserBackendUris() throws Exception {
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/userBackendSlap.xhtml"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return true for user bookmarks uris
     */
    @Test
    void isRestrictedUri_shouldReturnTrueForUserBookmarksUris() throws Exception {
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/viewer/user/bookmarks/etc"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return false for bookmarks list uri
     */
    @Test
    void isRestrictedUri_shouldReturnFalseForBookmarksListUri() throws Exception {
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/bookmarks"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return false for bookmarks session uris
     */
    @Test
    void isRestrictedUri_shouldReturnFalseForBookmarksSessionUris() throws Exception {
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/bookmarks/session/foo"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return false for bookmarks share key uris
     */
    @Test
    void isRestrictedUri_shouldReturnFalseForBookmarksShareKeyUris() throws Exception {
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/bookmarks/key/somesharekey/"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return false for bookmarks send list uris
     */
    @Test
    void isRestrictedUri_shouldReturnFalseForBookmarksSendListUris() throws Exception {
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/bookmarks/send/"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return false for user account activation uris
     */
    @Test
    void isRestrictedUri_shouldReturnFalseForUserAccountActivationUris() throws Exception {
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/user/activate/foo@bar.com/abcde/"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return false for user password reset uris
     */
    @Test
    void isRestrictedUri_shouldReturnFalseForUserPasswordResetUris() throws Exception {
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/user/resetpw/foo@bar.com/abcde/"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return true for campaign uris with any campaign id
     */
    @Test
    void isRestrictedUri_shouldReturnTrueForCampaignUrisWithAnyCampaignId() throws Exception {
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/campaigns/1000/annotate/PPN123/"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/campaigns/+1000/annotate/PPN123/"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/campaigns/\u0661\u0660\u0660\u0660/annotate/PPN123/"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/campaigns/\uFF11\uFF10\uFF10\uFF10/review/PPN123/"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return true for bookmarks exception path not at start
     */
    @Test
    void isRestrictedUri_shouldReturnTrueForBookmarksExceptionPathNotAtStart() throws Exception {
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/admin/bookmarks/key/foo/"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/resources/admin/views/bookmarks/session/adminClients.xhtml"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return true for jsf resource string outside resource prefix
     */
    @Test
    void isRestrictedUri_shouldReturnTrueForJsfResourceStringOutsideResourcePrefix() throws Exception {
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/admin/themes/edit/jakarta.faces.resource/"));
        Assertions.assertTrue(LoginFilter.isRestrictedUri("/resources/admin/views/adminClients.xhtml;jakarta.faces.resource"));
    }

    /**
     * @see LoginFilter#isRestrictedUri(String)
     * @verifies return false for jsf resource uris
     */
    @Test
    void isRestrictedUri_shouldReturnFalseForJsfResourceUris() throws Exception {
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/jakarta.faces.resource/crowdsourcing/annotate.js.xhtml"));
        Assertions.assertFalse(LoginFilter.isRestrictedUri("/viewer/javax.faces.resource/admin.css.xhtml"));
    }

    /**
     * @see LoginFilter#getDecisionPaths(HttpServletRequest,PrettyContext)
     * @verifies strip path parameters from pretty url
     */
    @Test
    void getDecisionPaths_shouldStripPathParametersFromPrettyUrl() throws Exception {
        HttpServletRequest request = mockRequest("/admin/themes/edit/x.xhtml", DispatcherType.FORWARD);
        List<String> result = LoginFilter.getDecisionPaths(request, mockPrettyContext("/admin/themes/edit/x;jakarta.faces.resource/", true));
        Assertions.assertTrue(result.contains("/admin/themes/edit/x/"));
    }

    /**
     * @see LoginFilter#getDecisionPaths(HttpServletRequest,PrettyContext)
     * @verifies resolve dot segments in pretty url
     */
    @Test
    void getDecisionPaths_shouldResolveDotSegmentsInPrettyUrl() throws Exception {
        HttpServletRequest request = mockRequest("/resources/admin/views/adminClients.xhtml", DispatcherType.REQUEST);
        List<String> result = LoginFilter.getDecisionPaths(request,
                mockPrettyContext("/bookmarks/key/..;/..;/resources/admin/views/adminClients.xhtml", false));
        Assertions.assertTrue(result.contains("/resources/admin/views/adminClients.xhtml"));
        Assertions.assertTrue(result.contains("/bookmarks/key/../../resources/admin/views/adminClients.xhtml"));
    }

    /**
     * @see LoginFilter#getDecisionPaths(HttpServletRequest,PrettyContext)
     * @verifies include served path for direct requests
     */
    @Test
    void getDecisionPaths_shouldIncludeServedPathForDirectRequests() throws Exception {
        HttpServletRequest request = mockRequest("/resources/admin/views/adminClients.xhtml", DispatcherType.REQUEST);
        List<String> result = LoginFilter.getDecisionPaths(request, mockPrettyContext("/bookmarks/key/%2e%2e/x.xhtml", false));
        Assertions.assertTrue(result.contains("/resources/admin/views/adminClients.xhtml"));
        Assertions.assertEquals(List.of("/resources/admin/views/adminClients.xhtml"), LoginFilter.getDecisionPaths(request, null));
    }

    /**
     * @see LoginFilter#getDecisionPaths(HttpServletRequest,PrettyContext)
     * @verifies omit served path for pretty forwards
     */
    @Test
    void getDecisionPaths_shouldOmitServedPathForPrettyForwards() throws Exception {
        HttpServletRequest request = mockRequest("/userBackendViewBookmarkList.xhtml", DispatcherType.FORWARD);
        List<String> result = LoginFilter.getDecisionPaths(request, mockPrettyContext("/bookmarks/key/abc/", true));
        Assertions.assertFalse(result.contains("/userBackendViewBookmarkList.xhtml"));
        Assertions.assertTrue(result.stream().noneMatch(LoginFilter::isRestrictedUri));
    }

    /**
     * @see LoginFilter#doFilter(jakarta.servlet.ServletRequest,jakarta.servlet.ServletResponse,FilterChain)
     * @verifies redirect anonymous request to admin view behind dot segments
     */
    @Test
    void doFilter_shouldRedirectAnonymousRequestToAdminViewBehindDotSegments() throws Exception {
        assertRedirected("/bookmarks/key/..;/..;/resources/admin/views/adminClients.xhtml", "/resources/admin/views/adminClients.xhtml",
                DispatcherType.REQUEST, false);
        assertRedirected("/user/activate/../../resources/admin/views/adminClients.xhtml", "/resources/admin/views/adminClients.xhtml",
                DispatcherType.REQUEST, false);
    }

    /**
     * @see LoginFilter#doFilter(jakarta.servlet.ServletRequest,jakarta.servlet.ServletResponse,FilterChain)
     * @verifies redirect anonymous request to admin view with jsf resource path parameter
     */
    @Test
    void doFilter_shouldRedirectAnonymousRequestToAdminViewWithJsfResourcePathParameter() throws Exception {
        assertRedirected("/resources/admin/views/adminClients.xhtml;jakarta.faces.resource", "/resources/admin/views/adminClients.xhtml",
                DispatcherType.REQUEST, false);
    }

    /**
     * @see LoginFilter#doFilter(jakarta.servlet.ServletRequest,jakarta.servlet.ServletResponse,FilterChain)
     * @verifies redirect anonymous pretty request with jsf resource string in segment
     */
    @Test
    void doFilter_shouldRedirectAnonymousPrettyRequestWithJsfResourceStringInSegment() throws Exception {
        assertRedirected("/admin/themes/edit/x;x=jakarta.faces.resource/", "/resources/admin/views/adminThemesEdit.xhtml", DispatcherType.FORWARD,
                true);
        assertRedirected("/admin/themes/edit/jakarta.faces.resource/", "/resources/admin/views/adminThemesEdit.xhtml", DispatcherType.FORWARD,
                true);
    }

    /**
     * @see LoginFilter#doFilter(jakarta.servlet.ServletRequest,jakarta.servlet.ServletResponse,FilterChain)
     * @verifies let anonymous request to shared bookmark list pass
     */
    @Test
    void doFilter_shouldLetAnonymousRequestToSharedBookmarkListPass() throws Exception {
        HttpServletRequest request = mockRequest("/userBackendViewBookmarkList.xhtml", DispatcherType.FORWARD);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        FilterChain chain = Mockito.mock(FilterChain.class);
        PrettyContext prettyContext = mockPrettyContext("/bookmarks/key/abc/", true);
        try (MockedStatic<PrettyContext> pc = Mockito.mockStatic(PrettyContext.class)) {
            pc.when(() -> PrettyContext.getCurrentInstance(Mockito.any(HttpServletRequest.class))).thenReturn(prettyContext);
            new LoginFilter().doFilter(request, response, chain);
        }
        Mockito.verify(chain).doFilter(request, response);
        Mockito.verify(response, Mockito.never()).sendRedirect(Mockito.anyString());
    }

    private static void assertRedirected(String prettyUrl, String servletPath, DispatcherType dispatcherType, boolean prettyRequest)
            throws Exception {
        HttpServletRequest request = mockRequest(servletPath, dispatcherType);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        FilterChain chain = Mockito.mock(FilterChain.class);
        PrettyContext prettyContext = mockPrettyContext(prettyUrl, prettyRequest);
        try (MockedStatic<PrettyContext> pc = Mockito.mockStatic(PrettyContext.class)) {
            pc.when(() -> PrettyContext.getCurrentInstance(Mockito.any(HttpServletRequest.class))).thenReturn(prettyContext);
            new LoginFilter().doFilter(request, response, chain);
        }
        Mockito.verify(chain, Mockito.never()).doFilter(request, response);
        Mockito.verify(response).sendRedirect(Mockito.contains("/login/"));
    }

    private static HttpServletRequest mockRequest(String servletPath, DispatcherType dispatcherType) {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURI()).thenReturn("/viewer" + servletPath);
        Mockito.when(request.getServletPath()).thenReturn(servletPath);
        Mockito.when(request.getDispatcherType()).thenReturn(dispatcherType);
        Mockito.when(request.getScheme()).thenReturn("http");
        Mockito.when(request.getServerName()).thenReturn("localhost");
        Mockito.when(request.getServerPort()).thenReturn(8080);
        Mockito.when(request.getContextPath()).thenReturn("/viewer");
        return request;
    }

    private static PrettyContext mockPrettyContext(String url, boolean prettyRequest) {
        PrettyContext prettyContext = Mockito.mock(PrettyContext.class);
        Mockito.when(prettyContext.getRequestURL()).thenReturn(new URL(url));
        Mockito.when(prettyContext.isPrettyRequest()).thenReturn(prettyRequest);
        return prettyContext;
    }
}
