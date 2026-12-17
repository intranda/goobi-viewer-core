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

import java.io.IOException;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.SessionScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider.SortOrder;
import io.goobi.viewer.managedbeans.tabledata.TableDataSource;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.comments.CommentGroup;
import io.goobi.viewer.model.annotation.comments.CommentManager;
import io.goobi.viewer.model.annotation.serialization.AnnotationConflictException;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.security.user.User;

/**
 * JSF backing bean for admin comment management, providing CRUD operations for user comments in the admin interface.
 */
@Named
@SessionScoped
public class AdminCommentBean implements Serializable {

    private static final long serialVersionUID = -640422863609139392L;

    private static final Logger logger = LogManager.getLogger(AdminCommentBean.class);

    private static final String MSG_SAVED_INDEX_PENDING = "annotations__saved_index_pending";

    @Inject
    private UserBean userBean;

    private TableDataProvider<Comment> lazyModelComments;

    private CommentGroup commentGroupAll;
    private CommentGroup currentCommentGroup;
    private Comment currentComment = null;

    /** Comment lister; null to use {@link SolrAnnotationLister#comments()}. */
    private transient SolrAnnotationLister<Comment> commentLister;

    /**
     * <p>init.
     *
     * @should sort lazyModelComments by dateCreated desc by default
     */
    @PostConstruct
    public void init() {
        try {
            commentGroupAll = DataManager.getInstance().getDao().getCommentGroupUnfiltered();
        } catch (DAOException e) {
            logger.error(e.getMessage());
        }

        lazyModelComments = new TableDataProvider<>(new TableDataSource<Comment>() {

            @Override
            public List<Comment> getEntries(int first, int pageSize, final String sortField, final SortOrder sortOrder, Map<String, String> filters) {
                try {
                    String useSortField = sortField;
                    SortOrder useSortOrder = sortOrder;
                    if (StringUtils.isBlank(useSortField)) {
                        useSortField = "dateCreated";
                        useSortOrder = SortOrder.DESCENDING;
                    }
                    if (currentCommentGroup == null) {
                        return Collections.emptyList();
                    }
                    if (currentCommentGroup.isCoreType() && userBean != null && userBean.isAdmin()) {
                        return getCommentLister().getAnnotations(first, pageSize, useSortField, useSortOrder.asBoolean(), filters, null);
                    }
                    if (!currentCommentGroup.isIdentifiersQueried()) {
                        CommentManager.queryCommentGroupIdentifiers(currentCommentGroup);
                    }
                    if (currentCommentGroup.getIdentifiers().isEmpty()) {
                        return Collections.emptyList();
                    }
                    return getCommentLister().getAnnotations(first, pageSize, useSortField, useSortOrder.asBoolean(), filters,
                            currentCommentGroup.getIdentifiers());
                } catch (IndexUnreachableException | PresentationException e) {
                    logger.error(e.getMessage());
                }

                return Collections.emptyList();
            }

            @Override
            public long getTotalNumberOfRecords(Map<String, String> filters) {
                if (currentCommentGroup == null) {
                    return 0;
                }

                try {
                    if (currentCommentGroup.isCoreType() && userBean != null && userBean.isAdmin()) {
                        return getCommentLister().getAnnotationCount(filters, null, null);
                    }

                    if (!currentCommentGroup.isIdentifiersQueried()) {
                        CommentManager.queryCommentGroupIdentifiers(currentCommentGroup);
                    }
                    if (currentCommentGroup.getIdentifiers().isEmpty()) {
                        return 0;
                    }
                    return getCommentLister().getAnnotationCount(filters, null, currentCommentGroup.getIdentifiers());
                } catch (IndexUnreachableException | PresentationException e) {
                    logger.error(e.getMessage(), e);
                    return 0;
                }
            }

            @Override
            public void resetTotalNumberOfRecords() {
                //
            }

        });
        lazyModelComments.setEntriesPerPage(AdminBean.DEFAULT_ROWS_PER_PAGE);
        lazyModelComments.getFilter("body_targetPI");
    }

    /**
     * <p>isUserCommentsEnabled.
     *
     * @return true if comments enabled; false otherwise
     */
    public boolean isUserCommentsEnabled() {
        if (commentGroupAll != null) {
            return commentGroupAll.isEnabled();
        }

        return false;
    }

