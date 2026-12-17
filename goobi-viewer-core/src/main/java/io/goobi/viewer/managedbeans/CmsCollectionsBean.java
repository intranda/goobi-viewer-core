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

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.model.SelectItem;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.PrettyUrlTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.cms.collections.CMSCollection;
import io.goobi.viewer.model.cms.collections.CMSCollectionTranslation;
import io.goobi.viewer.model.cms.collections.CMSCollectionTreeTab;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.translations.admin.MessageEntry;
import io.goobi.viewer.model.translations.admin.MessageEntry.TranslationStatus;
import io.goobi.viewer.model.translations.admin.TranslationGroup;
import io.goobi.viewer.model.translations.admin.TranslationGroupItem;
import io.goobi.viewer.model.viewer.collections.CollectionView;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Bean handling CMS settings for collections.
 *
 * @author Florian Alpers
 */
@Named
@SessionScoped
public class CmsCollectionsBean implements Serializable {

    public enum CMSCollectionImageMode {
        NONE,
        IMAGE,
        PI;
    }

    private static final long serialVersionUID = -2862611194397865986L;

    private static final Logger logger = LogManager.getLogger(CmsCollectionsBean.class);

    @Inject
    private CollectionBrowseBean browseBean;
    @Inject
    private DynamicCollectionsBean dynamicCollectionsBean;

    private CMSCollection currentCollection;
    private CMSCollection originalCollection; //collection from database, without any edits after last save
    private String solrField = SolrConstants.DC;
    private String solrFieldValue;
    /** Collection name path parameter of the collection edit pretty-URL, injected before the view id is resolved. */
    private String editCollectionName;
    private List<CMSCollection> collections;
    private boolean piValid = true;
    private CMSCollectionImageMode imageMode = CMSCollectionImageMode.NONE;
    /** Current tab language. */
    private CMSCollectionTreeTab currentTab = new CMSCollectionTreeTab(solrField);

    /**
     * Creates a new CmsCollectionsBean instance.
     */
    public CmsCollectionsBean() {
        try {
            updateCollections();
        } catch (DAOException e) {
            logger.error("Error initializing collections");
            collections = Collections.emptyList();
        }
    }

    /**
     * @return true if the if translations for the values of <code>solrField</code> are not or only partially translated; false if they are fully
     *         translated
     * @should return false if solrField not among configured translation groups
     * @should return true if solrField values not or partially translated
     */
    public boolean isDisplayTranslationWidget() {
        logger.trace("isDisplayTranslationWidget: {}", solrField);
        if (StringUtils.isEmpty(solrField)) {
            return false;
        }

        List<TranslationGroup> groups = AdminBean.getTranslationGroupsForSolrFieldStatic(solrField);
        for (TranslationGroup group : groups) {
            if (group.getItems().isEmpty()) {
                continue;
            }
            for (TranslationGroupItem item : group.getItems()) {
                if (!item.getKey().equals(solrField)) {
                    continue;
                }
                try {
                    return !TranslationStatus.FULL.equals(item.getTranslationStatus());
                } catch (PresentationException | IndexUnreachableException e) {
                    logger.error(e.getMessage(), e);
                }
            }
        }

        return false;
    }

    /**
     *
     * @return true if the if translations for the values of <code>solrField</code> and <code>solrFieldValue</code> are not or only partially
     *         translated; false if they are fully translated
     * @should return false if solrField not among configured translation groups
     * @should return true if solrFieldValue not or partially translated
     */
    public boolean isDisplayTranslationWidgetEdit() {
        logger.trace("isDisplayTranslationWidgetEdit: {}:{}", solrField, solrFieldValue);
        if (StringUtils.isEmpty(solrField)) {
            return false;
        }

        List<TranslationGroup> groups = AdminBean.getTranslationGroupsForSolrFieldStatic(solrField);
        for (TranslationGroup group : groups) {
            if (group.getItems().isEmpty()) {
                continue;
            }
            for (TranslationGroupItem item : group.getItems()) {
                if (!item.getKey().equals(solrField)) {
                    continue;
                }
                try {
                    for (MessageEntry entry : item.getEntries()) {
                        if (entry.getKey().equals(solrFieldValue) || entry.getKey().startsWith(solrFieldValue + ".")) {
                            return !TranslationStatus.FULL.equals(entry.getTranslationStatus());
                        }
                    }
                } catch (IndexUnreachableException | PresentationException e) {
                    logger.error(e.getMessage(), e);
                }
            }
        }

        return false;
    }

