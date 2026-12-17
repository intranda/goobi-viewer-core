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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;

class QueryFormsTest extends AbstractTest {

    private static final String CONDITION = " +(ACCESSCONDITION:\"OPENACCESS\")";
    private static final String OTHER_CONDITION = " +(ACCESSCONDITION:\"OPENACCESS\" ACCESSCONDITION:\"restricted\")";
    private static final String JOIN = IndexAccess.AGGREGATION_QUERY_PREFIX;
    private static final String TITLE = "MD_TITLE:Siegel";

    /** Returns the aggregation join in the form {@link IndexAccess#aggregatedQuery(String, boolean)} builds it. */
    private static String aggregated(String rawQuery, String condition) {
        return JOIN + "+(" + rawQuery + ")" + condition;
    }

    /** Returns the nested join in the form {@link IndexAccess#joinQuery(String, String, String)} builds it. */
    private static String nestedJoin(String from, String to, String innerQuery, String condition) {
        return "_query_:\"{!join from=" + from + " to=" + to + "}" + IndexAccess.escapeForNestedQuery("+(" + innerQuery + ")" + condition) + "\"";
    }

    private static void assertAccepted(String query, String condition) {
        assertDoesNotThrow(() -> QueryForms.check(query, condition), query);
    }

    /**
     * @see QueryForms#check(String, String)
     * @verifies accept nesting up to the depth limit and reject deeper nesting
     */
    @Test
    void check_shouldAcceptNestingUpToTheDepthLimitAndRejectDeeperNesting() {
        String query = TITLE;
        for (int depth = 1; depth <= 4; depth++) {
            query = IndexAccess.embeddedQuery(query);
        }
        QueryForms.check(query, CONDITION);
        assertRejected(IndexAccess.embeddedQuery(query), CONDITION);
    }

    /**
     * @see QueryForms#checkValue(String)
     * @verifies accept identifiers
     */
    @Test
    void checkValue_shouldAcceptIdentifiers() {
        QueryForms.checkValue("PPN123456789");
        QueryForms.checkValue("urn:nbn:de:gbv:9-g-1234");
        QueryForms.checkValue(null);
    }

    /**
     * @see QueryForms#checkValue(String)
     * @verifies reject values with local parameters or nested queries
     */
    @Test
    void checkValue_shouldRejectValuesWithLocalParametersOrNestedQueries() {
        assertThrows(RejectedQueryException.class, () -> QueryForms.checkValue("{!join from=PI_TOPSTRUCT to=PI}ISWORK:true"));
        assertThrows(RejectedQueryException.class, () -> QueryForms.checkValue("x _query_:\"ISWORK:true\""));
    }

