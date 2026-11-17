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

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.StringConstants;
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
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, List)
     * @verifies match reference output
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtureNames")
    void generateHighwirePressMetaTags_shouldMatchReferenceOutput(String fixtureName) throws Exception {
        StructElement se = MetaTagFixtures.all().get(fixtureName).get();
        String actual = MetadataTools.generateHighwirePressMetaTags(se, MetaTagFixtures.resources(fixtureName));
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
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, List)
     * @verifies start with line break
     */
    @Test
    void generateHighwirePressMetaTags_shouldStartWithLineBreak() throws Exception {
        Assertions.assertTrue(MetadataTools.generateHighwirePressMetaTags(MetaTagFixtures.monograph(), MetaTagFixtures.resources("monograph"))
                .startsWith("\r\n<"));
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
