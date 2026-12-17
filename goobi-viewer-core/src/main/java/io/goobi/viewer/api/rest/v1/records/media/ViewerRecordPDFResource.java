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
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.goobi.presentation.contentServlet.controller.GetMetsPageCountAction;

import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibPdfException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.LostConnectionException;
import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfiguration;
import de.unigoettingen.sub.commons.contentlib.servlet.model.MetsPdfRequest;
import de.unigoettingen.sub.commons.contentlib.servlet.model.PdfInformation;
import io.goobi.viewer.api.rest.bindings.ContentBinding;
import io.goobi.viewer.api.rest.bindings.PdfBinding;
import io.goobi.viewer.api.rest.bindings.PdfInfoBinding;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.bindings.RecordFileDownloadBinding;
import io.goobi.viewer.api.rest.filters.PdfRequestFilter;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.mq.ViewerMessage;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.model.job.download.PdfDownloadJob;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import io.goobi.viewer.model.viewer.Dataset;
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
 * REST resource for serving PDF representations of entire digitized records with access control.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(ApiUrls.RECORDS_RECORD)
@ContentBinding
public class ViewerRecordPDFResource {

    private static final Logger logger = LogManager.getLogger(ViewerRecordPDFResource.class);

    private final String pi;
    private final boolean usePdfSource;

    private final HttpServletRequest request;
    private final HttpServletResponse response;

    public ViewerRecordPDFResource(
            @Context ContainerRequestContext context, @Context HttpServletRequest request, @Context HttpServletResponse response,
            @Context AbstractApiUrlManager urls,
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi,
            @Parameter(description = "allow using single page files from pdf folder to render pdf; values other than true and false are ignored",
                    schema = @Schema(type = "boolean")) @QueryParam(PdfRequestFilter.PARAM_USE_PDF_SOURCE) String usePdfSource)
            throws ContentLibException {
        this.pi = requireValidPi(pi);
        this.request = request;
        this.response = response;
        this.usePdfSource = PdfRequestFilter.parseUsePdfSource(usePdfSource, ContentServerConfiguration.getInstance().getUsePdf());
        request.setAttribute("pi", pi);
    }

    /**
     * Generates the PDF for the entire record and streams it to the response.
     *
     * @return streaming output that writes the generated pdf
     * @should deliver open record and deny restricted record
     * @should not throw when client aborts connection
     */
    @GET
    @jakarta.ws.rs.Path(ApiUrls.RECORDS_PDF)
    @Produces("application/pdf")
    @PdfBinding
    @RecordFileDownloadBinding
    @Operation(tags = { "records" }, summary = "Get PDF for entire record",
            description = "Pages are merged into a single PDF on every call; there is no whole-document cache or download queue, though"
                    + " individual page renderings may still come from the content server's page cache. Existing PDF files already present"
                    + " in the record's media folder are used automatically regardless of usePdfSource; PDF files in the record's dedicated"
                    + " pdf folder are used only when usePdfSource is already true.")
    @ApiResponse(responseCode = "200", description = "PDF file",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "Record not found")
    @ApiResponse(responseCode = "500", description = "PDF generation error")
    public StreamingOutput getPdf() {
        ViewerMessage message = new ViewerMessage(PdfDownloadJob.TYPE);
        message.getProperties().put("pi", this.pi);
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
            } catch (LostConnectionException e) {
                // The client is gone, so there is nobody left to receive an error status
                logger.debug("Client aborted pdf download of record {}", pi);
            } catch (ContentLibException e) {
                // Mostly data problems of the record (missing image files, METS without file references)
                logger.warn("Could not create pdf of record {}: {}", pi, e.getMessage());
                logger.debug(e.getMessage(), e);
                throw new WebApplicationException(Response.status(Response.Status.INTERNAL_SERVER_ERROR).build());
            } catch (PresentationException | IndexUnreachableException | IOException | URISyntaxException e) {
                logger.error("Could not create pdf of record {}: {}", pi, e.getMessage(), e);
                throw new WebApplicationException(Response.status(Response.Status.INTERNAL_SERVER_ERROR).build());
            }

        };

    }

    /**
     * Returns aggregated size information for the merged PDF of the entire record.
     *
     * @return pdf info DTO whose title field holds the record identifier (not a descriptive title) and whose size is the total page file size
     */
    @GET
    @jakarta.ws.rs.Path(ApiUrls.RECORDS_PDF_INFO)
    @Produces({ MediaType.APPLICATION_JSON })
    @PdfInfoBinding
    @Operation(tags = { "records" }, summary = "Get information about PDF for entire record",
            description = "The size is the sum of the MDNUM_FILESIZE field across all Solr page documents of this record; the record's"
                    + " existence is not verified, so an unknown identifier returns a zero size rather than an error.")
    @ApiResponse(responseCode = "200", description = "PDF information object", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    public PdfInformation getInfoAsJson() throws ContentLibException {
        // ContentLib's MetsPdfResource.extractBaseURIs() appends File.separator ("\") to the METS
        // folder path before calling URI.create(), which fails on Windows with "Illegal character
        // in path". Use Solr MDNUM_FILESIZE fields instead — same approach as ActiveDocumentBean.getPdfSize().
        PdfInformation info = new PdfInformation();
        info.setTitle(pi);
        try {
            String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi + " +" + SolrConstants.DOCTYPE + ":PAGE";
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
     * Returns epub information (title, page count, size) resolved from the record's METS file.
     *
     * @return epub info DTO
     * @throws ContentLibException with a 404 status if the record's dataset cannot be resolved or the request may not list the record
     * @should answer like an unknown record if the request may not list the record
     */
    @GET
    @jakarta.ws.rs.Path(ApiUrls.RECORDS_EPUB_INFO)
    @Produces({ MediaType.APPLICATION_JSON })
    @PdfInfoBinding
    @Operation(tags = { "records" }, summary = "Get information about epub for entire record",
            description = "Unlike the PDF info operation, this resolves the record's full dataset and reports 404 if it cannot be found,"
                    + " rather than returning zero-sized information for an unknown identifier.")
    @ApiResponse(responseCode = "200", description = "ePub information object", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "404", description = "Record not found")
    @ApiResponse(responseCode = "500", description = "Error reading ePub information")
    public PdfInformation getEpubInfoAsJson() throws ContentLibException {
        // Same as getInfoAsJson(): rethrow ContentLibPdfException (missing METS) as 404.
        try {
            String cleanedPi = StringTools.cleanUserGeneratedData(this.pi);
            if (IndexAccess.filtered(request).getHitCount("+" + SolrConstants.PI + ":" + ClientUtils.escapeQueryChars(cleanedPi)) == 0) {
                throw new RecordNotFoundException(cleanedPi);
            }
            Dataset work = DataFileTools.getDataset(cleanedPi);
            MetsPdfRequest pdfRequest = PdfDownloadJob.createPdfRequest(work, Optional.empty(), false, cleanedPi);
            PdfInformation info = new GetMetsPageCountAction(ContentServerCacheManager.getInstance()).getEpubInfo(pdfRequest);

            return info;
        } catch (ContentLibPdfException | URISyntaxException | PresentationException | IndexUnreachableException | RecordNotFoundException
                | IOException e) {
            throw new ContentNotFoundException("Record not found: " + this.pi, e);
        }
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

}
