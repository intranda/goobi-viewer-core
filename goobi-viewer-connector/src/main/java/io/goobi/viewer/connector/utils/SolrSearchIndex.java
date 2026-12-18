/*
 * This file is part of the Goobi viewer Connector - OAI-PMH and SRU interfaces for digital objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.connector.utils;

import java.io.Closeable;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrQuery.ORDER;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.impl.Http2SolrClient;
import org.apache.solr.client.solrj.response.FacetField;
import org.apache.solr.client.solrj.response.FacetField.Count;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import io.goobi.viewer.connector.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.QueryInput;

/**
 * <p>
 * SolrSearchIndex class.
 * </p>
 *
 */
public class SolrSearchIndex implements Closeable {

    /** Logger for this class. */
    static final Logger logger = LogManager.getLogger(SolrSearchIndex.class);

    /** Constant <code>MAX_HITS=Integer.MAX_VALUE</code> */
    public static final int MAX_HITS = Integer.MAX_VALUE;
    private static final int TIMEOUT_SO = 300000;
    private static final int TIMEOUT_CONNECTION = 300000;
    private static final int RETRY_ATTEMPTS = 20;

    private static final String PARAM_FROM = "from";
    private static final String PARAM_UNTIL = "until";
    private static final String PARAM_SET = "set";
    private static final String PARAM_METADATA_PREFIX = "metadataPrefix";

    private long lastPing = 0;

    private SolrClient client;
    private boolean testMode;

    /**
     * <p>
     * Constructor for SolrSearchIndex.
     * </p>
     *
     * @param client a {@link org.apache.solr.client.solrj.SolrClient} object.
     * @param testMode a boolean.
     */
    public SolrSearchIndex(SolrClient client, boolean testMode) {
        this.testMode = testMode;
        if (client == null) {
            if (StringUtils.isEmpty(DataManager.getInstance().getConfiguration().getIndexUrl())) {
                logger.error("Solr URL is not configured. Cannot instantiate the OAI-PMH interface.");
                return;
            }
            this.client = getNewSolrClient(DataManager.getInstance().getConfiguration().getIndexUrl());
        } else {
            this.client = client;
        }
    }

    @Override
    public void close() throws IOException {
        if (client != null) {
            client.close();
        }
    }

    /**
     * Checks whether the server's configured URL matches that in the config file. If not, a new server instance is created.
     *
     * @should create new client if solr url changed
     * @should ping server if last ping too old
     */
    public void checkReloadNeeded() {
        if (testMode || !(client instanceof Http2SolrClient)) {
            return;
        }

        String baseUrl = ((Http2SolrClient) client).getBaseURL();
        if (!DataManager.getInstance().getConfiguration().getIndexUrl().equals(baseUrl)) {
            // Re-init Solr client if the configured Solr URL has been changed
            logger.info("Solr URL has changed, re-initializing Solr client...");
            synchronized (this) {
                try {
                    client.close();
                } catch (IOException e) {
                    logger.error(e.getMessage());
                }
                client = getNewSolrClient(DataManager.getInstance().getConfiguration().getIndexUrl());
            }
        } else if (lastPing == 0 || System.currentTimeMillis() - lastPing > 60000) {
            // Check whether the HTTP connection pool of the Solr client has been shut down and re-init
            try {
                client.ping();
            } catch (IOException | SolrServerException e) {
                logger.warn("HTTP client was closed, re-initializing Solr client...");
                synchronized (this) {
                    try {
                        client.close();
                    } catch (IOException e1) {
                        logger.error(e1.getMessage());
                    }
                    client = getNewSolrClient(DataManager.getInstance().getConfiguration().getIndexUrl());
                }
            }
            lastPing = System.currentTimeMillis();
        }
    }

    /**
     * 
     * @param solrUrl URL of the Solr core
     * @return New {@link SolrClient}
     */
    public static SolrClient getNewSolrClient(String solrUrl) {
        return SolrTools.newSolrClient(solrUrl, TIMEOUT_SO);
    }

