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

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;

import java.util.List;
import java.util.Map;

import org.apache.solr.common.params.ExpandParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.MockedSearchIndex;
import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;

/**
 * Checks the expand query for child hits of {@code /index/query}. Needs no Solr: the search index is a mock.
 */
class IndexResourceChildHitsTest extends AbstractTest {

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
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies apply annotation status filter to expand query
     */
    @Test
    @SuppressWarnings("unchecked")
    void getRecordsForQuery_shouldApplyAnnotationStatusFilterToExpandQuery() throws Exception {
        ArgumentCaptor<Map<String, String>> params = ArgumentCaptor.forClass(Map.class);
        // Stop after the search call; only the parameters handed to Solr are of interest here
        when(index.getMock().search(anyString(), anyInt(), anyInt(), anyList(), anyList(), anyList(), any(), params.capture()))
                .thenThrow(new PresentationException("stop"));

        RecordsRequestParameters request = new RecordsRequestParameters();
        request.setQuery("ISWORK:true DOCTYPE:ANNOTATION");
        request.setIncludeChildHits(true);
        request.setResultFields(List.of("PI_TOPSTRUCT", "ANNOTATION_JSON"));
        request.setFacetFields(List.of());

        IndexResource resource = new IndexResource();
        Assertions.assertThrows(IllegalRequestException.class, () -> resource.getRecordsForQuery(request));

        String expandQuery = params.getValue().get(ExpandParams.EXPAND_Q);
        Assertions.assertNotNull(expandQuery);
        Assertions.assertTrue(expandQuery.contains("+(ISWORK:true DOCTYPE:ANNOTATION)" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX), expandQuery);
        Assertions.assertFalse(expandQuery.startsWith(SearchHelper.AGGREGATION_QUERY_PREFIX), expandQuery);
    }
}
