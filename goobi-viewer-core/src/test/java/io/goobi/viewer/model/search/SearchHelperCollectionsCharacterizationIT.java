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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.HIDDEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_FULLTEXT;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import io.goobi.viewer.model.termbrowsing.BrowseTerm;
import io.goobi.viewer.model.termbrowsing.BrowsingMenuFieldConfig;

/**
 * Characterizes which collections and browsing terms the search helper lists per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class SearchHelperCollectionsCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String SPLITTING_CHAR = ".";
    private static final String COLLECTION_NEWSPAPER = IndexTestRecords.COLLECTION + ".zeitung";
    private static final String COLLECTION_SUB = IndexTestRecords.COLLECTION + ".alpha";
    private static final String COLLECTION_BLACKLISTED = "collection1";
    private static final String NEWSPAPER_PREFIX = "idxtest_zeitung_";

    private static final Map<String, String> TITLES = Map.of(
            OPEN, "Beispielhafte Abhandlung über das Moor und seine Pfade",
            IP_ONLY, "Beispielhafte Abhandlung mit Zugriff aus dem Lesesaal",
            RANK_TITLE, "Grundriss der Quellmoorkunde",
            RANK_FULLTEXT, "Beispielhafte Abhandlung über Torfböden",
            ISSUE_1901_03_01, "Ausgabe vom 1. März 1901",
            ISSUE_1901_03_04, "Ausgabe vom 4. März 1901",
            ISSUE_1901_04_01, "Ausgabe vom 1. April 1901",
            ISSUE_1901_03_02, "Ausgabe vom 2. März 1901",
            ISSUE_1902_01_02, "Ausgabe vom 2. Januar 1902",
            HIDDEN, "Beispielhafte Abhandlung, ausgeblendet");
    private static final Set<String> CHAPTER_TITLES =
            Set.of("Erstes Kapitel: Der Pfad", "Zweites Kapitel: Der Nebel", "Drittes Kapitel: Quellmoorkunde im Überblick");

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY, ISSUE_1901_03_01, ISSUE_1901_03_02, ISSUE_1902_01_02, HIDDEN, RANK_TITLE,
                RANK_FULLTEXT, IndexTestRecords.BLACKLISTED));
    }

    @BeforeEach
    void startAsAnonymousExternal() throws Exception {
        use(AccessScenario.ANONYMOUS_EXTERNAL);
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    private static void use(AccessScenario scenario) throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
    }

    private static long newspaperIssues(AccessScenario scenario) {
        return IndexTestRecords.expectedWorks(scenario).stream().filter(pi -> pi.startsWith(NEWSPAPER_PREFIX)).count();
    }

    /**
     * @see SearchHelper#findAllCollectionsFromField(String, String, String, boolean, boolean, String)
     * @verifies count accessible works
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void findAllCollectionsFromField_shouldCountAccessibleWorks(AccessScenario scenario) throws Exception {
        use(scenario);
        Map<String, CollectionResult> collections =
                SearchHelper.findAllCollectionsFromField(SolrConstants.DC, null, null, true, true, SPLITTING_CHAR);
        assertEquals(IndexTestRecords.expectedWorks(scenario).size(), collections.get(IndexTestRecords.COLLECTION).getCount(), scenario.name());
        assertEquals(newspaperIssues(scenario), collections.get(COLLECTION_NEWSPAPER).getCount(), scenario.name());
        assertEquals(1, collections.get(COLLECTION_SUB).getCount(), scenario.name());
    }

    /**
     * @see SearchHelper#findAllCollectionsFromField(String, String, String, boolean, boolean, String)
     * @verifies omit blacklisted collection
     */
    @Test
    void findAllCollectionsFromField_shouldOmitBlacklistedCollection() throws Exception {
        Map<String, CollectionResult> withBlacklist =
                SearchHelper.findAllCollectionsFromField(SolrConstants.DC, null, null, true, true, SPLITTING_CHAR);
        assertNotNull(withBlacklist.get(IndexTestRecords.COLLECTION));
        assertFalse(withBlacklist.containsKey(COLLECTION_BLACKLISTED));

        Map<String, CollectionResult> withoutBlacklist =
                SearchHelper.findAllCollectionsFromField(SolrConstants.DC, null, null, true, false, SPLITTING_CHAR);
        assertTrue(withoutBlacklist.containsKey(COLLECTION_BLACKLISTED));
    }

    /**
     * @see SearchHelper#getFilteredTerms(BrowsingMenuFieldConfig, String, String, int, int, java.util.Comparator, String)
     * @verifies list terms of accessible works
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void getFilteredTerms_shouldListTermsOfAccessibleWorks(AccessScenario scenario) throws Exception {
        use(scenario);
        BrowsingMenuFieldConfig bmfc = new BrowsingMenuFieldConfig("MD_TITLE", null, null);
        List<BrowseTerm> terms = SearchHelper.getFilteredTerms(bmfc, null, "DC:" + IndexTestRecords.COLLECTION, 0, 100, null, "en");
        Set<String> expected = new HashSet<>(CHAPTER_TITLES);
        for (String pi : IndexTestRecords.expectedWorks(scenario)) {
            expected.add(TITLES.get(pi));
        }
        Set<String> actual = new HashSet<>();
        for (BrowseTerm term : terms) {
            actual.add(term.getTerm());
        }
        assertEquals(expected, actual, scenario.name());
    }
}
