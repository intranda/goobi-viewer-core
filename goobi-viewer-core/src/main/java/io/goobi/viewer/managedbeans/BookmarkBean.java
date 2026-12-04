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
import java.io.UnsupportedEncodingException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IllegalUrlParameterException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.bookmark.Bookmark;
import io.goobi.viewer.model.bookmark.BookmarkList;
import io.goobi.viewer.model.bookmark.BookmarkTools;
import io.goobi.viewer.model.bookmark.SessionStoreBookmarkManager;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;
import io.goobi.viewer.model.viewer.ViewManager;
import io.goobi.viewer.controller.DateTools;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIInput;
import jakarta.faces.context.FacesContext;
import jakarta.faces.event.ValueChangeEvent;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.mail.MessagingException;
import jakarta.servlet.http.HttpServletRequest;

/**
 * JSF backing bean for bookmark list management, handling user bookmarks and public sharing.
 */
@Named
@SessionScoped
public class BookmarkBean implements Serializable {

    private static final long serialVersionUID = -2656584301309913161L;

    private static final Logger logger = LogManager.getLogger(BookmarkBean.class);

    @Inject
    private CaptchaBean captchaBean;
    @Inject
    private UserBean userBean;
    @Inject
    private NavigationHelper navigationHelper;

    /** Currently selected bookmark list. */
    private BookmarkList currentBookmarkList = null;
    /** Flag indicating that currentBookmarkList was opened via a share link and is publicly visible. */
    private String currentBookmarkListSharedKey = null;

    private Bookmark currentBookmark;

    private UserGroup currentUserGroup;

    private String newBookmarkListName = "";

    /**
     * An email-address which a user may enter to receive the session store bookmark list as mail.
     */
    private String sessionBookmarkListEmail = "";
    private static final String KEY_BOOKMARK_LIST_EMAIL_SUBJECT = "bookmarkList_session_mail_header";
    private static final String KEY_BOOKMARK_LIST_EMAIL_BODY = "bookmarkList_session_mail_body";
    private static final String KEY_BOOKMARK_LIST_EMAIL_ITEM = "bookmarkList_session_mail_list";
    private static final String KEY_BOOKMARK_LIST_EMAIL_EMPTY_LIST = "bookmarkList_session_mail_emptylist";
    private static final String KEY_BOOKMARK_LIST_EMAIL_ERROR = "bookmarkList_session_mail_error";
    private static final String KEY_BOOKMARK_LIST_EMAIL_SUCCESS = "bookmarkList_session_mail_success";

    /**
     * Empty Constructor.
     */
    public BookmarkBean() {
        // the emptiness inside
    }

    /**
     * init.
     */
    @PostConstruct
    public void init() {
        resetCurrentBookmarkListAction();
    }

    /**
     * Resets the current bookmark list and returns to the overview of own bookmark lists.
     *
     * @return the pretty URL name for the bookmark lists overview page
     */
    public String cancelEditCurrentBookmarkListAction() {
        resetCurrentBookmarkListAction();
        return "pretty:userMenuBookmarkLists";
    }

    /**
     * Updates the currently selected bookmark list if it already in the user's list of bookmark lists, adds it to the list otherwise. Saves
     * DataManager in both cases.
     *
     * @return the pretty URL name for the next view after saving (overview on success, edit page on failure)
     */
    public String saveCurrentBookmarkListAction() {
        if (saveBookmarkListAction(currentBookmarkList)) {
            resetCurrentBookmarkListAction();
            return "pretty:userMenuBookmarkLists";
        }

        return "pretty:userMenuEditBookmarkList";
    }

