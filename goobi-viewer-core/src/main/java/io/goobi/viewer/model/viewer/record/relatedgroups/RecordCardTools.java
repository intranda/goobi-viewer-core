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
package io.goobi.viewer.model.viewer.record.relatedgroups;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.common.SolrDocument;

import io.goobi.viewer.model.viewer.MimeType;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;

/**
 * Shared helpers for building {@link GroupMemberDetail} cards from top-level record documents.
 */
final class RecordCardTools {

    private RecordCardTools() {
    }

    /**
     * Determines whether the record described by the given top-level Solr document has own content that the object view can display
     * (images or other media such as audio, video or 3D objects).
     *
     * <p>Top-level record documents do not carry {@link SolrConstants#FILENAME}; the indexer only copies {@link SolrConstants#MIMETYPE} (and
     * {@link SolrConstants#THUMBNAIL}) from the representative page. The mime type is therefore evaluated the same way search hits do it.
     *
     * @param doc top-level Solr document; should contain {@link SolrConstants#MIMETYPE} and optionally {@link SolrConstants#FILENAME}
     * @param anchorOrGroup true if the record is an anchor or group record (never has own content)
     * @return true if the record has images or media to display; false otherwise
     * @should return false for anchors and groups
     * @should return true if filename present
     * @should return true for image mime type
     * @should return true for audio mime type
     * @should return true for video mime type
     * @should return false for non media mime type
     * @should return false if neither filename nor mime type present
     */
    static boolean hasViewableContent(SolrDocument doc, boolean anchorOrGroup) {
        if (doc == null || anchorOrGroup) {
            return false;
        }
        if (StringUtils.isNotBlank(SolrTools.getSingleFieldStringValue(doc, SolrConstants.FILENAME))) {
            return true;
        }

        return new MimeType(SolrTools.getSingleFieldStringValue(doc, SolrConstants.MIMETYPE)).isMediaType();
    }
}
