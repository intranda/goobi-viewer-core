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
package io.goobi.viewer.api.rest.v1.authentication;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.interfaces.RSAKeyProvider;

import io.goobi.viewer.api.rest.model.AuthenticationResponse;
import io.goobi.viewer.api.rest.model.LoginRequest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.BCrypt;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.SecurityManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.authentication.AuthResponseListener;
import io.goobi.viewer.model.security.authentication.HttpAuthenticationProvider;
import io.goobi.viewer.model.security.authentication.HttpHeaderProvider;
import io.goobi.viewer.model.security.authentication.OpenIdProvider;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserToken;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * REST endpoint handling user authentication, login/logout flows, and OAuth-based API token management.
 */
@Path(ApiUrls.AUTH)
public class AuthenticationEndpoint {

    private static final Logger logger = LogManager.getLogger(AuthenticationEndpoint.class);

    private static final int MAX_ACTIVE_TOKENS_PER_USER = 20;

    static final String REASON_PHRASE_ILLEGAL_REDIRECT_URL = "Illegal redirect URL or URL cannot be checked.";
    static final String REASON_PHRASE_NO_PROVIDERS_CONFIGURED = "No authentication providers of type 'httpHeader' configured.";
    static final String REASON_PHRASE_NO_PROVIDER_FOUND = "No matching provider found.";

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    /**
     * This future gets fulfilled once the {@link UserBean} has finished setting up the session and redirecting the request. Completing the request
     * should wait after the redirect, otherwise it will not have any effect
     */
    private static Future<Boolean> redirected = null;

