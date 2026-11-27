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

/**
 * Schema.org types a record can be mapped to, with the properties that differ between them.
 */
public enum SchemaOrgType {

    BOOK("Book", "datePublished", null),
    MANUSCRIPT("Manuscript", "dateCreated", null),
    PERIODICAL("Periodical", "datePublished", null),
    PUBLICATION_VOLUME("PublicationVolume", "datePublished", null),
    PUBLICATION_ISSUE("PublicationIssue", "datePublished", null),
    SCHOLARLY_ARTICLE("ScholarlyArticle", "datePublished", null),
    MAP("Map", "datePublished", null),
    VISUAL_ARTWORK("VisualArtwork", "dateCreated", null),
    ARCHIVE_COMPONENT("ArchiveComponent", "dateCreated", "holdingArchive"),
    CREATIVE_WORK("CreativeWork", "dateCreated", "provider");

    private final String schemaName;
    private final String dateProperty;
    private final String organizationProperty;

    SchemaOrgType(String schemaName, String dateProperty, String organizationProperty) {
        this.schemaName = schemaName;
        this.dateProperty = dateProperty;
        this.organizationProperty = organizationProperty;
    }

    /**
     * Returns the type name as used in the JSON-LD {@code @type}.
     *
     * @return schema.org type name
     */
    public String getSchemaName() {
        return schemaName;
    }

    /**
     * Returns the property that carries the record's date for this type.
     *
     * @return {@code datePublished} or {@code dateCreated}
     */
    public String getDateProperty() {
        return dateProperty;
    }

    /**
     * Checks whether this type is an article, which carries a headline and an author.
     *
     * @return true for scholarly articles; false otherwise
     */
    public boolean isArticle() {
        return this == SCHOLARLY_ARTICLE;
    }

    /**
     * Returns the property that names the organization holding the record.
     *
     * @return {@code holdingArchive} or {@code provider}; null if the type has none
     */
    public String getOrganizationProperty() {
        return organizationProperty;
    }

    /**
     * Returns the schema.org type of an organization property's value.
     *
     * @return {@code ArchiveOrganization} for {@code holdingArchive}, {@code Organization} otherwise
     */
    public String getOrganizationType() {
        return this == ARCHIVE_COMPONENT ? "ArchiveOrganization" : "Organization";
    }

    /**
     * Returns the property that carries the volume or issue number for this type.
     *
     * @return {@code volumeNumber}, {@code issueNumber}; null if the type has none
     */
    public String getNumberProperty() {
        return switch (this) {
            case PUBLICATION_VOLUME -> "volumeNumber";
            case PUBLICATION_ISSUE -> "issueNumber";
            default -> null;
        };
    }
}
