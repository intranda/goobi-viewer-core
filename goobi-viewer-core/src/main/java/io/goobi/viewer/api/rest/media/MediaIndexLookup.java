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
package io.goobi.viewer.api.rest.media;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrQuery.ORDER;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.access.IndexAccess;

/**
 * Looks up client requested media file names in the Solr index by exact term.
 *
 * <p>Client values never become part of a query string. They are passed as separate request parameters and only referenced by name
 * (<code>v=$fn</code>) from <code>{!term}</code> and <code>{!prefix}</code> local params, which take the referenced value literally without
 * parsing it. Every hit is additionally compared in Java against the requested value.
 *
 * <p>The main query and every filter query that refers to a client value carry <code>cache=false</code>, so that arbitrary client values
 * cannot fill the Solr filter and query result caches.
 */
public class MediaIndexLookup {

    private static final Logger logger = LogManager.getLogger(MediaIndexLookup.class);

    /** Maximum number of index documents that may list one requested file; more hits are treated as no match. */
    static final int MAX_HITS = 1000;
    /** Maximum number of pages whose file name starts with a requested base name that are examined. */
    static final int BASE_NAME_MAX_HITS = 100;
    /** Maximum number of documents of one record that are examined for file names; more are treated as incomplete. */
    static final int RECORD_FILES_MAX_HITS = 10000;

    /** Main query of every lookup; not cached because the filters carry client values. */
    static final String MAIN_QUERY = "{!cache=false}*:*";

    private static final String PARAM_PI = "pi";
    private static final String PARAM_FILE_NAME = "fn";
    private static final String PARAM_ALTO_NAME = "altofn";
    private static final String PARAM_GROUP_THUMBNAIL = "gthumb";
    private static final String PARAM_BASE_NAME = "bn";
    private static final String PARAM_GROUP_THUMBNAIL_PREFIX = "gthumbp";
    private static final String PARAM_ORDER = "order";
    private static final String PARAM_LOGID = "logid";
    private static final String PLAINTEXT_EXTENSION = ".txt";
    private static final String ALTO_EXTENSION = ".xml";
    private static final String PATH_SEPARATORS = "/\\";

    private final IndexAccess index;

    /**
     * Creates a new MediaIndexLookup instance.
     *
     * @param index the index access to query; callers decide access to the found files themselves
     */
    public MediaIndexLookup(IndexAccess index) {
        this.index = index;
    }

