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

import org.apache.commons.lang3.StringUtils;

/**
 * Semantic role of a record's metadata, resolved to a prioritized list of Solr fields.
 */
public enum MetadataRole {

    TITLE(List.of("MD_TITLE")),
    CREATOR(List.of("MD_CREATOR", "MD_AUTHOR")),
    DATE(List.of("MD_YEARPUBLISH", "MD_DATECREATED")),
    DESCRIPTION(List.of("MD_INFORMATION", "MD_ABSTRACT", "MD_CONTENTDESCRIPTION", "MD_DESCRIPTION", "MD_SCOPECONTENT", "MD_RECORDDESCRIPTION")),
    PUBLISHER(List.of("MD_PUBLISHER")),
    PLACE(List.of("MD_PLACEPUBLISH")),
    LANGUAGE(List.of("MD_LANGUAGE")),
    URN(List.of("URN")),
    DOI(List.of("MD_PI_DOI", "MD_PI_DOI_URL")),
    ISBN(List.of("MD_ISBN")),
    ISSN(List.of("MD_ISSN")),
    VOLUME(List.of("CURRENTNO")),
    LICENSE(List.of("MD_ACCESSLICENSE", "MD_USEANDREPRODUCTIONLICENSE")),
    RIGHTS(List.of("ACCESSCONDITION"));

    private final List<String> defaultFields;

    MetadataRole(List<String> defaultFields) {
        this.defaultFields = defaultFields;
    }

    /**
     * Returns the role name as used in the configuration.
     *
     * @return lower-case role name
     * @should return lower-case enum name
     */
    public String getConfigName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the built-in Solr fields of this role in priority order.
     *
     * @return unmodifiable list of field names
     * @should return fields in spec order
     */
    public List<String> getDefaultFields() {
        return defaultFields;
    }

    /**
     * Looks up a role by its configuration name.
     *
     * @param configName role name as used in the configuration
     * @return the matching role; empty if the name is blank or unknown
     * @should return empty for unknown name
     * @should return role for known name
     */
    public static Optional<MetadataRole> getByConfigName(String configName) {
        if (StringUtils.isBlank(configName)) {
            return Optional.empty();
        }
        for (MetadataRole role : values()) {
            if (role.getConfigName().equals(configName.trim())) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }
}
