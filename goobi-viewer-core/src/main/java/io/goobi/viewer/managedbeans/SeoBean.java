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

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.archives.ArchiveEntry;
import io.goobi.viewer.model.cms.SimpleMediaHolder;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.seo.ArchiveLink;
import io.goobi.viewer.model.seo.BreadcrumbItem;
import io.goobi.viewer.model.seo.DateNormalizer;
import io.goobi.viewer.model.seo.DescriptionResolver;
import io.goobi.viewer.model.seo.DescriptionSentenceBuilder;
import io.goobi.viewer.model.seo.JsonLdBuilder;
import io.goobi.viewer.model.seo.JsonLdContext;
import io.goobi.viewer.model.seo.MetadataRoleResolver;
import io.goobi.viewer.model.seo.PageDescription;
import io.goobi.viewer.model.seo.SeoPageKind;
import io.goobi.viewer.model.seo.SeoPageKindDetector;
import io.goobi.viewer.model.seo.SeoValueFormatter;
import io.goobi.viewer.model.seo.SiteDescription;
import io.goobi.viewer.model.translations.IPolyglott;
import io.goobi.viewer.model.viewer.CompoundLabeledLink;
import io.goobi.viewer.model.viewer.LabeledLink;
import io.goobi.viewer.model.viewer.MimeType;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.ViewManager;
import io.goobi.viewer.model.viewer.themes.ThemeConfiguration;
import jakarta.enterprise.context.RequestScoped;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Provides the page description, Open Graph and Twitter Card values of the current request as plain text.
 *
 * <p>The page kind is derived from the view id of the request, not from the session state, so pages that do not reset the session beans
 * do not inherit title, image or description of a previously opened record or CMS page. All values are computed at most once per request.
 */
@Named
@RequestScoped
public class SeoBean {

    private static final Logger logger = LogManager.getLogger(SeoBean.class);

    static final int IMAGE_WIDTH = 750;
    static final String CARD_PLAYER = "player";
    static final String CARD_LARGE_IMAGE = "summary_large_image";
    static final String CARD_SUMMARY = "summary";
    private static final List<String> RASTER_EXTENSIONS = List.of(".png", ".jpg", ".jpeg", ".webp");

    @Inject
    private ActiveDocumentBean activeDocumentBean;
    @Inject
    private CmsBean cmsBean;
    @Inject
    private NavigationHelper navigationHelper;
    @Inject
    private AdminThemesBean adminThemesBean;

    private final Supplier<String> applicationNameSupplier;
    private final Supplier<RequestInfo> requestInfoSupplier;
    private final Function<Locale, DescriptionResolver> resolverFactory;

    private RequestInfo requestInfo;
    private boolean recordViewManagerRead;
    private ViewManager recordViewManager;
    private SeoPageKind pageKind;
    private Boolean accessTicketRequired;
    private Boolean cmsPageVisible;
    private MetadataRoleResolver roleResolver;
    private boolean descriptionComputed;
    private String description;
    private boolean ogTitleComputed;
    private String ogTitle;
    private boolean ogImageComputed;
    private String ogImage;
    private boolean jsonLdComputed;
    private String jsonLd;
    private boolean breadcrumbJsonLdComputed;
    private String breadcrumbJsonLd;
    private String siteName;
    private boolean themeLoaded;
    private ThemeConfiguration theme;

    /**
     * Creates a new SeoBean instance that reads the request properties from the current faces context.
     */
    public SeoBean() {
        this.applicationNameSupplier = () -> DataManager.getInstance().getConfiguration().getName();
        this.requestInfoSupplier = SeoBean::readRequestInfo;
        this.resolverFactory = this::createDescriptionResolver;
    }

    /**
     * Creates a new SeoBean instance for testing.
     *
     * @param activeDocumentBean bean holding the loaded record
     * @param cmsBean bean holding the current CMS page
     * @param navigationHelper bean providing the current URL
     * @param adminThemesBean bean providing the theme label and logo
     * @param applicationNameSupplier supplies the configured application name
     * @param requestInfoSupplier supplies the properties of the current request
     * @param resolverFactory creates the description resolver for a language
     */
    SeoBean(ActiveDocumentBean activeDocumentBean, CmsBean cmsBean, NavigationHelper navigationHelper, AdminThemesBean adminThemesBean,
            Supplier<String> applicationNameSupplier, Supplier<RequestInfo> requestInfoSupplier,
            Function<Locale, DescriptionResolver> resolverFactory) {
        this.activeDocumentBean = activeDocumentBean;
        this.cmsBean = cmsBean;
        this.navigationHelper = navigationHelper;
        this.adminThemesBean = adminThemesBean;
        this.applicationNameSupplier = applicationNameSupplier;
        this.requestInfoSupplier = requestInfoSupplier;
        this.resolverFactory = resolverFactory;
    }

