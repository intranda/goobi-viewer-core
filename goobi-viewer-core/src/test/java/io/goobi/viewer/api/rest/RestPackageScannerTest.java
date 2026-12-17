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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;

import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.scannerfixtures.AnnotatedResource;
import io.goobi.viewer.api.rest.scannerfixtures.PlainClass;

class RestPackageScannerTest {

    private static final String FIXTURES = "io.goobi.viewer.api.rest.scannerfixtures";

    /**
     * @see RestPackageScanner#registerPackages(ResourceConfig, String...)
     * @verifies register the same classes as jersey package scanning
     */
    @Test
    void registerPackages_shouldRegisterTheSameClassesAsJerseyPackageScanning() {
        String[] packages = { "io.goobi.viewer.api.rest.v1", "io.goobi.viewer.api.rest.v2", "io.goobi.viewer.api.rest.filters",
                "io.goobi.viewer.api.rest.exceptions", "io.goobi.viewer.api.rest.media", "io.swagger", FIXTURES };
        ResourceConfig jersey = new ResourceConfig();
        for (String pkg : packages) {
            jersey.packages(true, pkg);
        }
        ResourceConfig scanned = new ResourceConfig();
        RestPackageScanner.registerPackages(scanned, packages);

        Set<String> expected = names(jersey.getClasses());
        assertTrue(expected.size() > 50, "Jersey found only " + expected.size() + " classes");
        assertEquals(expected, names(scanned.getClasses()));
    }

    /**
     * @see RestPackageScanner#findClasses(ClassLoader, String)
     * @verifies find annotated classes in directories and jar files
     */
    @Test
    void findClasses_shouldFindAnnotatedClassesInDirectoriesAndJarFiles() throws Exception {
        ClassLoader cl = getClass().getClassLoader();
        assertTrue(RestPackageScanner.findClasses(cl, FIXTURES).contains(AnnotatedResource.class));
        assertTrue(RestPackageScanner.findClasses(cl, FIXTURES).contains(AnnotatedResource.NestedProvider.class));
        // Swagger's OpenApiResource is packaged in a JAR
        assertTrue(names(RestPackageScanner.findClasses(cl, "io.swagger.v3.jaxrs2"))
                .contains("io.swagger.v3.jaxrs2.integration.resources.OpenApiResource"));
    }

    /**
     * @see RestPackageScanner#findClasses(ClassLoader, String)
     * @verifies skip classes without jax-rs annotation
     */
    @Test
    void findClasses_shouldSkipClassesWithoutJaxrsAnnotation() throws Exception {
        assertFalse(RestPackageScanner.findClasses(getClass().getClassLoader(), FIXTURES).contains(PlainClass.class));
    }

    /**
     * @see RestPackageScanner#findClasses(ClassLoader, String)
     * @verifies skip non static member classes
     */
    @Test
    void findClasses_shouldSkipNonStaticMemberClasses() throws Exception {
        Set<String> found = names(RestPackageScanner.findClasses(getClass().getClassLoader(), FIXTURES));
        assertEquals(Set.of(AnnotatedResource.class.getName(), AnnotatedResource.NestedProvider.class.getName()), found);
    }

    /**
     * @see RestPackageScanner#findClasses(ClassLoader, String)
     * @verifies return empty set for unknown package
     */
    @Test
    void findClasses_shouldReturnEmptySetForUnknownPackage() throws Exception {
        assertTrue(RestPackageScanner.findClasses(getClass().getClassLoader(), "io.goobi.viewer.nonexistent").isEmpty());
    }

    private static Set<String> names(Set<Class<?>> classes) {
        Set<String> result = new TreeSet<>();
        classes.forEach(c -> result.add(c.getName()));
        return result;
    }
}
