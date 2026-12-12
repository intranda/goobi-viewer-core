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
package io.goobi.viewer.solr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.MultiLanguageMetadataValue;
import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.viewer.StringPair;

class SolrToolsIT extends AbstractSolrEnabledTest {

    /**
     * @verifies return all fields in the given doc except page urns
     */
    @Test
    void getFieldValueMap_shouldReturnAllFieldsInTheGivenDocExceptPageUrns() throws Exception {
        SolrDocument doc = DataManager.getInstance().getSearchIndex().getFirstDoc(SolrConstants.PI + ":" + PI_KLEIUNIV, null);
        Assertions.assertNotNull(doc);
        Map<String, List<String>> fieldValueMap = SolrTools.getFieldValueMap(doc);
        Assertions.assertTrue(fieldValueMap.containsKey(SolrConstants.PI_TOPSTRUCT));
        Assertions.assertTrue(fieldValueMap.containsKey(SolrConstants.MIMETYPE));
        Assertions.assertFalse(fieldValueMap.containsKey(SolrConstants.IMAGEURN_OAI));
        Assertions.assertFalse(fieldValueMap.containsKey("PAGEURNS"));
    }

    /**
     * @verifies return all values for the given field
     */
    @Test
    void getMetadataValues_shouldReturnAllValuesForTheGivenField() throws Exception {
        SolrDocument doc = DataManager.getInstance().getSearchIndex().getFirstDoc(SolrConstants.PI + ":AC13451894", null);
        Assertions.assertNotNull(doc);
        List<String> values = SolrTools.getMetadataValues(doc, "MD_CREATOR");
        Assertions.assertTrue(values.size() >= 2);
    }

    /**
     * @verifies return date field values as ISO 8601 formatted strings
     */
    @Test
    void getMetadataValues_shouldReturnDateFieldValuesAsISO8601FormattedStrings() {
        SolrDocument doc = new SolrDocument();
        LocalDateTime ldt = LocalDateTime.of(2025, 03, 06, 17, 20, 30);
        doc.addField(SolrConstants.DATE_PUBLICRELEASEDATE, DateTools.convertLocalDateTimeToDateViaInstant(ldt, false));
        List<String> values = SolrTools.getMetadataValues(doc, SolrConstants.DATE_PUBLICRELEASEDATE);
        Assertions.assertEquals(1, values.size());
        Assertions.assertEquals("2025-03-06T17:20:30", values.get(0));
    }

    /**
     * @verifies not return null as string if value is null
     */
    @Test
    void getSingleFieldStringValue_shouldNotReturnNullAsStringIfValueIsNull() {
        SolrDocument doc = new SolrDocument();
        Assertions.assertNull(SolrTools.getSingleFieldStringValue(doc, "MD_NOSUCHFIELD"));
    }

    /**
     * @see SolrTools#getSingleFieldStringValue(SolrDocument,String)
     * @verifies convert numeric field value to its string representation
     */
    @Test
    void getSingleFieldStringValue_shouldConvertNumericFieldValueToItsStringRepresentation() {
        SolrDocument doc = new SolrDocument();
        doc.addField("NUM", 1337);
        assertEquals("1337", SolrTools.getSingleFieldStringValue(doc, "NUM"));
    }

    /**
     * @see SolrTools#getAsInt(Object)
     * @verifies return int value correctly
     */
    @Test
    void getAsInt_shouldReturnIntValueCorrectly() {
        // Passing an Integer object should return the same value
        assertEquals(Integer.valueOf(42), SolrTools.getAsInt(42));
        assertEquals(Integer.valueOf(0), SolrTools.getAsInt(0));
        assertEquals(Integer.valueOf(-7), SolrTools.getAsInt(-7));
        Assertions.assertNull(SolrTools.getAsInt(null));
    }

