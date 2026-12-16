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

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.solr.client.solrj.util.ClientUtils;

import io.goobi.viewer.exceptions.IllegalUrlParameterException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;

/**
 * Checks Solr expressions that clients send and builds typed query values.
 *
 * <p>Clients may send Lucene syntax (fields, phrases, ranges, boolean operators), but no local parameters ({@code {!...}}), no nested query
 * fields {@code _query_}/{@code _val_}, no comments and no control characters. Such input is rejected, not cut out; joins the application
 * needs are built by the server (see {@link IndexAccess#aggregatedQuery(String, boolean)}).
 */
public final class QueryInput {

    /** Neutral message of the exception thrown for rejected input; it never repeats the input. */
    public static final String MESSAGE = "Query syntax not allowed";

    /** Forms rejected anywhere in client input, in lower case. */
    private static final List<String> FORBIDDEN_FORMS = List.of("{!", "_query_", "_val_", "${");

    private static final Pattern UNICODE_ESCAPE = Pattern.compile("\\\\[uU]([0-9A-Fa-f]{4})");

    /** Language variant of a field; group 1 is the field name up to and including the language midfix. */
    static final Pattern LANGUAGE_FIELD = Pattern.compile("^([A-Za-z0-9_]+_LANG_)[A-Za-z]{2}$");

    /** Minimum time between two reloads of the field list caused by unknown fields. */
    static final long FIELD_RELOAD_INTERVAL_MILLIS = 60_000L;

    /** Time of the last reload caused by an unknown field; volatile instead of a lock, so that no request waits on the index request. */
    private static volatile long lastFieldReload = Long.MIN_VALUE / 2;

    private QueryInput() {
    }

    /**
     * Returns the given client query unchanged if it carries none of the forms clients may not send.
     *
     * <p>The check is deliberately context-free: <code>{!</code>, the fields {@code _query_} and {@code _val_} (case-insensitive), the comment
     * opener {@code /*}, the macro opener <code>${</code> and control characters (U+0000 to U+001F and U+007F) other than tab, carriage
     * return and line feed are rejected anywhere in the input, also inside phrases or ranges; all but the comment opener also after a
     * backslash. The parser recognises a comment only where neither the slash nor the asterisk is escaped, so an escaped slash as the simple
     * search writes it ({@code Cod. 2\/*}) is accepted. The controls U+0080 to U+009F stay accepted, because index values carry U+0098 and
     * U+009C as non-sort markers and links to such values contain them. Modelling where the Solr parser sees a phrase is not attempted,
     * because comments, ranges and escapes change that in ways a scanner here cannot follow reliably. Ordinary text with braces, colons and
     * exclamation marks (e.g. {@code "{Heft 3}"}, {@code Titel: Band 2!}) stays accepted.
     *
     * <p>The check works on the unescaped form, because the Lucene parser removes backslash escapes and decodes Unicode escapes (backslash,
     * {@code u}, four hex digits) in field names and phrase text before Solr recognises nested query fields and local parameters. A copy of
     * the input is unescaped repeatedly (decode Unicode escapes, drop every backslash and keep the following character) until it no longer
     * changes, then lower-cased; this is stricter than the parser where both differ.
     *
     * @param userQuery query sent by a client; may be null
     * @return userQuery unchanged
     * @throws IllegalArgumentException with the message {@value #MESSAGE} if the query carries syntax clients may not send
     * @should reject local params
     * @should reject nested query field
     * @should reject control characters
     * @should accept non-sort markers
     * @should reject escaped forms
     * @should accept plain text with braces
     * @should reject macro opener also if escaped
     * @should accept escaped comment opener
     * @should reject comment opener after an escaped backslash
     */
    public static String requireNoLocalParams(String userQuery) {
        if (userQuery == null) {
            return null;
        }
        if (hasCommentOpener(userQuery)) {
            throw new IllegalArgumentException(MESSAGE);
        }
        String unescaped = unescaped(userQuery);
        for (int i = 0; i < unescaped.length(); i++) {
            char c = unescaped.charAt(i);
            if ((c < ' ' || c == '\u007f') && c != '\t' && c != '\r' && c != '\n') {
                throw new IllegalArgumentException(MESSAGE);
            }
        }
        for (String form : FORBIDDEN_FORMS) {
            if (unescaped.contains(form)) {
                throw new IllegalArgumentException(MESSAGE);
            }
        }
        return userQuery;
    }

