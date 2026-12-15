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

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.ocpsoft.pretty.PrettyContext;

import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.comments.CommentManager;
import io.goobi.viewer.model.crowdsourcing.CrowdsourcingTools;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.servlets.utils.ServletUtils;
import io.goobi.viewer.solr.access.AccessFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Filters class for redirecting from protected pages that either require a user login or superuser privileges to the login page.
 */
public class LoginFilter implements Filter {

    private static final Logger logger = LogManager.getLogger(LoginFilter.class);

    /**
     * {@inheritDoc}
     *
     * @should redirect anonymous request to admin view behind dot segments
     * @should redirect anonymous request to admin view with jsf resource path parameter
     * @should redirect anonymous pretty request with jsf resource string in segment
     * @should let anonymous request to shared bookmark list pass
     */
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        // Create new personal filter query suffix

        if (httpRequest.getSession(false) != null
                && httpRequest.getSession(false).getAttribute(AccessFilter.SESSION_ATTRIBUTE) == null) {
            try {
                SearchHelper.updateFilterQuerySuffix(httpRequest, IPrivilegeHolder.PRIV_LIST);
            } catch (IndexUnreachableException e) {
                logger.debug("IndexUnreachableException thrown here: {}", e.getMessage());
            } catch (PresentationException e) {
                logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
            } catch (DAOException e) {
                logger.debug("DAOException thrown here: {}", e.getMessage());
            }
        }
        PrettyContext prettyContext = PrettyContext.getCurrentInstance(httpRequest);
        String requestURI = httpRequest.getRequestURI();
        String fullRequestURI = requestURI;
        // Use Pretty URL, if available
        if (prettyContext != null && prettyContext.getRequestURL() != null) {
            requestURI = prettyContext.getRequestURL().toURL();
            fullRequestURI = ServletUtils.getServletPathWithHostAsUrlFromRequest(httpRequest) + prettyContext.getRequestURL().toURL();
        }
        List<String> decisionPaths = getDecisionPaths(httpRequest, prettyContext);
        if (decisionPaths.stream().noneMatch(LoginFilter::isRestrictedUri)) {
            chain.doFilter(request, response); // continue
            return;
        }

