/**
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
package io.goobi.viewer.connector;

import org.apache.solr.client.solrj.SolrClient;
import java.io.IOException;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;

import io.goobi.viewer.connector.utils.SolrSearchIndex;

/**
 * JUnit test classes that extend this class can use the embedded Solr server setup with a fixed viewer index.
 */
public abstract class AbstractSolrEnabledTest extends AbstractTest {

    /** Local test index (see DOCKER.md); the system property test.solr.url points the tests at another one, e.g. in CI. */
    public static final String SOLR_TEST_URL = System.getProperty("test.solr.url", "http://localhost:18983/solr/current");

    @BeforeAll
    public static void setUpClass() throws IOException {
        AbstractTest.setUpClass();
    }

    @BeforeEach
    public void setUp() {
        // The index detects a changed Solr URL by comparing its client against the configuration, so both point at the test index
        DataManager.getInstance().getConfiguration().overrideValue("solr.solrUrl", SOLR_TEST_URL);
        SolrClient client = SolrSearchIndex.getNewSolrClient(SOLR_TEST_URL);
        DataManager.getInstance().injectSearchIndex(new SolrSearchIndex(client, true));
    }
}