    /**
     * Finds the index documents that list the given file of the given record.
     *
     * <p>A document counts only if one of the file name fields of <code>kind</code> contains <code>canonicalName</code> exactly. Records
     * indexed before the indexer wrote {@link SolrConstants#FILENAME_ALTO_SHORT} and {@link SolrConstants#FILENAME_FULLTEXT_SHORT} list ALTO
     * and plain text files only in {@link SolrConstants#FILENAME_ALTO} and {@link SolrConstants#FILENAME_FULLTEXT}, as
     * <code>&lt;folder&gt;/&lt;pi&gt;/&lt;name&gt;</code>; for these kinds, that value for each folder of the kind counts as well. In addition:
     * <ul>
     * <li>for {@link MediaFileKind#PAGE_IMAGE}, a {@link DocType#GROUP} document whose {@link SolrConstants#THUMBNAIL} is
     * <code>pi/canonicalName</code> (group image in the media folder of the record);</li>
     * <li>for {@link MediaFileKind#PAGE_IMAGE} thumbnail requests, the work document of the record if its {@link SolrConstants#THUMBNAIL} is
     * <code>canonicalName</code>;</li>
     * <li>for {@link MediaFileKind#PLAINTEXT}, the indexer does not list plain text files of pages that have ALTO. If no plain text field
     * matches, the pages that list (see {@link #listsAlto(SolrDocument, String, String)}) the base name of the requested <code>.txt</code> file plus
     * <code>.xml</code>, or the requested <code>.xml</code> file itself (the viewer links the plain text of pages without plain text file by
     * their ALTO name), are returned; the {@link IndexMatch#indexedName()} is the requested name then.</li>
     * </ul>
     * All documents of the result are relevant for the access check. Everything is fetched with a single Solr request.
     *
     * @param pi record identifier
     * @param kind kind of the requested file; must be indexed
     * @param canonicalName canonical single segment file name
     * @param thumbnailRequest true if the file is requested as a thumbnail
     * @return the matching documents; empty if no document lists the file or if more than {@link #MAX_HITS} documents were found
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     * @should match exact name for every real world character
     * @should not match name of other record
     * @should not be injectable
     * @should pass client values only as value parameters
     * @should not accept wildcard pi
     * @should not use thumbnail field for image request
     * @should use work thumbnail for thumbnail request
     * @should use group thumbnail for image and thumbnail requests
     * @should not use group thumbnail of other record
     * @should require exact name for audio
     * @should match alto by exact name
     * @should match alto path of record without short file name fields
     * @should match plain text path of record without short file name fields
     * @should fall back to alto path for plain text of record without short file name fields
     * @should not match path of other folder or record
     * @should fall back to alto name for plain text
     * @should match plain text requested by alto name
     * @should match download resource
     * @should throw illegal argument exception for non indexed kind
     * @should return empty if blank pi or name
     * @should return empty if pi or name contains path separator
     * @should return empty if more than max hits
     */
    public Optional<IndexMatch> find(String pi, MediaFileKind kind, String canonicalName, boolean thumbnailRequest)
            throws IndexUnreachableException, PresentationException {
        if (!kind.indexed()) {
            throw new IllegalArgumentException("Files of kind " + kind + " are not listed in the index");
        }
        if (StringUtils.isBlank(pi) || StringUtils.isBlank(canonicalName) || StringUtils.containsAny(pi, PATH_SEPARATORS)
                || StringUtils.containsAny(canonicalName, PATH_SEPARATORS)) {
            return Optional.empty();
        }

        boolean imageKind = kind == MediaFileKind.PAGE_IMAGE;
        boolean workThumbnail = imageKind && thumbnailRequest;
        String altoName = kind == MediaFileKind.PLAINTEXT ? altoNameForPlainText(canonicalName) : null;
        String groupThumbnailValue = pi + "/" + canonicalName;

        SolrQuery query = new SolrQuery(MAIN_QUERY);
        List<String> recordClauses = new ArrayList<>();
        int i = 0;
        for (String field : kind.indexFields()) {
            i++;
            query.set("f" + i, termQuery(field, PARAM_FILE_NAME));
            recordClauses.add("$f" + i);
        }
        String pathField = pathField(kind);
        List<String> pathValues = pathField != null ? pathValues(kind, pi, canonicalName) : List.of();
        addTermClauses(query, recordClauses, "pf", pathField, pathValues);
        if (altoName != null) {
            query.set("alto", termQuery(SolrConstants.FILENAME_ALTO_SHORT, PARAM_ALTO_NAME));
            recordClauses.add("$alto");
            query.set(PARAM_ALTO_NAME, altoName);
            addTermClauses(query, recordClauses, "apf", SolrConstants.FILENAME_ALTO, pathValues(MediaFileKind.ALTO, pi, altoName));
        }
        if (workThumbnail) {
            query.set("wthumb", "+" + termQuery(SolrConstants.PI, PARAM_PI) + " +" + termQuery(SolrConstants.THUMBNAIL, PARAM_FILE_NAME));
            recordClauses.add("$wthumb");
        }
        if (imageKind) {
            // The group document has its own PI_TOPSTRUCT, so the record filter becomes one branch of a disjunction
            query.set("files", boolQuery("should", recordClauses));
            query.set("pif", termQuery(SolrConstants.PI_TOPSTRUCT, PARAM_PI));
            query.set("rec", boolQuery("filter", List.of("$pif", "$files")));
            query.set("grp", "+{!term f=" + SolrConstants.DOCTYPE + " v=" + DocType.GROUP.name() + "} +"
                    + termQuery(SolrConstants.THUMBNAIL, PARAM_GROUP_THUMBNAIL));
            query.set(PARAM_GROUP_THUMBNAIL, groupThumbnailValue);
            query.addFilterQuery(uncached(boolQuery("should", List.of("$rec", "$grp"))));
        } else {
            query.addFilterQuery(uncached(termQuery(SolrConstants.PI_TOPSTRUCT, PARAM_PI)));
            query.addFilterQuery(uncached(boolQuery("should", recordClauses)));
        }
        query.set(PARAM_PI, pi);
        query.set(PARAM_FILE_NAME, canonicalName);
        query.setRows(MAX_HITS + 1);
        query.setFields(fieldList(kind).toArray(String[]::new));

        SolrDocumentList hits = index.searchWithLocalParams(query);
        if (hits.getNumFound() > MAX_HITS) {
            logger.warn("Media file lookup for a {} name of length {} found {} index documents, more than the allowed {}; treated as no match.",
                    kind, canonicalName.length(), hits.getNumFound(), MAX_HITS);
            return Optional.empty();
        }

        List<SolrDocument> fileDocs = new ArrayList<>();
        List<SolrDocument> altoDocs = new ArrayList<>();
        for (SolrDocument doc : hits) {
            boolean ownRecord = pi.equals(doc.getFirstValue(SolrConstants.PI_TOPSTRUCT));
            if (ownRecord && (kind.indexFields().stream().anyMatch(field -> hasValue(doc, field, canonicalName))
                    || pathValues.stream().anyMatch(value -> hasValue(doc, pathField, value))
                    || workThumbnail && pi.equals(doc.getFirstValue(SolrConstants.PI)) && hasValue(doc, SolrConstants.THUMBNAIL, canonicalName))) {
                fileDocs.add(doc);
            } else if (ownRecord && altoName != null && listsAlto(doc, pi, altoName)) {
                altoDocs.add(doc);
            } else if (imageKind && DocType.GROUP.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))
                    && hasValue(doc, SolrConstants.THUMBNAIL, groupThumbnailValue)) {
                fileDocs.add(doc);
            }
        }
        if (fileDocs.isEmpty()) {
            fileDocs = altoDocs;
        }
        if (fileDocs.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new IndexMatch(canonicalName, List.copyOf(fileDocs)));
    }

    /**
     * Returns the file name of the page with the given order.
     *
     * @param pi record identifier
     * @param order page order
     * @return the file name of the page; empty if the record has no such page
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     * @should return name of page
     * @should pass client values only as value parameters
     */
    public Optional<String> findFileNameByOrder(String pi, int order) throws IndexUnreachableException, PresentationException {
        if (StringUtils.isBlank(pi)) {
            return Optional.empty();
        }
        SolrQuery query = pageQuery(pi);
        query.addFilterQuery(uncached(termQuery(SolrConstants.ORDER, PARAM_ORDER)));
        query.set(PARAM_ORDER, Integer.toString(order));
        query.setRows(1);

        for (SolrDocument doc : index.searchWithLocalParams(query)) {
            if (pi.equals(doc.getFirstValue(SolrConstants.PI_TOPSTRUCT)) && doc.getFirstValue(SolrConstants.FILENAME) instanceof String name) {
                return Optional.of(name);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the file name of the first page whose file name without extension is the given base name.
     *
     * <p>The base name is everything before the last dot of the file name.
     *
     * @param pi record identifier
     * @param baseName file name without extension
     * @return the file name of the page; empty if no page has a file with that base name
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     * @should return name of page with exact base name
     * @should not be injectable
     * @should pass client values only as value parameters
     */
    public Optional<String> findFileNameByBaseName(String pi, String baseName) throws IndexUnreachableException, PresentationException {
        if (StringUtils.isBlank(pi) || StringUtils.isEmpty(baseName)) {
            return Optional.empty();
        }
        SolrQuery query = pageQuery(pi);
        query.addFilterQuery(uncached("{!prefix f=" + SolrConstants.FILENAME + " v=$" + PARAM_BASE_NAME + "}"));
        query.set(PARAM_BASE_NAME, baseName + ".");
        query.addSort(SolrConstants.ORDER, ORDER.asc);
        query.setRows(BASE_NAME_MAX_HITS);

        SolrDocumentList hits = index.searchWithLocalParams(query);
        if (hits.getNumFound() > BASE_NAME_MAX_HITS) {
            logger.warn("Base name lookup of length {} found {} pages, only the first {} are examined.", baseName.length(), hits.getNumFound(),
                    BASE_NAME_MAX_HITS);
        }
        for (SolrDocument doc : hits) {
            if (pi.equals(doc.getFirstValue(SolrConstants.PI_TOPSTRUCT)) && doc.getFirstValue(SolrConstants.FILENAME) instanceof String name
                    && baseName.equals(FilenameUtils.getBaseName(name))) {
                return Optional.of(name);
            }
        }
        return Optional.empty();
    }

    /**
     * Checks whether the record has a structure element with the given logical identifier.
     *
     * @param pi record identifier
     * @param logId logical identifier of the structure element
     * @return true if a structure element of the record has exactly this identifier
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     * @should find structure element of record
     * @should not find structure element of other record or unknown id
     * @should pass client values only as value parameters
     */
    public boolean hasStructureElement(String pi, String logId) throws IndexUnreachableException, PresentationException {
        if (StringUtils.isAnyBlank(pi, logId)) {
            return false;
        }
        SolrQuery query = new SolrQuery(MAIN_QUERY);
        query.addFilterQuery(uncached(termQuery(SolrConstants.PI_TOPSTRUCT, PARAM_PI)));
        query.addFilterQuery(uncached(termQuery(SolrConstants.LOGID, PARAM_LOGID)));
        query.addFilterQuery("{!term f=" + SolrConstants.DOCTYPE + " v=" + DocType.DOCSTRCT.name() + "}");
        query.set(PARAM_PI, pi);
        query.set(PARAM_LOGID, logId);
        query.setFields(SolrConstants.IDDOC, SolrConstants.PI_TOPSTRUCT, SolrConstants.LOGID);
        query.setRows(1);
        for (SolrDocument doc : index.searchWithLocalParams(query)) {
            if (pi.equals(doc.getFirstValue(SolrConstants.PI_TOPSTRUCT)) && logId.equals(doc.getFirstValue(SolrConstants.LOGID))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the first value of a field of the top document of a record, e.g. the name of a file the record has only once.
     *
     * @param pi record identifier
     * @param field name of a stored field of the top document
     * @return the first value as string; empty if the record has no value in the field
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects the query
     * @throws MediaFileNotFoundException if the record does not exist
     * @should return value of top document
     * @should pass client values only as value parameters
     */
    public Optional<String> findRecordFieldValue(String pi, String field) throws IndexUnreachableException, PresentationException {
        if (StringUtils.isBlank(pi)) {
            throw new MediaFileNotFoundException("Record not found");
        }
        SolrQuery query = new SolrQuery(MAIN_QUERY);
        query.addFilterQuery(uncached(termQuery(SolrConstants.PI, PARAM_PI)));
        query.set(PARAM_PI, pi);
        query.setFields(SolrConstants.IDDOC, SolrConstants.PI, field);
        query.setRows(1);
        for (SolrDocument doc : index.searchWithLocalParams(query)) {
            if (pi.equals(doc.getFirstValue(SolrConstants.PI))) {
                Object value = doc.getFirstValue(field);
                return value != null ? Optional.of(value.toString()) : Optional.empty();
            }
        }
        throw new MediaFileNotFoundException("Record not found");
    }

    /**
     * Returns the documents from which {@link #find(String, MediaFileKind, String, boolean)} can deliver files of the record: its pages and
     * download resources, its top document (work thumbnail) and the group documents whose thumbnail is a file of the record.
     *
     * <p>The documents carry {@link SolrConstants#IDDOC}, {@link SolrConstants#DOCTYPE}, {@link SolrConstants#THUMBNAIL} and every stored
     * <code>FILENAME*</code> field, including dynamic format fields.
     *
     * @param pi record identifier
     * @return the documents; empty if the list cannot be complete (blank identifier, identifier with a path separator, or more than
     *         {@link #RECORD_FILES_MAX_HITS} documents), so that callers fail closed instead of treating an incomplete list as complete
     * @throws IndexUnreachableException if the index cannot be reached or returns partial results
     * @throws PresentationException if the index rejects the query
     * @should return file documents and group thumbnail documents of the record
     * @should not return structure elements other than the top document
     * @should return empty if more than max hits
     * @should return empty for blank pi or pi with path separator
     * @should pass client values only as value parameters
     */
    public Optional<List<SolrDocument>> findRecordFileDocuments(String pi) throws IndexUnreachableException, PresentationException {
        if (StringUtils.isBlank(pi) || StringUtils.containsAny(pi, PATH_SEPARATORS)) {
            return Optional.empty();
        }
        String groupThumbnailPrefix = pi + "/";
        SolrQuery query = new SolrQuery(MAIN_QUERY);
        query.set("pif", termQuery(SolrConstants.PI_TOPSTRUCT, PARAM_PI));
        query.set("types", "{!terms f=" + SolrConstants.DOCTYPE + "}" + DocType.PAGE.name() + "," + DocType.DOWNLOAD_RESOURCE.name());
        query.set("files", boolQuery("filter", List.of("$pif", "$types")));
        query.set("top", termQuery(SolrConstants.PI, PARAM_PI));
        query.set("grp", "+{!term f=" + SolrConstants.DOCTYPE + " v=" + DocType.GROUP.name() + "} +{!prefix f=" + SolrConstants.THUMBNAIL
                + " v=$" + PARAM_GROUP_THUMBNAIL_PREFIX + "}");
        query.addFilterQuery(uncached(boolQuery("should", List.of("$files", "$top", "$grp"))));
        query.set(PARAM_PI, pi);
        query.set(PARAM_GROUP_THUMBNAIL_PREFIX, groupThumbnailPrefix);
        query.setRows(RECORD_FILES_MAX_HITS + 1);
        query.setFields(SolrConstants.IDDOC, SolrConstants.PI, SolrConstants.PI_TOPSTRUCT, SolrConstants.DOCTYPE, SolrConstants.THUMBNAIL,
                SolrConstants.FILENAME + "*");

        SolrDocumentList hits = index.searchWithLocalParams(query);
        if (hits.getNumFound() > RECORD_FILES_MAX_HITS) {
            logger.warn("Record file lookup found {} documents, more than the allowed {}; treated as incomplete.", hits.getNumFound(),
                    RECORD_FILES_MAX_HITS);
            return Optional.empty();
        }
        List<SolrDocument> ret = new ArrayList<>();
        for (SolrDocument doc : hits) {
            Object docType = doc.getFirstValue(SolrConstants.DOCTYPE);
            boolean fileDocument = pi.equals(doc.getFirstValue(SolrConstants.PI_TOPSTRUCT))
                    && (DocType.PAGE.name().equals(docType) || DocType.DOWNLOAD_RESOURCE.name().equals(docType));
            boolean groupThumbnail = DocType.GROUP.name().equals(docType) && doc.getFieldValues(SolrConstants.THUMBNAIL) != null
                    && doc.getFieldValues(SolrConstants.THUMBNAIL).stream().anyMatch(v -> v.toString().startsWith(groupThumbnailPrefix));
            if (fileDocument || pi.equals(doc.getFirstValue(SolrConstants.PI)) || groupThumbnail) {
                ret.add(doc);
            }
        }
        return Optional.of(ret);
    }

    private static SolrQuery pageQuery(String pi) {
        SolrQuery query = new SolrQuery(MAIN_QUERY);
        query.addFilterQuery(uncached(termQuery(SolrConstants.PI_TOPSTRUCT, PARAM_PI)));
        query.addFilterQuery("{!term f=" + SolrConstants.DOCTYPE + " v=" + DocType.PAGE.name() + "}");
        query.set(PARAM_PI, pi);
        query.setFields(SolrConstants.IDDOC, SolrConstants.PI_TOPSTRUCT, SolrConstants.ORDER, SolrConstants.FILENAME);
        return query;
    }

    /**
     * Returns the name of the ALTO file a plain text file is generated from.
     *
     * @param plainTextName requested plain text file name
     * @return <code>&lt;base name&gt;.xml</code> for a <code>.txt</code> name, the name itself for a <code>.xml</code> name; null otherwise
     */
    static String altoNameForPlainText(String plainTextName) {
        if (plainTextName.endsWith(ALTO_EXTENSION) && plainTextName.length() > ALTO_EXTENSION.length()) {
            return plainTextName;
        }
        if (!plainTextName.endsWith(PLAINTEXT_EXTENSION) || plainTextName.length() == PLAINTEXT_EXTENSION.length()) {
            return null;
        }
        return plainTextName.substring(0, plainTextName.length() - PLAINTEXT_EXTENSION.length()) + ALTO_EXTENSION;
    }

    /**
     * Adds <code>cache=false</code> to the local params of a top level filter query.
     *
     * @param localParamsQuery query starting with <code>{!type</code>
     * @return the query with <code>cache=false</code> as first local param after the type
     */
    private static String uncached(String localParamsQuery) {
        int typeEnd = localParamsQuery.indexOf(' ');
        return localParamsQuery.substring(0, typeEnd) + " cache=false" + localParamsQuery.substring(typeEnd);
    }

    private static String termQuery(String field, String param) {
        return "{!term f=" + field + " v=$" + param + "}";
    }

    private static String boolQuery(String occur, List<String> clauses) {
        StringJoiner joiner = new StringJoiner(" ", "{!bool ", "}");
        for (String clause : clauses) {
            joiner.add(occur + "=" + clause);
        }
        return joiner.toString();
    }

    /**
     * Checks whether the document lists the given ALTO file of the record, by its short name or, for records indexed without short file name
     * fields, by its path in one of the ALTO folders.
     *
     * @param doc index document; must have been fetched with {@link SolrConstants#FILENAME_ALTO_SHORT} and {@link SolrConstants#FILENAME_ALTO}
     * @param pi record identifier
     * @param altoName ALTO file name without folder
     * @return true if the document lists the file
     */
    static boolean listsAlto(SolrDocument doc, String pi, String altoName) {
        return hasValue(doc, SolrConstants.FILENAME_ALTO_SHORT, altoName)
                || pathValues(MediaFileKind.ALTO, pi, altoName).stream().anyMatch(value -> hasValue(doc, SolrConstants.FILENAME_ALTO, value));
    }

    /**
     * Returns the field that lists files of the kind as <code>&lt;folder&gt;/&lt;pi&gt;/&lt;name&gt;</code> in records indexed without short
     * file name fields.
     */
    private static String pathField(MediaFileKind kind) {
        return switch (kind) {
            case ALTO -> SolrConstants.FILENAME_ALTO;
            case PLAINTEXT -> SolrConstants.FILENAME_FULLTEXT;
            default -> null;
        };
    }

    private static List<String> pathValues(MediaFileKind kind, String pi, String name) {
        return kind.folderNames(DataManager.getInstance().getConfiguration())
                .stream()
                .filter(StringUtils::isNotBlank)
                .distinct()
                .map(folder -> folder + "/" + pi + "/" + name)
                .toList();
    }

    /**
     * Adds one term clause per value to the record clauses; the values are passed as separate request parameters.
     */
    private static void addTermClauses(SolrQuery query, List<String> recordClauses, String prefix, String field, List<String> values) {
        int i = 0;
        for (String value : values) {
            i++;
            query.set(prefix + i, termQuery(field, prefix + "v" + i));
            query.set(prefix + "v" + i, value);
            recordClauses.add("$" + prefix + i);
        }
    }

    private static boolean hasValue(SolrDocument doc, String field, String value) {
        Collection<Object> values = doc.getFieldValues(field);
        return values != null && values.stream().anyMatch(value::equals);
    }

    private static Set<String> fieldList(MediaFileKind kind) {
        Set<String> fields = new LinkedHashSet<>(List.of(SolrConstants.IDDOC, SolrConstants.PI, SolrConstants.PI_TOPSTRUCT, SolrConstants.DOCTYPE,
                SolrConstants.ACCESSCONDITION, SolrConstants.ORDER, SolrConstants.THUMBNAIL, SolrConstants.FILENAME_ALTO_SHORT,
                SolrConstants.FILENAME_ALTO, SolrConstants.MIMETYPE));
        fields.addAll(kind.indexFields());
        String pathField = pathField(kind);
        if (pathField != null) {
            fields.add(pathField);
        }
        return fields;
    }
}
