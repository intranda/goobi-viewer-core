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
package io.goobi.viewer.managedbeans;

import java.io.Serializable;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

import jakarta.annotation.PostConstruct;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider.SortOrder;
import io.goobi.viewer.managedbeans.tabledata.TableDataSource;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.AnnotationLister;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.bookmark.Bookmark;
import io.goobi.viewer.model.bookmark.BookmarkList;
import io.goobi.viewer.model.search.Search;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserActivity;

/**
 * JSF backing bean providing user profile management and account settings for authenticated users.
 */
@Named
@ViewScoped
public class UserDataBean implements Serializable {

    private static final long serialVersionUID = -766868003675598285L;

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(UserDataBean.class);

    private static final int DEFAULT_ROWS_PER_PAGE = 15;

    @Inject
    private UserBean userBean;

    private TableDataProvider<PersistentAnnotation> lazyModelAnnotations;
    private TableDataProvider<PersistentAnnotation> lazyModelComments;

    /** Cache user comment count to avoid multiple DB calls. */
    private Long commentCount = null;

    /** Comment lister; null to use {@link SolrAnnotationLister#comments()}. */
    private transient SolrAnnotationLister<Comment> commentLister;

    /** Campaign annotation lister; null to use {@link SolrAnnotationLister#campaignAnnotations()}. */
    private transient SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotationLister;

    /**
     * Required setter for ManagedProperty injection.
     *
     * @param userBean the UserBean instance to inject for testing
     */
    public void setBreadcrumbBean(UserBean userBean) {
        this.userBean = userBean;
    }

    /**
     * Initializes all campaigns as lazily loaded list.
     *
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    @PostConstruct
    public void init() throws DAOException {
        if (lazyModelAnnotations == null) {
            // annotation ids are UUIDs, so sort by creation date to show the newest annotations first
            lazyModelAnnotations = initLazyModel(getCampaignAnnotationLister(), "dateCreated");
        }
        if (lazyModelComments == null) {
            // comment ids are UUIDs, so sort by creation date to show the newest comments first
            lazyModelComments = initLazyModel(SolrAnnotationLister.comments(), "dateCreated");
        }
    }

    /**
     * @param lister lister providing the entries
     * @param defaultSortField field to sort by (descending) if no sort field is selected
     * @return the table data provider
     */
    @SuppressWarnings("rawtypes")
    private TableDataProvider<PersistentAnnotation> initLazyModel(AnnotationLister lister, String defaultSortField) {
        TableDataProvider<PersistentAnnotation> model = new TableDataProvider<>(new TableDataSource<PersistentAnnotation>() {

            private Optional<Long> numCreatedPages = Optional.empty();

            @SuppressWarnings("unchecked")
            @Override
            public List<PersistentAnnotation> getEntries(int first, int pageSize, final String sortField, final SortOrder sortOrder,
                    Map<String, String> filters) {
                String useSortField = sortField;
                SortOrder useSortOrder = sortOrder;
                if (StringUtils.isBlank(useSortField)) {
                    useSortField = defaultSortField;
                    useSortOrder = SortOrder.DESCENDING;
                }
                return lister.getAnnotations(first, pageSize, filters.get("targetPI_body_campaign_dateCreated"), null, null,
                        Collections.singletonList(userBean.getUser().getId()), null, null, useSortField, useSortOrder.asBoolean());
            }

            @SuppressWarnings("unchecked")
            @Override
            public long getTotalNumberOfRecords(Map<String, String> filters) {
                if (!numCreatedPages.isPresent()) {
                    numCreatedPages = Optional.ofNullable(lister.getAnnotationCount(filters.get("targetPI_body_campaign_dateCreated"), null, null,
                            Collections.singletonList(userBean.getUser().getId()), null, null));
                }
                return numCreatedPages.orElse(0L);
            }

            @Override
            public void resetTotalNumberOfRecords() {
                numCreatedPages = Optional.empty();
            }
        });
        model.setEntriesPerPage(DEFAULT_ROWS_PER_PAGE);
        model.getFilter("targetPI_body_campaign_dateCreated");
        return model;
    }

    private SolrAnnotationLister<Comment> getCommentLister() {
        return commentLister != null ? commentLister : SolrAnnotationLister.comments();
    }

    private SolrAnnotationLister<CrowdsourcingAnnotation> getCampaignAnnotationLister() {
        return campaignAnnotationLister != null ? campaignAnnotationLister : SolrAnnotationLister.campaignAnnotations();
    }

