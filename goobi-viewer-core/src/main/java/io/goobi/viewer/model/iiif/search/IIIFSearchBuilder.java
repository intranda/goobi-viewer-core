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
package io.goobi.viewer.model.iiif.search;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.jdom2.JDOMException;

import de.intranda.api.annotation.wa.Motivation;
import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import de.intranda.api.iiif.search.AutoSuggestResult;
import de.intranda.api.iiif.search.SearchHit;
import de.intranda.api.iiif.search.SearchResult;
import de.intranda.api.iiif.search.SearchResultLayer;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.ApiPath;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.model.alto.AltoHtmlBuilder.AnnotationStyle;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.iiif.presentation.v2.builder.OpenAnnotationBuilder;
import io.goobi.viewer.model.iiif.search.model.AnnotationResultList;
import io.goobi.viewer.model.iiif.search.model.SearchTermList;
import io.goobi.viewer.model.iiif.search.parser.AbstractSearchParser;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.PagePermissions;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Creates a IIIF Search API v1.0 response as {@link de.intranda.api.iiif.search.SearchResult}.
 *
 * @author Florian Alpers
 */
public class IIIFSearchBuilder {

    /** Value of the <code>scope</code> parameter restricting the fulltext search to handwritten annotation blocks. */
    public static final String SCOPE_ANNOTATIONS = "annotations";

    private static final String MOTIVATION_NON_PAINTING = "non-painting";

    private static final Logger logger = LogManager.getLogger(IIIFSearchBuilder.class);

    private static final List<String> FULLTEXTFIELDLIST =
            Arrays.asList(SolrConstants.FILENAME_ALTO, SolrConstants.FILENAME_FULLTEXT, SolrConstants.ORDER);

    private static final String SOLR_SPECIAL_CHARS = "+-&|!(){}[]^\"~:\\/?";

    private final String query;
    private final String pi;
    private final SearchResultConverter converter;
    private List<String> motivation = new ArrayList<>();
    private String user = null;
    private String date = null;
    private String min = null;
    private String scope = null;
    private int page = 1;
    private int hitsPerPage = 20;
    private final AbstractApiUrlManager urls;
    private final HttpServletRequest request;
    /** Lister for comments; {@link SolrAnnotationLister#publishedOnly()} is applied on every access. */
    private SolrAnnotationLister<Comment> commentLister = SolrAnnotationLister.comments().publishedOnly();

    /**
     * Initializes the builder with all required parameters.
     *
     * @param urls the API URL manager for constructing resource URIs
     * @param query the query string
     * @param pi the pi of the manifest to search
     * @param request the current HTTP servlet request
     */
    public IIIFSearchBuilder(AbstractApiUrlManager urls, final String query, String pi, HttpServletRequest request) {
        this.query = query != null ? query.replace("+", " ") : query;
        this.pi = pi;
        this.urls = urls;
        this.converter = new SearchResultConverter(urls, pi, 0);
        this.request = request;
    }

    /**
     * Getter for the field <code>query</code>.
     *
     * @return the search query string
     */
    public String getQuery() {
        return query;
    }

    /**
     * Getter for the field <code>pi</code>.
     *
     * @return the persistent identifier of the record to search within
     */
    public String getPi() {
        return pi;
    }

    /**
     * Setter for the field <code>motivation</code>.
     *
     * @param motivation space- or plus-separated list of IIIF motivation values to filter search results
     * @return this IIIFSearchBuilder instance for method chaining
     */
    public IIIFSearchBuilder setMotivation(final String motivation) {
        if (StringUtils.isNotBlank(motivation)) {
            this.motivation = Arrays.asList(StringUtils.split(motivation.replace("+", " "), " "));
        }
        return this;
    }

    /**
     * Getter for the field <code>motivation</code>.
     *
     * @return the list of IIIF motivation values used to filter search results
     */
    public List<String> getMotivation() {
        return motivation;
    }

