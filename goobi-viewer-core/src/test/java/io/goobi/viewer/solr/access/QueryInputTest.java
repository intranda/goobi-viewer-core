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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrSearchIndex;

class QueryInputTest extends AbstractTest {

    /** Forms the Lucene parser unescapes into a nested query field or local parameters. */
    private static final List<String> ESCAPED_FORMS = List.of(
            "_quer\\y_:\"{\\!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"",
            "DC:x OR _quer\\y_:\"{\\!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"",
            "\\u005fquery_:\"\\u007b!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"",
            "_va\\l_:\"query({\\!join from=PI_TOPSTRUCT to=PI v=DOCTYPE:PAGE})\"",
            "\\\\u005fquery_:\"x\"");

    private SolrSearchIndex previousIndex;
    private SolrSearchIndex searchIndex;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        previousIndex = DataManager.getInstance().getSearchIndex();
        searchIndex = Mockito.mock(SolrSearchIndex.class);
        Mockito.when(searchIndex.getAllIndexFieldNames()).thenReturn(List.of("PI", "MD_TITLE", "MD_TITLE_LANG_DE", "ISWORK", "YEAR"));
        QueryInput.resetFieldReload();
        DataManager.getInstance().injectSearchIndex(searchIndex);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
    }

    private static void assertRejected(String query) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> QueryInput.requireNoLocalParams(query), query);
        assertEquals(QueryInput.MESSAGE, e.getMessage());
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies reject local params
     */
    @Test
    void requireNoLocalParams_shouldRejectLocalParams() {
        assertRejected("{!join from=PI_TOPSTRUCT to=PI}x");
        assertRejected("FULLTEXT:foo AND {!lucene");
        assertRejected(" WLP0\u0000FULLTEXT:foo");
        assertRejected("+(DC:a) {!terms f=PI}x");
        assertRejected("\"open phrase {!join from=PI_TOPSTRUCT to=PI}x");
        assertRejected("MD_TITLE:\"a{!b\"");
        assertRejected("a\\{!b");
        assertRejected("/*\"*/ {!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE /*\"*/");
        assertRejected("PI:[a TO b\"] {!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE PI:[c TO d\"]");
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies reject nested query field
     */
    @Test
    void requireNoLocalParams_shouldRejectNestedQueryField() {
        assertRejected("_query_:\"{!join from=PI_TOPSTRUCT to=PI}x\"");
        assertRejected("DC:a OR _QUERY_ : \"x\"");
        assertRejected("+(\\_query_:\"x\")");
        assertRejected("_query_ /**/ :\"{!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"");
        assertRejected("_query_/**/:\"{!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"");
        assertRejected("_val_:\"query({!join from=PI_TOPSTRUCT to=PI v=X})\"");
        assertRejected("DC:a _VAL_:x");
        assertRejected("\"_query_ as a word in a phrase\"");
        assertRejected("DC:a /* comment */");
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies reject escaped forms
     */
    @Test
    void requireNoLocalParams_shouldRejectEscapedForms() {
        for (String query : ESCAPED_FORMS) {
            assertRejected(query);
        }
        assertRejected("DC:a \\u0001");
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies accept escaped comment opener
     */
    @Test
    void requireNoLocalParams_shouldAcceptEscapedCommentOpener() {
        for (String query : List.of("Cod. 2\\/*", "(DEFAULT:(Cod. 2\\/*))", "\\/\\* text", "/\\*", "https\\:\\/\\/example.org\\/*")) {
            assertEquals(query, QueryInput.requireNoLocalParams(query), query);
        }
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies reject comment opener after an escaped backslash
     */
    @Test
    void requireNoLocalParams_shouldRejectCommentOpenerAfterAnEscapedBackslash() {
        assertRejected("a \\\\/* comment");
        assertRejected("a /*");
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies reject control characters
     */
    @Test
    void requireNoLocalParams_shouldRejectControlCharacters() {
        assertRejected("DC:a\u0001");
        assertRejected("\"a\u0000b\"");
        assertRejected("DC:a\u001f");
        assertRejected("DC:a\u007f");
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies accept non-sort markers
     */
    @Test
    void requireNoLocalParams_shouldAcceptNonSortMarkers() {
        String query = "MD_TITLE_UNTOKENIZED:\"\u0098Die\u009c Stadt\"";
        assertEquals(query, QueryInput.requireNoLocalParams(query));
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies accept plain text with braces
     */
    @Test
    void requireNoLocalParams_shouldAcceptPlainTextWithBraces() {
        for (String query : List.of("\"{Heft 3}\"", "Titel: Band 2!", "a { ! b", "x*/y", "YEAR:{1900 TO 2000}", "DC:a\tAND\r\nDC:b",
                "\"a \\\"b\\\" c\"", "DC:a\\:b", "\\u00fcber")) {
            assertEquals(query, QueryInput.requireNoLocalParams(query));
        }
        assertEquals(null, QueryInput.requireNoLocalParams(null));
    }

    /**
     * @see QueryInput#term(String, String)
     * @verifies escape query syntax
     */
    @Test
    void term_shouldEscapeQuerySyntax() {
        assertEquals("PI:a\\:b\\ \\{\\!join\\}\\\"", QueryInput.term("PI", "a:b {!join}\""));
    }

    /**
     * @see QueryInput#phrase(String, String)
     * @verifies escape backslashes and quotes
     */
    @Test
    void phrase_shouldEscapeBackslashesAndQuotes() {
        assertEquals("MD_TITLE:\"Zweites Kapitel: Das Siegel\"", QueryInput.phrase("MD_TITLE", "Zweites Kapitel: Das Siegel"));
        assertEquals("PI:\"a\\\" OR PI:*\\\\\"", QueryInput.phrase("PI", "a\" OR PI:*\\"));
    }

    /**
     * @see QueryInput#isAllowed(String)
     * @verifies return true for null and plain queries
     */
    @Test
    void isAllowed_shouldReturnTrueForNullAndPlainQueries() {
        assertTrue(QueryInput.isAllowed(null));
        assertTrue(QueryInput.isAllowed("+MD_TITLE:faust +DC:a"));
    }

    /**
     * @see QueryInput#isAllowed(String)
     * @verifies return false for queries with local parameters
     */
    @Test
    void isAllowed_shouldReturnFalseForQueriesWithLocalParameters() {
        assertFalse(QueryInput.isAllowed("{!join from=PI_TOPSTRUCT to=PI}ISWORK:true"));
        assertFalse(QueryInput.isAllowed("_query_:\"ISWORK:true\""));
    }

    /**
     * @see QueryInput#term(String, String)
     * @verifies reject null value
     */
    @Test
    void term_shouldRejectNullValue() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> QueryInput.term("PI", null));
        assertEquals("value may not be null", e.getMessage());
    }

    /**
     * @see QueryInput#phrase(String, String)
     * @verifies reject null value
     */
    @Test
    void phrase_shouldRejectNullValue() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> QueryInput.phrase("PI", null));
        assertEquals("value may not be null", e.getMessage());
    }

    /**
     * @see QueryInput#isKnownField(String)
     * @verifies accept index fields and their language variants
     */
    @Test
    void isKnownField_shouldAcceptIndexFieldsAndTheirLanguageVariants() {
        assertTrue(QueryInput.isKnownField("PI"));
        assertTrue(QueryInput.isKnownField("ISWORK"));
        assertTrue(QueryInput.isKnownField("MD_TITLE_LANG_EN"));
        assertFalse(QueryInput.isKnownField("MD_UNKNOWN"));
        assertFalse(QueryInput.isKnownField("PI:x OR PI"));
        assertFalse(QueryInput.isKnownField(null));
    }

    /**
     * @see QueryInput#isKnownField(String)
     * @verifies accept fields of any type
     */
    @Test
    void isKnownField_shouldAcceptFieldsOfAnyType() {
        // YEAR is a numeric field in the index
        assertTrue(QueryInput.isKnownField("YEAR"));
    }

    /**
     * @see QueryInput#isKnownField(String)
     * @verifies reload the field list once on a miss
     */
    @Test
    void isKnownField_shouldReloadTheFieldListOnceOnAMiss() throws Exception {
        Mockito.when(searchIndex.getAllIndexFieldNames()).thenReturn(List.of("PI"), List.of("PI", "MD_NEW"));

        assertTrue(QueryInput.isKnownField("MD_NEW"));
        Mockito.verify(searchIndex, Mockito.times(1)).loadSolrFields();
    }

    /**
     * @see QueryInput#isKnownField(String)
     * @verifies not reload the field list again within the interval
     */
    @Test
    void isKnownField_shouldNotReloadTheFieldListAgainWithinTheInterval() throws Exception {
        assertFalse(QueryInput.isKnownField("MD_UNKNOWN"));
        assertFalse(QueryInput.isKnownField("MD_OTHER"));
        assertTrue(QueryInput.isKnownField("PI"));
        Mockito.verify(searchIndex, Mockito.times(1)).loadSolrFields();
    }

    /**
     * @see QueryInput#withPlainSpaces(String)
     * @verifies replace tabs line breaks and other space characters
     */
    @Test
    void withPlainSpaces_shouldReplaceTabsLineBreaksAndOtherSpaceCharacters() {
        assertEquals("a b  c d e f g h", QueryInput.withPlainSpaces("a\tb\r\nc\u3000d\u00a0e\ff\u2028g\u000bh"));
        assertEquals("a b", QueryInput.withPlainSpaces("a b"));
        assertEquals(null, QueryInput.withPlainSpaces(null));
    }

    /**
     * @see QueryInput#requireNoLocalParams(String)
     * @verifies reject macro opener also if escaped
     */
    @Test
    void requireNoLocalParams_shouldRejectMacroOpenerAlsoIfEscaped() {
        assertRejected("{${x}!join from=PI_TOPSTRUCT to=PI}${x }MD_TITLE:x");
        assertRejected("MD_TITLE:${x}");
        assertRejected("MD_TITLE:\\$\\{x}");
        assertRejected("MD_TITLE:\\u0024\\u007Bx}");
        assertEquals("Preis $ 5 {Heft}", QueryInput.requireNoLocalParams("Preis $ 5 {Heft}"));
    }
}
