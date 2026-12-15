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
package io.goobi.viewer.model.annotation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LegacyAnnotationIdsTest {

    /**
     * Pins the formula: migrated files and redirected URIs depend on it, so it must never change.
     *
     * @see LegacyAnnotationIds#toAnnotationId(String,long)
     * @verifies return name based uuid of table and id
     */
    @Test
    void toAnnotationId_shouldReturnNameBasedUuidOfTableAndId() {
        assertEquals("54a9a401-248f-39bd-a39f-f72951f7d4ff", LegacyAnnotationIds.toAnnotationId("annotations_crowdsourcing", 123));
        assertEquals("54a9a401-248f-39bd-a39f-f72951f7d4ff", LegacyAnnotationIds.toCrowdsourcingAnnotationId(123));
        assertEquals("2eac7074-a937-3603-99c8-2efe7474afaa", LegacyAnnotationIds.toCommentId(123));
    }
}
