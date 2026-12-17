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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the identifier resolver treats query syntax in field values as literal text and answers an unknown field name like an
 * unknown identifier.
 */
@ResourceLock("DataManager")
class IdentifierResolverQueryInputIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String ABSENT_PI = "idxtest_nicht_vorhanden";

    /**
     * Resolver input with query syntax in field names or values.
     *
     * @param name readable case name
     * @param template parameters as {@code field|identifier|field1|value1}, with {@code %s} for a record identifier
     */
    record SyntaxCase(String name, String template) {

        Map<String, String> parameters(String pi) {
            String[] parts = String.format(template, pi).split("\\|", 4);
            return Map.of("field", parts[0], "identifier", parts[1], "field1", parts[2], "value1", parts[3]);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY));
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

    static Stream<Arguments> syntaxCases() {
        return Stream.of(
                new SyntaxCase("value ending in an escape character", "PI_TOPSTRUCT|%s|DOCTYPE|* \\"),
                new SyntaxCase("group opened in the field name", "ISWORK|true|(PI|" + OPEN + " OR (PI:%s AND ISWORK:true)) \\"))
                .map(Arguments::of);
    }

    static Stream<Arguments> localParameterCases() {
        return Stream.of(
                new SyntaxCase("unterminated local parameter in a value closed by a join",
                        "PI|" + OPEN + "|ISWORK|true AND {!join from=DOCTYPE to=DOCTYPE v='+PI:%s' x={!join from=PI_TOPSTRUCT to=PI}"))
                .map(Arguments::of);
    }

    private static HttpServletRequest request(Map<String, String> parameters) throws DAOException {
        HttpServletRequest request = AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL);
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

    private static TestUtils.RecordedResponse resolve(Map<String, String> parameters) throws ServletException, IOException, DAOException {
        TestUtils.RecordedResponse response = TestUtils.recordHttpServletResponse();
        new IdentifierResolver().doGet(request(parameters), response.getResponse());
        return response;
    }

    private static String observed(TestUtils.RecordedResponse response) {
        return response.getStatus() + " " + response.getHeader("Location");
    }

    /**
     * Asserts that the answer is the same whichever record the syntax names, and that the syntax is not rejected as a bad request.
     */
    private static void assertLiteral(SyntaxCase syntaxCase) throws Exception {
        assertEquals(HttpServletResponse.SC_FOUND, resolve(Map.of("field", SolrConstants.PI, "identifier", OPEN)).getStatus());

        TestUtils.RecordedResponse existing = resolve(syntaxCase.parameters(IP_ONLY));
        TestUtils.RecordedResponse absent = resolve(syntaxCase.parameters(ABSENT_PI));
        assertEquals(observed(absent), observed(existing), syntaxCase.name());
        assertNotEquals(HttpServletResponse.SC_BAD_REQUEST, existing.getStatus(), syntaxCase.name());
    }

    /**
     * @see IdentifierResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies not evaluate local parameters in resolver fields
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("localParameterCases")
    void doGet_shouldNotEvaluateLocalParametersInResolverFields(SyntaxCase syntaxCase) throws Exception {
        assertLiteral(syntaxCase);
    }

    /**
     * @see IdentifierResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies not evaluate query syntax in resolver fields
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("syntaxCases")
    void doGet_shouldNotEvaluateQuerySyntaxInResolverFields(SyntaxCase syntaxCase) throws Exception {
        assertLiteral(syntaxCase);
        TestUtils.RecordedResponse response = resolve(syntaxCase.parameters(IP_ONLY));
        assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus(), syntaxCase.name());
        assertNull(response.getHeader("Location"), syntaxCase.name());
    }
}
