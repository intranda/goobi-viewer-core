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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SeoValueFormatterTest {

    /**
     * @see SeoValueFormatter#truncate(String, int)
     * @verifies cut at word boundary with ellipsis
     */
    @Test
    void truncate_shouldCutAtWordBoundaryWithEllipsis() {
        String result = SeoValueFormatter.truncate("alpha beta gamma delta", 15);
        assertEquals("alpha beta…", result);
        assertTrue(result.length() <= 15);
    }

    /**
     * @see SeoValueFormatter#truncate(String, int)
     * @verifies cut hard with ellipsis when text has no spaces
     */
    @Test
    void truncate_shouldCutHardWithEllipsisWhenTextHasNoSpaces() {
        String result = SeoValueFormatter.truncate("abcdefghijklmnop", 10);
        assertEquals("abcdefghi…", result);
        assertTrue(result.length() <= 10);
    }

    /**
     * @see SeoValueFormatter#truncate(String, int)
     * @verifies keep text up to max length
     */
    @Test
    void truncate_shouldKeepTextUpToMaxLength() {
        assertEquals("alpha beta", SeoValueFormatter.truncate("alpha beta", 10));
    }

    /**
     * @see SeoValueFormatter#toPlainText(String)
     * @verifies remove br tags and collapse whitespace
     */
    @Test
    void toPlainText_shouldRemoveBrTagsAndCollapseWhitespace() {
        assertEquals("one two three", SeoValueFormatter.toPlainText("<p>one<br/>two\n\n  <b>three</b></p>"));
    }
}
