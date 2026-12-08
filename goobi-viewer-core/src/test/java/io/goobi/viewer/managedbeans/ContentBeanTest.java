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
package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.intranda.api.annotation.wa.Dataset;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.crowdsourcing.DisplayUserGeneratedContent;
import io.goobi.viewer.model.crowdsourcing.DisplayUserGeneratedContent.ContentType;
import jakarta.servlet.http.HttpServletRequest;

/**
 * @author florian
 *
 */
class ContentBeanTest extends AbstractDatabaseEnabledTest {

    private static final String PI = "PI_1";

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @throws java.lang.Exception
     */
    @Override
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /** Record without crowdsourcing module UGC documents in the test index, so only the (mocked) annotations are displayed. */
    private static final String PI_WITHOUT_UGC = "PI_WITHOUT_UGC";

    @SuppressWarnings("unchecked")
    private static SolrAnnotationLister<CrowdsourcingAnnotation> listerMock() {
        return mock(SolrAnnotationLister.class);
    }

    private static CrowdsourcingAnnotation annotation(String pi, String id, PublicationStatus status) {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setAnnotationId(id);
        anno.setTargetPI(pi);
        anno.setTargetPageOrder(1);
        anno.setBody("{\"type\":\"TextualBody\",\"value\":\"text " + id + "\"}");
        anno.setPublicationStatus(status);
        return anno;
    }

    /**
     * @verifies load all annotations
     * @see ContentBean#getUserGeneratedContentsForDisplay
     */
    @Test
    void getUserGeneratedContentsForDisplay_shouldLoadAllAnnotations() throws PresentationException, IndexUnreachableException, DAOException {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getAnnotationsForWork(PI))
                .thenReturn(List.of(annotation(PI, "a1", PublicationStatus.PUBLISHED), annotation(PI, "a2", PublicationStatus.PUBLISHED)));
        ContentBean bean = new ContentBean();
        bean.setCampaignAnnotationLister(lister);
        List<DisplayUserGeneratedContent> ugcList = bean.getUserGeneratedContentsForDisplay(PI);
        assertEquals(2, ugcList.size());
    }

    /**
     * @verifies include module and external annotations
     * @see ContentBean#loadUserGeneratedContentsForDisplay(String, HttpServletRequest)
     */
    @Test
    void getUserGeneratedContentsForDisplay_shouldIncludeModuleAndExternalAnnotations() throws Exception {
        Dataset dataset = new Dataset(URI.create("https://example.org/body/1"));
        dataset.setContentType("PERSON");
        dataset.setData("MD_LASTNAME", "Doe");
        dataset.setData("MD_FIRSTNAME", "John");
        CrowdsourcingAnnotation module = annotation(PI_WITHOUT_UGC, "m1", PublicationStatus.PUBLISHED);
        module.setBody(new ObjectMapper().valueToTree(dataset).toString());
        // external annotation: text body, no generator
        CrowdsourcingAnnotation external = annotation(PI_WITHOUT_UGC, "e1", PublicationStatus.PUBLISHED);
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getAnnotationsForWork(PI_WITHOUT_UGC)).thenReturn(List.of(module, external));
        ContentBean bean = new ContentBean();
        bean.setCampaignAnnotationLister(lister);

        bean.loadUserGeneratedContentsForDisplay(PI_WITHOUT_UGC, null);

        List<DisplayUserGeneratedContent> ugcList = bean.getUserGeneratedContentsForDisplay(PI_WITHOUT_UGC);
        assertEquals(List.of("m1", "e1"), ugcList.stream().map(DisplayUserGeneratedContent::getId).toList());
        assertEquals(List.of(ContentType.PERSON, ContentType.COMMENT), ugcList.stream().map(DisplayUserGeneratedContent::getType).toList());
    }

    /**
     * @verifies deny module annotation with restricted index access condition
     * @see ContentBean#isAccessible(DisplayUserGeneratedContent, HttpServletRequest)
     */
    @Test
    void isAccessible_shouldDenyModuleAnnotationWithRestrictedIndexAccessCondition() {
        DisplayUserGeneratedContent content = new DisplayUserGeneratedContent();
        content.setPi(PI_WITHOUT_UGC);
        content.setId("m1");
        // access condition taken over from the index document of the page
        content.setAccessCondition("restricted_by_page");
        HttpServletRequest request = mock(HttpServletRequest.class);

        assertFalse(ContentBean.isAccessible(content, request));
    }

    /**
     * @verifies return unmodifiable list
     * @see ContentBean#getUserGeneratedContentsForDisplay
     */
    @Test
    void getUserGeneratedContentsForDisplay_shouldReturnUnmodifiableList() throws PresentationException, IndexUnreachableException, DAOException {
        ContentBean bean = new ContentBean();
        List<DisplayUserGeneratedContent> ugcList = bean.getUserGeneratedContentsForDisplay(PI);
        assertThrows(UnsupportedOperationException.class, () -> ugcList.add(null));
    }

    /**
     * @see ContentBean#loadUserGeneratedContentsForDisplay(String, jakarta.servlet.http.HttpServletRequest)
     * @verifies not show unpublished
     */
    @Test
    void loadUserGeneratedContentsForDisplay_shouldNotShowUnpublished() throws Exception {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        CrowdsourcingAnnotation pub = annotation(PI_WITHOUT_UGC, "a1", PublicationStatus.PUBLISHED);
        CrowdsourcingAnnotation review = annotation(PI_WITHOUT_UGC, "a2", PublicationStatus.REVIEW);
        // the unrestricted lister would also return the annotation in review
        when(lister.getAnnotationsForWork(PI_WITHOUT_UGC)).thenReturn(List.of(pub, review));
        when(published.getAnnotationsForWork(PI_WITHOUT_UGC)).thenReturn(List.of(pub));
        ContentBean bean = new ContentBean();
        bean.setCampaignAnnotationLister(lister);

        bean.loadUserGeneratedContentsForDisplay(PI_WITHOUT_UGC, null);

        List<DisplayUserGeneratedContent> ugcList = bean.getUserGeneratedContentsForDisplay(PI_WITHOUT_UGC);
        assertEquals(List.of("a1"), ugcList.stream().map(DisplayUserGeneratedContent::getId).toList());
    }

    /**
     * @see ContentBean#cleanUpValue(String)
     * @verifies remove script tags
     */
    @Test
    void cleanUpValue_shouldRemoveScriptTags() {
        ContentBean bean = new ContentBean();
        String result = bean.cleanUpValue("hello<script>alert(1)</script>world");
        assertFalse(result.toLowerCase().contains("<script"));
        assertTrue(result.contains("hello"));
        assertTrue(result.contains("world"));
    }

    /**
     * @see ContentBean#cleanUpValue(String)
     * @verifies remove img onerror attribute
     */
    @Test
    void cleanUpValue_shouldRemoveImgOnerrorAttribute() {
        ContentBean bean = new ContentBean();
        String result = bean.cleanUpValue("<img src=\"x\" onerror=\"alert(1)\">");
        assertFalse(result.toLowerCase().contains("onerror"));
    }

}
