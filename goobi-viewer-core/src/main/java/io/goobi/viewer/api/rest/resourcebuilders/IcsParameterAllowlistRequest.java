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

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * Hides all request parameters from the content server except an allowlist.
 *
 * <p>The content server reads many request parameters that select sources, folders, templates, watermarks and output limits (e.g.
 * <code>imageSource</code>, <code>pdfSource</code>, <code>altoSource</code>, <code>metsSource</code>, <code>metsFile</code>, <code>folder</code>,
 * <code>repository</code>, <code>titlePageConfig</code>, <code>images</code>, <code>pdfs</code>, <code>altos</code>, <code>watermarkText</code>,
 * <code>watermarkId</code>, <code>ignoreWatermark</code>, <code>maxWidth</code>, <code>maxHeight</code>, <code>compression</code>,
 * <code>disclose-content-location</code>, <code>ignoreCache</code>, <code>config</code>, <code>usePdfSource</code>, <code>divID</code>).
 * The viewer sets the values it needs as filter properties
 * (<code>param:*</code>), which the content server merges over the request parameters; a client must not be able to supply any of them.
 *
 * <p>The allowlists contain the parameters that viewer clients send legitimately:
 * <ul>
 * <li><code>iiif_version</code>: selects the IIIF Image API version; read by {@link ImageDeliverySupport#isIiif3(HttpServletRequest)}</li>
 * <li><code>pageType</code>: added to image information urls by <code>ImageHandler</code>; read by the image information filter</li>
 * <li><code>watermarkText</code>, <code>watermarkId</code>: only for the footer route, which renders the watermark footer itself and delivers
 * no record file; added by <code>WatermarkHandler</code></li>
 * </ul>
 * Parameters that select a source are never allowed, even if the viewer itself sends them: <code>usePdfSource</code> and <code>divID</code>
 * of page pdf urls are set by the pdf request filter from a strictly parsed boolean (or the configuration) and from a validated structure
 * element instead.
 *
 * <p>The content server ignores most of these client parameters itself unless the delivery options or its configuration name them (see
 * <code>DeliveryOptions#withClientParameters</code>); this allowlist is defence in depth and also hides the parameters that the content
 * server does not treat as sensitive.
 */
public class IcsParameterAllowlistRequest extends HttpServletRequestWrapper {

    /** Parameters allowed for image, image information and pdf requests. */
    public static final Set<String> IMAGE_AND_PDF_PARAMETERS = Set.of(ImageDeliverySupport.IIIF_VERSION, "pageType");

    /** Parameters allowed for the watermark footer. */
    public static final Set<String> FOOTER_PARAMETERS =
            Stream.concat(IMAGE_AND_PDF_PARAMETERS.stream(), Stream.of("watermarkText", "watermarkId")).collect(Collectors.toUnmodifiableSet());

    private final Set<String> allowed;

    /**
     * Creates a new IcsParameterAllowlistRequest instance.
     *
     * @param request wrapped request
     * @param allowed names of the parameters that remain visible
     */
    public IcsParameterAllowlistRequest(HttpServletRequest request, Set<String> allowed) {
        super(request);
        this.allowed = Set.copyOf(allowed);
    }

    @Override
    public String getParameter(String name) {
        return isAllowed(name) ? super.getParameter(name) : null;
    }

    @Override
    public String[] getParameterValues(String name) {
        return isAllowed(name) ? super.getParameterValues(name) : null;
    }

    @Override
    public Enumeration<String> getParameterNames() {
        return Collections.enumeration(getParameterMap().keySet());
    }

    /**
     * Returns the allowed parameters of the wrapped request.
     *
     * @return an unmodifiable map of the allowed parameters
     * @should drop non allowlisted parameters
     * @should keep watermark parameters only for footer
     */
    @Override
    public Map<String, String[]> getParameterMap() {
        Map<String, String[]> ret = new LinkedHashMap<>();
        Map<String, String[]> parameters = super.getParameterMap();
        if (parameters != null) {
            parameters.forEach((name, values) -> {
                if (isAllowed(name)) {
                    ret.put(name, values);
                }
            });
        }
        return Collections.unmodifiableMap(ret);
    }

    /**
     * Returns the query string of the wrapped request without the parameters that are not allowed.
     *
     * @return the remaining raw query string; null if no parameter remains
     * @should compare decoded parameter names
     */
    @Override
    public String getQueryString() {
        String query = super.getQueryString();
        if (query == null) {
            return null;
        }
        StringJoiner ret = new StringJoiner("&");
        for (String pair : query.split("&")) {
            int separator = pair.indexOf('=');
            String rawName = separator >= 0 ? pair.substring(0, separator) : pair;
            if (isAllowed(decode(rawName))) {
                ret.add(pair);
            }
        }
        return ret.length() == 0 ? null : ret.toString();
    }

    private boolean isAllowed(String name) {
        return name != null && allowed.contains(name);
    }

    private static String decode(String raw) {
        try {
            return URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
