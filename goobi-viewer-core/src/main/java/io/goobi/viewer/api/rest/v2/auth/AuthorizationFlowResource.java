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
package io.goobi.viewer.api.rest.v2.auth;

import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_ACCESS_TOKEN;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_LOGIN;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_LOGOUT;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_PROBE_REQUEST;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_PROBE_REQUEST_PDF;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_PROBE_REQUEST_RECORD;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_PROBE_REQUEST_RESOLVER;
import static io.goobi.viewer.api.rest.v2.ApiUrls.AUTH_PROBE_REQUEST_SECTION;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.core.JsonProcessingException;

import de.intranda.api.iiif.auth.v2.AuthAccessToken2;
import de.intranda.api.iiif.auth.v2.AuthAccessTokenError2;
import de.intranda.api.iiif.auth.v2.AuthAccessTokenError2.Profile;
import de.intranda.api.iiif.auth.v2.AuthProbeResult2;
import de.intranda.api.iiif.auth.v2.AuthProbeService2;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.media.InvalidMediaFileNameException;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileName;
import io.goobi.viewer.api.rest.media.MediaFileNotFoundException;
import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.api.rest.media.MediaIndexLookup;
import io.goobi.viewer.api.rest.media.MediaPaths;
import io.goobi.viewer.api.rest.media.MediaRequest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.JsonTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.faces.validators.LogIdValidator;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessContext;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.authentication.AuthenticationProviderException;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.Encoded;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.OPTIONS;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.RuntimeDelegate;

/**
 * REST resource handling IIIF Access Control Service authorization flows and probe requests.
 */
@jakarta.ws.rs.Path(AUTH)
@ViewerRestServiceBinding
@CORSBinding
public class AuthorizationFlowResource {

    private static final Logger logger = LogManager.getLogger(AuthorizationFlowResource.class);

    private static final String KEY_ORIGIN = "IIIF_origin";

    /**
     * Strict RFC 6454 origin pattern: scheme://host[:port]. Accepts http/https with a DNS-label host (incl. punycode) or a bracketed IPv6 literal,
     * plus an optional decimal port. No path, query, fragment, userinfo, whitespace, quotes, or other punctuation allowed — keeps CSP header tokens
     * unambiguous and prevents breakout from the single-quoted JS string in {@link #getTokenServiceResponseBody}.
     */
    private static final Pattern VALID_ORIGIN = Pattern.compile(
            "^(https?)://"
                    + "("
                    + "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"
                    // Bounded repetition (not unlimited '*') so an over-long attacker-supplied Origin cannot overflow the
                    // regex engine's stack. RFC 1035 caps a hostname at 127 labels, so 126 additional labels is ample.
                    + "(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?){0,126}"
                    + "|"
                    + "\\[[0-9a-fA-F:]+\\]"
                    + ")"
                    + "(?::[0-9]+)?$");

    /**
     * Allowed client-generated message IDs: letters, digits and {@code . _ : -}, up to 128 characters. Covers counters, timestamps and UUIDs while
     * keeping markup and quotes out of the HTML page that echoes the ID.
     */
    private static final Pattern VALID_MESSAGE_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    public AuthorizationFlowResource(@Context HttpServletRequest request) {
    }

    /**
     * Access (login) service.
     * 
     * @param origin Mandatory origin parameter from the client
     * @return {@link Response}
     * @should not log session id or cookie values
     */
    @GET
    @jakarta.ws.rs.Path(AUTH_LOGIN)
    @Produces({ MediaType.TEXT_HTML })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 login service — redirects the user to the viewer login page")
    @ApiResponse(responseCode = "302", description = "Redirect to the login page")
    @ApiResponse(responseCode = "400", description = "Origin parameter missing or could not be stored in session")
    public Response loginService(@QueryParam("origin") String origin) {
        logger.debug("loginService");
        servletRequest.getSession(true); // Force session creation
        if (StringUtils.isEmpty(origin)) {
            logger.debug("origin missing");
            return Response.status(Response.Status.BAD_REQUEST.getStatusCode(), "origin missing").build();
        }
        if (!isValidOrigin(origin)) {
            logger.debug("origin invalid");
            return Response.status(Response.Status.BAD_REQUEST.getStatusCode(), "origin invalid").build();
        }
        logger.debug("origin: {}", origin);
        if (!addOriginToSession(origin)) {
            return Response.status(Response.Status.BAD_REQUEST.getStatusCode(), "Could not add origin to session").build();
        }

        URI loginRedirectUri = URI.create(DataManager.getInstance().getConfiguration().getViewerBaseUrl() + "login/?origin=" + origin);

        return Response.temporaryRedirect(loginRedirectUri)
                .header("Set-Cookie", generateCookie())
                .header("Content-Security-Policy", "frame-ancestors 'self' " + origin)
                .build();
    }

