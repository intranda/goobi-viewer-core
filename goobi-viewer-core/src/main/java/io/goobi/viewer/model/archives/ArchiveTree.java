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
package io.goobi.viewer.model.archives;

import java.io.Serializable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.archives.ArchiveParser.UnparsedNodeSearchResult;

/**
 * Table of contents and associated functionality for a record. Instances can be either the default archive or a session-local copy.
 */
public class ArchiveTree implements Serializable {

    private static final long serialVersionUID = 1798213211987072214L;

    private static final Logger logger = LogManager.getLogger(ArchiveTree.class);

    /** Constant <code>DEFAULT_GROUP="_DEFAULT"</code>. */
    public static final String DEFAULT_GROUP = "_DEFAULT";

    public static final int DEFAULT_COLLAPSE_LEVEL = 1;

    /** Actual root of the document (even if it's not part of the displayed tree). */
    private ArchiveEntry trueRootElement = null;

    /** Currently displayed tree. Can be partial after a search, etc. */
    private List<ArchiveEntry> flatEntryList;

    /** TOC element map. */
    private final Map<String, List<ArchiveEntry>> entryMap = HashMap.newHashMap(1);

    private final Map<String, Boolean> entryExpansionMap = new HashMap<>();
    private final Map<String, Boolean> entryVisiblilityMap = new HashMap<>();

    /**
     * IDs of entries whose children are contained in the generated entry list. Nodes are shared between the global tree and session copies, so
     * children loaded via another tree instance are only part of this tree's entry list after it has been regenerated.
     */
    private Set<String> childrenInView = new HashSet<>();

    /** Parser used to load nodes on demand; resolved via {@link ArchiveManager} if not set. */
    private transient ArchiveParser eadParser;

    /** Actively selected entry. */
    private ArchiveEntry selectedEntry;

    private boolean treeBuilt = false;
    private boolean treeFullyLoaded = true;
    /** True if the last search was too broad to load all matching nodes of a not fully loaded tree. */
    private boolean searchResultsIncomplete = false;

    private final boolean expandEntryOnSelection;

    /**
     * Creates a new TOC instance.
     */
    public ArchiveTree() {
        logger.trace("new EADTree()");
        this.expandEntryOnSelection = DataManager.getInstance().getConfiguration().isExpandArchiveEntryOnSelection();
    }

    public ArchiveTree(ArchiveTree orig) {
        this();
        this.eadParser = orig.eadParser;
        update(orig.trueRootElement);
    }

    /**
     * 
     * @param rootElement root archive entry to update the tree from
     */
    public void update(ArchiveEntry rootElement) {
        logger.trace("update: {}", rootElement);
        generate(rootElement);
        if (getSelectedEntry() == null) {
            setSelectedEntry(rootElement);
        }
        // This should happen before the tree is expanded to the selected entry, otherwise the collapse level will be reset
        getTreeView();
    }

    /**
     * Sets the given root entry, generates a new flat list and adds it to entryMap.
     * 
     * @param root The root entry to set
     */
    public void generate(ArchiveEntry root) {
        logger.trace("generate: {}", root);
        if (root == null) {
            throw new IllegalArgumentException("root may not be null");
        }

        setTrueRootElement(root);

        List<ArchiveEntry> tree = root.getAsFlatList(true);
        Set<String> parentIds = new HashSet<>();
        for (ArchiveEntry entry : tree) {
            if (entry.getSubEntryList() != null && !entry.getSubEntryList().isEmpty()) {
                parentIds.add(entry.getId());
            }
        }
        for (ArchiveEntry entry : tree) {
            if (entry.isHasChildren() && !entry.isChildrenLoaded()) {
                checkTreeFullyLoaded(tree);
                break;
            }
        }
        // logger.trace("Generated tree of size {}", tree.size()); //NOSONAR Debug
        entryMap.put(DEFAULT_GROUP, tree);
        childrenInView = parentIds;
    }

    /**
     * Checks whether the children of the given entry are contained in the generated entry list of this tree.
     *
     * @param entry archive entry to check
     * @return true if the children of the given entry are part of this tree's entry list; false otherwise
     * @should return false if children were added after generation
     * @should return true after regeneration
     */
    public boolean isChildrenInView(ArchiveEntry entry) {
        return entry != null && childrenInView.contains(entry.getId());
    }