    /**
     * Attempts multiple times to query the Solr client with the given query.
     * 
     * @param solrQuery Readily built SolrQuery object
     * @param maxTries Number of attempts to query Solr before giving up
     * @return {@link QueryResponse}
     * @throws SolrServerException if the Solr server returns an error
     * @throws IOException if an I/O error occurs
     * @should send queries with macro expansion switched off
     */
    QueryResponse querySolr(SolrQuery solrQuery, final int maxTries) throws SolrServerException, IOException {
        if (solrQuery == null) {
            throw new IllegalArgumentException("solrQuery may not be null");
        }

        // Solr replaces ${name} macros in parameter values before parsing them; the connector sends no macros, and with expansion on a value
        // could carry local parameters that the query checks never see
        solrQuery.set("expandMacros", false);
        int tries = maxTries;
        while (tries > 0) {
            tries--;
            try {
                return client.query(solrQuery);
            } catch (SolrServerException e) {
                if (tries == 0 || !(e.getMessage().toLowerCase().contains("timeout") || e.getMessage().toLowerCase().contains("timed out"))) {
                    throw e;
                }
                logger.error(e.getMessage());
            }
        }

        return new QueryResponse();
    }

    /**
     * <p>
     * search.
     * </p>
     *
     * @param query a {@link java.lang.String} object.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @throws org.apache.solr.client.solrj.SolrServerException if the Solr server returns an error
     * @return a {@link org.apache.solr.common.SolrDocumentList} object.
     * @throws IOException if an I/O error occurs
     */
    public SolrDocumentList search(String query, String filterQuerySuffix) throws SolrServerException, IOException {
        String finalQuery = query + filterQuerySuffix;
        if (!finalQuery.startsWith("+")) {
            finalQuery = "+" + finalQuery;
        }
        SolrQuery solrQuery = new SolrQuery(finalQuery);
        // logger.trace("search: {}", finalQuery); //NOSONAR Debug
        solrQuery.setRows(MAX_HITS);

        return querySolr(solrQuery, RETRY_ATTEMPTS).getResults();
    }

    /**
     * Pure Solr search method.
     *
     * @param query {@link java.lang.String}
     * @param first {@link java.lang.Integer}
     * @param rows {@link java.lang.Integer}
     * @param sortFields a {@link java.util.List} object.
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param params Additional query parameters.
     * @return {@link org.apache.solr.client.solrj.response.QueryResponse}
     * @throws org.apache.solr.client.solrj.SolrServerException if the Solr server returns an error
     * @throws IOException if an I/O error occurs
     * @should return correct results
     * @should return correct number of rows
     * @should sort results correctly
     */
    public QueryResponse search(String query, int first, int rows, List<String> sortFields, List<String> fieldList, Map<String, String> params)
            throws SolrServerException, IOException {
        return search(query, null, first, rows, sortFields, fieldList, params);
    }

    /**
     * Pure Solr search method with filter queries. Filter queries are sent as separate <code>fq</code> parameters, so the main query cannot
     * change or remove them.
     *
     * @param query {@link java.lang.String}
     * @param filterQueries Filter queries to apply; blank entries are ignored
     * @param first {@link java.lang.Integer}
     * @param rows {@link java.lang.Integer}
     * @param sortFields a {@link java.util.List} object.
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param params Additional query parameters.
     * @return {@link org.apache.solr.client.solrj.response.QueryResponse}
     * @throws org.apache.solr.client.solrj.SolrServerException if the Solr server returns an error
     * @throws IOException if an I/O error occurs
     * @should apply filter queries
     */
    public QueryResponse search(String query, List<String> filterQueries, int first, int rows, List<String> sortFields, List<String> fieldList,
            Map<String, String> params) throws SolrServerException, IOException {
        SolrQuery solrQuery = new SolrQuery(query);
        if (filterQueries != null) {
            for (String filterQuery : filterQueries) {
                if (StringUtils.isNotBlank(filterQuery)) {
                    solrQuery.addFilterQuery(filterQuery);
                }
            }
        }
        solrQuery.setStart(first);
        solrQuery.setRows(rows - first);

        if (sortFields != null && !sortFields.isEmpty()) {
            for (String sortField : sortFields) {
                solrQuery.addSort(sortField, ORDER.asc);
            }
        }
        if (fieldList != null && !fieldList.isEmpty()) {
            for (String field : fieldList) {
                if (StringUtils.isNotEmpty(field)) {
                    solrQuery.addField(field);
                }
            }
        }
        if (params != null && !params.isEmpty()) {
            for (String key : params.keySet()) {
                solrQuery.set(key, params.get(key));
            }
        }

        return querySolr(solrQuery, RETRY_ATTEMPTS);
    }

