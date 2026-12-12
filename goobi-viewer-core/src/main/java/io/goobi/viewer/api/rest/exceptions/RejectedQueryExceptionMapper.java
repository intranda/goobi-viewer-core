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
package io.goobi.viewer.api.rest.exceptions;

import io.goobi.viewer.api.rest.model.ErrorMessage;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.RejectedQueryException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/**
 * Answers a query that the index access refused to send with status 400 and the neutral message {@value QueryInput#MESSAGE}.
 */
@Provider
public class RejectedQueryExceptionMapper implements ExceptionMapper<RejectedQueryException> {

    /**
     * {@inheritDoc}
     *
     * @should return 400 with neutral message
     */
    @Override
    public Response toResponse(RejectedQueryException exception) {
        return Response.status(Status.BAD_REQUEST)
                .type(MediaType.APPLICATION_JSON)
                .entity(new ErrorMessage(Status.BAD_REQUEST.getStatusCode(), QueryInput.MESSAGE))
                .build();
    }
}
