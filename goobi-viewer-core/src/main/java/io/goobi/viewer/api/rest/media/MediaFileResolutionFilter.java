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
package io.goobi.viewer.api.rest.media;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.filters.ImageRequestFilter;
import io.goobi.viewer.api.rest.model.ErrorMessage;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessContext;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.annotation.Priority;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.Provider;

/**
 * Resolves the media file of every resource method bound with {@link MediaFileBinding} before the method runs, and decides access to it.
 *
 * <p>The kind and the name of the file name path parameter are read from the {@link MediaFileBinding} of the matched method, or else of its class
 * (see {@link MediaFileBindings}); the <code>kind</code> of the binding on this filter class has no meaning, Jersey binds by annotation type only.
 * The file name is passed to {@link MediaFileResolver} as the raw, still percent-encoded path parameter, so that it is decoded exactly once. Kinds
 * whose file name consists of several path parameters get them joined with <code>/</code> in this order:
 * <ul>
 * <li>{@link MediaFileKind#OBJECT_3D_AUX}: file name parameter (model), <code>subfolder</code>, <code>subsubfolder</code>,
 * <code>auxfilename</code>; missing parameters are skipped</li>
 * <li>{@link MediaFileKind#EXTERNAL_RESOURCE}: <code>taskId</code>, file name parameter (the path below the task folder)</li>
 * <li>{@link MediaFileKind#TEMP_MEDIA}: <code>folder</code>, file name parameter</li>
 * </ul>
 * The file name parameter of {@link MediaFileKind#AVATAR} routes holds the user id, that of {@link MediaFileKind#EXTERNAL_IMAGE} routes the
 * escaped image url (see {@link MediaFileResolver#resolveExternalImage(MediaRequest)}). A binding whose parameter is
 * {@link MediaFileBinding#NO_FILE_NAME} passes no file name; such routes are resolved on record level (see
 * {@link MediaFileResolver#resolve(MediaRequest)}). For {@link MediaFileKind#TEI} and {@link MediaFileKind#CMDI}, the language is taken from the
 * path parameter <code>lang</code>, else from the query parameter <code>lang</code>, else from the locale of the request (routes that name no
 * file) or the viewer locale of the session (file routes).
 *
 * <p>The resolution is stored in the request property {@link MediaFiles#PROPERTY}. Errors are answered with a fixed message per status,
 * never with a path, a file name, a query or an exception text: invalid name or record identifier 400, file not found 404, access denied or
 * concurrent view limit reached 403, index unreachable 503, other failures 500.
 *
 * <p>Methods with {@link ImageInfoBinding} deliver image information, not image data:
 * <ul>
 * <li>JSON image information (info.json): a denied request is not rejected; the resolution carries the denial and the resource answers with
 * the IIIF authentication services (see {@link MediaFiles#requireForInfo(ContainerRequestContext)}), with status 200. A denied external image
 * has no authentication services and is rejected with 403.</li>
 * <li>other image information (info.xml): a denied request is rejected with 403.</li>
 * <li>the redirect from the image root (method without own path) to its info.json delivers no data and is not access checked (except the
 * redirect of a page order or base name, see below).</li>
 * </ul>
 * The concurrent view limit is only applied to data routes, never to image information routes.
 *
 * <p>As a response filter, it replaces the body of every error response of a bound route by the fixed message
 * of its status and removes the Content-Location header of the JAX-RS response, so that exception mappers cannot disclose paths either. It
 * cannot cover exceptions that no mapper handles (the container answers them), errors while a streaming body is written after the response is
 * committed, and headers that resources write directly to the servlet response.
 *
 * <p>Downloads ({@link MediaFileKind#PAGE_PDF}, {@link MediaFileKind#MEDIA_DOWNLOAD}, {@link MediaFileKind#SOURCE},
 * {@link MediaFileKind#EXTERNAL_RESOURCE}) whose access requires a download ticket are rejected with 403 unless the session holds a ticket for
 * the record. The other kinds are viewed, not downloaded, and are not subject to download tickets: a license that requires a ticket marks every
 * privilege it grants, also the viewing ones.
 *
 * <p>For page images and page pdfs, a name without extension that is not an indexed file name is taken as page order (if numeric) or base name
 * and redirected (302) to the same url with the indexed name of that page. The redirect is only sent if access to the file of the indexed name is
 * granted to the same request; otherwise the request is rejected with 403 for every route role, so that the indexed names of denied pages are not
 * disclosed.
 */
