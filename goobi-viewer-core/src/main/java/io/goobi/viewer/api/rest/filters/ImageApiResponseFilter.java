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

import de.unigoettingen.sub.commons.contentlib.jaxrs.IiifResponseHeaders;
import io.goobi.viewer.api.rest.bindings.ContentBinding;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;

/**
 * Adds the IIIF Image API headers to the responses of the content endpoints; see {@link IiifResponseHeaders}.
 *
 * <p>
 * Responses that are not image information carry the profile of the IIIF version the request asks for, as decided by
 * {@link ImageDeliverySupport#isIiif3(HttpServletRequest)}.
 */
@Provider
@ContentBinding
public class ImageApiResponseFilter extends IiifResponseHeaders {

    @Context
    private HttpServletRequest servletRequest;

    /** Creates an instance whose servlet request is injected by the container. */
    public ImageApiResponseFilter() {
    }

    /**
     * Creates an instance for the given servlet request.
     *
     * @param servletRequest servlet request of the response
     */
    public ImageApiResponseFilter(HttpServletRequest servletRequest) {
        this.servletRequest = servletRequest;
    }

    @Override
    protected boolean isIiif3(ContainerRequestContext requestContext) {
        return ImageDeliverySupport.isIiif3(servletRequest);
    }
}
