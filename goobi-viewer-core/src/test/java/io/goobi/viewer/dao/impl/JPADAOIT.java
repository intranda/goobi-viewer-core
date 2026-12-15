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
package io.goobi.viewer.dao.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.mq.MessageStatus;
import io.goobi.viewer.controller.mq.ViewerMessage;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.AccessDeniedException;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.administration.MaintenanceMode;
import io.goobi.viewer.model.administration.legal.TermsOfUse;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.comments.CommentGroup;
import io.goobi.viewer.model.bookmark.Bookmark;
import io.goobi.viewer.model.bookmark.BookmarkList;
import io.goobi.viewer.model.cms.CMSCategory;
import io.goobi.viewer.model.cms.CMSNavigationItem;
import io.goobi.viewer.model.cms.CMSSlider;
import io.goobi.viewer.model.cms.CMSSlider.SourceType;
import io.goobi.viewer.model.cms.CMSStaticPage;
import io.goobi.viewer.model.cms.media.CMSMediaItem;
import io.goobi.viewer.model.cms.media.CMSMediaItemMetadata;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.cms.recordnotes.CMSMultiRecordNote;
import io.goobi.viewer.model.cms.recordnotes.CMSRecordNote;
import io.goobi.viewer.model.cms.recordnotes.CMSSingleRecordNote;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign.CampaignVisibility;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign.StatisticMode;
import io.goobi.viewer.model.crowdsourcing.campaigns.CampaignLogMessage;
import io.goobi.viewer.model.crowdsourcing.campaigns.CampaignRecordStatistic;
import io.goobi.viewer.model.crowdsourcing.campaigns.CrowdsourcingStatus;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.crowdsourcing.questions.QuestionType;
import io.goobi.viewer.model.crowdsourcing.questions.TargetSelector;
import io.goobi.viewer.model.job.JobStatus;
import io.goobi.viewer.model.job.TaskType;
import io.goobi.viewer.model.job.quartz.RecurringTaskTrigger;
import io.goobi.viewer.model.job.upload.UploadJob;
import io.goobi.viewer.model.log.LogMessage;
import io.goobi.viewer.model.maps.GeoMap;
import io.goobi.viewer.model.search.Search;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.search.SearchResultGroup;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.License;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.model.security.LicenseTypeCache;
import io.goobi.viewer.model.security.Role;
import io.goobi.viewer.model.security.ServerSecret;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplication.AccessStatus;
import io.goobi.viewer.model.security.tickets.AccessTicket;
import io.goobi.viewer.model.security.tickets.AccessTicket.AccessTicketType;
import io.goobi.viewer.model.security.user.IpRange;
import io.goobi.viewer.model.security.user.IpRangeCache;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;
import io.goobi.viewer.model.security.user.UserRole;
import io.goobi.viewer.model.security.user.icon.UserAvatarOption;

/**
 * JPADAO test suite using the test database.
 */
class JPADAOIT extends AbstractDatabaseEnabledTest {

