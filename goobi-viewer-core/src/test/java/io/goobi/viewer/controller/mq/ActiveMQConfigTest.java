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
package io.goobi.viewer.controller.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.activemq.broker.BrokerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

class ActiveMQConfigTest {

    private static final String activeMqConfigPath = "src/test/resources/config_activemq.xml";

    ActiveMQConfig config;
    
    @BeforeEach
    public void setUp() throws IOException {
        this.config = new ActiveMQConfig(Paths.get(activeMqConfigPath));
    }
    
    /**
     * @verifies read uri
     * @see ActiveMQConfig#getConnectorURI
     */
    @Test
    void getConnectorURI_shouldReadUri() {
        assertEquals("tcp://0.0.0.0:61618", config.getConnectorURI());
    }
    
    /**
     * @verifies read user name
     * @see ActiveMQConfig#getUsernameAdmin
     */
    @Test
    void getUsernameAdmin_shouldReadUserName() {
        assertEquals("testadmin", config.getUsernameAdmin());
    }
    
    /**
     * @verifies read password
     * @see ActiveMQConfig#getPasswordAdmin
     */
    @Test
    void getPasswordAdmin_shouldReadPassword() {
        assertEquals("test", config.getPasswordAdmin());
    }
    
    /**
     * @verifies read scheduler directory
     * @see ActiveMQConfig#getSchedulerDirectory
     */
    @Test
    void getSchedulerDirectory_shouldReadSchedulerDirectory() {
        assertEquals("src/test/resources/activemq/scheduler", config.getSchedulerDirectory());
    }

    /**
     * @see ActiveMQConfig#createBrokerService()
     * @verifies skip unsupported elements and attributes
     */
    @Test
    void createBrokerService_shouldSkipUnsupportedElementsAndAttributes() throws Exception {
        String xml = "<beans><broker brokerName=\"test-unsupported\" persistent=\"false\" unknownAttribute=\"x\">"
                + "<destinationPolicy><policyMap/></destinationPolicy>"
                + "<plugins><loggingBrokerPlugin/></plugins>"
                + "<managementContext><managementContext createConnector=\"false\" unknownAttribute=\"x\"/></managementContext>"
                + "</broker></beans>";
        ActiveMQConfig inlineConfig = new ActiveMQConfig(DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(new InputSource(new StringReader(xml))));

        BrokerService broker = inlineConfig.createBrokerService();

        assertEquals("test-unsupported", broker.getBrokerName());
        assertFalse(broker.isPersistent());
        assertEquals(0, broker.getPlugins().length);
        assertFalse(broker.getManagementContext().isCreateConnector());
    }
}
