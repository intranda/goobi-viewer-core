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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfiguration;

class ContextListenerTest {

    @TempDir
    Path classpath;

    @TempDir
    Path configFolder;

    /**
     * @verifies layer the file in the configuration folder on top of the packaged file
     */
    @Test
    void createContentServerConfigLoader_shouldLayerTheFileInTheConfigurationFolderOnTopOfThePackagedFile() throws IOException {
        write(classpath.resolve(ContextListener.CONTENT_SERVER_CONFIG_FILE),
                "<defaultResolution value=\"300\"/><defaultRepositoryPathMets value=\"/packaged/mets/\"/>");
        write(configFolder.resolve(ContextListener.CONTENT_SERVER_CONFIG_FILE), "<defaultResolution value=\"777\"/>");

        ContentServerConfiguration config = load();

        assertEquals(777, config.getDefaultResolution());
        assertEquals("/packaged/mets/", config.getRepositoryPathMets());
    }

    /**
     * @verifies use the packaged file if the configuration folder has none
     */
    @Test
    void createContentServerConfigLoader_shouldUseThePackagedFileIfTheConfigurationFolderHasNone() throws IOException {
        write(classpath.resolve(ContextListener.CONTENT_SERVER_CONFIG_FILE), "<defaultResolution value=\"300\"/>");

        assertEquals(300, load().getDefaultResolution());
    }

    /**
     * @verifies read the image footers from the configuration folder
     */
    @Test
    void createContentServerConfigLoader_shouldReadTheImageFootersFromTheConfigurationFolder() throws IOException {
        Files.copy(Path.of("../goobi-viewer-config/install/config/config_imageFooter.xml"),
                configFolder.resolve(ContextListener.IMAGE_FOOTER_CONFIG_FILE));

        assertTrue(load().getWatermarkConfiguration("example_deactivated").isPresent());
    }

    /**
     * A packaged file with errors would stop every viewer from starting.
     *
     * @verifies accept the packaged file of goobi-viewer-config
     */
    @Test
    void createContentServerConfigLoader_shouldAcceptThePackagedFileOfGoobiViewerConfig() throws IOException {
        Files.copy(Path.of("../goobi-viewer-config/src/main/resources", ContextListener.CONTENT_SERVER_CONFIG_FILE),
                classpath.resolve(ContextListener.CONTENT_SERVER_CONFIG_FILE));

        assertDoesNotThrow(this::load);
    }

    private ContentServerConfiguration load() throws IOException {
        try (URLClassLoader loader = new URLClassLoader(new URL[] { classpath.toUri().toURL() }, null)) {
            return ContextListener.createContentServerConfigLoader(loader, configFolder + "/").load();
        }
    }

    private static void write(Path file, String body) throws IOException {
        Files.writeString(file, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<config>" + body + "</config>\n");
    }
}
