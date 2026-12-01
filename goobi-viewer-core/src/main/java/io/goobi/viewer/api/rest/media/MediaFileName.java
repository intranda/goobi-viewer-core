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

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import io.goobi.viewer.controller.StringTools;

/**
 * Canonicalizes client-supplied media file names in a single decoding pass.
 *
 * <p>Two profiles apply, depending on who reads the file (see {@link MediaFileKind#canonicalizationProfile()}):
 * <ul>
 * <li>{@link Profile#STRICT} for files handed to the content server: <code>$</code> separates the pages of a page range pdf, and
 * <code>%</code>, <code>:</code> and the escape notations <code>U002F</code> etc. are rejected as well, so that a file name cannot be read in
 * two ways.</li>
 * <li>{@link Profile#FILE} for files the viewer reads itself, whose names come from customers and may contain these characters.</li>
 * </ul>
 * Both reject empty names, <code>.</code> and <code>..</code>, slashes, backslashes, control characters, invalid UTF-8 and segments longer than
 * {@link #MAX_SEGMENT_BYTES}.
 */
public final class MediaFileName {

    /**
     * Rule set for client-supplied file names.
     */
    public enum Profile {
        /** Rules for files handed to the content server. */
        STRICT,
        /** Rules for files the viewer reads and delivers itself. */
        FILE
    }

    /** Maximum length of a single file name segment in UTF-8 bytes. */
    public static final int MAX_SEGMENT_BYTES = 255;

    /** Unicode escape notations of characters that must not appear in a file name (slash, backslash, question mark, percent, pipe, plus). */
    private static final Pattern FORBIDDEN_ESCAPE = Pattern.compile("(?i)U00(2F|5C|3F|25|7C|2B)");

    private static final char REPLACEMENT_CHAR = '�';

    private MediaFileName() {
    }

    /**
     * Decodes a raw percent-encoded path segment exactly once and validates the result.
     *
     * <p>The name is not trimmed; spaces, also leading ones, are preserved. Invalid UTF-8 is detected through the replacement character
     * U+FFFD that {@link URLDecoder} substitutes, so a literal U+FFFD in the name is rejected as well.
     *
     * @param rawEncodedSegment raw, still percent-encoded segment
     * @return decoded file name
     * @throws InvalidMediaFileNameException if the name violates the rules
     * @should decode plus as space
     * @should decode percent twenty as space
     * @should keep literal plus when encoded
     * @should keep leading space
     * @should accept real world characters
     * @should accept dot dot inside name
     * @should reject forbidden input
     * @should reject replacement character
     * @should reject segment exceeding max bytes
     * @should accept segment of max bytes
     */
    public static String canonicalize(String rawEncodedSegment) {
        return canonicalize(rawEncodedSegment, Profile.STRICT);
    }

    /**
     * Decodes a raw percent-encoded path segment exactly once and validates the result with the rules of the given profile.
     *
     * @param rawEncodedSegment raw, still percent-encoded segment
     * @param profile rule set
     * @return decoded file name
     * @throws InvalidMediaFileNameException if the name violates the rules
     * @should accept percent colon and dollar in file profile only
     * @should reject forbidden input in both profiles
     * @should decode file profile exactly once
     */
    public static String canonicalize(String rawEncodedSegment, Profile profile) {
        return requireValid(decode(rawEncodedSegment), profile);
    }

    /**
     * Validates an already decoded file name with the rules of the given profile, without decoding it.
     *
     * <p>For names that do not come from a URL path, such as file names of multipart form fields.
     *
     * @param decodedName decoded file name
     * @param profile rule set
     * @return the unchanged name
     * @throws InvalidMediaFileNameException if the name is missing or violates the rules
     * @should return name unchanged without decoding
     * @should reject forbidden input in both profiles
     */
    public static String requireValid(String decodedName, Profile profile) {
        if (decodedName == null) {
            throw new InvalidMediaFileNameException("File name is missing");
        }
        if (profile == Profile.STRICT && decodedName.indexOf('$') >= 0) {
            throw new InvalidMediaFileNameException("File name contains a forbidden character");
        }
        validate(decodedName, profile);
        return decodedName;
    }

