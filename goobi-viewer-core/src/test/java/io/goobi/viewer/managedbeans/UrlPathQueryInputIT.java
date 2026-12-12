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
package io.goobi.viewer.managedbeans;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;

import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.exceptions.IllegalUrlParameterException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that values from URL path segments reach the index only as values, never as query syntax.
 */
class UrlPathQueryInputIT extends AbstractDatabaseAndSolrEnabledTest {

    /** Title word of the restricted chapter of {@link IndexTestRecords#OPEN_WORK_RESTRICTED_CHAPTER}. */
    private static final String RESTRICTED_CHAPTER_TITLE_TERM = "Siegel";

    /** Word that occurs nowhere in the test index. */
    private static final String CONTROL_TERM = "Quatschwortxyz";

    private static final String NESTED_JOIN = "_query_:\"{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:%s\"";

    private static final String OPEN_WORK_COLLECTION = "idxmisch";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN_WORK_RESTRICTED_CHAPTER));
    }

    private static TermBrowseBean newTermBrowseBean(String filterQuery) throws IllegalAccessException {
        NavigationHelper navigationHelper = Mockito.mock(NavigationHelper.class);
        Mockito.when(navigationHelper.getSubThemeDiscriminatorQuerySuffix()).thenReturn("");
        Mockito.when(navigationHelper.getLocale()).thenReturn(Locale.ENGLISH);
        Mockito.when(navigationHelper.getLocaleString()).thenReturn("en");
        TermBrowseBean bean = new TermBrowseBean();
        FieldUtils.writeField(bean, "navigationHelper", navigationHelper, true);
        bean.setBrowsingMenuField("MD_SHELFMARK");
        bean.setFilterQuery(filterQuery);
        return bean;
    }

    /**
     * @see TermBrowseBean#searchTerms()
     * @verifies reject filter query with local parameters
     */
    @Test
    void searchTerms_shouldRejectFilterQueryWithLocalParameters() throws Exception {
        String probe = "+" + NESTED_JOIN + " +PI:" + OPEN_WORK_RESTRICTED_CHAPTER;
        for (String term : List.of(RESTRICTED_CHAPTER_TITLE_TERM, CONTROL_TERM)) {
            TermBrowseBean bean = newTermBrowseBean(probe.formatted(term));
            PresentationException e = assertThrows(PresentationException.class, bean::searchTerms, term);
            assertInstanceOf(IllegalUrlParameterException.class, e.getCause());
        }
        TermBrowseBean bean = newTermBrowseBean("+DC:" + OPEN_WORK_COLLECTION);
        assertDoesNotThrow(bean::searchTerms);
    }

    /**
     * Returns the number of sitelink hits for the given value; -1 if the index rejects the query, which happens for a phrase that is not a
     * number on a numeric field.
     */
    private static int sitelinkHits(String value) throws Exception {
        SitelinkBean bean = new SitelinkBean();
        bean.setValue(value);
        try {
            bean.searchAction();
        } catch (PresentationException e) {
            return -1;
        }
        return bean.getHits() == null ? 0 : bean.getHits().size();
    }

    /**
     * @see SitelinkBean#searchAction()
     * @verifies match the value as a phrase
     */
    @Test
    void searchAction_shouldMatchTheValueAsAPhrase() throws Exception {
        String probe = "1\" +(+" + NESTED_JOIN + " +PI:" + OPEN_WORK_RESTRICTED_CHAPTER + ") -DEFAULT:\"zzqq";
        int hits = sitelinkHits(probe.formatted(RESTRICTED_CHAPTER_TITLE_TERM));
        assertTrue(hits <= 0, String.valueOf(hits));
        assertEquals(sitelinkHits(probe.formatted(CONTROL_TERM)), hits);
        // A value that closes the phrase would otherwise add clauses of its own
        int closingQuote = sitelinkHits("1\" OR PI:\"" + OPEN_WORK_RESTRICTED_CHAPTER);
        assertTrue(closingQuote <= 0, String.valueOf(closingQuote));
    }

    /**
     * @see SearchHelper#getFirstRecordPiAndPageType(String,String,boolean,boolean,String)
     * @verifies match the value literally
     */
    @Test
    void getFirstRecordPiAndPageType_shouldMatchTheValueLiterally() throws Exception {
        String probe = "x OR (+" + NESTED_JOIN + " +PI:" + OPEN_WORK_RESTRICTED_CHAPTER + ")";
        assertNull(SearchHelper.getFirstRecordPiAndPageType("DC", probe.formatted(RESTRICTED_CHAPTER_TITLE_TERM), true, true, "."));
        assertNull(SearchHelper.getFirstRecordPiAndPageType("DC", probe.formatted(CONTROL_TERM), true, true, "."));
        assertNotNull(SearchHelper.getFirstRecordPiAndPageType("DC", OPEN_WORK_COLLECTION, true, true, "."));
    }

    /**
     * @see SearchHelper#getFirstRecordPiAndPageType(String,String,boolean,boolean,String)
     * @verifies return null for field that is not a plain field name
     */
    @Test
    void getFirstRecordPiAndPageType_shouldReturnNullForFieldThatIsNotAPlainFieldName() throws Exception {
        for (String field : List.of("DC:x OR PI", "_query_", "DC ", "{!join from=PI_TOPSTRUCT to=PI}DC")) {
            assertNull(SearchHelper.getFirstRecordPiAndPageType(field, OPEN_WORK_COLLECTION, true, true, "."), field);
        }
    }
}
