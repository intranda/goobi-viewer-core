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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.sql.ResultSet;
import java.sql.Statement;

import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.ext.mysql.MySqlDataTypeFactory;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseEnabledTest;

class MariaDbJdbcDatabaseTesterTest extends AbstractDatabaseEnabledTest {

    /**
     * @see MariaDbJdbcDatabaseTester#getConnection()
     * @verifies disable foreign key checks
     */
    @Test
    void getConnection_shouldDisableForeignKeyChecks() throws Exception {
        IDatabaseConnection connection = new MariaDbJdbcDatabaseTester(TestDatabase.databaseName()).getConnection();
        try (Statement stmt = connection.getConnection().createStatement();
                ResultSet rs = stmt.executeQuery("SELECT @@SESSION.foreign_key_checks")) {
            rs.next();
            assertEquals(0, rs.getInt(1));
        } finally {
            connection.close();
        }
    }

    /**
     * @see MariaDbJdbcDatabaseTester#getConnection()
     * @verifies use MySQL data type factory
     */
    @Test
    void getConnection_shouldUseMySqlDataTypeFactory() throws Exception {
        IDatabaseConnection connection = new MariaDbJdbcDatabaseTester(TestDatabase.databaseName()).getConnection();
        try {
            assertInstanceOf(MySqlDataTypeFactory.class, connection.getConfig().getProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY));
        } finally {
            connection.close();
        }
    }

    /**
     * @see MariaDbJdbcDatabaseTester#getConnection()
     * @verifies reuse connection until closed
     */
    @Test
    void getConnection_shouldReuseConnectionUntilClosed() throws Exception {
        MariaDbJdbcDatabaseTester tester = new MariaDbJdbcDatabaseTester(TestDatabase.databaseName());
        IDatabaseConnection first = tester.getConnection();
        assertSame(first, tester.getConnection());
        tester.close();
        assertNotSame(first, tester.getConnection());
        tester.close();
    }
}
