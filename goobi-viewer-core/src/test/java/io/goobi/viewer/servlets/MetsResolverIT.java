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

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.jdom2.Document;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestSolr;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.XmlTools;

class MetsResolverIT extends AbstractDatabaseAndSolrEnabledTest {
    
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", "src/test/resources/xsl/");
    }

    /**
     * @verifies return HTTP 200 with valid METS XML when requested by PI
     */
    @Test
    void doGet_shouldReturnHTTP200WithValidMETSXMLWhenRequestedByPI() throws Exception {
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getParameter("id")).thenReturn(PI_KLEIUNIV);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        ByteArrayOutputStream body = TestUtils.captureOutputStream(response);

        try (MockedStatic<DataFileTools> dataFileTools = mockSourceFilePath()) {
            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
        }
        Mockito.verify(response, Mockito.never()).sendError(Mockito.anyInt(), Mockito.any());
        String xml = body.toString(StandardCharsets.UTF_8);
        Document mets = XmlTools.getDocumentFromString(xml, StandardCharsets.UTF_8.name());
        Assertions.assertNotNull(mets);
        // Anonymous request: the METS filter removes the PRESENTATION file group
        Assertions.assertFalse(xml.contains("USE=\"PRESENTATION\""), "METS should be filtered for non-superusers");
    }

    /**
     * @verifies return HTTP 200 with valid METS XML when requested by URN
     */
    @Test
    void doGet_shouldReturnHTTP200WithValidMETSXMLWhenRequestedByURN() throws Exception {
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getParameter("urn")).thenReturn("urn:nbn:de:gbv:9-g-4882158");
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        ByteArrayOutputStream body = TestUtils.captureOutputStream(response);

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Mockito.verify(response, Mockito.never()).sendError(Mockito.anyInt(), Mockito.any());
        String xml = body.toString(StandardCharsets.UTF_8);
        Document mets = XmlTools.getDocumentFromString(xml, StandardCharsets.UTF_8.name());
        Assertions.assertNotNull(mets);
    }

    /**
     * @verifies return HTTP 200 with valid LIDO XML when requested by PI
     */
    @Test
    void doGet_shouldReturnHTTP200WithValidLIDOXMLWhenRequestedByPI() throws Exception {
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getParameter("id")).thenReturn("455820");
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        ByteArrayOutputStream body = TestUtils.captureOutputStream(response);

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Mockito.verify(response, Mockito.never()).sendError(Mockito.anyInt(), Mockito.any());
        String xml = body.toString(StandardCharsets.UTF_8);
        Document lido = XmlTools.getDocumentFromString(xml, StandardCharsets.UTF_8.name());
        Assertions.assertNotNull(lido);
    }

    /**
     * @verifies return HTTP 200 with valid EAD XML when requested by PI
     */
    @Test
    @Disabled("Enable once test indext contains an EAD record")
    void doGet_shouldReturnHTTP200WithValidEADXMLWhenRequestedByPI() throws Exception {
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getParameter("id")).thenReturn("TODO");
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        ByteArrayOutputStream body = TestUtils.captureOutputStream(response);

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Mockito.verify(response, Mockito.never()).sendError(Mockito.anyInt(), Mockito.any());
        String xml = body.toString(StandardCharsets.UTF_8);
        Document ead = XmlTools.getDocumentFromString(xml, StandardCharsets.UTF_8.name());
        Assertions.assertNotNull(ead);
    }

    /**
     * @verifies return 404 if record not in index
     */
    @Test
    void doGet_shouldReturn404IfRecordNotInIndex() throws Exception {
        {
            HttpServletRequest request = TestUtils.mockHttpServletRequest();
            Mockito.when(request.getParameter("id")).thenReturn("NOTFOUND");
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
            Mockito.verify(response).sendError(HttpServletResponse.SC_NOT_FOUND, MetsResolver.ERRTXT_DOC_NOT_FOUND);
        }
        {
            HttpServletRequest request = TestUtils.mockHttpServletRequest();
            Mockito.when(request.getParameter("urn")).thenReturn("urn:nbn:foo:bar");
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
            Mockito.verify(response).sendError(HttpServletResponse.SC_NOT_FOUND, MetsResolver.ERRTXT_DOC_NOT_FOUND);
        }
    }

    /**
     * @verifies return 404 if file not found
     */
    @Test
    void doGet_shouldReturn404IfFileNotFound(@TempDir Path emptyDataRepositoriesHome) throws Exception {
        // The record is indexed, but its METS file does not exist below this data repositories home
        DataManager.getInstance().getConfiguration().overrideValue("dataRepositoriesHome", emptyDataRepositoriesHome.toString() + "/");
        {
            HttpServletRequest request = TestUtils.mockHttpServletRequest();
            Mockito.when(request.getParameter("id")).thenReturn("AC13451894");
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
            Mockito.verify(response).sendError(Mockito.eq(HttpServletResponse.SC_NOT_FOUND), Mockito.contains("AC13451894.xml"));
        }
        {
            HttpServletRequest request = TestUtils.mockHttpServletRequest();
            Mockito.when(request.getParameter("urn")).thenReturn("urn:nbn:at:at-akw:g-1016069");
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
            Mockito.verify(response).sendError(Mockito.eq(HttpServletResponse.SC_NOT_FOUND), Mockito.contains("AC13451894.xml"));
        }
    }

    /**
     * @verifies return 409 if more than one record matched
     */
    @Test
    @Disabled("No URN collisions currently in test index")
    void doGet_shouldReturn409IfMoreThanOneRecordMatched() throws Exception {
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getParameter("urn")).thenReturn("test:1234:goobi:3431");
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Mockito.verify(response).sendError(HttpServletResponse.SC_CONFLICT, MetsResolver.ERRTXT_MULTIMATCH);
    }

    /**
     * @verifies return 400 if record identifier bad
     */
    @Test
    void doGet_shouldReturn400IfRecordIdentifierBad() throws Exception {
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getParameter("id")).thenReturn("a:b");
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Mockito.verify(response).sendError(HttpServletResponse.SC_BAD_REQUEST, MetsResolver.ERRTXT_ILLEGAL_IDENTIFIER + ": a:b");
    }

    /**
     * @verifies return 500 if METS filter fails
     * @see MetsResolver#doGet
     */
    @Test
    void doGet_shouldReturn500IfMetsFilterFails(@TempDir Path configFolderWithoutStylesheet) throws Exception {
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", configFolderWithoutStylesheet.toString());
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getParameter("id")).thenReturn(PI_KLEIUNIV);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        ByteArrayOutputStream body = TestUtils.captureOutputStream(response);

        try (MockedStatic<DataFileTools> dataFileTools = mockSourceFilePath()) {
            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
        }
        Mockito.verify(response).sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, MetsResolver.ERRTXT_FILTER_FAILED);
        Assertions.assertFalse(body.toString(StandardCharsets.UTF_8).contains("mets:"), "No METS content may be delivered");
    }

    /**
     * The test index points {@link #PI_KLEIUNIV} to a data repository that does not exist here, so the METS file is taken from the test resources.
     * Static mocks only apply to the current thread.
     */
    private static MockedStatic<DataFileTools> mockSourceFilePath() {
        String metsFixture = TestSolr.dataDir().resolve("1/indexed_mets/" + PI_KLEIUNIV + ".xml").toAbsolutePath().toString();
        MockedStatic<DataFileTools> dataFileTools = Mockito.mockStatic(DataFileTools.class, Mockito.CALLS_REAL_METHODS);
        dataFileTools.when(() -> DataFileTools.getSourceFilePath(Mockito.eq(PI_KLEIUNIV + ".xml"), Mockito.any(), Mockito.anyString()))
                .thenReturn(metsFixture);
        return dataFileTools;
    }
}