    /**
     * Checks whether any nodes in given tree have children that are not yet loaded.
     * 
     * @param tree flat list of archive entries to check
     * @should set treeFullyLoaded false if tree incomplete
     */
    void checkTreeFullyLoaded(List<ArchiveEntry> tree) {
        for (ArchiveEntry node : tree) {
            if (node.isHasChildren() && !node.isChildrenLoaded()) {
                treeFullyLoaded = false;
                logger.trace("Tree not fully loaded due to lazy loading.");
                break;
            }
        }
    }

    /**
     * getViewForGroup.
     *
     * @param group entry map group key to retrieve the flat view for
     * @return a list of archive entries for the given group, or null if none found
     * @should return null if group has not been generated
     */
    public List<ArchiveEntry> getViewForGroup(String group) {
        List<ArchiveEntry> ret = entryMap.get(group);
        if (ret != null) {
            logger.trace("Tree size: {}", ret.size());
        }
        return ret;
    }

    /**
     * getTreeViewForGroup.
     *
     * @param group entry map group key to build the tree view for
     * @should call buildTree and set maxTocDepth correctly
     * @should return null if group has not been generated
     * @return a list of archive entries for the given group with tree nesting applied
     */
    public List<ArchiveEntry> getTreeViewForGroup(String group) {
        logger.trace("getTreeViewForGroup: {}", group);
        if (!treeBuilt) {
            buildTree(group, DEFAULT_COLLAPSE_LEVEL);
        }
        return getViewForGroup(group);
    }

    /**
     * getFlatView.
     *
     * @return a flat list of all archive entries in the default group
     */
    public List<ArchiveEntry> getFlatView() {
        logger.trace("getFlatView"); //NOSONAR Debug
        return getViewForGroup(DEFAULT_GROUP);
    }

    /**
     * getTreeView.
     *
     * @return a list of archive entries for the default group with tree nesting applied
     */
    public List<ArchiveEntry> getTreeView() {
        logger.trace("getTreeView");
        return getTreeViewForGroup(DEFAULT_GROUP);
    }

    /**
     * 
     * @param searchActive true if a search filter is currently active
     * @return List<ArchiveEntry>
     */
    public List<ArchiveEntry> getVisibleTree(boolean searchActive) {
        logger.trace("getVisibleTree: {}", trueRootElement.getLabel());
        // getTreeView() may return null; guard to avoid a NullPointerException (java:S2259)
        List<ArchiveEntry> treeView = getTreeView();
        if (treeView == null) {
            return List.of();
        }
        return treeView.stream()
                .filter(e -> isEntryVisible(e) && (e.isDisplaySearch() || !searchActive) && e.isAccessAllowed())
                .toList();
    }

    /**
     *
     * @param group entry map group key to build the tree for
     * @param collapseLevel hierarchy depth at which entries are collapsed
     */
    private void buildTree(String group, int collapseLevel) {
        logger.trace("buildTree: {} - {}", group, collapseLevel);
        if (group == null) {
            throw new IllegalArgumentException("group may not be null");
        }

        synchronized (this) {
            List<ArchiveEntry> entries = entryMap.get(group);
            if (entries == null) {
                return;
            }
            int lastLevel = 0;
            int index = 0;
            for (ArchiveEntry entry : entries) {
                // Current element index
                if (lastLevel < entry.getHierarchyLevel() && index > 0) {
                    if (entry.getHierarchyLevel() > collapseLevel) {
                        entryExpansionMap.put(entry.getParentNode().getId(), false);
                        entryVisiblilityMap.put(entry.getId(), false);
                        // logger.trace("Set node invisible: {} (level {})", entry.getLabel(), entry.getHierarchyLevel()); //NOSONAR Debug
                    } else {
                        entryExpansionMap.put(entry.getParentNode().getId(), true);
                    }
                } else if (entry.getHierarchyLevel() > collapseLevel) {
                    entryVisiblilityMap.put(entry.getId(), false);
                }
                lastLevel = entry.getHierarchyLevel();
                index++;
            }
            treeBuilt = true;
            resetCollapseLevel(getRootElement(), collapseLevel); // TODO Check whether redundant here
            logger.trace("buildTree END");
        }
    }

