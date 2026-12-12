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
package io.goobi.viewer.model.maps;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.model.search.Search;
import io.goobi.viewer.model.search.SearchFacets;
import io.goobi.viewer.solr.access.ServerQuerySignature;

class SearchResultFeatureSetTest extends AbstractTest {

    /**
     * @see SearchResultFeatureSet#getFacetQuerySignature()
     * @verifies sign the filter query that the map endpoints receive
     */
    @Test
    void getFacetQuerySignature_shouldSignTheFilterQueryThatTheMapEndpointsReceive() {
        SearchFacets facets = Mockito.mock(SearchFacets.class);
        Mockito.when(facets.generateFacetFilterQueries(true))
                .thenAnswer(invocation -> new ArrayList<>(List.of("DC:a/b", "*:* -_query_:\"{!join from=PI_TOPSTRUCT to=PI}(DC:c+d)\"")));
        SearchBean searchBean = Mockito.mock(SearchBean.class);
        Mockito.when(searchBean.getCurrentSearch()).thenReturn(new Search());
        Mockito.when(searchBean.getFacets()).thenReturn(facets);
        Mockito.when(searchBean.getEffectiveFilterQuery()).thenReturn("");
        SearchResultFeatureSet featureSet = Mockito.spy(new SearchResultFeatureSet());
        Mockito.doReturn(searchBean).when(featureSet).getSearchBean();

        String received = URLDecoder.decode(featureSet.getFacetQueryEncoded(), StandardCharsets.UTF_8);
        String signature = featureSet.getFacetQuerySignature();

        assertTrue(ServerQuerySignature.isValid(received, signature), received);
        assertFalse(ServerQuerySignature.isValid(received + " OR *:*", signature));
    }
}
