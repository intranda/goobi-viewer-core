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

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.model.viewer.StructElementStub;

class MetadataRoleResolverTest {

    private static MetadataRoleResolver resolver(Locale defaultLocale, String... descriptionFields) {
        return new MetadataRoleResolver(role -> switch (role) {
            case DESCRIPTION -> List.of(descriptionFields);
            case CREATOR -> List.of("MD_CREATOR", "MD_AUTHOR");
            case TITLE -> List.of("MD_TITLE");
            case DATE -> List.of("MD_YEARPUBLISH");
            default -> List.of();
        }, role -> false, () -> defaultLocale);
    }

    private static StructElementStub element(Map<String, List<String>> fields) {
        StructElementStub stub = new StructElementStub();
        stub.setMetadataFields(new HashMap<>(fields));
        return stub;
    }

    /**
     * @see MetadataRoleResolver#getValues(StructElementStub, MetadataRole, Locale)
     * @verifies return first filled field only
     */
    @Test
    void getValues_shouldReturnFirstFilledFieldOnly() {
        StructElementStub el = element(Map.of("MD_ABSTRACT", List.of("a"), "MD_SCOPECONTENT", List.of("b")));
        assertEquals(List.of("a"),
                resolver(Locale.ENGLISH, "MD_ABSTRACT", "MD_SCOPECONTENT").getValues(el, MetadataRole.DESCRIPTION, Locale.ENGLISH));
    }

    /**
     * @see MetadataRoleResolver#getValues(StructElementStub, MetadataRole, Locale)
     * @verifies collect and deduplicate creators
     */
    @Test
    void getValues_shouldCollectAndDeduplicateCreators() {
        StructElementStub el = element(Map.of("MD_CREATOR", List.of("X", "Y"), "MD_AUTHOR", List.of("Y", "Z")));
        assertEquals(List.of("X", "Y", "Z"), resolver(Locale.ENGLISH).getValues(el, MetadataRole.CREATOR, Locale.ENGLISH));
    }

    /**
     * @see MetadataRoleResolver#getValues(StructElementStub, MetadataRole, Locale)
     * @verifies skip access restricted and blank values
     */
    @Test
    void getValues_shouldSkipAccessRestrictedAndBlankValues() {
        StructElementStub el = element(Map.of("MD_INFORMATION", List.of(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED, "  ", ""),
                "MD_ABSTRACT", List.of("visible")));
        MetadataRoleResolver r = resolver(Locale.ENGLISH, "MD_INFORMATION", "MD_ABSTRACT");
        assertEquals(List.of("visible"), r.getValues(el, MetadataRole.DESCRIPTION, Locale.ENGLISH));
        StructElementStub only = element(Map.of("MD_INFORMATION", List.of(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED)));
        assertTrue(r.getValues(only, MetadataRole.DESCRIPTION, Locale.ENGLISH).isEmpty());
        assertFalse(r.getFirstValue(only, MetadataRole.DESCRIPTION, Locale.ENGLISH).isPresent());
    }

    /**
     * @see MetadataRoleResolver#getValues(StructElementStub, MetadataRole, Locale)
     * @verifies prefer current language variant
     */
    @Test
    void getValues_shouldPreferCurrentLanguageVariant() {
        StructElementStub el = element(Map.of("MD_ABSTRACT", List.of("plain"), "MD_ABSTRACT_LANG_FR", List.of("french"),
                "MD_ABSTRACT_LANG_EN", List.of("english")));
        assertEquals(List.of("french"),
                resolver(Locale.ENGLISH, "MD_ABSTRACT").getValues(el, MetadataRole.DESCRIPTION, Locale.FRENCH));
    }

    /**
     * @see MetadataRoleResolver#getValues(StructElementStub, MetadataRole, Locale)
     * @verifies fall back to default language variant not german
     */
    @Test
    void getValues_shouldFallBackToDefaultLanguageVariantNotGerman() {
        StructElementStub el = element(Map.of("MD_ABSTRACT_LANG_DE", List.of("deutsch"), "MD_ABSTRACT_LANG_EN", List.of("english")));
        assertEquals(List.of("english"),
                resolver(Locale.ENGLISH, "MD_ABSTRACT").getValues(el, MetadataRole.DESCRIPTION, Locale.FRENCH));
    }

