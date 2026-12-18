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
package io.goobi.viewer.model.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import de.intranda.api.annotation.wa.Motivation;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.citation.CitationProcessorWrapper;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.metadata.MetadataTools;
import io.goobi.viewer.model.metadata.MetadataWrapper;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;

/**
 * Factory class that constructs {@link SearchHit} objects from Solr documents, enriching them with metadata,
 * thumbnails, child hits, and access permission information.
 */
public class SearchHitFactory {

    private static final Logger logger = LogManager.getLogger(SearchHitFactory.class);

    /** Maximum number of PI values per anchor query. */
    static final int PI_CHUNK_SIZE = 500;

    private final Map<String, Set<String>> searchTerms;
    private String additionalMetadataListType;
    private final List<String> exportFields;
    private final List<StringPair> sortFields;
    private final Set<String> additionalMetadataIgnoreFields =
            new HashSet<>(DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataIgnoreFields());
    private final Set<String> additionalMetadataTranslateFields =
            new HashSet<>(DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataTranslateFields());
    private final Set<String> additionalMetadataOneLineFields =
            new HashSet<>(DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataOnelineFields());
    private final Set<String> additionalMetadataSnippetFields =
            new HashSet<>(DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataSnippetFields());
    private final Set<String> additionalMetadataNoHighlightFields =
            new HashSet<>(DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataNoHighlightFields());
    private final int proximitySearchDistance;
    private User user;
    /** Index access for the lookups made while creating hits; null means the filter of the current request. */
    private IndexAccess indexAccess;

    private final ThumbnailHandler thumbnailHandler;
    private final Locale locale;
    private Map<String, List<SolrDocument>> preloadedShapeDocs = Collections.emptyMap();
    /** Anchor documents by PI; null if anchors were not preloaded and each hit loads its own anchor. */
    private Map<String, SolrDocument> preloadedAnchorDocs = null;
    private final CitationProcessorWrapper citationProcessorWrapper = new CitationProcessorWrapper();

    /**
     * 
     * @param searchTerms map of Solr field names to sets of search terms for highlighting
     * @param sortFields list of sort fields to append as metadata
     * @param exportFields list of Solr field names to include in export metadata
     * @param proximitySearchDistance word distance for proximity/fuzzy search
     * @param thumbnailHandler handler used to build thumbnail URLs
     * @param locale locale for label translation and message resolution
     */
    public SearchHitFactory(Map<String, Set<String>> searchTerms, List<StringPair> sortFields, List<String> exportFields, int proximitySearchDistance,
            ThumbnailHandler thumbnailHandler, Locale locale) {
        this.searchTerms = searchTerms;
        this.sortFields = sortFields;
        this.exportFields = exportFields;
        this.proximitySearchDistance = proximitySearchDistance;
        this.thumbnailHandler = thumbnailHandler;
        this.locale = locale;
    }

