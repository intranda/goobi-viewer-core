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
package io.goobi.viewer.api.rest;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;

class AbstractApiUrlManagerTest extends AbstractTest {

    /**
     * @see AbstractApiUrlManager#replaceApiPathParams(String,Object[])
     * @verifies remove trailing slash if file name contains period
     */
    @Test
    void replaceApiPathParams_shouldRemoveTrailingSlashIfFileNameContainsPeriod() throws Exception {
        Assertions.assertEquals("http://example.com/with space/info.json",
                AbstractApiUrlManager.replaceApiPathParams("http://example.com/with space/info.json/", new Object[] {}));
    }

    /**
     * @see AbstractApiUrlManager#replaceApiPathParams(String,Object[])
     * @verifies encode query fragment and path delimiters
     */
    @Test
    void replaceApiPathParams_shouldEncodeQueryFragmentAndPathDelimiters() {
        // GVC-2026-33: JAX-RS hands over decoded path parameters; inserted raw, "?" would start a query string in the built URL
        Assertions.assertEquals("/records/PPN1/files/images/x/full.pdf%3Fimages=file:%2F%2F%2Fetc%2Fhostname/max/0/default.jpg",
                AbstractApiUrlManager.replaceApiPathParams("/records/{pi}/files/images/{filename}/{region}/{size}/{rotation}/{quality}.{format}",
                        new Object[] { "PPN1", "x", "full.pdf?images=file:///etc/hostname", "max", "0", "default", "jpg" }));
        Assertions.assertEquals("/records/a%23b/files/..%2F..%2FWEB-INF%2Fweb.xml%3Bx/",
                AbstractApiUrlManager.replaceApiPathParams("/records/{pi}/files/{filename}/", new Object[] { "a#b", "../../WEB-INF/web.xml;x" }));
        Assertions.assertEquals("/records/%252E%252E/", AbstractApiUrlManager.replaceApiPathParams("/records/{pi}/", new Object[] { "%2E%2E" }));
        Assertions.assertEquals("/records/a%20b/", AbstractApiUrlManager.replaceApiPathParams("/records/{pi}/", new Object[] { "a b" }));
    }

    /**
     * @see AbstractApiUrlManager#replaceApiPathParams(String,Object[])
     * @verifies leave regular values unchanged
     */
    @Test
    void replaceApiPathParams_shouldLeaveRegularValuesUnchanged() {
        Assertions.assertEquals("/records/PPN743674162/files/images/00000001.tif/full/!200,200/0/default.jpg",
                AbstractApiUrlManager.replaceApiPathParams("/records/{pi}/files/images/{filename}/{region}/{size}/{rotation}/{quality}.{format}",
                        new Object[] { "PPN743674162", "00000001.tif", "full", "!200,200", "0", "default", "jpg" }));
        Assertions.assertEquals("/collections/DC/a.b_c-d:e/",
                AbstractApiUrlManager.replaceApiPathParams("/collections/{field}/{collection}/", new Object[] { "DC", "a.b_c-d:e" }));
    }

    /**
     * @see AbstractApiUrlManager#encodePathSegment(String)
     * @verifies encode query fragment and path delimiters
     */
    @Test
    void encodePathSegment_shouldEncodeQueryFragmentAndPathDelimiters() {
        Assertions.assertEquals("a%3Fb%23c%3Bd%2Fe%25f%5Cg", AbstractApiUrlManager.encodePathSegment("a?b#c;d/e%f\\g"));
    }

    /**
     * @see AbstractApiUrlManager#encodePathSegment(String)
     * @verifies keep iiif parameter syntax
     */
    @Test
    void encodePathSegment_shouldKeepIiifParameterSyntax() {
        Assertions.assertEquals("!200,200", AbstractApiUrlManager.encodePathSegment("!200,200"));
        Assertions.assertEquals("pct:12.5", AbstractApiUrlManager.encodePathSegment("pct:12.5"));
    }

    /**
     * @see AbstractApiUrlManager#encodePathSegment(String)
     * @verifies encode plus sign
     */
    @Test
    void encodePathSegment_shouldEncodePlusSign() {
        Assertions.assertEquals("IMG%2B20200322%2B144253.jpg", AbstractApiUrlManager.encodePathSegment("IMG+20200322+144253.jpg"));
        Assertions.assertEquals("a%20b%2Bc", AbstractApiUrlManager.encodePathSegment("a b+c"));
    }

    /**
     * @see AbstractApiUrlManager.ApiPath#paramsEncoded(Object...)
     * @verifies insert values unchanged
     */
    @Test
    void paramsEncoded_shouldInsertValuesUnchanged() {
        ApiUrls urls = new ApiUrls("");
        Assertions.assertEquals("/records/PPN1/files/images/a%20b.tif/info.json",
                urls.path(ApiUrls.RECORDS_FILES_IMAGE, ApiUrls.RECORDS_FILES_IMAGE_INFO).paramsEncoded("PPN1", "a%20b.tif").build());
        Assertions.assertEquals("/records/PPN1/files/images/a%2520b.tif/info.json",
                urls.path(ApiUrls.RECORDS_FILES_IMAGE, ApiUrls.RECORDS_FILES_IMAGE_INFO).params("PPN1", "a%20b.tif").build());
    }

    /**
     * @see AbstractApiUrlManager.ApiPath#params(Object...)
     * @verifies encode values when query parameters are added
     */
    @Test
    void params_shouldEncodeValuesWhenQueryParametersAreAdded() {
        ApiUrls urls = new ApiUrls("");
        Assertions.assertEquals("/records/a%3Fb/manifest/?mode=simple",
                urls.path(ApiUrls.RECORDS_RECORD, ApiUrls.RECORDS_MANIFEST).params("a?b").query("mode", "simple").build());
        Assertions.assertEquals("/records/a%20b/manifest/?mode=simple",
                urls.path(ApiUrls.RECORDS_RECORD, ApiUrls.RECORDS_MANIFEST).paramsEncoded("a%20b").query("mode", "simple").build());
    }
}
