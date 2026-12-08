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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.model.crowdsourcing.DisplayUserGeneratedContent;

/**
 * Tests for access checks of annotation content that need no Solr index.
 */
class ContentBeanAccessQueryTest extends AbstractTest {

    /**
     * @verifies query by iddoc for annotations
     * @see ContentBean#getAccessQuery(DisplayUserGeneratedContent)
     */
    @Test
    void getAccessQuery_shouldQueryByIddocForAnnotations() {
        DisplayUserGeneratedContent content = new DisplayUserGeneratedContent();
        content.setPi("PI 1");
        content.setId("a-1");
        Assertions.assertEquals("+IDDOC:ANNOTATION_PI\\ 1_a\\-1", ContentBean.getAccessQuery(content));
    }

    /**
     * @verifies return null if id or pi missing
     * @see ContentBean#getAccessQuery(DisplayUserGeneratedContent)
     */
    @Test
    void getAccessQuery_shouldReturnNullIfIdOrPiMissing() {
        DisplayUserGeneratedContent content = new DisplayUserGeneratedContent();
        content.setPi("PI 1");
        Assertions.assertNull(ContentBean.getAccessQuery(content));
        content.setPi(null);
        content.setId("a-1");
        Assertions.assertNull(ContentBean.getAccessQuery(content));
        content.setPi(" ");
        Assertions.assertNull(ContentBean.getAccessQuery(content));
    }
}