    /**
     * createSearchHit.
     *
     * @param doc a {@link org.apache.solr.common.SolrDocument} object.
     * @param ownerDoc a {@link org.apache.solr.common.SolrDocument} object.
     * @param fulltext Optional fulltext (page docs only).
     * @param overrideType a {@link io.goobi.viewer.model.search.HitType} object.
     * @return the SearchHit built from the given Solr document, with metadata and fulltext fragments
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws DAOException if a database error occurs
     * @should find with umlaut
     * @should find umlaute
     * @should produce the same citation as a separate factory per hit
     */
    public SearchHit createSearchHit(SolrDocument doc, SolrDocument ownerDoc, String fulltext, HitType overrideType)
            throws PresentationException, IndexUnreachableException, DAOException {

        List<String> fulltextFragments =
                (fulltext == null || searchTerms == null) ? null
                        : SearchHelper.truncateFulltext(searchTerms.get(SolrConstants.FULLTEXT), fulltext,
                                DataManager.getInstance().getConfiguration().getFulltextFragmentLength(), true, true, proximitySearchDistance);
        String iddoc = (String) doc.getFieldValue(SolrConstants.IDDOC);
        StructElement se = new StructElement(iddoc, doc, ownerDoc, preloadedShapeDocs.get(iddoc));
        String parentPi = se.getMetadataValue(SolrConstants.PI_PARENT);
        if (preloadedAnchorDocs != null && parentPi != null) {
            se.setPreloadedAnchorDoc(preloadedAnchorDocs.get(parentPi));
        }
        String docstructType = se.getDocStructType();
        if (DocType.METADATA.name().equals(se.getMetadataValue(SolrConstants.DOCTYPE))) {
            docstructType = DocType.METADATA.name();
        }

        Map<String, List<String>> searchedFields = new HashMap<>(se.getMetadataFields());
        searchedFields.put(SolrConstants.FULLTEXT, Collections.singletonList(fulltext));

        Map<String, List<Metadata>> metadataListMap = new HashMap<>();
        List<Metadata> metadataList =
                DataManager.getInstance().getConfiguration().getSearchHitMetadataForTemplate(docstructType);
        metadataListMap.put(Configuration.METADATA_LIST_TYPE_SEARCH_HIT, metadataList);

        // If an additional metadata list type is provided, add a second metadata list
        if (StringUtils.isNotBlank(additionalMetadataListType)) {
            List<Metadata> altMetadataList =
                    DataManager.getInstance()
                            .getConfiguration()
                            .getMetadataConfigurationForTemplate(additionalMetadataListType, docstructType, true, true);
            metadataListMap.put(additionalMetadataListType, altMetadataList);
        }

        Map<String, Set<String>> cleanedUpSearchTerms = getActualSearchTerms(searchTerms, searchedFields);
        BrowseElement browseElement = new BrowseElement(se, metadataListMap, locale,
                (fulltextFragments != null && !fulltextFragments.isEmpty()) ? fulltextFragments.get(0) : null, cleanedUpSearchTerms,
                thumbnailHandler, this.user, citationProcessorWrapper);
        // Add additional metadata fields that aren't configured for search hits but contain search term values
        if (DataManager.getInstance().getConfiguration().isDisplayAdditionalMetadataEnabled()) {
            Optional<String> labelValue = browseElement.getLabelAsMetadataValue().getValue();
            List<MetadataWrapper> additionalMetadata = findAdditionalMetadataFieldsContainingSearchTerms(
                    se.getMetadataFields(), // Available new values from StructElement
                    searchTerms,
                    browseElement.getMetadataFieldNames(),
                    String.valueOf(browseElement.getIddoc()),
                    labelValue.isPresent() ? labelValue.get() : "");
            if (!additionalMetadata.isEmpty()) {
                for (MetadataWrapper mw : additionalMetadata) {
                    browseElement.getMetadataList().add(mw.getMetadata());
                    logger.trace("additional: " + mw.getMetadata().getLabel() + ":" + mw.getMetadata().getFirstValue());
                }
            }
        }

        // Add sorting fields (should be added after all other metadata to avoid duplicates)
        browseElement.addSortFieldsToMetadata(se, sortFields, additionalMetadataIgnoreFields);

        // Determine hit type
        String docType = se.getMetadataValue(SolrConstants.DOCTYPE);
        if (docType == null) {
            docType = (String) doc.getFieldValue(SolrConstants.DOCTYPE);
        }
        // logger.trace("docType: {}", docType); //NOSONAR Debug
        HitType hitType = getHitType(overrideType, se, docType);

        SearchHit hit = new SearchHit(hitType, browseElement, doc, searchTerms, locale, this);
        Optional<String> labelValue = browseElement.getLabelAsMetadataValue().getValue();
        List<MetadataWrapper> additionalMetadata =
                findAdditionalMetadataFieldsContainingSearchTerms(
                        SolrTools.getFieldValueMap(doc), // Available new values from Solr doc
                        searchTerms, // Terms must contain fuzzy operators here
                        browseElement.getMetadataFieldNames(),
                        String.valueOf(browseElement.getIddoc()),
                        labelValue.isPresent() ? labelValue.get() : "");
        if (!additionalMetadata.isEmpty()) {
            for (MetadataWrapper mw : additionalMetadata) {
                hit.addFoundMetadata(mw.getValuePair());
            }
        }

        // Export fields for Excel export
        if (exportFields != null && !exportFields.isEmpty()) {
            for (String field : exportFields) {
                String value = se.getMetadataValue(field);
                if (value != null) {
                    hit.getExportMetadata().put(field, value);
                }
            }
        }

        // Check and add link to archive entry, if exists
        String entryId = SolrTools.getSingleFieldStringValue(doc, SolrConstants.EAD_NODE_ID);
        if (StringUtils.isNotEmpty(entryId) && HitType.DOCSTRCT.equals(hitType)) {
            // Related record link 
            SolrDocument relatedRecordDoc =
                    getIndexAccess()
                            .getFirstDoc(
                                    '+' + SolrConstants.DOCTYPE + ':' + DocType.ARCHIVE.name() + " +" + SolrConstants.EAD_NODE_ID
                                            + ":\"" + entryId + '"',
                                    Arrays.asList(SolrConstants.LABEL, SolrConstants.PI_TOPSTRUCT));
            if (relatedRecordDoc != null) {
                String archivePi = SolrTools.getSingleFieldStringValue(relatedRecordDoc, SolrConstants.PI_TOPSTRUCT);
                hit.setAltUrl("archives/" + archivePi + "/?selected=" + entryId + "#selected");
                hit.setAltUrlCatalogType(DataManager.getInstance().getCardCatalogManager().getCatalogType(archivePi).orElse(null));
                hit.setAltLabel(SolrTools.getSingleFieldStringValue(relatedRecordDoc, SolrConstants.LABEL));
                if (StringUtils.isEmpty(hit.getAltLabel())) {
                    hit.setAltLabel(SolrTools.getSingleFieldStringValue(relatedRecordDoc, SolrConstants.PI_TOPSTRUCT));
                }
                logger.trace("altUrl (related archive entry): {}", hit.getAltUrl());
            }
        }

        return hit;
    }

