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
package io.goobi.viewer.api.rest.v1.index;

import static io.goobi.viewer.api.rest.v1.ApiUrls.INDEXER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.filters.AuthorizationFilter;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.Application;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.mq.MessageQueueManager;

class IndexerResourceTest extends AbstractRestApiTest {

    private static final String BODY = "{\"application\":\"goobi-viewer-indexer\",\"version\":\"0.0-spoofed\",\"hotfolderFileCount\":0}";

    private String originalVersion;

    @Override
    protected DeploymentContext configureDeployment() {
        AbstractBinder binder = new AbstractBinder() {

            @Override
            protected void configure() {
                bind(urls).to(AbstractApiUrlManager.class);
                bind(DataManager.getInstance().getConfiguration()).to(Configuration.class);
                bind(Mockito.mock(MessageQueueManager.class)).to(MessageQueueManager.class);
            }
        };
        ResourceConfig config = new Application(binder);
        return ServletDeploymentContext.forServlet(new ServletContainer(config)).build();
    }

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        originalVersion = DataManager.getInstance().getIndexerVersion();
    }

    @Override
    @AfterEach
    public void tearDown() throws Exception {
        DataManager.getInstance().setIndexerVersion(originalVersion);
        super.tearDown();
    }

    /**
     * @see IndexerResource#setIndexerVersion(io.goobi.viewer.api.rest.model.IndexerDataRequestParameters)
     * @verifies reject request without valid token
     */
    @Test
    void setIndexerVersion_shouldRejectRequestWithoutValidToken() {
        try (Response response = target(INDEXER + "/version").request()
                .put(Entity.entity(BODY, MediaType.APPLICATION_JSON))) {
            assertEquals(401, response.getStatus());
        }
        try (Response response = target(INDEXER + "/version").request()
                .header(AuthorizationFilter.TOKEN_HEADER, "wrong")
                .put(Entity.entity(BODY, MediaType.APPLICATION_JSON))) {
            assertEquals(401, response.getStatus());
        }
        assertEquals(originalVersion, DataManager.getInstance().getIndexerVersion());
    }

    /**
     * @see IndexerResource#setIndexerVersion(io.goobi.viewer.api.rest.model.IndexerDataRequestParameters)
     * @verifies accept request with valid token
     */
    @Test
    void setIndexerVersion_shouldAcceptRequestWithValidToken() {
        try (Response response = target(INDEXER + "/version").request()
                .header(AuthorizationFilter.TOKEN_HEADER, DataManager.getInstance().getConfiguration().getWebApiToken())
                .put(Entity.entity(BODY, MediaType.APPLICATION_JSON))) {
            assertEquals(200, response.getStatus());
        }
        assertTrue(DataManager.getInstance().getIndexerVersion().contains("0.0-spoofed"));
    }
}
