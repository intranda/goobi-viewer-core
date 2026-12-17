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
package io.goobi.viewer.model.iiif.presentation.v3.builder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.search.CollectionResult;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Responsible for retrieving data from Index to build any IIIF resources.
 *
 * @author Florian Alpers
 */
public class DataRetriever {

    private static final Logger logger = LogManager.getLogger(DataRetriever.class);

    /**
     * Required field to create manifest stubs for works in collection.
     */
    public static final String[] CONTAINED_WORKS_QUERY_FIELDS =
            { SolrConstants.PI, SolrConstants.ISANCHOR, SolrConstants.ISWORK, SolrConstants.LABEL, SolrConstants.TITLE, SolrConstants.DOCSTRCT,
                    SolrConstants.IDDOC };

    /**
     * Required fields to create manifests with structure.
     */
    public static final String[] REQUIRED_SOLR_FIELDS = { SolrConstants.IDDOC, SolrConstants.PI, SolrConstants.TITLE, SolrConstants.PI_TOPSTRUCT,
            SolrConstants.MIMETYPE, SolrConstants.THUMBNAIL, SolrConstants.DOCSTRCT, SolrConstants.DOCTYPE, SolrConstants.METADATATYPE,
            SolrConstants.FILENAME_TEI, SolrConstants.FILENAME_WEBM, SolrConstants.PI_PARENT, SolrConstants.PI_ANCHOR, SolrConstants.LOGID,
            SolrConstants.ISWORK, SolrConstants.ISANCHOR, SolrConstants.CURRENTNO, SolrConstants.CURRENTNOSORT,
            SolrConstants.LOGID, SolrConstants.THUMBPAGENO, SolrConstants.IDDOC_PARENT, SolrConstants.IDDOC_TOPSTRUCT, SolrConstants.NUMPAGES,
            SolrConstants.DATAREPOSITORY, SolrConstants.SOURCEDOCFORMAT, SolrConstants.BOOL_IMAGEAVAILABLE };

    /**
     * Queries all DocStructs which have the given PI as PI_TOPSTRUCT or anchor (or are the anchor themselves). Works are sorted by a
     * {@link io.goobi.viewer.model.iiif.presentation.v2.builder.StructElementComparator} If no hits are found, an empty list is returned
     *
     * @param pi persistent identifier of the record to retrieve
     * @return A list of all docstructs with the given pi or children thereof. An empty list if no hits are found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public List<StructElement> getDocumentWithChildren(String pi) throws PresentationException, IndexUnreachableException {
        String anchorQuery = "(ISWORK:* AND PI_PARENT:" + pi + ") OR (ISANCHOR:* AND PI:" + pi + ")";
        String workQuery = "PI_TOPSTRUCT:" + pi + " AND DOCTYPE:DOCSTRCT";
        String query = "(" + anchorQuery + ") OR (" + workQuery + ")";
        List<String> displayFields = new ArrayList<>(addLanguageFields(getSolrFieldList(), ViewerResourceBundle.getAllLocales()));

        // handle metadata fields from events
        Map<String, List<String>> eventFields = getEventFields();
        if (!eventFields.isEmpty()) {
            String eventQuery = "PI_TOPSTRUCT:" + pi + " AND DOCTYPE:EVENT";
            query += " OR (" + eventQuery + ")";
            displayFields.addAll(eventFields.values().stream().flatMap(Collection::stream).toList());
            displayFields.add(SolrConstants.EVENTTYPE);
        }

        List<SolrDocument> docs = IndexAccess.filtered().getDocs(query, null);
        List<StructElement> eles = new ArrayList<>();
        List<SolrDocument> events = new ArrayList<>();
        if (docs != null) {
            for (SolrDocument doc : docs) {
                if ("EVENT".equals(doc.get(SolrConstants.DOCTYPE))) {
                    events.add(doc);
                } else {
                    StructElement ele = createStructElement(doc);
                    if (ele == null) {
                        continue;
                    }
                    eles.add(ele);
                    try {
                        Integer pageNo = (Integer) doc.getFieldValue(SolrConstants.THUMBPAGENO);
                        ele.setImageNumber(pageNo);
                        // Integer numPages = (Integer) doc.getFieldValue(SolrConstants.NUMPAGES);
                    } catch (NullPointerException | ClassCastException e) {
                        ele.setImageNumber(1);
                    }
                }
            }
        }
        Collections.sort(eles, new StructElementComparator());
        addEventMetadataToWorkElement(eles, events);
        return eles;
    }

    /**
     * Get all top level collections (i.e. those without splitting-char) along with the number of contained works and direct children
     *
     * @param solrField Solr field used to store the collection hierarchy
     * @return List<CollectionResult> (immutable!)
     * @throws IndexUnreachableException if the index cannot be reached
     * @should get top collections
     */
    public List<CollectionResult> getTopLevelCollections(String solrField) throws IndexUnreachableException {
        String splittingChar = DataManager.getInstance().getConfiguration().getCollectionSplittingChar(solrField);
        Map<String, CollectionResult> result = SearchHelper.findAllCollectionsFromField(solrField, null, null, true, true, splittingChar);
        return result.values()
                .stream()
                .filter(c -> !c.getName().contains(splittingChar))
                .sorted((c1, c2) -> c1.getName().compareTo(c2.getName()))
                .peek(c -> c.setChildCount(getChildCount(c.getName(), splittingChar, result.keySet())))
                .toList();
    }

