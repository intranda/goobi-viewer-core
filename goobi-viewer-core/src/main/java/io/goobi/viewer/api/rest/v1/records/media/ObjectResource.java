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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_3D;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_3D_AUXILIARY_FILE_1;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_3D_AUXILIARY_FILE_1_ALT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_3D_AUXILIARY_FILE_2;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_3D_AUXILIARY_FILE_2_ALT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_3D_INFO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_3D_SCENE;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONException;
import org.json.JSONObject;

import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.bindings.AdminLoggedInBinding;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.bindings.MediaResourceBinding;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
import io.goobi.viewer.api.rest.media.InvalidMediaFileNameException;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileNotFoundException;
import io.goobi.viewer.api.rest.media.MediaFileResolutionFilter;
import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.MediaPaths;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.model.MediaResourceHelper;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.media.voyager.VoyagerSceneBuilder;
import io.goobi.viewer.model.viewer.object.ObjectInfo;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * JAX-RS resource that serves 3D object files (model, companion files, scene and object information) for a given record. Endpoints are bound
 * under the {@code RECORDS_FILES_3D} path; scene metadata can also be written back via PUT requests by authenticated admins.
 *
 * <p>The model and its companion files are resolved and their access decided by the media file resolution ({@link MediaFileResolutionFilter}):
 * the model must be listed in the index of the record with a model extension; companion files ({@code .mtl}, {@code .bin}, textures) are
 * served from the companion folder {@code <media folder>/<model base name>/} or from the media folder itself, never files that belong to the
 * indexed files of the record. Files are read without following a symbolic link at the file itself.
 *
 * @author Florian Alpers
 */

@Hidden
@jakarta.ws.rs.Path(RECORDS_FILES_3D)
@CORSBinding
public class ObjectResource {

    private static final Logger logger = LogManager.getLogger(ObjectResource.class);

    private static final String SCENE_FILE_SUFFIX = ".svx.json";

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    private final ContainerRequestContext requestContext;
    private final String pi;
    private final AbstractApiUrlManager urls;

