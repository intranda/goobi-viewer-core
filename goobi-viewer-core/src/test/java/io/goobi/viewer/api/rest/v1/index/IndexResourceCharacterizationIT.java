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
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_STATISTICS;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_PAGE_3_ORDER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_FULLTEXT;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_COINED_WORD;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_OPEN_CHAPTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the query and statistics endpoints of the index resource per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
class IndexResourceCharacterizationIT extends AbstractCharacterizationRestTest {

    private static final String COLLECTION_QUERY = "+DC:" + IndexTestRecords.COLLECTION + " +" + SolrConstants.ISWORK + ":true";
    private static final String YEAR_QUERY = "+PI:(" + OPEN + " " + RANK_TITLE + " " + RANK_FULLTEXT + ")";
    private static final List<String> WORKS_BY_YEAR = List.of(OPEN, RANK_TITLE, RANK_FULLTEXT);
    private static final int MAX_COUNT = 50;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, OPEN_WORK_RESTRICTED_CHAPTER, IP_ONLY, ISSUE_1901_03_02, ISSUE_1902_01_02, NEWSPAPER_GROUP,
                RANK_TITLE, RANK_FULLTEXT));
    }

    private static RecordsRequestParameters params(String query) {
        RecordsRequestParameters params = new RecordsRequestParameters();
        params.setQuery(query);
        params.setCount(MAX_COUNT);
        params.setResultFields(List.of(SolrConstants.PI, SolrConstants.PI_TOPSTRUCT));
        return params;
    }

    private JSONObject query(RecordsRequestParameters params) {
        try (Response response = target(urls.path(INDEX, INDEX_QUERY).build())
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.entity(params, MediaType.APPLICATION_JSON))) {
            assertEquals(200, response.getStatus());
            return new JSONObject(response.readEntity(String.class));
        }
    }

    private static List<String> pis(JSONObject answer) {
        List<String> pis = new ArrayList<>();
        JSONArray docs = answer.getJSONArray("docs");
        for (int i = 0; i < docs.length(); i++) {
            pis.add(docs.getJSONObject(i).getString(SolrConstants.PI));
        }
        return pis;
    }

    private JSONObject get(String url, String... queryParams) {
        WebTarget webTarget = target(url);
        for (int i = 0; i < queryParams.length; i += 2) {
            webTarget = webTarget.queryParam(queryParams[i], queryParams[i + 1]);
        }
        try (Response response = webTarget.request().accept(MediaType.APPLICATION_JSON).get()) {
            assertEquals(200, response.getStatus());
            return new JSONObject(response.readEntity(String.class));
        }
    }

    /**
     * @see IndexResource#getStatistics(String)
     * @verifies count accessible works of collection
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getStatistics_shouldCountAccessibleWorksOfCollection(AccessScenario scenario) {
        as(scenario);
        JSONObject answer = get(urls.path(INDEX, INDEX_STATISTICS).build(), "query", COLLECTION_QUERY);
        assertEquals(IndexTestRecords.expectedWorks(scenario).size(), answer.getLong("count"), scenario.name());
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies sort by year ascending and descending
     */
    @Test
    void getRecordsForQuery_shouldSortByYearAscAndDesc() {
        RecordsRequestParameters params = params(YEAR_QUERY);
        params.setSortFields(List.of(SolrConstants.SORTNUM_YEAR));
        params.setSortOrder("asc");
        assertEquals(WORKS_BY_YEAR, pis(query(params)));
        params.setSortOrder("desc");
        assertEquals(WORKS_BY_YEAR.reversed(), pis(query(params)));
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies page without overlap
     */
    @Test
    void getRecordsForQuery_shouldPageWithoutOverlap() {
        RecordsRequestParameters params = params(COLLECTION_QUERY);
        params.setSortFields(List.of(SolrConstants.PI));
        List<String> all = pis(query(params));
        assertTrue(all.size() >= 4);
        params.setCount(2);
        params.setOffset(0);
        List<String> first = pis(query(params));
        params.setOffset(2);
        List<String> second = pis(query(params));
        assertEquals(2, first.size());
        assertEquals(2, second.size());
        Set<String> union = new HashSet<>(first);
        union.addAll(second);
        assertEquals(4, union.size());
        assertEquals(all.subList(0, 4), concat(first, second));
    }

    private static List<String> concat(List<String> first, List<String> second) {
        List<String> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies not return children without include child hits
     */
    @Test
    void getRecordsForQuery_shouldNotReturnChildrenWithoutIncludeChildHits() {
        String chapterQuery = "+PI_TOPSTRUCT:" + OPEN_WORK_RESTRICTED_CHAPTER + " +FULLTEXT:" + TOKEN_OPEN_CHAPTER;
        RecordsRequestParameters withChildren = params(chapterQuery);
        withChildren.setIncludeChildHits(true);
        JSONArray controlDocs = query(withChildren).getJSONArray("docs");
        assertTrue(controlDocs.length() > 0);
        assertTrue(controlDocs.getJSONObject(0).has("children"), controlDocs.toString());

        JSONObject answer = query(params(chapterQuery));
        assertTrue(answer.getJSONArray("docs").length() > 0);
        for (int i = 0; i < answer.getJSONArray("docs").length(); i++) {
            assertFalse(answer.getJSONArray("docs").getJSONObject(i).has("children"));
        }
        JSONObject open = query(params("PI:" + OPEN));
        assertEquals(List.of(OPEN), pis(open));
        assertFalse(open.getJSONArray("docs").getJSONObject(0).has("children"));
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies list only accessible works per scenario
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getRecordsForQuery_shouldListOnlyAccessibleWorksPerScenario(AccessScenario scenario) {
        as(scenario);
        RecordsRequestParameters params = params(COLLECTION_QUERY);
        assertEquals(IndexTestRecords.expectedWorks(scenario), new HashSet<>(pis(query(params))), scenario.name());
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies return open children with include child hits
     */
    @Test
    void getRecordsForQuery_shouldReturnOpenChildrenWithIncludeChildHits() {
        RecordsRequestParameters params = params("FULLTEXT:" + TOKEN_COINED_WORD);
        params.setIncludeChildHits(true);
        params.setResultFields(List.of(SolrConstants.PI, SolrConstants.PI_TOPSTRUCT, SolrConstants.DOCTYPE, SolrConstants.ORDER));
        JSONArray docs = query(params).getJSONArray("docs");
        assertEquals(1, docs.length(), docs.toString());
        JSONObject work = docs.getJSONObject(0);
        assertEquals(OPEN, work.getString(SolrConstants.PI));
        JSONArray children = work.getJSONArray("children");
        assertEquals(1, children.length(), children.toString());
        JSONObject page = children.getJSONObject(0);
        assertEquals("PAGE", page.getString(SolrConstants.DOCTYPE));
        assertEquals(OPEN_PAGE_3_ORDER, page.getInt(SolrConstants.ORDER));
        assertEquals(OPEN, page.getString(SolrConstants.PI_TOPSTRUCT));
    }
}