    public String getMotivationAsString() {
        if (this.motivation.isEmpty()) {
            return "";
        }
        return StringUtils.join(this.motivation, "+");
    }

    /**
     * Setter for the field <code>user</code>.
     *
     * @param user the user filter value; currently ignored and recorded as an ignored parameter
     * @return this IIIFSearchBuilder instance for method chaining
     */
    public IIIFSearchBuilder setUser(String user) {
        this.user = user;
        return this;
    }

    /**
     * Getter for the field <code>user</code>.
     *
     * @return the user filter value; currently recorded but not applied to search results
     */
    public String getUser() {
        return user;
    }

    /**
     * Setter for the field <code>date</code>.
     *
     * @param date the date filter value; currently ignored and recorded as an ignored parameter
     * @return this IIIFSearchBuilder instance for method chaining
     */
    public IIIFSearchBuilder setDate(String date) {
        this.date = date;
        return this;
    }

    /**
     * Getter for the field <code>date</code>.
     *
     * @return the date filter value; currently recorded but not applied to search results
     */
    public String getDate() {
        return date;
    }

    /**
     * Getter for the field <code>min</code>.
     *
     * @return the minimum relevance threshold filter value; currently recorded but not applied to search results
     */
    public String getMin() {
        return min;
    }

    /**
     * Setter for the field <code>min</code>.
     *
     * @param min the minimum relevance threshold filter; currently ignored and recorded as an ignored parameter
     * @return this IIIFSearchBuilder instance for method chaining
     */
    public IIIFSearchBuilder setMin(String min) {
        this.min = min;
        return this;
    }

    /**
     * Getter for the field <code>scope</code>.
     *
     * @return the search scope; {@link #SCOPE_ANNOTATIONS} restricts the search to handwritten annotations, null searches everything
     */
    public String getScope() {
        return scope;
    }

    /**
     * Setter for the field <code>scope</code>.
     *
     * @param scope {@link #SCOPE_ANNOTATIONS} to search only the fulltext of handwritten annotation blocks; other values are ignored
     * @return this IIIFSearchBuilder instance for method chaining
     */
    public IIIFSearchBuilder setScope(String scope) {
        this.scope = scope;
        return this;
    }

    /**
     * @return true if the search is restricted to handwritten annotation blocks; false otherwise
     */
    boolean isAnnotationScope() {
        return SCOPE_ANNOTATIONS.equals(scope);
    }

    /**
     * Setter for the field <code>page</code>.
     *
     * @param page the 1-based result page number; ignored if null
     * @return this IIIFSearchBuilder instance for method chaining
     */
    public IIIFSearchBuilder setPage(Integer page) {
        if (page != null) {
            this.page = page;
        }
        return this;
    }

    /**
     * Getter for the field <code>page</code>.
     *
     * @return the 1-based result page number
     */
    public int getPage() {
        return page;
    }

    /**
     * Getter for the field <code>hitsPerPage</code>.
     *
     * @return the maximum number of hits returned per result page
     */
    public int getHitsPerPage() {
        return hitsPerPage;
    }

    /**
     * Setter for the field <code>hitsPerPage</code>.
     *
     * @param hitsPerPage the maximum number of hits to return per result page
     * @return this IIIFSearchBuilder instance for method chaining
     */
    public IIIFSearchBuilder setHitsPerPage(int hitsPerPage) {
        this.hitsPerPage = hitsPerPage;
        return this;
    }

    /**
     * @return a list of all passed parameters that are ignored
     */
    private List<String> getIgnoredParameterList() {
        List<String> ignored = new ArrayList<>();
        if (StringUtils.isNotBlank(getUser())) {
            ignored.add("user");
        }
        if (StringUtils.isNotBlank(getDate())) {
            ignored.add("date");
        }
        if (StringUtils.isNotBlank(getMin())) {
            ignored.add("min");
        }
        if (StringUtils.isNotBlank(getScope()) && !isAnnotationScope()) {
            ignored.add("scope");
        }
        return ignored;
    }

