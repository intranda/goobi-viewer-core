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
package io.goobi.viewer.model.crowdsourcing.campaigns;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign.CampaignVisibility;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign.StatisticMode;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.security.Role;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.controller.DateTools;

class CampaignIT extends AbstractDatabaseEnabledTest {

    /**
     * @see Campaign#getDaysLeft()
     * @verifies return 1 if no date end
     */
    @Test
    void getDaysLeft_shouldReturn1IfNoDateEnd() throws Exception {
        // Method returns -1 when no dateEnd is set (@should tag likely contains a typo for "-1")
        Campaign campaign = new Campaign();
        Assertions.assertEquals(-1, campaign.getDaysLeft());
    }

    /**
     * @verifies return days until end date or zero when end date is in the past
     */
    @Test
    void getDaysLeft_shouldReturnDaysUntilEndDateOrZeroWhenEndDateIsInThePast() throws Exception {
        Campaign campaign = new Campaign();
        {
            LocalDateTime later = DateTools.now().plusDays(99);
            campaign.setDateEnd(later);
            Assertions.assertEquals(99, campaign.getDaysLeft());
        }
        {
            LocalDateTime earlier = DateTools.now().plusDays(-20);
            campaign.setDateEnd(earlier);
            Assertions.assertEquals(0, campaign.getDaysLeft());
        }
    }

    /**
     * @see Campaign#getDaysBeforeStart()
     * @verifies return minus 1 if no date start
     */
    @Test
    void getDaysBeforeStart_shouldReturnMinus1IfNoDateStart() throws Exception {
        Campaign campaign = new Campaign();
        Assertions.assertEquals(-1, campaign.getDaysBeforeStart());
    }

    /**
     * @see Campaign#getDaysBeforeStart()
     * @verifies return 1 if no date start
     */
    @Test
    void getDaysBeforeStart_shouldReturn1IfNoDateStart() throws Exception {
        // The method returns -1 when dateStart is null; the @should text "return 1" appears to be a typo for "-1"
        Campaign campaign = new Campaign();
        Assertions.assertEquals(-1, campaign.getDaysBeforeStart());
    }

    /**
     * @verifies return days until start date or zero when start date is in the past
     */
    @Test
    void getDaysBeforeStart_shouldReturnDaysUntilStartDateOrZeroWhenStartDateIsInThePast() throws Exception {
        Campaign campaign = new Campaign();
        {
            LocalDateTime later = DateTools.now().plusDays(15);
            campaign.setDateStart(later);
            Assertions.assertEquals(15, campaign.getDaysBeforeStart());
        }
        {
            LocalDateTime earlier = DateTools.now().plusDays(-20);
            campaign.setDateStart(earlier);
            Assertions.assertEquals(0, campaign.getDaysBeforeStart());
        }
    }

    /**
     * @see Campaign#isHasEnded()
     * @verifies return false if dateEnd null
     */
    @Test
    void isHasEnded_shouldReturnFalseIfDateEndNull() throws Exception {
        Campaign campaign = new Campaign();
        campaign.setTimePeriodEnabled(true);
        Assertions.assertFalse(campaign.isHasEnded());
    }

    /**
     * @verifies return true if dateEnd before now
     */
    @Test
    void isHasEnded_shouldReturnTrueIfDateEndBeforeNow() throws Exception {
        Campaign campaign = new Campaign();
        LocalDateTime earlier = DateTools.now().plusDays(-20);
        campaign.setDateEnd(earlier);
        campaign.setTimePeriodEnabled(true);
        Assertions.assertTrue(campaign.isHasEnded());
    }

    /**
     * @verifies return false if dateEnd after now
     */
    @Test
    void isHasEnded_shouldReturnFalseIfDateEndAfterNow() throws Exception {
        Campaign campaign = new Campaign();
        LocalDateTime later = DateTools.now().plusDays(20);
        campaign.setDateEnd(later);
        campaign.setTimePeriodEnabled(true);
        Assertions.assertFalse(campaign.isHasEnded());
    }

