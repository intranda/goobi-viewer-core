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
package io.goobi.viewer.model.metadata;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.viewer.StructElement;

/**
 * Pins the Dublin Core and Highwire Press output of {@link MetadataTools} against reference files.
 */
class MetadataToolsMetaTagsTest extends AbstractTest {

    private static final String REFERENCE_DIR = "/seo/metatags/";
    private static final String RESTRICTED = StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED;
    private static final String TITLE = "Beispieltitel";
    private static final String DC_SOURCE = "DC.source";

    static Stream<String> fixtureNames() {
        return MetaTagFixtures.all().keySet().stream();
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies match reference output
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtureNames")
    void generateDublinCoreMetaTags_shouldMatchReferenceOutput(String fixtureName) throws Exception {
        StructElement se = MetaTagFixtures.all().get(fixtureName).get();
        Assertions.assertEquals(normalize(readReference(fixtureName + "-dc.txt")), normalize(dc(se)));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies match reference output
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtureNames")
    void generateHighwirePressMetaTags_shouldMatchReferenceOutput(String fixtureName) throws Exception {
        StructElement se = MetaTagFixtures.all().get(fixtureName).get();
        String actual = MetadataTools.generateHighwirePressMetaTags(se, MetaTagFixtures.anchor(fixtureName), MetaTagFixtures.resources(fixtureName),
                Locale.GERMAN);
        Assertions.assertEquals(normalize(readReference(fixtureName + "-highwire.txt")), normalize(actual));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies start with line break
     */
    @Test
    void generateDublinCoreMetaTags_shouldStartWithLineBreak() {
        Assertions.assertTrue(dc(MetaTagFixtures.monograph()).startsWith("\r\n<"));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies write one creator tag per person
     */
    @Test
    void generateDublinCoreMetaTags_shouldWriteOneCreatorTagPerPerson() {
        String result = dc(MetaTagFixtures.monograph());
        Assertions.assertTrue(result.contains("<meta name=\"DC.creator\" content=\"Mustermann, Max\" xml:lang=\"de\" />"), result);
        Assertions.assertTrue(result.contains("<meta name=\"DC.creator\" content=\"Musterfrau, Erika\" xml:lang=\"de\" />"), result);
        Assertions.assertEquals(2, StringUtils.countMatches(result, "name=\"DC.creator\""));
        Assertions.assertFalse(result.contains("-, "));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies build source from available parts
     */
    @Test
    void generateDublinCoreMetaTags_shouldBuildSourceFromAvailableParts() {
        Assertions.assertEquals("Mustermann, Max; Musterfrau, Erika: Beispieltitel, Berlin: Beispielverlag 1923.",
                source(MetaTagFixtures.monograph()));
        Assertions.assertEquals("Beispieltitel.", source(MetaTagFixtures.withFields(fields("MD_TITLE", TITLE))));
        Assertions.assertEquals("1923.", source(MetaTagFixtures.withFields(fields("MD_YEARPUBLISH", "1923"))));
        Assertions.assertEquals("Beispieltitel, Berlin 1923.",
                source(MetaTagFixtures.withFields(fields("MD_TITLE", TITLE, "MD_PLACEPUBLISH", "Berlin", "MD_YEARPUBLISH", "1923"))));
        Assertions.assertEquals("Mustermann, Max: 1923.",
                source(MetaTagFixtures.withFields(fields("MD_CREATOR", "Mustermann, Max", "MD_YEARPUBLISH", "1923"))));
        Assertions.assertFalse(dc(MetaTagFixtures.withFields(new HashMap<>())).contains(DC_SOURCE));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies write normalized date with w3cdtf scheme
     */
    @Test
    void generateDublinCoreMetaTags_shouldWriteNormalizedDateWithW3cdtfScheme() {
        String result = dc(MetaTagFixtures.workWithDateRange());
        Assertions.assertTrue(result.contains("<meta name=\"DC.date\" content=\"1935/1970\" scheme=\"W3CDTF\" />"), result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies fall back to year for unparsable date
     */
    @Test
    void generateDublinCoreMetaTags_shouldFallBackToYearForUnparsableDate() {
        String result = dc(MetaTagFixtures.workWithUnparsableDate());
        Assertions.assertTrue(result.contains("<meta name=\"DC.date\" content=\"1900\" scheme=\"W3CDTF\" />"), result);
        Assertions.assertFalse(result.contains("ca. 1900"));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies omit date if not normalizable
     */
    @Test
    void generateDublinCoreMetaTags_shouldOmitDateIfNotNormalizable() {
        String result = dc(MetaTagFixtures.workWithUnparsableDateWithoutYear());
        Assertions.assertFalse(result.contains("DC.date"), result);
        Assertions.assertFalse(result.contains("ca. 1900"));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies write date from date created
     */
    @Test
    void generateDublinCoreMetaTags_shouldWriteDateFromDateCreated() {
        String result = dc(MetaTagFixtures.workWithDateCreatedOnly());
        Assertions.assertTrue(result.contains("<meta name=\"DC.date\" content=\"1850\" scheme=\"W3CDTF\" />"), result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies write abstract from other description field
     */
    @Test
    void generateDublinCoreMetaTags_shouldWriteAbstractFromOtherDescriptionField() {
        String result = dc(MetaTagFixtures.workWithAbstractOnly());
        Assertions.assertTrue(result.contains("<meta name=\"DCTERMS.abstract\" content=\"Eine kurze Zusammenfassung.\" />"), result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies use valid doi from second field
     */
    @Test
    void generateDublinCoreMetaTags_shouldUseValidDoiFromSecondField() {
        String result = dc(MetaTagFixtures.withFields(fields("MD_PI_DOI", "keine DOI", "MD_PI_DOI_URL", "https://doi.org/10.1234/example.1")));
        Assertions.assertTrue(result.contains("<meta name=\"DC.identifier\" content=\"https://doi.org/10.1234/example.1\" scheme=\"DCTERMS.URI\" />"),
                result);
        Assertions.assertFalse(result.contains("keine DOI"));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies write doi url as identifier
     */
    @Test
    void generateDublinCoreMetaTags_shouldWriteDoiUrlAsIdentifier() {
        String result = dc(MetaTagFixtures.articleWithDoi());
        Assertions.assertTrue(result.contains("<meta name=\"DC.identifier\" content=\"https://doi.org/10.1234/example.1\" scheme=\"DCTERMS.URI\" />"),
                result);
        Assertions.assertEquals(1, StringUtils.countMatches(result, "name=\"DC.identifier\""));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies write plain text abstract
     */
    @Test
    void generateDublinCoreMetaTags_shouldWritePlainTextAbstract() {
        String result = dc(MetaTagFixtures.monograph());
        Assertions.assertTrue(result.contains("<meta name=\"DCTERMS.abstract\" content=\"Erste Zeile zweite Zeile\" xml:lang=\"de\" />"), result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies prefer current language variant
     */
    @Test
    void generateDublinCoreMetaTags_shouldPreferCurrentLanguageVariant() {
        String result = MetadataTools.generateDublinCoreMetaTags(MetaTagFixtures.workWithLanguageVariants(), Locale.ENGLISH);
        Assertions.assertTrue(result.contains("<meta name=\"DC.title\" content=\"Title\" />"), result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies write creator from author field
     */
    @Test
    void generateDublinCoreMetaTags_shouldWriteCreatorFromAuthorField() {
        String result = dc(MetaTagFixtures.articleWithDoi());
        Assertions.assertTrue(result.contains("<meta name=\"DC.creator\" content=\"Mustermann, Max\" />"), result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies skip restricted values
     */
    @Test
    void generateDublinCoreMetaTags_shouldSkipRestrictedValues() {
        StructElement se = MetaTagFixtures.workWithRestrictedValues();
        se.getMetadataFields().put("MD_YEARPUBLISH", List.of(RESTRICTED));

        String result = dc(se);
        Assertions.assertFalse(result.contains("DCTERMS.abstract"));
        Assertions.assertFalse(result.contains("DC.publisher"));
        Assertions.assertFalse(result.contains("DC.date"));
        Assertions.assertFalse(result.contains("DC.identifier"));
        Assertions.assertFalse(result.contains("DC.language"));
        Assertions.assertFalse(result.contains("xml:lang"));
        Assertions.assertEquals("Mustermann, Max: Beispieltitel gesperrt.", source(se));
        Assertions.assertFalse(result.contains(RESTRICTED));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies keep unrestricted creators
     */
    @Test
    void generateDublinCoreMetaTags_shouldKeepUnrestrictedCreators() {
        String result = dc(MetaTagFixtures.workWithRestrictedValues());
        Assertions.assertTrue(result.contains("<meta name=\"DC.creator\" content=\"Mustermann, Max\" />"), result);
        Assertions.assertEquals(1, StringUtils.countMatches(result, "name=\"DC.creator\""));
        Assertions.assertFalse(result.contains(RESTRICTED));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies start with line break
     */
    @Test
    void generateHighwirePressMetaTags_shouldStartWithLineBreak() throws Exception {
        Assertions.assertTrue(MetadataTools.generateHighwirePressMetaTags(MetaTagFixtures.monograph(), null, MetaTagFixtures.resources("monograph"),
                Locale.GERMAN).startsWith("\r\n<"));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies skip markup only description value
     */
    @Test
    void generateDublinCoreMetaTags_shouldSkipMarkupOnlyDescriptionValue() {
        String result = dc(MetaTagFixtures.withFields(fields("MD_INFORMATION", "<br/>", "MD_ABSTRACT", "Eine kurze Zusammenfassung.")));
        Assertions.assertTrue(result.contains("<meta name=\"DCTERMS.abstract\" content=\"Eine kurze Zusammenfassung.\" />"), result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies omit lang attribute for invalid language code
     */
    @Test
    void generateDublinCoreMetaTags_shouldOmitLangAttributeForInvalidLanguageCode() {
        String result = dc(MetaTagFixtures.withFields(fields("MD_TITLE", TITLE, "MD_LANGUAGE", "\">")));
        Assertions.assertTrue(result.contains("<meta name=\"DC.title\" content=\"Beispieltitel\" />"), result);
        Assertions.assertFalse(result.contains("xml:lang"), result);
        Assertions.assertFalse(result.contains("\">\""), result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies write licence url as rights
     */
    @Test
    void generateDublinCoreMetaTags_shouldWriteLicenceUrlAsRights() {
        String result = dc(MetaTagFixtures.withFields(fields("MD_TITLE", TITLE, "MD_USEANDREPRODUCTIONLICENSE", "In Copyright")));
        Assertions.assertTrue(
                result.contains("<meta name=\"DC.rights\" content=\"http://rightsstatements.org/vocab/InC/1.0/\" scheme=\"DCTERMS.URI\" />"),
                result);
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies omit rights without licence url
     */
    @Test
    void generateDublinCoreMetaTags_shouldOmitRightsWithoutLicenceUrl() {
        String result = dc(MetaTagFixtures.withFields(
                fields("MD_TITLE", TITLE, "MD_ACCESSLICENSE", "Unbekannte Lizenz", "ACCESSCONDITION", "pdf_locked")));
        Assertions.assertFalse(result.contains("DC.rights"), result);
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies write normalized publication date
     */
    @Test
    void generateHighwirePressMetaTags_shouldWriteNormalizedPublicationDate() throws Exception {
        String result = highwire(MetaTagFixtures.articleWithDoi());
        Assertions.assertTrue(result.contains("<meta name=\"citation_publication_date\" content=\"2001/03/15\" />"), result);
        result = highwire(MetaTagFixtures.workWithDateRange());
        Assertions.assertTrue(result.contains("<meta name=\"citation_publication_date\" content=\"1935\" />"), result);
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies write bare doi
     */
    @Test
    void generateHighwirePressMetaTags_shouldWriteBareDoi() throws Exception {
        StructElement se = MetaTagFixtures.articleWithDoi();
        se.getMetadataFields().remove("MD_PI_DOI");
        String result = highwire(se);
        Assertions.assertTrue(result.contains("<meta name=\"citation_doi\" content=\"10.1234/example.1\" />"), result);
        Assertions.assertFalse(result.contains("https://doi.org/"), result);
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies use valid doi from second field
     */
    @Test
    void generateHighwirePressMetaTags_shouldUseValidDoiFromSecondField() throws Exception {
        String result = highwire(MetaTagFixtures.withFields(fields("MD_PI_DOI", "keine DOI", "MD_PI_DOI_URL", "https://doi.org/10.1234/example.1")));
        Assertions.assertTrue(result.contains("<meta name=\"citation_doi\" content=\"10.1234/example.1\" />"), result);
        Assertions.assertFalse(result.contains("keine DOI"));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies write publication date from date created
     */
    @Test
    void generateHighwirePressMetaTags_shouldWritePublicationDateFromDateCreated() throws Exception {
        String result = highwire(MetaTagFixtures.workWithDateCreatedOnly());
        Assertions.assertTrue(result.contains("<meta name=\"citation_publication_date\" content=\"1850\" />"), result);
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies write author from author field
     */
    @Test
    void generateHighwirePressMetaTags_shouldWriteAuthorFromAuthorField() throws Exception {
        String result = highwire(MetaTagFixtures.articleWithDoi());
        Assertions.assertTrue(result.contains("<meta name=\"citation_author\" content=\"Mustermann, Max\" />"), result);
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies omit language without iso code
     */
    @Test
    void generateHighwirePressMetaTags_shouldOmitLanguageWithoutIsoCode() throws Exception {
        String result = highwire(MetaTagFixtures.withFields(fields("MD_TITLE", TITLE, "MD_LANGUAGE", "Deutsch; Englisch")));
        Assertions.assertFalse(result.contains("citation_language"), result);
        result = highwire(MetaTagFixtures.withFields(fields("MD_TITLE", TITLE, "MD_LANGUAGE", "\">")));
        Assertions.assertFalse(result.contains("citation_language"), result);
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies write first language convertible to iso code
     */
    @Test
    void generateHighwirePressMetaTags_shouldWriteFirstLanguageConvertibleToIsoCode() throws Exception {
        StructElement element = MetaTagFixtures.withFields(new HashMap<>(Map.of("MD_TITLE", List.of(TITLE),
                "MD_LANGUAGE", List.of("Deutsch; Englisch", "ger"))));
        Assertions.assertTrue(highwire(element).contains("<meta name=\"citation_language\" content=\"de\" />"));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies take anchor title from given anchor
     */
    @Test
    void generateHighwirePressMetaTags_shouldTakeAnchorTitleFromGivenAnchor() throws Exception {
        StructElement volume = MetaTagFixtures.withFields(fields("MD_TITLE", "Bandtitel"));
        StructElement anchor = MetaTagFixtures.withFields(fields("MD_TITLE", "Ankertitel"));

        String result = MetadataTools.generateHighwirePressMetaTags(volume, anchor, List.of(), Locale.GERMAN);
        Assertions.assertTrue(result.contains("<meta name=\"citation_title\" content=\"Ankertitel: Bandtitel\" />"), result);
        Mockito.verify(volume, Mockito.never()).getParent();
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies write abstract url only for description with text
     */
    @Test
    void generateHighwirePressMetaTags_shouldWriteAbstractUrlOnlyForDescriptionWithText() throws Exception {
        Assertions.assertFalse(highwire(MetaTagFixtures.withFields(fields("MD_TITLE", TITLE, "MD_INFORMATION", "<br/>")))
                .contains("citation_abstract_html_url"));
        String result = highwire(MetaTagFixtures.withFields(fields("MD_INFORMATION", "<br/>", "MD_ABSTRACT", "Eine kurze Zusammenfassung.")));
        Assertions.assertTrue(
                result.contains("<meta name=\"citation_abstract_html_url\" content=\"https://example.org/viewer/metadata/PPN199/1/\" />"), result);
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies not write description tag
     */
    @Test
    void generateHighwirePressMetaTags_shouldNotWriteDescriptionTag() throws Exception {
        String result = highwire(MetaTagFixtures.withFields(fields("MD_TITLE", "Title", "MD_INFORMATION", "Text")));
        Assertions.assertTrue(result.contains("citation_abstract_html_url"));
        Assertions.assertFalse(result.contains("name=\"description\""));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies skip restricted values
     */
    @Test
    void generateHighwirePressMetaTags_shouldSkipRestrictedValues() throws Exception {
        StructElement se = MetaTagFixtures.workWithRestrictedValues();
        se.getMetadataFields().put("MD_YEARPUBLISH", List.of(RESTRICTED));
        se.getMetadataFields().put("MD_ISBN", List.of(RESTRICTED));

        String result = highwire(se);
        Assertions.assertFalse(result.contains("citation_abstract_html_url"));
        Assertions.assertFalse(result.contains("citation_publication_date"));
        Assertions.assertFalse(result.contains("citation_isbn"));
        Assertions.assertFalse(result.contains("citation_doi"));
        Assertions.assertFalse(result.contains("citation_language"));
        Assertions.assertEquals(1, StringUtils.countMatches(result, "name=\"citation_author\""));
        Assertions.assertTrue(result.contains("<meta name=\"citation_author\" content=\"Mustermann, Max\" />"), result);
        Assertions.assertFalse(result.contains(RESTRICTED));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies skip restricted anchor title
     */
    @Test
    void generateHighwirePressMetaTags_shouldSkipRestrictedAnchorTitle() throws Exception {
        StructElement anchor = MetaTagFixtures.withFields(fields("MD_TITLE", RESTRICTED));
        StructElement se = MetaTagFixtures.withFields(fields("MD_TITLE", "Volume title"));

        String result = MetadataTools.generateHighwirePressMetaTags(se, anchor, List.of(), Locale.GERMAN);
        Assertions.assertTrue(result.contains("<meta name=\"citation_title\" content=\"Volume title\" />"), result);
        Assertions.assertFalse(result.contains(RESTRICTED));
    }

    private static String highwire(StructElement se) throws PresentationException {
        return MetadataTools.generateHighwirePressMetaTags(se, null, List.of(), Locale.GERMAN);
    }

    private static String dc(StructElement se) {
        return MetadataTools.generateDublinCoreMetaTags(se, Locale.GERMAN);
    }

    /**
     * Returns the content of the single DC.source tag, or null if there is none.
     */
    private static String source(StructElement se) {
        String result = dc(se);
        String prefix = "<meta name=\"" + DC_SOURCE + "\" content=\"";
        int start = result.indexOf(prefix);
        if (start < 0) {
            return null;
        }
        start += prefix.length();
        return result.substring(start, result.indexOf('"', start));
    }

    private static Map<String, List<String>> fields(String... keysAndValues) {
        Map<String, List<String>> result = new HashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            result.put(keysAndValues[i], List.of(keysAndValues[i + 1]));
        }
        return result;
    }

    private static String readReference(String fileName) throws IOException {
        try (InputStream in = MetadataToolsMetaTagsTest.class.getResourceAsStream(REFERENCE_DIR + fileName)) {
            Assertions.assertNotNull(in, "Missing reference file " + fileName);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n").stripTrailing();
    }
}