    /**
     *
     * @return true if there is more than one source option (configured collection fields plus the dynamic collections entry); false otherwise
     * @should return false if only one collection field is configured
     */
    public boolean isDisplaySolrFieldSelectionWidget() {
        return getSourceSelectItems().size() > 1;
    }

    /**
     * Returns the {@link MessageEntry} representing existing translations for the current value of <code>solrFieldValue</code>. Use for the info
     * widget in the collection administration.
     *
     * @return {@link MessageEntry} containing the translations for <code>solrFieldValue</code>; empty {@link MessageEntry} if none found
     * @should return empty MessageEntry if none found
     */
    public MessageEntry getMessageEntryForFieldValue() {
        List<TranslationGroup> groups = AdminBean.getTranslationGroupsForSolrFieldStatic(solrField);
        for (TranslationGroup group : groups) {
            if (group.getItems().isEmpty()) {
                continue;
            }
            for (TranslationGroupItem item : group.getItems()) {
                if (item.getKey().equals(solrField)) {
                    try {
                        for (MessageEntry entry : item.getEntries()) {
                            if (entry.getKey().equals(solrFieldValue)) {
                                logger.trace(entry.getKey());
                                return entry;
                            }

                        }
                    } catch (IndexUnreachableException | PresentationException e) {
                        logger.error(e.getMessage(), e);
                        break;
                    }
                }
            }
        }

        // Return new MessageEntry containing empty values for each language
        return MessageEntry.create(null, solrFieldValue, ViewerResourceBundle.getAllLocales());
    }

    /**
     *
     * @return true keys with description suffix found; false otherwise
     */
    public boolean isDisplayImportDescriptionsWidget() {
        for (String key : ViewerResourceBundle.getAllLocalKeys()) {
            if (key.endsWith("_DESCRIPTION") && !key.startsWith("MD_")) {
                return true;
            }
        }

        return false;
    }

    /**
     *
     * @param solrField Solr field whose collection descriptions to import
     * @return empty string
     * @throws DAOException if a database error occurs
     */
    public String importDescriptionsAction(String solrField) throws DAOException {
        logger.trace("importDescriptionsAction: {}", solrField);
        if (StringUtils.isEmpty(solrField)) {
            return "";
        }

        List<Locale> allLocales = ViewerResourceBundle.getAllLocales();

        // Collect descriptions from messages.properties
        int stringCount = 0;
        int collectionCount = 0;
        for (String key : ViewerResourceBundle.getAllLocalKeys()) {
            if (key.endsWith("_DESCRIPTION") && !key.startsWith("MD_")) {
                String rawKey = key.replace("_DESCRIPTION", "");
                CMSCollection collection = DataManager.getInstance().getDao().getCMSCollection(solrField, rawKey);
                if (collection == null) {
                    collection = new CMSCollection(solrField, rawKey);
                    logger.trace("Created new collection: {}", collection);
                }
                collection.populateDescriptions();

                boolean dirty = false;
                for (Locale locale : allLocales) {
                    String value = ViewerResourceBundle.getTranslation(key, locale, false, false, false, false);
                    if (StringUtils.isNotEmpty(value) && !key.equals(value)) {
                        logger.trace("Found key: {}:{}", key, value);
                        if (StringUtils.isEmpty(collection.getDescription(locale))) {
                            collection.setDescription(value, locale.getLanguage());
                            stringCount++;
                            dirty = true;
                        }
                        // Remove key from messages file
                        ViewerResourceBundle.updateLocalMessageKey(key, null, locale.getLanguage());
                    }
                }
                if (dirty) {
                    if (collection.getId() != null) {
                        DataManager.getInstance().getDao().updateCMSCollection(collection);
                    } else {
                        DataManager.getInstance().getDao().addCMSCollection(collection);
                    }
                    collectionCount++;
                    logger.trace("Saved collection: {}", collection);
                }
            }
        }

        logger.trace("Updated {} description texts in {} collections.", stringCount, collectionCount);
        Messages.info("Updated: " + stringCount);

        return "";
    }

    /**
     * Getter for the field <code>currentCollection</code>.
     *
     * @return the currently selected CMS collection being edited
     */
    public CMSCollection getCurrentCollection() {
        return currentCollection;
    }

