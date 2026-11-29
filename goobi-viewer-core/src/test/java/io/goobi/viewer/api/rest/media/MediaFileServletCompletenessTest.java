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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.junit.jupiter.api.Test;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import io.goobi.viewer.api.rest.media.JavaSourceScan.MethodSpan;
import io.goobi.viewer.api.rest.media.JavaSourceScan.SourceFile;

/**
 * Keeps every servlet and every JSF action that writes a response body of its own accounted for, since the media file resolution filter only
 * covers the REST APIs.
 *
 * <p>Servlets are the <code>&lt;servlet-class&gt;</code> entries of <code>META-INF/web-fragment.xml</code> and the classes annotated with
 * <code>@WebServlet</code>; JSF actions are the methods outside of the REST APIs and the servlets that write a response body (see
 * {@link #RESPONSE_BODY}). Each must be listed in
 * <code>media/media-file-servlet-exceptions.txt</code> as <code>servlet &lt;class name&gt; # reason</code> or
 * <code>faces &lt;Class#method&gt; # reason</code>; the reason says why the delivery needs no resolution through the filter, or how it was
 * converted to it.
 */
class MediaFileServletCompletenessTest {

    private static final Path WEB_FRAGMENT = Path.of("src/main/resources/META-INF/web-fragment.xml");
    private static final Path EXCEPTIONS = Path.of("src/test/resources/media/media-file-servlet-exceptions.txt");
    private static final Path REST_PACKAGE = Path.of("io/goobi/viewer/api/rest");
    private static final String SERVLET = "servlet";
    private static final String FACES = "faces";
    private static final Pattern WEB_SERVLET = Pattern.compile("@WebServlet\\b");
    /**
     * Calls that write a response body: the response streams and writers of JSF, {@code Faces.sendFile} of OmniFaces, and the output stream or
     * writer of any receiver other than a process.
     */
    private static final Pattern RESPONSE_BODY = Pattern.compile("\\b(?:getResponseOutputStream|getResponseOutputWriter)\\s*\\("
            + "|\\bFaces\\s*\\.\\s*sendFile\\s*\\("
            + "|\\b(?!process\\b)\\w+(?:\\s*\\(\\s*\\))?\\s*\\.\\s*(?:getOutputStream|getWriter)\\s*\\(\\s*\\)");

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies be listed when delivering files
     */
    @Test
    void servlets_shouldBeListedWhenDeliveringFiles() throws IOException, ParserConfigurationException, SAXException {
        assertListed(SERVLET, servletClasses());
    }

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies be listed when delivering files
     */
    @Test
    void facesActions_shouldBeListedWhenDeliveringFiles() throws IOException, ParserConfigurationException, SAXException {
        Set<String> servlets = servletClasses();
        Set<String> actions = new TreeSet<>();
        for (SourceFile source : JavaSourceScan.read("")) {
            if (source.file().startsWith(REST_PACKAGE) || servlets.contains(source.qualifiedClassName())) {
                continue;
            }
            Matcher matcher = RESPONSE_BODY.matcher(source.code());
            while (matcher.find()) {
                MethodSpan span = source.enclosingMethod(matcher.start()).orElse(null);
                assertTrue(span != null, "Call outside of a method: " + source.file() + ":" + source.line(matcher.start()));
                actions.add(source.className() + "#" + span.name());
            }
        }
        assertTrue(!actions.isEmpty(), "No JSF actions found");
        assertListed(FACES, actions);
    }

    /**
     * Returns the servlet classes of <code>web-fragment.xml</code> and the classes annotated with <code>@WebServlet</code>.
     */
    private static Set<String> servletClasses() throws IOException, ParserConfigurationException, SAXException {
        Set<String> servlets = new TreeSet<>();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        NodeList classes = factory.newDocumentBuilder().parse(WEB_FRAGMENT.toFile()).getElementsByTagName("servlet-class");
        for (int i = 0; i < classes.getLength(); i++) {
            servlets.add(classes.item(i).getTextContent().trim());
        }
        assertTrue(!servlets.isEmpty(), "No servlets found in " + WEB_FRAGMENT);
        for (SourceFile source : JavaSourceScan.read("")) {
            if (WEB_SERVLET.matcher(source.code()).find()) {
                servlets.add(source.qualifiedClassName());
            }
        }
        return servlets;
    }

    private static void assertListed(String type, Set<String> found) throws IOException {
        Map<String, String> listed = readExceptions(type);
        List<String> problems = new ArrayList<>();
        for (String name : found) {
            if (!listed.containsKey(name)) {
                problems.add("Unlisted " + type + " (list it with the reason why it needs no media file resolution): " + type + " " + name + " #");
            }
        }
        listed.forEach((name, reason) -> {
            if (!found.contains(name)) {
                problems.add("Listed " + type + " does not exist or deliver anything any more: " + name);
            }
            if (reason.isBlank()) {
                problems.add("Entry without reason: " + type + " " + name);
            }
        });
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /**
     * Reads the entries of one type from the exception list; lines starting with <code>#</code> are comments.
     *
     * @param type entry type, {@link #SERVLET} or {@link #FACES}
     * @return the reasons by class or method name
     */
    private static Map<String, String> readExceptions(String type) throws IOException {
        Map<String, String> ret = new TreeMap<>();
        for (String line : Files.readAllLines(EXCEPTIONS, StandardCharsets.UTF_8)) {
            int hash = line.indexOf(" #");
            String entry = (hash >= 0 ? line.substring(0, hash) : line).trim();
            if (entry.isEmpty() || entry.startsWith("#")) {
                continue;
            }
            String[] parts = entry.split("\\s+", 2);
            assertTrue(parts.length == 2 && (SERVLET.equals(parts[0]) || FACES.equals(parts[0])), "Malformed entry: " + line);
            if (type.equals(parts[0])) {
                assertTrue(ret.put(parts[1], hash >= 0 ? line.substring(hash + 2).trim() : "") == null, "Duplicate entry: " + entry);
            }
        }
        return ret;
    }
}
