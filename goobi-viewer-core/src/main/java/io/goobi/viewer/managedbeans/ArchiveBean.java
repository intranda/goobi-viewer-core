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

import java.io.IOException;
import java.io.Serializable;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONObject;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.IndexerTools;
import io.goobi.viewer.controller.JsonTools;
import io.goobi.viewer.controller.PrettyUrlTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.ArchiveConnectionException;
import io.goobi.viewer.exceptions.ArchiveException;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.archives.ArchiveEntry;
import io.goobi.viewer.model.archives.ArchiveManager;
import io.goobi.viewer.model.archives.ArchiveManager.DatabaseState;
import io.goobi.viewer.model.cms.CMSArchiveConfig;
import io.goobi.viewer.model.archives.ArchiveResource;
import io.goobi.viewer.model.archives.ArchiveResourceWrapper;
import io.goobi.viewer.model.archives.ArchiveTree;
import io.goobi.viewer.model.archives.NodeType;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.solr.access.IndexAccess;
import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Named;
import jakarta.servlet.http.HttpServletRequest;

/**
 * JSF backing bean for the archive view. Manages loading, searching, and navigating EAD-based
 * archive trees, and maintains the selected archive resource and entry state per user session.
 */
@Named
@SessionScoped
public class ArchiveBean implements Serializable {

    private static final long serialVersionUID = -1755934299534933504L;

    private static final Logger logger = LogManager.getLogger(ArchiveBean.class);

    /** Request attribute holding the record identifiers already checked for listing in the current request (identifier → listable). */
    static final String ATTRIBUTE_LISTABLE_RECORDS = ArchiveBean.class.getName() + ".listableRecords";

    private String searchString;
    private boolean databaseLoaded = false;
    private ArchiveTree archiveTree = null;
    private CMSArchiveConfig archiveConfig;
    private String currentResource;
    private final ArchiveManager archiveManager;

    public ArchiveBean() {
        this.archiveManager = DataManager.getInstance().getArchiveManager();
    }

    public ArchiveBean(ArchiveManager archiveManager) {
        this.archiveManager = archiveManager;
    }

    /**
     * @should clear currentResource, searchString, archiveTree, and databaseLoaded to defaults
     */
    public void reset() {
        this.currentResource = "";
        this.searchString = "";
        this.archiveTree = null;
        this.archiveConfig = null;
        this.databaseLoaded = false;
    }

    public void initializeArchiveTree() throws ArchiveException {
        initializeArchiveTree(null);
    }

    /**
     * Loads the archive tree of the current resource. For card catalogs no tree is built at all: that view loads its data through the card
     * catalog REST API, and the full tree may hold hundreds of thousands of nodes.
     *
     * @param selectedEntryId ID of the archive entry to select after loading; may be null
     * @throws io.goobi.viewer.exceptions.ArchiveException if the archive database cannot be retrieved
     * @should not throw NullPointerException when archive becomes unresolvable after the null check
     */
    public void initializeArchiveTree(String selectedEntryId) throws ArchiveException {
        logger.trace("initializeArchiveTree: {}", selectedEntryId);
        this.archiveConfig = null;
        this.databaseLoaded = false;
        // getCurrentArchive() re-resolves the archive via ArchiveManager on each call and returns null once the
        // archive list is reloaded in another thread; capture it once so the null check above covers all uses
        // below (java:S2259)
        ArchiveResource currentArchive = getCurrentArchive();
        if (currentArchive != null) {
            try {
                Optional<CMSArchiveConfig> config =
                        DataManager.getInstance().getDao().getCmsArchiveConfigForArchive(currentArchive.getResourceId());
                if (config.isPresent()) {
                    logger.trace("Found configuration for archive resource: {}", currentArchive.getResourceId());
                    this.archiveConfig = config.get();
                }
                if (isCardCatalog()) {
                    this.archiveTree = null;
                    this.databaseLoaded = true;
                    this.searchString = "";
                    return;
                }
                // clone the global archive tree so its state (which nodes are expanded) is not preserved between sessions
                // if state of archive tree should be reset on each page reload, remove the if-clause or call ArchiveTree.collapseAll()
                if (this.archiveTree == null || !this.archiveTree.getRootElement().getTopstructPi().equals(currentArchive.getResourceId())) {
                    if (this.archiveTree != null) {
                        logger.trace("Root PI: {}", this.archiveTree.getRootElement().getTopstructPi());
                    }
                    logger.trace("Resource ID: {}", currentArchive.getResourceId());
                    this.archiveTree = new ArchiveTree(archiveManager.getArchiveTree(getCurrentResource()));
                    logger.trace("Reloaded archive tree: {}", currentArchive.getResourceId());
                }
                this.databaseLoaded = true;
                this.searchString = "";
                this.archiveTree.resetSearch();
                if (StringUtils.isNotBlank(selectedEntryId)) {
                    this.setSelectedEntryId(selectedEntryId);
                }
            } catch (PresentationException | IllegalStateException | IndexUnreachableException | DAOException e) {
                logger.error("Error initializing archive tree: {}", e.getMessage());
                Messages.error("Error initializing archive tree: " + e.getMessage());
                this.archiveConfig = null;
                this.archiveTree = null;
                this.databaseLoaded = false;
                throw new ArchiveConnectionException("Error retrieving database {}", getCurrentResource(), e);
            }
        } else {
            this.archiveTree = null;
            this.searchString = "";
        }
    }

