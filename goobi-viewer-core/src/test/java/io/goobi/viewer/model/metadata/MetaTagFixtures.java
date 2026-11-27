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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.mockito.Mockito;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.viewer.PhysicalResource;
import io.goobi.viewer.model.viewer.StructElement;

/**
 * Provides invented structural elements for the Dublin Core and Highwire Press reference tests.
 *
 * <p>Each element is a spy around an empty {@link StructElement} that keeps the real metadata lookup, so the same fixtures apply before and
 * after changes to the meta tag generators.
 */
final class MetaTagFixtures {

    private static final String RESTRICTED = StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED;
    private static final String METADATA_URL_PREFIX = "https://example.org/viewer/metadata/";

    private MetaTagFixtures() {
    }

    /**
     * Returns all fixtures by name; the name is the prefix of the reference files.
     *
     * @return fixture factories in a stable order
     */
    static Map<String, Supplier<StructElement>> all() {
        Map<String, Supplier<StructElement>> result = new LinkedHashMap<>();
        result.put("monograph", MetaTagFixtures::monograph);
        result.put("volume", MetaTagFixtures::volume);
        result.put("article-with-doi", MetaTagFixtures::articleWithDoi);
        result.put("work-without-date", MetaTagFixtures::workWithoutDate);
        result.put("work-with-date-range", MetaTagFixtures::workWithDateRange);
        result.put("work-with-special-chars", MetaTagFixtures::workWithSpecialChars);
        result.put("work-with-restricted-values", MetaTagFixtures::workWithRestrictedValues);
        result.put("work-with-language-variants", MetaTagFixtures::workWithLanguageVariants);
        result.put("work-with-unparsable-date", MetaTagFixtures::workWithUnparsableDate);
        result.put("work-with-unparsable-date-without-year", MetaTagFixtures::workWithUnparsableDateWithoutYear);
        result.put("work-with-abstract-only", MetaTagFixtures::workWithAbstractOnly);
        result.put("work-with-date-created-only", MetaTagFixtures::workWithDateCreatedOnly);
        result.put("work-with-creator-and-author", MetaTagFixtures::workWithCreatorAndAuthor);
        return result;
    }

    /**
     * Returns the download resources passed to the Highwire generator for the given fixture.
     *
     * @param fixtureName fixture name as returned by {@link #all()}
     * @return one PDF resource for the monograph, otherwise an empty list
     */
    static List<PhysicalResource> resources(String fixtureName) {
        if (!"monograph".equals(fixtureName)) {
            return List.of();
        }
        PhysicalResource resource = Mockito.mock(PhysicalResource.class);
        try {
            Mockito.when(resource.getUrl()).thenReturn("https://example.org/viewer/files/PPN123/a.pdf?x=1&y=2");
        } catch (IllegalRequestException e) {
            throw new IllegalStateException(e);
        }
        return List.of(resource);
    }

    /**
     * Returns the anchor passed to the Highwire generator for the given fixture.
     *
     * @param fixtureName fixture name as returned by {@link #all()}
     * @return the anchor for the volume, otherwise null
     */
    static StructElement anchor(String fixtureName) {
        return "volume".equals(fixtureName) ? anchor() : null;
    }

    static StructElement monograph() {
        Map<String, List<String>> fields = new HashMap<>();
        fields.put("MD_TITLE", List.of("Beispieltitel"));
        fields.put("MD_CREATOR", List.of("Mustermann, Max", "Musterfrau, Erika"));
        fields.put("MD_PUBLISHER", List.of("Beispielverlag"));
        fields.put("MD_PLACEPUBLISH", List.of("Berlin"));
        fields.put("MD_YEARPUBLISH", List.of("1923"));
        fields.put("YEAR", List.of("1923"));
        fields.put("MD_LANGUAGE", List.of("ger"));
        fields.put("URN", List.of("urn:nbn:de:example-1"));
        fields.put("MD_INFORMATION", List.of("Erste Zeile<br/>zweite Zeile"));
        fields.put("MD_ISBN", List.of("978-3-16-148410-0"));
        fields.put("ACCESSCONDITION", List.of("OPENACCESS"));
        return create("PPN123", "monograph", fields);
    }

    static StructElement volume() {
        Map<String, List<String>> fields = new HashMap<>();
        fields.put("MD_TITLE", List.of("Dritter Band"));
        fields.put("CURRENTNO", List.of("3"));
        fields.put("MD_ISSN", List.of("1234-5679"));
        fields.put("ACCESSCONDITION", List.of("SUBSCRIPTION"));
        fields.put("MD_ACCESSLICENSE", List.of("https://creativecommons.org/licenses/by/4.0/"));
        return create("PPN124", "volume", fields);
    }

    static StructElement anchor() {
        return create("PPN100", "series", new HashMap<>(Map.of("MD_TITLE", List.of("Beispielreihe"))));
    }

