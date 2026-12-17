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

import java.io.IOException;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.http.client.ClientProtocolException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.ArchiveConnectionException;
import io.goobi.viewer.exceptions.HTTPException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Loads and holds archive tree models. This class should have an application wide scope
 *
 * @author Florian Alpers
 */
public class ArchiveManager implements Serializable {

    private static final long serialVersionUID = -2417652614144759711L;

    private static final Logger logger = LogManager.getLogger(ArchiveManager.class);

    /** Number of linked records checked per query when looking for the neighbors of an archive node. */
    private static final int NEIGHBOR_SCAN_PAGE_SIZE = 100;
    /** Maximum number of linked record pages checked when looking for the neighbors of an archive node. */
    private static final int NEIGHBOR_SCAN_MAX_PAGES = 10;
    /** Maximum number of record identifiers per query when checking linked records; stays below the Solr boolean clause limit. */
    static final int LISTABLE_RECORDS_PER_QUERY = 500;

    private final ArchiveParser eadParser;

    private DatabaseState databaseState = DatabaseState.NOT_INITIALIZED;

    // volatile so that the map initArchives() publishes is visible to the request threads reading it; the map is
    // replaced as a whole instead of being locked, because initArchives() performs blocking Solr queries
    private volatile Map<ArchiveResource, ArchiveTree> archives = new HashMap<>(); //NOSONAR S3077: whole-map swap, see comment above

    private Map<String, NodeType> nodeTypes;

    public enum DatabaseState {
        /**
         * State before the first query to the server.
         */
        NOT_INITIALIZED,
        /**
         * Archive names are queried from the server.
         */
        ARCHIVES_LOADED,
        /**
         * State only applicable to a single database if it was successfully loaded into memory.
         */
        ARCHIVE_TREE_LOADED,
        /**
         * Url call not returned.
         */
        ERROR_NOT_REACHABLE;
    }

    
    public ArchiveManager() {
        ArchiveParser parser = null;
        try {
            parser = new SolrEADParser();
            initArchives(parser);
            this.databaseState = DatabaseState.ARCHIVES_LOADED;
        } catch (PresentationException | IndexUnreachableException | IOException | HTTPException e) {
            logger.error("Failed to retrieve database names from Solr: {}", e.toString());
            this.databaseState = DatabaseState.ERROR_NOT_REACHABLE;
        }
        this.eadParser = parser;
        getUpdatedNodeTypes();
    }

    /**
     * Creates a new unit tests instance.
     * 
     * @param eadParser archive parser used for loading and querying EAD data
     */
    ArchiveManager(ArchiveParser eadParser) {
        try {
            initArchives(eadParser);
            this.databaseState = DatabaseState.ARCHIVES_LOADED;
        } catch (IOException | HTTPException | PresentationException | IndexUnreachableException e) {
            logger.error("Failed to retrieve database names from '{}': {}", eadParser, e.toString());
            this.databaseState = DatabaseState.ERROR_NOT_REACHABLE;
        }
        this.eadParser = eadParser;
        getUpdatedNodeTypes();
    }

