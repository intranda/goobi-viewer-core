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
package io.goobi.viewer.api.rest.v1.records;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_ALTO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_CMDI;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_EXTERNAL_RESOURCE_DOWNLOAD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_MEDIA;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_MEI;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_PLAINTEXT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_SOURCE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_TEI;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_TRANSCRIPT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_TRANSCRIPT_VTT;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.bindings.MediaResourceBinding;
import io.goobi.viewer.api.rest.resourcebuilders.PodloveTranscriptConverter;
import io.goobi.viewer.api.rest.bindings.RecordFileDownloadBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.MediaPaths;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.model.MediaDeliveryService;
import io.goobi.viewer.api.rest.model.MediaResourceHelper;
import io.goobi.viewer.api.rest.resourcebuilders.TextResourceBuilder;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.model.viewer.StringPair;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(RECORDS_FILES)
@ViewerRestServiceBinding
@CORSBinding
public class RecordFileResource {

    private static final Logger logger = LogManager.getLogger(RecordFileResource.class);
    private static final String MIME_TYPE_ZIP = "application/zip";
    private final HttpServletRequest servletRequest;
    private final HttpServletResponse servletResponse;
    @Context
    private Configuration config;
    @Context
    private ContainerRequestContext requestContext;

    private final String pi;
    private final TextResourceBuilder builder = new TextResourceBuilder();

    /**
     * 
     * @param request the http request
     * @param response the http response
     * @param pi the requested indentifier
     */
    public RecordFileResource(@Context HttpServletRequest request, @Context HttpServletResponse response,
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi) {
        // Reject PIs containing characters illegal in URI paths / Solr queries before any
        // Solr or file-system access occurs.  BadRequestException (HTTP 400) is an unchecked
        // WebApplicationException that Jersey maps to 400 before invoking the endpoint.
        if (!PIValidator.validatePi(pi)) {
            throw new BadRequestException("Invalid record identifier: " + pi);
        }
        this.servletRequest = request;
        this.servletResponse = response;
        this.pi = pi;
        /**
         * Required to count download statistics in {@link RecordFileDownloadFilter}
         */
        servletRequest.setAttribute("pi", pi);
    }

