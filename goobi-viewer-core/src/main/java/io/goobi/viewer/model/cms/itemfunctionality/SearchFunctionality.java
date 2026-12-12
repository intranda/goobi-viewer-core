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
package io.goobi.viewer.model.cms.itemfunctionality;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.model.search.QuickFilterField;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.maps.GeoMap;
import io.goobi.viewer.model.search.FilterQueryParser;
import io.goobi.viewer.model.search.SearchFacets;
import io.goobi.viewer.model.search.SearchFilter;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.search.SearchInterface;
import io.goobi.viewer.model.urlresolution.ViewHistory;
import io.goobi.viewer.model.urlresolution.ViewerPath;
import io.goobi.viewer.model.urlresolution.ViewerPathBuilder;
import io.goobi.viewer.solr.access.QueryInput;
import jakarta.faces.context.FacesContext;

/**
 * CMS item functionality that embeds a search interface with its own query and facet state.
 *
 * @author Florian Alpers
 */
public class SearchFunctionality implements Functionality, SearchInterface {

    private static final Logger logger = LogManager.getLogger(SearchFunctionality.class);

    private static final String ERROR_SEARCHBEAN_NULL = "Cannot search: SearchBean is null";

    // Looked up lazily: outside of JSF without session the lookup returns null, which must not stick to this instance
    private SearchBean searchBean = null;

    /**
     * The current page of the search result list
     */

    
    private final String baseUrl;
    private final String pageFacetString;

    /**
     * Creates a new SearchFunctionality instance.
     *
     * @param pageFacetString Solr filter query fixed for this CMS page
     * @param baseUrl base URL of the CMS page hosting this search
     */
    public SearchFunctionality(String pageFacetString, String baseUrl) {
        this.pageFacetString = pageFacetString;
        this.baseUrl = baseUrl;
    }

    /** {@inheritDoc} */
    @Override
    public String resetSearch() {
        getSearchBean().resetSearchAction();
        redirectToSearchUrl(false);
        return "";
    }

    /**
     * redirectToSearchUrl.
     *
     * @param keepUrlParameter if true, append current search parameters to the redirect URL
     */
    public void redirectToSearchUrl(boolean keepUrlParameter) {
        logger.trace("redirectToSearchUrl({})", keepUrlParameter);
        try {
            ViewerPathBuilder.createPath(BeanUtils.getRequest(), this.baseUrl).ifPresent(path -> {
                if (path != null) {
                    if (keepUrlParameter) {
                        path.setParameterPath(getParameterPath());
                    }
                    final FacesContext context = FacesContext.getCurrentInstance();
                    String redirectUrl = path.getApplicationName() + path.getCombinedPrettyfiedUrl(false);
                    redirectUrl = StringTools.appendTrailingSlash(redirectUrl);
                    // Add GET params after the slash
                    redirectUrl = redirectUrl + (StringUtils.isNotEmpty(path.getQueryString()) ? ("?" + path.getQueryString()) : "");
                    try {
                        context.getExternalContext().redirect(redirectUrl);
                    } catch (IOException e) {
                        logger.error("Failed to redirect to url", e);
                    }
                }
            });
        } catch (DAOException e) {
            logger.error("Error retrieving search url", e);
        }
    }

    /** {@inheritDoc} */
    @Override
    public String searchSimple() {
        logger.trace("searchSimple");
        if (getSearchBean() == null) {
            logger.error(ERROR_SEARCHBEAN_NULL);
        } else {
            getSearchBean().searchSimple(true, false);
            redirectToSearchUrl(true);
        }
        return "";
    }

    @Override
    public String searchSimpleWithOrigin(boolean origin) {
        if (getSearchBean() == null) {
            logger.error(ERROR_SEARCHBEAN_NULL);
            return "";
        }
        getSearchBean().searchSimpleWithOrigin(origin);
        redirectToSearchUrl(true);
        return "";
    }

    /** {@inheritDoc} */
    @Override
    public String searchAdvanced() {
        logger.trace("searchAdvanced");
        if (getSearchBean() == null) {
            logger.error(ERROR_SEARCHBEAN_NULL);
        } else {
            getSearchBean().searchAdvanced();
            redirectToSearchUrl(true);
        }
        return "";
    }

    /**
     * searchFacetted.
     */
    public void searchFacetted() {
        logger.trace("searchSimple");
        if (getSearchBean() == null) {
            logger.error(ERROR_SEARCHBEAN_NULL);
        } else {
            getSearchBean().searchSimple(true, true);
            redirectToSearchUrl(true);
        }
    }