    /**
     * Queries the list of databases from the server and updated the internal database list from it.
     *
     * @param eadParser archive parser used to retrieve the list of available databases
     * @return true if the internal list of databases was updated, either because a database was outdated, didn't exist before or doesn't exist
     *         anymore
     * @throws ClientProtocolException if an HTTP protocol error occurs
     * @throws IOException if an I/O error occurs
     * @throws HTTPException if the HTTP request returns an error response
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private boolean initArchives(ArchiveParser eadParser) throws IOException, HTTPException, PresentationException, IndexUnreachableException {
        logger.trace("initArchives");
        if (eadParser == null) {
            logger.error("eadParser is null; cannot init archives");
            return false;
        }
        //initialize archives with 'null' archive tree values
        // Work on a copy of the currently published map and assign the result to the field only once it is complete.
        // Emptying the field first left every concurrent reader without any archive for the duration of the
        // getPossibleDatabases() query below, so getArchive() returned null for archives that were in fact loaded.
        Map<ArchiveResource, ArchiveTree> cachedDatabases = new HashMap<>(this.archives);
        Map<ArchiveResource, ArchiveTree> updatedArchives = new HashMap<>();
        boolean updated = false;
        for (ArchiveResource db : eadParser.getPossibleDatabases()) {
            if (db == null) {
                continue;
            }
            ArchiveResource cachedResource =
                    cachedDatabases.keySet().stream().filter(res -> res.getResourceId().equals(db.getResourceId())).findAny().orElse(null);
            if (cachedResource == null) {
                logger.trace("Archive '{}' is new.", db.getResourceId());
                updatedArchives.put(db, null);
                updated = true;
            } else if (isOutdated(cachedResource, db)) {
                logger.trace("Archive '{}' is outdated, (re)loading...", db.getResourceId());
                updatedArchives.put(db, null);
                updated = true;
            } else {
                // The tree may still be null if nobody has opened the archive yet; that is no change
                updatedArchives.put(cachedResource, cachedDatabases.get(cachedResource));
                cachedDatabases.remove(cachedResource);
            }
        }
        this.archives = updatedArchives;
        // cached databases that are included in the response are removed from the cachedDatabases list.
        // If it is still not empty at this point, databases were removed
        updated = updated || !cachedDatabases.isEmpty();
        logger.trace("initArchives END");
        return updated;
    }

    /**
     * 
     * @param cachedResource Resource to check
     * @param currentResource Resource to check against
     * @return true if cached resource is out of date; false otherwise
     */
    private static boolean isOutdated(ArchiveResource cachedResource, ArchiveResource currentResource) {
        if (cachedResource == null) {
            return true;
        } else if (currentResource == null) {
            return true;
        } else {
            logger.trace("Loaded resource date ({}): {}", currentResource.getResourceId(), currentResource.getModifiedDate());
            logger.trace("Cached resource date ({}): {}", cachedResource.getResourceId(), cachedResource.getModifiedDate());
            return currentResource.getModifiedDate().isAfter(cachedResource.getModifiedDate());
        }
    }

    /**
     * 
     * @param resourceId identifier of the archive resource to load
     * @return {@link ArchiveTree}
     * @throws IllegalStateException if called in an invalid state
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should update database
     */
    public ArchiveTree getArchiveTree(String resourceId) throws IllegalStateException, PresentationException, IndexUnreachableException {
        logger.trace("getArchiveTree: {}", resourceId);
        ArchiveResource resource = getArchive(resourceId);
        this.initializeArchiveTree(resource);
        return this.archives.get(resource);
    }

    /**
     * 
     * @param archiveName name of the archive resource to look up
     * @return ArchiveResource
     */
    public ArchiveResource getArchiveResource(String archiveName) {
        return this.archives.keySet().stream().filter(db -> db.getResourceId().equals(archiveName)).findAny().orElse(null);
    }

    /**
     * Returns the node type configured for the given name. If no node type is configured for the name, then the default node type - indicated by the
     * <code>default="true"</code> attribute - is used
     * 
     * @param name node type name to look up in the configuration
     * @return {@link NodeType}
     * @should return collection for given input
     */
    public NodeType getNodeType(String name) {
        return this.nodeTypes.computeIfAbsent(name, n -> {
            Pair<String, String> defaultValue = DataManager.getInstance().getConfiguration().getDefaultArchiveNodeType();
            return new NodeType(defaultValue.getLeft(), defaultValue.getRight());
        });
    }

    /**
     * If only one archive database exists and database status is {@link DatabaseState#ARCHIVES_LOADED}, redirect to the matching url.
     * 
     * @return {@code Optional<ArchiveResource>}
     */
    public Optional<ArchiveResource> getOnlyDatabaseResource() {
        if (this.databaseState == DatabaseState.ARCHIVES_LOADED && this.archives.size() == 1) {
            return this.archives.keySet().stream().findFirst();
        }

        return Optional.empty();
    }