    /**
     * Searches and returns a list of {@link org.apache.solr.common.SolrDocument}.
     *
     * @param from startdate
     * @param until enddate
     * @param setSpec a {@link java.lang.String} object.
     * @param metadataPrefix a {@link java.lang.String} object.
     * @param firstRow a int.
     * @param numRows a int.
     * @param urnOnly a boolean.
     * @param additionalQuery a {@link java.lang.String} object.
     * @param fieldList Optional list of fields to return.
     * @param fieldStatistics a {@link java.util.List} object.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return list of hits as {@link org.apache.solr.common.SolrDocument}
     * @throws java.io.IOException if an I/O error occurs
     * @throws org.apache.solr.client.solrj.SolrServerException if the Solr server returns an error
     */
    public QueryResponse search(String from, String until, String setSpec, String metadataPrefix, int firstRow, int numRows, boolean urnOnly,
            String additionalQuery, String filterQuerySuffix, List<String> fieldList, List<String> fieldStatistics)
            throws IOException, SolrServerException {
        StringBuilder sbQuery = new StringBuilder(SolrSearchTools.buildQueryString(from, until, setSpec, metadataPrefix, urnOnly, additionalQuery));
        if (urnOnly) {
            sbQuery.append(" +(").append(SolrConstants.URN).append(":* ").append(SolrConstants.IMAGEURN_OAI).append(":*)");
        }
        sbQuery.append(filterQuerySuffix);
        logger.debug("OAI query: {}", StringTools.stripPatternBreakingChars(sbQuery.toString()));
        logger.trace("start: {}, rows: {}", firstRow, numRows);
        SolrQuery solrQuery = new SolrQuery(sbQuery.toString());
        solrQuery.setStart(firstRow);
        solrQuery.setRows(numRows);
        solrQuery.addSort(SolrConstants.DATECREATED, ORDER.asc);
        if (fieldList != null && !fieldList.isEmpty()) {
            for (String field : fieldList) {
                if (StringUtils.isNotEmpty(field)) {
                    solrQuery.addField(field);
                }
            }
        }
        if (fieldStatistics != null && !fieldStatistics.isEmpty()) {
            for (String field : fieldStatistics) {
                solrQuery.setGetFieldStatistics(field);
            }
        }

        QueryResponse resp = querySolr(solrQuery, RETRY_ATTEMPTS);
        logger.debug("Total hits (Solr only): {}, fetched records {} - {}", resp.getResults().getNumFound(), firstRow,
                firstRow + resp.getResults().size() - 1);

        return resp;
    }

    /**
     * There is no difference between oai_dc or mets.
     *
     * @param params a {@link java.util.Map} object.
     * @param firstRawRow a int.
     * @param numRows a int.
     * @param additionalQuery a {@link java.lang.String} object.
     * @param fieldList Optional list of fields to return.
     * @param fieldStatistics a {@link java.util.List} object.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return a {@link org.apache.solr.client.solrj.response.QueryResponse} object.
     * @throws org.apache.solr.client.solrj.SolrServerException if the Solr server returns an error
     */
    public QueryResponse getListIdentifiers(Map<String, String> params, int firstRawRow, int numRows, String additionalQuery, List<String> fieldList,
            List<String> fieldStatistics, String filterQuerySuffix) throws SolrServerException {
        try {
            return search(params.get(PARAM_FROM), params.get(PARAM_UNTIL), params.get(PARAM_SET), params.get(PARAM_METADATA_PREFIX),
                    firstRawRow, numRows, false, additionalQuery, filterQuerySuffix, fieldList, fieldStatistics);
        } catch (IOException e) {
            logger.error(e.getMessage(), e);
        }

        return null;
    }

