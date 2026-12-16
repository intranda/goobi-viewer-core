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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Paths;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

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
class DatabaseUpdaterIT extends AbstractDatabaseEnabledTest {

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
        // DataManager keeps the client manager with the DAO it was created with; DatabaseUpdater#update uses it
        DataManager.getInstance().setClientManager(null);
        templateManager = new CMSTemplateManager(Paths.get("src/test/resources/data/viewer/cms/component_templates").toString(), null);
    }

    @Override
    @AfterEach
    public void tearDown() throws Exception {
        DataManager.getInstance().injectDao(forkDao);
        // Do not leave a client manager bound to the DAO of the closed factory to the following tests
        DataManager.getInstance().setClientManager(null);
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

    /**
     * @see DatabaseUpdater#instantiateUpdater()
     * @verifies find core model updates
     */
    @Test
    void instantiateUpdater_shouldFindCoreModelUpdates() {
        List<IModelUpdate> updates = DatabaseUpdater.instantiateUpdater();
        Set<Class<?>> classes = updates.stream().map(Object::getClass).collect(Collectors.toSet());
        assertTrue(classes.contains(AnnotationTableExportUpdate.class), "AnnotationTableExportUpdate not found: " + classes);
        assertTrue(classes.contains(CMSMediaUpdate.class), "CMSMediaUpdate not found: " + classes);
    }

    /**
     * @see DatabaseUpdater#update()
     * @verifies run module updates after core updates
     */
    @Test
    void update_shouldRunModuleUpdatesAfterCoreUpdates() throws Exception {
        IModelUpdate coreUpdate = mock(IModelUpdate.class);
        ModuleDatabaseUpdater moduleUpdater = mock(ModuleDatabaseUpdater.class);

        new DatabaseUpdater(dao, null, () -> List.of(coreUpdate), moduleUpdater).update();

        InOrder order = inOrder(coreUpdate, moduleUpdater);
        order.verify(coreUpdate).update(dao, null);
        order.verify(moduleUpdater).coreUpdatesFinished(dao);
    }

    /**
     * @see DatabaseUpdater#update()
     * @verifies not propagate exceptions of module updates
     */
    @Test
    void update_shouldNotPropagateExceptionsOfModuleUpdates() throws Exception {
        ModuleDatabaseUpdater moduleUpdater = mock(ModuleDatabaseUpdater.class);
        doThrow(new IllegalStateException("boom")).when(moduleUpdater).coreUpdatesFinished(any());

        assertDoesNotThrow(() -> new DatabaseUpdater(dao, null, List::of, moduleUpdater).update());

        verify(moduleUpdater).coreUpdatesFinished(dao);
    }

    /**
     * @see DatabaseUpdater#update()
     * @verifies run remaining core and module updates if a core update throws a runtime exception
     */
    @Test
    void update_shouldRunRemainingCoreAndModuleUpdatesIfACoreUpdateThrowsARuntimeException() throws Exception {
        IModelUpdate failing = mock(IModelUpdate.class);
        IModelUpdate next = mock(IModelUpdate.class);
        when(failing.update(any(), any())).thenThrow(new IllegalStateException("boom"));
        ModuleDatabaseUpdater moduleUpdater = mock(ModuleDatabaseUpdater.class);

        assertDoesNotThrow(() -> new DatabaseUpdater(dao, null, () -> List.of(failing, next), moduleUpdater).update());

        verify(next).update(dao, null);
        verify(moduleUpdater).coreUpdatesFinished(dao);
    }

    private void runAllUpdates(List<IModelUpdate> updates) {
        for (IModelUpdate update : updates) {
            assertDoesNotThrow(() -> update.update(dao, templateManager), update.getClass().getSimpleName());
        }
    }
}
