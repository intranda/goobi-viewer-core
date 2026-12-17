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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.common.params.CommonParams;

/**
 * Checks the queries {@link IndexAccess} sends against the forms the application builds itself.
 *
 * <p>A query is read in levels: the query itself, and the content of every nested query literal ({@code _query_:"..."}) after its escaping is
 * removed. On every level:
 * <ul>
 * <li>A local parameter ({@code {!...}}) may only be one of the forms listed below. The join forms and {@code {!cache=false}} are only accepted
 * at the very start of a level; {@code {!terms f=PI_TOPSTRUCT}} anywhere.</li>
 * <li>If the instance has an access condition, a level that starts with a join must continue with its parenthesised inner query
 * {@code +(...)}, directly followed by exactly that condition (the form {@link IndexAccess#aggregatedQuery(String, boolean)} and
 * {@link IndexAccess#joinQuery(String, String, String)} build). The remainder may add further clauses, but may not start with {@code OR},
 * which would make the condition optional. A join with an empty inner query is followed by the condition directly.</li>
 * <li>A nested query is only accepted as {@code _query_:"..."} at the start of a clause and outside a phrase, with backslashes and quotation
 * marks escaped by a backslash and no other escapes, which is how {@link IndexAccess#embeddedQuery(String)} writes it.</li>
 * <li>Outside the accepted forms and outside phrases, the text may not contain {@code {!} or {@code /*}, and may not use {@code _query_} or
 * {@code _val_} as a field name, also when its letters are escaped. Values that are escaped or written as a phrase are values, so a record
 * identifier or title that contains these characters is accepted.</li>
 * <li>Outside phrases and quoted range bounds, the plain space (U+0020) is the only unescaped character of the whitespace of the query parser
 * of the index; tab, line feed, carriage return and the ideographic space (U+3000) are rejected there. Escaped ones are term characters, as
 * {@code ClientUtils.escapeQueryChars} writes them; the parser also reads all other characters, such as the no-break space, as term
 * characters. Unquoted range bounds may not contain a quotation mark or any space or line separator other than the plain space, and quoted
 * range bounds may not contain a backslash, so that the standard and the extended dismax parser read the same bounds. Code that reads
 * queries with line breaks, such as a client query, replaces them by spaces before the query is built.</li>
 * <li>Outside phrases and range bounds, an unescaped slash is accepted only inside a term, such as {@code 1/2}; a slash that can start a
 * regular expression is rejected.</li>
 * </ul>
 *
 * <p>Accepted local parameter forms: {@code {!join from=PI_TOPSTRUCT to=PI}} (aggregation and the joins of {@code joinQuery}),
 * {@code {!join from=IDDOC to=IDDOC_OWNER}} (date items), {@code {!join from=IDDOC to=IDDOC_OWNERS}} (pages of matching structure elements
 * for precise child hits), {@code {!terms f=PI_TOPSTRUCT}} (permission lookups) and {@code {!cache=false}}.
 * Queries sent with {@link IndexAccess#searchWithLocalParams(SolrQuery)} are checked by {@link #checkLocalParamsQuery(SolrQuery)} instead.
 *
 * <p>A requester who writes exactly the form of a join with the condition of their own instance restricts the inner side to what they may list,
 * which is what the application does itself, so accepting such input is harmless.
 *
 * <p>{@link QueryInput} is the first line for client text: it turns request values into values and rejects query syntax in them. This class
 * is the second line: it enforces the join rule on everything {@link IndexAccess} sends, whatever code built the query. Its rules follow the
 * standard and the extended dismax query parser of the index; {@code QueryFormsDifferentialIT} compares them with the parser of the test
 * index and must stay green on every upgrade of the index.
 */
final class QueryForms {

    private static final Logger logger = LogManager.getLogger(QueryForms.class);

    /** Join forms accepted at the start of a level. */
    private static final List<String> JOIN_PREFIXES =
            List.of(IndexAccess.AGGREGATION_QUERY_PREFIX, "{!join from=IDDOC to=IDDOC_OWNER}", "{!join from=IDDOC to=IDDOC_OWNERS}");

    private static final String NO_CACHE_PREFIX = "{!cache=false}";