@Provider
@MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
@Priority(Priorities.AUTHORIZATION)
public class MediaFileResolutionFilter implements ContainerRequestFilter, ContainerResponseFilter {

    private static final Logger logger = LogManager.getLogger(MediaFileResolutionFilter.class);

    static final String PARAM_PI = "pi";
    static final String PARAM_SUBFOLDER = "subfolder";
    static final String PARAM_SUBSUBFOLDER = "subsubfolder";
    static final String PARAM_AUX_FILENAME = "auxfilename";
    static final String PARAM_TASK_ID = "taskId";
    static final String PARAM_FOLDER = "folder";
    static final String PARAM_LANGUAGE = "lang";

    /** Path parameters of IIIF image routes, copied to request attributes with the prefix {@value #ATTRIBUTE_PREFIX_IIIF}. */
    private static final List<String> IIIF_PARAMETERS = List.of("region", "size", "rotation", "format");
    private static final String ATTRIBUTE_PREFIX_IIIF = "iiif-";

    /** Kinds whose routes count as views of the record for the concurrent view limit. */
    private static final Set<MediaFileKind> VIEW_LIMITED_KINDS =
            Set.of(MediaFileKind.PAGE_IMAGE, MediaFileKind.PAGE_PDF, MediaFileKind.OBJECT_3D, MediaFileKind.OBJECT_3D_AUX);

    /** Kinds whose routes deliver downloads, which a license can make subject to a download ticket. */
    private static final Set<MediaFileKind> DOWNLOAD_TICKET_KINDS =
            Set.of(MediaFileKind.PAGE_PDF, MediaFileKind.MEDIA_DOWNLOAD, MediaFileKind.SOURCE, MediaFileKind.EXTERNAL_RESOURCE);

    /** Content server parameter that would add the path of the delivered file as Content-Location header. */
    static final String PROPERTY_DISCLOSE_CONTENT_LOCATION = "param:disclose-content-location";

    private static final String MSG_FORBIDDEN = "Access denied";
    private static final String MEDIA_TYPE_JSON_SUFFIX = "json";

    /**
     * Role of a bound resource method for the access decision.
     */
    enum RouteRole {
        /** Delivers file data; denied and view limited requests are rejected. */
        DATA,
        /** Delivers JSON image information; the resource answers denied requests with the authentication services. */
        INFO_JSON,
        /** Delivers image information in another format; denied requests are rejected. */
        INFO_OTHER,
        /** Redirects from the image root to its image information; not access checked. */
        ROOT_REDIRECT
    }

    /**
     * Checks whether the concurrent view limit of a record allows the request.
     */
    @FunctionalInterface
    public interface ViewLimitCheck {

        /**
         * Checks whether the record may be viewed by the request.
         *
         * @param pi record identifier
         * @param request current request
         * @return true if the record may be viewed
         */
        boolean allows(String pi, HttpServletRequest request);
    }

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private ResourceInfo resourceInfo;

    private final Supplier<MediaFileResolver> resolver;
    private final Supplier<MediaIndexLookup> lookup;
    private final ViewLimitCheck viewLimitCheck;

