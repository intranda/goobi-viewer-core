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

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.intranda.api.annotation.wa.index.AnnotationIndexFields;

/**
 * Decides whether an annotation counts as published in the search index. Uses the same rule as the index document builder of the iiif-api-model:
 * a missing or blank status means PUBLISHED.
 */
final class StoredAnnotationStatus {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private StoredAnnotationStatus() {
    }

    /**
     * @param status status of a WebAnnotation; may be null
     * @return true if the status is missing, blank or PUBLISHED (case-insensitive)
     * @should treat missing and blank status as published
     * @should recognize published case insensitively
     * @should return false for other status
     */
    static boolean isPublished(String status) {
        return StringUtils.isBlank(status) || AnnotationIndexFields.STATUS_PUBLISHED.equalsIgnoreCase(status.trim());
    }

    /**
     * @param json stored WebAnnotation JSON
     * @return true if the stored annotation is published; also true if the JSON cannot be read, so that callers err on the side of updating the
     *         index
     * @should read status from json
     * @should return true for unreadable json
     */
    static boolean isPublishedJson(String json) {
        try {
            JsonNode status = MAPPER.readTree(json).get("status");
            return isPublished(status != null && status.isTextual() ? status.asText() : null);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            // IllegalArgumentException: json is null
            return true;
        }
    }
}
