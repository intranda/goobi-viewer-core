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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.search.query.SimpleQueryBuilder;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

class IndexAccessIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final Map<String, String> EDISMAX = Map.of("defType", "edismax", "uf", "* _query_", "qf", "DEFAULT");

    private static final String COLLECTION_QUERY = "+DC:" + IndexTestRecords.COLLECTION + " +ISWORK:true";
    private static final String IP_ONLY_QUERY = "+PI:" + IndexTestRecords.IP_ONLY;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        DataManager.getInstance().getLicenseTypeCache().invalidate();
    }

    /**
     * Returns a query that hides a join without access condition between two ranges whose unquoted bounds contain a quotation mark; the nested
     * query field and the opening brace are Unicode escapes.
     */
    private static String rangeBoundJoin(String term, String openRange) {
        String range = " +MD_TITLE:" + openRange + "a\" TO *]";
        return "+PI:" + IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER + range
                + " +\\u005fquery_:\\u007B!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:"
                + term + range;
    }

    /**
     * @see IndexAccess#getHitCount(String, List)
     * @verifies reject quotation marks in range bounds that hide a join
     */
    @Test
    void getHitCount_shouldRejectQuotationMarksInRangeBoundsThatHideAJoin() throws Exception {
        IndexAccess anonymous = IndexAccess.anonymous();
        List<String> accessFilter = List.of(anonymous.accessFilterQuery().trim());
        // Without the check the index finds the open work through its restricted chapter, and not through a term that matches nothing
        SolrSearchIndex index = DataManager.getInstance().getSearchIndex();
        assertEquals(1, index.getHitCount(rangeBoundJoin("Siegel", "["), accessFilter));
        assertEquals(0, index.getHitCount(rangeBoundJoin("Quatschwortxyz", "["), accessFilter));

        for (String openRange : List.of("[", "{")) {
            String query = rangeBoundJoin("Siegel", openRange);
            assertThrows(RejectedQueryException.class, () -> anonymous.getHitCount(query), query);
            assertThrows(RejectedQueryException.class, () -> anonymous.getHitCount("*:*", List.of(query)), query);
        }
        String singleRange = "+PI:" + IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER + " +MD_TITLE:[a\" TO *] +\\u005fquery_:x +MD_TITLE:\"y\"";
        assertThrows(RejectedQueryException.class, () -> anonymous.getHitCount(singleRange));
        // The extended dismax parser splits clauses at a quotation mark inside an unquoted bound, so it is rejected even without a join
        assertThrows(RejectedQueryException.class,
                () -> anonymous.getHitCount("+PI:" + IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER + " +MD_TITLE:[a\" TO *]"));
    }

    /**
     * Returns a query that hides a join without access condition behind a range whose unquoted bound ends at the given space character for this
     * check but not for the query parser.
     */
    private static String spaceInRangeBoundJoin(String term, String space) {
        return "+PI:" + IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER + " +MD_TITLE:[a" + space + "\"x TO *]"
                + " +\\u005fquery_:\\u007B!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:" + term + " +MD_TITLE:[a TO z\"]";
    }

    /**
     * @see IndexAccess#getHitCount(String, List)
     * @verifies reject whitespace of the query parser other than the plain space outside phrases
     */
    @Test
    void getHitCount_shouldRejectWhitespaceOfTheQueryParserOtherThanThePlainSpaceOutsidePhrases() throws Exception {
        IndexAccess anonymous = IndexAccess.anonymous();
        List<String> accessFilter = List.of(anonymous.accessFilterQuery().trim());
        // Without the check the index finds the open work through its restricted chapter, and not through a term that matches nothing
        SolrSearchIndex index = DataManager.getInstance().getSearchIndex();
        for (String space : List.of("\t", "\u3000")) {
            assertEquals(1, index.getHitCount(spaceInRangeBoundJoin("Siegel", space), accessFilter));
            assertEquals(0, index.getHitCount(spaceInRangeBoundJoin("Quatschwortxyz", space), accessFilter));
        }

        for (String space : List.of("\t", "\n", "\r", "\u3000")) {
            String query = spaceInRangeBoundJoin("Siegel", space);
            assertThrows(RejectedQueryException.class, () -> anonymous.getHitCount(query), query);
            assertThrows(RejectedQueryException.class, () -> anonymous.getHitCount("*:*", List.of(query)), query);
        }
        // In a phrase the character is part of the value
        assertEquals(1, anonymous.getHitCount("+PI:" + IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER + " -MD_TITLE:\"a\tb\""));
    }

    /**
     * @see IndexAccess#getHitCount(String, List)
     * @verifies read other space characters as term characters like the index
     */
    @Test
    void getHitCount_shouldReadOtherSpaceCharactersAsTermCharactersLikeTheIndex() throws Exception {
        IndexAccess anonymous = IndexAccess.anonymous();
        String pi = "+PI:" + IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
        // A no-break space does not split the term: the identifier with a no-break space in it is a different term
        assertEquals(1, anonymous.getHitCount(pi));
        assertEquals(0, anonymous.getHitCount("+PI:idxtest_offen\u00a0gesperrte_kinder"));
        // A value with a no-break space escaped by escapeQueryChars, as facet links write it
        assertEquals(0, anonymous.getHitCount(pi, List.of("+DC:" + ClientUtils.escapeQueryChars("idx\u00a0misch"))));
        // A backslash in a quoted range bound is rejected: the standard and the extended dismax parser end the bound at different places
        String backslashBound = pi + " +MD_TITLE:[\"a\\\\\" TO *] \" TO *]";
        assertTrue(DataManager.getInstance().getSearchIndex().getHitCount(backslashBound) >= 0);
        assertThrows(RejectedQueryException.class, () -> anonymous.getHitCount(backslashBound));
    }

    /**
     * @see IndexAccess#search(String,int,int,List,List,List,List,Map)
     * @verifies reject regular expressions and other space characters in range bounds for both query parsers
     */
    @Test
    void search_shouldRejectRegularExpressionsAndOtherSpaceCharactersInRangeBoundsForBothQueryParsers() throws Exception {
        IndexAccess anonymous = IndexAccess.anonymous();
        List<String> accessFilter = List.of(anonymous.accessFilterQuery().trim());
        SolrSearchIndex index = DataManager.getInstance().getSearchIndex();
        String pi = "+PI:" + IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER + " ";
        String regex = pi + "MD_TITLE:/[ \"x]/ +{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:%s MD_TITLE:/[\"]/";
        String rangeSpace = pi + "+MD_TITLE:[a%2$sTO%2$s\"x \"] +_query_:\\u007B!join\\u0020from=PI_TOPSTRUCT\\u0020to=PI\\u007DMD_TITLE\\u003A%1$s"
                + " +MD_TITLE:[a TO z\"]";
        // Without the check both parsers find the open work through its restricted chapter, and not through a term that matches nothing
        assertEquals(1, index.getHitCount(String.format(regex, "Siegel"), accessFilter));
        assertEquals(0, index.getHitCount(String.format(regex, "Quatschwortxyz"), accessFilter));
        assertEquals(1, hits(index.search(String.format(regex, "Siegel"), 0, 0, null, null, null, accessFilter, EDISMAX)));
        assertEquals(1, hits(index.search(String.format(rangeSpace, "Siegel", "\f"), 0, 0, null, null, null, accessFilter, EDISMAX)));
        assertEquals(0, hits(index.search(String.format(rangeSpace, "Quatschwortxyz", "\f"), 0, 0, null, null, null, accessFilter, EDISMAX)));

        List<String> queries = new ArrayList<>(List.of(String.format(regex, "Siegel"), "MD_TITLE:/sieg.*/", "MD_TITLE:/sieg"));
        for (String space : List.of("\f", "\013", " ", " ")) {
            queries.add(String.format(rangeSpace, "Siegel", space));
        }
        for (String query : queries) {
            for (Map<String, String> params : List.of(Map.<String, String> of(), EDISMAX)) {
                assertThrows(RejectedQueryException.class, () -> anonymous.search(query, 0, 0, null, null, null, null, params), query);
                assertThrows(RejectedQueryException.class, () -> anonymous.search("*:*", 0, 0, null, null, null, List.of(query), params),
                        query);
            }
        }
    }

    /**
     * @see IndexAccess#search(String,int,int,List,List,List,List,Map)
     * @verifies run a simple search with a slash inside a term
     */
    @Test
    void search_shouldRunASimpleSearchWithASlashInsideATerm() throws Exception {
        IndexAccess anonymous = IndexAccess.anonymous();
        String query = SimpleQueryBuilder.builder()
                .withSearchFilter(SearchHelper.SEARCH_FILTER_ALL)
                .withFuzzySearchEnabled(false)
                .withSearchTerms(new HashMap<>())
                .build()
                .build("Band 1/2")
                .getInternalQuery();
        assertTrue(query.contains("1\\/2"), query);
        String finalQuery = SearchHelper.buildFinalQuery(anonymous, query, true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        assertNotNull(anonymous.search(finalQuery, 0, 10, null, null, null, null, SearchHelper.generateQueryParams(query)));
        assertNotNull(anonymous.search(finalQuery, 0, 10, null, null, null, null, Map.of()));
    }

    private static long hits(QueryResponse response) {
        return response.getResults().getNumFound();
    }

    /**
     * @see IndexAccess#getHitCount(String)
     * @verifies count only open works anonymously
     */
    @Test
    void getHitCount_shouldCountOnlyOpenWorksAnonymously() throws Exception {
        long anonymous = IndexAccess.anonymous().getHitCount(COLLECTION_QUERY);
        long unrestricted = IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).getHitCount(COLLECTION_QUERY);

        assertTrue(anonymous > 0, "anonymous: " + anonymous);
        assertTrue(anonymous < unrestricted, "anonymous: " + anonymous + ", unrestricted: " + unrestricted);
        assertEquals(0, IndexAccess.anonymous().getHitCount(COLLECTION_QUERY + " " + IP_ONLY_QUERY));
        assertEquals(1, IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).getHitCount(COLLECTION_QUERY + " " + IP_ONLY_QUERY));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies find no works for query whose terms analyse to nothing
     */
    @Test
    void aggregatedQuery_shouldFindNoWorksForQueryWhoseTermsAnalyseToNothing() throws Exception {
        IndexAccess index = IndexAccess.anonymous();

        assertTrue(index.getHitCount(index.aggregatedQuery(COLLECTION_QUERY, false)) > 0);
        assertEquals(0, index.getHitCount(index.aggregatedQuery("DEFAULT:(@)", false)));
        assertEquals(0, index.getHitCount(index.aggregatedQuery("DEFAULT:(@)", true)));
    }

    /**
     * @see IndexAccess#getFirstDoc(String, List)
     * @verifies not return restricted work anonymously
     */
    @Test
    void getFirstDoc_shouldNotReturnRestrictedWorkAnonymously() throws Exception {
        assertNull(IndexAccess.anonymous().getFirstDoc(IP_ONLY_QUERY, List.of(SolrConstants.PI)));
        assertNull(IndexAccess.filtered().getFirstDoc(IP_ONLY_QUERY, List.of(SolrConstants.PI)));
    }

    /**
     * @see IndexAccess#getFirstDoc(String, List)
     * @verifies return restricted work unrestricted
     */
    @Test
    void getFirstDoc_shouldReturnRestrictedWorkUnrestricted() throws Exception {
        assertNotNull(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getFirstDoc(IP_ONLY_QUERY, List.of(SolrConstants.PI)));
    }
}
