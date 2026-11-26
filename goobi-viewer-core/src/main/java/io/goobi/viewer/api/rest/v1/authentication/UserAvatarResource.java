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
import java.util.stream.Stream;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;

import de.unigoettingen.sub.commons.cache.CacheUtils;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.CORSBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerImageInfoBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ImageResource;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

/**
 * REST resource for retrieving user avatar images.
 *
 * <p>Avatars are uploaded through the user profile page only; this resource has no upload method.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(USERS_USER_AVATAR_IMAGE)
@CORSBinding
public class UserAvatarResource extends ImageResource {

    @Context
    protected HttpServletRequest servletRequest;
    @Context
    protected HttpServletResponse servletResponse;

    private static final String FILENAME_TEMPLATE = "user_{id}";

    /** Formats accepted as avatar images; matches the {@code accept} attribute of the upload field in {@code userAvatar.xhtml}. */
    private static final Set<ImageFileFormat> ALLOWED_AVATAR_FORMATS = Set.of(ImageFileFormat.PNG, ImageFileFormat.JPG, ImageFileFormat.TIFF);

    public UserAvatarResource(
            @Context ContainerRequestContext context,
            @Context HttpServletRequest request,
            @Context HttpServletResponse response,
            @Parameter(description = "User id",
                    schema = @Schema(minimum = "1", maximum = "9223372036854775807")) @PathParam("userId") Long userId,
            @Context ContentServerCacheManager cacheManager) throws WebApplicationException, ViewerConfigurationException {
        super(context, request, response, "", getMediaFileUrl(userId).toString(), cacheManager);
        AbstractApiUrlManager urls = DataManager.getInstance().getRestApiManager().getDataApiManager().orElse(null);
        if (urls == null) {
            throw new ViewerConfigurationException("Could not initioalize API manager, check configuration.");
        }
        request.setAttribute("filename", this.imageURI.toString());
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

    @Override
    public void createResourceURI(HttpServletRequest request, String directory, String filename) throws IllegalRequestException {
        //don't do anyhting. The resource url has already been set in constructor
    }

    /**
     * Redirects to the canonical {@code info.json} url of this user's avatar image.
     *
     * @return a 303 redirect response
     */
    @Override
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @ContentServerImageInfoBinding
    @Operation(tags = { "users" }, summary = "IIIF image identifier for an uploaded user avatar image. Returns a IIIF 2.1.1 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for this user's avatar image;"
                    + " the target URL is the resource's own base URL with \"/info.json\" appended.")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    // 400 is returned when the path parameter {userId} cannot be parsed as a valid integer
    @ApiResponse(responseCode = "400", description = "Invalid user ID")
    @ApiResponse(responseCode = "404", description = "No avatar found for the given user")
    // 500 is returned by ContentLib when the avatar image file cannot be read (e.g. corrupt file)
    @ApiResponse(responseCode = "500", description = "Error reading avatar image")
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        return super.redirectToCanonicalImageInfo();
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
