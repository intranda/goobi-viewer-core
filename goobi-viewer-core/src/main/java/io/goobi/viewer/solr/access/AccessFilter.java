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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Provides the Solr access condition of the calling agent per privilege.
 *
 * <p>The condition is cached per privilege in the HTTP session under {@link #SESSION_ATTRIBUTE}. Without a request
 * the condition of an anonymous external caller applies. If the condition cannot be computed, only open access records are admitted.
 */
public final class AccessFilter {

    private static final Logger logger = LogManager.getLogger(AccessFilter.class);

    /** Condition used whenever the personal condition cannot be computed. */
    /** Name of the HTTP session attribute that holds the access conditions per privilege. */
    public static final String SESSION_ATTRIBUTE = "accessConditionsByPrivilege";

    static final String ANONYMOUS_FALLBACK = " +(" + SolrConstants.ACCESSCONDITION + ":\"" + SolrConstants.OPEN_ACCESS_VALUE + "\")";

    private AccessFilter() {
    }

    /**
     * Returns the access condition of the calling agent for the given privilege as a standalone Solr query.
     *
     * @param request current request; if null, the request of the current thread is used
     * @param privilege privilege to check
     * @return the access condition; empty if the caller is unrestricted (superuser, localhost with full access)
     * @should return anonymous condition without request
     * @should cache condition per privilege
     * @should return empty condition for superuser
     * @should fall back to open access if computation fails with session
     * @should compute condition without session if session is invalidated
     * @should return empty condition for localhost with full access
     */
    public static String condition(HttpServletRequest request, String privilege) {
        HttpServletRequest req = request != null ? request : BeanUtils.getRequest();
        HttpSession session = req != null ? req.getSession(false) : null;
        try {
            return condition(req, session, privilege);
        } catch (IllegalStateException e) {
            // The session was invalidated by a concurrent request (logout), so neither its user nor its cache is available
            logger.debug("Session invalidated while computing the access condition: {}", e.getMessage());
            return computeOrFallback(req, privilege);
        }
    }

    private static String condition(HttpServletRequest req, HttpSession session, String privilege) {
        Map<String, String> cache = session != null ? getCache(session) : null;
        if (cache != null) {
            String cached = cache.get(privilege);
            if (cached != null) {
                return cached;
            }
        }

        try {
            String condition = compute(req, session, privilege);
            if (session != null) {
                if (cache == null) {
                    cache = new ConcurrentHashMap<>();
                    session.setAttribute(SESSION_ATTRIBUTE, cache);
                }
                cache.put(privilege, condition);
            }
            return condition;
        } catch (IndexUnreachableException | DAOException e) {
            logger.error("Failed to compute the access condition, admitting open access records only", e);
        } catch (PresentationException e) {
            logger.error("Failed to compute the access condition, admitting open access records only: {}", e.getMessage());
        }
        return ANONYMOUS_FALLBACK;
    }

    /**
     * Computes the access condition without a session; admits only open access records if the computation fails.
     */
    private static String computeOrFallback(HttpServletRequest req, String privilege) {
        try {
            return compute(req, null, privilege);
        } catch (IndexUnreachableException | DAOException e) {
            logger.error("Failed to compute the access condition, admitting open access records only", e);
        } catch (PresentationException e) {
            logger.error("Failed to compute the access condition, admitting open access records only: {}", e.getMessage());
        }
        return ANONYMOUS_FALLBACK;
    }

    /**
     * Returns one filter query per privilege whose access condition restricts the calling agent.
     *
     * @param request current request; if null, the request of the current thread is used
     * @param privileges privileges to check
     * @return filter queries; empty if the caller is unrestricted for all given privileges
     * @should return no filter query when unrestricted
     */
    public static List<String> filterQueries(HttpServletRequest request, String... privileges) {
        List<String> ret = new ArrayList<>(privileges.length);
        for (String privilege : privileges) {
            String condition = condition(request, privilege);
            if (!condition.isEmpty()) {
                ret.add(condition);
            }
        }
        return ret;
    }

    /**
     * Returns the access condition of an anonymous external caller for the given privilege, regardless of the request of the current thread.
     *
     * @param privilege privilege to check
     * @return the access condition of an anonymous caller
     * @should return anonymous condition
     */
    static String anonymousCondition(String privilege) {
        try {
            return compute(null, null, privilege);
        } catch (IndexUnreachableException | DAOException e) {
            logger.error("Failed to compute the anonymous access condition, admitting open access records only", e);
        } catch (PresentationException e) {
            logger.error("Failed to compute the anonymous access condition, admitting open access records only: {}", e.getMessage());
        }
        return ANONYMOUS_FALLBACK;
    }

    /**
     * Computes the access condition of the calling agent for the given privilege without reading or writing the session cache.
     *
     * @param request current request; if null, the request of the current thread is used
     * @param privilege privilege to check
     * @return the access condition; empty if the caller is unrestricted
     * @throws IndexUnreachableException if the Solr index is unreachable
     * @throws PresentationException if the access condition query cannot be built
     * @throws DAOException if license types cannot be loaded
     */
    public static String compute(HttpServletRequest request, String privilege)
            throws IndexUnreachableException, PresentationException, DAOException {
        HttpServletRequest req = request != null ? request : BeanUtils.getRequest();
        return compute(req, req != null ? req.getSession(false) : null, privilege);
    }

    /**
     * Drops the cached access conditions of all privileges.
     *
     * @param session HTTP session; nothing happens if null
     * @should drop conditions of all privileges
     */
    public static void invalidate(HttpSession session) {
        if (session != null) {
            session.removeAttribute(SESSION_ATTRIBUTE);
        }
    }

    private static String compute(HttpServletRequest req, HttpSession session, String privilege)
            throws IndexUnreachableException, PresentationException, DAOException {
        User user = session != null ? (User) session.getAttribute("user") : null;
        // Without a request there is no remote address; NetTools.getIpAddress(null) would report localhost
        String ipAddress = req != null ? NetTools.getIpAddress(req) : null;
        // Without a session no client can be stored, so the client lookup is skipped
        Optional<ClientApplication> client = session != null ? ClientApplicationManager.getClientFromRequest(req) : Optional.empty();
        return SearchHelper.getPersonalFilterQuerySuffix(DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes(), user,
                ipAddress, client, privilege);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> getCache(HttpSession session) {
        Object attribute = session.getAttribute(SESSION_ATTRIBUTE);
        return attribute instanceof Map ? (Map<String, String>) attribute : null;
    }
}
