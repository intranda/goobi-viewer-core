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

import java.util.Locale;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.apache.commons.lang3.StringUtils;

/**
 * Reads the translatable website description maintained by administrators.
 */
public final class SiteDescription {

    static final String KEY = "seo__site_description";

    private SiteDescription() {
    }

    /**
     * Reads the website description in the given language.
     *
     * @param translator translates a message key into the given language; empty if there is no translation
     * @param locale language of the description
     * @return plain text of at most 160 characters; empty if the key is missing, blank or untranslated
     * @should return empty if key missing
     * @should return empty if value ends with zzz
     * @should return empty if value blank
     * @should return truncated plain text
     */
    public static Optional<String> read(BiFunction<String, Locale, Optional<String>> translator, Locale locale) {
        return translator.apply(KEY, locale)
                .filter(value -> !value.endsWith(DescriptionSentenceBuilder.UNTRANSLATED_MARKER))
                .map(SeoValueFormatter::toPlainText)
                .filter(StringUtils::isNotBlank)
                .map(text -> SeoValueFormatter.truncate(text, DescriptionResolver.MAX_LENGTH));
    }

    /**
     * Creates a supplier that reads the website description from the message bundles in the given language.
     *
     * @param locale language of the description
     * @return supplier of the website description; empty if there is none
     */
    public static Supplier<Optional<String>> forLocale(Locale locale) {
        BiFunction<String, Locale, Optional<String>> translator = DescriptionSentenceBuilder.bundleTranslator();
        return () -> read(translator, locale);
    }
}
