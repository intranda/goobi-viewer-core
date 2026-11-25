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
package io.goobi.viewer.faces.validators;

import java.util.regex.Pattern;

/**
 * Syntax validator for structure element identifiers (LOGID, METS {@code mets:div/@ID}) received from clients, e.g. as REST path parameters.
 * <p>
 * METS IDs are of type {@code xs:ID} (NCName), so letters, digits, underscores, hyphens and periods must be accepted. A leading digit is
 * accepted as well for backwards compatibility. Everything else (whitespace, quotes, colons, wildcards, brackets, operators, a leading hyphen or
 * period) is rejected, so that a valid LOGID can neither change the structure of a Solr query nor of an XPath expression.
 */
public final class LogIdValidator {

    /** Pattern a client-supplied LOGID must match. */
    public static final String LOGID_REGEX = "^[A-Za-z0-9_][A-Za-z0-9_.-]*$";

    /** Maximum accepted LOGID length. */
    static final int MAX_LENGTH = 255;

    private static final Pattern LOGID_PATTERN = Pattern.compile(LOGID_REGEX);

    private LogIdValidator() {
        // Static utility
    }

    /**
     * Checks whether the given value is a syntactically valid LOGID.
     *
     * @param logId structure element identifier to validate
     * @return true if the given LOGID is non-empty, not longer than 255 characters and matches {@link #LOGID_REGEX}; false otherwise
     * @should return true for valid logIds
     * @should return false if logId null or empty
     * @should return false if logId too long
     * @should return false if logId contains query syntax
     * @should return false if logId starts with hyphen or period
     * @should return false if logId contains non ascii characters
     */
    public static boolean validateLogId(String logId) {
        if (logId == null || logId.isEmpty() || logId.length() > MAX_LENGTH) {
            return false;
        }

        return LOGID_PATTERN.matcher(logId).matches();
    }
}
