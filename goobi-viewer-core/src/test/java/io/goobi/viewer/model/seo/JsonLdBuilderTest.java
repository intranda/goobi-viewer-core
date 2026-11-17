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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.model.viewer.StructElement;

class JsonLdBuilderTest {

    private static final JsonLdContext CTX = new JsonLdContext("https://example.org/object/PPN1/1/", "https://example.org/img.jpg",
            "Example Library", "https://example.org/toc/PPN0/1/");

    private static JsonLdBuilder builder() {
        MetadataRoleResolver roles = new MetadataRoleResolver(role -> switch (role) {
            case TITLE -> List.of("MD_TITLE");
            case CREATOR -> List.of("MD_CREATOR");
            case DATE -> List.of("MD_YEARPUBLISH");
            case DESCRIPTION -> List.of("MD_ABSTRACT");
            default -> List.of();
        }, role -> false, () -> Locale.ENGLISH);
        return new JsonLdBuilder(roles, new DateNormalizer(roles));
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
     * @verifies write only properties of stage one
     */
    @Test
    void build_shouldWriteOnlyPropertiesOfStageOne() {
        JSONObject json = build(element("Monograph", Map.of("MD_TITLE", List.of("Title"), "MD_CREATOR", List.of("Max Mustermann"),
                "MD_ABSTRACT", List.of("Text"), "MD_YEARPUBLISH", List.of("1900"), "MD_ISBN", List.of("123"), "MD_LANGUAGE", List.of("de"))),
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
                new JsonLdContext(CTX.url(), null, CTX.siteName(), null));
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
}
