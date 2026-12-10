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
package io.goobi.viewer.dao.impl;

import java.sql.SQLException;
import java.sql.Statement;

import org.dbunit.IOperationListener;
import org.dbunit.JdbcDatabaseTester;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.ext.mysql.MySqlDataTypeFactory;
import org.dbunit.ext.mysql.MySqlMetadataHandler;

/**
 * Loads the DBUnit test fixture into the MariaDB test database.
 *
 * <p>The database name doubles as DBUnit schema; without it DBUnit reads the tables of every database on the server and reports them as
 * ambiguous. Foreign key checks are off on the DBUnit connection: CLEAN_INSERT empties the fixture tables in dataset order, which would otherwise fail on
 * rows that tests wrote into tables outside the dataset.
 */
public class MariaDbJdbcDatabaseTester extends JdbcDatabaseTester {

    private IDatabaseConnection connection;

    /**
     * Creates a new MariaDbJdbcDatabaseTester instance for the given database on the test server.
     *
     * @param databaseName database name
     * @throws ClassNotFoundException if the MariaDB driver is missing
     */
    public MariaDbJdbcDatabaseTester(String databaseName) throws ClassNotFoundException {
        super("org.mariadb.jdbc.Driver", TestDatabase.jdbcUrl(databaseName), TestDatabase.user(), TestDatabase.password(),
                databaseName);
        // DBUnit's default listener closes the connection after every operation
        setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
    }

    /**
     * Returns the connection of this tester, opening and configuring it on first use.
     *
     * <p>The connection stays open across test methods because DBUnit caches the table metadata per connection; reading it anew for every test
     * dominates the run time on MariaDB.
     *
     * @return DBUnit connection
     * @throws Exception if the connection cannot be opened
     * @should disable foreign key checks
     * @should use MySQL data type factory
     * @should reuse connection until closed
     */
    @Override
    public IDatabaseConnection getConnection() throws Exception {
        if (connection == null) {
            IDatabaseConnection databaseConnection = super.getConnection();
            DatabaseConfig databaseConfig = databaseConnection.getConfig();
            databaseConfig.setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY, new MySqlDataTypeFactory());
            databaseConfig.setProperty(DatabaseConfig.PROPERTY_METADATA_HANDLER, new MySqlMetadataHandler());
            databaseConfig.setProperty(DatabaseConfig.FEATURE_BATCHED_STATEMENTS, true);
            try (Statement stmt = databaseConnection.getConnection().createStatement()) {
                stmt.execute("SET FOREIGN_KEY_CHECKS=0");
            }
            connection = databaseConnection;
        }
        return connection;
    }

    /**
     * Closes the connection of this tester.
     *
     * @throws SQLException if closing fails
     */
    public void close() throws SQLException {
        if (connection != null) {
            connection.close();
            connection = null;
        }
    }
}