    /**
     * Determines the hit type for the given document.
     *
     * @param overrideType hit type that takes precedence if not null
     * @param se struct element of the hit document
     * @param docType value of the DOCTYPE field
     * @return the hit type
     * @should map commenting annotation to comment
     * @should map other annotation to ugc
     * @should keep override type
     */
    public HitType getHitType(HitType overrideType, StructElement se, String docType) {
        HitType hitType = overrideType;
        if (hitType == null) {
            hitType = HitType.getByName(docType);
            if (DocType.METADATA.name().equals(docType)) {
                // For metadata hits use the metadata type for the hit type
                String metadataType = se.getMetadataValue(SolrConstants.METADATATYPE);
                if (StringUtils.isNotEmpty(metadataType)) {
                    hitType = HitType.getByName(metadataType);
                    if (hitType == null) {
                        hitType = HitType.METADATA;
                    }
                }
            } else if (DocType.ANNOTATION.name().equals(docType)) {
                // Comments are shown as comment hits, all other annotations as generic user-generated content
                hitType = se.getMetadataValues(SolrConstants.ANNOTATION_MOTIVATION).contains(Motivation.COMMENTING) ? HitType.COMMENT : HitType.UGC;
            }
        }
        return hitType;
    }

    /**
     * @param additionalMetadataListType the key of the metadata list type to use for additional metadata on search hits
     * @return this
     */
    public SearchHitFactory setAdditionalMetadataListType(String additionalMetadataListType) {
        this.additionalMetadataListType = additionalMetadataListType;
        return this;
    }

    /**
     * 
     * @param user the user for whom access conditions of the search hits should be calculated. If ommitted, the user is fetched from the jsfContext
     *            If one exists
     * @return this
     */
    public SearchHitFactory setUser(User user) {
        this.user = user;
        return this;
    }

    /**
     * Returns the index access for the lookups made while creating hits and their child hits.
     *
     * @return the index access set by {@link #setIndexAccess(IndexAccess)}; otherwise one filtered by the current request
     * @should return filtered index access if none is set
     */
    public IndexAccess getIndexAccess() {
        return indexAccess != null ? indexAccess : IndexAccess.filtered();
    }

