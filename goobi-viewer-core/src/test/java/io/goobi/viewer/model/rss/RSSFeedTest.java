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
package io.goobi.viewer.model.rss;

import java.util.Collections;
import java.util.List;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.rometools.rome.feed.synd.SyndFeed;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;

class RSSFeedTest extends AbstractDatabaseAndSolrEnabledTest {

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractDatabaseAndSolrEnabledTest.setUpClass();
    }

    /**
     * @verifies return non null synd feed with requested number of entries
     * @see RSSFeed#createRss(String, String, int)
     */
    @Test
    void createRss_shouldReturnNonNullSyndFeedWithRequestedNumberOfEntries() throws Exception {
        SyndFeed feed = RSSFeed.createRss("https://example.com", "PI:*", null, "en", 10, null, true);
        Assertions.assertNotNull(feed);
        Assertions.assertEquals(10, feed.getEntries().size());
        // TODO in-detail assertions
    }

    /**
     * @verifies return non null channel with requested number of items
     * @see RSSFeed#createRssFeed(String, String, int)
     */
    @Test
    void createRssFeed_shouldReturnNonNullChannelWithRequestedNumberOfItems() throws Exception {
        Channel channel = RSSFeed.createRssFeed("https://example.com", "PI:*", null, 10, "en", null, true);
        Assertions.assertNotNull(channel);
        Assertions.assertEquals(10, channel.getItems().size());
        // TODO in-detail assertions
    }

    /**
     * @see RSSFeed#createRssFeed(String, String, List, int, String, String, boolean)
     * @verifies produce feed correctly
     */
    @Test
    void createRssFeed_shouldProduceFeedCorrectly() throws Exception {
        // Verify that the feed contains correct metadata (title, link, language) and non-empty items
        String rootPath = "https://example.com/viewer";
        Channel channel = RSSFeed.createRssFeed(rootPath, "PI:*", Collections.emptyList(), 5, "de", null, true);
        Assertions.assertNotNull(channel);
        // Feed link should match the provided rootPath
        Assertions.assertEquals(rootPath, channel.getLink());
        // Feed language should match the requested language
        Assertions.assertEquals("de", channel.getLanguage());
        // Feed title should come from configuration
        Assertions.assertEquals(DataManager.getInstance().getConfiguration().getRssTitle(), channel.getTitle());
        // Feed description should come from configuration
        Assertions.assertEquals(DataManager.getInstance().getConfiguration().getRssDescription(), channel.getDescription());
        // Publication date must be set
        Assertions.assertNotNull(channel.getPubDate());
        // Number of items should not exceed the requested count
        Assertions.assertTrue(channel.getItems().size() <= 5);
        Assertions.assertFalse(channel.getItems().isEmpty());
        // Each item should have a non-blank title
        for (RssItem item : channel.getItems()) {
            Assertions.assertNotNull(item.getTitle());
        }
    }

    /**
     * @see RSSFeed#limitItems(int)
     * @verifies limit items to configured maximum
     */
    @Test
    void limitItems_shouldLimitItemsToConfiguredMaximum() {
        Assertions.assertEquals(DataManager.getInstance().getConfiguration().getWebApiMaxResultRows(), RSSFeed.limitItems(Integer.MAX_VALUE));
    }

    /**
     * @see RSSFeed#limitItems(int)
     * @verifies return configured feed items for negative value
     */
    @Test
    void limitItems_shouldReturnConfiguredFeedItemsForNegativeValue() {
        Assertions.assertEquals(DataManager.getInstance().getConfiguration().getRssFeedItems(), RSSFeed.limitItems(-1));
    }

    /**
     * @see RSSFeed#buildOwnerQuery(SolrDocument)
     * @verifies build query from IDDOC_OWNER
     */
    @Test
    void buildOwnerQuery_shouldBuildQueryFromIDDOC_OWNER() throws Exception {
        SolrDocument pageDoc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc("+" + SolrConstants.DOCTYPE + ":" + DocType.PAGE.name() + " +" + SolrConstants.IDDOC_OWNER + ":*", null);
        Assertions.assertNotNull(pageDoc, "test index must contain pages with an owner");
        String ownerIddoc = (String) pageDoc.getFirstValue(SolrConstants.IDDOC_OWNER);

        String query = RSSFeed.buildOwnerQuery(pageDoc);
        Assertions.assertEquals(SolrConstants.IDDOC + ":\"" + ownerIddoc + "\"", query);
        SolrDocument ownerDoc = DataManager.getInstance().getSearchIndex().getFirstDoc(query, null);
        Assertions.assertNotNull(ownerDoc);
        Assertions.assertEquals(DocType.DOCSTRCT.name(), ownerDoc.getFieldValue(SolrConstants.DOCTYPE));
    }

    /**
     * @see RSSFeed#buildOwnerQuery(SolrDocument)
     * @verifies return null if page has no owner
     */
    @Test
    void buildOwnerQuery_shouldReturnNullIfPageHasNoOwner() {
        SolrDocument pageDoc = new SolrDocument();
        pageDoc.setField(SolrConstants.DOCTYPE, DocType.PAGE.name());
        pageDoc.setField(SolrConstants.IDDOC_PARENT, "1");
        Assertions.assertNull(RSSFeed.buildOwnerQuery(pageDoc));
    }
}
