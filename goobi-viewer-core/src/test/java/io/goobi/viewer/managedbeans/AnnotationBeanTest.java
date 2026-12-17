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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;

/**
 * Tests for {@link AnnotationBean}. Annotations come from a mocked {@link SolrAnnotationLister}.
 *
 * @author florian
 */
class AnnotationBeanTest extends AbstractTest {

    private AnnotationBean bean;
    private SolrAnnotationLister<CrowdsourcingAnnotation> lister;

    @SuppressWarnings("unchecked")
    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        lister = mock(SolrAnnotationLister.class);
        bean = new AnnotationBean();
        bean.setLister(lister);
        bean.init();
    }

    private static List<CrowdsourcingAnnotation> annotations(int count) {
        return IntStream.range(0, count).mapToObj(i -> {
            CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
            anno.setAnnotationId("a" + i);
            return anno;
        }).toList();
    }

    /**
     * @verifies get all configured annotations
     * @see AnnotationBean#getLazyModelAnnotations
     */
    @Test
    void getLazyModelAnnotations_shouldGetAllConfiguredAnnotations() {
        when(lister.getAnnotations(anyInt(), anyInt(), any(), anyBoolean(), argThat(f -> !f.containsKey("generatorId") && !f.containsKey("targetPI")),
                any())).thenReturn(annotations(5));
        List<CrowdsourcingAnnotation> firstPageAnnotations = bean.getLazyModelAnnotations().getPaginatorList();
        Assertions.assertEquals(5, firstPageAnnotations.size());
        // annotation ids are UUIDs, so the default order is the creation date (newest first)
        verify(lister).getAnnotations(eq(0), anyInt(), eq("dateCreated"), eq(true), any(), Mockito.isNull());
    }

    /**
     * @verifies get all annotations of campaign
     * @see AnnotationBean#getLazyModelAnnotations
     */
    @Test
    void getLazyModelAnnotations_shouldGetAllAnnotationsOfCampaign() {
        when(lister.getAnnotations(anyInt(), anyInt(), any(), anyBoolean(), argThat(f -> "1".equals(f.get("generatorId"))), any()))
                .thenReturn(annotations(3));
        bean.setOwnerCampaignId("1");
        List<CrowdsourcingAnnotation> firstPageAnnotations = bean.getLazyModelAnnotations().getPaginatorList();
        Assertions.assertEquals(3, firstPageAnnotations.size());
    }

    /**
     * @verifies get all annotations of record
     * @see AnnotationBean#getLazyModelAnnotations
     */
    @Test
    void getLazyModelAnnotations_shouldGetAllAnnotationsOfRecord() {
        when(lister.getAnnotations(anyInt(), anyInt(), any(), anyBoolean(), argThat(f -> "PI_2".equals(f.get("targetPI"))), any()))
                .thenReturn(annotations(2));
        bean.setTargetRecordPI("PI_2");
        List<CrowdsourcingAnnotation> firstPageAnnotations = bean.getLazyModelAnnotations().getPaginatorList();
        Assertions.assertEquals(2, firstPageAnnotations.size());
    }

    /**
     * @see AnnotationBean#getLazyModelAnnotations
     * @verifies count via lister
     */
    @Test
    void getLazyModelAnnotations_shouldCountViaLister() {
        when(lister.getAnnotationCount(argThat(f -> "1".equals(f.get("generatorId"))), Mockito.isNull(), Mockito.isNull())).thenReturn(7L);
        bean.setOwnerCampaignId("1");
        Assertions.assertEquals(7L, bean.getLazyModelAnnotations().getSizeOfDataList());
    }

    /**
     * @see AnnotationBean#getAnnotationById(String)
     * @verifies find annotation of current page by annotation id
     */
    @Test
    void getAnnotationById_shouldFindAnnotationOfCurrentPageByAnnotationId() {
        when(lister.getAnnotations(anyInt(), anyInt(), any(), anyBoolean(), any(), any())).thenReturn(annotations(3));
        bean.getLazyModelAnnotations().getPaginatorList();
        Assertions.assertEquals("a1", bean.getAnnotationById("a1").map(CrowdsourcingAnnotation::getAnnotationId).orElse(null));
        Assertions.assertTrue(bean.getAnnotationById("unknown").isEmpty());
        // the export selection is keyed by annotation id
        bean.getExportSelection().setSelectAll(true);
        Assertions.assertEquals(Set.of("a0", "a1", "a2"), Set.copyOf(bean.getExportSelection().getAllSelected()));
    }

    /**
     * @see AnnotationBean#deleteAnnotationAction(CrowdsourcingAnnotation)
     * @verifies delete via deleter
     */
    @Test
    void deleteAnnotationAction_shouldDeleteViaDeleter() throws Exception {
        AnnotationDeleter deleter = mock(AnnotationDeleter.class);
        when(deleter.delete(any())).thenReturn(true);
        bean.setDeleter(deleter);
        CrowdsourcingBean crowdsourcingBean = mock(CrowdsourcingBean.class);
        @SuppressWarnings("unchecked")
        TableDataProvider<Campaign> campaigns = mock(TableDataProvider.class);
        when(crowdsourcingBean.getLazyModelCampaigns()).thenReturn(campaigns);
        bean.crowdsourcingBean = crowdsourcingBean;
        CrowdsourcingAnnotation anno = annotations(1).get(0);

        bean.deleteAnnotationAction(anno);

        verify(deleter).delete(anno);
    }
}