    /**
     * Updates the given BookmarkList if it already in the user's list of bookmark lists, adds it to the list otherwise. Saves DataManager in both
     * cases.
     *
     * @param bookmarkList bookmark list to save or update
     * @return true if bookmarkList saved successfully; false otherwise
     */
    static boolean saveBookmarkListAction(BookmarkList bookmarkList) {
        UserBean userBean = BeanUtils.getUserBean();
        if (bookmarkList == null || userBean == null || userBean.getUser() == null || StringUtils.isEmpty(bookmarkList.getName())) {
            return false;
        }

        logger.debug("saveBookmarkListAction: {}, ID: {}", bookmarkList.getName(), bookmarkList.getId());

        bookmarkList.setDateUpdated(DateTools.now());
        if (bookmarkList.getId() == null) {
            // New bookmark list
            if (bookmarkList.getOwner() == null) {
                logger.trace("Owner not yet set");
                bookmarkList.setOwner(userBean.getUser());
            }

            try {
                if (DataManager.getInstance().getDao().addBookmarkList(bookmarkList) != null) {
                    String msg = ViewerResourceBundle.getTranslation("bookmarkList_createBookmarkListSuccess", null);
                    Messages.info(msg.replace("{0}", bookmarkList.getName()));
                    logger.debug("Bookmark list '{}' for user {} added.", bookmarkList.getName(), userBean.getUser().getId());
                    return true;
                }
            } catch (DAOException e) {
                logger.error("Could not save bookmark list: {}", e.getMessage());
            }
            String msg = ViewerResourceBundle.getTranslation("bookmarkList_createBookmarkListFailure", null);
            Messages.error(msg.replace("{0}", bookmarkList.getName()));
        } else {
            // Update bookmark list in the DB
            try {
                if (DataManager.getInstance().getDao().updateBookmarkList(bookmarkList) != null) {
                    logger.debug("Bookmark list '{}' for user {} updated.", bookmarkList.getName(), userBean.getUser().getId());
                    String msg = ViewerResourceBundle.getTranslation("bookmarkList_updateBookmarkListSuccess", null);
                    Messages.info(msg.replace("{0}", bookmarkList.getName()));
                    return true;
                }
            } catch (DAOException e) {
                logger.error("Could not update bookmark list: {}", e.getMessage());
            }
            String msg = ViewerResourceBundle.getTranslation("bookmarkList_updateBookmarkListFailure", null);
            Messages.error(msg.replace("{0}", bookmarkList.getName()));
        }

        return false;
    }

    /**
     * Deletes currentBookmarkList.
     *
     * @return the pretty URL name for the next view after deletion (overview on success, edit page on failure)
     */
    public String deleteCurrentBookmarkListAction() {
        logger.debug("deleteCurrentBookmarkListAction: {}", currentBookmarkList.getId());
        try {
            UserBean userBean = BeanUtils.getUserBean();
            if (userBean != null && userBean.getUser() != null && DataManager.getInstance().getDao().deleteBookmarkList(currentBookmarkList)) {
                logger.debug("BookmarkList '{}' deleted.", currentBookmarkList.getName());
                String msg = ViewerResourceBundle.getTranslation("bookmarkList_deleteSuccess", null);
                Messages.info(msg.replace("{0}", currentBookmarkList.getName()));
                resetCurrentBookmarkListAction();
                return "pretty:userMenuBookmarkLists";
            }
        } catch (DAOException e) {
            logger.error("Could not delete bookmark list: {}", e.getMessage());
        }
        String msg = ViewerResourceBundle.getTranslation("bookmarkList_deleteFailure", null);
        Messages.error(msg.replace("{0}", currentBookmarkList.getName()));

        return "pretty:userMenuEditBookmarkList";
    }

    /**
     * Removes currentUserGroup from the shares list of currentBookmarkList.
     */
    public void unshareCurrentBookmarkListAction() {
        if (userBean != null && userBean.getUser() != null && currentBookmarkList.removeGroupShare(currentUserGroup)) {
            Messages.info("bookmarkList_unshareWin");
            logger.debug("BookmarkList '{}' unshared with user group '{}'.", currentBookmarkList.getName(), currentUserGroup.getName());
            return;
        }
        Messages.error("bookmarkList_unshareFail");
    }

    /**
     * Sets currentBookmarkList to a new object.
     */
    public void resetCurrentBookmarkListAction() {
        logger.trace("resetCurrentBookmarkListAction");
        currentBookmarkListSharedKey = null;
        currentBookmarkList = new BookmarkList();
        if (userBean != null) {
            currentBookmarkList.setOwner(userBean.getUser());
        }
        currentBookmark = new Bookmark();
    }

