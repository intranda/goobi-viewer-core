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
package io.goobi.viewer.api.rest.v1.media;

import static io.goobi.viewer.api.rest.v1.ApiUrls.EXTERNAL_IMAGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.MEDIA_TYPE_APPLICATION_JSONLD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_IMAGE_PDF;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Region;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import de.unigoettingen.sub.commons.contentlib.service.ImageLocator;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerImageBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerImageInfoBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerPdfBinding;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.bindings.AccessConditionBinding;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.filters.AccessConditionRequestFilter;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Serves externally hosted images through the IIIF Image API (2.1.1, or 3.0 if requested by the iiif_version parameter),
 * as single-page pdf and as original gif.
 *
 * @author Florian Alpers
 */
@Path(EXTERNAL_IMAGES)
@ContentServerBinding
@AccessConditionBinding
@CORSBinding
public class ExternalImageResource {

    private static final Logger logger = LogManager.getLogger(ExternalImageResource.class);

    private static final String DESCRIPTION_400 = "Invalid filename (non-ASCII, malformed URI) or IIIF parameter";
    private static final String DESCRIPTION_403 = "Access to the image is denied";
    private static final String DESCRIPTION_404 = "External image not found";

    private final ContainerRequestContext context;
    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final ImageDeliverySupport support;

    private URI imageURI;
    private URI resourceURI;
    private ContentLibException initializationException;

    /**
     * Validates the decoded image URL before the resource URIs are built from it.
     *
     * <p>Throws BadRequestException (HTTP 400) for non-ASCII or bare-percent filenames.
     *
     * @param imageUrl the decoded image URL to validate
     * @return the unchanged imageUrl if valid
     * @should reject non ascii characters
     * @should reject bare percent sign
     * @should accept valid ascii filenames
     */
    // Package-private for testing
    static String validateImageUrl(String imageUrl) {
        // Reject non-ASCII filenames: the schema pattern ^[ !-$&-~]+$ requires printable ASCII only,
        // excluding '%' (0x25) which signals invalid double-encoding and causes URI parsing errors.
        if (imageUrl != null && !imageUrl.matches("[ !-$&-~]+")) {
            throw new BadRequestException("Invalid filename: must contain only printable ASCII characters");
        }
        // Reject filenames with bare '%' (result of double-encoding like %2B%254 → +%4).
        // A bare '%' in the decoded filename causes URI.create() to throw IllegalArgumentException → HTTP 500.
        if (imageUrl != null && imageUrl.contains("%")) {
            throw new BadRequestException("Invalid filename: contains a literal '%' character");
        }
        return imageUrl;
    }

