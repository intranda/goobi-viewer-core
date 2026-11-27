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
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.services.Service;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Region;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import de.unigoettingen.sub.commons.contentlib.service.ImageLocator;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.bindings.AccessConditionBinding;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ContentBinding;
import io.goobi.viewer.api.rest.bindings.DeferredAccessConditionCheck;
import io.goobi.viewer.api.rest.bindings.ImageBinding;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.PdfBinding;
import io.goobi.viewer.api.rest.bindings.RecordFileDownloadBinding;
import io.goobi.viewer.api.rest.filters.AccessConditionRequestFilter;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v2.auth.AuthorizationFlowTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.model.security.AccessConditionUtils;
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
 * @author Florian Alpers
 */
@Path(RECORDS_FILES_IMAGE)
@ContentBinding
@CORSBinding
@DeferredAccessConditionCheck
public class RecordsFilesImageResource {

    private static final Logger logger = LogManager.getLogger(RecordsFilesImageResource.class);

    private static final String DESCRIPTION_302 = "Redirect to the same operation with the page order number in the filename segment replaced by"
            + " the file name";
    private static final String DESCRIPTION_400 = "Invalid record identifier, filename or IIIF parameter";
    private static final String DESCRIPTION_403 = "Access to the image is denied";
    private static final String DESCRIPTION_404 = "Image or record not found";

    private final ContainerRequestContext context;
    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final ImageDeliverySupport support;

