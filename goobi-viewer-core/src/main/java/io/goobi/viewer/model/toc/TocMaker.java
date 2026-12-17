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
package io.goobi.viewer.model.toc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.MultiLanguageMetadataValue;
import de.intranda.metadata.multilanguage.SimpleMetadataValue;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.metadata.MetadataParameter;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.MimeType;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Builds the table-of-contents tree for a digitized record by querying the Solr index and structure map.
 */
public final class TocMaker {

    private static final Logger logger = LogManager.getLogger(TocMaker.class);

    private static final String[] REQUIRED_FIELDS = { SolrConstants.CURRENTNO, SolrConstants.CURRENTNOSORT, SolrConstants.DATAREPOSITORY,
            SolrConstants.DOCSTRCT, SolrConstants.IDDOC, SolrConstants.IDDOC_PARENT, SolrConstants.ISANCHOR, SolrConstants.ISWORK,
            SolrConstants.LABEL, SolrConstants.LOGID, SolrConstants.MIMETYPE, SolrConstants.PI, SolrConstants.PI_TOPSTRUCT, SolrConstants.THUMBNAIL,
            SolrConstants.THUMBPAGENO, SolrConstants.THUMBPAGENOLABEL, SolrConstants.TITLE, SolrConstants.NUMPAGES };

    private static final int ANCHOR_THUMBNAIL_HEIGHT = 60;
    private static final int ANCHOR_THUMBNAIL_WIDTH = 50;

    private static Pattern patternVolumeLabel = Pattern.compile(StringTools.REGEX_BRACES);

    /** Private constructor. */
    private TocMaker() {
        //
    }

    /**
     * Returns a list of fields to be used as the field filter for Solr queries. The list consists of statically defined fields in REQUIRED_FIELDS and
     * any additional fields configured for the TOC label.
     *
     * @should return both static and configured fields
     * @param template docstruct type name used to look up the label configuration
     * @return a list of Solr field names to fetch for TOC generation
     */
    protected static List<String> getSolrFieldsToFetch(String template) {
        logger.trace("getSolrFieldsToFetch: {}", template);
        Set<String> ret = new HashSet<>(Arrays.asList(REQUIRED_FIELDS));

        List<Metadata> metadataList = DataManager.getInstance().getConfiguration().getTocLabelConfiguration(template);
        if (metadataList != null && !metadataList.isEmpty()) {
            for (MetadataParameter param : metadataList.get(0).getParams()) {
                if (StringUtils.isNotEmpty(param.getKey())) {
                    ret.add(param.getKey());
                    // Add language-specific field variants for all configured UI locales
                    for (java.util.Locale locale : ViewerResourceBundle.getAllLocales()) {
                        ret.add(param.getKey() + "_LANG_" + locale.getLanguage().toUpperCase());
                    }
                }
            }
        }
        // Add ancestor identifier fields to the required fields list
        List<String> ancestorFields = DataManager.getInstance().getConfiguration().getAncestorIdentifierFields();
        if (ancestorFields != null) {
            ret.addAll(ancestorFields);
        }

        return new ArrayList<>(ret);
    }

    /**
     * Generates the TOC.
     *
     * @param toc The TOC object (only required to set the number of volumes for anchor TOCs.
     * @param structElement struct element representing the record to generate the TOC for
     * @param addAllSiblings If true and <code>structElement</code> has a parent, other siblings will be listed as well and can be navigated.
     * @param mimeType Mime type determines the target URL of the TOC element.
     * @param tocCurrentPage Current page of a paginated TOC.
     * @param hitsPerPage Hits per page of a paginated TOC.
     * @should return anchor element followed by all volume elements when siblings excluded
     * @should return anchor plus all child volumes when generating anchor TOC
     * @should return different volume subsets per page when anchor TOC is paginated
     * @should throw IllegalArgumentException if structElement is null
     * @should throw IllegalArgumentException if toc is null
     * @should render unique PIs that match the existing anchor structure invariant
     * @should include loaded volume and its structure when anchor is calendar eligible
     * @should restrict sibling query to navigation path when anchor is calendar eligible
     * @should still list sibling volumes of calendar eligible anchor when siblings requested
     * @return a linked map of view names to their TOC element lists, preserving insertion order
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should include anchor element full volume tree and sibling volume top elements in TOC
     * @should omit inaccessible sections anonymously
     * @should list all sections for licensed user
     * @should list all group members for licensed user
     */
    public static Map<String, List<TOCElement>> generateToc(TOC toc, StructElement structElement, boolean addAllSiblings, String mimeType,
            int tocCurrentPage, int hitsPerPage) throws PresentationException, IndexUnreachableException, DAOException {
        if (structElement == null) {
            throw new IllegalArgumentException("structElement may not me null");
        }
        if (toc == null) {
            throw new IllegalArgumentException("toc may not me null");
        }

        logger.trace("generateToc: {}", structElement.getPi());
        LinkedHashMap<String, List<TOCElement>> ret = new LinkedHashMap<>();
        ret.put(StringConstants.DEFAULT_NAME, new ArrayList<>());

        // TODO Allow METS_MARC once PDF generation from MARCXML supported
        boolean sourceFormatPdfAllowed = SolrConstants.SOURCEDOCFORMAT_METS.equals(structElement.getSourceDocFormat());
        // The record the TOC belongs to; its callers check access to it
        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                .getFirstDoc(new StringBuilder(SolrConstants.IDDOC).append(':').append(structElement.getLuceneId()).toString(),
                        getSolrFieldsToFetch(structElement.getDocStructType()));
        if (doc == null) {
            return ret;
        }

        // Created on the request thread; every list of the TOC is filtered by the access condition of this request
        IndexAccess listAccess = IndexAccess.filtered();
        if (structElement.isGroup()) {
            // Group
            int level = 0;
            // Try LABEL first (should equal MD_TITLE or MD_SERIESTITLE)
            IMetadataValue label = new SimpleMetadataValue(structElement.getLabel());
            // Shelfmark fallback
            if (StringUtils.isEmpty(label.toString())) {
                label.setValue(structElement.getMetadataValue("MD_SHELFMARK"));
            }
            // PI fallback
            if (StringUtils.isEmpty(label.toString())) {
                label.setValue(structElement.getPi());
            }
            String footerId = getFooterId(doc, DataManager.getInstance().getConfiguration().getWatermarkIdField());
            String docstruct = "_GROUPS";
            ret.get(StringConstants.DEFAULT_NAME)
                    .add(new TOCElement(label, null, null, String.valueOf(structElement.getLuceneId()), null, level, structElement.getPi(), null,
                            false, true, false, mimeType, docstruct, footerId));
            // ++level;
            List<String> groupIdFields = new ArrayList<>(structElement.getGroupMemberships().keySet());
            if (groupIdFields.isEmpty() && structElement.getGroupIdField() != null) {
                // GROUP docs typically have no GROUPID_* fields of their own; fall back to GROUPTYPE
                groupIdFields.add(structElement.getGroupIdField());
            }
            buildGroupToc(ret.get(StringConstants.DEFAULT_NAME), groupIdFields, structElement.getPi(), sourceFormatPdfAllowed, mimeType,
                    listAccess);
        } else if (structElement.isAnchor()) {
            // MultiVolume
            int numVolumes = buildAnchorToc(ret, doc, sourceFormatPdfAllowed, mimeType, tocCurrentPage, hitsPerPage, listAccess);
            toc.setTotalTocSize(numVolumes);
            toc.setCurrentPage(tocCurrentPage);
        } else {
            // Stand-alone or volume
            ret.put(StringConstants.DEFAULT_NAME, buildToc(doc, structElement, addAllSiblings, mimeType, sourceFormatPdfAllowed, listAccess));
        }

        logger.trace("generateToc end: {} groups, {} elements in DEFAULT", ret.size(), ret.get(StringConstants.DEFAULT_NAME).size());
        return ret;
    }

