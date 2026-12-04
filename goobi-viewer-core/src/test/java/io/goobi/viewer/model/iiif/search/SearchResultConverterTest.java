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

import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_ANNOTATION;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_COMMENT;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.common.SolrDocument;
import org.jdom2.JDOMException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.intranda.api.annotation.oa.TextQuoteSelector;
import de.intranda.api.iiif.search.SearchHit;
import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.model.alto.AltoHtmlBuilder.AnnotationStyle;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.iiif.search.model.AnnotationResultList;
import io.goobi.viewer.model.iiif.search.model.LayoutTagAnnotation;
import io.goobi.viewer.model.iiif.search.parser.AbstractSearchParser;
import io.goobi.viewer.solr.SolrConstants;

/**
 * @author florian
 *
 */
class SearchResultConverterTest extends AbstractSolrEnabledTest {

    String text = "A bird in the hand is worth\ntwo in the bush.";
    SearchResultConverter converter;
    String pi = "12345";
    String logId = "LOG_0000";
    int pageNo = 1;
    String restUrl;

    Path altoFile = Paths.get("src/test/resources/data/sample_alto.xml");

    /** ALTO with a printed block (gr_printed) and handwritten blocks tagged with various Grimm labels. */
    private static final Path LAYOUT_TAG_ALTO = Paths.get("src/test/resources/data/alto_layouttags.xml");
    private static final Map<String, AnnotationStyle> ANNOTATION_STYLES = Map.of(
            "gr_jacob_grimm", new AnnotationStyle(null, "Jacob"),
            "gr_jacob_oder_wilhelm_grimm", new AnnotationStyle(null, "Jacob or Wilhelm"));