    /**
     * Recursively expands and sets visible entries at or below maxDepth; hides and collapses any below.
     * 
     * @param entry archive entry to start recursion from
     * @param maxDepth maximum hierarchy level to keep expanded and visible
     */
    public void resetCollapseLevel(ArchiveEntry entry, int maxDepth) {
        if (entry == null) {
            return;
        }

        if (entry.getHierarchyLevel() <= maxDepth) {
            entryVisiblilityMap.put(entry.getId(), true);
            entryExpansionMap.put(entry.getId(), entry.getHierarchyLevel() != maxDepth);
        } else {
            entryVisiblilityMap.put(entry.getId(), false);
            entryExpansionMap.put(entry.getId(), false);
        }

        if (entry.getSubEntryList() != null && !entry.getSubEntryList().isEmpty()) {
            for (ArchiveEntry child : entry.getSubEntryList()) {
                resetCollapseLevel(child, maxDepth);
            }
        }
    }

    
    public ArchiveEntry getSelectedEntry() {
        // logger.trace("getSelectedEntry"); //NOSONAR Debug
        return selectedEntry;
    }

    
    public void setSelectedEntry(ArchiveEntry selectedEntry) {
        logger.trace("setSelectedEntry: {}", selectedEntry != null ? selectedEntry.getLabel() : null);

        ArchiveEntry currentEntry = Optional.ofNullable(selectedEntry).orElse(this.selectedEntry);
        if (currentEntry != null && isExpandEntryOnSelection()) {
            if (isEntryExpanded(currentEntry)) {
                collapseEntry(currentEntry);
            } else {
                expandEntry(currentEntry);
            }
        }
        this.selectedEntry = selectedEntry;
    }

    public boolean isExpandEntryOnSelection() {
        return expandEntryOnSelection;
    }

    /**
     * 
     * @param selectedEntry archive entry to toggle selection for
     */
    public void toggleSelectedEntry(ArchiveEntry selectedEntry) {
        if (selectedEntry != null && selectedEntry.equals(this.selectedEntry)) {
            setSelectedEntry(null);
        } else {
            this.setSelectedEntry(selectedEntry);
        }
    }

    
    public ArchiveEntry getTrueRootElement() {
        return trueRootElement;
    }

    
    public void setTrueRootElement(ArchiveEntry trueRootElement) {
        this.trueRootElement = trueRootElement;
    }

    /**
     *
     * @return Root element for the default group
     */
    public ArchiveEntry getRootElement() {
        return getRootElement(DEFAULT_GROUP);
    }

    /**
     *
     * @param group entry map group key to retrieve the root entry for
     * @return Root element for the given group; null if the group has no entries
     * @should return null if group has not been generated
     */
    public ArchiveEntry getRootElement(String group) {
        List<ArchiveEntry> entries = entryMap.get(group);
        if (entries == null || entries.isEmpty()) {
            return null;
        }

        return entries.get(0);
    }

    /**
     * Expands and shows all entries of the default group.
     *
     * @should do nothing if tree has not been generated
     */
    public void expandAll() {
        logger.trace("expandAll");
        List<ArchiveEntry> entries = entryMap.get(DEFAULT_GROUP);
        if (entries == null) {
            return;
        }
        for (ArchiveEntry tcElem : entries) {
            entryVisiblilityMap.put(tcElem.getId(), true);
            if (tcElem.isHasChild()) {
                entryExpansionMap.put(tcElem.getId(), true);
            }
        }
    }

    /**
     * collapseAll.
     */
    public void collapseAll() {
        collapseAll(false);
    }

    /**
     *
     * @param collapseAllEntries If true, all invisible child children will also be collapsed
     * @should do nothing if tree has not been generated
     */
    public void collapseAll(boolean collapseAllEntries) {
        logger.trace("collapseAll");
        List<ArchiveEntry> entries = entryMap.get(DEFAULT_GROUP);
        if (entries == null) {
            return;
        }
        for (ArchiveEntry tcElem : entries) {
            if (tcElem.getHierarchyLevel() == 0) {
                entryExpansionMap.put(tcElem.getId(), false);
                entryVisiblilityMap.put(tcElem.getId(), true);
            } else {
                if (collapseAllEntries) {
                    entryExpansionMap.put(tcElem.getId(), false);
                }
                entryVisiblilityMap.put(tcElem.getId(), false);
            }
        }
    }

    
    Map<String, List<ArchiveEntry>> getEntryMap() {
        return entryMap;
    }

    /**
     * getTocElements.
     *
     * @return a list of all archive entries in the default group
     */
    public List<ArchiveEntry> getTocElements() {
        return entryMap.get(DEFAULT_GROUP);
    }

