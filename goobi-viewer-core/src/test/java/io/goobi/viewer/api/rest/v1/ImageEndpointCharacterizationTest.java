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
package io.goobi.viewer.api.rest.v1;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import org.glassfish.jersey.server.model.Resource;
import org.glassfish.jersey.server.model.ResourceMethod;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.goobi.viewer.api.rest.v1.authentication.UserAvatarResource;
import io.goobi.viewer.api.rest.v1.cms.CMSMediaImageResource;
import io.goobi.viewer.api.rest.v1.media.ExternalImageResource;
import io.goobi.viewer.api.rest.v1.media.TempMediaImageResource;
import io.goobi.viewer.api.rest.v1.records.media.RecordsFilesImageResource;

/**
 * Characterizes the endpoints Jersey derives for the v1 image resources, so that refactorings of their class hierarchy are detectable.
 */
class ImageEndpointCharacterizationTest {

    static Stream<Class<?>> imageResources() {
        return Stream.of(RecordsFilesImageResource.class, ExternalImageResource.class, CMSMediaImageResource.class,
                TempMediaImageResource.class, UserAvatarResource.class);
    }

    /**
     * Pins the endpoints Jersey derives for each image resource: path, HTTP method, name bindings and produced media types.
     */
    @ParameterizedTest
    @MethodSource("imageResources")
    void imageResources_shouldExposeTheRecordedEndpoints(Class<?> resourceClass) throws IOException {
        List<String> actual = new ArrayList<>();
        collect(Resource.from(resourceClass), "", actual);
        Collections.sort(actual);
        assertEquals(expected(resourceClass), actual, String.join("\n", actual));
    }

    private static void collect(Resource resource, String prefix, List<String> out) {
        String path = prefix + (resource.getPath() == null ? "" : resource.getPath());
        for (ResourceMethod m : resource.getResourceMethods()) {
            out.add(m.getHttpMethod() + " " + path + " " + m.getNameBindings().stream().map(Class::getSimpleName).sorted().toList() + " "
                    + m.getProducedTypes());
        }
        resource.getChildResources().forEach(child -> collect(child, path, out));
    }

    private static List<String> expected(Class<?> resourceClass) throws IOException {
        return Files.readAllLines(Path.of("src/test/resources/characterization/v1-" + resourceClass.getSimpleName() + ".txt"));
    }
}