    /**
     * @see MetadataRoleResolver#getFirstValue(StructElementStub, MetadataRole, Locale, Predicate)
     * @verifies skip values rejected by predicate
     */
    @Test
    void getFirstValue_shouldSkipValuesRejectedByPredicate() {
        StructElementStub el = element(Map.of("MD_PI_DOI", List.of("keine DOI"), "MD_PI_DOI_URL", List.of("https://doi.org/10.1234/x")));
        assertEquals(Optional.of("https://doi.org/10.1234/x"),
                doiResolver().getFirstValue(el, MetadataRole.DOI, Locale.ENGLISH, v -> SeoValueFormatter.toBareDoi(v).isPresent()));
    }

    /**
     * @see MetadataRoleResolver#getFirstValue(StructElementStub, MetadataRole, Locale, Predicate)
     * @verifies skip restricted values with predicate
     */
    @Test
    void getFirstValue_shouldSkipRestrictedValuesWithPredicate() {
        StructElementStub el = element(
                Map.of("MD_PI_DOI", List.of(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED), "MD_PI_DOI_URL", List.of("10.1234/y")));
        assertEquals(Optional.of("10.1234/y"), doiResolver().getFirstValue(el, MetadataRole.DOI, Locale.ENGLISH, v -> true));
    }

    private static MetadataRoleResolver doiResolver() {
        return new MetadataRoleResolver(role -> List.of("MD_PI_DOI", "MD_PI_DOI_URL"), role -> false, () -> Locale.ENGLISH);
    }

    /**
     * @see MetadataRoleResolver#getWinningField(StructElementStub, MetadataRole, Locale)
     * @verifies return language suffixed name
     */
    @Test
    void getWinningField_shouldReturnLanguageSuffixedName() {
        StructElementStub el = element(Map.of("MD_ABSTRACT_LANG_FR", List.of("french")));
        MetadataRoleResolver r = resolver(Locale.ENGLISH, "MD_ABSTRACT");
        assertEquals(Optional.of("MD_ABSTRACT_LANG_FR"), r.getWinningField(el, MetadataRole.DESCRIPTION, Locale.FRENCH));
    }

    /**
     * @see MetadataRoleResolver#getFirstValue(StructElementStub, MetadataRole, Locale)
     * @verifies return first value of winning field
     */
    @Test
    void getFirstValue_shouldReturnFirstValueOfWinningField() {
        StructElementStub el = element(Map.of("MD_ABSTRACT", List.of("a", "b"), "MD_SCOPECONTENT", List.of("c")));
        MetadataRoleResolver r = resolver(Locale.ENGLISH, "MD_ABSTRACT", "MD_SCOPECONTENT");
        assertEquals(Optional.of("a"), r.getFirstValue(el, MetadataRole.DESCRIPTION, Locale.ENGLISH));
    }

    /**
     * @see MetadataRoleResolver#getValues(StructElementStub, MetadataRole, Locale)
     * @verifies prefer plain field over default language variant
     */
    @Test
    void getValues_shouldPreferPlainFieldOverDefaultLanguageVariant() {
        StructElementStub el = element(Map.of("MD_ABSTRACT", List.of("plain"), "MD_ABSTRACT_LANG_EN", List.of("english")));
        assertEquals(List.of("plain"), resolver(Locale.ENGLISH, "MD_ABSTRACT").getValues(el, MetadataRole.DESCRIPTION, Locale.FRENCH));
    }

    /**
     * @see MetadataRoleResolver#getWinningField(StructElementStub, MetadataRole, Locale)
     * @verifies return empty when no field has a valid value
     */
    @Test
    void getWinningField_shouldReturnEmptyWhenNoFieldHasValidValue() {
        StructElementStub el = element(Map.of("MD_ABSTRACT", List.of(" ")));
        assertEquals(Optional.empty(), resolver(Locale.ENGLISH, "MD_ABSTRACT").getWinningField(el, MetadataRole.DESCRIPTION, Locale.ENGLISH));
    }

    /**
     * @see MetadataRoleResolver#isValidValue(String)
     * @verifies reject blank and access restricted values
     */
    @Test
    void isValidValue_shouldRejectBlankAndAccessRestrictedValues() {
        assertFalse(MetadataRoleResolver.isValidValue(null));
        assertFalse(MetadataRoleResolver.isValidValue(" "));
        assertFalse(MetadataRoleResolver.isValidValue(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED));
        assertTrue(MetadataRoleResolver.isValidValue("x"));
    }
}