    /**
     * Builds a TOC tree for non-anchor and non-group documents. Adds clickable sibling elements, if so requested.
     *
     * @param doc Solr document for the top-level record
     * @param structElement struct element representing the loaded record
     * @param addAllSiblings whether to include sibling elements in the TOC
     * @param mimeType mime type of the record, determines target URL
     * @param sourceFormatPdfAllowed whether the source format allows PDF download
     * @param listAccess index access for the ancestors, children and siblings listed in the TOC
     * @return {@code List<TOCElement>}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    private static List<TOCElement> buildToc(SolrDocument doc, StructElement structElement, boolean addAllSiblings, String mimeType,
            boolean sourceFormatPdfAllowed, IndexAccess listAccess) throws PresentationException, IndexUnreachableException, DAOException {
        logger.trace("buildToc");
        List<List<TOCElement>> ret = new ArrayList<>();

        int level = 0;
        List<String> mainDocumentChain = new ArrayList<>();
        mainDocumentChain.add((String) doc.getFieldValue(SolrConstants.IDDOC));

        List<String> ancestorFields = DataManager.getInstance().getConfiguration().getAncestorIdentifierFields();
        if (!ancestorFields.contains(SolrConstants.PI_PARENT)) {
            // Always support anchors in the TOC tree
            ancestorFields.add(0, SolrConstants.PI_PARENT);
        }

        // Pass 1: walk every ancestor-field tree, accumulate every visited PI into collectedPis. Permissions
        // on TOCElements stay at default values; Pass 3 applies them after Pass 2's batch lookup.
        Set<String> collectedPis = new HashSet<>();

        // int mainRecordLevel = 0; // currently not in use
        for (String ancestorField : ancestorFields) {
            logger.trace("ancestor field: {}", ancestorField);
            // Collect ancestor hierarchy in a list
            List<SolrDocument> ancestorList = new ArrayList<>();
            SolrDocument currentDoc = doc;
            String queryField = SolrConstants.PI;
            if (ancestorField.startsWith(SolrConstants.IDDOC)) {
                queryField = SolrConstants.IDDOC;
            }
            while (currentDoc != null && currentDoc.getFieldValues(ancestorField) != null) {
                StringBuilder sbQuery =
                        new StringBuilder(queryField).append(":\"").append(currentDoc.getFieldValues(ancestorField).iterator().next()).append('"');
                logger.trace("Ancestor query: {}", sbQuery);
                // Get parent doc
                currentDoc = listAccess.getFirstDoc(sbQuery.toString(), null);
                if (currentDoc != null) {
                    ancestorList.add(currentDoc);
                }
            }

            List<TOCElement> tree = new ArrayList<>();
            // Fresh seen-set per ancestor field so each tree is deduplicated independently
            Set<TOCElement> seen = new HashSet<>();
            String footerId = getFooterId(structElement, DataManager.getInstance().getConfiguration().getWatermarkIdField());
            if (!ancestorList.isEmpty()) {
                // Add ancestors, if found
                // mainRecordLevel += ancestorList.size();
                for (SolrDocument ancestor : ancestorList) {
                    mainDocumentChain.add((String) ancestor.getFieldValue(SolrConstants.IDDOC));
                }
                //                mainDocumentChain.addAll(ancestorList);
                SolrDocument topAncestor = ancestorList.get(ancestorList.size() - 1);
                populateTocTree(tree, seen, mainDocumentChain, topAncestor, level, true, sourceFormatPdfAllowed, mimeType, ancestorField,
                        addAllSiblings, footerId, collectedPis, listAccess);
            } else {
                // No ancestors found, just populate the main record TOC
                populateTocTree(tree, seen, mainDocumentChain, doc, level, true, sourceFormatPdfAllowed, mimeType, ancestorField, addAllSiblings,
                        footerId, collectedPis, listAccess);
            }
            ret.add(tree);
        }

        // Pass 2: ONE batch permission Solr query resolves permissions for all collected PIs at once.
        boolean pdfNeeded = sourceFormatPdfAllowed && DataManager.getInstance().getConfiguration().isTocPdfEnabled();
        Set<String> privileges = new HashSet<>();
        privileges.add(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);
        if (pdfNeeded) {
            privileges.add(IPrivilegeHolder.PRIV_DOWNLOAD_PDF);
        }
        Map<String, Map<String, Map<String, AccessPermission>>> batchPermissions =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(collectedPis, privileges, BeanUtils.getRequest());

        // Pass 3: apply resolved permissions onto TOCElements that were built with defaults in Pass 1. Iterates
        // every tree in `ret`, not only the bestTree picked below — keeping it ahead of the bestTree selection
        // so a future change of selection logic does not silently leave elements with default permissions.
        applyPermissionsToTocElements(ret, batchPermissions, pdfNeeded, BeanUtils.getRequest());

        // Return the largest TOC tree
        List<TOCElement> bestTree = null;

        for (List<TOCElement> tree : ret) {
            if (bestTree == null || tree.size() > bestTree.size()) {
                bestTree = tree;
            }
        }

        return bestTree;
    }

    /**
     * Builds the query for all members of a group. Members excluded by the configured search filters are not part of the result; the access
     * condition is added by the filtered index access that executes the query.
     *
     * @param groupIdFields Solr fields holding group identifier values
     * @param groupIdValue identifier (PI) of the group
     * @return Solr query including the scope suffixes
     * @should add scope suffixes
     * @should escape group id value
     */
    static String buildGroupMembersQuery(List<String> groupIdFields, String groupIdValue) {
        StringBuilder sbQuery = new StringBuilder(SearchHelper.ALL_RECORDS_QUERY).append(" +(");
        for (String groupIdField : groupIdFields) {
            sbQuery.append(' ')
                    .append(groupIdField)
                    .append(':')
                    .append(ClientUtils.escapeQueryChars(groupIdValue));
        }
        sbQuery.append(')');
        sbQuery.append(SearchHelper.getScopeSuffixes(false, true, true));
        return sbQuery.toString();
    }

