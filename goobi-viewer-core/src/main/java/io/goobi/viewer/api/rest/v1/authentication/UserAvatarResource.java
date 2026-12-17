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
package io.goobi.viewer.api.rest.v1.authentication;

import static io.goobi.viewer.api.rest.v1.ApiUrls.MEDIA_TYPE_APPLICATION_JSONLD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.USERS_USER_AVATAR_IMAGE;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.CacheUtils;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ImageBinding;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.bindings.PdfBinding;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * REST resource for serving user avatar images through the IIIF Image API 2.1.1 with optional resizing, as single-page pdf and as
 * original gif.
 *
 * <p>Avatars are uploaded through the user profile page only; this resource has no upload method. The avatar file of the user is resolved in
 * the avatar folder by the media file resolution filter before a method runs (see {@link MediaFileBinding}); the methods only deliver the
 * resolved file.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(USERS_USER_AVATAR_IMAGE)
@CORSBinding
@MediaFileBinding(kind = MediaFileKind.AVATAR, param = "userId")
public class UserAvatarResource {

    @Context
    protected HttpServletRequest servletRequest;
    @Context
    protected HttpServletResponse servletResponse;

    private static final String FILENAME_TEMPLATE = "user_{id}";

    /** Formats accepted as avatar images; matches the {@code accept} attribute of the upload field in {@code userAvatar.xhtml}. */
    private static final Set<ImageFileFormat> ALLOWED_AVATAR_FORMATS = Set.of(ImageFileFormat.PNG, ImageFileFormat.JPG, ImageFileFormat.TIFF);

    private static final String DESCRIPTION_400 = "Invalid user ID or IIIF parameter";
    private static final String DESCRIPTION_404 = "No avatar found for the given user";

    private final ContainerRequestContext context;
    private final ImageDeliverySupport support;
    private final ContentServerCacheManager cacheManager;

    private final URI resourceURI;

    /**
     * Creates a new UserAvatarResource instance.
     *
     * @param context JAX-RS container request context
     * @param request current HTTP servlet request
     * @param response current HTTP servlet response
     * @param userId database ID of the user
     * @param cacheManager content server cache manager
     * @throws ViewerConfigurationException if the API manager is not configured
     * @should not extend the content server image resource
     */
    public UserAvatarResource(
            @Context ContainerRequestContext context,
            @Context HttpServletRequest request,
            @Context HttpServletResponse response,
            @Parameter(description = "User id",
                    schema = @Schema(minimum = "1", maximum = "9223372036854775807")) @PathParam("userId") Long userId,
            @Context ContentServerCacheManager cacheManager) throws ViewerConfigurationException {
        this.context = context;
        this.support = new ImageDeliverySupport(request, response, context, cacheManager);
        this.cacheManager = cacheManager;
        AbstractApiUrlManager urls = DataManager.getInstance().getRestApiManager().getDataApiManager().orElse(null);
        if (urls == null) {
            throw new ViewerConfigurationException("Could not initioalize API manager, check configuration.");
        }
        String requestUrl = request.getRequestURI();
        String baseImageUrl = urls.path(ApiUrls.USERS_USER_AVATAR_IMAGE).params(userId).build();
        String imageRequestPath = requestUrl.replace(baseImageUrl, "");
        this.resourceURI = URI.create(baseImageUrl);

        List<String> parts = Arrays.stream(imageRequestPath.split("/")).filter(StringUtils::isNotBlank).toList();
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
     * @param userId database ID of the user
     * @return {@link URI}
     * @throws WebApplicationException if the request fails with an HTTP error status
     * @should return 404 for missing avatar
     */
    public static URI getMediaFileUrl(Long userId) throws WebApplicationException {
        try {
            // Use NotFoundException (HTTP 404) directly so missing avatars return the correct status code.
            return getUserAvatarFile(userId).map(PathConverter::toURI)
                    .orElseThrow(() -> new NotFoundException("No avatar file found for user " + userId));
        } catch (IOException e) {
            throw new WebApplicationException(e);
        }
    }

    public static Path getUserAvatarFolder() {
        return Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getUserAvatarFolder());
    }

    /**
     * Returns the avatar file of a user, chosen by the same rule as the media file resolution of the avatar routes (see
     * {@link MediaFileResolver#locateAvatarFile(Path, String)}).
     *
     * @param userId database ID of the user
     * @return Optional<Path>
     * @throws IOException if an I/O error occurs
     * @should choose the file the avatar routes deliver
     */
    public static Optional<Path> getUserAvatarFile(Long userId) throws IOException {
        Path folder = getUserAvatarFolder();
        if (!Files.isDirectory(folder)) {
            Files.createDirectories(folder);
        }
        return MediaFileResolver.locateAvatarFile(folder, userId.toString());
    }

    public static String getAvatarFileSuffix(Long userId) throws IOException {
        return getUserAvatarFile(userId).map(Path::getFileName).map(Path::toString).map(FilenameUtils::getExtension).orElse("jpg");
    }

