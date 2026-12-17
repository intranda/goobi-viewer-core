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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.ws.rs.core.UriBuilder;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import org.apache.activemq.RedeliveryPolicy;
import org.apache.activemq.broker.BrokerPlugin;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.TransportConnector;
import org.apache.activemq.broker.jmx.ManagementContext;
import org.apache.activemq.broker.region.policy.RedeliveryPolicyMap;
import org.apache.activemq.broker.util.RedeliveryPlugin;
import org.apache.activemq.filter.DestinationMapEntry;
import org.apache.activemq.security.AuthenticationUser;
import org.apache.activemq.security.AuthorizationEntry;
import org.apache.activemq.security.AuthorizationPlugin;
import org.apache.activemq.security.DefaultAuthorizationMap;
import org.apache.activemq.security.SimpleAuthenticationPlugin;
import org.apache.activemq.store.kahadb.KahaDBPersistenceAdapter;
import org.apache.activemq.usage.SystemUsage;
import org.apache.activemq.usage.Usage;
import org.apache.activemq.util.IntrospectionSupport;
import org.apache.activemq.util.XBeanByteConverterUtil;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import de.unigoettingen.sub.commons.util.PathConverter;

/**
 * Reads and exposes configuration values from an ActiveMQ XML configuration file, such as the broker
 * connector URI, admin credentials, and the scheduler directory.
 *
 * <p>The file uses the ActiveMQ XML (XBean) schema, but is interpreted here without Spring: {@link #createBrokerService()} supports the elements
 * the viewer ships with and reports any other element as a warning.
 */
public class ActiveMQConfig {

    private static final Logger logger = LogManager.getLogger(ActiveMQConfig.class);

    private static final String ATTRIBUTE_LIMIT = "limit";
    private static final Set<String> BROKER_ATTRIBUTES = Set.of("brokerName", "schedulerSupport", "schedulerDirectory", "persistent");

    private final Document config;
    private final Path configFilePath;

    public ActiveMQConfig(Document config) {
        this.config = config;
        this.configFilePath = null;
    }

    public ActiveMQConfig(Path filePath) throws IOException {
        this.configFilePath = filePath;
        if (Files.exists(filePath)) {
            try {
                DocumentBuilderFactory builderFactory = DocumentBuilderFactory.newInstance();
                builderFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                builderFactory.setFeature("http://xml.org/sax/features/external-general-entities", false);
                builderFactory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
                DocumentBuilder builder = builderFactory.newDocumentBuilder();
                this.config = builder.parse(filePath.toFile());
            } catch (ParserConfigurationException | SAXException | IOException e) {
                throw new IOException("Cannot parse xml document from path " + filePath);
            }
        } else {
            throw new FileNotFoundException("Cannot find configuration file " + filePath);
        }

    }

    public ActiveMQConfig(String filename) throws IOException {
        this(getConfigResource(filename));

    }

    public static Path getConfigResource(String filename) {
        URI uri = PathConverter.toURI(ActiveMQConfig.class.getClassLoader().getResource(""));
        return PathConverter.getPath(uri).resolve(filename);
    }

    public String getConnectorURI() {

        String uriString = getValue("/beans/broker/transportConnectors/transportConnector[@name=\"openwire\"]/@uri", "tcp://0.0.0.0:61616");
        return UriBuilder.fromUri(uriString).replaceQuery("").build().toString();
    }

    public String getUsernameAdmin() {
        NodeList nodes = getNodes("/beans/broker/plugins/simpleAuthenticationPlugin/users/authenticationUser");
        if (nodes != null) {
            for (int i = 0; i < nodes.getLength(); i++) {
                Node node = nodes.item(i);
                Node attrGroups = node.getAttributes().getNamedItem("groups");
                if (attrGroups != null) {
                    String groups = attrGroups.getNodeValue();
                    if (groups != null && groups.contains("admins")) {
                        return node.getAttributes().getNamedItem("username").getNodeValue();
                    }
                }

            }
        }

        return "goobi";
    }

    public String getPasswordAdmin() {
        NodeList nodes = getNodes("/beans/broker/plugins/simpleAuthenticationPlugin/users/authenticationUser");
        if (nodes != null) {
            for (int i = 0; i < nodes.getLength(); i++) {
                Node node = nodes.item(i);
                Node attrGroups = node.getAttributes().getNamedItem("groups");
                if (attrGroups != null) {
                    String groups = attrGroups.getNodeValue();
                    if (groups != null && groups.contains("admins")) {
                        return node.getAttributes().getNamedItem("password").getNodeValue();
                    }
                }

            }
        }

        return "goobi";
    }

    public String getSchedulerDirectory() {
        return getValue("/beans/broker/@schedulerDirectory", "/temp/scheduler");
    }

    public Path getConfigFilePath() {
        return this.configFilePath;
    }

