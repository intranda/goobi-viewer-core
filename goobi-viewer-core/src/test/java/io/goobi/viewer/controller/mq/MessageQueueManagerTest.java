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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import jakarta.jms.Connection;
import jakarta.jms.JMSSecurityException;
import jakarta.jms.MessageConsumer;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;

import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.RedeliveryPolicy;
import org.apache.activemq.ScheduledMessage;
import org.apache.activemq.broker.BrokerPlugin;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.TransportConnector;
import org.apache.activemq.broker.util.RedeliveryPlugin;
import org.apache.activemq.command.ActiveMQDestination;
import org.apache.activemq.command.ActiveMQQueue;
import org.apache.activemq.command.ActiveMQTopic;
import org.apache.activemq.security.AuthorizationMap;
import org.apache.activemq.security.AuthorizationPlugin;
import org.apache.activemq.security.SimpleAuthenticationPlugin;
import org.apache.activemq.store.kahadb.KahaDBPersistenceAdapter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MessageQueueManagerTest {

    /**
     * A normal ActiveMQ message ID must be embedded unchanged.
     * @verifies normal id no escaping
     * @see MessageQueueManager#buildMessageIdSelector
     */
    @Test
    void buildMessageIdSelector_shouldNormalIdNoEscaping() {
        String id = "ID:hostname-12345-1711670000000-1:1:1:1:1";
        assertEquals("JMSMessageID='ID:hostname-12345-1711670000000-1:1:1:1:1'",
                MessageQueueManager.buildMessageIdSelector(id));
    }

    /**
     * A single quote in the message ID must be doubled to produce valid JMS selector syntax.
     * Without escaping, JMSMessageID=''' is a syntax error; after escaping it becomes
     * JMSMessageID='''' which is a valid (non-matching) selector.
     * @verifies single quote is escaped
     * @see MessageQueueManager#buildMessageIdSelector
     */
    @Test
    void buildMessageIdSelector_shouldSingleQuoteIsEscaped() {
        assertEquals("JMSMessageID=''''", MessageQueueManager.buildMessageIdSelector("'"));
    }

    /**
     * Multiple quotes are all doubled.
     * @verifies multiple quotes all escaped
     * @see MessageQueueManager#buildMessageIdSelector
     */
    @Test
    void buildMessageIdSelector_shouldMultipleQuotesAllEscaped() {
        assertEquals("JMSMessageID='''it''s'''",
                MessageQueueManager.buildMessageIdSelector("'it's'"));
    }

    /**
     * Empty string is safe: produces an empty-string selector.
     * @verifies empty string produces empty selector
     * @see MessageQueueManager#buildMessageIdSelector
     */
    @Test
    void buildMessageIdSelector_shouldEmptyStringProducesEmptySelector() {
        assertEquals("JMSMessageID=''", MessageQueueManager.buildMessageIdSelector(""));
    }

    /**
     * A normal message type is embedded unchanged.
     * @verifies normal type no escaping
     * @see MessageQueueManager#buildJmsTypeSelector
     */
    @Test
    void buildJmsTypeSelector_shouldNormalTypeNoEscaping() {
        assertEquals("JMSType='PRERENDER_PDF'",
                MessageQueueManager.buildJmsTypeSelector("PRERENDER_PDF"));
    }

    /**
     * A single quote in the type must be doubled to produce valid JMS selector syntax.
     * @verifies single quote is escaped
     * @see MessageQueueManager#buildJmsTypeSelector
     */
    @Test
    void buildJmsTypeSelector_shouldSingleQuoteIsEscaped() {
        assertEquals("JMSType=''''", MessageQueueManager.buildJmsTypeSelector("'"));
    }

    private static final long MB = 1024L * 1024L;

    private BrokerService broker;

    @AfterEach
    void stopBroker() throws Exception {
        if (broker != null) {
            broker.stop();
        }
    }

    /**
     * Copies an ActiveMQ configuration into the temp folder with its store directories moved there, since stopping a broker creates its stores.
     */
    private static Path copyWithStoresIn(String configPath, String storeRoot, Path tempDir) throws IOException {
        String xml = Files.readString(Path.of(configPath), StandardCharsets.UTF_8).replace(storeRoot, tempDir.toString());
        return Files.writeString(tempDir.resolve("config_activemq.xml"), xml, StandardCharsets.UTF_8);
    }

    private static <T extends BrokerPlugin> T plugin(BrokerService broker, Class<T> type) {
        return Arrays.stream(broker.getPlugins()).filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }

    private static Set<String> names(Set<?> principals) {
        return principals.stream().map(p -> ((Principal) p).getName()).collect(Collectors.toCollection(TreeSet::new));
    }

    private static void assertRedelivery(RedeliveryPolicy policy, int maxRedeliveries, long initialDelay) {
        assertEquals(maxRedeliveries, policy.getMaximumRedeliveries());
        assertEquals(initialDelay, policy.getInitialRedeliveryDelay());
        assertEquals(1.5, policy.getBackOffMultiplier());
        assertTrue(policy.isUseExponentialBackOff());
    }

    private static void assertAcl(AuthorizationMap map, ActiveMQDestination destination, String read, String write, String admin) {
        assertEquals(new TreeSet<>(List.of(read.split(","))), names(map.getReadACLs(destination)), "read " + destination);
        assertEquals(new TreeSet<>(List.of(write.split(","))), names(map.getWriteACLs(destination)), "write " + destination);
        assertEquals(new TreeSet<>(List.of(admin.split(","))), names(map.getAdminACLs(destination)), "admin " + destination);
    }

    private static Map<String, Set<String>> userGroups(SimpleAuthenticationPlugin plugin) {
        return plugin.getUserGroups()
                .entrySet()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey,
                        e -> e.getValue().stream().map(Principal::getName).collect(Collectors.toCollection(TreeSet::new))));
    }

    /**
     * @see MessageQueueManager#createBroker(ActiveMQConfig)
     * @verifies configure broker from viewer configuration
     */
    @Test
    void createBroker_shouldConfigureBrokerFromViewerConfiguration(@TempDir Path tempDir) throws Exception {
        broker = MessageQueueManager.createBroker(new ActiveMQConfig(copyWithStoresIn("../goobi-viewer-config/src/main/resources/config_activemq.xml",
                "/opt/digiverso/viewer/activemq", tempDir)));

        assertEquals("localhost", broker.getBrokerName());
        assertTrue(broker.isSchedulerSupport());
        assertEquals(tempDir.resolve("scheduler").toFile(), broker.getSchedulerDirectoryFile());
        assertTrue(broker.isPersistent());

        List<TransportConnector> connectors = broker.getTransportConnectors();
        assertEquals(1, connectors.size());
        assertEquals("openwire", connectors.get(0).getName());
        assertEquals("tcp://127.0.0.1:61611?maximumConnections=1000&wireFormat.maxFrameSize=104857600", connectors.get(0).getUri().toString());

        RedeliveryPlugin redelivery = plugin(broker, RedeliveryPlugin.class);
        assertTrue(redelivery.isFallbackToDeadLetter());
        assertTrue(redelivery.isSendToDlqIfMaxRetriesExceeded());
        for (String queue : List.of("viewer", "pdf", "frontend")) {
            assertRedelivery(redelivery.getRedeliveryPolicyMap().getEntryFor(new ActiveMQQueue(queue)), 5, 10000);
        }
        assertRedelivery(redelivery.getRedeliveryPolicyMap().getEntryFor(new ActiveMQQueue("other")), 10, 300000);

        SimpleAuthenticationPlugin authentication = plugin(broker, SimpleAuthenticationPlugin.class);
        assertEquals(Map.of("goobi", "goobi", "worker", "worker"), authentication.getUserPasswords());
        assertEquals(Map.of("goobi", Set.of("admins", "publishers", "consumers"), "worker", Set.of("consumers")), userGroups(authentication));
        assertFalse(authentication.isAnonymousAccessAllowed());

        AuthorizationMap authorization = plugin(broker, AuthorizationPlugin.class).getMap();
        for (String queue : List.of("viewer", "pdf", "frontend")) {
            assertAcl(authorization, new ActiveMQQueue(queue), "admins,consumers", "admins,publishers", "admins,publishers");
        }
        assertAcl(authorization, new ActiveMQQueue("other"), "admins", "admins", "admins");
        assertAcl(authorization, new ActiveMQTopic("other"), "admins", "admins", "admins");

        KahaDBPersistenceAdapter kahaDB = (KahaDBPersistenceAdapter) broker.getPersistenceAdapter();
        assertEquals(tempDir.resolve("messages").toFile(), kahaDB.getDirectory());
        assertEquals(32 * MB, kahaDB.getJournalMaxFileLength());

        assertEquals(64 * MB, broker.getSystemUsage().getMemoryUsage().getLimit());
        assertEquals(512 * MB, broker.getSystemUsage().getStoreUsage().getLimit());
        assertEquals(128 * MB, broker.getSystemUsage().getTempUsage().getLimit());

        assertFalse(broker.getManagementContext().isCreateConnector());
    }

    /**
     * @see MessageQueueManager#createBroker(ActiveMQConfig)
     * @verifies configure broker from test configuration
     */
    @Test
    void createBroker_shouldConfigureBrokerFromTestConfiguration(@TempDir Path tempDir) throws Exception {
        broker = MessageQueueManager.createBroker(new ActiveMQConfig(copyWithStoresIn("src/test/resources/config_activemq.xml",
                "src/test/resources/activemq", tempDir)));

        assertEquals(tempDir.resolve("scheduler").toFile(), broker.getSchedulerDirectoryFile());
        assertTrue(broker.isPersistent());
        assertEquals("tcp://0.0.0.0:61618?maximumConnections=1000&wireFormat.maxFrameSize=104857600",
                broker.getTransportConnectors().get(0).getUri().toString());

        RedeliveryPlugin redelivery = plugin(broker, RedeliveryPlugin.class);
        assertRedelivery(redelivery.getRedeliveryPolicyMap().getEntryFor(new ActiveMQQueue("viewer")), 5, 10000);
        assertRedelivery(redelivery.getRedeliveryPolicyMap().getEntryFor(new ActiveMQQueue("pdf")), 10, 300000);

        SimpleAuthenticationPlugin authentication = plugin(broker, SimpleAuthenticationPlugin.class);
        assertEquals(Map.of("testadmin", "test", "worker", "worker"), authentication.getUserPasswords());

        AuthorizationMap authorization = plugin(broker, AuthorizationPlugin.class).getMap();
        assertAcl(authorization, new ActiveMQQueue("viewer"), "admins,consumers", "admins,publishers", "admins,publishers");
        assertAcl(authorization, new ActiveMQQueue("goobi_status"), "admins", "admins,consumers", "admins");

        assertEquals(tempDir.resolve("scheduler/activemq/messages").toFile(), ((KahaDBPersistenceAdapter) broker.getPersistenceAdapter()).getDirectory());
        assertEquals(64 * MB, broker.getSystemUsage().getMemoryUsage().getLimit());
    }

    /**
     * @see MessageQueueManager#createBroker(ActiveMQConfig)
     * @verifies enforce authentication queue permissions and scheduled delivery
     */
    @Test
    void createBroker_shouldEnforceAuthenticationQueuePermissionsAndScheduledDelivery(@TempDir Path tempDir) throws Exception {
        broker = MessageQueueManager.createBroker(new ActiveMQConfig(copyWithStoresIn("src/test/resources/config_activemq.xml",
                "src/test/resources/activemq", tempDir)));
        broker.start();
        broker.waitUntilStarted();
        ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory("tcp://127.0.0.1:61618");
        // The worker group may not read advisory topics, so its clients must not subscribe to them
        factory.setWatchTopicAdvisories(false);

        assertThrows(JMSSecurityException.class, () -> factory.createConnection("testadmin", "wrong").start());

        try (Connection admin = factory.createConnection("testadmin", "test");
                Connection worker = factory.createConnection("worker", "worker")) {
            admin.start();
            worker.start();
            Session adminSession = admin.createSession(false, Session.AUTO_ACKNOWLEDGE);
            Session workerSession = worker.createSession(false, Session.AUTO_ACKNOWLEDGE);

            assertThrows(JMSSecurityException.class, () -> workerSession.createProducer(workerSession.createQueue("viewer")));

            // Only admins may create the queue, so the admin's producer comes first
            MessageProducer adminProducer = adminSession.createProducer(adminSession.createQueue("viewer"));
            MessageConsumer workerConsumer = workerSession.createConsumer(workerSession.createQueue("viewer"));
            adminProducer.send(adminSession.createTextMessage("now"));
            TextMessage received = (TextMessage) workerConsumer.receive(5000);
            assertNotNull(received);
            assertEquals("now", received.getText());

            TextMessage delayed = adminSession.createTextMessage("later");
            delayed.setLongProperty(ScheduledMessage.AMQ_SCHEDULED_DELAY, 2000);
            adminProducer.send(delayed);
            assertNull(workerConsumer.receive(500), "scheduled message must not arrive before its delay");
            TextMessage late = (TextMessage) workerConsumer.receive(10000);
            assertNotNull(late);
            assertEquals("later", late.getText());
        }
    }
}