    /**
     * Setter for the field <code>currentCollection</code>.
     *
     * @param currentCollection the CMSCollection to set as the currently selected collection
     */
    public void setCurrentCollection(CMSCollection currentCollection) {
        this.currentCollection = currentCollection;
    }

    /**
     * Getter for the field <code>solrField</code>.
     *
     * @return the Solr field name used to group and display collections
     */
    public String getSolrField() {
        return solrField;
    }

    /**
     * Setter for the field <code>solrField</code>.
     *
     * @param solrField the Solr field name used to group and display collections
     */
    public void setSolrField(String solrField) {
        this.solrField = solrField;
        if (isDynamicCollectionsSource()) {
            // The dynamic collections source has no Solr collection tree to load
            return;
        }
        try {
            updateCollections();
            loadCollection(solrField);
            currentTab.refresh(solrField);
        } catch (DAOException | IndexUnreachableException | IllegalRequestException e) {
            logger.error(e.getMessage());
            collections = Collections.emptyList();
        }
    }

    /**
     * Whether the collection source dropdown is set to the database-defined dynamic collections instead of a Solr field.
     *
     * @return true if the {@link SolrConstants#DC_DYNAMIC} pseudo field is selected as the collection source; false otherwise
     */
    public boolean isDynamicCollectionsSource() {
        return SolrConstants.DC_DYNAMIC.equals(solrField);
    }

    /**
     * Selects the database-defined dynamic collections as the collection source, so that the collection listing shows them without the user having to
     * switch the source in the sidebar.
     *
     * @should select the dynamic collections pseudo field
     */
    public void selectDynamicCollectionsSource() {
        setSolrField(SolrConstants.DC_DYNAMIC);
    }

    /**
     * Options for the collection source dropdown: all configured collection Solr fields plus the dynamic collections pseudo field. The dynamic
     * entry only appears once at least one dynamic collection exists (or while it is the selected source, so the selection stays valid after the
     * last collection is deleted).
     *
     * @return the source options for the sidebar widget
     * @should label the dynamic source with the admin message key
     */
    public List<SelectItem> getSourceSelectItems() {
        List<SelectItem> items = new ArrayList<>();
        for (String field : getAllCollectionFields()) {
            items.add(new SelectItem(field, field));
        }
        if (isDynamicCollectionsSource() || hasDynamicCollections()) {
            items.add(new SelectItem(SolrConstants.DC_DYNAMIC, ViewerResourceBundle.getTranslation("admin__dynamic_collections", null)));
        }
        return items;
    }

    /**
     * Whether the dynamic collections source is selected although no dynamic collections exist any more, e.g. after deleting the last one.
     *
     * @return true if the selected source is no longer available; false otherwise
     * @should return true only if pseudo field selected and no dynamic collections exist
     */
    public boolean isDynamicSourceObsolete() {
        return isDynamicCollectionsSource() && !hasDynamicCollections();
    }

    /**
     * Collection source to fall back to when the selected source is no longer available.
     *
     * @return the first configured collection field; {@link SolrConstants#DC} if none are configured
     * @should return first configured collection field
     */
    public String getDefaultCollectionField() {
        return getAllCollectionFields().stream().findFirst().orElse(SolrConstants.DC);
    }

    /**
     * @return true if at least one database-defined dynamic collection exists; false otherwise
     */
    private static boolean hasDynamicCollections() {
        try {
            return !DataManager.getInstance().getDao().getAllDynamicCollections().isEmpty();
        } catch (DAOException e) {
            logger.error("Error checking for dynamic collections: {}", e.getMessage());
            return false;
        }
    }

    /**
     * For unit tests.
     * 

     */
    void setSolrFieldNoUpdates(String solrField) {
        this.solrField = solrField;
    }

    /**
     * Getter for the field <code>solrFieldValue</code>.
     *
     * @return the value of the Solr field identifying the current collection
     */
    public String getSolrFieldValue() {
        return solrFieldValue;
    }

    /**
     * Setter for the field <code>solrFieldValue</code>.
     *
     * @param solrFieldValue the value of the Solr field identifying the current collection
     */
    public void setSolrFieldValue(String solrFieldValue) {
        this.solrFieldValue = solrFieldValue;
    }

    public String getCollectionName() {
        if (currentCollection != null) {
            return currentCollection.getName();
        }

        return StringUtils.isNotEmpty(getSolrFieldValue()) ? getSolrFieldValue() : "-";
    }

