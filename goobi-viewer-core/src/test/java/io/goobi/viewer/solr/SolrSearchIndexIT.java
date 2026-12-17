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
package io.goobi.viewer.solr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrRequest.METHOD;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.impl.BaseHttpSolrClient.RemoteSolrException;
import org.apache.solr.client.solrj.response.FieldStatsInfo;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.params.SolrParams;
import org.apache.solr.common.util.NamedList;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.viewer.StringPair;

class SolrSearchIndexIT extends AbstractSolrEnabledTest {

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(SolrSearchIndexIT.class);

    /**
     * @see SolrSearchIndex#isSolrIndexOnline()
     * @verifies return true if solr online
     */
    @Test
    void isSolrIndexOnline_shouldReturnTrueIfSolrOnline() {
        assertTrue(DataManager.getInstance().getSearchIndex().isSolrIndexOnline());
    }

    /**
     * @see SolrSearchIndex#isSolrIndexOnline()
     * @verifies return false if solr offline
     */
    @Test
    void isSolrIndexOnline_shouldReturnFalseIfSolrOffline() {
        String solrUrl = DataManager.getInstance().getConfiguration().getSolrUrl();
        DataManager.getInstance().getConfiguration().overrideValue("urls.solr", "https://locahost:1234/solr");
        assertEquals("https://locahost:1234/solr", DataManager.getInstance().getConfiguration().getSolrUrl());
        try {
            // Own index with a plain client: the shared test index is wrapped in a ReadOnlySolrClient, which checkReloadNeeded() does not replace
            SolrSearchIndex index = new SolrSearchIndex(SolrSearchIndex.getNewSolrClient(solrUrl));
            index.checkReloadNeeded();
            assertFalse(index.isSolrIndexOnline());
        } finally {
            DataManager.getInstance().getConfiguration().overrideValue("urls.solr", solrUrl);
        }
    }

    /**
     * @see SolrSearchIndex#checkSolrQueryResponse()
     * @verifies return true if index online
     */
    @Test
    void checkSolrQueryResponse_shouldReturnTrueIfIndexOnline() {
        assertTrue(DataManager.getInstance().getSearchIndex().checkSolrQueryResponse());
    }

    /**
     * @see SolrSearchIndex#search(String,int,int,List,boolean,List,String,List)
     * @verifies return correct results
     */
    @Test
    void search_shouldReturnCorrectResults() throws Exception {
        QueryResponse response = DataManager.getInstance()
                .getSearchIndex()
                .search(SolrConstants.PI + ":PPN517154005 " + SolrConstants.PI + ":34115495_1940", 0, Integer.MAX_VALUE, null, null, null);
        Assertions.assertEquals(2, response.getResults().size());
    }

    /**
     * @see SolrSearchIndex#search(String,int,int,List,boolean,List,String,List)
     * @verifies return correct number of rows
     */
    @Test
    void search_shouldReturnCorrectNumberOfRows() throws Exception {
        QueryResponse response = DataManager.getInstance().getSearchIndex().search(SolrConstants.PI + ":*", 10, 10, null, null, null);
        Assertions.assertEquals(10, response.getResults().size());
    }

    /**
     * @verifies return results in descending DATECREATED order when sort field specified
     */
    @Test
    void search_shouldReturnResultsInDescendingDATECREATEDOrderWhenSortFieldSpecified() throws Exception {
        QueryResponse response = DataManager.getInstance()
                .getSearchIndex()
                .search(SolrConstants.PI + ":*", 0, 10, Collections.singletonList(new StringPair(SolrConstants.DATECREATED, "desc")), null, null);
        Assertions.assertEquals(10, response.getResults().size());
        long previous = -1;
        for (SolrDocument doc : response.getResults()) {
            Long datecreated = (Long) doc.getFieldValue(SolrConstants.DATECREATED);
            Assertions.assertNotNull(datecreated);
            if (previous != -1) {
                Assertions.assertTrue(previous >= datecreated);
            }
            previous = datecreated;
        }
    }

