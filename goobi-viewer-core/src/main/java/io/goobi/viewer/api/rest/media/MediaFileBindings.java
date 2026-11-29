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

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import jakarta.ws.rs.container.ResourceInfo;

/**
 * Finds the {@link MediaFileBinding} of a matched resource method.
 *
 * <p>The binding is searched first on the method and every method it overrides or implements, then on the resource class and all its super
 * classes and interfaces; the first binding found wins.
 *
 * <p>This search is wider than the one Jersey uses to decide whether the name bound filter runs at all: Jersey merges the annotations of the
 * resource method with those of the overridden method that carries the JAX-RS annotations, and takes class annotations only from the class
 * that carries {@code @Path} (the resource class, or else the super type carrying it) via {@link Class#getAnnotations()}.
 * {@link MediaFileBinding} is not {@link java.lang.annotation.Inherited @Inherited}, so for Jersey a binding on any other super class or
 * interface does not count. The wider search only selects the configuration of a filter that runs; a binding must sit on the resource method
 * or on the class carrying {@code @Path} for the filter to run.
 */
public final class MediaFileBindings {

    private MediaFileBindings() {
    }

    /**
     * Returns the media file binding of the matched resource method.
     *
     * @param resourceInfo matched resource; may be null
     * @return the binding of the method or, if it has none, of its class; empty if neither is bound or the resource is unknown
     * @should find binding of method
     * @should find binding of overridden method
     * @should find binding of class and super class
     * @should prefer binding of method over binding of class
     * @should return empty for unbound or unknown resource
     */
    public static Optional<MediaFileBinding> find(ResourceInfo resourceInfo) {
        if (resourceInfo == null) {
            return Optional.empty();
        }
        return find(resourceInfo.getResourceMethod(), resourceInfo.getResourceClass());
    }

    /**
     * Returns the media file binding of a resource method.
     *
     * @param method resource method; may be null
     * @param resourceClass resource class; may be null, then the declaring class of the method is used
     * @return the binding of the method or, if it has none, of the class; empty if neither is bound
     */
    public static Optional<MediaFileBinding> find(Method method, Class<?> resourceClass) {
        Class<?> start = resourceClass;
        if (method != null) {
            if (method.isAnnotationPresent(MediaFileBinding.class)) {
                return Optional.of(method.getAnnotation(MediaFileBinding.class));
            }
            if (start == null) {
                start = method.getDeclaringClass();
            }
            for (Class<?> type : typeHierarchy(start)) {
                Optional<MediaFileBinding> binding = methodBinding(type, method);
                if (binding.isPresent()) {
                    return binding;
                }
            }
        }
        if (start == null) {
            return Optional.empty();
        }
        for (Class<?> type : typeHierarchy(start)) {
            MediaFileBinding binding = type.getDeclaredAnnotation(MediaFileBinding.class);
            if (binding != null) {
                return Optional.of(binding);
            }
        }
        return Optional.empty();
    }

    private static Optional<MediaFileBinding> methodBinding(Class<?> type, Method method) {
        try {
            Method declared = type.getDeclaredMethod(method.getName(), method.getParameterTypes());
            return Optional.ofNullable(declared.getAnnotation(MediaFileBinding.class));
        } catch (NoSuchMethodException e) {
            return Optional.empty();
        }
    }

    /**
     * Returns the class, its super classes and all their interfaces, the class first.
     */
    private static Set<Class<?>> typeHierarchy(Class<?> start) {
        Set<Class<?>> ret = new LinkedHashSet<>();
        Deque<Class<?>> queue = new ArrayDeque<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            Class<?> type = queue.poll();
            if (type == Object.class || !ret.add(type)) {
                continue;
            }
            if (type.getSuperclass() != null) {
                queue.add(type.getSuperclass());
            }
            queue.addAll(Arrays.asList(type.getInterfaces()));
        }
        return ret;
    }
}
