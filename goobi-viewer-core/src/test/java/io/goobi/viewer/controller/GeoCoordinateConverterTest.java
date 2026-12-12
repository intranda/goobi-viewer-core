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
package io.goobi.viewer.controller;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.access.IndexAccess;

class GeoCoordinateConverterTest extends AbstractTest {

    private SolrSearchIndex previousIndex;
    private SolrSearchIndex searchIndex;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        previousIndex = DataManager.getInstance().getSearchIndex();
        searchIndex = Mockito.mock(SolrSearchIndex.class);
        DataManager.getInstance().injectSearchIndex(searchIndex);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
    }

    /**
     * @see GeoCoordinateConverter#getFeaturesFromSolrQuery(String, List, List, String, boolean)
     * @verifies reject local parameters other than a leading aggregation join
     */
    @Test
    void getFeaturesFromSolrQuery_shouldRejectLocalParametersOtherThanALeadingAggregationJoin() {
        GeoCoordinateConverter converter = new GeoCoordinateConverter();
        List<String> fields = List.of("WKT_COORDS");
        for (String query : List.of(" {!join from=DOCTYPE to=DOCTYPE}x",
                IndexAccess.AGGREGATION_QUERY_PREFIX + "+DC:a {!join from=DOCTYPE to=DOCTYPE}x",
                "DC:a _query_:\"x\"")) {
            assertThrows(IllegalArgumentException.class,
                    () -> converter.getFeaturesFromSolrQuery(query, Collections.emptyList(), fields, "MD_TITLE", false), query);
        }
        Mockito.verifyNoInteractions(searchIndex);
    }
}
