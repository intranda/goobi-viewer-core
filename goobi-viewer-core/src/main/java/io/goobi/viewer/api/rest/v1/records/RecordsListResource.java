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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LIST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LIST_JSON;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.json.JSONArray;
import org.json.JSONObject;

import de.intranda.api.iiif.discovery.OrderedCollectionPage;
import de.intranda.api.iiif.presentation.IPresentationModelElement;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.ClientQueries;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.resourcebuilders.IIIFPresentation2ResourceBuilder;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.JsonTools;
import io.goobi.viewer.controller.ResultRowLimits;
import io.goobi.viewer.controller.json.JsonMetadataConfiguration;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 *
 * Provides listings of records in reduced iiif form.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(RECORDS_LIST)
@ViewerRestServiceBinding
@CORSBinding
public class RecordsListResource {

    
    private static final int DEFAULT_MAX_ROWS = 100;
    private static final Logger logger = LogManager.getLogger(RecordsListResource.class);

    /** Fixed message of the answer to a request the index cannot run; it never repeats the query or the message of the index. */
    static final String INVALID_REQUEST_MESSAGE = "Invalid query parameters";

    /** Fixed message of the response to index errors that the request did not cause; the detail is only logged. */
    static final String INDEX_ERROR_MESSAGE = "The records could not be listed";
    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;
    @Inject
    private ApiUrls urls;

