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

import org.junit.jupiter.api.Test;

class SchemaOrgTypeMapperTest {

    /**
     * @see SchemaOrgTypeMapper#map(String, boolean)
     * @verifies normalize periodical volume spellings
     */
    @Test
    void map_shouldNormalizePeriodicalVolumeSpellings() {
        assertEquals(SchemaOrgType.PUBLICATION_VOLUME, SchemaOrgTypeMapper.map("PeriodicalVolume", false));
        assertEquals(SchemaOrgType.PUBLICATION_VOLUME, SchemaOrgTypeMapper.map("periodical_volume", false));
        assertEquals(SchemaOrgType.PUBLICATION_VOLUME, SchemaOrgTypeMapper.map("Periodical-Volume", false));
    }

    /**
     * @see SchemaOrgTypeMapper#map(String, boolean)
     * @verifies prefer docstruct over archive link
     */
    @Test
    void map_shouldPreferDocstructOverArchiveLink() {
        assertEquals(SchemaOrgType.BOOK, SchemaOrgTypeMapper.map("Monograph", true));
    }

    /**
     * @see SchemaOrgTypeMapper#map(String, boolean)
     * @verifies return archive component for unmapped type with ead
     */
    @Test
    void map_shouldReturnArchiveComponentForUnmappedTypeWithEad() {
        assertEquals(SchemaOrgType.ARCHIVE_COMPONENT, SchemaOrgTypeMapper.map("File", true));
        assertEquals(SchemaOrgType.ARCHIVE_COMPONENT, SchemaOrgTypeMapper.map(null, true));
    }

    /**
     * @see SchemaOrgTypeMapper#map(String, boolean)
     * @verifies return creative work for unmapped type without ead
     */
    @Test
    void map_shouldReturnCreativeWorkForUnmappedTypeWithoutEad() {
        assertEquals(SchemaOrgType.CREATIVE_WORK, SchemaOrgTypeMapper.map("File", false));
    }

    /**
     * @see SchemaOrgTypeMapper#map(String, boolean)
     * @verifies map additional docstruct names
     */
    @Test
    void map_shouldMapAdditionalDocstructNames() {
        assertEquals(SchemaOrgType.PERIODICAL, SchemaOrgTypeMapper.map("Journal", false));
        assertEquals(SchemaOrgType.PUBLICATION_VOLUME, SchemaOrgTypeMapper.map("NewspaperVolume", false));
        assertEquals(SchemaOrgType.PUBLICATION_ISSUE, SchemaOrgTypeMapper.map("PeriodicalIssue", false));
        assertEquals(SchemaOrgType.VISUAL_ARTWORK, SchemaOrgTypeMapper.map("Photo", false));
        assertEquals(SchemaOrgType.VISUAL_ARTWORK, SchemaOrgTypeMapper.map("Painting", false));
        assertEquals(SchemaOrgType.VISUAL_ARTWORK, SchemaOrgTypeMapper.map("Illustration", false));
        assertEquals(SchemaOrgType.CREATIVE_WORK, SchemaOrgTypeMapper.map("MultiVolumeWork", false));
    }
}