    private final String pi;
    private final String filename;
    private URI imageURI;
    private URI resourceURI;
    private ContentLibException initializationException;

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
            @Parameter(description = "Filename of the image",
                    schema = @Schema(pattern = "^[A-Za-z0-9_.-]+$")) @PathParam("filename") String filename,
            @Context ContentServerCacheManager cacheManager) {
        // The PI becomes the folder of a file:// URI; illegal URI characters would otherwise end in HTTP 500
        requireValidPi(pi);
        this.context = context;
        this.request = request;
        this.response = response;
        this.pi = pi;
        this.filename = filename;
        request.setAttribute(FilterTools.ATTRIBUTE_PI, pi);
        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, filename);
        // Born-digital download resources require PRIV_DOWNLOAD_BORN_DIGITAL_FILES, pages PRIV_VIEW_IMAGES, independent of the file type
        request.setAttribute(AccessConditionRequestFilter.REQUIRED_PRIVILEGE, getRequiredPrivileges(IPrivilegeHolder.PRIV_VIEW_IMAGES));

        String requestUrl = request.getRequestURI();
        String baseImageUrl = RECORDS_FILES_IMAGE.replace("{pi}", pi).replace("{filename}", filename);
        int baseStartIndex = requestUrl.indexOf(baseImageUrl);
        int baseEndIndex = baseStartIndex + baseImageUrl.length();
        String imageRequestPath = requestUrl.substring(baseEndIndex);

        List<String> parts = Arrays.stream(imageRequestPath.split("/")).filter(StringUtils::isNotBlank).collect(Collectors.toList());
        if (parts.size() == 4) {
            //image request
            String region = parts.get(0);
            String size = parts.get(1);
            Optional<Integer> scaleWidth = ImageDeliverySupport.requestedWidth(size);
            request.setAttribute("iiif-info", false);
            request.setAttribute("iiif-region", region);
            request.setAttribute("iiif-size", size);
            request.setAttribute("iiif-rotation", parts.get(2));
            request.setAttribute("iiif-format", parts.get(3));
            int maxUnzoomedImageWidth = DataManager.getInstance().getConfiguration().getUnzoomedImageAccessMaxWidth();
            if (maxUnzoomedImageWidth > 0
                    && (!(Region.FULL_IMAGE.equals(region) || Region.SQUARE_IMAGE.equals(region))
                            || scaleWidth.orElse(Integer.MAX_VALUE) > maxUnzoomedImageWidth)) {
                request.setAttribute(AccessConditionRequestFilter.REQUIRED_PRIVILEGE,
                        getRequiredPrivileges(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES));
            }
        } else {
            //image info request
            request.setAttribute("iiif-info", true);
        }

        String directory = ImageLocator.decode(pi);
        String file = ImageLocator.decode(filename);
        try {
            this.resourceURI = createResourceURI(directory, file);
            this.imageURI = ImageLocator.resolveImageUri(directory, file);
        } catch (IllegalRequestException e) {
            this.initializationException = e;
        }
        this.support = new ImageDeliverySupport(request, response, context, cacheManager);
    }

    /**
     * Renders the record's image file as a single-page PDF via the content server and streams it to the response.
     *
     * @return streaming output that writes the rendered pdf
     * @throws ContentLibException if rendering fails
     */
    @GET
    @Path(RECORDS_FILES_IMAGE_PDF)
    @Produces("application/pdf")
    @AccessConditionBinding
    @PdfBinding
    @RecordFileDownloadBinding
    @Operation(tags = { "records" }, summary = "Returns the image for the given filename as PDF",
            description = "Renders the source image as a single-page PDF document, not a paginated export of the entire record, and delivers it"
                    + " as an attachment named \"{pi}_{basename}.pdf\", where {basename} is the source file name without its extension.")
    @ApiResponse(responseCode = "200", description = "PDF document",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or filename")
    // 403 is returned as application/json when the record is not found in the index or access is restricted
    @ApiResponse(responseCode = "403", description = "Access denied or record not found in index")
    @ApiResponse(responseCode = "404", description = "Image or record not found")
    public StreamingOutput getPdf() throws ContentLibException {
        try {
            throwInitializationException();
            String pi = request.getAttribute("pi").toString();
            String filename = request.getAttribute("filename").toString();
            logger.trace("getPdf: {}/{}", pi, filename);
            filename = FilenameUtils.getBaseName(filename);
            filename = pi + "_" + filename + ".pdf";
            response.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, ClientApplicationManager.isClientApplicationRequest(request)
                    ? NetTools.HTTP_HEADER_VALUE_INLINE : NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + filename + "\"");

            if (context.getProperty("param:metsSource") != null) {
                try {
                    String metsSource = context.getProperty("param:metsSource").toString();
                    String metsPath = PathConverter.getPath(PathConverter.toURI(metsSource)).resolve(pi + ".xml").toUri().toString();
                    context.setProperty("param:metsFile", metsPath);
                } catch (URISyntaxException e) {
                    logger.error("Failed to convert metsSource {} to METS URI", context.getProperty("metsSource"));
                }

            }

            return support.pdf(imageURI);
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
     * Redirects to the canonical {@code info.json} url of this record image resource.
     *
     * @return a 303 redirect response
     * @throws ContentLibException if the resource uri could not be built
     * @should redirect to info json with status 303
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @AccessConditionBinding
    @ImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image identifier for the given filename. Returns a IIIF 2.1.1 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for the image file of the"
                    + " record; the target URL is the resource's own base URL with \"/info.json\" appended. A filename segment that is a"
                    + " page order number instead of a file name is redirected (HTTP 302) to the same operation with the file name resolved"
                    + " from the index. The redirect itself is not access-checked; the record's access conditions are enforced on the"
                    + " information document the caller is redirected to.")
    @ApiResponse(responseCode = "302", description = "Redirect to the same operation with the page order number replaced by the file name")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    // Requests with special characters in the PI may be rejected by the reverse proxy before
    // reaching the application, resulting in an HTML error page rather than JSON.
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or filename (may be returned as text/html by the reverse proxy)")
    @ApiResponse(responseCode = "500", description = "The data repository of the record could not be resolved from the index")
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        throwInitializationException();
        return support.redirectToInfo(resourceURI);
    }

    /**
     * Streams the image file of the record unchanged, as an original gif.
     *
     * @return streaming output that copies the source file
     * @throws ContentLibException if access is denied or the source file cannot be found or read
     */
    @GET
    @Path("/full.gif")
    @Produces("image/gif")
    @AccessConditionBinding
    @ImageBinding
    @Operation(tags = { "records", "iiif" }, summary = "Returns the image file for the given filename unchanged as gif",
            description = "Delivers the source file of the record image byte for byte, without any IIIF transformation. Intended for animated"
                    + " gif files, whose animation a IIIF image request would lose.")
    @ApiResponse(responseCode = "200", description = "The unchanged image file",
            content = @Content(mediaType = "image/gif", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "302", description = DESCRIPTION_302)
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "403", description = DESCRIPTION_403)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public StreamingOutput getGif() throws ContentLibException {
        throwInitializationException();
        return support.originalFile(imageURI);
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
     * @throws ContentLibException if access is denied, a parameter is invalid or the image does not exist
     */
    @GET
    @Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpg", "image/png", "image/tif" })
    @AccessConditionBinding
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
     * Returns the IIIF image information of the image, with authentication services if access to the image is not granted.
     *
     * @return IIIF image information
     * @throws ContentLibException if access is denied or the image cannot be found or read
     */
    @GET
    @Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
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
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsJson() throws ContentLibException {
        logger.trace("getInfoAsJson");
        throwInitializationException();
        ImageInformation info = support.imageInformation(imageURI, resourceURI);
        try {
            // Add auth services if access not granted
            if (!AccessConditionUtils.checkAccessPermissionForImage(request.getSession(false), pi, filename, NetTools.getIpAddress(request))
                    .isGranted()) {
                for (Service service : AuthorizationFlowTools.getAuthServices(pi, filename)) {
                    info.addService(service);
                }
            }
        } catch (IndexUnreachableException | DAOException e) {
            logger.error(e.getMessage());
            for (Service service : AuthorizationFlowTools.getAuthServices(pi, filename)) {
                info.addService(service);
            }
        }

        return new ImageInformation(info);
    }

    /**
     * @return IIIF image information
     * @throws ContentLibException if access is denied or the image cannot be found or read
     */
    @GET
    @Path("/info.xml")
    @Produces(MediaType.APPLICATION_XML)
    @ImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image information for the image file of the given filename as XML",
            description = "Returns the IIIF Image API 2.1.1 information document of the record image as XML, with dimensions, available sizes"
                    + " and tiles. Unlike info.json, the XML document does not list authentication services.")
    @ApiResponse(responseCode = "200", description = "IIIF image information",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(implementation = ImageInformation.class)))
    @ApiResponse(responseCode = "302", description = DESCRIPTION_302)
    @ApiResponse(responseCode = "400", description = DESCRIPTION_400)
    @ApiResponse(responseCode = "404", description = DESCRIPTION_404)
    public ImageInformation getInfoAsXml() throws ContentLibException {
        throwInitializationException();
        return support.imageInformationForXml(imageURI, resourceURI);
    }

    /**
     * Returns the source image uri resolved from the path parameters.
     *
     * @return the image uri, or null if it could not be resolved
     */
    public URI getImageURI() {
        return imageURI;
    }

    /**
     * Returns the public uri of this image resource.
     *
     * @return the resource uri, or null if it could not be built
     */
    public URI getResourceURI() {
        return resourceURI;
    }

    private static URI createResourceURI(String directory, String filename) throws IllegalRequestException {
        AbstractApiUrlManager urls = DataManager.getInstance().getRestApiManager().getCMSMediaImageApiManager(Version.v1);
        if (urls == null) {
            // No API manager exists while a legacy REST URL is configured
            throw new IllegalRequestException("CMS media image API is not available for the configured REST API URL");
        }
        URI uri = ImageLocator.resourceUri(URI.create(urls.getApiUrl()), RECORDS_FILES_IMAGE, directory, filename);
        String toReplace = URLEncoder.encode("{pi}", StandardCharsets.UTF_8);
        return URI.create(uri.toString().replace(toReplace, directory));
    }

    private void throwInitializationException() throws ContentLibException {
        if (initializationException != null) {
            throw initializationException;
        }
    }

    /**
     * Validates the PI and returns it unchanged. Throws {@link BadRequestException} (HTTP 400) if the PI contains characters that are illegal in
     * java.net.URI paths or Solr queries. ======= Validates the PI and returns it unchanged. Throws {@link BadRequestException} (HTTP 400) if the PI
     * contains characters that are illegal in java.net.URI paths or Solr queries. >>>>>>> refs/heads/develop
     *
     * <<<<<<< HEAD =======
     * <p>
     * Declared static so it can be invoked inside the super() constructor call.
     *
     * >>>>>>> refs/heads/develop
     * 
     * @param pi persistent identifier to validate
     * @return the unchanged pi if valid
     */
    /**
     * Rejects filenames which would let the content server leave the record's media folder. The content server builds the image path as
     * {@code pi + "/" + filename} after replacing the escape sequences {@code U002F}, {@code U005C}, {@code U003F} and {@code U0025}, while the
     * access check only looks at the last path segment. A filename like {@code ..U002FOTHER_PIU002F00000001.tif} would therefore be checked against
     * the requested (open) record but deliver the file of another (restricted) record.
     *
     * @param filename requested filename (path parameter)
     * @return the unchanged filename if it is valid
     * @throws BadRequestException if the filename is blank, contains path separators or percent signs (after unescaping) or is a dot segment
     * @should reject path separators and dot segments
     * @should accept regular filenames
     */
    public static String requireValidFilename(String filename) {
        if (StringUtils.isBlank(filename)) {
            throw new BadRequestException("Invalid filename");
        }
        String unescaped = filename.replace("U002F", "/").replace("U005C", "\\").replace("U003F", "?").replace("U0025", "%");
        String trimmed = unescaped.trim();
        if (unescaped.contains("/") || unescaped.contains("\\") || unescaped.contains("%") || unescaped.indexOf('\0') >= 0
                || ".".equals(trimmed) || "..".equals(trimmed)) {
            throw new BadRequestException("Invalid filename");
        }
        return filename;
    }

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