    /**
     * Returns the SEO page kind of the current request.
     *
     * @return the detected page kind
     */
    public SeoPageKind getPageKind() {
        if (pageKind == null) {
            RequestInfo info = getRequestInfo();
            CMSPage cmsPage = cmsBean.getCurrentPage();
            boolean cmsPageLoaded = cmsPage != null && cmsPage.getId() != null;
            pageKind = SeoPageKindDetector.detect(info.viewId(), info.responseStatus(), info.errorAttributeSet(), cmsPageLoaded,
                    cmsPageLoaded && isRelatedWorkLoaded(), getRecordViewManager() != null);
        }
        return pageKind;
    }

    /**
     * Returns the page description for the description, og:description and twitter:description tags.
     *
     * @return plain text of at most 160 characters; null on error pages or if there is no description
     * @should return unescaped plain text
     * @should use site description if access ticket required
     * @should use view manager anchor
     * @should use linked work for cms page with work
     * @should skip work chain for cms page with access ticket
     * @should use site description for cms page without access
     */
    public String getDescription() {
        if (!descriptionComputed) {
            descriptionComputed = true;
            PageDescription pageDescription = resolveDescription();
            description = pageDescription == null ? null : pageDescription.text();
        }
        return description;
    }

    /**
     * Returns the title for the og:title and twitter:title tags.
     *
     * @return the record title as shown in the browser title bar on record pages, the title of published CMS pages the requesting user
     *         may access, the translated page type name or the website name on other pages; null on error pages
     * @should not use record title on login after record
     * @should use title bar label on record page
     * @should use top structure element label without title bar label
     * @should use site name for unknown page type
     * @should use translated page type name for known view
     * @should use site name for unpublished cms page
     */
    public String getOgTitle() {
        if (!ogTitleComputed) {
            ogTitleComputed = true;
            ogTitle = resolveOgTitle();
        }
        return ogTitle;
    }

    /**
     * Returns the image URL for the og:image and twitter:image tags.
     *
     * <p>On record pages the image is checked with the permissions of the requesting user, without the concurrent view check that
     * {@link PhysicalElement#isAccessPermissionImage()} performs.
     *
     * @return absolute image URL; null if there is no image the requesting user may see
     * @should be null if image permission denied
     * @should return image url if image permission granted
     * @should return image url for external file without permission check
     * @should be null if access check throws
     * @should be null without current page
     * @should return thumbnail for permitted video
     * @should be null if theme has no logo
     * @should be null for svg logo
     * @should return absolute raster logo
     * @should be null for relative logo
     * @should be null if access ticket required
     */
    public String getOgImage() {
        if (!ogImageComputed) {
            ogImageComputed = true;
            ogImage = resolveOgImage();
        }
        return ogImage;
    }

    /**
     * Returns the URL for the og:url tag.
     *
     * @return absolute URL of the current page; null on error pages
     */
    public String getOgUrl() {
        if (getPageKind() == SeoPageKind.ERROR) {
            return null;
        }
        return navigationHelper.getCurrentUrl();
    }

    /**
     * Returns the website name for the og:site_name tag and the composite description sentence.
     *
     * @return label of the current theme, or the configured application name if there is no theme label
     * @should load theme once per request
     * @should use application name without theme
     */
    public String getSiteName() {
        if (siteName == null) {
            ThemeConfiguration currentTheme = getCurrentTheme();
            String label = currentTheme == null ? null : currentTheme.getLabel();
            siteName = label != null ? label : applicationNameSupplier.get();
        }
        return siteName;
    }

    /**
     * Returns the website description from the theme settings.
     *
     * @return the prepared description; empty if the theme has none or there is no theme
     * @should read description from theme
     * @should be empty without theme
     */
    Optional<String> getSiteDescription() {
        ThemeConfiguration currentTheme = getCurrentTheme();
        return SiteDescription.read(currentTheme == null ? null : currentTheme.getDescription());
    }

