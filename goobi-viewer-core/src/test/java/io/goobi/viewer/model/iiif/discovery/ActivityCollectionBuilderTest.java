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
package io.goobi.viewer.model.iiif.discovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocumentList;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.solr.access.IndexAccess;

class ActivityCollectionBuilderTest extends AbstractTest {

    /**
     * @see ActivityCollectionBuilder#getPageURI(int)
     * @verifies keep braces parentheses and plus signs of the filter
     */
    @Test
    void getPageURI_shouldKeepBracesParenthesesAndPlusSignsOfTheFilter() {
        String filter = "DC:\\{x\\} AND (PI:a\\+b OR DC:\"c d\")";
        ActivityCollectionBuilder builder = new ActivityCollectionBuilder(new ApiUrls("http://localhost/api/v1"), null, 10);
        builder.setFilterQuery(filter);

        URI uri = builder.getPageURI(0);

        String query = uri.getRawQuery();
        assertEquals("filter=", query.substring(0, "filter=".length()), query);
        assertEquals(filter, URLDecoder.decode(query.substring("filter=".length()), StandardCharsets.UTF_8));
    }

    /**
     * @see ActivityCollectionBuilder#getDocs(Long, Long)
     * @verifies pass the client filter as uncached filter query
     */
    @Test
    void getDocs_shouldPassTheClientFilterAsUncachedFilterQuery() throws Exception {
        IndexAccess index = mock(IndexAccess.class);
        QueryResponse response = mock(QueryResponse.class);
        when(response.getResults()).thenReturn(new SolrDocumentList());
        when(index.search(anyString(), anyInt(), anyInt(), any(), any(), any(), any(), any())).thenReturn(response);
        ActivityCollectionBuilder builder = new ActivityCollectionBuilder(new ApiUrls("http://localhost/api/v1"), index, 10);
        builder.setFilterQuery("DC:a AND (DOCSTRCT:b)");

        builder.getDocs(null, null);

        verify(index).search(anyString(), eq(0), eq(Integer.MAX_VALUE), any(), any(), any(), eq(List.of("{!cache=false}DC:a AND (DOCSTRCT:b)")),
                any());
    }
}