    /**
     * Gets all collections which are direct children of the given collection along with the number of contained works and direct children.
     *
     * @param solrField Solr field used to store the collection hierarchy
     * @param collectionName name of the parent collection whose children to retrieve
     * @return List<CollectionResult> (immutable!)
     * @throws IndexUnreachableException if the index cannot be reached
     * @should return non empty collection for given input
     */
    public List<CollectionResult> getChildCollections(String solrField, String collectionName) throws IndexUnreachableException {
        String splittingChar = DataManager.getInstance().getConfiguration().getCollectionSplittingChar(solrField);
        String filterQuery = "+{field}:{collection}{splittingChar}*"
                .replace("{field}", solrField)
                .replace("{collection}", collectionName)
                .replace("{splittingChar}", splittingChar);
        Map<String, CollectionResult> result = SearchHelper.findAllCollectionsFromField(solrField, null, filterQuery, true, true, splittingChar);
        String regex = Pattern.quote(collectionName) + "[{}][^{}]+$".replace("{}", splittingChar);
        return result.values()
                .stream()
                .filter(c -> c.getName().matches(regex))
                .sorted((c1, c2) -> c1.getName().compareTo(c2.getName()))
                .peek(c -> c.setChildCount(getChildCount(c.getName(), splittingChar, result.keySet())))
                .toList();
    }

    /**
     * Gets all records directly belonging to the given collection, only the fields in {@link #CONTAINED_WORKS_QUERY_FIELDS} are returned.
     *
     * @param solrField Solr field used to store the collection hierarchy
     * @param collectionName name of the collection whose records to retrieve
     * @return List<StructElement> (immutable!)
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @should return non empty collection for given input
     */
    public List<StructElement> getContainedRecords(String solrField, String collectionName) throws IndexUnreachableException, PresentationException {
        String query = "+{field}:{collection} +(ISWORK:* ISANCHOR:*)".replace("{field}", solrField).replace("{collection}", collectionName);
        List<String> displayFields =
                new ArrayList<>(addLanguageFields(Arrays.asList(CONTAINED_WORKS_QUERY_FIELDS), ViewerResourceBundle.getAllLocales()));

        List<SolrDocument> docs = IndexAccess.filtered().getDocs(query + SearchHelper.getScopeSuffixes(false, true, true), displayFields);
        if (docs == null) {
            return Collections.emptyList();
        }

        return docs.stream().map(doc -> createStructElement(doc)).filter(Objects::nonNull).toList();
    }

    public long countContainedRecords(String solrField, String collectionName) throws IndexUnreachableException, PresentationException {
        String query = "+{field}:{collection} +(ISWORK:* ISANCHOR:*)".replace("{field}", solrField).replace("{collection}", collectionName);
        return IndexAccess.filtered().getHitCount(query + SearchHelper.getScopeSuffixes(false, true, true));
    }

    /**
     *
     * @param doc Solr document from which to construct the element
     * @return Constructed {@link StructElement}
     */
    private static StructElement createStructElement(SolrDocument doc) {
        try {
            return new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
        } catch (NumberFormatException | IndexUnreachableException e) {
            logger.error(e.toString());
            return null;
        }
    }

    /**
     * @param collection name of the collection whose direct children to count
     * @param splittingChar character used to separate hierarchy levels in collection names
     * @param allCollections set of all known collection names to search within
     * @return Child count
     */
    private static long getChildCount(String collection, String splittingChar, Set<String> allCollections) {
        String regex = collection + "[{}][^{}]+$".replace("{}", splittingChar);
        return allCollections.stream().filter(c -> c.matches(regex)).count();
    }

