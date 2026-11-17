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

import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import io.goobi.viewer.controller.HtmlParser;

/**
 * Prepares plain text values for SEO output.
 */
public final class SeoValueFormatter {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final String ELLIPSIS = "…";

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
}