    /**
     * Loads existing or creates a new <code>CMSCollection</code> for the current <code>solrfield</code> and the given <code>collectionName</code>.
     *
     * @param collectionName Collection field value
     * @throws DAOException if a database error occurs
     */
    public void setCollectionName(String collectionName) throws DAOException {
        if ("-".equals(collectionName)) {
            return;
        }

        setSolrFieldValue(collectionName);

        currentCollection = DataManager.getInstance().getDao().getCMSCollection(solrField, collectionName);
        if (currentCollection == null) {
            currentCollection = new CMSCollection(solrField, solrFieldValue);
        }
        // Always generate missing translations
        editCollection(currentCollection);
        // Set the image mode value based on what values exist on the collection entry
        initImageMode();

        originalCollection = currentCollection;
        currentCollection = new CMSCollection(originalCollection);
    }

    public String getEditCollectionName() {
        return editCollectionName;
    }

    public void setEditCollectionName(String editCollectionName) {
        this.editCollectionName = editCollectionName;
    }

    /**
     * DynaView method for the collection edit pretty-URL: dynamic collections and Solr field collections share the same URL but are edited on
     * different views.
     *
     * @return the view id matching the type of the collection addressed by <code>editCollectionName</code>
     */
    public String getCollectionEditView() {
        try {
            if (editCollectionName != null && DataManager.getInstance().getDao().getDynamicCollection(editCollectionName) != null) {
                return "/resources/cms/adminDynamicCollectionEdit.xhtml";
            }
        } catch (DAOException e) {
            logger.error("Error resolving collection edit view for '{}': {}", editCollectionName, e.getMessage());
        }
        return "/resources/cms/adminCmsEditCollection.xhtml";
    }

    /**
     * Loads the collection addressed by <code>editCollectionName</code> for editing, delegating to {@link DynamicCollectionsBean} if a dynamic
     * collection with that name exists. The name is taken from the field instead of an action parameter because the pretty-URL action runs in the
     * DynaView-dispatched request, where path parameters can no longer be resolved from the URL.
     *
     * @throws DAOException if a database error occurs
     */
    public void openCollectionForEditing() throws DAOException {
        if (DataManager.getInstance().getDao().getDynamicCollection(editCollectionName) != null) {
            dynamicCollectionsBean.setCollectionName(editCollectionName);
        } else {
            setCollectionName(editCollectionName);
        }
    }

    /**
     * getAllCollectionFields.
     *
     * @return a list of all configured collection Solr field names
     */
    public List<String> getAllCollectionFields() {
        return DataManager.getInstance().getConfiguration().getConfiguredCollections();
    }

    /**
     * Getter for the field <code>collections</code>.
     *
     * @return the list of all CMS collections for the currently selected Solr field
     */
    public List<CMSCollection> getCollections() {
        return collections;
    }

    /**
     * updateCollections.
     *
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void updateCollections() throws DAOException {
        this.collections = DataManager.getInstance().getDao().getCMSCollections(getSolrField());
        this.collections.sort((c1, c2) -> Long.compare(c2.getId(), c1.getId()));
        //If a collection is selected that is no longer in the list, deselect it
        if (this.currentCollection != null && !this.collections.contains(this.currentCollection)) {
            this.currentCollection = null;
        }
    }

    /**
     * @param collection Collection whose info is added to all matching collection views
     */
    private static void addToCollectionViews(CMSCollection collection) {
        // collection may be null (getCurrentCollection() can return null); nothing to add then (java:S2259)
        if (collection == null) {
            return;
        }
        // getBrowseBean()/getCollectionViewBean() return null outside a FacesContext; guard both (java:S2259)
        CollectionBrowseBean browseBean = BeanUtils.getCollectionBrowseBean();
        if (browseBean != null) {
            CollectionView collectionView = browseBean.getCollection(collection.getSolrField());
            if (collectionView != null) {
                collectionView.setCollectionInfo(collection.getSolrFieldValue(), collection);
            }
        }
        CollectionViewBean collectionViewBean = BeanUtils.getCollectionViewBean();
        if (collectionViewBean != null) {
            List<CollectionView> collections = collectionViewBean.getCollections(collection.getSolrField());
            collections.forEach(view -> view.setCollectionInfo(collection.getSolrFieldValue(), collection));
        }
    }

