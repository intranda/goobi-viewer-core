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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Attribute;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.jdom2.Namespace;

import de.unigoettingen.sub.commons.cache.CacheUtils;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import io.goobi.viewer.controller.BCrypt;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.XmlTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider.SortOrder;
import io.goobi.viewer.managedbeans.tabledata.TableDataSource;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.administration.MaintenanceMode;
import io.goobi.viewer.model.administration.configeditor.VimSwapFile;
import io.goobi.viewer.model.job.download.PdfDownloadJob;
import io.goobi.viewer.model.security.Role;
import io.goobi.viewer.model.security.authentication.AuthenticationProviderException;
import io.goobi.viewer.model.security.user.IpRange;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;
import io.goobi.viewer.model.security.user.UserRole;
import io.goobi.viewer.model.security.user.UserTools;
import io.goobi.viewer.model.translations.admin.MessageEntry;
import io.goobi.viewer.model.translations.admin.TranslationGroup;
import io.goobi.viewer.model.translations.admin.TranslationGroup.TranslationGroupType;
import io.goobi.viewer.model.translations.admin.TranslationGroupItem;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.event.AjaxBehaviorEvent;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.Part;

/**
 * Administration backend functions.
 */
@Named
@SessionScoped
public class AdminBean implements Serializable {

    private static final long serialVersionUID = -8334669036711935331L;

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(AdminBean.class);

    static final int DEFAULT_ROWS_PER_PAGE = 50;

    private static final Object TRANSLATION_LOCK = new Object();

    private static String translationGroupsEditorSession = null;

    @Inject
    private SocketBean socketBean;

    @Inject
    private UserBean userBean;

    private TableDataProvider<User> lazyModelUsers;

    private User currentUser = null;
    private UserGroup currentUserGroup = null;
    private Role currentRole = null;
    /** Ordered lists of pending membership changes, applied on save. */
    private final List<UserRole> userRolesToSave = new ArrayList<>();
    private final List<UserRole> userRolesToDelete = new ArrayList<>();
    private UserRole currentUserRole = null;
    private IpRange currentIpRange = null;
    private TranslationGroup currentTranslationGroup = null;
    /** Session-scoped cached copy of {@link #getAllTranslationGroups()}; guarded by {@link #TRANSLATION_LOCK}. null = not built / invalidated. */
    private List<TranslationGroup> cachedTranslationGroups = null;
    private MaintenanceMode maintenanceMode;

    /** Current password for password change. */
    private String currentPassword = null;
    /** New password. */
    private String passwordOne = "";
    /** New password confirmation. */
    private String passwordTwo = "";
    private String emailConfirmation = "";
    private boolean deleteUserContributions = false;

    private Role memberRole;

    private transient Part uploadedAvatarFile;

    private final CacheUtils cacheUtils = new CacheUtils(ContentServerCacheManager.getInstance());

    /**
     * Creates a new AdminBean instance.
     */
    public AdminBean() {
        // the emptiness inside
    }

    /**
     * init.
     */
    @PostConstruct
    public void init() {
        try {
            memberRole = DataManager.getInstance().getDao().getRole("member");
        } catch (DAOException e) {
            logger.error(e.getMessage(), e);
        }

        lazyModelUsers = new TableDataProvider<>(new TableDataSource<User>() {

            @Override
            public List<User> getEntries(int first, int pageSize, final String sortField, final SortOrder sortOrder, Map<String, String> filters) {
                logger.trace("getEntries<User>, {}-{}", first, first + pageSize);
                try {
                    String useSortField = sortField;
                    SortOrder useSortOrder = sortOrder;
                    if (StringUtils.isBlank(useSortField)) {
                        useSortField = "id";
                    }
                    return DataManager.getInstance().getDao().getUsers(first, pageSize, useSortField, useSortOrder.asBoolean(), filters);
                } catch (DAOException e) {
                    logger.error(e.getMessage(), e);
                }
                return Collections.emptyList();
            }

            @Override
            public long getTotalNumberOfRecords(Map<String, String> filters) {
                try {
                    return DataManager.getInstance().getDao().getUserCount(filters);
                } catch (DAOException e) {
                    logger.error(e.getMessage(), e);
                    return 0;
                }
            }

            @Override
            public void resetTotalNumberOfRecords() {
                // 
            }
        });
        lazyModelUsers.setEntriesPerPage(DEFAULT_ROWS_PER_PAGE);
        lazyModelUsers.getFilter("firstName_lastName_nickName_email");
    }
    //
    // User

    /**
     * Returns all users in the DB. Needed for getting a list of users (e.g for adding user group members).
     *
     * @return a list of all registered users sorted by display name
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<User> getAllUsers() throws DAOException {
        List<User> users = DataManager.getInstance().getDao().getAllUsers(true);
        Collections.sort(users);
        return users;
    }

    /**
     * getAllUsersExcept.
     *
     * @param usersToExclude set of users to omit from the result
     * @should return all users except given
     * @return a list of all registered users excluding the specified users
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<User> getAllUsersExcept(Set<User> usersToExclude) throws DAOException {
        List<User> ret = getAllUsers();
        if (usersToExclude != null && !usersToExclude.isEmpty()) {
            ret.removeAll(usersToExclude);
        }

        return ret;
    }

    /**
     * saveUserAction.
     *
     * @param user user to save
     * @param forceCheckCurrentPassword If true, even if an admin is changing their own password
     * @param returnPage navigation outcome returned on success
     * @return the navigation outcome for the return page on success, or empty string on failure
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String saveUserAction(User user, boolean forceCheckCurrentPassword, String returnPage) throws DAOException {
        if (this.saveUser(user, forceCheckCurrentPassword)) {
            return returnPage;
        }
        return "";
    }

    /**
     * resetUserAction.
     *
     * @param user user whose fields are restored from backup
     * @param returnPage navigation outcome to return after reset
     * @return the navigation outcome for the return page
     */
    public String resetUserAction(User user, String returnPage) {
        user.backupFields();
        return returnPage;
    }

