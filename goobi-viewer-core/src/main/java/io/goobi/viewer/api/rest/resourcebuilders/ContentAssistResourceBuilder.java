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
package io.goobi.viewer.api.rest.resourcebuilders;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.CmsCollectionsBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.cms.collections.CMSCollection;
import io.goobi.viewer.model.search.SearchHelper;

/**
 * Manages contentAssist requests by returning lists of suggested values from partial input.
 *
 * @author Florian Alpers
 */
public class ContentAssistResourceBuilder {

    /**
     * getCollections.
     *
     * @param solrField Solr facet field to query for collection values
     * @param inputString partial input to filter suggestions, or "-" for all
     * @return a list of collection name strings matching the given input, filtered to exclude already configured CMS collections
     * @throws IllegalRequestException if the solrField doesn't exist in the index
     * @throws IndexUnreachableException If an error occurred communicating with the SOLR index
     * @should list collections matching the prefix
     * @should not offer collection that contains only inaccessible works
     */

    public List<String> getCollections(String solrField, final String inputString)
            throws IllegalRequestException, IndexUnreachableException, ContentNotFoundException {
        String query = "DOCTYPE:DOCSTRCT AND (ISANCHOR:true OR ISWORK:true)";
        try {
            List<String> facets = SearchHelper.getFacetValues(query, solrField, "-".equals(inputString) ? "" : inputString, 1, null);
            List<String> collections = new ArrayList<>();
            CmsCollectionsBean bean = BeanUtils.getCMSCollectionsBean();
            if (bean != null) {
                collections.addAll(bean.getCollections().stream().map(CMSCollection::getSolrFieldValue).collect(Collectors.toList()));
            }
            String splittingChar = DataManager.getInstance().getConfiguration().getCollectionSplittingChar(solrField);
            return facets.stream()
                    .flatMap(facet -> getHierarchy("", facet, splittingChar).stream())
                    .distinct()
                    .filter(facet -> !collections.contains(facet))
                    .sorted()
                    .sorted((f1, f2) -> Integer.compare(f1.split(splittingChar).length, f2.split(splittingChar).length))
                    .collect(Collectors.toList());
        } catch (PresentationException e) {
            if (e.getMessage() != null && e.getMessage().toLowerCase().contains("bad query")) {
                // Field name is syntactically valid but doesn't exist in the Solr schema → 404
                throw new ContentNotFoundException("Not a valid SOLR field: " + solrField);
            }
            throw new IndexUnreachableException("Internal error in index:" + e.toString());
        }

    }

    /**
     *
     * @param prefix the prefix accumulated from parent hierarchy levels
     * @param facet the facet value to split into hierarchy parts
     * @param splittingChar the character separating hierarchy levels
     * @return List<String>
     */
    private List<String> getHierarchy(String prefix, String facet, String splittingChar) {
        if (splittingChar == null || !facet.contains(splittingChar)) {
            ArrayList<String> list = new ArrayList<>();
            list.add(prefix + facet);
            return list;
        }

        int firstSeparator = facet.indexOf(splittingChar);
        String parent = facet.substring(0, firstSeparator);
        List<String> children =
                getHierarchy(prefix + parent + splittingChar, facet.substring(firstSeparator + splittingChar.length()), splittingChar);
        children.add(prefix + parent);
        return children;
    }
}
