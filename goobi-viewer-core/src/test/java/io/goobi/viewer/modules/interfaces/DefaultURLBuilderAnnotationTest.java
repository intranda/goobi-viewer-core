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
package io.goobi.viewer.modules.interfaces;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.model.search.BrowseElement;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.solr.SolrConstants.DocType;

class DefaultURLBuilderAnnotationTest extends AbstractTest {

    /**
     * @verifies return view object for annotation
     * @see DefaultURLBuilder#getPageType(BrowseElement)
     */
    @Test
    void getPageType_shouldReturnViewObjectForAnnotation() {
        BrowseElement ele = Mockito.mock(BrowseElement.class);
        Mockito.when(ele.getDocType()).thenReturn(DocType.ANNOTATION);
        Mockito.when(ele.determinePageType()).thenReturn(PageType.viewToc);
        Assertions.assertEquals(PageType.viewObject, new DefaultURLBuilder().getPageType(ele));
    }
}
