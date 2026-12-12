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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrSearchIndex;

class FilterInputTest extends AbstractTest {

    private SolrSearchIndex previousIndex;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        previousIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex searchIndex = Mockito.mock(SolrSearchIndex.class);
        Mockito.when(searchIndex.getAllFieldNames()).thenReturn(List.of("PI", "DC", "DOCSTRCT", "MD_TITLE"));
        Mockito.when(searchIndex.getAllBooleanFieldNames()).thenReturn(List.of("ISWORK"));
        DataManager.getInstance().injectSearchIndex(searchIndex);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
    }

    private static void assertRejected(String filter) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> FilterInput.parse(filter), filter);
        assertEquals(QueryInput.MESSAGE, e.getMessage());
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies accept field term
     */
    @Test
    void parse_shouldAcceptFieldTerm() {
        assertEquals("DC:idxtest", FilterInput.parse("DC:idxtest"));
        assertEquals("DC:a.b", FilterInput.parse("  DC:a.b "));
        assertEquals("ISWORK:true", FilterInput.parse("ISWORK:true"));
        assertNull(FilterInput.parse(null));
        assertEquals("", FilterInput.parse(" "));
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies accept boolean operators and parentheses
     */
    @Test
    void parse_shouldAcceptBooleanOperatorsAndParentheses() {
        assertEquals("DC:a AND (DOCSTRCT:monograph OR DOCSTRCT:volume)",
                FilterInput.parse("DC:a AND (DOCSTRCT:monograph OR DOCSTRCT:volume)"));
        assertEquals("DC:a AND NOT (DOCSTRCT:monograph)", FilterInput.parse("DC:a AND NOT(DOCSTRCT:monograph)"));
        assertEquals("NOT DC:a", FilterInput.parse("NOT DC:a"));
        assertEquals("((DC:a))", FilterInput.parse("( ( DC:a ) )"));
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies accept quoted values
     */
    @Test
    void parse_shouldAcceptQuotedValues() {
        assertEquals("MD_TITLE:\"{Heft 3} Band (2)\"", FilterInput.parse("MD_TITLE:\"{Heft 3} Band (2)\""));
        assertEquals("MD_TITLE:\"a \\\"b\\\" c\" OR DC:x", FilterInput.parse("MD_TITLE:\"a \\\"b\\\" c\" OR DC:x"));
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies escape query syntax in values
     */
    @Test
    void parse_shouldEscapeQuerySyntaxInValues() {
        assertEquals("PI:urn\\:nbn\\:de\\:1", FilterInput.parse("PI:urn:nbn:de:1"));
        assertEquals("DC:a\\*", FilterInput.parse("DC:a\\*"));
        assertEquals("DC:a\\[b", FilterInput.parse("DC:a[b"));
        assertEquals("DC:x\\{y\\}", FilterInput.parse("DC:x{y}"));
        assertEquals("DC:a\\ b", FilterInput.parse("DC:a\\ b"));
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies return a form that parses to itself
     */
    @Test
    void parse_shouldReturnAFormThatParsesToItself() {
        for (String filter : List.of("PI:urn:nbn:de:1 OR DC:x{y}", "MD_TITLE:\"a \\\"b\\\" c\"", "DC:a AND NOT(DOCSTRCT:m OR DC:a\\ b)",
                "+DC:a.b* -DOCSTRCT:volume", "+(DC:a OR DC:b) -PI:x\\*y", "PI:[a\\:1 TO *} AND DC:*", "DC:a?c")) {
            String parsed = FilterInput.parse(filter);
            assertEquals(parsed, FilterInput.parse(parsed), filter);
        }
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies accept signed clauses
     */
    @Test
    void parse_shouldAcceptSignedClauses() {
        assertEquals("+DC:idxtest -DOCSTRCT:volume", FilterInput.parse("+DC:idxtest -DOCSTRCT:volume"));
        assertEquals("-DC:a", FilterInput.parse("-DC:a"));
        assertEquals("+(DC:a OR DC:b) -(DOCSTRCT:volume)", FilterInput.parse("+(DC:a OR DC:b)   -( DOCSTRCT:volume )"));
        assertEquals("+DC:a -DC:b OR DC:c", FilterInput.parse("+DC:a -DC:b OR DC:c"));
        assertEquals("NOT DC:a AND NOT (DC:b)", FilterInput.parse("NOT DC:a AND NOT (DC:b)"));
        assertEquals("DC:a\\-b", FilterInput.parse("DC:a-b"));
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies accept ranges
     */
    @Test
    void parse_shouldAcceptRanges() {
        assertEquals("PI:[a TO b]", FilterInput.parse("PI:[a TO b]"));
        assertEquals("PI:{a TO b}", FilterInput.parse("PI:{a  TO  b}"));
        assertEquals("PI:[* TO b}", FilterInput.parse("PI:[* TO b}"));
        assertEquals("PI:[2020\\-01\\-01T00\\:00\\:00Z TO *]", FilterInput.parse("PI:[2020-01-01T00:00:00Z TO *]"));
        assertEquals("PI:[\\* TO b\\:c]", FilterInput.parse("PI:[\\* TO b:c]"));
        assertEquals("+PI:[1 TO 2] -DC:a", FilterInput.parse("+PI:[1 TO 2] -DC:a"));
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies accept wildcards and the field exists form
     */
    @Test
    void parse_shouldAcceptWildcardsAndTheFieldExistsForm() {
        assertEquals("DC:*", FilterInput.parse("DC:*"));
        assertEquals("DC:a.b*", FilterInput.parse("DC:a.b*"));
        assertEquals("DC:a?c\\:d*", FilterInput.parse("DC:a?c:d*"));
        assertEquals("MD_TITLE:\"a*\"", FilterInput.parse("MD_TITLE:\"a*\""));
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies reject local params
     */
    @Test
    void parse_shouldRejectLocalParams() {
        assertRejected("{!join from=PI_TOPSTRUCT to=PI}DC:a");
        assertRejected("{!child of='*:* -PI:x'}+PI:x");
        assertRejected("MD_TITLE:\"{!join\"");
        assertRejected("_query_:\"x\"");
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies reject unknown field
     */
    @Test
    void parse_shouldRejectUnknownField() {
        assertRejected("UNKNOWNFIELD:x");
        assertRejected("DC:a OR UNKNOWNFIELD:x");
        assertRejected("D\\C:a");
        assertRejected(":a");
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies reject unbalanced parentheses
     */
    @Test
    void parse_shouldRejectUnbalancedParentheses() {
        assertRejected("DC:a)");
        assertRejected("(DC:a");
        assertRejected("()");
        assertRejected("(".repeat(FilterInput.MAX_DEPTH + 1) + "DC:a" + ")".repeat(FilterInput.MAX_DEPTH + 1));
    }

    /**
     * @see FilterInput#isValid(String)
     * @verifies return true for filter in the grammar
     */
    @Test
    void isValid_shouldReturnTrueForFilterInTheGrammar() {
        assertTrue(FilterInput.isValid("DC:a AND (DOCSTRCT:monograph OR DOCSTRCT:volume)"));
        assertTrue(FilterInput.isValid(""));
        assertTrue(FilterInput.isValid(null));
    }

    /**
     * @see FilterInput#isValid(String)
     * @verifies return false for filter outside the grammar
     */
    @Test
    void isValid_shouldReturnFalseForFilterOutsideTheGrammar() {
        assertFalse(FilterInput.isValid("DC:a DC:b"));
        assertFalse(FilterInput.isValid("UNKNOWNFIELD:x"));
        assertFalse(FilterInput.isValid("{!join from=PI_TOPSTRUCT to=PI}DC:a"));
    }

    /**
     * @see FilterInput#parse(String)
     * @verifies reject syntax outside the grammar
     */
    @Test
    void parse_shouldRejectSyntaxOutsideTheGrammar() {
        for (String filter : List.of("*:*", "DC:a DC:b", "+DC:a DC:b", "DC:a -DC:b", "DC:a && DC:b", "DC:a and DC:b", "DC:a AND",
                "OR DC:a", "DC:", "DC:\"\"", "DC:\"open", "DC:a\"b", "MD_TITLE:\"a\"~2", "a", "DC:a\\", "DC:a NOT DC:b", "+ DC:a",
                "+-DC:a", "+NOT DC:a", "NOT +DC:a", "NOT NOT DC:a", "NOT -(DC:a)", "DC:AND", "DC:OR", "DC:NOT", "DC:\\AND",
                "+DC:NOT -DC:a", "PI:[\\* TO b\\]]", "PI:[a\\} TO b]", "DC:a^2 DC:b", "DC:[a to b]", "DC:[a TO]", "DC:[a TO b c]",
                "DC:[a TO b", "DC:[a\\ b TO c]",
                "DC:[a TO b]x", "DC:[", "+*:*", "*")) {
            assertRejected(filter);
        }
    }
}
