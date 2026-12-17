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
package io.goobi.viewer.model.security;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.MockedSearchIndex;
import io.goobi.viewer.api.rest.resourcebuilders.NERBuilder;
import io.goobi.viewer.api.rest.v1.annotations.AnnotationResource;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;

/**
 * Page lookups by PI_TOPSTRUCT and ORDER must be restricted to PAGE documents, because ANNOTATION documents carry ORDER as well. Needs no
 * Solr: the search index is a mock.
 */
class PageQueryDoctypeTest extends AbstractTest {

    private static final String DOCTYPE_PAGE = "+" + SolrConstants.DOCTYPE + ":" + SolrConstants.DocType.PAGE.name();

    private MockedSearchIndex index;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        index = MockedSearchIndex.install();
        // The access condition of requests is computed from the licence types; an empty list needs no database
        DataManager.getInstance().injectDao(mock(IDAO.class));
        DataManager.getInstance().getLicenseTypeCache().invalidate();
    }

    @AfterEach
    void tearDown() {
        index.restore();
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    /**
     * @see AccessConditionUtils#getPageQuery(String, int)
     * @verifies restrict to page documents
     */
    @Test
    void getPageQuery_shouldRestrictToPageDocuments() {
        String query = AccessConditionUtils.getPageQuery("PPN1", 3);
        Assertions.assertTrue(query.contains("+PI_TOPSTRUCT:PPN1"), query);
        Assertions.assertTrue(query.contains("+ORDER:3"), query);
        Assertions.assertTrue(query.contains(DOCTYPE_PAGE), query);
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndPageOrder(String, Integer, String, jakarta.servlet.http.HttpServletRequest)
     * @verifies restrict page lookup to page documents
     */
    @Test
    void checkAccessPermissionByIdentifierAndPageOrder_shouldRestrictPageLookupToPageDocuments() throws Exception {
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        when(index.getMock().search(query.capture(), eq(1), isNull(), anyList(), anyList())).thenReturn(new SolrDocumentList());

        Assertions.assertFalse(AccessConditionUtils.checkAccessPermissionByIdentifierAndPageOrder("PPN1", 3, IPrivilegeHolder.PRIV_VIEW_IMAGES, null)
                .isGranted());

        Assertions.assertTrue(query.getValue().contains(DOCTYPE_PAGE), query.getValue());
        Assertions.assertTrue(query.getValue().contains("+ORDER:3"), query.getValue());
    }

    /**
     * @see AnnotationResource#getAltoAnnotation(String, Integer, String, String)
     * @verifies restrict page lookup to page documents
     */
    @Test
    void getAltoAnnotation_shouldRestrictPageLookupToPageDocuments() throws Exception {
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        when(index.getMock().search(query.capture(), eq(1), isNull(), anyList(), anyList())).thenReturn(new SolrDocumentList());

        AnnotationResource resource = new AnnotationResource();
        Assertions.assertThrows(Exception.class, () -> resource.getAltoAnnotation("PPN1", 3, "line_1", null));

        Assertions.assertTrue(query.getValue().contains(DOCTYPE_PAGE), query.getValue());
        Assertions.assertTrue(query.getValue().contains("+ORDER:3"), query.getValue());
    }

    /**
     * @see NERBuilder#getNERTags(String, String, Integer, Integer, int, jakarta.servlet.http.HttpServletRequest)
     * @verifies restrict page range to page documents
     */
    @Test
    void getNERTags_shouldRestrictPageRangeToPageDocuments() throws Exception {
        // The record must be listable before its pages are looked up
        when(index.getMock().getHitCount(anyString(), anyList())).thenReturn(1L);
        when(index.getMock().search(anyString(), anyList(), anyList())).thenReturn(new SolrDocumentList());
        NERBuilder builder = new NERBuilder();
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);

        builder.getNERTags("PPN1", null, 2, 5, 1, null);
        builder.getNERTags("PPN1", null, 2, null, 1, null);
        builder.getNERTags("PPN1", null, null, 5, 1, null);
        builder.getNERTags("PPN1", null, null, null, 1, null);

        verify(index.getMock(), org.mockito.Mockito.times(4)).search(query.capture(), anyList(), anyList());
        for (String q : query.getAllValues()) {
            Assertions.assertTrue(q.contains("DOCTYPE:PAGE"), q);
        }
    }
}
