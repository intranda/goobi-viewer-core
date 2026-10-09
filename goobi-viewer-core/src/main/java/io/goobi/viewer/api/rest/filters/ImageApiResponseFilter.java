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

import org.apache.commons.lang3.StringUtils;

import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.image.v3.ImageInformation3;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerBinding;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.ext.Provider;

/**
 * Sets the Content-Type header of image and image information responses and adds the IIIF profile link header.
 *
 * @author Florian Alpers
 */
@Provider
@ContentServerBinding
public class ImageApiResponseFilter implements ContainerResponseFilter {

    private static final String MEDIA_TYPE_APPLICATION_JSONLD = "application/ld+json";
    private static final String JSON_LD_PROFILE_LINK_HEADER_IIIF2 = "<http://iiif.io/api/image/2/level2.json>;rel=\"profile\"";
    private static final String JSON_LD_PROFILE_LINK_HEADER_IIIF3 = "<http://iiif.io/api/image/3/level2.json>;rel=\"profile\"";
    private static final String IIIF3_INFO_CONTENT_TYPE = "application/ld+json;profile=\"http://iiif.io/api/image/3/context.json\"";

    /**
     * Sets the Content-Type header and adds the IIIF profile link header for json and image responses.
     *
     * @param requestContext the request context
     * @param responseContext the response context
     * @throws IOException never thrown; declared by the filter interface
     * @should add the iiif 2 profile link for iiif 2 image information
     * @should add the iiif 3 profile link and json ld content type for iiif 3 image information
     * @should set json ld content type when only json ld is accepted
     * @should set json content type when json is accepted
     * @should set the content type implied by the file extension for image responses
     * @should leave responses that are neither json nor image untouched
     */
    @Override
    public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext) throws IOException {
        String contentTypeHeader = responseContext.getHeaderString("Content-Type");
        if (contentTypeHeader != null && contentTypeHeader.toLowerCase().contains("json")) {
            addProfileLinkHeader(responseContext);
            setJsonContentType(requestContext, responseContext);
        } else if (contentTypeHeader != null && contentTypeHeader.toLowerCase().startsWith("image")) {
            addProfileLinkHeader(responseContext);
            setImageContentType(requestContext, responseContext);
        }
    }

    private static void addProfileLinkHeader(ContainerResponseContext response) {
        Object entity = response.getEntity();
        if (entity != null && entity.getClass().equals(ImageInformation.class)) {
            response.getHeaders().add("Link", JSON_LD_PROFILE_LINK_HEADER_IIIF2);
        } else {
            response.getHeaders().add("Link", JSON_LD_PROFILE_LINK_HEADER_IIIF3);
        }
    }

    private static void setJsonContentType(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
        String acceptHeader = requestContext.getHeaderString("Accept");
        Object entity = responseContext.getEntity();
        if (entity != null && entity.getClass().equals(ImageInformation3.class)) {
            // IIIF 3 image information is always delivered as JSON-LD
            setContentType(IIIF3_INFO_CONTENT_TYPE, responseContext);
        } else if (acceptHeader != null && acceptHeader.contains(MEDIA_TYPE_APPLICATION_JSONLD)
                && !acceptHeader.contains(MediaType.APPLICATION_JSON)) {
            setContentType(MEDIA_TYPE_APPLICATION_JSONLD, responseContext);
        } else {
            setContentType(MediaType.APPLICATION_JSON, responseContext);
        }
    }

    private static void setImageContentType(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
        ImageFileFormat format = ImageFileFormat.getImageFileFormatFromFileExtension(requestContext.getUriInfo().getPath());
        if (format != null) {
            setContentType(format.getMimeType(), responseContext);
        }
    }

    private static void setContentType(String type, ContainerResponseContext responseContext) {
        if (StringUtils.isNotBlank(type)) {
            responseContext.getHeaders().remove("Content-Type");
            responseContext.getHeaders().add("Content-Type", type);
        }
    }
}
