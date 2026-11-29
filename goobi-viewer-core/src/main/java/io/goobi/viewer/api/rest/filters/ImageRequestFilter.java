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
package io.goobi.viewer.api.rest.filters;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.api.rest.bindings.ImageBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.servlets.utils.ServletUtils;
import io.goobi.viewer.solr.SolrSearchIndex;
import jakarta.annotation.Priority;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

/**
 * JAX-RS request filter for IIIF Image API requests. Does two things:
 * <ol>
 * <li>Forwards requests referencing a page order number to the request with the resolved filename</li>
 * <li>Sets image delivery parameters in the request context</li>
 * </ol>
 */
@Provider
@ImageBinding
@Priority(FilterTools.PRIORITY_REDIRECT)
public class ImageRequestFilter implements ContainerRequestFilter {

    private static final Logger logger = LogManager.getLogger(ImageRequestFilter.class);

    private static final String PROPERTY_DISCLOSE_CONTENT_LOCATION = "param:disclose-content-location";

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private ResourceInfo resourceInfo;

    private final SolrSearchIndex searchIndex;

    public ImageRequestFilter() {
        super();
        this.searchIndex = DataManager.getInstance().getSearchIndex();
    }

    public ImageRequestFilter(HttpServletRequest servletRequest, SolrSearchIndex searchIndex) {
        this(servletRequest, null, searchIndex);
    }

    /**
     * Creates a new ImageRequestFilter instance for testing.
     *
     * @param servletRequest current request
     * @param resourceInfo matched resource; may be null
     * @param searchIndex search index for page order redirects
     */
    ImageRequestFilter(HttpServletRequest servletRequest, ResourceInfo resourceInfo, SolrSearchIndex searchIndex) {
        super();
        this.servletRequest = servletRequest;
        this.resourceInfo = resourceInfo;
        this.searchIndex = searchIndex;
    }

    /**
     * Redirects requests that reference a page order number to the request with the resolved filename and sets the image delivery parameters.
     *
     * @param request the container request context
     * @throws IOException if the filename lookup fails
     * <p>Routes bound with {@link MediaFileBinding} are redirected by the media file resolution, which looks names up without query syntax;
     * this filter only sets their delivery parameters.
     *
     * @should abort with 302 and resolved filename when filename is a page number
     * @should not look up names of media file routes
     * @should never disclose content location of local files
     */
    @Override
    public void filter(ContainerRequestContext request) throws IOException {

        String pi = (String) servletRequest.getAttribute(FilterTools.ATTRIBUTE_PI);
        String imageName = (String) servletRequest.getAttribute(FilterTools.ATTRIBUTE_FILENAME);

        String redirectURI = isMediaFileRoute() ? null : forwardToCanonicalUrl(pi, imageName, servletRequest);
        if (redirectURI != null) {
            //if page order is given for image filename, redirect to url with correct filename
            try {
                request.abortWith(Response.status(Response.Status.FOUND).location(new URI(redirectURI)).build());
            } catch (URISyntaxException e) {
                logger.error("Invalid redirect URI '{}': {}", redirectURI, e.getMessage());
            }
            return;
        }
        // Use the session independent checks: going through the session scoped ImageDeliveryBean would create a session per request
        if (!MediaDeliveryHandlers.isUnrestrictedUrl(imageName, ServletUtils.getServletPathWithHostAsUrlFromRequest(servletRequest),
                DataManager.getInstance().getConfiguration())) {
            //filtering for accessConditions is done in AccessConditionRequestFilter
            setRequestParameter(request, FilterTools.isThumbnail(servletRequest));
        }
        if (!isRemoteSource(imageName)) {
            request.setProperty(PROPERTY_DISCLOSE_CONTENT_LOCATION, Boolean.FALSE.toString());
        }
    }

    private boolean isMediaFileRoute() {
        if (resourceInfo == null) {
            return false;
        }
        Method method = resourceInfo.getResourceMethod();
        Class<?> resourceClass = resourceInfo.getResourceClass();
        return method != null && method.isAnnotationPresent(MediaFileBinding.class)
                || resourceClass != null && resourceClass.isAnnotationPresent(MediaFileBinding.class);
    }

    /**
     * @param request the container request context to modify
     */
    public static void addThumbnailCompression(ContainerRequestContext request) {
        request.setProperty("param:compression", "85");
    }

    /**
     * forwardToCanonicalUrl.
     *
     * @param pi persistent identifier of the record
     * @param imageName image filename or page order number to resolve
     * @param request incoming HTTP request to update with resolved filename
     * @return the redirect URI if a redirect is needed, or null otherwise.
     * @throws java.io.IOException if any.
     * @should return null and not throw when numeric image order exceeds Integer range
     */
    public String forwardToCanonicalUrl(String pi, String imageName, HttpServletRequest request)
            throws IOException {
        if (StringUtils.isNotBlank(imageName) && !imageName.contains(".")) {
            try {
                Optional<String> filename = searchIndex.getFilename(pi, imageName);

                if (filename.isPresent()) {
                    request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, filename.get());
                    return StringTools.replaceLast(request.getRequestURI(), "/" + imageName + "/", "/" + filename.get() + "/");
                } else if (imageName.matches("\\d+")) {
                    filename = DataManager.getInstance().getSearchIndex().getFilename(pi, Integer.parseInt(imageName));
                    if (filename.isPresent()) {
                        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, filename.get());
                        return request.getRequestURI().replace("/" + imageName + "/", "/" + filename.get() + "/");
                    }
                }
            } catch (NumberFormatException e) {
                // Malformed numeric page order from the client (e.g. crawler/scanner requests
                // with values > Integer.MAX_VALUE such as ms-epoch timestamps). The \d+ regex
                // upstream lets these through but Integer.parseInt overflows. Demoted from
                // ERROR to DEBUG to stop log spam from bogus public requests.
                logger.debug("Image order '{}' for pi {} is not a valid page order number", imageName, pi);
            } catch (PresentationException | IndexUnreachableException e) {
                // Real backend failure — keep visible but include exception type/message for
                // diagnostics (previously the cause was swallowed).
                logger.warn("Unable to resolve image file for image order {} and pi {}: {}", imageName, pi, e.toString());
            }
        }
        return null;

    }

    /**
     * @param request the container request context to modify
     * @param isThumb whether the request is for a thumbnail image
     */
    private static void setRequestParameter(ContainerRequestContext request, boolean isThumb) {
        if (isThumb) {
            request.setProperty("param:compression", "85");
        }
        Integer maxWidth = DataManager.getInstance().getConfiguration().getViewerMaxImageWidth();
        request.setProperty("param:maxWidth", maxWidth.toString());

        Integer maxHeight = DataManager.getInstance().getConfiguration().getViewerMaxImageHeight();
        request.setProperty("param:maxHeight", maxHeight.toString());

        if (!DataManager.getInstance().getConfiguration().isDiscloseImageContentLocation()) {
            request.setProperty(PROPERTY_DISCLOSE_CONTENT_LOCATION, Boolean.FALSE.toString());
        }
    }

    /**
     * Checks whether the image of a request is read from an http(s) url. Only the location of such an image may be disclosed; the location of a
     * file of the viewer is a server path.
     *
     * @param imageName image file name or url of the request; may be null
     * @return true if the image name is an http or https url
     * @should accept http urls only
     */
    static boolean isRemoteSource(String imageName) {
        return imageName != null && (Strings.CI.startsWith(imageName, "http:") || Strings.CI.startsWith(imageName, "https:"));
    }

}
