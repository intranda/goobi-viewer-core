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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_AUDIO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_VIDEO;

import java.io.IOException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.model.MediaDeliveryService;
import io.goobi.viewer.exceptions.PresentationException;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;

/**
 * REST resource for accessing and delivering audio and video media files associated with digitized records.
 *
 * <p>The file is resolved and its access decided by the media file resolution: the name must be listed in the index for an audio or video
 * file of the record, the <code>{mimetype}</code> segment must name the MIME subtype the index lists for that file, and the response carries
 * that MIME type, never the client segment. Range requests are answered with 206 by {@link MediaDeliveryService}.
 *
 * @author Florian Alpers
 */
@Path(RECORDS_FILES)
public class MediaResource {

    private static final Logger logger = LogManager.getLogger(MediaResource.class);

    @Context
    private HttpServletRequest request;
    @Context
    private HttpServletResponse response;
    @Context
    private ContainerRequestContext requestContext;

    private final String pi;

    public MediaResource(@PathParam("pi") String pi) {
        this.pi = pi;
    }

    /**
     * Streams an audio file of the record.
     *
     * @param format audio MIME subtype (e.g. mpeg, ogg)
     * @param filename name of the audio resource file
     * @throws io.goobi.viewer.exceptions.PresentationException if the file cannot be read
     * @should return 403 for restricted record
     * @should return 404 for name not listed in index
     * @should return 400 for format other than listed type
     * @should answer range requests with partial content
     * @should return audio and 206 with content range for range request
     */
    // MediaDeliveryService streams the media payload directly to the injected HttpServletResponse,
    // so this method returns void: Jersey must not write an additional (empty) String body on top
    // of the already-committed response.
    @Hidden
    @GET
    @Path(RECORDS_FILES_AUDIO)
    @MediaFileBinding(kind = MediaFileKind.AUDIO)
    @Operation(summary = "Stream audio content for the given media item", tags = { "media" })
    @ApiResponse(responseCode = "200", description = "Audio stream",
            content = @Content(mediaType = "audio/*"))
    @ApiResponse(responseCode = "206", description = "Partial content (range request)")
    @ApiResponse(responseCode = "400", description = "Invalid file name or MIME subtype")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public void serveAudioContent(
            @Parameter(description = "Audio MIME subtype (e.g. mpeg, ogg)") @PathParam("mimetype") String format,
            @Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename)
            throws PresentationException {
        serveMediaContent();
    }

    /**
     * Streams a video file of the record.
     *
     * @param format video MIME subtype (e.g. mp4, webm)
     * @param filename name of the video resource file
     * @throws io.goobi.viewer.exceptions.PresentationException if the file cannot be read
     * @should return 404 for audio file
     * @should return whole video with inline disposition
     * @should return 206 with content range for range request
     * @should return 404 for files the restricted record does not list as audio or video
     */
    @Hidden
    @GET
    @Path(RECORDS_FILES_VIDEO)
    @MediaFileBinding(kind = MediaFileKind.VIDEO)
    @Operation(summary = "Stream video content for the given media item", tags = { "media" })
    @ApiResponse(responseCode = "200", description = "Video stream",
            content = @Content(mediaType = "video/*"))
    @ApiResponse(responseCode = "206", description = "Partial content (range request)")
    @ApiResponse(responseCode = "400", description = "Invalid file name or MIME subtype")
    @ApiResponse(responseCode = "403", description = "Access to this file is restricted")
    @ApiResponse(responseCode = "404", description = MediaFiles.DESCRIPTION_INDEXED_FILE_NOT_FOUND)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public void serveVideoContent(
            @Parameter(description = "Video MIME subtype (e.g. mp4, webm)") @PathParam("mimetype") String format,
            @Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename)
            throws PresentationException {
        serveMediaContent();
    }

    private void serveMediaContent() throws PresentationException {
        ResolvedMediaFile resolved = MediaFiles.require(requestContext);
        if (resolved.mediaType() == null) {
            throw new IllegalStateException("No media type was resolved for the requested file");
        }
        logger.trace("serveMediaContent: {} of {}", resolved.mediaType(), pi);
        try {
            new MediaDeliveryService().processRequest(request, response, resolved.path().toAbsolutePath().toString(), resolved.mediaType());
        } catch (IOException e) {
            throw new PresentationException("Error accessing media resource", e);
        }
    }
}
