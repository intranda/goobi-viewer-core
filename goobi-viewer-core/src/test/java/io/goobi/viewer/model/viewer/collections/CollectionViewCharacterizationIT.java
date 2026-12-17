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
package io.goobi.viewer.model.viewer.collections;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.HIDDEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes the collection list that the collection view builds per access scenario, using the synthetic index test records.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class CollectionViewCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String COLLECTION_NEWSPAPER = IndexTestRecords.COLLECTION + ".zeitung";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY, ISSUE_1901_03_01, HIDDEN));
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    private static CollectionView populatedView() throws Exception {
        String splittingChar = DataManager.getInstance().getConfiguration().getCollectionSplittingChar(SolrConstants.DC);
        CollectionView view =
                new CollectionView(SolrConstants.DC, () -> SearchHelper.findAllCollectionsFromField(SolrConstants.DC, null, null, true, true,
                        splittingChar));
        view.populateCollectionList();
        return view;
    }

    private static HierarchicalBrowseDcElement find(CollectionView view, String name) {
        return view.getCompleteList().stream().flatMap(element -> element.getChildren(true).stream()).filter(e -> name.equals(e.getName())).findFirst()
                .orElse(null);
    }

    /**
     * @see CollectionView#populateCollectionList()
     * @verifies list collection with count of accessible works
     */
    @ParameterizedTest
    @EnumSource(AccessScenario.class)
    void populateCollectionList_shouldListCollectionWithCountOfAccessibleWorks(AccessScenario scenario) throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
        CollectionView view = populatedView();
        HierarchicalBrowseDcElement collection = find(view, IndexTestRecords.COLLECTION);
        assertNotNull(collection, scenario.name());
        assertEquals(IndexTestRecords.expectedWorks(scenario).size(), collection.getNumberOfVolumes(), scenario.name());
        assertNotNull(find(view, COLLECTION_NEWSPAPER), scenario.name());
    }
}
