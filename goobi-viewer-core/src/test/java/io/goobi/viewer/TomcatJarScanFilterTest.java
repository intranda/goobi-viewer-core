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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.apache.commons.io.FilenameUtils;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.controller.XmlTools;

/**
 * Checks the JarScanFilter in the shipped Tomcat context.xml against the runtime dependencies of viewer-core.
 *
 * <p>Tomcat registers servlets, filters, listeners, WebSocket endpoints, JAX-RS resources and JSF artifacts only from scanned JARs. Because
 * the web fragments declare a relative ordering, it also loads ServletContainerInitializers only from scanned JARs. A dependency outside
 * the allowlist that contributes any of these loses its contribution at runtime without any error during startup.
 *
 * <p>Only the runtime dependencies of viewer-core are checked. Dependencies added by viewer-connector, viewer modules or themes are not
 * covered.
 */
class TomcatJarScanFilterTest {

    private static final Path CONTEXT_XML = Paths.get("../goobi-viewer-config/install/etc/tomcat10/context.xml");
    private static final Path RUNTIME_CLASSPATH = Paths.get("target/runtime-classpath.txt");

    private static final String SCI_SERVICE = "META-INF/services/jakarta.servlet.ServletContainerInitializer";
    private static final String WEB_FRAGMENT = "META-INF/web-fragment.xml";
    private static final String META_INF_RESOURCES = "META-INF/resources/";
    private static final String MULTI_RELEASE_PREFIX = "META-INF/versions/";

    /** Classes inside these packages define the scanned annotations and types and contribute nothing themselves. */
    private static final List<String> API_PACKAGES = List.of("jakarta/servlet/", "jakarta/websocket/", "jakarta/ws/rs/", "jakarta/faces/");

    /**
     * Byte sequences in class files that make a class relevant to Tomcat or to one of the ServletContainerInitializers: servlet annotations,
     * WebSocket endpoints, JAX-RS resources and applications, and any use of the JSF API (Mojarra handles annotated classes as well as
     * subclasses of UIComponent, Converter, Validator, Renderer and others).
     */
    private static final List<byte[]> CLASS_MARKERS = List.of(
            "Ljakarta/servlet/annotation/",
            "Ljakarta/websocket/server/ServerEndpoint;",
            "jakarta/websocket/Endpoint",
            "jakarta/websocket/server/ServerApplicationConfig",
            "Ljakarta/ws/rs/Path;",
            "Ljakarta/ws/rs/ext/Provider;",
            "Ljakarta/ws/rs/ApplicationPath;",
            "jakarta/ws/rs/core/Application",
            "jakarta/faces/")
            .stream()
            .map(s -> s.getBytes(StandardCharsets.US_ASCII))
            .toList();

    /**
     * @verifies list every runtime JAR that contributes to Tomcat scanning
     */
    @Test
    void jarScanFilter_shouldListEveryRuntimeJarThatContributesToTomcatScanning() throws IOException, JDOMException {
        List<String> patterns = splitPatterns(getJarScanFilter().getAttributeValue("pluggabilityScan"));
        List<Path> jars = readRuntimeJars();
        assertFalse(jars.isEmpty(), "No runtime JARs found in " + RUNTIME_CLASSPATH);

        List<String> violations = new ArrayList<>();
        for (Path jar : jars) {
            String name = jar.getFileName().toString();
            if (patterns.stream().noneMatch(p -> FilenameUtils.wildcardMatch(name, p))) {
                Set<String> found = findScanRelevantContent(jar);
                if (!found.isEmpty()) {
                    violations.add(name + " " + found);
                }
            }
        }
        assertTrue(violations.isEmpty(), "These runtime JARs must be scanned by Tomcat; add them to pluggabilityScan and tldScan in " + CONTEXT_XML
                + ": " + violations);
    }

    /**
     * @verifies use identical pluggability and tld scan lists
     */
    @Test
    void jarScanFilter_shouldUseIdenticalPluggabilityAndTldScanLists() throws IOException, JDOMException {
        Element filter = getJarScanFilter();
        assertEquals("false", filter.getAttributeValue("defaultPluggabilityScan"));
        assertEquals("false", filter.getAttributeValue("defaultTldScan"));
        assertEquals(splitPatterns(filter.getAttributeValue("pluggabilityScan")), splitPatterns(filter.getAttributeValue("tldScan")));
    }

    /**
     * @verifies report jakarta faces as scan relevant
     */
    @Test
    void findScanRelevantContent_shouldReportJakartaFacesAsScanRelevant() throws IOException {
        Path faces = readRuntimeJars().stream()
                .filter(p -> p.getFileName().toString().startsWith("jakarta.faces-"))
                .findFirst()
                .orElse(null);
        assertNotNull(faces, "jakarta.faces not found in " + RUNTIME_CLASSPATH);
        Set<String> found = findScanRelevantContent(faces);
        assertTrue(found.contains(SCI_SERVICE), found.toString());
        assertTrue(found.contains(META_INF_RESOURCES), found.toString());
        assertTrue(found.stream().anyMatch(s -> s.startsWith("class ")), found.toString());
    }

    private static Element getJarScanFilter() throws IOException, JDOMException {
        Element jarScanner = XmlTools.readXmlFile(CONTEXT_XML).getRootElement().getChild("JarScanner");
        assertNotNull(jarScanner, "No JarScanner in " + CONTEXT_XML);
        Element filter = jarScanner.getChild("JarScanFilter");
        assertNotNull(filter, "No JarScanFilter in " + CONTEXT_XML);
        return filter;
    }

    private static List<String> splitPatterns(String value) {
        assertNotNull(value);
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static List<Path> readRuntimeJars() throws IOException {
        String classpath = Files.readString(RUNTIME_CLASSPATH, StandardCharsets.UTF_8).trim();
        return Arrays.stream(classpath.split(File.pathSeparator))
                .filter(s -> s.endsWith(".jar"))
                .map(Paths::get)
                .toList();
    }

    /**
     * Returns what Tomcat would pick up from the given JAR when scanning it.
     */
    private static Set<String> findScanRelevantContent(Path jar) throws IOException {
        Set<String> found = new TreeSet<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (SCI_SERVICE.equals(name) || WEB_FRAGMENT.equals(name)) {
                    found.add(name);
                } else if (name.startsWith(META_INF_RESOURCES) && !entry.isDirectory()) {
                    found.add(META_INF_RESOURCES);
                } else if (name.startsWith("META-INF/") && name.endsWith(".tld")) {
                    found.add(name);
                } else if (isCandidateClass(name)) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        byte[] bytes = in.readAllBytes();
                        for (byte[] marker : CLASS_MARKERS) {
                            if (indexOf(bytes, marker) >= 0) {
                                found.add("class " + new String(marker, StandardCharsets.US_ASCII));
                            }
                        }
                    }
                }
            }
        }
        return found;
    }

    private static boolean isCandidateClass(String entryName) {
        if (!entryName.endsWith(".class") || entryName.endsWith("module-info.class")) {
            return false;
        }
        String className = entryName;
        if (className.startsWith(MULTI_RELEASE_PREFIX)) {
            // META-INF/versions/<n>/<class path>
            String[] parts = className.split("/", 4);
            className = parts.length == 4 ? parts[3] : className;
        }
        String finalName = className;
        return API_PACKAGES.stream().noneMatch(finalName::startsWith);
    }

    private static int indexOf(byte[] data, byte[] pattern) {
        for (int i = 0; i <= data.length - pattern.length; i++) {
            if (Arrays.equals(data, i, i + pattern.length, pattern, 0, pattern.length)) {
                return i;
            }
        }
        return -1;
    }
}
