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
package io.goobi.viewer.model.rss;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import com.rometools.rome.feed.synd.SyndContent;
import com.rometools.rome.feed.synd.SyndContentImpl;
import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndEntryImpl;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.feed.synd.SyndFeedImpl;
import com.rometools.rome.io.FeedException;
import com.rometools.rome.io.SyndFeedOutput;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.ResultRowLimits;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.bookmark.BookmarkList;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchFacets;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessDeniedInfoConfig;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.MimeType;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.servlets.utils.ServletUtils;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Builds and serialises an RSS feed from Solr search results for the viewer's RSS endpoint.
 */
public final class RSSFeed {
    
    private static final String DATE_FORMAT_STRING = "dd.MM.yyyy";

    private static final Logger logger = LogManager.getLogger(RSSFeed.class);

    /** Constant <code>FIELDS</code>. */
    private static final String[] FIELDS = { SolrConstants.ACCESSCONDITION, SolrConstants.DATECREATED, SolrConstants.FILENAME, SolrConstants.FULLTEXT,
            SolrConstants.IDDOC, SolrConstants.LABEL, SolrConstants.TITLE, SolrConstants.DOCSTRCT, SolrConstants.DOCTYPE, SolrConstants.IDDOC_OWNER,
            SolrConstants.PI_PARENT, SolrConstants.ISANCHOR, SolrConstants.ISWORK, SolrConstants.LOGID, SolrConstants.MIMETYPE,
            SolrConstants.PERSON_ONEFIELD, SolrConstants.PI, SolrConstants.PI_TOPSTRUCT, SolrConstants.PLACEPUBLISH,
            SolrConstants.PUBLISHER, SolrConstants.THUMBNAIL, SolrConstants.THUMBPAGENO, SolrConstants.URN, SolrConstants.YEARPUBLISH,
            "MD_SHELFMARK" };

    private static final String HTML_STRONG_PUBLISHED = "<strong>Published: </strong>";

    
    private RSSFeed() {
        //
    }