    /**
     * @verifies include non null facet field with values when facet field list provided
     */
    @Test
    void search_shouldIncludeNonNullFacetFieldWithValuesWhenFacetFieldListProvided() throws Exception {
        QueryResponse response = DataManager.getInstance()
                .getSearchIndex()
                .search(SolrConstants.PI + ":*", 0, 10, null, Collections.singletonList(SolrConstants.DC), null);
        Assertions.assertEquals(10, response.getResults().size());
        Assertions.assertNotNull(response.getFacetField(SolrConstants.DC));
        Assertions.assertNotNull(response.getFacetField(SolrConstants.DC).getValues());
    }

    /**
     * @verifies return only the requested field in each document when field list specified
     */
    @Test
    void search_shouldReturnOnlyTheRequestedFieldInEachDocumentWhenFieldListSpecified() throws Exception {
        QueryResponse response = DataManager.getInstance()
                .getSearchIndex()
                .search(SolrConstants.PI + ":*", 0, 10, null, null, Collections.singletonList(SolrConstants.PI));
        Assertions.assertEquals(10, response.getResults().size());
        for (SolrDocument doc : response.getResults()) {
            Assertions.assertEquals(1, doc.getFieldNames().size());
            Assertions.assertTrue(doc.getFieldNames().contains(SolrConstants.PI));

        }
    }

    /**
     * @verifies return non-null facet fields for CALENDAR_YEAR and CALENDAR_MONTH
     */
    @Test
    void searchFacetsAndStatistics_shouldReturnNonNullFacetFieldsForCALENDAR_YEARAndCALENDAR_MONTH() throws Exception {
        String[] facetFields = { SolrConstants.CALENDAR_YEAR, SolrConstants.CALENDAR_MONTH };
        QueryResponse resp = DataManager.getInstance()
                .getSearchIndex()
                .searchFacetsAndStatistics(SolrConstants.CALENDAR_YEAR + ":*", null, Arrays.asList(facetFields), 0, false);
        Assertions.assertNotNull(resp.getFacetField(SolrConstants.CALENDAR_YEAR));
        Assertions.assertNotNull(resp.getFacetField(SolrConstants.CALENDAR_MONTH));
    }

    /**
     * @verifies generate field statistics for every facet field if requested
     */
    @Test
    void searchFacetsAndStatistics_shouldGenerateFieldStatisticsForEveryFacetFieldIfRequested() throws Exception {
        String[] facetFields = { SolrConstants.CALENDAR_YEAR };
        QueryResponse resp = DataManager.getInstance()
                .getSearchIndex()
                .searchFacetsAndStatistics(SolrConstants.CALENDAR_YEAR + ":*", null, Arrays.asList(facetFields), 0, true);
        Assertions.assertNotNull(resp.getFieldStatsInfo());
        FieldStatsInfo info = resp.getFieldStatsInfo().get(SolrConstants.CALENDAR_YEAR);
        Assertions.assertNotNull(info);
    }

    /**
     * @verifies not return any docs
     */
    @Test
    void searchFacetsAndStatistics_shouldNotReturnAnyDocs() throws Exception {
        QueryResponse resp = DataManager.getInstance()
                .getSearchIndex()
                .searchFacetsAndStatistics(SolrConstants.CALENDAR_YEAR + ":*", null, Collections.singletonList(SolrConstants.CALENDAR_YEAR), 0,
                        false);
        Assertions.assertTrue(resp.getResults().isEmpty());
    }

    /**
     * @see SolrSearchIndex#getImageOwnerIddoc(String,int)
     * @verifies retrieve correct IDDOC
     */
    @Test
    void getImageOwnerIddoc_shouldRetrieveCorrectIDDOC() throws Exception {
        Assertions.assertNotNull(DataManager.getInstance().getSearchIndex().getImageOwnerIddoc(PI_KLEIUNIV, 1));
    }

