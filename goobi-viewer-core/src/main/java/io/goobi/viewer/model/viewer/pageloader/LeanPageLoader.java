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

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.faces.model.SelectItem;

/**
 * Memory-saving page loader that only loads one page at a time.
 */
public class LeanPageLoader extends AbstractPageLoader implements Serializable {

    private static final long serialVersionUID = 7841595315092878078L;

    private static final Logger logger = LogManager.getLogger(LeanPageLoader.class);

    private static final String[] SELECT_ITEM_FIELDS = { SolrConstants.ORDER, SolrConstants.ORDERLABEL };

    private final StructElement topElement;
    private int numPages = -1;
    private PhysicalElement currentPage;
    private int currentPageNumber = -1;
    private int firstPageOrder = 1;
    private int lastPageOrder = 1;

    /**
     * Package private constructor for LeanPageLoader.
     *
     * @param topElement top-level structure element of the record
     * @param numPages total page count; -1 to derive lazily
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    LeanPageLoader(StructElement topElement, int numPages) throws IndexUnreachableException {
        this.topElement = topElement;
        this.numPages = numPages;
        setFirstAndLastPageOrder();
    }

    /** {@inheritDoc} */
    @Override
    public int getNumPages() {
        if (numPages < 0) {
            numPages = topElement.getNumPages();
        }
        return numPages;
    }

    /** {@inheritDoc} */
    @Override
    public int getFirstPageOrder() {
        return firstPageOrder;
    }

    /** {@inheritDoc} */
    @Override
    public int getLastPageOrder() {
        return lastPageOrder;
    }

    /** {@inheritDoc} */
    @Override
    public PhysicalElement getPage(int pageOrder) throws IndexUnreachableException {
        if (pageOrder != currentPageNumber && pageOrder >= firstPageOrder && pageOrder <= lastPageOrder) {
            try {
                currentPage = loadPage(pageOrder, null);
                currentPageNumber = pageOrder;
            } catch (PresentationException e) {
                logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
            }
            return currentPage;
        } else if (pageOrder == currentPageNumber) {
            return currentPage;
        } else {
            return null;
        }

    }

    /** {@inheritDoc} */
    @Override
    public PhysicalElement getPageForFileName(String fileName) throws PresentationException, IndexUnreachableException, DAOException {
        return loadPage(-1, fileName);
    }

    /** {@inheritDoc} */
    @Override
    public String getOwnerIddocForPage(int pageOrder) throws IndexUnreachableException, PresentationException {
        return IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getImageOwnerIddoc(topElement.getPi(), pageOrder);
    }

    /** {@inheritDoc} */
    @Override
    public void generateSelectItems(List<SelectPageItem> dropdownPages, List<SelectPageItem> dropdownFulltext, String urlRoot,
            boolean recordBelowFulltextThreshold, Locale locale) throws IndexUnreachableException {
        logger.trace("Generating drop-down page selector...");
        try {
            String pi = topElement.getPi();
            StringBuilder sbQuery = new StringBuilder();
            sbQuery.append(SolrConstants.PI_TOPSTRUCT)
                    .append(':')
                    .append(topElement.getPi())
                    .append(" AND ")
                    .append(SolrConstants.DOCTYPE)
                    .append(':')
                    .append(DocType.PAGE);
            SolrDocumentList result = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                    .search(sbQuery.toString(), IndexAccess.MAX_HITS, Collections.singletonList(new StringPair(SolrConstants.ORDER, "asc")),
                            Arrays.asList(SELECT_ITEM_FIELDS));
            String labelTemplate = buildPageLabelTemplate(DataManager.getInstance().getConfiguration().getPageSelectionFormat(), locale);
            for (SolrDocument doc : result) {
                int order = (Integer) doc.getFieldValue(SolrConstants.ORDER);
                String orderLabel = (String) doc.getFieldValue(SolrConstants.ORDERLABEL);
                boolean fulltextAvailable =
                        doc.containsKey(SolrConstants.FULLTEXTAVAILABLE) && (boolean) doc.getFieldValue(SolrConstants.FULLTEXTAVAILABLE);
                StringBuilder sbPurlPart = new StringBuilder();
                sbPurlPart.append('/').append(pi).append('/').append(order).append('/');

                SelectPageItem siPage = buildPageSelectItem(labelTemplate, order, orderLabel, null, null);
                dropdownPages.add(siPage);
                if (dropdownFulltext != null && !(recordBelowFulltextThreshold && !fulltextAvailable)) {
                    SelectPageItem siFull = buildPageSelectItem(labelTemplate, order, orderLabel, null, null);
                    dropdownFulltext.add(siFull);
                }
            }
        } catch (PresentationException e) {
            logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
        }
    }

