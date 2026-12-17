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
package io.goobi.viewer.model.search;

import java.io.Serializable;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLEncoder;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.response.FacetField;
import org.apache.solr.client.solrj.response.FacetField.Count;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.cms.collections.DynamicCollection;
import io.goobi.viewer.model.maps.IArea;
import io.goobi.viewer.model.maps.Location;
import io.goobi.viewer.model.maps.Point;
import io.goobi.viewer.model.maps.Polygon;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * Persistable search query.
 */
@Entity
@Table(name = "searches")
public class Search implements Serializable {

    private static final long serialVersionUID = -8968560376731964763L;

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(Search.class);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "search_id")
    private Long id;

    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "user_input")
    private String userInput;

    /**
     * Currently selected search type (regular, advanced, timeline, ...). This property is not private so it can be altered in unit tests (the setter
     * checks the config and may prevent setting certain values).
     */
    @Column(name = "search_type")
    private int searchType = SearchHelper.SEARCH_TYPE_REGULAR;

    /** Currently selected filter for the regular search. Possible values can be configured. */
    @Column(name = "search_filter")
    private String searchFilter = DataManager.getInstance().getConfiguration().getDefaultSearchFilter().getField();

    @Column(name = "query", nullable = false, columnDefinition = "LONGTEXT")
    private String query;

    @Column(name = "expand_query", nullable = false, columnDefinition = "LONGTEXT")
    private String expandQuery;

    /** Optional custom filter query. */
    @Column(name = "custom_filter_query", columnDefinition = "LONGTEXT")
    private String customFilterQuery;

    @Column(name = "page", nullable = false)
    private int page;

    @Column(name = "filter")
    private String facetString;

    @Column(name = "sort_field")
    private String sortString;

    @Column(name = "date_updated", nullable = false)
    private LocalDateTime dateUpdated;

    @Column(name = "last_hits_count")
    private long lastHitsCount;

    @Column(name = "new_hits_notification")
    private boolean newHitsNotification = false;

    @Column(name = "proximity_search_distance")
    private int proximitySearchDistance = 0;

    /**
     * Loads configured result groups. If none are configured or groups are disabled, use a single default group for regular search. TODO Always set
     * externally, according to context?
     */
    @Transient
    private List<SearchResultGroup> resultGroups = (!DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled()
            || DataManager.getInstance().getConfiguration().getSearchResultGroups().isEmpty())
                    ? Collections.singletonList(SearchResultGroup.createDefaultGroup())
                    : DataManager.getInstance().getConfiguration().getSearchResultGroups();

    /** Solr fields for search result sorting (usually the field from sortString and some backup fields such as ORDER and FILENAME). */
    @Transient
    private List<StringPair> sortFields = new ArrayList<>();

    /** Optional additive boost query (bq) rewarding records whose advanced-search terms co-occur within one metadata group. */
    @Transient
    private String groupBoostQuery;

    @Transient
    private boolean saved = false;

    @Transient
    private final List<String> facetFields;

    /**
     * Lists of geo-locations found by the last search.
     */
    @Transient
    private List<Location> hitLocationList = new ArrayList<>();
    @Transient
    private boolean hasGeoLocationHits = false;
    /** Metadata configuration list type (default is "searchHit"). */
    @Transient
    private String metadataListType = Configuration.METADATA_LIST_TYPE_SEARCH_HIT;

    /**
     * Empty constructor for JPA.
     */
    public Search() {
        this.facetFields = DataManager.getInstance().getConfiguration().getAllFacetFields();
    }

    /**
     * Cloning constructor. Creates a new search in a state as it might be loaded from database, i.e. without any transient fields set. In particular
     * with empty {@link #getHits()}
     *
     * @param blueprint search instance to copy state from
     */
    public Search(Search blueprint) {
        this.id = blueprint.id;
        this.owner = blueprint.owner;
        this.name = blueprint.name;
        this.userInput = blueprint.userInput;
        this.searchType = blueprint.searchType;
        this.query = blueprint.query;
        this.expandQuery = blueprint.expandQuery;
        this.searchFilter = blueprint.searchFilter;
        this.page = blueprint.page;
        this.facetString = blueprint.facetString;
        this.sortString = blueprint.sortString;
        this.sortFields = SearchHelper.parseSortString(blueprint.sortString, null);
        this.dateUpdated = blueprint.dateUpdated;
        this.lastHitsCount = blueprint.lastHitsCount;
        this.newHitsNotification = blueprint.newHitsNotification;
        this.proximitySearchDistance = blueprint.proximitySearchDistance;
        this.resultGroups = new ArrayList<>();
        for (SearchResultGroup resultGroup : blueprint.getResultGroups()) {
            this.getResultGroups().add(new SearchResultGroup(resultGroup));
        }
        this.facetFields = blueprint.facetFields;
    }

    /**
     * Creates a new Search instance.
     *
     * @param searchType numeric search type constant
     * @param searchFilter filter restricting the search scope
     * @param resultGroups result groups to search within
     */
    public Search(int searchType, SearchFilter searchFilter, List<SearchResultGroup> resultGroups) {
        this(searchType, searchFilter, resultGroups, DataManager.getInstance().getConfiguration().getAllFacetFields());
    }

    /**
     * Creates a new Search instance.
     *
     * @param searchType numeric search type constant
     * @param searchFilter filter restricting the search scope
     * @param resultGroups the {@link SearchResultGroup}s to search
     * @param facetFields the facet fields to use
     */
    public Search(int searchType, SearchFilter searchFilter, List<SearchResultGroup> resultGroups, List<String> facetFields) {
        this.searchType = searchType;
        if (searchFilter != null) {
            this.searchFilter = searchFilter.getField();
        }
        if (resultGroups != null) {
            this.resultGroups = resultGroups;
        }
        this.facetFields = facetFields;
    }

    /** {@inheritDoc} */
    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + ((id == null) ? 0 : id.hashCode());
        result = prime * result + ((owner == null) ? 0 : owner.hashCode());
        return result;
    }

    /** {@inheritDoc} */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        Search other = (Search) obj;
        if (id == null) {
            if (other.id != null) {
                return false;
            }
        } else if (!id.equals(other.id)) {
            return false;
        }
        if (owner == null) {
            if (other.owner != null) {
                return false;
            }
        } else if (!owner.equals(other.owner)) {
            return false;
        }
        return true;
    }

    /**
     * 
     * @param facets active search facets
     * @return Generated Solr query
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public String generateFinalSolrQuery(SearchFacets facets) {
        return generateFinalSolrQuery(facets, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
    }

    /**
     * 
     * @param facets active search facets
     * @param aggregationType controls how results are aggregated
     * @return Generated Solr query
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public String generateFinalSolrQuery(SearchFacets facets, SearchAggregationType aggregationType) {
        String currentQuery = SearchHelper.prepareQuery(this.query);
        String q = SearchHelper.buildFinalQuery(currentQuery, false, aggregationType);

        // Apply current facets
        String subElementQueryFilterSuffix = "";
        if (facets != null) {
            subElementQueryFilterSuffix = facets.generateSubElementFacetFilterQuery();
            if (StringUtils.isNotEmpty(subElementQueryFilterSuffix)) {
                subElementQueryFilterSuffix = " +(" + subElementQueryFilterSuffix + ")";
            }
        }

        return q + subElementQueryFilterSuffix;
    }

    /**
     * execute.
     *
     * @param facets active search facets to apply during execution
     * @param searchTerms map of search terms per field for highlighting
     * @param hitsPerPage number of hits to return per page
     * @param locale Selected locale
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should populate YEAR range facet values
     * @should populate DC unfiltered facet
     * @should populate year range facets
     * @should populate unfiltered facets for always apply fields
     * @should skip range and unfiltered facet queries if no such fields are configured
     */
    public void execute(SearchFacets facets, Map<String, Set<String>> searchTerms, int hitsPerPage, Locale locale)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        execute(facets, searchTerms, hitsPerPage, locale, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
    }

    /**
     * execute.
     *
     * @param facets active search facets to apply during execution
     * @param searchTerms map of search terms per field for highlighting
     * @param hitsPerPage number of hits to return per page
     * @param locale Selected locale
     * @param keepSolrDoc if true, retains the raw Solr document in each hit
     * @param aggregationType controls how results are aggregated
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should list only works accessible to the request
     * @should count as many works as are listed
     * @should list accessible sections without aggregation
     * @should count collection facet for accessible works
     * @should count docstruct facet for accessible works
     * @should exclude hidden record for every scenario
     * @should return open sections and pages as child hits
     * @should return open pages of work with inaccessible section as child hits
     * @should find expected works for configured queries
     * @should sort works by sort title ascending and descending
     * @should sort works by year ascending and descending
     * @should not list work matched only in inaccessible section
     */
    public void execute(SearchFacets facets, Map<String, Set<String>> searchTerms, int hitsPerPage, Locale locale, boolean keepSolrDoc,
            SearchAggregationType aggregationType)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        execute(IndexAccess.filtered(), facets, searchTerms, hitsPerPage, locale, keepSolrDoc, aggregationType);
    }

    /**
     * Executes the search through the given index access.
     *
     * <p>All queries of the search, including those that build the hits and their child hits, use the given index access, so a search
     * executed on behalf of an agent other than the one of the current thread (or without a request) lists what that agent may list.
     *
     * @param index index access of the agent the search is executed for
     * @param facets active search facets to apply during execution
     * @param searchTerms map of search terms per field for highlighting
     * @param hitsPerPage number of hits to return per page
     * @param locale Selected locale
     * @param keepSolrDoc if true, retains the raw Solr document in each hit
     * @param aggregationType controls how results are aggregated
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public void execute(IndexAccess index, SearchFacets facets, Map<String, Set<String>> searchTerms, int hitsPerPage, Locale locale,
            boolean keepSolrDoc, SearchAggregationType aggregationType)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        logger.trace("execute");
        if (facets == null) {
            throw new IllegalArgumentException("facets may not be null");
        }

        String currentQuery = SearchHelper.prepareQuery(this.query);

        String termQuery = null;
        if (searchTerms != null) {
            termQuery = SearchHelper.buildTermQuery(searchTerms.get(SearchHelper.TITLE_TERMS));
            logger.trace("termQuery: {}", termQuery);
        }

        Map<String, String> params = SearchHelper.generateQueryParams(termQuery);
        // Append the metadata-group co-occurrence boost (built from advanced-search items), if any, to the boost query
        if (StringUtils.isNotEmpty(groupBoostQuery)) {
            String bq = params.get("bq");
            params.put("bq", StringUtils.isEmpty(bq) ? groupBoostQuery : bq + " " + groupBoostQuery);
            logger.trace("group boost bq: {}", groupBoostQuery);
        }

        // Apply current facets
        List<String> activeFacetFilterQueries = facets.generateFacetFilterQueries(true);
        String subElementQueryFilterSuffix = facets.generateSubElementFacetFilterQuery();
        if (StringUtils.isNotEmpty(subElementQueryFilterSuffix)) {
            subElementQueryFilterSuffix = " +(" + subElementQueryFilterSuffix + ")";
        }
        if (logger.isTraceEnabled()) {
            for (String fq : activeFacetFilterQueries) {
                logger.debug("Facet query: {}", fq);
            }
            // Skip empty subelement facet query to avoid noisy "Subelement facet query:" lines with no value
            if (StringUtils.isNotEmpty(subElementQueryFilterSuffix)) {
                logger.debug("Subelement facet query: {}", subElementQueryFilterSuffix);
            }
        }

        String finalQuery =
                SearchHelper.buildFinalQuery(index, currentQuery + subElementQueryFilterSuffix, true, aggregationType);
        logger.debug("Final main query: {}", finalQuery);

        populateRanges(index, finalQuery, facets, resultGroups.size() == 1 ? resultGroups.get(0) : null, params);
        populateUnfilteredFacets(index, finalQuery, facets, resultGroups.size() == 1 ? resultGroups.get(0) : null, params, locale);
        populateDynamicCollectionFacets(index, finalQuery, facets, resultGroups.size() == 1 ? resultGroups.get(0) : null, params, locale);

        logger.trace("result groups: {}", this.resultGroups.size());
        for (SearchResultGroup resultGroup : this.resultGroups) {
            searchResultGroup(index, resultGroup, currentQuery, finalQuery, subElementQueryFilterSuffix, activeFacetFilterQueries, params,
                    searchTerms, facets, this.resultGroups.size() == 1, hitsPerPage, locale, keepSolrDoc, aggregationType);
        }
    }

    /**
     * 
     * @param index index access of the agent the search is executed for
     * @param resultGroup result group to search
     * @param currentQuery prepared user query string
     * @param finalQuery fully assembled Solr query with aggregation suffix
     * @param subElementQueryFilterSuffix additional filter for sub-element facets
     * @param activeFacetFilterQueries list of active Solr facet filter queries
     * @param params additional Solr query parameters
     * @param searchTerms map of search terms per field for highlighting
     * @param facets {@link SearchFacets} object
     * @param generateAvailableFacets If true, facet links will be generated from the search result
     * @param hitsPerPage number of hits to return per page
     * @param locale locale used for facet label translation
     * @param keepSolrDoc if true, retains the raw Solr document in each hit
     * @param aggregationType controls how results are aggregated
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    void searchResultGroup(IndexAccess index, SearchResultGroup resultGroup, String currentQuery, String finalQuery,
            String subElementQueryFilterSuffix, List<String> activeFacetFilterQueries, Map<String, String> params,
            Map<String, Set<String>> searchTerms, SearchFacets facets,
            boolean generateAvailableFacets, final int hitsPerPage, Locale locale, boolean keepSolrDoc, SearchAggregationType aggregationType)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        logger.trace("Result group: {}", resultGroup.getName());

        // Remove previous results
        if (!resultGroup.getHits().isEmpty()) {
            resultGroup.getHits().clear();
        }

        List<String> allFacetFields = SearchHelper.facetifyList(this.facetFields);

        // Do not filter by language here so that the calculated facets are available when switching languages (no new search executed)

        //Include this to see if any results have geo-coords and thus the geomap-faceting widget should be displayed
        if (facets.getGeoFacetting().isActive()) {
            allFacetFields.add(SolrConstants.BOOL_WKT_COORDS);
        }

        // Query-backed facet fields (dynamic collections) are never real Solr fields: always strip them from the facet field list so they are not
        // sent to Solr as facet.field. Their counts are computed separately via facet.query in populateDynamicCollectionFacets().
        allFacetFields.removeIf(f -> DataManager.getInstance().getConfiguration().isQueryFacetField(SearchHelper.defacetifyField(f)));

        List<String> allFilterQueries = new ArrayList<>();
        allFilterQueries.addAll(activeFacetFilterQueries);

        // Add custom filter query
        if (StringUtils.isNotEmpty(customFilterQuery)) {
            logger.trace("customFilterQuery: {}", customFilterQuery);
            allFilterQueries.add(customFilterQuery);
        }
        // Add result group query
        if (StringUtils.isNotEmpty(resultGroup.getQuery())) {
            allFilterQueries.add(resultGroup.getQuery());
        }

        // Extra search for child element facet values
        if (!facets.getConfiguredSubelementFacetFields().isEmpty()) {
            String extraQuery =
                    new StringBuilder().append(SearchHelper.buildFinalQuery(index, currentQuery, false, SearchAggregationType.NO_AGGREGATION))
                            .append(subElementQueryFilterSuffix)
                            .toString();
            logger.trace("extra query: {}", extraQuery);
            QueryResponse resp = index
                    .search(extraQuery, 0, 0, null, facets.getConfiguredSubelementFacetFields(),
                            Collections.singletonList(SolrConstants.IDDOC),
                            allFilterQueries, params);
            if (resp != null && resp.getFacetFields() != null) {
                // logger.trace("hits: {}", resp.getResults().getNumFound()); //NOSONAR Debug
                for (FacetField facetField : resp.getFacetFields()) {
                    String defacetifiedFieldName = SearchHelper.defacetifyField(facetField.getName());
                    FacetSorting.SortingMap<String, Long> facetResult = FacetSorting.getSortingMap(defacetifiedFieldName,
                            DataManager.getInstance().getConfiguration().getSortOrder(defacetifiedFieldName), locale);
                    for (Count count : facetField.getValues()) {
                        if (StringUtils.isEmpty(count.getName())) {
                            logger.warn("Facet for {} has no name, skipping...", facetField.getName());
                            continue;
                        }
                        facetResult.put(count.getName(), count.getCount());
                    }
                    // Use non-FACET_ field names outside of the actual faceting query
                    String fieldName = SearchHelper.defacetifyField(facetField.getName());
                    facets.getAvailableFacets()
                            .put(fieldName,
                                    FacetItem
                                            .generateFilterLinkList(facets.getAvailableFacets().get(fieldName), fieldName, facetResult,
                                                    DataManager.getInstance()
                                                            .getConfiguration()
                                                            .getHierarchicalFacetFields()
                                                            .contains(fieldName),
                                                    DataManager.getInstance().getConfiguration().getGroupToLengthForFacetField(fieldName),
                                                    facets.getLabelMap()));
                    allFacetFields.remove(facetField.getName());
                }
            }

        }

        List<String> fieldList = Arrays.asList(SolrConstants.IDDOC);
        int maxResults = 0;
        if (facets.getGeoFacetting().isActive()) {
            fieldList = Arrays.asList(SolrConstants.IDDOC, SolrConstants.WKT_COORDS, SolrConstants.LABEL, SolrConstants.PI_TOPSTRUCT,
                    SolrConstants.ISANCHOR, SolrConstants.DOCSTRCT, SolrConstants.DOCTYPE, SolrConstants.BOOL_IMAGEAVAILABLE,
                    SolrConstants.MIMETYPE);
            maxResults = DataManager.getInstance().getConfiguration().useHeatmapForFacetting() ? 0 : 100000; // limit max docs to avoid OOM
        }

        // Search for hit count + facets
        QueryResponse resp = index
                .search(finalQuery, 0, maxResults, null, allFacetFields, fieldList, allFilterQueries, params);
        if (resp.getResults() != null) {
            resultGroup.setHitsCount(resp.getResults().getNumFound());
            logger.trace("Pre-grouping search hits: {}", resultGroup.getHitsCount());
            // Check for duplicate values in the GROUPFIELD facet and subtract the number from the total hits.
            if (resp.getFacetFields() != null) {
                for (FacetField facetField : resp.getFacetFields()) {
                    if (SolrConstants.GROUPFIELD.equals(facetField.getName())) {
                        for (Count count : facetField.getValues()) {
                            if (count.getCount() > 1) {
                                setHitsCount(resultGroup.getHitsCount() - (count.getCount() - 1));
                            }
                        }
                    }
                }
            }
            if (facets.getGeoFacetting().isActive()) {
                resultGroup.setHasGeoLocationHits(resp.getFacetField(SolrConstants.BOOL_WKT_COORDS)
                        .getValues()
                        .stream()
                        .anyMatch(c -> c.getName().equalsIgnoreCase("true")));
                if (DataManager.getInstance().getConfiguration().isShowSearchHitsInGeoFacetMap(facets.getGeoFacetting().getField())) {
                    resultGroup.setHitLocationList(getLocations(facets.getGeoFacetting().getField(), resp.getResults()));
                    resultGroup.getHitLocationList().sort((l1, l2) -> Double.compare(l2.getArea().getDiameter(), l1.getArea().getDiameter())); // TODO
                }
            }
            logger.debug("Total search hits: {}", resultGroup.getHitsCount());
        }

        if (resultGroup.getHitsCount() == 0) {
            return;
        }

        // Collect available facets
        if (resp.getFacetFields() != null && generateAvailableFacets) {
            logger.trace("Generating facets");
            for (FacetField facetField : resp.getFacetFields()) {
                // logger.trace("Facet field: {}", facetField.getName());
                // Use non-FACET_ field names outside of the actual faceting query
                String defacetifiedFieldName = SearchHelper.defacetifyField(facetField.getName());
                if (SolrConstants.GROUPFIELD.equals(facetField.getName()) || facetField.getValues() == null
                        || DataManager.getInstance().getConfiguration().isAlwaysApplyFacetFieldToUnfilteredHits(defacetifiedFieldName)) {
                    continue;
                }
                FacetSorting.SortingMap<String, Long> facetResult = FacetSorting.getSortingMap(defacetifiedFieldName,
                        DataManager.getInstance().getConfiguration().getSortOrder(defacetifiedFieldName), locale);
                for (Count count : facetField.getValues()) {
                    if (StringUtils.isEmpty(count.getName())) {
                        logger.warn("Facet for {} has no name, skipping...", facetField.getName());
                        continue;
                    }
                    facetResult.put(count.getName(), count.getCount());
                }
                facets.getAvailableFacets()
                        .put(defacetifiedFieldName,
                                FacetItem.generateFilterLinkList(facets.getAvailableFacets().get(defacetifiedFieldName),
                                        defacetifiedFieldName, facetResult,
                                        DataManager.getInstance()
                                                .getConfiguration()
                                                .getHierarchicalFacetFields()
                                                .contains(defacetifiedFieldName),
                                        DataManager.getInstance().getConfiguration().getGroupToLengthForFacetField(defacetifiedFieldName),
                                        facets.getLabelMap()));
                // logger.trace("{} facets generated for field {}", facets.getAvailableFacets().get(defacetifiedFieldName).size(),
                //       facetField.getName());
            }
        }

        // If this is a group preview, use the group's configured hit count instead of paginator hits per page
        int useHitsPerPage = hitsPerPage;
        if (resultGroups.size() > 1 && resultGroup.getPreviewHitCount() > 0 && resultGroup.getPreviewHitCount() < useHitsPerPage) {
            useHitsPerPage = resultGroup.getPreviewHitCount();
        }

        int lastPage = getLastPage(useHitsPerPage);
        if (page <= 0) {
            page = 1;
        } else if (page > lastPage) {
            page = lastPage;
        }

        // Hits for the current page
        int from = (page - 1) * useHitsPerPage;

        // Expand query (child hits)
        String useExpandQuery = "";
        // Precise expand queries get their owner join built by the index access (or are dropped if the index lacks IDDOC_OWNERS)
        String preparedExpandQuery = SearchHelper.prepareExpandQuery(index, expandQuery);
        if (StringUtils.isNotEmpty(preparedExpandQuery)) {
            // Search for child hits only if initial search query is not empty (empty query means collection listing)
            useExpandQuery = SearchHelper.buildFinalQuery(index, preparedExpandQuery, false, SearchAggregationType.NO_AGGREGATION)
                    + subElementQueryFilterSuffix;
        } else if (!allFilterQueries.isEmpty() && DataManager.getInstance().getConfiguration().isUseFacetsAsExpandQuery()) {
            // If explicitly configured to use facets for expand query to produce child hits
            useExpandQuery = SearchHelper.buildFinalQuery(index, SearchHelper.buildExpandQueryFromFacets(allFilterQueries,
                    DataManager.getInstance().getConfiguration().getAllowedFacetsForExpandQuery()), false, SearchAggregationType.NO_AGGREGATION);
        }
        if (StringUtils.isNotEmpty(useExpandQuery)) {
            logger.trace("Expand query: {}", useExpandQuery);
            params.putAll(SearchHelper.getExpandQueryParams(useExpandQuery));
        }

        // For browse/non-scoring searches with no explicit user sort, relevance is degenerate (docid order); apply the
        // configured empty-search fallback sort (default: newest-updated first) instead.
        List<StringPair> useSortFields = SearchHelper.applyEmptySearchSortFallback(getAllSortFields(), sortFields,
                SearchHelper.hasTextSearchTerm(searchTerms),
                DataManager.getInstance().getConfiguration().getEmptySearchSortField());
        List<SearchHit> foundHits = Collections.emptyList();
        // Actual hits for listing
        if (SearchAggregationType.AGGREGATE_TO_TOPSTRUCT.equals(aggregationType)) {
            foundHits = SearchHelper.searchWithAggregation(index, finalQuery, from,
                    useHitsPerPage, useSortFields, null, allFilterQueries, params,
                    searchTerms, null, metadataListType, BeanUtils.getLocale(), keepSolrDoc, proximitySearchDistance, this.owner);
        } else if (SearchAggregationType.NO_AGGREGATION.equals(aggregationType)) {
            foundHits = SearchHelper.searchWithFulltext(index, finalQuery, from, useHitsPerPage, useSortFields, null, allFilterQueries, params,
                    searchTerms, null, BeanUtils.getLocale(), keepSolrDoc, proximitySearchDistance, this.owner);
        }

        resultGroup.getHits().addAll(foundHits);
    }

    /**
     * Populates absolute min/max values for range-facet sliders. Active non-range facets are included
     * in the filter queries so that the slider range reflects the currently filtered result set.
     *
     * @param index index access of the agent the search is executed for
     * @param finalQuery fully assembled Solr query with aggregation suffix
     * @param facets active search facets to populate range values into
     * @param resultGroup optional result group for additional filter query
     * @param params additional Solr query parameters
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private void populateRanges(IndexAccess index, String finalQuery, SearchFacets facets, SearchResultGroup resultGroup,
            Map<String, String> params) throws PresentationException, IndexUnreachableException {
        logger.trace("populateRanges");
        List<String> rangeFacetFields = collectRangeFacetFields();
        if (rangeFacetFields.isEmpty()) {
            return;
        }

        List<String> activeFilterQueries = facets.generateFacetFilterQueries(false);
        if (StringUtils.isNotEmpty(customFilterQuery)) {
            activeFilterQueries.add(customFilterQuery);
        }
        if (resultGroup != null) {
            activeFilterQueries.add(resultGroup.getQuery());
        }

        logger.trace("final query: {}", finalQuery);
        QueryResponse resp = index
                .search(finalQuery, 0, 0, null, rangeFacetFields, Collections.singletonList(SolrConstants.IDDOC),
                        activeFilterQueries, params);
        if (resp == null || resp.getFacetFields() == null) {
            logger.trace("No facet fields");
            return;
        }

        processRangeFacets(resp, rangeFacetFields, facets);
    }

    /**
     * Populates permanently-displayed facet lists from an unfiltered search (active facets are intentionally
     * excluded from the filter queries so that counts reflect the full result set).
     *
     * @param index index access of the agent the search is executed for
     * @param finalQuery fully assembled Solr query with aggregation suffix
     * @param facets active search facets to populate unfiltered values into
     * @param resultGroup optional result group for additional filter query
     * @param params additional Solr query parameters
     * @param locale locale used for facet label translation
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private void populateUnfilteredFacets(IndexAccess index, String finalQuery, SearchFacets facets, SearchResultGroup resultGroup,
            Map<String, String> params, Locale locale) throws PresentationException, IndexUnreachableException {
        logger.trace("populateUnfilteredFacets");
        List<String> unfilteredFacetFields = collectUnfilteredFacetFields();
        if (unfilteredFacetFields.isEmpty()) {
            return;
        }

        List<String> activeFilterQueries = new ArrayList<>(2);
        if (StringUtils.isNotEmpty(customFilterQuery)) {
            logger.trace("customFilterQuery: {}", customFilterQuery);
            activeFilterQueries.add(customFilterQuery);
        }
        if (resultGroup != null) {
            activeFilterQueries.add(resultGroup.getQuery());
        }

        logger.trace("final query: {}", finalQuery);
        QueryResponse resp = index
                .search(finalQuery, 0, 0, null, unfilteredFacetFields, Collections.singletonList(SolrConstants.IDDOC),
                        activeFilterQueries, params);
        if (resp == null || resp.getFacetFields() == null) {
            logger.trace("No facet fields");
            return;
        }

        processUnfilteredFacets(resp, unfilteredFacetFields, facets, locale);
    }

    /**
     * Populates the available facets for database-defined dynamic collections (query facets). Each collection's stored Solr query is added as a
     * Solr facet.query over the current (unfiltered) result set, and the resulting counts become {@link FacetType#QUERY} facet items under the
     * reserved {@link SolrConstants#DC_DYNAMIC} pseudo field. Counts are computed independently of active facets, consistent with other always-
     * available facets.
     *
     * @param index index access of the agent the search is executed for
     * @param finalQuery fully assembled main Solr query
     * @param facets active search facets to populate
     * @param resultGroup single result group, or null when multiple/none
     * @param params additional Solr query parameters
     * @param locale locale used to resolve collection labels
     * @throws PresentationException if any
     * @throws IndexUnreachableException if any
     */
    private void populateDynamicCollectionFacets(IndexAccess index, String finalQuery, SearchFacets facets, SearchResultGroup resultGroup,
            Map<String, String> params, Locale locale) throws PresentationException, IndexUnreachableException {
        if (!DataManager.getInstance().getConfiguration().isQueryFacetField(SolrConstants.DC_DYNAMIC)) {
            return;
        }

        List<DynamicCollection> collections;
        try {
            collections = DataManager.getInstance().getDao().getAllDynamicCollections();
        } catch (DAOException e) {
            logger.error("Could not load dynamic collections for faceting: {}", e.getMessage());
            return;
        }

        List<String> facetQueries = new ArrayList<>();
        Map<String, DynamicCollection> collectionsByQuery = new LinkedHashMap<>();
        for (DynamicCollection collection : collections) {
            if (StringUtils.isNotBlank(collection.getSolrQuery())) {
                String cleaned = SolrTools.cleanUpQuery(collection.getSolrQuery());
                facetQueries.add(cleaned);
                collectionsByQuery.put(cleaned, collection);
            }
        }
        if (facetQueries.isEmpty()) {
            return;
        }

        List<String> activeFilterQueries = new ArrayList<>(2);
        if (StringUtils.isNotEmpty(customFilterQuery)) {
            activeFilterQueries.add(customFilterQuery);
        }
        if (resultGroup != null) {
            activeFilterQueries.add(resultGroup.getQuery());
        }

        QueryResponse resp = index
                .search(finalQuery, 0, 0, null, null, facetQueries, null, Collections.singletonList(SolrConstants.IDDOC), activeFilterQueries,
                        params);
        if (resp == null || resp.getFacetQuery() == null) {
            return;
        }

        List<IFacetItem> dynColItems = new ArrayList<>();
        for (Entry<String, Integer> entry : resp.getFacetQuery().entrySet()) {
            DynamicCollection collection = collectionsByQuery.get(entry.getKey());
            if (collection == null || entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            // Display the collection's database-stored label for the locale (falls back to the identifier if untranslated)
            dynColItems.add(FacetItem.buildQueryFacetItem(SolrConstants.DC_DYNAMIC, collection.getName(), collection.getLabel(locale),
                    collection.getSolrQuery(), entry.getValue().longValue()));
        }
        if (!dynColItems.isEmpty()) {
            facets.getAvailableFacets().put(SolrConstants.DC_DYNAMIC, dynColItems);
        }
    }

    /**
     * Returns the list of range-facet field names to request from Solr. Field names are passed as-is (e.g. YEAR, not FACET_YEAR).
     *
     * @return list of range facet field names
     */
    private List<String> collectRangeFacetFields() {
        return DataManager.getInstance().getConfiguration().getRangeFacetFields();
    }

    /**
     * Returns the facetified field names for facets that must always be populated regardless of active filters (always-apply and boolean facet
     * fields).
     *
     * @return list of facetified unfiltered facet field names
     */
    private List<String> collectUnfilteredFacetFields() {
        List<String> unfilteredFacetFields = new ArrayList<>();
        for (String field : this.facetFields) {
            if (DataManager.getInstance().getConfiguration().isAlwaysApplyFacetFieldToUnfilteredHits(field)
                    || DataManager.getInstance().getConfiguration().getBooleanFacetFields().contains(field)) {
                unfilteredFacetFields.add(SearchHelper.facetifyField(field));
            }
        }
        return unfilteredFacetFields;
    }

    /**
     * Processes range-facet fields from a Solr response and populates absolute min/max values for each range slider via
     * {@link SearchFacets#populateAbsoluteMinMaxValuesForField}.
     *
     * @param resp Solr query response containing facet fields
     * @param rangeFacetFields field names to process as range facets
     * @param facets active search facets to populate
     */
    private void processRangeFacets(QueryResponse resp, List<String> rangeFacetFields, SearchFacets facets) {
        for (FacetField facetField : resp.getFacetFields()) {
            String fieldName = facetField.getName();
            if (!rangeFacetFields.contains(fieldName)) {
                continue;
            }
            SortedMap<String, Long> counts = new TreeMap<>();
            List<String> values = new ArrayList<>();
            for (Count count : facetField.getValues()) {
                if (count.getCount() > 0) {
                    counts.put(count.getName(), count.getCount());
                    values.add(count.getName());
                }
            }
            if (!values.isEmpty()) {
                facets.populateAbsoluteMinMaxValuesForField(SearchHelper.defacetifyField(fieldName), counts);
            }
        }
    }

    /**
     * Processes unfiltered facet fields from a Solr response and populates the permanently-displayed facet lists via
     * {@link FacetItem#generateFilterLinkList}.
     *
     * @param resp Solr query response containing facet fields
     * @param unfilteredFacetFields facetified field names to process
     * @param facets active search facets to populate
     * @param locale locale used for facet label translation
     */
    private void processUnfilteredFacets(QueryResponse resp, List<String> unfilteredFacetFields, SearchFacets facets, Locale locale) {
        List<String> hierarchicalFacetFields = DataManager.getInstance().getConfiguration().getHierarchicalFacetFields();
        for (FacetField facetField : resp.getFacetFields()) {
            String fieldName = facetField.getName();
            if (!unfilteredFacetFields.contains(fieldName)) {
                continue;
            }
            String defacetifiedFieldName = SearchHelper.defacetifyField(fieldName);
            FacetSorting.SortingMap<String, Long> counts = FacetSorting.getSortingMap(defacetifiedFieldName,
                    DataManager.getInstance().getConfiguration().getSortOrder(defacetifiedFieldName), locale);
            List<String> values = new ArrayList<>();
            for (Count count : facetField.getValues()) {
                if (count.getCount() > 0) {
                    counts.put(count.getName(), count.getCount());
                    values.add(count.getName());
                }
            }
            if (!values.isEmpty()) {
                facets.getAvailableFacets()
                        .put(defacetifiedFieldName,
                                FacetItem.generateFilterLinkList(facets.getAvailableFacets().get(defacetifiedFieldName),
                                        defacetifiedFieldName, counts, hierarchicalFacetFields.contains(defacetifiedFieldName),
                                        DataManager.getInstance().getConfiguration().getGroupToLengthForFacetField(defacetifiedFieldName),
                                        facets.getLabelMap()));
            }
        }
    }

    /**
     * 
     * @param solrField Solr field name containing WKT coordinate values
     * @param results list of Solr documents to extract locations from
     * @return List<Location>
     */
    private static List<Location> getLocations(String solrField, SolrDocumentList results) {
        List<Location> locations = new ArrayList<>();
        for (SolrDocument doc : results) {
            try {
                String label = (String) doc.getFieldValue(SolrConstants.LABEL);
                String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
                String docStructType = (String) doc.getFieldValue(SolrConstants.DOCSTRCT);
                String mimeType = (String) doc.getFieldValue(SolrConstants.MIMETYPE);
                boolean anchorOrGroup = SolrTools.isAnchor(doc) || SolrTools.isGroup(doc);
                // BOOL_IMAGEAVAILABLE is only written by the indexer on page docs and top/work records (ISWORK). It is
                // never set on sub-docstructs (e.g. EAD "entry"/"view"/"chapter" children) or grouped DOCTYPE:METADATA
                // docs, yet those can still carry WKT_COORDS and thus appear in geo search results here. getFieldValue
                // then returns null, and since determinePageType takes a primitive boolean, unboxing null threw a NPE
                // that escaped the IllegalArgumentException catch below. Default to false when the field is absent.
                Boolean hasImages = (Boolean) doc.getFieldValue(SolrConstants.BOOL_IMAGEAVAILABLE);
                URI uri = Location.getRecordURI(pi,
                        PageType.determinePageType(docStructType, mimeType, anchorOrGroup, Boolean.TRUE.equals(hasImages), false),
                        DataManager.getInstance().getUrlBuilder());
                locations.addAll(getLocations(doc.getFieldValue(solrField))
                        .stream()
                        .map(p -> new Location(p, label, uri))
                        .collect(Collectors.toList()));
            } catch (IllegalArgumentException e) {
                logger.error("Error parsing field {} of document {}: {}", solrField, doc.get("IDDOC"), e.getMessage());
                logger.error(e.toString(), e);
            }
        }

        return locations;
    }

    /**
     * 
     * @param o WKT string or list of WKT strings to parse
     * @return List<IArea>
     * @should parse geo coords point
     * @should parse geo coords polygon
     */
    protected static List<IArea> getLocations(Object o) {
        List<IArea> locs = new ArrayList<>();
        if (o == null) {
            return locs;
        } else if (o instanceof List) {
            for (int i = 0; i < ((List) o).size(); i++) {
                locs.addAll(getLocations(((List) o).get(i)));
            }
            return locs;
        } else if (o instanceof String) {
            String s = (String) o;
            Matcher polygonMatcher =
                    Pattern.compile("POLYGON\\(\\([0-9.\\-,E\\s]+\\)\\)").matcher(s); //NOSONAR no catastrophic backtracking detected
            while (polygonMatcher.find()) {
                String match = polygonMatcher.group();
                locs.add(new Polygon(getPoints(match)));
                s = s.replace(match, "");
                polygonMatcher = Pattern.compile("POLYGON\\(\\([0-9.\\-,E\\s]+\\)\\)").matcher(s); //NOSONAR no catastrophic backtracking detected
            }
            if (StringUtils.isNotBlank(s)) {
                locs.addAll(Arrays.asList(getPoints(s)).stream().map(p -> new Point(p[0], p[1])).collect(Collectors.toList()));
            }
            return locs;
        }
        throw new IllegalArgumentException(String.format("Unable to parse %s of type %s as location", o.toString(), o.getClass()));
    }

    /**
     * 
     * @param value WKT string containing coordinate pairs to parse
     * @return double[][]
     */
    protected static double[][] getPoints(String value) {
        List<double[]> points = new ArrayList<>();
        Matcher matcher = Pattern.compile("([0-9\\.\\-E]+)\\s([0-9\\.\\-E]+)").matcher(value); //NOSONAR   no catastrophic backtracking detected
        while (matcher.find() && matcher.groupCount() == 2) {
            points.add(parsePoint(matcher.group(1), matcher.group(2)));
        }
        return points.toArray(new double[points.size()][2]);
    }

    /**
     * 
     * @param x longitude coordinate as Number or String
     * @param y latitude coordinate as Number or String
     * @return double[][]
     */
    protected static double[] parsePoint(Object x, Object y) {
        if (x instanceof Number) {
            double[] loc = new double[2];
            loc[0] = ((Number) x).doubleValue();
            loc[1] = ((Number) y).doubleValue();
            return loc;
        } else if (x instanceof String) {
            try {
                double[] loc = new double[2];
                loc[0] = Double.parseDouble((String) x);
                loc[1] = Double.parseDouble((String) y);
                return loc;
            } catch (NumberFormatException e) {
                logger.debug(e.getMessage());
            }
        }
        throw new IllegalArgumentException(String.format("Unable to parse objects %s, %s to double array", x, y));
    }

    /**
     * Constructs a search URL using the query parameters contained in this object.
     *
     * @return the viewer search URL with query, page, sort, and facet parameters encoded
     * @throws java.io.UnsupportedEncodingException if any.
     */
    public String getUrl() throws UnsupportedEncodingException {
        StringBuilder sbUrl = new StringBuilder();
        sbUrl.append(BeanUtils.getServletPathWithHostAsUrlFromJsfContext());
        sbUrl.append('/').append(PageType.search.getName());
        sbUrl.append("/-");
        sbUrl.append('/').append(StringUtils.isNotEmpty(query) ? URLEncoder.encode(query, SearchBean.URL_ENCODING) : "-").append('/').append(page);
        sbUrl.append('/').append((StringUtils.isNotEmpty(sortString) ? sortString : "-"));
        sbUrl.append('/').append((StringUtils.isNotEmpty(facetString) ? URLEncoder.encode(facetString, SearchBean.URL_ENCODING) : "-")).append('/');
        return sbUrl.toString();
    }

    /**
     * Getter for the field <code>id</code>.
     *
     * @return the database primary key for this saved search
     */
    public Long getId() {
        return id;
    }

    /**
     * Setter for the field <code>id</code>.
     *
     * @param id the database primary key for this saved search
     */
    public void setId(Long id) {
        this.id = id;
    }

    /**
     * Getter for the field <code>owner</code>.
     *
     * @return the user who owns this saved search
     */
    public User getOwner() {
        return owner;
    }

    /**
     * Setter for the field <code>owner</code>.
     *
     * @param owner the user who owns this saved search
     */
    public void setOwner(User owner) {
        this.owner = owner;
    }

    /**
     * Getter for the field <code>name</code>.
     *
     * @return the user-defined display name for this saved search
     */
    public String getName() {
        return name;
    }

    /**
     * Setter for the field <code>name</code>.
     *
     * @param name the user-defined display name for this saved search
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Getter for the field <code>userInput</code>.
     *
     * @return the raw search string entered by the user
     */
    public String getUserInput() {
        return userInput;
    }

    /**
     * Setter for the field <code>userInput</code>.
     *
     * @param userInput the raw search string entered by the user
     */
    public void setUserInput(String userInput) {
        this.userInput = userInput;
    }

    /**
     * Getter for the field <code>searchType</code>.
     *
     * @return the numeric type constant identifying the search mode (e.g. simple, advanced)
     */
    public int getSearchType() {
        return searchType;
    }

    /**
     * Setter for the field <code>searchType</code>.
     *
     * @param searchType the numeric type constant identifying the search mode (e.g. simple, advanced)
     */
    public void setSearchType(int searchType) {
        this.searchType = searchType;
    }

    /**
     * Getter for the field <code>searchFilter</code>.
     *
     * @return the active search filter expression limiting the search scope
     */
    public String getSearchFilter() {
        return searchFilter;
    }

    /**
     * Setter for the field <code>searchFilter</code>.
     *
     * @param searchFilter the active search filter expression limiting the search scope
     */
    public void setSearchFilter(String searchFilter) {
        this.searchFilter = searchFilter;
    }

    /**
     * Getter for the field <code>query</code>.
     *
     * @return the Solr query string used for this search
     */
    public String getQuery() {
        return query;
    }

    /**
     * Setter for the field <code>query</code>.
     *
     * @param query the Solr query string used for this search
     */
    public void setQuery(String query) {
        this.query = query;
    }

    /**
     * Getter for the field <code>expandQuery</code>.
     *
     * @return the Solr query used to expand child documents into the result set
     */
    public String getExpandQuery() {
        return expandQuery;
    }

    /**
     * Setter for the field <code>expandQuery</code>.
     *
     * @param expandQuery the Solr query used to expand child documents into the result set
     */
    public void setExpandQuery(String expandQuery) {
        this.expandQuery = expandQuery;
    }

    public String getCustomFilterQuery() {
        return customFilterQuery;
    }

    public void setCustomFilterQuery(String customFilterQuery) {
        this.customFilterQuery = customFilterQuery;
    }

    /**
     * Getter for the field <code>page</code>.
     *
     * @return the current result page number (1-based)
     */
    public int getPage() {
        return page;
    }

    /**
     * Setter for the field <code>page</code>.
     *
     * @param page the current result page number (1-based)
     */
    public void setPage(int page) {
        this.page = page;
    }

    /**
     * Getter for the field <code>facetString</code>.
     *
     * @return the serialized string representation of active facet filters
     */
    public String getFacetString() {
        return facetString;
    }

    /**
     * Setter for the field <code>facetString</code>.
     *
     * @param facetString the serialized string representation of active facet filters
     */
    public void setFacetString(String facetString) {
        this.facetString = facetString;
    }

    /**
     * Getter for the field <code>sortString</code>.
     *
     * @return the serialized sort order string (prefix "!" for descending)
     */
    public String getSortString() {
        return sortString;
    }

    /**
     * Setter for the field <code>groupBoostQuery</code>.
     *
     * @param groupBoostQuery additive boost query rewarding records whose advanced-search terms co-occur within a single metadata group
     */
    public void setGroupBoostQuery(String groupBoostQuery) {
        this.groupBoostQuery = groupBoostQuery;
    }

    /**
     * Setter for the field <code>sortString</code>.
     *
     * @param sortString the serialized sort order string (prefix "!" for descending)
     * @should ignore invalid sort string
     */
    public void setSortString(String sortString) {
        if (StringUtils.isNotBlank(sortString)) {
            String s = sortString.replaceAll("[\n\r]", "_"); //NOSONAR sortString is guaranteed non-null inside the StringUtils.isNotBlank guard
            logger.trace("setSortString: {}", s);
            if (!"-".equals(sortString) && !SearchHelper.isValidSortString(sortString)) {
                // Defence in depth: the sort string is written into the paginator script and sent to Solr
                logger.warn("Invalid sort string ignored: {}", s);
                this.sortString = null;
                sortFields = SearchHelper.parseSortString(null, null);
                return;
            }
        }
        this.sortString = sortString;
        sortFields = SearchHelper.parseSortString(this.sortString, null);
    }

    /**
     * 
     * @return {@link SearchSortingOption}
     */
    public SearchSortingOption getSearchSortingOption() {
        logger.trace("getSearchSortingOption");
        if (sortFields != null && !sortFields.isEmpty()) {
            logger.trace("getSearchSortingOption: {}", new SearchSortingOption(sortFields.get(0).getOne(), "asc".equals(sortFields.get(0).getTwo())));
            return new SearchSortingOption(sortFields.get(0).getOne(), "asc".equals(sortFields.get(0).getTwo()));
        }

        return null;
    }

    /**
     * 
     * @param option sorting option containing field and direction
     */
    public void setSearchSortingOption(SearchSortingOption option) {
        logger.trace("setSearchSortingOption: {}", option);
        if (option != null) {
            setSortString((option.isDescending() ? "!" : "") + option.getField());
        }
    }

    /**
     * Returns a list of currently selected sort fields with any configured static sort fields.
     *
     * @return A list of both static and selected fields
     * @should return all fields
     */
    public List<StringPair> getAllSortFields() {
        List<String> staticSortFields = DataManager.getInstance().getConfiguration().getStaticSortFields();
        List<StringPair> ret = new ArrayList<>(staticSortFields.size() + sortFields.size());
        if (!staticSortFields.isEmpty()) {
            for (String s : staticSortFields) {
                if (s.startsWith("!")) {
                    ret.add(new StringPair(s.substring(1), "desc"));
                } else {
                    ret.add(new StringPair(s, "asc"));
                }
                logger.trace("Added static sort field: {}", s);
            }
        }
        ret.addAll(sortFields);

        return ret;
    }

    /**
     * Getter for the field <code>sortFields</code>.
     *
     * @return the list of sort fields and their directions applied to this search
     */
    public List<StringPair> getSortFields() {
        return sortFields;
    }

    /**
     * Getter for the field <code>dateUpdated</code>.
     *
     * @return the timestamp of the last update check for new hits in this saved search
     */
    public LocalDateTime getDateUpdated() {
        return dateUpdated;
    }

    /**
     * Setter for the field <code>dateUpdated</code>.
     *
     * @param dateUpdated the timestamp of the last update check for new hits in this saved search
     */
    public void setDateUpdated(LocalDateTime dateUpdated) {
        this.dateUpdated = dateUpdated;
    }

    /**
     * Getter for the field <code>lastHitsCount</code>.
     *
     * @return the number of hits recorded during the last notification check
     */
    public long getLastHitsCount() {
        return lastHitsCount;
    }

    /**
     * Setter for the field <code>lastHitsCount</code>.
     *
     * @param lastHitsCount the number of hits recorded during the last notification check
     */
    public void setLastHitsCount(long lastHitsCount) {
        this.lastHitsCount = lastHitsCount;
    }

    /**
     * isNewHitsNotification.
     *
     * @return true if email notification for new hits is enabled for this saved search, false otherwise
     */
    public boolean isNewHitsNotification() {
        return newHitsNotification;
    }

    /**
     * Setter for the field <code>newHitsNotification</code>.
     *
     * @param newHitsNotification true if email notification for new hits should be enabled for this saved search; false otherwise
     */
    public void setNewHitsNotification(boolean newHitsNotification) {
        this.newHitsNotification = newHitsNotification;
    }

    public int getProximitySearchDistance() {
        return proximitySearchDistance;
    }

    public void setProximitySearchDistance(int proximitySearchDistance) {
        this.proximitySearchDistance = proximitySearchDistance;
    }

    public List<SearchResultGroup> getResultGroups() {
        return resultGroups;
    }

    public void setResultGroups(List<SearchResultGroup> resultGroups) {
        this.resultGroups = resultGroups;
    }

    /**
     * isSaved.
     *
     * @return true if this search has been saved by the user, false otherwise
     */
    public boolean isSaved() {
        return saved;
    }

    /**
     * Setter for the field <code>saved</code>.
     *
     * @param saved true if this search has been saved by the user; false otherwise
     */
    public void setSaved(boolean saved) {
        this.saved = saved;
    }

    /**
     * Getter for the field <code>hitsCount</code>.
     *
     * @return the total number of search hits across all result groups
     */
    public long getHitsCount() {
        long ret = 0;
        if (!resultGroups.isEmpty()) {
            for (SearchResultGroup resultGroup : resultGroups) {
                ret += resultGroup.getHitsCount();
            }
        }

        return ret;
    }

    /**
     * Setter for the field <code>hitsCount</code>.
     *
     * @param hitsCount the total number of search hits to store in the first result group
     */
    public void setHitsCount(long hitsCount) {
        if (!resultGroups.isEmpty()) {
            resultGroups.get(0).setHitsCount(hitsCount);
        }
    }

    /**
     * Getter for the field <code>hits</code>.
     *
     * @return the list of search hits for the first result group, or an empty list if no result groups exist
     */
    public List<SearchHit> getHits() {
        if (!resultGroups.isEmpty()) {
            return resultGroups.get(0).getHits();
        }

        return Collections.emptyList();
    }

    /**
     * getLastPage.
     *
     * @param hitsPerPage number of hits displayed per page
     * @return a int.
     * @should match hit count and page size
     */
    public int getLastPage(int hitsPerPage) {
        long hitsCount = resultGroups.isEmpty() ? 0 : resultGroups.get(0).getHitsCount();
        int answer = 0;
        if (hitsPerPage > 0) {
            int hitsPerPageLocal = hitsPerPage;
            answer = (int) Math.floor((double) hitsCount / hitsPerPageLocal);
            if (hitsCount % hitsPerPageLocal != 0 || answer == 0) {
                answer++;
            }
        }
        return answer;
    }

    /**
     * Toggles the status of newHitsNotification and persists this search.
     *
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void toggleNotifications() throws DAOException {
        this.newHitsNotification = !this.newHitsNotification;
        DataManager.getInstance().getDao().updateSearch(this);
    }

    public List<Location> getHitsLocationList() {
        if (!resultGroups.isEmpty()) {
            return resultGroups.get(0).getHitLocationList();
        }

        return Collections.emptyList();
    }

    public boolean isHasGeoLocationHits() {
        if (!resultGroups.isEmpty()) {
            return resultGroups.get(0).isHasGeoLocationHits();
        }

        return false;
    }

    /**
     * 
     * @return true if resultGroups larger than 1; false otherwise
     */
    public boolean isGroupPreviewMode() {
        return resultGroups.size() > 1;
    }

    public String getMetadataListType() {
        return metadataListType;
    }

    public void setMetadataListType(String metadataListType) {
        this.metadataListType = metadataListType;
    }

    public List<String> getFacetFields() {
        return Collections.unmodifiableList(facetFields);
    }
}