    /**
     * @verifies return correct doc
     */
    @Test
    void getFirstDoc_shouldReturnCorrectDoc() throws Exception {
        SolrDocument doc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc(new StringBuilder(SolrConstants.PI_TOPSTRUCT).append(":")
                        .append(PI_KLEIUNIV)
                        .append(" AND ")
                        .append(SolrConstants.DOCTYPE)
                        .append(":PAGE")
                        .toString(), Collections.singletonList(SolrConstants.ORDER));
        Assertions.assertNotNull(doc);
        Assertions.assertEquals(1, doc.getFieldValue(SolrConstants.ORDER));
    }

    /**
     * @verifies return correct doc
     */
    @Test
    void getDocumentByIddoc_shouldReturnCorrectDoc() throws Exception {
        SolrDocument doc = DataManager.getInstance().getSearchIndex().getDocumentByIddoc(String.valueOf(iddocKleiuniv));
        Assertions.assertNotNull(doc);
        Assertions.assertEquals(String.valueOf(iddocKleiuniv), doc.getFieldValue(SolrConstants.IDDOC));
    }

    /**
     * @see SolrSearchIndex#getIddocFromIdentifier(String)
     * @verifies retrieve correct IDDOC
     */
    @Test
    void getIddocFromIdentifier_shouldRetrieveCorrectIDDOC() throws Exception {
        Assertions.assertEquals(iddocKleiuniv, DataManager.getInstance().getSearchIndex().getIddocFromIdentifier(PI_KLEIUNIV));
    }

    /**
     * @see SolrSearchIndex#getIdentifierFromIddoc(long)
     * @verifies retrieve correct identifier
     */
    @Test
    void getIdentifierFromIddoc_shouldRetrieveCorrectIdentifier() throws Exception {
        Assertions.assertEquals(PI_KLEIUNIV, DataManager.getInstance().getSearchIndex().getIdentifierFromIddoc(iddocKleiuniv));
    }

    /**
     * @see SolrSearchIndex#getIddocByLogid(String,String)
     * @verifies retrieve correct IDDOC
     */
    @Test
    void getIddocByLogid_shouldRetrieveCorrectIDDOC() throws Exception {
        Assertions.assertNotNull(DataManager.getInstance().getSearchIndex().getIddocByLogid(PI_KLEIUNIV, "LOG_0001"));
    }

    /**
     * @see SolrSearchIndex#findDataRepositoryName(String)
     * @verifies return value from map if available
     */
    @Test
    void findDataRepositoryName_shouldReturnValueFromMapIfAvailable() throws Exception {
        DataManager.getInstance().getSearchIndex().updateDataRepositoryNames("PPN123", "superrepo");
        Assertions.assertEquals("superrepo", DataManager.getInstance().getSearchIndex().findDataRepositoryName("PPN123"));
    }

    /**
     * @see SolrSearchIndex#updateDataRepositoryNames(String,String)
     * @verifies store repository name for given PI replacing null with new value
     */
    @Test
    void updateDataRepositoryNames_shouldStoreRepositoryNameForGivenPIReplacingNullWithNewValue() {
        Assertions.assertNull(DataManager.getInstance().getSearchIndex().getDataRepositoryNames().get("PPN123"));
        DataManager.getInstance().getSearchIndex().updateDataRepositoryNames("PPN123", "repo/a");
        Assertions.assertEquals("repo/a", DataManager.getInstance().getSearchIndex().getDataRepositoryNames().get("PPN123"));
    }