    ApiUrls urls = new ApiUrls();

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        restUrl = DataManager.getInstance().getConfiguration().getRestApiUrl();
        converter = new SearchResultConverter(urls, pi, pageNo);

    }

    /**
     * Test method for
     * {@link io.goobi.viewer.model.iiif.search.SearchResultConverter#convertCommentToHit(java.lang.String, java.lang.String, io.goobi.viewer.model.annotation.comments.Comment)}.
     * @verifies return non null result
     */
    @Test
    void convertCommentToHit_shouldReturnNonNullResult() {
        Comment comment = new Comment(pi, pageNo, null, text, null, null);
        comment.setAnnotationId("c1");

        String query = "in";
        String queryRegex = AbstractSearchParser.getQueryRegex(query);

        SearchHit hit = converter.convertCommentToHit(queryRegex, pi, comment);

        String url = urls.path(ANNOTATIONS, ANNOTATIONS_COMMENT).params(comment.getAnnotationId()).query("format", "oa").toString();

        Assertions.assertNotNull(hit);
        Assertions.assertEquals(url, hit.getAnnotations().get(0).getId().toString());
        Assertions.assertEquals("in", hit.getMatch());
        TextQuoteSelector selector1 = (TextQuoteSelector) hit.getSelectors().get(0);
        TextQuoteSelector selector2 = (TextQuoteSelector) hit.getSelectors().get(1);
        Assertions.assertEquals("A bird ", selector1.getPrefix());
        Assertions.assertEquals(" the hand is worth\ntwo in the bush.", selector1.getSuffix());
        Assertions.assertEquals("A bird in the hand is worth\ntwo ", selector2.getPrefix());
        Assertions.assertEquals(" the bush.", selector2.getSuffix());
    }

    /**
     * Test method for
     * {@link io.goobi.viewer.model.iiif.search.SearchResultConverter#convertUGCToHit(java.lang.String, org.apache.solr.common.SolrDocument)}.
     * @verifies return non null result
     */
    @Test
    void convertUGCToHit_shouldReturnNonNullResult() {
        SolrDocument ugc = new SolrDocument();
        ugc.setField(SolrConstants.UGCTERMS, text);
        ugc.setField(SolrConstants.UGCTYPE, "ADDRESS");
        ugc.setField(SolrConstants.PI_TOPSTRUCT, pi);
        ugc.setField(SolrConstants.ORDER, pageNo);
        ugc.setField(SolrConstants.IDDOC, 123456789);
        String query = "in";
        String queryRegex = AbstractSearchParser.getQueryRegex(query);
        SearchHit hit = converter.convertUGCToHit(queryRegex, ugc);
        String url = urls.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION).params(123456789).build();
        Assertions.assertNotNull(hit);
        Assertions.assertEquals(url, hit.getAnnotations().get(0).getId().toString());
        Assertions.assertEquals("in", hit.getMatch());
        TextQuoteSelector selector1 = (TextQuoteSelector) hit.getSelectors().get(0);
        TextQuoteSelector selector2 = (TextQuoteSelector) hit.getSelectors().get(1);
        Assertions.assertEquals("A bird ", selector1.getPrefix());
        Assertions.assertEquals(" the hand is worth\ntwo in the bush.", selector1.getSuffix());
        Assertions.assertEquals("A bird in the hand is worth\ntwo ", selector2.getPrefix());
        Assertions.assertEquals(" the bush.", selector2.getSuffix());
    }

    /**
     * Test method for
     * {@link io.goobi.viewer.model.iiif.search.SearchResultConverter#convertMetadataToHit(java.lang.String, java.lang.String, org.apache.solr.common.SolrDocument)}.
     * @verifies return non null result
     */
    @Test
    void convertMetadataToHit_shouldReturnNonNullResult() {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.TITLE, text);
        doc.setField(SolrConstants.PI_TOPSTRUCT, pi);
        doc.setField(SolrConstants.LOGID, logId);
        doc.setField(SolrConstants.PI, pi);
        doc.setField(SolrConstants.THUMBPAGENO, pageNo);
        doc.setField(SolrConstants.IDDOC, 123456789);

        String query = "in";
        String queryRegex = AbstractSearchParser.getQueryRegex(query);
        SearchHit hit = converter.convertMetadataToHit(queryRegex, SolrConstants.TITLE, doc);

        String annoUrl = urls.path(ApiUrls.ANNOTATIONS, ApiUrls.ANNOTATIONS_METADATA).params(pi, logId, "MD_TITLE").query("format", "oa").build();

        Assertions.assertNotNull(hit);
        Assertions.assertEquals(annoUrl, hit.getAnnotations().get(0).getId().toString());
        Assertions.assertEquals("in", hit.getMatch());
        TextQuoteSelector selector1 = (TextQuoteSelector) hit.getSelectors().get(0);
        TextQuoteSelector selector2 = (TextQuoteSelector) hit.getSelectors().get(1);
        Assertions.assertEquals("A bird ", selector1.getPrefix());
        Assertions.assertEquals(" the hand is worth\ntwo in the bush.", selector1.getSuffix());
        Assertions.assertEquals("A bird in the hand is worth\ntwo ", selector2.getPrefix());
        Assertions.assertEquals(" the bush.", selector2.getSuffix());
    }

    /**
     * Test method for
     * {@link io.goobi.viewer.model.iiif.search.SearchResultConverter#getAnnotationsFromAlto(de.intranda.digiverso.ocr.alto.model.structureclasses.logical.AltoDocument, java.lang.String)}.
     * 
     * @throws JDOMException
     * @throws IOException
     * @verifies return non null result
     */
    @Test
    void getAnnotationsFromAlto_shouldReturnNonNullResult() throws IOException, JDOMException {
        String query = "Hollywood";
        String queryRegex = AbstractSearchParser.getQueryRegex(query);

        Assertions.assertNotNull(converter, "Converter is null");
        Assertions.assertNotNull(altoFile, "Alto file is null");
        Assertions.assertTrue(StringUtils.isNotBlank(queryRegex), "Query regex is Blank");

        AnnotationResultList results = converter.getAnnotationsFromAlto(altoFile, queryRegex);
        Assertions.assertEquals(9, results.getHits().size());

        SearchHit hit1 = results.getHits().get(0);
        Assertions.assertEquals("Hollywood!", hit1.getMatch());
        String url = urls.path(ApiUrls.ANNOTATIONS, ApiUrls.ANNOTATIONS_ALTO).params(pi, pageNo, "Word_14").query("format", "oa").build();
        Assertions.assertEquals(url, hit1.getAnnotations().get(0).getId().toString());

    }

    /**
     * @see SearchResultConverter#getAnnotationsFromAlto(Path, String, boolean)
     * @verifies only return hits within annotation blocks if annotations only
     */
    @Test
    void getAnnotationsFromAlto_shouldOnlyReturnHitsWithinAnnotationBlocksIfAnnotationsOnly() throws Exception {
        converter.setAnnotationStyles(ANNOTATION_STYLES);
        // "Adelung" is in block b-3 (gr_jacob_oder_wilhelm_grimm), "1590" in block b-6 (gr_jacob_grimm)
        AnnotationResultList adelung = converter.getAnnotationsFromAlto(LAYOUT_TAG_ALTO, AbstractSearchParser.getQueryRegex("Adelung"), true);
        Assertions.assertEquals(1, adelung.getHits().size());
        Assertions.assertEquals("Adelung", adelung.getHits().get(0).getMatch());

        AnnotationResultList year = converter.getAnnotationsFromAlto(LAYOUT_TAG_ALTO, AbstractSearchParser.getQueryRegex("1590"), true);
        Assertions.assertEquals(1, year.getHits().size());
    }

    /**
     * @see SearchResultConverter#getAnnotationsFromAlto(Path, String, boolean)
     * @verifies return no hits for text outside annotation blocks if annotations only
     */
    @Test
    void getAnnotationsFromAlto_shouldReturnNoHitsForTextOutsideAnnotationBlocksIfAnnotationsOnly() throws Exception {
        converter.setAnnotationStyles(ANNOTATION_STYLES);
        // "die" only occurs in the printed block b-1
        String printedRegex = AbstractSearchParser.getQueryRegex("die");
        Assertions.assertFalse(converter.getAnnotationsFromAlto(LAYOUT_TAG_ALTO, printedRegex).getHits().isEmpty());
        Assertions.assertTrue(converter.getAnnotationsFromAlto(LAYOUT_TAG_ALTO, printedRegex, true).getHits().isEmpty());

        // "Otnit" occurs in the printed block b-1 ("Otnit:") and in block b-2, whose label gr_wilhelm_grimm is not a configured annotation tag
        String untaggedRegex = AbstractSearchParser.getQueryRegex("Otnit");
        Assertions.assertEquals(2, converter.getAnnotationsFromAlto(LAYOUT_TAG_ALTO, untaggedRegex).getHits().size());
        Assertions.assertTrue(converter.getAnnotationsFromAlto(LAYOUT_TAG_ALTO, untaggedRegex, true).getHits().isEmpty());
    }

    /**
     * @see SearchResultConverter#getAnnotationsFromAlto(Path, String, boolean)
     * @verifies tag hits within annotation blocks with label and style class
     */
    @Test
    void getAnnotationsFromAlto_shouldTagHitsWithinAnnotationBlocksWithLabelAndStyleClass() throws Exception {
        converter.setAnnotationStyles(Map.of("gr_jacob_grimm", new AnnotationStyle("alto-tag-color-1", "Jacob")));
        // "1590" is in block b-6 (gr_jacob_grimm); the unrestricted search must still mark it as an annotation hit
        AnnotationResultList results = converter.getAnnotationsFromAlto(LAYOUT_TAG_ALTO, AbstractSearchParser.getQueryRegex("1590"), false);
        Assertions.assertEquals(1, results.getAnnotations().size());
        LayoutTagAnnotation anno = Assertions.assertInstanceOf(LayoutTagAnnotation.class, results.getAnnotations().get(0));
        Assertions.assertEquals("gr_jacob_grimm", anno.getLayoutTag());
        Assertions.assertEquals("alto-tag-color-1", anno.getStyleClass());

        // The extension properties are part of the serialized annotation, next to the regular ones
        String json = new ObjectMapper().writeValueAsString(results.getAnnotations());
        Assertions.assertTrue(json.contains("\"layoutTag\":\"gr_jacob_grimm\""), json);
        Assertions.assertTrue(json.contains("\"styleClass\":\"alto-tag-color-1\""), json);
        Assertions.assertTrue(json.contains("\"on\":"), json);
    }

    /**
     * @see SearchResultConverter#getAnnotationsFromAlto(Path, String, boolean)
     * @verifies not tag hits in printed text
     */
    @Test
    void getAnnotationsFromAlto_shouldNotTagHitsInPrintedText() throws Exception {
        converter.setAnnotationStyles(ANNOTATION_STYLES);
        // "die" only occurs in the printed block b-1
        AnnotationResultList results = converter.getAnnotationsFromAlto(LAYOUT_TAG_ALTO, AbstractSearchParser.getQueryRegex("die"), false);
        Assertions.assertFalse(results.getAnnotations().isEmpty());
        results.getAnnotations().forEach(a -> Assertions.assertFalse(a instanceof LayoutTagAnnotation, a.getId().toString()));
        Assertions.assertFalse(new ObjectMapper().writeValueAsString(results.getAnnotations()).contains("layoutTag"));
    }

    /**
     * Test method for
     * {@link io.goobi.viewer.model.iiif.search.SearchResultConverter#getAnnotationsFromFulltext(java.lang.String, java.lang.String, java.lang.Integer, java.lang.String, long, int, int)}.
     * @verifies return 1 for given input
     * @see SearchResultConverter#getAnnotationsFromFulltext(String, String, Integer, String, long, int, int)
     */
    @Test
    void getAnnotationsFromFulltext_shouldReturn1ForGivenInput() {
        String query = "in";
        String queryRegex = AbstractSearchParser.getQueryRegex(query);

        AnnotationResultList results = converter.getAnnotationsFromFulltext(text, pi, pageNo, queryRegex, 0, 0, 1000);
        Assertions.assertEquals(1, results.getHits().size());
        Assertions.assertEquals(2, results.getHits().get(0).getSelectors().size());
    }

}