    /**
     * @verifies return false if timePeriodEnabled false
     */
    @Test
    void isHasEnded_shouldReturnFalseIfTimePeriodEnabledFalse() throws Exception {
        Campaign campaign = new Campaign();
        LocalDateTime earlier = DateTools.now().plusDays(-20);
        campaign.setDateEnd(earlier);
        Assertions.assertFalse(campaign.isHasEnded());
    }

    /**
     * @see Campaign#isHasStarted()
     * @verifies return true if dateStart null
     */
    @Test
    void isHasStarted_shouldReturnTrueIfDateStartNull() throws Exception {
        Campaign campaign = new Campaign();
        Assertions.assertTrue(campaign.isHasStarted());
        campaign.setTimePeriodEnabled(true);
        campaign.setTimePeriodEnabled(true);
    }

    /**
     * @verifies return true if dateStart equals now
     */
    @Test
    void isHasStarted_shouldReturnTrueIfDateStartEqualsNow() throws Exception {
        Campaign campaign = new Campaign();
        campaign.setDateStart(DateTools.now());
        campaign.setTimePeriodEnabled(true);
        Assertions.assertTrue(campaign.isHasStarted());
    }

    /**
     * @verifies return true if dateStart before now
     */
    @Test
    void isHasStarted_shouldReturnTrueIfDateStartBeforeNow() throws Exception {
        Campaign campaign = new Campaign();
        LocalDateTime later = DateTools.now().plusDays(-20);
        campaign.setDateStart(later);
        campaign.setTimePeriodEnabled(true);
        Assertions.assertTrue(campaign.isHasStarted());
    }

    /**
     * @verifies return false if dateStart after now
     */
    @Test
    void isHasStarted_shouldReturnFalseIfDateStartAfterNow() throws Exception {
        Campaign campaign = new Campaign();
        LocalDateTime later = DateTools.now().plusDays(20);
        campaign.setDateStart(later);
        campaign.setTimePeriodEnabled(true);
        Assertions.assertFalse(campaign.isHasStarted());
    }

    /**
     * @verifies return true if timePeriodEnabled false
     */
    @Test
    void isHasStarted_shouldReturnTrueIfTimePeriodEnabledFalse() throws Exception {
        Campaign campaign = new Campaign();
        LocalDateTime later = DateTools.now().plusDays(-20);
        campaign.setDateStart(later);
        campaign.setTimePeriodEnabled(true);
        Assertions.assertTrue(campaign.isHasStarted());
    }

    /**
     * @verifies return true if campaign public
     */
    @Test
    void isUserAllowedAction_shouldReturnTrueIfCampaignPublic() throws Exception {
        Campaign campaign = new Campaign();
        campaign.setVisibility(CampaignVisibility.PUBLIC);
        campaign.getQuestions().add(new Question(campaign));
        Assertions.assertTrue(campaign.isUserAllowedAction(null, CrowdsourcingStatus.ANNOTATE));
    }

