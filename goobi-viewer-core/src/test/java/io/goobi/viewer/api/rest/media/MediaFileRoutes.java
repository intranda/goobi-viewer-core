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

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.model.Resource;
import org.glassfish.jersey.server.model.ResourceMethod;

import io.goobi.viewer.api.rest.bindings.AdminLoggedInBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.bindings.UserLoggedInBinding;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.HttpHeaders;

/**
 * Lists the resource methods of an API version with their full path templates, and requests the bound ones with unresolvable file names, for
 * the completeness tests of the media file resolution.
 */
public final class MediaFileRoutes {

    public static final String V1_PACKAGE = "io.goobi.viewer.api.rest.v1";
    public static final String V2_PACKAGE = "io.goobi.viewer.api.rest.v2";
    /** HTTP method under which sub-resource locators are listed; Jersey matches their sub-resources at runtime only. */
    public static final String LOCATOR = "LOCATOR";

    /** File name that no test record and no media folder has. */
    public static final String UNRESOLVABLE_NAME = "nicht_vorhanden_0.jpg";
    /** Encoded name that leaves its folder. */
    public static final String TRAVERSAL_NAME = "..%2Fx";
    /** Empty file name. */
    public static final String EMPTY_NAME = "";

    private static final int STATUS_SEE_OTHER = 303;
    private static final int STATUS_BAD_REQUEST = 400;
    private static final int STATUS_UNAUTHORIZED = 401;
    private static final int STATUS_FORBIDDEN = 403;
    private static final int STATUS_NOT_FOUND = 404;
    /** Kinds whose file name parameter cannot hold {@link #UNRESOLVABLE_NAME}: a user id, or a name with an extension of its own. */
    private static final Set<MediaFileKind> KINDS_REJECTING_IMAGE_NAMES =
            Set.of(MediaFileKind.AVATAR, MediaFileKind.TRANSCRIPT_JSON, MediaFileKind.TRANSCRIPT_VTT);
    private static final List<Class<? extends Annotation>> LOGIN_BINDINGS = List.of(AdminLoggedInBinding.class, UserLoggedInBinding.class);

    private static final Pattern TEMPLATE_VARIABLE = Pattern.compile("\\{\\s*([\\w-]+)\\s*(:[^}]*)?}");
    /** Values for the path parameters other than the record identifier and the file name; other parameters get {@link #OTHER_VALUE}. */
    private static final Map<String, String> PARAMETER_VALUES = Map.of("region", "full", "size", "max", "rotation", "0", "quality", "default",
            "format", "jpg", "pageNo", "1", "lang", "de", "folder", "mediatest");
    private static final String OTHER_VALUE = "x";

    /**
     * Holds one resource method of an API version.
     *
     * @param api API version, <code>v1</code> or <code>v2</code>
     * @param httpMethod HTTP method
     * @param path full path template, starting with <code>/</code>
     * @param resourceMethod Jersey model of the method
     * @param resourceClass resource class that carries the method
     */
    public record Route(String api, String httpMethod, String path, ResourceMethod resourceMethod, Class<?> resourceClass) {

        /**
         * Returns the Java method that defines the route.
         *
         * @return the definition method
         */
        public Method method() {
            return resourceMethod.getInvocable().getDefinitionMethod();
        }

        /**
         * Checks whether Jersey binds the media file resolution filter to the route.
         *
         * @return true if the resource method or its class carries {@link MediaFileBinding}
         */
        public boolean bound() {
            Method method = method();
            return resourceMethod.getNameBindings().contains(MediaFileBinding.class) || method.isAnnotationPresent(MediaFileBinding.class)
                    || method.getDeclaringClass().isAnnotationPresent(MediaFileBinding.class);
        }

        /**
         * Returns the binding that configures the media file resolution of the route.
         *
         * @return the binding; empty for unbound routes
         */
        public Optional<MediaFileBinding> binding() {
            return bound() ? MediaFileBindings.find(method(), resourceClass) : Optional.empty();
        }

        /**
         * Returns the names of the template variables of the path.
         *
         * @return the variable names
         */
        public Set<String> pathParameters() {
            Set<String> ret = new TreeSet<>();
            Matcher matcher = TEMPLATE_VARIABLE.matcher(path);
            while (matcher.find()) {
                ret.add(matcher.group(1));
            }
            return ret;
        }

        /**
         * Returns the resource method as <code>Class#method</code>, the way the exception lists name it.
         *
         * @return the method name
         */
        public String methodName() {
            Method method = method();
            return method.getDeclaringClass().getSimpleName() + "#" + method.getName();
        }
    }

    private MediaFileRoutes() {
    }

    /**
     * Returns all resource methods of the resource classes in the given package, the way the application of the API version scans it.
     *
     * @param api API version, <code>v1</code> or <code>v2</code>
     * @param packageName package of the API version
     * @return the routes
     */
    public static List<Route> collect(String api, String packageName) {
        List<Route> ret = new ArrayList<>();
        ResourceConfig config = new ResourceConfig().packages(true, packageName);
        for (Class<?> cls : config.getClasses()) {
            if (cls.getName().startsWith(packageName + ".") && Resource.isAcceptable(cls) && cls.isAnnotationPresent(Path.class)) {
                collect(api, cls, Resource.from(cls), "", ret);
            }
        }
        return ret;
    }