    /**
     * Gets the hierarchical tree as a flat list.
     *
     * @return List<ArchiveEntry>
     */

    public List<ArchiveEntry> getFlatEntryList() {
        if (flatEntryList == null && trueRootElement != null) {
            flatEntryList = new LinkedList<>();
            flatEntryList.addAll(trueRootElement.getAsFlatList(false));
        }

        return flatEntryList;
    }

    /**
     *
     * @param identifier node identifier to search for in the tree
     * @return the {@link ArchiveEntry} with the given identifier if it exists in the tree; null otherwise
     * @should load path to entry not yet loaded
     */
    public ArchiveEntry getEntryById(String identifier) {
        Optional<ArchiveEntry> found = findEntry(identifier, getRootElement());
        if (found.isPresent() || isTreeFullyLoaded() || trueRootElement == null || StringUtils.isBlank(identifier)) {
            return found.orElse(null);
        }

        // Entry may be in a part of the tree that is not loaded yet
        synchronized (this) {
            found = findEntry(identifier, getRootElement());
            if (found.isPresent()) {
                return found.get();
            }
            ArchiveParser parser = getEadParser();
            if (parser == null) {
                return null;
            }
            try {
                ArchiveEntry loaded = parser.loadEntryPath(trueRootElement, identifier);
                if (loaded != null) {
                    logger.trace("Loaded tree path to entry {}", identifier);
                    generate(trueRootElement);
                }
                return loaded;
            } catch (PresentationException | IndexUnreachableException e) {
                logger.error("Could not load archive entry {}: {}", identifier, e.getMessage());
                return null;
            }
        }
    }

    /**
     *
     * @param searchValue search string to match against node labels and IDs
     * @should search in not loaded nodes if tree not fully loaded
     * @should not search in index if tree fully loaded
     * @should flag search results incomplete if parser reports incomplete search
     */
    public void search(String searchValue) {
        if (getRootElement() == null) {
            logger.error("Database not loaded");
            return;
        }

        searchResultsIncomplete = false;
        if (StringUtils.isNotBlank(searchValue)) {
            // hide all elements
            getRootElement().resetFoundList();
            // search in all/some metadata fields of all elements?

            // for now: search only labels
            searchInNode(getRootElement(), searchValue, !isTreeFullyLoaded());

            // fill flatList with displayable fields
            flatEntryList = getRootElement().getSearchList();
        } else {
            resetSearch();
        }
    }

    /**
     * Recursively searches for searchValue in the given node and its descendants.
     *
     * @param node archive tree node to search within
     * @param searchValue Search terms
     * @param searchInNotLoadedNodes if true, triggers a Solr search to load not yet parsed child nodes
     */
    void searchInNode(ArchiveEntry node, String searchValue, boolean searchInNotLoadedNodes) {
        if (searchInNotLoadedNodes) {
            // Do a Solr search and load subtrees of found nodes
            ArchiveParser parser = getEadParser();
            if (parser != null) {
                UnparsedNodeSearchResult result = parser.searchInUnparsedNodes(node, searchValue);
                searchResultsIncomplete = result.incomplete();
                if (result.nodesLoaded()) {
                    update(node.getRootNode());
                    logger.trace("New nodes were loaded during the search, updating tree...");
                }
            }
        }
        if (node.getId() != null && node.getId().equals(searchValue)) {
            // ID match
            node.markAsFound(true);
        } else if (node.getLabel() != null && node.getLabel().toLowerCase().contains(searchValue.toLowerCase())) {
            // mark element + all parents as displayable
            node.markAsFound(true);
        }
        if (node.getSubEntryList() != null) {
            for (ArchiveEntry child : node.getSubEntryList()) {
                searchInNode(child, searchValue, false);
            }
        }
    }

    /**
     * Return this node if it has the given identifier or the first of its descendants with the identifier.
     *
     * @param identifier node identifier to find
     * @param node archive tree node to start searching from
     * @return Optional<ArchiveEntry>
     */
    private Optional<ArchiveEntry> findEntry(String identifier, ArchiveEntry node) {
        // node may be null (getRootElement() can return null); guard to avoid a NullPointerException (java:S2259)
        if (node != null && StringUtils.isNotBlank(identifier)) {
            if (identifier.equals(node.getId())) {
                return Optional.of(node);
            }
            if (node.getSubEntryList() != null) {
                for (ArchiveEntry child : node.getSubEntryList()) {
                    Optional<ArchiveEntry> find = findEntry(identifier, child);
                    if (find.isPresent()) {
                        return find;
                    }
                }
            }
        }

        return Optional.empty();
    }