    /**
     * Returns the value of the twitter:card tag.
     *
     * @return player for video records with an image and without access ticket, summary_large_image if there is an image, summary otherwise;
     *         null on error pages
     * @should be summary without image
     * @should keep player for video with permitted thumbnail
     * @should be summary for video without permitted thumbnail
     * @should be summary for video if access ticket required
     * @should keep record of first read if record is unloaded during request
     */
    public String getTwitterCard() {
        SeoPageKind kind = getPageKind();
        if (kind == SeoPageKind.ERROR) {
            return null;
        }
        if (kind == SeoPageKind.RECORD) {
            PhysicalElement page = getRecordViewManager().getCurrentPage();
            if (page != null && page.getMediaType().isVideo() && !isAccessTicketRequired() && getOgImage() != null) {
                return CARD_PLAYER;
            }
        }
        return getOgImage() != null ? CARD_LARGE_IMAGE : CARD_SUMMARY;
    }

    /**
     * Checks whether the description, Open Graph and Twitter Card tags are rendered.
     *
     * @return true on all pages except error pages
     * @should be false on error page after record
     */
    public boolean isRenderSocialTags() {
        return getPageKind() != SeoPageKind.ERROR;
    }

    /**
     * Checks whether the JSON-LD block is rendered.
     *
     * @return true on record pages of records that do not require an access ticket
     * @should be true for record without access ticket
     */
    public boolean isRenderJsonLd() {
        return getPageKind() == SeoPageKind.RECORD && !isAccessTicketRequired();
    }

    /**
     * Returns the schema.org JSON-LD of the loaded record for embedding in a script block.
     *
     * @return JSON with escaped angle brackets and ampersands; null if the block is not rendered or the serialization fails
     * @should be null on non record pages
     * @should be null on error page after record
     * @should be null if access ticket required
     * @should omit image if access denied
     * @should write absolute urls
     * @should join relative url with application url without double slash
     * @should link archive parent from view manager
     * @should omit archive parent if tree not loaded
     * @should omit archive parent if entry not in tree
     * @should omit archive parent with access conditions
     * @should not read archive tree without archive widget
     * @should not read archive tree for other types
     */
    public String getJsonLd() {
        if (!jsonLdComputed) {
            jsonLdComputed = true;
            jsonLd = resolveJsonLd();
        }
        return jsonLd;
    }

    private String resolveJsonLd() {
        if (!isRenderJsonLd()) {
            return null;
        }
        ViewManager viewManager = getRecordViewManager();
        StructElement top = viewManager == null ? null : viewManager.getTopStructElement();
        if (top == null) {
            return null;
        }
        Optional<StructElement> anchor = getAnchor();
        JsonLdContext context = new JsonLdContext(toAbsoluteUrl(top.getUrl()), getOgImage(), getSiteName(),
                anchor.map(a -> toAbsoluteUrl(a.getUrl())).orElse(null), getArchiveParent(viewManager, top));
        return createJsonLdBuilder().build(top, anchor, context, getRequestInfo().locale());
    }

    /**
     * Returns the schema.org BreadcrumbList of the loaded record for embedding in a second script block.
     *
     * <p>The entries are the start page, the collection levels shown in the visible breadcrumbs, the anchor and the record.
     *
     * @return JSON with escaped angle brackets and ampersands; null if the JSON-LD block is not rendered, fewer than two entries exist or the
     *         serialization fails
     * @should list home anchor and work
     * @should insert collection levels
     * @should be null if access ticket required
     * @should be null on non record pages
     */
    public String getBreadcrumbJsonLd() {
        if (!breadcrumbJsonLdComputed) {
            breadcrumbJsonLdComputed = true;
            breadcrumbJsonLd = resolveBreadcrumbJsonLd();
        }
        return breadcrumbJsonLd;
    }

    private String resolveBreadcrumbJsonLd() {
        if (!isRenderJsonLd()) {
            return null;
        }
        ViewManager viewManager = getRecordViewManager();
        StructElement top = viewManager == null ? null : viewManager.getTopStructElement();
        if (top == null) {
            return null;
        }
        Locale locale = getRequestInfo().locale();
        JsonLdBuilder builder = createJsonLdBuilder();
        List<BreadcrumbItem> items = new ArrayList<>();
        items.add(new BreadcrumbItem(getSiteName(), navigationHelper.getApplicationUrl()));
        items.addAll(getCollectionBreadcrumbs(top, locale));
        getAnchor().ifPresent(a -> items.add(new BreadcrumbItem(builder.getName(a, locale).orElse(null), toAbsoluteUrl(a.getUrl()))));
        items.add(new BreadcrumbItem(builder.getName(top, locale).orElse(null), toAbsoluteUrl(top.getUrl())));
        return JsonLdBuilder.buildBreadcrumbList(items);
    }