    /**
     * Use the given campaign annotation lister instead of {@link SolrAnnotationLister#campaignAnnotations()} (for tests).
     *
     * @param campaignAnnotationLister the lister to use; null for the default
     */
    void setCampaignAnnotationLister(SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotationLister) {
        this.campaignAnnotationLister = campaignAnnotationLister;
    }

    /**
     * Use the given comment lister instead of {@link SolrAnnotationLister#comments()} (for tests).
     *
     * @param commentLister the lister to use; null for the default
     */
    void setCommentLister(SolrAnnotationLister<Comment> commentLister) {
        this.commentLister = commentLister;
    }

    /**
     * Returns saved searches for the logged in user.
     *
     * @param user owner of the saved searches to retrieve
     * @param numEntries maximum number of results; null means no limit
     * @return a list of saved searches for the given user, sorted by last update date descending
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should return searches for correct user
     * @should return null if no user logged in
     */
    public List<Search> getSearches(User user, Integer numEntries) throws DAOException {
        return DataManager.getInstance()
                .getDao()
                .getSearches(user)
                .stream()
                .sorted((s1, s2) -> s2.getDateUpdated().compareTo(s1.getDateUpdated()))
                .limit(numEntries == null ? Integer.MAX_VALUE : numEntries)
                .toList();
    }

    /**
     * <p>getAnnotations.
     *
     * @return List of annotations for the logged in user
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     * @should return annotations of logged in user from lister
     */
    public List<CrowdsourcingAnnotation> getAnnotations() throws DAOException {
        if (userBean == null || userBean.getUser() == null) {
            return Collections.emptyList();
        }

        return getCampaignAnnotationLister().getAnnotationsForUser(userBean.getUser().getId(), null, null, false);
    }

    /**
     * Deletes the given persistent user search.
     *
     * @param search saved search query to delete
     * @return empty navigation outcome string
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String deleteSearchAction(Search search) throws DAOException {
        if (search == null) {
            return "";
        }

        logger.debug("Deleting search query: {}", search.getId());
        if (DataManager.getInstance().getDao().deleteSearch(search)) {
            String msg = ViewerResourceBundle.getTranslation("savedSearch_deleteSuccess", null);
            Messages.info(msg.replace("{0}", search.getName()));
        } else {
            String msg = ViewerResourceBundle.getTranslation("savedSearch_deleteFailure", null);
            Messages.error(msg.replace("{0}", search.getName()));
        }

        return "";
    }

    /**
     * Getter for the field <code>lazyModelAnnotations</code>.
     *
     * @return the lazy-loading table data provider for the current user's annotations
     */
    public TableDataProvider<PersistentAnnotation> getLazyModelAnnotations() {
        return lazyModelAnnotations;
    }

    /**
     * <p>Getter for the field <code>lazyModelComments</code>.
     *
     * @return the TableDataProvider for the user's comment history
     */
    public TableDataProvider<PersistentAnnotation> getLazyModelComments() {
        return lazyModelComments;
    }

    /**
     * <p>getNumBookmarkLists.
     *
     * @param user owner whose bookmark lists are counted
     * @return the total number of bookmark lists owned by the given user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public long getNumBookmarkLists(User user) throws DAOException {
        return DataManager.getInstance().getDao().getBookmarkListCount(user);
    }

    /**
     * <p>getNumSearches.
     *
     * @param user owner whose saved searches are counted
     * @return the total number of saved searches belonging to the given user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public long getNumSearches(User user) throws DAOException {
        return DataManager.getInstance().getDao().getSearchCount(user, null);
    }

    /**
     * <p>getNumComments.
     *
     * @param user owner whose comments are counted
     * @return Number of comments in the DB for the given user
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public long getNumComments(User user) throws DAOException {
        // TODO filter via PI whitelist here?
        logger.trace("getNumComments");
        return getCommentLister().getAnnotationCount(null, user.getId(), null);
    }

    /**
     * <p>getNumAnnotations.
     *
     * @param user creator whose crowdsourcing annotations are counted
     * @return the total number of crowdsourcing annotations created by the given user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public long getNumAnnotations(User user) throws DAOException {
        return getCampaignAnnotationLister().getAnnotationCount(null, user.getId(), null);
    }

    /**
     * <p>getNumRecordsWithComments.
     *
     * @param user owner whose commented records are counted
     * @return the number of distinct records with comments for the given user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public Long getNumRecordsWithComments(User user) throws DAOException {
        return getCommentLister().getNumRecordsWithAnnotations(user.getId());
    }

    /**
     * <p>getAnnotationCount.
     *
     * @return the total number of annotations created by the currently logged-in user, or 0 if no user is logged in
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should return correct value
     */
    public long getAnnotationCount() throws DAOException {
        if (userBean == null || userBean.getUser() == null) {
            return 0;
        }
        return getNumAnnotations(userBean.getUser());
    }