    /**
     * @param collection Collection whose info is removed from all matching collection views
     */
    private static void removeFromCollectionViews(CMSCollection collection) {
        // collection may be null; nothing to remove then (java:S2259)
        if (collection == null) {
            return;
        }
        // getBrowseBean()/getCollectionViewBean() return null outside a FacesContext; guard both (java:S2259)
        CollectionBrowseBean browseBean = BeanUtils.getCollectionBrowseBean();
        if (browseBean != null) {
            CollectionView collectionView = browseBean.getCollection(collection.getSolrField());
            if (collectionView != null) {
                collectionView.removeCollectionInfo(collection.getSolrFieldValue());
            }
        }
        CollectionViewBean collectionViewBean = BeanUtils.getCollectionViewBean();
        if (collectionViewBean != null) {
            List<CollectionView> collections = collectionViewBean.getCollections(collection.getSolrField());
            collections.forEach(view -> view.removeCollectionInfo(collection.getSolrFieldValue()));
        }
    }

    /**
     * deleteCollection.
     *
     * @param collection collection to delete from the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void deleteCollection(CMSCollection collection) throws DAOException {
        DataManager.getInstance().getDao().deleteCMSCollection(collection);
        removeFromCollectionViews(collection);
        updateCollections();
    }

    /**
     * editCollection.
     *
     * @param collection collection to set as current and prepare for editing
     * @return the pretty URL name for the collection edit view
     */
    public String editCollection(CMSCollection collection) {
        setCurrentCollection(collection);
        collection.populateDescriptions();
        // collection.populateLabels();
        return "pretty:adminCmsEditCollection";
    }

    /**
     * getCurrentLabel.
     *
     * @param language ISO language code to retrieve the label for
     * @return the label translation of the current collection for the given language
     */
    public CMSCollectionTranslation getCurrentLabel(String language) {
        return getCurrentCollection().getLabelAsTranslation(language);
    }

    /**
     * getCurrentDescription.
     *
     * @param language ISO language code to retrieve the description for
     * @return the description translation of the current collection for the given language
     */
    public CMSCollectionTranslation getCurrentDescription(String language) {
        return getCurrentCollection().getDescriptionAsTranslation(language);
    }

    /**
     * saveCurrentCollection.
     *
     * @return the pretty URL name for the collections overview after saving the current collection
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String saveCurrentCollection() throws DAOException {
        if (getCurrentCollection() != null) {
            // Remove thumbnail data for whatever mode is not selected
            switch (getImageMode()) {
                case NONE:
                    getCurrentCollection().setRepresentativeWorkPI(null);
                    getCurrentCollection().setMediaItem(null);
                    break;
                case IMAGE:
                    getCurrentCollection().setRepresentativeWorkPI(null);
                    break;
                case PI:
                    getCurrentCollection().setMediaItem(null);
                    break;
                default:
                    break;
            }
            CMSCollection persistedCollection;
            if (getCurrentCollection().getId() != null) {
                persistedCollection = DataManager.getInstance().getDao().updateCMSCollection(getCurrentCollection());
            } else {
                persistedCollection = DataManager.getInstance().getDao().addCMSCollection(getCurrentCollection());
            }
            if (persistedCollection != null) {
                // Continue working with a fresh copy of the persisted collection so translations added during this
                // edit carry their generated id for subsequent saves - mirrors the isolation already established by
                // setCollectionName(). Assigned directly instead of relying on updateCollections()'s reload check,
                // since CMSCollection.equals() compares solrField/solrFieldValue rather than id and would keep the
                // stale, unsynced instance selected.
                originalCollection = persistedCollection;
                currentCollection = new CMSCollection(originalCollection);
            }
            updateCollections();
            addToCollectionViews(getCurrentCollection());

        }
        return "pretty:adminCmsCollections";
    }

    /**
     * resetCurrentCollection.
     *
     * @return the pretty URL name for the collections overview after discarding changes to the current collection
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String resetCurrentCollection() throws DAOException {
        logger.trace("resetCurrentCollection");
        //        if (getCurrentCollection() != null) {
        //            TODO do not refresh unmanaged objects
        //            DataManager.getInstance().getDao().refreshCMSCollection(getCurrentCollection());
        //        }
        return "pretty:adminCmsCollections";
    }

    /**
     * Checks the current collection for validity. Currently only checks if a possibly entered PI exists in the solr
     *
     * @return true if the current collection is valid (i.e. any configured representative work PI exists in Solr), false otherwise
     */
    public boolean isCurrentCollectionValid() {
        if (getCurrentCollection() != null && StringUtils.isNotBlank(getCurrentCollection().getRepresentativeWorkPI())) {
            return piValid;
        }

        return true;
    }

