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

import java.util.Objects;
import java.util.Optional;

import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Holds on whose behalf a media file is accessed: the session that caches decisions, the user, the client IP address and the client application.
 *
 * @param session HTTP session that caches access decisions; may be null
 * @param user user requesting access; null for anonymous access
 * @param ipAddress client IP address
 * @param client client application requesting access; never null
 */
public record AccessContext(HttpSession session, User user, String ipAddress, Optional<ClientApplication> client) {

    /**
     * Creates a new AccessContext instance; a null client is replaced by an empty optional.
     *
     * @param session HTTP session that caches access decisions; may be null
     * @param user user requesting access; null for anonymous access
     * @param ipAddress client IP address
     * @param client client application requesting access; may be null
     */
    public AccessContext {
        client = Objects.requireNonNullElseGet(client, Optional::empty);
    }

    /**
     * Returns the access context of the given request. No session is created.
     *
     * @param request current request; may be null
     * @return access context with the existing session, the logged in user, the remote address and the client application of the request
     * @should use existing session only
     */
    public static AccessContext of(HttpServletRequest request) {
        HttpSession session = request != null ? request.getSession(false) : null;
        // Without a request, NetTools would log a warning and fall back to the same localhost address
        String ipAddress = request != null ? NetTools.getIpAddress(request) : NetTools.ADDRESS_LOCALHOST_IPV4;
        return new AccessContext(session, AccessConditionUtils.retrieveUserFromContext(session), ipAddress,
                ClientApplicationManager.getClientFromRequest(request));
    }

    /**
     * Returns the access context of a session that is not the session of the current request, e.g. the session a token was issued for.
     *
     * <p>The user is read from the given session itself, not from the CDI context, which would return the user of the current request.
     *
     * @param tokenSession session on whose behalf access is checked; may be null
     * @param ipAddress client IP address
     * @return access context with the user and client application stored in the given session
     * @should read user from given session
     */
    public static AccessContext ofSession(HttpSession tokenSession, String ipAddress) {
        return new AccessContext(tokenSession, tokenSession != null ? BeanUtils.getUserFromSession(tokenSession) : null, ipAddress,
                ClientApplicationManager.getClientFromSession(tokenSession));
    }
}