    /**
     * Creates a new MediaFileResolutionFilter instance that uses the search index of the application at the time of each request.
     */
    public MediaFileResolutionFilter() {
        this.resolver = MediaFileResolver::new;
        this.lookup = () -> new MediaIndexLookup(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP));
        this.viewLimitCheck = FilterTools::checkForConcurrentViewLimit;
    }

    /**
     * Creates a new MediaFileResolutionFilter instance for testing.
     *
     * @param servletRequest current request
     * @param resourceInfo matched resource
     * @param resolver media file resolver
     * @param lookup index lookup for page order redirects
     * @param viewLimitCheck concurrent view limit check
     */
    MediaFileResolutionFilter(HttpServletRequest servletRequest, ResourceInfo resourceInfo, MediaFileResolver resolver, MediaIndexLookup lookup,
            ViewLimitCheck viewLimitCheck) {
        this.servletRequest = servletRequest;
        this.resourceInfo = resourceInfo;
        this.resolver = () -> resolver;
        this.lookup = () -> lookup;
        this.viewLimitCheck = viewLimitCheck;
    }

    /**
     * Resolves the requested media file, decides access to it and stores the result in the request property {@link MediaFiles#PROPERTY}.
     *
     * @param request request context
     * @should abort 400 for invalid name
     * @should abort 404 for not found
     * @should abort 403 for denied
     * @should abort 503 when index unreachable
     * @should abort 500 without message for io exception
     * @should abort 400 for invalid pi
     * @should pass denied info json to resource
     * @should abort 403 for denied info xml
     * @should not deny root redirect
     * @should abort 400 for invalid name of root redirect
     * @should not apply view limit to info routes
     * @should abort 403 when concurrent view limit reached
     * @should abort 403 for page pdf without required download ticket
     * @should pass page pdf with required download ticket
     * @should abort 403 for every download kind without required download ticket
     * @should pass media download with required download ticket
     * @should not require download ticket for viewed kinds
     * @should redirect page order to encoded indexed name
     * @should redirect base name to indexed name
     * @should abort 404 if page order is unknown
     * @should abort 403 without location for page order of denied page
     * @should resolve redirect target with indexed name and same request
     * @should serve indexed name without extension without redirect
     * @should not redirect kinds other than page image and pdf
     * @should store resolved file as property
     * @should never disclose content location
     * @should read raw not decoded path parameter
     * @should pass decoded path parameters and resource method
     * @should assemble raw path of multi segment kinds
     * @should set iiif attributes and thumbnail compression
     * @should not set thumbnail compression for larger images
     * @should abort 404 if redirect target equals requested name
     * @should abort 404 if redirect uri cannot be built
     * @should abort 404 if indexed name of redirect target is invalid
     * @should hit session cache
     * @should deliver resolved file to bound resource
     * @should account for every file delivering route
     * @should only contain existing methods with reason
     * @should name existing path parameter
     * @should reject unresolvable name
     * @should be listed when delivering files
     * @should not decode or resolve client names outside media package
     * @should only find resources in api version packages
     * @should pass no file name for routes that name no file
     * @should abort 400 if file name parameter is missing
     * @should take language from path then query then locale
     * @should resolve external image without the host of the request
     * @should abort 403 for denied external image info json
     */
    @Override
    public void filter(ContainerRequestContext request) {
        Method method = resourceInfo.getResourceMethod();
        MediaFileBinding binding = MediaFileBindings.find(method, resourceInfo.getResourceClass()).orElse(null);
        if (binding == null) {
            logger.error("Media file resolution is not applicable to resource method {}", method);
            abort(request, Status.INTERNAL_SERVER_ERROR);
            return;
        }
        MediaFileKind kind = binding.kind();
        UriInfo uriInfo = request.getUriInfo();
        MultivaluedMap<String, String> rawParams = uriInfo.getPathParameters(false);
        Map<String, String> decodedParams = firstValues(uriInfo.getPathParameters(true));

        String pi = null;
        if (kind.recordScoped()) {
            pi = decodedParams.get(PARAM_PI);
            if (!PIValidator.validatePi(pi)) {
                abort(request, Status.BAD_REQUEST);
                return;
            }
        }
        setIiifAttributes(decodedParams);
        String rawParam = null;
        if (!MediaFileBinding.NO_FILE_NAME.equals(binding.param())) {
            rawParam = rawParam(kind, binding.param(), rawParams);
            if (rawParam == null) {
                abort(request, Status.BAD_REQUEST);
                return;
            }
        }
        String language = kind == MediaFileKind.TEI || kind == MediaFileKind.CMDI ? language(decodedParams, uriInfo, rawParam == null) : null;
        MediaRequest mediaRequest =
                new MediaRequest(pi, kind, rawParam, decodedParams, method, AccessContext.of(servletRequest), false, language);
        try {
            ResolvedMediaFile resolved;
            try {
                resolved = kind == MediaFileKind.EXTERNAL_IMAGE ? resolver.get().resolveExternalImage(mediaRequest)
                        : resolver.get().resolve(mediaRequest);
            } catch (MediaFileNotFoundException e) {
                Optional<String> indexedName = pageTarget(kind, pi, rawParam);
                if (indexedName.isEmpty()) {
                    throw e;
                }
                redirectToPage(request, uriInfo, binding.param(), indexedName.get(), mediaRequest);
                return;
            }
            accept(request, kind, method, resolved);
        } catch (InvalidMediaFileNameException e) {
            logger.debug("Invalid media file name requested: {}", e.getMessage());
            abort(request, Status.BAD_REQUEST);
        } catch (MediaFileNotFoundException e) {
            abort(request, Status.NOT_FOUND);
        } catch (IndexUnreachableException e) {
            logger.error("Media file cannot be resolved, index unreachable: {}", e.getMessage());
            abort(request, Status.SERVICE_UNAVAILABLE);
        } catch (DAOException | PresentationException | IOException e) {
            logger.error("Media file cannot be resolved: {}", e.getMessage());
            abort(request, Status.INTERNAL_SERVER_ERROR);
        }
    }

    private void accept(ContainerRequestContext request, MediaFileKind kind, Method method, ResolvedMediaFile resolved) {
        request.setProperty(MediaFiles.PROPERTY, resolved);
        request.setProperty(PROPERTY_DISCLOSE_CONTENT_LOCATION, Boolean.FALSE.toString());
        if (resolved.pi() != null) {
            servletRequest.setAttribute(FilterTools.ATTRIBUTE_PI, resolved.pi());
        }
        servletRequest.setAttribute(FilterTools.ATTRIBUTE_FILENAME,
                String.join(String.valueOf(FilterTools.FILE_NAME_SEPARATOR), resolved.indexedNames()));

        RouteRole role = role(method);
        if (role == RouteRole.ROOT_REDIRECT || role == RouteRole.INFO_JSON && kind != MediaFileKind.EXTERNAL_IMAGE) {
            return;
        }
        if (!resolved.granted()) {
            abort(request, Status.FORBIDDEN);
            return;
        }
        if (role == RouteRole.DATA) {
            if (VIEW_LIMITED_KINDS.contains(kind) && !viewLimitCheck.allows(resolved.pi(), servletRequest)) {
                abort(request, Status.FORBIDDEN);
                return;
            }
            if (DOWNLOAD_TICKET_KINDS.contains(kind) && resolved.access().isDownloadTicketRequired()
                    && !AccessConditionUtils.isHasDownloadTicket(resolved.pi(), servletRequest.getSession(false))) {
                abort(request, Status.FORBIDDEN);
                return;
            }
            if (kind == MediaFileKind.PAGE_IMAGE && FilterTools.isThumbnail(servletRequest)) {
                ImageRequestFilter.addThumbnailCompression(request);
            }
        }
    }

    /**
     * Returns the role of a bound resource method.
     *
     * @param method resource method; may be null
     * @return the role; {@link RouteRole#DATA} for methods without {@link ImageInfoBinding}
     * @should treat only redirecting image information methods without own path as root redirect
     */
    static RouteRole role(Method method) {
        if (method == null || !method.isAnnotationPresent(ImageInfoBinding.class)) {
            return RouteRole.DATA;
        }
        if (!method.isAnnotationPresent(Path.class)) {
            return RouteRole.ROOT_REDIRECT;
        }
        Produces produces = method.getAnnotation(Produces.class);
        if (produces != null && Arrays.stream(produces.value()).anyMatch(type -> type.toLowerCase(Locale.ROOT).contains(MEDIA_TYPE_JSON_SUFFIX))) {
            return RouteRole.INFO_JSON;
        }
        return RouteRole.INFO_OTHER;
    }

    /**
     * Replaces the body of error responses of bound routes by the fixed message of their status and removes the Content-Location header.
     *
     * @param request request context
     * @param response response context
     * @should replace error body and remove content location
     * @should keep successful responses
     * @should keep info json with auth services and sanitize its errors
     * @should not disclose server paths
     */
    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) {
        int status = response.getStatus();
        if (status < Status.BAD_REQUEST.getStatusCode()) {
            return;
        }
        response.getHeaders().remove(HttpHeaders.CONTENT_LOCATION);
        response.setEntity(errorMessage(status), new Annotation[0], MediaType.APPLICATION_JSON_TYPE);
    }

    private static Map<String, String> firstValues(MultivaluedMap<String, String> params) {
        Map<String, String> ret = new HashMap<>();
        if (params != null) {
            params.forEach((name, values) -> {
                if (values != null && !values.isEmpty() && values.get(0) != null) {
                    ret.put(name, values.get(0));
                }
            });
        }
        return ret;
    }

    private void setIiifAttributes(Map<String, String> decodedParams) {
        for (String name : IIIF_PARAMETERS) {
            String value = decodedParams.get(name);
            if (value != null) {
                servletRequest.setAttribute(ATTRIBUTE_PREFIX_IIIF + name, value);
            }
        }
    }

    /**
     * Returns the requested language: the path parameter <code>lang</code>, else the query parameter <code>lang</code>, else the language of the
     * request locale for routes that name no file, or of the viewer locale of the session for file routes.
     */
    private String language(Map<String, String> decodedParams, UriInfo uriInfo, boolean recordLevel) {
        String ret = decodedParams.get(PARAM_LANGUAGE);
        MultivaluedMap<String, String> queryParams = uriInfo.getQueryParameters(true);
        if (ret == null && queryParams != null) {
            ret = queryParams.getFirst(PARAM_LANGUAGE);
        }
        if (ret == null) {
            Locale locale = recordLevel && servletRequest != null ? servletRequest.getLocale() : BeanUtils.getLocale();
            ret = locale != null ? locale.getLanguage() : null;
        }
        return ret;
    }

    /**
     * Returns the raw file name parameter in the form {@link MediaRequest#rawParam()} expects for the kind.
     *
     * @param kind requested kind
     * @param param name of the file name path parameter
     * @param rawParams raw path parameters
     * @return the raw parameter; null if the file name parameter is missing
     */
    static String rawParam(MediaFileKind kind, String param, MultivaluedMap<String, String> rawParams) {
        List<String> names = switch (kind) {
            case OBJECT_3D_AUX -> List.of(param, PARAM_SUBFOLDER, PARAM_SUBSUBFOLDER, PARAM_AUX_FILENAME);
            case EXTERNAL_RESOURCE -> List.of(PARAM_TASK_ID, param);
            case TEMP_MEDIA -> List.of(PARAM_FOLDER, param);
            default -> List.of(param);
        };
        if (rawParams.getFirst(param) == null) {
            return null;
        }
        StringJoiner ret = new StringJoiner("/");
        for (String name : names) {
            String value = rawParams.getFirst(name);
            if (value != null) {
                ret.add(value);
            }
        }
        return ret.toString();
    }

    /**
     * Returns the indexed name of a page requested by page order or base name.
     *
     * @return the indexed name; empty if the request does not name a page that way
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     */
    private Optional<String> pageTarget(MediaFileKind kind, String pi, String rawParam) throws IndexUnreachableException, PresentationException {
        if (kind != MediaFileKind.PAGE_IMAGE && kind != MediaFileKind.PAGE_PDF || rawParam == null) {
            return Optional.empty();
        }
        String name;
        try {
            name = MediaFileName.canonicalize(rawParam);
        } catch (InvalidMediaFileNameException e) {
            return Optional.empty();
        }
        if (name.indexOf('.') >= 0) {
            return Optional.empty();
        }
        Optional<String> indexedName;
        if (name.matches("\\d+")) {
            try {
                indexedName = lookup.get().findFileNameByOrder(pi, Integer.parseInt(name));
            } catch (NumberFormatException e) {
                indexedName = Optional.empty();
            }
        } else {
            indexedName = lookup.get().findFileNameByBaseName(pi, name);
        }
        if (indexedName.isPresent() && indexedName.get().equals(name)) {
            // the exact lookup did not deliver this name, so redirecting to it would loop
            return Optional.empty();
        }
        return indexedName;
    }

    /**
     * Redirects a page requested by page order or base name to its indexed name if access to the file of that name is granted to the same
     * request, and rejects it with 403 otherwise, so that the indexed names of denied pages are not disclosed. A required download ticket is
     * not part of this decision; the request to the redirect target checks it.
     *
     * @throws MediaFileNotFoundException if the file of the indexed name is not found, its name is not valid for the route or the redirect
     *             cannot be built
     * @throws DAOException if access cannot be decided
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @throws IOException if the file cannot be resolved
     */
    private void redirectToPage(ContainerRequestContext request, UriInfo uriInfo, String param, String indexedName, MediaRequest mediaRequest)
            throws DAOException, IndexUnreachableException, PresentationException, IOException {
        MediaRequest target = new MediaRequest(mediaRequest.pi(), mediaRequest.kind(), URLEncoder.encode(indexedName, StandardCharsets.UTF_8),
                mediaRequest.decodedPathParams(), mediaRequest.resourceMethod(), mediaRequest.access(), mediaRequest.imageInfo(),
                mediaRequest.language());
        boolean granted;
        try {
            granted = resolver.get().resolve(target).granted();
        } catch (InvalidMediaFileNameException e) {
            // The name comes from the index, not from the client
            throw new MediaFileNotFoundException("indexed name is not valid for the route");
        }
        if (!granted) {
            abort(request, Status.FORBIDDEN);
            return;
        }
        URI location;
        try {
            location = redirectUri(uriInfo, param, indexedName);
        } catch (IllegalArgumentException e) {
            logger.warn("Redirect to the indexed file name cannot be built: {}", e.getMessage());
            throw new MediaFileNotFoundException("redirect cannot be built");
        }
        request.abortWith(Response.status(Status.FOUND).location(location).build());
    }

    /**
     * Builds the request url from the route template with the file name parameter replaced by the URL-encoded indexed name.
     */
    private URI redirectUri(UriInfo uriInfo, String param, String indexedName) {
        UriBuilder builder = uriInfo.getBaseUriBuilder().path(resourceInfo.getResourceClass());
        Method method = resourceInfo.getResourceMethod();
        if (method != null && method.isAnnotationPresent(Path.class)) {
            builder.path(method);
        }
        Map<String, Object> values = new HashMap<>(firstValues(uriInfo.getPathParameters(false)));
        values.put(param, URLEncoder.encode(indexedName, StandardCharsets.UTF_8));
        return builder.replaceQuery(uriInfo.getRequestUri().getRawQuery()).buildFromEncodedMap(values);
    }

    private static void abort(ContainerRequestContext request, Status status) {
        request.abortWith(Response.status(status).type(MediaType.APPLICATION_JSON).entity(errorMessage(status.getStatusCode())).build());
    }

    /**
     * Returns the error body of a status; its message never depends on the request.
     */
    private static ErrorMessage errorMessage(int status) {
        String message = switch (status) {
            case 400 -> "Invalid request";
            case 403 -> MSG_FORBIDDEN;
            case 404 -> "File not found";
            case 503 -> "Service unavailable";
            default -> Optional.ofNullable(Status.fromStatusCode(status)).map(Status::getReasonPhrase).orElse("Error");
        };
        return new ErrorMessage(status, message);
    }
}
