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
package io.goobi.viewer.controller;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.IntegerRange;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.commons.text.similarity.FuzzyScore;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.managedbeans.utils.BeanUtils;

/**
 * Utility class providing string manipulation, conversion, and sanitisation helpers used throughout the viewer.
 */
public final class StringTools {

    private static final Logger logger = LogManager.getLogger(StringTools.class);

    /** Constant <code>REGEX_QUOTATION_MARKS="\"[^()]*?\""</code>. */
    public static final String REGEX_QUOTATION_MARKS = "\"[^()]*?\"";
    /** Constant <code>REGEX_PARENTHESES="\\([^()]*\\)"</code>. */
    public static final String REGEX_PARENTHESES = "\\([^()]*\\)";
    /** Constant <code>REGEX_PARENTESES_DATES="\\([\\w|\\s|\\-|\\.|\\?]+\\)"</code>. */
    public static final String REGEX_PARENTESES_DATES = "\\([\\w|\\s|\\-|\\.|\\?]+\\)";
    /** Constant <code>REGEX_BRACES="\\{(\\w+)\\}"</code>. */
    public static final String REGEX_BRACES = "\\{(\\w+)\\}";
    /** Constant <code>REGEX_WORDS="[a-zäáàâöóòôüúùûëéèêßñ0123456789]+"</code>. */
    public static final String REGEX_WORDS = "[\\wäáàâöóòôüúùûëéèêßñ]+";
    /** Pre-compiled Pattern for {@link #REGEX_WORDS}. */
    public static final Pattern PATTERN_REGEX_WORDS = Pattern.compile(REGEX_WORDS);
    /** Constant <code>DEFAULT_ENCODING="UTF-8"</code>. */
    public static final String DEFAULT_ENCODING = StandardCharsets.UTF_8.name();
    /** Constant <code>DEFAULT_CHARSET="UTF-8"</code>. */
    public static final Charset DEFAULT_CHARSET = StandardCharsets.UTF_8;
    /** Number of leading code unit pairs inspected to recognise UTF-16 without byte order mark. */
    private static final int UTF16_SAMPLE_PAIRS = 30;
    /** Shared CSPRNG for security token generation. */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    /** Constant <code>SLASH_REPLACEMENT="U002F"</code>. */
    public static final String SLASH_REPLACEMENT = "U002F";
    /** Constant <code>BACKSLASH_REPLACEMENT="U005C"</code>. */
    public static final String BACKSLASH_REPLACEMENT = "U005C";
    /** Constant <code>PIPE_REPLACEMENT="U007C"</code>. */
    public static final String PIPE_REPLACEMENT = "U007C";
    /** Constant <code>QUESTION_MARK_REPLACEMENT="U003F"</code>. */
    public static final String QUESTION_MARK_REPLACEMENT = "U003F";
    /** Constant <code>PERCENT_REPLACEMENT="U0025"</code>. */
    public static final String PERCENT_REPLACEMENT = "U0025";
    /** Constant <code>PLUS_REPLACEMENT="U0025"</code>. */
    public static final String PLUS_REPLACEMENT = "U002B";

    /**
     * Private construct to prevent instantiation.
     */
    private StringTools() {
        //
    }

    /**
     * Escape url for submitted form data. A space is encoded as '+'.
     *
     * @param string String to encode
     * @return URL-encoded string
     */
    public static String encodeUrl(String string) {
        return encodeUrl(string, false);
    }

    /**
     * encodeUrl.
     *
     * @param string String to encode
     * @param escapeCriticalUrlCharacters If true, slashes etc. will be manually escaped prior to URL encoding
     * @return URL-encoded string
     */
    public static String encodeUrl(final String string, boolean escapeCriticalUrlCharacters) {
        if (StringUtils.isEmpty(string)) {
            return string;
        }

        String ret = string;
        if (escapeCriticalUrlCharacters) {
            ret = BeanUtils.escapeCriticalUrlChracters(ret);
        }
        try {
            return URLEncoder.encode(ret, StringTools.DEFAULT_ENCODING);
        } catch (UnsupportedEncodingException e) {
            logger.error("Unable to encode '{}' with {}", ret, StringTools.DEFAULT_ENCODING);
            return ret;
        }
    }

    /**
     * decodeUrl.
     *
     * @param string URL-encoded string to decode
     * @return the URL-decoded version of the input string, or the original if decoding fails
     */
    public static String decodeUrl(final String string) {
        if (string == null) {
            return string;
        }

        String encodedString = string;
        String ret = null;
        try {
            do {
                ret = encodedString;
                encodedString = URLDecoder.decode(ret, "utf-8");
            } while (!encodedString.equals(ret));
            return unescapeCriticalUrlChracters(ret);
        } catch (NullPointerException | UnsupportedEncodingException e) {
            return ret;
        }
    }