    /**
     * Creates the embedded broker described by this configuration, without starting it.
     *
     * <p>Supported are the broker attributes brokerName, schedulerSupport, schedulerDirectory and persistent, and the elements transportConnectors,
     * plugins (redeliveryPlugin, simpleAuthenticationPlugin, authorizationPlugin), persistenceAdapter (kahaDB), systemUsage and managementContext.
     *
     * @return configured broker
     * @throws Exception if the broker cannot be configured; BrokerService declares no narrower type
     * @should skip unsupported elements and attributes
     */
    public BrokerService createBrokerService() throws Exception {
        Element brokerElement = childElement(config.getDocumentElement(), "broker")
                .orElseThrow(() -> new IOException("No broker element in ActiveMQ configuration " + configFilePath));
        BrokerService broker = new BrokerService();
        for (Node attribute : attributes(brokerElement)) {
            if (BROKER_ATTRIBUTES.contains(attribute.getNodeName())) {
                IntrospectionSupport.setProperty(broker, attribute.getNodeName(), attribute.getNodeValue());
            } else {
                logger.warn("Unsupported attribute broker/@{} in ActiveMQ configuration is ignored", attribute.getNodeName());
            }
        }
        for (Element child : childElements(brokerElement)) {
            switch (child.getNodeName()) {
                case "transportConnectors" -> {
                    for (Element connectorElement : childElements(child)) {
                        broker.addConnector(applyAttributes(new TransportConnector(), connectorElement));
                    }
                }
                case "plugins" -> broker.setPlugins(createPlugins(child));
                case "persistenceAdapter" -> configurePersistenceAdapter(broker, child);
                case "systemUsage" -> broker.setSystemUsage(createSystemUsage(child));
                case "managementContext" -> {
                    for (Element contextElement : childElements(child)) {
                        broker.setManagementContext(applyAttributes(new ManagementContext(), contextElement));
                    }
                }
                default -> logger.warn("Unsupported element broker/{} in ActiveMQ configuration is ignored", child.getNodeName());
            }
        }
        // Stores for the usage limits, as the XBean broker sets them up before start
        SystemUsage usage = broker.getSystemUsage();
        if (usage.getStoreUsage().getStore() == null) {
            usage.getStoreUsage().setStore(broker.getPersistenceAdapter());
        }
        if (usage.getTempUsage().getStore() == null) {
            usage.getTempUsage().setStore(broker.getTempDataStore());
        }
        if (usage.getJobSchedulerUsage().getStore() == null) {
            usage.getJobSchedulerUsage().setStore(broker.getJobSchedulerStore());
        }
        return broker;
    }

    private static BrokerPlugin[] createPlugins(Element pluginsElement) throws Exception {
        List<BrokerPlugin> plugins = new ArrayList<>();
        for (Element pluginElement : childElements(pluginsElement)) {
            switch (pluginElement.getNodeName()) {
                case "redeliveryPlugin" -> plugins.add(createRedeliveryPlugin(pluginElement));
                case "simpleAuthenticationPlugin" -> {
                    List<AuthenticationUser> users = new ArrayList<>();
                    for (Element userElement : grandchildElements(pluginElement, "users")) {
                        users.add(new AuthenticationUser(userElement.getAttribute("username"), userElement.getAttribute("password"),
                                userElement.getAttribute("groups")));
                    }
                    plugins.add(new SimpleAuthenticationPlugin(users));
                }
                case "authorizationPlugin" -> {
                    List<DestinationMapEntry> entries = new ArrayList<>();
                    for (Element mapElement : grandchildElements(pluginElement, "map")) {
                        for (Element entryElement : grandchildElements(mapElement, "authorizationEntries")) {
                            entries.add(applyAttributes(new AuthorizationEntry(), entryElement));
                        }
                    }
                    plugins.add(new AuthorizationPlugin(new DefaultAuthorizationMap(entries)));
                }
                default -> logger.warn("Unsupported plugin {} in ActiveMQ configuration is ignored", pluginElement.getNodeName());
            }
        }
        return plugins.toArray(new BrokerPlugin[0]);
    }

    private static RedeliveryPlugin createRedeliveryPlugin(Element pluginElement) throws Exception {
        RedeliveryPlugin plugin = applyAttributes(new RedeliveryPlugin(), pluginElement);
        for (Element mapElement : grandchildElements(pluginElement, "redeliveryPolicyMap")) {
            RedeliveryPolicyMap map = new RedeliveryPolicyMap();
            List<RedeliveryPolicy> entries = new ArrayList<>();
            for (Element policyElement : grandchildElements(mapElement, "redeliveryPolicyEntries")) {
                entries.add(applyAttributes(new RedeliveryPolicy(), policyElement));
            }
            map.setRedeliveryPolicyEntries(entries);
            for (Element policyElement : grandchildElements(mapElement, "defaultEntry")) {
                map.setDefaultEntry(applyAttributes(new RedeliveryPolicy(), policyElement));
            }
            plugin.setRedeliveryPolicyMap(map);
        }
        return plugin;
    }

