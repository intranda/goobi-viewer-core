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
package io.goobi.viewer.model.viewer.pageloader;

import java.util.Locale;

import jakarta.faces.model.SelectItem;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;

class AbstractPageLoaderTest extends AbstractTest {

    /**
     * @verifies replace numpages placeholder with actual page count in label format
     */
    @Test
    void buildPageLabelTemplate_shouldReplaceNumpagesPlaceholderWithActualPageCountInLabelFormat() throws Exception {
        StructElement se = new StructElement();
        EagerPageLoader loader = new EagerPageLoader(se);
        Assertions.assertEquals("foo 0 bar", loader.buildPageLabelTemplate("foo {numpages} bar", null));
    }

    /**
     * @verifies replace msg key placeholders with translated message values in template
     */
    @Test
    void buildPageLabelTemplate_shouldReplaceMsgKeyPlaceholdersWithTranslatedMessageValuesInTemplate() throws Exception {
        StructElement se = new StructElement();
        EagerPageLoader loader = new EagerPageLoader(se);
        Assertions.assertEquals("1 of 10", loader.buildPageLabelTemplate("1 {msg.of} 10", null));
    }

    /**
     * @see AbstractPageLoader#buildPageSelectItem(String,int,String,Integer,String)
     * @verifies set label from order and orderlabel template and value from order for single page
     */
    @Test
    void buildPageSelectItem_shouldSetLabelFromOrderAndOrderlabelTemplateAndValueFromOrderForSinglePage() throws Exception {
        SelectItem si = AbstractPageLoader.buildPageSelectItem("{order}: {orderlabel}", 1, "one", null, null);
        Assertions.assertNotNull(si);
        Assertions.assertEquals("1: one", si.getLabel());
        Assertions.assertEquals("1", si.getValue());
    }

    /**
     * @see AbstractPageLoader#buildPageSelectItem(String,int,String,Integer,String)
     * @verifies combine both page orders and labels with dash separator for double page item
     */
    @Test
    void buildPageSelectItem_shouldCombineBothPageOrdersAndLabelsWithDashSeparatorForDoublePageItem() throws Exception {
        SelectItem si = AbstractPageLoader.buildPageSelectItem("{order}: {orderlabel}", 1, "one", 2, "two");
        Assertions.assertNotNull(si);
        Assertions.assertEquals("1-2: one - two", si.getLabel());
        Assertions.assertEquals("1-2", si.getValue());
    }

    /**
     * @see AbstractPageLoader#getMediaFormatKey(String)
     * @verifies map m4a subtypes to mp4
     */
    @Test
    void getMediaFormatKey_shouldMapM4aSubtypesToMp4() {
        Assertions.assertEquals("mp4", AbstractPageLoader.getMediaFormatKey("mp4"));
        Assertions.assertEquals("mp4", AbstractPageLoader.getMediaFormatKey("x-m4a"));
        Assertions.assertEquals("mp4", AbstractPageLoader.getMediaFormatKey("m4a"));
    }

    /**
     * @see AbstractPageLoader#getMediaFormatKey(String)
     * @verifies keep other subtypes
     */
    @Test
    void getMediaFormatKey_shouldKeepOtherSubtypes() {
        Assertions.assertEquals("mpeg", AbstractPageLoader.getMediaFormatKey("mpeg"));
        Assertions.assertEquals("ogg", AbstractPageLoader.getMediaFormatKey("ogg"));
        Assertions.assertEquals("webm", AbstractPageLoader.getMediaFormatKey("webm"));
    }

    /**
     * @see AbstractPageLoader#loadPageFromDoc(SolrDocument, String, StructElement, java.util.Map)
     * @verifies list m4a audio file under mp4
     */
    @Test
    void loadPageFromDoc_shouldListM4aAudioFileUnderMp4() {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.ORDER, 1);
        doc.setField(SolrConstants.MIMETYPE, "audio/x-m4a");
        doc.setField(SolrConstants.FILENAME, "00000001.m4a");
        doc.setField(SolrConstants.FILENAME + "_OGG", "00000001.ogg");

        PhysicalElement page = AbstractPageLoader.loadPageFromDoc(doc, "PPN123", null, null);

        Assertions.assertEquals("00000001.m4a", page.getFileNames().get("mp4"));
        Assertions.assertEquals("00000001.ogg", page.getFileNames().get("ogg"));
        Assertions.assertFalse(page.getFileNames().containsKey("x-m4a"));
    }
}
