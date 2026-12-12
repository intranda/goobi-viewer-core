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
package io.goobi.viewer.solr.access;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrSearchIndex;

class SortInputTest extends AbstractTest {

    private static final List<String> FUNCTION_SORTS = List.of(
            "sum(1,2)",
            "SORT_TITLE desc, field(x)",
            "exists(query({!join from=PI_TOPSTRUCT to=PI v='MD_TITLE:Siegel'})) desc,PI asc",
            "if(exists(query({!join from=DOCTYPE to=DOCTYPE v='+PI:x'})),SORTNUM_YEAR,sub(0,SORTNUM_YEAR))",
            "docfreq(FULLTEXT,'torfsiegel')",
            "SORT_TITLE;query($q) desc",
            "{!func}SORTNUM_YEAR");

    private SolrSearchIndex previousIndex;
    private SolrSearchIndex searchIndex;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        previousIndex = DataManager.getInstance().getSearchIndex();
        searchIndex = Mockito.mock(SolrSearchIndex.class);
        Mockito.when(searchIndex.getAllIndexFieldNames())
                .thenReturn(List.of("PI", "DATECREATED", "SORTNUM_YEAR", "SORT_TITLE", "SORT_TITLE_LANG_EN", "SORT_YEARPUBLISH"));
        DataManager.getInstance().injectSearchIndex(searchIndex);
        SortInput.resetFieldReload();
    }

    @AfterEach
    void tearDown() {
        SortInput.resetFieldReload();
        DataManager.getInstance().injectSearchIndex(previousIndex);
    }

    private static void assertRejected(Executable executable, String input) {
        RejectedQueryException e = assertThrows(RejectedQueryException.class, executable, input);
        assertEquals(QueryInput.MESSAGE, e.getMessage());
    }

    private static List<StringPair> pairs(String... fieldsAndDirections) {
        List<StringPair> ret = new ArrayList<>();
        for (int i = 0; i < fieldsAndDirections.length; i += 2) {
            ret.add(new StringPair(fieldsAndDirections[i], fieldsAndDirections[i + 1]));
        }
        return ret;
    }

    /**
     * @see SortInput#parse(String)
     * @verifies return empty list for blank sort string
     */
    @Test
    void parse_shouldReturnEmptyListForBlankSortString() {
        assertTrue(SortInput.parse(null).isEmpty());
        assertTrue(SortInput.parse("").isEmpty());
        assertTrue(SortInput.parse("  ").isEmpty());
    }

    /**
     * @see SortInput#parse(String)
     * @verifies parse hierarchical form with descending prefix
     */
    @Test
    void parse_shouldParseHierarchicalFormWithDescendingPrefix() {
        assertEquals(pairs("SORT_YEARPUBLISH", "asc", "SORT_TITLE", "asc"), SortInput.parse("SORT_YEARPUBLISH;SORT_TITLE"));
        assertEquals(pairs("SORT_YEARPUBLISH", "desc", "SORT_TITLE", "asc"), SortInput.parse("!SORT_YEARPUBLISH;SORT_TITLE;"));
    }

    /**
     * @see SortInput#parse(String)
     * @verifies parse comma separated clauses with directions
     */
    @Test
    void parse_shouldParseCommaSeparatedClausesWithDirections() {
        assertEquals(pairs("SORT_TITLE", "desc", "PI", "asc"), SortInput.parse("SORT_TITLE desc, PI ASC"));
        assertEquals(pairs("PI", "asc"), SortInput.parse("PI"));
    }

    /**
     * @see SortInput#parse(String)
     * @verifies accept date created and language sort fields
     */
    @Test
    void parse_shouldAcceptDateCreatedAndLanguageSortFields() {
        assertEquals(pairs("DATECREATED", "desc"), SortInput.parse("!DATECREATED"));
        assertEquals(pairs("SORT_TITLE_LANG_DE", "asc"), SortInput.parse("SORT_TITLE_LANG_DE"));
        assertEquals(pairs("SORT_TITLE_LANG_EN", "desc"), SortInput.parse("SORT_TITLE_LANG_EN desc"));
    }

    /**
     * @see SortInput#parse(String)
     * @verifies accept relevance and random forms
     */
    @Test
    void parse_shouldAcceptRelevanceAndRandomForms() {
        assertEquals(pairs("RELEVANCE", "asc"), SortInput.parse("RELEVANCE"));
        assertEquals(pairs("RANDOM", "asc"), SortInput.parse("RANDOM"));
        assertEquals(pairs("random_482913", "asc"), SortInput.parse("random_482913"));
    }

    /**
     * @see SortInput#parse(String)
     * @verifies reject function sorts
     */
    @Test
    void parse_shouldRejectFunctionSorts() {
        for (String sort : FUNCTION_SORTS) {
            assertRejected(() -> SortInput.parse(sort), sort);
        }
    }

    /**
     * @see SortInput#parse(String)
     * @verifies reject unknown fields
     */
    @Test
    void parse_shouldRejectUnknownFields() {
        assertRejected(() -> SortInput.parse("MD_UNKNOWN"), "MD_UNKNOWN");
        assertRejected(() -> SortInput.parse("SORT_TITLE;MD_UNKNOWN"), "SORT_TITLE;MD_UNKNOWN");
        assertRejected(() -> SortInput.parse("random_x"), "random_x");
        assertRejected(() -> SortInput.parse("MD_UNKNOWN_LANG_DE"), "MD_UNKNOWN_LANG_DE");
    }

    /**
     * @see SortInput#parse(String)
     * @verifies reject empty clauses and unknown directions
     */
    @Test
    void parse_shouldRejectEmptyClausesAndUnknownDirections() {
        for (String sort : List.of("SORT_TITLE;;PI", "SORT_TITLE up", "!SORT_TITLE desc", "SORT_TITLE desc asc", "!!SORT_TITLE", " desc")) {
            assertRejected(() -> SortInput.parse(sort), sort);
        }
    }

    /**
     * @see SortInput#isAllowed(String)
     * @verifies return true for blank and known sort strings
     */
    @Test
    void isAllowed_shouldReturnTrueForBlankAndKnownSortStrings() {
        assertTrue(SortInput.isAllowed(null));
        assertTrue(SortInput.isAllowed(""));
        assertTrue(SortInput.isAllowed("!SORT_TITLE"));
        assertTrue(SortInput.isAllowed("random_17"));
    }

    /**
     * @see SortInput#isAllowed(String)
     * @verifies return false for function sorts and unknown fields
     */
    @Test
    void isAllowed_shouldReturnFalseForFunctionSortsAndUnknownFields() {
        for (String sort : FUNCTION_SORTS) {
            assertFalse(SortInput.isAllowed(sort), sort);
        }
        assertFalse(SortInput.isAllowed("MD_UNKNOWN"));
    }

    /**
     * @see SortInput#parseSearchUrlSort(String)
     * @verifies parse fields with descending prefix
     */
    @Test
    void parseSearchUrlSort_shouldParseFieldsWithDescendingPrefix() {
        List<StringPair> fields = SortInput.parseSearchUrlSort("!SORT_YEARPUBLISH;SORT_NOT_IN_INDEX;");
        assertEquals(2, fields.size());
        assertEquals("SORT_YEARPUBLISH", fields.get(0).getOne());
        assertEquals("desc", fields.get(0).getTwo());
        assertEquals("SORT_NOT_IN_INDEX", fields.get(1).getOne());
        assertEquals("asc", fields.get(1).getTwo());
        assertTrue(SortInput.parseSearchUrlSort(null).isEmpty());
        assertTrue(SortInput.parseSearchUrlSort("").isEmpty());
    }

    /**
     * @see SortInput#parseSearchUrlSort(String)
     * @verifies reject spaces directions and functions
     */
    @Test
    void parseSearchUrlSort_shouldRejectSpacesDirectionsAndFunctions() {
        for (String sort : List.of("SORT_TITLE asc", " SORT_TITLE", "SORT_A,SORT_B", "SORT_A;;SORT_B", "!", "!!SORT_TITLE", "-", "1SORT", "   ")) {
            assertThrows(RejectedQueryException.class, () -> SortInput.parseSearchUrlSort(sort), sort);
        }
        for (String sort : FUNCTION_SORTS) {
            assertThrows(RejectedQueryException.class, () -> SortInput.parseSearchUrlSort(sort), sort);
        }
    }

    /**
     * @see SortInput#isAllowed(String,Collection)
     * @verifies accept trusted fields the index does not know
     */
    @Test
    void isAllowed_shouldAcceptTrustedFieldsTheIndexDoesNotKnow() {
        Set<String> trusted = Set.of("SORT_NOT_FILLED_YET", "SORT_OTHER");
        assertTrue(SortInput.isAllowed("!SORT_NOT_FILLED_YET", trusted));
        assertTrue(SortInput.isAllowed("SORT_NOT_FILLED_YET;SORT_TITLE", trusted));
        assertTrue(SortInput.isAllowed("", trusted));
    }

    /**
     * @see SortInput#isAllowed(String,Collection)
     * @verifies reject fields that are neither trusted nor known
     */
    @Test
    void isAllowed_shouldRejectFieldsThatAreNeitherTrustedNorKnown() {
        Set<String> trusted = Set.of("SORT_NOT_FILLED_YET");
        assertFalse(SortInput.isAllowed("SORT_NOT_FILLED_YET;MD_UNKNOWN", trusted));
        for (String sort : FUNCTION_SORTS) {
            assertFalse(SortInput.isAllowed(sort, trusted), sort);
        }
        assertFalse(SortInput.isAllowed("SORT_NOT_FILLED_YET sideways", trusted));
    }

    /**
     * @see SortInput#requireAllowed(List)
     * @verifies accept known fields
     */
    @Test
    void requireAllowed_shouldAcceptKnownFields() {
        List<StringPair> sortFields = pairs("SORTNUM_YEAR", "desc", "SORT_TITLE_LANG_DE", "asc", "RELEVANCE", "asc");
        assertEquals(sortFields, SortInput.requireAllowed(sortFields));
        assertEquals(null, SortInput.requireAllowed(null));
    }

    /**
     * @see SortInput#requireAllowed(List)
     * @verifies reject fields the index does not know
     */
    @Test
    void requireAllowed_shouldRejectFieldsTheIndexDoesNotKnow() {
        assertRejected(() -> SortInput.requireAllowed(pairs("SORT_TITLE", "asc", "MD_UNKNOWN", "asc")), "MD_UNKNOWN");
        assertRejected(() -> SortInput.requireAllowed(pairs("SORT_TITLE desc,query($q)", "asc")), "function in field");
        assertRejected(() -> SortInput.requireAllowed(pairs("", "asc")), "blank field");
    }

    /**
     * @see SortInput#requireAllowedField(String)
     * @verifies accept date created
     */
    @Test
    void requireAllowedField_shouldAcceptDateCreated() {
        assertEquals("DATECREATED", SortInput.requireAllowedField("DATECREATED"));
    }

    /**
     * @see SortInput#requireAllowedField(String)
     * @verifies reject function sort
     */
    @Test
    void requireAllowedField_shouldRejectFunctionSort() {
        assertRejected(() -> SortInput.requireAllowedField("exists(query({!join from=PI_TOPSTRUCT to=PI v='MD_TITLE:Siegel'}))"), "function");
        assertRejected(() -> SortInput.requireAllowedField(null), "null");
    }

    /**
     * @see SortInput#checkSortFields(List)
     * @verifies accept plain field names and skip empty fields
     */
    @Test
    void checkSortFields_shouldAcceptPlainFieldNamesAndSkipEmptyFields() {
        List<StringPair> sortFields = pairs("ORDER", "asc", "random_5", "desc", "", "asc", "MD_NOT_IN_INDEX", "foo");
        assertEquals(sortFields, SortInput.checkSortFields(sortFields));
        assertEquals(null, SortInput.checkSortFields(null));
    }

    /**
     * @see SortInput#checkSortFields(List)
     * @verifies reject fields that are not plain field names
     */
    @Test
    void checkSortFields_shouldRejectFieldsThatAreNotPlainFieldNames() {
        for (String field : List.of("sum(1,2)", "SORT_TITLE desc", "PI asc,query($q)", " ")) {
            assertRejected(() -> SortInput.checkSortFields(pairs(field, "asc")), field);
        }
    }

    /**
     * @see SortInput#checkSortParam(String)
     * @verifies accept field and direction lists
     */
    @Test
    void checkSortParam_shouldAcceptFieldAndDirectionLists() {
        for (String value : List.of("ORDER asc", "SORT_TITLE desc,PI asc", "score desc, random_3 asc")) {
            assertDoesNotThrow(() -> SortInput.checkSortParam(value), value);
        }
        assertDoesNotThrow(() -> SortInput.checkSortParam(null));
    }

    /**
     * @see SortInput#checkSortParam(String)
     * @verifies reject other forms
     */
    @Test
    void checkSortParam_shouldRejectOtherForms() {
        for (String value : List.of("ORDER", "ORDER ascending", "query($q) desc", "ORDER asc;PI asc", "ORDER asc,", "")) {
            assertRejected(() -> SortInput.checkSortParam(value), value);
        }
    }

    /**
     * @see SortInput#isIndexField(String)
     * @verifies reload the field list once on a miss
     */
    @Test
    void isIndexField_shouldReloadTheFieldListOnceOnAMiss() throws Exception {
        Mockito.when(searchIndex.getAllIndexFieldNames()).thenReturn(List.of("PI"), List.of("PI", "SORT_NEW"));

        assertTrue(SortInput.isIndexField("SORT_NEW"));
        Mockito.verify(searchIndex, Mockito.times(1)).loadSolrFields();
    }

    /**
     * @see SortInput#isIndexField(String)
     * @verifies not reload the field list again within the interval
     */
    @Test
    void isIndexField_shouldNotReloadTheFieldListAgainWithinTheInterval() throws Exception {
        assertFalse(SortInput.isIndexField("MD_UNKNOWN"));
        assertFalse(SortInput.isIndexField("MD_OTHER"));
        assertTrue(SortInput.isIndexField("PI"));
        Mockito.verify(searchIndex, Mockito.times(1)).loadSolrFields();
    }
}