    /**
     * @see SolrTools#getAsInt(Object)
     * @verifies parse int from string correctly
     */
    @Test
    void getAsInt_shouldParseIntFromStringCorrectly() {
        // Passing a String representation should be parsed to Integer
        assertEquals(Integer.valueOf(123), SolrTools.getAsInt("123"));
        assertEquals(Integer.valueOf(-99), SolrTools.getAsInt("-99"));
        // Non-numeric string should return null
        Assertions.assertNull(SolrTools.getAsInt("abc"));
    }

    /**
     * @see SolrTools#getAsLong(Object)
     * @verifies return long value correctly
     */
    @Test
    void getAsLong_shouldReturnLongValueCorrectly() {
        // Passing a Long object should return the same value
        assertEquals(Long.valueOf(42L), SolrTools.getAsLong(42L));
        assertEquals(Long.valueOf(0L), SolrTools.getAsLong(0L));
        assertEquals(Long.valueOf(-7L), SolrTools.getAsLong(-7L));
        Assertions.assertNull(SolrTools.getAsLong(null));
    }

    /**
     * @see SolrTools#getAsLong(Object)
     * @verifies parse long from string correctly
     */
    @Test
    void getAsLong_shouldParseLongFromStringCorrectly() {
        // Passing a String representation should be parsed to Long
        assertEquals(Long.valueOf(123L), SolrTools.getAsLong("123"));
        assertEquals(Long.valueOf(-99L), SolrTools.getAsLong("-99"));
        // Non-numeric string should return null
        Assertions.assertNull(SolrTools.getAsLong("abc"));
    }

    /**
     * @see SolrTools#getSolrSortFieldsAsList(String,String,String)
     * @verifies split multiple sort fields with directions and default to asc when direction omitted
     */
    @Test
    void getSolrSortFieldsAsList_shouldSplitMultipleSortFieldsWithDirectionsAndDefaultToAscWhenDirectionOmitted() {
        List<StringPair> result = SolrTools.getSolrSortFieldsAsList("SORT_A; SORT_B, desc;SORT_C,asc", ";", ",");
        Assertions.assertNotNull(result);
        assertEquals(3, result.size());
        assertEquals("SORT_A", result.get(0).getOne());
        assertEquals("asc", result.get(0).getTwo());
        assertEquals("SORT_B", result.get(1).getOne());
        assertEquals("desc", result.get(1).getTwo());
        assertEquals("SORT_C", result.get(2).getOne());
        assertEquals("asc", result.get(2).getTwo());
    }

    /**
     * @see SolrTools#getSolrSortFieldsAsList(String,String,String)
     * @verifies parse single sort field with direction and trim surrounding whitespace
     */
    @Test
    void getSolrSortFieldsAsList_shouldParseSingleSortFieldWithDirectionAndTrimSurroundingWhitespace() {
        List<StringPair> result = SolrTools.getSolrSortFieldsAsList("SORT_A , desc ", ";", ",");
        Assertions.assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("SORT_A", result.get(0).getOne());
        assertEquals("desc", result.get(0).getTwo());
    }

