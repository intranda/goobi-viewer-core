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
package io.goobi.viewer.api.rest.v1.records.media;

import static io.goobi.viewer.api.rest.v1.ApiUrls.MEDIA_TYPE_APPLICATION_JSONLD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_FOOTER;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_FOOTER_IIIF;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;

import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotImplementedException;
import de.unigoettingen.sub.commons.contentlib.servlet.controller.GetImageAction;
import de.unigoettingen.sub.commons.contentlib.servlet.model.FooterRequest;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ContentBinding;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Serves the watermark footer that is placed below record images.
 *
 * <p>The footer is the same for every image; the record identifier and filename in the path are not evaluated.
 *
 * @author Florian Alpers
 */
@Path(RECORDS_FILES_FOOTER)
@ContentBinding
@CORSBinding
public class RecordFilesFooterResource {

    private final ContainerRequestContext context;
    private final HttpServletRequest request;
    private final ContentServerCacheManager cacheManager;

    /**
     * @param context JAX-RS container request context
     * @param request incoming HTTP servlet request
     * @param pi persistent identifier of the record
     * @param filename filename of the image file
     * @param cacheManager content server cache manager
     */
    public RecordFilesFooterResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request,
            @Parameter(description = "Persistent identifier of the record") @PathParam("pi") String pi,
            @Parameter(description = "Filename of the image") @PathParam("filename") String filename,
            @Context ContentServerCacheManager cacheManager) {
        this.context = context;
        this.request = request;
        this.cacheManager = cacheManager;
    }

    /**
     * Redirects to the {@code info.json} url of this footer resource.
     *
     * @return a 303 redirect response
     * @throws ContentLibException if the redirect URI cannot be constructed
     * @should redirect to the info json url of the footer resource
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        return Response.seeOther(resolve("/info.json")).build();
    }

    /**
     * Renders the watermark footer for an image of the given size.
     *
     * @param region IIIF region
     * @param size IIIF size of the image the footer is placed below
     * @param rotation IIIF rotation
     * @param quality IIIF quality
     * @param format output format
     * @return streaming output that writes the rendered footer
     * @throws IllegalRequestException if any of the parameters is invalid
     * @throws ServiceNotImplementedException if the requested operation is not implemented
     */
    @GET
    @Path(RECORDS_FILES_FOOTER_IIIF)
    @Produces({ "image/jpg", "image/png", "image/tif" })
    public StreamingOutput getImage(@PathParam("region") String region, @PathParam("size") String size, @PathParam("rotation") String rotation,
            @PathParam("quality") String quality, @PathParam("format") String format)
            throws IllegalRequestException, ServiceNotImplementedException {
        Map<String, String> parameters = new ImageDeliverySupport(request, context, cacheManager).parameters();
        FooterRequest footerRequest = FooterRequest.fromIiifParameters(0L, region, size, rotation, quality, format, parameters);
        return output -> {
            try {
                new GetImageAction(cacheManager).writeFooter(footerRequest, output);
            } catch (ContentLibException e) {
                throw new WebApplicationException(e);
            }
        };
    }

    /**
     * Redirects to the full footer image, filling in {@code full/full/0/} as IIIF defaults.
     *
     * @param quality IIIF quality
     * @param format output format
     * @return a 303 redirect response
     * @throws ContentLibException if the redirect URI cannot be constructed
     */
    @GET
    @Path("/{quality}.{format}")
    @Produces({ "image/jpg", "image/png", "image/tif" })
    public Response redirectToFullImage(@PathParam("quality") String quality, @PathParam("format") String format) throws ContentLibException {
        return Response.seeOther(resolve("/full/full/0/" + quality + "." + format)).build();
    }

    private URI resolve(String suffix) throws ContentLibException {
        try {
            return PathConverter.toURI(PathConverter.toURI(request.getRequestURI()).toString() + suffix);
        } catch (URISyntaxException e) {
            throw new ContentLibException("Cannot create redirect url from " + request.getRequestURI());
        }
    }
}
