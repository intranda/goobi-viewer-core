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
package io.goobi.viewer.api.rest.v1.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.reflect.FieldUtils;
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
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

class IndexResourceTest extends AbstractTest {

    private static final String REGION = "[\"-180 -90\" TO \"180 90\"]";

    private SolrSearchIndex previousIndex;
    private SolrSearchIndex searchIndex;
    private IndexResource resource;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        IDAO dao = Mockito.mock(IDAO.class);
        Mockito.when(dao.getAllLicenseTypesHydrated()).thenReturn(List.of(new LicenseType("restricted")));
        DataManager.getInstance().injectDao(dao);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        previousIndex = DataManager.getInstance().getSearchIndex();
        searchIndex = Mockito.mock(SolrSearchIndex.class);
        DataManager.getInstance().injectSearchIndex(searchIndex);

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRemoteAddr()).thenReturn("8.8.8.8");
        resource = new IndexResource();
        FieldUtils.writeField(resource, "servletRequest", request, true);
        FieldUtils.writeField(resource, "servletResponse", Mockito.mock(HttpServletResponse.class), true);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    /**
     * @see IndexResource#getHeatmap(String, String, String, String, Integer)
     * @verifies rebuild every aggregation join with the access condition
     */
    @Test
    void getHeatmap_shouldRebuildEveryAggregationJoinWithTheAccessCondition() throws Exception {
        String condition = IndexAccess.anonymous().accessFilterQuery();
        assertTrue(StringUtils.isNotBlank(condition));
        String prefix = IndexAccess.AGGREGATION_QUERY_PREFIX;
        List<String> queries = List.of(prefix + "+DC:foo", " " + prefix + "+DC:foo", "+DC:foo " + prefix + "+DC:bar");
        for (String query : queries) {
            Mockito.reset(searchIndex);

            resource.getHeatmap("WKT_COORDS", REGION, query, "", 1);

            ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
            Mockito.verify(searchIndex)
                    .getHeatMap(ArgumentMatchers.eq("WKT_COORDS"), ArgumentMatchers.eq(REGION), queryCaptor.capture(),
                            ArgumentMatchers.<List<String>> any(), ArgumentMatchers.eq(1));
            String sent = queryCaptor.getValue();
            assertTrue(sent.startsWith(IndexAccess.AGGREGATION_QUERY_PREFIX), sent);
            assertEquals(1, StringUtils.countMatches(sent, IndexAccess.AGGREGATION_QUERY_PREFIX), sent);
            assertTrue(sent.contains(condition), sent);
        }
    }
}
