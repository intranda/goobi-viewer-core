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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class TestDatabaseTest {

    private Properties savedProperties;

    @BeforeEach
    void saveProperties() {
        savedProperties = (Properties) System.getProperties().clone();
    }

    @AfterEach
    void restoreProperties() {
        System.setProperties(savedProperties);
    }

    /**
     * @see TestDatabase#jdbcUrl(String)
     * @verifies use host and port from system properties
     */
    @Test
    void jdbcUrl_shouldUseHostAndPortFromSystemProperties() {
        System.setProperty("test.db.host", "db");
        System.setProperty("test.db.port", "3306");
        assertEquals("jdbc:mariadb://db:3306/viewer_test_7", TestDatabase.jdbcUrl("viewer_test_7"));
    }

    /**
     * @see TestDatabase#jdbcUrl(String)
     * @verifies default to localhost port 13306
     */
    @Test
    void jdbcUrl_shouldDefaultToLocalhostPort13306() {
        System.clearProperty("test.db.host");
        System.clearProperty("test.db.port");
        assertEquals("jdbc:mariadb://localhost:13306/x", TestDatabase.jdbcUrl("x"));
    }

    /**
     * @see TestDatabase#persistenceProperties(String)
     * @verifies contain MariaDB driver and credentials
     */
    @Test
    void persistenceProperties_shouldContainMariaDbDriverAndCredentials() {
        System.clearProperty("test.db.user");
        System.clearProperty("test.db.password");
        Map<String, String> props = TestDatabase.persistenceProperties("viewer_test_1");
        assertEquals("org.mariadb.jdbc.Driver", props.get("jakarta.persistence.jdbc.driver"));
        assertEquals("root", props.get("jakarta.persistence.jdbc.user"));
        assertEquals("test", props.get("jakarta.persistence.jdbc.password"));
        assertTrue(props.get("jakarta.persistence.jdbc.url").endsWith("/viewer_test_1"));
    }

    /**
     * @see TestDatabase#recreateDatabase(String)
     * @verifies name compose command when server unreachable
     */
    @Test
    void recreateDatabase_shouldNameComposeCommandWhenServerUnreachable() throws IOException {
        int freePort;
        try (ServerSocket socket = new ServerSocket(0)) {
            freePort = socket.getLocalPort();
        }
        System.setProperty("test.db.host", "localhost");
        System.setProperty("test.db.port", String.valueOf(freePort));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> TestDatabase.recreateDatabase("viewer_test_unreachable"));
        assertTrue(e.getMessage().contains("docker compose --profile test up -d --wait test-mariadb"), e.getMessage());
    }

    /**
     * @see TestDatabase#databaseName()
     * @verifies append process id to configured name
     */
    @Test
    void databaseName_shouldAppendProcessIdToConfiguredName() {
        System.setProperty("test.db.name", "viewer_test_3");
        assertEquals("viewer_test_3_" + ProcessHandle.current().pid(), TestDatabase.databaseName());
    }
}
