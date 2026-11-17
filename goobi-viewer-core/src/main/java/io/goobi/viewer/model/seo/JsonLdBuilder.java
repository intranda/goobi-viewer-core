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

import java.util.List;
import java.util.Locale;
import java.util.Optional;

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

    private final MetadataRoleResolver resolver;
    private final DateNormalizer dateNormalizer;

    /**
     * Creates a new JsonLdBuilder instance.
     *
     * @param resolver resolves metadata roles to values
     * @param dateNormalizer normalizes the record's date
     */
    public JsonLdBuilder(MetadataRoleResolver resolver, DateNormalizer dateNormalizer) {
        this.resolver = resolver;
        this.dateNormalizer = dateNormalizer;
    }

    /**
     * Builds the JSON-LD object of a record for embedding in a script element.
     *
     * @param top the record; must not be null
     * @param anchor the anchor record, if any
     * @param ctx request-specific URLs and site name; must not be null
     * @param locale locale for language-specific metadata
     * @return JSON string in which angle brackets and ampersands are Unicode-escaped; null if serialization fails
     * @should write only properties of stage one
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
     */
    public String build(StructElement top, Optional<StructElement> anchor, JsonLdContext ctx, Locale locale) {
        try {
            SchemaOrgType type = typeOf(top);
            JSONObject json = new JSONObject();
            json.put("@context", "https://schema.org");
            json.put(TYPE, type.getSchemaName());
            json.put("@id", ctx.url());
            json.put(URL, ctx.url());
            Optional<String> name = nameOf(top, locale);
            name.ifPresent(n -> json.put(NAME, n));
            resolver.getFirstValue(top, MetadataRole.DESCRIPTION, locale)
                    .map(SeoValueFormatter::toPlainText)
                    .filter(StringUtils::isNotEmpty)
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
            anchor.filter(a -> StringUtils.isNotEmpty(ctx.anchorUrl())).ifPresent(a -> json.put("isPartOf", partOf(a, ctx, locale)));
            return escape(json.toString());
        } catch (JSONException e) {
            logger.error("Could not build JSON-LD for record: {}", e.getMessage());
            return null;
        }
    }

    private JSONObject partOf(StructElement anchor, JsonLdContext ctx, Locale locale) {
        JSONObject part = new JSONObject();
        part.put(TYPE, typeOf(anchor).getSchemaName());
        nameOf(anchor, locale).ifPresent(n -> part.put(NAME, n));
        part.put(URL, ctx.anchorUrl());
        return part;
    }

    private static SchemaOrgType typeOf(StructElementStub element) {
        List<String> eadNodeIds = element.getMetadataFields().get(SolrConstants.EAD_NODE_ID);
        boolean hasEad = eadNodeIds != null && eadNodeIds.stream().anyMatch(MetadataRoleResolver::isValidValue);
        return SchemaOrgTypeMapper.map(element.getDocStructType(), hasEad);
    }

    private Optional<String> nameOf(StructElementStub element, Locale locale) {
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