        // logger.trace("request uri: {}", requestURI);
        // logger.trace("Checking session ID {} for user object", httpRequest.getSession().getId());
        User user = (User) Optional.ofNullable(httpRequest.getSession(false)).map(s -> s.getAttribute("user")).orElse(null);
        if (user == null) {
            logger.debug("No user found, redirecting to login...");
            ((HttpServletResponse) response).sendRedirect(
                    ServletUtils.getServletPathWithHostAsUrlFromRequest(httpRequest) + "/login/?from=" + URLEncoder.encode(fullRequestURI, "UTF-8"));
        } else if (httpRequest.getRequestURI().contains("/admin") || decisionPaths.stream().anyMatch(p -> p.contains("/admin"))) {
            try {
                if (user.isSuperuser() || user.isHasCmsPrivilege(IPrivilegeHolder.PRIV_CMS_PAGES)
                        || CrowdsourcingTools.isUserOwnsAnyCampaigns(user) || CommentManager.isUserHasAccessToCommentGroups(user)) {
                    chain.doFilter(request, response); // continue
                    return;
                }
                logger.debug("User '{}' not superuser, redirecting to login...", user.getDisplayName());
            } catch (DAOException | IndexUnreachableException | PresentationException e) {
                logger.error(e.getMessage(), e);
            }
            ((HttpServletResponse) response).sendRedirect(
                    ServletUtils.getServletPathWithHostAsUrlFromRequest(httpRequest) + "/login/?from=" + URLEncoder.encode(requestURI, "UTF-8"));
        } else {
            chain.doFilter(request, response); // continue
        }
    }

    /**
     * Returns the normalised paths on which the access decision for the given request is based.
     *
     * <p>The raw request URI cannot be used: the servlet container ignores path parameters (<code>;x</code>) and resolves dot segments
     * (also <code>..;</code> and encoded forms) before it selects the resource, so a raw URI can look harmless while it reaches a restricted
     * view. A request is restricted if any of the returned paths is restricted.
     *
     * <p>The paths are the pretty URL without path parameters, the same with dot segments resolved, and the path the container serves. The
     * served path is left out only when PrettyFaces forwards a matched pretty URL to its view, because the mapping, not the view path, defines
     * the access rule there (e.g. shared bookmark lists use a user backend view).
     *
     * @param request current request
     * @param prettyContext PrettyFaces context of the request; may be null
     * @return list of paths without context path
     * @should strip path parameters from pretty url
     * @should resolve dot segments in pretty url
     * @should include served path for direct requests
     * @should omit served path for pretty forwards
     */
    static List<String> getDecisionPaths(HttpServletRequest request, PrettyContext prettyContext) {
        List<String> ret = new ArrayList<>(3);
        boolean prettyForward = false;
        if (prettyContext != null && prettyContext.getRequestURL() != null) {
            String prettyPath = stripPathParameters(prettyContext.getRequestURL().toURL());
            ret.add(prettyPath);
            ret.add(resolveDotSegments(prettyPath));
            prettyForward = prettyContext.isPrettyRequest() && DispatcherType.FORWARD.equals(request.getDispatcherType());
        }
        if (!prettyForward) {
            ret.add(StringUtils.defaultString(request.getServletPath()) + StringUtils.defaultString(request.getPathInfo()));
        }
        return ret;
    }

    /**
     * Removes path parameters (everything from <code>;</code> to the end of a segment) from every segment of the given path.
     *
     * @param path decoded path
     * @return path without path parameters
     */
    static String stripPathParameters(String path) {
        if (path == null || path.indexOf(';') < 0) {
            return path;
        }
        return Arrays.stream(path.split("/", -1))
                .map(segment -> segment.indexOf(';') >= 0 ? segment.substring(0, segment.indexOf(';')) : segment)
                .collect(Collectors.joining("/"));
    }

    /**
     * Resolves <code>.</code> and <code>..</code> segments of the given path the way the servlet container does.
     *
     * @param path decoded path without path parameters
     * @return path without dot segments
     */
    static String resolveDotSegments(String path) {
        if (path == null) {
            return null;
        }
        String[] segments = path.split("/", -1);
        Deque<String> resolved = new ArrayDeque<>(segments.length);
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            boolean last = i == segments.length - 1;
            if (".".equals(segment) || "..".equals(segment)) {
                if ("..".equals(segment) && resolved.size() > 1) {
                    resolved.removeLast();
                }
                if (last) {
                    // A trailing dot segment leaves a directory path, as "/a/b/.." becomes "/a/"
                    resolved.addLast("");
                }
            } else {
                resolved.addLast(segment);
            }
        }
        return String.join("/", resolved);
    }

    /**
     * Checks whether the given URI requires a logged in user.
     *
     * @param uri request URI to check against restricted path patterns
     * @return true if restricted; false otherwise.
     * @should return true for certain pretty uris
     * @should return true for crowdsourcing uris
     * @should return false for crowdsourcing about page
     * @should return true for admin uris
     * @should return true for user backend uris
     * @should return true for user bookmarks uris
     * @should return false for bookmarks list uri
     * @should return false for bookmarks session uris
     * @should return false for bookmarks share key uris
     * @should return false for bookmarks send list uris
     * @should return false for user account activation uris
     * @should return false for user password reset uris
     * @should return true for campaign uris with any campaign id
     * @should return true for bookmarks exception path not at start
     * @should return true for jsf resource string outside resource prefix
     * @should return false for jsf resource uris
     */
    public static boolean isRestrictedUri(final String uri) {
        if (uri == null) {
            return false;
        }

        String localUri = uri;
        if (localUri.matches("/?viewer/.*")) {
            localUri = localUri.replaceAll("/?viewer/", "/");
        }
        // logger.trace("uri: {}", localUri);
        switch (localUri.trim()) {
            case "/myactivity/":
                return true;
            default:
                // Allow activation URLs
                if (localUri.startsWith("/user/activate/")) {
                    return false;
                }
                // Password reset URLs
                if (localUri.startsWith("/user/resetpw/")) {
                    return false;
                }
                // any URIs starting with /user/ are supposed to be only accessible to logged in users
                if (localUri.startsWith("/user/")) {
                    return true;
                }

                //any URIs leading to campaign annotation/review
                // Any campaign id segment: the id is parsed with Long.parseLong, which also accepts a sign and non-ASCII digits
                if (localUri.matches(".*/campaigns/[^/]+/(review|annotate)/.*")) { //NOSONAR no catastrophic backtracking detected
                    return true;
                }

                //make an exception for session bookmarks search list or share key
                if (localUri.startsWith("/bookmarks/search/") || localUri.startsWith("/bookmarks/session/") || localUri.startsWith("/bookmarks/key/")
                        || localUri.startsWith("/bookmarks/send/")) {
                    return false;
                }
                // Never restrict JSF resource requests — their URLs may contain path segments like
                // "crowdsourcing" that would otherwise match the /crowd guard below.
                if (localUri.startsWith("/jakarta.faces.resource/") || localUri.startsWith("/javax.faces.resource/")) {
                    return false;
                }
                // Regular URLs
                if ((localUri.contains("/crowd") && !(localUri.contains("about")) || localUri.contains("/admin")
                        || localUri.contains("/userBackend"))) {
                    return true;
                }
        }

        return false;
    }
}
