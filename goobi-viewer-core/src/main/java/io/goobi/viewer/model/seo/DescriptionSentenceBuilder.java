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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.apache.commons.lang3.StringUtils;

import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.viewer.StructElementStub;

/**
 * Builds the fallback page description from structure type, creators, date and site name.
 */
public class DescriptionSentenceBuilder {

    static final String SEPARATOR = " · ";
    static final String ET_AL_KEY = "seo__sentence_et_al";
    private static final String ET_AL_DEFAULT = "et al.";
    private static final int MAX_CREATORS = 2;
    private static final String UNTRANSLATED_MARKER = "zzz";

    private final MetadataRoleResolver resolver;
    private final DateNormalizer dateNormalizer;
    private final BiFunction<String, Locale, Optional<String>> translator;
    private final Supplier<String> siteName;

    /**
     * Creates a new builder.
     *
     * @param resolver resolver for the creator role
     * @param dateNormalizer normalizer for the date role
     * @param translator translates a message key into the given language; empty if there is no translation
     * @param siteName supplier of the website name
     */
    public DescriptionSentenceBuilder(MetadataRoleResolver resolver, DateNormalizer dateNormalizer,
            BiFunction<String, Locale, Optional<String>> translator, Supplier<String> siteName) {
        this.resolver = resolver;
        this.dateNormalizer = dateNormalizer;
        this.translator = translator;
        this.siteName = siteName;
    }

    /**
     * Creates a translator backed by the message bundles that does not fall back to the default language.
     *
     * @return translator that returns empty for missing keys, empty values and values ending in zzz
     * @should return empty if translation ends with zzz
     * @should return empty for nonexistent key
     */
    public static BiFunction<String, Locale, Optional<String>> bundleTranslator() {
        return (key, locale) -> {
            String value = ViewerResourceBundle.getTranslation(key, locale, false, false, false, false);
            if (StringUtils.isBlank(value) || value.endsWith(UNTRANSLATED_MARKER)) {
                return Optional.empty();
            }
            return Optional.of(value);
        };
    }

    /**
     * Builds the sentence for the given element.
     *
     * <p>If the et-al marker has no translation, the default "et al." is used.
     *
     * @param element element to describe
     * @param locale current language
     * @return sentence, or empty if nothing but the site name would remain
     * @should join type creators date and site name
     * @should limit creators to two with et al
     * @should keep type if translation equals key
     * @should drop type if translation missing
     * @should return empty if only site name remains
     * @should use default et al if marker has no translation
     */
    public Optional<String> build(StructElementStub element, Locale locale) {
        List<String> parts = new ArrayList<>();
        if (StringUtils.isNotBlank(element.getDocStructType())) {
            translator.apply(element.getDocStructType(), locale).ifPresent(parts::add);
        }
        List<String> creators = resolver.getValues(element, MetadataRole.CREATOR, locale);
        if (!creators.isEmpty()) {
            String joined = String.join(", ", creators.subList(0, Math.min(MAX_CREATORS, creators.size())));
            if (creators.size() > MAX_CREATORS) {
                joined += " " + translator.apply(ET_AL_KEY, locale).orElse(ET_AL_DEFAULT);
            }
            parts.add(joined);
        }
        dateNormalizer.normalize(element, locale).ifPresent(d -> parts.add(d.toDisplay()));
        if (parts.isEmpty()) {
            return Optional.empty();
        }
        String site = siteName.get();
        if (StringUtils.isNotBlank(site)) {
            parts.add(site);
        }
        return Optional.of(String.join(SEPARATOR, parts));
    }
}