    /**
     * <p>Getter for the field <code>commentCount</code>.
     *
     * @return the total number of comments created by the currently logged-in user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public long getCommentCount() throws DAOException {
        // logger.trace("getCommentCount"); //NOSONAR Debug
        if (userBean == null || userBean.getUser() == null) {
            return 0;
        }

        if (commentCount == null) {
            commentCount = getNumComments(userBean.getUser());
        }

        return commentCount;
    }

    /**
     * <p>getLatestComments.
     *
     * @param user owner whose comments to retrieve
     * @param numEntries maximum number of comments to return
     * @return List of comments for the given user
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     * @should return the latest comments
     */
    public List<Comment> getLatestComments(User user, int numEntries) throws DAOException {
        List<Comment> lastCreatedComments = getCommentLister().getAnnotationsForUser(user.getId(), numEntries, "dateCreated", true);
        List<Comment> lastUpdatedComments = getCommentLister().getAnnotationsForUser(user.getId(), numEntries, "dateModified", true);

        return CollectionUtils.union(lastCreatedComments, lastUpdatedComments)
                .stream()
                .distinct()
                .sorted((c1, c2) -> c1.compareTo(c2) * -1)
                .limit(numEntries)
                .toList();
    }

    /**
     * <p>getBookmarkListsForUser.
     *
     * @param user owner whose bookmark lists are retrieved
     * @param numEntries maximum number of lists to return
     * @return a list of bookmark lists owned by the given user, sorted and limited to the specified count
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<BookmarkList> getBookmarkListsForUser(User user, int numEntries) throws DAOException {
        return DataManager.getInstance()
                .getDao()
                .getBookmarkLists(user)
                .stream()
                .sorted()
                .limit(numEntries)
                .toList();
    }

    /**
     * <p>getLatestActivity.
     *
     * @param user user whose recent activity is retrieved
     * @param numEntries maximum number of activity entries to return
     * @return a list of recent user activity entries (searches, bookmarks, comments) for the given user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should return empty list if user null
     */
    public List<UserActivity> getLatestActivity(User user, int numEntries) throws DAOException {
        if (user == null) {
            return Collections.emptyList();
        }
        List<Search> searches = DataManager.getInstance().getDao().getSearches(user, 0, numEntries, "dateUpdated", true, null);
        List<Bookmark> bookmarks = DataManager.getInstance()
                .getDao()
                .getBookmarkLists(user)
                .stream()
                .flatMap(list -> list.getItems().stream())
                .sorted((bm1, bm2) -> bm1.getDateAdded().compareTo(bm2.getDateAdded()))
                .limit(numEntries)
                .toList();
        List<Comment> lastCreatedComments = getCommentLister().getAnnotationsForUser(user.getId(), numEntries, "dateCreated", true);
        List<Comment> lastUpdatedComments = getCommentLister()
                .getAnnotationsForUser(user.getId(), numEntries, "dateModified", true)
                .stream()
                .filter(c -> c.getDateModified() != null)
                .toList();
        List<CrowdsourcingAnnotation> lastCreatedCrowdsourcingAnnotations =
                getCampaignAnnotationLister().getAnnotationsForUser(user.getId(), numEntries, "dateCreated", true);
        List<CrowdsourcingAnnotation> lastUpdatedCrowdsourcingAnnotations = getCampaignAnnotationLister()
                .getAnnotationsForUser(user.getId(), numEntries, "dateModified", true)
                .stream()
                .filter(c -> c.getDateModified() != null)
                .toList();

        Stream<UserActivity> activities = Stream.of(
                searches.stream().map(UserActivity::getFromSearch),
                bookmarks.stream().map(UserActivity::getFromBookmark),
                lastCreatedComments.stream().map(UserActivity::getFromComment),
                lastUpdatedComments.stream().map(UserActivity::getFromCommentUpdate),
                lastCreatedCrowdsourcingAnnotations.stream().map(UserActivity::getFromCampaignAnnotation),
                lastUpdatedCrowdsourcingAnnotations.stream().map(UserActivity::getFromCampaignAnnotationUpdate))
                .flatMap(Function.identity())
                .distinct()
                .sorted((a1, a2) -> a2.getDate().compareTo(a1.getDate()));
        return activities.limit(numEntries).toList();
    }
}