    /**
     * listRecords display the whole meta-data of an element.
     *
     * @param params a {@link java.util.Map} object.
     * @param firstRow a int.
     * @param numRows a int.
     * @param urnOnly a boolean.
     * @param additionalQuery a {@link java.lang.String} object.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @param fieldList Optional list of fields to return.
     * @param fieldStatistics a {@link java.util.List} object.
     * @return a {@link org.apache.solr.client.solrj.response.QueryResponse} object.
     * @throws org.apache.solr.client.solrj.SolrServerException if the Solr server returns an error
     */
    public QueryResponse getListRecords(Map<String, String> params, int firstRow, int numRows, boolean urnOnly, String additionalQuery,
            String filterQuerySuffix, List<String> fieldList, List<String> fieldStatistics) throws SolrServerException {
        try {
            return search(params.get(PARAM_FROM), params.get(PARAM_UNTIL), params.get(PARAM_SET), params.get(PARAM_METADATA_PREFIX),
                    firstRow, numRows, urnOnly, additionalQuery, filterQuerySuffix, fieldList, fieldStatistics);
        } catch (IOException e) {
            logger.error(e.getMessage(), e);
        }

        return null;
    }

    /**
     * Searches for identifier and return {@link org.apache.solr.common.SolrDocument} identifier can be PPN or URN (doc or page).
     *
     * @param identifier Identifier to search
     * @param fieldList Optional list of fields to return.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return {@link org.apache.solr.common.SolrDocument}
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     * @throws IndexUnreachableException if the index cannot be reached
     * @should match the identifier literally
     */
    public SolrDocument getListRecord(final String identifier, List<String> fieldList, String filterQuerySuffix)
            throws IOException, SolrServerException {
        logger.trace("getListRecord: {}", identifier);
        SolrDocumentList ret = queryForIdentifier(identifier, 1, fieldList, filterQuerySuffix);
        if (!ret.isEmpty()) {
            return ret.get(0);
        }

        return null;
    }

    /**
     * <p>
     * isRecordExists.
     * </p>
     *
     * @param identifier a {@link java.lang.String} object.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return a boolean.
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     */
    public boolean isRecordExists(final String identifier, String filterQuerySuffix) throws SolrServerException, IOException {
        return !queryForIdentifier(identifier, 0, null, filterQuerySuffix).isEmpty();
    }

    /**
     * Removes the repository prefix from an identifier as it arrives from a harvester.
     *
     * <p>The interface prepends the configured repositoryIdentifier to every identifier it publishes, and a harvester
     * is expected to feed exactly that identifier back in a GetRecord request. The index knows the bare record
     * identifier, so the prefix has to come off again before the query.
     *
     * @param identifier identifier as supplied by the harvester
     * @return the identifier without the configured repository prefix
     * @should remove the configured prefix
     * @should return the identifier unchanged if it does not carry the prefix
     * @should return the identifier unchanged if no prefix is configured
     */
    static String stripRepositoryIdentifier(String identifier) {
        String repositoryIdentifier = DataManager.getInstance().getConfiguration().getOaiIdentifier().get("repositoryIdentifier");
        if (StringUtils.isNotEmpty(repositoryIdentifier) && identifier != null && identifier.startsWith(repositoryIdentifier)) {
            return identifier.substring(repositoryIdentifier.length());
        }

        return identifier;
    }