    /**
     * Creates a new ObjectResource instance.
     *
     * @param context JAX-RS container request context
     * @param request incoming HTTP servlet request
     * @param response outgoing HTTP servlet response
     * @param pi persistent identifier of the record
     * @param filename filename of the 3D object file
     */
    public ObjectResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Parameter(description = "Persistent identifier of the record") @PathParam("pi") String pi,
            @Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename) {
        RecordsFilesImageResource.requireValidPi(pi);
        this.requestContext = context;
        this.pi = pi;
        this.urls = DataManager.getInstance().getRestApiManager().getDataApiManager().orElse(new ApiUrls());
    }

    /**
     * getInfo.
     *
     * @param request incoming HTTP request providing the request URL
     * @param response outgoing HTTP response (unused, injected by JAX-RS)
     * @return the ObjectInfo describing the 3D object and its associated resource URIs
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return 403 if access to the file is denied
     * @should list only resources the companion routes deliver
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_INFO)
    @Produces({ MediaType.APPLICATION_JSON })
    @MediaFileBinding(kind = MediaFileKind.OBJECT_3D)
    @Operation(summary = "Get 3D object information for a record file", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Object information",
            content = @Content(mediaType = MediaType.APPLICATION_JSON))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "500", description = "Internal error reading object information")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public ObjectInfo getInfo(@Context HttpServletRequest request, @Context HttpServletResponse response)
            throws PresentationException, IndexUnreachableException {
        ResolvedMediaFile model = MediaFiles.require(requestContext);

        try {
            URI objectURI = new URI(request.getRequestURL().toString().replaceAll("/(info.json)?$", ""));
            URI relativeURI = URI.create(objectURI.getPath());
            List<URI> resourceURIs = new ArrayList<>();
            for (String companion : new MediaFileResolver().listObjectCompanions(model)) {
                resourceURIs.add(new URI(null, null, objectURI.getPath() + "/" + companion, null));
            }
            ObjectInfo info = new ObjectInfo(relativeURI);
            info.setResources(resourceURIs);

            try {
                info.setSize(info.getUri(), Files.size(model.path()));
            } catch (IOException e) {
                logger.error("Error determining file size of the 3D model of {}: {}", pi, e.toString());
            }

            return info;
        } catch (IOException | URISyntaxException e) {
            throw new PresentationException(e.getMessage(), e);
        }

    }

    /**
     * Returns the Voyager scene of the 3D model: the stored {@code .svx.json} file in the media folder of the record if present, otherwise a scene
     * built from the model file.
     *
     * @return Voyager scene JSON
     * @should return 403 if access to the file is denied
     * @should fall back to built scene if stored scene is invalid
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_SCENE)
    @Produces({ MediaType.APPLICATION_JSON })
    @MediaFileBinding(kind = MediaFileKind.OBJECT_3D)
    @Operation(summary = "Get Voyager scene description for a 3D object", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Voyager scene JSON",
            content = @Content(mediaType = MediaType.APPLICATION_JSON))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "500", description = "Error reading media directory or scene file")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public Response getScene() {
        ResolvedMediaFile model = MediaFiles.require(requestContext);
        String modelName = model.indexedNames().get(0);
        String baseFilename = FilenameUtils.getBaseName(modelName);
        try {
            Optional<Path> svxFile = MediaPaths.confine(DataFileTools.getMediaFolder(pi), List.of(baseFilename + SCENE_FILE_SUFFIX));
            if (svxFile.isPresent()) {
                try (InputStream in = MediaPaths.openNoFollow(svxFile.get())) {
                    String scene = IOUtils.toString(in, StringTools.DEFAULT_CHARSET);
                    JSONObject json = new JSONObject(scene); //just check that this is valid json
                    return Response.ok(scene).build();
                } catch (IOException | JSONException e) {
                    logger.error("Error reading the scene file of the 3D model of {}: {}", pi, e.toString());
                }
            }
        } catch (IOException | PresentationException | IndexUnreachableException e) {
            logger.error("Error reading media directory for {}", pi, e);
            return Response.serverError().entity("Error reading media directory").build();
        }
        String path = this.urls.path(RECORDS_FILES_3D).params(this.pi, modelName).buildURI().getPath();
        return Response.ok(new VoyagerSceneBuilder(baseFilename).addModel(URI.create(path), model.path()).build()).build();
    }

    /**
     * Saves the Voyager scene of the 3D model as {@code <model base name>.svx.json} in the media folder of the record. The model is looked up
     * like for the read routes; the scene file is written without following a symbolic link.
     *
     * @param scene Voyager scene JSON
     * @return 200 if saved; 400 for an invalid model name; 404 if the record lists no such model; 409 if the scene file is a symbolic link; 500
     *         if the file cannot be written
     * @should write scene of indexed model into media folder of record
     * @should not write through symbolic link
     * @should reject request without admin login
     */
    @PUT
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_SCENE)
    @Consumes({ MediaType.APPLICATION_JSON })
    @AdminLoggedInBinding
    @SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
    @Operation(summary = "Save a Voyager scene description for a 3D object", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Scene saved successfully")
    @ApiResponse(responseCode = "400", description = "Invalid file name")
    @ApiResponse(responseCode = "401", description = "Admin login required")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "409", description = "The scene file is a symbolic link")
    @ApiResponse(responseCode = "500", description = "Error writing scene file")
    public Response setScene(String scene) {
        String rawName = requestContext.getUriInfo().getPathParameters(false).getFirst("filename");
        Path svxFile = null;
        try {
            String modelName = new MediaFileResolver().findModel(pi, rawName);
            svxFile = DataFileTools.getMediaFolder(pi).resolve(FilenameUtils.getBaseName(modelName) + SCENE_FILE_SUFFIX);
            if (Files.isSymbolicLink(svxFile)) {
                logger.debug("Voyager scene file of {} is a symbolic link and is not overwritten", pi);
                return Response.status(Status.CONFLICT).entity("Scene file cannot be written").build();
            }
            Files.writeString(svxFile, scene, StringTools.DEFAULT_CHARSET, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        } catch (InvalidMediaFileNameException e) {
            return Response.status(Status.BAD_REQUEST).entity("Invalid file name").build();
        } catch (MediaFileNotFoundException e) {
            return Response.status(Status.NOT_FOUND).entity("Object file not found").build();
        } catch (IOException | PresentationException | IndexUnreachableException e) {
            if (svxFile != null && Files.isSymbolicLink(svxFile)) {
                // Replaced by a symbolic link after the check; the write refused to follow it
                logger.debug("Voyager scene file of {} is a symbolic link and is not overwritten", pi);
                return Response.status(Status.CONFLICT).entity("Scene file cannot be written").build();
            }
            logger.error("Error writing voyager scene file of {}", pi, e);
            return Response.serverError().entity("Error writing voyager scene file").build();
        }
        return Response.ok().build();
    }

    /**
     * getObject.
     *
     * @param request incoming HTTP request (unused, injected by JAX-RS)
     * @param response outgoing HTTP response for setting content headers
     * @return a StreamingOutput that writes the 3D object file content to the response
     * @throws java.io.IOException if any.
     * @should return 403 if access to the file is denied
     * @should return 404 for files that are no 3D objects
     * @should deliver model of open record and deny every route of restricted record
     */
    @GET
    @Produces({ MediaType.TEXT_PLAIN })
    @MediaFileBinding(kind = MediaFileKind.OBJECT_3D)
    @Operation(summary = "Serve a 3D object file for a record", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "3D object file content", content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "500", description = "Error reading object file")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @MediaResourceBinding
    public StreamingOutput getObject(@Context HttpServletRequest request, @Context HttpServletResponse response) throws IOException {
        ResolvedMediaFile model = MediaFiles.require(requestContext);
        new MediaResourceHelper(DataManager.getInstance().getConfiguration()).setContentHeaders(servletResponse, model.indexedNames().get(0),
                model.path());
        return streamWithoutFollowingLinks(model.path());
    }

    /**
     * getObjectResource.
     *
     * @param request incoming HTTP request (unused, injected by JAX-RS)
     * @param response outgoing HTTP response (unused, injected by JAX-RS)
     * @param pi persistent identifier of the record
     * @param subfolder first-level subfolder under the media directory
     * @param auxfilename filename of the auxiliary resource to serve
     * @return a StreamingOutput that writes the auxiliary resource file content (one subfolder level) to the response
     * @should return 403 if access to the file is denied
     * @should return 404 for folders other than the resource folder of the model
     * @should deliver companion files from companion folder and flat media folder
     * @should return 404 for companion of other model or record
     * @should reject parent directory segments with 400
     * @should return 404 for companion files that are symbolic links
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_AUXILIARY_FILE_1)
    @Produces({ MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Serve an auxiliary resource file for a 3D object (one subfolder level)", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Auxiliary resource file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Record not found, the model is not listed in the record's index, or the file is not a"
            + " companion file of the model")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @MediaFileBinding(kind = MediaFileKind.OBJECT_3D_AUX)
    @MediaResourceBinding
    public StreamingOutput getObjectResource(@Context HttpServletRequest request, @Context HttpServletResponse response, @PathParam("pi") String pi,
            @PathParam("subfolder") String subfolder, @PathParam("auxfilename") final String auxfilename) {
        return streamWithoutFollowingLinks(MediaFiles.require(requestContext).path());
    }

    /**
     * getObjectResource2.
     *
     * @param request incoming HTTP request (unused, injected by JAX-RS)
     * @param response outgoing HTTP response (unused, injected by JAX-RS)
     * @param pi persistent identifier of the record
     * @param subfolder first-level subfolder under the media directory
     * @param auxfilename filename of the auxiliary resource to serve
     * @return a StreamingOutput that writes the auxiliary resource file content (alternate path, one subfolder level) to the response
     * @should never deliver files outside the companion scope for doubled slashes
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_AUXILIARY_FILE_1_ALT)
    @Produces({ MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Serve an auxiliary resource file for a 3D object (alternate path, one subfolder level)",
            tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Auxiliary resource file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Record not found, the model is not listed in the record's index, or the file is not a"
            + " companion file of the model")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @MediaFileBinding(kind = MediaFileKind.OBJECT_3D_AUX)
    @MediaResourceBinding
    public StreamingOutput getObjectResource2(@Context HttpServletRequest request, @Context HttpServletResponse response, @PathParam("pi") String pi,
            @PathParam("subfolder") String subfolder, @PathParam("auxfilename") final String auxfilename) {
        return getObjectResource(request, response, pi, subfolder, auxfilename);
    }

    /**
     * getObjectResource.
     *
     * @param request incoming HTTP request (unused, injected by JAX-RS)
     * @param response outgoing HTTP response (unused, injected by JAX-RS)
     * @param pi persistent identifier of the record
     * @param subfolder1 first-level subfolder under the media directory
     * @param subfolder2 second-level subfolder under subfolder1
     * @param auxfilename filename of the auxiliary resource to serve
     * @return a StreamingOutput that writes the auxiliary resource file content (two subfolder levels) to the response
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_AUXILIARY_FILE_2)
    @Produces({ MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Serve an auxiliary resource file for a 3D object (two subfolder levels)", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Auxiliary resource file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Record not found, the model is not listed in the record's index, or the file is not a"
            + " companion file of the model")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @MediaFileBinding(kind = MediaFileKind.OBJECT_3D_AUX)
    @MediaResourceBinding
    public StreamingOutput getObjectResource(@Context HttpServletRequest request, @Context HttpServletResponse response, @PathParam("pi") String pi,
            @PathParam("subfolder") String subfolder1, @PathParam("subsubfolder") String subfolder2, @PathParam("auxfilename") String auxfilename) {
        return streamWithoutFollowingLinks(MediaFiles.require(requestContext).path());
    }

    /**
     * getObjectResource2.
     *
     * @param request incoming HTTP request (unused, injected by JAX-RS)
     * @param response outgoing HTTP response (unused, injected by JAX-RS)
     * @param pi persistent identifier of the record
     * @param subfolder1 first-level subfolder under the media directory
     * @param subfolder2 second-level subfolder under subfolder1
     * @param auxfilename filename of the auxiliary resource to serve
     * @return a StreamingOutput that writes the auxiliary resource file content (alternate path, two subfolder levels) to the response
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_AUXILIARY_FILE_2_ALT)
    @Produces({ MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Serve an auxiliary resource file for a 3D object (alternate path, two subfolder levels)",
            tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Auxiliary resource file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Record not found, the model is not listed in the record's index, or the file is not a"
            + " companion file of the model")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @MediaFileBinding(kind = MediaFileKind.OBJECT_3D_AUX)
    @MediaResourceBinding
    public StreamingOutput getObjectResource2(@Context HttpServletRequest request, @Context HttpServletResponse response, @PathParam("pi") String pi,
            @PathParam("subfolder") String subfolder1, @PathParam("subsubfolder") String subfolder2, @PathParam("auxfilename") String auxfilename) {
        return getObjectResource(request, response, pi, subfolder1, subfolder2, auxfilename);
    }

    /**
     * Streams a resolved file without following a symbolic link at the file itself.
     */
    private static StreamingOutput streamWithoutFollowingLinks(Path path) {
        return out -> {
            try (InputStream in = MediaPaths.openNoFollow(path)) {
                IOUtils.copy(in, out);
            }
        };
    }
}
