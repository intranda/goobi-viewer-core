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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LogIdValidatorTest {

    /**
     * @see LogIdValidator#validateLogId(String)
     * @verifies return true for valid logIds
     */
    @Test
    void validateLogId_shouldReturnTrueForValidLogIds() {
        assertTrue(LogIdValidator.validateLogId("LOG_0000"));
        assertTrue(LogIdValidator.validateLogId("LOG_0004"));
        assertTrue(LogIdValidator.validateLogId("log123"));
        assertTrue(LogIdValidator.validateLogId("_x"));
        assertTrue(LogIdValidator.validateLogId("0001"));
        // NCName characters used by other METS producers
        assertTrue(LogIdValidator.validateLogId("LOG.1-a"));
        assertTrue(LogIdValidator.validateLogId("DMDLOG-12.3"));
        assertTrue(LogIdValidator.validateLogId("L".repeat(LogIdValidator.MAX_LENGTH)));
    }

    /**
     * @see LogIdValidator#validateLogId(String)
     * @verifies return false if logId null or empty
     */
    @Test
    void validateLogId_shouldReturnFalseIfLogIdNullOrEmpty() {
        assertFalse(LogIdValidator.validateLogId(null));
        assertFalse(LogIdValidator.validateLogId(""));
        assertFalse(LogIdValidator.validateLogId(" "));
    }

    /**
     * @see LogIdValidator#validateLogId(String)
     * @verifies return false if logId too long
     */
    @Test
    void validateLogId_shouldReturnFalseIfLogIdTooLong() {
        assertFalse(LogIdValidator.validateLogId("L".repeat(LogIdValidator.MAX_LENGTH + 1)));
    }

    /**
     * @see LogIdValidator#validateLogId(String)
     * @verifies return false if logId contains query syntax
     */
    @Test
    void validateLogId_shouldReturnFalseIfLogIdContainsQuerySyntax() {
        // Solr / XPath injection payload via the section ID
        assertFalse(LogIdValidator.validateLogId("* OR x' or @ID='LOG_0003' or @ID='y"));
        assertFalse(LogIdValidator.validateLogId("x'or'1'='1"));
        assertFalse(LogIdValidator.validateLogId("*"));
        assertFalse(LogIdValidator.validateLogId("LOG_0001 OR LOG_0002"));
        assertFalse(LogIdValidator.validateLogId("LOG:1"));
        assertFalse(LogIdValidator.validateLogId("LOG\"1"));
        assertFalse(LogIdValidator.validateLogId("LOG(1)"));
        assertFalse(LogIdValidator.validateLogId("LOG+1"));
        assertFalse(LogIdValidator.validateLogId("LOG/1"));
        assertFalse(LogIdValidator.validateLogId("LOG\\1"));
        assertFalse(LogIdValidator.validateLogId("LOG_1\n"));
        assertFalse(LogIdValidator.validateLogId("LOG%201"));
    }

    /**
     * @see LogIdValidator#validateLogId(String)
     * @verifies return false if logId starts with hyphen or period
     */
    @Test
    void validateLogId_shouldReturnFalseIfLogIdStartsWithHyphenOrPeriod() {
        assertFalse(LogIdValidator.validateLogId("-"));
        assertFalse(LogIdValidator.validateLogId("-LOG_0001"));
        assertFalse(LogIdValidator.validateLogId("-3.349e+52"));
        assertFalse(LogIdValidator.validateLogId(".LOG"));
    }

    /**
     * @see LogIdValidator#validateLogId(String)
     * @verifies return false if logId contains non ascii characters
     */
    @Test
    void validateLogId_shouldReturnFalseIfLogIdContainsNonAsciiCharacters() {
        assertFalse(LogIdValidator.validateLogId("LOG_ä"));
        assertFalse(LogIdValidator.validateLogId("LOG_١"));
    }
}
