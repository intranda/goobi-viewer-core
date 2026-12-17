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
package io.goobi.viewer.model.cms.collections;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.search.CollectionResult;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks the record counts of the dynamic-collection listing per access scenario.
 */
@ResourceLock("DataManager")
class DynamicCollectionViewsIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String OPEN_COLLECTION = "open";
    private static final String RESTRICTED_COLLECTION = "restricted";

    private IDAO originalDao;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY));
    }

    @BeforeEach
    void injectDynamicCollections() throws Exception {
        originalDao = DataManager.getInstance().getDao();
        DynamicCollection open = new DynamicCollection(OPEN_COLLECTION);
        open.setSolrQuery("PI:" + OPEN);
        DynamicCollection restricted = new DynamicCollection(RESTRICTED_COLLECTION);
        restricted.setSolrQuery("PI:" + IP_ONLY);
        IDAO dao = Mockito.spy(originalDao);
        Mockito.doReturn(List.of(open, restricted)).when(dao).getAllDynamicCollections();
        DataManager.getInstance().injectDao(dao);
    }

    @AfterEach
    void restore() {
        DataManager.getInstance().injectDao(originalDao);
        AccessScenarios.reset();
    }

    /**
     * @see DynamicCollectionViews#buildMap(String)
     * @verifies count only records the request may list
     */
    @Test
    void buildMap_shouldCountOnlyRecordsTheRequestMayList() throws Exception {
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);

        Map<String, CollectionResult> anonymous = DynamicCollectionViews.buildMap(null);

        assertEquals(1L, anonymous.get(OPEN_COLLECTION).getCount());
        assertEquals(0L, anonymous.get(RESTRICTED_COLLECTION).getCount());

        AccessScenarios.reset();
        AccessScenarios.applyConfiguration(AccessScenario.IP_RANGE);
        AccessScenarios.bindFacesContext(AccessScenario.IP_RANGE);

        assertEquals(1L, DynamicCollectionViews.buildMap(null).get(RESTRICTED_COLLECTION).getCount());
    }
}