    /**
     * Returns the collection levels of the record as the visible breadcrumbs show them.
     *
     * <p>Like the visible breadcrumbs, the levels are only added if hierarchy breadcrumbs are enabled for a collection field and the record
     * belongs to exactly one collection of that field. Building the links queries the CMS collections of the field and, for CMS collections
     * with a representative record, the index.
     *
     * @param top the record
     * @param locale language of the collection names
     * @return entries from the top collection level down; empty if no collection levels are shown
     * @should return empty list without hierarchy field
     * @should return empty list for several collections
     * @should return one entry per collection level
     */
    List<BreadcrumbItem> getCollectionBreadcrumbs(StructElement top, Locale locale) {
        Configuration config = DataManager.getInstance().getConfiguration();
        String field = config.getCollectionHierarchyField();
        if (field == null) {
            return List.of();
        }
        List<String> collections = top.getMetadataValues(field);
        if (collections.size() != 1 || !MetadataRoleResolver.isValidValue(collections.get(0))) {
            return List.of();
        }
        List<String> hierarchy = StringTools.getHierarchyForCollection(collections.get(0), config.getCollectionSplittingChar(field));
        List<BreadcrumbItem> items = new ArrayList<>(hierarchy.size());
        for (LabeledLink link : new CompoundLabeledLink("browseCollection", "", field, hierarchy, 0).getSubLinks()) {
            items.add(new BreadcrumbItem(ViewerResourceBundle.getTranslation(link.getName(), locale), toAbsoluteUrl(link.getUrl())));
        }
        return items;
    }

    /**
     * Returns the parent node of the archive node linked to the record.
     *
     * <p>Only the archive tree the view manager loaded when opening the record is read. A parent node with access conditions is never linked;
     * only the presence of conditions is checked, because evaluating them would query the index and the database on every request.
     *
     * <p>The tree is only read for archive components whose archive node exists in the index, the same gate as the visible archive widget: for
     * a node missing from a partly loaded tree, the lookup would query the index while holding the lock of the application-wide tree, and
     * misses are not cached.
     */
    private ArchiveLink getArchiveParent(ViewManager viewManager, StructElement top) {
        String identifier = viewManager.getArchiveEntryIdentifier();
        if (StringUtils.isEmpty(identifier) || !JsonLdBuilder.isArchiveComponent(top) || !viewManager.isDisplayArchivesWidget()) {
            return null;
        }
        // The hierarchy is empty if no tree is loaded, the root alone if the entry is not in the tree, the entry alone if it is the root or a
        // child of the root, and the ancestors between root and entry otherwise.
        List<ArchiveEntry> hierarchy = viewManager.getArchiveHierarchyForIdentifier(identifier);
        if (hierarchy == null || hierarchy.isEmpty()) {
            return null;
        }
        ArchiveEntry last = hierarchy.get(hierarchy.size() - 1);
        ArchiveEntry parent;
        if (identifier.equals(last.getId())) {
            parent = last.getParentNode();
        } else if (hierarchy.size() == 1 && last.getParentNode() == null) {
            return null;
        } else {
            parent = last;
        }
        if (parent == null || parent.getAccessConditions() == null || !parent.getAccessConditions().isEmpty()
                || !MetadataRoleResolver.isValidValue(parent.getLabel())) {
            return null;
        }
        return new ArchiveLink(parent.getLabel(), toAbsoluteUrl(viewManager.getArchiveUrlForIdentifier(parent.getId())));
    }

    private JsonLdBuilder createJsonLdBuilder() {
        MetadataRoleResolver roles = getRoleResolver();
        return new JsonLdBuilder(roles, new DateNormalizer(roles),
                v -> SeoValueFormatter.toLicenseUrl(v, DataManager.getInstance().getConfiguration()));
    }

    private String toAbsoluteUrl(String url) {
        if (StringUtils.isBlank(url) || url.startsWith("http://") || url.startsWith("https://")) {
            return url;
        }
        String base = navigationHelper.getApplicationUrl();
        return (base.endsWith("/") ? base : base + "/") + (url.startsWith("/") ? url.substring(1) : url);
    }

