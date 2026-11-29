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
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_IMAGE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_IMAGE_PDF;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.services.Service;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ContentBinding;
import io.goobi.viewer.api.rest.bindings.ImageBinding;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.bindings.PdfBinding;
import io.goobi.viewer.api.rest.bindings.RecordFileDownloadBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v2.auth.AuthorizationFlowTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Serves the image files of a record through the IIIF Image API, as single-page pdf and as original gif.
 *
 * <p>The requested file is resolved and access to it decided by the media file resolution filter before a method runs (see
 * {@link MediaFileBinding}); the methods only deliver the resolved file.
 *
 * @author Florian Alpers
 */
@Path(RECORDS_FILES_IMAGE)
@ContentBinding
@CORSBinding
public class RecordsFilesImageResource {

    private static final Logger logger = LogManager.getLogger(RecordsFilesImageResource.class);

    private static final String DESCRIPTION_302 = "Redirect to the same operation with the page order number in the filename segment replaced by"
            + " the file name; sent only if access to the file of that name is granted, otherwise 403";
    private static final String DESCRIPTION_400 = "Invalid record identifier, file name or IIIF parameter";
    private static final String DESCRIPTION_403 = "Access to the image is denied";
    private static final String DESCRIPTION_403_PAGE_ORDER = "The filename segment is a page order number or the base name of a page file"
            + " without extension, and access to the image of that page is denied";
    private static final String DESCRIPTION_404 = "Record not found, or the image is not listed in the record's index";

    private final ContainerRequestContext context;
    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final ImageDeliverySupport support;