    /**
     * Saves the given use. Attention: Used by regular users editing their own profile as well.
     *
     * @param user User to save
     * @param forceCheckCurrentPassword If true, even if an admin is changing their own password
     * @return true if the user was saved successfully, false otherwise
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public boolean saveUser(User user, boolean forceCheckCurrentPassword) throws DAOException {

        //first check if current user has the right to edit the given user
        User activeUser = BeanUtils.getUserBean().getUser();
        if (user == null || activeUser == null || (!activeUser.isSuperuser() && !activeUser.getId().equals(user.getId()))) {
            Messages.error(StringConstants.MSG_ADMIN_SAVE_ERROR);
            return false;
        }

        // Do not allow the same nickname being used for multiple users
        if (user.getNickName() != null) {
            user.setNickName(user.getNickName().trim());
        }
        if (UserTools.isEmailInUse(user.getEmail(), user.getId())) {
            Messages.error("email", ViewerResourceBundle.getTranslation("user_emailTaken", null).replace("{0}", user.getEmail().trim()));
            return false;
        }
        // Users without a nickname (e.g. accounts created without a display name) skip the uniqueness check
        if (user.getNickName() != null && UserTools.isNicknameInUse(user.getNickName(), user.getId())) {
            Messages.error("displayName", ViewerResourceBundle.getTranslation("user_nicknameTaken", null).replace("{0}", user.getNickName().trim()));
            return false;
        }
        if (user.getId() != null) {
            // Existing user
            if (StringUtils.isNotEmpty(passwordOne) || StringUtils.isNotEmpty(passwordTwo)) {
                // Check current password entry if user not an admin or forceCheckCurrentPassword==true
                if ((forceCheckCurrentPassword || (!activeUser.isSuperuser() && activeUser.getId().equals(user.getId())))
                        && (currentPassword == null || !new BCrypt().checkpw(currentPassword, user.getPasswordHash()))) {
                    Messages.error("user_currentPasswordWrong");
                    return false;
                }
                if (!passwordOne.equals(passwordTwo)) {
                    Messages.error("user_passwordMismatch");
                    return false;
                }
                user.setNewPassword(passwordOne);
            }
            if (DataManager.getInstance().getDao().updateUser(user) != null) {
                if (StringUtils.isNotEmpty(passwordOne)) {
                    DataManager.getInstance().getDao().deleteAllUserTokensForUser(user);
                    logger.info("Revoked all bearer tokens for user {} due to password change", user.getEmail());
                }
                Messages.info("user_saveSuccess");
            } else {
                Messages.error(StringConstants.MSG_ADMIN_SAVE_ERROR);
                return false;
            }
        } else {
            // New user
            if (DataManager.getInstance().getDao().getUserByEmail(user.getEmail()) != null) {
                // Do not allow the same email address being used for multiple users
                Messages.error("newUserExist");
                logger.debug("User account already exists for '{}'.", user.getEmail());
                return false;
            }
            if (StringUtils.isEmpty(passwordOne) || StringUtils.isEmpty(passwordTwo)) {
                Messages.error("newUserPasswordOneRequired");
                return false;
            } else if (!passwordOne.equals(passwordTwo)) {
                Messages.error("user_passwordMismatch");
                return false;
            } else {
                user.setNewPassword(passwordOne);

            }
            if (DataManager.getInstance().getDao().addUser(user) != null) {
                Messages.info("newUserCreated");
                currentPassword = null;
                passwordOne = "";
                passwordTwo = "";
            } else {
                Messages.error(StringConstants.MSG_ADMIN_SAVE_ERROR);
                return false;
            }
        }

        //update changes to current user in userBean
        if (activeUser.getId().equals(user.getId())) {
            User newUser = DataManager.getInstance().getDao().getUser(activeUser.getId());
            newUser.backupFields();
            BeanUtils.getUserBean().setUser(newUser);
        }

        return true;
    }

    /**
     * Deletes the given User and optionally their contributions. This method is user for admin-induced deletion of other users as well as
     * self-deletion by a user.
     *
     * @param user User to be deleted
     * @param deleteContributions If true, all content created by this user will also be deleted
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should remove user comments and campaign statistic entries when deleteContent flag is true
     * @should reassign comments and statistics to different user when deleteContent flag is false
     * @should keep user if comments cannot be deleted
     * @should keep user if comments cannot be listed
     */
    public String deleteUserAction(User user, boolean deleteContributions) throws DAOException {
        if (user == null) {
            return "";
        }
        if (StringUtils.isBlank(emailConfirmation) || !emailConfirmation.equals(user.getEmail())) {
            Messages.error("admin__error_email_mismatch");
            return "";
        }

        // Prevent deletion if user owns user groups
        if (!user.getUserGroupOwnerships().isEmpty()) {
            Messages.error("admin__error_delete_user_group_ownerships");
            return "";
        }

        logger.debug("Deleting user: {} (delete contributions: {})", user.getDisplayName(), deleteContributions);
        if (deleteContributions) {
            // Delete all public content created by this user
            if (!UserTools.deleteUserPublicContributions(user)) {
                Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
                return "";
            }
        } else if (!UserTools.anonymizeUserPublicContributions(user)) {
            // Move all public content to an anonymous user
            Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
            return "";
        }

        // Finally, delete user (and any user-created data that's not publicly visible)
        if (UserTools.deleteUser(user)) {
            // If user is deleting themselves, log them out; do not redirect to admin page
            if (userBean != null && user.equals(userBean.getUser())) {
                logger.trace("User self-deletion: {}", user.getId());
                try {
                    userBean.logout();
                } catch (AuthenticationProviderException | IOException e) {
                    logger.error(e.getMessage(), e);
                }
                return "pretty:index";
            }

            Messages.info(StringConstants.MSG_ADMIN_DELETED_SUCCESSFULLY);
            return "pretty:adminUsers";
        }

        Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
        return "";
    }

    /**
     * resetCurrentUserAction.
     */
    public void resetCurrentUserAction() {
        currentUser = new User();
        emailConfirmation = "";
        deleteUserContributions = false;
    }

    /**
     * Returns all user groups in the DB. Needed for getting a list of users (e.g for adding user group members).
     *
     * @return a list of all user groups in the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<UserGroup> getAllUserGroups() throws DAOException {
        logger.trace("getAllUserGroups");
        return DataManager.getInstance().getDao().getAllUserGroups();
    }

    /**
     * Persists changes in <code>currentUserGroup</code>.
     *
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String saveUserGroupAction() throws DAOException {
        if (currentUserGroup == null) {
            return "pretty:adminGroups";
        }

        // Apply persistence changes to memberships
        updateUserRoles();
        currentUserGroup.setMemberships(null);

        if (getCurrentUserGroup().getId() != null) {
            if (DataManager.getInstance().getDao().updateUserGroup(getCurrentUserGroup()) != null) {
                Messages.info(StringConstants.MSG_ADMIN_UPDATED_SUCCESSFULLY);
            } else {
                Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
                return "pretty:adminGroupEdit";
            }
        } else {
            if (DataManager.getInstance().getDao().addUserGroup(getCurrentUserGroup()) != null) {
                Messages.info(StringConstants.MSG_ADMIN_ADDED_SUCCESSFULLY);
            } else {
                Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
                return "pretty:adminGroupNew";
            }
        }
        setCurrentUserGroup(null);

        return "pretty:adminGroups";
    }

    /**
     * deleteUserGroupAction.
     *
     * @param userGroup user group to delete from the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void deleteUserGroupAction(UserGroup userGroup) throws DAOException {
        if (DataManager.getInstance().getDao().deleteUserGroup(userGroup)) {
            Messages.info(StringConstants.MSG_ADMIN_DELETED_SUCCESSFULLY);
        } else {
            Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
        }
    }

    /**
     * resetCurrentUserGroupAction.
     */
    public void resetCurrentUserGroupAction() {
        currentUserGroup = new UserGroup();
    }

