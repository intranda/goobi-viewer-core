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

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;

/**
 * Checks of the CMS media file routes against the media file resolution, shared by the API versions. The routes of both versions have the same
 * paths below the API url.
 */
public final class CmsMediaApiChecks {

    /** Path of the CMS media file routes below the API url. */
    public static final String FILES = "/cms/media/files/";

    /** Raw file name segments that must be rejected with 400 or 404 on every image operation. */
    public static final List<String> IMAGE_ATTACK_NAMES = List.of(
            "..U002F..U002FetcU002Fhostname.gif",
            "..U002FconfigU002Fconfig_viewer.gif",
            "mediatest.jpgU003Fx.jpg",
            "..%2F..%2Fetc%2Fhostname.gif",
            "..U005C..U005Cx.gif",
            "..%2Fmediatest.jpg",
            "%2E%2E%2Fmediatest.gif",
            "x:mediatest.jpg",
            "fehlt.jpg");

    /** Extensions of the CMS media files the viewer streams itself. */
    private static final List<String> FILE_EXTENSIONS = List.of("pdf", "svg", "html", "ico", "webp", "mp3", "mp4");

    private static final String HEADER_CSP = "Content-Security-Policy";
    private static final String HEADER_CONTENT_TYPE = "Content-Type";
    private static final String HEADER_NOSNIFF = "X-Content-Type-Options";

    private CmsMediaApiChecks() {
    }

    /**
     * Returns the CMS media folder of the test configuration.
     *
     * @return the folder
     */
    public static Path cmsMediaFolder() {
        Configuration config = DataManager.getInstance().getConfiguration();
        return Paths.get(config.getViewerHome(), config.getCmsMediaFolder());
    }

    /**
     * Checks that every image attack name is rejected with 400 or 404 on every image operation, without disclosing paths.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertImageAttacksRejected(URI baseUri) throws IOException, InterruptedException {
        List<String> failures = new ArrayList<>();
        for (String name : IMAGE_ATTACK_NAMES) {
            for (String operation : RecordImageApiChecks.OPERATIONS) {
                RecordImageApiChecks.checkRejected(baseUri, FILES + name + operation, failures);
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
        // The legitimate image is delivered through the same routes
        assertEquals(200, RecordImageApiChecks.get(baseUri, FILES + "mediatest.jpg" + RecordImageApiChecks.IMAGE).status());
    }

    /**
     * Checks that the gif route delivers only real gif files.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request or the fixture fails
     * @throws InterruptedException if interrupted
     */
    public static void assertGifOnlyForGifFiles(URI baseUri) throws IOException, InterruptedException {
        Answer gif = RecordImageApiChecks.get(baseUri, FILES + "mediatest.gif" + RecordImageApiChecks.GIF);
        assertEquals(200, gif.status());
        assertEquals("GIF8", new String(gif.body(), 0, 4, StandardCharsets.ISO_8859_1));
        assertEquals(404, RecordImageApiChecks.get(baseUri, FILES + "mediatest.jpg" + RecordImageApiChecks.GIF).status());

        Path fake = Files.copy(cmsMediaFolder().resolve("mediatest.jpg"), cmsMediaFolder().resolve("jpeg-als-gif.gif"));
        try {
            assertEquals(404, RecordImageApiChecks.get(baseUri, FILES + "jpeg-als-gif.gif" + RecordImageApiChecks.GIF).status());
        } finally {
            Files.deleteIfExists(fake);
        }
    }

    /**
     * Checks that traversal names are rejected on every file route, and that the files are delivered with unchanged content type and sandbox
     * headers.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request or a fixture fails
     * @throws InterruptedException if interrupted
     */
    public static void assertFileRoutesConfined(URI baseUri) throws IOException, InterruptedException {
        List<String> failures = new ArrayList<>();
        String folderName = cmsMediaFolder().getFileName().toString();
        for (String extension : FILE_EXTENSIONS) {
            for (String name : List.of("..%2F..%2Fetc%2Fhostname." + extension, "..U002F..U002FetcU002Fhostname." + extension,
                    "..U005C..U005Cx." + extension, "%2E%2E%2F" + folderName + "%2Fmediatest." + extension, "sub/mediatest." + extension,
                    "fehlt." + extension)) {
                RecordImageApiChecks.checkRejected(baseUri, FILES + name, failures);
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));

        Answer pdf = RecordImageApiChecks.get(baseUri, FILES + "mediatest.pdf");
        assertEquals(200, pdf.status());
        assertEquals("application/pdf", pdf.header(HEADER_CONTENT_TYPE));
        assertEquals("%PDF", new String(pdf.body(), 0, 4, StandardCharsets.ISO_8859_1));

        Path svg = Files.writeString(cmsMediaFolder().resolve("zeichnung 50%.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\"/>");
        Path html = Files.writeString(cmsMediaFolder().resolve("fragment.html"), "<p>fragment</p>");
        try {
            // Files the viewer streams itself follow the file rules, which allow a percent sign
            Answer svgAnswer = RecordImageApiChecks.get(baseUri, FILES + "zeichnung%2050%25.svg");
            assertEquals(200, svgAnswer.status());
            assertEquals("image/svg+xml", svgAnswer.header(HEADER_CONTENT_TYPE));
            assertEquals("sandbox", svgAnswer.header(HEADER_CSP));
            assertEquals("nosniff", svgAnswer.header(HEADER_NOSNIFF));

            Answer htmlAnswer = RecordImageApiChecks.get(baseUri, FILES + "fragment.html");
            assertEquals(200, htmlAnswer.status());
            assertTrue(htmlAnswer.header(HEADER_CONTENT_TYPE).startsWith("text/html"), htmlAnswer.header(HEADER_CONTENT_TYPE));
            assertEquals("sandbox", htmlAnswer.header(HEADER_CSP));
            assertEquals("nosniff", htmlAnswer.header(HEADER_NOSNIFF));
            assertTrue(htmlAnswer.text().contains("fragment"));
        } finally {
            Files.deleteIfExists(svg);
            Files.deleteIfExists(html);
        }
    }
}
