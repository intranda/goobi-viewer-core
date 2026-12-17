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
package io.goobi.viewer.controller;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Constructor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.modules.IModule;

/**
 * Tests the module database update wiring of {@link DataManager} on a separate instance, so that the global instance stays untouched.
 */
class DataManagerWiringTest {

    private DataManager dataManager;

    @BeforeEach
    void setUp() throws Exception {
        Constructor<DataManager> constructor = DataManager.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        dataManager = constructor.newInstance();
    }

    private static IModule module(String id) {
        IModule module = mock(IModule.class);
        when(module.getId()).thenReturn(id);
        return module;
    }

    /**
     * @see DataManager#registerModule(IModule)
     * @verifies notify module database updater
     */
    @Test
    void registerModule_shouldNotifyModuleDatabaseUpdater() {
        IDAO dao = mock(IDAO.class);
        IModule early = module("early");
        assertTrue(dataManager.registerModule(early));
        verify(early, never()).updateDatabase(any());

        dataManager.getModuleDatabaseUpdater().coreUpdatesFinished(dao);
        IModule late = module("late");
        assertTrue(dataManager.registerModule(late));
        // rejected duplicate is not updated
        IModule duplicate = module("late");
        assertFalse(dataManager.registerModule(duplicate));

        verify(early, times(1)).updateDatabase(dao);
        verify(late, times(1)).updateDatabase(dao);
        verify(duplicate, never()).updateDatabase(any());
    }
}
