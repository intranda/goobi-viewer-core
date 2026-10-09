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
import java.io.InputStream;
import java.net.URI;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.StreamingOutput;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.glassfish.jersey.media.multipart.FormDataContentDisposition;
import org.glassfish.jersey.media.multipart.FormDataParam;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.CacheUtils;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import de.unigoettingen.sub.commons.contentlib.service.ImageLocator;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerImageBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerPdfBinding;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerImageInfoBinding;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.bindings.CSRFGuarded;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.security.user.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST resource for uploading user avatar images and serving them through the IIIF Image API 2.1.1 with optional resizing, as single-page pdf and
 * as original gif.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(USERS_USER_AVATAR_IMAGE)
@CORSBinding
public class UserAvatarResource {

    private static final Logger logger = LogManager.getLogger(UserAvatarResource.class);
    @Context
    protected HttpServletRequest servletRequest;
    @Context
    protected HttpServletResponse servletResponse;

    private static final String FILENAME_TEMPLATE = "user_{id}";

    private static final String DESCRIPTION_400 = "Invalid user ID or IIIF parameter";
    private static final String DESCRIPTION_404 = "No avatar found for the given user";

    /**
     * Maximum upload size accepted by this REST endpoint, in bytes. Kept in sync with the {@code maxsize} attribute of the OmniFaces
     * {@code o:inputFile} component in {@code resources/tags/user/userAvatar.xhtml} (16 MiB), which guards the JSF upload path. Without an equivalent
     * cap here, the REST endpoint would be an unbounded disk-fill DoS vector for any authenticated user.
     */
    private static final long MAX_AVATAR_UPLOAD_BYTES = 16L * 1024L * 1024L;

    private final ImageDeliverySupport support;
    private final ContentServerCacheManager cacheManager;

    private URI imageURI;
    private URI resourceURI;
    private ContentLibException initializationException;

    /**
     * Creates a new UserAvatarResource instance.
     *
     * @param context JAX-RS container request context
     * @param request current HTTP servlet request
     * @param response current HTTP servlet response
     * @param userId database ID of the user
     * @param cacheManager content server cache manager
     * @throws WebApplicationException if the user has no avatar file
     * @throws ViewerConfigurationException if the API manager is not configured
     * @should not extend the content server image resource
     */
    public UserAvatarResource(
            @Context
            ContainerRequestContext context,
            @Context
            HttpServletRequest request,
            @Context
            HttpServletResponse response,
            @Parameter(description = "User id",
                    schema = @Schema(minimum = "1", maximum = "9223372036854775807"))
            @PathParam("userId")
            Long userId,
            @Context
            ContentServerCacheManager cacheManager) throws WebApplicationException, ViewerConfigurationException {
        try {
            this.imageURI = ImageLocator.resolveImageUri("", ImageLocator.decode(getMediaFileUrl(userId).toString()));
        } catch (IllegalRequestException e) {
            this.initializationException = e;
        }
        this.support = new ImageDeliverySupport(request, response, context, cacheManager);
        this.cacheManager = cacheManager;
        AbstractApiUrlManager urls = DataManager.getInstance().getRestApiManager().getDataApiManager().orElse(null);
        if (urls == null) {
            throw new ViewerConfigurationException("Could not initioalize API manager, check configuration.");
        }
        if (this.imageURI != null) {
            request.setAttribute("filename", this.imageURI.toString());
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
     * @throws WebApplicationException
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
     * @param userId database ID of the user
     * @return Optional<Path>
     * @throws IOException
     */
    public static Optional<Path> getUserAvatarFile(Long userId) throws IOException {
        Path folder = getUserAvatarFolder();
        if (!Files.isDirectory(folder)) {
            Files.createDirectories(folder);
        }
        String baseFilename = FILENAME_TEMPLATE.replace("{id}", userId.toString());
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> FilenameUtils.getBaseName(file.getFileName().toString()).equals(baseFilename)).findAny();
        }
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
    @ContentServerImageInfoBinding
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
        throwInitializationException();
        return support.redirectToInfo(resourceURI);
    }

