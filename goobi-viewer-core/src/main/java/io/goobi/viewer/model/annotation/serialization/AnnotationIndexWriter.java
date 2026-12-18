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
package io.goobi.viewer.model.annotation.serialization;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrInputDocument;

import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.annotation.wa.index.AnnotationIndexDocumentBuilder;
import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import de.intranda.api.annotation.wa.index.AnnotationTargetContext;
import de.intranda.api.annotation.wa.index.AnnotationTargets;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Writes and deletes ANNOTATION documents in the search index. The target context (record, page, access conditions) is loaded from the index the same
 * way the indexer assigns it, so that viewer and indexer create identical documents.
 */
public class AnnotationIndexWriter {

    private static final Logger logger = LogManager.getLogger(AnnotationIndexWriter.class);

    private static final String FIELD_GROUPID_WILDCARD = SolrConstants.PREFIX_GROUPID + "*";

    private final IndexAccess index;

    /**
     * Uses the search index from the {@link DataManager}, without access filter.
     */
    public AnnotationIndexWriter() {
        this(null);
    }

    /**
     * @param index index access to use; if null, unrestricted access to the index of the {@link DataManager} is used on demand
     */
    public AnnotationIndexWriter(IndexAccess index) {
        this.index = index;
    }

    private IndexAccess getIndex() {
        return index != null ? index : IndexAccess.unrestricted(UnrestrictedUse.INDEX_MAINTENANCE);
    }

    /**
     * Loads the context for annotations targeting the given page of the given record.
     *
     * @param pi record identifier
     * @param pageOrder page number, or null for annotations on the record itself
     * @return the context; page-based if the page exists, otherwise record-based; empty if the record is not indexed
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should use page doc for page target
     * @should fall back to record if page missing
     * @should return empty if record missing
     * @should collect group ids
     */
    public Optional<AnnotationTargetContext> loadContext(String pi, Integer pageOrder) throws PresentationException, IndexUnreachableException {
        IndexAccess searchIndex = getIndex();
        SolrDocument recordDoc = searchIndex.getFirstDoc("+" + SolrConstants.PI + ":\"" + pi + "\"",
                List.of(SolrConstants.IDDOC, SolrConstants.PI_ANCHOR, SolrConstants.DOCSTRCT, SolrConstants.ACCESSCONDITION,
                        FIELD_GROUPID_WILDCARD));
        if (recordDoc == null) {
            return Optional.empty();
        }
        String anchorPi = (String) recordDoc.getFirstValue(SolrConstants.PI_ANCHOR);
        Map<String, String> groupIds = new LinkedHashMap<>();
        for (String field : recordDoc.getFieldNames()) {
            if (field.startsWith(SolrConstants.PREFIX_GROUPID)) {
                groupIds.put(field, String.valueOf(recordDoc.getFirstValue(field)));
            }
        }

        if (pageOrder != null) {
            SolrDocument page = searchIndex.getFirstDoc("+" + SolrConstants.PI_TOPSTRUCT + ":\"" + pi + "\" +" + SolrConstants.ORDER + ":"
                    + pageOrder + " +" + SolrConstants.DOCTYPE + ":" + SolrConstants.DocType.PAGE.name(),
                    List.of(SolrConstants.IDDOC, SolrConstants.DOCSTRCT_TOP, SolrConstants.ACCESSCONDITION));
            if (page != null) {
                return Optional.of(new AnnotationTargetContext(pi, anchorPi, pageOrder, String.valueOf(page.getFirstValue(SolrConstants.IDDOC)),
                        (String) page.getFirstValue(SolrConstants.DOCSTRCT_TOP), groupIds, toStringList(page.getFieldValues(
                                SolrConstants.ACCESSCONDITION))));
            }
            logger.debug("Page {} of record {} not found in the index, using the record as annotation owner.", pageOrder, pi);
        }
        return Optional.of(new AnnotationTargetContext(pi, anchorPi, null, String.valueOf(recordDoc.getFirstValue(SolrConstants.IDDOC)),
                (String) recordDoc.getFirstValue(SolrConstants.DOCSTRCT), groupIds, toStringList(recordDoc.getFieldValues(
                        SolrConstants.ACCESSCONDITION))));
    }

    /**
     * Checks whether the given record is missing from the search index. Phrased as "missing" so that an unreachable index can be told apart:
     * it throws instead of returning a value.
     *
     * @param pi record identifier
     * @return true if no record with the given identifier is indexed; false otherwise
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should return true if record missing
     * @should return false if record exists
     */
    public boolean isRecordMissing(String pi) throws PresentationException, IndexUnreachableException {
        return getIndex().getHitCount("+" + SolrConstants.PI + ":\"" + pi + "\"") == 0;
    }

    /**
     * Builds the ANNOTATION documents for the given annotations and writes them in one batch. Annotations of records that are not indexed are
     * skipped.
     *
     * @param pi record identifier
     * @param annotations annotations to write
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should write one batch
     * @should skip annotations of unindexed record
     * @should load context only once per page
     * @should look up unindexed record only once
     */
    public void write(String pi, Collection<WebAnnotation> annotations) throws PresentationException, IndexUnreachableException {
        Map<Integer, Optional<AnnotationTargetContext>> contexts = new HashMap<>();
        List<SolrInputDocument> docs = new ArrayList<>();
        for (WebAnnotation annotation : annotations) {
            Integer order = AnnotationTargets.parsePageOrder(annotation.getTarget());
            // HashMap permits the null key for record-level annotations
            if (!contexts.containsKey(order)) {
                contexts.put(order, loadContext(pi, order));
            }
            Optional<AnnotationTargetContext> context = contexts.get(order);
            if (context.isEmpty()) {
                // FileAndSolrAnnotationSaver checks this before writing the file, so this only happens if the record was removed in between
                logger.error("Record '{}' is not indexed, annotation {} is not written to the index", pi, annotation.getId());
                continue;
            }
            SolrInputDocument doc = new SolrInputDocument();
            AnnotationIndexDocumentBuilder.build(annotation, context.get()).forEach(doc::setField);
            docs.add(doc);
        }
        if (!docs.isEmpty()) {
            getIndex().writeDocuments(docs);
        }
    }

    /**
     * Deletes the ANNOTATION documents of the given annotations.
     *
     * @param pi record identifier
     * @param annotationIds annotation IDs
     * @throws IndexUnreachableException if the index cannot be reached
     * @should delete by iddoc
     */
    public void delete(String pi, Collection<String> annotationIds) throws IndexUnreachableException {
        getIndex().deleteDocuments(annotationIds.stream().map(id -> AnnotationIndexFields.iddoc(pi, id)).toList());
    }

    private static List<String> toStringList(Collection<Object> values) {
        return values == null ? List.of() : values.stream().map(String::valueOf).toList();
    }
}
