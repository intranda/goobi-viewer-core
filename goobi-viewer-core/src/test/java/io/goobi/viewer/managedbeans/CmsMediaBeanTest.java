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

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.cms.CMSCategory;
import io.goobi.viewer.model.cms.media.CMSMediaItem;
import io.goobi.viewer.model.security.user.User;

class CmsMediaBeanTest extends AbstractDatabaseEnabledTest {

    CmsMediaBean bean;

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        bean = new CmsMediaBean();

        UserBean userBean = new UserBean();
        userBean.setAuthenticationProvider(TestUtils.testAuthenticationProvider);
        userBean.setEmail("1@users.org");
        userBean.setPassword("abcdef1");
        userBean.login();
        bean.userBean = userBean;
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
     * @verifies return previously set tag
     * @see CmsMediaBean#getSelectedTag
     */
    @Test
    void getSelectedTag_shouldReturnPreviouslySetTag() {
        String tag = "sampleTag";
        bean.setSelectedTag(tag);
        Assertions.assertEquals(tag, bean.getSelectedTag());
    }

    /**
     * @verifies return collection with 7 elements
     * @see CmsMediaBean#getAllMediaCategories()
     */
    @Test
    void getAllMediaCategories_shouldReturnCollectionWith7Elements() throws DAOException {
        List<CMSCategory> tags = bean.getAllMediaCategories();
        Assertions.assertEquals(7, tags.size());
    }

    /**
     * @verifies return 4 for given input
     * @see CmsMediaBean#getMediaItems()
     */
    @Test
    void getMediaItems_shouldReturn4ForGivenInput() throws DAOException {

        bean.setFilter("");
        Assertions.assertEquals(4, bean.getMediaItems().size());
        bean.setFilter("tag1");
        Assertions.assertEquals(3, bean.getMediaItems().size());
        bean.setFilter("");
        bean.setFilenameFilter(CmsMediaBean.getImageFilter());
        Assertions.assertEquals(4, bean.getMediaItems().size());
        bean.setFilenameFilter(".*\\.xml");
        Assertions.assertEquals(0, bean.getMediaItems().size());
    }

    /**
     * @verifies return true for given input
     * @see CmsMediaBean#getImageFilter()
     */
    @Test
    void getImageFilter_shouldReturnTrueForGivenInput() {
        String file1 = "image.jpg";
        String file2 = "image.JPEG";
        String file3 = "image.xml";
        Assertions.assertTrue(file1.matches(CmsMediaBean.getImageFilter()));
        Assertions.assertTrue(file2.matches(CmsMediaBean.getImageFilter()));
        Assertions.assertFalse(file3.matches(CmsMediaBean.getImageFilter()));
    }

    /**
     * @see CmsMediaBean#getImageFilter()
     * @verifies match webp files
     */
    @Test
    void getImageFilter_shouldMatchWebpFiles() {
        Assertions.assertTrue("image.webp".matches(CmsMediaBean.getImageFilter()));
        Assertions.assertTrue("image.WebP".matches(CmsMediaBean.getImageFilter()));
        Assertions.assertTrue("image.webp".matches(CmsMediaBean.getMediaFilter()));
    }

    /**
     * @verifies return url ending with expected path
     * @see CmsMediaBean#getMediaUrl(CMSMediaItem)
     */
    @Test
    void getMediaUrl_shouldReturnUrlEndingWithExpectedPath() throws NumberFormatException {
        CMSMediaItem item = new CMSMediaItem();
        item.setFileName("lorelai.gif");
        String url = CmsMediaBean.getMediaUrl(item);
        assertTrue(url.endsWith("lorelai.gif/full.gif"));
    }

    /**
     * @see CmsMediaBean#isSupportedMediaFileName(String)
     * @verifies accept supported media types
     */
    @Test
    void isSupportedMediaFileName_shouldAcceptSupportedMediaTypes() {
        for (String name : List.of("a.png", "a.JPG", "a.jpeg", "a.svg", "a.webp", "a.ico", "a.mp4", "a.mp3", "a.pdf")) {
            assertTrue(CmsMediaBean.isSupportedMediaFileName(name), name);
        }
    }

