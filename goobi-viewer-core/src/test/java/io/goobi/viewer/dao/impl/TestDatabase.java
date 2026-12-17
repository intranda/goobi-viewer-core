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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.Statement;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Provides the connection settings of the MariaDB sidecar database used by the test suite.
 *
 * <p>Host, port and credentials come from the system properties {@code test.db.host}, {@code test.db.port}, {@code test.db.user} and
 * {@code test.db.password}; the defaults match the {@code test-mariadb} service in {@code docker-compose.yml}. Surefire sets
 * {@code test.db.name} per fork so that parallel forks never share a database; each database is dropped again when its JVM ends.
 */
public final class TestDatabase {

    /** Command that starts the sidecar database locally. */
    public static final String START_COMMAND = "docker compose --profile test up -d --wait test-mariadb";

    private static final Pattern DATABASE_NAME = Pattern.compile("\\w+");

    private TestDatabase() {
    }

    /**
     * Returns the name of the database this JVM uses.
     *
     * <p>The process id makes the name unique per JVM, so that two test runs against the same sidecar never drop each other's database.
     *
     * @return value of {@code test.db.name} (default {@code viewer_test_1}) followed by the process id
     * @should append process id to configured name
     */
    public static String databaseName() {
        return System.getProperty("test.db.name", "viewer_test_1") + "_" + ProcessHandle.current().pid();
    }

    /**
     * Returns the JDBC URL of the given database on the sidecar server.
     *
     * @param databaseName database name
     * @return JDBC URL
     * @should use host and port from system properties
     * @should default to localhost port 13306
     */
    public static String jdbcUrl(String databaseName) {
        return serverUrl() + databaseName;
    }

    /**
     * Returns the overrides for the persistence unit {@code intranda_viewer_test} that point it at the given database.
     *
     * @param databaseName database name
     * @return persistence unit properties
     * @should contain MariaDB driver and credentials
     */
    public static Map<String, String> persistenceProperties(String databaseName) {
        return Map.of("jakarta.persistence.jdbc.driver", "org.mariadb.jdbc.Driver",
                "jakarta.persistence.jdbc.url", jdbcUrl(databaseName),
                "jakarta.persistence.jdbc.user", user(),
                "jakarta.persistence.jdbc.password", password());
    }

    /**
     * Drops and recreates the given database, so that a test run always starts with an empty schema.
     *
     * @param databaseName database name; only letters, digits and underscores
     * @throws SQLException if the server rejects the statements
     * @throws IllegalStateException if the server cannot be reached
     * @should name compose command when server unreachable
     */
    public static void recreateDatabase(String databaseName) throws SQLException {
        if (!DATABASE_NAME.matcher(databaseName).matches()) {
            throw new IllegalArgumentException("Invalid test database name: " + databaseName);
        }
        try (Connection conn = DriverManager.getConnection(serverUrl() + "?connectTimeout=3000", user(), password());
                Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + databaseName);
            stmt.executeUpdate("CREATE DATABASE " + databaseName + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> dropDatabase(databaseName)));
        } catch (SQLNonTransientConnectionException e) {
            throw new IllegalStateException("Test database not reachable at " + serverUrl() + ". Start it with: " + START_COMMAND, e);
        }
    }

    private static void dropDatabase(String databaseName) {
        try (Connection conn = DriverManager.getConnection(serverUrl() + "?connectTimeout=3000", user(), password());
                Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + databaseName);
        } catch (SQLException e) {
            // Best effort at JVM shutdown; the sidecar keeps its data in memory only and loses it when stopped
        }
    }

    private static String serverUrl() {
        return "jdbc:mariadb://" + System.getProperty("test.db.host", "localhost") + ":" + System.getProperty("test.db.port", "13306") + "/";
    }

    static String user() {
        return System.getProperty("test.db.user", "root");
    }

    static String password() {
        return System.getProperty("test.db.password", "test");
    }
}
