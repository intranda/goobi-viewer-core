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
package io.goobi.viewer.managedbeans;

import java.io.Serializable;

import org.apache.commons.text.StringEscapeUtils;

import io.goobi.viewer.controller.HtmlSanitizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

/**
 * <p>
 * EL-accessible adapter for {@link HtmlSanitizer}. Lets JSF templates sanitize
 * user-supplied HTML inside {@code <h:outputText escape="false">} or similar render-path
 * sinks via {@code #{htmlSanitizer.cleanRichText(value)}}, and escape values written into
 * JavaScript string literals of inline scripts via {@code #{htmlSanitizer.escapeForJavaScript(value)}}, and prepare annotation bodies
 * for the annotation lists via {@code #{htmlSanitizer.cleanAnnotationBody(body)}}.
 * </p>
 */
@Named("htmlSanitizer")
@ApplicationScoped
public class HtmlSanitizerBean implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * EL adapter for {@link HtmlSanitizer#cleanRichText(String)}.
     *
     * @param input raw HTML string; may be {@code null}
     * @return sanitized HTML
     */
    public String cleanRichText(String input) {
        return HtmlSanitizer.cleanRichText(input);
    }

    /**
     * EL adapter for {@link HtmlSanitizer#cleanAnnotationBodyJson(String)}: prepares an annotation body for the {@code annotationBody} tag
     * of the annotation lists, which parses the body as JSON and renders the value of an HTML body as HTML.
     *
     * @param body annotation body (JSON string or resource whose {@code toString()} is JSON); may be null
     * @return sanitized body JSON; empty string if body is null
     * @should return empty string if body is null
     * @should sanitize html value of body
     */
    public String cleanAnnotationBody(Object body) {
        if (body == null) {
            return "";
        }
        return HtmlSanitizer.cleanAnnotationBodyJson(body.toString());
    }

    /**
     * Escapes a value for a quoted JavaScript string literal inside an inline {@code <script>} element. Quotes, backslashes, slashes,
     * control characters and non-ASCII characters are escaped (so the value can neither end the string nor form {@code </script>}), and
     * {@code <} and {@code >} are written as Unicode escapes (so no {@code <!--} or {@code <script} sequence reaches the HTML parser).
     * JavaScript decodes all escapes, so the string value stays the same.
     *
     * @param input value to escape; may be {@code null}
     * @return escaped value; null if input is null
     * @should escape quotes backslashes and slashes
     * @should escape angle brackets
     * @should leave plain url unchanged
     * @should return null if input is null
     */
    public String escapeForJavaScript(String input) {
        if (input == null) {
            return null;
        }
        return StringEscapeUtils.escapeEcmaScript(input).replace("<", "\\u003C").replace(">", "\\u003E");
    }
}
