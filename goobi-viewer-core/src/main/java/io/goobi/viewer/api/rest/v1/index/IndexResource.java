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

import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_FIELDS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_QUERY;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_SPATIAL_HEATMAP;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_SPATIAL_SEARCH;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_STATISTICS;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.collections4.ListUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.response.FacetField;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.SolrException;
import org.json.JSONArray;
import org.json.JSONObject;
import org.omnifaces.el.functions.Arrays;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.ClientQueries;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import io.goobi.viewer.api.rest.model.index.SolrFieldInfo;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.JsonTools;
import io.goobi.viewer.controller.ResultRowLimits;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.maps.GeoMapFeature;
import io.goobi.viewer.model.maps.GeoMapFeatureItem;
import io.goobi.viewer.model.maps.SolrSearchScope;
import io.goobi.viewer.model.maps.features.AbstractFeatureDataProvider;
import io.goobi.viewer.model.maps.features.FeatureGenerator;
import io.goobi.viewer.model.maps.features.IFeatureDataProvider;
import io.goobi.viewer.model.maps.features.LabelCreator;
import io.goobi.viewer.model.maps.features.MetadataDocument;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.servlets.IdentifierResolver;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.ServerQuerySignature;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.InternalServerErrorException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;

/**
 * REST resource providing search, field information, and statistical queries against the Solr index.
 *
 * @author Florian Alpers
 */
@Path(INDEX)
@CORSBinding
@ViewerRestServiceBinding
public class IndexResource {

    private static final Logger logger = LogManager.getLogger(IndexResource.class);

    /** Answer to a query Solr rejects or cannot run; the Solr message is not repeated because it can contain the query. */
    private static final String INVALID_QUERY = "Invalid query";

    /** Answer to a heatmap or feature query Solr rejects; the Solr message is not repeated because it contains the query. */
    private static final String INVALID_FIELD_OR_QUERY = "Invalid Solr field or query";

    /**
     * Snapshot of the computed Solr field list together with its expiry timestamp. Held in a volatile static reference because the JAX-RS resource is
     * instantiated per request — the cache must live across requests.
     */
    private record CachedFieldInfo(List<SolrFieldInfo> value, long expiresAtMillis) {
    }

    private static volatile CachedFieldInfo cachedFieldInfo; //NOSONAR S3077: DCL; CachedFieldInfo record is immutable and safely published

    /**
     * TTL for the {@link #cachedFieldInfo} snapshot. Hard-coded because Solr field schemas change rarely (only with redeployments) and the endpoint
     * is otherwise a cheap DoS vector for unauthenticated callers. Five minutes balances staleness after a schema update against repeated full-field
     * recomputation.
     */
    private static final long INDEX_FIELDS_CACHE_TTL_MILLIS = TimeUnit.MINUTES.toMillis(5);

    /**
     * Test-only hook to drop the cached snapshot so unit tests start from a clean state. Visible to tests in the same package via package-private
     * access.
     */
    static void invalidateAllIndexFieldsCacheForTesting() {
        cachedFieldInfo = null;
    }

    //limits of hits per clickable marker. This does not affect the number of total hits found by the heatmap
    private static final int MAX_RECORD_HITS = 50_000;

    /**
     * Allow-list pattern for the {@code region} query parameter of the spatial search/heatmap endpoints. Accepts only the characters needed by WKT
     * range literals (e.g. {@code ["-180 -90" TO "180 90"]}) and WKT shape literals ({@code POINT(...)}, {@code POLYGON(...)},
     * {@code MULTIPOLYGON(...)}). The letter set is the union of letters appearing in {@code POLYGON}, {@code POINT}, {@code MULTIPOLYGON} and
     * {@code TO}; this excludes characters Solr query syntax needs for local-param ({@code {}!}), boolean ({@code OR}, {@code AND} — the letters
     * {@code R}, {@code A}, {@code D} are not in the allow-list), wildcard ({@code *}) or field-name injection ({@code :}).
     */
    private static final Pattern WKT_REGION_PATTERN = Pattern.compile("^[\\s\\[\\]\",.\\-+0-9()PONLYGITMU]*$");

