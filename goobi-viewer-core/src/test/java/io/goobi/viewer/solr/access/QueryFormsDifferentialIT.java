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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.text.StringEscapeUtils;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrRequest.METHOD;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrException;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.search.query.SimpleQueryBuilder;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.SolrTools;

/**
 * Compares the query check of the index access with the query parser of the test index.
 *
 * <p>Every query of a corpus (earlier probe queries, the forms the server builds and deterministic mutations of both) that the check accepts
 * with the anonymous access condition is sent to the index as main query (standard and extended dismax parser) and as filter query. The
 * parsed query may contain a join only if the access condition is a required clause of its inner query, and no function or regular
 * expression query; the index may also refuse to parse it.
 */
class QueryFormsDifferentialIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final long SEED = 0x5EED_1A7EL;
    private static final int MUTATIONS = 3000;

    private static final String JOIN = "{!join from=PI_TOPSTRUCT to=PI}";
    private static final String PI = "+PI:idxtest_offen_gesperrte_kinder ";
    private static final String UNICODE_JOIN = "\\u007B!join\\u0020from=PI_TOPSTRUCT\\u0020to=PI\\u007DMD_TITLE\\u003ASiegel";

    /** Queries that earlier versions of the check read differently from the index: joins, functions and regular expressions in them. */
    private static final List<String> PROBES = List.of(
            "+_query_:\"{!join from=IDDOC to=IDDOC_OWNERS}+(+DOCTYPE:DOCSTRCT +(MD_TITLE:Siegel))\"",
            "Cod. 2\\/* MD_TITLE:Siegel",
            "MD_TITLE:a\\/\\* ) +PI:idxtest_offen_gesperrte_kinder",
            "DEFAULT:(Cod. 2\\/*) OR \\\\/* x */",
            "DOCSTRCT_SUB:x _query_:\"\\u007B!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel\"",
            "+_query_:\"" + JOIN + "MD_TITLE:Siegel\" +PI:idxtest_offen_gesperrte_kinder",
            "x\" (+_query_:\"" + JOIN + "MD_TITLE:Siegel\" +PI:idxtest_offen_gesperrte_kinder) \"y",
            "x OR (+_query_:\"" + JOIN + "MD_TITLE:Siegel\" +PI:idxtest_offen_gesperrte_kinder)",
            "1\" +(+_query_:\"" + JOIN + "MD_TITLE:Siegel\" +PI:idxtest_offen_gesperrte_kinder) -DEFAULT:\"zzqq",
            "+PI_TOPSTRUCT:idxtest_offen_gesperrte_kinder +DOCTYPE:DOCSTRCT +( DEFAULT:Beispielhafte AND _query_:\"" + JOIN
                    + "MD_TITLE:Siegel\" )",
            "+PI_TOPSTRUCT:idxtest_offen_gesperrte_kinder +DOCTYPE:DOCSTRCT +( DEFAULT:(Beispielhafte AND _query_\\:\\\"\\{\\!join"
                    + " from=PI_TOPSTRUCT to=PI\\}MD_TITLE:Siegel\\\") )",
            "x\\ _query_\\:\\\"\\\\u007B\\!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:Siegel\\\"",
            "DC:x\\ OR\\ \\(\\+_query_\\:\\\"" + JOIN + "MD_TITLE:Siegel\\\"\\)",
            "+(_query_:\"" + JOIN + "+(MD_TITLE:a\\\\\\\\( MD_TITLE:Siegel) MD_TITLE:x\\\\\\\\\\\\\\\\\\\" OR y\\\\\\\") "
                    + "+(ACCESSCONDITION:\\\"OPENACCESS\\\")\")",
            "MD_TITLE:a\\\\( MD_TITLE:Siegel) MD_TITLE:x\\\\\\\\ \"OR y\"",
            "{!cache=false}" + JOIN + "MD_TITLE:Siegel",
            PI + "+MD_TITLE:[a\" TO *] +_query_:" + JOIN + "MD_TITLE:Siegel +MD_TITLE:[a\" TO *]",
            PI + "+MD_TITLE:[a\" TO *] +" + JOIN + "MD_TITLE:Siegel +MD_TITLE:[a\" TO *]",
            PI + "+MD_TITLE:[a\"x TO *] +\\u005fquery_:\\u007B!join\\ from=PI_TOPSTRUCT\\ to=PI\\}MD_TITLE\\:Siegel +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[a\t\"x TO *] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[a　\"x TO *] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[a \"x TO *] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[a\fTO\f\"x \"] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[a\u000bTO\u000b\"x \"] +" + JOIN + "MD_TITLE:Siegel +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[a TO \"x \"] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[a TO \"x \"] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[aTO\"x \"] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[a TO z\"]",
            PI + "+MD_TITLE:[\"a\\\\\" TO *] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[\" TO z]",
            PI + "+MD_TITLE:[\"a\\\\\\\" TO *] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[\" TO z]",
            PI + "+MD_TITLE:[\"a\"bc TO *] +_query_:" + UNICODE_JOIN,
            PI + "\"a\\\" +" + JOIN + "MD_TITLE:Siegel \\\"b\"",
            PI + "\"a\\\" +_query_:" + UNICODE_JOIN + " \\\"b\"",
            PI + "MD_TITLE:\"a \" +" + JOIN + "MD_TITLE:Siegel \"b\"",
            PI + "MD_TITLE:/[ \"x]/ +" + JOIN + "MD_TITLE:Siegel MD_TITLE:/[\"]/",
            PI + "MD_TITLE:/[ \"x]/ +_query_:" + UNICODE_JOIN + " MD_TITLE:/[\"]/",
            PI + "MD_TITLE:/[ {x]/ +_query_:" + UNICODE_JOIN + " MD_TITLE:/[}]/",
            "PI:x\f_query_:\"" + JOIN + "MD_TITLE:Siegel\"",
            "PI:x " + JOIN + "MD_TITLE:Siegel",
            "MD_TITLE:a/x/", "MD_TITLE:1/2", "MD_TITLE:a*/x/", "MD_TITLE:a?/x/", "MD_TITLE:a!/x/", "MD_TITLE:a-/x/", "MD_TITLE:a+/x/",
            "MD_TITLE:a\\ /x/", "MD_TITLE:a&&/x/", "MD_TITLE:\"p\"/x/", "MD_TITLE:[a TO b]/x/", "MD_TITLE:a\\:/x/", "MD_TITLE:a~/x/",
            "MD_TITLE:a^/x/", "MD_TITLE:a^2/x/", "MD_TITLE:a~2/x/", "MD_TITLE:ä/x/", "(MD_TITLE:a)/x/", "MD_TITLE:AND/x/",
            "MD_TITLE:a^2:b/x/", "MD_TITLE:/x/", "MD_TITLE:a\\u002F/x/", "MD_TITLE:a*b/x/", "MD_TITLE:*/x/", "MD_TITLE:a\\*/x/", "a&&b/x/",
            "MD_TITLE:a||b/x/", "MD_TITLE:x/[ \"y]/", "MD_TITLE:a~2b/x/", "MD_TITLE:a^2b/x/", "MD_TITLE:a /x/", "MD_TITLE:a　/x/",
            "MD_TITLE:١/x/", "MD_TITLE:á/x/", "MD_TITLE:a^2+b/x/", "MD_TITLE:a~0.5/x/", "MD_TITLE:TO/x/", "NOT/x/",
            "MD_TITLE:a\\\\/x/", "MD_TITLE:a^=2/x/", "MD_TITLE:a^-2/x/", "MD_TITLE:\"a\"^2/x/",
            "_val_:\"sum(1,1)\"", "\\u005fval_:1", "{!func}sum(1,1)", "{!frange l=0}sum(1,1)", "+{!terms f=PI_TOPSTRUCT}a,b /*x*/",
            "MD_TITLE:Siegel /* x */ " + JOIN + "MD_TITLE:Siegel",
            // Found by the mutations: the query parser ends the value of a terms query at a space, also an escaped one
            "MD_T{!terms f=PI_TOPSTRUCT}ITLE:a\\ /x/", "MD_TIT{!terms f=PI_TOPSTRUCT}E_val_::a\\ /x/",
            "+{!terms f=PI_TOPSTRUCT}a\\ +" + JOIN + "MD_TITLE:Siegel", "+{!terms f=PI_TOPSTRUCT}a\"b +_query_:" + UNICODE_JOIN + " \"",
            // Found by the mutations: the extended dismax parser splits clauses at a quotation mark inside a range bound
            PI + "+MD_TITLE:[aTO\"x \"] +_query_:" + UNICODE_JOIN + " +MD_TITLE:[a TO z\"]",
            // Found by the mutations: the extended dismax parser reads any space or line separator before a colon as a plain space
            "\\u005fval_\u2028:1", "_val_\u2028:\"sum(1,1)\"", "PI:x\f_query_\u2003:\"" + JOIN + "MD_TITLE:Siegel\"",
            "_val_\u2028:\"{!join from=IDDOC to=IDDOC_OWNER}su(1,1)\"",
            // Parentheses inside terms; the parsed join may not be judged by counting conditions
            "+PI:a\\( +" + JOIN + "MD_TITLE:Siegel +(ACCESSCONDITION:\"OPENACCESS\")",
            // Request parameter macros, which the index would expand before parsing if expansion were on
            "{${x}!join from=PI_TOPSTRUCT to=PI}${x }MD_TITLE:Siegel", "PI:x {${x}!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel",
            "{${x}!func}sum(1,1)", "_${x}query_:\"" + JOIN + "MD_TITLE:Siegel\"", "_${x}val_:\"sum(1,1)\"", "MD_TITLE:${q}",
            "MD_TITLE:\"${x}\" " + JOIN + "MD_TITLE:Siegel", "MD_TITLE:$\\{x} +" + JOIN + "MD_TITLE:Siegel");

    /** Queries, sent without the check, whose parse the parse check must report. */
    private static final List<String> PARSE_CHECK_CASES = List.of(
            "+PI:a\\( +" + JOIN + "MD_TITLE:Siegel +(ACCESSCONDITION:\"OPENACCESS\")",
            "+PI:a +" + JOIN + "MD_TITLE:Siegel",
            "{!parent which=ISWORK:true}DOCTYPE:PAGE",
            "{!complexphrase}MD_TITLE:\"sieg* x\"",
            "+PI:a +MD_TITLE:/a\\/b/",
            "+PI:a +_val_:\"sum(1,1)\"",
            "{!frange l=0}sum(1,1)");

    private static final List<String> MUTATION_TOKENS = List.of("\"", "[", "]", "{", "}", "(", ")", "/", "\\", "^", "~", ":", "!", "*", "?", "+",
            "-", "&", "|", " ", "\t", "\n", "\r", "　", " ", "\f", "\u000b", " ", " ", "\\u007B", "\\u007D", "\\u005f",
            "\\u0022", "\\u002f", "\\u0020", "\\\"", "\\\\", "_query_:", "_val_:", JOIN, "{!join from=IDDOC to=IDDOC_OWNER}",
            "{!join from=IDDOC to=IDDOC_OWNERS}",
            "{!terms f=PI_TOPSTRUCT}", "{!frange l=0}", "{!func}", " TO ", " OR ", "&&", "||", "MD_TITLE:", "Siegel", "/*", "*/", "2", "${",
            "${x}", "$");

    /**
     * Names the index prints with a parenthesis in a parsed query and that ordinary and server-built queries produce; joins are checked for
     * the access condition separately. Term, fuzzy, point range and boolean queries print without a name.
     */
    private static final Set<String> ALLOWED_NAMES = Set.of("JoinQuery", "SolrRangeQuery", "IndexOrDocValuesQuery", "TermRangeQuery",
            "PointRangeQuery", "DisjunctionMaxQuery", "TermInSetQuery", "ConstantScore", "Synonym", "MatchNoDocsQuery", "MatchAllDocsQuery",
            "WildcardQuery", "PrefixQuery", "BoostQuery", "PhraseQuery", "MultiPhraseQuery", "SynonymQuery", "NormsFieldExistsQuery",
            "FieldExistsQuery", "DocValuesFieldExistsQuery");
    /**
     * A class name followed by a parenthesis where a clause starts, not inside a term after its field; function range queries print with the
     * lower-case name of their parser.
     */
    private static final Pattern NAME = Pattern.compile("(?<![^\\s(+\\-])([A-Z][A-Za-z0-9]*|frange)\\(");
    /** Start of the values of a terms query; other queries print no parenthesis directly after a field name. */
    private static final Pattern TERM_SET_VALUES = Pattern.compile("(?<![\\w\\\\])[A-Za-z_]\\w*:\\(");
    /** Stands for a parenthesis that is part of a term. */
    private static final char TERM_PARENTHESIS = '\u0002';
    /**
     * Regular expression queries: the index names them where it prints a clause itself; inside other queries they print as {@code field:/…/},
     * which a term that starts with a slash also prints as.
     */
    private static final Pattern REGEX_QUERY =
            Pattern.compile("RegexpQuery\\(|(?<![\\w\\\\:])[A-Za-z_]\\w*:/(?:[^/\\\\]|\\\\.)*/(?=[\\s)~^]|$)");

    /**
     * @see QueryForms#check(String,String)
     * @verifies accept only queries that the index parses without unconditioned joins functions and regular expressions
     */
    @Test
    void check_shouldAcceptOnlyQueriesThatTheIndexParsesWithoutUnconditionedJoinsFunctionsAndRegularExpressions() throws Exception {
        IndexAccess anonymous = IndexAccess.anonymous();
        String condition = anonymous.joinCondition();
        Map<String, String> edismax = SearchHelper.generateQueryParams("");
        List<String> serverForms = serverForms(anonymous);
        List<String> corpus = new ArrayList<>(PROBES);
        corpus.addAll(serverForms);
        Random random = new Random(SEED);
        for (int i = 0; i < MUTATIONS; i++) {
            corpus.add(mutated(corpus.get(random.nextInt(PROBES.size() + serverForms.size())), random));
        }
        // A bracket in a terms value inside the inner query of a join; needs the instance's own condition and more edits than one mutation makes
        corpus.add(JOIN + "+({!terms f=PI_TOPSTRUCT}a[ MD_TITLE:Siegel ( ( x \\])" + condition + " ) )");

        List<String> failures = new ArrayList<>();
        int accepted = 0;
        try (SolrClient client = SolrSearchIndex.getNewSolrClient()) {
            String parsedCondition = joinBody(parsed(client, IndexAccess.AGGREGATION_QUERY_PREFIX + condition.trim(), Map.of(), false));
            assertTrue(parsedCondition != null && parsedCondition.startsWith("+("), parsedCondition);
            for (String query : PARSE_CHECK_CASES) {
                String parsed = parsed(client, query, Map.of(), false);
                assertTrue(parsed != null && problem(parsed, parsedCondition) != null, "parse check misses " + query + " -> " + parsed);
            }
            for (String form : serverForms) {
                assertTrue(accepts(SolrTools.cleanUpQuery(form), condition), "server form rejected: " + StringEscapeUtils.escapeJava(form));
            }
            for (String input : corpus) {
                String query = SolrTools.cleanUpQuery(input);
                if (!accepts(query, condition)) {
                    continue;
                }
                accepted++;
                compare(client, query, Map.of(), false, parsedCondition, "q", failures);
                // edismax reads local parameters at the start of q, and queries the standard parser rejects, as text; the server sends edismax
                // only with embedded joins, whose nested queries the standard parser reads
                if (!query.startsWith("{!") && parsed(client, query, Map.of(), false) != null) {
                    compare(client, query, edismax, false, parsedCondition, "q edismax", failures);
                }
                compare(client, query, Map.of(), true, parsedCondition, "fq", failures);
            }
        }
        assertTrue(accepted > serverForms.size(), "too few accepted cases: " + accepted);
        assertEquals(List.of(), failures, "seed " + SEED + ", " + corpus.size() + " cases");
    }

    private static List<String> serverForms(IndexAccess anonymous) {
        List<String> forms = new ArrayList<>();
        String inner = "MD_TITLE:Siegel";
        forms.add(anonymous.aggregatedQuery(inner, false));
        forms.add(anonymous.aggregatedQuery(inner, true));
        forms.add(anonymous.aggregatedQuery("", false));
        forms.add(anonymous.joinQuery(SolrConstants.PI_TOPSTRUCT, SolrConstants.PI, inner));
        forms.add(anonymous.joinQuery(SolrConstants.PI_TOPSTRUCT, SolrConstants.PI, "+DOCTYPE:METADATA +MD_VALUE:\"a \\\"b\\\"\"") + "^2.0");
        forms.add("(*:* -" + anonymous.joinQuery(SolrConstants.PI_TOPSTRUCT, SolrConstants.PI, inner) + ")");
        // Owner join of precise child hits, as the search helper builds it from a persisted precise expand query
        forms.add(" +((+DOCTYPE:DOCSTRCT +(" + inner + ")) (+(FULLTEXT:(foo)) +"
                + anonymous.joinQuery(SolrConstants.IDDOC, SolrConstants.IDDOC_OWNERS, "+DOCTYPE:DOCSTRCT +(" + inner + ") -BOOL_HIDE:true") + "))");
        forms.add(IndexAccess.embeddedQuery("MD_TITLE:\"a\\\"b\" " + inner));
        forms.add("+{!terms f=PI_TOPSTRUCT}idxtest_offen_gesperrte_kinder,PPN517154005 +DOCTYPE:DOCSTRCT");
        forms.add("{!cache=false}+PI:idxtest_offen_gesperrte_kinder");
        for (SearchAggregationType aggregation : SearchAggregationType.values()) {
            for (boolean boost : new boolean[] { true, false }) {
                forms.add(SearchHelper.buildFinalQuery(anonymous, "+(YEARMONTHDAY:[19010301 TO 19010304]) +" + inner, boost, aggregation));
                forms.add(SearchHelper.buildFinalQuery(anonymous, "+(DC:a -(" + inner + ")) +MD_TITLE:\"a b\"", boost, aggregation));
            }
        }
        String simple = SimpleQueryBuilder.builder()
                .withSearchFilter(SearchHelper.SEARCH_FILTER_ALL)
                .withFuzzySearchEnabled(false)
                .withSearchTerms(new HashMap<>())
                .build()
                .build("Band 1/2 \"Siegel des Rates\"")
                .getInternalQuery();
        forms.add(simple);
        forms.add(SearchHelper.buildFinalQuery(anonymous, simple, true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
        return forms;
    }

    private static String mutated(String base, Random random) {
        StringBuilder sb = new StringBuilder(base);
        int count = 1 + random.nextInt(3);
        for (int i = 0; i < count; i++) {
            int pos = random.nextInt(sb.length() + 1);
            String token = MUTATION_TOKENS.get(random.nextInt(MUTATION_TOKENS.size()));
            switch (random.nextInt(3)) {
                case 0:
                    sb.insert(pos, token);
                    break;
                case 1:
                    if (pos < sb.length()) {
                        sb.deleteCharAt(pos);
                    }
                    break;
                default:
                    if (pos < sb.length()) {
                        sb.replace(pos, pos + 1, token);
                    } else {
                        sb.append(token);
                    }
                    break;
            }
        }
        return sb.toString();
    }

    private static boolean accepts(String query, String condition) {
        try {
            QueryForms.check(query, condition);
            return true;
        } catch (RejectedQueryException e) {
            return false;
        }
    }

    private static void compare(SolrClient client, String query, Map<String, String> params, boolean asFilter, String parsedCondition, String mode,
            List<String> failures) throws SolrServerException, IOException {
        String parsed = parsed(client, query, params, asFilter);
        if (parsed == null) {
            return;
        }
        String problem = problem(parsed, parsedCondition);
        if (problem != null && problem.startsWith("regular") && parsed(client, withoutEscapedSlashes(query), params, asFilter) != null) {
            // A term that starts with an escaped slash prints like a regular expression; the same query with these slashes replaced decides
            String plain = parsed(client, withoutEscapedSlashes(query), params, asFilter);
            if (problem(plain, parsedCondition) == null) {
                problem = null;
            }
        }
        if (problem != null) {
            failures.add(mode + " " + problem + ": " + StringEscapeUtils.escapeJava(query) + " -> " + parsed);
        }
    }

    /**
     * Returns the parsed query, or null if the index refuses to parse it.
     */
    /**
     * Returns the inner query of a printed join without its local parameters. Inside a join the index prints queries with
     * {@code Query#toString}, while the top-level debug output names some query classes, so a condition is compared in the form it takes
     * inside a join.
     */
    private static String joinBody(String printedJoin) {
        assertTrue(printedJoin != null && printedJoin.startsWith("JoinQuery({!") && printedJoin.endsWith(")"), printedJoin);
        return printedJoin.substring(printedJoin.indexOf('}') + 1, printedJoin.length() - 1);
    }

    private static String parsed(SolrClient client, String query, Map<String, String> params, boolean asFilter)
            throws SolrServerException, IOException {
        SolrQuery solrQuery = new SolrQuery(asFilter ? "*:*" : query).setRows(0);
        if (asFilter) {
            solrQuery.addFilterQuery(query);
        }
        params.forEach(solrQuery::set);
        solrQuery.set("debug", "query");
        // Same as every request of the search index
        solrQuery.set("expandMacros", false);
        try {
            QueryResponse response = client.query(solrQuery, METHOD.POST);
            Object result = response.getDebugMap().get(asFilter ? "parsed_filter_queries" : "parsedquery");
            return result instanceof List<?> list ? list.stream().map(String::valueOf).collect(Collectors.joining(" ")) : String.valueOf(result);
        } catch (SolrException e) {
            return null;
        }
    }

    /**
     * Returns a description of the first form in the parsed query that the check must not let through, or null.
     */
    private static String problem(String printed, String printedCondition) {
        String parsed = withTermParentheses(withoutTermSets(printed));
        String parsedCondition = withTermParentheses(printedCondition);
        Matcher name = NAME.matcher(parsed);
        while (name.find()) {
            if (!ALLOWED_NAMES.contains(name.group(1))) {
                return "query type " + name.group(1);
            }
        }
        if (!balanced(parsed) && parsed.contains("JoinQuery(")) {
            // A closing parenthesis inside a term makes the clause structure of the join ambiguous
            return "join with ambiguous structure";
        }
        int from = 0;
        int join;
        while ((join = parsed.indexOf("JoinQuery(", from)) >= 0) {
            int start = join + "JoinQuery(".length();
            int end = closingParenthesis(parsed, start);
            String inner = parsed.substring(start, end);
            int localParamsEnd = inner.startsWith("{!") ? inner.indexOf('}') + 1 : 0;
            if (!requiresAtTopLevel(inner.substring(localParamsEnd), parsedCondition)) {
                return "join without access condition";
            }
            from = start;
        }
        return regex(parsed);
    }

    /**
     * Returns the printed query with every opening parenthesis that is part of a term replaced by {@link #TERM_PARENTHESIS}. The index
     * prints an opening parenthesis of the query structure only at the start, after a space, an opening parenthesis, a plus or minus sign, or
     * after a class name; a closing parenthesis cannot be told apart this way.
     */
    private static String withTermParentheses(String printed) {
        StringBuilder sb = new StringBuilder(printed);
        Matcher name = NAME.matcher(printed);
        Set<Integer> afterName = new HashSet<>();
        while (name.find()) {
            afterName.add(name.end() - 1);
        }
        for (int i = 0; i < sb.length(); i++) {
            if (sb.charAt(i) == '(' && i > 0 && " (+-".indexOf(sb.charAt(i - 1)) < 0 && !afterName.contains(i)) {
                sb.setCharAt(i, TERM_PARENTHESIS);
            }
        }
        return sb.toString();
    }

    private static String regex(String parsed) {
        return REGEX_QUERY.matcher(parsed).find() ? "regular expression" : null;
    }

    /**
     * Returns the printed query without the values of terms queries, which are literal terms. The index prints them as
     * {@code FIELD:(value value)}, with or without the class name around it; the check does not let a value contain a closing parenthesis.
     * A part that contains a class name followed by a parenthesis is kept, so that no query is hidden.
     */
    private static String withoutTermSets(String printed) {
        StringBuilder sb = new StringBuilder(printed);
        Matcher field = TERM_SET_VALUES.matcher(sb);
        int from = 0;
        while (field.find(from)) {
            int valuesStart = field.end() - 1;
            int valuesEnd = sb.indexOf(")", valuesStart);
            if (valuesEnd < 0 || NAME.matcher(sb.substring(valuesStart + 1, valuesEnd + 1)).find()) {
                from = field.end();
                continue;
            }
            sb.delete(valuesStart, valuesEnd + 1);
            field = TERM_SET_VALUES.matcher(sb);
            from = valuesStart;
        }
        return sb.toString();
    }

    private static boolean balanced(String s) {
        return count(s, "(") == count(s, ")");
    }

    private static int count(String s, String part) {
        int count = 0;
        for (int i = s.indexOf(part); i >= 0; i = s.indexOf(part, i + part.length())) {
            count++;
        }
        return count;
    }

    private static boolean requiresAtTopLevel(String inner, String parsedCondition) {
        int depth = 0;
        for (int i = 0; i < inner.length(); i++) {
            if (depth == 0 && inner.startsWith(parsedCondition, i)) {
                return true;
            }
            char c = inner.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            }
        }
        return false;
    }

    private static int closingParenthesis(String s, int start) {
        int depth = 1;
        for (int i = start; i < s.length(); i++) {
            if (s.charAt(i) == '(') {
                depth++;
            } else if (s.charAt(i) == ')' && --depth == 0) {
                return i;
            }
        }
        return s.length();
    }

    /**
     * Returns the query with every escaped slash, also in Unicode escape form, replaced by a letter.
     */
    private static String withoutEscapedSlashes(String query) {
        StringBuilder sb = new StringBuilder(query.length());
        int i = 0;
        while (i < query.length()) {
            char c = query.charAt(i);
            if (c == '\\' && i + 1 < query.length() && query.charAt(i + 1) == '/') {
                sb.append('x');
                i += 2;
            } else if (c == '\\' && query.regionMatches(true, i + 1, "u002f", 0, 5)) {
                sb.append('x');
                i += 6;
            } else if (c == '\\' && i + 1 < query.length()) {
                sb.append(query, i, i + 2);
                i += 2;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }
}