    /**
     * search.
     *
     * @param subtheme subtheme discriminator value to filter search
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public void search(String subtheme) throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        logger.trace("searchAction");
        if (getSearchBean() == null) {
            logger.error(ERROR_SEARCHBEAN_NULL);
            return;
        }
        String filterString;
        try {
            filterString = getCompleteFilterString(subtheme);
        } catch (IllegalArgumentException e) {
            throw QueryInput.rejectedQueryException();
        }
        getSearchBean().search(filterString);
    }

    /**
     * 
     * @param subtheme subtheme discriminator value to filter search
     * @return {@link String}
     */
    private String getCompleteFilterString(String subtheme) {

        String filterString = new FilterQueryParser().getFilterQuery(getSearchBean().getHttpRequest()).map(queryFilter -> {
            String pageQuery = getPageFacetString();
            if (StringUtils.isNotBlank(pageQuery)) {
                return "+(%s) +(%s)".formatted(queryFilter, pageQuery);
            } else {
                return queryFilter;
            }
        }).orElse(getPageFacetString());
        String subthemeFilter = getSubthemeFilter(subtheme);

        if (StringUtils.isNoneBlank(subthemeFilter, filterString)) {
            return "+($1) +($2)".replace("$1", filterString).replace("$2", subthemeFilter);
        } else if (StringUtils.isNotBlank(filterString)) {
            return filterString;
        } else if (StringUtils.isNotBlank(subthemeFilter)) {
            return subthemeFilter;
        } else {
            return "";
        }
    }

    /**
     * @param subtheme subtheme discriminator value to build filter for
     * @return Solr query part for subtheme
     */
    private static String getSubthemeFilter(String subtheme) {
        if (StringUtils.isNotBlank(subtheme)) {
            String subthemeDiscriminatorField = DataManager.getInstance().getConfiguration().getSubthemeDiscriminatorField();
            return subthemeDiscriminatorField + ":" + subtheme;
        }

        return "";
    }

    /**
     * The part of the search url before the page number.
     *
     * @return the URL prefix for the CMS search page, including base URL, context, and query string
     * @should include active context and URL-encoded query string in prefix
     */
    public String getUrlPrefix() {
        StringBuilder sb = new StringBuilder();
        sb.append(getBaseUrl());
        sb.append(getActiveContext()).append("/");
        sb.append(getQueryString()).append("/");
        return sb.toString();
    }

    /**
     * getUrlSuffix.
     *
     * @return the URL suffix for the CMS search page, including sort string and facet string
     */
    public String getUrlSuffix() {
        return getUrlSuffix(getSortString());
    }

    /**
     * The part of the search url after the page number.
     *
     * @param solrSortFields Solr sort field string to embed in the URL
     * @return the URL suffix for the CMS search page using the given sort fields
     */
    public String getUrlSuffix(String solrSortFields) {
        StringBuilder sb = new StringBuilder();
        sb.append(SearchHelper.encodeSortStringForUrl(solrSortFields)).append("/");
        sb.append(getFacetString()).append("/");
        return sb.toString();
    }

    /** {@inheritDoc} */
    @Override
    public void setPageNo(int pageNo) {

        Optional.ofNullable(getSearchBean()).ifPresent(bean -> bean.setCurrentPage(pageNo));
    }

    /** {@inheritDoc} */
    @Override
    public int getPageNo() {
        return Optional.ofNullable(getSearchBean()).map(SearchBean::getCurrentPage).orElse(1);
    }

    /** {@inheritDoc} */
    @Override
    public int getCurrentPage() {
        return getPageNo();
    }

    /**
     * getSearchBean.
     *
     * @return the SearchBean used by this search functionality
     */
    public SearchBean getSearchBean() {
        if (searchBean == null) {
            searchBean = BeanUtils.getSearchBean();
        }
        return searchBean;
    }

    /**
     * SearchBean injection for tests.
     * 
     * @param searchBean the search bean to inject
     */
    void setSearchBean(SearchBean searchBean) {
        this.searchBean = searchBean;
    }

    /**
     * getHitsPerPage.
     *
     * @return the number of search hits displayed per page
     */
    public int getHitsPerPage() {
        return getSearchBean().getHitsPerPage();
    }

    /** {@inheritDoc} */
    @Override
    public String getActiveContext() {
        return getSearchBean().getActiveContext();
    }

    /** {@inheritDoc} */
    @Override
    public void setActiveContext(String activeContext) {
        getSearchBean().setActiveContext(activeContext);
    }

    /** {@inheritDoc} */
    @Override
    public String getSortString() {
        return getSearchBean().getSortString();
    }