    // Role

    /**
     * Returns a list of all existing roles. Required for admin tab components.
     *
     * @return a list of all role definitions in the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<Role> getAllRoles() throws DAOException {
        return DataManager.getInstance().getDao().getAllRoles();
    }

    /**
     * saveRoleAction.
     *
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void saveRoleAction() throws DAOException {
        if (getCurrentRole().getId() != null) {
            if (DataManager.getInstance().getDao().updateRole(getCurrentRole()) != null) {
                Messages.info(StringConstants.MSG_ADMIN_UPDATED_SUCCESSFULLY);
            } else {
                Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
            }
        } else {
            if (DataManager.getInstance().getDao().addRole(getCurrentRole()) != null) {
                Messages.info(StringConstants.MSG_ADMIN_ADDED_SUCCESSFULLY);
            } else {
                Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
            }
        }
        setCurrentRole(null);
    }

    /**
     * deleteRoleAction.
     *
     * @param role role to delete from the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void deleteRoleAction(Role role) throws DAOException {
        if (DataManager.getInstance().getDao().deleteRole(role)) {
            Messages.info(StringConstants.MSG_ADMIN_DELETED_SUCCESSFULLY);
        } else {
            Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
        }
    }

    /**
     * resetCurrentRoleAction.
     */
    public void resetCurrentRoleAction() {
        currentRole = new Role();
    }

    // UserRole

    /**
     * resetCurrentUserRoleAction.
     */
    public void resetCurrentUserRoleAction() {
        currentUserRole = new UserRole(getCurrentUserGroup(), null, memberRole);
    }

    /**
     * resetDirtyUserRolesAction.
     */
    public void resetDirtyUserRolesAction() {
        userRolesToSave.clear();
        userRolesToDelete.clear();
        // Reset working list in the user group object
        if (currentUserGroup != null) {
            currentUserGroup.setMemberships(null);
        }
    }

    /**
     * Adds currentUserRole to the list of UserRoles to be saved.
     *
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     * @should add user if not yet in group
     */
    public void addUserRoleAction() throws DAOException {
        logger.trace("addUserRoleAction: {}", currentUserRole);
        if (currentUserRole == null) {
            logger.trace("currentUserRole not set");
            Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
            return;
        }
        if (currentUserRole.getUser() == null) {
            logger.trace("currentUserRole: User not set");
            Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
            return;
        }

        if (currentUserGroup != null && !currentUserGroup.getMemberships().contains(currentUserRole)) {
            logger.trace("adding user");
            UserRole userRole = currentUserRole;
            currentUserGroup.getMemberships().add(userRole);
            // If this role was queued for deletion, adding it back cancels that; otherwise queue it for saving.
            if (!userRolesToDelete.removeIf(r -> r == userRole)) {
                userRolesToSave.add(userRole);
            }
        }
        resetCurrentUserRoleAction();
    }

    /**
     * Adds the given UserRole to the list of UserRoles to be deleted.
     *
     * @param userRole membership entry to mark for deletion
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void deleteUserRoleAction(UserRole userRole) throws DAOException {
        logger.trace("deleteUserRoleAction: {}", userRole);
        if (currentUserGroup != null && currentUserGroup.getMemberships().contains(userRole)) {
            currentUserGroup.getMemberships().remove(userRole);
            // If this role was only queued for saving (never persisted), removing it is a net no-op;
            // otherwise queue it for deletion.
            if (!userRolesToSave.removeIf(r -> r == userRole)) {
                userRolesToDelete.add(userRole);
            }
        }
    }

    /**
     * saveUserRoleAction.
     *
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should save dirty user roles to database so they become retrievable via DAO
     * @should multiple roles added on new group
     */
    public void updateUserRoles() throws DAOException {
        logger.trace("updateUserRoles: {} to save, {} to delete", userRolesToSave.size(), userRolesToDelete.size());
        if (userRolesToSave.isEmpty() && userRolesToDelete.isEmpty()) {
            return;
        }

        try {
            for (UserRole userRole : userRolesToSave) {
                logger.trace("Saving UserRole: {}", userRole);
                // If the user group is not yet persisted, add it to DB first
                if (userRole.getUserGroup() != null && userRole.getUserGroup().getId() == null) {
                    logger.trace("adding new user group: {}", userRole.getUserGroup());
                    if (DataManager.getInstance().getDao().addUserGroup(userRole.getUserGroup()) == null) {
                        logger.error("Could not save UserRole: {}", userRole);
                        Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
                        continue;
                    }
                }
                if (userRole.getId() != null) {
                    // existing
                    if (DataManager.getInstance().getDao().updateUserRole(userRole) != null) {
                        Messages.info("userGroup_membershipUpdateSuccess");
                    } else {
                        Messages.error("userGroup_membershipUpdateFailure");
                    }
                } else {
                    // new
                    if (DataManager.getInstance().getDao().addUserRole(userRole) != null) {
                        Messages.info("userGroup_memberAddSuccess");
                    } else {
                        Messages.error("userGroup_memberAddFailure");
                    }
                }
            }
            for (UserRole userRole : userRolesToDelete) {
                logger.trace("Deleting UserRole: {}", userRole);
                if (userRole.getId() != null) {
                    if (DataManager.getInstance().getDao().deleteUserRole(userRole)) {
                        Messages.info(StringConstants.MSG_ADMIN_DELETED_SUCCESSFULLY);
                    } else {
                        Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
                    }
                }
            }
        } finally {
            resetDirtyUserRolesAction();
        }
    }

    // IpRange

