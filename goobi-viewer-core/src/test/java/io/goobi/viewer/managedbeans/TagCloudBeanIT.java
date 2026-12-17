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

import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Checks that the session-cached tag cloud follows a change of the logged-in user.
 */
@ResourceLock("DataManager")
class TagCloudBeanIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String CONFIG_SAMPLE_SIZE = "tagclouds.sampleSizes.MD_TITLE";

    private int originalSampleSize;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY));
    }

    @BeforeEach
    void sampleAllRecords() {
        originalSampleSize = DataManager.getInstance().getConfiguration().getTagCloudSampleSize("MD_TITLE");
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_SAMPLE_SIZE, Integer.MAX_VALUE);
    }

    @AfterEach
    void resetScenario() {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_SAMPLE_SIZE, originalSampleSize);
        AccessScenarios.reset();
    }

    /**
     * @see BeanUtils#wipeSessionAttributes(HttpSession)
     * @verifies drop tag cloud lists computed for the previous user
     */
    @Test
    void wipeSessionAttributes_shouldDropTagCloudListsComputedForThePreviousUser() throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(AccessScenario.SUPERUSER);
        TagCloudBean bean = new TagCloudBean();
        AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
        Set<String> anonymousTags = tags(bean);

        HttpServletRequest superuserRequest = AccessScenarios.request(AccessScenario.SUPERUSER);
        HttpSession session = superuserRequest.getSession(false);
        session.setAttribute("tagCloudBean", bean);
        AccessScenarios.bindFacesContext(AccessScenario.SUPERUSER);
        Set<String> superuserTags = tags(new TagCloudBean());
        assertNotEquals(anonymousTags, superuserTags, "Precondition: the superuser sees other term frequencies than an anonymous client");
        assertEquals(anonymousTags, tags(bean), "Precondition: the tag cloud is cached in the session");

        BeanUtils.wipeSessionAttributes(session);

        assertEquals(superuserTags, tags(bean));
    }

    /**
     * Returns the tags of the title tag cloud as name and frequency.
     */
    private static Set<String> tags(TagCloudBean bean) throws Exception {
        return bean.getTags("MD_TITLE", false, 0, null).stream().map(tag -> tag.getName() + ":" + tag.getSize()).collect(Collectors.toSet());
    }
}