    /**
     * Returns a page of matching records as an ordered collection of manifests, in which anchor records appear as collection entries
     * without their volumes.
     *
     * <p>The query, date range, subtheme and access-condition filters are combined into a single Solr query, and first/rows page through
     * the results (100 rows if omitted, at most webapi.maxResultRows). Records this query matches but that fail to generate a manifest — for
     * example an invalid configured URI or a missing logo — are silently skipped rather than failing the whole page. An empty, syntactically
     * invalid, or unresolvable sort field is reported as a client error instead of surfacing as an internal one.
     *
     * @param query filter query
     * @param firstRow index of the first result to return
     * @param rows number of results to return
     * @param start filter for records from this date or later
     * @param end filter for records from this date or earlier
     * @param subtheme filter for records of this subtheme
     * @param sort Solr field name to sort by
     * @return the ordered collection page of matching record manifests
     * @throws IllegalRequestException if the query or sort field is invalid
     * @should list accessible works with first rows and sort
     * @should reject function sort
     * @should answer a query the index cannot run with a fixed message
     * @should answer a sort the index cannot run with the same fixed message
     * @should answer other index errors with 500 and a fixed message
     * @should respect start and end date
     * @should filter by subtheme
     * @should not list inaccessible work with open section
     * @should not list hidden work for query without work filter
     * @should reject local parameters in query
     * @should list open works for request without criteria
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records" }, summary = "List records in an ordered collection page, use query parameter for filtering",
            description = "The query, date range, subtheme and access-condition filters are combined into a single Solr query, and"
                    + " first/rows page through the results (100 rows if omitted, at most webapi.maxResultRows). Records this query"
                    + " matches but cannot be rendered as a"
                    + " manifest are silently skipped rather than failing the whole page. An empty, syntactically invalid, or unresolvable"
                    + " sort field is reported as a client error instead of surfacing as an internal one.")
    @ApiResponse(responseCode = "200", description = "Ordered collection page of record manifests", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid query or date parameters")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable or internal error")
    public OrderedCollectionPage<IPresentationModelElement> listManifests(
            @Parameter(description = "filter query") @QueryParam("query") String query,
            @Parameter(description = "Index of the first result to return") @QueryParam("first") final Integer firstRow,
            @Parameter(description = "Number of results to return") @QueryParam("rows") final Integer rows,
            @Parameter(description = "filter for records from this date or later") @QueryParam("start") String start,
            @Parameter(description = "filter for records from this date or earlier") @QueryParam("end") String end,
            @Parameter(description = "filter for records of this subtheme") @QueryParam("subtheme") String subtheme,
            @Parameter(description = "Index fields to sort by, separated by ',' or ';'; each field is either prefixed with '!' for descending"
                    + " order or followed by ' asc' or ' desc' (e.g. 'SORT_YEARPUBLISH desc,SORT_TITLE'). RELEVANCE and RANDOM are accepted"
                    + " as well; other values are answered with 400") @QueryParam("sort") String sort)
            throws IndexUnreachableException, DAOException, PresentationException, URISyntaxException, ViewerConfigurationException,
            IllegalRequestException {

        ClientQueries.requireAllowed(query);
        List<StringPair> sortFields = ClientQueries.sort(sort);
        String finalQuery = createQuery(query, start, end, subtheme);

        IIIFPresentation2ResourceBuilder builder = new IIIFPresentation2ResourceBuilder(urls, servletRequest);

        List<IPresentationModelElement> items;
        try {
            items = builder.getManifestsForQuery(finalQuery, sortFields, firstRow == null ? 0 : firstRow,
                    ResultRowLimits.clamp(rows, DEFAULT_MAX_ROWS));
        } catch (PresentationException e) {
            // The index message can quote the whole query including the access condition, so it is only logged
            if (SolrTools.isQuerySyntaxError(e) || ExceptionUtils.getThrowableList(e)
                    .stream()
                    .anyMatch(t -> t.getMessage() != null && t.getMessage().contains("sort param could not be parsed"))) {
                logger.warn("Records list request rejected by the index: {}", e.getMessage());
                throw new IllegalRequestException(INVALID_REQUEST_MESSAGE);
            }
            logger.error("Records list request failed in the index: {}", e.getMessage());
            throw new PresentationException(INDEX_ERROR_MESSAGE);
        }

        OrderedCollectionPage<IPresentationModelElement> page = new OrderedCollectionPage<>();
        page.setOrderedItems(items);

        return page;
    }

    /**
     * Returns metadata for records matching a statically configured template, one JSON array entry per Solr document that yields at least
     * one configured field.
     *
     * <p>The template name may be a comma-separated list; each named template is looked up, queried and its matches appended to the same
     * response array in turn. A template name that is syntactically valid but not configured results in a not-found response.
     *
     * @param template JSON configuration template name
     * @return {@link Response}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @should render configured template
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_LIST_JSON)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records", "json" }, summary = "List record metadata as JSON. Solr query and field mapping are configured statically.",
            description = "The template name may be a comma-separated list; each named template is looked up, queried and its matches are"
                    + " appended to the same response array in turn. A template name that is syntactically valid but not configured results"
                    + " in a not-found response.")
    @ApiResponse(responseCode = "200", description = "Record metadata as JSON array",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, array = @ArraySchema(schema = @Schema(type = "object"))))
    @ApiResponse(responseCode = "400", description = "Missing template name")
    @ApiResponse(responseCode = "404", description = "Template configuration not found")
    public Response getRecordMetadataAsJson(
            @Parameter(description = "Template name for the JSON configuration",
                    schema = @Schema(pattern = "^[A-Za-z0-9_,.-]+$")) @PathParam("template") String template)
            throws IndexUnreachableException, PresentationException {
        logger.trace("getRecordMetadataAsJson: {}", template);
        if (template == null) {
            return Response.status(Response.Status.BAD_REQUEST.getStatusCode(), "Template name required").build();
        }

        JSONArray jsonArray = new JSONArray();
        String[] templateSplit = template.split(",");
        for (int i = 0; i < templateSplit.length; ++i) {
            if (templateSplit[i] == null) {
                logger.warn("Template name is null");
                continue;
            }
            String t = templateSplit[i].trim();
            JsonMetadataConfiguration config = DataManager.getInstance().getConfiguration().getWebApiFields(t);
            if (config == null) {
                // Template name is syntactically valid but no such configuration exists → 404 (not 400)
                return Response.status(Response.Status.NOT_FOUND.getStatusCode(), "Template configuration not found: " + t).build();
            }

            SolrDocumentList docs =
                    IndexAccess.filtered(servletRequest)
                            .search(SearchHelper.buildFinalQuery(config.getQuery(), false, servletRequest, null), config.getFieldNames());
            logger.trace("{} hits.", docs.size());
            for (SolrDocument doc : docs) {
                JSONObject jsonObj = JsonTools.createJsonObjectFromSolrDoc(doc, config.getFields());
                if (!jsonObj.isEmpty()) {
                    jsonArray.put(jsonObj);
                }
            }
        }

        return Response.ok(jsonArray.toString(), MediaType.APPLICATION_JSON).build();
    }

    /**
     * @param query base Solr query string to filter records
     * @param start start year for date range filter (inclusive)
     * @param end end year for date range filter (inclusive)
     * @param subtheme subtheme discriminator value for filtering
     * @return Generated query
     * @should escape solr special chars in subtheme value
     * @should match all records if no criteria given
     */
    String createQuery(String query, final String start, final String end, String subtheme) {
        String finalQuery = "";
        if (StringUtils.isNotBlank(query)) {
            finalQuery += "+(" + query + ")";
        }
        if (!StringUtils.isAllBlank(start, end)) {
            String s = StringUtils.isNotBlank(start) ? start : "*";
            String e = StringUtils.isNotBlank(end) ? end : "*";
            finalQuery += " +YEAR:[ " + s + " TO " + e + " ]";
        }
        if (StringUtils.isNotBlank(subtheme)) {
            String discriminatorField = DataManager.getInstance().getConfiguration().getSubthemeDiscriminatorField();
            // Escape Solr special characters in the user-supplied subtheme value to prevent Solr query injection
            // and to handle legitimate field values containing whitespace, colons, parentheses, etc.
            finalQuery += " +" + discriminatorField + ":" + ClientUtils.escapeQueryChars(subtheme);
        }
        if (finalQuery.isEmpty()) {
            // The aggregation join groups the query, and a group of negative clauses alone (the scope suffixes) matches nothing
            finalQuery = "+*:*";
        }
        finalQuery += SearchHelper.getScopeSuffixes(false, true, true);

        return finalQuery;
    }

}