    /**
     * <p>Setter for the field <code>userBean</code>.
     *
     * @param userBean injected user session bean
     */
    public void setUserBean(UserBean userBean) {
        this.userBean = userBean;
    }

    /**
     * <p>Getter for the field <code>userBean</code>.
     *
     * @return the injected UserBean
     */
    public UserBean getUserBean() {
        return userBean;
    }

    /**
     * <p>setUserCommentsEnabled.
     *
     * @param userCommentsEnabled true to enable comments; false to disable
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public void setUserCommentsEnabled(boolean userCommentsEnabled) throws DAOException {
        if (commentGroupAll != null && commentGroupAll.isEnabled() != userCommentsEnabled) {
            commentGroupAll.setEnabled(userCommentsEnabled);
            DataManager.getInstance().getDao().updateCommentGroup(commentGroupAll);
        }
    }

    /**
     * <p>getAllCommentGroups.
     *
     * @return All comment groups in the database
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public List<CommentGroup> getAllCommentGroups() throws DAOException {
        return DataManager.getInstance().getDao().getAllCommentGroups();
    }

    /**
     * <p>getCommentGroupsForUser.
     *
     * @param user Current user
     * @return Filtered list of available {@link io.goobi.viewer.model.annotation.comments.CommentGroup}s to the given user
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public List<CommentGroup> getCommentGroupsForUser(User user) throws DAOException {
        if (user == null) {
            return Collections.emptyList();
        }

        // Unfiltered list for admins
        if (user.isSuperuser()) {
            return DataManager.getInstance().getDao().getAllCommentGroups();
        }

        // Regular users
        List<CommentGroup> ret = new ArrayList<>();
        for (CommentGroup commentGroup : DataManager.getInstance().getDao().getAllCommentGroups()) {
            if (!commentGroup.isCoreType() && commentGroup.getUserGroup() != null
                    && commentGroup.getUserGroup().getMembersAndOwner().contains(user)) {
                ret.add(commentGroup);
            }
        }

        return ret;
    }

    /**
     * <p>resetCurrentCommentGroupAction.
     */
    public void resetCurrentCommentGroupAction() {
        currentCommentGroup = null;
    }

    /**
     * <p>newCurrentCommentGroupAction.
     */
    public void newCurrentCommentGroupAction() {
        logger.trace("newCurrentCommentGroupAction");
        currentCommentGroup = new CommentGroup();
    }

    /**
     * <p>saveCurentCommentGroupAction.
     *
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public String saveCurentCommentGroupAction() throws DAOException {
        return saveCommentGroupAction(currentCommentGroup);
    }

    /**
     * saveCommentGroupAction.
     *
     * @param commentGroup comment group to persist or update
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String saveCommentGroupAction(CommentGroup commentGroup) throws DAOException {
        logger.trace("saveCommentGroupAction");
        if (commentGroup.getId() != null) {
            if (DataManager.getInstance().getDao().updateCommentGroup(commentGroup) != null) {
                Messages.info("updatedSuccessfully");
                currentCommentGroup = null;
                return "pretty:adminUserCommentGroups";
            }
            Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
        } else {
            if (DataManager.getInstance().getDao().addCommentGroup(commentGroup) != null) {
                Messages.info("addedSuccessfully");
                currentCommentGroup = null;
                return "pretty:adminUserCommentGroups";
            }
            Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
        }
        return "";
    }

    /**
     * deleteCommentGroupAction.
     *
     * @param commentGroup comment group to delete from the database
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String deleteCommentGroupAction(CommentGroup commentGroup) throws DAOException {
        if (DataManager.getInstance().getDao().deleteCommentGroup(commentGroup)) {
            Messages.info("deletedSuccessfully");
        } else {
            Messages.error("deleteFailure");
        }

        return "";
    }

    // Comments

    /**
     * <p>resetCurrentCommentAction.
     */
    public void resetCurrentCommentAction() {
        currentComment = null;
    }

