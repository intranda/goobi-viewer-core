/*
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.utils.BeanUtils;

class AdminDeveloperBeanTest extends AbstractTest {

    /**
     * @see AdminDeveloperBean#isActionAllowed()
     * @verifies return false if developer page disabled
     */
    @Test
    void isActionAllowed_shouldReturnFalseIfDeveloperPageDisabled() {
        injectDeveloperPageActive(false);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            assertFalse(AdminDeveloperBean.isActionAllowed());
        }
    }

    /**
     * @see AdminDeveloperBean#isActionAllowed()
     * @verifies return false if user is not superuser
     */
    @Test
    void isActionAllowed_shouldReturnFalseIfUserIsNotSuperuser() {
        injectDeveloperPageActive(true);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            assertFalse(AdminDeveloperBean.isActionAllowed());
        }
        try (MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class)) {
            beanUtils.when(BeanUtils::getUserBean).thenReturn(null);
            assertFalse(AdminDeveloperBean.isActionAllowed());
        }
    }

    /**
     * @see AdminDeveloperBean#isActionAllowed()
     * @verifies return true if developer page enabled and user is superuser
     */
    @Test
    void isActionAllowed_shouldReturnTrueIfDeveloperPageEnabledAndUserIsSuperuser() {
        injectDeveloperPageActive(true);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            assertTrue(AdminDeveloperBean.isActionAllowed());
        }
    }

    private static void injectDeveloperPageActive(boolean active) {
        Configuration config = Mockito.mock(Configuration.class);
        Mockito.when(config.isDeveloperPageActive()).thenReturn(active);
        DataManager.getInstance().injectConfiguration(config);
    }

    private static MockedStatic<BeanUtils> mockUserBean(boolean admin) {
        UserBean userBean = Mockito.mock(UserBean.class);
        Mockito.when(userBean.isAdmin()).thenReturn(admin);
        MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class);
        beanUtils.when(BeanUtils::getUserBean).thenReturn(userBean);
        return beanUtils;
    }
}