    /**
     * Token service. Issues a bearer token, if conditions are met.
     * 
     * @param messageId Client-generated message ID; Must be included in the response. Must match {@link #VALID_MESSAGE_ID}, because it is echoed
     *            in an HTML page
     * @param origin Mandatory origin parameter from the client
     * @return {@link Response}; 400 if origin or messageId are malformed
     * @throws JsonProcessingException if JSON cannot be parsed or generated
     * @should return 400 for message id with markup
     * @should return 400 for message id with markup and valid origin
     * @should echo valid message id in invalid request response
     * @should echo valid message id in invalid origin response
     * @should set frame ancestors policy on missing aspect and invalid origin pages
     */
    @GET
    @jakarta.ws.rs.Path(AUTH_ACCESS_TOKEN)
    @Produces({ MediaType.TEXT_HTML })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 token service — issues a bearer token for authenticated users")
    @ApiResponse(responseCode = "200",
            description = "HTML page with postMessage containing either a bearer token or an error object")
    @ApiResponse(responseCode = "400",
            description = "origin is not a valid origin, or messageId contains characters other than letters, digits and . _ : -")
    public Response accessTokenService(@QueryParam("messageId") String messageId, @QueryParam("origin") String origin)
            throws JsonProcessingException {
        logger.debug("accessTokenService");

        if (StringUtils.isNotEmpty(origin) && !isValidOrigin(origin)) {
            logger.debug("origin invalid");
            return Response.status(Response.Status.BAD_REQUEST.getStatusCode(), "origin invalid").build();
        }
        // messageId is echoed in an HTML page with an inline script
        if (StringUtils.isNotEmpty(messageId) && !isValidMessageId(messageId)) {
            logger.debug("messageId invalid");
            return Response.status(Response.Status.BAD_REQUEST.getStatusCode(), "messageId invalid").build();
        }
        logger.debug("messageId: {}", messageId);
        logger.debug("origin: {}", origin);

        if (StringUtils.isNotEmpty(messageId) && StringUtils.isNotEmpty(origin)) {
            // Validate origin
            if (!origin.equals(getOriginFromSession())) {
                logger.debug("Invalid origin, expected: {}", getOriginFromSession());
                return generateOkResponseWithoutCookie(
                        getTokenServiceResponseBody(JsonTools.getAsJson(new AuthAccessTokenError2(messageId, Profile.INVALID_ORIGIN)), origin),
                        MediaType.TEXT_HTML, origin);
            }

            // Check whether someone actually logged in
            if (BeanUtils.getUserFromSession(servletRequest.getSession(false)) == null) {
                logger.debug("Not logged in");
                AuthAccessTokenError2 error = new AuthAccessTokenError2(messageId, Profile.MISSING_ASPECT);
                for (Locale locale : ViewerResourceBundle.getAllLocales()) {
                    error.getHeading().put(locale.getLanguage(), ViewerResourceBundle.getTranslation("notLoggedIn", locale));
                }
                return generateOkResponseWithoutCookie(getTokenServiceResponseBody(JsonTools.getAsJson(error), origin), MediaType.TEXT_HTML, origin);
            }

            //            if (sessionId.equals(servletRequest.getSession().getId())) {
            AuthAccessToken2 token = new AuthAccessToken2(messageId, 300);
            DataManager.getInstance().getBearerTokenManager().addToken(token, servletRequest.getSession());
            return generateOkResponse(getTokenServiceResponseBody(JsonTools.getAsJson(token), origin), MediaType.TEXT_HTML, origin);
            //            }
        }

        return generateOkResponse(
                getTokenServiceResponseBody(JsonTools.getAsJson(new AuthAccessTokenError2(messageId, Profile.INVALID_REQUEST)), origin),
                MediaType.TEXT_HTML, origin);
    }