    /**
     * @return configured title or root entry label
     */
    public String getBreadcrumbTitle() {
        if (archiveConfig != null && archiveConfig.getTitle() != null) {
            String configuredTitle = archiveConfig.getTitle().getTextOrDefault();
            if (StringUtils.isNotBlank(configuredTitle)) {
                return configuredTitle;
            }
        }
        return getArchiveDisplayLabel();
    }

    /**
     *
     * @return actual root element of the document, even if it's not in the displayed tree
     */
    public ArchiveEntry getTrueRoot() {
        if (getArchiveTree() == null) {
            return null;
        }

        return getArchiveTree().getRootElement();
    }

    
    public ArchiveTree getArchiveTree() {
        // logger.trace("getArchiveTree: {} from ArchiveBean {}", archiveTree != null ?
        // archiveTree.toString() : "null", this.toString()); //NOSONAR Debug
        return archiveTree;
    }

    
    public CMSArchiveConfig getArchiveConfig() {
        return archiveConfig;
    }

    /**
     * @return true if the current archive resource is flagged as a card catalog in its CMS configuration
     */
    public boolean isCardCatalog() {
        return archiveConfig != null && archiveConfig.isCardCatalog() && Objects.equals(archiveConfig.getPi(), currentResource);
    }

    /**
     * @return how the tree view shows the images of a record linked to an entry: the mode configured for the current archive resource, else the
     *         structure gallery
     */
    public CMSArchiveConfig.LinkedRecordImageMode getLinkedRecordImageMode() {
        if (archiveConfig != null && Objects.equals(archiveConfig.getPi(), currentResource)) {
            return archiveConfig.getLinkedRecordImageMode();
        }
        return CMSArchiveConfig.LinkedRecordImageMode.STRUCTURE_GALLERY;
    }

    /**
     * Serializes the card catalog configuration for an inline script. Escaping the HTML-sensitive
     * characters after JSON serialization prevents a value such as {@code </script>} from ending
     * the script element before the browser parses the JSON value.
     *
     * @param contextPath servlet context path
     * @param translations translated UI strings keyed by message key
     * @return a JavaScript-safe JSON object literal
     */
    public String getCardCatalogBootstrapJson(String contextPath, Map<String, String> translations) {
        String root = StringUtils.defaultString(contextPath);
        JSONObject config = new JSONObject();
        config.put("pi", currentResource);
        config.put("apiUrl", root + "/api/v1");
        config.put("rootUrl", root);
        boolean ownConfig = archiveConfig != null && Objects.equals(archiveConfig.getPi(), currentResource);
        config.put("catalogType", (ownConfig ? archiveConfig.getCatalogType() : CMSArchiveConfig.CatalogType.CARD).name());
        config.put("msg", new JSONObject(translations));
        return JsonTools.escapeForScriptElement(config.toString());
    }

