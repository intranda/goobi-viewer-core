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
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Checks sort expressions that clients send and the sorts the index access sends.
 *
 * <p>A client may sort only by plain field names the index knows, by {@link SolrConstants#SORT_RELEVANCE} or by
 * {@link SolrConstants#SORT_RANDOM} (also in the seeded form {@code random_<n>}). Function sorts and sorts with sub-queries are rejected,
 * since they can evaluate expressions over documents the requester may not list. Rejections throw {@link RejectedQueryException}, whose
 * message never repeats the input.
 */
public final class SortInput {

    private static final Pattern FIELD = Pattern.compile("[A-Za-z0-9_]+");

    /** Seeded random sort field of the index schema. */
    private static final Pattern RANDOM_FIELD = Pattern.compile("random_[0-9]+");

    /** One sort clause from a request: optional "!" for descending, field name, optional direction; spaces around it are ignored. */
    private static final Pattern CLIENT_CLAUSE = Pattern.compile(" *(!?)([A-Za-z0-9_]+)(?: +([A-Za-z]+))? *");

    /** One clause of the sort string of the search URL: optional "!" for descending and a field name, nothing else. */
    private static final Pattern SEARCH_URL_CLAUSE = Pattern.compile("(!?)([A-Za-z_][A-Za-z0-9_]*)");

    /** Sort parameter value the index access sends: comma-separated {@code <field> <asc|desc>} clauses. */
    private static final Pattern SORT_PARAM = Pattern.compile("[A-Za-z0-9_]+ (?:asc|desc)(?: *, *[A-Za-z0-9_]+ (?:asc|desc))*");

    /** Minimum time between two reloads of the field list caused by unknown sort fields. */
    static final long FIELD_RELOAD_INTERVAL_MILLIS = 60_000L;

    private static final String ASC = "asc";
    private static final String DESC = "desc";

    /** Time of the last reload caused by an unknown sort field; volatile instead of a lock, so that no request waits on the index request. */
    private static volatile long lastFieldReload = Long.MIN_VALUE / 2;

    private SortInput() {
    }

    /**
     * Returns the sort fields of the given sort string from a request, after checking that every field is allowed (see
     * {@link #requireAllowed(List)}).
     *
     * <p>Clauses are separated by {@code ;} (the hierarchical form of the search URL, e.g. {@code SORT_YEARPUBLISH;SORT_TITLE}) or by
     * {@code ,}. A clause is a field name, either prefixed with {@code !} for descending order or followed by a space and {@code asc} or
     * {@code desc}; without either it sorts ascending. A trailing separator is ignored.
     *
     * @param sortString sort string sent by a client; may be null
     * @return field/direction pairs; empty (relevance) if sortString is blank
     * @throws RejectedQueryException if the sort string is malformed or names a field that is not allowed
     * @should return empty list for blank sort string
     * @should parse hierarchical form with descending prefix
     * @should parse comma separated clauses with directions
     * @should accept date created and language sort fields
     * @should accept relevance and random forms
     * @should reject function sorts
     * @should reject unknown fields
     * @should reject empty clauses and unknown directions
     */
    public static List<StringPair> parse(String sortString) {
        return requireAllowed(clauses(sortString));
    }

    /**
     * Returns the sort fields of the given sort string of the search URL, without checking the fields against the index.
     *
     * <p>The search URL carries field names separated by {@code ;}, each optionally prefixed with {@code !} for descending order, e.g.
     * {@code !SORT_YEARPUBLISH;SORT_TITLE}. A trailing {@code ;} is ignored; spaces, directions and any other character are rejected.
     *
     * @param sortString sort string of the search URL; may be null
     * @return field/direction pairs; empty if sortString is empty
     * @throws RejectedQueryException if the sort string has another form
     * @should parse fields with descending prefix
     * @should reject spaces directions and functions
     */
    public static List<StringPair> parseSearchUrlSort(String sortString) {
        if (StringUtils.isEmpty(sortString)) {
            return Collections.emptyList();
        }
        return clauses(sortString, ";", SEARCH_URL_CLAUSE);
    }

    /**
     * Returns the field/direction pairs of the given sort string from a request in the form {@link #parse(String)} reads, without checking
     * the fields against the index.
     */
    private static List<StringPair> clauses(String sortString) {
        if (StringUtils.isBlank(sortString)) {
            return Collections.emptyList();
        }
        return clauses(sortString, "[;,]", CLIENT_CLAUSE);
    }

    /**
     * Returns the field/direction pairs of the given non-empty sort string. Group 1 of the clause pattern is the descending prefix, group 2
     * the field and an optional group 3 the direction.
     */
    private static List<StringPair> clauses(String sortString, String separator, Pattern clausePattern) {
        List<StringPair> ret = new ArrayList<>();
        for (String clause : sortString.split(separator)) {
            Matcher m = clausePattern.matcher(clause);
            if (!m.matches()) {
                throw new RejectedQueryException();
            }
            String direction = m.groupCount() < 3 || m.group(3) == null ? null : m.group(3).toLowerCase(Locale.ROOT);
            if (direction != null && (!m.group(1).isEmpty() || !(ASC.equals(direction) || DESC.equals(direction)))) {
                throw new RejectedQueryException();
            }
            if (direction == null) {
                direction = m.group(1).isEmpty() ? ASC : DESC;
            }
            ret.add(new StringPair(m.group(2), direction));
        }
        return ret;
    }

    /**
     * Checks whether {@link #parse(String)} accepts the given sort string.
     *
     * @param sortString sort string sent by a client; may be null
     * @return true if the sort string is blank or names only allowed fields in an accepted form
     * @should return true for blank and known sort strings
     * @should return false for function sorts and unknown fields
     */
    public static boolean isAllowed(String sortString) {
        try {
            parse(sortString);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Checks whether the given sort string has the form {@link #parse(String)} reads and names only fields that are either among the given
     * trusted fields or allowed for clients.
     *
     * <p>Trusted fields come from the configuration, such as the configured sort options; the index may not have documents with them yet and
     * still sorts by them.
     *
     * @param sortString sort string; may be null
     * @param trustedFields field names accepted without asking the index
     * @return true if the sort string is blank or every field is trusted or allowed
     * @should accept trusted fields the index does not know
     * @should reject fields that are neither trusted nor known
     */
    public static boolean isAllowed(String sortString, Collection<String> trustedFields) {
        try {
            for (StringPair sortField : clauses(sortString)) {
                if (!trustedFields.contains(sortField.getOne())) {
                    requireAllowedField(sortField.getOne());
                }
            }
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Returns the given sort fields unchanged if each field is allowed: a plain field name {@code [A-Za-z0-9_]+} that the index knows, a
     * language variant {@code <FIELD>_LANG_XX} of such a field, {@link SolrConstants#SORT_RELEVANCE}, {@link SolrConstants#SORT_RANDOM} or
     * {@code random_<n>}.
     *
     * @param sortFields field/direction pairs built from a request; may be null
     * @return sortFields unchanged
     * @throws RejectedQueryException if a field is blank or not allowed
     * @should accept known fields
     * @should reject fields the index does not know
     */
    public static List<StringPair> requireAllowed(List<StringPair> sortFields) {
        if (sortFields != null) {
            for (StringPair sortField : sortFields) {
                requireAllowedField(sortField.getOne());
            }
        }
        return sortFields;
    }

    /**
     * Returns the given field name unchanged if a client may sort by it (see {@link #requireAllowed(List)}).
     *
     * @param field single sort field name sent by a client
     * @return field unchanged
     * @throws RejectedQueryException if the field is blank or not allowed
     * @should accept date created
     * @should reject function sort
     */
    public static String requireAllowedField(String field) {
        if (field == null || !FIELD.matcher(field).matches()) {
            throw new RejectedQueryException();
        }
        if (SolrConstants.SORT_RELEVANCE.equals(field) || SolrConstants.SORT_RANDOM.equals(field) || RANDOM_FIELD.matcher(field).matches()
                || isIndexField(field)) {
            return field;
        }
        throw new RejectedQueryException();
    }

    /**
     * Checks whether the index has a field with the given name, of any type, or another language variant of it.
     *
     * <p>On a miss the field list is reloaded once and checked again, so that a field added by indexing after the list was cached is found.
     * Reloads happen at most once per {@link #FIELD_RELOAD_INTERVAL_MILLIS}, so that requests with unknown fields cannot make every request
     * reload the schema.
     *
     * @param field plain field name
     * @return true if the index has the field
     * @should reload the field list once on a miss
     * @should not reload the field list again within the interval
     */
    static boolean isIndexField(String field) {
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
        Matcher m = QueryInput.LANGUAGE_FIELD.matcher(field);
        return m.matches() && fields.stream().anyMatch(f -> f.startsWith(m.group(1)));
    }

    /**
     * Allows the next miss to reload the field list; for tests.
     */
    static void resetFieldReload() {
        lastFieldReload = Long.MIN_VALUE / 2;
    }

    /**
     * Checks the sort fields the index access sends: every non-empty field must be a plain field name {@code [A-Za-z0-9_]+}. Empty fields are
     * skipped by the search index; the direction is sent as {@code asc} or {@code desc} whatever the pair holds.
     *
     * @param sortFields field/direction pairs; may be null
     * @return sortFields unchanged
     * @throws RejectedQueryException if a field is not a plain field name
     * @should accept plain field names and skip empty fields
     * @should reject fields that are not plain field names
     */
    static List<StringPair> checkSortFields(List<StringPair> sortFields) {
        if (sortFields != null) {
            for (StringPair sortField : sortFields) {
                String field = sortField.getOne();
                if (StringUtils.isNotEmpty(field) && !FIELD.matcher(field).matches()) {
                    throw new RejectedQueryException();
                }
            }
        }
        return sortFields;
    }

    /**
     * Checks a sort parameter value the index access sends ({@code sort}, {@code expand.sort}, {@code group.sort}): it must be a
     * comma-separated list of {@code <field> <asc|desc>} with plain field names.
     *
     * @param value parameter value; may be null
     * @throws RejectedQueryException if the value has another form
     * @should accept field and direction lists
     * @should reject other forms
     */
    static void checkSortParam(String value) {
        if (value != null && !SORT_PARAM.matcher(value.trim()).matches()) {
            throw new RejectedQueryException();
        }
    }
}
