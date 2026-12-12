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
package io.goobi.viewer.model.iiif.presentation.v3.builder;

import java.net.URI;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.intranda.api.iiif.presentation.v3.Manifest3;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

class ManifestBuilderIT extends AbstractDatabaseAndSolrEnabledTest {

    /**
     * @see ManifestBuilder#build(String)
     * @verifies throw ContentNotFoundException if no document found
     */
    @Test
    void build_shouldThrowContentNotFoundExceptionIfNoDocumentFound() {
        ManifestBuilder builder = new ManifestBuilder(new ApiUrls(""), null);
        Assertions.assertThrows(ContentNotFoundException.class, () -> builder.build("idxtest_unbekannt"));
    }

    /**
     * @see ManifestBuilder#addAnchor(Manifest3,String)
     * @verifies add anchor if it may be listed
     */
    @Test
    void addAnchor_shouldAddAnchorIfItMayBeListed() throws Exception {
        Manifest3 manifest = new Manifest3(URI.create("https://viewer.goobi.io/api/v2/records/volume/manifest/"));
        new ManifestBuilder(new ApiUrls(""), null).addAnchor(manifest, IndexTestRecords.OPEN);
        Assertions.assertNotNull(manifest.getWithin());
        Assertions.assertEquals(1, manifest.getWithin().size());
    }

    /**
     * @see ManifestBuilder#addAnchor(Manifest3,String)
     * @verifies omit anchor if it may not be listed
     */
    @Test
    void addAnchor_shouldOmitAnchorIfItMayNotBeListed() throws Exception {
        Manifest3 manifest = new Manifest3(URI.create("https://viewer.goobi.io/api/v2/records/volume/manifest/"));
        // Without a request the anonymous access condition applies
        new ManifestBuilder(new ApiUrls(""), null).addAnchor(manifest, IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER);
        Assertions.assertTrue(manifest.getWithin() == null || manifest.getWithin().isEmpty());
    }
}