    public void toggleEntryExpansion(ArchiveEntry entry) {
        logger.trace("toggleEntryExpansion: {}", entry);
        if (archiveTree.isEntryExpanded(entry)) {
            collapseEntry(entry);
        } else {
            expandEntry(entry);
        }
    }

    /**
     * expandEntry.
     *
     * @param entry a {@link io.goobi.viewer.model.toc.TOCElement} object.
     */
    public void expandEntry(ArchiveEntry entry) {
        logger.trace("expandEntry: {}", entry);
        if (getArchiveTree() == null) {
            return;
        }
        synchronized (getArchiveTree()) {
            // Loads the entry's children if necessary and regenerates the tree if they are not yet part of it
            getArchiveTree().expandEntry(entry);
        }
    }

    /**
     * collapseEntry.
     *
     * @param entry a {@link io.goobi.viewer.model.toc.TOCElement} object.
     */
    public void collapseEntry(ArchiveEntry entry) {
        logger.trace("collapseEntry: {}", entry);
        if (getArchiveTree() == null) {
            return;
        }

        synchronized (getArchiveTree()) {
            getArchiveTree().collapseEntry(entry);
        }
    }

    /**
     * Returns the entry hierarchy from the root down to the entry with the given identifier.
     *
     * @param identifier Entry identifier
     * @return List<ArchiveEntry>
     */
    public List<ArchiveEntry> getArchiveHierarchyForIdentifier(String identifier) {
        return archiveManager.getArchiveHierarchyForIdentifier(getCurrentArchive(), identifier);
    }

    /**
     *
     * @param entry archive entry to select
     * @return empty string
     */
    public String selectEntryAction(ArchiveEntry entry) {
        if (entry == null || getArchiveTree() == null) {
            return "";
        }

        getArchiveTree().setSelectedEntry(entry);

        return "";
    }

    /**
     *
     * @return empty string
     */
    public String searchAction() {
        logger.trace("searchAction: {}", searchString);
        search(true, true);

        return "";
    }

    /**
     * Executes search for searchString.
     *
     * @param resetSelectedEntry If true, selected entry will be set to null
     * @param collapseAll If true, all elements will be collapsed before expanding path to search hits
     */
    void search(boolean resetSelectedEntry, boolean collapseAll) {

        if (!isDatabaseLoaded()) {
            logger.warn("Archive not loaded, cannot search.");
            return;
        }

        if (StringUtils.isEmpty(searchString)) {
            getArchiveTree().resetSearch();
            getArchiveTree().resetCollapseLevel(getArchiveTree().getRootElement(), ArchiveTree.DEFAULT_COLLAPSE_LEVEL);
            return;
        }

        getArchiveTree().search(searchString);
        if (getArchiveTree().isSearchResultsIncomplete()) {
            Messages.warn("archives__search_too_broad");
        }
        List<ArchiveEntry> results;
        results = getArchiveTree().getFlatEntryList();
        if (results == null || results.isEmpty()) {
            return;
        }
        logger.trace("result entries: {}", results.size());

        if (resetSelectedEntry) {
            setSelectedEntryId(null);
        }
        getArchiveTree().collapseAll(collapseAll);
        for (ArchiveEntry entry : results) {
            if (entry.isSearchHit()) {
                getArchiveTree().expandUpEntry(entry);
            }
        }
    }

    
    public String getSearchString() {
        return searchString;
    }

    
    public void setSearchString(String searchString) {
        logger.trace("setSearchString: {}", searchString);
        if (!Strings.CS.equals(this.searchString, searchString)) {
            this.setSelectedEntryId(null);
        }
        this.searchString = searchString;
    }

    /**
     *
     * @return ID of the selected entry
     */
    public String getSelectedEntryId() {
        if (getArchiveTree() == null || getArchiveTree().getSelectedEntry() == null) {
            return null;
        }

        return getArchiveTree().getSelectedEntry().getId();
    }

