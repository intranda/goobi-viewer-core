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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.archives.ArchiveEntry;
import io.goobi.viewer.model.cms.SimpleMediaHolder;
import io.goobi.viewer.model.cms.media.CMSMediaItem;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.seo.BreadcrumbItem;
import io.goobi.viewer.model.seo.DateNormalizer;
import io.goobi.viewer.model.seo.DescriptionResolver;
import io.goobi.viewer.model.seo.DescriptionSentenceBuilder;
import io.goobi.viewer.model.seo.MetadataRoleResolver;
import io.goobi.viewer.model.seo.SeoPageKind;
import io.goobi.viewer.model.viewer.MimeType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.ViewManager;
import io.goobi.viewer.model.viewer.themes.ThemeConfiguration;

class SeoBeanTest extends AbstractTest {

    private static final String SITE_NAME = "Example Library";
    private static final String SITE_DESCRIPTION = "Digital collections of the Example Library.";
    private static final String RECORD_TITLE = "Record Title";
    private static final String IMAGE_URL = "https://example.org/api/v1/records/PPN123/files/images/00000001.tif/full/750,/0/default.jpg";
    private static final String CURRENT_URL = "https://example.org/viewer/object/PPN123/1/";

    private ActiveDocumentBean adb;
    private CmsBean cmsBean;
    private NavigationHelper navigationHelper;
    private AdminThemesBean adminThemesBean;
    private ViewManager viewManager;
    private ThemeConfiguration theme;
    private SimpleMediaHolder logo;

    @BeforeEach
    void setUpBeans() throws Exception {
        adb = mock(ActiveDocumentBean.class);
        cmsBean = mock(CmsBean.class);
        navigationHelper = mock(NavigationHelper.class);
        adminThemesBean = mock(AdminThemesBean.class);
        viewManager = mock(ViewManager.class);
        theme = mock(ThemeConfiguration.class);
        logo = mock(SimpleMediaHolder.class);
        when(theme.getLabel()).thenReturn(SITE_NAME);
        when(theme.getLogo()).thenReturn(logo);
        when(adminThemesBean.getCurrentTheme()).thenReturn(theme);
        when(navigationHelper.getCurrentUrl()).thenReturn(CURRENT_URL);
        when(cmsBean.getCurrentPage()).thenReturn(new CMSPage());
    }

    private SeoBean bean(String viewId, int status) {
        return new SeoBean(adb, cmsBean, navigationHelper, adminThemesBean, () -> "Goobi viewer",
                () -> new RequestInfo(viewId, status, false, Locale.ENGLISH), SeoBeanTest::resolver);
    }

    private static DescriptionResolver resolver(Locale locale) {
        MetadataRoleResolver roles = new MetadataRoleResolver(role -> switch (role) {
            case DESCRIPTION -> List.of("MD_INFORMATION");
            default -> List.of();
        }, role -> false, () -> Locale.ENGLISH);
        DescriptionSentenceBuilder sentence = new DescriptionSentenceBuilder(roles, new DateNormalizer(roles),
                (k, l) -> Optional.empty(), () -> SITE_NAME);
        return new DescriptionResolver(roles, sentence, () -> Optional.of(SITE_DESCRIPTION), () -> Locale.ENGLISH);
    }

    private static StructElement element(Map<String, List<String>> fields) {
        StructElement e = new StructElement();
        e.setDocStructType("monograph");
        e.setLabel(RECORD_TITLE);
        e.setMetadataFields(new HashMap<>(fields));
        return e;
    }

    private StructElement loadRecord(StructElement top, PhysicalElement page) throws Exception {
        when(adb.getLoadedViewManager()).thenReturn(viewManager);
        when(viewManager.getTopStructElement()).thenReturn(top);
        when(viewManager.getCurrentStructElement()).thenReturn(top);
        when(viewManager.getCurrentPage()).thenReturn(page);
        return top;
    }

    private static PhysicalElement page(String mimeType, String filePath) {
        PhysicalElement page = mock(PhysicalElement.class);
        when(page.getMediaType()).thenReturn(new MimeType(mimeType));
        when(page.getFilepath()).thenReturn(filePath);
        when(page.getImageUrl(750)).thenReturn(IMAGE_URL);
        return page;
    }

    private CMSPage loadCmsPage() {
        CMSPage cmsPage = mock(CMSPage.class);
        when(cmsPage.getRelatedPI()).thenReturn("PPN123");
        when(cmsPage.getId()).thenReturn(1L);
        when(cmsPage.getTitle(Locale.ENGLISH)).thenReturn("About us");
        when(cmsPage.isPublished()).thenReturn(true);
        when(cmsPage.getComponents()).thenReturn(List.of());
        when(cmsBean.getCurrentPage()).thenReturn(cmsPage);
        when(cmsBean.isUserHasAccess(cmsPage)).thenReturn(true);
        return cmsPage;
    }

    private void setLogo(String url) {
        if (url == null) {
            when(logo.hasMediaItem()).thenReturn(false);
        } else {
            CMSMediaItem item = mock(CMSMediaItem.class);
            when(item.getIconURI()).thenReturn(URI.create(url));
            when(logo.hasMediaItem()).thenReturn(true);
            when(logo.getMediaItem()).thenReturn(item);
        }
    }

