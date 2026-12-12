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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CHANGES;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import jakarta.ws.rs.core.Response;

import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the change discovery endpoint accepts filters only from its allowlisted grammar (terms, phrases and ranges on index fields,
 * wildcards, {@code +}/{@code -} signs, {@code AND}, {@code OR}, {@code NOT}, parentheses) and answers any other filter with 400.
 *
 * <p>The configured filter value of the collection is the allowed control. A field filter on {@link IndexTestRecords#IP_ONLY} is either
 * rejected or answered without any activity of that work, because the anonymous request may not list it.
 */
class ChangeDiscoveryFilterIT extends AbstractCharacterizationRestTest {

    private static final String ALLOWED_FILTER = "DC:" + IndexTestRecords.COLLECTION;
    private static final String ABSENT_PI = "idxtest_nicht_vorhanden";
    private static final String BLOCK_JOIN_FILTER = "{!child of='*:* -PI:%1$s'}+PI:%1$s";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY));
    }

    /**
     * Answer of the endpoint.
     *
     * @param status HTTP status
     * @param entity response body
     */
    record Answer(int status, String entity) {
    }

    private Answer get(String filter) {
        try (Response response = target(urls.path(RECORDS_CHANGES).build()).queryParam("filter", "{filter}")
                .resolveTemplate("filter", filter)
                .request()
                .get()) {
            return new Answer(response.getStatus(), response.readEntity(String.class));
        }
    }

    private int status(String filter) {
        return get(filter).status();
    }

    /**
     * @see ChangeDiscoveryResource#getAllChanges(String, String)
     * @verifies reject filter outside allowlist
     */
    @Test
    void getAllChanges_shouldRejectFilterOutsideAllowlist() {
        assertEquals(200, status(ALLOWED_FILTER));

        assertEquals(400, status(String.format(BLOCK_JOIN_FILTER, IP_ONLY)));
        assertEquals(400, status(String.format(BLOCK_JOIN_FILTER, ABSENT_PI)));
        Answer fieldFilter = get("PI:" + IP_ONLY);
        assertTrue(fieldFilter.status() == 400
                || fieldFilter.status() == 200 && new JSONObject(fieldFilter.entity()).getInt("totalItems") == 0,
                "status " + fieldFilter.status());
    }

    /**
     * @see ChangeDiscoveryResource#getAllChanges(String, String)
     * @verifies answer filter with parentheses without server error
     */
    @Test
    void getAllChanges_shouldAnswerFilterWithParenthesesWithoutServerError() {
        Answer answer = get(ALLOWED_FILTER + " AND (DOCSTRCT:monograph OR DC:x{y})");
        assertEquals(200, answer.status(), answer.entity());
        String first = new JSONObject(answer.entity()).getJSONObject("first").getString("id");
        assertTrue(first.contains("filter="), first);
    }
}