    /**
     * prepareItemForBookmarkList.
     *
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public void prepareItemForBookmarkList() throws IndexUnreachableException {
        logger.trace("prepareItemForBookmarkList");
        ActiveDocumentBean activeDocumentBean = BeanUtils.getActiveDocumentBean();
        if (activeDocumentBean != null) {
            ViewManager viewManager = activeDocumentBean.getViewManager();
            this.currentBookmark = new Bookmark(viewManager.getPi(), viewManager.getVolumeTitle(), viewManager.getVolumeTitle());
        }
    }

    /**
     * Updates the currently selected Bookmark if it is already part of the current BookmarkList, otherwise adds a new Bookmark. Saves DataManager in
     * both cases.
     *
     * @return an empty string or navigation outcome after attempting to save the current bookmark
     */
    public String saveCurrentBookmarkAction() {
        logger.trace("saveCurrentBookmarkAction: {}", currentBookmark.getName());
        if (currentBookmarkList == null) {
            String msg = ViewerResourceBundle.getTranslation("bookmarkList_addToBookmarkListFailure", null);
            Messages.error(msg.replace("{0}", "not selected"));
            return "";
        }

        UserBean userBean = BeanUtils.getUserBean();
        if (userBean != null && userBean.getUser() != null && StringUtils.isNotEmpty(currentBookmark.getName())) {
            logger.trace("saving bookmark to bookmark list");
            currentBookmarkList.setDateUpdated(DateTools.now());
            try {
                if (currentBookmarkList.getItems().contains(currentBookmark)) {
                    // TODO Do not throw error if item already in bookmark list. Instead, offer to edit or remove.
                    DataManager.getInstance().getDao().updateBookmarkList(currentBookmarkList);
                    String msg = ViewerResourceBundle.getTranslation("bookmarkList_addToBookmarkListFailureAlreadyContains", null);
                    Messages.error(msg.replace("{0}", currentBookmarkList.getName()));
                    return "";
                } else if (currentBookmarkList.addItem(currentBookmark)
                        && DataManager.getInstance().getDao().updateBookmarkList(currentBookmarkList) != null) {
                    String msg = ViewerResourceBundle.getTranslation("bookmarkList_addToBookmarkListSuccess", null);
                    Messages.info(msg.replace("{0}", currentBookmarkList.getName()));
                    logger.debug("Bookmark '{}' added, ID: {}", currentBookmark.getName(), currentBookmark.getId());
                    return "";
                }
            } catch (DAOException e) {
                logger.error("Could not save bookmark: {}", e.getMessage());
            }
        }

        String msg = ViewerResourceBundle.getTranslation("bookmarkList_addToBookmarkListFailure", null);
        Messages.error(msg.replace("{0}", currentBookmarkList.getName()));
        return "";
    }

    /**
     * Removes the currently selected Bookmark from the currently selected BookmarkList.
     *
     * @param bookmark bookmark to remove from the current list
     */
    public void deleteCurrentItemAction(Bookmark bookmark) {
        if (bookmark != null && userBean != null && userBean.getUser() != null && currentBookmarkList != null) {
            try {
                if (currentBookmarkList.removeItem(bookmark) && DataManager.getInstance().getDao().updateBookmarkList(currentBookmarkList) != null) {
                    String msg = ViewerResourceBundle.getTranslation("bookmarkList_removeBookmarkSuccess", null);
                    Messages.info(msg.replace("{0}", bookmark.getPi()));
                    logger.debug("Bookmark '{}' deleted.", bookmark.getName());
                    return;
                }
            } catch (DAOException e) {
                logger.error("Could not delete bookmark: {}", e.getMessage());
            }
            String msg = ViewerResourceBundle.getTranslation("bookmarkList_removeBookmarkFailure", null);
            Messages.error(msg.replace("{0}", bookmark.getPi()));
        } else if (bookmark == null) {
            logger.error("Bookmark to delete is not defined");
        }
    }

