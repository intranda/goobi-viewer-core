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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import jakarta.servlet.http.HttpServletRequest;

class IcsParameterAllowlistRequestTest {

    /** Parameters the content server reads that a client must not set for images and pdfs. */
    private static final List<String> FORBIDDEN = List.of("imageSource", "pdfSource", "altoSource", "metsSource", "metsFile", "folder",
            "repository", "titlePageConfig", "images", "pdfs", "altos", "watermarkText", "watermarkId", "maxWidth", "maxHeight",
            "disclose-content-location", "compression", "ignoreWatermark", "ignoreCache", "config", "usePdfSource", "divID");

    private static HttpServletRequest request() {
        Map<String, String> parameters = new LinkedHashMap<>();
        StringBuilder query = new StringBuilder("iiif_version=3.0&pageType=viewImage");
        parameters.put("iiif_version", "3.0");
        parameters.put("pageType", "viewImage");
        for (String name : FORBIDDEN) {
            parameters.put(name, "file:///etc/");
            query.append('&').append(name).append("=file%3A%2F%2F%2Fetc%2F");
        }
        return request(parameters, query.toString());
    }

    /**
     * Returns a request mock that answers all parameter accessors from the given single-valued parameters.
     */
    private static HttpServletRequest request(Map<String, String> parameters, String queryString) {
        Map<String, String[]> parameterMap = new LinkedHashMap<>();
        parameters.forEach((name, value) -> parameterMap.put(name, new String[] { value }));
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getParameterMap()).thenReturn(Collections.unmodifiableMap(parameterMap));
        Mockito.when(request.getParameterNames()).thenAnswer(i -> Collections.enumeration(parameterMap.keySet()));
        Mockito.when(request.getParameter(Mockito.any())).thenAnswer(i -> parameters.get(i.getArgument(0, String.class)));
        Mockito.when(request.getParameterValues(Mockito.any())).thenAnswer(i -> parameterMap.get(i.getArgument(0, String.class)));
        Mockito.when(request.getQueryString()).thenReturn(queryString);
        return request;
    }

    /**
     * @see IcsParameterAllowlistRequest#getParameterMap()
     * @verifies drop non allowlisted parameters
     */
    @Test
    void getParameterMap_shouldDropNonAllowlistedParameters() {
        IcsParameterAllowlistRequest wrapped = new IcsParameterAllowlistRequest(request(), IcsParameterAllowlistRequest.IMAGE_AND_PDF_PARAMETERS);

        assertEquals(Set.of("iiif_version", "pageType"), wrapped.getParameterMap().keySet());
        assertEquals(Set.of("iiif_version", "pageType"), Set.copyOf(Collections.list(wrapped.getParameterNames())));
        assertEquals("iiif_version=3.0&pageType=viewImage", wrapped.getQueryString());
        assertEquals("3.0", wrapped.getParameter("iiif_version"));
        assertArrayEquals(new String[] { "viewImage" }, wrapped.getParameterValues("pageType"));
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
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("watermarkId", "footer_1");
        parameters.put("watermarkText", "Digitalisat");
        // Query of a footer url as built by WatermarkHandler#getWatermarkUrl
        HttpServletRequest request = request(parameters, "watermarkId=footer_1&watermarkText=Digitalisat");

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
        HttpServletRequest request = request(Map.of(), "iiif%5Fversion=3&image%53ource=x&%ZZ=1&pageType");
        IcsParameterAllowlistRequest wrapped = new IcsParameterAllowlistRequest(request, IcsParameterAllowlistRequest.IMAGE_AND_PDF_PARAMETERS);
        assertEquals("iiif%5Fversion=3&pageType", wrapped.getQueryString());
    }
}
