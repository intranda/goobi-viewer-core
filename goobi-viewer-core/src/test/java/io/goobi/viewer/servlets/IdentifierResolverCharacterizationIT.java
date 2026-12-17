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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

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
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the identifier resolver for open and inaccessible records, the PPN resolver for open records and the METS resolver,
 * using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class IdentifierResolverCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    /** Config folder with the shipped METS_filter.xsl; the default test config folder has none. */
    private static final String CONFIG_FOLDER_WITH_STYLESHEET = "src/test/resources/xsl/";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, ISSUE_1902_01_02));
    }

    @BeforeEach
    void startAsAnonymousExternal() {
        use(AccessScenario.ANONYMOUS_EXTERNAL);
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    private static void use(AccessScenario scenario) {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(scenario);
    }

    private static HttpServletRequest request(AccessScenario scenario, Map<String, String> parameters) throws DAOException {
        HttpServletRequest request = AccessScenarios.request(scenario);
        Map<String, String[]> parameterMap = new HashMap<>();
        for (Map.Entry<String, String> parameter : parameters.entrySet()) {
            parameterMap.put(parameter.getKey(), new String[] { parameter.getValue() });
            Mockito.when(request.getParameter(parameter.getKey())).thenReturn(parameter.getValue());
        }
        Mockito.when(request.getParameterMap()).thenReturn(parameterMap);
        Mockito.when(request.getScheme()).thenReturn("http");
        Mockito.when(request.getServerName()).thenReturn("localhost");
        Mockito.when(request.getServerPort()).thenReturn(8080);
        Mockito.when(request.getContextPath()).thenReturn("/viewer");
        Mockito.when(request.getRequestDispatcher(Mockito.anyString())).thenReturn(Mockito.mock(RequestDispatcher.class));
        return request;
    }

    private static RecordedResponse resolveIdentifier(AccessScenario scenario, Map<String, String> parameters)
            throws ServletException, IOException, DAOException {
        RecordedResponse response = TestUtils.recordHttpServletResponse();
        new IdentifierResolver().doGet(request(scenario, parameters), response.getResponse());
        return response;
    }

    private static RecordedResponse resolvePpn(AccessScenario scenario, String pi) throws ServletException, IOException, DAOException {
        RecordedResponse response = TestUtils.recordHttpServletResponse();
        new PpnResolver().doGet(request(scenario, Map.of("id", pi)), response.getResponse());
        return response;
    }

    /**
     * @see IdentifierResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies redirect to open record
     */
    @Test
    void doGet_shouldRedirectToOpenRecord() throws Exception {
        RecordedResponse response = resolveIdentifier(AccessScenario.ANONYMOUS_EXTERNAL,
                Map.of("field", SolrConstants.PI, "identifier", OPEN));
        assertEquals(HttpServletResponse.SC_FOUND, response.getStatus());
        String location = response.getHeader("Location");
        assertNotNull(location);
        assertTrue(location.contains(OPEN), location);
    }

    /**
     * @see IdentifierResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies resolve docstruct field pair
     */
    @Test
    void doGet_shouldResolveDocstructFieldPair() throws Exception {
        RecordedResponse response = resolveIdentifier(AccessScenario.ANONYMOUS_EXTERNAL,
                Map.of("field", SolrConstants.PI, "identifier", OPEN, "field2", SolrConstants.DOCSTRCT, "value2", "monograph"));
        assertEquals(HttpServletResponse.SC_FOUND, response.getStatus());
        assertTrue(response.getHeader("Location").contains(OPEN), response.getHeader("Location"));

        RecordedResponse mismatch = resolveIdentifier(AccessScenario.ANONYMOUS_EXTERNAL,
                Map.of("field", SolrConstants.PI, "identifier", OPEN, "field2", SolrConstants.DOCSTRCT, "value2", "newspaper"));
        assertNull(mismatch.getHeader("Location"));
    }

    /**
     * @see IdentifierResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies not redirect to inaccessible record
     */
    @Test
    void doGet_shouldNotRedirectToInaccessibleRecord() throws Exception {
        RecordedResponse control = resolveIdentifier(AccessScenario.ANONYMOUS_EXTERNAL,
                Map.of("field", SolrConstants.PI, "identifier", OPEN));
        assertEquals(HttpServletResponse.SC_FOUND, control.getStatus());

        RecordedResponse response = resolveIdentifier(AccessScenario.ANONYMOUS_EXTERNAL,
                Map.of("field", SolrConstants.PI, "identifier", ISSUE_1902_01_02));
        assertNull(response.getHeader("Location"));
        assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus());
    }

    /**
     * @see PpnResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies resolve ppn
     */
    @Test
    void doGet_shouldResolvePpn() throws Exception {
        RecordedResponse response = resolvePpn(AccessScenario.ANONYMOUS_EXTERNAL, OPEN);
        assertEquals(HttpServletResponse.SC_FOUND, response.getStatus());
        assertTrue(response.getHeader("Location").contains(OPEN), response.getHeader("Location"));
    }

    /**
     * @see MetsResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return HTTP 200 with valid METS XML when requested by PI
     */
    @Test
    void doGet_shouldReturnMetsForOpenRecord() throws Exception {
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", CONFIG_FOLDER_WITH_STYLESHEET);
        RecordedResponse response = TestUtils.recordHttpServletResponse();
        new MetsResolver().doGet(request(AccessScenario.ANONYMOUS_EXTERNAL, Map.of("id", OPEN)), response.getResponse());
        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertTrue(response.getContentAsString().contains("mets"), response.getContentAsString());
    }

    /**
     * @see MetsResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies deny inaccessible mets
     */
    @Test
    void doGet_shouldDenyInaccessibleMets() throws Exception {
        RecordedResponse response = TestUtils.recordHttpServletResponse();
        new MetsResolver().doGet(request(AccessScenario.ANONYMOUS_EXTERNAL, Map.of("id", ISSUE_1902_01_02)), response.getResponse());
        assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus());
        assertEquals("No matching document could be found.", response.getErrorMessage());
    }
}
