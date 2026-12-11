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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class TestSolrTest {

    private String previousUrl;
    private String previousDataDir;

    @BeforeEach
    void setUp() {
        previousUrl = System.getProperty(TestSolr.URL_PROPERTY);
        previousDataDir = System.getProperty(TestSolr.DATA_PROPERTY);
    }

    @AfterEach
    void tearDown() {
        // Restore instead of clear: later test classes in this JVM read the values passed by Surefire
        restore(TestSolr.URL_PROPERTY, previousUrl);
        restore(TestSolr.DATA_PROPERTY, previousDataDir);
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    /**
     * @see TestSolr#url()
     * @verifies return default when property not set
     */
    @Test
    void url_shouldReturnDefaultWhenPropertyNotSet() {
        System.clearProperty(TestSolr.URL_PROPERTY);
        assertEquals("http://localhost:18983/solr/current", TestSolr.url());
    }

    /**
     * @see TestSolr#url()
     * @verifies return property value when set
     */
    @Test
    void url_shouldReturnPropertyValueWhenSet() {
        System.setProperty(TestSolr.URL_PROPERTY, "http://test-solr:8983/solr/current");
        assertEquals("http://test-solr:8983/solr/current", TestSolr.url());
    }

    /**
     * @see TestSolr#dataDir()
     * @verifies default to unpacked test data under target
     */
    @Test
    void dataDir_shouldDefaultToUnpackedTestDataUnderTarget() {
        System.clearProperty(TestSolr.DATA_PROPERTY);
        assertEquals(Paths.get("target/viewer-test-data").toAbsolutePath(), TestSolr.dataDir());
    }

    /**
     * @see TestSolr#assertDataDir()
     * @verifies throw with maven hint when folder missing
     */
    @Test
    void assertDataDir_shouldThrowWithMavenHintWhenFolderMissing(@TempDir Path dir) {
        System.setProperty(TestSolr.DATA_PROPERTY, dir.resolve("missing").toString());
        IllegalStateException e = assertThrows(IllegalStateException.class, TestSolr::assertDataDir);
        assertTrue(e.getMessage().contains("mvn generate-test-resources"), e.getMessage());
    }

    /**
     * @see TestSolr#writeConfig(Path,Path)
     * @verifies replace solr url and data repositories home
     */
    @Test
    void writeConfig_shouldReplaceSolrUrlAndDataRepositoriesHome(@TempDir Path dir) throws Exception {
        System.setProperty(TestSolr.URL_PROPERTY, "http://test-solr:8983/solr/current");
        System.setProperty(TestSolr.DATA_PROPERTY, "/data");
        Path source = dir.resolve("source.xml");
        Files.writeString(source, """
                <config>
                    <dataRepositoriesHome>src/test/resources/data/viewer/data/
                    </dataRepositoriesHome>
                    <urls>
                        <solr>http://localhost:18983/solr/current</solr>
                        <rest>http://localhost:8080/viewer/api/v1/</rest>
                    </urls>
                </config>
                """, StandardCharsets.UTF_8);

        Path written = TestSolr.writeConfig(source, dir.resolve("out/config.xml"));

        assertEquals("""
                <config>
                    <dataRepositoriesHome>/data/</dataRepositoriesHome>
                    <urls>
                        <solr>http://test-solr:8983/solr/current</solr>
                        <rest>http://localhost:8080/viewer/api/v1/</rest>
                    </urls>
                </config>
                """, Files.readString(written, StandardCharsets.UTF_8));
    }

    /**
     * @see TestSolr#testConfigPath(String)
     * @verifies name the copy so that no local configuration overrides it
     */
    @Test
    void testConfigPath_shouldNameTheCopySoThatNoLocalConfigurationOverridesIt() {
        Path copy = Paths.get(TestSolr.testConfigPath("config_viewer.test.xml"));
        assertTrue(Files.isRegularFile(copy));
        assertFalse(Files.exists(Paths.get("src/test/resources").resolve(copy.getFileName())), copy.getFileName().toString());
    }
}
