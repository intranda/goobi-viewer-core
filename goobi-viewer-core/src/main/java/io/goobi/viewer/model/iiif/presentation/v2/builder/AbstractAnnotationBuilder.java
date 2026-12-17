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
package io.goobi.viewer.model.iiif.presentation.v2.builder;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpServletRequest;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;

/**
 * @author Florian Alpers
 */
public class AbstractAnnotationBuilder {

    private static final Logger logger = LogManager.getLogger(AbstractAnnotationBuilder.class);

    protected static final String[] UGC_SOLR_FIELDS = { SolrConstants.IDDOC, SolrConstants.PI_TOPSTRUCT, SolrConstants.ORDER,
            SolrConstants.UGCTERMS, SolrConstants.ACCESSCONDITION, SolrConstants.DOCTYPE, SolrConstants.ANNOTATION_ID,
            SolrConstants.ANNOTATION_TEXT, SolrConstants.ANNOTATION_JSON };

    private final AbstractBuilder restBuilder;

    /** Lister for displayed (non-comment) annotations; {@link SolrAnnotationLister#publishedOnly()} is applied on every access. */
    private SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotationLister = SolrAnnotationLister.displayAnnotations().publishedOnly();

    public AbstractAnnotationBuilder(AbstractApiUrlManager urls) {
        this.restBuilder = new AbstractBuilder(urls) {
            //
        };
    }

    /**
     *
     * @param query Solr query string to select annotation documents
     * @param request current HTTP servlet request for access checking
     * @return List<SolrDocument>
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public List<SolrDocument> getAnnotationDocuments(String query, HttpServletRequest request)
            throws PresentationException, IndexUnreachableException {
        return getAnnotationDocuments(query, getDefaultSortFields(), request);
    }

    /**
     * Returns sort fields to sort results ascending after topstruct PI, then page order, then IDDOC;.
     *
     * @return sort fields for PI_TOPSTRUCT, ORDER and IDDOC
     */
    private static List<StringPair> getDefaultSortFields() {
        StringPair sortField1 = new StringPair(SolrConstants.PI_TOPSTRUCT, "asc");
        StringPair sortField2 = new StringPair(SolrConstants.ORDER, "asc");
        StringPair sortField3 = new StringPair(SolrConstants.IDDOC, "asc");
        return Arrays.asList(sortField1, sortField2, sortField3);
    }

    /**
     *
     * @param query Solr query string to select annotation documents
     * @param sortFields list of field/direction pairs for result ordering
     * @param request current HTTP servlet request for access checking
     * @return List<SolrDocument>
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public List<SolrDocument> getAnnotationDocuments(String query, List<StringPair> sortFields, HttpServletRequest request)
            throws PresentationException, IndexUnreachableException {
        return getAnnotationDocuments(query, 0, IndexAccess.MAX_HITS, sortFields, request);
    }

    /**
     *
     * @param query Solr query string to select annotation documents
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of results to return
     * @param sortFields list of field/direction pairs for result ordering
     * @param request current HTTP servlet request for access checking
     * @return List<SolrDocument>
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public List<SolrDocument> getAnnotationDocuments(String query, int first, int rows, final List<StringPair> sortFields, HttpServletRequest request)
            throws PresentationException, IndexUnreachableException {
        // logger.trace("getAnnotationDocuments: {}", query); //NOSONAR Debug
        SolrDocumentList hits =
                IndexAccess.filtered(request)
                        .search(query, first, rows, sortFields != null ? sortFields : getDefaultSortFields(), null, Arrays.asList(UGC_SOLR_FIELDS))
                        .getResults();
        if (hits.isEmpty()) {
            return Collections.emptyList();
        }
        return hits.stream().filter(hit -> isAccessGranted(hit, query, request)).collect(Collectors.toList());
    }

    /**
     *
     * @param doc Solr document containing the access condition field
     * @param query original Solr query used for access condition evaluation
     * @param request current HTTP servlet request carrying the user session
     * @return true if user session is allowed access; false otherwise
     */
    private static boolean isAccessGranted(SolrDocument doc, String query, HttpServletRequest request) {
        String accessCondition = SolrTools.getSingleFieldStringValue(doc, SolrConstants.ACCESSCONDITION);
        if (StringUtils.isBlank(accessCondition) || "OPENACCESS".equalsIgnoreCase(accessCondition)) {
            return true;
        } else if (request != null) {
            try {
                return AccessConditionUtils.checkAccessPermission(Collections.singleton(accessCondition),
                        IPrivilegeHolder.PRIV_VIEW_UGC, query, request).isGranted();
            } catch (IndexUnreachableException | PresentationException | DAOException e) {
                logger.error("Failed to check access to annotation", e);
                return false;
            }
        } else {
            return false;
        }
    }

    protected AbstractBuilder getRestBuilder() {
        return restBuilder;
    }

    /**
     * @return lister for the published campaign annotations
     */
    protected SolrAnnotationLister<CrowdsourcingAnnotation> getCampaignAnnotationLister() {
        return campaignAnnotationLister.publishedOnly();
    }

    /**
     * Use the given lister for campaign annotations (for tests). Only published annotations are read from it.
     *
     * @param campaignAnnotationLister the lister to use
     */
    void setCampaignAnnotationLister(SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotationLister) {
        this.campaignAnnotationLister = campaignAnnotationLister;
    }

}