    /**
     * Resolves the archive containing the given entry and loads its tree, unless the archive is shown as catalog view: that view never displays the
     * tree, and catalogs can hold around a million entries.
     *
     * @param identifier EAD node ID used to locate the containing archive
     * @return ArchiveResource
     * @throws IllegalStateException if called in an invalid state
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should resolve the archive without loading its tree when it is shown as catalog
     */
    public ArchiveResource loadArchiveForEntry(String identifier) throws IllegalStateException, PresentationException, IndexUnreachableException {
        ArchiveResource resource = getArchiveForEntrySolr(identifier);
        if (resource == null || !isCatalogView(resource)) {
            this.initializeArchiveTree(resource);
        }
        return resource;
    }

    boolean isCatalogView(ArchiveResource resource) {
        return DataManager.getInstance().getCardCatalogManager().getCatalogType(resource.getResourceId()).isPresent();
    }

    /**
     * 
     * @param resource archive resource the entry belongs to
     * @param entryIdentifier identifier of the selected archive entry
     * @return Constructed URL
     */
    public String getArchiveUrl(ArchiveResource resource, String entryIdentifier) {
        if (resource == null || StringUtils.isBlank(entryIdentifier)) {
            return "archives/";
        }

        return "archives/{filename}/?selected={identifier}#selected"
                .replace("{filename}", resource.getResourceId())
                .replace("{identifier}", entryIdentifier);
    }

    public DatabaseState getDatabaseState() {
        return databaseState;
    }

    /**
     * 
     * @return {@code List<ArchiveResource>}
     * @should return 2 for given input
     */
    public List<ArchiveResource> getDatabases() {
        List<ArchiveResource> databases = new ArrayList<>(this.archives.keySet());
        databases.sort((db1, db2) -> db1.toString().compareTo(db2.toString()));
        return databases;
    }

    /**
     * In the list of archive document search hits, find the id of the entry just before the given one.
     *
     * @param entryId EAD node ID for which neighbours are to be found
     * @return the neighboring entry id if it exists
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should return neighbors correctly
     * @should return pair of optional neighbor IDs with empty optional when no neighbor exists
     */
    public static Pair<Optional<String>, Optional<String>> findIndexedNeighbours(String entryId)
            throws PresentationException, IndexUnreachableException {
        if (entryId == null) {
            throw new IllegalArgumentException("entryId may not be null");
        }

        // Determine main archive PI for the given node ID
        String query1 = "+" + QueryInput.phrase(SolrConstants.EAD_NODE_ID, entryId) + " +" + SolrConstants.DOCTYPE + ":" + DocType.ARCHIVE.name();
        SolrDocument archiveRootDoc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                .getFirstDoc(query1, Collections.singletonList(SolrConstants.PI_TOPSTRUCT));
        if (archiveRootDoc == null) {
            logger.trace("No indexed EAD parent archive found");
            return Pair.of(Optional.empty(), Optional.empty());
        }

        String archivePi = SolrTools.getSingleFieldStringValue(archiveRootDoc, SolrConstants.PI_TOPSTRUCT);
        Optional<String> prev = Optional.ofNullable(findLinkedRecordNeighbor(archivePi, entryId, false));
        Optional<String> next = Optional.ofNullable(findLinkedRecordNeighbor(archivePi, entryId, true));

        return Pair.of(prev, next);
    }

