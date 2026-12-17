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
package io.goobi.viewer.model.maps.features;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;

import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;

/**
 * Feature data provider that retrieves structural document elements (DOCTYPE:DOCSTRCT) from Solr
 * for use in geo map feature generation, supporting large result sets via query expansion.
 */
public class DocStructDataProvider extends AbstractFeatureDataProvider {

    private static final int MAX_DOCSTRUCTS_PER_RECORD = 5000;

    public DocStructDataProvider(IndexAccess indexAccess, List<String> requiredFields) {
        super(indexAccess, requiredFields);
    }

    /**
     * Returns the top-level works of the documents matching the given query, with the matching documents as expanded children.
     *
     * <p>Only documents the index access may list lead to a work and are returned as children.
     *
     * @param query Solr query for the documents carrying the features
     * @param facetFilterQueries filter queries for the works
     * @param maxResults maximum number of works
     * @return list of {@link MetadataDocument}
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @should put access condition inside join
     * @should filter expanded children by access condition
     */
    @Override
    public List<MetadataDocument> getResults(String query, List<String> facetFilterQueries, int maxResults)
            throws PresentationException, IndexUnreachableException {

        if (StringUtils.isBlank(query)) {
            return Collections.emptyList();
        }

        String docStructQuery = "+(%s) +DOCTYPE:DOCSTRCT -(ISWORK:true ISANCHOR:true)".formatted(query);
        String filteredQuery = SearchHelper.buildFinalQuery(docStructQuery, false, SearchAggregationType.NO_AGGREGATION);
        String mainDocQuery = getIndexAccess().aggregatedQuery(filteredQuery, false);

        Map<String, String> paramMap = SearchHelper.getExpandQueryParams(docStructQuery, MAX_DOCSTRUCTS_PER_RECORD);

        return search(maxResults, mainDocQuery, facetFilterQueries, paramMap);
    }

    protected MetadataDocument getMetadataDocument(QueryResponse response, SolrDocument topDoc) {
        String pi = topDoc.getFirstValue(SolrConstants.PI_TOPSTRUCT).toString();
        List<SolrDocument> divDocs = new ArrayList<>();
        if (response.getExpandedResults() != null && response.getExpandedResults().get(pi) != null) {
            divDocs.addAll(response.getExpandedResults().get(pi));
        }
        return MetadataDocument.fromSolrDocs(topDoc, divDocs, Collections.emptyList());
    }

}
