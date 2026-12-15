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
package io.goobi.viewer.solr;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.collections4.comparators.ReverseComparator;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrQuery.ORDER;
import org.apache.solr.client.solrj.SolrRequest.METHOD;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.impl.BaseHttpSolrClient.RemoteSolrException;
import org.apache.solr.client.solrj.impl.Http2SolrClient;
import org.apache.solr.client.solrj.request.LukeRequest;
import org.apache.solr.client.solrj.request.json.HeatmapFacetMap;
import org.apache.solr.client.solrj.request.json.JsonQueryRequest;
import org.apache.solr.client.solrj.response.LukeResponse;
import org.apache.solr.client.solrj.response.LukeResponse.FieldInfo;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.client.solrj.response.SolrPingResponse;
import org.apache.solr.client.solrj.response.json.HeatmapJsonFacet;
import org.apache.solr.client.solrj.response.json.NestableJsonFacet;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.SolrException;
import org.apache.solr.common.luke.FieldFlag;
import org.apache.solr.common.params.ModifiableSolrParams;
import org.json.JSONArray;
import org.json.JSONObject;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.crowdsourcing.DisplayUserGeneratedContent;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.Tag;
import io.goobi.viewer.model.viewer.pageloader.AbstractPageLoader;
import io.goobi.viewer.model.viewer.pageloader.IPageLoader;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.access.QueryInput;

/**
 * Provides all Solr query operations for the viewer, wrapping the SolrJ client with viewer-specific convenience methods.
 */
public class SolrSearchIndex implements java.io.Closeable {

    private static final METHOD DEFAULT_QUERY_METHOD = METHOD.POST;
    /** Solr request parameter that controls the expansion of <code>${name}</code> macros in parameter values. */
    private static final String PARAM_EXPAND_MACROS = "expandMacros";
    /** Response header entry Solr sets when a result is incomplete, e.g. because a time limit was hit. */
    private static final String PARAM_PARTIAL_RESULTS = "partialResults";
    private static final String MSG_SEARCH_INDEX_UNAVAILABLE = "Search index unavailable.";

    private static final Logger logger = LogManager.getLogger(SolrSearchIndex.class);

    /** Message of exceptions for queries the index cannot process; the message of the index is only logged. */
    static final String BAD_QUERY_MESSAGE = "Bad query.";

    /** Constant <code>MAX_HITS=1000000</code>. */
    public static final int MAX_HITS = 1000000;
    private static final int TIMEOUT_SO = 30000;
    private static final int TIMEOUT_CONNECTION = 30000;

    public static final int MAX_HITS_EXPANDED = 100000;

    private volatile long lastPing = 0;

    /** Application-scoped map containing already looked up data repository names of records. */
    private final Map<String, String> dataRepositoryNames = new HashMap<>();
    /** Timestamps of when each data repository name was last fetched from Solr. */
    private final Map<String, Long> dataRepositoryTimestamps = new HashMap<>();

    /** volatile: read unsynchronized by every query method, so a replacement must become visible without a lock. */
    private volatile SolrClient client; //NOSONAR S3077: SolrClient is thread-safe; volatile only publishes the replaced reference

    private List<String> solrFields = null;
    /**
     * Usually boolean fields should not be part of the solr field list. In case one needs them, they are listed here
     */
    private List<String> booleanSolrFields = null;
    /** Names of all fields in the index, whatever their type; read without a lock by every field check. */
    private volatile List<String> allSolrFields = null; //NOSONAR S3077: the list is unmodifiable and only replaced as a whole
    /** Cached list of sort field names (SORT_* / SORTNUM_*) loaded via Luke request. */
    private List<String> sortFieldNames = null;

    /**
     * Creates a new SolrSearchIndex instance.
     *
     * @param client Solr client to use; a new default client is created if null
     */
    public SolrSearchIndex(SolrClient client) {
        if (client == null) {
            this.client = getNewSolrClient();
        } else {
            this.client = client;
        }
    }

    /**
     * Checks whether the server's configured URL matches that in the config file. If not, a new server instance is created.
     *
     * @should return while the old client is still closing
     * @should close the replaced client off the calling thread
     */
    public void checkReloadNeeded() {
        SolrClient currentClient = client;
        if (!(currentClient instanceof Http2SolrClient)) {
            return;
        }

        String baseUrl = ((Http2SolrClient) currentClient).getBaseURL();
        if (!DataManager.getInstance().getConfiguration().getSolrUrl().equals(baseUrl)) {
            // Re-init Solr client if the configured Solr URL has been changed
            logger.info("Solr URL has changed, re-initializing Solr client...");
            replaceClient(currentClient);
        } else if (lastPing == 0 || System.currentTimeMillis() - lastPing > 60000) {
            // Check whether the HTTP connection pool of the Solr client has been shut down and re-init
            try {
                currentClient.ping();
            } catch (IOException | SolrServerException e) {
                logger.warn("HTTP client was closed, re-initializing Solr client...");
                replaceClient(currentClient);
            }
            lastPing = System.currentTimeMillis();
        }
    }

    /**
     * Replaces the given Solr client with a freshly created one and closes the given client in the background.
     *
     * <p>Does nothing if the client has already been replaced in the meantime, so that a broken client observed by many
     * request threads at once is exchanged exactly once instead of once per thread.
     *
     * @param staleClient the client to replace
     * @should replace the client only once for the same stale client
     * @should replace the client only once when called concurrently
     */
    void replaceClient(SolrClient staleClient) {
        synchronized (this) {
            if (client != staleClient) {
                return;
            }
            client = getNewSolrClient();
            // Reset all cached Solr field lists so they are reloaded from the new client
            solrFields = null;
            booleanSolrFields = null;
            allSolrFields = null;
            sortFieldNames = null;
        }

        // Http2SolrClient.close() waits for its Jetty thread pool to terminate and retries indefinitely while a pooled
        // thread is stuck, so it must run neither on the calling thread nor under this instance's monitor.
        Thread closer = new Thread(() -> {
            try {
                staleClient.close();
            } catch (IOException e) {
                logger.error(e.getMessage());
            }
        }, "solr-client-closer");
        closer.setDaemon(true);
        closer.start();
    }

    @Override
    public void close() throws IOException {
        client.close();
    }

    /**
     *
     * @return New {@link SolrClient}
     */
    public static SolrClient getNewSolrClient() {
        return getNewHttp2SolrClient();
    }

    public static SolrClient getNewSolrClient(String solrUrl) {
        return getNewHttp2SolrClient(solrUrl);
    }

    /**
     * getNewHttp2SolrClient.
     *
     * @return a new Http2SolrClient configured with the Solr URL from the viewer configuration
     */
    static Http2SolrClient getNewHttp2SolrClient() {
        return getNewHttp2SolrClient(DataManager.getInstance().getConfiguration().getSolrUrl());
    }

    static Http2SolrClient getNewHttp2SolrClient(String solrUrl) {
        return (Http2SolrClient) SolrTools.newSolrClient(solrUrl, TIMEOUT_SO);
    }

    /**
     *
     * @return true if test query executes without errors; false otherwise
     * @should return true if solr online
     * @should return false if solr offline
     */
    public boolean isSolrIndexOnline() {
        try {
            testQuery(SolrConstants.PI + ":*");
            return true;
        } catch (IOException | SolrServerException e) {
            return false;
        }
    }

    /**
     * Sends the given query with macro expansion switched off.
     *
     * <p>Solr replaces <code>${name}</code> in parameter values before it parses them, so with expansion on a value could carry local
     * parameters that the checks of the index access never see. No query of the application uses macros.
     *
     * @param solrQuery query to send; {@code expandMacros=false} is set on it
     * @param method HTTP method; null for the default of the client
     * @return response of the index
     */
    private QueryResponse query(SolrQuery solrQuery, METHOD method) throws SolrServerException, IOException {
        solrQuery.set(PARAM_EXPAND_MACROS, false);
        return method == null ? client.query(solrQuery) : client.query(solrQuery, method);
    }

    /**
     * testQuery.
     *
     * @param query Solr query string to execute as a test
     * @return the QueryResponse from the test query
     * @throws org.apache.solr.client.solrj.SolrServerException if any.
     * @throws IOException
     */
    public QueryResponse testQuery(String query) throws SolrServerException, IOException {
        SolrQuery solrQuery = new SolrQuery(query);
        solrQuery.setStart(0);
        solrQuery.setRows(0);

        return query(solrQuery, null);
    }

