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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RSS;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_04;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_04_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the RSS feed endpoint, using the synthetic index test records.
 */
@Tag("characterization")
class RSSResourceCharacterizationIT extends AbstractCharacterizationRestTest {

    private static final Pattern OBJECT_LINK = Pattern.compile("/object/([^/]+)/");

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01, ISSUE_1902_01_02));
    }

    /**
     * @see RSSResource#getRssFeed(String, String, Integer, String, String, String, Boolean)
     * @verifies contain accessible works only
     */
    @Test
    void getRssFeed_shouldContainAccessibleWorksOnly() throws IOException, ParserConfigurationException, SAXException {
        try (Response response = target(urls.path(RECORDS_RSS).build()).queryParam("query", "DC:idxtest.zeitung").request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            Document document = DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder()
                    .parse(new InputSource(new StringReader(entity)));
            NodeList items = document.getElementsByTagName("item");
            List<String> pis = new ArrayList<>();
            for (int i = 0; i < items.getLength(); i++) {
                String link = ((Element) items.item(i)).getElementsByTagName("link").item(0).getTextContent();
                Matcher matcher = OBJECT_LINK.matcher(link);
                assertTrue(matcher.find(), link);
                pis.add(matcher.group(1));
            }
            assertEquals(3, pis.size());
            assertEquals(Set.of(ISSUE_1901_03_01, ISSUE_1901_03_04, ISSUE_1901_04_01), new HashSet<>(pis));
        }
    }
}