    /**
     * Streams the avatar image file unchanged, as an original gif.
     *
     * @return streaming output that copies the source file
     * @throws ContentLibException if the source file cannot be found or read
     */
    @GET
    @jakarta.ws.rs.Path("/full.gif")
    @Produces("image/gif")
    @ContentServerImageBinding
    @Operation(tags = { "users" }, summary = "Returns the avatar image file of the given user unchanged as gif",
            description = "Delivers the source file of the user's avatar byte for byte, without any IIIF transformation. Intended for"
                    + " animated gif files, whose animation a IIIF image request would lose.")
    @ApiResponse(responseCode = "200", description = "The unchanged image file",
            content = @Content(mediaType = "image/gif", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public StreamingOutput getGif() throws ContentLibException {
        throwInitializationException();
        return support.originalFile(imageURI);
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
    @ContentServerPdfBinding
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
        throwInitializationException();
        return support.pdf(imageURI);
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
     */
    @GET
    @jakarta.ws.rs.Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpeg", "image/png", "image/tif" })
    @ContentServerImageBinding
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
        throwInitializationException();
        return support.image(imageURI, new IiifImageParameters(region, size, rotation, quality, format));
    }

    /**
     * Returns the IIIF image information of the avatar image.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be found or read
     */
    @GET
    @jakarta.ws.rs.Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @ContentServerImageInfoBinding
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
        throwInitializationException();
        return support.imageInformation(imageURI, resourceURI);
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
    @ContentServerImageInfoBinding
    @Operation(tags = { "users" }, summary = "IIIF image information for the avatar image of the given user as XML",
            description = "Returns the IIIF Image API 2.1.1 information document of the user's avatar image as XML, with dimensions,"
                    + " available sizes and tiles.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(implementation = ImageInformation.class)))
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsXml() throws ContentLibException {
        throwInitializationException();
        return support.imageInformationForXml(imageURI, resourceURI);
    }

    /**
     * Returns the source image uri of the avatar file.
     *
     * @return the image uri, or null if it could not be resolved
     */
    public URI getImageURI() {
        return imageURI;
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
     * Uploads a new avatar image for the currently authenticated user.
     *
     * @param enabled accepted for compatibility with the request schema, but not evaluated by this endpoint
     * @param uploadFilename file name to store the avatar under; only its extension is used to derive the stored file name, so an upload with a
     *            different extension than the current avatar is stored alongside it rather than replacing it
     * @param uploadedInputStream avatar image file content
     * @param fileDetail multipart content disposition metadata of the file part
     * @return a response indicating success, or the reason the upload was rejected
     */
    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    // CSRF protection: multipart/form-data is a CORS "simple request" and bypasses preflight,
    // so the Origin/Referer allowlist filter (CSRFRequestFilter) is the only browser-side guard
    // available when webapi.csrf is enabled.
    @CSRFGuarded
    @Operation(summary = "Upload a new avatar image for the current user", tags = { "users" },
            description = "The uploaded file always becomes the avatar of the currently authenticated user, not of the {userId} in the path."
                    + " It replaces an existing avatar file of the same extension; a different extension is stored alongside the old file"
                    + " instead of replacing it. The upload is limited to 16 MiB. The existing avatar file of the {userId} in the path is"
                    + " resolved before the upload is handled, so the operation answers with 404 for a user that has no avatar yet.")
    // required=true signals schemathesis that an empty body is not a valid test case,
    // preventing false "schema-compliant request rejected" failures for empty POSTs.
    @RequestBody(required = true, content = @Content(mediaType = "multipart/form-data",
            schemaProperties = {
                    @SchemaProperty(name = "file", schema = @Schema(type = "string", format = "binary", description = "The avatar image file")),
                    @SchemaProperty(name = "filename", schema = @Schema(type = "string", description = "File name to store the avatar under")),
                    @SchemaProperty(name = "enabled", schema = @Schema(type = "boolean",
                            description = "Accepted for compatibility with the request schema, but not evaluated by this endpoint")) }))
    @ApiResponse(responseCode = "200", description = "Avatar uploaded successfully")
    // 400 is returned when the {userId} path parameter is not a valid integer, or when
    // the framework rejects a missing/malformed multipart body before the method is invoked.
    @ApiResponse(responseCode = "400", description = "Invalid user ID or missing/malformed multipart body")
    @ApiResponse(responseCode = "403",
            description = "CSRF protection: Origin not in allowlist (only sent when webapi.csrf is enabled)")
    @ApiResponse(responseCode = "404", description = "The user in the path has no existing avatar file, which is resolved before the upload")
    @ApiResponse(responseCode = "406", description = "Invalid upload — missing file stream or no active user session")
    @ApiResponse(responseCode = "413",
            description = "Upload exceeds the maximum avatar size (mirrors the JSF maxsize attribute)")
    @ApiResponse(responseCode = "500", description = "Internal server error during file upload")
    public Response uploadAvatarFile(@DefaultValue("true")
    @FormDataParam("enabled")
    boolean enabled,
            @FormDataParam("filename")
            String uploadFilename,
            @FormDataParam("file")
            InputStream uploadedInputStream, @Parameter(hidden = true) @FormDataParam("file")
            FormDataContentDisposition fileDetail) {

        if (uploadedInputStream == null) {
            return Response.status(Status.NOT_ACCEPTABLE).entity("Upload stream is null").build();
        }
        Optional<User> user = getUser();
        if (!user.isPresent()) {
            return Response.status(Status.NOT_ACCEPTABLE).entity("No user session found").build();
        }

        Path mediaFolder = getUserAvatarFolder();
        Path mediaFile = getAvatarFilePath(uploadFilename, user.get().getId());
        try {

            // createDirectories is already idempotent; the previous exists() guard was redundant.
            Files.createDirectories(mediaFolder);

            try {
                FileTools.copyRejectingSymlinks(
                        uploadedInputStream, mediaFile,
                        MAX_AVATAR_UPLOAD_BYTES);
            } catch (IOException e) {
                if (e.getMessage() != null
                        && e.getMessage()
                                .startsWith(
                                        "Upload exceeds maximum"
                                                + " allowed size")) {
                    return Response.status(413)
                            .entity("Avatar upload exceeds"
                                    + " maximum allowed size of "
                                    + MAX_AVATAR_UPLOAD_BYTES
                                    + " bytes.")
                            .build();
                }
                throw e;
            }

            if (Files.exists(mediaFile) && Files.size(mediaFile) > 0) {
                logger.debug("Successfully downloaded file {}", mediaFile);
                //upload successful. TODO: check file integrity?
                removeFromImageCache(mediaFile, this.cacheManager);
                return Response.status(Status.OK).build();
            }
            String message = Messages.translate("admin__media_upload_error", servletRequest.getLocale(), mediaFile.getFileName().toString());
            // CWE-367: atomic single-syscall delete replaces previous exists()+delete() TOCTOU.
            Files.deleteIfExists(mediaFile);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity(message).build();
        } catch (FileAlreadyExistsException e) {
            String message =
                    Messages.translate("admin__media_upload_error_exists", servletRequest.getLocale(), mediaFile.getFileName().toString());
            return Response.status(Status.CONFLICT).entity(message).build();
        } catch (IOException e) {
            logger.error("Error uploading media file", e);
            String message = Messages.translate("admin__media_upload_error", servletRequest.getLocale(), mediaFile.getFileName().toString(),
                    e.getMessage());
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity(message).build();
        }
    }

    public static Path getAvatarFilePath(String uploadFilename, Long userId) {
        ImageFileFormat fileFormat = ImageFileFormat.getImageFileFormatFromFileExtension(uploadFilename);
        if (fileFormat != null) {
            String filename = FILENAME_TEMPLATE.replace("{id}", userId.toString()) + "." + fileFormat.getFileExtension();
            return getUserAvatarFolder().resolve(filename);
        }

        String filename = FILENAME_TEMPLATE.replace("{id}", userId.toString()) + "." + FilenameUtils.getExtension(uploadFilename);
        return getUserAvatarFolder().resolve(filename);
    }

    /**
     * Determines the current User from a bearer token or the session UserBean.
     *
     * @return Optional<User>
     */
    private Optional<User> getUser() {
        try {
            Optional<User> tokenUser = UserLoggedInFilter.getValidUserToken(servletRequest)
                    .map(token -> token.getUser());
            if (tokenUser.isPresent()) {
                return tokenUser;
            }
        } catch (DAOException e) {
            logger.warn("Error getting user from authorization token", e);
        }
        UserBean userBean = BeanUtils.getUserBeanFromSession(servletRequest.getSession());
        if (userBean == null) {
            logger.trace("Unable to get user: No UserBean found in session store.");
            return Optional.empty();
        }
        User user = userBean.getUser();
        if (user == null) {
            logger.trace("Unable to get user: No user found in session store UserBean instance");
            return Optional.empty();
        }
        return Optional.of(user);
    }

    public static void removeFromImageCache(Path file, ContentServerCacheManager cacheManager) {
        String identifier = file.getParent().getFileName().toString() + "_" + file.getFileName().toString().replace(".", "-");
        new CacheUtils(cacheManager).deleteFromCache(identifier, true, true);
    }

    private void throwInitializationException() throws ContentLibException {
        if (initializationException != null) {
            throw initializationException;
        }
    }

}