    /**
     * A group is a series, etc.
     *
     * @param ret list to which TOC elements are added
     * @param groupIdFields list of Solr fields holding group identifier values
     * @param groupIdValue identifier value of the group to build the TOC for
     * @param sourceFormatPdfAllowed whether the source format allows PDF download
     * @param mimeType mime type of the record, determines target URL
     * @param listAccess index access for the group members
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws DAOException if a database error occurs
     */
    private static void buildGroupToc(List<TOCElement> ret, List<String> groupIdFields, String groupIdValue, boolean sourceFormatPdfAllowed,
            String mimeType, IndexAccess listAccess) throws PresentationException, IndexUnreachableException, DAOException {
        logger.trace("addMembersToGroup: {}", groupIdValue);
        if (ret == null) {
            throw new IllegalArgumentException("ret may not be null");
        }
        if (groupIdFields == null) {
            throw new IllegalArgumentException("ret may not be null");
        }
        if (groupIdFields.isEmpty()) {
            logger.warn("No recordGroupIdentifierFields configured, cannot build group TOC.");
            return;
        }

        String template = "_GROUPS";
        List<String> returnFields = getSolrFieldsToFetch(template);
        returnFields.addAll(groupIdFields); // add all groupid fields to return list
        List<StringPair> sortFields = new ArrayList<>(groupIdFields.size());
        for (String groupIdField : groupIdFields) {
            String groupSortField = groupIdField.replace(SolrConstants.PREFIX_GROUPID, SolrConstants.PREFIX_GROUPORDER);
            sortFields.add(new StringPair(groupSortField, "asc"));
            returnFields.add(groupSortField); // add each sorting field to return list
        }
        String query = buildGroupMembersQuery(groupIdFields, groupIdValue);
        logger.trace("Group TOC query: {}", query);

        SolrDocumentList groupMemberDocs = listAccess.search(query, IndexAccess.MAX_HITS, sortFields, returnFields);
        if (groupMemberDocs == null || groupMemberDocs.isEmpty()) {
            logger.trace("No group records found for {}", groupIdValue);
            return;
        }

        // Create a manually sorted map of docs, since the order can be contained in different GROUPORDER_* fields
        Map<Integer, SolrDocument> docOrderMap = createOrderedGroupDocMap(groupMemberDocs, groupIdFields, groupIdValue);

        HttpServletRequest request = BeanUtils.getRequest();

        // Collect PI → logId mapping to enable pre-fetching PDF permissions outside the loop
        Map<String, String> piToLogId = new LinkedHashMap<>();
        for (SolrDocument doc : docOrderMap.values()) {
            String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
            String logId = (String) doc.getFieldValue(SolrConstants.LOGID);
            if (pi != null) {
                piToLogId.put(pi, logId);
            }
        }

        // Pre-fetch PDF permissions outside the loop to avoid one Solr call per group member
        Map<String, AccessPermission> pdfPermissionMap = new HashMap<>();
        for (Map.Entry<String, String> entry : piToLogId.entrySet()) {
            String volPi = entry.getKey();
            String volLogId = entry.getValue();
            try {
                pdfPermissionMap.put(volPi, getVolumePdfPermission(volPi, volLogId, request));
            } catch (RecordNotFoundException e) {
                logger.error("Record not found in index during permission pre-fetch: {}", volPi);
                pdfPermissionMap.put(volPi, AccessPermission.denied());
            }
        }

        for (int order : docOrderMap.keySet()) {
            SolrDocument doc = docOrderMap.get(order);
            // IMetadataValue label = new MultiLanguageMetadataValue(SolrTools.getMetadataValuesForLanguage(doc, SolrConstants.TITLE));
            IMetadataValue label = buildLabel(doc, template);
            String numberSort = doc.getFieldValue(SolrConstants.CURRENTNOSORT) != null
                    ? String.valueOf(doc.getFieldValue(SolrConstants.CURRENTNOSORT)) : null;
            String numberText =
                    doc.getFieldValue(SolrConstants.CURRENTNO) != null ? (String) doc.getFieldValue(SolrConstants.CURRENTNO) : numberSort;
            String volumeIddoc = (String) doc.getFieldValue(SolrConstants.IDDOC);
            String logId = (String) doc.getFieldValue(SolrConstants.LOGID);
            String topStructPi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
            String thumbnailFile = (String) doc.getFieldValue(SolrConstants.THUMBNAIL);
            String docStructType = (String) doc.getFieldValue(SolrConstants.DOCSTRCT);

            if (label.isEmpty()) {
                if (StringUtils.isNotEmpty(numberText)) {
                    label.setValue(new StringBuilder(label.getValue().orElse("")).append(" (").append(numberText).append(')').toString());
                } else {
                    label = new SimpleMetadataValue("-");
                }
            }

            String footerId = getFooterId(doc, DataManager.getInstance().getConfiguration().getWatermarkIdField());
            String thumbnailUrl = null;
            if (StringUtils.isNotEmpty(topStructPi) && StringUtils.isNotEmpty(thumbnailFile)) {
                ThumbnailHandler thumbs = BeanUtils.getImageDeliveryBean().getThumbs();
                StructElement struct = new StructElement(volumeIddoc, doc);
                thumbnailUrl = thumbs.getThumbnailUrl(struct, ANCHOR_THUMBNAIL_WIDTH, ANCHOR_THUMBNAIL_HEIGHT);
            }
            label.mapEach(StringEscapeUtils::unescapeHtml4);
            // Use pre-fetched permission map instead of individual Solr call per group member
            boolean accessPermissionPdf = sourceFormatPdfAllowed
                    && pdfPermissionMap.getOrDefault(topStructPi, AccessPermission.denied()).isGranted();
            ret.add(new TOCElement(label, "1", null, volumeIddoc, logId, 1, topStructPi, thumbnailUrl, accessPermissionPdf, false,
                    thumbnailUrl != null, mimeType, docStructType, footerId));
        }
    }

    /**
     * Creates a manually sorted map of docs, since the order can be contained in different GROUPORDER_* fields.
     *
     * @param groupMemberDocs list of Solr documents that are members of the group
     * @param groupIdFields list of Solr fields holding group identifier values
     * @param groupIdValue identifier value used to match the group
     * @return {@code Map<Integer, SolrDocument>}
     * @should create correctly sorted map
     */
    static Map<Integer, SolrDocument> createOrderedGroupDocMap(final List<SolrDocument> groupMemberDocs, List<String> groupIdFields,
            String groupIdValue) {
        if (groupMemberDocs == null || groupMemberDocs.isEmpty()) {
            return Collections.emptyMap();
        }
        if (groupIdFields == null || groupIdFields.isEmpty()) {
            return Collections.emptyMap();
        }
        if (StringUtils.isEmpty(groupIdValue)) {
            return Collections.emptyMap();
        }

        Map<Integer, SolrDocument> ret = new TreeMap<>();
        int fallbackOrder = 0;
        List<SolrDocument> useGroupMemberDocs = groupMemberDocs.stream().sorted((d1, d2) -> getLabel(d1).compareTo(getLabel(d2))).toList();
        for (SolrDocument doc : useGroupMemberDocs) {
            String groupIdField = null;
            for (String field : groupIdFields) {
                if (groupIdValue.equals(doc.getFieldValue(field))) {
                    groupIdField = field;
                    break;
                }
            }
            if (groupIdField == null) {
                logger.warn("Group ID field not found on IDDOC {}", doc.getFieldValue(SolrConstants.IDDOC));
                continue;
            }
            String groupSortField = groupIdField.replace(SolrConstants.PREFIX_GROUPID, SolrConstants.PREFIX_GROUPORDER);
            Integer order = (Integer) doc.getFieldValue(groupSortField);
            if (order == null) {
                logger.warn("No {} on group member {}", groupSortField, doc.getFieldValue("PI"));
                order = fallbackOrder++;
            }
            ret.put(order, doc);
        }

        return ret;
    }

    private static String getLabel(SolrDocument doc) {
        String label = SolrTools.getSingleFieldStringValue(doc, SolrConstants.LABEL);
        if (StringUtils.isBlank(label)) {
            label = SolrTools.getSingleFieldStringValue(doc, SolrConstants.TITLE);
        }
        return Optional.ofNullable(label).orElse("");
    }

