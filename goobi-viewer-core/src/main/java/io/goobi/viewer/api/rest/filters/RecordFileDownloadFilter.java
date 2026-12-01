/*
 * This file is part of the Goobi viewer - a content presentation and management application for digitized objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.api.rest.filters;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.api.rest.bindings.RecordFileDownloadBinding;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.statistics.usage.RequestType;

/**
 * JAX-RS request filter that tracks record file downloads for usage statistics.
 *
 * @author Florian Alpers
 */
@Provider
@RecordFileDownloadBinding
public class RecordFileDownloadFilter implements ContainerRequestFilter {

    private static final Logger logger = LogManager.getLogger(RecordFileDownloadFilter.class);

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    /**
     * Creates a new RecordFileDownloadFilter instance.
     */
    public RecordFileDownloadFilter() {
    }

    /**
     * Creates a new RecordFileDownloadFilter instance for testing.
     *
     * @param servletRequest current request
     */
    RecordFileDownloadFilter(HttpServletRequest servletRequest) {
        this.servletRequest = servletRequest;
    }

    /**
     * Records a file download of the record of the request; for routes bound to the media file resolution, the record of the resolved file.
     *
     * @param requestContext request context
     * @should record download for record of resolved file
     */
    @Override
    public void filter(ContainerRequestContext requestContext) throws IOException {
        try {
            String pi = null;
            if (requestContext.getProperty(MediaFiles.PROPERTY) instanceof ResolvedMediaFile resolved) {
                pi = resolved.pi();
            } else if (servletRequest.getAttribute("pi") != null) {
                pi = servletRequest.getAttribute("pi").toString();
            }
            if (pi != null) {
                DataManager.getInstance().getUsageStatisticsRecorder().recordRequest(RequestType.FILE_DOWNLOAD, pi, servletRequest);
            }
        } catch (DAOException e) {
            logger.error("Error recording file download: {}", e.toString());
        }
    }
}
