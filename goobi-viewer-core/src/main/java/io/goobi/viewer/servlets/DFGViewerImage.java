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
package io.goobi.viewer.servlets;

import java.io.IOException;
import java.io.Serializable;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotImplementedException;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageType.Colortype;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.RegionRequest;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Rotation;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import io.goobi.viewer.api.rest.media.InvalidMediaFileNameException;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileNotFoundException;
import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.api.rest.media.MediaIndexLookup;
import io.goobi.viewer.api.rest.media.MediaRequest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.AccessContext;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Servlet that delivers images in the format expected by the DFG Viewer image protocol.
 *
 * @author Florian Alpers
 */
public class DFGViewerImage extends HttpServlet implements Serializable {

    private static final Logger logger = LogManager.getLogger(DFGViewerImage.class);

    
    private static final long serialVersionUID = 683037127834153441L;

    /** Path parameters of the IIIF image route that the access decision reads. */
    private static final String PARAM_REGION = "region";
    private static final String PARAM_SIZE = "size";

    /** Index lookup for tests; null in production, where the search index of the application is used at the time of each request. */
    private final transient MediaIndexLookup lookup;
    /** Resolver for tests; null in production, where a resolver on the search index of the application is used. */
    private final transient MediaFileResolver resolver;

    /**
     * Creates a new DFGViewerImage instance.
     */
    public DFGViewerImage() {
        this(null, null);
    }

    /**
     * Creates a new DFGViewerImage instance for testing.
     *
     * @param lookup index lookup of the file names
     * @param resolver resolver that decides access to the indexed file
     */
    DFGViewerImage(MediaIndexLookup lookup, MediaFileResolver resolver) {
        super();
        this.lookup = lookup;
        this.resolver = resolver;
    }