    /**
     * @see SolrTools#getSolrSortFieldsAsList(String,String,String)
     * @verifies throw IllegalArgumentException if solrSortFields is null
     */
    @Test
    void getSolrSortFieldsAsList_shouldThrowIllegalArgumentExceptionIfSolrSortFieldsIsNull() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> SolrTools.getSolrSortFieldsAsList(null, ";", ","));
    }

    /**
     * @see SolrTools#getSolrSortFieldsAsList(String,String,String)
     * @verifies throw IllegalArgumentException if splitFieldsBy is null
     */
    @Test
    void getSolrSortFieldsAsList_shouldThrowIllegalArgumentExceptionIfSplitFieldsByIsNull() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> SolrTools.getSolrSortFieldsAsList("bla,blup", null, ","));
    }

    /**
     * @see SolrTools#getSolrSortFieldsAsList(String,String,String)
     * @verifies throw IllegalArgumentException if splitNameOrderBy is null
     */
    @Test
    void getSolrSortFieldsAsList_shouldThrowIllegalArgumentExceptionIfSplitNameOrderByIsNull() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> SolrTools.getSolrSortFieldsAsList("bla,blup", ";", null));
    }

    /**
     * @verifies return correct value for docsctrct docs
     */
    @Test
    void isHasImages_shouldReturnCorrectValueForDocsctrctDocs() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.THUMBNAIL, "foo.jpg");
        Assertions.assertTrue(SolrTools.isHasImages(doc));
    }

    /**
     * @verifies return correct value for page docs
     */
    @Test
    void isHasImages_shouldReturnCorrectValueForPageDocs() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.FILENAME, "foo.jpg");
        Assertions.assertTrue(SolrTools.isHasImages(doc));
        doc.setField(SolrConstants.FILENAME, "foo.txt");
        Assertions.assertFalse(SolrTools.isHasImages(doc));
    }

    /**
     * @verifies return correct value for iiif manifests in file name
     */
    @Test
    void isHasImages_shouldReturnCorrectValueForIiifManifestsInFileName() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.THUMBNAIL, "https://example.com/iiif/2/foo.jpg/info.json");
        Assertions.assertTrue(SolrTools.isHasImages(doc));
    }

    /**
     * @verifies return collection with 1 element
     * @see SolrTools#getMetadataValuesForLanguage(SolrDocument, String)
     */
    @Test
    void getMetadataValuesForLanguage_shouldReturnCollectionWith1Element() {
        SolrDocument doc = new SolrDocument();
        doc.addField("field_A", "value_A");
        doc.addField("field_B_LANG_EN", "field_B_en");
        doc.addField("field_B_LANG_DE", "field_B_de");
        doc.addField("field_B_LANG_EN", "field_B_en_2");

        Map<String, List<String>> mapA = SolrTools.getMetadataValuesForLanguage(doc, "field_A");
        assertEquals(1, mapA.size());
        assertEquals(1, mapA.get(MultiLanguageMetadataValue.DEFAULT_LANGUAGE).size());
        assertEquals("value_A", mapA.get(MultiLanguageMetadataValue.DEFAULT_LANGUAGE).get(0));

        Map<String, List<String>> mapB = SolrTools.getMetadataValuesForLanguage(doc, "field_B");
        assertEquals(2, mapB.size());
        assertEquals(2, mapB.get("en").size());
        assertEquals(1, mapB.get("de").size());
        assertEquals("field_B_de", mapB.get("de").get(0));
        assertEquals("field_B_en", mapB.get("en").get(0));
        assertEquals("field_B_en_2", mapB.get("en").get(1));
    }

    /**
     * @verifies return 2 for given input
     * @see SolrTools#getMultiLanguageFieldValueMap(SolrDocument)
     */
    @Test
    void getMultiLanguageFieldValueMap_shouldReturn2ForGivenInput() {
        SolrDocument doc = new SolrDocument();
        doc.addField("field_A", "value_A");
        doc.addField("field_B", "value_B");
        doc.addField("field_B_LANG_EN", "field_B_en");
        doc.addField("field_B_LANG_DE", "field_B_de");
        doc.addField("field_B_LANG_EN", "field_B_en_2");

        Map<String, List<IMetadataValue>> map = SolrTools.getMultiLanguageFieldValueMap(doc);
        assertEquals(2, map.keySet().size());
        assertEquals("value_A", map.get("field_A").get(0).getValue().get());
        assertEquals("value_B", map.get("field_B").get(0).getValue().get());
        assertEquals("field_B_de", map.get("field_B").get(0).getValue("de").get());
        assertEquals("field_B_en", map.get("field_B").get(0).getValue("en").get());
        assertEquals("field_B_en_2", map.get("field_B").get(1).getValue("en").get());

        assertEquals("value_B", map.get("field_B").get(0).getValue("fr").orElse(map.get("field_B").get(0).getValue().orElse("")));
    }

    /**
     * @see SolrTools#getAvailableValuesForField(String,String)
     * @verifies return all existing values for the given field
     */
    @Test
    void getAvailableValuesForField_shouldReturnAllExistingValuesForTheGivenField() throws Exception {
        List<String> values = SolrTools.getAvailableValuesForField("MD_YEARPUBLISH", SolrConstants.ISWORK + ":true");
        Assertions.assertFalse(values.isEmpty());
    }

    /**
     * @see SolrTools#getAvailableValuesForField(String, String)
     * @verifies return all entire values
     */
    @Test
    void getAvailableValuesForField_shouldReturnAllEntireValues() throws Exception {
        List<String> values = SolrTools.getAvailableValuesForField("MD_PLACEPUBLISH", SolrConstants.ISWORK + ":true");
        Assertions.assertFalse(values.isEmpty());
        Assertions.assertTrue(values.contains("Innenaufnahme im Atelier"));
    }

    /**
     * @see SolrTools#getExistingSubthemes()
     * @verifies return correct values
     */
    @Test
    void getExistingSubthemes_shouldReturnCorrectValues() throws Exception {
        List<String> result = SolrTools.getExistingSubthemes();
        assertEquals(2, result.size());
        Assertions.assertTrue(result.contains("subtheme1"));
        Assertions.assertTrue(result.contains("subtheme2"));
    }

    /**
     * @see SolrTools#extractExceptionMessageHtmlTitle(String)
     * @verifies return empty string if exceptionMessage empty
     */
    @Test
    void extractExceptionMessageHtmlTitle_shouldReturnEmptyStringIfExceptionMessageEmpty() {
        assertEquals("", SolrTools.extractExceptionMessageHtmlTitle(null));
    }

    /**
     * @see SolrTools#extractExceptionMessageHtmlTitle(String)
     * @verifies return exceptionMessage if no pattern match found
     */
    @Test
    void extractExceptionMessageHtmlTitle_shouldReturnExceptionMessageIfNoPatternMatchFound() {
        String html = "<html><head></head><body><h1>foo</h1></body</html>";
        assertEquals(html, SolrTools.extractExceptionMessageHtmlTitle(html));
    }

    /**
     * @see SolrTools#extractExceptionMessageHtmlTitle(String)
     * @verifies extract text between title tags from HTML string
     */
    @Test
    void extractExceptionMessageHtmlTitle_shouldExtractTextBetweenTitleTagsFromHTMLString() {
        String html = "<html><head><title>foo bar</title></head><body><h1>foo</h1></body</html>";
        assertEquals("foo bar", SolrTools.extractExceptionMessageHtmlTitle(html));
    }

    /**
     * @verifies return expected value for given input
     * @see SolrTools#escapeSpecialCharacters(String)
     */
    @Test
    void escapeSpecialCharacters_shouldReturnExpectedValueForGivenInput() {
        assertEquals("x\\\"\\>\\<svG onLoad=alert\\(\\\"Hello_XSS_World\\\"\\)\\>",
                SolrTools.escapeSpecialCharacters("x\"><svG onLoad=alert(\"Hello_XSS_World\")>"));
        assertEquals("x\\\"\\>\\<svG onLoad=alert\\(\\\"Hello_XSS_World\\\"\\)\\>",
                SolrTools.escapeSpecialCharacters("x\\\"\\>\\<svG onLoad=alert\\(\\\"Hello_XSS_World\\\"\\)\\>"));
        assertEquals(null, SolrTools.escapeSpecialCharacters(null));
        assertEquals("LOG_0004", SolrTools.escapeSpecialCharacters("LOG_0004"));
    }

    /**
     * @verifies return expected value for given input
     * @see SolrTools#unescapeSpecialCharacters(String)
     */
    @Test
    void unescapeSpecialCharacters_shouldReturnExpectedValueForGivenInput() {
        assertEquals("x\"><svG onLoad=alert(\"Hello_XSS_World\")>",
                SolrTools.unescapeSpecialCharacters("x\\\"\\>\\<svG onLoad=alert\\(\\\"Hello_XSS_World\\\"\\)\\>"));
        assertEquals("x\"><svG onLoad=alert(\"Hello_XSS_World\")>",
                SolrTools.unescapeSpecialCharacters("x\"><svG onLoad=alert(\"Hello_XSS_World\")>"));
        assertEquals(null, SolrTools.unescapeSpecialCharacters(null));
        assertEquals("LOG_0004", SolrTools.unescapeSpecialCharacters("LOG_0004"));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies remove brace pairs
     */
    @Test
    void cleanUpQuery_shouldRemoveBracePairs() {
        assertEquals("foo:bar", SolrTools.cleanUpQuery("{foo:bar}"));
    }

    /**
     * @verifies return true for known syntax error messages
     * @see SolrTools#isQuerySyntaxError(Exception)
     */
    @Test
    void isQuerySyntaxError_shouldReturnTrueForKnownSyntaxErrorMessages() {
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("org.apache.solr.search.SyntaxError: Cannot parse 'foo'")));
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("Cannot parse 'bar' at position 5")));
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("Invalid Number: abc")));
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("undefined field 'UNKNOWN_FIELD'")));
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("field can't be found: MISSING")));
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("can not sort on multivalued field")));
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("'rows' parameter cannot be negative")));
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("expected ']' at position 175")));
        assertTrue(SolrTools.isQuerySyntaxError(new Exception("SyntaxError in query")));
    }

    /**
     * @verifies return false for non syntax errors
     * @see SolrTools#isQuerySyntaxError(Exception)
     */
    @Test
    void isQuerySyntaxError_shouldReturnFalseForNonSyntaxErrors() {
        assertFalse(SolrTools.isQuerySyntaxError(new Exception("Server refused connection")));
        assertFalse(SolrTools.isQuerySyntaxError(new Exception("IOException occured when talking to server")));
        // SolrJ reports a response that was cut off (e.g. by a socket timeout) as "parsing error"; that is not a query syntax problem
        assertFalse(SolrTools.isQuerySyntaxError(
                new Exception("Error from server at http://localhost:8983/solr/current/select: parsing error")));
        assertFalse(SolrTools.isQuerySyntaxError(new Exception((String) null)));
        assertFalse(SolrTools.isQuerySyntaxError(new Exception("")));
    }

    /**
     * @see SolrTools#isQuerySyntaxError(Exception)
     * @verifies return true for syntax error of the cause
     */
    @Test
    void isQuerySyntaxError_shouldReturnTrueForSyntaxErrorOfTheCause() {
        assertTrue(SolrTools.isQuerySyntaxError(new PresentationException("Bad query.", new Exception("org.apache.solr.search.SyntaxError: x"))));
        assertFalse(SolrTools.isQuerySyntaxError(new PresentationException("Bad query.", new Exception("Server refused connection"))));
    }

    /**
     * @see SolrTools#isUndefinedFieldError(Exception)
     * @verifies return true for undefined field of the cause
     */
    @Test
    void isUndefinedFieldError_shouldReturnTrueForUndefinedFieldOfTheCause() {
        assertTrue(SolrTools.isUndefinedFieldError(new PresentationException("Bad query.", new Exception("undefined field MD_X"))));
        assertTrue(SolrTools.isUndefinedFieldError(new Exception("field can't be found: MD_X")));
        assertFalse(SolrTools.isUndefinedFieldError(new PresentationException("Bad query.", new Exception("Cannot parse"))));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies keep join parameter
     */
    @Test
    void cleanUpQuery_shouldKeepJoinParameter() {
        assertEquals("{!join from=PI_TOPSTRUCT to=PI}foo:bar", SolrTools.cleanUpQuery("{!join from=PI_TOPSTRUCT to=PI}foo:bar"));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies remove archive node join parameter
     */
    @Test
    void cleanUpQuery_shouldRemoveArchiveNodeJoinParameter() {
        String query = "{!join from=EAD_NODE_ID to=EAD_NODE_ID}+PI_TOPSTRUCT:\"foo\" +DOCTYPE:ARCHIVE";
        assertEquals("+PI_TOPSTRUCT:\"foo\" +DOCTYPE:ARCHIVE", SolrTools.cleanUpQuery(query));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies keep single braces
     */
    @Test
    void cleanUpQuery_shouldKeepSingleBraces() {
        assertEquals("\\{u.a.", SolrTools.cleanUpQuery("\\{u.a."));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies preserve nested solr local params
     */
    @Test
    void cleanUpQuery_shouldPreserveNestedSolrLocalParams() {
        // SearchQueryItem.generateQuery() emits a nested IDDOC→IDDOC_OWNER join inside the
        // PI_TOPSTRUCT→PI wrapper when a CALENDAR_DAY range is combined with a text search.
        // The previous greedy regex stripped the inner closing brace and turned the query
        // into a near-match-all; this test pins the fix.
        String query =
                "+(_query_:\"{!join from=PI_TOPSTRUCT to=PI}+(+((+(GROUPID_NEWSPAPER:\\\"000476564\\\")"
                        + " +(FULLTEXT:(abschied)) +(YEARMONTHDAY:[18780801 TO 18780831]"
                        + " _query_:\\\"{!join from=IDDOC to=IDDOC_OWNER}YEARMONTHDAY:[18780801 TO 18780831]\\\"))))\")"
                        + " -BOOL_HIDE:true";
        assertEquals(query, SolrTools.cleanUpQuery(query));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies not double wrap already wrapped join parameter
     */
    @Test
    void cleanUpQuery_shouldNotDoubleWrapAlreadyWrappedJoinParameter() {
        // Repeated calls to cleanUpQuery() must be idempotent — the wrapping step has to
        // skip tokens that are already surrounded by braces, otherwise we'd turn
        // "{!join from=PI_TOPSTRUCT to=PI}" into "{{!join from=PI_TOPSTRUCT to=PI}}".
        String query = "{!join from=PI_TOPSTRUCT to=PI}foo:bar";
        assertEquals(query, SolrTools.cleanUpQuery(SolrTools.cleanUpQuery(query)));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies strip single brace local param
     */
    @Test
    void cleanUpQuery_shouldStripSingleBraceLocalParam() {
        assertEquals("QUERY", SolrTools.cleanUpQuery("{!parent which=\"ISWORK:true\"}QUERY"));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies strip double brace local param
     */
    @Test
    void cleanUpQuery_shouldStripDoubleBraceLocalParam() {
        assertEquals("QUERY", SolrTools.cleanUpQuery("{{!parent which=\"ISWORK:true\"}}QUERY"));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies strip double wrapped block join injection
     */
    @Test
    void cleanUpQuery_shouldStripBlockJoinInjection() {
        // Double-wrap of a whitelisted pattern is still an injection — only the exact single-brace
        // form is allowed through.
        assertEquals("foo", SolrTools.cleanUpQuery("{{!join from=PI_TOPSTRUCT to=PI}}foo"));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies keep terms local param
     */
    @Test
    void cleanUpQuery_shouldKeepTermsLocalParam() {
        String query = "{!terms f=PI_TOPSTRUCT}id1,id2";
        assertEquals(query, SolrTools.cleanUpQuery(query));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies strip function query injection
     */
    @Test
    void cleanUpQuery_shouldStripFunctionQueryInjection() {
        assertEquals("product(YEAR,2)", SolrTools.cleanUpQuery("{!func}product(YEAR,2)"));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies strip graph local param
     */
    @Test
    void cleanUpQuery_shouldStripGraphLocalParam() {
        assertEquals("*:*", SolrTools.cleanUpQuery("{!graph from=IDDOC to=IDDOC_PARENT maxDepth=5}*:*"));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies not synthesise local param braces around bare join token
     */
    @Test
    void cleanUpQuery_shouldNotSynthesiseLocalParamBracesAroundBareJoinToken() {
        // A previous legacy step re-wrapped a bare "!join from=PI_TOPSTRUCT to=PI" substring with
        // braces, which turned attacker-supplied plain text into a valid Solr block-join local
        // param. The input must pass through unchanged.
        String query = "!join from=PI_TOPSTRUCT to=PI ACCESSCONDITION:restricted";
        assertEquals(query, SolrTools.cleanUpQuery(query));
    }

    /**
     * @verifies return true for language-coded field names
     * @see SolrTools#isLanguageCodedField(String)
     */
    @Test
    void isLanguageCodedField_shouldReturnTrueForLanguageCodedFieldNames() {
        assertTrue(SolrTools.isLanguageCodedField("MD_TITLE_LANG_DE"));
        assertTrue(SolrTools.isLanguageCodedField("MD_TITLE_LANG_DEU"));
        assertTrue(SolrTools.isLanguageCodedField("FIELD_LANG_EN"));
    }

    /**
     * @verifies return false for non-language-coded field names
     * @see SolrTools#isLanguageCodedField(String)
     */
    @Test
    void isLanguageCodedField_shouldReturnFalseForNonLanguageCodedFieldNames() {
        assertFalse(SolrTools.isLanguageCodedField("MD_TITLE"));
        assertFalse(SolrTools.isLanguageCodedField("MD_TITLE_LANG_"));
        assertFalse(SolrTools.isLanguageCodedField(""));
        assertFalse(SolrTools.isLanguageCodedField(null));
    }

    /**
     * @verifies strip language suffix
     * @see SolrTools#getBaseFieldName(String)
     */
    @Test
    void getBaseFieldName_shouldStripLanguageSuffix() {
        assertEquals("MD_TITLE", SolrTools.getBaseFieldName("MD_TITLE_LANG_DE"));
        assertEquals("MD_TITLE", SolrTools.getBaseFieldName("MD_TITLE_LANG_DEU"));
    }

    /**
     * @verifies return field name unchanged if no language suffix present
     * @see SolrTools#getBaseFieldName(String)
     */
    @Test
    void getBaseFieldName_shouldReturnFieldNameUnchangedIfNoLanguageSuffixPresent() {
        assertEquals("MD_TITLE", SolrTools.getBaseFieldName("MD_TITLE"));
    }

    /**
     * @verifies return language code from field name
     * @see SolrTools#getLanguage(String)
     */
    @Test
    void getLanguage_shouldReturnLanguageCodeFromFieldName() {
        assertEquals("DE", SolrTools.getLanguage("MD_TITLE_LANG_DE"));
        assertEquals("DEU", SolrTools.getLanguage("MD_TITLE_LANG_DEU"));
    }

    /**
     * @verifies return null if no language suffix present
     * @see SolrTools#getLanguage(String)
     */
    @Test
    void getLanguage_shouldReturnNullIfNoLanguageSuffixPresent() {
        Assertions.assertNull(SolrTools.getLanguage("MD_TITLE"));
        Assertions.assertNull(SolrTools.getLanguage(""));
        Assertions.assertNull(SolrTools.getLanguage(null));
    }

    /**
     * @see SolrTools#cleanUpQuery(String)
     * @verifies still strip local params
     */
    @Test
    void cleanUpQuery_shouldStillStripLocalParams() {
        for (String query : new String[] { "{!term f=FILENAME v=$fn}", "{!bool should=$f1 should=$f2}", "{!prefix f=FILENAME v=$bn}",
                "+{!term f=DOCTYPE v=GROUP} +{!term f=THUMBNAIL v=$gthumb}" }) {
            String cleaned = SolrTools.cleanUpQuery(query);
            assertFalse(cleaned.contains("{!"), cleaned);
            assertFalse(cleaned.contains("$"), cleaned);
        }
    }
}
