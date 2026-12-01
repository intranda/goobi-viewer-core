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
package io.goobi.viewer.controller.imaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.solr.SolrConstants;

class WatermarkHandlerTest extends AbstractDatabaseAndSolrEnabledTest {

    private Configuration config;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(List.of(SolrConstants.DC)).when(config).getWatermarkIdField();
        Mockito.doReturn(true).when(config).isWatermarkTextConfigurationEnabled();
        Mockito.doReturn(List.of(WatermarkHandler.WATERMARK_TEXT_TYPE_PURL)).when(config).getWatermarkTextConfiguration();
    }

    /**
     * @see WatermarkHandler#getFooterParameters(String, String)
     * @verifies return footer id of record and watermark text of page
     */
    @Test
    void getFooterParameters_shouldReturnFooterIdOfRecordAndWatermarkTextOfPage() throws Exception {
        Map<String, String> parameters =
                new WatermarkHandler(config, "https://viewer.example.org").getFooterParameters(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_TIF);
        assertEquals("mediatest", parameters.get(WatermarkHandler.PARAM_WATERMARK_ID));
        int order = MediaTestRecords.OPEN_PAGE_NAMES.indexOf(MediaTestRecords.NAME_TIF) + 1;
        assertEquals("https://viewer.example.org/" + PageType.viewImage.getName() + "/" + MediaTestRecords.OPEN_PI + "/" + order + "/",
                parameters.get(WatermarkHandler.PARAM_WATERMARK_TEXT));
    }

    /**
     * @see WatermarkHandler#getFooterParameters(String, String)
     * @verifies return empty map for unknown record
     */
    @Test
    void getFooterParameters_shouldReturnEmptyMapForUnknownRecord() throws Exception {
        assertTrue(new WatermarkHandler(config, "https://viewer.example.org").getFooterParameters("mediatest_unknown", "x.jpg").isEmpty());
    }
}