    /**
     * Builds a postMessage response body. The JSON is escaped for the script element, so that string values cannot end it.
     *
     * @param jsonMsg JSON content
     * @param origin Client origin
     * @return {@link String}
     * @should escape markup in json
     * @should not log access token
     */
    static String getTokenServiceResponseBody(String jsonMsg, String origin) {
        StringBuilder sb = new StringBuilder();
        sb.append("<html><body><script>window.parent.postMessage(")
                .append(JsonTools.escapeForScriptElement(jsonMsg))
                .append(",'")
                .append(escapeForJsString(origin))
                .append("'")
                .append(");</script></body></html>");

        return sb.toString();
    }

    /**
     * Returns true if the given value matches the strict {@link #VALID_ORIGIN} pattern (scheme://host[:port]).
     *
     * @param origin candidate origin value
     * @return true if non-null and well-formed
     */
    public static boolean isValidOrigin(String origin) {
        return origin != null && VALID_ORIGIN.matcher(origin).matches();
    }

    /**
     * Returns true if the given value matches the {@link #VALID_MESSAGE_ID} pattern.
     *
     * @param messageId candidate message ID
     * @return true if non-null and well-formed
     * @should accept common client message ids
     * @should reject markup quotes whitespace and overlong values
     */
    static boolean isValidMessageId(String messageId) {
        return messageId != null && VALID_MESSAGE_ID.matcher(messageId).matches();
    }

