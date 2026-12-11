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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestSolr;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.XmlTools;

class MetsResolverTest extends AbstractDatabaseAndSolrEnabledTest {
    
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
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("id", PI_KLEIUNIV);
        MockHttpServletResponse response = new MockHttpServletResponse();

        try (MockedStatic<DataFileTools> dataFileTools = mockSourceFilePath()) {
            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
        }
        Assertions.assertEquals(HttpServletResponse.SC_OK, response.getStatus(), response.getErrorMessage());
        String xml = response.getContentAsString();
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
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("urn", "urn:nbn:de:gbv:9-g-4882158");
        MockHttpServletResponse response = new MockHttpServletResponse();

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Assertions.assertEquals(HttpServletResponse.SC_OK, response.getStatus(), response.getErrorMessage());
        String xml = response.getContentAsString();
        Document mets = XmlTools.getDocumentFromString(xml, StandardCharsets.UTF_8.name());
        Assertions.assertNotNull(mets);
    }

    /**
     * @verifies return HTTP 200 with valid LIDO XML when requested by PI
     */
    @Test
    void doGet_shouldReturnHTTP200WithValidLIDOXMLWhenRequestedByPI() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("id", "455820");
        MockHttpServletResponse response = new MockHttpServletResponse();

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Assertions.assertEquals(HttpServletResponse.SC_OK, response.getStatus(), response.getErrorMessage());
        String xml = response.getContentAsString();
        Document lido = XmlTools.getDocumentFromString(xml, StandardCharsets.UTF_8.name());
        Assertions.assertNotNull(lido);
    }

    /**
     * @verifies return HTTP 200 with valid EAD XML when requested by PI
     */
    @Test
    @Disabled("Enable once test indext contains an EAD record")
    void doGet_shouldReturnHTTP200WithValidEADXMLWhenRequestedByPI() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("id", "TODO");
        MockHttpServletResponse response = new MockHttpServletResponse();

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Assertions.assertEquals(HttpServletResponse.SC_OK, response.getStatus(), response.getErrorMessage());
        String xml = response.getContentAsString();
        Document ead = XmlTools.getDocumentFromString(xml, StandardCharsets.UTF_8.name());
        Assertions.assertNotNull(ead);
    }

    /**
     * @verifies return 404 if record not in index
     */
    @Test
    void doGet_shouldReturn404IfRecordNotInIndex() throws Exception {
        {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setParameter("id", "NOTFOUND");
            MockHttpServletResponse response = new MockHttpServletResponse();

            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
            Assertions.assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus());
            Assertions.assertEquals(MetsResolver.ERRTXT_DOC_NOT_FOUND, response.getErrorMessage());
        }
        {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setParameter("urn", "urn:nbn:foo:bar");
            MockHttpServletResponse response = new MockHttpServletResponse();

            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
            Assertions.assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus());
            Assertions.assertEquals(MetsResolver.ERRTXT_DOC_NOT_FOUND, response.getErrorMessage());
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
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setParameter("id", "AC13451894");
            MockHttpServletResponse response = new MockHttpServletResponse();

            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
            Assertions.assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus());
            Assertions.assertTrue(response.getErrorMessage().contains("AC13451894.xml"));
        }
        {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setParameter("urn", "urn:nbn:at:at-akw:g-1016069");
            MockHttpServletResponse response = new MockHttpServletResponse();

            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
            Assertions.assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus());
            Assertions.assertTrue(response.getErrorMessage().contains("AC13451894.xml"));
        }
    }

    /**
     * @verifies return 409 if more than one record matched
     */
    @Test
    @Disabled("No URN collisions currently in test index")
    void doGet_shouldReturn409IfMoreThanOneRecordMatched() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("urn", "test:1234:goobi:3431");
        MockHttpServletResponse response = new MockHttpServletResponse();

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Assertions.assertEquals(HttpServletResponse.SC_CONFLICT, response.getStatus());
        Assertions.assertEquals(MetsResolver.ERRTXT_MULTIMATCH, response.getErrorMessage());
    }

    /**
     * @verifies return 400 if record identifier bad
     */
    @Test
    void doGet_shouldReturn400IfRecordIdentifierBad() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("id", "a:b");
        MockHttpServletResponse response = new MockHttpServletResponse();

        MetsResolver resolver = new MetsResolver();
        resolver.doGet(request, response);
        Assertions.assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
        Assertions.assertEquals(MetsResolver.ERRTXT_ILLEGAL_IDENTIFIER + ": a:b", response.getErrorMessage());
    }

    /**
     * @verifies return 500 if METS filter fails
     * @see MetsResolver#doGet
     */
    @Test
    void doGet_shouldReturn500IfMetsFilterFails(@TempDir Path configFolderWithoutStylesheet) throws Exception {
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", configFolderWithoutStylesheet.toString());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("id", PI_KLEIUNIV);
        MockHttpServletResponse response = new MockHttpServletResponse();

        try (MockedStatic<DataFileTools> dataFileTools = mockSourceFilePath()) {
            MetsResolver resolver = new MetsResolver();
            resolver.doGet(request, response);
        }
        Assertions.assertEquals(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, response.getStatus());
        Assertions.assertEquals(MetsResolver.ERRTXT_FILTER_FAILED, response.getErrorMessage());
        Assertions.assertFalse(response.getContentAsString().contains("mets:"), "No METS content may be delivered");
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
