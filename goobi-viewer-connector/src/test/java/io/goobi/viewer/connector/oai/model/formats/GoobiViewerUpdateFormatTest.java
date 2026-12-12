/*
 * This file is part of the Goobi viewer Connector - OAI-PMH and SRU interfaces for digital objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.connector.oai.model.formats;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.connector.oai.RequestHandler;

class GoobiViewerUpdateFormatTest {

    /**
     * @see GoobiViewerUpdateFormat#dateParams(RequestHandler)
     * @verifies encode the values
     */
    @Test
    void dateParams_shouldEncodeTheValues() {
        RequestHandler handler = Mockito.mock(RequestHandler.class);
        Mockito.when(handler.getFrom()).thenReturn("2020-01-01&action=getlist_crowdsourcing");
        Mockito.when(handler.getUntil()).thenReturn("2021-01-01T00:00:00Z");

        assertEquals("&from=2020-01-01%26action%3Dgetlist_crowdsourcing&until=2021-01-01T00%3A00%3A00Z",
                GoobiViewerUpdateFormat.dateParams(handler));
        assertEquals("", GoobiViewerUpdateFormat.dateParams(Mockito.mock(RequestHandler.class)));
    }

    /**
     * @see GoobiViewerUpdateFormat#identifierParam(String)
     * @verifies encode the identifier
     */
    @Test
    void identifierParam_shouldEncodeTheIdentifier() {
        assertEquals("&identifier=PPN123%26first%3D0+x%23", GoobiViewerUpdateFormat.identifierParam("PPN123&first=0 x#"));
        assertEquals("&identifier=PPN123", GoobiViewerUpdateFormat.identifierParam("PPN123"));
    }
}