    /**
     * Requests every GET route bound to the media file resolution that names a file with {@link #UNRESOLVABLE_NAME}, {@link #TRAVERSAL_NAME}
     * and {@link #EMPTY_NAME} as file name of the record {@link MediaTestRecords#OPEN_PI}, and checks the answers.
     *
     * <p>No answer may deliver anything (2xx) or fail (5xx). The expected status per name is:
     * <ul>
     * <li>{@link #UNRESOLVABLE_NAME}: 404; 400 for kinds whose names cannot end with <code>.jpg</code></li>
     * <li>{@link #TRAVERSAL_NAME}: 400; 404 if the file name parameter has a regular expression the name does not match, so that no route
     * or another route answers</li>
     * <li>{@link #EMPTY_NAME}: 400, 401 or 404; Jersey matches no template variable to an empty segment, so the request reaches another
     * route (such as the login protected list of the cms media files) or none</li>
     * </ul>
     * Routes that require a login may answer 401 first. External image routes deny names that are no allowed url with 403, and their root
     * redirect, which is not access checked, answers 303 to the image information of the same name.
     *
     * @param baseUri base uri of the test container
     * @param routes routes of the API version the container serves
     * @param checked receives the routes that were requested
     * @return the unexpected answers; empty if all answers are as expected
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static List<String> checkUnresolvableNames(URI baseUri, List<Route> routes, List<Route> checked)
            throws IOException, InterruptedException {
        List<String> problems = new ArrayList<>();
        for (Route route : routes) {
            MediaFileBinding binding = route.binding().orElse(null);
            if (binding == null || !HttpMethod.GET.equals(route.httpMethod()) || MediaFileBinding.NO_FILE_NAME.equals(binding.param())) {
                continue;
            }
            checked.add(route);
            for (String name : List.of(UNRESOLVABLE_NAME, TRAVERSAL_NAME, EMPTY_NAME)) {
                Answer answer = RecordImageApiChecks.get(baseUri, requestPath(route, binding.param(), name));
                Set<Integer> expected = expectedStatus(route, binding, name);
                boolean redirectOk =
                        answer.status() != STATUS_SEE_OTHER || String.valueOf(answer.header(HttpHeaders.LOCATION)).endsWith("/info.json");
                if (!expected.contains(answer.status()) || !redirectOk) {
                    problems.add(route.api() + " " + route.httpMethod() + " " + route.path() + " (" + route.methodName() + ") with name '" + name
                            + "': " + answer.status() + ", expected " + expected);
                }
            }
        }
        return problems;
    }

    private static Set<Integer> expectedStatus(Route route, MediaFileBinding binding, String name) {
        Set<Integer> ret = new HashSet<>();
        if (binding.kind() == MediaFileKind.EXTERNAL_IMAGE) {
            ret.add(STATUS_FORBIDDEN);
            if (MediaFileResolutionFilter.role(route.method()) == MediaFileResolutionFilter.RouteRole.ROOT_REDIRECT) {
                ret.add(STATUS_SEE_OTHER);
            }
        }
        if (LOGIN_BINDINGS.stream().anyMatch(b -> route.resourceMethod().getNameBindings().contains(b) || route.method().isAnnotationPresent(b)
                || route.resourceClass().isAnnotationPresent(b))) {
            ret.add(STATUS_UNAUTHORIZED);
        }
        switch (name) {
            case UNRESOLVABLE_NAME -> ret.add(KINDS_REJECTING_IMAGE_NAMES.contains(binding.kind()) ? STATUS_BAD_REQUEST : STATUS_NOT_FOUND);
            case TRAVERSAL_NAME -> {
                ret.add(STATUS_BAD_REQUEST);
                if (hasExpression(route.path(), binding.param())) {
                    ret.add(STATUS_NOT_FOUND);
                }
            }
            default -> ret.addAll(Set.of(STATUS_BAD_REQUEST, STATUS_UNAUTHORIZED, STATUS_NOT_FOUND));
        }
        return ret;
    }

    private static boolean hasExpression(String path, String parameter) {
        Matcher matcher = TEMPLATE_VARIABLE.matcher(path);
        while (matcher.find()) {
            if (matcher.group(1).equals(parameter)) {
                return matcher.group(2) != null;
            }
        }
        return false;
    }

    private static String requestPath(Route route, String fileNameParameter, String rawName) {
        Matcher matcher = TEMPLATE_VARIABLE.matcher(route.path());
        StringBuilder ret = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value;
            if (name.equals(fileNameParameter)) {
                value = rawName;
            } else if (MediaFileResolutionFilter.PARAM_PI.equals(name)) {
                value = MediaTestRecords.OPEN_PI;
            } else {
                value = PARAMETER_VALUES.getOrDefault(name, OTHER_VALUE);
            }
            matcher.appendReplacement(ret, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(ret);
        return ret.toString();
    }

    private static void collect(String api, Class<?> cls, Resource resource, String prefix, List<Route> out) {
        String path = join(prefix, resource.getPath());
        for (ResourceMethod m : resource.getResourceMethods()) {
            out.add(new Route(api, m.getHttpMethod(), path, m, cls));
        }
        if (resource.getResourceLocator() != null) {
            out.add(new Route(api, LOCATOR, path, resource.getResourceLocator(), cls));
        }
        resource.getChildResources().forEach(child -> collect(api, cls, child, path, out));
    }

    private static String join(String prefix, String path) {
        if (path == null || path.isEmpty()) {
            return prefix;
        }
        String ret = prefix.endsWith("/") || path.startsWith("/") ? prefix + path : prefix + "/" + path;
        return ret.startsWith("/") ? ret : "/" + ret;
    }
}
