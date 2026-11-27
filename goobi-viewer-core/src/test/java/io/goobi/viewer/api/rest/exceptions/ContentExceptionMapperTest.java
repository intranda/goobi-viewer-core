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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.Response;

class ContentExceptionMapperTest {

    private final HttpServletRequest request = Mockito.mock(HttpServletRequest.class);

    /**
     * @see ContentExceptionMapper#toResponse(ContentLibException)
     * @verifies never send a stack trace
     */
    @Test
    void toResponse_shouldNeverSendAStackTrace() throws Exception {
        Mockito.when(request.getRequestURI()).thenReturn("/viewer/api/v1/records/PPN1/files/images/1.tif/info.json");
        Response response = new ContentExceptionMapper(request, null).toResponse(new ContentLibException("unexpected"));
        assertEquals(500, response.getStatus());
        assertFalse(new ObjectMapper().writeValueAsString(response.getEntity()).contains("stacktrace"));
    }

    /**
     * @see ContentExceptionMapper#toResponse(ContentLibException)
     * @verifies map a missing image to not found
     */
    @Test
    void toResponse_shouldMapAMissingImageToNotFound() {
        Mockito.when(request.getRequestURI()).thenReturn("/viewer/api/v1/records/PPN1/files/images/1.tif/info.json");
        assertEquals(404, new ContentExceptionMapper(request, null).toResponse(new ContentNotFoundException("missing")).getStatus());
    }
}
