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

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;

class SearchQueryItemIT extends AbstractSolrEnabledTest {

    /**
     * @see SearchQueryItem#removeLine(SearchQueryItemLine)
     * @verifies remove line correctly
     */
    @Test
    void removeLine_shouldRemoveLineCorrectly() {
        // Add a second line so the item has two lines, then remove one
        SearchQueryItem item = new SearchQueryItem();
        item.addNewLine(0);
        Assertions.assertEquals(2, item.getLines().size());
        SearchQueryItemLine lineToRemove = item.getLines().get(1);
        Assertions.assertTrue(item.removeLine(lineToRemove));
        Assertions.assertEquals(1, item.getLines().size());
    }

    /**
     * @see SearchQueryItem#removeLine(SearchQueryItemLine)
     * @verifies not remove last remaining line
     */
    @Test
    void removeLine_shouldNotRemoveLastRemainingLine() {
        // With only one line in the item, removeLine should return false
        SearchQueryItem item = new SearchQueryItem();
        Assertions.assertEquals(1, item.getLines().size());
        SearchQueryItemLine onlyLine = item.getLines().get(0);
        Assertions.assertFalse(item.removeLine(onlyLine));
        Assertions.assertEquals(1, item.getLines().size());
    }

    /**
     * @see SearchQueryItem#toggleValue(String)
     * @verifies set values correctly
     */
    @Test
    void toggleValue_shouldSetValuesCorrectly() {
        // Toggling a value that is not yet set should add it to the first line's values
        SearchQueryItem item = new SearchQueryItem();
        Assertions.assertFalse(item.isValueSet("testval"));
        item.toggleValue("testval");
        Assertions.assertTrue(item.isValueSet("testval"));
    }

    /**
     * @see SearchQueryItem#toggleValue(String)
     * @verifies unset values correctly
     */
    @Test
    void toggleValue_shouldUnsetValuesCorrectly() {
        // Toggling an already-set value should remove it from the first line's values
        SearchQueryItem item = new SearchQueryItem();
        item.toggleValue("testval");
        Assertions.assertTrue(item.isValueSet("testval"));
        item.toggleValue("testval");
        Assertions.assertFalse(item.isValueSet("testval"));
    }


