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

import static io.goobi.viewer.api.rest.v1.ApiUrls.TEMP_MEDIA_FILES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.TEMP_MEDIA_FILES_FILE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.TEMP_MEDIA_FILES_FOLDER;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.glassfish.jersey.media.multipart.FormDataContentDisposition;
import org.glassfish.jersey.media.multipart.FormDataParam;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.goobi.viewer.api.rest.bindings.AdminLoggedInBinding;
import io.goobi.viewer.api.rest.bindings.CSRFGuarded;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.media.InvalidMediaFileNameException;
import io.goobi.viewer.api.rest.media.MediaFileName;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.managedbeans.CreateRecordBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

/**
 * Upload of resouces for DC record creation. Files uploaded here are directly written to a subfolder of the viewer hotfolder
 *
 * @author Florian Alpers
 */
@Hidden
@jakarta.ws.rs.Path(TEMP_MEDIA_FILES)
@ViewerRestServiceBinding
@AdminLoggedInBinding
@SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
public class TempMediaFileResource {

    private static final Logger logger = LogManager.getLogger(TempMediaFileResource.class);

    static final String MSG_INVALID_NAME = "Invalid folder or file name";

    /**
     * Maximum size in bytes accepted for a single uploaded temp-media file (2 GiB). The DC-record
     * creation UI advertises the same limit in the {@code admin__create_record__files__description}
     * message; keep the two in sync. Large TIFF facsimiles are common in newspaper/map workflows,
     * which is why this is much higher than the avatar cap, but bounded so an authenticated admin
     * cannot exhaust the disk by accident or by a compromised account.
     */
    private static final long MAX_TEMP_MEDIA_UPLOAD_BYTES = 2L * 1024L * 1024L * 1024L;

    @Context
    protected HttpServletRequest servletRequest;
    @Context
    protected HttpServletResponse servletResponse;
    @Inject
    private ApiUrls urls;

