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
package io.goobi.viewer.api.rest.resourcebuilders;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.presentation.v2.Collection2;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.model.SuccessMessage;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RestApiException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.bookmark.Bookmark;
import io.goobi.viewer.model.bookmark.BookmarkList;
import io.goobi.viewer.model.bookmark.SessionStoreBookmarkManager;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * REST resource builder for bookmark lists owned by an authenticated user. Implements bookmark list operations backed by the database, including
 * support for sharing lists with user groups.
 */
public class UserBookmarkResourceBuilder extends AbstractBookmarkResourceBuilder {

    private static final Logger logger = LogManager.getLogger(UserBookmarkResourceBuilder.class);

    private final User user;

    public UserBookmarkResourceBuilder(User user) {
        this.user = user;
    }

    /**
     * Returns all BookmarkList owned by the current user.
     *
     * @return a list of all bookmark lists owned by the current user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public List<BookmarkList> getAllBookmarkLists() throws DAOException, IOException, RestApiException {
        List<BookmarkList> ret = DataManager.getInstance().getDao().getBookmarkLists(user);
        BookmarkList.sortBookmarkLists(ret);

        return ret;
    }

    /**
     * Returns the bookmark list with the given id, provided it is owned by the user or it is public or shared to him.
     *
     * @param id database ID of the bookmark list to retrieve
     * @return the BookmarkList with the given ID if accessible by the current user
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public BookmarkList getBookmarkListById(Long id) throws DAOException, IOException, RestApiException {

        BookmarkList bookmarkList = DataManager.getInstance().getDao().getBookmarkList(id);

        if (bookmarkList == null) {
            throw new RestApiException("No Bookmark list foud with id " + id, HttpServletResponse.SC_NOT_FOUND);
        }
        if (bookmarkList.isIsPublic()) {
            logger.trace("Serving public bookmark list {}", id);
            return bookmarkList;
        }

        if (user.equals(bookmarkList.getOwner())) {
            logger.trace("Serving bookmark list {} owned by user {}", id, user);
            return bookmarkList;
        }
        throw new RestApiException("User has no access to bookmark list " + id + " - request refused", HttpServletResponse.SC_FORBIDDEN);
    }

    /**
     * Adds a new Bookmark with the given pi, LOGID and page number to the current user's bookmark list with the given id. Returns 203 if no matching
     * bookmark list was found or 400 if the Bookmark could not be created (wrong pi/logid/page).
     *
     * @param id database ID of the target bookmark list
     * @param pi persistent identifier of the record to bookmark
     * @param logId structural element LOGID, or "-" for none
     * @param pageString page order number as string, or null
     * @return a SuccessMessage indicating whether the bookmark was successfully added
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public Bookmark addBookmarkToBookmarkList(Long id, String pi, String logId,
            String pageString) throws DAOException, IOException, RestApiException {
        Optional<BookmarkList> o = getAllBookmarkLists().stream().filter(bs -> bs.getId().equals(id)).findFirst();
        if (!o.isPresent()) {
            throw new RestApiException("No bookmark list with id '" + id + "' found for current user", HttpServletResponse.SC_NO_CONTENT);
        }

        try {
            Bookmark item = new Bookmark(pi, "-".equals(logId) ? null : logId, getPageOrder(pageString), false);
            if (!o.get().addItem(item)) {
                throw new RestApiException("Bookmark already exists in list", HttpServletResponse.SC_CONFLICT);
            }
            BookmarkList storedList = DataManager.getInstance().getDao().updateBookmarkList(o.get());
            if (storedList != null) {
                Bookmark storedItem = storedList.getItems().stream().filter(bm -> bm.equals(item)).findAny().orElse(null);
                return storedItem;
            } else {
                throw new DAOException("Bookmark not stored");
            }
        } catch (IndexUnreachableException | PresentationException e) {
            // Return 404 when the record cannot be found in the index (pi does not exist),
            // which is more semantically correct than 400 for a missing resource.
            throw new RestApiException(
                    "Failed to create bookmark with pi '" + pi + "', logid '" + logId + "' and page number '" + pageString + "': " + e.getMessage(),
                    HttpServletResponse.SC_NOT_FOUND);
        }
    }

    /**
     * Adds a new Bookmark with the given pi to the current users bookmark list with the given id.
     *
     * @param id database ID of the target bookmark list
     * @param pi persistent identifier of the record to bookmark
     * @return the newly created {@link Bookmark}
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public Bookmark addBookmarkToBookmarkList(Long id, String pi)
            throws DAOException, IOException, RestApiException {
        return addBookmarkToBookmarkList(id, pi, null, null);
    }

    /**
     * Removes a Bookmark with the given pi, logid and page number from the current users bookmark list with the given id. Returns 203 if no matching
     * bookmark list was found or 400 if the requested Bookmark is invalid (wrong pi/logid/page).
     *
     * @param id database ID of the target bookmark list
     * @param pi persistent identifier of the record to remove
     * @param logId structural element LOGID, or "-" for none
     * @param pageString page order number as string, or null
     * @return a SuccessMessage indicating whether the bookmark was successfully removed
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public SuccessMessage deleteBookmarkFromBookmarkList(Long id, String pi, String logId,
            String pageString) throws DAOException, IOException, RestApiException {
        Optional<BookmarkList> o = getAllBookmarkLists().stream().filter(bs -> bs.getId().equals(id)).findFirst();
        if (!o.isPresent()) {
            throw new RestApiException("No bookmark list with id '" + id + "' found for current user", HttpServletResponse.SC_NO_CONTENT);
        }

        try {
            Bookmark item = new Bookmark(pi, "-".equals(logId) ? null : logId, getPageOrder(pageString), false);
            boolean success = o.get().removeItem(item);
            DataManager.getInstance().getDao().updateBookmarkList(o.get());
            return new SuccessMessage(success);
        } catch (IndexUnreachableException | PresentationException e) {
            // Return 404 when the record cannot be found in the index (pi does not exist),
            // which is more semantically correct than 400 for a missing resource.
            throw new RestApiException(
                    "Failed to create bookmark with pi '" + pi + "', logid '" + logId + "' and page number '" + pageString + "': " + e.getMessage(),
                    HttpServletResponse.SC_NOT_FOUND);
        }
    }

    /**
     * Removes a Bookmark with the given pi from the current users bookmark list with the given id. Returns 203 if no matching bookmark list was found
     * or 400 if the requested Bookmark is invalid (wrong pi).
     *
     * @param id database ID of the target bookmark list
     * @param pi persistent identifier of the record to remove
     * @return a SuccessMessage indicating whether the bookmark was successfully removed
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public SuccessMessage deleteBookmarkFromBookmarkList(Long id, String pi)
            throws DAOException, IOException, RestApiException {
        return deleteBookmarkFromBookmarkList(id, pi, null, null);
    }

    /**
     * Adds a new BookmarkList with the given name to the current users bookmark lists.
     *
     * @param name desired name for the new bookmark list
     * @return a SuccessMessage indicating whether the new bookmark list was successfully created
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public BookmarkList addBookmarkList(String name) throws DAOException, IOException, RestApiException {

        if (userHasBookmarkList(user, name)) {
            throw new RestApiException("BookmarkList '" + name + "' already exists for the current user", HttpServletResponse.SC_BAD_REQUEST);
        }

        BookmarkList bookmarkList = new BookmarkList();
        bookmarkList.setName(name);
        bookmarkList.setOwner(user);
        bookmarkList.setIsPublic(false);
        if (DataManager.getInstance().getDao().addBookmarkList(bookmarkList) == null) {
            throw new RestApiException("Failed to persist bookmark list", HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return bookmarkList;
    }

    /**
     * Adds a new BookmarkList with a generated name to the current users bookmark lists.
     *
     * @return the newly created {@link BookmarkList}
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public BookmarkList addBookmarkList() throws DAOException, IOException, RestApiException {
        String name = SessionStoreBookmarkManager.generateNewBookmarkListName(getAllBookmarkLists());
        return addBookmarkList(name);
    }

    /**
     * Adds the current session bookmark list to the current user bookmark lists under a newly generated name.
     *
     * @param session the current HTTP session containing the session bookmark list
     * @return a SuccessMessage indicating whether the session bookmark list was successfully persisted to the user account
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    public SuccessMessage addUserBookmarkListFromSession(HttpSession session) throws DAOException, IOException, RestApiException {
        String name = SessionStoreBookmarkManager.generateNewBookmarkListName(getAllBookmarkLists());
        return addUserBookmarkListFromSession(name, session);
    }

    /**
     * Adds the current session bookmark list to the current user's bookmark lists under the given name.
     *
     * @param name desired name for the persisted bookmark list
     * @param session the current HTTP session containing the session bookmark list
     * @return a SuccessMessage indicating whether the session bookmark list was successfully persisted under the given name
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    public SuccessMessage addUserBookmarkListFromSession(String name, HttpSession session) throws DAOException, IOException, RestApiException {

        Optional<BookmarkList> bookmarkList = DataManager.getInstance().getBookmarkManager().getBookmarkList(session);
        if (bookmarkList.isPresent()) {
            bookmarkList.get().setName(name);
            boolean success = DataManager.getInstance().getDao().addBookmarkList(bookmarkList.get()) != null;
            return new SuccessMessage(success);
        }

        throw new RestApiException("No session bookmark list found", HttpServletResponse.SC_NOT_FOUND);
    }

    /**
     * Deletes the current user's bookmark list with the given id. If no such bookmark list could be found a message with 'success:false' is returned,
     * otherwise one with 'success:true'.
     *
     * @param id The bookmark list id
     * @return an object containing the boolean property 'success', detailing whether the operation was successful
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public SuccessMessage deleteBookmarkList(Long id) throws DAOException, IOException, RestApiException {

        Optional<BookmarkList> bookmarkList = getBookmarkList(user, id);
        if (bookmarkList.isPresent()) {
            DataManager.getInstance().getDao().deleteBookmarkList(bookmarkList.get());
            return new SuccessMessage(true);
        }

        throw new RestApiException("No bookmark list with id '" + id + "' found for user " + user, HttpServletResponse.SC_NOT_FOUND);
    }

    /**
     * Returns the user bookmark list with the given ID.
     *
     * @param id database ID of the bookmark list to serialize
     * @param urls API URL manager used to construct absolute resource URLs
     * @return the bookmark list serialized as a Mirador-compatible JSON string
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    @Override
    public String getBookmarkListForMirador(Long id, AbstractApiUrlManager urls)
            throws DAOException, IOException, RestApiException, ViewerConfigurationException, IndexUnreachableException, PresentationException {

        Optional<BookmarkList> bookmarkList = getBookmarkList(user, id);
        if (bookmarkList.isPresent()) {
            return bookmarkList.get().getMiradorJsonObject(urls.getApplicationUrl(), urls.getApiUrl());
        }

        throw new RestApiException("No bookmark list with id '" + id + "' found for user " + user, HttpServletResponse.SC_NOT_FOUND);
    }

    /**
     * Returns the bookmark list containing the object with the given pi, logid and page number if is contained in any bookmark list of the current
     * user. Otherwise an json object with the property "success:false" is returned.
     *
     * @param pi persistent identifier of the record to search for
     * @param logId structural element LOGID, or "-" for none
     * @param pageString page order number as string, or null
     * @return a list of bookmark lists belonging to the current user that contain the specified item
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    public List<BookmarkList> getContainingUserBookmarkLists(String pi, String logId,
            String pageString) throws DAOException, IOException, RestApiException {
        logger.trace("getContainingUserBookmarkList: {}/{}/{}", pi, pageString, logId);
        List<BookmarkList> bookmarkLists = getAllBookmarkLists();
        if (bookmarkLists == null) {
            return Collections.emptyList();
        }

        try {
            Bookmark item = new Bookmark(pi, "-".equals(logId) ? null : logId, getPageOrder(pageString), false);
            return bookmarkLists.stream().filter(bs -> bs.getItems().contains(item)).collect(Collectors.toList());
        } catch (IndexUnreachableException | PresentationException e) {
            throw new RestApiException("Error retrieving bookmark lists: " + e.toString(), HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Returns the bookmark list containing the object with the given pi if is contained in any bookmark list of the current user. Otherwise an json
     * object with the property "success:false" is returned.
     *
     * @param pi persistent identifier of the record to search for
     * @return a list of bookmark lists belonging to the current user that contain the record with the given PI
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    public List<BookmarkList> getContainingUserBookmarkLists(String pi) throws DAOException, IOException, RestApiException {
        return getContainingUserBookmarkLists(pi, null, null);
    }

    /**
     * Counts the items contained in the current user's bookmark list with the given id and returns the number as plain integer. If no session store
     * bookmark list exists, 0 is returned.
     *
     * @param id database ID of the bookmark list to count items in
     * @return the number of bookmarks in the user's bookmark list with the given ID
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.io.IOException if any.
     */
    public Long countUserBookmarks(Long id) throws RestApiException, DAOException, IOException {
        return getBookmarkListById(id).getItems().stream().count();
    }