    /**
     * Finds the record linked to a node of the given archive whose EAD_NODE_ID directly precedes or follows the given node ID. Linked records are
     * scanned in EAD_NODE_ID order in pages of {@link #NEIGHBOR_SCAN_PAGE_SIZE}; records linked to nodes of other archives are skipped. The
     * scan stops after {@link #NEIGHBOR_SCAN_MAX_PAGES} pages.
     *
     * @param archivePi PI of the archive
     * @param entryId EAD node ID of the current entry
     * @param following If true, look for the next record; otherwise for the previous one
     * @return PI of the neighboring record; null if none found
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should find no neighbor without error for node IDs with query syntax characters
     */
    static String findLinkedRecordNeighbor(String archivePi, String entryId, boolean following)
            throws PresentationException, IndexUnreachableException {
        if (StringUtils.containsAny(entryId, '"', '\\')) {
            // Range bounds may not contain escapes, so such a node ID cannot bound the scan
            return null;
        }
        // Inside quotation marks only quotation marks and backslashes would need escapes, and range bounds may not carry any
        String quotedEntryId = "\"" + entryId + "\"";
        String range = following ? "[" + quotedEntryId + " TO *]" : "[* TO " + quotedEntryId + "]";
        // Require a PI to restrict the hits to top-level records: sub-structure DOCSTRCT elements carry
        // EAD_NODE_ID but no PI, are not navigable targets, and would otherwise produce a null PI below.
        String query = "+" + SolrConstants.PI + ":* +" + SolrConstants.DOCTYPE + ":" + DocType.DOCSTRCT.name() + " +" + SolrConstants.EAD_NODE_ID
                + ":" + range + " -" + SolrConstants.EAD_NODE_ID + ":" + quotedEntryId;
        List<StringPair> sortFields = Collections.singletonList(new StringPair(SolrConstants.EAD_NODE_ID, following ? "asc" : "desc"));
        for (int page = 0; page < NEIGHBOR_SCAN_MAX_PAGES; page++) {
            SolrDocumentList linkedRecordDocs = IndexAccess.filtered()
                    .search(query, page * NEIGHBOR_SCAN_PAGE_SIZE, NEIGHBOR_SCAN_PAGE_SIZE, sortFields, null,
                            Arrays.asList(SolrConstants.PI, SolrConstants.EAD_NODE_ID))
                    .getResults();
            if (linkedRecordDocs.isEmpty()) {
                return null;
            }

            // Determine which of the linked nodes belong to the relevant archive
            Set<String> nodeIds = linkedRecordDocs.stream()
                    .map(doc -> SolrTools.getSingleFieldStringValue(doc, SolrConstants.EAD_NODE_ID))
                    .filter(StringUtils::isNotEmpty)
                    .collect(Collectors.toSet());
            String archiveNodesQuery = "+" + SolrConstants.DOCTYPE + ":" + DocType.ARCHIVE.name() + " +" + SolrConstants.PI_TOPSTRUCT + ":"
                    + quote(archivePi) + " +" + SolrConstants.EAD_NODE_ID + ":("
                    + nodeIds.stream().map(ArchiveManager::quote).collect(Collectors.joining(" ")) + ")";
            // Archive nodes are displayed with their own privilege; here they only decide which linked records belong to the archive
            Set<String> archiveNodeIds = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                    .search(archiveNodesQuery, nodeIds.size(), null, Collections.singletonList(SolrConstants.EAD_NODE_ID))
                    .stream()
                    .map(doc -> SolrTools.getSingleFieldStringValue(doc, SolrConstants.EAD_NODE_ID))
                    .collect(Collectors.toSet());

            for (SolrDocument doc : linkedRecordDocs) {
                String pi = SolrTools.getSingleFieldStringValue(doc, SolrConstants.PI);
                if (pi != null && archiveNodeIds.contains(SolrTools.getSingleFieldStringValue(doc, SolrConstants.EAD_NODE_ID))) {
                    return pi;
                }
            }
            if (linkedRecordDocs.size() < NEIGHBOR_SCAN_PAGE_SIZE) {
                return null;
            }
        }
        logger.debug("No neighbor of archive node {} found within the first {} linked records.", entryId,
                NEIGHBOR_SCAN_MAX_PAGES * NEIGHBOR_SCAN_PAGE_SIZE);

        return null;
    }

