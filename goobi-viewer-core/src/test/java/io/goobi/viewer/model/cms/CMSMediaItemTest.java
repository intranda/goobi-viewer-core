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
package io.goobi.viewer.model.cms;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.model.cms.media.CMSMediaItem;
import io.goobi.viewer.model.cms.media.CMSMediaItem.Priority;
import io.goobi.viewer.model.security.user.User;

class CMSMediaItemTest extends AbstractDatabaseEnabledTest {

    /**
     * @see CMSMediaItem#setImportant(boolean)
     * @verifies toggle priority between default and important
     */
    @Test
    void setImportant_shouldTogglePriorityBetweenDefaultAndImportant() {
        CMSMediaItem media = new CMSMediaItem();
        Assertions.assertFalse(media.isImportant());
        Assertions.assertEquals(Priority.DEFAULT, media.getPriority());
        media.setImportant(true);
        Assertions.assertTrue(media.isImportant());
        Assertions.assertEquals(Priority.IMPORTANT, media.getPriority());
    }

    /**
     * @see CMSMediaItem#getContentType()
     * @verifies return webp content type for webp file
     */
    @Test
    void getContentType_shouldReturnWebpContentTypeForWebpFile() {
        CMSMediaItem media = new CMSMediaItem();
        media.setFileName("image.webp");
        Assertions.assertEquals(CMSMediaItem.CONTENT_TYPE_WEBP, media.getContentType());
        media.setFileName("image.WEBP");
        Assertions.assertEquals(CMSMediaItem.CONTENT_TYPE_WEBP, media.getContentType());
    }

    /**
     * @param id category id
     * @return category with the given id
     */
    private static CMSCategory category(long id) {
        CMSCategory category = new CMSCategory("category" + id);
        category.setId(id);
        return category;
    }

    /**
     * @param cmsAdmin whether the user has CMS rights
     * @param allCategories whether the user has rights for all categories
     * @param allowedCategories categories the user is restricted to
     * @return mocked user
     */
    private static User cmsUser(boolean cmsAdmin, boolean allCategories, List<CMSCategory> allowedCategories) {
        User user = Mockito.mock(User.class);
        Mockito.when(user.isCmsAdmin()).thenReturn(cmsAdmin);
        Mockito.when(user.hasPrivilegeForAllCategories()).thenReturn(allCategories);
        Mockito.when(user.getAllowedCategories(ArgumentMatchers.any())).thenReturn(allowedCategories);
        return user;
    }

    /**
     * @param categories categories of the item
     * @return media item with the given categories
     */
    private static CMSMediaItem itemWithCategories(CMSCategory... categories) {
        CMSMediaItem item = new CMSMediaItem();
        item.setCategories(new ArrayList<>(List.of(categories)));
        return item;
    }

    /**
     * @see CMSMediaItem#mayBeReplacedBy(User)
     * @verifies return true for user with rights for all categories
     */
    @Test
    void mayBeReplacedBy_shouldReturnTrueForUserWithRightsForAllCategories() throws Exception {
        Assertions.assertTrue(itemWithCategories(category(2001)).mayBeReplacedBy(cmsUser(true, true, List.of())));
        Assertions.assertTrue(itemWithCategories().mayBeReplacedBy(cmsUser(true, true, List.of())));
    }

    /**
     * @see CMSMediaItem#mayBeReplacedBy(User)
     * @verifies return true for restricted user with matching category
     */
    @Test
    void mayBeReplacedBy_shouldReturnTrueForRestrictedUserWithMatchingCategory() throws Exception {
        Assertions.assertTrue(itemWithCategories(category(2000), category(2001)).mayBeReplacedBy(cmsUser(true, false, List.of(category(2001)))));
    }

    /**
     * @see CMSMediaItem#mayBeReplacedBy(User)
     * @verifies return false for restricted user without matching category
     */
    @Test
    void mayBeReplacedBy_shouldReturnFalseForRestrictedUserWithoutMatchingCategory() throws Exception {
        Assertions.assertFalse(itemWithCategories(category(2001)).mayBeReplacedBy(cmsUser(true, false, List.of(category(2000)))));
    }

    /**
     * @see CMSMediaItem#mayBeReplacedBy(User)
     * @verifies return false for restricted user if item has no categories
     */
    @Test
    void mayBeReplacedBy_shouldReturnFalseForRestrictedUserIfItemHasNoCategories() throws Exception {
        Assertions.assertFalse(itemWithCategories().mayBeReplacedBy(cmsUser(true, false, List.of(category(2000)))));
    }

    /**
     * @see CMSMediaItem#mayBeReplacedBy(User)
     * @verifies return false for user without cms rights
     */
    @Test
    void mayBeReplacedBy_shouldReturnFalseForUserWithoutCmsRights() throws Exception {
        Assertions.assertFalse(itemWithCategories(category(2001)).mayBeReplacedBy(cmsUser(false, true, List.of(category(2001)))));
    }

    /**
     * @see CMSMediaItem#mayBeReplacedBy(User)
     * @verifies return false if user is null
     */
    @Test
    void mayBeReplacedBy_shouldReturnFalseIfUserIsNull() throws Exception {
        Assertions.assertFalse(itemWithCategories(category(2001)).mayBeReplacedBy(null));
    }
}
