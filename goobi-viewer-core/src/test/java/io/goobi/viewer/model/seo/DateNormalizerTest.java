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

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.model.viewer.StructElementStub;

class DateNormalizerTest {

    private static DateNormalizer normalizer(boolean overridden, String... dateFields) {
        return new DateNormalizer(new MetadataRoleResolver(role -> role == MetadataRole.DATE ? List.of(dateFields) : List.of(),
                role -> overridden, () -> Locale.ENGLISH));
    }

    private static StructElementStub element(Map<String, List<String>> fields) {
        StructElementStub stub = new StructElementStub();
        stub.setMetadataFields(new HashMap<>(fields));
        return stub;
    }

    /**
     * @see DateNormalizer#normalize(StructElementStub, Locale)
     * @verifies parse iso date
     */
    @Test
    void normalize_shouldParseIsoDate() {
        Optional<NormalizedDate> result = normalizer(false, "MD_DATE").normalize(element(Map.of("MD_DATE", List.of("1932-05-07"))), Locale.ENGLISH);
        assertTrue(result.isPresent());
        assertEquals("1932-05-07", result.get().toSchemaOrg());
        assertEquals("1932", result.get().toDisplay());
    }

    /**
     * @see DateNormalizer#normalize(StructElementStub, Locale)
     * @verifies parse year range with bis
     */
    @Test
    void normalize_shouldParseYearRangeWithBis() {
        NormalizedDate result =
                normalizer(false, "MD_DATE").normalize(element(Map.of("MD_DATE", List.of("1935 bis 1970"))), Locale.ENGLISH).orElseThrow();
        assertTrue(result.isRange());
        assertEquals("1935", result.toSchemaOrg());
        assertEquals("1935–1970", result.toDisplay());
    }

    /**
     * @see DateNormalizer#normalize(StructElementStub, Locale)
     * @verifies use start end companion fields
     */
    @Test
    void normalize_shouldUseStartEndCompanionFields() {
        NormalizedDate result = normalizer(false, "MD_DATE")
                .normalize(element(Map.of("MD_DATE", List.of("um 1900"), "MD_DATESTART", List.of("1890"), "MD_DATEEND", List.of("1910"))),
                        Locale.ENGLISH)
                .orElseThrow();
        assertEquals("1890–1910", result.toDisplay());
    }

    /**
     * @see DateNormalizer#normalize(StructElementStub, Locale)
     * @verifies strip language suffix before companion lookup
     */
    @Test
    void normalize_shouldStripLanguageSuffixBeforeCompanionLookup() {
        NormalizedDate result = normalizer(false, "MD_DATE")
                .normalize(element(Map.of("MD_DATE_LANG_EN", List.of("circa 1900"), "MD_DATESTART", List.of("1890"), "MD_DATEEND", List.of("1910"))),
                        Locale.ENGLISH)
                .orElseThrow();
        assertEquals("1890–1910", result.toDisplay());
    }

    /**
     * @see DateNormalizer#normalize(StructElementStub, Locale)
     * @verifies fall back to year range only if role not overridden
     */
    @Test
    void normalize_shouldFallBackToYearRangeOnlyIfRoleNotOverridden() {
        StructElementStub el = element(Map.of("MD_DATE", List.of("unknown"), "YEAR", List.of("1850", "1790", "1820")));
        assertEquals("1790–1850", normalizer(false, "MD_DATE").normalize(el, Locale.ENGLISH).orElseThrow().toDisplay());
        assertTrue(normalizer(true, "MD_DATE").normalize(el, Locale.ENGLISH).isEmpty());
    }

    /**
     * @see DateNormalizer#normalize(StructElementStub, Locale)
     * @verifies return empty if nothing parsable
     */
    @Test
    void normalize_shouldReturnEmptyIfNothingParsable() {
        assertTrue(normalizer(false, "MD_DATE").normalize(element(Map.of("MD_DATE", List.of("sometime"))), Locale.ENGLISH).isEmpty());
    }

    /**
     * @see DateNormalizer#normalize(StructElementStub, Locale)
     * @verifies treat range with end before start as unparsable
     */
    @Test
    void normalize_shouldTreatRangeWithEndBeforeStartAsUnparsable() {
        StructElementStub el = element(Map.of("MD_DATE", List.of("1970-1935"), "YEAR", List.of("1800")));
        assertEquals("1800", normalizer(false, "MD_DATE").normalize(el, Locale.ENGLISH).orElseThrow().toDisplay());
        assertTrue(normalizer(true, "MD_DATE").normalize(el, Locale.ENGLISH).isEmpty());
    }

    /**
     * @see DateNormalizer#normalize(StructElementStub, Locale)
     * @verifies fall back to year range if date role has no field
     */
    @Test
    void normalize_shouldFallBackToYearRangeIfDateRoleHasNoField() {
        StructElementStub el = element(Map.of("YEAR", List.of("1850", "1790")));
        assertEquals("1790–1850", normalizer(false, "MD_DATE").normalize(el, Locale.ENGLISH).orElseThrow().toDisplay());
    }
}
