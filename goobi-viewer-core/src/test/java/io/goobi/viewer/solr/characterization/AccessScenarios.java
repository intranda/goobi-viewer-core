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
package io.goobi.viewer.solr.characterization;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.mockito.Mockito;

import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.user.User;

/**
 * Creates requests and faces contexts for {@link AccessScenario} values and restores the shared state they change.
 */
public final class AccessScenarios {

    private static final String CONFIG_FULL_ACCESS_FOR_LOCALHOST = "accessConditions.fullAccessForLocalhost";

    private static volatile Boolean originalFullAccessForLocalhost;

    private AccessScenarios() {
    }

    /**
     * Creates a request for the given scenario.
     *
     * @param scenario access scenario
     * @return request with the remote address of the scenario and, if the scenario has a user, a session holding that user
     * @throws DAOException if the user cannot be loaded
     */
    public static HttpServletRequest request(AccessScenario scenario) throws DAOException {
        HttpSession session = session(scenario);
        HttpSession created = session != null ? session : newSession(null);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRemoteAddr()).thenReturn(scenario.remoteAddress());
        Mockito.when(request.getSession()).thenReturn(created);
        Mockito.when(request.getSession(false)).thenReturn(session);
        Mockito.when(request.getSession(true)).thenReturn(created);
        return request;
    }

    /**
     * Creates the session of the given scenario.
     *
     * @param scenario access scenario
     * @return session holding the user of the scenario; null if the scenario has no user
     * @throws DAOException if the user cannot be loaded
     */
    static HttpSession session(AccessScenario scenario) throws DAOException {
        if (scenario.userId() == null) {
            return null;
        }
        return newSession(DataManager.getInstance().getDao().getUser(scenario.userId()));
    }

    /**
     * Creates a session that stores its attributes.
     *
     * @param user user to store in the session; none if null
     * @return new session
     */
    static HttpSession newSession(User user) {
        Map<String, Object> attributes = new HashMap<>();
        if (user != null) {
            attributes.put("user", user);
        }
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute(Mockito.anyString())).thenAnswer(inv -> attributes.get(inv.<String> getArgument(0)));
        Mockito.when(session.getAttributeNames()).thenAnswer(inv -> Collections.enumeration(attributes.keySet()));
        Mockito.doAnswer(inv -> attributes.put(inv.getArgument(0), inv.getArgument(1)))
                .when(session)
                .setAttribute(Mockito.anyString(), Mockito.any());
        return session;
    }

    /**
     * Binds a request of the given scenario as the current request of a mocked faces context.
     *
     * @param scenario access scenario
     * @return the bound faces context
     * @throws DAOException if the user cannot be loaded
     */
    public static FacesContext bindFacesContext(AccessScenario scenario) throws DAOException {
        return bind(request(scenario));
    }

    static FacesContext bind(HttpServletRequest request) {
        FacesContext facesContext = TestUtils.mockFacesContext();
        ExternalContext externalContext = facesContext.getExternalContext();
        Mockito.when(externalContext.getRequest()).thenReturn(request);
        return facesContext;
    }

    /**
     * Applies the global configuration of the given scenario.
     *
     * @param scenario access scenario
     */
    public static void applyConfiguration(AccessScenario scenario) {
        if (originalFullAccessForLocalhost == null) {
            originalFullAccessForLocalhost = DataManager.getInstance().getConfiguration().isFullAccessForLocalhost();
        }
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_FULL_ACCESS_FOR_LOCALHOST, scenario.fullAccessForLocalhost());
    }

    /**
     * Clears the license type and IP range caches.
     */
    public static void clearCaches() {
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().getIpRangeCache().invalidate();
    }

    /**
     * Restores the test configuration, clears the license type and IP range caches and releases the faces context.
     */
    public static void reset() {
        if (originalFullAccessForLocalhost != null) {
            DataManager.getInstance().getConfiguration().overrideValue(CONFIG_FULL_ACCESS_FOR_LOCALHOST, originalFullAccessForLocalhost);
        }
        clearCaches();
        FacesContext current = FacesContext.getCurrentInstance();
        if (current != null) {
            current.release();
        }
    }
}
