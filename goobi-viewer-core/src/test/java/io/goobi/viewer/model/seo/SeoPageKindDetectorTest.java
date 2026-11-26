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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class SeoPageKindDetectorTest {

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return error for error view with status 200
     */
    @Test
    void detect_shouldReturnErrorForErrorViewWithStatus200() {
        Assertions.assertEquals(SeoPageKind.ERROR, SeoPageKindDetector.detect("/error.xhtml", 200, false, false, false, true));
        Assertions.assertEquals(SeoPageKind.ERROR, SeoPageKindDetector.detect("/errorHttp404.xhtml", 200, false, false, false, true));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return error for status 404
     */
    @Test
    void detect_shouldReturnErrorForStatus404() {
        Assertions.assertEquals(SeoPageKind.ERROR, SeoPageKindDetector.detect("/viewObject.xhtml", 404, false, false, false, true));
        Assertions.assertEquals(SeoPageKind.ERROR, SeoPageKindDetector.detect("/viewObject.xhtml", 200, true, false, false, true));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return cms for cms start page
     */
    @Test
    void detect_shouldReturnCmsForCmsStartPage() {
        Assertions.assertEquals(SeoPageKind.CMS, SeoPageKindDetector.detect("/cmsPage.xhtml", 200, false, true, false, false));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return cms with work if related work loaded
     */
    @Test
    void detect_shouldReturnCmsWithWorkIfRelatedWorkLoaded() {
        Assertions.assertEquals(SeoPageKind.CMS_WITH_WORK, SeoPageKindDetector.detect("/cmsPage.xhtml", 200, false, true, true, false));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return record for theme override view
     */
    @Test
    void detect_shouldReturnRecordForThemeOverrideView() {
        Assertions.assertEquals(SeoPageKind.RECORD,
                SeoPageKindDetector.detect("/resources/themes/example/urlMappings/viewMetadata.xhtml", 200, false, false, false, true));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return other for view download after record
     */
    @Test
    void detect_shouldReturnOtherForViewDownloadAfterRecord() {
        Assertions.assertEquals(SeoPageKind.OTHER, SeoPageKindDetector.detect("/viewDownload.xhtml", 200, false, false, false, true));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return other for record view without loaded record
     */
    @Test
    void detect_shouldReturnOtherForRecordViewWithoutLoadedRecord() {
        Assertions.assertEquals(SeoPageKind.OTHER, SeoPageKindDetector.detect("/viewObject.xhtml", 200, false, false, false, false));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return other for login after cms page
     */
    @Test
    void detect_shouldReturnOtherForLoginAfterCmsPage() {
        Assertions.assertEquals(SeoPageKind.OTHER, SeoPageKindDetector.detect("/login.xhtml", 200, false, true, true, true));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return other for null or empty view id
     */
    @Test
    void detect_shouldReturnOtherForNullOrEmptyViewId() {
        Assertions.assertEquals(SeoPageKind.OTHER, SeoPageKindDetector.detect(null, 200, false, true, true, true));
        Assertions.assertEquals(SeoPageKind.OTHER, SeoPageKindDetector.detect("", 200, false, true, true, true));
        Assertions.assertEquals(SeoPageKind.ERROR, SeoPageKindDetector.detect(null, 500, false, false, false, false));
        Assertions.assertEquals(SeoPageKind.ERROR, SeoPageKindDetector.detect("", 200, true, false, false, false));
    }

    /**
     * @see SeoPageKindDetector#detect(String, int, boolean, boolean, boolean, boolean)
     * @verifies return other for cms view without loaded cms page
     */
    @Test
    void detect_shouldReturnOtherForCmsViewWithoutLoadedCmsPage() {
        Assertions.assertEquals(SeoPageKind.OTHER, SeoPageKindDetector.detect("/cmsPage.xhtml", 200, false, false, true, false));
    }
}