    /**
     * @verifies build solr queries for o r a n d phrase search multi value and multi line item configurations
     */
    @Test
    void generateQuery_shouldBuildSolrQueriesForORANDPhraseSearchMultiValueAndMultiLineItemConfigurations() {
        {
            SearchQueryItem item = new SearchQueryItem();
            item.setOperator(SearchItemOperator.OR);
            item.setField(SearchHelper.SEARCH_FILTER_ALL.getField());
            item.setValue("foo bar");
            Set<String> searchTerms = new HashSet<>(2);
            Assertions.assertEquals(
                    "(SUPERDEFAULT:(foo bar) SUPERFULLTEXT:(foo bar) SUPERUGCTERMS:(foo bar) SUPERSEARCHTERMS_ARCHIVE:(foo bar) DEFAULT:(foo bar)"
                            + " FULLTEXT:(foo bar) NORMDATATERMS:(foo bar) UGCTERMS:(foo bar) ANNOTATION_TEXT:(foo bar) SEARCHTERMS_ARCHIVE:(foo bar) CMS_TEXT_ALL:(foo bar))",
                    item.generateQuery(searchTerms, true, false));
            Assertions.assertTrue(searchTerms.contains("foo"));
            Assertions.assertTrue(searchTerms.contains("bar"));
        }
        {
            SearchQueryItem item = new SearchQueryItem();
            item.setOperator(SearchItemOperator.AND);
            item.setField("MD_TITLE");
            item.setValue("bla \"blup\" -nein");
            Set<String> searchTerms = new HashSet<>(0);
            Assertions.assertEquals("+(MD_TITLE:(bla AND \\\"blup\\\" -nein))", item.generateQuery(searchTerms, true, false));
            Assertions.assertTrue(searchTerms.isEmpty());
        }
        {
            SearchQueryItem item = new SearchQueryItem();
            item.setField(SolrConstants.FULLTEXT);
            item.setValue("\"lorem ipsum dolor sit amet\"");
            Set<String> searchTerms = new HashSet<>(1);
            Assertions.assertEquals("+(SUPERFULLTEXT:\"lorem ipsum dolor sit amet\" FULLTEXT:\"lorem ipsum dolor sit amet\")",
                    item.generateQuery(searchTerms, true, false));
            Assertions.assertTrue(searchTerms.contains("lorem ipsum dolor sit amet"));
        }
        // Auto-tokenize phrase search field if so configured
        {
            SearchQueryItem item = new SearchQueryItem();
            item.setField("MD_TITLE");
            item.setValue("\"lorem ipsum dolor sit amet\"");
            Set<String> searchTerms = new HashSet<>(0);
            Assertions.assertEquals("+(MD_TITLE" + SolrConstants.SUFFIX_UNTOKENIZED + ":\"lorem ipsum dolor sit amet\")",
                    item.generateQuery(searchTerms, true, false));
            Assertions.assertTrue(searchTerms.isEmpty());
        }
        // Multiple values
        {
            SearchQueryItem item = new SearchQueryItem();
            item.setField("DOCSTRCT"); // selected field must be configured in a way that will return SolrQueryItem.isDisplaySelectItems() == true
            item.getLines().get(0).getValues().add("foo bar");
            item.getLines().get(0).getValues().add("lorem ipsum");
            Set<String> searchTerms = new HashSet<>(0);
            Assertions.assertEquals("+(DOCSTRCT:\"foo bar\" DOCSTRCT:\"lorem ipsum\")", item.generateQuery(searchTerms, true, false));
            Assertions.assertTrue(searchTerms.isEmpty());
        }
        // Multiple lines
        {
            SearchQueryItem item = new SearchQueryItem();
            Assertions.assertTrue(item.addNewLine(0));
            item.setField("MD_FOO"); // selected field must be configured in a way that will return SolrQueryItem.isDisplaySelectItems() == true
            item.getLines().get(0).getValues().add("foo bar");
            item.getLines().get(1).getValues().add("lorem ipsum");
            Set<String> searchTerms = new HashSet<>(0);
            Assertions.assertEquals("+((MD_FOO:(foo AND bar)) (MD_FOO:(lorem AND ipsum)))", item.generateQuery(searchTerms, true, false));
            Assertions.assertTrue(searchTerms.isEmpty());
            
            item.getLines().get(0).setOperator(SearchItemOperator.AND);
            item.getLines().get(1).setOperator(SearchItemOperator.AND);
            Assertions.assertEquals("+(+(MD_FOO:(foo AND bar)) +(MD_FOO:(lorem AND ipsum)))", item.generateQuery(searchTerms, true, false));
        }
    }

    /**
     * @see SearchQueryItem#generateQuery(Set,boolean)
     * @verifies escape reserved characters
     */
    @Test
    void generateQuery_shouldEscapeReservedCharacters() {
        {
            SearchQueryItem item = new SearchQueryItem();
            item.setOperator(SearchItemOperator.OR);
            item.setField(SolrConstants.DEFAULT);
            item.setValue("[foo] {bar} \"baz\"");
            Set<String> searchTerms = new HashSet<>(2);
            Assertions.assertEquals("(SUPERDEFAULT:(\\[foo\\] AND \\{bar\\} AND \\\"baz\\\") DEFAULT:(\\[foo\\] AND \\{bar\\} AND \\\"baz\\\"))",
                    item.generateQuery(searchTerms, true, false));
        }
        {
            // Phrase searches should NOT have escaped terms (double quotes should always be escaped, though)
            SearchQueryItem item = new SearchQueryItem();
            item.setField(SolrConstants.DEFAULT);
            item.setValue("\"[foo] :bar: \"baz\"\"");
            Set<String> searchTerms = new HashSet<>(2);
            Assertions.assertEquals("+(SUPERDEFAULT:\"[foo] :bar: \\\"baz\\\"\" DEFAULT:\"[foo] :bar: \\\"baz\\\"\")", item.generateQuery(searchTerms, true, false));
        }
    }

