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
package io.goobi.viewer.api.rest.v1.index;

import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEXER;

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.bindings.AuthorizationBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.filters.AuthorizationFilter;
import io.goobi.viewer.api.rest.model.IndexerDataRequestParameters;
import io.goobi.viewer.api.rest.model.SuccessMessage;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.mq.MessageQueueManager;
import io.goobi.viewer.controller.mq.ViewerMessage;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.MessageQueueException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.AdminBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.job.TaskType;
import io.goobi.viewer.model.job.mq.RefreshArchiveTreeHandler;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;

/**
 * REST resource for triggering indexer operations and managing metadata re-indexing tasks.
 */
@Hidden
@Path(INDEXER)
@ViewerRestServiceBinding
@AuthorizationBinding
@SecurityRequirement(name = AuthorizationFilter.SECURITY_SCHEME_TOKEN)
public class IndexerResource {

    private static final Logger logger = LogManager.getLogger(IndexerResource.class);

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    @Inject
    private MessageQueueManager mqm;

    /**
     * Used by the Solr indexer to submit its current version and hotfolder file count.
     * 
     * @param params indexer data request parameters including version and file counts
     * @return {@link SuccessMessage}
     * @throws IllegalRequestException if the request is invalid
     * @throws MessageQueueException if a message queue operation fails
     * @should reject request without valid token
     * @should accept request with valid token
     */
    @PUT
    @Path("/version")
    @Produces({ MediaType.APPLICATION_JSON })
    @Consumes({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Submit the current indexer version and hotfolder file count to the viewer", tags = { "indexer" })
    @ApiResponse(responseCode = "200", description = "Version information accepted")
    @ApiResponse(responseCode = "400", description = "Request body cannot be parsed as valid JSON")
    @ApiResponse(responseCode = "401", description = "Missing or invalid API token")
    @ApiResponse(responseCode = "500", description = "Internal server error - e.g. message queue unavailable")
    public SuccessMessage setIndexerVersion(IndexerDataRequestParameters params) throws IllegalRequestException, MessageQueueException {
        // Guard against NPE when the client sends a PUT without a valid JSON body
        if (params == null) {
            throw new IllegalRequestException("Request body required");
        }
        try {
            DataManager.getInstance().setIndexerVersion(new ObjectMapper().writeValueAsString(params));
            DataManager.getInstance().setHotfolderFileCount(params.getHotfolderFileCount());
            List<String> identifiers = RefreshArchiveTreeHandler.filterValidIdentifiers(params.getRecordIdentifiers());
            if (!identifiers.isEmpty()) {
                queueArchiveTreeRefresh(identifiers);
            }
            AdminBean ab = BeanUtils.getAdminBean();
            if (ab != null) {
                ab.updateHotfolderFileCount();
            } else {
                logger.warn("AdminBean null");
            }

            return new SuccessMessage(true);
        } catch (JsonProcessingException e) {
            logger.error(e.getMessage());
            throw new IllegalRequestException("Cannot parse request body to json ", e);
        }
    }

    /**
     * Makes sure the archive trees associated with the given (re)indexed records are refreshed. The indexer calls this once per indexed record,
     * so while a refresh task is queued and has not started yet, the identifiers are only added to it instead of checking the index and
     * queueing another task for every record.
     *
     * @param identifiers Identifiers of (re)indexed records
     * @throws MessageQueueException if a message queue operation fails
     */
    void queueArchiveTreeRefresh(List<String> identifiers) throws MessageQueueException {
        logger.trace("Received PI(s): {}", identifiers);
        try {
            if (!RefreshArchiveTreeHandler.isRefreshQueued() && !RefreshArchiveTreeHandler.hasArchiveAssociatedRecords(identifiers)) {
                return;
            }
        } catch (PresentationException | IndexUnreachableException e) {
            logger.warn("Could not check for archive-associated records: {}", e.getMessage());
            return;
        }
        if (!RefreshArchiveTreeHandler.addPendingIdentifiers(identifiers)) {
            // A queued refresh task will also handle these identifiers
            return;
        }
        boolean queued = false;
        try {
            mqm.addToQueue(new ViewerMessage(TaskType.REFRESH_ARCHIVE_TREE.name()));
            queued = true;
        } finally {
            if (!queued) {
                // Allow the next request to queue a task
                RefreshArchiveTreeHandler.resetRefreshQueued();
            }
        }
    }
}