    /**
     * Main Solr search method.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetSort sort order for facet values ("count" or field name)
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries list of Solr filter query strings to apply
     * @param params Additional query parameters.
     * @return {@link org.apache.solr.client.solrj.response.QueryResponse}
     * @should return correct results
     * @should return correct number of rows
     * @should return results in descending DATECREATED order when sort field specified
     * @should return only the requested field in each document when field list specified
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should include non null facet field with values when facet field list provided
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, String facetSort,
            List<String> fieldList, List<String> filterQueries, Map<String, String> params) throws PresentationException, IndexUnreachableException {
        return search(query, first, rows, sortFields, facetFields, null, facetSort, fieldList, filterQueries, params, DEFAULT_QUERY_METHOD);
    }

    /**
     * Core search method. Additionally computes a Solr {@code facet.query} count for each of the given {@code facetQueries} (used by query-backed
     * facets such as dynamic collections); the per-query counts can be read from {@link QueryResponse#getFacetQuery()}.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetQueries list of arbitrary Solr queries to compute facet.query counts for
     * @param facetSort sort order for facet values ("count" or field name)
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries list of Solr filter query strings to apply
     * @param params additional Solr query parameters
     * @param queryMethod HTTP method to use for the Solr request
     * @return {@link org.apache.solr.client.solrj.response.QueryResponse}
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    /**
     * Convenience overload of the core search method using the default query method. The 10-parameter arity keeps it unambiguous with the
     * {@code facetSort} 9-parameter overload even when null arguments are passed.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetQueries list of arbitrary Solr queries to compute facet.query counts for
     * @param facetSort sort order for facet values ("count" or field name)
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries list of Solr filter query strings to apply
     * @param params additional Solr query parameters
     * @return {@link org.apache.solr.client.solrj.response.QueryResponse}
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should send expand macros false also if params ask for macros
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, List<String> facetQueries,
            String facetSort, List<String> fieldList, List<String> filterQueries, Map<String, String> params)
            throws PresentationException, IndexUnreachableException {
        return search(query, first, rows, sortFields, facetFields, facetQueries, facetSort, fieldList, filterQueries, params, DEFAULT_QUERY_METHOD);
    }

    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, List<String> facetQueries,
            String facetSort, List<String> fieldList, List<String> filterQueries, Map<String, String> params, METHOD queryMethod)
            throws PresentationException, IndexUnreachableException {
        SolrQuery solrQuery = new SolrQuery(SolrTools.cleanUpQuery(query)).setStart(first).setRows(rows);
        if (sortFields != null && !sortFields.isEmpty()) {
            for (int i = 0; i < sortFields.size(); ++i) {
                StringPair sortField = sortFields.get(i);
                if (StringUtils.isNotEmpty(sortField.getOne())) {
                    if (SolrConstants.SORT_RELEVANCE.equals(sortField.getOne())) {
                        // If RELEVANCE is used, just add nothing
                        continue;
                    } else if (SolrConstants.SORT_RANDOM.equals(sortField.getOne())) {
                        // If RANDOM is used, generate a randomized sort field
                        sortField.setOne(SolrTools.generateRandomSortField());
                    }
                    solrQuery.addSort(sortField.getOne(), "desc".equals(sortField.getTwo()) ? ORDER.desc : ORDER.asc);
                    // logger.trace("sort field: {} {}", sortField.getOne(), sortField.getTwo()); //NOSONAR Debug
                }
            }
        }
        if (facetFields != null && !facetFields.isEmpty()) {
            for (String facetField : facetFields) {
                if (StringUtils.isNotEmpty(facetField)) {
                    // logger.trace("facet field: {}", facetField); //NOSONAR Debug
                    solrQuery.addFacetField(facetField);
                    // if no sorting is given, or the sorting is by "count", then set the facets to be sorted by count, 
                    if (StringUtils.isEmpty(facetSort) || "count".equalsIgnoreCase(facetSort)) {
                        solrQuery.setFacetSort("count");
                    }
                }
            }
            solrQuery.setFacetMinCount(1).setFacetLimit(-1); // no limit
        }
        if (facetQueries != null && !facetQueries.isEmpty()) {
            solrQuery.setFacet(true);
            for (String facetQuery : facetQueries) {
                if (StringUtils.isNotEmpty(facetQuery)) {
                    solrQuery.addFacetQuery(SolrTools.cleanUpQuery(facetQuery));
                }
            }
        }
        if (fieldList != null && !fieldList.isEmpty()) {
            for (String field : fieldList) {
                if (StringUtils.isNotEmpty(field)) {
                    solrQuery.addField(field);
                }
            }
        }
        if (filterQueries != null && !filterQueries.isEmpty()) {
            for (String fq : filterQueries) {
                String cleanedQuery = SolrTools.cleanUpQuery(fq);
                solrQuery.addFilterQuery(cleanedQuery);
                // logger.trace("adding filter query: {}", cleanedQuery); //NOSONAR Debug
            }
        }
        if (params != null && !params.isEmpty()) {
            for (Entry<String, String> entry : params.entrySet()) {
                solrQuery.set(entry.getKey(), entry.getValue());
                // logger.trace("&{}={}", entry.getKey(), entry.getValue()); //NOSONAR Debug
            }
        }

        try {
            //             logger.trace("Solr URL : {}", ((Http2SolrClient) client).getBaseURL()); //NOSONAR Debug
            //             logger.trace("Solr query : {}", solrQuery.getQuery()); //NOSONAR Debug
            //             logger.debug("range: {} - {}", first, first + rows); //NOSONAR Debug
            //             logger.debug("facetFields: {}", facetFields); //NOSONAR Debug
            //             logger.debug("fieldList: {}", fieldList); //NOSONAR Debug
            QueryResponse resp = query(solrQuery, queryMethod);
            //             logger.debug("found: {}", resp.getResults().getNumFound()); //NOSONAR Debug
            //             logger.debug("fetched: {}", resp.getResults().size()); //NOSONAR Debug
            return resp;
        } catch (SolrServerException e) {
            if (e.getMessage().startsWith("Server refused connection")) {
                logger.warn("Solr offline; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            } else if (e.getMessage().startsWith("IOException occured when talking to server") || e.getMessage().contains("Timeout")) {
                logger.warn("Solr communication timeout; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            } else if (e.getMessage().contains("is stopped")) {
                // HttpClient stopped (e.g. Solr client not yet started or already shut down)
                logger.warn("Solr client stopped; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            }
            logger.error("Bad query: {}", solrQuery.getQuery());
            logger.error(e.getMessage(), e);
            // The index message can quote the query including the access condition, so it stays in the log and the cause
            throw new PresentationException(BAD_QUERY_MESSAGE, e);
        } catch (RemoteSolrException e) {
            if (SolrTools.isQuerySyntaxError(e)) {
                // Log as warning without stack trace; include the Solr query for diagnostics
                logger.warn("Bad Solr query syntax: {}; Solr query: {}", e.getMessage(), solrQuery.getQuery());
                throw new PresentationException(BAD_QUERY_MESSAGE, e);
            }
            logger.error("{} (this usually means Solr is returning 403); Query: {}", SolrTools.extractExceptionMessageHtmlTitle(e.getMessage()),
                    solrQuery.getQuery());
            throw new IndexUnreachableException(e.getMessage());
        } catch (IOException e) {
            throw new IndexUnreachableException(e.getMessage());
        }
    }

    /**
     * search.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries list of Solr filter query strings to apply
     * @param params additional Solr query parameters
     * @return {@link org.apache.solr.client.solrj.response.QueryResponse}
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, List<String> fieldList,
            List<String> filterQueries, Map<String, String> params) throws PresentationException, IndexUnreachableException {
        // logger.trace("search: {}", query); //NOSONAR Debug
        return search(query, first, rows, sortFields, facetFields, null, fieldList, filterQueries, params);
    }

    /**
     * search.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param fieldList If not null, only the fields in the list will be returned.
     * @return {@link org.apache.solr.client.solrj.response.QueryResponse}
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, List<String> fieldList)
            throws PresentationException, IndexUnreachableException {
        //        logger.trace("search: {}", query); //NOSONAR Debug
        return search(query, first, rows, sortFields, facetFields, fieldList, null, null);
    }

    /**
     * search.
     *
     * @param query Solr query string to execute
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param fieldList If not null, only the fields in the list will be returned.
     * @return the list of matching Solr documents
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocumentList search(String query, int rows, List<StringPair> sortFields, List<String> fieldList)
            throws PresentationException, IndexUnreachableException {
        //        logger.trace("search: {}", query); //NOSONAR Debug
        return search(query, rows, sortFields, fieldList, null);
    }

    /**
     * Returns the first documents matching the given query and filter queries.
     *
     * @param query Solr query string to execute
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return the list of matching Solr documents
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocumentList search(String query, int rows, List<StringPair> sortFields, List<String> fieldList, List<String> filterQueries)
            throws PresentationException, IndexUnreachableException {
        return search(query, 0, rows, sortFields, null, fieldList, filterQueries, null).getResults();
    }

    /**
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned documents
     * @return {@link SolrDocumentList}
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocumentList search(String query, List<String> fieldList) throws PresentationException, IndexUnreachableException {
        //        logger.trace("search: {}", query); //NOSONAR Debug
        return search(query, fieldList, null);
    }

    /**
     * Returns all documents matching the given query and filter queries.
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned documents; null for all fields
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return {@link SolrDocumentList}
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocumentList search(String query, List<String> fieldList, List<String> filterQueries)
            throws PresentationException, IndexUnreachableException {
        return search(query, 0, MAX_HITS, null, null, fieldList, filterQueries, null).getResults();
    }

    /**
     * Diese Methode führt eine Suche im Lucene durch.
     *
     * @param query Solr query string to execute
     * @return {@link SolrDocumentList}
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocumentList search(String query) throws PresentationException, IndexUnreachableException {
        //        logger.trace("search: {}", query); //NOSONAR Debug
        return search(query, null, null);
    }

    /**
     * Executes the given query as it is, without {@link SolrTools#cleanUpQuery(String)}, so that Solr local params such as
     * <code>{!term f=FILENAME v=$fn}</code> stay intact.
     *
     * <p>Only for queries whose client supplied values are passed exclusively as separate request parameters and referenced as
     * <code>$name</code>; never for queries that contain client values in the query strings themselves. The sole caller is
     * {@link io.goobi.viewer.api.rest.media.MediaIndexLookup}. Log entries and exception messages contain neither parameter values nor the Solr
     * URL; the Solr exception is attached as cause.
     *
     * <p>Solr macro expansion (<code>${name}</code>, <code>${name:default}</code>) is switched off for the request, otherwise a client value
     * could pull in other parameter values or defaults of its own.
     *
     * @param query complete Solr query including rows, field list and parameters
     * @return {@link SolrDocumentList}
     * @throws PresentationException if Solr rejects the query
     * @throws IndexUnreachableException if Solr cannot be reached or returns partial results (e.g. after a time limit)
     * @should pass local params unchanged
     * @should not expand macros in parameter values
     * @should send expand macros false without changing the given query
     * @should throw generic message if solr unreachable
     * @should throw if solr returns partial results
     */
    public SolrDocumentList searchWithLocalParams(SolrQuery query) throws PresentationException, IndexUnreachableException {
        return searchWithLocalParams(query, null);
    }