    /**
     * @see SearchQueryItem#generateQuery(Set,boolean)
     * @verifies always use OR operator if searching in all fields
     */
    @Test
    void generateQuery_shouldAlwaysUseOROperatorIfSearchingInAllFields() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SearchHelper.SEARCH_FILTER_ALL.getField());
        item.setValue("foo bar");
        Set<String> searchTerms = new HashSet<>(2);
        Assertions.assertEquals(
                "+(SUPERDEFAULT:(foo bar) SUPERFULLTEXT:(foo bar) SUPERUGCTERMS:(foo bar) SUPERSEARCHTERMS_ARCHIVE:(foo bar) DEFAULT:(foo bar)"
                        + " FULLTEXT:(foo bar) NORMDATATERMS:(foo bar) UGCTERMS:(foo bar) ANNOTATION_TEXT:(foo bar) SEARCHTERMS_ARCHIVE:(foo bar) CMS_TEXT_ALL:(foo bar))",
                item.generateQuery(searchTerms, true, false));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set,boolean)
     * @verifies preserve truncation
     */
    @Test
    void generateQuery_shouldPreserveTruncation() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SearchHelper.SEARCH_FILTER_ALL.getField());
        item.setValue("*foo*");
        Set<String> searchTerms = new HashSet<>(2);
        Assertions.assertEquals(
                "+(SUPERDEFAULT:(*foo*) SUPERFULLTEXT:(*foo*) SUPERUGCTERMS:(*foo*) SUPERSEARCHTERMS_ARCHIVE:(*foo*) DEFAULT:(*foo*)"
                        + " FULLTEXT:(*foo*) NORMDATATERMS:(*foo*) UGCTERMS:(*foo*) ANNOTATION_TEXT:(*foo*) SEARCHTERMS_ARCHIVE:(*foo*) CMS_TEXT_ALL:(*foo*))",
                item.generateQuery(searchTerms, true, false));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set<String>, boolean, boolean)
     * @verifies add fuzzy search operator
     */
    @Test
    void generateQuery_shouldAddFuzzySearchOperator() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField("MD_TITLE");
        item.setValue("fooo bar");
        Set<String> searchTerms = new HashSet<>(2);
        Assertions.assertEquals("+(MD_TITLE:((fooo fooo~1) AND (bar)))", item.generateQuery(searchTerms, true, true));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set<String>, boolean, boolean)
     * @verifies add fuzzy search operator with wildcards
     */
    @Test
    void generateQuery_shouldAddFuzzySearchOperatorWithWildcards() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField("MD_TITLE");
        item.setValue("*fooo* *bar*");
        Set<String> searchTerms = new HashSet<>(2);
        Assertions.assertEquals("+(MD_TITLE:((*fooo* fooo~1) AND (*bar*)))", item.generateQuery(searchTerms, true, true));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set,boolean)
     * @verifies add fuzzy search operator with hyphen
     */
    @Test
    void generateQuery_shouldAddFuzzySearchOperatorWithHyphen() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField("MD_TITLE");
        item.setValue("foo-bar");
        Set<String> searchTerms = new HashSet<>(2);
        Assertions.assertEquals("+(MD_TITLE:((foo\\-bar foo\\-bar~1)))", item.generateQuery(searchTerms, true, true));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set,boolean)
     * @verifies build range query with trimmed boundary values including negative numbers
     */
    @Test
    void generateQuery_shouldBuildRangeQueryWithTrimmedBoundaryValuesIncludingNegativeNumbers() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField("MD_YEARPUBLISH");
        item.setValue(" 1900 ");
        item.setValue2(" 2020 ");
        Assertions.assertEquals("+(MD_YEARPUBLISH:([1900 TO 2020]))", item.generateQuery(new HashSet<>(), true, false));

        item = new SearchQueryItem();
        item.setField("MD_YEARPUBLISH");
        item.setValue(" -1500 ");
        item.setValue2(" -5 ");
        Assertions.assertEquals("+(MD_YEARPUBLISH:([-1500 TO -5]))", item.generateQuery(new HashSet<>(), true, false));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set,boolean,boolean,int)
     * @verifies append proximity search distance to FULLTEXT phrase query
     */
    @Test
    void generateQuery_shouldAppendProximitySearchDistanceToFULLTEXTPhraseQuery() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField(SolrConstants.FULLTEXT);
        item.setValue("\"foo bar\"~10");
        Set<String> searchTerms = new HashSet<>(2);
        Assertions.assertEquals("+(" + SolrConstants.SUPERFULLTEXT + ":\"foo bar\"~10 " + SolrConstants.FULLTEXT + ":\"foo bar\"~10)",
                item.generateQuery(searchTerms, true, false));
    }

    /**
     * @see SearchQueryItem#toggleDisplaySelectItems()
     * @verifies set displaySelectItems false if searching in all fields
     */
    @Test
    void toggleDisplaySelectItems_shouldSetDisplaySelectItemsFalseIfSearchingInAllFields() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField(SearchHelper.SEARCH_FILTER_ALL.getField());
        item.setDisplaySelectItems(true);
        item.toggleDisplaySelectItems();
        Assertions.assertFalse(item.isDisplaySelectItems());
    }

    /**
     * @see SearchQueryItem#toggleDisplaySelectItems()
     * @verifies set displaySelectItems false if searching in fulltext
     */
    @Test
    void toggleDisplaySelectItems_shouldSetDisplaySelectItemsFalseIfSearchingInFulltext() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField(SolrConstants.FULLTEXT);
        item.setDisplaySelectItems(true);
        item.toggleDisplaySelectItems();
        Assertions.assertFalse(item.isDisplaySelectItems());
    }

    /**
     * @see SearchQueryItem#toggleDisplaySelectItems()
     * @verifies set displaySelectItems true if value count below threshold
     */
    @Test
    void toggleDisplaySelectItems_shouldSetDisplaySelectItemsTrueIfValueCountBelowThreshold() throws Exception {
        AccessScenarios.bindFacesContext(AccessScenario.SUPERUSER);
        try {
            SearchQueryItem item = new SearchQueryItem();
            item.setField(SolrConstants.EVENTTYPE);
            item.toggleDisplaySelectItems();
            Assertions.assertTrue(item.isDisplaySelectItems());
        } finally {
            AccessScenarios.reset();
        }
    }

    /**
     * @see SearchQueryItem#toggleDisplaySelectItems()
     * @verifies set displaySelectItems false if value count above threshold
     */
    @Test
    void toggleDisplaySelectItems_shouldSetDisplaySelectItemsFalseIfValueCountAboveThreshold() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField(SolrConstants.PI);
        item.toggleDisplaySelectItems();
        Assertions.assertFalse(item.isDisplaySelectItems());
    }

    /**
     * @see SearchQueryItem#toggleDisplaySelectItems()
     * @verifies set displaySelectItems false if value count zero
     */
    @Test
    void toggleDisplaySelectItems_shouldSetDisplaySelectItemsFalseIfValueCountZero() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField("MD_NO_SUCH_FIELD");
        item.toggleDisplaySelectItems();
        Assertions.assertFalse(item.isDisplaySelectItems());
    }

    /**
     * @see SearchQueryItem#getLabel()
     * @verifies return field if label empty
     */
    @Test
    void getLabel_shouldReturnFieldIfLabelEmpty() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField("MD_FIELD");
        Assertions.assertEquals("MD_FIELD", item.getLabel());
    }

    /**
     * @see SearchQueryItem#convertDatepickerValueToSolrDate(String)
     * @verifies convert german dates correctly
     */
    @Test
    void convertDatepickerValueToSolrDate_shouldConvertGermanDatesCorrectly() {
        Assertions.assertEquals("20240315", SearchQueryItem.convertDatepickerValueToSolrDate("15.3.2024"));
        Assertions.assertEquals("20240315", SearchQueryItem.convertDatepickerValueToSolrDate("15.03.2024"));
        Assertions.assertEquals("20240101", SearchQueryItem.convertDatepickerValueToSolrDate("1.1.2024"));
    }

    /**
     * @see SearchQueryItem#convertDatepickerValueToSolrDate(String)
     * @verifies convert english dates correctly
     */
    @Test
    void convertDatepickerValueToSolrDate_shouldConvertEnglishDatesCorrectly() {
        Assertions.assertEquals("20240315", SearchQueryItem.convertDatepickerValueToSolrDate("3/15/2024"));
        Assertions.assertEquals("20240315", SearchQueryItem.convertDatepickerValueToSolrDate("03/15/2024"));
        Assertions.assertEquals("20240101", SearchQueryItem.convertDatepickerValueToSolrDate("1/1/2024"));
    }

    /**
     * @see SearchQueryItem#convertDatepickerValueToSolrDate(String)
     * @verifies return value if it could not be parsed
     */
    @Test
    void convertDatepickerValueToSolrDate_shouldReturnValueIfItCouldNotBeParsed() {
        Assertions.assertEquals("not-a-date", SearchQueryItem.convertDatepickerValueToSolrDate("not-a-date"));
        Assertions.assertEquals("", SearchQueryItem.convertDatepickerValueToSolrDate(""));
        Assertions.assertNull(SearchQueryItem.convertDatepickerValueToSolrDate(null));
    }

    /**
     * Regression test for ConcurrentModificationException during JSF c:forEach iteration
     * over queryItem.lines on searchAdvanced.xhtml: a concurrent request on the
     * SessionScoped SearchBean can mutate the lines list while another thread iterates.
     * With ArrayList this throws CME; with CopyOnWriteArrayList the iterator works on a
     * snapshot and ignores the change.
     *
     * @see SearchQueryItem#getLines()
     * @verifies allow safe iteration during concurrent modification
     */
    @Test
    void getLines_shouldAllowSafeIterationDuringConcurrentModification() {
        SearchQueryItem item = new SearchQueryItem();
        item.addNewLine(0);
        item.addNewLine(1);
        Assertions.assertEquals(3, item.getLines().size());

        int seen = 0;
        for (SearchQueryItemLine line : item.getLines()) {
            Assertions.assertNotNull(line);
            if (seen == 0) {
                // Mutate during iteration to simulate a concurrent request triggering reset().
                item.reset();
            }
            seen++;
        }
        Assertions.assertEquals(3, seen, "iterator must complete on the original snapshot");
        Assertions.assertEquals(1, item.getLines().size(), "post-iteration list reflects the reset");
    }

    /**
     * @see SearchQueryItem#convertDatepickerValueToSolrDate(String)
     * @verifies pass through already converted values silently
     */
    @Test
    void convertDatepickerValueToSolrDate_shouldPassThroughAlreadyConvertedValuesSilently() {
        // Already in Solr yyyyMMdd format — must be returned unchanged
        // so bookmarked URLs with correct values keep working.
        Assertions.assertEquals("19950111", SearchQueryItem.convertDatepickerValueToSolrDate("19950111"));
        Assertions.assertEquals("20240315", SearchQueryItem.convertDatepickerValueToSolrDate("20240315"));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set, boolean, boolean)
     * @verifies normalize CALENDAR_DAY value to yyyyMMdd when given as locale date
     */
    @Test
    void generateQuery_shouldNormalizeCalendarDayValueToYyyyMMddWhenGivenAsLocaleDate() {
        // Production regression: YEARMONTHDAY:(11.01.1995) was rejected by Solr as
        // "Invalid Number". The query item must convert DE/EN date strings to yyyyMMdd
        // even when the field is not configured as datepicker (e.g. searchInRecord paths).
        String expectedSingleDay = "+(" + SolrConstants.CALENDAR_DAY + ":19950111)";

        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("11.01.1995");
        Assertions.assertEquals(expectedSingleDay, item.generateQuery(new HashSet<>(), true, false));

        // Same for English-formatted dates
        item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("1/11/1995");
        Assertions.assertEquals(expectedSingleDay, item.generateQuery(new HashSet<>(), true, false));

        // Already-correct values must pass through unchanged
        item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("19950111");
        Assertions.assertEquals(expectedSingleDay, item.generateQuery(new HashSet<>(), true, false));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set, boolean, boolean)
     * @verifies build CALENDAR_DAY range when both values are set even without datepicker config
     */
    @Test
    void generateQuery_shouldBuildCalendarDayRangeWhenBothValuesAreSetEvenWithoutDatepickerConfig() {
        // searchInRecord(piField, piValue, date1, date2) populates queryItem 2 with
        // YEARMONTHDAY + value/value2 programmatically. The field config in this scenario
        // typically has neither range nor datepicker set, so the range query must be built
        // from the field name alone — otherwise value2 is silently dropped and the user
        // gets a single-day match instead of the requested range.
        String expectedRange = "+(" + SolrConstants.CALENDAR_DAY + ":[19950111 TO 19951231])";

        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("11.01.1995");
        item.setValue2("31.12.1995");
        Assertions.assertEquals(expectedRange, item.generateQuery(new HashSet<>(), true, false));

        // Already-converted values must pass through unchanged
        item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("19950111");
        item.setValue2("19951231");
        Assertions.assertEquals(expectedRange, item.generateQuery(new HashSet<>(), true, false));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set, boolean, boolean)
     * @verifies emit the calendar day condition without local parameters
     */
    @Test
    void generateQuery_shouldEmitTheCalendarDayConditionWithoutLocalParameters() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("11.01.1878");
        item.setValue2("31.12.1878");
        String query = item.generateQuery(new HashSet<>(), true, false);
        Assertions.assertEquals("+(" + SolrConstants.CALENDAR_DAY + ":[18780111 TO 18781231])", query);
        Assertions.assertDoesNotThrow(() -> QueryInput.requireNoLocalParams(query));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set, boolean, boolean)
     * @verifies produce no date condition for a bound that is not a date
     */
    @Test
    void generateQuery_shouldProduceNoDateConditionForABoundThatIsNotADate() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("1901\" OR PI:*");
        Assertions.assertEquals("", item.generateQuery(new HashSet<>(), true, false));

        item.setValue("19010301");
        item.setValue2("31.13.1901");
        Assertions.assertEquals("", item.generateQuery(new HashSet<>(), true, false));

        item.setValue("19010301");
        item.setValue2("*");
        Assertions.assertEquals("+(" + SolrConstants.CALENDAR_DAY + ":[19010301 TO *])", item.generateQuery(new HashSet<>(), true, false));
    }

    /**
     * @see SearchQueryItem#generateQuery(Set,boolean,boolean)
     * @verifies return empty string if no line produces a condition
     */
    @Test
    void generateQuery_shouldReturnEmptyStringIfNoLineProducesACondition() {
        SearchQueryItem item = new SearchQueryItem();
        item.setOperator(SearchItemOperator.AND);
        item.setField(SolrConstants.CALENDAR_DAY);
        item.addNewLine(0);
        item.getLines().get(0).setValue("1901\" OR PI:*");
        item.getLines().get(1).setValue("31.13.1901");
        Assertions.assertEquals("", item.generateQuery(new HashSet<>(), true, false));
    }

    /**
     * @see SearchQueryItem#isRangeQuery()
     * @verifies return true for CALENDAR_DAY field with both values set
     */
    @Test
    void isRangeQuery_shouldReturnTrueForCALENDAR_DAYFieldWithBothValuesSet() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("01.01.1995");
        item.setValue2("31.12.1995");
        Assertions.assertTrue(item.isRangeQuery());
    }

    /**
     * @see SearchQueryItem#isRangeQuery()
     * @verifies return false if value2 blank
     */
    @Test
    void isRangeQuery_shouldReturnFalseIfValue2Blank() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField(SolrConstants.CALENDAR_DAY);
        item.setValue("01.01.1995");
        Assertions.assertFalse(item.isRangeQuery());
        item.setValue2(" ");
        Assertions.assertFalse(item.isRangeQuery());
    }

    /**
     * @see SearchQueryItem#isRangeQuery()
     * @verifies return false if field not range datepicker or CALENDAR_DAY
     */
    @Test
    void isRangeQuery_shouldReturnFalseIfFieldNotRangeDatepickerOrCALENDAR_DAY() {
        SearchQueryItem item = new SearchQueryItem();
        item.setField("MD_TITLE");
        item.setValue("foo");
        item.setValue2("bar");
        Assertions.assertFalse(item.isRangeQuery());
    }
}
