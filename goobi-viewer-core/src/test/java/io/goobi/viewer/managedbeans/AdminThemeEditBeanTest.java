/**
 * This file is part of the Goobi viewer - a content presentation and management application for digitized objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.utils.BeanUtils;

class AdminThemeEditBeanTest extends AbstractDatabaseEnabledTest {

    /**
     * @see AdminThemeEditBean#setCurrentThemeName(String)
     * @verifies load theme for superuser
     */
    @Test
    void setCurrentThemeName_shouldLoadThemeForSuperuser() throws Exception {
        AdminThemeEditBean bean = new AdminThemeEditBean();
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            bean.setCurrentThemeName("testthemeload");
        }
        assertNotNull(bean.getCurrentTheme());
        assertEquals("testthemeload", bean.getCurrentThemeName());
    }

    /**
     * @see AdminThemeEditBean#setCurrentThemeName(String)
     * @verifies not load theme for non superuser
     */
    @Test
    void setCurrentThemeName_shouldNotLoadThemeForNonSuperuser() throws Exception {
        AdminThemeEditBean bean = new AdminThemeEditBean();
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            bean.setCurrentThemeName("testthemeload");
        }
        assertNull(bean.getCurrentTheme());
    }

    /**
     * @see AdminThemeEditBean#saveTheme()
     * @verifies save theme for superuser
     */
    @Test
    void saveTheme_shouldSaveThemeForSuperuser() throws Exception {
        AdminThemeEditBean bean = new AdminThemeEditBean();
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            bean.setCurrentThemeName("testthemesave");
            bean.getCurrentTheme().setJavascript("let a = 1;");
            bean.saveTheme();
        }
        assertNotNull(DataManager.getInstance().getDao().getTheme("testthemesave"));
        assertEquals("let a = 1;", DataManager.getInstance().getDao().getTheme("testthemesave").getJavascript());
    }

    /**
     * @see AdminThemeEditBean#saveTheme()
     * @verifies not save theme for non superuser
     */
    @Test
    void saveTheme_shouldNotSaveThemeForNonSuperuser() throws Exception {
        AdminThemeEditBean bean = new AdminThemeEditBean();
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            bean.setCurrentThemeName("testthemenosave");
        }
        bean.getCurrentTheme().setJavascript("let a = 1;");
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            bean.saveTheme();
        }
        // No user bean at all, as for an anonymous request
        try (MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class)) {
            beanUtils.when(BeanUtils::getUserBean).thenReturn(null);
            bean.saveTheme();
        }
        assertNull(DataManager.getInstance().getDao().getTheme("testthemenosave"));
    }

    /**
     * Mocks {@link BeanUtils#getUserBean()} with a user bean whose {@link UserBean#isAdmin()} returns the given value. The caller must close the
     * returned mock.
     *
     * @param admin true for a superuser
     * @return Static mock of {@link BeanUtils}
     */
    private static MockedStatic<BeanUtils> mockUserBean(boolean admin) {
        UserBean userBean = Mockito.mock(UserBean.class);
        Mockito.when(userBean.isAdmin()).thenReturn(admin);
        MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class);
        beanUtils.when(BeanUtils::getUserBean).thenReturn(userBean);
        return beanUtils;
    }
}
