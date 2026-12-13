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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.lang3.tuple.Pair;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

class ArchiveManagerIT extends AbstractSolrEnabledTest {

    SolrEADParser eadParser;
    List<ArchiveResource> possibleDatabases;

    @BeforeEach
    void before() {
        try {
            SolrEADParser tempParser = new SolrEADParser();
            tempParser.updateAssociatedRecordMap();
            List<ArchiveResource> tempDatabases = tempParser.getPossibleDatabases();
            if (!tempDatabases.isEmpty()) {
                ArchiveEntry root =
                        tempParser.loadDatabase(tempDatabases.get(0), DataManager.getInstance().getConfiguration().getArchivesLazyLoadingThreshold());

                possibleDatabases = new ArrayList<>();
                possibleDatabases.add(new ArchiveResource("resource 1", "r1",
                        ZonedDateTime.of(2000, 1, 1, 1, 1, 1, 1, ZoneOffset.systemDefault()).format(ArchiveResource.DATE_TIME_FORMATTER), "10"));
                possibleDatabases
                        .add(new ArchiveResource("resource 2", "r2", ZonedDateTime.now().format(ArchiveResource.DATE_TIME_FORMATTER), "10"));

                eadParser = new SolrEADParser() {

                    private static final long serialVersionUID = 1L;

                    @Override
                    public List<ArchiveResource> getPossibleDatabases() {
                        return possibleDatabases;
                    }

                    @Override
                    public ArchiveEntry loadDatabase(ArchiveResource database, int lazyLoadingThreshold) {
                        return root;
                    }
                };
            }
        } catch (PresentationException | IndexUnreachableException e) {
            fail(e.toString());
        }
    }

    /**
     * @verifies return 2 for given input
     * @see ArchiveManager#getDatabases()
     */
    @Test
    void getDatabases_shouldReturn2ForGivenInput() {
        ArchiveManager archiveManager = new ArchiveManager(eadParser);
        assertEquals(2, archiveManager.getDatabases().size());
    }

    /**
     * @verifies return collection for given input
     * @see ArchiveManager#getNodeType(String)
     */
    @Test
    void getNodeType_shouldReturnCollectionForGivenInput() {
        ArchiveManager archiveManager = new ArchiveManager(eadParser);
        assertEquals("collection", archiveManager.getNodeType("collection").getName());
        assertEquals("folder", archiveManager.getNodeType("folder").getName());
        assertEquals("folder", archiveManager.getNodeType("notmapped").getName());
        assertEquals("folder", archiveManager.getNodeType("").getName());
        assertEquals("folder", archiveManager.getNodeType(null).getName());
        assertEquals("folder-open", archiveManager.getNodeType(null).getIcon());
        assertEquals("video", archiveManager.getNodeType("video").getIcon());
        assertEquals("video", archiveManager.getNodeType("video").getName());
    }

    /**
     * @verifies return archive tree for known resource ids
     * @see ArchiveManager#getArchiveTree(String)
     */
    @Test
    void getArchiveTree_shouldReturnArchiveTreeForKnownResourceIds() throws Exception {
        {
            ArchiveManager archiveManager = Mockito.spy(new ArchiveManager(eadParser));
            ArchiveTree tree = archiveManager.getArchiveTree("r1");
            assertNotNull(tree);
        }
        {
            ArchiveManager archiveManager = Mockito.spy(new ArchiveManager(eadParser));
            ArchiveTree tree = archiveManager.getArchiveTree("r2");
            assertNotNull(tree);
        }
        {
            ArchiveManager archiveManager = Mockito.spy(new ArchiveManager(eadParser));
            ArchiveTree tree = archiveManager.getArchiveTree("r3");
            assertNull(tree);
        }
    }

    /**
     * @verifies update database
     * @see ArchiveManager#getArchiveTree(String)
     */
    @Test
    void getArchiveTree_shouldUpdateDatabase() throws Exception {
        ArchiveManager archiveManager = Mockito.spy(new ArchiveManager(eadParser));
        archiveManager.getArchiveTree("r1");
        archiveManager.getArchiveTree("r1");
        Mockito.verify(archiveManager, Mockito.times(1)).loadDatabase(Mockito.any(), Mockito.any());
    }