    /**
     * Escapes characters that could break out of a single-quoted JavaScript string literal or terminate the surrounding {@code <script>} block.
     * Defense in depth: callers in this class already pass values validated against {@link #VALID_ORIGIN}, but this guards against future callers and
     * against null input.
     *
     * @param s value to escape; may be null
     * @return escaped value, or empty string if input was null
     * @should escape line and paragraph separators
     */
    static String escapeForJsString(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\':
                    out.append("\\\\");
                    break;
                case '\'':
                    out.append("\\'");
                    break;
                case '"':
                    out.append("\\\"");
                    break;
                case '<':
                    out.append("\\u003c");
                    break;
                case '>':
                    out.append("\\u003e");
                    break;
                case '/':
                    out.append("\\/");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                default:
                    if (c == 0x2028) {
                        out.append("\\u2028");
                    } else if (c == 0x2029) {
                        out.append("\\u2029");
                    } else {
                        out.append(c);
                    }
                    break;
            }
        }
        return out.toString();
    }

    /**
     *
     * @param origin value of the HTTP Origin header from the preflight request
     * @param logContext description of the resource being probed, used for logging
     * @return {@link Response}
     */
    private static Response handleProbePreflightCommon(String origin, String logContext) {
        logger.debug("handleProbePreflight: {}", logContext);
        if (StringUtils.isEmpty(origin)) {
            logger.warn("No Origin header found.");
        }
        if (origin != null) {
            return Response.ok()
                    .header("Access-Control-Allow-Methods", "GET, OPTIONS")
                    .header("Access-Control-Allow-Headers", "Authorization, Content-Type")
                    .header("Access-Control-Max-Age", "3600")
                    .build();
        }
        return Response.status(Response.Status.FORBIDDEN).build();
    }

    /**
     * Common probe endpoint code.
     *
     * @param origin value of the HTTP Origin header from the client request
     * @param path resource path used to build auth service links on failure
     * @param accessCheck predicate that evaluates the bearer token against the resource
     * @return {@link Response}
     * @throws JsonProcessingException if JSON cannot be parsed or generated
     */
    private Response handleProbeCommon(String origin, String path, Predicate<AuthAccessToken2> accessCheck) throws JsonProcessingException {
        String authHeader = servletRequest.getHeader("Authorization");
        if (authHeader == null) {
            // No token? No service!
            logger.debug("Authorization header missing.");
            return generateOkResponse(
                    JsonTools.getAsJson(new AuthProbeResult2()
                            .setStatus(Response.Status.UNAUTHORIZED.getStatusCode())),
                    MediaType.APPLICATION_JSON, origin);
        }

        // logger.debug("Authorization: {}", authHeader); // do not log bearer tokens
        if (!authHeader.startsWith("Bearer ")) {
            // Invalid token header value
            logger.debug("Authorization header has bad format.");
            AuthProbeService2 service = AuthorizationFlowTools.getAuthServicesEmbedded(path);
            service.getErrorHeading().put("en", "Authorization: bad format");
            service.getErrorNote().put("en", "Authorization: bad format");
            return generateOkResponse(JsonTools.getAsJson(service), MediaType.APPLICATION_JSON, origin);
        }

        String tokenValue = authHeader.substring(7);
        // logger.trace("Token: {}", tokenValue); // do not log bearer tokens
        AuthAccessToken2 token = DataManager.getInstance()
                .getBearerTokenManager()
                .getTokenMap()
                .get(tokenValue);

        if (token == null) {
            // Token not found
            logger.debug("Token not found.");
            AuthProbeService2 service = AuthorizationFlowTools.getAuthServicesEmbedded(path);
            service.getErrorHeading().put("en", "Token not found");
            service.getErrorNote().put("en", "Token not found");
            return generateOkResponse(JsonTools.getAsJson(service), MediaType.APPLICATION_JSON, origin);
        }

        if (token.isExpired()) {
            // Token expired
            logger.debug("Token expired.");
            DataManager.getInstance().getBearerTokenManager().purgeExpiredTokens();
            return generateOkResponse(
                    JsonTools.getAsJson(new AuthProbeResult2()
                            .setStatus(Response.Status.UNAUTHORIZED.getStatusCode())),
                    MediaType.APPLICATION_JSON, origin);
        }

        // Run the resource-specific access check
        Boolean access = accessCheck.test(token);

        AuthProbeResult2 result = new AuthProbeResult2();
        if (Boolean.TRUE.equals(access)) {
            result.setStatus(Response.Status.OK.getStatusCode());
            logger.debug("access granted");
        } else {
            result.setStatus(Response.Status.UNAUTHORIZED.getStatusCode());
            logger.debug("access denied");
        }

        return generateOkResponse(JsonTools.getAsJson(result), MediaType.APPLICATION_JSON, origin);
    }

    /**
     * 
     * @param pi Record identifier
     * @param filename Content file name
     * @param origin Client origin
     * @return {@link Response}
     */
    @OPTIONS
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service CORS preflight for image or PDF resources")
    @ApiResponse(responseCode = "200", description = "CORS preflight response for probe endpoint")
    @ApiResponse(responseCode = "403", description = "Origin header missing")
    public Response handleProbePreflight(@Parameter(description = "Record identifier") @PathParam("pi") String pi,
            @Parameter(description = "Content file name") @PathParam("filename") String filename, @HeaderParam("Origin") String origin) {
        return handleProbePreflightCommon(origin, pi + "/" + filename);
    }

    /**
     * Probes access to the image service of a record file on behalf of the session the token was issued for.
     *
     * <p>Access is decided by the {@link MediaFileResolver} like on the image information routes. Only image and PDF file names are supported;
     * names that are invalid, of another type, not listed for the record or missing on disk are reported as denied. Decisions are cached in
     * the token, denials for names that cannot be resolved are not.
     *
     * @param pi record identifier
     * @param filename raw, still percent-encoded name of the content file to check access for
     * @param origin value of the HTTP Origin header from the client request
     * @return {@link Response}
     * @throws JsonProcessingException if JSON cannot be parsed or generated
     * @should grant restricted image to user of token session with the right
     * @should deny restricted image to anonymous token session
     * @should grant open image to anonymous token session
     * @should decide plus and percent encoded space alike
     * @should deny invalid or unknown names without error
     * @should cache decision under canonical name
     * @should not cache denial for names that cannot be resolved
     * @should deny without error for invalidated token session
     * @should require image information privileges for pdf file
     * @should report 200 for plus encoded space in file name of open image
     * @should report 401 for xml file
     */
    @GET
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service — checks access permission for an image or PDF resource")
    @ApiResponse(responseCode = "200", description = "IIIF Auth 2.0 probe result indicating access status (200 granted, 401 denied)")
    public Response probeResource(@Parameter(description = "Record identifier") @PathParam("pi") String pi,
            @Parameter(description = "Content file name") @Encoded @PathParam("filename") String filename, @HeaderParam("Origin") String origin)
            throws JsonProcessingException {
        // Sanitize path parameters before logging to prevent log injection (Sonar S5145)
        logger.debug("probeResource: {}/{}", pi.replaceAll("[\r\n]", "_"), filename.replaceAll("[\r\n]", "_"));
        if (StringUtils.isEmpty(origin)) {
            logger.warn("No Origin header found.");
        }

        // Delegate to common handler
        String path = pi + "/" + filename + "/"; //NOSONAR URL, not path
        return handleProbeCommon(origin, path, token -> {
            String name;
            try {
                name = MediaFileName.canonicalize(filename);
            } catch (InvalidMediaFileNameException e) {
                logger.debug("Probe for an invalid file name: {}", e.getMessage());
                return false;
            }
            if (!MediaPaths.isPageFileName(name)) {
                return false;
            }
            String key = probeCacheKey("file", pi, name);
            Boolean access = token.hasPermission(key);
            if (access == null) {
                Optional<Boolean> decision = resolveAccess(token, ctx -> MediaRequest.forImageInfo(pi, filename, ctx));
                if (decision.isEmpty()) {
                    return false;
                }
                access = decision.get();
                token.addPermission(key, access);
            }
            return access;
        });
    }

    /**
     * Answers the CORS preflight request of the page PDF probe.
     *
     * @param pi Record identifier
     * @param page Page number
     * @param origin Client origin
     * @return {@link Response}
     */
    @OPTIONS
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST_PDF)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service CORS preflight for page PDF resources")
    @ApiResponse(responseCode = "200", description = "CORS preflight response for probe endpoint")
    @ApiResponse(responseCode = "403", description = "Origin header missing")
    public Response handleProbePreflight(@Parameter(description = "Record identifier") @PathParam("pi") String pi,
            @Parameter(description = "Page number") @PathParam("page") int page, @HeaderParam("Origin") String origin) {
        return handleProbePreflightCommon(origin, "pdf/" + pi + "/" + page);
    }

    /**
     * Probes access to the PDF of a page on behalf of the session the token was issued for.
     *
     * <p>Access to the file of the page is decided by the {@link MediaFileResolver} like on the page PDF route. Decisions are cached in the
     * token, denials for pages that cannot be resolved are not.
     *
     * @param pi Record identifier
     * @param page Page number
     * @param origin HTTP Origin header value for CORS
     * @return {@link Response}
     * @throws JsonProcessingException if JSON cannot be parsed or generated
     * @should check requested page
     */
    @GET
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST_PDF)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service — checks access permission for a page PDF")
    @ApiResponse(responseCode = "200", description = "IIIF Auth 2.0 probe result indicating access status (200 granted, 401 denied)")
    public Response probeResource(@Parameter(description = "Record identifier") @PathParam("pi") String pi,
            @Parameter(description = "Page number") @PathParam("page") int page, @HeaderParam("Origin") String origin)
            throws JsonProcessingException {
        logger.debug("probeResource: pdf/{}/{}", pi.replaceAll("[\r\n]", "_"), page);
        if (StringUtils.isEmpty(origin)) {
            logger.warn("No Origin header found.");
        }

        // Delegate to common handler
        String path = "/probe/resolver/" + pi + "/"; //NOSONAR URL, not path
        return handleProbeCommon(origin, path, token -> {
            String key = probeCacheKey("pdf", pi, String.valueOf(page));
            Boolean access = token.hasPermission(key);
            if (access == null) {
                Optional<String> fileName;
                try {
                    fileName = new MediaIndexLookup(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)).findFileNameByOrder(pi, page);
                } catch (IndexUnreachableException | PresentationException e) {
                    logger.error("Page file of a probe cannot be looked up: {}", e.getMessage());
                    return false;
                }
                if (fileName.isEmpty()) {
                    return false;
                }
                String rawName = URLEncoder.encode(fileName.get(), StandardCharsets.UTF_8);
                Optional<Boolean> decision = resolveAccess(token, ctx -> new MediaRequest(pi, MediaFileKind.PAGE_PDF, rawName, null, null, ctx));
                if (decision.isEmpty()) {
                    return false;
                }
                access = decision.get();
                token.addPermission(key, access);
            }
            return access;
        });
    }

    /**
     * Returns the key under which a probe decision is cached in the token; the length prefix keeps record identifier and name apart.
     *
     * @param type type of the probe
     * @param pi record identifier
     * @param name canonical file name or page number
     * @return cache key
     */
    static String probeCacheKey(String type, String pi, String name) {
        return type + "|" + pi.length() + ":" + pi + "|" + name;
    }

    /**
     * Resolves a record file and decides access to it on behalf of the session the token was issued for.
     *
     * @param token access token of the probe request
     * @param request creates the media request for the access context of the token session
     * @return the access decision; empty if the file cannot be resolved or no decision could be made
     */
    private Optional<Boolean> resolveAccess(AuthAccessToken2 token, Function<AccessContext, MediaRequest> request) {
        HttpSession tokenSession = DataManager.getInstance().getBearerTokenManager().getTokenSessionMap().get(token.getAccessToken());
        try {
            AccessContext context = AccessContext.ofSession(tokenSession, NetTools.getIpAddress(servletRequest));
            return Optional.of(new MediaFileResolver().resolve(request.apply(context)).granted());
        } catch (InvalidMediaFileNameException | MediaFileNotFoundException e) {
            logger.debug("Probed file cannot be resolved: {}", e.getMessage());
            return Optional.empty();
        } catch (IllegalStateException e) {
            // The token outlives its session; once the session is invalidated (e.g. by logout), every attribute access throws
            logger.warn("Session of the probe token is no longer valid: {}", e.getMessage());
            return Optional.empty();
        } catch (IndexUnreachableException | PresentationException | DAOException | IOException e) {
            // The message may contain a file system path; it is only logged
            logger.error("Access to a probed file cannot be decided: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Probe service endpoint (METS resolver). The session will probably be different here from previous login/token queries.
     * 
     * @param pi Record identifier
     * @param origin Client origin
     * @return {@link Response}
     * @throws JsonProcessingException if JSON cannot be parsed or generated
     */
    @GET
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST_RESOLVER)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service — checks access permission for METS resolver download")
    @ApiResponse(responseCode = "200", description = "IIIF Auth 2.0 probe result indicating access status (200 granted, 401 denied)")
    public Response probeResource(@Parameter(description = "Record identifier") @PathParam("pi") String pi, @HeaderParam("Origin") String origin)
            throws JsonProcessingException {
        logger.debug("probeResource: resolver/{}", pi);
        if (StringUtils.isEmpty(origin)) {
            logger.warn("No Origin header found.");
        }

        // Delegate to common handler
        String path = "/probe/resolver/" + pi + "/"; //NOSONAR URL, not path
        return handleProbeCommon(origin, path, token -> {
            String key = "resolver/" + pi;
            Boolean access = token.hasPermission(key);
            if (access == null) {
                try {
                    // Resolver access check
                    access = AccessConditionUtils
                            .checkAccessPermissionByIdentifierAndLogId(pi, null, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA, servletRequest)
                            .isGranted();
                    token.addPermission(key, access);
                } catch (IndexUnreachableException | DAOException | RecordNotFoundException e) {
                    logger.error(e.getMessage());
                    return false;
                }
            }
            return access;
        });
    }

    /**
     * Probe pre-flight endpoint for general record related resources.
     *
     * @param pi Record identifier
     * @param privilege name of the privilege to check
     * @param origin Client origin
     * @return {@link Response}
     */
    @OPTIONS
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST_RECORD)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service CORS preflight for record-level privilege checks")
    @ApiResponse(responseCode = "200", description = "CORS preflight response for probe endpoint")
    @ApiResponse(responseCode = "403", description = "Origin header missing")
    public Response handleProbePreflightRecordResource(@Parameter(description = "Record identifier") @PathParam("pi") String pi,
            @Parameter(description = "Privilege name") @PathParam("privilege") String privilege,
            @HeaderParam("Origin") String origin) {
        return handleProbePreflightCommon(origin, pi + "/privilege/" + privilege);
    }

    /**
     * Probe service endpoint for general record related resources.
     * 
     * @param pi Record identifier
     * @param privilege The privilege to check
     * @param origin Client origin
     * @return {@link Response}
     * @throws JsonProcessingException if JSON cannot be parsed or generated
     */
    @GET
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST_RECORD)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service — checks a named privilege for a record")
    @ApiResponse(responseCode = "200", description = "IIIF Auth 2.0 probe result indicating access status (200 granted, 401 denied)")
    public Response probeRecordResource(@Parameter(description = "Record identifier") @PathParam("pi") String pi,
            @Parameter(description = "Privilege name") @PathParam("privilege") String privilege,
            @HeaderParam("Origin") String origin)
            throws JsonProcessingException {
        logger.debug("probeResource: resolver/{}", pi);
        if (StringUtils.isEmpty(origin)) {
            logger.warn("No Origin header found.");
        }

        // Delegate to common handler
        String path = "/probe/" + pi + "/privilege/" + privilege + "/"; //NOSONAR URL, not path
        return handleProbeCommon(origin, path, token -> {
            String key = pi + "/privilege/" + privilege;
            Boolean access = token.hasPermission(key);
            if (access == null) {
                try {
                    // Resolver access check
                    access = AccessConditionUtils
                            .checkAccessPermissionByIdentifierAndLogId(pi, null, privilege, servletRequest)
                            .isGranted();
                    token.addPermission(key, access);
                } catch (IndexUnreachableException | DAOException | RecordNotFoundException e) {
                    logger.error(e.getMessage());
                    return false;
                }
            }
            return access;
        });
    }

    /**
     * Probe pre-flight endpoint for general record related resources.
     * 
     * @param pi Record identifier
     * @param logId structure log id
     * @param privilege privilege to check
     * @param origin Client origin
     * @return {@link Response}
     */
    @OPTIONS
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST_SECTION)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service CORS preflight for section-level privilege checks")
    @ApiResponse(responseCode = "200", description = "CORS preflight response for probe endpoint")
    @ApiResponse(responseCode = "403", description = "Origin header missing")
    public Response handleProbePreflightStructureResource(@Parameter(description = "Record identifier") @PathParam("pi") String pi,
            @Parameter(description = "structure log id") @PathParam("logid") String logId,
            @Parameter(description = "Privilege name") @PathParam("privilege") String privilege,
            @HeaderParam("Origin") String origin) {
        return handleProbePreflightCommon(origin, pi + "/section/" + logId + "/privilege/" + privilege);
    }

    /**
     * Probe service endpoint for general record related resources.
     * 
     * @param pi Record identifier
     * @param logId LOGID
     * @param privilege The privilege to check
     * @param origin Client origin
     * @return {@link Response}
     * @throws JsonProcessingException if JSON cannot be parsed or generated
     */
    @GET
    @jakarta.ws.rs.Path(AUTH_PROBE_REQUEST_SECTION)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 probe service — checks a named privilege for a structural section of a record")
    @ApiResponse(responseCode = "200", description = "IIIF Auth 2.0 probe result indicating access status (200 granted, 401 denied)")
    public Response probeRecordStructureResource(@Parameter(description = "Record identifier") @PathParam("pi") String pi,
            @Parameter(description = "structure log id") @PathParam("logid") String logId,
            @Parameter(description = "Privilege name") @PathParam("privilege") String privilege,
            @HeaderParam("Origin") String origin)
            throws JsonProcessingException {
        logger.debug("probeResource: resolver/{}", pi);
        if (StringUtils.isEmpty(origin)) {
            logger.warn("No Origin header found.");
        }

        // Delegate to common handler
        String path = "/probe/" + pi + "/section/" + logId + "/privilege/" + privilege + "/"; //NOSONAR URL, not path
        return handleProbeCommon(origin, path, token -> {
            // Malformed identifiers must not reach the Solr access check query
            if (!PIValidator.validatePi(pi) || !LogIdValidator.validateLogId(logId)) {
                logger.debug("Invalid record or section identifier in probe request");
                return false;
            }
            String key = pi + "/section/" + logId + "/privilege/" + privilege;
            Boolean access = token.hasPermission(key);
            if (access == null) {
                try {
                    // Resolver access check
                    access = AccessConditionUtils
                            .checkAccessPermissionByIdentifierAndLogId(pi, logId, privilege, servletRequest)
                            .isGranted();
                    token.addPermission(key, access);
                } catch (IndexUnreachableException | DAOException | RecordNotFoundException e) {
                    logger.error(e.getMessage());
                    return false;
                }
            }
            return access;
        });
    }

    @GET
    @jakarta.ws.rs.Path(AUTH_LOGOUT)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "auth", "iiif" }, summary = "IIIF Auth 2.0 logout service — logs out the current user")
    @ApiResponse(responseCode = "200", description = "User successfully logged out")
    @ApiResponse(responseCode = "500", description = "Logout failed due to an internal error")
    public Response logout() {
        logger.debug("logout");
        UserBean userBean = BeanUtils.getUserBean();
        if (userBean != null) {
            try {
                userBean.logout();
                // Tokens and origin should be purged from SessionBean by logout process
                return Response.ok("").build();
            } catch (AuthenticationProviderException | IOException e) {
                logger.error(e.getMessage());
                return Response.status(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), e.getMessage()).build();
            }
        }

        logger.debug("UserBean not found");
        return Response.status(Response.Status.INTERNAL_SERVER_ERROR).build();
    }

    /**
     * 
     * @return origin values from the session; null if none found
     */
    private String getOriginFromSession() {
        HttpSession session = servletRequest.getSession();
        if (session != null) {
            return (String) session.getAttribute(KEY_ORIGIN);
        }

        return null;
    }

    /**
     * 
     * @param origin Client origin
     * @return true if origin has been successfully added to the session; false otherwise
     */
    private boolean addOriginToSession(String origin) {
        if (origin == null) {
            throw new IllegalArgumentException("origin may not be null");
        }
        HttpSession session = servletRequest.getSession();
        if (session != null) {
            session.setAttribute(KEY_ORIGIN, origin);
            logger.debug("origin added to session: {}", origin);
            return true;
        }

        return false;
    }

    /**
     * Generates Response object. Most of the time, the client will expect a HTTP 200 status, with actual error details packaged in the response body.
     * 
     * @param entity JSON entity
     * @param mediaType Response mime type
     * @param origin Client origin
     * @return {@link Response}
     */
    private Response generateOkResponse(Object entity, String mediaType, String origin) {
        return Response.ok(entity, mediaType)
                .header("Set-Cookie", generateCookie())
                .header("Content-Security-Policy", "frame-ancestors 'self' " + origin)
                .build();
    }

    /**
     * Generates a 200 response that the client may embed in a frame on the given origin, without a session cookie.
     *
     * <p>The explicit Content-Security-Policy keeps the API's sandbox policy off the page, so its postMessage script can run.
     *
     * @param entity Response entity
     * @param mediaType Response mime type
     * @param origin Client origin; must already be validated against {@link #VALID_ORIGIN}
     * @return {@link Response}
     */
    private static Response generateOkResponseWithoutCookie(Object entity, String mediaType, String origin) {
        return Response.ok(entity, mediaType)
                .header("Content-Security-Policy", "frame-ancestors 'self' " + origin)
                .build();
    }

    /**
     * 
     * @return Cookie as string
     */
    public String generateCookie() {
        NewCookie sessionCookie = new NewCookie.Builder("JSESSIONID")
                .value(servletRequest.getSession().getId())
                .path("/") // Cookie valid for all paths
                .secure(true) // Only sent over HTTPS
                .httpOnly(true) // Not accessible via JavaScript
                .build();

        return RuntimeDelegate.getInstance().createHeaderDelegate(NewCookie.class).toString(sessionCookie) + "; SameSite=None";
    }
}
