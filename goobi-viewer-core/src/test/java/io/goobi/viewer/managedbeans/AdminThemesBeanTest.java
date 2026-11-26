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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.viewer.themes.ThemeConfiguration;
import io.goobi.viewer.solr.SolrTools;

class AdminThemesBeanTest extends AbstractDatabaseEnabledTest {

    private static final String SUBTHEME = "subtheme1";
    private static final String UNKNOWN_THEME = "unknown;x=jakarta.faces.resource";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        addTheme(SUBTHEME, "let sub = 1;");
        addTheme(UNKNOWN_THEME, "let unknown = 1;");
    }

    /**
     * @see AdminThemesBean#getJavascript(String)
     * @verifies return javascript of existing sub-theme
     */
    @Test
    void getJavascript_shouldReturnJavascriptOfExistingSubTheme() throws Exception {
        AdminThemesBean bean = createBean();
        assertEquals("let sub = 1;", bean.getJavascript(SUBTHEME));
    }

    /**
     * @see AdminThemesBean#getJavascript(String)
     * @verifies return empty string for theme that is neither main theme nor existing sub-theme
     */
    @Test
    void getJavascript_shouldReturnEmptyStringForThemeThatIsNeitherMainThemeNorExistingSubTheme() throws Exception {
        AdminThemesBean bean = createBean();
        assertNotNull(DataManager.getInstance().getDao().getTheme(UNKNOWN_THEME));
        assertEquals("", bean.getJavascript(UNKNOWN_THEME));
        assertFalse(bean.javascriptExists(UNKNOWN_THEME));
    }

    /**
     * @see AdminThemesBean#getCurrentTheme()
     * @verifies return null for theme that is neither main theme nor existing sub-theme
     */
    @Test
    void getCurrentTheme_shouldReturnNullForThemeThatIsNeitherMainThemeNorExistingSubTheme() throws Exception {
        AdminThemesBean bean = createBean();
        NavigationHelper navigationHelper = Mockito.mock(NavigationHelper.class);
        Mockito.when(navigationHelper.getThemeOrSubtheme()).thenReturn(UNKNOWN_THEME);
        try (MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class)) {
            beanUtils.when(BeanUtils::getNavigationHelper).thenReturn(navigationHelper);
            assertNull(bean.getCurrentTheme());
        }
    }

    private static AdminThemesBean createBean() {
        try (MockedStatic<SolrTools> solrTools = Mockito.mockStatic(SolrTools.class)) {
            solrTools.when(SolrTools::getExistingSubthemes).thenReturn(List.of(SUBTHEME, "subtheme2"));
            return new AdminThemesBean();
        }
    }

    private static void addTheme(String name, String javascript) throws DAOException {
        // theme_configuration is not part of the DBUnit dataset, so rows survive between tests
        if (DataManager.getInstance().getDao().getTheme(name) != null) {
            return;
        }
        ThemeConfiguration theme = new ThemeConfiguration(name);
        theme.setJavascript(javascript);
        DataManager.getInstance().getDao().addTheme(theme);
    }
}
