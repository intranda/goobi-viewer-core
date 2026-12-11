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
package io.goobi.viewer.api.rest.v1.records;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LIST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LIST_JSON;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_FULLTEXT;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the record list endpoints, using the synthetic index test records.
 */
@Tag("characterization")
class RecordsListResourceCharacterizationIT extends AbstractCharacterizationRestTest {

    private static final String COLLECTION_QUERY = "DC:" + IndexTestRecords.COLLECTION;
    private static final String COLLECTION_WORKS_QUERY = "+" + COLLECTION_QUERY + " +ISWORK:true";
    private static final String EXISTING_RECORD = "1542262786708";
    private static final String EXISTING_RECORD_SUBTHEME = "subtheme2";
    private static final Pattern MANIFEST_ID = Pattern.compile("/records/([^/]+)/manifest/");

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(
                List.of(OPEN, RANK_TITLE, RANK_FULLTEXT, ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01, EXISTING_RECORD));
    }

    /**
     * Returns the identifiers of the manifests listed for the given parameters, in response order.
     */
    private List<String> listPis(String query, Integer first, Integer rows, String start, String end, String subtheme, String sort) {
        WebTarget target = target(urls.path(RECORDS_LIST).build()).queryParam("query", query);
        if (first != null) {
            target = target.queryParam("first", first);
        }
        if (rows != null) {
            target = target.queryParam("rows", rows);
        }
        if (start != null) {
            target = target.queryParam("start", start);
        }
        if (end != null) {
            target = target.queryParam("end", end);
        }
        if (subtheme != null) {
            target = target.queryParam("subtheme", subtheme);
        }
        if (sort != null) {
            target = target.queryParam("sort", sort);
        }
        try (Response response = target.request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            JSONArray items = new JSONObject(entity).getJSONArray("orderedItems");
            List<String> pis = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                Matcher matcher = MANIFEST_ID.matcher(items.getJSONObject(i).getString("@id"));
                assertTrue(matcher.find(), items.getJSONObject(i).getString("@id"));
                pis.add(matcher.group(1));
            }
            return pis;
        }
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies list accessible works with first rows and sort
     */
    @Test
    void listManifests_shouldListAccessibleWorksWithFirstRowsAndSort() {
        List<String> all = listPis(COLLECTION_WORKS_QUERY, 0, 100, null, null, null, "SORT_TITLE");
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, new HashSet<>(all));
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS.size(), all.size());

        List<String> firstPage = listPis(COLLECTION_WORKS_QUERY, 0, 3, null, null, null, "SORT_TITLE");
        assertEquals(3, firstPage.size());
        assertEquals(ISSUE_1901_04_01, firstPage.get(0));
        assertEquals(Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04), new HashSet<>(firstPage.subList(1, 3)));

        List<String> rest = listPis(COLLECTION_WORKS_QUERY, 3, 3, null, null, null, "SORT_TITLE");
        assertEquals(List.of(OPEN, RANK_FULLTEXT, RANK_TITLE), rest);

        List<String> union = new ArrayList<>(firstPage);
        union.addAll(rest);
        assertEquals(all.size(), union.size());
        assertEquals(IndexTestRecords.ANONYMOUS_WORKS, new HashSet<>(union));
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies respect start and end date
     */
    @Test
    void listManifests_shouldRespectStartAndEndDate() {
        assertEquals(Set.of(OPEN, RANK_TITLE, RANK_FULLTEXT), new HashSet<>(listPis(COLLECTION_QUERY, 0, 100, "1880", "1892", null, null)));
        assertEquals(List.of(OPEN), listPis(COLLECTION_QUERY, 0, 100, "1880", "1888", null, null));
        assertEquals(Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01),
                new HashSet<>(listPis(COLLECTION_QUERY, 0, 100, "1900", null, null, null)));
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies filter by subtheme
     */
    @Test
    void listManifests_shouldFilterBySubtheme() {
        String query = "PI:(" + EXISTING_RECORD + " OR " + OPEN + ")";
        assertEquals(Set.of(EXISTING_RECORD, OPEN), new HashSet<>(listPis(query, 0, 100, null, null, null, null)));
        List<String> filtered = listPis(query, 0, 100, null, null, EXISTING_RECORD_SUBTHEME, null);
        assertTrue(filtered.contains(EXISTING_RECORD));
        assertFalse(filtered.contains(OPEN));
    }

    /**
     * @see RecordsListResource#getRecordMetadataAsJson(String)
     * @verifies render configured template
     */
    @Test
    void getRecordMetadataAsJson_shouldRenderConfiguredTemplate() {
        try (Response response = target(urls.path(RECORDS_LIST, RECORDS_LIST_JSON).params("idxtest").build()).request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            JSONArray array = new JSONArray(entity);
            Set<String> pis = new HashSet<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.getJSONObject(i);
                assertEquals(Set.of("identifier", "title"), object.keySet());
                pis.add(object.getString("identifier"));
                if (OPEN.equals(object.getString("identifier"))) {
                    assertEquals("Beispielhafte Abhandlung über das Moor und seine Pfade", object.getString("title"));
                }
            }
            assertEquals(IndexTestRecords.ANONYMOUS_WORKS, pis);
            assertEquals(IndexTestRecords.ANONYMOUS_WORKS.size(), array.length());
        }
    }
}