    /**
     * Returns the names all existing user groups (minus the ones currentBookmarkList is already shared with). TODO Filter some user groups, if
     * required (e.g. admins)
     *
     * @should not return any used group names
     * @should not modify global user group list
     * @should return empty list if no remaining user group names
     * @return a list of user group names not yet sharing the current bookmark list
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<String> getRemainingUserGroupNames() throws DAOException {
        List<String> ret = new ArrayList<>();

        List<UserGroup> allGroups = new ArrayList<>();
        allGroups.addAll(DataManager.getInstance().getDao().getAllUserGroups());
        allGroups.removeAll(currentBookmarkList.getGroupShares());
        for (UserGroup ug : allGroups) {
            ret.add(ug.getName());
        }

        return ret;
    }

    /**
     * Returns a list of all existing bookmark list that are marked public.
     *
     * @return a list of all publicly visible bookmark lists
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<BookmarkList> getPublicBookmarkLists() throws DAOException {
        return DataManager.getInstance().getDao().getPublicBookmarkLists();
    }

    /**
     * getBookmarkListsSharedWithUser.
     *
     * @param user user whose shared bookmark lists to retrieve
     * @return a list of bookmark lists that have been shared with the given user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static List<BookmarkList> getBookmarkListsSharedWithUser(User user) throws DAOException {
        return BookmarkTools.getBookmarkListsSharedWithUser(user);
    }

    /**
     * Returns a list of all existing bookmark lists owned by current user.
     *
     * @return a list of bookmark lists owned by the currently logged-in user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<BookmarkList> getBookmarkLists() throws DAOException {
        if (userBean != null) {
            return getBookmarkListsForUser(userBean.getUser());
        }
        return Collections.emptyList();
    }

    /**
     * getBookmarkListsForUser.
     *
     * @param user user whose owned bookmark lists to load
     * @return a list of bookmark lists owned by the given user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<BookmarkList> getBookmarkListsForUser(User user) throws DAOException {
        return DataManager.getInstance().getDao().getBookmarkLists(user);
    }

    /**
     * selectBookmarkListAction.
     *
     * @param event value change event carrying the selected bookmark list name
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void selectBookmarkListAction(ValueChangeEvent event) throws DAOException {
        logger.debug("bookmark list selected: {}", event.getNewValue());
        currentBookmarkList = DataManager.getInstance().getDao().getBookmarkList(String.valueOf(event.getNewValue()), userBean.getUser());
    }

    /**
     * isNewBookmarkList.
     *
     * @return true if the current bookmark list has not yet been persisted (has no database ID), false otherwise
     */
    public boolean isNewBookmarkList() {
        if (currentBookmarkList == null) {
            return false;
        }
        return currentBookmarkList.getId() == null;
    }

    /**
     * createNewBookmarkListAction.
     *
     * @return the pretty URL name for the bookmark list edit page after resetting to a new empty list
     */
    public String createNewBookmarkListAction() {
        resetCurrentBookmarkListAction();
        return "pretty:userMenuEditBookmarkList";
    }

    /**
     * userGroupSelectedAction.
     *
     * @param event value change event carrying the selected user group name
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void userGroupSelectedAction(ValueChangeEvent event) throws DAOException {
        currentUserGroup = DataManager.getInstance().getDao().getUserGroup(String.valueOf(event.getNewValue()));
    }

    /**
     * validateName.
     *
     * @param context current JSF faces context
     * @param toValidate UI component being validated
     * @param value submitted bookmark list name value
     * @throws jakarta.faces.validator.ValidatorException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void validateName(FacesContext context, UIComponent toValidate, Object value) throws ValidatorException, DAOException {
        String name = (String) value;
        name = name.trim();

        if (StringUtils.isEmpty(name)) {
            ((UIInput) toValidate).setValid(false);
            FacesMessage message =
                    new FacesMessage(FacesMessage.SEVERITY_ERROR, ViewerResourceBundle.getTranslation("bookmarkListNameFailure", null), null);
            throw new ValidatorException(message);
        }

        // Do not allow duplicate names
        if (isNewBookmarkList()) {
            for (BookmarkList bookmarkList : getBookmarkListsForUser(userBean.getUser())) {
                if (bookmarkList.getName().equals(name) && bookmarkList.getOwner().equals(userBean.getUser())) {
                    ((UIInput) toValidate).setValid(false);
                    logger.debug("BookmarkList '{}' for user '{}' could not be added. A bookmark list with this name for this use may already exist.",
                            currentBookmarkList.getName(), userBean.getEmail());
                    String msg = ViewerResourceBundle.getTranslation("bookmarkList_createBookmarkListNameExists", null);
                    FacesMessage message =
                            new FacesMessage(FacesMessage.SEVERITY_ERROR, ViewerResourceBundle.getTranslation(msg.replace("{0}", name), null), null);
                    throw new ValidatorException(message);
                }
            }
        }
    }

    /**
     * isCurrentBookmarkListMine.
     *
     * @return true if the current bookmark list belongs to the logged-in user (or is a new unsaved list), false otherwise
     */
    public boolean isCurrentBookmarkListMine() {
        return currentBookmarkList != null && (isNewBookmarkList() || currentBookmarkList.getOwner().equals(userBean.getUser()));
    }