    /** {@inheritDoc} */
    @Override
    public void setSortString(String solrSortFields) {
        getSearchBean().setSortString(solrSortFields);
    }

    /**
     * getFacetString.
     *
     * @return the currently active facet filter string
     */
    public String getFacetString() {
        return getSearchBean().getFacets().getActiveFacetString();
    }

    /**
     * setFacetString.
     *
     * @param facetString active facet filter string to apply
     */
    public void setFacetString(String facetString) {
        getSearchBean().getFacets().setActiveFacetString(facetString);
    }

    /**
     * getQueryString.
     *
     * @return the exact search string from the underlying SearchBean
     */
    public String getQueryString() {
        return getSearchBean().getExactSearchString();
    }

    /** {@inheritDoc} */
    @Override
    public String getExactSearchString() {
        return getQueryString();
    }

    /**
     * setQueryString.
     *
     * @param s exact search query string to set
     */
    public void setQueryString(String s) {
        getSearchBean().setExactSearchString(s);
    }

    /**
     * Getter for the field <code>baseUrl</code>.
     *
     * @return the base URL of the CMS page hosting this search functionality
     */
    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * 
     * @return {@link URI}
     * @should include five parameters
     */
    URI getParameterPath() {
        URI path = URI.create("");
        // URL-encoder query, if necessary (otherwise, exceptions might occur)
        String queryString = getQueryString();
        path = ViewerPathBuilder.resolve(path, getActiveContext());
        path = ViewerPathBuilder.resolve(path, queryString);
        path = ViewerPathBuilder.resolve(path, Integer.toString(getPageNo()));
        path = ViewerPathBuilder.resolve(path, getSortStringEncoded());
        path = ViewerPathBuilder.resolve(path, getFacetString());
        return path;
    }

    /**
     * Getter for the field <code>pageFacetString</code>.
     *
     * @return the facet filter string applied to the current search page
     */
    public String getPageFacetString() {
        return pageFacetString;
    }

    /**
     * getNewSearchUrl.
     *
     * @return the search URL with the sort field reset to default (no sorting)
     */
    public String getNewSearchUrl() {
        return getSortUrl("-", false);
    }

    public String changeSorting() throws IOException {
        String sortString = getSearchBean().getSortString();
        String url = getSortUrl(sortString, false);
        FacesContext.getCurrentInstance()
                .getExternalContext()
                .redirect(url);
        return "";
    }

    /**
     * getSortUrl.
     *
     * @param sortString Solr sort field name to include in the URL
     * @param descending if true, prefix the sort field with '!' for descending order
     * @return the search URL for the current page with the given sort order applied
     */
    public String getSortUrl(final String sortString, final boolean descending) {
        return getUrlPrefix() + getPageNo() + "/" + getUrlSuffix((descending ? "!" : "") + sortString);
    }

    /**
     * getFacettedUrl.
     *
     * @param facetString active facet filter string to embed in the URL
     * @return the search URL with the given facet filter string applied
     */
    public String getFacettedUrl(String facetString) {
        Path path = Paths.get(getBaseUrl());
        path = path.resolve(getActiveContext());
        path = path.resolve(getQueryString());
        path = path.resolve(Integer.toString(getPageNo()));
        path = path.resolve(getSortStringEncoded());
        path = path.resolve(facetString);
        return path.toString();
    }

    /**
     * removeFacet.
     *
     * @param facet facet value string to remove from the active facet string
     * @return the updated facet string with the given facet removed, or "-" if it becomes empty
     */
    public String removeFacet(String facet) {
        final String currentFacetString = getSearchBean().getFacets().getActiveFacetString();
        String separator = ";;";
        try {
            separator = URLEncoder.encode(separator, "utf-8");
        } catch (UnsupportedEncodingException e) {
            logger.error(e.toString(), e);
        }
        String facetString = Stream.of(currentFacetString.split(separator)).filter(s -> !s.equalsIgnoreCase(facet)).collect(Collectors.joining(";;"));
        if (StringUtils.isBlank(facetString)) {
            facetString = "-";
        }
        return facetString;
    }

    /**
     * getCurrentPagePath.
     *
     * @return the current viewer page path including application name and prettified page path, or an empty string if not available
     */
    public String getCurrentPagePath() {
        Optional<ViewerPath> viewerPath = ViewHistory.getCurrentView(BeanUtils.getRequest());
        if (!viewerPath.isPresent()) {
            return "";
        }

        ViewerPath path = viewerPath.get();
        if (path != null) {
            return path.getApplicationName() + path.getPrettifiedPagePath();
        }

        return "";
    }