    static StructElement articleWithDoi() {
        Map<String, List<String>> fields = new HashMap<>();
        fields.put("MD_TITLE", List.of("Beispielaufsatz"));
        fields.put("MD_AUTHOR", List.of("Mustermann, Max"));
        fields.put("MD_PI_DOI", List.of("10.1234/example.1"));
        fields.put("MD_PI_DOI_URL", List.of("https://doi.org/10.1234/example.1"));
        fields.put("MD_YEARPUBLISH", List.of("2001-03-15"));
        fields.put("YEAR", List.of("2001"));
        return create("PPN125", "article", fields);
    }

    static StructElement workWithoutDate() {
        return create("PPN126", "monograph", titleOnly("Beispieltitel ohne Datum"));
    }

    static StructElement workWithDateRange() {
        Map<String, List<String>> fields = titleOnly("Beispieltitel mit Zeitraum");
        fields.put("MD_YEARPUBLISH", List.of("1935-1970"));
        fields.put("YEAR", List.of("1935", "1970"));
        return create("PPN127", "monograph", fields);
    }

    static StructElement workWithSpecialChars() {
        Map<String, List<String>> fields = titleOnly("Über \"Zitate\" <und> & mehr");
        fields.put("MD_PUBLISHER", List.of("A & B"));
        return create("PPN128", "monograph", fields);
    }

    static StructElement workWithRestrictedValues() {
        Map<String, List<String>> fields = titleOnly("Beispieltitel gesperrt");
        fields.put("MD_INFORMATION", List.of(RESTRICTED));
        fields.put("MD_PI_DOI", List.of(RESTRICTED));
        fields.put("MD_PUBLISHER", List.of(RESTRICTED));
        fields.put("MD_LANGUAGE", List.of(RESTRICTED));
        fields.put("URN", List.of(RESTRICTED));
        fields.put("MD_CREATOR", List.of(RESTRICTED, "Mustermann, Max"));
        return create("PPN129", "monograph", fields);
    }

    static StructElement workWithLanguageVariants() {
        Map<String, List<String>> fields = new HashMap<>();
        fields.put("MD_TITLE_LANG_DE", List.of("Titel"));
        fields.put("MD_TITLE_LANG_EN", List.of("Title"));
        return create("PPN130", "monograph", fields);
    }

    static StructElement workWithUnparsableDate() {
        Map<String, List<String>> fields = titleOnly("Beispieltitel mit unklarem Datum");
        fields.put("MD_YEARPUBLISH", List.of("ca. 1900"));
        fields.put("YEAR", List.of("1900"));
        return create("PPN131", "monograph", fields);
    }

    static StructElement workWithUnparsableDateWithoutYear() {
        Map<String, List<String>> fields = titleOnly("Beispieltitel mit unklarem Datum");
        fields.put("MD_YEARPUBLISH", List.of("ca. 1900"));
        return create("PPN132", "monograph", fields);
    }

    static StructElement workWithAbstractOnly() {
        Map<String, List<String>> fields = titleOnly("Beispieltitel mit Zusammenfassung");
        fields.put("MD_ABSTRACT", List.of("Eine kurze Zusammenfassung."));
        return create("PPN133", "monograph", fields);
    }

    static StructElement workWithDateCreatedOnly() {
        Map<String, List<String>> fields = titleOnly("Beispieltitel mit Entstehungsdatum");
        fields.put("MD_DATECREATED", List.of("1850"));
        return create("PPN134", "monograph", fields);
    }

    static StructElement workWithCreatorAndAuthor() {
        Map<String, List<String>> fields = titleOnly("Beispieltitel mit Verfasserangaben");
        fields.put("MD_CREATOR", List.of("Mustermann, Max"));
        fields.put("MD_AUTHOR", List.of("Musterfrau, Erika", "Mustermann, Max"));
        return create("PPN135", "monograph", fields);
    }

    /**
     * Creates an element with exactly the given metadata fields.
     *
     * @param fields metadata fields of the element
     * @return new element
     */
    static StructElement withFields(Map<String, List<String>> fields) {
        return create("PPN199", "monograph", fields);
    }

    private static Map<String, List<String>> titleOnly(String title) {
        Map<String, List<String>> fields = new HashMap<>();
        fields.put("MD_TITLE", List.of(title));
        return fields;
    }

    private static StructElement create(String pi, String docStructType, Map<String, List<String>> fields) {
        StructElement se = Mockito.spy(new StructElement());
        se.setMetadataFields(new HashMap<>(fields));
        se.setDocStructType(docStructType);
        try {
            Mockito.doReturn(METADATA_URL_PREFIX + pi + "/1/").when(se).getMetadataUrl();
        } catch (PresentationException e) {
            throw new IllegalStateException(e);
        }
        return se;
    }
}
