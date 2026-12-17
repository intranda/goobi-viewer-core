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
package io.goobi.viewer.managedbeans;

import java.io.IOException;
import java.io.Serializable;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.response.FacetField.Count;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.PrettyUrlTools;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.bookmark.BookmarkList;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.maps.GeoMap;
import io.goobi.viewer.model.maps.Location;
import io.goobi.viewer.model.maps.ManualFeatureSet;
import io.goobi.viewer.model.search.AdvancedSearchFieldConfiguration;
import io.goobi.viewer.model.search.AdvancedSearchOrigin;
import io.goobi.viewer.model.search.BrowseElement;
import io.goobi.viewer.model.search.FacetItem;
import io.goobi.viewer.model.search.FilterQueryParser;
import io.goobi.viewer.model.search.IFacetItem;
import io.goobi.viewer.model.search.QuickFilterField;
import io.goobi.viewer.model.search.Search;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchFacets;
import io.goobi.viewer.model.search.SearchFilter;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.search.SearchHit;
import io.goobi.viewer.model.search.SearchInterface;
import io.goobi.viewer.model.search.SearchQueryGroup;
import io.goobi.viewer.model.search.SearchQueryItem;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.model.search.SearchQueryItemLine;
import io.goobi.viewer.model.search.SearchResultGroup;
import io.goobi.viewer.model.search.SearchSortingOption;
import io.goobi.viewer.model.search.query.QueryResult;
import io.goobi.viewer.model.search.query.SimpleQueryBuilder;
import io.goobi.viewer.model.urlresolution.ViewHistory;
import io.goobi.viewer.model.urlresolution.ViewerPath;
import io.goobi.viewer.model.urlresolution.ViewerPathBuilder;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.collections.BrowseDcElement;
import io.goobi.viewer.model.viewer.collections.CollectionView;
import io.goobi.viewer.servlets.utils.ServletUtils;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.ServerQuerySignature;
import io.goobi.viewer.solr.access.SortInput;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * JSF session-scoped backing bean for the search interface, managing search queries, facets, sorting, and result pagination. Initialised via
 * {@code @PostConstruct init()} which resets the advanced search parameters to their defaults.
 *
 * <p>
 * <b>Lifecycle:</b> Created once per HTTP session by the CDI container; survives across multiple page navigations within the same session and is
 * destroyed when the session expires.
 *
 * <p>
 * <b>Thread safety:</b> Mostly confined to the JSF request thread of the owning session. The async Excel-export download state
 * ({@code downloadReady}, {@code downloadComplete}) is held in {@code volatile} fields and guarded by a {@code synchronized} block to allow safe
 * hand-off between the JSF thread and the background download thread.
 */
@Named
@SessionScoped
public class SearchBean implements SearchInterface, Serializable {

