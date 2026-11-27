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
package io.goobi.viewer.api.rest.filters;

import java.io.IOException;

import jakarta.annotation.Priority;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.ext.Provider;

/**
 * Keeps REST API responses from running as active content in the viewer origin.
 *
 * <p>API responses are data, not pages: a browser that opens an API URL directly must never execute markup that came from the request or from a
 * stored file. Every response gets {@code X-Content-Type-Options: nosniff}. Error responses with a text entity are delivered as
 * {@code text/plain}, because Jersey otherwise negotiates the type from the {@code Accept} header and a browser navigation asks for
 * {@code text/html}. Renderable markup types (HTML, XML, SVG) get a sandboxing Content Security Policy unless the endpoint already sets its own
 * policy, as the IIIF Auth token service does for its intentional HTML page.
 */
@Provider
@Priority(Priorities.HEADER_DECORATOR)
public class ApiContentSecurityResponseFilter implements ContainerResponseFilter {

    static final String HEADER_CSP = "Content-Security-Policy";
    static final String HEADER_NOSNIFF = "X-Content-Type-Options";
    static final String CSP_SANDBOX = "sandbox; default-src 'none'";

    @Context
    private HttpServletResponse servletResponse;

    /**
     * {@inheritDoc}
     *
     * @should set nosniff on every response
     * @should deliver a text error as plain text when html is accepted
     * @should keep json error responses
     * @should sandbox html and xml responses
     * @should keep an existing content security policy
     * @should not sandbox json responses
     */
    @Override
    public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext) throws IOException {
        if (servletResponse != null && servletResponse.isCommitted()) {
            return;
        }
        responseContext.getHeaders().putSingle(HEADER_NOSNIFF, "nosniff");

        MediaType type = responseContext.getMediaType();
        if (responseContext.getStatus() >= 400 && isTextEntity(responseContext.getEntity()) && !isJson(type)) {
            responseContext.getHeaders().putSingle(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_PLAIN_TYPE.withCharset("UTF-8"));
            return;
        }
        if (isRenderableMarkup(type) && !hasContentSecurityPolicy(responseContext)) {
            responseContext.getHeaders().putSingle(HEADER_CSP, CSP_SANDBOX);
        }
    }

    private static boolean isTextEntity(Object entity) {
        return entity == null || entity instanceof String;
    }

    private static boolean isJson(MediaType type) {
        return type != null && (MediaType.APPLICATION_JSON_TYPE.isCompatible(type) || type.getSubtype().endsWith("+json"));
    }

    /**
     * Returns true for types a browser renders as a document that can run script: HTML, XHTML, SVG and XML (an XML document may contain
     * elements in the XHTML namespace).
     */
    static boolean isRenderableMarkup(MediaType type) {
        if (type == null) {
            return false;
        }
        String sub = type.getSubtype().toLowerCase();
        return "html".equals(sub) || "xml".equals(sub) || sub.endsWith("+xml");
    }

    private boolean hasContentSecurityPolicy(ContainerResponseContext responseContext) {
        return responseContext.getHeaders().containsKey(HEADER_CSP) || (servletResponse != null && servletResponse.getHeader(HEADER_CSP) != null);
    }
}