    String pi = "PI_TEST";
    String title = "TITLE_TEST";
    String germanNote = "Bemerkung";
    String englishNote = "Note";
    String changed = "CHANGED";

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        // File webContent = new File("WebContent/").getAbsoluteFile();
        // String webContentPath = webContent.toURI().toString();
    }

    // Users

    /**
     * @verifies return all stored users
     */
    @Test
    void getAllUsers_shouldReturnAllStoredUsers() throws DAOException {
        List<User> users = DataManager.getInstance().getDao().getAllUsers(false);
        assertEquals(3, users.size());
    }

    /**
     * @verifies return user with open id accounts and last login
     */
    @Test
    void getUser_shouldReturnUserWithOpenIdAccountsAndLastLogin() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        assertEquals(2, user.getOpenIdAccounts().size());
        assertEquals(LocalDateTime.of(2012, 3, 3, 11, 22, 33), user.getLastLogin());
    }

    /**
     * @verifies return user for case insensitive email
     */
    @Test
    void getUserByEmail_shouldReturnUserForCaseInsensitiveEmail() throws DAOException {
        User user = DataManager.getInstance().getDao().getUserByEmail("1@UsErS.oRg");
        assertNotNull(user);
    }

    /**
     * @verifies return user for given claimed identifier
     */
    @Test
    void getUserByOpenId_shouldReturnUserForGivenClaimedIdentifier() throws DAOException {
        User user = DataManager.getInstance().getDao().getUserByOpenId("user_1_claimed_identifier_2");
        assertNotNull(user);
    }

    /**
     * @verifies return user for given nickname
     * @see JPADAO#getUserByNickname(String)
     */
    @Test
    void getUserByNickname_shouldReturnUserForGivenNickname() throws DAOException {
        User user = DataManager.getInstance().getDao().getUserByNickname("admin");
        assertNotNull(user);
    }

    /**
     * @verifies persist all user fields and make user retrievable
     */
    @Test
    void addUser_shouldPersistAllUserFieldsAndMakeUserRetrievable() throws DAOException {
        User user = new User();
        user.setEmail("a@b.com");
        user.setPasswordHash("EEEEEE");
        user.setPasswordHash("FFFFFF");
        user.setFirstName("first");
        user.setLastName("last");
        user.setNickName("banned_admin");
        user.setComments("no");
        user.setAvatarType(UserAvatarOption.GRAVATAR);
        LocalDateTime now = DateTools.now();
        user.setLastLogin(now);
        user.setActive(false);
        user.setSuperuser(true);

        DataManager.getInstance().getDao().addUser(user);

        User user2 = DataManager.getInstance().getDao().getUser(user.getId());
        assertNotNull(user2);
        assertEquals(user.getPasswordHash(), user2.getPasswordHash());
        assertEquals(user.getActivationKey(), user2.getActivationKey());
        assertEquals(user.getFirstName(), user2.getFirstName());
        assertEquals(user.getLastName(), user2.getLastName());
        assertEquals(user.getNickName(), user2.getNickName());
        assertEquals(user.getComments(), user2.getComments());
        assertEquals(user.getAvatarType(), user2.getAvatarType());
        assertEquals(user.getLastLogin(), now);
        assertEquals(user.isActive(), user2.isActive());
        assertEquals(user.isSuspended(), user2.isSuspended());
        assertEquals(user.isSuperuser(), user2.isSuperuser());
    }

    /**
     * @verifies persist changed fields without altering total count
     */
    @Test
    void updateUser_shouldPersistChangedFieldsWithoutAlteringTotalCount() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllUsers(false).size());
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        user.setEmail("b@b.com");
        user.setPasswordHash("EFEFEF");
        user.setFirstName("first");
        user.setLastName("last");
        user.setNickName("unbanned_admin");
        user.setComments("no");
        user.setAvatarType(UserAvatarOption.GRAVATAR);
        user.setLastLogin(DateTools.now());
        user.setActive(false);
        user.setSuspended(true);
        user.setSuperuser(false);
        user.setAgreedToTermsOfUse(true);
        DataManager.getInstance().getDao().updateUser(user);

        assertEquals(3, DataManager.getInstance().getDao().getAllUsers(false).size());

        User user2 = DataManager.getInstance().getDao().getUser(user.getId());
        assertNotNull(user2);
        assertEquals(user.getId(), user2.getId());
        assertEquals(user.getEmail(), user2.getEmail());
        assertEquals(user.getFirstName(), user2.getFirstName());
        assertEquals(user.getLastName(), user2.getLastName());
        assertEquals(user.getNickName(), user2.getNickName());
        assertEquals(user.getComments(), user2.getComments());
        assertEquals(user.getAvatarType(), user2.getAvatarType());
        // Compare date strings instead of LocalDateTime due to differences in millisecond precision between JVMs
        assertEquals(DateTools.FORMATTERISO8601DATETIME.format(user.getLastLogin()),
                DateTools.FORMATTERISO8601DATETIME.format(user2.getLastLogin()));
        assertEquals(user.isActive(), user2.isActive());
        assertEquals(user.isSuspended(), user2.isSuspended());
        assertEquals(user.isSuperuser(), user2.isSuperuser());
        assertEquals(user.isAgreedToTermsOfUse(), user2.isAgreedToTermsOfUse());
    }

    /**
     * @verifies remove user from database
     */
    @Test
    void deleteUser_shouldRemoveUserFromDatabase() throws DAOException {
        User user = new User();
        user.setEmail("deleteme@b.com");
        user.setPasswordHash("DDDDDD");
        user.setFirstName("first");
        user.setLastName("last");
        user.setNickName("banned_admin");
        user.setComments("no");
        user.setActive(false);
        user.setSuperuser(true);

        DataManager.getInstance().getDao().addUser(user);

        assertNotNull(DataManager.getInstance().getDao().getUser(user.getId()));
        assertTrue(DataManager.getInstance().getDao().deleteUser(user));
        assertNull(DataManager.getInstance().getDao().getUserByEmail("deleteme@b.com"));
    }

    /**
     * @verifies not duplicate licenses and deleting license should not delete user
     */
    @Test
    void updateUser_shouldNotDuplicateLicensesAndDeletingLicenseShouldNotDeleteUser() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(2);
        assertNotNull(user);
        assertEquals(1, user.getLicenses().size());
        assertEquals(1, user.getLicenses().get(0).getPrivileges().size());
        for (String priv : user.getLicenses().get(0).getPrivileges()) {
            assertEquals(IPrivilegeHolder.PRIV_LIST, priv);
        }

        // Saving the licensee should not create any extra licenses
        {
            assertNotNull(DataManager.getInstance().getDao().updateUser(user));
            User user2 = DataManager.getInstance().getDao().getUser(user.getId());
            assertNotNull(user2);
            assertEquals(1, user2.getLicenses().size());
        }

        // Deleting a license should not delete the user
        License license = DataManager.getInstance().getDao().getLicense(1L);
        assertNotNull(license);
        assertNotNull(license.getLicensees().get(0).getUser());
        assertEquals(2L, license.getLicensees().get(0).getUser().getId());
        assertTrue(DataManager.getInstance().getDao().deleteLicense(license));
        assertNull(DataManager.getInstance().getDao().getLicense(1L));
        assertNotNull(DataManager.getInstance().getDao().getUser(2L));

    }

    // User groups

    /**
     * @verifies return all stored user groups
     */
    @Test
    void getAllUserGroups_shouldReturnAllStoredUserGroups() throws DAOException {
        List<UserGroup> userGroups = DataManager.getInstance().getDao().getAllUserGroups();
        assertEquals(3, userGroups.size());
    }

    /**
     * @verifies return all groups for given owner
     */
    @Test
    void getUserGroups_shouldReturnAllGroupsForGivenOwner() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        assertEquals(3, DataManager.getInstance().getDao().getUserGroups(user).size());
    }

    /**
     * @verifies return group with owner and all fields
     */
    @Test
    void getUserGroup_shouldReturnGroupWithOwnerAndAllFields() throws DAOException {
        UserGroup ug = DataManager.getInstance().getDao().getUserGroup(1);
        assertNotNull(ug);
        assertNotNull(ug.getOwner());
        assertEquals(Long.valueOf(1), ug.getOwner().getId());
        assertEquals("user group 1 name", ug.getName());
        assertEquals("user group 1 desc", ug.getDescription());
        assertTrue(ug.isActive());
    }

    /**
     * @verifies return group by name
     */
    @Test
    void getUserGroup_shouldReturnGroupByName() throws DAOException {
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup("user group 1 name");
        assertNotNull(userGroup);
        assertNotNull(userGroup.getOwner());
        assertEquals(Long.valueOf(1), userGroup.getOwner().getId());
        assertEquals("user group 1 name", userGroup.getName());
        assertEquals("user group 1 desc", userGroup.getDescription());
        assertTrue(userGroup.isActive());
    }

    /**
     * @verifies persist all fields and make group retrievable
     */
    @Test
    void addUserGroup_shouldPersistAllFieldsAndMakeGroupRetrievable() throws DAOException {
        User owner = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(owner);

        UserGroup userGroup = new UserGroup();
        userGroup.setOwner(owner);
        userGroup.setName("added user group name");
        userGroup.setDescription("added user group desc");
        userGroup.setActive(false);

        assertNotNull(DataManager.getInstance().getDao().addUserGroup(userGroup));
        assertNotNull(userGroup.getId());

        UserGroup userGroup2 = DataManager.getInstance().getDao().getUserGroup(userGroup.getId());
        assertNotNull(userGroup2);
        assertNotNull(userGroup2.getOwner());
        assertEquals(userGroup.getOwner().getId(), userGroup2.getOwner().getId());
        assertEquals(userGroup.getName(), userGroup2.getName());
        assertEquals(userGroup.getDescription(), userGroup2.getDescription());
        assertEquals(userGroup.isActive(), userGroup2.isActive());
    }

    /**
     * @verifies persist changed name without altering total count
     * @see JPADAO#updateUserGroup(UserGroup)
     */
    @Test
    void updateUserGroup_shouldPersistChangedNameWithoutAlteringTotalCount() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllUserGroups().size());
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(1);
        assertNotNull(userGroup);
        assertEquals("user group 1 name", userGroup.getName());

        userGroup.setName("user group 1 new name");
        assertNotNull(DataManager.getInstance().getDao().updateUserGroup(userGroup));
        assertEquals(3, DataManager.getInstance().getDao().getAllUserGroups().size());

        UserGroup userGroup2 = DataManager.getInstance().getDao().getUserGroup(userGroup.getId());
        assertNotNull(userGroup2);
        assertEquals(userGroup.getId(), userGroup2.getId());
        assertEquals("user group 1 new name", userGroup2.getName());

    }

    /**
     * @verifies not delete group that has members
     */
    @Test
    void deleteUserGroup_shouldNotDeleteGroupThatHasMembers() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllUserGroups().size());
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(1);
        assertNotNull(userGroup);
        assertFalse(DataManager.getInstance().getDao().deleteUserGroup(userGroup));
        assertNotNull(DataManager.getInstance().getDao().getUserGroup(2));
        assertEquals(3, DataManager.getInstance().getDao().getAllUserGroups().size());
    }

    /**
     * @verifies delete group that has no members
     */
    @Test
    void deleteUserGroup_shouldDeleteGroupThatHasNoMembers() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllUserGroups().size());
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(2);
        assertNotNull(userGroup);
        assertTrue(DataManager.getInstance().getDao().deleteUserGroup(userGroup));
        assertNull(DataManager.getInstance().getDao().getUserGroup(2));
        assertEquals(2, DataManager.getInstance().getDao().getAllUserGroups().size());
    }

    // UserRoles (group memberships)

    /**
     * @verifies return all stored user roles
     */
    @Test
    void getAllUserRoles_shouldReturnAllStoredUserRoles() throws DAOException {
        List<UserRole> userRoles = DataManager.getInstance().getDao().getAllUserRoles();
        assertEquals(3, userRoles.size());
    }

    /**
     * @see JPADAO#getUserRoleCount(UserGroup,User,Role)
     * @verifies return correct count
     */
    @Test
    void getUserRoleCount_shouldReturnCorrectCount() throws Exception {
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(1);
        assertNotNull(userGroup);
        assertEquals(1, DataManager.getInstance().getDao().getUserRoleCount(userGroup, null, null));

        User user = DataManager.getInstance().getDao().getUser(2);
        assertNotNull(user);
        assertEquals(1, DataManager.getInstance().getDao().getUserRoleCount(userGroup, user, null));

        Role role = DataManager.getInstance().getDao().getRole(1);
        assertNotNull(role);
        assertEquals(1, DataManager.getInstance().getDao().getUserRoleCount(userGroup, user, role));
    }

    /**
     * @verifies return memberships filtered by user group
     */
    @Test
    void getUserRoles_shouldReturnMembershipsFilteredByUserGroup() throws DAOException {
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(1);
        assertNotNull(userGroup);
        List<UserRole> memberships = DataManager.getInstance().getDao().getUserRoles(userGroup, null, null);
        assertNotNull(memberships);
        assertEquals(1, memberships.size());
    }

    /**
     * @verifies return memberships filtered by user
     */
    @Test
    void getUserRoles_shouldReturnMembershipsFilteredByUser() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(2);
        assertNotNull(user);
        List<UserRole> memberships = DataManager.getInstance().getDao().getUserRoles(null, user, null);
        assertNotNull(memberships);
        assertEquals(1, memberships.size());
    }

    /**
     * @verifies return memberships filtered by role
     */
    @Test
    void getUserRoles_shouldReturnMembershipsFilteredByRole() throws DAOException {
        Role role = DataManager.getInstance().getDao().getRole(1);
        assertNotNull(role);
        List<UserRole> memberships = DataManager.getInstance().getDao().getUserRoles(null, null, role);
        assertNotNull(memberships);
        assertEquals(3, memberships.size());
    }

    /**
     * @verifies not duplicate licenses and deleting license should not delete group
     * @see JPADAO#updateUserGroup(UserGroup)
     */
    @Test
    void updateUserGroup_shouldNotDuplicateLicensesAndDeletingLicenseShouldNotDeleteGroup() throws DAOException {
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(1);
        assertNotNull(userGroup);
        assertEquals(2, userGroup.getLicenses().size());
        assertEquals(1, userGroup.getLicenses().get(0).getPrivileges().size());
        for (String priv : userGroup.getLicenses().get(0).getPrivileges()) {
            assertEquals("license 2 priv 1", priv);
        }

        // Saving the licensee should not create any extra licenses
        {
            assertNotNull(DataManager.getInstance().getDao().updateUserGroup(userGroup));
            UserGroup userGroup2 = DataManager.getInstance().getDao().getUserGroup(userGroup.getId());
            assertNotNull(userGroup2);
            assertEquals(2, userGroup2.getLicenses().size());
        }

        // Deleting a license should not delete the user group
        License license = DataManager.getInstance().getDao().getLicense(2L);
        assertNotNull(license);
        assertNotNull(license.getLicensees().get(0).getUserGroup());
        assertEquals(1L, license.getLicensees().get(0).getUserGroup().getId());
        assertTrue(DataManager.getInstance().getDao().deleteLicense(license));
        assertNull(DataManager.getInstance().getDao().getLicense(2L));
        assertNotNull(DataManager.getInstance().getDao().getUserGroup(1L));
    }

    /**
     * @verifies persist new membership and make it retrievable
     */
    @Test
    void addUserRole_shouldPersistNewMembershipAndMakeItRetrievable() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(2);
        assertNotNull(user);
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(2);
        assertNotNull(userGroup);
        Role role = DataManager.getInstance().getDao().getRole(2);
        assertNotNull(role);

        assertEquals(3, DataManager.getInstance().getDao().getAllUserRoles().size());
        assertEquals(0, DataManager.getInstance().getDao().getUserRoles(userGroup, user, role).size());
        assertEquals(0, DataManager.getInstance().getDao().getUserRoles(userGroup, user, null).size());
        assertEquals(0, DataManager.getInstance().getDao().getUserRoles(userGroup, null, null).size());

        UserRole userRole = new UserRole(userGroup, user, role);
        assertNotNull(DataManager.getInstance().getDao().addUserRole(userRole));
        assertNotNull(userRole.getId());

        assertEquals(4, DataManager.getInstance().getDao().getAllUserRoles().size());
        assertEquals(1, DataManager.getInstance().getDao().getUserRoles(userGroup, user, role).size());
        assertEquals(1, DataManager.getInstance().getDao().getUserRoles(userGroup, user, null).size());
        assertEquals(1, DataManager.getInstance().getDao().getUserRoles(userGroup, null, null).size());

        UserRole userRole2 = DataManager.getInstance().getDao().getUserRoles(userGroup, user, role).get(0);
        assertNotNull(userRole2);
        assertEquals(userRole.getUserGroup(), userRole2.getUserGroup());
        assertEquals(userRole.getUser(), userRole2.getUser());
        assertEquals(userRole.getRole(), userRole2.getRole());
    }

    /**
     * @verifies persist changed role without altering total count
     */
    @Test
    void updateUserRole_shouldPersistChangedRoleWithoutAlteringTotalCount() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllUserRoles().size());
        UserRole userRole = DataManager.getInstance().getDao().getAllUserRoles().get(0);
        assertNotNull(userRole);

        Role role1 = DataManager.getInstance().getDao().getRole(1);
        assertNotNull(role1);
        Role role2 = DataManager.getInstance().getDao().getRole(2);
        assertNotNull(role2);
        assertEquals(role1, userRole.getRole());
        userRole.setRole(role2);
        assertNotNull(DataManager.getInstance().getDao().updateUserRole(userRole));
        assertEquals(3, DataManager.getInstance().getDao().getAllUserRoles().size());

        UserRole userRole2 = DataManager.getInstance().getDao().getAllUserRoles().get(0);
        assertNotNull(userRole2);
        assertEquals(userRole.getRole(), userRole2.getRole());
    }

    /**
     * @verifies remove user role and decrease total count
     */
    @Test
    void deleteUserRole_shouldRemoveUserRoleAndDecreaseTotalCount() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllUserRoles().size());
        UserRole userRole = DataManager.getInstance().getDao().getAllUserRoles().get(0);
        assertTrue(DataManager.getInstance().getDao().deleteUserRole(userRole));
        assertEquals(2, DataManager.getInstance().getDao().getAllUserRoles().size());
    }

    // IP ranges

    /**
     * @verifies return all stored ip ranges
     */
    @Test
    void getAllIpRanges_shouldReturnAllStoredIpRanges() throws DAOException {
        List<IpRange> ipRanges = DataManager.getInstance().getDao().getAllIpRanges();
        assertEquals(2, ipRanges.size());
    }

    /**
     * @see JPADAO#getAllIpRangesHydrated()
     * @verifies return all IP ranges with licenses initialised
     */
    @Test
    void getAllIpRangesHydrated_shouldReturnAllIpRangesWithLicensesInitialised() throws Exception {
        List<IpRange> ipRanges = DataManager.getInstance().getDao().getAllIpRangesHydrated();
        assertNotNull(ipRanges);
        assertEquals(2, ipRanges.size());
        // Must not throw LazyInitializationException after the DAO closed its EntityManager.
        for (IpRange range : ipRanges) {
            range.getLicenses().size();
        }
    }

    /**
     * @verifies return ip range with all fields by id
     */
    @Test
    void getIpRange_shouldReturnIpRangeWithAllFieldsById() throws DAOException {
        IpRange ipRange = DataManager.getInstance().getDao().getIpRange(1);
        assertNotNull(ipRange);
        assertEquals(Long.valueOf(1), ipRange.getId());
        assertEquals("localhost", ipRange.getName());
        assertEquals("1.2.3.4/24", ipRange.getSubnetMask());
        assertEquals("ip range 1 desc", ipRange.getDescription());
    }

    /**
     * @verifies return ip range with all fields by name
     */
    @Test
    void getIpRange_shouldReturnIpRangeWithAllFieldsByName() throws DAOException {
        IpRange ipRange = DataManager.getInstance().getDao().getIpRange("localhost");
        assertNotNull(ipRange);
        assertEquals(Long.valueOf(1), ipRange.getId());
        assertEquals("localhost", ipRange.getName());
        assertEquals("1.2.3.4/24", ipRange.getSubnetMask());
        assertEquals("ip range 1 desc", ipRange.getDescription());
    }

    /**
     * @verifies persist all fields and increase total count
     */
    @Test
    void addIpRange_shouldPersistAllFieldsAndIncreaseTotalCount() throws DAOException {
        assertEquals(2, DataManager.getInstance().getDao().getAllIpRanges().size());
        IpRange ipRange = new IpRange();
        ipRange.setName("ip range to add name");
        ipRange.setDescription("ip range to add desc");
        ipRange.setSubnetMask("0.0.0.0./0");
        assertNotNull(DataManager.getInstance().getDao().addIpRange(ipRange));
        assertNotNull(ipRange.getId());
        assertEquals(3, DataManager.getInstance().getDao().getAllIpRanges().size());

        IpRange ipRange2 = DataManager.getInstance().getDao().getIpRange(ipRange.getId());
        assertNotNull(ipRange2);
        assertEquals(ipRange.getName(), ipRange2.getName());
        assertEquals(ipRange.getDescription(), ipRange2.getDescription());
        assertEquals(ipRange.getSubnetMask(), ipRange2.getSubnetMask());
    }

    /**
     * @verifies persist changed fields without altering total count
     */
    @Test
    void updateIpRange_shouldPersistChangedFieldsWithoutAlteringTotalCount() throws DAOException {
        assertEquals(2, DataManager.getInstance().getDao().getAllIpRanges().size());
        IpRange ipRange = DataManager.getInstance().getDao().getIpRange(1);
        assertNotNull(ipRange);

        ipRange.setName("ip range 1 new name");
        ipRange.setDescription("ip range 1 new desc");
        ipRange.setSubnetMask("0.0.0.0./0");

        assertNotNull(DataManager.getInstance().getDao().updateIpRange(ipRange));
        assertEquals(2, DataManager.getInstance().getDao().getAllIpRanges().size());

        IpRange ipRange2 = DataManager.getInstance().getDao().getIpRange(ipRange.getId());
        assertNotNull(ipRange2);
        assertEquals(ipRange.getId(), ipRange2.getId());
        assertEquals(ipRange.getName(), ipRange.getName());
        assertEquals(ipRange.getDescription(), ipRange2.getDescription());
        assertEquals(ipRange.getSubnetMask(), ipRange2.getSubnetMask());
    }

    /**
     * @verifies remove ip range and decrease total count
     */
    @Test
    void deleteIpRange_shouldRemoveIpRangeAndDecreaseTotalCount() throws DAOException {
        assertEquals(2, DataManager.getInstance().getDao().getAllIpRanges().size());
        IpRange ipRange = DataManager.getInstance().getDao().getIpRange(2);
        assertNotNull(ipRange);
        assertTrue(DataManager.getInstance().getDao().deleteIpRange(ipRange)); // TODO make sure licenses containing this are deleted/altered first
        assertNull(DataManager.getInstance().getDao().getIpRange(2));
        assertEquals(1, DataManager.getInstance().getDao().getAllIpRanges().size());
    }

    /**
     * @verifies not duplicate licenses and deleting license should not delete ip range
     */
    @Test
    void updateIpRange_shouldNotDuplicateLicensesAndDeletingLicenseShouldNotDeleteIpRange() throws DAOException {
        IpRange ipRange = DataManager.getInstance().getDao().getIpRange(1);
        assertNotNull(ipRange);
        assertEquals(1, ipRange.getLicenses().size());
        assertEquals(1, ipRange.getLicenses().get(0).getPrivileges().size());
        for (String priv : ipRange.getLicenses().get(0).getPrivileges()) {
            assertEquals(IPrivilegeHolder.PRIV_LIST, priv);
        }

        // Saving the licensee should not create any extra licenses
        assertNotNull(DataManager.getInstance().getDao().updateIpRange(ipRange));
        IpRange ipRange2 = DataManager.getInstance().getDao().getIpRange(ipRange.getId());
        assertNotNull(ipRange2);
        assertEquals(1, ipRange2.getLicenses().size());

        // Deleting a license should not delete the user
        License license = DataManager.getInstance().getDao().getLicense(3L);
        assertNotNull(license);
        assertNotNull(license.getLicensees().get(0).getIpRange());
        assertEquals(1L, license.getLicensees().get(0).getIpRange().getId());
        assertTrue(DataManager.getInstance().getDao().deleteLicense(license));
        assertNull(DataManager.getInstance().getDao().getLicense(3L));
        assertNotNull(DataManager.getInstance().getDao().getIpRange(1L));
    }

    // CommentGroups

    /**
     * @see JPADAO#getAllCommentGroups()
     * @verifies return all rows
     */
    @Test
    void getAllCommentGroups_shouldReturnAllRows() throws Exception {
        assertEquals(2, DataManager.getInstance().getDao().getAllCommentGroups().size());
    }

    /**
     * @see JPADAO#getCommentGroupUnfiltered()
     * @verifies return correct row
     */
    @Test
    void getCommentGroupUnfiltered_shouldReturnCorrectRow() throws Exception {
        CommentGroup commentGroup = DataManager.getInstance().getDao().getCommentGroupUnfiltered();
        assertNotNull(commentGroup);
        assertEquals(Long.valueOf(1), commentGroup.getId());
    }

    // Comments

    /**
     * @verifies return all stored comments
     */
    @Test
    void getAllComments_shouldReturnAllStoredComments() throws DAOException {
        List<Comment> comments = DataManager.getInstance().getDao().getAllComments();
        assertEquals(4, comments.size());
    }

    /**
     * @see JPADAO#getCommentCount(Map,User,Set)
     * @verifies return correct count
     */
    @Test
    void getCommentCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(4L, DataManager.getInstance().getDao().getCommentCount(null, null, null));
    }

    /**
     * @see JPADAO#getCommentCount(Map,User,Set)
     * @verifies return count matching filter when filtering by targetPageOrder
     */
    @Test
    void getCommentCount_shouldReturnCountMatchingFilterWhenFilteringByTargetPageOrder() throws Exception {
        Map<String, String> filters = new HashMap<>();
        filters.put("targetPageOrder", "1");
        assertEquals(3L, DataManager.getInstance().getDao().getCommentCount(filters, null, null));
    }

    /**
     * @see JPADAO#getCommentCount(Map,User,Set)
     * @verifies return different counts when filtering by different owner users
     */
    @Test
    void getCommentCount_shouldReturnDifferentCountsWhenFilteringByDifferentOwnerUsers() throws Exception {
        {
            User owner = DataManager.getInstance().getDao().getUser(1l);
            assertEquals(3L, DataManager.getInstance().getDao().getCommentCount(null, owner, null));
        }
        {
            User owner = DataManager.getInstance().getDao().getUser(2l);
            assertEquals(1L, DataManager.getInstance().getDao().getCommentCount(null, owner, null));
        }
    }

    /**
     * @see JPADAO#getCommentCount(Map,User,Set)
     * @verifies return count restricted to given target PI set
     */
    @Test
    void getCommentCount_shouldReturnCountRestrictedToGivenTargetPISet() throws Exception {
        // TODO update test dataset to include comments with different target_pi
        assertEquals(4L, DataManager.getInstance().getDao().getCommentCount(null, null, Collections.singleton("PI_1")));
    }

    /**
     * @verifies return comment with all fields by id
     */
    @Test
    void getComment_shouldReturnCommentWithAllFieldsById() throws DAOException {
        Comment comment = DataManager.getInstance().getDao().getComment(1);
        assertNotNull(comment);
        assertEquals(Long.valueOf(1), comment.getId());
        assertEquals("PI_1", comment.getTargetPI());
        assertEquals(Integer.valueOf(1), comment.getTargetPageOrder());
        assertNotNull(comment.getCreator());
        assertEquals(Long.valueOf(1), comment.getCreator().getId());
        assertEquals("comment 1 text", comment.getText());
        assertNotNull(comment.getDateCreated());
        assertNull(comment.getDateModified());
        //        assertNull(comment.getParent());
        //        assertEquals(1, comment.getChildren().size());

        //        Comment comment2 = DataManager.getInstance().getDao().getComment(2);
        //        assertEquals(comment, comment2.getParent());
        //        assertEquals(1, comment2.getChildren().size());
    }

    /**
     * @verifies return comments for given pi and page
     */
    @Test
    void getCommentsForPage_shouldReturnCommentsForGivenPiAndPage() throws DAOException {
        List<Comment> comments = DataManager.getInstance().getDao().getCommentsForPage("PI_1", 1);
        assertEquals(3, comments.size());
    }

    /**
     * @verifies persist all fields and increase total count
     */
    @Test
    void addComment_shouldPersistAllFieldsAndIncreaseTotalCount() throws DAOException {
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());
        Comment comment = new Comment();
        comment.setTargetPI("PI_2");
        comment.setTargetPageOrder(1);
        comment.setText("new comment text");
        comment.setCreator(DataManager.getInstance().getDao().getUser(1));
        assertNotNull(DataManager.getInstance().getDao().addComment(comment));
        assertNotNull(comment.getId());
        assertEquals(5, DataManager.getInstance().getDao().getAllComments().size());

        Comment comment2 = DataManager.getInstance().getDao().getComment(comment.getId());
        assertNotNull(comment2);
        assertEquals(comment.getTargetPI(), comment2.getTargetPI());
        assertEquals(comment.getTargetPageOrder(), comment2.getTargetPageOrder());
        assertEquals(comment.getText(), comment2.getText());
        assertEquals(comment.getCreator(), comment2.getCreator());
        assertNotNull(comment2.getDateCreated());
        assertNull(comment2.getDateModified());
    }

    /**
     * @verifies persist changed text and modified date without altering total count
     */
    @Test
    void updateComment_shouldPersistChangedTextAndModifiedDateWithoutAlteringTotalCount() throws DAOException {
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());
        Comment comment = DataManager.getInstance().getDao().getComment(1);
        assertNotNull(comment);

        comment.setText("new comment 1 text");
        LocalDateTime now = DateTools.now();
        comment.setDateModified(now);

        assertNotNull(DataManager.getInstance().getDao().updateComment(comment));
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());

        Comment comment2 = DataManager.getInstance().getDao().getComment(comment.getId());
        assertNotNull(comment2);
        assertEquals(comment.getTargetPI(), comment2.getTargetPI());
        assertEquals(comment.getTargetPageOrder(), comment2.getTargetPageOrder());
        assertEquals(comment.getText(), comment2.getText());
        // Compare date strings instead of LocalDateTime due to differences in millisecond precision between JVMs
        assertEquals(DateTools.FORMATTERISO8601DATETIME.format(now),
                DateTools.FORMATTERISO8601DATETIME.format(comment2.getDateModified()));
        assertEquals(comment.getCreator(), comment2.getCreator());
    }

    /**
     * @verifies remove comment and decrease total count
     */
    @Test
    void deleteComment_shouldRemoveCommentAndDecreaseTotalCount() throws DAOException {
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());
        Comment comment = DataManager.getInstance().getDao().getComment(1);
        assertNotNull(comment);
        assertTrue(DataManager.getInstance().getDao().deleteComment(comment));
        assertNull(DataManager.getInstance().getDao().getComment(1));
        assertEquals(3, DataManager.getInstance().getDao().getAllComments().size());
    }

    /**
     * @see JPADAO#deleteComments(String,User)
     * @verifies remove all comments matching given PI and return deleted count
     */
    @Test
    void deleteComments_shouldRemoveAllCommentsMatchingGivenPIAndReturnDeletedCount() throws Exception {
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        assertEquals(4, DataManager.getInstance().getDao().deleteComments("PI_1", null));
        assertEquals(0, DataManager.getInstance().getDao().getAllComments().size());
    }

    /**
     * @see JPADAO#deleteComments(String,User)
     * @verifies remove only comments owned by given user and leave others intact
     */
    @Test
    void deleteComments_shouldRemoveOnlyCommentsOwnedByGivenUserAndLeaveOthersIntact() throws Exception {
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        assertEquals(3, DataManager.getInstance().getDao().deleteComments(null, user));
        assertEquals(1, DataManager.getInstance().getDao().getAllComments().size());
    }

    /**
     * @see JPADAO#deleteComments(String,User)
     * @verifies remove only comments matching both PI and user when both are given
     */
    @Test
    void deleteComments_shouldRemoveOnlyCommentsMatchingBothPIAndUserWhenBothAreGiven() throws Exception {
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        assertEquals(3, DataManager.getInstance().getDao().deleteComments("PI_1", user));
        assertEquals(1, DataManager.getInstance().getDao().getAllComments().size());
    }

    /**
     * @see JPADAO#deleteComments(String,User)
     * @verifies not delete anything if both pi and creator are null
     */
    @Test
    void deleteComments_shouldNotDeleteAnythingIfBothPiAndCreatorAreNull() throws Exception {
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());
        assertEquals(0, DataManager.getInstance().getDao().deleteComments(null, null));
        assertEquals(4, DataManager.getInstance().getDao().getAllComments().size());
    }

    /**
     * @see JPADAO#changeCommentsOwner(User,User)
     * @verifies reassign all comments from old owner to new owner and return updated row count
     */
    @Test
    void changeCommentsOwner_shouldReassignAllCommentsFromOldOwnerToNewOwnerAndReturnUpdatedRowCount() throws Exception {
        User oldOwner = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(oldOwner);
        User newOwner = DataManager.getInstance().getDao().getUser(3);
        assertNotNull(newOwner);

        assertEquals(3, DataManager.getInstance().getDao().changeCommentsOwner(oldOwner, newOwner));

        List<Comment> comments = DataManager.getInstance().getDao().getCommentsForWork("PI_1");
        assertEquals(4, comments.size());
        assertEquals(newOwner, comments.get(0).getCreator());
        assertNotEquals(newOwner, comments.get(1).getCreator());
        assertEquals(newOwner, comments.get(2).getCreator());
        assertEquals(newOwner, comments.get(3).getCreator());
    }

    // Search

    /**
     * @verifies return all stored searches
     */
    @Test
    void getAllSearches_shouldReturnAllStoredSearches() throws DAOException {
        List<Search> list = DataManager.getInstance().getDao().getAllSearches();
        assertEquals(3, list.size());
    }

    /**
     * @verifies return search with all fields by id
     */
    @Test
    void getSearch_shouldReturnSearchWithAllFieldsById() throws DAOException {
        Search o = DataManager.getInstance().getDao().getSearch(1);
        assertNotNull(o);
        assertEquals(Long.valueOf(1), o.getId());
        assertNotNull(o.getOwner());
        assertEquals(Long.valueOf(1), o.getOwner().getId());
        assertEquals("query 1", o.getQuery());
        assertEquals(1, o.getPage());
        assertEquals("sort 1", o.getSortString());
        assertEquals("filter 1", o.getFacetString());
        assertTrue(o.isNewHitsNotification());
        assertNotNull(o.getDateUpdated());
    }

    /**
     * @verifies return searches for given user
     */
    @Test
    void getSearches_shouldReturnSearchesForGivenUser() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        List<Search> list = DataManager.getInstance().getDao().getSearches(user);
        assertEquals(2, list.size());
    }

    /**
     * @verifies persist all fields and increase total count
     */
    @Test
    void addSearch_shouldPersistAllFieldsAndIncreaseTotalCount() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllSearches().size());
        Search o = new Search(SearchHelper.SEARCH_TYPE_REGULAR, SearchHelper.SEARCH_FILTER_ALL,
                Collections.singletonList(SearchResultGroup.createDefaultGroup()));
        o.setOwner(DataManager.getInstance().getDao().getUser(1));
        o.setName("new search");
        o.setQuery("PI:*");
        o.setPage(1);
        o.setSortString("SORT_FIELD");
        o.setFacetString("DOCSTRCT:Other;;DC:newcol");
        o.setNewHitsNotification(true);
        LocalDateTime now = DateTools.now();
        o.setDateUpdated(now);
        assertNotNull(DataManager.getInstance().getDao().addSearch(o));
        assertNotNull(o.getId());
        assertEquals(4, DataManager.getInstance().getDao().getAllSearches().size());

        Search o2 = DataManager.getInstance().getDao().getSearch(o.getId());
        assertNotNull(o2);
        assertEquals(o.getOwner(), o2.getOwner());
        assertEquals(o.getName(), o2.getName());
        assertEquals(o.getQuery(), o2.getQuery());
        assertEquals(o.getPage(), o2.getPage());
        assertEquals(o.getSortString(), o2.getSortString());
        assertEquals(o.getFacetString(), o2.getFacetString());
        assertEquals(o.isNewHitsNotification(), o2.isNewHitsNotification());
        // Compare date strings instead of LocalDateTime due to differences in millisecond precision between JVMs
        assertEquals(DateTools.FORMATTERISO8601DATETIME.format(now), DateTools.FORMATTERISO8601DATETIME.format(o2.getDateUpdated()));
    }

    /**
     * @verifies persist changed name and date without altering total count
     */
    @Test
    void updateSearch_shouldPersistChangedNameAndDateWithoutAlteringTotalCount() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllSearches().size());
        Search o = DataManager.getInstance().getDao().getSearch(1);
        assertNotNull(o);

        o.setName("new name");
        LocalDateTime now = DateTools.now();
        o.setDateUpdated(now);

        assertNotNull(DataManager.getInstance().getDao().updateSearch(o));
        assertEquals(3, DataManager.getInstance().getDao().getAllSearches().size());

        Search o2 = DataManager.getInstance().getDao().getSearch(o.getId());
        assertNotNull(o2);
        assertEquals(o.getName(), o2.getName());
        assertEquals(o.getOwner(), o2.getOwner());
        // Compare date strings instead of LocalDateTime due to differences in millisecond precision between JVMs
        assertEquals(DateTools.FORMATTERISO8601DATETIME.format(now), DateTools.FORMATTERISO8601DATETIME.format(o2.getDateUpdated()));
    }

    /**
     * @verifies remove search and decrease total count
     */
    @Test
    void deleteSearch_shouldRemoveSearchAndDecreaseTotalCount() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllSearches().size());
        Search o = DataManager.getInstance().getDao().getSearch(1);
        assertNotNull(o);
        assertTrue(DataManager.getInstance().getDao().deleteSearch(o));
        assertNull(DataManager.getInstance().getDao().getSearch(1));
        assertEquals(2, DataManager.getInstance().getDao().getAllSearches().size());
    }

    // License types

    /**
     * @verifies return all stored license types
     */
    @Test
    void getAllLicenseTypes_shouldReturnAllStoredLicenseTypes() throws DAOException {
        assertEquals(NUM_LICENSE_TYPES, DataManager.getInstance().getDao().getAllLicenseTypes().size());
    }

    /**
     * @see JPADAO#getRecordLicenseTypes()
     * @verifies only return non open access license types
     */
    @Test
    void getRecordLicenseTypes_shouldOnlyReturnNonOpenAccessLicenseTypes() throws Exception {
        List<LicenseType> licenseTypes = DataManager.getInstance().getDao().getRecordLicenseTypes();
        assertEquals(6, licenseTypes.size());
        assertEquals(Long.valueOf(1), licenseTypes.get(0).getId());
        assertEquals(Long.valueOf(6), licenseTypes.get(4).getId());
    }

    /**
     * @see JPADAO#getAllLicenseTypesHydrated()
     * @verifies return all license types with overridden license types and image placeholders initialised
     */
    @Test
    void getAllLicenseTypesHydrated_shouldReturnAllLicenseTypesWithOverriddenLicenseTypesAndImagePlaceholdersInitialised() throws Exception {
        List<LicenseType> licenseTypes = DataManager.getInstance().getDao().getAllLicenseTypesHydrated();
        assertEquals(NUM_LICENSE_TYPES, licenseTypes.size());
        // Access lazy collections; must not throw LazyInitializationException because the EntityManager is closed.
        for (LicenseType lt : licenseTypes) {
            lt.getOverriddenLicenseTypes().size();
            lt.getImagePlaceholders().size();
        }
    }

    /**
     * @verifies return license type with privileges and overrides by id
     */
    @Test
    void getLicenseType_shouldReturnLicenseTypeWithPrivilegesAndOverridesById() throws DAOException {
        {
            LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(1);
            assertNotNull(licenseType);
            assertEquals(Long.valueOf(1), licenseType.getId());
            assertEquals("license type 1 name", licenseType.getName());
            assertEquals("license type 1 desc", licenseType.getDescription());
            assertEquals(false, licenseType.isOpenAccess());
            assertEquals(1, licenseType.getPrivileges().size());
            assertEquals(1, licenseType.getOverriddenLicenseTypes().size());
        }
        {
            LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(4);
            assertNotNull(licenseType);
            assertEquals(Long.valueOf(4), licenseType.getId());
            assertEquals(1, licenseType.getOverriddenLicenseTypes().size());
        }
    }

    /**
     * @verifies return license type with all fields by name
     */
    @Test
    void getLicenseType_shouldReturnLicenseTypeWithAllFieldsByName() throws DAOException {
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType("license type 2 name");
        assertNotNull(licenseType);
        assertEquals(Long.valueOf(2), licenseType.getId());
        assertEquals("license type 2 name", licenseType.getName());
        assertEquals("license type 2 (unused)", licenseType.getDescription());
        assertEquals(true, licenseType.isOpenAccess());
        assertEquals(1, licenseType.getPrivileges().size());
    }

    /**
     * @see JPADAO#getLicenseTypes(List)
     * @verifies return all matching rows
     */
    @Test
    void getLicenseTypes_shouldReturnAllMatchingRows() throws Exception {
        String[] names = new String[] { "license type 1 name", "license type 2 name" };
        List<LicenseType> result = DataManager.getInstance().getDao().getLicenseTypes(Arrays.asList(names));
        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals("license type 1 name", result.get(0).getName());
        assertEquals("license type 2 name", result.get(1).getName());
    }

    /**
     * @see JPADAO#getOverridingLicenseType(LicenseType)
     * @verifies return all matching rows
     */
    @Test
    void getOverridingLicenseType_shouldReturnAllMatchingRows() throws Exception {
        LicenseType lt = DataManager.getInstance().getDao().getLicenseType(1);
        assertNotNull(lt);
        List<LicenseType> overriding = DataManager.getInstance().getDao().getOverridingLicenseType(lt);
        assertEquals(1, overriding.size());
        assertEquals(Long.valueOf(4), overriding.get(0).getId());
    }

    /**
     * @verifies persist all fields including privileges
     */
    @Test
    void addLicenseType_shouldPersistAllFieldsIncludingPrivileges() throws DAOException {
        assertEquals(NUM_LICENSE_TYPES, DataManager.getInstance().getDao().getAllLicenseTypes().size());
        LicenseType licenseType = new LicenseType();
        licenseType.setName("license type to add name");
        licenseType.setDescription("license type to add desc");
        licenseType.getPrivileges().add("license type to add priv 1");
        assertNotNull(DataManager.getInstance().getDao().addLicenseType(licenseType));
        assertNotNull(licenseType.getId());
        assertEquals(NUM_LICENSE_TYPES + 1, DataManager.getInstance().getDao().getAllLicenseTypes().size());

        LicenseType licenseType2 = DataManager.getInstance().getDao().getLicenseType(licenseType.getId());
        assertNotNull(licenseType2);
        assertEquals(licenseType.getName(), licenseType2.getName());
        assertEquals(licenseType.getDescription(), licenseType2.getDescription());
        assertEquals(1, licenseType2.getPrivileges().size());
        assertTrue(licenseType2.getPrivileges().contains("license type to add priv 1"));
    }

    /**
     * @verifies persist changed fields and new privileges
     */
    @Test
    void updateLicenseType_shouldPersistChangedFieldsAndNewPrivileges() throws DAOException {
        assertEquals(NUM_LICENSE_TYPES, DataManager.getInstance().getDao().getAllLicenseTypes().size());
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(1);
        assertNotNull(licenseType);
        assertEquals(1, licenseType.getPrivileges().size());

        licenseType.setName("license type 1 new name");
        licenseType.setDescription("license type 1 new desc");
        licenseType.getPrivileges().add("license type 1 priv 2");
        assertNotNull(DataManager.getInstance().getDao().updateLicenseType(licenseType));
        assertEquals(NUM_LICENSE_TYPES, DataManager.getInstance().getDao().getAllLicenseTypes().size());

        LicenseType licenseType2 = DataManager.getInstance().getDao().getLicenseType(licenseType.getId());
        assertNotNull(licenseType2);
        assertEquals(licenseType.getId(), licenseType2.getId());
        assertEquals(licenseType.getName(), licenseType2.getName());
        assertEquals(licenseType.getDescription(), licenseType2.getDescription());
        assertEquals(2, licenseType.getPrivileges().size());
    }

    /**
     * @verifies not delete license type that is in use
     */
    @Test
    void deleteLicenseType_shouldNotDeleteLicenseTypeThatIsInUse() throws DAOException {
        // Deleting license types in use should fail
        assertEquals(NUM_LICENSE_TYPES, DataManager.getInstance().getDao().getAllLicenseTypes().size());
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(1);
        assertNotNull(licenseType);
        assertFalse(DataManager.getInstance().getDao().deleteLicenseType(licenseType));
        assertNotNull(DataManager.getInstance().getDao().getLicenseType(1));
        assertEquals(NUM_LICENSE_TYPES, DataManager.getInstance().getDao().getAllLicenseTypes().size());
    }

    /**
     * @verifies delete unused license type and decrease total count
     */
    @Test
    void deleteLicenseType_shouldDeleteUnusedLicenseTypeAndDecreaseTotalCount() throws DAOException {
        assertEquals(NUM_LICENSE_TYPES, DataManager.getInstance().getDao().getAllLicenseTypes().size());
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(2);
        assertNotNull(licenseType);
        assertTrue(DataManager.getInstance().getDao().deleteLicenseType(licenseType));
        assertNull(DataManager.getInstance().getDao().getLicenseType(2));
        assertEquals(NUM_LICENSE_TYPES - 1, DataManager.getInstance().getDao().getAllLicenseTypes().size());
    }

    // Roles

    /**
     * @verifies return all stored roles
     */
    @Test
    void getAllRoles_shouldReturnAllStoredRoles() throws DAOException {
        List<Role> roles = DataManager.getInstance().getDao().getAllRoles();
        assertEquals(2, roles.size());
    }

    /**
     * @verifies return role with all fields by id
     */
    @Test
    void getRole_shouldReturnRoleWithAllFieldsById() throws DAOException {
        Role role = DataManager.getInstance().getDao().getRole(1);
        assertNotNull(role);
        assertEquals(Long.valueOf(1), role.getId());
        assertEquals("role 1 name", role.getName());
        assertEquals("role 1 desc", role.getDescription());
        assertEquals(1, role.getPrivileges().size());
    }

    /**
     * @verifies return role with all fields by name
     */
    @Test
    void getRole_shouldReturnRoleWithAllFieldsByName() throws DAOException {
        Role role = DataManager.getInstance().getDao().getRole("role 1 name");
        assertNotNull(role);
        assertEquals(Long.valueOf(1), role.getId());
        assertEquals("role 1 name", role.getName());
        assertEquals("role 1 desc", role.getDescription());
        assertEquals(1, role.getPrivileges().size());
    }

    /**
     * @verifies persist all fields including privileges
     */
    @Test
    void addRole_shouldPersistAllFieldsIncludingPrivileges() throws DAOException {
        Role role = new Role();
        role.setName("role to add name");
        role.setDescription("role to add desc");
        role.getPrivileges().add("role to add priv 1");
        assertNotNull(DataManager.getInstance().getDao().addRole(role));
        assertNotNull(role.getId());

        Role role2 = DataManager.getInstance().getDao().getRole(role.getId());
        assertNotNull(role2);
        assertEquals(role.getName(), role2.getName());
        assertEquals(role.getDescription(), role2.getDescription());
        assertEquals(1, role2.getPrivileges().size());
        assertTrue(role2.getPrivileges().contains("role to add priv 1"));
    }

    /**
     * @verifies persist changed fields and new privileges
     */
    @Test
    void updateRole_shouldPersistChangedFieldsAndNewPrivileges() throws DAOException {
        assertEquals(2, DataManager.getInstance().getDao().getAllRoles().size());
        Role role = DataManager.getInstance().getDao().getRole(1);
        assertNotNull(role);
        assertEquals("role 1 name", role.getName());
        assertEquals("role 1 desc", role.getDescription());
        assertEquals(1, role.getPrivileges().size());

        role.setName("role 1 new name");
        role.setDescription("role 1 new desc");
        role.getPrivileges().add("role 1 priv 2");
        assertNotNull(DataManager.getInstance().getDao().updateRole(role));
        assertEquals(2, DataManager.getInstance().getDao().getAllRoles().size());

        Role role2 = DataManager.getInstance().getDao().getRole(role.getId());
        assertNotNull(role2);
        assertEquals(role.getId(), role2.getId());
        assertEquals(role.getName(), role2.getName());
        assertEquals(role.getDescription(), role2.getDescription());
        assertEquals(2, role.getPrivileges().size());
    }

    /**
     * @verifies not persist duplicate privileges
     */
    @Test
    void updateRole_shouldNotPersistDuplicatePrivileges() throws DAOException {
        Role role = DataManager.getInstance().getDao().getRole(1);
        assertNotNull(role);
        assertEquals(1, role.getPrivileges().size());

        role.getPrivileges().add("role 1 priv 1");
        assertNotNull(DataManager.getInstance().getDao().updateRole(role));

        Role role2 = DataManager.getInstance().getDao().getRole(role.getId());
        assertNotNull(role2);
        assertEquals(1, role2.getPrivileges().size());
    }

    /**
     * @verifies remove role and decrease total count
     */
    @Test
    void deleteRole_shouldRemoveRoleAndDecreaseTotalCount() throws DAOException {
        assertEquals(2, DataManager.getInstance().getDao().getAllRoles().size());
        Role role = DataManager.getInstance().getDao().getRole(2);
        assertNotNull(role);
        assertTrue(DataManager.getInstance().getDao().deleteRole(role));
        assertNull(DataManager.getInstance().getDao().getRole(2));
        assertEquals(1, DataManager.getInstance().getDao().getAllRoles().size());
    }

    // Bookmarks

    /**
     * @verifies return all stored bookmark lists
     */
    @Test
    void getAllBookmarkLists_shouldReturnAllStoredBookmarkLists() throws DAOException {
        List<BookmarkList> result = DataManager.getInstance().getDao().getAllBookmarkLists();
        assertEquals(3, result.size());
    }

    /**
     * @verifies return only public bookmark lists
     */
    @Test
    void getPublicBookmarkLists_shouldReturnOnlyPublicBookmarkLists() throws DAOException {
        List<BookmarkList> result = DataManager.getInstance().getDao().getPublicBookmarkLists();
        assertEquals(1, result.size());
        assertEquals(Long.valueOf(2), result.get(0).getId());
    }

    /**
     * @verifies return bookmark lists for given user
     */
    @Test
    void getBookmarkLists_shouldReturnBookmarkListsForGivenUser() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        List<BookmarkList> boomarkLists = DataManager.getInstance().getDao().getBookmarkLists(user);
        assertEquals(2, boomarkLists.size());
        assertEquals(Long.valueOf(3), boomarkLists.get(0).getId());
        assertEquals(user, boomarkLists.get(0).getOwner());
    }

    /**
     * @verifies return count matching list size for user
     */
    @Test
    void getBookmarkListCount_shouldReturnCountMatchingListSizeForUser() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        List<BookmarkList> boomarkLists = DataManager.getInstance().getDao().getBookmarkLists(user);
        long count = DataManager.getInstance().getDao().getBookmarkListCount(user);
        assertEquals(boomarkLists.size(), count);
    }

    /**
     * @verifies return bookmark list with items by id
     * @see JPADAO#getBookmarkList(String, User)
     */
    @Test
    void getBookmarkList_shouldReturnBookmarkListWithItemsById() throws DAOException {
        BookmarkList bl = DataManager.getInstance().getDao().getBookmarkList(1);
        assertNotNull(bl);
        assertEquals(Long.valueOf(1), bl.getId());
        assertNotNull(bl.getOwner());
        assertEquals(Long.valueOf(1), bl.getOwner().getId());
        assertEquals("bookmark list 1 name", bl.getName());
        assertEquals("bookmark list 1 desc", bl.getDescription());
        assertEquals(2, bl.getItems().size());

    }

    /**
     * @see JPADAO#getBookmarkList(String,User)
     * @verifies return correct row for name
     */
    @Test
    void getBookmarkList_shouldReturnCorrectRowForName() throws Exception {
        BookmarkList bl = DataManager.getInstance().getDao().getBookmarkList("bookmark list 1 name", null);
        assertNotNull(bl);
        assertEquals(Long.valueOf(1), bl.getId());
        assertNotNull(bl.getOwner());
        assertEquals(Long.valueOf(1), bl.getOwner().getId());
        assertEquals("bookmark list 1 name", bl.getName());
        assertEquals("bookmark list 1 desc", bl.getDescription());
        assertEquals(2, bl.getItems().size());
    }

    /**
     * @see JPADAO#getBookmarkList(String,User)
     * @verifies return correct row for name and user
     */
    @Test
    void getBookmarkList_shouldReturnCorrectRowForNameAndUser() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);

        BookmarkList bl = DataManager.getInstance().getDao().getBookmarkList("bookmark list 1 name", user);
        assertNotNull(bl);
        assertEquals(Long.valueOf(1), bl.getId());
        assertNotNull(bl.getOwner());
        assertEquals(Long.valueOf(1), bl.getOwner().getId());
        assertEquals("bookmark list 1 name", bl.getName());
        assertEquals("bookmark list 1 desc", bl.getDescription());
        assertEquals(2, bl.getItems().size());
    }

    /**
     * @see JPADAO#getBookmarkList(String,User)
     * @verifies return null if no result found
     */
    @Test
    void getBookmarkList_shouldReturnNullIfNoResultFound() throws Exception {
        assertNull(DataManager.getInstance().getDao().getBookmarkList("notfound", null));
    }

    /**
     * @see JPADAO#getBookmarkListByShareKey(String)
     * @verifies return correct row
     */
    @Test
    void getBookmarkListByShareKey_shouldReturnCorrectRow() throws Exception {
        BookmarkList bl = DataManager.getInstance().getDao().getBookmarkListByShareKey("c548e2ea6915acbfa17c3dc6f453f5b1");
        assertNotNull(bl);
        assertEquals(Long.valueOf(1), bl.getId());
    }

    /**
     * @see JPADAO#getBookmarkListByShareKey(String)
     * @verifies return null if no result found
     */
    @Test
    void getBookmarkListByShareKey_shouldReturnNullIfNoResultFound() throws Exception {
        assertNull(DataManager.getInstance().getDao().getBookmarkListByShareKey("123"));
    }

    /**
     * @throws DAOException
     * @see JPADAO#getBookmarkListByShareKey(String)
     * @verifies throw IllegalArgumentException if shareKey empty
     */
    @Test
    void getBookmarkListByShareKey_shouldThrowIllegalArgumentExceptionIfShareKeyEmpty() throws DAOException {
        IDAO dao = DataManager.getInstance().getDao();
        Assertions.assertThrows(IllegalArgumentException.class, () -> dao.getBookmarkListByShareKey(""));
    }

    /**
     * @verifies persist list with items and make it retrievable
     */
    @Test
    void addBookmarkList_shouldPersistListWithItemsAndMakeItRetrievable() throws DAOException {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);

        BookmarkList bl = new BookmarkList();
        bl.setName("add bookmark list test");
        bl.setOwner(user);
        bl.setDescription("add bookmark list test desc");
        Bookmark item = new Bookmark("PPNTEST", "add bookmark 1 main title", "add bookmark 1 name");
        item.setDescription("add bookmark 1 desc");
        bl.addItem(item);
        assertNotNull(DataManager.getInstance().getDao().addBookmarkList(bl));

        BookmarkList bl2 = DataManager.getInstance().getDao().getBookmarkList("add bookmark list test", user);
        assertNotNull(bl2);
        assertNotNull(bl2.getId());
        assertEquals(user, bl2.getOwner());
        assertEquals(bl.getName(), bl2.getName());
        assertEquals(bl.getDescription(), bl2.getDescription());
        assertEquals(1, bl2.getItems().size());
        Bookmark item2 = bl2.getItems().get(0);
        assertEquals(bl2, item2.getBookmarkList());
        assertEquals("PPNTEST", item2.getPi());
        //        assertEquals("add bookmark 1 main title", item2.getMainTitle());
        assertEquals("add bookmark 1 name", item2.getName());
        assertEquals("add bookmark 1 desc", item2.getDescription());
    }

    /**
     * @verifies persist added item and changed fields without altering total count
     */
    @Test
    void updateBookmarkList_shouldPersistAddedItemAndChangedFieldsWithoutAlteringTotalCount() throws DAOException {
        BookmarkList bl = DataManager.getInstance().getDao().getBookmarkList(1);
        assertNotNull(bl);
        assertEquals(2, bl.getItems().size());

        int numBookmarkLists = DataManager.getInstance().getDao().getAllBookmarkLists().size();

        Bookmark item = new Bookmark("PPNTEST", "addBookmarkTest item main title", "addBookmarkTest item name");
        item.setDescription("addBookmarkTest item desc");
        bl.addItem(item);
        bl.setName("bookmark list 1 new name");
        bl.setDescription("bookmark list 1 new desc");
        assertNotNull(DataManager.getInstance().getDao().updateBookmarkList(bl));
        //        assertNotNull(item.getId());

        int numBookmarkLists2 = DataManager.getInstance().getDao().getAllBookmarkLists().size();
        assertEquals(numBookmarkLists, numBookmarkLists2);

        BookmarkList bl2 = DataManager.getInstance().getDao().getBookmarkList(bl.getId());
        assertNotNull(bl2);
        assertEquals(bl.getId(), bl2.getId());
        assertEquals(bl.getName(), bl2.getName());
        assertEquals(bl.getDescription(), bl2.getDescription());
        assertEquals(3, bl2.getItems().size());
    }

    /**
     * @verifies remove bookmark list and decrease total count
     */
    @Test
    void deleteBookmarkList_shouldRemoveBookmarkListAndDecreaseTotalCount() throws DAOException {
        assertEquals(3, DataManager.getInstance().getDao().getAllBookmarkLists().size());
        BookmarkList bl = DataManager.getInstance().getDao().getBookmarkList(1);
        assertNotNull(bl);
        assertTrue(DataManager.getInstance().getDao().deleteBookmarkList(bl));
        assertNull(DataManager.getInstance().getDao().getBookmarkList(1));
        assertEquals(2, DataManager.getInstance().getDao().getAllBookmarkLists().size());
    }

    /**
     * @verifies persist removed bookmark item
     */
    @Test
    void updateBookmarkList_shouldPersistRemovedBookmarkItem() throws DAOException {
        BookmarkList bl = DataManager.getInstance().getDao().getBookmarkList(1);
        assertNotNull(bl);
        assertEquals(2, bl.getItems().size());
        bl.removeItem(bl.getItems().get(0));
        assertNotNull(DataManager.getInstance().getDao().updateBookmarkList(bl));

        BookmarkList bl2 = DataManager.getInstance().getDao().getBookmarkList(1);
        assertNotNull(bl2);
        assertEquals(1, bl2.getItems().size());
    }

    /**
     * @see JPADAO#getComments(int,int,String,boolean,Map)
     * @verifies return comments ordered by body field in descending order
     */
    @Test
    void getComments_shouldReturnCommentsOrderedByBodyFieldInDescendingOrder() throws Exception {
        List<Comment> ret = DataManager.getInstance().getDao().getComments(0, 2, "body", true, null, null);
        assertEquals(2, ret.size());
        assertEquals(Long.valueOf(4), ret.get(0).getId());
        assertEquals(Long.valueOf(3), ret.get(1).getId());
    }

    /**
     * @see JPADAO#getComments(int,int,String,boolean,Map)
     * @verifies return only comments matching combined targetPI and body filter
     */
    @Test
    void getComments_shouldReturnOnlyCommentsMatchingCombinedTargetPIAndBodyFilter() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        filterMap.put("targetPI", "pi_1");
        filterMap.put("body", "ment 2");
        List<Comment> ret = DataManager.getInstance().getDao().getComments(0, 2, null, true, filterMap, null);
        assertEquals(1, ret.size());
        assertEquals("comment 2 text", ret.get(0).getText());
    }

    /**
     * @see JPADAO#getComments(int,int,String,boolean,Map,Set)
     * @verifies return only comments belonging to given target PI set
     */
    @Test
    void getComments_shouldReturnOnlyCommentsBelongingToGivenTargetPISet() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        // TODO update test dataset to include comments with different target_pi
        List<Comment> ret = DataManager.getInstance().getDao().getComments(0, 10, null, true, filterMap, Collections.singleton("PI_1"));
        assertEquals(4, ret.size());
    }

    /**
     * @see JPADAO#getUserGroups(int,int,String,boolean,Map)
     * @verifies sort results correctly
     */
    @Test
    void getUserGroups_shouldSortResultsCorrectly() throws Exception {
        List<UserGroup> userGroups = DataManager.getInstance().getDao().getUserGroups(0, 2, "name", true, null);
        assertEquals(2, userGroups.size());
        assertEquals(Long.valueOf(3), userGroups.get(0).getId());
        assertEquals(Long.valueOf(2), userGroups.get(1).getId());
    }

    /**
     * @see JPADAO#getUserGroups(int,int,String,boolean,Map)
     * @verifies filter results correctly
     */
    @Test
    void getUserGroups_shouldFilterResultsCorrectly() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        filterMap.put("description", "no members");
        filterMap.put("name", "user group 2 name");
        List<UserGroup> ret = DataManager.getInstance().getDao().getUserGroups(0, 2, null, true, filterMap);
        assertEquals(1, ret.size());
        assertEquals("user group 2 name", ret.get(0).getName());
    }

    /**
     * @see JPADAO#getUsers(int,int,String,boolean,Map)
     * @verifies sort results correctly
     */
    @Test
    void getUsers_shouldSortResultsCorrectly() throws Exception {
        List<User> users = DataManager.getInstance().getDao().getUsers(0, 2, "score", true, null);
        assertEquals(2, users.size());
        assertEquals(Long.valueOf(2), users.get(0).getId());
        assertEquals(Long.valueOf(1), users.get(1).getId());
    }

    /**
     * @see JPADAO#getUsers(int,int,String,boolean,Map)
     * @verifies filter results correctly
     */
    @Test
    void getUsers_shouldFilterResultsCorrectly() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        filterMap.put("email", "1@users.org");
        List<User> ret = DataManager.getInstance().getDao().getUsers(0, 2, null, true, filterMap);
        assertEquals(1, ret.size());
        assertEquals("1@users.org", ret.get(0).getEmail());
    }

    /**
     * @see JPADAO#getUsersByPropertyValue(String,String)
     * @verifies return correct rows
     */
    @Test
    void getUsersByPropertyValue_shouldReturnCorrectRows() throws Exception {
        List<User> result = DataManager.getInstance().getDao().getUsersByPropertyValue("foo", "bar");
        assertEquals(2, result.size());
        assertEquals(Long.valueOf(2), result.get(0).getId());
        assertEquals(Long.valueOf(3), result.get(1).getId());
    }

    /**
     * @see JPADAO#getAdminUsers()
     * @verifies return correct rows
     */
    @Test
    void getAdminUsers_shouldReturnCorrectRows() throws Exception {
        List<User> result = DataManager.getInstance().getDao().getAdminUsers();
        assertEquals(1, result.size());
        assertEquals(Long.valueOf(1), result.get(0).getId());
    }

    /**
     * @see JPADAO#getSearches(User,int,int,String,boolean,Map)
     * @verifies sort results correctly
     */
    @Test
    void getSearches_shouldSortResultsCorrectly() throws Exception {
        List<Search> ret = DataManager.getInstance().getDao().getSearches(null, 0, 10, "name", true, null);
        assertEquals(3, ret.size());
        assertEquals(Long.valueOf(3), ret.get(0).getId());
        assertEquals(Long.valueOf(2), ret.get(1).getId());
        assertEquals(Long.valueOf(1), ret.get(2).getId());
    }

    /**
     * @see JPADAO#getSearchCount(User,Map)
     * @verifies filter results correctly
     */
    @Test
    void getSearchCount_shouldFilterResultsCorrectly() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        // Boolean columns are TINYINT on MariaDB; SearchHitsNotifier filters with "1" as well
        filterMap.put("newHitsNotification", "1");
        assertEquals(2, DataManager.getInstance().getDao().getSearchCount(null, filterMap));
    }

    /**
     * @see JPADAO#getSearches(User,int,int,String,boolean,Map)
     * @verifies filter results correctly
     */
    @Test
    void getSearches_shouldFilterResultsCorrectly() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        filterMap.put("query", "y");
        filterMap.put("name", "search 1");
        List<Search> ret = DataManager.getInstance().getDao().getSearches(DataManager.getInstance().getDao().getUser(1), 0, 2, null, true, filterMap);
        assertEquals(1, ret.size());
        assertEquals("search 1", ret.get(0).getName());
    }

    /**
     * @see JPADAO#getRoles(int,int,String,boolean,Map)
     * @verifies sort results correctly
     */
    @Test
    void getRoles_shouldSortResultsCorrectly() throws Exception {
        List<Role> ret = DataManager.getInstance().getDao().getRoles(0, 2, "name", true, null);
        assertEquals(2, ret.size());
        assertEquals(Long.valueOf(2), ret.get(0).getId());
        assertEquals(Long.valueOf(1), ret.get(1).getId());
    }

    /**
     * @see JPADAO#getRoles(int,int,String,boolean,Map)
     * @verifies filter results correctly
     */
    @Test
    void getRoles_shouldFilterResultsCorrectly() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        filterMap.put("name", "role 2 name");
        filterMap.put("description", "unused");
        List<Role> ret = DataManager.getInstance().getDao().getRoles(0, 2, null, true, filterMap);
        assertEquals(1, ret.size());
        assertEquals("role 2 name", ret.get(0).getName());
    }

    /**
     * @see JPADAO#getLicenseTypes(int,int,String,boolean,Map)
     * @verifies return license types sorted by name in both ascending and descending order
     */
    @Test
    void getLicenseTypes_shouldReturnLicenseTypesSortedByNameInBothAscendingAndDescendingOrder() throws Exception {
        // asc
        List<LicenseType> ret = DataManager.getInstance().getDao().getLicenseTypes(0, 2, "name", true, null);
        assertEquals(2, ret.size());
        assertEquals(Long.valueOf(6), ret.get(0).getId());
        assertEquals(Long.valueOf(7), ret.get(1).getId());
        // desc
        ret = DataManager.getInstance().getDao().getLicenseTypes(0, 2, "name", false, null);
        assertEquals(2, ret.size());
        assertEquals(Long.valueOf(1), ret.get(0).getId());
        assertEquals(Long.valueOf(2), ret.get(1).getId());
    }

    /**
     * @see JPADAO#getLicenseTypes(int,int,String,boolean,Map)
     * @verifies return only license types matching name and description filter
     */
    @Test
    void getLicenseTypes_shouldReturnOnlyLicenseTypesMatchingNameAndDescriptionFilter() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        filterMap.put("name", "license type 2 name");
        filterMap.put("description", "unused");
        List<LicenseType> ret = DataManager.getInstance().getDao().getLicenseTypes(0, 2, null, true, filterMap);
        assertEquals(1, ret.size());
        assertEquals("license type 2 name", ret.get(0).getName());
    }

    /**
     * @see JPADAO#getCoreLicenseTypes(int,int,String,boolean,Map)
     * @verifies return core license types sorted by name for both sort directions
     */
    @Test
    void getCoreLicenseTypes_shouldReturnCoreLicenseTypesSortedByNameForBothSortDirections() throws Exception {
        // TODO add more core types to test DB

        // asc
        List<LicenseType> ret = DataManager.getInstance().getDao().getCoreLicenseTypes(0, 10, "name", true, null);
        assertEquals(1, ret.size());
        assertEquals(Long.valueOf(5), ret.get(0).getId());
        // desc
        ret = DataManager.getInstance().getDao().getCoreLicenseTypes(0, 10, "name", false, null);
        assertEquals(1, ret.size());
        assertEquals(Long.valueOf(5), ret.get(0).getId());
    }

    /**
     * @see JPADAO#getCoreLicenseTypes(int,int,String,boolean,Map)
     * @verifies return matching core license types when filter matches and empty list when filter has no match
     */
    @Test
    void getCoreLicenseTypes_shouldReturnMatchingCoreLicenseTypesWhenFilterMatchesAndEmptyListWhenFilterHasNoMatch() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        filterMap.put("name", "cms");
        filterMap.put("description", "cms");
        List<LicenseType> ret = DataManager.getInstance().getDao().getCoreLicenseTypes(0, 10, null, true, filterMap);
        assertEquals(1, ret.size());
        assertEquals("CMS", ret.get(0).getName());

        filterMap.put("description", "notfound");
        assertEquals(0, DataManager.getInstance().getDao().getCoreLicenseTypes(0, 10, null, true, filterMap).size());
    }

    /**
     * @see JPADAO#getLicenses(LicenseType)
     * @verifies return correct values
     */
    @Test
    void getLicenses_shouldReturnCorrectValues() throws Exception {
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(1);
        assertNotNull(licenseType);
        List<License> result = DataManager.getInstance().getDao().getLicenses(licenseType);
        assertEquals(2, result.size());
        assertEquals(Long.valueOf(1), result.get(0).getId());
        assertEquals(Long.valueOf(2), result.get(1).getId());
    }

    /**
     * @see JPADAO#getLicenseCount(LicenseType)
     * @verifies return correct value
     */
    @Test
    void getLicenseCount_shouldReturnCorrectValue() throws Exception {
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(1);
        assertNotNull(licenseType);
        assertEquals(2, DataManager.getInstance().getDao().getLicenseCount(licenseType));
    }

    /**
     * @see JPADAO#getIpRanges(int,int,String,boolean,Map)
     * @verifies sort results correctly
     */
    @Test
    void getIpRanges_shouldSortResultsCorrectly() throws Exception {
        List<IpRange> ret = DataManager.getInstance().getDao().getIpRanges(0, 2, "name", true, null);
        assertEquals(2, ret.size());
        assertEquals(Long.valueOf(2), ret.get(0).getId());
        assertEquals(Long.valueOf(1), ret.get(1).getId());
    }

    /**
     * @see JPADAO#getIpRanges(int,int,String,boolean,Map)
     * @verifies filter results correctly
     */
    @Test
    void getIpRanges_shouldFilterResultsCorrectly() throws Exception {
        Map<String, String> filterMap = new HashMap<>();
        filterMap.put("name", "localhost");
        filterMap.put("description", "2 desc");
        List<IpRange> ret = DataManager.getInstance().getDao().getIpRanges(0, 2, null, true, filterMap);
        assertEquals(1, ret.size());
        assertEquals("localhost2", ret.get(0).getName());
    }

    /**
     * @see JPADAO#getAllCMSMediaItems()
     * @verifies return all items
     */
    @Test
    void getAllCMSMediaItems_shouldReturnAllItems() throws Exception {
        assertEquals(4, DataManager.getInstance().getDao().getAllCMSMediaItems().size());
    }

    /**
     * @see JPADAO#getAllCMSMediaItems()
     * @verifies fetch categories without duplicating items
     */
    @Test
    void getAllCMSMediaItems_shouldFetchCategoriesWithoutDuplicatingItems() throws Exception {
        List<CMSMediaItem> items = DataManager.getInstance().getDao().getAllCMSMediaItems();
        assertEquals(4, items.size());

        Map<Long, Integer> categoryCountById = new HashMap<>();
        for (CMSMediaItem item : items) {
            categoryCountById.put(item.getId(), item.getCategories().size());
        }
        assertEquals(3, categoryCountById.get(1L).intValue());
        assertEquals(2, categoryCountById.get(2L).intValue());
        assertEquals(0, categoryCountById.get(3L).intValue());
        assertEquals(1, categoryCountById.get(4L).intValue());
    }

    /**
     * @see JPADAO#getCMSMediaItem(long)
     * @verifies return correct item
     */
    @Test
    void getCMSMediaItem_shouldReturnCorrectItem() throws Exception {
        CMSMediaItem item = DataManager.getInstance().getDao().getCMSMediaItem(1);
        assertNotNull(item);
        assertEquals(Long.valueOf(1), item.getId());
        assertEquals("image1.jpg", item.getFileName());
        assertEquals(2, item.getMetadata().size());
        assertEquals("de", item.getMetadata().get(0).getLanguage());
        assertEquals("Bild 1", item.getMetadata().get(0).getName());
        assertEquals("Beschreibung 1", item.getMetadata().get(0).getDescription());
        assertEquals("en", item.getMetadata().get(1).getLanguage());
        assertEquals("Image 1", item.getMetadata().get(1).getName());
        assertEquals("Description 1", item.getMetadata().get(1).getDescription());
    }

    /**
     * @verifies add item correctly
     */
    @Test
    void addCMSMediaItem_shouldAddItemCorrectly() throws Exception {
        assertEquals(4, DataManager.getInstance().getDao().getAllCMSMediaItems().size());
        CMSMediaItem item = new CMSMediaItem();
        item.setFileName("image5.jpg");
        CMSMediaItemMetadata md = new CMSMediaItemMetadata();
        md.setLanguage("eu");
        md.setName("Ongi etorriak");
        md.setDescription("bla");
        item.getMetadata().add(md);
        assertNotNull(DataManager.getInstance().getDao().addCMSMediaItem(item));

        assertEquals(5, DataManager.getInstance().getDao().getAllCMSMediaItems().size());
        assertNotNull(item.getId());

        CMSMediaItem item2 = DataManager.getInstance().getDao().getCMSMediaItem(item.getId());
        assertNotNull(item2);
        assertEquals(item, item2);
        assertEquals(item.getFileName(), item2.getFileName());
        assertEquals(1, item2.getMetadata().size());
        assertEquals(md, item2.getMetadata().get(0));
        assertEquals(md.getLanguage(), item2.getMetadata().get(0).getLanguage());
        assertEquals(md.getName(), item2.getMetadata().get(0).getName());
        assertEquals(md.getDescription(), item2.getMetadata().get(0).getDescription());
    }

    /**
     * @see JPADAO#updateCMSMediaItem(CMSMediaItem)
     * @verifies update item correctly
     */
    @Test
    void updateCMSMediaItem_shouldUpdateItemCorrectly() throws Exception {
        CMSMediaItem item = DataManager.getInstance().getDao().getCMSMediaItem(1);
        assertNotNull(item);
        assertEquals(2, item.getMetadata().size());
        item.setFileName("image_new.jpg");
        item.getMetadata().remove(item.getMetadata().get(0));
        assertNotNull(DataManager.getInstance().getDao().updateCMSMediaItem(item));

        assertEquals(4, DataManager.getInstance().getDao().getAllCMSMediaItems().size());
        CMSMediaItem item2 = DataManager.getInstance().getDao().getCMSMediaItem(1);
        assertNotNull(item2);
        assertEquals(item, item2);
        assertEquals(item.getFileName(), item2.getFileName());
        assertEquals(1, item2.getMetadata().size());
    }

    /**
     * @see JPADAO#deleteCMSMediaItem(CMSMediaItem)
     * @verifies delete item correctly
     */
    @Test
    void deleteCMSMediaItem_shouldDeleteItemCorrectly() throws Exception {
        CMSMediaItem item = DataManager.getInstance().getDao().getCMSMediaItem(2);
        assertNotNull(item);
        assertTrue(DataManager.getInstance().getDao().deleteCMSMediaItem(item));
        assertEquals(3, DataManager.getInstance().getDao().getAllCMSMediaItems().size());
        assertNull(DataManager.getInstance().getDao().getCMSMediaItem(2));
    }

    /**
     * @see JPADAO#deleteCMSMediaItem(CMSMediaItem)
     * @verifies not delete referenced items
     */
    @Test
    void deleteCMSMediaItem_shouldNotDeleteReferencedItems() throws Exception {
        CMSMediaItem item = DataManager.getInstance().getDao().getCMSMediaItem(1);
        assertNotNull(item);
        assertFalse(DataManager.getInstance().getDao().deleteCMSMediaItem(item));
        assertEquals(4, DataManager.getInstance().getDao().getAllCMSMediaItems().size());
        assertNotNull(DataManager.getInstance().getDao().getCMSMediaItem(1));
    }

    /**
     * @see JPADAO#getAllCMSPages()
     * @verifies return all pages
     */
    @Test
    void getAllCMSPages_shouldReturnAllPages() throws Exception {
        assertEquals(3, DataManager.getInstance().getDao().getAllCMSPages().size());
    }

    /**
     * @see JPADAO#getCMSPageCount(Map)
     * @verifies return correct count
     */
    @Test
    void getCMSPageCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(3L, DataManager.getInstance().getDao().getCMSPageCount(null, null, null, null));
    }

    /**
     * @see JPADAO#getCMSPagesByClassification(String)
     * @verifies return all pages with given classification
     */
    @Test
    void getCMSPagesByClassification_shouldReturnAllPagesWithGivenClassification() throws Exception {
        CMSCategory news = DataManager.getInstance().getDao().getCategoryByName("news");
        assertEquals(2, DataManager.getInstance().getDao().getCMSPagesByCategory(news).size());
    }

    /**
     * @see JPADAO#getCMSPagesForRecord(String)
     * @verifies return all pages with the given related pi
     */
    @Test
    void getCMSPagesForRecord_shouldReturnAllPagesWithTheGivenRelatedPi() throws Exception {
        CMSCategory c = DataManager.getInstance().getDao().getCategoryByName(CMSPage.CLASSIFICATION_OVERVIEWPAGE);
        assertEquals(1, DataManager.getInstance().getDao().getCMSPagesForRecord("PI_1", c).size());
    }

    /**
     * @see JPADAO#getCMSPagesWithRelatedPi(int,int,Date,Date)
     * @verifies return correct rows
     */
    @Test
    void getCMSPagesWithRelatedPi_shouldReturnCorrectRows() throws Exception {
        assertEquals(1,
                DataManager.getInstance()
                        .getDao()
                        .getCMSPagesWithRelatedPi(0, 100, LocalDateTime.of(2015, 1, 1, 0, 0), LocalDateTime.of(2015, 12, 31, 0, 0))
                        .size());
        // Wrong date range
        assertEquals(0,
                DataManager.getInstance()
                        .getDao()
                        .getCMSPagesWithRelatedPi(0, 100, LocalDateTime.of(2016, 1, 1, 0, 0), LocalDateTime.of(2016, 12, 31, 0, 0))
                        .size());
    }

    /**
     * @see JPADAO#isCMSPagesForRecordHaveUpdates(String,CMSCategory,Date,Date)
     * @verifies return correct value
     */
    @Test
    void isCMSPagesForRecordHaveUpdates_shouldReturnCorrectValue() throws Exception {
        assertTrue(DataManager.getInstance()
                .getDao()
                .isCMSPagesForRecordHaveUpdates("PI_1", null, LocalDateTime.of(2015, 1, 1, 0, 0), LocalDateTime.of(2015, 12, 31, 0, 0)));
        assertFalse(DataManager.getInstance()
                .getDao()
                .isCMSPagesForRecordHaveUpdates("PI_1", null, LocalDateTime.of(2016, 1, 1, 0, 0), LocalDateTime.of(2016, 12, 31, 0, 0)));
        assertFalse(DataManager.getInstance().getDao().isCMSPagesForRecordHaveUpdates("PI_2", null, null, null));
    }

    /**
     * @see JPADAO#getCMSPageWithRelatedPiCount(Date,Date)
     * @verifies return correct count
     */
    @Test
    void getCMSPageWithRelatedPiCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(1,
                DataManager.getInstance()
                        .getDao()
                        .getCMSPageWithRelatedPiCount(LocalDateTime.of(2015, 1, 1, 0, 0), LocalDateTime.of(2015, 12, 31, 0, 0)));
    }

    /**
     * @see JPADAO#getCMSPageDefaultViewForRecord(String)
     * @verifies return correct result
     */
    @Test
    void getCMSPageDefaultViewForRecord_shouldReturnCorrectResult() throws Exception {
        CMSPage page = DataManager.getInstance().getDao().getCMSPageDefaultViewForRecord("PI_1");
        assertNotNull(page);
        assertEquals(Long.valueOf(3), page.getId());
    }

    /**
     * @see JPADAO#deleteCMSPage(CMSPage)
     * @verifies delete page correctly
     */
    @Test
    void deleteCMSPage_shouldDeletePageCorrectly() throws Exception {
        assertEquals(3, DataManager.getInstance().getDao().getAllCMSPages().size());
        CMSPage page = DataManager.getInstance().getDao().getCMSPage(1);
        assertNotNull(page);
        assertTrue(DataManager.getInstance().getDao().deleteCMSPage(page));
        assertEquals(2, DataManager.getInstance().getDao().getAllCMSPages().size());
        assertNull(DataManager.getInstance().getDao().getCMSPage(1));
    }

    /**
     * @verifies return all top items
     */
    @Test
    void getAllTopCMSNavigationItems_shouldReturnAllTopItems() throws Exception {
        List<CMSNavigationItem> items = DataManager.getInstance().getDao().getAllTopCMSNavigationItems();
        assertEquals(2, items.size());
        Collections.sort(items);
        assertEquals(Long.valueOf(1), items.get(0).getId());
        assertEquals(Long.valueOf(4), items.get(1).getId());
    }

    /**
     * @verifies return correct item and child items
     */
    @Test
    void getCMSNavigationItem_shouldReturnCorrectItemAndChildItems() throws Exception {
        CMSNavigationItem item = DataManager.getInstance().getDao().getCMSNavigationItem(1);
        assertNotNull(item);
        assertEquals(Long.valueOf(1), item.getId());
        assertEquals("item 1", item.getItemLabel());
        assertEquals("url 1", item.getPageUrl());
        assertEquals(Integer.valueOf(1), item.getOrder());
        assertNull(item.getParentItem());
        assertEquals(2, item.getChildItems().size());
        Collections.sort(item.getChildItems());
        assertEquals(Long.valueOf(2), item.getChildItems().get(0).getId());
        assertEquals(Long.valueOf(3), item.getChildItems().get(1).getId());
        assertEquals(Integer.valueOf(1), item.getChildItems().get(0).getOrder());
        assertEquals(Integer.valueOf(2), item.getChildItems().get(1).getOrder());
    }

    /**
     * @see JPADAO#addCMSNavigationItem(CMSNavigationItem)
     * @verifies add item and child items correctly
     */
    @Test
    void addCMSNavigationItem_shouldAddItemAndChildItemsCorrectly() throws Exception {
        assertEquals(2, DataManager.getInstance().getDao().getAllTopCMSNavigationItems().size());
        CMSNavigationItem item = new CMSNavigationItem();
        item.setItemLabel("new item");
        item.setPageUrl("url");
        item.setOrder(3);
        CMSNavigationItem childItem = new CMSNavigationItem();
        childItem.setItemLabel("child item");
        childItem.setPageUrl("child url");
        childItem.setParentItem(item); // this also adds the child item to the parent
        childItem.setOrder(1);

        assertNotNull(DataManager.getInstance().getDao().addCMSNavigationItem(item));
        assertEquals(3, DataManager.getInstance().getDao().getAllTopCMSNavigationItems().size());
        assertNotNull(item.getId());
        assertNotNull(childItem.getId());

        CMSNavigationItem item2 = DataManager.getInstance().getDao().getCMSNavigationItem(item.getId());
        assertNotNull(item2);
        assertEquals(item.getId(), item2.getId());
        assertEquals(item.getChildItems().size(), item2.getChildItems().size());
        assertEquals(childItem.getId(), item2.getChildItems().get(0).getId());
    }

    /**
     * @see JPADAO#updateCMSNavigationItem(CMSNavigationItem)
     * @verifies update item and child items correctly
     */
    @Test
    void updateCMSNavigationItem_shouldUpdateItemAndChildItemsCorrectly() throws Exception {
        assertEquals(2, DataManager.getInstance().getDao().getAllTopCMSNavigationItems().size());
        CMSNavigationItem item = DataManager.getInstance().getDao().getCMSNavigationItem(1);
        assertNotNull(item);
        item.setPageUrl("new url");
        item.getChildItems().get(0).setPageUrl("new child url");

        assertNotNull(DataManager.getInstance().getDao().updateCMSNavigationItem(item));
        assertEquals(2, DataManager.getInstance().getDao().getAllTopCMSNavigationItems().size());

        CMSNavigationItem item2 = DataManager.getInstance().getDao().getCMSNavigationItem(item.getId());
        assertNotNull(item2);
        assertEquals(item.getChildItems().size(), item2.getChildItems().size());
        assertEquals(item.getPageUrl(), item2.getPageUrl());
        assertEquals(item.getChildItems().get(0).getPageUrl(), item2.getChildItems().get(0).getPageUrl());
    }

    /**
     * @see JPADAO#deleteCMSNavigationItem(CMSNavigationItem)
     * @verifies delete item and child items correctly
     */
    @Test
    void deleteCMSNavigationItem_shouldDeleteItemAndChildItemsCorrectly() throws Exception {
        assertEquals(2, DataManager.getInstance().getDao().getAllTopCMSNavigationItems().size());
        CMSNavigationItem item = DataManager.getInstance().getDao().getCMSNavigationItem(1);
        assertNotNull(item);
        assertTrue(DataManager.getInstance().getDao().deleteCMSNavigationItem(item));
        assertEquals(1, DataManager.getInstance().getDao().getAllTopCMSNavigationItems().size());
        assertNull(DataManager.getInstance().getDao().getCMSNavigationItem(1));
        assertNull(DataManager.getInstance().getDao().getCMSNavigationItem(2));
        assertNull(DataManager.getInstance().getDao().getCMSNavigationItem(3));
    }

    /*
     * Unused since the tested behaviour (licence entity ids being bein immediately visible in owning user group)
     * Is no longer supported because of transaction-scoped EntityManagers; and the purpose of this behaviour is unclear
     */
    //
    //    /**
    //     * @see JPADAO#updateUserGroup(UserGroup)
    //     * @verifies set id on new license
    //     */
    //    @Test
    //    void updateUserGroup_shouldSetIdOnNewLicense() throws Exception {
    //        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(1);
    //        assertNotNull(userGroup);
    //        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(1);
    //        assertNotNull(licenseType);
    //        License license = new License();
    //        license.setDescription("xxx");
    //        license.setLicenseType(licenseType);
    //        userGroup.addLicense(license);
    //        assertTrue(DataManager.getInstance().getDao().updateUserGroup(userGroup));
    //        boolean licenseFound = false;
    //        for (License l : userGroup.getLicenses()) {
    //            if ("xxx".equals(l.getDescription())) {
    //                licenseFound = true;
    //                assertNotNull(l.getId());
    //            }
    //        }
    //        assertTrue(licenseFound);
    //    }

    /**
     * @see JPADAO#getUserCount()
     * @verifies return correct count
     */
    @Test
    void getUserCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(3L, DataManager.getInstance().getDao().getUserCount(null));
    }

    /**
     * Should return 2 results: user1 by its name and user 2 by its user group
     *
     * @see JPADAO#getUserCount(Map)
     * @verifies filter correctly
     */
    @Test
    void getUserCount_shouldFilterCorrectly() throws Exception {
        Map<String, String> filters = new HashMap<>();
        filters.put("filter", "1");
        assertEquals(2L, DataManager.getInstance().getDao().getUserCount(filters));
    }

    /**
     * @see JPADAO#getIpRangeCount()
     * @verifies return correct count
     */
    @Test
    void getIpRangeCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(2L, DataManager.getInstance().getDao().getIpRangeCount(null));
    }

    /**
     * @see JPADAO#getLicenseTypeCount()
     * @verifies return correct count
     */
    @Test
    void getLicenseTypeCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(NUM_LICENSE_TYPES - 1, DataManager.getInstance().getDao().getLicenseTypeCount(null));
    }

    /**
     * @see JPADAO#getRoleCount()
     * @verifies return correct count
     */
    @Test
    void getRoleCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(2L, DataManager.getInstance().getDao().getRoleCount(null));
    }

    /**
     * @see JPADAO#getUserGroupCount()
     * @verifies return correct count
     */
    @Test
    void getUserGroupCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(3L, DataManager.getInstance().getDao().getUserGroupCount(null));
    }

    /**
     * @see JPADAO#getUploadJobsForCreatorId(Long)
     * @verifies return rows in correct order
     */
    @Test
    void getUploadJobsForCreatorId_shouldReturnRowsInCorrectOrder() throws Exception {
        List<UploadJob> result = DataManager.getInstance().getDao().getUploadJobsForCreatorId(1L);
        assertEquals(2, result.size());
        assertEquals(Long.valueOf(2), result.get(0).getId());
        assertEquals(Long.valueOf(1), result.get(1).getId());
    }

    /**
     * @see JPADAO#getUploadJobsWithStatus(JobStatus)
     * @verifies return rows with given status
     */
    @Test
    void getUploadJobsWithStatus_shouldReturnRowsWithGivenStatus() throws Exception {
        List<UploadJob> result = DataManager.getInstance().getDao().getUploadJobsWithStatus(JobStatus.WAITING);
        assertEquals(1, result.size());
        assertEquals(Long.valueOf(1), result.get(0).getId());
    }

    /**
     * @see JPADAO#getUploadJobsForCreatorId(Long)
     * @verifies return empty list if creatorId null
     */
    @Test
    void getUploadJobsForCreatorId_shouldReturnEmptyListIfCreatorIdNull() throws Exception {
        List<UploadJob> result = DataManager.getInstance().getDao().getUploadJobsForCreatorId(null);
        assertTrue(result.isEmpty());
    }

    /**
     * @verifies return correct count
     */
    @Test
    void getCMSPagesCount_shouldReturnCorrectCount() throws Exception {
        long numPages = DataManager.getInstance().getDao().getCMSPageCount(Collections.emptyMap(), null, null, null);
        assertEquals(3, numPages);
    }

    /**
     * @verifies return correct result
     */
    @Test
    void getStaticPageForCMSPage_shouldReturnCorrectResult() throws Exception {
        List<CMSPage> cmsPages = DataManager.getInstance().getDao().getAllCMSPages();
        for (CMSPage page : cmsPages) {
            Optional<CMSStaticPage> staticPage = DataManager.getInstance().getDao().getStaticPageForCMSPage(page).stream().findFirst();
            if (page.getId().equals(1l)) {
                assertTrue(staticPage.isPresent());
                assertEquals("index", staticPage.get().getPageName());
                assertEquals(page, staticPage.get().getCmsPage());
            } else {
                assertFalse(staticPage.isPresent());
            }
        }
    }

    /**
     * @verifies return expected value for given input
     * @see JPADAO#createCMSPageFilter
     */
    @Test
    void createCMSPageFilter_shouldReturnExpectedValueForGivenInput() throws AccessDeniedException {

        List<String> categories = Arrays.asList(new String[] { "c1", "c2", "c3" });
        List<String> subThemes = Arrays.asList(new String[] { "s1" });
        List<Long> templates = Arrays.asList(new Long[] { 1l, 2l });

        Map<String, Object> params = new HashMap<>();

        String query = JPADAO.createCMSPageFilter(params, "p", templates, subThemes, categories);

        String shouldQuery = "(:tpl1 = p.templateId OR :tpl2 = p.templateId) AND (:thm1 = p.subTheme) AND "
                + "(:cat1 IN (SELECT c.id FROM p.categories c) OR :cat2 IN (SELECT c.id FROM p.categories c) OR :cat3 IN (SELECT c.id FROM p.categories c))";
        assertEquals(shouldQuery, query);

        assertEquals("c1", params.get("cat1"));
        assertEquals("c2", params.get("cat2"));
        assertEquals("c3", params.get("cat3"));
        assertEquals("s1", params.get("thm1"));
        assertEquals(1l, params.get("tpl1"));
        assertEquals(2l, params.get("tpl2"));

    }

    /**
     * @verifies build query with subtheme and categories
     * @see JPADAO#createCMSPageFilter(Map<String, Object>, String, List<Long>, List<String>, List<String>)
     */
    @Test
    void createCMSPageFilter_shouldBuildQueryWithSubthemeAndCategories() throws AccessDeniedException {

        List<String> categories = Arrays.asList(new String[] { "c1", "c2", "c3" });
        List<String> subThemes = Arrays.asList(new String[] { "s1" });

        Map<String, Object> params = new HashMap<>();

        String query = JPADAO.createCMSPageFilter(params, "p", null, subThemes, categories);

        String shouldQuery = "(:thm1 = p.subTheme) AND "
                + "(:cat1 IN (SELECT c.id FROM p.categories c) OR :cat2 IN (SELECT c.id FROM p.categories c) OR :cat3 IN (SELECT c.id FROM p.categories c))";
        assertEquals(shouldQuery, query);

        assertEquals("c1", params.get("cat1"));
        assertEquals("c2", params.get("cat2"));
        assertEquals("c3", params.get("cat3"));
        assertEquals("s1", params.get("thm1"));
    }

    /**
     * @verifies build query with templates only
     * @see JPADAO#createCMSPageFilter(Map<String, Object>, String, List<Long>, List<String>, List<String>)
     */
    @Test
    void createCMSPageFilter_shouldBuildQueryWithTemplatesOnly() throws AccessDeniedException {

        List<Long> templates = Arrays.asList(new Long[] { 1l, 2l });

        Map<String, Object> params = new HashMap<>();

        String query = JPADAO.createCMSPageFilter(params, "p", templates, null, null);

        String shouldQuery = "(:tpl1 = p.templateId OR :tpl2 = p.templateId)";
        assertEquals(shouldQuery, query);

        assertEquals(1l, params.get("tpl1"));
        assertEquals(2l, params.get("tpl2"));
    }

    /**
     * @see JPADAO#getAllCampaigns()
     * @verifies return all campaigns
     */
    @Test
    void getAllCampaigns_shouldReturnAllCampaigns() throws Exception {
        assertEquals(3, DataManager.getInstance().getDao().getAllCampaigns().size());
    }

    /**
     * @see JPADAO#deleteCampaign(Campaign)
     * @verifies delete campaign and its record statistics
     */
    @Test
    void deleteCampaign_shouldDeleteCampaignAndItsRecordStatistics() throws Exception {
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
        assertNotNull(campaign);
        assertFalse(campaign.getStatistics().isEmpty());

        assertTrue(DataManager.getInstance().getDao().deleteCampaign(campaign));

        assertNull(DataManager.getInstance().getDao().getCampaign(1L));
    }

    /**
     * Regression test for a production bug: a second cs_campaign_record_statistics row sharing the same
     * (owner_id, pi) as an existing one is silently dropped from the {@code statistics} Map when the
     * Campaign is loaded (Map semantics: last one wins on the "pi" key), so it used to be invisible to JPA's
     * object-graph cascade and block the FK constraint when the campaign row itself was deleted.
     * {@link JPADAO#deleteCampaign(Campaign)} now deletes the whole record-statistics subtree explicitly,
     * so it must succeed even in the presence of such a duplicate row.
     */
    @Test
    void deleteCampaign_shouldDeleteDuplicatePiStatisticRow() throws Exception {
        jakarta.persistence.EntityManagerFactory emf = io.goobi.viewer.dao.impl.TestEntityManagerFactoryHolder.get();
        jakarta.persistence.EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            em.createNativeQuery(
                    "INSERT INTO cs_campaign_record_statistics (owner_id, pi, status, date_created) VALUES (1, 'PI_1', 'FINISHED', '2019-08-30 00:00:00')")
                    .executeUpdate();
            em.getTransaction().commit();
        } finally {
            em.close();
        }

        Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
        assertNotNull(campaign);
        // Only one entry for PI_1 is visible via the Map, even though two rows now exist in the DB
        assertNotNull(campaign.getStatistics().get("PI_1"));

        assertTrue(DataManager.getInstance().getDao().deleteCampaign(campaign));
        assertNull(DataManager.getInstance().getDao().getCampaign(1L));
    }

    /**
     * @see JPADAO#getCampaigns(int,int,String,boolean,Map)
     * @verifies filter campaigns correctly
     */
    @Test
    void getCampaigns_shouldFilterCampaignsCorrectly() throws Exception {
        assertEquals(3, DataManager.getInstance().getDao().getCampaigns(0, 10, null, false, null).size());
        assertEquals(2,
                DataManager.getInstance().getDao().getCampaigns(0, 10, null, false, Collections.singletonMap("visibility", "PUBLIC")).size());
    }

    /**
     * @see JPADAO#getCampaignCount(Map)
     * @verifies count correctly
     */
    @Test
    void getCampaignCount_shouldCountCorrectly() throws Exception {
        assertEquals(3, DataManager.getInstance().getDao().getCampaignCount(null));
        assertEquals(2, DataManager.getInstance().getDao().getCampaignCount(Collections.singletonMap("visibility", "PUBLIC")));
    }

    /**
     * @verifies return correct campaign
     */
    @Test
    void getCampaign_shouldReturnCorrectCampaign() throws Exception {
        {
            Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
            assertNotNull(campaign);
            campaign.setSelectedLocale(Locale.ENGLISH);
            assertEquals(Long.valueOf(1), campaign.getId());
            assertEquals(CampaignVisibility.PUBLIC, campaign.getVisibility());
            assertEquals(StatisticMode.RECORD, campaign.getStatisticMode());
            assertEquals("+DC:varia", campaign.getSolrQuery());
            assertEquals("English title", campaign.getTitle());

            assertEquals(2, campaign.getQuestions().size());
            assertEquals("English text", campaign.getQuestions().get(0).getText().getText(Locale.ENGLISH));

            assertEquals(4, campaign.getStatistics().size());
            assertNotNull(campaign.getStatistics().get("PI_1"));
            assertNotNull(campaign.getStatistics().get("PI_2"));
            assertNotNull(campaign.getStatistics().get("PI_3"));
            assertNotNull(campaign.getStatistics().get("PI_4"));
        }
        {
            Campaign campaign = DataManager.getInstance().getDao().getCampaign(3L);
            assertNotNull(campaign);
            campaign.setSelectedLocale(Locale.ENGLISH);
            assertEquals(Long.valueOf(3), campaign.getId());
            assertEquals(CampaignVisibility.PUBLIC, campaign.getVisibility());
            assertEquals("+PI:PI_5", campaign.getSolrQuery());

            assertEquals(1, campaign.getStatistics().size());
            CampaignRecordStatistic recordStatistic = campaign.getStatistics().get("PI_5");
            assertNotNull(recordStatistic);
            assertEquals(StatisticMode.PAGE, campaign.getStatisticMode());
            assertEquals(2, recordStatistic.getPageStatistics().size());
            assertEquals(Integer.valueOf(1), recordStatistic.getPageStatistics().get("PI_5_1").getPage());
            assertEquals("PI_5", recordStatistic.getPageStatistics().get("PI_5_1").getPi());
        }
    }

    /**
     * @verifies load campaign with log message
     * @see JPADAO#getCampaign
     */
    @Test
    void getCampaign_shouldLoadCampaignWithLogMessage() throws Exception {
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
        assertNotNull(campaign);
        assertEquals(1, campaign.getLogMessages().size());

        CampaignLogMessage message = campaign.getLogMessages().get(0);
        assertEquals("Eine Nachricht im Log", message.getMessage());
        assertEquals(Long.valueOf(1), message.getCreatorId());
        assertEquals("PI_1", message.getPi());
        assertEquals(campaign, message.getCampaign());
    }

    /**
     * @verifies persist changed title
     */
    @Test
    void updateCampaign_shouldPersistChangedTitle() throws DAOException {
        Campaign campaign = new Campaign();
        campaign.setTitle("Test titel");
        campaign.setId(2L);
        campaign.setSolrQuery("*:*");
        campaign.setDateCreated(DateTools.now());

        assertNotNull(DataManager.getInstance().getDao().updateCampaign(campaign));
        campaign = DataManager.getInstance().getDao().getCampaign(2L);
        assertEquals("Test titel", campaign.getTitle());
    }

    /**
     * @verifies persist log message after update
     */
    @Test
    void updateCampaign_shouldPersistLogMessageAfterUpdate() throws Exception {
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(2L);
        assertNotNull(campaign);

        LogMessage message = new LogMessage("Test", 1l, DateTools.now(), null);
        campaign.addLogMessage(message, "PI_10");
        assertEquals("Test", campaign.getLogMessages().get(0).getMessage());

        DataManager.getInstance().getDao().updateCampaign(campaign);
        campaign = DataManager.getInstance().getDao().getCampaign(2L);
        assertEquals("Test", campaign.getLogMessages().get(0).getMessage());

    }

    /**
     * @see JPADAO#getQuestion(Long)
     * @verifies return correct row
     */
    @Test
    void getQuestion_shouldReturnCorrectRow() throws Exception {
        Question q = DataManager.getInstance().getDao().getQuestion(1L);
        assertNotNull(q);
        assertEquals(Long.valueOf(1), q.getId());
        assertEquals(Long.valueOf(1), q.getOwner().getId());
        assertEquals("English text", q.getText().getText(Locale.ENGLISH));
        assertEquals(QuestionType.PLAINTEXT, q.getQuestionType());
        assertEquals(TargetSelector.RECTANGLE, q.getTargetSelector());
        assertEquals(0, q.getTargetFrequency());
    }

    /**
     * @see JPADAO#getCampaignStatisticsForRecord(String,CrowdsourcingStatus)
     * @verifies return correct rows
     */
    @Test
    void getCampaignStatisticsForRecord_shouldReturnCorrectRows() throws Exception {
        assertEquals(1, DataManager.getInstance().getDao().getCampaignStatisticsForRecord("PI_1", CrowdsourcingStatus.FINISHED).size());
    }

    /**
     * @see JPADAO#getAllAnnotations(String,boolean)
     * @verifies return annotations in ascending and descending id order based on sort flag
     */
    @Test
    void getAllAnnotations_shouldReturnAnnotationsInAscendingAndDescendingIdOrderBasedOnSortFlag() throws Exception {
        {
            List<CrowdsourcingAnnotation> result = DataManager.getInstance().getDao().getAllAnnotations("id", false);
            assertEquals(5, result.size());
            assertEquals(Long.valueOf(1), result.get(0).getId());
            assertEquals(Long.valueOf(2), result.get(1).getId());
            assertEquals(Long.valueOf(3), result.get(2).getId());
            assertEquals(Long.valueOf(4), result.get(3).getId());
            assertEquals(Long.valueOf(5), result.get(4).getId());
        }
        {
            List<CrowdsourcingAnnotation> result = DataManager.getInstance().getDao().getAllAnnotations("id", true);
            assertEquals(5, result.size());
            assertEquals(Long.valueOf(5), result.get(0).getId());
            assertEquals(Long.valueOf(4), result.get(1).getId());
            assertEquals(Long.valueOf(3), result.get(2).getId());
            assertEquals(Long.valueOf(2), result.get(3).getId());
            assertEquals(Long.valueOf(1), result.get(4).getId());
        }
    }

    /**
     * @see JPADAO#getAllAnnotations(String,boolean)
     * @verifies throw IllegalArgumentException if sortField unknown
     */
    @Test
    void getAllAnnotations_shouldThrowIllegalArgumentExceptionIfSortFieldUnknown() throws Exception {
        IDAO dao = DataManager.getInstance().getDao();
        Assertions.assertThrows(IllegalArgumentException.class, () -> dao.getAllAnnotations("foo", false));
    }

    /**
     * @see JPADAO#getAnnotation(Long)
     * @verifies return correct row
     */
    @Test
    void getAnnotation_shouldReturnCorrectRow() throws Exception {
        CrowdsourcingAnnotation annotation = DataManager.getInstance().getDao().getAnnotation(1L);
        assertNotNull(annotation);
        assertEquals(Long.valueOf(1), annotation.getId());
    }

    /**
     * @see JPADAO#getAnnotationsForCampaign(Campaign)
     * @verifies return correct rows
     */
    @Test
    void getAnnotationsForCampaign_shouldReturnCorrectRows() throws Exception {
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
        assertNotNull(campaign);

        List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForCampaign(campaign);
        assertEquals(3, annotations.size());
        assertEquals(Long.valueOf(1), annotations.get(0).getId());
        assertEquals(Long.valueOf(2), annotations.get(1).getId());
        assertEquals(Long.valueOf(3), annotations.get(2).getId());
    }

    /**
     * @see JPADAO#getAnnotationsForWork(String)
     * @verifies return correct rows
     */
    @Test
    void getAnnotationsForWork_shouldReturnCorrectRows() throws Exception {
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
        assertNotNull(campaign);

        List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForWork("PI_1");
        assertEquals(3, annotations.size());
        assertEquals(Long.valueOf(1), annotations.get(0).getId());
        assertEquals(Long.valueOf(3), annotations.get(1).getId());
        assertEquals(Long.valueOf(4), annotations.get(2).getId());
    }

    /**
     * @see JPADAO#getAnnotationCountForTarget(String,Integer)
     * @verifies return correct count
     */
    @Test
    void getAnnotationCountForTarget_shouldReturnCorrectCount() throws Exception {
        assertEquals(1, DataManager.getInstance().getDao().getAnnotationCountForTarget("PI_1", 1));
        assertEquals(2, DataManager.getInstance().getDao().getAnnotationCountForTarget("PI_1", null));
    }

    /**
     * @see JPADAO#getAnnotationsForTarget(String,Integer)
     * @verifies return correct rows
     */
    @Test
    void getAnnotationsForTarget_shouldReturnCorrectRows() throws Exception {
        {
            List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForTarget("PI_1", 1);
            assertEquals(1, annotations.size());
            assertEquals(Long.valueOf(1), annotations.get(0).getId());
        }
        {
            List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForTarget("PI_1", null);
            assertEquals(2, annotations.size());
            assertEquals(Long.valueOf(3), annotations.get(0).getId());
            assertEquals(Long.valueOf(4), annotations.get(1).getId());
        }
    }

    /**
     * @see JPADAO#getAnnotationsForCampaignAndTarget(Campaign,String,Integer)
     * @verifies return correct rows
     */
    @Test
    void getAnnotationsForCampaignAndTarget_shouldReturnCorrectRows() throws Exception {
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
        assertNotNull(campaign);

        {
            List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForCampaignAndTarget(campaign, "PI_1", 1);
            assertEquals(1, annotations.size());
            assertEquals(Long.valueOf(1), annotations.get(0).getId());
        }
        {
            List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForCampaignAndTarget(campaign, "PI_1", null);
            assertEquals(1, annotations.size());
            assertEquals(Long.valueOf(3), annotations.get(0).getId());
        }
        {
            List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForCampaignAndTarget(campaign, "PI_2", 6);
            assertEquals(1, annotations.size());
            assertEquals(Long.valueOf(2), annotations.get(0).getId());
        }
    }

    /**
     * @see JPADAO#getAnnotationsForCampaignAndWork(Campaign,String)
     * @verifies return correct rows
     */
    @Test
    void getAnnotationsForCampaignAndWork_shouldReturnCorrectRows() throws Exception {
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
        assertNotNull(campaign);

        {
            List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForCampaignAndWork(campaign, "PI_1");
            assertEquals(2, annotations.size());
            assertEquals(Long.valueOf(1), annotations.get(0).getId());
            assertEquals(Long.valueOf(3), annotations.get(1).getId());
        }
    }

    /**
     * @see JPADAO#getAnnotationsForUserId(Long)
     * @verifies return correct rows
     */
    @Test
    void getAnnotationsForUserId_shouldReturnCorrectRows() throws Exception {
        List<CrowdsourcingAnnotation> result = DataManager.getInstance().getDao().getAnnotationsForUserId(1L, null, "id", true);
        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals(Long.valueOf(2), result.get(0).getId());
        assertEquals(Long.valueOf(1), result.get(1).getId());
    }

    /**
     * @see JPADAO#getAnnotationsForUserId(Long,Integer,String,boolean)
     * @verifies throw IllegalArgumentException if sortField unknown
     */
    @Test
    void getAnnotationsForUserId_shouldThrowIllegalArgumentExceptionIfSortFieldUnknown() throws Exception {
        IDAO dao = DataManager.getInstance().getDao();
        Assertions.assertThrows(IllegalArgumentException.class, () -> dao.getAnnotationsForUserId(1L, null, "foo", false));
    }

    /**
     * @see JPADAO#getAnnotationCount(Map)
     * @verifies return correct count
     */
    @Test
    void getAnnotationCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(5, DataManager.getInstance().getDao().getAnnotationCount(null));
        assertEquals(3, DataManager.getInstance().getDao().getAnnotationCount(Collections.singletonMap("targetPI", "PI_1")));
    }

    /**
     * @see JPADAO#getAnnotations(int,int,String,boolean,Map)
     * @verifies return correct rows
     */
    @Test
    void getAnnotations_shouldReturnCorrectRows() throws Exception {
        assertEquals(5, DataManager.getInstance().getDao().getAnnotations(0, 10, null, false, null).size());
        assertEquals(2,
                DataManager.getInstance().getDao().getAnnotations(0, 10, null, false, Collections.singletonMap("targetPI", "PI_2")).size());
    }

    /**
     * @see JPADAO#getAnnotations(int,int,String,boolean,Map)
     * @verifies return only annotations whose campaign name matches the filter value
     */
    @Test
    void getAnnotations_shouldReturnOnlyAnnotationsWhoseCampaignNameMatchesTheFilterValue() throws Exception {
        List<CrowdsourcingAnnotation> result =
                DataManager.getInstance().getDao().getAnnotations(0, 10, null, false, Collections.singletonMap("campaign", "english"));
        assertEquals(3, result.size());
    }

    /**
     * @verifies return collection with 2 elements
     * @see JPADAO#getAllGeoMaps
     */
    @Test
    void getAllGeoMaps_shouldReturnCollectionWith2Elements() throws DAOException {
        List<GeoMap> maps = DataManager.getInstance().getDao().getAllGeoMaps();
        assertEquals(2, maps.size());
    }

    /**
     * @verifies return collection with 2 elements
     * @see JPADAO#getPagesUsingMap
     */
    @Test
    void getPagesUsingMap_shouldReturnCollectionWith2Elements() throws DAOException {

        GeoMap map1 = DataManager.getInstance().getDao().getGeoMap(1l);
        GeoMap map2 = DataManager.getInstance().getDao().getGeoMap(2l);

        List<CMSPage> embedMap1 = DataManager.getInstance().getDao().getPagesUsingMap(map1);
        List<CMSPage> embedMap2 = DataManager.getInstance().getDao().getPagesUsingMap(map2);

        assertEquals(2, embedMap1.size());
        assertEquals(0, embedMap2.size());

    }

    /**
     * @verifies update translations
     * @see JPADAO#getGeoMap
     */
    @Test
    void getGeoMap_shouldUpdateTranslations() throws Exception {
        String newVal = "Kartenbeschreibung 2";
        GeoMap map1 = DataManager.getInstance().getDao().getGeoMap(1l);
        assertEquals("Kartenbeschreibung 1", map1.getDescription("de").getTranslationValue());
        map1.getDescription("de").setTranslationValue(newVal);
        assertEquals(newVal, map1.getDescription("de").getTranslationValue());

        DataManager.getInstance().getDao().updateGeoMap(map1);
        map1 = DataManager.getInstance().getDao().getAllGeoMaps().stream().filter(map -> map.getId() == 1l).findAny().orElse(null);
        assertEquals(newVal, map1.getDescription("de").getTranslationValue());
    }

    /**
     * @see JPADAO#deleteCampaignStatisticsForUser(User)
     * @verifies remove user from all annotator and reviewer lists across campaign statistics
     */
    @Test
    void deleteCampaignStatisticsForUser_shouldRemoveUserFromAllAnnotatorAndReviewerListsAcrossCampaignStatistics() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        {
            Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
            assertNotNull(campaign);
            assertNotNull(campaign.getStatistics().get("PI_1"));
            assertNotNull(campaign.getStatistics().get("PI_2"));
            assertNotNull(campaign.getStatistics().get("PI_3"));
            assertNotNull(campaign.getStatistics().get("PI_4"));
            assertTrue(campaign.getStatistics().get("PI_1").getAnnotators().contains(user));
            assertTrue(campaign.getStatistics().get("PI_2").getAnnotators().contains(user));
            assertTrue(campaign.getStatistics().get("PI_3").getReviewers().contains(user));
            assertTrue(campaign.getStatistics().get("PI_4").getReviewers().contains(user));
        }

        int rows = DataManager.getInstance().getDao().deleteCampaignStatisticsForUser(user);
        assertEquals(6, rows);
        {
            Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
            assertNotNull(campaign);
            assertNotNull(campaign.getStatistics().get("PI_1"));
            assertNotNull(campaign.getStatistics().get("PI_2"));
            assertNotNull(campaign.getStatistics().get("PI_3"));
            assertNotNull(campaign.getStatistics().get("PI_4"));
            // User should no longer be among the reviewers
            assertFalse(campaign.getStatistics().get("PI_1").getAnnotators().contains(user));
            assertFalse(campaign.getStatistics().get("PI_2").getAnnotators().contains(user));
            assertFalse(campaign.getStatistics().get("PI_3").getReviewers().contains(user));
            assertFalse(campaign.getStatistics().get("PI_4").getReviewers().contains(user));
        }
    }

    /**
     * @see JPADAO#changeCampaignStatisticContributors(User,User)
     * @verifies replace source user with target user in all annotator and reviewer lists
     */
    @Test
    void changeCampaignStatisticContributors_shouldReplaceSourceUserWithTargetUserInAllAnnotatorAndReviewerLists() throws Exception {
        User fromUser = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(fromUser);
        User toUser = DataManager.getInstance().getDao().getUser(3);
        assertNotNull(toUser);
        {
            Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
            assertNotNull(campaign);
            assertNotNull(campaign.getStatistics().get("PI_1"));
            assertNotNull(campaign.getStatistics().get("PI_2"));
            assertNotNull(campaign.getStatistics().get("PI_3"));
            assertNotNull(campaign.getStatistics().get("PI_4"));
            assertTrue(campaign.getStatistics().get("PI_1").getAnnotators().contains(fromUser));
            assertTrue(campaign.getStatistics().get("PI_2").getAnnotators().contains(fromUser));
            assertTrue(campaign.getStatistics().get("PI_3").getReviewers().contains(fromUser));
            assertTrue(campaign.getStatistics().get("PI_4").getReviewers().contains(fromUser));
            assertFalse(campaign.getStatistics().get("PI_1").getAnnotators().contains(toUser));
            assertFalse(campaign.getStatistics().get("PI_2").getAnnotators().contains(toUser));
            assertFalse(campaign.getStatistics().get("PI_3").getReviewers().contains(toUser));
            assertFalse(campaign.getStatistics().get("PI_4").getReviewers().contains(toUser));
        }

        int rows = DataManager.getInstance().getDao().changeCampaignStatisticContributors(fromUser, toUser);
        assertEquals(6, rows);
        {
            Campaign campaign = DataManager.getInstance().getDao().getCampaign(1L);
            assertNotNull(campaign);
            assertNotNull(campaign.getStatistics().get("PI_1"));
            assertNotNull(campaign.getStatistics().get("PI_2"));
            assertNotNull(campaign.getStatistics().get("PI_3"));
            assertNotNull(campaign.getStatistics().get("PI_4"));
            // Only toUser should be among the reviewers
            assertFalse(campaign.getStatistics().get("PI_1").getAnnotators().contains(fromUser));
            assertFalse(campaign.getStatistics().get("PI_2").getAnnotators().contains(fromUser));
            assertFalse(campaign.getStatistics().get("PI_3").getReviewers().contains(fromUser));
            assertFalse(campaign.getStatistics().get("PI_4").getReviewers().contains(fromUser));
            assertTrue(campaign.getStatistics().get("PI_1").getAnnotators().contains(toUser));
            assertTrue(campaign.getStatistics().get("PI_2").getAnnotators().contains(toUser));
            assertTrue(campaign.getStatistics().get("PI_3").getReviewers().contains(toUser));
            assertTrue(campaign.getStatistics().get("PI_4").getReviewers().contains(toUser));
        }
    }

    /**
     * @see JPADAO#getUserByNickname(String)
     * @verifies return null if nickname empty
     */
    @Test
    void getUserByNickname_shouldReturnNullIfNicknameEmpty() throws Exception {
        assertNull(DataManager.getInstance().getDao().getUserByNickname(""));
    }

    /**
     * @see JPADAO#getCountPagesUsingCategory(CMSCategory)
     * @verifies return correct value
     */
    @Test
    void getCountPagesUsingCategory_shouldReturnCorrectValue() throws Exception {
        CMSCategory cat = DataManager.getInstance().getDao().getCategory(4L);
        assertNotNull(cat);
        assertEquals(2, DataManager.getInstance().getDao().getCountPagesUsingCategory(cat));
    }

    /**
     * @see JPADAO#getCountMediaItemsUsingCategory(CMSCategory)
     * @verifies return correct value
     */
    @Test
    void getCountMediaItemsUsingCategory_shouldReturnCorrectValue() throws Exception {
        CMSCategory cat = DataManager.getInstance().getDao().getCategory(1L);
        assertNotNull(cat);
        assertEquals(3, DataManager.getInstance().getDao().getCountMediaItemsUsingCategory(cat));
    }

    /**
     * @see JPADAO#createFilterQuery(String,Map,Map)
     * @verifies build multikey filter query correctly
     */
    @Test
    void createFilterQuery_shouldBuildMultikeyFilterQueryCorrectly() {
        Map<String, String> filters = Collections.singletonMap("a-a_b-b_c-c_d-d", "bar");
        Map<String, String> params = new HashMap<>();

        assertEquals(
                "STATIC:query AND ( ( UPPER(a.a.a) LIKE :aabbccdd OR UPPER(a.b.b) LIKE :aabbccdd OR UPPER(a.c.c) LIKE :aabbccdd OR UPPER(a.d.d) LIKE :aabbccdd ) ",
                JPADAO.createFilterQuery("STATIC:query", filters, params));
    }

    /**
     * @verifies generate correct joins for two joined tables
     * @see JPADAO#createFilterQuery2
     */
    @Test
    void createFilterQuery2_shouldGenerateCorrectJoinsForTwoJoinedTables() {
        Map<String, String> filters = Collections.singletonMap("b-B_c-C", "bar");
        Map<String, Object> params = new HashMap<>();

        String expectedFilterString = " LEFT JOIN a.b b LEFT JOIN a.c c WHERE (UPPER(b.B) LIKE :bBcC OR UPPER(c.C) LIKE :bBcC)";
        String filterString = JPADAO.createFilterQuery2("", filters, params);

        assertEquals(expectedFilterString, filterString);
        assertEquals("%BAR%", params.get("bBcC"));
    }

    /**
     * @verifies generate correct join for one joined table and one direct field
     * @see JPADAO#createFilterQuery2
     */
    @Test
    void createFilterQuery2_shouldGenerateCorrectJoinForOneJoinedTableAndOneDirectField() {
        Map<String, String> filters = Collections.singletonMap("B_c-C", "bar");
        Map<String, Object> params = new HashMap<>();

        String expectedFilterString = " LEFT JOIN a.c b WHERE (UPPER(a.B) LIKE :BcC OR UPPER(b.C) LIKE :BcC)";
        String filterString = JPADAO.createFilterQuery2("", filters, params);

        assertEquals(expectedFilterString, filterString);
        assertEquals("%BAR%", params.get("BcC"));
    }

    /**
     * @verifies return non null result
     * @see JPADAO#getTermsOfUse
     */
    @Test
    void getTermsOfUse_shouldReturnNonNullResult() throws DAOException {
        TermsOfUse tou = DataManager.getInstance().getDao().getTermsOfUse();
        assertNotNull(tou);
    }

    /**
     * @verifies return the persisted entity
     * @see JPADAO#saveTermsOfUse(TermsOfUse)
     */
    @Test
    void saveTermsOfUse_shouldReturnThePersistedEntity() throws DAOException {
        TermsOfUse tou = new TermsOfUse();
        tou.setActive(true);

        TermsOfUse saved = DataManager.getInstance().getDao().saveTermsOfUse(tou);
        assertNotNull(saved);
        assertTrue(saved.isActive());
    }

    /**
     * @verifies persist active flag and translations
     * @see JPADAO#saveTermsOfUse(TermsOfUse)
     */
    @Test
    void saveTermsOfUse_shouldPersistActiveFlagAndTranslations() throws DAOException {
        TermsOfUse tou = new TermsOfUse();
        tou.setActive(true);
        DataManager.getInstance().getDao().saveTermsOfUse(tou);

        tou = DataManager.getInstance().getDao().getTermsOfUse();
        assertTrue(tou.isActive());
        tou.setTitle("en", "English Title");
        tou.setTitle("de", "German Title");
        tou.setDescription("en", "English description");
        tou.setDescription("de", "German description");

        DataManager.getInstance().getDao().saveTermsOfUse(tou);
        tou = DataManager.getInstance().getDao().getTermsOfUse();
        assertEquals("English Title", tou.getTitle("en").getTranslationValue());
        assertEquals("German Title", tou.getTitle("de").getTranslationValue());
        assertEquals("German description", tou.getDescription("de").getTranslationValue());
        assertEquals("English description", tou.getDescription("en").getTranslationValue());

    }

    /**
     * @verifies return true for given input
     * @see JPADAO#resetUserAgreementsToTermsOfUse
     */
    @Test
    void resetUserAgreementsToTermsOfUse_shouldReturnTrueForGivenInput() throws DAOException {

        //initially noone has agreed
        List<User> users = DataManager.getInstance().getDao().getAllUsers(true);
        assertTrue(users.stream().allMatch(u -> !u.isAgreedToTermsOfUse()));

        //now all agree
        for (User user : users) {
            user.setAgreedToTermsOfUse(true);
            DataManager.getInstance().getDao().updateUser(user);
        }

        //now all should have agreed
        users = DataManager.getInstance().getDao().getAllUsers(true);
        assertTrue(users.stream().allMatch(User::isAgreedToTermsOfUse));

        //reset agreements
        DataManager.getInstance().getDao().resetUserAgreementsToTermsOfUse();

        //now noone has agreed again
        users = DataManager.getInstance().getDao().getAllUsers(true);
        assertTrue(users.stream().allMatch(u -> !u.isAgreedToTermsOfUse()));
    }

    /**
     * @see JPADAO#createCampaignsFilterQuery(String,Map,Map)
     * @verifies create query correctly
     */
    @Test
    void createCampaignsFilterQuery_shouldCreateQueryCorrectly() {
        Map<String, String> filters = new HashMap<>(1);
        filters.put("groupOwner", "1");
        Map<String, Object> params = new HashMap<>(1);
        assertEquals(
                " prefix WHERE a.userGroup.owner IN (SELECT g.owner FROM UserGroup g WHERE g.owner.id=:groupOwner)",
                JPADAO.createCampaignsFilterQuery("prefix", filters, params));
        assertEquals(1, params.size());
        assertEquals(1L, params.get("groupOwner"));
    }

    /**
     * @see JPADAO#createAnnotationsFilterQuery(String,Map,Map)
     * @verifies create query correctly
     */
    @Test
    void createAnnotationsFilterQuery_shouldCreateQueryCorrectly() {
        {
            // creator/reviewer and campaign name
            Map<String, String> filters = new HashMap<>(2);
            filters.put("creatorId_reviewerId", "1");
            filters.put("campaign", "geo");
            Map<String, Object> params = new HashMap<>(2);
            assertEquals(
                    " prefix WHERE (a.creatorId=:creatorIdreviewerId OR a.reviewerId=:creatorIdreviewerId) AND (a.generatorId IN (SELECT q.id FROM Question q WHERE q.owner IN"
                            + " (SELECT t.owner FROM CampaignTranslation t WHERE t.tag='title' AND UPPER(t.translationValue) LIKE :campaign)))",
                    JPADAO.createAnnotationsFilterQuery("prefix", filters, params));
            assertEquals(2, params.size());
            assertEquals("%GEO%", params.get("campaign"));
            assertEquals(1L, params.get("creatorIdreviewerId"));
        }
        {
            // just creator/reviewer
            Map<String, String> filters = new HashMap<>(1);
            filters.put("creatorId_reviewerId", "1");
            Map<String, Object> params = new HashMap<>(1);
            assertEquals(" prefix WHERE (a.creatorId=:creatorIdreviewerId OR a.reviewerId=:creatorIdreviewerId)",
                    JPADAO.createAnnotationsFilterQuery("prefix", filters, params));
        }
        {
            // just campaign name
            Map<String, String> filters = new HashMap<>(1);
            filters.put("campaign", "geo");
            Map<String, Object> params = new HashMap<>(1);
            assertEquals(
                    " prefix WHERE (a.generatorId IN (SELECT q.id FROM Question q WHERE q.owner IN (SELECT t.owner FROM CampaignTranslation t WHERE t.tag='title' AND UPPER(t.translationValue) LIKE :campaign)))",
                    JPADAO.createAnnotationsFilterQuery("prefix", filters, params));
        }
        {
            // just campaign ID
            Map<String, String> filters = new HashMap<>(2);
            filters.put("generatorId", "1");
            Map<String, Object> params = new HashMap<>(2);
            assertEquals(
                    " prefix WHERE (a.generatorId IN (SELECT q.id FROM Question q WHERE q.owner IN (SELECT c FROM Campaign c WHERE c.id=:generatorId)))",
                    JPADAO.createAnnotationsFilterQuery("prefix", filters, params));
            assertEquals(1, params.size());
            assertEquals(1L, params.get("generatorId"));
        }
        {
            // campaign ID and record identifier
            Map<String, String> filters = new HashMap<>(2);
            filters.put("generatorId", "1");
            filters.put("targetPI_body", "ppn123");
            Map<String, Object> params = new HashMap<>(2);
            assertEquals(
                    " prefix WHERE (a.generatorId IN (SELECT q.id FROM Question q WHERE q.owner IN (SELECT c FROM Campaign c WHERE c.id=:generatorId)))"
                            + " AND (UPPER(a.targetPI) LIKE :targetPIbody OR UPPER(a.body) LIKE :targetPIbody)",
                    JPADAO.createAnnotationsFilterQuery("prefix", filters, params));
            assertEquals(2, params.size());
            assertEquals(1L, params.get("generatorId"));
            assertEquals("%PPN123%", params.get("targetPIbody"));
        }

    }

    /**
     * @verifies generate null motivation filter query
     * @see JPADAO#createAnnotationsFilterQuery
     */
    @Test
    void createAnnotationsFilterQuery_shouldGenerateNullMotivationFilterQuery() {
        {
            // campaign ID and record identifier
            Map<String, String> filters = new HashMap<>(2);
            filters.put("motivation", "NULL");
            Map<String, Object> params = new HashMap<>(2);
            assertEquals(
                    " prefix WHERE (a.motivation IS NULL)",
                    JPADAO.createAnnotationsFilterQuery("prefix", filters, params));
            assertEquals(0, params.size());
        }
    }

    /**
     * @verifies return collection with 5 elements
     * @see JPADAO#getAllRecordNotes
     */
    @Test
    void getAllRecordNotes_shouldReturnCollectionWith5Elements() throws DAOException {
        List<CMSRecordNote> notes = DataManager.getInstance().getDao().getAllRecordNotes();
        assertEquals(5, notes.size());

    }

    /**
     * @verifies get cms record notes paginated
     * @see JPADAO#getRecordNotes
     */
    @Test
    void getRecordNotes_shouldGetCmsRecordNotesPaginated() throws DAOException {
        List<CMSRecordNote> notesP1 = DataManager.getInstance().getDao().getRecordNotes(0, 2, null, false, null);
        assertEquals(2, notesP1.size());
        List<CMSRecordNote> notesP2 = DataManager.getInstance().getDao().getRecordNotes(4, 2, null, false, null);
        assertEquals(1, notesP2.size());
    }

    /**
     * @verifies get cms record note
     * @see JPADAO#getRecordNote
     */
    @Test
    void getRecordNote_shouldGetCmsRecordNote() throws DAOException {
        CMSSingleRecordNote note = (CMSSingleRecordNote) DataManager.getInstance().getDao().getRecordNote(1l);
        assertNotNull(note);
        assertEquals("PI1", note.getRecordPi());
        assertEquals("Titel 1", note.getRecordTitle().getText());
        assertEquals("Notes 1", note.getNoteTitle().getText(Locale.ENGLISH));
        assertEquals("Bemerkungen 1", note.getNoteTitle().getText(Locale.GERMAN));
        assertEquals("<p>First paragraph</p>", note.getNoteText().getText(Locale.ENGLISH));
        assertEquals("<p>Erster Paragraph</p>", note.getNoteText().getText(Locale.GERMAN));
    }

    /**
     * @verifies add cms record note
     * @see JPADAO#addRecordNote
     */
    @Test
    void addRecordNote_shouldAddCmsRecordNote() throws DAOException {

        CMSSingleRecordNote note = new CMSSingleRecordNote();
        note.getRecordTitle().setSelectedLocale(Locale.GERMAN);
        note.setRecordPi(pi);
        note.getRecordTitle().setText(title);

        assertNotNull(DataManager.getInstance().getDao().addRecordNote(note));
        assertNotNull(note.getId());
        CMSSingleRecordNote pNote = (CMSSingleRecordNote) DataManager.getInstance().getDao().getRecordNote(note.getId());
        assertNotNull(pNote);
        pNote.getRecordTitle().setSelectedLocale(Locale.GERMAN);
        assertEquals(title, pNote.getRecordTitle().getText());
        assertEquals(title, pNote.getRecordTitle().getText(Locale.GERMAN));
    }

    /**
     * @verifies add cms multi record note
     * @see JPADAO#addRecordNote(CMSRecordNote)
     */
    @Test
    void addRecordNote_shouldAddCmsMultiRecordNote() throws DAOException {

        CMSMultiRecordNote note = new CMSMultiRecordNote();
        note.setQuery("DC:dc3d");

        assertNotNull(DataManager.getInstance().getDao().addRecordNote(note));
        assertNotNull(note.getId());
        CMSMultiRecordNote pNote = (CMSMultiRecordNote) DataManager.getInstance().getDao().getRecordNote(note.getId());
        assertNotNull(pNote);
        assertEquals("DC:dc3d", pNote.getQuery());
    }

    /**
     * @verifies persist updated text values correctly
     * @see JPADAO#updateRecordNote
     */
    @Test
    void updateRecordNote_shouldPersistUpdatedTextValuesCorrectly() throws DAOException {

        CMSRecordNote note = DataManager.getInstance().getDao().getRecordNote(2l);
        note.getNoteTitle().setText(changed, Locale.GERMAN);
        note.getNoteText().setText(changed, Locale.GERMAN);

        DataManager.getInstance().getDao().updateRecordNote(note);

        assertEquals(changed, note.getNoteTitle().getText(Locale.GERMAN));
        assertEquals("Notes 2", note.getNoteTitle().getText(Locale.ENGLISH));
        assertEquals(changed, note.getNoteText().getText(Locale.GERMAN));
        assertFalse(note.getNoteText().getValue(Locale.ENGLISH).isPresent());
    }

    /**
     * @verifies remove record note and reduce count
     * @see JPADAO#deleteRecordNote
     */
    @Test
    void deleteRecordNote_shouldRemoveRecordNoteAndReduceCount() throws DAOException {
        assertEquals(5, DataManager.getInstance().getDao().getAllRecordNotes().size());
        CMSRecordNote note = DataManager.getInstance().getDao().getRecordNote(2l);
        DataManager.getInstance().getDao().deleteRecordNote(note);
        assertEquals(4, DataManager.getInstance().getDao().getAllRecordNotes().size());
        assertNull(DataManager.getInstance().getDao().getRecordNote(2l));

    }

    /**
     * @verifies return expected value
     * @see JPADAO#getRecordNotesForPi
     */
    @Test
    void getRecordNotesForPi_shouldReturnExpectedValue() throws DAOException {
        assertEquals(2, DataManager.getInstance().getDao().getRecordNotesForPi("PI1", false).size());
        assertEquals(1, DataManager.getInstance().getDao().getRecordNotesForPi("PI1", true).size());
        assertEquals(0, DataManager.getInstance().getDao().getRecordNotesForPi("PI5", false).size());
    }

    /**
     * @verifies return expected value
     * @see JPADAO#getAllMultiRecordNotes
     */
    @Test
    void getAllMultiRecordNotes_shouldReturnExpectedValue() throws DAOException {
        assertEquals(1, DataManager.getInstance().getDao().getAllMultiRecordNotes(true).size());
        assertEquals(2, DataManager.getInstance().getDao().getAllMultiRecordNotes(false).size());
    }

    /**
     * @verifies return collection with 3 elements
     * @see JPADAO#getAllSliders
     */
    @Test
    void getAllSliders_shouldReturnCollectionWith3Elements() throws DAOException {
        List<CMSSlider> sliders = DataManager.getInstance().getDao().getAllSliders();
        assertEquals(3, sliders.size());
        assertTrue(sliders.stream().anyMatch(sl -> sl.getName().equals("Query Slider")));
        assertTrue(sliders.stream().anyMatch(sl -> sl.getDescription().equals("Slider from collections")));
    }

    /**
     * @verifies return non null result
     * @see JPADAO#getSlider
     */
    @Test
    void getSlider_shouldReturnNonNullResult() throws DAOException {
        CMSSlider slider = DataManager.getInstance().getDao().getSlider(1l);
        assertNotNull(slider);
    }

    /**
     * @verifies return non null result
     * @see JPADAO#addSlider
     */
    @Test
    void addSlider_shouldReturnNonNullResult() throws DAOException {
        String name = "Test Slider";
        CMSSlider slider = new CMSSlider(SourceType.COLLECTIONS);
        slider.setName(name);
        assertNotNull(DataManager.getInstance().getDao().addSlider(slider));

        assertNotNull(slider.getId());
        CMSSlider loadedSlider = DataManager.getInstance().getDao().getSlider(slider.getId());
        assertNotNull(loadedSlider);
        assertNotSame(loadedSlider, slider);
        assertEquals(loadedSlider.getId(), slider.getId());
        assertEquals(name, loadedSlider.getName());
    }

    /**
     * @verifies return expected value
     * @see JPADAO#updateSlider
     */
    @Test
    void updateSlider_shouldReturnExpectedValue() throws DAOException {
        String name = "Test Slider";
        CMSSlider slider = DataManager.getInstance().getDao().getSlider(1l);
        assertNotEquals(name, slider.getName());

        slider.setName(name);
        assertNotEquals(name, DataManager.getInstance().getDao().getSlider(1l).getName());

        DataManager.getInstance().getDao().updateSlider(slider);
        assertEquals(name, DataManager.getInstance().getDao().getSlider(1l).getName());
    }

    /**
     * @verifies remove slider after successful deletion
     * @see JPADAO#deleteSlider
     */
    @Test
    void deleteSlider_shouldRemoveSliderAfterSuccessfulDeletion() throws DAOException {
        String name = "Test Slider";
        CMSSlider slider = new CMSSlider(SourceType.COLLECTIONS);
        slider.setName(name);
        assertNotNull(DataManager.getInstance().getDao().addSlider(slider));
        assertNotNull(DataManager.getInstance().getDao().getSlider(slider.getId()));

        assertTrue(DataManager.getInstance().getDao().deleteSlider(slider));
        assertNull(DataManager.getInstance().getDao().getSlider(slider.getId()));

    }

    /**
     * @verifies get embedding cms page
     * @see JPADAO#getSlider
     */
    @Test
    void getSlider_shouldGetEmbeddingCmsPage() throws DAOException {
        CMSSlider slider = DataManager.getInstance().getDao().getSlider(1l);
        List<CMSPage> pages = DataManager.getInstance().getDao().getPagesUsingSlider(slider);
        assertEquals(1, pages.size());
        assertEquals(Long.valueOf(3l), pages.iterator().next().getId());
    }

    /**
     * @see JPADAO#getCommentsOfUser(User,int,String,boolean)
     * @verifies return empty list if user null
     */
    @Test
    void getCommentsOfUser_shouldReturnEmptyListIfUserNull() throws Exception {
        assertTrue(DataManager.getInstance().getDao().getCommentsOfUser(null, 2, "dateCreated", true).isEmpty());
    }

    /**
     * @see JPADAO#getCommentsOfUser(User,int,String,boolean)
     * @verifies return user comments sorted by dateCreated or dateModified with given limit
     */
    @Test
    void getCommentsOfUser_shouldReturnUserCommentsSortedByDateCreatedOrDateModifiedWithGivenLimit() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);
        {
            List<Comment> comments = DataManager.getInstance().getDao().getCommentsOfUser(user, 2, "dateCreated", true);
            assertEquals(2, comments.size());
            assertEquals(Long.valueOf(3), comments.get(0).getId());
            assertEquals(Long.valueOf(4), comments.get(1).getId());
        }
        {
            List<Comment> comments = DataManager.getInstance().getDao().getCommentsOfUser(user, 2, "dateModified", true);
            assertEquals(2, comments.size());
            assertEquals(Long.valueOf(4), comments.get(0).getId());
        }
    }

    /**
     * @verifies serialize concurrent comment updates
     */
    @Test
    void getComment_shouldSerializeConcurrentUpdates() throws DAOException {

        ExecutorService executor = Executors.newFixedThreadPool(2);
        IDAO dao = DataManager.getInstance().getDao();

        Comment comment = new Comment();
        comment.setBody("Init");
        dao.addComment(comment);
        assertNotNull(comment.getId());
        assertEquals("Init", dao.getComment(comment.getId()).getBody());

        FutureTask<Boolean> updateResult = new FutureTask<Boolean>(() -> {
            try {
                updateComment(dao, comment.getId(), "Changed", 200);
            } catch (InterruptedException | DAOException e) {
                fail("Updating interrupted");
            }
        }, true);

        FutureTask<Boolean> updateResultFast = new FutureTask<Boolean>(() -> {
            try {
                updateComment(dao, comment.getId(), "ChangedAgain", 0);
            } catch (InterruptedException | DAOException e) {
                fail("Updating interrupted");
            }
        }, true);

        try {
            executor.execute(updateResult);
            assertEquals("Init", dao.getComment(comment.getId()).getBody());
            //            executor.execute(updateResultFast);
            //            updateResultFast.get(100, TimeUnit.MILLISECONDS);
            //            assertEquals("ChangedAgain", dao.getComment(comment.getId()).getBody());
            updateResult.get(300, TimeUnit.MILLISECONDS);
            assertEquals("Changed", dao.getComment(comment.getId()).getBody());
        } catch (InterruptedException | ExecutionException | TimeoutException e) {
            e.printStackTrace();
            fail("Updating or retrieving interrupted");
        }

    }

    private static void updateComment(IDAO dao, long id, String content, long duration) throws InterruptedException, DAOException {
        Thread.sleep(duration);
        dao.executeUpdate("UPDATE annotations_comments SET body='" + content + "' WHERE annotation_id=" + id);
    }

    /**
     * @see JPADAO#getTicketCount(Map)
     * @verifies return correct count
     */
    @Test
    void getTicketCount_shouldReturnCorrectCount() throws Exception {
        assertEquals(2, DataManager.getInstance().getDao().getActiveTicketCount(Collections.emptyMap()));
        assertEquals(2,
                DataManager.getInstance().getDao().getActiveTicketCount(Collections.singletonMap("pi_email", "user1@example.com")));
        assertEquals(1, DataManager.getInstance().getDao().getActiveTicketCount(Collections.singletonMap("pi_email", "PPN456")));
    }

    /**
     * @verifies filter rows correctly
     */
    @Test
    void getActiveTickets_shouldFilterRowsCorrectly() throws Exception {
        assertEquals(2,
                DataManager.getInstance()
                        .getDao()
                        .getActiveTickets(0, 10, null, false, Collections.singletonMap("type", AccessTicketType.DOWNLOAD.name()))
                        .size());
        assertEquals(0,
                DataManager.getInstance()
                        .getDao()
                        .getActiveTickets(0, 10, null, false, Collections.singletonMap("pi_email", "user2@example.com"))
                        .size());
        assertEquals(1,
                DataManager.getInstance()
                        .getDao()
                        .getActiveTickets(0, 10, null, false, Collections.singletonMap("pi_email", "PPN456"))
                        .size());
    }

    /**
     * @verifies delete viewer messages before date
     */
    @Test
    void deleteViewerMessagesBefore_shouldDeleteViewerMessagesBeforeDate() throws DAOException {
        IDAO dao = DataManager.getInstance().getDao();
        long before = dao.getViewerMessageCount(Collections.emptyMap());

        ViewerMessage task1 = new ViewerMessage(TaskType.DOWNLOAD_PDF.name());
        task1.setMessageId("ID:florian-test:0.0.0");
        task1.setMessageStatus(MessageStatus.FINISH);
        task1.getProperties().put("pi", "PPN12345");
        task1.getProperties().put("divId", "LOG_0001");
        task1.setLastUpdateTime(LocalDateTime.of(2022, 12, 20, 23, 30));

        ViewerMessage task2 = new ViewerMessage(TaskType.DOWNLOAD_PDF.name());
        task2.setMessageId("ID:florian-test:1.0.0");
        task2.setMessageStatus(MessageStatus.FINISH);
        task2.getProperties().put("pi", "PPN12345");
        task2.getProperties().put("divId", "LOG_0003");
        task2.setLastUpdateTime(LocalDateTime.of(2023, 1, 3, 11, 30));

        ViewerMessage task3 = new ViewerMessage(TaskType.UPDATE_DATA_REPOSITORY_NAMES.name());
        task3.setMessageId("ID:florian-test:2.0.0");
        task3.setMessageStatus(MessageStatus.ERROR);
        task3.getProperties().put("pi", "PPN67890");
        task3.setLastUpdateTime(LocalDateTime.of(2023, 1, 3, 10, 30));

        ViewerMessage task4 = new ViewerMessage(TaskType.UPDATE_DATA_REPOSITORY_NAMES.name());
        task4.setMessageId("ID:florian-test:3.0.0");
        task4.setMessageStatus(MessageStatus.FINISH);
        task4.getProperties().put("pi", "PPN2244");
        task4.setLastUpdateTime(LocalDateTime.of(2023, 2, 1, 11, 30));

        dao.addViewerMessage(task1);
        dao.addViewerMessage(task2);
        dao.addViewerMessage(task3);
        dao.addViewerMessage(task4);

        assertEquals(before + 4, dao.getViewerMessageCount(Collections.emptyMap()));
        int deleted = dao.deleteViewerMessagesBefore(LocalDateTime.of(2023, 1, 3, 11, 00));
        assertEquals(2, deleted);
        assertEquals(null, dao.getViewerMessageByMessageID("ID:florian-test:0.0.0"));
        assertEquals(before + 2, dao.getViewerMessageCount(Collections.emptyMap()));
    }

    /**
     * @see JPADAO#deleteViewerMessagesBefore(LocalDateTime)
     * @verifies delete more messages than fit into one batch
     */
    @Test
    void deleteViewerMessagesBefore_shouldDeleteMoreMessagesThanFitIntoOneBatch() throws DAOException {
        IDAO dao = DataManager.getInstance().getDao();
        long before = dao.getViewerMessageCount(Collections.emptyMap());
        int count = JPADAO.VIEWER_MESSAGE_DELETE_BATCH_SIZE + 5;
        for (int i = 0; i < count; i++) {
            ViewerMessage message = new ViewerMessage(TaskType.REFRESH_ARCHIVE_TREE.name());
            message.setMessageId("ID:batch-test:" + i);
            message.setMessageStatus(MessageStatus.FINISH);
            message.getProperties().put("identifiers", "PPN" + i);
            message.setLastUpdateTime(LocalDateTime.of(2020, 1, 1, 0, 0));
            dao.addViewerMessage(message);
        }
        assertEquals(before + count, dao.getViewerMessageCount(Collections.emptyMap()));

        assertEquals(count, dao.deleteViewerMessagesBefore(LocalDateTime.of(2020, 1, 2, 0, 0)));
        assertEquals(before, dao.getViewerMessageCount(Collections.emptyMap()));
        assertEquals(null, dao.getViewerMessageByMessageID("ID:batch-test:0"));
    }

    /**
     * @see JPADAO#columnIndexExists(String,String)
     * @verifies return true if indexed column exists
     */
    @Test
    void columnIndexExists_shouldReturnTrueIfIndexedColumnExists() throws Exception {
        IDAO dao = DataManager.getInstance().getDao();
        Assertions.assertTrue(dao.columnIndexExists("MQ_MESSAGES", "LAST_UPDATE_TIME") || dao.columnIndexExists("mq_messages", "last_update_time"));
        Assertions.assertFalse(dao.columnIndexExists("mq_messages", "message_type") || dao.columnIndexExists("MQ_MESSAGES", "MESSAGE_TYPE"));
    }

    /**
     * @see JPADAO#getTicketRequests()
     * @verifies return tickets that have never been activated
     */
    @Test
    void getTicketRequests_shouldReturnTicketsThatHaveNeverBeenActivated() throws Exception {
        List<AccessTicket> result = DataManager.getInstance().getDao().getTicketRequests();
        assertEquals(1, result.size());
        assertEquals(Long.valueOf(3), result.get(0).getId());
    }

    /**
     * @verifies persist recurring task trigger
     */
    @Test
    void getRecurringTaskTriggers_shouldPersistRecurringTaskTrigger() throws Exception {
        IDAO dao = DataManager.getInstance().getDao();

        RecurringTaskTrigger trigger = new RecurringTaskTrigger(TaskType.DOWNLOAD_PDF, "0 0 0 * * ?");

        dao.addRecurringTaskTrigger(trigger);
        assertEquals(1, dao.getRecurringTaskTriggers().size());
        RecurringTaskTrigger loaded = dao.getRecurringTaskTrigger(trigger.getId());
        assertNotNull(loaded);
        assertEquals(TaskType.DOWNLOAD_PDF.name(), loaded.getTaskType());
        assertEquals("0 0 0 * * ?", loaded.getScheduleExpression());

        LocalDateTime triggered = DateTools.now();
        loaded.setLastTimeTriggered(triggered);
        dao.updateRecurringTaskTrigger(loaded);

        RecurringTaskTrigger updated = dao.getRecurringTaskTriggerForTask(TaskType.DOWNLOAD_PDF);
        assertNotNull(updated);
        assertEquals(TaskType.DOWNLOAD_PDF.name(), updated.getTaskType());
        assertEquals("0 0 0 * * ?", updated.getScheduleExpression());
        // Compare date strings instead of LocalDateTime due to differences in millisecond precision between JVMs
        assertEquals(DateTools.FORMATTERISO8601DATETIME.format(triggered),
                DateTools.FORMATTERISO8601DATETIME.format(updated.getLastTimeTriggered()));

        dao.deleteRecurringTaskTrigger(trigger.getId());
        assertTrue(dao.getRecurringTaskTriggers().isEmpty());

    }

    /**
     * @see JPADAO#getMaintenanceMode()
     * @verifies return correct object
     */
    @Test
    void getMaintenanceMode_shouldReturnCorrectObject() throws Exception {
        MaintenanceMode mm = DataManager.getInstance().getDao().getMaintenanceMode();
        assertNotNull(mm);
        assertEquals(1, mm.getId());
        assertTrue(mm.isEnabled());
        assertEquals(2, mm.getTranslations().size());
        assertEquals("Maintenance mode EN", mm.getText("en"));
        assertEquals("Maintenance mode DE", mm.getText("de"));
    }

    /**
     * @see JPADAO#updateMaintenanceMode(MaintenanceMode)
     * @verifies update object correctly
     */
    @Test
    void updateMaintenanceMode_shouldUpdateObjectCorrectly() throws Exception {
        MaintenanceMode mm = DataManager.getInstance().getDao().getMaintenanceMode();
        assertNotNull(mm);
        mm.setEnabled(false);
        mm.setText("Maintenance mode EN NEW", "en");
        mm.setText("Maintenance mode JP", "jp");
        DataManager.getInstance().getDao().updateMaintenanceMode(mm);

        MaintenanceMode mm2 = DataManager.getInstance().getDao().getMaintenanceMode();
        assertEquals(mm, mm2);
        assertFalse(mm2.isEnabled());
        assertEquals(3, mm2.getTranslations().size());
        assertEquals("Maintenance mode EN NEW", mm.getText("en"));
    }

    /**
     * @see JPADAO#addLicenseType(LicenseType)
     * @verifies invalidate the license type cache after a successful add
     */
    @Test
    void addLicenseType_shouldInvalidateLicenseTypeCacheAfterSuccessfulAdd() throws Exception {
        LicenseTypeCache cache = DataManager.getInstance().getLicenseTypeCache();
        List<LicenseType> before = cache.getAllLicenseTypes();
        LicenseType lt = new LicenseType("new-type-" + System.currentTimeMillis());
        DataManager.getInstance().getDao().addLicenseType(lt);
        List<LicenseType> after = cache.getAllLicenseTypes();
        assertNotSame(before, after);
    }

    /**
     * @see JPADAO#updateLicenseType(LicenseType)
     * @verifies invalidate the license type cache after a successful update
     */
    @Test
    void updateLicenseType_shouldInvalidateLicenseTypeCacheAfterSuccessfulUpdate() throws Exception {
        LicenseTypeCache cache = DataManager.getInstance().getLicenseTypeCache();
        List<LicenseType> before = cache.getAllLicenseTypes();
        LicenseType lt = DataManager.getInstance().getDao().getLicenseType(1);
        lt.setDescription("updated-desc-" + System.currentTimeMillis());
        DataManager.getInstance().getDao().updateLicenseType(lt);
        List<LicenseType> after = cache.getAllLicenseTypes();
        assertNotSame(before, after);
    }

    /**
     * @see JPADAO#deleteLicenseType(LicenseType)
     * @verifies invalidate the license type cache after a successful delete
     */
    @Test
    void deleteLicenseType_shouldInvalidateLicenseTypeCacheAfterSuccessfulDelete() throws Exception {
        LicenseTypeCache cache = DataManager.getInstance().getLicenseTypeCache();
        // Use id=2 which has no License FK references in the test fixture (confirmed by existing test).
        LicenseType lt = DataManager.getInstance().getDao().getLicenseType(2);
        assertNotNull(lt, "test fixture must contain LicenseType with id 2");
        List<LicenseType> before = cache.getAllLicenseTypes();
        assertTrue(DataManager.getInstance().getDao().deleteLicenseType(lt), "delete must succeed for cache invalidation to occur");
        List<LicenseType> after = cache.getAllLicenseTypes();
        assertNotSame(before, after);
    }

    /**
     * @see JPADAO#addIpRange(IpRange)
     * @verifies invalidate the IP range cache after a successful add
     */
    @Test
    void addIpRange_shouldInvalidateIpRangeCacheAfterSuccessfulAdd() throws Exception {
        IpRangeCache cache = DataManager.getInstance().getIpRangeCache();
        List<IpRange> before = cache.getAllIpRanges();
        IpRange range = new IpRange();
        range.setName("test-range-" + System.currentTimeMillis());
        range.setSubnetMask("10.0.0.0/24");
        DataManager.getInstance().getDao().addIpRange(range);
        List<IpRange> after = cache.getAllIpRanges();
        assertNotSame(before, after);
    }

    /**
     * @see JPADAO#updateIpRange(IpRange)
     * @verifies invalidate the IP range cache after a successful update
     */
    @Test
    void updateIpRange_shouldInvalidateIpRangeCacheAfterSuccessfulUpdate() throws Exception {
        IpRangeCache cache = DataManager.getInstance().getIpRangeCache();
        List<IpRange> ranges = DataManager.getInstance().getDao().getAllIpRanges();
        assertFalse(ranges.isEmpty(), "test fixture must contain at least one IpRange");
        IpRange range = ranges.get(0);
        range.setDescription("updated-" + System.currentTimeMillis());
        List<IpRange> before = cache.getAllIpRanges();
        DataManager.getInstance().getDao().updateIpRange(range);
        List<IpRange> after = cache.getAllIpRanges();
        assertNotSame(before, after);
    }

    /**
     * @see JPADAO#deleteIpRange(IpRange)
     * @verifies invalidate the IP range cache after a successful delete
     */
    @Test
    void deleteIpRange_shouldInvalidateIpRangeCacheAfterSuccessfulDelete() throws Exception {
        // Create a dedicated test IpRange first (avoids FK entanglements with the fixture).
        IpRange range = new IpRange();
        range.setName("delete-test-" + System.currentTimeMillis());
        range.setSubnetMask("10.0.0.0/24");
        DataManager.getInstance().getDao().addIpRange(range);
        IpRangeCache cache = DataManager.getInstance().getIpRangeCache();
        List<IpRange> before = cache.getAllIpRanges();
        DataManager.getInstance().getDao().deleteIpRange(range);
        List<IpRange> after = cache.getAllIpRanges();
        assertNotSame(before, after);
    }

    // UserToken DAO tests

    /**
     * @see JPADAO#deleteAllUserTokensForUser(io.goobi.viewer.model.security.user.User)
     * @verifies delete all tokens for given user
     */
    @Test
    void deleteAllUserTokensForUser_shouldDeleteAllTokensForGivenUser() throws Exception {
        io.goobi.viewer.model.security.user.User user =
                DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);

        io.goobi.viewer.model.security.user.UserToken token1 = new io.goobi.viewer.model.security.user.UserToken();
        token1.setUser(user);
        token1.setTokenHash("deleteall-hash-1-" + System.nanoTime());
        token1.setExpirationDate(DateTools.now().plusDays(1));
        assertNotNull(DataManager.getInstance().getDao().addUserToken(token1));

        io.goobi.viewer.model.security.user.UserToken token2 = new io.goobi.viewer.model.security.user.UserToken();
        token2.setUser(user);
        token2.setTokenHash("deleteall-hash-2-" + System.nanoTime());
        token2.setExpirationDate(DateTools.now().plusDays(1));
        assertNotNull(DataManager.getInstance().getDao().addUserToken(token2));

        DataManager.getInstance().getDao().deleteAllUserTokensForUser(user);

        List<io.goobi.viewer.model.security.user.UserToken> remaining =
                DataManager.getInstance().getDao().getActiveUserTokensForUser(user);
        assertTrue(remaining.isEmpty());
    }

    /**
     * @see JPADAO#getActiveUserTokensForUser(io.goobi.viewer.model.security.user.User)
     * @verifies return active tokens ordered by creation date
     */
    @Test
    void getActiveUserTokensForUser_shouldReturnActiveTokensOrderedByCreationDate() throws Exception {
        io.goobi.viewer.model.security.user.User user =
                DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);

        // Clean up any existing tokens
        DataManager.getInstance().getDao().deleteAllUserTokensForUser(user);

        io.goobi.viewer.model.security.user.UserToken older = new io.goobi.viewer.model.security.user.UserToken();
        older.setUser(user);
        older.setTokenHash("older-hash-" + System.nanoTime());
        older.setDateCreated(DateTools.now().minusHours(2));
        older.setExpirationDate(DateTools.now().plusDays(1));
        assertNotNull(DataManager.getInstance().getDao().addUserToken(older));

        io.goobi.viewer.model.security.user.UserToken newer = new io.goobi.viewer.model.security.user.UserToken();
        newer.setUser(user);
        newer.setTokenHash("newer-hash-" + System.nanoTime());
        newer.setDateCreated(DateTools.now().minusHours(1));
        newer.setExpirationDate(DateTools.now().plusDays(1));
        assertNotNull(DataManager.getInstance().getDao().addUserToken(newer));

        // Expired token should NOT be returned
        io.goobi.viewer.model.security.user.UserToken expired = new io.goobi.viewer.model.security.user.UserToken();
        expired.setUser(user);
        expired.setTokenHash("expired-hash-" + System.nanoTime());
        expired.setDateCreated(DateTools.now().minusDays(10));
        expired.setExpirationDate(DateTools.now().minusDays(1));
        assertNotNull(DataManager.getInstance().getDao().addUserToken(expired));

        List<io.goobi.viewer.model.security.user.UserToken> active =
                DataManager.getInstance().getDao().getActiveUserTokensForUser(user);
        assertEquals(2, active.size());
        assertTrue(active.get(0).getDateCreated().isBefore(active.get(1).getDateCreated()));
    }

    /**
     * @see JPADAO#deleteAllExpiredUserTokens()
     * @verifies delete all expired user tokens
     */
    @Test
    void deleteAllExpiredUserTokens_shouldDeleteAllExpiredUserTokens() throws Exception {
        io.goobi.viewer.model.security.user.User user =
                DataManager.getInstance().getDao().getUser(1);
        assertNotNull(user);

        // Clean up
        DataManager.getInstance().getDao().deleteAllUserTokensForUser(user);

        io.goobi.viewer.model.security.user.UserToken active = new io.goobi.viewer.model.security.user.UserToken();
        active.setUser(user);
        active.setTokenHash("active-purge-" + System.nanoTime());
        active.setExpirationDate(DateTools.now().plusDays(1));
        assertNotNull(DataManager.getInstance().getDao().addUserToken(active));

        io.goobi.viewer.model.security.user.UserToken expired = new io.goobi.viewer.model.security.user.UserToken();
        expired.setUser(user);
        expired.setTokenHash("expired-purge-" + System.nanoTime());
        expired.setExpirationDate(DateTools.now().minusDays(1));
        assertNotNull(DataManager.getInstance().getDao().addUserToken(expired));

        int deleted = DataManager.getInstance().getDao().deleteAllExpiredUserTokens();
        assertEquals(1, deleted);

        List<io.goobi.viewer.model.security.user.UserToken> remaining =
                DataManager.getInstance().getDao().getActiveUserTokensForUser(user);
        assertEquals(1, remaining.size());
    }

    // Dynamic collections

    /**
     * @verifies persist, retrieve, update and delete a dynamic collection with its translations
     */
    @Test
    void dynamicCollection_shouldPersistRetrieveUpdateAndDelete() throws DAOException {
        io.goobi.viewer.model.cms.collections.DynamicCollection collection =
                new io.goobi.viewer.model.cms.collections.DynamicCollection("test_dyncol");
        collection.setSolrQuery("DOCSTRCT:monograph");
        collection.setSortOrder(3);
        collection.addLabel(new io.goobi.viewer.model.cms.collections.DynamicCollectionTranslation("en", "Test collection"));
        collection.addDescription(new io.goobi.viewer.model.cms.collections.DynamicCollectionTranslation("en", "A description"));

        assertNotNull(DataManager.getInstance().getDao().addDynamicCollection(collection));
        assertNotNull(collection.getId());

        io.goobi.viewer.model.cms.collections.DynamicCollection byName =
                DataManager.getInstance().getDao().getDynamicCollection("test_dyncol");
        assertNotNull(byName);
        assertEquals("DOCSTRCT:monograph", byName.getSolrQuery());
        assertEquals(3, byName.getSortOrder());
        assertEquals("Test collection", byName.getLabel(java.util.Locale.ENGLISH));
        assertEquals("A description", byName.getDescription("en"));

        io.goobi.viewer.model.cms.collections.DynamicCollection byId =
                DataManager.getInstance().getDao().getDynamicCollection(byName.getId());
        assertNotNull(byId);

        byName.setSolrQuery("DOCSTRCT:manuscript");
        assertNotNull(DataManager.getInstance().getDao().updateDynamicCollection(byName));
        assertEquals("DOCSTRCT:manuscript", DataManager.getInstance().getDao().getDynamicCollection("test_dyncol").getSolrQuery());

        int countBefore = DataManager.getInstance().getDao().getAllDynamicCollections().size();
        assertTrue(DataManager.getInstance().getDao().deleteDynamicCollection(byName));
        assertNull(DataManager.getInstance().getDao().getDynamicCollection("test_dyncol"));
        assertEquals(countBefore - 1, DataManager.getInstance().getDao().getAllDynamicCollections().size());
    }

    /**
     * @see JPADAO#getClientApplicationCount(AccessStatus, String)
     * @verifies count clients with given status
     */
    @Test
    void getClientApplicationCount_shouldCountClientsWithGivenStatus() throws Exception {
        assertEquals(1, DataManager.getInstance().getDao().getClientApplicationCount(AccessStatus.REQUESTED, null));
        assertEquals(1, DataManager.getInstance().getDao().getClientApplicationCount(AccessStatus.GRANTED, null));
        assertEquals(0, DataManager.getInstance().getDao().getClientApplicationCount(AccessStatus.DENIED, null));
    }

    /**
     * @see JPADAO#getClientApplicationCount(AccessStatus, String)
     * @verifies count clients with given status and ip
     */
    @Test
    void getClientApplicationCount_shouldCountClientsWithGivenStatusAndIp() throws Exception {
        ClientApplication client = new ClientApplication("544e5273574c37fc");
        client.setAccessStatus(AccessStatus.REQUESTED);
        client.setClientIp("192.168.1.10");
        assertNotNull(DataManager.getInstance().getDao().saveClientApplication(client));

        assertEquals(1, DataManager.getInstance().getDao().getClientApplicationCount(AccessStatus.REQUESTED, "192.168.1.10"));
        assertEquals(0, DataManager.getInstance().getDao().getClientApplicationCount(AccessStatus.REQUESTED, "192.168.1.11"));
        assertEquals(0, DataManager.getInstance().getDao().getClientApplicationCount(AccessStatus.GRANTED, "192.168.1.10"));
        assertEquals(2, DataManager.getInstance().getDao().getClientApplicationCount(AccessStatus.REQUESTED, null));
    }

    /**
     * @see JPADAO#addServerSecret(ServerSecret)
     * @verifies store a secret once per name
     */
    @Test
    void addServerSecret_shouldStoreASecretOncePerName() throws Exception {
        // The table is not part of the data set, so each run uses its own name
        String name = "test_" + UUID.randomUUID().toString().substring(0, 8);
        IDAO dao = DataManager.getInstance().getDao();
        Assertions.assertNull(dao.getServerSecret(name));

        Assertions.assertTrue(dao.addServerSecret(new ServerSecret(name, "first")));
        Assertions.assertFalse(dao.addServerSecret(new ServerSecret(name, "second")));

        Assertions.assertEquals("first", dao.getServerSecret(name).getValue());
    }
}
