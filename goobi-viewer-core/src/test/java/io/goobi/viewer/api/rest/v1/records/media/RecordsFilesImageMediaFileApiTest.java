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

import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.GIF;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.IMAGE;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.INFO_JSON;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.INFO_XML;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.UNZOOMED_IMAGE;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.encode;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.get;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.path;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.CountingSolrClient;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrSearchIndex;

/**
 * Checks the v1 record image routes against the attack matrix of the media file resolution and the legitimate file names of the synthetic
 * media test records (see {@link MediaTestRecords}).
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off. The test configuration counts images up to a width of 2
 * pixels as unzoomed.
 */
class RecordsFilesImageMediaFileApiTest extends AbstractRestApiTest {

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies reject attack names with 400 or 404 on every operation
     */
    @Test
    void getImage_shouldRejectAttackNamesWith400Or404OnEveryOperation() throws Exception {
        RecordImageApiChecks.assertAttacksRejected(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies answer names without extension that look like queries with 404
     */
    @Test
    void getImage_shouldAnswerNamesWithoutExtensionThatLookLikeQueriesWith404() throws Exception {
        RecordImageApiChecks.assertDotlessQueriesNotFound(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies redirect page order to the encoded indexed name and answer unknown page order with 404
     */
    @Test
    void getImage_shouldRedirectPageOrderToTheEncodedIndexedNameAndAnswerUnknownPageOrderWith404() throws Exception {
        RecordImageApiChecks.assertPageOrderRedirected(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies answer page order of denied record with 403 without location
     */
    @Test
    void getImage_shouldAnswerPageOrderOfDeniedRecordWith403WithoutLocation() throws Exception {
        RecordImageApiChecks.assertPageOrderOfDeniedRecordRejected(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies deliver every legitimate name through the viewer url and its percent form
     */
    @Test
    void getImage_shouldDeliverEveryLegitimateNameThroughTheViewerUrlAndItsPercentForm() throws Exception {
        RecordImageApiChecks.assertLegitimateNamesDelivered(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies ignore content server query parameters
     */
    @Test
    void getImage_shouldIgnoreContentServerQueryParameters() throws Exception {
        RecordImageApiChecks.assertContentServerParametersIgnored(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies draw the footer only when requested
     */
    @Test
    void getImage_shouldDrawTheFooterOnlyWhenRequested(@TempDir Path tempDir) throws Exception {
        RecordImageApiChecks.assertFooterDrawnOnlyWhenRequested(getBaseUri(), tempDir);
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies return 404 for name not in index
     */
    @Test
    void getImage_shouldReturn404ForNameNotInIndex() throws Exception {
        Answer answer = get(getBaseUri(), path(MediaTestRecords.OPEN_PI, encode("unbekannt_98.jpg"), IMAGE));
        assertEquals(404, answer.status());
        assertEquals("404 File not found", RecordImageApiChecks.errorOf(answer));
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies answer content server errors with a fixed message
     */
    @Test
    void getImage_shouldAnswerContentServerErrorsWithAFixedMessage() throws Exception {
        Answer answer = get(getBaseUri(), path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_TIF), "/full/!600,600/0/default.jpg"));
        assertEquals(400, answer.status());
        assertEquals("400 Invalid request", RecordImageApiChecks.errorOf(answer));
    }

    /**
     * @see RecordsFilesImageResource#getImage(String, String, String, String, String)
     * @verifies require zoom privilege for percent encoded region and size
     */
    @Test
    void getImage_shouldRequireZoomPrivilegeForPercentEncodedRegionAndSize() throws Exception {
        RecordImageApiChecks.grantViewWithoutZoom();
        try {
            // The download resource of the record lists the first page as format file, so a later page is requested
            String name = encode(MediaTestRecords.NAME_COMMA);
            assertEquals(200, get(getBaseUri(), path(MediaTestRecords.RESTRICTED_PI, name, UNZOOMED_IMAGE)).status());
            for (String iiif : new String[] { "/0%2C0%2C2%2C2/2%2C/0/default.jpg", "/full/pct%3A50/0/default.jpg", "/0,0,2,2/2,/0/default.jpg",
                    "/full/%213%2C3/0/default.jpg" }) {
                assertEquals(403, get(getBaseUri(), path(MediaTestRecords.RESTRICTED_PI, name, iiif)).status(), iiif);
            }
        } finally {
            RecordImageApiChecks.revokeViewWithoutZoom();
        }
    }

    /**
     * @see RecordsFilesImageResource#getGif()
     * @verifies return 404 for jpeg named gif
     */
    @Test
    void getGif_shouldReturn404ForJpegNamedGif() throws Exception {
        assertEquals(404, get(getBaseUri(), path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_FAKE_GIF), GIF)).status());
        assertEquals(404, get(getBaseUri(), path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_TIF), GIF)).status());
        Answer gif = get(getBaseUri(), path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_GIF), GIF));
        assertEquals(200, gif.status());
        assertTrue(gif.text().startsWith("GIF8"));
    }

    /**
     * @see RecordsFilesImageResource#getGif()
     * @verifies require zoom privilege when limit configured
     */
    @Test
    void getGif_shouldRequireZoomPrivilegeWhenLimitConfigured() throws Exception {
        RecordImageApiChecks.grantViewWithoutZoom();
        try {
            // The download resource of the record lists the first page as format file, so a later page is requested
            String name = encode(MediaTestRecords.NAME_COMMA);
            assertEquals(200, get(getBaseUri(), path(MediaTestRecords.RESTRICTED_PI, name, UNZOOMED_IMAGE)).status());
            assertEquals(403, get(getBaseUri(), path(MediaTestRecords.RESTRICTED_PI, name, GIF)).status());
        } finally {
            RecordImageApiChecks.revokeViewWithoutZoom();
        }
    }

    /**
     * @see RecordsFilesImageResource#getInfoAsXml()
     * @verifies return 403 for restricted record
     */
    @Test
    void getInfoAsXml_shouldReturn403ForRestrictedRecord() throws Exception {
        Answer answer = get(getBaseUri(), path(MediaTestRecords.RESTRICTED_PI, encode(MediaTestRecords.NAME_SPACE), INFO_XML));
        assertEquals(403, answer.status());
        assertFalse(answer.text().contains("width"));
    }

    /**
     * @see RecordsFilesImageResource#getInfoAsJson()
     * @verifies not query solr for zoom check
     */
    @Test
    void getInfoAsJson_shouldNotQuerySolrForZoomCheck() throws IOException, InterruptedException {
        try (CountingSolrClient solr = new CountingSolrClient(SolrSearchIndex.getNewSolrClient())) {
            DataManager.getInstance().injectSearchIndex(new SolrSearchIndex(solr));
            String name = encode(MediaTestRecords.NAME_TIF);
            assertEquals(200, get(getBaseUri(), path(MediaTestRecords.OPEN_PI, name, UNZOOMED_IMAGE)).status());
            int imageRequests = solr.takeRequestCount();
            Answer info = get(getBaseUri(), path(MediaTestRecords.OPEN_PI, name, INFO_JSON));
            assertEquals(200, info.status());
            assertTrue(info.text().contains("tiles"));
            assertTrue(solr.takeRequestCount() <= imageRequests);
        }
    }
}
