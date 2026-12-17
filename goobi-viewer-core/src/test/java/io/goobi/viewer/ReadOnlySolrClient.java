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
package io.goobi.viewer;

import java.io.IOException;

import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrRequest;
import org.apache.solr.client.solrj.request.UpdateRequest;
import org.apache.solr.common.util.NamedList;

/**
 * Wraps a {@link SolrClient} and rejects all update requests, so tests can never write into the shared test index.
 */
public class ReadOnlySolrClient extends SolrClient {

    private static final long serialVersionUID = 1L;

    private final transient SolrClient delegate;

    /**
     * @param delegate Client that receives all non-update requests
     */
    public ReadOnlySolrClient(SolrClient delegate) {
        this.delegate = delegate;
    }

    @Override
    public NamedList<Object> request(SolrRequest<?> request, String collection) throws org.apache.solr.client.solrj.SolrServerException, IOException {
        if (request instanceof UpdateRequest) {
            throw new IllegalStateException("Schreiben in den gemeinsamen Test-SOLR ist verboten");
        }
        return delegate.request(request, collection);
    }

    @Override
    public void close() throws IOException {
        delegate.close();
    }
}
