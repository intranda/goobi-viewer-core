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
package io.goobi.viewer.api.rest.v1;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LIST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RSS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH;
import static io.goobi.viewer.api.rest.v1.ApiUrls.SEARCH_EXPORT_FORMAT;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.records.RSSResource;
import io.goobi.viewer.api.rest.v1.records.RecordsListResource;
import io.goobi.viewer.api.rest.v1.search.SearchResultResource;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks the sort parameters of the REST endpoints that list records: plain index fields are sorted by, function sorts are answered with 400
 * without repeating the input.
 */
class SortParameterInputIT extends AbstractCharacterizationRestTest {

    private static final String TWO_OPEN_WORKS_QUERY = "PI:(" + OPEN + " OR " + RANK_TITLE + ")";
    private static final String FUNCTION_SORT = "exists(query({!join from=PI_TOPSTRUCT to=PI v='MD_TITLE:Siegel'}))";
    private static final Pattern RSS_RECORD = Pattern.compile("/object/([^/]+)/");

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, RANK_TITLE));
    }

    /**
     * Sends a GET request with the query and the given further parameter, both URL-encoded, and returns status and body.
     */
    private String[] get(String path, String parameter, String value) {
        StringBuilder sb = new StringBuilder(target(path).getUri().toString()).append("?query=")
                .append(URLEncoder.encode(TWO_OPEN_WORKS_QUERY, StandardCharsets.UTF_8));
        if (parameter != null) {
            sb.append('&').append(parameter).append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        }
        try (Response response = client().target(URI.create(sb.toString())).request().get()) {
            return new String[] { String.valueOf(response.getStatus()), response.readEntity(String.class) };
        }
    }

    private static void assertRejected(String[] answer) {
        assertEquals("400", answer[0], answer[1]);
        assertTrue(answer[1].contains("Query syntax not allowed"), answer[1]);
        assertFalse(answer[1].contains("MD_TITLE"), answer[1]);
    }

    private static List<String> rssRecords(String body) {
        List<String> pis = new ArrayList<>();
        Matcher m = RSS_RECORD.matcher(body);
        while (m.find()) {
            if (!pis.contains(m.group(1))) {
                pis.add(m.group(1));
            }
        }
        return pis;
    }

    /**
     * @see RSSResource#getRssFeed(String, String, Integer, String, String, String, Boolean)
     * @verifies sort by date created by default
     */
    @Test
    void getRssFeed_shouldSortByDateCreatedByDefault() {
        String[] byDefault = get(urls.path(RECORDS_RSS).build(), null, null);
        String[] byDateCreated = get(urls.path(RECORDS_RSS).build(), "sortField", "DATECREATED");
        assertEquals("200", byDefault[0], byDefault[1]);
        assertEquals("200", byDateCreated[0], byDateCreated[1]);
        assertEquals(2, rssRecords(byDefault[1]).size(), byDefault[1]);
        assertEquals(rssRecords(byDateCreated[1]), rssRecords(byDefault[1]));
        String[] byLanguageField = get(urls.path(RECORDS_RSS).build(), "sortField", "SORT_TITLE_LANG_DE");
        assertEquals("200", byLanguageField[0], byLanguageField[1]);
        String[] byRelevance = get(urls.path(RECORDS_RSS).build(), "sortField", "");
        assertEquals("200", byRelevance[0], byRelevance[1]);
    }

    /**
     * @see RSSResource#getRssFeed(String, String, Integer, String, String, String, Boolean)
     * @verifies reject function sort
     */
    @Test
    void getRssFeed_shouldRejectFunctionSort() {
        assertRejected(get(urls.path(RECORDS_RSS).build(), "sortField", FUNCTION_SORT));
        assertRejected(get(urls.path(RECORDS_RSS).build(), "sortField", "MD_NOT_IN_INDEX"));
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies reject function sort
     */
    @Test
    void listManifests_shouldRejectFunctionSort() {
        assertRejected(get(urls.path(RECORDS_LIST).build(), "sort", FUNCTION_SORT + " desc"));
        assertRejected(get(urls.path(RECORDS_LIST).build(), "sort", "SORT_TITLE desc,docfreq(FULLTEXT,'x') asc"));
        for (String sort : List.of("SORT_TITLE desc,PI asc", "RANDOM", "random_4711", "DATECREATED")) {
            String[] answer = get(urls.path(RECORDS_LIST).build(), "sort", sort);
            assertEquals("200", answer[0], sort + ": " + answer[1]);
        }
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies answer a sort the index cannot run with the same fixed message
     */
    @Test
    void listManifests_shouldAnswerASortTheIndexCannotRunWithTheSameFixedMessage() {
        // A known but multi-valued field passes the sort check; the index refuses to sort by it
        String[] answer = get(urls.path(RECORDS_LIST).build(), "sort", "MD_TITLE");
        assertEquals("400", answer[0], answer[1]);
        assertTrue(answer[1].contains("Invalid query parameters"), answer[1]);
        assertFalse(answer[1].contains("MD_TITLE"), answer[1]);
        assertFalse(answer[1].contains("multi"), answer[1]);
    }

    /**
     * @see SearchResultResource#getSearchResultsAsFormat(String, String, String, String, int, int, String)
     * @verifies reject function sort
     */
    @Test
    void getSearchResultsAsFormat_shouldRejectFunctionSort() {
        String path = urls.path(SEARCH, SEARCH_EXPORT_FORMAT).params("csv").build();
        assertRejected(get(path, "sortString", FUNCTION_SORT));
        assertRejected(get(path, "sortString", "SORT_YEARPUBLISH;" + FUNCTION_SORT));
        String[] answer = get(path, "sortString", "!SORT_YEARPUBLISH;SORT_TITLE");
        assertEquals("200", answer[0], answer[1]);
    }
}