    /**
     * Sets the index access for the lookups made while creating hits and their child hits, so that they apply the access condition of the
     * search also on threads without the request of the searching agent.
     *
     * @param indexAccess index access of the search; null for the filter of the current request
     * @return this
     * @should use given index access for anchor lookups
     */
    public SearchHitFactory setIndexAccess(IndexAccess indexAccess) {
        this.indexAccess = indexAccess;
        return this;
    }

    /**
     * Loads the SHAPE metadata of all given documents up front, so that hits created from these documents need no query of their own.
     *
     * <p>If loading fails, each hit loads its own SHAPE metadata as before.
     *
     * @param docs Solr documents from which search hits will be created
     * @return this
     * @should avoid per hit shape queries
     * @should fall back to per hit shape queries if preloading fails
     */
    public SearchHitFactory preloadShapeMetadata(Collection<SolrDocument> docs) {
        List<String> iddocs = docs.stream()
                .map(doc -> (String) doc.getFieldValue(SolrConstants.IDDOC))
                .filter(StringUtils::isNotEmpty)
                .toList();
        try {
            this.preloadedShapeDocs = MetadataTools.getShapeMetadataByOwner(iddocs);
        } catch (PresentationException | IndexUnreachableException e) {
            logger.warn("Could not preload SHAPE metadata, loading it per hit: {}", e.getMessage());
            this.preloadedShapeDocs = Collections.emptyMap();
        }
        return this;
    }

    /**
     * Loads the anchor documents of all given documents up front, so that hits created from these documents need no anchor query of their own.
     *
     * <p>If loading fails, each hit loads its own anchor as before.
     *
     * @param docs Solr documents from which search hits will be created
     * @return this
     * @should avoid per hit anchor queries
     * @should fall back to per hit anchor queries if preloading fails
     */
    public SearchHitFactory preloadAnchorDocs(Collection<SolrDocument> docs) {
        Set<String> parentPis = new HashSet<>();
        for (SolrDocument doc : docs) {
            String parentPi = SolrTools.getSingleFieldStringValue(doc, SolrConstants.PI_PARENT);
            if (StringUtils.isNotEmpty(parentPi)) {
                parentPis.add(parentPi);
            }
        }
        try {
            this.preloadedAnchorDocs = loadDocsByPi(getIndexAccess(), parentPis);
        } catch (PresentationException | IndexUnreachableException e) {
            logger.warn("Could not preload anchor documents, loading them per hit: {}", e.getMessage());
            this.preloadedAnchorDocs = null;
        }
        return this;
    }

    /**
     * Loads the documents with the given PI values that the request may list, with all fields, like {@link StructElement#getParent()} does for
     * a single anchor.
     *
     * @param pis PI values
     * @return map of PI to its document; PIs without a document are missing in the map
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should map documents to their PI
     * @should return empty map for empty input
     * @should omit records the request may not list
     */
    static Map<String, SolrDocument> loadDocsByPi(Collection<String> pis) throws PresentationException, IndexUnreachableException {
        return loadDocsByPi(IndexAccess.filtered(), pis);
    }

    /**
     * Loads the documents with the given PI values that the given index access may list, with all fields.
     *
     * @param index index access used for the query
     * @param pis PI values
     * @return map of PI to its document; PIs without a document are missing in the map
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should query through given index access
     */
    static Map<String, SolrDocument> loadDocsByPi(IndexAccess index, Collection<String> pis)
            throws PresentationException, IndexUnreachableException {
        Map<String, SolrDocument> ret = new HashMap<>();
        if (pis == null || pis.isEmpty()) {
            return ret;
        }
        // Chunked to stay below Solr's maxBooleanClauses limit (default 1024)
        List<String> piList = new ArrayList<>(pis);
        for (int from = 0; from < piList.size(); from += PI_CHUNK_SIZE) {
            List<String> chunk = piList.subList(from, Math.min(from + PI_CHUNK_SIZE, piList.size()));
            String query = SolrConstants.PI + ":("
                    + chunk.stream()
                            .map(pi -> '"' + pi.replace("\\", "\\\\").replace("\"", "\\\"") + '"')
                            .collect(Collectors.joining(" OR "))
                    + ')';
            for (SolrDocument doc : index.search(query, IndexAccess.MAX_HITS, null, null)) {
                String pi = SolrTools.getSingleFieldStringValue(doc, SolrConstants.PI);
                if (pi != null) {
                    ret.putIfAbsent(pi, doc);
                }
            }
        }
        return ret;
    }