    /**
     * Finds the first String matching a regex within another string and return it as an {@link java.util.Optional}.
     *
     * @param text The String in which to search
     * @param regex The regex to search for
     * @param group capture group index to return
     * @return An optional containing the first String within the {@code text} matched by {@code regex}, or an empty optional if no match was found
     */
    public static Optional<String> findFirstMatch(String text, String regex, int group) {
        Matcher matcher = Pattern.compile(regex).matcher(text);
        if (matcher.find()) {
            return Optional.of(matcher.group(group));
        }

        return Optional.empty();
    }

    /**
     *
     * @param s {@link String} to match
     * @param candidates List of {@link String}s with possible matches
     * @param language Language for scoring; English will be used, if no {@link Locale} can be matched for given language
     * @return Best matching string; null if none found
     * @should throw IllegalArgumentException if s is null
     * @should throw IllegalArgumentException if candidates is null
     * @should return best match
     * @should return null if no matches found
     */
    public static String findBestMatch(String s, List<String> candidates, String language) {
        if (s == null) {
            throw new IllegalArgumentException("s may not be null");
        }
        if (candidates == null) {
            throw new IllegalArgumentException("candidates may not be null");
        }

        FuzzyScore fs = new FuzzyScore(StringUtils.isNotEmpty(language) ? Locale.forLanguageTag(language) : Locale.ENGLISH);
        String ret = null;
        int topScore = 0;
        for (String c : candidates) {
            int score = fs.fuzzyScore(s, c);
            if (score > topScore) {
                topScore = score;
                ret = c;
            }
        }
        logger.trace("best match for {}: {}", s, ret);

        return ret;
    }

    /**
     * Escapes special HTML characters in the given string.
     *
     * @param str input string to escape
     * @return the input string with HTML special characters replaced by their entity equivalents
     * @should replace angle brackets, quotes, and ampersands with HTML entities
     */
    public static String escapeHtmlChars(String str) {
        return replaceCharacters(str, new String[] { "&", "\"", "<", ">" }, new String[] { "&amp;", "&quot;", "&lt;", "&gt;" });
    }

    /**
     * Escapes &lt;&gt; in the given string.
     *
     * @param str input string whose angle brackets should be escaped
     * @return the input string with &lt; and &gt; replaced by their HTML entity equivalents
     */
    public static String escapeHtmlLtGt(String str) {
        return replaceCharacters(str, new String[] { "<", ">" }, new String[] { "&lt;", "&gt;" });
    }

    /**
     * Replaces characters in included in <code>replace</code> with characters in <code>replaceWith</code> in the given string.
     *
     * @param str Input string to perform replacements on
     * @param replace Array of character sequences to search for
     * @param replaceWith Array of replacement strings, parallel to replace
     * @return String with replaced characters.
     * @should replace characters correctly
     */
    static String replaceCharacters(String str, String[] replace, String[] replaceWith) {
        if (str == null) {
            return null;
        }
        if (replace == null) {
            throw new IllegalArgumentException("replace may not be null");
        }
        if (replaceWith == null) {
            throw new IllegalArgumentException("replaceWith may not be null");
        }

        return StringUtils.replaceEach(str, replace, replaceWith);
    }

    /**
     * Removed diacritical marks from each letter in the given String.
     *
     * @param s input string to normalize
     * @return String without diacritical marks
     * @should strip accents from umlauts and accented characters while preserving eszett and base letters
     */
    public static String removeDiacriticalMarks(String s) {
        if (s == null) {
            throw new IllegalArgumentException("s may not be null");
        }

        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("[\\p{InCombiningDiacriticalMarks}\\p{IsLm}\\p{IsSk}]+", "");

    }

    public static String replaceCharacterVariants(String text) {
        return text.replace("ſ", "s")
                .replace("ø", "o")
                .replace("Ø", "O")
                .replace("Ł", "L")
                .replace("ł", "l")
                .replace("Ð", "D")
                .replace("ð", "d");

    }

