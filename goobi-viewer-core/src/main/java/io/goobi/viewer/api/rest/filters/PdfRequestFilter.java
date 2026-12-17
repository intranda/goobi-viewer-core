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
package io.goobi.viewer.api.rest.filters;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.bindings.PdfBinding;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileResolutionFilter;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.MediaIndexLookup;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.model.ErrorMessage;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.WatermarkHandler;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.pageloader.AbstractPageLoader;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.ext.Provider;

/**
 * JAX-RS request filter for PDF download requests. Checks the configured download quota for the record and sets the content server parameters
 * of the pdf.
 *
 * <p>The access to page and page range pdfs (routes with {@link MediaFileBinding} of kind {@link MediaFileKind#PAGE_PDF}) is decided by
 * {@link MediaFileResolutionFilter}; this filter reads their pages from the {@link ResolvedMediaFile} of the request. Record and section
 * pdfs have no requested file name; their pages are taken from the METS file by the content server, so this filter decides their access on
 * record level: the pdf download privilege of the record or section, every contained page and a download ticket if one is required.
 */
@Provider
@PdfBinding
public class PdfRequestFilter implements ContainerRequestFilter {

    private static final Logger logger = LogManager.getLogger(PdfRequestFilter.class);

    private static final String ATTRIBUTE_PDF_QUOTA = "pdf_quota";
    private static final String INSUFFICIENT_QUOTA_PREFIX = "Insufficient download quota for record '";
    private static final String PDF_EXTENSION = ".pdf";
    /** Request parameter with the structure element of a page pdf, used by the content server for the title page. */
    static final String PARAM_DIVISION = "divID";
    static final String PROPERTY_DIVISION = "param:" + PARAM_DIVISION;
    /** Request parameter that chooses whether single page pdf files are used instead of images. */
    public static final String PARAM_USE_PDF_SOURCE = "usePdfSource";
    static final String PROPERTY_USE_PDF_SOURCE = "param:" + PARAM_USE_PDF_SOURCE;

    @Context
    private HttpServletRequest servletRequest;

    public PdfRequestFilter() {

    }

    public PdfRequestFilter(HttpServletRequest servletRequest) {
        this.servletRequest = servletRequest;
    }

    /**
     * {@inheritDoc}
     *
     * @should not decide access to page pdf resolved by the resolution filter
     * @should read pages of page pdf from resolution instead of request attribute
     * @should refuse page pdf whose resolution is not granted
     */
    @Override
    public void filter(ContainerRequestContext request) throws IOException {
        try {

            if (DataManager.getInstance().getConfiguration().isPdfApiDisabled()) {
                throw new ServiceNotAllowedException("PDF API is disabled");
            }

            Optional<ResolvedMediaFile> pagePdf = pagePdf(request);
            if (pagePdf.isPresent()) {
                filterPagePdf(pagePdf.get(), request);
            } else {
                filterRecordPdf(request);
            }
        } catch (ServiceNotAllowedException | IndexUnreachableException | PresentationException | DAOException e) {
            String mediaType = MediaType.APPLICATION_JSON;
            Response response =
                    Response.status(Status.FORBIDDEN).type(mediaType).entity(new ErrorMessage(Status.FORBIDDEN.getStatusCode(), e)).build();
            request.abortWith(response);
        }
    }

    /**
     * Returns the resolution of a page or page range pdf.
     *
     * @param request request context
     * @return the resolved pages; empty for record and section pdfs and all other pdf routes
     */
    private static Optional<ResolvedMediaFile> pagePdf(ContainerRequestContext request) {
        if (request.getProperty(MediaFiles.PROPERTY) instanceof ResolvedMediaFile resolved && resolved.kind() == MediaFileKind.PAGE_PDF) {
            return Optional.of(resolved);
        }
        return Optional.empty();
    }

