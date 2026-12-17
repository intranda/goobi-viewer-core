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
package io.goobi.viewer.solr;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.common.SolrInputDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.ReadOnlySolrClient;
import io.goobi.viewer.exceptions.IndexUnreachableException;

class SolrSearchIndexWriteTest {

    private SolrClient client;
    private SolrSearchIndex index;

    @BeforeEach
    void setUp() {
        client = mock(SolrClient.class);
        index = new SolrSearchIndex(client);
    }

    @Test
    void writeDocuments_shouldAddAndSoftCommit() throws Exception {
        List<SolrInputDocument> docs = List.of(new SolrInputDocument());
        index.writeDocuments(docs);
        verify(client).add(docs);
        verify(client).commit(true, true, true);
    }

    @Test
    void writeDocuments_shouldDoNothingForEmptyCollection() throws Exception {
        index.writeDocuments(List.of());
        verifyNoInteractions(client);
    }

    @Test
    void deleteDocuments_shouldDeleteByIdAndSoftCommit() throws Exception {
        index.deleteDocuments(List.of("ANNOTATION_PI_1_a"));
        verify(client).deleteById(List.of("ANNOTATION_PI_1_a"));
        verify(client).commit(true, true, true);
    }

    @Test
    void deleteDocuments_shouldDoNothingForEmptyCollection() throws Exception {
        index.deleteDocuments(List.of());
        verifyNoInteractions(client);
    }

    @Test
    void writeDocuments_shouldWrapSolrServerException() throws Exception {
        when(client.add(anyCollection())).thenThrow(new SolrServerException("x"));
        IndexUnreachableException e = assertThrows(IndexUnreachableException.class,
                () -> index.writeDocuments(List.of(new SolrInputDocument())));
        assertTrue(e.getCause() instanceof SolrServerException);
    }

    @Test
    void readOnlySolrClient_shouldRejectUpdateRequests() {
        SolrSearchIndex ro = new SolrSearchIndex(new ReadOnlySolrClient(mock(SolrClient.class)));
        Exception e = assertThrows(Exception.class, () -> ro.writeDocuments(List.of(new SolrInputDocument())));
        assertTrue(e instanceof IllegalStateException || e.getCause() instanceof IllegalStateException);
    }
}
