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
package io.goobi.viewer.api.rest.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import jakarta.ws.rs.container.ResourceInfo;

class MediaFileBindingsTest {

    interface BoundInterface {
        @MediaFileBinding(kind = MediaFileKind.PAGE_PDF)
        void fromInterface();
    }

    static class BaseResource {
        @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
        public void image() {
            // test resource
        }

        public void unbound() {
            // test resource
        }
    }

    static class OverridingResource extends BaseResource implements BoundInterface {
        @Override
        public void image() {
            // overrides without own annotation
        }

        @Override
        public void fromInterface() {
            // implements without own annotation
        }

        @MediaFileBinding(kind = MediaFileKind.PLAINTEXT, param = "own")
        public void own() {
            // test resource
        }
    }

    @MediaFileBinding(kind = MediaFileKind.ALTO)
    static class BoundResource {
        @MediaFileBinding(kind = MediaFileKind.PLAINTEXT)
        public void bound() {
            // test resource
        }

        public void unbound() {
            // test resource
        }
    }

    static class BoundSubResource extends BoundResource {
        public void sub() {
            // test resource
        }
    }

    private static Optional<MediaFileBinding> find(Class<?> resourceClass, String methodName) throws NoSuchMethodException {
        ResourceInfo resourceInfo = Mockito.mock(ResourceInfo.class);
        Method method = resourceClass.getMethod(methodName);
        Mockito.when(resourceInfo.getResourceMethod()).thenReturn(method);
        Mockito.doReturn(resourceClass).when(resourceInfo).getResourceClass();
        return MediaFileBindings.find(resourceInfo);
    }

    /**
     * @see MediaFileBindings#find(ResourceInfo)
     * @verifies find binding of method
     */
    @Test
    void find_shouldFindBindingOfMethod() throws NoSuchMethodException {
        assertEquals(MediaFileKind.PLAINTEXT, find(OverridingResource.class, "own").orElseThrow().kind());
        assertEquals("own", find(OverridingResource.class, "own").orElseThrow().param());
        assertEquals(MediaFileKind.PAGE_IMAGE, find(BaseResource.class, "image").orElseThrow().kind());
    }

    /**
     * @see MediaFileBindings#find(ResourceInfo)
     * @verifies find binding of overridden method
     */
    @Test
    void find_shouldFindBindingOfOverriddenMethod() throws NoSuchMethodException {
        assertEquals(MediaFileKind.PAGE_IMAGE, find(OverridingResource.class, "image").orElseThrow().kind());
        assertEquals(MediaFileKind.PAGE_PDF, find(OverridingResource.class, "fromInterface").orElseThrow().kind());
        assertEquals(MediaFileKind.PAGE_IMAGE, MediaFileBindings.find(OverridingResource.class.getMethod("image"), null).orElseThrow().kind());
    }

    /**
     * @see MediaFileBindings#find(ResourceInfo)
     * @verifies find binding of class and super class
     */
    @Test
    void find_shouldFindBindingOfClassAndSuperClass() throws NoSuchMethodException {
        assertEquals(MediaFileKind.ALTO, find(BoundResource.class, "unbound").orElseThrow().kind());
        assertEquals(MediaFileKind.ALTO, find(BoundSubResource.class, "sub").orElseThrow().kind());
        assertEquals(MediaFileKind.ALTO, find(BoundSubResource.class, "unbound").orElseThrow().kind());
    }

    /**
     * @see MediaFileBindings#find(ResourceInfo)
     * @verifies prefer binding of method over binding of class
     */
    @Test
    void find_shouldPreferBindingOfMethodOverBindingOfClass() throws NoSuchMethodException {
        assertEquals(MediaFileKind.PLAINTEXT, find(BoundResource.class, "bound").orElseThrow().kind());
        assertEquals(MediaFileKind.PLAINTEXT, find(BoundSubResource.class, "bound").orElseThrow().kind());
    }

    /**
     * @see MediaFileBindings#find(ResourceInfo)
     * @verifies return empty for unbound or unknown resource
     */
    @Test
    void find_shouldReturnEmptyForUnboundOrUnknownResource() throws NoSuchMethodException {
        assertTrue(find(BaseResource.class, "unbound").isEmpty());
        assertTrue(MediaFileBindings.find(null).isEmpty());
        assertTrue(MediaFileBindings.find(Mockito.mock(ResourceInfo.class)).isEmpty());
        assertTrue(MediaFileBindings.find(null, null).isEmpty());
    }
}
