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

import org.apache.commons.lang3.Strings;

import io.goobi.viewer.api.rest.bindings.ImageBinding;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers;
import io.goobi.viewer.servlets.utils.ServletUtils;
import jakarta.annotation.Priority;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;

/**
 * JAX-RS request filter for IIIF Image API requests. Sets the image delivery parameters in the request context.
 *
 * <p>Names that are page orders or base names of record images are redirected to the indexed name by the media file resolution of the record
 * image routes; this filter never looks names up.
 */
@Provider
@ImageBinding
@Priority(FilterTools.PRIORITY_REDIRECT)
public class ImageRequestFilter implements ContainerRequestFilter {

    private static final String PROPERTY_DISCLOSE_CONTENT_LOCATION = "param:disclose-content-location";

    @Context
    private HttpServletRequest servletRequest;

    /**
     * Creates a new ImageRequestFilter instance.
     */
    public ImageRequestFilter() {
        super();
    }

    /**
     * Creates a new ImageRequestFilter instance for testing.
     *
     * @param servletRequest current request
     */
    ImageRequestFilter(HttpServletRequest servletRequest) {
        super();
        this.servletRequest = servletRequest;
    }

    /**
     * Sets the image delivery parameters.
     *
     * @param request the container request context
     * @should never look up or redirect names
     * @should never disclose content location of local files
     */
    @Override
    public void filter(ContainerRequestContext request) {
        String imageName = (String) servletRequest.getAttribute(FilterTools.ATTRIBUTE_FILENAME);
        // Use the session independent checks: going through the session scoped ImageDeliveryBean would create a session per request
        if (!MediaDeliveryHandlers.isUnrestrictedUrl(imageName, ServletUtils.getServletPathWithHostAsUrlFromRequest(servletRequest),
                DataManager.getInstance().getConfiguration())) {
            setRequestParameter(request, FilterTools.isThumbnail(servletRequest));
        }
        if (!isRemoteSource(imageName)) {
            request.setProperty(PROPERTY_DISCLOSE_CONTENT_LOCATION, Boolean.FALSE.toString());
        }
    }

    /**
     * Sets the compression of thumbnails.
     *
     * @param request the container request context to modify
     */
    public static void addThumbnailCompression(ContainerRequestContext request) {
        request.setProperty("param:compression", "85");
    }

    /**
     * Sets the compression of thumbnails and the maximum image size.
     *
     * <p>The content location is never disclosed: image routes send no Content-Location header, so the configuration switch
     * <code>discloseContentLocation</code> has no effect.
     *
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
     * Checks whether the image of a request is read from an http(s) url. For all other images the content server is told explicitly not to
     * disclose their location, which is a server path; the location of an http(s) image is not disclosed either, since image routes send no
     * Content-Location header.
     *
     * @param imageName image file name or url of the request; may be null
     * @return true if the image name is an http or https url
     * @should accept http urls only
     */
    static boolean isRemoteSource(String imageName) {
        return imageName != null && (Strings.CI.startsWith(imageName, "http:") || Strings.CI.startsWith(imageName, "https:"));
    }

}