    /**
     * Setter for the URL parameter. Loads the entry that has the given ID. Loads the tree, if this is a new sessions.
     *
     * @param id Entry ID
     */
    public void setSelectedEntryId(final String id) {
        logger.trace("setSelectedEntryId: {}", id);
        if (!isDatabaseLoaded()) {
            return;
        }

        String localId = id;
        // Select root element if no ID given
        if (StringUtils.isBlank(localId)) {
            localId = "";
        }
        if ("".equals(localId)) {
            getArchiveTree().setSelectedEntry(null);
            return;
        }
        // Requested entry is already selected
        if (getArchiveTree().getSelectedEntry() != null && getArchiveTree().getSelectedEntry().getId().equals(localId)) {
            return;
        }

        // Find entry with given ID in the tree
        ArchiveEntry result = getArchiveTree().getEntryById(localId);
        if (result != null) {
            getArchiveTree().setSelectedEntry(result);
            getArchiveTree().expandUpEntry(result);
        } else {
            logger.debug("Entry not found: {}", localId);
            getArchiveTree().setSelectedEntry(getArchiveTree().getRootElement());
        }

    }

    public boolean isSearchActive() {
        return StringUtils.isNotBlank(searchString);
    }

    /**
     *
     * @return the {@link ArchiveEntry} to display in the metadata section of the archives view. Either {@link ArchiveTree#getSelectedEntry()} or
     *         {@link ArchiveTree#getRootElement()} if the former is null
     */
    public ArchiveEntry getDisplayEntry() {
        if (getArchiveTree() == null) {
            return null;
        }

        return Optional.ofNullable(getArchiveTree().getSelectedEntry()).orElse(getArchiveTree().getRootElement());
    }

    /**
     * Returns the identifier of the record linked to the given entry if the current request may list that record. The archive tree is shared
     * by all users and keeps every link, so views take the identifier from here instead of {@link ArchiveEntry#getAssociatedRecordPi()}.
     *
     * <p>On the first call in a request, the linked records of the given shown entries and of the display entry are checked with one batched
     * query; the result is kept in the request only.
     *
     * @param entry archive entry
     * @param shownEntries entries rendered together with the given entry, checked in the same query; may be null
     * @return record identifier; empty if no record is linked or the request may not list it
     * @should return identifier of listable record
     * @should return empty string for record that may not be listed
     * @should keep failed check for the request
     */
    public String getListableRecordPi(ArchiveEntry entry, List<ArchiveEntry> shownEntries) {
        if (entry == null || StringUtils.isBlank(entry.getAssociatedRecordPi())) {
            return "";
        }
        String pi = entry.getAssociatedRecordPi();
        HttpServletRequest request = BeanUtils.getRequest();
        Map<String, Boolean> checked = getCheckedRecords(request);
        if (!checked.containsKey(pi)) {
            Set<String> pis = new HashSet<>();
            pis.add(pi);
            if (shownEntries != null) {
                shownEntries.stream()
                        .filter(Objects::nonNull)
                        .map(ArchiveEntry::getAssociatedRecordPi)
                        .filter(StringUtils::isNotBlank)
                        .forEach(pis::add);
            }
            ArchiveEntry displayEntry = getDisplayEntry();
            if (displayEntry != null && StringUtils.isNotBlank(displayEntry.getAssociatedRecordPi())) {
                pis.add(displayEntry.getAssociatedRecordPi());
            }
            pis.removeAll(checked.keySet());
            try {
                Set<String> listable = ArchiveManager.findListableRecordPis(pis, IndexAccess.filtered(request));
                pis.forEach(p -> checked.put(p, listable.contains(p)));
            } catch (PresentationException | IndexUnreachableException e) {
                logger.error("Could not check the records linked to archive entries: {}", e.getMessage());
                // Kept for the request, so that the other entries of the page do not repeat the failing query
                pis.forEach(p -> checked.put(p, false));
                return "";
            }
        }

        return Boolean.TRUE.equals(checked.get(pi)) ? pi : "";
    }

