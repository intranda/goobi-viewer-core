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
package io.goobi.viewer.model.viewer.pageloader;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.PhysicalElementBuilder;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.faces.model.SelectItem;

/**
 * Abstract base class for page loaders that retrieve page metadata for a digitized record from the index.
 */
public abstract class AbstractPageLoader implements IPageLoader {

    private static final long serialVersionUID = 7546256768016555405L;

    private static final Logger logger = LogManager.getLogger(AbstractPageLoader.class);

    /** All fields to be fetched when loading page documents. Any new required fields must be added to this array. */
    protected static final String[] FIELDS = { SolrConstants.PI_TOPSTRUCT, SolrConstants.PHYSID, SolrConstants.ORDER, SolrConstants.ORDERLABEL,
            SolrConstants.IDDOC, SolrConstants.IDDOC_OWNER, SolrConstants.MIMETYPE, SolrConstants.FILEIDROOT, SolrConstants.FILENAME,
            SolrConstants.FILENAME_ALTO, SolrConstants.FILENAME_FULLTEXT, SolrConstants.FILENAME_HTML_SANDBOXED, SolrConstants.FILENAME + "_JPEG",
            SolrConstants.FILENAME_MPEG, SolrConstants.FILENAME_MPEG3, SolrConstants.FILENAME_MP4, SolrConstants.FILENAME + "_M4A",
            SolrConstants.FILENAME + "_X-M4A", SolrConstants.FILENAME_OGG, SolrConstants.FILENAME + "_TIFF", SolrConstants.FILENAME_WEBM,
            SolrConstants.FULLTEXTAVAILABLE, SolrConstants.DATAREPOSITORY,
            SolrConstants.IMAGEURN, SolrConstants.WIDTH, SolrConstants.HEIGHT, SolrConstants.ACCESSCONDITION, SolrConstants.MDNUM_FILESIZE,
            SolrConstants.BOOL_IMAGEAVAILABLE, SolrConstants.BOOL_DOUBLE_IMAGE, "MD_*", "MD2_*", "MDNUM_*" };

    /** Media format key under which MP4 audio files are listed, whatever MIME subtype names them. */
    private static final String FORMAT_MP4 = "mp4";
    /** MIME subtypes that name MP4 audio files besides <code>mp4</code>. */
    private static final Set<String> MP4_AUDIO_SUBTYPES = Set.of("m4a", "x-m4a");

    /**
     * Creates and returns the appropriate loader instance for the given <code>StructElement</code>. Only creates loaders that load pages.
     *
     * @param topStructElement Top level <code>StructElement</code> of the record
     * @return Appropriate page loader implementation for the given record topStructElement
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public static AbstractPageLoader create(StructElement topStructElement) throws IndexUnreachableException, PresentationException, DAOException {
        return create(topStructElement, true, false);
    }

    /**
     * Creates and returns the appropriate loader instance for the given <code>StructElement</code>.
     *
     * @param topStructElement Top level <code>StructElement</code> of the record
     * @param loadPages If true, created an appropriate page loader; if false (e.g. for TOC building), create a dummy loader
     * @param forceEagerLoading set to true to ensure an {@link EagerPageLoader} is used
     * @return Appropriate page loader implementation for the given record topStructElement
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @should return EagerPageLoader if page count below threshold
     * @should return LeanPageLoder if page count at or above threshold
     */
    public static AbstractPageLoader create(StructElement topStructElement, boolean loadPages, boolean forceEagerLoading)
            throws IndexUnreachableException, PresentationException, DAOException {
        if (!loadPages) {
            // Page loader that skips loading any pages for speed (e.g. TOC creation via REST)
            return new EmptyPageLoader(topStructElement);
        }

        return create(topStructElement, Collections.emptyList(), forceEagerLoading);
    }

    /**
     * Creates and returns the appropriate loader instance for the given <code>StructElement</code>.
     *
     * @param topStructElement Top level <code>StructElement</code> of the record
     * @param loadPages If true, created an appropriate page loader; if false (e.g. for TOC building), create a dummy loader
     * @return Appropriate page loader implementation for the given record topStructElement
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @should return EagerPageLoader if page count below threshold
     * @should return LeanPageLoder if page count at or above threshold
     */
    public static IPageLoader create(StructElement topStructElement, boolean loadPages)
            throws IndexUnreachableException, PresentationException, DAOException {
        return create(topStructElement, loadPages, false);
    }

