/**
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
package io.goobi.viewer.api.rest.v1.clients;

import static io.goobi.viewer.api.rest.v1.ApiUrls.CLIENTS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CLIENTS_CLIENT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CLIENTS_REGISTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplication.AccessStatus;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;

/**
 * Unit tests for {@link ClientApplicationsResource}
 * 
 * @author florian
 *
 */
class ClientApplicationsResourceTest extends AbstractRestApiTest {

    /**
     * @verifies return 401 when no auth token provided
     */
    @Test
    void scenario_shouldReturn401WhenNoAuthTokenProvided() {
        try (Response response = target()
                .path(CLIENTS)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(401, response.getStatus(), "Should return status 401; answer; " + entity);
        }

        try (Response response = target()
                .path(CLIENTS + CLIENTS_CLIENT.replace("{id}", "12345"))
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(401, response.getStatus(), "Should return status 401; answer; " + entity);
        }

        ClientApplication client = new ClientApplication("12345");
        try (Response response = target()
                .path(CLIENTS + CLIENTS_CLIENT.replace("{id}", "12345"))
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .put(Entity.entity(client, MediaType.APPLICATION_JSON))) {
            String entity = response.readEntity(String.class);
            assertEquals(401, response.getStatus(), "Should return status 401; answer; " + entity);
        }
    }

    /**
     * @verifies list clients
     * @see ClientApplicationsResource#request
     */
    @Test
    void request_shouldListClients() {
        try (Response response = target(CLIENTS)
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
            assertNotNull(entity);
            JSONArray clients = new JSONArray(entity);
            assertEquals(2, clients.length());
            assertEquals("First client", clients.getJSONObject(0).get("name"));
        }
    }

    /**
     * @verifies return expected value
     * @see ClientApplicationsResource#getClient
     */
    @Test
    void getClient_shouldReturnExpectedValue() {
        try (Response response = target()
                .path(CLIENTS + CLIENTS_CLIENT.replace("{id}", "1234-abcd-4321"))
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
            JSONObject json = new JSONObject(entity);
            assertEquals("First client", json.get("name"));
        }

    }

    /**
     * @see ClientApplicationsResource#getAllClients(int, int)
     * @verifies respect first and count parameters
     */
    @Test
    void getAllClients_shouldRespectFirstAndCountParameters() {
        try (Response response = target(CLIENTS)
                .queryParam("first", "0")
                .queryParam("count", "1")
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
            JSONArray clients = new JSONArray(entity);
            assertEquals(1, clients.length(), "count=1 must return one entry");
        }
        try (Response response = target(CLIENTS)
                .queryParam("first", "1")
                .queryParam("count", "1")
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
            JSONArray clients = new JSONArray(entity);
            assertEquals(1, clients.length(), "first=1,count=1 must return the second entry");
        }
        try (Response response = target(CLIENTS)
                .queryParam("first", "10")
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
            JSONArray clients = new JSONArray(entity);
            assertEquals(0, clients.length(), "first beyond size must return empty array");
        }
    }

    /**
     * @see ClientApplicationsResource#getAllClients(int, int)
     * @verifies return 400 when first is negative
     */
    @Test
    void getAllClients_shouldReturn400WhenFirstIsNegative() {
        try (Response response = target(CLIENTS)
                .queryParam("first", "-1")
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(400, response.getStatus(), "negative first must be rejected with 400");
        }
    }

    /**
     * @see ClientApplicationsResource#getAllClients(int, int)
     * @verifies return 400 when count is negative
     */
    @Test
    void getAllClients_shouldReturn400WhenCountIsNegative() {
        try (Response response = target(CLIENTS)
                .queryParam("count", "-1")
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(400, response.getStatus(), "negative count must be rejected with 400");
        }
    }