    /** Matches a WKT range literal such as {@code ["-180 -90" TO "180 90"]}; groups are minX, minY, maxX, maxY. */
    private static final Pattern WKT_RANGE_PATTERN = Pattern.compile(
            "^\\s*\\[\\s*\"\\s*([-+]?[0-9.]+)\\s+([-+]?[0-9.]+)\\s*\"\\s+TO\\s+\"\\s*([-+]?[0-9.]+)\\s+([-+]?[0-9.]+)\\s*\"\\s*\\]\\s*$");

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    /**
     * Returns the number of indexed records matching an optional Solr query.
     *
     * <p>Without a query, only top-level work records ({@code ISWORK:*}) are counted; supplying a query replaces that
     * restriction rather than narrowing it, and either way the caller's access-condition suffixes are always applied.
     *
     * @param query optional Solr query to filter counted records
     * @return Indexed records statistics as JSON
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IllegalRequestException if the query contains non-ASCII characters or has invalid Solr syntax
     * @should count accessible works of collection
     * @should reject local parameters in query
     */
    @GET
    @Path(INDEX_STATISTICS)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(
            tags = { "index" },
            summary = "Statistics about indexed records",
            description = "Without a query, only top-level work records are counted; supplying a query replaces that"
                    + " restriction rather than narrowing it, and either way the caller's access-condition suffixes are always"
                    + " applied. The query must consist of printable ASCII characters, and Solr syntax errors are rejected as an"
                    + " invalid request.")
    @ApiResponse(responseCode = "200", description = "JSON object with record count statistics",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "400", description = "Invalid Solr query syntax")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public String getStatistics(
            @Parameter(description = "Solr query to filter results (optional)",
                    schema = @Schema(pattern = "^[ -~]*$")) @QueryParam("query") final String query)
            throws IndexUnreachableException, PresentationException, IllegalRequestException {

        // Enforce the documented pattern: only printable ASCII (0x20–0x7E). Non-ASCII and
        // control characters could cause Solr parse errors or unexpected Lucene behavior.
        if (query != null && !query.matches("[ -~]*")) {
            throw new IllegalRequestException("Query must contain only printable ASCII characters");
        }
        ClientQueries.requireAllowed(query);
        String useQuery = query;
        // Treat empty/blank string same as null to avoid Solr syntax error from "+()".
        if (StringUtils.isBlank(useQuery)) {
            useQuery = "+(ISWORK:*) ";
        } else {
            useQuery = String.format("+(%s)", useQuery);
        }

        String finalQuery =
                new StringBuilder().append(useQuery).append(SearchHelper.getScopeSuffixes(false, true, true)).toString();
        long count;
        try {
            count = IndexAccess.filtered(servletRequest).search(finalQuery, 0, 0, null, null, null).getResults().getNumFound();
        } catch (PresentationException e) {
            // Invalid query syntax (e.g. bare ")" or unknown field) causes Solr to reject the request.
            if (SolrTools.isQuerySyntaxError(e)) {
                logger.debug("Solr rejected the count query: {}", e.getMessage());
                throw new IllegalRequestException(INVALID_QUERY);
            }
            throw e;
        }
        JSONObject json = new JSONObject();
        json.put("count", count);
        return json.toString();
    }