    /**
     * @verifies resolve the archive without loading its tree when it is shown as catalog
     * @see ArchiveManager#loadArchiveForEntry(String)
     */
    @Test
    void loadArchiveForEntry_shouldResolveTheArchiveWithoutLoadingItsTreeWhenItIsShownAsCatalog() throws Exception {
        String entryId = "A91x36057394742965620181205135958381";
        var doc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc("+EAD_NODE_ID:\"" + entryId + "\" +DOCTYPE:ARCHIVE", List.of("PI_TOPSTRUCT"));
        String pi = String.valueOf(doc.getFirstValue("PI_TOPSTRUCT"));
        possibleDatabases.add(new ArchiveResource("catalog", pi, ZonedDateTime.now().format(ArchiveResource.DATE_TIME_FORMATTER), "10"));
        ArchiveManager archiveManager = Mockito.spy(new ArchiveManager(eadParser));
        Mockito.doReturn(true).when(archiveManager).isCatalogView(Mockito.any());

        assertEquals(pi, archiveManager.loadArchiveForEntry(entryId).getResourceId());
        Mockito.verify(archiveManager, Mockito.never()).loadDatabase(Mockito.any(), Mockito.any());

        Mockito.doReturn(false).when(archiveManager).isCatalogView(Mockito.any());
        assertEquals(pi, archiveManager.loadArchiveForEntry(entryId).getResourceId());
        Mockito.verify(archiveManager, Mockito.times(1)).loadDatabase(Mockito.any(), Mockito.any());
    }

    /**
     * @verifies add new archive
     */
    @Test
    void getArchive_shouldAddNewArchive() {
        assertNotNull(possibleDatabases);
        ArchiveManager archiveManager = new ArchiveManager(eadParser);

        ArchiveResource newArchive = new ArchiveResource("resource 3", "r3",
                ZonedDateTime.of(2000, 1, 1, 1, 1, 1, 1, ZoneOffset.systemDefault()).format(ArchiveResource.DATE_TIME_FORMATTER), "10");
        possibleDatabases.add(newArchive);
        assertNull(archiveManager.getArchive("r3"));
        archiveManager.updateArchiveList();
        assertNotNull(archiveManager.getArchive("r3"));
    }

    /**
     * @verifies remove archive
     * @see ArchiveManager#getArchive(String)
     */
    @Test
    void getArchive_shouldRemoveArchive() {
        assertNotNull(possibleDatabases);
        ArchiveManager archiveManager = new ArchiveManager(eadParser);
        possibleDatabases.remove(1);
        assertNotNull(archiveManager.getArchive("r2"));
        archiveManager.updateArchiveList();
        assertNull(archiveManager.getArchive("r2"));
    }

    /**
     * @see ArchiveManager#updateArchiveList()
     * @verifies keep already loaded archives resolvable while the archive list is reloaded
     */
    @Test
    void updateArchiveList_shouldKeepAlreadyLoadedArchivesResolvableWhileTheArchiveListIsReloaded() {
        assertNotNull(possibleDatabases, "No EAD record in the index.");
        AtomicReference<ArchiveManager> managerRef = new AtomicReference<>();
        AtomicBoolean resolvableDuringReload = new AtomicBoolean();

        // getPossibleDatabases() is called from initArchives() while the archive list is being rebuilt, so querying
        // the manager from inside it observes exactly the state that concurrent request threads see during a reload
        SolrEADParser observingParser = new SolrEADParser() {

            private static final long serialVersionUID = 1L;

            @Override
            public List<ArchiveResource> getPossibleDatabases() {
                ArchiveManager manager = managerRef.get();
                if (manager != null) {
                    resolvableDuringReload.set(manager.getArchive("r1") != null);
                }
                return possibleDatabases;
            }
        };

        ArchiveManager archiveManager = new ArchiveManager(observingParser);
        assertNotNull(archiveManager.getArchive("r1"));

        managerRef.set(archiveManager);
        archiveManager.updateArchiveList();

        Assertions.assertTrue(resolvableDuringReload.get(), "Archive was not resolvable while the archive list was reloaded");
        assertNotNull(archiveManager.getArchive("r1"));
    }