    /**
     * Checks whether the given query has a slash followed by an asterisk, neither of them escaped with a backslash.
     */
    private static boolean hasCommentOpener(String query) {
        for (int i = 0; i < query.length() - 1; i++) {
            char c = query.charAt(i);
            if (c == '\\') {
                // The backslash escapes the next character, which then cannot start a comment
                i++;
            } else if (c == '/' && query.charAt(i + 1) == '*') {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the lower-cased form of the given query with all escapes removed, repeated until nothing changes.
     */
    private static String unescaped(String query) {
        String result = query;
        String previous;
        do {
            previous = result;
            result = dropBackslashes(decodeUnicodeEscapes(result));
        } while (!result.equals(previous));
        return result.toLowerCase(Locale.ROOT);
    }

    private static String decodeUnicodeEscapes(String query) {
        Matcher m = UNICODE_ESCAPE.matcher(query);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(m.group(1), 16))));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Returns the exception with which a search rejects a search string or filter query that carries query syntax clients may not send.
     *
     * <p>The exception handler shows the same neutral error page as for other invalid URL parameters, without the rejected input.
     *
     * @return exception to throw
     */
    public static PresentationException rejectedQueryException() {
        return new PresentationException(MESSAGE, new IllegalUrlParameterException(MESSAGE));
    }

    /**
     * Checks whether {@link #requireNoLocalParams(String)} accepts the given client query.
     *
     * @param query query sent by a client; may be null
     * @return true if the query is null or carries no syntax that clients may not send
     * @should return true for null and plain queries
     * @should return false for queries with local parameters
     */
    public static boolean isAllowed(String query) {
        try {
            requireNoLocalParams(query);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Checks whether the given character is a space or line separator other than the plain space (U+0020): Java whitespace or a Unicode
     * space character.
     */
    static boolean isOtherSpace(char c) {
        return c != ' ' && (Character.isWhitespace(c) || Character.isSpaceChar(c));
    }

    /**
     * Returns the given text with each backslash removed and the character after it kept; a trailing backslash is removed.
     */
    static String dropBackslashes(String query) {
        StringBuilder sb = new StringBuilder(query.length());
        int i = 0;
        while (i < query.length()) {
            char c = query.charAt(i);
            if (c == '\\') {
                if (i + 1 < query.length()) {
                    sb.append(query.charAt(i + 1));
                }
                i += 2;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    /**
     * Returns a query clause that matches the given value literally in the given field.
     *
     * @param field Solr field name; must be a known field (see {@link #isKnownField(String)})
     * @param value value to match; all query syntax in it is escaped
     * @return field:value with the value escaped
     * @throws IllegalArgumentException if value is null
     * @should escape query syntax
     * @should reject null value
     */
    public static String term(String field, String value) {
        return field + ':' + ClientUtils.escapeQueryChars(requireValue(value));
    }

    /**
     * Returns the given client query text with every space or line separator other than the plain space replaced by a plain space.
     *
     * <p>The index access rejects tabs, line breaks and the ideographic space outside phrases, and every such separator in range bounds, so
     * code that reads client query text, which may span several lines or carry other space characters, passes it through this method before
     * the query is built.
     *
     * @param query client query text; may be null
     * @return query with plain spaces; null if query is null
     * @should replace tabs line breaks and other space characters
     */
    public static String withPlainSpaces(String query) {
        if (query == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(query.length());
        for (int i = 0; i < query.length(); i++) {
            char c = query.charAt(i);
            sb.append(isOtherSpace(c) ? ' ' : c);
        }
        return sb.toString();
    }

    /**
     * Returns a query clause that matches the given value as a phrase in the given field.
     *
     * <p>Backslashes and double quotes in the value are escaped, so the value cannot leave the phrase.
     *
     * @param field Solr field name; must be a known field (see {@link #isKnownField(String)})
     * @param value value to match as a phrase
     * @return field:"value" with backslashes and double quotes in the value escaped
     * @throws IllegalArgumentException if value is null
     * @should escape backslashes and quotes
     * @should reject null value
     */
    public static String phrase(String field, String value) {
        return field + ":\"" + requireValue(value).replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private static String requireValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("value may not be null");
        }
        return value;
    }

    /**
     * Checks whether the given name is a field of the index, of any type, or another language variant of such a field.
     *
     * <p>A language variant {@code <FIELD>_LANG_XX} counts as known if any language variant of that field is in the index. On a miss the field
     * list is reloaded once and checked again, so that a field added by indexing after the list was cached is found. Reloads happen at most once
     * per {@link #FIELD_RELOAD_INTERVAL_MILLIS}, so that requests with unknown fields cannot make every request reload the schema.
     *
     * @param field field name to check
     * @return true if the index has this field; false otherwise or if the field list cannot be read
     * @should accept index fields and their language variants
     * @should accept fields of any type
     * @should reload the field list once on a miss
     * @should not reload the field list again within the interval
     */
    public static boolean isKnownField(String field) {
        if (field == null || field.isBlank()) {
            return false;
        }
        IndexAccess index = IndexAccess.unrestricted(UnrestrictedUse.SCHEMA);
        try {
            if (isIn(index.getAllIndexFieldNames(), field)) {
                return true;
            }
            long now = System.currentTimeMillis();
            if (now - lastFieldReload < FIELD_RELOAD_INTERVAL_MILLIS) {
                return false;
            }
            // Concurrent misses may each reload once; the guard only keeps reloads rare, it does not serialize the index request
            lastFieldReload = now;
            index.reloadFieldNames();
            return isIn(index.getAllIndexFieldNames(), field);
        } catch (IndexUnreachableException e) {
            return false;
        }
    }

    private static boolean isIn(List<String> fields, String field) {
        if (fields == null) {
            return false;
        }
        if (fields.contains(field)) {
            return true;
        }
        Matcher m = LANGUAGE_FIELD.matcher(field);
        return m.matches() && fields.stream().anyMatch(f -> f.startsWith(m.group(1)));
    }

    /**
     * Allows the next miss to reload the field list; for tests.
     */
    static void resetFieldReload() {
        lastFieldReload = Long.MIN_VALUE / 2;
    }
}
