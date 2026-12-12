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
package io.goobi.viewer.solr.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

class AccessFilterTest extends AbstractTest {

    private static final String RESTRICTED = "restricted";
    private static final String REMOTE_ADDRESS = "203.0.113.7";

    private IDAO dao;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        dao = Mockito.mock(IDAO.class);
        LicenseType restricted = new LicenseType(RESTRICTED);
        Mockito.when(dao.getAllLicenseTypesHydrated()).thenReturn(List.of(restricted));
        DataManager.getInstance().injectDao(dao);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().getIpRangeCache().invalidate();
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().getIpRangeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    /**
     * @see AccessFilter#condition(HttpServletRequest, String)
     * @verifies return anonymous condition without request
     */
    @Test
    void condition_shouldReturnAnonymousConditionWithoutRequest() {
        String condition = AccessFilter.condition(null, IPrivilegeHolder.PRIV_LIST);
        assertFalse(condition.isEmpty());
        assertTrue(condition.contains("ACCESSCONDITION:\"OPENACCESS\""), condition);
        assertFalse(condition.contains(RESTRICTED), condition);
    }

    /**
     * @see AccessFilter#condition(HttpServletRequest, String)
     * @verifies cache condition per privilege
     */
    @Test
    void condition_shouldCacheConditionPerPrivilege() throws Exception {
        HttpSession session = newSession(downloadMetadataUser());
        HttpServletRequest request = newRequest(session);

        String list = AccessFilter.condition(request, IPrivilegeHolder.PRIV_LIST);
        String download = AccessFilter.condition(request, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA);

        assertNotEquals(list, download);
        assertFalse(list.contains(RESTRICTED), list);
        assertTrue(download.contains("ACCESSCONDITION:\"" + RESTRICTED + "\""), download);

        Map<String, String> cache = cache(session);
        assertEquals(list, cache.get(IPrivilegeHolder.PRIV_LIST));
        assertEquals(download, cache.get(IPrivilegeHolder.PRIV_DOWNLOAD_METADATA));

        cache.put(IPrivilegeHolder.PRIV_LIST, "cached");
        assertEquals("cached", AccessFilter.condition(request, IPrivilegeHolder.PRIV_LIST));
    }

    /**
     * @see AccessFilter#condition(HttpServletRequest, String)
     * @verifies return empty condition for superuser
     */
    @Test
    void condition_shouldReturnEmptyConditionForSuperuser() {
        User superuser = Mockito.mock(User.class);
        Mockito.when(superuser.isSuperuser()).thenReturn(true);

        assertEquals("", AccessFilter.condition(newRequest(newSession(superuser)), IPrivilegeHolder.PRIV_LIST));
    }

    /**
     * @see AccessFilter#condition(HttpServletRequest, String)
     * @verifies return empty condition for localhost with full access
     */
    @Test
    void condition_shouldReturnEmptyConditionForLocalhostWithFullAccess() {
        assertTrue(DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());
        HttpServletRequest request = newRequest(newSession(null));
        Mockito.when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        assertEquals("", AccessFilter.condition(request, IPrivilegeHolder.PRIV_LIST));
        assertTrue(AccessFilter.filterQueries(request, IPrivilegeHolder.PRIV_LIST).isEmpty());
    }

    /**
     * @see AccessFilter#condition(HttpServletRequest, String)
     * @verifies fall back to open access if computation fails with session
     */
    @Test
    void condition_shouldFallBackToOpenAccessIfComputationFailsWithSession() throws Exception {
        Mockito.when(dao.getAllLicenseTypesHydrated()).thenThrow(new DAOException("unreachable"));
        HttpSession session = newSession(null);

        assertEquals(" +(ACCESSCONDITION:\"OPENACCESS\")", AccessFilter.condition(newRequest(session), IPrivilegeHolder.PRIV_LIST));
        Map<String, String> cache = cache(session);
        assertTrue(cache == null || !cache.containsKey(IPrivilegeHolder.PRIV_LIST));
    }

    /**
     * @see AccessFilter#condition(HttpServletRequest, String)
     * @verifies compute condition without session if session is invalidated
     */
    @Test
    void condition_shouldComputeConditionWithoutSessionIfSessionIsInvalidated() throws Exception {
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute(Mockito.anyString())).thenThrow(new IllegalStateException("invalidated"));
        Mockito.doThrow(new IllegalStateException("invalidated")).when(session).setAttribute(Mockito.anyString(), Mockito.any());

        String condition = AccessFilter.condition(newRequest(session), IPrivilegeHolder.PRIV_LIST);