    /**
     * @see ClientApplicationsResource#getAllClients(int, int)
     * @verifies return empty list when count is zero
     */
    @Test
    void getAllClients_shouldReturnEmptyListWhenCountIsZero() {
        try (Response response = target(CLIENTS)
                .queryParam("count", "0")
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "count=0 must be accepted; answer: " + entity);
            JSONArray clients = new JSONArray(entity);
            assertEquals(0, clients.length(), "count=0 must return empty array");
        }
    }

    /**
     * @verifies update client access status and subnet mask via PUT
     */
    @Test
    void setClient_shouldUpdateClientAccessStatusAndSubnetMaskViaPut() throws DAOException {

        ClientApplication databaseClient = DataManager.getInstance().getDao().getClientApplicationByClientId("1234-abcd-4321");
        assertEquals(AccessStatus.REQUESTED, databaseClient.getAccessStatus());
        assertNotEquals("100.200.10.20/2", databaseClient.getSubnetMask());

        ClientApplication client = new ClientApplication();
        client.setAccessStatus(AccessStatus.GRANTED);
        client.setSubnetMask("100.200.10.20/2");

        try (Response response = target()
                .path(CLIENTS + CLIENTS_CLIENT.replace("{id}", "1234-abcd-4321"))
                .request()
                .header("token", "test")
                .accept(MediaType.APPLICATION_JSON)
                .put(Entity.entity(client, MediaType.APPLICATION_JSON))) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), "Should return status 200; answer; " + entity);
        }

        databaseClient = DataManager.getInstance().getDao().getClientApplicationByClientId("1234-abcd-4321");
        assertEquals(AccessStatus.GRANTED, databaseClient.getAccessStatus());
        assertEquals("100.200.10.20/2", databaseClient.getSubnetMask());
    }

    /**
     * @see ClientApplicationsResource#register()
     * @verifies return 400 when client identifier header is missing
     */
    @Test
    void register_shouldReturn400WhenClientIdentifierHeaderIsMissing() throws DAOException {
        long countBefore = DataManager.getInstance().getDao().getAllClientApplications().size();
        try (Response response = target(CLIENTS + CLIENTS_REGISTER)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.text(""))) {
            assertEquals(400, response.getStatus(), "Should return status 400; answer; " + response.readEntity(String.class));
        }
        assertEquals(countBefore, DataManager.getInstance().getDao().getAllClientApplications().size());
    }

    /**
     * @see ClientApplicationsResource#register()
     * @verifies return 400 when client identifier is invalid
     */
    @Test
    void register_shouldReturn400WhenClientIdentifierIsInvalid() throws DAOException {
        long countBefore = DataManager.getInstance().getDao().getAllClientApplications().size();
        try (Response response = target(CLIENTS + CLIENTS_REGISTER)
                .request()
                .header(ClientApplicationManager.CLIENT_IDENTIFIER_HEADER, "random-flood-value-1")
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.text(""))) {
            assertEquals(400, response.getStatus(), "Should return status 400; answer; " + response.readEntity(String.class));
        }
        assertEquals(countBefore, DataManager.getInstance().getDao().getAllClientApplications().size());
    }

    /**
     * @see ClientApplicationsResource#register()
     * @verifies register client with valid identifier
     */
    @Test
    void register_shouldRegisterClientWithValidIdentifier() throws DAOException {
        try (Response response = target(CLIENTS + CLIENTS_REGISTER)
                .request()
                .header(ClientApplicationManager.CLIENT_IDENTIFIER_HEADER, "544e5273574c37fc")
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.text(""))) {
            assertEquals(201, response.getStatus(), "Should return status 201; answer; " + response.readEntity(String.class));
        }
        ClientApplication client = DataManager.getInstance().getDao().getClientApplicationByClientId("544e5273574c37fc");
        assertNotNull(client);
        assertEquals(AccessStatus.REQUESTED, client.getAccessStatus());

        try (Response response = target(CLIENTS + CLIENTS_REGISTER)
                .request()
                .header(ClientApplicationManager.CLIENT_IDENTIFIER_HEADER, "544e5273574c37fc")
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.text(""))) {
            assertEquals(400, response.getStatus(), "Second registration must be refused; answer; " + response.readEntity(String.class));
        }
    }
}