    /**
     * Returns those of the given record identifiers whose records the given index access returns, i.e. that its caller may list. The identifiers
     * are queried in batches of {@link #LISTABLE_RECORDS_PER_QUERY}, so a typical page of archive entries needs a single query.
     *
     * @param pis record identifiers; blank values are ignored
     * @param indexAccess index access of the caller
     * @return listable record identifiers
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should return only listable record identifiers
     * @should query identifiers in batches
     */
    public static Set<String> findListableRecordPis(Collection<String> pis, IndexAccess indexAccess)
            throws PresentationException, IndexUnreachableException {
        List<String> distinctPis = pis.stream().filter(StringUtils::isNotBlank).distinct().toList();
        Set<String> ret = new HashSet<>();
        for (int start = 0; start < distinctPis.size(); start += LISTABLE_RECORDS_PER_QUERY) {
            List<String> batch = distinctPis.subList(start, Math.min(start + LISTABLE_RECORDS_PER_QUERY, distinctPis.size()));
            String query = "+" + SolrConstants.PI + ":(" + batch.stream().map(ArchiveManager::quote).collect(Collectors.joining(" ")) + ")";
            for (SolrDocument doc : indexAccess.search(query, batch.size(), null, Collections.singletonList(SolrConstants.PI))) {
                String pi = SolrTools.getSingleFieldStringValue(doc, SolrConstants.PI);
                if (pi != null) {
                    ret.add(pi);
                }
            }
        }
        return ret;
    }

    /**
     * @param value Value to quote
     * @return Given value escaped and wrapped in double quotes for use in a Solr query
     */
    private static String quote(String value) {
        return "\"" + ClientUtils.escapeQueryChars(value) + "\"";
    }

    /**
     * Returns the entry hierarchy from the root down to the entry with the given identifier.
     *
     * @param resource archive resource whose tree is searched
     * @param identifier Entry identifier
     * @return List of entries An empty list if the identified node has no ancestors or doesn't exist
     */
    public List<ArchiveEntry> getArchiveHierarchyForIdentifier(ArchiveResource resource, String identifier) {
        if (StringUtils.isEmpty(identifier)) {
            return Collections.emptyList();
        } else if (resource == null) {
            logger.error("Archive not loaded");
            return Collections.emptyList();
        }

        ArchiveTree tree = archives.get(resource);
        if (tree != null) {
            ArchiveEntry entry = tree.getEntryById(identifier);
            ArchiveEntry trueRoot = getTrueRoot(archives.get(resource));
            if (entry == null) {
                if (trueRoot == null) {
                    return Collections.emptyList();
                }
                return Collections.singletonList(trueRoot);
            } else if (trueRoot != null && (trueRoot.equals(entry) || trueRoot.equals(entry.getParentNode()))) {
                return Collections.singletonList(entry);
            } else {
                return entry.getAncestors(false).stream().skip(1).toList();
            }
        }

        return Collections.emptyList();
    }

    /**
     * Returns the loaded archive with the given resource ID.
     *
     * @param resourceId the resource identifier of the archive to look up
     * @return the matching {@link ArchiveResource}, or null if not found or resourceId is blank
     * @should add new archive
     * @should remove archive
     */
    public ArchiveResource getArchive(String resourceId) {
        logger.trace("getArchive: {}", resourceId);
        if (StringUtils.isNotBlank(resourceId)) {
            return this.archives.keySet()
                    .stream()
                    .filter(a -> a.getResourceId().equals(resourceId))
                    .findAny()
                    .orElse(null);
        }

        return null;
    }

