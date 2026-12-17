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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;

/**
 * Checks that the collection content assist only offers collections with works the caller may list.
 */
@ResourceLock("DataManager")
class ContentAssistResourceBuilderIT extends AbstractDatabaseAndSolrEnabledTest {

    /** Collection of the test index whose only work carries the access condition {@code pdf_locked}, which anonymous callers may not list. */
    private static final String COLLECTION_RESTRICTED_ONLY = "dcaccesscondition.pdflocked";
    /** Collection of the test index that contains open works. */
    private static final String COLLECTION_OPEN = "idxtest";

    @AfterEach
    void resetScenario() {
        AccessScenarios.reset();
    }

    private static List<String> offeredCollections(AccessScenario scenario) throws Exception {
        AccessScenarios.clearCaches();
        AccessScenarios.applyConfiguration(scenario);
        AccessScenarios.bindFacesContext(scenario);
        return new ContentAssistResourceBuilder().getCollections(SolrConstants.DC, "-");
    }

    /**
     * @see ContentAssistResourceBuilder#getCollections(String, String)
     * @verifies not offer collection that contains only inaccessible works
     */
    @Test
    void getCollections_shouldNotOfferCollectionThatContainsOnlyInaccessibleWorks() throws Exception {
        List<String> superuserCollections = offeredCollections(AccessScenario.SUPERUSER);
        assertTrue(superuserCollections.contains(COLLECTION_RESTRICTED_ONLY), superuserCollections.toString());

        List<String> collections = offeredCollections(AccessScenario.ANONYMOUS_EXTERNAL);

        assertTrue(collections.contains(COLLECTION_OPEN), collections.toString());
        assertFalse(collections.contains(COLLECTION_RESTRICTED_ONLY), collections.toString());
    }
}