    /**
     * Applies quota, watermark and content server parameters to a page or page range pdf, using the indexed names of the resolved pages.
     *
     * @param resolved resolved pages
     * @param request request context
     * @throws ServiceNotAllowedException if the resolution is not granted or the download quota is exhausted
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @throws DAOException if the database cannot be read
     */
    private void filterPagePdf(ResolvedMediaFile resolved, ContainerRequestContext request)
            throws ServiceNotAllowedException, IndexUnreachableException, PresentationException, DAOException {
        if (!resolved.granted()) {
            throw new ServiceNotAllowedException("Serving this content is restricted due to access conditions");
        }
        String pi = resolved.pi();
        List<String> fileNames = resolved.indexedNames();
        filterForDownloadQuota(pi, null, fileNames, servletRequest);
        addRequestParameters(pi, null, fileNames.get(0), request);
        if (fileNames.stream().noneMatch(name -> name.toLowerCase(Locale.ROOT).endsWith(PDF_EXTENSION))) {
            addPagePdfParameters(pi, servletRequest, request, new MediaIndexLookup(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)));
        }
    }

    /**
     * Decides access to a record or section pdf on record level and applies quota and watermark.
     *
     * @param request request context
     * @throws ServiceNotAllowedException if access is denied or the download quota is exhausted
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @throws DAOException if the database cannot be read
     */
    private void filterRecordPdf(ContainerRequestContext request)
            throws ServiceNotAllowedException, IndexUnreachableException, PresentationException, DAOException {
        String pi = null;
        String divId = null;
        if (servletRequest.getAttribute(FilterTools.ATTRIBUTE_PI) != null) {
            pi = (String) servletRequest.getAttribute(FilterTools.ATTRIBUTE_PI);
            divId = (String) servletRequest.getAttribute(FilterTools.ATTRIBUTE_LOGID);
        }
        filterForAccessConditions(pi, divId, IPrivilegeHolder.PRIV_DOWNLOAD_PDF);
        // The pdf contains all pages of the structure element, which can be more restricted than the element itself
        filterForPageAccessConditions(pi, divId);
        filterForDownloadQuota(pi, divId, List.of(), servletRequest);
        addRequestParameters(pi, divId, null, request);
    }

    /**
     * Sets watermarkText and watermarkId properties to request object.
     *
     * @param pi record identifier
     * @param divId structure element log ID, or null for full record
     * @param imageName indexed file name of the first page, or null for chapter/record PDF
     * @param request JAX-RS container request context to set properties on
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    private static void addRequestParameters(String pi, String divId, String imageName, ContainerRequestContext request)
            throws IndexUnreachableException, PresentationException, DAOException {
        if (StringUtils.isNotBlank(pi)) {
            WatermarkHandler watermarkHandler = BeanUtils.getImageDeliveryBean().getPdf().getWatermarkHandler();
            StructElement topDocument = Optional.ofNullable(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getDocumentByPI(pi))
                    .map(StructElement::create)
                    .orElse(null);
            if (topDocument != null) {
                watermarkHandler
                        .getFooterIdIfExists(topDocument)
                        .ifPresent(footerId -> request.setProperty("param:watermarkId", footerId));
                if (StringUtils.isNotBlank(imageName)) {
                    Optional<PhysicalElement> page = Optional.ofNullable(AbstractPageLoader.create(topDocument).getPageForFileName(imageName));
                    page.flatMap(watermarkHandler::getWatermarkTextIfExists)
                            .ifPresent(text -> request.setProperty("param:watermarkText", text));

                    page
                            .ifPresent(p -> {

                                Path indexedSourceFile = Paths.get(DataFileTools.getSourceFilePath(p.getPi() + ".xml", p.getDataRepository(),
                                        topDocument.getSourceDocFormat() != null ? topDocument.getSourceDocFormat()
                                                : SolrConstants.SOURCEDOCFORMAT_METS));
                                if (Files.exists(indexedSourceFile)) {
                                    request.setProperty("param:metsFile", indexedSourceFile.toUri());
                                }

                            });

                } else {
                    Optional.ofNullable(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getDocumentByPIAndLogId(pi, divId))
                            .map(StructElement::create)
                            .flatMap(watermarkHandler::getWatermarkTextIfExists)
                            .ifPresent(text -> request.setProperty("param:watermarkText", text));
                }
            }
        }
    }

    /**
     * Sets the content server parameters of a page pdf that a client must not choose freely.
     *
     * <p>The structure element requested with {@value #PARAM_DIVISION} is only passed on if the record has a structure element with exactly
     * this identifier. Whether single page pdf files are used instead of images is read from {@value #PARAM_USE_PDF_SOURCE} (see
     * {@link #parseUsePdfSource(String, boolean)}), with the configuration as default.
     *
     * @param pi record identifier
     * @param servletRequest request carrying the client parameters
     * @param request JAX-RS container request context to set properties on
     * @param lookup index lookup for the structure element
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     * @should pass division of record
     * @should drop unknown or injected division
     * @should set pdf source use from configuration
     * @should set pdf source use from strictly parsed request parameter
     */
    static void addPagePdfParameters(String pi, HttpServletRequest servletRequest, ContainerRequestContext request, MediaIndexLookup lookup)
            throws IndexUnreachableException, PresentationException {
        boolean usePdfSource = parseUsePdfSource(servletRequest.getParameter(PARAM_USE_PDF_SOURCE),
                DataManager.getInstance().getConfiguration().isUsePdfSourceForPagePdfs());
        request.setProperty(PROPERTY_USE_PDF_SOURCE, Boolean.toString(usePdfSource));
        String division = servletRequest.getParameter(PARAM_DIVISION);
        if (StringUtils.isNotBlank(division) && lookup.hasStructureElement(pi, division)) {
            request.setProperty(PROPERTY_DIVISION, division);
        }
    }

    /**
     * Returns whether a pdf is rendered from the single page pdf files of the record, as chosen by the client.
     *
     * <p>Both choices deliver files of the same record after the same access decision. Only the exact values <code>true</code> and
     * <code>false</code> (ignoring case) are accepted; the raw value never reaches the content server.
     *
     * @param value value of the request parameter {@value #PARAM_USE_PDF_SOURCE}; may be null
     * @param defaultValue value from the configuration
     * @return the parsed value; the default for a missing or other value
     * @should parse true and false
     * @should return default for missing or other value
     */
    public static boolean parseUsePdfSource(String value, boolean defaultValue) {
        if (Boolean.TRUE.toString().equalsIgnoreCase(value)) {
            return true;
        }
        if (Boolean.FALSE.toString().equalsIgnoreCase(value)) {
            return false;
        }
        return defaultValue;
    }

    /**
     * Checks the download quota of the record for the requested pdf and adds the pages of a section or page pdf to the quota of the session.
     *
     * <p>Below a quota of 100 percent, a record pdf is denied. Each page of a section pdf or of a page pdf (single page or page range) must
     * already count towards the session quota of the record or still fit into it, and is then added to it, also if a later page of the same
     * request no longer fits.
     *
     * @param pi Record identifier
     * @param divId Structure element ID; null for record and page pdfs
     * @param fileNames indexed file names of the pages of a page pdf; empty for record and section pdfs
     * @param request Servlet request whose session holds the quota
     * @throws ServiceNotAllowedException if the quota does not allow the pdf, or if the quota or the pages of the record cannot be determined
     * @should add each page of a page pdf to the session quota
     * @should deny record pdf below full quota
     */
    public static void filterForDownloadQuota(String pi, String divId, List<String> fileNames, HttpServletRequest request)
            throws ServiceNotAllowedException {
        logger.trace("filterForDownloadQuota({}, {}, {})", pi, divId, fileNames);
        try {
            int percentage = AccessConditionUtils.getPdfDownloadQuotaForRecord(pi);
            logger.trace("percentage: {}", percentage);
            // IF 100% allowed, skip all further checks
            if (percentage == 100) {
                return;
            }

            // Full record PDF
            if (StringUtils.isEmpty(divId) && fileNames.isEmpty()) {
                throw new ServiceNotAllowedException(INSUFFICIENT_QUOTA_PREFIX + pi + "': " + percentage + "%");
            }

            int numTotalRecordPages = (int) IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                    .getHitCount("+" + SolrConstants.PI_TOPSTRUCT + ":" + pi + " +" + SolrConstants.DOCTYPE + ":PAGE");

            if (StringUtils.isNotEmpty(divId) && fileNames.isEmpty()) {
                // Chapter PDF
                String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + ClientUtils.escapeQueryChars(pi) + " +" + SolrConstants.LOGID + ":"
                        + ClientUtils.escapeQueryChars(divId) + " +" + SolrConstants.DOCTYPE + ":PAGE";
                SolrDocumentList docs = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                        .search(query, IndexAccess.MAX_HITS, Collections.singletonList(new StringPair(SolrConstants.ORDER, "asc")),
                                Arrays.asList(SolrConstants.ORDER, SolrConstants.FILENAME));
                logger.trace(query);
                if (docs.isEmpty()) {
                    throw new RecordNotFoundException("Document not found: " + pi + "/" + divId);
                }
                // Check each page that belongs to the requested docstruct
                for (SolrDocument doc : docs) {
                    String fileName = (String) doc.getFieldValue(SolrConstants.FILENAME);
                    if (StringUtils.isEmpty(fileName)) {
                        logger.error("File name not found for page belonging to {}/{}", pi, divId);
                    }
                    if (!checkPageAllowed(pi, fileName, percentage, numTotalRecordPages, request)) {
                        logger.trace("Insufficient download quota");
                        throw new ServiceNotAllowedException(INSUFFICIENT_QUOTA_PREFIX + pi + "': " + percentage + "%");
                    }
                }
            } else if (StringUtils.isEmpty(divId)) {
                // Page PDF (single page or page range); each page counts towards the quota
                for (String fileName : fileNames) {
                    if (!checkPageAllowed(pi, fileName, percentage, numTotalRecordPages, request)) {
                        logger.trace("Insufficient download quota");
                        throw new ServiceNotAllowedException(INSUFFICIENT_QUOTA_PREFIX + pi + "': " + percentage + "%");
                    }
                }
            }
        } catch (PresentationException | IndexUnreachableException | DAOException | RecordNotFoundException e) {
            logger.error(e.getMessage());
            throw new ServiceNotAllowedException(e.getMessage());
        }
    }

    /**
     *
     * @param pi Record identifier
     * @param pageFile Page file name
     * @param percentage Allowed percentage of pages for PDF download
     * @param numTotalRecordPages total number of pages in the record
     * @param request HTTP servlet request object
     * @return true if page allowed as part of the quota; false otherwise
     * @should return false if session unavailable
     * @should return false if no session attribute exists yet
     * @should return true if page already part of quota
     * @should return false if quota already filled
     * @should return true and add page to map if quota not yet filled
     */
    @SuppressWarnings("unchecked")
    static boolean checkPageAllowed(String pi, String pageFile, int percentage, int numTotalRecordPages, HttpServletRequest request) {
        logger.trace("checkPageAllowed({}, {}, {}, {})", pi, pageFile, percentage, numTotalRecordPages);
        if (request == null || request.getSession(false) == null) {
            logger.trace("session not found");
            return false;
        }
        try {
            Map<String, Set<String>> quotaMap = (Map<String, Set<String>>) request.getSession(false).getAttribute(ATTRIBUTE_PDF_QUOTA);
            if (quotaMap == null) {
                quotaMap = new HashMap<>();
                request.getSession(false).setAttribute(ATTRIBUTE_PDF_QUOTA, quotaMap);
            }
            if (quotaMap.get(pi) == null) {
                quotaMap.put(pi, new HashSet<>());
            }
            // Page already allowed as part of the quota
            if (quotaMap.get(pi).contains(pageFile)) {
                logger.trace("Page {} already allowed for {}", pageFile, pi);
                return true;
            }
            // Quota already filled and requested page is not part of it
            int allowedPages = getNumAllowedPages(percentage, numTotalRecordPages);
            logger.trace("Allowed pages for {}: {}", pi, allowedPages);
            if (quotaMap.get(pi).size() >= allowedPages) {
                logger.trace("Quota already filled");
                return false;
            }
            // Add file to quotas
            quotaMap.get(pi).add(pageFile);
            logger.trace("Page {} allowed for {} and added to map", pageFile, pi);
            return true;
        } catch (ClassCastException e) {
            logger.error(e.getMessage(), e);
        }

        return false;
    }

    /**
     * Calculates the maximum number of allowed pages from the total number of pages for a record and the given percentage.
     *
     * @param percentage Allowed percentage for downloads
     * @param numTotalRecordPages Total record pages
     * @return Maximum number of pages for the given percentage
     * @should return 0 if percentage 0
     * @should return 0 if number of pages 0
     * @should return number of pages if percentage 100
     * @should calculate number correctly
     */
    static int getNumAllowedPages(int percentage, int numTotalRecordPages) {
        if (percentage < 0) {
            throw new IllegalArgumentException("percentage may not be less than 0");
        }
        if (numTotalRecordPages < 0) {
            throw new IllegalArgumentException("numTotalRecordPages may not be less than 0");
        }
        if (numTotalRecordPages == 0 || percentage == 0) {
            return 0;
        }
        if (percentage == 100) {
            return numTotalRecordPages;
        }

        return (int) Math.floor(((double) numTotalRecordPages / 100 * percentage));
    }

    /**
     * @param pi record identifier to check access for
     * @param divId structure element log ID, or null for full record
     * @param privName name of the privilege required for access
     * @throws ServiceNotAllowedException if the requested service is not allowed
     * @throws IndexUnreachableException if the index cannot be reached
     * @should not change the cached access permission when the download ticket is missing
     */
    void filterForAccessConditions(String pi, String divId, String privName) throws ServiceNotAllowedException {
        logger.trace("filterForAccessConditions: session:{} pi:{} priv:{}",
                Optional.ofNullable(servletRequest.getSession(false)).map(s -> s.getId()).orElse("[no session]"), pi, privName);
        boolean granted = false;
        try {
            // The permission object is cached in the session and shared with later requests; it must not be modified here
            AccessPermission access = AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(pi, divId, privName, servletRequest);
            granted = access.isGranted();
            if (granted && access.isDownloadTicketRequired()
                    && !AccessConditionUtils.isHasDownloadTicket(pi, servletRequest.getSession(false))) {
                logger.trace("Agent has no download ticket for PI: {}", pi);
                granted = false;
            }
        } catch (IndexUnreachableException | DAOException e) {
            throw new ServiceNotAllowedException("Serving this image is currently impossibe due to ");
        } catch (RecordNotFoundException e) {
            throw new ServiceNotAllowedException("Record not found in index: " + pi);
        }

        if (!granted) {
            logger.trace("Access denied for {}/{}", pi, privName);
            throw new ServiceNotAllowedException("Serving this content is restricted due to access conditions");
        }
    }

    /**
     * Denies a record or chapter PDF if it would contain any page for which the PDF download privilege is not granted.
     *
     * @param pi record identifier to check access for
     * @param divId structure element log ID, or null for full record
     * @throws ServiceNotAllowedException if any contained page is restricted
     */
    void filterForPageAccessConditions(String pi, String divId) throws ServiceNotAllowedException {
        if (!AccessConditionUtils.isAllPagesGrantedForPdf(pi, divId, servletRequest)) {
            logger.trace("Access denied for {}/{} due to restricted pages", pi, divId);
            throw new ServiceNotAllowedException("Serving this content is restricted due to access conditions");
        }
    }

}
