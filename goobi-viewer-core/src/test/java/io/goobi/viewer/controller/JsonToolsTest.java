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
package io.goobi.viewer.controller;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.json.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.solr.SolrConstants;

class JsonToolsTest extends AbstractDatabaseAndSolrEnabledTest {

    private static final String PI = PI_KLEIUNIV;

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractDatabaseAndSolrEnabledTest.setUpClass();
    }

    /**
     * @verifies add all metadata
     */
    @Test
    void getRecordJsonObject_shouldAddAllMetadata() throws Exception {
        String rootUrl = "http://localhost:8080/viewer";
        QueryResponse response = DataManager.getInstance().getSearchIndex().search(SolrConstants.PI + ":" + PI, 0, 1, null, null, null);
        Assertions.assertFalse(response.getResults().isEmpty(), "Required Solr document not found in index: " + PI);
        SolrDocument doc = response.getResults().get(0);
        JSONObject json = JsonTools.getRecordJsonObject(doc, rootUrl, BeanUtils.getImageDeliveryBean().getThumbs());
        Assertions.assertNotNull(json);
        Assertions.assertTrue(json.has("id"));
        Assertions.assertEquals(PI, json.get("id"));
        Assertions.assertEquals(doc.getFieldValue(SolrConstants.TITLE), json.get("title"));
        Assertions.assertEquals(doc.getFieldValue(SolrConstants.DATECREATED), json.get("dateCreated"));
        //        Assertions.assertEquals(doc.getFieldValues("MD_PERSON_UNTOKENIZED"), json.get("personList"));
        Assertions.assertEquals(doc.getFieldValue(SolrConstants.DC), json.get("collection"));
        // URL root depends on the current config state and may vary, so only compare the args
        String thumbnailUrl = (String) json.get("thumbnailUrl");
        Assertions.assertTrue(thumbnailUrl
                .contains("records/" + PI + "/files/images/" + doc.getFieldValue(SolrConstants.THUMBNAIL) + "/full/!100,120/0/default.jpg"),
                "Thumbnail url was: " + ((String) json.get("thumbnailUrl")));
        // URL root depends on the current config state and may variate, so only compare the args
        Assertions.assertTrue(((String) json.get("mediumimage"))
                .contains("records/" + PI + "/files/images/" + doc.getFieldValue(SolrConstants.THUMBNAIL) + "/full/!600,500/0/default.jpg"),
                "Image url was " + thumbnailUrl);
        Assertions.assertEquals(rootUrl + "/" + PageType.viewObject.getName() + "/" + PI + "/", json.get("url"));
        //        Assertions.assertEquals(doc.getFieldValue(SolrConstants._CALENDAR_YEAR), json.get("date"));
    }

    /**
     * @see JsonTools#formatVersionString(String)
     * @verifies concatenate application version build date and git revision from JSON into single line
     */
    @Test
    void formatVersionString_shouldConcatenateApplicationVersionBuildDateAndGitRevisionFromJSONIntoSingleLine() {
        Assertions.assertEquals("goobi-viewer-core 1337 2020-06-30 abcdefg",
                JsonTools.formatVersionString(
                        "{\"application\": \"goobi-viewer-core\", \"version\": \"1337\", \"build-date\": \"2020-06-30\", \"git-revision\": \"abcdefg\"}"));
    }

    /**
     * @see JsonTools#formatVersionString(String)
     * @verifies return notAvailableKey if json invalid
     */
    @Test
    void formatVersionString_shouldReturnNotAvailableKeyIfJsonInvalid() {
        Assertions.assertEquals("admin__dashboard_versions_not_available", JsonTools.formatVersionString("not json"));
    }

    /**
     * @see JsonTools#shortFormatVersionString(String)
     * @verifies return version and git revision in short format from JSON
     */
    @Test
    void shortFormatVersionString_shouldReturnVersionAndGitRevisionInShortFormatFromJSON() {
        Assertions.assertEquals("1337 (abcdefg)",
                JsonTools.shortFormatVersionString(
                        "{\"application\": \"goobi-viewer-core\", \"version\": \"1337\", \"build-date\": \"2020-06-30\", \"git-revision\": \"abcdefg\"}"));
    }

    /**
     * @see JsonTools#shortFormatVersionString(String)
     * @verifies return notAvailableKey if json invalid
     */
    @Test
    void shortFormatVersionString_shouldReturnNotAvailableKeyIfJsonInvalid() {
        Assertions.assertEquals("admin__dashboard_versions_not_available", JsonTools.shortFormatVersionString("not json"));
    }

    /**
     * @verifies map Solr fields and constant values to JSON object according to field mapping config
     */
    @Test
    void createJsonObjectFromSolrDoc_shouldMapSolrFieldsAndConstantValuesToJSONObjectAccordingToFieldMappingConfig() {
        SolrDocument doc = new SolrDocument();
        doc.addField("MD_FOO", "foo");
        doc.addField("MD_BAR", "bar");

        List<Map<String, String>> fields = new ArrayList<>();
        fields.add(new HashMap<>());
        fields.get(0).put("jsonField", "field1");
        fields.get(0).put("solrField", "MD_FOO");
        fields.add(new HashMap<>());
        fields.get(1).put("jsonField", "field2");
        fields.get(1).put("solrField", "MD_BAR");
        fields.add(new HashMap<>());
        fields.get(2).put("jsonField", "field3");
        fields.get(2).put("constantValue", "baz");

        JSONObject jsonObj = JsonTools.createJsonObjectFromSolrDoc(doc, fields);
        Assertions.assertNotNull(jsonObj);
        Assertions.assertEquals("foo", jsonObj.get("field1"));
        Assertions.assertEquals("bar", jsonObj.get("field2"));
        Assertions.assertEquals("baz", jsonObj.get("field3"));
    }

    /**
     * @verifies throw IllegalArgumentException if args missing
     */
    @Test
    void createJsonObjectFromSolrDoc_shouldThrowIllegalArgumentExceptionIfArgsMissing() {
        List<Map<String, String>> fields = new ArrayList<>();
        Exception e = Assertions.assertThrows(IllegalArgumentException.class, () -> JsonTools.createJsonObjectFromSolrDoc(null, fields));
        Assertions.assertEquals("doc may not be null", e.getMessage());

        SolrDocument doc = new SolrDocument();
        e = Assertions.assertThrows(IllegalArgumentException.class, () -> JsonTools.createJsonObjectFromSolrDoc(doc, null));
        Assertions.assertEquals("fields may not be null", e.getMessage());
    }

    /**
     * @verifies return gotcha for given input
     */
    @Test
    void getNestedValue_shouldReturnGotchaForGivenInput() {
        String directlyInObject = "{\"a\": {\"b\":\"c\"}, \"d\": \"e\", \"catch\": \"gotcha\", \"f\": \"g\"}";
        String inSubObject = "{\"a\": {\"b\":\"c\"}, \"d\": \"e\", \"h\": {\"catch\": \"gotcha\"}, \"f\": \"g\"}";
        String inArray = "{\"a\": {\"b\":\"c\"}, \"d\": \"e\", \"h\": [{\"j\": \"k\"}, {\"catch\": \"gotcha\"}], \"f\": \"g\"}";
        String inObjectInArray =
                "{\"a\": {\"b\":\"c\"}, \"d\": \"e\", \"h\": { \"i\": [{\"j\": \"k\"}, {\"catch\": \"gotcha\"}], \"l\": \"m\"}, \"f\": \"g\"}";
        Assertions.assertEquals("gotcha", JsonTools.getNestedValue(new JSONObject(directlyInObject), "catch"));
        Assertions.assertEquals("gotcha", JsonTools.getNestedValue(new JSONObject(inSubObject), "catch"));
        Assertions.assertEquals("gotcha", JsonTools.getNestedValue(new JSONObject(inArray), "catch"));
        Assertions.assertEquals("gotcha", JsonTools.getNestedValue(new JSONObject(inObjectInArray), "catch"));

    }

    /**
     * @see JsonTools#escapeForScriptElement(String)
     * @verifies escape markup characters
     */
    @Test
    void escapeForScriptElement_shouldEscapeMarkupCharacters() {
        String escaped = JsonTools.escapeForScriptElement("{\"id\":\"</script><script>a&&b</script>\"}");
        Assertions.assertEquals("{\"id\":\"\\u003c/script\\u003e\\u003cscript\\u003ea\\u0026\\u0026b\\u003c/script\\u003e\"}", escaped);
        // Still the same JSON value after parsing
        Assertions.assertEquals("</script><script>a&&b</script>", new JSONObject(escaped).getString("id"));
    }

    /**
     * @see JsonTools#escapeForScriptElement(String)
     * @verifies escape line and paragraph separators
     */
    @Test
    void escapeForScriptElement_shouldEscapeLineAndParagraphSeparators() {
        Assertions.assertEquals("{\"id\":\"a\\u2028b\\u2029c\"}", JsonTools.escapeForScriptElement("{\"id\":\"a\u2028b\u2029c\"}"));
    }

    /**
     * @see JsonTools#escapeForScriptElement(String)
     * @verifies leave other content unchanged
     */
    @Test
    void escapeForScriptElement_shouldLeaveOtherContentUnchanged() {
        String json = "{\"messageId\":\"17\",\"profile\":\"invalidRequest\",\"text\":\"Ä \\\"quoted\\\" / \\\\\"}";
        Assertions.assertEquals(json, JsonTools.escapeForScriptElement(json));
        Assertions.assertEquals("", JsonTools.escapeForScriptElement(""));
    }

    /**
     * @see JsonTools#escapeForScriptElement(String)
     * @verifies return null if json is null
     */
    @Test
    void escapeForScriptElement_shouldReturnNullIfJsonIsNull() {
        Assertions.assertNull(JsonTools.escapeForScriptElement(null));
    }
}
