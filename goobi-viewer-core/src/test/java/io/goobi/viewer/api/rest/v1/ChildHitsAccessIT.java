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

import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX;
import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEX_QUERY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_CHAPTER_LOGID;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_PAGE_3_CHAPTER_LOGID;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_OPEN_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import io.goobi.viewer.api.rest.v1.index.IndexResource;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that child hits are filtered by their own access condition, so only sections the request may list are returned as child hits.
 *
 * <p>The query matches the open and the restricted chapter of the work, so the work itself is a legitimate hit and only its children are
 * under test. The restricted chapter of {@link IndexTestRecords#OPEN_WORK_RESTRICTED_CHAPTER} is {@code LOG_0002} with pages 3 and 4.
 */
class ChildHitsAccessIT extends AbstractCharacterizationRestTest {

    // LOG_0002 is the chapter holding pages 3 and 4; in OPEN_WORK_RESTRICTED_CHAPTER it carries a licence restriction
    private static final String RESTRICTED_CHAPTER_LOGID = OPEN_PAGE_3_CHAPTER_LOGID;
    private static final String BOTH_CHAPTERS_QUERY =
            "FULLTEXT:(" + TOKEN_OPEN_CHAPTER + " OR " + TOKEN_RESTRICTED_CHAPTER_OF_OPEN_WORK + ")";
    private static final int MAX_COUNT = 50;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN_WORK_RESTRICTED_CHAPTER));
    }

    private JSONArray childrenOfWork() {
        RecordsRequestParameters params = new RecordsRequestParameters();
        params.setQuery(BOTH_CHAPTERS_QUERY);
        params.setCount(MAX_COUNT);
        params.setIncludeChildHits(true);
        params.setResultFields(List.of(SolrConstants.PI, SolrConstants.PI_TOPSTRUCT, SolrConstants.DOCTYPE, SolrConstants.LOGID,
                SolrConstants.ORDER));
        try (Response response = target(urls.path(INDEX, INDEX_QUERY).build())
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.entity(params, MediaType.APPLICATION_JSON))) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            JSONArray docs = new JSONObject(entity).getJSONArray("docs");
            for (int i = 0; i < docs.length(); i++) {
                JSONObject doc = docs.getJSONObject(i);
                if (OPEN_WORK_RESTRICTED_CHAPTER.equals(doc.getString(SolrConstants.PI))) {
                    return doc.optJSONArray("children", new JSONArray());
                }
            }
            throw new AssertionError("Work missing: " + docs);
        }
    }

    private static Set<String> logIds(JSONArray children) {
        Set<String> logIds = new TreeSet<>();
        for (int i = 0; i < children.length(); i++) {
            logIds.add(children.getJSONObject(i).optString(SolrConstants.LOGID));
        }
        return logIds;
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies not return inaccessible children
     */
    @Test
    void getRecordsForQuery_shouldNotReturnInaccessibleChildren() {
        as(AccessScenario.SUPERUSER);
        assertTrue(logIds(childrenOfWork()).contains(RESTRICTED_CHAPTER_LOGID));

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        Set<String> logIds = logIds(childrenOfWork());
        assertTrue(logIds.contains(OPEN_CHAPTER_LOGID), logIds.toString());
        assertFalse(logIds.contains(RESTRICTED_CHAPTER_LOGID), logIds.toString());
    }
}
