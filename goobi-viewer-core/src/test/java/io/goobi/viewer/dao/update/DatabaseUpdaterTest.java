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
package io.goobi.viewer.dao.update;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Paths;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.dao.impl.JPADAO;
import io.goobi.viewer.dao.impl.TestDatabase;
import io.goobi.viewer.model.cms.pages.CMSTemplateManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;

/**
 * Runs the model updates against a database of their own, so that a fresh schema is guaranteed and the schema changes some updates make on
 * every run do not leak into the fork database the other test classes share.
 */
class DatabaseUpdaterTest extends AbstractDatabaseEnabledTest {

    /** Number of IModelUpdate implementations in io.goobi.viewer.dao.update; raise it when adding an update. */
    private static final int NUM_MODEL_UPDATES = 21;

    private IDAO forkDao;
    private EntityManagerFactory emf;
    private IDAO dao;
    private CMSTemplateManager templateManager;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        forkDao = DataManager.getInstance().getDao();
        String databaseName = TestDatabase.databaseName() + "_updater";
        TestDatabase.recreateDatabase(databaseName);
        emf = Persistence.createEntityManagerFactory("intranda_viewer_test", TestDatabase.persistenceProperties(databaseName));
        dao = new JPADAO(emf);
        // Some updates read the DAO from DataManager instead of the one passed in
        DataManager.getInstance().injectDao(dao);
        templateManager = new CMSTemplateManager(Paths.get("src/test/resources/data/viewer/cms/component_templates").toString(), null);
    }

    @Override
    @AfterEach
    public void tearDown() throws Exception {
        DataManager.getInstance().injectDao(forkDao);
        emf.close();
        super.tearDown();
    }

    /**
     * @see DatabaseUpdater#instantiateUpdater()
     * @verifies return every model update of the package
     */
    @Test
    void instantiateUpdater_shouldReturnEveryModelUpdateOfThePackage() {
        assertEquals(NUM_MODEL_UPDATES, DatabaseUpdater.instantiateUpdater().size());
    }

    /**
     * @see DatabaseUpdater#instantiateUpdater()
     * @verifies run every model update without exception on fresh schema
     */
    @Test
    void instantiateUpdater_shouldRunEveryModelUpdateWithoutExceptionOnFreshSchema() {
        runAllUpdates(DatabaseUpdater.instantiateUpdater());
    }

    /**
     * @see DatabaseUpdater#instantiateUpdater()
     * @verifies run every model update twice without error
     */
    @Test
    void instantiateUpdater_shouldRunEveryModelUpdateTwiceWithoutError() {
        List<IModelUpdate> updates = DatabaseUpdater.instantiateUpdater();
        runAllUpdates(updates);
        runAllUpdates(updates);
    }

    private void runAllUpdates(List<IModelUpdate> updates) {
        for (IModelUpdate update : updates) {
            assertDoesNotThrow(() -> update.update(dao, templateManager), update.getClass().getSimpleName());
        }
    }
}
