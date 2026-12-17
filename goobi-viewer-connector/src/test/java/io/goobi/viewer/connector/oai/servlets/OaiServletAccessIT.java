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

import java.util.Set;

import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.connector.AbstractConnectorDatabaseIT;
import io.goobi.viewer.connector.oai.OaiServletInvoker;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.AccessFilter;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Verifies that OAI-PMH delivers only records the request may list and whose metadata it may download.
 */
class OaiServletAccessIT extends AbstractConnectorDatabaseIT {

    private static final Namespace OAI_NS = Namespace.getNamespace("http://www.openarchives.org/OAI/2.0/");

    /** The repository identifier of the test configuration, which the interface puts in front of every record identifier. */
    private static final String IDENTIFIER_PREFIX = "repo";

    /** Record whose license type permits everyone to download its metadata, but not to list it. */
    private static final String METADATA_ONLY_RECORD = "mediatest_restricted";

    @BeforeAll
    static void assertRecordsPresent() throws IndexUnreachableException, PresentationException {
        IndexTestRecords.assertAllPresent(Set.of(IndexTestRecords.OPEN, IndexTestRecords.ISSUE_1901_03_02, METADATA_ONLY_RECORD));
    }

    /**
     * Creates a request of the licensed user whose session already holds the cached access condition for listing.
     */
    private static HttpServletRequest requestWithCachedListFilter() throws Exception {
        AccessScenarios.applyConfiguration(AccessScenario.USER_LICENSED);
        HttpServletRequest request = AccessScenarios.request(AccessScenario.USER_LICENSED);
        AccessFilter.condition(request, IPrivilegeHolder.PRIV_LIST);
        return request;
    }

    private static Document getRecord(HttpServletRequest request, String pi) throws Exception {
        return OaiServletInvoker.call(request, OaiServletInvoker.params("verb", "GetRecord", "metadataPrefix", "oai_dc", "identifier", pi));
    }

    private static void assertDelivered(Document response, String pi) {
        Element getRecord = response.getRootElement().getChild("GetRecord", OAI_NS);
        assertNotNull(getRecord, () -> "No record delivered: " + response.getRootElement().getChildren("error", OAI_NS));
        assertEquals(IDENTIFIER_PREFIX + pi,
                getRecord.getChild("record", OAI_NS).getChild("header", OAI_NS).getChildText("identifier", OAI_NS));
    }

    private static void assertIdDoesNotExist(Document response) {
        assertNull(response.getRootElement().getChild("GetRecord", OAI_NS), "Record delivered although metadata download is not permitted");
        Element error = response.getRootElement().getChild("error", OAI_NS);
        assertNotNull(error);
        assertEquals("idDoesNotExist", error.getAttributeValue("code"));
    }

    /**
     * @see OaiServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies apply metadata download condition independently of other cached conditions
     */
    @Test
    void doGet_shouldApplyMetadataDownloadConditionIndependentlyOfOtherCachedConditions() throws Exception {
        AccessScenarios.applyConfiguration(AccessScenario.USER_LICENSED);
        assertIdDoesNotExist(getRecord(AccessScenarios.request(AccessScenario.USER_LICENSED), IndexTestRecords.ISSUE_1901_03_02));
        assertDelivered(getRecord(requestWithCachedListFilter(), IndexTestRecords.OPEN), IndexTestRecords.OPEN);

        assertIdDoesNotExist(getRecord(requestWithCachedListFilter(), IndexTestRecords.ISSUE_1901_03_02));
    }

    /**
     * @see OaiServlet#doGet(HttpServletRequest, HttpServletResponse)
     * @verifies withhold record without list privilege even if metadata download is permitted
     */
    @Test
    void doGet_shouldWithholdRecordWithoutListPrivilegeEvenIfMetadataDownloadIsPermitted() throws Exception {
        AccessScenarios.applyConfiguration(AccessScenario.USER_LICENSED);
        HttpServletRequest request = AccessScenarios.request(AccessScenario.USER_LICENSED);
        String query = "+" + SolrConstants.PI + ":" + METADATA_ONLY_RECORD;
        assertEquals(1, DataManager.getInstance()
                .getSearchIndex()
                .getHitCount(query + AccessFilter.condition(request, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA)));
        assertEquals(0, DataManager.getInstance().getSearchIndex().getHitCount(query + AccessFilter.condition(request, IPrivilegeHolder.PRIV_LIST)));

        assertIdDoesNotExist(getRecord(request, METADATA_ONLY_RECORD));
    }
}
