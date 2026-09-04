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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestFactory;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;

/**
 * Data-driven ranking regression suite. Runs the reference cases in {@code ranking_testset.json} through the real
 * search path against the shared Solr test index and asserts relative ordering (PI A ranks above PI B).
 *
 * <p>
 * The suite is a no-op when the test set is undefined: an empty or absent {@code ranking_testset.json} yields a single
 * aborted (skipped) dynamic test, so it never fails for a not-yet-curated set. It is {@code @Tag("ranking")} and, like
 * all Solr-dependent tests here, only runs with {@code -DskipTests=false} against the shared test index.
 * </p>
 *
 * <p>
 * To curate a case, see {@code ranking_testset.example.json}: give it a query, the expected relative order of a few
 * known PIs, and (optionally) a per-case {@code boosting} block to validate a specific weight/condition.
 * </p>
 */
@Tag("ranking")
class RankingRegressionTest extends AbstractDatabaseAndSolrEnabledTest {

    private static final int HITS_PER_PAGE = 50;

    @TestFactory
    Collection<DynamicTest> rankingCases() throws Exception {
        List<RankingTestCase> cases = RankingTestSet.load();
        if (cases.isEmpty()) {
            return List.of(DynamicTest.dynamicTest("no ranking test set defined",
                    () -> Assumptions.abort("ranking_testset.json is empty or absent - nothing to run")));
        }
        List<DynamicTest> tests = new ArrayList<>(cases.size());
        for (RankingTestCase testCase : cases) {
            String name = testCase.id != null ? testCase.id : testCase.query;
            tests.add(DynamicTest.dynamicTest(name, () -> runCase(testCase)));
        }
        return tests;
    }

    private void runCase(RankingTestCase testCase) throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        // Flatten results (no result groups) so getHits() gives one ordered list
        config.overrideValue("search.resultGroups[@enabled]", false);
        RankingTestSet.applyBoosting(config, testCase.boosting);

        List<String> actualPis = RankingTestSet.runSearch(testCase, HITS_PER_PAGE);

        // Corpus drift: if a referenced PI is not in the result set at all, skip rather than fail
        for (String pi : referencedPis(testCase)) {
            Assumptions.assumeTrue(actualPis.contains(pi),
                    () -> "expected PI not in result set (corpus drift?): " + pi + " | actual: " + actualPis);
        }

        // Relative-order assertions: each expected PI must rank above the next
        for (int i = 0; i + 1 < testCase.expectedOrder.size(); i++) {
            String higher = testCase.expectedOrder.get(i);
            String lower = testCase.expectedOrder.get(i + 1);
            int posHigher = actualPis.indexOf(higher);
            int posLower = actualPis.indexOf(lower);
            org.junit.jupiter.api.Assertions.assertTrue(posHigher < posLower,
                    () -> "expected " + higher + " to rank above " + lower + " but got positions " + posHigher + " vs "
                            + posLower + " | actual order: " + actualPis);
        }

        // Optional top-k containment
        if (testCase.mustContainTopK != null && testCase.mustContainTopK.pis != null) {
            int k = testCase.mustContainTopK.k;
            List<String> topK = actualPis.subList(0, Math.min(k, actualPis.size()));
            for (String pi : testCase.mustContainTopK.pis) {
                org.junit.jupiter.api.Assertions.assertTrue(topK.contains(pi),
                        () -> "expected " + pi + " within top " + k + " | top: " + topK);
            }
        }
    }

    private static Set<String> referencedPis(RankingTestCase testCase) {
        Set<String> pis = new LinkedHashSet<>(testCase.expectedOrder);
        if (testCase.mustContainTopK != null && testCase.mustContainTopK.pis != null) {
            pis.addAll(testCase.mustContainTopK.pis);
        }
        return pis;
    }
}
