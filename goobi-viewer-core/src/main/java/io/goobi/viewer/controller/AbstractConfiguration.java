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

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.commons.configuration2.HierarchicalConfiguration;
import org.apache.commons.configuration2.XMLConfiguration;
import org.apache.commons.configuration2.builder.ReloadingFileBasedConfigurationBuilder;
import org.apache.commons.configuration2.ex.ConfigurationException;
import org.apache.commons.configuration2.ex.ConversionException;
import org.apache.commons.configuration2.tree.ImmutableNode;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Abstract configuration with base getters.
 */
public abstract class AbstractConfiguration {

    private static final Logger logger = LogManager.getLogger(AbstractConfiguration.class);

    private static final String MSG_FALLBACK_DEFAULT_CONFIG = "{} - Disabling local configuration until next file reload.";

    protected ReloadingFileBasedConfigurationBuilder<XMLConfiguration> builder;
    protected ReloadingFileBasedConfigurationBuilder<XMLConfiguration> builderLocal;

    protected boolean localConfigDisabled = false;
    protected long localConfigDisabledTimestamp = 0;

    /**
     *
     * @return {@link XMLConfiguration} that is synced with the current state of the config file
     */
    protected XMLConfiguration getConfig() {
        try {
            return builder.getConfiguration();
        } catch (ConfigurationException e) {
            logger.error(e.getMessage());
        }

        return new XMLConfiguration();
    }

    /**
     *
     * @return {@link XMLConfiguration} that is synced with the current state of the config file
     * @throws ConfigurationException if the configuration cannot be loaded
     */
    protected XMLConfiguration getConfigLocal() {
        if (builderLocal != null) {
            try {
                return builderLocal.getConfiguration();
            } catch (ConfigurationException e) {
                if (!localConfigDisabled) {
                    logger.error(MSG_FALLBACK_DEFAULT_CONFIG, e.getMessage());
                }
                localConfigDisabled = true;
                localConfigDisabledTimestamp = System.currentTimeMillis();
            }
        }

        return new XMLConfiguration();
    }
    
    public File getDefaultConfigFile() {
        return builder.getFileHandler().getFile().getAbsoluteFile();
    }

    /**
     * getLocalInt.
     *
     * @param inPath XML configuration path to look up
     * @param inDefault fallback value if path is not configured
     * @return a int.
     */
    protected int getLocalInt(String inPath, int inDefault) {
        try {
            return getConfigLocal().getInt(inPath, getConfig().getInt(inPath, inDefault));
        } catch (ConversionException e) {
            logger.error("{}. Using default value {} instead.", e.getMessage(), inDefault);
            return inDefault;
        } catch (NullPointerException | IllegalArgumentException e) {
            logger.error(e.getMessage(), e);
            return inDefault;
        }
    }

    /**
     * getLocalFloat.
     *
     * @param inPath XML configuration path to look up
     * @return a float.
     */
    protected float getLocalFloat(String inPath) {
        return getConfigLocal().getFloat(inPath, getConfig().getFloat(inPath));
    }

    /**
     * getLocalFloat.
     *
     * @param inPath XML configuration path to look up
     * @param inDefault fallback value if path is not configured
     * @return a float.
     */
    protected float getLocalFloat(String inPath, float inDefault) {
        try {
            return getConfigLocal().getFloat(inPath, getConfig().getFloat(inPath, inDefault));
        } catch (ConversionException e) {
            logger.error("{}. Using default value {} instead.", e.getMessage(), inDefault);
            return inDefault;
        } catch (NullPointerException | IllegalArgumentException e) {
            logger.error(e.getMessage(), e);
            return inDefault;
        }
    }

    /**
     * getLocalString.
     *
     * @param inPath XML configuration path to look up
     * @param inDefault fallback value if path is not configured
     * @return the configured string value at the given path, preferring local config over global config, or the default if not configured
     */
    protected String getLocalString(String inPath, String inDefault) {
        try {
            return getConfigLocal().getString(inPath, getConfig().getString(inPath, inDefault));
        } catch (NullPointerException | IllegalArgumentException e) {
            logger.error(e.getMessage(), e);
            return inDefault;
        }
    }

    /**
     * getLocalString.
     *
     * @param inPath XML configuration path to look up
     * @return the configured string value at the given path, preferring local config over global config, or null if not configured
     */
    protected String getLocalString(String inPath) {
        return getConfigLocal().getString(inPath, getConfig().getString(inPath));
    }

    /**
     * getLocalNodeList.
     *
     * @param inPath XML configuration path to look up
     * @return a list of configuration node objects at the given path, preferring local config over global config
     */
    protected List<Object> getLocalNodeList(String inPath) {
        List<Object> objects = getConfigLocal().getList(inPath, getConfig().getList(inPath));
        if (objects != null && !objects.isEmpty()) {
            List<Object> ret = new ArrayList<>(objects.size());
            for (Object obj : objects) {
                ret.add(obj);
            }
            return ret;
        }

        return new ArrayList<>();
    }

