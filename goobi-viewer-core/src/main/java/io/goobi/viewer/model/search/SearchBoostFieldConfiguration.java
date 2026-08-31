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
package io.goobi.viewer.model.search;

/**
 * Configuration element for a single Solr field that contributes to the relevance boost query.
 */
public class SearchBoostFieldConfiguration {

    /** Default query-independent restriction clause; matches every record (anchors and works alike). */
    public static final String DEFAULT_CONDITION = "PI:*";

    private final String field;
    private final float weight;
    private final String condition;

    /**
     *
     * @param field Solr field name to boost
     * @param weight relative weight of this field
     * @param condition query-independent restriction clause deciding which records the boost applies to (e.g. ISANCHOR:true)
     */
    public SearchBoostFieldConfiguration(String field, float weight, String condition) {
        this.field = field;
        this.weight = weight;
        this.condition = condition;
    }

    /**
     * @return the Solr field name to boost
     */
    public String getField() {
        return field;
    }

    /**
     * @return the relative weight of this field
     */
    public float getWeight() {
        return weight;
    }

    /**
     * @return the query-independent restriction clause deciding which records the boost applies to
     */
    public String getCondition() {
        return condition;
    }
}
