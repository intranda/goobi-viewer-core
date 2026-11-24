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

import org.json.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class HtmlSanitizerBeanTest {

    private final HtmlSanitizerBean bean = new HtmlSanitizerBean();

    /**
     * @see HtmlSanitizerBean#escapeForJavaScript(String)
     * @verifies escape quotes backslashes and slashes
     */
    @Test
    void escapeForJavaScript_shouldEscapeQuotesBackslashesAndSlashes() {
        Assertions.assertEquals("strdist(\\\"-alert(1)-\\\",PI_TOPSTRUCT,edit)\\/-\\/",
                bean.escapeForJavaScript("strdist(\"-alert(1)-\",PI_TOPSTRUCT,edit)/-/"));
        Assertions.assertEquals("a\\'b\\\\c", bean.escapeForJavaScript("a'b\\c"));
    }

    /**
     * @see HtmlSanitizerBean#escapeForJavaScript(String)
     * @verifies escape angle brackets
     */
    @Test
    void escapeForJavaScript_shouldEscapeAngleBrackets() {
        String escaped = bean.escapeForJavaScript("</script><!--<script>");
        Assertions.assertEquals("\\u003C\\/script\\u003E\\u003C!--\\u003Cscript\\u003E", escaped);
        Assertions.assertFalse(escaped.contains("<"));
        Assertions.assertFalse(escaped.contains(">"));
    }

    /**
     * @see HtmlSanitizerBean#escapeForJavaScript(String)
     * @verifies leave plain url unchanged
     */
    @Test
    void escapeForJavaScript_shouldLeavePlainUrlUnchanged() {
        Assertions.assertEquals("!SORT_TITLE", bean.escapeForJavaScript("!SORT_TITLE"));
        Assertions.assertEquals("DC%3Aa%3B%3B", bean.escapeForJavaScript("DC%3Aa%3B%3B"));
    }

    /**
     * @see HtmlSanitizerBean#escapeForJavaScript(String)
     * @verifies return null if input is null
     */
    @Test
    void escapeForJavaScript_shouldReturnNullIfInputIsNull() {
        Assertions.assertNull(bean.escapeForJavaScript(null));
    }

    /**
     * @see HtmlSanitizerBean#cleanAnnotationBody(Object)
     * @verifies return empty string if body is null
     */
    @Test
    void cleanAnnotationBody_shouldReturnEmptyStringIfBodyIsNull() {
        Assertions.assertEquals("", bean.cleanAnnotationBody(null));
    }

    /**
     * @see HtmlSanitizerBean#cleanAnnotationBody(Object)
     * @verifies sanitize html value of body
     */
    @Test
    void cleanAnnotationBody_shouldSanitizeHtmlValueOfBody() {
        String result = bean.cleanAnnotationBody(
                "{\"type\":\"TextualBody\",\"format\":\"text/html\",\"value\":\"&#92;u003cimg src=x onerror=alert(1)&#92;u003e\"}");
        String value = new JSONObject(result).getString("value");
        Assertions.assertFalse(value.contains("<"), value);
    }
}
