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
import org.apache.solr.client.solrj.SolrServerException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrSearchIndex;

/**
 * JUnit test classes that extend this class can use the embedded Solr server setup with a fixed viewer index.
 */
@ResourceLock("Solr")
public abstract class AbstractSolrEnabledTest extends AbstractTest {

    protected static String iddocKleiuniv = null;

    private static SolrClient client;

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractTest.setUpClass();
        TestSolr.assertDataDir();
        client = SolrSearchIndex.getNewSolrClient();
        try {
            client.ping();
        } catch (SolrServerException | IOException e) {
            Assertions.fail("Test Solr not reachable at " + TestSolr.url() + ". Start it with: " + TestSolr.START_COMMAND, e);
        }
    }

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        DataManager.getInstance().injectSearchIndex(new SolrSearchIndex(new ReadOnlySolrClient(client)));

        // Load current IDDOC for PPN517154005, which is used in many tests
        if (iddocKleiuniv == null) {
            iddocKleiuniv = DataManager.getInstance().getSearchIndex().getIddocFromIdentifier(PI_KLEIUNIV);
        }
        Assertions.assertNotNull(iddocKleiuniv);
    }

    @AfterAll
    public static void tearDownClass() throws Exception {
        if (client != null) {
            client.close();
            client = null;
        }
        // Replace the now-defunct (closed-client) search index in the singleton with a fresh lazy one, so a
        // subsequent non-Solr test class does not inherit the dead index. injectSearchIndex ignores null, hence
        // a fresh instance rather than null.
        DataManager.getInstance().injectSearchIndex(new SolrSearchIndex(null));
    }
}