    /**
     * 
     * @param topStructElement Top level <code>StructElement</code> of the record
     * @param pageNosToLoad List of page numbers to load; empty list means all pages
     * @return Appropriate page loader implementation for the given record topStructElement
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws DAOException if a database error occurs
     */
    public static IPageLoader create(StructElement topStructElement, List<Integer> pageNosToLoad)
            throws IndexUnreachableException, PresentationException, DAOException {
        return create(topStructElement, pageNosToLoad, false);
    }

    /**
     * 
     * @param topStructElement top-level structure element of the record
     * @param pageNosToLoad List of page numbers to load; empty list means all pages
     * @param forceEagerLoading set to true to ensure an {@link EagerPageLoader} is used
     * @return Appropriate page loader implementation for the given record topStructElement
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws DAOException if a database error occurs
     */
    public static AbstractPageLoader create(StructElement topStructElement, List<Integer> pageNosToLoad, boolean forceEagerLoading)
            throws IndexUnreachableException, PresentationException, DAOException {
        int numPages = topStructElement.getNumPages();
        if (forceEagerLoading
                || (pageNosToLoad.isEmpty() && numPages < DataManager.getInstance().getConfiguration().getPageLoaderThreshold())) {
            return new EagerPageLoader(topStructElement);
        }
        // Log format adjusted to start with the PI for easier grep/log filtering
        logger.debug("PI: '{}', {} pages, using LeanPageLoader to limit memory usage.", topStructElement.getPi(), numPages);
        return new LeanPageLoader(topStructElement, numPages);
    }

    /**
     * Replaces the static variable placeholders (the ones that don't change depending on the page) of the given label format with values.
     *
     * @param format label format string with placeholders such as {numpages}
     * @param locale locale used to resolve message key placeholders
     * @return the label format string with static placeholders resolved
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should replace numpages placeholder with actual page count in label format
     * @should replace {msg.key} placeholders with translated message values in template
     */
    protected String buildPageLabelTemplate(String format, Locale locale) throws IndexUnreachableException {
        if (format == null) {
            throw new IllegalArgumentException("format may not be null");
        }
        String labelTemplate = format.replace("{numpages}", String.valueOf(getNumPages()));
        Pattern p = Pattern.compile("\\{msg\\..*?\\}");
        Matcher m = p.matcher(labelTemplate);
        while (m.find()) {
            String key = labelTemplate.substring(m.start() + 5, m.end() - 1);
            labelTemplate = labelTemplate.replace(labelTemplate.substring(m.start(), m.end()), ViewerResourceBundle.getTranslation(key, locale));
        }
        return labelTemplate;
    }

    /**
     * loadPage.
     *
     * @param topElement top-level struct element of the record
     * @param page page order number to load
     * @return the PhysicalElement at the given page order, or null if the record has no pages
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static PhysicalElement loadPage(StructElement topElement, int page) throws PresentationException, IndexUnreachableException {
        if (topElement.isAnchor() || topElement.isGroup()) {
            logger.debug("Anchor or group document, no pages.");
            return null;
        }

        String pi = topElement.getPi();
        logger.trace("Loading pages for '{}'...", pi);
        List<String> fields = new ArrayList<>(Arrays.asList(FIELDS));

        StringBuilder sbQuery = new StringBuilder();
        sbQuery.append("+")
                .append(SolrConstants.PI_TOPSTRUCT)
                .append(':')
                .append(topElement.getPi())
                .append(" +")
                .append(SolrConstants.DOCTYPE)
                .append(':')
                .append(DocType.PAGE)
                .append(" +")
                .append(SolrConstants.ORDER)
                .append(':')
                .append(page);
        SolrDocumentList result = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                .search(sbQuery.toString(), IndexAccess.MAX_HITS, Collections.singletonList(new StringPair(SolrConstants.ORDER, "asc")), fields);
        if (result == null || result.isEmpty()) {
            return null;
        }

        return loadPageFromDoc(result.get(0), pi, topElement, null);
    }

    /**
     * Returns the key under which a file of the given MIME subtype is listed in {@link PhysicalElement#getFileNames()}.
     *
     * <p>MP4 audio is named <code>audio/mp4</code>, <code>audio/x-m4a</code> or <code>audio/m4a</code>; all of them are listed as
     * <code>mp4</code>, so that one media url and one <code>type</code> attribute serve them.
     *
     * @param subtype lower case MIME subtype or format suffix of a <code>FILENAME_*</code> field
     * @return <code>mp4</code> for the MIME subtypes of MP4 audio; subtype otherwise
     * @should map m4a subtypes to mp4
     * @should keep other subtypes
     */
    static String getMediaFormatKey(String subtype) {
        return MP4_AUDIO_SUBTYPES.contains(subtype) ? FORMAT_MP4 : subtype;
    }

