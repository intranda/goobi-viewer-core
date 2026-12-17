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
package io.goobi.viewer.api.rest.v1.records;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_SECTIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_SECTIONS_RANGE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_SECTIONS_RIS_FILE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_SECTIONS_RIS_TEXT;

import java.net.URISyntaxException;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;

import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import de.intranda.api.iiif.presentation.IPresentationModelElement;
import de.intranda.api.iiif.presentation.v2.Range2;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.IIIFPresentationBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.resourcebuilders.IIIFPresentation2ResourceBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.RisResourceBuilder;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.faces.validators.LogIdValidator;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(RECORDS_SECTIONS)
@ViewerRestServiceBinding
@CORSBinding
public class RecordSectionResource {

    private static final Logger logger = LogManager.getLogger(RecordSectionResource.class);
    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;
    @Inject
    private ApiUrls urls;

    private final String pi;
    private final String divId;

    public RecordSectionResource(@Context HttpServletRequest request,
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi,
            @Parameter(description = "Logical div ID of METS section",
                    schema = @Schema(pattern = LogIdValidator.LOGID_REGEX)) @PathParam("divId") String divId) {
        // Reject PIs containing characters illegal in URI paths / Solr queries before any
        // Solr or file-system access occurs.  BadRequestException (HTTP 400) is an unchecked
        // WebApplicationException that Jersey maps to 400 before invoking the endpoint.
        if (!PIValidator.validatePi(pi)) {
            throw new BadRequestException("Invalid record identifier: " + pi);
        }
        // Enforce the divId pattern documented in the OpenAPI spec (LOGID/NCName characters, no leading hyphen or period).
        // Values like "-3.349e+52" or "* OR x" would cause Solr syntax errors or change the access check query.
        if (!LogIdValidator.validateLogId(divId)) {
            throw new BadRequestException("Invalid section identifier");
        }
        this.pi = pi;
        this.divId = divId;
        request.setAttribute(FilterTools.ATTRIBUTE_PI, pi);
        request.setAttribute(FilterTools.ATTRIBUTE_LOGID, divId);

    }

    /**
     * Returns the RIS citation for a logical section as a downloadable file.
     *
     * <p>The response carries a Content-Disposition header naming the file "{@code <pi>_<logId>.ris}", which prompts a download in
     * browsers, unlike the plain-text variant of this endpoint. Access requires the section's list permission; if it is not granted, the
     * section is reported as not found rather than access being denied, so as not to reveal the existence of restricted sections.
     *
     * @return the RIS citation for the section as plain text
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no section is found for the given identifiers,
     *             or if the section's list permission is not granted
     * @should return non null result
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_SECTIONS_RIS_FILE)
    @Produces({ MediaType.TEXT_PLAIN })
    @Operation(tags = { "records" }, summary = "Download ris as file",
            description = "The response carries a Content-Disposition header naming the file \"<pi>_<logId>.ris\", which prompts a download"
                    + " in browsers, unlike the plain-text variant of this endpoint. Access requires the section's list permission; if it is"
                    + " not granted, the section is reported as not found rather than access being denied.")
    @ApiResponse(responseCode = "200", description = "RIS citation for the section downloaded as plain text file", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or section identifier")
    @ApiResponse(responseCode = "404", description = "No section found for the given identifiers, or its list permission is not granted")
    @ApiResponse(responseCode = "500", description = "Solr or the database could not be queried")
    public String getRISAsFile()
            throws PresentationException, IndexUnreachableException, DAOException, ContentLibException {

        StructElement se = getStructElement(pi, divId);
        String fileName = se.getPi() + "_" + se.getLogid() + ".ris";
        servletResponse.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + fileName + "\"");
        return new RisResourceBuilder(servletRequest, servletResponse).getRIS(se);
    }

    /**
     * Returns the RIS citation for a logical section as inline plain text.
     *
     * <p>Unlike the file variant of this endpoint, no Content-Disposition header is set, so the response is rendered inline rather than
     * downloaded. Access requires the section's list permission; if it is not granted, the section is reported as not found rather than
     * access being denied, so as not to reveal the existence of restricted sections.
     *
     * @return the RIS citation for the section as plain text
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no section is found for the given identifiers,
     *             or if the section's list permission is not granted
     * @should return non null result
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_SECTIONS_RIS_TEXT)
    @Produces({ MediaType.TEXT_PLAIN })
    @Operation(tags = { "records" }, summary = "Get ris as text",
            description = "Unlike the file variant of this endpoint, no Content-Disposition header is set, so the response is rendered"
                    + " inline rather than downloaded. Access requires the section's list permission; if it is not granted, the section is"
                    + " reported as not found rather than access being denied.")
    @ApiResponse(responseCode = "200", description = "RIS citation for the section as plain text", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or section identifier")
    @ApiResponse(responseCode = "404", description = "No section found for the given identifiers, or its list permission is not granted")
    @ApiResponse(responseCode = "500", description = "Solr or the database could not be queried")
    public String getRISAsText()
            throws PresentationException, IndexUnreachableException, ContentNotFoundException, DAOException {

        StructElement se = getStructElement(pi, divId);
        return new RisResourceBuilder(servletRequest, servletResponse).getRIS(se);
    }

    /**
     * Returns the IIIF 2.1.1 range for a single logical section of the record.
     *
     * <p>The range is generated from the same logical structure that also underlies the record's IIIF manifest, filtered down to the
     * section identified by the given div ID. Access requires the list permission of the requested section; if it is not granted, the
     * request is rejected with 403.
     *
     * @return the {@link Range2} for the requested section
     * @should return non null result
     * @should return 400 for invalid section identifier
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_SECTIONS_RANGE)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records", "iiif" }, summary = "Get IIIF 2.1.1 range for section",
            description = "The range is generated from the same logical structure that also underlies the record's IIIF manifest, filtered"
                    + " down to the section identified by the given div ID. Access requires the list permission of the requested section; if"
                    + " it is not granted, the request is rejected with 403.")
    @ApiResponse(responseCode = "200", description = "IIIF 2.1.1 range for the requested section",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Range2.class)))
    @ApiResponse(responseCode = "400", description = "Invalid record or section identifier")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "Section not found for the given identifiers")
    @IIIFPresentationBinding
    public IPresentationModelElement getRange() throws ContentNotFoundException, PresentationException, IndexUnreachableException, URISyntaxException,
            ViewerConfigurationException, DAOException {
        IIIFPresentation2ResourceBuilder builder = new IIIFPresentation2ResourceBuilder(urls, servletRequest);
        return builder.getRange(pi, divId);
    }

    /**
     * @param pi persistent identifier of the record
     * @param divId logical div ID of the METS section
     * @return {@link StructElement}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private static StructElement getStructElement(String pi, String divId)
            throws PresentationException, IndexUnreachableException, ContentNotFoundException {
        // RisResourceBuilder checks the list privilege for the section
        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                .getFirstDoc("+PI_TOPSTRUCT:" + ClientUtils.escapeQueryChars(pi) + " +DOCTYPE:DOCSTRCT +LOGID:" + ClientUtils.escapeQueryChars(divId),
                        null);
        // Guard against NPE when no matching section is found in the index
        if (doc == null) {
            throw new ContentNotFoundException("No section found for PI: " + pi + ", divId: " + divId);
        }
        return new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
    }

}