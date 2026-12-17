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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Set;

import org.jdom2.Document;
import org.jdom2.input.SAXBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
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
 * Characterizes which records the SRU interface counts for the different kinds of clients.
 */
@Tag("characterization")
class SruServletCharacterizationIT extends AbstractConnectorDatabaseIT {

    @BeforeAll
    static void assertRecordsPresent() throws IndexUnreachableException, PresentationException {
        IndexTestRecords.assertAllPresent(IndexTestRecords.ANONYMOUS_WORKS);
    }

    private static Document searchRetrieve(AccessScenario scenario, String query) throws Exception {
        AccessScenarios.applyConfiguration(scenario);
        HttpServletRequest request = AccessScenarios.request(scenario);
        Map<String, String> parameters = Map.of("version", "1.2", "operation", "searchRetrieve", "query", query, "recordSchema", "oai_dc",
                "maximumRecords", "50");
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
        return new SAXBuilder().build(new ByteArrayInputStream(out.toByteArray()));
    }

    /**
     * @see SruServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies count accessible records for searchRetrieve
     */
    @Test
    void doGet_shouldCountAccessibleRecordsForSearchRetrieve() throws Exception {
        Document response = searchRetrieve(AccessScenario.ANONYMOUS_EXTERNAL, "dc.subject=" + IndexTestRecords.COLLECTION);
        Set<String> expected = IndexTestRecords.expectedWorks(AccessScenario.ANONYMOUS_EXTERNAL);
        assertEquals(String.valueOf(expected.size()), response.getRootElement().getChildText("numberOfRecords", SruServlet.SRU_NAMESPACE));
    }
}