    /**
     * Executes the given query like {@link #searchWithLocalParams(SolrQuery)} and adds the given filter queries to the request.
     *
     * <p>The given query is not modified.
     *
     * @param query complete Solr query including rows, field list and parameters
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return {@link SolrDocumentList}
     * @throws PresentationException if Solr rejects the query
     * @throws IndexUnreachableException if Solr cannot be reached or returns partial results (e.g. after a time limit)
     */
    public SolrDocumentList searchWithLocalParams(SolrQuery query, List<String> filterQueries)
            throws PresentationException, IndexUnreachableException {
        SolrQuery request = query.getCopy();
        if (filterQueries != null) {
            for (String fq : filterQueries) {
                request.addFilterQuery(fq);
            }
        }
        QueryResponse response;
        try {
            response = query(request, DEFAULT_QUERY_METHOD);
        } catch (RemoteSolrException e) {
            // Solr error messages can echo parameter values (client input) and contain the Solr URL; both stay out of the log and the message
            if (SolrTools.isQuerySyntaxError(e)) {
                logger.warn("Solr rejected a local params query (HTTP {}); Query: {}", e.code(), query.getQuery());
                throw new PresentationException("Bad query.", e);
            }
            logger.error("Solr returned an error for a local params query (HTTP {}); Query: {}", e.code(), query.getQuery());
            throw new IndexUnreachableException(MSG_SEARCH_INDEX_UNAVAILABLE, e);
        } catch (SolrServerException | IOException e) {
            logger.warn("Solr not reachable for a local params query ({}); Query: {}", e.getClass().getSimpleName(), query.getQuery());
            throw new IndexUnreachableException(MSG_SEARCH_INDEX_UNAVAILABLE, e);
        }
        // Callers decide access over all returned documents; an incomplete result would silently drop documents from that decision
        if (response.getResponseHeader() != null && "true".equals(String.valueOf(response.getResponseHeader().get(PARAM_PARTIAL_RESULTS)))) {
            logger.warn("Solr returned partial results for a local params query; Query: {}", query.getQuery());
            throw new IndexUnreachableException(MSG_SEARCH_INDEX_UNAVAILABLE);
        }
        return response.getResults();
    }