    /**
     * Executes a caller-supplied Solr query against the index and returns matching records as JSON.
     *
     * <p>Result and facet field names are validated against a Solr field-identifier pattern. An omitted {@code resultFields} or
     * {@code facetFields} property is treated as an empty list; only an explicit JSON {@code null} and malformed field names are
     * rejected. Setting {@code randomize} discards any configured sort fields in favor of a random sort field, and setting
     * {@code includeChildHits} aggregates matching child documents under their top-level structure and expands them into the
     * response via Solr's expand mechanism. The number of returned records is limited to the configured maximum result rows; an omitted or
     * negative {@code count} returns that maximum.
     *
     * @param params query parameters including query, sort, facet, and result field configuration
     * @return Records as JSON
     * @throws IndexUnreachableException if the Solr index is unreachable
     * @throws ViewerConfigurationException if the viewer configuration needed to build the JSON records cannot be read
     * @throws DAOException if license types cannot be read from the database
     * @throws IllegalRequestException if the query is invalid or carries local parameters, or facetFields/resultFields is an explicit null
     *             or contains an invalid field name
     * @should reject local parameters
     * @should limit count to configured maximum
     * @should sort by year ascending and descending
     * @should page without overlap
     * @should not return children without include child hits
     * @should list only accessible works per scenario
     * @should return open children with include child hits
     * @should find expected works for query syntax
     * @should not return inaccessible work with open section
     * @should not return inaccessible children
     * @should keep client text inside the embedded aggregation join
     * @should answer a query that cannot be run without the message of the index
     */
    @POST
    @CORSBinding
    @Path(INDEX_QUERY)
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(
            tags = { "index" },
            summary = "Post a query directly to the Solr index",
            description = "Result and facet field names are validated against a Solr field-identifier pattern. An omitted"
                    + " resultFields or facetFields property is treated as an empty list; only an explicit null and malformed"
                    + " field names are rejected. Setting 'randomize' discards any configured sort fields in favor of a random"
                    + " sort field, and setting 'includeChildHits' aggregates matching child documents under their top-level"
                    + " structure via Solr's expand mechanism.")
    @ApiResponse(responseCode = "200", description = "JSON object with matched documents and optional facets",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "400", description = "Illegal query or query parameters")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public String getRecordsForQuery(RecordsRequestParameters params)
            throws IndexUnreachableException, ViewerConfigurationException, DAOException, IllegalRequestException {
        JSONObject ret = new JSONObject();
        if (params == null || params.getQuery() == null) {
            ret.put("status", HttpServletResponse.SC_BAD_REQUEST);
            ret.put("message", "Invalid JSON request object");
            return ret.toString();
        }
        ClientQueries.requireAllowed(params.getQuery());

        IndexAccess index = IndexAccess.filtered(servletRequest);
        SearchAggregationType aggregationType =
                params.isIncludeChildHits() ? SearchAggregationType.AGGREGATE_TO_TOPSTRUCT : SearchAggregationType.NO_AGGREGATION;
        String query = SearchHelper.buildFinalQuery(index, params.getQuery(), params.isBoostTopLevelDocstructs(), aggregationType);

        logger.trace("query: {}", query);

        // An omitted or negative count used to mean "all hits"; it now means the configured maximum result rows
        int count = ResultRowLimits.clamp(params.getCount(), ResultRowLimits.getMaxRows());

        List<StringPair> sortFieldList = new ArrayList<>();
        for (String sortField : params.getSortFields()) {
            if (StringUtils.isNotEmpty(sortField)) {
                sortFieldList.add(new StringPair(sortField, params.getSortOrder()));
            }
        }
        if (params.isRandomize()) {
            sortFieldList.clear();
            sortFieldList.add(new StringPair(SolrTools.generateRandomSortField(), ("desc".equals(params.getSortOrder()) ? "desc" : "asc")));
        }
        try {
            List<String> fieldList = params.getResultFields();

            // Validate facetFields: the schema defines this as an array of strings (not nullable).
            // Reject if the field itself is null, contains null items, or contains strings that
            // are not valid Solr field name identifiers (which would cause a Solr syntax error).
            List<String> facetFields = params.getFacetFields();
            if (facetFields == null) {
                throw new IllegalRequestException("facetFields must be an array, not null");
            }
            for (String field : facetFields) {
                if (field == null) {
                    throw new IllegalRequestException("facetFields must not contain null items");
                }
                // Solr field names are identifiers: letters/digits/underscores, optional wildcard '*'
                if (!field.matches("[A-Za-z][A-Za-z0-9_]*\\*?")) {
                    throw new IllegalRequestException("Invalid facet field name: '" + field + "'");
                }
            }

            // Validate resultFields: reject null list, null items, empty strings, and values that
            // are not valid Solr field name identifiers (which could cause a 500 when Solr receives
            // invalid field names like surrogates, control characters, or empty strings).
            if (fieldList == null) {
                throw new IllegalRequestException("resultFields must be an array, not null");
            }
            for (String field : fieldList) {
                if (field == null) {
                    throw new IllegalRequestException("resultFields must not contain null items");
                }
                if (field.isEmpty()) {
                    throw new IllegalRequestException("resultFields must not contain empty strings");
                }
                // Solr field names are identifiers: letters/digits/underscores, optional wildcard '*'
                if (!field.matches("[A-Za-z][A-Za-z0-9_]*\\*?")) {
                    throw new IllegalRequestException("Invalid result field name: '"
                            + field.replaceAll("[\\p{Cc}\\p{Cs}]", "?") + "'");
                }
            }

            Map<String, String> paramMap = null;
            if (params.isIncludeChildHits()) {
                // Child hits must pass the same filters as the main query (e.g. the annotation status filter), so the expand query is built
                // like in Search; expand.fq is cleared in getExpandQueryParams
                paramMap = SearchHelper
                        .getExpandQueryParams(SearchHelper.buildFinalQuery(params.getQuery(), false, SearchAggregationType.NO_AGGREGATION));
            }
            QueryResponse response = index.search(query, params.getOffset(), count, sortFieldList, facetFields, fieldList,
                    SearchHelper.getAggregationScopeFilterQueries(aggregationType), paramMap);

            JSONObject object = new JSONObject();
            object.put("numFound", response.getResults().getNumFound());
            object.put("docs", getQueryResults(params, response));
            getFacetResults(response).ifPresent(facets -> object.put("facets", facets));

            return object.toString();
        } catch (PresentationException e) {
            logger.debug("The query could not be run: {}", e.getMessage());
            throw new IllegalRequestException(INVALID_QUERY);
        }
    }

