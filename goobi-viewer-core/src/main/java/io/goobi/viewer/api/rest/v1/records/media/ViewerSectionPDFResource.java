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

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfiguration;
import de.unigoettingen.sub.commons.contentlib.servlet.model.PdfInformation;
import io.goobi.viewer.api.rest.bindings.ContentBinding;
import io.goobi.viewer.api.rest.bindings.PdfBinding;
import io.goobi.viewer.api.rest.bindings.PdfInfoBinding;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.filters.PdfRequestFilter;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.mq.ViewerMessage;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.faces.validators.LogIdValidator;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.model.job.download.PdfDownloadJob;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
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
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * @author Florian Alpers
 */
@Path(ApiUrls.RECORDS_SECTIONS)
@ContentBinding
public class ViewerSectionPDFResource {

    private static final Logger logger = LogManager.getLogger(ViewerSectionPDFResource.class);

    private final String pi;
    private final String divId;

    private final boolean usePdfSource;
    private final String filename;

    private final HttpServletRequest request;
    private final HttpServletResponse response;

    /**
     * @param context JAX-RS container request context
     * @param request incoming HTTP servlet request
     * @param response outgoing HTTP servlet response
     * @param urls API URL manager for building resource URIs
     * @param pi persistent identifier of the record
     * @param divId logical div ID of the METS section
     * @param usePdfSource allow using single page files from pdf folder to render pdf
     * @throws ContentLibException if the requested content cannot be processed
     */
    public ViewerSectionPDFResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Context AbstractApiUrlManager urls,
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi,
            @Parameter(description = "Logical div ID of METS section",
                    schema = @Schema(pattern = LogIdValidator.LOGID_REGEX)) @PathParam("divId") String divId,
            @Parameter(description = "allow using single page files from pdf folder to render pdf; values other than true and false are ignored",
                    schema = @Schema(type = "boolean")) @QueryParam(PdfRequestFilter.PARAM_USE_PDF_SOURCE) String usePdfSource)
            throws ContentLibException {
        // Validate PI and section ID before they reach the access check (Solr query), the download quota query and the
        // ContentServer (METS file path, section selection). BadRequestException maps to HTTP 400 before any request filter runs.
        this.pi = requireValidPi(pi);
        this.divId = requireValidLogId(divId);
        this.request = request;
        this.response = response;
        this.usePdfSource = PdfRequestFilter.parseUsePdfSource(usePdfSource, ContentServerConfiguration.getInstance().getUsePdf());
        String custom = StringTools.formatPdfDownloadFilename(
                DataManager.getInstance().getConfiguration().getDownloadFilenamePattern(), pi, divId);
        this.filename = custom != null ? custom : pi + "_" + divId + ".pdf";
        request.setAttribute(FilterTools.ATTRIBUTE_PI, pi);
        request.setAttribute(FilterTools.ATTRIBUTE_LOGID, divId);
    }

    /**
     * Generates the PDF for the given structural division of the record and streams it to the response.
     *
     * @return streaming output that writes the generated pdf
     * @should return 400 for invalid section identifier
     */
    @GET
    @Path(ApiUrls.RECORDS_SECTIONS_PDF)
    @Produces("application/pdf")
    @PdfBinding
    @Operation(tags = { "records" }, summary = "Get PDF for section of record",
            description = "Pages of only the given structural division are merged into a single PDF on every call; there is no whole-document"
                    + " cache or download queue, though individual page renderings may still come from the content server's page cache."
                    + " Existing PDF files already present in the record's media folder are used automatically regardless of usePdfSource;"
                    + " PDF files in the record's dedicated pdf folder are used only when usePdfSource is already true. Unlike the"
                    + " whole-record PDF endpoint, this call is not recorded in file-download usage statistics.")
    @ApiResponse(responseCode = "200", description = "PDF file for the requested section",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record or section identifier")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "Record or section not found")
    @ApiResponse(responseCode = "500", description = "PDF generation error")
    public StreamingOutput getPdf() {
        ViewerMessage message = new ViewerMessage(PdfDownloadJob.TYPE);
        message.getProperties().put("pi", this.pi);
        message.getProperties().put("logId", this.divId);
        message.getProperties().put("usePdfSource", Boolean.toString(this.usePdfSource));
        PdfDownloadJob job = new PdfDownloadJob(message);

        response.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION,
                ClientApplicationManager.isClientApplicationRequest(request) ? NetTools.HTTP_HEADER_VALUE_INLINE
                        : NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + StringTools.sanitizeFilenameToAscii(job.getDownloadFilename()) + "\"");

        return out -> {
            try {
                job.create(out);
            } catch (RecordNotFoundException e) {
                throw new WebApplicationException(Response.status(Response.Status.NOT_FOUND).build());
            } catch (PresentationException | IndexUnreachableException | ContentLibException | IOException | URISyntaxException e) {
                throw new WebApplicationException(Response.status(Response.Status.INTERNAL_SERVER_ERROR).build());
            }

        };

    }

    /**
     * Returns aggregated size information for the merged PDF of the given structural division.
     *
     * @return pdf info DTO whose title field holds the record identifier (not a descriptive title) and whose size is the total page file size
     *         for this division
     */
    @GET
    @Path(ApiUrls.RECORDS_SECTIONS_PDF_INFO)
    @Produces({ MediaType.APPLICATION_JSON })
    @PdfInfoBinding
    @Operation(tags = { "records" }, summary = "Get information about PDF for section of record",
            description = "The size is the sum of the MDNUM_FILESIZE field across the Solr page documents of this division; neither the"
                    + " record nor the division is verified to exist, so an unknown identifier returns a zero size rather than an error.")
    @ApiResponse(responseCode = "200", description = "PDF information object for the requested section", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record or section identifier")
    public PdfInformation getInfoAsJson() throws ContentLibException {
        PdfInformation info = new PdfInformation();
        info.setTitle(pi);
        try {

            String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + ClientUtils.escapeQueryChars(pi) + " +" + SolrConstants.LOGID + ":"
                    + ClientUtils.escapeQueryChars(this.divId) + " +" + SolrConstants.DOCTYPE + ":PAGE";
            List<SolrDocument> pageDocs = IndexAccess.filtered(request)
                    .getDocs(query, List.of(SolrConstants.MDNUM_FILESIZE));
            long totalBytes = 0;
            if (pageDocs != null) {
                for (SolrDocument doc : pageDocs) {
                    Object size = doc.getFieldValue(SolrConstants.MDNUM_FILESIZE);
                    if (size instanceof Number n) {
                        totalBytes += n.longValue();
                    }
                }
            }
            info.setSize(totalBytes);
        } catch (IndexUnreachableException | PresentationException e) {
            logger.warn("Could not get PDF size from Solr for PI '{}': {}", pi, e.toString());
        }
        return info;
    }

    /**
     * Returns whether the pdf is rendered from the single page pdf files of the record where they exist.
     *
     * @return the strictly parsed request parameter, or the value configured for the content server
     * @should take pdf source from parameter or configuration
     */
    boolean isUsePdfSource() {
        return usePdfSource;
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
    static String requireValidPi(String pi) {
        if (!PIValidator.validatePi(pi)) {
            throw new BadRequestException("Invalid record identifier: " + pi);
        }
        return pi;
    }

    /**
     * Validates the section identifier (LOGID) and returns it unchanged. Throws {@link BadRequestException} (HTTP 400) if it does not match
     * {@link LogIdValidator#LOGID_REGEX}, so that it can change neither the Solr access check query nor the ContentServer's section selection.
     *
     * @param divId section identifier to validate
     * @return the unchanged divId if valid
     * @should return divId if valid
     * @should throw BadRequestException if divId contains query syntax
     */
    static String requireValidLogId(String divId) {
        if (!LogIdValidator.validateLogId(divId)) {
            throw new BadRequestException("Invalid section identifier");
        }
        return divId;
    }

}