    /**
     * Replaces any terms with a fuzzy search token with the matching strings found in the values of fields.
     *
     * @param origTerms original search terms map, may contain fuzzy tokens
     * @param resultFields field values from the matched Solr document
     * @return {@code Map<String, Set<String>>}
     */
    private static Map<String, Set<String>> getActualSearchTerms(Map<String, Set<String>> origTerms, Map<String, List<String>> resultFields) {
        Map<String, Set<String>> newFieldTerms = new HashMap<>();
        if (origTerms == null) {
            return newFieldTerms;
        }

        String foundValues = resultFields.values().stream().flatMap(Collection::stream).collect(Collectors.joining(" "));
        for (Entry<String, Set<String>> entry : origTerms.entrySet()) {
            Set<String> newTerms = new HashSet<>();
            Set<String> terms = entry.getValue();
            for (final String t : terms) {
                String term = t.replaceAll("(^\\()|(\\)$)", "");
                term = StringTools.removeDiacriticalMarks(term);
                if (FuzzySearchTerm.isFuzzyTerm(term)) {
                    FuzzySearchTerm fuzzy = new FuzzySearchTerm(term);
                    Matcher m = Pattern.compile(FuzzySearchTerm.WORD_PATTERN).matcher(foundValues);
                    while (m.find()) {
                        String word = m.group();
                        if (fuzzy.matches(word)) {
                            newTerms.add(word);
                        }
                    }
                } else {
                    newTerms.add(term);
                }
            }
            newFieldTerms.put(entry.getKey(), newTerms);
        }

        return newFieldTerms;
    }