    /*********************************** Getter and Setter ***************************************/

    /**
     * Getter for the field <code>currentBookmarkList</code>.
     *
     * @return the {@link io.goobi.viewer.model.bookmark.BookmarkList} currently selected by the user, or null if none selected
     */
    public BookmarkList getCurrentBookmarkList() {
        return currentBookmarkList;
    }

    /**
     * isCurrentBookmarkListShared.
     *
     * @return true if currentBookmarkListSharedKey matches the shared key value of currentBookmarkList; false otherwise;
     */
    public boolean isCurrentBookmarkListShared() {
        return currentBookmarkListSharedKey != null && currentBookmarkList != null
                && currentBookmarkListSharedKey.equals(currentBookmarkList.getShareKey());
    }

    /**
     * getCurrentBookmarkListNames.
     *
     * @return a list of bookmark list names owned by the current user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<String> getCurrentBookmarkListNames() throws DAOException {
        List<BookmarkList> bookmarkLists = getBookmarkListsForUser(userBean.getUser());
        if (bookmarkLists == null || bookmarkLists.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> nameList = new ArrayList<>(bookmarkLists.size());
        for (BookmarkList bookmarkList : bookmarkLists) {
            nameList.add(bookmarkList.getName());
        }
        return nameList;
    }

    /**
     * Setter for the field <code>currentBookmarkList</code>.
     *
     * @param currentBookmarkList bookmark list to set as currently selected
     */
    public void setCurrentBookmarkList(BookmarkList currentBookmarkList) {
        this.currentBookmarkList = currentBookmarkList;
    }

    /**
     * getCurrentBookmarkListId.
     *
     * @return Identifier of currentBookmarkList; null if none loaded
     */
    public String getCurrentBookmarkListId() {
        if (getCurrentBookmarkList() != null && getCurrentBookmarkList().getId() != null) {
            return getCurrentBookmarkList().getId().toString();
        }
        return null;
    }

    /**
     * setCurrentBookmarkListId.
     *
     * @param bookmarkListId numeric ID string of the bookmark list to load
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should throw IllegalUrlParameterException for non-numeric id
     * @should throw IllegalUrlParameterException if bookmark list not found
     * @should not throw for null id
     * @should throw for non numeric id
     * @should throw if bookmark list not found
     * @should not throw for null
     */
    public void setCurrentBookmarkListId(String bookmarkListId) throws IllegalUrlParameterException, DAOException {
        currentBookmarkListSharedKey = null;

        if (bookmarkListId == null) {
            setCurrentBookmarkList(null);
            return;
        }

        try {
            Long id = Long.parseLong(bookmarkListId);
            BookmarkList bl = DataManager.getInstance().getDao().getBookmarkList(id);
            if (bl == null || !bl.isMayView(userBean.getUser())) {
                // Bookmark list not found or access denied — surface as URL parameter error
                throw new IllegalUrlParameterException("No bookmark list found with id " + bookmarkListId);
            }
            setCurrentBookmarkList(bl);
        } catch (NumberFormatException e) {
            // Non-numeric ID in URL — surface as URL parameter error
            throw new IllegalUrlParameterException(bookmarkListId + " is not a valid bookmark list id");
        }
    }

