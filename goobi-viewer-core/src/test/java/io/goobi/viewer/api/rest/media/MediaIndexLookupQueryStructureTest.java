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
package io.goobi.viewer.api.rest.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrSearchIndex;

/**
 * Pins the structure of the Solr requests built by {@link MediaIndexLookup} without a running Solr.
 */
class MediaIndexLookupQueryStructureTest {

    private static final String PI = "evil\"}{!term f=PI_TOPSTRUCT}${x}$pi";
    private static final String NAME = "bad\"}{!bool should=$f1}${x}$fn.txt";
    private static final String BASE_NAME = "bad\"}{!prefix f=FILENAME}${x}$bn";
    /** Parameters that may carry client values; everything else must be built from constants only. */
    private static final Set<String> VALUE_PARAMS = Set.of("pi", "fn", "altofn", "gthumb", "gthumbp", "bn", "order", "logid");
    /** Numbered parameters that carry the path form <code>&lt;folder&gt;/&lt;pi&gt;/&lt;name&gt;</code> of a client requested file. */
    private static final Pattern PATH_VALUE_PARAM = Pattern.compile("a?pfv\\d+");

    private SolrSearchIndex index;
    private MediaIndexLookup lookup;

    @BeforeEach
    void setUp() throws Exception {
        index = mock(SolrSearchIndex.class);
        when(index.searchWithLocalParams(ArgumentMatchers.any(SolrQuery.class))).thenReturn(new SolrDocumentList());
        lookup = new MediaIndexLookup(index);
    }

    static Stream<MediaFileKind> indexedKinds() {
        return Stream.of(MediaFileKind.values()).filter(MediaFileKind::indexed);
    }

    private static void putPathValues(Map<String, String> expected, String paramPrefix, MediaFileKind kind, String name) {
        List<String> folders =
                kind.folderNames(DataManager.getInstance().getConfiguration()).stream().filter(StringUtils::isNotBlank).distinct().toList();
        for (int i = 0; i < folders.size(); i++) {
            expected.put(paramPrefix + (i + 1), folders.get(i) + "/" + PI + "/" + name);
        }
    }

    private SolrQuery capturedQuery() throws Exception {
        ArgumentCaptor<SolrQuery> captor = ArgumentCaptor.forClass(SolrQuery.class);
        verify(index).searchWithLocalParams(captor.capture());
        return captor.getValue();
    }

