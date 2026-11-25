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
package io.goobi.viewer.api.rest.v2.records;

import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_SECTIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_SECTIONS_RANGE;

import java.net.URISyntaxException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.presentation.v3.Range3;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.CORSBinding;
import de.unigoettingen.sub.commons.util.datasource.media.PageSource.IllegalPathSyntaxException;
import io.goobi.viewer.api.rest.bindings.IIIFPresentationBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.faces.validators.LogIdValidator;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.model.iiif.presentation.v3.builder.RangeBuilder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;

/**
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(RECORDS_SECTIONS)
@ViewerRestServiceBinding
@CORSBinding
public class RecordSectionsResource {

    private static final Logger logger = LogManager.getLogger(RecordSectionsResource.class);
    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;
    @Inject
    private ApiUrls urls;

    private final String pi;
    private final String divId;

    public RecordSectionsResource(@Context HttpServletRequest request,
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi,
            @Parameter(description = "Identifier of the section",
                    schema = @Schema(pattern = LogIdValidator.LOGID_REGEX)) @PathParam("divId") String divId) {
        // Reject malformed identifiers (HTTP 400) before the IIIF presentation filter uses them in the Solr access check query (GVC-2026-31)
        if (!PIValidator.validatePi(pi)) {
            throw new BadRequestException("Invalid record identifier: " + pi);
        }
        if (!LogIdValidator.validateLogId(divId)) {
            throw new BadRequestException("Invalid section identifier");
        }
        this.pi = pi;
        this.divId = divId;
        request.setAttribute(FilterTools.ATTRIBUTE_PI, pi);
        request.setAttribute(FilterTools.ATTRIBUTE_LOGID, divId);
    }

    /**
     * Returns the IIIF 3.0 range for a single structural section (logical division) of the record.
     *
     * <p>The range is built from the same structure tree used for the record's manifest and represents the requested section; if the
     * section itself has pages, it starts with a canvas for the section's first page. Access requires the section's basic list
     * permission.
     *
     * @return the {@link Range3} for the requested section
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no section exists for the given div ID
     * @should return range json with matching id
     * @should return 400 for invalid section identifier
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_SECTIONS_RANGE)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records", "iiif" }, summary = "IIIF 3.0 range of the section",
            description = "The range is built from the same structure tree used for the record's manifest and represents the requested"
                    + " section; if the section itself has pages, it starts with a canvas for the section's first page. Access requires the"
                    + " section's basic list permission.")
    @ApiResponse(responseCode = "200", description = "IIIF 3.0 range for the given section", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record or section identifier")
    @ApiResponse(responseCode = "403", description = "Record found but access is restricted")
    @ApiResponse(responseCode = "404", description = "Record or section not found")
    @IIIFPresentationBinding
    public Range3 getRange()
            throws IndexUnreachableException, URISyntaxException, ViewerConfigurationException,
            DAOException, IllegalPathSyntaxException, ContentLibException {
        try {
            return new RangeBuilder(urls, this.servletRequest).build(pi, divId);
        } catch (PresentationException e) {
            throw new WebApplicationException(e);
        }
    }

}
