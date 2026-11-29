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

    /**
     * @see MediaFileName#canonicalize(String, MediaFileName.Profile)
     * @verifies accept percent colon and dollar in file profile only
     */
    @Test
    void canonicalize_shouldAcceptPercentColonAndDollarInFileProfileOnly() {
        for (String[] name : List.of(new String[] { "50%25.pdf", "50%.pdf" }, new String[] { "x:y.pdf", "x:y.pdf" },
                new String[] { "a$b.pdf", "a$b.pdf" }, new String[] { "a%2Bb.pdf", "a+b.pdf" }, new String[] { "aU002Fb.pdf", "aU002Fb.pdf" })) {
            assertEquals(name[1], MediaFileName.canonicalize(name[0], MediaFileName.Profile.FILE), name[0]);
            if (!name[1].equals("a+b.pdf")) {
                assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalize(name[0], MediaFileName.Profile.STRICT), name[0]);
            }
        }
        assertEquals("a+b.pdf", MediaFileName.canonicalize("a%2Bb.pdf", MediaFileName.Profile.STRICT));
    }

    /**
     * @see MediaFileName#canonicalize(String, MediaFileName.Profile)
     * @verifies reject forbidden input in both profiles
     */
    @ParameterizedTest
    @ValueSource(strings = { "", "%2F", "a%2Fb", "a%5Cb", "..%2Fx", "a%00b", "a%1Fb", "a%7Fb", "%C3%28", "%", "a%2", "%G1", "%C0%AF", ".", "..",
            "%2E%2E", "a%EF%BF%BDb.pdf" })
    void canonicalize_shouldRejectForbiddenInputInBothProfiles(String raw) {
        for (MediaFileName.Profile profile : MediaFileName.Profile.values()) {
            assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalize(raw, profile), profile + " " + raw);
        }
        assertThrows(InvalidMediaFileNameException.class,
                () -> MediaFileName.canonicalize("a".repeat(MediaFileName.MAX_SEGMENT_BYTES + 1), MediaFileName.Profile.FILE));
    }

    /**
     * @see MediaFileName#canonicalize(String, MediaFileName.Profile)
     * @verifies decode file profile exactly once
     */
    @Test
    void canonicalize_shouldDecodeFileProfileExactlyOnce() {
        assertEquals("%2F.pdf", MediaFileName.canonicalize("%252F.pdf", MediaFileName.Profile.FILE));
        assertEquals("a b.pdf", MediaFileName.canonicalize("a+b.pdf", MediaFileName.Profile.FILE));
        assertEquals("%25", MediaFileName.canonicalize("%2525", MediaFileName.Profile.FILE));
    }

    /**
     * @see MediaFileName#canonicalizePath(String, MediaFileName.Profile)
     * @verifies check each segment with the rules of the profile
     */
    @Test
    void canonicalizePath_shouldCheckEachSegmentWithTheRulesOfTheProfile() {
        assertEquals(List.of("task1", "50%.pdf"), MediaFileName.canonicalizePath("task1/50%25.pdf", MediaFileName.Profile.FILE));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizePath("task1/50%25.pdf", MediaFileName.Profile.STRICT));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizePath("task1/../x", MediaFileName.Profile.FILE));
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizePath("task1/a%2Fb", MediaFileName.Profile.FILE));
    }

    /**
     * @see MediaFileName#requireValid(String, MediaFileName.Profile)
     * @verifies return name unchanged without decoding
     */
    @Test
    void requireValid_shouldReturnNameUnchangedWithoutDecoding() {
        assertEquals("a+b 50%25.pdf", MediaFileName.requireValid("a+b 50%25.pdf", MediaFileName.Profile.FILE));
        assertEquals("a+b c.jpg", MediaFileName.requireValid("a+b c.jpg", MediaFileName.Profile.STRICT));
    }

    /**
     * @see MediaFileName#requireValid(String, MediaFileName.Profile)
     * @verifies reject forbidden input in both profiles
     */
    @ParameterizedTest
    @ValueSource(strings = { "", ".", "..", "a/b", "a\\b", "a\u0000b", "a\u007Fb" })
    void requireValid_shouldRejectForbiddenInputInBothProfiles(String name) {
        for (MediaFileName.Profile profile : MediaFileName.Profile.values()) {
            assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.requireValid(name, profile), profile + " " + name);
        }
        for (String strictOnly : List.of("a:b.jpg", "a%b.jpg", "a$b.jpg", "aU002Fb.jpg")) {
            assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.requireValid(strictOnly, MediaFileName.Profile.STRICT), strictOnly);
            assertEquals(strictOnly, MediaFileName.requireValid(strictOnly, MediaFileName.Profile.FILE));
        }
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.requireValid(null, MediaFileName.Profile.FILE));
    }

    /**
     * @see MediaFileName#canonicalizeUrl(String)
     * @verifies decode once and resolve escapes once
     */
    @Test
    void canonicalizeUrl_shouldDecodeOnceAndResolveEscapesOnce() {
        assertEquals("file:///opt/cms media/a b.jpg", MediaFileName.canonicalizeUrl("file:U002FU002FU002FoptU002Fcms%20mediaU002Fa%20b.jpg"));
        assertEquals("https://example.org/a.jpg?x=1|2\\3",
                MediaFileName.canonicalizeUrl("https:U002FU002Fexample.orgU002Fa.jpgU003Fx=1U007C2U005C3"));
        // The text that resolving an escape produces is not resolved again
        assertEquals("http://h/U/002F.jpg", MediaFileName.canonicalizeUrl("http:U002FU002FhU002FUU002F002F.jpg"));
    }

    /**
     * @see MediaFileName#canonicalizeUrl(String)
     * @verifies keep literal plus
     */
    @Test
    void canonicalizeUrl_shouldKeepLiteralPlus() {
        assertEquals("http://h/a+b c+d.jpg", MediaFileName.canonicalizeUrl("http:U002FU002FhU002Fa+b%20cU002Bd.jpg"));
    }

    /**
     * @see MediaFileName#canonicalizeUrl(String)
     * @verifies reject double encoded or double escaped input
     */
    @ParameterizedTest
    @ValueSource(strings = { "http:U0025U002FU002F10.0.0.1U002Fx.jpg", "http:U00252FU00252F10.0.0.1U00252Fx.jpg",
            "http:%252F%252F10.0.0.1%252Fx.jpg", "http:U002FU002F10.0.0.1U002Fx%25.jpg", "http:U002FU002FhU002FaU0025.jpg" })
    void canonicalizeUrl_shouldRejectDoubleEncodedOrDoubleEscapedInput(String raw) {
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizeUrl(raw));
    }

    /**
     * @see MediaFileName#canonicalizeUrl(String)
     * @verifies reject control characters and invalid encodings
     */
    @ParameterizedTest
    @ValueSource(strings = { "", "http:U002FU002FhU002Fa%00.jpg", "http:U002FU002FhU002Fa%0A.jpg", "http:U002FU002FhU002Fa%7F.jpg",
            "http:U002FU002FhU002Fa%zz.jpg", "http:U002FU002FhU002Fa%E4.jpg", "http:U002FU002FhU002Fa%" })
    void canonicalizeUrl_shouldRejectControlCharactersAndInvalidEncodings(String raw) {
        assertThrows(InvalidMediaFileNameException.class, () -> MediaFileName.canonicalizeUrl(raw));
    }

    /**
     * @see MediaFileName#canonicalizeUrl(String)
     * @verifies accept non ascii characters
     */
    @Test
    void canonicalizeUrl_shouldAcceptNonAsciiCharacters() {
        assertEquals("https://example.org/Bild ä.jpg", MediaFileName.canonicalizeUrl("https:U002FU002Fexample.orgU002FBild%20%C3%A4.jpg"));
    }
}
