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
package io.goobi.viewer.api.rest.exceptions;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.jaxrs.ContentLibExceptionMapper;
import io.goobi.viewer.solr.SolrTools;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.ext.Provider;

/**
 * JAX-RS exception mapper that converts {@link ContentLibException} instances to HTTP error responses; see {@link ContentLibExceptionMapper}.
 *
 * <p>
 * Stack traces are only logged and never sent to clients.
 *
 * @author Florian Alpers
 */
@Provider
public class ContentExceptionMapper extends ContentLibExceptionMapper {

    /** Creates an instance whose request and response are injected by the container. */
    public ContentExceptionMapper() {
        super();
    }

    /**
     * Creates an instance for explicit use by another exception mapper.
     *
     * @param request servlet request, may be null
     * @param response servlet response, may be null
     * @should never send a stack trace
     * @should map a missing image to not found
     */
    public ContentExceptionMapper(HttpServletRequest request, HttpServletResponse response) {
        super(request, response);
    }

    @Override
    protected String describe(ContentLibException cause) {
        return SolrTools.extractExceptionMessageHtmlTitle(cause.getMessage());
    }
}
