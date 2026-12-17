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
package io.goobi.viewer.solr.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

class IndexAccessIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String COLLECTION_QUERY = "+DC:" + IndexTestRecords.COLLECTION + " +ISWORK:true";
    private static final String IP_ONLY_QUERY = "+PI:" + IndexTestRecords.IP_ONLY;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        DataManager.getInstance().getLicenseTypeCache().invalidate();
    }

    /**
     * @see IndexAccess#getHitCount(String)
     * @verifies count only open works anonymously
     */
    @Test
    void getHitCount_shouldCountOnlyOpenWorksAnonymously() throws Exception {
        long anonymous = IndexAccess.anonymous().getHitCount(COLLECTION_QUERY);
        long unrestricted = IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).getHitCount(COLLECTION_QUERY);

        assertTrue(anonymous > 0, "anonymous: " + anonymous);
        assertTrue(anonymous < unrestricted, "anonymous: " + anonymous + ", unrestricted: " + unrestricted);
        assertEquals(0, IndexAccess.anonymous().getHitCount(COLLECTION_QUERY + " " + IP_ONLY_QUERY));
        assertEquals(1, IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).getHitCount(COLLECTION_QUERY + " " + IP_ONLY_QUERY));
    }

    /**
     * @see IndexAccess#aggregatedQuery(String, boolean)
     * @verifies find no works for query whose terms analyse to nothing
     */
    @Test
    void aggregatedQuery_shouldFindNoWorksForQueryWhoseTermsAnalyseToNothing() throws Exception {
        IndexAccess index = IndexAccess.anonymous();

        assertTrue(index.getHitCount(index.aggregatedQuery(COLLECTION_QUERY, false)) > 0);
        assertEquals(0, index.getHitCount(index.aggregatedQuery("DEFAULT:(@)", false)));
        assertEquals(0, index.getHitCount(index.aggregatedQuery("DEFAULT:(@)", true)));
    }

    /**
     * @see IndexAccess#getFirstDoc(String, List)
     * @verifies not return restricted work anonymously
     */
    @Test
    void getFirstDoc_shouldNotReturnRestrictedWorkAnonymously() throws Exception {
        assertNull(IndexAccess.anonymous().getFirstDoc(IP_ONLY_QUERY, List.of(SolrConstants.PI)));
        assertNull(IndexAccess.filtered().getFirstDoc(IP_ONLY_QUERY, List.of(SolrConstants.PI)));
    }

    /**
     * @see IndexAccess#getFirstDoc(String, List)
     * @verifies return restricted work unrestricted
     */
    @Test
    void getFirstDoc_shouldReturnRestrictedWorkUnrestricted() throws Exception {
        assertNotNull(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getFirstDoc(IP_ONLY_QUERY, List.of(SolrConstants.PI)));
    }
}
