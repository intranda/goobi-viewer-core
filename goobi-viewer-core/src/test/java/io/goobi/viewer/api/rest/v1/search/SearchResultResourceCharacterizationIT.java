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
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_FULLTEXT;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the search result export endpoints per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
class SearchResultResourceCharacterizationIT extends AbstractCharacterizationRestTest {

    private static final String COLLECTION_QUERY = "DC:" + IndexTestRecords.COLLECTION;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY, ISSUE_1901_03_02, ISSUE_1902_01_02, NEWSPAPER_GROUP));
    }

    private Response export(String format, String query, String sortString) {
        WebTarget target = target(urls.path(SEARCH, SEARCH_EXPORT_FORMAT).params(format).build()).queryParam("query", query);
        if (!sortString.isEmpty()) {
            target = target.queryParam("sortString", sortString);
        }
        return target.request().get();
    }

    /**
     * Returns the data rows of a CSV export with the header row first.
     */
    private static List<List<String>> parseCsv(String csv) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        CsvMapper mapper = new CsvMapper();
        mapper.enable(CsvParser.Feature.WRAP_AS_ARRAY);
        try (MappingIterator<List<String>> it = mapper.readerFor(List.class).with(CsvSchema.emptySchema()).readValues(csv)) {
            while (it.hasNext()) {
                rows.add(it.next());
            }
        }
        return rows;
    }

    private List<String> csvPis(String query, String sortString) throws IOException {
        try (Response response = export("csv", query, sortString)) {
            assertEquals(200, response.getStatus());
            List<List<String>> rows = parseCsv(response.readEntity(String.class));
            assertEquals("Persistent identifier", rows.get(0).get(0));
            List<String> pis = new ArrayList<>();
            for (List<String> row : rows.subList(1, rows.size())) {
                pis.add(row.get(0));
            }
            return pis;
        }
    }

    /**
     * Asserts the ascending title order; the issues of 1 and 4 March 1901 share one sort title, so their relative order is open.
     */
    private static void assertSortedByTitle(List<String> ascending) {
        assertEquals(ISSUE_1901_04_01, ascending.get(0));
        assertEquals(Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04), new HashSet<>(ascending.subList(1, 3)));
        assertEquals(List.of(OPEN, RANK_FULLTEXT, RANK_TITLE), ascending.subList(3, 6));
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies export accessible works sorted asc and desc
     */
    @Test
    void getSearchResultsAsFormat_shouldExportAccessibleWorksSortedAscAndDesc() throws Exception {
        List<String> ascending = csvPis(COLLECTION_QUERY, "SORT_TITLE");
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, new HashSet<>(ascending));
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS.size(), ascending.size());
        assertSortedByTitle(ascending);
        List<String> descending = csvPis(COLLECTION_QUERY, "!SORT_TITLE");
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, new HashSet<>(descending));
        assertSortedByTitle(descending.reversed());
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies export all listable works for superuser
     */
    @Test
    void getSearchResultsAsFormat_shouldExportAllListableWorksForSuperuser() throws Exception {
        as(AccessScenario.SUPERUSER);
        List<String> pis = csvPis(COLLECTION_QUERY, "SORT_TITLE");
        assertEquals(IndexTestRecords.expectedWorks(AccessScenario.SUPERUSER), new HashSet<>(pis));
        assertEquals(pis.size(), new HashSet<>(pis).size());
        assertFalse(pis.contains(IndexTestRecords.HIDDEN));
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies return 403 when matching records are listable but not downloadable
     */
    @Test
    void getSearchResultsAsFormat_shouldReturn403WhenMatchingRecordsAreListableButNotDownloadable() throws Exception {
        as(AccessScenario.USER_LICENSED);
        try (Response response = export("csv", "PI:" + ISSUE_1901_03_02, "")) {
            assertEquals(403, response.getStatus());
        }
        assertTrue(csvPis("PI:" + OPEN, "").contains(OPEN));
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies export only works the user may list and download
     */
    @Test
    void getSearchResultsAsFormat_shouldExportOnlyWorksTheUserMayListAndDownload() throws Exception {
        as(AccessScenario.USER_LICENSED);
        List<String> pis = csvPis(COLLECTION_QUERY, "SORT_TITLE");
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, new HashSet<>(pis));
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS.size(), pis.size());
        assertEquals(List.of(OPEN), csvPis("PI:(mediatest_restricted OR " + OPEN + ")", ""));
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies export only header row when no listable record matches
     */
    @Test
    void getSearchResultsAsFormat_shouldExportOnlyHeaderRowWhenNoListableRecordMatches() throws Exception {
        assertEquals(List.of(), csvPis("PI:" + ISSUE_1902_01_02, ""));
        assertEquals(List.of(OPEN), csvPis("PI:" + OPEN, ""));
    }

    /**
     * @see SearchResultResource#getSearchResultsAsXml(String, String, int)
     * @verifies export accessible works only
     */
    @Test
    void getSearchResultsAsXml_shouldExportAccessibleWorksOnly() throws IOException, ParserConfigurationException, SAXException {
        try (Response response = target(urls.path(SEARCH, SEARCH_EXPORT_XML).build()).queryParam("query", COLLECTION_QUERY).request().get()) {
            assertEquals(200, response.getStatus());
            assertEquals(IndexTestRecords.ANONYMOUS_WORKS, xmlPis(response.readEntity(String.class)));
        }
    }

    private static Set<String> xmlPis(String xml) throws IOException, ParserConfigurationException, SAXException {
        Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        Set<String> pis = new HashSet<>();
        NodeList strings = document.getElementsByTagName("str");
        for (int i = 0; i < strings.getLength(); i++) {
            Element str = (Element) strings.item(i);
            if ("PI".equals(str.getAttribute("name"))) {
                pis.add(str.getTextContent());
            }
        }
        return pis;
    }
}
