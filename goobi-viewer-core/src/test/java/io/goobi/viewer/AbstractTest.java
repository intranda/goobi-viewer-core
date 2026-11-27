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

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.parallel.ResourceLock;

import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfiguration;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.RestApiManager;

/**
 * JUnit test classes that extend this class will have test-specific logging and config configurations.
 * <p>
 * The {@code DataManager} singleton is shared JVM-wide, so all subclasses hold the "DataManager" resource lock and are never run concurrently with
 * each other under JUnit parallel execution.
 */
@ResourceLock("DataManager")
public abstract class AbstractTest {

    protected static final String PI_KLEIUNIV = "PPN517154005";

    public static final String TEST_CONFIG_PATH = new File("src/test/resources/config_viewer.test.xml").getAbsolutePath();
    public static final String TEST_LOG_CONFIG_PATH = new File("src/test/resources/log4j2.test.xml").getAbsolutePath();

    @BeforeAll
    public static void setUpClass() throws Exception {
        System.setProperty("log4j.configurationFile", TEST_LOG_CONFIG_PATH);
        DataManager.getInstance().injectConfiguration(new Configuration(TEST_CONFIG_PATH));

        installContentServerConfiguration(Path.of("src/test/resources/config_contentServer.xml"));

        //init rest urls
        ApiUrls dataUrls = new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl());
        ApiUrls contentUrls = new ApiUrls(DataManager.getInstance().getConfiguration().getIIIFApiUrl());
        DataManager.getInstance().setRestApiManager(new RestApiManager());
    }

    /**
     * Builds a configuration from a file and a footer file and installs it.
     *
     * @param path path of a config_contentServer.xml
     * @param footerPath path of a config_imageFooter.xml
     * @return the installed configuration
     * @throws IOException
     */
    public static ContentServerConfiguration install(String path, String footerPath) throws IOException {
        return ContentServerConfiguration.fromFiles(Path.of(path), Path.of(footerPath));
    }

    /**
     * Builds the content server configuration from the ICS defaults with the given file as the layer above them, the way the viewer builds it from
     * its packaged file, and installs it in ICS.
     *
     * @param layer the file standing in for the packaged {@code config_contentServer.xml}
     * @return the installed configuration
     * @throws IOException if the file cannot be read
     */
    public static ContentServerConfiguration installContentServerConfiguration(Path layer) throws IOException {

        ContentServerConfiguration config = ContentServerConfiguration.fromFiles(layer, null);
        ContentServerConfiguration.install(config);
        return config;

    }

    @BeforeEach
    public void setUp() throws Exception {
        DataManager.getInstance().injectConfiguration(new Configuration(TEST_CONFIG_PATH));
    }

}