    /**
     * Adds all metadata from the given events to the first work document contained in eles. All metadata will be attached twice, once in the form
     * "/[fieldName]" and once in the form "[eventType]/[fieldName]"
     *
     * @param eles The list of StructElements from which to select the first work document. All metadata are attached to this document
     * @param events The list of event SolrDocuments from which to take the metadata
     */
    protected void addEventMetadataToWorkElement(List<StructElement> eles, List<SolrDocument> events) {
        Optional<StructElement> mainO = eles.stream().filter(ele -> ele.isWork()).findFirst();
        if (mainO.isPresent()) {
            StructElement main = mainO.get();
            for (SolrDocument event : events) {
                String eventType = event.getFieldValue(SolrConstants.EVENTTYPE).toString();
                Map<String, List<String>> mds = main.getMetadataFields();
                for (String eventField : event.getFieldNames()) {
                    Collection<Object> fieldValues = event.getFieldValues(eventField);
                    List<String> fieldValueList = fieldValues.stream().map(SolrTools::getAsString).collect(Collectors.toList());
                    // add the event field twice to the md-list: Once for unspecified event type and
                    // once for the specific event type
                    mds.put("/" + eventField, fieldValueList);
                    mds.put(eventType + "/" + eventField, fieldValueList);
                }
            }
        }
    }

    /**
     * getEventFields.
     *
     * @return a map of event type names to their associated Solr field names, as configured for IIIF
     */
    protected Map<String, List<String>> getEventFields() {
        List<String> eventStrings = DataManager.getInstance().getConfiguration().getIIIFEventFields();
        Map<String, List<String>> events = new HashMap<>();
        for (String string : eventStrings) {
            String event;
            String field;
            int separatorIndex = string.indexOf("/");
            if (separatorIndex > -1) {
                event = string.substring(0, separatorIndex);
                field = string.substring(separatorIndex + 1);
            } else {
                event = "";
                field = string;
            }
            List<String> eventFields = events.computeIfAbsent(event, k -> new ArrayList<>());
            eventFields.add(field);
        }
        return events;
    }

    /**
     * getDocument.
     *
     * @param pi persistent identifier of the record to retrieve
     * @return the StructElement for the given PI, or null if the document was not found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public StructElement getDocument(String pi) throws PresentationException, IndexUnreachableException {
        // logger.trace("getDocument: {}", pi); //NOSONAR Debug
        String query = "PI:" + pi;
        // List<String> displayFields = addLanguageFields(getSolrFieldList(), ViewerResourceBundle.getAllLocales());
        // Access to the record is checked by the caller (IIIF presentation request filter or the privilege of the requested resource)
        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getFirstDoc(query, null);
        if (doc != null) {
            StructElement ele = createStructElement(doc);
            if (ele != null) {
                ele.setImageNumber(1);
                return ele;
            }
        }
        return null;
    }

    /**
     * get a solr document
     * 
     * @param pi persistent identifier of the record
     * @param fieldList fields to return
     * @return the record's Solr document, or null if none was found
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public SolrDocument getSolrDocument(String pi, List<String> fieldList) throws PresentationException, IndexUnreachableException {
        String query = "PI:" + pi;
        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getFirstDoc(query, fieldList);
        return doc;
    }

    /**
     * getSolrFieldList.
     *
     * @return a list of Solr field names required for IIIF presentation data retrieval
     */
    public List<String> getSolrFieldList() {
        Set<String> fields = new HashSet<>(DataManager.getInstance().getConfiguration().getIIIFMetadataFields());
        fields.addAll(Arrays.asList(REQUIRED_SOLR_FIELDS));
        String navDateField = DataManager.getInstance().getConfiguration().getIIIFNavDateField();
        if (StringUtils.isNotBlank(navDateField)) {
            fields.add(navDateField);
        }
        fields.addAll(DataManager.getInstance().getConfiguration().getIIIFMetadataFields());
        fields.addAll(DataManager.getInstance().getConfiguration().getIIIFDescriptionFields());
        fields.addAll(DataManager.getInstance().getConfiguration().getIIIFLabelFields());

        return new ArrayList<>(fields);
    }

    /**
     * @param displayFields base list of Solr field names to expand with language variants
     * @param locales locales for which to add language-specific field variants
     * @return List<String> (immutable!)
     */
    protected static List<String> addLanguageFields(List<String> displayFields, List<Locale> locales) {
        return displayFields.stream().flatMap(field -> getLanguageFields(field, locales, true).stream()).toList();
    }

    /**
     *
     * @param field base Solr field name to expand
     * @param locales locales for which to generate language-specific variants
     * @param includeSelf whether to include the base field name itself in the result
     * @return List<String>
     */
    private static List<String> getLanguageFields(String field, List<Locale> locales, boolean includeSelf) {
        List<String> fields = new ArrayList<>();
        if (includeSelf) {
            fields.add(field);
        }
        fields.addAll(locales.stream()
                .map(Locale::getLanguage)
                .map(String::toUpperCase)
                .map(string -> field.concat("_LANG_").concat(string))
                .collect(Collectors.toList()));
        return fields;
    }
}
