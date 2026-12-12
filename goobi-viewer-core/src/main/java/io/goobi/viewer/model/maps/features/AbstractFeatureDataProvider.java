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

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.commons.collections4.ListUtils;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;

import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.maps.GlobalFeatureDataProvider;
import io.goobi.viewer.model.maps.SolrSearchScope;
import io.goobi.viewer.solr.access.IndexAccess;

/**
 * Abstract base class for geo map feature data providers that execute Solr queries and convert
 * the results into {@link MetadataDocument} instances for downstream feature generation.
 */
public abstract class AbstractFeatureDataProvider implements IFeatureDataProvider {

    private final IndexAccess indexAccess;
    private final List<String> requiredFields;

    public AbstractFeatureDataProvider(IndexAccess indexAccess, List<String> requiredFields) {
        this.indexAccess = indexAccess;
        this.requiredFields = requiredFields;
    }

    List<MetadataDocument> search(int maxResults, String finalQuery, List<String> facetFilterQueries, Map<String, String> paramMap)
            throws PresentationException, IndexUnreachableException {
        QueryResponse response =
                indexAccess
                        .search(finalQuery, 0, maxResults, Collections.emptyList(), Collections.emptyList(), getFieldList(),
                                facetFilterQueries, paramMap);
        return response.getResults().stream().map(doc -> getMetadataDocument(response, doc)).toList();
    }

    List<String> getFieldList() {
        List<String> fieldList = (requiredFields == null || requiredFields.isEmpty()) ? Collections.emptyList()
                : ListUtils.union(this.requiredFields, IFeatureDataProvider.REQUIRED_FIELDS);
        return fieldList;
    }

    public IndexAccess getIndexAccess() {
        return indexAccess;
    }

    public List<String> getRequiredFields() {
        return requiredFields;
    }

    /**
     * Returns the feature data provider for the given scope, filtered by the listing access condition of the current request.
     *
     * @param scope search scope of the features
     * @param requiredFields fields to return
     * @return {@link IFeatureDataProvider}
     */
    public static IFeatureDataProvider getDataProvider(SolrSearchScope scope, List<String> requiredFields) {
        return getDataProvider(scope, requiredFields, IndexAccess.filtered());
    }

    /**
     * Returns the feature data provider for the given scope that queries through the given index access.
     *
     * @param scope search scope of the features
     * @param requiredFields fields to return
     * @param indexAccess index access of the requester
     * @return {@link IFeatureDataProvider}
     */
    public static IFeatureDataProvider getDataProvider(SolrSearchScope scope, List<String> requiredFields, IndexAccess indexAccess) {
        switch (scope) {
            case RECORDS:
                return new RecordDataProvider(indexAccess, requiredFields, false);
            case DOCSTRUCTS:
                return new DocStructDataProvider(indexAccess, requiredFields);
            case METADATA:
                return new MetadataDataProvider(indexAccess, requiredFields);
            case RELATIONSHIPS:
                return new RelationshipDataProvider(indexAccess, requiredFields);
            case ALL:
            default:
                return new GlobalFeatureDataProvider(indexAccess, requiredFields);
        }
    }

    protected abstract MetadataDocument getMetadataDocument(QueryResponse response, SolrDocument doc);

    @Override
    public abstract List<MetadataDocument> getResults(String query, List<String> facetFilterQueries, int maxResults)
            throws PresentationException, IndexUnreachableException;

}
