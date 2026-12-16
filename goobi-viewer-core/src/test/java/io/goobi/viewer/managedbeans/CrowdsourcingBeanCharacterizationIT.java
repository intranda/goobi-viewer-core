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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign.CampaignVisibility;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes which records a campaign is activated for.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class CrowdsourcingBeanCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN));
    }

    @AfterEach
    void resetCampaignMap() {
        DataManager.getInstance().setRecordCampaignMap(null);
    }

    /**
     * @see CrowdsourcingBean#updateActiveCampaigns()
     * @verifies activate campaign for open work
     */
    @Test
    void updateActiveCampaigns_shouldActivateCampaignForOpenWork() throws Exception {
        Campaign campaign = new Campaign();
        campaign.setVisibility(CampaignVisibility.PUBLIC);
        campaign.setSolrQuery("+DC:" + IndexTestRecords.COLLECTION + ".alpha");
        IDAO dao = Mockito.mock(IDAO.class);
        Mockito.when(dao.getAllCampaigns()).thenReturn(List.of(campaign));

        CrowdsourcingBean bean = new CrowdsourcingBean(DataManager.getInstance().getConfiguration(), dao);
        bean.userBean = new UserBean();
        bean.updateActiveCampaigns();

        assertTrue(bean.getActiveCampaignsForRecord(OPEN).contains(campaign), "Campaign is not active for " + OPEN);
    }
}
