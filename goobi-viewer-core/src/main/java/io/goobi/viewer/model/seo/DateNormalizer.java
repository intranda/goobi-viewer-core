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

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.goobi.viewer.model.viewer.StructElementStub;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Normalizes the value of the date role to a {@link NormalizedDate}.
 */
public class DateNormalizer {

    private static final Pattern ISO_DATE = Pattern.compile("^(\\d{4})-(\\d{2})(?:-(\\d{2}))?$");
    private static final Pattern YEAR = Pattern.compile("^(\\d{4})$");
    private static final Pattern YEAR_RANGE = Pattern.compile("^(\\d{4})\\s*(?:-|–|/|bis)\\s*(\\d{4})$");
    private static final Pattern LANG_SUFFIX = Pattern.compile("_LANG_[A-Z]+$");

    private static final String START_SUFFIX = "START";
    private static final String END_SUFFIX = "END";

    private final MetadataRoleResolver resolver;

    /**
     * Creates a new normalizer.
     *
     * @param resolver resolver that supplies the winning field of the date role
     */
    public DateNormalizer(MetadataRoleResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * Determines the normalized date of the element.
     *
     * @param element element to read the date from
     * @param locale current language
     * @return normalized date, if any could be determined
     * @should parse iso date
     * @should parse year range with bis
     * @should use start end companion fields
     * @should strip language suffix before companion lookup
     * @should fall back to year range only if role not overridden
     * @should return empty if nothing parsable
     * @should treat range with end before start as unparsable
     * @should fall back to year range if date role has no field
     */
    public Optional<NormalizedDate> normalize(StructElementStub element, Locale locale) {
        Optional<String> winning = resolver.getWinningField(element, MetadataRole.DATE, locale);
        if (winning.isPresent()) {
            Optional<String> raw = resolver.getFirstValue(element, MetadataRole.DATE, locale);
            Optional<NormalizedDate> parsed = raw.flatMap(DateNormalizer::parse);
            if (parsed.isPresent()) {
                return parsed;
            }
            Optional<NormalizedDate> companion = fromCompanionFields(element, LANG_SUFFIX.matcher(winning.get()).replaceFirst(""));
            if (companion.isPresent()) {
                return companion;
            }
        }
        if (!resolver.isOverridden(MetadataRole.DATE)) {
            return fromYearField(element);
        }
        return Optional.empty();
    }

    private static Optional<NormalizedDate> parse(String raw) {
        String value = raw.trim();
        Matcher m = ISO_DATE.matcher(value);
        if (m.matches()) {
            int month = Integer.parseInt(m.group(2));
            Integer day = m.group(3) != null ? Integer.valueOf(m.group(3)) : null;
            if (month < 1 || month > 12 || day != null && (day < 1 || day > 31)) {
                return Optional.empty();
            }
            return Optional.of(new NormalizedDate(Integer.parseInt(m.group(1)), month, day, null));
        }
        m = YEAR.matcher(value);
        if (m.matches()) {
            return Optional.of(new NormalizedDate(Integer.parseInt(m.group(1)), null, null, null));
        }
        m = YEAR_RANGE.matcher(value);
        if (m.matches()) {
            int start = Integer.parseInt(m.group(1));
            int end = Integer.parseInt(m.group(2));
            return end < start ? Optional.empty() : Optional.of(range(start, end));
        }
        return Optional.empty();
    }

    private static NormalizedDate range(int start, int end) {
        return new NormalizedDate(start, null, null, end == start ? null : end);
    }

    private Optional<NormalizedDate> fromCompanionFields(StructElementStub element, String field) {
        Optional<Integer> start = firstYear(element, field + START_SUFFIX);
        if (start.isEmpty()) {
            return Optional.empty();
        }
        Optional<Integer> end = firstYear(element, field + END_SUFFIX);
        return Optional.of(range(start.get(), end.orElse(start.get())));
    }

    private Optional<Integer> firstYear(StructElementStub element, String field) {
        List<String> values = element.getMetadataFields().get(field);
        if (values == null) {
            return Optional.empty();
        }
        return values.stream()
                .filter(MetadataRoleResolver::isValidValue)
                .map(v -> YEAR.matcher(v.trim()))
                .filter(Matcher::matches)
                .map(m -> Integer.valueOf(m.group(1)))
                .findFirst();
    }

    private Optional<NormalizedDate> fromYearField(StructElementStub element) {
        List<String> values = element.getMetadataFields().get(SolrConstants.YEAR);
        if (values == null) {
            return Optional.empty();
        }
        List<Integer> years = values.stream()
                .filter(MetadataRoleResolver::isValidValue)
                .map(v -> YEAR.matcher(v.trim()))
                .filter(Matcher::matches)
                .map(m -> Integer.valueOf(m.group(1)))
                .toList();
        if (years.isEmpty()) {
            return Optional.empty();
        }
        int min = years.stream().mapToInt(Integer::intValue).min().getAsInt();
        int max = years.stream().mapToInt(Integer::intValue).max().getAsInt();
        return Optional.of(range(min, max));
    }
}
