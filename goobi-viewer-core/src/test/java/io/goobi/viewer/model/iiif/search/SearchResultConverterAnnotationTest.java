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
package io.goobi.viewer.model.iiif.search;

import java.util.List;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.intranda.api.annotation.oa.OpenAnnotation;
import de.intranda.api.iiif.search.SearchHit;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Tests for {@link SearchResultConverter#convertAnnotationToHit(List, SolrDocument)}. Needs no Solr.
 */
class SearchResultConverterAnnotationTest {

    private static final String ANNOTATION_ID = "https://example.org/api/v1/annotations/annotation/u-1/";

    private SolrDocument annotationDoc(String text) {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.DOCTYPE, "ANNOTATION");
        doc.setField(SolrConstants.PI_TOPSTRUCT, "12345");
        doc.setField(SolrConstants.ORDER, 1);
        doc.setField(SolrConstants.ANNOTATION_TEXT, text);
        doc.setField(SolrConstants.ANNOTATION_JSON, "{\"id\":\"" + ANNOTATION_ID + "\",\"type\":\"Annotation\",\"motivation\":\"describing\","
                + "\"target\":{\"type\":\"SpecificResource\",\"selector\":{\"type\":\"FragmentSelector\",\"value\":\"xywh=1,2,3,4\"},"
                + "\"source\":\"https://example.org/api/v1/records/12345/pages/1/canvas/\"}}");
        return doc;
    }

    /**
     * @see SearchResultConverter#convertAnnotationToHit(List, SolrDocument)
     * @verifies use annotation json id
     */
    @Test
    void convertAnnotationToHit_shouldUseAnnotationJsonId() {
        SearchResultConverter converter = new SearchResultConverter(new ApiUrls(), "12345", 1);

        SearchHit hit = converter.convertAnnotationToHit(List.of("in"),
                annotationDoc("A bird in the hand is worth\ntwo in the bush."));

        OpenAnnotation anno = (OpenAnnotation) hit.getAnnotations().get(0);
        Assertions.assertTrue(anno.getId().toString().contains("u-1"), anno.getId().toString());
        Assertions.assertNotNull(anno.getTarget());
        Assertions.assertEquals("in", hit.getMatch());
        Assertions.assertFalse(hit.getSelectors().isEmpty());
    }

    /**
     * @see SearchResultConverter#convertAnnotationToHit(List, SolrDocument)
     * @verifies return empty hit for broken json
     */
    @Test
    void convertAnnotationToHit_shouldReturnEmptyHitForBrokenJson() {
        SearchResultConverter converter = new SearchResultConverter(new ApiUrls(), "12345", 1);
        SolrDocument doc = annotationDoc("hello");
        doc.setField(SolrConstants.ANNOTATION_JSON, "{not json");

        SearchHit hit = converter.convertAnnotationToHit(List.of("hello"), doc);

        Assertions.assertTrue(hit.getAnnotations() == null || hit.getAnnotations().isEmpty());
    }
}