    /**
     * Creates a {@link de.intranda.api.iiif.search.SearchResult} containing annotations matching {@link #getQuery()} within {@link #getPi()}. The
     * answer may contain more than {@link #getHitsPerPage()} hits if more than one motivation is searched, but no more than {@link #getHitsPerPage()}
     * hits per motivation.
     *
     * @return the search result
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should not return hits outside annotation blocks in annotation scope
     * @should not find metadata through query syntax in the words
     */
    public SearchResult build() throws PresentationException, IndexUnreachableException {

        AnnotationResultList resultList = new AnnotationResultList();

        long mostHits = 0;
        long total = 0;
        if (StringUtils.isNotBlank(query)) {
            if ((motivation.isEmpty() || motivation.contains(Motivation.PAINTING)) && isFulltextAccessGranted()) {
                AnnotationResultList fulltextAnnotations = searchFulltext(query, pi, getFirstHitIndex(getPage()), getHitsPerPage());
                resultList.add(fulltextAnnotations);
                mostHits = Math.max(mostHits, fulltextAnnotations.getNumHits());
                total += fulltextAnnotations.getNumHits();
            }
            // The annotation scope is about the ALTO text of handwritten annotations only, so no UGC, metadata or comment hits
            boolean searchNonPainting =
                    !isAnnotationScope() && (motivation.isEmpty() || motivation.contains(MOTIVATION_NON_PAINTING)
                            || motivation.contains(Motivation.DESCRIBING));
            if (searchNonPainting) {
                AnnotationResultList annotations = searchAnnotations(query, pi, getFirstHitIndex(getPage()), getHitsPerPage(), request);
                resultList.add(annotations);
                mostHits = Math.max(mostHits, annotations.getNumHits());
                total += annotations.getNumHits();

            }
            if (searchNonPainting) {
                AnnotationResultList metadata = searchMetadata(query, pi, getFirstHitIndex(getPage()), getHitsPerPage());
                resultList.add(metadata);
                mostHits = Math.max(mostHits, metadata.getNumHits());
                total += metadata.getNumHits();

            }
            if (searchNonPainting) {
                AnnotationResultList annotations = searchComments(query, pi, getFirstHitIndex(getPage()), getHitsPerPage());
                resultList.add(annotations);
                mostHits = Math.max(mostHits, annotations.getNumHits());
                total += annotations.getNumHits();
            }
        }

        int lastPageNo = 1 + (int) mostHits / getHitsPerPage();

        SearchResult searchResult = new SearchResult(getURI(getPage()));
        searchResult.setResources(resultList.getAnnotations());
        searchResult.setHits(resultList.getHits());
        searchResult.setStartIndex(getFirstHitIndex(getPage()));

        if (getPage() > 1) {
            searchResult.setPrev(getURI(getPage() - 1));
        }
        if (getPage() < lastPageNo) {
            searchResult.setNext(getURI(getPage() + 1));
        }
        SearchResultLayer layer = new SearchResultLayer();
        layer.setTotal(total);
        layer.setIgnored(getIgnoredParameterList());
        layer.setFirst(getURI(1));
        layer.setLast(getURI(lastPageNo));
        searchResult.setWithin(layer);

        return searchResult;
    }

    /**
     * Creates a {@link de.intranda.api.iiif.search.AutoSuggestResult} containing searchTerms matching {@link #getQuery()} within {@link #getPi()}.
     *
     * @return The searchTerm list
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should treat query syntax in the words of annotation suggestions as values
     */
    public AutoSuggestResult buildAutoSuggest() throws PresentationException, IndexUnreachableException {

        SearchTermList terms = new SearchTermList();
        if (StringUtils.isNotBlank(query)) {
            if (motivation.isEmpty() || motivation.contains(MOTIVATION_NON_PAINTING) || motivation.contains("describing")) {
                terms.addAll(autoSuggestAnnotations(query, getPi(), request));
            }
            if (motivation.isEmpty() || motivation.contains(MOTIVATION_NON_PAINTING) || motivation.contains("describing")) {
                terms.addAll(autoSuggestMetadata(query, getPi()));
            }
            if (motivation.isEmpty() || motivation.contains(MOTIVATION_NON_PAINTING) || motivation.contains("commenting")) {
                terms.addAll(autoSuggestComments(query, getPi()));
            }
        }

        AutoSuggestResult result = new AutoSuggestResult(converter.getPresentationBuilder().getAutoSuggestURI(getPi(), getQuery(), getMotivation()));
        result.setIgnored(getIgnoredParameterList());
        result.setTerms(terms);
        return result;
    }

