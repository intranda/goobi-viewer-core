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
package io.goobi.viewer.model.search;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.HIDDEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the CSV and Excel search export per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class SearchExportCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String HEADER_PI = "Persistent identifier";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY, ISSUE_1902_01_02, NEWSPAPER_GROUP, HIDDEN));
    }

    @BeforeEach
    void startAsAnonymousExternal() throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    private static String anonymousFinalQuery() throws Exception {
        return SearchHelper.buildFinalQuery(SearchHelper.prepareQuery("DC:" + IndexTestRecords.COLLECTION), true,
                AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL), SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
    }

    /**
     * @see SearchHelper#exportSearchAsCsv(java.io.Writer, String, String, List, List, java.util.Map, java.util.Map, Locale, int)
     * @verifies write one row per work of the final query
     */
    @Test
    void exportSearchAsCsv_shouldWriteOneRowPerWorkOfFinalQuery() throws Exception {
        StringWriter writer = new StringWriter();
        SearchHelper.exportSearchAsCsv(writer, anonymousFinalQuery(), "DC:" + IndexTestRecords.COLLECTION, List.of(), List.of(), null, null,
                Locale.ENGLISH, 0);

        List<List<String>> rows = new ArrayList<>();
        CsvMapper mapper = new CsvMapper();
        mapper.enable(CsvParser.Feature.WRAP_AS_ARRAY);
        try (MappingIterator<List<String>> it = mapper.readerFor(List.class).with(CsvSchema.emptySchema()).readValues(writer.toString())) {
            while (it.hasNext()) {
                rows.add(it.next());
            }
        }
        assertEquals(HEADER_PI, rows.get(0).get(0));
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS.size() + 1, rows.size());
        Set<String> pis = new HashSet<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            pis.add(row.get(0));
        }
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, pis);
    }

    /**
     * @see SearchHelper#exportSearchAsExcel(SXSSFWorkbook, String, String, List, List, java.util.Map, java.util.Map, Locale, int)
     * @verifies write one row per work of the final query
     */
    @Test
    void exportSearchAsExcel_shouldWriteOneRowPerWorkOfFinalQuery() throws Exception {
        byte[] content;
        try (SXSSFWorkbook wb = new SXSSFWorkbook(25); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            SearchHelper.exportSearchAsExcel(wb, anonymousFinalQuery(), "DC:" + IndexTestRecords.COLLECTION, List.of(), List.of(), null, null,
                    Locale.ENGLISH, 0);
            wb.write(out);
            content = out.toByteArray();
        }
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals("Query:", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals(HEADER_PI, sheet.getRow(1).getCell(0).getStringCellValue());
            Set<String> pis = new HashSet<>();
            for (int i = 2; i <= sheet.getLastRowNum(); i++) {
                pis.add(sheet.getRow(i).getCell(0).getStringCellValue());
            }
            assertEquals(IndexTestRecords.ANONYMOUS_WORKS.size() + 2, sheet.getLastRowNum() + 1);
            assertEquals(IndexTestRecords.ANONYMOUS_WORKS, pis);
        }
    }
}
