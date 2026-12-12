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
package io.goobi.viewer.api.rest.v1.statistics.index;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the index statistics endpoints accept the signed filters that CMS chart components store and reject filters outside the
 * grammar of {@link io.goobi.viewer.solr.access.FilterInput}.
 */
class IndexStatisticsFilterIT extends AbstractCharacterizationRestTest {

    private static final String PUBLICATION_TYPES = "/statistics/index/publication-types";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    private Response get(String filter) {
        // Percent-encoded by hand: a literal plus sign in a query string is decoded as a space
        return target(urls.path(PUBLICATION_TYPES).build()).queryParam("lang", "en")
                .queryParam("filter", URLEncoder.encode(filter, StandardCharsets.UTF_8).replace("+", "%20"))
                .request()
                .get();
    }

    /**
     * @see IndexStatisticsResource#getPublicationTypes(String, String)
     * @verifies accept stored chart filter in the grammar
     */
    @Test
    void getPublicationTypes_shouldAcceptStoredChartFilterInTheGrammar() {
        try (Response response = get("+DC:" + IndexTestRecords.COLLECTION + " -DOCSTRCT:volume")) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            new JSONArray(entity);
        }
        try (Response response = get("{!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE")) {
            assertEquals(400, response.getStatus());
        }
    }
}