    /**
     * viewBookmarkListAction.
     *
     * @param bookmarkList bookmark list to open in view mode
     * @return the pretty URL name for the bookmark list view page
     */
    public String viewBookmarkListAction(BookmarkList bookmarkList) {
        if (bookmarkList != null) {
            logger.debug("bookmark list to open: {}, belongs to: {}", bookmarkList.getId(), bookmarkList.getOwner().getId());
            currentBookmarkList = bookmarkList;
        }

        return "pretty:userMenuViewBookmarkList1";
    }

    /**
     * editBookmarkListAction.
     *
     * @param bookmarkList bookmark list to open in edit mode
     * @return the pretty URL name for the bookmark list edit page
     */
    public String editBookmarkListAction(BookmarkList bookmarkList) {
        if (bookmarkList != null) {
            logger.debug("bookmark list to edit: {}, belongs to: {}", bookmarkList.getId(), bookmarkList.getOwner().getId());
            currentBookmarkList = bookmarkList;
        }

        return "pretty:userMenuEditBookmarkList1";
    }

    /**
     * Getter for the field <code>currentBookmark</code>.
     *
     * @return the {@link io.goobi.viewer.model.bookmark.Bookmark} currently active for editing or display, or null if none selected
     */
    public Bookmark getCurrentBookmark() {
        return currentBookmark;
    }

    /**
     * Setter for the field <code>currentBookmark</code>.
     *
     * @param currentBookmark bookmark to set as currently active
     */
    public void setCurrentBookmark(Bookmark currentBookmark) {
        this.currentBookmark = currentBookmark;
    }

    /**
     * Getter for the field <code>currentUserGroup</code>.
     *
     * @return the {@link io.goobi.viewer.model.security.user.UserGroup} currently selected for sharing a bookmark list, or null if none selected
     */
    public UserGroup getCurrentUserGroup() {
        return currentUserGroup;
    }

    /**
     * Setter for the field <code>currentUserGroup</code>.
     *
     * @param currentUserGroup user group to set as currently selected
     */
    public void setCurrentUserGroup(UserGroup currentUserGroup) {
        this.currentUserGroup = currentUserGroup;
    }

    /**
     * Setter for the field <code>sessionBookmarkListEmail</code>.
     *
     * @param sessionBookmarkListEmail email address for sending the session bookmark list
     */
    public void setSessionBookmarkListEmail(String sessionBookmarkListEmail) {
        this.sessionBookmarkListEmail = sessionBookmarkListEmail;
    }

    /**
     * Getter for the field <code>sessionBookmarkListEmail</code>.
     *
     * @return the email address for sending the session bookmark list, or null if not set
     */
    public String getSessionBookmarkListEmail() {
        return sessionBookmarkListEmail;
    }

    public String getCurrentBookmarkListKey() {
        return getShareLink(getCurrentBookmarkList());
    }

    public void setCurrentBookmarkListKey(String key) throws PresentationException, DAOException {
        currentBookmarkListSharedKey = null;

        if (key == null) {
            setCurrentBookmarkList(null);
            return;
        }

        BookmarkList bl = DataManager.getInstance().getDao().getBookmarkListByShareKey(key);
        if (bl == null || !bl.isMayView(userBean.getUser())) {
            throw new PresentationException("No bookmark list found with shared key " + key);
        }
        setCurrentBookmarkList(bl);
        currentBookmarkListSharedKey = bl.getShareKey();
    }

    /**
     * getShareLink.
     *
     * @param bookmarkList bookmark list to generate or retrieve share link for
     * @return Absolute share URLto the given bookmark list
     */
    public String getShareLink(BookmarkList bookmarkList) {
        if (bookmarkList == null) {
            return "";
        }

        if (bookmarkList.getShareKey() == null) {
            bookmarkList.generateShareKey();
            saveBookmarkListAction(bookmarkList);
        }

        return navigationHelper.getApplicationUrl() + "bookmarks/key/" + bookmarkList.getShareKey() + "/";
    }

    public void resetShareLink(BookmarkList bookmarkList) {
        if (bookmarkList != null) {
            bookmarkList.setShareKey(null);
            saveBookmarkListAction(bookmarkList);
        }
    }

    public void setPublic(BookmarkList bookmarkList, boolean isPublic) {
        if (bookmarkList != null) {
            bookmarkList.setIsPublic(isPublic);
            if (isPublic && !bookmarkList.hasShareKey()) {
                bookmarkList.generateShareKey();
            }
            saveBookmarkListAction(bookmarkList);
        }
    }