    /**
     * createRss.
     *
     * @param rootPath base URL of the viewer instance
     * @param query Solr query string to select feed entries
     * @param maxItems maximum number of feed items to return
     * @return the generated RSS 2.0 SyndFeed containing the matching entries
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws DAOException if a database error occurs
     * @should return non-null SyndFeed with requested number of entries
     */
    public static SyndFeed createRss(String rootPath, String query, int maxItems)
            throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        return createRss(rootPath, query, null, null, maxItems, null, true);
    }

    /**
     * Limits the number of feed items to the configured maximum result rows; a negative value falls back to the configured number of feed
     * items.
     *
     * @param maxItems requested number of feed items
     * @return the number of feed items to fetch
     * @should limit items to configured maximum
     * @should return configured feed items for negative value
     */
    static int limitItems(int maxItems) {
        return ResultRowLimits.clamp(maxItems, DataManager.getInstance().getConfiguration().getRssFeedItems());
    }

    /**
     * getFieldsWithTranslation.
     *
     * @param locale locale whose language suffix is appended to each field name
     * @return list of base field names and their language-specific variants
     */
    public static List<String> getFieldsWithTranslation(Locale locale) {
        List<String> allFields = new ArrayList<>();
        for (String string : FIELDS) {
            allFields.add(string);
            allFields.add(string + SolrConstants.MIDFIX_LANG + locale.getLanguage().toUpperCase());
        }
        return allFields;
    }

    /**
     * Creates RSS feed for the RSS REST API endpoint.
     *
     * @param rootPath base URL of the viewer instance
     * @param query Solr query string to select feed entries
     * @param filterQueries additional Solr filter queries to restrict results
     * @param language BCP-47 language tag for feed language and translations
     * @param maxItems maximum number of feed items to return
     * @param sortField Solr field name used for sorting
     * @param sortDescending true to sort descending; false for ascending
     * @return the generated RSS 2.0 SyndFeed containing the matching entries with the given language and sort order
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws DAOException if a database error occurs
     * @should return non-null Channel with requested number of items
     */
    public static SyndFeed createRss(String rootPath, String query, List<String> filterQueries, String language, int maxItems,
            final String sortField, boolean sortDescending)
            throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        return createRss(IndexAccess.filtered(), rootPath, query, filterQueries, language, maxItems, sortField, sortDescending);
    }

    /**
     * Creates RSS feed for the RSS REST API endpoint on the given index access.
     *
     * @param index index access for the feed items and their lookups
     * @param rootPath base URL of the viewer instance
     * @param query Solr query string to select feed entries
     * @param filterQueries additional Solr filter queries to restrict results
     * @param language BCP-47 language tag for feed language and translations
     * @param maxItems maximum number of feed items to return
     * @param sortField Solr field name used for sorting
     * @param sortDescending true to sort descending; false for ascending
     * @return the generated RSS 2.0 SyndFeed containing the matching entries with the given language and sort order
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @throws ViewerConfigurationException if any.
     * @throws DAOException if a database error occurs
     */
    public static SyndFeed createRss(IndexAccess index, String rootPath, String query, List<String> filterQueries, String language,
            int maxItems, final String sortField, boolean sortDescending)
            throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        String feedType = "rss_2.0";

        Locale locale = null;
        if (StringUtils.isNotBlank(language)) {
            locale = Locale.forLanguageTag(language);
        }
        if (locale == null) {
            locale = ViewerResourceBundle.getDefaultLocale();
        }

        SyndFeed feed = new SyndFeedImpl();
        feed.setEncoding("utf-8");
        feed.setFeedType(feedType);

        feed.setTitle(DataManager.getInstance().getConfiguration().getRssTitle());
        feed.setLink(rootPath);
        feed.setDescription(DataManager.getInstance().getConfiguration().getRssDescription());
        feed.setLanguage(locale.getLanguage());
        feed.setCopyright(DataManager.getInstance().getConfiguration().getRssCopyrightText());
        feed.setPublishedDate(new Date());

        // feed.setImage(arg0)

        List<SyndEntry> entries = new ArrayList<>();

        String sortOrder = sortDescending ? "desc" : "asc";
        logger.trace("RSS query: {}", StringTools.stripPatternBreakingChars(query)); //NOSONAR Output is cleaned up prior to logging
        SolrDocumentList docs = index
                .search(query, 0, limitItems(maxItems),
                        Collections.singletonList(new StringPair(sortField == null ? SolrConstants.DATECREATED : sortField, sortOrder)), null,
                        getFieldsWithTranslation(locale), filterQueries, null)
                .getResults();
        if (docs == null || docs.isEmpty()) {
            logger.trace("No hits");
            feed.setEntries(entries);
            return feed;
        }

        logger.trace("Found {} RSS hits.", docs.size());
        for (SolrDocument doc : docs) {
            String docType = (String) doc.getFieldValue(SolrConstants.DOCTYPE);
            boolean anchor = doc.containsKey(SolrConstants.ISANCHOR) && ((Boolean) doc.getFieldValue(SolrConstants.ISANCHOR));
            boolean child = !anchor
                    && (DocType.DOCSTRCT.name().equals(docType) || doc.getFieldValue(SolrConstants.LOGID) != null)
                    && (!doc.containsKey(SolrConstants.ISWORK) || !((Boolean) doc.getFieldValue(SolrConstants.ISWORK)));
            boolean page = DocType.PAGE.name().equals(docType) || doc.containsKey(SolrConstants.ORDER);
            SolrDocument topDoc = null;
            SolrDocument ownerDoc = null;
            if (child || page) {
                // Find top level docstruct to extract metadata such as DATECREATED
                List<SolrDocument> topDocs = index
                        .search(new StringBuilder(SolrConstants.PI).append(':').append(doc.getFieldValue(SolrConstants.PI_TOPSTRUCT)).toString(), 0,
                                1, null, null, Arrays.asList(FIELDS))
                        .getResults();
                if (!topDocs.isEmpty()) {
                    topDoc = topDocs.get(0);
                }
                if (page) {
                    // Find page owner docstruct to extract its metadata
                    ownerDoc = findOwnerDoc(index, doc);
                }
            }

            String pi = (String) doc.getFirstValue(SolrConstants.PI_TOPSTRUCT);
            SyndEntry entry = new SyndEntryImpl();
            SyndContent description = new SyndContentImpl();
            String label = "";
            Long modified = null;
            String author = "";
            String authorRss = "";
            String publisher = "";
            String placeAndTime = HTML_STRONG_PUBLISHED;
            String descValue = "";
            String thumbnail = "";
            String urn = "";
            String bookSeries = "";
            List<String> accessConditions = new ArrayList<>();
            int thumbWidth = DataManager.getInstance().getConfiguration().getThumbnailsWidth();
            int thumbHeight = DataManager.getInstance().getConfiguration().getThumbnailsHeight();
            boolean hasImages = SolrTools.isHasImages(doc);
            String docStructType = (String) doc.getFieldValue(SolrConstants.DOCSTRCT);
            String mimeType = (String) doc.getFieldValue(SolrConstants.MIMETYPE);
            boolean hasMedia = !hasImages && !anchor && new MimeType(mimeType).isMediaType();
            PageType pageType = DocType.ARCHIVE.name().equals(docType) ? PageType.archive
                    : PageType.determinePageType(docStructType, mimeType, anchor, hasImages || hasMedia, false);
            int pageNo = getRepresentativePageNumber(doc);

            for (String field : FIELDS) {
                Object value = doc.getFirstValue(field);
                Optional<Object> translatedValue =
                        Optional.ofNullable(doc.getFirstValue(field + SolrConstants.MIDFIX_LANG + locale.getLanguage().toUpperCase()));
                value = translatedValue.orElse(value);
                // If the doc has no field value, try the owner doc (in case of pages)
                if (value == null && ownerDoc != null) {
                    value = ownerDoc.getFirstValue(field);
                }
                // If there is still no value, try the root doc
                if (value == null && topDoc != null) {
                    value = topDoc.getFirstValue(field);
                }
                if (value == null) {
                    continue;
                }

                switch (field) {
                    case SolrConstants.LABEL:
                        // It is important that LABEL comes before PI_PARENT in the static field list!
                        label = (String) value;
                        break;
                    case SolrConstants.PI_PARENT:
                        // For a volume, prepend the anchor (book series) label. Resolve the anchor by its stable
                        // PI (the anchor's IDDOC may have changed since this volume was indexed).
                        // TODO This query is executed O(size of feed) times.
                        SolrDocumentList hits = index
                                .search(new StringBuilder(SolrConstants.PI).append(":\"").append(value).append('"').toString(), 1, null,
                                        Collections.singletonList(SolrConstants.LABEL));
                        if (hits != null && hits.getNumFound() > 0) {
                            SolrDocument parent = hits.get(0);
                            Object fieldParentLabel = parent.getFieldValue(SolrConstants.LABEL);
                            if (fieldParentLabel != null) {
                                label = new StringBuilder((String) fieldParentLabel).append("; ").append(label).toString();
                                bookSeries = new StringBuilder("<strong>Book series: </strong>").append((String) fieldParentLabel)
                                        .append(StringConstants.HTML_BR)
                                        .toString();
                            }
                        }
                        break;
                    case SolrConstants.PERSON_ONEFIELD:
                        authorRss = (String) value;
                        author = new StringBuilder(author).append("<strong>Author: </strong>")
                                .append(value)
                                .append(StringConstants.HTML_BR)
                                .toString();
                        break;
                    case SolrConstants.PUBLISHER:
                        publisher = new StringBuilder("<strong>Publisher: </strong>").append(value).append(StringConstants.HTML_BR).toString();
                        break;
                    case SolrConstants.DATECREATED:
                        modified = (Long) value;
                        break;
                    case SolrConstants.YEARPUBLISH:
                    case SolrConstants.PLACEPUBLISH:
                        if (HTML_STRONG_PUBLISHED.length() == placeAndTime.length()) {
                            placeAndTime = new StringBuilder(placeAndTime).append(value).toString();
                        } else {
                            placeAndTime = new StringBuilder(placeAndTime).append(", ").append(value).toString();
                        }
                        break;
                    case SolrConstants.URN:
                        urn = new StringBuilder("<strong>URL: </strong><a href=\"").append(rootPath)
                                .append("/resolver?urn=")
                                .append(value)
                                .append("\">")
                                .append(value)
                                .append("</a>")
                                .append(StringConstants.HTML_BR)
                                .toString();
                        break;
                    case SolrConstants.PI:
                        pi = (String) value;
                        break;
                    case SolrConstants.TITLE:
                        if (StringUtils.isEmpty(label)) {
                            label = (String) value;
                        }
                        break;
                    case SolrConstants.FILENAME, SolrConstants.THUMBNAIL:
                        if (StringUtils.isEmpty(thumbnail)) {
                            thumbnail = (String) value;
                        }
                        break;
                    case SolrConstants.DOCSTRCT:
                        if (StringUtils.isEmpty(label)) {
                            label = (String) value;
                            label = ViewerResourceBundle.getTranslation(label, locale);
                        }
                        break;
                    case SolrConstants.ACCESSCONDITION:
                        accessConditions.addAll(SolrTools.getMetadataValues(doc, field));
                        break;
                    default: // nothing
                }
            }
            if (HTML_STRONG_PUBLISHED.length() == placeAndTime.length()) {
                placeAndTime = "";
            } else {
                placeAndTime = new StringBuilder(placeAndTime).append("<br />").toString();
            }

            String recordUrl = DataManager.getInstance().getUrlBuilder().buildPageUrl(pi, pageNo, null, pageType, true);

            String imageUrl = BeanUtils.getImageDeliveryBean().getThumbs().getThumbnailUrl(doc, thumbWidth, thumbHeight);

            // Set access denied image
            if (!accessConditions.isEmpty() && !(accessConditions.size() == 1 && SolrConstants.OPEN_ACCESS_VALUE.equals(accessConditions.get(0)))) {
                AccessPermission accessPermission = AccessConditionUtils.getAccessPermission(pi, thumbnail, IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);
                if (accessPermission != null && !accessPermission.isGranted()) {
                    logger.trace("{} does not allow thumbnail display.", pi);
                    imageUrl = null;
                    // Custom access denied image
                    if (accessPermission.getAccessDeniedPlaceholderInfo() != null) {
                        AccessDeniedInfoConfig placeholderInfo = accessPermission.getAccessDeniedPlaceholderInfo().get(locale.getLanguage());
                        if (placeholderInfo != null && StringUtils.isNotEmpty(placeholderInfo.getImageUri())) {
                            imageUrl = placeholderInfo.getImageUri();
                            logger.trace("{} has custom access denied image: {}", pi, imageUrl);
                        }
                    }

                    // Default access denied image
                    if (StringUtils.isEmpty(imageUrl)) {
                        NavigationHelper nh = BeanUtils.getNavigationHelper();
                        if (nh == null) {
                            nh = new NavigationHelper();
                        }
                        imageUrl = nh.getApplicationUrl() + "resources/images/access_denied.png";
                    }
                }
            }

            String imageHtmlElement = null;
            if (StringUtils.isNotEmpty(pi) && StringUtils.isNotEmpty(imageUrl)) {
                imageHtmlElement = new StringBuilder("<a href=\"").append(rootPath)
                        .append('/')
                        .append(recordUrl)
                        .append("\">")
                        .append("<img style=\"margin-right:10px;\" src=\"")
                        .append(imageUrl)
                        .append("\" align=\"left\" border=\"0\" /></a>")
                        .toString();
            }

            entry.setAuthor(authorRss);
            entry.setTitle(label);
            entry.setLink(rootPath + "/" + recordUrl);
            if (modified != null) {
                try {
                    entry.setPublishedDate(new Date(modified));
                    entry.setUpdatedDate(entry.getPublishedDate());
                } catch (NumberFormatException e) {
                    logger.error(e.getMessage());
                }
            }
            //            description.setType(StringConstants.MIMETYPE_TEXT_HTML);
            descValue = new StringBuilder(imageHtmlElement != null
                    ? new StringBuilder(imageHtmlElement).append("<div style=\"display:block;margin-left:5px;\">").toString() : "").append("<p>")
                            .append(bookSeries)
                            .append(author)
                            .append(publisher)
                            .append(placeAndTime)
                            .append(urn)
                            .append("</p></div>")
                            .toString();
            description.setValue(descValue);
            entry.setDescription(description);

            entries.add(entry);
        }
        feed.setEntries(entries);

        return feed;
    }

    /**
     * Loads the structure element document that owns the given page document.
     *
     * @param index index access of the feed
     * @param pageDoc page document
     * @return Owner structure element document; null if the page has no owner or the owner was not found
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private static SolrDocument findOwnerDoc(IndexAccess index, SolrDocument pageDoc) throws PresentationException, IndexUnreachableException {
        String query = buildOwnerQuery(pageDoc);
        if (query == null) {
            return null;
        }
        List<SolrDocument> ownerDocs = index.search(query, 0, 1, null, null, Arrays.asList(FIELDS)).getResults();
        return ownerDocs.isEmpty() ? null : ownerDocs.get(0);
    }

    /**
     * Builds the query for the structure element document that owns the given page document. Pages reference their owner via IDDOC_OWNER;
     * IDDOC_PARENT only exists on structure element documents.
     *
     * @param pageDoc page document
     * @return Solr query for the owner structure element document; null if the page has no IDDOC_OWNER
     * @should build query from IDDOC_OWNER
     * @should return null if page has no owner
     */
    static String buildOwnerQuery(SolrDocument pageDoc) {
        String ownerIddoc = SolrTools.getSingleFieldStringValue(pageDoc, SolrConstants.IDDOC_OWNER);
        if (StringUtils.isBlank(ownerIddoc)) {
            return null;
        }
        return SolrConstants.IDDOC + ":\"" + ownerIddoc + '"';
    }

    /**
     * @param doc Solr document to extract the representative page number from
     * @return Representative page number, if found in doc; otherwise 1
     */
    private static int getRepresentativePageNumber(SolrDocument doc) {
        if (doc.containsKey(SolrConstants.THUMBPAGENO)) {
            Integer pageNo = SolrTools.getSingleFieldIntegerValue(doc, SolrConstants.THUMBPAGENO);
            if (pageNo != null) {
                return pageNo;
            }
        }

        return 1;
    }

    /**
     * createRssFeed.
     *
     * @param rootPath base URL of the viewer instance
     * @param query Solr query string to select feed entries
     * @param rssFeedItems maximum number of feed items to return
     * @return the generated RSS Channel containing the matching entries
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws DAOException if a database error occurs
     * @should return non-null Channel with requested number of items
     */
    public static Channel createRssFeed(String rootPath, String query, int rssFeedItems)
            throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        return createRssFeed(rootPath, query, null, rssFeedItems, null, null, true);
    }

    /**
     * createRssFeed.
     *
     * @param rootPath base URL of the viewer instance
     * @param query Solr query string to select feed entries
     * @param filterQueries additional Solr filter queries to restrict results
     * @param rssFeedItems maximum number of feed items to return
     * @param language BCP-47 language tag for feed language and translations
     * @param sortField Solr field name used for sorting
     * @param sortDescending true to sort descending; false for ascending
     * @return the generated RSS Channel containing the matching entries with the given language and sort order
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws DAOException if a database error occurs
     * @should produce feed correctly
     */
    public static Channel createRssFeed(String rootPath, String query, List<String> filterQueries, int rssFeedItems, String language,
            final String sortField, boolean sortDescending)
            throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        return createRssFeed(IndexAccess.filtered(), rootPath, query, filterQueries, rssFeedItems, language, sortField, sortDescending);
    }

    /**
     * Creates an RSS channel on the given index access.
     *
     * @param index index access for the feed items and their lookups
     * @param rootPath base URL of the viewer instance
     * @param query Solr query string to select feed entries
     * @param filterQueries additional Solr filter queries to restrict results
     * @param rssFeedItems maximum number of feed items to return
     * @param language BCP-47 language tag for feed language and translations
     * @param sortField Solr field name used for sorting
     * @param sortDescending true to sort descending; false for ascending
     * @return the generated RSS Channel containing the matching entries with the given language and sort order
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @throws ViewerConfigurationException if any.
     * @throws DAOException if a database error occurs
     */
    public static Channel createRssFeed(IndexAccess index, String rootPath, String query, List<String> filterQueries, int rssFeedItems,
            String language, final String sortField, boolean sortDescending)
            throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        Locale locale = null;
        if (StringUtils.isNotBlank(language)) {
            locale = Locale.forLanguageTag(language);
        }
        if (locale == null) {
            locale = ViewerResourceBundle.getDefaultLocale();
        }

        Channel feed = new Channel();
        feed.setTitle(DataManager.getInstance().getConfiguration().getRssTitle());
        feed.setLink(rootPath);
        feed.setDescription(DataManager.getInstance().getConfiguration().getRssDescription());
        feed.setLanguage(locale.getLanguage());
        feed.setCopyright(DataManager.getInstance().getConfiguration().getRssCopyrightText());
        feed.setPubDate(new Date());

        String sortOrder = sortDescending ? "desc" : "asc";

        SolrDocumentList docs = index
                .search(query, 0, limitItems(rssFeedItems),
                        Collections.singletonList(new StringPair(sortField == null ? SolrConstants.DATECREATED : sortField, sortOrder)), null,
                        getFieldsWithTranslation(locale), filterQueries, null)
                .getResults();
        if (docs == null || docs.isEmpty()) {
            logger.trace("No hits");
            return feed;
        }

        for (SolrDocument doc : docs) {
            String docType = (String) doc.getFieldValue(SolrConstants.DOCTYPE);
            boolean anchor = doc.containsKey(SolrConstants.ISANCHOR) && ((Boolean) doc.getFieldValue(SolrConstants.ISANCHOR));
            boolean child = !anchor
                    && (DocType.DOCSTRCT.name().equals(docType) || doc.getFieldValue(SolrConstants.LOGID) != null)
                    && (!doc.containsKey(SolrConstants.ISWORK) || !((Boolean) doc.getFieldValue(SolrConstants.ISWORK)));
            boolean page = DocType.PAGE.name().equals(docType) || doc.containsKey(SolrConstants.ORDER);
            SolrDocument topDoc = null;
            SolrDocument ownerDoc = null;
            if (child || page) {
                // Find top level docstruct to extract metadata such as DATECREATED
                List<SolrDocument> topDocs = index
                        .search(new StringBuilder(SolrConstants.PI).append(':').append(doc.getFieldValue(SolrConstants.PI_TOPSTRUCT)).toString(), 0,
                                1, null, null, Arrays.asList(FIELDS))
                        .getResults();
                if (!topDocs.isEmpty()) {
                    topDoc = topDocs.get(0);
                }
                if (page) {
                    // Find page owner docstruct to extract its metadata
                    ownerDoc = findOwnerDoc(index, doc);
                }
            }

            String pi = (String) doc.getFirstValue(SolrConstants.PI_TOPSTRUCT);
            RssItem entry = new RssItem();
            Description description = new Description();
            String label = "";
            Long modified = null;
            String author = "";
            String authorRss = "";
            String publisher = "";
            StringBuilder sbPlaceAndTime = new StringBuilder();
            String thumbnail = "";
            String urn = "";
            String urnLink = "";
            String bookSeries = "";
            String shelfmark = "";
            List<String> accessConditions = new ArrayList<>();

            int pageNo = getRepresentativePageNumber(doc);
            int thumbWidth = DataManager.getInstance().getConfiguration().getThumbnailsWidth();
            int thumbHeight = DataManager.getInstance().getConfiguration().getThumbnailsHeight();
            boolean hasImages = SolrTools.isHasImages(doc);
            String docStructType = (String) doc.getFieldValue(SolrConstants.DOCSTRCT);
            String mimeType = (String) doc.getFieldValue(SolrConstants.MIMETYPE);
            PageType pageType = DocType.ARCHIVE.name().equals(docType) ? PageType.archive
                    : PageType.determinePageType(docStructType, mimeType, anchor, hasImages, false);
            entry.setDocType(ViewerResourceBundle.getTranslation(docStructType, locale));

            for (String field : FIELDS) {
                Object value = doc.getFirstValue(field);
                Optional<Object> translatedValue = Optional.ofNullable(doc.getFirstValue(field + "_LANG_" + locale.getLanguage().toUpperCase()));
                value = translatedValue.orElse(value);
                // If the doc has no field value, try the owner doc (in case of pages)
                if (value == null && ownerDoc != null) {
                    value = ownerDoc.getFirstValue(field);
                }
                // If there is still no value, try the root doc
                if (value == null && topDoc != null) {
                    value = topDoc.getFirstValue(field);
                }
                if (value != null) {
                    switch (field) {
                        case SolrConstants.LABEL:
                            // It is important that LABEL comes before PI_PARENT in the static field list!
                            label = (String) value;
                            break;
                        case SolrConstants.PI_PARENT:
                            // For a volume, prepend the anchor (book series) label. Resolve the anchor by its stable
                            // PI (the anchor's IDDOC may have changed since this volume was indexed).
                            // TODO This query is executed O(size of feed) times.
                            SolrDocumentList hits = index
                                    .search(new StringBuilder(SolrConstants.PI).append(":\"").append(value).append('"').toString(), 1, null,
                                            Collections.singletonList(SolrConstants.LABEL));
                            if (hits != null && hits.getNumFound() > 0) {
                                SolrDocument parent = hits.get(0);
                                Object fieldParentLabel = parent.getFieldValue(SolrConstants.LABEL);
                                if (fieldParentLabel != null) {
                                    label = new StringBuilder((String) fieldParentLabel).append("; ").append(label).toString();
                                    bookSeries = fieldParentLabel.toString();
                                }
                            }
                            break;
                        case SolrConstants.PERSON_ONEFIELD:
                            authorRss = (String) value;
                            author = value.toString();
                            break;
                        case SolrConstants.PUBLISHER:
                            publisher = value.toString();
                            break;
                        case SolrConstants.DATECREATED:
                            modified = (Long) value;
                            break;
                        case SolrConstants.YEARPUBLISH:
                        case SolrConstants.PLACEPUBLISH:
                            if (sbPlaceAndTime.length() > 0) {
                                sbPlaceAndTime.append(", ");
                            }
                            sbPlaceAndTime.append(value);
                            break;
                        case SolrConstants.URN:
                            urn = value.toString();
                            urnLink = new StringBuilder().append(rootPath).append("/resolver?urn=").append(value).toString();
                            break;
                        case SolrConstants.PI:
                            pi = (String) value;
                            break;
                        case SolrConstants.TITLE:
                            if (StringUtils.isEmpty(label)) {
                                label = (String) value;
                            }
                            break;
                        case SolrConstants.FILENAME:
                        case SolrConstants.THUMBNAIL:
                            if (StringUtils.isEmpty(thumbnail)) {
                                thumbnail = (String) value;
                            }
                            break;
                        case SolrConstants.DOCSTRCT:
                            if (StringUtils.isEmpty(label)) {
                                label = (String) value;
                                label = ViewerResourceBundle.getTranslation(label, locale);
                            }
                            break;
                        case "MD_SHELFMARK":
                            shelfmark = value.toString();
                            break;
                        case SolrConstants.ACCESSCONDITION:
                            accessConditions.addAll(SolrTools.getMetadataValues(doc, field));
                            break;
                        default: // nothing
                    }
                }
            }

            String link = createLink(rootPath, pi, pageNo, pageType);

            description.setImage(BeanUtils.getImageDeliveryBean().getThumbs().getThumbnailUrl(doc, thumbWidth, thumbHeight));

            if (modified != null) {
                SimpleDateFormat format = new SimpleDateFormat(DATE_FORMAT_STRING);
                String imported = format.format(new Date(modified));
                description.addMetadata(new RssMetadata(ViewerResourceBundle.getTranslation("DATECREATED", locale), imported));
            }

            if (!sbPlaceAndTime.isEmpty()) {
                description.addMetadata(new RssMetadata(ViewerResourceBundle.getTranslation("rss_published", locale), sbPlaceAndTime.toString()));
            }
            if (StringUtils.isNotBlank(bookSeries)) {
                description.addMetadata(new RssMetadata(ViewerResourceBundle.getTranslation("rss_bookSeries", locale), bookSeries));
            }
            if (StringUtils.isNotBlank(author)) {
                description.addMetadata(new RssMetadata(ViewerResourceBundle.getTranslation("MD_AUTHOR", locale), author));
            }
            if (StringUtils.isNotBlank(publisher)) {
                description.addMetadata(new RssMetadata(ViewerResourceBundle.getTranslation("MD_PUBLISHER", locale), publisher));
            }
            if (StringUtils.isNotBlank(urn)) {
                description.addMetadata(new RssMetadata(ViewerResourceBundle.getTranslation("rss_url", locale), urn, urnLink));
            }
            if (StringUtils.isNotBlank(shelfmark)) {
                description.addMetadata(new RssMetadata(ViewerResourceBundle.getTranslation("MD_SHELFMARK", locale), shelfmark));
            }
            entry.setDescription(description);

            if (StringUtils.isNotBlank(authorRss)) {
                entry.setCreator(authorRss);
            }
            entry.setTitle(label);
            entry.setLink(link);
            if (modified != null) {
                try {
                    entry.setPubDate(new Date(modified));
                } catch (NumberFormatException e) {
                    logger.error(e.getMessage());
                }
            }

            if (!accessConditions.isEmpty() && !(accessConditions.size() == 1 && SolrConstants.OPEN_ACCESS_VALUE.equals(accessConditions.get(0)))) {
                AccessPermission accessPermission = AccessConditionUtils.getAccessPermission(pi, thumbnail, IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);
                entry.setAccessPermissionThumbnail(accessPermission);
            }

            feed.addItem(entry);
        }

        return feed;
    }

    /**
     * createLink.
     *
     * @param rootPath base URL of the viewer instance
     * @param pi persistent identifier of the record
     * @param pageNo representative page number for URL construction
     * @param pageType viewer page type determining the URL pattern
     * @return fully qualified URL to the record page
     */
    public static String createLink(String rootPath, String pi, int pageNo, PageType pageType) {
        return new StringBuilder().append(rootPath)
                .append('/')
                .append(DataManager.getInstance().getUrlBuilder().buildPageUrl(pi, pageNo, null, pageType, true))
                .toString();
    }

    /**
     * @param language BCP-47 language tag for feed language and translations
     * @param maxHits maximum number of feed items to return
     * @param subtheme subtheme/partner identifier to filter results
     * @param query optional Solr query string to filter results
     * @param facets active facet string to apply as filter queries
     * @param servletRequest HTTP servlet request used to determine base URL and locale
     * @param sortField Solr field name used for sorting
     * @param sortDescending true to sort descending; false for ascending
     * @return {@link Channel}
     * @throws ContentLibException if the requested content cannot be processed
     */
    public static Channel createRssResponse(final String language, final Integer maxHits, String subtheme, final String query, String facets,
            HttpServletRequest servletRequest, String sortField, boolean sortDescending) throws ContentLibException {
        try {
            String q = createQuery(query, null, subtheme, false);
            if (StringUtils.isNotBlank(q)) {
                q = SearchHelper.buildFinalQuery(q, false, servletRequest, SearchAggregationType.NO_AGGREGATION);
            }

            // Optional faceting
            List<String> filterQueries = null;
            if (StringUtils.isNotBlank(facets)) {
                SearchFacets searchFacets = new SearchFacets();
                searchFacets.setActiveFacetString(facets);
                filterQueries = searchFacets.generateFacetFilterQueries(true);
            }

            return RSSFeed.createRssFeed(IndexAccess.filtered(servletRequest), ServletUtils.getServletPathWithHostAsUrlFromRequest(servletRequest),
                    q, filterQueries, maxHits != null ? maxHits : DataManager.getInstance().getConfiguration().getRssFeedItems(),
                    language != null ? language : servletRequest.getLocale().getLanguage(),
                    sortField, sortDescending);
        } catch (PresentationException e) {
            // Treat Solr syntax errors caused by invalid query parameters as bad requests (400)
            if (e.getMessage() != null && e.getMessage().startsWith("Bad query")) {
                throw new IllegalRequestException(e.getMessage());
            }
            throw new ContentLibException(e.toString());
        } catch (IndexUnreachableException e) {
            // Solr reports some parse errors (e.g. invalid query syntax) as IndexUnreachableException
            // when the error message is not matched by SolrTools.isQuerySyntaxError().
            // Return 400 Bad Request so the client knows the query is malformed, not a server fault.
            if (e.getMessage() != null && e.getMessage().contains("Error from server")) {
                throw new IllegalRequestException(e.getMessage());
            }
            throw new ContentLibException(e.toString());
        } catch (ViewerConfigurationException | DAOException e) {
            throw new ContentLibException(e.toString());
        }
    }

    /**
     *
     * @param language BCP-47 language tag for feed language and translations
     * @param maxHits maximum number of feed items to return
     * @param subtheme subtheme/partner identifier to filter results
     * @param query optional Solr query string to filter results
     * @param facets active facet string to apply as filter queries
     * @param servletRequest HTTP servlet request used to determine base URL and locale
     * @param sortField Solr field name used for sorting
     * @param sortDescending true to sort descending; false for ascending
     * @return RSS feed as {@link String}
     * @throws ContentLibException if the requested content cannot be processed
     */
    public static String createRssFeedString(final String language, final Integer maxHits, String subtheme, final String query, String facets,
            HttpServletRequest servletRequest, String sortField, boolean sortDescending)
            throws ContentLibException {
        try {
            SyndFeedOutput output = new SyndFeedOutput();
            return output
                    .outputString(createRssFeed(language, maxHits, subtheme, query, facets, servletRequest, sortField, sortDescending));

        } catch (PresentationException e) {
            // Treat Solr syntax errors caused by invalid query parameters as bad requests (400)
            if (e.getMessage() != null && e.getMessage().startsWith("Bad query")) {
                throw new IllegalRequestException(e.getMessage());
            }
            throw new ContentLibException(e.toString());
        } catch (IndexUnreachableException e) {
            // Solr reports some parse errors (e.g. invalid query syntax) as IndexUnreachableException
            // when the error message is not matched by SolrTools.isQuerySyntaxError().
            // Return 400 Bad Request so the client knows the query is malformed, not a server fault.
            if (e.getMessage() != null && e.getMessage().contains("Error from server")) {
                throw new IllegalRequestException(e.getMessage());
            }
            throw new ContentLibException(e.toString());
        } catch (ViewerConfigurationException | DAOException | FeedException e) {
            throw new ContentLibException(e.toString());
        }
    }

    /**
     *
     * @param language BCP-47 language tag for feed language and translations
     * @param maxHits maximum number of feed items to return
     * @param subtheme subtheme/partner identifier to filter results
     * @param query optional Solr query string to filter results
     * @param facets active facet string to apply as filter queries
     * @param servletRequest HTTP servlet request used to determine base URL and locale
     * @param sortField Solr field name used for sorting
     * @param sortDescending true to sort descending; false for ascending
     * @return {@link SyndFeed}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws DAOException if a database error occurs
     */
    public static SyndFeed createRssFeed(final String language, final Integer maxHits, String subtheme, final String query, String facets,
            HttpServletRequest servletRequest, String sortField, boolean sortDescending)
            throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        IndexAccess index = IndexAccess.filtered(servletRequest);
        String q = createQuery(query, null, subtheme, false);
        List<String> filterQueries = new ArrayList<>();
        if (StringUtils.isNotBlank(q)) {
            q = SearchHelper.buildFinalQuery(index, q, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
            filterQueries.addAll(SearchHelper.getAggregationScopeFilterQueries(SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
        }

        // Optional faceting
        if (StringUtils.isNotBlank(facets)) {
            SearchFacets searchFacets = new SearchFacets();
            searchFacets.setActiveFacetString(facets);
            filterQueries.addAll(searchFacets.generateFacetFilterQueries(true));
        }

        return RSSFeed.createRss(index, ServletUtils.getServletPathWithHostAsUrlFromRequest(servletRequest), q,
                filterQueries,
                language != null ? language : servletRequest.getLocale().getLanguage(),
                maxHits != null ? maxHits : DataManager.getInstance().getConfiguration().getRssFeedItems(), sortField, sortDescending);

    }

    /**
     *
     * @param query optional caller-supplied Solr query; if blank a default query is built
     * @param bookshelfId ID of the bookmark list for a bookshelf RSS feed, or null
     * @param partnerId subtheme/partner identifier used to restrict results
     * @param addSuffixes true to append the static query and collection blacklist suffixes to the query
     * @return Generated Solr query
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws DAOException if a database error occurs
     */
    private static String createQuery(final String query, Long bookshelfId, String partnerId, boolean addSuffixes)
            throws PresentationException, DAOException {
        // Build query, if none given
        String q = query;
        if (StringUtils.isEmpty(q)) {
            if (bookshelfId != null) {
                // Bookshelf RSS feed
                BookmarkList bookshelf = DataManager.getInstance().getDao().getBookmarkList(bookshelfId);
                if (bookshelf == null) {
                    throw new PresentationException("Requested bookshelf not found: " + bookshelfId);
                }
                if (!bookshelf.isIsPublic()) {
                    throw new PresentationException("Requested bookshelf not public: " + bookshelfId);
                }
                q = bookshelf.generateSolrQueryForItems();
            } else {
                // Main RSS feed
                q = "+" + SolrConstants.ISWORK + ":true" + " -" + SolrConstants.SOURCEDOCFORMAT + ":CMS";
            }
        }

        StringBuilder sbQuery = new StringBuilder();
        sbQuery.append("(").append(q).append(")");

        if (StringUtils.isNotBlank(partnerId)) {
            sbQuery.append(" AND ")
                    .append(DataManager.getInstance().getConfiguration().getSubthemeDiscriminatorField())
                    .append(':')
                    .append(partnerId.trim());
        }

        if (addSuffixes) {
            sbQuery.append(
                    SearchHelper.getScopeSuffixes(false, true, true));
        }

        return sbQuery.toString();
    }
}