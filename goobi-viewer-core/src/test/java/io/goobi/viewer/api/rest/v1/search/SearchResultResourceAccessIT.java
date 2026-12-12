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
package io.goobi.viewer.api.rest.v1.search;

import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH;
import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH_EXPORT_FORMAT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH_EXPORT_XML;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the search export exports the works the requester may download, also when the query matches a section of such a work that the
 * requester may list but not download.
 */
class SearchResultResourceAccessIT extends AbstractCharacterizationRestTest {

    /** Matches a restricted section of each of the two works; the licensed user may list both sections and download neither. */
    private static final String SECTION_QUERY = "DEFAULT:(siegel)";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN_WORK_RESTRICTED_CHAPTER, RESTRICTED_WORK_OPEN_CHAPTER));
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies export downloadable work found through a section the user may list but not download
     */
    @Test
    void getSearchResultsAsFormat_shouldExportDownloadableWorkFoundThroughASectionTheUserMayListButNotDownload() {
        as(AccessScenario.USER_LICENSED);
        try (Response response = target(urls.path(SEARCH, SEARCH_EXPORT_FORMAT).params("csv").build()).queryParam("query", SECTION_QUERY)
                .request()
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            assertTrue(entity.contains(OPEN_WORK_RESTRICTED_CHAPTER), entity);
            assertFalse(entity.contains(RESTRICTED_WORK_OPEN_CHAPTER), entity);
        }
    }

    /**
     * @see SearchResultResource#getSearchResultsAsXml(String, String, int)
     * @verifies export downloadable work found through a section the user may list but not download
     */
    @Test
    void getSearchResultsAsXml_shouldExportDownloadableWorkFoundThroughASectionTheUserMayListButNotDownload() {
        as(AccessScenario.USER_LICENSED);
        try (Response response = target(urls.path(SEARCH, SEARCH_EXPORT_XML).build()).queryParam("query", SECTION_QUERY).request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            assertTrue(entity.contains(OPEN_WORK_RESTRICTED_CHAPTER), entity);
            assertFalse(entity.contains(RESTRICTED_WORK_OPEN_CHAPTER), entity);
        }
    }
}