    public void resetSearch() {
        trueRootElement.resetFoundList();
        flatEntryList = null;
    }

    public boolean isTreeFullyLoaded() {
        return treeFullyLoaded;
    }

    /**
     * @return true if the last search was too broad to load all matching nodes; false otherwise
     */
    public boolean isSearchResultsIncomplete() {
        return searchResultsIncomplete;
    }

    /**
     *
     * @return Parser used for loading nodes on demand
     */
    ArchiveParser getEadParser() {
        if (eadParser == null) {
            return DataManager.getInstance().getArchiveManager().getEadParser();
        }
        return eadParser;
    }

    /**
     *
     * @param eadParser Parser to use for loading nodes on demand
     */
    void setEadParser(ArchiveParser eadParser) {
        this.eadParser = eadParser;
    }

    /**
     * 
     * @param entry archive entry to check visibility for
     * @return true if given entry is currently visible; false otherwise
     */
    public boolean isEntryVisible(ArchiveEntry entry) {
        if (entry == null) {
            return false;
        }

        return entryVisiblilityMap.get(entry.getId()) != null && entryVisiblilityMap.get(entry.getId());
    }

    /**
     * 
     * @param entry archive entry to check expansion state for
     * @return true if given entry is currently expanded; false otherwise
     */
    public boolean isEntryExpanded(ArchiveEntry entry) {
        if (entry == null) {
            return false;
        }

        return entryExpansionMap.get(entry.getId()) != null && entryExpansionMap.get(entry.getId());
    }

    /**
     * Expands this entry and sets all sub-entries visible if their immediate parent is expanded.
     * 
     * @param entry archive entry to expand
     * @should add loaded children to entry list
     * @should add children loaded via another tree to entry list
     */
    public void expandEntry(ArchiveEntry entry) {
        // logger.trace("expand: {}", label); //NOSONAR Debug
        if (!entry.isHasChildren()) {
            return;
        }

        if (!entry.isChildrenLoaded()) {
            logger.trace("Loading children for entry: {}", entry.getLabel());
            ArchiveParser parser = getEadParser();
            try {
                if (parser != null) {
                    parser.loadChildren(entry);
                }
            } catch (PresentationException | IndexUnreachableException e) {
                logger.error(e.getMessage());
            }
        }
        // Children may have been loaded just now or via another tree instance sharing this node
        if (entry.getSubEntryList() != null && !entry.getSubEntryList().isEmpty() && !isChildrenInView(entry) && trueRootElement != null) {
            logger.trace("Regenerating tree to include children of entry: {}", entry.getLabel());
            generate(trueRootElement);
        }

        entryExpansionMap.put(entry.getId(), true);
        setEntryChildrenVisibility(entry, true);
    }

    /**
     * Collapses this entry and hides all sub-entries.
     * 
     * @param entry archive entry to collapse
     */
    public void collapseEntry(ArchiveEntry entry) {
        // logger.trace("collapse: {}", id); //NOSONAR Debug
        if (!entry.isHasChildren()) {
            return;
        }

        entryExpansionMap.put(entry.getId(), false);
        setEntryChildrenVisibility(entry, false);
    }

    /**
     * @param entry archive entry whose children visibility is to be set
     * @param visible true to make children visible; false to hide them
     */
    void setEntryChildrenVisibility(ArchiveEntry entry, boolean visible) {
        if (!entry.isHasChildren()) {
            return;
        }

        for (ArchiveEntry sub : entry.getSubEntryList()) {
            entryVisiblilityMap.put(sub.getId(), visible);
            if (isEntryExpanded(sub) && sub.isHasChildren()) {
                setEntryChildrenVisibility(sub, visible);
            }
        }
    }

    /**
     * Expands and sets visible all ancestors of this node and expands siblings of this node.
     * 
     * @param entry archive entry whose ancestors are to be expanded
     */
    public void expandUpEntry(ArchiveEntry entry) {
        if (entry.getParentNode() == null) {
            return;
        }

        entryVisiblilityMap.put(entry.getParentNode().getId(), true);
        expandEntry(entry.getParentNode());
        expandUpEntry(entry.getParentNode());
    }
}
