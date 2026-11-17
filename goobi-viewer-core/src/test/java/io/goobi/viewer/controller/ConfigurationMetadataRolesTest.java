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
package io.goobi.viewer.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.model.seo.MetadataRole;

class ConfigurationMetadataRolesTest {

    private Configuration config;

    @BeforeEach
    void setUp() {
        config = new Configuration(new File("src/test/resources/config_viewer_metadata_roles.test.xml").getAbsolutePath());
    }

    /**
     * @see Configuration#getMetadataRoleFields(MetadataRole)
     * @verifies return override replacing defaults
     */
    @Test
    void getMetadataRoleFields_shouldReturnOverrideReplacingDefaults() {
        assertEquals(List.of("MD_SCOPE", "MD_INFORMATION"), config.getMetadataRoleFields(MetadataRole.DESCRIPTION));
        assertTrue(config.isMetadataRoleOverridden(MetadataRole.DESCRIPTION));
    }

    /**
     * @see Configuration#getMetadataRoleFields(MetadataRole)
     * @verifies return defaults if not overridden
     */
    @Test
    void getMetadataRoleFields_shouldReturnDefaultsIfNotOverridden() {
        assertEquals(List.of("MD_CREATOR", "MD_AUTHOR"), config.getMetadataRoleFields(MetadataRole.CREATOR));
        assertFalse(config.isMetadataRoleOverridden(MetadataRole.CREATOR));
    }

    /**
     * @see Configuration#getMetadataRoleFields(MetadataRole)
     * @verifies ignore unknown role and empty list
     */
    @Test
    void getMetadataRoleFields_shouldIgnoreUnknownRoleAndEmptyList() {
        assertEquals(MetadataRole.DATE.getDefaultFields(), config.getMetadataRoleFields(MetadataRole.DATE));
        assertFalse(config.isMetadataRoleOverridden(MetadataRole.DATE));
        assertEquals(MetadataRole.TITLE.getDefaultFields(), config.getMetadataRoleFields(MetadataRole.TITLE));
    }

    /**
     * @see Configuration#getMetadataRoleFields(MetadataRole)
     * @verifies reflect override value
     */
    @Test
    void getMetadataRoleFields_shouldReflectOverrideValue() {
        assertEquals(List.of("MD_SCOPE", "MD_INFORMATION"), config.getMetadataRoleFields(MetadataRole.DESCRIPTION));
        config.overrideValue("metadataRoles.role(0).field(0)", "MD_OTHER");
        assertEquals("MD_OTHER", config.getMetadataRoleFields(MetadataRole.DESCRIPTION).get(0));
    }

    /**
     * @see Configuration#getMetadataRoleFields(MetadataRole)
     * @verifies accept catalogue roles
     */
    @Test
    void getMetadataRoleFields_shouldAcceptCatalogueRoles() {
        assertEquals(List.of("MD_PUBLISHER"), config.getMetadataRoleFields(MetadataRole.PUBLISHER));
        assertTrue(config.isMetadataRoleOverridden(MetadataRole.PUBLISHER));
    }

    /**
     * @see Configuration#isMetadataRoleOverridden(MetadataRole)
     * @verifies return false for empty role element
     */
    @Test
    void isMetadataRoleOverridden_shouldReturnFalseForEmptyRoleElement() {
        assertFalse(config.isMetadataRoleOverridden(MetadataRole.DATE));
    }
}
