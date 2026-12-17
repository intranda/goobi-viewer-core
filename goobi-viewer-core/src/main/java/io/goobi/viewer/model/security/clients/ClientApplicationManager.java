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
package io.goobi.viewer.model.security.clients;

import java.time.LocalDateTime;
import java.util.Optional;

import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.clients.ClientApplication.AccessStatus;
import io.goobi.viewer.solr.access.AccessFilter;
import io.goobi.viewer.controller.DateTools;

/**
 * Class managing registration and log-in of {@link ClientApplication}s.
 * 
 * @author Florian Alpers
 */
public class ClientApplicationManager {

    private static final Logger logger = LogManager.getLogger(ClientApplicationManager.class);

    /**
     * Client identifier for the core clientApplication representing all clients.
     */
    public static final String GENERAL_CLIENT_IDENTIFIER = "74b2b989-753f-4eea-a3f9-8fa7243f3966";

    public static final String CLIENT_SESSION_ATTRIBUTE = "registered-client";
    public static final String CLIENT_IDENTIFIER_HEADER = "X-goobi-content-protection";
    public static final String CLIENT_RESPONSE_HEADER = "X-goobi-content-protection-status";

    /**
     * Format of the identifiers sent by the Goobi viewer desktop client: a 64-bit FNV-1a hash in lower-case hex. Up to 16 digits, since it is not
     * guaranteed that the client pads leading zeros.
     */
    private static final Pattern CLIENT_IDENTIFIER_PATTERN = Pattern.compile("[0-9a-f]{1,16}");

    /** Maximum number of registrations awaiting approval; registration requests beyond it are not stored. */
    static final int MAX_PENDING_REGISTRATIONS = 100;

    /** Maximum number of registrations awaiting approval from the same IP address. */
    static final int MAX_PENDING_REGISTRATIONS_PER_IP = 20;

    private final IDAO dao;
    private ClientApplication allClients;

    /**
     * General constructor.
     * 
     * @param dao The database storing the {@link ClientApplication}s
     * @throws DAOException if a database error occurs
     */
    public ClientApplicationManager(IDAO dao) throws DAOException {
        this.dao = dao;
        this.allClients = dao.getClientApplicationByClientId(GENERAL_CLIENT_IDENTIFIER);
    }