    /**
     * loadPageFromDoc.
     *
     * @param doc Solr document from which to construct the page
     * @param pi Record identifier
     * @param topElement StructElement of the top record element
     * @param pageOwnerIddocMap Optional map containing relationships between pages and owner IDDOCs
     * @return Constructed PhysicalElement
     * @should list m4a audio file under mp4
     */
    protected static PhysicalElement loadPageFromDoc(SolrDocument doc, String pi, StructElement topElement, Map<Integer, String> pageOwnerIddocMap) {
        if (doc == null) {
            throw new IllegalArgumentException("doc may not be null");
        }
        if (pi == null) {
            throw new IllegalArgumentException("pi may not be null");
        }

        // PHYSID
        String physId = "";
        if (doc.getFieldValue(SolrConstants.PHYSID) != null) {
            physId = (String) doc.getFieldValue(SolrConstants.PHYSID);
        }
        // ORDER
        int order = (Integer) doc.getFieldValue(SolrConstants.ORDER);
        // ORDERLABEL
        String orderLabel = "";
        if (doc.getFieldValue(SolrConstants.ORDERLABEL) != null) {
            orderLabel = (String) doc.getFieldValue(SolrConstants.ORDERLABEL);
        }
        // IDDOC_OWNER
        if (doc.getFieldValue(SolrConstants.IDDOC_OWNER) != null && pageOwnerIddocMap != null) {
            String iddoc = (String) doc.getFieldValue(SolrConstants.IDDOC_OWNER);
            pageOwnerIddocMap.put(order, iddoc);
        }
        // Mime type
        String mimeType = null;
        if (doc.getFieldValue(SolrConstants.MIMETYPE) != null) {
            mimeType = (String) doc.getFieldValue(SolrConstants.MIMETYPE);
        }
        // Main file name
        String fileName = "";
        if (doc.getFieldValue(SolrConstants.FILENAME_HTML_SANDBOXED) != null) {
            fileName = (String) doc.getFieldValue(SolrConstants.FILENAME_HTML_SANDBOXED);
        } else if (doc.getFieldValue(SolrConstants.FILENAME) != null) {
            fileName = (String) doc.getFieldValue(SolrConstants.FILENAME);
        }

        String dataRepository = "";
        if (doc.getFieldValue(SolrConstants.DATAREPOSITORY) != null) {
            dataRepository = (String) doc.getFieldValue(SolrConstants.DATAREPOSITORY);
        } else if (topElement != null) {
            dataRepository = topElement.getDataRepository();
        }

        // URN
        String urn = "";
        if (doc.getFieldValue(SolrConstants.IMAGEURN) != null && !doc.getFirstValue(SolrConstants.IMAGEURN).equals("NULL")) {
            urn = (String) doc.getFieldValue(SolrConstants.IMAGEURN);
        }
        StringBuilder sbPurlPart = new StringBuilder();
        sbPurlPart.append('/').append(pi).append('/').append(order).append('/');

        PhysicalElement pe = new PhysicalElementBuilder().setPi(pi)
                .setPhysId(physId)
                .setFilePath(fileName)
                .setOrder(order)
                .setOrderLabel(orderLabel)
                .setUrn(urn)
                .setPurlPart(sbPurlPart.toString())
                .setMimeType(mimeType)
                .setDataRepository(dataRepository)
                .build();

        if (doc.getFieldValue(SolrConstants.WIDTH) != null) {
            pe.setWidth((Integer) doc.getFieldValue(SolrConstants.WIDTH));
        }
        if (doc.getFieldValue(SolrConstants.HEIGHT) != null) {
            pe.setHeight((Integer) doc.getFieldValue(SolrConstants.HEIGHT));
        }

        // Full-text filename
        pe.setFulltextFileName((String) doc.getFirstValue(SolrConstants.FILENAME_FULLTEXT));
        // ALTO filename
        pe.setAltoFileName((String) doc.getFirstValue(SolrConstants.FILENAME_ALTO));
        // TIFF filename
        pe.setFilePathTiff((String) doc.getFirstValue(SolrConstants.FILENAME + "_TIFF"));
        // JPEG filename
        pe.setFilePathJpeg((String) doc.getFirstValue(SolrConstants.FILENAME + "_JPEG"));

        // Access conditions
        if (doc.getFieldValues(SolrConstants.ACCESSCONDITION) != null) {
            for (Object o : doc.getFieldValues(SolrConstants.ACCESSCONDITION)) {
                String accessCondition = (String) o;
                if (StringUtils.isNotEmpty(accessCondition)) {
                    pe.getAccessConditions().add(accessCondition);
                }
            }
        }

        // If page is primarily A/V, add main file name to the file name map
        if (mimeType != null && mimeType.contains("/")) {
            String[] mimeTypeSplit = mimeType.split("/");
            if (("audio".equals(mimeTypeSplit[0]) || "video".equals(mimeTypeSplit[0])) && StringUtils.isNotEmpty(mimeTypeSplit[1])) {
                pe.getFileNames().put(getMediaFormatKey(mimeTypeSplit[1].trim().toLowerCase()), fileName);
            }
        }

        // File names for different formats (required for A/V)
        String filenameRoot = new StringBuilder(SolrConstants.FILENAME).append('_').toString();
        for (String fieldName : doc.getFieldNames()) {
            if (fieldName.startsWith(filenameRoot)) {
                // logger.trace("Format: {}", fieldName); //NOSONAR Debug
                String format = getMediaFormatKey(fieldName.split("_")[1].toLowerCase());
                String value = (String) doc.getFieldValue(fieldName);
                pe.getFileNames().put(format, value);
            }
        }

        // METS file ID root
        if (doc.getFieldValue(SolrConstants.FILEIDROOT) != null) {
            pe.setFileIdRoot((String) doc.getFieldValue(SolrConstants.FILEIDROOT));
        }

        // File size
        if (doc.getFieldValue("MDNUM_FILESIZE") != null) {
            pe.setFileSize((long) doc.getFieldValue("MDNUM_FILESIZE"));
        }

        // Full-text available
        if (doc.containsKey(SolrConstants.FULLTEXTAVAILABLE)) {
            pe.setFulltextAvailable((boolean) doc.getFieldValue(SolrConstants.FULLTEXTAVAILABLE));
        }

        // Image available
        if (doc.containsKey(SolrConstants.BOOL_IMAGEAVAILABLE)) {
            pe.setHasImage((boolean) doc.getFieldValue(SolrConstants.BOOL_IMAGEAVAILABLE));
        }

        // Double page view
        if (doc.containsKey(SolrConstants.BOOL_DOUBLE_IMAGE)) {
            pe.setDoubleImage((boolean) doc.getFieldValue(SolrConstants.BOOL_DOUBLE_IMAGE));
        }

        // Configured page metadata
        try {
            List<Metadata> mdList = DataManager.getInstance().getConfiguration().getPageMetadataForTemplate(null);
            if (!mdList.isEmpty()) {
                StructElement se = new StructElement();
                se.setMetadataFields(SolrTools.getFieldValueMap(doc));
                String iddoc = (String) doc.getFieldValue(SolrConstants.IDDOC);
                for (Metadata md : mdList) {
                    if (md.populate(se, iddoc, null, null)) {
                        pe.getMetadata().add(md);
                        logger.trace("Loaded page metadata: {}:{}", md.getLabel(), md.getFirstValue());
                    }

                }
            }
        } catch (IndexUnreachableException | PresentationException e) {
            logger.error(e.getMessage());
        }

        return pe;
    }

    /**
     *
     * @param labelTemplate Label template with placeholders
     * @param pageNo Page number
     * @param orderLabel Page label
     * @param nextPageNo Optional next page number
     * @param nextOderLabel Optional next page label
     * @return {@link SelectItem}
     * @should set label from order and orderlabel template and value from order for single page
     * @should combine both page orders and labels with dash separator for double page item
     */
    protected static SelectPageItem buildPageSelectItem(String labelTemplate, int pageNo, String orderLabel, Integer nextPageNo,
            String nextOderLabel) {
        if (labelTemplate == null) {
            throw new IllegalArgumentException("labelTemplate may not be null");
        }

        SelectPageItem si = new SelectPageItem();
        if (nextPageNo != null && nextOderLabel != null) {
            si.setLabel(labelTemplate.replace("{order}", pageNo + "-" + nextPageNo)
                    .replace("{orderlabel}", orderLabel + " - " + nextOderLabel));
            si.setValue(pageNo + "-" + nextPageNo);
        } else {
            si.setLabel(labelTemplate.replace("{order}", String.valueOf(pageNo)).replace("{orderlabel}", orderLabel));
            si.setValue(String.valueOf(pageNo));
        }

        return si;
    }

}