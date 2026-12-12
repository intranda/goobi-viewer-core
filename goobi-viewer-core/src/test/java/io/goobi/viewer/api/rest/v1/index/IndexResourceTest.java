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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.ServerQuerySignature;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

class IndexResourceTest extends AbstractTest {

    private static final String REGION = "[\"-180 -90\" TO \"180 90\"]";

    private SolrSearchIndex previousIndex;
    private SolrSearchIndex searchIndex;
    private IndexResource resource;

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

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRemoteAddr()).thenReturn("8.8.8.8");
        resource = new IndexResource();
        FieldUtils.writeField(resource, "servletRequest", request, true);
        FieldUtils.writeField(resource, "servletResponse", Mockito.mock(HttpServletResponse.class), true);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    /**
     * @see IndexResource#getHeatmap(String, String, String, String, Integer, String, String)
     * @verifies rebuild every aggregation join with the access condition
     */
    @Test
    void getHeatmap_shouldRebuildEveryAggregationJoinWithTheAccessCondition() throws Exception {
        String condition = IndexAccess.anonymous().accessFilterQuery();
        assertTrue(StringUtils.isNotBlank(condition));
        String prefix = IndexAccess.AGGREGATION_QUERY_PREFIX;
        List<String> queries = List.of(prefix + "+DC:foo", " " + prefix + "+DC:foo", "+DC:foo " + prefix + "+DC:bar");
        for (String query : queries) {
            Mockito.reset(searchIndex);

            resource.getHeatmap("WKT_COORDS", REGION, query, "", 1, ServerQuerySignature.sign(query), null);

            ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
            Mockito.verify(searchIndex)
                    .getHeatMap(ArgumentMatchers.eq("WKT_COORDS"), ArgumentMatchers.eq(REGION), queryCaptor.capture(),
                            ArgumentMatchers.<List<String>> any(), ArgumentMatchers.eq(1));
            String sent = queryCaptor.getValue();
            assertTrue(sent.startsWith(IndexAccess.AGGREGATION_QUERY_PREFIX), sent);
            assertEquals(1, StringUtils.countMatches(sent, IndexAccess.AGGREGATION_QUERY_PREFIX), sent);
            assertTrue(sent.contains(condition), sent);
        }
    }

    /**
     * @see IndexResource#getHeatmap(String, String, String, String, Integer, String, String)
     * @verifies answer a query Solr rejects without repeating it
     */
    @Test
    void getHeatmap_shouldAnswerAQuerySolrRejectsWithoutRepeatingIt() throws Exception {
        String query = "MD_TITLE:(Siegel";
        Mockito.when(searchIndex.getHeatMap(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(),
                ArgumentMatchers.<List<String>> any(), ArgumentMatchers.any()))
                .thenThrow(new IndexUnreachableException("org.apache.solr.search.SyntaxError: Cannot parse '" + query + "'"));

        IllegalRequestException e =
                assertThrows(IllegalRequestException.class, () -> resource.getHeatmap("WKT_COORDS", REGION, query, "", 1, null, null));
        assertEquals("Invalid Solr field or query", e.getMessage());
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies answer a query that cannot be run without the message of the index
     */
    @Test
    void getRecordsForQuery_shouldAnswerAQueryThatCannotBeRunWithoutTheMessageOfTheIndex() throws Exception {
        Mockito.when(searchIndex.search(ArgumentMatchers.any(), ArgumentMatchers.anyInt(), ArgumentMatchers.anyInt(), ArgumentMatchers.any(),
                ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any()))
                .thenThrow(new PresentationException("Bad query: MD_TITLE:Siegel +(ACCESSCONDITION:\"restricted\")"));
        RecordsRequestParameters params = new RecordsRequestParameters();
        params.setQuery("MD_TITLE:Siegel");

        IllegalRequestException e = assertThrows(IllegalRequestException.class, () -> resource.getRecordsForQuery(params));
        assertEquals("Invalid query", e.getMessage());
    }

    private String sentHeatmapQuery() throws Exception {
        ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(searchIndex)
                .getHeatMap(ArgumentMatchers.eq("WKT_COORDS"), ArgumentMatchers.eq(REGION), queryCaptor.capture(),
                        ArgumentMatchers.<List<String>> any(), ArgumentMatchers.eq(1));
        return queryCaptor.getValue();
    }

    /**
     * Returns a date item in the form the search builds it for an anonymous requester (see SearchHelper#buildFinalQuery).
     */
    private static String dateItemQuery() {
        String dateClause = "CALENDAR_DAY:[19950101 TO 19951231]";
        return "+(" + dateClause + " " + IndexAccess.anonymous().joinQuery("IDDOC", "IDDOC_OWNER", dateClause) + ")";
    }

    /**
     * @see IndexResource#getHeatmap(String, String, String, String, Integer, String, String)
     * @verifies accept signed server expressions
     */
    @Test
    void getHeatmap_shouldAcceptSignedServerExpressions() throws Exception {
        String dateQuery = dateItemQuery();
        assertTrue(dateQuery.contains("_query_:"), dateQuery);
        String facetQuery = "+(*:* -" + IndexAccess.anonymous().joinQuery("PI_TOPSTRUCT", "PI", "DC:a") + ")";

        resource.getHeatmap("WKT_COORDS", REGION, dateQuery, facetQuery, 1, ServerQuerySignature.sign(dateQuery),
                ServerQuerySignature.sign(facetQuery));

        assertTrue(sentHeatmapQuery().contains("{!join from=IDDOC to=IDDOC_OWNER}"));

        // A signed join without the access condition of the requester is not sent
        String joinWithoutCondition = "+(*:* -_query_:\"{!join from=PI_TOPSTRUCT to=PI}(DC:a)\")";
        assertThrows(IllegalRequestException.class, () -> resource.getHeatmap("WKT_COORDS", REGION, dateQuery, joinWithoutCondition, 1,
                ServerQuerySignature.sign(dateQuery), ServerQuerySignature.sign(joinWithoutCondition)));
    }

    /**
     * @see IndexResource#getHeatmap(String, String, String, String, Integer, String, String)
     * @verifies reject unsigned or altered expressions with local parameters
     */
    @Test
    void getHeatmap_shouldRejectUnsignedOrAlteredExpressionsWithLocalParameters() {
        String signed = IndexAccess.AGGREGATION_QUERY_PREFIX + "+DC:foo";
        String signature = ServerQuerySignature.sign(signed);
        String altered = IndexAccess.AGGREGATION_QUERY_PREFIX + "+DC:foo {!join from=DOCTYPE to=DOCTYPE}x";
        String dateQuery = dateItemQuery();

        assertBadRequest(() -> resource.getHeatmap("WKT_COORDS", REGION, altered, "", 1, signature, null));
        assertBadRequest(() -> resource.getHeatmap("WKT_COORDS", REGION, signed, "", 1, null, null));
        assertBadRequest(() -> resource.getHeatmap("WKT_COORDS", REGION, dateQuery, "", 1, null, null));
        assertBadRequest(() -> resource.getHeatmap("WKT_COORDS", REGION, "*:*", signed, 1, null, null));
        assertBadRequest(() -> resource.getHeatmap("WKT_COORDS", REGION, "*:*", altered, 1, null, signature));
        Mockito.verifyNoInteractions(searchIndex);
    }

    /**
     * @see IndexResource#getHeatmap(String, String, String, String, Integer, String, String)
     * @verifies accept unsigned plain queries
     */
    @Test
    void getHeatmap_shouldAcceptUnsignedPlainQueries() throws Exception {
        resource.getHeatmap("WKT_COORDS", REGION, "MD_TITLE:\"{Heft 3}\" Titel: Band 2!", "DC:a", 1, null, null);

        String sent = sentHeatmapQuery();
        assertTrue(sent.contains("Heft 3") && sent.contains("Titel: Band 2!"), sent);
    }

    /**
     * @see IndexResource#getGeoJsonResuls(String, String, String, String, String, String, String, String)
     * @verifies reject unsigned expressions with local parameters
     */
    @Test
    void getGeoJsonResuls_shouldRejectUnsignedExpressionsWithLocalParameters() {
        String join = IndexAccess.AGGREGATION_QUERY_PREFIX + "+DC:foo";
        assertBadRequest(() -> resource.getGeoJsonResuls("WKT_COORDS", REGION, join, "", null, null, null, null));
        assertBadRequest(() -> resource.getGeoJsonResuls("WKT_COORDS", REGION, "*:*", join, null, null, null, null));
        Mockito.verifyNoInteractions(searchIndex);
    }

    private static void assertBadRequest(Executable call) {
        IllegalRequestException e = assertThrows(IllegalRequestException.class, call);
        assertEquals(QueryInput.MESSAGE, e.getMessage());
    }
}
