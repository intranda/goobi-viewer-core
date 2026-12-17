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
package io.goobi.viewer.api.rest.v1.records.media;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_SECTIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_SECTIONS_PDF;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfiguration;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;

/**
 * @author florian
 *
 */
class ViewerSectionPDFResourceIT extends AbstractRestApiTest {
    // private static final String PI_ACCESS_PAST_MOVING_WALL = "13473260X";
    private static final String PI_ACCESS_RESTRICTED = MediaTestRecords.RESTRICTED_PI;
    private static final String PI = "02008031921530";
    private static final String LOGID = "LOG_0000";

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @throws java.lang.Exception
     */
    @Override
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * @verifies reject illegal chars
     * @see ViewerSectionPDFResource#requireValidPi
     */
    @Test
    void requireValidPi_shouldRejectIllegalChars() {
        // Illegal chars used in fuzz tests that caused MetsPdfResource to throw HTTP 500
        assertThrows(BadRequestException.class, () -> ViewerSectionPDFResource.requireValidPi(" "));
        assertThrows(BadRequestException.class, () -> ViewerSectionPDFResource.requireValidPi("|"));
        assertThrows(BadRequestException.class, () -> ViewerSectionPDFResource.requireValidPi("<xml>"));
        assertThrows(BadRequestException.class, () -> ViewerSectionPDFResource.requireValidPi("%00"));
    }

    /**
     * @see ViewerSectionPDFResource#requireValidLogId(String)
     * @verifies return divId if valid
     */
    @Test
    void requireValidLogId_shouldReturnDivIdIfValid() {
        assertEquals("LOG_0000", ViewerSectionPDFResource.requireValidLogId("LOG_0000"));
        assertEquals("LOG.1-a", ViewerSectionPDFResource.requireValidLogId("LOG.1-a"));
    }

    /**
     * @see ViewerSectionPDFResource#requireValidLogId(String)
     * @verifies throw BadRequestException if divId contains query syntax
     */
    @Test
    void requireValidLogId_shouldThrowBadRequestExceptionIfDivIdContainsQuerySyntax() {
        // Solr + XPath injection via the section ID
        assertThrows(BadRequestException.class,
                () -> ViewerSectionPDFResource.requireValidLogId("* OR x' or @ID='LOG_0003' or @ID='y"));
        assertThrows(BadRequestException.class, () -> ViewerSectionPDFResource.requireValidLogId("x'or'1'='1"));
        assertThrows(BadRequestException.class, () -> ViewerSectionPDFResource.requireValidLogId("*"));
        assertThrows(BadRequestException.class, () -> ViewerSectionPDFResource.requireValidLogId(""));
        assertThrows(BadRequestException.class, () -> ViewerSectionPDFResource.requireValidLogId(null));
    }

    /**
     * @verifies return 400 for invalid section identifier
     * @see ViewerSectionPDFResource#getPdf
     */
    @Test
    void getPdf_shouldReturn400ForInvalidSectionIdentifier() {
        String url = urls.path(RECORDS_SECTIONS, RECORDS_SECTIONS_PDF).params(PI, "x'or'1'='1").build();
        try (Response response = target(url)
                .request()
                .header("x-forwarded-for", "1.2.3.4")
                .accept("application/pdf")
                .get()) {
            assertEquals(400, response.getStatus(), "Should return status 400");
        }
    }

    /**
     * @verifies return non null result
     * @see ViewerSectionPDFResource#getPdf
     */
    @Test
    void getPdf_shouldReturnNonNullResult() {
        String url = urls.path(RECORDS_SECTIONS, RECORDS_SECTIONS_PDF).params(PI, LOGID).build();
        try (Response response = target(url)
                .request()
                .header("x-forwarded-for", "1.2.3.4")
                .accept("application/pdf")
                .get()) {
            assertEquals(200, response.getStatus(), response.getStatusInfo().getReasonPhrase());
            assertNotNull(response.getEntity(), "Should return user object as JSON");
            byte[] entity = response.readEntity(byte[].class);
            String contentDisposition = response.getHeaderString("Content-Disposition");

            String custom = StringTools.formatPdfDownloadFilename(
                    DataManager.getInstance().getConfiguration().getDownloadFilenamePattern(), PI, LOGID);
            String fileName = custom != null ? custom : (PI + "_" + LOGID) + ".pdf";
            assertEquals("attachment; filename=\"" + fileName + "\"", contentDisposition);
            assertTrue(entity.length >= 5 * 5 * 8 * 3); //entity is at least as long as the image data
        }
    }

    /**
     * @verifies refuse access
     * @see ViewerSectionPDFResource#getPdf
     */
    @Test
    void getPdf_shouldRefuseAccess() {
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
        try {
            String url = urls.path(RECORDS_SECTIONS, RECORDS_SECTIONS_PDF).params(PI_ACCESS_RESTRICTED, LOGID).build();
            try (Response response = target(url)
                    .request()
                    .header("x-forwarded-for", AccessScenario.ANONYMOUS_EXTERNAL.remoteAddress())
                    .accept("application/pdf")
                    .get()) {
                assertEquals(403, response.getStatus(), "Should return status 403");
            }

            // Positive control: an open record is delivered under the same scenario
            String openUrl = urls.path(RECORDS_SECTIONS, RECORDS_SECTIONS_PDF).params(PI, LOGID).build();
            try (Response response = target(openUrl)
                    .request()
                    .header("x-forwarded-for", AccessScenario.ANONYMOUS_EXTERNAL.remoteAddress())
                    .accept("application/pdf")
                    .get()) {
                assertEquals(200, response.getStatus(), "Open record must be delivered");
            }
        } finally {
            AccessScenarios.reset();
        }
    }

    /**
     * @see ViewerSectionPDFResource#isUsePdfSource()
     * @verifies take pdf source from parameter or configuration
     */
    @Test
    void isUsePdfSource_shouldTakePdfSourceFromParameterOrConfiguration() throws ContentLibException {
        boolean configured = ContentServerConfiguration.getInstance().getUsePdf();
        assertTrue(resource("true").isUsePdfSource());
        assertFalse(resource("FALSE").isUsePdfSource());
        assertEquals(configured, resource("junk").isUsePdfSource());
        assertEquals(configured, resource(null).isUsePdfSource());
    }

    private ViewerSectionPDFResource resource(String usePdfSource) throws ContentLibException {
        return new ViewerSectionPDFResource(Mockito.mock(ContainerRequestContext.class), Mockito.mock(HttpServletRequest.class),
                Mockito.mock(HttpServletResponse.class), urls, "PPN123", "LOG_0001", usePdfSource);
    }
}