    /**
     * Returns the record identifiers already checked in the given request; a new map that is not kept anywhere if there is no request.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Boolean> getCheckedRecords(HttpServletRequest request) {
        if (request == null) {
            return new HashMap<>();
        }
        Object attribute = request.getAttribute(ATTRIBUTE_LISTABLE_RECORDS);
        if (attribute instanceof Map) {
            return (Map<String, Boolean>) attribute;
        }
        Map<String, Boolean> ret = new HashMap<>();
        request.setAttribute(ATTRIBUTE_LISTABLE_RECORDS, ret);
        return ret;
    }

    /**
     * Returns a label for the archive page without requiring a materialized archive tree.
     * Card catalogs intentionally have no session archive tree, so their resource name is the
     * fallback for the hero title and accessible image labels.
     *
     * @return displayed entry label, archive resource name, or resource identifier
     */
    public String getArchiveDisplayLabel() {
        ArchiveEntry entry = getDisplayEntry();
        if (entry != null && StringUtils.isNotBlank(entry.getLabel())) {
            return entry.getLabel();
        }
        ArchiveResource archive = getCurrentArchive();
        if (archive != null && StringUtils.isNotBlank(archive.getResourceName())) {
            return archive.getResourceName();
        }
        return StringUtils.defaultString(currentResource);
    }

    
    public DatabaseState getDatabaseState() {
        logger.trace("getDatabaseState"); //NOSONAR Debug
        if (isDatabaseLoaded()) {
            return DatabaseState.ARCHIVE_TREE_LOADED;
        } else if (archiveManager.isInErrorState()) {
            logger.trace("archive error state");
            return archiveManager.getDatabaseState();
        } else {
            // TODO updateArchiveList is expensive, can't call it on every database state check!
            // archiveManager.updateArchiveList();
            return archiveManager.getDatabaseState();
        }
    }

    public boolean isDatabaseLoaded() {
        return this.databaseLoaded;
    }

    
    public String getCurrentResource() {
        return currentResource;
    }

    
    public void setCurrentResource(String currentResource) {
        this.currentResource = StringTools.decodeUrl(currentResource);
    }

    public ArchiveResource getCurrentArchive() {
        return archiveManager.getArchive(currentResource);
    }

    public List<ArchiveResourceWrapper> getFilteredArchiveWrappers() throws DAOException {
        List<ArchiveResourceWrapper> ret = new ArrayList<>();
        for (ArchiveResource resource : getFilteredDatabases()) {
            logger.trace("Processing archive resource: {}", resource.getResourceId());
            ArchiveResourceWrapper wrapper = new ArchiveResourceWrapper(resource);
            ret.add(wrapper);
            Optional<CMSArchiveConfig> config =
                    DataManager.getInstance().getDao().getCmsArchiveConfigForArchive(resource.getResourceId());
            if (config.isPresent()) {
                logger.trace("Found configuration for archive resource: {}", resource.getResourceId());
                wrapper.setArchiveConfig(new CMSArchiveConfig(config.get())); // Clone DB object for editing
            } else {
                // Make sure the CMSArchiveConfig is available early
                wrapper.setArchiveConfig(new CMSArchiveConfig(resource.getResourceId()));
            }
        }
        return ret;
    }

    /**
     * 
     * @return Available databases, filtered by user access
     */
    public List<ArchiveResource> getFilteredDatabases() {
        List<ArchiveResource> ret = new ArrayList<>();
        for (ArchiveResource resource : archiveManager.getDatabases()) {
            if (resource.getAccessConditions().isEmpty()) {
                ret.add(resource);
            } else {
                try {
                    if (AccessConditionUtils
                            .checkAccessPermissionByIdentifierAndLogId(resource.getResourceId(), null, IPrivilegeHolder.PRIV_ARCHIVE_DISPLAY_NODE,
                                    BeanUtils.getRequest())
                            .isGranted()) {
                        ret.add(resource);
                    } else {
                        logger.trace("Archive hidden: {}", resource.getResourceId());
                    }
                } catch (IndexUnreachableException | DAOException | RecordNotFoundException e) {
                    logger.error(e.getMessage(), e);
                }
            }
        }

        return ret;
    }

    public int getNumArchives() {
        return getFilteredDatabases().size();
    }

    public String getArchiveId() {
        return Optional.ofNullable(getCurrentArchive()).map(ArchiveResource::getResourceId).orElse("");
    }