    /**
     * validatePI.
     *
     * @param context current JSF faces context
     * @param comp UI component that triggered the validation
     * @param value PI value submitted by the user
     * @throws jakarta.faces.validator.ValidatorException if any.
     */
    public void validatePI(FacesContext context, UIComponent comp, Object value) throws ValidatorException {
        if (getCurrentCollection() != null && StringUtils.isNotBlank(getCurrentCollection().getRepresentativeWorkPI())) {
            try {
                if (!validatePI((String) value)) {
                    FacesMessage msg = new FacesMessage(ViewerResourceBundle.getTranslation("pi_errNotFound", null), "");
                    msg.setSeverity(FacesMessage.SEVERITY_ERROR);
                    piValid = false;
                    throw new ValidatorException(msg);
                }
            } catch (IndexUnreachableException | PresentationException e) {
                FacesMessage msg = new FacesMessage(ViewerResourceBundle.getTranslation("pi_validationError", null), "");
                msg.setSeverity(FacesMessage.SEVERITY_ERROR);
                piValid = true; //if the error is in reaching the index, allow saving regardless
                throw new ValidatorException(msg);
            }
        }
        piValid = true;
    }

    /**
     * Checks if the given pi matches a known PI in the solr index. If the pi is empty, true is returned to allow not setting any pi
     *
     * @param pi persistent identifier to look up in the Solr index
     * @return false if no current collection is set, the pi does not match any known work
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public static boolean validatePI(String pi) throws IndexUnreachableException, PresentationException {
        if (StringUtils.isNotBlank(pi)) {
            SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION).getDocumentByPI(pi);
            return doc != null;
        }

        return true;
    }

    
    public CMSCollectionImageMode getImageMode() {
        return imageMode;
    }

    
    public void setImageMode(CMSCollectionImageMode imageMode) {
        logger.trace("setImageMode: {}", imageMode);
        this.imageMode = imageMode;
    }

    /**
     * Sets the value of <code>imageMode</code> depending on the properties of <code>currentCollection</code>.
     *
     * @should set image mode to PI when representative work exists, NONE when absent, and IMAGE when media item is set
     */
    public void initImageMode() {
        if (currentCollection == null) {
            return;
        }

        if (currentCollection.hasRepresentativeWork()) {
            imageMode = CMSCollectionImageMode.PI;
        } else if (currentCollection.hasMediaItem()) {
            imageMode = CMSCollectionImageMode.IMAGE;
        } else {
            imageMode = CMSCollectionImageMode.NONE;
        }
    }

    
    public CMSCollectionTreeTab getCurrentTab() {
        return currentTab;
    }

    
    public void setCurrentTab(CMSCollectionTreeTab currentTab) {
        this.currentTab = currentTab;
    }

    /**
     * Initializes the collection tree for the given index field name.
     *
     * @param field Solr field name to load the collection for
     * @throws IllegalRequestException if the request is invalid
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public void loadCollection(String field) throws IllegalRequestException, IndexUnreachableException {
        if (StringUtils.isEmpty(field)) {
            return;
        }
        browseBean.initializeCollection(field, SearchHelper.facetifyField(field));
        browseBean.populateCollection(field);
    }

    /**
     * Initializes the collection tree for the current <code>solrField</code>, but only if not yet loaded.
     *
     * @throws IllegalRequestException if the request is invalid
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public void initSolrField() throws IllegalRequestException, IndexUnreachableException {
        if (isDynamicSourceObsolete()) {
            setSolrField(getDefaultCollectionField());
        }
        if (!isDynamicCollectionsSource() && browseBean.getCollection(solrField) == null) {
            loadCollection(solrField);
        }
    }

    public boolean isDirty() {
        return this.currentCollection != null && this.originalCollection != null && !this.currentCollection.contentEquals(this.originalCollection);
    }

    public String getSearchUrl(CMSCollection collection) {
        String filter = collection.getSolrField() + ":" + collection.getSolrFieldValue();
        filter = StringTools.encodeUrl(filter);
        return PrettyUrlTools.getAbsolutePageUrl("newSearch5", "-", "-", 1, "-", filter);
    }
}