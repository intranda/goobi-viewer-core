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
package io.goobi.viewer.api.rest.resourcebuilders;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.jaxrs.DeliveryOptions;
import de.unigoettingen.sub.commons.contentlib.jaxrs.IiifDelivery;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Connects the image resources of the viewer to the shared {@link IiifDelivery} of the content server.
 *
 * <p>
 * Adds what only the viewer knows: the access error stored by the request filters, the {@code param:*} properties of the filters and the
 * requested IIIF version. Jersey creates a resource before the post-match filters run, so these are only visible once a resource
 * method is called; this class therefore builds the {@link DeliveryOptions} anew on every call. The services are created on first use, so a
 * missing cache manager only fails where a service actually needs it.
 */
public class ImageDeliverySupport {

    /** Request attribute in which request filters store an access error. */
    public static final String REQUEST_ATTRIBUTE_ERROR = "error";

    /** Request parameter or attribute that selects the IIIF Image API version. */
    public static final String IIIF_VERSION = "iiif_version";

    private static final String PROPERTY_PREFIX_PARAMETER = "param:";

    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final ContainerRequestContext context;
    private final ContentServerCacheManager cacheManager;
    private final Set<String> allowedParameters;

    private IiifDelivery delivery;

    /**
     * Creates a new ImageDeliverySupport instance without a servlet response.
     *
     * <p>
     * Stores the request objects only; reads nothing from them until a method is called. Without a servlet response, the Content-Location header of
     * image information, pdf and redirect responses and the early Content-Type header of image responses are not written.
     *
     * @param request servlet request, may be null
     * @param context JAX-RS request context
     * @param cacheManager content server cache manager, may be null as long as no service needs it
     * @should defer the use of a missing cache manager until a service is needed
     */
    public ImageDeliverySupport(HttpServletRequest request, ContainerRequestContext context, ContentServerCacheManager cacheManager) {
        this(request, null, context, cacheManager);
    }

    /**
     * Creates a new ImageDeliverySupport instance that also writes headers to the servlet response.
     *
     * <p>
     * Stores the request objects only; reads nothing from them until a method is called. Only the request parameters in
     * {@link IcsParameterAllowlistRequest#IMAGE_AND_PDF_PARAMETERS} reach the content server.
     *
     * @param request servlet request, may be null
     * @param response servlet response for headers of methods that do not return a {@link Response}, may be null
     * @param context JAX-RS request context
     * @param cacheManager content server cache manager, may be null as long as no service needs it
     */
    public ImageDeliverySupport(HttpServletRequest request, HttpServletResponse response, ContainerRequestContext context,
            ContentServerCacheManager cacheManager) {
        this(request, response, context, cacheManager, IcsParameterAllowlistRequest.IMAGE_AND_PDF_PARAMETERS);
    }

    /**
     * Creates a new ImageDeliverySupport instance that passes only the given request parameters to the content server.
     *
     * <p>
     * Stores the request objects only; reads nothing from them until a method is called.
     *
     * @param request servlet request, may be null
     * @param response servlet response for headers of methods that do not return a {@link Response}, may be null
     * @param context JAX-RS request context
     * @param cacheManager content server cache manager, may be null as long as no service needs it
     * @param allowedParameters names of the request parameters the content server may read; see {@link IcsParameterAllowlistRequest}
     */
    public ImageDeliverySupport(HttpServletRequest request, HttpServletResponse response, ContainerRequestContext context,
            ContentServerCacheManager cacheManager, Set<String> allowedParameters) {
        this.request = request;
        this.response = response;
        this.context = context;
        this.cacheManager = cacheManager;
        this.allowedParameters = Set.copyOf(allowedParameters);
    }

    /**
     * Returns the query parameters of the request merged with the {@code param:*} properties set by request filters.
     *
     * @return a new map; without a servlet request only the filter properties
     * @should read filter properties set after construction
     * @should pass only allowed request parameters
     */
    public Map<String, String> parameters() {
        return new HashMap<>(delivery().parameters(options()));
    }

    /**
     * Throws the access error a request filter stored in the request attribute {@value #REQUEST_ATTRIBUTE_ERROR}, if any.
     *
     * @throws ContentLibException the stored exception itself, or a ContentLibException wrapping or describing any other stored value
     * @should wrap an access error that is not a content library exception
     */
    public void throwAccessError() throws ContentLibException {
        Object error = request == null ? null : request.getAttribute(REQUEST_ATTRIBUTE_ERROR);
        if (error instanceof ContentLibException e) {
            throw e;
        } else if (error instanceof Throwable t) {
            throw new ContentLibException(t);
        } else if (error != null) {
            throw new ContentLibException(error.toString());
        }
    }

