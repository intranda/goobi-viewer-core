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
import java.util.Map;

/**
 * Maps a record's docstruct type to a schema.org type.
 */
public final class SchemaOrgTypeMapper {

    private static final Map<String, SchemaOrgType> TYPES = Map.ofEntries(
            Map.entry("monograph", SchemaOrgType.BOOK),
            Map.entry("volume", SchemaOrgType.BOOK),
            Map.entry("manuscript", SchemaOrgType.MANUSCRIPT),
            Map.entry("periodical", SchemaOrgType.PERIODICAL),
            Map.entry("newspaper", SchemaOrgType.PERIODICAL),
            Map.entry("journal", SchemaOrgType.PERIODICAL),
            Map.entry("periodicalvolume", SchemaOrgType.PUBLICATION_VOLUME),
            Map.entry("newspapervolume", SchemaOrgType.PUBLICATION_VOLUME),
            Map.entry("issue", SchemaOrgType.PUBLICATION_ISSUE),
            Map.entry("periodicalissue", SchemaOrgType.PUBLICATION_ISSUE),
            Map.entry("newspaperissue", SchemaOrgType.PUBLICATION_ISSUE),
            Map.entry("article", SchemaOrgType.SCHOLARLY_ARTICLE),
            Map.entry("map", SchemaOrgType.MAP),
            Map.entry("picture", SchemaOrgType.VISUAL_ARTWORK),
            Map.entry("photograph", SchemaOrgType.VISUAL_ARTWORK),
            Map.entry("photo", SchemaOrgType.VISUAL_ARTWORK),
            Map.entry("postcard", SchemaOrgType.VISUAL_ARTWORK),
            Map.entry("graphic", SchemaOrgType.VISUAL_ARTWORK),
            Map.entry("painting", SchemaOrgType.VISUAL_ARTWORK),
            Map.entry("illustration", SchemaOrgType.VISUAL_ARTWORK),
            Map.entry("poster", SchemaOrgType.VISUAL_ARTWORK));

    private SchemaOrgTypeMapper() {
    }

    /**
     * Maps a docstruct type to a schema.org type.
     *
     * @param docStructType docstruct type of the record
     * @param hasEadNodeId whether the record carries an EAD node ID
     * @return the mapped type; archive component for unmapped types with an EAD node ID; creative work otherwise
     * @should normalize periodical volume spellings
     * @should prefer docstruct over archive link
     * @should return archive component for unmapped type with ead
     * @should return creative work for unmapped type without ead
     * @should map additional docstruct names
     */
    public static SchemaOrgType map(String docStructType, boolean hasEadNodeId) {
        if (docStructType != null) {
            String normalized = docStructType.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
            SchemaOrgType type = TYPES.get(normalized);
            if (type != null) {
                return type;
            }
        }
        return hasEadNodeId ? SchemaOrgType.ARCHIVE_COMPONENT : SchemaOrgType.CREATIVE_WORK;
    }
}