    /**
     * Adds TOC elements for volumes that belong to the anchor document with the given IDDOC.
     *
     * @param ret map to which TOC element lists are added per group
     * @param anchorDoc Solr document of the anchor record
     * @param sourceFormatPdfAllowed whether the source format allows PDF download
     * @param mimeType mime type of the record, determines target URL
     * @param tocCurrentPage current page number of the paginated volume TOC
     * @param hitsPerPage number of volumes per page; 0 or negative means unlimited
     * @param listAccess index access for the volumes
     * @return Number of hits
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    private static int buildAnchorToc(Map<String, List<TOCElement>> ret, SolrDocument anchorDoc, boolean sourceFormatPdfAllowed,
            final String mimeType, int tocCurrentPage, final int hitsPerPage, IndexAccess listAccess)
            throws PresentationException, IndexUnreachableException, DAOException {
        logger.trace("buildAnchorToc");
        String iddoc = (String) anchorDoc.getFieldValue(SolrConstants.IDDOC);
        String anchorDocstructType = (String) anchorDoc.getFieldValue(SolrConstants.DOCSTRCT);
        String logId = (String) anchorDoc.getFieldValue(SolrConstants.LOGID);
        String topStructPiLocal = (String) anchorDoc.getFieldValue(SolrConstants.PI_TOPSTRUCT);

        if (tocCurrentPage < 1) {
            throw new IllegalArgumentException("page must be >=1");
        }

        // Volumes are linked to their anchor by the stable PI_PARENT (the anchor's IDDOC may change on re-index).
        String anchorPi = (String) anchorDoc.getFieldValue(SolrConstants.PI);
        String query = new StringBuilder(SolrConstants.PI_PARENT).append(":\"").append(anchorPi).append('"').toString();
        int hits = (int) listAccess.getHitCount(query);
        int offset = 0;
        int useHitsPerPage = hitsPerPage;
        if (useHitsPerPage <= 0) {
            useHitsPerPage = IndexAccess.MAX_HITS;
        } else {
            // Using paginator
            offset = useHitsPerPage * (tocCurrentPage - 1);
            if (offset > hits) {
                offset = hits;
            }

        }

        List<String> volumeFieldList = getSolrFieldsToFetch("_VOLUMES");
        //add group fields to display connections to groups (convolutes, series,...)
        volumeFieldList.add(SolrConstants.PREFIX_GROUPID + "*");
        // Add TOC volume grouping field for the given volume docstruct type to the list of fields to return
        String tocGroupField = DataManager.getInstance().getConfiguration().getTocVolumeGroupFieldForTemplate(anchorDocstructType);
        if (tocGroupField != null) {
            volumeFieldList.add(tocGroupField);
            logger.trace("group field: {}", tocGroupField);
        }
        // logger.trace("Volume query: {}", query);
        QueryResponse queryResponse = listAccess
                .search(query, offset, useHitsPerPage,
                        DataManager.getInstance().getConfiguration().getTocVolumeSortFieldsForTemplate(anchorDocstructType), null, volumeFieldList);
        if (queryResponse != null) {
            HttpServletRequest request = BeanUtils.getRequest();
            // logger.trace("Volumes found: {}", queryResponse.getResults().size());

            // Collect PI → logId mapping from query results to enable pre-fetching permissions
            Map<String, String> piToLogId = new LinkedHashMap<>();
            for (SolrDocument doc : queryResponse.getResults()) {
                String volPiKey = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
                String volLogIdValue = (String) doc.getFieldValue(SolrConstants.LOGID);
                if (volPiKey != null) {
                    piToLogId.put(volPiKey, volLogIdValue);
                }
            }

            // Pre-fetch permissions outside the loop using the same (pi, logId) pairs as in the original code.
            // This separates data retrieval from data processing and avoids duplicate checks for the same PI.
            Map<String, Boolean> listPermissionMap = new HashMap<>();
            Map<String, AccessPermission> pdfPermissionMap = new HashMap<>();
            Map<String, AccessPermission> thumbnailPermissionMap = new HashMap<>();
            if (FacesContext.getCurrentInstance() != null) {
                for (Map.Entry<String, String> entry : piToLogId.entrySet()) {
                    String volPi = entry.getKey();
                    String volLogId = entry.getValue();
                    try {
                        listPermissionMap.put(volPi,
                                AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(
                                        volPi, null, IPrivilegeHolder.PRIV_LIST, request).isGranted());
                        pdfPermissionMap.put(volPi, getVolumePdfPermission(volPi, volLogId, request));
                        thumbnailPermissionMap.put(volPi,
                                AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(
                                        volPi, volLogId, IPrivilegeHolder.PRIV_VIEW_IMAGES, request));
                    } catch (RecordNotFoundException e) {
                        logger.error("Record not found in index during permission pre-fetch: {}", volPi);
                        listPermissionMap.put(volPi, false);
                    }
                }
            }

            for (SolrDocument volumeDoc : queryResponse.getResults()) {
                String topStructPi = (String) volumeDoc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
                // Skip volumes that may not be listed (use pre-fetched map instead of per-volume Solr call)
                if (FacesContext.getCurrentInstance() != null
                        && !listPermissionMap.getOrDefault(topStructPi, false)) {
                    continue;
                }
                // Determine the TOC group for this volume based on the grouping field, if configured
                String groupName = StringConstants.DEFAULT_NAME;
                if (tocGroupField != null) {
                    String groupValue = String.valueOf(volumeDoc.getFieldValue(tocGroupField));
                    if (StringUtils.isNotEmpty(groupValue)) {
                        groupName = groupValue;
                    }
                }
                //                logger.trace("group name: {}", groupName); //NOSONAR Debug
                List<TOCElement> groupList = ret.get(groupName);
                if (groupList == null) {
                    groupList = new ArrayList<>();
                    ret.put(groupName, groupList);
                }

                String volumeIddoc = (String) volumeDoc.getFieldValue(SolrConstants.IDDOC);
                String volumeLogId = (String) volumeDoc.getFieldValue(SolrConstants.LOGID);
                String volumeMimeType = (String) volumeDoc.getFieldValue(SolrConstants.MIMETYPE);
                logger.trace("volume mime type: {}", volumeMimeType);

                ThumbnailHandler thumbs = BeanUtils.getImageDeliveryBean().getThumbs();
                StructElement struct = new StructElement(volumeIddoc, volumeDoc);
                String thumbnailUrl = thumbs.getThumbnailUrl(struct, ANCHOR_THUMBNAIL_WIDTH, ANCHOR_THUMBNAIL_HEIGHT);
                int thumbPageNo =
                        volumeDoc.getFieldValue(SolrConstants.THUMBPAGENO) != null ? (int) volumeDoc.getFieldValue(SolrConstants.THUMBPAGENO) : 1;
                String thumbPageNoLabel = (String) volumeDoc.getFieldValue(SolrConstants.THUMBPAGENOLABEL);

                String footerId = getFooterId(volumeDoc, DataManager.getInstance().getConfiguration().getWatermarkIdField());
                String docStructType = (String) volumeDoc.getFieldValue(SolrConstants.DOCSTRCT);

                IMetadataValue volumeLabel = buildLabel(volumeDoc, docStructType);
                volumeLabel.mapEach(StringEscapeUtils::unescapeHtml4);
                // Use pre-fetched permission maps instead of individual Solr calls per volume
                boolean accessPermissionPdf = sourceFormatPdfAllowed
                        && pdfPermissionMap.getOrDefault(topStructPi, AccessPermission.denied()).isGranted();
                AccessPermission accessPermissionThumbnail =
                        thumbnailPermissionMap.getOrDefault(topStructPi, AccessPermission.denied());
                logger.trace("accessPermissionThumbnail: {}", accessPermissionThumbnail.isGranted());

                MimeType mediaType = new MimeType(volumeMimeType);
                Integer numPages = SolrTools.getAsInt(volumeDoc.getFieldValue(SolrConstants.NUMPAGES));
                boolean volumeHasImages = mediaType.isAllowsImageView() && numPages != null && numPages > 0;

                TOCElement tocElement =
                        new TOCElement(volumeLabel, String.valueOf(thumbPageNo), thumbPageNoLabel, volumeIddoc, volumeLogId, 1, topStructPi,
                                thumbnailUrl, accessPermissionPdf, false, volumeHasImages, volumeMimeType, docStructType, footerId);
                tocElement.setAccessPermissionThumbnail(accessPermissionThumbnail);
                tocElement.getMetadata().put(SolrConstants.DOCSTRCT, docStructType);
                tocElement.getMetadata().put(SolrConstants.CURRENTNO, (String) volumeDoc.getFieldValue(SolrConstants.CURRENTNO));
                tocElement.getMetadata().put(SolrConstants.TITLE, (String) volumeDoc.getFirstValue(SolrConstants.TITLE));
                groupList.add(tocElement);
                logger.trace("TOC element added: {}", tocElement.getTopStructPi());

                // Collect group IDs to which this volume might belong
                List<String> groupIds = new ArrayList<>();
                for (String fieldName : volumeDoc.getFieldNames()) {
                    if (fieldName.startsWith(SolrConstants.PREFIX_GROUPID)) {
                        for (Object objValue : volumeDoc.getFieldValues(fieldName)) {
                            if (!objValue.equals(topStructPiLocal)) {
                                groupIds.add((String) objValue);
                            }
                        }
                    }
                }
                tocElement.setGroupIds(groupIds);
            }
        }

        // Add first volume's mime type to anchor
        String useMimeType = mimeType;
        if (!ret.isEmpty() && StringUtils.isEmpty(useMimeType)) {
            for (String key : ret.keySet()) {
                for (TOCElement tocElement : ret.get(key)) {
                    if (tocElement.getRecordMimeType() != null) {
                        useMimeType = tocElement.getRecordMimeType();
                        logger.trace("mime type found: {}", useMimeType);
                        break;
                    }
                    if (StringUtils.isNotEmpty(useMimeType)) {
                        break;
                    }
                }
            }
        }
        // Add anchor document
        IMetadataValue label = buildLabel(anchorDoc, (String) anchorDoc.getFirstValue(SolrConstants.DOCSTRCT));
        String footerId = getFooterId(anchorDoc, DataManager.getInstance().getConfiguration().getWatermarkIdField());
        ret.get(StringConstants.DEFAULT_NAME)
                .add(0, new TOCElement(label, null, null, String.valueOf(iddoc), logId, 0, topStructPiLocal, null, sourceFormatPdfAllowed, true,
                        false, useMimeType, anchorDocstructType, footerId));

        return hits;
    }

    /**
     * Returns {@code true} when {@code doc} represents an anchor or group whose calendar widget is the primary navigation between its sibling records
     * — in which case the TOC sibling-enumeration block in {@link #populateTocTree} should be skipped, because the calendar covers the same ground
     * without pulling thousands of doc records over the wire.
     *
     * <p>
     * Mirrors {@code ActiveDocumentBean.shouldDeferTocToCalendar} exactly: when the configured calendar docstruct whitelist is non-empty, the doc's
     * docstruct must match; when the whitelist is empty, fall through to the multi-year check (preserves legacy "defer for any multi-year
     * anchor/group" behaviour). Triggered for newspaper-style records where {@code GROUPID_NEWSPAPER:* +PI:*} returns the entire archive (observed:
     * 23.705 docs returned to feed exactly one recursive call).
     *
     * @param doc Solr document of the candidate parent node (anchor or group)
     * @return true if the doc qualifies as a calendar-eligible parent and its TOC sibling enumeration should be skipped
     * @should return false when doc is null
     * @should return false when doc is neither anchor nor group
     * @should return false when whitelist is non empty and docstruct is not listed
     * @should return false when only one calendar year is indexed
     * @should return true for an anchor or group with multi-year calendar data and matching docstruct
     * @throws PresentationException if the calendar-year facet query fails
     * @throws IndexUnreachableException if the calendar-year facet query fails
     */
    static boolean isCalendarEligibleParent(SolrDocument doc) throws PresentationException, IndexUnreachableException {
        if (doc == null) {
            return false;
        }

        boolean isAnchor = Boolean.TRUE.equals(doc.getFieldValue(SolrConstants.ISANCHOR));
        String docType = (String) doc.getFieldValue(SolrConstants.DOCTYPE);
        boolean isGroup = DocType.GROUP.name().equals(docType);
        if (!isAnchor && !isGroup) {
            return false;
        }

        // Whitelist gate — same semantics as ActiveDocumentBean.shouldDeferTocToCalendar:
        // when configured, doc's docstruct must match; when empty, fall through to multi-year check.
        List<String> calendarDocStructs = DataManager.getInstance().getConfiguration().getCalendarDocStructTypes();
        if (!calendarDocStructs.isEmpty()) {
            String docStruct = (String) doc.getFieldValue(SolrConstants.DOCSTRCT);
            if (docStruct == null || !calendarDocStructs.contains(docStruct)) {
                return false;
            }
        }

        // Multi-year check — small facet query mirroring CalendarView.getVolumeYears.
        String pi = (String) doc.getFieldValue(SolrConstants.PI);
        if (StringUtils.isBlank(pi)) {
            return false;
        }
        String linkField;
        if (isAnchor) {
            linkField = SolrConstants.PI_ANCHOR;
        } else {
            // For GROUP docs the linking field name is stored on the GROUP itself in GROUPTYPE
            linkField = (String) doc.getFieldValue(SolrConstants.GROUPTYPE);
            if (linkField == null) {
                return false;
            }
        }
        String query = "+" + linkField + ":\"" + pi + "\" +" + SolrConstants.CALENDAR_DAY + ":*";
        List<String> years = SearchHelper.getFacetValues(query, SolrConstants.CALENDAR_YEAR, 1);
        return years.size() > 1;
    }