    private static final String TERMS_FORM = "{!terms f=PI_TOPSTRUCT}";

    private static final String NESTED_FIELD = "_query_:";

    /** Stands for an escaped character that is part of a term (see {@link #structure(CharSequence)}). */
    private static final char ESCAPED = '\u0001';

    /** Whitespace of the query parser of the index (token {@code _WHITESPACE}) other than the plain space. */
    private static final String PARSER_SPACES = "\t\n\r\u3000";

    /**
     * Nested query and function fields; a longer field name that ends with them is not one of them. The extended dismax parser of the index
     * reads every space or line separator before the colon as a plain space, so that the field name may be followed by any of them.
     */
    private static final Pattern MAGIC_FIELD = Pattern.compile("(?i)(?<![A-Za-z0-9_\u0001])_(?:query|val)_[\\s\\p{Z}\\u001C-\\u001F]*:");

    /** Deepest nesting of query literals the application builds is two (date item join inside the embedded aggregation join). */
    private static final int MAX_NESTING = 4;

    private static final Pattern LEADING_OR = Pattern.compile("^\\s*(?:(?i:or)(?![A-Za-z0-9_])|\\|\\|)");

    /** Local parameter forms of {@link IndexAccess#searchWithLocalParams(SolrQuery)}: term, prefix, terms and bool queries without joins. */
    private static final Pattern LOCAL_PARAMS_FORM = Pattern.compile("\\{!(?:cache=false|terms f=[A-Za-z0-9_]+"
            + "|(?:term|prefix)(?: cache=false)? f=[A-Za-z0-9_]+ v=\\$?[A-Za-z0-9_]+"
            + "|bool(?: cache=false)?(?: (?:should|must|filter|must_not)=\\$[A-Za-z0-9_]+)+)\\}");

    private static final Pattern PARAM_REFERENCE = Pattern.compile("(?:should|must|filter|must_not)=\\$([A-Za-z0-9_]+)");

    /** Opener of a request parameter macro; the application sends no macros and switches their expansion off. */
    static final String MACRO_OPENER = "${";

    private QueryForms() {
    }

    /**
     * Checks the given query against the forms the application builds.
     *
     * @param query query as it is sent to the index (after {@code SolrTools.cleanUpQuery}); may be null
     * @param condition access condition of the sending instance; empty if it has none
     * @throws RejectedQueryException if the query carries a form the application does not build or a join without the condition
     * @should accept every server form
     * @should accept nested and boosted joins with the condition
     * @should accept joins without condition for an instance without condition
     * @should reject join without condition
     * @should reject join with a different condition
     * @should reject condition outside the group
     * @should find the end of the inner query after a terms query value with a bracket
     * @should reject condition made optional
     * @should reject unknown local parameter
     * @should accept values in phrases and escaped values
     * @should reject quotation marks in unquoted range bounds
     * @should reject quotation mark that follows a term character
     * @should reject whitespace of the query parser other than the plain space outside phrases
     * @should accept other space characters as term characters
     * @should reject backslashes in quoted range bounds
     * @should read the value of a terms query as the query parser reads it
     * @should reject nested query and function fields with any space before the colon
     * @should reject space characters other than the plain space in unquoted range bounds
     * @should reject slash that can start a regular expression
     * @should accept slash inside a term
     * @should check slashes in a long term in linear time
     * @should reject nested query not written by embeddedQuery
     * @should accept nesting up to the depth limit and reject deeper nesting
     * @should reject join that does not start a level
     * @should accept only queries that the index parses without unconditioned joins functions and regular expressions
     * @should reject macros
     */
    static void check(String query, String condition) {
        if (query == null || query.isEmpty()) {
            return;
        }
        checkNoMacro(query);
        checkLevel(query, condition == null ? "" : condition, 0);
    }

    /**
     * Checks a value that the index search builds into a query, such as a record identifier.
     *
     * @param value value to check; may be null
     * @throws RejectedQueryException if the value carries local parameters, nested queries or comments
     * @should accept identifiers
     * @should reject values with local parameters or nested queries
     */
    static void checkValue(String value) {
        try {
            QueryInput.requireNoLocalParams(value);
        } catch (IllegalArgumentException e) {
            throw rejected();
        }
    }