    /**
     * Authenticates a local user (e-mail + password) and returns a Bearer token.
     *
     * @param credentials JSON body with {@code email} and {@code password} fields
     * @return {@link Response}
     * @should return 200 and token on valid credentials
     * @should return token field in response on valid credentials
     * @should return 401 on wrong password
     * @should return 401 on unknown email
     * @should return 401 on inactive user
     * @should return 401 on suspended user
     * @should return 401 on null password hash
     * @should return 401 on null email
     * @should return 401 on empty email
     * @should return 429 with retryAfterSeconds on IP delay
     * @should return 429 with retryAfterSeconds on username delay
     * @should reset failed attempt counters on successful login
     * @should use default expiration when configured value is zero or negative
     * @should rotate oldest tokens when cap is reached
     */
    @POST
    @Path(ApiUrls.AUTH_LOGIN)
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Local user login",
            description = "Authenticates a local user (e-mail + password) and returns a Bearer token. "
                    + "Store the token securely; it is returned only once and cannot be retrieved again. "
                    + "Do not log or expose it in URLs.")
    @ApiResponse(responseCode = "200", description = "Login successful; plaintext token returned in response body",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AuthenticationResponse.class)))
    @ApiResponse(responseCode = "401", description = "Invalid credentials, user inactive or suspended")
    @ApiResponse(responseCode = "429", description = "Too many failed attempts; retryAfterSeconds indicates seconds until retry")
    @ApiResponse(responseCode = "500", description = "Internal error")
    @Tag(name = "auth")
    public Response login(LoginRequest credentials) {
        String email = credentials != null ? credentials.getEmail() : null;
        String password = credentials != null ? credentials.getPassword() : null;
        String ipAddress = NetTools.getIpAddress(servletRequest);
        SecurityManager securityManager = DataManager.getInstance().getSecurityManager();

        // Step 1: Guard null/blank e-mail before SecurityManager calls (throws IllegalArgumentException on null)
        if (email == null || email.isBlank()) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity(new AuthenticationResponse("error", "Invalid credentials", null, null))
                    .build();
        }

        // Step 2: IP-based brute-force delay check
        if (ipAddress == null) {
            ipAddress = "unknown";
        }
        long ipDelay = securityManager.getDelayForIpAddress(ipAddress);
        if (ipDelay > 0) {
            int retryAfterSeconds = (int) Math.ceil((double) ipDelay / 1000);
            return Response.status(429)
                    .header("Retry-After", retryAfterSeconds)
                    .entity(new AuthenticationResponse("error", "Too many failed attempts", null, retryAfterSeconds))
                    .build();
        }

        // Step 3: Username-based brute-force delay check
        long userDelay = securityManager.getDelayForUserName(email);
        if (userDelay > 0) {
            int retryAfterSeconds = (int) Math.ceil((double) userDelay / 1000);
            return Response.status(429)
                    .header("Retry-After", retryAfterSeconds)
                    .entity(new AuthenticationResponse("error", "Too many failed attempts", null, retryAfterSeconds))
                    .build();
        }

        // Step 4: Load user and verify credentials
        try {
            User user = DataManager.getInstance().getDao().getUserByEmail(email);
            boolean valid = user != null
                    && password != null && !password.isBlank()
                    && user.getPasswordHash() != null
                    && new BCrypt().checkpw(password, user.getPasswordHash())
                    && user.isActive()
                    && !user.isSuspended();

            if (!valid) {
                securityManager.addFailedLoginAttemptForUserName(email);
                securityManager.addFailedLoginAttemptForIpAddress(ipAddress);
                return Response.status(Response.Status.UNAUTHORIZED)
                        .entity(new AuthenticationResponse("error", "Invalid credentials", null, null))
                        .build();
            }

            // Step 5: Success — reset counters and issue a UserToken
            securityManager.resetFailedLoginAttemptForUserName(email);
            securityManager.resetFailedLoginAttemptForIpAddress(ipAddress);

            String plaintext = UUID.randomUUID().toString();
            String tokenHash = SecurityManager.hashToken(plaintext);
            DataManager.getInstance().getDao().deleteExpiredUserTokensForUser(user);
            List<UserToken> activeTokens = DataManager.getInstance().getDao().getActiveUserTokensForUser(user);
            if (activeTokens.size() >= MAX_ACTIVE_TOKENS_PER_USER) {
                for (int i = 0; i <= activeTokens.size() - MAX_ACTIVE_TOKENS_PER_USER; i++) {
                    DataManager.getInstance().getDao().deleteUserToken(activeTokens.get(i));
                }
            }
            UserToken userToken = new UserToken();
            userToken.setUser(user);
            userToken.setTokenHash(tokenHash);
            int expirationDays = DataManager.getInstance().getConfiguration().getTokenExpirationDays();
            if (expirationDays <= 0) {
                expirationDays = 7;
            }
            userToken.setExpirationDate(DateTools.now().plusDays(expirationDays));
            DataManager.getInstance().getDao().addUserToken(userToken);

            return Response.ok(new AuthenticationResponse("success", null, plaintext, null)).build();

        } catch (DAOException e) {
            logger.error("DAO error during login for '{}'", email, e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(new AuthenticationResponse("error", "Internal error", null, null))
                    .build();
        }
    }

    /**
     * Revokes a UserToken (if a Bearer token is supplied) or invalidates the current HTTP session.
     *
     * @return {@link Response}
     * @should return 200 and delete token when valid bearer token provided
     * @should return 200 when unknown bearer token provided
     * @should return 401 when no session exists
     * @should return 401 when session has no user attribute
     */
    @POST
    @Path(ApiUrls.AUTH_LOGOUT)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Logout / revoke token",
            description = "Revokes a UserToken when called with Authorization: Bearer, or invalidates the HTTP session.")
    @ApiResponse(responseCode = "200", description = "Token revoked or session invalidated",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AuthenticationResponse.class)))
    @ApiResponse(responseCode = "401", description = "No valid session or no authenticated user in session")
    @Tag(name = "auth")
    public Response logout() {

        String authHeader = servletRequest.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String plaintext = authHeader.substring(7);
            String hash = SecurityManager.hashToken(plaintext);
            try {
                DataManager.getInstance()
                        .getDao()
                        .getUserTokenByTokenHash(hash)
                        .ifPresent(t -> {
                            try {
                                DataManager.getInstance().getDao().deleteUserToken(t);
                            } catch (DAOException e) {
                                logger.error("Failed to delete user token", e);
                            }
                        });
            } catch (DAOException e) {
                logger.error("DAO error during token lookup on logout", e);
            }
            return Response.ok(new AuthenticationResponse("success", null, null, null)).build();
        }

        HttpSession session = servletRequest.getSession(false);
        if (session == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity(new AuthenticationResponse("error", "Not logged in", null, null))
                    .build();
        }
        User user = (User) session.getAttribute("user");
        if (user == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity(new AuthenticationResponse("error", "Not logged in", null, null))
                    .build();
        }
        session.invalidate();
        return Response.ok(new AuthenticationResponse("success", null, null, null)).build();
    }

    /**
     * @param redirectUrl optional URL to redirect to after login
     * @return {@link Response}
     * @should return status 403 if redirectUrl external
     * @should return status 403 if no httpHeader type provider configured
     * @should return status 403 if no matching provider found
     * @should not return status 403 if redirect url host whitelisted
     */
    @GET
    @Path(ApiUrls.AUTH_HEADER)
    @Operation(summary = "Header login", description = "Checks a configurable header for a username and logs in the user if it is found in the DB")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(mediaType = MediaType.TEXT_PLAIN, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "302",
            description = "Redirect to the given redirectUrl (or the application root) after a successful login")
    @ApiResponse(responseCode = "403", description = "Forbidden — no matching provider configured or authentication denied")
    @ApiResponse(responseCode = "500", description = "Internal error")
    @Tag(name = "login")
    public Response headerParameterLogin(
            @Parameter(description = "URL the login redirects to when the authentication provider has not redirected the client"
                    + " itself. Must start with the viewer's own application URL or point to a host on the configured redirect"
                    + " whitelist; other values are rejected with 403.") @QueryParam("redirectUrl") String redirectUrl) {
        logger.debug("headerParameterLogin");
        if (redirectUrl != null && !isRedirectUrlAllowed(redirectUrl)) {
            return Response.status(Response.Status.FORBIDDEN)
                    .type(MediaType.TEXT_PLAIN)
                    .entity(REASON_PHRASE_ILLEGAL_REDIRECT_URL)
                    .build();
        }

        HttpHeaderProvider useProvider = null;

        UserBean userBean = BeanUtils.getUserBean();
        if (userBean != null && userBean.getAuthenticationProvider() instanceof HttpHeaderProvider httpHeaderProvider) {
            useProvider = httpHeaderProvider;
        }

        String ssoId = null;

        // If the login wasn't triggered by the user, find an appropriate provider
        if (useProvider == null) {
            List<HttpHeaderProvider> providers = new ArrayList<>();
            for (HttpAuthenticationProvider provider : DataManager.getInstance().getAuthResponseListener().getProviders()) {
                if (provider instanceof HttpHeaderProvider httpHeaderProvider) {
                    providers.add(httpHeaderProvider);
                    break;
                }
            }
            if (providers.isEmpty()) {
                logger.warn("No providers configured.");
                return Response.status(Response.Status.FORBIDDEN)
                        .type(MediaType.TEXT_PLAIN)
                        .entity(REASON_PHRASE_NO_PROVIDERS_CONFIGURED)
                        .build();
            }

            for (HttpHeaderProvider provider : providers) {
                logger.trace(provider.getName());
                boolean headerType = HttpHeaderProvider.PARAMETER_TYPE_HEADER.equalsIgnoreCase(provider.getParameterType());
                String value = headerType ? servletRequest.getHeader(provider.getParameterName())
                        : (String) servletRequest.getAttribute(provider.getParameterName());
                if (StringUtils.isNotEmpty(value)) {
                    logger.debug("Found request {}: {}:{}", (headerType ? "HEADER" : "ATTRIBUTE"), provider.getParameterName(), value);
                    useProvider = provider;
                    if (userBean != null) {
                        userBean.setAuthenticationProvider(provider);
                    }
                    break;
                }
            }
        }

        if (useProvider == null) {
            logger.warn("No matching authentication provider found.");
            return Response.status(Response.Status.FORBIDDEN)
                    .type(MediaType.TEXT_PLAIN)
                    .entity(REASON_PHRASE_NO_PROVIDER_FOUND)
                    .build();
        }
        logger.debug("Provider selected: {}", useProvider.getName());

        // Set ssoId
        boolean headerType = HttpHeaderProvider.PARAMETER_TYPE_HEADER.equalsIgnoreCase(useProvider.getParameterType());
        ssoId = headerType ? servletRequest.getHeader(useProvider.getParameterName())
                : (String) servletRequest.getAttribute(useProvider.getParameterName());

        Future<Boolean> loginSuccess = useProvider.completeLogin(ssoId, servletRequest, servletResponse);
        DataManager.getInstance().getAuthResponseListener().unregister(useProvider);
        try {
            // Before sending response, wait until UserBean.completeLogin() has finished and released the result
            if (Boolean.FALSE.equals(loginSuccess.get())) {
                if (StringUtils.isNotEmpty(redirectUrl)) {
                    logger.debug("Redirecting to redirectUrl");
                    servletResponse.sendRedirect(redirectUrl); //NOSONAR redirectUrl is verified at this point
                } else if (BeanUtils.getNavigationHelper() != null) {
                    logger.debug("No redirect URL found, redirecting to home");
                    servletResponse.sendRedirect(BeanUtils.getNavigationHelper().getApplicationUrl());
                }
            }
        } catch (ExecutionException | IOException e) {
            logger.error(e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        logger.trace("endpoint end");
        return Response.ok("").build();
    }

    /**
     *
     * @param error error code returned by the OpenID provider on failure
     * @param authCode authorization code from the OpenID provider
     * @param accessToken ID token passed directly by the provider
     * @param state state value to match against the registered provider
     * @return {@link Response}
     * @throws IOException if an I/O error occurs
     */
    @GET
    @Path(ApiUrls.AUTH_OAUTH)
    @Operation(summary = "OpenID Connect callback (GET method)", description = "Verifies an openID claim and starts a session for the user")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(mediaType = MediaType.TEXT_PLAIN, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "303", description = "Redirect to the provider's configured redirect URL after a successful login")
    @ApiResponse(responseCode = "400", description = "Bad request")
    @ApiResponse(responseCode = "403", description = "Forbidden - OpenID authentication failed or denied")
    @ApiResponse(responseCode = "500", description = "Internal error")
    @Tag(name = "login")
    public Response openIdLoginGET(
            @Parameter(description = "Error code sent by the OpenID provider when authentication failed or was denied; if present,"
                    + " the login is rejected with 403") @QueryParam("error") String error,
            @Parameter(description = "Authorization code issued by the OpenID provider; exchanged for an ID token. Either code or"
                    + " id_token must be present") @QueryParam("code") String authCode,
            @Parameter(description = "ID token passed directly by the provider (implicit flow); used instead of exchanging a"
                    + " code") @QueryParam("id_token") String accessToken,
            @Parameter(description = "State value from the authorization request; must match the state registered for the"
                    + " OpenID provider that started the login") @QueryParam("state") String state)
            throws IOException {
        logger.trace("openIdLoginGET");
        //        for (String key : servletRequest.getParameterMap().keySet()) {
        //            logger.trace("{}:{}", key, servletRequest.getParameterMap().get(key));
        //        }
        return openIdLogin(state, error, authCode, accessToken);
    }

    /**
     * OpenID Connect POST callback. Parameters are read from the request body via
     * {@link jakarta.servlet.http.HttpServletRequest#getParameter(String)} to avoid Jersey throwing {@link IllegalStateException} when Content-Type
     * is absent.
     *
     * @return {@link Response}
     * @throws IOException if an I/O error occurs
     */
    @POST
    @Path(ApiUrls.AUTH_OAUTH)
    // @Consumes documents the expected content type for OpenID Connect POST callbacks.
    // Parameters are read via HttpServletRequest.getParameter() instead of @FormParam to avoid
    // Jersey throwing IllegalStateException when the request has no Content-Type header
    // (e.g. automated tools like schemathesis that omit the header).
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Operation(summary = "OpenID Connect callback (POST method)", description = "Verifies an openID claim and starts a session for the user")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(mediaType = MediaType.TEXT_PLAIN, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "303", description = "Redirect to the provider's configured redirect URL after a successful login")
    @ApiResponse(responseCode = "400", description = "Bad request")
    @ApiResponse(responseCode = "403", description = "Forbidden - OpenID authentication failed or denied")
    @ApiResponse(responseCode = "500", description = "Internal error")
    @Tag(name = "login")
    public Response openIdLoginPOST() throws IOException {
        logger.trace("openIdLoginPOST");
        // Read parameters via the injected HttpServletRequest rather than @FormParam.
        // @FormParam triggers IllegalStateException in Jersey when Content-Type is missing or wrong,
        // which propagates as HTTP 500. getParameter() is lenient and returns null safely.
        String error = servletRequest.getParameter("error");
        String authCode = servletRequest.getParameter("code");
        String state = servletRequest.getParameter("state");
        return openIdLogin(state, error, authCode, null);
    }

    /**
     *
     * @param state state value to match against the registered OpenID provider
     * @param error error code returned by the OpenID provider on failure
     * @param authCode authorization code from the OpenID provider
     * @param accessToken ID token passed directly by the provider, or null
     * @return {@link Response}
     * @throws IOException if an I/O error occurs
     */
    private Response openIdLogin(String state, String error, String authCode, String accessToken) throws IOException {
        if (error != null) {
            //( logger.trace("Error: {}", error); //NOSONAR User-controlled data, only comment in for debugging
            return Response.status(Response.Status.FORBIDDEN.getStatusCode(), error).build();
        }

        if (authCode == null && accessToken == null) {
            return Response.status(Response.Status.FORBIDDEN.getStatusCode(), "No auth code or token received.").build();
        }

        AuthResponseListener<HttpAuthenticationProvider> listener = DataManager.getInstance().getAuthResponseListener();
        OpenIdProvider provider = null;
        try {
            for (HttpAuthenticationProvider p : DataManager.getInstance().getAuthResponseListener().getProviders()) {
                if (p instanceof OpenIdProvider openIdProvider && state != null && state.equals(openIdProvider.getoAuthState())) {
                    provider = openIdProvider;
                    listener.unregister(openIdProvider);
                    break;
                }
            }
            if (provider == null) {
                logger.trace("No provider found for given state.");
                return Response.status(Response.Status.FORBIDDEN.getStatusCode(), REASON_PHRASE_NO_PROVIDER_FOUND).build();
            }

            String idTokenEncoded = accessToken;
            if (idTokenEncoded == null) {
                // Fetch token from token endpoint
                Map<String, String> headers = HashMap.newHashMap(2);
                headers.put("Accept-Charset", "utf-8");
                headers.put("Content-Type", "application/x-www-form-urlencoded");

                Map<String, String> params = HashMap.newHashMap(5);
                params.put("grant_type", "authorization_code");
                params.put("code", authCode);
                params.put("client_id", provider.getClientId());
                params.put("client_secret", provider.getClientSecret());
                params.put("redirect_uri", provider.getRedirectionEndpoint());

                String responseBody = NetTools.getWebContentPOST(provider.getTokenEndpoint(), headers, params, null, null, null, null);
                // logger.trace(responseBody);

                JSONObject responseObj = new JSONObject(responseBody);
                idTokenEncoded = responseObj.getString("id_token");
            }

            // Artificial delay because sometimes token validity starts after the current time
            if (provider.getTokenCheckDelay() > 0) {
                logger.debug("Applying token check delay of {} ms", provider.getTokenCheckDelay());
                try {
                    Thread.sleep(provider.getTokenCheckDelay());
                } catch (InterruptedException e) {
                    logger.error(e.getMessage());
                    Thread.currentThread().interrupt();
                }
            }

            DecodedJWT jwt = verifyOpenIdToken(idTokenEncoded, provider.getJwksUri(), provider.getIssuer(), provider.getClientId());
            if (jwt == null) {
                return Response.status(Response.Status.FORBIDDEN.getStatusCode(), "Could not verify authentication token.").build();
            }

            // now check if the nonce is the same as in the old session
            String sessionNonce = (String) Optional.ofNullable(servletRequest.getSession(false)).map(s -> s.getAttribute("openIDNonce")).orElse(null);
            String tokenNonce = jwt.getClaim("nonce").asString();
            if (sessionNonce == null || tokenNonce == null || !sessionNonce.equals(tokenNonce)) {
                logger.error("nonce missing or does not match. Not logging user in");
                return Response.status(Response.Status.FORBIDDEN.getStatusCode(), "Nonce mismatch.").build();
            }

            redirected = provider.completeLogin(jwt, servletRequest, servletResponse);
            if (redirected != null) {
                try {
                    // redirected has an internal timeout, so this get() should never run into a timeout, but you never know
                    redirected.get(1, TimeUnit.MINUTES);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    logger.warn("Waiting for redirect after login interrupted unexpectedly");
                } catch (TimeoutException e) {
                    logger.error("Waiting for redirect after login took longer than a minute. This should not happen. Redirect will not take place");
                } catch (ExecutionException e) {
                    logger.error("Unexpected error while waiting for redirect", e);
                }
            }

            // Redirect to original URL, if not yet happened
            if (!servletResponse.isCommitted()) {
                logger.debug("Provider did not commit redirect; performing fallback redirect.");
                return Response.seeOther(URI.create(provider.getRedirectUrl())).build();
            }

            return Response.ok("").build();
        } finally {
            if (provider != null) {
                listener.unregister(provider);
            }
        }
    }

    /**
     *
     * @param token encoded JWT ID token to verify
     * @param jwksUri URL of the JWKS endpoint for public key retrieval
     * @param issuer expected issuer claim value
     * @param clientId expected audience claim value (this relying party's client ID); must be pinned inside the verifier per RFC 7519 §4.1.3 so
     *            cross-RP token replay is blocked and array-valued aud claims are handled correctly
     * @return {@link DecodedJWT}
     * @should return decoded token if signature and claims valid
     * @should select key by kid from several keys
     * @should accept token without kid if key set has exactly one key
     * @should return null for token without kid if key set has several keys
     * @should return null if kid not in key set
     * @should return null if signed with different key
     * @should return null if issuer does not match
     * @should return null if audience does not match
     * @should return null if token expired
     * @should return null if iat claim missing
     * @should return null if algorithm not RS256
     * @should return null if jwks uri null
     * @should return null if key set cannot be loaded
     * @should return null if key with matching kid is not an RSA key
     */
    static DecodedJWT verifyOpenIdToken(String token, String jwksUri, String issuer, String clientId) {
        // logger.trace(token);
        // Guard against missing JWKS URI, which can happen if neither jwksUri attribute is configured
        // nor the OpenID discovery endpoint was reachable/returned a jwks_uri value
        if (jwksUri == null) {
            logger.error("Cannot verify OpenID token: JWKS URI is not configured for this provider."
                    + " Please set the jwksUri attribute or ensure the discoveryUri is reachable and returns a jwks_uri.");
            return null;
        }
        RSAKeyProvider keyProvider = null;
        try {
            final URL jwksUrl = new URI(jwksUri).toURL();

            keyProvider = new RSAKeyProvider() {
                @Override
                public RSAPublicKey getPublicKeyById(String kid) {
                    //Received 'kid' value might be null if it wasn't defined in the Token's header
                    try {
                        RSAPublicKey publicKey = findRsaPublicKey(fetchJwks(jwksUrl), kid);
                        if (publicKey == null) {
                            logger.error("No RSA key found in {} with kid {}", jwksUrl, kid);
                        }
                        return publicKey;
                    } catch (IOException | JSONException | GeneralSecurityException | IllegalArgumentException e) {
                        logger.error(e.getMessage(), e);
                    }
                    return null;
                }

                @Override
                public RSAPrivateKey getPrivateKey() {
                    return null;
                }

                @Override
                public String getPrivateKeyId() {
                    return null;
                }
            };
        } catch (MalformedURLException | URISyntaxException e) {
            logger.error(e.getMessage(), e);
        }

        DecodedJWT decodedJwt = JWT.decode(token);
        String strAlgorithm = decodedJwt.getAlgorithm();

        Algorithm algorithm = null;
        if ("RS256".equals(strAlgorithm)) {
            algorithm = Algorithm.RSA256(keyProvider);
        } else {
            logger.error("JWT algorithm not supported: {}", strAlgorithm);
            return null;
        }

        try {
            JWTVerifier verifier = JWT.require(algorithm)
                    .withIssuer(issuer)
                    .withAudience(clientId)
                    .withClaimPresence("exp")
                    .withClaimPresence("iat")
                    .acceptLeeway(60)
                    .build();
            return verifier.verify(decodedJwt);
        } catch (JWTVerificationException exception) {
            logger.error(exception);
            return null;
        }
    }

    /**
     * Loads the JSON Web Key Set from the given URL.
     *
     * @param jwksUrl URL of the JWKS endpoint
     * @return response body
     * @throws IOException if the key set cannot be loaded
     */
    private static String fetchJwks(URL jwksUrl) throws IOException {
        URLConnection connection = jwksUrl.openConnection();
        connection.setRequestProperty("Accept", "application/json");
        try (InputStream in = connection.getInputStream()) {
            return IOUtils.toString(in, StandardCharsets.UTF_8);
        }
    }

    /**
     * Selects the signing key from a JSON Web Key Set: the key whose kid matches, or the only key of the set if the token names no kid.
     *
     * @param jwks JSON Web Key Set
     * @param kid key ID from the token header; may be null
     * @return the selected key; null if no key matches or the matching key is not an RSA key
     * @throws GeneralSecurityException if the key parameters do not form a valid RSA key
     */
    private static RSAPublicKey findRsaPublicKey(String jwks, String kid) throws GeneralSecurityException {
        JSONArray keys = new JSONObject(jwks).getJSONArray("keys");
        JSONObject match = null;
        if (kid == null) {
            if (keys.length() == 1) {
                match = keys.getJSONObject(0);
            }
        } else {
            for (int i = 0; i < keys.length(); i++) {
                if (kid.equals(keys.getJSONObject(i).optString("kid", null))) {
                    match = keys.getJSONObject(i);
                    break;
                }
            }
        }
        if (match == null || !"RSA".equals(match.optString("kty", null))) {
            return null;
        }
        BigInteger modulus = new BigInteger(1, Base64.getUrlDecoder().decode(match.getString("n")));
        BigInteger exponent = new BigInteger(1, Base64.getUrlDecoder().decode(match.getString("e")));
        return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent));
    }

    /**
     * Checks whether the given redirect URL is allowed for the current request context.
     *
     * @param redirectUrl URL to check
     * @return true if allowed; false otherwise
     */
    boolean isRedirectUrlAllowed(String redirectUrl) {
        Optional<NavigationHelper> nh = BeanUtils.getBeanFromSession(servletRequest.getSession(false), "navigationHelper", NavigationHelper.class);
        String applicationUrl = nh.map(NavigationHelper::getApplicationUrl).orElse(null);
        return NetTools.isRedirectUrlAllowed(redirectUrl, applicationUrl);
    }
}
