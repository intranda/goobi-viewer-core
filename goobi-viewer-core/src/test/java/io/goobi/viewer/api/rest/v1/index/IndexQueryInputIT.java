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

import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_QUERY;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_SPATIAL_HEATMAP;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_SPATIAL_SEARCH;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_COINED_WORD;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.model.maps.SolrFeatureSet;
import io.goobi.viewer.model.search.Search;
import io.goobi.viewer.model.search.SearchQueryItem;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.ServerQuerySignature;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the index endpoints reject local parameters in client queries and accept the expressions the server built for the map.
 */
class IndexQueryInputIT extends AbstractCharacterizationRestTest {

    private static final int MAX_COUNT = 200;

    /** Title word of the restricted chapter of {@link IndexTestRecords#OPEN_WORK_RESTRICTED_CHAPTER}. */
    private static final String RESTRICTED_CHAPTER_TITLE_TERM = "Siegel";

    /** Word that occurs nowhere in the test index. */
    private static final String CONTROL_TERM = "Quatschwortxyz";

    /** Internal placeholder of the query sanitizer for the joins it keeps. */
    private static final String SANITIZER_PLACEHOLDER = " WLP0\u0000";

    @BeforeAll
    void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, OPEN_WORK_RESTRICTED_CHAPTER, IP_ONLY));
    }

    private Response postQuery(String query) {
        return postQuery(query, false);
    }

    private Response postQuery(String query, boolean aggregateAndBoost) {
        RecordsRequestParameters params = new RecordsRequestParameters();
        params.setQuery(query);
        params.setIncludeChildHits(aggregateAndBoost);
        params.setBoostTopLevelDocstructs(aggregateAndBoost);
        params.setCount(MAX_COUNT);
        params.setResultFields(List.of(SolrConstants.PI, SolrConstants.PI_TOPSTRUCT));
        return target(urls.path(INDEX, INDEX_QUERY).build())
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.entity(params, MediaType.APPLICATION_JSON));
    }

    /**
     * Returns the records the aggregated query finds, or an empty set if the index access rejects the query.
     */
    private Set<String> queryPisUnlessRejected(String query) {
        try (Response response = postQuery(query, true)) {
            if (response.getStatus() == 400) {
                assertTrue(response.readEntity(String.class).contains(QueryInput.MESSAGE));
                return Set.of();
            }
        }
        return queryPis(query, true);
    }

    private Set<String> queryPis(String query) {
        return queryPis(query, false);
    }

    private Set<String> queryPis(String query, boolean aggregateAndBoost) {
        try (Response response = postQuery(query, aggregateAndBoost)) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            JSONArray docs = new JSONObject(entity).getJSONArray("docs");
            Set<String> pis = new HashSet<>();
            for (int i = 0; i < docs.length(); i++) {
                JSONObject doc = docs.getJSONObject(i);
                pis.add(doc.optString(SolrConstants.PI_TOPSTRUCT, doc.optString(SolrConstants.PI)));
            }
            return pis;
        }
    }

    private int queryStatus(String query) {
        try (Response response = postQuery(query)) {
            String entity = response.readEntity(String.class);
            if (response.getStatus() == 400) {
                assertTrue(entity.contains("Query syntax not allowed"), entity);
            }
            return response.getStatus();
        }
    }

    /**
     * Sends a GET request with the given raw (already URL-encoded) query string, the way the map scripts build their URLs.
     */
    private int rawGet(String path, String rawQueryString) {
        URI uri = URI.create(target(path).getUri().toString() + "?" + rawQueryString);
        try (Response response = client().target(uri).request().accept(MediaType.APPLICATION_JSON).get()) {
            response.readEntity(String.class);
            return response.getStatus();
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies reject local parameters
     */
    @Test
    void getRecordsForQuery_shouldRejectLocalParameters() {
        assertTrue(queryPis("FULLTEXT:" + TOKEN_COINED_WORD).contains(OPEN));
        assertEquals(Set.of(), queryPis("PI:" + IP_ONLY));
        assertEquals(Set.of(), queryPis("FULLTEXT:" + TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK));

        assertEquals(400, queryStatus(SANITIZER_PLACEHOLDER + "FULLTEXT:" + TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK));
        assertEquals(400, queryStatus(SANITIZER_PLACEHOLDER + "FULLTEXT:" + TOKEN_COINED_WORD));
        assertEquals(400, queryStatus("{!join from=PI_TOPSTRUCT to=PI}FULLTEXT:" + TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK));
        assertEquals(400, queryStatus("_query_:\"{!join from=PI_TOPSTRUCT to=PI}PI:" + IP_ONLY + "\""));
        for (String escaped : List.of("_quer\\y_:\"{\\!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"",
                "DC:x OR _quer\\y_:\"{\\!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"",
                "\\u005fquery_:\"\\u007b!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"",
                "_va\\l_:\"query({\\!join from=PI_TOPSTRUCT to=PI v=DOCTYPE:PAGE})\"", "\\\\u005fquery_:\"x\"")) {
            assertEquals(400, queryStatus(escaped), escaped);
        }

        assertEquals(200, queryStatus("MD_TITLE:\"{Heft 3}\""));
        assertEquals(200, queryStatus("\"Titel: Band 2!\""));
        assertEquals(200, queryStatus("\"a \\\"b\\\" c\""));
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies reject macros in a query with child hits
     */
    @Test
    void getRecordsForQuery_shouldRejectMacrosInAQueryWithChildHits() {
        for (String term : List.of(RESTRICTED_CHAPTER_TITLE_TERM, CONTROL_TERM)) {
            for (String query : List.of(
                    "PI:" + OPEN_WORK_RESTRICTED_CHAPTER + " {${x}!join from=PI_TOPSTRUCT to=PI_TOPSTRUCT}${x }MD_TITLE:" + term,
                    "PI:" + OPEN_WORK_RESTRICTED_CHAPTER + " {$\\{x}!join from=PI_TOPSTRUCT to=PI_TOPSTRUCT}MD_TITLE:" + term,
                    "MD_TITLE:\"${x:\"} " + term + "\"")) {
                try (Response response = postQuery(query, true)) {
                    String entity = response.readEntity(String.class);
                    assertEquals(400, response.getStatus(), query);
                    assertTrue(entity.contains(QueryInput.MESSAGE), entity);
                }
            }
        }
        // A dollar sign and braces that do not form a macro opener stay accepted
        assertTrue(queryPis("PI:" + OPEN_WORK_RESTRICTED_CHAPTER + " OR MD_TITLE:\"Preis $ {5}\"", true).contains(OPEN_WORK_RESTRICTED_CHAPTER));
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies keep client text inside the embedded aggregation join
     */
    @Test
    void getRecordsForQuery_shouldKeepClientTextInsideTheEmbeddedAggregationJoin() {
        // Backslashes before a quotation mark must not close the nested query literal around the client text
        // (the index access also rejects the quotation mark directly after the escaped backslash, which is an equally safe outcome)
        String probe = "MD_TITLE:a\\\\( MD_TITLE:%s) MD_TITLE:x\\\\\\\\\" OR y\\\\\"";
        Set<String> found = queryPisUnlessRejected(probe.formatted(RESTRICTED_CHAPTER_TITLE_TERM));
        assertFalse(found.contains(OPEN_WORK_RESTRICTED_CHAPTER), found.toString());
        assertFalse(queryPisUnlessRejected(probe.formatted(CONTROL_TERM)).contains(OPEN_WORK_RESTRICTED_CHAPTER));
        // The same text without the quotation mark after the backslash reaches the index and stays inside the join
        String quoteAfterSpace = "MD_TITLE:a\\\\( MD_TITLE:%s) MD_TITLE:x\\\\\\\\ \"OR y\"";
        assertFalse(queryPis(quoteAfterSpace.formatted(RESTRICTED_CHAPTER_TITLE_TERM), true).contains(OPEN_WORK_RESTRICTED_CHAPTER));
        // The same search with a correct join does not find the work either: only the chapter matches
        assertFalse(queryPis("MD_TITLE:" + RESTRICTED_CHAPTER_TITLE_TERM, true).contains(OPEN_WORK_RESTRICTED_CHAPTER));
        assertTrue(queryPis("FULLTEXT:\"" + TOKEN_COINED_WORD + "\"", true).contains(OPEN));
    }

    /**
     * @see SearchBean#getFinalSolrQuerySignature()
     * @verifies sign the query that the map endpoints receive
     */
    @Test
    void getFinalSolrQuerySignature_shouldSignTheQueryThatTheMapEndpointsReceive() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("01.01.1995");
        item.setValue2("31.12.1995");
        Search search = new Search();
        search.setQuery("+(DEFAULT:" + TOKEN_COINED_WORD + " " + item.generateQuery(new HashSet<>(), false, false) + ")");
        SearchBean searchBean = new SearchBean();
        searchBean.setCurrentSearch(search);
        String finalQuery = searchBean.getFinalSolrQuery();
        assertTrue(finalQuery.contains("_query_:") && finalQuery.startsWith("{!join"), finalQuery);

        String heatmap = urls.path(INDEX, INDEX_SPATIAL_HEATMAP).params("WKT_COORDS").build();
        String features = urls.path(INDEX, INDEX_SPATIAL_SEARCH).params("WKT_COORDS").build();
        // Same composition as viewerJS.geoMap.leafletSolrHeatmap: the rendered, already encoded query plus the encoded signature
        String signed = "query=" + searchBean.getFinalSolrQueryEscaped() + "&querySignature=" + encode(searchBean.getFinalSolrQuerySignature());
        assertEquals(200, rawGet(heatmap, "gridLevel=1&" + signed));
        assertEquals(200, rawGet(features, signed));

        // Same form as the advanced search negation filter: the join carries the access condition of the requester
        String combined = "+(DC:a) +(*:* -" + IndexAccess.filtered().joinQuery(SolrConstants.PI_TOPSTRUCT, SolrConstants.PI, "DC:b") + ")";
        String withFacetQuery = "query=" + encode("*:*") + "&facetQuery=" + encode(combined) + "&facetQuerySignature="
                + encode(ServerQuerySignature.sign(combined));
        assertEquals(200, rawGet(heatmap, "gridLevel=1&" + withFacetQuery));
        String withoutCondition = "+(DC:a) +(*:* -_query_:\"{!join from=PI_TOPSTRUCT to=PI}(DC:b)\")";
        assertEquals(400, rawGet(heatmap, "gridLevel=1&query=" + encode("*:*") + "&facetQuery=" + encode(withoutCondition)
                + "&facetQuerySignature=" + encode(ServerQuerySignature.sign(withoutCondition))));

        assertEquals(400, rawGet(heatmap, "gridLevel=1&query=" + searchBean.getFinalSolrQueryEscaped()));
        assertEquals(400, rawGet(features, "query=" + searchBean.getFinalSolrQueryEscaped() + "+OR+*%3A*&querySignature="
                + encode(searchBean.getFinalSolrQuerySignature())));
        assertEquals(400, rawGet(heatmap, "gridLevel=1&query=*%3A*&facetQuery=" + encode(combined)));
    }

    /**
     * @see SolrFeatureSet#getSolrQuerySignature()
     * @verifies sign the query that the map endpoints receive
     */
    @Test
    void getSolrQuerySignature_shouldSignTheQueryThatTheMapEndpointsReceive() {
        SolrFeatureSet featureSet = new SolrFeatureSet();
        // A CMS query with a nested join and characters that the critical URL escaping replaces (backslash, slash, plus)
        featureSet.setSolrQuery("+(DC:a\\/b) _query_:\"{!join from=PI_TOPSTRUCT to=PI}+DC:x\"");

        String heatmap = urls.path(INDEX, INDEX_SPATIAL_HEATMAP).params("WKT_COORDS").build();
        String features = urls.path(INDEX, INDEX_SPATIAL_SEARCH).params("WKT_COORDS").build();
        String signed = "query=" + featureSet.getSolrQueryEncoded() + "&querySignature=" + encode(featureSet.getSolrQuerySignature());
        assertEquals(200, rawGet(heatmap, "gridLevel=1&" + signed));
        assertEquals(200, rawGet(features, signed));
        assertEquals(400, rawGet(heatmap, "gridLevel=1&query=" + featureSet.getSolrQueryEncoded()));
    }
}
