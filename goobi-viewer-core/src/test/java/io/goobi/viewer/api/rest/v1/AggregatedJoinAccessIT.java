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
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LIST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RSS;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import io.goobi.viewer.api.rest.model.RecordsRequestParameters;
import io.goobi.viewer.api.rest.v1.index.IndexResource;
import io.goobi.viewer.api.rest.v1.records.RSSResource;
import io.goobi.viewer.api.rest.v1.records.RecordsListResource;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that aggregated queries list only works the request may list, regardless of the access conditions of their sections.
 */
class AggregatedJoinAccessIT extends AbstractCharacterizationRestTest {

    private static final String MIXED_QUERY = "DC:" + IndexTestRecords.COLLECTION_MIXED;
    private static final int MAX_COUNT = 50;
    private static final Pattern OBJECT_LINK = Pattern.compile("/object/([^/]+)/");
    private static final Pattern MANIFEST_ID = Pattern.compile("/records/([^/]+)/manifest/");

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN_WORK_RESTRICTED_CHAPTER, RESTRICTED_WORK_OPEN_CHAPTER));
    }

    private Set<String> indexQueryPis() {
        RecordsRequestParameters params = new RecordsRequestParameters();
        params.setQuery(MIXED_QUERY);
        params.setCount(MAX_COUNT);
        params.setIncludeChildHits(true);
        params.setResultFields(List.of(SolrConstants.PI, SolrConstants.PI_TOPSTRUCT));
        try (Response response = target(urls.path(INDEX, INDEX_QUERY).build())
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .post(Entity.entity(params, MediaType.APPLICATION_JSON))) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            JSONArray docs = new JSONObject(entity).getJSONArray("docs");
            Set<String> pis = new HashSet<>();
            for (int i = 0; i < docs.length(); i++) {
                pis.add(docs.getJSONObject(i).getString(SolrConstants.PI));
            }
            return pis;
        }
    }

    private Set<String> rssPis() throws IOException, ParserConfigurationException, SAXException {
        try (Response response = target(urls.path(RECORDS_RSS).build()).queryParam("query", MIXED_QUERY).request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(entity)));
            NodeList items = document.getElementsByTagName("item");
            Set<String> pis = new HashSet<>();
            for (int i = 0; i < items.getLength(); i++) {
                String link = ((Element) items.item(i)).getElementsByTagName("link").item(0).getTextContent();
                Matcher matcher = OBJECT_LINK.matcher(link);
                assertTrue(matcher.find(), link);
                pis.add(matcher.group(1));
            }
            return pis;
        }
    }

    private Set<String> manifestPis() {
        try (Response response = target(urls.path(RECORDS_LIST).build()).queryParam("query", MIXED_QUERY).queryParam("rows", MAX_COUNT)
                .request()
                .get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            JSONArray items = new JSONObject(entity).getJSONArray("orderedItems");
            Set<String> pis = new HashSet<>();
            for (int i = 0; i < items.length(); i++) {
                Matcher matcher = MANIFEST_ID.matcher(items.getJSONObject(i).getString("@id"));
                assertTrue(matcher.find(), items.getJSONObject(i).getString("@id"));
                pis.add(matcher.group(1));
            }
            return pis;
        }
    }

    /**
     * @see IndexResource#getRecordsForQuery(RecordsRequestParameters)
     * @verifies not return inaccessible work with open section
     */
    @Test
    void getRecordsForQuery_shouldNotReturnInaccessibleWorkWithOpenSection() {
        as(AccessScenario.SUPERUSER);
        assertTrue(indexQueryPis().contains(RESTRICTED_WORK_OPEN_CHAPTER));

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        Set<String> pis = indexQueryPis();
        assertTrue(pis.contains(OPEN_WORK_RESTRICTED_CHAPTER), pis.toString());
        assertFalse(pis.contains(RESTRICTED_WORK_OPEN_CHAPTER), pis.toString());
    }

    /**
     * @see RSSResource#getRssFeed(String, String, Integer, String, String, String, Boolean)
     * @verifies not contain inaccessible work with open section
     */
    @Test
    void getRssFeed_shouldNotContainInaccessibleWorkWithOpenSection() throws IOException, ParserConfigurationException, SAXException {
        as(AccessScenario.SUPERUSER);
        assertTrue(rssPis().contains(RESTRICTED_WORK_OPEN_CHAPTER));

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        Set<String> pis = rssPis();
        assertTrue(pis.contains(OPEN_WORK_RESTRICTED_CHAPTER), pis.toString());
        assertFalse(pis.contains(RESTRICTED_WORK_OPEN_CHAPTER), pis.toString());
    }

    /**
     * @see RecordsListResource#listManifests(String, Integer, Integer, String, String, String, String)
     * @verifies not list inaccessible work with open section
     */
    @Test
    void listManifests_shouldNotListInaccessibleWorkWithOpenSection() {
        as(AccessScenario.SUPERUSER);
        assertTrue(manifestPis().contains(RESTRICTED_WORK_OPEN_CHAPTER));

        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
        Set<String> pis = manifestPis();
        assertTrue(pis.contains(OPEN_WORK_RESTRICTED_CHAPTER), pis.toString());
        assertFalse(pis.contains(RESTRICTED_WORK_OPEN_CHAPTER), pis.toString());
    }
}
