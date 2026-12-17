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
package io.goobi.viewer.model.crowdsourcing;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.security.user.User;

/**
 * Utility class providing static helper methods for crowdsourcing-related checks, such as
 * determining whether a user owns any user groups assigned to campaigns.
 */
public final class CrowdsourcingTools {

    /** Private constructor. */
    private CrowdsourcingTools() {
    }

    /**
     *
     * @param user User to check
     * @return true if given user owns any user groups assigned to campaigns; false otherwise
     * @throws DAOException if a database error occurs
     */
    public static boolean isUserOwnsAnyCampaigns(User user) throws DAOException {
        if (user == null) {
            return false;
        }

        for (Campaign campaign : DataManager.getInstance().getDao().getAllCampaigns()) {
            if (campaign.isLimitToGroup() && campaign.getUserGroup() != null && user.equals(campaign.getUserGroup().getOwner())) {
                return true;
            }
        }

        return false;
    }
}
