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
package io.goobi.viewer.model.cms.pages.content.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.Mockito;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.cms.pages.content.CMSContent;
import io.goobi.viewer.model.cms.pages.content.PersistentCMSComponent;
import io.goobi.viewer.solr.SolrSearchIndex;

@Execution(ExecutionMode.CONCURRENT)
class CMSStatisticsFilterContentTest {

    /**
     * @see CMSStatisticsFilterContent#copy()
     * @verifies produce an independent copy with same filter query
     * @verifies copy logarithmic scale flag
     */
    @Test
    void copy_shouldProduceAnIndependentCopyWithSameFilterQueryAndLogarithmicScale() {
        CMSStatisticsFilterContent orig = new CMSStatisticsFilterContent();
        orig.setFilterQuery("DC:zeitschriften");
        orig.setLogarithmicScale(true);

        CMSContent copy = orig.copy();

        assertNotSame(orig, copy);
        assertEquals("DC:zeitschriften", ((CMSStatisticsFilterContent) copy).getFilterQuery());
        assertTrue(((CMSStatisticsFilterContent) copy).isLogarithmicScale());
        // Mutate the copy and verify the original is unaffected — guards against shared-state copies.
        ((CMSStatisticsFilterContent) copy).setFilterQuery("DC:other");
        ((CMSStatisticsFilterContent) copy).setLogarithmicScale(false);
        assertEquals("DC:zeitschriften", orig.getFilterQuery());
        assertTrue(orig.isLogarithmicScale());
    }

    /**
     * @see CMSStatisticsFilterContent#isEmpty()
     * @verifies return false even with blank filter query
     */
    @Test
    void isEmpty_shouldReturnFalseEvenWithBlankFilterQuery() {
        CMSStatisticsFilterContent c = new CMSStatisticsFilterContent();
        // Blank filter is a valid "no constraint" state — the content must still render its editor, so it is not empty.
        assertFalse(c.isEmpty());
    }

    @Test
    void getBackendComponentName_shouldReturnStatisticsFilter() {
        assertEquals("statisticsFilter", new CMSStatisticsFilterContent().getBackendComponentName());
    }

    /**
     * @see CMSStatisticsFilterContent#isFilterAccepted()
     * @verifies accept blank filter
     */
    @Test
    void isFilterAccepted_shouldAcceptBlankFilter() {
        CMSStatisticsFilterContent content = new CMSStatisticsFilterContent();
        assertTrue(content.isFilterAccepted());
        content.setFilterQuery(" ");
        assertTrue(content.isFilterAccepted());
    }

    /**
     * @see CMSStatisticsFilterContent#isFilterAccepted()
     * @verifies reject filter outside the grammar
     */
    @Test
    void isFilterAccepted_shouldRejectFilterOutsideTheGrammar() {
        CMSStatisticsFilterContent content = new CMSStatisticsFilterContent();
        PersistentCMSComponent component = new PersistentCMSComponent();
        component.setId(17L);
        content.setOwningComponent(component);
        content.setFilterQuery("{!join from=PI_TOPSTRUCT to=PI}DC:zeitschriften");
        assertFalse(content.isFilterAccepted());
        assertFalse(content.isFilterAccepted());
    }

    /**
     * @see CMSStatisticsFilterContent#isFilterAccepted()
     * @verifies not report component if the index is unreachable
     */
    @Test
    @ResourceLock("DataManager")
    void isFilterAccepted_shouldNotReportComponentIfTheIndexIsUnreachable() throws Exception {
        SolrSearchIndex previousIndex = DataManager.getInstance().getSearchIndex();
        try {
            CMSStatisticsFilterContent content = new CMSStatisticsFilterContent();
            PersistentCMSComponent component = new PersistentCMSComponent();
            component.setId(4711L);
            content.setOwningComponent(component);
            content.setFilterQuery("UNKNOWNFIELD:a");

            SolrSearchIndex unreachable = Mockito.mock(SolrSearchIndex.class);
            Mockito.when(unreachable.getAllFieldNames()).thenThrow(new IndexUnreachableException("unreachable"));
            Mockito.when(unreachable.getAllBooleanFieldNames()).thenThrow(new IndexUnreachableException("unreachable"));
            DataManager.getInstance().injectSearchIndex(unreachable);
            assertFalse(content.isFilterAccepted());
            assertFalse(CMSStatisticsFilterContent.isReported(4711L));

            SolrSearchIndex reachable = Mockito.mock(SolrSearchIndex.class);
            Mockito.when(reachable.getAllFieldNames()).thenReturn(List.of("DC"));
            Mockito.when(reachable.getAllBooleanFieldNames()).thenReturn(List.of());
            DataManager.getInstance().injectSearchIndex(reachable);
            assertFalse(content.isFilterAccepted());
            assertTrue(CMSStatisticsFilterContent.isReported(4711L));
        } finally {
            DataManager.getInstance().injectSearchIndex(previousIndex);
        }
    }
}