    /**
     * Recursively walks the TOC structure for one ancestor-field hierarchy, building TOCElement skeletons with default permissions (Pass 1 of the
     * two-pass buildToc flow). Every visited PI is added to {@code collectedPis} so that Pass 2 can resolve all permissions in a single batch Solr
     * query.
     *
     * @param ret list to which TOC elements are added
     * @param seen set of already-added elements used for deduplication
     * @param mainDocumentChain IDDOC path from the loaded record (index 0) up to the top ancestor
     * @param doc Solr document of the current node to process
     * @param level current depth level in the TOC tree
     * @param addChildren whether to recurse into child struct elements
     * @param sourceFormatPdfAllowed whether the source format allows PDF download
     * @param mimeType mime type of the record, determines target URL
     * @param ancestorField Solr field used to resolve ancestor/parent relationships
     * @param addAllSiblings whether to include sibling elements in the TOC
     * @param footerId watermark footer identifier for access conditions
     * @param collectedPis mutable set to which every visited PI is added for batch permission resolution
     * @param listAccess index access for the children and siblings
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    private static void populateTocTree(List<TOCElement> ret, Set<TOCElement> seen, List<String> mainDocumentChain, SolrDocument doc, int level,
            boolean addChildren, boolean sourceFormatPdfAllowed, String mimeType, String ancestorField, boolean addAllSiblings, String footerId,
            Set<String> collectedPis, IndexAccess listAccess)
            throws PresentationException, IndexUnreachableException, DAOException {
        Map<String, List<SolrDocument>> childrenMap = new HashMap<>();
        String pi = (String) doc.getFieldValue(SolrConstants.PI);
        if (pi == null) {
            logger.error("No PI found for: {}", doc.getFieldValue(SolrConstants.IDDOC));
        } else {
            // Pass 1: collect every visited PI so the post-walk batch query covers all of them.
            // Permissions on TOCElements stay at their default values until applyPermissionsToTocElements
            // applies them in Pass 3.
            collectedPis.add(pi);
        }
        logger.trace("populateTocTree: {}; number of items in toc: {}", pi, ret.size());

        // Real children (struct elements of the main record)
        String iddoc = (String) doc.getFieldValue(SolrConstants.IDDOC);
        if (mainDocumentChain != null && !mainDocumentChain.isEmpty() && iddoc.equals(mainDocumentChain.get(0))) {
            String query = new StringBuilder(SolrConstants.PI_TOPSTRUCT).append(':')
                    .append(pi)
                    .append(" AND ")
                    .append(SolrConstants.DOCTYPE)
                    .append(':')
                    .append(DocType.DOCSTRCT)
                    .append(" AND NOT(")
                    .append(SolrConstants.IDDOC)
                    .append(':')
                    .append(iddoc)
                    .append(')')
                    .toString();
            // logger.trace("Child doc query: {}", query); //NOSONAR Debug
            // TODO determine child docstruct type before fetching the child docs to determine the required fields
            SolrDocumentList docs = listAccess
                    .search(query, 0, IndexAccess.MAX_HITS, Collections.singletonList(new StringPair(SolrConstants.THUMBPAGENO, "asc")), null,
                            null)
                    .getResults();
            logger.trace("Real children: {} (found: {})", query, docs.size());
            if (!docs.isEmpty()) {
                for (SolrDocument childDoc : docs) {
                    String iddocParent = (String) childDoc.getFieldValue(SolrConstants.IDDOC_PARENT);
                    if (iddocParent != null) {
                        List<SolrDocument> children = childrenMap.computeIfAbsent(iddocParent, k -> new ArrayList<>());
                        children.add(childDoc);
                    } else {
                        logger.warn("Document {} has no {}", childDoc.getFieldValue(SolrConstants.IDDOC), SolrConstants.IDDOC_PARENT);
                    }
                }
            }
        }

        // Pass 1: build TOCElement skeletons with default permissions. Permissions get applied in Pass 3 by
        // applyPermissionsToTocElements.
        addTocElementsRecusively(ret, seen, childrenMap, doc, level, addChildren, Collections.emptyMap(),
                Collections.emptyMap(), mimeType, footerId);

        // Loosely referenced children (e.g. anchor volumes)
        if (StringUtils.isNotEmpty(ancestorField)) {
            // Guard: skip the sibling query for documents that are outside the current navigation
            // path. For those documents, addSiblings will always be false (evaluated below at
            // line 725) and any children found by the query would never be added to the TOC.
            // Without this guard, a journal with N volumes fires N useless sibling queries per
            // page load, producing 60-140 second response times for large serials (observed on a
            // single serial: over 2000 queries and a 74-second metadata page load).
            // The addTocElementsRecursively() call above has already added this document to ret,
            // so it still appears as a leaf entry in the TOC.
            if (mainDocumentChain != null && !mainDocumentChain.contains(iddoc)) {
                return;
            }
            // Do not enumerate the siblings when this doc is itself a calendar-eligible anchor or
            // group. The sidebar calendar widget already provides date-based navigation between
            // siblings; loading thousands of issues here just to recurse into one is pure waste.
            // Whitelist-gated, so non-calendar serials are unaffected. Profiling on a 23.705-issue
            // newspaper showed this single sibling query ate 2.6s of a 3.5s navigation request.
            //
            // Only the enumeration is waste, though: the walk down to the loaded record still has to
            // happen, otherwise the record itself never becomes a TOCElement and everything keyed on
            // it (TOC.getLabel(pi), and through it the title bar label) falls back to the untranslated
            // DOCSTRCT. Restricting the query to the IDDOCs on the navigation path keeps the walk
            // intact and lets Solr drop the thousands of siblings server-side, so the same query
            // returns at most as many documents as the chain is long.
            //
            // Restricting is only sound while the caller does not want the siblings listed: the loop
            // below discards off-path children in that case anyway, so the narrower query cannot change
            // the resulting TOC. With listSiblingRecords enabled the siblings are the requested output
            // and the query has to stay open, even for a calendar-eligible anchor.
            String mainChainRestriction = null;
            if (!addAllSiblings && isCalendarEligibleParent(doc)) {
                mainChainRestriction = buildMainChainRestriction(mainDocumentChain, iddoc);
                if (mainChainRestriction == null) {
                    // Nothing below this doc on the navigation path, so there is nothing to walk into
                    return;
                }
            }
            String queryValue;
            if (ancestorField.startsWith(SolrConstants.IDDOC)) {
                queryValue = (String) doc.getFieldValue(SolrConstants.IDDOC);
            } else {
                queryValue = pi;
            }
            // logger.trace("sort {} by {}", SolrTools.getSingleFieldStringValue(doc, LuceneConstants.DOCSTRCT), //NOSONAR Debug
            //  DataManager.getInstance().getConfiguration().getTocVolumeSortFieldsForTemplate
            // (SolrTools.getSingleFieldStringValue(doc, LuceneConstants.DOCSTRCT)));
            // TODO determine child docstruct type before fetching the child docs to determine the required fields
            if (StringUtils.isNotEmpty(queryValue)) {
                String filterQuery = DataManager.getInstance().getConfiguration().getAncestorIdentifierFieldFilterQuery(ancestorField);
                if (StringUtils.isNotEmpty(filterQuery)) {
                    filterQuery = " " + filterQuery;
                }
                String siblingQuery = new StringBuilder("+").append(ancestorField)
                        .append(":\"")
                        .append(queryValue)
                        .append("\" +")
                        .append(SolrConstants.PI)
                        .append(":*")
                        .append(filterQuery)
                        .append(mainChainRestriction != null ? mainChainRestriction : "")
                        .toString();
                logger.trace("Sibling query: {}", siblingQuery);
                SolrDocumentList childDocs = listAccess
                        .search(siblingQuery, IndexAccess.MAX_HITS,
                                DataManager.getInstance()
                                        .getConfiguration()
                                        .getTocVolumeSortFieldsForTemplate(SolrTools.getSingleFieldStringValue(doc, SolrConstants.DOCSTRCT)),
                                null);
                boolean addSiblings = addAllSiblings && mainDocumentChain != null && mainDocumentChain.contains(iddoc);
                logger.trace("Loose children of {}: {}; add siblings: {}", queryValue, childDocs.size(), addSiblings);
                if (!childDocs.isEmpty()) {
                    for (SolrDocument childDoc : childDocs) {
                        // Add child, if either all siblings are requested or the path leads to the main record
                        if (addSiblings || (mainDocumentChain != null && mainDocumentChain.contains(childDoc.getFieldValue(SolrConstants.IDDOC)))) {
                            populateTocTree(ret, seen, mainDocumentChain, childDoc, level + 1, addChildren, sourceFormatPdfAllowed, mimeType,
                                    ancestorField, addSiblings, footerId, collectedPis, listAccess);
                        }
                    }
                }
            }
        }
    }

    /**
     * Builds an additional query clause that narrows a sibling query down to the documents on the current navigation path.
     *
     * <p>
     * Appending this to the sibling query is what lets the walk continue into a calendar-eligible parent's children without enumerating them: the
     * clause is evaluated by Solr, so the response holds at most as many documents as {@code mainDocumentChain} is long instead of every issue of a
     * newspaper. All other constraints of the sibling query - the ancestor field clause above all - stay in place, so a document is still only ever
     * attached below its real parent.
     *
     * <p>
     * Note that {@code mainDocumentChain} accumulates the ancestors of every configured ancestor identifier field in one list, so it may well contain
     * IDDOCs that are not children of {@code parentIddoc} at all. Those simply fail the query's ancestor field clause.
     *
     * @param mainDocumentChain IDDOC path from the loaded record (index 0) up to the top ancestor
     * @param parentIddoc IDDOC of the document whose children are being queried; excluded from the clause
     * @return the query clause, or null if the chain holds no IDDOC other than {@code parentIddoc}
     * @should return clause for every chain iddoc except the parent
     * @should return null if chain holds no other iddoc
     * @should return null if chain is null or empty
     */
    static String buildMainChainRestriction(List<String> mainDocumentChain, String parentIddoc) {
        if (mainDocumentChain == null || mainDocumentChain.isEmpty()) {
            return null;
        }

        List<String> values = mainDocumentChain.stream()
                .filter(chainIddoc -> chainIddoc != null && !chainIddoc.equals(parentIddoc))
                .map(chainIddoc -> "\"" + chainIddoc + "\"")
                .toList();
        if (values.isEmpty()) {
            return null;
        }

        return " +" + SolrConstants.IDDOC + ":(" + String.join(" OR ", values) + ")";
    }