    /**
     * @param user the user whose bookmark lists are checked
     * @param name the bookmark list name to look for
     * @return true if given user has bookmark list with given name; false otherwise
     * @throws RestApiException if the REST request cannot be processed
     * @throws IOException if an I/O error occurs
     * @throws DAOException if a database error occurs
     */
    private boolean userHasBookmarkList(User user, String name) throws DAOException, IOException, RestApiException {
        return getAllBookmarkLists().stream().anyMatch(bs -> bs.getName() != null && bs.getName().equals(name));
    }

    /**
     * @param user the owner whose bookmark lists are searched
     * @param id the bookmark list ID to find
     * @return Optional<BookmarkList>
     * @throws DAOException if a database error occurs
     */
    private static Optional<BookmarkList> getBookmarkList(User user, Long id) throws DAOException {
        List<BookmarkList> bookmarkLists = DataManager.getInstance().getDao().getBookmarkLists(user);
        if (bookmarkLists != null) {
            return bookmarkLists.stream().filter(bs -> bs.getId().equals(id)).findFirst();
        }

        return Optional.empty();
    }

    /**
     * isInGroup.
     *
     * @param user user to check membership for
     * @param group group whose member list is inspected
     * @return true if the given user is a member of the given group, false otherwise
     */
    public boolean isInGroup(User user, UserGroup group) {
        try {
            return group.getMembers().contains(user);
        } catch (DAOException e) {
            logger.error("Cannot determine user affiliation with group: {}", e.toString());
            return false;
        }
    }