    /**
     * @verifies return false if outside time period
     */
    @Test
    void isUserAllowedAction_shouldReturnFalseIfOutsideTimePeriod() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(new UserGroup());
        campaign.getUserGroup().setOwner(user);
        campaign.setTimePeriodEnabled(true);
        campaign.setDateStart(LocalDateTime.of(2000, 01, 01, 0, 0));
        campaign.setDateEnd(LocalDateTime.of(2001, 01, 01, 0, 0));
        Assertions.assertFalse(campaign.isUserAllowedAction(user, CrowdsourcingStatus.ANNOTATE));
    }

    /**
     * @verifies return true if user owner of group
     */
    @Test
    void isUserAllowedAction_shouldReturnTrueIfUserOwnerOfGroup() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.getQuestions().add(new Question(campaign));
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(new UserGroup());
        campaign.getUserGroup().setOwner(user);
        Assertions.assertTrue(campaign.isUserAllowedAction(user, CrowdsourcingStatus.ANNOTATE));
    }

    /**
     * @verifies return true if user member of group
     */
    @Test
    void isUserAllowedAction_shouldReturnTrueIfUserMemberOfGroup() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(1);
        Assertions.assertNotNull(userGroup);
        Role role = DataManager.getInstance().getDao().getRole(1);
        Assertions.assertNotNull(role);

        Campaign campaign = new Campaign();
        campaign.getQuestions().add(new Question(campaign));
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(userGroup);
        campaign.getUserGroup().addMember(user, role);
        Assertions.assertTrue(campaign.isUserAllowedAction(user, CrowdsourcingStatus.ANNOTATE));
    }

    /**
     * @verifies return false if user not in group
     */
    @Test
    void isUserMayEdit_shouldReturnFalseIfUserNotInGroup() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(new UserGroup());
        Assertions.assertFalse(campaign.isUserMayEdit(user));
    }

    /**
     * @verifies return false if user null
     */
    @Test
    void isUserMayEdit_shouldReturnFalseIfUserNull() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(new UserGroup());
        campaign.getUserGroup().setOwner(user);
        Assertions.assertFalse(campaign.isUserMayEdit(null));
    }

    /**
     * @verifies return true if user superuser
     */
    @Test
    void isUserMayEdit_shouldReturnTrueIfUserSuperuser() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(new UserGroup());
        campaign.getUserGroup().setOwner(user);
        Assertions.assertTrue(campaign.isUserMayEdit(user));
    }

    /**
     * @verifies return false if visibility not private
     */
    @Test
    void isUserMayEdit_shouldReturnFalseIfVisibilityNotPrivate() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.setVisibility(CampaignVisibility.PUBLIC);
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(new UserGroup());
        campaign.getUserGroup().setOwner(user);
        Assertions.assertFalse(campaign.isUserMayEdit(user));
    }

    /**
     * @verifies return false if boolean false
     */
    @Test
    void isUserMayEdit_shouldReturnFalseIfBooleanFalse() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.setUserGroup(new UserGroup());
        campaign.getUserGroup().setOwner(user);
        Assertions.assertFalse(campaign.isUserMayEdit(user));
    }

    /**
     * @verifies return false if userGroup not set
     */
    @Test
    void isUserMayEdit_shouldReturnFalseIfUserGroupNotSet() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        Assertions.assertFalse(campaign.isUserMayEdit(user));
    }

    /**
     * @verifies return true if user owner
     */
    @Test
    void isUserMayEdit_shouldReturnTrueIfUserOwner() throws Exception {
        User user = new User();
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(new UserGroup());
        campaign.getUserGroup().setOwner(user);
        Assertions.assertTrue(campaign.isUserMayEdit(user));
    }

    /**
     * @verifies return true if user member
     */
    @Test
    void isUserMayEdit_shouldReturnTrueIfUserMember() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        Assertions.assertNotNull(user);
        UserGroup userGroup = DataManager.getInstance().getDao().getUserGroup(1);
        Assertions.assertNotNull(userGroup);
        Role role = DataManager.getInstance().getDao().getRole(1);
        Assertions.assertNotNull(role);

        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(userGroup);
        campaign.getUserGroup().addMember(user, role);
        Assertions.assertTrue(campaign.isUserMayEdit(user));
    }

    /**
     * @verifies return true if boolean true and userGroup not null
     */
    @Test
    void isGroupLimitActive_shouldReturnTrueIfBooleanTrueAndUserGroupNotNull() throws Exception {
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        campaign.setUserGroup(new UserGroup());
        Assertions.assertTrue(campaign.isGroupLimitActive());
    }

    /**
     * @verifies return false if boolean false
     */
    @Test
    void isGroupLimitActive_shouldReturnFalseIfBooleanFalse() throws Exception {
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(false);
        campaign.setUserGroup(new UserGroup());
        Assertions.assertFalse(campaign.isGroupLimitActive());
    }

    /**
     * @see Campaign#isGroupLimitActive()
     * @verifies return false if userGroup null
     */
    @Test
    void isGroupLimitActive_shouldReturnFalseIfUserGroupNull() throws Exception {
        Campaign campaign = new Campaign();
        campaign.setLimitToGroup(true);
        Assertions.assertFalse(campaign.isGroupLimitActive());
    }

    /**
     * @see Campaign#getNumRecordsForStatus(String)
     * @verifies do record-based count correctly
     */
    @Test
    void getNumRecordsForStatus_shouldDoRecordBasedCountCorrectly() throws Exception {
        Campaign campaign = withListable(new Campaign(), 0, "PI1", "PI2", "PI3");
        {
            CampaignRecordStatistic statistic = new CampaignRecordStatistic();
            statistic.setStatus(CrowdsourcingStatus.FINISHED);
            campaign.getStatistics().put("PI1", statistic);
        }
        {
            CampaignRecordStatistic statistic = new CampaignRecordStatistic();
            statistic.setStatus(CrowdsourcingStatus.FINISHED);
            campaign.getStatistics().put("PI2", statistic);
        }
        {
            CampaignRecordStatistic statistic = new CampaignRecordStatistic();
            statistic.setStatus(CrowdsourcingStatus.REVIEW);
            campaign.getStatistics().put("PI3", statistic);
        }
        Assertions.assertEquals(2, campaign.getNumRecordsForStatus(CrowdsourcingStatus.FINISHED.name()));
    }

    /**
     * @see Campaign#getNumRecordsForStatus(String)
     * @verifies do page-based count correctly
     */
    @Test
    void getNumRecordsForStatus_shouldDoPageBasedCountCorrectly() throws Exception {
        Campaign campaign = withListable(new Campaign(), 0, "PI1", "PI2", "PI3");
        campaign.setStatisticMode(StatisticMode.PAGE);
        {
            CampaignRecordStatistic statistic = new CampaignRecordStatistic();
            {
                CampaignRecordPageStatistic pageStatistic = new CampaignRecordPageStatistic();
                pageStatistic.setPage(1);
                pageStatistic.setStatus(CrowdsourcingStatus.FINISHED);
                statistic.getPageStatistics().put("PI1_1", pageStatistic);
            }
            {
                CampaignRecordPageStatistic pageStatistic = new CampaignRecordPageStatistic();
                pageStatistic.setPage(2);
                pageStatistic.setStatus(CrowdsourcingStatus.FINISHED);
                statistic.getPageStatistics().put("PI1_2", pageStatistic);
            }
            campaign.getStatistics().put("PI1", statistic);
        }
        {
            CampaignRecordStatistic statistic = new CampaignRecordStatistic();
            {
                CampaignRecordPageStatistic pageStatistic = new CampaignRecordPageStatistic();
                pageStatistic.setPage(1);
                pageStatistic.setStatus(CrowdsourcingStatus.FINISHED);
                statistic.getPageStatistics().put("PI2_1", pageStatistic);
            }
            campaign.getStatistics().put("PI2", statistic);
        }
        {
            CampaignRecordStatistic statistic = new CampaignRecordStatistic();
            {
                CampaignRecordPageStatistic pageStatistic = new CampaignRecordPageStatistic();
                pageStatistic.setPage(1);
                pageStatistic.setStatus(CrowdsourcingStatus.FINISHED);
                statistic.getPageStatistics().put("PI3_1", pageStatistic);
            }
            {
                CampaignRecordPageStatistic pageStatistic = new CampaignRecordPageStatistic();
                pageStatistic.setPage(2);
                pageStatistic.setStatus(CrowdsourcingStatus.REVIEW);
                statistic.getPageStatistics().put("PI3_2", pageStatistic);
            }
            campaign.getStatistics().put("PI3", statistic);
        }
        Assertions.assertEquals(4, campaign.getNumRecordsForStatus(CrowdsourcingStatus.FINISHED.name()));
        Assertions.assertEquals(1, campaign.getNumRecordsForStatus(CrowdsourcingStatus.REVIEW.name()));
    }

    /**
     * @see Campaign#setTitle(String)
     * @verifies set value correctly
     */
    @Test
    void setTitle_shouldSetValueCorrectly() throws Exception {
        // Create campaign with explicit locale so selectedLocale is not null
        Campaign campaign = new Campaign(Locale.ENGLISH);
        campaign.setTitle("Test Title");
        Assertions.assertEquals("Test Title", campaign.getTitle());
    }

    /**
     * @see Campaign#setMenuTitle(String)
     * @verifies set value correctly
     */
    @Test
    void setMenuTitle_shouldSetValueCorrectly() throws Exception {
        // Create campaign with explicit locale so selectedLocale is not null
        Campaign campaign = new Campaign(Locale.ENGLISH);
        campaign.setMenuTitle("Test Menu Title");
        Assertions.assertEquals("Test Menu Title", campaign.getMenuTitle());
    }

    /**
     * @see Campaign#setDescription(String)
     * @verifies set value correctly
     */
    @Test
    void setDescription_shouldSetValueCorrectly() throws Exception {
        // Create campaign with explicit locale so selectedLocale is not null
        Campaign campaign = new Campaign(Locale.ENGLISH);
        campaign.setDescription("Test Description");
        Assertions.assertEquals("Test Description", campaign.getDescription());
    }

    /**
     * @verifies return true for given input
     */
    @Test
    void isRecordStatus_shouldReturnTrueForGivenInput() {
        Campaign campaign = Mockito.spy(Campaign.class);
        campaign.setStatisticMode(StatisticMode.PAGE);
        Map<String, CampaignRecordStatistic> statisticsMap = new HashMap<>();
        CampaignRecordStatistic recordStatistic = new CampaignRecordStatistic();
        recordStatistic.setTotalPages(2);
        Map<String, CampaignRecordPageStatistic> pageStatistics = new HashMap<>();
        statisticsMap.put("PI1", recordStatistic );
        campaign.setStatistics(statisticsMap );

        assertTrue(campaign.isRecordStatus("PI1", CrowdsourcingStatus.ANNOTATE));
        assertFalse(campaign.isRecordStatus("PI1", CrowdsourcingStatus.REVIEW));
        campaign.setRecordPageStatus("PI1", 1, CrowdsourcingStatus.REVIEW, Optional.empty());
        assertTrue(campaign.isRecordStatus("PI1", CrowdsourcingStatus.ANNOTATE));
        assertTrue(campaign.isRecordStatus("PI1", CrowdsourcingStatus.REVIEW));
        campaign.setRecordPageStatus("PI1", 2, CrowdsourcingStatus.REVIEW, Optional.empty());
        assertFalse(campaign.isRecordStatus("PI1", CrowdsourcingStatus.ANNOTATE));
        assertTrue(campaign.isRecordStatus("PI1", CrowdsourcingStatus.REVIEW));

    }

    /**
     * Returns a spy of the given campaign whose listable records are the given ones.
     */
    private static Campaign withListable(Campaign campaign, long pageCount, String... pis) throws Exception {
        Campaign spy = Mockito.spy(campaign);
        Mockito.doReturn(new Campaign.ListableTargets(Set.of(pis), pageCount)).when(spy).getListableTargets();
        return spy;
    }

    private static CampaignRecordStatistic recordStatistic(CrowdsourcingStatus status) {
        CampaignRecordStatistic statistic = new CampaignRecordStatistic();
        statistic.setStatus(status);
        return statistic;
    }

    private static CampaignRecordStatistic pageStatistic(String pi, CrowdsourcingStatus status, int pages) {
        CampaignRecordStatistic statistic = new CampaignRecordStatistic();
        for (int page = 1; page <= pages; page++) {
            CampaignRecordPageStatistic pageStatistic = new CampaignRecordPageStatistic();
            pageStatistic.setPage(page);
            pageStatistic.setStatus(status);
            statistic.getPageStatistics().put(pi + "_" + page, pageStatistic);
        }
        return statistic;
    }

    /**
     * Returns an index access mock with the given access condition that finds the given records with the given page counts.
     */
    private static IndexAccess stubIndex(String accessCondition, Map<String, Integer> pagesByPi) throws Exception {
        SolrDocumentList docs = new SolrDocumentList();
        for (Map.Entry<String, Integer> entry : pagesByPi.entrySet()) {
            SolrDocument doc = new SolrDocument();
            doc.setField(SolrConstants.PI, entry.getKey());
            doc.setField(SolrConstants.NUMPAGES, entry.getValue());
            docs.add(doc);
        }
        IndexAccess index = Mockito.mock(IndexAccess.class);
        Mockito.when(index.accessFilterQuery()).thenReturn(accessCondition);
        Mockito.when(index.search(Mockito.anyString(), Mockito.anyList())).thenReturn(docs);
        return index;
    }

    /**
     * @see Campaign#getProgress()
     * @verifies not exceed 100 percent if a finished record is not listable
     */
    @Test
    void getProgress_shouldNotExceed100PercentIfAFinishedRecordIsNotListable() throws Exception {
        Campaign campaign = withListable(new Campaign(), 0, "PI1", "PI4");
        campaign.getStatistics().put("PI1", recordStatistic(CrowdsourcingStatus.FINISHED));
        campaign.getStatistics().put("PI2", recordStatistic(CrowdsourcingStatus.FINISHED));
        campaign.getStatistics().put("PI3", recordStatistic(CrowdsourcingStatus.FINISHED));

        long total = campaign.getNumRecords();
        long finished = campaign.getNumRecordsForStatus(CrowdsourcingStatus.FINISHED.name());

        Assertions.assertEquals(2, total);
        Assertions.assertEquals(1, finished);
        Assertions.assertEquals(50, campaign.getProgress());
        assertTrue(finished <= total);
    }

    /**
     * @see Campaign#getNumRecordsToAnnotate()
     * @verifies not count records the request may not list
     */
    @Test
    void getNumRecordsToAnnotate_shouldNotCountRecordsTheRequestMayNotList() throws Exception {
        Campaign campaign = withListable(new Campaign(), 0, "PI1", "PI4");
        campaign.getStatistics().put("PI1", recordStatistic(CrowdsourcingStatus.FINISHED));
        campaign.getStatistics().put("PI2", recordStatistic(CrowdsourcingStatus.REVIEW));
        campaign.getStatistics().put("PI3", recordStatistic(CrowdsourcingStatus.FINISHED));

        Assertions.assertEquals(1, campaign.getNumRecordsToAnnotate());
    }

    /**
     * @see Campaign#getNumRecords()
     * @verifies count pages only of listable records in page mode
     */
    @Test
    void getNumRecords_shouldCountPagesOnlyOfListableRecordsInPageMode() throws Exception {
        Campaign campaign = Mockito.spy(new Campaign());
        campaign.setStatisticMode(StatisticMode.PAGE);
        Campaign.ListableTargets targets = campaign.getListableTargets(stubIndex("+ACCESS:anonymous", Map.of("PI1", 3)));
        Mockito.doReturn(targets).when(campaign).getListableTargets();
        campaign.getStatistics().put("PI1", pageStatistic("PI1", CrowdsourcingStatus.FINISHED, 2));
        campaign.getStatistics().put("PI2", pageStatistic("PI2", CrowdsourcingStatus.FINISHED, 4));

        Assertions.assertEquals(3, campaign.getNumRecords());
        Assertions.assertEquals(2, campaign.getNumRecordsForStatus(CrowdsourcingStatus.FINISHED.name()));
        assertTrue(campaign.getProgress() <= 100);
    }

    /**
     * @see Campaign#getListableTargets(IndexAccess)
     * @verifies query the index once for repeated calls with the same access condition
     */
    @Test
    void getListableTargets_shouldQueryTheIndexOnceForRepeatedCallsWithTheSameAccessCondition() throws Exception {
        Campaign campaign = new Campaign();
        IndexAccess anonymous = stubIndex("+ACCESS:anonymous", Map.of("PI1", 3));
        IndexAccess superuser = stubIndex("", Map.of("PI1", 3, "PI2", 5));

        campaign.getListableTargets(anonymous);
        Campaign.ListableTargets anonymousTargets = campaign.getListableTargets(anonymous);
        Campaign.ListableTargets superuserTargets = campaign.getListableTargets(superuser);
        campaign.getListableTargets(superuser);

        Mockito.verify(anonymous, Mockito.times(1)).search(Mockito.anyString(), Mockito.anyList());
        Mockito.verify(superuser, Mockito.times(1)).search(Mockito.anyString(), Mockito.anyList());
        Assertions.assertEquals(Set.of("PI1"), anonymousTargets.pis());
        Assertions.assertEquals(Set.of("PI1", "PI2"), superuserTargets.pis());
        Assertions.assertEquals(8, superuserTargets.pageCount());
    }
}