    /**
     * getLocalList.
     *
     * @param config Preferred configuration
     * @param altConfig Alternative configuration
     * @param inPath XML path
     * @param defaultList List of default values to return if none found in config
     * @return a list of string values from the preferred config, falling back to the alternative config and then the default list
     */
    protected static List<String> getLocalList(HierarchicalConfiguration<ImmutableNode> config, HierarchicalConfiguration<ImmutableNode> altConfig,
            String inPath, List<String> defaultList) {
        if (config == null) {
            throw new IllegalArgumentException("config may not be null");
        }
        List<Object> objects = config.getList(inPath, altConfig == null ? null : altConfig.getList(inPath, defaultList));
        if (objects != null && !objects.isEmpty()) {
            List<String> ret = new ArrayList<>(objects.size());
            for (Object obj : objects) {
                ret.add((String) obj);
            }
            return ret;
        }

        return new ArrayList<>();
    }

    /**
     * getLocalList.
     *
     * @param inPath XML configuration path to look up
     * @param defaultList fallback list if path is not configured
     * @return configured list; defaultList if none found
     */
    protected List<String> getLocalList(String inPath, List<String> defaultList) {
        return getLocalList(getConfigLocal(), getConfig(), inPath, defaultList);
    }

    /**
     * getLocalList.
     *
     * @param inPath XML configuration path to look up
     * @return configured list; empty list if none found
     */
    protected List<String> getLocalList(String inPath) {
        return getLocalList(inPath, Collections.emptyList());
    }

    /**
     * getLocalBoolean.
     *
     * @param inPath XML configuration path to look up
     * @param inDefault fallback value if path is not configured
     * @return the boolean value at the given path, or inDefault if the path is not configured
     */
    protected boolean getLocalBoolean(String inPath, boolean inDefault) {
        try {
            return getConfigLocal().getBoolean(inPath, getConfig().getBoolean(inPath, inDefault));
        } catch (NullPointerException | IllegalArgumentException e) {
            logger.error(e.getMessage(), e);
            return inDefault;
        }
    }

    /**
     *
     * @param config the primary configuration to query
     * @param altConfig the fallback configuration used when config yields no results
     * @param inPath the XPath path to look up in the configuration
     * @return List&lt;HierarchicalConfiguration&lt;ImmutableNode&gt;&gt;
     */
    protected static List<HierarchicalConfiguration<ImmutableNode>> getLocalConfigurationsAt(HierarchicalConfiguration<ImmutableNode> config,
            HierarchicalConfiguration<ImmutableNode> altConfig, String inPath) {
        if (config == null) {
            throw new IllegalArgumentException("config may not be null");
        }

        List<HierarchicalConfiguration<ImmutableNode>> ret = config.configurationsAt(inPath);
        if ((ret == null || ret.isEmpty()) && altConfig != null) {
            ret = altConfig.configurationsAt(inPath);
        }

        return ret;
    }

    /**
     * getLocalConfigurationsAt.
     *
     * @param inPath XML configuration path to look up
     * @return a list of hierarchical sub-configurations at the given path, preferring local config over global config
     */
    protected List<HierarchicalConfiguration<ImmutableNode>> getLocalConfigurationsAt(String inPath) {
        return getLocalConfigurationsAt(getConfigLocal(), getConfig(), inPath);
    }

    /**
     * Gathers all configuration nodes from both the local and global config, local first.
     * 
     * @param inPath the configuration path
     * @return A list of all found configurations ath 'inPath'
     */
    protected List<HierarchicalConfiguration<ImmutableNode>> getAllConfigurationsAt(String inPath) {
        List<HierarchicalConfiguration<ImmutableNode>> localConfigs = getLocalConfigurationsAt(getConfigLocal(), null, inPath);
        List<HierarchicalConfiguration<ImmutableNode>> globalConfigs = getLocalConfigurationsAt(getConfig(), null, inPath);
        List<HierarchicalConfiguration<ImmutableNode>> allConfigs =
                new ArrayList<HierarchicalConfiguration<ImmutableNode>>(localConfigs.size() + globalConfigs.size());
        allConfigs.addAll(localConfigs);
        allConfigs.addAll(globalConfigs);
        return allConfigs;
    }

    /**
     * getLocalConfigurationAt.
     *
     * @param inPath XML configuration path to look up
     * @return the first matching hierarchical configuration node for the given path, or null if not found
     */
    protected HierarchicalConfiguration<ImmutableNode> getLocalConfigurationAt(String inPath) {
        List<HierarchicalConfiguration<ImmutableNode>> ret = null;
        try {
            ret = getConfigLocal().configurationsAt(inPath);
            if (ret == null || ret.isEmpty()) {
                ret = getConfig().configurationsAt(inPath);
            }
        } catch (IllegalArgumentException e) {
            ret = getConfig().configurationsAt(inPath);
        }

        if (ret != null && !ret.isEmpty()) {
            return ret.get(0);
        }

        return null;
    }

    /**
     * Overrides values in the config file (for unit test purposes).
     *
     * @param property Property path (e.g. "accessConditions.fullAccessForLocalhost")
     * @param value New value to set
     */
    public void overrideValue(String property, Object value) {
        getConfig().setProperty(property, value);
        getConfigLocal().setProperty(property, value);
    }
}