    /**
     * Internal use for mocking.
     */
    public ClientApplicationManager() {
        try {
            this.dao = DataManager.getInstance().getDao();
            this.allClients = dao.getClientApplicationByClientId(GENERAL_CLIENT_IDENTIFIER);
        } catch (DAOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * To be called on server startup. If the database contains no {@link ClientApplication} representing all clients, add it to the database
     * 
     * @throws DAOException if a database error occurs
     */
    public void addGeneralClientApplicationToDB() throws DAOException {

        ClientApplication client = dao.getClientApplicationByClientId(GENERAL_CLIENT_IDENTIFIER);
        if (client == null) {
            client = new ClientApplication(GENERAL_CLIENT_IDENTIFIER);
            client.setAccessStatus(AccessStatus.NON_APPLICABLE);
            dao.saveClientApplication(client);
            this.allClients = client;
        }

    }

    /**
     * Get the {@link ClientApplication} representing all clients created in {@link #addGeneralClientApplicationToDB()}.
     *
     * @return the {@link ClientApplication} representing all clients
     */
    public ClientApplication getAllClients() {
        return allClients;
    }

    
    public void setAllClients(ClientApplication allClients) {
        this.allClients = allClients;
    }

    /**
     * Store the given client in the given session to consider it for access condition checks. If the session doesn't contain the client yet, its
     * {@link ClientApplication#getDateLastAccess()} is updated and the client saved to database
     * 
     * @param client the client to register
     * @param session the session to store the client
     * @return true if the client is granted access rights, else false
     * @should drop cached access conditions when the client of the session changes
     */
    public boolean registerClientInSession(ClientApplication client, HttpSession session) {
        if (getClientFromSession(session).isEmpty()) {
            try {
                client.setDateLastAccess(DateTools.now());
                dao.saveClientApplication(client);
            } catch (DAOException e) {
                logger.error("Error updating client in database ", e);
            }
        }
        if (session != null) {
            Object previous = session.getAttribute(CLIENT_SESSION_ATTRIBUTE);
            session.setAttribute(CLIENT_SESSION_ATTRIBUTE, client);
            if (!client.equals(previous)) {
                // The cached access conditions of the session were computed without this client
                AccessFilter.invalidate(session);
            }
        }
        return !client.isRegistrationPendingOrDenied();
    }

    /**
     * Gets the client stored in the given session by {@link #registerClientInSession(ClientApplication, HttpSession)}, if any.
     * 
     * @param session the session possibly containing the client
     * @return An optional containing the client if one exists
     */
    public static Optional<ClientApplication> getClientFromSession(HttpSession session) {
        if (session != null) {
            Object client = session.getAttribute(CLIENT_SESSION_ATTRIBUTE);
            if (client instanceof ClientApplication clientApplication) {
                return Optional.of(clientApplication);
            }
        }
        return Optional.empty();
    }

    /**
     * Gets the client stored in the given request calling {@link #getClientFromSession(HttpSession)} on the requests session, if any.
     *
     * @param request the request from which to get the client. If null, an empty Optional will be returned
     * @return An optional containing the client if one exists
     * @should return empty optional when request is null
     * @should return empty optional when no session exists on the request
     * @should not create a new session when none exists
     */
    public static Optional<ClientApplication> getClientFromRequest(HttpServletRequest request) {
        if (request != null) {
            // Use getSession(false) so we never create a new HTTP session here. Creating a session
            // after the response has been committed (which can happen during JSF render of EL
            // expressions like #{activeDocumentBean.titleBarLabel} that resolve through TocMaker
            // -> AccessConditionUtils -> here) raises IllegalStateException in Tomcat. If no
            // session exists, no client can be stored either, so returning empty is correct.
            return getClientFromSession(request.getSession(false));
        }
        return Optional.empty();
    }

    /**
     * Gets the client with the given {@link ClientApplication#getClientIdentifier()} from the database.
     * 
     * @param clientIdentifier the client identifier string to look up
     * @return An optional containing the client if one matches the identifier
     * @throws DAOException if a database error occurs
     * @should return client with given identifier
     * @should return empty optional for blank identifier
     */
    public Optional<ClientApplication> getClientByClientIdentifier(String clientIdentifier) throws DAOException {
        if (StringUtils.isBlank(clientIdentifier)) {
            return Optional.empty();
        }
        return Optional.ofNullable(dao.getClientApplicationByClientId(clientIdentifier));
    }

    /**
     * Checks whether the given identifier has the format of identifiers sent by the Goobi viewer desktop client.
     *
     * @param clientIdentifier identifier to check
     * @return true if the identifier may be registered as a new client; false otherwise
     * @should return true for lower case hex of up to sixteen digits
     * @should return false for blank identifier
     * @should return false for longer or non hex identifier
     */
    public static boolean isValidClientIdentifier(String clientIdentifier) {
        return clientIdentifier != null && CLIENT_IDENTIFIER_PATTERN.matcher(clientIdentifier).matches();
    }

    /**
     * The the client identifier from a request header.
     * 
     * @param request HTTP servlet request to read the client identifier header from
     * @return The identifier or null if non is in the header
     */
    public static String getClientIdentifier(HttpServletRequest request) {
        return request.getHeader(ClientApplicationManager.CLIENT_IDENTIFIER_HEADER);
    }

    /**
     * Checks whether the given request was made by a client application, either because it carries the client identifier header or because a
     * client is registered in its session. The registration status of the client is not considered.
     *
     * @param request HTTP servlet request to check; may be null
     * @return true if the request was made by a client application; false otherwise
     * @should return false when request is null
     * @should return true when client identifier header is present
     * @should return true when client is registered in session
     * @should return false for regular request
     */
    public static boolean isClientApplicationRequest(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        return StringUtils.isNotBlank(getClientIdentifier(request)) || getClientFromRequest(request).isPresent();
    }

    /**
     * Creates a new {@link ClientApplication} with the given identifier and IP of the given request and store it in the database.
     *
     * <p>Registration is anonymous, so nothing is stored if the identifier does not have the format of {@link #isValidClientIdentifier(String)} or
     * if {@link #MAX_PENDING_REGISTRATIONS} registrations in total or {@link #MAX_PENDING_REGISTRATIONS_PER_IP} from the request's IP already
     * await approval.
     *
     * @param clientIdentifier the identifier transmitted by the client
     * @param request the request made by the client
     * @return An optional containing the newly persisted client; empty if the registration was refused
     * @throws DAOException if a database error occurs
     * @should persist client with valid identifier as requested
     * @should not persist client with invalid identifier
     * @should not persist client when pending registrations reach limit
     * @should not persist client when pending registrations from ip reach limit
     */
    public Optional<ClientApplication> persistNewClient(String clientIdentifier, HttpServletRequest request) throws DAOException {
        if (!isValidClientIdentifier(clientIdentifier)) {
            logger.debug("Client registration refused: invalid client identifier");
            return Optional.empty();
        }
        String ip = NetTools.getIpAddress(request);
        // Count and insert are not atomic; concurrent requests may exceed the limits by a few entries, which is acceptable for a flood guard
        if (dao.getClientApplicationCount(AccessStatus.REQUESTED, null) >= MAX_PENDING_REGISTRATIONS) {
            logger.warn("Client registration refused: {} registrations already await approval", MAX_PENDING_REGISTRATIONS);
            return Optional.empty();
        }
        if (StringUtils.isNotBlank(ip) && dao.getClientApplicationCount(AccessStatus.REQUESTED, ip) >= MAX_PENDING_REGISTRATIONS_PER_IP) {
            logger.warn("Client registration refused: {} registrations from {} already await approval", MAX_PENDING_REGISTRATIONS_PER_IP, ip);
            return Optional.empty();
        }
        ClientApplication client = new ClientApplication(clientIdentifier);
        client.setAccessStatus(AccessStatus.REQUESTED);
        if (StringUtils.isNotBlank(ip)) {
            client.setClientIp(ip);
        }
        if (dao.saveClientApplication(client) != null) {
            return Optional.of(client);
        }

        throw new DAOException("Failed to persist client");
    }

    /**
     * Check if the given client is the client instance representing all clients.
     * 
     * @param client the client application to check
     * @return true if the client does not represent all clients
     */
    public boolean isNotAllClients(ClientApplication client) {
        return Optional.ofNullable(client).map(ClientApplication::getId).map(id -> !getAllClients().getId().equals(id)).orElse(true);
    }

    /**
     * Check if the given client is the client instance representing all clients.
     * 
     * @param client the client application to check
     * @return true if the client represents all clients
     */
    public boolean isAllClients(ClientApplication client) {
        return !isNotAllClients(client);
    }

    /**
     * Loads the "all clients" ClientApplication directly from the database, so it comes with all licenses.
     *
     * @return the {@link ClientApplication} representing all clients, loaded fresh from the database
     */
    public ClientApplication getAllClientsFromDatabase() {
        try {
            return dao.getClientApplicationByClientId(GENERAL_CLIENT_IDENTIFIER);
        } catch (DAOException e) {
            logger.error("Error retrieveing 'all_clients' from database", e);
            return this.allClients;
        }
    }
}
