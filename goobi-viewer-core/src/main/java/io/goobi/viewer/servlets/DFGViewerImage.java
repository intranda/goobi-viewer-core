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
import java.nio.file.Path;
import java.nio.file.Paths;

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
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;

/**
 * Servlet that delivers images in the format expected by the DFG Viewer image protocol.
 *
 * @author Florian Alpers
 */
public class DFGViewerImage extends HttpServlet implements Serializable {

    private static final Logger logger = LogManager.getLogger(DFGViewerImage.class);

    
    private static final long serialVersionUID = 683037127834153441L;

    /**
     * Creates a new DFGViewerImage instance.
     */
    public DFGViewerImage() {
        super();
    }

    /**
     * Handles GET requests by redirecting to the corresponding IIIF image API URL.
     * <p>
     * The path info must have exactly four segments: {@code /{pi}/{width}/{rotation}/{filename}}.
     *
     * @param request the HTTP request
     * @param response the HTTP response
     * @throws ServletException if a servlet-specific error occurs
     * @throws IOException if an I/O error occurs
     * @should forward to image api url
     * @should forward to image api url non ascii characters
     * @should forward to image api url max width
     * @should return 400 when path info is blank
     * @should return 400 when path has wrong segment count
     * @should normalize traversal segments before processing
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {

        String pathInfo = request.getPathInfo();
        if (StringUtils.isBlank(pathInfo)) {
            try {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Missing image path");
            } catch (IOException e) {
                logger.error(e.getMessage());
            }
            return;
        }

        // Normalize to resolve any '..' or '.' segments before extracting path components
        Path path = Paths.get(pathInfo).normalize();

        if (path.getNameCount() != 4) {
            try {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid image path format");
            } catch (IOException e) {
                logger.error(e.getMessage());
            }
            return;
        }

        String pi = path.getName(0).toString();
        String id = FilenameUtils.getBaseName(path.getName(3).toString());
        String widthString = path.getName(1).toString();
        String rotation = path.getName(2).toString();

        try {
            String idUrl = URLEncoder.encode(id, StringTools.DEFAULT_ENCODING);

            String baseUri = DataManager.getInstance()
                    .getRestApiManager()
                    .getContentApiManager()
                    .map(urls -> urls.path(ApiUrls.RECORDS_FILES_IMAGE).paramsEncoded(pi, idUrl).build())
                    .orElse(DataManager.getInstance().getConfiguration().getRestApiUrl() + "image/" + pi + "/" + idUrl);

            Scale scale = parseScale(widthString);
            String format = FilenameUtils.getExtension(path.getName(3).toString());
            String uri = BeanUtils.getImageDeliveryBean()
                    .getIiif()
                    .getIIIFImageUrl(baseUri, RegionRequest.FULL, scale, new Rotation(rotation), Colortype.DEFAULT,
                            ImageFileFormat.getImageFileFormatFromFileExtension(format));
            response.sendRedirect(uri);
        } catch (IllegalRequestException e) {
            try {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Size parameter must be a number, but is: " + widthString);
            } catch (IOException e1) {
                logger.error(e1.getMessage());
            }
        } catch (ViewerConfigurationException | ServiceNotImplementedException | IOException e) {
            try {
                response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
            } catch (IOException e1) {
                logger.error(e1.getMessage());
            }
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