    /**
     * getAllIpRanges.
     *
     * @return all IpRanges from the database
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public List<IpRange> getAllIpRanges() throws DAOException {
        return DataManager.getInstance().getDao().getAllIpRanges();
    }

    /**
     * saveIpRangeAction.
     *
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String saveIpRangeAction() throws DAOException {
        if (getCurrentIpRange().getId() != null) {
            IpRange updated = DataManager.getInstance().getDao().updateIpRange(getCurrentIpRange());
            if (updated != null) {
                currentIpRange = updated;
                Messages.info(StringConstants.MSG_ADMIN_UPDATED_SUCCESSFULLY);
            } else {
                Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
                return "pretty:adminIpRangeEdit";
            }
        } else {
            IpRange added = DataManager.getInstance().getDao().addIpRange(getCurrentIpRange());
            if (added != null) {
                currentIpRange = added;
                Messages.info(StringConstants.MSG_ADMIN_ADDED_SUCCESSFULLY);
            } else {
                Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
                return "pretty:adminIpRangeNew";
            }
        }
        setCurrentIpRange(null);

        return "pretty:adminIpRanges";
    }

    /**
     * deleteIpRangeAction.
     *
     * @param ipRange IP range entry to delete from the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public void deleteIpRangeAction(IpRange ipRange) throws DAOException {
        if (DataManager.getInstance().getDao().deleteIpRange(ipRange)) {
            Messages.info(StringConstants.MSG_ADMIN_DELETED_SUCCESSFULLY);
        } else {
            Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
        }
    }

    /**
     * resetCurrentIpRangeAction.
     */
    public void resetCurrentIpRangeAction() {
        currentIpRange = new IpRange();
    }

    /**
     * saveMaintenanceModeAction.
     *
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String saveMaintenanceModeAction() throws DAOException {
        MaintenanceMode updated = DataManager.getInstance().getDao().updateMaintenanceMode(getMaintenanceMode());
        if (updated != null) {
            // Continue working with the persisted instance so translations added during this edit carry their
            // generated id for subsequent saves in this session (no orphan removal on this collection, so a stale
            // id-less translation would otherwise be inserted as a duplicate rather than updated).
            this.maintenanceMode = updated;
            Messages.info(StringConstants.MSG_ADMIN_UPDATED_SUCCESSFULLY);
        } else {
            Messages.info(StringConstants.MSG_ADMIN_SAVE_ERROR);
            return "pretty:adminIpRangeEdit";
        }

        return "pretty:adminMaintenanceMode";
    }

    /**
     * Ajax event listener for saving the maintenance mode after the enabled/disabled status has been toggled. Using a valueChangeListener instead
     * (via viewerComponent:toggleSwitch) resulted in the listener firing before the setter.
     * 
     * @param event {@link AjaxBehaviorEvent}
     * @throws DAOException if a database error occurs
     */
    public void maintenanceModeToggleChangedListener(AjaxBehaviorEvent event) throws DAOException {
        // logger.trace("maintenanceModeToggleChangedListener"); //NOSONAR Debug
        saveMaintenanceModeAction();
    }

    /**
     * Getter for the field <code>currentUser</code>.
     *
     * @return the {@link io.goobi.viewer.model.security.user.User} currently being edited in the admin interface, or null if none selected
     */
    public User getCurrentUser() {
        return currentUser;
    }

    /**
     * Setter for the field <code>currentUser</code>.
     *
     * @param currentUser the user currently being edited in the admin interface
     */
    public void setCurrentUser(User currentUser) {
        this.currentUser = currentUser;
    }

    /**
     * Returns the user ID of <code>currentUser</code>.
     *
     * @return <code>currentUser.id</code> if loaded and has ID; null if not
     */
    public Long getCurrentUserId() {
        if (currentUser != null && currentUser.getId() != null) {
            return currentUser.getId();
        }

        return null;
    }

    /**
     * Sets the current user by loading them from the DB via the given user ID.
     *
     * @param id database ID of the user to load
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public void setCurrentUserId(Long id) throws DAOException {
        this.currentUser = DataManager.getInstance().getDao().getUser(id);
    }

    /**
     * Getter for the field <code>currentUserGroup</code>.
     *
     * @return the user group currently selected for editing
     */
    public UserGroup getCurrentUserGroup() {
        return this.currentUserGroup;
    }

    /**
     * Setter for the field <code>currentUserGroup</code>.
     *
     * @param userGroup user group to set as currently edited
     */
    public void setCurrentUserGroup(UserGroup userGroup) {
        this.currentUserGroup = userGroup;
    }

    /**
     * Returns the user ID of <code>currentUserGroup</code>.
     *
     * @return <code>currentUserGroup.id</code> if loaded and has ID; null if not
     */
    public Long getCurrentUserGroupId() {
        if (currentUserGroup != null && currentUserGroup.getId() != null) {
            return currentUserGroup.getId();
        }

        return null;
    }

    /**
     * Sets <code>currentUserGroup</code> by loading it from the DB via the given ID.
     *
     * @param id database ID of the user group to load
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public void setCurrentUserGroupId(Long id) throws DAOException {
        // PrettyFaces injects this path parameter on every request, including postbacks. Reloading on a postback
        // would discard the transient membership edits, so only fetch when switching to a different group.
        if (currentUserGroup == null || !Objects.equals(currentUserGroup.getId(), id)) {
            this.currentUserGroup = DataManager.getInstance().getDao().getUserGroup(id);
        }
    }

    /**
     * Getter for the field <code>currentRole</code>.
     *
     * @return the {@link io.goobi.viewer.model.security.Role} currently being edited in the admin interface, or null if none selected
     */
    public Role getCurrentRole() {
        return currentRole;
    }

    /**
     * Setter for the field <code>currentRole</code>.
     *
     * @param currentRole the role currently being edited in the admin interface
     */
    public void setCurrentRole(Role currentRole) {
        this.currentRole = currentRole;
    }

    /**
     * Getter for unit tests.
     */
    List<UserRole> getUserRolesToSave() {
        return userRolesToSave;
    }

    /**
     * Getter for unit tests.
     */
    List<UserRole> getUserRolesToDelete() {
        return userRolesToDelete;
    }

    /**
     * Getter for the field <code>currentUserRole</code>.
     *
     * @return the {@link io.goobi.viewer.model.security.user.UserRole} assignment currently being edited, or null if none selected
     */
    public UserRole getCurrentUserRole() {
        return currentUserRole;
    }

    /**
     * Setter for the field <code>currentUserRole</code>.
     *
     * @param currentUserRole the user-role assignment currently being edited
     */
    public void setCurrentUserRole(UserRole currentUserRole) {
        this.currentUserRole = currentUserRole;
    }

