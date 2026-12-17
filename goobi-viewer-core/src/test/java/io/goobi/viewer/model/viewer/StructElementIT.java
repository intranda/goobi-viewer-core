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
package io.goobi.viewer.model.viewer;

import java.util.Collections;
import java.util.Map;

import jakarta.faces.component.UIViewRoot;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.ContextMocker;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

class StructElementIT extends AbstractDatabaseAndSolrEnabledTest {

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(StructElementIT.class);

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();

        FacesContext facesContext = ContextMocker.mockFacesContext();
        ExternalContext externalContext = Mockito.mock(ExternalContext.class);
        //        ServletContext servletContext = Mockito.mock(ServletContext.class);
        UIViewRoot viewRoot = Mockito.mock(UIViewRoot.class);

        Mockito.when(facesContext.getExternalContext()).thenReturn(externalContext);
        //        Mockito.when(externalContext.getContext()).thenReturn(servletContext);
        //        Mockito.when(facesContext.getViewRoot()).thenReturn(viewRoot);
        //        Mockito.when(viewRoot.getLocale()).thenReturn(Locale.GERMAN);
    }

    /**
     * @see StructElement#createStub()
     * @verifies copy all fields including PI, logid, doctype, label, and metadata to stub
     */
    @Test
    void createStub_shouldCopyAllFieldsIncludingPILogidDoctypeLabelAndMetadataToStub() throws Exception {
        String iddoc = DataManager.getInstance().getSearchIndex().getIddocByLogid(PI_KLEIUNIV, "LOG_0002");
        Assertions.assertNotNull(iddoc);

        StructElement element = new StructElement(iddoc);
        StructElementStub stub = element.createStub();
        Assertions.assertEquals(element.getLuceneId(), stub.getLuceneId());
        Assertions.assertEquals(element.getPi(), stub.getPi());
        Assertions.assertEquals(element.getLogid(), stub.getLogid());
        Assertions.assertEquals(element.getDocStructType(), stub.getDocStructType());
        Assertions.assertEquals(DocType.DOCSTRCT, stub.getDocType());
        Assertions.assertEquals(element.getSourceDocFormat(), stub.getSourceDocFormat());
        Assertions.assertEquals(element.getImageNumber(), stub.getImageNumber());
        Assertions.assertEquals(element.isAnchor(), stub.isAnchor());
        Assertions.assertNotNull(element.getLabel());
        Assertions.assertEquals(element.getLabel(), stub.getLabel());
        Assertions.assertEquals(element.getMetadataFields().size(), stub.getMetadataFields().size());

    }

    /**
     * @verifies return parent StructElement with matching Lucene ID for child element
     */
    @Test
    void getParent_shouldReturnParentStructElementWithMatchingLuceneIDForChildElement() throws Exception {
        String iddoc = DataManager.getInstance().getSearchIndex().getIddocByLogid(PI_KLEIUNIV, "LOG_0002");
        Assertions.assertNotNull(iddoc);

        StructElement element = new StructElement(iddoc);
        StructElement parent = element.getParent();
        Assertions.assertNotNull(parent);
        Assertions.assertEquals(iddocKleiuniv, parent.getLuceneId());
    }

    /**
     * @see StructElement#getParent()
     * @verifies use preloaded anchor document without querying Solr
     */
    @Test
    void getParent_shouldUsePreloadedAnchorDocumentWithoutQueryingSolr() throws Exception {
        SolrDocument volumeDoc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc("+" + SolrConstants.ISWORK + ":true +" + SolrConstants.PI_PARENT + ":*", null);
        Assertions.assertNotNull(volumeDoc, "test index must contain volumes");
        String parentPi = (String) volumeDoc.getFieldValue(SolrConstants.PI_PARENT);
        SolrDocument anchorDoc = DataManager.getInstance().getSearchIndex().getFirstDoc(SolrConstants.PI + ":\"" + parentPi + "\"", null);
        StructElement se = new StructElement((String) volumeDoc.getFieldValue(SolrConstants.IDDOC), volumeDoc);
        se.setPreloadedAnchorDoc(anchorDoc);
        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        StructElement parent = se.getParent();

        Assertions.assertEquals(parentPi, parent.getPi());
        Assertions.assertTrue(parent.isAnchor());
        // Neither the anchor document nor its SHAPE metadata are queried
        Mockito.verifyNoInteractions(spy);
    }

    /**
     * @see StructElement#getParent()
     * @verifies return null if preloaded anchor document is null
     */
    @Test
    void getParent_shouldReturnNullIfPreloadedAnchorDocumentIsNull() throws Exception {
        SolrDocument volumeDoc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc("+" + SolrConstants.ISWORK + ":true +" + SolrConstants.PI_PARENT + ":*", null);
        Assertions.assertNotNull(volumeDoc, "test index must contain volumes");
        StructElement se = new StructElement((String) volumeDoc.getFieldValue(SolrConstants.IDDOC), volumeDoc);
        se.setPreloadedAnchorDoc(null);

        Assertions.assertNull(se.getParent());
    }

    /**
     * @see StructElement#getParent()
     * @verifies return null if anchor may not be listed
     */
    @Test
    void getParent_shouldReturnNullIfAnchorMayNotBeListed() throws Exception {
        // Without a request the anonymous access condition applies
        Assertions.assertNull(volumeWithParent(IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER).getParent());

        StructElement parent = volumeWithParent(IndexTestRecords.OPEN).getParent();
        Assertions.assertNotNull(parent);
        Assertions.assertEquals(IndexTestRecords.OPEN, parent.getPi());
    }

    /**
     * Creates a volume whose PI_PARENT points to the given record.
     */
    static StructElement volumeWithParent(String parentPi) throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "volume-of-" + parentPi);
        doc.setField(SolrConstants.PI, "volume_of_" + parentPi);
        doc.setField(SolrConstants.PI_TOPSTRUCT, "volume_of_" + parentPi);
        doc.setField(SolrConstants.DOCTYPE, DocType.DOCSTRCT.name());
        doc.setField(SolrConstants.DOCSTRCT, "volume");
        doc.setField(SolrConstants.ISWORK, true);
        doc.setField(SolrConstants.PI_PARENT, parentPi);
        return new StructElement("volume-of-" + parentPi, doc, Collections.emptyList());
    }

    /**
     * @see StructElement#getParent()
     * @verifies return null if parent IDDOC does not exist
     */
    @Test
    void getParent_shouldReturnNullIfParentIDDOCDoesNotExist() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "child-of-missing-parent");
        doc.setField(SolrConstants.DOCTYPE, DocType.DOCSTRCT.name());
        doc.setField(SolrConstants.IDDOC_PARENT, "1603570634117");
        StructElement se = new StructElement("child-of-missing-parent", doc);

        Assertions.assertNull(se.getParent());
    }

    /**
     * @see StructElement#StructElement(String,SolrDocument,SolrDocument)
     * @verifies merge PI_PARENT from docToMerge
     */
    @Test
    void StructElement_shouldMergePI_PARENTFromDocToMerge() throws Exception {
        SolrDocument volumeDoc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc("+" + SolrConstants.ISWORK + ":true +" + SolrConstants.PI_PARENT + ":*", null);
        Assertions.assertNotNull(volumeDoc, "test index must contain volumes");
        String parentPi = (String) volumeDoc.getFieldValue(SolrConstants.PI_PARENT);
        // Page docs carry IDDOC_OWNER but neither PI_PARENT nor IDDOC_PARENT
        SolrDocument pageDoc = new SolrDocument();
        pageDoc.setField(SolrConstants.IDDOC, "page-of-volume");
        pageDoc.setField(SolrConstants.DOCTYPE, DocType.PAGE.name());
        pageDoc.setField(SolrConstants.IDDOC_OWNER, volumeDoc.getFieldValue(SolrConstants.IDDOC));

        StructElement se = new StructElement("page-of-volume", pageDoc, volumeDoc);

        Assertions.assertEquals(parentPi, se.getMetadataValue(SolrConstants.PI_PARENT));
        StructElement parent = se.getParent();
        Assertions.assertNotNull(parent);
        Assertions.assertEquals(parentPi, parent.getPi());
    }

    /**
     * @verifies return true if current record is volume
     */
    @Test
    void isAnchorChild_shouldReturnTrueIfCurrentRecordIsVolume() throws Exception {
        String iddoc = DataManager.getInstance().getSearchIndex().getIddocFromIdentifier("306653648_1891");
        Assertions.assertNotNull(iddoc);

        StructElement element = new StructElement(iddoc);
        Assertions.assertTrue(element.isAnchorChild());
    }

    /**
     * @see StructElement#isAnchorChild()
     * @verifies return false if current record is not volume
     */
    @Test
    void isAnchorChild_shouldReturnFalseIfCurrentRecordIsNotVolume() throws Exception {
        StructElement element = new StructElement(iddocKleiuniv);
        Assertions.assertFalse(element.isAnchorChild());
    }

    /**
     * @see StructElement#getGroupMembershipsExcludingAnchor()
     * @verifies remove entries whose value equals the anchor pi
     */
    @Test
    void getGroupMembershipsExcludingAnchor_shouldRemoveEntriesWhoseValueEqualsTheAnchorPi() throws Exception {
        // Indexer pipelines sometimes emit a GROUPID_* field with the same value as
        // PI_ANCHOR / PI_PARENT (e.g. GROUPID_NEWSPAPER on a record that already has a
        // PI_PARENT-based anchor relationship). The raw map is preserved for callers that
        // depend on it; the deduped getter must drop the redundant entry so widgets that
        // render both a "group" listing and an "anchor" link don't show the same target twice.
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "test-iddoc");
        doc.setField(SolrConstants.PI, "test_volume");
        doc.setField(SolrConstants.DOCSTRCT, "volume");
        doc.setField(SolrConstants.PI_PARENT, "test_anchor");
        doc.setField("GROUPID_NEWSPAPER", "test_anchor");

        StructElement element = new StructElement("test-iddoc", doc);
        Assertions.assertEquals(1, element.getGroupMemberships().size(), "raw map keeps the entry");
        Assertions.assertTrue(element.getGroupMembershipsExcludingAnchor().isEmpty(), "deduped map drops anchor-equal entry");
    }

    /**
     * @see StructElement#getGroupMembershipsExcludingAnchor()
     * @verifies return all entries when no anchor pi is known
     */
    @Test
    void getGroupMembershipsExcludingAnchor_shouldReturnAllEntriesWhenNoAnchorPiIsKnown() throws Exception {
        // A standalone group member (no PI_PARENT/PI_ANCHOR) must still expose its
        // GROUPID_* entries through the deduped getter — there's nothing to filter against.
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "test-iddoc");
        doc.setField(SolrConstants.PI, "test_volume");
        doc.setField(SolrConstants.DOCSTRCT, "volume");
        doc.setField("GROUPID_SERIES", "test_series");

        StructElement element = new StructElement("test-iddoc", doc);
        Map<String, String> deduped = element.getGroupMembershipsExcludingAnchor();
        Assertions.assertEquals(1, deduped.size());
        Assertions.assertEquals("test_series", deduped.get("GROUPID_SERIES"));
    }

    /**
     * @see StructElement#getImageUrl(int,int,int,boolean,boolean)
     * @verifies return IIIF image URL with given width and height constraints
     */
    @Test
    void getImageUrl_shouldReturnIIIFImageURLWithGivenWidthAndHeightConstraints() throws Exception {
        StructElement element = new StructElement(iddocKleiuniv);
        Assertions.assertEquals(
                TestUtils.APPLICATION_ROOT_URL + "api/v1/records/" + PI_KLEIUNIV + "/files/images/00000001.tif/full/!600,800/0/default.jpg",
                element.getImageUrl(600, 800));
    }

    /**
     * @verifies return top level struct element different from child element with expected lucene i d
     */
    @Test
    void getTopStruct_shouldReturnTopLevelStructElementDifferentFromChildElementWithExpectedLuceneID() throws Exception {
        String iddoc = DataManager.getInstance().getSearchIndex().getIddocByLogid(PI_KLEIUNIV, "LOG_0002");
        Assertions.assertNotNull(iddoc);

        StructElement element = new StructElement(iddoc);
        StructElement topStruct = element.getTopStruct();
        Assertions.assertNotNull(topStruct);
        Assertions.assertNotEquals(element, topStruct);
        Assertions.assertEquals(iddocKleiuniv, topStruct.getLuceneId());
    }

    /**
     * @see StructElement#getTopStruct()
     * @verifies return self if topstruct
     */
    @Test
    void getTopStruct_shouldReturnSelfIfTopstruct() throws Exception {
        StructElement element = new StructElement(iddocKleiuniv);
        Assertions.assertTrue(element.isWork());
        StructElement topStruct = element.getTopStruct();
        Assertions.assertEquals(element, topStruct);
        Assertions.assertEquals(iddocKleiuniv, topStruct.getLuceneId());
    }

    /**
     * @verifies return self if anchor
     */
    @Test
    void getTopStruct_shouldReturnSelfIfAnchor() throws Exception {
        String iddoc = DataManager.getInstance().getSearchIndex().getIddocFromIdentifier("168714434");
        Assertions.assertNotNull(iddoc);
        StructElement element = new StructElement(iddoc);
        Assertions.assertTrue(element.isAnchor());
        StructElement topStruct = element.getTopStruct();
        Assertions.assertEquals(element, topStruct);
        Assertions.assertEquals(iddoc, topStruct.getLuceneId());
    }

    /**
     * @verifies return self if group
     */
    @Test
    void getTopStruct_shouldReturnSelfIfGroup() throws Exception {
        String iddoc = DataManager.getInstance().getSearchIndex().getIddocFromIdentifier("AC00906132");
        Assertions.assertNotNull(iddoc);
        StructElement element = new StructElement(iddoc);
        Assertions.assertTrue(element.isGroup());
        StructElement topStruct = element.getTopStruct();
        Assertions.assertEquals(element, topStruct);
        Assertions.assertEquals(iddoc, topStruct.getLuceneId());
    }

    /**
     * @verifies return correct value
     */
    @Test
    void getFirstVolumeFieldValue_shouldReturnCorrectValue() throws Exception {
        SolrDocument doc = DataManager.getInstance().getSearchIndex().getFirstDoc(SolrConstants.PI + ":306653648", null);
        Assertions.assertNotNull(doc);
        StructElement element = new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
        Assertions.assertEquals("306653648_1891", element.getFirstVolumeFieldValue(SolrConstants.PI));
    }

    /**
     * @see StructElement#getFirstVolumeFieldValue(String)
     * @verifies return null if StructElement not anchor
     */
    @Test
    void getFirstVolumeFieldValue_shouldReturnNullIfStructElementNotAnchor() throws Exception {
        StructElement element = new StructElement("1387459017772");
        Assertions.assertNull(element.getFirstVolumeFieldValue(SolrConstants.MIMETYPE));
    }

    /**
     * @see StructElement#getFirstVolumeFieldValue(String)
     * @verifies throw IllegalArgumentException if field is null
     */
    @Test
    void getFirstVolumeFieldValue_shouldThrowIllegalArgumentExceptionIfFieldIsNull() throws Exception {
        StructElement element = new StructElement("1387459017772");
        Assertions.assertThrows(IllegalArgumentException.class, () -> element.getFirstVolumeFieldValue(null));
    }

    /**
     * @verifies return true if element has children
     * @see StructElement#isHasChildren()
     */
    @Test
    void isHasChildren_shouldReturnTrueIfElementHasChildren() throws Exception {
        StructElement element = new StructElement(iddocKleiuniv);
        Assertions.assertTrue(element.isHasChildren());
    }

    /**
     * @see StructElement#getGroupLabel(String,String)
     * @verifies return altValue of no label was found
     */
    @Test
    void getGroupLabel_shouldReturnAltValueOfNoLabelWasFound() throws Exception {
        StructElement element = new StructElement("1");
        Assertions.assertEquals("alt", element.getGroupLabel("id10T", "alt"));
    }

    /**
     * @see StructElement#getPi()
     * @verifies return pi if topstruct
     */
    @Test
    void getPi_shouldReturnPiIfTopstruct() throws Exception {
        StructElement element = new StructElement(iddocKleiuniv);
        Assertions.assertEquals(PI_KLEIUNIV, element.getPi());
    }

    /**
     * @verifies retriveve pi from topstruct if not topstruct
     */
    @Test
    void getPi_shouldRetrivevePiFromTopstructIfNotTopstruct() throws Exception {
        String iddoc = DataManager.getInstance().getSearchIndex().getIddocByLogid(PI_KLEIUNIV, "LOG_0002");
        Assertions.assertNotNull(iddoc);

        StructElement element = new StructElement(iddoc);
        Assertions.assertEquals(PI_KLEIUNIV, element.getPi());
    }

    /**
     * @verifies populate groupMemberships even if field is also in ancestorIdentifierFields
     */
    @Test
    void init_shouldPopulateGroupMembershipsEvenIfFieldIsAlsoInAncestorIdentifierFields() throws Exception {
        // GROUPID_1 is configured in both ancestorIdentifierFields and recordGroupIdentifierFields
        // in config_viewer.test.xml, simulating the production setup for newspapers.
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, "99999");
        doc.setField("GROUPID_1", "group_pi_001");

        StructElement element = new StructElement(doc);

        Assertions.assertTrue(element.isGroupMember(),
                "Record with a field in both ancestorIdentifierFields and recordGroupIdentifierFields must be recognized as group member");
        Assertions.assertEquals("group_pi_001", element.getGroupMemberships().get("GROUPID_1"));
    }

    /**
     * @see StructElement#getFirstPageFieldValue(String)
     * @verifies query each field only once
     */
    @Test
    void getFirstPageFieldValue_shouldQueryEachFieldOnlyOnce() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv, null);
        Assertions.assertTrue(se.isWork());
        String expectedFileName = new StructElement(iddocKleiuniv, null).getFirstPageFieldValue(SolrConstants.FILENAME);
        Assertions.assertNotNull(expectedFileName);
        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        for (int i = 0; i < 2; i++) {
            Assertions.assertEquals(expectedFileName, se.getFirstPageFieldValue(SolrConstants.FILENAME));
            Assertions.assertNull(se.getFirstPageFieldValue("MD_NOSUCHFIELD"));
        }

        // One query per field; repeated calls and missing values are answered from memory
        Mockito.verify(spy, Mockito.times(2)).search(Mockito.startsWith("DOCTYPE:PAGE AND " + SolrConstants.PI_TOPSTRUCT + ":"),
                Mockito.eq(1), Mockito.any(), Mockito.any(), Mockito.any());
    }
}
