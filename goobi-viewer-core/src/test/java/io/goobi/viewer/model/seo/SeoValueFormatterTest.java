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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.LicenseDescription;
import io.goobi.viewer.model.security.CopyrightIndicatorLicense;

class SeoValueFormatterTest extends AbstractTest {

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
     * @see SeoValueFormatter#hasPlainText(String)
     * @verifies return false for markup only
     */
    @Test
    void hasPlainText_shouldReturnFalseForMarkupOnly() {
        assertFalse(SeoValueFormatter.hasPlainText("<br/> <p></p>"));
        assertFalse(SeoValueFormatter.hasPlainText(null));
    }

    /**
     * @see SeoValueFormatter#hasPlainText(String)
     * @verifies return true for markup with text
     */
    @Test
    void hasPlainText_shouldReturnTrueForMarkupWithText() {
        assertTrue(SeoValueFormatter.hasPlainText("<p>text</p>"));
    }

    /**
     * @see SeoValueFormatter#toPlainText(String)
     * @verifies remove br tags and collapse whitespace
     */
    @Test
    void toPlainText_shouldRemoveBrTagsAndCollapseWhitespace() {
        assertEquals("one two three", SeoValueFormatter.toPlainText("<p>one<br/>two\n\n  <b>three</b></p>"));
    }

    /**
     * @see SeoValueFormatter#toBareDoi(String)
     * @verifies strip resolver prefix
     */
    @Test
    void toBareDoi_shouldStripResolverPrefix() {
        assertEquals(Optional.of("10.1234/x"), SeoValueFormatter.toBareDoi("https://doi.org/10.1234/x"));
        assertEquals(Optional.of("10.1234/x"), SeoValueFormatter.toBareDoi(" DOI:10.1234/x "));
        assertEquals(Optional.of("10.1234/x"), SeoValueFormatter.toBareDoi("http://dx.doi.org/10.1234/x"));
    }

    /**
     * @see SeoValueFormatter#toBareDoi(String)
     * @verifies return empty for non doi
     */
    @Test
    void toBareDoi_shouldReturnEmptyForNonDoi() {
        assertTrue(SeoValueFormatter.toBareDoi("keine DOI").isEmpty());
    }

    /**
     * @see SeoValueFormatter#toDoiUrl(String)
     * @verifies add resolver prefix
     */
    @Test
    void toDoiUrl_shouldAddResolverPrefix() {
        assertEquals(Optional.of("https://doi.org/10.1234/x"), SeoValueFormatter.toDoiUrl("10.1234/x"));
    }

    /**
     * @see SeoValueFormatter#toIso2Language(String)
     * @verifies convert three letter code
     */
    @Test
    void toIso2Language_shouldConvertThreeLetterCode() {
        assertEquals(Optional.of("de"), SeoValueFormatter.toIso2Language("ger"));
    }

    /**
     * @see SeoValueFormatter#toIso2Language(String)
     * @verifies return empty for unknown value
     */
    @Test
    void toIso2Language_shouldReturnEmptyForUnknownValue() {
        assertTrue(SeoValueFormatter.toIso2Language("Deutsch; Englisch").isEmpty());
    }

    /**
     * @see SeoValueFormatter#toLicenseUrl(String, Configuration)
     * @verifies keep url value
     */
    @Test
    void toLicenseUrl_shouldKeepUrlValue() {
        assertEquals(Optional.of("https://creativecommons.org/licenses/by/4.0/"),
                SeoValueFormatter.toLicenseUrl("https://creativecommons.org/licenses/by/4.0/", mock(Configuration.class)));
    }

    /**
     * @see SeoValueFormatter#toLicenseUrl(String, Configuration)
     * @verifies use copyright widget url
     */
    @Test
    void toLicenseUrl_shouldUseCopyrightWidgetUrl() {
        Configuration config = mock(Configuration.class);
        when(config.getCopyrightIndicatorLicenseForValue("CC BY")).thenReturn(
                new CopyrightIndicatorLicense("CC BY", "desc", List.of(), "https://example.org/by"));
        assertEquals(Optional.of("https://example.org/by"), SeoValueFormatter.toLicenseUrl("CC BY", config));
    }

    /**
     * @see SeoValueFormatter#toLicenseUrl(String, Configuration)
     * @verifies map license label to url
     */
    @Test
    void toLicenseUrl_shouldMapLicenseLabelToUrl() {
        Configuration config = mock(Configuration.class);
        LicenseDescription license = new LicenseDescription("https://example.org/pdm");
        license.setLabel("Public Domain");
        when(config.getLicenseDescriptions()).thenReturn(List.of(license));
        assertEquals(Optional.of("https://example.org/pdm"), SeoValueFormatter.toLicenseUrl("Public Domain", config));
    }

    /**
     * @see SeoValueFormatter#toLicenseUrl(String, Configuration)
     * @verifies return empty for unmapped text
     */
    @Test
    void toLicenseUrl_shouldReturnEmptyForUnmappedText() {
        Configuration config = mock(Configuration.class);
        when(config.getLicenseDescriptions()).thenReturn(List.of());
        assertTrue(SeoValueFormatter.toLicenseUrl("Alle Rechte vorbehalten", config).isEmpty());
        assertTrue(SeoValueFormatter.toLicenseUrl("  ", config).isEmpty());
    }
}