    private static void configurePersistenceAdapter(BrokerService broker, Element persistenceElement) throws Exception {
        for (Element adapterElement : childElements(persistenceElement)) {
            if (!"kahaDB".equals(adapterElement.getNodeName())) {
                logger.warn("Unsupported persistence adapter {} in ActiveMQ configuration is ignored", adapterElement.getNodeName());
                continue;
            }
            KahaDBPersistenceAdapter kahaDB = new KahaDBPersistenceAdapter();
            for (Node attribute : attributes(adapterElement)) {
                String value = attribute.getNodeValue();
                switch (attribute.getNodeName()) {
                    case "directory" -> kahaDB.setDirectory(new File(value));
                    case "journalMaxFileLength" -> kahaDB.setJournalMaxFileLength(XBeanByteConverterUtil.convertToIntegerBytes(value));
                    default -> setOrWarn(kahaDB, attribute);
                }
            }
            broker.setPersistenceAdapter(kahaDB);
        }
    }

    private static SystemUsage createSystemUsage(Element systemUsageElement) {
        SystemUsage usage = new SystemUsage();
        for (Element usageElement : grandchildElements(systemUsageElement, "systemUsage")) {
            Usage<?> target = switch (usageElement.getNodeName()) {
                case "memoryUsage" -> usage.getMemoryUsage();
                case "storeUsage" -> usage.getStoreUsage();
                case "tempUsage" -> usage.getTempUsage();
                default -> null;
            };
            if (target == null) {
                logger.warn("Unsupported element systemUsage/{} in ActiveMQ configuration is ignored", usageElement.getNodeName());
                continue;
            }
            for (Element limitElement : childElements(usageElement)) {
                if (limitElement.hasAttribute(ATTRIBUTE_LIMIT)) {
                    target.setLimit(XBeanByteConverterUtil.convertToLongBytes(limitElement.getAttribute(ATTRIBUTE_LIMIT)));
                }
            }
        }
        return usage;
    }

    /**
     * Sets every attribute of the element as a bean property of the target, converting the value to the setter's type.
     */
    private static <T> T applyAttributes(T target, Element element) {
        for (Node attribute : attributes(element)) {
            setOrWarn(target, attribute);
        }
        return target;
    }

    private static void setOrWarn(Object target, Node attribute) {
        if (!IntrospectionSupport.setProperty(target, attribute.getNodeName(), attribute.getNodeValue())) {
            logger.warn("Unsupported attribute {} on {} in ActiveMQ configuration is ignored", attribute.getNodeName(),
                    target.getClass().getSimpleName());
        }
    }

    private static List<Node> attributes(Element element) {
        NamedNodeMap map = element.getAttributes();
        List<Node> ret = new ArrayList<>(map.getLength());
        for (int i = 0; i < map.getLength(); i++) {
            Node attribute = map.item(i);
            if (!attribute.getNodeName().startsWith("xmlns")) {
                ret.add(attribute);
            }
        }
        return ret;
    }

    private static List<Element> childElements(Element parent) {
        List<Element> ret = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                ret.add(element);
            }
        }
        return ret;
    }

    private static Optional<Element> childElement(Element parent, String name) {
        return childElements(parent).stream().filter(e -> name.equals(e.getNodeName())).findFirst();
    }

    /**
     * Returns the child elements of the named child, following the XBean nesting of list properties such as {@code <users><authenticationUser/>}.
     */
    private static List<Element> grandchildElements(Element parent, String childName) {
        return childElement(parent, childName).map(ActiveMQConfig::childElements).orElse(List.of());
    }

    private String getValue(String path, String defaultValue) {
        XPath xPath = XPathFactory.newInstance().newXPath();
        try {
            NodeList nodes = (NodeList) xPath.compile(path).evaluate(this.config, XPathConstants.NODESET);
            if (nodes != null && nodes.getLength() > 0) {
                return nodes.item(0).getNodeValue();
            }
            logger.error("Cannot find node {}", path);
            return defaultValue;
        } catch (XPathExpressionException e) {
            logger.error("Cannot compile connector uri expression '{}': {}", path, e.toString());
            return defaultValue;
        }
    }

    private NodeList getNodes(String path) {
        XPath xPath = XPathFactory.newInstance().newXPath();
        try {
            return (NodeList) xPath.compile(path).evaluate(this.config, XPathConstants.NODESET);
        } catch (XPathExpressionException e) {
            logger.error("Cannot compile connector uri expression '{}': {}", path, e.toString());
            return null;
        }
    }

}
