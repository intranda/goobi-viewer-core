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

import java.lang.reflect.InvocationTargetException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.reflections.Reflections;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.cms.pages.CMSTemplateManager;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.model.security.Role;
import io.goobi.viewer.model.security.user.UserTools;

/**
 * Management tool to updated deprecated viewer database setups to the one required by the viewer. to be run at viewer start, right after initializing
 * the dao Appplies a fixed list of {@link IModelUpdate IModelUpdates} to the {@link io.goobi.viewer.dao.IDAO} which are responsible to make the
 * required changes
 *
 * @author Florian Alpers
 */
public class DatabaseUpdater {

    private static final Logger logger = LogManager.getLogger(DatabaseUpdater.class);

    private static final String UPDATE_CLASSES_PACKAGE_NAME = "io.goobi.viewer.dao.update";

    private final IDAO dao;
    private final CMSTemplateManager templateManager;
    private final Supplier<List<IModelUpdate>> coreUpdates;
    private final ModuleDatabaseUpdater moduleDatabaseUpdater;

    /**
     * Creates a new DatabaseUpdater instance.
     *
     * @param dao a {@link io.goobi.viewer.dao.IDAO} object.
     * @param templateManager CMS template manager used during update
     */
    public DatabaseUpdater(IDAO dao, CMSTemplateManager templateManager) {
        this(dao, templateManager, DatabaseUpdater::instantiateUpdater, DataManager.getInstance().getModuleDatabaseUpdater());
    }

    /**
     * @param dao DAO of the viewer
     * @param templateManager CMS template manager used during update
     * @param coreUpdates supplies the core updates to run
     * @param moduleDatabaseUpdater runs the database updates of the modules after the core updates
     */
    DatabaseUpdater(IDAO dao, CMSTemplateManager templateManager, Supplier<List<IModelUpdate>> coreUpdates,
            ModuleDatabaseUpdater moduleDatabaseUpdater) {
        this.dao = dao;
        this.templateManager = templateManager;
        this.coreUpdates = coreUpdates;
        this.moduleDatabaseUpdater = moduleDatabaseUpdater;
    }

    /**
     * update.
     *
     * @should run module updates after core updates
     * @should not propagate exceptions of module updates
     * @should run remaining core and module updates if a core update throws a runtime exception
     */
    public void update() {
        try {
            for (IModelUpdate update : coreUpdates.get()) {
                try {
                    if (update.update(dao, templateManager)) {
                        logger.info("Successfully updated database using {}", update.getClass().getSimpleName());
                    }
                } catch (SQLException | DAOException | RuntimeException e) {
                    // a failing update must neither stop the other updates nor the application start
                    logger.error("Failed to update database using {}", update.getClass().getSimpleName(), e);
                }
            }
        } catch (RuntimeException e) {
            logger.error("Failed to run the core database updates", e);
        } finally {
            // Database updates of the modules, after the core updates. Modules registered later are updated at their registration
            // Nothing may escape into the application start
            try {
                moduleDatabaseUpdater.coreUpdatesFinished(dao);
            } catch (Exception e) {
                logger.error("Failed to run the database updates of the modules", e);
            }
        }

        try {
            //Initialize CMSTemplateManager with the exisitng ServletContext
            //CMSTemplateManager.getInstance(sce.getServletContext());
            // Add a "member" role, if not yet in the database
            if (DataManager.getInstance().getDao().getRole("member") == null) {
                logger.info("Role 'member' does not exist yet, adding...");
                if (DataManager.getInstance().getDao().addRole(new Role("member")) == null) {
                    logger.error("Could not add static role 'member'.");
                }
            }
            // Add core license type
            LicenseType.addCoreLicenseTypesToDB();
            // Add anonymous user
            UserTools.checkAndCreateAnonymousUser();
            // add general clientapplication (representing all clients)
            DataManager.getInstance().getClientManager().addGeneralClientApplicationToDB();
        } catch (DAOException e) {
            logger.error(e.getMessage(), e);
        }
    }

    /**
     * Creates one instance of every {@link IModelUpdate} implementation in the package {@value #UPDATE_CLASSES_PACKAGE_NAME}.
     *
     * @return list of model updates
     * @should find core model updates
     * @should return every model update of the package
     * @should run every model update without exception on fresh schema
     * @should run every model update twice without error
     */
    static List<IModelUpdate> instantiateUpdater() {
        List<IModelUpdate> updaterList = new ArrayList<>();
        Set<Class<? extends IModelUpdate>> classList = new Reflections(UPDATE_CLASSES_PACKAGE_NAME).getSubTypesOf(IModelUpdate.class);
        for (Class<? extends IModelUpdate> clazz : classList) {
            try {
                IModelUpdate updater = clazz.getDeclaredConstructor().newInstance();
                updaterList.add(updater);
            } catch (InstantiationException | IllegalAccessException | NoSuchMethodException | IllegalArgumentException | InvocationTargetException
                    | SecurityException e) {
                logger.error(e);
            }
        }
        return updaterList;
    }

}
