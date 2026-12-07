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

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeSet;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.persistence.config.PersistenceUnitProperties;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.jdom2.Namespace;

import io.goobi.viewer.controller.XmlTools;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.PersistenceException;

/**
 * Detects whether the database schema has already been extended for the current entity classes.
 *
 * <p>With {@code create-or-extend-tables}, EclipseLink tries to add every foreign key constraint again on each start and ignores the
 * error for the existing ones. Depending on the database server, this costs several seconds per start. The fingerprint covers the
 * persistence unit definition and the bytecode of all its listed classes; it is stored in the database after a successful schema
 * extension, so the extension only runs again when the entity classes or the persistence unit have changed or the database is a
 * different one. Starting with {@code -Declipselink.ddl-generation=create-or-extend-tables} forces the extension.
 */
final class SchemaFingerprint {

    private static final Logger logger = LogManager.getLogger(SchemaFingerprint.class);

    static final String TABLE_NAME = "schema_fingerprint";

    private static final String PERSISTENCE_XML = "META-INF/persistence.xml";

    private SchemaFingerprint() {
    }

    /**
     * Computes the fingerprint of the given persistence unit.
     *
     * @param classLoader class loader that provides the (merged) persistence.xml and the entity classes
     * @param persistenceUnitName name of the persistence unit
     * @return hex encoded fingerprint; null if the persistence unit does not use {@code create-or-extend-tables} or cannot be read
     * @should return same fingerprint for unchanged persistence unit
     * @should return null for unknown persistence unit
     */
    static String compute(ClassLoader classLoader, String persistenceUnitName) {
        try {
            Enumeration<URL> urls = classLoader.getResources(PERSISTENCE_XML);
            if (!urls.hasMoreElements()) {
                return null;
            }
            Element root = XmlTools.readXmlFile(urls.nextElement()).getRootElement();
            Namespace ns = root.getNamespace();
            for (Element elePU : root.getChildren("persistence-unit", ns)) {
                if (persistenceUnitName.equals(elePU.getAttributeValue("name"))) {
                    return compute(classLoader, elePU);
                }
            }
        } catch (IOException | JDOMException e) {
            logger.warn("Unable to compute the database schema fingerprint: {}", e.toString());
        }
        return null;
    }

    /**
     * Computes the fingerprint of the given persistence unit element.
     *
     * @param classLoader class loader that provides the entity classes
     * @param elePU persistence-unit element
     * @return hex encoded fingerprint; null if the persistence unit does not use {@code create-or-extend-tables}
     * @throws IOException if a class file cannot be read
     * @should return null if persistence unit does not extend tables
     * @should change when a listed class is added
     */
    static String compute(ClassLoader classLoader, Element elePU) throws IOException {
        Namespace ns = elePU.getNamespace();
        Element eleProperties = elePU.getChild("properties", ns);
        String ddlGeneration = null;
        if (eleProperties != null) {
            for (Element eleProperty : eleProperties.getChildren("property", ns)) {
                if (PersistenceUnitProperties.DDL_GENERATION.equals(eleProperty.getAttributeValue("name"))) {
                    ddlGeneration = eleProperty.getAttributeValue("value");
                }
            }
        }
        if (!PersistenceUnitProperties.CREATE_OR_EXTEND.equals(ddlGeneration)) {
            return null;
        }

        MessageDigest digest = sha256();
        digest.update(XmlTools.getStringFromElement(elePU, StandardCharsets.UTF_8.name()).getBytes(StandardCharsets.UTF_8));
        Set<String> classNames = new TreeSet<>();
        for (Element eleClass : elePU.getChildren("class", ns)) {
            classNames.add(eleClass.getTextTrim());
        }
        for (String className : classNames) {
            digest.update(className.getBytes(StandardCharsets.UTF_8));
            try (InputStream in = classLoader.getResourceAsStream(className.replace('.', '/') + ".class")) {
                if (in != null) {
                    digest.update(in.readAllBytes());
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Reads the stored fingerprint.
     *
     * @param factory entity manager factory of the database
     * @return stored fingerprint; null if none is stored or the database cannot be queried
     * @should return null if no fingerprint is stored
     */
    static String read(EntityManagerFactory factory) {
        EntityManager em = null;
        try {
            em = factory.createEntityManager();
            Object result = em.createNativeQuery("SELECT fingerprint FROM " + TABLE_NAME + " WHERE id = 1").getSingleResult();
            return result != null ? result.toString() : null;
        } catch (PersistenceException | IllegalStateException e) {
            // The table does not exist before the first successful schema extension
            logger.debug("No database schema fingerprint found: {}", e.toString());
            return null;
        } finally {
            if (em != null && em.isOpen()) {
                em.close();
            }
        }
    }

    /**
     * Stores the given fingerprint, replacing a previously stored one.
     *
     * @param factory entity manager factory of the database
     * @param fingerprint fingerprint to store
     * @should store fingerprint so that read returns it
     */
    static void store(EntityManagerFactory factory, String fingerprint) {
        EntityManager em = factory.createEntityManager();
        EntityTransaction et = em.getTransaction();
        try {
            et.begin();
            em.createNativeQuery("CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " (id INT NOT NULL PRIMARY KEY, fingerprint VARCHAR(64) NOT NULL)")
                    .executeUpdate();
            em.createNativeQuery("DELETE FROM " + TABLE_NAME).executeUpdate();
            em.createNativeQuery("INSERT INTO " + TABLE_NAME + " (id, fingerprint) VALUES (1, ?1)").setParameter(1, fingerprint).executeUpdate();
            et.commit();
        } catch (PersistenceException e) {
            logger.warn("Unable to store the database schema fingerprint, the schema will be extended again on the next start: {}",
                    e.toString());
            if (et.isActive()) {
                et.rollback();
            }
        } finally {
            em.close();
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            // Every Java platform is required to support SHA-256
            throw new IllegalStateException(e);
        }
    }
}
