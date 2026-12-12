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
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_QUERY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import io.goobi.viewer.api.rest.v1.index.IndexResource;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks the sort fields the REST query endpoint accepts: plain index fields, language variants and the hierarchical form of the
 * configured search sorting are sorted by, function sorts are answered with 400.
 *
 * <p>Each function sort case is a pair of the same sort expression with two predicates: one that only restricted index content satisfies and
 * one that nothing in the index satisfies. Both must give the same answer, which is 400. The two open works {@link IndexTestRecords#OPEN}
 * (year 1887) and {@link IndexTestRecords#RANK_TITLE} (year 1890) are the documents listed.
 */
class IndexQuerySortIT extends AbstractCharacterizationRestTest {

    private static final String TWO_OPEN_WORKS_QUERY = "PI:(" + OPEN + " OR " + RANK_TITLE + ")";
    private static final String ABSENT_PI = "idxtest_nicht_vorhanden";
    private static final String ABSENT_WORD = "nirgendwortxyz";
    private static final int MAX_COUNT = 10;
    private static final List<String> CONFIGURED_SORT = List.of("SORT_YEARPUBLISH", "SORT_TITLE");

    /**
     * One function sort with a predicate placeholder.
     *
     * @param name readable case name
     * @param condition function condition with {@code %s} for the predicate
     * @param restrictedPredicate predicate that only restricted index content satisfies
     * @param absentPredicate predicate that nothing in the index satisfies
     */
    record FunctionSortCase(String name, String condition, String restrictedPredicate, String absentPredicate) {

        String sort(String predicate) {
            return "if(" + String.format(condition, predicate) + ",SORTNUM_YEAR,sub(0,SORTNUM_YEAR))";
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * Answer of the endpoint.
     *
     * @param status HTTP status
     * @param pis works in the order of the answer
     */
    record Answer(int status, List<String> pis) {
    }

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, RANK_TITLE, IP_ONLY, OPEN_WORK_RESTRICTED_CHAPTER));
    }

    static Stream<Arguments> functionSorts() {
        return Stream.of(
                new FunctionSortCase("sub-query with a join over the whole index", "exists(query({!join from=DOCTYPE to=DOCTYPE v='+PI:%s'}))",
                        IP_ONLY, ABSENT_PI),
                new FunctionSortCase("document frequency of a term", "docfreq(FULLTEXT,'%s')",
                        TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK.toLowerCase(Locale.ROOT), ABSENT_WORD))
                .map(Arguments::of);
    }

    private Answer query(List<String> sortFields, String sortOrder) {
        RecordsRequestParameters params = new RecordsRequestParameters();
        params.setQuery(TWO_OPEN_WORKS_QUERY);
        params.setCount(MAX_COUNT);
        params.setResultFields(List.of(SolrConstants.PI));
        params.setSortFields(sortFields);
        params.setSortOrder(sortOrder);
        try (Response response = target(urls.path(INDEX, INDEX_QUERY).build())
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.entity(params, MediaType.APPLICATION_JSON))) {
            String entity = response.readEntity(String.class);
            List<String> pis = new ArrayList<>();
            if (response.getStatus() == 200) {
                JSONArray docs = new JSONObject(entity).getJSONArray("docs");
                for (int i = 0; i < docs.length(); i++) {
                    pis.add(docs.getJSONObject(i).getString(SolrConstants.PI));
                }
            } else {
                assertTrue(entity.contains("Query syntax not allowed"), entity);
            }
            return new Answer(response.getStatus(), pis);
        }
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies reject function sort
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("functionSorts")
    void getRecordsForQuery_shouldRejectFunctionSort(FunctionSortCase sortCase) {
        assertEquals(new Answer(200, List.of(OPEN, RANK_TITLE)), query(CONFIGURED_SORT, "asc"));

        Answer restricted = query(List.of(sortCase.sort(sortCase.restrictedPredicate())), "asc");
        Answer absent = query(List.of(sortCase.sort(sortCase.absentPredicate())), "asc");
        assertEquals(absent, restricted, sortCase.name());
        assertEquals(400, restricted.status(), sortCase.name());
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies sort by configured and language sort fields
     */
    @Test
    void getRecordsForQuery_shouldSortByConfiguredAndLanguageSortFields() {
        assertEquals(new Answer(200, List.of(RANK_TITLE, OPEN)), query(CONFIGURED_SORT, "desc"));
        assertEquals(200, query(List.of(SolrConstants.DATECREATED), "desc").status());
        assertEquals(200, query(List.of("SORT_TITLE_LANG_DE"), "asc").status());
        assertEquals(200, query(List.of(SolrConstants.SORT_RANDOM), "asc").status());
        Answer relevance = query(List.of(), "asc");
        assertEquals(200, relevance.status());
        assertEquals(2, relevance.pis().size());
        assertEquals(400, query(List.of("MD_NOT_IN_INDEX"), "asc").status());
    }
}
