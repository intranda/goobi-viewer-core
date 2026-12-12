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
package io.goobi.viewer.api.rest.v1.search;

import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH_EXPORT_FORMAT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH_EXPORT_XML;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.TransformerException;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.solr.common.SolrDocumentList;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.ResultRowLimits;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.export.ExportFormat;
import io.goobi.viewer.model.export.SolrDocXmlExport;
import io.goobi.viewer.model.export.XsltSearchExport;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchFacets;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.SortInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST resource for exporting search results as Solr XML and in the formats configured in {@code config_viewer.xml}.
 */
@Path(ApiUrls.SEARCH)
@ViewerRestServiceBinding
public class SearchResultResource {

    private static final Logger logger = LogManager.getLogger(SearchResultResource.class);

    /** Row count of the XML and XSLT exports when the request does not give one. */
    private static final int DEFAULT_EXPORT_ROWS = 100;

    /** Shared daemon thread pool used to generate exports off the request thread, with a bounded timeout. */
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "search-export");
        t.setDaemon(true);
        return t;
    });

    /**
     * Shuts down the static export executor. Called from the servlet context listener on undeploy.
     */
    public static void shutdown() {
        EXECUTOR.shutdownNow();
    }

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    public SearchResultResource() {

    }

    public SearchResultResource(HttpServletRequest servletRequest, HttpServletResponse servletResponse) {
        this.servletRequest = servletRequest;
        this.servletResponse = servletResponse;
    }

    /**
     * Exports the current search results as raw Solr-style XML.
     *
     * @param query the Solr search query string
     * @param activeFacetString the active facet filter string
     * @param rows maximum number of results to return (default 100, limited to the configured maximum result rows)
     * @return a {@link Response} containing the Solr XML
     * @should limit rows to configured maximum
     * @should export accessible works only
     * @should ignore facet links whose field carries query syntax
     * @should reject local parameters in query
     * @should export downloadable work found through a section the user may list but not download
     */
    @GET
    @jakarta.ws.rs.Path(SEARCH_EXPORT_XML)
    @Produces({ MediaType.APPLICATION_XML })
    @Operation(tags = { "search" }, summary = "Export search results as Solr XML",
            description = "The query applies the same download-metadata access restriction as the configured-format export"
                    + " endpoint, so only records the caller may download as metadata are included. 'rows' is limited to the"
                    + " configured maximum result rows (webapi.maxResultRows), and generation is bounded by the shared export timeout.")
    @ApiResponse(responseCode = "200", description = "Solr XML containing the matching documents",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "Invalid search query or parameters")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable or XML serialisation error")
    @ApiResponse(responseCode = "503", description = "Export generation timed out")
    public Response getSearchResultsAsXml(
            @Parameter(description = "Search query string") @QueryParam("query") @DefaultValue("*:*") String query,
            @Parameter(description = "Active facet filter string") @QueryParam("activeFacetString") @DefaultValue("") String activeFacetString,
            @Parameter(description = "Maximum number of results") @QueryParam("rows") @DefaultValue("100") int rows) {
        if (!QueryInput.isAllowed(query)) {
            return errorResponse(Status.BAD_REQUEST, QueryInput.MESSAGE);
        }
        int limitedRows = ResultRowLimits.clamp(rows, DEFAULT_EXPORT_ROWS);
        return runWithExportTimeout(() -> {
            SolrDocumentList docs = executeSolrQuery(query, activeFacetString, limitedRows);
            return Response.ok(SolrDocXmlExport.toXmlString(docs), MediaType.APPLICATION_XML).build();
        }, "xml");
    }

    /**
     * Generic, config-driven export endpoint for search results. The {@code format} path parameter is matched against the {@code name}
     * attribute of {@code <format>} elements in {@code config_viewer.xml}. Both XSLT-based formats (ris/endnote/bibtex) and Java field-mapped
     * formats (excel/csv) are served here.
     *
     * <p>Unknown formats return 404, disabled formats return 403. Generation runs on a background thread bounded by the shared export
     * timeout, and the request blocks until the result is ready or the timeout elapses; a plain executor (not servlet/JAX-RS async) is
     * used, so this does not require the servlet filter chain to support asynchronous processing.
     *
     * @param format the export format name (e.g. "endnote", "bibtex", "ris", "excel", "csv")
     * @param query the Solr search query string
     * @param sortString the sort order string (used by field-mapped formats)
     * @param activeFacetString the active facet filter string
     * @param proximitySearchDistance maximum word distance for proximity search (used by field-mapped formats)
     * @param rows maximum number of results for XSLT formats (default 100, limited to the configured maximum result rows; field-mapped
     *            formats export all hits up to the configured maximum result rows)
     * @return a {@link Response} with the export content
     * @should return text plain 404 for unknown format
     * @should not echo unknown format name
     * @should export accessible works sorted asc and desc
     * @should export all listable works for superuser
     * @should return 403 when matching records are listable but not downloadable
     * @should export only works the user may list and download
     * @should export only header row when no listable record matches
     * @should reject local parameters in query
     * @should reject function sort
     * @should limit field mapped export to configured maximum rows
     * @should export downloadable work found through a section the user may list but not download
     */
    @GET
    @jakarta.ws.rs.Path(SEARCH_EXPORT_FORMAT)
    @Operation(tags = { "search" }, summary = "Export search results in a configured format (e.g. excel, csv, endnote, bibtex, ris)",
            description = "The format name is looked up among the formats configured in config_viewer.xml; an unconfigured name"
                    + " yields 404 and a configured but disabled one yields 403. Generation runs on a background thread bounded by"
                    + " the shared export timeout, and results are restricted to records the caller may download as metadata. Every format"
                    + " exports at most the configured maximum result rows (webapi.maxResultRows).")
    @ApiResponse(responseCode = "200", description = "Export in the requested format",
            content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid search query or parameters")
    @ApiResponse(responseCode = "403",
            description = "The requested export format is disabled, or the caller may not download metadata for the matching records")
    @ApiResponse(responseCode = "404", description = "The requested export format is not configured")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable or export generation error")
    @ApiResponse(responseCode = "503", description = "Export generation timed out")
    public Response getSearchResultsAsFormat(
            @Parameter(description = "Export format name as configured in config_viewer.xml") @PathParam("format") String format,
            @Parameter(description = "Search query string") @QueryParam("query") @DefaultValue("*:*") String query,
            @Parameter(description = "Sort string for the search results") @QueryParam("sortString") @DefaultValue("") String sortString,
            @Parameter(description = "Active facet filter string") @QueryParam("activeFacetString") @DefaultValue("") String activeFacetString,
            @Parameter(description = "Maximum word distance for proximity search") @QueryParam("proximitySearchDistance")
                    @DefaultValue("0") int proximitySearchDistance,
            @Parameter(description = "Maximum number of results (XSLT formats only, limited to webapi.maxResultRows)") @QueryParam("rows")
                    @DefaultValue("100") int rows,
            @Parameter(description = "Record identifier used as the download file name base (single-hit exports)")
                    @QueryParam("identifier") @DefaultValue("") String identifier) {

        // Look up the format in all configured formats (including disabled ones) for proper error reporting
        Optional<ExportFormat> match = DataManager.getInstance().getConfiguration().getSearchExportFormats().stream()
                .filter(f -> format.equals(f.getName()))
                .findFirst();
        if (match.isEmpty()) {
            // Do not echo the requested name: it comes from the URL path and would be reflected to the caller
            return errorResponse(Status.NOT_FOUND, "Unknown export format");
        }
        ExportFormat exportFormat = match.get();
        if (!exportFormat.isEnabled()) {
            return errorResponse(Status.FORBIDDEN, "Export format is disabled: " + format);
        }
        if (!QueryInput.isAllowed(query)) {
            return errorResponse(Status.BAD_REQUEST, QueryInput.MESSAGE);
        }
        List<StringPair> sortFields;
        try {
            sortFields = SortInput.parse(sortString);
        } catch (IllegalArgumentException e) {
            return errorResponse(Status.BAD_REQUEST, QueryInput.MESSAGE);
        }

        try {
            // Deny (403) when the search matches records the caller may list but not download as metadata, so the export
            // does not silently produce an empty file (e.g. a single hit the user is not allowed to download).
            Response denied = denyIfNoDownloadableRecords(query, activeFacetString);
            if (denied != null) {
                return denied;
            }
        } catch (PresentationException | IndexUnreachableException | DAOException e) {
            logger.error("Error preparing export for format '{}'", format, e);
            return errorResponse(Status.INTERNAL_SERVER_ERROR, "Export generation error");
        }

        String fileNameBase = exportFileNameBase(identifier);
        int limitedRows = ResultRowLimits.clamp(rows, DEFAULT_EXPORT_ROWS);
        return runWithExportTimeout(() -> exportFormat.isXsltBased()
                ? buildXsltExport(exportFormat, query, activeFacetString, limitedRows, fileNameBase)
                : buildFieldMappedExport(exportFormat, query, sortFields, activeFacetString, proximitySearchDistance, fileNameBase),
                exportFormat.getName());
    }

    /**
     * Generates an export on a background thread, mirroring the old bean's async download behaviour, and waits at most the shared export
     * timeout (config {@code <search><export> @timeout}) for it. This uses a plain executor (not servlet/JAX-RS async), so it does not call
     * {@code request.startAsync()} and therefore does not require the servlet filter chain to support asynchronous processing.
     *
     * @param task builds the export response
     * @param label export name for log messages (a configured format name, not taken from the request)
     * @return the export response, or an error response on timeout (503) or failure (500)
     */
    private static Response runWithExportTimeout(Callable<Response> task, String label) {
        int timeoutSeconds = DataManager.getInstance().getConfiguration().getSearchExportTimeout();
        Future<Response> future = EXECUTOR.submit(task);
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            logger.warn("Export generation for format '{}' timed out after {}s", label, timeoutSeconds);
            return errorResponse(Status.SERVICE_UNAVAILABLE, "Export timed out");
        } catch (ExecutionException e) {
            logger.error("Error building export for format '{}'", label, e.getCause());
            return errorResponse(Status.INTERNAL_SERVER_ERROR, "Export generation error");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return errorResponse(Status.SERVICE_UNAVAILABLE, "Export interrupted");
        }
    }

    /**
     * Returns a 403 response if the search matches records the caller may list but is not permitted to download as metadata (which would
     * otherwise yield an empty export file), or {@code null} if the export may proceed. A genuinely empty search (no listable matches) is
     * allowed to proceed and simply yields an empty export.
     *
     * @param query the Solr search query string
     * @param activeFacetString the active facet filter string
     * @return a 403 {@link Response}, or {@code null} to proceed
     * @throws PresentationException if the query cannot be parsed
     * @throws IndexUnreachableException if the Solr index is unreachable
     * @throws DAOException if license types cannot be loaded for access filtering
     */
    private Response denyIfNoDownloadableRecords(String query, String activeFacetString)
            throws PresentationException, IndexUnreachableException, DAOException {
        String currentQuery = SearchHelper.prepareQuery(query);
        IndexAccess index = IndexAccess.filtered(servletRequest);
        List<String> filterQueries = exportFilterQueries(activeFacetString);
        String exportQuery = exportQuery(index, currentQuery);
        if (index.getHitCount(addDownloadMetadataFilter(exportQuery), filterQueries) == 0
                && index.getHitCount(exportQuery, filterQueries) > 0) {
            return errorResponse(Status.FORBIDDEN, "You are not permitted to download metadata for the matching record(s)");
        }
        return null;
    }

    /**
     * Builds the Solr filter queries for the given active facet string.
     *
     * @param activeFacetString the active facet filter string (may be empty)
     * @return the list of Solr filter query strings
     */
    private static List<String> exportFilterQueries(String activeFacetString) {
        SearchFacets facets = new SearchFacets();
        if (StringUtils.isNotEmpty(activeFacetString)) {
            facets.setActiveFacetString(activeFacetString);
        }
        return facets.generateFacetFilterQueries(true);
    }

    /**
     * Builds an XSLT-based export (ris/endnote/bibtex) by transforming the Solr result XML with the format's stylesheet.
     *
     * @param exportFormat the configured XSLT format
     * @param query the Solr search query string
     * @param activeFacetString the active facet filter string
     * @param rows maximum number of documents to include
     * @param fileNameBase base name for the download file (without extension)
     * @return a ready {@link Response} carrying the transformed content
     */
    private Response buildXsltExport(ExportFormat exportFormat, String query, String activeFacetString, int rows, String fileNameBase)
            throws PresentationException, IndexUnreachableException, DAOException, ParserConfigurationException, TransformerException {
        SolrDocumentList docs = executeSolrQuery(query, activeFacetString, rows);
        String result = XsltSearchExport.transform(docs, exportFormat.getXslt());
        return attachment(Response.ok(result, exportFormat.getContentType()), exportFormat, fileNameBase);
    }

    /**
     * Builds a Java field-mapped export (excel/csv) over the matching hits, at most the configured maximum result rows. The full export is
     * materialised in the worker thread so that it is covered by the request timeout and any failure can be reported as an HTTP status before
     * the response is committed.
     *
     * @param exportFormat the configured field-mapped format ("excel" or "csv")
     * @param query the Solr search query string
     * @param sortFields checked sort fields of the request
     * @param activeFacetString the active facet filter string
     * @param proximitySearchDistance maximum word distance for proximity search
     * @param fileNameBase base name for the download file (without extension)
     * @return a ready {@link Response} carrying the export bytes
     */
    private Response buildFieldMappedExport(ExportFormat exportFormat, String query, List<StringPair> sortFields, String activeFacetString,
            int proximitySearchDistance, String fileNameBase)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException, IOException {
        String currentQuery = SearchHelper.prepareQuery(query);
        // Pass the servlet request so the access-condition filter suffix is resolved from the caller's
        // session (same as the JSF bean did via FacesContext) or, when sessionless, computed on the fly.
        String finalQuery = SearchHelper.buildFinalQuery(currentQuery, true, servletRequest, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        finalQuery = addDownloadMetadataFilter(finalQuery);
        Locale locale = Locale.ENGLISH;

        List<String> filterQueries = exportFilterQueries(activeFacetString);
        // The export runs in a worker thread without a bound request, so the access filter is taken from the servlet request
        IndexAccess index = IndexAccess.filtered(servletRequest);
        int maxRows = ResultRowLimits.getMaxRows();

        byte[] content;
        if ("csv".equals(exportFormat.getName())) {
            StringWriter writer = new StringWriter();
            SearchHelper.exportSearchAsCsv(index, writer, finalQuery, currentQuery, sortFields, filterQueries, null, null, locale,
                    proximitySearchDistance, maxRows);
            content = writer.toString().getBytes(StandardCharsets.UTF_8);
        } else if ("excel".equals(exportFormat.getName())) {
            try (SXSSFWorkbook wb = new SXSSFWorkbook(25); ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                SearchHelper.exportSearchAsExcel(index, wb, finalQuery, currentQuery, sortFields, filterQueries, null, null, locale,
                        proximitySearchDistance, maxRows);
                wb.write(baos);
                content = baos.toByteArray();
            }
        } else {
            return errorResponse(Status.NOT_IMPLEMENTED, "No handler for export format: " + exportFormat.getName());
        }

        return attachment(Response.ok(content, exportFormat.getContentType()), exportFormat, fileNameBase);
    }

    /**
     * Builds an error response with a fixed {@code text/plain} type. Without an explicit type, Jersey negotiates the type of a
     * {@code String} entity from the request's {@code Accept} header, and a browser navigation would receive it as {@code text/html}.
     *
     * @param status HTTP status of the response
     * @param message plain-text error message
     * @return the built {@link Response}
     */
    private static Response errorResponse(Status status, String message) {
        return Response.status(status).type(MediaType.TEXT_PLAIN_TYPE).entity(message).build();
    }

    /**
     * Adds the {@code Content-Disposition} attachment header for the given export format.
     *
     * @param builder the response builder to decorate
     * @param exportFormat the export format providing the file extension
     * @param fileNameBase base name for the download file (without timestamp or extension)
     * @return the built {@link Response}
     */
    private static Response attachment(Response.ResponseBuilder builder, ExportFormat exportFormat, String fileNameBase) {
        String fileName = fileNameBase + "_" + DateTools.now().format(DateTools.FORMATTERFILENAME) + "." + exportFormat.getFileExtension();
        return builder.header("Content-Disposition", "attachment; filename=\"" + fileName + "\"").build();
    }

    /**
     * Determines the download file-name base. When an identifier is supplied (single-hit exports) it is sanitised to safe file-name
     * characters and used; otherwise the generic {@code "search_export"} base is used (whole-list exports).
     *
     * @param identifier the record identifier passed by the caller, or blank
     * @return the file-name base (without timestamp or extension)
     */
    private static String exportFileNameBase(String identifier) {
        if (StringUtils.isBlank(identifier)) {
            return "search_export";
        }
        String sanitized = identifier.trim().replaceAll("[^A-Za-z0-9_.-]", "_");
        return StringUtils.isBlank(sanitized) ? "search_export" : sanitized;
    }

    /**
     * Appends the {@code PRIV_DOWNLOAD_METADATA} access-filter suffix to an export query. The query produced by
     * {@link SearchHelper#buildFinalQuery} already carries the {@code PRIV_LIST} listing filter; exports are metadata downloads, so an
     * exported record must additionally be downloadable as metadata. ANDing the two suffixes restricts the result to records the caller may
     * both list and download.
     *
     * @param finalQuery the query already carrying the standard listing suffix
     * @return the query with the download-metadata access suffix appended
     * @throws PresentationException if the access condition query cannot be built
     * @throws IndexUnreachableException if the Solr index is unreachable
     * @throws DAOException if license types cannot be loaded
     */
    private String addDownloadMetadataFilter(String finalQuery)
            throws PresentationException, IndexUnreachableException, DAOException {
        String suffix = SearchHelper.getPersonalFilterQuerySuffixForPrivilege(servletRequest, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA);
        return StringUtils.isNotBlank(suffix) ? finalQuery + suffix : finalQuery;
    }

    /**
     * Executes a Solr query with optional facet filters and returns the raw document list.
     *
     * @param query the raw search query string
     * @param activeFacetString the active facet filter string (may be empty)
     * @param rows maximum number of documents to return
     * @return the matching Solr documents
     * @throws PresentationException if the query cannot be parsed
     * @throws IndexUnreachableException if the Solr index is unreachable
     */
    private SolrDocumentList executeSolrQuery(String query, String activeFacetString, int rows)
            throws PresentationException, IndexUnreachableException, DAOException {
        String currentQuery = SearchHelper.prepareQuery(query);
        IndexAccess index = IndexAccess.filtered(servletRequest);
        List<String> filterQueries = exportFilterQueries(activeFacetString);
        String finalQuery = addDownloadMetadataFilter(exportQuery(index, currentQuery));
        return index.search(finalQuery, 0, rows, null, null, null, null, filterQueries, null).getResults();
    }

    /**
     * Builds the export query: as in the search, its join leads to a work from the documents the requester may list. Exports are metadata
     * downloads, so callers append {@link #addDownloadMetadataFilter(String)}, which restricts the works themselves.
     */
    private static String exportQuery(IndexAccess index, String currentQuery) {
        return SearchHelper.buildFinalQuery(index, currentQuery, true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
    }
}
