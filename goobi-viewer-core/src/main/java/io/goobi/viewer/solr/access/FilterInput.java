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

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.apache.solr.client.solrj.util.ClientUtils;

/**
 * Parses filters that clients send and rebuilds them from an allowlisted grammar.
 *
 * <p>The grammar is:
 *
 * <pre>
 * filter  := or
 * or      := and ( "OR" and )*
 * and     := seq ( "AND" seq )*
 * seq     := unary ( unary )*        -- more than one unary only if every one carries a sign
 * unary   := ( "NOT" | sign )? primary
 * sign    := "+" | "-"               -- directly before the primary, no whitespace
 * primary := term | "(" or ")"
 * term    := FIELD ":" ( value | '"' phrase '"' | range )
 * range   := ( "[" | "{" ) bound " TO " bound ( "]" | "}" )
 * bound   := "*" | value
 * </pre>
 *
 * <p>{@code FIELD} must be a field of the index (see {@link QueryInput#isKnownField(String)}). An unquoted value runs up to the next
 * whitespace or parenthesis; a backslash takes the following character literally. In an unquoted value {@code *} and {@code ?} are
 * wildcards, every other character is matched literally, so {@code FIELD:*} matches documents that have the field. A phrase runs up to
 * the next unescaped double quote. Range bounds are matched literally unless they are a single {@code *}; they may not contain
 * whitespace or a closing bracket or brace. An unquoted value may not be {@code AND}, {@code OR} or {@code NOT}; such a value can be
 * written as a phrase. A clause carries at most one modifier ({@code NOT} or a sign). Operators and {@code TO} are upper case and
 * separated by whitespace. Fuzzy or proximity suffixes, boosts, {@code *:*} and all other query syntax are not part of the grammar and are
 * rejected.
 */
public final class FilterInput {

    /** Maximum nesting depth of parentheses. */
    static final int MAX_DEPTH = 32;

    private static final Pattern FIELD_NAME = Pattern.compile("[A-Za-z0-9_]+");

    private static final String AND = "AND";
    private static final String OR = "OR";
    private static final String NOT = "NOT";
    private static final String TO = "TO";
    private static final String OPEN = "(";
    private static final String CLOSE = ")";
    private static final String WILDCARD = "*";
    /** Sign tokens start with a NUL character, which {@link QueryInput#requireNoLocalParams(String)} rejects in input, so no word equals them. */
    private static final String PLUS = "\0+";
    private static final String MINUS = "\0-";

    private final List<String> tokens;
    private int pos = 0;

    private FilterInput(List<String> tokens) {
        this.tokens = tokens;
    }

    /**
     * Returns the given client filter rebuilt from the allowlisted grammar, with every value escaped.
     *
     * <p>The input is first checked with {@link QueryInput#requireNoLocalParams(String)}. The result is parsed by this method to the same
     * result again, so it can be handed on in links.
     *
     * @param filter filter sent by a client; may be null or blank
     * @return the rebuilt filter; null if filter is null, an empty string if filter is blank
     * @throws IllegalArgumentException with the message {@value QueryInput#MESSAGE} if the filter is outside the grammar
     * @should accept field term
     * @should accept boolean operators and parentheses
     * @should accept quoted values
     * @should accept signed clauses
     * @should accept ranges
     * @should accept wildcards and the field exists form
     * @should escape query syntax in values
     * @should return a form that parses to itself
     * @should reject local params
     * @should reject unknown field
     * @should reject unbalanced parentheses
     * @should reject syntax outside the grammar
     */
    public static String parse(String filter) {
        if (filter == null) {
            return null;
        }
        QueryInput.requireNoLocalParams(filter);
        if (filter.isBlank()) {
            return "";
        }
        FilterInput parser = new FilterInput(tokenize(filter));
        String result = parser.or(0);
        if (parser.pos != parser.tokens.size()) {
            throw rejected();
        }
        return result;
    }

