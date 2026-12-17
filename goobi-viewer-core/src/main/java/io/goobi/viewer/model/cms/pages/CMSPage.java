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
package io.goobi.viewer.model.cms.pages;

import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.collections4.ListUtils;
import org.apache.commons.collections4.comparators.NullComparator;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.persistence.annotations.CascadeOnDelete;
import org.eclipse.persistence.annotations.Mutable;
import org.eclipse.persistence.annotations.PrivateOwned;
import org.jdom2.Document;
import org.jdom2.Element;

import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.MultiLanguageMetadataValue.ValuePair;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.PrettyUrlTools;
import io.goobi.viewer.dao.converter.TranslatedTextConverter;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.CmsBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.cms.CMSCategory;
import io.goobi.viewer.model.cms.CMSProperty;
import io.goobi.viewer.model.cms.CMSStaticPage;
import io.goobi.viewer.model.cms.Selectable;
import io.goobi.viewer.model.cms.itemfunctionality.SearchFunctionality;
import io.goobi.viewer.model.cms.pages.content.CMSComponent;
import io.goobi.viewer.model.cms.pages.content.CMSComponentGroup;
import io.goobi.viewer.model.cms.pages.content.CMSComponentScope;
import io.goobi.viewer.model.cms.pages.content.CMSContent;
import io.goobi.viewer.model.cms.pages.content.CMSContentItem;
import io.goobi.viewer.model.cms.pages.content.PersistentCMSComponent;
import io.goobi.viewer.model.cms.pages.content.TranslatableCMSContent;
import io.goobi.viewer.model.cms.pages.content.types.CMSMediaContent;
import io.goobi.viewer.model.cms.pages.content.types.CMSRecordListContent;
import io.goobi.viewer.model.cms.pages.content.types.CMSSearchContent;
import io.goobi.viewer.model.cms.pages.content.types.CMSShortTextContent;
import io.goobi.viewer.model.cms.widgets.CustomSidebarWidget;
import io.goobi.viewer.model.cms.widgets.WidgetDisplayElement;
import io.goobi.viewer.model.cms.widgets.embed.CMSSidebarElement;
import io.goobi.viewer.model.cms.widgets.embed.CMSSidebarElementAutomatic;
import io.goobi.viewer.model.cms.widgets.embed.CMSSidebarElementCustom;
import io.goobi.viewer.model.cms.widgets.embed.CMSSidebarElementDefault;
import io.goobi.viewer.model.maps.GeoMap;
import io.goobi.viewer.model.misc.Harvestable;
import io.goobi.viewer.model.translations.IPolyglott;
import io.goobi.viewer.model.translations.TranslatedText;
import io.goobi.viewer.controller.DateTools;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * Represents a CMS page with configurable content components, metadata, and URL mappings.
 */
@Entity
@Table(name = "cms_pages")
public class CMSPage implements Comparable<CMSPage>, Harvestable, IPolyglott, Serializable {

    private static final long serialVersionUID = -3601192218326197746L;

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(CMSPage.class);

