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
package io.goobi.viewer.model.toc;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.NEWSPAPER_GROUP;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_CHAPTER_LOGID;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN_WORK_RESTRICTED_CHAPTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that the table of contents lists exactly the sections the request may list.
 */
@ResourceLock("DataManager")
class TocMakerAccessIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String RESTRICTED_CHAPTER_LOGID = "LOG_0002";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN_WORK_RESTRICTED_CHAPTER, NEWSPAPER_GROUP, ISSUE_1902_01_02));
    }

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    private static List<TOCElement> toc(AccessScenario scenario, String pi)
            throws PresentationException, IndexUnreachableException, DAOException {
        AccessScenarios.reset();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
        String iddoc = DataManager.getInstance().getSearchIndex().getIddocFromIdentifier(pi);
        assertNotNull(iddoc);

        Map<String, List<TOCElement>> toc = TocMaker.generateToc(new TOC(), new StructElement(iddoc), false, "image/tiff", 1, -1);
        return toc.get(StringConstants.DEFAULT_NAME);
    }

    private static List<String> tocLogIds(AccessScenario scenario)
            throws PresentationException, IndexUnreachableException, DAOException {
        List<String> logIds = new ArrayList<>();
        for (TOCElement element : toc(scenario, OPEN_WORK_RESTRICTED_CHAPTER)) {
            logIds.add(element.getLogId());
        }
        return logIds;
    }

    private static List<String> groupMemberPis(AccessScenario scenario)
            throws PresentationException, IndexUnreachableException, DAOException {
        List<String> pis = new ArrayList<>();
        for (TOCElement element : toc(scenario, NEWSPAPER_GROUP)) {
            pis.add(element.getTopStructPi());
        }
        return pis;
    }

    /**
     * @see TocMaker#generateToc(TOC, StructElement, boolean, String, int, int)
     * @verifies omit inaccessible sections anonymously
     */
    @Test
    void generateToc_shouldOmitInaccessibleSectionsAnonymously() throws Exception {
        List<String> logIds = tocLogIds(AccessScenario.ANONYMOUS_EXTERNAL);

        assertTrue(logIds.contains(OPEN_CHAPTER_LOGID), logIds.toString());
        assertFalse(logIds.contains(RESTRICTED_CHAPTER_LOGID), logIds.toString());
    }

    /**
     * @see TocMaker#generateToc(TOC, StructElement, boolean, String, int, int)
     * @verifies list all sections for licensed user
     */
    @Test
    void generateToc_shouldListAllSectionsForLicensedUser() throws Exception {
        List<String> superuserLogIds = tocLogIds(AccessScenario.SUPERUSER);
        assertTrue(superuserLogIds.contains(RESTRICTED_CHAPTER_LOGID), superuserLogIds.toString());

        assertEquals(superuserLogIds, tocLogIds(AccessScenario.USER_LICENSED));
    }

    /**
     * @see TocMaker#generateToc(TOC, StructElement, boolean, String, int, int)
     * @verifies list all group members for licensed user
     */
    @Test
    void generateToc_shouldListAllGroupMembersForLicensedUser() throws Exception {
        List<String> superuserPis = groupMemberPis(AccessScenario.SUPERUSER);
        assertTrue(superuserPis.contains(ISSUE_1902_01_02), superuserPis.toString());
        assertFalse(groupMemberPis(AccessScenario.ANONYMOUS_EXTERNAL).contains(ISSUE_1902_01_02));

        assertEquals(superuserPis, groupMemberPis(AccessScenario.USER_LICENSED));
    }
}
