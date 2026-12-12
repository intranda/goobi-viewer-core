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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;

/**
 * Guards the production sources against dependencies on the content server REST layer and keeps the split between unit and
 * integration tests.
 */
class ArchitectureTest {

    /**
     * Guards against new dependencies on the content server REST layer and its JAX-RS bound helpers.
     */
    @Test
    void sources_shouldNotUseTheContentServerRestLayer() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            List<Path> offenders = files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        return readSource(p).contains("de.unigoettingen.sub.commons.contentlib.servlet.rest.");
                    })
                    .toList();
            assertEquals(List.of(), offenders);
        }
    }

    /**
     * Requires every test class that depends on the Solr test index or the test database to be named {@code *IT}, so that Failsafe runs it
     * and Surefire, which runs the {@code *Test} classes, does not.
     */
    @Test
    void testClasses_shouldBeNamedITIfTheyUseTheTestContainers() throws IOException {
        List<Class<?>> containerBases = List.of(AbstractSolrEnabledTest.class, AbstractDatabaseEnabledTest.class,
                AbstractRestApiTest.class, io.goobi.viewer.api.rest.v2.AbstractRestApiTest.class);
        Path testClasses = Path.of("target/test-classes");
        try (Stream<Path> files = Files.walk(testClasses)) {
            List<String> offenders = files.map(p -> testClasses.relativize(p).toString())
                    .filter(name -> name.endsWith(".class") && !name.contains("$"))
                    .map(name -> name.substring(0, name.length() - ".class".length()).replace('/', '.'))
                    .filter(name -> name.endsWith("Test"))
                    .filter(name -> {
                        Class<?> clazz = loadClass(name);
                        return !Modifier.isAbstract(clazz.getModifiers()) && containerBases.stream().anyMatch(b -> b.isAssignableFrom(clazz));
                    })
                    .sorted()
                    .toList();
            assertEquals(List.of(), offenders);
        }
    }

    /**
     * Requires that the production sources reach the search index through {@code IndexAccess}. The files that still access it directly are
     * listed in {@code architecture/direct-index-access-exceptions.txt}; the list must match exactly, so it can only shrink.
     */
    @Test
    void sources_shouldAccessTheIndexOnlyThroughIndexAccess() throws IOException {
        Path sourceRoot = Path.of("src/main/java");
        Pattern directAccess = Pattern.compile("getSearchIndex\\(\\)|\\bSolrSearchIndex\\b");
        List<String> offenders;
        try (Stream<Path> files = Files.walk(sourceRoot)) {
            offenders = files.filter(p -> p.toString().endsWith(".java"))
                    .map(p -> sourceRoot.relativize(p).toString().replace('\\', '/'))
                    .filter(name -> !name.startsWith("io/goobi/viewer/solr/") && !name.equals("io/goobi/viewer/controller/DataManager.java"))
                    .filter(name -> directAccess.matcher(readSource(sourceRoot.resolve(name))).find())
                    .sorted()
                    .toList();
        }
        List<String> exceptions;
        try (InputStream in = ArchitectureTest.class.getResourceAsStream("/architecture/direct-index-access-exceptions.txt")) {
            exceptions = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .sorted()
                    .toList();
        }
        assertEquals(exceptions, offenders,
                "Access the search index through io.goobi.viewer.solr.access.IndexAccess instead of getSearchIndex()/SolrSearchIndex. "
                        + "Files that no longer access the index directly must be removed from "
                        + "src/test/resources/architecture/direct-index-access-exceptions.txt; new files must not be added to it.");
    }

    private static Class<?> loadClass(String name) {
        try {
            return Class.forName(name, false, ArchitectureTest.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String readSource(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
