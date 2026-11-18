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
package io.goobi.viewer.model.seo;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.HtmlParser;
import io.goobi.viewer.controller.LicenseDescription;
import io.goobi.viewer.model.metadata.MetadataTools;
import io.goobi.viewer.model.security.CopyrightIndicatorLicense;

/**
 * Prepares plain text values for SEO output.
 */
public final class SeoValueFormatter {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final String ELLIPSIS = "…";
    private static final String DOI_RESOLVER = "https://doi.org/";
    private static final Pattern DOI_PREFIX = Pattern.compile("^(?:https?://(?:dx\\.)?doi\\.org/|doi:)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOI = Pattern.compile("^10\\.\\d{4,9}/\\S+$");
    private static final Pattern ISO2 = Pattern.compile("^[a-z]{2}$");
    private static final Pattern HTTP_URL = Pattern.compile("^https?://.+", Pattern.CASE_INSENSITIVE);

    private SeoValueFormatter() {
    }

    /**
     * Converts a possibly HTML formatted value to plain text.
     *
     * @param html value to convert
     * @return plain text with collapsed whitespace; empty string if the value is null
     * @should remove br tags and collapse whitespace
     */
    public static String toPlainText(String html) {
        if (html == null) {
            return "";
        }
        return WHITESPACE.matcher(HtmlParser.getPlaintext(html)).replaceAll(" ").trim();
    }

    /**
     * Checks whether a possibly HTML formatted value still contains text once its markup is removed.
     *
     * @param html value to check
     * @return true if the plain text of the value is not empty
     * @should return false for markup only
     * @should return true for markup with text
     */
    public static boolean hasPlainText(String html) {
        return !toPlainText(html).isEmpty();
    }

    /**
     * Shortens a text to the given length.
     *
     * @param text text to shorten
     * @param maxLength maximum length of the result including the ellipsis
     * @return the text itself if it is short enough; otherwise the text cut at a word boundary followed by an ellipsis
     * @should cut at word boundary with ellipsis
     * @should cut hard with ellipsis when text has no spaces
     * @should keep text up to max length
     */
    public static String truncate(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text;
        }
        String cut = text.substring(0, maxLength - 1);
        int space = cut.lastIndexOf(' ');
        if (space > 0 && text.charAt(maxLength - 1) != ' ') {
            cut = cut.substring(0, space);
        }
        return StringUtils.stripEnd(cut, " ,;:.-") + ELLIPSIS;
    }

    /**
     * Reduces a DOI given as bare DOI, resolver URL or {@code doi:} value to the bare DOI.
     *
     * @param value value to convert
     * @return bare DOI; empty if the value is not a DOI
     * @should strip resolver prefix
     * @should return empty for non doi
     */
    public static Optional<String> toBareDoi(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String bare = DOI_PREFIX.matcher(value.trim()).replaceFirst("");
        return DOI.matcher(bare).matches() ? Optional.of(bare) : Optional.empty();
    }

    /**
     * Converts a DOI to its resolver URL.
     *
     * @param value DOI as bare DOI, resolver URL or {@code doi:} value
     * @return {@code https://doi.org/} followed by the bare DOI; empty if the value is not a DOI
     * @should add resolver prefix
     */
    public static Optional<String> toDoiUrl(String value) {
        return toBareDoi(value).map(doi -> DOI_RESOLVER + doi);
    }

    /**
     * Converts a language name or code to a two-letter ISO 639-1 code.
     *
     * @param value language name or code
     * @return two-letter lower-case code; empty if the value cannot be converted
     * @should convert three letter code
     * @should return empty for unknown value
     */
    public static Optional<String> toIso2Language(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String converted = MetadataTools.convertLanguageToIso2(value.trim());
        if (converted == null) {
            return Optional.empty();
        }
        String lower = converted.toLowerCase(Locale.ROOT);
        return ISO2.matcher(lower).matches() ? Optional.of(lower) : Optional.empty();
    }

    /**
     * Resolves a licence value to a licence URL.
     *
     * @param value URL or licence label
     * @param config configuration providing the copyright widget licences and the licence descriptions
     * @return the value itself if it is an http(s) URL; otherwise the URL configured for the value; empty if there is none
     * @should keep url value
     * @should use copyright widget url
     * @should map license label to url
     * @should return empty for unmapped text
     */
    public static Optional<String> toLicenseUrl(String value, Configuration config) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String trimmed = value.trim();
        if (HTTP_URL.matcher(trimmed).matches()) {
            return Optional.of(trimmed);
        }
        CopyrightIndicatorLicense widget = config.getCopyrightIndicatorLicenseForValue(trimmed);
        if (widget != null && StringUtils.isNotBlank(widget.getUrl())) {
            return Optional.of(widget.getUrl());
        }
        return config.getLicenseDescriptions()
                .stream()
                .filter(license -> trimmed.equals(license.getLabel()))
                .map(LicenseDescription::getUrl)
                .filter(StringUtils::isNotBlank)
                .findFirst();
    }
}
