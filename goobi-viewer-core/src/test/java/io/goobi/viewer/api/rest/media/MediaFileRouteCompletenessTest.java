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

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Image;
import java.awt.image.RenderedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.glassfish.jersey.server.ChunkedOutput;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.model.Resource;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.media.MediaFileRoutes.Route;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Keeps every file delivering route of the v1 and v2 APIs bound to the media file resolution filter.
 *
 * <p>A route counts as file delivering if any of these holds:
 * <ul>
 * <li>its path template has a path parameter, or its method a query parameter, whose name contains one of {@link #FILE_PATH_PARAMETER_PARTS}
 * (ignoring case), or its path has a segment <code>files</code></li>
 * <li>its resource class lies in a package named <code>media</code></li>
 * <li>it produces a media type in {@link #FILE_MEDIA_TYPES} (also as wildcard subtype of image, audio, video or model)</li>
 * <li>it returns a subtype of one of {@link #FILE_RETURN_TYPES}, or returns {@link Response} or nothing (writing to the servlet response
 * itself) and produces <code>*&#47;*</code> or declares no media type</li>
 * <li>its path starts with <code>/records/</code> and it produces a text or XML media type (other than HTML), whatever it returns</li>
 * <li>its path starts with one of {@link #FILE_PATH_PREFIXES} and it produces a JSON media type (<code>application/json</code>,
 * <code>application/ld+json</code> or another <code>+json</code> type), whatever it returns</li>
 * </ul>
 * Each such route must be bound with {@link MediaFileBinding}, or be listed in <code>media/media-file-route-exceptions.txt</code> (routes that
 * do not deliver files of a record or the media folders, each with a reason after <code>#</code>). Sub-resource locators are listed with the
 * method <code>LOCATOR</code> and must always be bound or listed, since the scan cannot see the routes of their sub-resources.
 *
 * <p>Routes are written as <code>&lt;api&gt; &lt;HTTP method&gt; &lt;path template&gt;</code>, e.g.
 * <code>v1 GET /records/{pi}/files/images/{filename}/info.json</code>. Routes that share method and path and differ only in the produced media
 * types get the media types appended, e.g. <code>v1 GET /records/{pi}/plaintext [text/plain]</code>. Each exception ends with the resource
 * method in parentheses, e.g. <code>(RecordResource#getSource)</code>.
 */
class MediaFileRouteCompletenessTest {

    private static final List<String> FILE_PATH_PARAMETER_PARTS = List.of("file", "name", "path", "folder", "img", "aux", "taskid");
    private static final Set<String> FILE_MEDIA_TYPES = Set.of("application/pdf", "application/octet-stream", "application/zip",
            "application/epub+zip", "text/xml", "application/xml", "text/plain", "text/vtt", "image/*", "audio/*", "video/*", "model/*");
    private static final Set<String> FILE_MEDIA_TYPE_PREFIXES = Set.of("image/", "audio/", "video/", "model/");
    private static final Set<Class<?>> FILE_RETURN_TYPES = Set.of(StreamingOutput.class, File.class, Path.class, InputStream.class,
            OutputStream.class, byte[].class, Image.class, RenderedImage.class, ChunkedOutput.class);

    private static final String FILES_SEGMENT = "files";
    private static final String MEDIA_PACKAGE = "media";
    private static final String RECORDS_PREFIX = "/records/";
    /** Path families that deliver files; JSON routes below them are checked as well. */
    private static final List<String> FILE_PATH_PREFIXES = List.of(RECORDS_PREFIX, "/cms/media/files", "/temp/", "/images/external/");

    private static final String EXCEPTIONS = "src/test/resources/media/media-file-route-exceptions.txt";
    private static final String REDIRECT_CALL = ".redirectToInfo(";
    private static final Pattern APPLICATION_PACKAGES = Pattern.compile("registerPackages\\(\\s*this\\s*,([^;]+)\\)\\s*;");
    private static final Pattern STRING_LITERAL = Pattern.compile("\"([\\w.]+)\"");
    /** Resource classes that the applications register from packages other than the api version packages, with reason. */
    private static final Map<String, String> RESOURCES_OUTSIDE_VERSION_PACKAGES = Map.of(
            "io.swagger.v3.jaxrs2.integration.resources.OpenApiResource", "OpenAPI description generated from the resource classes, no stored file",
            "io.swagger.v3.jaxrs2.integration.resources.AcceptHeaderOpenApiResource",
            "OpenAPI description generated from the resource classes, no stored file");

    /**
     * Holds a route with its key.
     *
     * @param key route key, see the class documentation
     * @param route the route
     */
    private record KeyedRoute(String key, Route route) {

        boolean fileDelivering() {
            return isFileDelivering(route);
        }

        boolean locator() {
            return MediaFileRoutes.LOCATOR.equals(route.httpMethod());
        }
    }

    /**
     * Holds an entry of the exception list.
     *
     * @param route route key
     * @param reason reason after <code>#</code>; may be blank
     * @param method resource method named in parentheses at the end of the reason; null if missing
     */
    private record ExceptionEntry(String route, String reason, String method) {
    }

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies account for every file delivering route
     */
    @Test
    void routes_shouldAccountForEveryFileDeliveringRoute() throws IOException {
        Map<String, KeyedRoute> routes = routes();
        Map<String, ExceptionEntry> exceptions = readExceptions();

        List<String> problems = new ArrayList<>();
        routes.forEach((key, route) -> {
            if ((route.fileDelivering() || route.locator()) && !route.route().bound() && !exceptions.containsKey(key)) {
                problems.add("Unaccounted file route (bind it, or list it as exception with a reason): " + key + " # ("
                        + route.route().methodName() + ")");
            }
        });
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies only contain existing methods with reason
     */
    @Test
    void exceptionList_shouldOnlyContainExistingMethodsWithReason() throws IOException {
        Map<String, KeyedRoute> routes = routes();
        List<String> problems = new ArrayList<>();
        for (ExceptionEntry entry : readExceptions().values()) {
            KeyedRoute route = routes.get(entry.route());
            if (entry.reason().isBlank()) {
                problems.add("Exception without reason: " + entry.route());
            }
            if (route == null) {
                problems.add("Exception route does not exist: " + entry.route());
                continue;
            }
            if (!route.route().methodName().equals(entry.method())) {
                problems.add("Exception names " + entry.method() + " instead of (" + route.route().methodName() + "): " + entry.route());
            }
            if (route.route().bound()) {
                problems.add("Bound route listed as exception: " + entry.route());
            } else if (!route.fileDelivering() && !route.locator()) {
                problems.add("Exception route does not count as file delivering, remove it: " + entry.route());
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies name existing path parameter
     */
    @Test
    void bindingParam_shouldNameExistingPathParameter() {
        List<String> problems = new ArrayList<>();
        for (Route route : allRoutes()) {
            MediaFileBinding binding = route.binding().orElse(null);
            if (binding == null) {
                continue;
            }
            Set<String> parameters = route.pathParameters();
            String where = route.api() + " " + route.httpMethod() + " " + route.path() + " (" + route.methodName() + ")";
            if (!MediaFileBinding.NO_FILE_NAME.equals(binding.param()) && !parameters.contains(binding.param())) {
                problems.add("Binding parameter '" + binding.param() + "' is no path parameter: " + where);
            }
            if (binding.kind().recordScoped() && !parameters.contains(MediaFileResolutionFilter.PARAM_PI)) {
                problems.add("Record scoped kind " + binding.kind() + " without path parameter pi: " + where);
            }
            if (binding.kind() == MediaFileKind.TEMP_MEDIA && !parameters.contains(MediaFileResolutionFilter.PARAM_FOLDER)) {
                problems.add("Temp media route without path parameter folder: " + where);
            }
            if (binding.kind() == MediaFileKind.EXTERNAL_RESOURCE && !parameters.contains(MediaFileResolutionFilter.PARAM_TASK_ID)) {
                problems.add("External resource route without path parameter taskId: " + where);
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /**
     * @see MediaFileResolutionFilter#role(Method)
     * @verifies treat only redirecting image information methods without own path as root redirect
     */
    @Test
    void role_shouldTreatOnlyRedirectingImageInformationMethodsWithoutOwnPathAsRootRedirect() throws IOException {
        List<String> problems = new ArrayList<>();
        int rootRedirects = 0;
        for (Route route : allRoutes()) {
            Method method = route.method();
            if (MediaFileResolutionFilter.role(method) != MediaFileResolutionFilter.RouteRole.ROOT_REDIRECT) {
                continue;
            }
            rootRedirects++;
            String where = route.api() + " " + route.httpMethod() + " " + route.path() + " (" + route.methodName() + ")";
            if (!Response.class.equals(method.getReturnType())) {
                problems.add("Root redirect does not return a response: " + where);
            }
            List<String> bodies = JavaSourceScan.read(method.getDeclaringClass()).bodies(method.getName());
            if (bodies.isEmpty() || !bodies.stream().allMatch(body -> body.contains(REDIRECT_CALL))) {
                problems.add("Root redirect does not answer with the redirect to its image information: " + where);
            }
            if (!route.bound()) {
                problems.add("Root redirect is not bound to the media file resolution: " + where);
            }
        }
        assertTrue(rootRedirects > 0, "No image information root redirects found");
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies only find resources in api version packages
     */
    @Test
    void resourceClasses_shouldOnlyFindResourcesInApiVersionPackages() throws IOException {
        Set<String> packages = new TreeSet<>();
        for (Class<?> application : List.of(io.goobi.viewer.api.rest.v1.Application.class, io.goobi.viewer.api.rest.v2.Application.class)) {
            String source = Files.readString(JavaSourceScan.MAIN_SOURCES.resolve(application.getName().replace('.', '/') + ".java"),
                    StandardCharsets.UTF_8);
            Matcher matcher = APPLICATION_PACKAGES.matcher(source);
            while (matcher.find()) {
                Matcher literal = STRING_LITERAL.matcher(matcher.group(1));
                while (literal.find()) {
                    packages.add(literal.group(1));
                }
            }
        }
        assertTrue(packages.containsAll(Set.of(MediaFileRoutes.V1_PACKAGE, MediaFileRoutes.V2_PACKAGE)), "Packages not found: " + packages);
        List<String> problems = new ArrayList<>();
        for (String packageName : packages) {
            if (packageName.equals(MediaFileRoutes.V1_PACKAGE) || packageName.equals(MediaFileRoutes.V2_PACKAGE)) {
                continue;
            }
            for (Class<?> cls : new ResourceConfig().packages(true, packageName).getClasses()) {
                if (isTestClass(cls)) {
                    continue;
                }
                if (Resource.isAcceptable(cls) && Resource.from(cls) != null && !RESOURCES_OUTSIDE_VERSION_PACKAGES.containsKey(cls.getName())) {
                    problems.add("Resource class outside of the api version packages, which the completeness tests do not scan: " + cls.getName());
                }
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /**
     * Checks whether a class of the viewer comes from the test sources, which the package scan also sees.
     */
    private static boolean isTestClass(Class<?> cls) {
        Class<?> top = cls;
        while (top.getEnclosingClass() != null) {
            top = top.getEnclosingClass();
        }
        return top.getName().startsWith("io.goobi.viewer.")
                && !Files.exists(JavaSourceScan.MAIN_SOURCES.resolve(top.getName().replace('.', '/') + ".java"));
    }

    private static List<Route> allRoutes() {
        List<Route> ret = new ArrayList<>(MediaFileRoutes.collect("v1", MediaFileRoutes.V1_PACKAGE));
        ret.addAll(MediaFileRoutes.collect("v2", MediaFileRoutes.V2_PACKAGE));
        assertTrue(ret.stream().anyMatch(route -> route.method().isAnnotationPresent(ImageInfoBinding.class)), "No routes found");
        return ret;
    }

    /**
     * Keys the routes; routes with the same method and path get their produced media types appended, so that none overwrites another.
     */
    private static Map<String, KeyedRoute> routes() {
        List<Route> all = allRoutes();
        Map<String, Long> counts = new TreeMap<>();
        all.forEach(route -> counts.merge(baseKey(route), 1L, Long::sum));
        Map<String, KeyedRoute> ret = new TreeMap<>();
        for (Route route : all) {
            String base = baseKey(route);
            String key = counts.get(base) > 1 ? base + " " + route.resourceMethod().getProducedTypes() : base;
            assertTrue(ret.put(key, new KeyedRoute(key, route)) == null, "Ambiguous route key: " + key);
        }
        return ret;
    }

    private static String baseKey(Route route) {
        return route.api() + " " + route.httpMethod() + " " + route.path();
    }

    private static boolean isFileDelivering(Route route) {
        String path = route.path();
        Method method = route.method();
        if (path.contains("/" + FILES_SEGMENT + "/") || path.endsWith("/" + FILES_SEGMENT)
                || method.getDeclaringClass().getPackageName().endsWith("." + MEDIA_PACKAGE)) {
            return true;
        }
        List<String> parameters = new ArrayList<>(route.pathParameters());
        for (Parameter parameter : method.getParameters()) {
            QueryParam query = parameter.getAnnotation(QueryParam.class);
            if (query != null) {
                parameters.add(query.value());
            }
        }
        for (String parameter : parameters) {
            String name = parameter.toLowerCase(Locale.ROOT);
            if (FILE_PATH_PARAMETER_PARTS.stream().anyMatch(name::contains)) {
                return true;
            }
        }
        List<MediaType> produced = route.resourceMethod().getProducedTypes();
        for (MediaType type : produced) {
            String name = type.getType() + "/" + type.getSubtype();
            if (FILE_MEDIA_TYPES.contains(name) || FILE_MEDIA_TYPE_PREFIXES.stream().anyMatch(name::startsWith)) {
                return true;
            }
        }
        if (path.startsWith(RECORDS_PREFIX) && produced.stream().anyMatch(MediaFileRouteCompletenessTest::isTextOrXml)) {
            return true;
        }
        if (FILE_PATH_PREFIXES.stream().anyMatch(path::startsWith) && produced.stream().anyMatch(MediaFileRouteCompletenessTest::isJson)) {
            return true;
        }
        Class<?> returnType = method.getReturnType();
        if (FILE_RETURN_TYPES.stream().anyMatch(type -> type.isAssignableFrom(returnType))) {
            return true;
        }
        // Void methods write the body to the servlet response themselves
        boolean responseLike = Response.class.isAssignableFrom(returnType) || void.class.equals(returnType);
        return responseLike && (produced.isEmpty() || produced.stream().anyMatch(MediaType::isWildcardType));
    }

    private static boolean isJson(MediaType type) {
        return "application".equals(type.getType()) && ("json".equals(type.getSubtype()) || type.getSubtype().endsWith("+json"));
    }

    private static boolean isTextOrXml(MediaType type) {
        boolean text = "text".equals(type.getType()) && !"html".equals(type.getSubtype());
        return text || "xml".equals(type.getSubtype()) || type.getSubtype().endsWith("+xml");
    }

    /**
     * Reads the exception list; lines starting with <code>#</code> are comments.
     *
     * @return the entries by route key
     */
    private static Map<String, ExceptionEntry> readExceptions() throws IOException {
        Map<String, ExceptionEntry> ret = new TreeMap<>();
        for (String line : Files.readAllLines(Path.of(EXCEPTIONS), StandardCharsets.UTF_8)) {
            int hash = line.indexOf(" #");
            String route = (hash >= 0 ? line.substring(0, hash) : line).trim();
            if (route.isEmpty() || route.startsWith("#")) {
                continue;
            }
            String reason = hash >= 0 ? line.substring(hash + 2).trim() : "";
            String method = null;
            if (reason.endsWith(")") && reason.lastIndexOf('(') >= 0) {
                method = reason.substring(reason.lastIndexOf('(') + 1, reason.length() - 1);
                reason = reason.substring(0, reason.lastIndexOf('(')).trim();
            }
            assertTrue(ret.put(route, new ExceptionEntry(route, reason, method)) == null, "Duplicate route: " + route);
        }
        return ret;
    }
}
