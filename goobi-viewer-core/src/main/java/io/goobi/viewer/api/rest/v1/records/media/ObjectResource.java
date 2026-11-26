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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.persistence.exceptions.JSONException;
import org.json.JSONObject;

import de.unigoettingen.sub.commons.contentlib.servlet.rest.CORSBinding;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.bindings.AccessConditionBinding;
import io.goobi.viewer.api.rest.bindings.AdminLoggedInBinding;
import io.goobi.viewer.api.rest.bindings.MediaResourceBinding;
import io.goobi.viewer.api.rest.filters.AccessConditionRequestFilter;
import io.goobi.viewer.api.rest.model.MediaResourceHelper;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.media.voyager.VoyagerSceneBuilder;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.object.ObjectInfo;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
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
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * JAX-RS resource that serves 3D object files (scene, auxiliary files, and scene-info JSON) for a given record. Endpoints are bound under the
 * {@code RECORDS_FILES_3D} path and enforce access-condition checks; scene metadata can also be written back via PUT requests by authenticated
 * admins.
 *
 * <p>Only 3D model files, their companion files next to them ({@code .mtl}, {@code .bin}) and files in the model's resource folder
 * {@code <media folder>/<model base name>/} are served; every other file of the media folder is answered with 404. Access is checked by
 * {@link AccessConditionRequestFilter} against the requested file name with {@link IPrivilegeHolder#PRIV_VIEW_IMAGES}.
 *
 * @author Florian Alpers
 */

@Hidden
@jakarta.ws.rs.Path(RECORDS_FILES_3D)
@AccessConditionBinding
@CORSBinding
public class ObjectResource {

    private static final Logger logger = LogManager.getLogger(ObjectResource.class);

    private static final Set<String> MODEL_EXTENSIONS = Set.of("obj", "ply", "stl", "fbx", "3ds", "gltf", "glb", "x3d", "x3dv", "x3db");
    /** Files loaded relative to a model file: OBJ materials and glTF buffers. */
    private static final Set<String> COMPANION_EXTENSIONS = Set.of("mtl", "bin");

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    private final String pi;
    private final String filename;
    private final AbstractApiUrlManager urls;

    /**
     * @param context JAX-RS container request context
     * @param request incoming HTTP servlet request
     * @param response outgoing HTTP servlet response
     * @param pi persistent identifier of the record
     * @param filename filename of the 3D object file
     */
    public ObjectResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Parameter(description = "Persistent identifier of the record") @PathParam("pi") String pi,
            @Parameter(description = "Filename of the image") @PathParam("filename") String filename) {
        RecordsFilesImageResource.requireValidPi(pi);
        request.setAttribute("pi", pi);
        request.setAttribute("filename", filename);
        request.setAttribute(AccessConditionRequestFilter.REQUIRED_PRIVILEGE,
                RecordsFilesImageResource.getRequiredPrivileges(IPrivilegeHolder.PRIV_VIEW_IMAGES));
        this.pi = pi;
        this.filename = filename;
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
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_INFO)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Get 3D object information for a record file", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Object information",
            content = @Content(mediaType = MediaType.APPLICATION_JSON))
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "500", description = "Internal error reading object information")
    public ObjectInfo getInfo(@Context HttpServletRequest request, @Context HttpServletResponse response)
            throws PresentationException, IndexUnreachableException {

        requireModelFile(filename);
        //        String baseURI = objectURI.replace(filename, "");
        String baseFilename = FilenameUtils.getBaseName(filename);
        Path mediaDirectory = DataFileTools.getMediaFolder(pi);

        try {
            URI objectURI = new URI(request.getRequestURL().toString().replaceAll("/(info.json)?$", ""));
            URI relativeURI = URI.create(objectURI.getPath());
            List<URI> resourceURIs = getResources(mediaDirectory.toString(), baseFilename, objectURI.toString()).stream()
                    .map(uri -> URI.create(uri.getPath()))
                    .toList();
            ObjectInfo info = new ObjectInfo(relativeURI);
            info.setResources(resourceURIs);

            //calculate sizes
            Path modelFile = mediaDirectory.resolve(filename);
            try {
                long modelSize = Files.size(modelFile);
                info.setSize(info.getUri(), modelSize);
            } catch (IOException e) {
                logger.error("Error determining file size of {}: {}", modelFile, e.toString());
            }

            return info;
        } catch (IOException | URISyntaxException e) {
            throw new PresentationException(e.getMessage(), e);
        }

    }

    /**
     * Returns the Voyager scene of the 3D model: the stored {@code .svx.json} file if present, otherwise a scene built from the model file.
     *
     * @return Voyager scene JSON
     * @should return 403 if access to the file is denied
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_SCENE)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Get Voyager scene description for a 3D object", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Voyager scene JSON",
            content = @Content(mediaType = MediaType.APPLICATION_JSON))
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "500", description = "Error reading media directory or scene file")
    public Response getScene() {
        requireModelFile(filename);
        String baseFilename = FilenameUtils.getBaseName(filename);
        String svxFilename = baseFilename + ".svx.json";
        try {
            Path mediaDirectory = DataFileTools.getMediaFolder(pi);

            Path svxFile = mediaDirectory.resolve(svxFilename);

            if (Files.exists(svxFile)) {

                try {
                    String scene = Files.readString(svxFile);
                    JSONObject json = new JSONObject(scene); //just check that this is valid json
                    return Response.ok(scene).build();
                } catch (IOException | JSONException e) {
                    logger.error("Error reading svx.json from {}: {}", svxFile, e.toString());
                }
            }

            Path modelFile = mediaDirectory.resolve(FileTools.sanitizeFileName(this.filename));
            if (Files.exists(modelFile)) {
                URI modelUri = this.urls.path(RECORDS_FILES_3D).params(this.pi, modelFile.getFileName().toString()).buildURI();
                String path = modelUri.getPath();
                return Response.ok(new VoyagerSceneBuilder(baseFilename).addModel(URI.create(path), modelFile).build()).build();
            }

        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Error reading media directory for {}", pi, e);
            return Response.serverError().entity("Error reading media directory").build();
        }
        return Response.ok().build();
    }

    @PUT
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_SCENE)
    @Consumes({ MediaType.APPLICATION_JSON })
    @AdminLoggedInBinding
    @SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
    @Operation(summary = "Save a Voyager scene description for a 3D object", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Scene saved successfully")
    @ApiResponse(responseCode = "401", description = "Admin login required")
    @ApiResponse(responseCode = "500", description = "Error writing scene file")
    public Response setScene(String scene) {

        String baseFilename = FilenameUtils.getBaseName(filename);
        String svxFilename = baseFilename + ".svx.json";
        try {
            Path mediaDirectory = DataFileTools.getMediaFolder(pi);

            Path svxFile = mediaDirectory.resolve(svxFilename);

            Files.writeString(
                    svxFile,
                    scene,
                    StringTools.DEFAULT_CHARSET,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

        } catch (IOException | PresentationException | IndexUnreachableException e) {
            logger.error("Error writing voyager scene file {}", svxFilename, e);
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
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return 403 if access to the file is denied
     * @should return 404 for files that are no 3D objects
     */
    @GET
    @Produces({ MediaType.TEXT_PLAIN })
    @Operation(summary = "Serve a 3D object file for a record", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "3D object file content", content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Object file not found")
    @ApiResponse(responseCode = "500", description = "Error reading object file")
    @MediaResourceBinding
    public StreamingOutput getObject(@Context HttpServletRequest request, @Context HttpServletResponse response)
            throws IOException, PresentationException, IndexUnreachableException {

        if (!isObjectFile(filename)) {
            throw new NotFoundException("Not a 3D object file: " + filename);
        }
        Path mediaDirectory = DataFileTools.getMediaFolder(pi);
        java.nio.file.Path objectPath = resolveWithin(mediaDirectory, filename);
        if (!objectPath.toFile().isFile()) {
            //try subfolders
            DirectoryStream.Filter<? super java.nio.file.Path> filter = new DirectoryStream.Filter<java.nio.file.Path>() {

                @Override
                public boolean accept(java.nio.file.Path entry) throws IOException {
                    return entry.endsWith(FilenameUtils.getBaseName(filename));
                }

            };

            try (DirectoryStream<java.nio.file.Path> folders = Files.newDirectoryStream(mediaDirectory, filter)) {
                for (java.nio.file.Path folder : folders) {
                    java.nio.file.Path filePath = folder.resolve(filename);
                    if (FileTools.isWithin(filePath, mediaDirectory) && Files.isRegularFile(filePath)) {
                        new MediaResourceHelper(DataManager.getInstance().getConfiguration()).setContentHeaders(servletResponse, filename, filePath);
                        return new ObjectStreamingOutput(filePath);
                    }
                }
            }

            throw new FileNotFoundException("File " + objectPath + " not found in file system");
        }
        new MediaResourceHelper(DataManager.getInstance().getConfiguration()).setContentHeaders(servletResponse, filename, objectPath);
        return new ObjectStreamingOutput(objectPath);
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
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return 403 if access to the file is denied
     * @should return 404 for folders other than the resource folder of the model
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_AUXILIARY_FILE_1)
    @Produces({ MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Serve an auxiliary resource file for a 3D object (one subfolder level)", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Auxiliary resource file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Auxiliary file not found")
    @MediaResourceBinding
    public StreamingOutput getObjectResource(@Context HttpServletRequest request, @Context HttpServletResponse response, @PathParam("pi") String pi,
            @PathParam("subfolder") String subfolder, @PathParam("auxfilename") final String auxfilename)
            throws IOException, PresentationException, IndexUnreachableException {

        requireResourceFolder(subfolder);
        Path mediaDirectory = DataFileTools.getMediaFolder(pi);
        java.nio.file.Path objectPath =
                resolveWithin(mediaDirectory, StringTools.cleanUserGeneratedData(subfolder), StringTools.cleanUserGeneratedData(auxfilename));
        if (!objectPath.toFile().isFile()) {
            throw new FileNotFoundException("File " + objectPath + " not found in file system");
        }

        return new ObjectStreamingOutput(objectPath);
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
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_AUXILIARY_FILE_1_ALT)
    @Produces({ MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Serve an auxiliary resource file for a 3D object (alternate path, one subfolder level)",
            tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Auxiliary resource file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Auxiliary file not found")
    @MediaResourceBinding
    public StreamingOutput getObjectResource2(@Context HttpServletRequest request, @Context HttpServletResponse response, @PathParam("pi") String pi,
            @PathParam("subfolder") String subfolder, @PathParam("auxfilename") final String auxfilename)
            throws IOException, PresentationException, IndexUnreachableException {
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
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_AUXILIARY_FILE_2)
    @Produces({ MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Serve an auxiliary resource file for a 3D object (two subfolder levels)", tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Auxiliary resource file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Auxiliary file not found")
    @MediaResourceBinding
    public StreamingOutput getObjectResource(@Context HttpServletRequest request, @Context HttpServletResponse response, @PathParam("pi") String pi,
            @PathParam("subfolder") String subfolder1, @PathParam("subsubfolder") String subfolder2, @PathParam("auxfilename") String auxfilename)
            throws IOException, PresentationException, IndexUnreachableException {

        requireResourceFolder(subfolder1);
        Path mediaDirectory = DataFileTools.getMediaFolder(pi);
        java.nio.file.Path objectPath = resolveWithin(mediaDirectory, StringTools.cleanUserGeneratedData(subfolder1),
                StringTools.cleanUserGeneratedData(subfolder2), StringTools.cleanUserGeneratedData(auxfilename));
        if (!objectPath.toFile().isFile()) {
            throw new FileNotFoundException("File " + objectPath + " not found in file system");
        }

        return new ObjectStreamingOutput(objectPath);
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
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_3D_AUXILIARY_FILE_2_ALT)
    @Produces({ MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Serve an auxiliary resource file for a 3D object (alternate path, two subfolder levels)",
            tags = { "records", "media" })
    @ApiResponse(responseCode = "200", description = "Auxiliary resource file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM))
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Auxiliary file not found")
    @MediaResourceBinding
    public StreamingOutput getObjectResource2(@Context HttpServletRequest request, @Context HttpServletResponse response, @PathParam("pi") String pi,
            @PathParam("subfolder") String subfolder1, @PathParam("subsubfolder") String subfolder2, @PathParam("auxfilename") String auxfilename)
            throws IOException, PresentationException, IndexUnreachableException {
        return getObjectResource(request, response, pi, subfolder1, subfolder2, auxfilename);
    }

    public static class ObjectStreamingOutput implements StreamingOutput {

        private java.nio.file.Path filePath;

        public ObjectStreamingOutput(java.nio.file.Path filePath) {
            this.filePath = filePath;
        }

        @Override
        public void write(OutputStream output) throws IOException, WebApplicationException {
            try {
                try (InputStream inputStream = new java.io.FileInputStream(this.filePath.toString())) {
                    IOUtils.copy(inputStream, output);
                }
            } catch (FileNotFoundException | SecurityException e) {
                throw new WebApplicationException(e);
            }

        }
    }

    /**
     * Checks whether the given name is a 3D model file name.
     *
     * @param name requested file name
     * @return true if name is a single path segment with a 3D model extension; false otherwise
     * @should return true for model extensions regardless of case
     * @should return false for image and document files
     * @should return false for companion files
     */
    static boolean isModelFile(String name) {
        return isPlainFileName(name) && MODEL_EXTENSIONS.contains(FilenameUtils.getExtension(name).toLowerCase(Locale.ROOT));
    }

    /**
     * Checks whether the given name may be served from the media folder: a 3D model file or a companion file loaded relative to it.
     *
     * @param name requested file name
     * @return true if name is a model or companion file name; false otherwise
     * @should return true for model and companion files
     * @should return false for image and document files
     */
    static boolean isObjectFile(String name) {
        return isModelFile(name)
                || isPlainFileName(name) && COMPANION_EXTENSIONS.contains(FilenameUtils.getExtension(name).toLowerCase(Locale.ROOT));
    }

    /**
     * Checks whether the given name is a single path segment that does not refer to the current or parent directory.
     *
     * @param name file or folder name
     * @return true if name can be resolved as one child of a folder; false otherwise
     * @should return false for blank names
     * @should return false for dot segments
     * @should return false for names with path separators
     * @should return true for plain names
     */
    static boolean isPlainFileName(String name) {
        return StringUtils.isNotBlank(name) && !".".equals(name) && !"..".equals(name) && StringUtils.containsNone(name, '/', '\\', '\0');
    }

    /**
     * Resolves the given single-segment names below the base folder.
     *
     * @param baseFolder folder to resolve in
     * @param names one path segment each
     * @return resolved path
     * @throws NotFoundException if a name is not a single path segment or the result is outside the base folder
     * @should resolve plain names
     * @should throw for parent directory segments
     * @should throw for names with path separators
     */
    static Path resolveWithin(Path baseFolder, String... names) {
        Path path = baseFolder;
        for (String name : names) {
            if (!isPlainFileName(name)) {
                throw new NotFoundException("Invalid file name: " + name);
            }
            path = path.resolve(name);
        }
        if (!FileTools.isWithin(path, baseFolder)) {
            throw new NotFoundException("Invalid file name");
        }
        return path;
    }

    private static void requireModelFile(String name) {
        if (!isModelFile(name)) {
            throw new NotFoundException("Not a 3D model file: " + name);
        }
    }

    /**
     * Requires this resource's file to be a 3D model and the given folder to be its resource folder, which carries the model's base name.
     *
     * @param folder requested first-level folder below the media folder
     * @throws NotFoundException otherwise
     */
    private void requireResourceFolder(String folder) {
        requireModelFile(filename);
        if (!FilenameUtils.getBaseName(filename).equals(folder)) {
            throw new NotFoundException("Not the resource folder of " + filename);
        }
    }

    /**
     * @param baseFolder absolute path to the media directory
     * @param baseFilename object filename without extension
     * @param baseURI base URI used to construct resource URIs
     * @return List<URI>
     * @throws IOException
     * @throws URISyntaxException
     */
    private static List<URI> getResources(String baseFolder, String baseFilename, String baseURI) throws IOException, URISyntaxException {
        List<URI> resourceURIs = new ArrayList<>();

        java.nio.file.Path mtlFilePath = Paths.get(baseFolder, baseFilename + ".mtl");
        if (mtlFilePath.toFile().isFile()) {
            resourceURIs.add(new URI(baseURI + "/" + Paths.get(baseFolder).relativize(mtlFilePath)));
        }

        java.nio.file.Path resourceFolderPath = Paths.get(baseFolder, baseFilename);
        if (resourceFolderPath.toFile().isDirectory()) {
            try (DirectoryStream<java.nio.file.Path> directoryStream = Files.newDirectoryStream(resourceFolderPath)) {
                for (java.nio.file.Path path : directoryStream) {
                    java.nio.file.Path relPath = resourceFolderPath.getParent().relativize(path);
                    resourceURIs.add(new URI(baseURI + "/" + relPath.toString().replace(File.separator, "/")));
                }
            }
        }
        Collections.sort(resourceURIs);
        return resourceURIs;
    }
}