    /**
     * 
     * @param identifier Record identifier.
     * @param rows Number of hits to return.
     * @param fieldList Optional list of fields to return.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return {@link SolrDocumentList}
     * @throws SolrServerException if the Solr server returns an error
     * @throws IOException if an I/O error occurs
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private SolrDocumentList queryForIdentifier(final String identifier, int rows, List<String> fieldList, String filterQuerySuffix)
            throws SolrServerException, IOException {
        String useIdentifier = stripRepositoryIdentifier(identifier);
        if (useIdentifier == null) {
            return new SolrDocumentList();
        }

        StringBuilder sb = new StringBuilder();
        sb.append("+(")
                .append(QueryInput.phrase(SolrConstants.PI, useIdentifier))
                .append(' ')
                .append(QueryInput.phrase(SolrConstants.URN, useIdentifier))
                .append(' ')
                .append(QueryInput.phrase(SolrConstants.IMAGEURN, useIdentifier))
                .append(')')
                .append(filterQuerySuffix);
        logger.debug(sb);
        SolrQuery solrQuery = new SolrQuery(sb.toString());
        solrQuery.setRows(rows);
        if (fieldList != null && !fieldList.isEmpty()) {
            for (String field : fieldList) {
                if (StringUtils.isNotEmpty(field)) {
                    solrQuery.addField(field);
                }
            }
        }

        return querySolr(solrQuery, RETRY_ATTEMPTS).getResults();
    }

    /**
     * Creates a list with all available values for the given field (minus any blacklisted values).
     *
     * <p>Only values of records matching <code>filterQuerySuffix</code> are returned.
     *
     * @param field a {@link java.lang.String} object.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return a {@link java.util.List} object.
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     * @should return all values
     * @should only return values of records matching filter query suffix
     */
    public List<String> getSets(String field, String filterQuerySuffix) throws SolrServerException, IOException {
        List<String> ret = new ArrayList<>();

        SolrQuery solrQuery = new SolrQuery();
        solrQuery.setQuery(
                "+" + field + ":* " + SearchHelper.getCollectionBlacklistFilterSuffix(field) + StringUtils.defaultString(filterQuerySuffix));
        solrQuery.setStart(0);
        solrQuery.setRows(0);
        solrQuery.addFacetField(field);
        logger.trace("Set query: {}", solrQuery.getQuery());
        QueryResponse resp = querySolr(solrQuery, RETRY_ATTEMPTS);

        FacetField facetField = resp.getFacetField(field);
        if (facetField != null) {
            for (Count count : facetField.getValues()) {
                if (count.getCount() == 0) {
                    continue;
                }
                ret.add(count.getName());
            }
        }

        Collections.sort(ret);
        logger.trace("{} terms found for {}", ret.size(), field);
        return ret;
    }

    /**
     * <p>
     * getTotalHitNumber.
     * </p>
     *
     * @param params a {@link java.util.Map} object.
     * @param urnOnly a boolean.
     * @param additionalQuery a {@link java.lang.String} object.
     * @param fieldStatistics a {@link java.util.List} object.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return size of search
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     */
    public long getTotalHitNumber(Map<String, String> params, boolean urnOnly, String additionalQuery, List<String> fieldStatistics,
            String filterQuerySuffix) throws IOException, SolrServerException {
        StringBuilder sbQuery = new StringBuilder(SolrSearchTools.buildQueryString(params.get(PARAM_FROM), params.get(PARAM_UNTIL),
                params.get(PARAM_SET), params.get(PARAM_METADATA_PREFIX), urnOnly, additionalQuery));
        if (urnOnly) {
            sbQuery.append(" AND (").append(SolrConstants.URN).append(":* OR ").append(SolrConstants.IMAGEURN_OAI).append(":*)");
        }
        sbQuery.append(filterQuerySuffix);
        logger.debug("OAI query: {}", sbQuery);
        SolrQuery solrQuery = new SolrQuery(sbQuery.toString());
        solrQuery.setStart(0);
        solrQuery.setRows(0);
        solrQuery.addSort(SolrConstants.DATECREATED, ORDER.asc);
        if (fieldStatistics != null && !fieldStatistics.isEmpty()) {
            for (String field : fieldStatistics) {
                solrQuery.setGetFieldStatistics(field);
            }
        }
        QueryResponse resp = querySolr(solrQuery, RETRY_ATTEMPTS);
        long num = resp.getResults().getNumFound();
        logger.debug("Total hits: {}", num);
        return num;
    }