    /**
     * @param availableMetadata Additional available metadata to check for matches
     * @param searchTerms Search terms
     * @param existingMetadataFields Metadata field names that are already added to the search hit and should be skipped
     * @param iddoc internal document identifier used when building Metadata objects
     * @param searchHitLabel label value of the hit, used to skip duplicate values
     * @return {@code List<MetadataWrapper>}
     * @should add metadata fields that match search terms
     * @should not add duplicates from default terms
     * @should not add duplicates from explicit terms
     * @should not add ignored fields
     * @should translate configured field values correctly
     * @should write one line fields into a single string
     * @should truncate snippet fields correctly
     * @should not add highlighting to nohighlight fields
     */
    List<MetadataWrapper> findAdditionalMetadataFieldsContainingSearchTerms(
            Map<String, List<String>> availableMetadata, Map<String, Set<String>> searchTerms, Set<String> existingMetadataFields, String iddoc,
            String searchHitLabel) {
        // logger.trace("findAdditionalMetadataFieldsContainingSearchTerms"); //NOSONAR Debug
        if (existingMetadataFields == null) {
            throw new IllegalArgumentException("existingMetadataList may not be null");
        }
        if (availableMetadata == null) {
            throw new IllegalArgumentException("availableMetadata may not be null");
        }
        if (searchTerms == null) {
            return Collections.emptyList();
        }

        Set<String> addedValues = new HashSet<>(); // Collects already added key+value pairs to prevent duplicates
        // Collects field names already contributed by any branch, so a field matched via the DEFAULT aggregate branch
        // is not added again via its explicit field entry (and vice versa)
        Set<String> addedFields = new HashSet<>();
        List<MetadataWrapper> ret = new ArrayList<>();
        for (Entry<String, Set<String>> entry : searchTerms.entrySet()) {
            // Skip fields that are in the ignore list
            if (additionalMetadataIgnoreFields != null && additionalMetadataIgnoreFields.contains(entry.getKey())) {
                continue;
            }
            // Skip fields that are already in the list
            if (existingMetadataFields.contains(entry.getKey())) {
                continue;
            }

            switch (entry.getKey()) {
                case SolrConstants.DEFAULT:
                case SolrConstants.NORMDATATERMS:
                case SolrConstants.SEARCHTERMS_ARCHIVE:
                    // If searching in DEFAULT, add all fields that contain any of the terms (instead of DEFAULT)
                    for (String docFieldName : availableMetadata.keySet()) {
                        // Skip fields that are in the ignore list
                        if (additionalMetadataIgnoreFields != null && additionalMetadataIgnoreFields.contains(docFieldName)) {
                            continue;
                        }
                        if (!docFieldName.startsWith("MD_") || docFieldName.endsWith(SolrConstants.SUFFIX_UNTOKENIZED)) {
                            continue;
                        }
                        // Skip fields that are already in the list
                        if (existingMetadataFields.contains(docFieldName)) {
                            continue;
                        }
                        // Skip fields already contributed by another term entry (e.g. an explicit field entry)
                        if (addedFields.contains(docFieldName)) {
                            continue;
                        }

                        List<String> fieldValues = availableMetadata.get(docFieldName);

                        if (additionalMetadataOneLineFields != null && additionalMetadataOneLineFields.contains(docFieldName)) {
                            // All values into a single field value
                            StringBuilder sb = new StringBuilder();
                            for (String fieldValue : fieldValues) {
                                // Skip values that are equal to the hit label
                                if (StringUtils.isNotEmpty(searchHitLabel) && fieldValue.equals(searchHitLabel)) {
                                    continue;
                                }
                                String highlightedValue = SearchHelper.applyHighlightingToPhrase(fieldValue, entry.getValue());
                                if (!highlightedValue.equals(fieldValue)) {
                                    // Translate values for certain fields, keeping the highlighting
                                    String translatedValue = fieldValue;
                                    if (additionalMetadataTranslateFields != null && (additionalMetadataTranslateFields.contains(docFieldName)
                                            || additionalMetadataTranslateFields.contains(SearchHelper.adaptField(docFieldName, null)))) {
                                        translatedValue = ViewerResourceBundle.getTranslation(fieldValue, locale);
                                        highlightedValue = highlightedValue.replaceAll("(\\W)(" + Pattern.quote(fieldValue) + ")(\\W)",
                                                "$1" + translatedValue + "$3");
                                    }
                                    highlightedValue = SearchHelper.replaceHighlightingPlaceholders(highlightedValue);
                                    if (!sb.isEmpty()) {
                                        sb.append(", ");
                                    }
                                    if (additionalMetadataNoHighlightFields != null
                                            && additionalMetadataNoHighlightFields.contains(docFieldName)) {
                                        // No highlighting
                                        sb.append(translatedValue);
                                    } else {
                                        sb.append(highlightedValue);
                                    }
                                }
                            }
                            if (!sb.isEmpty()) {
                                String val = sb.toString();
                                if (!addedValues.contains(docFieldName + ":" + val)) {
                                    ret.add(new MetadataWrapper().setMetadata(new Metadata(iddoc, docFieldName, "", val))
                                            .setValuePair(new StringPair(ViewerResourceBundle.getTranslation(docFieldName, locale), val)));
                                    addedValues.add(docFieldName + ":" + val);
                                    addedFields.add(docFieldName);
                                }
                            }
                        } else {
                            for (String fieldValue : fieldValues) {
                                // Skip values that are equal to the hit label
                                if (StringUtils.isNotEmpty(searchHitLabel) && fieldValue.equals(searchHitLabel)) {
                                    continue;
                                }

                                String highlightedValue = null;

                                // Truncate snippet field values
                                if (additionalMetadataSnippetFields != null && additionalMetadataSnippetFields.contains(docFieldName)) {
                                    List<String> truncatedValues =
                                            SearchHelper.truncateFulltext(entry.getValue(), fieldValue,
                                                    DataManager.getInstance().getConfiguration().getFulltextFragmentLength(), false, false,
                                                    proximitySearchDistance);
                                    if (!truncatedValues.isEmpty()) {
                                        highlightedValue = "[...] " + truncatedValues.get(0).trim() + " [...]";
                                    }
                                }

                                if (highlightedValue == null) {
                                    highlightedValue = SearchHelper.applyHighlightingToPhrase(fieldValue, entry.getValue());
                                }
                                if (!highlightedValue.equals(fieldValue)) {
                                    // Translate values for certain fields, keeping the highlighting
                                    String translatedValue = fieldValue;
                                    if (additionalMetadataTranslateFields != null && (additionalMetadataTranslateFields.contains(entry.getKey())
                                            || additionalMetadataTranslateFields.contains(SearchHelper.adaptField(entry.getKey(), null)))) {
                                        translatedValue = ViewerResourceBundle.getTranslation(fieldValue, locale);
                                        highlightedValue = highlightedValue.replaceAll("(\\W)(" + Pattern.quote(fieldValue) + ")(\\W)",
                                                "$1" + translatedValue + "$3");
                                    }
                                    highlightedValue = SearchHelper.replaceHighlightingPlaceholders(highlightedValue);
                                    if (additionalMetadataNoHighlightFields != null
                                            && additionalMetadataNoHighlightFields.contains(docFieldName)) {
                                        // No highlighting
                                        if (!addedValues.contains(docFieldName + ":" + translatedValue)) {
                                            ret.add(new MetadataWrapper().setMetadata(new Metadata(iddoc, docFieldName, "",
                                                    translatedValue))
                                                    .setValuePair(
                                                            new StringPair(ViewerResourceBundle.getTranslation(docFieldName, locale),
                                                                    translatedValue)));
                                            addedValues.add(docFieldName + ":" + translatedValue);
                                            addedFields.add(docFieldName);
                                        }
                                    } else {
                                        if (!addedValues.contains(docFieldName + ":" + highlightedValue)) {
                                            ret.add(new MetadataWrapper().setMetadata(new Metadata(iddoc, docFieldName, "", highlightedValue))
                                                    .setValuePair(
                                                            new StringPair(ViewerResourceBundle.getTranslation(docFieldName, locale),
                                                                    highlightedValue)));
                                            addedValues.add(docFieldName + ":" + highlightedValue);
                                            addedFields.add(docFieldName);
                                        }
                                    }
                                }
                            }
                        }
                    }
                    break;
                default:
                    // Skip fields that are already in the list
                    if (existingMetadataFields.contains(entry.getKey())) {
                        continue;
                    }
                    // Skip fields already contributed by another term entry (e.g. the DEFAULT aggregate branch)
                    if (addedFields.contains(entry.getKey())) {
                        continue;
                    }

                    // Look up the exact field name in the Solr doc and add its values that contain any of the terms for that field
                    if (availableMetadata.containsKey(entry.getKey())) {
                        List<String> fieldValues = availableMetadata.get(entry.getKey());
                        if (additionalMetadataOneLineFields != null && additionalMetadataOneLineFields.contains(entry.getKey())) {
                            // All values into a single field value
                            StringBuilder sb = new StringBuilder();
                            for (String fieldValue : fieldValues) {
                                String highlightedValue = SearchHelper.applyHighlightingToPhrase(fieldValue, entry.getValue());
                                if (!highlightedValue.equals(fieldValue)) {
                                    // Translate values for certain fields, keeping the highlighting
                                    String translatedValue = fieldValue;
                                    if (additionalMetadataTranslateFields != null && (additionalMetadataTranslateFields.contains(entry.getKey())
                                            || additionalMetadataTranslateFields.contains(SearchHelper.adaptField(entry.getKey(), null)))) {
                                        translatedValue = ViewerResourceBundle.getTranslation(fieldValue, locale);
                                        highlightedValue = highlightedValue.replaceAll("(\\W)(" + Pattern.quote(fieldValue) + ")(\\W)",
                                                "$1" + translatedValue + "$3");
                                    }
                                    highlightedValue = SearchHelper.replaceHighlightingPlaceholders(highlightedValue);
                                    if (!sb.isEmpty()) {
                                        sb.append(", ");
                                    }
                                    if (additionalMetadataNoHighlightFields != null
                                            && additionalMetadataNoHighlightFields.contains(entry.getKey())) {
                                        // No highlighting
                                        sb.append(translatedValue);
                                    } else {
                                        sb.append(highlightedValue);
                                    }
                                }
                            }
                            if (!sb.isEmpty()) {
                                String val = sb.toString();
                                if (!addedValues.contains(entry.getKey() + ":" + val)) {
                                    ret.add(new MetadataWrapper()
                                            .setMetadata(new Metadata(iddoc, entry.getKey(), "", val))
                                            .setValuePair(new StringPair(ViewerResourceBundle.getTranslation(entry.getKey(), locale), val)));
                                    addedValues.add(entry.getKey() + ":" + val);
                                    addedFields.add(entry.getKey());
                                }
                            }
                        } else {
                            for (String fieldValue : fieldValues) {
                                String highlightedValue = null;

                                // Truncate snippet field values
                                if (additionalMetadataSnippetFields != null && additionalMetadataSnippetFields.contains(entry.getKey())) {
                                    List<String> truncatedValues =
                                            SearchHelper.truncateFulltext(entry.getValue(), fieldValue,
                                                    DataManager.getInstance().getConfiguration().getFulltextFragmentLength(), false, false,
                                                    proximitySearchDistance);
                                    if (!truncatedValues.isEmpty()) {
                                        highlightedValue = truncatedValues.get(0).trim();
                                    }
                                }

                                if (highlightedValue == null) {
                                    highlightedValue = SearchHelper.applyHighlightingToPhrase(fieldValue, entry.getValue());
                                }
                                if (!highlightedValue.equals(fieldValue)) {
                                    // Translate values for certain fields, keeping the highlighting
                                    String translatedValue = fieldValue;
                                    if (additionalMetadataTranslateFields != null && (additionalMetadataTranslateFields.contains(entry.getKey())
                                            || additionalMetadataTranslateFields.contains(SearchHelper.adaptField(entry.getKey(), null)))) {
                                        translatedValue = ViewerResourceBundle.getTranslation(fieldValue, locale);
                                        highlightedValue = highlightedValue.replaceAll("(\\W)(" + Pattern.quote(fieldValue) + ")(\\W)",
                                                "$1" + translatedValue + "$3");
                                    }
                                    highlightedValue = SearchHelper.replaceHighlightingPlaceholders(highlightedValue);
                                    if (additionalMetadataNoHighlightFields != null
                                            && additionalMetadataNoHighlightFields.contains(entry.getKey())) {
                                        // No highlighting
                                        if (!addedValues.contains(entry.getKey() + ":" + translatedValue)) {
                                            ret.add(new MetadataWrapper().setMetadata(new Metadata(iddoc, entry.getKey(), "", translatedValue))
                                                    .setValuePair(
                                                            new StringPair(ViewerResourceBundle.getTranslation(entry.getKey(), locale),
                                                                    translatedValue)));
                                            addedValues.add(entry.getKey() + ":" + translatedValue);
                                            addedFields.add(entry.getKey());
                                        }
                                    } else {
                                        if (!addedValues.contains(entry.getKey() + ":" + highlightedValue)) {
                                            ret.add(new MetadataWrapper().setMetadata(new Metadata(iddoc, entry.getKey(), "", highlightedValue))
                                                    .setValuePair(
                                                            new StringPair(ViewerResourceBundle.getTranslation(entry.getKey(), locale),
                                                                    highlightedValue)));
                                            addedValues.add(entry.getKey() + ":" + highlightedValue);
                                            addedFields.add(entry.getKey());
                                        }
                                    }
                                }
                            }
                        }
                    }
                    break;
            }
        }

        return ret;
    }

    
    public Set<String> getAdditionalMetadataIgnoreFields() {
        return additionalMetadataIgnoreFields;
    }

    
    public Set<String> getAdditionalMetadataTranslateFields() {
        return additionalMetadataTranslateFields;
    }

    
    public Set<String> getAdditionalMetadataOneLineFields() {
        return

        additionalMetadataOneLineFields;
    }

    
    public Set<String> getAdditionalMetadataSnippetFields() {
        return additionalMetadataSnippetFields;
    }

    
    public Set<String> getAdditionalMetadataNoHighlightFields() {
        return additionalMetadataNoHighlightFields;
    }
}