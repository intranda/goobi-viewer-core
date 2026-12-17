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
package io.goobi.viewer.dao.update;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

import io.goobi.viewer.dao.IDAO;

class GeoMapUpdateTest {

    /**
     * @see GeoMapUpdate#update(IDAO,CMSTemplateManager)
     * @verifies set search scope only for the respective feature set
     */
    @Test
    void update_shouldSetSearchScopeOnlyForTheRespectiveFeatureSet() throws Exception {
        IDAO dao = mock(IDAO.class);
        when(dao.columnsExists("cms_geomap", "solr_query")).thenReturn(false);
        when(dao.columnsExists("cms_geomap_featureset", "aggregate_results")).thenReturn(true);
        when(dao.getNativeQueryResults("SHOW COLUMNS FROM cms_geomap_featureset"))
                .thenReturn(List.of(new Object[] { "featureset_id" }, new Object[] { "aggregate_results" }));
        when(dao.getNativeQueryResults("SELECT * FROM cms_geomap_featureset"))
                .thenReturn(List.of(new Object[] { 1L, true }, new Object[] { 2L, false }));

        Assertions.assertTrue(new GeoMapUpdate().update(dao, null));

        verify(dao).executeUpdate("UPDATE cms_geomap_featureset SET search_scope = \"METADATA\" WHERE featureset_id = 1;");
        verify(dao).executeUpdate("UPDATE cms_geomap_featureset SET search_scope = \"DOCSTRUCTS\" WHERE featureset_id = 2;");
        verify(dao, never()).executeUpdate(ArgumentMatchers.matches("UPDATE cms_geomap_featureset SET search_scope = \"\\w+\";"));
    }
}