    /**
     * Returns the total number of page documents (DOCTYPE:PAGE with an IMAGEURN) that belong to the records matching the given OAI query. Epicur
     * emits one OAI record per page URN, so this count is needed to determine the virtual hit number (completeListSize) for ListRecords.
     *
     * @param params a {@link java.util.Map} object.
     * @param additionalQuery Additional query applied to the record-level sub-query (URN prefix blacklist + additional docstruct types).
     * @param urnPrefixBlacklistSuffix URN prefix blacklist suffix applied to the page-level query.
     * @param filterQuerySuffix Filter query suffix for the client's session (applied to the record-level sub-query, matching getListRecords; its
     *            access part is applied to the page-level query, matching the page records of EpicurFormat).
     * @return number of matching page documents
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     */
    public long getPageTotalHitNumber(Map<String, String> params, String additionalQuery, String urnPrefixBlacklistSuffix,
            String filterQuerySuffix) throws IOException, SolrServerException {
        // Sub-query selecting the same record-level documents as getListRecords (works/anchors/deleted docs with a URN or page URNs).
        StringBuilder sbRecordQuery = new StringBuilder(SolrSearchTools.buildQueryString(params.get(PARAM_FROM), params.get(PARAM_UNTIL),
                params.get(PARAM_SET), params.get(PARAM_METADATA_PREFIX), true, additionalQuery));
        sbRecordQuery.append(" +(").append(SolrConstants.URN).append(":* ").append(SolrConstants.IMAGEURN_OAI).append(":*)");
        if (StringUtils.isNotEmpty(filterQuerySuffix)) {
            sbRecordQuery.append(filterQuerySuffix);
        }

        // Page-level query, joined to the record-level sub-query via PI_TOPSTRUCT. The sub-query is passed as a parameter to avoid escaping.
        StringBuilder sbQuery = new StringBuilder("+").append(SolrConstants.DOCTYPE).append(":PAGE +").append(SolrConstants.IMAGEURN).append(":*");
        if (StringUtils.isNotEmpty(urnPrefixBlacklistSuffix)) {
            sbQuery.append(urnPrefixBlacklistSuffix);
        }
        sbQuery.append(SolrSearchTools.getAccessSuffix(filterQuerySuffix));
        logger.debug("OAI page count query: {}, sub-query: {}", sbQuery, sbRecordQuery);
        SolrQuery solrQuery = new SolrQuery(sbQuery.toString());
        solrQuery.addFilterQuery("{!join from=" + SolrConstants.PI_TOPSTRUCT + " to=" + SolrConstants.PI_TOPSTRUCT + " v=$recq}");
        solrQuery.set("recq", sbRecordQuery.toString());
        solrQuery.setStart(0);
        solrQuery.setRows(0);
        long num = querySolr(solrQuery, RETRY_ATTEMPTS).getResults().getNumFound();
        logger.debug("Total page hits: {}", num);
        return num;
    }

    /**
     * <p>
     * getEarliestRecordDatestamp.
     * </p>
     *
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return a {@link java.lang.String} object.
     * @throws SolrServerException if the Solr server returns an error
     * @throws IOException if an I/O error occurs
     */
    public String getEarliestRecordDatestamp(String filterQuerySuffix) throws SolrServerException, IOException {
        try {
            String searchStr = "+" + SolrConstants.ISWORK + ":true" + filterQuerySuffix;
            SolrQuery solrQuery = new SolrQuery(searchStr);
            solrQuery.setRows(1);
            solrQuery.addField(SolrConstants.DATECREATED);
            solrQuery.addSort(SolrConstants.DATECREATED, ORDER.asc);
            QueryResponse resp = querySolr(solrQuery, RETRY_ATTEMPTS);
            if (!resp.getResults().isEmpty()) {
                SolrDocument doc = resp.getResults().get(0);
                if (doc.getFieldValue(SolrConstants.DATECREATED) != null) {
                    LocalDateTime ldt = Instant.ofEpochMilli((Long) doc.getFieldValue(SolrConstants.DATECREATED))
                            .atZone(ZoneOffset.UTC)
                            .toLocalDateTime();
                    String yearMonthDay = ldt.format(Utils.FORMATTER_ISO8601_DATE);
                    String hourMinuteSeconde = ldt.format(Utils.FORMATTER_ISO8601_TIME);

                    return yearMonthDay + "T" + hourMinuteSeconde + "Z";
                }
            }
        } catch (NullPointerException e) {
            logger.error(e.getMessage(), e);
        }

        return "";
    }

    /**
     * If the given SolrDocument is an anchor, retrieve the latest DATEUPDATED timestamp value from its volumes.
     *
     * @param anchorDoc a {@link org.apache.solr.common.SolrDocument} object.
     * @param untilTimestamp a long.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return a long.
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     */
    public long getLatestVolumeTimestamp(SolrDocument anchorDoc, long untilTimestamp, String filterQuerySuffix)
            throws SolrServerException, IOException {
        if (anchorDoc.getFieldValue(SolrConstants.ISANCHOR) == null || !(Boolean) anchorDoc.getFieldValue(SolrConstants.ISANCHOR)) {
            return -1;
        }

        SolrDocumentList volumes = search(
                SolrConstants.ISWORK + ":true AND " + SolrConstants.PI_PARENT + ":\"" + (String) anchorDoc.getFieldValue(SolrConstants.PI) + "\"",
                filterQuerySuffix);
        if (volumes == null) {
            return -1;
        }

        long latest = 0;
        for (SolrDocument volume : volumes) {
            long volumeTimestamp = SolrSearchTools.getLatestValidDateUpdated(volume, untilTimestamp);
            if (latest < volumeTimestamp) {
                latest = volumeTimestamp;
            }
        }

        if (latest > 0) {
            return latest;
        }

        return -1;

    }

