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
package io.goobi.viewer.model.bookmark;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes which records the query of a bookmark list matches, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class BookmarkListCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, ISSUE_1902_01_02));
    }

    private static Set<String> findPis(String query) throws Exception {
        Set<String> pis = new HashSet<>();
        for (SolrDocument doc : DataManager.getInstance()
                .getSearchIndex()
                .search(query, 0, 100, null, null, List.of(SolrConstants.PI), null, null)
                .getResults()) {
            pis.add((String) doc.getFieldValue(SolrConstants.PI));
        }
        return pis;
    }

    /**
     * @see BookmarkList#generateSolrQueryForItems()
     * @verifies match exactly the bookmarked records
     */
    @Test
    void generateSolrQueryForItems_shouldMatchExactlyTheBookmarkedRecords() throws Exception {
        BookmarkList list = new BookmarkList();
        list.addItem(new Bookmark(OPEN, null, OPEN));
        list.addItem(new Bookmark(ISSUE_1902_01_02, null, ISSUE_1902_01_02));
        String query = list.generateSolrQueryForItems();
        assertEquals(Set.of(OPEN, ISSUE_1902_01_02), findPis(query));
    }
}