    /**
     *
     * @param labelTemplate template string with {order} and {orderlabel} placeholders
     * @param pageNo physical page number
     * @param nextPageNo physical page number of the next page; null for single page
     * @param orderLabel order label of the page
     * @param nextOderLabel order label of the next page; null for single page
     * @return {@link SelectItem}
     */
    static SelectItem buildPageSelectItem(String labelTemplate, int pageNo, Integer nextPageNo, String orderLabel, String nextOderLabel) {
        if (labelTemplate == null) {
            throw new IllegalArgumentException("labelTemplate may not be null");
        }

        SelectItem si = new SelectItem();
        if (nextPageNo != null && nextOderLabel != null) {
            si.setLabel(labelTemplate.replace("{order}", pageNo + "-" + nextPageNo)
                    .replace("{orderlabel}", orderLabel + " - " + nextOderLabel));
            si.setValue(pageNo + "-" + nextPageNo);
        } else {
            si.setLabel(labelTemplate.replace("{order}", String.valueOf(pageNo)).replace("{orderlabel}", orderLabel));
            si.setValue(pageNo);
        }

        return si;
    }

    /**
     * setFirstAndLastPageOrder.
     *
     * @should set first page order to 1 for loaded struct element
     * @should set last page order to total number of pages for loaded struct element
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    protected final void setFirstAndLastPageOrder() throws IndexUnreachableException {
        try {
            StringBuilder sbQuery = new StringBuilder();
            sbQuery.append(SolrConstants.PI_TOPSTRUCT)
                    .append(':')
                    .append(topElement.getPi())
                    .append(" AND ")
                    .append(SolrConstants.DOCTYPE)
                    .append(':')
                    .append(DocType.PAGE);
            SolrDocumentList result = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                    .search(sbQuery.toString(), 1, Collections.singletonList(new StringPair(SolrConstants.ORDER, "asc")),
                            Collections.singletonList(SolrConstants.ORDER));
            if (!result.isEmpty()) {
                firstPageOrder = (int) result.get(0).getFieldValue(SolrConstants.ORDER);
            }

            result = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                    .search(sbQuery.toString(), 1, Collections.singletonList(new StringPair(SolrConstants.ORDER, "desc")),
                            Collections.singletonList(SolrConstants.ORDER));
            if (!result.isEmpty()) {
                lastPageOrder = (int) result.get(0).getFieldValue(SolrConstants.ORDER);
            }
        } catch (PresentationException e) {
            logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
        }
    }

    /**
     * loadPage.
     *
     * @param pageNumber physical page order number; -1 to ignore
     * @param fileName file name to match; null to ignore
     * @should return PhysicalElement with matching order when loaded by page number
     * @should return PhysicalElement with matching order when loaded by file name
     * @should return null if page not found
     * @return the loaded PhysicalElement matching the given page number or file name, or null if not found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    protected PhysicalElement loadPage(int pageNumber, String fileName) throws PresentationException, IndexUnreachableException {
        String pi = topElement.getPi();
        if (pageNumber >= 0) {
            logger.trace("Loading page {} for '{}'...", pageNumber, pi);
        }
        List<String> fields = new ArrayList<>(Arrays.asList(FIELDS));

        StringBuilder sbQuery = new StringBuilder();
        sbQuery.append('+')
                .append(SolrConstants.PI_TOPSTRUCT)
                .append(':')
                .append(pi)
                .append(" +")
                .append(SolrConstants.DOCTYPE)
                .append(':')
                .append(DocType.PAGE);
        if (pageNumber >= 0) {
            sbQuery.append(" +").append(SolrConstants.ORDER).append(':').append(pageNumber);
        }
        if (fileName != null) {
            sbQuery.append(" +").append(QueryInput.phrase(SolrConstants.FILENAME, fileName));
        }
        SolrDocumentList result = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).search(sbQuery.toString(), 1, null, fields);
        if (result.isEmpty()) {
            return null;
        }

        return loadPageFromDoc(result.get(0), pi, topElement, null);
    }

    @Override
    public PhysicalElement findPageForFilename(String filename) {
        try {
            return loadPage(-1, filename);
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Failed to load page with filename {}. Cause: {}", filename, e.toString());
            return null;
        }
    }
}