    /**
     * Retrieves the first document found by the given query.
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned document
     * @return The first hit returned by the query
     * @should return correct doc
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocument getFirstDoc(String query, List<String> fieldList) throws PresentationException, IndexUnreachableException {
        return getFirstDoc(query, fieldList, null);
    }

    /**
     *
     * Retrieves the first document found by the given query.
     *
     * @param query The query to search
     * @param fieldList The fields retrieved
     * @param sortFields Sorting - the first volume according to this sorting is returned
     * @return The first hit returned by the query
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocument getFirstDoc(String query, List<String> fieldList, List<StringPair> sortFields)
            throws PresentationException, IndexUnreachableException {
        return getFirstDoc(query, fieldList, sortFields, null);
    }

    /**
     * Retrieves the first document found by the given query and filter queries.
     *
     * @param query The query to search
     * @param fieldList The fields retrieved
     * @param sortFields Sorting - the first volume according to this sorting is returned
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return The first hit returned by the query
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocument getFirstDoc(String query, List<String> fieldList, List<StringPair> sortFields, List<String> filterQueries)
            throws PresentationException, IndexUnreachableException {
        // logger.trace("getFirstDoc: {}", query); //NOSONAR Debug
        SolrDocumentList hits = search(SolrTools.cleanUpQuery(query), 0, 1, sortFields, null, fieldList, filterQueries, null).getResults();
        if (hits.getNumFound() > 0) {
            return hits.get(0);
        }

        return null;
    }

    /**
     * Returns all SolrDocuments matching the given query. If no documents were found, null is returned
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned documents
     * @should return SolrDocumentList containing all hits, or null if no hits are found
     * @return the list of matching Solr documents, or null if no documents are found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocumentList getDocs(String query, List<String> fieldList) throws PresentationException, IndexUnreachableException {
        return getDocs(query, fieldList, null);
    }

    /**
     * Returns all SolrDocuments matching the given query and filter queries. If no documents were found, null is returned
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned documents
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return the list of matching Solr documents, or null if no documents are found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public SolrDocumentList getDocs(String query, List<String> fieldList, List<String> filterQueries)
            throws PresentationException, IndexUnreachableException {
        // logger.trace("getDocs: {}", query); //NOSONAR Debug
        SolrDocumentList hits = search(SolrTools.cleanUpQuery(query), fieldList, filterQueries);
        if (hits.getNumFound() > 0) {
            return hits;
        }

        return null;
    }

    /**
     * getDocumentByIddoc.
     *
     * @param iddoc internal Solr document identifier to look up
     * @should return correct doc
     * @return the Solr document matching the given IDDOC, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public SolrDocument getDocumentByIddoc(String iddoc) throws IndexUnreachableException, PresentationException {
        return getDocumentByIddoc(iddoc, null);
    }

    /**
     * Returns the document with the given IDDOC if it matches the given filter queries.
     *
     * @param iddoc internal Solr document identifier to look up
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return the Solr document matching the given IDDOC, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public SolrDocument getDocumentByIddoc(String iddoc, List<String> filterQueries) throws IndexUnreachableException, PresentationException {
        SolrDocument ret = null;
        SolrDocumentList hits =
                search(new StringBuilder(SolrConstants.IDDOC).append(':').append(SolrTools.cleanUpQuery(iddoc)).toString(), 0, 1, null, null, null,
                        filterQueries, null).getResults();
        if (hits != null && !hits.isEmpty()) {
            ret = hits.get(0);
        }

        return ret;
    }

    /**
     * getDocumentByPI.
     *
     * @should return correct doc
     * @param pi persistent identifier of the record to look up
     * @return the Solr document matching the given PI, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public SolrDocument getDocumentByPI(String pi) throws IndexUnreachableException, PresentationException {
        return getDocumentByPI(pi, null);
    }

    /**
     * Returns the document with the given PI if it matches the given filter queries.
     *
     * @param pi persistent identifier of the record to look up
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return the Solr document matching the given PI, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public SolrDocument getDocumentByPI(String pi, List<String> filterQueries) throws IndexUnreachableException, PresentationException {
        // logger.trace("getDocumentByIddoc: {}", iddoc); //NOSONAR Debug
        SolrDocument ret = null;
        if (pi == null) {
            return ret;
        }
        SolrDocumentList hits =
                search(QueryInput.phrase(SolrConstants.PI, pi), 0, 1, null, null, null, filterQueries, null).getResults();
        if (hits != null && !hits.isEmpty()) {
            ret = hits.get(0);
        }

        return ret;
    }

    public SolrDocument getDocumentByPIAndLogId(String pi, String divId) throws IndexUnreachableException, PresentationException {
        return getDocumentByPIAndLogId(pi, divId, null);
    }

    /**
     * Returns the structure element with the given LOGID of the given record, or the record itself if no LOGID is given, if it matches the given
     * filter queries.
     *
     * @param pi persistent identifier of the record
     * @param divId logical structure identifier within the record; if blank, the record itself is returned
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return the matching Solr document, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public SolrDocument getDocumentByPIAndLogId(String pi, String divId, List<String> filterQueries)
            throws IndexUnreachableException, PresentationException {
        SolrDocument ret = null;
        if (StringUtils.isNoneBlank(pi, divId)) {
            // logger.trace("getDocumentByIddoc: {}", iddoc); //NOSONAR Debug
            String query = SolrConstants.PI_TOPSTRUCT + ":" + ClientUtils.escapeQueryChars(pi) + SolrConstants.SOLR_QUERY_AND + SolrConstants.LOGID
                    + ":" + ClientUtils.escapeQueryChars(divId);
            SolrDocumentList hits = search(query, 0, 1, null, null, null, filterQueries, null).getResults();
            if (hits != null && !hits.isEmpty()) {
                ret = hits.get(0);
            }
        } else if (StringUtils.isNotBlank(pi)) {
            ret = getDocumentByPI(pi, filterQueries);
        }

        return ret;
    }

    /**
     * Returns a list of Tags created from the terms for the given field name. This method uses the slower doc search instead of term search, but can
     * be filtered with a query.
     *
     * @param fieldName Solr field name whose terms to aggregate into tags
     * @param querySuffix additional query suffix appended to filter the tag cloud results
     * @return a list of Tag objects generated from the terms of the given Solr field, optionally filtered by the query suffix
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public List<Tag> generateFilteredTagCloud(String fieldName, String querySuffix) throws IndexUnreachableException {
        return generateFilteredTagCloud(fieldName, querySuffix, null);
    }

    /**
     * Returns a list of Tags created from the terms for the given field name in the documents matching the given filter queries.
     *
     * @param fieldName Solr field name whose terms to aggregate into tags
     * @param querySuffix additional query suffix appended to filter the tag cloud results
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return a list of Tag objects generated from the terms of the given Solr field
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public List<Tag> generateFilteredTagCloud(String fieldName, String querySuffix, List<String> filterQueries) throws IndexUnreachableException {
        List<Tag> tags = new ArrayList<>();

        String query = SolrTools.cleanUpQuery(new StringBuilder(fieldName).append(":*").append(querySuffix).toString());
        logger.trace("generateFilteredTagCloud query: {}", query);
        Pattern p = StringTools.PATTERN_REGEX_WORDS;
        Set<String> stopWords = DataManager.getInstance().getConfiguration().getStopwords();

        List<String> termlist = new ArrayList<>();
        Map<String, Long> frequencyMap = new HashMap<>();
        SolrQuery solrQuery =
                new SolrQuery(query).setRows(DataManager.getInstance().getConfiguration().getTagCloudSampleSize(fieldName)).addField(fieldName);
        if (filterQueries != null) {
            for (String fq : filterQueries) {
                solrQuery.addFilterQuery(fq);
            }
        }
        try {
            QueryResponse resp = query(solrQuery, null);
            logger.trace("query done");
            for (SolrDocument doc : resp.getResults()) {
                Collection<Object> values = doc.getFieldValues(fieldName);
                if (values == null) {
                    continue;
                }
                for (Object o : values) {
                    String terms = String.valueOf(o).toLowerCase();
                    String[] termsSplit = terms.split(" ");
                    for (String term : termsSplit) {
                        Matcher m = p.matcher(term);
                        if (m.find()) {
                            String t = term.substring(m.start(), m.end());
                            if (t.length() > 2 && t.charAt(0) != 1 && !stopWords.contains(t)) {
                                if (!frequencyMap.containsKey(t)) {
                                    frequencyMap.put(t, 0L);
                                    termlist.add(t);
                                } else {
                                    frequencyMap.put(t, frequencyMap.get(t) + 1);
                                }
                            }
                        }
                    }
                }
            }

            // Cutoff
            float topTermCutoff = 0.02F;
            Collections.sort(termlist, new ReverseComparator<>(new TermWeightComparator(frequencyMap)));
            float topFreq = -1.0F;
            for (String term : termlist) {
                if (topFreq < 0.0F) {
                    // first term, capture the value
                    topFreq = frequencyMap.get(term); // count of the terms
                    tags.add(new Tag(frequencyMap.get(term), term, fieldName));
                } else {
                    // not the first term, compute the ratio and discard if below
                    // topTermCutoff score
                    float ratio = (float) frequencyMap.get(term) / topFreq;
                    if (ratio >= topTermCutoff) {
                        tags.add(new Tag(frequencyMap.get(term), term, fieldName));
                    } else {
                        break;
                    }
                }
            }
            logger.trace("done");
        } catch (SolrServerException e) {
            if (e.getMessage().startsWith("Server refused connection")) {
                logger.warn("Solr offline; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            } else if (e.getMessage().startsWith("IOException occured when talking to server") || e.getMessage().contains("Timeout")) {
                logger.warn("Solr communication timeout; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            }
            logger.error("Bad query: {}", solrQuery.getQuery());
            logger.error(e.getMessage());
        } catch (RemoteSolrException e) {
            if (SolrTools.isQuerySyntaxError(e)) {
                logger.error("{}; Query: {}", e.getMessage(), solrQuery.getQuery());
            } else {
                logger.error("{} (this usually means Solr is returning 403); Query: {}", e.getMessage(), solrQuery.getQuery());
            }
        } catch (IOException e) {
            throw new IndexUnreachableException(e.getMessage());
        }

        return tags;
    }

    /**
     * Returns the value of the IDDOC field for the document with the given PI (or 0 if none found).
     *
     * @param identifier persistent identifier of the record to look up
     * @should retrieve correct IDDOC
     * @return String value; null if none found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public String getIddocFromIdentifier(String identifier) throws PresentationException, IndexUnreachableException {
        return getIddocFromIdentifier(identifier, null);
    }

    /**
     * Returns the value of the IDDOC field for the document with the given PI if it matches the given filter queries.
     *
     * @param identifier persistent identifier of the record to look up
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return String value; null if none found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public String getIddocFromIdentifier(String identifier, List<String> filterQueries) throws PresentationException, IndexUnreachableException {
        // logger.trace("getIddocFromIdentifier: {}", identifier); //NOSONAR Debug
        if (identifier == null) {
            return null;
        }
        SolrDocumentList docs = search(QueryInput.phrase(SolrConstants.PI, identifier), 1, null, Collections.singletonList(SolrConstants.IDDOC),
                filterQueries);
        if (!docs.isEmpty()) {
            return (String) docs.get(0).getFieldValue(SolrConstants.IDDOC);
        }
        return null;
    }

    /**
     * getIdentifierFromIddoc.
     *
     * @should retrieve correct identifier
     * @param iddoc internal Solr document identifier to resolve
     * @return the record identifier (PI) for the given IDDOC, or null if not found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public String getIdentifierFromIddoc(String iddoc) throws PresentationException, IndexUnreachableException {
        return getIdentifierFromIddoc(iddoc, null);
    }

    /**
     * Returns the record identifier of the document with the given IDDOC if it matches the given filter queries.
     *
     * @param iddoc internal Solr document identifier to resolve
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return the record identifier (PI) for the given IDDOC, or null if not found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public String getIdentifierFromIddoc(String iddoc, List<String> filterQueries) throws PresentationException, IndexUnreachableException {
        logger.trace("getIdentifierFromIddoc: {}", iddoc);
        SolrQuery solrQuery = new SolrQuery(new StringBuilder(SolrConstants.IDDOC).append(":").append(iddoc).toString());
        solrQuery.setRows(1);
        if (filterQueries != null) {
            for (String fq : filterQueries) {
                solrQuery.addFilterQuery(fq);
            }
        }
        // Only request the PI field to avoid fetching all document fields unnecessarily
        solrQuery.setFields(SolrConstants.PI);
        try {
            QueryResponse resp = query(solrQuery, null);
            if (resp.getResults().getNumFound() > 0) {
                return (String) resp.getResults().get(0).getFieldValue(SolrConstants.PI);
            }
            return null;
        } catch (SolrServerException e) {
            if (e.getMessage().startsWith("Server refused connection")) {
                logger.warn("Solr offline; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            } else if (e.getMessage().startsWith("IOException occured when talking to server") || e.getMessage().contains("Timeout")) {
                logger.warn("Solr communication timeout; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            }
            logger.error("Bad query: {}", solrQuery.getQuery());
            logger.error(e.getMessage());
            throw new PresentationException(e.getMessage());
        } catch (RemoteSolrException e) {
            if (SolrTools.isQuerySyntaxError(e)) {
                logger.error("{}; Query: {}", e.getMessage(), solrQuery.getQuery());
                throw new PresentationException("Bad query.");
            }
            logger.error("{} (this usually means Solr is returning 403); Query: {}", e.getMessage(), solrQuery.getQuery());
            throw new PresentationException("Search index unavailable.");
        } catch (IOException e) {
            throw new IndexUnreachableException(e.getMessage());
        }
    }

    /**
     * Returns the IDDOC of the logical document to which the given page belongs.
     *
     * @param pi persistent identifier of the top-level record
     * @param pageNo page order number (1-based) to look up
     * @return String value; null if none found
     * @should retrieve correct IDDOC
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public String getImageOwnerIddoc(String pi, int pageNo) throws IndexUnreachableException, PresentationException {
        return getImageOwnerIddoc(pi, pageNo, null);
    }

    /**
     * Returns the IDDOC of the logical document to which the given page belongs, if the page matches the given filter queries.
     *
     * @param pi persistent identifier of the top-level record
     * @param pageNo page order number (1-based) to look up
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return String value; null if none found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public String getImageOwnerIddoc(String pi, int pageNo, List<String> filterQueries) throws IndexUnreachableException, PresentationException {
        logger.trace("getImageOwnerIddoc: {}:{}", pi, pageNo);
        String query = SolrTools.cleanUpQuery(new StringBuilder(SolrConstants.PI_TOPSTRUCT).append(":")
                .append(pi)
                .append(SolrConstants.SOLR_QUERY_AND)
                .append(SolrConstants.ORDER)
                .append(":")
                .append(pageNo)
                .append(SolrConstants.SOLR_QUERY_AND)
                .append(SolrConstants.DOCTYPE)
                .append(":")
                .append(DocType.PAGE.name())
                .toString());
        logger.trace("query: {}", query);
        String luceneOwner = SolrConstants.IDDOC_OWNER;
        SolrDocument pageDoc = getFirstDoc(query, Collections.singletonList(luceneOwner), null, filterQueries);
        if (pageDoc != null) {
            return (String) pageDoc.getFieldValue(luceneOwner);
        }

        return null;
    }

    /**
     * Returns the IDDOC of the logical document to which the given LOGID belongs.
     *
     * @param pi persistent identifier of the top-level record
     * @param logId logical structure identifier within the record
     * @return String value; null if none found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @should retrieve correct IDDOC
     */
    public String getIddocByLogid(String pi, String logId) throws IndexUnreachableException, PresentationException {
        return getIddocByLogid(pi, logId, null);
    }