    /**
     *
     * @param ret list to which TOC elements are added
     * @param childrenMap map of IDDOC_PARENT to list of child Solr documents
     * @param doc Solr document of the current node to process
     * @param level current depth level in the TOC tree
     * @param addChildren whether to recurse into child struct elements
     * @param thumbnailPermissionMap map of logId to thumbnail view access permissions
     * @param pdfPermissionMap map of logId to PDF download access permissions
     * @param mimeType mime type of the record, determines target URL
     * @param footerId watermark footer identifier for access conditions
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private static void addTocElementsRecusively(List<TOCElement> ret, Set<TOCElement> seen, Map<String, List<SolrDocument>> childrenMap,
            SolrDocument doc, int level, boolean addChildren, Map<String, AccessPermission> thumbnailPermissionMap,
            Map<String, AccessPermission> pdfPermissionMap, String mimeType, String footerId) throws PresentationException {
        String logId = (String) doc.getFieldValue(SolrConstants.LOGID);
        String iddoc = (String) doc.getFieldValue(SolrConstants.IDDOC);
        String docstructType = (String) doc.getFieldValue(SolrConstants.DOCSTRCT);
        String pageNo = null;
        if (doc.getFieldValue(SolrConstants.THUMBPAGENO) != null) {
            pageNo = String.valueOf(doc.getFieldValue(SolrConstants.THUMBPAGENO));
        }
        String pageNoLabel = "-";
        if (doc.getFieldValue(SolrConstants.THUMBPAGENOLABEL) != null) {
            pageNoLabel = (String) doc.getFieldValue(SolrConstants.THUMBPAGENOLABEL);
        }
        String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
        //        String sourceDocFormat = (String) doc.getFieldValue(LuceneConstants.SOURCEDOCFORMAT);
        boolean isAnchor = false;
        if (doc.getFieldValue(SolrConstants.ISANCHOR) != null && (Boolean) doc.getFieldValue(SolrConstants.ISANCHOR)) {
            isAnchor = true;
            // pi = (String) doc.getFieldValue(LuceneConstants.PI);
        }

        IMetadataValue label = buildLabel(doc, docstructType);
        boolean accessPermissionPdf = false;
        if (pdfPermissionMap != null && logId != null && pdfPermissionMap.get(logId) != null) {
            accessPermissionPdf = pdfPermissionMap.get(logId).isGranted();
        }
        TOCElement tocElement = new TOCElement(label, pageNo, pageNoLabel, iddoc, logId, level, pi, null, accessPermissionPdf, isAnchor,
                pageNo != null, mimeType, docstructType, footerId);
        tocElement.setAccessPermissionThumbnail(thumbnailPermissionMap.get(logId));
        tocElement.getMetadata().put(SolrConstants.DOCSTRCT, docstructType);
        tocElement.getMetadata().put(SolrConstants.CURRENTNO, (String) doc.getFieldValue(SolrConstants.CURRENTNO));
        tocElement.getMetadata().put("MD_TITLE", (String) doc.getFirstValue("MD_TITLE"));
        // Use O(1) HashSet lookup instead of O(n) ArrayList.contains() to detect duplicates
        if (seen.add(tocElement)) {
            ret.add(tocElement);
            // logger.trace("TOC element added: {}/{}: '{}'; IDDOC:{}", ret.size() - 1, level, label, iddoc); //NOSONAR Debug

            // Child elements
            if (addChildren && childrenMap != null && childrenMap.get(iddoc) != null && !childrenMap.get(iddoc).isEmpty()) {
                // logger.trace("Adding {} children for {}", childrenMap.get(iddoc).size(), iddoc); //NOSONAR Debug
                for (SolrDocument childDoc : childrenMap.get(iddoc)) {
                    addTocElementsRecusively(ret, seen, childrenMap, childDoc, level + 1, true, thumbnailPermissionMap, pdfPermissionMap, mimeType,
                            footerId);
                }
            }
        }
    }

    /**
     * getFirstFieldValue.
     *
     * @param doc Solr document to read the field value from
     * @param footerIdField name of the Solr field to read
     * @return the first string value of the given Solr field, or null if the field is absent or empty
     */
    @SuppressWarnings("rawtypes")
    public static String getFirstFieldValue(SolrDocument doc, String footerIdField) {
        Object object = doc.getFieldValue(footerIdField);
        if (object == null) {
            return null;
        }
        if (object instanceof String) {
            return (String) object;
        } else if (object instanceof List) {
            List list = (List) object;
            if (list.isEmpty()) {
                return null;
            }
            if (list.get(0) instanceof String) {
                return (String) list.get(0);
            }
        }
        throw new IllegalArgumentException("Unable to parse string result from " + object);
    }

