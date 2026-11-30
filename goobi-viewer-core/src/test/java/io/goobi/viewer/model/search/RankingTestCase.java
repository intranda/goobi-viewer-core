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

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A single reference case for the ranking regression test set (loaded from ranking_testset.json).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RankingTestCase {

    /** Short identifier used as the dynamic test name. */
    public String id;
    /** Human-readable description of what the case verifies. */
    public String description;
    /** Raw user query string (goes through the production search path). */
    public String query;
    /** Sort field; defaults to relevance so the boost decides ordering. */
    public String sort = "RELEVANCE";
    /** Language for language-aware sorting/boosting. */
    public String language = "en";
    /** Optional additional filter queries. */
    public List<String> filters = new ArrayList<>();
    /** SearchAggregationType name. */
    public String aggregation = "AGGREGATE_TO_TOPSTRUCT";
    /** Ordered list of PIs; each must rank above the next in the actual result. */
    public List<String> expectedOrder = new ArrayList<>();
    /** Optional: PIs that must appear within the top k hits. */
    public MustContainTopK mustContainTopK;
    /** Optional: per-case boosting configuration override (pins weights and conditions). */
    public Boosting boosting;

    /** Optional top-k containment expectation. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MustContainTopK {
        public int k;
        public List<String> pis = new ArrayList<>();
    }

    /** Per-case boosting override. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Boosting {
        public Boolean enabled;
        public Float factor;
        public List<Field> fields;
    }

    /** A single boost field within a per-case boosting override. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Field {
        public String field;
        public float weight = 1.0f;
        public String condition;
    }
}