    /**
     * Checks whether the given client filter is in the grammar of {@link #parse(String)}.
     *
     * @param filter filter sent by a client or stored by an editor; may be null
     * @return true if {@link #parse(String)} accepts the filter
     * @should return true for filter in the grammar
     * @should return false for filter outside the grammar
     */
    public static boolean isValid(String filter) {
        try {
            parse(filter);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private String or(int depth) {
        StringBuilder sb = new StringBuilder(and(depth));
        while (OR.equals(peek())) {
            pos++;
            sb.append(' ').append(OR).append(' ').append(and(depth));
        }
        return sb.toString();
    }

    private String and(int depth) {
        StringBuilder sb = new StringBuilder(seq(depth));
        while (AND.equals(peek())) {
            pos++;
            sb.append(' ').append(AND).append(' ').append(seq(depth));
        }
        return sb.toString();
    }

    /**
     * Parses clauses that follow each other without operator; this is accepted only if every clause carries a sign.
     */
    private String seq(int depth) {
        List<String> clauses = new ArrayList<>();
        boolean allSigned = true;
        do {
            allSigned &= isSign(peek());
            clauses.add(unary(depth));
        } while (startsClause(peek()));
        if (clauses.size() > 1 && !allSigned) {
            throw rejected();
        }
        return String.join(" ", clauses);
    }

    /**
     * Parses a clause with at most one modifier ({@code NOT} or a sign), because the Lucene parser accepts no more than one per clause.
     */
    private String unary(int depth) {
        String token = peek();
        if (NOT.equals(token)) {
            pos++;
            if (NOT.equals(peek()) || isSign(peek())) {
                throw rejected();
            }
            return NOT + ' ' + primary(depth);
        }
        if (isSign(token)) {
            pos++;
            return token.charAt(1) + primary(depth);
        }
        return primary(depth);
    }

    private String primary(int depth) {
        String token = next();
        if (OPEN.equals(token)) {
            if (depth >= MAX_DEPTH) {
                throw rejected();
            }
            String inner = or(depth + 1);
            if (!CLOSE.equals(next())) {
                throw rejected();
            }
            return OPEN + inner + CLOSE;
        }
        return term(token);
    }

    private static boolean isSign(String token) {
        return PLUS.equals(token) || MINUS.equals(token);
    }

    private static boolean startsClause(String token) {
        return token != null && !AND.equals(token) && !OR.equals(token) && !CLOSE.equals(token);
    }

    private static String term(String token) {
        int colon = token.indexOf(':');
        if (colon <= 0 || colon == token.length() - 1) {
            throw rejected();
        }
        String field = token.substring(0, colon);
        if (!FIELD_NAME.matcher(field).matches() || !QueryInput.isKnownField(field)) {
            throw rejected();
        }
        String rawValue = token.substring(colon + 1);
        char first = rawValue.charAt(0);
        if (first == '"') {
            return QueryInput.phrase(field, nonEmpty(unescape(rawValue.substring(1, rawValue.length() - 1))));
        }
        if (first == '[' || first == '{') {
            return field + ':' + range(rawValue);
        }
        return field + ':' + wildcardValue(rawValue);
    }

    /**
     * Rebuilds a range whose brackets are the first and last character of the given raw value.
     */
    private static String range(String rawRange) {
        List<String> parts = splitAtWhitespace(rawRange.substring(1, rawRange.length() - 1));
        if (parts.size() != 3 || !TO.equals(parts.get(1))) {
            throw rejected();
        }
        return rawRange.charAt(0) + bound(parts.get(0)) + ' ' + TO + ' ' + bound(parts.get(2)) + rawRange.charAt(rawRange.length() - 1);
    }

    private static String bound(String rawBound) {
        if (WILDCARD.equals(rawBound)) {
            return WILDCARD;
        }
        String bound = nonEmpty(unescape(rawBound));
        // The Lucene parser ends a range bound at whitespace, ']' and '}' even when they are escaped
        if (bound.chars().anyMatch(c -> Character.isWhitespace(c) || c == ']' || c == '}')) {
            throw rejected();
        }
        return ClientUtils.escapeQueryChars(bound);
    }

    /**
     * Returns the given unquoted raw value with {@code *} and {@code ?} kept as wildcards and every other character escaped.
     */
    private static String wildcardValue(String rawValue) {
        StringBuilder sb = new StringBuilder(rawValue.length() * 2);
        int i = 0;
        while (i < rawValue.length()) {
            char c = rawValue.charAt(i);
            if (c == '\\') {
                i++;
                sb.append(ClientUtils.escapeQueryChars(String.valueOf(rawValue.charAt(i))));
            } else if (c == '*' || c == '?') {
                sb.append(c);
            } else {
                sb.append(ClientUtils.escapeQueryChars(String.valueOf(c)));
            }
            i++;
        }
        String value = nonEmpty(sb.toString());
        // The Lucene parser reads these words as operators even after a colon
        if (AND.equals(value) || OR.equals(value) || NOT.equals(value)) {
            throw rejected();
        }
        return value;
    }

    /**
     * Splits the given text at unescaped whitespace.
     */
    private static List<String> splitAtWhitespace(String text) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                current.append(c).append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            if (Character.isWhitespace(c)) {
                if (!current.isEmpty()) {
                    result.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
            i++;
        }
        if (!current.isEmpty()) {
            result.add(current.toString());
        }
        return result;
    }

    private static String nonEmpty(String value) {
        if (value.isEmpty()) {
            throw rejected();
        }
        return value;
    }

    /**
     * Returns the given raw value with every backslash removed and the character after it kept.
     */
    private static String unescape(String rawValue) {
        StringBuilder sb = new StringBuilder(rawValue.length());
        int i = 0;
        while (i < rawValue.length()) {
            if (rawValue.charAt(i) == '\\') {
                i++;
            }
            if (i < rawValue.length()) {
                sb.append(rawValue.charAt(i));
            }
            i++;
        }
        return sb.toString();
    }

    private String peek() {
        return pos < tokens.size() ? tokens.get(pos) : null;
    }

    private String next() {
        if (pos >= tokens.size()) {
            throw rejected();
        }
        return tokens.get(pos++);
    }

    /**
     * Splits the filter into parentheses, signs and words. A sign is a {@code +} or {@code -} directly followed by a word or an opening
     * parenthesis. A word ends at whitespace or a parenthesis; a phrase or a range directly after the first colon of a word runs up to its
     * closing quote or bracket and ends the word. A backslash takes the following character into the word.
     */
    private static List<String> tokenize(String filter) {
        List<String> result = new ArrayList<>();
        int i = 0;
        while (i < filter.length()) {
            char c = filter.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '(' || c == ')') {
                result.add(String.valueOf(c));
                i++;
            } else if ((c == '+' || c == '-') && i + 1 < filter.length() && !Character.isWhitespace(filter.charAt(i + 1))
                    && filter.charAt(i + 1) != ')') {
                result.add(c == '+' ? PLUS : MINUS);
                i++;
            } else {
                int end = wordEnd(filter, i);
                result.add(filter.substring(i, end));
                i = end;
            }
        }
        return result;
    }

    /**
     * Returns the index after the word that starts at the given index.
     */
    private static int wordEnd(String filter, int start) {
        boolean afterColon = false;
        int i = start;
        while (i < filter.length()) {
            char c = filter.charAt(i);
            if (c == '\\') {
                if (i + 1 >= filter.length()) {
                    throw rejected();
                }
                i += 2;
            } else if (Character.isWhitespace(c) || c == '(' || c == ')') {
                return i;
            } else if (c == ':' && !afterColon) {
                afterColon = true;
                i++;
                if (i < filter.length() && filter.charAt(i) == '"') {
                    return closingEnd(filter, i + 1, "\"");
                }
                if (i < filter.length() && (filter.charAt(i) == '[' || filter.charAt(i) == '{')) {
                    return closingEnd(filter, i + 1, "]}");
                }
            } else if (c == '"') {
                throw rejected();
            } else {
                i++;
            }
        }
        return i;
    }

    /**
     * Returns the index after the first unescaped character out of the given closing characters, starting at the given index.
     */
    private static int closingEnd(String filter, int start, String closing) {
        int i = start;
        while (i < filter.length()) {
            char c = filter.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (closing.indexOf(c) >= 0) {
                return i + 1;
            } else {
                i++;
            }
        }
        throw rejected();
    }

    private static IllegalArgumentException rejected() {
        return new IllegalArgumentException(QueryInput.MESSAGE);
    }
}
