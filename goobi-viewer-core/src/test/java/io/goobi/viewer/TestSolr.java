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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.regex.Matcher;

/**
 * Provides the Solr test index and its data folders to the tests.
 *
 * <p>The index is the sidecar container {@code test-solr} (image {@code goobi-viewer-test-solr}, see {@code docker-compose.yml}); its
 * data folders come from the Maven artifact {@code viewer-test-data}, unpacked to {@code target/viewer-test-data}. Surefire can pass
 * other locations as system properties {@code test.solr.url} and {@code test.data.dir}.
 */
public final class TestSolr {

    /** System property that holds the Solr URL. */
    public static final String URL_PROPERTY = "test.solr.url";
    /** System property that holds the folder with the unpacked data repositories. */
    public static final String DATA_PROPERTY = "test.data.dir";
    /**
     * Command that starts the sidecar locally, run from the repository root.
     *
     * @should start the test data version pinned in the pom
     */
    public static final String START_COMMAND =
            "TEST_DATA_VERSION=$(mvn -q help:evaluate -Dexpression=test-data.version -DforceStdout -N)"
                    + " docker compose --profile test up -d --wait test-solr";

    private static final String DEFAULT_URL = "http://localhost:18983/solr/current";
    private static final String DEFAULT_DATA_DIR = "target/viewer-test-data";
    private static final String SOLR_ELEMENT = "<solr>[^<]*</solr>";
    private static final String DATA_REPOSITORIES_HOME_ELEMENT = "<dataRepositoriesHome>[^<]*</dataRepositoriesHome>";
    // The viewer loads <configFolder>/<file name> as local configuration on top of the given file, so a copy under the original name
    // would be overridden by the unchanged file in src/test/resources; the prefixed names have empty local configurations there
    private static final String COPY_PREFIX = "sidecar-";

    private TestSolr() {
    }

    /**
     * Returns the URL of the Solr test index.
     *
     * @return value of {@code test.solr.url}, or {@code http://localhost:18983/solr/current}
     * @should return default when property not set
     * @should return property value when set
     */
    public static String url() {
        return System.getProperty(URL_PROPERTY, DEFAULT_URL);
    }

    /**
     * Returns the folder that holds the data repositories of the test records.
     *
     * @return absolute path from {@code test.data.dir}, or {@code target/viewer-test-data}
     * @should default to unpacked test data under target
     */
    public static Path dataDir() {
        return Paths.get(System.getProperty(DATA_PROPERTY, DEFAULT_DATA_DIR)).toAbsolutePath();
    }

    /**
     * Checks that the data folders of the test records are there.
     *
     * @throws IllegalStateException if {@link #dataDir()} is not a directory
     * @should throw with maven hint when folder missing
     */
    public static void assertDataDir() {
        if (!Files.isDirectory(dataDir())) {
            throw new IllegalStateException(
                    "Test data not found at " + dataDir() + ". Run: mvn generate-test-resources -pl goobi-viewer-core -DskipTests=false");
        }
    }

    /**
     * Returns the test configuration {@code config_viewer.test.xml} with Solr URL and data folders of the test index.
     *
     * @return absolute path of the written copy
     */
    public static String testConfigPath() {
        return testConfigPath("config_viewer.test.xml");
    }

    /**
     * Writes a copy of a test configuration from {@code src/test/resources} with Solr URL and data folders of the test index.
     *
     * <p>A file instead of an in-memory override, because the configuration reloads itself from its file and several tests create their
     * own instances from the path.
     *
     * @param name file name in {@code src/test/resources}
     * @return absolute path of the written copy
     * @should name the copy so that only an empty local configuration applies to it
     */
    public static String testConfigPath(String name) {
        try {
            return writeConfig(Paths.get("src/test/resources", name), Paths.get("target/test-config", COPY_PREFIX + name))
                    .toAbsolutePath()
                    .toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Copies a viewer configuration and sets its Solr URL to {@link #url()} and its data repositories home to {@link #dataDir()}.
     *
     * @param source configuration to copy
     * @param target file to write
     * @return target
     * @throws IOException if reading or writing fails
     * @should replace solr url and data repositories home
     * @should replace the target instead of rewriting it in place
     * @should leave an unchanged target untouched
     */
    static Path writeConfig(Path source, Path target) throws IOException {
        String content = Files.readString(source, StandardCharsets.UTF_8)
                .replaceAll(SOLR_ELEMENT, Matcher.quoteReplacement("<solr>" + url() + "</solr>"))
                .replaceAll(DATA_REPOSITORIES_HOME_ELEMENT,
                        Matcher.quoteReplacement("<dataRepositoriesHome>" + dataDir().toString() + "/</dataRepositoriesHome>"));
        // A new modification time makes the configuration of running test forks reload and drop their overridden values
        if (Files.isRegularFile(target) && content.equals(Files.readString(target, StandardCharsets.UTF_8))) {
            return target;
        }
        Path dir = Files.createDirectories(target.toAbsolutePath().getParent());
        // Every test fork writes the same copy while others may be reading it; a rename never exposes a half-written file
        Path temp = Files.createTempFile(dir, target.getFileName().toString(), ".tmp");
        Files.writeString(temp, content, StandardCharsets.UTF_8);
        return Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
