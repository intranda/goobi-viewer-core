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
package io.goobi.viewer.api.rest;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.glassfish.jersey.server.ResourceConfig;

import jakarta.ws.rs.ext.Provider;

/**
 * Finds JAX-RS resource and provider classes in packages, like {@link ResourceConfig#packages(boolean, String...)}.
 *
 * <p>Jersey's own scanner reads a JAR sequentially and inflates every entry. viewer-core ships thousands of static resources, so each
 * scanned package costs a full pass over the whole JAR and adds seconds to the application start. This scanner reads only the JAR's
 * central directory and loads the candidate classes without initializing them.
 */
public final class RestPackageScanner {

    private static final Logger logger = LogManager.getLogger(RestPackageScanner.class);

    private static final String CLASS_SUFFIX = ".class";

    private RestPackageScanner() {
    }

    /**
     * Registers all JAX-RS resource and provider classes of the given packages and their subpackages with the given configuration.
     *
     * <p>A package located somewhere other than a JAR file or a directory is handed to Jersey's own package scanning.
     *
     * @param config Jersey configuration to register the classes with
     * @param packages package names
     * @should register the same classes as jersey package scanning
     */
    public static void registerPackages(ResourceConfig config, String... packages) {
        ClassLoader classLoader = config.getClassLoader();
        for (String pkg : packages) {
            try {
                config.registerClasses(findClasses(classLoader, pkg));
            } catch (IOException | URISyntaxException e) {
                logger.warn("Falling back to Jersey package scanning for {}: {}", pkg, e.toString());
                config.packages(true, pkg);
            }
        }
    }

    /**
     * Returns all public top-level or public static member classes annotated with {@link jakarta.ws.rs.Path} or {@link Provider} in the
     * given package and its subpackages.
     *
     * @param classLoader class loader that sees the package
     * @param pkg package name
     * @return matching classes, sorted by name
     * @throws IOException if the package resources cannot be read or are not located in a JAR file or a directory
     * @throws URISyntaxException if a package resource URL cannot be converted to a path
     * @should find annotated classes in directories and jar files
     * @should skip classes without jax-rs annotation
     * @should skip non static member classes
     * @should return empty set for unknown package
     */
    public static Set<Class<?>> findClasses(ClassLoader classLoader, String pkg) throws IOException, URISyntaxException {
        String prefix = pkg.replace('.', '/') + "/";
        Set<String> classNames = new TreeSet<>();
        Enumeration<URL> urls = classLoader.getResources(prefix.substring(0, prefix.length() - 1));
        while (urls.hasMoreElements()) {
            collectClassNames(urls.nextElement(), prefix, classNames);
        }
        Set<Class<?>> result = new TreeSet<>(Comparator.comparing(Class::getName));
        for (String name : classNames) {
            try {
                Class<?> clazz = Class.forName(name, false, classLoader);
                if (isRegistrable(clazz)) {
                    result.add(clazz);
                }
            } catch (ClassNotFoundException | LinkageError e) {
                logger.debug("Skipping {}: {}", name, e.toString());
            }
        }
        return result;
    }

    private static boolean isRegistrable(Class<?> clazz) {
        int modifiers = clazz.getModifiers();
        if (!Modifier.isPublic(modifiers) || (clazz.isMemberClass() && !Modifier.isStatic(modifiers))) {
            return false;
        }
        return clazz.isAnnotationPresent(jakarta.ws.rs.Path.class) || clazz.isAnnotationPresent(Provider.class);
    }

    private static void collectClassNames(URL url, String prefix, Set<String> classNames) throws IOException, URISyntaxException {
        switch (url.getProtocol()) {
            case "jar":
                JarURLConnection connection = (JarURLConnection) url.openConnection();
                try (JarFile jar = new JarFile(Paths.get(connection.getJarFileURL().toURI()).toFile())) {
                    Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        addIfClass(entries.nextElement().getName(), prefix, classNames);
                    }
                }
                break;
            case "file":
                Path dir = Paths.get(url.toURI());
                try (Stream<Path> files = Files.walk(dir)) {
                    files.filter(Files::isRegularFile)
                            .forEach(p -> addIfClass(prefix + dir.relativize(p).toString().replace('\\', '/'), prefix, classNames));
                }
                break;
            default:
                throw new IOException("Unsupported URL protocol: " + url);
        }
    }

    private static void addIfClass(String entryName, String prefix, Set<String> classNames) {
        if (entryName.startsWith(prefix) && entryName.endsWith(CLASS_SUFFIX) && !entryName.endsWith("module-info.class")
                && !entryName.endsWith("package-info.class")) {
            classNames.add(entryName.substring(0, entryName.length() - CLASS_SUFFIX.length()).replace('/', '.'));
        }
    }
}