    /**
     * Returns the IDDOC of the logical document to which the given LOGID belongs, if it matches the given filter queries.
     *
     * @param pi persistent identifier of the top-level record
     * @param logId logical structure identifier within the record
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return String value; null if none found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public String getIddocByLogid(String pi, String logId, List<String> filterQueries) throws IndexUnreachableException, PresentationException {
        logger.trace("getIddocByLogid: {}:{}", pi, logId);
        if (pi == null || logId == null) {
            return null;
        }
        String query = SolrTools.cleanUpQuery(new StringBuilder("+")
                .append(QueryInput.phrase(SolrConstants.PI_TOPSTRUCT, pi))
                .append(" +")
                .append(QueryInput.phrase(SolrConstants.LOGID, logId))
                .append(" +")
                .append(SolrConstants.DOCTYPE)
                .append(":")
                .append(DocType.DOCSTRCT.name())
                .toString());
        SolrDocument doc = getFirstDoc(query, Collections.singletonList(SolrConstants.IDDOC), null, filterQueries);
        if (doc != null) {
            return (String) doc.getFieldValue(SolrConstants.IDDOC);
        }

        return null;
    }

    /**
     * Returns the number of hits for the given query without actually returning any documents.
     *
     * @param query Solr query string to count hits for
     * @return a long.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public long getHitCount(String query) throws IndexUnreachableException, PresentationException {
        SolrDocumentList result = search(query, 0, null, Collections.singletonList(SolrConstants.IDDOC));
        return result.getNumFound();
    }

    /**
     * Returns the number of hits for the given query and filter queries without actually returning any documents.
     *
     * @param query Solr query string to count hits for
     * @param filterQueries Solr filter query list to apply alongside the main query
     * @return Number of hits for the given queries
     * @throws IndexUnreachableException
     * @throws PresentationException
     */
    public long getHitCount(String query, List<String> filterQueries) throws IndexUnreachableException, PresentationException {
        QueryResponse qr = search(query, 0, 0, null, null, null, filterQueries, null);
        return qr.getResults().getNumFound();
    }