    private AnnotationResultList searchComments(String query, String pi, int firstHitIndex, int hitsPerPage) {

        AnnotationResultList results = new AnnotationResultList();
        String queryRegex = AbstractSearchParser.getQueryRegex(query);

        List<Comment> comments = commentLister.publishedOnly()
                .getAnnotationsForWork(pi)
                .stream()
                .filter(c -> c.getContentString().matches(AbstractSearchParser.getContainedWordRegex(queryRegex)))
                .toList();
        if (firstHitIndex < comments.size()) {
            comments = comments.subList(firstHitIndex, Math.min(firstHitIndex + hitsPerPage, comments.size()));
            for (Comment comment : comments) {
                results.add(converter.convertCommentToHit(queryRegex, pi, comment));
            }
        }
        return results;
    }

    /**
     *
     * @param query search query string
     * @param pi Record identifier
     * @return {@link SearchTermList}
     */
    private SearchTermList autoSuggestComments(String query, String pi) {

        SearchTermList terms = new SearchTermList();
        String queryRegex = AbstractSearchParser.getAutoSuggestRegex(query);

        List<Comment> comments = commentLister.publishedOnly()
                .getAnnotationsForWork(pi)
                .stream()
                .filter(c -> c.getContentString().matches(AbstractSearchParser.getContainedWordRegex(Pattern.quote(queryRegex))))
                .toList();
        for (Comment comment : comments) {
            terms.addAll(converter.getSearchTerms(queryRegex, comment.getContentString(), getMotivation()));
        }
        return terms;
    }

    /**
     *
     * @param query search query string
     * @param pi Record identifier
     * @param firstHitIndex zero-based index of the first result to return
     * @param hitsPerPage maximum number of results to return
     * @return {@link AnnotationResultList}
     */
    private AnnotationResultList searchMetadata(String query, String pi, int firstHitIndex, int hitsPerPage) {

        AnnotationResultList results = new AnnotationResultList();
        List<String> searchFields = getSearchFields();
        List<String> displayFields = DataManager.getInstance().getConfiguration().getIIIFMetadataFields();

        if (searchFields.isEmpty()) {
            return results;
        }

        StringBuilder queryBuilder = new StringBuilder();
        queryBuilder.append(" +").append(QueryInput.term(SolrConstants.PI_TOPSTRUCT, pi));
        queryBuilder.append(" +DOCTYPE:DOCSTRCT");
        queryBuilder.append(" +( ");
        for (String field : searchFields) {
            if (StringUtils.isNotBlank(field)) {
                queryBuilder.append(wordsClause(field, query, "")).append(" ");
            }
        }
        queryBuilder.append(")");

        try {
            SolrDocumentList docList = IndexAccess.filtered(request)
                    .search(queryBuilder.toString(), IndexAccess.MAX_HITS, getDocStructSortFields(),
                            converter.getPresentationBuilder().getSolrFieldList());
            long hitIndex = 0;
            for (SolrDocument doc : docList) {
                Map<String, List<String>> fieldNames = SolrTools.getFieldValueMap(doc);
                for (String fieldName : fieldNames.keySet()) {
                    if (fieldNameMatches(fieldName, displayFields)) {
                        hitIndex++;
                        String fieldValue = fieldNames.get(fieldName).stream().collect(Collectors.joining(" "));
                        String containesWordRegex = AbstractSearchParser.getContainedWordRegex(AbstractSearchParser.getQueryRegex(query));
                        if (fieldValue.matches(containesWordRegex) && hitIndex >= firstHitIndex && hitIndex < firstHitIndex + hitsPerPage) {
                            SearchHit hit = converter.convertMetadataToHit(AbstractSearchParser.getQueryRegex(query), fieldName, doc);
                            results.add(hit);
                        }
                    }
                }
            }
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error(e.toString(), e);
        }
        return results;
    }