    /**
     * @see ArchiveManager#updateArchiveList()
     * @verifies not load linked records
     */
    @Test
    void updateArchiveList_shouldNotLoadLinkedRecords() throws Exception {
        assertNotNull(possibleDatabases, "No EAD record in the index.");
        SolrEADParser parser = Mockito.spy(eadParser);
        ArchiveManager archiveManager = new ArchiveManager(parser);
        archiveManager.updateArchiveList();
        possibleDatabases.add(new ArchiveResource("resource 3", "r3", ZonedDateTime.now().format(ArchiveResource.DATE_TIME_FORMATTER), "10"));
        archiveManager.updateArchiveList();

        assertNotNull(archiveManager.getArchive("r3"));
        Mockito.verify(parser, Mockito.never()).updateAssociatedRecordMap();
        Mockito.verify(parser, Mockito.never()).updateAssociatedRecordMapIfChanged();
    }

    /**
     * @see ArchiveManager#updateArchiveList()
     * @verifies reset error state after a successful reload without changes
     */
    @Test
    void updateArchiveList_shouldResetErrorStateAfterASuccessfulReloadWithoutChanges() throws Exception {
        assertNotNull(possibleDatabases, "No EAD record in the index.");
        SolrEADParser parser = Mockito.spy(eadParser);
        ArchiveManager archiveManager = new ArchiveManager(parser);
        Mockito.doThrow(new IndexUnreachableException("index down")).doCallRealMethod().when(parser).getPossibleDatabases();

        archiveManager.updateArchiveList();
        Assertions.assertTrue(archiveManager.isInErrorState());

        // Same archive list as before, i.e. nothing changed
        archiveManager.updateArchiveList();
        assertEquals(ArchiveManager.DatabaseState.ARCHIVES_LOADED, archiveManager.getDatabaseState());
    }

    /**
     * @see ArchiveManager#loadDatabase(ArchiveParser,ArchiveResource)
     * @verifies update linked records before building the tree
     */
    @Test
    void loadDatabase_shouldUpdateLinkedRecordsBeforeBuildingTheTree() throws Exception {
        assertNotNull(possibleDatabases, "No EAD record in the index.");
        SolrEADParser parser = Mockito.spy(eadParser);
        ArchiveManager archiveManager = new ArchiveManager(parser);

        assertNotNull(archiveManager.loadDatabase(parser, possibleDatabases.get(0)));
        InOrder inOrder = Mockito.inOrder(parser);
        inOrder.verify(parser).updateAssociatedRecordMapIfChanged();
        inOrder.verify(parser).loadDatabase(Mockito.any(), Mockito.anyInt());
    }

    /**
     * @see ArchiveManager#loadTree(ArchiveEntry)
     * @verifies load tree correctly
     */
    @Test
    void loadTree_shouldLoadTreeCorrectly() throws Exception {
        assertNotNull(possibleDatabases, "No EAD record in the index.");
        ArchiveEntry entry =
                eadParser.loadDatabase(possibleDatabases.get(0), DataManager.getInstance().getConfiguration().getArchivesLazyLoadingThreshold());
        assertNotNull(entry);
        ArchiveTree tree = ArchiveManager.loadTree(entry);
        assertNotNull(tree);
    }

    /**
     * @verifies map legacy icon name to current icon
     * @see NodeType#NodeType(String, String)
     */
    @Test
    void NodeType_shouldMapLegacyIcon() {
        NodeType nodeType = new NodeType("legacy", "fa fa-file-video-o");
        assertEquals("video", nodeType.getIcon());
    }

    /**
     * @see ArchiveManager#findIndexedNeighbours(String)
     * @verifies return pair of optional neighbor IDs with empty optional when no neighbor exists
     */
    @Test
    void findIndexedNeighbours_shouldReturnPairOfOptionalNeighborIDsWithEmptyOptionalWhenNoNeighborExists() throws Exception {
        Pair<Optional<String>, Optional<String>> result = ArchiveManager.findIndexedNeighbours("A91x36057394742965620181205135958381");
        assertNotNull(result);
        assertEquals("A91x28075361251831020181205135958451", result.getLeft().get());
        Assertions.assertTrue(result.getRight().isEmpty());

        result = ArchiveManager.findIndexedNeighbours("A91x28075361251831020181205135958451");
        assertNotNull(result);
        Assertions.assertTrue(result.getLeft().isEmpty());
        assertEquals("A91x36057394742965620181205135958381", result.getRight().get());

    }

