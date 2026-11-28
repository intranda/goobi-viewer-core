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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class MediaFileNameTest {

    static Stream<String> realWorldNames() {
        return Stream.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_LEADING_SPACE, MediaTestRecords.NAME_COMMA,
                MediaTestRecords.NAME_PARENS, MediaTestRecords.NAME_UMLAUT, MediaTestRecords.NAME_APOS, MediaTestRecords.NAME_AT,
                MediaTestRecords.NAME_EQ, MediaTestRecords.NAME_BANG, MediaTestRecords.NAME_AMP, MediaTestRecords.NAME_PLUS,
                MediaTestRecords.NAME_DOTDOT, MediaTestRecords.NAME_GIF, MediaTestRecords.NAME_FAKE_GIF, MediaTestRecords.NAME_TIF);
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies decode plus as space
     */
    @Test
    void canonicalize_shouldDecodePlusAsSpace() {
        assertEquals("seite 01.jpg", MediaFileName.canonicalize("seite+01.jpg"));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies decode percent twenty as space
     */
    @Test
    void canonicalize_shouldDecodePercentTwentyAsSpace() {
        assertEquals("seite 01.jpg", MediaFileName.canonicalize("seite%2001.jpg"));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies keep literal plus when encoded
     */
    @Test
    void canonicalize_shouldKeepLiteralPlusWhenEncoded() {
        assertEquals("03+04_11.jpg", MediaFileName.canonicalize("03%2B04_11.jpg"));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies keep leading space
     */
    @Test
    void canonicalize_shouldKeepLeadingSpace() {
        assertEquals(" 00000002.jpg", MediaFileName.canonicalize("+00000002.jpg"));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies accept real world characters
     */
    @ParameterizedTest
    @MethodSource("realWorldNames")
    void canonicalize_shouldAcceptRealWorldCharacters(String name) {
        assertEquals(name, MediaFileName.canonicalize(URLEncoder.encode(name, StandardCharsets.UTF_8)));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies accept dot dot inside name
     */
    @Test
    void canonicalize_shouldAcceptDotDotInsideName() {
        assertEquals("00000012..jpg", MediaFileName.canonicalize("00000012..jpg"));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies reject forbidden input
     */
    @ParameterizedTest
    @ValueSource(strings = { "", "%2F", "a%2Fb", "a%5Cb", "a%3Ab", "..%2Fx", "%252F", "..U002Fx.tif", "xu002fy", "aU005Cb", "aU003Fb",
            "aU0025b", "aU007Cb", "aU002Bb", "U00252F", "a%00b", "a%1Fb", "a%7Fb", "%C3%28", "%", "a%2", "%G1", "%C0%AF", "%E0%80%AF", ".", "..",
            "%2E%2E", "x:U005Cdatei.tif", "a$b" })
    void canonicalize_shouldRejectForbiddenInput(String raw) {
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalize(raw));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies reject replacement character
     */
    @Test
    void canonicalize_shouldRejectReplacementCharacter() {
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalize("a%EF%BF%BDb.jpg"));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies reject segment exceeding max bytes
     */
    @Test
    void canonicalize_shouldRejectSegmentExceedingMaxBytes() {
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalize("a".repeat(MediaFileName.MAX_SEGMENT_BYTES + 1)));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalize("%C3%A4".repeat(128)));
    }

    /**
     * @see MediaFileName#canonicalize(String)
     * @verifies accept segment of max bytes
     */
    @Test
    void canonicalize_shouldAcceptSegmentOfMaxBytes() {
        assertEquals("a".repeat(MediaFileName.MAX_SEGMENT_BYTES), MediaFileName.canonicalize("a".repeat(MediaFileName.MAX_SEGMENT_BYTES)));
        assertEquals("ä".repeat(127) + "a", MediaFileName.canonicalize("%C3%A4".repeat(127) + "a"));
    }

    /**
     * @see MediaFileName#canonicalizeMulti(String)
     * @verifies split at dollar and check each part
     */
    @Test
    void canonicalizeMulti_shouldSplitAtDollarAndCheckEachPart() {
        assertEquals(List.of("a.jpg", "b c.jpg"), MediaFileName.canonicalizeMulti("a.jpg$b+c.jpg"));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizeMulti("a.jpg$$b.jpg"));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizeMulti("a.jpg$..%2Fb"));
    }

    /**
     * @see MediaFileName#canonicalizePath(String)
     * @verifies check each segment
     */
    @Test
    void canonicalizePath_shouldCheckEachSegment() {
        assertEquals(List.of("modell", "textur.jpg"), MediaFileName.canonicalizePath("modell/textur.jpg"));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizePath("modell/../x"));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizePath("modell%2F..%2Fx"));
    }
}
