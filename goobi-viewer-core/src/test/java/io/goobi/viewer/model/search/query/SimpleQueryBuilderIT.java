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
package io.goobi.viewer.model.search.query;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.apache.solr.client.solrj.response.QueryResponse;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.RejectedQueryException;

class SimpleQueryBuilderIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String ALPHABET = "abcxyzABCXYZ0123456789äöüßÄÖÜ .,;:-+!?*\"'/\\()[]{}^~&|#°§%=<>@_";

    /**
     * @see SimpleQueryBuilder#build(String)
     * @verifies accept words with slashes and punctuation
     */
    @Test
    void build_shouldAcceptWordsWithSlashesAndPunctuation() throws Exception {
        for (String input : List.of("4°/12", "Band 1/2")) {
            for (boolean fuzzy : new boolean[] { false, true }) {
                assertNotNull(search(input, fuzzy), input);
            }
        }
        // The test index has records matching these words
        for (String input : List.of("Faust / Goethe", "Bd./Jg.")) {
            for (boolean fuzzy : new boolean[] { false, true }) {
                assertTrue(search(input, fuzzy).getResults().getNumFound() > 0, input);
            }
        }
    }

    /**
     * @see SimpleQueryBuilder#build(String)
     * @verifies never build a query the index access rejects
     */
    @Test
    void build_shouldNeverBuildAQueryTheIndexAccessRejects() throws Exception {
        Random random = new Random(0x51_3B1EL);
        for (int i = 0; i < 400; i++) {
            StringBuilder sb = new StringBuilder();
            int length = 1 + random.nextInt(24);
            for (int j = 0; j < length; j++) {
                sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            String input = sb.toString();
            try {
                search(input, i % 2 == 0);
            } catch (RejectedQueryException e) {
                throw new AssertionError("rejected: " + input + " -> " + build(input, i % 2 == 0) + " -> " + e.getMessage(), e);
            }
        }
    }

    private static String build(String input, boolean fuzzy) {
        return SimpleQueryBuilder.builder()
                .withSearchFilter(SearchHelper.SEARCH_FILTER_ALL)
                .withFuzzySearchEnabled(fuzzy)
                .withSearchTerms(new HashMap<>())
                .build()
                .build(input)
                .getInternalQuery();
    }

    private static QueryResponse search(String input, boolean fuzzy) throws Exception {
        IndexAccess index = IndexAccess.anonymous();
        String query = build(input, fuzzy);
        if (query.isEmpty()) {
            return index.search("*:*", 0, 0, null, null, null, null, Map.of());
        }
        String finalQuery = SearchHelper.buildFinalQuery(index, query, true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        return index.search(finalQuery, 0, 10, null, null, null, null, SearchHelper.generateQueryParams(query));
    }
}
