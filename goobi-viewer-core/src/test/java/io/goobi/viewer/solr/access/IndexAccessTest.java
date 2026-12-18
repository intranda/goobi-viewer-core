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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrRequest.METHOD;
import org.apache.solr.common.SolrInputDocument;
import org.apache.solr.common.params.CommonParams;
import org.apache.solr.common.params.ExpandParams;
import org.apache.solr.common.params.GroupParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

class IndexAccessTest extends AbstractTest {

    private static final String QUERY = "+DC:foo";

    private SolrSearchIndex previousIndex;
    private SolrSearchIndex searchIndex;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        IDAO dao = Mockito.mock(IDAO.class);
        Mockito.when(dao.getAllLicenseTypesHydrated()).thenReturn(List.of(new LicenseType("restricted")));
        DataManager.getInstance().injectDao(dao);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        previousIndex = DataManager.getInstance().getSearchIndex();
        searchIndex = Mockito.mock(SolrSearchIndex.class);
        DataManager.getInstance().injectSearchIndex(searchIndex);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    /**
     * @see IndexAccess#filtered(HttpServletRequest)
     * @verifies add access filter query to search
     */
    @Test
    void filtered_shouldAddAccessFilterQueryToSearch() throws Exception {
        IndexAccess.filtered(null).getHitCount(QUERY);

        List<String> filterQueries = captureHitCountFilterQueries();
        assertEquals(AccessFilter.filterQueries(null, IPrivilegeHolder.PRIV_LIST), filterQueries);
        assertEquals(1, filterQueries.size());
        assertTrue(filterQueries.get(0).contains("ACCESSCONDITION:\"OPENACCESS\""), filterQueries.get(0));
    }

    /**
     * @see IndexAccess#filtered(HttpServletRequest)
     * @verifies keep caller filter queries
     */
    @Test
    void filtered_shouldKeepCallerFilterQueries() throws Exception {
        List<String> callerFilterQueries = new ArrayList<>(List.of("+DOCTYPE:DOCSTRCT"));

        IndexAccess.filtered(null).getHitCount(QUERY, callerFilterQueries);

        List<String> filterQueries = captureHitCountFilterQueries();
        assertEquals(2, filterQueries.size());
        assertEquals(AccessFilter.condition(null, IPrivilegeHolder.PRIV_LIST), filterQueries.get(0));
        assertEquals("+DOCTYPE:DOCSTRCT", filterQueries.get(1));
        assertEquals(List.of("+DOCTYPE:DOCSTRCT"), callerFilterQueries);
    }

    /**
     * @see IndexAccess#filtered(HttpServletRequest)
     * @verifies add no filter query for superuser
     */
    @Test
    void filtered_shouldAddNoFilterQueryForSuperuser() throws Exception {
        User superuser = Mockito.mock(User.class);
        Mockito.when(superuser.isSuperuser()).thenReturn(true);

        IndexAccess access = IndexAccess.filtered(newRequest(superuser));
        access.getHitCount(QUERY);

        assertTrue(captureHitCountFilterQueries().isEmpty());
        assertEquals("", access.accessFilterQuery());
    }

    /**
     * @see IndexAccess#filtered(HttpServletRequest)
     * @verifies add no filter query for localhost with full access
     */
    @Test
    void filtered_shouldAddNoFilterQueryForLocalhostWithFullAccess() throws Exception {
        assertTrue(DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());
        HttpServletRequest request = newRequest(null);
        Mockito.when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        IndexAccess access = IndexAccess.filtered(request);
        access.getHitCount(QUERY);

        assertTrue(captureHitCountFilterQueries().isEmpty());
        assertEquals("", access.accessFilterQuery());
    }

    /**
     * @see IndexAccess#filtered(HttpServletRequest)
     * @verifies reject maintenance calls
     */
    @Test
    void filtered_shouldRejectMaintenanceCalls() {
        IndexAccess access = IndexAccess.filtered(null);

        assertThrows(IllegalStateException.class, () -> access.findDataRepositoryName("PPN123"));
        assertThrows(IllegalStateException.class, () -> access.updateDataRepositoryNames("PPN123", "repo"));
        assertThrows(IllegalStateException.class, () -> access.writeDocuments(List.of(new SolrInputDocument())));
        assertThrows(IllegalStateException.class, () -> access.deleteDocuments(List.of("1")));
        assertThrows(IllegalStateException.class, access::getAllFieldNames);
        assertThrows(IllegalStateException.class, access::pingSolrIndex);
        assertThrows(IllegalStateException.class, access::getSolrServerUrl);
        assertThrows(IllegalStateException.class, () -> access.testQuery(QUERY));
        Mockito.verifyNoInteractions(searchIndex);
    }

