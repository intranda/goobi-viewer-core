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
package io.goobi.viewer.model.search.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;

import org.junit.jupiter.api.Test;

class SimpleQueryBuilderTest {

    private static SimpleQueryBuilder allFieldsBuilder() {
        return SimpleQueryBuilder.builder().withSearchTerms(new HashMap<>()).build();
    }

    /**
     * @see SimpleQueryBuilder#build(String)
     * @verifies search annotation text next to ugcterms for term query
     */
    @Test
    void build_shouldSearchAnnotationTextNextToUgctermsForTermQuery() {
        String query = allFieldsBuilder().build("foo bar").getInternalQuery();
        assertTrue(query.contains(" UGCTERMS:(foo AND bar) ANNOTATION_TEXT:(foo AND bar) SEARCHTERMS_ARCHIVE:(foo AND bar)"), query);
    }

    /**
     * @see SimpleQueryBuilder#build(String)
     * @verifies search annotation text next to ugcterms for phrase query
     */
    @Test
    void build_shouldSearchAnnotationTextNextToUgctermsForPhraseQuery() {
        String query = allFieldsBuilder().build("\"foo bar\"").getInternalQuery();
        assertTrue(query.contains("UGCTERMS:(\"foo bar\") OR ANNOTATION_TEXT:(\"foo bar\") OR SEARCHTERMS_ARCHIVE:(\"foo bar\")"), query);
    }

    /**
     * @see SimpleQueryBuilder#build(String)
     * @verifies not add a super variant for annotation text
     */
    @Test
    void build_shouldNotSearchAnnotationTextWithoutSuperVariant() {
        String query = allFieldsBuilder().build("foo").getInternalQuery();
        assertEquals(1, query.split("ANNOTATION_TEXT:", -1).length - 1, query);
        assertFalse(query.contains("SUPERANNOTATION_TEXT"), query);
    }
}
