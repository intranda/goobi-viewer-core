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
package io.goobi.viewer.connector.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.connector.AbstractConnectorDatabaseIT;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.solr.access.AccessFilter;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import jakarta.servlet.http.HttpServletRequest;

class SolrSearchToolsIT extends AbstractConnectorDatabaseIT {

    /**
     * @see SolrSearchTools#getAllSuffixes(HttpServletRequest)
     * @verifies apply list and metadata download conditions
     */
    @Test
    void getAllSuffixes_shouldApplyListAndMetadataDownloadConditions() throws Exception {
        AccessScenarios.applyConfiguration(AccessScenario.USER_LICENSED);
        HttpServletRequest request = AccessScenarios.request(AccessScenario.USER_LICENSED);
        String listCondition = AccessFilter.condition(request, IPrivilegeHolder.PRIV_LIST);
        String metadataDownloadCondition = AccessFilter.condition(request, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA);
        assertFalse(listCondition.isEmpty());
        assertNotEquals(listCondition, metadataDownloadCondition);

        String suffix = SolrSearchTools.getAllSuffixes(request);
        assertTrue(suffix.contains(listCondition), suffix);
        assertTrue(suffix.contains(metadataDownloadCondition), suffix);
    }

    /**
     * @see SolrSearchTools#getAccessSuffix(String)
     * @verifies remove scope suffixes
     */
    @Test
    void getAccessSuffix_shouldRemoveScopeSuffixes() {
        String originalStaticQuerySuffix = DataManager.getInstance().getConfiguration().getStaticQuerySuffix();
        DataManager.getInstance().getConfiguration().overrideValue("search.staticQuerySuffix", "+DOCTYPE:DOCSTRCT");
        try {
            String scope = SearchHelper.getScopeSuffixes(false, true, true);
            assertTrue(scope.contains("+DOCTYPE:DOCSTRCT"), scope);
            assertEquals(" +(ACCESSCONDITION:\"OPENACCESS\")", SolrSearchTools.getAccessSuffix(scope + " +(ACCESSCONDITION:\"OPENACCESS\")"));
        } finally {
            DataManager.getInstance().getConfiguration().overrideValue("search.staticQuerySuffix", originalStaticQuerySuffix);
        }
    }

    /**
     * @see SolrSearchTools#getAccessSuffix(String)
     * @verifies return suffix without scope suffixes unchanged
     */
    @Test
    void getAccessSuffix_shouldReturnSuffixWithoutScopeSuffixesUnchanged() {
        assertEquals(" -ORDER:1", SolrSearchTools.getAccessSuffix(" -ORDER:1"));
        assertEquals("", SolrSearchTools.getAccessSuffix(null));
    }

    /**
     * @see SolrSearchTools#buildQueryString(String,String,String,String,boolean,String)
     * @verifies match the value of an all values set literally
     */
    @Test
    void buildQueryString_shouldMatchTheValueOfAnAllValuesSetLiterally() {
        String query = SolrSearchTools.buildQueryString(null, null, "MD_WISSENSGEBIET:a OR PI:*", "oai_dc", false, null);
        assertTrue(query.endsWith(" +MD_WISSENSGEBIET:a\\ OR\\ PI\\:\\*"), query);
    }
}