    /**
     * @verifies return correct values
     */
    @Test
    void getLabelValuesForFacetField_shouldReturnCorrectValues() throws Exception {
        String[] values = new String[] { "Klein, Felix", "Murawski, Friedrich", "Heinse, Gottlob Heinrich" };
        Map<String, String> result = DataManager.getInstance()
                .getSearchIndex()
                .getLabelValuesForFacetField("MD_AUTHOR", "MD_FIRSTNAME", new HashSet<>(Arrays.asList(values)));
        Assertions.assertEquals(3, result.size());
        Assertions.assertEquals("Felix", result.get("MD_AUTHOR:Klein, Felix"));
        Assertions.assertEquals("Friedrich", result.get("MD_AUTHOR:Murawski, Friedrich"));
        Assertions.assertEquals("Gottlob Heinrich", result.get("MD_AUTHOR:Heinse, Gottlob Heinrich"));
    }

    /**
     * @verifies return non empty list
     * @see SolrSearchIndex#getAllSortFieldNames()
     */
    @Test
    void getAllSortFieldNames_shouldReturnNonEmptyList() throws Exception {
        List<String> fields = DataManager.getInstance().getSearchIndex().getAllSortFieldNames();
        Assertions.assertNotNull(fields);
        Assertions.assertFalse(fields.isEmpty());
    }

    /**
     * @verifies return cached list on second call
     * @see SolrSearchIndex#getAllSortFieldNames()
     */
    @Test
    void getAllSortFieldNames_shouldReturnCachedListOnSecondCall() throws Exception {
        SolrSearchIndex searchIndex = DataManager.getInstance().getSearchIndex();
        List<String> first = searchIndex.getAllSortFieldNames();
        List<String> second = searchIndex.getAllSortFieldNames();
        // Must be the exact same object to confirm caching (no new Luke request)
        Assertions.assertSame(first, second);
    }

    /**
     * @verifies return non null result
     * @see SolrSearchIndex#getHeatMap(String, String, String, String, Integer)
     */
    @Test
    void getHeatMap_shouldReturnNonNullResult() throws IndexUnreachableException, PresentationException {

        String world = "[\"-180 -90\" TO \"180 90\"]";
        String query = "*:*";

        String string = DataManager.getInstance()
                .getSearchIndex()
                .getHeatMap("WKT_COORDS", world, query, "", 1);
        assertNotNull(string);
        JSONObject json = new JSONObject(string);

        assertEquals(1, json.get("gridLevel"));
        assertEquals(8, json.get("columns"));
        assertEquals(4, json.get("rows"));
        assertEquals(-180.0, json.getDouble("minX"), 0.0);
        assertEquals(180.0, json.getDouble("maxX"), 0.0);
        assertEquals(-90.0, json.getDouble("minY"), 0.0);
        assertEquals(90.0, json.getDouble("maxY"), 0.0);

        JSONArray rows = json.getJSONArray("counts_ints2D");
        assertEquals(4, rows.length());
        assertEquals(8, rows.getJSONArray(0).length());
        assertEquals(0, rows.getJSONArray(0).getInt(0));
        // Cell (0, 4) covers longitude 0..45 and latitude 45..90
        long expectedInCell = DataManager.getInstance()
                .getSearchIndex()
                .getHitCount("WKT_COORDS:\"Intersects(ENVELOPE(0, 45, 90, 45))\"");
        assertTrue(expectedInCell > 0, "test index must contain coordinates in central Europe");
        assertEquals(expectedInCell, rows.getJSONArray(0).getInt(4));
        assertEquals(JSONObject.NULL, rows.get(2));
        assertEquals(JSONObject.NULL, rows.get(3));
    }