    /**
     * Creates a new RecordsFilesImageResource instance.
     *
     * @param context JAX-RS container request context
     * @param request incoming HTTP servlet request
     * @param response outgoing HTTP servlet response
     * @param pi persistent identifier of the record
     * @param filename filename of the image file
     * @param cacheManager content server cache manager
     * @should not extend the content server image resource
     */
    public RecordsFilesImageResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi,
            @Parameter(description = MediaFiles.DESCRIPTION_INDEXED_FILE_NAME) @PathParam("filename") String filename,
            @Context ContentServerCacheManager cacheManager) {
        requireValidPi(pi);
        this.context = context;
        this.request = request;
        this.response = response;
        // The media file resolution replaces both with the resolved record and indexed names before the other request filters read them
        request.setAttribute(FilterTools.ATTRIBUTE_PI, pi);
        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, filename);
        this.support = new ImageDeliverySupport(request, response, context, cacheManager);
    }

    /**
     * Renders the record's image file as a single-page PDF via the content server and streams it to the response.
     *
     * @return streaming output that writes the rendered pdf
     * @throws ContentLibException if rendering fails
     * @should deny page range with restricted page and reject unknown and invalid pages
     * @should decide each part with the privileges of its file type
     * @should accept only true and false as pdf source choice
     * @should deliver every page of a page range
     * @should not deliver another file for a name with plus sign
     * @should pass watermark text for plus and percent encoded space
     */
    @GET
    @Path(RECORDS_FILES_IMAGE_PDF)
    @Produces("application/pdf")
    @MediaFileBinding(kind = MediaFileKind.PAGE_PDF)
    @PdfBinding
    @RecordFileDownloadBinding
    @Operation(tags = { "records" }, summary = "Returns the image for the given filename as PDF",
            description = "Renders the source image as a single-page PDF document, not a paginated export of the entire record, and delivers it"
                    + " as an attachment named \"{pi}_{basename}.pdf\", where {basename} is the source file name without its extension; a page range"
                    + " is named \"{pi}_{first}_{last}.pdf\" after the base names of its first and last file.")
    @ApiResponse(responseCode = "200", description = "PDF document",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name")
    // Error responses are returned as application/json even though the declared content type is application/pdf
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public StreamingOutput getPdf() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        String pi = resolved.pi();
        try {
            String filename = ImageDeliverySupport.pagePdfFileName(pi, resolved.indexedNames());
            logger.trace("getPdf: {}", filename);
            response.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, ClientApplicationManager.isClientApplicationRequest(request)
                    ? NetTools.HTTP_HEADER_VALUE_INLINE : NetTools.buildAttachmentContentDisposition(filename));

            if (context.getProperty("param:metsSource") != null) {
                try {
                    String metsSource = context.getProperty("param:metsSource").toString();
                    String metsPath = PathConverter.getPath(PathConverter.toURI(metsSource)).resolve(pi + ".xml").toUri().toString();
                    context.setProperty("param:metsFile", metsPath);
                } catch (URISyntaxException e) {
                    logger.error("Failed to convert metsSource {} to METS URI", context.getProperty("metsSource"));
                }

            }

            return support.pdf(ImageDeliverySupport.pdfSourceURI(resolved));
        } catch (ContentLibException e) {
            // ServiceNotAllowedException means the access filter denied the request (403).
            // This is expected behavior, not an application error — downgrade to DEBUG.
            if (e instanceof ServiceNotAllowedException) {
                logger.debug("PDF access denied: {}", e.getMessage());
            } else {
                logger.error(e.toString(), e);
            }
            throw e;
        } catch (NullPointerException | IllegalArgumentException e) {
            logger.error(e.toString(), e);
            throw e;
        }
    }

    /**
     * Redirects to the canonical {@code info.json} url of this record image resource, which names the image by its indexed file name.
     *
     * @return a 303 redirect response
     * @throws ContentLibException if the resource uri could not be built
     * @should redirect to info json with status 303
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
    @ImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image identifier for the given filename. Returns a IIIF 2.1.1 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for the image file of the"
                    + " record; the target URL is the resource's base URL with the indexed file name and \"/info.json\" appended. A filename"
                    + " segment that is a page order number instead of a file name is redirected (HTTP 302) to the same operation with the"
                    + " file name resolved from the index, if the caller may access the image of that file name; otherwise the request is"
                    + " answered with HTTP 403 and no redirect. The record's access conditions are enforced on the information document the"
                    + " caller is redirected to.")
    @ApiResponse(responseCode = "302", description = "Redirect to the same operation with the page order number replaced by the file name")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403_PAGE_ORDER)
    // Requests with special characters in the PI may be rejected by the reverse proxy before
    // reaching the application, resulting in an HTML error page rather than JSON.
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or file name (may be returned as text/html by the reverse proxy)")
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        // The redirect delivers no image data, so it is not denied
        ResolvedMediaFile resolved = MediaFiles.requireForInfo(context);
        return support.redirectToInfo(ImageDeliverySupport.recordImageURI(Version.v1, resolved.pi(), resolved.indexedNames().get(0)));
    }

    /**
     * Streams the image file of the record unchanged, as an original gif.
     *
     * @return streaming output that copies the source file
     * @throws ContentLibException if the source file cannot be read
     * @should return 404 for jpeg named gif
     * @should require zoom privilege when limit configured
     */
    @GET
    @Path("/full.gif")
    @Produces("image/gif")
    @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
    @ImageBinding
    @Operation(tags = { "records", "iiif" }, summary = "Returns the image file for the given filename unchanged as gif",
            description = "Delivers the source file of the record image byte for byte, without any IIIF transformation. Intended for animated"
                    + " gif files, whose animation a IIIF image request would lose; other files are not found. The file is delivered in full"
                    + " resolution, so the zoom privilege is required if a maximum width for unzoomed images is configured.")
    @ApiResponse(responseCode = "200", description = "The unchanged image file",
            content = @Content(mediaType = "image/gif", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "302", description = DESCRIPTION_302)
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404",
            description = "Record not found, the image is not listed in the record's index, or the image is not a gif file")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public StreamingOutput getGif() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        ImageDeliverySupport.requireGif(resolved);
        return support.originalFile(ImageDeliverySupport.imageSourceURI(resolved));
    }

    /**
     * Renders the image transformation described by the IIIF path parameters.
     *
     * <p>With the query parameter <code>footer=true</code>, the watermark footer of the page is drawn with the footer variant and text of
     * the record.
     *
     * @param region IIIF region
     * @param size IIIF size
     * @param rotation IIIF rotation
     * @param quality IIIF quality
     * @param format image format
     * @return a response streaming the image, or 304 if the client holds the current representation
     * @throws ContentLibException if a parameter is invalid or the image cannot be read
     * @should reject attack names with 400 or 404 on every operation
     * @should answer names without extension that look like queries with 404
     * @should redirect page order to the encoded indexed name and answer unknown page order with 404
     * @should answer page order of denied record with 403 without location
     * @should deliver every legitimate name through the viewer url and its percent form
     * @should ignore content server query parameters
     * @should draw the footer only when requested
     * @should return 404 for name not in index
     * @should answer content server errors with a fixed message
     * @should require zoom privilege for percent encoded region and size
     */
    @GET
    @Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpg", "image/png", "image/tif" })
    @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
    @ImageBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image request for the image file of the given filename",
            description = "Renders the requested region of the record image at the requested size, rotation and quality in the requested"
                    + " format, following the IIIF Image API 2.1.1. If a maximum width for unzoomed images is configured, requests for a"
                    + " region other than full or square, or for a larger width, additionally require the zoom privilege.")
    @ApiResponse(responseCode = "200", description = "Image data in the requested format",
            content = { @Content(mediaType = "image/jpeg", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/png", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/tif", schema = @Schema(type = "string", format = "binary")) })
    @ApiResponse(responseCode = "302", description = DESCRIPTION_302)
    @ApiResponse(responseCode = "304", description = "The client already holds the current representation (If-None-Match)")
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public Response getImage(
            @Parameter(description = "IIIF image region: full, square, x,y,w,h or pct:x,y,w,h") @PathParam("region") String region,
            @Parameter(description = "IIIF image size, e.g. max, full, w,, ,h, pct:n, w,h or !w,h") @PathParam("size") String size,
            @Parameter(description = "IIIF rotation in degrees, optionally prefixed with ! for mirroring") @PathParam("rotation") String rotation,
            @Parameter(description = "IIIF image quality: default, color, gray or bitonal") @PathParam("quality") String quality,
            @Parameter(description = "Image format: jpg, png or tif") @PathParam("format") String format) throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        support.addPageFooter(resolved);
        return support.image(ImageDeliverySupport.imageSourceURI(resolved), new IiifImageParameters(region, size, rotation, quality, format));
    }

    /**
     * Returns the IIIF image information of the image, with authentication services if access to the image is not granted.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be read
     * @should not query solr for zoom check
     */
    @GET
    @Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
    @ImageInfoBinding
    @CORSBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image information for the image file of the given filename",
            description = "Returns the IIIF Image API 2.1.1 information document of the record image: its dimensions, available sizes and"
                    + " tiles. If the caller may not view the image, the document lists the authentication services to gain access.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = { @Content(mediaType = MEDIA_TYPE_APPLICATION_JSONLD, schema = @Schema(implementation = ImageInformation.class)),
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ImageInformation.class)) })
    @ApiResponse(responseCode = "302", description = DESCRIPTION_302)
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403_PAGE_ORDER)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public ImageInformation getInfoAsJson() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.requireForInfo(context);
        String indexedName = resolved.indexedNames().get(0);
        ImageInformation info = support.imageInformation(ImageDeliverySupport.imageSourceURI(resolved),
                ImageDeliverySupport.recordImageURI(Version.v1, resolved.pi(), indexedName));
        if (!resolved.granted()) {
            for (Service service : AuthorizationFlowTools.getAuthServices(encode(resolved.pi()), encode(indexedName))) {
                info.addService(service);
            }
        }
        return new ImageInformation(info);
    }

    /**
     * Returns the IIIF image information of the image as XML.
     *
     * @return IIIF image information
     * @throws ContentLibException if the image cannot be read
     * @should return 403 for restricted record
     */
    @GET
    @Path("/info.xml")
    @Produces(MediaType.APPLICATION_XML)
    @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
    @ImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image information for the image file of the given filename as XML",
            description = "Returns the IIIF Image API 2.1.1 information document of the record image as XML, with dimensions, available sizes"
                    + " and tiles. Unlike info.json, the XML document does not list authentication services, so access is denied if the"
                    + " caller may not view the image.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(implementation = ImageInformation.class)))
    @ApiResponse(responseCode = "302", description = DESCRIPTION_302)
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public ImageInformation getInfoAsXml() throws ContentLibException {
        ResolvedMediaFile resolved = MediaFiles.require(context);
        return support.imageInformationForXml(ImageDeliverySupport.imageSourceURI(resolved),
                ImageDeliverySupport.recordImageURI(Version.v1, resolved.pi(), resolved.indexedNames().get(0)));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * Validates the PI and returns it unchanged.
     *
     * @param pi persistent identifier to validate
     * @return the unchanged pi if valid
     * @throws BadRequestException (HTTP 400) if the PI contains characters that are illegal in java.net.URI paths or Solr queries
     * @should reject illegal chars
     */
    static String requireValidPi(String pi) {
        if (!PIValidator.validatePi(pi)) {
            throw new BadRequestException("Invalid record identifier: " + pi);
        }
        return pi;
    }

    /**
     * Privileges required for requests to this resource. Which ones apply is decided by the access check based on the DOCTYPE of the Solr document
     * listing the requested file: files of {@link DocType#DOWNLOAD_RESOURCE} documents require
     * {@link IPrivilegeHolder#PRIV_DOWNLOAD_BORN_DIGITAL_FILES}, all others (i.e. pages) the given privileges.
     *
     * @param pagePrivileges privileges required for page files
     * @return {@link RequiredPrivileges}
     * @should require born digital privilege for download resources
     * @should require given privileges for pages
     */
    static RequiredPrivileges getRequiredPrivileges(String... pagePrivileges) {
        return RequiredPrivileges.of(pagePrivileges).withDocType(DocType.DOWNLOAD_RESOURCE, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES);
    }
}
