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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.TestUtils.RecordedResponse;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the oEmbed servlet for an open record, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class OEmbedServletCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    @BeforeEach
    void startAsAnonymousExternal() {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    /**
     * @see OEmbedServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies embed open record
     */
    @Test
    void doGet_shouldEmbedOpenRecord() throws Exception {
        HttpServletRequest request = AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL);
        Mockito.when(request.getParameterMap()).thenReturn(Map.of("url", new String[] { "/viewer/image/" + OPEN + "/1/" }));
        RecordedResponse response = TestUtils.recordHttpServletResponse();
        new OEmbedServlet().doGet(request, response.getResponse());
        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        JSONObject json = new JSONObject(response.getContentAsString());
        assertTrue(json.getString("title").length() > 0, response.getContentAsString());
    }
}
