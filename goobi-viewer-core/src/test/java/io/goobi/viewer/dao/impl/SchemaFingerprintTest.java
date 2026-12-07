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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.eclipse.persistence.config.PersistenceUnitProperties;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

class SchemaFingerprintTest {

    private static final Namespace NS = Namespace.getNamespace("https://jakarta.ee/xml/ns/persistence");

    @AfterEach
    void dropFingerprintTable() {
        EntityManager em = TestEntityManagerFactoryHolder.get().createEntityManager();
        try {
            em.getTransaction().begin();
            em.createNativeQuery("DROP TABLE IF EXISTS " + SchemaFingerprint.TABLE_NAME).executeUpdate();
            em.getTransaction().commit();
        } finally {
            em.close();
        }
    }

    /**
     * @see SchemaFingerprint#compute(ClassLoader, String)
     * @verifies return same fingerprint for unchanged persistence unit
     */
    @Test
    void compute_shouldReturnSameFingerprintForUnchangedPersistenceUnit() {
        ClassLoader cl = getClass().getClassLoader();
        String fingerprint = SchemaFingerprint.compute(cl, "intranda_viewer_test");
        assertNotNull(fingerprint);
        assertEquals(64, fingerprint.length());
        assertEquals(fingerprint, SchemaFingerprint.compute(cl, "intranda_viewer_test"));
    }

    /**
     * @see SchemaFingerprint#compute(ClassLoader, Element)
     * @verifies return null if persistence unit does not extend tables
     */
    @Test
    void compute_shouldReturnNullIfPersistenceUnitDoesNotExtendTables() throws Exception {
        assertNull(SchemaFingerprint.compute(getClass().getClassLoader(), persistenceUnit(PersistenceUnitProperties.NONE)));
    }

    /**
     * @see SchemaFingerprint#compute(ClassLoader, String)
     * @verifies return null for unknown persistence unit
     */
    @Test
    void compute_shouldReturnNullForUnknownPersistenceUnit() {
        assertNull(SchemaFingerprint.compute(getClass().getClassLoader(), "no_such_unit"));
    }

    /**
     * @see SchemaFingerprint#compute(ClassLoader, Element)
     * @verifies change when a listed class is added
     */
    @Test
    void compute_shouldChangeWhenAListedClassIsAdded() throws Exception {
        ClassLoader cl = getClass().getClassLoader();
        Element elePU = persistenceUnit(PersistenceUnitProperties.CREATE_OR_EXTEND);
        String before = SchemaFingerprint.compute(cl, elePU);
        assertNotNull(before);
        elePU.addContent(new Element("class", NS).setText("io.goobi.viewer.model.security.user.UserGroup"));
        assertNotEquals(before, SchemaFingerprint.compute(cl, elePU));
    }

    /**
     * @see SchemaFingerprint#read(EntityManagerFactory)
     * @verifies return null if no fingerprint is stored
     */
    @Test
    void read_shouldReturnNullIfNoFingerprintIsStored() {
        assertNull(SchemaFingerprint.read(TestEntityManagerFactoryHolder.get()));
    }

    /**
     * @see SchemaFingerprint#store(EntityManagerFactory, String)
     * @verifies store fingerprint so that read returns it
     */
    @Test
    void store_shouldStoreFingerprintSoThatReadReturnsIt() {
        EntityManagerFactory factory = TestEntityManagerFactoryHolder.get();
        SchemaFingerprint.store(factory, "first");
        SchemaFingerprint.store(factory, "second");
        assertEquals("second", SchemaFingerprint.read(factory));
    }

    private static Element persistenceUnit(String ddlGeneration) {
        Element elePU = new Element("persistence-unit", NS).setAttribute("name", "fixture");
        elePU.addContent(new Element("class", NS).setText("io.goobi.viewer.model.security.user.User"));
        Element eleProperties = new Element("properties", NS);
        eleProperties.addContent(new Element("property", NS).setAttribute("name", PersistenceUnitProperties.DDL_GENERATION)
                .setAttribute("value", ddlGeneration));
        elePU.addContent(eleProperties);
        return elePU;
    }
}