    /**
     *
     * @param query search query string
     * @param pi Record identifier
     * @return SearchTermList
     */
    private SearchTermList autoSuggestMetadata(String query, String pi) {

        SearchTermList terms = new SearchTermList();
        List<String> searchFields = getSearchFields();
        List<String> displayFields = DataManager.getInstance().getConfiguration().getIIIFMetadataFields();

        if (searchFields.isEmpty()) {
            return terms;
        }

        StringBuilder queryBuilder = new StringBuilder();
        queryBuilder.append(" +").append(QueryInput.term(SolrConstants.PI_TOPSTRUCT, pi));
        queryBuilder.append(" +DOCTYPE:DOCSTRCT");
        queryBuilder.append(" +( ");
        for (String field : searchFields) {
            if (StringUtils.isNotBlank(field)) {
                queryBuilder.append(wordsClause(field, query, "*")).append(" ");
            }
        }
        queryBuilder.append(")");

        try {
            SolrDocumentList docList = IndexAccess.filtered(request)
                    .search(queryBuilder.toString(), IndexAccess.MAX_HITS, getDocStructSortFields(),
                            converter.getPresentationBuilder().getSolrFieldList());
            String escapedQuery = Pattern.quote(query);
            for (SolrDocument doc : docList) {
                Map<String, List<String>> fieldNames = SolrTools.getFieldValueMap(doc);
                for (String fieldName : fieldNames.keySet()) {
                    if (fieldNameMatches(fieldName, displayFields)) {
                        String fieldValue = fieldNames.get(fieldName).stream().collect(Collectors.joining(" "));
                        if (fieldValue.matches(AbstractSearchParser.getContainedWordRegex(AbstractSearchParser.getAutoSuggestRegex(escapedQuery)))) {
                            terms.addAll(
                                    converter.getSearchTerms(AbstractSearchParser.getAutoSuggestRegex(escapedQuery), fieldValue, getMotivation()));
                        }
                    }
                }
            }
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error(e.toString(), e);
        }
        return terms;
    }

    /**
     * @param query Solr query
     * @param pi Record identifier
     * @param firstHitIndex zero-based index of the first result to return
     * @param hitsPerPage maximum number of results to return
     * @param request {@link HttpServletRequest}
     * @return {@link AnnotationResultList}
     */
    AnnotationResultList searchAnnotations(String query, String pi, int firstHitIndex, int hitsPerPage, HttpServletRequest request) {

        AnnotationResultList results = new AnnotationResultList();
        List<String> searchTerms = splitSearchTerms(query);
        if (searchTerms.isEmpty()) {
            return results;
        }
        try {
            List<SolrDocument> docList = new OpenAnnotationBuilder(urls).getAnnotationDocuments(
                    getAnnotationSearchQuery(pi, escapeSearchTerms(searchTerms, false)), request);
            if (firstHitIndex < docList.size()) {
                List<SolrDocument> filteredDocList = docList.subList(firstHitIndex, Math.min(firstHitIndex + hitsPerPage, docList.size()));
                for (SolrDocument doc : filteredDocList) {
                    SearchHit hit = converter.convertAnnotationToHit(searchTerms, doc);
                    if (StringUtils.isNotBlank(hit.getMatch())) {
                        results.add(hit);
                    }

                }
            }
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error(e.toString(), e);
        }
        return results;
    }

