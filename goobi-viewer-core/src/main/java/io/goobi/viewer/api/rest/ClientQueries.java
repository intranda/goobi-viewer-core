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
package io.goobi.viewer.api.rest;

import java.util.List;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.access.FilterInput;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.SortInput;

/**
 * Checks query text that REST clients send and answers text outside what clients may send as a bad request.
 */
public final class ClientQueries {

    private ClientQueries() {
    }

    /**
     * Rejects client input with local parameters as a bad request.
     *
     * @param query query sent by a client; may be null
     * @throws IllegalRequestException if the query carries local parameters, the nested query field or control characters
     */
    public static void requireAllowed(String query) throws IllegalRequestException {
        if (!QueryInput.isAllowed(query)) {
            throw new IllegalRequestException(QueryInput.MESSAGE);
        }
    }

    /**
     * Returns the given client filter rebuilt by {@link FilterInput#parse(String)}.
     *
     * @param filter filter sent by a client; may be null
     * @return rebuilt filter; null if filter is null
     * @throws IllegalRequestException if the filter is outside the grammar
     */
    public static String filter(String filter) throws IllegalRequestException {
        try {
            return FilterInput.parse(filter);
        } catch (IllegalArgumentException e) {
            throw new IllegalRequestException(QueryInput.MESSAGE);
        }
    }

    /**
     * Returns the sort fields of the given client sort string (see {@link SortInput#parse(String)}).
     *
     * @param sortString sort string sent by a client; may be null
     * @return field/direction pairs; empty if sortString is blank
     * @throws IllegalRequestException if the sort string is malformed or names a field clients may not sort by
     */
    public static List<StringPair> sort(String sortString) throws IllegalRequestException {
        try {
            return SortInput.parse(sortString);
        } catch (IllegalArgumentException e) {
            throw new IllegalRequestException(QueryInput.MESSAGE);
        }
    }

    /**
     * Returns the given sort fields built from client input if clients may sort by each of them (see {@link SortInput#requireAllowed(List)}).
     *
     * @param sortFields field/direction pairs built from client input; may be null
     * @return sortFields unchanged
     * @throws IllegalRequestException if a field is not allowed
     */
    public static List<StringPair> sortFields(List<StringPair> sortFields) throws IllegalRequestException {
        try {
            return SortInput.requireAllowed(sortFields);
        } catch (IllegalArgumentException e) {
            throw new IllegalRequestException(QueryInput.MESSAGE);
        }
    }

    /**
     * Rejects a single sort field name from a client as a bad request unless clients may sort by it (see
     * {@link SortInput#requireAllowedField(String)}). A blank value is accepted; the caller decides what it means.
     *
     * @param field sort field sent by a client; may be null or blank
     * @throws IllegalRequestException if the field is not blank and not allowed
     */
    public static void sortField(String field) throws IllegalRequestException {
        if (field == null || field.isBlank()) {
            return;
        }
        try {
            SortInput.requireAllowedField(field);
        } catch (IllegalArgumentException e) {
            throw new IllegalRequestException(QueryInput.MESSAGE);
        }
    }
}