    /**
     * getShareKey.
     *
     * @return the share key of the current bookmark list, or "-" if no list is selected
     */
    public String getShareKey() {
        if (currentBookmarkList != null) {
            return currentBookmarkList.getShareKey();
        }

        return "-";
    }

    /**
     * setShareKey.
     *
     * @param key share key identifying the bookmark list to load
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should throw IllegalUrlParameterException if share key not found
     * @should not throw for null key
     * @should throw if share key not found
     * @should not throw for null
     */
    public void setShareKey(String key) throws DAOException, IllegalUrlParameterException {
        if (key == null) {
            return;
        }

        currentBookmarkList = DataManager.getInstance().getDao().getBookmarkListByShareKey(key);
        if (currentBookmarkList == null) {
            // No bookmark list found for this share key — show error page instead of blank page
            throw new IllegalUrlParameterException("No bookmark list found for share key: " + key);
        }
        // Set currentBookmarkListSharedKey to enable public sharing of this list
        currentBookmarkListSharedKey = currentBookmarkList.getShareKey();
    }

    /**
     * sendSessionBookmarkListAsMail.
     */
    public void sendSessionBookmarkListAsMail() {
        if (StringUtils.isBlank(getSessionBookmarkListEmail())) {
            return;
        }

        // Check whether the security question has been answered correct, if configured
        if (captchaBean != null && !captchaBean.checkAnswer()) {
            Messages.error("user__security_question_wrong");
            logger.debug("Wrong security question answer.");
            return;
        }

        DataManager.getInstance().getBookmarkManager().getBookmarkList(BeanUtils.getRequest().getSession(false)).ifPresent(bookmarkList -> {
            if (bookmarkList.getItems().isEmpty()) {
                Messages.error(ViewerResourceBundle.getTranslation(KEY_BOOKMARK_LIST_EMAIL_EMPTY_LIST, null));
                return;
            }
            String body =
                    SessionStoreBookmarkManager.generateBookmarkListInfo(ViewerResourceBundle.getTranslation(KEY_BOOKMARK_LIST_EMAIL_BODY, null),
                            ViewerResourceBundle.getTranslation(KEY_BOOKMARK_LIST_EMAIL_ITEM, null),
                            ViewerResourceBundle.getTranslation(KEY_BOOKMARK_LIST_EMAIL_EMPTY_LIST, null),
                            bookmarkList);
            String subject = ViewerResourceBundle.getTranslation(KEY_BOOKMARK_LIST_EMAIL_SUBJECT, null);
            try {
                NetTools.postMail(Collections.singletonList(getSessionBookmarkListEmail()), null, null, subject, body);
                Messages.info(ViewerResourceBundle.getTranslation(KEY_BOOKMARK_LIST_EMAIL_SUCCESS, null));
            } catch (UnsupportedEncodingException | MessagingException e) {
                logger.error(e.getMessage(), e);
                Messages.error(ViewerResourceBundle.getTranslation(KEY_BOOKMARK_LIST_EMAIL_ERROR, null)
                        .replace("{0}", DataManager.getInstance().getConfiguration().getDefaultFeedbackEmailAddress()));
            }
        });
    }

    /**
     * countSessionBookmarkListItems.
     *
     * @return Size of items in the session bookmark list
     */
    public int countSessionBookmarkListItems() {
        HttpServletRequest request = BeanUtils.getRequest();
        if (request == null) {
            return 0;
        }
        return DataManager.getInstance()
                .getBookmarkManager()
                .getBookmarkList(request.getSession(false))
                .map(bookmarkList -> bookmarkList.getItems().size())
                .orElse(0);
    }

    public String getNewBookmarkListName() {
        return newBookmarkListName;
    }

    public void setNewBookmarkListName(String newBookmarkListName) {
        this.newBookmarkListName = newBookmarkListName;
    }

    public void addBookmarkList() {
        BookmarkList list = new BookmarkList();
        list.setName(getNewBookmarkListName());
        saveBookmarkListAction(list);
        setNewBookmarkListName("");
    }
}