    /**
     * Upload a file to the hotfolder.
     *
     * @param foldername target subfolder name in the temp media directory
     * @param enabled whether the upload is enabled (form parameter)
     * @param filename desired name for the uploaded file
     * @param uploadedInputStream input stream of the uploaded file data
     * @param fileDetail multipart content disposition metadata for the upload
     * @return a json response with a result message
     */
    @POST
    @jakarta.ws.rs.Path(TEMP_MEDIA_FILES_FOLDER)
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    // CSRF protection: multipart/form-data is a CORS "simple request" and bypasses preflight,
    // so the Origin/Referer allowlist filter (CSRFRequestFilter) is the only browser-side guard
    // available when webapi.csrf is enabled. The existing 403 description is extended below.
    @CSRFGuarded
    @Operation(summary = "Upload a media file to the temporary hotfolder for DC record creation", tags = { "media" })
    @ApiResponse(responseCode = "200", description = "File uploaded successfully")
    @ApiResponse(responseCode = "400", description = "Invalid filename or missing upload stream")
    @ApiResponse(responseCode = "401", description = "Not authenticated")
    @ApiResponse(responseCode = "403",
            description = "Not authorized (admin login required) or CSRF protection violated (when webapi.csrf is enabled)")
    @ApiResponse(responseCode = "413", description = "Upload exceeds the maximum allowed size")
    @ApiResponse(responseCode = "500", description = "Internal error during file upload")
    public Response uploadMediaFiles(
            @Parameter(description = "Target folder name") @PathParam("folder") String foldername,
            @DefaultValue("true") @FormDataParam("enabled") boolean enabled,
            @FormDataParam("filename") String filename, @FormDataParam("file") InputStream uploadedInputStream,
            @FormDataParam("file") FormDataContentDisposition fileDetail) {
        if (!hasValidNames(foldername)) {
            return Response.status(Status.BAD_REQUEST).entity(errorMessage(MSG_INVALID_NAME)).build();
        }

        try {

            if (uploadedInputStream == null) {
                return Response.status(Status.NOT_ACCEPTABLE).entity(errorMessage("Upload stream is null")).build();
            }

            CreateRecordBean bean = BeanUtils.getCreateRecordBean();
            if (bean == null) {
                return Response.status(Status.INTERNAL_SERVER_ERROR).entity(errorMessage("No bean found containing record data")).build();
            }

            Path targetDir = getTargetDir(foldername);
            if (!Files.isDirectory(targetDir)) {
                Files.createDirectories(targetDir);
            }
            if (!Files.isDirectory(targetDir)) {
                return Response.status(Status.INTERNAL_SERVER_ERROR).entity(errorMessage("No target directory for upload available")).build();
            }
            // Sanitize filename to prevent path traversal attacks (e.g. "../../etc/passwd")
            final String sanitizedFilename;
            try {
                sanitizedFilename = FileTools.sanitizeFileName(filename);
            } catch (IllegalArgumentException e) {
                return Response.status(Status.BAD_REQUEST).entity(errorMessage("Invalid filename")).build();
            }
            if (!hasValidNames(sanitizedFilename)) {
                return Response.status(Status.BAD_REQUEST).entity(errorMessage(MSG_INVALID_NAME)).build();
            }
            Path targetFile = targetDir.resolve(sanitizedFilename);

            try {
                // Defense-in-depth (CWE-59): use OS-enforced NOFOLLOW open via the helper
                // instead of Files.copy(...), which would follow symlinks at the target path
                // and could be abused to overwrite files outside the temp media folder.
                FileTools.copyRejectingSymlinks(uploadedInputStream, targetFile);

                if (Files.exists(targetFile) && Files.size(targetFile) > 0) {
                    return Response.status(Status.OK).entity(message("Successfully uploaded " + targetFile)).build();
                }
                throw new IOException("Uploaded file doesn't exist or is empty");
            } catch (IOException e) {
                if (e.getMessage() != null && e.getMessage().startsWith("Upload exceeds maximum allowed size")) {
                    return Response.status(413)
                            .entity(errorMessage("Upload exceeds maximum allowed size of " + MAX_TEMP_MEDIA_UPLOAD_BYTES + " bytes."))
                            .build();
                }
                String message = Messages.translate("admin__media_upload_error", servletRequest.getLocale(), targetFile.getFileName().toString());
                // The helper already deletes the partial file on size-limit abort, but other
                // IOExceptions (write failures etc.) leave the target around — clean up here.
                try {
                    // CWE-367: atomic single-syscall delete replaces previous exists()+delete()
                    // TOCTOU pattern where the file state could change between the two calls.
                    Files.deleteIfExists(targetFile);
                } catch (IOException e1) {
                    logger.error("Error deleting failed upload file {}", targetFile, e1);
                }
                return Response.status(Status.INTERNAL_SERVER_ERROR).entity(errorMessage(message)).build();
            }
        } catch (IOException e) {
            logger.error("Error uploading file to folder {}", foldername, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity(errorMessage("Unknown error")).build();
        }
    }

    /**
     * Gets a filename list of all uploaded files in the media directory of the given folder.
     *
     * @param folder name of the target subfolder to list
     * @return a filename list of all uploaded files in the media folder
     */
    @GET
    @jakarta.ws.rs.Path(TEMP_MEDIA_FILES_FOLDER)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "List all uploaded temporary media files in the given folder", tags = { "media" })
    @ApiResponse(responseCode = "200", description = "List of uploaded file URIs")
    @ApiResponse(responseCode = "401", description = "Not authenticated")
    @ApiResponse(responseCode = "403", description = "Not authorized (admin login required)")
    @ApiResponse(responseCode = "500", description = "Internal error reading upload directory")
    public Response getUploadedFiles(@Parameter(description = "Target folder name") @PathParam("folder") String folder) {
        if (!hasValidNames(folder)) {
            return Response.status(Status.BAD_REQUEST).entity(errorMessage(MSG_INVALID_NAME)).build();
        }

        try {
            CreateRecordBean bean = BeanUtils.getCreateRecordBean();
            if (bean == null) {
                return Response.status(Status.INTERNAL_SERVER_ERROR).entity(errorMessage("No bean found containing record data")).build();
            }

            List<URI> uploadedFiles = new ArrayList<>();
            Path targetDir = getTargetDir(folder);
            if (Files.isDirectory(targetDir)) {
                try (Stream<Path> stream = Files.list(targetDir)) {
                    uploadedFiles =
                            stream.map(this::getIiifUri).sorted((i1, i2) -> i1.toString().compareTo(i2.toString())).collect(Collectors.toList());
                } catch (IOException e) {
                    logger.error("Error reading upload directory {}", targetDir, e);
                    return Response.status(Status.INTERNAL_SERVER_ERROR)
                            .entity(errorMessage("Error reading upload directory"))
                            .build();
                }
            }
            try {
                String json = getAsJson(uploadedFiles);
                return Response.status(Status.OK).entity(json).build();
            } catch (JsonProcessingException e) {
                logger.error("Error serializing uploaded files list", e);
                return Response.status(Status.INTERNAL_SERVER_ERROR).entity(errorMessage("Error creating json object")).build();
            }

        } catch (IOException e) {
            logger.error("Error retrieving uploaded files: {}", e.getMessage(), e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity(errorMessage("Unknown error")).build();
        }
    }

    /**
     * Deletes all files uploaded for the given folder.
     *
     * @param folder name of the target subfolder whose files are deleted
     * @return a 200 response if deletion was successful, otherwise 500
     */
    @DELETE
    @jakarta.ws.rs.Path(TEMP_MEDIA_FILES_FOLDER)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Delete all uploaded temporary media files in the given folder", tags = { "media" })
    @ApiResponse(responseCode = "200", description = "All files deleted successfully")
    @ApiResponse(responseCode = "401", description = "Not authenticated")
    @ApiResponse(responseCode = "403", description = "Not authorized (admin login required)")
    @ApiResponse(responseCode = "500", description = "Internal error deleting files")
    public Response deleteUploadedFiles(@Parameter(description = "Target folder name") @PathParam("folder") String folder) {
        if (!hasValidNames(folder)) {
            return Response.status(Status.BAD_REQUEST).entity(errorMessage(MSG_INVALID_NAME)).build();
        }

        try {
            CreateRecordBean bean = BeanUtils.getCreateRecordBean();
            if (bean == null) {
                return Response.status(Status.INTERNAL_SERVER_ERROR).entity("No bean found containing record data").build();
            }

            Path targetDir = getTargetDir(folder);
            if (Files.isDirectory(targetDir)) {
                try (Stream<Path> stream = Files.list(targetDir)) {
                    List<Path> uploadedFiles = stream.collect(Collectors.toList());
                    for (Path file : uploadedFiles) {
                        Files.delete(file);
                    }
                } catch (IOException e) {
                    logger.error("Error deleting files in upload directory {}", targetDir, e);
                    return Response.status(Status.INTERNAL_SERVER_ERROR)
                            .entity(errorMessage("Error deleting upload directory contents"))
                            .build();
                }
            }
            return Response.status(Status.OK).build();
        } catch (IOException e) {
            logger.error("Error deleting uploaded files for folder {}", folder, e);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity(errorMessage("Unknown error")).build();
        }
    }

    /**
     * Checks decoded folder and file name parameters of the write routes with the strict media file name rules, which also apply when the
     * uploaded images are later delivered through the content server.
     *
     * @param names decoded folder and file names
     * @return true if every name follows the rules
     * @should reject traversal and escape sequences
     * @should accept upload folder and file names
     */
    static boolean hasValidNames(String... names) {
        try {
            for (String name : names) {
                MediaFileName.requireValid(name, MediaFileName.Profile.STRICT);
            }
            return true;
        } catch (InvalidMediaFileNameException e) {
            return false;
        }
    }

    public static String errorMessage(String string) {
        return message(string);
    }

    public static String message(String string) {
        try {
            return new ObjectMapper().writeValueAsString(Map.of("message", string));
        } catch (JsonProcessingException e) {
            return "{\"message\":\"internal error\"}";
        }
    }

    /**
     * Gets the appropriate media subfolder for foldername in the viewer hotfolder.
     *
     * @param foldername name of the target subfolder
     * @return the folder for upload
     * @throws IOException if an I/O error occurs
     */
    public static Path getTargetDir(String foldername) throws IOException {
        return Paths.get(DataManager.getInstance().getConfiguration().getViewerHome())
                .resolve(DataManager.getInstance().getConfiguration().getTempMediaFolder())
                .resolve(Paths.get(foldername).getFileName());
    }

    /**
     * @param file path to the uploaded file
     * @return {@link URI}
     */
    private URI getIiifUri(Path file) {
        String filename = file.getFileName().toString();
        String folder = file.getParent().getFileName().toString();
        String uri = urls.path(TEMP_MEDIA_FILES, TEMP_MEDIA_FILES_FILE).params(folder, filename).build();
        String iiifUri = BeanUtils.getImageDeliveryBean().getThumbs().getSquareThumbnailUrl(URI.create(uri));
        return URI.create(iiifUri);
    }

    private static String getAsJson(List list) throws JsonProcessingException {
        ObjectMapper mapper = new ObjectMapper();
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mapper.configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, true);
        return mapper.writeValueAsString(list);
    }
}