    /**
     * 
     * @param identifier EAD node ID
     * @return {@link ArchiveResource}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private ArchiveResource getArchiveForEntrySolr(String identifier) throws PresentationException, IndexUnreachableException {
        // logger.trace("getArchiveForEntrySolr: {}", identifier); //NOSONAR Debug
        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                .getFirstDoc("+" + QueryInput.phrase(SolrConstants.EAD_NODE_ID, identifier) + " +" + SolrConstants.DOCTYPE + ":"
                        + DocType.ARCHIVE.name(),
                        Collections.singletonList(SolrConstants.PI_TOPSTRUCT));
        if (doc != null) {
            String pi = SolrTools.getSingleFieldStringValue(doc, SolrConstants.PI_TOPSTRUCT);
            return getArchive(pi);
        }

        return null;
    }

    /**
     * @param tree archive tree from which the root element is retrieved
     * @return actual root element of the document, even if it's not in the displayed tree
     */
    private static ArchiveEntry getTrueRoot(ArchiveTree tree) {
        if (tree == null) {
            return null;
        }

        return tree.getRootElement();
    }

    /**
     * 
     * @param resource {@link ArchiveResource} to initialize
     * @throws IllegalStateException if called in an invalid state
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private void initializeArchiveTree(final ArchiveResource resource)
            throws IllegalStateException, PresentationException, IndexUnreachableException {
        logger.trace("initializeArchiveTree: {}", resource);
        if (resource != null) {
            try {
                ArchiveResource useResource = resource;
                boolean reload = false;
                if (this.archives.get(useResource) == null) {
                    logger.trace("Archive {} is not yet loaded, loading...", useResource.getResourceName());
                    reload = true;

                } else {
                    ArchiveResource updatedResource = isOutdated(useResource);
                    if (updatedResource != null) {
                        logger.trace("Archive {} is outdated, reloading...", useResource.getResourceName());
                        // logger.trace(updatedResource.getModifiedDate());
                        reload = true;
                        useResource = updatedResource;
                    }
                }
                if (reload) {
                    ArchiveTree archiveTree = loadDatabase(eadParser, useResource);
                    if (archiveTree != null) {
                        logger.trace("Tree generated");
                        this.archives.put(useResource, archiveTree);
                    }

                }
            } catch (IOException | HTTPException e) {
                this.databaseState = DatabaseState.ERROR_NOT_REACHABLE;
                throw new ArchiveConnectionException("Error retrieving database {}", resource.toString(), e);
            }
        }
    }

    /**
     * Check if the given resource is outdated compared to the last updated date from the server.
     *
     * @param resource currently cached archive resource to check for staleness
     * @return Updated resource, if newer than given; null otherwise
     * @throws IOException if the the database server is not reachable
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private ArchiveResource isOutdated(ArchiveResource resource) throws IOException, PresentationException, IndexUnreachableException {
        logger.trace("isOutdated: {}", resource.getResourceId());
        try {
            List<ArchiveResource> resources = this.eadParser.getPossibleDatabases();
            ArchiveResource externalResource =
                    resources.stream().filter(extResource -> extResource.getResourceId().equals(resource.getResourceId())).findAny().orElse(null);
            if (externalResource != null) {
                if (isOutdated(resource, externalResource)) {
                    return externalResource;
                }
                return null;
            }
            throw new PresentationException("Resource " + resource.toString() + " not found on server " + this.eadParser.getUrl());
        } catch (HTTPException e) {
            throw new IOException("Solr server cannot be reached: " + e.toString());
        }
    }

    /**
     * 
     * @param eadParser archive parser used to load the EAD data
     * @param archive archive resource to load into a tree
     * @return {@link ArchiveTree}
     * @throws IllegalStateException if called in an invalid state
     * @throws IOException if an I/O error occurs
     * @throws HTTPException if the HTTP request returns an error response
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should update linked records before building the tree
     */
    ArchiveTree loadDatabase(ArchiveParser eadParser, ArchiveResource archive)
            throws IllegalStateException, IOException, HTTPException, PresentationException, IndexUnreachableException {
        eadParser.updateAssociatedRecordMapIfChanged();
        ArchiveEntry rootElement = eadParser.loadDatabase(archive, DataManager.getInstance().getConfiguration().getArchivesLazyLoadingThreshold());
        if (rootElement != null) {
            logger.info("Loaded EAD database: {}", archive);
            return loadTree(rootElement);
        }

        logger.error("Failed to load EAD database: {}", archive);
        return null;
    }