    /**
     * @see ArchiveManager#findLinkedRecordNeighbor(String, String, boolean)
     * @verifies find no neighbor without error for node IDs with query syntax characters
     */
    @Test
    void findLinkedRecordNeighbor_shouldFindNoNeighborWithoutErrorForNodeIdsWithQuerySyntaxCharacters() throws Exception {
        String archivePi = "Akte_Koch_-_Humboldt_Universitaet";
        // "A91x2-" sorts directly before the first linked node of the test index
        assertEquals("A91x28075361251831020181205135958451", ArchiveManager.findLinkedRecordNeighbor(archivePi, "A91x2-", true));
        Assertions.assertNull(ArchiveManager.findLinkedRecordNeighbor(archivePi, "A91x2-", false));
        Assertions.assertNull(ArchiveManager.findLinkedRecordNeighbor(archivePi, "A91x2\"", true));
        Assertions.assertNull(ArchiveManager.findLinkedRecordNeighbor(archivePi, "A91x2\\", false));
    }

    /**
     * Verifies that findIndexedNeighbours returns the correct left (previous) and right (next)
     * neighbor PIs for a given EAD node ID. The test index contains two linked archive records;
     * this test verifies both neighbors are resolved correctly when queried from either side.
     *
     * @see ArchiveManager#findIndexedNeighbours(String)
     * @verifies return neighbors correctly
     */
    @Test
    void findIndexedNeighbours_shouldReturnNeighborsCorrectly() throws Exception {
        // The test index has two archive-linked records:
        //   node A91x28075361251831020181205135958451 (sorted first) -> no left, right exists
        //   node A91x36057394742965620181205135958381 (sorted second) -> left exists, no right
        // Verify the neighbor relationship from the first node's perspective
        Pair<Optional<String>, Optional<String>> result =
                ArchiveManager.findIndexedNeighbours("A91x28075361251831020181205135958451");
        assertNotNull(result);
        // First node has no predecessor
        Assertions.assertTrue(result.getLeft().isEmpty());
        // First node has a successor
        Assertions.assertTrue(result.getRight().isPresent());

        // Verify the neighbor relationship from the second node's perspective
        Pair<Optional<String>, Optional<String>> result2 =
                ArchiveManager.findIndexedNeighbours("A91x36057394742965620181205135958381");
        assertNotNull(result2);
        // Second node has a predecessor
        Assertions.assertTrue(result2.getLeft().isPresent());
        // Second node has no successor
        Assertions.assertTrue(result2.getRight().isEmpty());

        // Successor of the first node points to the second node's PI
        assertEquals("A91x36057394742965620181205135958381", result.getRight().get());
        // Predecessor of the second node points to the first node's PI
        assertEquals("A91x28075361251831020181205135958451", result2.getLeft().get());
    }

    /**
     * @see ArchiveManager#findListableRecordPis(Collection, IndexAccess)
     * @verifies return only listable record identifiers
     */
    @Test
    void findListableRecordPis_shouldReturnOnlyListableRecordIdentifiers() throws Exception {
        Set<String> result = ArchiveManager.findListableRecordPis(
                List.of(IndexTestRecords.OPEN, IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER, "", "idxtest_unbekannt"), IndexAccess.anonymous());
        assertEquals(Set.of(IndexTestRecords.OPEN), result);
    }

    /**
     * @see ArchiveManager#findListableRecordPis(Collection, IndexAccess)
     * @verifies query identifiers in batches
     */
    @Test
    void findListableRecordPis_shouldQueryIdentifiersInBatches() throws Exception {
        List<String> pis = new ArrayList<>();
        for (int i = 0; i <= ArchiveManager.LISTABLE_RECORDS_PER_QUERY; i++) {
            pis.add("PPN" + i);
        }
        IndexAccess indexAccess = Mockito.mock(IndexAccess.class);
        Mockito.when(indexAccess.search(Mockito.anyString(), Mockito.anyInt(), Mockito.isNull(), Mockito.anyList()))
                .thenReturn(new SolrDocumentList());

        ArchiveManager.findListableRecordPis(pis, indexAccess);
        Mockito.verify(indexAccess).search(Mockito.anyString(), Mockito.eq(ArchiveManager.LISTABLE_RECORDS_PER_QUERY), Mockito.isNull(),
                Mockito.eq(List.of(SolrConstants.PI)));
        Mockito.verify(indexAccess).search(Mockito.anyString(), Mockito.eq(1), Mockito.isNull(), Mockito.eq(List.of(SolrConstants.PI)));
    }
}