    private PageDescription resolveDescription() {
        SeoPageKind kind = getPageKind();
        if (kind == SeoPageKind.ERROR) {
            return null;
        }
        Locale locale = getRequestInfo().locale();
        DescriptionResolver resolver = resolverFactory.apply(locale);
        if ((kind == SeoPageKind.CMS || kind == SeoPageKind.CMS_WITH_WORK) && !isCmsPageVisible()) {
            return resolver.forSiteOnly();
        }
        return switch (kind) {
            case RECORD -> getUnrestrictedWork().map(top -> resolver.forRecord(top, getAnchor(), locale)).orElseGet(resolver::forSiteOnly);
            case CMS -> resolver.forCmsPage(cmsBean.getCurrentPage(), Optional.empty(), Optional.empty(), locale);
            case CMS_WITH_WORK -> {
                Optional<StructElement> work = getUnrestrictedWork();
                yield resolver.forCmsPage(cmsBean.getCurrentPage(), work, work.isPresent() ? getAnchor() : Optional.empty(), locale);
            }
            default -> resolver.forSiteOnly();
        };
    }

    private String resolveOgTitle() {
        return switch (getPageKind()) {
            case ERROR -> null;
            case RECORD -> getRecordTitle();
            case CMS, CMS_WITH_WORK -> isCmsPageVisible() ? getCmsTitle() : getSiteName();
            default -> getPageTypeTitle();
        };
    }

    private String getRecordTitle() {
        try {
            String label = activeDocumentBean.getTitleBarLabel(getRequestInfo().locale());
            if (StringUtils.isNotBlank(label)) {
                return label;
            }
        } catch (IndexUnreachableException | PresentationException | DAOException | ViewerConfigurationException e) {
            logger.warn("Could not determine the title bar label: {}", e.getMessage());
        }
        StructElement top = getRecordViewManager().getTopStructElement();
        return top == null ? null : top.getLabel();
    }

    private String getCmsTitle() {
        CMSPage page = cmsBean.getCurrentPage();
        String title = page.getTitle(getRequestInfo().locale());
        if (StringUtils.isBlank(title)) {
            title = page.getTitle();
        }
        return StringUtils.isBlank(title) ? getSiteName() : title;
    }

    private String getPageTypeTitle() {
        PageType pageType = PageType.getByName(FilenameUtils.getBaseName(getRequestInfo().viewId()));
        if (pageType == null || pageType == PageType.other || StringUtils.isBlank(pageType.getLabel())) {
            return getSiteName();
        }
        String translated = ViewerResourceBundle.getTranslation(pageType.getLabel(), getRequestInfo().locale());
        return StringUtils.isBlank(translated) ? getSiteName() : translated;
    }

    private String resolveOgImage() {
        return switch (getPageKind()) {
            case ERROR -> null;
            case RECORD -> isAccessTicketRequired() ? null : getRecordImage(getRecordViewManager().getCurrentPage());
            default -> getThemeLogo();
        };
    }

