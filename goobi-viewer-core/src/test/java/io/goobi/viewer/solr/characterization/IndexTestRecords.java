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
package io.goobi.viewer.solr.characterization;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;

/**
 * Describes the synthetic records of the index test corpus: open and restricted works, works with open and restricted chapters, a record
 * restricted to an IP range, a newspaper with five issues, a hidden record, a record on the collection blacklist and two records for relevance
 * ranking. The tokens each record carries are listed in the test data documentation of the corpus.
 */
public final class IndexTestRecords {

    public static final String OPEN = "idxtest_offen";
    public static final String RESTRICTED_WORK_OPEN_CHAPTER = "idxtest_gesperrt_offene_kinder";
    public static final String OPEN_WORK_RESTRICTED_CHAPTER = "idxtest_offen_gesperrte_kinder";
    public static final String IP_ONLY = "idxtest_ip";
    public static final String ISSUE_1901_03_01 = "idxtest_zeitung_1901-03-01";
    public static final String ISSUE_1901_03_02 = "idxtest_zeitung_1901-03-02";
    public static final String ISSUE_1901_03_04 = "idxtest_zeitung_1901-03-04";
    public static final String ISSUE_1901_04_01 = "idxtest_zeitung_1901-04-01";
    public static final String ISSUE_1902_01_02 = "idxtest_zeitung_1902-01-02";
    public static final String NEWSPAPER_GROUP = "idxtest_zeitung";
    public static final String HIDDEN = "idxtest_versteckt";
    public static final String BLACKLISTED = "idxtest_sperrliste";
    public static final String RANK_TITLE = "idxtest_rang_titel";
    public static final String RANK_FULLTEXT = "idxtest_rang_volltext";

    public static final String OPEN_CHAPTER_LOGID = "LOG_0001";
    public static final String OPEN_PAGE_3_CHAPTER_LOGID = "LOG_0002";
    public static final int OPEN_PAGE_3_ORDER = 3;

    public static final String COLLECTION = "idxtest";
    public static final String COLLECTION_MIXED = "idxmisch";

    public static final String ACCESS_RESTRICTED = "license type 1 name";
    public static final String ACCESS_IP = "restriction on access";

    public static final String TOKEN_RANKING_TERM = "Quellmoorkunde";
    public static final String TOKEN_RANKING_SINGLE_WORD = "stille";
    public static final String TOKEN_PHRASE = "silberne Lindenfrucht";
    public static final String TOKEN_PHRASE_PAIR_SPLIT = "Frucht der silbernen Linde";
    public static final String TOKEN_PHRASE_PAIR_REVERSED = "Lindenfrucht silberne";
    public static final String TOKEN_STEM_BASE = "Moorpfad";
    public static final String TOKEN_STEM_PLURAL = "Moorpfade";
    public static final String TOKEN_STEM_DATIVE_PLURAL = "Moorpfaden";
    public static final String TOKEN_PERSON = "Åsa Brûlé-Nørgaard";
    public static final String TOKEN_COINED_WORD = "Nebelharfe";
    public static final String TOKEN_COINED_WORD_TYPO = "Nebelharve";
    public static final String TOKEN_PROXIMITY_FIRST = "Kupferlot";
    public static final String TOKEN_PROXIMITY_SECOND = "Glasmeister";
    public static final String TOKEN_YEAR_PAGE_1 = "1901";
    public static final String TOKEN_YEAR_PAGE_2 = "1902";
    public static final String TOKEN_YEAR_PAGE_3 = "1905";
    public static final String TOKEN_YEAR_PAGE_4 = "1950";
    public static final String TOKEN_OPEN_PAGES_ONLY = "Freiblattwort";
    public static final String TOKEN_OPEN_CHAPTER = "Moorlicht";
    public static final String TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK = "Torfsiegel";
    public static final String TOKEN_RESTRICTED_CHAPTER_OF_RESTRICTED_WORK = "Heidesiegel";
    public static final String TOKEN_ALL_ISSUES = "Hafenbericht";
    public static final String TOKEN_BLACKLISTED = "Sperrgut";

    /** Works of the collection that every request may list, regardless of the access scenario. */
    public static final Set<String> ANONYMOUS_WORKS =
            Set.of(OPEN, ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01, RANK_TITLE, RANK_FULLTEXT);

    private IndexTestRecords() {
    }

    /**
     * Returns the works of the collection that the given scenario may list.
     *
     * @param scenario access scenario
     * @return set of record identifiers
     */
    public static Set<String> expectedWorks(AccessScenario scenario) {
        Set<String> expected = new HashSet<>(ANONYMOUS_WORKS);
        switch (scenario) {
            case IP_RANGE:
                expected.add(IP_ONLY);
                break;
            case USER_LICENSED:
                expected.add(ISSUE_1901_03_02);
                expected.add(ISSUE_1902_01_02);
                break;
            case SUPERUSER:
            case LOCALHOST:
                expected.add(IP_ONLY);
                expected.add(ISSUE_1901_03_02);
                expected.add(ISSUE_1902_01_02);
                break;
            default:
                break;
        }
        return expected;
    }

    /**
     * Asserts that every given record exists exactly once in the index.
     *
     * @param pis record identifiers to look up
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the query fails
     */
    public static void assertAllPresent(Collection<String> pis) throws IndexUnreachableException, PresentationException {
        for (String pi : pis) {
            assertEquals(1, DataManager.getInstance().getSearchIndex().getHitCount("PI:\"" + pi + "\""), "Record missing in index: " + pi);
        }
    }
}