    /**
     * Removes regular and HTML line breaks from the given String.
     *
     * @param s input string to strip of line breaks
     * @param replaceWith replacement string for each line break found
     * @return String without line breaks
     * @should strip CRLF sequences and join text with given replacement
     * @should replace all HTML br tag variants with the given replacement string
     */
    public static String removeLineBreaks(String s, final String replaceWith) {
        if (s == null) {
            throw new IllegalArgumentException("s may not be null");
        }

        String replacement = replaceWith;
        if (replacement == null) {
            replacement = "";
        }

        return s.replace("\r\n", replacement)
                .replace("\n", replacement)
                .replace("\r", replacement)
                .replace("<br>", replacement)
                .replaceAll("<br\\s*/>", replacement);
    }

    /**
     * Use this method to log user-controller variables that may contain pattern-breaking characters such as line breaks and tabs.
     *
     * @param s String to clean
     * @return String sans any logger pattern-breaking characters
     * @should replace tabs and line break characters with underscores
     */
    public static String stripPatternBreakingChars(String s) {
        if (s == null) {
            return null;
        }

        return s.replaceAll("[\n\r\t]", "_");
    }

    /**
     * Return the length of the given string, or 0 if the string is null.
     *
     * @param s string whose length should be determined
     * @return the length of the string if it exists, 0 otherwise
     */
    public static int getLength(String s) {
        if (StringUtils.isEmpty(s)) {
            return 0;
        }
        return s.length();
    }

    /**
     * Escapes the given string. Uses {@link org.apache.commons.lang3.StringEscapeUtils#escapeHtml4(String)} and additionally converts all line breaks
     * (\r\n, \r, \n) to html line breaks ({@code <br/>
     *  })
     *
     * @param text the text to escape
     * @return the escaped string
     */
    public static String escapeHtml(final String text) {
        if (text == null) {
            return null;
        }

        String ret = StringEscapeUtils.escapeHtml4(text);
        ret = ret.replace("\r\n", StringConstants.HTML_BR).replace("\r", StringConstants.HTML_BR).replace("\n", StringConstants.HTML_BR);
        return ret;
    }

    /**
     * escapeQuotes.
     *
     * @param s string whose single and double quotes should be escaped
     * @return the input string with single and double quotes preceded by a backslash
     * @should return expected value for given input
     */
    public static String escapeQuotes(final String s) {
        String ret = s;
        if (ret != null) {
            ret = ret.replaceAll("(?<!\\\\)'", "\\\\'");
            ret = ret.replaceAll("(?<!\\\\)\"", "\\\\\"");
        }
        return ret;
    }

    /**
     *
     * @param input String whose charset should be detected
     * @return Charset of the given input
     */
    public static String getCharset(String input) {
        return getCharset(input.getBytes());
    }

    /**
     * Determines the charset of the given bytes.
     *
     * <p>Byte order marks, UTF-16 without byte order mark and valid UTF-8 are recognised. Any other input is taken as single-byte Western
     * European text: windows-1252 if it contains bytes from the C1 range 0x80-0x9F, which ISO-8859-1 leaves unassigned, otherwise ISO-8859-1.
     *
     * @param bytes raw bytes whose charset should be detected
     * @return charset name
     * @should return UTF-8 for ASCII text
     * @should return UTF-8 if multibyte sequence truncated at end
     * @should return UTF-8 for empty input
     * @should detect UTF-32 by byte order mark
     */
    public static String getCharset(byte[] bytes) {
        String charset = getCharsetFromByteOrderMark(bytes);
        if (charset == null) {
            charset = guessUtf16WithoutByteOrderMark(bytes);
        }
        if (charset == null && isValidUtf8(bytes)) {
            charset = StandardCharsets.UTF_8.name();
        }
        if (charset == null) {
            charset = StandardCharsets.ISO_8859_1.name();
            for (byte b : bytes) {
                int value = b & 0xFF;
                if (value >= 0x80 && value <= 0x9F) {
                    charset = "windows-1252";
                    break;
                }
            }
        }
        return charset;
    }