    /**
     * Handles GET requests by redirecting to the IIIF image API URL of the indexed page file.
     *
     * <p>The path info must have exactly four segments: {@code /{pi}/{width}/{rotation}/{filename}}. The file is looked up in the index by the
     * base name of the requested file name, which the DFG viewer requests with its own extension, and else, if the base name is a number, by
     * page order. The request is redirected to the indexed file only if access to it is granted to the same request, and else rejected with 403,
     * so that the indexed names of denied pages are not disclosed.
     *
     * @param request the HTTP request
     * @param response the HTTP response
     * @throws ServletException if a servlet-specific error occurs
     * @throws IOException if an I/O error occurs
     * @should forward to image api url
     * @should forward to image api url non ascii characters
     * @should forward to image api url max width
     * @should forward to indexed name of page order
     * @should redirect to indexed name of base name
     * @should redirect to encoded indexed name for space in file name
     * @should redirect to indexed name of page order
     * @should return 403 without location for restricted record
     * @should redirect once to indexed name for comma in file name
     * @should return 403 when access to indexed file is denied
     * @should decide access for region and size of the redirect target
     * @should return 500 without exception message
     * @should not match wildcard names
     * @should return 404 for unknown file
     * @should return 400 for invalid pi
     * @should return 400 when path info is blank
     * @should return 400 when path has wrong segment count
     * @should return 400 for unsupported image format
     * @should normalize traversal segments before processing
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {

        String pathInfo = request.getPathInfo();
        if (StringUtils.isBlank(pathInfo)) {
            sendError(response, HttpServletResponse.SC_BAD_REQUEST, "Missing image path");
            return;
        }

        // Normalize to resolve any '..' or '.' segments before extracting path components
        Path path = Paths.get(pathInfo).normalize();

        if (path.getNameCount() != 4) {
            sendError(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid image path format");
            return;
        }

        String pi = path.getName(0).toString();
        String fileName = path.getName(3).toString();
        String widthString = path.getName(1).toString();
        String rotation = path.getName(2).toString();
        if (!PIValidator.validatePi(pi)) {
            sendError(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid record identifier");
            return;
        }
        ImageFileFormat format;
        try {
            format = ImageFileFormat.getImageFileFormatFromFileExtension(FilenameUtils.getExtension(fileName));
        } catch (IllegalArgumentException e) {
            // On Windows, FilenameUtils rejects names with a colon, which would denote an NTFS alternate data stream
            format = null;
        }
        if (format == null) {
            sendError(response, HttpServletResponse.SC_BAD_REQUEST, "Unsupported image format");
            return;
        }

        try {
            Scale scale = parseScale(widthString);
            Optional<String> indexedName = findIndexedName(pi, FilenameUtils.getBaseName(fileName));
            if (indexedName.isEmpty()) {
                sendError(response, HttpServletResponse.SC_NOT_FOUND, "Image not found");
                return;
            }
            String nameUrl = URLEncoder.encode(indexedName.get(), StandardCharsets.UTF_8);
            // Access is decided for the region and size the redirect target requests, so that thumbnails and unzoomed images stay allowed
            Map<String, String> params = Map.of(PARAM_REGION, RegionRequest.FULL.toString(), PARAM_SIZE, scale.toString());
            MediaFileResolver fileResolver = resolver != null ? resolver : new MediaFileResolver();
            if (!fileResolver.resolve(new MediaRequest(pi, MediaFileKind.PAGE_IMAGE, nameUrl, params, null, AccessContext.of(request))).granted()) {
                sendError(response, HttpServletResponse.SC_FORBIDDEN, "Access denied");
                return;
            }

            String baseUri = DataManager.getInstance()
                    .getRestApiManager()
                    .getContentApiManager()
                    .map(urls -> urls.path(ApiUrls.RECORDS_FILES_IMAGE).paramsEncoded(pi, nameUrl).build())
                    .orElse(DataManager.getInstance().getConfiguration().getRestApiUrl() + "image/" + pi + "/" + nameUrl);

            String uri = BeanUtils.getImageDeliveryBean()
                    .getIiif()
                    .getIIIFImageUrl(baseUri, RegionRequest.FULL, scale, new Rotation(rotation), Colortype.DEFAULT, format);
            response.sendRedirect(uri);
        } catch (MediaFileNotFoundException | InvalidMediaFileNameException e) {
            sendError(response, HttpServletResponse.SC_NOT_FOUND, "Image not found");
        } catch (IllegalRequestException e) {
            sendError(response, HttpServletResponse.SC_BAD_REQUEST, "Size parameter must be a number, but is: " + widthString);
        } catch (IndexUnreachableException e) {
            logger.error("DFG viewer image cannot be resolved, index unreachable: {}", e.getMessage());
            sendError(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Service unavailable");
        } catch (PresentationException e) {
            logger.error("DFG viewer image cannot be resolved: {}", e.getMessage());
            sendError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Image cannot be resolved");
        } catch (DAOException | ViewerConfigurationException | ServiceNotImplementedException | IOException e) {
            logger.error("DFG viewer image cannot be delivered: {}", e.getMessage());
            sendError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Image cannot be delivered");
        }
    }

    /**
     * Returns the indexed name of the page file with the given base name or, if there is none and the base name is a number, of the page with
     * that order.
     */
    private Optional<String> findIndexedName(String pi, String baseName) throws IndexUnreachableException, PresentationException {
        MediaIndexLookup indexLookup = lookup != null ? lookup : new MediaIndexLookup(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP));
        Optional<String> ret = indexLookup.findFileNameByBaseName(pi, baseName);
        if (ret.isEmpty() && baseName.matches("\\d{1,9}")) {
            ret = indexLookup.findFileNameByOrder(pi, Integer.parseInt(baseName));
        }
        return ret;
    }

    private static void sendError(HttpServletResponse response, int status, String message) {
        try {
            response.sendError(status, message);
        } catch (IOException e) {
            logger.error(e.getMessage());
        }
    }

    /**
     * parseScale.
     *
     * @param widthString numeric width or scale method name
     * @return the Scale instance parsed from the given width or method name
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException if any.
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotImplementedException if any.
     */
    public Scale parseScale(String widthString) throws IllegalRequestException, ServiceNotImplementedException {
        try {
            Scale scale;
            if (StringUtils.isNumeric(widthString)) {
                scale = new Scale.ScaleToWidth(Integer.parseInt(widthString));
            } else {
                scale = Scale.getScaleMethod(widthString);
            }
            return scale;
        } catch (NumberFormatException | NullPointerException e) {
            throw new IllegalRequestException(e);
        }
    }

}
