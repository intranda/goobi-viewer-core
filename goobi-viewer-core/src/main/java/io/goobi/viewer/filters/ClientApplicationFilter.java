/*
 * This file is part of the Goobi viewer - a content presentation and management application for digitized objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.filters;

import java.io.IOException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * @author Florian Alpers
 */
public class ClientApplicationFilter implements Filter {

    private static final Logger logger = LogManager.getLogger(ClientApplicationFilter.class);

    private final ClientApplicationManager clientManager;

    public ClientApplicationFilter() {
        this.clientManager = getClientManagerFromDataManager();
    }

    public ClientApplicationFilter(ClientApplicationManager clientManager) {
        this.clientManager = clientManager;
    }

    private static ClientApplicationManager getClientManagerFromDataManager() {
        try {
            return DataManager.getInstance().getClientManager();
        } catch (DAOException e) {
            logger.error("Error setting up client application filter. Cannot register and track client applications", e);
            return null;
        }
    }

    /**
     * {@inheritDoc}
     *
     * @should register known client in newly created session
     * @should save client to database only once per session
     * @should not create session for requests without client identifier
     * @should persist unknown client with valid identifier
     * @should ignore invalid client identifier
     */
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        if (clientManager == null) {
            logger.error("No ClientManager available. No client registration possible");
        } else if (request instanceof HttpServletRequest) {
            String clientIdentifier = ClientApplicationManager.getClientIdentifier((HttpServletRequest) request);
            // Values that cannot be a desktop client identifier are neither looked up nor registered
            if (ClientApplicationManager.isValidClientIdentifier(clientIdentifier)) {
                try {
                    ClientApplication client =
                            clientManager.getClientByClientIdentifier(clientIdentifier).orElse(null);
                    if (client != null) {
                        // Deliberately create a session here: a client identifying itself via header expects its access rights to be kept for
                        // subsequent requests. Without a session the registration would be lost and the client would be written to the database
                        // on every single request. Crawlers don't send the client identifier header, so this doesn't create bot sessions.
                        if (clientManager.registerClientInSession(client, ((HttpServletRequest) request).getSession(true))) {
                            logger.trace("Registered client {} in http session", client.getName());
                        } else {
                            logger.trace("Client {} attempts to register but client rights are not granted for this client", client.getName());
                        }
                    } else {
                        logger.debug("Unknown client requests registration. Saving to database");
                        client = clientManager.persistNewClient(clientIdentifier, (HttpServletRequest) request).orElse(null);
                    }
                    if (client != null && response instanceof HttpServletResponse) {
                        ((HttpServletResponse) response).setHeader(ClientApplicationManager.CLIENT_RESPONSE_HEADER,
                                client.getAccessStatus().toString());
                    }
                } catch (DAOException e) {
                    logger.error("Error registering client application for sesseion", e);
                }
            }
        }

        chain.doFilter(request, response);
    }
}
