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
package io.goobi.viewer.solr.characterization;

import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.Application;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.impl.JPADAO;
import io.goobi.viewer.exceptions.DAOException;

/**
 * Base class of REST characterization tests. Every request runs as the scenario chosen with {@link #as(AccessScenario)}.
 *
 * <p>The REST container and the test database fixture are set up once per test class, so tests of a subclass must not write to the database.
 */
@TestInstance(Lifecycle.PER_CLASS)
@ResourceLock("DataManager")
@ResourceLock("TestDB")
public abstract class AbstractCharacterizationRestTest extends AbstractRestApiTest {

    @BeforeAll
    void startContainer() throws Exception {
        super.setUp();
    }

    @AfterAll
    void stopContainer() throws Exception {
        super.tearDown();
    }

    /**
     * Does nothing; the container is started once per class by {@link #startContainer()}.
     */
    @Override
    public void setUp() {
        // intentionally empty
    }

    /**
     * Does nothing; the container is stopped once per class by {@link #stopContainer()}.
     */
    @Override
    public void tearDown() {
        // intentionally empty
    }

    @Override
    protected DeploymentContext configureDeployment() {
        AbstractBinder binder = new AbstractBinder() {

            @Override
            protected void configure() {
                bind(urls).to(AbstractApiUrlManager.class);
                bind(DataManager.getInstance().getConfiguration()).to(Configuration.class);
            }
        };
        ServletDeploymentContext.Builder builder = ServletDeploymentContext.forServlet(new ServletContainer(new Application(binder)))
                .addFilter(AccessScenarioFilter.class, "accessScenario");
        addFilters(builder);
        return builder.build();
    }

    /**
     * Registers further filters behind the scenario filter.
     *
     * @param builder deployment builder
     */
    protected void addFilters(ServletDeploymentContext.Builder builder) {
        // none by default
    }

    /**
     * Runs the following requests and configuration lookups as the given scenario.
     *
     * @param scenario access scenario
     */
    protected void as(AccessScenario scenario) {
        AccessScenarioFilter.setCurrent(scenario);
        AccessScenarios.applyConfiguration(scenario);
    }

    /**
     * Starts every test as an anonymous external request with empty caches.
     */
    @BeforeEach
    protected void startAsAnonymousExternal() {
        as(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.clearCaches();
    }

    @AfterEach
    void resetScenario() throws DAOException {
        AccessScenarioFilter.setCurrent(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.reset();
        ((JPADAO) DataManager.getInstance().getDao()).clear();
    }
}
