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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_IMAGE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_IMAGE_PDF;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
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
import de.unigoettingen.sub.commons.contentlib.servlet.rest.CORSBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerImageBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerImageInfoBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerPdfBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ImageResource;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.bindings.AccessConditionBinding;
import io.goobi.viewer.api.rest.bindings.DeferredAccessConditionCheck;
import io.goobi.viewer.api.rest.bindings.RecordFileDownloadBinding;
import io.goobi.viewer.api.rest.filters.AccessConditionRequestFilter;
import io.goobi.viewer.api.rest.filters.FilterTools;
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
 * @author Florian Alpers
 */
@Path(RECORDS_FILES_IMAGE)
@ContentServerBinding
@CORSBinding
@DeferredAccessConditionCheck
public class RecordsFilesImageResource extends ImageResource {

    private static final Logger logger = LogManager.getLogger(RecordsFilesImageResource.class);

    private String pi;
    private String filename;

    /**
     * @param context JAX-RS container request context
     * @param request incoming HTTP servlet request
     * @param response outgoing HTTP servlet response
     * @param pi persistent identifier of the record
     * @param filename filename of the image file
     * @param cacheManager content server cache manager
     */
    public RecordsFilesImageResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi,
            @Parameter(description = "Filename of the image",
                    schema = @Schema(pattern = "^[A-Za-z0-9_.-]+$")) @PathParam("filename") String filename,
            @Context ContentServerCacheManager cacheManager) {
        // Validate PI before passing to ImageResource which builds a file:// URI from the
        // pi (as folder) and filename; illegal URI characters cause ContentLibException (HTTP 500).
        super(context, request, response, requireValidPi(pi), requireValidFilename(filename), cacheManager);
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
            Optional<Integer> scaleWidth = getRequestedWidth(size);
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
    @ContentServerPdfBinding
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
    @Override
    public StreamingOutput getPdf() throws ContentLibException {
        try {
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

            return super.getPdf();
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
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @AccessConditionBinding
    @ContentServerImageInfoBinding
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
    @Override
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        return super.redirectToCanonicalImageInfo();
    }

    @AccessConditionBinding
    @Override
    public void createResourceURI(HttpServletRequest request, String directory, String filename) throws IllegalRequestException {
        try {
            AbstractApiUrlManager urls = DataManager.getInstance().getRestApiManager().getCMSMediaImageApiManager(Version.v1);
            if (urls == null) {
                // No API manager exists while a legacy REST URL is configured
                throw new IllegalRequestException("CMS media image API is not available for the configured REST API URL");
            }
            this.resourceURI = super.createResourceURI(URI.create(urls.getApiUrl()), directory, filename);
            String toReplace = URLEncoder.encode("{pi}", "UTF-8");
            this.resourceURI = URI.create(this.resourceURI.toString().replace(toReplace, directory));
        } catch (UnsupportedEncodingException e) {
            logger.warn(e.getMessage());
        }
    }

    @GET
    @Path("/full.gif")
    @Produces("image/gif")
    @AccessConditionBinding
    @ContentServerImageBinding
    @Override
    public StreamingOutput getGif() throws ContentLibException {
        return super.getGif();
    }

    @GET
    @Path("/{region}/{size}/{rotation}/{quality}.{format}")
    @Produces({ "image/jpg", "image/png", "image/tif" })
    @AccessConditionBinding
    @ContentServerImageBinding
    @Override
    public Response getImage(@PathParam("region") String region, @PathParam("size") String size, @PathParam("rotation") String rotation,
            @PathParam("quality") String quality, @PathParam("format") String format) throws ContentLibException {
        return super.getImage(region, size, rotation, quality, format);
    }

    @GET
    @Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @ContentServerImageInfoBinding
    @CORSBinding
    @Override
    public ImageInformation getInfoAsJson() throws ContentLibException {
        logger.trace("getInfoAsJson");
        ImageInformation info = super.getInfoAsJson();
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
     * Validates the PI and returns it unchanged. Throws {@link BadRequestException} (HTTP 400) if the PI contains characters that are illegal in
     * java.net.URI paths or Solr queries.
     *
     * <p>
     * Declared static so it can be invoked inside the super() constructor call.
     *
     * @param pi persistent identifier to validate
     * @return the unchanged pi if valid
     */
    /**
     * Rejects filenames which would let the content server leave the record's media folder. The content server builds the image path as
     * {@code pi + "/" + filename} after replacing the escape sequences {@code U002F}, {@code U005C}, {@code U003F} and {@code U0025}, while the
     * access check only looks at the last path segment. A filename like {@code ..U002FOTHER_PIU002F00000001.tif} would therefore be checked
     * against the requested (open) record but deliver the file of another (restricted) record.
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
