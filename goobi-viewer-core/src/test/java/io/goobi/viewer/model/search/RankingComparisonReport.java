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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;

/**
 * Opt-in A/B measurement of a boosting change (not a pass/fail gate). Runs each reference case twice — boosting off
 * (baseline) vs boosting on with the case's configured block (candidate) — and writes a human-readable report of the
 * position deltas of the expected PIs, satisfied relative-order constraints, and an aggregate MRR, so a boost tweak
 * becomes measurable. Run with {@code -DskipTests=false -Dgroups=ranking-report}.
 */
@Tag("ranking-report")
class RankingComparisonReport extends AbstractDatabaseAndSolrEnabledTest {

    private static final Logger logger = LogManager.getLogger(RankingComparisonReport.class);
    private static final int HITS_PER_PAGE = 50;
    private static final Path REPORT_PATH = Path.of("target", "ranking-report.txt");

    @Test
    void writeComparisonReport() throws Exception {
        List<RankingTestCase> cases = RankingTestSet.load();
        Assumptions.assumeFalse(cases.isEmpty(), "no ranking test set defined - nothing to compare");

        StringBuilder report = new StringBuilder("Ranking A/B report (baseline: boosting off, candidate: boosting on)\n");
        report.append("================================================================\n\n");

        double baselineMrrSum = 0;
        double candidateMrrSum = 0;
        for (RankingTestCase testCase : cases) {
            List<String> baseline = runVariant(testCase, false);
            List<String> candidate = runVariant(testCase, true);

            report.append("Case: ").append(testCase.id != null ? testCase.id : testCase.query).append('\n');
            report.append("  query: ").append(testCase.query).append('\n');
            for (String pi : testCase.expectedOrder) {
                report.append("  expected ").append(pi).append(": baseline #").append(position(baseline, pi))
                        .append(" -> candidate #").append(position(candidate, pi)).append('\n');
            }
            report.append("  satisfied order-constraints: baseline ").append(satisfiedConstraints(baseline, testCase))
                    .append(" -> candidate ").append(satisfiedConstraints(candidate, testCase))
                    .append(" / ").append(Math.max(0, testCase.expectedOrder.size() - 1)).append('\n');

            baselineMrrSum += reciprocalRank(baseline, testCase);
            candidateMrrSum += reciprocalRank(candidate, testCase);
            report.append('\n');
        }

        int n = cases.size();
        report.append(String.format("Aggregate MRR (first expected PI): baseline %.3f -> candidate %.3f%n",
                baselineMrrSum / n, candidateMrrSum / n));

        Files.createDirectories(REPORT_PATH.getParent());
        Files.writeString(REPORT_PATH, report.toString(), StandardCharsets.UTF_8);
        logger.info("Ranking A/B report written to {}\n{}", REPORT_PATH.toAbsolutePath(), report);
    }

    private List<String> runVariant(RankingTestCase testCase, boolean boostingOn) throws Exception {
        // Fresh config per variant so overrides never leak between cases
        DataManager.getInstance().injectConfiguration(new Configuration(TEST_CONFIG_PATH));
        Configuration config = DataManager.getInstance().getConfiguration();
        config.overrideValue("search.resultGroups[@enabled]", false);
        config.overrideValue("search.boosting[@enabled]", boostingOn);
        if (boostingOn) {
            RankingTestSet.applyBoosting(config, testCase.boosting);
        }
        return RankingTestSet.runSearch(testCase, HITS_PER_PAGE);
    }

    private static String position(List<String> pis, String pi) {
        int index = pis.indexOf(pi);
        return index < 0 ? "absent" : Integer.toString(index);
    }

    private static int satisfiedConstraints(List<String> pis, RankingTestCase testCase) {
        int satisfied = 0;
        for (int i = 0; i + 1 < testCase.expectedOrder.size(); i++) {
            int higher = pis.indexOf(testCase.expectedOrder.get(i));
            int lower = pis.indexOf(testCase.expectedOrder.get(i + 1));
            if (higher >= 0 && lower >= 0 && higher < lower) {
                satisfied++;
            }
        }
        return satisfied;
    }

    private static double reciprocalRank(List<String> pis, RankingTestCase testCase) {
        if (testCase.expectedOrder.isEmpty()) {
            return 0;
        }
        int index = pis.indexOf(testCase.expectedOrder.get(0));
        return index < 0 ? 0 : 1.0 / (index + 1);
    }
}
