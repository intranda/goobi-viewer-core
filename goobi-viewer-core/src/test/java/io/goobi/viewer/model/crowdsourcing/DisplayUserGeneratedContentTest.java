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
package io.goobi.viewer.model.crowdsourcing;

import java.net.URI;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.intranda.api.annotation.wa.Dataset;
import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.crowdsourcing.DisplayUserGeneratedContent.ContentType;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;

class DisplayUserGeneratedContentTest extends AbstractSolrEnabledTest {

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractSolrEnabledTest.setUpClass();
    }

    /**
     * @see DisplayUserGeneratedContent#generateUgcLabel(StructElement)
     * @verifies return label field value if document is not an annotation
     */
    @Test
    void generateUgcLabel_shouldReturnLabelFieldValueIfDocumentIsNotAnAnnotation() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "204");
        doc.setField(SolrConstants.DOCTYPE, SolrConstants.DocType.METADATA.name());
        doc.setField(SolrConstants.LABEL, "Fallback Label");
        doc.setField("MD_TEXT", "not the label");

        Assertions.assertEquals("Fallback Label", DisplayUserGeneratedContent.generateUgcLabel(new StructElement("204", doc)));
    }

    private static DisplayUserGeneratedContent fromDataset(String ugcType) {
        Dataset dataset = new Dataset(URI.create("https://example.org/body/1"));
        dataset.setUgcType(ugcType);
        dataset.setData("MD_LASTNAME", "Doe");
        dataset.setData("MD_FIRSTNAME", "John");
        CrowdsourcingAnnotation a = new CrowdsourcingAnnotation();
        a.setBody(new ObjectMapper().valueToTree(dataset).toString());
        return new DisplayUserGeneratedContent(a);
    }

    /**
     * @verifies map dataset ugcType to content type
     */
    @Test
    void constructor_shouldMapDatasetUgcTypeToContentType() {
        Assertions.assertEquals(ContentType.PERSON, fromDataset("PERSON").getType());
        Assertions.assertEquals(ContentType.CORPORATION, fromDataset("CORPORATION").getType());
        Assertions.assertEquals(ContentType.ADDRESS, fromDataset("ADDRESS").getType());
        Assertions.assertEquals(ContentType.PICTURE, fromDataset("PICTURE").getType());
        Assertions.assertEquals("user", fromDataset("PERSON").getIconName());
        Assertions.assertEquals("home", fromDataset("CORPORATION").getIconName());
        Assertions.assertEquals("mail", fromDataset("ADDRESS").getIconName());
        Assertions.assertEquals("photo", fromDataset("PICTURE").getIconName());
        Assertions.assertEquals(ContentType.DATASET, fromDataset(null).getType());
        Assertions.assertEquals(ContentType.DATASET, fromDataset("UNKNOWN").getType());
        Assertions.assertEquals(ContentType.PERSON, fromDataset(" person ").getType());
    }

    /**
     * @verifies list dataset fields for module types
     */
    @Test
    void getLabel_shouldListDatasetFieldsForModuleTypes() {
        for (String type : new String[] { "PERSON", "CORPORATION", "ADDRESS", "PICTURE", null }) {
            String label = fromDataset(type).getLabel();
            Assertions.assertTrue(label.contains("Doe") && label.contains("John"), type + ": " + label);
        }
    }
}
