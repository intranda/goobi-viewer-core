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
package io.goobi.viewer.model.search;

import java.util.Locale;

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
 * Tests for the handling of ANNOTATION documents in {@link SearchHitFactory} that need no Solr index.
 */
class SearchHitFactoryAnnotationTest extends AbstractTest {

    private MockedSearchIndex index;

    @BeforeEach
    void installIndex() {
        index = MockedSearchIndex.install();
    }

    @AfterEach
    void restoreIndex() {
        index.restore();
    }

    private static HitType getHitType(String motivation) throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "ANNOTATION_PI1_a1");
        doc.setField(SolrConstants.DOCTYPE, SolrConstants.DocType.ANNOTATION.name());
        if (motivation != null) {
            doc.setField(SolrConstants.ANNOTATION_MOTIVATION, motivation);
        }
        StructElement se = new StructElement("1", doc);
        return new SearchHitFactory(null, null, null, 0, null, Locale.GERMAN).getHitType(null, se, SolrConstants.DocType.ANNOTATION.name());
    }

    /**
     * @verifies map commenting annotation to comment
     * @see SearchHitFactory#getHitType(HitType, StructElement, String)
     */
    @Test
    void getHitType_shouldMapCommentingAnnotationToComment() throws Exception {
        Assertions.assertEquals(HitType.COMMENT, getHitType("commenting"));
    }

    /**
     * @verifies map other annotation to ugc
     * @see SearchHitFactory#getHitType(HitType, StructElement, String)
     */
    @Test
    void getHitType_shouldMapOtherAnnotationToUgc() throws Exception {
        Assertions.assertEquals(HitType.UGC, getHitType("describing"));
        Assertions.assertEquals(HitType.UGC, getHitType(null));
    }

    /**
     * @verifies keep override type
     * @see SearchHitFactory#getHitType(HitType, StructElement, String)
     */
    @Test
    void getHitType_shouldKeepOverrideTypeForAnnotation() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.ANNOTATION_MOTIVATION, "commenting");
        StructElement se = new StructElement("1", doc);
        Assertions.assertEquals(HitType.ACCESSDENIED, new SearchHitFactory(null, null, null, 0, null, Locale.GERMAN).getHitType(HitType.ACCESSDENIED,
                se, "ANNOTATION"));
    }
}
