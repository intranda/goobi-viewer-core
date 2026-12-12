/**
 * This file is part of the Goobi viewer Connector - OAI-PMH and SRU interfaces for digital objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.connector.utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.connector.AbstractSolrEnabledTest;
import io.goobi.viewer.connector.DataManager;
import io.goobi.viewer.connector.oai.enums.Metadata;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.solr.SolrConstants;

class SolrSearchIndexIT extends AbstractSolrEnabledTest {

    /**
     * @see SolrSearchIndex#checkReloadNeeded()
     * @verifies create new client if solr url changed
     */
    @Test
    void checkReloadNeeded_shouldCreateNewClientIfSolrUrlChanged() {
        SolrSearchIndex index = DataManager.getInstance().getSearchIndex();
        index.setTestMode(false);
        SolrClient oldClient = index.getClient();
        Assertions.assertEquals(oldClient, index.getClient());
        DataManager.getInstance().getConfiguration().overrideValue("solr.solrUrl", "http://localhost:8080/solr");
        index.checkReloadNeeded();
        Assertions.assertNotEquals(oldClient, index.getClient());
    }

    /**
     * @see SolrSearchIndex#checkReloadNeeded()
     * @verifies ping server if last ping too old
     */
    @Test
    void checkReloadNeeded_shouldPingServerIfLastPingTooOld() {
        SolrSearchIndex index = DataManager.getInstance().getSearchIndex();
        index.setTestMode(false);
        Assertions.assertEquals(0, index.getLastPing());
        index.checkReloadNeeded();
        Assertions.assertNotEquals(0, index.getLastPing());
    }

    /**
     * @see SolrSearchIndex#getSets(String,String)
     * @verifies return all values
     */
    @Test
    void getSets_shouldReturnAllValues() throws Exception {
        // Update expected result if test index changes
        Assertions.assertEquals(46, DataManager.getInstance()
                .getSearchIndex()
                .getSets(SolrConstants.DC, "")
                .size());
    }

    /**
     * @see SolrSearchIndex#getSets(String,String)
     * @verifies only return values of records matching filter query suffix
     */
    @Test
    void getSets_shouldOnlyReturnValuesOfRecordsMatchingFilterQuerySuffix() throws Exception {
        SolrSearchIndex searchIndex = DataManager.getInstance().getSearchIndex();
        SolrDocument doc = searchIndex.getFirstDoc(SolrConstants.PI + ":PPN517154005", Collections.singletonList(SolrConstants.DC));
        Assertions.assertNotNull(doc);
        List<String> expected = new ArrayList<>();
        for (Object value : doc.getFieldValues(SolrConstants.DC)) {
            expected.add((String) value);
        }
        Collections.sort(expected);

        Assertions.assertEquals(expected, searchIndex.getSets(SolrConstants.DC, " +" + SolrConstants.PI + ":PPN517154005"));
    }

    /**
     * @see SolrSearchIndex#getFirstDoc(String,List)
     * @verifies return correct doc
     */
    @Test
    void getFirstDoc_shouldReturnCorrectDoc() throws Exception {
        SolrDocument doc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc(SolrConstants.PI + ":PPN517154005", Collections.singletonList(SolrConstants.PI));
        Assertions.assertNotNull(doc);
        Assertions.assertEquals("PPN517154005", doc.getFieldValue(SolrConstants.PI));
    }

    /**
     * @see SolrSearchIndex#search(String,int,int,List,List,Map)
     * @verifies return correct number of rows
     */
    @Test
    void search_shouldReturnCorrectNumberOfRows() throws Exception {
        QueryResponse qr = DataManager.getInstance()
                .getSearchIndex()
                .search(null, null, null, Metadata.OAI_DC.getMetadataPrefix(), 0, 55, false, null, "", null, null);
        Assertions.assertEquals(55, qr.getResults()
                .size());
    }

    /**
     * @see SolrSearchIndex#search(String,List,int,int,List,List,Map)
     * @verifies apply filter queries
     */
    @Test
    void search_shouldApplyFilterQueries() throws Exception {
        SolrSearchIndex searchIndex = DataManager.getInstance().getSearchIndex();
        String query = SolrConstants.PI + ":PPN517154005";
        Assertions.assertEquals(1, searchIndex.search(query, null, 0, 10, null, null, null).getResults().size());
        Assertions.assertEquals(0,
                searchIndex.search(query, List.of(" ", "-" + SolrConstants.PI + ":PPN517154005"), 0, 10, null, null, null).getResults().size());
        // A filter query cannot be removed by local parameters in the main query
        Assertions.assertEquals(0, searchIndex.search("{!lucene v='" + query + "'} AND foo", List.of("-" + query), 0, 10, null, null, null)
                .getResults()
                .size());
    }

    /**
     * @see SolrSearchIndex#search(String,int,int,List,List,Map)
     * @verifies sort results correctly
     */
    @Test
    void search_shouldSortResultsCorrectly() throws Exception {
        QueryResponse qr = DataManager.getInstance()
                .getSearchIndex()
                .search(null, null, null, Metadata.OAI_DC.getMetadataPrefix(), 0, 10, false, null, "", null, null);
        Assertions.assertTrue(qr.getResults().size() > 1);
        long previous = 0;
        for (SolrDocument doc : qr.getResults()) {
            Long dateCreated = (long) doc.getFieldValue(SolrConstants.DATECREATED);
            Assertions.assertNotNull(dateCreated);
            Assertions.assertTrue(dateCreated >= previous);
            previous = dateCreated;
        }
    }

    /**
     * @see SolrSearchIndex#getFulltextFileNames(String,String)
     * @verifies return file names correctly
     */
    @Test
    void getFulltextFileNames_shouldReturnFileNamesCorrectly() throws Exception {
        Map<Integer, String> result = DataManager.getInstance()
                .getSearchIndex()
                .getFulltextFileNames("lit30844", "");
        Assertions.assertEquals(4, result.size());
        Assertions.assertEquals("alto/lit30844/p0085.xml", result.get(1));
    }

    /**
     * @see SolrSearchIndex#getFulltextFileNames(String,String)
     * @verifies only return file names of pages matching filter query suffix
     */
    @Test
    void getFulltextFileNames_shouldOnlyReturnFileNamesOfPagesMatchingFilterQuerySuffix() throws Exception {
        Map<Integer, String> result = DataManager.getInstance()
                .getSearchIndex()
                .getFulltextFileNames("lit30844", " -" + SolrConstants.ORDER + ":1");
        Assertions.assertEquals(3, result.size());
        Assertions.assertFalse(result.containsKey(1));
    }

    /**
     * @see SolrSearchIndex#getFulltextFileNames(String,String)
     * @verifies apply only access part of filter query suffix to pages
     */
    @Test
    void getFulltextFileNames_shouldApplyOnlyAccessPartOfFilterQuerySuffixToPages() throws Exception {
        // Core and connector both name their configuration classes Configuration and DataManager
        io.goobi.viewer.controller.Configuration coreConfig = io.goobi.viewer.controller.DataManager.getInstance().getConfiguration();
        String originalStaticQuerySuffix = coreConfig.getStaticQuerySuffix();
        // Matches every record-level document, but no page document
        coreConfig.overrideValue("search.staticQuerySuffix", "+DOCTYPE:DOCSTRCT");
        try {
            Map<Integer, String> result = DataManager.getInstance()
                    .getSearchIndex()
                    .getFulltextFileNames("lit30844", SearchHelper.getScopeSuffixes(false, true, true));
            Assertions.assertEquals(4, result.size());
        } finally {
            coreConfig.overrideValue("search.staticQuerySuffix", originalStaticQuerySuffix);
        }
    }

    /**
     * @see SolrSearchIndex#getListRecord(String,List,String)
     * @verifies match the identifier literally
     */
    @Test
    void getListRecord_shouldMatchTheIdentifierLiterally() throws Exception {
        String openAccess = " +(" + SolrConstants.ACCESSCONDITION + ":\"" + SolrConstants.OPEN_ACCESS_VALUE + "\")";
        String probe = "x\" (+_query_:\"{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:%s\" +PI:idxtest_offen_gesperrte_kinder) \"y";
        SolrSearchIndex index = DataManager.getInstance().getSearchIndex();
        Assertions.assertNull(index.getListRecord(probe.formatted("Siegel"), null, openAccess));
        Assertions.assertNull(index.getListRecord(probe.formatted("Quatschwortxyz"), null, openAccess));
        Assertions.assertNotNull(index.getListRecord("idxtest_offen_gesperrte_kinder", null, openAccess));
        Assertions.assertNull(index.getListRecord("a\\\" OR PI:*", null, openAccess));
    }

    /**
     * @see SolrSearchIndex#querySolr(SolrQuery,int)
     * @verifies send queries with macro expansion switched off
     */
    @Test
    void querySolr_shouldSendQueriesWithMacroExpansionSwitchedOff() throws Exception {
        SolrQuery query = new SolrQuery("{${x}!join from=PI_TOPSTRUCT to=PI_TOPSTRUCT}${x }MD_TITLE:Siegel").setRows(0);
        query.set("debug", "query");
        query.set("expandMacros", true);
        try {
            QueryResponse response = DataManager.getInstance().getSearchIndex().querySolr(query, 1);
            Assertions.assertFalse(String.valueOf(response.getDebugMap().get("parsedquery")).contains("JoinQuery"));
        } catch (SolrException e) {
            // The index refuses the literal braces as query syntax, which is an equally harmless outcome
        }
        Assertions.assertEquals("false", query.get("expandMacros"));
    }
}