    /**
     * Checks a query that is sent with its local parameters unchanged: the main query, the filter queries and every parameter that a bool query of
     * them refers to may carry only term, prefix, terms and bool queries, and no nested queries. Values that term and prefix queries refer to are
     * used as literal values and are not checked.
     *
     * @param query complete query
     * @throws RejectedQueryException if one of the checked parameters carries another form
     * @should accept the forms of the media lookup
     * @should reject join in a referenced parameter
     * @should reject macros in checked parameters
     * @should accept macro openers in literal values
     */
    static void checkLocalParamsQuery(SolrQuery query) {
        Deque<String> pending = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        pending.add(CommonParams.Q);
        pending.add(CommonParams.FQ);
        while (!pending.isEmpty()) {
            String name = pending.poll();
            String[] values = seen.add(name) ? query.getParams(name) : null;
            if (values == null) {
                continue;
            }
            for (String value : values) {
                checkNoMacro(value);
                checkLocalParamsValue(value, pending);
            }
        }
    }

    private static void checkLocalParamsValue(String value, Deque<String> pending) {
        StringBuilder outside = new StringBuilder();
        int i = 0;
        while (i < value.length()) {
            if (value.startsWith("{!", i)) {
                Matcher m = LOCAL_PARAMS_FORM.matcher(value).region(i, value.length());
                if (!m.lookingAt()) {
                    throw rejected();
                }
                Matcher refs = PARAM_REFERENCE.matcher(m.group());
                while (refs.find()) {
                    pending.add(refs.group(1));
                }
                outside.append(' ');
                i = m.end();
            } else {
                outside.append(value.charAt(i));
                i++;
            }
        }
        requireNoForbiddenForms(outside);
    }

    private static void checkLevel(String level, String condition, int nesting) {
        if (nesting > MAX_NESTING) {
            throw rejected();
        }
        int pos = 0;
        int conditionStart = -1;
        String join = JOIN_PREFIXES.stream().filter(level::startsWith).findFirst().orElse(null);
        if (join != null) {
            pos = join.length();
            if (!condition.isEmpty()) {
                conditionStart = conditionStart(level, pos, condition);
            }
        } else if (level.startsWith(NO_CACHE_PREFIX)) {
            pos = NO_CACHE_PREFIX.length();
        }

        StringBuilder outside = new StringBuilder();
        boolean inPhrase = false;
        int i = pos;
        while (i < level.length()) {
            char c = level.charAt(i);
            if (i == conditionStart) {
                // The condition is built by the server from the license configuration; it is not client text
                outside.append(' ');
                i += condition.length();
            } else if (c == '\\') {
                outside.append(level, i, Math.min(i + 2, level.length()));
                i += 2;
            } else if (c == '"' && !inPhrase && isNestedQueryField(level, i)) {
                // The field name directly precedes the quotation mark outside a phrase, so it was appended unchanged as the end of outside
                if (!StringUtils.endsWith(outside, NESTED_FIELD)) {
                    throw rejected();
                }
                outside.setLength(outside.length() - NESTED_FIELD.length());
                int end = literalEnd(level, i + 1);
                checkLevel(unescapeLiteral(level.substring(i + 1, end)), condition, nesting + 1);
                outside.append(' ');
                i = end + 1;
            } else if (!inPhrase && level.startsWith(TERMS_FORM, i)) {
                outside.append(' ');
                i = termsValueEnd(level, i + TERMS_FORM.length());
            } else if (!inPhrase && isRangeStart(level, i)) {
                // Range bounds are values; quotation marks inside an unquoted bound do not open a phrase
                outside.append(' ');
                i = rangeEnd(level, i) + 1;
            } else {
                if (c == '"') {
                    if (!inPhrase) {
                        requirePhraseStart(level, i);
                    }
                    inPhrase = !inPhrase;
                }
                outside.append(c);
                i++;
            }
        }
        if (inPhrase) {
            throw rejected();
        }
        requireNoForbiddenForms(outside);
    }

