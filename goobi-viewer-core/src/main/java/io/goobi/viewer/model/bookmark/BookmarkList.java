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
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.eclipse.persistence.annotations.PrivateOwned;
import org.json.JSONArray;
import org.json.JSONObject;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.RestApiManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.access.IndexAccess;

/**
 * Represents a named list of bookmarks owned by a user, optionally shareable with others.
 */
@Entity
@Table(name = "bookshelves")
@JsonInclude(Include.NON_NULL)
// Ignore unknown fields during deserialization so that read-only/computed properties
// present in the OpenAPI schema (e.g. filterQuery, escapedName) do not cause 400 errors
// when clients include them in PATCH/POST request bodies.
@JsonIgnoreProperties(ignoreUnknown = true)
// Explicitly declare type=object so OpenAPI/schemathesis won't treat this schema
// as accepting primitive values (e.g. 0) as valid request bodies.
@Schema(type = "object")
public class BookmarkList implements Serializable, Comparable<BookmarkList> {

    
    public static final String MIRADOR_LIB_PATH = "/resources/javascript/libs/mirador/";

    private static final long serialVersionUID = -3040539541804852903L;

    private static final Logger logger = LogManager.getLogger(BookmarkList.class);

    /** Shared, thread-safe source of randomness for share-key generation; reused to avoid costly re-seeding per call. */
    private static final SecureRandom SHARE_KEY_RANDOM = new SecureRandom();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "bookshelf_id")
    private Long id;

    @JoinColumn(name = "owner_id", nullable = false)
    @JsonIgnore
    private User owner;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description", columnDefinition = "LONGTEXT")
    private String description;

    @Column(name = "public")
    private boolean isPublic = false;

    // Field length had to be limited to 64 chars (SHA-256 length) because InnoDB only supports 767 bytes per index,
    // and the unique index will require 255*n bytes (where n depends on the charset)
    @Column(name = "share_key", unique = true, columnDefinition = "VARCHAR(64)")
    private String shareKey;

    @Column(name = "date_updated", nullable = true)
    @JsonIgnore
    private LocalDateTime dateUpdated;

    @OneToMany(mappedBy = "bookmarkList", fetch = FetchType.LAZY, cascade = CascadeType.ALL)
    @PrivateOwned
    private List<Bookmark> items = new ArrayList<>();

    /** UserGroups that may access this bookshelf. */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "bookshelf_group_shares", joinColumns = @JoinColumn(name = "bookshelf_id"),
            inverseJoinColumns = @JoinColumn(name = "user_group_id"))
    @JsonIgnore
    private List<UserGroup> groupShares = new ArrayList<>();

    /** {@inheritDoc} */
    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + (id == null ? 0 : id.hashCode());
        result = prime * result + (name == null ? 0 : name.hashCode());
        result = prime * result + (owner == null ? 0 : owner.hashCode());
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
        BookmarkList other = (BookmarkList) obj;
        if (id == null) {
            if (other.id != null) {
                return false;
            }
        } else {
            return id.equals(other.id);
        }
        if (name == null) {
            if (other.name != null) {
                return false;
            }
        } else if (!name.equals(other.name)) {
            return false;
        }
        if (getOwner() == null) {
            if (other.getOwner() != null) {
                return false;
            }
        } else if (!getOwner().equals(other.getOwner())) {
            return false;
        }
        return true;
    }

    /**
     * Descending order by dateUpdated.
     *
     * @param o the other bookmark list to compare to
     * @return a negative integer, zero, or a positive integer as this object is less than, equal to, or greater than the specified object
     */
    @Override
    public int compareTo(BookmarkList o) {
        if (dateUpdated != null) {
            if (o.getDateUpdated() == null) {
                return -1;
            }
            return dateUpdated.compareTo(o.getDateUpdated()) * -1;
        }

        return 1;
    }

    /**
     * Add bookshelf to list and save.
     *
     * @param item bookmark to add to this list
     * @return boolean if list changed
     */
    public boolean addItem(Bookmark item) {
        if (items == null) {
            items = new ArrayList<>();
        }

        if (item != null && !items.contains(item) && items.add(item)) {
            item.setBookmarkList(this);
            return true;
        }
        return false;
    }

    /**
     * Remove bookshelf from list and save.
     *
     * @param item bookmark to remove from this list
     * @return boolean if list changed
     */
    public boolean removeItem(Bookmark item) {
        if (items != null) {
            return items.remove(item);
        }
        return false;
    }

    /**
     * Add user group to list and save.
     *
     * @param group user group to grant shared access
     * @return boolean if list changed
     */
    public boolean addGroupShare(UserGroup group) {
        return group != null && !groupShares.contains(group) && groupShares.add(group);
    }

    /**
     * Remove user group from list and save.
     *
     * @param group user group to revoke shared access from
     * @return boolean if list changed
     */
    public boolean removeGroupShare(UserGroup group) {
        return groupShares != null && groupShares.remove(group);
    }

    /**
     * Returns a Solr query that would retrieve the Solr documents representing the items listed on this bookshelf.
     *
     * @should return correct query
     * @should match exactly the bookmarked records
     * @return the Solr query string matching all records in this bookmark list
     */
    public String generateSolrQueryForItems() {
        StringBuilder sb = new StringBuilder();
        if (items.isEmpty()) {
            return "-*:*";
        }
        for (Bookmark item : items) {
            if (StringUtils.isNotEmpty(item.getPi())) {
                if (StringUtils.isNotEmpty(item.getLogId())) {
                    // with LOGID
                    sb.append('(')
                            .append(SolrConstants.PI_TOPSTRUCT)
                            .append(':')
                            .append(item.getPi())
                            .append(SolrConstants.SOLR_QUERY_AND)
                            .append(SolrConstants.LOGID)
                            .append(':')
                            .append(item.getLogId())
                            .append(SolrConstants.SOLR_QUERY_AND)
                            .append(SolrConstants.DOCTYPE)
                            .append(':')
                            .append(DocType.DOCSTRCT.name())
                            .append(')');
                } else {
                    // just PI
                    sb.append('(').append(SolrConstants.PI).append(':').append(item.getPi()).append(')');
                }
                sb.append(" OR ");
            } else if (StringUtils.isNotEmpty(item.getUrn())) {
                sb.append('(')
                        .append(SolrConstants.URN)
                        .append(':')
                        .append(item.getUrn())
                        .append(SolrConstants.SOLR_QUERY_OR)
                        .append(SolrConstants.IMAGEURN)
                        .append(':')
                        .append(item.getUrn())
                        .append(") OR ");
            }
        }
        if (sb.length() >= 4) {
            sb.delete(sb.length() - 4, sb.length());
        }

        return sb.toString();
    }

    /**
     * isMayView.
     *
     * @param user user requesting view access; may be null for anonymous
     * @return true if the list is public, if the user is the owner, or if the list has been shared with the user, false otherwise
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public boolean isMayView(User user) {
        if (isPublic) {
            return true;
        }
        if (user == null) {
            return false;
        }
        if (user.equals(owner)) {
            return true;
        }
        // TODO This is expensive - cache shared lists somewhere
        try {
            if (BookmarkTools.getBookmarkListsSharedWithUser(user).contains(this)) {
                return true;
            }
        } catch (DAOException e) {
            logger.error(e.toString(), e);
            return false;
        }

        return false;
    }

    /**
     * isMayEdit.
     *
     * @param user user requesting edit access; may be null
     * @return true if the user is the owner or a member/owner of a group with which this list is shared, false otherwise
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public boolean isMayEdit(User user) throws DAOException {
        if (user == null) {
            return false;
        }
        if (owner != null && owner.equals(user)) {
            return true;
        }

        for (UserGroup ug : groupShares) {
            if (ug.getOwner().equals(user) || ug.getMembers().contains(user)) {
                return true;
            }
        }

        return false;
    }

    /*********************************** Getter and Setter ***************************************/

    /**
     * Getter for the field <code>id</code>.
     *
     * @return the database primary key of this bookmark list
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
     * Getter for the field <code>name</code>.
     *
     * @return the display name of this bookmark list
     */
    public String getName() {
        return name;
    }

    /**
     * Setter for the field <code>name</code>.
     *
     * @param name the display name of this bookmark list; leading and trailing whitespace is trimmed
     */
    public void setName(String name) {
        if (name != null) {
            this.name = name.trim();
        } else {
            this.name = name;
        }
    }

    /**
     * Getter for the field <code>description</code>.
     *
     * @return an optional description of this bookmark list
     */
    public String getDescription() {
        return description;
    }

    /**
     * Setter for the field <code>description</code>.
     *
     * @param description an optional description of this bookmark list
     */
    public void setDescription(String description) {
        this.description = description;
    }

    /**
     * hasDescription.
     *
     * @return true if this bookmark list has a non-blank description, false otherwise
     */
    public boolean hasDescription() {
        return StringUtils.isNotBlank(getDescription());
    }

    /**
     * Getter for the field <code>owner</code>.
     *
     * @return the user who owns this bookmark list
     */
    public User getOwner() {
        return owner;
    }

    /**
     * Setter for the field <code>owner</code>.
     *
     * @param owner the user who owns this bookmark list
     */
    public void setOwner(User owner) {
        this.owner = owner;
    }

    /**
     * isIsPublic.
     *
     * @return true if this bookmark list is publicly visible without authentication, false otherwise
     */
    public boolean isIsPublic() {
        return isPublic;
    }

    /**
     * getPublicString.
     *
     * @return the isPublic Value as a String <br>
     *         surrounded with ()
     */
    @JsonIgnore
    public String getPublicString() {
        String publicString = "";

        if (this.isPublic) {
            publicString = "(" + ViewerResourceBundle.getTranslation("public", null) + ")";
        }

        return publicString;
    }

    /**
     * Setter for the field <code>isPublic</code>.
     *
     * @param isPublic true to make this list publicly visible without authentication
     */
    public void setIsPublic(boolean isPublic) {
        this.isPublic = isPublic;
    }

    /**
     * Getter for the field <code>shareKey</code>.
     *
     * @return the unique key used to share this list via a public URL, or null if sharing is disabled
     */
    public String getShareKey() {
        return shareKey;
    }

    /**
     * Setter for the field <code>shareKey</code>.
     *
     * @param shareKey the unique key used to share this list via a public URL; null removes sharing
     */
    public void setShareKey(String shareKey) {
        this.shareKey = shareKey;
    }

    public boolean hasShareKey() {
        return this.shareKey != null;
    }

    /**
     * Generates a cryptographically strong, URL-safe share key for sharing the list via link.
     *
     * @should produce key matching the share-key validation pattern
     * @should produce different key on each invocation
     * @should produce key with at least 22 characters
     */
    public void generateShareKey() {
        byte[] bytes = new byte[24];
        SHARE_KEY_RANDOM.nextBytes(bytes);
        setShareKey(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    }

    /**
     * Removes the share key.
     */
    public void removeShareKey() {
        setShareKey(null);
    }

    
    public LocalDateTime getDateUpdated() {
        return dateUpdated;
    }

    
    public void setDateUpdated(LocalDateTime dateUpdated) {
        this.dateUpdated = dateUpdated;
    }

    /**
     * getNumItems.
     *
     * @return Number of items
     */
    // Computed field — read-only in OpenAPI schema so clients do not send it in request bodies
    @Schema(accessMode = Schema.AccessMode.READ_ONLY)
    public int getNumItems() {
        return items.size();
    }

    /**
     * Getter for the field <code>items</code>.
     *
     * @return the list of bookmarks contained in this bookmark list
     */
    public List<Bookmark> getItems() {
        return items;
    }

    /**
     * Setter for the field <code>items</code>.
     *
     * @param items the list of bookmarks contained in this bookmark list
     */
    public void setItems(List<Bookmark> items) {
        this.items = items;
    }

    /**
     * Getter for the field <code>groupShares</code>.
     *
     * @return the list of user groups with whom this bookmark list is shared
     */
    public List<UserGroup> getGroupShares() {
        if (groupShares == null) {
            groupShares = new ArrayList<>();
        }
        return groupShares;
    }

    /**
     * Setter for the field <code>groupShares</code>.
     *
     * @param groupShares the user groups that have shared access to this bookmark list
     */
    public void setGroupShares(List<UserGroup> groupShares) {
        this.groupShares = groupShares;
    }

    /**
     * getOwnerName.
     *
     * @return the display name of the owner of this bookmark list, or null if no owner is set
     */
    // Computed field — read-only in OpenAPI schema so clients do not send it in request bodies
    @Schema(accessMode = Schema.AccessMode.READ_ONLY)
    public String getOwnerName() {
        if (getOwner() != null) {
            return getOwner().getDisplayName();
        }
        return null;
    }

    /**
     * getMiradorJsonObject.
     *
     * @param applicationRoot a {@link java.lang.String} object.
     * @param restApiUrl base URL of the REST API for manifest links
     * @return the Mirador viewer JSON configuration object for this bookmark list
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @should generate Mirador JSON with data and windowObjects arrays matching bookmark count
     */
    public String getMiradorJsonObject(String applicationRoot, String restApiUrl)
            throws ViewerConfigurationException, IndexUnreachableException, PresentationException {
        // int cols = (int) Math.sqrt(items.size());
        int cols = (int) Math.ceil(Math.sqrt(items.size()));
        int rows = (int) Math.ceil(items.size() / (float) cols);

        JSONObject root = new JSONObject();
        root.put("id", "miradorViewer");
        root.put("layout", rows + "x" + cols);
        root.put("buildPath", applicationRoot + MIRADOR_LIB_PATH);

        JSONArray dataArray = new JSONArray();
        JSONArray windowObjectsArray = new JSONArray();
        String queryRoot = SolrConstants.DOCTYPE + ":" + DocType.DOCSTRCT + " AND " + SolrConstants.PI_TOPSTRUCT + ":";
        //        int row = 1;
        //        int col = 1;
        IndexAccess index = IndexAccess.filtered();
        for (Bookmark bi : items) {
            String pi = bi.getPi();
            String manifestUrl;
            if (RestApiManager.isLegacyUrl(restApiUrl)) {
                manifestUrl = getLegacyManifestUrl(pi);
            } else {
                manifestUrl = new ApiUrls(restApiUrl)
                        .path(ApiUrls.RECORDS_RECORD, ApiUrls.RECORDS_MANIFEST)
                        .params(pi)
                        .build();
            }
            boolean sidePanel = index.getHitCount(queryRoot + bi.getPi()) > 1;

            JSONObject dataItem = new JSONObject();
            dataItem.put("manifestUri", manifestUrl);
            dataItem.put("location", "Goobi viewer");
            dataArray.put(dataItem);

            JSONObject windowObjectItem = new JSONObject();
            windowObjectItem.put("loadedManifest", manifestUrl);
            //windowObjectItem.put("slotAddress", "row" + row + ".column" + col);
            windowObjectItem.put("sidePanel", sidePanel);
            windowObjectItem.put("sidePanelVisible", false);
            windowObjectItem.put("bottomPanel", false);
            windowObjectItem.put("viewType", "ImageView");
            windowObjectsArray.put(windowObjectItem);

            //            col++;
            //            if (col > cols) {
            //                col = 1;
            //                row++;
            //            }
        }
        root.put("data", dataArray);
        root.put("windowObjects", windowObjectsArray);

        return root.toString();
    }

    /**
     * @param pi persistent identifier of the record
     * @return Generated URL
     */
    public String getLegacyManifestUrl(String pi) {
        return new StringBuilder(DataManager.getInstance().getConfiguration().getIIIFApiUrl()).append("iiif/manifests/")
                .append(pi)
                .append("/manifest")
                .toString();
    }

    /**
     * getFilterQuery.
     *
     * @should construct query correctly
     * @return the Solr filter query string matching all PI values in this bookmark list
     */
    // Computed field — read-only in OpenAPI schema so clients do not send it in request bodies
    @Schema(accessMode = Schema.AccessMode.READ_ONLY)
    public String getFilterQuery() {
        if (items.isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder("+(");
        for (Bookmark item : items) {
            sb.append(' ').append(SolrConstants.PI).append(':').append(item.getPi());
        }
        sb.append(')');

        return sb.toString();
    }

    /**
     * getIIIFCollectionURI.
     *
     * @return the IIIF Collection URI for this shared bookmark list, or null if the list has no share key
     */
    // Computed field — read-only in OpenAPI schema so clients do not send it in request bodies
    @Schema(accessMode = Schema.AccessMode.READ_ONLY)
    public String getIIIFCollectionURI() {
        if (StringUtils.isBlank(getShareKey())) {
            return null;
        }

        return DataManager.getInstance()
                .getRestApiManager()
                .getDataApiManager()
                .map(urls -> urls.path(ApiUrls.USERS_BOOKMARKS, ApiUrls.USERS_BOOKMARKS_LIST_SHARED_IIIF).params(getShareKey()).build())
                .orElse(DataManager.getInstance().getConfiguration().getRestApiUrl() + "bookmarks/key/" + getShareKey() + "/");
    }

    /**
     *
     * @return the URL encoded name
     */
    // Computed field — read-only in OpenAPI schema so clients do not send it in request bodies
    @Schema(accessMode = Schema.AccessMode.READ_ONLY)
    public String getEscapedName() {
        if (name != null) {
            return StringEscapeUtils.escapeHtml4(name);
        }

        return "";
    }

    public boolean isOwnedBy(User user) {
        return user != null && user.equals(this.owner);
    }

    public long numItemsWithoutImages() {
        return this.getItems().stream().filter(bm -> !bm.isHasImages()).count();
    }

    /**
     *
     * @param bookmarkLists list of bookmark lists to sort in place
     * @should sort lists correctly
     * @should sort bookmark lists by most recent update date descending with unmodified lists last
     */
    public static void sortBookmarkLists(List<BookmarkList> bookmarkLists) {
        if (bookmarkLists == null || bookmarkLists.isEmpty()) {
            return;
        }

        // If a list has no dateUpdated value, add the latest item date
        boolean sort = false;
        for (BookmarkList list : bookmarkLists) {
            if (list.getDateUpdated() != null || list.getItems() == null || list.getItems().isEmpty()) {
                continue;
            }
            LocalDateTime latest = null;
            for (Bookmark bookmark : list.getItems()) {
                if (bookmark.getDateAdded() == null) {
                    continue;
                }
                if (latest == null || bookmark.getDateAdded().isAfter(latest)) {
                    latest = bookmark.getDateAdded();
                }
            }
            if (latest != null) {
                list.setDateUpdated(latest);
                sort = true;
            }
        }
        if (sort) {
            Collections.sort(bookmarkLists);
        }
    }
}