    /**
     * 
     * @param query Solr query
     * @param pi Record identifier
     * @param request {@link HttpServletRequest}
     * @return {@link SearchTermList}
     */
    SearchTermList autoSuggestAnnotations(String query, String pi, HttpServletRequest request) {

        SearchTermList terms = new SearchTermList();
        List<String> searchTerms = splitSearchTerms(query);
        if (searchTerms.isEmpty()) {
            return terms;
        }
        try {
            List<SolrDocument> docList = new OpenAnnotationBuilder(urls).getAnnotationDocuments(
                    getAnnotationSearchQuery(pi, escapeSearchTerms(searchTerms, true)), request);
            for (SolrDocument doc : docList) {
                terms.addAll(converter.getSearchTerms(AbstractSearchParser.getAutoSuggestRegex(query), doc,
                        List.of(SolrConstants.UGCTERMS, SolrConstants.ANNOTATION_TEXT), getMotivation()));
            }
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error(e.toString(), e);
        }
        return terms;
    }

    /**
     * Query for the published, non-comment ANNOTATION documents of a record containing the given (already escaped) terms.
     *
     * @param pi Record identifier
     * @param escapedTerms search terms, escaped for use inside a Solr query
     * @return Solr query
     */
    static String getAnnotationSearchQuery(String pi, String escapedTerms) {
        return "+" + SolrConstants.PI_TOPSTRUCT + ":\"" + pi.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                // all annotations except comments; comments are found by searchComments
                + " " + SolrAnnotationLister.displayAnnotationsQuery()
                + " +" + SolrConstants.ANNOTATION_STATUS + ":" + AnnotationIndexFields.STATUS_PUBLISHED
                + " +" + SolrConstants.ANNOTATION_TEXT + ":(" + escapedTerms + ")";
    }

    /**
     * 
     * @param query User input
     * @return Whitespace separated terms of the query
     */
    static List<String> splitSearchTerms(String query) {
        if (StringUtils.isBlank(query)) {
            return Collections.emptyList();
        }
        // braces have no meaning in the annotation text, but SolrTools.cleanUpQuery would resolve even escaped ones
        // control characters (esp. NUL) would collide with the placeholders of SolrTools.cleanUpQuery; unicode spaces count as separators for Lucene
        String cleaned = query.replaceAll("[{}\\p{Cntrl}\\p{Z}]", " ").trim();
        if (cleaned.isEmpty()) {
            return Collections.emptyList();
        }
        return Arrays.asList(cleaned.split("\\s+"));
    }