    /**
     * @see SolrSearchIndex#searchWithLocalParams(SolrQuery)
     * @verifies pass local params unchanged
     */
    @Test
    void searchWithLocalParams_shouldPassLocalParamsUnchanged() throws Exception {
        SolrQuery query = new SolrQuery("*:*");
        query.addFilterQuery("{!term f=" + SolrConstants.PI_TOPSTRUCT + " v=$pi}");
        query.addFilterQuery("{!term f=" + SolrConstants.DOCTYPE + " v=$doctype}");
        query.set("pi", PI_KLEIUNIV);
        query.set("doctype", "PAGE");
        query.setRows(5);
        query.setFields(SolrConstants.PI_TOPSTRUCT, SolrConstants.DOCTYPE);

        SolrDocumentList result = DataManager.getInstance().getSearchIndex().searchWithLocalParams(query);
        assertFalse(result.isEmpty());
        assertTrue(result.getNumFound() > 5);
        assertEquals(5, result.size());
        for (SolrDocument doc : result) {
            assertEquals(PI_KLEIUNIV, doc.getFirstValue(SolrConstants.PI_TOPSTRUCT));
            assertEquals("PAGE", doc.getFirstValue(SolrConstants.DOCTYPE));
        }
        assertEquals("{!term f=" + SolrConstants.PI_TOPSTRUCT + " v=$pi}", query.getFilterQueries()[0]);
    }

    /**
     * @see SolrSearchIndex#searchWithLocalParams(SolrQuery)
     * @verifies not expand macros in parameter values
     */
    @Test
    void searchWithLocalParams_shouldNotExpandMacrosInParameterValues() throws Exception {
        SolrQuery query = new SolrQuery("*:*");
        query.addFilterQuery("{!term f=" + SolrConstants.PI + " v=$pi}");
        query.set("pi", "${unknown:" + PI_KLEIUNIV + "}");
        query.setRows(1);

        assertTrue(DataManager.getInstance().getSearchIndex().searchWithLocalParams(query).isEmpty());
        query.set("pi", PI_KLEIUNIV);
        assertEquals(1, DataManager.getInstance().getSearchIndex().searchWithLocalParams(query).getNumFound());
        query.set("pi", "${pi}");
        assertTrue(DataManager.getInstance().getSearchIndex().searchWithLocalParams(query).isEmpty());
    }

    /**
     * @see SolrSearchIndex#searchWithLocalParams(SolrQuery)
     * @verifies send expand macros false without changing the given query
     */
    @Test
    void searchWithLocalParams_shouldSendExpandMacrosFalseWithoutChangingTheGivenQuery() throws Exception {
        SolrClient client = mock(SolrClient.class);
        QueryResponse response = mock(QueryResponse.class);
        when(response.getResults()).thenReturn(new SolrDocumentList());
        when(client.query(any(SolrParams.class), any(METHOD.class))).thenReturn(response);
        SolrQuery query = new SolrQuery("{!cache=false}*:*");
        query.addFilterQuery("{!term cache=false f=PI v=$pi}");
        query.set("pi", "${x}");

        new SolrSearchIndex(client).searchWithLocalParams(query);

        ArgumentCaptor<SolrParams> captor = ArgumentCaptor.forClass(SolrParams.class);
        verify(client).query(captor.capture(), any(METHOD.class));
        assertEquals("false", captor.getValue().get("expandMacros"));
        assertEquals("{!cache=false}*:*", captor.getValue().get("q"));
        assertEquals("{!term cache=false f=PI v=$pi}", captor.getValue().get("fq"));
        assertEquals("${x}", captor.getValue().get("pi"));
        assertNull(query.get("expandMacros"));
    }

    /**
     * @see SolrSearchIndex#search(String,int,int,List,List,List,String,List,List,Map)
     * @verifies send expand macros false also if params ask for macros
     */
    @Test
    void search_shouldSendExpandMacrosFalseAlsoIfParamsAskForMacros() throws Exception {
        SolrClient client = mock(SolrClient.class);
        QueryResponse response = mock(QueryResponse.class);
        when(client.query(any(SolrParams.class), any(METHOD.class))).thenReturn(response);

        new SolrSearchIndex(client).search("PI:x", 0, 1, null, null, null, null, null, null, Map.of("expandMacros", "true", "expand.q", "${x}"));

        ArgumentCaptor<SolrParams> captor = ArgumentCaptor.forClass(SolrParams.class);
        verify(client).query(captor.capture(), any(METHOD.class));
        assertEquals("false", captor.getValue().get("expandMacros"));
        assertEquals("${x}", captor.getValue().get("expand.q"));
    }

