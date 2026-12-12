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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ServerQuerySignatureTest {

    private static final String EXPRESSION = "{!join from=PI_TOPSTRUCT to=PI}+(DEFAULT:foo) _query_:\"{!join from=IDDOC to=IDDOC_OWNER}x\"";

    /**
     * @see ServerQuerySignature#sign(String)
     * @verifies return url safe signature without padding
     */
    @Test
    void sign_shouldReturnUrlSafeSignatureWithoutPadding() {
        String signature = ServerQuerySignature.sign(EXPRESSION);
        assertTrue(signature.matches("[A-Za-z0-9_-]{43}"), signature);
        assertEquals(signature, ServerQuerySignature.sign(EXPRESSION));
    }

    /**
     * @see ServerQuerySignature#isValid(String, String)
     * @verifies accept signature of the same expression
     */
    @Test
    void isValid_shouldAcceptSignatureOfTheSameExpression() {
        assertTrue(ServerQuerySignature.isValid(EXPRESSION, ServerQuerySignature.sign(EXPRESSION)));
    }

    /**
     * @see ServerQuerySignature#isValid(String, String)
     * @verifies reject signature of another expression
     */
    @Test
    void isValid_shouldRejectSignatureOfAnotherExpression() {
        String signature = ServerQuerySignature.sign(EXPRESSION);
        assertFalse(ServerQuerySignature.isValid(EXPRESSION + " OR *:*", signature));
        assertFalse(ServerQuerySignature.isValid(EXPRESSION, signature.substring(1)));
        assertFalse(ServerQuerySignature.isValid(EXPRESSION, "!!not base64!!"));
    }

    /**
     * @see ServerQuerySignature#isValid(String, String)
     * @verifies return false for null or blank arguments
     */
    @Test
    void isValid_shouldReturnFalseForNullOrBlankArguments() {
        String signature = ServerQuerySignature.sign(EXPRESSION);
        assertFalse(ServerQuerySignature.isValid(null, signature));
        assertFalse(ServerQuerySignature.isValid(" ", ServerQuerySignature.sign(" ")));
        assertFalse(ServerQuerySignature.isValid(EXPRESSION, null));
        assertFalse(ServerQuerySignature.isValid(EXPRESSION, ""));
    }
}
