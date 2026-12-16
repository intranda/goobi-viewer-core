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
package io.goobi.viewer.connector;

import java.io.IOException;

import org.dbunit.IDatabaseTester;
import org.dbunit.dataset.DataSetException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.impl.JPADAO;
import io.goobi.viewer.dao.impl.MariaDbJdbcDatabaseTester;
import io.goobi.viewer.dao.impl.TestDataset;
import io.goobi.viewer.dao.impl.TestDatabase;
import io.goobi.viewer.dao.impl.TestEntityManagerFactoryHolder;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.solr.characterization.AccessScenarios;

/**
 * Base class for connector integration tests that need the shared MariaDB test database in addition to the Solr test index.
 *
 * <p>It does not extend the core database base class because that one reads its configuration from paths relative to the core module.
 */
public abstract class AbstractConnectorDatabaseIT extends AbstractSolrEnabledTest {

    /** Static suffix of the reference configuration that keeps hidden records out of every listing. */
    private static final String STATIC_QUERY_SUFFIX = "-BOOL_HIDE:true";

    private static MariaDbJdbcDatabaseTester databaseTester;

    private static String originalSolrUrl;

    private static String originalStaticQuerySuffix;

    /**
     * Connects the core DAO to the test database, applies the static query suffix of the reference configuration and prepares the shared fixture.
     *
     * @throws IOException if the fixture cannot be read
     * @throws DataSetException if the fixture is not a valid data set
     * @throws ClassNotFoundException if the MariaDB driver is missing
     * @throws DAOException if the persistence unit cannot be opened
     */
    @BeforeAll
    public static void setUpDatabase() throws IOException, DataSetException, ClassNotFoundException, DAOException {
        DataManager.getInstance().injectDao(TestEntityManagerFactoryHolder.newDao());
        originalSolrUrl = DataManager.getInstance().getConfiguration().getSolrUrl();
        DataManager.getInstance().getConfiguration().overrideValue("urls.solr", SOLR_TEST_URL);
        originalStaticQuerySuffix = DataManager.getInstance().getConfiguration().getStaticQuerySuffix();
        DataManager.getInstance().getConfiguration().overrideValue("search.staticQuerySuffix", STATIC_QUERY_SUFFIX);
        databaseTester = new MariaDbJdbcDatabaseTester(TestDatabase.databaseName());
        TestDataset.load(databaseTester);
    }

    /**
     * Inserts the fixture into the test database.
     *
     * @throws Exception if the database cannot be reached
     */
    @BeforeEach
    public void insertFixture() throws Exception {
        // Typed as the dbunit interface so that the dbunit dependency stays a directly used one for the dependency analysis
        IDatabaseTester tester = databaseTester;
        tester.onSetup();
    }

    /**
     * Removes the fixture and restores the shared state of the access scenarios.
     *
     * @throws Exception if the database cannot be reached
     */
    @AfterEach
    public void removeFixture() throws Exception {
        AccessScenarios.reset();
        // Typed as the dbunit interface so that the dbunit dependency stays a directly used one for the dependency analysis
        IDatabaseTester tester = databaseTester;
        tester.onTearDown();
        ((JPADAO) DataManager.getInstance().getDao()).clear();
    }

    /**
     * Restores the static query suffix and releases the connection of the database tester.
     *
     * @throws Exception if the connection cannot be closed
     */
    @AfterAll
    public static void closeDatabase() throws Exception {
        DataManager.getInstance().getConfiguration().overrideValue("search.staticQuerySuffix", originalStaticQuerySuffix);
        DataManager.getInstance().getConfiguration().overrideValue("urls.solr", originalSolrUrl);
        if (databaseTester != null) {
            databaseTester.close();
        }
    }
}