    /**
     * Getter for the field <code>currentIpRange</code>.
     *
     * @return the {@link io.goobi.viewer.model.security.user.IpRange} currently being edited in the admin interface, or null if none selected
     */
    public IpRange getCurrentIpRange() {
        return currentIpRange;
    }

    /**
     * Setter for the field <code>currentIpRange</code>.
     *
     * @param currentIpRange the IP range currently being edited in the admin interface
     */
    public void setCurrentIpRange(IpRange currentIpRange) {
        this.currentIpRange = currentIpRange;
    }

    /**
     * Returns the user ID of <code>currentIpRange</code>.
     *
     * @return <code>currentIpRange.id</code> if loaded and has ID; null if not
     */
    public Long getCurrentIpRangeId() {
        if (currentIpRange != null && currentIpRange.getId() != null) {
            return currentIpRange.getId();
        }

        return null;
    }

    /**
     * Sets <code>currentIpRange</code> by loading it from the DB via the given ID.
     *
     * @param id database ID of the IP range to load
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public void setCurrentIpRangeId(Long id) throws DAOException {
        this.currentIpRange = DataManager.getInstance().getDao().getIpRange(id);
    }

    // Lazy models

    /**
     * Getter for the field <code>lazyModelUsers</code>.
     *
     * @return the {@link io.goobi.viewer.managedbeans.tabledata.TableDataProvider} used for paginated user listing in the admin interface
     */
    public TableDataProvider<User> getLazyModelUsers() {
        return lazyModelUsers;
    }

    /**
     * getPageUsers.
     *
     * @return a list of users for the current page in the paginated user list
     */
    public List<User> getPageUsers() {
        return lazyModelUsers.getPaginatorList();
    }

    /**
     * Getter for the field <code>currentPassword</code>.
     *
     * @return the current password entered for verification, or null if not set
     */
    public String getCurrentPassword() {
        return currentPassword;
    }

    /**
     * Setter for the field <code>currentPassword</code>.
     *
     * @param currentPassword the current password entered for verification
     */
    public void setCurrentPassword(String currentPassword) {
        this.currentPassword = currentPassword;
    }

    /**
     * Getter for the field <code>passwordOne</code>.
     *
     * @return the new password entered in the first password field, or null if not set
     */
    public String getPasswordOne() {
        return passwordOne;
    }

    /**
     * Setter for the field <code>passwordOne</code>.
     *
     * @param passwordOne the new password entered in the first password field
     */
    public void setPasswordOne(String passwordOne) {
        this.passwordOne = passwordOne;
    }

    /**
     * Getter for the field <code>passwordTwo</code>.
     *
     * @return the new password entered in the confirmation password field, or null if not set
     */
    public String getPasswordTwo() {
        return passwordTwo;
    }

    /**
     * Setter for the field <code>passwordTwo</code>.
     *
     * @param passwordTwo the new password entered in the confirmation password field
     */
    public void setPasswordTwo(String passwordTwo) {
        this.passwordTwo = passwordTwo;
    }

    /**
     * Getter for the field <code>emailConfirmation</code>.
     *
     * @return the email address entered for confirmation during account deletion, or null if not set
     */
    public String getEmailConfirmation() {
        return emailConfirmation;
    }

    /**
     * Setter for the field <code>emailConfirmation</code>.
     *
     * @param emailConfirmation the email address entered for confirmation during account deletion
     */
    public void setEmailConfirmation(String emailConfirmation) {
        this.emailConfirmation = emailConfirmation;
    }

    /**
     * isDeleteUserContributions.
     *
     * @return true if all user contributions (comments, bookmarks) should be deleted when deleting the user account; false otherwise
     */
    public boolean isDeleteUserContributions() {
        return deleteUserContributions;
    }

    /**
     * Setter for the field <code>deleteUserContributions</code>.
     *
     * @param deleteUserContributions true to delete all user contributions (comments, bookmarks) when deleting the user account
     */
    public void setDeleteUserContributions(boolean deleteUserContributions) {
        logger.trace("setDeleteUserContributions: {}", deleteUserContributions);
        this.deleteUserContributions = deleteUserContributions;
    }

    /**
     * deleteFromCache.
     *
     * @param identifiers list of record identifiers to evict from cache
     * @param fromContentCache true to clear entries from the content cache
     * @param fromThumbnailCache true to clear entries from the thumbnail cache
     * @return a int.
     */
    public int deleteFromCache(List<String> identifiers, boolean fromContentCache, boolean fromThumbnailCache) {
        return cacheUtils.deleteFromCache(identifiers, fromContentCache, fromThumbnailCache);
    }

    /**
     * deleteFromCache.
     *
     * @param identifiers list of record identifiers to evict from cache
     * @param fromContentCache true to clear entries from the content cache
     * @param fromThumbnailCache true to clear entries from the thumbnail cache
     * @param fromPdfCache true to delete PDF download jobs and files for each identifier
     * @return a int.
     * @throws io.goobi.viewer.exceptions.DAOException if a database error occurs
     */
    public int deleteFromCache(List<String> identifiers, boolean fromContentCache, boolean fromThumbnailCache, boolean fromPdfCache)
            throws DAOException {
        // Delete download jobs/files
        if (fromPdfCache) {
            for (String identifier : identifiers) {
                PdfDownloadJob.removeFilesForRecord(identifier);
            }
        }
        return cacheUtils.deleteFromCache(identifiers, fromContentCache, fromThumbnailCache, fromPdfCache);
    }

    /**
     * setRepresantativeImageAction.
     *
     * @param pi persistent identifier of the record to update
     * @param dataRepository data repository path containing the METS file
     * @param fileIdRoot file ID prefix of the image to mark as representative
     * @return an empty string after setting the representative image in the METS file
     */
    public String setRepresantativeImageAction(String pi, String dataRepository, String fileIdRoot) {
        setRepresantativeImageStatic(pi, dataRepository, fileIdRoot);

        return "";
    }