    /**
     * @see CmsMediaBean#isSupportedMediaFileName(String)
     * @verifies reject html and other unsupported types
     */
    @Test
    void isSupportedMediaFileName_shouldRejectHtmlAndOtherUnsupportedTypes() {
        for (String name : List.of("a.html", "a.HTML", "a.htm", "a.xml", "a.xhtml", "a.js", "a.svg.html", "a.png.jsp", "svg")) {
            Assertions.assertFalse(CmsMediaBean.isSupportedMediaFileName(name), name);
        }
    }

    /**
     * @see CmsMediaBean#isSupportedMediaFileName(String)
     * @verifies return false for blank input
     */
    @Test
    void isSupportedMediaFileName_shouldReturnFalseForBlankInput() {
        Assertions.assertFalse(CmsMediaBean.isSupportedMediaFileName(null));
        Assertions.assertFalse(CmsMediaBean.isSupportedMediaFileName(" "));
    }

    /**
     * @see CmsMediaBean#isMediaItemWritableForUser(CMSMediaItem, User)
     * @verifies return true for user with all categories
     */
    @Test
    void isMediaItemWritableForUser_shouldReturnTrueForUserWithAllCategories() throws Exception {
        User user = mockCmsUser(true, List.of());
        Assertions.assertTrue(CmsMediaBean.isMediaItemWritableForUser(itemWithCategories(), user));
    }

    /**
     * @see CmsMediaBean#isMediaItemWritableForUser(CMSMediaItem, User)
     * @verifies return true for user restricted to a category of the item
     */
    @Test
    void isMediaItemWritableForUser_shouldReturnTrueForUserRestrictedToACategoryOfTheItem() throws Exception {
        List<CMSCategory> categories = DataManager.getInstance().getDao().getAllCategories();
        User user = mockCmsUser(false, List.of(categories.get(0)));
        Assertions.assertTrue(CmsMediaBean.isMediaItemWritableForUser(itemWithCategories(categories.get(0)), user));
    }

    /**
     * @see CmsMediaBean#isMediaItemWritableForUser(CMSMediaItem, User)
     * @verifies return false for user restricted to other categories
     */
    @Test
    void isMediaItemWritableForUser_shouldReturnFalseForUserRestrictedToOtherCategories() throws Exception {
        List<CMSCategory> categories = DataManager.getInstance().getDao().getAllCategories();
        User user = mockCmsUser(false, List.of(categories.get(0)));
        Assertions.assertFalse(CmsMediaBean.isMediaItemWritableForUser(itemWithCategories(categories.get(1)), user));
    }

    /**
     * @see CmsMediaBean#isMediaItemWritableForUser(CMSMediaItem, User)
     * @verifies return false for restricted user and item without categories
     */
    @Test
    void isMediaItemWritableForUser_shouldReturnFalseForRestrictedUserAndItemWithoutCategories() throws Exception {
        List<CMSCategory> categories = DataManager.getInstance().getDao().getAllCategories();
        User user = mockCmsUser(false, List.of(categories.get(0)));
        Assertions.assertFalse(CmsMediaBean.isMediaItemWritableForUser(itemWithCategories(), user));
    }

    /**
     * @see CmsMediaBean#isMediaItemWritableForUser(CMSMediaItem, User)
     * @verifies return false for user without cms rights
     */
    @Test
    void isMediaItemWritableForUser_shouldReturnFalseForUserWithoutCmsRights() throws Exception {
        User user = Mockito.mock(User.class);
        Mockito.when(user.isCmsAdmin()).thenReturn(false);
        Assertions.assertFalse(CmsMediaBean.isMediaItemWritableForUser(itemWithCategories(), user));
    }

    private static User mockCmsUser(boolean allCategories, List<CMSCategory> allowedCategories) {
        User user = Mockito.mock(User.class);
        Mockito.when(user.isCmsAdmin()).thenReturn(true);
        Mockito.when(user.hasPrivilegeForAllCategories()).thenReturn(allCategories);
        Mockito.when(user.getAllowedCategories(ArgumentMatchers.anyList())).thenReturn(allowedCategories);
        return user;
    }

    private static CMSMediaItem itemWithCategories(CMSCategory... categories) {
        CMSMediaItem item = new CMSMediaItem();
        item.setFileName("item.png");
        for (CMSCategory category : categories) {
            item.addCategory(category);
        }
        return item;
    }
}
