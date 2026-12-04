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
package io.goobi.viewer.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ResultRowLimitsTest {

    /**
     * @see ResultRowLimits#clamp(Integer, int, int)
     * @verifies return default if requested is null
     */
    @Test
    void clamp_shouldReturnDefaultIfRequestedIsNull() {
        assertEquals(100, ResultRowLimits.clamp(null, 100, 1000));
    }

    /**
     * @see ResultRowLimits#clamp(Integer, int, int)
     * @verifies return default if requested is negative
     */
    @Test
    void clamp_shouldReturnDefaultIfRequestedIsNegative() {
        assertEquals(100, ResultRowLimits.clamp(-1, 100, 1000));
    }

    /**
     * @see ResultRowLimits#clamp(Integer, int, int)
     * @verifies return requested if within limit
     */
    @Test
    void clamp_shouldReturnRequestedIfWithinLimit() {
        assertEquals(0, ResultRowLimits.clamp(0, 100, 1000));
        assertEquals(1000, ResultRowLimits.clamp(1000, 100, 1000));
    }

    /**
     * @see ResultRowLimits#clamp(Integer, int, int)
     * @verifies return max if requested exceeds limit
     */
    @Test
    void clamp_shouldReturnMaxIfRequestedExceedsLimit() {
        assertEquals(1000, ResultRowLimits.clamp(Integer.MAX_VALUE, 100, 1000));
    }

    /**
     * @see ResultRowLimits#clamp(Integer, int, int)
     * @verifies limit default to max
     */
    @Test
    void clamp_shouldLimitDefaultToMax() {
        assertEquals(10, ResultRowLimits.clamp(null, 100, 10));
    }

    /**
     * @see ResultRowLimits#clamp(Integer, int, int)
     * @verifies return zero for negative default
     */
    @Test
    void clamp_shouldReturnZeroForNegativeDefault() {
        assertEquals(0, ResultRowLimits.clamp(null, -5, 10));
    }
}
