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
package io.goobi.viewer.servlets;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;

class PpnResolverIT extends AbstractDatabaseAndSolrEnabledTest {

    /**
     * @verifies return 400 if record identifier missing
     */
    @Test
    void doGet_shouldReturn400IfRecordIdentifierMissing() throws Exception {

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        PpnResolver resolver = new PpnResolver();
        resolver.doGet(request, response);
        Assertions.assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
        Assertions.assertEquals(PpnResolver.ERRTXT_NO_ARGUMENT + PpnResolver.REQUEST_PARAM_NAME, response.getErrorMessage());
    }

    /**
     * @verifies return 404 if record not found
     */
    @Test
    void doGet_shouldReturn404IfRecordNotFound() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("id", "NOTFOUND");
        MockHttpServletResponse response = new MockHttpServletResponse();

        PpnResolver resolver = new PpnResolver();
        resolver.doGet(request, response);
        Assertions.assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus());
        Assertions.assertEquals(PpnResolver.ERRTXT_DOC_NOT_FOUND, response.getErrorMessage());
    }

    /**
     * @verifies return 400 if record identifier bad
     */
    @Test
    void doGet_shouldReturn400IfRecordIdentifierBad() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("id", "a:b");
        MockHttpServletResponse response = new MockHttpServletResponse();

        PpnResolver resolver = new PpnResolver();
        resolver.doGet(request, response);
        Assertions.assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
        Assertions.assertEquals(PpnResolver.ERRTXT_ILLEGAL_IDENTIFIER + ": a:b", response.getErrorMessage());

    }

    /**
     * @see PpnResolver#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return 410 if record deleted
     */
    @Test
    void doGet_shouldReturn410IfRecordDeleted() throws Exception {
        // The test index contains no trace documents, so simulate one
        SolrDocument traceDoc = new SolrDocument();
        traceDoc.setField(SolrConstants.IDDOC, "trace-iddoc");
        traceDoc.setField(SolrConstants.PI, "TRACE_PI");
        traceDoc.setField(SolrConstants.DATEDELETED, System.currentTimeMillis());
        SolrDocumentList hits = new SolrDocumentList();
        hits.add(traceDoc);
        hits.setNumFound(1);

        SolrSearchIndex originalIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex indexSpy = Mockito.spy(originalIndex);
        Mockito.doReturn(hits)
                .when(indexSpy)
                .search(ArgumentMatchers.startsWith("+" + SolrConstants.PI + ":\"TRACE_PI\""), ArgumentMatchers.isNull(), ArgumentMatchers.any());
        DataManager.getInstance().injectSearchIndex(indexSpy);
        try {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setParameter("id", "TRACE_PI");
            MockHttpServletResponse response = new MockHttpServletResponse();

            PpnResolver resolver = new PpnResolver();
            resolver.doGet(request, response);
            Assertions.assertEquals(HttpServletResponse.SC_GONE, response.getStatus());
            Assertions.assertEquals("/error/", response.getForwardedUrl());
        } finally {
            DataManager.getInstance().injectSearchIndex(originalIndex);
        }
    }
}
