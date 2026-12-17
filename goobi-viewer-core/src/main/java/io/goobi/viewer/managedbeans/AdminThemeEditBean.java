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
package io.goobi.viewer.managedbeans;

import java.io.Serializable;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import jakarta.faces.view.ViewScoped;
import jakarta.inject.Named;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.viewer.themes.ThemeConfiguration;
import io.goobi.viewer.model.viewer.themes.ThemeLink;

/**
 * JSF view-scoped backing bean for the theme configuration editor. Allows administrators to
 * load, edit, and persist {@link io.goobi.viewer.model.viewer.themes.ThemeConfiguration} settings
 * including social media and footer links.
 */
@Named
@ViewScoped
public class AdminThemeEditBean implements Serializable {

    private static final long serialVersionUID = 7858762112113454834L;

    private static final Logger logger = LogManager.getLogger(AdminThemeEditBean.class);

    private ThemeConfiguration currentTheme = null;

    /**
     * Loads the theme with the given name for editing, or creates a new, unsaved theme configuration with that name. Only superusers may edit
     * themes: the theme's Quick JS and Quick CSS are included in every page.
     *
     * @param themeName name of the theme to edit
     * @throws DAOException if a database error occurs
     * @should load theme for superuser
     * @should not load theme for non superuser
     */
    public void setCurrentThemeName(String themeName) throws DAOException {
        if (!isSuperuserLoggedIn()) {
            logger.warn("Theme '{}' not loaded for editing: current user is not a superuser.", StringUtils.normalizeSpace(themeName));
            return;
        }
        if (StringUtils.isNotBlank(themeName)) {
            ThemeConfiguration loadedTheme = DataManager.getInstance().getDao().getTheme(themeName);
            if (loadedTheme == null) {
                this.currentTheme = new ThemeConfiguration(themeName);
            } else {
                this.currentTheme = new ThemeConfiguration(loadedTheme);
            }
        }
    }

    public String getCurrentThemeName() {
        return Optional.ofNullable(currentTheme).map(ThemeConfiguration::getName).orElse("");
    }

    public ThemeConfiguration getCurrentTheme() {
        return currentTheme;
    }

    public void setCurrentTheme(ThemeConfiguration currentTheme) {
        this.currentTheme = currentTheme;
    }

    public List<ThemeLink.SocialMediaService> getSocialMediaServices() {
        return Arrays.asList(ThemeLink.SocialMediaService.values());
    }

    public List<ThemeLink.InternalService> getFooterServices() {
        return Arrays.asList(ThemeLink.InternalService.values());
    }

    /**
     * Saves the current theme configuration. Only superusers may save themes.
     *
     * @return Navigation outcome
     * @throws DAOException if a database error occurs
     * @should save theme for superuser
     * @should not save theme for non superuser
     */
    public String saveTheme() throws DAOException {
        if (!isSuperuserLoggedIn()) {
            logger.warn("Theme '{}' not saved: current user is not a superuser.", getCurrentThemeName());
            return "pretty:adminThemes";
        }
        if (this.currentTheme != null && this.currentTheme.getId() != null) {
            DataManager.getInstance().getDao().updateTheme(currentTheme);
        } else if (this.currentTheme != null) {
            DataManager.getInstance().getDao().addTheme(currentTheme);
        }
        return "pretty:adminThemes";
    }

    /**
     * The admin area also admits CMS editors, campaign owners and comment moderators (LoginFilter), so theme editing checks the role itself.
     *
     * @return true if the current user is a superuser; false otherwise
     */
    private static boolean isSuperuserLoggedIn() {
        UserBean userBean = BeanUtils.getUserBean();
        return userBean != null && userBean.isAdmin();
    }
}