    private static String getCharsetFromByteOrderMark(byte[] b) {
        if (b.length >= 4 && b[0] == 0 && b[1] == 0 && (b[2] & 0xFF) == 0xFE && (b[3] & 0xFF) == 0xFF) {
            return "UTF-32BE";
        }
        if (b.length >= 4 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE && b[2] == 0 && b[3] == 0) {
            return "UTF-32LE";
        }
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
            return StandardCharsets.UTF_8.name();
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) {
            return StandardCharsets.UTF_16BE.name();
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) {
            return StandardCharsets.UTF_16LE.name();
        }
        return null;
    }

    /**
     * Recognises UTF-16 text without byte order mark by its zero high bytes, which Latin script text has in most code units.
     */
    private static String guessUtf16WithoutByteOrderMark(byte[] b) {
        int pairs = Math.min(b.length / 2, UTF16_SAMPLE_PAIRS);
        if (pairs < 2) {
            return null;
        }
        int littleEndian = 0;
        int bigEndian = 0;
        for (int i = 0; i < pairs; i++) {
            byte first = b[2 * i];
            byte second = b[2 * i + 1];
            if (first != 0 && second == 0) {
                littleEndian++;
            } else if (first == 0 && second != 0) {
                bigEndian++;
            }
        }
        if (littleEndian * 2 > pairs) {
            return StandardCharsets.UTF_16LE.name();
        }
        if (bigEndian * 2 > pairs) {
            return StandardCharsets.UTF_16BE.name();
        }
        return null;
    }

    /**
     * Checks whether the bytes are valid UTF-8; a multibyte sequence cut off at the end counts as valid, since the input may be a sample.
     */
    private static boolean isValidUtf8(byte[] bytes) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        return !decoder.decode(ByteBuffer.wrap(bytes), CharBuffer.allocate(bytes.length), false).isError();
    }

    /**
     * Converts a <code>String</code> from one given encoding to the other.
     *
     * @param string The string to convert.
     * @param from Source encoding.
     * @param to Destination encoding.
     * @return The converted string.
     */
    public static String convertStringEncoding(String string, String from, String to) {
        try {
            Charset charsetFrom = Charset.forName(from);
            Charset charsetTo = Charset.forName(to);
            CharsetEncoder encoder = charsetFrom.newEncoder();
            CharsetDecoder decoder = charsetTo.newDecoder();
            // decoder.onMalformedInput(CodingErrorAction.IGNORE);
            ByteBuffer bbuf = encoder.encode(CharBuffer.wrap(string));
            CharBuffer cbuf = decoder.decode(bbuf);
            return cbuf.toString();
        } catch (MalformedInputException e) {
            logger.warn(e.getMessage());
        } catch (CharacterCodingException e) {
            logger.error(e.getMessage(), e);
        }

        return string;
    }

    /**
     * Checks whether given string already contains URL-encoded characters.
     *
     * @param s String to check
     * @param charset Charset for URL decoding
     * @return true if decoded string differs from original; false otherwise
     * @throws UnsupportedEncodingException if the character encoding is not supported
     * @should return true if string contains url encoded characters
     * @should return false if string not encoded
     * @should return false if string contains literal percent sign
     */
    public static boolean isStringUrlEncoded(String s, String charset) throws UnsupportedEncodingException {
        if (StringUtils.isEmpty(s)) {
            return false;
        }

        String decoded;
        try {
            decoded = URLDecoder.decode(s, charset);
        } catch (IllegalArgumentException e) {
            // String contains a literal '%' not followed by valid hex digits -> not URL-encoded
            return false;
        }
        return !s.equals(decoded);
    }

    /**
     * escapeCriticalUrlChracters.
     *
     * @param value URL string to escape
     * @param escapePercentCharacters true to also replace percent characters
     * @return the input string with critical URL characters replaced by their encoded placeholder equivalents
     * @should replace +, /, backslash, pipe, and ? with Unicode escape sequences and decode percent-encoding when flagged
     * @should replace plus slash backslash pipe and question mark with unicode escape sequences and decode percent encoding when flagged
     */
    public static String escapeCriticalUrlChracters(final String value, boolean escapePercentCharacters) {
        if (value == null) {
            throw new IllegalArgumentException("value may not be null");
        }

        String ret = value.replace("/", SLASH_REPLACEMENT)
                .replace("\\", BACKSLASH_REPLACEMENT)
                .replace("|", PIPE_REPLACEMENT)
                .replace("%7C", PIPE_REPLACEMENT)
                .replace("?", QUESTION_MARK_REPLACEMENT)
                .replace("+", PLUS_REPLACEMENT);
        if (escapePercentCharacters) {
            ret = ret.replace("%", PERCENT_REPLACEMENT);
        }
        return ret;
    }

    /**
     * unescapeCriticalUrlChracters.
     *
     * @param value escaped URL string to unescape
     * @should restore original characters from Unicode escape sequences
     * @return the input string with encoded placeholder sequences restored to their original URL characters
     */
    public static String unescapeCriticalUrlChracters(String value) {
        if (value == null) {
            throw new IllegalArgumentException("value may not be null");
        }

        return value.replace(SLASH_REPLACEMENT, "/")
                .replace(BACKSLASH_REPLACEMENT, "\\")
                .replace(PIPE_REPLACEMENT, "|")
                .replace(QUESTION_MARK_REPLACEMENT, "?")
                .replace(PERCENT_REPLACEMENT, "%")
                .replace(PLUS_REPLACEMENT, "+");
    }

    /**
     * isImageUrl.
     *
     * @param url URL or file name to check for image extension
     * @return true if this is an image URL; false otherwise
     * @should return true for image urls
     */
    public static boolean isImageUrl(String url) {
        if (StringUtils.isEmpty(url)) {
            return false;
        }

        String extension = FilenameUtils.getExtension(url);
        if (StringUtils.isEmpty(extension)) {
            return false;
        }

        switch (extension.toLowerCase()) {
            case "tif":
            case "tiff":
            case "jpg":
            case "jpeg":
            case "gif":
            case "png":
            case "jp2":
                return true;
            default:
                return false;
        }
    }

    /**
     * Renames CSS classes that start with digits in the given html code due to Chrome ignoring such classes.
     *
     * @param html The HTML to fix
     * @return Same HTML document but with Chrome-compatible CSS class names
     * @should move leading digits in CSS class names to the end in both selectors and class attributes
     */
    public static String renameIncompatibleCSSClasses(final String html) {
        if (html == null) {
            return null;
        }

        Pattern p = Pattern.compile("\\.(\\d+[A-Za-z]+) \\{.*\\}");
        Matcher m = p.matcher(html);
        Map<String, String> replacements = new HashMap<>();
        // Collect bad class names
        while (m.find()) {
            if (m.groupCount() > 0) {
                String oldName = m.group(1);
                StringBuilder sbMain = new StringBuilder();
                StringBuilder sbNum = new StringBuilder();
                for (char c : oldName.toCharArray()) {
                    if (Character.isDigit(c)) {
                        sbNum.append(c);
                    } else {
                        sbMain.append(c);
                    }
                }
                replacements.put(oldName, sbMain.toString() + sbNum.toString());
            }
        }
        // Replace in HTML
        String ret = html;
        if (!replacements.isEmpty()) {
            for (Entry<String, String> entry : replacements.entrySet()) {
                ret = ret.replace(entry.getKey(), entry.getValue());
            }
        }

        return ret;
    }

    /**
     * getHierarchyForCollection.
     *
     * @param collection hierarchical collection name string
     * @param split delimiter character used to separate hierarchy levels
     * @return List of string containing every (sub-)collection name
     * @should build cumulative hierarchy list from separator-delimited collection string
     * @should return single-element list when collection string has no separator
     */
    public static List<String> getHierarchyForCollection(String collection, String split) {
        if (StringUtils.isEmpty(collection) || StringUtils.isEmpty(split)) {
            return Collections.emptyList();
        }

        String useSplit = '[' + split + ']';
        String[] hierarchy = collection.contains(split) ? collection.split(useSplit) : new String[] { collection };
        List<String> ret = new ArrayList<>(hierarchy.length);
        StringBuilder sb = new StringBuilder();
        for (String level : hierarchy) {
            if (sb.length() > 0) {
                sb.append(split);
            }
            sb.append(level);
            ret.add(sb.toString());
        }

        return ret;
    }

    /**
     * Normalizes WebAnnotation coordinates for rectangle rendering (x,y,w,h -&gt; minX,minY,maxX,maxY).
     *
     * @param coords WebAnnotation coordinate string, e.g. "xywh=x,y,w,h"
     * @return Legacy format coordinates
     * @should preserve legacy coordinates
     * @should convert xywh fragment to absolute x 1 y 1 x 2 y 2 coordinate format
     */
    public static String normalizeWebAnnotationCoordinates(String coords) {
        if (coords == null) {
            return null;
        }
        if (!coords.startsWith("xywh=")) {
            return coords;
        }

        // Normalize WebAnnotation coordinates (x,y,w,h -> minX,minY,maxX,maxY)
        String ret = coords.substring(5);
        String[] rectSplit = ret.split(",");
        if (rectSplit.length == 4) {
            ret = rectSplit[0].trim() + ", " + rectSplit[1].trim() + ", " + (Integer.parseInt(rectSplit[0].trim())
                    + Integer.parseInt(rectSplit[2].trim()) + ", " + (Integer.parseInt(rectSplit[1].trim()) + Integer.parseInt(rectSplit[3].trim())));
        }

        return ret;
    }

    /**
     * getMatch.
     *
     * @param s input string to search within
     * @param pattern regex pattern with one capture group
     * @return the content of the first capture group of the first match, or an empty string if no match is found
     */
    public static String getMatch(String s, String pattern) {
        if (StringUtils.isBlank(s)) {
            return "";
        }
        Matcher matcher = Pattern.compile(pattern).matcher(s);
        if (matcher.find()) {
            return matcher.group(1);
        }

        return "";
    }

    /**
     * intern.
     *
     * @param string string to intern into the JVM string pool
     * @return the canonical interned representation of the given string, or null if the input is null
     */
    public static String intern(String string) {
        if (string == null) {
            return null;
        }
        return string.intern();
    }

    /**
     * Generates a URL-safe random token of the requested byte length, encoded as Base64 without padding. Suitable for passwords, activation keys, and
     * other security tokens that must come from a CSPRNG.
     *
     * @param byteCount number of random bytes to draw (e.g. 16 for a 128-bit password)
     * @return URL-safe Base64 string
     * @should produce distinct URL-safe Base64 strings of the expected length
     */
    public static String generateRandomToken(int byteCount) {
        byte[] bytes = new byte[byteCount];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Compares two strings for equality in constant time, to avoid leaking the length of the common prefix via timing. Returns {@code false} if
     * either argument is {@code null}.
     *
     * @param a first string (e.g. user-supplied secret)
     * @param b second string (e.g. stored secret)
     * @return true if both are non-null and byte-equal; false otherwise
     * @should return true only for non-null equal strings
     * @should return false if either argument is null
     */
    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param path Path string to append a trailing slash to
     * @return Given path with a trailing slash, if not yet present
     */
    public static String appendTrailingSlash(String path) {
        if (StringUtils.isBlank(path)) {
            return path;
        } else if (path.endsWith("/") || path.endsWith("\\")) {
            return path;
        } else {
            return path + "/";
        }
    }

    public static String removeTrailingSlashes(String path) {
        if (path != null && (path.endsWith("/") || path.endsWith("\\"))) {
            return removeTrailingSlashes(path.substring(0, path.length() - 1));
        }
        return path;
    }

    /**
     *
     * @param s String to strip surrounding quotation marks from
     * @return Given string without quotation marks, or same string if not in quotation marks
     */
    public static String removeQuotations(String s) {
        if (s != null) {
            String ret = s.trim();
            if (s.startsWith("\"") && ret.endsWith("\"") && ret.length() > 1) {
                return ret.substring(1, ret.length() - 1);
            }
        }

        return s;
    }

    /**
     *
     * @param value String to check for emptiness or inverted marker
     * @return true if value null, empty or starts with 0x1; false otherwise
     * @should return true if value null or empty
     * @should return true if value starts with 0x1
     * @should return false otherwise
     * @should return true if value starts with 1
     */
    public static boolean checkValueEmptyOrInverted(String value) {
        if (StringUtils.isEmpty(value)) {
            return true;
        }

        return value.charAt(0) == 0x01 || value.startsWith("#1;");
    }

    /**
     *
     * @param values All values to check
     * @param regex Regular expression pattern to filter by
     * @return List of values that match <code>regex</code>
     * @should return all matching keys
     */
    public static List<String> filterStringsViaRegex(List<String> values, String regex) {
        if (values == null || values.isEmpty() || StringUtils.isEmpty(regex)) {
            return Collections.emptyList();
        }

        List<String> ret = new ArrayList<>();
        Pattern p = Pattern.compile(regex);
        for (String key : values) {
            Matcher m = p.matcher(key);
            if (m.find()) {
                ret.add(key);
            }
        }

        return ret;
    }

    /**
     * Try to parse the given string as integer.
     *
     * @param s the string to parse
     * @return An Optional containing the parsed int. If the string is blank or cannot be parsed to an integer, an empty Optional is returned
     */
    public static Optional<Integer> parseInt(String s) {
        if (StringUtils.isBlank(s)) {
            return Optional.empty();
        }

        try {
            int i = Integer.parseInt(s);
            return Optional.of(i);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    public static int[] getIntegerRange(final String inRange) {
        int page;
        int page2 = Integer.MAX_VALUE;
        String range = inRange;
        if (range.contains("-")) {
            boolean firstMinus = false;
            boolean secondMinus = false;
            if (range.startsWith("-")) {
                firstMinus = true;
                range = range.substring(1);
            }
            if (range.contains("-")) {
                if (range.contains("--")) {
                    secondMinus = true;
                    range = range.replace("--", "-");
                }
                String[] split = range.split("-");
                page = Integer.valueOf(split[0]);
                page2 = Integer.valueOf(split[1]);
                if (firstMinus) {
                    page *= -1;
                }
                if (secondMinus) {
                    page2 *= -1;
                }
            } else {
                page = Integer.valueOf(range);
                if (firstMinus) {
                    page *= -1;
                }
            }
        } else {
            page = Integer.valueOf(range);
        }
        return new int[] { page, page2 };
    }

    /**
     * Clean a String from any malicious content like script tags, line breaks and backtracking filepaths. TODO InvalidPathException in Windows
     *
     * @param data Raw user-generated string to sanitize
     * @return a cleaned up string which can be savely used
     */
    public static String cleanUserGeneratedData(String data) {
        String cleaned = stripPatternBreakingChars(data);
        cleaned = Paths.get(cleaned).getFileName().toString();
        return cleaned;
    }

    /**
     * Builds a PDF download filename from a configurable pattern. The case-sensitive placeholders {@code {PI}} and {@code {LOGID}} are replaced with
     * the given record identifier and structure element id. When {@code logId} is blank the {@code {LOGID}} placeholder resolves to an empty string
     * and any separators ({@code _} or {@code -}) left dangling around it are collapsed (e.g. {@code prefix_{PI}_{LOGID}.pdf} becomes
     * {@code prefix_PI.pdf}).
     *
     * @param pattern filename pattern, e.g. {@code prefix_{PI}_{LOGID}.pdf}; if blank, no filename is produced
     * @param pi record identifier substituted for {@code {PI}}; may be {@code null}
     * @param logId structure element id substituted for {@code {LOGID}}; may be {@code null}
     * @return the formatted filename, or {@code null} if {@code pattern} is blank (caller should fall back to its default naming)
     * @should return null if pattern blank
     * @should replace placeholders with values
     * @should collapse separators when logid blank
     */
    public static String formatPdfDownloadFilename(String pattern, String pi, String logId) {
        if (StringUtils.isBlank(pattern)) {
            return null;
        }

        String filename = pattern
                .replace("{PI}", StringUtils.trimToEmpty(pi))
                .replace("{LOGID}", StringUtils.trimToEmpty(logId));

        // Collapse separators left behind by an empty placeholder (case: blank logId)
        filename = filename.replaceAll("[_-]{2,}", "_"); // duplicate separators -> single
        // Strips a trailing separator before the extension. The possessive quantifier [_-]++ avoids super-linear backtracking on long
        // separator runs without a dot; it is semantically identical here because '.' is not in the [_-] class, so the engine never
        // needs to give characters back. Sonar keeps reporting java:S8786 on the possessive form, which is a false positive.
        filename = filename.replaceAll("[_-]++\\.", "."); //NOSONAR S8786 false positive: possessive quantifier cannot backtrack
        filename = filename.replaceAll("^[_-]+", ""); // leading separator

        return filename;
    }

    /**
     * Sanitizes a filename so that it contains only printable ASCII characters (U+0020–U+007E) and none of the characters that require escaping
     * inside an HTTP quoted-string (RFC 7230). Unicode letters with diacritics are first decomposed via NFD normalization and their combining marks
     * stripped, preserving the base Latin letter (e.g. {@code ü} → {@code u}). All remaining non-ASCII characters (such as the En-Dash U+2013), as
     * well as double quotes and backslashes, are replaced with a hyphen, and consecutive hyphens are collapsed into one.
     *
     * <p>
     * HTTP response headers (e.g. {@code Content-Location}, {@code Content-Disposition}) must not contain characters outside the printable ASCII
     * range; Tomcat rejects such headers with an {@link IllegalArgumentException}. A double quote in the filename would additionally break out of the
     * quoted {@code filename="..."} header parameter. Calling this method on the target filename before it is placed in a header prevents both
     * issues.
     *
     * @param filename raw filename that may contain non-ASCII characters; may be {@code null}
     * @return filename containing only printable ASCII characters minus quotes/backslashes, or {@code null} if input was {@code null}
     * @should return null for null input
     * @should preserve ascii filenames unchanged
     * @should replace en dash with hyphen
     * @should strip combining diacritical marks
     * @should collapse consecutive hyphens
     * @should replace double quotes and backslashes with hyphen
     */
    public static String sanitizeFilenameToAscii(String filename) {
        if (filename == null) {
            return null;
        }
        // Strip diacritical marks first (e.g. ü → u); reuses existing NFD decomposition logic
        String normalized = removeDiacriticalMarks(filename);
        // Replace all remaining non-printable-ASCII characters (e.g. en-dash U+2013) with hyphen
        normalized = normalized.replaceAll("[^\\x20-\\x7E]", "-");
        // Double quotes and backslashes must be escaped inside an HTTP quoted-string; simply drop them instead
        normalized = normalized.replace("\"", "-").replace("\\", "-");
        // Collapse consecutive hyphens into one
        normalized = normalized.replaceAll("-{2,}", "-");
        return normalized;
    }

    public static int sortByList(String v1, String v2, List<String> sorting) {
        int i1 = sorting.indexOf(v1);
        int i2 = sorting.indexOf(v2);
        if (i1 > -1 && i2 > -1) {
            return i1 - i2;
        } else if (i1 > -1) {
            return -1;
        } else if (i2 > -1) {
            return 1;
        } else {
            return v1.compareTo(v2);
        }
    }

    public static String convertToSingleWord(String text, int maxLength, String whitespaceReplacement) {
        String replaced = Optional.ofNullable(text)
                .orElse("")
                .replaceAll("\\s", whitespaceReplacement)
                .replaceAll("[^a-zA-Z0-9" + whitespaceReplacement + "]", "");
        if (replaced.length() > maxLength) {
            return replaced.substring(0, maxLength);
        }
        return replaced;
    }

    public static String replaceAllMatches(String string, String matchRegex, Function<List<String>, String> replacer) {
        Matcher matcher = Pattern.compile(matchRegex).matcher(string);
        StringBuilder buffer = new StringBuilder(string);
        List<MatchResult> results = matcher.results().collect(Collectors.toList());
        Collections.reverse(results);
        results.forEach(result -> {
            String s = result.group();
            String s1 = result.group(0);
            int groupCount = result.groupCount();
            List<String> groups = IntStream.range(0, result.groupCount() + 1).mapToObj(result::group).toList();
            String replacement = replacer.apply(groups);
            buffer.replace(result.start(), result.end(), replacement);
        });
        return buffer.toString();
    }

    /**
     *
     * @param text Input string in which to replace the last occurrence
     * @param target Substring to find and replace
     * @param replacement String to substitute for the last occurrence of target
     * @return ALtered text
     * @should return original text if target not found
     * @should replace the last occurrence of target substring with replacement
     */
    public static String replaceLast(String text, String target, String replacement) {
        int index = text.lastIndexOf(target);
        if (index == -1) {
            return text;
        }

        return text.substring(0, index)
                + replacement
                + text.substring(index + target.length());
    }

    /**
     * Returns a truncated version of the given text which is no longer that maxLength. If possible the truncated text ends between words. If it is
     * shorter than the original text, '...' is appended at the end (these count towards the maxLength, i.e. the actual text has at most maxLength-3
     * characters)
     * 
     * @param text the text to truncate
     * @param maxLength maximal length of the returned text
     * @return the truncated text or null if the input was null
     * @should return abcde for given input
     */
    public static String truncateText(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text;
        }

        // Try to find the last whitespace before maxLength
        int end = text.lastIndexOf(' ', maxLength - 3);
        if (end == -1) {
            // No whitespace found before maxLength; just cut at maxLength
            end = maxLength - 3;
        }

        return text.substring(0, end) + "...";
    }

    /**
     * @should return range from 0 to n for integer input
     * @should return correct range for closed interval notation
     * @should return correct range for open interval notation
     * @should return correct range for half open interval notation
     * @should throw IllegalArgumentException for invalid input
     * @should throw IllegalArgumentException for null input
     */
    public static IntegerRange parseIntRange(String input) {

        if (input == null || StringUtils.isBlank(input)) {
            throw new IllegalArgumentException("Empty String cannot be parsed as int range");
        }

        if (StringTools.isInteger(input)) {
            return IntegerRange.of(0, Integer.parseInt(input));
        }

        Pattern p = Pattern.compile("([\\[(])\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*([\\])])");
        Matcher m = p.matcher(input.trim());

        if (!m.matches()) {
            throw new IllegalArgumentException("Invalud input for int range: " + input);
        }

        boolean startInclusive = m.group(1).equals("[");
        int start = Integer.parseInt(m.group(2));
        boolean endInclusive = m.group(4).equals("]");
        int end = Integer.parseInt(m.group(3));

        return IntegerRange.of(startInclusive ? start : start + 1, endInclusive ? end : end - 1);

    }

    public static boolean isInteger(String s) {
        return StringUtils.isNotBlank(s) && s.matches("^[+-]?\\d{1,9}$");
    }
}