    /**
     * Creates a new ExternalImageResource instance.
     *
     * @param context JAX-RS container request context
     * @param request current HTTP servlet request
     * @param response current HTTP servlet response
     * @param urls configured API URL manager
     * @param imageUrl URL-encoded filename/URL of the external image
     * @param cacheManager content server cache manager
     * @should not extend the content server image resource
     */
    public ExternalImageResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Context ApiUrls urls, @Parameter(description = "URL of the image",
                    // Pattern excludes '%' (0x25) to reject double-encoded filenames that would
                    // cause URI parsing errors; valid range is space-'$' (0x20-0x24) + '&'-'~' (0x26-0x7E)
                    schema = @Schema(pattern = "^[ !-$&-~]+$")) @PathParam("filename") String imageUrl,
            @Context ContentServerCacheManager cacheManager) {
        // Validated before any URI is built from it: a bare '%' or non-ASCII character would end in HTTP 500
        validateImageUrl(imageUrl);
        this.context = context;
        this.request = request;
        this.response = response;
        String file = ImageLocator.decode(imageUrl);
        try {
            this.resourceURI = createResourceURI(request, file);
            this.imageURI = ImageLocator.resolveImageUri("", file);
        } catch (IllegalRequestException e) {
            this.initializationException = e;
        }
        this.support = new ImageDeliverySupport(request, response, context, cacheManager);
        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, imageUrl);
        request.setAttribute(AccessConditionRequestFilter.REQUIRED_PRIVILEGE, IPrivilegeHolder.PRIV_VIEW_IMAGES);

        // The decoded request path is searched for the decoded filename: request.getRequestURI() is percent-encoded and would
        // not contain characters that browsers encode but the path parameter has already been decoded.
        String requestUrl;
        try {
            // URI.getPath() decodes only %XX sequences; URLDecoder would turn a literal '+' into a space
            requestUrl = new URI(request.getRequestURI()).getPath();
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw new BadRequestException("Invalid request URI: " + e.getMessage());
        }
        String baseImageUrl = EXTERNAL_IMAGES.replace("{filename}", imageUrl);
        int baseStartIndex = requestUrl.indexOf(baseImageUrl);
        // Safety check: if the decoded path still does not contain the decoded filename, the
        // request URI is inconsistent (should not happen after URL-decoding).
        if (baseStartIndex < 0) {
            throw new BadRequestException("Invalid filename: cannot locate filename in request URI");
        }
        int baseEndIndex = baseStartIndex + baseImageUrl.length();
        String imageRequestPath = requestUrl.substring(baseEndIndex);

        List<String> parts = Arrays.stream(imageRequestPath.split("/")).filter(StringUtils::isNotBlank).toList();
        if (parts.size() == 4) {
            //image request
            String region = parts.get(0);
            String size = parts.get(1);
            Optional<Integer> scaleWidth = ImageDeliverySupport.requestedWidth(size);
            request.setAttribute("iiif-info", false);
            request.setAttribute("iiif-region", region);
            request.setAttribute("iiif-size", size);
            request.setAttribute("iiif-rotation", parts.get(2));
            request.setAttribute("iiif-format", parts.get(3));
            int maxUnzoomedImageWidth = DataManager.getInstance().getConfiguration().getUnzoomedImageAccessMaxWidth();
            if (maxUnzoomedImageWidth > 0
                    && (!(Region.FULL_IMAGE.equals(region) || Region.SQUARE_IMAGE.equals(region))
                            || scaleWidth.orElse(Integer.MAX_VALUE) > maxUnzoomedImageWidth)) {
                request.setAttribute(AccessConditionRequestFilter.REQUIRED_PRIVILEGE,
                        new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES });
            }
        } else {
            //image info request
            request.setAttribute("iiif-info", true);
        }
    }

    /**
     * Fails with an internal error instead of rendering the externally hosted image as a single-page PDF.
     *
     * <p>Building the PDF filename reads the {@code pi} request attribute, which is never set on the path for external images, so the
     * method throws a {@link NullPointerException} before the content server is reached.
     *
     * @return streaming output that writes the rendered pdf
     * @throws ContentLibException if rendering fails
     */
    @GET
    @Path(RECORDS_FILES_IMAGE_PDF)
    @Produces("application/pdf")
    @ContentServerPdfBinding
    @Operation(tags = { "records" }, summary = "Returns the image for the given filename as PDF",
            description = "This operation currently fails with an internal error for every request; no PDF document is returned, because the"
                    + " record identifier needed to name the document is not available for externally hosted images.")
    @ApiResponse(responseCode = "200", description = "PDF document (never returned at present, see the operation description)",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    // 403 is returned as application/json when access to the resource is restricted
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    @ApiResponse(responseCode = "500", description = "Always returned at present: the PDF cannot be rendered for externally hosted images")
    public StreamingOutput getPdf() throws ContentLibException {
        String pi = request.getAttribute("pi").toString();
        String filename = request.getAttribute("filename").toString();
        logger.trace("getPdf: {}/{}", pi, filename);
        filename = FilenameUtils.getBaseName(filename);
        filename = pi + "_" + filename + ".pdf";
        response.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + filename + "\"");

        if (context.getProperty("param:metsSource") != null) {
            try {
                String metsSource = context.getProperty("param:metsSource").toString();
                String metsPath = PathConverter.getPath(PathConverter.toURI(metsSource)).resolve(pi + ".xml").toUri().toString();
                context.setProperty("param:metsFile", metsPath);
            } catch (URISyntaxException e) {
                logger.error("Failed to convert metsSource {} to METS URI", context.getProperty("metsSource"));
            }
        }

        throwInitializationException();
        return support.pdf(imageURI);
    }

    /**
     * Redirects to the canonical {@code info.json} url of this external image resource.
     *
     * @return a 303 redirect response
     * @throws ContentLibException if the resource uri could not be built
     * @should redirect to info json with status 303
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @ContentServerImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image identifier for the given filename. Returns a IIIF 2.1.1 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for the externally hosted"
                    + " image; the target URL is the resource's own base URL with \"/info.json\" appended. The redirect itself is not"
                    + " access-checked; the access conditions are enforced on the information document the caller is redirected to.")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = "Not returned by the redirect itself; listed because the resource is access-controlled")
    // The external image server may return an HTML error page that the proxy passes through,
    // hence text/html is a possible content type for 404 responses.
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404 + " (may be returned as text/html by the upstream server)")
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        throwInitializationException();
        return support.redirectToInfo(resourceURI);
    }

    /**
     * Streams the external image file unchanged, as an original gif.
     *
     * @return streaming output that copies the source file
     * @throws ContentLibException if access is denied or the source file cannot be found or read
     */
    @GET
    @Path("/full.gif")
    @Produces("image/gif")
    @ContentServerImageBinding
    @Operation(tags = { "records", "iiif" }, summary = "Returns the image file for the given filename unchanged as gif",
            description = "Delivers the source file of the externally hosted image byte for byte, without any IIIF transformation. Intended for"
                    + " animated gif files, whose animation a IIIF image request would lose.")
    @ApiResponse(responseCode = "200", description = "The unchanged image file",
            content = @Content(mediaType = "image/gif", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public StreamingOutput getGif() throws ContentLibException {
        throwInitializationException();
        return support.originalFile(imageURI);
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
     * @throws ContentLibException if access is denied, a parameter is invalid or the image does not exist
     */
    @GET
    @Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpeg", "image/png", "image/tif" })
    @ContentServerImageBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image request for the external image of the given filename",
            description = "Renders the requested region of the externally hosted image at the requested size, rotation and quality in the"
                    + " requested format, following the IIIF Image API 2.1.1. If a maximum width for unzoomed images is configured,"
                    + " requests for a region other than full or square, or for a larger width, additionally require the zoom privilege.")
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
        throwInitializationException();
        return support.image(imageURI, new IiifImageParameters(region, size, rotation, quality, format));
    }

    /**
     * Returns the IIIF image information of the external image.
     *
     * @return IIIF image information
     * @throws ContentLibException if access is denied or the image cannot be found or read
     * @should throw access error for file url before checking existence
     */
    @GET
    @Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @ContentServerImageInfoBinding
    @CORSBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image information for the external image of the given filename",
            description = "Returns the IIIF Image API 2.1.1 information document of the externally hosted image: its dimensions,"
                    + " available sizes and tiles. File URLs and other images that are not publicly accessible are denied.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = { @Content(mediaType = MEDIA_TYPE_APPLICATION_JSONLD, schema = @Schema(implementation = ImageInformation.class)),
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ImageInformation.class)) })
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsJson() throws ContentLibException {
        throwInitializationException();
        return support.imageInformation(imageURI, resourceURI);
    }

    /**
     * Returns the IIIF 2.1.1 image information of the external image as xml.
     *
     * @return IIIF image information
     * @throws ContentLibException if access is denied or the image cannot be found or read
     */
    @GET
    @Path("/info.xml")
    @Produces(MediaType.APPLICATION_XML)
    @ContentServerImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image information for the external image of the given filename as XML",
            description = "Returns the IIIF Image API 2.1.1 information document of the externally hosted image as XML, with dimensions,"
                    + " available sizes and tiles. File URLs and other images that are not publicly accessible are denied.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(implementation = ImageInformation.class)))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsXml() throws ContentLibException {
        throwInitializationException();
        return support.imageInformationForXml(imageURI, resourceURI);
    }

    /**
     * Returns the source image uri resolved from the path parameter.
     *
     * @return the image uri, or null if it could not be resolved
     */
    public URI getImageURI() {
        return imageURI;
    }

    /**
     * Returns the public uri of this image resource.
     *
     * @return the resource uri, or null if it could not be built
     */
    public URI getResourceURI() {
        return resourceURI;
    }

    private static URI createResourceURI(HttpServletRequest request, String filename) throws IllegalRequestException {
        String path = request.getContextPath() + request.getServletPath();
        int serverPort = request.getServerPort();
        URI base;
        try {
            if (serverPort != 80 && serverPort != 443) {
                base = new URI(request.getScheme(), null, request.getServerName(), serverPort, path, null, null);
            } else {
                base = new URI(request.getScheme(), request.getServerName(), path, null);
            }
        } catch (URISyntaxException e) {
            logger.error("Failed to create image request uri");
            throw new IllegalRequestException("Unable to evaluate request to '', '" + filename + "'");
        }
        URI uri = ImageLocator.resourceUri(base, EXTERNAL_IMAGES, "", filename);
        String toReplace = URLEncoder.encode("{pi}", StandardCharsets.UTF_8);
        try {
            return URI.create(uri.toString().replace(toReplace, ""));
        } catch (IllegalArgumentException e) {
            // The decoded filename contains characters that are invalid in a URI
            throw new IllegalRequestException("Invalid filename: cannot build resource URI — " + e.getMessage());
        }
    }

    private void throwInitializationException() throws ContentLibException {
        if (initializationException != null) {
            throw initializationException;
        }
    }
}
