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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.StructElementStub;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Builds the schema.org JSON-LD object of a record.
 */
public class JsonLdBuilder {

    private static final Logger logger = LogManager.getLogger(JsonLdBuilder.class);

    private static final int MAX_DESCRIPTION_LENGTH = 5000;
    private static final int MAX_HEADLINE_LENGTH = 110;
    private static final String TYPE = "@type";
    private static final String NAME = "name";
    private static final String URL = "url";
    private static final String IS_PART_OF = "isPartOf";

    private final MetadataRoleResolver resolver;
    private final DateNormalizer dateNormalizer;
    private final Function<String, Optional<String>> licenseUrl;

    /**
     * Creates a new JsonLdBuilder instance.
     *
     * @param resolver resolves metadata roles to values
     * @param dateNormalizer normalizes the record's date
     * @param licenseUrl converts a licence value to its URL; empty if the value has no URL
     */
    public JsonLdBuilder(MetadataRoleResolver resolver, DateNormalizer dateNormalizer, Function<String, Optional<String>> licenseUrl) {
        this.resolver = resolver;
        this.dateNormalizer = dateNormalizer;
        this.licenseUrl = licenseUrl;
    }

    /**
     * Builds the JSON-LD object of a record for embedding in a script element.
     *
     * @param top the record; must not be null
     * @param anchor the anchor record, if any
     * @param ctx request-specific URLs and site name; must not be null
     * @param locale locale for language-specific metadata
     * @return JSON string in which angle brackets and ampersands are Unicode-escaped; null if serialization fails
     * @should write no catalogue properties without catalogue fields
     * @should write catalogue properties
     * @should write doi as identifier and same as
     * @should write isbn only for book
     * @should write issn on periodical and on part of volume
     * @should write volume and issue number
     * @should write license only as url
     * @should omit language without iso code
     * @should not include restricted catalogue values
     * @should escape script breaking characters in publisher
     * @should link volume to anchor with mapped type
     * @should write start year only for date range
     * @should use date created for visual artwork
     * @should escape script breaking characters in name
     * @should escape angle brackets in description
     * @should fall back to label for name
     * @should write headline for scholarly article max 110 chars
     * @should write holding archive as archive organization
     * @should omit image if context has none
     * @should not use sentence as description
     * @should not include restricted description
     * @should skip markup only description value
     * @should take first language convertible to iso code
     * @should omit restricted anchor issn from is part of
     * @should link archive component to archive parent
     * @should keep anchor as part of for other types
     */
    public String build(StructElement top, Optional<StructElement> anchor, JsonLdContext ctx, Locale locale) {
        try {
            SchemaOrgType type = typeOf(top);
            JSONObject json = new JSONObject();
            json.put("@context", "https://schema.org");
            json.put(TYPE, type.getSchemaName());
            json.put("@id", ctx.url());
            json.put(URL, ctx.url());
            Optional<String> name = getName(top, locale);
            name.ifPresent(n -> json.put(NAME, n));
            resolver.getFirstValue(top, MetadataRole.DESCRIPTION, locale, SeoValueFormatter::hasPlainText)
                    .map(SeoValueFormatter::toPlainText)
                    .ifPresent(d -> json.put("description", SeoValueFormatter.truncate(d, MAX_DESCRIPTION_LENGTH)));
            JSONArray persons = persons(top, locale);
            if (!persons.isEmpty()) {
                json.put("creator", persons);
            }
            if (StringUtils.isNotEmpty(ctx.imageUrl())) {
                json.put("image", ctx.imageUrl());
            }
            if (type.isArticle()) {
                name.ifPresent(n -> json.put("headline", SeoValueFormatter.truncate(n, MAX_HEADLINE_LENGTH)));
                if (!persons.isEmpty()) {
                    json.put("author", persons);
                }
            }
            dateNormalizer.normalize(top, locale).ifPresent(d -> json.put(type.getDateProperty(), d.toSchemaOrg()));
            if (type.getOrganizationProperty() != null && StringUtils.isNotBlank(ctx.siteName())) {
                json.put(type.getOrganizationProperty(),
                        new JSONObject().put(TYPE, type.getOrganizationType()).put(NAME, ctx.siteName()));
            }
            addCatalogueProperties(json, top, type, locale);
            if (type == SchemaOrgType.ARCHIVE_COMPONENT && ctx.archiveParent() != null) {
                json.put(IS_PART_OF, new JSONObject().put(TYPE, SchemaOrgType.ARCHIVE_COMPONENT.getSchemaName())
                        .put(NAME, ctx.archiveParent().name())
                        .put(URL, ctx.archiveParent().url()));
            } else {
                anchor.filter(a -> StringUtils.isNotEmpty(ctx.anchorUrl())).ifPresent(a -> json.put(IS_PART_OF, partOf(a, type, ctx, locale)));
            }
            return escape(json.toString());
        } catch (JSONException e) {
            logger.error("Could not build JSON-LD for record: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Builds the schema.org BreadcrumbList of a record for embedding in a script element.
     *
     * @param items entries from the start page down to the record; entries without name or URL are skipped
     * @return JSON string in which angle brackets and ampersands are Unicode-escaped; null if fewer than two entries remain or serialization
     *         fails
     * @should number items from one
     * @should skip items without url
     * @should return null for single item
     * @should escape script breaking characters
     */
    public static String buildBreadcrumbList(List<BreadcrumbItem> items) {
        try {
            JSONArray elements = new JSONArray();
            for (BreadcrumbItem item : items) {
                if (StringUtils.isBlank(item.name()) || StringUtils.isBlank(item.url())) {
                    continue;
                }
                elements.put(new JSONObject().put(TYPE, "ListItem")
                        .put("position", elements.length() + 1)
                        .put(NAME, item.name())
                        .put("item", item.url()));
            }
            if (elements.length() < 2) {
                return null;
            }
            JSONObject json = new JSONObject();
            json.put("@context", "https://schema.org");
            json.put(TYPE, "BreadcrumbList");
            json.put("itemListElement", elements);
            return escape(json.toString());
        } catch (JSONException e) {
            logger.error("Could not build JSON-LD breadcrumb list: {}", e.getMessage());
            return null;
        }
    }

    private void addCatalogueProperties(JSONObject json, StructElement top, SchemaOrgType type, Locale locale) {
        resolver.getFirstValue(top, MetadataRole.LANGUAGE, locale, v -> SeoValueFormatter.toIso2Language(v).isPresent())
                .flatMap(SeoValueFormatter::toIso2Language)
                .ifPresent(l -> json.put("inLanguage", l));
        Optional<String> doiUrl = resolver.getFirstValue(top, MetadataRole.DOI, locale, v -> SeoValueFormatter.toBareDoi(v).isPresent())
                .flatMap(SeoValueFormatter::toDoiUrl);
        List<String> identifiers = new ArrayList<>(2);
        resolver.getFirstValue(top, MetadataRole.URN, locale).ifPresent(identifiers::add);
        doiUrl.ifPresent(identifiers::add);
        if (identifiers.size() == 1) {
            json.put("identifier", identifiers.get(0));
        } else if (identifiers.size() > 1) {
            json.put("identifier", new JSONArray(identifiers));
        }
        doiUrl.ifPresent(d -> json.put("sameAs", d));
        resolver.getFirstValue(top, MetadataRole.PUBLISHER, locale)
                .ifPresent(p -> json.put("publisher", new JSONObject().put(TYPE, "Organization").put(NAME, p)));
        resolver.getFirstValue(top, MetadataRole.PLACE, locale)
                .ifPresent(p -> json.put("locationCreated", new JSONObject().put(TYPE, "Place").put(NAME, p)));
        resolver.getFirstValue(top, MetadataRole.LICENSE, locale, v -> licenseUrl.apply(v).isPresent())
                .flatMap(licenseUrl)
                .ifPresent(l -> json.put("license", l));
        if (type == SchemaOrgType.BOOK) {
            resolver.getFirstValue(top, MetadataRole.ISBN, locale).ifPresent(i -> json.put("isbn", i));
        }
        if (type == SchemaOrgType.PERIODICAL) {
            resolver.getFirstValue(top, MetadataRole.ISSN, locale).ifPresent(i -> json.put("issn", i));
        }
        if (type.getNumberProperty() != null) {
            resolver.getFirstValue(top, MetadataRole.VOLUME, locale).ifPresent(n -> json.put(type.getNumberProperty(), n));
        }
    }

    private JSONObject partOf(StructElement anchor, SchemaOrgType workType, JsonLdContext ctx, Locale locale) {
        JSONObject part = new JSONObject();
        SchemaOrgType anchorType = typeOf(anchor);
        part.put(TYPE, anchorType.getSchemaName());
        getName(anchor, locale).ifPresent(n -> part.put(NAME, n));
        part.put(URL, ctx.anchorUrl());
        boolean serial = workType == SchemaOrgType.PUBLICATION_VOLUME || workType == SchemaOrgType.PUBLICATION_ISSUE;
        if (serial && anchorType == SchemaOrgType.PERIODICAL) {
            resolver.getFirstValue(anchor, MetadataRole.ISSN, locale).ifPresent(i -> part.put("issn", i));
        }
        return part;
    }

    /**
     * Checks whether the element is written as schema.org ArchiveComponent.
     *
     * @param element element to check
     * @return true if the element has a valid EAD node ID and its docstruct type is not mapped to another schema.org type
     * @should be true for unmapped docstruct with ead node id
     * @should be false for mapped docstruct or without ead node id
     */
    public static boolean isArchiveComponent(StructElementStub element) {
        return typeOf(element) == SchemaOrgType.ARCHIVE_COMPONENT;
    }

    private static SchemaOrgType typeOf(StructElementStub element) {
        List<String> eadNodeIds = element.getMetadataFields().get(SolrConstants.EAD_NODE_ID);
        boolean hasEad = eadNodeIds != null && eadNodeIds.stream().anyMatch(MetadataRoleResolver::isValidValue);
        return SchemaOrgTypeMapper.map(element.getDocStructType(), hasEad);
    }

    /**
     * Returns the name of the element, falling back to its label.
     *
     * @param element element to name
     * @param locale current language
     * @return title value or label; empty if neither is valid
     */
    public Optional<String> getName(StructElementStub element, Locale locale) {
        Optional<String> title = resolver.getFirstValue(element, MetadataRole.TITLE, locale);
        if (title.isPresent()) {
            return title;
        }
        return Optional.ofNullable(element.getLabel()).filter(MetadataRoleResolver::isValidValue);
    }

    private JSONArray persons(StructElementStub element, Locale locale) {
        JSONArray persons = new JSONArray();
        for (String creator : resolver.getValues(element, MetadataRole.CREATOR, locale)) {
            persons.put(new JSONObject().put(TYPE, "Person").put(NAME, creator));
        }
        return persons;
    }

    private static String escape(String json) {
        return json.replace("<", "\\u003C").replace(">", "\\u003E").replace("&", "\\u0026");
    }
}