    /**
     * @see SeoBean#getDescription()
     * @verifies return unescaped plain text
     */
    @Test
    void getDescription_shouldReturnUnescapedPlainText() throws Exception {
        loadRecord(element(Map.of("MD_INFORMATION", List.of("A & B"))), null);
        SeoBean bean = bean("/viewObject.xhtml", 200);
        assertEquals(SeoPageKind.RECORD, bean.getPageKind());
        assertEquals("A & B", bean.getDescription());
    }

    /**
     * @see SeoBean#isRenderSocialTags()
     * @verifies be false on error page after record
     */
    @Test
    void isRenderSocialTags_shouldBeFalseOnErrorPageAfterRecord() throws Exception {
        loadRecord(element(Map.of("MD_INFORMATION", List.of("A description of the record"))), page("image/tiff", "00000001.tif"));
        SeoBean bean = bean("/error.xhtml", 200);
        assertFalse(bean.isRenderSocialTags());
        assertFalse(bean.isRenderJsonLd());
        assertNull(bean.getDescription());
        assertNull(bean.getOgTitle());
        assertNull(bean.getOgImage());
        assertNull(bean.getOgUrl());
        assertNull(bean.getTwitterCard());
    }

    /**
     * @see SeoBean#getOgTitle()
     * @verifies not use record title on login after record
     */
    @Test
    void getOgTitle_shouldNotUseRecordTitleOnLoginAfterRecord() throws Exception {
        PhysicalElement page = page("image/tiff", "00000001.tif");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES)).thenReturn(AccessPermission.granted());
        loadRecord(element(Map.of("MD_INFORMATION", List.of("A description of the record"))), page);
        SeoBean bean = bean("/login.xhtml", 200);
        assertEquals(SeoPageKind.OTHER, bean.getPageKind());
        assertEquals(SITE_NAME, bean.getOgTitle());
        assertNull(bean.getOgImage());
        assertEquals(SITE_DESCRIPTION, bean.getDescription());
        assertTrue(bean.isRenderSocialTags());
    }

    /**
     * @see SeoBean#getOgTitle()
     * @verifies use title bar label on record page
     */
    @Test
    void getOgTitle_shouldUseTitleBarLabelOnRecordPage() throws Exception {
        StructElement top = loadRecord(element(Map.of()), page("image/tiff", "00000001.tif"));
        StructElement titlePage = element(Map.of());
        titlePage.setDocStructType("title_page");
        titlePage.setLabel("title_page");
        when(viewManager.getCurrentStructElement()).thenReturn(titlePage);
        when(adb.getTitleBarLabel(Locale.ENGLISH)).thenReturn("Shown Title");
        assertEquals("Shown Title", bean("/viewObject.xhtml", 200).getOgTitle());
        assertEquals(RECORD_TITLE, top.getLabel());
    }

    /**
     * @see SeoBean#getOgTitle()
     * @verifies use top structure element label without title bar label
     */
    @Test
    void getOgTitle_shouldUseTopStructureElementLabelWithoutTitleBarLabel() throws Exception {
        loadRecord(element(Map.of()), page("image/tiff", "00000001.tif"));
        StructElement cover = element(Map.of());
        cover.setLabel("Cover");
        when(viewManager.getCurrentStructElement()).thenReturn(cover);
        when(adb.getTitleBarLabel(Locale.ENGLISH)).thenReturn(null);
        assertEquals(RECORD_TITLE, bean("/viewObject.xhtml", 200).getOgTitle());
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies be null if image permission denied
     */
    @Test
    void getOgImage_shouldBeNullIfImagePermissionDenied() throws Exception {
        PhysicalElement page = page("image/tiff", "00000001.tif");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES)).thenReturn(AccessPermission.denied());
        loadRecord(element(Map.of()), page);
        assertNull(bean("/viewObject.xhtml", 200).getOgImage());
        verify(page, never()).isAccessPermissionImage();
        verify(page, never()).isAccessPermissionObject();
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies return image url if image permission granted
     */
    @Test
    void getOgImage_shouldReturnImageUrlIfImagePermissionGranted() throws Exception {
        PhysicalElement page = page("image/tiff", "00000001.tif");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES)).thenReturn(AccessPermission.granted());
        loadRecord(element(Map.of()), page);
        SeoBean bean = bean("/viewObject.xhtml", 200);
        assertEquals(IMAGE_URL, bean.getOgImage());
        assertEquals(IMAGE_URL, bean.getOgImage());
        verify(page, times(1)).getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES);
        verify(page, never()).isAccessPermissionImage();
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies return image url for external file without permission check
     */
    @Test
    void getOgImage_shouldReturnImageUrlForExternalFileWithoutPermissionCheck() throws Exception {
        PhysicalElement page = page("image/jpeg", "https://example.org/images/00000001.jpg");
        loadRecord(element(Map.of()), page);
        assertEquals(IMAGE_URL, bean("/viewObject.xhtml", 200).getOgImage());
        verify(page, never()).getAccessPermission(anyString());
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies be null if access check throws
     */
    @Test
    void getOgImage_shouldBeNullIfAccessCheckThrows() throws Exception {
        PhysicalElement page = page("image/tiff", "00000001.tif");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES)).thenThrow(new DAOException("database unavailable"));
        loadRecord(element(Map.of()), page);
        assertNull(bean("/viewObject.xhtml", 200).getOgImage());
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies be null without current page
     */
    @Test
    void getOgImage_shouldBeNullWithoutCurrentPage() throws Exception {
        loadRecord(element(Map.of()), null);
        SeoBean bean = bean("/viewMetadata.xhtml", 200);
        assertNull(bean.getOgImage());
        assertEquals("summary", bean.getTwitterCard());
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies return thumbnail for permitted video
     */
    @Test
    void getOgImage_shouldReturnThumbnailForPermittedVideo() throws Exception {
        PhysicalElement page = page("video/mp4", "00000001.mp4");
        when(page.getThumbnailUrl()).thenReturn("https://example.org/thumb.jpg");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS)).thenReturn(AccessPermission.granted());
        loadRecord(element(Map.of()), page);
        assertEquals("https://example.org/thumb.jpg", bean("/viewObject.xhtml", 200).getOgImage());
        verify(page, never()).getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES);
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies be null if theme has no logo
     */
    @Test
    void getOgImage_shouldBeNullIfThemeHasNoLogo() throws Exception {
        loadCmsPage();
        setLogo(null);
        SeoBean bean = bean("/cmsPage.xhtml", 200);
        assertEquals(SeoPageKind.CMS, bean.getPageKind());
        assertNull(bean.getOgImage());
        verify(adminThemesBean, never()).getLogo(anyString());
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies be null for svg logo
     */
    @Test
    void getOgImage_shouldBeNullForSvgLogo() throws Exception {
        loadCmsPage();
        setLogo("https://example.org/viewer/api/v1/cms/media/files/logo.svg");
        assertNull(bean("/cmsPage.xhtml", 200).getOgImage());
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies return absolute raster logo
     */
    @Test
    void getOgImage_shouldReturnAbsoluteRasterLogo() throws Exception {
        loadCmsPage();
        String logo = "https://example.org/viewer/api/v1/cms/media/files/logo.png/full/max/0/default.png";
        setLogo(logo);
        SeoBean bean = bean("/cmsPage.xhtml", 200);
        assertEquals(logo, bean.getOgImage());
        assertEquals("About us", bean.getOgTitle());
        assertEquals("summary_large_image", bean.getTwitterCard());
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies be null for relative logo
     */
    @Test
    void getOgImage_shouldBeNullForRelativeLogo() throws Exception {
        loadCmsPage();
        setLogo("/viewer/resources/themes/reference/images/logo.png");
        assertNull(bean("/cmsPage.xhtml", 200).getOgImage());
    }

    /**
     * @see SeoBean#getDescription()
     * @verifies use site description if access ticket required
     */
    @Test
    void getDescription_shouldUseSiteDescriptionIfAccessTicketRequired() throws Exception {
        loadRecord(element(Map.of("MD_INFORMATION", List.of("A description of the record"))), page("image/tiff", "00000001.tif"));
        when(viewManager.isRecordAccessTicketRequired()).thenReturn(true);
        SeoBean bean = bean("/viewObject.xhtml", 200);
        assertEquals(SITE_DESCRIPTION, bean.getDescription());
        assertFalse(bean.isRenderJsonLd());
    }

    /**
     * @see SeoBean#getOgImage()
     * @verifies be null if access ticket required
     */
    @Test
    void getOgImage_shouldBeNullIfAccessTicketRequired() throws Exception {
        PhysicalElement page = page("image/tiff", "00000001.tif");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES)).thenReturn(AccessPermission.granted());
        loadRecord(element(Map.of()), page);
        when(viewManager.isRecordAccessTicketRequired()).thenReturn(true);
        SeoBean bean = bean("/viewObject.xhtml", 200);
        assertNull(bean.getOgImage());
        assertEquals(RECORD_TITLE, bean.getOgTitle());
    }

    /**
     * @see SeoBean#isRenderJsonLd()
     * @verifies be true for record without access ticket
     */
    @Test
    void isRenderJsonLd_shouldBeTrueForRecordWithoutAccessTicket() throws Exception {
        loadRecord(element(Map.of()), null);
        SeoBean bean = bean("/viewObject.xhtml", 200);
        assertTrue(bean.isRenderJsonLd());
        assertEquals(RECORD_TITLE, bean.getOgTitle());
        assertEquals(CURRENT_URL, bean.getOgUrl());
        assertEquals(SITE_NAME, bean.getSiteName());
    }

    /**
     * @see SeoBean#getOgTitle()
     * @verifies use site name for unknown page type
     */
    @Test
    void getOgTitle_shouldUseSiteNameForUnknownPageType() throws Exception {
        SeoBean bean = bean("/resources/themes/reference/urlMappings/somethingUnknown.xhtml", 200);
        assertEquals(SeoPageKind.OTHER, bean.getPageKind());
        assertEquals(SITE_NAME, bean.getOgTitle());
    }

    /**
     * @see SeoBean#getTwitterCard()
     * @verifies be summary without image
     */
    @Test
    void getTwitterCard_shouldBeSummaryWithoutImage() throws Exception {
        setLogo(null);
        assertEquals("summary", bean("/search.xhtml", 200).getTwitterCard());
    }

    /**
     * @see SeoBean#getTwitterCard()
     * @verifies keep player for video with permitted thumbnail
     */
    @Test
    void getTwitterCard_shouldKeepPlayerForVideoWithPermittedThumbnail() throws Exception {
        PhysicalElement page = page("video/mp4", "00000001.mp4");
        when(page.getThumbnailUrl()).thenReturn("https://example.org/thumb.jpg");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS)).thenReturn(AccessPermission.granted());
        loadRecord(element(Map.of()), page);
        assertEquals("player", bean("/viewObject.xhtml", 200).getTwitterCard());
    }

    /**
     * @see SeoBean#getTwitterCard()
     * @verifies keep record of first read if record is unloaded during request
     */
    @Test
    void getTwitterCard_shouldKeepRecordOfFirstReadIfRecordIsUnloadedDuringRequest() throws Exception {
        PhysicalElement page = page("video/mp4", "00000001.mp4");
        when(page.getThumbnailUrl()).thenReturn("https://example.org/thumb.jpg");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS)).thenReturn(AccessPermission.granted());
        loadRecord(element(Map.of()), page);
        SeoBean bean = bean("/viewObject.xhtml", 200);
        assertEquals(SeoPageKind.RECORD, bean.getPageKind());
        when(adb.getLoadedViewManager()).thenReturn(null);
        assertEquals("player", bean.getTwitterCard());
    }

    /**
     * @see SeoBean#getTwitterCard()
     * @verifies be summary for video without permitted thumbnail
     */
    @Test
    void getTwitterCard_shouldBeSummaryForVideoWithoutPermittedThumbnail() throws Exception {
        PhysicalElement page = page("video/mp4", "00000001.mp4");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS)).thenReturn(AccessPermission.denied());
        loadRecord(element(Map.of()), page);
        assertEquals("summary", bean("/viewObject.xhtml", 200).getTwitterCard());
    }

    /**
     * @see SeoBean#getTwitterCard()
     * @verifies be summary for video if access ticket required
     */
    @Test
    void getTwitterCard_shouldBeSummaryForVideoIfAccessTicketRequired() throws Exception {
        PhysicalElement page = page("video/mp4", "00000001.mp4");
        when(page.getThumbnailUrl()).thenReturn("https://example.org/thumb.jpg");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS)).thenReturn(AccessPermission.granted());
        loadRecord(element(Map.of()), page);
        when(viewManager.isRecordAccessTicketRequired()).thenReturn(true);
        assertEquals("summary", bean("/viewObject.xhtml", 200).getTwitterCard());
    }

    /**
     * @see SeoBean#getDescription()
     * @verifies use view manager anchor
     */
    @Test
    void getDescription_shouldUseViewManagerAnchor() throws Exception {
        StructElement top = spy(element(Map.of()));
        loadRecord(top, null);
        StructElement anchor = element(Map.of("MD_INFORMATION", List.of("Description of the whole periodical")));
        when(viewManager.getAnchorStructElement()).thenReturn(anchor);
        assertEquals("Description of the whole periodical", bean("/viewObject.xhtml", 200).getDescription());
        verify(top, never()).getParent();
    }

    /**
     * @see SeoBean#getDescription()
     * @verifies use linked work for cms page with work
     */
    @Test
    void getDescription_shouldUseLinkedWorkForCmsPageWithWork() throws Exception {
        loadCmsPage();
        loadRecord(element(Map.of("MD_INFORMATION", List.of("Description of the linked work"))), null);
        when(cmsBean.isRelatedWorkLoaded()).thenReturn(true);
        SeoBean bean = bean("/cmsPage.xhtml", 200);
        assertEquals(SeoPageKind.CMS_WITH_WORK, bean.getPageKind());
        assertEquals("Description of the linked work", bean.getDescription());
        assertEquals("About us", bean.getOgTitle());
    }

    /**
     * @see SeoBean#getDescription()
     * @verifies skip work chain for cms page with access ticket
     */
    @Test
    void getDescription_shouldSkipWorkChainForCmsPageWithAccessTicket() throws Exception {
        loadCmsPage();
        loadRecord(element(Map.of("MD_INFORMATION", List.of("Description of the linked work"))), null);
        when(cmsBean.isRelatedWorkLoaded()).thenReturn(true);
        when(viewManager.isRecordAccessTicketRequired()).thenReturn(true);
        SeoBean bean = bean("/cmsPage.xhtml", 200);
        assertEquals(SeoPageKind.CMS_WITH_WORK, bean.getPageKind());
        assertEquals(SITE_DESCRIPTION, bean.getDescription());
    }

    /**
     * @see SeoBean#getDescription()
     * @verifies use site description for cms page without access
     */
    @Test
    void getDescription_shouldUseSiteDescriptionForCmsPageWithoutAccess() throws Exception {
        CMSPage cmsPage = loadCmsPage();
        when(cmsBean.isUserHasAccess(cmsPage)).thenReturn(false);
        loadRecord(element(Map.of("MD_INFORMATION", List.of("Description of the linked work"))), null);
        when(cmsBean.isRelatedWorkLoaded()).thenReturn(true);
        SeoBean bean = bean("/cmsPage.xhtml", 200);
        assertEquals(SeoPageKind.CMS_WITH_WORK, bean.getPageKind());
        assertEquals(SITE_DESCRIPTION, bean.getDescription());
        assertEquals(SITE_NAME, bean.getOgTitle());
        verify(cmsPage, never()).getComponents();
        verify(cmsPage, never()).getTitle(Locale.ENGLISH);
    }

    /**
     * @see SeoBean#getOgTitle()
     * @verifies use site name for unpublished cms page
     */
    @Test
    void getOgTitle_shouldUseSiteNameForUnpublishedCmsPage() throws Exception {
        CMSPage cmsPage = loadCmsPage();
        when(cmsPage.isPublished()).thenReturn(false);
        SeoBean bean = bean("/cmsPage.xhtml", 200);
        assertEquals(SeoPageKind.CMS, bean.getPageKind());
        assertEquals(SITE_NAME, bean.getOgTitle());
        assertEquals(SITE_DESCRIPTION, bean.getDescription());
        verify(cmsPage, never()).getTitle(Locale.ENGLISH);
    }

    /**
     * @see SeoBean#getOgTitle()
     * @verifies use translated page type name for known view
     */
    @Test
    void getOgTitle_shouldUseTranslatedPageTypeNameForKnownView() throws Exception {
        assertEquals("Search", bean("/search.xhtml", 200).getOgTitle());
    }

    /**
     * @see SeoBean#getSiteName()
     * @verifies load theme once per request
     */
    @Test
    void getSiteName_shouldLoadThemeOncePerRequest() throws Exception {
        setLogo("https://example.org/viewer/api/v1/cms/media/files/logo.png/full/max/0/default.png");
        SeoBean bean = bean("/search.xhtml", 200);
        assertEquals(SITE_NAME, bean.getSiteName());
        bean.getOgImage();
        bean.getTwitterCard();
        verify(adminThemesBean, times(1)).getCurrentTheme();
        verify(adminThemesBean, never()).getThemeLabel(anyString());
    }

    /**
     * @see SeoBean#getSiteName()
     * @verifies use application name without theme
     */
    @Test
    void getSiteName_shouldUseApplicationNameWithoutTheme() throws Exception {
        when(adminThemesBean.getCurrentTheme()).thenReturn(null);
        SeoBean bean = bean("/search.xhtml", 200);
        assertEquals("Goobi viewer", bean.getSiteName());
        assertNull(bean.getOgImage());
    }

    /**
     * @see SeoBean#getSiteDescription()
     * @verifies read description from theme
     */
    @Test
    void getSiteDescription_shouldReadDescriptionFromTheme() throws Exception {
        when(theme.getDescription()).thenReturn("<p>Digital   collections</p>");
        SeoBean bean = bean("/index.xhtml", 200);
        assertEquals("Digital collections", bean.getSiteDescription().orElse(null));
    }

    /**
     * @see SeoBean#getSiteDescription()
     * @verifies be empty without theme
     */
    @Test
    void getSiteDescription_shouldBeEmptyWithoutTheme() throws Exception {
        when(adminThemesBean.getCurrentTheme()).thenReturn(null);
        SeoBean bean = bean("/index.xhtml", 200);
        assertTrue(bean.getSiteDescription().isEmpty());
    }

    private StructElement jsonLdRecord() throws Exception {
        StructElement top = element(Map.of());
        top.setPi("PPN123");
        top.setImageNumber(1);
        PhysicalElement page = page("image/tiff", "00000001.tif");
        when(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES)).thenReturn(AccessPermission.granted());
        when(navigationHelper.getApplicationUrl()).thenReturn("https://example.org/viewer/");
        return loadRecord(top, page);
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies be null on non record pages
     */
    @Test
    void getJsonLd_shouldBeNullOnNonRecordPages() throws Exception {
        jsonLdRecord();
        assertNull(bean("/login.xhtml", 200).getJsonLd());
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies be null on error page after record
     */
    @Test
    void getJsonLd_shouldBeNullOnErrorPageAfterRecord() throws Exception {
        jsonLdRecord();
        assertNull(bean("/error.xhtml", 200).getJsonLd());
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies be null if access ticket required
     */
    @Test
    void getJsonLd_shouldBeNullIfAccessTicketRequired() throws Exception {
        jsonLdRecord();
        when(viewManager.isRecordAccessTicketRequired()).thenReturn(true);
        assertNull(bean("/viewObject.xhtml", 200).getJsonLd());
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies omit image if access denied
     */
    @Test
    void getJsonLd_shouldOmitImageIfAccessDenied() throws Exception {
        jsonLdRecord();
        PhysicalElement denied = page("image/tiff", "00000001.tif");
        when(denied.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES)).thenReturn(AccessPermission.denied());
        when(viewManager.getCurrentPage()).thenReturn(denied);
        String json = bean("/viewObject.xhtml", 200).getJsonLd();
        assertNotNull(json);
        assertFalse(json.contains("\"image\""));
        assertFalse(json.contains(IMAGE_URL));
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies write absolute urls
     */
    @Test
    void getJsonLd_shouldWriteAbsoluteUrls() throws Exception {
        jsonLdRecord();
        String json = bean("/viewObject.xhtml", 200).getJsonLd();
        assertNotNull(json);
        JSONObject parsed = new JSONObject(json);
        assertTrue(parsed.getString("url").startsWith("https://example.org/viewer/"), parsed.getString("url"));
        assertFalse(parsed.getString("url").contains("//object"));
        assertEquals(IMAGE_URL, parsed.getString("image"));
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies join relative url with application url without double slash
     */
    @Test
    void getJsonLd_shouldJoinRelativeUrlWithApplicationUrlWithoutDoubleSlash() throws Exception {
        jsonLdRecord();
        when(navigationHelper.getApplicationUrl()).thenReturn("https://example.org/viewer");
        String url = new JSONObject(bean("/viewObject.xhtml", 200).getJsonLd()).getString("url");
        assertTrue(url.startsWith("https://example.org/viewer/"), url);
        assertFalse(url.substring("https://".length()).contains("//"), url);
    }

    private static final String ARCHIVE_NODE = "node_1";

    private StructElement archiveRecord() throws Exception {
        StructElement top = jsonLdRecord();
        top.setDocStructType("Folder_Unmapped");
        top.setMetadataFields(new HashMap<>(Map.of("EAD_NODE_ID", List.of(ARCHIVE_NODE))));
        when(viewManager.getArchiveEntryIdentifier()).thenReturn(ARCHIVE_NODE);
        when(viewManager.isDisplayArchivesWidget()).thenReturn(true);
        when(viewManager.getArchiveUrlForIdentifier(anyString()))
                .thenAnswer(i -> "archives/A1/?selected=" + i.getArgument(0) + "#selected");
        return top;
    }

    private static ArchiveEntry archiveEntry(String id, String label, ArchiveEntry parent, List<String> accessConditions) {
        ArchiveEntry entry = mock(ArchiveEntry.class);
        when(entry.getId()).thenReturn(id);
        when(entry.getLabel()).thenReturn(label);
        when(entry.getParentNode()).thenReturn(parent);
        when(entry.getAccessConditions()).thenReturn(accessConditions);
        return entry;
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies link archive parent from view manager
     */
    @Test
    void getJsonLd_shouldLinkArchiveParentFromViewManager() throws Exception {
        archiveRecord();
        ArchiveEntry root = archiveEntry("root", "Archive", null, List.of());
        // Entry directly below the root: the hierarchy holds the entry itself
        ArchiveEntry entry = archiveEntry(ARCHIVE_NODE, "File 1", root, List.of());
        when(viewManager.getArchiveHierarchyForIdentifier(ARCHIVE_NODE)).thenReturn(List.of(entry));
        JSONObject json = new JSONObject(bean("/viewObject.xhtml", 200).getJsonLd());
        assertEquals("ArchiveComponent", json.getString("@type"));
        JSONObject part = json.getJSONObject("isPartOf");
        assertEquals("ArchiveComponent", part.getString("@type"));
        assertEquals("Archive", part.getString("name"));
        assertEquals("https://example.org/viewer/archives/A1/?selected=root#selected", part.getString("url"));

        // Deeper entry: the hierarchy holds the ancestors between root and entry
        ArchiveEntry series = archiveEntry("series_1", "Series 1", root, List.of());
        ArchiveEntry subSeries = archiveEntry("subseries_1", "Subseries 1", series, List.of());
        when(viewManager.getArchiveHierarchyForIdentifier(ARCHIVE_NODE)).thenReturn(List.of(series, subSeries));
        JSONObject deeper = new JSONObject(bean("/viewObject.xhtml", 200).getJsonLd()).getJSONObject("isPartOf");
        assertEquals("Subseries 1", deeper.getString("name"));
        assertEquals("https://example.org/viewer/archives/A1/?selected=subseries_1#selected", deeper.getString("url"));
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies omit archive parent if tree not loaded
     */
    @Test
    void getJsonLd_shouldOmitArchiveParentIfTreeNotLoaded() throws Exception {
        archiveRecord();
        when(viewManager.getArchiveHierarchyForIdentifier(ARCHIVE_NODE)).thenReturn(List.of());
        JSONObject json = new JSONObject(bean("/viewObject.xhtml", 200).getJsonLd());
        assertEquals("ArchiveComponent", json.getString("@type"));
        assertFalse(json.has("isPartOf"));
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies omit archive parent if entry not in tree
     */
    @Test
    void getJsonLd_shouldOmitArchiveParentIfEntryNotInTree() throws Exception {
        archiveRecord();
        ArchiveEntry root = archiveEntry("root", "Archive", null, List.of());
        when(viewManager.getArchiveHierarchyForIdentifier(ARCHIVE_NODE)).thenReturn(List.of(root));
        String json = bean("/viewObject.xhtml", 200).getJsonLd();
        assertFalse(new JSONObject(json).has("isPartOf"));
        assertFalse(json.contains("selected=root"));
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies omit archive parent with access conditions
     */
    @Test
    void getJsonLd_shouldOmitArchiveParentWithAccessConditions() throws Exception {
        archiveRecord();
        // Child of a restricted root: the hierarchy holds the entry itself
        ArchiveEntry root = archiveEntry("root", "Restricted archive", null, List.of("RESTRICTED"));
        ArchiveEntry entry = archiveEntry(ARCHIVE_NODE, "File 1", root, List.of());
        when(viewManager.getArchiveHierarchyForIdentifier(ARCHIVE_NODE)).thenReturn(List.of(entry));
        String json = bean("/viewObject.xhtml", 200).getJsonLd();
        assertFalse(new JSONObject(json).has("isPartOf"));
        assertFalse(json.contains("Restricted archive"));

        // Deeper entry below a restricted series: the hierarchy holds the ancestors between root and entry
        ArchiveEntry openRoot = archiveEntry("root", "Archive", null, List.of());
        ArchiveEntry series = archiveEntry("series_1", "Restricted series", openRoot, List.of("RESTRICTED"));
        when(viewManager.getArchiveHierarchyForIdentifier(ARCHIVE_NODE)).thenReturn(List.of(series));
        String deeper = bean("/viewObject.xhtml", 200).getJsonLd();
        assertFalse(new JSONObject(deeper).has("isPartOf"));
        assertFalse(deeper.contains("Restricted series"));
        verify(root, never()).isAccessAllowed();
        verify(series, never()).isAccessAllowed();
    }

    private StructElement breadcrumbRecord() throws Exception {
        StructElement top = jsonLdRecord();
        top.setDocStructType("PeriodicalVolume");
        top.setLabel("Volume 1");
        StructElement anchor = element(Map.of());
        anchor.setDocStructType("Periodical");
        anchor.setPi("PPN100");
        anchor.setLabel("Example Journal");
        anchor.setAnchor(true);
        when(viewManager.getAnchorStructElement()).thenReturn(anchor);
        return top;
    }

    private static List<String> names(String breadcrumbJson) {
        JSONArray elements = new JSONObject(breadcrumbJson).getJSONArray("itemListElement");
        return elements.toList().stream().map(o -> String.valueOf(((Map<?, ?>) o).get("name"))).toList();
    }

    /**
     * @see SeoBean#getBreadcrumbJsonLd()
     * @verifies list home anchor and work
     */
    @Test
    void getBreadcrumbJsonLd_shouldListHomeAnchorAndWork() throws Exception {
        breadcrumbRecord();
        SeoBean bean = spy(bean("/viewObject.xhtml", 200));
        doReturn(List.of()).when(bean).getCollectionBreadcrumbs(any(), any());
        String json = bean.getBreadcrumbJsonLd();
        assertNotNull(json);
        JSONObject parsed = new JSONObject(json);
        assertEquals("BreadcrumbList", parsed.getString("@type"));
        assertEquals(List.of(SITE_NAME, "Example Journal", "Volume 1"), names(json));
        JSONArray elements = parsed.getJSONArray("itemListElement");
        assertEquals("https://example.org/viewer/", elements.getJSONObject(0).getString("item"));
        for (int i = 0; i < elements.length(); i++) {
            assertEquals(i + 1, elements.getJSONObject(i).getInt("position"));
            assertTrue(elements.getJSONObject(i).getString("item").startsWith("https://example.org/viewer/"));
        }
        assertTrue(elements.getJSONObject(1).getString("item").contains("PPN100"), elements.getJSONObject(1).getString("item"));
        assertEquals(new JSONObject(bean.getJsonLd()).getString("url"), elements.getJSONObject(2).getString("item"));
        assertSame(json, bean.getBreadcrumbJsonLd());
        verify(bean, times(1)).getCollectionBreadcrumbs(any(), any());
    }

    /**
     * @see SeoBean#getBreadcrumbJsonLd()
     * @verifies insert collection levels
     */
    @Test
    void getBreadcrumbJsonLd_shouldInsertCollectionLevels() throws Exception {
        breadcrumbRecord();
        SeoBean bean = spy(bean("/viewObject.xhtml", 200));
        doReturn(List.of(new BreadcrumbItem("Collection A", "https://example.org/viewer/search/-/-/1/-/DC%3Aa/"),
                new BreadcrumbItem("Collection A.B", "https://example.org/viewer/search/-/-/1/-/DC%3Aa.b/")))
                        .when(bean).getCollectionBreadcrumbs(any(), any());
        String json = bean.getBreadcrumbJsonLd();
        assertEquals(List.of(SITE_NAME, "Collection A", "Collection A.B", "Example Journal", "Volume 1"), names(json));
        assertEquals("https://example.org/viewer/search/-/-/1/-/DC%3Aa.b/",
                new JSONObject(json).getJSONArray("itemListElement").getJSONObject(2).getString("item"));
    }

    /**
     * @see SeoBean#getBreadcrumbJsonLd()
     * @verifies be null if access ticket required
     */
    @Test
    void getBreadcrumbJsonLd_shouldBeNullIfAccessTicketRequired() throws Exception {
        breadcrumbRecord();
        when(viewManager.isRecordAccessTicketRequired()).thenReturn(true);
        SeoBean bean = spy(bean("/viewObject.xhtml", 200));
        assertNull(bean.getBreadcrumbJsonLd());
        verify(bean, never()).getCollectionBreadcrumbs(any(), any());
    }

    /**
     * @see SeoBean#getBreadcrumbJsonLd()
     * @verifies be null on non record pages
     */
    @Test
    void getBreadcrumbJsonLd_shouldBeNullOnNonRecordPages() throws Exception {
        breadcrumbRecord();
        SeoBean login = spy(bean("/login.xhtml", 200));
        assertNull(login.getBreadcrumbJsonLd());
        verify(login, never()).getCollectionBreadcrumbs(any(), any());
        assertNull(bean("/error.xhtml", 200).getBreadcrumbJsonLd());
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies not read archive tree without archive widget
     */
    @Test
    void getJsonLd_shouldNotReadArchiveTreeWithoutArchiveWidget() throws Exception {
        archiveRecord();
        when(viewManager.isDisplayArchivesWidget()).thenReturn(false);
        JSONObject json = new JSONObject(bean("/viewObject.xhtml", 200).getJsonLd());
        assertEquals("ArchiveComponent", json.getString("@type"));
        assertFalse(json.has("isPartOf"));
        verify(viewManager, never()).getArchiveHierarchyForIdentifier(anyString());
    }

    /**
     * @see SeoBean#getJsonLd()
     * @verifies not read archive tree for other types
     */
    @Test
    void getJsonLd_shouldNotReadArchiveTreeForOtherTypes() throws Exception {
        StructElement top = archiveRecord();
        top.setDocStructType("Monograph");
        JSONObject json = new JSONObject(bean("/viewObject.xhtml", 200).getJsonLd());
        assertEquals("Book", json.getString("@type"));
        verify(viewManager, never()).getArchiveHierarchyForIdentifier(anyString());
        verify(viewManager, never()).isDisplayArchivesWidget();
    }

    /**
     * @see SeoBean#getCollectionBreadcrumbs(StructElement, Locale)
     * @verifies return empty list without hierarchy field
     */
    @Test
    void getCollectionBreadcrumbs_shouldReturnEmptyListWithoutHierarchyField() throws Exception {
        Configuration config = spy(DataManager.getInstance().getConfiguration());
        when(config.getCollectionHierarchyField()).thenReturn(null);
        DataManager.getInstance().injectConfiguration(config);
        StructElement top = element(Map.of("MD_KNOWLEDGEFIELD", List.of("a.b")));
        assertTrue(bean("/viewObject.xhtml", 200).getCollectionBreadcrumbs(top, Locale.ENGLISH).isEmpty());
    }

    /**
     * @see SeoBean#getCollectionBreadcrumbs(StructElement, Locale)
     * @verifies return empty list for several collections
     */
    @Test
    void getCollectionBreadcrumbs_shouldReturnEmptyListForSeveralCollections() throws Exception {
        String field = DataManager.getInstance().getConfiguration().getCollectionHierarchyField();
        assertNotNull(field);
        StructElement top = element(Map.of(field, List.of("a.b", "c")));
        assertTrue(bean("/viewObject.xhtml", 200).getCollectionBreadcrumbs(top, Locale.ENGLISH).isEmpty());
    }

    /**
     * @see SeoBean#getCollectionBreadcrumbs(StructElement, Locale)
     * @verifies return one entry per collection level
     */
    @Test
    void getCollectionBreadcrumbs_shouldReturnOneEntryPerCollectionLevel() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        String field = config.getCollectionHierarchyField();
        assertNotNull(field);
        assertEquals("/", config.getCollectionSplittingChar(field));
        when(navigationHelper.getApplicationUrl()).thenReturn("https://example.org/viewer/");
        StructElement top = element(Map.of(field, List.of("a/b")));
        List<BreadcrumbItem> items = bean("/viewObject.xhtml", 200).getCollectionBreadcrumbs(top, Locale.ENGLISH);
        assertEquals(2, items.size());
        assertEquals("a", items.get(0).name());
        assertEquals("a/b", items.get(1).name());
        assertEquals("https://example.org/viewer/search/-/-/1/-/" + field + "%3Aa/", items.get(0).url());
        assertEquals("https://example.org/viewer/search/-/-/1/-/" + field + "%3AaU002Fb/", items.get(1).url());
    }
}
