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

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.modules.IModule;

/**
 * Calls {@link IModule#updateDatabase(IDAO)} of every registered module once per application start, after the core {@link IModelUpdate}s have run.
 * <p>
 * The order of the core updates ({@link DatabaseUpdater#update()}, started by the application bean) and of the module registration (from the context
 * listener of the module) is not fixed. Modules registered before the core updates are updated in {@link #coreUpdatesFinished(IDAO)}, modules
 * registered afterwards in {@link #moduleRegistered(IModule)}. Each module is updated at most once; exceptions of a module are logged and never
 * propagated.
 * <p>
 * Deliberately not an {@link IModelUpdate}, so that the scan of the {@link DatabaseUpdater} does not instantiate it.
 */
public class ModuleDatabaseUpdater {

    private static final Logger logger = LogManager.getLogger(ModuleDatabaseUpdater.class);

    private final Supplier<Collection<IModule>> registeredModules;
    /** IDs of the modules whose update has already been started */
    private final Set<String> updatedModuleIds = new HashSet<>();
    /** True once the core updates have finished */
    private boolean coreFinished = false;
    /** DAO passed to the module updates */
    private IDAO dao;

    /**
     * @param registeredModules supplies the currently registered modules; a module must be contained before {@link #moduleRegistered(IModule)} is
     *            called for it
     */
    public ModuleDatabaseUpdater(Supplier<Collection<IModule>> registeredModules) {
        this.registeredModules = Objects.requireNonNull(registeredModules);
    }

    /**
     * Marks the core updates as finished and updates all modules registered so far.
     *
     * @param dao DAO of the viewer
     * @should update modules registered before the core updates exactly once
     * @should continue with other modules if one fails
     * @should skip modules whose id cannot be read
     */
    public void coreUpdatesFinished(IDAO dao) {
        Map<String, IModule> due = new LinkedHashMap<>();
        synchronized (this) {
            this.coreFinished = true;
            this.dao = dao;
            for (IModule module : registeredModules.get()) {
                String id = claim(module);
                if (id != null) {
                    due.put(id, module);
                }
            }
        }
        // Run outside the lock, so that a module registering meanwhile is not blocked by a long running update
        due.forEach((id, module) -> update(id, module, dao));
    }

    /**
     * Updates the given newly registered module if the core updates have already finished. Otherwise the module is updated by
     * {@link #coreUpdatesFinished(IDAO)}.
     *
     * @param module the registered module
     * @should update modules registered after the core updates exactly once
     * @should not propagate exceptions of the module
     * @should not propagate exceptions of the module id
     */
    public void moduleRegistered(IModule module) {
        String id;
        IDAO coreDao;
        synchronized (this) {
            if (!coreFinished) {
                return;
            }
            id = claim(module);
            if (id == null) {
                return;
            }
            coreDao = dao;
        }
        update(id, module, coreDao);
    }

    /**
     * Marks the module as updated. Must be called while holding the lock.
     *
     * @return the ID of the module if it is to be updated now; null if it has already been updated, is null or has no readable ID
     */
    private String claim(IModule module) {
        if (module == null) {
            return null;
        }
        try {
            String id = module.getId();
            return updatedModuleIds.add(id) ? id : null;
        } catch (Exception e) {
            logger.error("Cannot read the ID of module {}, its database update is skipped", module.getClass().getName(), e);
            return null;
        }
    }

    private static void update(String id, IModule module, IDAO dao) {
        try {
            if (module.updateDatabase(dao)) {
                logger.info("Successfully updated database using module {}", id);
            }
        } catch (Exception e) {
            logger.error("Failed to update database using module {}", id, e);
        }
    }
}