    /**
     * Opens the METS file for the given identifier and sets the attribute USE='banner' to all file elements that match the given file ID root. Any
     * USE='banner' attributes that do not match the file ID root are removed. Solr schema version "intranda_viewer-20130117" or newer required.
     *
     * @param pi persistent identifier of the record to update
     * @param dataRepository data repository path containing the METS file
     * @param fileIdRoot file ID prefix of the image to mark as representative
     */
    public static void setRepresantativeImageStatic(String pi, String dataRepository, String fileIdRoot) {
        logger.debug("setRepresantativeImageStatic: {}, {}", pi, fileIdRoot);
        if (StringUtils.isEmpty(pi) || StringUtils.isEmpty(fileIdRoot)) {
            logger.debug("pi or fileIdRoot empty, cannot set representative image.");
            return;
        }

        Namespace nsMets = Namespace.getNamespace("mets", "http://www.loc.gov/METS/");
        try {
            String metsFilePath = DataFileTools.getSourceFilePath(pi + ".xml", dataRepository, SolrConstants.SOURCEDOCFORMAT_METS);
            Document doc = XmlTools.readXmlFile(metsFilePath);
            if (doc == null || doc.getRootElement() == null) {
                logger.error("Invalid METS file: {}", metsFilePath);
                return;
            }

            List<Element> eleFileList =
                    XmlTools.evaluateToElements("mets:fileSec/mets:fileGrp/mets:file", doc.getRootElement(), Collections.singletonList(nsMets));
            if (eleFileList != null) {
                for (Element eleFile : eleFileList) {
                    String id = eleFile.getAttributeValue("ID");
                    if (StringUtils.isNotEmpty(id)) {
                        if (!id.startsWith(fileIdRoot)) {
                            // If an mets:file element that belongs to a different image already has the USE='banner' attribute, remove it
                            Attribute attrUse = eleFile.getAttribute("USE");
                            if (attrUse != null) {
                                eleFile.removeAttribute(attrUse);
                                logger.debug("Atribute 'USE' removed from '{}' file ID: {}", pi, eleFile.getAttributeValue("ID"));
                            }
                        } else {
                            Attribute attrUse = eleFile.getAttribute("USE");
                            if (attrUse == null) {
                                // Add the USE='banner' attribute
                                eleFile.setAttribute("USE", "banner");
                                eleFile.removeAttribute(attrUse);
                                logger.debug("Atribute 'USE=\"banner\"' set in '{}' file ID: {}", pi, eleFile.getAttributeValue("ID"));
                            } else {
                                // If the correct image already has a USE attribute, make sure its value is 'banner'
                                attrUse.setValue("banner");
                                logger.debug("Atribute 'USE' already exists in '{}' file ID: {}", pi, eleFile.getAttributeValue("ID"));
                            }
                        }
                    } else {
                        logger.warn("METS document for '{}' contains no file ID in some file group.", pi);
                    }
                }
                // Write altered file into hotfolder

                XmlTools.writeXmlFile(doc, DataManager.getInstance().getConfiguration().getHotfolder() + File.separator + pi + ".xml");

                Messages.info("admin_recordReExported");
            } else {
                logger.warn("METS document for '{}' contains no mets:file elements for file ID root: {}", pi, fileIdRoot);
            }
        } catch (FileNotFoundException e) {
            logger.error(e.getMessage()); // Stack trace intentionally omitted - expected when METS file is missing
        } catch (IOException | JDOMException e) {
            logger.error(e.getMessage(), e);
        }
    }

    /**
     * toggleSuspendUserAction.
     *
     * @param user user whose suspended status to toggle
     * @return an empty string after toggling the user's suspended status
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String toggleSuspendUserAction(User user) throws DAOException {
        if (user == null) {
            throw new IllegalArgumentException("user may not be null");
        }
        user.setSuspended(!user.isSuspended());
        if (DataManager.getInstance().getDao().updateUser(user) != null) {
            Messages.info(user.isSuspended() ? "user_accountSuspended" : "user_accountUnsuspended");
        }

        return "";
    }

    /**
     * triggerMessage.
     *
     * @param message message key to look up and display as info
     */
    public void triggerMessage(String message) {
        logger.debug("Show message: {}", message);
        Messages.info(ViewerResourceBundle.getTranslation(message, null));
    }

    /**
     * isDisplayTranslationsDashboardWidget.
     *
     * @return true if at least one group is not fully translated; false otherwise
     */
    public boolean isDisplayTranslationsDashboardWidget() {
        for (TranslationGroup group : getCachedTranslationGroups()) {
            if (!group.isFullyTranslated()) {
                return true;
            }
        }

        return false;
    }

    /**
     * All available translation groups: the groups configured in config_viewer.xml plus — once at least one database-defined dynamic collection
     * exists — a synthetic group for translating dynamic collection labels. The synthetic group is appended at the end, so the config-index-based
     * group ids stay stable.
     *
     * @return List of all translation groups
     */
    public static List<TranslationGroup> getAllTranslationGroups() {
        List<TranslationGroup> ret = new ArrayList<>(DataManager.getInstance().getConfiguration().getTranslationGroups());
        try {
            if (!DataManager.getInstance().getDao().getAllDynamicCollections().isEmpty()) {
                TranslationGroup group = TranslationGroup.create(ret.size(), TranslationGroupType.DYNAMIC_COLLECTIONS,
                        "admin__dynamic_collections", "admin__dynamic_collections_desc", 1);
                group.getItems().add(TranslationGroupItem.create(TranslationGroupType.DYNAMIC_COLLECTIONS, SolrConstants.DC_DYNAMIC, false));
                ret.add(group);
            }
        } catch (DAOException e) {
            logger.error("Error checking for dynamic collections: {}", e.getMessage());
        }
        return ret;
    }

    /**
     * getDynamicCollectionsTranslationGroupId.
     *
     * @return id of the synthetic dynamic collections translation group; -1 if it is not available
     */
    public int getDynamicCollectionsTranslationGroupId() {
        for (TranslationGroup group : getCachedTranslationGroups()) {
            if (TranslationGroupType.DYNAMIC_COLLECTIONS.equals(group.getType())) {
                return group.getId();
            }
        }

        return -1;
    }

    /**
     * getDynamicCollectionsTranslationGroups.
     *
     * @return List containing the synthetic dynamic collections translation group; empty if no dynamic collections exist
     */
    public List<TranslationGroup> getDynamicCollectionsTranslationGroups() {
        return getCachedTranslationGroups().stream()
                .filter(group -> TranslationGroupType.DYNAMIC_COLLECTIONS.equals(group.getType()))
                .collect(Collectors.toList());
    }

    /**
     * getConfiguredTranslationGroupsCount.
     *
     * @return Number of configured translation grouns
     */
    public long getConfiguredTranslationGroupsCount() {
        return getCachedTranslationGroups()
                .stream()
                .filter(g -> !g.isLoadError())
                .filter(g -> g.getEntryCount() - g.getFullyTranslatedEntryCount() > 0)
                .count();
    }

