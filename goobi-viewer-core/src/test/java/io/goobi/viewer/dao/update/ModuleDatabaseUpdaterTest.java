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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.modules.IModule;

class ModuleDatabaseUpdaterTest {

    private final List<IModule> modules = new ArrayList<>();
    private ModuleDatabaseUpdater updater;
    private IDAO dao;

    @BeforeEach
    void setUp() {
        modules.clear();
        updater = new ModuleDatabaseUpdater(() -> new ArrayList<>(modules));
        dao = mock(IDAO.class);
    }

    private IModule module(String id) {
        IModule module = mock(IModule.class);
        when(module.getId()).thenReturn(id);
        return module;
    }

    /** Registers the module the way DataManager.registerModule does: add to the list, then notify */
    private void register(IModule module) {
        modules.add(module);
        updater.moduleRegistered(module);
    }

    /**
     * @see ModuleDatabaseUpdater#coreUpdatesFinished(IDAO)
     * @verifies update modules registered before the core updates exactly once
     */
    @Test
    void coreUpdatesFinished_shouldUpdateModulesRegisteredBeforeTheCoreUpdatesExactlyOnce() {
        IModule module = module("early");
        register(module);
        verify(module, never()).updateDatabase(any());

        updater.coreUpdatesFinished(dao);
        updater.coreUpdatesFinished(dao);
        updater.moduleRegistered(module);

        verify(module, times(1)).updateDatabase(dao);
    }

    /**
     * @see ModuleDatabaseUpdater#moduleRegistered(IModule)
     * @verifies update modules registered after the core updates exactly once
     */
    @Test
    void moduleRegistered_shouldUpdateModulesRegisteredAfterTheCoreUpdatesExactlyOnce() {
        updater.coreUpdatesFinished(dao);
        IModule module = module("late");

        register(module);
        updater.moduleRegistered(module);
        updater.coreUpdatesFinished(dao);

        verify(module, times(1)).updateDatabase(dao);
    }

    /**
     * @see ModuleDatabaseUpdater#coreUpdatesFinished(IDAO)
     * @verifies continue with other modules if one fails
     */
    @Test
    void coreUpdatesFinished_shouldContinueWithOtherModulesIfOneFails() {
        IModule failing = module("failing");
        when(failing.updateDatabase(any())).thenThrow(new IllegalStateException("boom"));
        IModule other = module("other");
        when(other.updateDatabase(any())).thenReturn(true);
        register(failing);
        register(other);

        assertDoesNotThrow(() -> updater.coreUpdatesFinished(dao));

        verify(failing, times(1)).updateDatabase(dao);
        verify(other, times(1)).updateDatabase(dao);
    }

    /**
     * @see ModuleDatabaseUpdater#moduleRegistered(IModule)
     * @verifies not propagate exceptions of the module
     */
    @Test
    void moduleRegistered_shouldNotPropagateExceptionsOfTheModule() {
        updater.coreUpdatesFinished(dao);
        IModule failing = module("failing");
        when(failing.updateDatabase(any())).thenThrow(new IllegalStateException("boom"));

        assertDoesNotThrow(() -> register(failing));

        verify(failing, times(1)).updateDatabase(dao);
    }

    /**
     * @see ModuleDatabaseUpdater#coreUpdatesFinished(IDAO)
     * @verifies skip modules whose id cannot be read
     */
    @Test
    void coreUpdatesFinished_shouldSkipModulesWhoseIdCannotBeRead() {
        IModule broken = mock(IModule.class);
        when(broken.getId()).thenThrow(new IllegalStateException("no id"));
        IModule other = module("other");
        modules.add(broken);
        modules.add(null);
        register(other);

        assertDoesNotThrow(() -> updater.coreUpdatesFinished(dao));

        verify(broken, never()).updateDatabase(any());
        verify(other, times(1)).updateDatabase(dao);
    }

    /**
     * @see ModuleDatabaseUpdater#moduleRegistered(IModule)
     * @verifies not propagate exceptions of the module id
     */
    @Test
    void moduleRegistered_shouldNotPropagateExceptionsOfTheModuleId() {
        updater.coreUpdatesFinished(dao);
        IModule broken = mock(IModule.class);
        when(broken.getId()).thenThrow(new IllegalStateException("no id"));

        assertDoesNotThrow(() -> register(broken));
        assertDoesNotThrow(() -> updater.moduleRegistered(null));

        verify(broken, never()).updateDatabase(any());
    }
}
