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
package io.goobi.viewer.api.rest.resourcebuilders;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class IcsParameterAllowlistRequestTest {

    /** Parameters the content server reads that a client must not set for images and pdfs. */
    private static final List<String> FORBIDDEN = List.of("imageSource", "pdfSource", "altoSource", "metsSource", "metsFile", "folder",
            "repository", "titlePageConfig", "images", "pdfs", "altos", "watermarkText", "watermarkId", "maxWidth", "maxHeight",
            "disclose-content-location", "compression", "ignoreWatermark", "ignoreCache", "config");

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        StringBuilder query = new StringBuilder("iiif_version=3.0&pageType=viewImage&usePdfSource=true");
        request.addParameter("iiif_version", "3.0");
        request.addParameter("pageType", "viewImage");
        request.addParameter("usePdfSource", "true");
        for (String name : FORBIDDEN) {
            request.addParameter(name, "file:///etc/");
            query.append('&').append(name).append("=file%3A%2F%2F%2Fetc%2F");
        }
        request.setQueryString(query.toString());
        return request;
    }

    /**
     * @see IcsParameterAllowlistRequest#getParameterMap()
     * @verifies drop non allowlisted parameters
     */
    @Test
    void getParameterMap_shouldDropNonAllowlistedParameters() {
        IcsParameterAllowlistRequest wrapped = new IcsParameterAllowlistRequest(request(), IcsParameterAllowlistRequest.IMAGE_AND_PDF_PARAMETERS);

        assertEquals(Set.of("iiif_version", "pageType", "usePdfSource"), wrapped.getParameterMap().keySet());
        assertEquals(Set.of("iiif_version", "pageType", "usePdfSource"), Set.copyOf(Collections.list(wrapped.getParameterNames())));
        assertEquals("iiif_version=3.0&pageType=viewImage&usePdfSource=true", wrapped.getQueryString());
        assertEquals("3.0", wrapped.getParameter("iiif_version"));
        assertArrayEquals(new String[] { "true" }, wrapped.getParameterValues("usePdfSource"));
        for (String name : FORBIDDEN) {
            assertNull(wrapped.getParameter(name), name);
            assertNull(wrapped.getParameterValues(name), name);
        }
        assertNull(wrapped.getParameter(null));
    }

    /**
     * @see IcsParameterAllowlistRequest#getParameterMap()
     * @verifies keep watermark parameters only for footer
     */
    @Test
    void getParameterMap_shouldKeepWatermarkParametersOnlyForFooter() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        // Query of a footer url as built by WatermarkHandler#getWatermarkUrl
        request.setQueryString("watermarkId=footer_1&watermarkText=Digitalisat");
        request.addParameter("watermarkId", "footer_1");
        request.addParameter("watermarkText", "Digitalisat");

        IcsParameterAllowlistRequest footer = new IcsParameterAllowlistRequest(request, IcsParameterAllowlistRequest.FOOTER_PARAMETERS);
        assertEquals("Digitalisat", footer.getParameter("watermarkText"));
        assertEquals("footer_1", footer.getParameterMap().get("watermarkId")[0]);
        assertEquals("watermarkId=footer_1&watermarkText=Digitalisat", footer.getQueryString());

        IcsParameterAllowlistRequest pagePdf = new IcsParameterAllowlistRequest(request, IcsParameterAllowlistRequest.IMAGE_AND_PDF_PARAMETERS);
        assertNull(pagePdf.getParameter("watermarkText"));
        assertEquals(Collections.emptyMap(), pagePdf.getParameterMap());
        assertNull(pagePdf.getQueryString());
    }

    /**
     * @see IcsParameterAllowlistRequest#getQueryString()
     * @verifies compare decoded parameter names
     */
    @Test
    void getQueryString_shouldCompareDecodedParameterNames() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setQueryString("iiif%5Fversion=3&image%53ource=x&%ZZ=1&pageType");
        IcsParameterAllowlistRequest wrapped = new IcsParameterAllowlistRequest(request, IcsParameterAllowlistRequest.IMAGE_AND_PDF_PARAMETERS);
        assertEquals("iiif%5Fversion=3&pageType", wrapped.getQueryString());
    }
}
