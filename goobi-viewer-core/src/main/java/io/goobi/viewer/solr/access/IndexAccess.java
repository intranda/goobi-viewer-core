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
package io.goobi.viewer.solr.access;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrRequest.METHOD;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.SolrInputDocument;
import org.apache.solr.common.params.CommonParams;
import org.apache.solr.common.params.ExpandParams;
import org.apache.solr.common.params.GroupParams;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.Tag;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.SolrTools;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Routes index calls of the application through the access filter of the calling agent.
 *
 * <p>The query methods mirror those of {@link SolrSearchIndex} in name, parameters, return type and exceptions. The facade offers the query
 * methods of {@link SolrSearchIndex} even where the core has no caller, so that code outside the core can switch to it without losing methods.
 * Choose the entry point by what the call delivers:
 * <ul>
 * <li>{@link #filtered()} for everything that lists, counts, searches or otherwise delivers index content to a requesting agent. The access
 * condition of the current request (user, IP address, client application) for listing is added as a filter query; without a request, the
 * condition of an anonymous caller applies. {@link #filtered(HttpServletRequest, String...)} takes an explicit request and privileges.</li>
 * <li>{@link #anonymous()} for content that is delivered to an unknown audience regardless of the current request (e.g. sitemaps,
 * notifications).</li>
 * <li>{@link #unrestricted(UnrestrictedUse)} for calls that must see the whole index, with a mandatory reason: the access decision itself, the
 * lookup of a single record whose access is checked with a privilege other than listing, maintenance, administration, schema information and
 * campaign targets. Only unrestricted instances offer the maintenance and schema methods.</li>
 * </ul>
 *
 * <p>Superusers and localhost with full access get no filter query at all. Each entry call creates a lightweight instance that holds the filter
 * queries computed at creation; the search index itself is looked up on every call.
 *
 * <p>Filter queries reach only the documents a query returns. Queries that aggregate child documents to their top-level work therefore take the
 * access condition inside the join as well ({@link #aggregatedQuery(String, boolean)}), and expanded child documents are filtered by the access
 * condition through {@code expand.fq}, so that the join neither finds a work through a child document the agent may not list nor shows such a
 * child with it.
 */
public final class IndexAccess {

    /** Maximum number of rows for queries that return all hits; same as {@link SolrSearchIndex#MAX_HITS}. */
    public static final int MAX_HITS = SolrSearchIndex.MAX_HITS;

    /** Maximum number of expanded child hits per main hit; same as {@link SolrSearchIndex#MAX_HITS_EXPANDED}. */
    public static final int MAX_HITS_EXPANDED = SolrSearchIndex.MAX_HITS_EXPANDED;

    /** Local parameters that join the documents of a record to its top-level document. */
    public static final String AGGREGATION_QUERY_PREFIX = "{!join from=PI_TOPSTRUCT to=PI}";

    /** Field names a join accepts. */
    private static final String FIELD_NAME_REGEX = "[A-Za-z0-9_]+";

    /** Parameters besides q and fq that Solr parses as queries. */
    private static final List<String> QUERY_PARAMS = List.of("bq", "bf", "boost", ExpandParams.EXPAND_Q, ExpandParams.EXPAND_FQ);

    /** Parameters that carry a sort; the index access sends them only as {@code <field> <asc|desc>} lists. */
    private static final List<String> SORT_PARAMS = List.of(CommonParams.SORT, ExpandParams.EXPAND_SORT, GroupParams.GROUP_SORT);

    /**
     * Names of the parameters the application forwards besides query, filters, rows and field list; the index access rejects any other name, so
     * that a new parameter is only sent once its values are checked or known to be harmless.
     */
    private static final Set<String> FORWARDED_PARAM_NAMES = Set.of(CommonParams.FQ, "defType", "uf", "bq", "facet.prefix", "facet.limit",
            "json.facet", ExpandParams.EXPAND, ExpandParams.EXPAND_Q, ExpandParams.EXPAND_FIELD, ExpandParams.EXPAND_ROWS, ExpandParams.EXPAND_SORT,
            ExpandParams.EXPAND_FQ);

    /** Clause that matches no document. */
    private static final String MATCH_NOTHING = "(+*:* -*:*)";

    /**
     * Documents without access condition, e.g. metadata group documents in indexes built before the indexer gave them the condition of their
     * owner. Inside joins and for expanded children they count as listable, so that such indexes keep finding works through them; the works
     * themselves are still filtered by the access condition.
     */
    private static final String WITHOUT_ACCESS_CONDITION = "(+*:* -" + SolrConstants.ACCESSCONDITION + ":[* TO *])";

    /** Values Solr reads as true for boolean parameters. */
    private static final Set<String> SOLR_TRUE_VALUES = Set.of("true", "on", "yes");

    private final List<String> accessFilterQueries;
    private final UnrestrictedUse unrestrictedUse;

    private IndexAccess(List<String> accessFilterQueries, UnrestrictedUse unrestrictedUse) {
        this.accessFilterQueries = Collections.unmodifiableList(accessFilterQueries);
        this.unrestrictedUse = unrestrictedUse;
    }

    /**
     * Returns an instance filtered by the listing access condition of the current request; anonymous without a request.
     *
     * @return filtered instance
     */
    public static IndexAccess filtered() {
        return filtered(null);
    }

    /**
     * Returns an instance filtered by the listing access condition of the given request.
     *
     * @param request request of the calling agent; if null, the request of the current thread is used, and without one the anonymous condition
     * @return filtered instance
     * @should add access filter query to search
     * @should keep caller filter queries
     * @should add no filter query for superuser
     * @should add no filter query for localhost with full access
     * @should list ip restricted record for ip range request only
     * @should reject maintenance calls
     * @should pass access filter to every query method
     */
    public static IndexAccess filtered(HttpServletRequest request) {
        return filtered(request, IPrivilegeHolder.PRIV_LIST);
    }

    /**
     * Returns an instance filtered by the access conditions of the given request for all given privileges (one filter query per privilege).
     *
     * <p>The privileges are applied exactly as given: {@link IPrivilegeHolder#PRIV_LIST} is not added implicitly, so a caller that delivers
     * records which must also be listable passes it together with the other privileges.
     *
     * @param request request of the calling agent; if null, the request of the current thread is used, and without one the anonymous condition
     * @param privileges complete list of privileges to check; {@link IPrivilegeHolder#PRIV_LIST} if none are given
     * @return filtered instance
     */
    public static IndexAccess filtered(HttpServletRequest request, String... privileges) {
        String[] privs = privileges == null || privileges.length == 0 ? new String[] { IPrivilegeHolder.PRIV_LIST } : privileges;
        return new IndexAccess(AccessFilter.filterQueries(request, privs), null);
    }

    /**
     * Returns an instance filtered by the listing access condition of an anonymous caller, regardless of the current request.
     *
     * @return filtered instance
     * @should add anonymous filter query
     */
    public static IndexAccess anonymous() {
        String condition = AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST);
        return new IndexAccess(condition.isEmpty() ? Collections.emptyList() : List.of(condition), null);
    }

    /**
     * Returns an instance without access filter.
     *
     * @param use reason why the calls of the instance must see the whole index
     * @return unrestricted instance
     * @throws IllegalArgumentException if use is null
     * @should not add filter query
     * @should reject missing use
     */
    public static IndexAccess unrestricted(UnrestrictedUse use) {
        if (use == null) {
            throw new IllegalArgumentException("use may not be null");
        }
        return new IndexAccess(Collections.emptyList(), use);
    }

    /**
     * Returns the access conditions of this instance joined into one Solr query clause.
     *
     * <p>Callers use it as part of the key of result caches shared between requests, so that a result computed for one access condition is
     * never returned for another, and where they must place the condition themselves.
     *
     * @return access condition; empty if the instance is unrestricted or the caller has full access
     */
    public String accessFilterQuery() {
        return String.join("", accessFilterQueries);
    }

    /**
     * Returns the access condition for the documents inside a join and for expanded children: the condition of this instance, or no access
     * condition at all.
     *
     * @return condition clause with a leading space; empty if the instance has no access condition
     * @should accept documents without access condition
     * @should be empty for unrestricted instance
     */
    public String joinCondition() {
        if (accessFilterQueries.isEmpty()) {
            return "";
        }
        return " +((" + accessFilterQuery().trim() + ") OR " + WITHOUT_ACCESS_CONDITION + ")";
    }

    /**
     * Returns the query that finds the top-level works of all documents matching the given query and the access condition of this instance.
     *
     * <p>The access condition is placed inside the join, so that the join leads to a work only from child documents the agent may list; the works
     * themselves are filtered by the filter queries of this instance. The query must therefore be executed through an instance with the same
     * access condition. Callers that execute it also pass {@code SearchHelper.getAggregationScopeFilterQueries} as filter queries, which restrict
     * the works to the configured scope.
     *
     * @param rawQuery query for the documents to aggregate; every aggregation prefix it contains is removed, also one that only forms when
     *            another is removed. Other local parameters stay, because server-built date items carry a nested join
     * @param boostTopLevelDocstructs if true, the join is embedded as a nested query so that boost parameters apply to the works
     * @return aggregated query
     * @throws IllegalArgumentException if rawQuery is null
     * @should put access condition inside join
     * @should accept documents without access condition inside join
     * @should keep user query required if its terms analyse to nothing
     * @should find no works for query whose terms analyse to nothing
     * @should put access condition inside embedded join if boosting
     * @should escape quotation marks in embedded join
     * @should keep client text inside embedded join
     * @should remove existing join prefix
     * @should remove join prefixes nested into each other
     * @should add no condition for unrestricted instance
     */
    public String aggregatedQuery(String rawQuery, boolean boostTopLevelDocstructs) {
        if (rawQuery == null) {
            throw new IllegalArgumentException("rawQuery may not be null");
        }
        StringBuilder sbQuery = new StringBuilder(AGGREGATION_QUERY_PREFIX);
        String condition = joinCondition();
        if (StringUtils.isNotBlank(rawQuery)) {
            String query = withoutAggregationPrefix(rawQuery);
            if (condition.isEmpty()) {
                sbQuery.append("+(").append(query).append(')');
            } else {
                // The parser drops a group whose terms all analyse to nothing (e.g. only punctuation), which would leave the access condition
                // as the only clause and match every listable document; the alternative that matches nothing keeps the group in place
                sbQuery.append("+((").append(query).append(") ").append(MATCH_NOTHING).append(')');
            }
        }
        sbQuery.append(condition);
        if (boostTopLevelDocstructs) {
            return "+(" + embeddedQuery(sbQuery.toString()) + ")";
        }
        return sbQuery.toString();
    }

    /**
     * Returns a nested query that joins the documents matching the given query and the access condition of this instance to the documents
     * whose field {@code to} holds the value of their field {@code from}.
     *
     * <p>The access condition is placed on the inner side, so that the join leads to a document only from documents the agent may list. The joined
     * documents themselves are filtered by the filter queries of the instance that executes the query.
     *
     * @param from field of the inner documents
     * @param to field of the joined documents
     * @param innerQuery query for the inner documents
     * @return nested query ({@code _query_:"{!join from=... to=...}..."}) with quotation marks and backslashes of the inner side escaped
     * @throws IllegalArgumentException if a field name is not a plain identifier, or innerQuery is blank or carries local parameters, nested
     *             queries or comments
     * @should put access condition on inner side
     * @should add no condition for unrestricted instance
     * @should escape quotation marks and backslashes of inner side
     * @should reject field names that are not plain identifiers
     * @should reject inner query with local parameters
     */
    public String joinQuery(String from, String to, String innerQuery) {
        if (from == null || to == null || !from.matches(FIELD_NAME_REGEX) || !to.matches(FIELD_NAME_REGEX)) {
            throw new IllegalArgumentException("from and to must be plain field names");
        }
        if (StringUtils.isBlank(innerQuery)) {
            throw new IllegalArgumentException("innerQuery may not be blank");
        }
        // The access condition on the inner side holds only if the inner query cannot open a query of its own
        QueryInput.requireNoLocalParams(innerQuery);
        String inner = "+(" + innerQuery + ")" + joinCondition();
        return "_query_:\"{!join from=" + from + " to=" + to + "}" + escapeForNestedQuery(inner) + "\"";
    }

    /**
     * Escapes backslashes and quotation marks so that the given query can be placed inside a nested query string literal.
     *
     * @param query query to escape
     * @return escaped query; empty string if query is null
     * @should escape backslashes and quotation marks
     * @should return empty string if query null
     */
    public static String escapeForNestedQuery(String query) {
        if (query == null) {
            return "";
        }
        return query.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * Reverses {@link #escapeForNestedQuery(String)}: returns the content of a nested query string literal.
     *
     * @param escaped content of a nested query string literal, without the enclosing quotation marks
     * @return unescaped query
     * @throws IllegalArgumentException if a backslash is not followed by a backslash or a quotation mark
     * @should reverse escape for nested query
     * @should reject other escaped characters and a trailing backslash
     */
    public static String unescapeNestedQuery(String escaped) {
        StringBuilder sb = new StringBuilder(escaped.length());
        int i = 0;
        while (i < escaped.length()) {
            char c = escaped.charAt(i);
            if (c == '\\') {
                char next = i + 1 < escaped.length() ? escaped.charAt(i + 1) : 0;
                if (next != '\\' && next != '"') {
                    throw new IllegalArgumentException("Unexpected escape sequence in nested query");
                }
                sb.append(next);
                i += 2;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    /**
     * Removes the aggregation prefix from the given query until none is left, also one that only forms when another is removed.
     *
     * @param query query to clean
     * @return query without aggregation prefix
     */
    public static String withoutAggregationPrefix(String query) {
        String result = query;
        String previous;
        do {
            previous = result;
            result = result.replace(AGGREGATION_QUERY_PREFIX, "");
        } while (!result.equals(previous));
        return result;
    }

    /**
     * Returns the given query as a nested query ({@code _query_:"..."}).
     *
     * <p>Backslashes and quotation marks are escaped completely (see {@link #escapeForNestedQuery(String)}), so that the parser of the nested
     * query receives exactly the given query, and no part of it can close the literal.
     *
     * @param query query to embed
     * @return nested query with backslashes and quotation marks escaped
     * @should escape backslashes and quotation marks completely
     * @should keep escaped quotation marks of the query as escaped quotation marks
     */
    public static String embeddedQuery(String query) {
        return "_query_:\"" + escapeForNestedQuery(query) + "\"";
    }

    /**
     * Returns the search index.
     */
    private static SolrSearchIndex index() {
        return DataManager.getInstance().getSearchIndex();
    }

    /**
     * Returns the search index after checking that this instance is unrestricted.
     *
     * @throws IllegalStateException if this instance is filtered
     */
    private SolrSearchIndex unrestrictedIndex() {
        if (unrestrictedUse == null) {
            throw new IllegalStateException("Maintenance and schema methods require IndexAccess.unrestricted(...)");
        }
        return index();
    }

    /**
     * Returns the access filter queries followed by the given caller filter queries and the filter query contained in the given parameters,
     * without modifying the latter.
     */
    private List<String> withAccess(List<String> filterQueries, Map<String, String> params) {
        String paramFilterQuery = params == null ? null : params.get(CommonParams.FQ);
        if (StringUtils.isBlank(paramFilterQuery)) {
            return withAccess(filterQueries);
        }
        List<String> ret = new ArrayList<>(withAccess(filterQueries));
        ret.add(checked(paramFilterQuery));
        return ret;
    }

    /**
     * Checks whether the given parameter value is true the way Solr reads boolean parameters ({@code true}, {@code on}, {@code yes}).
     */
    private static boolean isTrue(String value) {
        return value != null && SOLR_TRUE_VALUES.contains(value.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Returns the parameters to forward to the index without modifying the given ones: without the filter query, which is passed separately so
     * that it cannot replace the access filter, and, if child documents are expanded, with the access condition added to the filter of the
     * expanded documents, which the filter queries do not reach.
     *
     * <p>With an access condition, {@code expand.fq} is always set to it (combined with a filter of the caller). This replaces the default of
     * Solr, which applies the main filter queries to the expanded children when {@code expand.fq} is absent.
     */
    private Map<String, String> forwardedParams(Map<String, String> params) {
        if (params == null) {
            return null;
        }
        for (Map.Entry<String, String> param : params.entrySet()) {
            if (!FORWARDED_PARAM_NAMES.contains(param.getKey())) {
                throw new RejectedQueryException();
            }
            QueryForms.checkNoMacro(param.getValue());
        }
        for (String name : QUERY_PARAMS) {
            // The search index sends these parameters unchanged, without SolrTools.cleanUpQuery, so they are checked as they are
            String value = params.get(name);
            if (value != null) {
                QueryForms.check(value, joinCondition());
            }
        }
        for (String name : SORT_PARAMS) {
            SortInput.checkSortParam(params.get(name));
        }
        // Without a condition the caller's empty expand.fq stays set, since without it Solr applies the main filter queries to the children
        boolean filterChildren = !accessFilterQueries.isEmpty() && isTrue(params.get(ExpandParams.EXPAND));
        if (!filterChildren && !params.containsKey(CommonParams.FQ)) {
            return params;
        }
        Map<String, String> ret = new HashMap<>(params);
        ret.remove(CommonParams.FQ);
        if (filterChildren) {
            String callerFilter = params.get(ExpandParams.EXPAND_FQ);
            String condition = joinCondition();
            ret.put(ExpandParams.EXPAND_FQ, StringUtils.isBlank(callerFilter) ? condition.trim() : "+(" + callerFilter + ") " + condition.trim());
        }
        return ret;
    }

    /**
     * Returns the access filter queries followed by the given caller filter queries, without modifying the latter.
     */
    private List<String> withAccess(List<String> filterQueries) {
        if (filterQueries == null || filterQueries.isEmpty()) {
            return accessFilterQueries;
        }
        List<String> ret = new ArrayList<>(accessFilterQueries.size() + filterQueries.size());
        ret.addAll(accessFilterQueries);
        ret.addAll(checked(filterQueries));
        return ret;
    }

    /**
     * Returns the given query as the search index sends it, after {@link SolrTools#cleanUpQuery(String)}, once it is checked that it carries
     * only the local parameter forms the application builds, and every join the access condition of this instance (see
     * {@link QueryForms#check(String, String)}). The search index applies the clean-up again, which leaves a cleaned query unchanged.
     *
     * @throws RejectedQueryException if the query carries another form
     */
    private String checked(String query) {
        if (query == null) {
            return null;
        }
        String cleaned = SolrTools.cleanUpQuery(query);
        QueryForms.check(cleaned, joinCondition());
        return cleaned;
    }

    /**
     * Returns the given filter queries unchanged after checking each of them in the form given and in the form after
     * {@link SolrTools#cleanUpQuery(String)} (see {@link #checked(String)}).
     *
     * <p>Some methods of the search index send filter queries as they are, others clean them up first, so both forms must pass.
     */
    private List<String> checked(List<String> queries) {
        if (queries != null) {
            for (String query : queries) {
                if (query != null) {
                    QueryForms.check(query, joinCondition());
                    checked(query);
                }
            }
        }
        return queries;
    }

    /**
     * Executes a search; see {@link SolrSearchIndex#search(String, int, int, List, List, String, List, List, Map)}.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetSort sort order for facet values ("count" or field name)
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries Solr filter queries of the caller
     * @param params additional query parameters
     * @return {@link QueryResponse}
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @should keep access filter if params contain filter query
     * @should add access condition to expand filter
     * @should keep caller expand filter
     * @should add access condition to expand filter for any value solr reads as true
     * @should not change expand filter for superuser
     * @should reject sort fields that are not plain field names
     * @should reject forwarded sort parameters other than field and direction lists
     * @should reject forwarded parameters the application does not send
     * @should reject macros in forwarded parameters
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, String facetSort,
            List<String> fieldList, List<String> filterQueries, Map<String, String> params) throws PresentationException, IndexUnreachableException {
        return index().search(checked(query), first, rows, SortInput.checkSortFields(sortFields), facetFields, facetSort, fieldList,
                withAccess(filterQueries, params), forwardedParams(params));
    }

    /**
     * Executes a search with facet queries; see {@link SolrSearchIndex#search(String, int, int, List, List, List, String, List, List, Map)}.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetQueries list of arbitrary Solr queries to compute facet.query counts for
     * @param facetSort sort order for facet values ("count" or field name)
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries Solr filter queries of the caller
     * @param params additional query parameters
     * @return {@link QueryResponse}
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, List<String> facetQueries,
            String facetSort, List<String> fieldList, List<String> filterQueries, Map<String, String> params)
            throws PresentationException, IndexUnreachableException {
        return index().search(checked(query), first, rows, SortInput.checkSortFields(sortFields), facetFields, checked(facetQueries), facetSort,
                fieldList, withAccess(filterQueries, params), forwardedParams(params));
    }

    /**
     * Executes a search with facet queries and the given HTTP method; see
     * {@link SolrSearchIndex#search(String, int, int, List, List, List, String, List, List, Map, METHOD)}.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetQueries list of arbitrary Solr queries to compute facet.query counts for
     * @param facetSort sort order for facet values ("count" or field name)
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries Solr filter queries of the caller
     * @param params additional query parameters
     * @param queryMethod HTTP method to use for the Solr request
     * @return {@link QueryResponse}
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, List<String> facetQueries,
            String facetSort, List<String> fieldList, List<String> filterQueries, Map<String, String> params, METHOD queryMethod)
            throws PresentationException, IndexUnreachableException {
        return index().search(checked(query), first, rows, SortInput.checkSortFields(sortFields), facetFields, checked(facetQueries), facetSort,
                fieldList, withAccess(filterQueries, params), forwardedParams(params), queryMethod);
    }

    /**
     * Executes a search; see {@link SolrSearchIndex#search(String, int, int, List, List, List, List, Map)}.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param fieldList If not null, only the fields in the list will be returned.
     * @param filterQueries Solr filter queries of the caller
     * @param params additional query parameters
     * @return {@link QueryResponse}
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @should reject regular expressions and other space characters in range bounds for both query parsers
     * @should run a simple search with a slash inside a term
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, List<String> fieldList,
            List<String> filterQueries, Map<String, String> params) throws PresentationException, IndexUnreachableException {
        return index().search(checked(query), first, rows, SortInput.checkSortFields(sortFields), facetFields, fieldList,
                withAccess(filterQueries, params), forwardedParams(params));
    }

    /**
     * Executes a search; see {@link SolrSearchIndex#search(String, int, int, List, List, List)}.
     *
     * @param query Solr query string to execute
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param facetFields list of Solr facet field names to compute facets for
     * @param fieldList If not null, only the fields in the list will be returned.
     * @return {@link QueryResponse}
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public QueryResponse search(String query, int first, int rows, List<StringPair> sortFields, List<String> facetFields, List<String> fieldList)
            throws PresentationException, IndexUnreachableException {
        return index().search(checked(query), first, rows, SortInput.checkSortFields(sortFields), facetFields, fieldList, accessFilterQueries, null);
    }

    /**
     * Returns the first documents matching the given query; see {@link SolrSearchIndex#search(String, int, List, List)}.
     *
     * @param query Solr query string to execute
     * @param rows maximum number of documents to return
     * @param sortFields Optional field/order pairs for sorting
     * @param fieldList If not null, only the fields in the list will be returned.
     * @return the list of matching Solr documents
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public SolrDocumentList search(String query, int rows, List<StringPair> sortFields, List<String> fieldList)
            throws PresentationException, IndexUnreachableException {
        return index().search(checked(query), rows, SortInput.checkSortFields(sortFields), fieldList, accessFilterQueries);
    }

    /**
     * Returns all documents matching the given query; see {@link SolrSearchIndex#search(String, List)}.
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned documents
     * @return {@link SolrDocumentList}
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public SolrDocumentList search(String query, List<String> fieldList) throws PresentationException, IndexUnreachableException {
        return index().search(checked(query), fieldList, accessFilterQueries);
    }

    /**
     * Returns all documents matching the given query; see {@link SolrSearchIndex#search(String)}.
     *
     * @param query Solr query string to execute
     * @return {@link SolrDocumentList}
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public SolrDocumentList search(String query) throws PresentationException, IndexUnreachableException {
        return index().search(checked(query), null, accessFilterQueries);
    }

    /**
     * Executes the given query with local params unchanged and adds the access filter queries to a copy of it; see
     * {@link SolrSearchIndex#searchWithLocalParams(SolrQuery)}.
     *
     * @param query complete Solr query including rows, field list and parameters; not modified
     * @return {@link SolrDocumentList}
     * @throws PresentationException if Solr rejects the query
     * @throws IndexUnreachableException if Solr cannot be reached or returns partial results
     * @should reject sort other than field and direction list
     */
    public SolrDocumentList searchWithLocalParams(SolrQuery query) throws PresentationException, IndexUnreachableException {
        QueryForms.checkLocalParamsQuery(query);
        for (String name : SORT_PARAMS) {
            String[] values = query.getParams(name);
            if (values != null) {
                for (String value : values) {
                    SortInput.checkSortParam(value);
                }
            }
        }
        return index().searchWithLocalParams(query, accessFilterQueries);
    }

    /**
     * Returns the first document found by the given query.
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned document
     * @return The first hit returned by the query; null if none
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @should not return restricted work anonymously
     * @should return restricted work unrestricted
     */
    public SolrDocument getFirstDoc(String query, List<String> fieldList) throws PresentationException, IndexUnreachableException {
        return index().getFirstDoc(checked(query), fieldList, null, accessFilterQueries);
    }

    /**
     * Returns the first document found by the given query in the given sort order.
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned document
     * @param sortFields sorting; the first document according to it is returned
     * @return The first hit returned by the query; null if none
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public SolrDocument getFirstDoc(String query, List<String> fieldList, List<StringPair> sortFields)
            throws PresentationException, IndexUnreachableException {
        return index().getFirstDoc(checked(query), fieldList, SortInput.checkSortFields(sortFields), accessFilterQueries);
    }

    /**
     * Returns all documents matching the given query.
     *
     * @param query Solr query string to execute
     * @param fieldList list of Solr field names to include in returned documents
     * @return the list of matching Solr documents, or null if no documents are found
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public SolrDocumentList getDocs(String query, List<String> fieldList) throws PresentationException, IndexUnreachableException {
        return index().getDocs(checked(query), fieldList, accessFilterQueries);
    }

    /**
     * Returns the number of hits for the given query.
     *
     * @param query Solr query string to count hits for
     * @return number of hits
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     * @should count only open works anonymously
     */
    public long getHitCount(String query) throws IndexUnreachableException, PresentationException {
        return index().getHitCount(checked(query), accessFilterQueries);
    }

    /**
     * Returns the number of hits for the given query and caller filter queries.
     *
     * @param query Solr query string to count hits for
     * @param filterQueries Solr filter queries of the caller
     * @return number of hits
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     * @should reject quotation marks in range bounds that hide a join
     * @should reject whitespace of the query parser other than the plain space outside phrases
     * @should read other space characters as term characters like the index
     */
    public long getHitCount(String query, List<String> filterQueries) throws IndexUnreachableException, PresentationException {
        return index().getHitCount(checked(query), withAccess(filterQueries));
    }

    /**
     * Returns the document with the given record identifier.
     *
     * @param pi persistent identifier of the record to look up
     * @return the Solr document; null if not found
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     */
    public SolrDocument getDocumentByPI(String pi) throws IndexUnreachableException, PresentationException {
        QueryForms.checkValue(pi);
        return index().getDocumentByPI(pi, accessFilterQueries);
    }

    /**
     * Returns the document with the given IDDOC.
     *
     * @param iddoc internal Solr document identifier to look up
     * @return the Solr document; null if not found
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     */
    public SolrDocument getDocumentByIddoc(String iddoc) throws IndexUnreachableException, PresentationException {
        QueryForms.checkValue(iddoc);
        return index().getDocumentByIddoc(iddoc, accessFilterQueries);
    }

    /**
     * Returns the structure element with the given LOGID of the given record, or the record itself if no LOGID is given.
     *
     * @param pi persistent identifier of the record
     * @param divId logical structure identifier within the record
     * @return the Solr document; null if not found
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     */
    public SolrDocument getDocumentByPIAndLogId(String pi, String divId) throws IndexUnreachableException, PresentationException {
        QueryForms.checkValue(pi);
        QueryForms.checkValue(divId);
        return index().getDocumentByPIAndLogId(pi, divId, accessFilterQueries);
    }

    /**
     * Returns the IDDOC of the record with the given identifier.
     *
     * @param identifier persistent identifier of the record to look up
     * @return IDDOC; null if none found
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public String getIddocFromIdentifier(String identifier) throws PresentationException, IndexUnreachableException {
        QueryForms.checkValue(identifier);
        return index().getIddocFromIdentifier(identifier, accessFilterQueries);
    }

    /**
     * Returns the record identifier of the document with the given IDDOC.
     *
     * @param iddoc internal Solr document identifier to resolve
     * @return record identifier; null if not found
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public String getIdentifierFromIddoc(String iddoc) throws PresentationException, IndexUnreachableException {
        QueryForms.checkValue(iddoc);
        return index().getIdentifierFromIddoc(iddoc, accessFilterQueries);
    }

    /**
     * Returns the IDDOC of the logical document to which the given LOGID belongs.
     *
     * @param pi persistent identifier of the top-level record
     * @param logId logical structure identifier within the record
     * @return IDDOC; null if none found
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     */
    public String getIddocByLogid(String pi, String logId) throws IndexUnreachableException, PresentationException {
        QueryForms.checkValue(pi);
        QueryForms.checkValue(logId);
        return index().getIddocByLogid(pi, logId, accessFilterQueries);
    }

    /**
     * Returns the IDDOC of the logical document to which the given page belongs.
     *
     * @param pi persistent identifier of the top-level record
     * @param pageNo page order number (1-based) to look up
     * @return IDDOC; null if none found
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     */
    public String getImageOwnerIddoc(String pi, int pageNo) throws IndexUnreachableException, PresentationException {
        QueryForms.checkValue(pi);
        return index().getImageOwnerIddoc(pi, pageNo, accessFilterQueries);
    }

    /**
     * Returns facets and optional field statistics for the given query.
     *
     * @param query Solr query string to execute
     * @param filterQueries Solr filter queries of the caller
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetMinCount minimum count a facet value must have to be included
     * @param getFieldStatistics if true, field statistics are generated for every facet field
     * @return {@link QueryResponse} without documents
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @should reject filter queries that pass only after clean up
     */
    public QueryResponse searchFacetsAndStatistics(String query, List<String> filterQueries, List<String> facetFields, int facetMinCount,
            boolean getFieldStatistics) throws PresentationException, IndexUnreachableException {
        return index().searchFacetsAndStatistics(checked(query), withAccess(filterQueries), facetFields, facetMinCount, getFieldStatistics);
    }

    /**
     * Returns facets and optional field statistics for the given query and additional parameters.
     *
     * @param query Solr query string to execute
     * @param filterQueries Solr filter queries of the caller
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetMinCount minimum count a facet value must have to be included
     * @param params additional Solr query parameters
     * @param getFieldStatistics if true, field statistics are generated for every facet field
     * @return {@link QueryResponse} without documents
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public QueryResponse searchFacetsAndStatistics(String query, List<String> filterQueries, List<String> facetFields, int facetMinCount,
            Map<String, String> params, boolean getFieldStatistics) throws PresentationException, IndexUnreachableException {
        return index().searchFacetsAndStatistics(checked(query), withAccess(filterQueries, params), facetFields, facetMinCount,
                forwardedParams(params), getFieldStatistics);
    }

    /**
     * Returns facets and optional field statistics for the given query, facet prefix and additional parameters.
     *
     * @param query Solr query string to execute
     * @param filterQueries Solr filter queries of the caller
     * @param facetFields list of Solr facet field names to compute facets for
     * @param facetMinCount minimum count a facet value must have to be included
     * @param facetPrefix prefix that facet values must start with; ignored if null or blank
     * @param params additional Solr query parameters
     * @param getFieldStatistics if true, field statistics are generated for every facet field
     * @return {@link QueryResponse} without documents
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public QueryResponse searchFacetsAndStatistics(String query, List<String> filterQueries, List<String> facetFields, int facetMinCount,
            String facetPrefix, Map<String, String> params, boolean getFieldStatistics) throws PresentationException, IndexUnreachableException {
        return index().searchFacetsAndStatistics(checked(query), withAccess(filterQueries, params), facetFields, facetMinCount, facetPrefix,
                forwardedParams(params), getFieldStatistics);
    }

    /**
     * Returns the heatmap of the documents matching the given query and filter query.
     *
     * @param solrField Solr field name containing the geospatial coordinates
     * @param wktRegion WKT string defining the spatial region
     * @param query Solr query string to filter documents
     * @param filterQuery additional Solr filter query of the caller; ignored if blank
     * @param gridLevel heatmap grid level controlling resolution
     * @return heatmap as JSON
     * @throws IndexUnreachableException if any.
     */
    public String getHeatMap(String solrField, String wktRegion, String query, String filterQuery, Integer gridLevel)
            throws IndexUnreachableException {
        return index().getHeatMap(solrField, wktRegion, checked(query),
                withAccess(StringUtils.isNotBlank(filterQuery) ? List.of(filterQuery) : null), gridLevel);
    }

    /**
     * Returns tags created from the terms of the given field in the documents matching the given query suffix.
     *
     * @param fieldName Solr field name whose terms to aggregate into tags
     * @param querySuffix additional query suffix appended to the field query
     * @return list of tags
     * @throws IndexUnreachableException if any.
     */
    public List<Tag> generateFilteredTagCloud(String fieldName, String querySuffix) throws IndexUnreachableException {
        checked(fieldName + ":*" + querySuffix);
        return index().generateFilteredTagCloud(fieldName, querySuffix, accessFilterQueries);
    }

    /**
     * Returns the page with the given order of the given record.
     *
     * <p>The access filter applies to the lookup of the record document.
     *
     * @param pi persistent identifier of the record
     * @param order page order number (1-based)
     * @return the page; null if not found
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     * @throws DAOException if any.
     */
    public PhysicalElement getPage(String pi, int order) throws IndexUnreachableException, PresentationException, DAOException {
        QueryForms.checkValue(pi);
        return index().getPage(pi, order, accessFilterQueries);
    }

    /**
     * Returns the page with the given order of the given structure element.
     *
     * <p>The structure element has already been loaded by the caller, so no access filter applies here.
     *
     * @param struct structure element of the record
     * @param order page order number (1-based)
     * @return the page
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     * @throws DAOException if any.
     */
    public PhysicalElement getPage(StructElement struct, int order) throws IndexUnreachableException, PresentationException, DAOException {
        return index().getPage(struct, order);
    }

    /**
     * Returns labels for the given values of the given facet field.
     *
     * @param field Solr field name whose values are to be looked up
     * @param labelField Solr field name that contains the label
     * @param values field values for which labels are requested
     * @return map of field:value to label
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     */
    public Map<String, String> getLabelValuesForFacetField(String field, String labelField, Set<String> values)
            throws PresentationException, IndexUnreachableException {
        QueryForms.checkValue(field);
        QueryForms.checkValue(labelField);
        if (values != null) {
            values.forEach(QueryForms::checkValue);
        }
        return index().getLabelValuesForFacetField(field, labelField, values, accessFilterQueries);
    }

    /**
     * Returns the data repository name of the given record. Only on unrestricted instances.
     *
     * @param pi persistent identifier of the record
     * @return data repository name; null if the record is not in a repository
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @throws IllegalStateException if this instance is filtered
     */
    public String findDataRepositoryName(String pi) throws PresentationException, IndexUnreachableException {
        return unrestrictedIndex().findDataRepositoryName(pi);
    }

    /**
     * Stores the data repository name of the given record. Only on unrestricted instances.
     *
     * @param pi persistent identifier of the record
     * @param dataRepositoryName data repository name
     * @throws IllegalStateException if this instance is filtered
     */
    public void updateDataRepositoryNames(String pi, String dataRepositoryName) {
        unrestrictedIndex().updateDataRepositoryNames(pi, dataRepositoryName);
    }

    /**
     * Adds or replaces the given documents in the index and makes them searchable immediately. Only on unrestricted instances.
     *
     * @param docs documents to write; nothing happens if null or empty
     * @throws IndexUnreachableException if the index cannot be written
     * @throws IllegalStateException if this instance is filtered
     */
    public void writeDocuments(Collection<SolrInputDocument> docs) throws IndexUnreachableException {
        unrestrictedIndex().writeDocuments(docs);
    }

    /**
     * Deletes the documents with the given IDDOC values and makes the change searchable immediately. Only on unrestricted instances.
     *
     * @param iddocs IDDOC values of the documents to delete; nothing happens if null or empty
     * @throws IndexUnreachableException if the index cannot be written
     * @throws IllegalStateException if this instance is filtered
     */
    public void deleteDocuments(Collection<String> iddocs) throws IndexUnreachableException {
        unrestrictedIndex().deleteDocuments(iddocs);
    }

    /**
     * Returns the cached data repository names. Only on unrestricted instances.
     *
     * @return map of record identifier to data repository name
     * @throws IllegalStateException if this instance is filtered
     */
    public Map<String, String> getDataRepositoryNames() {
        return unrestrictedIndex().getDataRepositoryNames();
    }

    /**
     * Returns all field names of the index schema. Only on unrestricted instances.
     *
     * @return field names
     * @throws IndexUnreachableException if any.
     * @throws IllegalStateException if this instance is filtered
     */
    public List<String> getAllFieldNames() throws IndexUnreachableException {
        return unrestrictedIndex().getAllFieldNames();
    }

    /**
     * Returns all boolean field names of the index schema. Only on unrestricted instances.
     *
     * @return field names
     * @throws IndexUnreachableException if any.
     * @throws IllegalStateException if this instance is filtered
     */
    public List<String> getAllBooleanFieldNames() throws IndexUnreachableException {
        return unrestrictedIndex().getAllBooleanFieldNames();
    }

    /**
     * Returns the names of all fields in the index, whatever their type. Only on unrestricted instances.
     *
     * @return field names
     * @throws IndexUnreachableException if any.
     * @throws IllegalStateException if this instance is filtered
     */
    public List<String> getAllIndexFieldNames() throws IndexUnreachableException {
        return unrestrictedIndex().getAllIndexFieldNames();
    }

    /**
     * Reloads the field lists of the index schema. Only on unrestricted instances.
     *
     * @throws IndexUnreachableException if the field lists cannot be loaded
     * @throws IllegalStateException if this instance is filtered
     */
    public void reloadFieldNames() throws IndexUnreachableException {
        try {
            unrestrictedIndex().loadSolrFields();
        } catch (SolrServerException | IOException e) {
            throw new IndexUnreachableException("Failed to load SOLR field names: " + e.toString());
        }
    }

    /**
     * Returns all sort field names of the index schema. Only on unrestricted instances.
     *
     * @return field names
     * @throws SolrServerException if any.
     * @throws IOException if any.
     * @throws IllegalStateException if this instance is filtered
     */
    public List<String> getAllSortFieldNames() throws SolrServerException, IOException {
        return unrestrictedIndex().getAllSortFieldNames();
    }

    /**
     * Returns all group field names of the index schema. Only on unrestricted instances.
     *
     * @return field names
     * @throws SolrServerException if any.
     * @throws IOException if any.
     * @throws IllegalStateException if this instance is filtered
     */
    public List<String> getAllGroupFieldNames() throws SolrServerException, IOException {
        return unrestrictedIndex().getAllGroupFieldNames();
    }

    /**
     * Executes the given query without rows to check its syntax. Only on unrestricted instances.
     *
     * @param query Solr query string to test
     * @return {@link QueryResponse}
     * @throws SolrServerException if any.
     * @throws IOException if any.
     * @throws IllegalStateException if this instance is filtered
     */
    public QueryResponse testQuery(String query) throws SolrServerException, IOException {
        return unrestrictedIndex().testQuery(query);
    }

    /**
     * Checks whether the index answers a test query. Only on unrestricted instances.
     *
     * @return true if the index is online; false otherwise
     * @throws IllegalStateException if this instance is filtered
     */
    public boolean isSolrIndexOnline() {
        return unrestrictedIndex().isSolrIndexOnline();
    }

    /**
     * Pings the index. Only on unrestricted instances.
     *
     * @return true if the ping was successful; false otherwise
     * @throws IllegalStateException if this instance is filtered
     */
    public boolean pingSolrIndex() {
        return unrestrictedIndex().pingSolrIndex();
    }

    /**
     * Checks whether the index answers a search query. Only on unrestricted instances.
     *
     * @return true if the query was answered; false otherwise
     * @throws IllegalStateException if this instance is filtered
     */
    public boolean checkSolrQueryResponse() {
        return unrestrictedIndex().checkSolrQueryResponse();
    }

    /**
     * Returns the base URL of the index server. Only on unrestricted instances.
     *
     * @return base URL; null if unknown
     * @throws IllegalStateException if this instance is filtered
     */
    public String getSolrServerUrl() {
        return unrestrictedIndex().getSolrServerUrl();
    }
}
