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
package io.goobi.viewer.api.rest.v1.statistics.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.model.statistics.index.CollectionStatistic;
import io.goobi.viewer.api.rest.model.statistics.index.ImportSummary;
import io.goobi.viewer.api.rest.model.statistics.index.ImportTrendBucket;
import io.goobi.viewer.api.rest.model.statistics.index.LanguageStatistic;
import io.goobi.viewer.api.rest.model.statistics.index.PublicationCenturyStatistic;
import io.goobi.viewer.api.rest.model.statistics.index.PublicationTypeStatistic;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.statistics.index.IndexStatisticsService;
import io.goobi.viewer.model.statistics.index.StatisticsUnavailableException;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.access.QueryInput;

class IndexStatisticsResourceTest extends AbstractTest {

    private static final String JOIN_FILTER = "{!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE";

    private SolrSearchIndex previousIndex;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        previousIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex searchIndex = Mockito.mock(SolrSearchIndex.class);
        when(searchIndex.getAllIndexFieldNames()).thenReturn(List.of("DC", "PI"));
        DataManager.getInstance().injectSearchIndex(searchIndex);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
    }

    private static void assertRejected(Executable call) {
        IllegalRequestException e = assertThrows(IllegalRequestException.class, call);
        assertEquals(QueryInput.MESSAGE, e.getMessage());
    }

    /**
     * @see IndexStatisticsResource#getPublicationTypes(String, String)
     * @verifies return service result with a private cache control header
     */
    @Test
    @SuppressWarnings("unchecked")
    void getPublicationTypes_shouldReturnServiceResultWithAPrivateCacheControlHeader() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getPublicationTypes(any(), any()))
                .thenReturn(List.of(new PublicationTypeStatistic("Monograph", 5, "Monograph")));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getPublicationTypes(null, null);

        assertEquals(200, response.getStatus());
        List<PublicationTypeStatistic> body = (List<PublicationTypeStatistic>) response.getEntity();
        assertEquals(1, body.size());
        assertEquals("Monograph", body.get(0).label());
        // Cache-Control must be present for CDN-friendliness, but marked private: the result is access filtered.
        String cc = response.getHeaderString("Cache-Control");
        assertNotNull(cc);
        assertTrue(cc.contains("max-age=3600"), "Cache-Control was: " + cc);
        assertTrue(cc.contains("private"), "Cache-Control was: " + cc);
        assertEquals("Cookie", response.getHeaderString("Vary"));
    }

    /**
     * @see IndexStatisticsResource#getPublicationTypes(String, String)
     * @verifies return 503 when service throws StatisticsUnavailableException
     */
    @Test
    void getPublicationTypes_shouldReturn503WhenServiceThrowsStatisticsUnavailableException() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getPublicationTypes(any(), any()))
                .thenThrow(new StatisticsUnavailableException("solr down", new RuntimeException("x")));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getPublicationTypes(null, null);

        assertEquals(503, response.getStatus());
    }

    /**
     * @see IndexStatisticsResource#getPublicationTypes(String, String)
     * @verifies forward lang query parameter to service
     */
    @Test
    void getPublicationTypes_shouldForwardLangQueryParameterToService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        // ArgumentCaptor on the Locale parameter — the resource turns the lang string into a Locale
        // before calling the service, and we want to be sure the conversion didn't get dropped.
        ArgumentCaptor<Locale> localeCaptor = ArgumentCaptor.forClass(Locale.class);
        when(svc.getPublicationTypes(localeCaptor.capture(), any())).thenReturn(List.of());

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        res.getPublicationTypes("de", null);

        assertEquals(Locale.forLanguageTag("de"), localeCaptor.getValue());
    }

    /**
     * @see IndexStatisticsResource#getPublicationTypes(String, String)
     * @verifies forward filter query parameter to service
     */
    @Test
    void getPublicationTypes_shouldForwardFilterQueryParameterToService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        ArgumentCaptor<String> filterCaptor = ArgumentCaptor.forClass(String.class);
        when(svc.getPublicationTypes(any(), filterCaptor.capture())).thenReturn(List.of());

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        res.getPublicationTypes("de", "DC:zeitschriften");

        assertEquals("DC:zeitschriften", filterCaptor.getValue());
    }

    /**
     * @see IndexStatisticsResource#getImportTrend(int, int, String)
     * @verifies pass through query parameters
     */
    @Test
    @SuppressWarnings("unchecked")
    void getImportTrend_shouldPassThroughQueryParameters() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getImportTrend(eq(180), eq(12), any())).thenReturn(List.of(new ImportTrendBucket(0, 0)));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getImportTrend(180, 12, null);

        assertEquals(200, response.getStatus());
        assertEquals(1, ((List<ImportTrendBucket>) response.getEntity()).size());
    }

    /**
     * @see IndexStatisticsResource#getImportTrend(int, int, String)
     * @verifies return 503 when service throws StatisticsUnavailableException
     */
    @Test
    void getImportTrend_shouldReturn503WhenServiceThrowsStatisticsUnavailableException() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getImportTrend(eq(180), eq(12), any()))
                .thenThrow(new StatisticsUnavailableException("solr down", new RuntimeException("x")));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getImportTrend(180, 12, null);

        assertEquals(503, response.getStatus());
    }

    /**
     * @see IndexStatisticsResource#getImportTrend(int, int, String)
     * @verifies forward filter query parameter to service
     */
    @Test
    void getImportTrend_shouldForwardFilterQueryParameterToService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        ArgumentCaptor<String> filterCaptor = ArgumentCaptor.forClass(String.class);
        when(svc.getImportTrend(eq(180), eq(12), filterCaptor.capture())).thenReturn(List.of());

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        res.getImportTrend(180, 12, "DC:bilder");

        assertEquals("DC:bilder", filterCaptor.getValue());
    }

    /**
     * @see IndexStatisticsResource#getImportSummary(String)
     * @verifies return summary from service
     */
    @Test
    void getImportSummary_shouldReturnSummaryFromService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getImportSummary(any())).thenReturn(new ImportSummary(100, 40));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getImportSummary(null);

        assertEquals(200, response.getStatus());
        ImportSummary summary = (ImportSummary) response.getEntity();
        assertEquals(100, summary.pages());
        assertEquals(40, summary.fulltexts());
    }

    /**
     * @see IndexStatisticsResource#getImportSummary(String)
     * @verifies return 503 when service throws StatisticsUnavailableException
     */
    @Test
    void getImportSummary_shouldReturn503WhenServiceThrowsStatisticsUnavailableException() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getImportSummary(any()))
                .thenThrow(new StatisticsUnavailableException("solr down", new RuntimeException("x")));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getImportSummary(null);

        assertEquals(503, response.getStatus());
    }

    /**
     * @see IndexStatisticsResource#getImportSummary(String)
     * @verifies forward filter query parameter to service
     */
    @Test
    void getImportSummary_shouldForwardFilterQueryParameterToService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        ArgumentCaptor<String> filterCaptor = ArgumentCaptor.forClass(String.class);
        when(svc.getImportSummary(filterCaptor.capture())).thenReturn(new ImportSummary(0, 0));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        res.getImportSummary("DC:test");

        assertEquals("DC:test", filterCaptor.getValue());
    }

    /**
     * @see IndexStatisticsResource#getPublicationCenturies(String)
     * @verifies return service result with a private cache control header
     */
    @Test
    @SuppressWarnings("unchecked")
    void getPublicationCenturies_shouldReturnServiceResultWithAPrivateCacheControlHeader() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getPublicationCenturies(any()))
                .thenReturn(List.of(new PublicationCenturyStatistic(19, 100)));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getPublicationCenturies(null);

        assertEquals(200, response.getStatus());
        assertEquals(1, ((List<PublicationCenturyStatistic>) response.getEntity()).size());
        String cc = response.getHeaderString("Cache-Control");
        assertNotNull(cc);
        assertTrue(cc.contains("private"), "Cache-Control was: " + cc);
    }

    /**
     * @see IndexStatisticsResource#getPublicationCenturies(String)
     * @verifies return 503 when service throws StatisticsUnavailableException
     */
    @Test
    void getPublicationCenturies_shouldReturn503WhenServiceThrowsStatisticsUnavailableException() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getPublicationCenturies(any()))
                .thenThrow(new StatisticsUnavailableException("solr down", new RuntimeException("x")));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        assertEquals(503, res.getPublicationCenturies(null).getStatus());
    }

    /**
     * @see IndexStatisticsResource#getPublicationCenturies(String)
     * @verifies forward filter query parameter to service
     */
    @Test
    void getPublicationCenturies_shouldForwardFilterQueryParameterToService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        ArgumentCaptor<String> filterCaptor = ArgumentCaptor.forClass(String.class);
        when(svc.getPublicationCenturies(filterCaptor.capture())).thenReturn(List.of());

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        res.getPublicationCenturies("DC:zeitschriften");

        assertEquals("DC:zeitschriften", filterCaptor.getValue());
    }

    /**
     * @see IndexStatisticsResource#getLanguages(String, String)
     * @verifies return service result with a private cache control header
     */
    @Test
    @SuppressWarnings("unchecked")
    void getLanguages_shouldReturnServiceResultWithAPrivateCacheControlHeader() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getLanguages(any(), any()))
                .thenReturn(List.of(new LanguageStatistic("en", "English", 50)));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getLanguages(null, null);

        assertEquals(200, response.getStatus());
        assertEquals(1, ((List<LanguageStatistic>) response.getEntity()).size());
        String cc = response.getHeaderString("Cache-Control");
        assertNotNull(cc);
        assertTrue(cc.contains("private"), "Cache-Control was: " + cc);
    }

    /**
     * @see IndexStatisticsResource#getLanguages(String, String)
     * @verifies return 503 when service throws StatisticsUnavailableException
     */
    @Test
    void getLanguages_shouldReturn503WhenServiceThrowsStatisticsUnavailableException() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getLanguages(any(), any()))
                .thenThrow(new StatisticsUnavailableException("solr down", new RuntimeException("x")));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        assertEquals(503, res.getLanguages(null, null).getStatus());
    }

    /**
     * @see IndexStatisticsResource#getLanguages(String, String)
     * @verifies forward filter query parameter to service
     */
    @Test
    void getLanguages_shouldForwardFilterQueryParameterToService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        ArgumentCaptor<String> filterCaptor = ArgumentCaptor.forClass(String.class);
        when(svc.getLanguages(any(), filterCaptor.capture())).thenReturn(List.of());

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        res.getLanguages("de", "DC:bilder");

        assertEquals("DC:bilder", filterCaptor.getValue());
    }

    /**
     * @see IndexStatisticsResource#getTopCollections(int, String, String)
     * @verifies return service result with a private cache control header
     */
    @Test
    @SuppressWarnings("unchecked")
    void getTopCollections_shouldReturnServiceResultWithAPrivateCacheControlHeader() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getTopCollections(eq(10), any(), any()))
                .thenReturn(List.of(new CollectionStatistic("col1", "Coll. 1", 7)));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        Response response = res.getTopCollections(10, null, null);

        assertEquals(200, response.getStatus());
        assertEquals(1, ((List<CollectionStatistic>) response.getEntity()).size());
        String cc = response.getHeaderString("Cache-Control");
        assertNotNull(cc);
        assertTrue(cc.contains("private"), "Cache-Control was: " + cc);
    }

    /**
     * @see IndexStatisticsResource#getTopCollections(int, String, String)
     * @verifies return 503 when service throws StatisticsUnavailableException
     */
    @Test
    void getTopCollections_shouldReturn503WhenServiceThrowsStatisticsUnavailableException() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        when(svc.getTopCollections(eq(10), any(), any()))
                .thenThrow(new StatisticsUnavailableException("solr down", new RuntimeException("x")));

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        assertEquals(503, res.getTopCollections(10, null, null).getStatus());
    }

    /**
     * @see IndexStatisticsResource#getTopCollections(int, String, String)
     * @verifies forward filter query parameter to service
     */
    @Test
    void getTopCollections_shouldForwardFilterQueryParameterToService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        ArgumentCaptor<String> filterCaptor = ArgumentCaptor.forClass(String.class);
        when(svc.getTopCollections(eq(10), any(), filterCaptor.capture())).thenReturn(List.of());

        IndexStatisticsResource res = new IndexStatisticsResource(svc);
        res.getTopCollections(10, "de", "DC:zeitschriften");

        assertEquals("DC:zeitschriften", filterCaptor.getValue());
    }

    /**
     * @see IndexStatisticsResource#getPublicationTypes(String, String)
     * @verifies reject filter outside allowlist
     */
    @Test
    void getPublicationTypes_shouldRejectFilterOutsideAllowlist() {
        IndexStatisticsResource res = new IndexStatisticsResource(mock(IndexStatisticsService.class));
        assertRejected(() -> res.getPublicationTypes(null, JOIN_FILTER));
        assertRejected(() -> res.getPublicationTypes(null, "UNKNOWNFIELD:x"));
    }

    /**
     * @see IndexStatisticsResource#getPublicationTypes(String, String)
     * @verifies forward parsed filter to service
     */
    @Test
    void getPublicationTypes_shouldForwardParsedFilterToService() throws Exception {
        IndexStatisticsService svc = mock(IndexStatisticsService.class);
        ArgumentCaptor<String> filterCaptor = ArgumentCaptor.forClass(String.class);
        when(svc.getPublicationTypes(any(), filterCaptor.capture())).thenReturn(List.of());

        new IndexStatisticsResource(svc).getPublicationTypes(null, "  PI:urn:nbn  OR (DC:a)");

        assertEquals("PI:urn\\:nbn OR (DC:a)", filterCaptor.getValue());
    }

    /**
     * @see IndexStatisticsResource#getImportTrend(int, int, String)
     * @verifies reject filter outside allowlist
     */
    @Test
    void getImportTrend_shouldRejectFilterOutsideAllowlist() {
        IndexStatisticsResource res = new IndexStatisticsResource(mock(IndexStatisticsService.class));
        assertRejected(() -> res.getImportTrend(180, 12, JOIN_FILTER));
    }

    /**
     * @see IndexStatisticsResource#getImportSummary(String)
     * @verifies reject filter outside allowlist
     */
    @Test
    void getImportSummary_shouldRejectFilterOutsideAllowlist() {
        IndexStatisticsResource res = new IndexStatisticsResource(mock(IndexStatisticsService.class));
        assertRejected(() -> res.getImportSummary(JOIN_FILTER));
    }

    /**
     * @see IndexStatisticsResource#getPublicationCenturies(String)
     * @verifies reject filter outside allowlist
     */
    @Test
    void getPublicationCenturies_shouldRejectFilterOutsideAllowlist() {
        IndexStatisticsResource res = new IndexStatisticsResource(mock(IndexStatisticsService.class));
        assertRejected(() -> res.getPublicationCenturies(JOIN_FILTER));
    }

    /**
     * @see IndexStatisticsResource#getLanguages(String, String)
     * @verifies reject filter outside allowlist
     */
    @Test
    void getLanguages_shouldRejectFilterOutsideAllowlist() {
        IndexStatisticsResource res = new IndexStatisticsResource(mock(IndexStatisticsService.class));
        assertRejected(() -> res.getLanguages(null, JOIN_FILTER));
    }

    /**
     * @see IndexStatisticsResource#getTopCollections(int, String, String)
     * @verifies reject filter outside allowlist
     */
    @Test
    void getTopCollections_shouldRejectFilterOutsideAllowlist() {
        IndexStatisticsResource res = new IndexStatisticsResource(mock(IndexStatisticsService.class));
        assertRejected(() -> res.getTopCollections(10, null, JOIN_FILTER));
    }
}
