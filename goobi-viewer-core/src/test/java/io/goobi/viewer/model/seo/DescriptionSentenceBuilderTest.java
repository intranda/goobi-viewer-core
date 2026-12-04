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

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.model.viewer.StructElementStub;

class DescriptionSentenceBuilderTest {

    private static final Map<String, String> TRANSLATIONS = Map.of("document", "Dokument", "seo__sentence_et_al", "u. a.");
    private static final BiFunction<String, Locale, Optional<String>> TRANSLATOR = (k, l) -> Optional.ofNullable(TRANSLATIONS.get(k));

    private static DescriptionSentenceBuilder builder(BiFunction<String, Locale, Optional<String>> translator) {
        MetadataRoleResolver resolver = new MetadataRoleResolver(role -> switch (role) {
            case CREATOR -> List.of("MD_CREATOR");
            case DATE -> List.of("MD_DATE");
            default -> List.of();
        }, role -> false, () -> Locale.GERMAN);
        return new DescriptionSentenceBuilder(resolver, new DateNormalizer(resolver), translator, () -> "Example Library");
    }

    private static StructElementStub element(String type, Map<String, List<String>> fields) {
        StructElementStub stub = new StructElementStub();
        stub.setDocStructType(type);
        stub.setMetadataFields(new HashMap<>(fields));
        return stub;
    }

    /**
     * @see DescriptionSentenceBuilder#build(StructElementStub, Locale)
     * @verifies join type creators date and site name
     */
    @Test
    void build_shouldJoinTypeCreatorsDateAndSiteName() {
        StructElementStub e = element("document", Map.of("MD_CREATOR", List.of("Max Mustermann"), "MD_DATE", List.of("1935-1970")));
        assertEquals("Dokument · Max Mustermann · 1935–1970 · Example Library", builder(TRANSLATOR).build(e, Locale.GERMAN).orElseThrow());
    }

    /**
     * @see DescriptionSentenceBuilder#build(StructElementStub, Locale)
     * @verifies limit creators to two with et al
     */
    @Test
    void build_shouldLimitCreatorsToTwoWithEtAl() {
        StructElementStub e = element("document", Map.of("MD_CREATOR", List.of("A One", "B Two", "C Three")));
        assertEquals("Dokument · A One, B Two u. a. · Example Library", builder(TRANSLATOR).build(e, Locale.GERMAN).orElseThrow());
    }

    /**
     * @see DescriptionSentenceBuilder#build(StructElementStub, Locale)
     * @verifies keep type if translation equals key
     */
    @Test
    void build_shouldKeepTypeIfTranslationEqualsKey() {
        BiFunction<String, Locale, Optional<String>> translator = (k, l) -> Optional.of(k);
        StructElementStub e = element("Map", Map.of("MD_DATE", List.of("1900")));
        assertEquals("Map · 1900 · Example Library", builder(translator).build(e, Locale.GERMAN).orElseThrow());
    }

    /**
     * @see DescriptionSentenceBuilder#build(StructElementStub, Locale)
     * @verifies drop type if translation missing
     */
    @Test
    void build_shouldDropTypeIfTranslationMissing() {
        StructElementStub e = element("unknown", Map.of("MD_DATE", List.of("1900")));
        assertEquals("1900 · Example Library", builder(TRANSLATOR).build(e, Locale.GERMAN).orElseThrow());
    }

    /**
     * @see DescriptionSentenceBuilder#build(StructElementStub, Locale)
     * @verifies return empty if only site name remains
     */
    @Test
    void build_shouldReturnEmptyIfOnlySiteNameRemains() {
        assertFalse(builder(TRANSLATOR).build(element("unknown", Map.of()), Locale.GERMAN).isPresent());
    }

    /**
     * @see DescriptionSentenceBuilder#bundleTranslator()
     * @verifies return empty if translation ends with zzz
     */
    @Test
    void bundleTranslator_shouldReturnEmptyIfTranslationEndsWithZzz() {
        BiFunction<String, Locale, Optional<String>> translator = DescriptionSentenceBuilder.bundleTranslator();
        assertEquals("Abstract", translator.apply("MD_ABSTRACT", Locale.ENGLISH).orElseThrow());
        assertFalse(translator.apply("MD_ETCHER", Locale.ENGLISH).isPresent());
    }

    /**
     * @see DescriptionSentenceBuilder#build(StructElementStub, Locale)
     * @verifies use default et al if marker has no translation
     */
    @Test
    void build_shouldUseDefaultEtAlIfMarkerHasNoTranslation() {
        BiFunction<String, Locale, Optional<String>> translator =
                (k, l) -> "seo__sentence_et_al".equals(k) ? Optional.empty() : TRANSLATOR.apply(k, l);
        StructElementStub e = element("document", Map.of("MD_CREATOR", List.of("A One", "B Two", "C Three")));
        assertEquals("Dokument · A One, B Two et al. · Example Library", builder(translator).build(e, Locale.GERMAN).orElseThrow());
    }

    /**
     * @see DescriptionSentenceBuilder#bundleTranslator()
     * @verifies return empty for nonexistent key
     */
    @Test
    void bundleTranslator_shouldReturnEmptyForNonexistentKey() {
        assertFalse(DescriptionSentenceBuilder.bundleTranslator().apply("seo__no_such_key_xyz", Locale.ENGLISH).isPresent());
    }
}
