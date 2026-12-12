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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;

/**
 * @author florian
 *
 */
class SearchHitsNotifierIT extends AbstractDatabaseAndSolrEnabledTest {

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @throws java.lang.Exception
     */
    @Override
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * Test method for {@link io.goobi.viewer.servlets.rest.search.SearchHitsNotificationResource#sendNewHitsNotifications()}.
     * 
     * @throws ViewerConfigurationException
     * @throws DAOException
     * @throws IndexUnreachableException
     * @throws PresentationException
     * @verifies return new hits when count exceeds last hits count
     */
    @Test
    void getNewHits_shouldReturnNewHitsWhenCountExceedsLastHitsCount() throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        TestUtils.mockFacesContext();

        DataManager.getInstance().getConfiguration().overrideValue("search.resultGroups[@enabled]", false);
        SearchHitsNotifier resource = new SearchHitsNotifier();
        Search search = new Search();
        search.setQuery("ISWORK:*");
        int lastHitsCount = 10;
        search.setLastHitsCount(lastHitsCount);
        search.setPage(1);
        List<SearchHit> newHits = resource.getNewHits(search);
        assertFalse(newHits.isEmpty());
        assertEquals(Math.min(search.getLastHitsCount() - lastHitsCount, 100), newHits.size());
    }

    /**
     * @see SearchHitsNotifier#getNewHits(Search)
     * @verifies skip search whose stored query carries local parameters
     */
    @Test
    void getNewHits_shouldSkipSearchWhoseStoredQueryCarriesLocalParameters()
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        TestUtils.mockFacesContext();

        DataManager.getInstance().getConfiguration().overrideValue("search.resultGroups[@enabled]", false);
        Search search = new Search();
        search.setQuery("_query_:\"{!join from=PI_TOPSTRUCT to=PI}ISWORK:*\"");
        search.setLastHitsCount(0);
        search.setPage(1);
        List<SearchHit> newHits = new SearchHitsNotifier().getNewHits(search);
        assertTrue(newHits.isEmpty());
        assertEquals(0, search.getLastHitsCount());
    }

    /**
     * @see SearchHitsNotifier#getNewHits(Search)
     * @verifies accept stored query with legacy date item join
     */
    @Test
    void getNewHits_shouldAcceptStoredQueryWithLegacyDateItemJoin()
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        TestUtils.mockFacesContext();

        DataManager.getInstance().getConfiguration().overrideValue("search.resultGroups[@enabled]", false);
        Search search = new Search();
        String range = "[10000101 TO 29991231]";
        search.setQuery("ISWORK:true (YEARMONTHDAY:" + range + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}YEARMONTHDAY:" + range + "\")");
        search.setLastHitsCount(0);
        search.setPage(1);
        List<SearchHit> newHits = new SearchHitsNotifier().getNewHits(search);
        assertFalse(newHits.isEmpty());
        assertTrue(search.getLastHitsCount() > 0);
    }
}
