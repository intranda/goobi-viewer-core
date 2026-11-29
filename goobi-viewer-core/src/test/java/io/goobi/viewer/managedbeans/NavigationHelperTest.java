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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.cms.pages.CMSTemplateManager;
import io.goobi.viewer.model.cms.pages.content.CMSPageContentManager;
import io.goobi.viewer.model.viewer.LabeledLink;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.solr.SolrTools;

class NavigationHelperTest extends AbstractDatabaseEnabledTest {

    /**
     * @see NavigationHelper#getCurrentView()
     * @verifies return current view value from status map
     */
    /**
     * @see NavigationHelper#getPageUrl(PageType)
     * @verifies return empty string if page is null
     */
    @Test
    void getPageUrl_shouldReturnEmptyStringIfPageIsNull() {
        assertEquals("", new NavigationHelper().getPageUrl((PageType) null));
    }

    @Test
    void getCurrentView_shouldReturnCurrentViewValueFromStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.getStatusMap().put(NavigationHelper.KEY_CURRENT_VIEW, NavigationHelper.KEY_CURRENT_VIEW + "_value");
        assertEquals(NavigationHelper.KEY_CURRENT_VIEW + "_value", nh.getCurrentView());
    }

    /**
     * @see NavigationHelper#getMenuPage()
     * @verifies return menu page value from status map
     */
    @Test
    void getMenuPage_shouldReturnMenuPageValueFromStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.getStatusMap().put(NavigationHelper.KEY_MENU_PAGE, NavigationHelper.KEY_MENU_PAGE + "_value");
        assertEquals(NavigationHelper.KEY_MENU_PAGE + "_value", nh.getMenuPage());
    }

    /**
     * @see NavigationHelper#getPreferredView()
     * @verifies return preferred view value from status map
     */
    @Test
    void getPreferredView_shouldReturnPreferredViewValueFromStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.getStatusMap().put(NavigationHelper.KEY_PREFERRED_VIEW, NavigationHelper.KEY_PREFERRED_VIEW + "_value");
        assertEquals(NavigationHelper.KEY_PREFERRED_VIEW + "_value", nh.getPreferredView());
    }

    /**
     * @see NavigationHelper#getSelectedNewsArticle()
     * @verifies return selected news article value from status map
     */
    @Test
    void getSelectedNewsArticle_shouldReturnSelectedNewsArticleValueFromStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.getStatusMap().put(NavigationHelper.KEY_SELECTED_NEWS_ARTICLE, NavigationHelper.KEY_SELECTED_NEWS_ARTICLE + "_value");
        assertEquals(NavigationHelper.KEY_SELECTED_NEWS_ARTICLE + "_value", nh.getSelectedNewsArticle());
    }

    /**
     * @see NavigationHelper#getStatusMapValue(String)
     * @verifies return value stored under given key in status map
     */
    @Test
    void getStatusMapValue_shouldReturnValueStoredUnderGivenKeyInStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.getStatusMap().put("new_key", "new_value");
        assertEquals("new_value", nh.getStatusMapValue("new_key"));
    }

    /**
     * @see NavigationHelper#setCurrentView(String)
     * @verifies store given value under current view key in status map
     */
    @Test
    void setCurrentView_shouldStoreGivenValueUnderCurrentViewKeyInStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.setCurrentView(NavigationHelper.KEY_CURRENT_VIEW + "_value");
        assertEquals(NavigationHelper.KEY_CURRENT_VIEW + "_value", nh.getStatusMap().get(NavigationHelper.KEY_CURRENT_VIEW));
    }

    /**
     * @see NavigationHelper#setMenuPage(String)
     * @verifies store given value under menu page key in status map
     */
    @Test
    void setMenuPage_shouldStoreGivenValueUnderMenuPageKeyInStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.setMenuPage(NavigationHelper.KEY_MENU_PAGE + "_value");
        assertEquals(NavigationHelper.KEY_MENU_PAGE + "_value", nh.getStatusMap().get(NavigationHelper.KEY_MENU_PAGE));
    }

    /**
     * @see NavigationHelper#setPreferredView(String)
     * @verifies store given value under preferred view key in status map
     */
    @Test
    void setPreferredView_shouldStoreGivenValueUnderPreferredViewKeyInStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.setPreferredView(NavigationHelper.KEY_PREFERRED_VIEW + "_value");
        assertEquals(NavigationHelper.KEY_PREFERRED_VIEW + "_value", nh.getStatusMap().get(NavigationHelper.KEY_PREFERRED_VIEW));
    }

    /**
     * @see NavigationHelper#setSelectedNewsArticle(String)
     * @verifies store given value under selected news article key in status map
     */
    @Test
    void setSelectedNewsArticle_shouldStoreGivenValueUnderSelectedNewsArticleKeyInStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.setSelectedNewsArticle(NavigationHelper.KEY_SELECTED_NEWS_ARTICLE + "_value");
        assertEquals(NavigationHelper.KEY_SELECTED_NEWS_ARTICLE + "_value",
                nh.getStatusMap().get(NavigationHelper.KEY_SELECTED_NEWS_ARTICLE));
    }

    /**
     * @see NavigationHelper#setStatusMapValue(String,String)
     * @verifies store given key-value pair in status map
     */
    @Test
    void setStatusMapValue_shouldStoreGivenKeyValuePairInStatusMap() {
        NavigationHelper nh = new NavigationHelper();
        nh.setStatusMapValue("new_key", "new_value");
        assertEquals("new_value", nh.getStatusMap().get("new_key"));
    }

    /**
     * @throws DAOException
     * @verifies store discriminator value in status map when CMS page is set
     */
    @Test
    void setSubThemeDiscriminatorValue_shouldStoreDiscriminatorValueInStatusMapWhenCMSPageIsSet() throws DAOException {
        NavigationHelper nh = new NavigationHelper();
        CmsBean cmsBean = new CmsBean();
        CMSPage cmsPage = DataManager.getInstance().getDao().getCMSPage(1);
        assertNotNull(cmsPage);
        cmsBean.setCurrentPageNoInit(cmsPage);
        nh.setCmsBean(cmsBean);
        nh.setSubThemeDiscriminatorValue("dValue");
        assertEquals("dValue", nh.getStatusMapValue(NavigationHelper.KEY_SUBTHEME_DISCRIMINATOR_VALUE));
    }

    /**
     * @see NavigationHelper#applySubThemeFromUrl(String)
     * @verifies apply existing sub-theme
     */
    @Test
    void applySubThemeFromUrl_shouldApplyExistingSubTheme() throws Exception {
        NavigationHelper nh = new NavigationHelper();
        try (MockedStatic<SolrTools> solrTools = Mockito.mockStatic(SolrTools.class)) {
            solrTools.when(SolrTools::getExistingSubthemes).thenReturn(List.of("subtheme1", "subtheme2"));
            nh.applySubThemeFromUrl("subtheme2");
        }
        assertEquals("subtheme2", nh.getSubThemeDiscriminatorValue());
    }

    /**
     * @see NavigationHelper#applySubThemeFromUrl(String)
     * @verifies ignore unknown sub-theme
     */
    @Test
    void applySubThemeFromUrl_shouldIgnoreUnknownSubTheme() throws Exception {
        NavigationHelper nh = new NavigationHelper();
        try (MockedStatic<SolrTools> solrTools = Mockito.mockStatic(SolrTools.class)) {
            solrTools.when(SolrTools::getExistingSubthemes).thenReturn(List.of("subtheme1"));
            nh.applySubThemeFromUrl("subtheme1");
            nh.applySubThemeFromUrl("x;x=jakarta.faces.resource");
            assertEquals("-", nh.getSubThemeDiscriminatorValue());
            nh.applySubThemeFromUrl("SUBTHEME1");
            assertEquals("-", nh.getSubThemeDiscriminatorValue());
        }
    }

    /**
     * @see NavigationHelper#applySubThemeFromUrl(String)
     * @verifies ignore sub-theme if no discriminator field is configured
     */
    @Test
    void applySubThemeFromUrl_shouldIgnoreSubThemeIfNoDiscriminatorFieldIsConfigured() throws Exception {
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn("").when(config).getSubthemeDiscriminatorField();
        DataManager.getInstance().injectConfiguration(config);

        NavigationHelper nh = new NavigationHelper();
        nh.applySubThemeFromUrl("subtheme1");
        assertEquals("-", nh.getSubThemeDiscriminatorValue());
    }

    /**
     * @see NavigationHelper#getSubThemeQueryParam(String)
     * @verifies url encode sub-theme name
     */
    @Test
    void getSubThemeQueryParam_shouldUrlEncodeSubThemeName() {
        assertEquals("?subtheme=a%26b+c", NavigationHelper.getSubThemeQueryParam("a&b c"));
    }

    /**
     * @see NavigationHelper#getRecordUrl(String,String,int,boolean,boolean)
     * @verifies return /object/{PI}/ URL for monograph record type
     */
    @Test
    void getRecordUrl_shouldReturnObjectPIURLForMonographRecordType() {
        NavigationHelper nh = new NavigationHelper();
        String url = nh.getRecordUrl(PI_KLEIUNIV, "monograph", 1, false, true);
        assertEquals("/object/" + PI_KLEIUNIV + "/", url);
    }

    /**
     * @verifies return collection with 3 elements
     */
    @Test
    void createAdminBreadcrumbs_shouldReturnCollectionWith3Elements() {
        NavigationHelper nh = new NavigationHelper();
        PageType pageType = PageType.getByName("adminTranslationsEdit");
        List<List<String>> labels = List.of(List.of("adminTranslationsEdit", "Sammlungsnamen"), List.of("foobar"));
        List<LabeledLink> breadcrumbs = nh.createAdminBreadcrumbs(pageType, labels);

        assertEquals(3, breadcrumbs.size());

        LabeledLink first = breadcrumbs.get(0);
        assertEquals(ViewerResourceBundle.getTranslation(PageType.adminDashboard.getLabel(), nh.getLocale()), first.getName());
        assertEquals("/" + PageType.adminDashboard.getName(), first.getUrl());

        LabeledLink second = breadcrumbs.get(1);
        assertEquals("/" + PageType.adminTranslations.getName(), second.getUrl());
        assertEquals("foobar", second.getName());

        LabeledLink third = breadcrumbs.get(2);
        String label = ViewerResourceBundle.getTranslationWithParameters("adminTranslationsEdit", nh.getLocale(), true, "Sammlungsnamen");
        assertEquals(label, third.getName());
    }

    /**
     * @verifies return empty string if viewManager is null
     * @see NavigationHelper#determineCurrentSubThemeDiscriminatorValue()
     */
    @Test
    void determineCurrentSubThemeDiscriminatorValue_shouldReturnEmptyStringIfViewManagerIsNull() throws Exception {
        NavigationHelper nh = new NavigationHelper();

        // Set currentPage to a document page via reflection to avoid setCurrentPage side effects
        Field currentPageField = NavigationHelper.class.getDeclaredField("currentPage");
        currentPageField.setAccessible(true);
        currentPageField.set(nh, "image"); // PageType.viewImage is a document page

        ActiveDocumentBean mockAdb = Mockito.mock(ActiveDocumentBean.class);
        Mockito.when(mockAdb.getViewManager()).thenReturn(null);
        // Use setter injection instead of MockedStatic — activeDocumentBean is now an @Inject field
        nh.setActiveDocumentBean(mockAdb);

        String result = nh.determineCurrentSubThemeDiscriminatorValue();
        assertEquals("", result);
    }

    /**
     * @verifies return expected value for given input
     */
    @Test
    void setCurrentPage_shouldReturnExpectedValueForGivenInput()
            throws DAOException, IndexUnreachableException, PresentationException, ViewerConfigurationException {
        NavigationHelper nh = new NavigationHelper();
        CMSPageContentManager contentManager = Mockito.mock(CMSPageContentManager.class);
        CMSTemplateManager templateManager = Mockito.mock(CMSTemplateManager.class);
        Mockito.when(templateManager.getContentManager()).thenReturn(contentManager);
        CmsBean cmsBean = new CmsBean(templateManager, nh);
        nh.setCmsBean(cmsBean);
        ActiveDocumentBean adb = new ActiveDocumentBean();
        adb.setNavigationHelper(nh);
        adb.setCmsBean(cmsBean);
        CMSPage cms = DataManager.getInstance().getDao().getCMSPage(1);
        cmsBean.setCurrentPage(cms);
        nh.setCurrentPage(cms);
        assertEquals(nh.getCurrentView(), PageType.cmsPage.name());
        assertEquals(cms.getTitle(Locale.ENGLISH), adb.getTitleBarLabel(Locale.ENGLISH));
    }

    /**
     * @see NavigationHelper#getLicenceIconResources(List)
     * @verifies return empty list for null input
     */
    @Test
    void getLicenceIconResources_shouldReturnEmptyListForNullInput() {
        NavigationHelper nh = new NavigationHelper();
        assertTrue(nh.getLicenceIconResources(null).isEmpty());
    }

    /**
     * @see NavigationHelper#getLicenceIconResources(List)
     * @verifies return empty list for blank icons
     */
    @Test
    void getLicenceIconResources_shouldReturnEmptyListForBlankIcons() {
        // Blank/empty icon names must be filtered before getResource is called,
        // preventing ui:include from receiving a directory path like /resources/themes/x/images/licence/
        NavigationHelper nh = new NavigationHelper();
        List<String> icons = Arrays.asList("", "   ", "\t");
        assertTrue(nh.getLicenceIconResources(icons).isEmpty());
    }

    /**
     * @verifies filter out paths resolving to directories
     */
    @Test
    void getLicenceIconResources_shouldFilterOutPathsResolvingToDirectories() {
        // Simulate the production scenario: getResource returns a directory URI (ending in '/')
        // when called with an empty icon name that slips through the Java-side blank filter.
        // The trailing-slash guard in getLicenceIconResources must prevent such paths from reaching ui:include.
        NavigationHelper nh = new NavigationHelper() {
            @Override
            public String getResource(String path) {
                // Mimic getResource("images/licence/") returning a directory URI
                return path.endsWith("/") ? "/resources/themes/test/" + path : "/resources/" + path;
            }
        };
        // Blank icons are filtered before getResource is called, so this list results in no calls to getResource.
        List<String> blankIcons = Arrays.asList("", "  ");
        assertTrue(nh.getLicenceIconResources(blankIcons).isEmpty());

        // A non-blank icon that somehow causes getResource to return a directory path must also be filtered.
        // We simulate this by overriding getResource to return a path ending in '/'.
        NavigationHelper nhBadPath = new NavigationHelper() {
            @Override
            public String getResource(String path) {
                return "/resources/themes/test/images/licence/";
            }
        };
        assertTrue(nhBadPath.getLicenceIconResources(Collections.singletonList("brokenIcon")).isEmpty(),
                "Directory path (ending in '/') must not reach ui:include");
    }

    /**
     * @see NavigationHelper#getTranslationWithParams(String,String[])
     * @verifies escape quotation marks
     */
    @Test
    void getTranslationWithParams_shouldEscapeQuotationMarks() {
        NavigationHelper nh = new NavigationHelper();
        // Use a non-existent key containing a double quote; ViewerResourceBundle returns the key as-is
        // when no translation is found. StringEscapeUtils.escapeJava converts " to \"
        String keyWithQuote = "test\"key";
        String result = nh.getTranslationWithParams(keyWithQuote);
        // After Java-escaping, the double quote should be escaped with a backslash
        assertTrue(result.contains("\\\""), "Double quotes should be Java-escaped");
    }

    /**
     * @see NavigationHelper#getTranslation(String,String)
     * @verifies escape quotation marks
     */
    @Test
    void getTranslation_shouldEscapeQuotationMarks() {
        NavigationHelper nh = new NavigationHelper();
        // Use a non-existent key containing a double quote; ViewerResourceBundle returns the key as-is.
        // The 2-arg overload delegates to the 3-arg overload with escape=true.
        String keyWithQuote = "test\"key";
        String result = nh.getTranslation(keyWithQuote, null);
        // After Java-escaping, the double quote should be escaped with a backslash
        assertTrue(result.contains("\\\""), "Double quotes should be Java-escaped");
    }

}