    public static IMetadataValue buildTocElementLabel(SolrDocument doc) {
        String template = Optional.ofNullable(doc.getFieldValue(SolrConstants.DOCSTRCT)).orElse("").toString();
        return buildLabel(doc, template);
    }

    /**
     * Generates the label for this TOC element either from a configured layout or hardcoded old style.
     *
     * @param doc Solr document from which label field values are read
     * @param template docstruct type name used to look up the label configuration
     * @return {@link IMetadataValue} containing constructed label
     * @should build configured label correctly
     * @should fill remaining parameters correctly if docstruct fallback used
     */
    static IMetadataValue buildLabel(SolrDocument doc, String template) {
        // logger.trace("buildLabel: {}", template); //NOSONAR Debug
        List<Metadata> labelConfigList = DataManager.getInstance().getConfiguration().getTocLabelConfiguration(template);
        IMetadataValue label = new MultiLanguageMetadataValue();

        // Fallback if no template found
        if (labelConfigList == null || labelConfigList.isEmpty()) {
            label.setValue(SolrTools.getSingleFieldStringValue(doc, SolrConstants.LABEL));
            if (StringUtils.isEmpty(label.toString())) {
                label.setValue(SolrTools.getSingleFieldStringValue(doc, SolrConstants.TITLE));
                if (StringUtils.isEmpty(label.toString())) {
                    label.setValue(SolrTools.getSingleFieldStringValue(doc, SolrConstants.DOCSTRCT));
                }
            }
            return label;
        }

        // Configurable label layout
        Metadata labelConfig = labelConfigList.get(0);
        for (MetadataParameter param : labelConfig.getParams()) {
            // logger.trace("param key: {}", param.getKey()); //NOSONAR Debug
            IMetadataValue value;
            switch (param.getType()) {
                case TRANSLATEDFIELD:
                    if (doc.getFirstValue(param.getKey()) != null) {
                        // Translate index field value, if available
                        value = ViewerResourceBundle.getTranslations(String.valueOf(doc.getFirstValue(param.getKey())));
                    } else if (param.getAltKey() != null && doc.getFirstValue(param.getAltKey()) != null) {
                        // Translate alternative index field value, if available
                        value = ViewerResourceBundle.getTranslations(String.valueOf(doc.getFirstValue(param.getAltKey())));
                    } else if (StringUtils.isNotBlank(param.getDefaultValue())) {
                        // Translate key, if no index field found
                        value = ViewerResourceBundle.getTranslations(param.getDefaultValue());
                    } else {
                        value = new SimpleMetadataValue();
                    }
                    break;
                case FIELD:
                    value = createMultiLanguageValue(doc, param.getKey(), param.getAltKey());
                    break;
                default:
                    value = new SimpleMetadataValue();
                    value.setValue(SolrTools.getSingleFieldStringValue(doc, param.getKey()));
                    // logger.trace("value: {}:{}", param.getKey(), value.getValue()); //NOSONAR Debug
                    break;
            }

            // Special case: If LABEL is missing, use DOCSTRCT.
            if (StringUtils.isEmpty(value.toString())
                    && (SolrConstants.LABEL.equals(param.getKey()) || SolrConstants.LABEL.equals(param.getAltKey()))) {
                // Docstruct fallback should always be translated
                String docstruct = SolrTools.getSingleFieldStringValue(doc, SolrConstants.DOCSTRCT);
                value = ViewerResourceBundle.getTranslations(docstruct);
            }

            String placeholder = new StringBuilder("{").append(param.getKey()).append("}").toString();
            // logger.trace("placeholder: {}", placeholder); //NOSONAR Debug
            if (!value.isEmpty() && StringUtils.isNotEmpty(param.getPrefix())) {
                String prefix = ViewerResourceBundle.getTranslation(param.getPrefix(), null);
                value.addPrefix(prefix);
            }
            if (!value.isEmpty() && StringUtils.isNotEmpty(param.getSuffix())) {
                String suffix = ViewerResourceBundle.getTranslation(param.getSuffix(), null);
                value.addSuffix(suffix);
            }
            Set<String> languages = new HashSet<>(value.getLanguages());
            languages.addAll(label.getLanguages());
            // Replace master value placeholders in the label object
            Map<String, String> languageLabelMap = new HashMap<>();
            for (String language : languages) {
                String langValue = label.getValue(language)
                        .orElse(label.getValue().orElse(labelConfig.getMasterValue()))
                        .replace(placeholder, value.getValue(language).orElse(value.getValue().orElse("")));
                languageLabelMap.put(language, langValue);
            }
            for (Entry<String, String> entry : languageLabelMap.entrySet()) {
                label.setValue(entry.getValue(), entry.getKey());
            }
        }

        //convert to SImpleMetadataValue if only one value exists
        if (label.getValues().size() == 1) {
            return new SimpleMetadataValue(label.getValue().orElse(""));
        }

        return label;
    }

