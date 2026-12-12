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
package io.goobi.viewer.model.maps.features;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.params.ExpandParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.access.IndexAccess;

class DocStructDataProviderTest extends AbstractTest {

    private static final String QUERY = "WKT_COORDS:*";

    private SolrSearchIndex previousIndex;
    private SolrSearchIndex searchIndex;
    private ArgumentCaptor<String> queryCaptor;
    private ArgumentCaptor<Map<String, String>> paramsCaptor;

    @Override
    @BeforeEach
    @SuppressWarnings("unchecked")
    public void setUp() throws Exception {
        super.setUp();
        IDAO dao = Mockito.mock(IDAO.class);
        Mockito.when(dao.getAllLicenseTypesHydrated()).thenReturn(List.of(new LicenseType("restricted")));
        DataManager.getInstance().injectDao(dao);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        previousIndex = DataManager.getInstance().getSearchIndex();
        searchIndex = Mockito.mock(SolrSearchIndex.class);
        DataManager.getInstance().injectSearchIndex(searchIndex);
        QueryResponse response = Mockito.mock(QueryResponse.class);
        Mockito.when(response.getResults()).thenReturn(new SolrDocumentList());
        queryCaptor = ArgumentCaptor.forClass(String.class);
        paramsCaptor = ArgumentCaptor.forClass(Map.class);
        Mockito.when(searchIndex.search(queryCaptor.capture(), ArgumentMatchers.anyInt(), ArgumentMatchers.anyInt(), ArgumentMatchers.any(),
                ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), paramsCaptor.capture())).thenReturn(response);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    /**
     * @see DocStructDataProvider#getResults(String, List, int)
     * @verifies put access condition inside join
     */
    @Test
    void getResults_shouldPutAccessConditionInsideJoin() throws Exception {
        new DocStructDataProvider(IndexAccess.anonymous(), List.of()).getResults(QUERY, List.of(), 10);

        String query = queryCaptor.getValue();
        assertTrue(query.startsWith(IndexAccess.AGGREGATION_QUERY_PREFIX), query);
        assertTrue(query.contains(IndexAccess.anonymous().accessFilterQuery()), query);
    }

    /**
     * @see DocStructDataProvider#getResults(String, List, int)
     * @verifies filter expanded children by access condition
     */
    @Test
    void getResults_shouldFilterExpandedChildrenByAccessCondition() throws Exception {
        new DocStructDataProvider(IndexAccess.anonymous(), List.of()).getResults(QUERY, List.of(), 10);

        assertEquals(IndexAccess.anonymous().accessFilterQuery().trim(), paramsCaptor.getValue().get(ExpandParams.EXPAND_FQ));
    }
}
