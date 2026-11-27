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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.apache.commons.lang3.StringUtils;

import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.viewer.StructElementStub;

/**
 * Resolves a {@link MetadataRole} to concrete values of a Solr document, honouring language variants and skipping invalid values.
 */
public class MetadataRoleResolver {

    private static final String LANG_INFIX = "_LANG_";

    private final Function<MetadataRole, List<String>> fields;
    private final Predicate<MetadataRole> overridden;
    private final Supplier<Locale> defaultLocale;

    /**
     * Creates a new resolver.
     *
     * @param fields supplies the prioritized field list of a role
     * @param overridden tells whether a role's field list is overridden in the configuration
     * @param defaultLocale supplies the default language of the instance
     */
    public MetadataRoleResolver(Function<MetadataRole, List<String>> fields, Predicate<MetadataRole> overridden,
            Supplier<Locale> defaultLocale) {
        this.fields = fields;
        this.overridden = overridden;
        this.defaultLocale = defaultLocale;
    }

    /**
     * Creates a resolver backed by the given configuration and the instance's default language.
     *
     * @param config configuration to read the role field lists from
     * @return new resolver
     */
    public static MetadataRoleResolver fromConfiguration(Configuration config) {
        return new MetadataRoleResolver(config::getMetadataRoleFields, config::isMetadataRoleOverridden,
                ViewerResourceBundle::getDefaultLocale);
    }

    /**
     * Checks whether the field list of the given role is overridden in the configuration.
     *
     * @param role role to check
     * @return true if overridden; false otherwise
     */
    public boolean isOverridden(MetadataRole role) {
        return overridden.test(role);
    }

    /**
     * Checks whether the given value may be used as output.
     *
     * @param value value to check
     * @return false if the value is null, blank or the access-restricted placeholder; true otherwise
     * @should reject blank and access restricted values
     */
    public static boolean isValidValue(String value) {
        return StringUtils.isNotBlank(value) && !StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED.equals(value);
    }

    /**
     * Returns the values of the given role for the element.
     *
     * @param element element to read the fields from
     * @param role role to resolve
     * @param locale current language
     * @return values of the first field with a valid value (all fields for creator, deduplicated); empty list if none
     * @should return first filled field only
     * @should collect and deduplicate creators
     * @should skip access restricted and blank values
     * @should prefer current language variant
     * @should fall back to default language variant not german
     * @should prefer plain field over default language variant
     */
    public List<String> getValues(StructElementStub element, MetadataRole role, Locale locale) {
        Set<String> result = new LinkedHashSet<>();
        for (String field : fields.apply(role)) {
            List<String> values = resolveField(element, field, locale).values();
            if (values.isEmpty()) {
                continue;
            }
            result.addAll(values);
            if (role != MetadataRole.CREATOR) {
                break;
            }
        }
        return new ArrayList<>(result);
    }

    /**
     * Returns the first value of the given role for the element.
     *
     * @param element element to read the fields from
     * @param role role to resolve
     * @param locale current language
     * @return first resolved value, if any
     * @should return first value of winning field
     */
    public Optional<String> getFirstValue(StructElementStub element, MetadataRole role, Locale locale) {
        return getValues(element, role, locale).stream().findFirst();
    }

    /**
     * Returns the first value of the given role that satisfies a condition.
     *
     * @param element element to read the fields from
     * @param role role to resolve
     * @param locale current language
     * @param accept condition a value has to meet
     * @return first valid value over the role's fields in list order that satisfies the condition, if any
     * @should skip values rejected by predicate
     * @should skip restricted values with predicate
     */
    public Optional<String> getFirstValue(StructElementStub element, MetadataRole role, Locale locale, Predicate<String> accept) {
        for (String field : fields.apply(role)) {
            Optional<String> match = resolveField(element, field, locale).values().stream().filter(accept).findFirst();
            if (match.isPresent()) {
                return match;
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the name of the field that supplies the first value of the given role.
     *
     * @param element element to read the fields from
     * @param role role to resolve
     * @param locale current language
     * @return field name including a possible language suffix, if any
     * @should return language suffixed name
     * @should return empty when no field has a valid value
     */
    public Optional<String> getWinningField(StructElementStub element, MetadataRole role, Locale locale) {
        for (String field : fields.apply(role)) {
            ResolvedField resolved = resolveField(element, field, locale);
            if (!resolved.values().isEmpty()) {
                return Optional.of(resolved.name());
            }
        }
        return Optional.empty();
    }

    /**
     * Looks up the variants of a field in the order current language, plain field, default language. The element's field map is read
     * directly because StructElementStub#getMetadataValue(String) falls back to the German variant.
     */
    private ResolvedField resolveField(StructElementStub element, String field, Locale locale) {
        List<String> candidates = new ArrayList<>(3);
        if (locale != null) {
            candidates.add(field + LANG_INFIX + locale.getLanguage().toUpperCase(Locale.ROOT));
        }
        candidates.add(field);
        Locale def = defaultLocale.get();
        if (def != null) {
            candidates.add(field + LANG_INFIX + def.getLanguage().toUpperCase(Locale.ROOT));
        }
        for (String candidate : candidates) {
            List<String> raw = element.getMetadataFields().get(candidate);
            if (raw == null) {
                continue;
            }
            List<String> valid = raw.stream().filter(MetadataRoleResolver::isValidValue).toList();
            if (!valid.isEmpty()) {
                return new ResolvedField(candidate, valid);
            }
        }
        return new ResolvedField(field, List.of());
    }

    private record ResolvedField(String name, List<String> values) {
    }
}
