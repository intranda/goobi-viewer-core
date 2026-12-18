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

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.apache.commons.configuration2.BaseHierarchicalConfiguration;
import org.apache.commons.configuration2.HierarchicalConfiguration;
import org.apache.commons.configuration2.XMLConfiguration;
import org.apache.commons.configuration2.builder.ConfigurationBuilderEvent;
import org.apache.commons.configuration2.builder.ReloadingFileBasedConfigurationBuilder;
import org.apache.commons.configuration2.builder.fluent.Parameters;
import org.apache.commons.configuration2.convert.DefaultListDelimiterHandler;
import org.apache.commons.configuration2.ex.ConfigurationException;
import org.apache.commons.configuration2.tree.ImmutableNode;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.unigoettingen.sub.commons.contentlib.imagelib.ImageType;
import io.goobi.viewer.controller.config.filter.IFilterConfiguration;
import io.goobi.viewer.controller.json.JsonMetadataConfiguration;
import io.goobi.viewer.controller.model.FeatureSetConfiguration;
import io.goobi.viewer.controller.model.LabeledValue;
import io.goobi.viewer.controller.model.ManifestLinkConfiguration;
import io.goobi.viewer.controller.model.ProviderConfiguration;
import io.goobi.viewer.controller.model.ViewAttributes;
import io.goobi.viewer.controller.model.alto.AltoHtmlBuilder.AnnotationStyle;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.DownloadBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.citation.CitationLink;
import io.goobi.viewer.model.cms.Highlight;
import io.goobi.viewer.model.export.ExportFieldConfiguration;
import io.goobi.viewer.model.export.ExportFormat;
import io.goobi.viewer.model.export.bagit.ArchiveContentType;
import io.goobi.viewer.model.export.bagit.CollectionArchiveConfig;
import io.goobi.viewer.model.job.ITaskType;
import io.goobi.viewer.model.job.TaskType;
import io.goobi.viewer.model.job.download.DownloadOption;
import io.goobi.viewer.model.maps.GeoMapMarker;
import io.goobi.viewer.model.maps.GeoMapMarker.MarkerType;
import io.goobi.viewer.model.maps.GeomapItemFilter;
import io.goobi.viewer.model.maps.View;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.metadata.MetadataListElement;
import io.goobi.viewer.model.metadata.MetadataListSeparator;
import io.goobi.viewer.model.metadata.MetadataParameter;
import io.goobi.viewer.model.metadata.MetadataView;
import io.goobi.viewer.model.metadata.MetadataView.MetadataViewLocation;
import io.goobi.viewer.model.misc.EmailRecipient;
import io.goobi.viewer.model.search.AdvancedSearchFieldConfiguration;
import io.goobi.viewer.model.search.QuickFilterField;
import io.goobi.viewer.model.search.SearchBoostFieldConfiguration;
import io.goobi.viewer.model.search.SearchFilter;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.search.SearchResultGroup;
import io.goobi.viewer.model.search.SearchSortingOption;
import io.goobi.viewer.model.security.CopyrightIndicatorLicense;
import io.goobi.viewer.model.security.CopyrightIndicatorStatus;
import io.goobi.viewer.model.security.CopyrightIndicatorStatus.Status;
import io.goobi.viewer.model.security.SecurityQuestion;
import io.goobi.viewer.model.security.authentication.BibliothecaProvider;
import io.goobi.viewer.model.security.authentication.HttpHeaderProvider;
import io.goobi.viewer.model.security.authentication.IAuthenticationProvider;
import io.goobi.viewer.model.security.authentication.LitteraProvider;
import io.goobi.viewer.model.security.authentication.LocalAuthenticationProvider;
import io.goobi.viewer.model.security.authentication.OpenIdProvider;
import io.goobi.viewer.model.security.authentication.VuFindProvider;
import io.goobi.viewer.model.security.authentication.XServiceProvider;
import io.goobi.viewer.model.seo.MetadataRole;
import io.goobi.viewer.model.termbrowsing.BrowsingMenuFieldConfig;
import io.goobi.viewer.model.transkribus.TranskribusUtils;
import io.goobi.viewer.model.translations.admin.TranslationGroup;
import io.goobi.viewer.model.translations.admin.TranslationGroup.TranslationGroupType;
import io.goobi.viewer.model.translations.admin.TranslationGroupItem;
import io.goobi.viewer.model.variables.VariableReplacer;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.collections.DcSortingList;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.faces.model.SelectItem;

/**
 * Central configuration holder that reads and provides access to all viewer configuration settings from the config XML file.
 */
public class Configuration extends AbstractConfiguration {

    private static final Logger logger = LogManager.getLogger(Configuration.class);

    /** Authority data hosts used when {@code metadata.authorityData.allowedHosts} is not configured. */
    public static final List<String> DEFAULT_AUTHORITY_DATA_ALLOWED_HOSTS = List.of("d-nb.info", "viaf.org", "www.viaf.org", "geonames.org",
            "www.geonames.org", "sws.geonames.org", "kulturnav.org");

    public static final String CONFIG_FILE_NAME = "config_viewer.xml";

    public static final String METADATA_LIST_TYPE_PAGE = "page";
    public static final String METADATA_LIST_TYPE_SEARCH_HIT = "searchHit";

    /** Default for {@link #getWebApiMaxResultRows()}. */
    public static final int DEFAULT_WEBAPI_MAX_RESULT_ROWS = 1000;

    private static final String XML_PATH_ATTRIBUTE_CONDITION = "[@condition]";
    private static final String XML_PATH_ATTRIBUTE_DEFAULT = "[@default]";
    private static final String XML_PATH_ATTRIBUTE_DESCRIPTION = "[@description]";
    private static final String XML_PATH_ATTRIBUTE_ICON = "[@icon]";
    private static final String XML_PATH_ATTRIBUTE_LABEL = "[@label]";
    private static final String XML_PATH_ATTRIBUTE_NAME = "[@name]";
    private static final String XML_PATH_ATTRIBUTE_TYPE = "[@type]";
    private static final String XML_PATH_ATTRIBUTE_URL = "[@url]";

    private static final String XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE = "search.advanced.searchFields.template";
    private static final String XML_PATH_SEARCH_BOOSTING_FIELD = "search.boosting.field";
    private static final String XML_PATH_SEARCH_SORTING_FIELD = "search.sorting.field";
    private static final String XML_PATH_TOC_TITLEBARLABEL_TEMPLATE = "toc.titleBarLabel.template";
    private static final String XML_PATH_USER_AUTH_PROVIDERS_PROVIDER = "user.authenticationProviders.provider(";

    static final String VALUE_DEFAULT = "_DEFAULT";

    /**
     * XML path prefix whose overrides invalidate {@link #facetFieldPropertyCache}.
     */
    private static final String FACET_CONFIG_PATH_PREFIX = "search.facets.";

    /**
     * XML path prefix whose overrides invalidate {@link #metadataRoleOverrides}.
     */
    private static final String METADATA_ROLES_CONFIG_PATH_PREFIX = "metadataRoles";

    private Set<String> stopwords;

    /**
     * Caches resolved facet-field attribute lookups for {@link #getPropertyForFacetField(String, String, String)} to avoid rebuilding a
     * {@code BaseHierarchicalConfiguration} sub-config (with full interpolator init) for every facet node on every call. The key is
     * {@code facetField + ' ' + property} (safe: neither Solr field names nor XPath property expressions contain spaces); the value is an
     * {@link Optional} holding the raw XML string at that property (empty = no matching node / attribute absent, so the caller must fall back to its
     * own default). Invalidated on config reload and on {@link #overrideValue(String, Object)} for {@code search.facets.*} paths.
     */
    private final ConcurrentHashMap<String, Optional<String>> facetFieldPropertyCache = new ConcurrentHashMap<>();

    /**
     * Field lists of the metadata roles overridden in the configuration; roles that are not overridden are absent. Null means not yet read;
     * reset on config reload and on {@link #overrideValue(String, Object)} for {@code metadataRoles} paths.
     */
    private volatile Map<MetadataRole, List<String>> metadataRoleOverrides; //NOSONAR S3077: holds an unmodifiable map, safely published via volatile

    /** Guards the "deprecated flat facet config" ERROR so it is logged at most once per Configuration instance. */
    private volatile boolean legacyFacetConfigLogged = false;

    /** Facet template names already warned about as "not found" (logged once each per Configuration instance). */
    private final java.util.Set<String> loggedMissingFacetTemplates = ConcurrentHashMap.newKeySet();

    /**
     * Creates a new Configuration instance.
     *
     * @param configFilePath path to the default configuration XML file
     */
    public Configuration(String configFilePath) {
        // Load default config file
        builder =
                new ReloadingFileBasedConfigurationBuilder<>(XMLConfiguration.class)
                        .configure(new Parameters().properties()
                                .setBasePath(Configuration.class.getClassLoader().getResource("").getFile())
                                .setFileName(configFilePath)
                                .setListDelimiterHandler(new DefaultListDelimiterHandler(';'))
                                .setThrowExceptionOnMissing(false));
        if (builder.getFileHandler().getFile().exists()) {
            try {
                builder.getConfiguration();
                logger.info("Default configuration file '{}' loaded.", builder.getFileHandler().getFile().getAbsolutePath());
            } catch (ConfigurationException e) {
                logger.error(e.getMessage(), e);
            }
            builder.addEventListener(ConfigurationBuilderEvent.CONFIGURATION_REQUEST,
                    event -> {
                        // Clear the facet-field property cache on reload so it does not return stale values
                        // after the default config file has been modified on disk.
                        if (builder.getReloadingController().checkForReloading(null)) {
                            facetFieldPropertyCache.clear();
                            metadataRoleOverrides = null;
                        }
                    });
        } else {
            logger.error("Default configuration file not found: {}; Base path is {}", builder.getFileHandler().getFile().getAbsoluteFile(),
                    builder.getFileHandler().getBasePath());
        }

        // Load local config file
        String fileName = FilenameUtils.getName(configFilePath);
        File fileLocal = new File(getConfigLocalPath() + fileName);
        builderLocal =
                new ReloadingFileBasedConfigurationBuilder<>(XMLConfiguration.class)
                        .configure(new Parameters().properties()
                                .setFileName(fileLocal.getAbsolutePath())
                                .setListDelimiterHandler(new DefaultListDelimiterHandler(';'))
                                .setThrowExceptionOnMissing(false));
        if (builderLocal.getFileHandler().getFile().exists()) {
            try {
                builderLocal.getConfiguration();
                logger.info("Local configuration file '{}' loaded.", fileLocal.getAbsolutePath());
            } catch (ConfigurationException e) {
                logger.error(e.getMessage(), e);
            }
            logger.trace("adding event listener");
            builderLocal.addEventListener(ConfigurationBuilderEvent.CONFIGURATION_REQUEST,
                    event -> {
                        // logger.trace("request event");
                        if (builderLocal.getReloadingController().checkForReloading(null)) {
                            // Local config changed on disk — drop cached facet-field lookups so they get
                            // re-resolved against the freshly-parsed XML.
                            facetFieldPropertyCache.clear();
                            metadataRoleOverrides = null;
                            if (System.currentTimeMillis() - localConfigDisabledTimestamp > 1000) {
                                localConfigDisabled = false;
                                logger.info("Local configuration file '{}' reloaded.", fileLocal.getAbsolutePath());
                            }
                        }
                    });
        }

        // Load stopwords
        try {
            stopwords = loadStopwords(getStopwordsFilePath());
        } catch (FileNotFoundException e) {
            logger.error(e.getMessage(), e);
            stopwords = HashSet.newHashSet(0);
        } catch (IOException | IllegalArgumentException e) {
            logger.error(e.getMessage(), e);
            stopwords = HashSet.newHashSet(0);
        }

        if (getLocalString("performance.preventProxyCaching") != null) {
            logger.warn("performance.preventProxyCaching is no longer supported and was replaced by "
                    + "performance.caching[@enabled]; the old value is ignored.");
        }
    }

