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

import static io.goobi.viewer.api.rest.v1.ApiUrls.MEDIA_TYPE_APPLICATION_JSONLD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_IMAGE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_IMAGE_IIIF;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_IMAGE_INFO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;

import java.io.IOException;
import java.net.URISyntaxException;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.RepresentativeImageForward;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST resource providing IIIF Image API endpoints for accessing page images of digitized records.
 *
 * @author Florian Alpers
 */
@Path(RECORDS_RECORD)
public class RecordsImageResource {

    private static final Logger logger = LogManager.getLogger(RecordsImageResource.class);
    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    private final String pi;

    /**
     * @param pi persistent identifier of the record
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public RecordsImageResource(
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi) {
        // Validate PI to prevent downstream errors from control characters or special chars
        if (!PIValidator.validatePi(pi)) {
            throw new BadRequestException("Invalid record identifier: " + pi);
        }
        this.pi = pi;
    }

    /**
     * Redirects to the {@code info.json} of the representative image of the record.
     *
     * @return a 303 redirect response
     * @throws URISyntaxException if the redirect URI cannot be constructed
     */
    @GET
    @Path(RECORDS_IMAGE)
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @Operation(
            summary = "IIIF image identifier for the representative image of the process given by the identifier."
                    + " Returns a IIIF 2.1.1 image information object",
            tags = { "iiif", "records" },
            description = "Redirects (HTTP 303) to the info.json of this record's representative image; the representative image is the Solr"
                    + " THUMBNAIL file of the record, or the first page image if no thumbnail is set.")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "404", description = "Either the record or the file for the representative image doesn't exist")
    @ApiResponse(responseCode = "500", description = "Internal error reading image or querying index")
    public Response getImageBase() throws URISyntaxException {
        String forwardUrl = new ApiUrls(ApiUrls.API).path(ApiUrls.RECORDS_RECORD, ApiUrls.RECORDS_IMAGE_INFO).params(pi).build();
        return Response.seeOther(PathConverter.toURI(servletRequest.getContextPath() + forwardUrl))
                .header("Content-Type", servletResponse.getContentType())
                .build();
    }

    @Hidden
    @GET
    @Path(RECORDS_IMAGE_INFO)
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @Operation(summary = "Get IIIF image information for the representative image of a record", tags = { "records", "images", "iiif" })
    @ApiResponse(responseCode = "200", description = "IIIF image information object",
            content = @Content(mediaType = MediaType.APPLICATION_JSON))
    @ApiResponse(responseCode = "404", description = "Record or representative image not found")
    @ApiResponse(responseCode = "500", description = "Internal error reading image or querying index")
    public String getImageInfo() throws PresentationException, IndexUnreachableException, ServletException, IOException, ContentNotFoundException {
        String filename = RepresentativeImageForward.getRepresentativeFilename(pi);
        // params() percent-encodes the values, so they cannot add a query string or change the path of the internal forward
        String forwardUrl = new ApiUrls(ApiUrls.API).path(ApiUrls.RECORDS_FILES_IMAGE, ApiUrls.RECORDS_FILES_IMAGE_INFO).params(pi, filename).build();
        RequestDispatcher dispatcher =
                servletRequest.getRequestDispatcher(RepresentativeImageForward.requireSafeForwardUrl(forwardUrl, ApiUrls.API + "/records/"));
        dispatcher.forward(servletRequest, servletResponse);
        return "";
    }

    /**
     * Forwards a IIIF image request for the representative image of the record to the regular image resource.
     *
     * @param region IIIF Image API region
     * @param size IIIF Image API size
     * @param rotation IIIF Image API rotation
     * @param quality IIIF Image API quality
     * @param format image format
     * @return an empty string; the response body is written directly by the forwarded request
     * @should return 400 for query string in iiif parameter
     * @should return 400 for encoded path traversal in iiif parameter
     */
    @Hidden
    @GET
    @Path(RECORDS_IMAGE_IIIF)
    @Produces({ "image/jpg", "image/png", "image/tif" })
    @Operation(summary = "Serve IIIF image of the representative image of a record", tags = { "records", "images", "iiif" })
    @ApiResponse(responseCode = "200", description = "Image content", content = @Content(mediaType = "image/*"))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or IIIF image request parameters")
    @ApiResponse(responseCode = "404", description = "Record or representative image not found")
    @ApiResponse(responseCode = "500", description = "Internal error reading image or querying index")
    public String getImage(
            @PathParam("region") String region, @PathParam("size") String size,
            @PathParam("rotation") String rotation, @PathParam("quality") String quality,
            @PathParam("format") String format)
            throws PresentationException, IndexUnreachableException, ServletException, IOException, ContentNotFoundException {
        // JAX-RS has already decoded the path parameters, so "%3F" arrives as "?" and "%252F" as "%2F". Inserted unchecked into the forward URL,
        // they would add a query string (ContentServer source parameters) or leave the API path.
        RepresentativeImageForward.requireValidImageParameters(region, size, rotation, quality, format);
        String filename = RepresentativeImageForward.getRepresentativeFilename(pi);
        String forwardUrl = new ApiUrls(ApiUrls.API).path(ApiUrls.RECORDS_FILES_IMAGE, ApiUrls.RECORDS_FILES_IMAGE_IIIF)
                .params(pi, filename, region, size, rotation, quality, format)
                .build();
        RequestDispatcher dispatcher =
                servletRequest.getRequestDispatcher(RepresentativeImageForward.requireSafeForwardUrl(forwardUrl, ApiUrls.API + "/records/"));
        dispatcher.forward(servletRequest, servletResponse);
        return "";
    }

}
