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
package io.goobi.viewer.model.security.user;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.EmailValidator;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.comments.CommentGroup;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.bookmark.BookmarkList;
import io.goobi.viewer.model.search.Search;
import io.goobi.viewer.modules.IModule;

/**
 * Utility class providing static helper methods for user account management operations such as deleting a user and all associated data.
 */
public final class UserTools {

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(UserTools.class);

    /** Comment storage; null to use the default (file and search index). Replaceable for tests. */
    private static SolrAnnotationLister<Comment> commentLister;
    private static AnnotationSaver commentSaver;
    private static AnnotationDeleter commentDeleter;
    /** Campaign annotation storage; null to use the default (file and search index). Replaceable for tests. */
    private static SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotationLister;
    private static AnnotationSaver campaignAnnotationSaver;
    private static AnnotationDeleter campaignAnnotationDeleter;

    private UserTools() {
    }

    static void setCommentLister(SolrAnnotationLister<Comment> lister) {
        commentLister = lister;
    }

    static void setCommentSaver(AnnotationSaver saver) {
        commentSaver = saver;
    }

    static void setCommentDeleter(AnnotationDeleter deleter) {
        commentDeleter = deleter;
    }

    static void setCampaignAnnotationLister(SolrAnnotationLister<CrowdsourcingAnnotation> lister) {
        campaignAnnotationLister = lister;
    }

    static void setCampaignAnnotationSaver(AnnotationSaver saver) {
        campaignAnnotationSaver = saver;
    }

    static void setCampaignAnnotationDeleter(AnnotationDeleter deleter) {
        campaignAnnotationDeleter = deleter;
    }

    /**
     * @return lister for the campaign annotations of users, including annotations of deleted campaign questions
     */
    static SolrAnnotationLister<CrowdsourcingAnnotation> getCampaignAnnotationLister() {
        return campaignAnnotationLister != null ? campaignAnnotationLister : SolrAnnotationLister.userContributions();
    }

    private static AnnotationSaver getCampaignAnnotationSaver() {
        return campaignAnnotationSaver != null ? campaignAnnotationSaver : new FileAndSolrAnnotationSaver();
    }

    private static AnnotationDeleter getCampaignAnnotationDeleter() {
        return campaignAnnotationDeleter != null ? campaignAnnotationDeleter : new FileAndSolrAnnotationDeleter();
    }

    private static SolrAnnotationLister<Comment> getCommentLister() {
        return commentLister != null ? commentLister : SolrAnnotationLister.comments();
    }

    private static AnnotationSaver getCommentSaver() {
        return commentSaver != null ? commentSaver : new FileAndSolrAnnotationSaver();
    }

    private static AnnotationDeleter getCommentDeleter() {
        return commentDeleter != null ? commentDeleter : new FileAndSolrAnnotationDeleter();
    }

    /**
     * @param user creator of the comments
     * @return all comments created by the given user
     * @throws PresentationException if the search index rejects the query
     * @throws IndexUnreachableException if the search index cannot be reached
     */
    private static List<Comment> getCommentsOfUser(User user) throws PresentationException, IndexUnreachableException {
        return getCommentLister().getAllAnnotationsForUserStrict(user.getId());
    }

    /**
     * Deletes given user from the database and removes any database rows that reference this user (only those that are of use to this user - public
     * content such as comments must be deleted separetely).
     *
     * @param user User to delete
     * @return true if successful; false otherwise
     * @throws DAOException if a database error occurs
     */
    public static boolean deleteUser(User user) throws DAOException {
        if (user == null) {
            return false;
        }

        // Delete group memberships
        if (user.getUserGroupMemberships() != null) {
            for (UserRole userRole : user.getUserGroupMemberships()) {
                DataManager.getInstance().getDao().deleteUserRole(userRole);
            }
        }
        // Delete bookmark lists
        deleteBookmarkListsForUser(user);
        // Delete searches
        deleteSearchesForUser(user);
        // Delete authentication tokens
        DataManager.getInstance().getDao().deleteAllUserTokensForUser(user);

        return DataManager.getInstance().getDao().deleteUser(user);
    }

    /**
     *
     * @param owner Owner of groups to delete
     * @return Number of deleted user groups
     * @throws DAOException if a database error occurs
     * @should delete all user groups owned by user
     */
    public static int deleteUserGroupOwnedByUser(User owner) throws DAOException {
        List<UserGroup> userGroups = owner.getUserGroupOwnerships();
        if (userGroups.isEmpty()) {
            return 0;
        }

        int count = 0;
        for (UserGroup userGroup : userGroups) {
            // Delete memberships first
            if (!userGroup.getMemberships().isEmpty()) {
                for (UserRole userRole : userGroup.getMemberships()) {
                    DataManager.getInstance().getDao().deleteUserRole(userRole);
                }
            }

            // Remove group  from comment groups
            List<CommentGroup> commentGroups = DataManager.getInstance().getDao().getAllCommentGroups();
            Set<CommentGroup> toUpdate = new HashSet<>();
            for (CommentGroup commentGroup : commentGroups) {
                if (userGroup.equals(commentGroup.getUserGroup())) {
                    commentGroup.setUserGroup(null);
                    toUpdate.add(commentGroup);
                }

            }
            if (!toUpdate.isEmpty()) {
                for (CommentGroup commentGroup : toUpdate) {
                    DataManager.getInstance().getDao().updateCommentGroup(commentGroup);
                }
            }

            if (DataManager.getInstance().getDao().deleteUserGroup(userGroup)) {
                logger.info("User group '{}' belonging to user {} deleted", userGroup.getName(), owner.getId());
                count++;
            } else {
                logger.error("User group '{}' could not be deleted", userGroup.getName());
            }
        }

        return count;
    }