    /**
     * loadStopwords.
     *
     * @param stopwordsFilePath path to the stopwords file to read
     * @return the set of stopwords loaded from the file
     * @throws java.io.IOException if any.
     * @should load all stopwords
     * @should remove parts starting with pipe
     * @should not add empty stopwords
     * @should throw IllegalArgumentException if stopwordsFilePath empty
     * @should throw FileNotFoundException if file does not exist
     */
    protected static Set<String> loadStopwords(final String stopwordsFilePath) throws IOException {
        if (StringUtils.isEmpty(stopwordsFilePath)) {
            throw new IllegalArgumentException("stopwordsFilePath may not be null or empty");
        }

        String useStopwordsFilePath = FileTools.adaptPathForWindows(stopwordsFilePath);
        Set<String> ret = new HashSet<>();
        try (FileReader fr = new FileReader(useStopwordsFilePath); BufferedReader br = new BufferedReader(fr)) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (StringUtils.isNotBlank(line) && line.charAt(0) != '#') {
                    int pipeIndex = line.indexOf('|');
                    if (pipeIndex != -1) {
                        line = line.substring(0, pipeIndex).trim();
                    }
                    if (!line.isEmpty() && Character.getNumericValue(line.charAt(0)) != -1) {
                        ret.add(line);
                    }
                }
            }
        }

        return ret;
    }

    /**
     * Returns the stopwords loading during initialization.
     *
     * @should return all stopwords
     * @return the set of stopwords loaded during initialization
     */
    public Set<String> getStopwords() {
        return stopwords;
    }

    /**
     * getConfigLocalPath.
     *
     * @return the path to the local config_viewer.xml file.
     * @should return environment variable value if available
     * @should add trailing slash
     * @should broken config
     */
    public String getConfigLocalPath() {
        String configLocalPath = System.getProperty("configFolder");
        if (StringUtils.isEmpty(configLocalPath)) {
            configLocalPath = getConfig().getString("configFolder", "/opt/digiverso/viewer/config/");
        }
        if (!configLocalPath.endsWith("/")) {
            configLocalPath += "/";
        }
        configLocalPath = FileTools.adaptPathForWindows(configLocalPath);
        return configLocalPath;
    }

    /**
     * getLocalRessourceBundleFile.
     *
     * @return the absolute path to the local German message properties file
     */
    public String getLocalRessourceBundleFile() {
        return getConfigLocalPath() + "messages_de.properties";
    }

    /**
     * getViewerThumbnailsPerPage.
     *
     * @should return correct value
     * @return a int.
     */
    public int getViewerThumbnailsPerPage() {
        return getLocalInt("viewer.thumbnailsPerPage", 10);
    }

    /**
     * getViewerMaxImageWidth.
     *
     * @should return correct value
     * @return a int.
     */
    public int getViewerMaxImageWidth() {
        return getLocalInt("viewer.maxImageWidth", 2000);
    }

    /**
     * getViewerMaxImageHeight.
     *
     * @should return correct value
     * @return a int.
     */
    public int getViewerMaxImageHeight() {
        return getLocalInt("viewer.maxImageHeight", 2000);
    }

    /**
     * getViewerMaxImageScale.
     *
     * @should return correct value
     * @return a int.
     */
    public int getViewerMaxImageScale() {
        return getLocalInt("viewer.maxImageScale", 500);
    }

    /**
     * isRememberImageZoom.
     *
     * @return true if the image zoom level is remembered between page navigation, false otherwise
     * @should return correct value
     */
    public boolean isRememberImageZoom() {
        return getLocalBoolean("viewer.rememberImageZoom[@enabled]", false);
    }

    /**
     * isRememberImageRotation.
     *
     * @return true if the image rotation is remembered between page navigation, false otherwise
     * @should return correct value
     */
    public boolean isRememberImageRotation() {
        return getLocalBoolean("viewer.rememberImageRotation[@enabled]", false);
    }

    /**
     * getDfgViewerUrl.
     *
     * @return the configured DFG Viewer base URL
     * @should return correct value
     */
    public String getDfgViewerUrl() {
        return getLocalString("urls.dfg-viewer", "https://dfg-viewer.de/v2?set[mets]=");
    }

    /**
     * 
     * @return the configured Solr field used as the DFG Viewer source file field
     * @should return correct value
     */
    public String getDfgViewerSourcefileField() {
        return getLocalString("urls.dfg-viewer[@sourcefileField]");
    }

    /**
     * 
     * @param prefix Optional prefix for filtering
     * @return List of type attribute values of matching lists
     * @should return all metadataList types if prefix empty
     * @should return only types matching the given prefix
     */
    public List<String> getMetadataListTypes(String prefix) {
        List<HierarchicalConfiguration<ImmutableNode>> metadataLists = getLocalConfigurationsAt("metadata.metadataList");
        if (metadataLists == null) {
            logger.error("no metadata lists found");
            return new ArrayList<>(); // must be a mutable list!
        }
        // TODO Combine local and global types?

        List<String> ret = new ArrayList<>();
        for (HierarchicalConfiguration<ImmutableNode> metadataList : metadataLists) {
            String type = metadataList.getString(XML_PATH_ATTRIBUTE_TYPE);
            if (StringUtils.isEmpty(prefix) || type.startsWith(prefix)) {
                ret.add(type);
            }
        }

        return ret;
    }

    /**
     * 
     * @param type metadata list type attribute value
     * @param template template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @param topstructValueFallbackDefaultValue default value for topstructValueFallback attribute
     * @return List of metadata configurations
     * @should throw IllegalArgumentException if type null
     * @should return empty list if list type not found
     */
    public List<Metadata> getMetadataConfigurationForTemplate(String type, String template, boolean fallbackToDefaultTemplate,
            boolean topstructValueFallbackDefaultValue) {
        return getMetadataListItemsForTemplate(type, template, fallbackToDefaultTemplate, topstructValueFallbackDefaultValue).stream()
                .filter(item -> item instanceof Metadata)
                .map(item -> (Metadata) item)
                .collect(Collectors.toList());
    }

    /**
     * 
     * @param type metadata list type attribute value
     * @param template template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @param topstructValueFallbackDefaultValue default value for topstructValueFallback attribute
     * @return List of metadata configurations
     * @should throw IllegalArgumentException if type null
     * @should return empty list if no metadata lists configured
     * @should return empty list if metadataList contains no templates
     * @should return empty list if list type not found
     */
    public List<MetadataListElement> getMetadataListItemsForTemplate(String type, String template, boolean fallbackToDefaultTemplate,
            boolean topstructValueFallbackDefaultValue) {
        // logger.trace("getMetadataConfigurationForTemplate: {}/{}", type, template); //NOSONAR Debug
        if (type == null) {
            throw new IllegalArgumentException("type may not be null");
        }

        List<HierarchicalConfiguration<ImmutableNode>> allMetadataLists = new ArrayList<>();

        // Local lists
        List<HierarchicalConfiguration<ImmutableNode>> metadataLists = getLocalConfigurationsAt("metadata.metadataList");
        if (metadataLists != null) {
            allMetadataLists.addAll(metadataLists);
        }
        // Global lists
        metadataLists = getLocalConfigurationsAt(getConfig(), null, "metadata.metadataList");
        if (metadataLists != null) {
            allMetadataLists.addAll(metadataLists);
        }

        if (allMetadataLists.isEmpty()) {
            logger.trace("no metadata lists found");
            return new ArrayList<>(); // must be a mutable list!
        }

        for (HierarchicalConfiguration<ImmutableNode> metadataList : allMetadataLists) {
            if (type.equals(metadataList.getString(XML_PATH_ATTRIBUTE_TYPE))) {
                List<HierarchicalConfiguration<ImmutableNode>> templateList = metadataList.configurationsAt("template");
                if (templateList.isEmpty()) {
                    logger.trace("{}  templates found for type {}", templateList.size(), type);
                    return new ArrayList<>(); // must be a mutable list!
                }

                return getMetadataListItemsForTemplate(template, templateList, fallbackToDefaultTemplate, topstructValueFallbackDefaultValue);
            }
        }

        return new ArrayList<>(); // must be a mutable list!
    }

    /**
     * 
     * @param type metadata list type attribute value
     * @return Map&lt;String, List&lt;Metadata&gt;&gt;
     * @should return correct config
     * @should return empty list if list type not found
     */
    public Map<String, List<Metadata>> getMetadataTemplates(String type) {
        try {
            return getMetadataTemplates(type, true, true);
        } catch (IllegalArgumentException e) {
            return Collections.emptyMap();
        }
    }

    /**
     * 
     * @param type metadata list type attribute value
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @param topstructValueFallbackDefaultValue default value for topstructValueFallback attribute
     * @return Map&lt;String, List&lt;Metadata&gt;&gt;
     */
    public Map<String, List<Metadata>> getMetadataTemplates(String type, boolean fallbackToDefaultTemplate,
            boolean topstructValueFallbackDefaultValue) {
        if (type == null) {
            throw new IllegalArgumentException("type may not be null");
        }

        List<HierarchicalConfiguration<ImmutableNode>> allMetadataLists = new ArrayList<>();

        // Local lists
        List<HierarchicalConfiguration<ImmutableNode>> metadataLists = getLocalConfigurationsAt("metadata.metadataList");
        if (metadataLists != null) {
            allMetadataLists.addAll(metadataLists);
        }
        // Global lists
        metadataLists = getLocalConfigurationsAt(getConfig(), null, "metadata.metadataList");
        if (metadataLists != null) {
            allMetadataLists.addAll(metadataLists);
        }

        if (allMetadataLists.isEmpty()) {
            logger.trace("no metadata lists found");
            return new HashMap<>(); // must be a mutable list!
        }

        Map<String, List<Metadata>> map = new HashMap<>();
        for (HierarchicalConfiguration<ImmutableNode> metadataList : allMetadataLists) {
            if (type.equals(metadataList.getString(XML_PATH_ATTRIBUTE_TYPE))) {
                List<HierarchicalConfiguration<ImmutableNode>> templateList = metadataList.configurationsAt("template");
                for (HierarchicalConfiguration<ImmutableNode> templateConfig : templateList) {
                    String template = templateConfig.getString("[@name]", VALUE_DEFAULT);
                    map.put(template, getMetadataForTemplate(template, templateList, fallbackToDefaultTemplate, topstructValueFallbackDefaultValue));
                }

            }
        }
        return map;
    }

    /**
     * Returns the list of configured metadata for search hit elements.
     *
     * @param template template name to look up
     * @should return correct template configuration
     * @should return default template configuration if requested not found
     * @should return default template if template is null
     * @return a list of configured Metadata definitions for search hit elements of the given template
     */
    public List<Metadata> getSearchHitMetadataForTemplate(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("metadata.searchHitMetadataList.template");
        if (templateList != null && !templateList.isEmpty()) {
            logger.warn("Old <searchHitMetadataList> configuration found - please migrate to <metadataList type=\"searchHit\">.");
            return getMetadataForTemplate(template, templateList, true, true);
        }

        return getMetadataConfigurationForTemplate(METADATA_LIST_TYPE_SEARCH_HIT, template, true, true);
    }

    /**
     * Returns the list of configured metadata for pages.
     *
     * @param template template name to look up
     * @should return correct template configuration
     * @should return default template configuration if requested not found
     * @should return default template if template is null
     * @return a list of configured Metadata definitions for page elements of the given template
     */
    public List<Metadata> getPageMetadataForTemplate(String template) {
        return getMetadataConfigurationForTemplate(METADATA_LIST_TYPE_PAGE, template, true, true);
    }

    /**
     * Returns the list of configured metadata for {@link Highlight}s which reference a record.
     *
     * @param template template name to look up
     * @should return default template configuration if requested not found
     * @return a list of configured Metadata definitions for highlighted record references of the given template
     */
    public List<Metadata> getHighlightMetadataForTemplate(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("metadata.highlightMetadataList.template");
        if (templateList != null && !templateList.isEmpty()) {
            logger.warn("Old <searchHitMetadataList> configuration found - please migrate to <metadataList type=\"searchHit\">.");
            return getMetadataForTemplate(template, templateList, true, true);
        }

        return getMetadataConfigurationForTemplate("highlight", template, true, true);
    }

    /**
     *
     * @return the list of configured metadata view configurations
     * @should return all configured values
     */
    public List<MetadataView> getMetadataViews() {
        List<HierarchicalConfiguration<ImmutableNode>> metadataPageList = getLocalConfigurationsAt("metadata.metadataView");
        if (metadataPageList == null) {
            metadataPageList = getLocalConfigurationsAt("metadata.mainMetadataList");
            if (metadataPageList != null) {
                logger.warn("Old <mainMetadataList> configuration found - please migrate to <metadataView>.");
                return Collections.singletonList(new MetadataView());
            }
            return new ArrayList<>();
        }

        List<MetadataView> ret = new ArrayList<>(metadataPageList.size());
        for (HierarchicalConfiguration<ImmutableNode> metadataView : metadataPageList) {
            int index = metadataView.getInt("[@index]", 0);
            String label = metadataView.getString(XML_PATH_ATTRIBUTE_LABEL);
            String url = metadataView.getString(XML_PATH_ATTRIBUTE_URL, "");
            String condition = metadataView.getString(XML_PATH_ATTRIBUTE_CONDITION);
            MetadataViewLocation location = MetadataViewLocation.getByName(metadataView.getString("[@location]", "sidebar"));
            MetadataView view = new MetadataView().setIndex(index).setLabel(label).setUrl(url).setCondition(condition).setLocation(location);
            ret.add(view);
        }

        return ret;
    }

    /**
     *
     * @param index zero-based index of the metadataView element to use
     * @param template template name to look up
     * @return List of configured <code>Metadata</code> fields for the given template
     * @should return correct template configuration
     * @should return default template configuration if template not found
     * @should return default template if template is null
     */
    public List<Metadata> getMainMetadataForTemplate(int index, String template) {
        return getMainMetadataListItemsForTemplate(index, template).stream()
                .filter(item -> item instanceof Metadata)
                .map(item -> (Metadata) item)
                .toList();
    }

    /**
     *
     * @param index zero-based index of the metadataView element to use
     * @param template template name to look up
     * @return List of configured <code>Metadata</code> fields for the given template
     * @should return non null result
     */
    public List<MetadataListElement> getMainMetadataListItemsForTemplate(int index, String template) {
        logger.trace("getMainMetadataForTemplate: {}", template);
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("metadata.metadataView(" + index + ").template");
        if (templateList == null) {
            templateList = getLocalConfigurationsAt("metadata.metadataView.template");
            if (templateList == null) {
                templateList = getLocalConfigurationsAt("metadata.mainMetadataList.template");
                // Old configuration fallback
                if (templateList != null) {
                    logger.warn("Old <mainMetadataList> configuration found - please migrate to <metadataView>.");
                } else {
                    return new ArrayList<>();
                }
            }
        }

        return getMetadataListItemsForTemplate(template, templateList, true, false);
    }

    /**
     * Returns the list of configured metadata for the sidebar.
     *
     * @param template Template name
     * @return List of configured metadata for configured fields
     * @should return correct template configuration
     * @should return empty list if template not found
     * @should return empty list if template is null
     */
    public List<Metadata> getSidebarMetadataForTemplate(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("metadata.sideBarMetadataList.template");
        if (templateList != null && !templateList.isEmpty()) {
            logger.warn("Old <sideBarMetadataList> configuration found - please migrate to <metadataList type=\"sideBar\">.");
            return getMetadataForTemplate(template, templateList, false, false);
        }

        return getMetadataConfigurationForTemplate("sideBar", template, false, false);
    }

    /**
     * Returns the list of configured metadata for the archives.
     *
     * @return List of configured metadata for configured fields
     * @should return default template configuration
     */
    public List<Metadata> getArchiveMetadata() {
        return getMetadataConfigurationForTemplate("archive", StringConstants.DEFAULT_NAME, true, false);
    }

    /**
     * Reads metadata configuration for the given template name if it's contained in the given template list. Includes non-metadata elements in the
     * list
     *
     * @param template Requested template name
     * @param templateList List of templates in which to look
     * @param fallbackToDefaultTemplate If true, the _DEFAULT template will be loaded if the given template is not found
     * @param topstructValueFallbackDefaultValue If true, the default value for the parameter attribute "topstructValueFallback" will be the value
     *            passed here
     * @return the list of configured metadata list elements for the resolved template
     */
    private static List<MetadataListElement> getMetadataListItemsForTemplate(String template,
            List<HierarchicalConfiguration<ImmutableNode>> templateList,
            boolean fallbackToDefaultTemplate, boolean topstructValueFallbackDefaultValue) {
        if (templateList == null) {
            return new ArrayList<>();
        }
        HierarchicalConfiguration<ImmutableNode> usingTemplate = selectTemplate(templateList, template, fallbackToDefaultTemplate);
        if (usingTemplate == null) {
            return new ArrayList<>();
        }

        return getMetadataListItemsForTemplate(usingTemplate, topstructValueFallbackDefaultValue);
    }

    /**
     * Reads metadata configuration for the given template name if it's contained in the given template list.
     *
     * @param template Requested template name
     * @param templateList List of templates in which to look
     * @param fallbackToDefaultTemplate If true, the _DEFAULT template will be loaded if the given template is not found
     * @param topstructValueFallbackDefaultValue If true, the default value for the parameter attribute "topstructValueFallback" will be the value
     *            passed here
     * @return the list of configured Metadata objects for the resolved template
     */
    private static List<Metadata> getMetadataForTemplate(String template, List<HierarchicalConfiguration<ImmutableNode>> templateList,
            boolean fallbackToDefaultTemplate, boolean topstructValueFallbackDefaultValue) {
        return getMetadataListItemsForTemplate(template, templateList, fallbackToDefaultTemplate, topstructValueFallbackDefaultValue).stream()
                .filter(item -> item instanceof Metadata)
                .map(item -> (Metadata) item)
                .toList();
    }

    /**
     * Reads metadata configuration for the given template configuration item. Returns empty list if template is null.
     *
     * @param usingTemplate the template configuration node to read metadata from
     * @param topstructValueFallbackDefaultValue Default value for topstructValueFallback, if not explicitly configured
     * @return the list of configured metadata list elements for the given template configuration node
     */
    private static List<MetadataListElement> getMetadataListItemsForTemplate(HierarchicalConfiguration<ImmutableNode> usingTemplate,
            boolean topstructValueFallbackDefaultValue) {
        if (usingTemplate == null) {
            return new ArrayList<>();
        }
        List<HierarchicalConfiguration<ImmutableNode>> elements = usingTemplate.childConfigurationsAt(".");
        if (elements == null) {
            logger.warn("Template '{}' contains no metadata elements.", usingTemplate.getRootElementName());
            return new ArrayList<>();
        }

        List<MetadataListElement> ret = new ArrayList<>(elements.size());
        for (HierarchicalConfiguration<ImmutableNode> sub : elements) {
            if ("fold".equals(sub.getRootElementName())) {
                ret.add(new MetadataListSeparator());
            } else if ("metadata".equals(sub.getRootElementName())) {
                Metadata md = getMetadataFromSubnodeConfig(sub, topstructValueFallbackDefaultValue, 0);
                if (md != null) {
                    ret.add(md);
                }
            }
        }

        return ret;
    }

    /**
     * Selects template from given list and optionally returns default template configuration.
     * 
     * @param templateList list of template configuration nodes to search
     * @param template template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return the matching template configuration node, or the default template if fallback is enabled; null if not found
     */
    static HierarchicalConfiguration<ImmutableNode> selectTemplate(List<HierarchicalConfiguration<ImmutableNode>> templateList, String template,
            boolean fallbackToDefaultTemplate) {
        if (templateList == null) {
            return null;
        }

        HierarchicalConfiguration<ImmutableNode> ret = null;
        HierarchicalConfiguration<ImmutableNode> defaultTemplate = null;
        for (HierarchicalConfiguration<ImmutableNode> subElement : templateList) {
            if (subElement.getString(XML_PATH_ATTRIBUTE_NAME).equals(template)) {
                ret = subElement;
                break;
            } else if (StringConstants.DEFAULT_NAME.equals(subElement.getString(XML_PATH_ATTRIBUTE_NAME))) {
                defaultTemplate = subElement;
            }
        }

        // If the requested template does not exist in the config, use _DEFAULT
        if (ret == null && fallbackToDefaultTemplate) {
            ret = defaultTemplate;
        }

        return ret;
    }

    /**
     * Creates a {@link Metadata} instance from the given subnode configuration.
     *
     * @param sub The subnode configuration
     * @param topstructValueFallbackDefaultValue default value for topstructValueFallback attribute
     * @param indentation indentation level for nested metadata
     * @return the resulting {@link Metadata} instance
     * @should load metadata config attributes correctly
     * @should load icon attributes correctly
     * @should load parameters correctly
     * @should load replace rules correctly
     * @should load child metadata configurations recursively
     */
    static Metadata getMetadataFromSubnodeConfig(HierarchicalConfiguration<ImmutableNode> sub, boolean topstructValueFallbackDefaultValue,
            int indentation) {
        if (sub == null) {
            throw new IllegalArgumentException("sub may not be null");
        }

        String label = sub.getString(XML_PATH_ATTRIBUTE_LABEL);
        String masterValue = sub.getString("[@value]");
        String citationTemplate = sub.getString("[@citationTemplate]");
        boolean group = sub.getBoolean("[@group]", false);
        String key = sub.getString("[@key]", label);
        boolean singleString = sub.getBoolean("[@singleString]", true);
        boolean topstructOnly = sub.getBoolean("[@topstructOnly]", false);
        int number = sub.getInt("[@number]", -1);
        int type = sub.getInt(XML_PATH_ATTRIBUTE_TYPE, 0);
        boolean hideIfOnlyMetadataField = sub.getBoolean("[@hideIfOnlyMetadataField]", false);
        String labelField = sub.getString("[@labelField]");
        String sortField = sub.getString("[@sortField]");
        String separator = sub.getString("[@separator]");
        String icon = sub.getString(XML_PATH_ATTRIBUTE_ICON);
        boolean iconFilled = sub.getBoolean("[@iconFilled]", false);
        String filterQuery = sub.getString("filterQuery", "");
        List<HierarchicalConfiguration<ImmutableNode>> params = sub.configurationsAt("param");
        List<MetadataParameter> paramList = null;
        if (params != null) {
            paramList = new ArrayList<>(params.size());
            for (HierarchicalConfiguration<ImmutableNode> sub2 : params) {
                paramList.add(MetadataParameter.createFromConfig(sub2, topstructValueFallbackDefaultValue));
            }
        }

        Metadata ret = new Metadata(label, key, masterValue, paramList)
                .setType(type)
                .setGroup(group)
                .setNumber(number)
                .setSingleString(singleString)
                .setHideIfOnlyMetadataField(hideIfOnlyMetadataField)
                .setTopstructOnly(topstructOnly)
                .setCitationTemplate(citationTemplate)
                .setLabelField(labelField)
                .setSortField(sortField)
                .setSeparator(separator)
                .setIcon(icon)
                .setIconFilled(iconFilled)
                .setIndentation(indentation)
                .setFilterQuery(filterQuery);

        // Recursively add nested metadata configurations
        List<HierarchicalConfiguration<ImmutableNode>> children = sub.configurationsAt("metadata");
        if (children != null && !children.isEmpty()) {
            for (HierarchicalConfiguration<ImmutableNode> child : children) {
                Metadata childMetadata = getMetadataFromSubnodeConfig(child, topstructValueFallbackDefaultValue, indentation + 1);
                childMetadata.setParentMetadata(ret);
                ret.getChildMetadata().add(childMetadata);
            }
        }

        return ret;
    }

    /**
     * getNormdataFieldsForTemplate.
     *
     * @param template Template name
     * @return List of normdata fields configured for the given template name
     * @should return correct template configuration
     */
    public List<String> getNormdataFieldsForTemplate(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("metadata.normdataList.template");
        if (templateList == null) {
            return new ArrayList<>();
        }

        HierarchicalConfiguration<ImmutableNode> usingTemplate = null;
        for (HierarchicalConfiguration<ImmutableNode> subElement : templateList) {
            if (subElement.getString(XML_PATH_ATTRIBUTE_NAME).equals(template)) {
                usingTemplate = subElement;
                break;
            }
        }
        if (usingTemplate == null) {
            return new ArrayList<>();
        }

        return getLocalList(usingTemplate, null, "field", null);
    }

    /**
     * getTocLabelConfiguration.
     *
     * @should return correct template configuration
     * @should return default template configuration if template not found
     * @param template template name to look up
     * @return a list of Metadata definitions used for generating TOC entry labels for the given template
     */
    public List<Metadata> getTocLabelConfiguration(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("toc.labelConfig.template");
        if (templateList == null) {
            return new ArrayList<>();
        }

        return getMetadataForTemplate(template, templateList, true, false);
    }

    public float getGeomapClusterDistanceMultiplier() {
        return getLocalFloat("maps.cluster.distanceMultiplier", 1.0f);
    }

    public int getGeomapClusterRadius() {
        return getLocalInt("maps.cluster.radius", 80);
    }

    public Integer getGeomapDisableClusteringAtZoom() {
        String value = getLocalString("maps.cluster.disableAtZoom", "");
        if (StringTools.isInteger(value)) {
            return Integer.parseInt(value);
        } else {
            return null;
        }
    }

    public MetadataListElement getGeoMapFeatureConfiguration(String option, String template) {
        return getGeomapFeatureConfigurations(option).getOrDefault(template, new Metadata());
    }

    public String getMetadataListForGeomapMarkerConfig(String option) {

        if (StringUtils.isBlank(option)) {
            return "";
        }

        List<HierarchicalConfiguration<ImmutableNode>> options = getLocalConfigurationsAt("maps.metadata.option");

        return options.stream()
                .filter(config -> option.equals(config.getString("[@name]", "_DEFAULT")))
                .findAny()
                .map(config -> config.getString("marker[@metadataList]", ""))
                .orElse("");
    }

    public String getMetadataListForGeomapItemConfig(String option) {

        if (StringUtils.isBlank(option)) {
            return "";
        }

        List<HierarchicalConfiguration<ImmutableNode>> options = getLocalConfigurationsAt("maps.metadata.option");

        return options.stream()
                .filter(config -> option.equals(config.getString("[@name]", "_DEFAULT")))
                .findAny()
                .map(config -> config.getString("item[@metadataList]", ""))
                .orElse("");
    }

    public Map<String, Metadata> getGeomapFeatureConfigurations(String option) {
        if (StringUtils.isBlank(option)) {
            return Collections.emptyMap();
        }

        List<HierarchicalConfiguration<ImmutableNode>> options = getLocalConfigurationsAt("maps.metadata.option");

        return options.stream()
                .filter(config -> option.equals(config.getString("[@name]", "_DEFAULT")))
                .findAny()
                .map(config -> config.getString("marker[@metadataList]", ""))
                .filter(StringUtils::isNotBlank)
                .map(mdListName -> getMetadataTemplates(mdListName))
                .map(map -> map.entrySet()
                        .stream()
                        .filter(e -> !e.getValue().isEmpty())
                        //map to single Metadata list
                        .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().get(0))))
                .orElse(new HashMap<>());
    }

    public String getGeomapFeatureFeatureSearchFilter(String option) {
        if (StringUtils.isBlank(option)) {
            return "";
        }

        List<HierarchicalConfiguration<ImmutableNode>> options = getLocalConfigurationsAt("maps.metadata.option");

        return options.stream()
                .filter(config -> option.equals(config.getString("[@name]", "_DEFAULT")))
                .findAny()
                .map(config -> config.getString("marker[@searchFilterField]", ""))
                .orElse("");
    }

    public Map<String, Metadata> getGeomapItemConfigurations(String option) {
        if (StringUtils.isBlank(option)) {
            return Collections.emptyMap();
        }

        List<HierarchicalConfiguration<ImmutableNode>> options = getLocalConfigurationsAt("maps.metadata.option");

        return options.stream()
                .filter(config -> option.equals(config.getString("[@name]", "_DEFAULT")))
                .findAny()
                .map(config -> config.getString("item[@metadataList]", ""))
                .filter(StringUtils::isNotBlank)
                .map(mdListName -> getMetadataTemplates(mdListName))
                .map(map -> map.entrySet()
                        .stream()
                        .filter(e -> !e.getValue().isEmpty())
                        //map to single Metadata list
                        .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().get(0))))
                .orElse(new HashMap<>());
    }

    /**
     * @return the list of configured geo map feature title options as select items
     * @should return collection with 3 elements
     */
    public List<SelectItem> getGeomapFeatureTitleOptions() {
        List<HierarchicalConfiguration<ImmutableNode>> configs = getLocalConfigurationsAt("maps.metadata.option");
        if (configs != null && !configs.isEmpty()) {
            return configs.stream()
                    .map(config -> {
                        String value = config.getString("[@name]", null);
                        String label = config.getString("[@label]", value); //NOSONAR specific path
                        return new SelectItem(value, label);
                    })
                    .collect(Collectors.toList());
        }

        return Collections.emptyList();
    }

    public View getGeomapDefaultView() {
        double zoom = getLocalFloat("maps.view.zoom", 5f);
        double lng = getLocalFloat("maps.view.center.lng", 11.073397f);
        double lat = getLocalFloat("maps.view.center.lat", 49.451993f);
        return new View(zoom, lng, lat);
    }

    public GeomapItemFilter getGeomapFilter(String name) {
        if (StringUtils.isBlank(name)) {
            return null;
        }
        return getGeomapFilters().stream().filter(f -> name.equals(f.getName())).findAny().orElse(null);
    }

    public List<GeomapItemFilter> getGeomapFilters() {
        HierarchicalConfiguration<ImmutableNode> filtersConfig = this.getLocalConfigurationAt("maps.filters");
        // getLocalConfigurationAt returns null when "maps.filters" is not configured; guard to avoid a NullPointerException (java:S2259)
        if (filtersConfig == null) {
            return new ArrayList<>();
        }
        List<HierarchicalConfiguration<ImmutableNode>> filterConfigs = filtersConfig.configurationsAt("filter");

        List<GeomapItemFilter> filters = new ArrayList<>();
        for (HierarchicalConfiguration<ImmutableNode> config : filterConfigs) {
            String name = config.getString("name", "_DEFAULT");
            String label = config.getString("label", name);
            boolean visible = config.getBoolean("[@visible]", true);
            List<LabeledValue> fields = config.configurationsAt("field").stream().map(c -> {
                String field = c.getString(".");
                String fieldLabel = c.getString("[@label]", "");
                String styleClass = c.getString("[@styleClass]", "");
                return new LabeledValue(field, fieldLabel, styleClass);
            })
                    .collect(Collectors.toList());
            filters.add(new GeomapItemFilter(name, label, visible, fields));
        }
        return filters;
    }

    public List<FeatureSetConfiguration> getRecordGeomapFeatureSetConfigs(String templateName) {
        HierarchicalConfiguration<ImmutableNode> template = selectTemplate(getLocalConfigurationsAt("maps.record.template"), templateName, true);
        if (template != null) {
            List<HierarchicalConfiguration<ImmutableNode>> featureSetConfigs = template.configurationsAt("featureSets.featureSet");
            return featureSetConfigs.stream().map(FeatureSetConfiguration::new).collect(Collectors.toList());
        }

        FeatureSetConfiguration config = new FeatureSetConfiguration("docStruct", "MD_TITLE",
                DataManager.getInstance().getConfiguration().getRecordGeomapMarker(templateName), "", "_DEFAULT", "_DEFAULT",
                "");

        return List.of(config);
    }

    private static Map<String, MetadataListElement> loadGeomapLabelConfigurations(List<HierarchicalConfiguration<ImmutableNode>> templateList) {
        if (templateList == null) {
            return Collections.emptyMap();
        }
        Map<String, MetadataListElement> map = new HashMap<>();
        for (HierarchicalConfiguration<ImmutableNode> template : templateList) {
            String name = template.getString("[@name]", "_DEFAULT");
            MetadataListElement md = getMetadataForTemplate(name, templateList, true, false).stream().findAny().orElse(null);
            if (md != null) {
                map.put(name, md);
            }
        }
        return map;
    }

    /**
     * Returns number of elements displayed per paginator page in a table of contents for anchors and groups. Values below 1 disable pagination (all
     * elements are displayed on the single page).
     *
     * @should return correct value
     * @return a int.
     */
    public int getTocAnchorGroupElementsPerPage() {
        return getLocalInt("toc.tocAnchorGroupElementsPerPage", 0);
    }

    /**
     * Return the layout type for TOCs of anchor records. Defaults to 'list'
     *
     * @return the configured TOC anchor layout type; defaults to {@code "list"}
     */
    public String getTocAnchorLayout() {
        return getLocalString("toc.tocAnchorLayout", "list");
    }

    /**
     * Returns a regex such that all download files which filenames fit this regex should not be visible in the downloads widget. If an empty string
     * is returned, all downloads should remain visible
     *
     * @return a regex or an empty string if no downloads should be hidden
     * @should return configured value
     */
    public List<IFilterConfiguration> getAdditionalFilesDisplayFilters() {
        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("additional-files");
        if (widgetConfig != null) {
            return widgetConfig.configurationsAt("filter")
                    .stream()
                    .map(conf -> {
                        try {
                            return IFilterConfiguration.fromConfiguration(conf);
                        } catch (ConfigurationException e) {
                            logger.error("Error reading configuration for additionalFilesDisplayFilters ", e);
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .toList();
        }

        return Collections.emptyList();

    }

    /**
     *
     * @return Boolean value
     * @should return correct value
     */
    public boolean isDisplaySidebarWidgetCitationCitationRecommendation() {
        return getSidebarWidgetBooleanValue("citation", "citationRecommendation[@enabled]", true);
    }

    /**
     *
     * @return List of available citation style names
     * @should return all configured values
     */
    public List<String> getSidebarWidgetCitationCitationRecommendationStyles() {
        List<String> ret = new ArrayList<>();
        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("citation");
        if (widgetConfig != null) {
            for (Object o : widgetConfig.getList("citationRecommendation.styles.style", new ArrayList<>())) {
                ret.add((String) o);
            }
        }

        return ret;
    }

    /**
     *
     * @return the configured citation recommendation source metadata
     * @should return correct configuration
     */
    public Metadata getSidebarWidgetCitationCitationRecommendationSource() {
        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("citation");
        if (widgetConfig != null) {
            HierarchicalConfiguration<ImmutableNode> sub = null;
            try {
                sub = widgetConfig.configurationAt("citationRecommendation.source.metadata");
            } catch (IllegalArgumentException e) {
                // no or multiple occurrences
            }
            if (sub != null) {
                return getMetadataFromSubnodeConfig(sub, false, 0);
            }
        }

        return new Metadata();
    }

    /**
     *
     * @return Map containing mappings DOCSTRCT -> citeproc type
     * @should return all configured values
     */
    public Map<String, String> getSidebarWidgetCitationCitationRecommendationDocstructMapping() {
        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("citation");
        if (widgetConfig != null) {
            Map<String, String> ret = new HashMap<>();
            widgetConfig.configurationsAt("citationRecommendation.source.csltypes.csltype")
                    .forEach(conf -> ret.put(conf.getString("[@docstrct]"), conf.getString(".")));
            return ret;
        }

        return Collections.emptyMap();
    }

    /**
     *
     * @return Boolean value
     * @should return correct value
     */
    public boolean isDisplaySidebarWidgetCitationCitationLinks() {
        return getSidebarWidgetBooleanValue("citation", "citationLinks[@enabled]", true);
    }

    /**
     *
     * @return the list of configured citation links for the citation widget
     * @should return all configured values
     */
    public List<CitationLink> getSidebarWidgetCitationCitationLinks() {
        List<CitationLink> ret = new ArrayList<>();
        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("citation");
        if (widgetConfig != null) {
            List<HierarchicalConfiguration<ImmutableNode>> links = widgetConfig.configurationsAt("citationLinks.links.link");
            if (links == null || links.isEmpty()) {
                return new ArrayList<>();
            }

            boolean defaultSet = false;
            for (HierarchicalConfiguration<ImmutableNode> sub : links) {
                String type = sub.getString(XML_PATH_ATTRIBUTE_TYPE);
                String level = sub.getString("[@for]");
                String label = sub.getString(XML_PATH_ATTRIBUTE_LABEL);
                String field = sub.getString("[@field]");
                String pattern = sub.getString("[@pattern]");
                String action = sub.getString("[@action]", "clipboard");
                boolean topstructValueFallback = sub.getBoolean("[@topstructValueFallback]", false);
                boolean isDefault = sub.getBoolean("[@default]", false);
                try {
                    CitationLink link = new CitationLink(type, level, action, label).setField(field)
                            .setPattern(pattern)
                            .setTopstructValueFallback(topstructValueFallback);
                    if (isDefault && !defaultSet) {
                        link.setDefaultLink(true);
                        defaultSet = true;
                    }
                    ret.add(link);
                } catch (IllegalArgumentException e) {
                    logger.error(e.getMessage(), e);
                }
            }
        }

        return ret;
    }

    /**
     * Returns a list of configured page download options.
     *
     * @return List of configured <code>DownloadOption</code> items
     * @should return all configured elements
     */
    public List<DownloadOption> getSidebarWidgetDownloadsPageDownloadOptions() {
        List<DownloadOption> ret = new ArrayList<>();
        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("downloads");
        if (widgetConfig != null) {
            List<HierarchicalConfiguration<ImmutableNode>> configs = widgetConfig.configurationsAt("page.downloadOptions.option");
            if (configs != null && !configs.isEmpty()) {
                ret = new ArrayList<>(configs.size());
                for (HierarchicalConfiguration<ImmutableNode> config : configs) {
                    ret.add(new DownloadOption().setLabel(config.getString(XML_PATH_ATTRIBUTE_LABEL))
                            .setFormat(config.getString("[@format]"))
                            .setBoxSizeInPixel(config.getString("[@boxSizeInPixel]")));
                }
            }
        }

        return ret;
    }

    /**
     *
     * @return true if the page download options are enabled in the downloads widget, false otherwise
     * @should return correct value
     */
    public boolean isDisplayWidgetDownloadsDownloadOptions() {
        return getSidebarWidgetBooleanValue("downloads", "page.downloadOptions[@enabled]", true);
    }

    /**
     * 
     * @return true if the PDF page range selector is enabled in the downloads widget, false otherwise
     */
    public boolean isDisplaySidebarWidgetDownloadsPdfPageRange() {
        return getSidebarWidgetBooleanValue("downloads", "pdfPageRange[@enabled]", false);
    }

    /**
     * 
     * @param view Record view name
     * @return List of sidebar widget names to display in the given view (in the intended order)
     * @should return correct values
     * @should fall back to view name prefix if no exact match found
     */
    public List<String> getSidebarWidgetsForView(String view) {
        logger.trace("getSidebarWidgetsForView: {}", view);
        List<String> ret = new ArrayList<>();
        if (StringUtils.isEmpty(view)) {
            return ret;
        }

        HierarchicalConfiguration<ImmutableNode> viewConfig = getSidebarViewConfiguration(view.toLowerCase());
        if (viewConfig != null) {
            for (HierarchicalConfiguration<ImmutableNode> widget : viewConfig.configurationsAt("displayWidget")) {
                ret.add(widget.getString(XML_PATH_ATTRIBUTE_NAME));
            }
        }

        return ret;
    }

    /**
     * 
     * @param view Record view name
     * @param widget Widget name
     * @return true if widget configured as collapsible; false otherwise; default is false
     * @should return correct value
     */
    public boolean isSidebarWidgetForViewCollapsible(String view, String widget) {
        if (StringUtils.isEmpty(view) || StringUtils.isEmpty(widget)) {
            return false;
        }

        HierarchicalConfiguration<ImmutableNode> viewConfig = getSidebarViewConfiguration(view.toLowerCase());
        if (viewConfig != null) {
            for (HierarchicalConfiguration<ImmutableNode> widgetConfig : viewConfig.configurationsAt("displayWidget")) {
                if (widget.equals(widgetConfig.getString(XML_PATH_ATTRIBUTE_NAME))) {
                    return widgetConfig.getBoolean("[@collapsible]", false);
                }
            }
        }

        return false;
    }

    /**
     * 
     * @param view Record view name
     * @param widget Widget name
     * @return true if widget configured as collapsed by default; false otherwise; default is false
     * @should return correct value
     */
    public boolean isSidebarWidgetForViewCollapsedByDefault(String view, String widget) {
        if (StringUtils.isEmpty(view) || StringUtils.isEmpty(widget)) {
            return false;
        }

        HierarchicalConfiguration<ImmutableNode> viewConfig = getSidebarViewConfiguration(view.toLowerCase());
        if (viewConfig != null) {
            for (HierarchicalConfiguration<ImmutableNode> widgetConfig : viewConfig.configurationsAt("displayWidget")) {
                if (widget.equals(widgetConfig.getString(XML_PATH_ATTRIBUTE_NAME))) {
                    return widgetConfig.getBoolean("[@collapsedByDefault]", false);
                }
            }
        }

        return false;
    }

    /**
     *
     * @param view Record view name
     * @param widget Widget name
     * @return true if widget configured as enabled; false otherwise; default is false
     * @should return correct value
     */
    public boolean isSidebarWidgetForViewEnabled(String view, String widget) {
        if (StringUtils.isEmpty(view) || StringUtils.isEmpty(widget)) {
            return false;
        }

        HierarchicalConfiguration<ImmutableNode> viewConfig = getSidebarViewConfiguration(view.toLowerCase());
        if (viewConfig != null) {
            for (HierarchicalConfiguration<ImmutableNode> widgetConfig : viewConfig.configurationsAt("displayWidget")) {
                if (widget.equals(widgetConfig.getString(XML_PATH_ATTRIBUTE_NAME))) {
                    return widgetConfig.getBoolean("[@enabled]", false);
                }
            }
        }

        return false;
    }

    /**
     *
     * @param view Record view name
     * @param widget Widget name
     * @return true if widget configured to display its expanded variant; false otherwise; default is false
     * @should return correct value
     */
    public boolean isSidebarWidgetForViewExpanded(String view, String widget) {
        if (StringUtils.isEmpty(view) || StringUtils.isEmpty(widget)) {
            return false;
        }

        HierarchicalConfiguration<ImmutableNode> viewConfig = getSidebarViewConfiguration(view.toLowerCase());
        if (viewConfig != null) {
            for (HierarchicalConfiguration<ImmutableNode> widgetConfig : viewConfig.configurationsAt("displayWidget")) {
                if (widget.equals(widgetConfig.getString(XML_PATH_ATTRIBUTE_NAME))) {
                    return widgetConfig.getBoolean("[@expanded]", false);
                }
            }
        }

        return false;
    }

    /**
     * @return maximum number of related records shown in the content section; default is 3
     * @should return correct value
     */
    public int getSidebarWidgetRelatedGroupsMaxResults() {
        return getSidebarWidgetIntValue("related-groups", "maxResults", 3);
    }

    /**
     * @return solr field used for sorting related records; default is SORT_YEARPUBLISH (newest publication year first)
     * @should return correct value
     */
    public String getSidebarWidgetRelatedGroupsSortField() {
        return getSidebarWidgetStringValue("related-groups", "sortField", "SORT_YEARPUBLISH");
    }

    /**
     * @return sort order for related records (asc or desc); default is desc
     * @should return correct value
     */
    public String getSidebarWidgetRelatedGroupsSortOrder() {
        return getSidebarWidgetStringValue("related-groups", "sortOrder", "desc");
    }

    /**
     * @return maximum number of recommended records shown in the recommendations section; default is 4
     * @should return correct value
     */
    public int getSidebarWidgetRecommendationsMaxResults() {
        return getSidebarWidgetIntValue("recommendations", "maxResults", 4);
    }

    /**
     * @return fields entries whose type attribute equals "identifier"; defaults to [IdentifierRelatedWork]
     * @should return correct value
     */
    public List<String> getSidebarWidgetRecommendationsIdentifierFields() {
        List<String> ret = new ArrayList<>();
        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("recommendations");
        if (widgetConfig != null) {
            for (HierarchicalConfiguration<ImmutableNode> fc : widgetConfig.configurationsAt("fields.field")) {
                if ("identifier".equals(fc.getString("[@type]"))) {
                    String value = fc.getString("");
                    if (value != null && !value.isBlank()) {
                        ret.add(value);
                    }
                }
            }
        }
        if (ret.isEmpty()) {
            ret.add("IdentifierRelatedWork");
        }
        return ret;
    }

    /**
     * @return fields entries without a type attribute, used as the content-similarity fallback; defaults to [MD_TOPIC]
     * @should return correct value
     */
    public List<String> getSidebarWidgetRecommendationsFallbackFields() {
        List<String> ret = new ArrayList<>();
        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("recommendations");
        if (widgetConfig != null) {
            for (HierarchicalConfiguration<ImmutableNode> fc : widgetConfig.configurationsAt("fields.field")) {
                if (fc.getString("[@type]") == null) {
                    String value = fc.getString("");
                    if (value != null && !value.isBlank()) {
                        ret.add(value);
                    }
                }
            }
        }
        if (ret.isEmpty()) {
            ret.add("MD_TOPIC");
        }
        return ret;
    }

    /**
     * isBrowsingMenuEnabled.
     *
     * @should return correct value
     * @return true if the browsing menu is enabled, false otherwise
     */
    public boolean isBrowsingMenuEnabled() {
        return getLocalBoolean("metadata.browsingMenu[@enabled]", false);
    }

    /**
     * getBrowsingMenuIndexSizeThreshold.
     *
     * @return Solr doc count threshold for browsing term calculation
     * @should return correct value
     */
    public int getBrowsingMenuIndexSizeThreshold() {
        return getLocalInt("metadata.browsingMenu.indexSizeThreshold", 100000);
    }

    /**
     * getBrowsingMenuHitsPerPage.
     *
     * @should return correct value
     * @return a int.
     */
    public int getBrowsingMenuHitsPerPage() {
        return getLocalInt("metadata.browsingMenu.hitsPerPage", 50);
    }

    /**
     * Returns the list of index fields to be used for term browsing.
     *
     * @return a list of configured index fields to be used for term browsing in the browsing menu
     * @should return all configured elements
     */
    public List<BrowsingMenuFieldConfig> getBrowsingMenuFields() {
        List<HierarchicalConfiguration<ImmutableNode>> fields = getLocalConfigurationsAt("metadata.browsingMenu.luceneField");
        if (fields != null && !fields.isEmpty()) {
            logger.warn("Old <luceneField> configuration found - please migrate to <field>.");
        } else {
            fields = getLocalConfigurationsAt("metadata.browsingMenu.field");
        }
        if (fields == null) {
            return new ArrayList<>();
        }

        List<BrowsingMenuFieldConfig> ret = new ArrayList<>(fields.size());
        for (HierarchicalConfiguration<ImmutableNode> sub : fields) {
            String field = sub.getString(".");
            String sortField = sub.getString("[@sortField]");
            String filterQuery = sub.getString("[@filterQuery]");
            boolean translate = sub.getBoolean("[@translate]", false);
            boolean recordsAndAnchorsOnly = sub.getBoolean("[@recordsAndAnchorsOnly]", false);
            boolean alwaysApplyFilter = sub.getBoolean("[@alwaysApplyFilter]", false);
            boolean skipInWidget = sub.getBoolean("[@skipInWidget]", false);
            BrowsingMenuFieldConfig bmfc =
                    new BrowsingMenuFieldConfig(field, sortField, filterQuery)
                            .setTranslate(translate)
                            .setAlwaysApplyFilter(alwaysApplyFilter)
                            .setSkipInWidget(skipInWidget)
                            .setRecordsAndAnchorsOnly(recordsAndAnchorsOnly);
            ret.add(bmfc);
        }

        return ret;
    }

    /**
     *
     * @return the configured leading characters to ignore when sorting the browsing menu
     * @should return correct value
     */
    public String getBrowsingMenuSortingIgnoreLeadingChars() {
        return getLocalString("metadata.browsingMenu.sorting.ignoreLeadingChars");
    }

    /**
     * getDocstrctWhitelistFilterQuery.
     *
     * @should return correct value
     * @return the configured Solr filter query restricting indexed document structure types
     */
    public String getDocstrctWhitelistFilterQuery() {
        return getLocalString("search.docstrctWhitelistFilterQuery", SearchHelper.DEFAULT_DOCSTRCT_WHITELIST_FILTER_QUERY);
    }

    /**
     * getCollectionSplittingChar.
     *
     * @param field collection Solr field name to look up
     * @should return correct value
     * @return the configured hierarchy splitting character for the given collection field
     */
    public String getCollectionSplittingChar(String field) {
        HierarchicalConfiguration<ImmutableNode> subConfig = getCollectionConfiguration(field);
        if (subConfig != null) {
            return subConfig.getString("splittingCharacter", ".");
        }

        return getLocalString("collections.splittingCharacter", ".");
    }

    /**
     * Returns the config block for the given field.
     *
     * @param field collection Solr field name
     * @return the configuration block for the given collection Solr field, or null if not found
     */
    private HierarchicalConfiguration<ImmutableNode> getCollectionConfiguration(String field) {
        List<HierarchicalConfiguration<ImmutableNode>> collectionList = getLocalConfigurationsAt("collections.collection");
        if (collectionList == null) {
            return null;
        }

        for (HierarchicalConfiguration<ImmutableNode> subElement : collectionList) {
            if (subElement.getString("[@field]").equals(field)) {
                return subElement;

            }
        }

        return null;
    }

    /**
     * 
     * @return the list of configured collection Solr field names
     * @should return collection with 3 elements
     */
    public List<String> getConfiguredCollectionFields() {
        List<String> list = getLocalList("collections.collection[@field]");
        if (list == null || list.isEmpty()) {
            return Collections.singletonList("DC");
        }

        return list;
    }

    /**
     * Gets all configured sortOrders for collections in the given field, mapped against a regex matching the collection(s).
     *
     * <p>
     * Whether subcollections should be sorted according to the sortOrder.
     * 
     * @param field the solr fild on which the collection is based
     * @return a map of regular expressions matching collection names and associated sortOrders
     * @should return collection with 3 elements
     */
    public Map<String, String> getCollectionSortOrders(String field) {

        HierarchicalConfiguration<ImmutableNode> collection = getCollectionConfiguration(field);
        if (collection != null) {
            List<HierarchicalConfiguration<ImmutableNode>> sortOrders = collection.configurationsAt("sorting.sortOrder");
            return sortOrders.stream().collect(Collectors.toMap(conf -> conf.getString("[@collections]"), conf -> conf.getString(".")));
        }

        return Collections.emptyMap();
    }

    /**
     * getCollectionSorting.
     *
     * @param field collection Solr field name to look up
     * @return a list of DcSortingList objects defining the configured collection sort order for the given field
     * @should return all configured elements
     */
    public List<DcSortingList> getCollectionSorting(String field) {

        List<DcSortingList> superlist = new ArrayList<>();
        HierarchicalConfiguration<ImmutableNode> collection = getCollectionConfiguration(field);
        if (collection == null) {
            return superlist;
        }

        superlist.add(new DcSortingList(getLocalList("sorting.collection")));
        List<HierarchicalConfiguration<ImmutableNode>> listConfigs = collection.configurationsAt("sorting.sortingList");
        for (HierarchicalConfiguration<ImmutableNode> listConfig : listConfigs) {
            String sortAfter = listConfig.getString("[@sortAfter]", null);
            List<String> collectionList = getLocalList(listConfig, null, "collection", Collections.<String> emptyList());
            superlist.add(new DcSortingList(sortAfter, collectionList));
        }
        return superlist;
    }

    /**
     * Returns collection names to be omitted from search results, listings etc.
     *
     * @param field collection Solr field name to look up
     * @return a list of collection names to be omitted from search results and listings for the given field
     * @should return all configured elements
     */
    public List<String> getCollectionBlacklist(String field) {
        HierarchicalConfiguration<ImmutableNode> collection = getCollectionConfiguration(field);
        if (collection == null) {
            return new ArrayList<>();
        }
        return getLocalList(collection, null, "blacklist.collection", Collections.<String> emptyList());
    }

    /**
     * Returns the index field by which records in the collection with the given name are to be sorted in a listing.
     *
     * @param field collection Solr field name to look up
     * @return a map of collection name patterns to their configured default sort fields for the given collection field
     * @should return all fields
     */
    public Map<String, String> getCollectionDefaultSortFields(String field) {
        Map<String, String> map = new HashMap<>();
        HierarchicalConfiguration<ImmutableNode> collection = getCollectionConfiguration(field);
        if (collection == null) {
            return map;
        }

        List<HierarchicalConfiguration<ImmutableNode>> fields = collection.configurationsAt("defaultSortFields.field");
        if (fields == null) {
            return map;
        }

        for (HierarchicalConfiguration<ImmutableNode> sub : fields) {
            String key = sub.getString("[@collection]");
            String value = sub.getString("");
            map.put(key, value);
        }
        return map;
    }

    /**
     * getCollectionDisplayNumberOfVolumesLevel.
     *
     * @param field collection Solr field name to look up
     * @should return correct value
     * @return a int.
     */
    public int getCollectionDisplayNumberOfVolumesLevel(String field) {
        HierarchicalConfiguration<ImmutableNode> collection = getCollectionConfiguration(field);
        if (collection == null) {
            return 0;
        }
        return collection.getInt("displayNumberOfVolumesLevel", 0);
    }

    /**
     * getCollectionDisplayDepthForSearch.
     *
     * @param field collection Solr field name to look up
     * @should return correct value
     * @return a int.
     * @should return 1 if no collection config was found
     */
    public int getCollectionDisplayDepthForSearch(String field) {

        HierarchicalConfiguration<ImmutableNode> collection = getCollectionConfiguration(field);
        if (collection == null) {
            return -1;
        }
        return collection.getInt("displayDepthForSearch", -1);
    }

    /**
     * getCollectionHierarchyField.
     *
     * @return the first configured collection Solr field for which hierarchy breadcrumbs are enabled, or null if none
     * @should return first field where hierarchy enabled
     */
    public String getCollectionHierarchyField() {

        for (String field : getConfiguredCollections()) {
            if (isAddCollectionHierarchyToBreadcrumbs(field)) {
                return field;
            }
        }

        return null;
    }

    /**
     * isAddCollectionHierarchyToBreadcrumbs.
     *
     * @param field collection Solr field name to look up
     * @should return correct value
     * @should return false if no collection config was found
     * @return true if the collection hierarchy is added to the breadcrumb trail for the given field, false otherwise
     */
    public boolean isAddCollectionHierarchyToBreadcrumbs(String field) {
        HierarchicalConfiguration<ImmutableNode> collection = getCollectionConfiguration(field);
        if (collection == null) {
            return false;
        }
        return collection.getBoolean("addHierarchyToBreadcrumbs", false);
    }

    /**
     * getSolrUrl.
     *
     * @should return correct value
     * @return the configured Solr base URL without a trailing slash
     */
    public String getSolrUrl() {
        String value = getLocalString("urls.solr", "http://localhost:8089/solr");
        if (value.charAt(value.length() - 1) == '/') {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    /**
     * getDownloadUrl.
     *
     * @should return correct value
     * @return the configured download base URL with a trailing slash
     * @deprecated because download uri is now built from request in {@link DownloadBean}
     */
    @Deprecated(since = "25.11")
    public String getDownloadUrl() {
        String urlString = getLocalString("urls.download", "http://localhost:8080/viewer/download/");
        if (!urlString.endsWith("/")) {
            urlString = urlString + "/";
        }
        if (!urlString.endsWith("download/")) {
            urlString = urlString + "download/";
        }
        return urlString;
    }

    /**
     * Get the base url of the viewer. This is the url up to the context path. The returned url always ends with a '/'
     * 
     * @return The base viewer url
     */
    public String getViewerBaseUrl() {
        String urlString = getLocalString("urls.base");
        if (urlString == null) {
            urlString = getRestApiUrl().replaceAll("api/v1/?", "");
        } else if (!urlString.endsWith("/")) {
            urlString = urlString + "/";
        }
        return urlString;
    }

    /**
     * getRestApiUrl.
     *
     * @return The url to the viewer REST API as configured in the config_viewer. The url always ends with "/"
     */
    public String getRestApiUrl() {
        String urlString = getLocalString("urls.rest");
        if (urlString == null) {
            urlString = "localhost:8080/default-viewer/rest";
        }

        if (!urlString.endsWith("/")) {
            urlString += "/";
        }

        return urlString;
    }

    /**
     * url to rest api url for record media files. Always ends with a slash
     *
     * @return the configured IIIF API base URL, always ending with a slash
     */
    public String getIIIFApiUrl() {
        String urlString = getLocalString("urls.iiif", getRestApiUrl());
        if (!urlString.endsWith("/")) {
            urlString += "/";
        }
        return urlString;
    }

    /**
     * 
     * @return true if the IIIF API URL is used for CMS media file URLs instead of the default URL, false otherwise
     */
    public boolean isUseIIIFApiUrlForCmsMediaUrls() {
        return getLocalBoolean("urls.iiif[@useForCmsMedia]", true);
    }

    /**
     * getSourceFileUrl.
     *
     * @should return correct value
     * @return the configured URL for accessing source (METS/LIDO) metadata files
     */
    public String getSourceFileUrl() {
        return getLocalString("urls.metadata.sourcefile");
    }

    /**
     * getMarcUrl.
     *
     * @should return correct value
     * @return the configured URL for accessing MARC metadata records
     */
    public String getMarcUrl() {
        return getLocalString("urls.metadata.marc");
    }

    /**
     * getDcUrl.
     *
     * @should return correct value
     * @return the configured URL for accessing Dublin Core metadata records
     */
    public String getDcUrl() {
        return getLocalString("urls.metadata.dc");
    }

    /**
     * getEseUrl.
     *
     * @should return correct value
     * @return the configured URL for accessing ESE metadata records
     */
    public String getEseUrl() {
        return getLocalString("urls.metadata.ese");
    }

    /**
     * getSearchHitsPerPageValues.
     *
     * @should return all values
     * @return List of configured values
     */
    public List<Integer> getSearchHitsPerPageValues() {
        List<String> values = getLocalList("search.hitsPerPage.value");
        if (values.isEmpty()) {
            return new ArrayList<>();
        }

        List<Integer> ret = new ArrayList<>(values.size());
        for (String value : values) {
            try {
                ret.add(Integer.valueOf(value));
            } catch (NumberFormatException e) {
                logger.error("Configured hits per page value not a number: {}", value);
            }
        }

        return ret;
    }

    /**
     * 
     * @return true if search hit numbers are displayed next to each result, false otherwise
     * @should return correct value
     */
    public boolean isDisplaySearchHitNumbers() {
        return getLocalBoolean("search.displayHitNumbers[@enabled]", false);
    }

    public int getSearchChildHitsInitialLoadLimit() {
        return getLocalInt("search.childHits.initialLoadLimit", 5);
    }

    public int getSearchChildHitsToLoadOnExpand() {
        return getLocalInt("search.childHits.loadOnExpand", 20);
    }

    /**
     * getSearchHitsPerPageDefaultValue.
     *
     * @should return correct value
     * @return value element that is marked as default value; 10 if none found
     */
    public int getSearchHitsPerPageDefaultValue() {
        List<HierarchicalConfiguration<ImmutableNode>> values = getLocalConfigurationsAt("search.hitsPerPage.value");
        if (values.isEmpty()) {
            return 10;
        }
        for (HierarchicalConfiguration<ImmutableNode> sub : values) {
            if (sub.getBoolean(XML_PATH_ATTRIBUTE_DEFAULT, false)) {
                return sub.getInt(".");
            }
        }

        return 10;
    }

    /**
     * getFulltextFragmentLength.
     *
     * @should return correct value
     * @return a int.
     */
    public int getFulltextFragmentLength() {
        return getLocalInt("search.fulltextFragmentLength", 200);
    }

    /**
     * Layout-tag LABEL identifying printed text in ALTO documents, used to anchor margin-annotation detection in the fulltext view.
     *
     * @return the configured printed-text label, or an empty string if not configured (margin detection disabled)
     * @should return configured value
     * @should return empty string if not configured
     */
    public String getAltoLayoutPrintedLabel() {
        return getLocalString("altoLayoutTags[@printedLabel]", "");
    }

    /**
     * LABELs of the {@code <wordTag>} and {@code <annotationTag>} elements in the order they are declared inside {@code <altoLayoutTags>}, element
     * types not grouped — the immersive view's layout-tag panel lists its entries in this order, so it is the same for every record.
     *
     * @return the declared LABELs in document order; empty if none are configured
     * @should return labels in document order
     */
    public List<String> getAltoLayoutTagOrder() {
        List<HierarchicalConfiguration<ImmutableNode>> children;
        try {
            children = getConfigLocal().childConfigurationsAt("altoLayoutTags");
            if (children == null || children.isEmpty()) {
                children = getConfig().childConfigurationsAt("altoLayoutTags");
            }
        } catch (IllegalArgumentException e) {
            children = getConfig().childConfigurationsAt("altoLayoutTags");
        }
        List<String> ret = new ArrayList<>(children.size());
        for (HierarchicalConfiguration<ImmutableNode> child : children) {
            String label = child.getString(XML_PATH_ATTRIBUTE_LABEL);
            if (StringUtils.isNotEmpty(label) && !ret.contains(label)) {
                ret.add(label);
            }
        }
        return ret;
    }

    /**
     * Mapping of word-level ALTO layout-tag LABEL to an additional CSS class applied verbatim to the enclosing span in the fulltext view — an
     * optional hook for theme CSS. The semantic markup itself is derived from {@link #getAltoLayoutWordTagTypes()}.
     *
     * @return an ordered map of label to CSS style class; empty if none configured (callers fall back to defaults)
     * @should return configured word tags
     */
    public Map<String, String> getAltoLayoutWordTags() {
        Map<String, String> ret = new LinkedHashMap<>();
        List<HierarchicalConfiguration<ImmutableNode>> tags = getLocalConfigurationsAt("altoLayoutTags.wordTag");
        if (tags != null) {
            for (HierarchicalConfiguration<ImmutableNode> tag : tags) {
                String label = tag.getString("[@label]");
                String styleClass = tag.getString("[@styleClass]");
                if (StringUtils.isNotEmpty(label) && StringUtils.isNotEmpty(styleClass)) {
                    ret.put(label, styleClass);
                }
            }
        }
        return ret;
    }

    /**
     * Mapping of word/line-level ALTO layout-tag LABEL to its semantic type ({@code underline}, {@code strikethrough} or {@code mark}), used by the
     * immersive view to render word markup and drawn-line overlays and by the fulltext view to derive the {@code alto-tag--<type>} markup classes,
     * for arbitrary customer label vocabularies.
     *
     * @return an ordered map of label to semantic type; empty if none configured (callers fall back to defaults)
     * @should return configured word tag types
     */
    public Map<String, String> getAltoLayoutWordTagTypes() {
        Map<String, String> ret = new LinkedHashMap<>();
        List<HierarchicalConfiguration<ImmutableNode>> tags = getLocalConfigurationsAt("altoLayoutTags.wordTag");
        if (tags != null) {
            for (HierarchicalConfiguration<ImmutableNode> tag : tags) {
                String label = tag.getString("[@label]");
                String type = tag.getString("[@type]");
                if (StringUtils.isNotEmpty(label) && StringUtils.isNotEmpty(type)) {
                    ret.put(label, type);
                }
            }
        }
        return ret;
    }

    /**
     * Display groups of ALTO layout tags declared as {@code <group key="…" styleClass="…" name="…"/>} inside {@code <altoLayoutTags>}: the
     * style class colours the group's entry in the immersive view's layout-tag panel (without one the entry shows no colour dot), the
     * optional name names a message key or literal for the display name (default: the key itself).
     *
     * @return an ordered map of group key to {@link AnnotationStyle}; empty if no group is declared
     * @should return configured group styles
     */
    public Map<String, AnnotationStyle> getAltoLayoutTagGroupStyles() {
        Map<String, AnnotationStyle> ret = new LinkedHashMap<>();
        List<HierarchicalConfiguration<ImmutableNode>> groups = getLocalConfigurationsAt("altoLayoutTags.group");
        if (groups != null) {
            for (HierarchicalConfiguration<ImmutableNode> group : groups) {
                String key = group.getString("[@key]");
                if (StringUtils.isNotEmpty(key)) {
                    ret.put(key, new AnnotationStyle(group.getString("[@styleClass]"), group.getString("[@name]", key)));
                }
            }
        }
        return ret;
    }

    /**
     * Mapping of ALTO layout-tag LABEL (word and annotation tags alike) to the key of the display group it belongs to. The immersive view's
     * layout-tag panel offers the tags of a group as one entry whose checkbox selects them all; the hit list keeps one row per tag. The key
     * doubles as message key of the group's display name unless a {@code <group>} declares another (see {@link #getAltoLayoutTagGroupStyles()}).
     *
     * @return an ordered map of label to group key; empty if no tag declares a group
     * @should return configured groups
     */
    public Map<String, String> getAltoLayoutTagGroups() {
        Map<String, String> ret = new LinkedHashMap<>();
        for (String path : List.of("altoLayoutTags.wordTag", "altoLayoutTags.annotationTag")) {
            List<HierarchicalConfiguration<ImmutableNode>> tags = getLocalConfigurationsAt(path);
            if (tags == null) {
                continue;
            }
            for (HierarchicalConfiguration<ImmutableNode> tag : tags) {
                String label = tag.getString("[@label]");
                String group = tag.getString("[@group]");
                if (StringUtils.isNotEmpty(label) && StringUtils.isNotEmpty(group)) {
                    ret.put(label, group);
                }
            }
        }
        return ret;
    }

    /**
     * Mapping of ALTO handwriting-author layout-tag LABEL to its {@link AnnotationStyle} (CSS class + display name), used to style and label
     * handwritten annotation blocks in the fulltext view. Without a configured name the label itself serves as display name, so it doubles as message
     * key.
     *
     * @return an ordered map of label to annotation style; empty if none configured (callers fall back to defaults)
     * @should return configured annotation tags
     * @should default the name to the label
     * @should accept an annotation tag without style class
     */
    public Map<String, AnnotationStyle> getAltoLayoutAnnotationTags() {
        Map<String, AnnotationStyle> ret = new LinkedHashMap<>();
        List<HierarchicalConfiguration<ImmutableNode>> tags = getLocalConfigurationsAt("altoLayoutTags.annotationTag");
        if (tags != null) {
            for (HierarchicalConfiguration<ImmutableNode> tag : tags) {
                String label = tag.getString("[@label]");
                String styleClass = tag.getString("[@styleClass]");
                String name = tag.getString("[@name]", label);
                if (StringUtils.isNotEmpty(label)) {
                    ret.put(label, new AnnotationStyle(StringUtils.isNotEmpty(styleClass) ? styleClass : null, name));
                }
            }
        }
        return ret;
    }

    /**
     * isAdvancedSearchEnabled.
     *
     * @should return correct value
     * @return true if the advanced search is enabled, false otherwise
     */
    public boolean isAdvancedSearchEnabled() {
        return getLocalBoolean("search.advanced[@enabled]", true);
    }

    /**
     * If enabled, advanced searches combining full-text items with metadata items only list those structure elements as child hits that
     * match all items, plus their pages. Requires the IDDOC_OWNERS index field, which the indexer writes if
     * init.aggregateFulltextToDocstructs is enabled.
     *
     * @return true if precise child hits are enabled for the advanced search; false otherwise
     * @should return correct value
     */
    public boolean isSearchAdvancedPreciseChildHits() {
        return getLocalBoolean("search.advanced.preciseChildHits[@enabled]", false);
    }

    /**
     * 
     * @return List of configured template names
     * @should return all values
     * @should return correct value
     */
    public List<String> getAdvancedSearchTemplateNames() {
        return getLocalList(XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE + "[@name]", Collections.emptyList());
    }

    /**
     * 
     * @return _DEFAULT or the name of the first template in the list
     */
    public String getAdvancedSearchDefaultTemplateName() {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE);
        if (templateList == null || templateList.isEmpty()) {
            logger.error("No advanced search template configurations found.");
            return StringConstants.DEFAULT_NAME;
        }

        for (HierarchicalConfiguration<ImmutableNode> subElement : templateList) {
            String name = subElement.getString(XML_PATH_ATTRIBUTE_NAME);
            if (StringConstants.DEFAULT_NAME.equals(name)) {
                logger.trace("Found _DEFAULT template.");
                return name;
            }
        }

        String firstTemplateName = templateList.get(0).getString(XML_PATH_ATTRIBUTE_NAME);
        if (StringUtils.isNotEmpty(firstTemplateName)) {
            logger.trace("Returning first template name: {}", firstTemplateName);
            return firstTemplateName;
        }

        return StringConstants.DEFAULT_NAME;
    }

    /**
     * 
     * @param template advanced search template name to look up
     * @return Value of the query attribute; empty string if none found
     * @should return correct value
     */
    public String getAdvancedSearchTemplateQuery(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE);
        if (templateList == null) {
            return null;
        }
        HierarchicalConfiguration<ImmutableNode> usingTemplate = selectTemplate(templateList, template, false);
        if (usingTemplate == null) {
            return null;
        }

        return usingTemplate.getString("[@query]", "");
    }

    /**
     * getAdvancedSearchFields.
     *
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @param language language code used to filter language-specific fields
     * @return a list of configured advanced search field configurations for the given template and language
     * @should return all values
     * @should return skip fields that dont match given language
     */
    public List<AdvancedSearchFieldConfiguration> getAdvancedSearchFields(String template, boolean fallbackToDefaultTemplate, String language) {
        // logger.trace("getAdvancedSearchFields({},{})", template, fallbackToDefaultTemplate); //NOSONAR Debug
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE);
        if (templateList == null) {
            return new ArrayList<>();
        }
        HierarchicalConfiguration<ImmutableNode> usingTemplate = selectTemplate(templateList, template, fallbackToDefaultTemplate);
        if (usingTemplate == null) {
            return new ArrayList<>();
        }
        List<HierarchicalConfiguration<ImmutableNode>> fieldList = usingTemplate.configurationsAt("field");
        if (fieldList == null) {
            return new ArrayList<>();
        }

        List<AdvancedSearchFieldConfiguration> ret = new ArrayList<>(fieldList.size());
        for (HierarchicalConfiguration<ImmutableNode> subElement : fieldList) {
            String field = subElement.getString(".");

            if (StringUtils.isEmpty(field)) {
                logger.warn("No advanced search field name defined, skipping.");
                continue;
            } else if (isLanguageVersionOtherThan(field, language != null ? language : "en")) {
                // logger.trace("Field {} belongs to different language; skipping", field); //NOSONAR Debug
                continue;
            }
            String label = subElement.getString(XML_PATH_ATTRIBUTE_LABEL, field);
            boolean hierarchical = subElement.getBoolean("[@hierarchical]", false);
            boolean range = subElement.getBoolean("[@range]", false);
            boolean datepicker = subElement.getBoolean("[@datepicker]", false);
            boolean untokenizeForPhraseSearch = subElement.getBoolean("[@untokenizeForPhraseSearch]", false);
            boolean visible = subElement.getBoolean("[@visible]", false);
            boolean allowMultipleItems = subElement.getBoolean("[@allowMultipleItems]", false);
            int displaySelectItemsThreshold = subElement.getInt("[@displaySelectItemsThreshold]", 50);
            String selectType = subElement.getString("[@selectType]", AdvancedSearchFieldConfiguration.SELECT_TYPE_DROPDOWN);
            String replaceRegex = subElement.getString("[@replaceRegex]");
            String replaceWith = subElement.getString("[@replaceWith]");
            String preselectValue = subElement.getString("[@preselectValue]");

            ret.add(new AdvancedSearchFieldConfiguration(field)
                    .setLabel(label)
                    .setHierarchical(hierarchical)
                    .setRange(range)
                    .setDatepicker(datepicker)
                    .setUntokenizeForPhraseSearch(untokenizeForPhraseSearch)
                    .setDisabled(field.charAt(0) == '#' && field.charAt(field.length() - 1) == '#')
                    .setVisible(visible)
                    .setAllowMultipleItems(allowMultipleItems)
                    .setDisplaySelectItemsThreshold(displaySelectItemsThreshold)
                    .setSelectType(selectType)
                    .setReplaceRegex(replaceRegex)
                    .setReplaceWith(replaceWith)
                    .setPreselectValue(preselectValue));
        }

        return ret;
    }

    /**
     * isDisplayAdditionalMetadataEnabled.
     *
     * @should return correct value
     * @return true if displaying additional metadata in search hits is enabled, false otherwise
     */
    public boolean isDisplayAdditionalMetadataEnabled() {
        return getLocalBoolean("search.displayAdditionalMetadata[@enabled]", true);
    }

    /**
     * getDisplayAdditionalMetadataIgnoreFields.
     *
     * @return List of configured fields; empty list if none found.
     * @should return correct values
     */
    public List<String> getDisplayAdditionalMetadataIgnoreFields() {
        return getDisplayAdditionalMetadataFieldsByType("ignore", false);
    }

    /**
     * Returns a list of additional metadata fields thats are configured to have their values translated. Field names are normalized (i.e. things like
     * _UNTOKENIZED are removed).
     *
     * @return List of configured fields; empty list if none found.
     * @should return correct values
     */
    public List<String> getDisplayAdditionalMetadataTranslateFields() {
        return getDisplayAdditionalMetadataFieldsByType("translate", true);
    }

    /**
     * getDisplayAdditionalMetadataIgnoreFields.
     *
     * @return List of configured fields; empty list if none found.
     * @should return correct values
     */
    public List<String> getDisplayAdditionalMetadataOnelineFields() {
        return getDisplayAdditionalMetadataFieldsByType("oneline", false);
    }

    /**
     * getDisplayAdditionalMetadataSnippetFields.
     *
     * @return List of configured fields; empty list if none found.
     * @should return correct values
     */
    public List<String> getDisplayAdditionalMetadataSnippetFields() {
        return getDisplayAdditionalMetadataFieldsByType("snippet", false);
    }

    /**
     * getDisplayAdditionalMetadataNoHighlightFields.
     *
     * @return List of configured fields; empty list if none found.
     * @should return correct values
     */
    public List<String> getDisplayAdditionalMetadataNoHighlightFields() {
        return getDisplayAdditionalMetadataFieldsByType("nohighlight", false);
    }

    /**
     *
     * @param type Value of the type attribute
     * @param normalize If true; field will be normalized
     * @return List of <field> elements filtered by type
     */
    List<String> getDisplayAdditionalMetadataFieldsByType(String type, boolean normalize) {
        List<HierarchicalConfiguration<ImmutableNode>> fields = getLocalConfigurationsAt("search.displayAdditionalMetadata.field");
        if (type == null) {
            throw new IllegalArgumentException("type may not be null");
        }
        if (fields == null || fields.isEmpty()) {
            return new ArrayList<>();
        }

        List<String> ret = new ArrayList<>();
        for (HierarchicalConfiguration<ImmutableNode> node : fields) {
            if (!type.equals(node.getString(XML_PATH_ATTRIBUTE_TYPE))) {
                continue;
            }
            String value = node.getString(".");
            if (StringUtils.isNotEmpty(value)) {
                if (normalize) {
                    value = SearchHelper.normalizeField(value);
                }
                ret.add(value);
            }
        }

        return ret;
    }

    /**
     * isAdvancedSearchFieldHierarchical.
     *
     * @param field advanced search field name to check
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return true if the given advanced search field is configured as hierarchical, false otherwise
     * @should return correct value
     */
    public boolean isAdvancedSearchFieldHierarchical(String field, String template, boolean fallbackToDefaultTemplate) {
        return isAdvancedSearchFieldHasAttribute(field, "hierarchical", template, fallbackToDefaultTemplate);
    }

    /**
     * isAdvancedSearchFieldRange.
     *
     * @param field advanced search field name to check
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return true if the given advanced search field is configured as a range field, false otherwise
     * @should return correct value
     */
    public boolean isAdvancedSearchFieldRange(String field, String template, boolean fallbackToDefaultTemplate) {
        return isAdvancedSearchFieldHasAttribute(field, "range", template, fallbackToDefaultTemplate);
    }

    /**
     * @param field advanced search field name to check
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return true if the given advanced search field is configured to use a date picker, false otherwise
     */
    public boolean isAdvancedSearchFieldDatepicker(String field, String template, boolean fallbackToDefaultTemplate) {
        return isAdvancedSearchFieldHasAttribute(field, "datepicker", template, fallbackToDefaultTemplate);
    }

    /**
     * isAdvancedSearchFieldAllowMultipleItems.
     *
     * @param field advanced search field name to check
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return true if the advanced search field is configured to allow multiple items, false otherwise
     * @should return correct value
     */
    public boolean isAdvancedSearchFieldAllowMultipleItems(String field, String template, boolean fallbackToDefaultTemplate) {
        // logger.trace("isAdvancedSearchFieldAllowMultipleItems: {}/{}/{}", field, template, fallbackToDefaultTemplate);
        return isAdvancedSearchFieldHasAttribute(field, "allowMultipleItems", template, fallbackToDefaultTemplate);
    }

    /**
     * isAdvancedSearchFieldUntokenizeForPhraseSearch.
     *
     * @param field advanced search field name to check
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return true if the advanced search field is configured to untokenize values for phrase search, false otherwise
     * @should return correct value
     */
    public boolean isAdvancedSearchFieldUntokenizeForPhraseSearch(String field, String template, boolean fallbackToDefaultTemplate) {
        return isAdvancedSearchFieldHasAttribute(field, "untokenizeForPhraseSearch", template, fallbackToDefaultTemplate);
    }

    /**
     *
     * @param field advanced search field name
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return the configured threshold for displaying select items in the advanced search field for the given field and template
     * @should return correct value
     */
    public int getAdvancedSearchFieldDisplaySelectItemsThreshold(String field, String template, boolean fallbackToDefaultTemplate) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE);
        if (templateList == null) {
            return AdvancedSearchFieldConfiguration.DEFAULT_THRESHOLD;
        }
        HierarchicalConfiguration<ImmutableNode> usingTemplate = selectTemplate(templateList, template, fallbackToDefaultTemplate);
        if (usingTemplate == null) {
            return AdvancedSearchFieldConfiguration.DEFAULT_THRESHOLD;
        }
        List<HierarchicalConfiguration<ImmutableNode>> fieldList = usingTemplate.configurationsAt("field");
        if (fieldList == null) {
            return AdvancedSearchFieldConfiguration.DEFAULT_THRESHOLD;
        }

        for (HierarchicalConfiguration<ImmutableNode> subElement : fieldList) {
            if (subElement.getString(".").equals(field)) {
                return subElement.getInt("[@displaySelectItemsThreshold]", AdvancedSearchFieldConfiguration.DEFAULT_THRESHOLD);
            }
        }

        return AdvancedSearchFieldConfiguration.DEFAULT_THRESHOLD;
    }

    /**
     *
     * @param field advanced search field name
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return the configured select type for the advanced search field, defaulting to dropdown if not set
     * @should return correct value
     */
    public String getAdvancedSearchFieldSelectType(String field, String template, boolean fallbackToDefaultTemplate) {
        String ret = getAdvancedSearchFieldGetAttributeValue(field, "selectType", template, fallbackToDefaultTemplate);
        if (ret == null) {
            ret = AdvancedSearchFieldConfiguration.SELECT_TYPE_DROPDOWN;
        }

        return ret;
    }

    /**
     * isAdvancedSearchFieldHierarchical.
     *
     * @param field advanced search field name to check
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return Label attribute value for the given field name
     * @should return correct value
     */
    public String getAdvancedSearchFieldSeparatorLabel(String field, String template, boolean fallbackToDefaultTemplate) {
        return getAdvancedSearchFieldGetAttributeValue(field, "label", template, fallbackToDefaultTemplate);
    }

    /**
     *
     * @param field advanced search field name
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return the configured regex pattern to replace in the advanced search field value for the given field and template, or null if not configured
     * @should return correct value
     */
    public String getAdvancedSearchFieldReplaceRegex(String field, String template, boolean fallbackToDefaultTemplate) {
        return getAdvancedSearchFieldGetAttributeValue(field, "replaceRegex", template, fallbackToDefaultTemplate);
    }

    /**
     *
     * @param field advanced search field name
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return the configured replacement string for the advanced search field value for the given field and template, or null if not configured
     * @should return correct value
     */
    public String getAdvancedSearchFieldReplaceWith(String field, String template, boolean fallbackToDefaultTemplate) {
        return getAdvancedSearchFieldGetAttributeValue(field, "replaceWith", template, fallbackToDefaultTemplate);
    }

    /**
     *
     * @param field advanced search field name
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return the configured default boolean operator for the given advanced search field and template, or null if not configured
     * @should return correct value
     */
    public String getAdvancedSearchFieldDefaultOperator(String field, String template, boolean fallbackToDefaultTemplate) {
        return getAdvancedSearchFieldGetAttributeValue(field, "defaultOperator", template, fallbackToDefaultTemplate);
    }

    /**
     *
     * @param template advanced search template name to look up
     * @return the configured default operator for the first line of the given advanced search template, or null if not configured
     * @should return correct value
     */
    public String getAdvancedSearchTemplateFirstLineDefaultOperator(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE);
        if (templateList == null) {
            return null;
        }
        HierarchicalConfiguration<ImmutableNode> usingTemplate = selectTemplate(templateList, template, false);
        if (usingTemplate == null) {
            return null;
        }

        return usingTemplate.getString("[@firstLineDefaultOperator]");
    }

    /**
     *
     * @param field advanced search field name
     * @param attribute XML attribute name to read
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return the configured attribute value for the given advanced search field and attribute, or null if not configured
     */
    String getAdvancedSearchFieldGetAttributeValue(String field, String attribute, String template, boolean fallbackToDefaultTemplate) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE);
        if (templateList == null) {
            return null;
        }
        HierarchicalConfiguration<ImmutableNode> usingTemplate = selectTemplate(templateList, template, fallbackToDefaultTemplate);
        if (usingTemplate == null) {
            return null;
        }
        List<HierarchicalConfiguration<ImmutableNode>> fieldList = usingTemplate.configurationsAt("field");
        if (fieldList == null) {
            return null;
        }

        for (HierarchicalConfiguration<ImmutableNode> subElement : fieldList) {
            if (subElement.getString(".").equals(field)) {
                return subElement.getString("[@" + attribute + "]");
            }
        }

        return null;
    }

    /**
     *
     * @param field Advanced search field name
     * @param attribute Attribute name
     * @param template advanced search template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return true if the given advanced search field has the specified attribute configured, false otherwise
     */
    boolean isAdvancedSearchFieldHasAttribute(String field, String attribute, String template, boolean fallbackToDefaultTemplate) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_SEARCH_ADVANCED_SEARCHFIELDS_TEMPLATE);
        if (templateList == null) {
            return false;
        }
        HierarchicalConfiguration<ImmutableNode> usingTemplate = selectTemplate(templateList, template, fallbackToDefaultTemplate);
        if (usingTemplate == null) {
            return false;
        }
        List<HierarchicalConfiguration<ImmutableNode>> fieldList = usingTemplate.configurationsAt("field");
        if (fieldList == null) {
            return false;
        }

        for (HierarchicalConfiguration<ImmutableNode> subElement : fieldList) {
            if (subElement.getString(".").equals(field)) {
                return subElement.getBoolean("[@" + attribute + "]", false);
            }
        }

        return false;
    }

    /**
     * isTimelineSearchEnabled.
     *
     * @should return correct value
     * @return true if the timeline search is enabled, false otherwise
     */
    public boolean isTimelineSearchEnabled() {
        return getLocalBoolean("search.timeline[@enabled]", true);
    }

    /**
     * isCalendarSearchEnabled.
     *
     * @should return correct value
     * @return true if the calendar search is enabled, false otherwise
     */
    public boolean isCalendarSearchEnabled() {
        return getLocalBoolean("search.calendar[@enabled]", true);
    }

    /**
     * getStaticQuerySuffix.
     *
     * @should return correct value
     * @return the configured static Solr query suffix appended to all search queries
     */
    public String getStaticQuerySuffix() {
        return getLocalString("search.staticQuerySuffix");
    }

    /**
     * getPreviousVersionIdentifierField.
     *
     * @should return correct value
     * @return the configured Solr field name holding the previous version identifier
     */
    public String getPreviousVersionIdentifierField() {
        return getLocalString("search.versioning.previousVersionIdentifierField");
    }

    /**
     * getNextVersionIdentifierField.
     *
     * @should return correct value
     * @return the configured Solr field name holding the next version identifier
     */
    public String getNextVersionIdentifierField() {
        return getLocalString("search.versioning.nextVersionIdentifierField");
    }

    /**
     * getVersionLabelField.
     *
     * @should return correct value
     * @return the configured Solr field name holding the version label
     */
    public String getVersionLabelField() {
        return getLocalString("search.versioning.versionLabelField");
    }

    /**
     * getIndexedMetsFolder.
     *
     * @should return correct value
     * @return the configured folder name for indexed METS files
     */
    public String getIndexedMetsFolder() {
        return getLocalString("indexedMetsFolder", "indexed_mets");
    }

    /**
     * getIndexedLidoFolder.
     *
     * @should return correct value
     * @return the configured folder name for indexed LIDO files
     */
    public String getIndexedLidoFolder() {
        return getLocalString("indexedLidoFolder", "indexed_lido");
    }

    /**
     * getIndexedEadFolder.
     *
     * @should return correct value
     * @return the configured folder name for indexed EAD files
     */
    public String getIndexedEadFolder() {
        return getLocalString("indexedEadFolder", "indexed_ead");
    }

    /**
     * getIndexedDenkxwebFolder.
     *
     * @should return correct value
     * @return the configured folder name for indexed DenkXweb files
     */
    public String getIndexedDenkxwebFolder() {
        return getLocalString("indexedDenkxwebFolder", "indexed_denkxweb");
    }

    /**
     * getIndexedDublinCoreFolder.
     *
     * @should return correct value
     * @return the configured folder name for indexed Dublin Core files
     */
    public String getIndexedDublinCoreFolder() {
        return getLocalString("indexedDublinCoreFolder", "indexed_dublincore");
    }

    /**
     * getPageSelectionFormat.
     *
     * @should return correct value
     * @return the configured format string for page selection display
     */
    public String getPageSelectionFormat() {
        return getLocalString("viewer.pageSelectionFormat", "{pageno}:{pagenolabel}");
    }

    /**
     * getMediaFolder.
     *
     * @should return correct value
     * @return the configured path to the media folder
     */
    public String getMediaFolder() {
        return getLocalString("mediaFolder");
    }

    /**
     * getPdfFolder.
     *
     * @should return correct value
     * @return the configured folder name for generated PDF files
     */
    public String getPdfFolder() {
        return getLocalString("pdfFolder", "pdf");
    }

    /**
     * getDownloadFilenamePattern.
     *
     * @should return correct value
     * @return Configured download filename pattern; empty string if none configured
     */
    public String getDownloadFilenamePattern() {
        return getLocalString("pdf.downloadFilenamePattern", "");
    }

    /**
     * getVocabulariesFolder.
     *
     * @return the configured folder name for vocabulary files
     * @should return correct value
     */
    public String getVocabulariesFolder() {
        return getLocalString("vocabularies", "vocabularies");
    }

    /**
     * getOrigContentFolder.
     *
     * @should return correct value
     * @return the configured folder name for original source content files
     */
    public String getOrigContentFolder() {
        return getLocalString("origContentFolder", "source");
    }

    /**
     * getCmsMediaFolder.
     *
     * @should return correct value
     * @return the configured folder name for CMS media files
     */
    public String getCmsMediaFolder() {
        return getLocalString("cmsMediaFolder", "cms_media");
    }

    /**
     * getCmsTextFolder.
     *
     * @should return correct value
     * @return the configured folder name for CMS text content files
     */
    public String getCmsTextFolder() {
        return getLocalString("cmsTextFolder");
    }

    /**
     * getAltoFolder.
     *
     * @should return correct value
     * @return the configured folder name for ALTO OCR files
     */
    public String getAltoFolder() {
        return getLocalString("altoFolder", "alto");
    }

    /**
     * Returns whether loading ALTO from an external content API is permitted when the local file is missing. Controlled by the
     * {@code altoFolder[@allowExternalSource]} configuration attribute (default: {@code true}).
     *
     * @return {@code true} if external ALTO source resolution is allowed
     * @should return correct value
     */
    public boolean allowExternalAltoUrlResolution() {
        return getLocalBoolean("altoFolder[@allowExternalSource]", true);
    }

    /**
     * Returns whether loading plain full-text from an external content API is permitted when the local file is missing. Controlled by the
     * {@code fulltextFolder[@allowExternalSource]} configuration attribute (default: {@code true}).
     *
     * @return {@code true} if external full-text source resolution is allowed
     * @should return correct value
     */
    public boolean allowExternalFulltextUrlResolution() {
        return getLocalBoolean("fulltextFolder[@allowExternalSource]", true);
    }

    /**
     * getAltoCrowdsourcingFolder.
     *
     * @should return correct value
     * @return the configured folder name for crowdsourced ALTO OCR files
     */
    public String getAltoCrowdsourcingFolder() {
        return getLocalString("altoCrowdsourcingFolder", "alto_crowd");
    }

    /**
     * getAbbyyFolder.
     *
     * @should return correct value
     * @return the configured folder name for ABBYY recognition result files
     */
    public String getAbbyyFolder() {
        return getLocalString("abbyyFolder", "abbyy");
    }

    /**
     * getFulltextFolder.
     *
     * @should return correct value
     * @return the configured folder name for plain full-text files
     */
    public String getFulltextFolder() {
        return getLocalString("fulltextFolder", "fulltext");
    }

    /**
     * getFulltextCrowdsourcingFolder.
     *
     * @should return correct value
     * @return the configured folder name for crowdsourced plain full-text files
     */
    public String getFulltextCrowdsourcingFolder() {
        return getLocalString("fulltextCrowdsourcingFolder", "fulltext_crowd");
    }

    /**
     * getTeiFolder.
     *
     * @should return correct value
     * @return the configured folder name for TEI document files
     */
    public String getTeiFolder() {
        return getLocalString("teiFolder", "tei");
    }

    /**
     * getCmdiFolder.
     *
     * @should return correct value
     * @return the configured folder name for CMDI metadata files
     */
    public String getCmdiFolder() {
        return getLocalString("cmdiFolder", "cmdi");
    }

    /**
     * getTranscriptFolder.
     *
     * @should return correct value
     * @return the configured folder name for JSON transcript files (e.g. of podcast episodes)
     */
    public String getTranscriptFolder() {
        return getLocalString("transcriptFolder", "transcript");
    }

    /**
     * getTranscriptFolder.
     *
     * @should return correct value
     * @return the configured folder containing video transcript text files (e.g. of podcast episodes)
     */
    public String getVttFolder() {
        return getLocalString("vttFolder", "vtt");
    }

    /**
     * getAnnotationFolder.
     *
     * @should return correct value
     * @return the configured folder name for annotation files
     */
    public String getAnnotationFolder() {
        return getLocalString("annotationFolder");
    }

    /**
     * getHotfolder.
     *
     * @should return correct value
     * @return the configured path to the Goobi indexer hotfolder
     */
    public String getHotfolder() {
        return getLocalString("hotfolder");
    }

    /**
     * getTempFolder.
     *
     * @should return correct value
     * @return the path to the temporary viewer working directory within the system temp directory
     */
    public String getTempFolder() {
        return Paths.get(System.getProperty("java.io.tmpdir"), "viewer").toString();
    }

    /**
     * 
     * @return the list of configured Solr field names used for URN resolver lookups
     * @should return all configured elements
     */
    public List<String> getUrnResolverFields() {
        return getLocalList("urnresolver.field", Collections.singletonList(SolrConstants.URN));
    }

    /**
     * isUrnDoRedirect.
     *
     * @should return correct value
     * @return true if URN resolver should redirect instead of forward, false otherwise
     */
    public boolean isUrnDoRedirect() {
        return getLocalBoolean("urnresolver.doRedirectInsteadofForward", false);
    }

    /**
     * isUserRegistrationEnabled.
     *
     * @should return correct value
     * @return true if user self-registration is enabled, false otherwise
     */
    public boolean isUserRegistrationEnabled() {
        return getLocalBoolean("user.registration[@enabled]", true);
    }

    /**
     * isSessionCookieSecure.
     *
     * If true, the session cookie is always marked 'Secure', which means browsers withhold it on plain http requests. Installations that must be
     * reachable via http have to set this to false, because otherwise no session can be maintained over http at all. Applied to the servlet container
     * by {@link io.goobi.viewer.ContextListener#contextInitialized(jakarta.servlet.ServletContextEvent)}.
     *
     * @should return correct value
     * @return true if the session cookie should always carry the 'Secure' flag, false otherwise
     */
    public boolean isSessionCookieSecure() {
        return getLocalBoolean("session.cookieSecure", true);
    }

    /**
     *
     * @return the list of configured security questions for user registration
     * @should return all configured elements
     */
    public List<SecurityQuestion> getSecurityQuestions() {
        List<HierarchicalConfiguration<ImmutableNode>> nodes = getLocalConfigurationsAt("user.securityQuestions.question");
        if (nodes == null || nodes.isEmpty()) {
            return new ArrayList<>();
        }

        List<SecurityQuestion> ret = new ArrayList<>(nodes.size());
        for (HierarchicalConfiguration<ImmutableNode> node : nodes) {
            String questionKey = node.getString("[@key]");
            if (StringUtils.isEmpty(questionKey)) {
                logger.warn("Security question key not found, skipping...");
                continue;
            }
            List<Object> answerNodes = node.getList("allowedAnswer", new ArrayList<>());
            if (answerNodes.isEmpty()) {
                logger.warn("Security question '{}' has no configured answers, skipping...", questionKey);
                continue;
            }
            Set<String> allowedAnswers = HashSet.newHashSet(answerNodes.size());
            for (Object answer : answerNodes) {
                allowedAnswers.add(((String) answer).toLowerCase());
            }
            ret.add(new SecurityQuestion(questionKey, allowedAnswers));
        }

        return ret;
    }

    /**
     * @return configured token expiration in days; must be positive, default 7
     * @should return default value of 7 when not configured
     */
    public int getTokenExpirationDays() {
        return getLocalInt("user.authentication.tokenExpirationDays", 7);
    }

    /**
     * isShowOpenIdConnect.
     *
     * @should return correct value
     * @return true if at least one OpenID Connect authentication provider is configured and enabled, false otherwise
     */
    public boolean isShowOpenIdConnect() {
        return getAuthenticationProviders().stream().anyMatch(provider -> OpenIdProvider.TYPE_OPENID.equalsIgnoreCase(provider.getType()));
    }

    /**
     * getAuthenticationProviders.
     *
     * @should populate addUserToGroups list from provider configuration
     * @return a list of all configured authentication providers
     * @should return all six configured providers with their type specific attributes populated
     */
    public List<IAuthenticationProvider> getAuthenticationProviders() {
        XMLConfiguration myConfigToUse = getConfig();
        // User local config, if available
        if (!getConfigLocal().configurationsAt("user.authenticationProviders").isEmpty()) {
            myConfigToUse = getConfigLocal();
        }

        int max = myConfigToUse.getMaxIndex("user.authenticationProviders.provider");
        List<IAuthenticationProvider> providers = new ArrayList<>(max + 1);
        for (int i = 0; i <= max; i++) {
            String label = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")" + XML_PATH_ATTRIBUTE_LABEL);
            String name = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@name]");
            String type = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@type]", "");
            String endpoint = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@endpoint]", null);
            String tokenEndpoint = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@tokenEndpoint]", null);
            String jwksUri = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@jwksUri]", null);
            String redirectionEndpoint = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@redirectionEndpoint]", null);
            String scope = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@scope]", null);
            String responseType = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@responseType]", "code");
            String responseMode = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@responseMode]");
            String image = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@image]", null);
            boolean enabled = myConfigToUse.getBoolean(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@enabled]", true);
            String discoveryUri = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@discoveryUri]");
            String clientId = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@clientId]", null);
            String clientSecret = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@clientSecret]", null);
            String parameterType = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@parameterType]", null);
            String parameterName = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@parameterName]", null);
            String issuer = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@issuer]");
            long tokenCheckDelay = myConfigToUse.getLong(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@tokenCheckDelay]", 0);
            String thirdPartyLoginUrl = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@tPLoginUrl]", null);
            String thirdPartyLoginApiKey = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@tPLoginApiKey]", null);
            String thirdPartyLoginScope = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@tPLoginScope]", null);
            String thirdPartyLoginReqParamDef = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@tPLoginReqParamDef]", null);
            String thirdPartyLoginClaim = myConfigToUse.getString(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@tPLoginClaim]", null);
            long timeoutMillis = myConfigToUse.getLong(XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ")[@timeout]", 60000);

            if (enabled) {
                IAuthenticationProvider provider = null;
                switch (type.toLowerCase()) {
                    case "httpheader":
                        providers.add(new HttpHeaderProvider(name, label, endpoint, image, timeoutMillis, parameterType, parameterName));
                        break;
                    case "openid":
                        providers.add(
                                new OpenIdProvider(name, label, endpoint, image, timeoutMillis, clientId, clientSecret)
                                        .setDiscoveryUri(discoveryUri)
                                        .setTokenEndpoint(tokenEndpoint)
                                        .setRedirectionEndpoint(redirectionEndpoint)
                                        .setJwksUri(jwksUri)
                                        .setScope(scope)
                                        .setResponseType(responseType)
                                        .setResponseMode(responseMode)
                                        .setIssuer(issuer)
                                        .setTokenCheckDelay(tokenCheckDelay)
                                        .setThirdPartyVariables(thirdPartyLoginUrl, thirdPartyLoginApiKey, thirdPartyLoginScope,
                                                thirdPartyLoginReqParamDef, thirdPartyLoginClaim));
                        break;
                    case "userpassword":
                        switch (name.toLowerCase()) {
                            case "vufind":
                                provider = new VuFindProvider(name, label, endpoint, image, timeoutMillis);
                                break;
                            case "x-service":
                            case "xservice":
                                provider = new XServiceProvider(name, label, endpoint, image, timeoutMillis);
                                break;
                            case "littera":
                                provider = new LitteraProvider(name, label, endpoint, image, timeoutMillis);
                                break;
                            case "bibliotheca":
                                provider = new BibliothecaProvider(name, label, endpoint, image, timeoutMillis);
                                break;
                            default:
                                logger.error("Cannot add userpassword authentification provider with name {}. No implementation found", name);
                        }
                        break;
                    case "local":
                        provider = new LocalAuthenticationProvider(name);
                        break;
                    default:
                        logger.error("Cannot add authentification provider with name '{}' and type '{}'. No implementation found", name, type);
                }
                if (provider != null) {
                    // Look for user group configurations to which users shall be automatically added when logging in
                    List<String> addToUserGroupList =
                            getLocalList(myConfigToUse, null, XML_PATH_USER_AUTH_PROVIDERS_PROVIDER + i + ").addUserToGroup", null);
                    if (addToUserGroupList != null) {
                        provider.setAddUserToGroups(addToUserGroupList);
                        // logger.trace("{}: add to group: {}", provider.getName(), addToUserGroupList.toString()); //NOSONAR Debug
                    }
                    providers.add(provider);
                }
            }
        }
        return providers;
    }

    /**
     * getSmtpServer.
     *
     * @should return correct value
     * @return the configured SMTP server hostname or IP address
     */
    public String getSmtpServer() {
        return getLocalString("user.smtpServer");
    }

    /**
     * getSmtpUser.
     *
     * @should return correct value
     * @return the configured SMTP authentication username
     */
    public String getSmtpUser() {
        return getLocalString("user.smtpUser");
    }

    /**
     * getSmtpPassword.
     *
     * @should return correct value
     * @return the configured SMTP authentication password
     */
    public String getSmtpPassword() {
        return getLocalString("user.smtpPassword");
    }

    /**
     * getSmtpSenderAddress.
     *
     * @should return correct value
     * @return the configured SMTP sender email address
     */
    public String getSmtpSenderAddress() {
        return getLocalString("user.smtpSenderAddress");
    }

    /**
     * getSmtpSenderName.
     *
     * @should return correct value
     * @return the configured SMTP sender display name
     */
    public String getSmtpSenderName() {
        return getLocalString("user.smtpSenderName");
    }

    /**
     * getSmtpSecurity.
     *
     * @should return correct value
     * @return the configured SMTP connection security mode (e.g. none, ssl, tls)
     */
    public String getSmtpSecurity() {
        return getLocalString("user.smtpSecurity", "none");
    }

    /**
     *
     * @return Configured SMTP port number; -1 if not configured
     * @should return correct value
     */
    public int getSmtpPort() {
        return getLocalInt("user.smtpPort", -1);
    }

    /**
     * isDisplayCollectionBrowsing.
     *
     * @should return correct value
     * @return true if the collection browsing navigation is enabled, false otherwise
     */
    public boolean isDisplayCollectionBrowsing() {
        return this.getLocalBoolean("webGuiDisplay.collectionBrowsing", true);
    }

    /**
     * isDisplayUserNavigation.
     *
     * @should return correct value
     * @return true if the user account navigation is enabled, false otherwise
     */
    public boolean isDisplayUserNavigation() {
        return this.getLocalBoolean("webGuiDisplay.userAccountNavigation", true);
    }

    /**
     * isDisplayTagCloudNavigation.
     *
     * @should return correct value
     * @return true if the tag cloud navigation is enabled, false otherwise
     */
    public boolean isDisplayTagCloudNavigation() {
        return this.getLocalBoolean("webGuiDisplay.displayTagCloudNavigation", true);
    }

    /**
     * isDisplayStatistics.
     *
     * @should return correct value
     * @return true if the statistics display is enabled, false otherwise
     */
    public boolean isDisplayStatistics() {
        return this.getLocalBoolean("webGuiDisplay.displayStatistics", true);
    }

    /**
     * isDisplayTimeMatrix.
     *
     * @should return correct value
     * @return true if the time matrix display is enabled, false otherwise
     */
    public boolean isDisplayTimeMatrix() {
        return this.getLocalBoolean("webGuiDisplay.displayTimeMatrix", false);
    }

    /**
     * isDisplayCrowdsourcingModuleLinks.
     *
     * @should return correct value
     * @return true if links to the crowdsourcing module are displayed, false otherwise
     */
    public boolean isDisplayCrowdsourcingModuleLinks() {
        return this.getLocalBoolean("webGuiDisplay.displayCrowdsourcingModuleLinks", false);
    }

    /**
     * getTheme.
     *
     * @should return correct value
     * @return the configured main theme name
     */
    public String getTheme() {
        return getSubthemeMainTheme();
    }

    /**
     * getThemeRootPath.
     *
     * @return the configured root path for theme resources
     * @should return correct value
     */
    public String getThemeRootPath() {
        return getLocalString("viewer.theme.rootPath");
    }

    /**
     * getName.
     *
     * @should return correct value
     * @return the configured viewer application name
     */
    public String getName() {
        return getLocalString("viewer.name", "Goobi viewer");
    }

    /**
     * getDescription.
     *
     * @should return correct value
     * @return the configured viewer application description
     */
    public String getDescription() {
        return getLocalString("viewer.description", "Goobi viewer");
    }

    /**
     *
     * @should return correct value
     * @return true if the tag cloud is displayed on the start page, false otherwise
     */
    public boolean isDisplayTagCloudStartpage() {
        return this.getLocalBoolean("webGuiDisplay.displayTagCloudStartpage", true);
    }

    /**
     * isDisplaySearchResultNavigation.
     *
     * @should return correct value
     * @return true if the search result navigation is displayed, false otherwise
     */
    public boolean isDisplaySearchResultNavigation() {
        return this.getLocalBoolean("webGuiDisplay.displaySearchResultNavigation", true);
    }

    /**
     * Returns the config block for the given path and name attribute value.
     *
     * @param path XPath expression for the config elements
     * @param name value of the name attribute to match
     * @param globalFallback If true, search in global config if desired name not found in local
     * @return HierarchicalConfiguration<ImmutableNode>; null if none found
     */
    private HierarchicalConfiguration<ImmutableNode> getSubConfigurationByNameAttribute(String path, String name, boolean globalFallback) {
        List<HierarchicalConfiguration<ImmutableNode>> allConfigs = new ArrayList<>();

        // Local lists
        List<HierarchicalConfiguration<ImmutableNode>> configs = getLocalConfigurationsAt(path);
        if (configs != null) {
            allConfigs.addAll(configs);
        }
        // Global lists
        if (globalFallback) {
            configs = getLocalConfigurationsAt(getConfig(), null, path);
            if (configs != null) {
                allConfigs.addAll(configs);
            }
        }

        for (HierarchicalConfiguration<ImmutableNode> subElement : allConfigs) {
            if (subElement.getString(XML_PATH_ATTRIBUTE_NAME, "").equals(name)) {
                return subElement;

            }
        }

        return null;
    }

    /**
     * Returns the sidebar view configuration for the given view name.
     *
     * <p>
     * If no exact match is found, falls back to the prefix before the last underscore (e.g. "metadata_codicological" → "metadata"), allowing
     * dynamically created metadata subpages to inherit the sidebar configuration of their base view.
     *
     * @param name View name
     * @return HierarchicalConfiguration or null if neither the name nor any prefix matches
     */
    private HierarchicalConfiguration<ImmutableNode> getSidebarViewConfiguration(String name) {
        HierarchicalConfiguration<ImmutableNode> config = getSubConfigurationByNameAttribute("sidebar.views.view", name, true);
        if (config != null) {
            return config;
        }
        // Fall back to base view name by stripping suffix after last underscore
        int underscoreIndex = name.lastIndexOf('_');
        if (underscoreIndex > 0) {
            return getSidebarViewConfiguration(name.substring(0, underscoreIndex));
        }
        return null;
    }

    /**
     *
     * @param name sidebar widget field name
     * @return the configuration node for the given sidebar widget, or null if not found
     */
    private HierarchicalConfiguration<ImmutableNode> getSidebarWidgetConfiguration(String name) {
        return getSubConfigurationByNameAttribute("sidebar.widgets.widget", name, true);
    }

    /**
     * 
     * @param widgetName Widget name
     * @param valuePath Path to the wanted value
     * @param defaultValue value to return if none configured
     * @return the configured boolean value for the given sidebar widget attribute path, or {@code defaultValue} if the widget is not found
     */
    private boolean getSidebarWidgetBooleanValue(String widgetName, String valuePath, boolean defaultValue) {
        HierarchicalConfiguration<ImmutableNode> widget = getSidebarWidgetConfiguration(widgetName);
        if (widget != null) {
            return widget.getBoolean(valuePath, defaultValue);
        }

        return defaultValue;
    }

    /**
     * 
     * @param widgetName Widget name
     * @param valuePath Path to the wanted value
     * @param defaultValue value to return if none configured
     * @return the configured integer value for the given sidebar widget attribute path, or {@code defaultValue} if the widget is not found
     */
    private int getSidebarWidgetIntValue(String widgetName, String valuePath, int defaultValue) {
        HierarchicalConfiguration<ImmutableNode> widget = getSidebarWidgetConfiguration(widgetName);
        if (widget != null) {
            return widget.getInteger(valuePath, defaultValue);
        }

        return defaultValue;
    }

    /**
     * 
     * @param widgetName Widget name
     * @param valuePath Path to the wanted value
     * @param defaultValue value to return if none configured
     * @return a {@link String}
     */
    private String getSidebarWidgetStringValue(String widgetName, String valuePath, String defaultValue) {
        HierarchicalConfiguration<ImmutableNode> widget = getSidebarWidgetConfiguration(widgetName);
        if (widget != null) {
            return widget.getString(valuePath, defaultValue);
        }

        return defaultValue;
    }

    /**
     * isFoldout.
     *
     * @param sidebarElement sidebar widget name to check
     * @return true if the given sidebar element is configured as foldout, false otherwise
     */
    public boolean isFoldout(String sidebarElement) {
        return getLocalBoolean("sidebar." + sidebarElement + ".foldout", false);
    }

    /**
     * isSidebarViewsWidgetObjectViewLinkVisible.
     *
     * @should return correct value
     * @return true if the object view link in the sidebar views widget is visible, false otherwise
     */
    public boolean isSidebarViewsWidgetObjectViewLinkVisible() {
        return getSidebarWidgetBooleanValue("views", "object[@enabled]", true);
    }

    /**
     * Checks whether the TOC <strong>link</strong> in the sidebar views widget is enabled. To check whether the sidebar TOC <strong>widget</strong>
     * is enabled, use <code>isSidebarTocVisible()</code>.
     *
     * @should return correct value
     * @return true if the TOC view link in the sidebar views widget is visible, false otherwise
     */
    public boolean isSidebarViewsWidgetTocViewLinkVisible() {
        return getSidebarWidgetBooleanValue("views", "toc[@enabled]", true);
    }

    /**
     * isSidebarViewsWidgetThumbsViewLinkVisible.
     *
     * @should return correct value
     * @return true if the thumbnails view link in the sidebar views widget is visible, false otherwise
     */
    public boolean isSidebarViewsWidgetThumbsViewLinkVisible() {
        return getSidebarWidgetBooleanValue("views", "thumbs[@enabled]", true);
    }

    /**
     * isSidebarViewsWidgetMetadataViewLinkVisible.
     *
     * @should return correct value
     * @return true if the metadata view link in the sidebar views widget is visible, false otherwise
     */
    public boolean isSidebarViewsWidgetMetadataViewLinkVisible() {
        return getSidebarWidgetBooleanValue("views", "metadata[@enabled]", true);
    }

    /**
     * isSidebarViewsWidgetFulltextLinkVisible.
     *
     * @should return correct value
     * @return true if the fulltext view link in the sidebar views widget is visible, false otherwise
     */
    public boolean isSidebarViewsWidgetFulltextLinkVisible() {
        return getSidebarWidgetBooleanValue("views", "fulltext[@enabled]", true);
    }

    /**
     * isSidebarViewsWidgetOpacLinkVisible.
     *
     * @should return correct value
     * @return true if the OPAC view link in the sidebar views widget is visible, false otherwise
     */
    public boolean isSidebarViewsWidgetOpacLinkVisible() {
        return getSidebarWidgetBooleanValue("views", "opac[@enabled]", false);
    }

    /**
     * isSearchInItemOnlyIfFullTextAvailable.
     *
     * @should return correct value
     * @return true if search-in-item is only active when full text is available, false otherwise
     */
    public boolean isSearchInItemOnlyIfFullTextAvailable() {
        return getSidebarWidgetBooleanValue("search-in-current-item", "[@onlyIfFullTextAvailable]", false);
    }

    /**
     * Checks whether the TOC <strong>widget</strong> is enabled. To check whether the sidebar TOC <strong>link</strong> in the views widget is
     * enabled, use <code>isSidebarTocVisible()</code>.
     *
     * @should return correct value
     * @return true if the sidebar TOC widget is visible in fullscreen mode, false otherwise
     */
    public boolean isSidebarTocWidgetVisibleInFullscreen() {
        return getSidebarWidgetBooleanValue("toc", "visibleInFullscreen", true);
    }

    /**
     * getSidebarTocPageNumbersVisible.
     *
     * @should return correct value
     * @return true if page numbers are visible in the sidebar TOC, false otherwise
     */
    public boolean getSidebarTocPageNumbersVisible() {
        return getSidebarWidgetBooleanValue("toc", "pageNumbersVisible", false);
    }

    /**
     * getSidebarTocLengthBeforeCut.
     *
     * @should return correct value
     * @return a int.
     */
    public int getSidebarTocLengthBeforeCut() {
        return getSidebarWidgetIntValue("toc", "lengthBeforeCut", 10);
    }

    /**
     * getSidebarTocInitialCollapseLevel.
     *
     * @should return correct value
     * @return a int.
     */
    public int getSidebarTocInitialCollapseLevel() {
        return getSidebarWidgetIntValue("toc", "initialCollapseLevel", 2);
    }

    /**
     * getSidebarTocCollapseLengthThreshold.
     *
     * @should return correct value
     * @return a int.
     */
    public int getSidebarTocCollapseLengthThreshold() {
        return getSidebarWidgetIntValue("toc", "collapseLengthThreshold", 10);
    }

    /**
     * getSidebarTocLowestLevelToCollapseForLength.
     *
     * @should return correct value
     * @return a int.
     */
    public int getSidebarTocLowestLevelToCollapseForLength() {
        return getSidebarWidgetIntValue("toc", "collapseLengthThreshold[@lowestLevelToTest]", 2);
    }

    /**
     * isSidebarTocTreeView.
     *
     * @should return correct value
     * @return true if the sidebar TOC uses tree view, false otherwise
     */
    public boolean isSidebarTocTreeView() {
        return getSidebarWidgetBooleanValue("toc", "useTreeView", true);
    }

    /**
     * isTocTreeView.
     *
     * @should return true for allowed docstructs
     * @should return false for other docstructs
     * @param docStructType document structure type to check against configured allowlist
     * @return true if tree view is enabled for the given document structure type, false otherwise
     */
    public boolean isTocTreeView(String docStructType) {
        List<HierarchicalConfiguration<ImmutableNode>> hcList = getLocalConfigurationsAt("toc.useTreeView");
        if (hcList == null || hcList.isEmpty()) {
            return false;
        }
        HierarchicalConfiguration<ImmutableNode> hc = hcList.get(0);
        String docStructTypes = hc.getString("[@showDocStructs]");
        boolean allowed = hc.getBoolean(".");
        if (!allowed) {
            // logger.trace("Tree view disabled"); //NOSONAR Debug
            return false;
        }

        if (docStructTypes != null) {
            String[] docStructTypesSplit = docStructTypes.split(";");
            for (String dst : docStructTypesSplit) {
                if ("_ALL".equals(dst) || dst.equals(docStructType)) {
                    logger.trace("Tree view for {} allowed", docStructType);
                    return true;
                }
            }

        }

        return false;
    }

    //

    /**
     * isDisplaySidebarBrowsingTerms.
     *
     * @return true if the browsing terms sidebar widget is enabled, false otherwise
     * @should return correct value
     */
    public boolean isDisplaySidebarBrowsingTerms() {
        return getSidebarWidgetBooleanValue("browsing-terms", "[@enabled]", true);
    }

    /**
     * isSidebarRssFeedWidgetEnabled.
     *
     * @return true if the RSS feed sidebar widget is enabled, false otherwise
     * @should return correct value
     */
    public boolean isSidebarRssFeedWidgetEnabled() {
        return getSidebarWidgetBooleanValue("rss", "[@enabled]", true);
    }

    /**
     * Returns a list containing all simple facet fields of the {@code _DEFAULT} facet template (the sidebar facet set).
     *
     * @should return correct order
     * @return a list of all configured facet field names
     */
    public List<String> getAllFacetFields() {
        return getFacetFieldsForTemplate(StringConstants.DEFAULT_NAME);
    }

    /**
     * Returns the {@code <field>} names configured in the named {@code <facets><template>} block. Falls back to the {@code _DEFAULT} template if the
     * requested template is not present.
     *
     * @param templateName name of the facet template to read
     * @return ordered list of facet field names; empty list if neither the named nor the {@code _DEFAULT} template exist
     */
    public List<String> getFacetFieldsForTemplate(String templateName) {
        List<String> ret = new ArrayList<>();
        for (HierarchicalConfiguration<ImmutableNode> fieldConfig : getFacetFieldConfigsForTemplate(templateName, "field")) {
            String field = fieldConfig.getString(".", "");
            if (StringUtils.isNotBlank(field)) {
                ret.add(field);
            }
        }
        return ret;
    }

    /**
     * Returns the {@code <field>}/{@code <hierarchicalField>} (etc.) sub-configurations of the named facet template, selected via
     * {@link #selectTemplate(List, String, boolean)} with {@code _DEFAULT} fallback.
     *
     * @param templateName name of the facet template to read
     * @param elementName facet element name within the template (e.g. {@code field}, {@code hierarchicalField})
     * @return list of matching sub-configurations; empty list if the template is absent
     */
    private List<HierarchicalConfiguration<ImmutableNode>> getFacetFieldConfigsForTemplate(String templateName, String elementName) {
        HierarchicalConfiguration<ImmutableNode> template = resolveFacetTemplate(templateName);
        if (template == null) {
            return Collections.emptyList();
        }
        return template.configurationsAt(elementName);
    }

    /**
     * Resolves a {@code <facets><template>} by name, searching the local (deployment) config first and then the packaged default config, so a
     * template defined in either is found and a local definition wins. If the requested template is not found anywhere, falls back to the
     * {@code _DEFAULT} template (again local-first) and logs a warning. If the local config has no {@code <template>} at all but still uses the
     * deprecated flat {@code <facets><field>} layout, that legacy config is ignored and an ERROR is logged.
     *
     * @param templateName requested template name
     * @return the matching template sub-configuration, or null if neither the requested template nor {@code _DEFAULT} exist anywhere
     */
    private HierarchicalConfiguration<ImmutableNode> resolveFacetTemplate(String templateName) {
        List<HierarchicalConfiguration<ImmutableNode>> localTemplates = getConfigLocal().configurationsAt("search.facets.template");
        List<HierarchicalConfiguration<ImmutableNode>> defaultTemplates = getConfig().configurationsAt("search.facets.template");

        if ((localTemplates == null || localTemplates.isEmpty()) && isLocalFacetConfigLegacy()) {
            warnLegacyFacetConfigOnce();
        }

        // Exact match by name: local first, then packaged default.
        HierarchicalConfiguration<ImmutableNode> template = selectTemplate(localTemplates, templateName, false);
        if (template == null) {
            template = selectTemplate(defaultTemplates, templateName, false);
        }
        if (template != null) {
            return template;
        }

        // Requested template not found anywhere: warn (once per name), then fall back to _DEFAULT (local first).
        if (!StringConstants.DEFAULT_NAME.equals(templateName)) {
            warnMissingFacetTemplateOnce(templateName);
        }
        template = selectTemplate(localTemplates, StringConstants.DEFAULT_NAME, false);
        if (template == null) {
            template = selectTemplate(defaultTemplates, StringConstants.DEFAULT_NAME, false);
        }
        return template;
    }

    private void warnMissingFacetTemplateOnce(String templateName) {
        if (loggedMissingFacetTemplates.add(templateName)) {
            logger.warn("Facet template '{}' not found in local or default configuration; falling back to the '{}' template.", templateName,
                    StringConstants.DEFAULT_NAME);
        }
    }

    /**
     * @return true if the local config still uses the deprecated flat facet layout ({@code <field>}/{@code <hierarchicalField>}/{@code <geoField>}
     *         directly under {@code <facets>}) instead of the required {@code <template>} layer
     */
    private boolean isLocalFacetConfigLegacy() {
        HierarchicalConfiguration<ImmutableNode> local = getConfigLocal();
        return !local.configurationsAt("search.facets.field").isEmpty()
                || !local.configurationsAt("search.facets.hierarchicalField").isEmpty()
                || !local.configurationsAt("search.facets.geoField").isEmpty();
    }

    private void warnLegacyFacetConfigOnce() {
        if (!legacyFacetConfigLogged) {
            legacyFacetConfigLogged = true;
            logger.error("Deprecated <search><facets> configuration without a <template> element found in the local config. "
                    + "Facet fields must be wrapped in a <template name=\"_DEFAULT\"> element. "
                    + "Ignoring the local facet configuration and falling back to the default configuration from the JAR.");
        }
    }

    /**
     * 
     * @return the list of configured regular (non-range, non-hierarchical) facet field names
     */
    public List<String> getRegularFacetFields() {
        List<String> ret = new ArrayList<>();
        for (String field : getAllFacetFields()) {
            String type = getFacetFieldType(field);
            if (StringUtils.isEmpty(type)) {
                ret.add(field);
            }
        }

        return ret;
    }

    /**
     * getBooleanFacetFields.
     *
     * @return a list of configured boolean-type facet field names
     * @should return all values
     */
    public List<String> getBooleanFacetFields() {
        List<String> ret = new ArrayList<>();
        for (String field : getAllFacetFields()) {
            String type = getFacetFieldType(field);
            if (type != null && type.equalsIgnoreCase("boolean")) {
                ret.add(field);
            }
        }

        return ret;
    }

    /**
     * getHierarchicalFacetFields.
     *
     * @return a list of configured hierarchical-type facet field names
     * @should return all values
     */
    public List<String> getHierarchicalFacetFields() {
        List<String> ret = new ArrayList<>();
        for (String field : getAllFacetFields()) {
            String type = getFacetFieldType(field);
            if (type != null && type.equalsIgnoreCase("hierarchical")) {
                ret.add(field);
            }
        }

        return ret;
    }

    /**
     * getQueryFacetFields.
     *
     * @return a list of configured query-type facet field names (e.g. the dynamic-collection facet)
     * @should return all values
     */
    public List<String> getQueryFacetFields() {
        List<String> ret = new ArrayList<>();
        for (String field : getAllFacetFields()) {
            String type = getFacetFieldType(field);
            if (type != null && type.equalsIgnoreCase("query")) {
                ret.add(field);
            }
        }

        return ret;
    }

    /**
     * isQueryFacetField.
     *
     * @param facetField facet field name to test
     * @return true if the given field is configured as a query-type facet
     */
    public boolean isQueryFacetField(String facetField) {
        return getQueryFacetFields().contains(facetField);
    }

    /**
     * getRangeFacetFields.
     *
     * @return List of facet fields to be used as range values
     * @should return all values
     */
    public List<String> getRangeFacetFields() {
        List<String> ret = new ArrayList<>();
        for (String field : getAllFacetFields()) {
            String type = getFacetFieldType(field);
            if (type != null && type.equalsIgnoreCase("range")) {
                ret.add(field);
            }
        }

        return ret;
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured minimum value for the range facet field, or Integer.MIN_VALUE if not configured
     * @should return correct value
     * @should return INT_MIN if no value configured
     */
    public int getRangeFacetFieldMinValue(String facetField) {
        String val = getPropertyForFacetField(facetField, "[@minValue]", null);
        if (StringUtils.isNotEmpty(val)) {
            return Integer.parseInt(val);
        }

        return Integer.MIN_VALUE;
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured maximum value for the range facet field, or Integer.MAX_VALUE if not configured
     * @should return correct value
     * @should return INT_MAX if no value configured
     */
    public int getRangeFacetFieldMaxValue(String facetField) {
        String val = getPropertyForFacetField(facetField, "[@maxValue]", null);
        if (StringUtils.isNotEmpty(val)) {
            return Integer.parseInt(val);
        }

        return Integer.MAX_VALUE;
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured display style for the facet field, or an empty string if not configured
     * @should return correct value
     */
    public String getFacetFieldStyle(String facetField) {
        return getPropertyForFacetField(facetField, "[@style]", "");
    }

    /**
     *
     * @return the configured display style for the search facets sidebar; either "widgets" (default) or "combined"
     * @should return correct value
     * @should return widgets if value empty
     * @should return widgets if value invalid
     */
    public String getFacetsStyle() {
        String style = getLocalString("search.facets[@style]", "widgets");
        return "combined".equals(style) ? "combined" : "widgets";
    }

    /**
     * getGeoFacetFields.
     *
     * @return a list of configured geo-type facet field names
     * @should return all values
     */
    public List<String> getGeoFacetFields() {
        List<String> ret = new ArrayList<>();
        for (String field : getAllFacetFields()) {
            String type = getFacetFieldType(field);
            if (type != null && type.equalsIgnoreCase("geo")) {
                ret.add(field);
            }
        }

        return ret;
    }

    /**
     * @param facetField facet field name
     * @return the configured spatial predicate for the geo facet field, defaulting to ISWITHIN
     * @should return correct value
     */
    public String getGeoFacetFieldPredicate(String facetField) {
        return getPropertyForFacetField(facetField, "[@predicate]", "ISWITHIN");

    }

    /**
     * @param facetField facet field name
     * @return the configured value indicating whether search hits should be shown in the geo facet map
     * @should return correct value
     */
    public boolean isShowSearchHitsInGeoFacetMap(String facetField) {
        String value = getPropertyForFacetField(facetField, "[@displayResultsOnMap]", "true");
        return Boolean.valueOf(value.trim());
    }

    /**
     * getInitialFacetElementNumber.
     *
     * @param facetField facet field name to look up
     * @return Number of initial facet values
     * @should return correct value
     * @should return default value if field not found
     */
    public int getInitialFacetElementNumber(String facetField) {
        if (StringUtils.isBlank(facetField)) {
            return getLocalInt("search.facets.initialElementNumber", 3);
        }

        String value = getPropertyForFacetField(facetField, "[@initialElementNumber]", "-1");
        return Integer.parseInt(value.trim());
    }

    /**
     * getFacetFieldDescriptionKey.
     *
     * @param facetField facet field name to look up
     * @return Optional description message key
     * @should return correct value
     */
    public String getFacetFieldDescriptionKey(String facetField) {
        return getPropertyForFacetField(facetField, "[@descriptionKey]", null);
    }

    /**
     * getSortOrder.
     *
     * @param facetField facet field name to look up
     * @return the configured sort order for the given facet field (e.g. "default", "asc", "desc")
     * @should return configured sort order for field
     */
    public String getSortOrder(String facetField) {
        return getPropertyForFacetField(facetField, "[@sortOrder]", "default");
    }

    /**
     * Returns a list of values to prioritize for the given facet field.
     *
     * @param field facet field name to look up
     * @return List of priority values; empty list if none found for the given field
     * @should return return all configured elements for regular fields
     * @should return return all configured elements for hierarchical fields
     */
    public List<String> getPriorityValuesForFacetField(String field) {
        if (StringUtils.isBlank(field)) {
            return new ArrayList<>();
        }

        String priorityValues = getPropertyForFacetField(field, "[@priorityValues]", "");
        if (priorityValues == null) {
            return new ArrayList<>();
        }
        String[] priorityValuesSplit = priorityValues.split(";");

        return Arrays.asList(priorityValuesSplit);
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured label field name for the facet field, or null if not configured
     * @should return correct value
     * @should return null if no value found
     */
    public String getLabelFieldForFacetField(String facetField) {
        return getPropertyForFacetField(facetField, "[@labelField]", null);
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured value indicating whether facet field labels should be translated
     * @should return correct value
     */
    public boolean isTranslateFacetFieldLabels(String facetField) {
        return isTranslateFacetFieldLabels(StringConstants.DEFAULT_NAME, facetField);
    }

    /**
     * Template-aware variant of {@link #isTranslateFacetFieldLabels(String)}.
     *
     * @param templateName name of the facet template to read
     * @param facetField facet field name to look up
     * @return whether facet value labels for the given field should be translated
     */
    public boolean isTranslateFacetFieldLabels(String templateName, String facetField) {
        String value = getPropertyForFacetField(templateName, facetField, "[@translateLabels]", "true");
        return Boolean.parseBoolean(value);
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured grouping length for the facet field, or -1 if not configured
     * @should return correct value
     */
    public int getGroupToLengthForFacetField(String facetField) {
        String value = getPropertyForFacetField(facetField, "[@groupToLength]", "-1");
        return Integer.parseInt(value);
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured value indicating whether the facet field should always be applied to unfiltered hits
     * @should return correct value
     */
    public boolean isAlwaysApplyFacetFieldToUnfilteredHits(String facetField) {
        String value = getPropertyForFacetField(facetField, "[@alwaysApplyToUnfilteredHits]", "false");
        return Boolean.valueOf(value);
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured value indicating whether the facet field should be skipped in the widget
     * @should return correct value
     */
    public boolean isFacetFieldSkipInWidget(String facetField) {
        String value = getPropertyForFacetField(facetField, "[@skipInWidget]", "false");
        return Boolean.valueOf(value);
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured value indicating whether a value filter should be displayed for the facet field
     * @should return correct value
     */
    public boolean isFacetFieldDisplayValueFilter(String facetField) {
        String value = getPropertyForFacetField(facetField, "[@displayValueFilter]", "true");
        return Boolean.valueOf(value);
    }

    /**
     *
     * @param facetField facet field name
     * @return the configured type of the facet field, or an empty string if not configured
     */
    public String getFacetFieldType(String facetField) {
        return getPropertyForFacetField(facetField, XML_PATH_ATTRIBUTE_TYPE, "");
    }

    /**
     * @param facetField facet field name
     * @return the configured multi-value operator for the facet field, defaulting to AND
     * @should return correct value
     */
    public String getMultiValueOperatorForField(String facetField) {
        return getPropertyForFacetField(facetField, "[@multiValueOperator]", "AND");
    }

    /**
     * Boilerplate code for retrieving values from regular and hierarchical facet field configurations.
     *
     * <p>
     * Hot path: called dozens of times per facet field during every search-result render. The underlying {@code getLocalConfigurationsAt} rebuilds a
     * fresh {@code BaseHierarchicalConfiguration} (with full {@code ConfigurationInterpolator} init) for every facet node on every call, which
     * dominated the server-side latency on result pages with many configured facet fields. Results are therefore cached in
     * {@link #facetFieldPropertyCache}; the cache is invalidated on config reload and on {@link #overrideValue(String, Object)} for
     * {@code search.facets.*} paths.
     *
     * @param facetField Facet field
     * @param property Element or attribute name to check
     * @param defaultValue Value that is returned if none was found
     * @return Found value or defaultValue
     * @should cache resolved value across repeated calls
     * @should return default value for blank facet field without populating cache
     */
    String getPropertyForFacetField(String facetField, String property, String defaultValue) {
        return getPropertyForFacetField(StringConstants.DEFAULT_NAME, facetField, property, defaultValue);
    }

    /**
     * Template-aware variant of {@link #getPropertyForFacetField(String, String, String)}. Resolves the property from the {@code <field>} entry
     * within the named {@code <facets><template>} block, so the same Solr field may carry different attributes in different templates (e.g. the
     * sidebar {@code _DEFAULT} set vs. a quick-filter set).
     *
     * @param templateName name of the facet template to read
     * @param facetField Facet field
     * @param property Element or attribute name to check
     * @param defaultValue Value that is returned if none was found
     * @return Found value or defaultValue
     */
    String getPropertyForFacetField(String templateName, String facetField, String property, String defaultValue) {
        if (StringUtils.isBlank(facetField)) {
            return defaultValue;
        }

        // Cache key intentionally excludes defaultValue: the cache stores the *raw* XML lookup
        // outcome (present or absent) and only the caller controls the fallback. This keeps the
        // cache independent of how different callers spell the default for the same property.
        // ASCII Unit Separator (US, 0x1F): an explicit, non-printable separator that cannot occur
        // in a Solr field name or XML attribute path, so the concatenated cache key is unambiguous
        // even when facetField/property contain spaces or other punctuation.
        String cacheKey = templateName + '\u001F' + facetField + '\u001F' + property;
        // computeIfAbsent collapses the previous get/null-check/put into a single atomic call:
        // it preserves the negative-caching semantics (the resolver may return Optional.empty(), which
        // is stored and short-circuits later lookups) and prevents duplicate resolves when concurrent
        // threads hit the same missing key. S2789 false positive on the prior null-check is gone.
        Optional<String> cached = facetFieldPropertyCache.computeIfAbsent(cacheKey,
                k -> resolveFacetFieldProperty(templateName, facetField, property));
        return cached.orElse(defaultValue);
    }

    /**
     * Raw XML lookup for {@link #getPropertyForFacetField(String, String, String)}, without caching. Preserves the original lookup order (regular
     * fields first, then hierarchical fields) and the "first matching, non-null value wins" semantics of the previous inlined implementation.
     *
     * @param facetField non-blank facet field name
     * @param property element or attribute path to read (e.g. {@code [@sortOrder]})
     * @return present {@link Optional} with the XML value if a matching field node exposes this property; empty {@link Optional} otherwise (caller
     *         applies default)
     */
    private Optional<String> resolveFacetFieldProperty(String templateName, String facetField, String property) {
        String facetifiedField = SearchHelper.facetifyField(facetField);
        String untokenized = facetField + SolrConstants.SUFFIX_UNTOKENIZED;

        // Regular fields first, then hierarchical fields (legacy element name), both scoped to the selected template
        for (String elementName : new String[] { "field", "hierarchicalField" }) {
            for (HierarchicalConfiguration<ImmutableNode> fieldConfig : getFacetFieldConfigsForTemplate(templateName, elementName)) {
                String nodeText = fieldConfig.getString(".", "");
                if (nodeText.equals(facetField) || untokenized.equals(nodeText) || nodeText.equals(facetifiedField)) {
                    String ret = fieldConfig.getString(property);
                    if (ret != null) {
                        return Optional.of(ret);
                    }
                }
            }
        }

        return Optional.empty();
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Overridden to invalidate {@link #facetFieldPropertyCache} whenever a {@code search.facets.*} property is changed at runtime, so tests and
     * admin-tooling that mutate the config see the updated value on the next lookup.
     *
     * @should invalidate facet field property cache for facet paths
     * @should not invalidate facet field property cache for non facet paths
     */
    @Override
    public void overrideValue(String property, Object value) {
        super.overrideValue(property, value);
        if (property != null && property.startsWith(FACET_CONFIG_PATH_PREFIX)) {
            facetFieldPropertyCache.clear();
        }
        if (property != null && property.startsWith(METADATA_ROLES_CONFIG_PATH_PREFIX)) {
            metadataRoleOverrides = null;
        }
    }

    /**
     * Exposed for unit tests that need to inspect the {@link #facetFieldPropertyCache} state. Not intended as a public API.
     *
     * @return the number of entries currently cached in the facet-field property cache
     */
    int getFacetFieldPropertyCacheSize() {
        return facetFieldPropertyCache.size();
    }

    /**
     * Returns the Solr fields of the given metadata role in priority order. A non-empty list configured under {@code metadataRoles} replaces the
     * built-in default list completely.
     *
     * @param role metadata role
     * @return configured field list if overridden, otherwise {@link MetadataRole#getDefaultFields()}
     * @should return override replacing defaults
     * @should return defaults if not overridden
     * @should ignore unknown role and empty list
     * @should accept catalogue roles
     * @should reflect override value
     */
    public List<String> getMetadataRoleFields(MetadataRole role) {
        List<String> fields = getMetadataRoleOverrides().get(role);
        return fields != null ? fields : role.getDefaultFields();
    }

    /**
     * Checks whether the given metadata role has a non-empty field list in the configuration.
     *
     * @param role metadata role
     * @return true if the configuration overrides the default fields of the role; false otherwise
     * @should return false for empty role element
     */
    public boolean isMetadataRoleOverridden(MetadataRole role) {
        return getMetadataRoleOverrides().containsKey(role);
    }

    private Map<MetadataRole, List<String>> getMetadataRoleOverrides() {
        Map<MetadataRole, List<String>> ret = metadataRoleOverrides;
        if (ret == null) {
            // Touching the configs first lets the reload listeners reset the cache before it is filled again
            getConfig();
            getConfigLocal();
            ret = readMetadataRoleOverrides();
            metadataRoleOverrides = ret;
        }
        return ret;
    }

    private Map<MetadataRole, List<String>> readMetadataRoleOverrides() {
        Map<MetadataRole, List<String>> map = new EnumMap<>(MetadataRole.class);
        for (HierarchicalConfiguration<ImmutableNode> roleConfig : getLocalConfigurationsAt("metadataRoles.role")) {
            String name = roleConfig.getString("[@name]");
            Optional<MetadataRole> role = MetadataRole.getByConfigName(name);
            if (role.isEmpty()) {
                logger.warn("Unknown metadata role '{}' in metadataRoles configuration; ignoring.", name);
                continue;
            }
            List<String> fields = new ArrayList<>();
            for (String field : roleConfig.getList(String.class, "field", Collections.emptyList())) {
                if (StringUtils.isNotBlank(field)) {
                    fields.add(field.trim());
                }
            }
            if (fields.isEmpty()) {
                logger.warn("Metadata role '{}' has no fields in metadataRoles configuration; using the default fields.", name);
                continue;
            }
            map.put(role.get(), Collections.unmodifiableList(fields));
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * isSortingEnabled.
     *
     * @should return correct value
     * @return true if search result sorting is enabled, false otherwise
     */
    public boolean isSortingEnabled() {
        return getLocalBoolean("search.sorting[@enabled]", true);
    }

    /**
     * getEmptySearchSortField.
     *
     * @should return correct value
     * @return the sort field applied when a search has no scoring terms and no explicit user sort (browse/collection
     *         listing), instead of the arbitrary relevance/docid order. A leading '!' denotes descending order; an empty
     *         value disables the fallback. Defaults to newest-updated first ({@code !SORT_DATEUPDATED}).
     */
    public String getEmptySearchSortField() {
        return getLocalString("search.sorting[@emptySearchSort]", "!" + SolrConstants.PREFIX_SORT + SolrConstants.DATEUPDATED);
    }

    /**
     * isSearchBoostingEnabled.
     *
     * @should return correct value
     * @return true if the relevance boost query should be applied to searches; false otherwise
     */
    public boolean isSearchBoostingEnabled() {
        return getLocalBoolean("search.boosting[@enabled]", true);
    }

    /**
     * getSearchBoostFactor.
     *
     * @should return correct value
     * @return the overall multiplier applied to the combined boost query (replaces the former hardcoded factor)
     */
    public float getSearchBoostFactor() {
        return getLocalFloat("search.boosting[@factor]", 20.0f);
    }

    /**
     * isSearchGroupCooccurrenceBoostEnabled.
     *
     * @should return correct value
     * @return true if records whose advanced-search terms co-occur within a single metadata group should be boosted
     */
    public boolean isSearchGroupCooccurrenceBoostEnabled() {
        return getLocalBoolean("search.boosting[@groupCooccurrence]", true);
    }

    /**
     * getSearchGroupCooccurrenceBoostWeight.
     *
     * @should return correct value
     * @return the additive weight applied to records whose advanced-search terms co-occur within a single metadata group
     */
    public float getSearchGroupCooccurrenceBoostWeight() {
        return getLocalFloat("search.boosting[@groupCooccurrenceWeight]", 100.0f);
    }

    /**
     * getSearchBoostFields.
     *
     * @should return all configured elements
     * @return list of configured {@link SearchBoostFieldConfiguration}s, each pairing a Solr field with its relative weight
     */
    public List<SearchBoostFieldConfiguration> getSearchBoostFields() {
        List<HierarchicalConfiguration<ImmutableNode>> fields = getLocalConfigurationsAt(XML_PATH_SEARCH_BOOSTING_FIELD);
        if (fields == null || fields.isEmpty()) {
            return new ArrayList<>();
        }

        List<SearchBoostFieldConfiguration> ret = new ArrayList<>(fields.size());
        for (HierarchicalConfiguration<ImmutableNode> fieldConfig : fields) {
            String field = fieldConfig.getString(".");
            if (StringUtils.isEmpty(field)) {
                logger.warn("No search boost field name defined, skipping.");
                continue;
            }
            float weight = fieldConfig.getFloat("[@weight]", 1.0f);
            String condition = fieldConfig.getString(XML_PATH_ATTRIBUTE_CONDITION, SearchBoostFieldConfiguration.DEFAULT_CONDITION);
            ret.add(new SearchBoostFieldConfiguration(field, weight, condition));
        }

        return ret;
    }

    /**
     * Replaces the configured search boosting fields at runtime. Intended for tests and admin tooling, mirroring
     * {@link #overrideValue(String, Object)} (which cannot build the nested field list with attributes).
     *
     * @param fields the boost field configurations to set; a null or empty list clears all configured boost fields
     * @should override boost fields including condition
     */
    public void overrideBoostFields(List<SearchBoostFieldConfiguration> fields) {
        for (XMLConfiguration config : new XMLConfiguration[] { getConfig(), getConfigLocal() }) {
            config.clearTree(XML_PATH_SEARCH_BOOSTING_FIELD);
            if (fields == null) {
                continue;
            }
            for (SearchBoostFieldConfiguration field : fields) {
                // (-1) creates a new <field> node with its text value; subsequent un-indexed attribute keys target that same node
                config.addProperty(XML_PATH_SEARCH_BOOSTING_FIELD + "(-1)", field.getField());
                config.addProperty(XML_PATH_SEARCH_BOOSTING_FIELD + "[@weight]", field.getWeight());
                if (StringUtils.isNotEmpty(field.getCondition())
                        && !SearchBoostFieldConfiguration.DEFAULT_CONDITION.equals(field.getCondition())) {
                    config.addProperty(XML_PATH_SEARCH_BOOSTING_FIELD + XML_PATH_ATTRIBUTE_CONDITION, field.getCondition());
                }
            }
        }
    }

    /**
     * getDefaultSortField.
     *
     * @param language language code for selecting language-specific sort fields
     * @return the configured default sort field for the given language, or the relevance sort constant if not configured
     * @should return correct value
     * @should return correct language value
     */
    public String getDefaultSortField(String language) {
        List<HierarchicalConfiguration<ImmutableNode>> fields = getLocalConfigurationsAt(XML_PATH_SEARCH_SORTING_FIELD);
        if (fields == null || fields.isEmpty()) {
            return SolrConstants.SORT_RELEVANCE;
        }

        for (HierarchicalConfiguration<ImmutableNode> fieldConfig : fields) {
            if (fieldConfig.getBoolean(XML_PATH_ATTRIBUTE_DEFAULT, false)) {
                String field = fieldConfig.getString(".");
                if (StringUtils.isEmpty(language) || !field.contains(SolrConstants.MIDFIX_LANG) || field.endsWith(language.toUpperCase())) {
                    return field;
                }
            }

        }

        return SolrConstants.SORT_RELEVANCE;
    }

    /**
     * getSortFields.
     *
     * @should return return all configured elements
     * @return a list of configured sort field names for search results
     */
    public List<String> getSortFields() {
        return getLocalList(XML_PATH_SEARCH_SORTING_FIELD);
    }

    /**
     *
     * @param language language code for filtering language-specific sort fields
     * @return List of {@link SearchSortingOption}s from configured sorting fields
     * @should place default sorting field on top
     * @should include ascending and descending entries for the same field
     * @should ignore secondary fields from default config
     * @should ignore fields with mismatched language
     */
    public List<SearchSortingOption> getSearchSortingOptions(String language) {
        List<SearchSortingOption> options = new ArrayList<>();
        //default option
        String defaultField = getDefaultSortField(language);
        if (defaultField.charAt(0) == '!') {
            defaultField = defaultField.substring(1);
        }
        if (defaultField.contains(";")) {
            defaultField = defaultField.substring(0, defaultField.indexOf(";"));
        }
        List<String> fields = getSortFields();
        fields.remove(defaultField);
        fields.add(0, defaultField);
        for (final String f : fields) {
            String field = f;
            if (field.charAt(0) == '!') {
                field = field.substring(1);
            }
            if (field.contains(";")) {
                field = field.substring(0, field.indexOf(";"));
            }
            SearchSortingOption option = new SearchSortingOption(field, true);
            // Add option unless already in the list or there's a direct language mismatch
            if (!options.contains(option) && (StringUtils.isEmpty(language) || !option.getField().contains(SolrConstants.MIDFIX_LANG)
                    || option.getField().endsWith(SolrConstants.MIDFIX_LANG + language.toUpperCase()))) {
                options.add(new SearchSortingOption(field, true));
                // Add descending option for most fields
                if (!SolrConstants.SORT_RANDOM.equals(field) && !SolrConstants.SORT_RELEVANCE.equals(field)) {
                    options.add(new SearchSortingOption(field, false));
                }
            }
        }

        return options;
    }

    /**
     * getStaticSortFields.
     *
     * @should return return all configured elements
     * @return a list of configured static sort field names that are always applied to search results
     */
    public List<String> getStaticSortFields() {
        return getLocalList("search.sorting.static.field");
    }

    /**
     * @param field sort field name
     * @return an Optional containing the configured message key for ascending sort label, or empty if not configured
     */
    public Optional<String> getSearchSortingKeyAscending(String field) {
        List<HierarchicalConfiguration<ImmutableNode>> fieldConfigs = getLocalConfigurationsAt(XML_PATH_SEARCH_SORTING_FIELD);
        for (HierarchicalConfiguration<ImmutableNode> conf : fieldConfigs) {
            String configField = conf.getString(".");
            if (Strings.CS.equals(configField, field)) {
                return Optional.ofNullable(conf.getString("[@dropDownAscMessageKey]", null));
            }
        }
        return Optional.empty();
    }

    /**
     *
     * @param field sort field name
     * @return an Optional containing the configured message key for descending sort label, or empty if not configured
     */
    public Optional<String> getSearchSortingKeyDescending(String field) {
        List<HierarchicalConfiguration<ImmutableNode>> fieldConfigs = getLocalConfigurationsAt(XML_PATH_SEARCH_SORTING_FIELD);
        for (HierarchicalConfiguration<ImmutableNode> conf : fieldConfigs) {
            String configField = conf.getString(".");
            if (Strings.CS.equals(configField, field)) {
                return Optional.ofNullable(conf.getString("[@dropDownDescMessageKey]", null));
            }
        }
        return Optional.empty();
    }

    /**
     * getUrnResolverUrl.
     *
     * @should return correct value
     * @return the configured URN resolver base URL
     */
    public String getUrnResolverUrl() {
        return getLocalString("urls.urnResolver",
                new StringBuilder(BeanUtils.getServletPathWithHostAsUrlFromJsfContext()).append("/resolver?urn=").toString());
    }

    /**
     * The maximal image size retrievable with only the permission to view thumbnails.
     *
     * @should return correct value
     * @return the maximal image width
     */
    public int getThumbnailImageAccessMaxWidth() {
        return getLocalInt("accessConditions.thumbnailImageAccessMaxWidth", getLocalInt("accessConditions.unconditionalImageAccessMaxWidth", 120));
    }

    /**
     * The maximal image size retrievable with the permission to view images but without the permission to zoom images.
     *
     * @should return correct value
     * @return the maximal image width, default ist 600
     */
    public int getUnzoomedImageAccessMaxWidth() {
        return getLocalInt("accessConditions.unzoomedImageAccessMaxWidth", 0);
    }

    /**
     * isFullAccessForLocalhost.
     *
     * @should return correct value
     * @should return configured value after temporary override
     * @return true if full access is granted to requests from localhost, false otherwise
     */
    public boolean isFullAccessForLocalhost() {
        return getLocalBoolean("accessConditions.fullAccessForLocalhost", false);
    }

    /**
     * isGeneratePdfInMessageQueue.
     *
     * @should return correct value
     * @return true if PDF generation is handled via the message queue, false otherwise
     */
    public boolean isGeneratePdfInMessageQueue() {
        return getLocalBoolean("pdf.generateInMessageQueue", getLocalBoolean("pdf.externalPdfGeneration", false));
    }

    /**
     * isPdfApiDisabled.
     *
     * @should return correct value
     * @return true if the PDF API is disabled, false otherwise
     */
    public boolean isPdfApiDisabled() {
        return getLocalBoolean("pdf.pdfApiDisabled", false);
    }

    /**
     * isTitlePdfEnabled.
     *
     * @should return correct value
     * @return true if PDF download for the title page is enabled, false otherwise
     */
    public boolean isTitlePdfEnabled() {
        return getLocalBoolean("pdf.titlePdfEnabled", true);
    }

    /**
     * isTocPdfEnabled.
     *
     * @should return correct value
     * @return true if PDF download for the table of contents is enabled, false otherwise
     */
    public boolean isTocPdfEnabled() {
        return getLocalBoolean("pdf.tocPdfEnabled", true);
    }

    /**
     * isMetadataPdfEnabled.
     *
     * @should return correct value
     * @return true if PDF download including metadata is enabled, false otherwise
     */
    public boolean isMetadataPdfEnabled() {
        return getLocalBoolean("pdf.metadataPdfEnabled", true);
    }

    /**
     * isPagePdfEnabled.
     *
     * @should return correct value
     * @return true if PDF download for individual pages is enabled, false otherwise
     */
    public boolean isPagePdfEnabled() {
        return getLocalBoolean("pdf.pagePdfEnabled", false);
    }

    /**
     * Allow single page PDF downloads to use prerendered page PDFs
     * 
     * @return true if prerendered PDFs may be used for single page PDF download. If false, the PDF is always generated from the image file
     */
    public boolean isUsePdfSourceForPagePdfs() {
        return getLocalBoolean("pdf.pagePdfEnabled[@usePdfSource]", true);
    }

    /**
     * isDocHierarchyPdfEnabled.
     *
     * @should return correct value
     * @return true if PDF download for the full document hierarchy is enabled, false otherwise
     */
    public boolean isDocHierarchyPdfEnabled() {
        return getLocalBoolean("pdf.docHierarchyPdfEnabled", false);
    }

    /**
     * isTitleEpubEnabled.
     *
     * @should return correct value
     * @return true if EPUB download for the title is enabled, false otherwise
     */
    public boolean isTitleEpubEnabled() {
        return getLocalBoolean("epub.titleEpubEnabled", false);
    }

    /**
     * isTocEpubEnabled.
     *
     * @should return correct value
     * @return true if EPUB download for the table of contents is enabled, false otherwise
     */
    public boolean isTocEpubEnabled() {
        return getLocalBoolean("epub.tocEpubEnabled", false);
    }

    /**
     * isMetadataEpubEnabled.
     *
     * @should return correct value
     * @return true if EPUB download including metadata is enabled, false otherwise
     */
    public boolean isMetadataEpubEnabled() {
        return getLocalBoolean("epub.metadataEpubEnabled", false);
    }

    /**
     * getDownloadFolder.
     *
     * @should return correct value for pdf
     * @should return correct value for epub
     * @should return empty string if type unknown
     * @param type download type (pdf, epub, or resource)
     * @return the configured download folder path for the given type, or an empty string for unknown types
     */
    public String getDownloadFolder(String type) {
        switch (type.toLowerCase()) {
            case "pdf":
                return getLocalString("pdf.downloadFolder", "/opt/digiverso/viewer/pdf_download");
            case "epub":
                return getLocalString("epub.downloadFolder", "/opt/digiverso/viewer/epub_download");
            case "resource":
                return getLocalString("externalResource.downloadFolder", "/opt/digiverso/viewer/resource_download");
            default:
                return "";

        }
    }

    public Map<String, String> getDownloadHeader(String externalResourceUrl) {

        if (StringUtils.isBlank(externalResourceUrl)) {
            return Collections.emptyMap();
        }

        List<HierarchicalConfiguration<ImmutableNode>> configs = getAllConfigurationsAt("externalResource.urls.template");

        for (HierarchicalConfiguration<ImmutableNode> templateConfig : configs) {
            String templateUrl = templateConfig.getString("url", "");
            if (externalResourceUrl.equals(templateUrl)) {
                Map<String, String> headerMap = new HashMap<>();
                List<HierarchicalConfiguration<ImmutableNode>> headerConfigs = templateConfig.configurationsAt("httpHeader");
                for (HierarchicalConfiguration<ImmutableNode> headerConfig : headerConfigs) {
                    String key = headerConfig.getString("[@key]", "");
                    String value = headerConfig.getString("[@value]", "");
                    if (StringUtils.isNoneBlank(key, value)) {
                        headerMap.put(key, value);
                    }
                }
                return headerMap;
            }
        }
        return Collections.emptyMap();
    }

    public boolean isExternalResourceUrlsEnabled() {
        return getLocalBoolean("externalResource[@enabled]", false);
    }

    public List<String> getExternalResourceUrlTemplates() {
        if (!isExternalResourceUrlsEnabled()) {
            return Collections.emptyList();
        }
        List<HierarchicalConfiguration<ImmutableNode>> configs = getAllConfigurationsAt("externalResource.urls.template");
        List<String> templates = new ArrayList<>();
        for (HierarchicalConfiguration<ImmutableNode> templateConfig : configs) {
            String url = templateConfig.getString(".", "");
            if (StringUtils.isNotBlank(url)) {
                templates.add(url);
            } else {
                url = templateConfig.getString("url", "");
                if (StringUtils.isNotBlank(url)) {
                    templates.add(url);
                }
            }
        }
        return templates.stream().distinct().toList();
    }

    public Duration getExternalResourceTimeBeforeDeletion() {
        int amount = getLocalInt("externalResource.deleteAfter.value", 1);
        String unitString = getLocalString("externalResource.deleteAfter.unit", ChronoUnit.DAYS.name());
        try {
            ChronoUnit unit = ChronoUnit.valueOf(unitString.toUpperCase());
            return Duration.of(amount, unit);
        } catch (IllegalArgumentException e) {
            logger.warn("Could not read temporal unit from string '{}' in config field 'externalResource.deleteAfter.unit'. Assuming days.",
                    unitString);
            return Duration.of(amount, ChronoUnit.DAYS);
        }
    }

    /**
     * getRssFeedItems.
     *
     * @should return correct value
     * @return a int.
     */
    public int getRssFeedItems() {
        return getLocalInt("rss.numberOfItems", 50);
    }

    /**
     * getRssTitle.
     *
     * @should return correct value
     * @return the configured RSS feed title
     */
    public String getRssTitle() {
        return getLocalString("rss.title", "viewer-rss");
    }

    /**
     * getRssDescription.
     *
     * @should return correct value
     * @return the configured RSS feed description
     */
    public String getRssDescription() {
        return getLocalString("rss.description", "latest imports");
    }

    /**
     * getRssCopyrightText.
     *
     * @should return correct value
     * @return the configured RSS feed copyright text
     */
    public String getRssCopyrightText() {
        return getLocalString("rss.copyright");
    }

    /**
     * getThumbnailsWidth.
     *
     * @should return correct value
     * @return a int.
     */
    public int getThumbnailsWidth() {
        return getLocalInt("viewer.thumbnailsWidth", 100);
    }

    /**
     * getThumbnailsHeight.
     *
     * @should return correct value
     * @return a int.
     */
    public int getThumbnailsHeight() {
        return getLocalInt("viewer.thumbnailsHeight", 120);
    }

    /**
     * getAnchorThumbnailMode.
     *
     * @should return correct value
     * @return the configured thumbnail display mode for anchor records
     */
    public String getAnchorThumbnailMode() {
        return getLocalString("viewer.anchorThumbnailMode", StringConstants.ANCHOR_THUMBNAIL_MODE_GENERIC);
    }

    /**
     * getDisplayBreadcrumbs.
     *
     * @should return correct value
     * @return true if breadcrumb navigation is displayed, false otherwise
     */
    public boolean getDisplayBreadcrumbs() {
        return this.getLocalBoolean("webGuiDisplay.displayBreadcrumbs", true);
    }

    /**
     * getDisplayMetadataPageLinkBlock.
     *
     * @should return correct value
     * @return true if the metadata page link block is displayed, false otherwise
     */
    public boolean getDisplayMetadataPageLinkBlock() {
        return this.getLocalBoolean("webGuiDisplay.displayMetadataPageLinkBlock", true);
    }

    /**
     * useTiles.
     *
     * @should return correct value
     * @return true if tiled image loading is used in the standard image view, false otherwise
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public boolean useTiles() throws ViewerConfigurationException {
        return useTiles(new ViewAttributes(PageType.viewImage));
    }

    /**
     * useTilesFullscreen.
     *
     * @should return correct value
     * @return true if tiled image loading is used in fullscreen view, false otherwise
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public boolean useTilesFullscreen() throws ViewerConfigurationException {
        return useTiles(new ViewAttributes(PageType.viewFullscreen));
    }

    /**
     * useTiles.
     *
     * @param viewAttributes view context attributes selecting the zoom config
     * @return true if tiled image loading is used in the standard image view, false otherwise
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public boolean useTiles(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        return getZoomImageViewConfig(viewAttributes).getBoolean("[@tileImage]", false);
    }

    /**
     * maxZoom for an image view
     *
     * @param viewAttributes view context attributes selecting the zoom config
     * @return the maximum zoom level, defaults to 5
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public int getMaxZoom(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        return getZoomImageViewConfig(viewAttributes).getInt("[@maxZoom]", 5);
    }

    /**
     * Whether the viewer pre-decodes the source image of the currently selected page into the ContentServer's source image cache while the HTML is
     * rendering, so the OpenSeadragon tile burst that follows finds the decoded master already cached. Only useful when the ContentServer's
     * {@code sourceImageCache useCache="true"} is set; otherwise the call is a no-op. Defaults to {@code true} since the cost (one async decode per
     * page view) is small compared to the typical 800 ms tile-burst stall on cold first-views.
     *
     * @return true if pre-warming the source image cache on page selection is enabled
     */
    public boolean isPrewarmSourceImageCache() {
        return getLocalBoolean("performance.prewarmSourceImageCache[@enabled]", true);
    }

    /**
     * Returns whether a navigator element should be shown in the OpenSeadragon viewer.
     *
     * @param viewAttributes view context attributes selecting the zoom config
     * @return true if navigator should be shown
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    public boolean showImageNavigator(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        return getZoomImageViewConfig(viewAttributes).getBoolean("navigator[@enabled]", false);
    }

    /**
     * Returns whether the thumbnail gallery should be shown in image view.
     *
     * @param viewAttributes view context attributes selecting the zoom config
     * @return true if thumbnail gallery should be visible
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    public boolean showImageThumbnailGallery(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        return getZoomImageViewConfig(viewAttributes).getBoolean("thumbnailGallery[@enabled]", false);
    }

    /**
     * getFooterHeight.
     *
     * @return a int.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should return configured value
     * @should return zero for edit content page type
     */
    public int getFooterHeight() throws ViewerConfigurationException {
        return getFooterHeight(new ViewAttributes(PageType.viewImage));
    }

    /**
     * getFullscreenFooterHeight.
     *
     * @return a int.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public int getFullscreenFooterHeight() throws ViewerConfigurationException {
        return getFooterHeight(new ViewAttributes(PageType.viewFullscreen));
    }

    /**
     * getFooterHeight.
     *
     * @param viewAttributes view context attributes selecting the zoom config
     * @return a int.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public int getFooterHeight(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        return getZoomImageViewConfig(viewAttributes).getInt("[@footerHeight]", 50);
    }

    /**
     * getImageViewZoomScales.
     *
     * @return a list of configured zoom scale values for the default image view
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should return configured scale values
     * @should return fullscreen scales for fullscreen page type
     */
    public List<String> getImageViewZoomScales() throws ViewerConfigurationException {
        return getImageViewZoomScales(new ViewAttributes(PageType.viewImage));
    }

    /**
     * getImageViewZoomScales.
     *
     * @param view page type name used to construct the ViewAttributes
     * @return a list of configured zoom scale values for the given view
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public List<String> getImageViewZoomScales(String view) throws ViewerConfigurationException {
        return getImageViewZoomScales(new ViewAttributes(PageType.valueOf(view)));
    }

    /**
     * getImageViewZoomScales.
     *
     * @param viewAttributes view context attributes selecting the zoom config
     * @return a list of configured zoom scale values for the given view context
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public List<String> getImageViewZoomScales(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        List<String> defaultList = new ArrayList<>();
        BaseHierarchicalConfiguration zoomImageViewConfig = getZoomImageViewConfig(viewAttributes);
        if (zoomImageViewConfig != null) {
            String[] scales = zoomImageViewConfig.getStringArray("scale");
            if (scales != null) {
                return Arrays.asList(scales);
            }
        }
        return defaultList;
    }

    /**
     * getTileSizes.
     *
     * @return the configured tile sizes for imageView as a hashmap linking each tile size to the list of resolutions to use with that size
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should return configured tile sizes and scale factors
     * @should return fullscreen tile sizes for fullscreen page type
     */
    public Map<Integer, List<Integer>> getTileSizes() throws ViewerConfigurationException {
        return getTileSizes(new ViewAttributes(PageType.viewImage));
    }

    /**
     * getTileSizes.
     *
     * @param viewAttributes view context attributes selecting the zoom config
     * @return a map of tile sizes (resolution) to lists of scale factors for the given view context
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public Map<Integer, List<Integer>> getTileSizes(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        Map<Integer, List<Integer>> map = new HashMap<>();
        List<HierarchicalConfiguration<ImmutableNode>> sizes = getZoomImageViewConfig(viewAttributes).configurationsAt("tileSize");
        if (sizes != null && !sizes.isEmpty()) {
            for (HierarchicalConfiguration<ImmutableNode> sizeConfig : sizes) {
                int size = sizeConfig.getInt("size", 0);
                String[] resolutionString = sizeConfig.getStringArray("scaleFactors");
                List<Integer> resolutions = new ArrayList<>(resolutionString.length);
                for (String res : resolutionString) {
                    try {
                        int resolution = Integer.parseInt(res);
                        resolutions.add(resolution);
                    } catch (NullPointerException | NumberFormatException e) {
                        logger.warn("Cannot parse {} as an integer", res);
                    }
                }
                map.put(size, resolutions);
            }
        }
        if (map.isEmpty()) {
            map.put(512, Arrays.asList(1, 32));
        }
        return map;
    }

    /**
     * getZoomImageViewConfig.
     *
     * @param viewAttributes view context attributes selecting the matching zoom config block
     * @return the zoom image view configuration block matching the given view context
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public BaseHierarchicalConfiguration getZoomImageViewConfig(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        List<HierarchicalConfiguration<ImmutableNode>> configs = new ArrayList<>();
        configs.addAll(getLocalConfigurationsAt("viewer.zoomImageView"));
        configs.addAll(getConfig().configurationsAt("viewer.zoomImageView"));

        for (HierarchicalConfiguration<ImmutableNode> subConfig : configs) {

            if (!subConfig.configurationsAt("condition").isEmpty()) {
                HierarchicalConfiguration<ImmutableNode> condition = subConfig.configurationAt("condition");
                if (viewAttributes.matchesConfiguration(condition)) {
                    return (BaseHierarchicalConfiguration) subConfig;
                }
            } else if (!subConfig.configurationsAt("useFor").isEmpty()) { //fallback for old setup
                HierarchicalConfiguration<ImmutableNode> condition = subConfig.configurationAt("useFor");
                if (viewAttributes.matchesConfiguration(condition)) {
                    return (BaseHierarchicalConfiguration) subConfig;
                }
            } else {
                return (BaseHierarchicalConfiguration) subConfig;
            }

        }

        throw new ViewerConfigurationException("Viewer config must define at least a generic <zoomImageView>");
    }

    /**
     * getBreadcrumbsClipping.
     *
     * @should return correct value
     * @return a int.
     */
    public int getBreadcrumbsClipping() {
        return getLocalInt("webGuiDisplay.breadcrumbsClipping", 50);
    }

    /**
     * getDisplayStructType.
     *
     * @should return correct value
     * @return true if the structure type should be displayed in search hit metadata, false otherwise
     */
    public boolean getDisplayStructType() {
        return this.getLocalBoolean("search.metadata.displayStructType", true);
    }

    /**
     * getSearchHitMetadataValueNumber.
     *
     * @should return correct value
     * @return a int.
     */
    public int getSearchHitMetadataValueNumber() {
        return getLocalInt("search.metadata.valueNumber", 1);
    }

    /**
     * getSearchHitMetadataValueLength.
     *
     * @should return correct value
     * @return a int.
     */
    public int getSearchHitMetadataValueLength() {
        return getLocalInt("search.metadata.valueLength", 0);
    }

    /**
     *
     * @return true if enabled or not configured; false otherwise
     * @should return correct value
     */
    public boolean isWatermarkTextConfigurationEnabled() {
        return getLocalBoolean("viewer.watermarkTextConfiguration[@enabled]", true);
    }

    /**
     * Returns the preference order of data to be used as an image footer text.
     *
     * @should return all configured elements in the correct order
     * @return a list of data source names defining the preference order for image footer text
     */
    public List<String> getWatermarkTextConfiguration() {
        return getLocalList("viewer.watermarkTextConfiguration.text");
    }

    /**
     * getWatermarkFormat.
     *
     * @return the configured image format for watermarked images (e.g. "jpg")
     */
    public String getWatermarkFormat() {
        return getLocalString("viewer.watermarkFormat", "jpg");
    }

    /**
     * getStopwordsFilePath.
     *
     * @should return correct value
     * @return the configured path to the stopwords file
     */
    public String getStopwordsFilePath() {
        return getLocalString("stopwordsFile");
    }

    /**
     * Returns the locally configured page type name for URLs (e.g. "bild" instead of default "image").
     *
     * @param type page type whose configured URL name is returned
     * @should return the correct value for the given type
     * @should return null for non configured type
     * @should return null if type is null
     * @return the locally configured URL name for the given page type, or null if not configured
     */
    public String getPageType(PageType type) {
        if (type == null) {
            return null;
        }
        return getLocalString("viewer.pageTypes." + type.name());
    }

    /**
     * getRecordTargetPageType.
     *
     * @param publicationType publication type name to look up
     * @should return correct value
     * @should return null if docstruct not found
     * @return the configured target page type name for the given publication type, or null if not configured
     */
    public String getRecordTargetPageType(String publicationType) {
        return getLocalString("viewer.recordTargetPageTypes." + publicationType);
    }

    /**
     * Returns the configured exit view for the given page type.
     *
     * @param type page type whose exit view is returned
     * @return the configured exit view, or null if not configured
     * @should return null if type is null
     */
    public String getPageTypeExitView(PageType type) {
        if (type == null) {
            return null;
        }
        return getLocalString("viewer.pageTypes." + type.name() + "[@exit]");
    }

    /**
     * Returns the condition under which the fullscreen view renders the immersive layout instead of the classic one.
     *
     * <p>Accepted values are {@code all} (every record), {@code alto} (only records whose ALTO carries layout tags) and {@code off} (never).
     *
     * @return the configured condition token; "off" if not configured
     * @should return correct value
     * @should return off if not configured
     */
    public String getUseImmersiveViewForFullscreenCondition() {
        return getLocalString("viewer.pageTypes." + PageType.viewFullscreen.name() + "[@useImmersive]", "off");
    }

    /**
     * getFulltextPercentageWarningThreshold.
     *
     * @should return correct value
     * @return a int.
     */
    public int getFulltextPercentageWarningThreshold() {
        return getLocalInt("viewer.fulltextPercentageWarningThreshold", 30);
    }

    /**
     *
     * @return the configured fallback default language code, e.g. "en"
     * @should return correct value
     */
    public String getFallbackDefaultLanguage() {
        return getLocalString("viewer.fallbackDefaultLanguage", "en");
    }

    /**
     * getFeedbackEmailAddresses.
     *
     * @should return correct values
     * @return the list of configured feedback email recipients
     */
    public List<EmailRecipient> getFeedbackEmailRecipients() {
        List<EmailRecipient> ret = new ArrayList<>();
        List<HierarchicalConfiguration<ImmutableNode>> licenseNodes = getLocalConfigurationsAt("user.feedbackEmailAddressList.address");
        int counter = 0;
        for (HierarchicalConfiguration<ImmutableNode> node : licenseNodes) {
            String address = node.getString(".", "");
            if (StringUtils.isNotBlank(address)) {
                String id = node.getString("[@id]", "genId_" + (++counter));
                String label = node.getString(XML_PATH_ATTRIBUTE_LABEL, address);
                boolean defaultRecipient = node.getBoolean(XML_PATH_ATTRIBUTE_DEFAULT, false);
                ret.add(new EmailRecipient(id, label, address, defaultRecipient));
            }
        }

        return ret;
    }

    /**
     *
     * @return the email address of the default feedback recipient, or a placeholder string if none is configured
     */
    public String getDefaultFeedbackEmailAddress() {
        for (EmailRecipient recipient : getFeedbackEmailRecipients()) {
            if (recipient.isDefaultRecipient()) {
                return recipient.getEmailAddress();
            }
        }

        return "<NOT CONFIGURED>";
    }

    /**
     * isBookmarksEnabled.
     *
     * @should return correct value
     * @return true if the bookmarks feature is enabled, false otherwise
     */
    public boolean isBookmarksEnabled() {
        return getLocalBoolean("bookmarks[@enabled]", true);
    }

    /**
     * getPageLoaderThreshold.
     *
     * @should return correct value
     * @return a int.
     */
    public int getPageLoaderThreshold() {
        return getLocalInt("performance.pageLoaderThreshold", 1000);
    }

    /**
     * Returns the TTL (in minutes) for cached data repository name lookups.
     *
     * @return TTL in minutes; default is 10
     * @should return correct value
     */
    public int getDataRepositoryCacheTTL() {
        return getLocalInt("performance.dataRepositoryCacheTTL", 10);
    }

    /**
     * Returns whether the application sets HTTP cache headers at all.
     *
     * @return true if the application manages cache headers; false to leave every response untouched
     * @should return correct value
     * @should return the configured value when the attribute is set
     * @should ignore the removed preventProxyCaching key
     */
    public boolean isCachingEnabled() {
        return getLocalBoolean("performance.caching[@enabled]", true);
    }

    /**
     * Returns the freshness lifetime in seconds for static resources below the asset whitelist.
     *
     * @return max-age value in seconds
     * @should return correct value
     * @should return default value when the caching block has no entry
     */
    public int getStaticResourceCacheMaxAge() {
        return getLocalInt("performance.caching.static[@maxAge]", 300);
    }

    /**
     * Returns the cache policy for dynamic pages.
     *
     * <p>
     * Accepted values are {@code no-cache} (emit {@code private, no-cache}), {@code no-store} and {@code off} (emit no header at all). Account-bound
     * paths are always {@code no-store}, regardless of this setting.
     *
     * @return configured policy token
     * @should return correct value
     * @should return default value when the caching block has no entry
     */
    public String getDynamicCachePolicy() {
        return getLocalString("performance.caching.dynamic[@policy]", "no-cache");
    }

    /**
     * Returns the freshness lifetime in seconds for IIIF image responses.
     *
     * @return max-age value in seconds; 0 means revalidate on every use
     * @should return correct value
     * @should return default value when the caching block has no entry
     */
    public int getApiImageCacheMaxAge() {
        return getLocalInt("performance.caching.api.image[@maxAge]", 300);
    }

    /**
     * getDatabaseConnectionAttempts.
     *
     * @should return correct value
     * @return a int.
     */
    public int getDatabaseConnectionAttempts() {
        return getLocalInt("performance.databaseConnectionAttempts", 5);
    }

    /**
     * getMaxAggregateAltoSize.
     *
     * Aggregate-text REST endpoints (e.g. /api/v1/records/{pi}/alto) build a single concatenated response in memory. For very large works (e.g.
     * multi-thousand-page newspapers) this can OOM the JVM; clients should use the streaming /alto.zip endpoint instead. This config exposes a hard
     * byte cap on the aggregate file size (sum of Files.size() over all page-level ALTO files) above which the REST layer rejects the request with
     * HTTP 400.
     *
     * @return configured limit in bytes; default 50 MB
     * @should return correct value
     */
    public int getMaxAggregateAltoSize() {
        return getLocalInt("performance.maxAggregateAltoSize", 50_000_000);
    }

    /**
     * getMaxAggregateFulltextSize.
     *
     * Same as {@link #getMaxAggregateAltoSize()} but for the plain-text aggregate endpoint (/api/v1/records/{pi}/plaintext). Default 50 MB.
     *
     * @return configured limit in bytes; default 50 MB
     * @should return correct value
     */
    public int getMaxAggregateFulltextSize() {
        return getLocalInt("performance.maxAggregateFulltextSize", 50_000_000);
    }

    /**
     * @return true if review mode is enabled for comments, false otherwise
     */
    public boolean reviewEnabledForComments() {
        return getLocalBoolean("comments.review[@enabled]", false);
    }

    /**
     * getViewerHome.
     *
     * @should return correct value
     * @return the configured viewer home directory path
     */
    public String getViewerHome() {
        return getLocalString("viewerHome");
    }

    /**
     *
     * @return the configured path to the data repositories home directory
     * @should return correct value
     */
    String getDataRepositoriesHome() {
        return getLocalString("dataRepositoriesHome", "");
    }

    /**
     * getWatermarkIdField.
     *
     * @should return correct value
     * @return a list of Solr field names used to select the watermark image for a record
     */
    public List<String> getWatermarkIdField() {
        return getLocalList("viewer.watermarkIdField", Collections.singletonList(SolrConstants.DC));

    }

    /**
     *
     * @return true if docstruct navigation is enabled, false otherwise
     * @should return correct value
     */
    public boolean isDocstructNavigationEnabled() {
        return getLocalBoolean("viewer.docstructNavigation[@enabled]", false);
    }

    /**
     *
     * @param template template name to look up
     * @param fallbackToDefaultTemplate if true, fall back to the default template when not found
     * @return the list of configured docstruct type names for the given template
     * @should return all configured values
     */
    public List<String> getDocstructNavigationTypes(String template, boolean fallbackToDefaultTemplate) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("viewer.docstructNavigation.template");
        if (templateList == null) {
            return new ArrayList<>();
        }
        HierarchicalConfiguration<ImmutableNode> usingTemplate = selectTemplate(templateList, template, fallbackToDefaultTemplate);
        if (usingTemplate == null) {
            return new ArrayList<>();
        }

        String[] ret = usingTemplate.getStringArray("docstruct");
        if (ret == null) {
            logger.warn("Template '{}' contains no docstruct elements.", usingTemplate.getRootElementName());
            return new ArrayList<>();
        }

        return Arrays.asList(ret);
    }

    /**
     * getSubthemeMainTheme.
     *
     * @should return correct value
     * @return the configured main theme name used as the base theme for subthemes
     */
    public String getSubthemeMainTheme() {
        String theme = getLocalString("viewer.theme[@mainTheme]");
        if (StringUtils.isEmpty(theme)) {
            logger.error("Theme name could not be read - {} may not be well-formed.", CONFIG_FILE_NAME);
        }
        return getLocalString("viewer.theme[@mainTheme]");
    }

    /**
     * getSubthemeDiscriminatorField.
     *
     * @should return correct value
     * @return the configured Solr field name used to discriminate between subthemes
     */
    public String getSubthemeDiscriminatorField() {
        return getLocalString("viewer.theme[@discriminatorField]", "");
    }

    /**
     * getTagCloudSampleSize.
     *
     * @should return correct value for existing fields
     * @should return INT_MAX for other fields
     * @param fieldName Solr field name to look up the sample size for
     * @return a int.
     */
    public int getTagCloudSampleSize(String fieldName) {
        return getLocalInt("tagclouds.sampleSizes." + fieldName, Integer.MAX_VALUE);
    }

    /**
     * getTocVolumeSortFieldsForTemplate.
     *
     * @param template template name to look up
     * @return a list of sort field name/order pairs configured for TOC volume sorting for the given template
     * @should return correct template configuration
     * @should return default template configuration if template not found
     * @should return default template configuration if template is null
     */
    public List<StringPair> getTocVolumeSortFieldsForTemplate(String template) {
        HierarchicalConfiguration<ImmutableNode> usingTemplate = null;
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("toc.volumeSortFields.template");
        if (templateList == null) {
            return new ArrayList<>();
        }
        HierarchicalConfiguration<ImmutableNode> defaultTemplate = null;
        for (HierarchicalConfiguration<ImmutableNode> subElement : templateList) {
            String templateName = subElement.getString(XML_PATH_ATTRIBUTE_NAME);
            if (templateName != null) {
                if (templateName.equals(template)) {
                    usingTemplate = subElement;
                    break;
                } else if (StringConstants.DEFAULT_NAME.equals(templateName)) {
                    defaultTemplate = subElement;
                }
            }
        }

        // If the requested template does not exist in the config, use _DEFAULT
        if (usingTemplate == null) {
            usingTemplate = defaultTemplate;
        }
        if (usingTemplate == null) {
            return new ArrayList<>();
        }

        List<HierarchicalConfiguration<ImmutableNode>> fields = usingTemplate.configurationsAt("field");
        if (fields == null) {
            return new ArrayList<>();
        }

        List<StringPair> ret = new ArrayList<>(fields.size());
        for (HierarchicalConfiguration<ImmutableNode> sub : fields) {
            String field = sub.getString(".");
            String order = sub.getString("[@order]");
            ret.add(new StringPair(field, "desc".equals(order) ? "desc" : "asc"));
        }

        return ret;
    }

    /**
     * Returns the grouping Solr field for the given anchor TOC sort configuration.
     *
     * @should return correct value
     * @param template template name to look up
     * @return the configured grouping Solr field for the given anchor TOC sort configuration
     */
    public String getTocVolumeGroupFieldForTemplate(String template) {
        HierarchicalConfiguration<ImmutableNode> usingTemplate = null;
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt("toc.volumeSortFields.template");
        if (templateList == null) {
            return null;
        }
        HierarchicalConfiguration<ImmutableNode> defaultTemplate = null;
        for (HierarchicalConfiguration<ImmutableNode> subElement : templateList) {
            String templateName = subElement.getString(XML_PATH_ATTRIBUTE_NAME);
            if (templateName != null) {
                if (templateName.equals(template)) {
                    usingTemplate = subElement;
                    break;
                } else if (StringConstants.DEFAULT_NAME.equals(templateName)) {
                    defaultTemplate = subElement;
                }
            }
        }

        // If the requested template does not exist in the config, use _DEFAULT
        if (usingTemplate == null) {
            usingTemplate = defaultTemplate;
        }
        if (usingTemplate == null) {
            return null;
        }
        String groupBy = usingTemplate.getString("[@groupBy]");
        if (StringUtils.isNotEmpty(groupBy)) {
            return groupBy;
        }

        return null;
    }

    /**
     * getDisplayTitleBreadcrumbs.
     *
     * @should return correct value
     * @return true if title breadcrumbs should be displayed, false otherwise
     */
    public boolean getDisplayTitleBreadcrumbs() {
        return getLocalBoolean("webGuiDisplay.displayTitleBreadcrumbs", false);
    }

    /**
     * isDisplayTitlePURL.
     *
     * @should return correct value
     * @return true if the persistent URL should be displayed in the title bar, false otherwise
     */
    public boolean isDisplayTitlePURL() {
        return this.getLocalBoolean("webGuiDisplay.displayTitlePURL", true);
    }

    /**
     * getTitleBreadcrumbsMaxTitleLength.
     *
     * @should return correct value
     * @return a int.
     */
    public int getTitleBreadcrumbsMaxTitleLength() {
        return this.getLocalInt("webGuiDisplay.displayTitleBreadcrumbs[@maxTitleLength]", 25);
    }

    /**
     * getIncludeAnchorInTitleBreadcrumbs.
     *
     * @should return correct value
     * @return true if the anchor record should be included in title breadcrumbs, false otherwise
     */
    public boolean getIncludeAnchorInTitleBreadcrumbs() {
        return this.getLocalBoolean("webGuiDisplay.displayTitleBreadcrumbs[@includeAnchor]", false);
    }

    /**
     * isDisplaySearchRssLinks.
     *
     * @should return correct value
     * @return true if RSS links should be displayed in search results, false otherwise
     */
    public boolean isDisplaySearchRssLinks() {
        return getLocalBoolean("rss.displaySearchRssLinks", true);
    }

    /**
     * getStartYearForTimeline.
     *
     * @should return correct value
     * @return the configured start year for the timeline view
     */
    public String getStartYearForTimeline() {
        return this.getLocalString("search.timeline.startyear", "1750");
    }

    /**
     * getEndYearForTimeline.
     *
     * @should return correct value
     * @return the configured end year for the timeline view
     */
    public String getEndYearForTimeline() {
        return this.getLocalString("search.timeline.endyear", "2014");
    }

    /**
     * getTimelineHits.
     *
     * @should return correct value
     * @return the configured maximum number of timeline hits to display
     */
    public String getTimelineHits() {
        return this.getLocalString("search.timeline.hits", "108");
    }

    /**
     * isPiwikTrackingEnabled.
     *
     * @should return correct value
     * @return true if Piwik/Matomo tracking is enabled, false otherwise
     */
    public boolean isPiwikTrackingEnabled() {
        return getLocalBoolean("piwik[@enabled]", false);
    }

    /**
     * getPiwikBaseURL.
     *
     * @should return correct value
     * @return the configured Piwik/Matomo tracking base URL
     */
    public String getPiwikBaseURL() {
        return this.getLocalString("piwik.baseURL", "");
    }

    /**
     * getPiwikSiteID.
     *
     * @should return correct value
     * @return the configured Piwik/Matomo site ID
     */
    public String getPiwikSiteID() {
        return this.getLocalString("piwik.siteID", "1");
    }

    /**
     * isSearchSavingEnabled.
     *
     * @should return correct value
     * @return true if saving searches is enabled, false otherwise
     */
    public boolean isSearchSavingEnabled() {
        return getLocalBoolean("search.searchSaving[@enabled]", true);
    }

    /**
     * getRecordGroupIdentifierFields.
     *
     * @should return all configured values
     * @return a {@link java.util.List} object.
     * @deprecated Group identifier fields are now detected implicitly via the {@code GROUPID_} prefix. This config is no longer needed.
     */
    @Deprecated(since = "26.04")
    public List<String> getRecordGroupIdentifierFields() {
        return getLocalList("toc.recordGroupIdentifierFields.field");
    }

    /**
     * getAncestorIdentifierFields.
     *
     * @should return all configured values
     * @return a list of configured Solr field names used to identify ancestor records
     */
    public List<String> getAncestorIdentifierFields() {
        return getLocalList("toc.ancestorIdentifierFields.field");
    }

    /**
     * getCalendarDocStructTypes.
     *
     * <p>
     * List of DOCSTRCT names for which the calendar TOC view applies. When the top struct of an anchor/group record matches one of these types and
     * multiple calendar years are indexed, the calendar view replaces the issue-list TOC and the (potentially heavy) issue list is skipped. Records
     * whose docstruct is not in this list always get the regular TOC build, even when they have multi-year date metadata. An empty list preserves
     * legacy behavior — defer for any anchor or group with more than one indexed calendar year.
     *
     * @should return all configured values
     * @return a list of configured docstruct names that use the calendar TOC view
     */
    public List<String> getCalendarDocStructTypes() {
        return getLocalList("toc.calendarDocStructTypes.docstruct");
    }

    /**
     * isTocListSiblingRecords.
     *
     * @return true if sibling records should be listed in the table of contents, false otherwise
     * @should return correctValue
     */
    public boolean isTocListSiblingRecords() {
        return getLocalBoolean("toc.ancestorIdentifierFields[@listSiblingRecords]", false);
    }

    /**
     * getAncestorIdentifierFieldFilterQuery(String).
     *
     * @param field ancestor identifier field name
     * @return Configured filter query for the given field; empty string is none found
     * @should return empty string if field config not found
     * @should return correctValue
     */
    public String getAncestorIdentifierFieldFilterQuery(String field) {
        List<HierarchicalConfiguration<ImmutableNode>> fieldList = getLocalConfigurationsAt("toc.ancestorIdentifierFields.field");
        if (fieldList == null) {
            return "";
        }

        for (HierarchicalConfiguration<ImmutableNode> subElement : fieldList) {
            if (subElement.getString(".").equals(field)) {
                return subElement.getString("[@filterQuery]", "");
            }
        }

        return "";
    }

    /**
     * getSearchFilters.
     *
     * @should return all configured elements
     * @return a list of configured search filter definitions
     */
    public List<SearchFilter> getSearchFilters() {
        List<HierarchicalConfiguration<ImmutableNode>> elements = getLocalConfigurationsAt("search.filters.filter");
        if (elements == null) {
            return new ArrayList<>();
        }

        List<SearchFilter> ret = new ArrayList<>(elements.size());
        for (HierarchicalConfiguration<ImmutableNode> sub : elements) {
            String filterString = sub.getString(".");
            if (filterString.startsWith("filter_")) {
                ret.add(new SearchFilter(filterString, filterString.substring(7), sub.getBoolean(XML_PATH_ATTRIBUTE_DEFAULT, false)));
            } else {
                logger.error("Invalid search filter definition: {}", filterString);
            }
        }

        return ret;
    }

    /**
     *
     * @return the configured default search filter, or the global "all" filter if none is marked as default
     */
    public SearchFilter getDefaultSearchFilter() {
        for (SearchFilter filter : getSearchFilters()) {
            if (filter.isDefaultFilter()) {
                return filter;
            }
        }

        return SearchHelper.SEARCH_FILTER_ALL;
    }

    /**
     * Name of the {@code <facets><template>} block whose fields are exposed as quick filters on the simple search field.
     *
     * @return the configured template name; {@code _DEFAULT} if not set
     */
    public String getQuickFilterTemplateName() {
        return getLocalString("search.quickFilters[@template]", StringConstants.DEFAULT_NAME);
    }

    /**
     * Builds the quick filter fields from the facet template named by {@link #getQuickFilterTemplateName()}. Range facet fields become date-range
     * widgets; regular (untyped) facet fields become dropdowns. Hierarchical, geo and boolean facet fields are not supported as quick filters and are
     * skipped.
     *
     * @return ordered list of quick filter fields
     */
    public List<QuickFilterField> getQuickFilterFields() {
        List<QuickFilterField> result = new ArrayList<>();
        String templateName = getQuickFilterTemplateName();
        for (String solrField : getFacetFieldsForTemplate(templateName)) {
            String type = getPropertyForFacetField(templateName, solrField, XML_PATH_ATTRIBUTE_TYPE, "");
            QuickFilterField.Type qfType;
            if ("range".equalsIgnoreCase(type)) {
                qfType = QuickFilterField.Type.DATE_RANGE;
            } else if (StringUtils.isEmpty(type)) {
                qfType = QuickFilterField.Type.FACET_DROPDOWN;
            } else {
                logger.warn("Quick filter template '{}' field '{}' has unsupported facet type '{}'; skipping.", templateName, solrField, type);
                continue;
            }
            // label == Solr field name: the search field translates it via msg[field.label], like the sidebar facet widget
            result.add(new QuickFilterField(qfType, solrField, solrField));
        }
        return result;
    }

    /**
     * getWebApiFields.
     *
     * @param template template name to look up
     * @return {@link JsonMetadataConfiguration}
     * @should return all configured elements
     */
    public JsonMetadataConfiguration getWebApiFields(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templates = getLocalConfigurationsAt("webapi.json.template");
        if (templates == null) {
            return null;
        }

        for (HierarchicalConfiguration<ImmutableNode> subElement : templates) {
            if (subElement.getString(XML_PATH_ATTRIBUTE_NAME).equals(template)) {
                String query = subElement.getString("[@query]");
                List<HierarchicalConfiguration<ImmutableNode>> fieldsNodes = subElement.configurationsAt("field");
                List<Map<String, String>> fields = new ArrayList<>(fieldsNodes.size());
                for (HierarchicalConfiguration<ImmutableNode> fieldNode : fieldsNodes) {
                    Map<String, String> fieldConfig = new HashMap<>();
                    fieldConfig.put("jsonField", fieldNode.getString("[@jsonField]", null));
                    fieldConfig.put("solrField", fieldNode.getString("[@solrField]", null));
                    fieldConfig.put("multivalue", fieldNode.getString("[@multivalue]", null));
                    fieldConfig.put("constantValue", fieldNode.getString("[@constantValue]", null));
                    fields.add(fieldConfig);
                }
                return new JsonMetadataConfiguration(template, query, fields);
            }
        }

        return null;
    }

    /**
     * getDbPersistenceUnit.
     *
     * @should return correct value
     * @return the configured JPA persistence unit name, or null if not configured
     */
    public String getDbPersistenceUnit() {
        return getLocalString("dbPersistenceUnit", null);
    }

    /**
     * A folder for temporary storage of media files. Used by DC record creation to store uploaded files
     *
     * @return "temp_media" unless otherwise configured in "tempMediaFolder"
     */
    public String getTempMediaFolder() {
        return getLocalString("tempMediaFolder", "temp_media");
    }

    public String getUserAvatarFolder() {
        return getLocalString("userAvatarFolder", "users/avatar");
    }

    /**
     * getCmsMediaDisplayWidth.
     *
     * @return a int.
     * @should return configured value
     */
    public int getCmsMediaDisplayWidth() {
        return getLocalInt("cms.mediaDisplayWidth", 0);
    }

    /**
     * getCmsMediaDisplayHeight. If not configured, return 100.000. In this case the actual image size always depends on the requested width
     *
     * @return a int.
     * @should return configured value
     */
    public int getCmsMediaDisplayHeight() {
        return getLocalInt("cms.mediaDisplayHeight", 100000);
    }

    /**
     * isTranskribusEnabled.
     *
     * @should return correct value
     * @return true if Transkribus integration is enabled, false otherwise
     */
    public boolean isTranskribusEnabled() {
        return getLocalBoolean("transkribus[@enabled]", false);
    }

    /**
     * getTranskribusUserName.
     *
     * @should return correct value
     * @return the configured Transkribus login username
     */
    public String getTranskribusUserName() {
        return getLocalString("transkribus.userName");
    }

    /**
     * getTranskribusPassword.
     *
     * @should return correct value
     * @return the configured Transkribus login password
     */
    public String getTranskribusPassword() {
        return getLocalString("transkribus.password");
    }

    /**
     * getTranskribusDefaultCollection.
     *
     * @should return correct value
     * @return the configured default Transkribus collection name
     */
    public String getTranskribusDefaultCollection() {
        return getLocalString("transkribus.defaultCollection");
    }

    /**
     * getTranskribusRestApiUrl.
     *
     * @should return correct value
     * @return the configured Transkribus REST API base URL
     */
    public String getTranskribusRestApiUrl() {
        return getLocalString("transkribus.restApiUrl", TranskribusUtils.TRANSRIBUS_REST_URL);
    }

    /**
     * getTranskribusAllowedDocumentTypes.
     *
     * @should return all configured elements
     * @return a list of configured document type names (docstructs) allowed for Transkribus integration
     */
    public List<String> getTranskribusAllowedDocumentTypes() {
        return getLocalList("transkribus.allowedDocumentTypes.docstruct");
    }

    /**
     * getTocIndentation.
     *
     * @should return correct value
     * @return a int.
     */
    public int getTocIndentation() {
        return getLocalInt("toc.tocIndentation", 20);
    }

    /**
     * isPageBrowseEnabled.
     *
     * @return true if page-by-page browsing is enabled, false otherwise
     * @should return correct value
     */
    public boolean isPageBrowseEnabled() {
        return getLocalBoolean("viewer.pageBrowse[@enabled]", false);
    }

    /**
     * getPageBrowseSteps.
     *
     * @return a list of configured page step sizes for page-by-page browsing navigation
     */
    public List<Integer> getPageBrowseSteps() {
        List<String> defaultList = Collections.singletonList("1");
        List<String> stringList = getLocalList("viewer.pageBrowse.pageBrowseStep", defaultList);
        List<Integer> intList = new ArrayList<>();
        for (String s : stringList) {
            try {
                intList.add(Integer.valueOf(s));
            } catch (NullPointerException | NumberFormatException e) {
                logger.error("Illegal config at 'viewer.pageBrowse.pageBrowseStep': {}", s);
            }
        }
        return intList;
    }

    /**
     *
     * @return the configured minimum number of pages required to display the page select dropdown
     * @should return correct value
     */
    public int getPageSelectDropdownDisplayMinPages() {
        return getLocalInt("viewer.pageSelectDropdownDisplayMinPages", 3);
    }

    /**
     * getWorkflowRestUrl.
     *
     * @return The url to the Goobi workflow REST API as configured in the config_viewer. The url always ends with "/"
     * @should return correct value
     */
    public String getWorkflowRestUrl() {
        String urlString = getLocalString("urls.workflow", "localhost:8080/goobi/api/");
        if (!urlString.endsWith("/")) {
            urlString += "/";
        }

        return urlString;
    }

    /**
     * getReCaptchaSiteKey.
     *
     * @should return correct value
     * @return the configured reCAPTCHA site key for the frontend widget
     */
    public String getReCaptchaSiteKey() {
        return getLocalString("reCaptcha.provider[@siteKey]");
    }

    /**
     * isUseReCaptcha.
     *
     * @should return correct value
     * @return true if reCAPTCHA verification is enabled, false otherwise
     */
    public boolean isUseReCaptcha() {
        return getLocalBoolean("reCaptcha[@enabled]", true);
    }

    /**
     * Returns all export format definitions configured under {@code <export><format>} in {@code config_viewer.xml}. Both XSLT-based formats (with an
     * {@code xslt} attribute) and Java field-mapped formats (with {@code <field>} children, e.g. excel/csv) are returned.
     *
     * @return list of configured export formats (may be empty, never null)
     * @should return all configured formats
     * @should read field columns for java based formats
     */
    public List<ExportFormat> getSearchExportFormats() {
        List<HierarchicalConfiguration<ImmutableNode>> nodes = getLocalConfigurationsAt("search.export.format");
        List<ExportFormat> ret = new ArrayList<>(nodes.size());
        for (HierarchicalConfiguration<ImmutableNode> node : nodes) {
            String name = node.getString(XML_PATH_ATTRIBUTE_NAME, "");
            if (StringUtils.isNotBlank(name)) {
                boolean enabled = node.getBoolean("[@enabled]", false);
                String xslt = node.getString("[@xslt]", "");
                String contentType = node.getString("[@contentType]", "");
                String fileExtension = node.getString("[@fileExtension]", "");
                ret.add(new ExportFormat(name, enabled, xslt, contentType, fileExtension, parseExportFields(node)));
            }
        }
        return ret;
    }

    /**
     * Reads the {@code <field>} child elements of a single {@code <format>} node into a list of {@link ExportFieldConfiguration}s.
     *
     * @param node the {@code <format>} configuration node
     * @return the configured field columns (may be empty, never null)
     */
    private static List<ExportFieldConfiguration> parseExportFields(HierarchicalConfiguration<ImmutableNode> node) {
        List<HierarchicalConfiguration<ImmutableNode>> fieldNodes = node.configurationsAt("field");
        List<ExportFieldConfiguration> ret = new ArrayList<>(fieldNodes.size());
        for (HierarchicalConfiguration<ImmutableNode> fieldNode : fieldNodes) {
            String field = fieldNode.getString(".", "");
            if (StringUtils.isNotBlank(field)) {
                String label = fieldNode.getString(XML_PATH_ATTRIBUTE_LABEL);
                ret.add(new ExportFieldConfiguration(field).setLabel(label));
            }
        }
        return ret;
    }

    /**
     * Returns the enabled XSLT-based export format with the given name, or {@link Optional#empty()} if no such format is configured or it is
     * disabled.
     *
     * @param name the format name (e.g. "bibtex", "endnote", "ris")
     * @return an Optional containing the matching enabled format, or empty
     */
    public Optional<ExportFormat> getSearchExportFormat(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return getSearchExportFormats().stream()
                .filter(f -> name.equals(f.getName()) && f.isEnabled())
                .findFirst();
    }

    /**
     * Whether the per-collection BagIt archive generation feature is enabled at all.
     *
     * @should return correct value
     * @return true if {@code <collectionArchives enabled="true">}, false otherwise (also the default)
     */
    public boolean isCollectionArchivesEnabled() {
        return getLocalBoolean("collectionArchives[@enabled]", false);
    }

    /**
     * Name of the folder (below {@code viewerHome}) in which generated per-collection BagIt archives are stored.
     *
     * @should return correct value
     * @return the configured storage folder name; defaults to {@code collection_archives}
     */
    public String getCollectionArchivesFolder() {
        return getLocalString("collectionArchives.storageFolder", "collection_archives");
    }

    /**
     * Whether archives are also generated for sub-collections. When false (the default) only top-level collections get an archive.
     *
     * @should return correct value
     * @return true if sub-collection archives should be generated
     */
    public boolean isCollectionArchivesIncludeSubcollections() {
        return getLocalBoolean("collectionArchives.includeSubcollections", false);
    }

    /**
     * Returns the collection Solr fields for which a {@code <collectionArchives><default field="…">} block is configured.
     *
     * @return list of configured archive collection fields; falls back to {@link #getConfiguredCollectionFields()} when none are configured
     */
    public List<String> getConfiguredArchiveCollectionFields() {
        List<String> list = getLocalList("collectionArchives.default[@field]");
        if (list == null || list.isEmpty()) {
            return getConfiguredCollectionFields();
        }
        return list;
    }

    /**
     * Returns the effective set of enabled archive content types for a single collection, resolving the {@code <default>} block for the given field
     * and merging the matching {@code <collection name="…" field="…">} sparse override on top of it.
     *
     * @param field the collection Solr field (e.g. {@code DC}); may not be null
     * @param collectionName the collection name; when null or with no matching override, the pure default is returned
     * @return the resolved configuration; never null (an empty enabled-type set means "no archive for this collection")
     * @should return default configuration when no override exists
     * @should merge override onto default
     */
    public CollectionArchiveConfig getCollectionArchiveConfig(String field, String collectionName) {
        HierarchicalConfiguration<ImmutableNode> defaultNode = getArchiveConfigurationNode("collectionArchives.default", field, null);
        EnumSet<ArchiveContentType> enabled = EnumSet.noneOf(ArchiveContentType.class);
        if (defaultNode != null) {
            for (ArchiveContentType type : ArchiveContentType.values()) {
                if (defaultNode.getBoolean(type.getConfigKey(), false)) {
                    enabled.add(type);
                }
            }
        }
        if (collectionName == null) {
            return new CollectionArchiveConfig(field, null, enabled);
        }
        // Sparse override: a per-collection block only changes the toggles it actually contains. A present toggle set to false disables a
        // default-enabled type; an omitted toggle is inherited from the default.
        HierarchicalConfiguration<ImmutableNode> overrideNode =
                getArchiveConfigurationNode("collectionArchives.collection", field, collectionName);
        if (overrideNode != null) {
            for (ArchiveContentType type : ArchiveContentType.values()) {
                if (overrideNode.containsKey(type.getConfigKey())) {
                    if (overrideNode.getBoolean(type.getConfigKey(), false)) {
                        enabled.add(type);
                    } else {
                        enabled.remove(type);
                    }
                }
            }
        }
        return new CollectionArchiveConfig(field, collectionName, enabled);
    }

    /**
     * Finds a {@code <collectionArchives>} sub-node matching the given field and (optionally) collection name.
     *
     * @param path the base config path ({@code collectionArchives.default} or {@code collectionArchives.collection})
     * @param field the required {@code [@field]} value
     * @param collectionName the required {@code [@name]} value, or null to match by field only
     * @return the matching node, or null if none matches
     */
    private HierarchicalConfiguration<ImmutableNode> getArchiveConfigurationNode(String path, String field, String collectionName) {
        List<HierarchicalConfiguration<ImmutableNode>> nodes = getLocalConfigurationsAt(path);
        if (nodes == null) {
            return null;
        }
        for (HierarchicalConfiguration<ImmutableNode> node : nodes) {
            if (!field.equals(node.getString("[@field]"))) {
                continue;
            }
            if (collectionName == null || collectionName.equals(node.getString("[@name]"))) {
                return node;
            }
        }
        return null;
    }

    /**
     * isSearchExcelExportEnabled.
     *
     * @should return correct value
     * @return true if Excel export of search results is enabled, false otherwise
     */
    public boolean isSearchExcelExportEnabled() {
        return getSearchExportFormat("excel").isPresent();
    }

    /**
     * getSearchExcelExportFields.
     *
     * @should return all values
     * @return a list of configured export field definitions for the Excel search export
     */
    public List<ExportFieldConfiguration> getSearchExcelExportFields() {
        return getExportFormatFields("excel");
    }

    /**
     * isSearchCsvExportEnabled.
     *
     * @should return correct value
     * @return true if CSV export of search results is enabled, false otherwise
     */
    public boolean isSearchCsvExportEnabled() {
        return getSearchExportFormat("csv").isPresent();
    }

    /**
     * getSearchCsvExportFields.
     *
     * @should return all values
     * @return a list of configured export field definitions for the CSV search export
     */
    public List<ExportFieldConfiguration> getSearchCsvExportFields() {
        return getExportFormatFields("csv");
    }

    /**
     * Returns the configured field columns of the Java field-mapped export format with the given name, regardless of whether it is enabled.
     *
     * @param name the format name (e.g. "excel", "csv")
     * @return the configured field columns (may be empty, never null)
     */
    private List<ExportFieldConfiguration> getExportFormatFields(String name) {
        return getSearchExportFormats().stream()
                .filter(f -> name.equals(f.getName()))
                .findFirst()
                .map(ExportFormat::getFields)
                .orElseGet(ArrayList::new);
    }

    /**
     * Timeout in seconds for generating a search result export before it is aborted. Read from the {@code timeout} attribute of the
     * {@code <search><export>} element and applied to every export format (Excel, CSV and XSLT-based formats such as RIS).
     *
     * <p>
     * The setting previously lived at {@code <export><excel><timeout>}, but the dedicated {@code <excel>} element was replaced by
     * {@code <format name="excel">} during the export config normalization; the timeout therefore moved to the shared {@code <export>} element so it
     * keeps working and now governs all formats, not just Excel.
     *
     * @return the configured export timeout in seconds; 120 if not set
     * @should return correct value
     */
    public int getSearchExportTimeout() {
        return getLocalInt("search.export[@timeout]", 120);
    }

    /**
     * Upper limit for the number of results a single public API request may return or process. Applies to the search result exports, the
     * RSS feeds, the record list and the index query API. Read from {@code <webapi><maxResultRows>}.
     *
     * @return the configured maximum number of result rows per request; 1000 if not set or not positive
     * @should return correct value
     */
    public int getWebApiMaxResultRows() {
        int value = getLocalInt("webapi.maxResultRows", DEFAULT_WEBAPI_MAX_RESULT_ROWS);
        return value > 0 ? value : DEFAULT_WEBAPI_MAX_RESULT_ROWS;
    }

    /**
     * Return true if double page navigation is enabled for the given {@link PageType} and {@link ImageType}. Default is false
     *
     * @should return correct value
     * @param viewAttributes view context attributes selecting the zoom config
     * @return true if double page navigation is enabled for the given view attributes, false otherwise
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    public boolean isDoublePageNavigationEnabled(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        return !isSequencePageNavigationEnabled(viewAttributes)
                && getZoomImageViewConfig(viewAttributes).getBoolean("doublePageNavigation[@enabled]", false);
    }

    /**
     * Return true if double page navigation should be used per default for the given {@link PageType} and {@link ImageType}. Default is false
     *
     * @should return correct value
     * @param viewAttributes view context attributes selecting the zoom config
     * @return true if double page navigation is enabled and set as the default mode for the given view attributes, false otherwise
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    public boolean isDoublePageNavigationDefault(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        return isDoublePageNavigationEnabled(viewAttributes)
                && getZoomImageViewConfig(viewAttributes).getBoolean("doublePageNavigation[@default]", false);
    }

    /**
     * Return true if sequence page navigation is enabled for the given {@link PageType} and {@link ImageType}. Default is false
     *
     * @should return correct value
     * @param viewAttributes view context attributes selecting the zoom config
     * @return true if sequence page navigation is enabled for the given view attributes, false otherwise
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    public boolean isSequencePageNavigationEnabled(ViewAttributes viewAttributes) throws ViewerConfigurationException {
        return getZoomImageViewConfig(viewAttributes).getString("[@type]", "default").equalsIgnoreCase("sequence");
    }

    /**
     * getRestrictedImageUrls.
     *
     * @return a list of URL patterns for external image content that requires access restriction
     */
    public List<String> getRestrictedImageUrls() {
        return getLocalList("viewer.externalContent.restrictedUrls.url", new ArrayList<>());
    }

    public List<String> getIIIFLicenses() {
        return getLocalList("webapi.iiif.license", new ArrayList<>());
    }

    public boolean useExternalManifestUrls() {
        return getLocalBoolean("webapi.iiif.externalManifests[@enabled]", false);
    }

    public String getExternalManifestSolrField() {
        return getLocalString("webapi.iiif.externalManifests[@field]", "");
    }

    /**
     * getIIIFMetadataFields.
     *
     * @return a list of configured Solr field names to be included as metadata in IIIF manifests
     */
    public List<String> getIIIFMetadataFields() {
        return getLocalList("webapi.iiif.metadataFields.field", new ArrayList<>());
    }

    /**
     * getIIIFEventFields.
     *
     * @return the list of all configured event fields for IIIF manifests All fields must contain a "/" to separate the event type and the actual
     *         field name If no "/" is present in the configured field it is prepended to the entry to indicate that this field should be taken from
     *         all events
     */
    public List<String> getIIIFEventFields() {
        List<String> fields = getLocalList("webapi.iiif.metadataFields.event", new ArrayList<>());
        fields = fields.stream().map(field -> field.contains("/") ? field : "/" + field).collect(Collectors.toList());
        return fields;
    }

    /**
     * getIIIFMetadataLabel.
     *
     * @param field the value of the field
     * @return The attribute "label" of any children of webapi.iiif.metadataFields
     * @should return correct values
     */
    public String getIIIFMetadataLabel(String field) {
        List<HierarchicalConfiguration<ImmutableNode>> fieldsConfig = getLocalConfigurationsAt("webapi.iiif.metadataFields");
        if (fieldsConfig == null || fieldsConfig.isEmpty()) {
            return "";
        }

        List<HierarchicalConfiguration<ImmutableNode>> fields = fieldsConfig.get(0).childConfigurationsAt("");
        for (HierarchicalConfiguration<ImmutableNode> fieldNode : fields) {
            String value = fieldNode.getString(".");
            if (value != null && value.equals(field)) {
                return fieldNode.getString(XML_PATH_ATTRIBUTE_LABEL, "");
            }
        }
        return "";
    }

    /**
     * Configured in webapi.iiif.discovery.activitiesPerPage. Default value is 100
     *
     * @return The number of activities to display per collection page in the IIIF discovery api
     */
    public int getIIIFDiscoveryAvtivitiesPerPage() {
        return getLocalInt("webapi.iiif.discovery.activitiesPerPage", 100);
    }

    /**
     * getIIIFLogo.
     *
     * @return the list of configured IIIF logo URLs
     */
    public List<String> getIIIFLogo() {
        return getLocalList("webapi.iiif.logo", new ArrayList<>());
    }

    /**
     * getIIIFNavDateField.
     *
     * @return the configured Solr field name used as the IIIF navigation date field, or null if not configured
     */
    public String getIIIFNavDateField() {
        return getLocalString("webapi.iiif.navDateField", null);
    }

    /**
     * getIIIFAttribution.
     *
     * @return the list of configured IIIF attribution strings
     */
    public List<String> getIIIFAttribution() {
        return getLocalList("webapi.iiif.attribution", new ArrayList<>());
    }

    /**
     * getIIIFDescriptionFields.
     *
     * @return a list of configured Solr field names used as description in IIIF manifests
     */
    public List<String> getIIIFDescriptionFields() {
        return getLocalList("webapi.iiif.descriptionFields.field", new ArrayList<>());
    }

    public List<String> getIIIFLabelFields() {
        return getLocalList("webapi.iiif.labelFields.field", new ArrayList<>());
    }

    public List<Locale> getIIIFTranslationLocales() {
        List<Locale> list = getLocalList("webapi.iiif.translations.locale", new ArrayList<>())
                .stream()
                .map(Locale::forLanguageTag)
                .filter(l -> StringUtils.isNotBlank(l.getLanguage()))
                .collect(Collectors.toList());

        if (list.isEmpty()) {
            return ViewerResourceBundle.getAllLocales();
        }

        return list;
    }

    /**
     *
     * @return The SOLR field containing a rights url for a IIIF3 manifest if one is configured
     */
    public String getIIIFRightsField() {
        return getLocalString("webapi.iiif.rights", null);
    }

    /**
     * Uses {@link #getIIIFAttribution()} as fallback.
     *
     * @return the message key to use for the IIIF3 requiredStatement value if the statement should be added to manifests.
     */
    public String getIIIFRequiredValue() {
        return getLocalString("webapi.iiif.requiredStatement.value", getIIIFAttribution().stream().findFirst().orElse(null));
    }

    /**
     *
     * @return the message key to use for the IIIF3 requiredStatement label. Default is "Attribution"
     */
    public String getIIIFRequiredLabel() {
        return getLocalString("webapi.iiif.requiredStatement.label", "Attribution");
    }

    /**
     *
     * @return The list of configurations for IIIF3 providers
     * @throws PresentationException if a provider or a homepage configuration misses the url or label element
     */
    public List<ProviderConfiguration> getIIIFProvider() throws PresentationException {
        List<ProviderConfiguration> provider = new ArrayList<>();
        List<HierarchicalConfiguration<ImmutableNode>> configs = getLocalConfigurationsAt("webapi.iiif.provider");
        for (HierarchicalConfiguration<ImmutableNode> config : configs) {
            provider.add(new ProviderConfiguration(config));
        }

        return provider;
    }

    /**
     * @param vr {@link VariableReplacer}
     * @return The list of configurations for IIIF3 providers
     * @throws PresentationException if a provider or a homepage configuration misses the url or label element
     */
    public List<ProviderConfiguration> getIIIFProvider(VariableReplacer vr) throws PresentationException {
        List<ProviderConfiguration> provider = new ArrayList<>();
        List<HierarchicalConfiguration<ImmutableNode>> configs = getLocalConfigurationsAt("webapi.iiif.provider");
        for (HierarchicalConfiguration<ImmutableNode> config : configs) {
            provider.add(new ProviderConfiguration(config, vr));
        }

        return provider;
    }

    /**
     *
     * @return true if the PDF rendering link is visible in IIIF manifests, false otherwise
     * @should return correct value
     */
    public boolean isVisibleIIIFRenderingPDF() {
        return getLocalBoolean("webapi.iiif.rendering.pdf[@enabled]", true);
    }

    /**
     *
     * @return true if the viewer rendering link is visible in IIIF manifests, false otherwise
     * @should return correct value
     */
    public boolean isVisibleIIIFRenderingViewer() {
        return getLocalBoolean("webapi.iiif.rendering.viewer[@enabled]", true);
    }

    public String getLabelIIIFRenderingPDF() {
        return getLocalString("webapi.iiif.rendering.pdf.label", null);
    }

    public String getLabelIIIFRenderingViewer() {
        return getLocalString("webapi.iiif.rendering.viewer.label", null);
    }

    /**
     *
     * @return true if the plain text rendering link is visible in IIIF manifests, false otherwise
     * @should return correct value
     */
    public boolean isVisibleIIIFRenderingPlaintext() {
        return getLocalBoolean("webapi.iiif.rendering.plaintext[@enabled]", true);
    }

    /**
     *
     * @return true if the ALTO rendering link is visible in IIIF manifests, false otherwise
     * @should return correct value
     */
    public boolean isVisibleIIIFRenderingAlto() {
        return getLocalBoolean("webapi.iiif.rendering.alto[@enabled]", true);
    }

    public String getLabelIIIFRenderingPlaintext() {
        return getLocalString("webapi.iiif.rendering.plaintext.label", null);
    }

    public String getLabelIIIFRenderingAlto() {
        return getLocalString("webapi.iiif.rendering.alto.label", null);
    }

    public boolean isVisibleIIIFSeeAlsoMets() {
        return getLocalBoolean("webapi.iiif.seeAlso.mets[@enabled]", true);
    }

    public String getLabelIIIFSeeAlsoMets() {
        return getLocalString("webapi.iiif.seeAlso.mets.label", "METS/MODS");
    }

    public boolean isVisibleIIIFSeeAlsoLido() {
        return getLocalBoolean("webapi.iiif.seeAlso.lido[@enabled]", true);
    }

    public String getLabelIIIFSeeAlsoLido() {
        return getLocalString("webapi.iiif.seeAlso.lido.label", "LIDO");
    }

    public List<ManifestLinkConfiguration> getIIIFSeeAlsoMetadataConfigurations() {
        List<HierarchicalConfiguration<ImmutableNode>> configs = getLocalConfigurationsAt("webapi.iiif.seeAlso.metadata");
        List<ManifestLinkConfiguration> links = new ArrayList<>(configs.size());
        for (HierarchicalConfiguration<ImmutableNode> config : configs) {
            String label = config.getString(XML_PATH_ATTRIBUTE_LABEL, "");
            String format = config.getString("[@format]", "");
            MetadataParameter param = MetadataParameter.createFromConfig(config.configurationAt("param"), true);
            Metadata md = new Metadata("", "", Arrays.asList(param));
            links.add(new ManifestLinkConfiguration(label, format, md));
        }
        return links;
    }

    /**
     * getSitelinksField.
     *
     * @should return correct value
     * @return the configured Solr field name used as the sitelinks field
     */
    public String getSitelinksField() {
        return getLocalString("sitelinks.sitelinksField");
    }

    /**
     *
     * @return true if sitelinks are enabled, false otherwise
     * @should return correct value
     */
    public boolean isSitelinksEnabled() {
        return getLocalBoolean("sitelinks[@enabled]", true);
    }

    /**
     * getSitelinksFilterQuery.
     *
     * @should return correct value
     * @return the configured Solr filter query for sitelinks
     */
    public String getSitelinksFilterQuery() {
        return getLocalString("sitelinks.sitelinksFilterQuery");
    }

    /**
     * getConfiguredCollections.
     *
     * @return a list of configured collection Solr field names
     * @should return all configured collection fields
     */
    public List<String> getConfiguredCollections() {
        return getLocalList("collections.collection[@field]", new ArrayList<>());

    }

    /**
     * getWebApiToken.
     *
     * @should return correct value
     * @return the configured web API authorization token
     */
    public String getWebApiToken() {
        return getLocalString("webapi.authorization.token", "");
    }

    /**
     * isAllowRedirectCollectionToWork.
     *
     * @return true if opening a collection containing only a single work should redirect to that work
     * @should return correct value
     */
    public boolean isAllowRedirectCollectionToWork() {
        return getLocalBoolean("collections.redirectToWork", true);
    }

    /**
     * getTwitterUserName.
     *
     * @return the configured Twitter username for embedding, or null if not configured
     * @should return correct value
     */
    public String getTwitterUserName() {
        return getLocalString("embedding.twitter.userName");
    }

    /**
     * getLimitImageHeightUpperRatioThreshold.
     *
     * @should return correct value
     * @return a float.
     */
    public float getLimitImageHeightUpperRatioThreshold() {
        return getLocalFloat("viewer.limitImageHeight[@upperRatioThreshold]", 0.3f);
    }

    /**
     * getLimitImageHeightLowerRatioThreshold.
     *
     * @should return correct value
     * @return a float.
     */
    public float getLimitImageHeightLowerRatioThreshold() {
        return getLocalFloat("viewer.limitImageHeight[@lowerRatioThreshold]", 3f);
    }

    /**
     * isLimitImageHeight.
     *
     * @should return correct value
     * @return true if image height should be limited based on the configured ratio thresholds, false otherwise
     */
    public boolean isLimitImageHeight() {
        return getLocalBoolean("viewer.limitImageHeight", true);
    }

    /**
     * isAddCORSHeader.
     *
     * @should return correct value
     * @return true if CORS headers should be added to API responses, false otherwise
     */
    public boolean isAddCORSHeader() {
        return getLocalBoolean("webapi.cors[@enabled]", false);
    }

    /**
     * Gets the value configured in webapi.cors. Default is "*"
     *
     * @should return correct value
     * @return the configured CORS header value for API responses
     */
    public String getCORSHeaderValue() {
        return getLocalString("webapi.cors", "*");
    }

    /**
     * Returns whether the CSRF Origin/Referer guard filter is active.
     *
     * <p>
     * When {@code false} (default), the {@code @CSRFGuarded}-annotated endpoints accept any cross-site request - preserves pre-existing behavior for
     * upgrades. When {@code true}, the filter rejects requests whose Origin/Referer does not match {@link #getViewerBaseUrl()} or one of the entries
     * in {@link #getCsrfAdditionalAllowedOrigins()}.
     *
     * @return {@code true} when the filter is enabled; {@code false} by default
     * @should return false by default
     */
    public boolean isCsrfFilterEnabled() {
        return getLocalBoolean("webapi.csrf[@enabled]", false);
    }

    /**
     * Returns the additional Origins (scheme + host + optional port) that are accepted by the CSRF Origin filter on top of the self-origin
     * {@link #getViewerBaseUrl()}.
     *
     * <p>
     * Use this for external theme frontends that live on a different host than the viewer application. Each entry is matched verbatim after
     * normalization (scheme://host[:port], no path, no trailing slash).
     *
     * @return list of allowed Origins; empty when not configured
     * @should return empty list when not configured
     */
    public List<String> getCsrfAdditionalAllowedOrigins() {
        return getLocalList("webapi.csrf.additionalAllowedOrigin");
    }

    /**
     * Returns whether the WebSocket handshake Origin guard is active.
     *
     * <p>
     * When {@code false} (default), {@code @ServerEndpoint} classes accept handshakes from any origin (server-side authentication on the endpoint is
     * still enforced separately). When {@code true}, the handshake is rejected unless the {@code Origin} header matches {@link #getViewerBaseUrl()}
     * or one of the entries in {@link #getCsrfAdditionalAllowedOrigins()} - the same allowlist used by {@link #isCsrfFilterEnabled()}.
     *
     * <p>
     * Decoupled from the HTTP CSRF switch so that operators can opt into WebSocket origin enforcement (defense-in-depth against CSWSH) without also
     * enabling the REST CSRF filter, and vice-versa.
     *
     * @return {@code true} when the WebSocket origin guard is enabled; {@code false} by default
     * @should return false by default
     */
    public boolean isWebSocketOriginValidationEnabled() {
        return getLocalBoolean("webapi.websocket.originValidation[@enabled]", false);
    }

    /**
     * @return true if the IIIF image content location should be disclosed in responses, false otherwise
     */
    public boolean isDiscloseImageContentLocation() {
        return getLocalBoolean("webapi.iiif.discloseContentLocation", true);
    }

    /**
     *
     * @return the configured display style of the copyright indicator widget
     * @should return correct value
     */
    public String getCopyrightIndicatorStyle() {
        return getSidebarWidgetStringValue("copyright", "[@style]", "widget");
    }

    /**
     *
     * @return the configured Solr field name used for the copyright indicator status
     * @should return correct value
     */
    public String getCopyrightIndicatorStatusField() {
        return getSidebarWidgetStringValue("copyright", "status[@field]", null);
    }

    /**
     *
     * @param value field value to match against configured entries
     * @return the configured copyright indicator status matching the given field value, or null if not found
     * @should return correct value
     */
    public CopyrightIndicatorStatus getCopyrightIndicatorStatusForValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("value may not be null");
        }

        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("copyright");
        if (widgetConfig != null) {
            List<HierarchicalConfiguration<ImmutableNode>> configs = widgetConfig.configurationsAt("status.value");
            for (HierarchicalConfiguration<ImmutableNode> config : configs) {
                String content = config.getString("[@content]");
                if (value.equals(content)) {
                    String statusName = config.getString("[@status]");
                    Status status = CopyrightIndicatorStatus.Status.getByName(statusName);
                    if (status == null) {
                        logger.warn("No copyright indicator status found for configured name: {}", statusName);
                        status = Status.OPEN;
                    }
                    String description = config.getString(XML_PATH_ATTRIBUTE_DESCRIPTION);
                    return new CopyrightIndicatorStatus(status, description);
                }
            }
        }

        return null;
    }

    /**
     *
     * @param value field value to match against configured entries
     * @return the configured copyright indicator license matching the given field value, or null if not found
     * @should return correct value
     * @should return empty icon list when no icons configured
     */
    public CopyrightIndicatorLicense getCopyrightIndicatorLicenseForValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("value may not be null");
        }

        HierarchicalConfiguration<ImmutableNode> widgetConfig = getSidebarWidgetConfiguration("copyright");
        if (widgetConfig != null) {
            List<HierarchicalConfiguration<ImmutableNode>> configs = widgetConfig.configurationsAt("license.value");
            for (HierarchicalConfiguration<ImmutableNode> config : configs) {
                String content = config.getString("[@content]");
                if (value.equals(content)) {
                    String description = config.getString(XML_PATH_ATTRIBUTE_DESCRIPTION);
                    String url = config.getString("[@url]", null);
                    String[] icons = config.getStringArray("icon");
                    // Filter out empty strings that Apache Commons Configuration may return when no <icon> elements are present
                    List<String> iconList = icons != null
                            ? Arrays.stream(icons).filter(s -> s != null && !s.isBlank()).collect(Collectors.toList())
                            : new ArrayList<>();
                    return new CopyrightIndicatorLicense(content, description, iconList, url);
                }
            }
        }

        return null;
    }

    /**
     *
     * @return the configured Solr field name used for the copyright indicator license
     * @should return correct value
     */
    public String getCopyrightIndicatorLicenseField() {
        return getSidebarWidgetStringValue("copyright", "license[@field]", null);
    }

    public String getDataInfoExternalSearchUrl() {
        return getSidebarWidgetStringValue("data-info", "externalSearch[@url]", null);
    }

    public String getDataInfoExternalSearchField() {
        return getSidebarWidgetStringValue("data-info", "externalSearch[@field]", "identifier");
    }

    public boolean isDisplaySocialMediaShareLinks() {
        return getLocalBoolean("webGuiDisplay.displaySocialMediaShareLinks", false);
    }

    public boolean isDisplayAnchorLabelInTitleBar(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_TOC_TITLEBARLABEL_TEMPLATE);
        HierarchicalConfiguration<ImmutableNode> subConf = getMatchingConfig(templateList, template);
        if (subConf != null) {
            return subConf.getBoolean("displayAnchorTitle", false);
        }

        return false;
    }

    public String getAnchorLabelInTitleBarPrefix(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_TOC_TITLEBARLABEL_TEMPLATE);
        HierarchicalConfiguration<ImmutableNode> subConf = getMatchingConfig(templateList, template);
        if (subConf != null) {
            return subConf.getString("displayAnchorTitle[@prefix]", "");
        }

        return "";
    }

    public String getAnchorLabelInTitleBarSuffix(String template) {
        List<HierarchicalConfiguration<ImmutableNode>> templateList = getLocalConfigurationsAt(XML_PATH_TOC_TITLEBARLABEL_TEMPLATE);
        HierarchicalConfiguration<ImmutableNode> subConf = getMatchingConfig(templateList, template);
        if (subConf != null) {
            return subConf.getString("displayAnchorTitle[@suffix]", " ");
        }

        return " ";
    }

    public String getMapBoxToken() {
        return getLocalString("maps.mapbox.token", "");
    }

    public String getMapBoxUser() {
        return getLocalString("maps.mapbox.user", "");
    }

    public String getMapBoxStyleId() {
        return getLocalString("maps.mapbox.styleId", "");
    }

    public boolean isDisplayAddressSearchInMap() {
        return getLocalBoolean("maps.mapbox.addressSearch[@enabled]", true);
    }

    /**
     * @param name geo map marker name to look up
     * @return the configured GeoMapMarker with the given name, or null if not found
     * @should return collection with 5 elements
     * @should return non null result
     */
    public GeoMapMarker getGeoMapMarker(String name) {
        return getGeoMapMarkers().stream().filter(m -> name.equalsIgnoreCase(m.getName())).findAny().orElse(null);
    }

    /**
     *
     * @return a list of solr field names containing GeoJson data used to create markers in maps
     * @should return collection with 4 elements
     */
    public List<String> getGeoMapMarkerFields() {
        return getLocalList("maps.coordinateFields.field", Arrays.asList("MD_GEOJSON_POINT", "NORM_COORDS_GEOJSON"));
    }

    public boolean useHeatmapForCMSMaps() {
        return getLocalBoolean("maps.cms.heatmap[@enabled]", false);
    }

    public boolean useHeatmapForMapSearch() {
        return getLocalBoolean("maps.search.heatmap[@enabled]", false);
    }

    public boolean useHeatmapForFacetting() {
        return getLocalBoolean("maps.facet.heatmap[@enabled]", false);
    }

    public GeoMapMarker getMarkerForMapSearch() {
        HierarchicalConfiguration<ImmutableNode> config = getLocalConfigurationAt("maps.search.marker");
        return readGeoMapMarker(config);
    }

    public GeoMapMarker getMarkerForFacetting() {
        HierarchicalConfiguration<ImmutableNode> config = getLocalConfigurationAt("maps.facet.marker");
        return readGeoMapMarker(config);
    }

    public String getSelectionColorForMapSearch() {
        return getLocalString("maps.search.selection[@color]", "#d9534f");
    }

    public String getSelectionColorForFacetting() {
        return getLocalString("maps.facet.selection[@color]", "#d9534f");
    }

    public boolean includeCoordinateFieldsFromMetadataDocs() {
        return getLocalBoolean("maps.coordinateFields[@includeMetadataDocs]", false);
    }

    public List<GeoMapMarker> getGeoMapMarkers() {

        List<GeoMapMarker> markers = new ArrayList<>();
        List<HierarchicalConfiguration<ImmutableNode>> configs = getLocalConfigurationsAt("maps.markers.marker");
        for (HierarchicalConfiguration<ImmutableNode> config : configs) {
            markers.add(readGeoMapMarker(config));
        }
        return markers;

    }

    public String getRecordGeomapMarker(String templateName) {
        HierarchicalConfiguration<ImmutableNode> template = selectTemplate(getLocalConfigurationsAt("maps.record.template"), templateName, true);
        if (template != null) {
            List<HierarchicalConfiguration<ImmutableNode>> configs = template.configurationsAt("marker");
            return configs.stream()
                    .findAny()
                    .map(config -> config.getString(".", ""))
                    .orElse("");
        }
        return "";
    }

    /**
     * @param config configuration node for the marker element
     * @return the GeoMapMarker parsed from the given configuration node, or an empty default marker if config is null
     */
    public static GeoMapMarker readGeoMapMarker(HierarchicalConfiguration<ImmutableNode> config) {
        GeoMapMarker marker = null;
        if (config != null) {
            String name = config.getString(".", "default");
            marker = new GeoMapMarker(name);
            marker.setExtraClasses(config.getString("[@extraClasses]", marker.getExtraClasses()));
            marker.setIcon(config.getString(XML_PATH_ATTRIBUTE_ICON, marker.getIcon()));
            marker.setIconColor(config.getString("[@iconColor]", marker.getIconColor()));
            marker.setIconRotate(config.getInt("[@iconRotate]", marker.getIconRotate()));
            marker.setMarkerColor(config.getString("[@markerColor]", marker.getMarkerColor()));
            marker.setHighlightColor(config.getString("[@highlightColor]", marker.getHighlightColor()));
            marker.setNumber(config.getString("[@number]", marker.getNumber()));
            marker.setPrefix(config.getString("[@prefix]", marker.getPrefix()));
            marker.setShape(config.getString("[@shape]", marker.getShape()));
            marker.setSvg(config.getBoolean("[@svg]", marker.isSvg()));
            marker.setShadow(config.getBoolean("[@shadow]", marker.isShadow()));
            marker.setUseDefault(config.getBoolean("[@useDefaultIcon]", marker.isUseDefault()));
            marker.setHighlightIcon(config.getString("[@highlightIcon]", marker.getHighlightIcon()));
            marker.setType(Optional.ofNullable(MarkerType.getTypeByName(config.getString("[@type]", MarkerType.EXTRA_MARKERS.getName())))
                    .orElse(MarkerType.EXTRA_MARKERS));
            marker.setClassName(config.getString("[@class]", ""));
            return marker;
        }
        return new GeoMapMarker("");
    }

    /**
     * Find the template with the given name in the templateList. If no such template exists, find the template with name _DEFAULT. Failing that,
     * return null;
     *
     * @param templateList list of template configuration nodes to search
     * @param name template name to match
     * @return the matching template configuration node, falling back to _DEFAULT, or null if neither is found
     */
    private static HierarchicalConfiguration<ImmutableNode> getMatchingConfig(List<HierarchicalConfiguration<ImmutableNode>> templateList,
            String name) {
        if (name == null || templateList == null) {
            return null;
        }

        HierarchicalConfiguration<ImmutableNode> conf = null;
        HierarchicalConfiguration<ImmutableNode> defaultConf = null;
        for (HierarchicalConfiguration<ImmutableNode> subConf : templateList) {
            if (name.equalsIgnoreCase(subConf.getString(XML_PATH_ATTRIBUTE_NAME))) {
                conf = subConf;
                break;
            } else if (StringConstants.DEFAULT_NAME.equalsIgnoreCase(subConf.getString(XML_PATH_ATTRIBUTE_NAME))) {
                defaultConf = subConf;
            }
        }
        if (conf != null) {
            return conf;
        }

        return defaultConf;
    }

    /**
     *
     * @return the list of configured license descriptions
     * @should return collection with 2 elements
     */
    public List<LicenseDescription> getLicenseDescriptions() {
        List<LicenseDescription> licenses = new ArrayList<>();
        List<HierarchicalConfiguration<ImmutableNode>> licenseNodes = getLocalConfigurationsAt("metadata.licenses.license");
        for (HierarchicalConfiguration<ImmutableNode> node : licenseNodes) {
            String url = node.getString(XML_PATH_ATTRIBUTE_URL, "");
            if (StringUtils.isNotBlank(url)) {
                String label = node.getString(XML_PATH_ATTRIBUTE_LABEL, url);
                LicenseDescription license = new LicenseDescription(url);
                license.setLabel(label);
                licenses.add(license);
            }
        }

        return licenses;
    }

    /**
     *
     * @return the configured lazy loading threshold for archive tree nodes
     * @should return correct value
     */
    public int getArchivesLazyLoadingThreshold() {
        return getLocalInt("archives[@lazyLoadingThreshold]", 100);
    }

    public boolean isExpandArchiveEntryOnSelection() {
        return getLocalBoolean("archives.expandOnSelect", false);
    }

    public Map<String, String> getArchiveNodeTypes() {
        List<HierarchicalConfiguration<ImmutableNode>> nodeTypes = getLocalConfigurationsAt("archives.nodeTypes.node");
        nodeTypes.get(0).getString(getReCaptchaSiteKey());
        return nodeTypes.stream()
                .collect(Collectors.toMap(node -> node.getString(XML_PATH_ATTRIBUTE_NAME), node -> node.getString(XML_PATH_ATTRIBUTE_ICON)));
    }

    public Pair<String, String> getDefaultArchiveNodeType() {
        List<HierarchicalConfiguration<ImmutableNode>> nodeTypes = getLocalConfigurationsAt("archives.nodeTypes.node");
        return nodeTypes.stream()
                .filter(node -> node.getBoolean(XML_PATH_ATTRIBUTE_DEFAULT, false))
                .findFirst()
                .map(node -> Pair.of(node.getString("[@name]", ""), node.getString(XML_PATH_ATTRIBUTE_ICON, "")))
                .orElse(Pair.of("", ""));
    }

    /**
     *
     * @return the total number of cards up to which a from-to register is computed for a card catalog
     * @should return correct value
     */
    public int getCardCatalogRegisterThreshold() {
        return getLocalInt("archives.cardCatalog[@registerThreshold]", 100000);
    }

    /**
     *
     * @return the number of intervals one card catalog zoom step is divided into
     * @should return correct value
     */
    public int getCardCatalogZoomFactor() {
        return getLocalInt("archives.cardCatalog[@zoomFactor]", 8);
    }

    /**
     *
     * @return the number of cards one card catalog list step moves up or down
     * @should return correct value
     */
    public int getCardCatalogListPageSize() {
        return getLocalInt("archives.cardCatalog[@listPageSize]", 16);
    }

    /**
     *
     * @return the interval width at or below which the card catalog switches from zoom mode to full view
     * @should return correct value
     */
    public int getCardCatalogFullViewThreshold() {
        return getLocalInt("archives.cardCatalog[@fullViewThreshold]", 16);
    }

    /**
     *
     * @return the number of cards covered by one computed card catalog register range
     * @should return correct value
     */
    public int getCardCatalogRegisterChunkSize() {
        return getLocalInt("archives.cardCatalog[@registerChunkSize]", 100);
    }

    /**
     *
     * @return true if user-generated content annotations should be displayed below the image, false otherwise
     */
    public boolean isDisplayUserGeneratedContentBelowImage() {
        return getLocalBoolean("webGuiDisplay.displayUserGeneratedContentBelowImage", false);
    }

    /**
     * config: <code>&#60;iiif use-version="3.0"&#62;&#60;/iiif&#62;</code>.
     *
     * @return the configured IIIF API version to use for manifests
     */
    public String getIIIFVersionToUse() {
        return getLocalString("webapi.iiif[@use-version]", "2.1.1");
    }

    /**
     *
     * @return the list of configured translation groups
     * @should return translation groups with type, name, description, items, and regex flags from config
     */
    public List<TranslationGroup> getTranslationGroups() {
        List<TranslationGroup> ret = new ArrayList<>();
        List<HierarchicalConfiguration<ImmutableNode>> groupNodes = getLocalConfigurationsAt("translations.group");
        int id = 0;
        for (HierarchicalConfiguration<ImmutableNode> groupNode : groupNodes) {
            String typeValue = groupNode.getString(XML_PATH_ATTRIBUTE_TYPE);
            if (StringUtils.isBlank(typeValue)) {
                logger.warn("translations/group/@type may not be empty.");
                continue;
            }
            TranslationGroupType type = TranslationGroupType.getByName(typeValue);
            if (type == null) {
                logger.warn("Unknown translations/group/@type: {}", typeValue);
                continue;
            }
            String name = groupNode.getString(XML_PATH_ATTRIBUTE_NAME);
            if (StringUtils.isBlank(name)) {
                logger.warn("translations/group/@name may not be empty.");
                continue;
            }
            String description = groupNode.getString(XML_PATH_ATTRIBUTE_DESCRIPTION);
            List<HierarchicalConfiguration<ImmutableNode>> keyNodes = groupNode.configurationsAt("key");
            TranslationGroup group = TranslationGroup.create(id, type, name, description, keyNodes.size());
            for (HierarchicalConfiguration<ImmutableNode> keyNode : keyNodes) {
                String value = keyNode.getString(".");
                if (StringUtils.isBlank(value)) {
                    logger.warn("translations/group/key may not be empty.");
                    continue;
                }
                boolean regex = keyNode.getBoolean("[@regex]", false);
                group.getItems().add(TranslationGroupItem.create(type, value, regex));
            }
            ret.add(group);
            id++;
        }

        return ret;
    }

    /**
     *
     * @return true if crowdsourcing annotation text should be displayed in the image view, false otherwise
     */
    public boolean isDisplayAnnotationTextInImage() {
        return getLocalBoolean("webGuiDisplay.displayAnnotationTextInImage", true);
    }

    /**
     *
     * @return true if active facets should be used as expand queries in search, false otherwise
     * @should return correct value
     */
    public boolean isUseFacetsAsExpandQuery() {
        return getLocalBoolean("search.useFacetsAsExpandQuery[@enabled]", false);
    }

    /**
     *
     * @return the list of configured facet query values allowed as expand queries
     * @should return all configured elements
     */
    public List<String> getAllowedFacetsForExpandQuery() {
        return getLocalList("search.useFacetsAsExpandQuery.facetQuery");
    }

    /**
     *
     * @return true if search result groups are enabled, false otherwise
     * @should return correct value
     */
    public boolean isSearchResultGroupsEnabled() {
        return getLocalBoolean("search.resultGroups[@enabled]", false);
    }

    /**
     *
     * @return the list of configured search result groups
     * @should return all configured elements
     */
    public List<SearchResultGroup> getSearchResultGroups() {
        List<SearchResultGroup> ret = new ArrayList<>();

        List<HierarchicalConfiguration<ImmutableNode>> groupNodes = getLocalConfigurationsAt("search.resultGroups.group");
        for (HierarchicalConfiguration<ImmutableNode> groupNode : groupNodes) {
            String name = groupNode.getString(XML_PATH_ATTRIBUTE_NAME);
            if (StringUtils.isBlank(name)) {
                logger.warn("search/resultGroups/group/@name may not be empty.");
                continue;
            }
            String query = groupNode.getString("[@query]");
            if (StringUtils.isBlank(query)) {
                logger.warn("search/resultGroups/group/@query may not be empty.");
                continue;
            }
            int previewHitCount = groupNode.getInt("[@previewHitCount]", 10);
            ret.add(new SearchResultGroup(name, query, previewHitCount));
        }

        return ret;
    }

    /**
     *
     * @return true if content upload is enabled, false otherwise
     * @should return correct value
     */
    public boolean isContentUploadEnabled() {
        return getLocalBoolean("upload[@enabled]", false);
    }

    /**
     *
     * @return the configured authentication token for content upload
     * @should return correct value
     */
    public String getContentUploadToken() {
        return getLocalString("upload.token");
    }

    /**
     *
     * @return the configured docstruct type used for newly uploaded content records
     * @should return correct value
     */
    public String getContentUploadDocstruct() {
        return getLocalString("upload.docstruct", "monograph");
    }

    /**
     *
     * @return the configured Goobi workflow process template name used for content upload
     * @should return correct value
     */
    public String getContentUploadTemplateName() {
        return getLocalString("upload.templateName");
    }

    /**
     *
     * @return the configured Goobi workflow process property name indicating that an upload was rejected
     * @should return correct value
     */
    public String getContentUploadRejectionPropertyName() {
        return getLocalString("upload.rejectionPropertyName");
    }

    /**
     *
     * @return the configured Goobi workflow process property name containing the rejection reason for an upload
     * @should return correct value
     */
    public String getContentUploadRejectionReasonPropertyName() {
        return getLocalString("upload.rejectionReasonPropertyName");
    }

    public String getCrowdsourcingCampaignItemOrder() {
        return getLocalString("campaigns.itemOrder", "fixed");
    }

    public int getGeomapAnnotationZoom() {
        return getLocalInt("campaigns.annotations.geoCoordinates.zoom", 7);
    }

    public int getCrowdsourcingCampaignGeomapZoom() {
        return getLocalInt("campaigns.geoMap.zoom", 7);
    }

    public String getCrowdsourcingCampaignGeomapLngLat() {
        return getLocalString("campaigns.geoMap.lngLat", "11.073397, 49.451993");
    }

    public String getCrowdsourcingCampaignGeomapTilesource() {
        return getLocalString("campaigns.geoMap.tilesource", "mapbox");

    }

    public boolean isStatisticsEnabled() {
        return getLocalBoolean("statistics[@enabled]", false);
    }

    public String getCrawlerDetectionRegex() {
        return getLocalString("statistics.crawlerDetection[@regex]",
                ".*[bB]ot.*|.*Yahoo! Slurp.*|.*Feedfetcher-Google.*|.*Apache-HttpClient.*|.*[Ss]pider.*|.*[Cc]rawler.*|.*nagios.*|.*Yandex.*");
    }

    /**
     *
     * @return true if the in-application configuration file editor is enabled, false otherwise
     * @should return correct value
     */
    public boolean isConfigEditorEnabled() {
        return getLocalBoolean("configEditor[@enabled]", false);
    }

    /**
     *
     * @return the configured number of backup files to keep for edited configuration files
     * @should return correct value
     */
    public int getConfigEditorBackupFiles() {
        return getLocalInt("configEditor[@backupFiles]", 0);
    }

    /**
     *
     * @return the list of configured directories accessible through the configuration file editor
     * @should return all configured elements
     */
    public List<String> getConfigEditorDirectories() {
        return getLocalList("configEditor.directory", new ArrayList<>());
    }

    /**
     * 
     * @return true if enabled; false otherwise
     * @should return correct value
     */
    public boolean isProxyEnabled() {
        return getLocalBoolean("proxy[@enabled]", false);
    }

    /**
     *
     * @return the configured HTTP proxy URL
     * @should return correct value
     */
    public String getProxyUrl() {
        return getLocalString("proxy.proxyUrl");
    }

    /**
     * 
     * @return Configured port number; 0 if none found
     * @should return correct value
     */
    public int getProxyPort() {
        return getLocalInt("proxy.proxyPort", 0);
    }

    /**
     *
     * @param url URL whose host is checked against the proxy whitelist
     * @return true if the host of the given URL is on the configured proxy whitelist, false otherwise
     * @throws MalformedURLException if a URL is malformed
     * @throws URISyntaxException if a URI cannot be parsed
     * @should return true if host whitelisted
     */
    public boolean isHostProxyWhitelisted(String url) throws MalformedURLException, URISyntaxException {
        URL urlAsURL = new URI(url).toURL();
        return getProxyWhitelist().contains(urlAsURL.getHost());
    }

    /**
     *
     * @return the list of configured host names that bypass the proxy
     */
    public List<String> getProxyWhitelist() {
        return getLocalList("proxy.whitelist.host");
    }

    /**
     * Returns the host names from which authority data records may be fetched through the authority resolver. Host names are
     * matched exactly; if none are configured, {@link #DEFAULT_AUTHORITY_DATA_ALLOWED_HOSTS} applies.
     *
     * @return the list of host names allowed as authority data sources
     * @should return configured values
     */
    public List<String> getAuthorityDataAllowedHosts() {
        return getLocalList("metadata.authorityData.allowedHosts.host", DEFAULT_AUTHORITY_DATA_ALLOWED_HOSTS);
    }

    /**
     *
     * @return the list of configured host names allowed as redirect targets after HTTP header login
     * @should return configured values
     */
    public List<String> getHttpHeaderLoginRedirectWhitelist() {
        return getLocalList("user.authenticationProviders.redirectWhitelist.host");
    }

    /**
     * @should return false by default
     * @should return true if configured
     * @return whether outbound HTTP calls are allowed to reach loopback addresses
     */
    public boolean isOutboundHttpAllowLoopback() {
        return getLocalBoolean("outboundHttp.allowLoopback", false);
    }

    // active mq configuration //

    public boolean isStartInternalMessageBroker() {
        return getLocalBoolean("activeMQ[@enabled]", true);
    }

    public int getNumberOfParallelMessages() {
        return getLocalInt("activeMQ[@numberOfParallelMessages]", 1);
    }

    public int getActiveMQMessagePurgeInterval() {
        return getLocalInt("activeMQ.deleteCompletedTasksAfterDays", 90);
    }

    public String getQuartzSchedulerCronExpression(String taskName) {
        try {
            ITaskType type = TaskType.getByName(taskName.toUpperCase());
            return getLocalString("quartz.scheduler." + taskName.toLowerCase() + ".cronExpression", type.getDefaultCronExpression());

        } catch (IllegalArgumentException e) {
            return getLocalString("quartz.scheduler." + taskName.toLowerCase() + ".cronExpression", getQuartzSchedulerCronExpression());
        }
    }

    public String getQuartzSchedulerCronExpression() {
        return getLocalString("quartz.scheduler.cronExpression", "0 0 0 * * ?");
    }

    /**
     * Checks whether the developer page and its actions (developer package download, theme pull) are enabled.
     *
     * @return true if developer[@enabled] is true; false otherwise
     * @should return correct value
     */
    public boolean isDeveloperPageActive() {
        return getLocalBoolean("developer[@enabled]", false);
    }

    public String getDeveloperScriptPath(String purpose) {
        List<HierarchicalConfiguration<ImmutableNode>> scriptNodes = getLocalConfigurationsAt("developer.script");
        return scriptNodes.stream()
                .filter(node -> node.getString("[@purpose]", "").equals(purpose))
                .map(node -> node.getString(".", ""))
                .findAny()
                .orElse("");
    }

    /**
     * @param field Solr field name to check for language suffix
     * @param language language code to compare against the field suffix
     * @return true if the field has a language suffix (_LANG_XX) that does not match the given language, false otherwise
     */
    public static boolean isLanguageVersionOtherThan(String field, String language) {
        return field.matches(".*_LANG_[A-Z][A-Z]") && !field.matches(".*_LANG_" + language.toUpperCase());
    }

    public Optional<String> getStringFormat(String type, Locale locale) {

        String path = String.format("viewer.formats.%s.%s", type, locale.getLanguage());
        return Optional.ofNullable(getLocalString(path, null));
    }

    public String getThemePullScriptPath() {
        return getLocalString("developer.scripts.pullTheme", "{config-folder-path}/script_theme-pull.sh {theme-path}/../../../../");
    }

    /**
     * 
     * @return boolean
     * @should return correct value
     */
    public boolean isPullThemeEnabled() {
        return getLocalBoolean("developer.scripts.pullTheme[@enabled]", true);
    }

    public String getCreateDeveloperPackageScriptPath() {
        return getLocalString("developer.scripts.createDeveloperPackage",
                "{config-folder-path}/script_create_package.sh -d viewer -f {base-path} -w /var/www/  -s {solr-url}");
    }

    public String getMediaTypeHandling(String mimeType) {
        String defaultDisposition = "attachment";
        String defaultMimeType = "default";
        return getLocalConfigurationsAt("viewer.mediaTypes.type").stream()
                .filter(conf -> conf.getString("[@mimeType]", defaultMimeType).equals(mimeType))
                .map(conf -> conf.getString("contentDisposition", defaultDisposition))
                .findFirst()
                .orElse(defaultDisposition);

    }

    public String getMediaTypeRedirectUrl(String mimeType) {
        String defaultMimeType = "default";
        return getLocalConfigurationsAt("viewer.mediaTypes.type").stream()
                .filter(conf -> conf.getString("[@mimeType]", defaultMimeType).equals(mimeType))
                .map(conf -> conf.getString("redirectHandling", ""))
                .findFirst()
                .orElse("");

    }

    public String getSearchHitStyleClass() {
        return getLocalString("search.hitStyleClass", "docstructtype__{record.DOCSTRCT}");
    }

    public String getRecordViewStyleClass() {
        return getLocalString("viewer.viewStyleClass", "docstructtype__{record.DOCSTRCT}");
    }

    public Duration getDownloadPdfTimeToLive() {
        int num = getLocalInt("pdf.expireAfter", 14);
        String unitString = getLocalString("pdf.expireAfter[@unit]", "DAYS");
        TimeUnit unit = TimeUnit.DAYS;
        try {
            unit = TimeUnit.valueOf(unitString);
        } catch (IllegalArgumentException e) {
            logger.error("Invalid value in configuration pdf.expireAfter[@unit]: {}", unitString);
        }
        return Duration.of((long) num, unit.toChronoUnit());

    }

    /**
     * Returns the configured file path for the given log file name. Reads from: &lt;logViewer&gt;&lt;logFiles&gt;&lt;logFile name="viewer"
     * path="/opt/..."&gt; Returns null if not found.
     */
    public String getLogViewerFilePath(String name) {
        return getLocalConfigurationsAt("logViewer.logFiles.logFile").stream()
                .filter(c -> name.equalsIgnoreCase(c.getString("[@name]")))
                .map(c -> c.getString("[@path]"))
                .findFirst()
                .orElse(null);
    }

    /**
     * Returns the number of initial lines to show in the log viewer. Default: 500
     */
    public int getLogViewerInitialLines() {
        return getLocalInt("logViewer.initialLines", 500);
    }

}