    /**
     * saveCommentAction.
     *
     * @param comment comment to persist or update
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void saveCommentAction(Comment comment) throws DAOException {
        logger.trace("saveCommentAction");
        boolean update = comment.getAnnotationId() != null;
        try {
            boolean indexUpToDate = new FileAndSolrAnnotationSaver().save(comment);
            Messages.info(update ? "updatedSuccessfully" : "addedSuccessfully");
            if (!indexUpToDate) {
                Messages.info(MSG_SAVED_INDEX_PENDING);
            }
        } catch (AnnotationConflictException e) {
            logger.warn("Comment {} not saved: {}", comment.getAnnotationId(), e.getMessage());
            Messages.error("annotations__save_conflict");
        } catch (IOException e) {
            logger.error("Comment {} not saved: {}", comment.getAnnotationId(), e.getMessage());
            Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
        }
        resetCurrentCommentAction();
    }

    /**
     * deleteCommentAction.
     *
     * @param comment comment to delete from the database
     * @return empty navigation outcome string
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String deleteCommentAction(Comment comment) throws DAOException {
        try {
            boolean indexUpToDate = new FileAndSolrAnnotationDeleter().delete(comment);
            Messages.info("commentDeleteSuccess");
            if (!indexUpToDate) {
                Messages.info(MSG_SAVED_INDEX_PENDING);
            }
        } catch (IOException e) {
            logger.error("Comment {} not deleted: {}", comment.getAnnotationId(), e.getMessage());
            Messages.error("commentDeleteFailure");
        }

        return "";
    }

    private SolrAnnotationLister<Comment> getCommentLister() {
        return commentLister != null ? commentLister : SolrAnnotationLister.comments();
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
     * Getter for the field <code>lazyModelComments</code>.
     *
     * @return the {@link io.goobi.viewer.managedbeans.tabledata.TableDataProvider} used for paginated comment listing in the admin interface
     */
    public TableDataProvider<Comment> getLazyModelComments() {
        return lazyModelComments;
    }

    /**
     * getPageComments.
     *
     * @return a list of comments for the current page in the paginated comment list
     */
    public List<Comment> getPageComments() {
        return lazyModelComments.getPaginatorList();
    }

    /**
     * <p>Getter for the field <code>currentCommentGroup</code>.
     *
     * @return the {@link io.goobi.viewer.model.annotation.comments.CommentGroup} currently active in the admin interface, or null if none selected
     */
    public CommentGroup getCurrentCommentGroup() {
        return currentCommentGroup;
    }

    /**
     * <p>Setter for the field <code>currentCommentGroup</code>.
     *
     * @param currentCommentGroup comment group to set as active and reload the table for
     */
    public void setCurrentCommentGroup(CommentGroup currentCommentGroup) {
        this.currentCommentGroup = currentCommentGroup;
        init();
    }

    /**
     * Returns the ID of <code>currentCommentGroup</code>.
     *
     * @return currentCommentGroup.id
     */
    public Long getCurrentCommentGroupId() {
        if (currentCommentGroup != null && currentCommentGroup.getId() != null) {
            return currentCommentGroup.getId();
        }

        return null;
    }

    /**
     * Sets <code>currentCommentGroup</code> by loading it from the DB via the given ID.
     *
     * @param id database ID of the comment group to load
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public void setCurrentCommentGroupId(Long id) throws DAOException {
        logger.trace("setCurrentCommentGroupId: {}", id);
        try {
            Long longId = id;
            if (ObjectUtils.notEqual(getCurrentCommentGroupId(), longId)) {
                if (id != null) {
                    setCurrentCommentGroup(DataManager.getInstance().getDao().getCommentGroup(longId));
                } else {
                    setCurrentCommentGroup(null);
                }
            }
        } catch (NumberFormatException e) {
            setCurrentCommentGroup(null);
        }
    }

    /**
     * Getter for the field <code>selectedComment</code>.
     *
     * @return the {@link io.goobi.viewer.model.annotation.comments.Comment} currently selected for editing or deletion, or null if none selected
     */
    public Comment getSelectedComment() {
        return currentComment;
    }

    /**
     * Setter for the field <code>selectedComment</code>.
     *
     * @param selectedComment comment selected for editing or deletion
     */
    public void setSelectedComment(Comment selectedComment) {
        this.currentComment = selectedComment;
    }

}
