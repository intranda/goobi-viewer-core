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
package io.goobi.viewer.api.rest.v2.cms;

import static io.goobi.viewer.api.rest.v1.ApiUrls.MEDIA_TYPE_APPLICATION_JSONLD;
import static io.goobi.viewer.api.rest.v2.ApiUrls.CMS_MEDIA_FILES_FILE_IMAGE;

import java.net.URI;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import org.apache.commons.lang3.StringUtils;

import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.image.v3.ImageInformation3;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import io.goobi.viewer.api.rest.bindings.ImageBinding;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.bindings.PdfBinding;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Serves CMS media images through the IIIF Image API 3.0 with optional resizing, as single-page pdf and as original gif.
 *
 * <p>The requested file is resolved in the CMS media folder by the media file resolution filter before a method runs (see
 * {@link MediaFileBinding}); the methods only deliver the resolved file.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE_IMAGE)
@CORSBinding
@MediaFileBinding(kind = MediaFileKind.CMS_MEDIA)
public class CMSMediaImageResource3 {

    private static final String DESCRIPTION_400 = "Invalid file name or IIIF parameter";
    private static final String DESCRIPTION_403 =
            "Always returned at present: CMS media has no record context for the PDF access check, so the PDF request filter denies every request";
    private static final String DESCRIPTION_404 = "Image not found (may be returned as text/html for filenames with non-ASCII characters)";

    private final ContainerRequestContext context;
    private final ImageDeliverySupport support;

    private URI resourceURI;

    /**
     * Creates a new CMSMediaImageResource3 instance.
     *
     * @param context JAX-RS container request context
     * @param request current HTTP servlet request
     * @param response current HTTP servlet response
     * @param urls configured API URL manager
     * @param filename name of the CMS media image file; documents the path parameter, the file is taken from the media file resolution
     * @param cacheManager content server cache manager
     * @should not extend the content server image resource
     */
    public CMSMediaImageResource3(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Context ApiUrls urls,
            @Parameter(description = "Name of the file in the CMS media folder (URL-encoded)") @PathParam("filename") String filename,
            @Context ContentServerCacheManager cacheManager) {
        this.context = context;
        this.support = new ImageDeliverySupport(request, response, context, cacheManager);
        // The image request filter runs before the media file resolution and exempts the public CMS media folder from the size limits
        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, cmsMediaFolderUri());
        request.setAttribute(ImageDeliverySupport.IIIF_VERSION, "3.0");

        String baseImageUrl = (ApiUrls.CMS_MEDIA + ApiUrls.CMS_MEDIA_FILES_FILE).replace("{filename}", "");
        String requestUrl = new String(request.getRequestURL());

        int baseStartIndex = requestUrl.indexOf(baseImageUrl);
        int baseEndIndex = baseStartIndex + baseImageUrl.length();

        String imageRequestPath = requestUrl.substring(baseEndIndex);
        int parameterPathIndex = imageRequestPath.indexOf("/") + 1;
        String imageParameterPath = "";
        if (parameterPathIndex > 0 && parameterPathIndex < imageRequestPath.length()) {
            imageParameterPath = imageRequestPath.substring(parameterPathIndex);
            requestUrl = requestUrl.substring(0, baseEndIndex + parameterPathIndex);
        }
        this.resourceURI = URI.create(requestUrl);

