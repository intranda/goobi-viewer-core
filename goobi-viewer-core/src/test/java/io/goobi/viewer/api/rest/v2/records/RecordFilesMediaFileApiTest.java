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
package io.goobi.viewer.api.rest.v2.records;

import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.RecordTextApiChecks;
import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;

/**
 * Checks the v2 full-text file routes of {@link RecordFilesResource} against the attack matrix of the media file resolution and the
 * legitimate file names of the synthetic media test records (see {@link MediaTestRecords}).
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off. The size limits of the record level texts are lifted,
 * since the test configuration limits them below the texts of the open record.
 */
class RecordFilesMediaFileApiTest extends AbstractRestApiTest {

    @TempDir
    private Path sourceFolder;
    @TempDir
    private Path outsideFolder;
    @TempDir
    private Path textFolder;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Mockito.doReturn(Integer.MAX_VALUE).when(config).getMaxAggregateAltoSize();
        Mockito.doReturn(Integer.MAX_VALUE).when(config).getMaxAggregateFulltextSize();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see RecordFilesResource#getAlto(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getAlto_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "alto", "");
    }

    /**
     * @see RecordFilesResource#getAlto(String)
     * @verifies return 404 for name of other record
     */
    @Test
    void getAlto_shouldReturn404ForNameOfOtherRecord() throws Exception {
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "alto");
    }

    /**
     * @see RecordFilesResource#getAlto(String)
     * @verifies deliver names with plus or percent encoded space
     */
    @Test
    void getAlto_shouldDeliverNamesWithPlusOrPercentEncodedSpace() throws Exception {
        RecordTextApiChecks.assertAltoNamesDelivered(getBaseUri());
    }

    /**
     * @see RecordFilesResource#getAlto(String)
     * @verifies return 400 for invalid record identifier
     */
    @Test
    void getAlto_shouldReturn400ForInvalidRecordIdentifier() throws Exception {
        RecordTextApiChecks.assertInvalidPiRejected(getBaseUri(), "alto", "00000015.xml");
    }

    /**
     * @see RecordFilesResource#getPlaintext(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getPlaintext_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "plaintext", "");
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "plaintext");
    }

    /**
     * @see RecordFilesResource#getPlaintext(String)
     * @verifies prefer stored text file over alto
     */
    @Test
    void getPlaintext_shouldPreferStoredTextFileOverAlto() throws Exception {
        RecordTextApiChecks.assertStoredTextPreferred(getBaseUri(), textFolder);
    }

    /**
     * @see RecordFilesResource#getPlaintext(String)
     * @verifies return 403 if alto page of text is restricted
     */
    @Test
    void getPlaintext_shouldReturn403IfAltoPageOfTextIsRestricted() throws Exception {
        RecordTextApiChecks.assertTextOfRestrictedPageDenied(getBaseUri(), "plaintext");
    }

    /**
     * @see RecordFilesResource#getTEI(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getTEI_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "tei", "");
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "tei");
    }

    /**
     * @see RecordFilesResource#getTEI(String)
     * @verifies return 403 if alto page of text is restricted
     */
    @Test
    void getTEI_shouldReturn403IfAltoPageOfTextIsRestricted() throws Exception {
        RecordTextApiChecks.assertTextOfRestrictedPageDenied(getBaseUri(), "tei");
    }

    /**
     * @see RecordFilesResource#getCMDI(String, String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getCMDI_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "cmdi", "?lang=de");
    }

    /**
     * @see RecordFilesResource#getCMDI(String, String)
     * @verifies return 404 for name other than the cmdi file of the language
     */
    @Test
    void getCMDI_shouldReturn404ForNameOtherThanTheCmdiFileOfTheLanguage() throws Exception {
        RecordTextApiChecks.assertOnlyCmdiFileOfLanguageDelivered(getBaseUri());
    }

    /**
     * @see RecordFilesResource#getCMDI(String, String)
     * @verifies return 400 for unknown language
     */
    @Test
    void getCMDI_shouldReturn400ForUnknownLanguage() throws Exception {
        RecordTextApiChecks.assertUnknownLanguageRejected(getBaseUri());
    }

    /**
     * @see RecordFilesResource#getSourceFile(String)
     * @verifies return 400 for invalid name
     */
    @Test
    void getSourceFile_shouldReturn400ForInvalidName() throws Exception {
        RecordTextApiChecks.assertInvalidSourceNamesRejected(getBaseUri());
    }

    /**
     * @see RecordFilesResource#getSourceFile(String)
     * @verifies return 404 for symlink leaving the source folder
     */
    @Test
    void getSourceFile_shouldReturn404ForSymlinkLeavingTheSourceFolder() throws Exception {
        deliverFilesOutsideViewerHome();
        Mockito.doReturn(sourceFolder.toString()).when(DataManager.getInstance().getConfiguration()).getOrigContentFolder();
        RecordTextApiChecks.assertSourceSymlinkNotFollowed(getBaseUri(), sourceFolder, outsideFolder);
    }

    /**
     * @see RecordFilesResource#getSourceFile(String)
     * @verifies deliver customer file names
     */
    @Test
    void getSourceFile_shouldDeliverCustomerFileNames() throws Exception {
        deliverFilesOutsideViewerHome();
        Mockito.doReturn(sourceFolder.toString()).when(DataManager.getInstance().getConfiguration()).getOrigContentFolder();
        RecordTextApiChecks.assertCustomerNamedSourceFilesDelivered(getBaseUri(), sourceFolder);
    }

    /**
     * @see RecordFilesResource#getSourceFile(String)
     * @verifies deliver files of linked record folder
     */
    @Test
    void getSourceFile_shouldDeliverFilesOfLinkedRecordFolder() throws Exception {
        deliverFilesOutsideViewerHome();
        Mockito.doReturn(sourceFolder.toString()).when(DataManager.getInstance().getConfiguration()).getOrigContentFolder();
        RecordTextApiChecks.assertLinkedRecordFolderDelivered(getBaseUri(), sourceFolder);
    }

    /**
     * Lets binary deliveries read files outside of the test viewer home, which is a folder of the source tree, by moving the viewer home to the
     * file system root.
     */
    private void deliverFilesOutsideViewerHome() {
        Mockito.doReturn(sourceFolder.getRoot().toString()).when(DataManager.getInstance().getConfiguration()).getViewerHome();
    }
}
