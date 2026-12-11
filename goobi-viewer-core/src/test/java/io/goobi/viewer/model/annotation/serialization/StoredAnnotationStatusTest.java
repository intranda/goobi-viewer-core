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
package io.goobi.viewer.model.annotation.serialization;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StoredAnnotationStatusTest {

    /**
     * @verifies treat missing and blank status as published
     */
    @Test
    void isPublished_shouldTreatMissingAndBlankStatusAsPublished() {
        assertTrue(StoredAnnotationStatus.isPublished(null));
        assertTrue(StoredAnnotationStatus.isPublished(""));
        assertTrue(StoredAnnotationStatus.isPublished("  "));
    }

    /**
     * @verifies recognize published case insensitively
     */
    @Test
    void isPublished_shouldRecognizePublishedCaseInsensitively() {
        assertTrue(StoredAnnotationStatus.isPublished("PUBLISHED"));
        assertTrue(StoredAnnotationStatus.isPublished(" published "));
    }

    /**
     * @verifies return false for other status
     */
    @Test
    void isPublished_shouldReturnFalseForOtherStatus() {
        assertFalse(StoredAnnotationStatus.isPublished("REVIEW"));
        assertFalse(StoredAnnotationStatus.isPublished("PRIVATE"));
        assertFalse(StoredAnnotationStatus.isPublished("DELETED"));
    }

    /**
     * @verifies read status from json
     */
    @Test
    void isPublishedJson_shouldReadStatusFromJson() {
        assertTrue(StoredAnnotationStatus.isPublishedJson("{\"id\":\"x\"}"));
        assertTrue(StoredAnnotationStatus.isPublishedJson("{\"status\":\"PUBLISHED\"}"));
        assertFalse(StoredAnnotationStatus.isPublishedJson("{\"status\":\"REVIEW\"}"));
    }

    /**
     * @verifies return true for unreadable json
     */
    @Test
    void isPublishedJson_shouldReturnTrueForUnreadableJson() {
        assertTrue(StoredAnnotationStatus.isPublishedJson("not json"));
        assertTrue(StoredAnnotationStatus.isPublishedJson(""));
    }
}
