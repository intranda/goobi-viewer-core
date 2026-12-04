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

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class MetadataRoleTest {

    /**
     * @see MetadataRole#getDefaultFields()
     * @verifies return fields in spec order
     */
    @Test
    void getDefaultFields_shouldReturnFieldsInSpecOrder() {
        assertEquals(List.of("MD_INFORMATION", "MD_ABSTRACT", "MD_CONTENTDESCRIPTION", "MD_DESCRIPTION", "MD_SCOPECONTENT",
                "MD_RECORDDESCRIPTION"), MetadataRole.DESCRIPTION.getDefaultFields());
        assertEquals(List.of("MD_CREATOR", "MD_AUTHOR"), MetadataRole.CREATOR.getDefaultFields());
        assertEquals(List.of("MD_PI_DOI", "MD_PI_DOI_URL"), MetadataRole.DOI.getDefaultFields());
        assertEquals(List.of("MD_ACCESSLICENSE", "MD_USEANDREPRODUCTIONLICENSE"), MetadataRole.LICENSE.getDefaultFields());
        assertEquals(List.of("MD_PLACEPUBLISH"), MetadataRole.PLACE.getDefaultFields());
    }

    /**
     * @see MetadataRole#getByConfigName(String)
     * @verifies return empty for unknown name
     */
    @Test
    void getByConfigName_shouldReturnEmptyForUnknownName() {
        assertTrue(MetadataRole.getByConfigName("foo").isEmpty());
        assertTrue(MetadataRole.getByConfigName(null).isEmpty());
    }

    /**
     * @see MetadataRole#getByConfigName(String)
     * @verifies return role for known name
     */
    @Test
    void getByConfigName_shouldReturnRoleForKnownName() {
        assertEquals(Optional.of(MetadataRole.DESCRIPTION), MetadataRole.getByConfigName("description"));
        assertEquals(Optional.of(MetadataRole.PUBLISHER), MetadataRole.getByConfigName("publisher"));
        assertEquals(Optional.of(MetadataRole.DOI), MetadataRole.getByConfigName("doi"));
    }

    /**
     * @see MetadataRole#getConfigName()
     * @verifies return lower-case enum name
     */
    @Test
    void getConfigName_shouldReturnLowerCaseEnumName() {
        assertEquals("title", MetadataRole.TITLE.getConfigName());
    }
}
