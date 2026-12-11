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
package io.goobi.viewer.model.search;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.model.search.query.QueryResult;
import io.goobi.viewer.model.search.query.SimpleQueryBuilder;

/**
 * Shared loading and execution logic for the ranking test set, used by {@link RankingRegressionIT} (assertions) and
 * {@code RankingComparisonReport} (A/B measurement).
 */
final class RankingTestSet {

    static final String TESTSET_PATH = "src/test/resources/ranking_testset.json";

    private RankingTestSet() {
        // utility class
    }

    /**
     * Loads the reference cases. A missing or empty file yields an empty list (the suite is then a no-op), never an
     * error.
     *
     * @return the configured cases, possibly empty
     * @throws IOException on a malformed (non-empty) file
     */
    static List<RankingTestCase> load() throws IOException {
        File file = new File(TESTSET_PATH);
        if (!file.exists() || file.length() == 0) {
            return new ArrayList<>();
        }
        RankingTestCase[] cases = new ObjectMapper().readValue(file, RankingTestCase[].class);
        return cases == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(cases));
    }

    /**
     * Applies a per-case boosting override to the given configuration. Scalars go through {@code overrideValue}; the
     * field/condition list through {@code overrideBoostFields}.
     *
     * @param config the configuration to mutate (reset per test by the test base class)
     * @param boosting the per-case boosting override, or null to leave the config's default block in place
     */
    static void applyBoosting(Configuration config, RankingTestCase.Boosting boosting) {
        if (boosting == null) {
            return;
        }
        if (boosting.enabled != null) {
            config.overrideValue("search.boosting[@enabled]", boosting.enabled);
        }
        if (boosting.factor != null) {
            config.overrideValue("search.boosting[@factor]", boosting.factor);
        }
        if (boosting.fields != null) {
            List<SearchBoostFieldConfiguration> fields = new ArrayList<>(boosting.fields.size());
            for (RankingTestCase.Field field : boosting.fields) {
                String condition = field.condition != null ? field.condition : SearchBoostFieldConfiguration.DEFAULT_CONDITION;
                fields.add(new SearchBoostFieldConfiguration(field.field, field.weight, condition));
            }
            config.overrideBoostFields(fields);
        }
    }

    /**
     * Runs a case through the real search path and returns the ordered result PIs. The {@code searchTerms} map is built
     * via the production {@link SearchHelper#extractSearchTermsFromQuery(String, String)} so the boost query is actually
     * applied.
     *
     * @param testCase the case to run
     * @param hitsPerPage number of hits to fetch
     * @return the ordered list of result PIs
     * @throws Exception on search execution failure
     */
    static List<String> runSearch(RankingTestCase testCase, int hitsPerPage) throws Exception {
        QueryResult queryResult = SimpleQueryBuilder.builder()
                .withSearchFilter(SearchHelper.SEARCH_FILTER_ALL)
                .withFuzzySearchEnabled(false)
                .withSearchTerms(new HashMap<>())
                .build()
                .build(testCase.query);
        String query = queryResult.getInternalQuery();
        Map<String, Set<String>> searchTerms = SearchHelper.extractSearchTermsFromQuery(query, null);
        if (testCase.filters != null) {
            for (String filter : testCase.filters) {
                if (StringUtils.isNotBlank(filter)) {
                    query += " +(" + filter + ")";
                }
            }
        }

        Locale locale = testCase.language != null ? Locale.forLanguageTag(testCase.language) : Locale.ENGLISH;
        SearchAggregationType aggregation = SearchAggregationType.valueOf(testCase.aggregation);

        Search search = new Search();
        search.setQuery(query);
        search.setPage(1);
        if (testCase.sort != null) {
            search.setSortString(testCase.sort);
        }
        search.execute(new SearchFacets(), searchTerms, hitsPerPage, locale, false, aggregation);

        List<String> pis = new ArrayList<>();
        for (SearchHit hit : search.getHits()) {
            if (hit.getBrowseElement() != null) {
                pis.add(hit.getBrowseElement().getPi());
            }
        }
        return pis;
    }
}