    private static String getRecordImage(PhysicalElement page) {
        if (page == null) {
            return null;
        }
        MimeType mediaType = page.getMediaType();
        try {
            if (mediaType.isAllowsImageView()) {
                if ((page.getFilepath() != null && page.getFilepath().startsWith("http"))
                        || page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES).isGranted()) {
                    return page.getImageUrl(IMAGE_WIDTH);
                }
            } else if ((mediaType.isVideo() || mediaType.isAudio())
                    && page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS).isGranted()) {
                return page.getThumbnailUrl();
            }
        } catch (IndexUnreachableException | DAOException | ViewerConfigurationException e) {
            logger.warn("Could not check the image permission of page {}: {}", page.getOrder(), e.getMessage());
        }
        return null;
    }

    /**
     * Returns the logo of the current theme if it is an absolute URL of a raster image; social networks do not display SVG.
     */
    private String getThemeLogo() {
        ThemeConfiguration currentTheme = getCurrentTheme();
        SimpleMediaHolder logo = currentTheme == null ? null : currentTheme.getLogo();
        if (logo == null || !logo.hasMediaItem()) {
            return null;
        }
        URI uri = logo.getMediaItem().getIconURI();
        return isAbsoluteRasterImage(uri) ? uri.toString() : null;
    }

    /**
     * Returns the theme of the current request, loaded at most once per request; null if there is none or it cannot be loaded.
     */
    private ThemeConfiguration getCurrentTheme() {
        if (!themeLoaded) {
            themeLoaded = true;
            try {
                theme = adminThemesBean.getCurrentTheme();
            } catch (DAOException e) {
                logger.warn("Could not load the current theme: {}", e.getMessage());
            }
        }
        return theme;
    }

    private static boolean isAbsoluteRasterImage(URI uri) {
        if (uri == null || !uri.isAbsolute() || uri.getPath() == null) {
            return false;
        }
        String path = uri.getPath().toLowerCase(Locale.ROOT);
        return RASTER_EXTENSIONS.stream().anyMatch(path::endsWith);
    }

    /**
     * Returns the view manager of the loaded record without triggering a reload of the active document bean.
     *
     * <p>It is read once per request: a parallel request of the same session may reset the session-scoped active document bean, and all tags
     * of this request must describe the same record.
     */
    private ViewManager getRecordViewManager() {
        if (!recordViewManagerRead) {
            recordViewManagerRead = true;
            recordViewManager = activeDocumentBean.getLoadedViewManager();
        }
        return recordViewManager;
    }

    /**
     * Returns the top structure element of the loaded record, or empty if there is none or the record requires an access ticket.
     */
    private Optional<StructElement> getUnrestrictedWork() {
        ViewManager viewManager = getRecordViewManager();
        if (viewManager == null || isAccessTicketRequired()) {
            return Optional.empty();
        }
        return Optional.ofNullable(viewManager.getTopStructElement());
    }

    private Optional<StructElement> getAnchor() {
        ViewManager viewManager = getRecordViewManager();
        return viewManager == null ? Optional.empty() : Optional.ofNullable(viewManager.getAnchorStructElement());
    }

    private boolean isAccessTicketRequired() {
        if (accessTicketRequired == null) {
            ViewManager viewManager = getRecordViewManager();
            accessTicketRequired = viewManager != null && viewManager.isRecordAccessTicketRequired();
        }
        return accessTicketRequired;
    }

    /**
     * Checks whether the current CMS page is published and accessible to the requesting user; admin backend access is deliberately ignored,
     * because the meta tags are read by crawlers and link previews and must not reveal pages ordinary visitors cannot see.
     */
    private boolean isCmsPageVisible() {
        if (cmsPageVisible == null) {
            CMSPage page = cmsBean.getCurrentPage();
            cmsPageVisible = page != null && page.isPublished() && cmsBean.isUserHasAccess(page);
        }
        return cmsPageVisible;
    }

    private boolean isRelatedWorkLoaded() {
        try {
            return getRecordViewManager() != null && cmsBean.isRelatedWorkLoaded();
        } catch (IndexUnreachableException e) {
            logger.warn("Could not check the related work of the CMS page: {}", e.getMessage());
            return false;
        }
    }

    private RequestInfo getRequestInfo() {
        if (requestInfo == null) {
            requestInfo = requestInfoSupplier.get();
        }
        return requestInfo;
    }

    private MetadataRoleResolver getRoleResolver() {
        if (roleResolver == null) {
            roleResolver = MetadataRoleResolver.fromConfiguration(DataManager.getInstance().getConfiguration());
        }
        return roleResolver;
    }

    private DescriptionResolver createDescriptionResolver(Locale locale) {
        MetadataRoleResolver roles = getRoleResolver();
        DescriptionSentenceBuilder sentenceBuilder =
                new DescriptionSentenceBuilder(roles, new DateNormalizer(roles), DescriptionSentenceBuilder.bundleTranslator(), this::getSiteName);
        return new DescriptionResolver(roles, sentenceBuilder, this::getSiteDescription, ViewerResourceBundle::getDefaultLocale);
    }

    private static RequestInfo readRequestInfo() {
        FacesContext context = FacesContext.getCurrentInstance();
        Locale locale = IPolyglott.getCurrentLocale();
        if (context == null) {
            return new RequestInfo(null, HttpServletResponse.SC_OK, false, locale);
        }
        String viewId = context.getViewRoot() == null ? null : context.getViewRoot().getViewId();
        ExternalContext externalContext = context.getExternalContext();
        int status = externalContext.getResponse() instanceof HttpServletResponse response ? response.getStatus() : HttpServletResponse.SC_OK;
        boolean errorAttributeSet = externalContext.getRequest() instanceof HttpServletRequest request
                && request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) != null;
        return new RequestInfo(viewId, status, errorAttributeSet, locale);
    }
}