    /**
     * getAsCollection.
     *
     * @param id database ID of the bookmark list to convert
     * @param urls API URL manager used to construct absolute resource URLs
     * @return the IIIF Presentation v2 Collection representing the user's bookmark list with the given ID
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.RestApiException if any.
     */
    @Override
    public Collection2 getAsCollection(Long id, AbstractApiUrlManager urls) throws DAOException, RestApiException {

        Optional<BookmarkList> list = getBookmarkList(user, id);
        if (list.isPresent()) {
            return createCollection(list.get(), urls);
        }

        throw new RestApiException("No bookmark list with id '" + id + "' found for user " + user, HttpServletResponse.SC_NOT_FOUND);
    }

    @Override
    public Collection2 createCollection(BookmarkList list, AbstractApiUrlManager urls) {
        String url = urls.path(ApiUrls.USERS_BOOKMARKS, ApiUrls.USERS_BOOKMARKS_LIST_IIIF).params(user.getId(), list.getId()).build();
        return createCollection(list, url);
    }

    @Override
    public void updateBookmarkList(BookmarkList bookmarkList) throws IllegalRequestException, DAOException {
        if (bookmarkList.getOwner() != null && bookmarkList.getOwner().getId() != null && bookmarkList.getOwner().getId().equals(this.user.getId())) {
            DataManager.getInstance().getDao().updateBookmarkList(bookmarkList);
        } else {
            throw new IllegalRequestException("Cannot update foreign bookmark list");

        }
    }

}
