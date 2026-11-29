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

import static io.goobi.viewer.api.rest.v1.ApiUrls.MEDIA_TYPE_APPLICATION_JSONLD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.TEMP_MEDIA_FILES_FILE_IMAGE;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.StreamingOutput;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import io.goobi.viewer.api.rest.bindings.ImageBinding;
import io.goobi.viewer.api.rest.bindings.PdfBinding;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.bindings.AdminLoggedInBinding;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.managedbeans.CreateRecordBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

/**
 * Serves temporarily uploaded media images to administrators through the IIIF Image API 2.1.1 with optional resizing, as single-page pdf and as
 * original gif, and deletes uploaded files.
 *
 * <p>The requested file is resolved in its temp media folder by the media file resolution filter before a delivering method runs (see
 * {@link MediaFileBinding}); those methods only deliver the resolved file.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(TEMP_MEDIA_FILES_FILE_IMAGE)
@CORSBinding
@AdminLoggedInBinding
@SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
public class TempMediaImageResource {

    private static final Logger logger = LogManager.getLogger(TempMediaImageResource.class);

    private static final String DESCRIPTION_400 = "Invalid filename or IIIF parameter";
    private static final String DESCRIPTION_401 = "Not authenticated as administrator";
    private static final String DESCRIPTION_403 =
            "Always returned at present: temporary media has no record context for the PDF access check, so the PDF request filter denies"
                    + " every request";
    private static final String DESCRIPTION_404 = "Temporary image not found or expired";

    private final ContainerRequestContext context;
    private final ImageDeliverySupport support;
    private final AbstractApiUrlManager urls;

    /**
     * Creates a new TempMediaImageResource instance.
     *
     * @param context JAX-RS container request context
     * @param request current HTTP servlet request
     * @param response current HTTP servlet response
     * @param folder name of the temp folder
     * @param filename name of the image file within the folder
     * @param cacheManager content server cache manager
     * @should not extend the content server image resource
     */
    public TempMediaImageResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Parameter(description = "Temp folder name",
                    schema = @Schema(pattern = "^[A-Za-z0-9_-]+$")) @PathParam("folder") String folder,
            @Parameter(description = "Filename of the image",
                    schema = @Schema(pattern = "^[A-Za-z0-9_.-]+$")) @PathParam("filename") String filename,
            @Context ContentServerCacheManager cacheManager) {
        this.context = context;
        this.support = new ImageDeliverySupport(request, response, context, cacheManager);
        this.urls = DataManager.getInstance().getRestApiManager().getDataApiManager().orElse(null);
        // The image request filter runs before the media file resolution and exempts the public temp media folder from the size limits
        Path tempMediaFolder = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getTempMediaFolder());
        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, PathConverter.toURI(tempMediaFolder).toString());
        String requestUrl = request.getRequestURI();
        String baseImageUrl = urls != null ? urls.path(ApiUrls.TEMP_MEDIA_FILES, ApiUrls.TEMP_MEDIA_FILES_FILE).params(folder, filename).build() : "";
        String imageRequestPath = requestUrl.replace(baseImageUrl, "");

        List<String> parts = Arrays.stream(imageRequestPath.split("/")).filter(StringUtils::isNotBlank).collect(Collectors.toList());
        if (parts.size() == 4) {
            //image request
            request.setAttribute("iiif-info", false);
            request.setAttribute("iiif-region", parts.get(0));
            request.setAttribute("iiif-size", parts.get(1));
            request.setAttribute("iiif-rotation", parts.get(2));
            request.setAttribute("iiif-format", parts.get(3));
        } else {
            //image info request
            request.setAttribute("iiif-info", true);
        }
    }

    /**
     * Redirects to the canonical {@code info.json} url of this temporary image resource.
     *
     * @return a 303 redirect response
     * @throws ContentLibException if the image uri could not be built
     */
    @GET
    @MediaFileBinding(kind = MediaFileKind.TEMP_MEDIA)
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @ImageInfoBinding
    @Operation(tags = { "iiif" },
            summary = "IIIF image identifier for the temporary image file of the given filename. Returns a IIIF 2.1.1 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for this temporarily uploaded"
                    + " image; the target URL is the resource's own base URL with \"/info.json\" appended. Like every operation of this"
                    + " resource, this requires a logged-in administrator.")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "401", description = DESCRIPTION_401)
    @ApiResponse(responseCode = "404", description = "Not returned by the redirect itself; the information document it points to answers 404 for a"
            + " missing temporary image")
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        MediaFiles.requireForInfo(context);
        return support.redirectToInfo(getResourceURI());
    }

    /**
     * Streams the temporary image file unchanged, as an original gif.
     *
     * @return streaming output that copies the source file
     * @throws ContentLibException if the source file cannot be read
     * @should return 404 for jpeg and gif bytes for gif
     */
    @GET
    @MediaFileBinding(kind = MediaFileKind.TEMP_MEDIA)
    @jakarta.ws.rs.Path("/full.gif")
    @Produces("image/gif")
    @ImageBinding
    @Operation(tags = { "iiif" }, summary = "Returns the temporary image file of the given filename unchanged as gif",
            description = "Delivers the source file of the temporary image byte for byte, without any IIIF transformation. Intended for"
                    + " animated gif files, whose animation a IIIF image request would lose; other files are not found. Requires a logged-in"
                    + " administrator.")
    @ApiResponse(responseCode = "200", description = "The unchanged image file",
            content = @Content(mediaType = "image/gif", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "401", description = DESCRIPTION_401)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public StreamingOutput getGif() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        ImageDeliverySupport.requireGif(resolved);
        return support.originalFile(ImageDeliverySupport.imageSourceURI(resolved));
    }

    /**
     * Renders the temporary image as a single-page PDF.
     *
     * @return streaming output that writes the rendered pdf
     * @throws ContentLibException if the source file cannot be found or rendering fails
     */
    @GET
    @MediaFileBinding(kind = MediaFileKind.TEMP_MEDIA)
    @jakarta.ws.rs.Path("/full.pdf")
    @Produces("application/pdf")
    @PdfBinding
    @Operation(tags = { "iiif" }, summary = "Returns the temporary image file of the given filename as PDF",
            description = "Currently answers every request with 403 for an administrator: the PDF access check needs a record identifier,"
                    + " which temporary media does not have, so the PDF request filter denies the request before a document is rendered."
                    + " Requires a logged-in administrator.")
    @ApiResponse(responseCode = "200", description = "PDF document (never returned at present, see the operation description)",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "401", description = DESCRIPTION_401)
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
     * @throws ContentLibException if a parameter is invalid or the image does not exist
     * @should reject attack names for administrators and answer others with 401
     */
    @GET
    @MediaFileBinding(kind = MediaFileKind.TEMP_MEDIA)
    @jakarta.ws.rs.Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpeg", "image/png", "image/tif" })
    @ImageBinding
    @Operation(tags = { "iiif" }, summary = "IIIF image request for the temporary image file of the given filename",
            description = "Renders the requested region of the temporary image at the requested size, rotation and quality in the requested"
                    + " format, following the IIIF Image API 2.1.1. Requires a logged-in administrator.")
    @ApiResponse(responseCode = "200", description = "Image data in the requested format",
            content = { @Content(mediaType = "image/jpeg", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/png", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/tif", schema = @Schema(type = "string", format = "binary")) })
    @ApiResponse(responseCode = "304", description = "The client already holds the current representation (If-None-Match)")
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "401", description = DESCRIPTION_401)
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
     * Returns the IIIF image information of the temporary image.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be read
     * @should return info with tiles for administrator when unzoomed image width is limited
     */
    @GET
    @MediaFileBinding(kind = MediaFileKind.TEMP_MEDIA)
    @jakarta.ws.rs.Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @ImageInfoBinding
    @CORSBinding
    @Operation(tags = { "iiif" }, summary = "IIIF image information for the temporary image file of the given filename",
            description = "Returns the IIIF Image API 2.1.1 information document of the temporary image: its dimensions, available sizes"
                    + " and tiles. Requires a logged-in administrator.")
    @ApiResponse(responseCode = "200", description = "IIIF Image API 2.1.1 image information",
            content = { @Content(mediaType = MEDIA_TYPE_APPLICATION_JSONLD, schema = @Schema(implementation = ImageInformation.class)),
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ImageInformation.class)) })
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "401", description = DESCRIPTION_401)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsJson() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.requireForInfo(context);
        return support.imageInformation(ImageDeliverySupport.imageSourceURI(resolved), getResourceURI());
    }

    /**
     * Returns the IIIF 2.1.1 image information of the temporary image as xml.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be found or read
     */
    @GET
    @MediaFileBinding(kind = MediaFileKind.TEMP_MEDIA)
    @jakarta.ws.rs.Path("/info.xml")
    @Produces(MediaType.APPLICATION_XML)
    @ImageInfoBinding
    @Operation(tags = { "iiif" }, summary = "IIIF image information for the temporary image file of the given filename as XML",
            description = "Returns the IIIF Image API 2.1.1 information document of the temporary image as XML, with dimensions, available"
                    + " sizes and tiles. Requires a logged-in administrator.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(implementation = ImageInformation.class)))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "401", description = DESCRIPTION_401)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsXml() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        return support.imageInformationForXml(ImageDeliverySupport.imageSourceURI(resolved), getResourceURI());
    }

    /**
     * Returns the public uri of this image resource, built from the folder and file name the media file resolution resolved for the request.
     *
     * @return the resource uri; empty if no API url is configured
     * @should build uri from resolved folder and file name
     */
    public URI getResourceURI() {
        if (urls == null) {
            return URI.create("");
        }
        // The resolved name of a temp file is "<folder>/<file name>"
        String[] names = MediaFiles.requireForInfo(context).indexedNames().get(0).split("/", 2);
        return URI.create(urls.path(ApiUrls.TEMP_MEDIA_FILES, ApiUrls.TEMP_MEDIA_FILES_FILE).params(names[0], names[1]).build());
    }

    /**
     * Deletes the file with the given filename in the temp media folder for the given uuid.
     *
     * @param folder temp folder UUID identifying the upload session
     * @param filename name of the file to delete
     * @return A 200 "OK" answer if deletion was successfull, 406 if the file was not found and 500 if there was an error
     */
    @Hidden
    @DELETE
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Delete a temporary image file from the given folder", tags = { "media" })
    @ApiResponse(responseCode = "200", description = "File deleted successfully")
    @ApiResponse(responseCode = "401", description = "Not authenticated")
    @ApiResponse(responseCode = "403", description = "Not authorized (admin login required)")
    @ApiResponse(responseCode = "406", description = "File not found")
    @ApiResponse(responseCode = "500", description = "Internal error deleting file")
    public Response deleteUploadedFile(
            @Parameter(description = "Temp folder name") @PathParam("folder") String folder,
            @Parameter(description = "Filename to delete") @PathParam("filename") String filename) {
        if (!TempMediaFileResource.hasValidNames(folder, filename)) {
            return Response.status(Status.BAD_REQUEST).entity(TempMediaFileResource.errorMessage(TempMediaFileResource.MSG_INVALID_NAME)).build();
        }
        try {
            CreateRecordBean bean = BeanUtils.getCreateRecordBean();
            if (bean == null) {
                return Response.status(Status.INTERNAL_SERVER_ERROR)
                        .entity(TempMediaFileResource.errorMessage("No bean found containing record data"))
                        .build();
            }
            Path file = TempMediaFileResource.getTargetDir(folder).resolve(StringTools.cleanUserGeneratedData(filename));
            if (Files.exists(file)) {
                try {
                    Files.delete(file);
                    return Response.status(Status.OK).build();
                } catch (IOException e) {
                    logger.error("Error deleting uploaded file {} in folder {}", filename, folder, e);
                    return Response.status(Status.INTERNAL_SERVER_ERROR)
                            .entity(TempMediaFileResource.errorMessage("Error deleting uploaded file"))
                            .build();
                }
            }
            return Response.status(Status.NOT_ACCEPTABLE).entity(TempMediaFileResource.errorMessage("File doesn't exist")).build();
        } catch (IOException e) {
            logger.error("Error deleting uploaded file {} in folder {}", filename, folder, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity(TempMediaFileResource.errorMessage("Unknown error")).build();
        }
    }

}
