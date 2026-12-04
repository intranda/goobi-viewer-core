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
package io.goobi.viewer.controller;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jdom2.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.solr.SolrConstants;

class MetsFilterTest extends AbstractTest {

    /** Folder with the shipped METS_filter.xsl. */
    private static final String CONFIG_FOLDER_WITH_STYLESHEET = "src/test/resources/xsl/";

    private static final String METS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <mets:mets xmlns:mets="http://www.loc.gov/METS/" xmlns:mods="http://www.loc.gov/mods/v3">
              <mets:dmdSec ID="DMDLOG_0000">
                <mets:mdWrap MDTYPE="MODS">
                  <mets:xmlData>
                    <mods:mods>
                      <mods:titleInfo><mods:title>Public title</mods:title></mods:titleInfo>
                      <mods:note shareable="no">Internal workflow note</mods:note>
                    </mods:mods>
                  </mets:xmlData>
                </mets:mdWrap>
              </mets:dmdSec>
              <mets:fileSec>
                <mets:fileGrp USE="PRESENTATION">
                  <mets:file ID="FILE_0000_PRESENTATION"><mets:FLocat href="file:///internal/path/00000001.tif"/></mets:file>
                </mets:fileGrp>
                <mets:fileGrp USE="DEFAULT">
                  <mets:file ID="FILE_0000_DEFAULT"><mets:FLocat href="https://example.org/00000001.jpg"/></mets:file>
                </mets:fileGrp>
              </mets:fileSec>
              <mets:structMap TYPE="PHYSICAL">
                <mets:div ID="PHYS_0001">
                  <mets:fptr FILEID="FILE_0000_PRESENTATION"/>
                  <mets:fptr FILEID="FILE_0000_DEFAULT"/>
                </mets:div>
              </mets:structMap>
            </mets:mets>
            """;

    /**
     * @see MetsFilter#isFilterRequired(String,User)
     * @verifies return true for METS if user is null
     */
    @Test
    void isFilterRequired_shouldReturnTrueForMETSIfUserIsNull() {
        assertTrue(MetsFilter.isFilterRequired(SolrConstants.SOURCEDOCFORMAT_METS, (User) null));
    }

    /**
     * @see MetsFilter#isFilterRequired(String,User)
     * @verifies return true for METS_MARC if user is not superuser
     */
    @Test
    void isFilterRequired_shouldReturnTrueForMETS_MARCIfUserIsNotSuperuser() {
        User user = new User();
        user.setSuperuser(false);
        assertTrue(MetsFilter.isFilterRequired(SolrConstants.SOURCEDOCFORMAT_METS_MARC, user));
        assertTrue(MetsFilter.isFilterRequired(SolrConstants.SOURCEDOCFORMAT_METS, user));
    }

    /**
     * @see MetsFilter#isFilterRequired(String,User)
     * @verifies return true if format is blank or lower case
     */
    @Test
    void isFilterRequired_shouldReturnTrueIfFormatIsBlankOrLowerCase() {
        assertTrue(MetsFilter.isFilterRequired(null, (User) null));
        assertTrue(MetsFilter.isFilterRequired("", (User) null));
        assertTrue(MetsFilter.isFilterRequired("mets", (User) null));
        assertTrue(MetsFilter.isFilterRequired("mets_marc", (User) null));
    }

    /**
     * @see MetsFilter#isFilterRequired(String,User)
     * @verifies return false if user is superuser
     */
    @Test
    void isFilterRequired_shouldReturnFalseIfUserIsSuperuser() {
        User user = new User();
        user.setSuperuser(true);
        assertFalse(MetsFilter.isFilterRequired(SolrConstants.SOURCEDOCFORMAT_METS, user));
        assertFalse(MetsFilter.isFilterRequired(null, user));
    }

    /**
     * @see MetsFilter#isFilterRequired(String,User)
     * @verifies return false for formats other than METS
     */
    @Test
    void isFilterRequired_shouldReturnFalseForFormatsOtherThanMETS() {
        assertFalse(MetsFilter.isFilterRequired(SolrConstants.SOURCEDOCFORMAT_LIDO, (User) null));
        assertFalse(MetsFilter.isFilterRequired(SolrConstants.SOURCEDOCFORMAT_EAD, (User) null));
        assertFalse(MetsFilter.isFilterRequired(SolrConstants.SOURCEDOCFORMAT_DENKXWEB, (User) null));
        assertFalse(MetsFilter.isFilterRequired(SolrConstants.SOURCEDOCFORMAT_DUBLINCORE, (User) null));
    }

    /**
     * @see MetsFilter#filter(Path)
     * @verifies remove elements marked as not shareable
     */
    @Test
    void filter_shouldRemoveElementsMarkedAsNotShareable(@TempDir Path tempDir) throws Exception {
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", CONFIG_FOLDER_WITH_STYLESHEET);
        String filtered = filterFixture(tempDir);
        assertFalse(filtered.contains("Internal workflow note"), filtered);
        assertFalse(filtered.contains("shareable"), filtered);
        assertTrue(filtered.contains("Public title"), filtered);
    }

    /**
     * @see MetsFilter#filter(Path)
     * @verifies remove references to presentation files
     */
    @Test
    void filter_shouldRemoveReferencesToPresentationFiles(@TempDir Path tempDir) throws Exception {
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", CONFIG_FOLDER_WITH_STYLESHEET);
        String filtered = filterFixture(tempDir);
        assertFalse(filtered.contains("PRESENTATION"), filtered);
        assertFalse(filtered.contains("/internal/path/"), filtered);
        assertTrue(filtered.contains("FILE_0000_DEFAULT"), filtered);
        assertTrue(filtered.contains("https://example.org/00000001.jpg"), filtered);
    }

    /**
     * @see MetsFilter#filter(Path)
     * @verifies throw IOException if stylesheet is missing
     */
    @Test
    void filter_shouldThrowIOExceptionIfStylesheetIsMissing(@TempDir Path tempDir) throws Exception {
        Path configFolder = Files.createDirectory(tempDir.resolve("config"));
        DataManager.getInstance().getConfiguration().overrideValue("configFolder", configFolder.toString());
        Path metsFile = Files.writeString(tempDir.resolve("mets.xml"), METS.strip(), StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> MetsFilter.filter(metsFile));
    }

    private static String filterFixture(Path tempDir) throws IOException {
        Path metsFile = Files.writeString(tempDir.resolve("mets.xml"), METS.strip(), StandardCharsets.UTF_8);
        Document filtered = MetsFilter.filter(metsFile);
        return XmlTools.getXMLOutputter().outputString(filtered);
    }
}
