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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Collections;
import java.util.Map;

import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.viewer.collections.CollectionView;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.servlet.http.HttpSession;

class CollectionBrowseBeanTest extends AbstractTest {

    /**
     * @see CollectionBrowseBean#getCollectionHierarchy(String,String)
     * @verifies return slash-separated ancestor chain for dot-delimited collection name
     */
    @Test
    void getCollectionHierarchy_shouldReturnSlashSeparatedAncestorChainForDotDelimitedCollectionName() {
        CollectionBrowseBean bb = new CollectionBrowseBean();
        assertEquals("foo", bb.getCollectionHierarchy("x", "foo"));
        assertEquals("foo / foo.bar", bb.getCollectionHierarchy("x", "foo.bar"));
    }

    /**
     * @see CollectionBrowseBean#getDynamicCollectionView(String)
     * @verifies return null for blank name
     */
    @Test
    void getDynamicCollectionView_shouldReturnNullForBlankName() {
        CollectionBrowseBean bb = new CollectionBrowseBean();
        assertNull(bb.getDynamicCollectionView(null));
        assertNull(bb.getDynamicCollectionView(" "));
    }

    /**
     * @see CollectionBrowseBean#invalidate()
     * @verifies drop collection views and dynamic collection views
     */
    @Test
    @SuppressWarnings("unchecked")
    void invalidate_shouldDropCollectionViewsAndDynamicCollectionViews() throws Exception {
        CollectionBrowseBean bb = new CollectionBrowseBean();
        bb.initializeCollection(SolrConstants.DC);
        Map<String, CollectionView> dynamicCollectionViews = (Map<String, CollectionView>) FieldUtils.readField(bb, "dynamicCollectionViews", true);
        dynamicCollectionViews.put("dynamic", Mockito.mock(CollectionView.class));
        assertNotNull(bb.getCollection(SolrConstants.DC));
        assertNotNull(bb.getDynamicCollectionView("dynamic"));

        bb.invalidate();

        assertNull(bb.getCollection(SolrConstants.DC));
        assertEquals(Collections.emptyMap(), FieldUtils.readField(bb, "dynamicCollectionViews", true));
    }

    /**
     * @see BeanUtils#wipeSessionAttributes(HttpSession)
     * @verifies drop collection browse lists computed for the previous user
     */
    @Test
    void wipeSessionAttributes_shouldDropCollectionBrowseListsComputedForThePreviousUser() {
        CollectionBrowseBean bb = new CollectionBrowseBean();
        bb.initializeCollection(SolrConstants.DC);
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute("collectionBrowseBean")).thenReturn(bb);
        Mockito.when(session.getAttributeNames()).thenReturn(Collections.emptyEnumeration());

        BeanUtils.wipeSessionAttributes(session);

        assertNull(bb.getCollection(SolrConstants.DC));
    }
}