    /**
     * Checks whether the request asks for the IIIF Image API 3, first by request parameter, then by request attribute {@value #IIIF_VERSION}.
     *
     * @return true if the requested version starts with "3"
     * @should read the iiif version from the request parameter before the request attribute
     */
    public boolean isIiif3() {
        return isIiif3(request);
    }

    /**
     * Checks whether a request asks for the IIIF Image API 3, first by request parameter, then by request attribute {@value #IIIF_VERSION}.
     *
     * @param request servlet request, may be null
     * @return true if the requested version starts with "3"
     */
    public static boolean isIiif3(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String version = request.getParameter(IIIF_VERSION);
        if (StringUtils.isBlank(version)) {
            version = (String) request.getAttribute(IIIF_VERSION);
        }
        return StringUtils.isNotBlank(version) && version.startsWith("3");
    }

    /**
     * Redirects to the info.json below the given resource uri.
     *
     * @param resourceUri public uri of the image
     * @return a 303 response
     */
    public Response redirectToInfo(URI resourceUri) {
        return delivery().redirectToInfo(resourceUri);
    }

    /**
     * Renders an image transformation described by IIIF path parameters; see {@link IiifDelivery#image(URI, IiifImageParameters, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param iiif IIIF path parameters
     * @return a 200 response streaming the image, or a 304 response
     * @throws ContentLibException if access is denied, a parameter is invalid or the source does not exist
     * @should throw an access error set by a filter after construction before checking that the image exists
     * @should use filter properties and attributes set after construction
     */
    public Response image(URI imageUri, IiifImageParameters iiif) throws ContentLibException {
        return delivery().image(imageUri, iiif, options());
    }

    /**
     * Returns the image information of an image in the requested IIIF version; see
     * {@link IiifDelivery#imageInformation(URI, URI, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param resourceUri public uri of the image, used as id
     * @return the image information
     * @throws ContentLibException if access is denied, the source does not exist or cannot be read
     * @should throw a stored access error
     */
    public ImageInformation imageInformation(URI imageUri, URI resourceUri) throws ContentLibException {
        return delivery().imageInformation(imageUri, resourceUri, options());
    }

    /**
     * Returns the IIIF 2 image information of an image for info.xml; see {@link IiifDelivery#imageInformationForXml(URI, URI, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param resourceUri public uri of the image, used as id
     * @return the image information
     * @throws ContentLibException if access is denied, the source does not exist or cannot be read
     */
    public ImageInformation imageInformationForXml(URI imageUri, URI resourceUri) throws ContentLibException {
        return delivery().imageInformationForXml(imageUri, resourceUri, options());
    }

    /**
     * Renders an image as a one page pdf; see {@link IiifDelivery#pdf(URI, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @return streaming output that renders the pdf when it is written
     * @throws ContentLibException if access is denied, the request is invalid or the sources do not exist
     */
    public StreamingOutput pdf(URI imageUri) throws ContentLibException {
        return delivery().pdf(imageUri, options());
    }

    /**
     * Copies the original file of an image; see {@link IiifDelivery#originalFile(URI, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @return streaming output that copies the file when it is written
     * @throws ContentLibException if access is denied, the uri is invalid or the file does not exist
     */
    public StreamingOutput originalFile(URI imageUri) throws ContentLibException {
        return delivery().originalFile(imageUri, options());
    }

    /**
     * Returns the explicitly requested width of an IIIF size parameter.
     *
     * @param size IIIF size parameter
     * @return the width, or empty if the size is invalid or does not name a width
     * @should return the explicit width of a valid size and empty otherwise
     */
    public static Optional<Integer> requestedWidth(String size) {
        return IiifDelivery.requestedWidth(size);
    }

    private IiifDelivery delivery() {
        if (delivery == null) {
            HttpServletRequest allowlisted = request == null ? null : new IcsParameterAllowlistRequest(request, allowedParameters);
            delivery = new IiifDelivery(allowlisted, response, context == null ? null : context.getUriInfo(), cacheManager, this::throwAccessError);
        }
        return delivery;
    }

    /** Built on every call, because filters set the properties and attributes after this instance is created. */
    private DeliveryOptions options() {
        return new DeliveryOptions(isIiif3(), null, filterParameters());
    }

    private Map<String, String> filterParameters() {
        Map<String, String> parameters = new HashMap<>();
        if (context != null) {
            for (String name : context.getPropertyNames()) {
                if (name.startsWith(PROPERTY_PREFIX_PARAMETER) && context.getProperty(name) instanceof String value) {
                    parameters.put(name.substring(PROPERTY_PREFIX_PARAMETER.length()), value);
                }
            }
        }
        return parameters;
    }
}