    /**
     *
     * @param owner the user whose bookmark lists should be deleted
     * @return Number of deleted bookmark lists
     * @throws DAOException if a database error occurs
     * @should delete all bookmark lists owned by user
     */
    public static int deleteBookmarkListsForUser(User owner) throws DAOException {
        List<BookmarkList> bookmarkLists = DataManager.getInstance().getDao().getBookmarkLists(owner);
        if (bookmarkLists.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (BookmarkList bookmarkList : bookmarkLists) {
            if (DataManager.getInstance().getDao().deleteBookmarkList(bookmarkList)) {
                count++;
            }
        }
        logger.debug("{} bookmarklists of user {} deleted.", count, owner.getId());

        return count;
    }

    /**
     *
     * @param owner the user whose saved searches should be deleted
     * @return Number of deleted searches
     * @throws DAOException if a database error occurs
     * @should delete all searches owned by user
     */
    public static int deleteSearchesForUser(User owner) throws DAOException {
        List<Search> searches = DataManager.getInstance().getDao().getSearches(owner);
        if (searches.isEmpty()) {
            return 0;
        }

        int count = 0;
        for (Search search : searches) {
            if (DataManager.getInstance().getDao().deleteSearch(search)) {
                count++;
            }
        }
        logger.debug("{} saved searches of user {} deleted.", count, owner.getId());

        return count;
    }

    /**
     * Deletes all public content created by this the given user.
     *
     * @param user the user whose public contributions should be deleted
     * @return true if successful; false if the comments or the campaign annotations of the user could not be listed or deleted (the
     *         steps after the failed one, i.e. campaign statistics and module contributions, are then skipped)
     * @throws DAOException if a database error occurs
     * @should delete user comments and remove user from campaign record statistics
     * @should delete comments via deleter
     * @should return false if comments cannot be deleted
     * @should return false if comments cannot be listed
     * @should delete campaign annotations of user
     * @should return false if campaign annotations cannot be listed
     * @should list campaign annotations and annotations of deleted campaign questions
     * @should delete files of annotations of deleted campaign questions
     */
    public static boolean deleteUserPublicContributions(User user) throws DAOException {
        if (user == null) {
            return false;
        }

        // Delete comments
        try {
            List<Comment> comments = getCommentsOfUser(user);
            if (!comments.isEmpty()) {
                if (!getCommentDeleter().delete(comments.toArray(new Comment[0]))) {
                    logger.warn("Comments of user {} deleted, but the search index will only be updated later.", user.getId());
                }
                logger.debug("{} comment(s) of user {} deleted.", comments.size(), user.getId());
            }
        } catch (IOException | PresentationException | IndexUnreachableException e) {
            logger.error("Comments of user {} could not be deleted: {}", user.getId(), e.toString());
            return false;
        }

        // Delete campaign annotations
        try {
            List<CrowdsourcingAnnotation> annotations = getCampaignAnnotationLister().getAllAnnotationsForUserStrict(user.getId());
            if (!annotations.isEmpty()) {
                if (!getCampaignAnnotationDeleter().delete(annotations.toArray(new PersistentAnnotation[0]))) {
                    logger.warn("Campaign annotations of user {} deleted, but the search index will only be updated later.", user.getId());
                }
                logger.debug("{} campaign annotation(s) of user {} deleted.", annotations.size(), user.getId());
            }
        } catch (IOException | PresentationException | IndexUnreachableException e) {
            logger.error("Campaign annotations of user {} could not be deleted: {}", user.getId(), e.toString());
            return false;
        }

        // Delete campaign statistics
        int statistics = DataManager.getInstance().getDao().deleteCampaignStatisticsForUser(user);
        logger.debug("Deleted user from {} campaign statistics statistic(s).", statistics);

        // Delete module contributions
        for (IModule module : DataManager.getInstance().getModules()) {
            int count = module.deleteUserContributions(user);
            if (count > 0) {
                logger.debug("Deleted {} user contribution(s) via the '{}' module.", count, module.getName());
            }
        }
        return true;
    }

    /**
     * Moves all public content from the given user to an anonymous user. If the campaign annotations of the user cannot be listed, the method
     * aborts with false (campaign statistics and module contributions are then not moved). If a single campaign annotation cannot be saved, the
     * error is logged and the remaining annotations are still anonymized; the result is then false, but campaign statistics and module
     * contributions are still moved.
     *
     * @param user the user whose public contributions should be anonymized
     * @return true if successful; false if comments or the campaign annotation list could not be processed or any annotation could not be
     *         saved
     * @throws DAOException if a database error occurs
     * @should replace user as comment creator and campaign reviewer with anonymous identity
     * @should rewrite comment creator
     * @should return false if comments cannot be listed
     * @should rewrite campaign annotation creator
     * @should continue if one campaign annotation cannot be saved
     * @should return false if campaign annotations cannot be listed
     * @should rewrite creator and keep deleted campaign question generator
     */
    public static boolean anonymizeUserPublicContributions(User user) throws DAOException {
        User anon = UserTools.checkAndCreateAnonymousUser();
        if (anon == null) {
            logger.error("Anonymous user could not be found");
            return false;
        }

        // Move comments
        try {
            List<Comment> comments = getCommentsOfUser(user);
            if (!comments.isEmpty()) {
                comments.forEach(c -> c.setCreator(anon));
                if (!getCommentSaver().save(comments.toArray(new Comment[0]))) {
                    logger.warn("Comments of user {} anonymized, but the search index will only be updated later.", user.getId());
                }
                logger.debug("{} comment(s) of user {} anonymized.", comments.size(), user.getId());
            }
        } catch (IOException | PresentationException | IndexUnreachableException e) {
            logger.error("Comments of user {} could not be anonymized: {}", user.getId(), e.toString());
            return false;
        }

        // Move campaign annotations. They are saved one by one: strict conversion fails for annotations whose question was removed from the
        // campaign, which must not prevent the others from being anonymized.
        boolean success = true;
        try {
            for (CrowdsourcingAnnotation annotation : getCampaignAnnotationLister().getAllAnnotationsForUserStrict(user.getId())) {
                annotation.setCreatorId(anon.getId());
                try {
                    if (!getCampaignAnnotationSaver().save(annotation)) {
                        logger.warn("Campaign annotation {} anonymized, but the search index will only be updated later.",
                                annotation.getAnnotationId());
                    }
                } catch (IOException e) {
                    logger.error("Campaign annotation {} of user {} could not be anonymized: {}", annotation.getAnnotationId(), user.getId(),
                            e.toString());
                    success = false;
                }
            }
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Campaign annotations of user {} could not be listed: {}", user.getId(), e.toString());
            return false;
        }

        // Move campaign statistics
        int statistics = DataManager.getInstance().getDao().changeCampaignStatisticContributors(user, anon);
        logger.debug("Anonymized user in {} campaign statistic(s).", statistics);

        // Move module contributions
        for (IModule module : DataManager.getInstance().getModules()) {
            int count = module.moveUserContributions(user, anon);
            if (count > 0) {
                logger.debug("Anonymized {} user contribution(s) via the '{}' module.", count, module.getName());
            }
        }
        return success;
    }

    /**
     *
     * @return Created {@link User}
     * @throws DAOException if a database error occurs
     */
    public static User checkAndCreateAnonymousUser() throws DAOException {
        if (!EmailValidator.validateEmailAddress(User.EMAIL_ADDRESS_ANONYMOUS, false)) {
            logger.warn("'anonymousUserEmailAddress' not configured or contains an invalid address"
                    + " - unable to keep anonymous contributions of deleted users.");
            return null;
        }

        User user = DataManager.getInstance().getDao().getUserByEmail(User.EMAIL_ADDRESS_ANONYMOUS);
        if (user == null) {
            user = new User();
            user.setEmail(User.EMAIL_ADDRESS_ANONYMOUS);
            user.setNickName("Anonymous");
            user.setSuperuser(false);
            user.setSuspended(true);
            if (DataManager.getInstance().getDao().addUser(user) != null) {
                logger.info("Added anonymous user '{}'.", User.EMAIL_ADDRESS_ANONYMOUS);
            }
        } else {
            logger.trace("Anonymous user '{}' already exists.", User.EMAIL_ADDRESS_ANONYMOUS);
        }

        return user;
    }

    /**
     *
     * @param nickname the nickname to check for uniqueness
     * @param userId the database ID of the user to exclude from the check
     * @return true if given nickname already in use by different user; false otherwise
     * @throws DAOException if a database error occurs
     */
    public static boolean isNicknameInUse(String nickname, Long userId) throws DAOException {
        if (nickname == null) {
            throw new IllegalArgumentException("nickname may not be null");
        }

        User nicknameOwner = DataManager.getInstance().getDao().getUserByNickname(nickname); // This basically resets all changes
        return nicknameOwner != null && nicknameOwner.getId() != null && !nicknameOwner.getId().equals(userId);
    }

    public static boolean isEmailInUse(String email, Long userId) throws DAOException {
        if (email == null) {
            throw new IllegalArgumentException("email may not be null");
        }

        User emailOwner = DataManager.getInstance().getDao().getUserByEmail(email); // This basically resets all changes
        return emailOwner != null && emailOwner.getId() != null && !emailOwner.getId().equals(userId);
    }
}