    /**
     * 
     * @param rootElement root archive entry used to initialise the tree
     * @return {@link ArchiveTree}
     * @should load tree correctly
     */
    static ArchiveTree loadTree(ArchiveEntry rootElement) {
        logger.trace("loadTree: {}", rootElement); //NOSONAR Debug
        ArchiveTree ret = new ArchiveTree();
        ret.update(rootElement);

        return ret;
    }

    /**
     * Reloads nodeTyps from the config.
     * 
     * @return this.nodeTypes
     */
    public Map<String, NodeType> getUpdatedNodeTypes() {
        this.nodeTypes = loadNodeTypes(DataManager.getInstance().getConfiguration().getArchiveNodeTypes());
        return nodeTypes;
    }

    /**
     * 
     * @param archiveNodeTypes map of node type names to icon values from the configuration
     * @return {@code Map<String, NodeType>}
     */
    private static Map<String, NodeType> loadNodeTypes(Map<String, String> archiveNodeTypes) {
        if (archiveNodeTypes != null) {
            Map<String, NodeType> ret = HashMap.newHashMap(archiveNodeTypes.size());
            for (Entry<String, String> entry : archiveNodeTypes.entrySet()) {
                ret.put(entry.getKey(), new NodeType(entry.getKey(), entry.getValue()));
            }

            return ret;
        }

        return Collections.emptyMap();
    }

    /**
     * Checks the list of ead archives for updates. An update occurs if either the "lastModifiedDate" of an archive has changed since the last
     * request, or if an archive was added or removed. The records linked to archive nodes are only loaded when an archive tree is built.
     *
     * @should keep already loaded archives resolvable while the archive list is reloaded
     * @should not load linked records
     * @should reset error state after a successful reload without changes
     */
    public void updateArchiveList() {
        logger.trace("updateArchiveList"); //NOSONAR Debug
        try {
            this.initArchives(eadParser);
            if (eadParser != null) {
                // The archive list was read successfully, so the index is reachable again, even if no archive changed
                this.databaseState = DatabaseState.ARCHIVES_LOADED;
            }
        } catch (IOException | HTTPException e) {
            logger.error("Failed to retrieve database names from '{}': {}", eadParser != null ? eadParser.getUrl() : "null", e.toString());
            this.databaseState = DatabaseState.ERROR_NOT_REACHABLE;
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Failed to retrieve archives from SOLR: {}", e.toString());
            this.databaseState = DatabaseState.ERROR_NOT_REACHABLE;
        }
    }

    /**
     * Removes archives from the loaded archives map if their resourceId matches any in the given list.
     * 
     * @param resourceIds List of archive resource IDs to remove
     * @return Number of removed archives
     */
    public int unloadArchives(Set<String> resourceIds) {
        Set<ArchiveResource> toRemove = HashSet.newHashSet(resourceIds.size());
        for (ArchiveResource archiveResource : this.archives.keySet()) {
            if (resourceIds.contains(archiveResource.getResourceId())) {
                toRemove.add(archiveResource);
                logger.debug("Unloading archive {}", archiveResource.getResourceId());
            }
        }

        for (ArchiveResource archiveResource : toRemove) {
            this.archives.remove(archiveResource);
        }

        return toRemove.size();
    }

    public boolean isInErrorState() {
        return this.databaseState == DatabaseState.ERROR_NOT_REACHABLE;
    }

    
    public ArchiveParser getEadParser() {
        return eadParser;
    }
}