        assertEquals(AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST), condition);
        Mockito.verify(session, Mockito.never()).setAttribute(Mockito.anyString(), Mockito.any());
    }

    /**
     * @see AccessFilter#anonymousCondition(String)
     * @verifies return anonymous condition
     */
    @Test
    void anonymousCondition_shouldReturnAnonymousCondition() {
        String condition = AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST);
        assertTrue(condition.contains("ACCESSCONDITION:\"OPENACCESS\""), condition);
        assertFalse(condition.contains(RESTRICTED), condition);
        assertEquals(AccessFilter.condition(null, IPrivilegeHolder.PRIV_LIST), condition);
    }

    /**
     * @see AccessFilter#invalidate(HttpSession)
     * @verifies drop conditions of all privileges
     */
    @Test
    void invalidate_shouldDropConditionsOfAllPrivileges() {
        HttpSession session = newSession(null);
        HttpServletRequest request = newRequest(session);
        AccessFilter.condition(request, IPrivilegeHolder.PRIV_LIST);
        AccessFilter.condition(request, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA);

        AccessFilter.invalidate(session);

        assertNull(cache(session));
    }

    /**
     * @see SearchHelper#updateFilterQuerySuffix(HttpServletRequest, String)
     * @verifies recompute cached conditions of all privileges after user change
     */
    @Test
    void updateFilterQuerySuffix_shouldRecomputeCachedConditionsOfAllPrivilegesAfterUserChange() throws Exception {
        HttpSession session = newSession(null);
        HttpServletRequest request = newRequest(session);
        AccessFilter.condition(request, IPrivilegeHolder.PRIV_LIST);
        String anonymousDownload = AccessFilter.condition(request, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA);
        assertFalse(anonymousDownload.contains(RESTRICTED), anonymousDownload);

        session.setAttribute("user", downloadMetadataUser());
        SearchHelper.updateFilterQuerySuffix(request, IPrivilegeHolder.PRIV_LIST);

        String download = AccessFilter.condition(request, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA);
        assertTrue(download.contains("ACCESSCONDITION:\"" + RESTRICTED + "\""), download);
    }

    /**
     * @see AccessFilter#filterQueries(HttpServletRequest, String...)
     * @verifies return no filter query when unrestricted
     */
    @Test
    void filterQueries_shouldReturnNoFilterQueryWhenUnrestricted() {
        User superuser = Mockito.mock(User.class);
        Mockito.when(superuser.isSuperuser()).thenReturn(true);
        HttpServletRequest request = newRequest(newSession(superuser));

        assertTrue(AccessFilter.filterQueries(request, IPrivilegeHolder.PRIV_LIST, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA).isEmpty());
    }

    /**
     * Creates a user who holds a licence for {@link #RESTRICTED} granting only {@link IPrivilegeHolder#PRIV_DOWNLOAD_METADATA}.
     */
    private static User downloadMetadataUser() throws Exception {
        User user = Mockito.mock(User.class);
        Mockito.when(user.canSatisfyAllAccessConditions(Mockito.anySet(), Mockito.anyString(), Mockito.any()))
                .thenAnswer(inv -> {
                    Set<String> conditions = inv.getArgument(0);
                    String privilege = inv.getArgument(1);
                    return IPrivilegeHolder.PRIV_DOWNLOAD_METADATA.equals(privilege) && conditions.equals(Set.of(RESTRICTED))
                            ? AccessPermission.granted() : AccessPermission.denied();
                });
        return user;
    }

    private static HttpServletRequest newRequest(HttpSession session) {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRemoteAddr()).thenReturn(REMOTE_ADDRESS);
        Mockito.when(request.getSession(false)).thenReturn(session);
        Mockito.when(request.getSession()).thenReturn(session);
        return request;
    }

    private static HttpSession newSession(User user) {
        Map<String, Object> attributes = new HashMap<>();
        if (user != null) {
            attributes.put("user", user);
        }
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute(Mockito.anyString())).thenAnswer(inv -> attributes.get(inv.<String> getArgument(0)));
        Mockito.doAnswer(inv -> attributes.put(inv.getArgument(0), inv.getArgument(1)))
                .when(session)
                .setAttribute(Mockito.anyString(), Mockito.any());
        Mockito.doAnswer(inv -> attributes.remove(inv.<String> getArgument(0)))
                .when(session)
                .removeAttribute(Mockito.anyString());
        return session;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> cache(HttpSession session) {
        return (Map<String, String>) session.getAttribute(SearchHelper.PARAM_NAME_FILTER_QUERY_SUFFIX);
    }
}