    /**
     * @see IndexAccess#anonymous()
     * @verifies add anonymous filter query
     */
    @Test
    void anonymous_shouldAddAnonymousFilterQuery() throws Exception {
        IndexAccess access = IndexAccess.anonymous();
        access.getHitCount(QUERY);

        assertEquals(List.of(AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST)), captureHitCountFilterQueries());
        assertEquals(AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST), access.accessFilterQuery());
    }

    /**
     * @see IndexAccess#unrestricted(UnrestrictedUse)
     * @verifies not add filter query
     */
    @Test
    void unrestricted_shouldNotAddFilterQuery() throws Exception {
        IndexAccess access = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP);
        access.getHitCount(QUERY);

        assertTrue(captureHitCountFilterQueries().isEmpty());
        assertEquals("", access.accessFilterQuery());
    }

    /**
     * @see IndexAccess#unrestricted(UnrestrictedUse)
     * @verifies reject missing use
     */
    @Test
    void unrestricted_shouldRejectMissingUse() {
        assertThrows(IllegalArgumentException.class, () -> IndexAccess.unrestricted(null));
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies keep access filter if params contain filter query
     */
    @Test
    void search_shouldKeepAccessFilterIfParamsContainFilterQuery() throws Exception {
        Map<String, String> params = new HashMap<>();
        params.put(CommonParams.FQ, "+DOCTYPE:DOCSTRCT");
        params.put("facet.limit", "5");

        IndexAccess.filtered(null).search(QUERY, 0, 10, null, null, null, null, null, params);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> filterCaptor = ArgumentCaptor.forClass(List.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        Mockito.verify(searchIndex)
                .search(ArgumentMatchers.eq(QUERY), ArgumentMatchers.eq(0), ArgumentMatchers.eq(10), ArgumentMatchers.isNull(),
                        ArgumentMatchers.isNull(), ArgumentMatchers.isNull(), ArgumentMatchers.isNull(), filterCaptor.capture(),
                        paramsCaptor.capture());
        assertEquals(List.of(AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST), "+DOCTYPE:DOCSTRCT"), filterCaptor.getValue());
        assertEquals(Map.of("facet.limit", "5"), paramsCaptor.getValue());
        assertEquals("+DOCTYPE:DOCSTRCT", params.get(CommonParams.FQ));
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies add access condition to expand filter
     */
    @Test
    void search_shouldAddAccessConditionToExpandFilter() throws Exception {
        Map<String, String> params = expandParams("");

        IndexAccess.filtered(null).search(QUERY, 0, 10, null, null, null, null, null, params);

        assertEquals(IndexAccess.anonymous().joinCondition().trim(), captureSearchParams().get(ExpandParams.EXPAND_FQ));
        assertEquals("", params.get(ExpandParams.EXPAND_FQ));
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies reject sort fields that are not plain field names
     */
    @Test
    void search_shouldRejectSortFieldsThatAreNotPlainFieldNames() throws Exception {
        IndexAccess access = IndexAccess.filtered(null);
        for (String field : List.of("exists(query({!join from=PI_TOPSTRUCT to=PI v='MD_TITLE:x'}))", "SORT_TITLE desc", "docfreq(FULLTEXT,'x')")) {
            List<StringPair> sortFields = List.of(new StringPair(field, "desc"));
            assertThrows(RejectedQueryException.class, () -> access.search(QUERY, 0, 10, sortFields, null, null, null, null, null), field);
            assertThrows(RejectedQueryException.class, () -> access.search(QUERY, 10, sortFields, null), field);
            assertThrows(RejectedQueryException.class, () -> access.getFirstDoc(QUERY, null, sortFields), field);
        }
        // The search index is looked up before the arguments are checked, which only checks whether it needs a reload
        Mockito.verify(searchIndex, Mockito.atLeastOnce()).checkReloadNeeded();
        Mockito.verifyNoMoreInteractions(searchIndex);

        access.search(QUERY, 0, 10, List.of(new StringPair("SORT_TITLE_LANG_DE", "asc"), new StringPair("RANDOM", "asc")), null, null, null, null,
                null);
        Mockito.verify(searchIndex)
                .search(ArgumentMatchers.anyString(), ArgumentMatchers.anyInt(), ArgumentMatchers.anyInt(), ArgumentMatchers.anyList(),
                        ArgumentMatchers.isNull(), ArgumentMatchers.isNull(), ArgumentMatchers.isNull(), ArgumentMatchers.anyList(),
                        ArgumentMatchers.isNull());
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies reject forwarded sort parameters other than field and direction lists
     */
    @Test
    void search_shouldRejectForwardedSortParametersOtherThanFieldAndDirectionLists() throws Exception {
        IndexAccess access = IndexAccess.filtered(null);
        for (String name : List.of(CommonParams.SORT, ExpandParams.EXPAND_SORT, GroupParams.GROUP_SORT)) {
            Map<String, String> params = new HashMap<>();
            params.put(name, "exists(query({!join from=PI_TOPSTRUCT to=PI v='MD_TITLE:x'})) desc");
            assertThrows(RejectedQueryException.class, () -> access.search(QUERY, 0, 10, null, null, null, null, null, params), name);
        }
        // The search index is looked up before the arguments are checked, which only checks whether it needs a reload
        Mockito.verify(searchIndex, Mockito.atLeastOnce()).checkReloadNeeded();
        Mockito.verifyNoMoreInteractions(searchIndex);

        Map<String, String> params = expandParams("");
        params.put(ExpandParams.EXPAND_SORT, "ORDER asc");
        access.search(QUERY, 0, 10, null, null, null, null, null, params);
        assertEquals("ORDER asc", captureSearchParams().get(ExpandParams.EXPAND_SORT));
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies reject forwarded parameters the application does not send
     */
    @Test
    void search_shouldRejectForwardedParametersTheApplicationDoesNotSend() throws Exception {
        IndexAccess access = IndexAccess.filtered(null);
        for (String name : List.of("rq", "qf", "q", "sort", "hl.q", "facet.query", "expand.nullGroup", "group.query", "json")) {
            Map<String, String> params = Map.of(name, "MD_TITLE:x");
            assertThrows(RejectedQueryException.class, () -> access.search(QUERY, 0, 10, null, null, null, null, null, params), name);
        }
        // The search index is looked up before the arguments are checked, which only checks whether it needs a reload
        Mockito.verify(searchIndex, Mockito.atLeastOnce()).checkReloadNeeded();
        Mockito.verifyNoMoreInteractions(searchIndex);

        Map<String, String> params = new HashMap<>();
        params.put("defType", "edismax");
        params.put("uf", "* _query_");
        params.put("facet.prefix", "A");
        params.putAll(expandParams(""));
        access.search(QUERY, 0, 10, null, null, null, null, null, params);
        assertEquals("A", captureSearchParams().get("facet.prefix"));
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies reject macros in forwarded parameters
     */
    @Test
    void search_shouldRejectMacrosInForwardedParameters() throws Exception {
        IndexAccess access = IndexAccess.filtered(null);
        for (String name : List.of("bq", "facet.prefix", ExpandParams.EXPAND_Q, ExpandParams.EXPAND_FQ, "json.facet")) {
            Map<String, String> params = Map.of(name, "{${x}!join from=PI_TOPSTRUCT to=PI}${x }MD_TITLE:x");
            assertThrows(RejectedQueryException.class, () -> access.search(QUERY, 0, 10, null, null, null, null, null, params), name);
        }
        Mockito.verify(searchIndex, Mockito.atLeastOnce()).checkReloadNeeded();
        Mockito.verifyNoMoreInteractions(searchIndex);
    }

    /**
     * @see IndexAccess#searchWithLocalParams(SolrQuery)
     * @verifies reject sort other than field and direction list
     */
    @Test
    void searchWithLocalParams_shouldRejectSortOtherThanFieldAndDirectionList() throws Exception {
        SolrQuery query = new SolrQuery(QUERY);
        query.set(CommonParams.SORT, "query($q) desc");
        assertThrows(RejectedQueryException.class, () -> IndexAccess.filtered(null).searchWithLocalParams(query));
        Mockito.verifyNoInteractions(searchIndex);

        SolrQuery sorted = new SolrQuery(QUERY);
        sorted.addSort(SolrConstants.ORDER, SolrQuery.ORDER.asc);
        sorted.addSort(SolrConstants.PI, SolrQuery.ORDER.desc);
        IndexAccess.filtered(null).searchWithLocalParams(sorted);
        Mockito.verify(searchIndex).searchWithLocalParams(ArgumentMatchers.eq(sorted), ArgumentMatchers.anyList());
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies keep caller expand filter
     */
    @Test
    void search_shouldKeepCallerExpandFilter() throws Exception {
        IndexAccess.filtered(null).search(QUERY, 0, 10, null, null, null, null, null, expandParams("DOCTYPE:DOCSTRCT"));

        assertEquals("+(DOCTYPE:DOCSTRCT) " + IndexAccess.anonymous().joinCondition().trim(),
                captureSearchParams().get(ExpandParams.EXPAND_FQ));
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies add access condition to expand filter for any value solr reads as true
     */
    @Test
    void search_shouldAddAccessConditionToExpandFilterForAnyValueSolrReadsAsTrue() throws Exception {
        String condition = IndexAccess.anonymous().joinCondition().trim();
        for (String value : List.of("on", "YES", " True ")) {
            Mockito.reset(searchIndex);
            Map<String, String> params = expandParams("");
            params.put(ExpandParams.EXPAND, value);

            IndexAccess.filtered(null).search(QUERY, 0, 10, null, null, null, null, null, params);

            assertEquals(condition, captureSearchParams().get(ExpandParams.EXPAND_FQ), value);
        }
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies not change expand filter for superuser
     */
    @Test
    void search_shouldNotChangeExpandFilterForSuperuser() throws Exception {
        User superuser = Mockito.mock(User.class);
        Mockito.when(superuser.isSuperuser()).thenReturn(true);

        IndexAccess.filtered(newRequest(superuser)).search(QUERY, 0, 10, null, null, null, null, null, expandParams(""));

        assertEquals("", captureSearchParams().get(ExpandParams.EXPAND_FQ));
    }

    /**
     * @see IndexAccess#joinCondition()
     * @verifies accept documents without access condition
     */
    @Test
    void joinCondition_shouldAcceptDocumentsWithoutAccessCondition() {
        String condition = AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST).trim();

        assertEquals(" +((" + condition + ") OR (+*:* -ACCESSCONDITION:[* TO *]))", IndexAccess.anonymous().joinCondition());
    }

    /**
     * @see IndexAccess#joinCondition()
     * @verifies be empty for unrestricted instance
     */
    @Test
    void joinCondition_shouldBeEmptyForUnrestrictedInstance() {
        assertEquals("", IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).joinCondition());
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies accept documents without access condition inside join
     */
    @Test
    void aggregatedQuery_shouldAcceptDocumentsWithoutAccessConditionInsideJoin() {
        assertTrue(IndexAccess.anonymous().aggregatedQuery(QUERY, false).endsWith(" OR (+*:* -ACCESSCONDITION:[* TO *]))"));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies keep user query required if its terms analyse to nothing
     */
    @Test
    void aggregatedQuery_shouldKeepUserQueryRequiredIfItsTermsAnalyseToNothing() {
        assertTrue(IndexAccess.anonymous().aggregatedQuery("DEFAULT:(@)", false).startsWith(IndexAccess.AGGREGATION_QUERY_PREFIX
                + "+((DEFAULT:(@)) (+*:* -*:*)) +"));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies put access condition inside join
     */
    @Test
    void aggregatedQuery_shouldPutAccessConditionInsideJoin() {
        String condition = IndexAccess.anonymous().joinCondition();
        assertTrue(condition.contains(AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST).trim()), condition);

        assertEquals(IndexAccess.AGGREGATION_QUERY_PREFIX + "+((" + QUERY + ") (+*:* -*:*))" + condition,
                IndexAccess.anonymous().aggregatedQuery(QUERY, false));
    }

    /**
     * @see IndexAccess#joinQuery(String, String, String)
     * @verifies put access condition on inner side
     */
    @Test
    void joinQuery_shouldPutAccessConditionOnInnerSide() {
        String condition = IndexAccess.anonymous().joinCondition();

        assertEquals("_query_:\"{!join from=IDDOC to=IDDOC_OWNER}+(CALENDAR_DAY:[19010301 TO 19010304])" + condition.replace("\"", "\\\"") + "\"",
                IndexAccess.anonymous().joinQuery("IDDOC", "IDDOC_OWNER", "CALENDAR_DAY:[19010301 TO 19010304]"));
    }

    /**
     * @see IndexAccess#joinQuery(String, String, String)
     * @verifies add no condition for unrestricted instance
     */
    @Test
    void joinQuery_shouldAddNoConditionForUnrestrictedInstance() {
        assertEquals("_query_:\"{!join from=PI_TOPSTRUCT to=PI}+(" + QUERY + ")\"",
                IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).joinQuery("PI_TOPSTRUCT", "PI", QUERY));
    }

    /**
     * @see IndexAccess#joinQuery(String, String, String)
     * @verifies escape quotation marks and backslashes of inner side
     */
    @Test
    void joinQuery_shouldEscapeQuotationMarksAndBackslashesOfInnerSide() {
        assertEquals("_query_:\"{!join from=PI_TOPSTRUCT to=PI}+(MD_TITLE:\\\"a \\\\\\\"b\\\\\\\" c\\\")\"",
                IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).joinQuery("PI_TOPSTRUCT", "PI", "MD_TITLE:\"a \\\"b\\\" c\""));
    }

    /**
     * @see IndexAccess#joinQuery(String, String, String)
     * @verifies reject field names that are not plain identifiers
     */
    @Test
    void joinQuery_shouldRejectFieldNamesThatAreNotPlainIdentifiers() {
        IndexAccess access = IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION);
        assertThrows(IllegalArgumentException.class, () -> access.joinQuery("IDDOC v=$x", "IDDOC_OWNER", QUERY));
        assertThrows(IllegalArgumentException.class, () -> access.joinQuery("IDDOC", "IDDOC_OWNER}", QUERY));
        assertThrows(IllegalArgumentException.class, () -> access.joinQuery("IDDOC", "IDDOC_OWNER", " "));
    }

    /**
     * @see IndexAccess#joinQuery(String, String, String)
     * @verifies reject inner query with local parameters
     */
    @Test
    void joinQuery_shouldRejectInnerQueryWithLocalParameters() {
        IndexAccess access = IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION);
        assertThrows(IllegalArgumentException.class, () -> access.joinQuery("IDDOC", "IDDOC_OWNER", "{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:x"));
        assertThrows(IllegalArgumentException.class, () -> access.joinQuery("IDDOC", "IDDOC_OWNER", "MD_TITLE:x _query_:\"y\""));
        assertThrows(IllegalArgumentException.class, () -> access.joinQuery("IDDOC", "IDDOC_OWNER", "MD_TITLE:x /* y */"));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies put access condition inside embedded join if boosting
     */
    @Test
    void aggregatedQuery_shouldPutAccessConditionInsideEmbeddedJoinIfBoosting() {
        String condition = IndexAccess.anonymous().joinCondition();

        assertEquals("+(_query_:\"" + IndexAccess.AGGREGATION_QUERY_PREFIX + "+((" + QUERY + ") (+*:* -*:*))" + condition.replace("\"", "\\\"") + "\")",
                IndexAccess.anonymous().aggregatedQuery(QUERY, true));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies escape quotation marks in embedded join
     */
    @Test
    void aggregatedQuery_shouldEscapeQuotationMarksInEmbeddedJoin() {
        IndexAccess access = IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION);

        assertEquals("+(_query_:\"" + IndexAccess.AGGREGATION_QUERY_PREFIX + "+(DEFAULT:(\\\"foo bar\\\") TITLE:\\\\\\\"x\\\\\\\")\")",
                access.aggregatedQuery("DEFAULT:(\"foo bar\") TITLE:\\\"x\\\"", true));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies keep client text inside embedded join
     */
    @Test
    void aggregatedQuery_shouldKeepClientTextInsideEmbeddedJoin() {
        String condition = IndexAccess.anonymous().joinCondition();
        for (String clientText : List.of("MD_TITLE:a\\\\( MD_TITLE:Siegel) MD_TITLE:x\\\\\\\\\" OR y\\\\\"", "a\\", "\\\\\" b",
                "MD_TITLE:\"a \\\"b\\\" c\"")) {
            String embedded = IndexAccess.anonymous().aggregatedQuery(clientText, true);

            assertTrue(embedded.startsWith("+(_query_:\"") && embedded.endsWith("\")"), embedded);
            String literal = embedded.substring("+(_query_:\"".length(), embedded.length() - 2);
            assertEquals(IndexAccess.AGGREGATION_QUERY_PREFIX + "+((" + clientText + ") (+*:* -*:*))" + condition, unescapeLiteral(literal),
                    clientText);
        }
    }

    /**
     * @see IndexAccess#embeddedQuery(String)
     * @verifies escape backslashes and quotation marks completely
     */
    @Test
    void embeddedQuery_shouldEscapeBackslashesAndQuotationMarksCompletely() {
        assertEquals("_query_:\"a\\\\\\\" OR b\\\"\"", IndexAccess.embeddedQuery("a\\\" OR b\""));
    }

    /**
     * @see IndexAccess#embeddedQuery(String)
     * @verifies keep escaped quotation marks of the query as escaped quotation marks
     */
    @Test
    void embeddedQuery_shouldKeepEscapedQuotationMarksOfTheQueryAsEscapedQuotationMarks() {
        String query = "MD_TITLE:\"a \\\"b\\\" c\"";
        String embedded = IndexAccess.embeddedQuery(query);

        assertEquals(query, unescapeLiteral(embedded.substring("_query_:\"".length(), embedded.length() - 1)));
    }

    /**
     * Returns the content of a nested query literal the way the query parser reads it: the literal ends at the first quotation mark that is
     * not escaped, and every backslash escapes the following character.
     */
    private static String unescapeLiteral(String literal) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            if (c == '"') {
                throw new IllegalStateException("literal ends at " + i + ": " + literal);
            }
            if (c == '\\' && i + 1 < literal.length()) {
                i++;
                c = literal.charAt(i);
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies remove existing join prefix
     */
    @Test
    void aggregatedQuery_shouldRemoveExistingJoinPrefix() {
        assertEquals(IndexAccess.AGGREGATION_QUERY_PREFIX + "+(" + QUERY + ")",
                IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).aggregatedQuery(IndexAccess.AGGREGATION_QUERY_PREFIX + QUERY, false));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies remove join prefixes nested into each other
     */
    @Test
    void aggregatedQuery_shouldRemoveJoinPrefixesNestedIntoEachOther() {
        String nested = "{!join from=PI_TOPSTRUCT to=PI{!join from=PI_TOPSTRUCT to=PI}}" + QUERY;
        String result = IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).aggregatedQuery(nested, false);

        assertEquals(IndexAccess.AGGREGATION_QUERY_PREFIX + "+(" + QUERY + ")", result);
        String dateItem = "+(CALENDAR_DAY:[19950101 TO 19951231] _query_:\"{!join from=IDDOC to=IDDOC_OWNER}CALENDAR_DAY:[19950101 TO 19951231]\")";
        assertEquals(IndexAccess.AGGREGATION_QUERY_PREFIX + "+(" + dateItem + ")",
                IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).aggregatedQuery(dateItem, false));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies add no condition for unrestricted instance
     */
    @Test
    void aggregatedQuery_shouldAddNoConditionForUnrestrictedInstance() {
        assertEquals(IndexAccess.AGGREGATION_QUERY_PREFIX + "+(" + QUERY + ")",
                IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).aggregatedQuery(QUERY, false));
    }

    /**
     * @see IndexAccess#search(String, int, int, List, List, String, List, List, Map)
     * @verifies reject join without access condition before sending
     */
    @Test
    void search_shouldRejectJoinWithoutAccessConditionBeforeSending() throws Exception {
        IndexAccess access = IndexAccess.anonymous();
        String join = IndexAccess.AGGREGATION_QUERY_PREFIX + "MD_TITLE:x";
        Map<String, String> boost = Map.of("bq", access.joinQuery("PI_TOPSTRUCT", "PI", "+DOCTYPE:METADATA") + "^2");

        assertThrows(RejectedQueryException.class, () -> access.search(join, 0, 10, null, null, null, null, null, null));
        assertThrows(RejectedQueryException.class, () -> access.search(QUERY, 0, 10, null, null, null, null, List.of(join), null));
        assertThrows(RejectedQueryException.class, () -> access.search(QUERY, 0, 10, null, null, null, null, null, Map.of("bq", join)));
        assertThrows(RejectedQueryException.class,
                () -> access.search(QUERY, 0, 10, null, null, null, null, null, Map.of("bq", "{!join from=PI to=PI_TOPSTRUCT}MD_TITLE:x")));
        assertThrows(RejectedQueryException.class, () -> access.getHitCount(QUERY, List.of("_query_:\"" + join + "\"")));
        assertThrows(RejectedQueryException.class, () -> access.getDocumentByPI("x\" _query_:\"" + join + "\""));
        Mockito.verify(searchIndex, Mockito.never()).search(ArgumentMatchers.any(), ArgumentMatchers.anyInt(), ArgumentMatchers.anyInt(),
                ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(),
                ArgumentMatchers.any());
        Mockito.verify(searchIndex, Mockito.never()).getHitCount(ArgumentMatchers.any(), ArgumentMatchers.any());
        Mockito.verify(searchIndex, Mockito.never()).getDocumentByPI(ArgumentMatchers.any(), ArgumentMatchers.any());

        access.search(access.aggregatedQuery(QUERY, true), 0, 10, null, null, null, null, null, boost);
        IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).search(join, 0, 10, null, null, null, null, null, null);
    }

    private static Map<String, String> expandParams(String expandFilter) {
        Map<String, String> params = new HashMap<>();
        params.put(ExpandParams.EXPAND, "true");
        params.put(ExpandParams.EXPAND_Q, QUERY);
        params.put(ExpandParams.EXPAND_FQ, expandFilter);
        return params;
    }

    private Map<String, String> captureSearchParams() throws Exception {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        Mockito.verify(searchIndex)
                .search(ArgumentMatchers.eq(QUERY), ArgumentMatchers.eq(0), ArgumentMatchers.eq(10), ArgumentMatchers.isNull(),
                        ArgumentMatchers.isNull(), ArgumentMatchers.isNull(), ArgumentMatchers.isNull(), ArgumentMatchers.any(),
                        paramsCaptor.capture());
        return paramsCaptor.getValue();
    }

    /**
     * @see IndexAccess#filtered(HttpServletRequest)
     * @verifies pass access filter to every query method
     */
    @Test
    void filtered_shouldPassAccessFilterToEveryQueryMethod() throws Exception {
        String condition = AccessFilter.anonymousCondition(IPrivilegeHolder.PRIV_LIST);
        List<String> fields = List.of("PI");
        List<String> fqs = List.of("+DOCTYPE:DOCSTRCT");
        Map<String, String> params = Map.of("facet.limit", "5");
        Map<String, QueryCall> calls = new LinkedHashMap<>();
        calls.put("search(9)", a -> a.search(QUERY, 0, 1, null, null, "count", fields, fqs, params));
        calls.put("search(10)", a -> a.search(QUERY, 0, 1, null, null, null, "count", fields, fqs, params));
        calls.put("search(11)", a -> a.search(QUERY, 0, 1, null, null, null, "count", fields, fqs, params, METHOD.POST));
        calls.put("search(8)", a -> a.search(QUERY, 0, 1, null, null, fields, fqs, params));
        calls.put("search(6)", a -> a.search(QUERY, 0, 1, null, null, fields));
        calls.put("search(4)", a -> a.search(QUERY, 1, null, fields));
        calls.put("search(2)", a -> a.search(QUERY, fields));
        calls.put("search(1)", a -> a.search(QUERY));
        calls.put("searchWithLocalParams", a -> a.searchWithLocalParams(new SolrQuery(QUERY)));
        calls.put("getFirstDoc(2)", a -> a.getFirstDoc(QUERY, fields));
        calls.put("getFirstDoc(3)", a -> a.getFirstDoc(QUERY, fields, null));
        calls.put("getDocs", a -> a.getDocs(QUERY, fields));
        calls.put("getHitCount(1)", a -> a.getHitCount(QUERY));
        calls.put("getHitCount(2)", a -> a.getHitCount(QUERY, fqs));
        calls.put("getDocumentByPI", a -> a.getDocumentByPI("PPN1"));
        calls.put("getDocumentByIddoc", a -> a.getDocumentByIddoc("1"));
        calls.put("getDocumentByPIAndLogId", a -> a.getDocumentByPIAndLogId("PPN1", "LOG_0001"));
        calls.put("getIddocFromIdentifier", a -> a.getIddocFromIdentifier("PPN1"));
        calls.put("getIdentifierFromIddoc", a -> a.getIdentifierFromIddoc("1"));
        calls.put("getIddocByLogid", a -> a.getIddocByLogid("PPN1", "LOG_0001"));
        calls.put("getImageOwnerIddoc", a -> a.getImageOwnerIddoc("PPN1", 1));
        calls.put("searchFacetsAndStatistics(5)", a -> a.searchFacetsAndStatistics(QUERY, fqs, fields, 1, false));
        calls.put("searchFacetsAndStatistics(6)", a -> a.searchFacetsAndStatistics(QUERY, fqs, fields, 1, params, false));
        calls.put("searchFacetsAndStatistics(7)", a -> a.searchFacetsAndStatistics(QUERY, fqs, fields, 1, "p", params, false));
        calls.put("getHeatMap", a -> a.getHeatMap("WKT_COORDS", "[-90 -180 TO 90 180]", QUERY, "+DOCTYPE:DOCSTRCT", 3));
        calls.put("generateFilteredTagCloud", a -> a.generateFilteredTagCloud("MD_TITLE", ""));
        calls.put("getPage", a -> a.getPage("PPN1", 1));
        calls.put("getLabelValuesForFacetField", a -> a.getLabelValuesForFacetField("MD_X", "MD_Y", Set.of("a")));

        IndexAccess access = IndexAccess.filtered(null);
        for (Map.Entry<String, QueryCall> call : calls.entrySet()) {
            Mockito.clearInvocations(searchIndex);
            call.getValue().run(access);
            List<Invocation> invocations = Mockito.mockingDetails(searchIndex)
                    .getInvocations()
                    .stream()
                    .filter(inv -> !"checkReloadNeeded".equals(inv.getMethod().getName()))
                    .toList();
            assertEquals(1, invocations.size(), call.getKey() + " " + invocations);
            boolean hasCondition = Arrays.stream(invocations.get(0).getArguments())
                    .anyMatch(arg -> arg instanceof List<?> list && list.contains(condition));
            assertTrue(hasCondition, call.getKey());
        }
    }

    /**
     * Calls one query method of an {@link IndexAccess}.
     */
    @FunctionalInterface
    private interface QueryCall {
        void run(IndexAccess access) throws Exception;
    }

    @SuppressWarnings("unchecked")
    private List<String> captureHitCountFilterQueries() throws Exception {
        ArgumentCaptor<List<String>> captor = ArgumentCaptor.forClass(List.class);
        Mockito.verify(searchIndex).getHitCount(ArgumentMatchers.eq(QUERY), captor.capture());
        return captor.getValue();
    }

    private static HttpServletRequest newRequest(User user) {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("user", user);
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute(Mockito.anyString())).thenAnswer(inv -> attributes.get(inv.<String> getArgument(0)));
        Mockito.doAnswer(inv -> attributes.put(inv.getArgument(0), inv.getArgument(1)))
                .when(session)
                .setAttribute(Mockito.anyString(), Mockito.any());
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRemoteAddr()).thenReturn("203.0.113.7");
        Mockito.when(request.getSession(false)).thenReturn(session);
        Mockito.when(request.getSession()).thenReturn(session);
        return request;
    }

    /**
     * @see IndexAccess#searchFacetsAndStatistics(String,List,List,int,boolean)
     * @verifies reject filter queries that pass only after clean up
     */
    @Test
    void searchFacetsAndStatistics_shouldRejectFilterQueriesThatPassOnlyAfterCleanUp() throws Exception {
        IndexAccess access = IndexAccess.filtered(null);
        // The clean-up removes this join form, but the search index sends these filter queries as they are
        List<String> fqs = List.of("{!join to=PI from=PI_TOPSTRUCT}+DEFAULT:*");
        assertThrows(RejectedQueryException.class, () -> access.searchFacetsAndStatistics(QUERY, fqs, List.of("DC"), 1, false));
        Mockito.verify(searchIndex, Mockito.never())
                .searchFacetsAndStatistics(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt(), Mockito.anyBoolean());
        // The forms the application builds still pass
        access.searchFacetsAndStatistics(QUERY, List.of("{!cache=false}+DOCTYPE:DOCSTRCT"), List.of("DC"), 1, false);
    }

    /**
     * @see IndexAccess#escapeForNestedQuery(String)
     * @verifies escape backslashes and quotation marks
     */
    @Test
    void escapeForNestedQuery_shouldEscapeBackslashesAndQuotationMarks() {
        assertEquals("MD_TITLE:\\\"a\\\\b\\\"", IndexAccess.escapeForNestedQuery("MD_TITLE:\"a\\b\""));
    }

    /**
     * @see IndexAccess#escapeForNestedQuery(String)
     * @verifies return empty string if query null
     */
    @Test
    void escapeForNestedQuery_shouldReturnEmptyStringIfQueryNull() {
        assertEquals("", IndexAccess.escapeForNestedQuery(null));
    }

    /**
     * @see IndexAccess#unescapeNestedQuery(String)
     * @verifies reverse escape for nested query
     */
    @Test
    void unescapeNestedQuery_shouldReverseEscapeForNestedQuery() {
        for (String query : List.of("", "MD_TITLE:\"a \\\"b\\\" c\" a\\", "+(DEFAULT:x) _query_:\"{!join from=IDDOC to=IDDOC_OWNER}y\"")) {
            assertEquals(query, IndexAccess.unescapeNestedQuery(IndexAccess.escapeForNestedQuery(query)));
        }
    }

    /**
     * @see IndexAccess#unescapeNestedQuery(String)
     * @verifies reject other escaped characters and a trailing backslash
     */
    @Test
    void unescapeNestedQuery_shouldRejectOtherEscapedCharactersAndATrailingBackslash() {
        assertThrows(IllegalArgumentException.class, () -> IndexAccess.unescapeNestedQuery("MD_TITLE:a\\:b"));
        assertThrows(IllegalArgumentException.class, () -> IndexAccess.unescapeNestedQuery("MD_TITLE:a\\"));
    }
}
