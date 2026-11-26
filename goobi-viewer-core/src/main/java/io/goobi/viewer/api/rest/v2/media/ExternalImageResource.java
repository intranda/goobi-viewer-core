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
package io.goobi.viewer.api.rest.v2.media;

import static io.goobi.viewer.api.rest.v2.ApiUrls.EXTERNAL_IMAGES;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_IMAGE_PDF;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.image.v3.ImageInformation3;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Region;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.CORSBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerImageInfoBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ContentServerPdfBinding;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.ImageResource;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.bindings.AccessConditionBinding;
import io.goobi.viewer.api.rest.bindings.DeferredAccessConditionCheck;
import io.goobi.viewer.api.rest.filters.AccessConditionRequestFilter;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers;
import io.goobi.viewer.servlets.utils.ServletUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.ForbiddenException;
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
 * REST resource for accessing externally-hosted images via the v2 IIIF image service. Uses ContentServer to proxy external image resource URLs.
 *
 * @author Florian Alpers
 */
@Path(EXTERNAL_IMAGES)
@ContentServerBinding
@AccessConditionBinding
@CORSBinding
@DeferredAccessConditionCheck
public class ExternalImageResource extends ImageResource {

    private static final Logger logger = LogManager.getLogger(ExternalImageResource.class);

    /**
     * Rejects image urls which must not be fetched and delivered without a record access check, e.g. urls of this viewer instance, of internal
     * hosts or file urls outside of the public media folders.
     *
     * @param imageUrl the decoded image url
     * @param request current HTTP servlet request
     * @return the unchanged imageUrl if it is allowed
     * @throws ForbiddenException if the url is not allowed
     */
    static String checkImageUrlAllowed(String imageUrl, HttpServletRequest request) {
        if (!MediaDeliveryHandlers.isAllowedExternalImageUrl(imageUrl, ServletUtils.getServletPathWithHostAsUrlFromRequest(request),
                DataManager.getInstance().getConfiguration())) {
            logger.debug("Rejected request for external image url {}", imageUrl);
            throw new ForbiddenException("Delivering this image url is not allowed");
        }
        return imageUrl;
    }

    /**
     * @param context JAX-RS container request context
     * @param request current HTTP servlet request
     * @param response current HTTP servlet response
     * @param urls configured API URL manager
     * @param imageUrl URL-encoded filename/URL of the external image
     * @param cacheManager content server cache manager
     */
    public ExternalImageResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Context ApiUrls urls, @Parameter(description = "URL of the image") @PathParam("filename") String imageUrl,
            @Context ContentServerCacheManager cacheManager) {
        super(context, request, response, "", checkImageUrlAllowed(imageUrl, request), cacheManager);
        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, imageUrl);
        request.setAttribute(AccessConditionRequestFilter.REQUIRED_PRIVILEGE, IPrivilegeHolder.PRIV_VIEW_IMAGES);
        request.setAttribute(ImageResource.IIIF_VERSION, "3.0");

        String requestUrl = request.getRequestURI();
        String baseImageUrl = EXTERNAL_IMAGES.replace("{filename}", imageUrl);
        int baseStartIndex = requestUrl.indexOf(baseImageUrl);
        int baseEndIndex = baseStartIndex + baseImageUrl.length();
        String imageRequestPath = requestUrl.substring(baseEndIndex);

        List<String> parts = Arrays.stream(imageRequestPath.split("/")).filter(StringUtils::isNotBlank).toList();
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
                        new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES });
            }
        } else {
            //image info request
            request.setAttribute("iiif-info", true);
        }
    }

    /**
     * Fails with an internal error instead of rendering the externally hosted image as a single-page PDF.
     *
     * <p>Building the PDF filename reads the {@code pi} request attribute, which is never set on the path for external images, so the
     * method throws a {@link NullPointerException} before the content server is reached.
     *
     * @return streaming output that writes the rendered pdf
     * @throws ContentLibException if rendering fails
     */
    @Override
    @GET
    @Path(RECORDS_FILES_IMAGE_PDF)
    @Produces("application/pdf")
    @ContentServerPdfBinding
    @Operation(tags = { "records" }, summary = "Returns the image for the given filename as PDF",
            description = "This operation currently fails with an internal error for every request; no PDF document is returned.")
    @ApiResponse(responseCode = "200", description = "PDF rendition of the image",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    // Access-denied and error responses are returned as application/json even though the declared content type is application/pdf
    @ApiResponse(responseCode = "403", description = "Access denied due to access conditions")
    @ApiResponse(responseCode = "404", description = "Image not found")
    public StreamingOutput getPdf() throws ContentLibException {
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
    }

    /**
     * Redirects to the canonical {@code info.json} url of this external image resource.
     *
     * @return a 303 redirect response
     */
    @Override
    @GET
    @Produces({ MediaType.APPLICATION_JSON, MEDIA_TYPE_APPLICATION_JSONLD })
    @ContentServerImageInfoBinding
    @Operation(tags = { "records", "iiif" }, summary = "IIIF image identifier for the given filename. Returns a IIIF 3.0 image information object",
            description = "Redirects (HTTP 303) to the canonical IIIF image information document (info.json) for the externally hosted"
                    + " image; the target URL is the resource's own base URL with \"/info.json\" appended.")
    @ApiResponse(responseCode = "303", description = "Redirect to the canonical IIIF image information (info.json)")
    @ApiResponse(responseCode = "404", description = "Image not found")
    public Response redirectToCanonicalImageInfo() throws ContentLibException {
        return super.redirectToCanonicalImageInfo();
    }

    @Override
    public void createResourceURI(HttpServletRequest request, String directory, String filename) throws IllegalRequestException {
        super.createResourceURI(request, directory, filename);
        try {
            String toReplace = URLEncoder.encode("{pi}", "UTF-8");
            this.resourceURI = URI.create(this.resourceURI.toString().replace(toReplace, directory));
        } catch (UnsupportedEncodingException e) {
            //
        }
    }

    @Override
    @GET
    @jakarta.ws.rs.Path("/info.json")
    @Produces({ MEDIA_TYPE_APPLICATION_JSONLD, MediaType.APPLICATION_JSON })
    @ContentServerImageInfoBinding
    @CORSBinding
    public ImageInformation getInfoAsJson() throws ContentLibException {
        ImageInformation info = super.getInfoAsJson();
        return new ImageInformation3(info);
    }

}