    /**
     * Returns the ALTO document for a single page.
     *
     * <p>
     * The file is looked up first in the crowdsourced ALTO folder and, if not found there, in the record's regular ALTO folder, so corrections made
     * through crowdsourcing take precedence over the originally indexed file. The file is resolved and its access decided by the media file
     * resolution: the name must be listed in the index for a page of the record, and every page listing it must grant the fulltext view
     * permission.
     *
     * @param filename filename of the alto document
     * @return the ALTO document as an XML string
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the resolved file cannot be read
     * @should return 404 for name of other record
     * @should deliver names with plus or percent encoded space
     * @should reject traversal and injection names with 400 or 404
     * @should return 400 for invalid record identifier
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_ALTO)
    @MediaFileBinding(kind = MediaFileKind.ALTO)
    @Produces({ MediaType.TEXT_XML })
    @Operation(tags = { "records" }, summary = "Get Alto fulltext for a single page",
            description = "The file is looked up first in the crowdsourced ALTO folder and, if not found there, in the record's regular ALTO"
                    + " folder, so crowdsourcing corrections take precedence over the originally indexed file. Access requires the fulltext"
                    + " view permission for the requested page.")
    @ApiResponse(responseCode = "200", description = "ALTO XML for the requested page", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getAlto(@Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename)
            throws ContentNotFoundException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        StringPair ret = builder.getAltoDocument(file);
        return ret.getOne();
    }

    /**
     * Returns the JSON transcript of a single page (e.g. of a podcast episode).
     *
     * <p>The file is read from the record's transcript folder. Access requires the fulltext view permission for every page that lists the
     * requested file name in its FILENAME_JSON field; a name no page lists is not found.
     *
     * @param filename file name of the JSON transcript
     * @return the transcript as a JSON string
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the resolved file cannot be read
     * @should return 400 if file name is not a json file
     * @should return 404 if no page lists the file
     * @should return 404 for path traversal attempt
     * @should reject traversal and injection names with 400 or 404
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_TRANSCRIPT)
    @MediaFileBinding(kind = MediaFileKind.TRANSCRIPT_JSON)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records" }, summary = "Get the JSON transcript for a single page",
            description = "Returns the JSON transcript file (e.g. of a podcast episode) from the record's transcript folder. Access requires"
                    + " the fulltext view permission for the page that lists the requested file.")
    @ApiResponse(responseCode = "200", description = "JSON transcript for the requested page", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name (must be a .json file)")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getTranscript(@Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename)
            throws ContentNotFoundException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        return builder.getContentAsText(file);
    }

    /**
     * Returns the WebVTT file of a single page (e.g. of a podcast episode) converted into the transcript format of the Podlove Web Player.
     *
     * <p>The file is read from the record's vtt folder. Access requires the fulltext view permission for every page that lists the requested
     * file name in its FILENAME_VTT field; a name no page lists is not found.
     *
     * @param filename file name of the WebVTT file
     * @return the transcript entries as a JSON array string
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the resolved file cannot be read
     * @throws io.goobi.viewer.exceptions.PresentationException if the file is not a valid WebVTT file
     * @should return 400 if file name is not a vtt file
     * @should return 404 if no page lists the file
     * @should return 404 for path traversal attempt
     * @should reject traversal and injection names with 400 or 404
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_TRANSCRIPT_VTT)
    @MediaFileBinding(kind = MediaFileKind.TRANSCRIPT_VTT)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records" }, summary = "Get a WebVTT file converted into a Podlove transcript",
            description = "Returns the WebVTT file (e.g. of a podcast episode) from the record's vtt folder, converted into the transcript format"
                    + " of the Podlove Web Player. Access requires the fulltext view permission for the page that lists the requested file.")
    @ApiResponse(responseCode = "200", description = "Podlove transcript entries for the requested page", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name (must be a .vtt file)")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "500", description = "The file is not a valid WebVTT file")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getVttTranscript(@Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename)
            throws PresentationException, ContentNotFoundException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        String vtt = builder.getContentAsText(file);
        try {
            return PodloveTranscriptConverter.convertVtt(vtt).toString();
        } catch (IllegalArgumentException e) {
            throw new PresentationException("Not a valid WebVTT file: " + file.getFileName());
        }
    }

    /**
     * Returns the plain text content of a single page.
     *
     * <p>
     * The page is named by its plain text file name or, as the viewer links pages without plain text file, by its ALTO file name. The text is
     * looked up first in the crowdsourced plaintext folder and then in the regular plaintext folder; if neither contains the plain text file of the
     * page, the page's ALTO file is converted to plain text on the fly instead. Access requires the fulltext view permission for every page that
     * lists the file that is read.
     *
     * @param filename filename containing the text
     * @return the plain text content of the page
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the resolved file cannot be read
     * @should prefer stored text file over alto
     * @should return 403 if alto page of text is restricted
     * @should reject traversal and injection names with 400 or 404
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_PLAINTEXT)
    @MediaFileBinding(kind = MediaFileKind.PLAINTEXT)
    @Produces({ MediaType.TEXT_PLAIN })
    @Operation(tags = { "records" }, summary = "Get plaintext for a single page",
            description = "The text is looked up first in the crowdsourced plaintext folder and then in the regular plaintext folder; if"
                    + " neither contains a matching file, the page's ALTO file is converted to plain text on the fly instead. Access"
                    + " requires the fulltext view permission for the requested page.")
    @ApiResponse(responseCode = "200", description = "Plaintext content for the requested page", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getPlaintext(
            @Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename)
            throws ContentNotFoundException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        return builder.getFulltext(file);
    }

    /**
     * Returns the fulltext of a single page converted to TEI format.
     *
     * <p>
     * The plain text of the page (falling back to a converted ALTO file, as for the plaintext endpoint) is wrapped in a generated TEI header built
     * from the record's indexed metadata. The page is named and its text resolved as for the plaintext endpoint; access requires the fulltext view
     * permission for every page that lists the file that is read.
     *
     * @param filename filename containing the text
     * @return the page fulltext as a TEI XML document
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no record is found for the given identifier, or if the
     *             resolved file cannot be read
     * @should reject traversal and injection names with 400 or 404
     * @should return 403 if alto page of text is restricted
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_TEI)
    @MediaFileBinding(kind = MediaFileKind.PLAINTEXT)
    @Produces({ MediaType.TEXT_XML })
    @Operation(tags = { "records" }, summary = "Get fulltext for a single page in TEI format",
            description = "The plain text of the page (falling back to a converted ALTO file, as for the plaintext endpoint) is wrapped in a"
                    + " generated TEI header built from the record's indexed metadata. Access requires the fulltext view permission for the"
                    + " requested page.")
    @ApiResponse(responseCode = "200", description = "TEI XML for the requested page", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getTEI(
            @Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename)
            throws PresentationException, IndexUnreachableException, ContentLibException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        return builder.getFulltextAsTEI(pi, file);
    }

    /**
     * Returns the MEI (Music Encoding Initiative) document for the record.
     *
     * <p>
     * The file name is read from the record's indexed metadata and the file resolved in the record's MEI folder; if the record has no MEI file
     * associated, the response body is empty. Access requires the download-metadata privilege for the record.
     *
     * @return the MEI document as a string, or null if the record has no associated MEI file
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the resolved file cannot be read
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_MEI)
    @MediaFileBinding(kind = MediaFileKind.MEI, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ MediaType.TEXT_XML })
    @Operation(tags = { "records" }, summary = "Get MEI document for the record",
            description = "The file name is read from the record's indexed metadata; if the record has no MEI file associated, the response"
                    + " body is empty. Access requires the download-metadata privilege for the record.")
    @ApiResponse(responseCode = "200", description = "MEI document for the record", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "204", description = "The record has no MEI file associated with it")
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier, or the associated MEI file is missing on disk")
    @ApiResponse(responseCode = "500", description = "Database unavailable")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getMEI() throws ContentNotFoundException {
        Path file = MediaFiles.require(requestContext).path();
        if (file == null) {
            return null;
        }
        try {
            return FileTools.getStringFromFile(file.toFile(), null);
        } catch (IOException e) {
            logger.error("MEI file of a record cannot be read: {}", e.getMessage());
            throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
        }
    }

    /**
     * Returns a source metadata file (e.g. METS/LIDO) of the record.
     *
     * <p>
     * The file is resolved and its access decided by the media file resolution: the name must be a single valid file name, the file must lie in
     * the record's configured source folder, which may be a linked folder (a file that is itself a symbolic link is not delivered), and the
     * download-original-content privilege must be granted for the record. The content type is probed from the file name, falling back to a
     * generic binary stream.
     *
     * @param filename source file name
     * @return the source file content as a binary stream
     * @should return 400 for invalid name
     * @should return 404 for symlink leaving the source folder
     * @should deliver customer file names
     * @should return 403 without required download ticket
     * @should deliver files of linked record folder
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_SOURCE)
    @MediaFileBinding(kind = MediaFileKind.SOURCE)
    @Operation(tags = { "records" }, summary = "Get source files of record",
            description = "The requested file must lie in the record's configured source folder; invalid names are rejected. The content type"
                    + " is probed from the file name, falling back to a generic binary stream. Access requires the download-original-content"
                    + " privilege for the record.")
    @ApiResponse(responseCode = "200", description = "Source file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = "Record not found, or the file is not in the record's source folder")
    @ApiResponse(responseCode = "500", description = "Content library error")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public Response getSourceFile(
            @Parameter(description = "Name of the file in the record's source folder (URL-encoded)") @PathParam("filename") String filename) {
        Path path = MediaFiles.require(requestContext).requiredPath();
        String mimeType = MediaType.APPLICATION_OCTET_STREAM;
        try {
            mimeType = new MediaResourceHelper(config).setContentHeaders(servletRequest, servletResponse, path.getFileName().toString(), path,
                    false);
        } catch (IOException e) {
            logger.error("Failed to probe file content type");
        }
        return Response.ok(streamRejectingSymlinks(path), mimeType).build();
    }

    /**
     * Returns a media file (e.g. born-digital download, 3D model or web archive) of the record.
     *
     * <p>
     * The file is resolved and its access decided by the media file resolution: the name must be listed in the index for the record and the
     * file must lie in the record's media folder. Image files require the download-images privilege, every other file requires the
     * download-born-digital-files privilege; files of download resources always require the latter. A license that requires a download ticket
     * requires one in the session.
     *
     * <p>
     * A 3D model with companion files (see {@link MediaFileResolver#locateModelCompanions(ResolvedMediaFile)}) is
     * delivered together with them, packed into a zip archive generated on the fly. A ".wacz", ".warc" or ".warc.gz" file is streamed through the
     * media delivery service instead of being returned directly. The request is recorded for the file-download usage statistics.
     *
     * @param filename media file name
     * @return the media file content as a binary stream, or no entity if the file is a web archive delivered through the media delivery service
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if a web archive cannot be read
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if the index cannot be reached
     * @throws io.goobi.viewer.exceptions.PresentationException if the index rejects a query
     * @should return 404 for name not listed in index
     * @should pack model and its companion files into zip
     * @should stream complete archive of large model
     * @should deliver image format files
     * @should deliver audio and video derivatives
     * @should deliver files of linked record folder
     * @should return 403 without required download ticket
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_MEDIA)
    @MediaFileBinding(kind = MediaFileKind.MEDIA_DOWNLOAD)
    @Operation(tags = { "records" }, summary = "Get media files of record",
            description = "The file must be listed in the index for the record. Image files require the download-images privilege, every other"
                    + " file requires the download-born-digital-files privilege. A 3D model with companion files is delivered together with"
                    + " them, packed into a zip archive generated on the fly; a web archive file (.wacz/.warc/.warc.gz) is streamed through"
                    + " the media delivery service instead of being returned directly.")
    @ApiResponse(responseCode = "200", description = "Media file content",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "500", description = "IO or content library error")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @CORSBinding
    @MediaResourceBinding
    @RecordFileDownloadBinding
    public Response getMediaFile(
            @Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename)
            throws ContentNotFoundException, PresentationException, IndexUnreachableException {
        ResolvedMediaFile resolved = MediaFiles.require(requestContext);
        // The archive sets its own headers; the headers of the model file, such as its length, must not reach the response
        Response modelArchive = getModelArchive(resolved);
        if (modelArchive != null) {
            return modelArchive;
        }
        Path path = resolved.path();
        String fileName = path.getFileName().toString();
        String mimeType = MediaType.APPLICATION_OCTET_STREAM;
        try {
            mimeType = new MediaResourceHelper(config).setContentHeaders(servletRequest, servletResponse, fileName, path, false);
        } catch (IOException e) {
            logger.error("Failed to probe file content type");
        }
        String lowerFilename = fileName.toLowerCase();
        if (lowerFilename.endsWith(".wacz") || lowerFilename.endsWith(".warc") || lowerFilename.endsWith(".warc.gz")) {
            String archiveMimeType = mimeType != null ? mimeType : MediaType.APPLICATION_OCTET_STREAM;
            try {
                new MediaDeliveryService().processRequest(servletRequest, servletResponse, path.toAbsolutePath().toString(), archiveMimeType);
            } catch (IOException e) {
                throw new ContentNotFoundException("Error reading web archive");
            }
            return null;
        }
        return Response.ok(streamRejectingSymlinks(path), mimeType).build();
    }

    /**
     * Returns the zip archive of a 3D model and its companion files. The archive is written directly into the response, so that no temporary
     * file remains if the body is never written.
     *
     * @param model resolved media download
     * @return the response with the archive; null if the file is no 3D model with companion files or they cannot be listed
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     */
    private Response getModelArchive(ResolvedMediaFile model) throws IndexUnreachableException, PresentationException {
        List<Path> files = new ArrayList<>();
        try {
            List<Path> companions = new MediaFileResolver().locateModelCompanions(model);
            if (companions.isEmpty()) {
                return null;
            }
            files.add(model.requiredPath());
            files.addAll(companions);
        } catch (IOException e) {
            logger.error("Companion files of a 3d file of record {} cannot be listed: {}", pi, e.getMessage());
            return null;
        }
        String zipName = FileTools.replaceExtension(model.requiredPath().getFileName(), "zip").toString();
        new MediaResourceHelper(config).setGeneratedContentHeaders(servletResponse, zipName, MIME_TYPE_ZIP);
        StreamingOutput so = out -> {
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                zip.setLevel(Deflater.BEST_COMPRESSION);
                for (Path file : files) {
                    zip.putNextEntry(new ZipEntry(file.getFileName().toString()));
                    try (InputStream in = MediaPaths.openNoFollow(file)) {
                        IOUtils.copy(in, zip);
                    }
                    zip.closeEntry();
                }
            }
        };
        return Response.ok(so, MIME_TYPE_ZIP).build();
    }

    private static StreamingOutput streamRejectingSymlinks(Path path) {
        return out -> {
            try (InputStream in = MediaPaths.openNoFollow(path)) {
                IOUtils.copy(in, out);
            }
        };
    }

    /**
     * Returns the CMDI metadata document for a record file.
     *
     * <p>
     * The requested language defaults to the language of the viewer session locale if not given and must be a configured language code. The record's
     * CMDI folder is searched for a file whose name ends with "{@code _<isoCode>.xml}" for that language's ISO-3 code, falling back to the ISO-2
     * code if no ISO-3 match exists. The requested file name must be the name of that file. Access requires the fulltext view permission for the
     * record.
     *
     * @param filename name of the CMDI file of the record in the requested language
     * @param lang language for CMDI
     * @return the CMDI document as an XML string
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the resolved file cannot be read
     * @should return 404 for name other than the cmdi file of the language
     * @should return 400 for unknown language
     * @should reject traversal and injection names with 400 or 404
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_CMDI)
    @MediaFileBinding(kind = MediaFileKind.CMDI)
    @Operation(tags = { "records" }, summary = "Get cmdi for record file",
            description = "The requested language defaults to the language of the viewer session locale if not given and must be a configured"
                    + " language code. The record's CMDI folder is searched for a file whose name ends with `_<isoCode>.xml` for that"
                    + " language's ISO-3 code, falling back to the ISO-2 code if no ISO-3 match exists. The requested file name must be the"
                    + " name of that file. Access requires the fulltext view permission for the record.")
    @ApiResponse(responseCode = "200", description = "CMDI metadata for the requested file", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier, file name or language")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "Record not found, or the file is not the record's CMDI file in the requested language")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    public String getCMDI(
            @Parameter(description = "Name of the record's CMDI file in the requested language (URL-encoded)") @PathParam("filename") String filename,
            @Parameter(description = "Language for CMDI") @QueryParam("lang") final String lang)
            throws ContentNotFoundException {
        return builder.getCmdiDocument(MediaFiles.require(requestContext).path());
    }

    /**
     * Downloads a file from a previously completed external resource download task.
     *
     * <p>
     * The file is resolved and its access decided by the media file resolution: the task id and every segment of the path must be valid file
     * names, and the file must lie in the folder of the task inside the record's configured download folder. Access requires the
     * download-born-digital-files privilege for the record. The request is recorded for the file-download usage statistics.
     *
     * @param taskId download resource task id
     * @param path file path relative to the download directory
     * @return the downloaded resource file content as a binary stream
     * @should return 400 for traversal and encoded slash
     * @should return 404 for symlink leaving the task folder
     * @should deliver customer file names
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_FILES_EXTERNAL_RESOURCE_DOWNLOAD)
    @MediaFileBinding(kind = MediaFileKind.EXTERNAL_RESOURCE, param = "path")
    @Operation(tags = { "records" }, summary = "Download an external resource previously downloaded to the viewer server",
            description = "The file must lie in the folder of the given task inside the record's configured download folder; invalid paths are"
                    + " rejected. Access requires the download-born-digital-files privilege for the record.")
    @ApiResponse(responseCode = "200", description = "Downloaded external resource file",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid file path")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "Record not found, or the file is not in the folder of the task")
    @ApiResponse(responseCode = "500", description = "Database unavailable")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @RecordFileDownloadBinding
    public Response getDownloadedResource(
            @Parameter(description = "download resource task id") @PathParam("taskId") String taskId,
            @Parameter(description = "Path of the file below the folder of the task (URL-encoded)") @PathParam("path") String path) {
        Path resourceFile = MediaFiles.require(requestContext).requiredPath();
        String mimeType = MediaType.APPLICATION_OCTET_STREAM;
        try {
            mimeType = new MediaResourceHelper(config).setContentHeaders(servletRequest, servletResponse, resourceFile.getFileName().toString(),
                    resourceFile, true);
        } catch (IOException e) {
            logger.error("Failed to probe file content type");
        }
        return Response.ok(streamRejectingSymlinks(resourceFile), mimeType).build();
    }

}
