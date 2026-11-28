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

/**
 * Canonicalizes client-supplied media file names in a single decoding pass.
 */
public final class MediaFileName {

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
        String name = decode(rawEncodedSegment);
        if (name.indexOf('$') >= 0) {
            throw new InvalidMediaFileNameException("File name contains a forbidden character");
        }
        validate(name);
        return name;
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
            validate(part);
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
        if (rawEncodedPath == null) {
            throw new InvalidMediaFileNameException("File name is missing");
        }
        List<String> ret = new ArrayList<>();
        for (String segment : rawEncodedPath.split("/", -1)) {
            ret.add(canonicalize(segment));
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

    private static void validate(String name) {
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            throw new InvalidMediaFileNameException("File name is empty or a relative path reference");
        }
        for (int i = 0; i < name.length(); ++i) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c == '%' || c <= 0x1F || c == 0x7F) {
                throw new InvalidMediaFileNameException("File name contains a forbidden character");
            }
        }
        if (FORBIDDEN_ESCAPE.matcher(name).find()) {
            throw new InvalidMediaFileNameException("File name contains a forbidden escape sequence");
        }
        if (name.getBytes(StandardCharsets.UTF_8).length > MAX_SEGMENT_BYTES) {
            throw new InvalidMediaFileNameException("File name is too long");
        }
    }
}
