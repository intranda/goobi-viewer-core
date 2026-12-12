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
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.ws.rs.core.Response;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the configured maximum of result rows ({@code webapi.maxResultRows}) also bounds the field-mapped search export.
 */
class SearchResultExportLimitIT extends AbstractCharacterizationRestTest {

    private static final String CONFIG_MAX_RESULT_ROWS = "webapi.maxResultRows";
    private static final String COLLECTION_QUERY = "DC:" + IndexTestRecords.COLLECTION;
    private static final int MAX_RESULT_ROWS = 2;
    /** Rows of the Excel export before the first hit: the query row and the title row. */
    private static final int EXCEL_HEADER_ROWS = 2;
    private static final Pattern XML_DOC = Pattern.compile("<doc>");

    private int originalMaxResultRows;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    @BeforeEach
    void limitResultRows() {
        originalMaxResultRows = DataManager.getInstance().getConfiguration().getWebApiMaxResultRows();
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_MAX_RESULT_ROWS, MAX_RESULT_ROWS);
    }

    @AfterEach
    void restoreResultRows() {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_MAX_RESULT_ROWS, originalMaxResultRows);
    }

    private int xmlDocCount() {
        try (Response response = target(urls.path(SEARCH, SEARCH_EXPORT_XML).build()).queryParam("query", COLLECTION_QUERY)
                .queryParam("rows", IndexTestRecords.ANONYMOUS_WORKS.size())
                .request()
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            Matcher matcher = XML_DOC.matcher(entity);
            int docs = 0;
            while (matcher.find()) {
                docs++;
            }
            return docs;
        }
    }

    private static List<List<String>> csvDataRows(String csv) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        CsvMapper mapper = new CsvMapper();
        mapper.enable(CsvParser.Feature.WRAP_AS_ARRAY);
        try (MappingIterator<List<String>> it = mapper.readerFor(List.class).with(CsvSchema.emptySchema()).readValues(csv)) {
            while (it.hasNext()) {
                rows.add(it.next());
            }
        }
        assertEquals("Persistent identifier", rows.get(0).get(0));
        return rows.subList(1, rows.size());
    }

    private byte[] export(String format) {
        try (Response response = target(urls.path(SEARCH, SEARCH_EXPORT_FORMAT).params(format).build()).queryParam("query", COLLECTION_QUERY)
                .request()
                .get()) {
            byte[] entity = response.readEntity(byte[].class);
            assertEquals(200, response.getStatus(), format);
            return entity;
        }
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies limit field mapped export to configured maximum rows
     */
    @Test
    void getSearchResultsAsFormat_shouldLimitFieldMappedExportToConfiguredMaximumRows() throws IOException {
        assertTrue(IndexTestRecords.ANONYMOUS_WORKS.size() > MAX_RESULT_ROWS);
        assertEquals(MAX_RESULT_ROWS, xmlDocCount());

        assertEquals(MAX_RESULT_ROWS, csvDataRows(new String(export("csv"), StandardCharsets.UTF_8)).size());

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(export("excel")))) {
            assertEquals(MAX_RESULT_ROWS + EXCEL_HEADER_ROWS, wb.getSheetAt(0).getPhysicalNumberOfRows());
        }
    }
}
