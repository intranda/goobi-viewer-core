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
package io.goobi.viewer.api.rest.v1.search;

import static io.goobi.viewer.api.rest.v1.ApiUrls.QUICKFILTERS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.QUICKFILTERS_FACETS;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Checks that the quick filter endpoint answers only for fields of the index.
 */
class QuickFilterFieldInputIT extends AbstractCharacterizationRestTest {

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    private String[] facetValues(String field) {
        // Raw URI, since the client reads braces in query parameters as URI template variables
        URI uri = URI.create(target(urls.path(QUICKFILTERS, QUICKFILTERS_FACETS).build()).getUri().toString() + "?lang=en&field="
                + URLEncoder.encode(field, StandardCharsets.UTF_8));
        try (Response response = client().target(uri).request().accept(MediaType.APPLICATION_JSON).get()) {
            return new String[] { String.valueOf(response.getStatus()), response.readEntity(String.class) };
        }
    }

    /**
     * @see QuickFilterResource#getFacetValues(String, String, String)
     * @verifies reject fields the index does not know
     */
    @Test
    void getFacetValues_shouldRejectFieldsTheIndexDoesNotKnow() {
        for (String field : List.of("MD_NOT_IN_INDEX", "{!ex=x}DC", "DC,PI", "DC PI", "${x}")) {
            String[] answer = facetValues(field);
            assertEquals("400", answer[0], field + ": " + answer[1]);
            assertFalse(answer[1].contains("NOT_IN_INDEX"), answer[1]);
        }
        assertEquals("200", facetValues(SolrConstants.DC)[0]);
        assertEquals("200", facetValues(SolrConstants.DOCSTRCT_TOP)[0]);
    }

    /**
     * @see QuickFilterResource#getFacetValues(String, String, String)
     * @verifies answer index errors with 500 and a fixed message
     */
    @Test
    void getFacetValues_shouldAnswerIndexErrorsWith500AndAFixedMessage() {
        SolrSearchIndex realIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex failingIndex = Mockito.mock(SolrSearchIndex.class, Mockito.withSettings().spiedInstance(realIndex).defaultAnswer(call -> {
            if (call.getMethod().getName().startsWith("searchFacets")) {
                throw new PresentationException("Index failure \"Quatschwortxyz\" " + SolrConstants.ACCESSCONDITION);
            }
            return call.callRealMethod();
        }));
        DataManager.getInstance().injectSearchIndex(failingIndex);
        try {
            String[] answer = facetValues(SolrConstants.DC);
            assertEquals("500", answer[0], answer[1]);
            assertEquals(QuickFilterResource.INDEX_ERROR_MESSAGE, new JSONObject(answer[1]).getString("error"));
            assertFalse(answer[1].contains("Quatschwortxyz"), answer[1]);
            assertFalse(answer[1].contains(SolrConstants.ACCESSCONDITION), answer[1]);
        } finally {
            DataManager.getInstance().injectSearchIndex(realIndex);
        }
    }
}
