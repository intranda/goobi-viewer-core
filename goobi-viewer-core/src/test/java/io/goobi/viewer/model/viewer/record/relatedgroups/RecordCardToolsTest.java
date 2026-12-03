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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.SolrConstants;

class RecordCardToolsTest {

    private static SolrDocument doc(String filename, String mimeType) {
        SolrDocument doc = new SolrDocument();
        if (filename != null) {
            doc.setField(SolrConstants.FILENAME, filename);
        }
        if (mimeType != null) {
            doc.setField(SolrConstants.MIMETYPE, mimeType);
        }
        return doc;
    }

    /**
     * @see RecordCardTools#hasViewableContent(SolrDocument,boolean)
     * @verifies return false for anchors and groups
     */
    @Test
    void hasViewableContent_shouldReturnFalseForAnchorsAndGroups() {
        assertFalse(RecordCardTools.hasViewableContent(doc("0001.tif", "image/tiff"), true));
        assertFalse(RecordCardTools.hasViewableContent(doc(null, "audio/mpeg"), true));
    }

    /**
     * @see RecordCardTools#hasViewableContent(SolrDocument,boolean)
     * @verifies return true if filename present
     */
    @Test
    void hasViewableContent_shouldReturnTrueIfFilenamePresent() {
        assertTrue(RecordCardTools.hasViewableContent(doc("0001.tif", null), false));
    }

    /**
     * @see RecordCardTools#hasViewableContent(SolrDocument,boolean)
     * @verifies return true for image mime type
     */
    @Test
    void hasViewableContent_shouldReturnTrueForImageMimeType() {
        assertTrue(RecordCardTools.hasViewableContent(doc(null, "image/tiff"), false));
    }

    /**
     * @see RecordCardTools#hasViewableContent(SolrDocument,boolean)
     * @verifies return true for audio mime type
     */
    @Test
    void hasViewableContent_shouldReturnTrueForAudioMimeType() {
        assertTrue(RecordCardTools.hasViewableContent(doc(null, "audio/mpeg"), false));
    }

    /**
     * @see RecordCardTools#hasViewableContent(SolrDocument,boolean)
     * @verifies return true for video mime type
     */
    @Test
    void hasViewableContent_shouldReturnTrueForVideoMimeType() {
        assertTrue(RecordCardTools.hasViewableContent(doc(null, "video/mp4"), false));
    }

    /**
     * @see RecordCardTools#hasViewableContent(SolrDocument,boolean)
     * @verifies return false for non media mime type
     */
    @Test
    void hasViewableContent_shouldReturnFalseForNonMediaMimeType() {
        assertFalse(RecordCardTools.hasViewableContent(doc(null, "application/xml"), false));
    }

    /**
     * @see RecordCardTools#hasViewableContent(SolrDocument,boolean)
     * @verifies return false if neither filename nor mime type present
     */
    @Test
    void hasViewableContent_shouldReturnFalseIfNeitherFilenameNorMimeTypePresent() {
        assertFalse(RecordCardTools.hasViewableContent(doc(null, null), false));
        assertFalse(RecordCardTools.hasViewableContent(null, false));
    }
}