    /**
     * Escapes user input so that it cannot alter the structure of the surrounding Solr query. The truncation wildcard '*' is kept, '?' is escaped
     * because the hit regex does not know it, the operator words AND, OR and NOT are quoted.
     *
     * @param terms Search terms
     * @param truncateLast If true, a '*' is appended to the last term
     * @return Terms joined by blanks
     */
    static String escapeSearchTerms(List<String> terms, boolean truncateLast) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < terms.size(); i++) {
            String term = terms.get(i);
            boolean truncate = truncateLast && i == terms.size() - 1 && !term.endsWith("*");
            if (i > 0) {
                sb.append(' ');
            }
            if ("AND".equals(term) || "OR".equals(term) || "NOT".equals(term)) {
                sb.append('"').append(term).append('"');
                continue;
            }
            for (char c : term.toCharArray()) {
                if (c != '*' && SOLR_SPECIAL_CHARS.indexOf(c) >= 0) {
                    sb.append('\\');
                }
                sb.append(c);
            }
            if (truncate) {
                sb.append('*');
            }
        }
        return sb.toString();
    }

    /**
     * Checks whether the current request is allowed to view the fulltext of the searched record. Fulltext search hits expose OCR content, so the
     * search-within endpoint must honour the same VIEW_FULLTEXT privilege as the per-page text endpoint. Errors are treated as denied. This is
     * only the record-level gate; {@link #searchFulltext(String, String, int, int)} additionally checks each hit page.
     *
     * @return true if VIEW_FULLTEXT is granted for {@link #pi}, false otherwise
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private boolean isFulltextAccessGranted() throws IndexUnreachableException {
        try {
            return AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(pi, null, IPrivilegeHolder.PRIV_VIEW_FULLTEXT, request)
                    .isGranted();
        } catch (RecordNotFoundException e) {
            return false;
        } catch (DAOException e) {
            logger.error("Error checking fulltext access permission for {}", pi, e);
            return false;
        }
    }

    /**
     *
     * @param query Solr query
     * @param pi Record identifier
     * @param firstIndex Result offset
     * @param numHits Number of results to return
     * @return {@link AnnotationResultList}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private AnnotationResultList searchFulltext(String query, String pi, int firstIndex, int numHits)
            throws PresentationException, IndexUnreachableException {

        AnnotationResultList results = new AnnotationResultList();

        // Hits in blocks tagged with a configured annotation LABEL are marked as such; in annotation scope, only those blocks are searched
        Map<String, AnnotationStyle> annotationStyles = DataManager.getInstance().getConfiguration().getAltoLayoutAnnotationTags();
        if (isAnnotationScope() && annotationStyles.isEmpty()) {
            return results;
        }
        converter.setAnnotationStyles(annotationStyles);

        //replace search wildcards with word character regex and replace whitespaces with '|' to facilitate OR search
        String queryRegex = AbstractSearchParser.getQueryRegex(query);

        StringBuilder queryBuilder = new StringBuilder();
        queryBuilder.append(" +").append(QueryInput.term(SolrConstants.PI_TOPSTRUCT, pi));
        queryBuilder.append(" +DOCTYPE:PAGE");
        queryBuilder.append(" +FULLTEXTAVAILABLE:true");
        queryBuilder.append(" +").append(wordsClause(SolrConstants.FULLTEXT, query, ""));

        SolrDocumentList docList = IndexAccess.filtered(request)
                .search(queryBuilder.toString(), IndexAccess.MAX_HITS, getPageSortFields(), FULLTEXTFIELDLIST);
        if (docList.isEmpty()) {
            return results;
        }
        // Pages can be more restricted than the record, so check each hit page (unknown pages and lookup errors are denied)
        PagePermissions pagePermissions = AccessConditionUtils.fetchPagePermissions(pi, request);
        for (SolrDocument doc : docList) {
            Integer pageNo = SolrTools.getAsInt(doc.getFieldValue(SolrConstants.ORDER));
            if (pageNo == null || !pagePermissions.isFulltextGranted(pageNo)) {
                continue;
            }
            Path altoFile = getPath(pi, SolrTools.getSingleFieldStringValue(doc, SolrConstants.FILENAME_ALTO));
            Path fulltextFile = getPath(pi, SolrTools.getSingleFieldStringValue(doc, SolrConstants.FILENAME_FULLTEXT));
            converter.setPageNo(pageNo);
            try {
                if (altoFile != null && Files.exists(altoFile)) {
                    results.add(converter.getAnnotationsFromAlto(altoFile, queryRegex, isAnnotationScope()));
                } else if (!isAnnotationScope() && fulltextFile != null && Files.exists(fulltextFile)) {
                    // Plain text has no blocks, so it cannot be searched in annotation scope
                    String text = new String(Files.readAllBytes(fulltextFile), StandardCharsets.UTF_8.name());
                    results.add(converter.getAnnotationsFromFulltext(text, pi, pageNo, queryRegex, results.getNumHits(), firstIndex, numHits));
                }
            } catch (IOException | JDOMException e) {
                logger.error("Error reading {}", fulltextFile, e);
            }
        }
        return results;
    }

    /**
     * Test if the given fieldName is included in the configuredFields or matches any of the contained wildcard fieldNames.
     *
     * @param fieldName the Solr field name to test
     * @param configuredFields list of configured field names, may contain wildcards
     * @return true if the field name matches any entry in the configured fields list (exactly or via wildcard pattern), false otherwise
     */
    private static boolean fieldNameMatches(String fieldName, List<String> configuredFields) {
        for (String configuredField : configuredFields) {
            if (configuredField.contains("*") && !fieldName.endsWith("_UNTOKENIZED")) {
                String fieldRegex = AbstractSearchParser.getQueryRegex(configuredField);
                if (fieldName.matches(fieldRegex)) {
                    return true;
                }
            } else if (fieldName.equalsIgnoreCase(configuredField)) {
                return true;
            }
        }
        return false;
    }

    private static List<StringPair> getPageSortFields() {
        StringPair sortField = new StringPair(SolrConstants.ORDER, "asc");
        return Collections.singletonList(sortField);
    }

    private static List<StringPair> getDocStructSortFields() {
        StringPair sortField1 = new StringPair(SolrConstants.THUMBPAGENO, "asc");
        StringPair sortField2 = new StringPair(SolrConstants.ISANCHOR, "asc");
        StringPair sortField3 = new StringPair(SolrConstants.ISWORK, "asc");
        List<StringPair> pairs = new ArrayList<>();
        pairs.add(sortField1);
        pairs.add(sortField2);
        pairs.add(sortField3);
        return pairs;
    }

    /**
     * Returns a clause that matches the words of the given query in the given field.
     *
     * <p>Each word is escaped, so that it is matched as a value; only the wildcard {@code *} keeps its meaning.
     *
     * @param field Solr field name
     * @param query words separated by whitespace
     * @param wordSuffix text appended to every escaped word, e.g. a wildcard
     * @return field:(word1 word2 ...)
     * @should escape query syntax except wildcards
     */
    static String wordsClause(String field, String query, String wordSuffix) {
        StringJoiner words = new StringJoiner(" ", field + ":(", ")");
        for (String word : query.trim().split("\\s+")) {
            if (!word.isEmpty()) {
                words.add(ClientUtils.escapeQueryChars(word).replace("\\*", "*") + wordSuffix);
            }
        }
        return words.toString();
    }

    private static List<String> getSearchFields() {
        List<String> configuredFields = DataManager.getInstance().getConfiguration().getIIIFMetadataFields();
        if (configuredFields.stream().anyMatch(field -> field.contains("*"))) {
            configuredFields = configuredFields.stream().filter(field -> !field.contains("*")).collect(Collectors.toList());
            configuredFields.add(SolrConstants.DEFAULT);
        }
        return configuredFields;
    }

    private int getFirstHitIndex(int pageNo) {
        return (pageNo - 1) * getHitsPerPage();
    }

    /**
     *
     * @param pi Record identifier
     * @param relativeFilePath File path relative to the data repositories root
     * @return Absolute path to the file
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private static Path getPath(String pi, String relativeFilePath) throws PresentationException, IndexUnreachableException {
        if (StringUtils.isBlank(relativeFilePath)) {
            return null;
        }

        return DataFileTools.getDataFilePath(pi, relativeFilePath);
    }

    /**
     * @param page result page number for pagination
     * @return {@link URI}
     */
    private URI getURI(Integer page) {
        ApiPath path = urls.path(ApiUrls.RECORDS_RECORD, ApiUrls.RECORDS_MANIFEST_SEARCH).params(this.pi);
        if (StringUtils.isNotBlank(getQuery())) {
            path = path.query("q", getQuery());
        }
        if (StringUtils.isNotBlank(getMotivationAsString())) {
            path = path.query("motivation", getMotivationAsString());
        }
        if (StringUtils.isNotBlank(getDate())) {
            path = path.query("date", getDate());
        }
        if (StringUtils.isNotBlank(getUser())) {
            path = path.query("user", getUser());
        }
        if (StringUtils.isNotBlank(getScope())) {
            path = path.query("scope", getScope());
        }
        if (page != null) {
            path = path.query("page", page);
        }
        return URI.create(path.build());
    }

    /**
     * Use the given lister for comments (for tests). Only published comments are read from it.
     *
     * @param commentLister the lister to use
     */
    void setCommentLister(SolrAnnotationLister<Comment> commentLister) {
        this.commentLister = commentLister;
    }
}
