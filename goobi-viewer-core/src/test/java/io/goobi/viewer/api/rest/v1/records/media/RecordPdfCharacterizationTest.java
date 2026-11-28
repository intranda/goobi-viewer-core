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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.glassfish.jersey.client.ClientProperties;
import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.fasterxml.jackson.databind.JsonNode;

import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.Application;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.PdfHandler;
import io.goobi.viewer.model.viewer.PhysicalElement;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v1 record PDF routes and of the watermark text of page range PDFs for the synthetic media test records.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index and their files in the data repository
 * named by the index. Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change.
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off. A fixed watermark text is configured. The content server
 * renders the watermark into the page images, so the text the PDF filter passes on is exposed by a test filter as response header
 * {@link #HEADER_WATERMARK_TEXT}.
 */
class RecordPdfCharacterizationTest extends AbstractRestApiTest {

    private static final String HEADER_WATERMARK_TEXT = "X-Test-Watermark-Text";
    private static final String WATERMARK_TEXT = "mediatest watermark";
    private static final String CACHE_NO_STORE = "no-store";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Mockito.doReturn(true).when(config).isWatermarkTextConfigurationEnabled();
        Mockito.doReturn(List.of(WATERMARK_TEXT)).when(config).getWatermarkTextConfiguration();
        DataManager.getInstance().injectConfiguration(config);
    }

    @Override
    protected DeploymentContext configureDeployment() {
        AbstractBinder binder = new AbstractBinder() {

            @Override
            protected void configure() {
                bind(urls).to(AbstractApiUrlManager.class);
                bind(DataManager.getInstance().getConfiguration()).to(Configuration.class);
            }
        };
        ResourceConfig config = new Application(binder);
        config.register(WatermarkTextHeaderFilter.class);
        return ServletDeploymentContext.forServlet(new ServletContainer(config)).build();
    }

    /**
     * Pins current behaviour: the record PDF fails after the headers are set, because the content server resolves the file references of the METS
     * file (bare file names) against the parent of the record media folder.
     *
     * @see ViewerRecordPDFResource#getPdf()
     * @verifies return 500 for open record
     */
    @Test
    void getPdf_shouldReturn500ForOpenRecord() {
        try (Response response = get("/records/" + MediaTestRecords.OPEN_PI + "/pdf")) {
            assertEquals(500, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"prefix_mediatest_open.pdf\"", response.getHeaderString("Content-Disposition"));
        }
    }

    /**
     * @see ViewerRecordPDFResource#getPdf()
     * @verifies return 403 for restricted record
     */
    @Test
    void getPdf_shouldReturn403ForRestrictedRecord() {
        try (Response response = get("/records/" + MediaTestRecords.RESTRICTED_PI + "/pdf")) {
            assertEquals(403, response.getStatus());
            assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
        }
    }

    /**
     * Pins current behaviour: the PDF information is delivered for the restricted record as well and counts no pages.
     *
     * @see ViewerRecordPDFResource#getInfoAsJson()
     * @verifies return info without pages for open and restricted record
     */
    @Test
    void getInfoAsJson_shouldReturnInfoWithoutPagesForOpenAndRestrictedRecord() throws IOException {
        for (String pi : List.of(MediaTestRecords.OPEN_PI, MediaTestRecords.RESTRICTED_PI)) {
            try (Response response = get("/records/" + pi + "/pdf/info.json")) {
                assertEquals(200, response.getStatus(), pi);
                assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE), pi);
                assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL), pi);
                JsonNode info = mapper.readTree(response.readEntity(String.class));
                assertEquals(pi, info.get("title").asText(), pi);
                assertEquals(0, info.get("pages").asInt(), pi);
            }
        }
    }

    /**
     * Pins current behaviour: in the url the viewer builds the space is encoded as '+'; the access check takes it literally, finds no page and
     * denies the page range, so no watermark text is passed on.
     *
     * @see RecordsFilesImageResource#getPdf()
     * @verifies return 403 without watermark text for page range with plus encoded space
     */
    @Test
    void getPdf_shouldReturn403WithoutWatermarkTextForPageRangeWithPlusEncodedSpace() {
        String url = pdfUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_TIF);
        assertTrue(url.contains("seite+01.jpg"), url);
        try (Response response = get(url)) {
            assertEquals(403, response.getStatus());
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertNull(response.getHeaderString(HEADER_WATERMARK_TEXT));
        }
    }

    /**
     * @see RecordsFilesImageResource#getPdf()
     * @verifies return pdf with watermark text for page range with percent encoded space
     */
    @Test
    void getPdf_shouldReturnPdfWithWatermarkTextForPageRangeWithPercentEncodedSpace() {
        String url = pdfUrl(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_TIF)
                .replace("seite+01.jpg", "seite%2001.jpg");
        try (Response response = get(url)) {
            assertEquals(200, response.getStatus());
            assertEquals("application/pdf", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_NO_STORE, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("attachment; filename=\"mediatest_open_seite 01.jpg$00000015.pdf\"", response.getHeaderString("Content-Disposition"));
            assertEquals(WATERMARK_TEXT, response.getHeaderString(HEADER_WATERMARK_TEXT));
            assertTrue(startsWith(response.readEntity(byte[].class), "%PDF"));
        }
    }

    private Response get(String url) {
        URI uri = URI.create(url);
        WebTarget target = target(uri.getRawPath());
        if (uri.getRawQuery() != null) {
            for (String param : uri.getRawQuery().split("&")) {
                String[] keyValue = param.split("=", 2);
                target = target.queryParam(keyValue[0], keyValue[1]);
            }
        }
        return target.property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();
    }

    /**
     * Builds the pdf url of the given pages the way the viewer builds it.
     */
    private String pdfUrl(String pi, String... names) {
        PhysicalElement[] pages = Arrays.stream(names).map(name -> {
            PhysicalElement page = Mockito.mock(PhysicalElement.class);
            Mockito.when(page.getPi()).thenReturn(pi);
            Mockito.when(page.getFileName()).thenReturn(name);
            return page;
        }).toArray(PhysicalElement[]::new);
        return new PdfHandler(null, urls).getPdfUrl(null, pages);
    }

    private static boolean startsWith(byte[] body, String prefix) {
        byte[] expected = prefix.getBytes(StandardCharsets.US_ASCII);
        return body.length >= expected.length && Arrays.equals(Arrays.copyOf(body, expected.length), expected);
    }

    /**
     * Copies the watermark text that the PDF request filter sets as request property into a response header.
     */
    public static class WatermarkTextHeaderFilter implements ContainerResponseFilter {

        @Override
        public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
            Object text = requestContext.getProperty("param:watermarkText");
            if (text != null) {
                responseContext.getHeaders().add(HEADER_WATERMARK_TEXT, text.toString());
            }
        }
    }
}
