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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import jakarta.ws.rs.BadRequestException;

class RepresentativeImageForwardTest {

    /**
     * @see RepresentativeImageForward#requireValidImageParameters(String, String, String, String, String)
     * @verifies accept valid iiif parameters
     */
    @Test
    void requireValidImageParameters_shouldAcceptValidIiifParameters() {
        String[][] valid = { { "full", "max", "0", "default", "jpg" }, { "square", "full", "90", "gray", "png" },
                { "0,0,100,100", "!200,200", "!180", "color", "tif" }, { "pct:10.5,20,30,40", "pct:50", "22.5", "bitonal", "webp" },
                { "full", "^max", "-90", "default", "jpg" }, { "full", ",200", "0", "default", "jpg" }, { "full", "200,", "0", "default", "jpg" },
                { "full", "^!1200,1400", "0", "default", "jpg" } };
        for (String[] p : valid) {
            assertDoesNotThrow(() -> RepresentativeImageForward.requireValidImageParameters(p[0], p[1], p[2], p[3], p[4]), String.join("/", p));
        }
    }

    /**
     * @see RepresentativeImageForward#requireValidImageParameters(String, String, String, String, String)
     * @verifies throw BadRequestException if a parameter contains a query or path delimiter
     */
    @Test
    void requireValidImageParameters_shouldThrowBadRequestExceptionIfAParameterContainsAQueryOrPathDelimiter() {
        // GVC-2026-33: JAX-RS has already decoded "%3F" to "?" and "%252F" to "%2F"
        String[] payloads = { "full.pdf?images=file:%2F%2F%2Fetc%2Fhostname%3F.pdf&x=", "%2E%2E%2F%2E%2E%2FWEB-INF%2Fweb.xml?", "a/b", "a;b",
                "a#b", "a b", "a\\b", "a%3Fb" };
        for (String payload : payloads) {
            assertThrows(BadRequestException.class,
                    () -> RepresentativeImageForward.requireValidImageParameters(payload, "max", "0", "default", "jpg"), payload);
            assertThrows(BadRequestException.class,
                    () -> RepresentativeImageForward.requireValidImageParameters("full", payload, "0", "default", "jpg"), payload);
            assertThrows(BadRequestException.class,
                    () -> RepresentativeImageForward.requireValidImageParameters("full", "max", payload, "default", "jpg"), payload);
            assertThrows(BadRequestException.class,
                    () -> RepresentativeImageForward.requireValidImageParameters("full", "max", "0", payload, "jpg"), payload);
            assertThrows(BadRequestException.class,
                    () -> RepresentativeImageForward.requireValidImageParameters("full", "max", "0", "default", payload), payload);
        }
    }

    /**
     * @see RepresentativeImageForward#requireValidImageParameters(String, String, String, String, String)
     * @verifies throw BadRequestException if a parameter is a dot segment
     */
    @Test
    void requireValidImageParameters_shouldThrowBadRequestExceptionIfAParameterIsADotSegment() {
        assertThrows(BadRequestException.class, () -> RepresentativeImageForward.requireValidImageParameters("..", "max", "0", "default", "jpg"));
        assertThrows(BadRequestException.class, () -> RepresentativeImageForward.requireValidImageParameters("full", ".", "0", "default", "jpg"));
        assertThrows(BadRequestException.class,
                () -> RepresentativeImageForward.requireValidImageParameters("full", "max", "..", "default", "jpg"));
    }

    /**
     * @see RepresentativeImageForward#requireValidImageParameters(String, String, String, String, String)
     * @verifies throw BadRequestException if a parameter is null or empty
     */
    @Test
    void requireValidImageParameters_shouldThrowBadRequestExceptionIfAParameterIsNullOrEmpty() {
        assertThrows(BadRequestException.class, () -> RepresentativeImageForward.requireValidImageParameters(null, "max", "0", "default", "jpg"));
        assertThrows(BadRequestException.class, () -> RepresentativeImageForward.requireValidImageParameters("full", "", "0", "default", "jpg"));
        assertThrows(BadRequestException.class, () -> RepresentativeImageForward.requireValidImageParameters("full", "max", "0", "default", null));
    }

    /**
     * @see RepresentativeImageForward#requireSafeForwardUrl(String, String)
     * @verifies return forward url if safe
     */
    @Test
    void requireSafeForwardUrl_shouldReturnForwardUrlIfSafe() {
        String url = "/api/v1/records/PPN1/files/images/00000001.tif/full/!200,200/0/default.jpg";
        assertEquals(url, RepresentativeImageForward.requireSafeForwardUrl(url, "/api/v1/records/"));
    }

    /**
     * @see RepresentativeImageForward#requireSafeForwardUrl(String, String)
     * @verifies throw BadRequestException if forward url contains query string or dot segment
     */
    @Test
    void requireSafeForwardUrl_shouldThrowBadRequestExceptionIfForwardUrlContainsQueryStringOrDotSegment() {
        for (String url : new String[] { "/api/v1/records/PPN1/files/images/1.tif/full.pdf?images=file:///etc/hostname",
                "/api/v1/records/PPN1/files/images/1.tif/../../../../WEB-INF/web.xml", "/api/v1/records/PPN1/files/images/1.tif/./x.jpg",
                "/api/v1/records/PPN1;x/files/images/1.tif/info.json", "/api/v1/records/PPN1/files/images/1.tif/a#b.jpg", null }) {
            assertThrows(BadRequestException.class, () -> RepresentativeImageForward.requireSafeForwardUrl(url, "/api/v1/records/"), url);
        }
    }

    /**
     * @see RepresentativeImageForward#requireSafeForwardUrl(String, String)
     * @verifies throw BadRequestException if forward url does not start with expected prefix
     */
    @Test
    void requireSafeForwardUrl_shouldThrowBadRequestExceptionIfForwardUrlDoesNotStartWithExpectedPrefix() {
        assertThrows(BadRequestException.class, () -> RepresentativeImageForward.requireSafeForwardUrl("/WEB-INF/web.xml", "/api/v1/records/"));
    }
}
