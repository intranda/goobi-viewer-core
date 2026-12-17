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
package io.goobi.viewer.connector.oai.servlets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashSet;
import java.util.Set;

import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.connector.AbstractConnectorDatabaseIT;
import io.goobi.viewer.connector.oai.OaiServletInvoker;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Characterizes which records the OAI-PMH interface delivers to the different kinds of clients.
 */
@Tag("characterization")
class OaiServletCharacterizationIT extends AbstractConnectorDatabaseIT {

    private static final Namespace OAI_NS = Namespace.getNamespace("http://www.openarchives.org/OAI/2.0/");

    /** The repository identifier of the test configuration, which the interface puts in front of every record identifier. */
    private static final String IDENTIFIER_PREFIX = "repo";

    private static final String RESTRICTED_RECORD = "mediatest_restricted";

    @BeforeAll
    static void assertRecordsPresent() throws IndexUnreachableException, PresentationException {
        IndexTestRecords.assertAllPresent(Set.of(IndexTestRecords.OPEN, IndexTestRecords.IP_ONLY, IndexTestRecords.ISSUE_1901_03_02,
                IndexTestRecords.ISSUE_1902_01_02, RESTRICTED_RECORD));
    }

    private static Document call(AccessScenario scenario, String... parameters) throws Exception {
        AccessScenarios.applyConfiguration(scenario);
        HttpServletRequest request = AccessScenarios.request(scenario);
        return OaiServletInvoker.call(request, OaiServletInvoker.params(parameters));
    }

    private static long countListable(AccessScenario scenario, String pi) throws Exception {
        AccessScenarios.applyConfiguration(scenario);
        HttpServletRequest request = AccessScenarios.request(scenario);
        String suffix = SearchHelper.getAllSuffixes(request, true, true, IPrivilegeHolder.PRIV_LIST);
        return DataManager.getInstance().getSearchIndex().getHitCount("+PI:" + pi + suffix);
    }

    private static Document getRecord(AccessScenario scenario, String pi) throws Exception {
        return call(scenario, "verb", "GetRecord", "metadataPrefix", "oai_dc", "identifier", pi);
    }

    private static void assertDelivered(Document response, String pi) {
        Element getRecord = response.getRootElement().getChild("GetRecord", OAI_NS);
        assertNotNull(getRecord, () -> "No record delivered: " + response.getRootElement().getChildren("error", OAI_NS));
        Element record = getRecord.getChild("record", OAI_NS);
        assertNotNull(record);
        assertEquals(IDENTIFIER_PREFIX + pi, record.getChild("header", OAI_NS).getChildText("identifier", OAI_NS));
    }

    private static void assertIdDoesNotExist(Document response) {
        assertNull(response.getRootElement().getChild("GetRecord", OAI_NS));
        Element error = response.getRootElement().getChild("error", OAI_NS);
        assertNotNull(error);
        assertEquals("idDoesNotExist", error.getAttributeValue("code"));
    }

    /**
     * @see OaiServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return open record for GetRecord
     */
    @Test
    void doGet_shouldReturnOpenRecordForGetRecord() throws Exception {
        assertDelivered(getRecord(AccessScenario.ANONYMOUS_EXTERNAL, IndexTestRecords.OPEN), IndexTestRecords.OPEN);
    }

    /**
     * @see OaiServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies return idDoesNotExist for inaccessible record anonymously
     */
    @Test
    void doGet_shouldReturnIdDoesNotExistForInaccessibleRecordAnonymously() throws Exception {
        assertDelivered(getRecord(AccessScenario.ANONYMOUS_EXTERNAL, IndexTestRecords.OPEN), IndexTestRecords.OPEN);
        assertIdDoesNotExist(getRecord(AccessScenario.ANONYMOUS_EXTERNAL, IndexTestRecords.ISSUE_1902_01_02));
    }

    /**
     * @see OaiServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies list accessible identifiers of set
     */
    @Test
    void doGet_shouldListAccessibleIdentifiersOfSet() throws Exception {
        Element list = call(AccessScenario.ANONYMOUS_EXTERNAL, "verb", "ListIdentifiers", "metadataPrefix", "oai_dc", "set",
                IndexTestRecords.COLLECTION).getRootElement().getChild("ListIdentifiers", OAI_NS);
        assertNotNull(list);
        Set<String> identifiers = new HashSet<>();
        for (Element header : list.getChildren("header", OAI_NS)) {
            identifiers.add(header.getChildText("identifier", OAI_NS).substring(IDENTIFIER_PREFIX.length()));
        }
        assertEquals(IndexTestRecords.expectedWorks(AccessScenario.ANONYMOUS_EXTERNAL), identifiers);
    }

    /**
     * @see OaiServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies apply metadata download privilege for licensed user
     */
    @Test
    void doGet_shouldApplyMetadataDownloadPrivilegeForLicensedUser() throws Exception {
        assertDelivered(getRecord(AccessScenario.USER_LICENSED, IndexTestRecords.OPEN), IndexTestRecords.OPEN);
        assertEquals(1, countListable(AccessScenario.USER_LICENSED, IndexTestRecords.ISSUE_1901_03_02));
        assertIdDoesNotExist(getRecord(AccessScenario.USER_LICENSED, IndexTestRecords.ISSUE_1901_03_02));
    }

    /**
     * @see OaiServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies withhold record with metadata download but without list privilege for licensed user
     */
    @Test
    void doGet_shouldWithholdRecordWithMetadataDownloadButWithoutListPrivilegeForLicensedUser() throws Exception {
        assertEquals(0, countListable(AccessScenario.USER_LICENSED, RESTRICTED_RECORD));
        assertIdDoesNotExist(getRecord(AccessScenario.USER_LICENSED, RESTRICTED_RECORD));
    }

    /**
     * @see OaiServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies withhold ip only record without metadata download privilege for ip range
     */
    @Test
    void doGet_shouldWithholdIpOnlyRecordWithoutMetadataDownloadPrivilegeForIpRange() throws Exception {
        assertDelivered(getRecord(AccessScenario.IP_RANGE, IndexTestRecords.OPEN), IndexTestRecords.OPEN);
        assertEquals(1, countListable(AccessScenario.IP_RANGE, IndexTestRecords.IP_ONLY));
        assertEquals(0, countListable(AccessScenario.ANONYMOUS_EXTERNAL, IndexTestRecords.IP_ONLY));
        assertIdDoesNotExist(getRecord(AccessScenario.IP_RANGE, IndexTestRecords.IP_ONLY));
    }
}