    /**
     * @see SolrSearchIndex#searchFacetsAndStatistics(String,List,List,int,boolean)
     * @verifies send expand macros false
     */
    @Test
    void searchFacetsAndStatistics_shouldSendExpandMacrosFalse() throws Exception {
        SolrClient client = mock(SolrClient.class);
        QueryResponse response = mock(QueryResponse.class);
        when(client.query(any(SolrParams.class))).thenReturn(response);
        when(client.query(any(SolrParams.class), any(METHOD.class))).thenReturn(response);

        new SolrSearchIndex(client).searchFacetsAndStatistics("PI:x", null, List.of("DC"), 1, false);

        ArgumentCaptor<SolrParams> captor = ArgumentCaptor.forClass(SolrParams.class);
        verify(client, atLeastOnce()).query(captor.capture());
        assertEquals("false", captor.getValue().get("expandMacros"));
    }

    /**
     * @see SolrSearchIndex#searchWithLocalParams(SolrQuery)
     * @verifies throw if solr returns partial results
     */
    @Test
    void searchWithLocalParams_shouldThrowIfSolrReturnsPartialResults() throws Exception {
        SolrClient client = mock(SolrClient.class);
        QueryResponse response = mock(QueryResponse.class);
        SolrDocumentList results = new SolrDocumentList();
        when(response.getResults()).thenReturn(results);
        NamedList<Object> header = new NamedList<>();
        header.add("partialResults", Boolean.TRUE);
        Mockito.doReturn(header).when(response).getResponseHeader();
        when(client.query(any(SolrParams.class), any(METHOD.class))).thenReturn(response);
        SolrSearchIndex searchIndex = new SolrSearchIndex(client);
        SolrQuery query = new SolrQuery("*:*");

        assertThrows(IndexUnreachableException.class, () -> searchIndex.searchWithLocalParams(query));
        header.setVal(0, Boolean.FALSE);
        assertEquals(results, searchIndex.searchWithLocalParams(query));
    }

    /**
     * @see SolrSearchIndex#searchWithLocalParams(SolrQuery)
     * @verifies throw generic message if solr unreachable
     */
    @Test
    void searchWithLocalParams_shouldThrowGenericMessageIfSolrUnreachable() throws Exception {
        SolrClient client = mock(SolrClient.class);
        SolrServerException cause = new SolrServerException("Server refused connection at: http://secret-host:8983/solr/current");
        when(client.query(any(SolrParams.class), any(METHOD.class))).thenThrow(cause);
        SolrSearchIndex searchIndex = new SolrSearchIndex(client);
        SolrQuery query = new SolrQuery("*:*");

        IndexUnreachableException e = assertThrows(IndexUnreachableException.class, () -> searchIndex.searchWithLocalParams(query));
        assertFalse(e.getMessage().contains("secret-host"));
        assertEquals(cause, e.getCause());

        SolrServerException noMessage = new SolrServerException((String) null);
        when(client.query(any(SolrParams.class), any(METHOD.class))).thenThrow(noMessage);
        assertThrows(IndexUnreachableException.class, () -> searchIndex.searchWithLocalParams(query));

        RemoteSolrException remote = new RemoteSolrException("http://secret-host:8983/solr/current", 400, "org.apache.solr.search.SyntaxError: ${fn}",
                null);
        when(client.query(any(SolrParams.class), any(METHOD.class))).thenThrow(remote);
        PresentationException pe = assertThrows(PresentationException.class, () -> searchIndex.searchWithLocalParams(query));
        assertFalse(pe.getMessage().contains("secret-host"));
        assertFalse(pe.getMessage().contains("${fn}"));
    }
}