    /**
     * Redirects to the canonical {@code info.json} url of this user's avatar image.
     *
     * @return a 303 redirect response
     * @throws ContentLibException if the image uri could not be built
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @ImageInfoBinding
    @Operation(tags = { "users" }, summary = "IIIF image identifier for an uploaded user avatar image. Returns a IIIF 2.1.1 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for this user's avatar image;"
                    + " the target URL is the resource's own base URL with \"/info.json\" appended.")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    // 400 is returned when the path parameter {userId} cannot be parsed as a valid integer
    @ApiResponse(responseCode = "400", description = "Invalid user ID")
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    // 500 is returned by ContentLib when the avatar image file cannot be read (e.g. corrupt file)
    @ApiResponse(responseCode = "500", description = "Error reading avatar image")
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        MediaFiles.requireForInfo(context);
        return support.redirectToInfo(resourceURI);
    }

    /**
     * Streams the avatar image file unchanged, as an original gif.
     *
     * @return streaming output that copies the source file
     * @throws ContentLibException if the source file cannot be read
     * @should return 404 for avatar that is no gif
     */
    @GET
    @jakarta.ws.rs.Path("/full.gif")
    @Produces("image/gif")
    @ImageBinding
    @Operation(tags = { "users" }, summary = "Returns the avatar image file of the given user unchanged as gif",
            description = "Delivers the source file of the user's avatar byte for byte, without any IIIF transformation. Intended for"
                    + " animated gif files, whose animation a IIIF image request would lose; avatars that are no gif files are not found.")
    @ApiResponse(responseCode = "200", description = "The unchanged image file",
            content = @Content(mediaType = "image/gif", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = "No avatar found for the given user, or the avatar is not a gif file")
    public StreamingOutput getGif() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        ImageDeliverySupport.requireGif(resolved);
        return support.originalFile(ImageDeliverySupport.imageSourceURI(resolved));
    }

    /**
     * Renders the avatar image as a single-page PDF.
     *
     * @return streaming output that writes the rendered pdf
     * @throws ContentLibException if the source file cannot be found or rendering fails
     */
    @GET
    @jakarta.ws.rs.Path("/full.pdf")
    @Produces("application/pdf")
    @PdfBinding
    @Operation(tags = { "users" }, summary = "Returns the avatar image file of the given user as PDF",
            description = "Currently answers every request with 403: the PDF access check needs a record identifier, which avatar images do"
                    + " not have, so the PDF request filter denies the request before a document is rendered.")
    @ApiResponse(responseCode = "200", description = "PDF document (never returned at present, see the operation description)",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403",
            description = "Always returned at present: avatar images have no record context for the PDF access check, so the PDF request"
                    + " filter denies every request")
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public StreamingOutput getPdf() throws ContentLibException {
        return support.pdf(MediaFiles.require(context));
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
     * @should deliver avatar of user and answer other users and links outside the avatar folder with 404
     */
    @GET
    @jakarta.ws.rs.Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpeg", "image/png", "image/tif" })
    @ImageBinding
    @Operation(tags = { "users" }, summary = "IIIF image request for the avatar image of the given user",
            description = "Renders the requested region of the user's avatar image at the requested size, rotation and quality in the"
                    + " requested format, following the IIIF Image API 2.1.1.")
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
     * Returns the IIIF image information of the avatar image.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be found or read
     * @should return info with tiles when unzoomed image width is limited
     */
    @GET
    @jakarta.ws.rs.Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @ImageInfoBinding
    @CORSBinding
    @Operation(tags = { "users" }, summary = "IIIF image information for the avatar image of the given user",
            description = "Returns the IIIF Image API 2.1.1 information document of the user's avatar image: its dimensions, available"
                    + " sizes and tiles.")
    @ApiResponse(responseCode = "200", description = "IIIF Image API 2.1.1 image information",
            content = { @Content(mediaType = MEDIA_TYPE_APPLICATION_JSONLD, schema = @Schema(implementation = ImageInformation.class)),
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ImageInformation.class)) })
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsJson() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.requireForInfo(context);
        return support.imageInformation(ImageDeliverySupport.imageSourceURI(resolved), resourceURI);
    }

    /**
     * Returns the IIIF 2.1.1 image information of the avatar image as xml.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be found or read
     */
    @GET
    @jakarta.ws.rs.Path("/info.xml")
    @Produces(MediaType.APPLICATION_XML)
    @ImageInfoBinding
    @Operation(tags = { "users" }, summary = "IIIF image information for the avatar image of the given user as XML",
            description = "Returns the IIIF Image API 2.1.1 information document of the user's avatar image as XML, with dimensions,"
                    + " available sizes and tiles.")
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

    /**
     * Returns the path under which the avatar image of the given user is stored.
     *
     * <p>The stored file name is built from the user id and the canonical extension of the image format; the uploaded file name contributes
     * only its format.
     *
     * @param uploadFilename name of the uploaded file
     * @param userId database ID of the user
     * @return path of the avatar file in the avatar folder
     * @throws IllegalArgumentException if the file name does not have a PNG, JPEG or TIFF extension
     * @should return path with canonical extension for image file name
     * @should throw IllegalArgumentException for non image extension
     * @should throw IllegalArgumentException for supported non avatar format
     */
    public static Path getAvatarFilePath(String uploadFilename, Long userId) {
        ImageFileFormat fileFormat = ImageFileFormat.getImageFileFormatFromFileExtension(uploadFilename);
        if (fileFormat == null || !ALLOWED_AVATAR_FORMATS.contains(fileFormat)) {
            throw new IllegalArgumentException("Avatar file must be a PNG, JPEG or TIFF image: " + uploadFilename);
        }
        String filename = FILENAME_TEMPLATE.replace("{id}", userId.toString()) + "." + fileFormat.getFileExtension();
        return getUserAvatarFolder().resolve(filename);
    }

    public static void removeFromImageCache(Path file, ContentServerCacheManager cacheManager) {
        String identifier = file.getParent().getFileName().toString() + "_" + file.getFileName().toString().replace(".", "-");
        new CacheUtils(cacheManager).deleteFromCache(identifier, true, true);
    }

}
