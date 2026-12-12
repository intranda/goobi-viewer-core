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
package io.goobi.viewer.connector.sru;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.input.SAXBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.connector.AbstractConnectorDatabaseIT;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Checks that SRU answers queries with Solr local parameters, nested query fields or their escaped forms with a query syntax diagnostic,
 * and still answers ordinary queries.
 */
class SruServletQueryInputIT extends AbstractConnectorDatabaseIT {

    private static final String QUERY_SYNTAX_DIAGNOSTIC = "info:srw/diagnostic/1/10";

    @BeforeAll
    static void assertRecordsPresent() throws IndexUnreachableException, PresentationException {
        IndexTestRecords.assertAllPresent(IndexTestRecords.ANONYMOUS_WORKS);
    }

    private static Element searchRetrieve(String query) throws Exception {
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
        HttpServletRequest request = AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL);
        Map<String, String> parameters =
                Map.of("version", "1.2", "operation", "searchRetrieve", "query", query, "recordSchema", "oai_dc", "maximumRecords", "50");
        for (Map.Entry<String, String> entry : parameters.entrySet()) {
            Mockito.when(request.getParameter(entry.getKey())).thenReturn(entry.getValue());
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        Mockito.when(response.getOutputStream()).thenReturn(new ServletOutputStream() {

            @Override
            public void write(int b) throws IOException {
                out.write(b);
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setWriteListener(WriteListener writeListener) {
                // synchronous writing only
            }
        });

        new SruServlet().doGet(request, response);
        Document doc = new SAXBuilder().build(new ByteArrayInputStream(out.toByteArray()));
        return doc.getRootElement();
    }

    private static String diagnosticUri(Element root) {
        Element diagnostic = root.getChild("diagnostic", SruServlet.SRU_NAMESPACE);
        return diagnostic == null ? null : diagnostic.getChildText("uri", SruServlet.DIAG_NAMESPACE);
    }

    /**
     * @see SruServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies answer queries with local parameters or nested query fields with a query syntax diagnostic
     */
    @Test
    void doGet_shouldAnswerQueriesWithLocalParametersOrNestedQueryFieldsWithAQuerySyntaxDiagnostic() throws Exception {
        for (String query : List.of("_query_:\"{!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"",
                "_quer\\y_:\"{\\!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE\"",
                "{\\!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE",
                "dc.subject=" + IndexTestRecords.COLLECTION + " OR \\u005fquery_:\"x\"")) {
            Element root = searchRetrieve(query);
            assertEquals(QUERY_SYNTAX_DIAGNOSTIC, diagnosticUri(root), query);
            assertNull(root.getChild("numberOfRecords", SruServlet.SRU_NAMESPACE), query);
        }
    }

    /**
     * @see SruServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies answer queries with macros with a query syntax diagnostic
     */
    @Test
    void doGet_shouldAnswerQueriesWithMacrosWithAQuerySyntaxDiagnostic() throws Exception {
        for (String term : List.of("Siegel", "Quatschwortxyz")) {
            for (String query : List.of("{${x}!join from=PI_TOPSTRUCT to=PI_TOPSTRUCT}MD_TITLE:" + term,
                    "{$\\{x}!join from=PI_TOPSTRUCT to=PI_TOPSTRUCT}MD_TITLE:" + term, "dc.title=${q} " + term)) {
                Element root = searchRetrieve(query);
                assertEquals(QUERY_SYNTAX_DIAGNOSTIC, diagnosticUri(root), query);
                assertNull(root.getChild("numberOfRecords", SruServlet.SRU_NAMESPACE), query);
            }
        }
    }

    /**
     * @see SruServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies answer ordinary queries
     */
    @Test
    void doGet_shouldAnswerOrdinaryQueries() throws Exception {
        Element root = searchRetrieve("dc.subject=" + IndexTestRecords.COLLECTION);
        assertNull(diagnosticUri(root));
        assertNotEquals("0", root.getChildText("numberOfRecords", SruServlet.SRU_NAMESPACE));
    }
}