    /** {@inheritDoc} */
    @Override
    public boolean isSearchInDcFlag() {
        return getSearchBean().isSearchInDcFlag();
    }

    @Override
    public boolean isSearchInFacetFieldFlag(String fieldName) {
        return getSearchBean().isSearchInFacetFieldFlag(fieldName);
    }

    @Override
    public boolean isQuickFiltersOrigin() {
        return getSearchBean().isQuickFiltersOrigin();
    }

    @Override
    public void setQuickFiltersOrigin(boolean quickFiltersOrigin) {
        getSearchBean().setQuickFiltersOrigin(quickFiltersOrigin);
    }

    @Override
    public List<QuickFilterField> getQuickFilterFields() {
        return getSearchBean().getQuickFilterFields();
    }

    @Override
    public String getQuickFilterTemplateName() {
        return getSearchBean().getQuickFilterTemplateName();
    }

    @Override
    public String getQuickFilterDateFrom() {
        return getSearchBean().getQuickFilterDateFrom();
    }

    @Override
    public void setQuickFilterDateFrom(String quickFilterDateFrom) {
        getSearchBean().setQuickFilterDateFrom(quickFilterDateFrom);
    }

    @Override
    public String getQuickFilterDateTo() {
        return getSearchBean().getQuickFilterDateTo();
    }

    @Override
    public void setQuickFilterDateTo(String quickFilterDateTo) {
        getSearchBean().setQuickFilterDateTo(quickFilterDateTo);
    }

    @Override
    public Map<String, String> getQuickFilterValues() {
        return getSearchBean().getQuickFilterValues();
    }

    /* (non-Javadoc)
     * @see io.goobi.viewer.model.search.SearchInterface#getFacets()
     */
    /** {@inheritDoc} */
    @Override
    public SearchFacets getFacets() {
        return getSearchBean().getFacets();
    }

    /** {@inheritDoc} */
    @Override
    public List<String> autocomplete(String suggestion) throws IndexUnreachableException {
        return getSearchBean().autocomplete(suggestion);
    }

    /** {@inheritDoc} */
    @Override
    public String getSearchString() {
        return getSearchBean().getSearchString();
    }

    /**
     * {@inheritDoc}
     *
     * @should return the query of the search bean
     */
    @Override
    public String getSearchStringInternal() {
        return getSearchBean().getSearchStringInternal();
    }

    /** {@inheritDoc} */
    @Override
    public List<SearchFilter> getSearchFilters() {
        return getSearchBean().getSearchFilters();
    }

    /** {@inheritDoc} */
    @Override
    public String getCurrentSearchFilterString() {
        return getSearchBean().getCurrentSearchFilterString();
    }

    /** {@inheritDoc} */
    @Override
    public void setCurrentSearchFilterString(String filter) {
        getSearchBean().setCurrentSearchFilterString(filter);
    }

    /** {@inheritDoc} */
    @Override
    public int getActiveSearchType() {
        return getSearchBean().getActiveSearchType();
    }

    /** {@inheritDoc} */
    @Override
    public void setActiveSearchType(int type) {
        // getSearchBean() may return null; guard to avoid a NullPointerException (java:S2259)
        SearchBean searchBean = getSearchBean();
        if (searchBean != null) {
            searchBean.setActiveSearchType(type);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void setSearchString(String searchString) {
        getSearchBean().setSearchString(searchString);
    }

    /** {@inheritDoc} */
    @Override
    public boolean isSearchPerformed() {
        return getSearchBean().isSearchPerformed();
    }

    /** {@inheritDoc} */
    @Override
    public long getHitsCount() {
        return getSearchBean().getHitsCount();
    }

    /** {@inheritDoc} */
    @Override
    public String getCurrentSearchUrlRoot() {
        if (getBaseUrl().endsWith("/")) {
            return getBaseUrl().substring(0, getBaseUrl().length() - 1);
        }

        return getBaseUrl();
    }

    /** {@inheritDoc} */
    @Override
    public int getLastPage() {
        return getSearchBean().getLastPage();
    }

    /** {@inheritDoc} */
    @Override
    public boolean isExplicitSearchPerformed() {
        // getExactSearchString() may return null; guard before replace() to avoid a NullPointerException (java:S2259)
        String exactSearchString = getExactSearchString();
        return exactSearchString != null && StringUtils.isNotBlank(exactSearchString.replace("-", ""));
    }

    @Override
    public boolean hasGeoLocationHits() {
        return getSearchBean().hasGeoLocationHits();
    }

    @Override
    public GeoMap getHitsMap() {
        return getSearchBean().getHitsMap();
    }

}