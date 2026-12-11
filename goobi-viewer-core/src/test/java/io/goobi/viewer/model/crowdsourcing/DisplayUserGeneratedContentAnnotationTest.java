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
package io.goobi.viewer.model.crowdsourcing;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.MockedSearchIndex;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Tests for ANNOTATION labels that need no Solr index.
 */
class DisplayUserGeneratedContentAnnotationTest extends AbstractTest {

    private MockedSearchIndex index;

    @BeforeEach
    void installIndex() {
        index = MockedSearchIndex.install();
    }

    @AfterEach
    void restoreIndex() {
        index.restore();
    }

    /**
     * @verifies use annotation text
     * @see DisplayUserGeneratedContent#generateUgcLabel(StructElement)
     */
    @Test
    void generateUgcLabel_shouldUseAnnotationText() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "ANNOTATION_PI1_a1");
        doc.setField(SolrConstants.DOCTYPE, SolrConstants.DocType.ANNOTATION.name());
        doc.setField(SolrConstants.ANNOTATION_TEXT, "A <b>comment</b>");
        doc.setField("MD_TEXT", "wrong");
        doc.setField(SolrConstants.LABEL, "wrong label");
        Assertions.assertEquals("A comment", DisplayUserGeneratedContent.generateUgcLabel(new StructElement("1", doc)));
    }

    /**
     * @see DisplayUserGeneratedContent#generateUgcLabel(StructElement)
     * @verifies use plain text of html annotation text
     */
    @Test
    void generateUgcLabel_shouldUsePlainTextOfHtmlAnnotationText() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "205");
        doc.setField(SolrConstants.DOCTYPE, SolrConstants.DocType.ANNOTATION.name());
        doc.setField(SolrConstants.ANNOTATION_TEXT,
                "<p>Hallo <b>Welt</b><script>alert(1)</script><img src=x onerror=alert(2)> &amp; mehr</p>");
        doc.setField(SolrConstants.LABEL, "Fallback Label");

        Assertions.assertEquals("Hallo Welt & mehr", DisplayUserGeneratedContent.generateUgcLabel(new StructElement("205", doc)));

        doc.setField(SolrConstants.ANNOTATION_TEXT, "<p> </p>");
        Assertions.assertEquals("Fallback Label", DisplayUserGeneratedContent.generateUgcLabel(new StructElement("205", doc)));
    }

    /**
     * @verifies fall back to label if annotation has no text
     * @see DisplayUserGeneratedContent#generateUgcLabel(StructElement)
     */
    @Test
    void generateUgcLabel_shouldFallBackToLabelIfAnnotationHasNoText() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.DOCTYPE, SolrConstants.DocType.ANNOTATION.name());
        doc.setField(SolrConstants.LABEL, "label");
        Assertions.assertEquals("label", DisplayUserGeneratedContent.generateUgcLabel(new StructElement("1", doc)));
    }
}