    /**
     * Checks whether the character at the given position starts a range: an unescaped {@code [}, or an unescaped <code>{</code> that does not start
     * a local parameter.
     */
    private static boolean isRangeStart(CharSequence s, int i) {
        char c = s.charAt(i);
        return c == '[' || (c == '{' && (i + 1 >= s.length() || s.charAt(i + 1) != '!'));
    }

    /**
     * Returns the position of the bracket that ends the range starting at the given position, read as the query parser of the index reads it
     * (tokens {@code RANGE_QUOTED} and {@code RANGE_GOOP}): a bound is a run of characters up to a plain space or a closing bracket, or a quoted
     * string that ends at the first quotation mark not directly preceded by a backslash; of the two, the longer one applies, the quoted string
     * if both are equally long. The extended dismax parser of the index splits a query into clauses at every space or line separator and at
     * every unescaped quotation mark, also inside range bounds, and reads a backslash in a quoted string as an escape. So that both parsers
     * read the same bounds, an unquoted bound may not contain a quotation mark or a space or line separator other than the plain space, and a
     * quoted bound may not contain a backslash.
     *
     * @throws RejectedQueryException if the range does not end
     */
    private static int rangeEnd(CharSequence s, int open) {
        int i = open + 1;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ']' || c == '}') {
                return i;
            }
            if (c == ' ') {
                i++;
                continue;
            }
            int goopEnd = i;
            while (goopEnd < s.length() && s.charAt(goopEnd) != ' ' && s.charAt(goopEnd) != ']' && s.charAt(goopEnd) != '}') {
                goopEnd++;
            }
            int quotedEnd = c == '"' ? quotedBoundEnd(s, i) : -1;
            if (quotedEnd >= goopEnd) {
                requireNoBackslash(s, i, quotedEnd);
                i = quotedEnd;
            } else {
                for (int j = i; j < goopEnd; j++) {
                    requireNoOtherSpace(s.charAt(j));
                    if (s.charAt(j) == '"') {
                        throw rejected();
                    }
                }
                i = goopEnd;
            }
        }
        throw rejected();
    }

    /**
     * Returns the position after a quoted range bound starting at the given position: it contains at least one character and ends at the first
     * quotation mark that is not directly preceded by a backslash; -1 if there is no such bound.
     */
    private static int quotedBoundEnd(CharSequence s, int quote) {
        if (quote + 1 >= s.length() || s.charAt(quote + 1) == '"') {
            return -1;
        }
        for (int j = quote + 2; j < s.length(); j++) {
            if (s.charAt(j) == '"' && s.charAt(j - 1) != '\\') {
                return j + 1;
            }
        }
        return -1;
    }

    /**
     * Returns the position after the value of a terms query starting at the given position. The query parser of the index takes the value up
     * to a space, closing parenthesis, tab, line feed, opening brace or caret, without reading escapes; the value may therefore contain none
     * of the latter four, no backslash, no quotation mark and no other space character, so that it ends where both parsers end it.
     *
     * @throws RejectedQueryException if the value contains such a character
     */
    private static int termsValueEnd(CharSequence s, int start) {
        int i = start;
        while (i < s.length() && s.charAt(i) != ' ' && s.charAt(i) != ')') {
            char c = s.charAt(i);
            if ("{^\\\"".indexOf(c) >= 0 || QueryInput.isOtherSpace(c)) {
                throw rejected();
            }
            i++;
        }
        return i;
    }

    /**
     * Checks that the given part of the text contains no backslash.
     *
     * @throws RejectedQueryException if it contains one
     */
    private static void requireNoBackslash(CharSequence s, int start, int end) {
        for (int j = start; j < end; j++) {
            if (s.charAt(j) == '\\') {
                throw rejected();
            }
        }
    }

    /**
     * Checks that the given character, inside an unquoted range bound, is not a space or line separator other than the plain space.
     *
     * @throws RejectedQueryException if the character is such a separator
     */
    private static void requireNoOtherSpace(char c) {
        if (QueryInput.isOtherSpace(c)) {
            throw rejected();
        }
    }

    /**
     * Checks that the slash at the end of the given structure text continues a term and cannot start a regular expression: it directly
     * follows a letter, digit, underscore or escaped character, and the term it continues does not follow a boost or fuzzy operator,
     * whose number the query parser reads as a token of its own. The caller tracks the latter while it builds the structure, so that the
     * check takes constant time.
     *
     * @throws RejectedQueryException if the slash can start a regular expression
     */
    private static void requireSlashInTerm(CharSequence structure, boolean afterBoostOrFuzzy) {
        int end = structure.length();
        if (end == 0 || afterBoostOrFuzzy) {
            throw rejected();
        }
        char before = structure.charAt(end - 1);
        if (!Character.isLetterOrDigit(before) && before != '_' && before != ESCAPED) {
            throw rejected();
        }
    }

    /**
     * Returns whether the term that the given structure character continues follows a boost or fuzzy operator: a space, parenthesis or colon
     * ends the term, a caret or tilde starts the operator.
     */
    private static boolean afterBoostOrFuzzy(boolean before, char appended) {
        if (" ():".indexOf(appended) >= 0) {
            return false;
        }
        return before || appended == '^' || appended == '~';
    }

    /**
     * Checks that the given character, outside a phrase or quoted range bound, is not one of the characters other than the plain space that the
     * query parser of the index skips as whitespace between terms (tab, line feed, carriage return, ideographic space). All other characters,
     * such as the no-break space, are term characters for the query parser.
     *
     * @throws RejectedQueryException if the character is such a whitespace character
     */
    private static void requireNoParserSpace(char c) {
        if (PARSER_SPACES.indexOf(c) >= 0) {
            throw rejected();
        }
    }

    /**
     * Checks that the quotation mark at the given position can only open a phrase: it follows the start of the text, whitespace, an opening
     * parenthesis, a field separator or an operator. A quotation mark directly after a term character is rejected, because the query parser and
     * this check could read it differently.
     *
     * @throws RejectedQueryException if the quotation mark follows another character
     */
    private static void requirePhraseStart(CharSequence s, int quote) {
        if (quote == 0) {
            return;
        }
        char before = s.charAt(quote - 1);
        if (" (:+-!".indexOf(before) < 0) {
            throw rejected();
        }
    }

    /**
     * Returns the position of the access condition in a level that starts with a join, after checking that it directly follows the parenthesised
     * inner query (or the join itself, if the inner query is empty) and is not made optional by the following text.
     */
    private static int conditionStart(String level, int bodyStart, String condition) {
        int start;
        if (level.startsWith(condition, bodyStart)) {
            start = bodyStart;
        } else if (level.startsWith("+(", bodyStart)) {
            int close = matchingParenthesis(level, bodyStart + 1);
            if (close < 0 || !level.startsWith(condition, close + 1)) {
                throw rejected();
            }
            start = close + 1;
        } else {
            throw rejected();
        }
        if (LEADING_OR.matcher(level.substring(start + condition.length())).find()) {
            throw rejected();
        }
        return start;
    }

    /**
     * Returns the position of the parenthesis that closes the one at the given position; -1 if there is none. Escaped characters, phrases, range
     * bounds and the values of terms queries are skipped as the main check reads them.
     */
    private static int matchingParenthesis(String s, int open) {
        int depth = 0;
        boolean inPhrase = false;
        int i = open;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (!inPhrase && s.startsWith(TERMS_FORM, i)) {
                // A bracket in the value is a term character for the query parser; read as a range start it would hide the end of the group
                i = termsValueEnd(s, i + TERMS_FORM.length());
                continue;
            }
            if (!inPhrase && isRangeStart(s, i)) {
                i = rangeEnd(s, i) + 1;
                continue;
            }
            if (c == '"') {
                inPhrase = !inPhrase;
            } else if (!inPhrase && c == '(') {
                depth++;
            } else if (!inPhrase && c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
            i++;
        }
        return -1;
    }

    /**
     * Checks whether the quotation mark at the given position opens a nested query literal: it directly follows {@code _query_:} at the start of
     * a clause.
     */
    private static boolean isNestedQueryField(String s, int quote) {
        int fieldStart = quote - NESTED_FIELD.length();
        if (fieldStart < 0 || !s.startsWith(NESTED_FIELD, fieldStart)) {
            return false;
        }
        if (fieldStart == 0) {
            return true;
        }
        char before = s.charAt(fieldStart - 1);
        return Character.isWhitespace(before) || before == '(' || before == '+' || before == '-' || before == '!';
    }

    /**
     * Returns the position of the quotation mark that ends the literal starting at the given position.
     */
    private static int literalEnd(String s, int start) {
        int i = start;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == '"') {
                return i;
            } else {
                i++;
            }
        }
        throw rejected();
    }

    /**
     * Returns the content of a nested query literal; only backslashes and quotation marks may be escaped.
     */
    private static String unescapeLiteral(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (c == '\\') {
                char next = i + 1 < raw.length() ? raw.charAt(i + 1) : 0;
                if (next != '\\' && next != '"') {
                    throw rejected();
                }
                sb.append(next);
                i += 2;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    private static void requireNoForbiddenForms(CharSequence text) {
        String structure = structure(text);
        if (structure.contains("{!") || structure.contains("/*") || MAGIC_FIELD.matcher(structure).find()) {
            throw rejected();
        }
    }

    /**
     * Returns the characters of the given text that the query parser reads as syntax: phrase content is left out, escaped letters, digits and
     * underscores (also as Unicode escape) count as the character itself, because they can still form a field name, and other escaped
     * characters count as {@link #ESCAPED}, because they are part of a term.
     */
    private static String structure(CharSequence text) {
        StringBuilder sb = new StringBuilder(text.length());
        boolean inPhrase = false;
        boolean boostOrFuzzy = false;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\') {
                char escaped;
                int length;
                if (i + 5 < text.length() && text.charAt(i + 1) == 'u' && isHex(text, i + 2, i + 6)) {
                    escaped = (char) Integer.parseInt(text.subSequence(i + 2, i + 6).toString(), 16);
                    length = 6;
                } else {
                    escaped = i + 1 < text.length() ? text.charAt(i + 1) : ESCAPED;
                    length = 2;
                }
                if (!inPhrase) {
                    char appended = Character.isLetterOrDigit(escaped) || escaped == '_' ? escaped : ESCAPED;
                    sb.append(appended);
                    boostOrFuzzy = afterBoostOrFuzzy(boostOrFuzzy, appended);
                }
                i += length;
                continue;
            }
            if (!inPhrase && isRangeStart(text, i)) {
                sb.append(' ');
                boostOrFuzzy = false;
                i = rangeEnd(text, i) + 1;
                continue;
            }
            if (!inPhrase) {
                requireNoParserSpace(c);
            }
            if (c == '"') {
                if (!inPhrase) {
                    requirePhraseStart(text, i);
                }
                inPhrase = !inPhrase;
                sb.append(' ');
                boostOrFuzzy = false;
            } else if (!inPhrase) {
                if (c == '/') {
                    requireSlashInTerm(sb, boostOrFuzzy);
                }
                sb.append(c);
                boostOrFuzzy = afterBoostOrFuzzy(boostOrFuzzy, c);
            }
            i++;
        }
        return sb.toString();
    }

    private static boolean isHex(CharSequence text, int start, int end) {
        for (int i = start; i < end; i++) {
            if (Character.digit(text.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Rejects the given parameter value if it carries the opener of a request parameter macro.
     *
     * <p>Solr expands <code>${name}</code> before it parses a value when macro expansion is on, so a value such as
     * <code>{${x}!join …}</code> would only become local parameters after every check here. The search index switches expansion off; this
     * check holds independently of that setting.
     *
     * @param value parameter value; may be null
     * @throws RejectedQueryException if the value contains <code>${</code>
     * @should reject macro opener anywhere
     * @should accept dollar signs and braces that do not form a macro opener
     */
    static void checkNoMacro(String value) {
        if (value != null && value.contains(MACRO_OPENER)) {
            throw rejected();
        }
    }

    private static RejectedQueryException rejected() {
        // Debug level: queries built from client text can be rejected here, and callers that know the context log it themselves
        logger.debug("Query rejected: it carries a local parameter, nested query or join that the index access does not send");
        return new RejectedQueryException();
    }
}
