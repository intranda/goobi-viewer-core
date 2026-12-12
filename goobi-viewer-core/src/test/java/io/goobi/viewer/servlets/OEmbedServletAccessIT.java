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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletResponse;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the oEmbed servlet embeds only records the request may list and answers other records like unknown ones.
 */
@ResourceLock("DataManager")
class OEmbedServletAccessIT extends AbstractDatabaseAndSolrEnabledTest {

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, ISSUE_1902_01_02));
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

    private static MockHttpServletResponse embed(String pi) throws DAOException, ServletException, IOException {
        HttpServletRequest request = AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL);
        Mockito.when(request.getParameterMap()).thenReturn(Map.of("url", new String[] { "/viewer/image/" + pi + "/1/" }));
        MockHttpServletResponse response = new MockHttpServletResponse();
        new OEmbedServlet().doGet(request, response);
        return response;
    }

    /**
     * @see OEmbedServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies reject inaccessible record
     */
    @Test
    void doGet_shouldRejectInaccessibleRecord() throws Exception {
        MockHttpServletResponse open = embed(OPEN);
        assertEquals(HttpServletResponse.SC_OK, open.getStatus());
        assertTrue(open.getContentAsString().contains("\"title\""), open.getContentAsString());

        MockHttpServletResponse response = embed(ISSUE_1902_01_02);
        String content = response.getContentAsString();
        assertNotEquals(HttpServletResponse.SC_OK, response.getStatus(), content);
        assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus(), content);
        assertFalse(content.contains("\"title\""), content);
    }
}
