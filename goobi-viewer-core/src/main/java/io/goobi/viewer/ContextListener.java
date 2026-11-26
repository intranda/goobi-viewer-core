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
package io.goobi.viewer;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.ProviderNotFoundException;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentServerConfigurationException;
import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfigLoader;
import io.goobi.viewer.api.rest.v1.search.SearchResultResource;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.IndexerTools;
import io.goobi.viewer.controller.imaging.SourceImagePrewarmService;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.managedbeans.SocketBean;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.annotation.comments.CommentManager;
import io.goobi.viewer.websockets.UserEndpoint;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;

/**
 * Servlet context listener that initialises and tears down application-wide resources and services on deployment and undeployment.
 */
@WebListener
public class ContextListener implements ServletContextListener {

    private static final int PRETTY_CONFIG_FILES_STRING_THRESHOLD = 1_000_000;

    private static final Logger logger = LogManager.getLogger(ContextListener.class);

    /** Name of the content server's configuration file, both packaged with the viewer and in the configuration folder. */
    static final String CONTENT_SERVER_CONFIG_FILE = "config_contentServer.xml";
    /** Name of the image footer file in the configuration folder. */
    static final String IMAGE_FOOTER_CONFIG_FILE = "config_imageFooter.xml";
    /** How often the content server's files in the configuration folder are checked for changes. */
    private static final Duration CONTENT_SERVER_CONFIG_RELOAD_INTERVAL = Duration.ofSeconds(5);

    /** Loads the content server configuration and reloads it on changes; {@code null} until the context is initialised. */
    private ContentServerConfigLoader contentServerConfigLoader;

    /** Constant <code>PRETTY_FACES_CONFIG_PARAM_NAME="com.ocpsoft.pretty.CONFIG_FILES"</code>. */
    public static final String PRETTY_FACES_CONFIG_PARAM_NAME = "com.ocpsoft.pretty.CONFIG_FILES";

    /** Constant <code>prettyConfigFiles="resources/themes/theme-url-mappings.xml"{trunked}</code>. */
    private volatile String prettyConfigFiles =
            "resources/themes/theme-url-mappings.xml, pretty-standard-config.xml, pretty-config-viewer-module-crowdsourcing.xml";

    /** {@inheritDoc} */
    @Override
    public void contextInitialized(ServletContextEvent sce) {
        logger.info("Launching {}", () -> Version.asString());
        DataManager.getInstance();
        startContentServerConfiguration();
        applySessionCookieSecureFlag(sce.getServletContext());
        ViewerResourceBundle.init(sce.getServletContext());
        logger.trace("Temp folder: {}", () -> DataManager.getInstance().getConfiguration().getTempFolder());
        //        createResources();

        // Scan for all Pretty config files in module JARs
        // TODO This doesn't work if /WEB-INF/lib is mapped to a different folder in tomcat
        String libPath = sce.getServletContext().getRealPath("/WEB-INF/lib");
        if (libPath != null) {
            logger.debug("Lib path: {}", libPath);
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(Paths.get(libPath), "*viewer-module-*.jar")) {
                StringBuilder sbPrettyConfigFiles = new StringBuilder(prettyConfigFiles);
                for (Path path : stream) {
                    logger.debug("Found module JAR: {}", path.getFileName());
                    try (FileInputStream fis = new FileInputStream(path.toFile()); ZipInputStream zip = new ZipInputStream(fis)) {
                        while (prettyConfigFiles.length() < PRETTY_CONFIG_FILES_STRING_THRESHOLD) {
                            ZipEntry e = zip.getNextEntry(); //NOSONAR only viewer jars are scanned, which we control; only entry names written
                            if (e == null) {
                                break;
                            }
                            String[] nameSplit = e.getName().split("/");
                            if (nameSplit.length > 0) {
                                String name = nameSplit[nameSplit.length - 1];
                                if (name.startsWith("pretty-config-")) {
                                    sbPrettyConfigFiles.append(", ").append(name);
                                }
                            }
                        }
                    }
                }
                prettyConfigFiles = sbPrettyConfigFiles.toString();
            } catch (IOException e) {
                logger.error(e.getMessage(), e);
            } catch (FileSystemNotFoundException | ProviderNotFoundException e) {
                logger.error("Unable to scan theme-jar for pretty config files. Probably an older tomcat");
            }
        } else {
            logger.error("Resource '/WEB-INF/lib' not found.");
        }