    /** Constant <code>GLOBAL_LANGUAGE="global"</code>. */
    public static final String GLOBAL_LANGUAGE = "global";
    /** Constant <code>CLASSIFICATION_OVERVIEWPAGE="overviewpage"</code>. */
    public static final String CLASSIFICATION_OVERVIEWPAGE = "overviewpage";
    public static final String TOPBAR_SLIDER_ID = "topbar_slider";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "cms_page_id")
    private Long id;

    @Column(name = "date_created", nullable = false)
    private LocalDateTime dateCreated;

    @Column(name = "date_updated")
    private LocalDateTime dateUpdated;

    @Column(name = "publication_status")
    @Enumerated(EnumType.STRING)
    private PublicationStatus publicationStatus = PublicationStatus.PRIVATE;

    @Column(name = "page_sorting", nullable = true)
    private Long pageSorting = null;

    @Column(name = "use_default_sidebar", nullable = false)
    private boolean useDefaultSidebar = false;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "owner_page_id")
    @PrivateOwned
    private List<CMSProperty> properties = new ArrayList<>();

    @Column(name = "persistent_url", nullable = true)
    private String persistentUrl;

    @Column(name = "related_pi", nullable = true)
    private String relatedPI;

    @Column(name = "use_as_default_record_view", nullable = false, columnDefinition = "boolean default false")
    private boolean useAsDefaultRecordView = false;

    @Column(name = "subtheme", nullable = true)
    private String subTheme = "";

    @OneToMany(mappedBy = "ownerPage", fetch = FetchType.EAGER, cascade = { CascadeType.ALL })
    @OrderBy("order")
    @PrivateOwned
    private List<CMSSidebarElement> sidebarElements = new ArrayList<>();

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "cms_page_cms_categories", joinColumns = @JoinColumn(name = "page_id"), inverseJoinColumns = @JoinColumn(name = "category_id"))
    private List<CMSCategory> categories = new ArrayList<>();

    @Column(name = "title", nullable = false, columnDefinition = "TEXT")
    @Convert(converter = TranslatedTextConverter.class)
    @Mutable
    private TranslatedText title = new TranslatedText();

    @Column(name = "menu_title", nullable = true, columnDefinition = "TEXT")
    @Convert(converter = TranslatedTextConverter.class)
    @Mutable
    private TranslatedText menuTitle = new TranslatedText();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, mappedBy = "owningPage")
    @PrivateOwned
    @CascadeOnDelete
    private List<PersistentCMSComponent> persistentComponents = new ArrayList<>();

    /**
     * A {@link CMSPageTemplate} used to create this page. Must be null if the page hasn't been created using a template. Used to apply user
     * privileges for templates to pages derived from that template as well as determining if a page may be edited by a user
     */
    @Column(name = "page_template_id")
    private Long templateId = null;
    @Transient
    private CMSPageTemplate template = null;

    /**
     * The id of the parent page. This is usually the id (as String) of the parent cms page, or NULL if the parent page is the start page The system
     * could be extended to set any page type name as parent page (so this page is a breadcrumb-child of e.g. "image view")
     */
    @Column(name = "parent_page")
    private String parentPageId = null;

    /**
     * A html class name to be applied to the DOM element containing the page html.
     */
    @Column(name = "wrapper_element_class")
    private String wrapperElementClass = "";

    /** If true, text contents of this page are exported for indexing. */
    @Column(name = "searchable", nullable = false, columnDefinition = "boolean default false")
    private boolean searchable;

    @Transient
    private String sidebarElementString = null;

    @Transient
    private List<Selectable<CMSCategory>> selectableCategories = null;

    @Transient
    private Locale selectedLocale = IPolyglott.getCurrentLocale();

    @Transient
    private List<CMSComponent> cmsComponents = new ArrayList<>();

    @Transient
    private boolean cmsComponentsInitialized = false;

    @Transient
    private int listPage = 1;

    @Transient
    private final Object cmsComponentsLock = new Object();

    /**
     * Creates a new CMSPage instance.
     */
    public CMSPage() {
        this.dateCreated = DateTools.now();
    }

    /**
     * creates a deep copy of the original CMSPage. Only copies persisted properties and performs initialization for them
     *
     * @param original source page to copy from
     */
    public CMSPage(CMSPage original) {
        if (original.id != null) {
            this.id = original.id;
        }

        this.title = new TranslatedText(original.title);
        this.menuTitle = new TranslatedText(original.menuTitle);
        this.dateCreated = original.dateCreated;
        this.dateUpdated = original.dateUpdated;
        this.publicationStatus = original.publicationStatus;
        this.templateId = original.templateId;
        this.template = original.template;
        if (original.pageSorting != null) {
            this.pageSorting = original.pageSorting;
        }
        this.useDefaultSidebar = original.useDefaultSidebar;
        this.persistentUrl = original.persistentUrl;
        this.relatedPI = original.relatedPI;
        this.subTheme = original.subTheme;
        this.categories = new ArrayList<>(original.categories);
        this.parentPageId = original.parentPageId;
        this.wrapperElementClass = original.wrapperElementClass;
        this.useAsDefaultRecordView = original.useAsDefaultRecordView;
        this.searchable = original.searchable;

        if (original.properties != null) {
            this.properties = new ArrayList<>(original.properties.size());
            for (CMSProperty property : original.properties) {
                CMSProperty copy = new CMSProperty(property);
                this.properties.add(copy);
            }
        }

        if (original.sidebarElements != null) {
            this.sidebarElements = new ArrayList<>(original.sidebarElements.size());
            for (CMSSidebarElement sidebarElement : original.sidebarElements) {
                CMSSidebarElement copy = CMSSidebarElement.copy(sidebarElement, this);
                copy.setOwnerPage(this);
                this.sidebarElements.add(copy);
            }
        }

        for (PersistentCMSComponent component : original.persistentComponents) {
            PersistentCMSComponent copy = new PersistentCMSComponent(component);
            copy.setOwningPage(this);
            this.persistentComponents.add(copy);
        }

    }

    /**
     * creates a CMSPage from a {@link CMSPageTemplate}. Only copies persisted properties and performs initialization for them
     *
     * @param original template to derive the new page from
     */
    public CMSPage(CMSPageTemplate original) {

        this.dateCreated = DateTools.now();
        this.useDefaultSidebar = original.isUseDefaultSidebar();
        this.subTheme = original.getSubTheme();
        this.categories = new ArrayList<>(original.getCategories());
        this.wrapperElementClass = original.getWrapperElementClass();
        this.templateId = original.getId();
        this.template = original;

        if (original.getSidebarElements() != null) {
            this.sidebarElements = new ArrayList<>(original.getSidebarElements().size());
            for (CMSSidebarElement sidebarElement : original.getSidebarElements()) {
                CMSSidebarElement copy = CMSSidebarElement.copy(sidebarElement, this);
                copy.setOwnerPage(this);
                copy.setOwnerTemplate(null);
                this.sidebarElements.add(copy);
            }
        }

        for (PersistentCMSComponent component : original.getPersistentComponents()) {
            PersistentCMSComponent copy = new PersistentCMSComponent(component);
            copy.setOwningPage(this);
            copy.setOwningTemplate(null);
            this.persistentComponents.add(copy);
        }
    }

    public void initialiseCMSComponents(CMSTemplateManager templateManager) {
        synchronized (this.cmsComponentsLock) {
            this.cmsComponents = new ArrayList<>();
            for (PersistentCMSComponent component : this.persistentComponents) {
                CMSComponent comp = templateManager
                        .getComponent(component.getTemplateFilename())
                        .map(c -> new CMSComponent(c, Optional.of(component)))
                        .orElse(null);
                if (comp != null) {
                    this.cmsComponents.add(comp);
                } else {
                    logger.warn("No component template found for '{}' on CMS page {}", component.getTemplateFilename(), this.id);
                }
            }
            this.cmsComponentsInitialized = true;
        }
        sortComponents();
    }

    private void sortComponents() {
        synchronized (this.cmsComponentsLock) {
            Collections.sort(this.cmsComponents);
            for (int i = 0; i < this.cmsComponents.size(); i++) {
                this.cmsComponents.get(i).setOrder(i + 1);
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + ((id == null) ? 0 : id.hashCode());
        return result;
    }

    /** {@inheritDoc} */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        CMSPage other = (CMSPage) obj;
        if (id == null) {
            if (other.id != null) {
                return false;
            }
        } else if (!id.equals(other.id)) {
            return false;
        }
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public int compareTo(CMSPage o) {
        if (o == null || o.getId() == null) {
            return -1;
        }
        if (id == null) {
            return 1;
        }

        return id.compareTo(o.getId());
    }

    /**
     * addSidebarElement.
     *
     * @param element sidebar element to append to the list
     */
    public void addSidebarElement(CMSSidebarElement element) {
        if (element != null) {
            sidebarElements.add(element);
        }
    }

    /**
     * Getter for the field <code>id</code>.
     *
     * @return the database primary key of this page
     */
    public Long getId() {
        return id;
    }

    /**
     * Setter for the field <code>id</code>.
     *
     * @param id the database primary key to set
     */
    public void setId(Long id) {
        this.id = id;
    }

    /**
     * Getter for the field <code>dateCreated</code>.
     *
     * @return the date and time when this page was created
     */
    public LocalDateTime getDateCreated() {
        return dateCreated;
    }

    /**
     * Setter for the field <code>dateCreated</code>.
     *
     * @param dateCreated the date and time when this page was created
     */
    public void setDateCreated(LocalDateTime dateCreated) {
        this.dateCreated = dateCreated;
    }

    /** {@inheritDoc} */
    @Override
    public LocalDateTime getDateUpdated() {
        return dateUpdated;
    }

    /**
     * Setter for the field <code>dateUpdated</code>.
     *
     * @param dateUpdated the date and time when this page was last updated
     */
    public void setDateUpdated(LocalDateTime dateUpdated) {
        this.dateUpdated = dateUpdated;
    }

    /**
     * isPublished.
     *
     * @return true if the publication status is PUBLISHED, false otherwise
     */
    public boolean isPublished() {
        return PublicationStatus.PUBLISHED.equals(this.publicationStatus);
    }

    /**
     * Setter for the field <code>published</code>.
     *
     * @param published true sets the publication status to PUBLISHED, false sets it to PRIVATE
     */
    public void setPublished(boolean published) {
        this.publicationStatus = published ? PublicationStatus.PUBLISHED : PublicationStatus.PRIVATE;
    }

    /**
     * isUseDefaultSidebar.
     *
     * @return true if this page uses the default sidebar instead of a custom one, false otherwise
     */
    public boolean isUseDefaultSidebar() {
        return useDefaultSidebar;
    }

    /**
     * Setter for the field <code>useDefaultSidebar</code>.
     *
     * @param useDefaultSidebar true if this page should use the default sidebar instead of a custom one
     */
    public void setUseDefaultSidebar(boolean useDefaultSidebar) {
        this.useDefaultSidebar = useDefaultSidebar;
    }

    /**
     * Getter for the field <code>sidebarElements</code>.
     *
     * @return the list of sidebar elements configured for this page
     */
    public List<CMSSidebarElement> getSidebarElements() {
        return sidebarElements;
    }

    /**
     * Setter for the field <code>sidebarElements</code>.
     *
     * @param sidebarElements the list of sidebar widget elements to assign to this page
     */
    public void setSidebarElements(List<CMSSidebarElement> sidebarElements) {
        this.sidebarElements = sidebarElements;

    }

    public void addToSidebar(List<WidgetDisplayElement> widgets) {
        for (WidgetDisplayElement displayWidget : widgets) {
            CMSSidebarElement element = null;
            switch (displayWidget.getGenerationType()) {
                case DEFAULT:
                    element = new CMSSidebarElementDefault(displayWidget.getContentType(), this);
                    break;
                case AUTOMATIC:
                    try {
                        GeoMap map = DataManager.getInstance().getDao().getGeoMap(displayWidget.getId());
                        element = new CMSSidebarElementAutomatic(map, this);
                    } catch (DAOException e) {
                        logger.error("Unable to add widget: Cannot load geomap id={}", displayWidget.getId());
                    }
                    break;
                case CUSTOM:
                    try {
                        CustomSidebarWidget widget = DataManager.getInstance().getDao().getCustomWidget(displayWidget.getId());
                        element = new CMSSidebarElementCustom(widget, this);
                    } catch (DAOException e) {
                        logger.error("Unable to add widget: Cannot load geomap id={}", displayWidget.getId());
                    }
                    break;
                default:
                    break;
            }
            if (element != null) {
                this.sidebarElements.add(element);
            }
        }
    }

    public void moveUpSidebarElement(CMSSidebarElement element) {
        int currentIndex = this.sidebarElements.indexOf(element);
        if (currentIndex > 0) {
            int newIndex = currentIndex - 1;
            this.sidebarElements.remove(currentIndex);
            this.sidebarElements.add(newIndex, element);
        }
    }

    public void moveDownSidebarElement(CMSSidebarElement element) {
        int currentIndex = this.sidebarElements.indexOf(element);
        if (currentIndex > -1 && currentIndex < this.sidebarElements.size() - 1) {
            int newIndex = currentIndex + 1;
            this.sidebarElements.remove(currentIndex);
            this.sidebarElements.add(newIndex, element);
        }
    }

    public void removeSidebarElement(CMSSidebarElement element) {
        this.sidebarElements.remove(element);
    }

    public boolean containsSidebarElement(WidgetDisplayElement widget) {
        switch (widget.getGenerationType()) {
            case DEFAULT:
                return this.sidebarElements.stream().anyMatch(ele -> ele.getContentType().equals(widget.getContentType()));
            case AUTOMATIC:
                return this.sidebarElements.stream()
                        .anyMatch(ele -> ele.getContentType().equals(widget.getContentType())
                                && Objects.equals(((CMSSidebarElementAutomatic) ele).getMap().getId(), widget.getId()));
            case CUSTOM:
                return this.sidebarElements.stream()
                        .anyMatch(ele -> ele.getContentType().equals(widget.getContentType())
                                && Objects.equals(((CMSSidebarElementCustom) ele).getWidget().getId(), widget.getId()));
            default:
                return false;
        }

    }

    /**
     * Getter for the field <code>categories</code>.
     *
     * @return the list of categories assigned to this page
     */
    public List<CMSCategory> getCategories() {
        return categories;
    }

    /**
     * Setter for the field <code>categories</code>.
     *
     * @param categories list of categories to assign to this page
     */
    public void setCategories(List<CMSCategory> categories) {
        this.categories = categories;
    }

    /**
     * addCategory.
     *
     * @param category category to add if not already present
     */
    public void addCategory(CMSCategory category) {
        if (category != null && !categories.contains(category)) {
            categories.add(category);
        }
    }

    /**
     * removeCategory.
     *
     * @param category category to remove from this page
     */
    public void removeCategory(CMSCategory category) {
        categories.remove(category);
    }

    /**
     * Getter for the field <code>sidebarElementString</code>.
     *
     * @return the serialized sidebar element configuration string
     */
    public String getSidebarElementString() {
        return sidebarElementString;
    }

    /**
     * Setter for the field <code>sidebarElementString</code>.
     *
     * @param sidebarElementString serialized sidebar element configuration string
     */
    public void setSidebarElementString(String sidebarElementString) {
        logger.trace("setSidebarElementString: {}", sidebarElementString);
        this.sidebarElementString = sidebarElementString;
    }

    /**
     * getTitle.
     *
     * @return the CMS page title in the default language
     * @should persist page
     */
    public String getTitle() {
        return this.title.getTextOrDefault();
    }

    /**
     * getTitle.
     *
     * @param locale locale of the desired title translation
     * @return the CMS page title in the given locale
     */
    public String getTitle(Locale locale) {
        return this.title.getText(locale);
    }

    public IMetadataValue getTitleTranslations() {
        return this.title;
    }

    /**
     * getMenuTitle.
     *
     * @return the CMS page menu title in the default language
     */
    public String getMenuTitle() {
        return this.menuTitle.getTextOrDefault();
    }

    /**
     * getMenuTitle.
     *
     * @param locale locale of the desired menu title translation
     * @return the CMS page menu title in the given locale
     */
    public String getMenuTitle(Locale locale) {
        return this.menuTitle.getText(locale);
    }

    /**
     * getMenuTitleOrTitle.
     *
     * @return the CMS page menu title in the default language, falling back to the title if the menu title is empty
     */
    public String getMenuTitleOrTitle() {
        if (this.menuTitle.isEmpty()) {
            return this.title.getTextOrDefault();
        }
        return this.menuTitle.getTextOrDefault();
    }

    /**
     * getMenuTitleOrTitle.
     *
     * @param locale locale of the desired translation
     * @return the CMS page menu title in the given locale, falling back to the title if not available
     */
    public String getMenuTitleOrTitle(Locale locale) {
        return this.menuTitle.getValue(locale).orElse(this.title.getText(locale));
    }

    public TranslatedText getMenuTitleTranslations() {
        return this.menuTitle;
    }

    /**
     * Getter for the field <code>pageSorting</code>.
     *
     * @return the numeric sort position used for page ordering, or null if not set
     */
    public Long getPageSorting() {
        return pageSorting;
    }

    public Long getPageSortingOrElse(long defaultOrder) {
        return Optional.ofNullable(this.getPageSorting()).orElse(defaultOrder);
    }

    /**
     * Setter for the field <code>pageSorting</code>.
     *
     * @param pageSorting numeric sort position for page ordering
     */
    public void setPageSorting(Long pageSorting) {
        this.pageSorting = pageSorting;
    }

    /**
     * Getter for the field <code>subTheme</code>.
     *
     * @return the sub-theme discriminator value for this page, or an empty string if none is set
     */
    public String getSubTheme() {
        return subTheme;
    }

    /**
     * Setter for the field <code>subTheme</code>.
     *
     * @param subTheme sub-theme discriminator value for this page
     */
    public void setSubTheme(String subTheme) {
        this.subTheme = subTheme == null ? "" : subTheme;
    }

    /**
     * getPageUrl.
     *
     * @return the pretty url to this page (using alternative url if set)
     */
    public String getPageUrl() {
        // Static variant: looking up the session scoped CmsBean would create a session outside of JSF
        return CmsBean.getPageUrl(this, true);
    }

    /**
     * Like getPageUrl() but does not require CmsBean (which is unavailable in different threads).
     *
     * @return URL to this page
     */
    public String getUrl() {
        return new StringBuilder(BeanUtils.getServletPathWithHostAsUrlFromJsfContext()).append("/").append(getRelativeUrlPath(true)).toString();
    }

    /**
     * Gets the pagination number for this page's main list if it contains one.
     *
     * @return a int.
     */
    public int getListPage() {
        return this.listPage;
    }

    /**
     * Sets the pagination number for this page's main list if it contains one.
     *
     * @param listPage current pagination page number of the main list
     */
    public void setListPage(int listPage) {
        this.listPage = listPage;
    }

    /**
     * Getter for the field <code>persistentUrl</code>.
     *
     * @return the custom URL path for this page, without leading or trailing slashes
     */
    public String getPersistentUrl() {
        return persistentUrl;
    }

    /**
     * Setter for the field <code>persistentUrl</code>.
     *
     * @param persistentUrl the custom URL path for this page; leading and trailing slashes are stripped
     */
    public void setPersistentUrl(final String persistentUrl) {
        // TODO null check
        String temp = Strings.CS.removeStart(persistentUrl, "/");
        temp = Strings.CS.removeEnd(temp, "/");
        this.persistentUrl = temp.trim();
    }

    public static class PageComparator implements Comparator<CMSPage> {
        //null values are high
        private final NullComparator<Long> nullComparator = new NullComparator<>(true);

        @Override
        public int compare(CMSPage page1, CMSPage page2) {
            int value = nullComparator.compare(page1.getPageSorting(), page2.getPageSorting());
            if (value == 0) {
                value = nullComparator.compare(page1.getId(), page2.getId());
            }
            return value;
        }

    }

    /**
     * getRelativeUrlPath.
     *
     * @return the relative URL path for this CMS page, using static or persistent URL if available
     */
    public String getRelativeUrlPath() {
        return getRelativeUrlPath(true);
    }

    /**
     * getRelativeUrlPath.
     *
     * @param pretty if true, use static or persistent URL when available
     * @return the relative URL path for this CMS page, optionally using the pretty URL
     */
    public String getRelativeUrlPath(boolean pretty) {

        if (pretty) {
            try {
                Optional<CMSStaticPage> staticPage = DataManager.getInstance().getDao().getStaticPageForCMSPage(this).stream().findFirst();
                if (staticPage.isPresent()) {
                    return staticPage.get().getPageName() + "/";
                }
            } catch (DAOException e) {
                logger.error(e.toString(), e);
            }
            if (StringUtils.isNotBlank(getPersistentUrl())) {
                return getPersistentUrl() + "/";
            }
            if (StringUtils.isNotBlank(getRelatedPI())) {
                return "page/" + getRelatedPI() + "/" + getId() + "/";
            }
        }
        return "cms/" + getId() + "/";
    }

    /**
     * isHasSidebarElements.
     *
     * @return true if this page uses the default sidebar or has at least one custom sidebar element, false otherwise
     */
    public boolean isHasSidebarElements() {
        if (!isUseDefaultSidebar()) {
            return getSidebarElements() != null && !getSidebarElements().isEmpty();
        }
        return true;
    }

    /**
     * Setter for the field <code>parentPageId</code>.
     *
     * @param parentPageId the string ID of the parent CMS page, or null if this page has no parent
     */
    public void setParentPageId(String parentPageId) {
        this.parentPageId = parentPageId;
    }

    /**
     * Getter for the field <code>parentPageId</code>.
     *
     * @return the string ID of the parent CMS page, or null if this page has no parent
     */
    public String getParentPageId() {
        return parentPageId;
    }

    /**
     * isMayContainUrlParameters.
     *
     * @return true if this page contains paged components that require URL parameters, false otherwise
     */
    public boolean isMayContainUrlParameters() {
        return isContainsPagedComponents();
    }

    public boolean isContainsPagedComponents() {
        return this.persistentComponents.stream().anyMatch(PersistentCMSComponent::isPaged);
    }

    /**
     * Getter for the field <code>relatedPI</code>.
     *
     * @return the persistent identifier of the record associated with this CMS page, or null if none is set
     */
    public String getRelatedPI() {
        return relatedPI;
    }

    /**
     * Setter for the field <code>relatedPI</code>.
     *
     * @param relatedPI the persistent identifier of the record associated with this CMS page
     */
    public void setRelatedPI(String relatedPI) {
        this.relatedPI = relatedPI;
    }

    
    public boolean isUseAsDefaultRecordView() {
        logger.trace("isUseAsDefaultRecordView: {}", useAsDefaultRecordView);
        return useAsDefaultRecordView;
    }

    
    public void setUseAsDefaultRecordView(boolean useAsDefaultRecordView) {
        this.useAsDefaultRecordView = useAsDefaultRecordView;
    }

    /**
     * Returns the property with the given key or else creates a new one with that key and returns it.
     *
     * @param key property key to look up or create
     * @return the property with the given key or else creates a new one with that key and returns it
     * @throws java.lang.ClassCastException if the returned property has the wrong generic type.
     */
    public CMSProperty getProperty(String key) throws ClassCastException {
        return this.properties.stream().filter(prop -> key.equalsIgnoreCase(prop.getKey())).findFirst().orElseGet(() -> {
            CMSProperty prop = new CMSProperty(key);
            this.properties.add(prop);
            return prop;
        });
    }

    /** {@inheritDoc} */
    @Override
    public String toString() {
        String t = this.getTitle();
        if (StringUtils.isBlank(t)) {
            return "ID: " + this.getId() + " (no title)";

        }
        return t;
    }

    /**
     * Getter for the field <code>wrapperElementClass</code>.
     *
     * @return the {@link #wrapperElementClass}
     */
    public String getWrapperElementClass() {
        return wrapperElementClass;
    }

    /**
     * Setter for the field <code>wrapperElementClass</code>.
     *
     * @param wrapperElementClass the {@link #wrapperElementClass} to set
     */
    public void setWrapperElementClass(String wrapperElementClass) {
        this.wrapperElementClass = wrapperElementClass;
    }

    
    public boolean isSearchable() {
        return searchable;
    }

    
    public void setSearchable(boolean searchable) {
        this.searchable = searchable;
    }

    /**
     * Returns the access condition configured for this CMS page.
     *
     * @return the access condition property value, or null if no access condition is configured
     */
    public String getAccessCondition() {
        for (CMSProperty property : properties) {
            if (CMSProperty.KEY_ACCESS_CONDITION.equals(property.getKey())) {
                // logger.trace("CMS access condition found: {}", property.getValue()); //NOSONAR Debug
                return property.getValue();
            }
        }

        return null;
    }

    
    public void setAccessCondition(String accessCondition) {
        logger.trace("setAccessCondition: {}", accessCondition);
        for (CMSProperty property : properties) {
            if (CMSProperty.KEY_ACCESS_CONDITION.equals(property.getKey())) {
                property.setValue(accessCondition);
                return;
            }
        }

        if (StringUtils.isNotBlank(accessCondition)) {
            properties.add(new CMSProperty(CMSProperty.KEY_ACCESS_CONDITION, accessCondition));
        }
    }

    /**
     * Deletes exported HTML/TEXT fragments from a related record's data folder. Should be called when deleting this CMS page.
     *
     * @return Number of deleted files
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public int deleteExportedTextFiles() throws ViewerConfigurationException {
        if (StringUtils.isEmpty(relatedPI)) {
            logger.trace("No related PI - nothing to delete");
            return 0;
        }

        if (DataManager.getInstance().getConfiguration().getCmsTextFolder() == null) {
            throw new ViewerConfigurationException("cmsTextFolder is not configured");
        }

        int count = 0;
        try {
            Set<Path> filesToDelete = new HashSet<>();
            Path cmsTextFolder = DataFileTools.getDataFolder(relatedPI, DataManager.getInstance().getConfiguration().getCmsTextFolder());
            logger.trace("CMS text folder path: {}", cmsTextFolder.toAbsolutePath());
            if (!Files.isDirectory(cmsTextFolder)) {
                logger.trace("CMS text folder not found - nothing to delete");
                return 0;
            }
            List<Path> cmsPageFiles = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(cmsTextFolder, id + "-*.*")) {
                for (Path file : stream) {
                    if (Files.isRegularFile(file)) {
                        cmsPageFiles.add(file);
                    }
                }
            } catch (IOException e) {
                logger.error(e.getMessage(), e);
            }

            for (PersistentCMSComponent component : persistentComponents) {
                for (CMSContent content : component.getContentItems()) {
                    if (content instanceof CMSShortTextContent || content instanceof CMSMediaContent) {
                        String baseFileName = id + "-" + content.getItemId() + ".";
                        for (Path file : cmsPageFiles) {
                            if (file.getFileName().toString().startsWith(baseFileName)) {
                                filesToDelete.add(file);
                            }
                        }
                    }
                }
            }

            if (!filesToDelete.isEmpty()) {
                for (Path file : filesToDelete) {
                    try {
                        Files.delete(file);
                        count++;
                        logger.info("CMS text file deleted: {}", file.getFileName());
                    } catch (IOException e) {
                        logger.error(e.getMessage());
                    }
                }
            }

            // Delete folder if empty
            try {
                if (FileTools.isFolderEmpty(cmsTextFolder)) {
                    Files.delete(cmsTextFolder);
                    logger.info("Empty CMS text folder deleted: {}", cmsTextFolder.toAbsolutePath());
                }
            } catch (IOException e) {
                logger.error(e.getMessage());
            }
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error(e.getMessage(), e);
        }

        return count;
    }

    /**
     * Exports text/html fragments from this page's content items for indexing.
     *
     * @param outputFolderPath destination directory for exported text fragments
     * @param namingScheme filename pattern used when writing exported files
     * @return a list of exported text fragment files written to the output folder
     * @throws java.io.IOException if any.
     */
    public List<File> exportTexts(String outputFolderPath, String namingScheme) throws IOException {

        List<CMSContent> contents = this.persistentComponents.stream()
                .flatMap(p -> p.getContentItems().stream())
                .toList();

        List<File> ret = new ArrayList<>();
        for (CMSContent cmsContent : contents) {
            try {
                ret.addAll(cmsContent.exportHtmlFragment(outputFolderPath, namingScheme));
            } catch (IOException | ViewerConfigurationException e) {
                logger.error("Error writing html file for cms content {}", cmsContent.getId());
            }
        }
        return ret;
    }

    /**
     * Exports relevant page contents as JDOM2 document for indexing.
     * 
     * @return {@link Document}
     * @should create XML document with localized titles, categories, and text components
     */
    public Document exportAsXml() {
        Document doc = new Document();
        doc.setRootElement(new Element("cmsPage").setAttribute("id", "CMS" + getId()));
        for (Locale locale : getLocales()) {
            String t = this.title.getValue(locale).orElse("");
            if (StringUtils.isNotEmpty(t)) {
                doc.getRootElement().addContent(new Element("title").setText(t).setAttribute("lang", locale.getLanguage()));
            }
        }
        // doc.getRootElement().addContent(new Element("title").setText(getTitle()));

        // Categories
        Element eleCategories = new Element("categories");
        doc.getRootElement().addContent(eleCategories);
        for (CMSCategory cat : getCategories()) {
            eleCategories.addContent(new Element("category").setText(cat.getName()));
        }

        // Texts from content items — read directly from the persisted JPA entities so that
        // exportAsXml() works even before initialiseCMSComponents() has been called.
        List<TranslatedText> texts = this.persistentComponents.stream()
                .flatMap(c -> c.getTranslatableContentItems().stream())
                .map(TranslatableCMSContent::getText)
                .toList();

        for (TranslatedText text : texts) {
            for (ValuePair pair : text.getValues()) {
                if (StringUtils.isNotBlank(pair.getValue())) {
                    doc.getRootElement().addContent(new Element("text").setText(pair.getValue()).setAttribute("lang", pair.getLanguage()));
                }
            }
        }

        return doc;
    }

    /**
     * Retrieve all categories fresh from the DAO and write them to this depending on the state of the selectableCategories list. Saving the
     * categories from selectableCategories directly leads to ConcurrentModificationexception when persisting page
     */
    public void writeSelectableCategories() {
        if (selectableCategories == null) {
            return;
        }

        try {
            List<CMSCategory> allCats = DataManager.getInstance().getDao().getAllCategories();
            List<CMSCategory> tempCats = new ArrayList<>();
            for (CMSCategory cat : allCats) {
                if (this.categories.contains(cat) && selectableCategories.stream().noneMatch(s -> s.getValue().equals(cat))) {
                    tempCats.add(cat);
                } else if (selectableCategories.stream().anyMatch(s -> s.getValue().equals(cat) && s.isSelected())) {
                    tempCats.add(cat);
                }
            }
            this.categories = tempCats;
        } catch (DAOException e) {
            logger.error(e.toString(), e);
        }
    }

    /**
     * Getter for the field <code>selectableCategories</code>.
     *
     * @return the list of all allowed categories wrapped as selectable items, with selection state reflecting current page categories
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<Selectable<CMSCategory>> getSelectableCategories() throws DAOException {
        if (selectableCategories == null) {
            List<CMSCategory> allowedCategories = BeanUtils.getCmsBean().getAllowedCategories(BeanUtils.getUserBean().getUser());
            selectableCategories =
                    allowedCategories.stream().map(cat -> new Selectable<>(cat, this.categories.contains(cat))).collect(Collectors.toList());
        }
        return selectableCategories;
    }

    public void resetSelectableCategories() {
        this.selectableCategories = null;
    }

    /** {@inheritDoc} */
    @Override
    public String getPi() {
        return getRelatedPI();
    }

    public boolean hasTopbarComponents() {
        return this.getComponents().stream().anyMatch(c -> CMSComponentScope.PAGEHEADER.equals(c.getScope()));
    }

    public List<CMSComponent> getTopbarComponents() {
        return this.getComponents().stream().filter(c -> CMSComponentScope.PAGEHEADER.equals(c.getScope())).collect(Collectors.toList());
    }

    public String getAdminBackendUrl() {
        String prettyId = "adminCmsEditPage";
        return PrettyUrlTools.getAbsolutePageUrl(prettyId, this.getId());
    }

    public List<PersistentCMSComponent> getPersistentComponents() {
        return persistentComponents;
    }

    public boolean isComponentsLoaded() {
        return this.cmsComponentsInitialized;
    }

    public List<CMSComponent> getComponents() {
        // Only warn when persistentComponents exist but cmsComponents is empty — this means
        // initialiseCMSComponents() was never called on a DB-loaded page.  When addComponent()
        // is used directly (e.g. in tests or the admin editor), cmsComponents is already
        // populated without the flag being set, so cmsComponents.isEmpty() == false and the
        // warning is correctly suppressed.
        if (!this.cmsComponentsInitialized && !this.persistentComponents.isEmpty() && this.cmsComponents.isEmpty()) {
            logger.error("CMSComponents not initialized. Call initialiseCMSComponents to do so",
                    new IllegalStateException("Caller stack trace for diagnosis"));
        }
        return this.cmsComponents;
    }

    public CMSComponent getAsCMSComponent(PersistentCMSComponent p) {
        return this.getComponents()
                .stream()
                .filter(c -> c.getPersistentComponent() == p)
                .findAny()
                .orElseThrow(() -> new IllegalArgumentException("Component " + p.getId() + " is not registered in page"));
    }

    public boolean removeComponent(CMSComponent component) {
        boolean success = false;
        synchronized (this.cmsComponentsLock) {
            this.persistentComponents.remove(component.getPersistentComponent());
            success = this.cmsComponents.remove(component);
        }
        if (success) {
            sortComponents();
        }
        return success;
    }

    public PersistentCMSComponent addComponent(String filename, CMSTemplateManager templateManager)
            throws IllegalArgumentException, IllegalStateException {
        return addComponent(templateManager
                .getComponent(filename)
                .orElseThrow(() -> new IllegalArgumentException("No component configured with filename " + filename)));
    }

    PersistentCMSComponent addComponent(CMSComponent template) {
        PersistentCMSComponent persistentComponent = new PersistentCMSComponent(template);
        persistentComponent.setOrder(getHighestComponentOrder() + 1);
        persistentComponent.setOwningPage(this);
        synchronized (this.cmsComponentsLock) {
            this.persistentComponents.add(persistentComponent);
            CMSComponent cmsComponent = new CMSComponent(template, Optional.of(persistentComponent));
            this.cmsComponents.add(cmsComponent);
        }
        this.sortComponents();
        return persistentComponent;
    }

    private int getHighestComponentOrder() {
        return this.persistentComponents.stream()
                .mapToInt(PersistentCMSComponent::getOrder)
                .max()
                .orElse(0);
    }

    @Override
    public boolean isComplete(Locale locale) {
        Locale defaultLocale = IPolyglott.getDefaultLocale();
        return this.title.isComplete(locale, defaultLocale, true)
                && this.menuTitle.isComplete(locale, defaultLocale, false)
                && this.getPersistentComponents()
                        .stream()
                        .flatMap(comp -> comp.getTranslatableContentItems().stream())
                        .allMatch(content -> content.getText().isComplete(locale, defaultLocale, content.isRequired()));
    }

    @Override
    public boolean isValid(Locale locale) {
        return this.title.isValid(locale)
                && this.getPersistentComponents()
                        .stream()
                        .flatMap(comp -> comp.getTranslatableContentItems().stream())
                        .filter(TranslatableCMSContent::isRequired)
                        .allMatch(content -> content.getText().isValid(locale));

    }

    @Override
    public boolean isEmpty(Locale locale) {
        return !isValid(locale);
    }

    @Override
    public Locale getSelectedLocale() {
        return this.title.getSelectedLocale();
    }

    @Override
    public void setSelectedLocale(Locale locale) {
        this.title.setSelectedLocale(locale);
        this.menuTitle.setSelectedLocale(locale);
        this.persistentComponents.forEach(comp -> comp.setSelectedLocale(locale));
    }

    public boolean hasSearchFunctionality() {
        return this.persistentComponents.stream()
                .flatMap(c -> c.getContentItems().stream())
                .anyMatch(c -> c instanceof CMSSearchContent || c instanceof CMSRecordListContent);
    }

    public Optional<SearchFunctionality> getSearch() {
        return this.persistentComponents.stream()
                .flatMap(c -> c.getContentItems().stream())
                .filter(CMSSearchContent.class::isInstance)
                .map(content -> ((CMSSearchContent) content).getSearch())
                .filter(Objects::nonNull)
                .findAny();
    }

    public Optional<CMSPageTemplate> getTemplate() {
        if (this.template == null && this.templateId != null) {
            try {
                this.template = DataManager.getInstance().getDao().getCMSPageTemplate(this.templateId);
            } catch (DAOException e) {
                logger.error("Error loading cms-template with id {}: {}", this.templateId, e.toString());
            }
        }
        return Optional.ofNullable(this.template);
    }

    /**
     * Set the order attribute of the {@link PersistentCMSComponent} belonging to the given {@link CMSComponent} to the given order value. Also, sets
     * the order value of all Components which previously had the given order to the order value of the given component
     * 
     * @param component the CMS component whose order to set
     * @param order the new order value to assign
     */
    public void setComponentOrder(CMSComponent component, int order) {
        PersistentCMSComponent persistentComponent = component.getPersistentComponent();
        // getPersistentComponent() may return null; without it there is no order to set (java:S2259)
        if (persistentComponent == null) {
            return;
        }
        Integer currentOrder = persistentComponent.getOrder();
        this.getComponents()
                .stream()
                .filter(c -> Integer.compare(c.getOrder(), order) == 0)
                .forEach(comp -> comp.setOrder(currentOrder));
        persistentComponent.setOrder(order);
        Collections.sort(this.cmsComponents);
    }

    public void incrementOrder(CMSComponent component) {
        this.setComponentOrder(component, component.getOrder() + 1);
    }

    public void decrementOrder(CMSComponent component) {
        this.setComponentOrder(component, component.getOrder() - 1);
    }

    public boolean isFirstComponent(CMSComponent component) {
        return this.getComponents().stream().filter(CMSComponent::isPageScope).toList().indexOf(component) == 0;
    }

    public boolean isLastComponent(CMSComponent component) {
        return this.getComponents().indexOf(component) == this.cmsComponents.size() - 1;
    }

    public void setTitle(TranslatedText title) {
        this.title = title;
    }

    public void setMenuTitle(TranslatedText menuTitle) {
        this.menuTitle = menuTitle;
    }

    public void addPersistentComponent(PersistentCMSComponent persistentComponent) {
        persistentComponent.setOwningPage(this);
        this.persistentComponents.add(persistentComponent);
    }

    public List<CMSContentItem> getPreviewItems() {
        return this.getComponents()
                .stream()
                .filter(CMSComponent::isPreview)
                .map(CMSComponent::getContentItems)
                .flatMap(List::stream)
                .collect(Collectors.toList());
    }

    public List<CMSContentItem> getPreviewItems(String itemId) {
        return this.getComponents()
                .stream()
                .filter(CMSComponent::isPreview)
                .map(CMSComponent::getContentItems)
                .flatMap(List::stream)
                .filter(item -> Objects.equals(item.getItemId(), itemId))
                .collect(Collectors.toList());
    }

    public CMSContentItem getPreviewItem(String itemId) {
        return getPreviewItems(itemId).stream().findFirst().orElse(null);
    }

    public List<CMSComponent> getPreviewComponents() {
        return this.getComponents()
                .stream()
                .filter(CMSComponent::isPreview)
                .collect(Collectors.toList());
    }

    public List<CMSComponentGroup> getGroupedPageViewComponents() {
        List<CMSComponent> components = getPageViewComponents();
        Map<String, CMSComponentGroup> groups = new LinkedHashMap<>();
        CMSComponentGroup currentGroup = null;
        int componentIndex = 0;
        for (CMSComponent cmsComponent : components) {

            if (cmsComponent.getContentItems().isEmpty()) {
                if (groups.containsKey("")) {
                    currentGroup = groups.get("");
                } else {
                    currentGroup = new CMSComponentGroup("");
                    groups.put("", currentGroup);
                }
                cmsComponent.setOrder(componentIndex);
                currentGroup.addComponent(cmsComponent);
            } else {
                Map<String, List<CMSContentItem>> map = new LinkedHashMap<>();
                for (CMSContentItem item : cmsComponent.getContentItems()) {
                    map.merge(item.getHtmlGroup(), List.of(item), ListUtils::union);
                }

                for (Entry<String, List<CMSContentItem>> entry : map.entrySet()) {
                    if (!groups.containsKey(entry.getKey())) {
                        currentGroup = new CMSComponentGroup(entry.getKey());
                        groups.put(entry.getKey(), currentGroup);
                    } else {
                        currentGroup = groups.get(entry.getKey());
                    }
                    cmsComponent.setOrder(componentIndex);
                    CMSComponent groupComponent = new CMSComponent(cmsComponent, entry.getValue());
                    currentGroup.addComponent(groupComponent);
                    componentIndex++;
                }
            }
            componentIndex++;
        }
        return new ArrayList<>(groups.values());
    }

    public List<CMSComponent> getPageViewComponents() {
        return this.getComponents()
                .stream()
                .filter(c -> CMSComponentScope.PAGEVIEW.equals(c.getScope()))
                .collect(Collectors.toList());
    }

    public boolean isLockComponents() {
        return this.getTemplate().map(CMSPageTemplate::isLockComponents).orElse(false);
    }

    public boolean isLegacyPage() {
        return getTemplate().map(CMSPageTemplate::isLegacyTemplate).orElse(false);
    }

    public Long getTemplateId() {
        return templateId;
    }

    public void setTemplateId(Long templateId) {
        this.templateId = templateId;
    }
}