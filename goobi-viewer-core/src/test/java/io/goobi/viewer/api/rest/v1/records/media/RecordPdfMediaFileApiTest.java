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

import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.PDF;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.encode;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.encodePercent;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.get;
import static io.goobi.viewer.api.rest.media.RecordImageApiChecks.path;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.WatermarkTextHeaderFilter;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.Application;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;

/**
 * Checks the v1 page and record pdf routes: access decision, file resolution and watermark of page range pdfs of the synthetic media test
 * records (see {@link MediaTestRecords}), and the record level decision of record pdfs.
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off. A fixed watermark text is configured; the text the pdf
 * request filter passes to the content server is exposed as response header by {@link WatermarkTextHeaderFilter}.
 */
class RecordPdfMediaFileApiTest extends AbstractRestApiTest {

    private static final String WATERMARK_TEXT = "mediatest watermark";
    /** Open access record with page images and a METS file whose file references the content server can resolve. */
    private static final String OPEN_RECORD_PI = "02008031921530";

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
     * @see RecordsFilesImageResource#getPdf()
     * @verifies deny page range with restricted page and reject unknown and invalid pages
     */
    @Test
    void getPdf_shouldDenyPageRangeWithRestrictedPageAndRejectUnknownAndInvalidPages() throws Exception {
        RecordImageApiChecks.assertPageRangeAccessDecided(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getPdf()
     * @verifies decide each part with the privileges of its file type
     */
    @Test
    void getPdf_shouldDecideEachPartWithThePrivilegesOfItsFileType() throws Exception {
        RecordImageApiChecks.assertPagePdfPartsDecidedByFileType(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getPdf()
     * @verifies accept only true and false as pdf source choice
     */
    @Test
    void getPdf_shouldAcceptOnlyTrueAndFalseAsPdfSourceChoice() throws Exception {
        String pdf = path(MediaTestRecords.OPEN_PI, encode(MediaTestRecords.NAME_SPACE) + "$" + encode(MediaTestRecords.NAME_TIF), PDF);
        for (String value : List.of("true", "false", "junk")) {
            Answer answer = get(getBaseUri(), pdf + "?usePdfSource=" + value);
            assertEquals(200, answer.status(), value);
            assertEquals(2, RecordImageApiChecks.pageCount(answer), value);
        }
    }

    /**
     * @see RecordsFilesImageResource#getPdf()
     * @verifies deliver every page of a page range
     */
    @Test
    void getPdf_shouldDeliverEveryPageOfAPageRange() throws Exception {
        RecordImageApiChecks.assertPageRangeContainsAllPages(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getPdf()
     * @verifies not deliver another file for a name with plus sign
     */
    @Test
    void getPdf_shouldNotDeliverAnotherFileForANameWithPlusSign() throws Exception {
        RecordImageApiChecks.assertPlusNameNotDeliveredAsLookalike(getBaseUri());
    }

    /**
     * @see RecordsFilesImageResource#getPdf()
     * @verifies pass watermark text for plus and percent encoded space
     */
    @Test
    void getPdf_shouldPassWatermarkTextForPlusAndPercentEncodedSpace() throws Exception {
        for (String name : List.of(encode(MediaTestRecords.NAME_SPACE), encodePercent(MediaTestRecords.NAME_SPACE))) {
            Answer answer = get(getBaseUri(), path(MediaTestRecords.OPEN_PI, name + "$" + encode(MediaTestRecords.NAME_TIF), PDF));
            assertEquals(200, answer.status(), name);
            assertEquals(WATERMARK_TEXT, answer.header(WatermarkTextHeaderFilter.HEADER), name);
            assertEquals(2, RecordImageApiChecks.pageCount(answer), name);
        }
    }

    /**
     * @see ViewerRecordPDFResource#getPdf()
     * @verifies deliver open record and deny restricted record
     */
    @Test
    void getPdf_shouldDeliverOpenRecordAndDenyRestrictedRecord() throws Exception {
        Answer open = get(getBaseUri(), "/records/" + OPEN_RECORD_PI + "/pdf");
        assertEquals(200, open.status());
        assertTrue(open.text().startsWith("%PDF"));
        // The client chooses the pdf source; other values are ignored
        for (String usePdfSource : List.of("true", "false", "junk")) {
            Answer withParameter = get(getBaseUri(), "/records/" + OPEN_RECORD_PI + "/pdf?usePdfSource=" + usePdfSource);
            assertEquals(200, withParameter.status(), usePdfSource);
            assertEquals(RecordImageApiChecks.pageCount(open), RecordImageApiChecks.pageCount(withParameter), usePdfSource);
        }

        Answer restricted = get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + "/pdf");
        assertEquals(403, restricted.status());
        Answer restrictedSection = get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + "/sections/LOG_0000/pdf");
        assertEquals(403, restrictedSection.status());
    }
}