        // Create local message files
        ViewerResourceBundle.createLocalMessageFiles();
    }

    /**
     * Installs the content server configuration and starts checking its files for changes. ICS reads only the configuration installed here. A file
     * with errors stops the start, like an invalid config_viewer.xml does.
     *
     * @throws ContentServerConfigurationException if a file cannot be read or has errors
     */
    private void startContentServerConfiguration() {
        String configFolder = DataManager.getInstance().getConfiguration().getConfigLocalPath();
        ContentServerConfigLoader loader = createContentServerConfigLoader(ContextListener.class.getClassLoader(), configFolder);
        try {
            loader.install();
        } catch (ContentServerConfigurationException e) {
            logger.error(e.getMessage());
            throw e;
        }
        loader.startReloading(CONTENT_SERVER_CONFIG_RELOAD_INTERVAL);
        this.contentServerConfigLoader = loader;
    }

    /**
     * The viewer's content server configuration: the code defaults of ICS, then the config_contentServer.xml packaged with the viewer (which states
     * only where the viewer differs from those defaults), then the installation's file in the configuration folder; plus the installation's
     * config_imageFooter.xml. Files that do not exist are skipped.
     *
     * @param classLoader the class loader that finds the packaged file
     * @param configFolder the viewer's configuration folder
     * @return a loader for the configuration
     */
    static ContentServerConfigLoader createContentServerConfigLoader(ClassLoader classLoader, String configFolder) {
        return ContentServerConfigLoader.builder()
                .layer(classLoader.getResource(CONTENT_SERVER_CONFIG_FILE))
                .layer(Path.of(configFolder, CONTENT_SERVER_CONFIG_FILE))
                .footers(Path.of(configFolder, IMAGE_FOOTER_CONFIG_FILE))
                .build();
    }

    /**
     * Applies <session><cookieSecure> from config_viewer.xml to the session cookie. The flag is not declared in web-fragment.xml because a hardcoded
     * 'true' makes the viewer unusable over plain http: the browser withholds a Secure cookie on http requests, so no session survives a single
     * request. Note that 'false' does not necessarily mean the flag is never set - the servlet container adds it for requests that are themselves
     * secure (in Tomcat that requires a RemoteIpValve with protocolHeader="X-Forwarded-Proto" when running behind a TLS-terminating proxy).
     *
     * Session cookie settings may only be modified while the context is still starting up, which is the case inside contextInitialized().
     *
     * @param servletContext
     */
    private static void applySessionCookieSecureFlag(ServletContext servletContext) {
        boolean secure = DataManager.getInstance().getConfiguration().isSessionCookieSecure();
        try {
            servletContext.getSessionCookieConfig().setSecure(secure);
        } catch (IllegalStateException | UnsupportedOperationException e) {
            logger.error("Could not set the 'Secure' flag on the session cookie: {}", e);
            return;
        }
        if (secure) {
            logger.info("Session cookie is marked 'Secure'. Sessions will not work via plain http.");
        } else {
            logger.warn("Session cookie is NOT marked 'Secure' (session/cookieSecure=false in config_viewer.xml). "
                    + "This exposes the session cookie on http requests and should only be used for installations that require http access.");
        }
    }

    /** {@inheritDoc} */
    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        if (contentServerConfigLoader != null) {
            logger.info("Stopping content server configuration checks...");
            contentServerConfigLoader.close();
        }

        // Shut down the source-image prewarm executor first: its workers do Solr lookups in
        // resolveAndPrewarm(), so they must finish before the Solr client is closed below.
        // Without this shutdown Tomcat reports each prewarm worker thread as a memory leak.
        logger.info("Shutting down SourceImagePrewarmService executor...");
        SourceImagePrewarmService.getInstance().shutdown();
        logger.info("SourceImagePrewarmService executor stopped.");

        // Shut down background re-indexing first: it uses Solr, which must still be open at this point.
        logger.info("Shutting down IndexerTools executor...");
        IndexerTools.shutdown();
        logger.info("IndexerTools executor stopped.");

        // Shut down comment notification executor: it uses the DAO, which must still be open.
        logger.info("Shutting down CommentManager notification executor...");
        CommentManager.shutdown();
        logger.info("CommentManager notification executor stopped.");

        // Shut down the task thread pool so no running task can re-open resources
        // that are about to be closed (e.g. the Solr client).
        logger.info("Shutting down REST API job manager...");
        DataManager.getInstance().getRestApiJobManager().shutdown();
        logger.info("REST API job manager stopped.");

        logger.info("Shutting down SocketBean executor...");
        SocketBean.shutdownExecutor();
        logger.info("SocketBean executor stopped.");

        logger.info("Shutting down SearchBean executor...");
        SearchBean.shutdown();
        logger.info("SearchBean executor stopped.");

        logger.info("Shutting down search export executor...");
        SearchResultResource.shutdown();
        logger.info("Search export executor stopped.");

        logger.info("Shutting down UserEndpoint timers...");
        UserEndpoint.shutdown();
        logger.info("UserEndpoint timers stopped.");

        logger.info("Shutting down DAO...");
        try {
            DataManager.getInstance().getDao().shutdown();
            logger.info("DAO stopped.");
        } catch (DAOException e) {
            logger.error("Error stopping DAO", e);
        }

        // Close EhCache. ContentServerCacheManager.close() also shuts down EhCache's static
        // async-flush executor (MappedPageSource.ASYNC_FLUSH_EXECUTOR) so the
        // "MappedByteBufferSource Async Flush Thread" terminates cleanly on undeploy.
        logger.info("Closing content server cache...");
        ContentServerCacheManager.getInstance().close();
        logger.info("Content server cache closed.");

        logger.info("Closing Solr client...");
        try {
            DataManager.getInstance().closeSearchIndex();
            logger.info("Solr client closed.");
            // Http2SolrClient uses Jetty threads (h2sc-*) and HttpClient scheduler threads
            // that do not terminate synchronously on close(). Wait briefly so Tomcat does not
            // report them as memory leaks. The previous implementation granted every single
            // thread its own 5s budget via t.join(5000); with many lingering threads this
            // could accumulate well past systemd's 90s stop timeout and end the shutdown in
            // SIGKILL (observed on 2026-04-17). Enforce an overall budget of 10s instead,
            // distributed fairly across the threads still pending so one stuck thread cannot
            // monopolise the whole window.
            List<Thread> lingering = Thread.getAllStackTraces().keySet().stream()
                    .filter(t -> t.getName().matches("h2sc-.*|HttpClient@[0-9a-f]+-scheduler-.*"))
                    .toList();
            if (!lingering.isEmpty()) {
                logger.info("Waiting up to 10s for {} Http2SolrClient background thread(s) to terminate...", lingering.size());
                long deadline = System.currentTimeMillis() + 10_000L;
                for (int i = 0; i < lingering.size(); i++) {
                    Thread t = lingering.get(i);
                    if (!t.isAlive()) {
                        continue;
                    }
                    long remaining = deadline - System.currentTimeMillis();
                    if (remaining <= 0) {
                        break;
                    }
                    // Spread the remaining budget across the threads still pending; keep a
                    // 100ms floor so the last few threads still get a reasonable chance.
                    long perThread = Math.max(100L, remaining / (lingering.size() - i));
                    try {
                        t.join(perThread);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                long stillAlive = lingering.stream().filter(Thread::isAlive).count();
                if (stillAlive > 0) {
                    logger.warn("{} of {} Http2SolrClient background thread(s) did not terminate within 10s; proceeding with shutdown.",
                            stillAlive, lingering.size());
                } else {
                    logger.info("All {} Http2SolrClient background thread(s) terminated cleanly.", lingering.size());
                }
            }
        } catch (IOException e) {
            logger.error("Error closing Solr client", e);
        }

        logger.info("Shutting down LanguageHelper...");
        DataManager.getInstance().getLanguageHelper().shutdown();
        logger.info("LanguageHelper stopped.");

        logger.info("Shutting down ViewerResourceBundle...");
        ViewerResourceBundle.shutdown();
        logger.info("ViewerResourceBundle stopped.");

        Enumeration<Driver> drivers = DriverManager.getDrivers();
        while (drivers.hasMoreElements()) {
            try {
                DriverManager.deregisterDriver(drivers.nextElement());
            } catch (SQLException e) {
                logger.error("Error deregistering JDBC driver", e);
            }
        }

        // Without log4j-jakarta-web nothing stops the LoggerContext on undeploy, so its scheduler threads
        // (Log4j2-TF-*-Scheduled-*) would outlive the webapp. Must stay last: logging after this is dropped.
        LogManager.shutdown();
    }
}
