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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.model.Resource;
import org.glassfish.jersey.server.model.ResourceMethod;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Ratchet that keeps every file delivering route of the v1 and v2 APIs accounted for.
 *
 * <p>A route counts as file delivering if any of these holds:
 * <ul>
 * <li>its path template has one of the path parameters in {@link #FILE_PATH_PARAMETERS} or a segment <code>files</code></li>
 * <li>its resource class lies in a package named <code>media</code></li>
 * <li>it produces a media type in {@link #FILE_MEDIA_TYPES} (also as wildcard subtype of image, audio, video or model)</li>
 * <li>it returns {@link StreamingOutput}, {@link File}, {@link Path}, {@link InputStream} or <code>byte[]</code>, or returns {@link Response} and
 * produces <code>*&#47;*</code> or declares no media type</li>
 * <li>its path starts with <code>/records/</code> and it produces a text or XML media type (other than HTML), whatever it returns</li>
 * <li>its path starts with one of {@link #FILE_PATH_PREFIXES} and it produces a JSON media type (<code>application/json</code>,
 * <code>application/ld+json</code> or another <code>+json</code> type), whatever it returns</li>
 * </ul>
 * Each such route must be bound with {@link MediaFileBinding}, or be listed in <code>media/media-file-routes-pending.txt</code> (routes still to
 * be converted) or in <code>media/media-file-route-exceptions.txt</code> (routes that do not deliver files of a record or the media folders,
 * each with a reason after <code>#</code>). A pending route that is bound fails the test, so that converted routes leave the pending list.
 *
 * <p>Routes are written as <code>&lt;api&gt; &lt;HTTP method&gt; &lt;path template&gt;</code>, e.g.
 * <code>v1 GET /records/{pi}/files/images/{filename}/info.json</code>. Routes that share method and path and differ only in the produced media
 * types get the media types appended, e.g. <code>v1 GET /records/{pi}/plaintext [text/plain]</code>.
 */
class MediaFileRouteCompletenessTest {

    private static final Set<String> FILE_PATH_PARAMETERS =
            Set.of("filename", "filenames", "auxfilename", "subfolder", "subsubfolder", "folder", "path", "taskId", "logfile");
    private static final Set<String> FILE_MEDIA_TYPES = Set.of("application/pdf", "application/octet-stream", "application/zip",
            "application/epub+zip", "text/vtt", "image/*", "audio/*", "video/*", "model/*");
    private static final Set<String> FILE_MEDIA_TYPE_PREFIXES = Set.of("image/", "audio/", "video/", "model/");
    private static final Set<Class<?>> FILE_RETURN_TYPES = Set.of(StreamingOutput.class, File.class, Path.class, InputStream.class, byte[].class);
    private static final Pattern TEMPLATE_VARIABLE = Pattern.compile("\\{\\s*([\\w-]+)\\s*(:[^}]*)?}");

    private static final String FILES_SEGMENT = "files";
    private static final String MEDIA_PACKAGE = "media";
    private static final String RECORDS_PREFIX = "/records/";
    /** Path families that deliver files; JSON routes below them are checked as well. */
    private static final List<String> FILE_PATH_PREFIXES = List.of(RECORDS_PREFIX, "/cms/media/files", "/temp/", "/images/external/");

    private static final String PENDING = "src/test/resources/media/media-file-routes-pending.txt";
    private static final String EXCEPTIONS = "src/test/resources/media/media-file-route-exceptions.txt";

    /**
     * Holds a route and whether it is bound to the media file resolution filter.
     *
     * @param bound true if the resource method or class carries {@link MediaFileBinding}
     * @param fileDelivering true if the heuristic counts the route as file delivering
     * @param method resource method, for messages
     */
    private record Route(boolean bound, boolean fileDelivering, String method) {
    }

    /**
     * Holds a route before collisions of its key are resolved.
     *
     * @param key route key without media types
     * @param produces produced media types
     * @param route the route
     */
    private record Entry(String key, String produces, Route route) {
    }

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies account for every file delivering route
     */
    @Test
    void routes_shouldAccountForEveryFileDeliveringRoute() throws IOException {
        List<Entry> entries = new ArrayList<>();
        collect("v1", "io.goobi.viewer.api.rest.v1", entries);
        collect("v2", "io.goobi.viewer.api.rest.v2", entries);
        Map<String, Route> routes = toRoutes(entries);
        Set<String> pending = readRoutes(PENDING, false);
        Set<String> exceptions = readRoutes(EXCEPTIONS, true);

        List<String> problems = new ArrayList<>();
        routes.forEach((key, route) -> {
            if (route.fileDelivering() && !route.bound() && !pending.contains(key) && !exceptions.contains(key)) {
                problems.add("Unaccounted file route (bind it, or list it as pending or exception): " + key + "    # " + route.method());
            }
            if (route.bound() && pending.contains(key)) {
                problems.add("Bound route still listed as pending: " + key);
            }
            if (route.bound() && exceptions.contains(key)) {
                problems.add("Bound route listed as exception: " + key);
            }
        });
        for (String key : pending) {
            if (!routes.containsKey(key)) {
                problems.add("Pending route does not exist: " + key);
            }
        }
        for (String key : exceptions) {
            if (!routes.containsKey(key)) {
                problems.add("Exception route does not exist: " + key);
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /**
     * Keys the routes; routes with the same key get their produced media types appended, so that none overwrites another.
     */
    private static Map<String, Route> toRoutes(List<Entry> entries) {
        Map<String, Long> counts = new TreeMap<>();
        entries.forEach(entry -> counts.merge(entry.key(), 1L, Long::sum));
        Map<String, Route> ret = new TreeMap<>();
        for (Entry entry : entries) {
            String key = counts.get(entry.key()) > 1 ? entry.key() + " " + entry.produces() : entry.key();
            assertTrue(ret.put(key, entry.route()) == null, "Ambiguous route key: " + key);
        }
        return ret;
    }

    private static void collect(String api, String packageName, List<Entry> out) {
        ResourceConfig config = new ResourceConfig().packages(true, packageName);
        for (Class<?> cls : config.getClasses()) {
            if (cls.getName().startsWith(packageName + ".") && Resource.isAcceptable(cls) && cls.isAnnotationPresent(jakarta.ws.rs.Path.class)) {
                collect(api, Resource.from(cls), "", out);
            }
        }
    }

    private static void collect(String api, Resource resource, String prefix, List<Entry> out) {
        String path = join(prefix, resource.getPath());
        for (ResourceMethod m : resource.getResourceMethods()) {
            Method method = m.getInvocable().getDefinitionMethod();
            boolean bound = m.getNameBindings().contains(MediaFileBinding.class) || method.isAnnotationPresent(MediaFileBinding.class)
                    || method.getDeclaringClass().isAnnotationPresent(MediaFileBinding.class);
            out.add(new Entry(api + " " + m.getHttpMethod() + " " + path, m.getProducedTypes().toString(),
                    new Route(bound, isFileDelivering(path, m, method), method.getDeclaringClass().getSimpleName() + "#" + method.getName())));
        }
        resource.getChildResources().forEach(child -> collect(api, child, path, out));
    }

    private static String join(String prefix, String path) {
        if (path == null || path.isEmpty()) {
            return prefix;
        }
        String ret = prefix.endsWith("/") || path.startsWith("/") ? prefix + path : prefix + "/" + path;
        return ret.startsWith("/") ? ret : "/" + ret;
    }

    private static boolean isFileDelivering(String path, ResourceMethod m, Method method) {
        if (path.contains("/" + FILES_SEGMENT + "/") || path.endsWith("/" + FILES_SEGMENT)
                || method.getDeclaringClass().getPackageName().endsWith("." + MEDIA_PACKAGE)) {
            return true;
        }
        Matcher matcher = TEMPLATE_VARIABLE.matcher(path);
        while (matcher.find()) {
            if (FILE_PATH_PARAMETERS.contains(matcher.group(1))) {
                return true;
            }
        }
        List<MediaType> produced = m.getProducedTypes();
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
        if (FILE_RETURN_TYPES.contains(returnType)) {
            return true;
        }
        return Response.class.equals(returnType) && (produced.isEmpty() || produced.stream().anyMatch(MediaType::isWildcardType));
    }

    private static boolean isJson(MediaType type) {
        return "application".equals(type.getType()) && ("json".equals(type.getSubtype()) || type.getSubtype().endsWith("+json"));
    }

    private static boolean isTextOrXml(MediaType type) {
        boolean text = "text".equals(type.getType()) && !"html".equals(type.getSubtype());
        return text || "xml".equals(type.getSubtype()) || type.getSubtype().endsWith("+xml");
    }

    /**
     * Reads the routes of a list file; text after <code>#</code> is a comment.
     *
     * @param file list file
     * @param reasonRequired if true, every route needs a comment that gives the reason
     * @return the routes
     */
    private static Set<String> readRoutes(String file, boolean reasonRequired) throws IOException {
        Set<String> ret = new TreeSet<>();
        Collection<String> lines = Files.readAllLines(Path.of(file), StandardCharsets.UTF_8);
        for (String line : lines) {
            int hash = line.indexOf(" #");
            String route = (hash >= 0 ? line.substring(0, hash) : line).trim();
            if (route.isEmpty() || route.startsWith("#")) {
                continue;
            }
            if (reasonRequired) {
                assertTrue(hash >= 0 && !line.substring(hash + 2).isBlank(), "Exception without reason: " + line);
            }
            assertTrue(ret.add(route), "Duplicate route: " + route);
        }
        return ret;
    }
}