    private static final long serialVersionUID = 6962223613432267768L;

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r);
        t.setDaemon(true);
        return t;
    });

    /**
     * Shuts down the static executor. Should be called from the servlet context listener on undeploy.
     */
    public static void shutdown() {
        EXECUTOR.shutdownNow();
    }

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(SearchBean.class);

    /** Constant <code>URL_ENCODING="UTF8"</code>. */
    public static final String URL_ENCODING = "UTF8";

    private static final String PREFIX_KEY = "KEY::";
    private static final String SEARCH_STRING_REJECTED_ATTRIBUTE = SearchBean.class.getName() + ".searchStringRejected";
    private static final String FINAL_SOLR_QUERY_ATTRIBUTE = SearchBean.class.getName() + ".finalSolrQuery|";

    private static final boolean FUZZY_SEARCH_ENABLED_INITIAL = false;

    private static final String LOG_SEARCH_TYPE_DISABLED = "Cannot set search type {} because it's disabled.";

    @Inject
    private NavigationHelper navigationHelper;
    @Inject
    private BreadcrumbBean breadcrumbBean;
    @Inject
    private UserBean userBean;
    @Inject
    private HttpServletRequest request;

    /** Max number of search hits to be displayed on one page. */
    private int hitsPerPage = DataManager.getInstance().getConfiguration().getSearchHitsPerPageDefaultValue();
    /** Variable is set to true if the use manually changes the value. Used so that the default CMS setting doesn't override the value. */
    private boolean hitsPerPageSetterCalled = false;
    /**
     * Currently selected search type (regular, advanced, timeline, ...). This property is not private so it can be altered in unit tests (the setter
     * checks the config and may prevent setting certain values).
     */
    private int activeSearchType = SearchHelper.SEARCH_TYPE_REGULAR;
    /** Currently selected filter for the regular search. Possible values can be configured. */
    private SearchFilter currentSearchFilter = DataManager.getInstance().getConfiguration().getDefaultSearchFilter();
    /** Solr query generated from the user's input (does not include facet filters or blacklists). */
    private String searchStringInternal = "";
    /** User-entered search query that is displayed in the search field after the search. */
    private String searchString = "";
    /** Individual terms extracted from the user query (used for highlighting). */
    private Map<String, Set<String>> searchTerms = new HashMap<>();

    private SearchResultGroup activeResultGroup;
    /** Selected advanced search field configuration template. */
    private String advancedSearchFieldTemplate = DataManager.getInstance().getConfiguration().getAdvancedSearchDefaultTemplateName();
    /** Current search result page. */
    private int currentPage = 1;
    /** Index of the currently open search result (used for search result browsing). */
    private int currentHitIndex = -1;
    /** Number by which currentHitIndex shall be increased or decreased. */
    private int hitIndexOperand = 0;
    private final SearchFacets facets = new SearchFacets();
    /** User-selected Solr field name by which the search results shall be sorted. A leading exclamation mark means descending sorting. */
    private SearchSortingOption searchSortingOption;
    /** Keep lists of select values, once generated, for performance reasons. */
    private final Map<String, List<StringPair>> advancedSearchSelectItems = new HashMap<>();
    /** Origin record from which the search was triggered (for back-link to TOC view). Null if not searching within a record. */
    private AdvancedSearchOrigin advancedSearchOrigin;
    /** Group of query item clusters for the advanced search. */
    // Initialised without a CDI call to avoid a circular dependency: NavigationHelper now injects
    // SearchBean via @Inject, and Weld creates a SearchBean proxy during NavigationHelper construction.
    // The proxy constructor runs field initialisers, so any CDI call here (BeanUtils.getLocale())
    // would try to instantiate NavigationHelper which in turn requests SearchBean → infinite recursion.
    // @PostConstruct init() calls resetAdvancedSearchParameters() which reinitialises this group with
    // the correct locale-aware field list.
    private SearchQueryGroup advancedSearchQueryGroup = new SearchQueryGroup(Collections.emptyList(), advancedSearchFieldTemplate);
    /** Human-readable representation of the advanced search query for displaying. */
    private String advancedSearchQueryInfo;
    /**
     * Positive queries of the non-hierarchical NOT items, collected by {@link #generateAdvancedSearchMainQuery()}. Each one excludes the
     * records it matches at the topstruct level through a filter query built when the search is executed.
     */
    private List<String> advancedSearchNegationQueries = new ArrayList<>();
    /** Current search object. Contains the results and can be used to persist search parameters in the DB. */
    private Search currentSearch;
    /** If >0, proximity search will be applied to phrase searches. */
    private int proximitySearchDistance = 0;
    /** Fuzzy search switch. */
    private boolean fuzzySearchEnabled = FUZZY_SEARCH_ENABLED_INITIAL;

    private volatile FutureTask<Boolean> downloadReady; //NOSONAR   Future is thread-save
    private volatile FutureTask<Boolean> downloadComplete; //NOSONAR   Future is thread-save

    private String filterQuery = "";

    /** Reusable Random object. */
    private final Random random = new SecureRandom();

    /**
     * Random sort field generated for the currently active search, cached and reused (instead of re-rolled on every request) so that reloading,
     * paging through or returning to a randomly sorted hit list keeps the same order. Cleared in {@link #resetSearchParameters(boolean, boolean)},
     * i.e. whenever a genuinely new search is started.
     */
    private String randomSortSeed;

    /**
     * The current {@link ViewerPath} at the time {@link #executeSearch()} was last called. Used when returning to search list from record via the
     * widget_searchResultNavigation widget
     */
    private Optional<ViewerPath> lastUsedSearchPage = Optional.empty();

    private String quickFilterDateFrom;
    private String quickFilterDateTo;
    private Map<String, String> quickFilterValues = new HashMap<>();
    private boolean quickFiltersOrigin = false;

    /**
     * Empty constructor.
     */
    public SearchBean() {
        // the emptiness inside
    }

    /**
     * init.
     */
    @PostConstruct
    public void init() {
        resetAdvancedSearchParameters();
    }

    /**
     * Required setter for ManagedProperty injection for unit tests.
     *
     * @param navigationHelper the NavigationHelper instance to inject for testing
     */
    public void setNavigationHelper(NavigationHelper navigationHelper) {
        this.navigationHelper = navigationHelper;
    }

    /**
     * Getter for unit tests.
     * 
     * 
     */
    Map<String, List<StringPair>> getAdvancedSearchSelectItems() {
        return advancedSearchSelectItems;
    }

    /**
     * clearSearchItemLists.
     *
     * @should empty the advanced search select items map
     */
    public void clearSearchItemLists() {
        advancedSearchSelectItems.clear();
    }

    /**
     * Dummy method for component cross-compatibility with CMS searches.
     *
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.PresentationException if an error occurs while loading or presenting record data
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if the index cannot be reached
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if an essential configuration element is missing
     * @should reject filter query parameter with local parameters
     * @should ignore facet links whose field carries query syntax
     * @should ignore facet links whose value carries query syntax
     */
    public String search() throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        String effectiveFilterQuery;
        try {
            effectiveFilterQuery = getEffectiveFilterQuery();
        } catch (IllegalArgumentException e) {
            throw QueryInput.rejectedQueryException();
        }
        return search(effectiveFilterQuery);
    }

    public String getEffectiveFilterQuery() {
        if (StringUtils.isNotBlank(this.filterQuery)) {
            return this.filterQuery;
        } else if (this.request != null) {
            return new FilterQueryParser().getFilterQuery(this.request).orElse("");
        } else {
            return "";
        }
    }

    /**
     * Executes the search using already set parameters. Usually called from Pretty URLs.
     *
     * @param filterQuery additional Solr filter query to restrict results
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String search(String filterQuery) throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        logger.trace("search");
        if (breadcrumbBean != null) {
            breadcrumbBean.updateBreadcrumbsForSearchHits(StringTools.decodeUrl(facets.getActiveFacetString()));
        }
        resetSearchResults();
        executeSearch(filterQuery);

        return "";
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Action method for search buttons (simple search).
     * 
     * @should not reset facets
     * @should find expected works for query syntax
     */
    @Override
    public String searchSimple() {
        return searchSimple(true, false);
    }

    @Override
    public String searchSimpleWithOrigin(boolean origin) {
        if (origin) {
            registerQuickFilterDropdownsAsActiveFacets();
        }
        String result = searchSimple();
        this.quickFiltersOrigin = origin;
        return result;
    }

    /**
     * Copies current FACET_DROPDOWN selections from {@link #quickFilterValues} into the active facets so the sidebar facet widget shows them as
     * active filters (in addition to the quickfilter dropdown UI). Existing active facets for the same fields are replaced; unrelated active facets
     * (e.g. sidebar selections) are preserved.
     */
    private void registerQuickFilterDropdownsAsActiveFacets() {
        Set<String> dropdownFields = new HashSet<>();
        for (QuickFilterField field : getQuickFilterFields()) {
            if (field.getType() == QuickFilterField.Type.FACET_DROPDOWN) {
                dropdownFields.add(field.getSolrField());
            }
        }
        if (dropdownFields.isEmpty()) {
            return;
        }

        StringBuilder combined = new StringBuilder();

        // Preserve existing active facets that are NOT controlled by the quickfilter dropdowns.
        String current = facets.getActiveFacetString();
        if (StringUtils.isNotEmpty(current) && !"-".equals(current)) {
            String decoded = current;
            try {
                decoded = URLDecoder.decode(URLDecoder.decode(current, URL_ENCODING), URL_ENCODING);
            } catch (UnsupportedEncodingException e) {
                logger.warn("Could not decode active facet string: {}", e.getMessage());
            }
            for (String entry : decoded.split(";;")) {
                if (StringUtils.isBlank(entry) || !entry.contains(":")) {
                    continue;
                }
                String entryField = entry.substring(0, entry.indexOf(':'));
                if (dropdownFields.contains(entryField)) {
                    continue;
                }
                if (combined.length() > 0) {
                    combined.append(";;");
                }
                combined.append(entry);
            }
        }

        // Append current dropdown selections.
        for (QuickFilterField field : getQuickFilterFields()) {
            if (field.getType() != QuickFilterField.Type.FACET_DROPDOWN) {
                continue;
            }
            String val = quickFilterValues.get(field.getSolrField());
            if (StringUtils.isBlank(val)) {
                continue;
            }
            if (combined.length() > 0) {
                combined.append(";;");
            }
            combined.append(field.getSolrField()).append(':').append(val);
        }

        if (combined.length() > 0) {
            facets.setActiveFacetString(combined.toString());
        } else {
            facets.resetActiveFacetString();
        }
    }

    /**
     * Reverse of {@link #registerQuickFilterDropdownsAsActiveFacets()}: copies the current active facet values back into {@link #quickFilterValues}
     * for every FACET_DROPDOWN quick filter field. This keeps the quickfilter dropdown UI in sync when an active facet is removed elsewhere (e.g. via
     * the sidebar facet widget). Fields without a matching active facet are cleared. Date range and checkbox group filters are not touched, as they
     * do not flow through the active facet system.
     */
    private void mirrorActiveFacetsToQuickFilterDropdowns() {
        if (!quickFiltersOrigin) {
            return;
        }
        for (QuickFilterField field : getQuickFilterFields()) {
            if (field.getType() != QuickFilterField.Type.FACET_DROPDOWN) {
                continue;
            }
            String solrField = field.getSolrField();
            String value = "";
            for (IFacetItem facetItem : facets.getActiveFacets()) {
                if (solrField.equals(facetItem.getField())) {
                    value = facetItem.getValue();
                    break;
                }
            }
            quickFilterValues.put(solrField, value);
        }
    }

    /**
     * Action method for search buttons (simple search) with an option to reset search parameters.
     *
     * @param resetParameters true to reset sort, filter and page before searching
     * @return Navigation outcome
     */
    public String searchSimple(boolean resetParameters) {
        return searchSimple(resetParameters, true);
    }

    /**
     * Action method for search buttons (simple search) with an option to reset search parameters and active facets.
     *
     * @param resetParameters true to reset sort, filter and page before searching
     * @param resetFacets true to clear all active facet selections
     * @return Navigation outcome
     * @should not reset facets if resetFacets false
     * @should not produce results if search terms not in index
     */
    public String searchSimple(boolean resetParameters, boolean resetFacets) {
        logger.trace("searchSimple");
        resetSearchResults();
        if (resetParameters) {
            resetSearchParameters();
            facets.resetSliderRange();
            setActiveResultGroupName("-");
        }
        if (resetFacets) {
            facets.resetActiveFacetString();
        }
        generateSimpleSearchString(searchString);
        return redirectToSearchUrl(StringConstants.PRETTY_NEWSEARCH5);
    }

    /**
     * simpleSearch.
     *
     * @param search search interface to trigger simple search on
     * @return Navigation outcome
     */
    public String simpleSearch(SearchInterface search) {
        return search.searchSimple();
    }

    /**
     * Same as <code>searchSimple()</code> but resets the current facets.
     *
     * @return Navigation outcome
     */
    public String searchSimpleResetCollections() {
        facets.resetActiveFacetString();
        return searchSimple(true, true);
    }

    /**
     * Same as <code>{@link #searchSimple()}</code> but sets the current facets to the given string.
     *
     * @param facetString encoded facet selection string to apply before searching
     * @return Navigation outcome
     */
    public String searchSimpleSetFacets(String facetString) {
        // logger.trace("searchSimpleSetFacets:{}", facetString); //NOSONAR Debug
        facets.resetActiveFacetString();
        facets.setActiveFacetString(facetString);
        return searchSimple(true, false);
    }

    /**
     * {@inheritDoc}
     *
     * @should list only accessible works in advanced search
     * @should find expected works for query syntax
     */
    @Override
    public String searchAdvanced() {
        return searchAdvanced(true);
    }

    /**
     * searchAdvanced.
     *
     * @param resetParameters true to reset sort, filter and page before searching
     * @return Navigation outcome
     * @should generate internal search string from advanced search query items
     * @should reset search parameters
     */
    public String searchAdvanced(boolean resetParameters) {
        logger.trace("searchAdvanced");
        resetSearchResults();
        if (resetParameters) {
            resetSearchParameters();
            facets.resetSliderRange();
        }
        searchStringInternal = generateAdvancedSearchMainQuery();
        setSearchStringRejected(false);

        return redirectToSearchUrl(StringConstants.PRETTY_SEARCHADVANCED5);

    }

    private String redirectToSearchUrl(String prettyUrl) {
        if (navigationHelper != null) {
            String subThemeParam = navigationHelper.getSubThemeQueryParam();
            if (StringUtils.isNotBlank(subThemeParam)) {
                try {
                    String redirectUrl = buildPrettySearchUrl(prettyUrl, subThemeParam);
                    if (StringUtils.isNotBlank(redirectUrl)) {
                        FacesContext.getCurrentInstance().getExternalContext().redirect(redirectUrl);
                        return "";
                    }
                } catch (IOException e) {
                    logger.error("Error generating advanced search url", e);
                }

            }
        }
        return prettyUrl;
    }

    private String buildPrettySearchUrl(String prettyUrl, String subThemeParam) {
        switch (prettyUrl) {
            case StringConstants.PRETTY_SEARCHADVANCED5:
            case StringConstants.PRETTY_SEARCHTERM5:
            case StringConstants.PRETTY_NEWSEARCH5:
                return PrettyUrlTools.getAbsolutePageUrl(prettyUrl, getActiveContext(), getExactSearchString(),
                        getCurrentPage(), getSortStringEncoded(), getFacets().getActiveFacetString()) + subThemeParam;
            case StringConstants.PRETTY_CMSSEARCH6:
                Optional<ViewerPath> oPath = ViewHistory.getCurrentView(BeanUtils.getRequest());
                return oPath.map(pagePath -> {
                    return PrettyUrlTools.getAbsolutePageUrl(prettyUrl, pagePath.getCmsPage().getId(),
                            getActiveContext(), this.getExactSearchString(), pagePath.getCmsPage().getListPage(), this.getSortStringEncoded(),
                            this.getFacets().getActiveFacetString());
                }).orElse("");
            default:
                return "";
        }
    }

    /**
     * Searches using currently set search string.
     *
     * @return Navigation outcome
     * @should reset search results
     */
    public String searchDirect() {
        logger.trace("searchDirect");
        resetSearchResults();
        quickFiltersOrigin = false;
        //facets.resetCurrentFacetString();
        return StringConstants.PRETTY_NEWSEARCH5;
    }

    /**
     * Executes a search for any content tagged with today's month and day.
     *
     * @return Navigation outcome
     * @should set search string starting with MONTHDAY field
     */
    public String searchToday() {
        logger.trace("searchToday");
        resetSearchResults();
        resetSearchParameters();
        facets.resetSliderRange();
        facets.resetActiveFacetString();
        generateSimpleSearchString(searchString);

        searchStringInternal = SolrConstants.MONTHDAY + ":" + DateTools.FORMATTERMONTHDAYONLY.format(DateTools.now());
        setSearchStringRejected(false);

        return StringConstants.PRETTY_NEWSEARCH5;
    }

    /**
     * Action method for the "reset" button in search forms.
     *
     * @return Navigation outcome
     * @should return correct Pretty URL ID
     */
    public String resetSearchAction() {
        logger.trace("resetSearchAction");
        reset();

        // After resetting, return to the correct search entry page
        switch (activeSearchType) {
            case SearchHelper.SEARCH_TYPE_ADVANCED:
                return StringConstants.PREFIX_PRETTY + PageType.advancedSearch.getName();
            case SearchHelper.SEARCH_TYPE_CALENDAR:
                return StringConstants.PREFIX_PRETTY + PageType.searchCalendar.getName();
            case SearchHelper.SEARCH_TYPE_TERMS:
                return StringConstants.PREFIX_PRETTY + PageType.term.getName();
            default:
                return StringConstants.PREFIX_PRETTY + PageType.search.getName();
        }
    }

    /**
     * Same as {@link #resetSearchAction()} without the redirect.
     */
    public void reset() {
        generateSimpleSearchString("");
        setCurrentPage(1);
        setExactSearchString("");
        mirrorAdvancedSearchCurrentHierarchicalFacets();
        resetSearchResults();
        resetSearchParameters(true, true);
        proximitySearchDistance = 0;
        quickFilterDateFrom = null;
        quickFilterDateTo = null;
        quickFilterValues.clear();
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Alias for {@link #resetSearchAction()}
     */
    @Override
    public String resetSearch() {
        return resetSearchAction();
    }

    /**
     * Resets variables that hold search result data. Does not reset search parameter variables such as type, filter or collection.
     * 
     * @should not throw NullPointerException under concurrent access
     * @should not throw NPE when called concurrently
     */
    public void resetSearchResults() {
        logger.trace("resetSearchResults");
        currentHitIndex = -1;
        // Capture a local reference first to avoid a TOCTOU race condition: SearchBean is
        // @SessionScoped and may be accessed by multiple request threads simultaneously
        // (e.g. two browser tabs). Without the local variable, another thread could set
        // currentSearch to null between our null-check and the subsequent field access.
        Search localSearch = currentSearch;
        if (localSearch != null) {
            localSearch.setHitsCount(0);
            localSearch.getHits().clear();
            currentSearch = null; //to indicate that no search results are expected. search is initially null anyway
        }
        // Only reset available facets here, not selected facets!
        facets.resetAvailableFacets();

        // Reset preferred record view when doing a new search
        if (navigationHelper != null) {
            navigationHelper.setPreferredView(null);
        }
    }

    /**
     * Resets general search options and type specific options for currently unused types.
     *
     * @should clear advancedSearchOrigin
     */
    public void resetSearchParameters() {
        resetSearchParameters(false, true);
    }

    /**
     * resetSearchParameters.
     *
     * @param resetAllSearchTypes true to also reset parameters for the currently active search type
     */
    public void resetSearchParameters(boolean resetAllSearchTypes) {
        resetSearchParameters(resetAllSearchTypes, true);
    }

    /**
     * Resets general search options and type specific options for currently unused types (all options if <resetAll> is true).
     *
     * @param resetAllSearchTypes If true, parameters for the currently used search type are also reset.
     * @param resetCurrentPage If true, currentPage will be reset to 1
     */
    public void resetSearchParameters(boolean resetAllSearchTypes, boolean resetCurrentPage) {
        logger.trace("resetSearchParameters; resetAllSearchTypes: {}", resetAllSearchTypes);
        this.advancedSearchOrigin = null;
        this.quickFiltersOrigin = false;
        // A genuinely new search should get a fresh random order rather than reusing the previous one
        this.randomSortSeed = null;
        CalendarBean calendarBean = BeanUtils.getCalendarBean();
        if (resetAllSearchTypes) {
            resetSimpleSearchParameters();
            resetAdvancedSearchParameters();
            this.fuzzySearchEnabled = FUZZY_SEARCH_ENABLED_INITIAL;
            if (calendarBean != null) {
                calendarBean.resetCurrentSelection();
            }
            setSortString("");
        } else {
            switch (activeSearchType) {
                case SearchHelper.SEARCH_TYPE_REGULAR:
                case SearchHelper.SEARCH_TYPE_TERMS:
                    resetAdvancedSearchParameters();
                    if (calendarBean != null) {
                        calendarBean.resetCurrentSelection();
                    }
                    setSortString("");
                    break;
                case SearchHelper.SEARCH_TYPE_ADVANCED:
                    resetSimpleSearchParameters();
                    if (calendarBean != null) {
                        calendarBean.resetCurrentSelection();
                    }
                    break;
                case SearchHelper.SEARCH_TYPE_CALENDAR:
                    resetSimpleSearchParameters();
                    resetAdvancedSearchParameters();
                    setSortString("");
                    break;
                default: // nothing
            }
        }
        if (resetCurrentPage) {
            setCurrentPage(1);
        }
    }

    /**
     * Resets search options for the simple search.
     *
     * @should clear searchString to empty and searchStringForUrl to dash
     */
    protected void resetSimpleSearchParameters() {
        logger.trace("resetSimpleSearchParameters");
        currentSearchFilter = DataManager.getInstance().getConfiguration().getDefaultSearchFilter();
        generateSimpleSearchString("");

        searchString = "";
    }

    /**
     * Resets search options for the advanced search.
     *
     * @should reinitialize advanced search query group with three default query items
     * @should preserve active DC facet value in the DC query item after reset
     */
    protected void resetAdvancedSearchParameters() {
        logger.trace("resetAdvancedSearchParameters");
        advancedSearchQueryGroup.init(
                DataManager.getInstance()
                        .getConfiguration()
                        .getAdvancedSearchFields(advancedSearchFieldTemplate, true, BeanUtils.getLocale().getLanguage()),
                advancedSearchFieldTemplate);
        // If currentCollection is set, pre-select it in the advanced search menu
        mirrorAdvancedSearchCurrentHierarchicalFacets();
    }

    /**
     * Clears the "search in current record" term (advanced query item index 1) without touching the rest of the advanced-search query group. Called
     * on record navigation so the term does not leak from one record into the next.
     *
     * @should clear the search in current item term
     */
    public void resetSearchInCurrentItemTerm() {
        List<SearchQueryItem> items = advancedSearchQueryGroup.getQueryItems();
        if (items.size() > 1) {
            items.get(1).setValue("");
        }
    }

    /**
     * "Setter" for resetting the query item list via a f:setPropertyActionListener.
     *
     * @param reset true to reset advanced search query items to defaults
     */
    public void setAdvancedQueryItemsReset(boolean reset) {
        logger.trace("setAdvancedQueryItemsReset");
        if (reset) {
            resetAdvancedSearchParameters();
        }
    }

    /**
     * Generates a Solr query string out of advancedQueryItems (does not contains facets or blacklists).
     *
     * @return Generated query
     * @throws IndexUnreachableException if the index cannot be reached
     * @should construct query correctly
     * @should construct query info correctly
     * @should include both range bounds in query info
     * @should include both range bounds in query info for NOT item
     * @should add multiple facets for the same field correctly
     * @should add multiple facets for the same field correctly if field already in current facets
     * @should only add identical facets once
     * @should not add more facets if field value combo already in current facets
     * @should not replace obsolete facets with duplicates
     * @should remove facets that are not matched among query items
     * @should add hierarchical NOT item as an exclusion facet
     */
    String generateAdvancedSearchMainQuery() {
        logger.trace("generateAdvancedSearchMainQuery");
        StringBuilder sb = new StringBuilder("(");
        StringBuilder sbInfo = new StringBuilder();
        searchTerms.clear();
        StringBuilder sbCurrentCollection = new StringBuilder();
        this.advancedSearchNegationQueries = new ArrayList<>();
        Set<String> usedHierarchicalFields = new HashSet<>();
        Set<String> usedFieldValuePairs = new HashSet<>();
        this.proximitySearchDistance = 0;
        for (SearchQueryItem item : advancedSearchQueryGroup.getQueryItems()) {
            for (SearchQueryItemLine line : item.getLines()) {
                logger.trace("Query item line: {}:{}", item.getField(), line.getValue()); //NOSONAR Debug
                if (StringUtils.isEmpty(item.getField())) {
                    continue;
                }
                if (sbInfo.length() > 1) {
                    sbInfo.append(' ');
                }
                if (StringUtils.isNotEmpty(item.getValue())) {
                    sbInfo.append(ViewerResourceBundle.getTranslation("searchOperator_" + line.getOperator().name(),
                            BeanUtils.getLocale()))
                            .append(' ');
                }

                // Generate the hierarchical facet parameter from query items
                if (item.isHierarchical()) {
                    // logger.trace("{} is hierarchical", queryItem.getField()); //NOSONAR Debug
                    usedHierarchicalFields.add(item.getField());
                    if (StringUtils.isBlank(item.getValue())) {
                        continue;
                    }

                    String exclusionMarker = SearchItemOperator.NOT.equals(line.getOperator()) ? FacetItem.EXCLUDE_PREFIX : "";

                    // Skip identical hierarchical items

                    // Find existing facet items that can be re-purposed for the existing facets
                    boolean skipQueryItem = false;
                    for (IFacetItem facetItem : facets.getActiveFacets()) {
                        // logger.trace("checking facet item: {}", facetItem.getLink()); //NOSONAR Debug
                        if (!facetItem.getField().equals(item.getField())) {
                            continue;
                        }
                        if (usedFieldValuePairs.contains(facetItem.getLink())) {
                            // logger.trace("facet item already handled: {}", facetItem.getLink()); //NOSONAR Debug
                            continue;
                        }
                        if (!usedFieldValuePairs.contains(exclusionMarker + item.getField() + ":" + item.getValue())) {
                            facetItem.setLink(exclusionMarker + item.getField() + ":" + item.getValue());
                            usedFieldValuePairs.add(facetItem.getLink());
                            // logger.trace("reuse facet item: {}", facetItem); //NOSONAR Debug
                            skipQueryItem = true;
                            break;
                        }
                    }

                    if (!skipQueryItem) {
                        String itemQuery =
                                new StringBuilder().append(exclusionMarker)
                                        .append(item.getField())
                                        .append(':')
                                        .append(item.getValue().trim())
                                        .toString();
                        // logger.trace("item query: {}", itemQuery); //NOSONAR Debug

                        // Check whether this combination already exists and skip, if that's the case
                        if (usedFieldValuePairs.contains(itemQuery)) {
                            // logger.trace("facet item already exists: {}", itemQuery); //NOSONAR Debug
                            continue;
                        }
                        usedFieldValuePairs.add(itemQuery);

                        sbCurrentCollection.append(itemQuery).append(";;");

                        sbInfo.append('(')
                                .append(ViewerResourceBundle.getTranslation(item.getField(), BeanUtils.getLocale()))
                                .append(": \"")
                                .append(ViewerResourceBundle.getTranslation(item.getValue(), BeanUtils.getLocale()))
                                .append('"')
                                .append(')');
                    }
                    continue;
                }

                // Non-hierarchical fields
                if (searchTerms.get(SolrConstants.FULLTEXT) == null) {
                    searchTerms.put(SolrConstants.FULLTEXT, new HashSet<>());
                }

                String itemQuery = null;
                if (SolrConstants.BOOKMARKS.equals(item.getField())) {

                    // Bookmark list search
                    if (StringUtils.isEmpty(item.getValue())) {
                        continue;
                    }

                    String key = getBookmarkListSharedKey();
                    String name = getBookmarkListName();

                    if (StringUtils.isNotBlank(key)) {
                        try {
                            BookmarkList bookmarkList = DataManager.getInstance().getDao().getBookmarkListByShareKey(key);
                            if (bookmarkList != null) {
                                item.setValue(bookmarkList.getName());
                                itemQuery = bookmarkList.getFilterQuery();
                            }
                        } catch (DAOException e) {
                            logger.error(e.toString(), e);
                        }
                    } else if (StringUtils.isNotBlank(name) && !"session".equals(name)) {
                        try {
                            BookmarkList bookmarkList = DataManager.getInstance().getDao().getBookmarkList(name, null);
                            if (bookmarkList != null) {
                                item.setValue(bookmarkList.getName());
                                itemQuery = bookmarkList.getFilterQuery();
                            }
                        } catch (DAOException e) {
                            logger.error(e.toString(), e);
                        }
                    } else if (userBean.isLoggedIn()) {
                        // User bookmark list
                        try {
                            BookmarkList bookmarkList = DataManager.getInstance().getDao().getBookmarkList(item.getValue(), userBean.getUser());
                            if (bookmarkList != null) {
                                itemQuery = bookmarkList.getFilterQuery();
                            }
                        } catch (DAOException e) {
                            logger.error(e.getMessage(), e);
                        }
                    } else {
                        // Session bookmark list
                        Optional<BookmarkList> obs =
                                DataManager.getInstance().getBookmarkManager().getBookmarkList(BeanUtils.getSession());
                        if (obs.isPresent()) {
                            itemQuery = obs.get().getFilterQuery();
                        }
                    }
                    if (StringUtils.isEmpty(itemQuery)) {
                        // Skip empty bookmark list
                        continue;
                    }
                } else {
                    // Generate item query
                    itemQuery = item.generateQuery(searchTerms.get(SolrConstants.FULLTEXT), true, fuzzySearchEnabled);
                    this.proximitySearchDistance = Math.max(this.proximitySearchDistance, item.getProximitySearchDistance());
                }

                logger.trace("Item query: {}", itemQuery);
                if (StringUtils.isNotEmpty(item.getValue())) {
                    String infoFieldLabel =
                            SearchHelper.SEARCH_FILTER_ALL.getField().equals(item.getField()) ? item.getLabel() : item.getField();
                    sbInfo.append('(').append(ViewerResourceBundle.getTranslation(infoFieldLabel, BeanUtils.getLocale())).append(": ");
                    if (SearchItemOperator.AND == line.getOperator() && SolrConstants.BOOKMARKS.equals(item.getField())
                            && !userBean.isLoggedIn()) {
                        // Session bookmark list value
                        sbInfo.append(ViewerResourceBundle.getTranslation("bookmarkList_session", BeanUtils.getLocale()));
                    } else {
                        appendQueryInfoValue(sbInfo, item);
                    }
                    sbInfo.append(')');
                }

                if (!itemQuery.isEmpty()) {
                    if (sb.length() > 1) {
                        sb.append(' ');
                    }
                    sb.append(itemQuery);
                }

                // A NOT operator on a non-hierarchical field must exclude at the topstruct (work) level. The inline
                // "-(body)" appended above is evaluated inside the aggregation join {!join from=PI_TOPSTRUCT to=PI}+(...),
                // so a value carried by a sub-element doc would not exclude the parent work. The positive body is kept for a
                // top-level exclusion filter query that removes any work having the value on one of its docs the agent may list.
                if (SearchItemOperator.NOT == line.getOperator() && itemQuery.startsWith("-")) {
                    // Strip the leading '-' to get the positive "(body)"; reuses generateQuery's field/phrase/escape logic.
                    advancedSearchNegationQueries.add(itemQuery.substring(1));
                }
            }
        }

        // Clean up hierarchical facet items whose field has been matched to existing query items but not its value (obsolete facets)
        Set<IFacetItem> toRemove = new HashSet<>();
        for (IFacetItem facetItem : facets.getActiveFacets()) {
            if (facetItem.isHierarchial() && usedHierarchicalFields.contains(facetItem.getField())
                    && !usedFieldValuePairs.contains(facetItem.getLink())) {
                toRemove.add(facetItem);
            }
        }
        if (!toRemove.isEmpty()) {
            // Use removeActiveFacets() to hold the correct lock used by write operations.
            facets.removeActiveFacets(toRemove);
        }

        // Add this group's query part to the main query
        if (!sb.isEmpty()) {
            sb.append(')');
        }
        if (sb.toString().equals("()")) {
            sb.delete(0, 2);
        }
        if (!sbCurrentCollection.isEmpty()) {
            logger.trace("{} + {}", facets.getActiveFacetStringPrefix(), sbCurrentCollection);
            facets.setActiveFacetString(facets.getActiveFacetStringPrefix() + sbCurrentCollection.toString());
        } else {
            facets.setActiveFacetString(facets.getActiveFacetString());
        }

        advancedSearchQueryInfo = sbInfo.toString();
        // Quickfix for single hierarchical item query info having an opening parenthesis only
        if (advancedSearchQueryInfo.startsWith("(") && !advancedSearchQueryInfo.endsWith(")")) {
            advancedSearchQueryInfo = advancedSearchQueryInfo.substring(1);
        }
        logger.trace("query info: {}", advancedSearchQueryInfo);
        logger.debug("advanced query: {}", sb);

        return sb.toString();
    }

    /**
     * Appends the human-readable value of the given query item to the advanced search query info.
     *
     * @param sbInfo Query info builder to append to
     * @param item Query item whose value(s) to append
     */
    private static void appendQueryInfoValue(StringBuilder sbInfo, SearchQueryItem item) {
        if (item.isRangeQuery()) {
            sbInfo.append('[').append(item.getValue()).append(" - ").append(item.getValue2()).append(']');
        } else if (item.isDisplaySelectItems()) {
            sbInfo.append(ViewerResourceBundle.getTranslation(item.getValue(), BeanUtils.getLocale()));
        } else {
            sbInfo.append(item.getValue());
        }
    }

    /**
     * executeSearch.
     *
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should set advancedSearchOrigin from cms page when current page is a cms page
     * @should not set advancedSearchOrigin when cms page id is null
     * @should not exclude a work for a NOT item that only matches a section the agent may not list
     * @should reject only the search of the request with the rejected search string
     * @should reject sort by a field the index does not know and reset the sort
     * @should search with a configured default sort field that no document has
     */
    public void executeSearch() throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        executeSearch("");
    }

    /**
     * executeSearch.
     *
     * @param filterQuery additional Solr filter query to restrict results
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public void executeSearch(String filterQuery)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        logger.debug("executeSearch; searchString: {}", searchStringInternal);
        if (isSearchStringRejected()) {
            setSearchStringRejected(false);
            throw QueryInput.rejectedQueryException();
        }
        if (searchSortingOption != null && !SortInput.isAllowed(searchSortingOption.getSortString(), configuredSortFields())) {
            // The sort option lives in the session; without the reset every later search of the session would be rejected as well
            setSortString("-");
            throw QueryInput.rejectedQueryException();
        }
        mirrorAdvancedSearchCurrentHierarchicalFacets();
        mirrorActiveFacetsToQuickFilterDropdowns();

        // Only record a CMS page origin for a persisted page (id != null); a transient page would yield an
        // origin without a resolvable back-link target, making getOriginUrl() throw during rendering
        if (this.navigationHelper != null && this.navigationHelper.isCmsPage()) {
            CMSPage currentCmsPage = this.navigationHelper.getCurrentCMSPage();
            if (currentCmsPage != null && currentCmsPage.getId() != null) {
                this.advancedSearchOrigin = new AdvancedSearchOrigin(currentCmsPage);
            }
        }

        // Create SearchQueryGroup from query
        if (activeSearchType == SearchHelper.SEARCH_TYPE_ADVANCED && advancedSearchQueryGroup.isBlank()) {
            SearchQueryGroup parsedGroup =
                    SearchHelper.parseSearchQueryGroupFromQuery(searchStringInternal.replace("\\", ""), facets.getActiveFacetString(),
                            advancedSearchFieldTemplate, navigationHelper.getLocaleString());
            advancedSearchQueryGroup.injectItems(parsedGroup.getQueryItems());
        }

        //remember the current page to return to hit list in widget_searchResultNavigation
        setLastUsedSearchPage();

        // If hitsPerPage is not one of the available values, reset to default
        if (!hitsPerPageSetterCalled && !DataManager.getInstance().getConfiguration().getSearchHitsPerPageValues().contains(hitsPerPage)) {
            hitsPerPage = DataManager.getInstance().getConfiguration().getSearchHitsPerPageDefaultValue();
            logger.trace("hitsPerPage reset to {}", hitsPerPage);
        }
        // setHitsPerPageSetterCalled(false);

        if (searchSortingOption != null && StringUtils.isEmpty(searchSortingOption.getSortString())) {
            setSortString(DataManager.getInstance().getConfiguration().getDefaultSortField(BeanUtils.getLocale().getLanguage()));
            logger.trace("Using default sorting: {}", searchSortingOption.getSortString());
        }

        // Init search object using a local variable first to avoid NPE from concurrent
        // resetSearchResults() calls (SearchBean is @SessionScoped and may be accessed by
        // multiple request threads simultaneously; assigning to currentSearch only once,
        // after full initialization, ensures the local reference stays non-null throughout).
        Search newSearch = new Search(activeSearchType, currentSearchFilter, getResultGroupsForSearchExecution());
        newSearch.setUserInput(searchString);
        newSearch.setQuery(searchStringInternal);
        // Boost records whose advanced-search terms co-occur within a single metadata group
        if (activeSearchType == SearchHelper.SEARCH_TYPE_ADVANCED
                && DataManager.getInstance().getConfiguration().isSearchGroupCooccurrenceBoostEnabled()) {
            newSearch.setGroupBoostQuery(SearchHelper.buildGroupCooccurrenceBoostQuery(IndexAccess.filtered(),
                    advancedSearchQueryGroup.getQueryItems(), DataManager.getInstance().getConfiguration().getSearchGroupCooccurrenceBoostWeight()));
        }
        newSearch.setPage(currentPage);
        newSearch.setSortString(searchSortingOption != null ? searchSortingOption.getSortString() : null);
        newSearch.setFacetString(facets.getActiveFacetString());
        newSearch.setProximitySearchDistance(proximitySearchDistance);
        StringBuilder sbFilterQuery = new StringBuilder();
        String templateQuery = DataManager.getInstance().getConfiguration().getAdvancedSearchTemplateQuery(advancedSearchFieldTemplate);
        if (StringUtils.isNotEmpty(templateQuery)) {
            sbFilterQuery.append(" +(").append(templateQuery).append(")");
        }
        if (StringUtils.isNotEmpty(filterQuery) && !filterQuery.startsWith("{!")) {
            sbFilterQuery.append(" +(").append(filterQuery).append(")");
        } else if (StringUtils.isNotEmpty(filterQuery)) {
            sbFilterQuery.append(filterQuery);
        }

        if (StringUtils.isNotEmpty(this.filterQuery) && !this.filterQuery.startsWith("{!")) {
            sbFilterQuery.append(" +(").append(this.filterQuery).append(")");
        } else if (StringUtils.isNotEmpty(this.filterQuery)) {
            sbFilterQuery.append(this.filterQuery);
        }
        sbFilterQuery.append(navigationHelper.getSubThemeDiscriminatorQuerySuffix());

        if (activeSearchType == SearchHelper.SEARCH_TYPE_REGULAR && quickFiltersOrigin) {
            appendQuickFilterQueries(sbFilterQuery);
        }

        // Topstruct-level exclusion for non-hierarchical NOT items (see generateAdvancedSearchMainQuery); applied as fq
        // so it excludes at the work level after the aggregation join, without altering the stored/bookmarkable query.
        String negationFilterQuery;
        try {
            negationFilterQuery = getAdvancedSearchNegationFilterQuery();
        } catch (IllegalArgumentException e) {
            throw QueryInput.rejectedQueryException();
        }
        if (negationFilterQuery != null) {
            sbFilterQuery.append(" +").append(negationFilterQuery);
            logger.debug("Applied negation filter query: {}", negationFilterQuery);
        }

        newSearch.setCustomFilterQuery(sbFilterQuery.toString().trim());
        // logger.trace("Custom filter query: {}", sbFilterQuery.toString().trim());

        // When searching in MONTHDAY, add a term so that an expand query is created
        if (searchStringInternal.startsWith(SolrConstants.MONTHDAY)) {
            searchTerms.put(SolrConstants.MONTHDAY, Collections.singleton(searchStringInternal.substring(SolrConstants.MONTHDAY.length() + 1)));
            if (logger.isTraceEnabled()) {
                logger.trace("monthday terms: {}", searchTerms.get(SolrConstants.MONTHDAY).iterator().next());
            }
        }

        // Add search hit aggregation parameters, if enabled
        if (!searchTerms.isEmpty()) {
            List<String> additionalExpandQueryfields = new ArrayList<>();
            // Add MONTHDAY to the list of expand query fields
            if (searchStringInternal.startsWith(SolrConstants.MONTHDAY)) {
                additionalExpandQueryfields.add(SolrConstants.MONTHDAY);
            }
            // If no user input available, add terms fields to additional expand query fields
            if (StringUtils.isEmpty(searchString)) {
                for (String key : searchTerms.keySet()) {
                    if (!SearchHelper.TITLE_TERMS.equals(key)) {
                        additionalExpandQueryfields.add(key);
                    }
                }
            }
            String expandQuery = activeSearchType == 1
                    ? SearchHelper.generateAdvancedExpandQuery(advancedSearchQueryGroup, fuzzySearchEnabled)
                    : SearchHelper.generateExpandQuery(
                            SearchHelper.getExpandQueryFieldList(activeSearchType, currentSearchFilter, advancedSearchQueryGroup,
                                    additionalExpandQueryfields),
                            searchTerms, proximitySearchDistance);
            if (StringUtils.isEmpty(expandQuery) && activeSearchType == SearchHelper.SEARCH_TYPE_TERMS) {
                expandQuery = searchStringInternal;
            }
            newSearch.setExpandQuery(expandQuery);
        }

        // Override default result groups config if active group selected
        if (activeResultGroup != null) {
            newSearch.setResultGroups(Collections.singletonList(activeResultGroup));
        }

        // Publish the fully initialized search object to the instance field
        currentSearch = newSearch;
        currentSearch.execute(facets, searchTerms, hitsPerPage, navigationHelper.getLocale());

        // Make sure the current page isn't higher than the number of pages (e.g. when changing the number of hits per page)
        if (currentPage > getLastPage()) {
            setCurrentPage(getLastPage());
        }
    }

    private void appendQuickFilterQueries(StringBuilder sbFilterQuery) {
        for (QuickFilterField field : getQuickFilterFields()) {
            switch (field.getType()) {
                case DATE_RANGE:
                    String from = isValidYear(quickFilterDateFrom) ? quickFilterDateFrom : "*";
                    String to = isValidYear(quickFilterDateTo) ? quickFilterDateTo : "*";
                    if (!"*".equals(from) && !"*".equals(to)) {
                        try {
                            if (Integer.parseInt(to) < Integer.parseInt(from)) {
                                logger.warn("Quick filter date range invalid: from={} to={}", from, to);
                                break;
                            }
                        } catch (NumberFormatException e) {
                            break;
                        }
                    }
                    if (!"*".equals(from) || !"*".equals(to)) {
                        sbFilterQuery.append(" +(")
                                .append(field.getSolrField())
                                .append(":[")
                                .append(from)
                                .append(" TO ")
                                .append(to)
                                .append("])");
                    }
                    break;
                case FACET_DROPDOWN:
                    // Dropdown selections are registered as active facets in searchSimpleWithOrigin(),
                    // which makes them appear in the sidebar facet widget alongside the dropdown UI.
                    break;
                default:
                    break;
            }
        }
    }

    private static boolean isValidYear(String value) {
        return StringUtils.isNotBlank(value) && value.matches("\\d{4}");
    }

    /**
     * Set the current {@link io.goobi.viewer.model.urlresolution.ViewerPath} as the {@link #lastUsedSearchPage}. This is where returning to search
     * hit list from record will direct to
     */
    public void setLastUsedSearchPage() {
        this.lastUsedSearchPage = ViewHistory.getCurrentView(BeanUtils.getRequest());
    }

    /**
     * getFinalSolrQuery.
     *
     * @return the final Solr query string generated from the current or an empty search
     */
    public String getFinalSolrQuery() {
        if (this.currentSearch != null) {
            return this.currentSearch.generateFinalSolrQuery(null);
        }

        return new Search().generateFinalSolrQuery(null);
    }

    /**
     * getFinalSolrQuery.
     *
     * @param type the aggregation type
     * @return the final Solr query string generated from the current or an empty search
     */
    public String getFinalSolrQuery(SearchAggregationType type) {
        if (this.currentSearch != null) {
            return this.currentSearch.generateFinalSolrQuery(null, type);
        }

        return new Search().generateFinalSolrQuery(null, type);
    }

    /**
     * getFilterQueries.
     *
     * @return a list of active Solr filter query strings from the current search and active facets
     */
    public List<String> getFilterQueries() {
        List<String> queries = new ArrayList<>();
        if (this.currentSearch != null) {
            String customQuery = this.currentSearch.getCustomFilterQuery();
            if (StringUtils.isNotBlank(customQuery)) {
                queries.add(customQuery);
            }
        }
        queries.addAll(this.facets.generateFacetFilterQueries(true));
        return queries;
    }

    /**
     * getCombinedFilterQuery.
     *
     * @return Generated query
     */
    public String getCombinedFilterQuery() {
        String query = "";
        if (this.currentSearch != null) {
            String customQuery = this.currentSearch.getCustomFilterQuery();
            if (StringUtils.isNotBlank(customQuery)) {
                query += " +(" + customQuery + ")";
            }
        }
        List<String> facetQueries = this.facets.generateFacetFilterQueries(true);
        String facetQuery = StringUtils.join(facetQueries, SolrConstants.SOLR_QUERY_AND);
        if (StringUtils.isNotBlank(facetQuery)) {
            query += " +(" + facetQuery + ")";
        }
        return query;
    }

    /** {@inheritDoc} */
    @Override
    public int getActiveSearchType() {
        return activeSearchType;
    }

    /**
     * @return the origin record from which the search was triggered, or null
     */
    public AdvancedSearchOrigin getAdvancedSearchOrigin() {
        // Defense in depth: only expose an origin that can actually resolve to a back-link URL. An
        // invalid origin (no record pi and no CMS page id) would pass the view's "not empty" check and
        // then make getOriginUrl() throw during rendering. The producers below already avoid storing
        // invalid origins; this guard also covers any future assignment path.
        if (advancedSearchOrigin != null && advancedSearchOrigin.isValid()) {
            return advancedSearchOrigin;
        }
        return null;
    }

    /** {@inheritDoc} */
    @Override
    public void setActiveSearchType(int activeSearchType) {
        logger.trace("setActiveSearchType: {}", activeSearchType);
        if (this.activeSearchType != activeSearchType) {
            switch (activeSearchType) {
                case 1:
                    if (DataManager.getInstance().getConfiguration().isAdvancedSearchEnabled()) {
                        this.activeSearchType = activeSearchType;
                    } else {
                        this.activeSearchType = SearchHelper.SEARCH_TYPE_REGULAR;
                        logger.debug(LOG_SEARCH_TYPE_DISABLED, activeSearchType);
                    }
                    break;
                case 2:
                    if (DataManager.getInstance().getConfiguration().isTimelineSearchEnabled()) {
                        this.activeSearchType = activeSearchType;
                    } else {
                        this.activeSearchType = SearchHelper.SEARCH_TYPE_REGULAR;
                        logger.debug(LOG_SEARCH_TYPE_DISABLED, activeSearchType);
                    }
                    break;
                case 3:
                    if (DataManager.getInstance().getConfiguration().isCalendarSearchEnabled()) {
                        this.activeSearchType = activeSearchType;
                    } else {
                        this.activeSearchType = SearchHelper.SEARCH_TYPE_REGULAR;
                        logger.debug(LOG_SEARCH_TYPE_DISABLED, activeSearchType);
                    }
                    break;
                default:
                    this.activeSearchType = activeSearchType;
            }
            // Resetting facet string here will result in collection listings returning all records in the index, if the collection page doesn't set
            // activeSearchType=0 beforehand
            // facets.resetActiveFacetString();
        }
        logger.trace("activeSearchType: {}", activeSearchType);
    }

    /**
     * For unit tests, only sets the value.
     * 
     * @param activeSearchType Active search type value to set
     */
    void setActiveSearchTypeTest(int activeSearchType) {
        this.activeSearchType = activeSearchType;
    }

    /**
     * resetActiveSearchType.
     */
    public void resetActiveSearchType() {
        this.activeSearchType = SearchHelper.SEARCH_TYPE_REGULAR;
    }

    /** {@inheritDoc} */
    @Override
    public List<String> autocomplete(String suggest) throws IndexUnreachableException {
        logger.trace("autocomplete: {}", suggest);
        return SearchHelper.searchAutosuggestion(suggest, facets.getActiveFacets());
    }

    /** {@inheritDoc} */
    @Override
    public boolean isSearchInDcFlag() {
        for (IFacetItem item : facets.getActiveFacets()) {
            if (item.getField().equals(SolrConstants.DC)) {
                return true;
            }
        }

        return false;
    }

    /** {@inheritDoc} */
    @Override
    public boolean isSearchInFacetFieldFlag(String fieldName) {
        for (IFacetItem item : facets.getActiveFacets()) {
            if (item.getField().equals(fieldName)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Getter for the invisible (empty) search string. Used for the search field widget for when no search input display is desired.
     *
     * @return empty string
     */
    public String getInvisibleSearchString() {
        return "";
    }

    /**
     * The setter for the invisible search string. Performs all regular settings.
     *
     * @param invisibleSearchString search string value to apply silently
     */
    public void setInvisibleSearchString(String invisibleSearchString) {
        setSearchString(invisibleSearchString);
    }

    /** {@inheritDoc} */
    @Override
    public String getSearchString() {
        return searchString;
    }

    /**
     * Wrapper method for Pretty URL mappings (so that the values is never empty).
     *
     * @return the current search query string sanitized for use in a Pretty URL, or "-" if blank
     */
    public String getSearchStringForUrl() {
        if (StringUtils.isEmpty(searchString)) {
            return "-";
        }
        return searchString;
    }

    /**
     * Wrapper method for Pretty URL mappings.
     *
     * @param searchString URL-decoded search string from the Pretty URL
     */
    public void setSearchStringForUrl(String searchString) {
        logger.trace("setSearchStringForUrl: {}", searchString);
        generateSimpleSearchString(searchString);
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Wrapper for setSearchStringKeepCurrentPage() that also resets <code>currentPage</code>.
     */
    @Override
    public void setSearchString(String searchString) {
        logger.trace("setSearchString: {}", searchString);
        // Reset search result page
        currentPage = 1;
        this.searchString = searchString;
        generateSimpleSearchString(this.searchString);
    }

    void generateSimpleSearchString(final String inSearchString) {
        logger.trace("generateSimpleSearchString: {}", inSearchString);
        logger.trace("currentSearchFilter: {}", currentSearchFilter.getLabel());

        SimpleQueryBuilder builder = SimpleQueryBuilder.builder()
                .withSearchFilter(currentSearchFilter)
                .withFuzzySearchEnabled(fuzzySearchEnabled)
                .withSearchTerms(searchTerms)
                .build();

        QueryResult result = builder.build(inSearchString);

        searchString = result.getDisplaySearchString();
        searchStringInternal = result.getInternalQuery();
        setSearchStringRejected(false);
        proximitySearchDistance = result.getProximityDistance();
        this.searchTerms = result.getSearchTerms();

        if (StringUtils.isBlank(searchStringInternal) || "*".equals(searchStringInternal)) {
            setExactSearchString("");
        }

        logger.trace("search string: {}", searchStringInternal);
    }

    /**
     * {@inheritDoc}
     * 
     * @should escape critical chars
     * @should url escape string
     */
    @Override
    public String getExactSearchString() {
        // logger.trace("getExactSearchString: {}", searchStringInternal); //NOSONAR Debug
        if (searchStringInternal.length() == 0) {
            return "-";
        }

        String ret = BeanUtils.escapeCriticalUrlChracters(searchStringInternal);
        try {
            // Escape the query here, otherwise Rewrite will spam warnings into catalina.out
            if (!StringTools.isStringUrlEncoded(ret, URL_ENCODING)) {
                // logger.trace("url pre-encoding: {}", ret); //NOSONAR Debug
                ret = StringTools.encodeUrl(ret);
                // logger.trace("url encoded: {}", ret); //NOSONAR Debug
            }
        } catch (UnsupportedEncodingException e) {
            logger.error(e.getMessage());
        }
        return ret;
    }

    /**
     * Sets the current <code>searchStringInternal</code> to the given query, without parsing it like the regular setSearchString() method. This
     * method performs URL-unescaping, so using it directly with unescaped queries containing '+' etc. will change the logic.
     *
     * <p>Date item conditions in the form of earlier versions are rewritten into the current form. A search string that still carries local
     * parameters, nested queries or comments is not taken over; the next search execution is rejected instead.
     *
     * @param inSearchString URL-encoded Solr query string from the Pretty URL
     * @should perform double unescaping if necessary
     * @should reject local parameters in search string
     * @should find same hits for legacy date item link as for current form
     * @should reject altered legacy date item forms
     */
    public void setExactSearchString(final String inSearchString) {
        logger.debug("setExactSearchString: {}", inSearchString);
        // Diagnostic: capture the caller stack only when trace is enabled, so the double-invocation
        // per request (observed: PrettyFaces setter-binding plus a second trigger from JSF rendering)
        // can be pinpointed without spamming normal debug logs
        if (logger.isTraceEnabled()) {
            logger.trace("setExactSearchString caller", new Throwable("caller stack"));
        }
        String tempSearchString = inSearchString;
        if ("-".equals(tempSearchString)) {
            tempSearchString = "";
            searchString = "";
        }
        searchStringInternal = tempSearchString;
        // First apply regular URL decoder
        try {
            searchStringInternal = URLDecoder.decode(tempSearchString, URL_ENCODING);
            // Second decoding pass in case the query was encoded twice
            if (StringTools.isStringUrlEncoded(searchStringInternal, URL_ENCODING)) {
                searchStringInternal = URLDecoder.decode(searchStringInternal, URL_ENCODING);
            }
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            logger.warn(e.getMessage());
        }
        // Then unescape custom sequences
        searchStringInternal = StringTools.unescapeCriticalUrlChracters(searchStringInternal);
        searchStringInternal = SearchHelper.withoutLegacyDateItemJoins(searchStringInternal);
        try {
            QueryInput.requireNoLocalParams(searchStringInternal);
            setSearchStringRejected(false);
        } catch (IllegalArgumentException e) {
            logger.debug("Search string rejected: {}", e.getMessage());
            setSearchStringRejected(true);
            searchStringInternal = "";
            searchTerms = new HashMap<>();
            return;
        }

        // Parse search terms from the query (unescape spaces first)
        String discriminatorValue = null;
        if (navigationHelper != null) {
            try {
                discriminatorValue = navigationHelper.getSubThemeDiscriminatorValue();
            } catch (IndexUnreachableException e) {
                logger.debug("IndexUnreachableException thrown here: {}", e.getMessage());
            }
        }

        // TODO re-add removing backslashes (but preserving escaped double quotes)?
        searchTerms = SearchHelper.extractSearchTermsFromQuery(searchStringInternal, discriminatorValue);
        logger.trace("searchTerms: {}", searchTerms);

        // TODO reset mode?
    }

    /**
     * Returns the parsed Solr query of the current search, as the search export endpoint expects it.
     *
     * @return the parsed Solr query of the current search
     * @should return the query parsed from the exact search string
     */
    @Override
    public String getSearchStringInternal() {
        return searchStringInternal;
    }

    /**
     * For unit tests.
     * 
     * 
     */
    void setSearchStringInternal(String searchStringInternal) {
        this.searchStringInternal = searchStringInternal;
        setSearchStringRejected(false);
    }

    /**
     * Returns the field names of the configured sort options, which include the default sort. The configuration is trusted, so these fields
     * are accepted even if no document of the index has them yet.
     */
    private static Set<String> configuredSortFields() {
        Set<String> ret = new HashSet<>();
        for (String entry : DataManager.getInstance().getConfiguration().getSortFields()) {
            for (String field : entry.split(";")) {
                String name = field.trim();
                ret.add(name.startsWith("!") ? name.substring(1) : name);
            }
        }
        return ret;
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * The sort string comes from the URL. Values that are not plain sort fields (see {@link SearchHelper#isValidSortString(String)}) are replaced
     * with the default sort.
     *
     * @should use default sort for invalid sort string
     * @should keep valid descending sort string
     */
    @Override
    public void setSortString(final String sortString) {
        String tempSortString = sortString;
        if (StringUtils.isNotEmpty(tempSortString) && !"-".equals(tempSortString) && !SearchHelper.isValidSortString(tempSortString)) {
            logger.warn("Invalid sort string replaced with the default sort: {}", tempSortString.replaceAll("[\n\r]", "_"));
            tempSortString = "-";
        }
        logger.trace("setSortString: {}", tempSortString);
        final boolean useDefault = StringUtils.isEmpty(tempSortString) || "-".equals(tempSortString);
        if (useDefault) {
            String defaultSortField = DataManager.getInstance().getConfiguration().getDefaultSortField(BeanUtils.getLocale().getLanguage());
            if (StringUtils.isNotEmpty(defaultSortField)) {
                tempSortString = defaultSortField;
                logger.trace("Using default sort field: {}", defaultSortField);
            }
        }

        if (!"-".equals(tempSortString)) {
            if (SolrConstants.SORT_RANDOM.equalsIgnoreCase(tempSortString)) {
                tempSortString = getOrCreateRandomSortSeed();
            }
            SearchSortingOption option = new SearchSortingOption(tempSortString);
            option.setDefaultOption(useDefault); // if the given sort string was empty or invalid, remember this
            setSearchSortingOption(option);
        } else {
            setSearchSortingOption(null);
        }
    }

    /**
     * Returns the random seed for the currently active search, generating and caching one on first use so that subsequent calls (page reloads,
     * pagination, returning from a record) keep the same order instead of reshuffling. The cache is cleared in
     * {@link #resetSearchParameters(boolean, boolean)}.
     *
     * @return concrete random sort field, e.g. "random_482913"
     */
    private String getOrCreateRandomSortSeed() {
        if (this.randomSortSeed == null) {
            this.randomSortSeed = new StringBuilder().append("random_").append(random.nextInt(Integer.MAX_VALUE)).toString();
        }
        return this.randomSortSeed;
    }

    /** {@inheritDoc} */
    @Override
    public String getSortString() {
        // logger.trace("getSortString: {}", searchSortingOption); //NOSONAR Debug
        if (searchSortingOption == null) {
            setSortString("-");
        }

        if (searchSortingOption != null && StringUtils.isNotEmpty(searchSortingOption.getSortString())) {
            return searchSortingOption.getSortString();
        }

        return "-";
    }

    /**
     * Getter for the field <code>searchSortingOption</code>.
     *
     * @return the currently active sort option applied to search results
     */
    public SearchSortingOption getSearchSortingOption() {
        return searchSortingOption;
    }

    /**
     * Setter for the field <code>searchSortingOption</code>.
     *
     * @param searchSortingOption the sort option to apply to the current search results
     */
    public void setSearchSortingOption(SearchSortingOption searchSortingOption) {
        logger.trace("setSearchSortingOption: {}", searchSortingOption);
        this.searchSortingOption = searchSortingOption;
        // Sync with currentSearch, if available
        if (currentSearch != null) {
            currentSearch.setSortString(searchSortingOption != null ? searchSortingOption.getSortString() : null);
        }
    }

    /**
     * Returns relevant search result groups for search execution. If an active group is set, return just that. Otherwise, return either all
     * configured groups or default group (if groups disabled).
     *
     * @return Relevant search result groups
     */
    public List<SearchResultGroup> getResultGroupsForSearchExecution() {
        if (activeResultGroup != null) {
            return Collections.singletonList(activeResultGroup);
        }

        return (!DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled()
                || DataManager.getInstance().getConfiguration().getSearchResultGroups().isEmpty())
                        ? Collections.singletonList(SearchResultGroup.createDefaultGroup())
                        : DataManager.getInstance().getConfiguration().getSearchResultGroups();
    }

    /**
     * isDisplayResultGroupNames.
     *
     * @return true if activeResultGroup null; false otherwise
     */
    public boolean isDisplayResultGroupNames() {
        return activeResultGroup == null && DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled();
    }

    /**
     * getActiveContext.
     *
     * @return activeResultGroup name; "-" if none set
     */
    public String getActiveContext() {
        if (activeResultGroup != null) {
            return activeResultGroup.getName();
        } else if (advancedSearchFieldTemplate != null && !StringConstants.DEFAULT_NAME.equals(advancedSearchFieldTemplate)) {
            return advancedSearchFieldTemplate;
        }

        return "-";
    }

    /**
     * Setter for the field <code>activeResultGroup</code>.
     *
     * @param activeResultGroup search result group to activate, or null to deactivate
     */
    public void setActiveResultGroup(SearchResultGroup activeResultGroup) {
        this.activeResultGroup = activeResultGroup;
    }

    /**
     * Depending on configuration settings, sets the given value as the active search result group name and/or active advanced search template.
     *
     * @param activeContext Name of the active context
     */
    public void setActiveContext(String activeContext) {
        logger.trace("setActiveContext: {}", activeContext);
        if (DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled()) {
            setActiveResultGroupName(activeContext);
        }
        if (DataManager.getInstance().getConfiguration().getAdvancedSearchTemplateNames().size() > 1) {
            setAdvancedSearchFieldTemplate(activeContext);
        }
    }

    /**
     * getActiveResultGroupName. For URL building, use getActiveContext() instead.
     *
     * @return activeResultGroup name; "-" if none set
     */
    public String getActiveResultGroupName() {
        if (activeResultGroup != null) {
            return activeResultGroup.getName();
        }

        return "-";
    }

    /**
     * Sets activeResultGroup via the given name.
     *
     * @param activeResultGroupName Name of the active context
     * @should store and return the given result group name
     * @should reset result group if new name not configured
     * @should reset result group if empty name given
     */
    public void setActiveResultGroupName(String activeResultGroupName) {
        logger.trace("setActiveResultGroupName: {}", activeResultGroupName);
        if (activeResultGroup != null && activeResultGroup.getName().equals(activeResultGroupName)) {
            return;
        }

        if (activeResultGroupName != null && !"-".equals(activeResultGroupName)) {
            for (SearchResultGroup resultGroup : DataManager.getInstance().getConfiguration().getSearchResultGroups()) {
                if (resultGroup.getName().equals(activeResultGroupName)) {
                    activeResultGroup = resultGroup;
                    return;
                }
            }
            logger.warn("Search result group name not found: {}", activeResultGroupName);
        }

        activeResultGroup = null;
    }

    public String getAdvancedSearchFieldTemplate() {
        return advancedSearchFieldTemplate;
    }

    /**
     * Sets the active advanced search template. The value comes from the URL (search context), so only configured template names are accepted;
     * anything else is treated like "-", i.e. the default template.
     *
     * @param advancedSearchFieldTemplate Template name for advanced search fields
     * @should set configured template name
     * @should ignore unknown template name
     */
    public void setAdvancedSearchFieldTemplate(final String advancedSearchFieldTemplate) {
        String template = advancedSearchFieldTemplate;
        if (template != null && !"-".equals(template) && !isConfiguredAdvancedSearchTemplate(template)) {
            logger.warn("Unknown advanced search template replaced with the default template: {}", template.replaceAll("[\n\r]", "_"));
            template = "-";
        }
        logger.trace("setAdvancedSearchFieldTemplate: {}", template);
        if (template != null && template.equals(this.advancedSearchFieldTemplate)) {
            return;
        }

        if (template != null && !"-".equals(template)) {
            this.advancedSearchFieldTemplate = template;
            // Reset query items
            resetAdvancedSearchParameters();
            // Reset slider ranges
            facets.resetSliderRange();
            // Reset available facets
            facets.resetAvailableFacets();
            return;
        }

        // Incoming value is null or "-" (i.e. "default"). Resolve it to the actual default template name and only
        // reset if the template really changes. Otherwise navigating back to the advanced search form (e.g. via the
        // "back to advanced search" link, which passes "-" as the context) would wipe the session-held query items.
        String resolvedTemplate = DataManager.getInstance().getConfiguration().getAdvancedSearchDefaultTemplateName();
        if (resolvedTemplate != null && resolvedTemplate.equals(this.advancedSearchFieldTemplate)) {
            return;
        }
        this.advancedSearchFieldTemplate = resolvedTemplate;
        // Reset query items and slider ranges if active group is used as item field template
        resetAdvancedSearchParameters();
        facets.resetSliderRange();
    }

    /**
     * @param template Template name
     * @return true if the given name is a configured advanced search template or the default template; false otherwise
     */
    private static boolean isConfiguredAdvancedSearchTemplate(String template) {
        return DataManager.getInstance().getConfiguration().getAdvancedSearchTemplateNames().contains(template)
                || template.equals(DataManager.getInstance().getConfiguration().getAdvancedSearchDefaultTemplateName());
    }

    /**
     * Matches the selected collection item in the advanced search to the current value of <code>currentCollection</code>.
     *
     * @should copy active hierarchical facet values into corresponding advanced search query items
     * @should add extra search query item if all items full
     * @should not replace query items already in use
     * @should not add identical hierarchical query items
     * @should change nothing if facet already exists in query items
     * @should not throw NPE when queryItems contains null elements
     * @should not throw CME when called concurrently
     */
    public void mirrorAdvancedSearchCurrentHierarchicalFacets() {
        logger.trace("mirrorAdvancedSearchCurrentHierarchicalFacets");
        // Use isActiveFacetsEmpty() to avoid allocating a defensive copy just for the null check.
        if (facets.isActiveFacetsEmpty()) {
            // Reset hierarchical query items if no active facets selected
            List<SearchQueryItem> queryItems = new ArrayList<>(advancedSearchQueryGroup.getQueryItems());
            // Defensive: a concurrent init() call can race with the ArrayList copy constructor —
            // clear() nulls backing-array slots before resetting size, so the copy may capture
            // null elements. Remove them before iterating to prevent NullPointerException.
            queryItems.removeIf(item -> item == null);
            for (SearchQueryItem item : queryItems) {
                if (item.isHierarchical()) {
                    logger.trace("resetting current field value in advanced search: {}", item.getField());
                    item.setValue(null);
                }
            }
            return;
        }

        Set<SearchQueryItem> populatedQueryItems = new HashSet<>();
        // getActiveFacets() already returns a defensive copy — no need for an additional new ArrayList<>().
        for (IFacetItem facetItem : facets.getActiveFacets()) {
            if (!facetItem.isHierarchial()) {
                continue;
            }
            // logger.trace("facet item: {}", facetItem); //NOSONAR Debug

            SearchQueryItem match = null;

            // Take a defensive snapshot of the current query items for this facet's lookup loops.
            // SearchBean is @SessionScoped and may be accessed by multiple request threads simultaneously
            // (e.g. two browser tabs). Iterating the live list while another thread (or a prior
            // outer-loop iteration) adds a new item via getQueryItems().add() would trigger a
            // ConcurrentModificationException in ArrayList's fail-fast iterator.
            // Additionally filter out null elements: init()'s clear() nulls backing-array slots
            // before resetting size, so a concurrent copy can capture nulls (see removeIf above).
            List<SearchQueryItem> queryItemsSnapshot = new ArrayList<>(advancedSearchQueryGroup.getQueryItems());
            queryItemsSnapshot.removeIf(item -> item == null);

            // First try to match item with exact field
            for (SearchQueryItem queryItem : queryItemsSnapshot) {
                if (!populatedQueryItems.contains(queryItem)
                        && (facetItem.getField().equals(queryItem.getField()) && facetItem.getValue().equals(queryItem.getValue()))) {
                    match = queryItem;
                    logger.trace("Found query item with same field+value: {}:{}", match.getField(), match.getValue());
                    break;
                }
            }

            // Match same field with no value selected
            if (match == null) {
                for (SearchQueryItem queryItem : queryItemsSnapshot) {
                    if (!populatedQueryItems.contains(queryItem)
                            && facetItem.getField().equals(queryItem.getField())
                            && StringUtils.isEmpty(queryItem.getValue())) {

                        match = queryItem;
                        logger.trace("Found same field with empty value: {}", queryItem.getField());
                        break;
                    }
                }
            }

            // If no exact field match found, try to re-purpose an unused item
            if (match == null) {
                for (SearchQueryItem queryItem : queryItemsSnapshot) {
                    // field:value pair already exists
                    if (!populatedQueryItems.contains(queryItem) && (queryItem.getField() == null || StringUtils.isEmpty(queryItem.getValue()))) {
                        match = queryItem;
                        logger.trace("updating query item: {}:{}", match.getField(), match.getValue());
                        break;
                    }
                }
            }

            if (match == null) {
                // If no search field is set up for collection search, add new field containing the currently selected collection
                match = new SearchQueryItem();
                if (!populatedQueryItems.contains(match)) {
                    advancedSearchQueryGroup.getQueryItems().add(match);
                }
            }

            match.setField(facetItem.getField());
            match.setValue(facetItem.getValue());
            populatedQueryItems.add(match);
        }
    }

    /**
     * removeRangeFacetAction.
     *
     * @param field Solr field name of the range facet to remove
     * @return Navigation outcome
     */
    public String removeRangeFacetAction(String field) {
        return facets.getActiveFacetsForField(field).stream().findAny().map(item -> {
            String facet = item.getQueryEscapedLink();
            facets.setTempValue("");
            return removeFacetAction(facet);
        }).orElse("");
    }

    /**
     * removeFacetAction.
     *
     * @param facetQuery encoded facet query string identifying the facet to remove
     * @return Navigation outcome
     * @should remove facet correctly
     */
    public String removeFacetAction(String facetQuery) {
        logger.trace("removeFacetAction: {}", facetQuery);
        //reset the search result list to page one since the result list will necessarily change when removing the facet
        setCurrentPage(1);
        facets.removeFacetAction(facetQuery);
        return redirectAfterFilterChange();
    }

    /**
     * Clears the currently entered simple search term while keeping all active facets intact.
     *
     * @return Navigation outcome
     * @should reset searchString correctly
     */
    public String removeSearchTermAction() {
        logger.trace("removeSearchTermAction");
        //reset the search result list to page one since the result list will necessarily change when removing the search term
        setSearchString("");
        return redirectAfterFilterChange();
    }

    /**
     * Clears all active facets as well as the currently entered simple search term.
     *
     * @return Navigation outcome
     * @should reset facets and searchString correctly
     */
    public String resetAllActiveFiltersAction() {
        logger.trace("resetAllActiveFiltersAction");
        facets.resetActiveFacets();
        setSearchString("");
        return redirectAfterFilterChange();
    }

    /**
     * Shared redirect logic for actions that alter the active facets and/or the search term (e.g. removing a single facet, removing the search term
     * or resetting all filters at once). Redirects to the current CMS page, the browse page or the appropriate search page, depending on where the
     * action was triggered.
     *
     * @return Navigation outcome
     */
    private String redirectAfterFilterChange() {
        Optional<ViewerPath> oPath = ViewHistory.getCurrentView(BeanUtils.getRequest());
        if (oPath.isPresent() && oPath.get().isCmsPage()) {
            String url = PrettyUrlTools.getAbsolutePageUrl(StringConstants.PRETTY_CMSSEARCH6, oPath.get().getCmsPage().getId(),
                    getActiveContext(), this.getExactSearchString(), oPath.get().getCmsPage().getListPage(), this.getSortStringEncoded(),
                    this.getFacets().getActiveFacetString());
            logger.trace("redirecting to url: {}", url);
            PrettyUrlTools.redirectToUrl(url);
            return "";
        } else if (PageType.browse.equals(oPath.map(ViewerPath::getPageType).orElse(PageType.other))) {
            return redirectToSearchUrl(StringConstants.PRETTY_BROWSE4);
        } else {
            String ret = StringConstants.PRETTY_NEWSEARCH5;
            switch (activeSearchType) {
                case SearchHelper.SEARCH_TYPE_ADVANCED:
                    ret = StringConstants.PRETTY_SEARCHADVANCED5;
                    break;
                case SearchHelper.SEARCH_TYPE_TERMS:
                    ret = StringConstants.PRETTY_SEARCHTERM5;
                    break;
                default:
                    break;
            }
            return redirectToSearchUrl(ret);
        }
    }

    /*
     * Paginator methods
     */

    /** {@inheritDoc} */
    @Override
    public int getCurrentPage() {
        return currentPage;
    }

    /**
     * Setter for the field <code>currentPage</code>.
     *
     * @param currentPage the 1-based page number to navigate to in the search results
     */
    public void setCurrentPage(int currentPage) {
        logger.trace("setCurrentPage: {}", currentPage);
        this.currentPage = currentPage > 1 ? currentPage : 1;
    }

    /** {@inheritDoc} */
    @Override
    public long getHitsCount() {
        if (activeResultGroup != null) {
            return activeResultGroup.getHitsCount();
        }
        if (currentSearch != null) {
            return currentSearch.getHitsCount();
        }

        return 0;
    }

    /**
     * setHitsCount.
     *
     * @param hitsCount the total number of search hits to store on the current search
     */
    public void setHitsCount(long hitsCount) {
        if (currentSearch != null) {
            currentSearch.setHitsCount(hitsCount);
        }
    }

    /**
     * Getter for the field <code>searchTerms</code>.
     *
     * @return map of Solr field names to the set of search terms entered for each field
     */
    public Map<String, Set<String>> getSearchTerms() {
        return searchTerms;
    }

    /**
     * Getter for the field <code>currentHitIndex</code>.
     *
     * @return the zero-based index of the currently displayed search hit
     */
    public int getCurrentHitIndex() {
        return currentHitIndex;
    }

    /**
     * For unit tests.
     * 
     * 
     */
    void setCurrentHitIndex(int currentHitIndex) {
        this.currentHitIndex = currentHitIndex;
    }

    /**
     * getCurrentHitIndexDisplay.
     *
     * @return a int.
     */
    public int getCurrentHitIndexDisplay() {
        return currentHitIndex + 1;
    }

    /**
     * increaseCurrentHitIndex.
     *
     * @should increase hit index by operand value within bounds
     * @should decrease hit index by negative operand value within bounds
     * @should reset operand afterwards
     * @should do nothing if hit index at the last hit
     * @should do nothing if hit index at 0
     */
    public void increaseCurrentHitIndex() {
        logger.trace("increaseCurrentHitIndex");
        if (hitIndexOperand != 0 && currentSearch != null) {
            try {
                if (hitIndexOperand > 0 && currentHitIndex >= currentSearch.getHitsCount() - 1) {
                    currentHitIndex = (int) (currentSearch.getHitsCount() - 1);
                    return;
                }
                int old = currentHitIndex;
                currentHitIndex += hitIndexOperand;
                if (currentHitIndex < 0) {
                    currentHitIndex = 0;
                } else if (currentHitIndex >= currentSearch.getHitsCount()) {
                    currentHitIndex = (int) (currentSearch.getHitsCount() - 1);
                }
                logger.trace("increaseCurrentHitIndex: {}->{}", old, currentHitIndex);
            } finally {
                hitIndexOperand = 0; // reset operand
            }
        }
    }

    /**
     * Getter for the field <code>hitIndexOperand</code>.
     *
     * @return the operand used to calculate the next or previous hit index when navigating between hits
     */
    public int getHitIndexOperand() {
        return hitIndexOperand;
    }

    /**
     * Setter for the field <code>hitIndexOperand</code>.
     *
     * @param hitIndexOperand the operand used to calculate the next or previous hit index to navigate to
     */
    public void setHitIndexOperand(int hitIndexOperand) {
        logger.trace("setHitIndexOperand: {}", hitIndexOperand);
        this.hitIndexOperand = hitIndexOperand;
    }

    /**
     * Returns the index of the currently displayed BrowseElement, if it is present in the search hit list.
     *
     * @param pi Record identifier of the loaded record.
     * @param page Page number of he loaded record.
     * @param aggregateHits If true, only the identifier has to match, page number is ignored.
     * @should set currentHitIndex to minus one if no search hits
     * @should set currentHitIndex to the position of the given PI in the search result list
     */
    public void findCurrentHitIndex(String pi, int page, boolean aggregateHits) {
        logger.trace("findCurrentHitIndex: {}/{}", pi, page);
        if (currentSearch == null || currentSearch.getHits().isEmpty()) {
            currentHitIndex = -1;
            return;
        }

        currentHitIndex = 0;
        for (SearchHit hit : currentSearch.getHits()) {
            BrowseElement be = hit.getBrowseElement();
            logger.trace("BrowseElement: {}/{}", be.getPi(), be.getImageNo());
            if (be.getPi().equals(pi) && (aggregateHits || be.getImageNo() == page)) {
                logger.trace("currentPage: {}", currentPage);
                currentHitIndex += (currentPage - 1) * hitsPerPage;
                logger.trace("currentHitIndex: {}", currentHitIndex);
                return;
            }
            currentHitIndex++;
        }
        //if we leave the loop without returning, no hit was found and currentHitIndex should be -1
        currentHitIndex = -1;
    }

    /**
     * Returns the next BrowseElement in the hit list relative to the given index.
     *
     * @return Next BrowseElement in the list; same BrowseElement if this is the last index in the list; null if search is not initialized
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should return null if currentHitIndex is negative
     * @should return null if currentSearch is null
     */
    public BrowseElement getNextElement() throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        // Capture currentHitIndex in a local variable to prevent a TOCTOU race condition:
        // SearchBean is @SessionScoped and concurrently accessed by multiple request threads
        // (e.g. two browser tabs). Without the snapshot, a reset by another thread between
        // the guard check and the Solr call could produce an out-of-bounds 'start' parameter.
        final int hitIndex = currentHitIndex;
        logger.trace("getNextElement: {}", hitIndex);
        if (hitIndex <= -1 || currentSearch == null || currentSearch.getHits().isEmpty()) {
            return null;
        }

        String termQuery = null;
        if (searchTerms != null) {
            termQuery = SearchHelper.buildTermQuery(searchTerms.get(SearchHelper.TITLE_TERMS));
        }

        List<String> filterQueries = facets.generateFacetFilterQueries(true);
        // Add customFilterQuery to filter queries so that CMS filter queries are also applied
        if (StringUtils.isNotBlank(currentSearch.getCustomFilterQuery())) {
            filterQueries.add(currentSearch.getCustomFilterQuery());
        }
        if (hitIndex < currentSearch.getHitsCount() - 1) {
            return SearchHelper.getBrowseElement(searchStringInternal, hitIndex + 1, currentSearch.getAllSortFields(), filterQueries,
                    SearchHelper.generateQueryParams(termQuery), searchTerms, BeanUtils.getLocale(), proximitySearchDistance);
        }
        return SearchHelper.getBrowseElement(searchStringInternal, hitIndex, currentSearch.getAllSortFields(), filterQueries,
                SearchHelper.generateQueryParams(termQuery), searchTerms, BeanUtils.getLocale(), proximitySearchDistance);
    }

    /**
     * Returns the previous BrowseElement in the hit list relative to the given index.
     *
     * @return Previous BrowseElement in the list; same BrowseElement if this is the first index in the list; null if search is not initialized
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should return null if currentHitIndex is negative
     * @should return null if currentSearch is null
     */
    public BrowseElement getPreviousElement() throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        // Capture currentHitIndex in a local variable to prevent a TOCTOU race condition:
        // SearchBean is @SessionScoped and concurrently accessed by multiple request threads
        // (e.g. two browser tabs). Without the snapshot, a reset by another thread between
        // the guard check and the Solr call could produce a negative 'start' parameter,
        // causing Solr to reject the query with "start parameter cannot be negative".
        final int hitIndex = currentHitIndex;
        logger.trace("getPreviousElement: {}", hitIndex);
        if (hitIndex <= -1 || currentSearch == null || currentSearch.getHits().isEmpty()) {
            return null;
        }

        String termQuery = null;
        if (searchTerms != null) {
            termQuery = SearchHelper.buildTermQuery(searchTerms.get(SearchHelper.TITLE_TERMS));
        }

        List<String> filterQueries = facets.generateFacetFilterQueries(true);
        // Add customFilterQuery to filter queries so that CMS filter queries are also applied
        if (StringUtils.isNotBlank(currentSearch.getCustomFilterQuery())) {
            filterQueries.add(currentSearch.getCustomFilterQuery());
        }
        if (hitIndex > 0) {
            return SearchHelper.getBrowseElement(searchStringInternal, hitIndex - 1, currentSearch.getAllSortFields(), filterQueries,
                    SearchHelper.generateQueryParams(termQuery), searchTerms, BeanUtils.getLocale(), proximitySearchDistance);
        } else if (currentSearch.getHitsCount() > 0) {
            return SearchHelper.getBrowseElement(searchStringInternal, hitIndex, currentSearch.getAllSortFields(), filterQueries,
                    SearchHelper.generateQueryParams(termQuery), searchTerms, BeanUtils.getLocale(), proximitySearchDistance);
        }

        return null;
    }

    /** {@inheritDoc} */
    @Override
    public List<SearchFilter> getSearchFilters() {
        return DataManager.getInstance().getConfiguration().getSearchFilters();
    }

    /** {@inheritDoc} */
    @Override
    public String getCurrentSearchFilterString() {
        if (currentSearchFilter != null) {
            return currentSearchFilter.getLabel();
        }

        for (SearchFilter filter : getSearchFilters()) {
            if (filter.equals(SearchHelper.SEARCH_FILTER_ALL)) {
                return SearchHelper.SEARCH_FILTER_ALL.getLabel();
            }
        }

        return null;
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Sets <code>currentSearchFilter</code> via the given label value.
     */
    @Override
    public void setCurrentSearchFilterString(String searchFilterLabel) {
        logger.trace("setCurrentSearchFilterString: {}", searchFilterLabel);
        for (SearchFilter filter : getSearchFilters()) {
            if (filter.getLabel().equals(searchFilterLabel)) {
                this.currentSearchFilter = filter;
                logger.trace("currentSearchFilter: {}", this.currentSearchFilter.getField());
                break;
            }
        }
    }

    /**
     * resetSearchFilter.
     */
    public void resetSearchFilter() {
        currentSearchFilter = null;
        for (SearchFilter filter : getSearchFilters()) {
            if (filter.equals(SearchHelper.SEARCH_FILTER_ALL)) {
                currentSearchFilter = filter;
                break;
            }
        }
    }

    /**
     * resetCurrentHitIndex.
     */
    public void resetCurrentHitIndex() {
        currentHitIndex = -1;
    }

    /**
     * isSortingEnabled.
     *
     * @return true if search result sorting is enabled in the configuration, false otherwise
     */
    public boolean isSortingEnabled() {
        return DataManager.getInstance().getConfiguration().isSortingEnabled();
    }

    /**
     * Getter for the field <code>advancedSearchQueryGroup</code>.
     *
     * @return the root query group containing all advanced search field conditions
     */
    public SearchQueryGroup getAdvancedSearchQueryGroup() {
        return advancedSearchQueryGroup;
    }

    /**
     * For unit tests.
     * 
     * 
     */
    void setAdvancedSearchQueryGroup(SearchQueryGroup advancedSearchQueryGroup) {
        this.advancedSearchQueryGroup = advancedSearchQueryGroup;
    }

    /**
     * Populates the list of advanced search drop-down values for the given field. List is only generated once per user session.
     *
     * @param field The index field for which to get drop-down values.
     * @param language Translation language for the values.
     * @param hierarchical If true, the menu items will be listed in their corresponding hierarchy (e.g. DC)
     * @return a list of label/value pairs for use in advanced search drop-down menus for the given field
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws IllegalRequestException if the request is invalid
     */
    public List<StringPair> getAdvancedSearchSelectItems(String field, String language, boolean hierarchical)
            throws PresentationException, IndexUnreachableException, DAOException {
        // logger.trace("getAdvancedSearchSelectItems: {}", field); //NOSONAR Debug
        if (field == null) {
            throw new IllegalArgumentException("field may not be null.");
        }
        if (language == null) {
            throw new IllegalArgumentException("language may not be null.");
        }

        // Check for pre-generated items
        String subThemeSuffix = navigationHelper != null ? navigationHelper.getSubThemeDiscriminatorQuerySuffix() : "";
        String key = new StringBuilder(getActiveResultGroupName()).append('_')
                .append(language)
                .append('_')
                .append(field)
                .append('_')
                .append(subThemeSuffix)
                .toString();
        List<StringPair> ret = advancedSearchSelectItems.get(key);
        if (ret != null) {
            return ret;
        }

        ret = new ArrayList<>();
        logger.trace("Generating drop-down values for {}", field);
        Locale locale = Locale.forLanguageTag(language);
        if (SolrConstants.BOOKMARKS.equals(field)) {
            if (userBean != null && userBean.isLoggedIn()) {
                // User bookshelves
                List<BookmarkList> bookmarkLists = DataManager.getInstance().getDao().getBookmarkLists(userBean.getUser());
                if (!bookmarkLists.isEmpty()) {
                    for (BookmarkList bookmarkList : bookmarkLists) {
                        if (!bookmarkList.getItems().isEmpty()) {
                            ret.add(new StringPair(bookmarkList.getName(), bookmarkList.getName()));
                        }
                    }
                }
            } else {
                // Session bookmark list
                Optional<BookmarkList> bookmarkList =
                        DataManager.getInstance().getBookmarkManager().getBookmarkList(BeanUtils.getSession());
                if (bookmarkList.isPresent() && !bookmarkList.get().getItems().isEmpty()) {
                    ret.add(new StringPair(bookmarkList.get().getName(),
                            ViewerResourceBundle.getTranslation("bookmarkList_session", locale)));
                }
            }
            // public bookmark lists
            List<BookmarkList> publicBookmarkLists = DataManager.getInstance().getDao().getPublicBookmarkLists();
            if (!publicBookmarkLists.isEmpty()) {
                for (BookmarkList bookmarkList : publicBookmarkLists) {
                    StringPair pair = new StringPair(bookmarkList.getName(), bookmarkList.getName());
                    if (!bookmarkList.getItems().isEmpty() && !ret.contains(pair)) {
                        ret.add(pair);
                    }
                }
            }
        } else if (hierarchical) {
            // Make sure displayDepth is at configured to the desired depth for this field (or -1 for complete depth)
            try {
                int displayDepth = DataManager.getInstance().getConfiguration().getCollectionDisplayDepthForSearch(field);
                String filterQuery = subThemeSuffix.isEmpty() ? null : subThemeSuffix;
                var collectionData = SearchHelper.findAllCollectionsFromField(field, null, filterQuery, true, true,
                        DataManager.getInstance().getConfiguration().getCollectionSplittingChar(field));
                CollectionView collectionView = new CollectionView(field, () -> collectionData);
                collectionView.populateCollectionList();
                collectionView.expandAll(displayDepth, false);
                collectionView.calculateVisibleDcElements(false);
                List<BrowseDcElement> elementList = new ArrayList<>(collectionView.getVisibleDcElements());
                StringBuilder sbItemLabel = new StringBuilder();
                for (BrowseDcElement dc : elementList) {
                    // Skip reversed values that MD_* and MD2_* fields will return
                    if (StringUtils.isEmpty(dc.getName()) || dc.getName().charAt(0) == 1) {
                        continue;
                    }
                    for (int i = 0; i < dc.getLevel(); ++i) {
                        sbItemLabel.append("- ");
                    }
                    sbItemLabel.append(ViewerResourceBundle.getTranslation(dc.getName(), locale));
                    ret.add(new StringPair(dc.getName(), sbItemLabel.toString()));
                    sbItemLabel.setLength(0);
                }
                advancedSearchSelectItems.put(key, ret);
            } catch (IllegalRequestException e) {
                throw new PresentationException(e.toString(), e);
            }
        } else {
            String suffix = SearchHelper.getScopeSuffixes(false, true, true);
            if (activeResultGroup != null) {
                suffix = suffix + " +(" + activeResultGroup.getQuery() + ")";
            }
            suffix += subThemeSuffix;
            String query = field + ":[* TO *]" + suffix;
            List<String> values = SearchHelper.getFacetValues(query, field, 1);
            for (String value : values) {
                ret.add(new StringPair(value, ViewerResourceBundle.getTranslation(value, null)));
            }

            Collections.sort(ret);
            advancedSearchSelectItems.put(key, ret);
        }
        logger.trace("Generated {} values", ret.size());

        return ret;
    }

    /**
     * Returns drop-down items for all collection names. Convenience method that retrieves the current language from <code>NavigationHelper</code>.
     *
     * <p>
     * This method shouldn't throw exceptions, otherwise it can cause an IllegalStateException.
     *
     * @return a list of label/value pairs for all available collection names in the current user's language
     */
    public List<StringPair> getAllCollections() {
        try {
            if (navigationHelper != null) {
                return getAdvancedSearchSelectItems(SolrConstants.DC, navigationHelper.getLocale().getLanguage(), true);

            }
            return getAdvancedSearchSelectItems(SolrConstants.DC, "de", true);
        } catch (PresentationException e) {
            logger.debug("PresentationException thrown here");
        } catch (IndexUnreachableException e) {
            logger.debug("IndexUnreachableException thrown here");
        } catch (DAOException e) {
            logger.debug("DAOException thrown here");
        }

        return new ArrayList<>();
    }

    /**
     * Returns drop-down items for all collection names. The displayed values are translated into the given language.
     *
     * @param language BCP 47 language tag for translating collection labels
     * @return a list of label/value pairs for all available collection names translated into the given language
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<StringPair> getAllCollections(String language)
            throws PresentationException, IndexUnreachableException, DAOException {
        return getAdvancedSearchSelectItems(SolrConstants.DC, language, true);
    }

    /**
     * getAdvancedSearchAllowedFields.
     *
     * @return List of allowed advanced search fields
     * @should omit languaged fields for other languages
     * @should addSearchFilters
     */
    public List<AdvancedSearchFieldConfiguration> getAdvancedSearchAllowedFields() {
        return getAdvancedSearchAllowedFields(navigationHelper.getLocaleString(), advancedSearchFieldTemplate, false);
    }

    public List<AdvancedSearchFieldConfiguration> getAdvancedSearchFirstItemAllowedFields() {
        return getAdvancedSearchAllowedFields(navigationHelper.getLocaleString(), advancedSearchFieldTemplate, true);
    }

    /**
     * Returns index field names allowed for advanced search use. If language-specific index fields are used, those that don't match the current
     * locale are omitted.
     *
     * @param language Optional language code for filtering language-specific fields
     * @param template advanced search field configuration template name
     * @param addSearchFilters If true, prepend configured search filters as fields
     * @return List of allowed advanced search fields
     * @should omit languaged fields for other languages
     * @should add search filters
     */
    public static List<AdvancedSearchFieldConfiguration> getAdvancedSearchAllowedFields(final String language, String template,
            boolean addSearchFilters) {
        // logger.trace("getAdvancedSearchAllowedFields: {} / {}", language, template);
        List<AdvancedSearchFieldConfiguration> fields =
                DataManager.getInstance().getConfiguration().getAdvancedSearchFields(template, false, language);
        if (fields == null) {
            return Collections.emptyList();
        }

        if (addSearchFilters) {
            int i = 0;
            for (SearchFilter sf : DataManager.getInstance().getConfiguration().getSearchFilters()) {
                fields.add(i++, new AdvancedSearchFieldConfiguration(sf.getField()).setLabel(sf.getLabel()));
            }
        }

        return fields;
    }

    /**
     * Getter for the field <code>currentSearch</code>.
     *
     * @return the Search object representing the active search query and its results
     */
    public Search getCurrentSearch() {
        return currentSearch;
    }

    /**
     * Setter for the field <code>currentSearch</code>.
     *
     * @param currentSearch the Search object representing the active search query and its results
     */
    public void setCurrentSearch(Search currentSearch) {
        logger.trace("Setting current search to {}", currentSearch);
        this.currentSearch = currentSearch;
    }

    /**
     * isFuzzySearchEnabled.
     *
     * @return true if fuzzy matching is enabled for search queries, false otherwise
     */
    public boolean isFuzzySearchEnabled() {
        return fuzzySearchEnabled;
    }

    /**
     * Setter for the field <code>fuzzySearchEnabled</code>.
     *
     * @param fuzzySearchEnabled true to enable fuzzy matching in search queries, false for exact matching
     */
    public void setFuzzySearchEnabled(boolean fuzzySearchEnabled) {
        this.fuzzySearchEnabled = fuzzySearchEnabled;
    }

    /**
     * saveSearchAction.
     *
     * @should add all values correctly
     * @return the empty navigation outcome string after persisting the current search
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String saveSearchAction() throws DAOException {
        if (StringUtils.isBlank(currentSearch.getName())) {
            Messages.error("nameRequired");
            return "";
        }

        currentSearch.setLastHitsCount(currentSearch.getHitsCount());

        UserBean ub = BeanUtils.getUserBean();
        if (ub != null) {
            currentSearch.setOwner(ub.getUser());
        }
        currentSearch.setDateUpdated(DateTools.now());
        if (DataManager.getInstance().getDao().addSearch(currentSearch) != null) {
            currentSearch.setSaved(true);
            Messages.info("saveSearchSuccess");
        } else {
            Messages.error("errSave");
        }

        return "";
    }

    /**
     * Returns the URL to the RSS feed for the current search.
     *
     * @return RSS feed URL, or null if no search string is set
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getRssUrl() throws ViewerConfigurationException {
        if (searchStringInternal == null) {
            return null;
        }

        String currentQuery = SearchHelper.prepareQuery(searchStringInternal);
        AbstractApiUrlManager urls = DataManager.getInstance().getRestApiManager().getDataApiManager().orElse(null);
        if (urls == null) {

            try {
                return new StringBuilder().append(DataManager.getInstance().getConfiguration().getRestApiUrl())
                        .append("rss/search/")
                        .append(URLEncoder.encode(currentQuery, URL_ENCODING))
                        .append('/')
                        .append(URLEncoder.encode(facets.getActiveFacetString(), URL_ENCODING))
                        .append("/-/")
                        .toString();
            } catch (UnsupportedEncodingException e) {
                logger.warn("Could not encode query '{}' for URL", currentQuery);
                return new StringBuilder().append(DataManager.getInstance().getConfiguration().getRestApiUrl())
                        .append("rss/search/")
                        .append(currentQuery)
                        .append('/')
                        .append(facets.getActiveFacetString())
                        .append("/-/")
                        .toString();
            }

        }

        String facetQuery = StringUtils.isBlank(facets.getActiveFacetString().replace("-", "")) ? null : facets.getActiveFacetString();
        return urls.path(ApiUrls.RECORDS_RSS)
                .query("query", currentQuery)
                .query("facets", facetQuery)
                .build();
    }

    /**
     * isSearchSavingEnabled.
     *
     * @return true if saving searches is enabled in the configuration, false otherwise
     */
    public boolean isSearchSavingEnabled() {
        return DataManager.getInstance().getConfiguration().isSearchSavingEnabled();
    }

    /**
     * executeSavedSearchAction.
     *
     * @param search previously saved search object to re-execute
     * @return the navigation outcome string after restoring and executing the saved search, or null if the redirect URL cannot be built
     */
    public String executeSavedSearchAction(Search search) {
        logger.trace("executeSavedSearchAction");
        if (search == null) {
            throw new IllegalArgumentException("search may not be null");
        }

        searchString = search.getUserInput();
        HttpServletResponse response = (HttpServletResponse) FacesContext.getCurrentInstance().getExternalContext().getResponse();
        try {
            response.sendRedirect(search.getUrl());
            return null;
        } catch (IOException e) {
            logger.error(e.getMessage(), e);
        }

        return "";
    }

    /**
     * exportSearchAsRisAction.
     *
     * @return the empty navigation outcome string
     * @deprecated Superseded by the generic XSLT export endpoint {@code /api/v1/search/export/{format}}.
     *             The RIS format button in the search list links directly to that endpoint.
     */
    @Deprecated(since = "26.04", forRemoval = true)
    public String exportSearchAsRisAction() {
        logger.warn("exportSearchAsRisAction is deprecated and no longer functional; use /api/v1/search/export/ris instead");
        return "";
    }

    /**
     * Getter for the field <code>hitsPerPage</code>.
     *
     * @return the number of search results displayed per page
     */
    public int getHitsPerPage() {
        return hitsPerPage;
    }

    /**
     * Setter for the field <code>hitsPerPage</code>.
     *
     * @param hitsPerPage the number of search results to display per page
     */
    public void setHitsPerPage(int hitsPerPage) {
        logger.trace("setHitsPerPage: {}", hitsPerPage);
        this.hitsPerPage = hitsPerPage;
        setHitsPerPageSetterCalled(true);
    }

    /**
     * Like setHitsPerPage() but doesn't trigger the boolean.
     *
     * @param hitsPerPage the number of search results to display per page
     * @should not change hitsPerPageSetterCalled value
     */
    public void setHitsPerPageNoTrigger(int hitsPerPage) {
        // logger.trace("setHitsPerPageNoTrigger: {}", hitsPerPage); //NOSONAR Debug
        this.hitsPerPage = hitsPerPage;
    }

    /**
     * isHitsPerPageSetterCalled.
     *
     * @return true if the hits-per-page setter has been explicitly invoked during the current request, false otherwise
     */
    public boolean isHitsPerPageSetterCalled() {
        return hitsPerPageSetterCalled;
    }

    /**
     * Setter for the field <code>hitsPerPageSetterCalled</code>.
     *
     * @param hitsPerPageSetterCalled true if the hits-per-page setter has been explicitly invoked during the current request
     */
    public void setHitsPerPageSetterCalled(boolean hitsPerPageSetterCalled) {
        // logger.trace("setHitsPerPageSetterCalled: {}", hitsPerPageSetterCalled); //NOSONAR Debug
        this.hitsPerPageSetterCalled = hitsPerPageSetterCalled;
    }

    /**
     * Getter for the field <code>advancedSearchQueryInfo</code>.
     *
     * @return the HTML-escaped human-readable description of the current advanced search query
     * @should html escape string
     */
    public String getAdvancedSearchQueryInfo() {
        return StringEscapeUtils.escapeHtml4(advancedSearchQueryInfo);
    }

    /**
     * @return topstruct-level exclusion filter query built from non-hierarchical NOT items, or null if none. Package-private for tests.
     */
    String getAdvancedSearchNegationFilterQuery() {
        if (advancedSearchNegationQueries.isEmpty()) {
            return null;
        }
        IndexAccess index = IndexAccess.filtered();
        StringBuilder sb = new StringBuilder("(*:*");
        for (String query : advancedSearchNegationQueries) {
            sb.append(" -").append(index.joinQuery(SolrConstants.PI_TOPSTRUCT, SolrConstants.PI, query));
        }
        return sb.append(')').toString();
    }

    /** {@inheritDoc} */
    @Override
    public SearchFacets getFacets() {
        return facets;
    }

    /**
     * isDownloadReady.
     *
     * @return a Future resolving to true when the export download is ready
     */
    public Future<Boolean> isDownloadReady() {
        try {
            synchronized (downloadReady) {
                return downloadReady;
            }
        } catch (NullPointerException e) {
            return downloadReady;
        }
    }

    /**
     * getTotalNumberOfVolumes.
     *
     * @return a long.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public long getTotalNumberOfVolumes() throws IndexUnreachableException, PresentationException {
        String query = SearchHelper.buildFinalQuery(SearchHelper.ALL_RECORDS_QUERY, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        return IndexAccess.filtered().getHitCount(query);
    }

    /**
     * Returns the proper search URL part for the current search type.
     *
     * @should return correct url
     * @should return null if navigationHelper is null
     * @return the URL for the search page matching the currently active search type
     */
    public String getSearchUrl() {
        if (navigationHelper == null) {
            return null;
        }

        switch (activeSearchType) {
            case SearchHelper.SEARCH_TYPE_ADVANCED:
                return navigationHelper.getAdvancedSearchUrl();
            case SearchHelper.SEARCH_TYPE_TERMS:
                return navigationHelper.getTermUrl();
            default:
                return navigationHelper.getSearchUrl();
        }

    }

    /** {@inheritDoc} */
    @Override
    public int getLastPage() {
        if (currentSearch != null) {
            return currentSearch.getLastPage(hitsPerPage);
        }

        return 0;
    }

    /**
     * getStructElement.
     *
     * @param pi persistent identifier of the record
     * @return the top-level StructElement for the record with the given PI
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public StructElement getStructElement(String pi) throws IndexUnreachableException, PresentationException {
        SolrDocument doc = IndexAccess.filtered().getDocumentByPI(pi);
        return new StructElement((String) doc.getFirstValue(SolrConstants.IDDOC), doc);
    }

    /** {@inheritDoc} */
    @Override
    public String getCurrentSearchUrlRoot() {
        switch (activeSearchType) {
            case SearchHelper.SEARCH_TYPE_ADVANCED:
                return navigationHelper.getAdvancedSearchUrl();
            case SearchHelper.SEARCH_TYPE_TERMS:
                return navigationHelper.getTermUrl();
            default:
                return navigationHelper.getSearchUrl();
        }
    }

    /**
     * getCurrentSearchUrlPart.
     *
     * @return Parameter string for pretty:search5 URLs.
     */
    public String getCurrentSearchUrlPart() {
        return new StringBuilder().append("/-/")
                .append(getExactSearchString())
                .append('/')
                .append(getCurrentPage())
                .append('/')
                .append(getSortStringEncoded())
                .append('/')
                .append(facets.getActiveFacetString())
                .append('/')
                .toString();
    }

    /**
     * updateFacetItem.
     *
     * @param field Solr field name of the facet to update
     * @param hierarchical true if the field uses hierarchical faceting
     */
    public void updateFacetItem(String field, boolean hierarchical) {
        getFacets().updateFacetItem(field, hierarchical);
        String url = getCurrentSearchUrl();
        redirectToURL(url);
    }

    /**
     * @return Current search URL
     */
    private String getCurrentSearchUrl() {
        Optional<ViewerPath> oCurrentPath = ViewHistory.getCurrentView(BeanUtils.getRequest());
        if (oCurrentPath.isPresent()) {
            ViewerPath currentPath = oCurrentPath.get();
            StringBuilder sb = new StringBuilder();
            sb.append(currentPath.getApplicationUrl()).append("/").append(currentPath.getPrettifiedPagePath());
            URI uri = URI.create(sb.toString());
            uri = getParameterPath(uri);
            return StringTools.appendTrailingSlash(uri.toString()) + navigationHelper.getSubThemeQueryParam();
        }

        //fallback
        return StringConstants.PREFIX_PRETTY + "search5";
    }

    /**
     * 
     * @param basePath Base URI to append search parameters to
     * @return {@link URI}
     */
    private URI getParameterPath(final URI basePath) {
        URI ret = ViewerPathBuilder.resolve(basePath, getActiveContext());
        // URL-encode query if not yet encoded
        String exactSearchString = getExactSearchString();
        ret = ViewerPathBuilder.resolve(ret, exactSearchString);
        ret = ViewerPathBuilder.resolve(ret, Integer.toString(getCurrentPage()));
        ret = ViewerPathBuilder.resolve(ret, getSortStringEncoded());
        ret = ViewerPathBuilder.resolve(ret, StringTools.encodeUrl(getFacets().getActiveFacetString()));

        return ret;
    }

    /**
     * 
     * @param url Target URL to redirect to
     */
    private static void redirectToURL(String url) {
        final FacesContext context = FacesContext.getCurrentInstance();
        try {
            context.getExternalContext().redirect(url);
        } catch (IOException e) {
            logger.error("Failed to redirect to url", e);
        }
    }

    /**
     * Returns a list of FilterLink elements for the given field over all documents in the index (optionally filtered by a subquery). Replaces the
     * method in the old TagLib class.
     *
     * @param field Solr field name to retrieve facet values for
     * @param subQuery optional Solr sub-query to filter the facet base set
     * @param resultLimit maximum number of facet values to return
     * @param reverseOrder true to sort facet values in reverse order
     * @return a list of facet items for the given field over all indexed documents, optionally filtered by the sub-query
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public List<IFacetItem> getStaticFacets(final String field, final String subQuery, Integer resultLimit, final Boolean reverseOrder)
            throws PresentationException, IndexUnreachableException {
        StringBuilder sbQuery = new StringBuilder(100);
        sbQuery.append(SearchHelper.ALL_RECORDS_QUERY)
                .append(SearchHelper.getScopeSuffixes(false, true, true));

        if (StringUtils.isNotEmpty(subQuery)) {
            sbQuery.append(" AND (").append(subQuery.startsWith(SolrConstants.SOLR_QUERY_AND) ? subQuery.substring(5) : subQuery).append(')');
        }
        String useField = SearchHelper.facetifyField(field);
        QueryResponse resp = IndexAccess.filtered()
                .search(sbQuery.toString(), 0, 0, null, Collections.singletonList(useField), Collections.singletonList(SolrConstants.IDDOC));
        if (resp == null || resp.getFacetField(useField) == null || resp.getFacetField(useField).getValues() == null) {
            return Collections.emptyList();
        }

        Map<String, Long> result =
                resp.getFacetField(useField).getValues().stream().filter(count -> count.getName().charAt(0) != 1).sorted((count1, count2) -> {
                    int compValue;
                    if (count1.getName().matches("\\d+") && count2.getName().matches("\\d+")) {
                        compValue = Long.compare(Long.parseLong(count1.getName()), Long.parseLong(count2.getName()));
                    } else {
                        compValue = count1.getName().compareToIgnoreCase(count2.getName());
                    }
                    if (Boolean.TRUE.equals(reverseOrder)) {
                        compValue *= -1;
                    }
                    return compValue;
                })
                        .limit(resultLimit > 0 ? resultLimit : resp.getFacetField(useField).getValues().size())
                        .collect(Collectors.toMap(Count::getName, Count::getCount));
        List<String> hierarchicalFields = DataManager.getInstance().getConfiguration().getHierarchicalFacetFields();

        return FacetItem.generateFacetItems(useField, result, true, reverseOrder, hierarchicalFields.contains(useField));
    }

    /** {@inheritDoc} */
    @Override
    public boolean isSearchPerformed() {
        return currentSearch != null;
    }

    /**
     * {@inheritDoc}
     *
     * @should return true if search string set
     * @should return false if search string empty
     */
    @Override
    public boolean isExplicitSearchPerformed() {
        // getExactSearchString() may return null; guard before replace() to avoid a NullPointerException (java:S2259)
        String exactSearchString = getExactSearchString();
        return exactSearchString != null && StringUtils.isNotBlank(exactSearchString.replace("-", ""));
    }

    /**
     * Checks whether at least one of the configured facet fields (regular, range or geo) would actually render selectable content for the current
     * search result. Used to hide the "available filters" section header when no facet has anything to offer.
     *
     * @return true if at least one facet field has content to display; false otherwise
     * @should return true if a field facet has sufficient values
     * @should return true if an active facet exists for a field
     * @should return true if the geo facet map is available
     * @should return false if no facet has content
     */
    public boolean isHasAvailableFacetFields() {
        // Resolve the language via BeanUtils (as in setSortString() etc.) instead of the injected navigationHelper:
        // the helper may be absent, and SolrTools.isHasWrongLanguageCode() rejects a null language with an IllegalArgumentException
        String language = BeanUtils.getLocale().getLanguage();
        List<String> rangeFields = facets.getAllRangeFacetFields();
        List<String> geoFields = facets.getGeoFacetFields();
        for (String field : facets.getAllFacetFields()) {
            if (rangeFields.contains(field)) {
                try {
                    if (facets.isHasRangeFacets() && !facets.getValueRange(field).isEmpty()) {
                        return true;
                    }
                } catch (PresentationException | IndexUnreachableException e) {
                    logger.warn(e.getMessage());
                }
            } else if (geoFields.contains(field)) {
                if (isShowGeoFacetMap()) {
                    return true;
                }
            } else if (!DataManager.getInstance().getConfiguration().isFacetFieldSkipInWidget(field)
                    && !facets.isHasWrongLanguageCode(field, language)
                    && (facets.isFacetListSizeSufficient(field) || !facets.getActiveFacetsForField(field).isEmpty())) {
                return true;
            }
        }
        return false;
    }

    /**
     * setFirstQueryItemValue.
     *
     * @param value search term to set on the first advanced query item
     */
    public void setFirstQueryItemValue(String value) {
        this.advancedSearchQueryGroup.getQueryItems().get(0).setValue(value);
    }

    /**
     * getFirstQueryItemValue.
     */
    public void getFirstQueryItemValue() {
        this.advancedSearchQueryGroup.getQueryItems().get(0).getValue();
    }

    /**
     * setBookmarkListName.
     *
     * @param name bookmark list name to set as advanced search query value
     */
    public void setBookmarkListName(String name) {
        SearchQueryItem item = this.advancedSearchQueryGroup.getQueryItems().get(0);
        item.setValue(name);
        item.setField(SolrConstants.BOOKMARKS);

    }

    /**
     * getBookmarkListName.
     *
     * @return name of the bookmark list set in the advanced search query
     */
    public String getBookmarkListName() {
        return this.advancedSearchQueryGroup.getQueryItems()
                .stream()
                .filter(item -> item.getField() != null && item.getField().equals(SolrConstants.BOOKMARKS))
                .filter(item -> item.getValue() != null && !item.getValue().startsWith(PREFIX_KEY))
                .findFirst()
                .map(SearchQueryItem::getValue)
                .orElse("");
    }

    /**
     * setBookmarkListName.
     *
     * @param key The sharing key to set
     */
    public void setBookmarkListSharedKey(String key) {
        SearchQueryItem item = this.advancedSearchQueryGroup.getQueryItems().get(0);
        item.setValue(PREFIX_KEY + key);
        item.setField(SolrConstants.BOOKMARKS);

    }

    /**
     * getBookmarkListName.
     *
     * @return sharing key of the bookmark list set in the advanced search query
     */
    public String getBookmarkListSharedKey() {
        String value = this.advancedSearchQueryGroup.getQueryItems()
                .stream()
                .filter(item -> item.getField() != null && item.getField().equals(SolrConstants.BOOKMARKS))
                .filter(item -> item.getValue() != null && item.getValue().startsWith(PREFIX_KEY))
                .findFirst()
                .map(SearchQueryItem::getValue)
                .orElse("");
        return value.replace(PREFIX_KEY, "");
    }

    /**
     * Getter for the field <code>proximitySearchDistance</code>.
     *
     * @return a int
     */
    public int getProximitySearchDistance() {
        return proximitySearchDistance;
    }

    /**
     * searchInRecord. Narrowing down search leads to advanced search
     *
     * @param piField Solr field name holding the record identifier
     * @param piValue persistent identifier value to restrict the search to
     * @return Navigation outcome
     */
    public String searchInRecord(String piField, String piValue) {
        return searchInRecord(piField, piValue, null, null, false);
    }

    /**
     * searchInToc. Narrowing down search leads by to record toc
     *
     * @param piField Solr field name holding the record identifier
     * @param piValue persistent identifier value to restrict the search to
     * @param date1 Start date for the calendar day range filter
     * @param date2 End date for the calendar day range filter
     * @return Navigation outcome
     */
    public String searchInToc(String piField, String piValue, String date1, String date2) {
        return searchInRecord(piField, piValue, date1, date2, true);
    }

    /**
     * searchInRecord.
     *
     * @param piField Solr field name holding the record identifier
     * @param piValue persistent identifier value to restrict the search to
     * @param date1 Start date for the calendar day range filter
     * @param date2 End date for the calendar day range filter
     * @param tocOrigin if true, the {@link #advancedSearchOrigin} will be set to toc, so narrowing down the search will lead back to the toc page of
     *            the record
     * @return Navigation outcome
     * @should reset CALENDAR_DAY query item when no dates are supplied
     * @should preserve freshly typed search term when no dates are supplied
     * @should populate CALENDAR_DAY query item when both dates are supplied
     * @should preserve freshly typed search term when called with dates from the calendar TocView
     * @should set advancedSearchOrigin with pi label and docstrct from active document
     * @should not set advancedSearchOrigin when pi is blank
     */
    public String searchInRecord(String piField, String piValue, String date1, String date2, boolean tocOrigin) {
        logger.debug("searchInRecord: piField={}, piValue={}, date1={}, date2={}", piField, piValue, date1, date2);
        // Clear any active facets from the browsing context so they don't pollute the search
        this.facets.resetActiveFacets();
        // Both entry points (search-in-current-item widget and the calendar TocView) bind an
        // input field to queryItems[1].value. By the time this action fires, JSF has already
        // written the current form value back to that property — whatever the user last had in
        // the text box, whether freshly typed or left as-is. We capture that now and restore it
        // after the reset so it is not lost by the wipe.
        List<SearchQueryItem> items = this.advancedSearchQueryGroup.getQueryItems();
        boolean hasDates = StringUtils.isNotEmpty(date1) && StringUtils.isNotEmpty(date2);
        String preservedSearchTerm = items.size() > 1 ? items.get(1).getValue() : null;
        logger.debug("searchInRecord: captured preservedSearchTerm='{}' from queryItems[1] (hasDates={}, items.size={})",
                preservedSearchTerm, hasDates, items.size());
        for (SearchQueryItem item : items) {
            item.reset();
        }
        items.get(0).setField(piField);
        if (StringUtils.isNotBlank(piValue)) {
            items.get(0).setValue(piValue);
        }
        items.get(0).getLines().get(0).setOperator(SearchItemOperator.AND);
        items.get(1).setField(SearchHelper.SEARCH_FILTER_ALL.getField());
        items.get(1).setLabel(SearchHelper.SEARCH_FILTER_ALL.getLabel());
        items.get(1).getLines().get(0).setOperator(SearchItemOperator.AND);
        if (StringUtils.isNotBlank(preservedSearchTerm)) {
            items.get(1).setValue(preservedSearchTerm);
        }
        // Configure queryItems[2] for YEARMONTHDAY date range only when both dates are supplied
        // (e.g. via the calendar TocView). When called without dates, the explicit reset above
        // ensures the slot is empty rather than carrying forward a previous range.
        if (items.size() > 2 && hasDates) {
            items.get(2).setField(SolrConstants.CALENDAR_DAY);
            items.get(2).setValue(date1);
            items.get(2).setValue2(date2);
            items.get(2).getLines().get(0).setOperator(SearchItemOperator.AND);
        }
        if (logger.isDebugEnabled()) {
            logger.debug("searchInRecord: post-reset state — items[0]={}:{}, items[1]={}:'{}', items[2]={}:'{}'-'{}'",
                    items.get(0).getField(), items.get(0).getValue(),
                    items.size() > 1 ? items.get(1).getField() : "-",
                    items.size() > 1 ? items.get(1).getValue() : "-",
                    items.size() > 2 ? items.get(2).getField() : "-",
                    items.size() > 2 ? items.get(2).getValue() : "-",
                    items.size() > 2 ? items.get(2).getValue2() : "-");
        }
        this.setActiveSearchType(1);
        logger.trace("Searching for: {}", this.advancedSearchQueryGroup.getQueryItems().get(1).getValue());

        String outcome = this.searchAdvanced();
        // Set advancedSearchOrigin AFTER searchAdvanced() because it calls resetSearchParameters() which would null it.
        // Require a non-blank pi so we never record an origin that has no resolvable back-link target (a blank pi
        // would otherwise produce an origin whose getOriginUrl() throws during rendering).
        ActiveDocumentBean adb = BeanUtils.getActiveDocumentBean();
        if (adb != null && adb.getViewManager() != null && StringUtils.isNotBlank(piValue)) {
            this.advancedSearchOrigin = new AdvancedSearchOrigin(
                    piValue,
                    adb.getViewManager().getTopStructElement().getLabel(),
                    adb.getViewManager().getTopStructElement().getDocStructType(),
                    tocOrigin);
        }
        return outcome;
    }

    /**
     * Executes an advanced search using the given field. The search value is set via the HTML component using this method.
     * 
     * @param queryField Advanced search field to query
     * @return Navigation outcome
     */
    public String searchInField(String queryField) {
        this.advancedSearchQueryGroup.getQueryItems().get(0).setField(queryField);
        this.advancedSearchQueryGroup.getQueryItems().get(0).getLines().get(0).setOperator(SearchItemOperator.AND);
        this.setActiveSearchType(1);

        return this.searchAdvanced();
    }

    /**
     * isSolrIndexReachable.
     *
     * @return true if Solr ping successful; false otherwise
     */
    public boolean isSolrIndexReachable() {
        return IndexAccess.unrestricted(UnrestrictedUse.SCHEMA).pingSolrIndex();
    }

    /**
     * hasGeoLocationHits.
     *
     * @return true if the current search results contain records with geo-location data, false otherwise
     * @should return true if current search has geo location hits
     * @should return false if current search has no geo location hits
     */
    public boolean hasGeoLocationHits() {
        return this.currentSearch != null && this.currentSearch.isHasGeoLocationHits();
    }

    /**
     * getHitsLocations.
     *
     * @return a list of GeoJSON strings for each search hit that has geographic coordinates
     */
    public List<String> getHitsLocations() {
        if (this.currentSearch != null) {
            return this.currentSearch.getHitsLocationList()
                    .stream()
                    //                    .distinct()
                    .map(Location::getGeoJson)
                    .collect(Collectors.toList());
        }

        return Collections.emptyList();
    }

    /**
     * Display the geo facet map if there are any hits available with geo coordinates.
     *
     * @return true if search hits with coordinates available; false otherwise
     */
    public boolean isShowGeoFacetMap() {
        return currentSearch != null && (currentSearch.isHasGeoLocationHits() || facets.getGeoFacetting().hasFeature());
    }

    /**
     * getHitsMap.
     *
     * @return a GeoMap populated with the geo-location hits from the current search result
     */
    public GeoMap getHitsMap() {
        GeoMap map = new GeoMap();
        ManualFeatureSet featureSet = new ManualFeatureSet();
        map.addFeatureSet(featureSet);
        map.setShowPopover(true);
        //set initial zoom to max zoom so map will be as zoomed in as possible
        map.setInitialView("{"
                + "\"zoom\": 5,"
                + "\"center\": [11.073397, -49.451993]"
                + "}");

        if (this.currentSearch != null) {

            List<String> features = this.currentSearch.getHitsLocationList()
                    .stream()
                    .map(Location::getGeoJson)
                    //            .distinct()
                    .collect(Collectors.toList());

            featureSet.setFeatures(features);
        }
        return map;
    }

    /**
     * facetifyField.
     *
     * @param fieldName Solr field name to convert to its facet variant
     * @return Facet variant of the given fieldName
     */
    public String facetifyField(String fieldName) {
        return SearchHelper.facetifyField(fieldName);
    }

    /**
     * getFieldFacetValues.
     *
     * @param field Solr field name to retrieve facet values for
     * @param num maximum number of facet values to return; 0 for unlimited
     * @return List of facet values for the given field
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if the index cannot be reached
     */
    public List<FacetItem> getFieldFacetValues(String field, int num) throws IndexUnreachableException {
        return getFieldFacetValues(field, num, "");
    }

    /**
     * getFieldFacetValues.
     *
     * @param field Solr field name to retrieve facet values for
     * @param num maximum number of facet values to return; 0 for unlimited
     * @param filterQuery additional Solr filter query to restrict the facet base set
     * @return List of facet values for the given field
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if the index cannot be reached
     */
    public List<FacetItem> getFieldFacetValues(String field, final int num, String filterQuery) throws IndexUnreachableException {
        try {
            int useNum = num <= 0 ? Integer.MAX_VALUE : num;
            String query = "+(ISWORK:* OR ISANCHOR:*) " + SearchHelper.getScopeSuffixes(false, true, true);
            if (StringUtils.isNotBlank(filterQuery)) {
                query += " +(" + filterQuery + ")";
            }
            String facetField = SearchHelper.facetifyField(field);
            QueryResponse response =
                    IndexAccess.filtered().searchFacetsAndStatistics(query, null, Collections.singletonList(facetField), 1, false);
            return response.getFacetField(facetField)
                    .getValues()
                    .stream()
                    .filter(count -> !StringTools.checkValueEmptyOrInverted(count.getName()))
                    .map(FacetItem::new)
                    .sorted((f1, f2) -> Long.compare(f2.getCount(), f1.getCount()))
                    .limit(useNum)
                    .collect(Collectors.toList());
        } catch (PresentationException e) {
            logger.warn("Error rendering field facet values: {}", e.toString());
            return Collections.emptyList();
        }
    }

    /**
     * getSearchSortingOptions.
     *
     * @param language BCP 47 language tag for translating sort option labels
     * @return List of sorting options for the given language
     * @should use current random seed option instead of default
     * @should return sorting options with language specific default field first
     */
    public Collection<SearchSortingOption> getSearchSortingOptions(String language) {
        Collection<SearchSortingOption> options = DataManager.getInstance().getConfiguration().getSearchSortingOptions(language);
        Collection<SearchSortingOption> ret = new ArrayList<>(options.size());
        for (SearchSortingOption option : options) {
            // If random sorting is currently in use, use that particular seed
            if (option.getField().equals(SolrConstants.SORT_RANDOM) && searchSortingOption != null
                    && searchSortingOption.getField().startsWith("random")) {
                ret.add(searchSortingOption);
            } else {
                ret.add(option);
            }
        }

        return ret;
    }

    /**
     * getQueryResultCount.
     *
     * @param query Solr query to count results for
     * @return Number of hits for the given query
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if the index cannot be reached
     * @throws io.goobi.viewer.exceptions.PresentationException if an error occurs while loading or presenting record data
     * @should not count work matched only in inaccessible section
     * @should not count inaccessible work with open section
     */
    public long getQueryResultCount(String query) throws IndexUnreachableException, PresentationException {
        IndexAccess index = IndexAccess.filtered();
        String finalQuery = SearchHelper.buildFinalQuery(index, query, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        return index.getHitCount(finalQuery, SearchHelper.getAggregationScopeFilterQueries(SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
    }

    /**
     * getFinalSolrQueryEscaped.
     *
     * @return URL-encoded final query
     */
    public String getFinalSolrQueryEscaped() {
        return StringTools.encodeUrl(getFinalSolrQueryOfRequest(SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
    }

    public String getFinalSolrQueryEscaped(SearchAggregationType type) {
        return StringTools.encodeUrl(getFinalSolrQueryOfRequest(type));
    }

    /**
     * Returns the signature of the query that {@link #getFinalSolrQueryEscaped()} renders, so that the map endpoints accept it as built by
     * the server.
     *
     * @return signature of {@link #getFinalSolrQuery()}
     * @should sign the query that the map endpoints receive
     */
    public String getFinalSolrQuerySignature() {
        return ServerQuerySignature.sign(getFinalSolrQueryOfRequest(SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
    }

    /**
     * Returns the signature of the query that {@link #getFinalSolrQueryEscaped(SearchAggregationType)} renders.
     *
     * @param type the aggregation type
     * @return signature of {@link #getFinalSolrQuery(SearchAggregationType)}
     */
    public String getFinalSolrQuerySignature(SearchAggregationType type) {
        return ServerQuerySignature.sign(getFinalSolrQueryOfRequest(type));
    }

    /**
     * Records whether the search string of the current request was rejected. The mark belongs to the request that set the search string: in a
     * session-scoped bean it would reach requests of other tabs.
     */
    private static void setSearchStringRejected(boolean rejected) {
        HttpServletRequest req = BeanUtils.getRequest();
        if (req == null) {
            return;
        }
        if (rejected) {
            req.setAttribute(SEARCH_STRING_REJECTED_ATTRIBUTE, Boolean.TRUE);
        } else {
            req.removeAttribute(SEARCH_STRING_REJECTED_ATTRIBUTE);
        }
    }

    private static boolean isSearchStringRejected() {
        HttpServletRequest req = BeanUtils.getRequest();
        return req != null && Boolean.TRUE.equals(req.getAttribute(SEARCH_STRING_REJECTED_ATTRIBUTE));
    }

    /**
     * Returns {@link #getFinalSolrQuery(SearchAggregationType)}, built once per request for the same search and query, since pages render the
     * query and its signature separately. The access condition in the query belongs to the request, so the value is not kept beyond it.
     */
    private String getFinalSolrQueryOfRequest(SearchAggregationType type) {
        HttpServletRequest req = BeanUtils.getRequest();
        if (req == null) {
            return getFinalSolrQuery(type);
        }
        String key = FINAL_SOLR_QUERY_ATTRIBUTE + type + '|' + System.identityHashCode(currentSearch) + '|'
                + (currentSearch != null ? currentSearch.getQuery() : "");
        if (req.getAttribute(key) instanceof String cached) {
            return cached;
        }
        String query = getFinalSolrQuery(type);
        req.setAttribute(key, query);
        return query;
    }

    /**
     * getCombinedFilterQueryEscaped.
     *
     * @return URL-encoded combined filter query
     */
    public String getCombinedFilterQueryEscaped() {
        return StringTools.encodeUrl(getCombinedFilterQuery());
    }

    /**
     * Returns the signature of the filter query that {@link #getCombinedFilterQueryEscaped()} renders.
     *
     * @return signature of {@link #getCombinedFilterQuery()}
     */
    public String getCombinedFilterQuerySignature() {
        return ServerQuerySignature.sign(getCombinedFilterQuery());
    }

    public String getFilterQuery() {
        return filterQuery;
    }

    public void setFilterQuery(String filterQuery) {
        this.filterQuery = filterQuery;
    }

    /**
     * The url of the viewer page loaded when the last search operation was performed, stored in {@link #lastUsedSearchPage} or the url of the default
     * search or searchAdvanced page depending on the state of this bean.
     *
     * @return a URL string
     */
    public String getLastUsedSearchUrl() {
        return this.lastUsedSearchPage
                .map(view -> ServletUtils.getServletPathWithHostAsUrlFromRequest(BeanUtils.getRequest()) + view.getCombinedPrettyfiedUrl())
                .orElse(getLastUsedDefaultSearchUrl());
    }

    private String getLastUsedDefaultSearchUrl() {
        switch (activeSearchType) {
            case SearchHelper.SEARCH_TYPE_ADVANCED:
                return PrettyUrlTools.getAbsolutePageUrl(
                        StringConstants.PRETTY_SEARCHADVANCED5,
                        getActiveContext(),
                        getExactSearchString(),
                        getCurrentPage(),
                        getSortStringEncoded(),
                        facets.getActiveFacetString());
            case SearchHelper.SEARCH_TYPE_TERMS:
                return PrettyUrlTools.getAbsolutePageUrl(
                        StringConstants.PRETTY_SEARCHTERM5,
                        getActiveContext(),
                        getExactSearchString(),
                        getCurrentPage(),
                        getSortStringEncoded(),
                        facets.getActiveFacetString());
            default:
                return PrettyUrlTools.getAbsolutePageUrl(
                        StringConstants.PRETTY_NEWSEARCH5,
                        getActiveContext(),
                        getExactSearchString(),
                        getCurrentPage(),
                        getSortStringEncoded(),
                        facets.getActiveFacetString());
        }
    }

    /** {@inheritDoc} */
    @Override
    public String changeSorting() throws IOException {
        logger.trace("changeSorting");
        switch (getActiveSearchType()) {
            case SearchHelper.SEARCH_TYPE_ADVANCED:
                return StringConstants.PRETTY_SEARCHADVANCED5;
            case SearchHelper.SEARCH_TYPE_TERMS:
                return StringConstants.PRETTY_SEARCHTERM5;
            default:
                return StringConstants.PRETTY_NEWSEARCH5;
        }
    }

    public HttpServletRequest getHttpRequest() {
        return this.request;
    }

    @Override
    public List<QuickFilterField> getQuickFilterFields() {
        return DataManager.getInstance().getConfiguration().getQuickFilterFields();
    }

    @Override
    public String getQuickFilterTemplateName() {
        return DataManager.getInstance().getConfiguration().getQuickFilterTemplateName();
    }

    @Override
    public boolean isQuickFiltersOrigin() {
        return quickFiltersOrigin;
    }

    @Override
    public void setQuickFiltersOrigin(boolean quickFiltersOrigin) {
        this.quickFiltersOrigin = quickFiltersOrigin;
    }

    @Override
    public String getQuickFilterDateFrom() {
        return quickFilterDateFrom;
    }

    @Override
    public void setQuickFilterDateFrom(String quickFilterDateFrom) {
        this.quickFilterDateFrom = quickFilterDateFrom;
    }

    @Override
    public String getQuickFilterDateTo() {
        return quickFilterDateTo;
    }

    @Override
    public void setQuickFilterDateTo(String quickFilterDateTo) {
        this.quickFilterDateTo = quickFilterDateTo;
    }

    @Override
    public Map<String, String> getQuickFilterValues() {
        if (quickFilterValues.isEmpty()) {
            for (QuickFilterField field : getQuickFilterFields()) {
                if (field.getSolrField() != null && !field.getSolrField().isEmpty()) {
                    quickFilterValues.put(field.getSolrField(), "");
                }
            }
        }
        return quickFilterValues;
    }

    public void setQuickFilterValues(Map<String, String> quickFilterValues) {
        this.quickFilterValues = quickFilterValues;
    }

    public String getUrlQueryParams() {
        StringBuilder sb = new StringBuilder();
        if (this.navigationHelper != null) {
            sb.append(this.navigationHelper.getSubThemeQueryParam());
        }
        String searchFilterQuery = new FilterQueryParser().getFilterQuery(this.request).orElse("");
        if (StringUtils.isNotBlank(searchFilterQuery)) {
            if (sb.isEmpty()) {
                sb.append("?");
            } else {
                sb.append("&");
            }
            sb.append("filterQuery=").append(searchFilterQuery);
        }
        return sb.toString();
    }

}