    /**
     * getConfiguredTranslationGroups.
     *
     * @return All configured <code>TranslationGroup</code>s
     * @should not overwrite existing translation lock
     * @should not set translation lock when none exists
     * @should return same instance on repeated calls
     */
    public List<TranslationGroup> getConfiguredTranslationGroups() {
        return getCachedTranslationGroups();
    }

    /**
     * Session-scoped cached accessor for {@link #getAllTranslationGroups()}. Building the groups is expensive
     * (Solr facet/field-name queries plus a message-bundle scan per key and locale), and the dashboard references
     * the list several times per render, so the result is cached until {@link #resetTranslationGroups()} clears it.
     *
     * @return the cached list of translation groups
     */
    private List<TranslationGroup> getCachedTranslationGroups() {
        synchronized (TRANSLATION_LOCK) {
            if (cachedTranslationGroups == null) {
                cachedTranslationGroups = getAllTranslationGroups();
                logger.trace("built translation groups: {}", cachedTranslationGroups.size());
            }
            return cachedTranslationGroups;
        }
    }

    /**
     * Invalidates the cached translation groups so the next access rebuilds them. Called after translation edits
     * and when entering the translations admin section, so the editor and overview always see current data.
     *
     * @should rebuild groups on next call
     */
    public void resetTranslationGroups() {
        synchronized (TRANSLATION_LOCK) {
            cachedTranslationGroups = null;
        }
    }

    /**
     * getTranslationGroupsForSolrField.
     *
     * @param field Index field that the translation groups should have as a key
     * @return List of TranslationGroups; null if not found
     * @should return correct groups
     */
    public List<TranslationGroup> getTranslationGroupsForSolrField(String field) {
        return getTranslationGroupsForSolrFieldStatic(field);
    }

    /**
     * getTranslationGroupForFieldAndKey.
     *
     * @param field Solr field
     * @param key Message key
     * @return First <code>TranslationGroup</code> that contains the requested field+key; null if none found
     */
    public TranslationGroup getTranslationGroupForFieldAndKey(String field, String key) {
        for (TranslationGroup group : getTranslationGroupsForSolrFieldStatic(field)) {
            for (MessageEntry entry : group.getAllEntries()) {
                if (entry.getKey().equals(key) || entry.getKey().startsWith(key + ".")) {
                    return group;
                }
            }
        }

        return null;
    }

    /**
     * getTranslationGroupsForSolrFieldStatic.
     *
     * @param field Index field that the translation groups should have as a key
     * @return List of TranslationGroups; null if not found
     */
    public static List<TranslationGroup> getTranslationGroupsForSolrFieldStatic(String field) {
        if (StringUtils.isEmpty(field)) {
            return Collections.emptyList();
        }

        synchronized (TRANSLATION_LOCK) {
            List<TranslationGroup> ret = new ArrayList<>();
            for (TranslationGroup group : DataManager.getInstance().getConfiguration().getTranslationGroups()) {
                if (group.getType().equals(TranslationGroupType.SOLR_FIELD_VALUES)) {
                    for (TranslationGroupItem item : group.getItems()) {
                        if (field.equals(item.getKey())) {
                            ret.add(group);
                        }
                    }
                }
            }
            return ret;
        }
    }

    /**
     * Saves <code>currentTranslationGroup</code> if it has a selected entry. Resets group to null afterwards.
     */
    public void saveAndResetCurrentTranslationGroup() {
        if (currentTranslationGroup != null) {
            currentTranslationGroup.saveSelectedEntry();
            currentTranslationGroup = null;
            resetTranslationGroups();
        }
    }

    /**
     * Getter for the field <code>currentTranslationGroup</code>.
     *
     * @return the {@link io.goobi.viewer.model.translations.admin.TranslationGroup} currently being edited, or null if none selected or session is
     *         locked
     */
    public TranslationGroup getCurrentTranslationGroup() {
        synchronized (TRANSLATION_LOCK) {
            if (translationGroupsEditorSession != null && !translationGroupsEditorSession.equals(BeanUtils.getSession().getId())) {
                logger.trace("Translation locked");
                Messages.error("Translation already in use");
                return null;
            }

            return currentTranslationGroup;
        }
    }

    /**
     * Safe reset method that prevents NPE in EL.
     */
    public void resetCurrentTranslationGroupStatusCount() {
        TranslationGroup group = getCurrentTranslationGroup();
        if (group != null) {
            group.resetStatusCount();
        }
    }

    /**
     * Setter for the field <code>currentTranslationGroup</code>.
     *
     * @param currentTranslationGroup the translation group currently being edited
     */
    public void setCurrentTranslationGroup(TranslationGroup currentTranslationGroup) {
        this.currentTranslationGroup = currentTranslationGroup;
    }

    /**
     * isNewMessageEntryModeAllowed.
     *
     * @return true if at least one LOCAL_STRINGS type group is found in config; false otherwise
     */
    public boolean isNewMessageEntryModeAllowed() {
        for (TranslationGroup group : DataManager.getInstance().getConfiguration().getTranslationGroups()) {
            if (group.getType().equals(TranslationGroupType.LOCAL_STRINGS) && !group.getItems().isEmpty()) {
                return true;
            }
        }

        return false;
    }

    /**
     * Triggers a mode for adding new message keys to the first LOCAL_STRINGS type group found.
     */
    public void triggerNewMessageEntryMode() {
        List<TranslationGroup> groups = DataManager.getInstance().getConfiguration().getTranslationGroups();
        for (TranslationGroup group : groups) {
            if (group.getType().equals(TranslationGroupType.LOCAL_STRINGS) && !group.getItems().isEmpty()) {
                setCurrentTranslationGroup(group);
                MessageEntry entry =
                        MessageEntry.create(group.getItems().get(0).getKey().replace(".*", ""), "", ViewerResourceBundle.getAllLocales());
                entry.setNewEntryMode(true);
                //                group.getAllEntries().add(entry);
                group.setSelectedEntry(entry);
                return;
            }
        }
    }

    /**
     * Saves currently selected message entry in the current translation group and returns to the translations overview page.
     *
     * @return Target page
     */
    public String saveSelectedMessageEntryAction() {
        if (currentTranslationGroup == null || currentTranslationGroup.getSelectedEntry() == null) {
            return "";
        }

        currentTranslationGroup.saveSelectedEntry();
        resetTranslationGroups();
        return "pretty:adminTranslations";
    }

    /**
     * Resets selected message entry and returns to the translations overview page.
     *
     * @return Target page
     */
    public String cancelSelectedMessageEntryAction() {
        // Reset selected entry so it doesn't get saved
        if (currentTranslationGroup != null) {
            currentTranslationGroup.resetSelectedEntry();
        }

        return "pretty:adminTranslations";
    }

