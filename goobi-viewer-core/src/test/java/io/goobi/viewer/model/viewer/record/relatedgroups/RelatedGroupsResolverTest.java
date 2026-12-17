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
package io.goobi.viewer.model.viewer.record.relatedgroups;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.Map;

import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.ImageDeliveryBean;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.ViewManager;
import io.goobi.viewer.solr.access.IndexAccess;

class RelatedGroupsResolverTest {

    private static final String ANCHOR_PI = "PI_ANCHOR_NEWSPAPER";

    private IndexAccess searchIndex;
    private DataManager dataManager;
    private ViewManager viewManager;
    private StructElement topStruct;
    private MockedStatic<SearchHelper> searchHelperStatic;
    private MockedStatic<IndexAccess> indexAccessStatic;

    @BeforeEach
    void setUp() throws Exception {
        searchIndex = mock(IndexAccess.class);
        when(searchIndex.search(anyString(), anyInt(), any(), anyList())).thenReturn(new SolrDocumentList());
        Configuration config = mock(Configuration.class);
        when(config.getSidebarWidgetRelatedGroupsMaxResults()).thenReturn(10);
        dataManager = mock(DataManager.class);
        when(dataManager.getConfiguration()).thenReturn(config);

        topStruct = mock(StructElement.class);
        when(topStruct.getPi()).thenReturn("PI_VOLUME");
        when(topStruct.isAnchorChild()).thenReturn(true);
        viewManager = mock(ViewManager.class);
        when(viewManager.getTopStructElement()).thenReturn(topStruct);
        when(viewManager.getAnchorPi()).thenReturn(ANCHOR_PI);

        searchHelperStatic = mockStatic(SearchHelper.class);
        searchHelperStatic.when(() -> SearchHelper.getScopeSuffixes(false, true, true)).thenReturn("");
        indexAccessStatic = mockStatic(IndexAccess.class);
        indexAccessStatic.when(IndexAccess::filtered).thenReturn(searchIndex);
    }

    @AfterEach
    void tearDown() {
        searchHelperStatic.close();
        indexAccessStatic.close();
    }

    /**
     * @see RelatedGroupsResolver#resolve(ViewManager)
     * @verifies not query the anchor as a group if a group id equals the anchor pi
     */
    @Test
    void resolve_shouldNotQueryTheAnchorAsAGroupIfAGroupIdEqualsTheAnchorPi() throws Exception {
        // A newspaper volume whose GROUPID_NEWSPAPER points at its own anchor
        when(topStruct.getGroupMemberships()).thenReturn(Map.of("GROUPID_NEWSPAPER", ANCHOR_PI));
        when(topStruct.getGroupMembershipsExcludingAnchor()).thenReturn(Collections.emptyMap());

        String query = resolveAndCaptureQuery();

        assertTrue(query.contains("PI_ANCHOR:" + ANCHOR_PI), query);
        assertFalse(query.contains("PI:(" + ANCHOR_PI + ")"), query);
    }

    /**
     * @see RelatedGroupsResolver#resolve(ViewManager)
     * @verifies query groups other than the anchor
     */
    @Test
    void resolve_shouldQueryGroupsOtherThanTheAnchor() throws Exception {
        when(topStruct.getGroupMemberships()).thenReturn(Map.of("GROUPID_NEWSPAPER", ANCHOR_PI, "GROUPID_SERIES", "PI_SERIES"));
        when(topStruct.getGroupMembershipsExcludingAnchor()).thenReturn(Map.of("GROUPID_SERIES", "PI_SERIES"));

        String query = resolveAndCaptureQuery();

        assertTrue(query.contains("PI:(PI_SERIES)"), query);
    }

    private String resolveAndCaptureQuery() throws Exception {
        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            new RelatedGroupsResolver(mock(ImageDeliveryBean.class)).resolve(viewManager);
        }
        ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
        verify(searchIndex).search(queryCaptor.capture(), anyInt(), any(), anyList());
        return queryCaptor.getValue();
    }
}
