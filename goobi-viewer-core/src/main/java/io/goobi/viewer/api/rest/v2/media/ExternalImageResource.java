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
package io.goobi.viewer.api.rest.v2.media;

import static io.goobi.viewer.api.rest.v1.ApiUrls.MEDIA_TYPE_APPLICATION_JSONLD;
import static io.goobi.viewer.api.rest.v2.ApiUrls.EXTERNAL_IMAGES;

import java.net.URI;

import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.image.v3.ImageInformation3;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ContentBinding;
import io.goobi.viewer.api.rest.bindings.ImageBinding;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Serves externally hosted images through the IIIF Image API 3.0.
 *
 * <p>The image url is resolved and checked by the media file resolution filter before a method runs (see {@link MediaFileBinding} and
 * {@link io.goobi.viewer.api.rest.media.MediaFileResolver#resolveExternalImage}); the methods only deliver the checked url.
 *
 * @author Florian Alpers
 */
@Path(EXTERNAL_IMAGES)
@ContentBinding
@CORSBinding
@MediaFileBinding(kind = MediaFileKind.EXTERNAL_IMAGE)
public class ExternalImageResource {

    private static final String DESCRIPTION_400 = "Invalid image url (malformed or double encoded) or IIIF parameter";
    private static final String DESCRIPTION_403 = "The image url may not be delivered";
    private static final String DESCRIPTION_404 = "External image source not available (not found, refused, or unreachable)";

    private final ContainerRequestContext context;
    private final ImageDeliverySupport support;
    private final URI resourceURI;

    /**
     * Creates a new ExternalImageResource instance.
     *
     * @param context JAX-RS container request context
     * @param request current HTTP servlet request
     * @param response current HTTP servlet response
     * @param urls configured API URL manager
     * @param imageUrl escaped url of the external image; documents the path parameter, the url is taken from the media file resolution
     * @param cacheManager content server cache manager
     * @should not extend the content server image resource
     * @should build resource uri from request url including the image url
     */
    public ExternalImageResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Context ApiUrls urls, @Parameter(description = "URL of the image (URL-encoded), with the characters / \\ | ? + escaped as U002F,"
                    + " U005C, U007C, U003F and U002B") @PathParam("filename") String imageUrl,
            @Context ContentServerCacheManager cacheManager) {
        this.context = context;
        this.support = new ImageDeliverySupport(request, response, context, cacheManager);
        // The image request filter runs before the media file resolution and exempts external urls from the size limits
        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, imageUrl);
        request.setAttribute(ImageDeliverySupport.IIIF_VERSION, "3.0");
        this.resourceURI = resourceURI(request);
    }

    /**
     * Returns the request url up to the image url segment, which is the identifier of the image.
     */
    static URI resourceURI(HttpServletRequest request) {
        String requestUrl = request.getRequestURL().toString();
        String base = EXTERNAL_IMAGES.replace("{filename}", "");
        int start = requestUrl.indexOf(base);
        if (start < 0) {
            return URI.create(requestUrl);
        }
        int end = requestUrl.indexOf('/', start + base.length());
        return URI.create(end < 0 ? requestUrl : requestUrl.substring(0, end));
    }

    /**
     * Redirects to the canonical {@code info.json} url of this external image resource.
     *
     * @return a 303 redirect response
     * @throws ContentLibException if the redirect cannot be built
     * @should redirect to info json with status 303
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @ImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image identifier for the given filename. Returns a IIIF 3.0 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for the externally hosted"
                    + " image; the target URL is the resource's own base URL with \"/info.json\" appended. The redirect itself is not"
                    + " checked; the image url is checked on the information document the caller is redirected to.")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = "Not returned by the redirect itself; listed because the image url is checked")
    // The external image server may return an HTML error page that the proxy passes through,
    // hence text/html is a possible content type for 404 responses.
    @ApiResponse(responseCode = "404", description = "External image not found (may be returned as text/html by the upstream server)")
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        MediaFiles.requireForInfo(context);
        return support.redirectToInfo(resourceURI);
    }

    /**
     * Renders the image transformation described by the IIIF path parameters.
     *
     * @param region IIIF region
     * @param size IIIF size
     * @param rotation IIIF rotation
     * @param quality IIIF quality
     * @param format image format
     * @return a response streaming the image, or 304 if the client holds the current representation
     * @throws ContentLibException if a parameter is invalid or the image does not exist
     * @should reject urls that may not be fetched with 400 or 403 on every operation without fetching them
     * @should take the own host from the configuration and not from the request
     * @should answer an allowed host that redirects to an internal address with 404
     */
    @GET
    @Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpeg", "image/png", "image/tif" })
    @ImageBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image request for the external image of the given filename",
            description = "Renders the requested region of the externally hosted image at the requested size, rotation and quality in the"
                    + " requested format, following the IIIF Image API 3.0. Only urls of public hosts, configured image urls, static theme"
                    + " images and CMS media files are delivered.")
    @ApiResponse(responseCode = "200", description = "Image data in the requested format",
            content = { @Content(mediaType = "image/jpeg", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/png", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/tif", schema = @Schema(type = "string", format = "binary")) })
    @ApiResponse(responseCode = "304", description = "The client already holds the current representation (If-None-Match)")
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public Response getImage(
            @Parameter(description = "IIIF image region: full, square, x,y,w,h or pct:x,y,w,h") @PathParam("region") String region,
            @Parameter(description = "IIIF image size, e.g. max, full, w,, ,h, pct:n, w,h or !w,h") @PathParam("size") String size,
            @Parameter(description = "IIIF rotation in degrees, optionally prefixed with ! for mirroring") @PathParam("rotation") String rotation,
            @Parameter(description = "IIIF image quality: default, color, gray or bitonal") @PathParam("quality") String quality,
            @Parameter(description = "Image format: jpg, png or tif") @PathParam("format") String format) throws ContentLibException {
        ResolvedMediaFile image = MediaFiles.require(context);
        return support.externalImage(image.externalUrl(), image.externalPublicOnly(),
                new IiifImageParameters(region, size, rotation, quality, format));
    }

    /**
     * Returns the IIIF image information of the external image.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be found or read
     * @should return info with tiles when unzoomed image width is limited
     * @should not deliver denied or unresolved url
     */
    @GET
    @Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @ImageInfoBinding
    @CORSBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image information for the external image of the given filename",
            description = "Returns the IIIF Image API 3.0 information document of the externally hosted image: its dimensions,"
                    + " available sizes and tiles. Urls that may not be delivered, such as file urls outside the CMS media folder or urls of"
                    + " internal hosts, are denied.")
    @ApiResponse(responseCode = "200", description = "IIIF Image API 3.0 image information",
            content = { @Content(mediaType = MEDIA_TYPE_APPLICATION_JSONLD,
                    schema = @Schema(type = "object", description = "IIIF Image API 3 image information (info.json)")),
                    @Content(mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(type = "object", description = "IIIF Image API 3 image information (info.json)")) })
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsJson() throws ContentLibException {
        ResolvedMediaFile image = MediaFiles.require(context);
        return new ImageInformation3(support.externalImageInformation(image.externalUrl(), image.externalPublicOnly(), resourceURI));
    }

    /**
     * Returns the IIIF 2.1.1 image information of the external image as xml.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be found or read
     */
    @GET
    @Path("/info.xml")
    @Produces(MediaType.APPLICATION_XML)
    @ImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image information for the external image of the given filename as XML",
            description = "Returns the IIIF Image API 2.1.1 information document of the externally hosted image as XML, with dimensions,"
                    + " available sizes and tiles. Urls that may not be delivered are denied.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(implementation = ImageInformation.class)))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsXml() throws ContentLibException {
        ResolvedMediaFile image = MediaFiles.require(context);
        return support.externalImageInformationForXml(image.externalUrl(), image.externalPublicOnly(), resourceURI);
    }

    /**
     * Returns the public uri of this image resource.
     *
     * @return the resource uri
     */
    public URI getResourceURI() {
        return resourceURI;
    }
}