    /**
     * Retrieves the repository name for the record with the given PI and persists it in a map. This method is package private to discourage clients
     * from constructing data file paths manually instead of using Helper methods.
     *
     * @param pi persistent identifier of the record to look up
     * @return Data repository name for the record with the given identifier; null if not in a repository
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @should return value from map if available
     */
    public String findDataRepositoryName(String pi) throws PresentationException, IndexUnreachableException {
        Long lastFetched = dataRepositoryTimestamps.get(pi);
        long ttlMs = DataManager.getInstance().getConfiguration().getDataRepositoryCacheTTL() * 60L * 1000;
        if (lastFetched == null || System.currentTimeMillis() - lastFetched > ttlMs) {
            String dataRepositoryName = findDataRepository(pi);
            updateDataRepositoryNames(pi, dataRepositoryName);
        }

        return dataRepositoryNames.get(pi);
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param dataRepositoryName name of the data repository to associate with the record
     * @should store repository name for given PI replacing null with new value
     */
    public void updateDataRepositoryNames(String pi, String dataRepositoryName) {
        dataRepositoryNames.put(pi, dataRepositoryName);
        dataRepositoryTimestamps.put(pi, System.currentTimeMillis());
    }

    /**
     * Retrieves the repository name for the record with the given PI from the index.
     *
     * @param pi persistent identifier of the record to look up
     * @return Data repository name for the record with the given identifier; null if not in a repository
     * @throws PresentationException
     * @throws IndexUnreachableException
     */
    private String findDataRepository(String pi) throws PresentationException, IndexUnreachableException {
        // logger.trace("findDataRepository: {}", pi); //NOSONAR Debug
        if (StringUtils.isEmpty(pi)) {
            throw new IllegalArgumentException("pi may not be null or empty");
        }
        SolrQuery solrQuery = new SolrQuery(new StringBuilder(SolrConstants.PI).append(":").append(SolrTools.cleanUpQuery(pi)).toString());
        solrQuery.setRows(1);
        solrQuery.setFields(SolrConstants.DATAREPOSITORY);

        try {
            QueryResponse resp = query(solrQuery, null);
            if (!resp.getResults().isEmpty()) {
                return (String) resp.getResults().get(0).getFieldValue(SolrConstants.DATAREPOSITORY);
            }
        } catch (SolrServerException e) {
            if (e.getMessage().startsWith("Server refused connection")) {
                logger.warn("Solr offline; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            } else if (e.getMessage().startsWith("IOException occured when talking to server") || e.getMessage().contains("Timeout")) {
                logger.warn("Solr communication timeout; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            }
            logger.error(e.getMessage(), e);
            throw new PresentationException(e.getMessage() + ": " + solrQuery.getQuery());
        } catch (RemoteSolrException e) {
            if (SolrTools.isQuerySyntaxError(e)) {
                logger.error("{}; Query: {}", e.getMessage(), solrQuery.getQuery());
                throw new PresentationException("Bad query.");
            }
            logger.error("{} (this usually means Solr is returning 403); Query: {}", e.getMessage(), solrQuery.getQuery());
            throw new IndexUnreachableException(e.getMessage());
        } catch (IOException e) {
            throw new IndexUnreachableException(e.getMessage());
        }

        return null;
    }

    /**
     * Returns facets for the given facet field list. No actual docs are returned since they aren't necessary.
     *
     * @param query Solr query string to execute
     * @param filterQueries list of Solr filter query strings to apply
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetMinCount minimum count a facet value must have to be included
     * @param getFieldStatistics if true, field statistics are generated for every facet field
     * @return the QueryResponse containing facets (and optional field statistics) without document results
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should generate field statistics for every facet field if requested
     * @should not return any docs
     * @should return non-null facet fields for CALENDAR_YEAR and CALENDAR_MONTH
     * @should send expand macros false
     */
    public QueryResponse searchFacetsAndStatistics(String query, List<String> filterQueries, List<String> facetFields, int facetMinCount,
            boolean getFieldStatistics) throws PresentationException, IndexUnreachableException {
        // logger.trace("searchFacetsAndStatistics: {}", query); //NOSONAR Debug
        return searchFacetsAndStatistics(query, filterQueries, facetFields, facetMinCount, null, null, getFieldStatistics);
    }

    /**
     * Returns facets for the given facet field list. No actual docs are returned since they aren't necessary.
     *
     * @param query Solr query string to execute
     * @param filterQueries list of Solr filter query strings to apply
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetMinCount minimum count a facet value must have to be included
     * @param params additional Solr query parameters
     * @param getFieldStatistics if true, field statistics are generated for every facet field
     * @return the QueryResponse containing facets (and optional field statistics) without document results
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public QueryResponse searchFacetsAndStatistics(String query, List<String> filterQueries, List<String> facetFields, int facetMinCount,
            Map<String, String> params, boolean getFieldStatistics)
            throws PresentationException, IndexUnreachableException {
        // logger.trace("searchFacetsAndStatistics: {}", query); //NOSONAR Debug
        return searchFacetsAndStatistics(query, filterQueries, facetFields, facetMinCount, null, params, getFieldStatistics);
    }

    /**
     * Returns facets for the given facet field list. No actual docs are returned since they aren't necessary.
     *
     * @param query Solr query string to execute
     * @param filterQueries list of Solr filter query strings to apply
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetMinCount minimum count a facet value must have to be included
     * @param facetPrefix prefix that facet values must start with; ignored if null or blank
     * @param params additional Solr query parameters
     * @param getFieldStatistics if true, field statistics are generated for every facet field
     * @return the QueryResponse containing facets (and optional field statistics) without document results
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should generate facets correctly
     * @should generate field statistics for every facet field if requested
     * @should not return any docs
     */
    public QueryResponse searchFacetsAndStatistics(String query, List<String> filterQueries, List<String> facetFields, int facetMinCount,
            String facetPrefix, Map<String, String> params, boolean getFieldStatistics) throws PresentationException, IndexUnreachableException {
        // logger.trace("searchFacetsAndStatistics: {}", query); //NOSONAR Debug
        SolrQuery solrQuery = new SolrQuery(SolrTools.cleanUpQuery(query));
        solrQuery.setStart(0);
        solrQuery.setRows(0);

        if (filterQueries != null && !filterQueries.isEmpty()) {
            for (String fq : filterQueries) {
                solrQuery.addFilterQuery(fq);
            }
        }

        for (String field : facetFields) {
            solrQuery.addField(field);
            solrQuery.addFacetField(field);
            solrQuery.setFacetSort(field);
            if (getFieldStatistics) {
                solrQuery.setGetFieldStatistics(field);
            }
        }
        solrQuery.setFacetMinCount(facetMinCount);
        if (StringUtils.isNotBlank(facetPrefix)) {
            solrQuery.setFacetPrefix(facetPrefix);
        }
        solrQuery.setFacetLimit(-1); // no limit

        if (params != null && !params.isEmpty()) {
            for (Entry<String, String> entry : params.entrySet()) {
                solrQuery.set(entry.getKey(), entry.getValue());
                // logger.trace("&{}={}", entry.getKey(), entry.getValue()); //NOSONAR Debug
            }
        }

        try {
            return query(solrQuery, null);
        } catch (SolrServerException e) {
            if (e.getMessage().startsWith("Server refused connection")) {
                logger.warn("Solr offline; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            } else if (e.getMessage().startsWith("IOException occured when talking to server") || e.getMessage().contains("Timeout")) {
                logger.warn("Solr communication timeout; Query: {}", solrQuery.getQuery());
                throw new IndexUnreachableException(e.getMessage());
            }
            logger.error("Could not execute query: {}", solrQuery.getQuery());
            logger.error(e.getMessage());
            throw new PresentationException(e.getMessage());
        } catch (RemoteSolrException e) {
            if (SolrTools.isQuerySyntaxError(e)) {
                logger.error("{}; Query: {}", e.getMessage(), solrQuery.getQuery());
                throw new PresentationException("Bad query.");
            }
            logger.error("{} (this usually means Solr is returning an error); Query: {}", SolrTools.extractExceptionMessageHtmlTitle(e.getMessage()),
                    solrQuery.getQuery());
            throw new IndexUnreachableException(e.getMessage());
        } catch (IOException e) {
            throw new IndexUnreachableException(e.getMessage());
        }
    }

    /**
     * getAllFieldNames.
     *
     * @return a list of all field names defined in the Solr schema
     * @throws DAOException
     * @throws org.apache.solr.client.solrj.SolrServerException if any.
     * @throws java.io.IOException if any.
     */
    public List<String> getAllFieldNames() throws IndexUnreachableException {
        try {
            if (this.solrFields == null) {
                loadSolrFields();
            } else if (this.solrFields.isEmpty()) {
                logger.warn("Solr field list is empty, reloading...");
                loadSolrFields();
            }
        } catch (IllegalStateException | SolrServerException | RemoteSolrException | IOException e) {
            throw new IndexUnreachableException("Failed to load SOLR field names: " + e.toString());
        }
        return this.solrFields;
    }

    public List<String> getAllBooleanFieldNames() throws IndexUnreachableException {
        try {
            if (this.booleanSolrFields == null) {
                loadSolrFields();
            } else if (this.booleanSolrFields.isEmpty()) {
                logger.warn("Solr boolean field list is empty, reloading...");
                loadSolrFields();
            }
        } catch (IllegalStateException | SolrServerException | RemoteSolrException | IOException e) {
            throw new IndexUnreachableException("Failed to load SOLR field names: " + e.toString());
        }
        return this.booleanSolrFields;
    }

    public void loadSolrFields() throws SolrServerException, IOException {
        LukeRequest lukeRequest = new LukeRequest();
        lukeRequest.setNumTerms(0);
        LukeResponse lukeResponse = lukeRequest.process(client);
        Map<String, FieldInfo> fieldInfoMap = lukeResponse.getFieldInfo();

        List<String> list = new ArrayList<>();
        List<String> boolList = new ArrayList<>();
        for (Entry<String, FieldInfo> entry : fieldInfoMap.entrySet()) {
            FieldInfo info = entry.getValue();
            if (info != null && info.getType() != null && (info.getType().toLowerCase().contains("string")
                    || info.getType().toLowerCase().contains("text") || info.getType().toLowerCase().contains("tlong"))) {
                list.add(entry.getKey());
            } else if (info != null && info.getType().toLowerCase().contains("bool")) {
                boolList.add(entry.getKey());
            }
        }
        this.solrFields = list;
        this.booleanSolrFields = boolList;
        this.allSolrFields = List.copyOf(fieldInfoMap.keySet());
    }

    /**
     * Returns the names of all fields in the index, whatever their type (including numeric and sort fields).
     *
     * @return field names
     * @throws IndexUnreachableException if the field list cannot be loaded
     */
    public List<String> getAllIndexFieldNames() throws IndexUnreachableException {
        List<String> fields = this.allSolrFields;
        try {
            if (fields == null || fields.isEmpty()) {
                loadSolrFields();
                fields = this.allSolrFields;
            }
        } catch (IllegalStateException | SolrServerException | RemoteSolrException | IOException e) {
            throw new IndexUnreachableException("Failed to load SOLR field names: " + e.toString());
        }
        // A concurrent client replacement may reset the list right after loading
        return fields == null ? Collections.emptyList() : fields;
    }

    /**
     * getAllSortFieldNames.
     *
     * @return a list of all SOLR fields starting with "SORT_".
     * @throws org.apache.solr.client.solrj.SolrServerException if any.
     * @throws java.io.IOException if any.
     * @should return cached list on second call
     * @should return non empty list
     */
    public List<String> getAllSortFieldNames() throws SolrServerException, IOException {
        // Return cached list to avoid repeated Luke requests on every call
        if (this.sortFieldNames != null) {
            return this.sortFieldNames;
        }

        LukeRequest lukeRequest = new LukeRequest();
        lukeRequest.setNumTerms(0);
        LukeResponse lukeResponse = lukeRequest.process(client);
        Map<String, FieldInfo> fieldInfoMap = lukeResponse.getFieldInfo();

        List<String> list = new ArrayList<>();
        Set<String> added = new HashSet<>();
        for (String name : fieldInfoMap.keySet()) {
            String n = name;
            if ((n.startsWith(SolrConstants.PREFIX_SORT) || n.startsWith("SORTNUM_"))) {
                if (n.contains(SolrConstants.MIDFIX_LANG)) {
                    n = n.replaceAll(SolrConstants.MIDFIX_LANG + ".*", SolrConstants.MIDFIX_LANG + "{}");
                }
                if (!added.contains(n)) {
                    list.add(n);
                    added.add(n);
                    // logger.trace("added sort field: {}", n); //NOSONAR Debug
                }
            }
        }

        this.sortFieldNames = list;
        return this.sortFieldNames;
    }

    /**
     *
     * @return A list of all SOLR fields without the multivalues flag
     * @throws SolrServerException
     * @throws IOException
     */
    public List<String> getAllGroupFieldNames() throws SolrServerException, IOException {
        LukeRequest lukeRequest = new LukeRequest();
        lukeRequest.setNumTerms(0);
        LukeResponse lukeResponse = lukeRequest.process(client);
        Map<String, FieldInfo> fieldInfoMap = lukeResponse.getFieldInfo();

        List<String> keys = new ArrayList<>(fieldInfoMap.keySet());
        Collections.sort(keys);
        List<String> list = new ArrayList<>();
        for (String name : keys) {
            FieldInfo info = fieldInfoMap.get(name);
            EnumSet<FieldFlag> flags = FieldInfo.parseFlags(info.getSchema());
            if (!flags.contains(FieldFlag.MULTI_VALUED)) {
                if (info.getDocs() > 0
                        && (flags.contains(FieldFlag.DOC_VALUES) || name.equals(SolrConstants.DOCSTRCT) || name.equals(SolrConstants.PI_ANCHOR))) {
                    list.add(name);
                }
            }
        }

        return list;
    }

    /**
     * getDisplayUserGeneratedContentsForPage.
     *
     * @param pi persistent identifier of the record to load UGC for
     * @return contents for the given page
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public List<DisplayUserGeneratedContent> getDisplayUserGeneratedContentsForRecord(String pi)
            throws PresentationException, IndexUnreachableException {
        return getDisplayUserGeneratedContentsForRecord(pi, null);
    }

    /**
     * Returns the user generated contents of the given record that match the given filter queries.
     *
     * @param pi persistent identifier of the record to load UGC for
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return contents for the given record, sorted by page
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public List<DisplayUserGeneratedContent> getDisplayUserGeneratedContentsForRecord(String pi, List<String> filterQueries)
            throws PresentationException, IndexUnreachableException {
        if (StringUtils.isEmpty(pi)) {
            // Include a caller stacktrace so unexpected callers (plugins/reflection/new usages)
            // can be located; the only in-tree caller now pre-checks for empty PI
            logger.warn("Cannot fetch user generated content, no PI value given.", new Throwable("caller stack"));
            return Collections.emptyList();
        }

        String query = new StringBuilder().append(SolrConstants.PI_TOPSTRUCT)
                .append(":")
                .append(pi)
                .append(SolrConstants.SOLR_QUERY_AND)
                .append(SolrConstants.DOCTYPE)
                .append(":")
                .append(DocType.UGC.name())
                .toString();

        SolrDocumentList hits = search(query, null, filterQueries);
        if (hits.isEmpty()) {
            return Collections.emptyList();
        }

        List<DisplayUserGeneratedContent> ret = new ArrayList<>(hits.size());
        for (SolrDocument doc : hits) {
            DisplayUserGeneratedContent ugc = DisplayUserGeneratedContent.buildFromSolrDoc(doc);
            if (ugc != null) {
                ret.add(ugc);
                logger.trace("Loaded UGC: {}", ugc.getLabel());
            }
        }
        Collections.sort(ret, (c1, c2) -> Integer.compare(
                c1.getPage() == null ? 0 : c1.getPage(),
                c2.getPage() == null ? 0 : c2.getPage()));

        return ret;
    }

    /**
     *
     * @param field Solr field name whose values are to be looked up
     * @param labelField Solr field name that contains the human-readable label
     * @param values set of field values for which labels are requested
     * @return Map
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @should return correct values
     */
    public Map<String, String> getLabelValuesForFacetField(String field, String labelField, Set<String> values)
            throws PresentationException, IndexUnreachableException {
        return getLabelValuesForFacetField(field, labelField, values, null);
    }

    /**
     * Returns the labels of the given facet field values from the metadata documents that match the given filter queries.
     *
     * @param field Solr field name whose values are to be looked up
     * @param labelField Solr field name that contains the human-readable label
     * @param values set of field values for which labels are requested
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @return Map
     * @throws PresentationException
     * @throws IndexUnreachableException
     */
    public Map<String, String> getLabelValuesForFacetField(String field, String labelField, Set<String> values, List<String> filterQueries)
            throws PresentationException, IndexUnreachableException {
        if (field == null || labelField == null || values == null || values.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<String, String> ret = new HashMap<>();
        Set<String> used = new HashSet<>();
        String[] fields = new String[] { "MD_VALUE", labelField };
        String queryRoot = new StringBuilder().append("+").append(SolrConstants.LABEL).append(":").append(field).append(" +(").toString();
        double pages = Math.ceil(values.size() / 10d);
        List<String> valuesList = new ArrayList<>(values);
        for (int i = 0; i < pages; ++i) {
            StringBuilder sbValueQuery = new StringBuilder();
            int start = i * 10;
            for (int j = start; j < start + 10; ++j) {
                if (j >= valuesList.size()) {
                    break;
                }
                sbValueQuery.append("MD_VALUE:\"").append(valuesList.get(j)).append('"');
            }
            sbValueQuery.append(')');

            // logger.trace("label query: {}{}", queryRoot, sbValueQuery.toString()); //NOSONAR Debug

            SolrDocumentList result = search(SolrTools.cleanUpQuery(queryRoot + sbValueQuery.toString()), Arrays.asList(fields), filterQueries);
            for (SolrDocument doc : result) {
                String value = SolrTools.getSingleFieldStringValue(doc, "MD_VALUE");
                String label = String.valueOf(doc.getFirstValue(labelField));
                if (used.contains(value + label)) {
                    continue;
                }
                if (StringUtils.isNotEmpty(value) || StringUtils.isNotEmpty(labelField)) {
                    String key = field + ":" + value;
                    if (ret.get(key) != null) {
                        // Add all found labels for each value to the string
                        ret.put(key, ret.get(key) + " / " + label);
                        // TODO truncate at certain length?
                    } else {
                        ret.put(key, label);
                    }
                    used.add(value + label);
                }
            }

        }

        return ret;
    }

    /**
     *
     * @return Base URL of the active Solr server
     */
    public String getSolrServerUrl() {
        if (client instanceof Http2SolrClient) {
            return ((Http2SolrClient) client).getBaseURL();
        }

        return null;
    }

    /**
     *
     * @return true if ping successful; false otherwise
     */
    public boolean pingSolrIndex() {
        if (client != null) {
            try {
                SolrPingResponse ping = client.ping();
                return ping.getStatus() < 400;
            } catch (SolrException | SolrServerException | IOException e) {
                logger.trace("Ping to solr failed: {}", SolrTools.extractExceptionMessageHtmlTitle(e.getMessage()));
                return false;
            }
        }

        return false;
    }

    /**
     * Checks whether the index answers an actual search query, rather than just the ping handler.
     *
     * <p>The query matches every indexed record and is therefore valid for any index; an empty index returns zero hits and still counts as
     * a successful check, because only the ability to answer a query is being verified.
     *
     * @return true if the query was answered by the index; false otherwise
     * @should return true if index online
     */
    public boolean checkSolrQueryResponse() {
        if (client == null) {
            return false;
        }

        try {
            QueryResponse resp = search(SolrConstants.PI + ":*", 0, 1, null, null, Collections.singletonList(SolrConstants.PI), null, null);
            return resp != null && resp.getResults() != null;
        } catch (PresentationException | IndexUnreachableException e) {
            logger.warn("Solr monitoring query failed: {}", SolrTools.extractExceptionMessageHtmlTitle(e.getMessage()));
            return false;
        }
    }

    /**
     *
     * @param solrField Solr field name containing the geospatial coordinates
     * @param wktRegion WKT string defining the spatial region to compute the heatmap for
     * @param query Solr query string to filter documents
     * @param filterQuery additional Solr filter query string
     * @param gridLevel heatmap grid level controlling resolution
     * @return String
     * @throws IndexUnreachableException
     * @should return non null result
     */
    public String getHeatMap(String solrField, String wktRegion, String query, String filterQuery, Integer gridLevel)
            throws IndexUnreachableException {
        return getHeatMap(solrField, wktRegion, query, filterQuery != null ? Collections.singletonList(filterQuery) : null, gridLevel);
    }

    /**
     * Returns the heatmap of the documents matching the given query and all given filter queries.
     *
     * @param solrField Solr field name containing the geospatial coordinates
     * @param wktRegion WKT string defining the spatial region to compute the heatmap for
     * @param query Solr query string to filter documents
     * @param filterQueries Solr filter queries to apply; null or empty for none
     * @param gridLevel heatmap grid level controlling resolution
     * @return String
     * @throws IndexUnreachableException
     */
    public String getHeatMap(String solrField, String wktRegion, String query, List<String> filterQueries, Integer gridLevel)
            throws IndexUnreachableException {

        HeatmapFacetMap facetMap = new HeatmapFacetMap(solrField)
                .setHeatmapFormat(HeatmapFacetMap.HeatmapFormat.INTS2D)
                .setRegionQuery(wktRegion);
        if (gridLevel != null) {
            facetMap.setGridLevel(gridLevel);
        }

        final JsonQueryRequest request = new JsonQueryRequest(new ModifiableSolrParams().set(PARAM_EXPAND_MACROS, false))
                .setQuery(SolrTools.cleanUpQuery(query))
                .setLimit(0)
                .withFacet("heatmapFacet", facetMap);
        if (filterQueries != null) {
            for (String fq : filterQueries) {
                request.withFilter(SolrTools.cleanUpQuery(fq));
            }
        }

        try {
            QueryResponse response = request.process(client);
            final NestableJsonFacet topLevelFacet = response.getJsonFacetingResponse();
            // topLevelFacet may be null when Solr returns no JSON faceting data (e.g. for
            // unknown field names that Solr silently ignores instead of erroring out).
            if (topLevelFacet == null) {
                return "{}";
            }
            final HeatmapJsonFacet heatmap = topLevelFacet.getHeatmapFacetByName("heatmapFacet");
            if (heatmap != null) {
                return getAsJson(heatmap);
            }
            return "{}";
        } catch (SolrServerException | IOException e) {
            throw new IndexUnreachableException("Error getting facet heatmap: " + e.toString());
        } catch (RemoteSolrException e) {
            // RemoteSolrException is a RuntimeException (extends SolrException) and is not caught
            // by SolrServerException above. Wrap it so IndexResource.getHeatmap() can detect
            // "undefined field" errors via SolrTools.isQuerySyntaxError() and return HTTP 400.
            throw new IndexUnreachableException("Error getting facet heatmap: " + e.toString());
        }
    }

    /**
     * @param heatmap heatmap facet result to serialize
     * @return JSON string representation of given heatmap
     */
    private static String getAsJson(HeatmapJsonFacet heatmap) {
        JSONObject json = new JSONObject();
        json.put("gridLevel", heatmap.getGridLevel());
        json.put("columns", heatmap.getNumColumns());
        json.put("rows", heatmap.getNumRows());
        json.put("minX", heatmap.getMinX());
        json.put("maxX", heatmap.getMaxX());
        json.put("minY", heatmap.getMinY());
        json.put("maxY", heatmap.getMaxY());
        JSONArray rows = new JSONArray();
        List<List<Integer>> grid = heatmap.getCountGrid();
        int count = 0;
        if (grid != null) {
            for (int row = 0; row < heatmap.getNumRows(); row++) {
                List<Integer> gridRow = grid.get(row);
                if (gridRow == null) {
                    rows.put(JSONObject.NULL);
                } else {
                    JSONArray column = new JSONArray();
                    count += gridRow.stream().mapToInt(Integer::intValue).sum();
                    column.putAll(gridRow);
                    rows.put(column);
                }
            }
        }
        json.put("count", count);
        json.put("counts_ints2D", rows);

        return json.toString();
    }

    /**
     * getPage.
     *
     * @param pi persistent identifier of the record to load the page from
     * @param order page order number (1-based) to retrieve
     * @return the PhysicalElement at the given order position within the record, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public PhysicalElement getPage(String pi, int order) throws IndexUnreachableException, PresentationException, DAOException {
        return getPage(pi, order, null);
    }

    /**
     * Returns the page with the given order of the given record if the record matches the given filter queries.
     *
     * @param pi persistent identifier of the record to load the page from
     * @param order page order number (1-based) to retrieve
     * @param filterQueries Solr filter queries the record document must match; null or empty for none
     * @return the PhysicalElement at the given order position within the record, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public PhysicalElement getPage(String pi, int order, List<String> filterQueries)
            throws IndexUnreachableException, PresentationException, DAOException {
        SolrDocument doc = getDocumentByPI(pi, filterQueries);
        if (doc != null) {
            StructElement struct = new StructElement(SolrTools.getSingleFieldStringValue(doc, SolrConstants.IDDOC), doc);
            IPageLoader pageLoader = AbstractPageLoader.create(struct, List.of(order));
            return pageLoader.getPage(order);
        }
        return null;
    }

    /**
     * getPage.
     *
     * @param struct struct element representing the record to load the page from
     * @param order page order number (1-based) to retrieve
     * @return the PhysicalElement at the given order position within the struct element
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public PhysicalElement getPage(StructElement struct, int order) throws IndexUnreachableException, PresentationException, DAOException {
        IPageLoader pageLoader = AbstractPageLoader.create(struct, List.of(order));
        return pageLoader.getPage(order);
    }

    
    public Map<String, String> getDataRepositoryNames() {
        return dataRepositoryNames;
    }

    private class TermWeightComparator implements Comparator<String> {

        private final Map<String, Long> weightMap;

        public TermWeightComparator(Map<String, Long> weightMap) {
            this.weightMap = weightMap;
        }

        @Override
        public int compare(String term1, String term2) {
            if (!weightMap.containsKey(term1) || !weightMap.containsKey(term2)) {
                return 0;
            }

            return Long.compare(weightMap.get(term1), weightMap.get(term2));
        }
    }

}