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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LAYOUT_TAGS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LAYOUT_TAGS_INDEX;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_NER_TAGS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.resourcebuilders.LayoutTagBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.NERBuilder;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the tag endpoints of a record answer a record the request may not list like an unknown one.
 */
class RecordResourceAccessIT extends AbstractCharacterizationRestTest {

    private static final String RESTRICTED = IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER;

    private static final String UNKNOWN = "idxtest_unbekannt";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(RESTRICTED));
    }

    private String get(String endpoint, String pi, int expectedStatus) {
        String url = urls.path(RECORDS_RECORD, endpoint).params(pi).build();
        try (Response response = target(url).request().accept(MediaType.APPLICATION_JSON).get()) {
            String entity = response.readEntity(String.class);
            assertEquals(expectedStatus, response.getStatus(), entity);
            return entity;
        }
    }

    /**
     * @see LayoutTagBuilder#getLayoutTags(String,String,Integer,Integer,int,HttpServletRequest)
     * @verifies return empty document if record may not be listed
     */
    @Test
    void getLayoutTags_shouldReturnEmptyDocumentIfRecordMayNotBeListed() {
        as(AccessScenario.SUPERUSER);
        assertEquals(RESTRICTED, new JSONObject(get(RECORDS_LAYOUT_TAGS, RESTRICTED, 200)).getString("pi"));

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        assertEquals(get(RECORDS_LAYOUT_TAGS, UNKNOWN, 200), get(RECORDS_LAYOUT_TAGS, RESTRICTED, 200));
    }

    /**
     * @see NERBuilder#getNERTags(String,String,Integer,Integer,int,HttpServletRequest)
     * @verifies return empty document if record may not be listed
     */
    @Test
    void getNERTags_shouldReturnEmptyDocumentIfRecordMayNotBeListed() {
        as(AccessScenario.SUPERUSER);
        assertEquals(RESTRICTED, new JSONObject(get(RECORDS_NER_TAGS, RESTRICTED, 200)).getString("pi"));

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        assertEquals(get(RECORDS_NER_TAGS, UNKNOWN, 200), get(RECORDS_NER_TAGS, RESTRICTED, 200));
    }

    /**
     * @see RecordResource#getLayoutTagIndex(String)
     * @verifies return 404 if record may not be listed
     */
    @Test
    void getLayoutTagIndex_shouldReturn404IfRecordMayNotBeListed() {
        as(AccessScenario.SUPERUSER);
        get(RECORDS_LAYOUT_TAGS_INDEX, RESTRICTED, 200);

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        get(RECORDS_LAYOUT_TAGS_INDEX, RESTRICTED, 404);
    }
}
