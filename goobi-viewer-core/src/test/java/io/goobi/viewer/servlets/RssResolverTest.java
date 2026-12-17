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
package io.goobi.viewer.servlets;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.access.QueryInput;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

class RssResolverTest extends AbstractTest {

    private SolrSearchIndex previousIndex;
    private SolrSearchIndex searchIndex;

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
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
        DataManager.getInstance().getLicenseTypeCache().invalidate();
        DataManager.getInstance().injectDao(null);
    }

    private static TestUtils.RecordedResponse get(Map<String, String[]> parameters) throws Exception {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getParameterMap()).thenReturn(parameters);
        TestUtils.RecordedResponse response = TestUtils.recordHttpServletResponse();
        new RssResolver().doGet(request, response.getResponse());
        return response;
    }

    /**
     * @see RssResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies reject local parameters in query and filter query
     */
    @Test
    void doGet_shouldRejectLocalParametersInQueryAndFilterQuery() throws Exception {
        TestUtils.RecordedResponse response = get(Map.of("q", new String[] { "{!join from=PI_TOPSTRUCT to=PI}DC:a" }));
        assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
        assertEquals(QueryInput.MESSAGE, response.getErrorMessage());

        response = get(Map.of("q", new String[] { "DC:a" }, "filterQuery", new String[] { "_query_:\"{!join from=DOCTYPE to=DOCTYPE}x\"" }));
        assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
        assertEquals(QueryInput.MESSAGE, response.getErrorMessage());

        Mockito.verifyNoInteractions(searchIndex);
    }

    /**
     * @see RssResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies answer queries the index access rejects with 400
     */
    @Test
    void doGet_shouldAnswerQueriesTheIndexAccessRejectsWith400() throws Exception {
        // A regular expression passes the check of the servlet, but the index access does not send it
        TestUtils.RecordedResponse response = get(Map.of("q", new String[] { "MD_TITLE:/a/" }));
        assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
        assertEquals(QueryInput.MESSAGE, response.getErrorMessage());
    }
}
