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
package io.goobi.viewer.model.seo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class NormalizedDateTest {

    /**
     * @see NormalizedDate#toIso()
     * @verifies write range with slash
     */
    @Test
    void toIso_shouldWriteRangeWithSlash() {
        assertEquals("1935/1970", new NormalizedDate(1935, null, null, 1970).toIso());
    }

    /**
     * @see NormalizedDate#toIso()
     * @verifies keep month precision
     */
    @Test
    void toIso_shouldKeepMonthPrecision() {
        assertEquals("2001-03", new NormalizedDate(2001, 3, null, null).toIso());
    }

    /**
     * @see NormalizedDate#toHighwire()
     * @verifies write full date with slashes
     */
    @Test
    void toHighwire_shouldWriteFullDateWithSlashes() {
        assertEquals("2001/03/15", new NormalizedDate(2001, 3, 15, null).toHighwire());
    }

    /**
     * @see NormalizedDate#toHighwire()
     * @verifies write year for month precision
     */
    @Test
    void toHighwire_shouldWriteYearForMonthPrecision() {
        assertEquals("2001", new NormalizedDate(2001, 3, null, null).toHighwire());
    }

    /**
     * @see NormalizedDate#toHighwire()
     * @verifies write start year for range
     */
    @Test
    void toHighwire_shouldWriteStartYearForRange() {
        assertEquals("1935", new NormalizedDate(1935, null, null, 1970).toHighwire());
    }
}