    /**
     *
     * @return List<SolrFieldInfo>
     * @throws IOException if an I/O error occurs
     * @should serve repeat requests from cache within ttl
     */
    @GET
    @Path(INDEX_FIELDS)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Retrieves a JSON list of all existing Solr fields.",
            description = "The response is cached server-side for 5 minutes; updates to the Solr"
                    + " schema may take up to that long to become visible here.",
            tags = { "index" })
    @ApiResponse(responseCode = "200", description = "JSON array of Solr field metadata", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public List<SolrFieldInfo> getAllIndexFields() throws IOException {
        logger.trace("getAllIndexFields");
        try {
            long now = System.currentTimeMillis();
            CachedFieldInfo snapshot = cachedFieldInfo;
            if (snapshot != null && snapshot.expiresAtMillis() > now) {
                return snapshot.value();
            }
            // Single-flight recompute: synchronizing on the class lock makes concurrent
            // expiry-storm requests share a single Solr+i18n round-trip instead of fanning
            // out. Trade-off: callers wait while the cold-cache compute (a few hundred ms
            // for typical schemas) runs. Acceptable for an endpoint with a 5-minute cache.
            synchronized (IndexResource.class) {
                // Re-check inside the lock — another thread may have populated the cache.
                snapshot = cachedFieldInfo;
                if (snapshot != null && snapshot.expiresAtMillis() > now) {
                    return snapshot.value();
                }
                List<SolrFieldInfo> fresh = collectFieldInfo();
                cachedFieldInfo = new CachedFieldInfo(fresh, now + INDEX_FIELDS_CACHE_TTL_MILLIS);
                return fresh;
            }
        } catch (IndexUnreachableException e) {
            logger.error(e.getMessage());
            throw new InternalServerErrorException(e.getMessage());
        }
    }

    /**
     * Returns a heatmap over matching geospatial search results for the given Solr field.
     *
     * <p>The result excludes polygon coordinate documents ({@code MD_GEOJSON_POLYGON}, {@code MD_GPS_POLYGON}) so a heatmap
     * over point data does not saturate, and always applies the caller's access condition as a separate filter query. A
     * {@code query} or {@code facetQuery} with local parameters is accepted only together with the {@link ServerQuerySignature} the server
     * rendered for it; an aggregation join in it is rebuilt with the access condition inside. The response is cacheable per client for 5
     * minutes.
     *
     * @param solrField Solr field containing spatial coordinate data
     * @param wktRegion WKT coordinate string restricting the search area
     * @param filterQuery additional Solr query to filter results
     * @param facetQuery facetting expression applied to heatmap results
     * @param gridLevel heatmap grid resolution level
     * @param querySignature signature of a server-built filterQuery; may be null
     * @param facetQuerySignature signature of a server-built facetQuery; may be null
     * @return Heatmap as {@link String}
     * @throws IndexUnreachableException if the Solr index is unreachable
     * @throws IllegalRequestException if solrField, the region parameter, or gridLevel is invalid, or an unsigned query carries local
     *             parameters
     * @throws ContentNotFoundException if the given Solr field does not exist in the index
     * @should return 400 when invalid solr field
     * @should rebuild every aggregation join with the access condition
     * @should accept signed server expressions
     * @should reject unsigned or altered expressions with local parameters
     * @should accept unsigned plain queries
     * @should answer a query Solr rejects without repeating it
     */
    @GET
    @Path(INDEX_SPATIAL_HEATMAP)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Returns a heatmap of geospatial search results", tags = { "index" },
            description = "Polygon coordinate documents are excluded so point-based heatmaps do not saturate. The response is"
                    + " cacheable per client for 5 minutes.")
    @ApiResponse(responseCode = "200", description = "JSON heatmap data for the given spatial query",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "400", description = "Invalid heatmap parameters or Solr field name format")
    @ApiResponse(responseCode = "404", description = "Solr field not found in index")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public String getHeatmap(
            @Parameter(description = "Solr field containing spatial coordinates",
                    schema = @Schema(pattern = "^[A-Za-z_][A-Za-z0-9_]*$")) @PathParam("solrField") String solrField,
            @Parameter(description = "Coordinate string in WKT format describing the area within which to search. If not given, assumed to contain"
                    + " the whole world") @QueryParam("region") @DefaultValue("[\"-180 -90\" TO \"180 90\"]") String wktRegion,
            // Restrict query to printable ASCII to prevent unicode from causing Solr parse errors.
            // When omitted or empty, defaults to "*:*" (match everything).
            @Parameter(description = "Additional query to filter results by",
                    schema = @Schema(pattern = "^[ -~]*$")) @QueryParam("query") @DefaultValue("*:*") String filterQuery,
            @Parameter(description = "Facetting to be applied to results",
                    schema = @Schema(pattern = "^[ -~]*$")) @QueryParam("facetQuery") @DefaultValue("") String facetQuery,
            // Minimum of 1: HeatmapFacetMap.setGridLevel() throws IllegalArgumentException for 0 or negative values.
            // Maximum of 2^31-1 because gridLevel is stored as Java int; larger values overflow and cause a 400.
            @Parameter(description = "The granularity of each grid cell (minimum: 1)",
                    schema = @Schema(type = "integer", minimum = "1", maximum = "2147483647")) @QueryParam("gridLevel") Integer gridLevel,
            @Parameter(description = "Signature the server rendered for a query it built") @QueryParam("querySignature") String querySignature,
            @Parameter(description = "Signature the server rendered for a facet query it built") @QueryParam("facetQuerySignature")
            String facetQuerySignature)
            throws IndexUnreachableException, IllegalRequestException, ContentNotFoundException {
        // Validate solrField before sending to Solr: an invalid name (e.g. "0") causes an
        // unhandled exception deep in the Solr client that surfaces as HTTP 500.
        // Solr field names must start with a letter or underscore and contain only
        // letters, digits, and underscores.
        if (solrField == null || !solrField.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalRequestException("Not a valid Solr field name: " + solrField);
        }
        // Validate region against a strict WKT allow-list. wktRegion is passed to
        // HeatmapFacetMap.setRegionQuery and must not carry Solr-syntax characters.
        if (wktRegion != null && !WKT_REGION_PATTERN.matcher(wktRegion).matches()) {
            throw new IllegalRequestException("region parameter contains characters not allowed in WKT syntax");
        }
        if (isEmptyWktRange(wktRegion)) {
            throw new IllegalRequestException("region parameter must span an area with positive width and height");
        }
        servletResponse.setHeader("Cache-Control", "private, max-age=300");
        servletResponse.setHeader("Vary", "Cookie");

        // A leading Solr local param must stay at the very start of the query string, so the query must NOT be
        // wrapped in "+(...)" — doing so turns "{!join ...}" into an embedded (illegal) local
        // param and Solr rejects it with a 400. When query is blank (e.g. ?query=), default to
        // "*:*" to avoid an empty main query.
        String receivedQuery = StringUtils.isBlank(filterQuery) ? "*:*" : filterQuery;
        // Client query text may span several lines; the index access accepts only plain spaces outside phrases
        String mainQuery = QueryInput.withPlainSpaces(
                SolrTools.cleanUpQuery(checkedQuery(receivedQuery, querySignature, StringTools.unescapeCriticalUrlChracters(receivedQuery))));
        String plainFacetQuery = QueryInput.withPlainSpaces(checkedQuery(facetQuery, facetQuerySignature, facetQuery));

        // An aggregation join from the request is rebuilt by IndexAccess, which places the access condition inside the join
        IndexAccess index = IndexAccess.filtered(servletRequest);
        if (mainQuery.contains(SearchHelper.AGGREGATION_QUERY_PREFIX)) {
            mainQuery = index.aggregatedQuery(mainQuery, false);
        }

        // Exclude polygon docs (otherwise the heatmap saturates) and apply the scope suffixes as a
        // *filter query*. The access condition is a separate filter query added by IndexAccess, so
        // both constraints hold even when mainQuery is a "{!join ...}".
        // Any user facetQuery is ANDed in as a further filter clause; getHeatMap() runs
        // cleanUpQuery over the whole filter string.
        StringBuilder resultFilter = new StringBuilder()
                .append("+(*:* -MD_GEOJSON_POLYGON:* -MD_GPS_POLYGON:*)")
                .append(SearchHelper.getScopeSuffixes(false, true, true));
        if (org.apache.commons.lang3.StringUtils.isNotBlank(plainFacetQuery)) {
            resultFilter.append(" +(").append(plainFacetQuery).append(')');
        }
        try {
            return index.getHeatMap(solrField, wktRegion, mainQuery, resultFilter.toString(), gridLevel);
        } catch (IllegalArgumentException e) {
            // HeatmapFacetMap.setGridLevel() throws IllegalArgumentException for out-of-range values
            throw new IllegalRequestException("Invalid heatmap parameters: " + e.getMessage());
        } catch (IndexUnreachableException e) {
            // Solr rejects unknown field names with RemoteSolrException wrapped in IndexUnreachableException.
            // Undefined/unknown fields → 404 (the resource doesn't exist); other syntax errors → 400.
            if (SolrTools.isQuerySyntaxError(e)) {
                if (e.getMessage() != null
                        && (e.getMessage().contains("undefined field") || e.getMessage().contains("field can't be found"))) {
                    throw new ContentNotFoundException("Solr field not found in index: " + solrField);
                }
                logger.debug("Solr rejected the heatmap or feature query: {}", e.getMessage());
                throw new IllegalRequestException(INVALID_FIELD_OR_QUERY);
            }
            throw e;
        }

    }

    /**
     * Returns the expression the endpoint uses for a received query parameter.
     *
     * <p>If the received value carries a valid {@link ServerQuerySignature}, the server built it and the expression is returned as it is.
     * Otherwise it is client input and must not carry local parameters.
     *
     * @param received parameter value as received (URL-decoded); may be null
     * @param signature signature sent along with the parameter; may be null
     * @param expression expression derived from the received value that the endpoint uses
     * @return expression
     * @throws IllegalRequestException if the value is unsigned and the expression carries local parameters
     */
    static String checkedQuery(String received, String signature, String expression) throws IllegalRequestException {
        if (ServerQuerySignature.isValid(received, signature)) {
            return expression;
        }
        ClientQueries.requireAllowed(expression);
        return expression;
    }

    /**
     * Checks whether the given region is a WKT range literal whose box has no width or no height.
     *
     * <p>A lower-left x greater than the upper-right x is a valid box crossing the antimeridian, so only equality counts as empty for x.
     *
     * @param wktRegion region parameter
     * @return true if wktRegion is a range literal with zero width or zero (or negative) height; false otherwise
     * @should return true for range with zero area
     * @should return false for range with positive area
     * @should return false for non-range region
     */
    static boolean isEmptyWktRange(String wktRegion) {
        if (wktRegion == null) {
            return false;
        }
        Matcher m = WKT_RANGE_PATTERN.matcher(wktRegion);
        if (!m.matches()) {
            return false;
        }
        try {
            double minX = Double.parseDouble(m.group(1));
            double minY = Double.parseDouble(m.group(2));
            double maxX = Double.parseDouble(m.group(3));
            double maxY = Double.parseDouble(m.group(4));
            return maxX == minX || maxY <= minY;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Returns matching records or docstructs as GeoJSON feature objects for the given spatial field.
     *
     * <p>{@code region} restricts the search area to a WKT range (the whole world by default), {@code query} adds further
     * filter criteria, and {@code facetQuery} narrows which documents contribute coordinates; for some query forms
     * {@code region} is ignored once {@code facetQuery} is set. Up to
     * 50,000 matching hits are evaluated and grouped by {@code searchScope} ({@code RECORDS}, {@code DOCSTRUCTS}, or
     * {@code METADATA}; {@code RECORDS} by default), one feature per coordinate and label, labelled from {@code labelField}. A query
     * built by the aggregated search-results view is detected and re-scoped to {@code METADATA} automatically.
     *
     * @param solrField Solr field containing spatial coordinate data
     * @param wktRegion WKT coordinate string restricting the search area
     * @param filterQuery additional Solr query to filter results
     * @param facetQuery facetting expression applied to which documents contribute coordinates
     * @param labelField the Solr field to be used as label for each feature
     * @param searchScope the scope of documents to search in. One of 'RECORDS', 'DOCSTRUCTS' and 'METADATA'
     * @param querySignature signature of a server-built filterQuery; may be null
     * @param facetQuerySignature signature of a server-built facetQuery; may be null
     * @return the matching features as a JSON array string in GeoJSON format
     * @throws IndexUnreachableException if the Solr index is unreachable
     * @throws PresentationException if the Solr request fails for a reason other than a query syntax error
     * @throws IllegalRequestException if solrField or the region parameter is malformed, or an unsigned query carries local parameters
     * @throws ContentNotFoundException if the given Solr field does not exist in the index
     * @should reject unsigned expressions with local parameters
     */
    @GET
    @Path(INDEX_SPATIAL_SEARCH)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Returns results of a geospatial search as GeoJson objects", tags = { "index" },
            description = "The region, query, and facetQuery parameters combine to select which documents contribute"
                    + " coordinates, up to 50,000 matching hits; the search scope defaults to 'RECORDS' and results are grouped"
                    + " into one feature per coordinate and label, labelled from the given labelField.")
    @ApiResponse(responseCode = "200", description = "JSON array of GeoJSON feature objects",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, array = @ArraySchema(schema = @Schema(type = "object"))))
    @ApiResponse(responseCode = "400", description = "Invalid Solr field name format or query syntax")
    @ApiResponse(responseCode = "404", description = "Solr field not found in index")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public String getGeoJsonResuls(
            @Parameter(description = "Solr field containing spatial coordinates",
                    schema = @Schema(pattern = "^[A-Za-z_][A-Za-z0-9_]*$")) @PathParam("solrField") String solrField,
            @Parameter(
                    description = "Coordinate string in WKT format describing the area within which to search. If not given, assumed to contain"
                            + " the whole world") @QueryParam("region") @DefaultValue("[\"-180 -90\" TO \"180 90\"]") String wktRegion,
            // Restrict query to printable ASCII to prevent unicode from causing Solr parse errors.
            @Parameter(description = "Additional query to filter results by",
                    schema = @Schema(pattern = "^[ -~]*$")) @QueryParam("query") @DefaultValue("*:*") String filterQuery,
            @Parameter(description = "Facetting to be applied to results",
                    schema = @Schema(pattern = "^[ -~]*$")) @QueryParam("facetQuery") @DefaultValue("") String facetQuery,
            @Parameter(description = "The Solr field to be used as label for each feature") @QueryParam("labelField") String labelField,
            @Parameter(description = "The scope of documents to search in. "
                    + "One of 'RECORDS', 'DOCSTRUCTS' and 'METADATA'") @QueryParam("scope") String searchScope,
            @Parameter(description = "Signature the server rendered for a query it built") @QueryParam("querySignature") String querySignature,
            @Parameter(description = "Signature the server rendered for a facet query it built") @QueryParam("facetQuerySignature")
            String facetQuerySignature)
            throws IndexUnreachableException, PresentationException, IllegalRequestException, ContentNotFoundException {
        // Validate solrField before sending to Solr: an invalid name (e.g. "0") causes an
        // unhandled exception deep in the Solr client that surfaces as HTTP 500.
        // Solr field names must start with a letter or underscore and contain only
        // letters, digits, and underscores.
        if (solrField == null || !solrField.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalRequestException("Not a valid Solr field name: " + solrField);
        }
        // Validate region against a strict WKT allow-list. The value is later concatenated
        // into the Solr query string by raw String.replace, so any Solr-syntax character
        // ('{', '}', '*', ':', etc.) reaching the composition would enable query injection.
        if (wktRegion != null && !WKT_REGION_PATTERN.matcher(wktRegion).matches()) {
            throw new IllegalRequestException("region parameter contains characters not allowed in WKT syntax");
        }
        servletResponse.setHeader("Cache-Control", "private, max-age=300");
        servletResponse.setHeader("Vary", "Cookie");

        // Client query text may span several lines; the index access accepts only plain spaces outside phrases
        String finalQuery = QueryInput.withPlainSpaces(
                SolrTools.cleanUpQuery(checkedQuery(filterQuery, querySignature, StringTools.unescapeCriticalUrlChracters(filterQuery))));
        String plainFacetQuery = QueryInput.withPlainSpaces(checkedQuery(facetQuery, facetQuerySignature, facetQuery));

        String coordQuery = "*:*";
        if (!finalQuery.startsWith("{!join")) { //NOSONAR - filterQuery carries a @DefaultValue, so cleanUpQuery never returns null
            finalQuery =
                    new StringBuilder()
                            .append(finalQuery)
                            .append(" +({wktField}:{wktCoords}) ".replace("{wktField}", solrField).replace("{wktCoords}", wktRegion))
                            .append(SearchHelper.getScopeSuffixes(false, true, true))
                            .toString();
            if (StringUtils.isNotBlank(plainFacetQuery)) {
                coordQuery = plainFacetQuery;
            }
        } else if (StringUtils.isBlank(plainFacetQuery)) {
            coordQuery = "{wktField}:{wktCoords}".replace("{wktField}", solrField).replace("{wktCoords}", wktRegion);
        } else {
            coordQuery = plainFacetQuery;
        }

        Collection<GeoMapFeature> features;
        try {
            features = createFeatures(StringUtils.isBlank(finalQuery) ? "*:*" : finalQuery, coordQuery, labelField, searchScope);
        } catch (PresentationException e) {
            // Solr rejects unknown field names or bad queries via RemoteSolrException → PresentationException.
            // Undefined/unknown fields → 404; other syntax errors → 400.
            if (SolrTools.isQuerySyntaxError(e)) {
                if (e.getMessage() != null
                        && (e.getMessage().contains("undefined field") || e.getMessage().contains("field can't be found"))) {
                    throw new ContentNotFoundException("Solr field not found in index: " + solrField);
                }
                logger.debug("Solr rejected the heatmap or feature query: {}", e.getMessage());
                throw new IllegalRequestException(INVALID_FIELD_OR_QUERY);
            }
            throw e;
        } catch (IndexUnreachableException e) {
            if (SolrTools.isQuerySyntaxError(e)) {
                if (e.getMessage() != null
                        && (e.getMessage().contains("undefined field") || e.getMessage().contains("field can't be found"))) {
                    throw new ContentNotFoundException("Solr field not found in index: " + solrField);
                }
                logger.debug("Solr rejected the heatmap or feature query: {}", e.getMessage());
                throw new IllegalRequestException(INVALID_FIELD_OR_QUERY);
            }
            throw e;
        }

        String objects = features
                .stream()
                .map(GeoMapFeature::getJsonObject)
                .map(Object::toString)
                .collect(Collectors.joining(","));
        return "[" + objects + "]";
    }

    protected synchronized Collection<GeoMapFeature> createFeatures(String query, String coordinateQuery, String labelConfig, String searchScope)
            throws PresentationException, IndexUnreachableException {

        // If the query already carries a join prefix (e.g. from a search-results page), strip it
        // and fall back to RECORDS scope. The data providers add their own join internally, so a
        // nested join would produce invalid Solr syntax and a 400 error.
        String effectiveQuery = query;
        String effectiveScope = searchScope;
        if (query.startsWith(SearchHelper.AGGREGATION_QUERY_PREFIX)) {
            effectiveQuery = query.substring(SearchHelper.AGGREGATION_QUERY_PREFIX.length());
            effectiveScope = SolrSearchScope.METADATA.name();
        }

        String finalQuery = "+(%s) +(%s)".formatted(effectiveQuery, coordinateQuery);

        LabelCreator markerLabels =
                new LabelCreator(DataManager.getInstance().getConfiguration().getMetadataTemplates(getMarkerMetadataList(labelConfig)), "");
        LabelCreator itemLabels =
                new LabelCreator(DataManager.getInstance().getConfiguration().getMetadataTemplates(getItemMetadataList(labelConfig)), "");
        List<String> coordinateFields = DataManager.getInstance().getConfiguration().getGeoMapMarkerFields();

        SolrSearchScope scope = SolrSearchScope.RECORDS;
        if (StringUtils.isNotBlank(effectiveScope) && Arrays.contains(SolrSearchScope.values(), effectiveScope.toUpperCase())) {
            scope = SolrSearchScope.valueOf(effectiveScope.toUpperCase());
        }

        List<MetadataDocument> hits;
        try {
            IFeatureDataProvider queryGenerator =
                    AbstractFeatureDataProvider.getDataProvider(scope,
                            ListUtils.union(coordinateFields, ListUtils.union(markerLabels.getFieldsToQuery(), itemLabels.getFieldsToQuery())),
                            IndexAccess.filtered(servletRequest));
            hits = queryGenerator.getResults(finalQuery, MAX_RECORD_HITS);
        } catch (SolrException e) {
            throw new IndexUnreachableException("SOLR communication failed:" + e.toString());
        }
        FeatureGenerator featureGenerator = new FeatureGenerator(coordinateFields, Collections.emptyList(), markerLabels, itemLabels);

        Collection<GeoMapFeature> featuresFromSolr = new ArrayList<>();
        for (MetadataDocument hit : hits) {
            Collection<GeoMapFeature> features = featureGenerator.getFeatures(hit, scope);
            featuresFromSolr.addAll(features);
        }

        Collection<GeoMapFeature> combinedFeatures = combineFeatures(featuresFromSolr);

        return combinedFeatures;
    }

    private Collection<GeoMapFeature> combineFeatures(Collection<GeoMapFeature> singleFeatures) {
        Map<GeoMapFeature, List<GeoMapFeature>> featureMap = singleFeatures.stream().collect(Collectors.groupingBy(Function.identity()));
        Collection<GeoMapFeature> features = new ArrayList<>();
        for (Entry<GeoMapFeature, List<GeoMapFeature>> entry : featureMap.entrySet()) {
            GeoMapFeature feature = entry.getKey();
            Collection<GeoMapFeatureItem> items = entry.getValue().stream().flatMap(f -> f.getItems().stream()).toList();
            feature.setItems(items);
            feature.setCount(items.size());
            if (feature.getItems().size() == 1) {
                feature.getItems().stream().findAny().map(item -> item.getLink()).ifPresent(link -> feature.setLink(link));
            }
            features.add(feature);
        }
        return features;
    }

    public String getMarkerMetadataList(String config) {
        return DataManager.getInstance().getConfiguration().getMetadataListForGeomapMarkerConfig(config);
    }

    public String getItemMetadataList(String config) {
        return DataManager.getInstance().getConfiguration().getMetadataListForGeomapItemConfig(config);
    }

    private static Optional<JSONArray> getFacetResults(QueryResponse response) {
        List<FacetField> facetFields = response.getFacetFields();
        if (facetFields != null && !facetFields.isEmpty()) {
            JSONArray facets = new JSONArray();
            facetFields.forEach(ff -> {
                JSONObject facet = new JSONObject();
                facets.put(facet);
                String facetName = ff.getName();
                int facetCount = ff.getValueCount();
                facet.put("field", facetName);
                facet.put("count", facetCount);
                JSONArray facetList = new JSONArray();
                facet.put("values", facetList);
                ff.getValues().forEach(c -> {
                    String value = c.getName();
                    long num = c.getCount();
                    JSONObject countObject = new JSONObject();
                    countObject.put("value", value);
                    countObject.put("count", num);
                    facetList.put(countObject);
                });
            });
            return Optional.of(facets);
        }
        return Optional.empty();
    }

    /**
     *
     * @param params original request parameters controlling output format and language
     * @param response Solr query response containing matched documents
     * @return {@link JSONArray} with query results
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws DAOException if a database error occurs
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    private JSONArray getQueryResults(RecordsRequestParameters params, QueryResponse response)
            throws IndexUnreachableException, PresentationException, DAOException, ViewerConfigurationException {
        SolrDocumentList result = response.getResults();
        Map<String, SolrDocumentList> expanded = response.getExpandedResults();
        logger.trace("hits: {}", result.size());
        JSONArray jsonArray = null;
        if (params.getJsonFormat() != null) {
            if ("datecentric".equals(params.getJsonFormat())) {
                jsonArray = JsonTools.getDateCentricRecordJsonArray(result, servletRequest);
            } else {
                jsonArray = JsonTools.getRecordJsonArray(result, expanded, servletRequest, params.getLanguage());
            }
        } else {
            jsonArray = JsonTools.getRecordJsonArray(result, expanded, servletRequest, params.getLanguage());
        }
        if (jsonArray == null) {
            jsonArray = new JSONArray();
        }
        if (params.isResolveRecordUrl()) {
            for (int i = 0; i < result.size() && i < jsonArray.length(); i++) {
                jsonArray.getJSONObject(i).put("url", IdentifierResolver.constructUrl(result.get(i), false));
            }
        }
        return jsonArray;
    }

    /**
     *
     * @return List<SolrFieldInfo>
     * @throws DAOException if a database error occurs
     * @should create list correctly
     */
    static List<SolrFieldInfo> collectFieldInfo() throws IndexUnreachableException {
        List<String> fieldNames = IndexAccess.unrestricted(UnrestrictedUse.SCHEMA).getAllFieldNames();
        if (fieldNames == null) {
            return Collections.emptyList();
        }
        logger.trace("{} field names collectied", fieldNames.size());
        Collections.sort(fieldNames);

        Set<String> reference = new HashSet<>(fieldNames);
        List<SolrFieldInfo> ret = new ArrayList<>();
        for (String fieldName : fieldNames) {
            if (fieldName.startsWith("SORT_") || fieldName.startsWith("FACET_") || fieldName.endsWith("_UNTOKENIZED")) {
                continue;
            }

            SolrFieldInfo sfi = new SolrFieldInfo(fieldName);
            ret.add(sfi);

            sfi.setStored(!SolrConstants.FULLTEXT.equals(fieldName)); // All fields except for FULLTEXT are stored

            String sortFieldName = SearchHelper.sortifyField(fieldName);
            if (!sortFieldName.equals(fieldName) && reference.contains(sortFieldName)) {
                sfi.setSortField(sortFieldName);
            }
            String facetFieldName = SearchHelper.facetifyField(fieldName);
            if (!facetFieldName.equals(fieldName) && reference.contains(facetFieldName)) {
                sfi.setFacetField(facetFieldName);
            }
            String boolFieldName = SearchHelper.boolifyField(fieldName);
            if (!boolFieldName.equals(fieldName) && reference.contains(boolFieldName)) {
                sfi.setBoolField(boolFieldName);
            }
            for (Locale locale : ViewerResourceBundle.getAllLocales()) {
                String translation = ViewerResourceBundle.getTranslation(fieldName, locale, false);
                if (translation != null && !translation.equals(fieldName)) {
                    sfi.getTranslations().put(locale.getLanguage(), translation);
                }
            }
        }

        return ret;
    }

}
