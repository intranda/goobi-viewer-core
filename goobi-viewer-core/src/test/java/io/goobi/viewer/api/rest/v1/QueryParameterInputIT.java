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
package io.goobi.viewer.api.rest.v1;

import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_STATISTICS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LIST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RSS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RSS_JSON;
import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH;
import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH_EXPORT_FORMAT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH_EXPORT_XML;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.v1.index.IndexResource;
import io.goobi.viewer.api.rest.v1.records.RSSResource;
import io.goobi.viewer.api.rest.v1.records.RecordsListResource;
import io.goobi.viewer.api.rest.v1.search.SearchResultResource;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.search.FacetItem;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the endpoints taking a client query in the {@code query} parameter reject local parameters and accept plain queries.
 */
class QueryParameterInputIT extends AbstractCharacterizationRestTest {

    private static final String JOIN = "{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel";
    private static final String NESTED = "_query_:\"{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel\"";
    private static final String PLAIN = "PI:" + OPEN_WORK_RESTRICTED_CHAPTER;
    private static final String DATE_RANGE = SolrConstants.CALENDAR_DAY + ":[19010301 TO 19010304]";
    /** Collection of the work with the restricted chapter. */
    private static final String OPEN_WORK_COLLECTION = "idxmisch";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN_WORK_RESTRICTED_CHAPTER, ISSUE_1901_03_01, ISSUE_1901_03_04));
    }

    /**
     * Sends a GET request with the given query, URL-encoded the way a browser sends it, and returns status and body.
     */
    private String[] get(String path, String query) {
        URI uri = URI.create(target(path).getUri().toString() + "?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
        try (Response response = client().target(uri).request().get()) {
            return new String[] { String.valueOf(response.getStatus()), response.readEntity(String.class) };
        }
    }

    /**
     * Sends a GET request with the given query and facet parameter, both URL-encoded, and returns status and body.
     */
    private String[] get(String path, String query, String facetParameter, String facets) {
        URI uri = URI.create(target(path).getUri().toString() + "?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8) + "&"
                + facetParameter + "=" + URLEncoder.encode(facets, StandardCharsets.UTF_8));
        try (Response response = client().target(uri).request().get()) {
            return new String[] { String.valueOf(response.getStatus()), response.readEntity(String.class) };
        }
    }

    /**
     * Checks that facet links with a join as field are ignored: excluding them does not remove the work, while excluding its collection does.
     */
    private void assertIgnoresFacetsWithQuerySyntax(String path, String facetParameter, String workMarker) {
        for (String facets : List.of(JOIN, FacetItem.EXCLUDE_PREFIX + JOIN, FacetItem.EXCLUDE_PREFIX + NESTED)) {
            String[] answer = get(path, PLAIN, facetParameter, facets);
            assertEquals("200", answer[0], path + " " + facets + ": " + answer[1]);
            assertTrue(answer[1].contains(workMarker), facets + ": " + answer[1]);
        }
        String[] control = get(path, PLAIN, facetParameter, FacetItem.EXCLUDE_PREFIX + SolrConstants.DC + ":" + OPEN_WORK_COLLECTION);
        assertEquals("200", control[0], control[1]);
        assertFalse(control[1].contains(workMarker), control[1]);
    }

    private void assertRejectsLocalParameters(String path) {
        for (String query : List.of(JOIN, NESTED)) {
            String[] answer = get(path, query);
            assertEquals("400", answer[0], path + " " + query + ": " + answer[1]);
            assertTrue(answer[1].contains("Query syntax not allowed"), answer[1]);
        }
        String[] answer = get(path, PLAIN);
        assertEquals("200", answer[0], path + ": " + answer[1]);
    }

    /**
     * @see IndexResource#getStatistics(String)
     * @verifies reject local parameters in query
     */
    @Test
    void getStatistics_shouldRejectLocalParametersInQuery() {
        assertRejectsLocalParameters(urls.path(INDEX, INDEX_STATISTICS).build());
    }

    /**
     * @see RSSResource#getRssFeed(String, String, Integer, String, String, String, Boolean)
     * @verifies reject local parameters in query
     */
    @Test
    void getRssFeed_shouldRejectLocalParametersInQuery() {
        assertRejectsLocalParameters(urls.path(RECORDS_RSS).build());
    }

    /**
     * @see RSSResource#getRssFeed(String, String, Integer, String, String, String, Boolean)
     * @verifies ignore facet links whose field carries query syntax
     */
    @Test
    void getRssFeed_shouldIgnoreFacetLinksWhoseFieldCarriesQuerySyntax() {
        assertIgnoresFacetsWithQuerySyntax(urls.path(RECORDS_RSS).build(), "facets", "/object/" + OPEN_WORK_RESTRICTED_CHAPTER + "/");
    }

    /**
     * @see SearchResultResource#getSearchResultsAsXml(String, String, int)
     * @verifies ignore facet links whose field carries query syntax
     */
    @Test
    void getSearchResultsAsXml_shouldIgnoreFacetLinksWhoseFieldCarriesQuerySyntax() {
        assertIgnoresFacetsWithQuerySyntax(urls.path(SEARCH, SEARCH_EXPORT_XML).build(), "activeFacetString", OPEN_WORK_RESTRICTED_CHAPTER);
    }

    /**
     * @see RSSResource#getRssFeed(String, String, Integer, String, String, String, Boolean)
     * @verifies accept date item form of earlier versions
     */
    @Test
    void getRssFeed_shouldAcceptDateItemFormOfEarlierVersions() {
        String legacy = "(+(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}" + DATE_RANGE + "\"))";
        String[] legacyAnswer = get(urls.path(RECORDS_RSS).build(), legacy);
        assertEquals("200", legacyAnswer[0], legacyAnswer[1]);
        assertTrue(legacyAnswer[1].contains("/object/" + ISSUE_1901_03_01 + "/"), legacyAnswer[1]);
        assertTrue(legacyAnswer[1].contains("/object/" + ISSUE_1901_03_04 + "/"), legacyAnswer[1]);
        String altered = "(+(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}" + DATE_RANGE + " OR PI:*\"))";
        assertEquals("400", get(urls.path(RECORDS_RSS).build(), altered)[0]);
    }

    /**
     * @see RSSResource#getRssJsonFeed(String, String, Integer, String, String, String, Boolean)
     * @verifies reject local parameters in query
     */
    @Test
    void getRssJsonFeed_shouldRejectLocalParametersInQuery() {
        assertRejectsLocalParameters(urls.path(RECORDS_RSS, RECORDS_RSS_JSON).build());
    }

    /**
     * @see SearchResultResource#getSearchResultsAsXml(String, String, int)
     * @verifies reject local parameters in query
     */
    @Test
    void getSearchResultsAsXml_shouldRejectLocalParametersInQuery() {
        assertRejectsLocalParameters(urls.path(SEARCH, SEARCH_EXPORT_XML).build());
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies reject local parameters in query
     */
    @Test
    void getSearchResultsAsFormat_shouldRejectLocalParametersInQuery() {
        assertRejectsLocalParameters(urls.path(SEARCH, SEARCH_EXPORT_FORMAT).params("csv").build());
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies reject local parameters in query
     */
    @Test
    void listManifests_shouldRejectLocalParametersInQuery() {
        assertRejectsLocalParameters(urls.path(RECORDS_LIST).build());
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies answer a query the index cannot run with a fixed message
     */
    @Test
    void listManifests_shouldAnswerAQueryTheIndexCannotRunWithAFixedMessage() {
        String[] answer = get(urls.path(RECORDS_LIST).build(), "YEAR:[Siegelxyz TO 1900]");
        assertEquals("400", answer[0], answer[1]);
        assertTrue(answer[1].contains("Invalid query parameters"), answer[1]);
        assertFalse(answer[1].contains("Siegelxyz"), answer[1]);
        assertFalse(answer[1].contains(SolrConstants.ACCESSCONDITION), answer[1]);
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies answer other index errors with 500 and a fixed message
     */
    @Test
    void listManifests_shouldAnswerOtherIndexErrorsWith500AndAFixedMessage() {
        SolrSearchIndex realIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex failingIndex = Mockito.mock(SolrSearchIndex.class, Mockito.withSettings().spiedInstance(realIndex).defaultAnswer(call -> {
            if (call.getMethod().getName().startsWith("search")) {
                throw new PresentationException("Index failure Quatschwortxyz " + SolrConstants.ACCESSCONDITION);
            }
            return call.callRealMethod();
        }));
        DataManager.getInstance().injectSearchIndex(failingIndex);
        try {
            String[] answer = get(urls.path(RECORDS_LIST).build(), "MD_TITLE:x");
            assertEquals("500", answer[0], answer[1]);
            assertTrue(answer[1].contains("The records could not be listed"), answer[1]);
            assertFalse(answer[1].contains("Quatschwortxyz"), answer[1]);
            assertFalse(answer[1].contains(SolrConstants.ACCESSCONDITION), answer[1]);
        } finally {
            DataManager.getInstance().injectSearchIndex(realIndex);
        }
    }
}
