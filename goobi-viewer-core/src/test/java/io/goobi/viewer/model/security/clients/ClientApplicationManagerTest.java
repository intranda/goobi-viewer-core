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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;

import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.clients.ClientApplication.AccessStatus;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Unit tests for {@link ClientApplicationManager}, with the DAO mocked where needed. The cases for
 * {@link ClientApplicationManager#getClientFromRequest} pin down its contract
 * after the switch from {@code request.getSession()} to {@code request.getSession(false)} that
 * prevents IllegalStateException when called during a committed JSF response.
 */
class ClientApplicationManagerTest {

    /**
     * @see ClientApplicationManager#getClientFromRequest(HttpServletRequest)
     * @verifies return empty optional when request is null
     */
    @Test
    void getClientFromRequest_shouldReturnEmptyOptionalWhenRequestIsNull() {
        // Null-guard contract: passing null returns empty without touching anything else
        Optional<ClientApplication> result = ClientApplicationManager.getClientFromRequest(null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see ClientApplicationManager#getClientFromRequest(HttpServletRequest)
     * @verifies return empty optional when no session exists on the request
     */
    @Test
    void getClientFromRequest_shouldReturnEmptyOptionalWhenNoSessionExistsOnTheRequest() {
        // Request without a session must yield an empty Optional (no client can be stored)
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        when(request.getSession(false)).thenReturn(null);

        Optional<ClientApplication> result = ClientApplicationManager.getClientFromRequest(request);

        assertTrue(result.isEmpty());
    }

    /**
     * @see ClientApplicationManager#getClientFromRequest(HttpServletRequest)
     * @verifies not create a new session when none exists
     */
    @Test
    void getClientFromRequest_shouldNotCreateANewSessionWhenNoneExists() {
        // The fix's central guarantee: getSession(false), never getSession() / getSession(true).
        // Creating a session after the response has been committed (JSF render path:
        // ActiveDocumentBean.getTitleBarLabel -> getToc -> TocMaker.buildToc ->
        // AccessConditionUtils -> ClientApplicationManager.getClientFromRequest) raises
        // IllegalStateException in Tomcat. Verify that no creating overload is ever called.
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        when(request.getSession(false)).thenReturn(null);

        ClientApplicationManager.getClientFromRequest(request);

        verify(request).getSession(false);
        verify(request, never()).getSession();
        verify(request, never()).getSession(true);
    }

    /**
     * @see ClientApplicationManager#getClientFromRequest(HttpServletRequest)
     * @verifies return stored client when present in the session
     */
    @Test
    void getClientFromRequest_shouldReturnStoredClientWhenPresentInTheSession() {
        // Happy path: session exists and contains a registered client -> return it
        HttpSession session = Mockito.mock(HttpSession.class);
        ClientApplication stored = new ClientApplication("test-client-id");
        when(session.getAttribute(ClientApplicationManager.CLIENT_SESSION_ATTRIBUTE)).thenReturn(stored);

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        when(request.getSession(false)).thenReturn(session);

        Optional<ClientApplication> result = ClientApplicationManager.getClientFromRequest(request);

        assertTrue(result.isPresent());
        assertSame(stored, result.get());
    }
    /**
     * @see ClientApplicationManager#isClientApplicationRequest(HttpServletRequest)
     * @verifies return false when request is null
     */
    @Test
    void isClientApplicationRequest_shouldReturnFalseWhenRequestIsNull() {
        assertFalse(ClientApplicationManager.isClientApplicationRequest(null));
    }

    /**
     * @see ClientApplicationManager#isClientApplicationRequest(HttpServletRequest)
     * @verifies return true when client identifier header is present
     */
    @Test
    void isClientApplicationRequest_shouldReturnTrueWhenClientIdentifierHeaderIsPresent() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        when(request.getHeader(ClientApplicationManager.CLIENT_IDENTIFIER_HEADER)).thenReturn("test-client-id");

        assertTrue(ClientApplicationManager.isClientApplicationRequest(request));
    }

    /**
     * @see ClientApplicationManager#isClientApplicationRequest(HttpServletRequest)
     * @verifies return true when client is registered in session
     */
    @Test
    void isClientApplicationRequest_shouldReturnTrueWhenClientIsRegisteredInSession() {
        HttpSession session = Mockito.mock(HttpSession.class);
        when(session.getAttribute(ClientApplicationManager.CLIENT_SESSION_ATTRIBUTE)).thenReturn(new ClientApplication("test-client-id"));
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        when(request.getSession(false)).thenReturn(session);

        assertTrue(ClientApplicationManager.isClientApplicationRequest(request));
    }

    /**
     * @see ClientApplicationManager#isClientApplicationRequest(HttpServletRequest)
     * @verifies return false for regular request
     */
    @Test
    void isClientApplicationRequest_shouldReturnFalseForRegularRequest() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        when(request.getSession(false)).thenReturn(Mockito.mock(HttpSession.class));

        assertFalse(ClientApplicationManager.isClientApplicationRequest(request));
    }

    /**
     * @see ClientApplicationManager#isValidClientIdentifier(String)
     * @verifies return true for lower case hex of up to sixteen digits
     */
    @Test
    void isValidClientIdentifier_shouldReturnTrueForLowerCaseHexOfUpToSixteenDigits() {
        assertTrue(ClientApplicationManager.isValidClientIdentifier("544e5273574c37fc"));
        assertTrue(ClientApplicationManager.isValidClientIdentifier("4e5273574c37fc"));
        assertTrue(ClientApplicationManager.isValidClientIdentifier("0"));
    }

    /**
     * @see ClientApplicationManager#isValidClientIdentifier(String)
     * @verifies return false for blank identifier
     */
    @Test
    void isValidClientIdentifier_shouldReturnFalseForBlankIdentifier() {
        assertFalse(ClientApplicationManager.isValidClientIdentifier(null));
        assertFalse(ClientApplicationManager.isValidClientIdentifier(""));
        assertFalse(ClientApplicationManager.isValidClientIdentifier(" "));
    }

    /**
     * @see ClientApplicationManager#isValidClientIdentifier(String)
     * @verifies return false for longer or non hex identifier
     */
    @Test
    void isValidClientIdentifier_shouldReturnFalseForLongerOrNonHexIdentifier() {
        assertFalse(ClientApplicationManager.isValidClientIdentifier("544e5273574c37fc0"));
        assertFalse(ClientApplicationManager.isValidClientIdentifier("544E5273574C37FC"));
        assertFalse(ClientApplicationManager.isValidClientIdentifier("544e5273574c37fx"));
        assertFalse(ClientApplicationManager.isValidClientIdentifier(" 544e5273574c37f"));
        assertFalse(ClientApplicationManager.isValidClientIdentifier(ClientApplicationManager.GENERAL_CLIENT_IDENTIFIER));
    }

    /**
     * @see ClientApplicationManager#getClientByClientIdentifier(String)
     * @verifies return client with given identifier
     */
    @Test
    void getClientByClientIdentifier_shouldReturnClientWithGivenIdentifier() throws Exception {
        IDAO dao = Mockito.mock(IDAO.class);
        ClientApplication client = new ClientApplication("544e5273574c37fc");
        when(dao.getClientApplicationByClientId("544e5273574c37fc")).thenReturn(client);
        ClientApplicationManager manager = new ClientApplicationManager(dao);

        assertSame(client, manager.getClientByClientIdentifier("544e5273574c37fc").orElse(null));
        assertTrue(manager.getClientByClientIdentifier("249b5eb231ae7818").isEmpty());
        verify(dao, never()).getAllClientApplications();
    }

    /**
     * @see ClientApplicationManager#getClientByClientIdentifier(String)
     * @verifies return empty optional for blank identifier
     */
    @Test
    void getClientByClientIdentifier_shouldReturnEmptyOptionalForBlankIdentifier() throws Exception {
        IDAO dao = Mockito.mock(IDAO.class);
        ClientApplicationManager manager = new ClientApplicationManager(dao);
        Mockito.clearInvocations(dao);

        assertTrue(manager.getClientByClientIdentifier(null).isEmpty());
        assertTrue(manager.getClientByClientIdentifier(" ").isEmpty());
        verify(dao, never()).getClientApplicationByClientId(anyString());
    }

    /**
     * @see ClientApplicationManager#persistNewClient(String, HttpServletRequest)
     * @verifies persist client with valid identifier as requested
     */
    @Test
    void persistNewClient_shouldPersistClientWithValidIdentifierAsRequested() throws Exception {
        IDAO dao = Mockito.mock(IDAO.class);
        when(dao.saveClientApplication(any())).thenAnswer(i -> i.getArgument(0));
        ClientApplicationManager manager = new ClientApplicationManager(dao);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.10");

        ClientApplication client = manager.persistNewClient("544e5273574c37fc", request).orElse(null);

        assertNotNull(client);
        assertEquals("544e5273574c37fc", client.getClientIdentifier());
        assertEquals(AccessStatus.REQUESTED, client.getAccessStatus());
        assertEquals("192.168.1.10", client.getClientIp());
        verify(dao).saveClientApplication(client);
    }

    /**
     * @see ClientApplicationManager#persistNewClient(String, HttpServletRequest)
     * @verifies not persist client with invalid identifier
     */
    @Test
    void persistNewClient_shouldNotPersistClientWithInvalidIdentifier() throws Exception {
        IDAO dao = Mockito.mock(IDAO.class);
        ClientApplicationManager manager = new ClientApplicationManager(dao);
        MockHttpServletRequest request = new MockHttpServletRequest();

        assertTrue(manager.persistNewClient(null, request).isEmpty());
        assertTrue(manager.persistNewClient("not-a-client-id", request).isEmpty());
        verify(dao, never()).saveClientApplication(any());
    }

    /**
     * @see ClientApplicationManager#persistNewClient(String, HttpServletRequest)
     * @verifies not persist client when pending registrations reach limit
     */
    @Test
    void persistNewClient_shouldNotPersistClientWhenPendingRegistrationsReachLimit() throws Exception {
        IDAO dao = Mockito.mock(IDAO.class);
        when(dao.getClientApplicationCount(eq(AccessStatus.REQUESTED), isNull()))
                .thenReturn((long) ClientApplicationManager.MAX_PENDING_REGISTRATIONS);
        ClientApplicationManager manager = new ClientApplicationManager(dao);

        assertTrue(manager.persistNewClient("544e5273574c37fc", new MockHttpServletRequest()).isEmpty());
        verify(dao, never()).saveClientApplication(any());
    }

    /**
     * @see ClientApplicationManager#persistNewClient(String, HttpServletRequest)
     * @verifies not persist client when pending registrations from ip reach limit
     */
    @Test
    void persistNewClient_shouldNotPersistClientWhenPendingRegistrationsFromIpReachLimit() throws Exception {
        IDAO dao = Mockito.mock(IDAO.class);
        when(dao.getClientApplicationCount(eq(AccessStatus.REQUESTED), isNull()))
                .thenReturn((long) ClientApplicationManager.MAX_PENDING_REGISTRATIONS_PER_IP);
        when(dao.getClientApplicationCount(AccessStatus.REQUESTED, "192.168.1.10"))
                .thenReturn((long) ClientApplicationManager.MAX_PENDING_REGISTRATIONS_PER_IP);
        when(dao.saveClientApplication(any())).thenAnswer(i -> i.getArgument(0));
        ClientApplicationManager manager = new ClientApplicationManager(dao);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.10");

        assertTrue(manager.persistNewClient("544e5273574c37fc", request).isEmpty());
        verify(dao, never()).saveClientApplication(any());

        request.setRemoteAddr("192.168.1.11");
        assertTrue(manager.persistNewClient("544e5273574c37fc", request).isPresent());
    }

    /**
     * @see ClientApplicationManager#registerClientInSession(ClientApplication, HttpSession)
     * @verifies drop cached access conditions when the client of the session changes
     */
    @Test
    void registerClientInSession_shouldDropCachedAccessConditionsWhenTheClientOfTheSessionChanges() throws Exception {
        ClientApplicationManager manager = new ClientApplicationManager(Mockito.mock(IDAO.class));
        HttpSession session = new MockHttpServletRequest().getSession(true);
        session.setAttribute(SearchHelper.PARAM_NAME_FILTER_QUERY_SUFFIX, "cached");

        manager.registerClientInSession(new ClientApplication("544e5273574c37fc"), session);
        assertNull(session.getAttribute(SearchHelper.PARAM_NAME_FILTER_QUERY_SUFFIX));

        // The same client on the next request keeps the conditions cached for it
        session.setAttribute(SearchHelper.PARAM_NAME_FILTER_QUERY_SUFFIX, "cached");
        manager.registerClientInSession(new ClientApplication("544e5273574c37fc"), session);
        assertEquals("cached", session.getAttribute(SearchHelper.PARAM_NAME_FILTER_QUERY_SUFFIX));
    }
}