    public void loadDatabaseResource(String resourceId) throws ArchiveException {
        this.currentResource = resourceId;
        this.initializeArchiveTree();
    }

    /**
     * If only one archive database exists and database status is {@link DatabaseState#ARCHIVES_LOADED}, redirect to the matching url.
     */
    public void redirectToOnlyDatabase() {
        if (!this.databaseLoaded) {
            this.archiveManager.getOnlyDatabaseResource().ifPresent(resource -> {
                String url =
                        PrettyUrlTools.getAbsolutePageUrl("archives1", URLEncoder.encode(resource.getResourceId(), StandardCharsets.UTF_8));
                logger.trace(url);
                try {
                    FacesContext.getCurrentInstance().getExternalContext().redirect(url);
                } catch (IOException | NullPointerException e) {
                    logger.error("Error redirecting to database url {}: {}", url, e.toString());
                }
            });
        }
    }

    public Map<String, NodeType> getUpdatedNodeTypes() {
        return DataManager.getInstance().getArchiveManager().getUpdatedNodeTypes();
    }

    /**
     * 
     * @param name Node type name
     * @return NoedType with the given name; null if none found
     */
    public NodeType getNodeType(String name) {
        return DataManager.getInstance().getArchiveManager().getNodeType(name);
    }

    public void updateArchives() {
        logger.trace("updateArchives"); //NOSONAR Debug
        this.archiveManager.updateArchiveList();

    }

    /**
     * getMetsResolverUrl.
     *
     * @return METS resolver link
     */
    public String getEadResolverUrl() {
        if (getCurrentArchive() != null) {
            try {
                String url = DataManager.getInstance().getConfiguration().getSourceFileUrl();
                if (StringUtils.isNotEmpty(url)) {
                    return url + getCurrentArchive().getResourceId();
                }
                return BeanUtils.getServletPathWithHostAsUrlFromJsfContext() + "/sourcefile?id=" + getCurrentArchive().getResourceId();
            } catch (NullPointerException | IllegalArgumentException e) {
                logger.error("Could not get EAD resolver URL for {}.", getCurrentArchive().getResourceId());
                Messages.error("errGetCurrUrl");
            }
        }
        return BeanUtils.getServletPathWithHostAsUrlFromJsfContext() + "/sourcefile?id=" + 0;
    }

    /**
     * Exports the currently loaded archive for re-indexing.
     *
     * @return the empty navigation outcome string after triggering re-indexing
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.RecordNotFoundException if any.
     */
    public String reIndexArchiveAction() throws IndexUnreachableException, DAOException, RecordNotFoundException {
        // getCurrentArchive() re-resolves the archive on each call and may return null; capture once to avoid a NullPointerException (java:S2259)
        ArchiveResource currentArchive = getCurrentArchive();
        if (currentArchive != null) {
            if (IndexerTools.reIndexRecord(currentArchive.getResourceId())) {
                Messages.info("reIndexRecordSuccess");
            } else {
                Messages.error("reIndexRecordFailure");
            }
        }

        return "";
    }

    /**
     * deleteArchiveAction.
     *
     * @return outcome
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public String deleteArchiveAction() throws IOException, IndexUnreachableException {
        // getCurrentArchive() re-resolves the archive on each call; capture once to avoid a NullPointerException (java:S2259)
        ArchiveResource currentArchive = getCurrentArchive();
        if (currentArchive == null) {
            return "";
        }

        if (IndexerTools.deleteRecord(currentArchive.getResourceId(), false,
                Paths.get(DataManager.getInstance().getConfiguration().getHotfolder()))) {
            Messages.info("archives__widget__action_delete_archive_success");
            return "pretty:index";
        }
        Messages.error("archives__widget__action_delete_archive_no_success");

        return "";
    }

    /**
     * For tests.
     * 

     */
    void setDatabaseLoaded(boolean databaseLoaded) {
        this.databaseLoaded = databaseLoaded;
    }

    /**
     * For tests.
     * 

     */
    void setArchiveTree(ArchiveTree archiveTree) {
        this.archiveTree = archiveTree;
    }

}
