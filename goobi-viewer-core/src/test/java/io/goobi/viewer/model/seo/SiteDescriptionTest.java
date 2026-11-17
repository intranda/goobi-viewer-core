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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class SiteDescriptionTest {

    /**
     * @see SiteDescription#read(String)
     * @verifies return empty if value null
     */
    @Test
    void read_shouldReturnEmptyIfValueNull() {
        assertFalse(SiteDescription.read(null).isPresent());
    }

    /**
     * @see SiteDescription#read(String)
     * @verifies return empty if value blank
     */
    @Test
    void read_shouldReturnEmptyIfValueBlank() {
        assertFalse(SiteDescription.read("   ").isPresent());
    }

    /**
     * @see SiteDescription#read(String)
     * @verifies return truncated plain text
     */
    @Test
    void read_shouldReturnTruncatedPlainText() {
        String longText = "<b>word</b> ".repeat(40);
        Optional<String> result = SiteDescription.read(longText);
        assertTrue(result.isPresent());
        assertTrue(result.get().length() <= 160);
        assertTrue(result.get().endsWith("…"));
        assertFalse(result.get().contains("<"));
        assertEquals("Short text", SiteDescription.read("<p>Short   text</p>").orElse(null));
    }
}