    /**
     * <p>
     * getFirstDoc.
     * </p>
     *
     * @param query a {@link java.lang.String} object.
     * @param fieldList a {@link java.util.List} object.
     * @return a {@link org.apache.solr.common.SolrDocument} object.
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     * @should return correct doc
     */
    public SolrDocument getFirstDoc(String query, List<String> fieldList) throws SolrServerException, IOException {
        logger.trace("getFirstDoc: {}", query);
        SolrDocumentList hits = search(query, 0, 1, null, fieldList, null).getResults();
        if (hits.getNumFound() > 0) {
            return hits.get(0);
        }

        return null;
    }

    /**
     * <p>
     * getFulltextFileNames.
     * </p>
     *
     * @param pi a {@link java.lang.String} object.
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return a {@link java.util.Map} object.
     * @throws org.apache.solr.client.solrj.SolrServerException if the Solr server returns an error
     * @throws IOException if an I/O error occurs
     * @should return file names correctly
     * @should only return file names of pages matching filter query suffix
     * @should apply only access part of filter query suffix to pages
     */
    public Map<Integer, String> getFulltextFileNames(String pi, String filterQuerySuffix) throws SolrServerException, IOException {
        if (pi == null) {
            throw new IllegalArgumentException("pi may not be null");
        }

        String query = new StringBuilder()
                .append('+')
                .append(SolrConstants.PI_TOPSTRUCT)
                .append(':')
                .append(pi)
                .append(" +")
                .append(SolrConstants.DOCTYPE)
                .append(':')
                .append(DocType.PAGE.name())
                .append(" +")
                .append(SolrConstants.FULLTEXTAVAILABLE)
                .append(":true")
                .append(" +")
                .append(SolrConstants.ACCESSCONDITION)
                .append(':')
                .append(SolrConstants.OPEN_ACCESS_VALUE)
                .append(SolrSearchTools.getAccessSuffix(filterQuerySuffix))
                .toString();

        QueryResponse qr = search(query, 0, MAX_HITS, Collections.singletonList(SolrConstants.ORDER),
                Arrays.asList(SolrConstants.ORDER, SolrConstants.FILENAME_ALTO, SolrConstants.FILENAME_FULLTEXT), null);
        if (!qr.getResults().isEmpty()) {
            Map<Integer, String> ret = new HashMap<>(qr.getResults().size());
            for (SolrDocument doc : qr.getResults()) {
                if (doc.containsKey(SolrConstants.FILENAME_ALTO)) {
                    ret.put((int) doc.getFieldValue(SolrConstants.ORDER), (String) doc.getFieldValue(SolrConstants.FILENAME_ALTO));
                } else if (doc.containsKey(SolrConstants.FILENAME_FULLTEXT)) {
                    ret.put((int) doc.getFieldValue(SolrConstants.ORDER), (String) doc.getFieldValue(SolrConstants.FILENAME_FULLTEXT));
                }
            }
            return ret;
        }

        return Collections.emptyMap();
    }

    /**
     * Getter for tests.
     * 
     * @return the lastPing
     */
    long getLastPing() {
        return lastPing;
    }

    /**
     * Setter for tests.
     * 
     * @param lastPing the lastPing to set
     */
    void setLastPing(long lastPing) {
        this.lastPing = lastPing;
    }

    /**
     * Getter for tests.
     * 
     * @return the client
     */
    SolrClient getClient() {
        return client;
    }

    /**
     * Getter for tests.
     * 
     * @return the testMode
     */
    boolean isTestMode() {
        return testMode;
    }

    /**
     * Setter for tests.
     * 
     * @param testMode the testMode to set
     */
    void setTestMode(boolean testMode) {
        this.testMode = testMode;
    }
}