    /**
     * Checks that client values occur only in value parameters, that the main query is not cached and that every filter query that refers
     * to a parameter is not cached.
     */
    private static void assertStructure(SolrQuery query, Map<String, String> expectedValues, String... clientValues) {
        assertEquals(MediaIndexLookup.MAIN_QUERY, query.getQuery());
        assertTrue(query.getQuery().startsWith("{!cache=false}"));
        for (String param : query.getParameterNames()) {
            if (VALUE_PARAMS.contains(param) || PATH_VALUE_PARAM.matcher(param).matches()) {
                continue;
            }
            for (String value : query.getParams(param)) {
                for (String clientValue : clientValues) {
                    assertFalse(value.contains(clientValue), param + " contains a client value: " + value);
                }
                assertFalse(value.contains("${"), param + " contains a macro: " + value);
            }
        }
        for (String param : VALUE_PARAMS) {
            assertEquals(expectedValues.get(param), query.get(param), param);
        }
        for (String param : query.getParameterNames()) {
            if (PATH_VALUE_PARAM.matcher(param).matches()) {
                assertEquals(expectedValues.get(param), query.get(param), param);
            }
        }
        for (Map.Entry<String, String> entry : expectedValues.entrySet()) {
            if (PATH_VALUE_PARAM.matcher(entry.getKey()).matches()) {
                assertEquals(entry.getValue(), query.get(entry.getKey()), entry.getKey());
            }
        }
        assertNotNull(query.getFilterQueries());
        for (String fq : query.getFilterQueries()) {
            assertTrue(fq.startsWith("{!"), fq);
            if (fq.contains("$")) {
                assertTrue(fq.matches("^\\{!\\w+ cache=false .*"), "filter query referring to a parameter is cached: " + fq);
            }
        }
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies pass client values only as value parameters
     */
    @ParameterizedTest
    @MethodSource("indexedKinds")
    void find_shouldPassClientValuesOnlyAsValueParameters(MediaFileKind kind) throws Exception {
        for (boolean thumbnailRequest : new boolean[] { false, true }) {
            setUp();
            lookup.find(PI, kind, NAME, thumbnailRequest);
            SolrQuery query = capturedQuery();

            String altoName = kind == MediaFileKind.PLAINTEXT ? NAME.substring(0, NAME.length() - ".txt".length()) + ".xml" : null;
            String groupThumbnail = kind == MediaFileKind.PAGE_IMAGE ? PI + "/" + NAME : null;
            Map<String, String> expected = new HashMap<>();
            expected.put("pi", PI);
            expected.put("fn", NAME);
            expected.put("altofn", altoName);
            expected.put("gthumb", groupThumbnail);
            if (kind == MediaFileKind.ALTO || kind == MediaFileKind.PLAINTEXT) {
                putPathValues(expected, "pfv", kind, NAME);
            }
            if (altoName != null) {
                putPathValues(expected, "apfv", MediaFileKind.ALTO, altoName);
            }
            assertStructure(query, expected, PI, NAME, "evil", "bad");
            assertEquals(String.valueOf(MediaIndexLookup.MAX_HITS + 1), query.get("rows"));
            for (String field : kind.indexFields()) {
                assertTrue(query.get("fl").contains(field), field);
            }
            if (kind != MediaFileKind.PAGE_IMAGE) {
                assertNull(query.get("grp"));
                assertNull(query.get("wthumb"));
            } else {
                assertEquals(thumbnailRequest, query.get("wthumb") != null);
            }
        }
    }

    /**
     * @see MediaIndexLookup#findFileNameByOrder(String, int)
     * @verifies pass client values only as value parameters
     */
    @Test
    void findFileNameByOrder_shouldPassClientValuesOnlyAsValueParameters() throws Exception {
        lookup.findFileNameByOrder(PI, 4711);
        SolrQuery query = capturedQuery();
        assertStructure(query, Map.of("pi", PI, "order", "4711"), PI, "evil", "4711");
    }

    /**
     * @see MediaIndexLookup#hasStructureElement(String, String)
     * @verifies pass client values only as value parameters
     */
    @Test
    void hasStructureElement_shouldPassClientValuesOnlyAsValueParameters() throws Exception {
        String logId = "LOG\"}{!term f=PI}${x}$logid";
        lookup.hasStructureElement(PI, logId);
        SolrQuery query = capturedQuery();
        assertStructure(query, Map.of("pi", PI, "logid", logId), PI, logId, "evil");
    }

    /**
     * @see MediaIndexLookup#findFileNameByBaseName(String, String)
     * @verifies pass client values only as value parameters
     */
    @Test
    void findFileNameByBaseName_shouldPassClientValuesOnlyAsValueParameters() throws Exception {
        lookup.findFileNameByBaseName(PI, BASE_NAME);
        SolrQuery query = capturedQuery();
        assertStructure(query, Map.of("pi", PI, "bn", BASE_NAME + "."), PI, BASE_NAME, "evil", "bad");
        assertEquals(String.valueOf(MediaIndexLookup.BASE_NAME_MAX_HITS), query.get("rows"));
    }

    /**
     * @see MediaIndexLookup#findRecordFileDocuments(String)
     * @verifies pass client values only as value parameters
     */
    @Test
    void findRecordFileDocuments_shouldPassClientValuesOnlyAsValueParameters() throws Exception {
        lookup.findRecordFileDocuments(PI);
        SolrQuery query = capturedQuery();
        Map<String, String> expected = new HashMap<>();
        expected.put("pi", PI);
        expected.put("gthumbp", PI + "/");
        assertStructure(query, expected, PI, "evil");
        assertEquals(String.valueOf(MediaIndexLookup.RECORD_FILES_MAX_HITS + 1), query.get("rows"));
        assertTrue(query.get("fl").contains("FILENAME*"));
    }

    /**
     * @see MediaIndexLookup#findRecordFieldValue(String, String)
     * @verifies pass client values only as value parameters
     */
    @Test
    void findRecordFieldValue_shouldPassClientValuesOnlyAsValueParameters() throws Exception {
        assertThrows(MediaFileNotFoundException.class, () -> lookup.findRecordFieldValue(PI, "FILENAME_MEI"));
        SolrQuery query = capturedQuery();
        assertStructure(query, Map.of("pi", PI), PI, "evil");
        assertEquals("1", query.get("rows"));
    }
}
