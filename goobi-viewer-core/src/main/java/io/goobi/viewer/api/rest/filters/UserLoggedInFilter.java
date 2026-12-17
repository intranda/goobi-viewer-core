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
package io.goobi.viewer.api.rest.filters;

import java.io.IOException;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.api.rest.bindings.UserLoggedInBinding;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.SecurityManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserToken;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

/**
 * Only allow requests from a session with a logged in Goobi viewer user, or with a valid Bearer token.
 *
 * @author Florian Alpers
 */
@Provider
@UserLoggedInBinding
public class UserLoggedInFilter implements ContainerRequestFilter {

    private static final Logger logger = LogManager.getLogger(UserLoggedInFilter.class);

    /**
     * Key of the OpenAPI security scheme describing the {@code Authorization: Bearer} token accepted here and by {@link AdminLoggedInFilter}. An
     * identifier, not a header name: generated clients and tooling bind to it.
     */
    public static final String SECURITY_SCHEME_BEARER = "bearer";

    @Context
    private HttpServletRequest servletRequest;

    /**
     * @param requestContext the JAX-RS request context
     * @throws IOException if an I/O error occurs
     * @should pass request through when valid bearer token provided
     * @should return 401 with token_expired when expired bearer token provided
     * @should return 401 with invalid_token when unknown bearer token provided
     * @should return 401 when no bearer token and no session
     * @should return 401 when bearer token belongs to inactive user
     * @should return 401 when bearer token belongs to suspended user
     */
    @Override
    public void filter(ContainerRequestContext requestContext) throws IOException {
        try {
            Optional<UserToken> tokenOpt = getUserToken(servletRequest);

            tokenOpt.ifPresentOrElse(token -> {
                if (token.isExpired()) {
                    requestContext.abortWith(Response.status(Response.Status.UNAUTHORIZED)
                            .type(MediaType.APPLICATION_JSON)
                            .entity("{\"status\":\"error\",\"message\":\"token_expired\"}")
                            .build());
                    return;
                }
                User user = token.getUser();
                if (user != null && (!user.isActive() || user.isSuspended())) {
                    requestContext.abortWith(Response.status(Response.Status.UNAUTHORIZED)
                            .type(MediaType.APPLICATION_JSON)
                            .entity("{\"status\":\"error\",\"message\":\"user_inactive\"}")
                            .build());
                    return;
                }
            }, () -> {
                //no token
                if (!isUserLoggedIn(servletRequest)) {
                    //abort: no user
                    requestContext.abortWith(Response.status(Response.Status.UNAUTHORIZED)
                            .entity("You must be logged in to access this resource")
                            .build());
                }
                //user logged in: continue
            });

        } catch (DAOException e) {
            //error reading db: abort
            logger.error("DAO error validating Bearer token", e);
            requestContext.abortWith(Response.status(Response.Status.INTERNAL_SERVER_ERROR).build());
            return;
        }

    }

    public static boolean isUserLoggedIn(HttpServletRequest request) {
        return BeanUtils.getUserFromSession(request.getSession(false)) != null;
    }

    public static Optional<UserToken> getUserToken(HttpServletRequest request) throws DAOException {
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String plaintext = authHeader.substring(7);
            String hash = SecurityManager.hashToken(plaintext);
            return DataManager.getInstance().getDao().getUserTokenByTokenHash(hash);
        }
        return Optional.empty();
    }

    /**
     * @param request the HTTP request containing a potential Bearer token
     * @return a valid (non-expired) UserToken, or empty
     * @throws DAOException if database access fails
     * @should return empty optional for expired token
     * @should return empty optional when no bearer header present
     * @should return token for valid non-expired token
     */
    public static Optional<UserToken> getValidUserToken(HttpServletRequest request) throws DAOException {
        return getUserToken(request).filter(t -> !t.isExpired());
    }

    /**
     * Returns the user of the given request the same way this filter authenticates it: the user of a valid bearer token, otherwise the user
     * of the HTTP session. Resources behind {@link UserLoggedInBinding} must use this instead of the session-scoped {@code UserBean} alone,
     * which knows no bearer-token users.
     *
     * <p>A request that carries a bearer token is judged by the token only: an expired or unknown token, or one of an inactive or suspended
     * user, yields no user, even if the request also has a session.
     *
     * @param request current HTTP request; may be null
     * @return the current user, or an empty optional if there is none
     * @throws DAOException if the token cannot be looked up
     * @should return token user for valid bearer token
     * @should return session user without bearer token
     * @should return empty for inactive token user
     * @should return empty without token and session
     */
    public static Optional<User> getCurrentUser(HttpServletRequest request) throws DAOException {
        if (request == null) {
            return Optional.empty();
        }
        Optional<UserToken> token = getUserToken(request);
        if (token.isPresent()) {
            return token.filter(t -> !t.isExpired())
                    .map(UserToken::getUser)
                    .filter(user -> user.isActive() && !user.isSuspended());
        }
        UserBean userBean = BeanUtils.getUserBeanFromSession(request.getSession(false));
        return Optional.ofNullable(userBean).map(UserBean::getUser);
    }
}