    /**
     * createMultiLanguageValue.
     *
     * @param doc Solr document to read language-specific values from
     * @param field Index field
     * @param altField Fallback index field
     * @return the multilingual metadata value built from the given Solr document fields
     */
    public static IMetadataValue createMultiLanguageValue(SolrDocument doc, String field, String altField) {
        IMetadataValue value;
        value = new MultiLanguageMetadataValue();
        Map<String, List<String>> valueMap = SolrTools.getMetadataValuesForLanguage(doc, field);
        if (valueMap.isEmpty() && StringUtils.isNotEmpty(altField)) {
            valueMap = SolrTools.getMetadataValuesForLanguage(doc, altField);
        }
        valueMap.entrySet().stream().forEach(entry -> {
            String language = entry.getKey();
            String langValue = entry.getValue().isEmpty() ? null : entry.getValue().get(0);
            value.setValue(langValue, language);
        });

        return value;
    }

    /**
     * TODO Unused.
     * 
     * @param labelConfig label configuration string containing placeholder field names in braces
     * @return {@code List<String>}
     * @should parse all field names correctly
     */
    static List<String> parseVolumeLabelConfig(String labelConfig) {
        if (labelConfig == null) {
            throw new IllegalArgumentException("labelConfig may not be null");
        }

        List<String> ret = new ArrayList<>();
        Matcher m = patternVolumeLabel.matcher(labelConfig);
        while (m.find()) {
            ret.add(labelConfig.substring(m.start() + 1, m.end() - 1));
        }

        return ret;
    }

    /**
     * Returns the first value of the given field in the given doc.
     *
     * @param doc Solr document to look up footer field values in
     * @param fields list of Solr field names to check in order
     * @return Footer id
     */
    static String getFooterId(SolrDocument doc, List<String> fields) {
        String ret = null;
        for (String field : fields) {
            List<String> footerIdValues = SolrTools.getMetadataValues(doc, field);
            if (footerIdValues != null && !footerIdValues.isEmpty()) {
                ret = footerIdValues.get(0);
                break;
            }
        }

        return ret;
    }

    /**
     * Returns the first value of the given field in the given struct element.
     *
     * @param doc struct element to look up footer field values in
     * @param fields list of Solr field names to check in order
     * @return Footer id
     */
    static String getFooterId(StructElement doc, List<String> fields) {
        String ret = null;
        for (String field : fields) {
            List<String> footerIdValues = doc.getMetadataValues(field);
            if (footerIdValues != null && !footerIdValues.isEmpty()) {
                ret = footerIdValues.get(0);
                break;
            }
        }

        return ret;
    }

    /**
     * Checks the PDF download privilege for a volume record, including the access conditions of all its pages (the PDF contains every page, and
     * pages can be more restricted than the volume itself).
     *
     * @param volPi volume record identifier
     * @param volLogId LOGID of the volume's top structure element
     * @param request HTTP servlet request providing session and IP address
     * @return {@link AccessPermission}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     * @throws RecordNotFoundException if the record cannot be found in the index
     */
    private static AccessPermission getVolumePdfPermission(String volPi, String volLogId, HttpServletRequest request)
            throws IndexUnreachableException, DAOException, RecordNotFoundException {
        AccessPermission ret = AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(volPi, volLogId, IPrivilegeHolder.PRIV_DOWNLOAD_PDF,
                request);
        if (ret.isGranted() && !AccessConditionUtils.isAllPagesGrantedForPdf(volPi, null, request)) {
            // Do not modify the returned instance, it is cached in the session
            return AccessPermission.denied();
        }
        return ret;
    }

    /**
     * Applies thumbnail and PDF permissions onto already-constructed TOCElements based on a per-PI batch result. Used by the two-pass buildToc flow
     * to defer permission resolution until after structure assembly.
     *
     * @param trees list of per-ancestor-field TOCElement lists to update in place
     * @param batch result of AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges keyed identifier -&gt; privilege -&gt; LOGID -&gt;
     *            permission
     * @param pdfNeeded whether PDF permissions should be applied
     * @param request HTTP servlet request used for the page-level PDF permission check
     */
    private static void applyPermissionsToTocElements(List<List<TOCElement>> trees,
            Map<String, Map<String, Map<String, AccessPermission>>> batch, boolean pdfNeeded, HttpServletRequest request) {
        // LOGIDs of structure elements containing pages for which PDF download is denied, per record
        Map<String, Set<String>> logIdsWithDeniedPages = new HashMap<>();
        for (List<TOCElement> tree : trees) {
            for (TOCElement element : tree) {
                String pi = element.getTopStructPi();
                String logId = element.getLogId();
                if (pi == null || logId == null) {
                    continue;
                }
                Map<String, Map<String, AccessPermission>> perPi = batch.getOrDefault(pi, Collections.emptyMap());
                AccessPermission thumb = perPi.getOrDefault(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, Collections.emptyMap()).get(logId);
                element.setAccessPermissionThumbnail(thumb);
                if (pdfNeeded) {
                    AccessPermission pdf = perPi.getOrDefault(IPrivilegeHolder.PRIV_DOWNLOAD_PDF, Collections.emptyMap()).get(logId);
                    // The PDF contains all pages of the element, which can be more restricted than the element itself
                    boolean granted = pdf != null && pdf.isGranted();
                    if (granted) {
                        Set<String> deniedLogIds = logIdsWithDeniedPages.computeIfAbsent(pi,
                                p -> AccessConditionUtils.getLogIdsWithDeniedPages(p, IPrivilegeHolder.PRIV_DOWNLOAD_PDF, request));
                        granted = AccessConditionUtils.isAllPagesGranted(deniedLogIds, logId);
                    }
                    element.setAccessPermissionPdf(granted);
                }
            }
        }
    }
}