        List<String> parts = Arrays.stream(imageParameterPath.split("/")).filter(StringUtils::isNotBlank).toList();
        if (parts.size() == 4) {
            //image request
            request.setAttribute("iiif-info", false);
            request.setAttribute("iiif-region", parts.get(0));
            request.setAttribute("iiif-size", parts.get(1));
            request.setAttribute("iiif-rotation", parts.get(2));
            request.setAttribute("iiif-format", parts.get(3));
        } else if (imageRequestPath.endsWith("info.json")) {
            //image info request
            request.setAttribute("iiif-info", true);
        }
    }

    private static String cmsMediaFolderUri() {
        return PathConverter.toURI(Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder())).toString();
    }

    /**
     * Redirects to the canonical {@code info.json} url of this CMS media image resource.
     *
     * @return a 303 redirect response
     * @throws ContentLibException if the image uri could not be built
     * @should redirect to info json with status 303
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @ImageInfoBinding
    @Operation(tags = { "iiif" },
            summary = "IIIF image identifier for the CMS image file of the given filename. Returns a IIIF 3.0 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for this CMS media image; the"
                    + " target URL is the resource's own base URL with \"/info.json\" appended.")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    @ApiResponse(responseCode = "400", description = "Invalid file name — non-image extension filenames are rejected by the fallback handler")
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        MediaFiles.requireForInfo(context);
        return support.redirectToInfo(resourceURI);
    }

    /**
     * Streams the CMS media image file unchanged, as an original gif.
     *
     * @return streaming output that copies the source file
     * @throws ContentLibException if the source file cannot be read
     * @should return 404 for jpeg and gif bytes for gif
     */
    @GET
    @jakarta.ws.rs.Path("/full.gif")
    @Produces("image/gif")
    @ImageBinding
    @Operation(tags = { "iiif" }, summary = "Returns the CMS image file of the given filename unchanged as gif",
            description = "Delivers the source file of the CMS media image byte for byte, without any IIIF transformation. Intended for"
                    + " animated gif files, whose animation a IIIF image request would lose; other files are not found.")
    @ApiResponse(responseCode = "200", description = "The unchanged image file",
            content = @Content(mediaType = "image/gif", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = "Image not found, or the image is not a gif file")
    public StreamingOutput getGif() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        ImageDeliverySupport.requireGif(resolved);
        return support.originalFile(ImageDeliverySupport.imageSourceURI(resolved));
    }

    /**
     * Renders the CMS media image as a single-page PDF.
     *
     * @return streaming output that writes the rendered pdf
     * @throws ContentLibException if the source file cannot be found or rendering fails
     */
    @GET
    @jakarta.ws.rs.Path("/full.pdf")
    @Produces("application/pdf")
    @PdfBinding
    @Operation(tags = { "iiif" }, summary = "Returns the CMS image file of the given filename as PDF",
            description = "Currently answers every request with 403: the PDF access check needs a record identifier, which CMS media does"
                    + " not have, so the PDF request filter denies the request before a document is rendered.")
    @ApiResponse(responseCode = "200", description = "PDF document (never returned at present, see the operation description)",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public StreamingOutput getPdf() throws ContentLibException {
        return support.pdf(ImageDeliverySupport.pdfSourceURI(MediaFiles.require(context)));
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
     * @throws ContentLibException if a parameter is invalid or the image cannot be read
     * @should reject attack names with 400 or 404 on every operation
     */
    @GET
    @jakarta.ws.rs.Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpeg", "image/png", "image/tif" })
    @ImageBinding
    @Operation(tags = { "iiif" }, summary = "IIIF image request for the CMS image file of the given filename",
            description = "Renders the requested region of the CMS media image at the requested size, rotation and quality in the requested"
                    + " format, following the IIIF Image API 3.0.")
    @ApiResponse(responseCode = "200", description = "Image data in the requested format",
            content = { @Content(mediaType = "image/jpeg", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/png", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/tif", schema = @Schema(type = "string", format = "binary")) })
    @ApiResponse(responseCode = "304", description = "The client already holds the current representation (If-None-Match)")
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public Response getImage(
            @Parameter(description = "IIIF image region: full, square, x,y,w,h or pct:x,y,w,h") @PathParam("region") String region,
            @Parameter(description = "IIIF image size, e.g. max, full, w,, ,h, pct:n, w,h or !w,h") @PathParam("size") String size,
            @Parameter(description = "IIIF rotation in degrees, optionally prefixed with ! for mirroring") @PathParam("rotation") String rotation,
            @Parameter(description = "IIIF image quality: default, color, gray or bitonal") @PathParam("quality") String quality,
            @Parameter(description = "Image format: jpg, png or tif") @PathParam("format") String format) throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        return support.image(ImageDeliverySupport.imageSourceURI(resolved), new IiifImageParameters(region, size, rotation, quality, format));
    }

    /**
     * Returns the IIIF image information of the CMS media image.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be read
     * @should return info with tiles when unzoomed image width is limited
     */
    @GET
    @jakarta.ws.rs.Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @ImageInfoBinding
    @CORSBinding
    @Operation(tags = { "iiif" }, summary = "IIIF image information for the CMS image file of the given filename",
            description = "Returns the IIIF Image API 3.0 information document of the CMS media image: its dimensions, available sizes"
                    + " and tiles.")
    @ApiResponse(responseCode = "200", description = "IIIF Image API 3.0 image information",
            content = { @Content(mediaType = MEDIA_TYPE_APPLICATION_JSONLD,
                    schema = @Schema(type = "object", description = "IIIF Image API 3 image information (info.json)")),
                    @Content(mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(type = "object", description = "IIIF Image API 3 image information (info.json)")) })
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsJson() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.requireForInfo(context);
        return new ImageInformation3(support.imageInformation(ImageDeliverySupport.imageSourceURI(resolved), resourceURI));
    }

    /**
     * Returns the IIIF 2.1.1 image information of the CMS media image as xml.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be found or read
     */
    @GET
    @jakarta.ws.rs.Path("/info.xml")
    @Produces(MediaType.APPLICATION_XML)
    @ImageInfoBinding
    @Operation(tags = { "iiif" }, summary = "IIIF image information for the CMS image file of the given filename as XML",
            description = "Returns the IIIF Image API 2.1.1 information document of the CMS media image as XML, with dimensions, available"
                    + " sizes and tiles.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(implementation = ImageInformation.class)))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsXml() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        return support.imageInformationForXml(ImageDeliverySupport.imageSourceURI(resolved), resourceURI);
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
