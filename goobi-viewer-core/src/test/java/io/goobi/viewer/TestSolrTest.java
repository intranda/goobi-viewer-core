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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;

import org.apache.commons.configuration2.builder.fluent.Configurations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
        // The unpack step is skipped together with the tests, which are skipped by default
        assertTrue(e.getMessage().contains("-DskipTests=false"), e.getMessage());
    }

    /**
     * @see TestSolr#START_COMMAND
     * @verifies start the test data version pinned in the pom
     */
    @Test
    void startCommand_shouldStartTheTestDataVersionPinnedInThePom() {
        assertTrue(TestSolr.START_COMMAND.contains("TEST_DATA_VERSION=$(mvn -q help:evaluate -Dexpression=test-data.version -DforceStdout -N)"),
                TestSolr.START_COMMAND);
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
     * @see TestSolr#writeConfig(Path,Path)
     * @verifies replace the target instead of rewriting it in place
     */
    @Test
    void writeConfig_shouldReplaceTheTargetInsteadOfRewritingItInPlace(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("source.xml");
        Files.writeString(source, "<config><urls><solr>http://localhost:18983/solr/current</solr></urls></config>", StandardCharsets.UTF_8);
        Path target = dir.resolve("config.xml");
        Files.writeString(target, "old", StandardCharsets.UTF_8);
        // A second name for the old file: a reader that opened the old file keeps reading complete old content
        Path reader = Files.createLink(dir.resolve("reader.xml"), target);

        TestSolr.writeConfig(source, target);

        assertEquals("old", Files.readString(reader, StandardCharsets.UTF_8));
        assertTrue(Files.readString(target, StandardCharsets.UTF_8).contains("<solr>"));
    }

    /**
     * @see TestSolr#writeConfig(Path,Path)
     * @verifies leave an unchanged target untouched
     */
    @Test
    void writeConfig_shouldLeaveAnUnchangedTargetUntouched(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("source.xml");
        Files.writeString(source, "<config><urls><solr>http://localhost:18983/solr/current</solr></urls></config>", StandardCharsets.UTF_8);
        Path target = TestSolr.writeConfig(source, dir.resolve("config.xml"));
        FileTime old = FileTime.fromMillis(0);
        Files.setLastModifiedTime(target, old);

        TestSolr.writeConfig(source, target);

        // A new modification time makes running test forks reload the configuration and lose their overridden values
        assertEquals(old, Files.getLastModifiedTime(target));
    }

    /**
     * @see TestSolr#testConfigPath(String)
     * @verifies name the copy so that only an empty local configuration applies to it
     */
    @ParameterizedTest
    @ValueSource(strings = { "config_viewer.test.xml", "config_viewer_no_local_access.test.xml" })
    void testConfigPath_shouldNameTheCopySoThatOnlyAnEmptyLocalConfigurationAppliesToIt(String name) throws Exception {
        Path copy = Paths.get(TestSolr.testConfigPath(name));
        assertTrue(Files.isRegularFile(copy));
        // The viewer looks for a local configuration under the copy's name in the config folder and logs an error for every instance without
        Path local = Paths.get("src/test/resources").resolve(copy.getFileName());
        assertTrue(Files.isRegularFile(local), local.toString());
        assertTrue(new Configurations().xml(local.toFile()).isEmpty(), local.toString());
    }
}