    /**
     * getCurrentTranslationGroupId.
     *
     * @return Index of currentTranslationGroup in the list of configured groups
     */
    public int getCurrentTranslationGroupId() {
        synchronized (TRANSLATION_LOCK) {
            if (currentTranslationGroup != null) {
                return DataManager.getInstance().getConfiguration().getTranslationGroups().indexOf(currentTranslationGroup);
            }

            return 0;
        }
    }

    /**
     * setCurrentTranslationGroupId.
     *
     * @param id Looks up and loads <code>currentTranslationGroup</code> that matches the given id
     */
    public void setCurrentTranslationGroupId(int id) {
        List<TranslationGroup> groups = getCachedTranslationGroups();
        if (id >= 0 && groups.size() > id) {
            TranslationGroup group = groups.get(id);
            if (!group.equals(currentTranslationGroup)) {
                currentTranslationGroup = groups.get(id);
            }
        } else {
            logger.error("Translation group ID not found: {}", id);
        }
    }

    /**
     * getCurrentTranslationMessageKey.
     *
     * @return Key of the currently selected entry; otherwise "-"
     */
    public String getCurrentTranslationMessageKey() {
        if (currentTranslationGroup != null && currentTranslationGroup.getSelectedEntry() != null) {
            return currentTranslationGroup.getSelectedEntry().getKey();
        }

        return "-";
    }

    /**
     * If <code>currentTranslationGroup</code> is set, looks up the message entry for the given key and pre-selects it.
     *
     * @param key Message key to select
     */
    public void setCurrentTranslationMessageKey(String key) {
        if (currentTranslationGroup != null) {
            currentTranslationGroup.findEntryByMessageKey(key);
        }
    }

    /**
     * isTranslationLocked.
     *
     * @return true if translations are locked by a different user; false otherwise
     */
    public boolean isTranslationLocked() {
        // getSession() returns null outside an HTTP request; treat an unknown session as "not ours" so the lock still applies (java:S2259)
        HttpSession session = BeanUtils.getSession();
        return translationGroupsEditorSession != null && (session == null || !translationGroupsEditorSession.equals(session.getId()));
    }

    /**
     * lockTranslation.
     */
    public synchronized void lockTranslation() {
        if (translationGroupsEditorSession != null) {
            return; // already locked
        }
        // Phase 1: Check all messages files for vim locks
        for (Locale locale : ViewerResourceBundle.getAllLocales()) {
            Path path = ViewerResourceBundle.getLocalTranslationFile(locale.getLanguage()).toPath();
            if (Files.exists(path) && VimSwapFile.check(path) == VimSwapFile.Status.LOCKED_BY_VIM) {
                logger.warn("Translation file locked by vim: {}", path);
                Messages.error("admin__translations__file_locked_by_vim");
                return;
            }
        }
        // Phase 2: Set lock and create swap files
        setTranslationGroupsEditorSession(BeanUtils.getSession().getId());
        for (Locale locale : ViewerResourceBundle.getAllLocales()) {
            Path path = ViewerResourceBundle.getLocalTranslationFile(locale.getLanguage()).toPath();
            if (Files.exists(path)) {
                try {
                    VimSwapFile.create(path, null);
                } catch (IOException e) {
                    logger.warn("Could not create swap file for {}: {}", path, e.getMessage());
                }
            }
        }
    }

    /**
     * Releases the translation editor lock if the given session ID matches the current editor.
     * Also deletes vim-compatible swap files for all local messages files.
     *
     * @param sessionId the HTTP session ID requesting the unlock
     */
    public static synchronized void unlockTranslation(String sessionId) {
        if (sessionId == null || !sessionId.equals(translationGroupsEditorSession)) {
            return;
        }
        translationGroupsEditorSession = null;
        logger.trace("Translation lock released for session '{}'", sessionId);
        for (Locale locale : ViewerResourceBundle.getAllLocales()) {
            Path path = ViewerResourceBundle.getLocalTranslationFile(locale.getLanguage()).toPath();
            VimSwapFile.delete(path);
        }
    }

    /**
     * Getter for the field <code>translationGroupsEditorSession</code>.
     *
     * @return the session identifier that holds the translation groups editor lock, or null if not locked
     */
    public static String getTranslationGroupsEditorSession() {
        return translationGroupsEditorSession;
    }

    /**
     * Setter for the field <code>translationGroupsEditorSession</code>.
     *
     * @param translationGroupsEditorSession session identifier used to coordinate the translation groups editor
     */
    public static void setTranslationGroupsEditorSession(String translationGroupsEditorSession) {
        logger.trace("setTranslationGroupsEditorSession: {}", translationGroupsEditorSession);
        AdminBean.translationGroupsEditorSession = translationGroupsEditorSession;
    }

    /**
     * updateHotfolderFileCount.
     */
    public void updateHotfolderFileCount() {
        this.socketBean.send("{'action':'update', 'subject':'hotfolderFileCount'}");
    }

    /**
     * Getter for the field <code>hotfolderFileCount</code>.
     *
     * @return Number of queued records in hotfolder
     */
    public int getHotfolderFileCount() {
        return DataManager.getInstance().getHotfolderFileCount();
    }

    /**
     * isHasAccessPermissingForTranslationFiles.
     *
     * @return {@link io.goobi.viewer.model.translations.admin.TranslationGroup#isHasFileAccess()}
     */
    public boolean isHasAccessPermissingForTranslationFiles() {
        return TranslationGroup.isHasFileAccess();
    }

    /**
     * Setter for the field <code>uploadedAvatarFile</code>.
     *
     * @param uploadedAvatarFile the uploaded file part containing the new avatar image
     */
    public void setUploadedAvatarFile(Part uploadedAvatarFile) {
        this.uploadedAvatarFile = uploadedAvatarFile;
    }

    /**
     * Getter for the field <code>uploadedAvatarFile</code>.
     *
     * @return the uploaded file part containing the new avatar image, or null if none uploaded
     */
    public Part getUploadedAvatarFile() {
        return uploadedAvatarFile;
    }

    public MaintenanceMode getMaintenanceMode() {
        if (this.maintenanceMode == null) {
            try {
                this.maintenanceMode = DataManager.getInstance().getDao().getMaintenanceMode();
            } catch (DAOException e) {
                logger.error(e.getMessage(), e);
            }
        }
        return maintenanceMode;
    }

    public void setMaintenanceMode(MaintenanceMode maintenanceMode) {
        this.maintenanceMode = maintenanceMode;
    }
}