    /**
     * Decodes a raw percent-encoded segment once, splits it at the dollar sign and validates each part.
     *
     * @param rawEncodedSegment raw, still percent-encoded segment
     * @return decoded file names in order
     * @throws InvalidMediaFileNameException if the segment or one of its parts violates the rules
     * @should split at dollar and check each part
     */
    public static List<String> canonicalizeMulti(String rawEncodedSegment) {
        String decoded = decode(rawEncodedSegment);
        List<String> ret = new ArrayList<>();
        for (String part : decoded.split("\\$", -1)) {
            validate(part, Profile.STRICT);
            ret.add(part);
        }
        return ret;
    }

    /**
     * Splits a raw path at the slash before decoding and canonicalizes each segment.
     *
     * @param rawEncodedPath raw, still percent-encoded path
     * @return decoded segments in order
     * @throws InvalidMediaFileNameException if one of the segments violates the rules
     * @should check each segment
     */
    public static List<String> canonicalizePath(String rawEncodedPath) {
        return canonicalizePath(rawEncodedPath, Profile.STRICT);
    }

    /**
     * Splits a raw path at the slash before decoding and canonicalizes each segment with the rules of the given profile.
     *
     * @param rawEncodedPath raw, still percent-encoded path
     * @param profile rule set
     * @return decoded segments in order
     * @throws InvalidMediaFileNameException if one of the segments violates the rules
     * @should check each segment with the rules of the profile
     */
    public static List<String> canonicalizePath(String rawEncodedPath, Profile profile) {
        if (rawEncodedPath == null) {
            throw new InvalidMediaFileNameException("File name is missing");
        }
        List<String> ret = new ArrayList<>();
        for (String segment : rawEncodedPath.split("/", -1)) {
            ret.add(canonicalize(segment, profile));
        }
        return ret;
    }

    /**
     * Decodes the raw percent-encoded url parameter of an external image exactly once and resolves the escape notations of the viewer
     * (<code>U002F</code>, <code>U005C</code>, <code>U007C</code>, <code>U003F</code>, <code>U0025</code>, <code>U002B</code>) exactly once.
     *
     * <p>A <code>+</code> stays a plus sign, as in a url path. The result is the plain url without any percent encoding, so it must not contain
     * a <code>%</code>: one would stem from an encoding that is meant to be decoded a second time, such as <code>U00252F</code> or
     * <code>%252F</code>.
     *
     * @param rawEncodedSegment raw, still percent-encoded path parameter
     * @return the plain url
     * @throws InvalidMediaFileNameException if the parameter is empty, contains an invalid percent escape or invalid UTF-8, or the plain url
     *             contains a percent sign or a control character
     * @should decode once and resolve escapes once
     * @should keep literal plus
     * @should reject double encoded or double escaped input
     * @should reject control characters and invalid encodings
     * @should accept non ascii characters
     */
    public static String canonicalizeUrl(String rawEncodedSegment) {
        String decoded = decode(rawEncodedSegment == null ? null : rawEncodedSegment.replace("+", "%2B"));
        String ret = StringTools.unescapeCriticalUrlChracters(decoded);
        for (int i = 0; i < ret.length(); ++i) {
            char c = ret.charAt(i);
            if (c == '%' || c <= 0x1F || c == 0x7F) {
                throw new InvalidMediaFileNameException("Url contains a forbidden character");
            }
        }
        return ret;
    }

    private static String decode(String raw) {
        if (raw == null || raw.isEmpty()) {
            throw new InvalidMediaFileNameException("File name is empty");
        }
        String decoded;
        try {
            decoded = URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new InvalidMediaFileNameException("File name contains an invalid percent escape", e);
        }
        // URLDecoder silently substitutes malformed UTF-8 sequences with the replacement character
        if (decoded.indexOf(REPLACEMENT_CHAR) >= 0) {
            throw new InvalidMediaFileNameException("File name is not valid UTF-8");
        }
        return decoded;
    }

    private static void validate(String name, Profile profile) {
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            throw new InvalidMediaFileNameException("File name is empty or a relative path reference");
        }
        boolean strict = profile == Profile.STRICT;
        for (int i = 0; i < name.length(); ++i) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c <= 0x1F || c == 0x7F || strict && (c == ':' || c == '%')) {
                throw new InvalidMediaFileNameException("File name contains a forbidden character");
            }
        }
        if (strict && FORBIDDEN_ESCAPE.matcher(name).find()) {
            throw new InvalidMediaFileNameException("File name contains a forbidden escape sequence");
        }
        if (name.getBytes(StandardCharsets.UTF_8).length > MAX_SEGMENT_BYTES) {
            throw new InvalidMediaFileNameException("File name is too long");
        }
    }
}
