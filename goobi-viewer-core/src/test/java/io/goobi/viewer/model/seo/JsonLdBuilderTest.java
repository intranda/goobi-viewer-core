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
package io.goobi.viewer.model.seo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.model.viewer.StructElement;

class JsonLdBuilderTest extends AbstractTest {

    private static final JsonLdContext CTX = new JsonLdContext("https://example.org/object/PPN1/1/", "https://example.org/img.jpg",
            "Example Library", "https://example.org/toc/PPN0/1/", null);

    private static JsonLdBuilder builder() {
        MetadataRoleResolver roles = new MetadataRoleResolver(role -> switch (role) {
            case TITLE -> List.of("MD_TITLE");
            case CREATOR -> List.of("MD_CREATOR");
            case DATE -> List.of("MD_YEARPUBLISH");
            case DESCRIPTION -> List.of("MD_ABSTRACT");
            default -> role.getDefaultFields();
        }, role -> false, () -> Locale.ENGLISH);
        return new JsonLdBuilder(roles, new DateNormalizer(roles),
                v -> "CC0 1.0".equals(v) ? Optional.of("https://creativecommons.org/publicdomain/zero/1.0/") : Optional.empty());
    }

    private static StructElement element(String docStruct, Map<String, List<String>> fields) {
        StructElement e = new StructElement();
        e.setDocStructType(docStruct);
        e.setMetadataFields(new HashMap<>(fields));
        return e;
    }

    private static JSONObject build(StructElement top, Optional<StructElement> anchor, JsonLdContext ctx) {
        String result = builder().build(top, anchor, ctx, Locale.ENGLISH);
        assertNotNull(result);
        return new JSONObject(result);
    }

