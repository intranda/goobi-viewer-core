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
package io.goobi.viewer.api.rest.v1.clients;

import static io.goobi.viewer.api.rest.v1.ApiUrls.CLIENTS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CLIENTS_CLIENT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CLIENTS_REGISTER;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CLIENTS_REQUEST;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONObject;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.bindings.AuthorizationBinding;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.filters.AuthorizationFilter;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * REST resource for managing client application registrations and their access credentials.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(CLIENTS)
@CORSBinding
@ViewerRestServiceBinding
public class ClientApplicationsResource {

    private static final Logger logger = LogManager.getLogger(ClientApplicationsResource.class);

    private final IDAO dao;
    private final ClientApplicationManager clientManager;

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    public ClientApplicationsResource() throws DAOException {
        this(DataManager.getInstance().getDao(), DataManager.getInstance().getClientManager());
    }

    public ClientApplicationsResource(IDAO dao, ClientApplicationManager clientManager) {
        this.dao = dao;
        this.clientManager = clientManager;
    }

    /**
     * Registers the calling client application as a new, pending trusted client using the identifier sent in the request.
     *
     * <p>
     * The client identifier is read from the 'X-goobi-content-protection' request header. A new {@link ClientApplication} is persisted with access
     * status {@code REQUESTED} and the caller's IP address; the registration must be approved separately (see
     * {@link #setClient(String, ClientApplication)}) before the client is granted access.
     *
     * @return the registration status as JSON
     * @throws ContentLibException if the identifier is missing or invalid or a client is already registered with this identifier
     * @throws DAOException if the new client cannot be persisted
     * @should return 400 when client identifier header is missing
     * @should return 400 when client identifier is invalid
     * @should register client with valid identifier
     */
    @POST
    @jakarta.ws.rs.Path(CLIENTS_REGISTER)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Request registration as a trusted client application", tags = { "clients" },
            description = "The client identifier is read from the 'X-goobi-content-protection' request header, not from the request"
                    + " body. A newly registered client is stored with access status REQUESTED and must be approved through the client"
                    + " management endpoint before it is granted access.")
    @ApiResponse(responseCode = "201", description = "Client registered successfully; registration is pending approval",
            content = @Content(mediaType = MediaType.APPLICATION_JSON,
                    schema = @Schema(type = "object", example = "{\"status\":\"REQUESTED\"}")))
    @ApiResponse(responseCode = "400",
            description = "The client identifier header is missing or invalid, or a client with this machine identifier is already registered")
    @ApiResponse(responseCode = "429",
            description = "Too many registrations await approval; no new registrations are accepted until they are handled")
    public Response register() throws ContentLibException, DAOException {
        String clientIdentifier = ClientApplicationManager.getClientIdentifier(servletRequest);
        if (!ClientApplicationManager.isValidClientIdentifier(clientIdentifier)) {
            throw new IllegalRequestException("Missing or invalid client identifier in header");
        }
        Optional<ClientApplication> existingClient = DataManager.getInstance().getClientManager().getClientByClientIdentifier(clientIdentifier);
        if (existingClient.isPresent()) {
            throw new IllegalRequestException("Client with this machine identifier is already registered");
        }
        Optional<ClientApplication> client = DataManager.getInstance().getClientManager().persistNewClient(clientIdentifier, servletRequest);
        if (client.isEmpty()) {
            return Response.status(429).entity(new JSONObject().put("error", "Too many registrations await approval").toString()).build();
        }
        return Response.status(Response.Status.CREATED).entity(createRegistrationResponse(client.get())).build();
    }

    /**
     * Requests access for a previously registered client application and reports its current access status.
     *
     * <p>
     * The client identifier is read from the 'X-goobi-content-protection' request header and must belong to a client already registered via
     * {@link #register()}. On success the client is stored in the current HTTP session for later access condition checks, and its last access date is
     * updated in the database the first time this happens within the session.
     *
     * @return the access status as JSON
     * @throws ContentLibException if no client is registered with the given identifier
     * @throws DAOException if the client's access record cannot be read or updated
     */
    @GET
    @jakarta.ws.rs.Path(CLIENTS_REQUEST)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Request access for a registered client application", tags = { "clients" },
            description = "The client identifier is read from the 'X-goobi-content-protection' request header and must belong to an"
                    + " already registered client; a missing header is rejected before the client lookup. On the first successful"
                    + " request in a session the client's last access date is updated in the database and the client is remembered in"
                    + " the HTTP session for subsequent access condition checks.")
    @ApiResponse(responseCode = "200", description = "Access status for the requesting client",
            content = @Content(mediaType = MediaType.APPLICATION_JSON,
                    schema = @Schema(type = "object", example = "{\"access\":true,\"status\":\"GRANTED\"}")))
    @ApiResponse(responseCode = "400", description = "Client not yet registered")
    @ApiResponse(responseCode = "401", description = "Missing client identifier header (X-goobi-content-protection)")
    public String request() throws ContentLibException, DAOException {
        String clientIdentifier = ClientApplicationManager.getClientIdentifier(servletRequest);
        if (StringUtils.isBlank(clientIdentifier)) {
            // Return 401 (Unauthorized) since the client identifier header is missing authentication credentials.
            throw new WebApplicationException("Missing client identifier in header", Response.Status.UNAUTHORIZED);
        }
        HttpSession session = servletRequest.getSession(false);
        if (session == null) {
            throw new IllegalStateException("No http session available for request");
        }
        Optional<ClientApplication> client = DataManager.getInstance().getClientManager().getClientByClientIdentifier(clientIdentifier);
        if (client.isPresent()) {
            boolean allowed = this.clientManager.registerClientInSession(client.get(), session);
            return createRequestResponse(client.get(), allowed);
        }
        throw new IllegalRequestException("No client registered with given identifier. Please register the client first");
    }

    /**
     * Change properties of an existing {@link ClientApplication}.
     *
     * @param clientIdentifier unique identifier of the client to update
     * @param update client object carrying the new property values to apply
     * @return {@link ClientApplication}
     * @throws DAOException If an error occurs accessing the database
     * @throws ContentNotFoundException If no 'id' or 'clientIdentier' values are given or if no matching client could be found
     */
    @PUT
    @AuthorizationBinding
    @SecurityRequirement(name = AuthorizationFilter.SECURITY_SCHEME_TOKEN)
    @jakarta.ws.rs.Path(CLIENTS_CLIENT)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Set properties of an existing client",
            description = "Set properties of the client with the clientIdentifier given in the URL to the ones specified in the data json-object."
                    + "Only properties 'name', 'description', 'subnetMask' and 'accessStatus' may be altered this way."
                    + " Requires the access token in the HTTP header 'token'.",
            tags = { "clients" })
    @ApiResponse(responseCode = "200",
            description = "Any changes requested have been persisted. The current state of the client is contained within the response body as JSON",
            useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "The body is not a valid JSON object or contains invalid data")
    @ApiResponse(responseCode = "401",
            description = "No authorization for access to this resource. See documentation about accessing protected resources")
    @ApiResponse(responseCode = "404", description = "No client with given clientIdentifier was found in database")
    @ApiResponse(responseCode = "500", description = "An internal error occurred")
    public ClientApplication setClient(
            // Pattern requires an alphanumeric first character to prevent values like '.' or '..'
            // which Tomcat treats as relative path references and may normalise before dispatch.
            @PathParam("id") @Parameter(description = "client identifier",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) String clientIdentifier,
            // Explicit @RequestBody annotation required so the OpenAPI generator includes the request
            // body schema in the spec, enabling tools like schemathesis to generate valid test cases.
            // Schema uses ClientApplicationUpdate (writable fields only) to avoid a schemathesis 4.x
            // bug: the examples phase fails when a schema mixes readOnly and writable properties
            // that carry example values. The actual Jackson deserialization still targets
            // ClientApplication because all writable fields are present in both classes.
            @RequestBody(description = "Client properties to update (only name, description, subnetMask and accessStatus are applied)",
                    required = true,
                    content = @Content(mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = ClientApplicationUpdate.class))) ClientApplication update)
            throws DAOException, ContentNotFoundException {
        try {

            ClientApplication databaseClient = dao.getClientApplicationByClientId(clientIdentifier);
            if (databaseClient != null) {
                if (clientManager.isNotAllClients(databaseClient)) {
                    ClientApplication tempClient = new ClientApplication(databaseClient);
                    updateClient(tempClient, update);
                    tempClient.initializeSubnetMask();
                    dao.saveClientApplication(tempClient);
                    return tempClient;
                }
                throw new IllegalArgumentException("The requested client is internal static resource. It may not be changed");
            }
            throw new ContentNotFoundException("No client found with client-identifier '{}'".replace("{}", clientIdentifier));
        } catch (IllegalArgumentException e) {
            throw new WebApplicationException(e);
        }
    }

    /**
     * Lists all registered {@link ClientApplication}s, optionally paginated.
     *
     * <p>
     * The default values keep the endpoint backwards-compatible with existing server-to-server consumers that fetched the unbounded list: when no
     * parameters are supplied, the full list is returned. Clients that opt in by sending {@code first} / {@code count} get a paginated slice.
     *
     * <p>
     * <b>Note:</b> the pagination is currently applied in-memory <i>after</i> the DAO loads the full result set, so it limits the response payload
     * but does not relieve the database/heap. A true DoS hardening would require a DAO method with SQL {@code LIMIT/OFFSET}.
     *
     * @param first zero-based index of the first entry to return; must be {@code >= 0}
     * @param count maximum number of entries to return; must be {@code >= 0}
     * @return All clients from the DB, optionally paginated
     * @throws DAOException If an error occurs accessing the database
     * @should respect first and count parameters
     * @should return 400 when first is negative
     * @should return 400 when count is negative
     * @should return empty list when count is zero
     */
    @GET
    @AuthorizationBinding
    @SecurityRequirement(name = AuthorizationFilter.SECURITY_SCHEME_TOKEN)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Get a list of all registered clients", tags = { "clients" },
            description = "Clients are returned as json objects. Requires the access token in the HTTP header 'token'."
                    + " Optional 'first' and 'count' query parameters paginate the response; omitting both returns the full list.")
    @ApiResponse(responseCode = "200", description = "List of all registered client applications", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Negative pagination parameter")
    @ApiResponse(responseCode = "401",
            description = "No authorization for access to this resource. See documentation about accessing protected resources")
    @ApiResponse(responseCode = "500", description = "An internal error occurred")
    public List<ClientApplication> getAllClients(
            @Parameter(description = "Zero-based index of the first entry to return.",
                    schema = @Schema(minimum = "0", defaultValue = "0")) @QueryParam("first") @DefaultValue("0") int first,
            // "2147483647" == Integer.MAX_VALUE; annotation values must be compile-time
            // constants, so the literal is unavoidable. Keep both occurrences in sync.
            @Parameter(description = "Maximum number of entries to return. Defaults to Integer.MAX_VALUE to preserve the historic"
                    + " unbounded behavior; clients that paginate should set an explicit count.",
                    schema = @Schema(minimum = "0", defaultValue = "2147483647")) @QueryParam("count") @DefaultValue("2147483647") int count)
            throws DAOException {
        if (first < 0) {
            throw new BadRequestException("first must be >= 0 but was " + first);
        }
        if (count < 0) {
            throw new BadRequestException("count must be >= 0 but was " + count);
        }
        // isNotAllClients runs before skip/limit because the synthetic "all clients" entry
        // is not a real DB row and would otherwise shift the page offsets seen by consumers.
        return dao.getAllClientApplications()
                .stream()
                .filter(clientManager::isNotAllClients)
                .skip(first)
                .limit(count)
                .collect(Collectors.toList());
    }

    /**
     * Lists all registered {@link ClientApplication}s.
     *
     * @param clientIdentifier unique identifier of the client to retrieve
     * @return Client with given clientIdentifier
     * @throws DAOException If an error occurs accessing the database
     * @throws ContentNotFoundException if the requested content cannot be found
     */
    @GET
    @jakarta.ws.rs.Path(CLIENTS_CLIENT)
    @AuthorizationBinding
    @SecurityRequirement(name = AuthorizationFilter.SECURITY_SCHEME_TOKEN)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Get the client with the given client identifier", tags = { "clients" },
            description = "The client is returned as a json object. Requires the access token in the HTTP header 'token'.")
    @ApiResponse(responseCode = "200", description = "Client application object", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "The requested client identifier refers to an internal resource")
    @ApiResponse(responseCode = "401",
            description = "No authorization for access to this resource. See documentation about accessing protected resources")
    @ApiResponse(responseCode = "404", description = "No client with given 'id' was found in database")
    @ApiResponse(responseCode = "500", description = "An internal error occurred")
    public ClientApplication getClient(@PathParam("id") @Parameter(description = "client identifier",
            schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) String clientIdentifier)
            throws DAOException, ContentNotFoundException {
        ClientApplication client = dao.getClientApplicationByClientId(clientIdentifier);
        if (client == null) {
            throw new ContentNotFoundException("No client with client identifier '{}' found".replace("{}", clientIdentifier));
        } else if (clientManager.isNotAllClients(client)) {
            return client;
        } else {
            throw new WebApplicationException(
                    new IllegalArgumentException("The requested client is internal static resource and ins unavailable for external requests"));
        }
    }

    /**
     * 
     * @param target the client to change
     * @param source the client carrying the changes to the target
     * @return target
     */
    private static ClientApplication updateClient(ClientApplication target, ClientApplication source) {

        if (source.getAccessStatus() != null) {
            if (target.isRegistrationPending() && !source.isRegistrationPending()) {
                target.setDateRegistered(DateTools.now());
            }
            target.setAccessStatus(source.getAccessStatus());

        }
        if (source.getName() != null) {
            target.setName(source.getName());
        }
        if (source.getDescription() != null) {
            target.setDescription(source.getDescription());
        }
        if (source.getSubnetMask() != null) {
            if (NetTools.isValidSubnetMask(source.getSubnetMask())) {
                target.setSubnetMask(source.getSubnetMask());
            } else {
                throw new IllegalArgumentException("SubnetMask '" + source.getSubnetMask() + "' has invalid syntax");
            }
        }
        return target;
    }

    private Optional<ClientApplication> getClientApplicationFromJson(JSONObject object) throws DAOException {
        if (object.has("id")) {
            Number id = object.getNumber("id");
            return Optional.ofNullable(dao.getClientApplication(id.longValue()));
        } else if (object.has("clientIdentifier")) {
            String clientIdentifier = object.getString("clientIdentifier");
            return Optional.ofNullable(dao.getClientApplicationByClientId(clientIdentifier));
        } else {
            return Optional.empty();
        }
    }

    /**
     * @param client the client application whose status is included in the response
     * @param allowed whether the client was granted access in this session
     * @return JSON response
     */
    private static String createRequestResponse(ClientApplication client, boolean allowed) {
        JSONObject obj = new JSONObject();
        obj.put("access", allowed);
        obj.put("status", client.getAccessStatus());
        return obj.toString();
    }

    /**
     * @param client the newly registered client application
     * @return JSON response
     */
    private static String createRegistrationResponse(ClientApplication client) {
        JSONObject obj = new JSONObject();
        obj.put("status", client.getAccessStatus());
        return obj.toString();
    }

}
