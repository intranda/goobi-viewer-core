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
package io.goobi.viewer.model.bookmark;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Locale;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrException;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.metadata.MetadataElement;
import io.goobi.viewer.model.search.BrowseElement;
import io.goobi.viewer.model.search.SearchHit;
import io.goobi.viewer.model.search.SearchHitFactory;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Represents a single bookmark entry linking a user to a specific record or page.
 */
@Entity
@Table(name = "bookshelf_items")
@JsonInclude(Include.NON_NULL)
// Explicitly declare type=object so OpenAPI/schemathesis won't treat this schema
// as accepting primitive values (e.g. 0) as valid request bodies.
@Schema(type = "object")
public class Bookmark implements Serializable {

    private static final long serialVersionUID = 9047168382986927374L;

    private static final Logger logger = LogManager.getLogger(Bookmark.class);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "bookshelf_item_id")
    private Long id;

    @JsonIgnore
    @ManyToOne
    @JoinColumn(name = "bookshelf_id", nullable = false)
    private BookmarkList bookmarkList;

    @Column(name = "name", columnDefinition = "LONGTEXT")
    private String name;

    @Column(name = "description", columnDefinition = "LONGTEXT")
    private String description;

    @Column(name = "pi")
    private String pi;

    @Column(name = "logid")
    private String logId;

    @Column(name = "page_order")
    private Integer order;

    @Column(name = "urn")
    private String urn;

    @Column(name = "date_added")
    @JsonSerialize(using = LocalDateTimeSerializer.class)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime dateAdded;

    @Transient
    private String url;

    @Transient
    private BrowseElement browseElement = null;

    @Transient
    private Boolean hasImages = null;

    /**
     * Empty constructor.
     */
    public Bookmark() {
        // the emptiness inside
    }

    /**
     * Creates a new Bookmark instance.
     *
     * @param pi persistent identifier of the record
     * @param mainTitle main title of the bookmarked record
     * @param name display name for this bookmark
     */
    public Bookmark(String pi, String mainTitle, String name) {
        this.pi = pi;
        this.name = name;
        this.dateAdded = DateTools.now();
    }

    /**
     * Creates a new bookmark based in book pi, section logId and page order logId and order my be empty or null, if only the book itself is
     * references. PI must be non-empty, otherwise a NullPointerException is thrown The item name will be inferred from the book/section title from
     * Solr. If that fails, an IndexUnreachableException or PresentationException is thrown
     *
     * @param pi persistent identifier of the record
     * @param logId structural element log ID, may be null or empty
     * @param order page order number, may be null
     * @throws java.lang.NullPointerException if pi is null or blank
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public Bookmark(String pi, String logId, Integer order) throws IndexUnreachableException, PresentationException {
        this.pi = pi;
        this.logId = logId;
        this.order = order;
        this.name = getDocumentTitle();
        this.dateAdded = DateTools.now();
    }

    /**
     * Creates a new bookmark based in book pi, section logId and page order logId and order my be empty or null, if only the book itself is
     * references. PI must be non-empty, otherwise a NullPointerException is thrown The item name will be inferred from the book/section title from
     * Solr. If that fails, an IndexUnreachableException or PresentationException is thrown
     *
     * @param pi persistent identifier of the record
     * @param logId structural element log ID, may be null or empty
     * @param order page order number, may be null
     * @param ignoreMissingSolrDoc should be false, unless arbitrary pi/logid values should be allowed (e.g. for testing)
     * @throws java.lang.NullPointerException if pi is null or blank
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public Bookmark(String pi, String logId, Integer order, boolean ignoreMissingSolrDoc) throws IndexUnreachableException, PresentationException {
        this.pi = pi;
        this.logId = logId;
        this.order = order;
        try {
            this.name = getDocumentTitle();
        } catch (SolrException | IndexUnreachableException | PresentationException e) {
            if (ignoreMissingSolrDoc) {
                this.name = "";
            } else {
                throw e;
            }
        }
        this.dateAdded = DateTools.now();
    }

    /** {@inheritDoc} */
    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + ((id == null) ? 0 : id.hashCode());
        return result;
    }

    /** {@inheritDoc} */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        Bookmark other = (Bookmark) obj;
        return bothEqualOrBlank(this.pi, other.pi) && bothEqualOrBlank(this.logId, other.logId) && bothEqualOrNull(this.order, other.order);
    }

    /**
     * bothEqualOrNull.
     *
     * @param o1 first object to compare
     * @param o2 second object to compare
     * @return true if both objects are null or if o1 equals o2, false otherwise
     */
    public boolean bothEqualOrNull(Object o1, Object o2) {
        if (o1 == null) {
            return o2 == null;
        }
        return o1.equals(o2);
    }

    /**
     * bothEqualOrBlank.
     *
     * @param o1 first string to compare
     * @param o2 second string to compare
     * @return true if both strings are blank or if they are equal after trimming, false otherwise
     */
    public boolean bothEqualOrBlank(String o1, String o2) {
        if (StringUtils.isBlank(o1)) {
            return StringUtils.isBlank(o2);
        } else if (StringUtils.isBlank(o2)) {
            return false;
        } else {
            return o1.trim().equals(o2.trim());
        }
    }

    /**
     * Returns the image view URL for this bookmark. If this is the first call, the url is constructed first.
     *
     * @return The URL as string.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public String getUrl() throws PresentationException, IndexUnreachableException {
        if (url != null) {
            return url;
        }

        StringBuilder sb = new StringBuilder();
        if (StringUtils.isNotEmpty(urn)) {
            sb.append("/resolver?identifier=").append(urn);
        } else {
            sb.append("/piresolver?id=").append(pi);
            if (order != null) {
                sb.append("&page=").append(order);
            }
        }
        url = sb.toString();

        // logger.debug("URL: {}", url); //NOSONAR Debug
        return url;
    }

    /**
     * Returns the URL to the representative image thumbnail for the record represented by this item.
     *
     * @return the thumbnail URL for the representative image of this bookmarked record at default dimensions
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String getRepresentativeImageUrl() throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        int width = 90;
        int height = 120;
        return getRepresentativeImageUrl(width, height);
    }

    /**
     * Returns the URL to the representative image thumbnail for the record represented by this item.
     *
     * @param width desired thumbnail width in pixels
     * @param height desired thumbnail height in pixels
     * @return the thumbnail URL for the representative image of this bookmarked record scaled to the given dimensions
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String getRepresentativeImageUrl(int width, int height)
            throws PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        ThumbnailHandler thumbs = BeanUtils.getImageDeliveryBean().getThumbs();
        if (order != null) {
            return thumbs.getThumbnailUrl(order, pi, width, height);
        }

        return thumbs.getThumbnailUrl(pi, width, height);
    }

    /**
     * Retrieves the documents title from the Solr index using the stored pi and - if nonempty - the logId.
     *
     * @return the title of the bookmarked document as retrieved from the Solr index
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    @JsonIgnore
    public String getDocumentTitle() throws IndexUnreachableException, PresentationException {
        logger.trace("getDocumentTitle: {}/{}", pi, logId);
        IndexAccess index = IndexAccess.filtered();
        String iddoc = null;
        if (StringUtils.isNoneBlank(pi, logId)) {
            iddoc = index.getIddocByLogid(pi, logId);
        } else if (StringUtils.isNotBlank(pi)) {
            iddoc = index.getIddocFromIdentifier(pi);
        }

        String title = "";
        if (iddoc != null) {
            SolrDocument doc = index.getDocumentByIddoc(iddoc.toString());
            if (doc != null) {
                StructElement se = new StructElement(iddoc, doc);
                title = se.getDisplayLabel();
                return title;
            }
            throw new PresentationException("No document found with iddoc = " + iddoc);
        }
        throw new PresentationException("No iddoc found for pi = " + pi + " and logId = " + logId);
    }

    /*********************************** Getter and Setter ***************************************/

    /**
     * Getter for the field <code>id</code>.
     *
     * @return the database primary key of this bookmark
     */
    public Long getId() {
        return id;
    }

    /**
     * Setter for the field <code>id</code>.
     *
     * @param id the database ID to set
     */
    public void setId(Long id) {
        this.id = id;
    }

    /**
     * Getter for the field <code>bookmarkList</code>.
     *
     * @return the parent bookmark list this item belongs to
     */
    public BookmarkList getBookmarkList() {
        return bookmarkList;
    }

    /**
     * Setter for the field <code>bookmarkList</code>.
     *
     * @param bookmarkList the parent bookmark list this item belongs to
     */
    public void setBookmarkList(BookmarkList bookmarkList) {
        this.bookmarkList = bookmarkList;
    }

    /**
     * Getter for the field <code>pi</code>.
     *
     * @return the persistent identifier of the bookmarked record
     */
    // pi is required to identify the record; mark as required with minLength:1 so empty strings are rejected
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1)
    public String getPi() {
        return pi;
    }

    /**
     * Setter for the field <code>pi</code>.
     *
     * @param pi the persistent identifier of the bookmarked record
     */
    public void setPi(String pi) {
        this.pi = pi;
    }

    /**
     * Getter for the field <code>logId</code>.
     *
     * @return the METS logical structure ID identifying a specific section within the record
     */
    public String getLogId() {
        return logId;
    }

    /**
     * Setter for the field <code>logId</code>.
     *
     * @param logId the METS logical structure ID identifying a specific section within the record
     */
    public void setLogId(String logId) {
        this.logId = logId;
    }

    /**
     * Getter for the field <code>urn</code>.
     *
     * @return the URN identifying the bookmarked resource
     */
    public String getUrn() {
        return urn;
    }

    /**
     * Setter for the field <code>urn</code>.
     *
     * @param urn the URN identifying the bookmarked resource
     */
    public void setUrn(String urn) {
        this.urn = urn;
    }

    /**
     * Getter for the field <code>name</code>.
     *
     * @return the display name for this bookmark entry
     */
    public String getName() {
        return name;
    }

    /**
     * Setter for the field <code>name</code>.
     *
     * @param name the display name for this bookmark entry
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Getter for the field <code>description</code>.
     *
     * @return an optional description or note for this bookmark entry
     */
    public String getDescription() {
        return description;
    }

    /**
     * Setter for the field <code>description</code>.
     *
     * @param description an optional description or note for this bookmark entry
     */
    public void setDescription(String description) {
        this.description = description;
    }

    /**
     * Getter for the field <code>dateAdded</code>.
     *
     * @return the timestamp when this bookmark was added
     */
    // dateAdded is set server-side; mark as read-only so clients do not send it in request bodies
    // (LocalDateTime cannot deserialize ISO 8601 strings with timezone suffix like "2000-01-01T00:00:00Z")
    @Schema(accessMode = Schema.AccessMode.READ_ONLY)
    public LocalDateTime getDateAdded() {
        return dateAdded;
    }

    /**
     * Setter for the field <code>dateAdded</code>.
     *
     * @param dateAdded the timestamp when this bookmark was added
     */
    public void setDateAdded(LocalDateTime dateAdded) {
        this.dateAdded = dateAdded;
    }

    /**
     * Getter for the field <code>order</code>.
     *
     * @return the sort position of this bookmark within its list
     */
    public Integer getOrder() {
        return order;
    }

    /**
     * Setter for the field <code>order</code>.
     *
     * @param order the sort position of this bookmark within its list
     */
    public void setOrder(Integer order) {
        this.order = order;
    }

    @JsonIgnore
    public MetadataElement getMetadataElement() throws IndexUnreachableException {
        SolrDocument doc = retrieveSolrDocument();
        if (doc == null) {
            return null;
        }
        String iddoc = (String) doc.getFirstValue(SolrConstants.IDDOC);
        StructElement se = new StructElement(iddoc, doc);
        Locale sessionLocale = BeanUtils.getLocale();
        String selectedRecordLanguage = sessionLocale.getLanguage();
        try {
            return new MetadataElement().init(se, 0, sessionLocale).setSelectedRecordLanguage(selectedRecordLanguage);
        } catch (PresentationException e) {
            throw new IndexUnreachableException(e.getMessage());
        }
    }

    /**
     * @return SolrDocument
     * @throws PresentationException
     * @throws IndexUnreachableException
     */
    private SolrDocument retrieveSolrDocument() throws IndexUnreachableException {
        if (StringUtils.isBlank(pi)) {
            // Bookmarks that carry only a URN have no record document
            return null;
        }
        try {
            String query = getSolrQueryForDocument();
            return IndexAccess.filtered().getFirstDoc(query, null);
        } catch (PresentationException e) {
            throw new IndexUnreachableException(e.toString());
        }
    }

    /**
     * 0.
     * 
     * @return Generated Solr query
     */
    @JsonIgnore
    public String getSolrQueryForDocument() {
        String query = "+" + QueryInput.term(SolrConstants.PI_TOPSTRUCT, this.pi);
        if (StringUtils.isNotBlank(logId)) {
            return query + " +" + QueryInput.term(SolrConstants.LOGID, this.logId);
        }
        return query + " +(ISWORK:* OR ISANCHOR:*)";
    }

    /**
     * Returns the search hit element of the bookmarked document.
     *
     * @return browse element; null if the bookmark has no record identifier or the document is not found
     * @throws DAOException if any.
     * @throws IndexUnreachableException if any.
     * @should return null for bookmark without pi
     */
    @JsonIgnore
    public BrowseElement getBrowseElement() throws DAOException, IndexUnreachableException {
        if (this.browseElement == null) {
            try {
                SolrDocument doc = retrieveSolrDocument();
                if (doc != null) {
                    if (this.getOrder() != null) {
                        doc.setField(SolrConstants.ORDER, this.getOrder());
                    } else if (StringUtils.isNotBlank(this.getLogId())) {
                        doc.setField(SolrConstants.LOGID, this.getLogId());
                    }
                    Locale locale = BeanUtils.getLocale();
                    SearchHitFactory factory = new SearchHitFactory(null, null, null, 0, BeanUtils.getImageDeliveryBean().getThumbs(), locale);
                    SearchHit sh = factory.createSearchHit(doc, null, null, null);
                    this.browseElement = sh.getBrowseElement();
                    try {
                        this.browseElement
                                .setThumbnailUrl(this.getRepresentativeImageUrl(DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                                        DataManager.getInstance().getConfiguration().getThumbnailsHeight()));
                    } catch (IndexUnreachableException | ViewerConfigurationException | DAOException e) {
                        logger.error("Unable to set thumbnail url of browseElement to bookmark thumbnail url: {}", e.toString());
                    }

                }
            } catch (PresentationException e) {
                throw new IndexUnreachableException(e.toString());
            }
        }

        return this.browseElement;
    }

    @JsonIgnore
    public boolean isHasImages() {
        try {
            if (this.hasImages == null) {
                //no action required
                if (this.browseElement != null) {
                    this.hasImages = this.browseElement.isHasImages();
                } else {
                    this.hasImages = isHasImagesFromSolr();
                }
            }
        } catch (IndexUnreachableException | PresentationException e) {
            logger.error("Unable to get browse element for bookmark", e);
            return false;
        }

        return this.hasImages;
    }

    private boolean isHasImagesFromSolr() throws IndexUnreachableException, PresentationException {
        if (StringUtils.isBlank(pi)) {
            return false;
        }
        SolrDocument doc = IndexAccess.filtered()
                .getFirstDoc(getSolrQueryForDocument(), Arrays.asList(SolrConstants.THUMBNAIL, SolrConstants.FILENAME));
        return SolrTools.isHasImages(doc);
    }
}