    private static JSONObject build(StructElement top) {
        return build(top, Optional.empty(), CTX);
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write no catalogue properties without catalogue fields
     */
    @Test
    void build_shouldWriteNoCataloguePropertiesWithoutCatalogueFields() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("Title"), "MD_CREATOR", List.of("Max Mustermann"),
                "MD_ABSTRACT", List.of("Text"), "MD_YEARPUBLISH", List.of("1900"))),
                Optional.of(element("Periodical", Map.of("MD_TITLE", List.of("Anchor")))), CTX);
        assertEquals("https://schema.org", json.getString("@context"));
        assertEquals("Book", json.getString("@type"));
        assertEquals(CTX.url(), json.getString("@id"));
        assertEquals(CTX.url(), json.getString("url"));
        assertEquals("Max Mustermann", json.getJSONArray("creator").getJSONObject(0).getString("name"));
        assertEquals("Person", json.getJSONArray("creator").getJSONObject(0).getString("@type"));
        for (String key : List.of("isbn", "issn", "inLanguage", "identifier", "license", "publisher")) {
            assertFalse(json.has(key), key);
        }
        assertEquals(Set.of("@context", "@type", "@id", "url", "name", "description", "creator", "image", "isPartOf", "datePublished"),
                json.keySet());
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies link volume to anchor with mapped type
     */
    @Test
    void build_shouldLinkVolumeToAnchorWithMappedType() {
        JSONObject json = build(element("PeriodicalVolume", Map.of("MD_TITLE", List.of("Vol 1"))),
                Optional.of(element("Periodical", Map.of("MD_TITLE", List.of("Anchor")))), CTX);
        assertEquals("PublicationVolume", json.getString("@type"));
        JSONObject part = json.getJSONObject("isPartOf");
        assertEquals("Periodical", part.getString("@type"));
        assertEquals("Anchor", part.getString("name"));
        assertEquals(CTX.anchorUrl(), part.getString("url"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write start year only for date range
     */
    @Test
    void build_shouldWriteStartYearOnlyForDateRange() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("T"), "MD_YEARPUBLISH", List.of("1935 bis 1970"))));
        assertEquals("1935", json.getString("datePublished"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies use date created for visual artwork
     */
    @Test
    void build_shouldUseDateCreatedForVisualArtwork() {
        JSONObject json = build(element("Photograph", Map.of("MD_TITLE", List.of("T"), "MD_YEARPUBLISH", List.of("1932-05-07"))));
        assertEquals("VisualArtwork", json.getString("@type"));
        assertEquals("1932-05-07", json.getString("dateCreated"));
        assertFalse(json.has("datePublished"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies escape script breaking characters in name
     */
    @Test
    void build_shouldEscapeScriptBreakingCharactersInName() {
        String title = "</script><!-- \"A\" & B";
        String result = builder().build(element("Monograph", Map.of("MD_TITLE", List.of(title))), Optional.empty(), CTX, Locale.ENGLISH);
        assertNotNull(result);
        assertFalse(result.contains("<"));
        assertFalse(result.contains(">"));
        assertFalse(result.contains("&"));
        assertEquals(title, new JSONObject(result).getString("name"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies escape angle brackets in description
     */
    @Test
    void build_shouldEscapeAngleBracketsInDescription() {
        String result = builder().build(element("Monograph", Map.of("MD_ABSTRACT", List.of("<p>1 &lt; 2 &amp; 3</p>"))), Optional.empty(), CTX,
                Locale.ENGLISH);
        assertNotNull(result);
        assertFalse(result.contains("<"));
        assertFalse(result.contains(">"));
        assertEquals("1 < 2 & 3", new JSONObject(result).getString("description"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies fall back to label for name
     */
    @Test
    void build_shouldFallBackToLabelForName() {
        StructElement e = element("Monograph", Map.of());
        e.setLabel("Label & Co");
        assertEquals("Label & Co", build(e).getString("name"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write headline for scholarly article max 110 chars
     */
    @Test
    void build_shouldWriteHeadlineForScholarlyArticleMax110Chars() {
        String title = "word ".repeat(40).trim();
        JSONObject json = build(element("Article", Map.of("MD_TITLE", List.of(title), "MD_CREATOR", List.of("Max Mustermann"))));
        assertEquals("ScholarlyArticle", json.getString("@type"));
        assertEquals(title, json.getString("name"));
        String headline = json.getString("headline");
        assertTrue(headline.length() <= 110);
        assertTrue(headline.endsWith("…"));
        assertTrue(title.startsWith(headline.substring(0, headline.length() - 1)));
        assertEquals("Max Mustermann", json.getJSONArray("author").getJSONObject(0).getString("name"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write holding archive as archive organization
     */
    @Test
    void build_shouldWriteHoldingArchiveAsArchiveOrganization() {
        JSONObject json = build(element("File", Map.of("MD_TITLE", List.of("T"), "EAD_NODE_ID", List.of("n1"))));
        assertEquals("ArchiveComponent", json.getString("@type"));
        assertEquals("ArchiveOrganization", json.getJSONObject("holdingArchive").getString("@type"));
        assertEquals("Example Library", json.getJSONObject("holdingArchive").getString("name"));
        JSONObject other = build(element("File", Map.of("MD_TITLE", List.of("T"))));
        assertEquals("Organization", other.getJSONObject("provider").getString("@type"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies omit image if context has none
     */
    @Test
    void build_shouldOmitImageIfContextHasNone() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("T"))), Optional.empty(),
                new JsonLdContext(CTX.url(), null, CTX.siteName(), null, null));
        assertFalse(json.has("image"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies not use sentence as description
     */
    @Test
    void build_shouldNotUseSentenceAsDescription() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("T"), "MD_CREATOR", List.of("Max Mustermann"),
                "MD_YEARPUBLISH", List.of("1900"))));
        assertFalse(json.has("description"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies not include restricted description
     */
    @Test
    void build_shouldNotIncludeRestrictedDescription() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("T"),
                "MD_ABSTRACT", List.of(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED))));
        assertFalse(json.has("description"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies skip markup only description value
     */
    @Test
    void build_shouldSkipMarkupOnlyDescriptionValue() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("T"),
                "MD_ABSTRACT", List.of("<br/>", "Beispielbeschreibung"))));
        assertEquals("Beispielbeschreibung", json.getString("description"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies take first language convertible to iso code
     */
    @Test
    void build_shouldTakeFirstLanguageConvertibleToIsoCode() {
        assertEquals("de", build(element("Monograph", Map.of("MD_LANGUAGE", List.of("Klingonisch", "ger")))).getString("inLanguage"));
    }

    private static final String LICENSE_CC0 = "https://creativecommons.org/publicdomain/zero/1.0/";

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write catalogue properties
     */
    @Test
    void build_shouldWriteCatalogueProperties() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("T"), "MD_LANGUAGE", List.of("ger"),
                "URN", List.of("urn:nbn:de:example-1"), "MD_PUBLISHER", List.of("Musterverlag"), "MD_PLACEPUBLISH", List.of("Musterstadt"),
                "MD_ISBN", List.of("978-3-16-148410-0"))));
        assertEquals("de", json.getString("inLanguage"));
        assertEquals("urn:nbn:de:example-1", json.getString("identifier"));
        assertEquals("Organization", json.getJSONObject("publisher").getString("@type"));
        assertEquals("Musterverlag", json.getJSONObject("publisher").getString("name"));
        assertEquals("Place", json.getJSONObject("locationCreated").getString("@type"));
        assertEquals("Musterstadt", json.getJSONObject("locationCreated").getString("name"));
        assertEquals("978-3-16-148410-0", json.getString("isbn"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write doi as identifier and same as
     */
    @Test
    void build_shouldWriteDoiAsIdentifierAndSameAs() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("T"), "URN", List.of("urn:nbn:de:example-1"),
                "MD_PI_DOI", List.of("10.1234/example.1"))));
        assertEquals(List.of("urn:nbn:de:example-1", "https://doi.org/10.1234/example.1"), json.getJSONArray("identifier").toList());
        assertEquals("https://doi.org/10.1234/example.1", json.getString("sameAs"));
        JSONObject doiOnly = build(element("Monograph", Map.of("MD_PI_DOI", List.of("10.1234/example.1"))));
        assertEquals("https://doi.org/10.1234/example.1", doiOnly.getString("identifier"));
        JSONObject broken = build(element("Monograph", Map.of("MD_PI_DOI", List.of("not a doi"))));
        assertFalse(broken.has("identifier"));
        assertFalse(broken.has("sameAs"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write isbn only for book
     */
    @Test
    void build_shouldWriteIsbnOnlyForBook() {
        Map<String, List<String>> fields = Map.of("MD_TITLE", List.of("T"), "MD_ISBN", List.of("978-3-16-148410-0"));
        assertTrue(build(element("Monograph", fields)).has("isbn"));
        assertFalse(build(element("Manuscript", fields)).has("isbn"));
        assertFalse(build(element("Article", fields)).has("isbn"));
        assertFalse(build(element("Periodical", fields)).has("isbn"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write issn on periodical and on part of volume
     */
    @Test
    void build_shouldWriteIssnOnPeriodicalAndOnPartOfVolume() {
        Map<String, List<String>> fields = Map.of("MD_TITLE", List.of("T"), "MD_ISSN", List.of("1234-5679"));
        assertEquals("1234-5679", build(element("Periodical", fields)).getString("issn"));
        assertFalse(build(element("Monograph", fields)).has("issn"));
        JSONObject volume = build(element("PeriodicalVolume", Map.of("MD_TITLE", List.of("Vol"))), Optional.of(element("Periodical", fields)), CTX);
        assertFalse(volume.has("issn"));
        assertEquals("1234-5679", volume.getJSONObject("isPartOf").getString("issn"));
        JSONObject book = build(element("Monograph", Map.of("MD_TITLE", List.of("T"))), Optional.of(element("Periodical", fields)), CTX);
        assertFalse(book.getJSONObject("isPartOf").has("issn"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write volume and issue number
     */
    @Test
    void build_shouldWriteVolumeAndIssueNumber() {
        Map<String, List<String>> fields = Map.of("MD_TITLE", List.of("T"), "CURRENTNO", List.of("7"));
        assertEquals("7", build(element("PeriodicalVolume", fields)).getString("volumeNumber"));
        assertEquals("7", build(element("Issue", fields)).getString("issueNumber"));
        JSONObject book = build(element("Monograph", fields));
        assertFalse(book.has("volumeNumber"));
        assertFalse(book.has("issueNumber"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies write license only as url
     */
    @Test
    void build_shouldWriteLicenseOnlyAsUrl() {
        assertEquals(LICENSE_CC0, build(element("Monograph", Map.of("MD_ACCESSLICENSE", List.of("CC0 1.0")))).getString("license"));
        assertFalse(build(element("Monograph", Map.of("MD_ACCESSLICENSE", List.of("Unknown licence")))).has("license"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies omit language without iso code
     */
    @Test
    void build_shouldOmitLanguageWithoutIsoCode() {
        assertFalse(build(element("Monograph", Map.of("MD_LANGUAGE", List.of("Klingonisch")))).has("inLanguage"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies not include restricted catalogue values
     */
    @Test
    void build_shouldNotIncludeRestrictedCatalogueValues() {
        String restricted = StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED;
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("T"), "MD_LANGUAGE", List.of(restricted), "URN", List.of(restricted),
                "MD_PI_DOI", List.of(restricted), "MD_PUBLISHER", List.of(restricted), "MD_PLACEPUBLISH", List.of(restricted),
                "MD_ISBN", List.of(restricted), "MD_ACCESSLICENSE", List.of(restricted), "CURRENTNO", List.of(restricted))));
        assertEquals(Set.of("@context", "@type", "@id", "url", "name", "image"), json.keySet());
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies escape script breaking characters in publisher
     */
    @Test
    void build_shouldEscapeScriptBreakingCharactersInPublisher() {
        String publisher = "</script><!-- Verlag & Söhne";
        String result = builder().build(element("Monograph", Map.of("MD_PUBLISHER", List.of(publisher))), Optional.empty(), CTX, Locale.ENGLISH);
        assertNotNull(result);
        assertFalse(result.contains("<"));
        assertFalse(result.contains(">"));
        assertFalse(result.contains("&"));
        assertEquals(publisher, new JSONObject(result).getJSONObject("publisher").getString("name"));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies omit restricted anchor issn from is part of
     */
    @Test
    void build_shouldOmitRestrictedAnchorIssnFromIsPartOf() {
        JSONObject json = build(element("PeriodicalVolume", Map.of("MD_TITLE", List.of("Vol"))), Optional.of(element("Periodical",
                Map.of("MD_TITLE", List.of("Anchor"), "MD_ISSN", List.of(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED)))), CTX);
        JSONObject part = json.getJSONObject("isPartOf");
        assertEquals("Anchor", part.getString("name"));
        assertFalse(part.has("issn"));
        assertFalse(json.toString().contains(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED));
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies link archive component to archive parent
     */
    @Test
    void build_shouldLinkArchiveComponentToArchiveParent() {
        JsonLdContext ctx = new JsonLdContext(CTX.url(), CTX.imageUrl(), CTX.siteName(), CTX.anchorUrl(),
                new ArchiveLink("Series 1", "https://example.org/archives/A1/?selected=s1#selected"));
        JSONObject json = build(element("File", Map.of("MD_TITLE", List.of("T"), "EAD_NODE_ID", List.of("n1"))),
                Optional.of(element("Periodical", Map.of("MD_TITLE", List.of("Anchor")))), ctx);
        assertEquals("ArchiveComponent", json.getString("@type"));
        JSONObject part = json.getJSONObject("isPartOf");
        assertEquals("ArchiveComponent", part.getString("@type"));
        assertEquals("Series 1", part.getString("name"));
        assertEquals("https://example.org/archives/A1/?selected=s1#selected", part.getString("url"));
        assertEquals(Set.of("@type", "name", "url"), part.keySet());
    }

    /**
     * @see JsonLdBuilder#build(StructElement, Optional, JsonLdContext, Locale)
     * @verifies keep anchor as part of for other types
     */
    @Test
    void build_shouldKeepAnchorAsPartOfForOtherTypes() {
        JsonLdContext ctx = new JsonLdContext(CTX.url(), CTX.imageUrl(), CTX.siteName(), CTX.anchorUrl(),
                new ArchiveLink("Series 1", "https://example.org/archives/A1/?selected=s1#selected"));
        JSONObject json = build(element("PeriodicalVolume", Map.of("MD_TITLE", List.of("Vol"), "EAD_NODE_ID", List.of("n1"))),
                Optional.of(element("Periodical", Map.of("MD_TITLE", List.of("Anchor")))), ctx);
        assertEquals("PublicationVolume", json.getString("@type"));
        JSONObject part = json.getJSONObject("isPartOf");
        assertEquals("Periodical", part.getString("@type"));
        assertEquals(CTX.anchorUrl(), part.getString("url"));
        JSONObject withoutParent = build(element("File", Map.of("MD_TITLE", List.of("T"), "EAD_NODE_ID", List.of("n1"))));
        assertFalse(withoutParent.has("isPartOf"));
    }

    /**
     * @see JsonLdBuilder#buildBreadcrumbList(List)
     * @verifies number items from one
     */
    @Test
    void buildBreadcrumbList_shouldNumberItemsFromOne() {
        String result = JsonLdBuilder.buildBreadcrumbList(List.of(new BreadcrumbItem("Home", "https://example.org/viewer/"),
                new BreadcrumbItem("Anchor", "https://example.org/viewer/toc/PPN0/1/"),
                new BreadcrumbItem("Vol", "https://example.org/viewer/object/PPN1/1/")));
        assertNotNull(result);
        JSONObject json = new JSONObject(result);
        assertEquals("https://schema.org", json.getString("@context"));
        assertEquals("BreadcrumbList", json.getString("@type"));
        JSONArray elements = json.getJSONArray("itemListElement");
        assertEquals(3, elements.length());
        List<String> names = new ArrayList<>();
        for (int i = 0; i < elements.length(); i++) {
            JSONObject item = elements.getJSONObject(i);
            assertEquals("ListItem", item.getString("@type"));
            assertEquals(i + 1, item.getInt("position"));
            names.add(item.getString("name"));
        }
        assertEquals(List.of("Home", "Anchor", "Vol"), names);
        assertEquals("https://example.org/viewer/object/PPN1/1/", elements.getJSONObject(2).getString("item"));
    }

    /**
     * @see JsonLdBuilder#buildBreadcrumbList(List)
     * @verifies skip items without url
     */
    @Test
    void buildBreadcrumbList_shouldSkipItemsWithoutUrl() {
        String result = JsonLdBuilder.buildBreadcrumbList(List.of(new BreadcrumbItem("Home", "https://example.org/viewer/"),
                new BreadcrumbItem("No link", ""), new BreadcrumbItem("", "https://example.org/viewer/nameless/"),
                new BreadcrumbItem("Vol", "https://example.org/viewer/object/PPN1/1/")));
        assertNotNull(result);
        JSONArray elements = new JSONObject(result).getJSONArray("itemListElement");
        assertEquals(2, elements.length());
        assertEquals("Vol", elements.getJSONObject(1).getString("name"));
        assertEquals(2, elements.getJSONObject(1).getInt("position"));
    }

    /**
     * @see JsonLdBuilder#buildBreadcrumbList(List)
     * @verifies return null for single item
     */
    @Test
    void buildBreadcrumbList_shouldReturnNullForSingleItem() {
        assertNull(JsonLdBuilder.buildBreadcrumbList(List.of(new BreadcrumbItem("Home", "https://example.org/viewer/"))));
        assertNull(JsonLdBuilder.buildBreadcrumbList(List.of(new BreadcrumbItem("Home", "https://example.org/viewer/"),
                new BreadcrumbItem("Vol", null))));
        assertNull(JsonLdBuilder.buildBreadcrumbList(List.of()));
    }

    /**
     * @see JsonLdBuilder#buildBreadcrumbList(List)
     * @verifies escape script breaking characters
     */
    @Test
    void buildBreadcrumbList_shouldEscapeScriptBreakingCharacters() {
        String collection = "</script><!-- A & B";
        String result = JsonLdBuilder.buildBreadcrumbList(List.of(new BreadcrumbItem("Home", "https://example.org/viewer/"),
                new BreadcrumbItem(collection, "https://example.org/viewer/search/-/-/1/-/DC%3Aa/")));
        assertNotNull(result);
        assertFalse(result.contains("<"));
        assertFalse(result.contains(">"));
        assertFalse(result.contains("&"));
        assertEquals(collection, new JSONObject(result).getJSONArray("itemListElement").getJSONObject(1).getString("name"));
    }

    /**
     * @see JsonLdBuilder#isArchiveComponent(io.goobi.viewer.model.viewer.StructElementStub)
     * @verifies be true for unmapped docstruct with ead node id
     */
    @Test
    void isArchiveComponent_shouldBeTrueForUnmappedDocstructWithEadNodeId() {
        assertTrue(JsonLdBuilder.isArchiveComponent(element("File", Map.of("EAD_NODE_ID", List.of("n1")))));
    }

    /**
     * @see JsonLdBuilder#isArchiveComponent(io.goobi.viewer.model.viewer.StructElementStub)
     * @verifies be false for mapped docstruct or without ead node id
     */
    @Test
    void isArchiveComponent_shouldBeFalseForMappedDocstructOrWithoutEadNodeId() {
        assertFalse(JsonLdBuilder.isArchiveComponent(element("Monograph", Map.of("EAD_NODE_ID", List.of("n1")))));
        assertFalse(JsonLdBuilder.isArchiveComponent(element("File", Map.of())));
        assertFalse(JsonLdBuilder.isArchiveComponent(element("File",
                Map.of("EAD_NODE_ID", List.of(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED)))));
    }
}