    private static void assertRejected(String query, String condition) {
        RejectedQueryException e = assertThrows(RejectedQueryException.class, () -> QueryForms.check(query, condition), query);
        assertEquals(QueryInput.MESSAGE, e.getMessage());
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies accept every server form
     */
    @Test
    void check_shouldAcceptEveryServerForm() {
        String dateItem = "(CALENDAR_DAY:[19010301 TO 19010304] "
                + nestedJoin("IDDOC", "IDDOC_OWNER", "CALENDAR_DAY:[19010301 TO 19010304]", CONDITION)
                + ")";
        for (String query : List.of(
                aggregated("+DC:a", CONDITION),
                aggregated("+DC:a", CONDITION) + " -BOOL_HIDE:true -DC:collection1",
                JOIN + CONDITION,
                "+(" + IndexAccess.embeddedQuery(aggregated("MD_TITLE:\"a \\\"b\\\" c\" a\\\\", CONDITION)) + ") -BOOL_HIDE:true",
                nestedJoin("PI_TOPSTRUCT", "PI", "+DOCTYPE:METADATA +MD_STREET:x +MD_CITY:y", CONDITION) + "^100.0",
                "+(" + dateItem + ")",
                aggregated("+(" + dateItem + ")", CONDITION),
                "+DC:a -" + nestedJoin("PI_TOPSTRUCT", "PI", "DC:b", CONDITION),
                " +((+DOCTYPE:DOCSTRCT +(MD_TITLE:a)) (+(FULLTEXT:(foo)) +"
                        + nestedJoin("IDDOC", "IDDOC_OWNERS", "+DOCTYPE:DOCSTRCT +(MD_TITLE:a) -BOOL_HIDE:true", CONDITION) + "))",
                "+{!terms f=PI_TOPSTRUCT}PPN1,PPN2 +DOCTYPE:DOCSTRCT",
                "{!cache=false}+PI_TOPSTRUCT:PPN1",
                "+(_query_:\"+(DEFAULT:x)\")",
                "MD_TITLE:\"{Heft 3}\" \"Titel: Band 2!\"",
                "")) {
            assertAccepted(query, CONDITION);
        }
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies accept nested and boosted joins with the condition
     */
    @Test
    void check_shouldAcceptNestedAndBoostedJoinsWithTheCondition() {
        String dateItem = "(CALENDAR_DAY:[19010301 TO 19010304] "
                + IndexAccess.escapeForNestedQuery(nestedJoin("IDDOC", "IDDOC_OWNER", "CALENDAR_DAY:[19010301 TO 19010304]", CONDITION)) + ")";
        String boosted = "+(_query_:\"" + IndexAccess.escapeForNestedQuery(JOIN + "+(+(DEFAULT:x " ) + dateItem
                + IndexAccess.escapeForNestedQuery("))" + CONDITION) + "\")";
        assertAccepted(boosted, CONDITION);
        // The query the main search sends for an advanced search with a date item, built by the search helper
        assertAccepted(SearchHelper.buildFinalQuery(IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION),
                "+(DEFAULT:x (CALENDAR_DAY:[19010301 TO 19010304]))", true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT), "");
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies accept joins without condition for an instance without condition
     */
    @Test
    void check_shouldAcceptJoinsWithoutConditionForAnInstanceWithoutCondition() {
        assertAccepted(JOIN + TITLE, "");
        assertAccepted("+(" + IndexAccess.embeddedQuery(JOIN + "+(" + TITLE + ")") + ")", "");
        assertAccepted(nestedJoin("IDDOC", "IDDOC_OWNER", "CALENDAR_DAY:19010301", ""), "");
        // The other rules still apply
        assertRejected("DC:x " + JOIN + TITLE, "");
        assertRejected("{!func}x", "");
        assertRejected("_query_:\"\\u007B!join from=PI_TOPSTRUCT to=PI}x\"", "");
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject join without condition
     */
    @Test
    void check_shouldRejectJoinWithoutCondition() {
        assertRejected(JOIN + TITLE, CONDITION);
        assertRejected(JOIN + "+(" + TITLE + ")", CONDITION);
        assertRejected("+(" + IndexAccess.embeddedQuery(JOIN + "+(" + TITLE + ")") + ")", CONDITION);
        assertRejected("+DC:x " + nestedJoin("PI_TOPSTRUCT", "PI", TITLE, ""), CONDITION);
        assertRejected("{!join from=IDDOC to=IDDOC_OWNER}" + TITLE, CONDITION);
        assertRejected("+" + nestedJoin("IDDOC", "IDDOC_OWNERS", "+DOCTYPE:DOCSTRCT +(" + TITLE + ")", ""), CONDITION);
        // The form in which precise expand queries are persisted, before the index access builds their join
        assertRejected("+_query_:\"{!join from=IDDOC to=IDDOC_OWNERS}+DOCTYPE:DOCSTRCT +(" + TITLE + ") _NESTED_FILTER_SUFFIX_\"", CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject join with a different condition
     */
    @Test
    void check_shouldRejectJoinWithADifferentCondition() {
        assertRejected(aggregated(TITLE, OTHER_CONDITION), CONDITION);
        assertRejected(nestedJoin("PI_TOPSTRUCT", "PI", TITLE, OTHER_CONDITION), CONDITION);
        assertRejected(aggregated(TITLE, CONDITION), OTHER_CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject condition outside the group
     */
    @Test
    void check_shouldRejectConditionOutsideTheGroup() {
        assertRejected("+(" + IndexAccess.embeddedQuery(JOIN + "+(" + TITLE + ")") + ")" + CONDITION, CONDITION);
        assertRejected(JOIN + "+(" + TITLE + " (x" + CONDITION + ")", CONDITION);
        assertRejected(JOIN + "+(" + TITLE + ") DC:x" + CONDITION, CONDITION);
        assertRejected(JOIN + "+(" + TITLE + " \"x)\")" + CONDITION.substring(0, 5), CONDITION);
        // The text the embedding wrote before nested literals were escaped completely: the literal closes early
        assertRejected("+(_query_:\"" + JOIN + "+(MD_TITLE:a\\\\( MD_TITLE:Siegel) MD_TITLE:x\\\\\\\\\" OR y\\\\\")"
                + CONDITION.replace("\"", "\\\"") + "\")", CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies find the end of the inner query after a terms query value with a bracket
     */
    @Test
    void check_shouldFindTheEndOfTheInnerQueryAfterATermsQueryValueWithABracket() {
        // The query parser ends the value at the space; the condition then sits inside an optional group of the inner query
        assertRejected(JOIN + "+({!terms f=PI_TOPSTRUCT}a[ " + TITLE + " ( ( x \\])" + CONDITION + " ) )", CONDITION);
        assertAccepted(aggregated("+{!terms f=PI_TOPSTRUCT}a,b " + TITLE, CONDITION), CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject condition made optional
     */
    @Test
    void check_shouldRejectConditionMadeOptional() {
        assertRejected(aggregated(TITLE, CONDITION) + " OR PI:*", CONDITION);
        assertRejected(aggregated(TITLE, CONDITION) + "||PI:*", CONDITION);
        assertRejected(aggregated(TITLE, CONDITION) + " or PI:*", CONDITION);
        assertAccepted(aggregated(TITLE, CONDITION) + " ORDER:1", CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject unknown local parameter
     */
    @Test
    void check_shouldRejectUnknownLocalParameter() {
        for (String query : List.of("{!func}x", "{!join from=EAD_NODE_ID to=EAD_NODE_ID}+(x)" + CONDITION,
                "{!join from=PI_TOPSTRUCT to=PI v=$q}+(x)" + CONDITION, "+DC:x {!terms f=DOCTYPE}PAGE", "{!cache=false}{!func}x",
                "DC:x /* y */",
                "_val_:\"query(x)\"")) {
            assertRejected(query, CONDITION);
        }
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject nested query not written by embeddedQuery
     */
    @Test
    void check_shouldRejectNestedQueryNotWrittenByEmbeddedQuery() {
        for (String query : List.of("\\_query\\_:\"x\"", "_quer\\y_:\"x\"", "\\u005fquery_:\"x\"", "_query_:x", "_query_:\"a\\(b\"",
                "_query_:\"x", "_query_:\"\\u007B!join from=PI_TOPSTRUCT to=PI}x\"", "_QUERY_:\"x\"", "_val_ :x", "x \\u005fval_:x")) {
            assertRejected(query, CONDITION);
        }
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies accept values in phrases and escaped values
     */
    @Test
    void check_shouldAcceptValuesInPhrasesAndEscapedValues() {
        String value = "_query_:\"{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel\" /* x";
        assertAccepted(QueryInput.phrase("MD_TITLE", value), CONDITION);
        assertAccepted(QueryInput.term("MD_TITLE", value), CONDITION);
        assertAccepted("+DC:x \\{!join from=PI_TOPSTRUCT to=PI}x a_query_:x", CONDITION);
        assertAccepted(aggregated(QueryInput.phrase("MD_TITLE", value), CONDITION), CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject quotation marks in unquoted range bounds
     */
    @Test
    void check_shouldRejectQuotationMarksInUnquotedRangeBounds() {
        String join = "\\u005fquery_:\\u007B!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:Siegel";
        for (String query : List.of(
                "+PI:idxtest_offen_gesperrte_kinder +MD_TITLE:[a\" TO *] +" + join + " +MD_TITLE:[a\" TO *]",
                "+PI:idxtest_offen_gesperrte_kinder +MD_TITLE:[a\" TO *] +" + join + " +MD_TITLE:\"x\"",
                "+PI:idxtest_offen_gesperrte_kinder +MD_TITLE:{a\" TO *] +" + join + " +MD_TITLE:{a\" TO *]",
                "+PI:idxtest_offen_gesperrte_kinder +MD_TITLE:[a\" TO *] +_query_:x +MD_TITLE:[a\" TO *]",
                "+MD_TITLE:[a TO *",
                aggregated("MD_TITLE:[a\" TO *] " + join + " MD_TITLE:[a\" TO *]", CONDITION),
                // The extended dismax parser splits clauses at these quotation marks
                "+PI:idxtest_offen_gesperrte_kinder +MD_TITLE:[aTO\"x \"] +" + join + " +MD_TITLE:[a TO z\"]",
                "MD_TITLE:[a\" TO *]", "MD_TITLE:[a TO b\"]", "MD_TITLE:[\"a\"bc TO *]", aggregated("MD_TITLE:[a\" TO *) b]", CONDITION))) {
            assertRejected(query, CONDITION);
        }
        for (String query : List.of("YEAR:[1900 TO *]", "MD_TITLE:[\"a b\" TO \"c d\"]", "CALENDAR_DAY:{19010301 TO 19010304}",
                "MD_TITLE:[a TO b} +DC:x", "MD_TITLE:[\"a\" TO *] +DC:\"x\"")) {
            assertAccepted(query, CONDITION);
        }
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject whitespace of the query parser other than the plain space outside phrases
     */
    @Test
    void check_shouldRejectWhitespaceOfTheQueryParserOtherThanThePlainSpaceOutsidePhrases() {
        String join = "\\u005fquery_:\\u007B!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:Siegel";
        for (String space : List.of("\t", "\n", "\r", "　")) {
            String query = "+PI:idxtest_offen_gesperrte_kinder +MD_TITLE:[a" + space + "\"x TO *] +" + join + " +MD_TITLE:[a TO z\"]";
            assertRejected(query, CONDITION);
            assertRejected("DC:a" + space + "DC:b", CONDITION);
            assertRejected("MD_TITLE:[a" + space + "b TO z]", CONDITION);
            assertRejected("MD_TITLE:[\"a\"" + space + "TO z]", CONDITION);
            assertRejected(aggregated("DC:a" + space + "DC:b", CONDITION), CONDITION);
            // Inside a phrase or a quoted range bound it is part of the value
            assertAccepted("MD_TITLE:\"a" + space + "b\"", CONDITION);
            assertAccepted("MD_TITLE:[\"a" + space + "b\" TO z]", CONDITION);
        }
        // Escaped, as ClientUtils.escapeQueryChars writes it, it is a term character
        assertAccepted("DC:a\\\tb DC:a\\　b DC:a\\\nb", CONDITION);
        assertAccepted(QueryInput.term("DC", "a\tb c　d\ne"), CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies accept other space characters as term characters
     */
    @Test
    void check_shouldAcceptOtherSpaceCharactersAsTermCharacters() {
        assertAccepted("DC:a\u00a0b DC:a\fb DC:a\u2028b", CONDITION);
        assertAccepted("DC:" + ClientUtils.escapeQueryChars("S.\u00a0123"), CONDITION);
        // In a range bound it is rejected, so the join after the quotation mark stays visible
        String join = "\\u005fquery_:\\u007B!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:Siegel";
        assertRejected("+PI:idxtest_offen_gesperrte_kinder +MD_TITLE:[a\u00a0\"x TO *] +" + join + " +MD_TITLE:[a TO z\"]", CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject backslashes in quoted range bounds
     */
    @Test
    void check_shouldRejectBackslashesInQuotedRangeBounds() {
        // The standard parser ends the quoted bound only at the quotation mark after the second range, the extended dismax parser after a\\
        String join = "\\u005fquery_:\\u007B!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:Siegel";
        assertRejected("MD_TITLE:[\"a\\\\\" TO *] +" + join + " \" TO *]", CONDITION);
        assertRejected("MD_TITLE:[\"a\\\\\" TO *] \" TO *] +DC:x", CONDITION);
        assertRejected("MD_TITLE:[\"a\\\"b\" TO *]", CONDITION);
        // Without a closing quotation mark the bound is unquoted and the quotation mark is rejected
        assertRejected("MD_TITLE:[\"a\\\" TO *]", CONDITION);
        assertAccepted("MD_TITLE:[\"a b\" TO *]", CONDITION);
        // An empty pair of quotation marks is an unquoted bound for the standard parser
        assertRejected("MD_TITLE:[\"\" TO *]", CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject nested query and function fields with any space before the colon
     */
    @Test
    void check_shouldRejectNestedQueryAndFunctionFieldsWithAnySpaceBeforeTheColon() {
        for (String space : List.of("", " ", "\f", " ", " ", " ", "\u001f")) {
            assertRejected("_val_" + space + ":1", CONDITION);
            assertRejected("PI:x\f_query_" + space + ":\"{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel\"", CONDITION);
            assertRejected("\\u005fval_" + space + ":1", CONDITION);
        }
        assertAccepted("MD_val_:1 _val_x:1", CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies read the value of a terms query as the query parser reads it
     */
    @Test
    void check_shouldReadTheValueOfATermsQueryAsTheQueryParserReadsIt() {
        assertAccepted("+{!terms f=PI_TOPSTRUCT}PPN123,idx_test-1.a +DOCTYPE:DOCSTRCT", CONDITION);
        assertAccepted("(+{!terms f=PI_TOPSTRUCT}a,b) MD_TITLE:x", CONDITION);
        // The value is a literal list, also where it contains query syntax
        assertAccepted("+{!terms f=PI_TOPSTRUCT}a:/x/,_query_:b", CONDITION);
        // An escaped space does not continue the value; the regular expression after it is rejected with the value
        assertRejected("MD_T{!terms f=PI_TOPSTRUCT}ITLE:a\\ /x/", CONDITION);
        for (String c : List.of("\\", "\"", "{", "^", "\t", "\n", "\u3000", "\u00a0", "\u2028")) {
            assertRejected("+{!terms f=PI_TOPSTRUCT}a" + c + "b +DOCTYPE:DOCSTRCT", CONDITION);
        }
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject space characters other than the plain space in unquoted range bounds
     */
    @Test
    void check_shouldRejectSpaceCharactersOtherThanThePlainSpaceInUnquotedRangeBounds() {
        String join = "+{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel";
        for (String space : List.of("\f", "\013", "\u2028", "\u2003", "\u00a0")) {
            assertRejected("+PI:idxtest_offen_gesperrte_kinder +MD_TITLE:[a" + space + "TO" + space + "\"x \"] " + join + " +MD_TITLE:[a TO z\"]",
                    CONDITION);
            assertRejected("MD_TITLE:[a" + space + "b TO z]", CONDITION);
            assertRejected("MD_TITLE:[a TO z" + space + "]", CONDITION);
            // In a quoted bound or a term it is part of the value
            assertAccepted("MD_TITLE:[\"a" + space + "b\" TO z]", CONDITION);
            assertAccepted("DC:a" + space + "b", CONDITION);
        }
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject slash that can start a regular expression
     */
    @Test
    void check_shouldRejectSlashThatCanStartARegularExpression() {
        String pi = "+PI:idxtest_offen_gesperrte_kinder ";
        assertRejected(pi + "MD_TITLE:/[ \"x]/ +{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel MD_TITLE:/[\"]/", CONDITION);
        assertRejected(pi + "MD_TITLE:/[ {x]/ +\\u005fquery_:\\u007B!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:Siegel MD_TITLE:/[}]/", CONDITION);
        assertRejected("MD_TITLE:/sieg.*/", CONDITION);
        assertRejected("/sieg.*/", CONDITION);
        assertRejected("DC:a /x", CONDITION);
        assertRejected("MD_TITLE:(/x/)", CONDITION);
        assertRejected("MD_TITLE:a^2/x/", CONDITION);
        assertRejected("MD_TITLE:a~2/x/", CONDITION);
        assertRejected("MD_TITLE:a~0.5/x/", CONDITION);
        assertRejected("MD_TITLE:\"a\"~2/x/", CONDITION);
        assertRejected("MD_TITLE:a* /x/", CONDITION);
        assertRejected("+MD_TITLE:-/x/", CONDITION);
        assertRejected(aggregated("MD_TITLE:/x/", CONDITION), CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies check slashes in a long term in linear time
     */
    @Test
    void check_shouldCheckSlashesInALongTermInLinearTime() {
        String query = "MD_TITLE:a" + "/a".repeat(100_000);
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> QueryForms.check(query, CONDITION));
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> assertRejected(query + " a^2/x/", CONDITION));
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies accept slash inside a term
     */
    @Test
    void check_shouldAcceptSlashInsideATerm() {
        assertAccepted("SUPERDEFAULT:(Band 1/2) DEFAULT:(Band 1/2)", CONDITION);
        assertAccepted("MD_SHELFMARK:Ms_/1 DC:a\\:/b", CONDITION);
        // Escaped, as ClientUtils.escapeQueryChars writes it, or inside a phrase, it is part of the value
        assertAccepted("MD_TITLE:\\/x\\/ MD_TITLE:\"/x/\" " + QueryInput.term("PI", "/a b/"), CONDITION);
        assertAccepted(aggregated("SUPERDEFAULT:(1/2)", CONDITION), CONDITION);
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject quotation mark that follows a term character
     */
    @Test
    void check_shouldRejectQuotationMarkThatFollowsATermCharacter() {
        for (String query : List.of("MD_TITLE:a\"b\"", "MD_TITLE:x\\\\\"y\"", "(DC:a)\"b\"", "DC:a^\"b\"")) {
            assertRejected(query, CONDITION);
        }
        for (String query : List.of("\"a\"", "MD_TITLE:\"a\"", "+\"a\" -\"b\" !\"c\"", "(\"a\")", "MD_TITLE:\"a\"~2")) {
            assertAccepted(query, CONDITION);
        }
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject join that does not start a level
     */
    @Test
    void check_shouldRejectJoinThatDoesNotStartALevel() {
        assertRejected("+DC:x " + aggregated(TITLE, CONDITION), CONDITION);
        assertRejected(" " + aggregated(TITLE, CONDITION), CONDITION);
        assertRejected("_query_:\" " + IndexAccess.escapeForNestedQuery(aggregated(TITLE, CONDITION)) + "\"", CONDITION);
        assertRejected(aggregated(TITLE + " " + JOIN + "x", CONDITION), CONDITION);
    }

    /**
     * @see QueryForms#checkLocalParamsQuery(SolrQuery)
     * @verifies accept the forms of the media lookup
     */
    @Test
    void checkLocalParamsQuery_shouldAcceptTheFormsOfTheMediaLookup() {
        SolrQuery query = new SolrQuery("{!cache=false}*:*");
        query.addFilterQuery("{!term cache=false f=PI_TOPSTRUCT v=$pi}");
        query.addFilterQuery("{!term f=DOCTYPE v=PAGE}");
        query.addFilterQuery("{!bool cache=false should=$files should=$top should=$grp}");
        query.addFilterQuery("{!prefix cache=false f=FILENAME v=$base}");
        query.set("files", "{!bool filter=$pif filter=$types}");
        query.set("types", "{!terms f=DOCTYPE}PAGE,DOWNLOAD_RESOURCE");
        query.set("grp", "+{!term f=DOCTYPE v=GROUP} +{!prefix f=THUMBNAIL v=$gtp}");
        // Values that term and prefix queries refer to are literal values
        query.set("pi", "{!join from=PI_TOPSTRUCT to=PI}x");
        query.set("base", "_query_:\"x\"");
        assertDoesNotThrow(() -> QueryForms.checkLocalParamsQuery(query));
    }

    /**
     * @see QueryForms#checkLocalParamsQuery(SolrQuery)
     * @verifies reject join in a referenced parameter
     */
    @Test
    void checkLocalParamsQuery_shouldRejectJoinInAReferencedParameter() {
        SolrQuery query = new SolrQuery("{!cache=false}*:*");
        query.addFilterQuery("{!bool should=$a}");
        query.set("a", "{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel");
        assertThrows(RejectedQueryException.class, () -> QueryForms.checkLocalParamsQuery(query));

        SolrQuery main = new SolrQuery("{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel");
        assertThrows(RejectedQueryException.class, () -> QueryForms.checkLocalParamsQuery(main));
        SolrQuery nested = new SolrQuery("*:*");
        nested.addFilterQuery("_query_:\"x\"");
        assertThrows(RejectedQueryException.class, () -> QueryForms.checkLocalParamsQuery(nested));
    }

    /**
     * @see QueryForms#check(String,String)
     * @verifies reject macros
     */
    @Test
    void check_shouldRejectMacros() {
        for (String query : List.of("{${x}!join from=PI_TOPSTRUCT to=PI}${x }MD_TITLE:x", "+MD_TITLE:${x}" + CONDITION,
                "+MD_TITLE:\"${x}\"" + CONDITION)) {
            assertRejected(query, CONDITION);
        }
    }

    /**
     * @see QueryForms#checkLocalParamsQuery(SolrQuery)
     * @verifies reject macros in checked parameters
     */
    @Test
    void checkLocalParamsQuery_shouldRejectMacrosInCheckedParameters() {
        SolrQuery query = new SolrQuery("{!cache=false}*:*");
        query.addFilterQuery("{!bool should=$a}");
        query.set("a", "{!term f=PI v=$pi}${x}");
        query.set("pi", "x");
        assertThrows(RejectedQueryException.class, () -> QueryForms.checkLocalParamsQuery(query));
        SolrQuery filter = new SolrQuery("*:*");
        filter.addFilterQuery("{${x}!join from=PI_TOPSTRUCT to=PI}${x }MD_TITLE:x");
        assertThrows(RejectedQueryException.class, () -> QueryForms.checkLocalParamsQuery(filter));
    }

    /**
     * @see QueryForms#checkNoMacro(String)
     * @verifies reject macro opener anywhere
     */
    @Test
    void checkNoMacro_shouldRejectMacroOpenerAnywhere() {
        for (String value : List.of("${x}", "a${", "\"x ${y} z\"", "{${x}!join from=PI to=PI}")) {
            assertThrows(RejectedQueryException.class, () -> QueryForms.checkNoMacro(value), value);
        }
    }

    /**
     * @see QueryForms#checkNoMacro(String)
     * @verifies accept dollar signs and braces that do not form a macro opener
     */
    @Test
    void checkNoMacro_shouldAcceptDollarSignsAndBracesThatDoNotFormAMacroOpener() {
        for (String value : Arrays.asList(null, "", "$ 5", "{Heft 3}", "$\\{x}", "{!bool should=$a}", "{$x}")) {
            assertDoesNotThrow(() -> QueryForms.checkNoMacro(value), value);
        }
    }

    /**
     * @see QueryForms#checkLocalParamsQuery(SolrQuery)
     * @verifies accept macro openers in literal values
     */
    @Test
    void checkLocalParamsQuery_shouldAcceptMacroOpenersInLiteralValues() {
        // Term and prefix queries use the referenced value literally; the search index sends it with macro expansion switched off
        SolrQuery query = new SolrQuery("{!cache=false}*:*");
        query.addFilterQuery("{!term cache=false f=PI v=$pi}");
        query.set("pi", "${x:seite 01.jpg}");
        assertDoesNotThrow(() -> QueryForms.checkLocalParamsQuery(query));
    }
}
