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

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.exceptions.AccessDeniedException;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.HTTPException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;

class DataFileToolsTest extends AbstractDatabaseAndSolrEnabledTest {

    /**
     * @verifies return indexed_mets path with dataRepository when given and without when null
     * @see DataFileTools#getSourceFilePath(String, String, String)
     */
    @Test
    void getSourceFilePath_shouldReturnIndexed_metsPathWithDataRepositoryWhenGivenAndWithoutWhenNull() {
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_mets/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", "1", SolrConstants.SOURCEDOCFORMAT_METS));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_mets/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", null, SolrConstants.SOURCEDOCFORMAT_METS));
    }

    /**
     * @see DataFileTools#getSourceFilePath(String,String,String)
     * @verifies return correct source file paths for mets marc format
     */
    @Test
    void getSourceFilePath_shouldReturnCorrectSourceFilePathsForMetsMarcFormat() {
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_mets/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", "1", SolrConstants.SOURCEDOCFORMAT_METS_MARC));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_mets/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", null, SolrConstants.SOURCEDOCFORMAT_METS_MARC));
    }

    /**
     * @verifies return indexed_lido path with dataRepository when given and without when null
     * @see DataFileTools#getSourceFilePath(String, String, String)
     */
    @Test
    void getSourceFilePath_shouldReturnIndexed_lidoPathWithDataRepositoryWhenGivenAndWithoutWhenNull() {
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_lido/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", "1", SolrConstants.SOURCEDOCFORMAT_LIDO));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_lido/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", null, SolrConstants.SOURCEDOCFORMAT_LIDO));
    }

    /**
     * @verifies return indexed_ead path with dataRepository when given and without when null
     * @see DataFileTools#getSourceFilePath(String, String, String)
     */
    @Test
    void getSourceFilePath_shouldReturnIndexed_eadPathWithDataRepositoryWhenGivenAndWithoutWhenNull() {
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_ead/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", "1", SolrConstants.SOURCEDOCFORMAT_EAD));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_ead/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", null, SolrConstants.SOURCEDOCFORMAT_EAD));
    }

    /**
     * @verifies return indexed_denkxweb path with dataRepository when given and without when null
     * @see DataFileTools#getSourceFilePath(String, String, String)
     */
    @Test
    void getSourceFilePath_shouldReturnIndexed_denkxwebPathWithDataRepositoryWhenGivenAndWithoutWhenNull() {
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_denkxweb/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", "1", SolrConstants.SOURCEDOCFORMAT_DENKXWEB));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_denkxweb/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", null, SolrConstants.SOURCEDOCFORMAT_DENKXWEB));
    }

    /**
     * @verifies throw IllegalArgumentException if fileName is null
     * @see DataFileTools#getSourceFilePath(String, String, String)
     */
    @Test
    void getSourceFilePath_shouldThrowIllegalArgumentExceptionIfFileNameIsNull() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> DataFileTools.getSourceFilePath(null, null, SolrConstants.SOURCEDOCFORMAT_METS));
    }

    /**
     * @verifies throw IllegalArgumentException if format is unknown
     * @see DataFileTools#getSourceFilePath(String, String, String)
     */
    @Test
    void getSourceFilePath_shouldThrowIllegalArgumentExceptionIfFormatIsUnknown() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> DataFileTools.getSourceFilePath("1.xml", null, "bla"));
    }

    /**
     * @see DataFileTools#getSourceFilePath(String, String, String)
     * @verifies construct METS file path correctly
     */
    @Test
    void getSourceFilePath_shouldConstructMetsFilePathCorrectly() {
        // Verify METS format resolves to the indexed_mets folder
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_mets/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", "1", SolrConstants.SOURCEDOCFORMAT_METS));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_mets/PPN123.xml",
                DataFileTools.getSourceFilePath("PPN123.xml", null, SolrConstants.SOURCEDOCFORMAT_METS));
    }

    /**
     * @see DataFileTools#getSourceFilePath(String, String, String)
     * @verifies construct METS_MARC file path correctly
     */
    @Test
    void getSourceFilePath_shouldConstructMetsMarcFilePathCorrectly() {
        // Verify METS_MARC format also resolves to the indexed_mets folder (same as METS)
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_mets/PPN456.xml",
                DataFileTools.getSourceFilePath("PPN456.xml", "1", SolrConstants.SOURCEDOCFORMAT_METS_MARC));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_mets/PPN456.xml",
                DataFileTools.getSourceFilePath("PPN456.xml", null, SolrConstants.SOURCEDOCFORMAT_METS_MARC));
    }

    /**
     * @see DataFileTools#getSourceFilePath(String, String, String)
     * @verifies construct LIDO file path correctly
     */
    @Test
    void getSourceFilePath_shouldConstructLidoFilePathCorrectly() {
        // Verify LIDO format resolves to the indexed_lido folder
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_lido/PPN789.xml",
                DataFileTools.getSourceFilePath("PPN789.xml", "1", SolrConstants.SOURCEDOCFORMAT_LIDO));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_lido/PPN789.xml",
                DataFileTools.getSourceFilePath("PPN789.xml", null, SolrConstants.SOURCEDOCFORMAT_LIDO));
    }

    /**
     * @see DataFileTools#getSourceFilePath(String, String, String)
     * @verifies construct EAD file path correctly
     */
    @Test
    void getSourceFilePath_shouldConstructEadFilePathCorrectly() {
        // Verify EAD format resolves to the indexed_ead folder
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_ead/PPN101.xml",
                DataFileTools.getSourceFilePath("PPN101.xml", "1", SolrConstants.SOURCEDOCFORMAT_EAD));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_ead/PPN101.xml",
                DataFileTools.getSourceFilePath("PPN101.xml", null, SolrConstants.SOURCEDOCFORMAT_EAD));
    }

    /**
     * @see DataFileTools#getSourceFilePath(String, String, String)
     * @verifies construct DenkXweb file path correctly
     */
    @Test
    void getSourceFilePath_shouldConstructDenkXwebFilePathCorrectly() {
        // Verify DENKXWEB format resolves to the indexed_denkxweb folder
        Assertions.assertEquals("src/test/resources/data/viewer/data/1/indexed_denkxweb/PPN202.xml",
                DataFileTools.getSourceFilePath("PPN202.xml", "1", SolrConstants.SOURCEDOCFORMAT_DENKXWEB));
        Assertions.assertEquals("src/test/resources/data/viewer/indexed_denkxweb/PPN202.xml",
                DataFileTools.getSourceFilePath("PPN202.xml", null, SolrConstants.SOURCEDOCFORMAT_DENKXWEB));
    }

    /**
     * @see DataFileTools#getTextFilePath(String, String, String)
     * @verifies return correct path
     */
    @Test
    void getTextFilePath_shouldReturnCorrectPath() throws Exception {
        // Verify ALTO text file path resolves correctly for a known PI
        String path = DataFileTools.getTextFilePath(PI_KLEIUNIV, "00000001.xml", SolrConstants.FILENAME_ALTO);
        Assertions.assertNotNull(path);
        Assertions.assertTrue(path.contains("alto"));
        Assertions.assertTrue(path.endsWith("00000001.xml"));
    }

    /**
     * @verifies return correct folder if no data repository used
     */
    @Test
    void getDataFolder_shouldReturnCorrectFolderIfNoDataRepositoryUsed() {
        Path folder = DataFileTools.getDataFolder("PPN123", "media", null);
        Assertions.assertEquals(Paths.get("src/test/resources/data/viewer/media/PPN123"), folder);
    }

    /**
     * @verifies return correct folder if data repository used
     */
    @Test
    void getDataFolder_shouldReturnCorrectFolderIfDataRepositoryUsed() {
        {
            // Just the folder name
            Path folder = DataFileTools.getDataFolder("PPN123", "media", "1");
            Assertions.assertEquals(Paths.get("src/test/resources/data/viewer/data/1/media/PPN123"), folder);
        }
        {
            // Absolute path
            Path folder = DataFileTools.getDataFolder("PPN123", "media", "/opt/digiverso/data/1/");
            Assertions.assertEquals(Paths.get("/opt/digiverso/data/1/media/PPN123"), folder);
        }
    }

    /**
     * @verifies return correct path for empty data repository
     */
    @Test
    void getDataRepositoryPath_shouldReturnCorrectPathForEmptyDataRepository() {
        Assertions.assertEquals(DataManager.getInstance().getConfiguration().getViewerHome(), DataFileTools.getDataRepositoryPath(null));
    }

    /**
     * @verifies return correct path for data repository name
     */
    @Test
    void getDataRepositoryPath_shouldReturnCorrectPathForDataRepositoryName() {
        Assertions.assertEquals(DataManager.getInstance().getConfiguration().getDataRepositoriesHome() + "1/",
                DataFileTools.getDataRepositoryPath("1"));
    }

    /**
     * @see DataFileTools#getDataRepositoryPath(String)
     * @verifies return correct path for absolute data repository path
     */
    @Test
    void getDataRepositoryPath_shouldReturnCorrectPathForAbsoluteDataRepositoryPath() {
        Assertions.assertEquals("/opt/digiverso/viewer/1/", DataFileTools.getDataRepositoryPath("/opt/digiverso/viewer/1"));
    }

    /**
     * @throws IOException
     * @see DataFileTools#loadTei(String,String)
     * @verifies return TEI XML string containing TEI namespace for given document and language
     */
    @Test
    void loadTei_shouldReturnTEIXMLStringContainingTEINamespaceForGivenDocumentAndLanguage() throws IOException {
        // The record must be in the index, since the full-text access of the record is checked before its TEI is read
        String tei = DataFileTools.loadTei(MediaTestRecords.OPEN_PI, "eng");
        Assertions.assertNotNull(tei);
        Assertions.assertTrue(tei.contains("<TEI xmlns="));
    }

    /**
     * @see DataFileTools#extractHost(String)
     * @verifies return host for url with scheme
     */
    @Test
    void extractHost_shouldReturnHostForUrlWithScheme() {
        Assertions.assertEquals("example.org", DataFileTools.extractHost("https://example.org/viewer/api/v1/"));
    }

    /**
     * @see DataFileTools#extractHost(String)
     * @verifies return host with port for schemeless url
     */
    @Test
    void extractHost_shouldReturnHostWithPortForSchemelessUrl() {
        Assertions.assertEquals("localhost:8080", DataFileTools.extractHost("localhost:8080/default-viewer/rest/"));
    }

    /**
     * @see DataFileTools#extractHost(String)
     * @verifies return null when url is null
     */
    @Test
    void extractHost_shouldReturnNullWhenUrlIsNull() {
        Assertions.assertNull(DataFileTools.extractHost(null));
    }

    /**
     * @see DataFileTools#isDifferentHost(String,String)
     * @verifies return false when hosts are equal
     */
    @Test
    void isDifferentHost_shouldReturnFalseWhenHostsAreEqual() {
        Assertions.assertFalse(DataFileTools.isDifferentHost(
                "https://host.example/viewer/api/v1/", "https://host.example/viewer/rest/"));
    }

    /**
     * @see DataFileTools#isDifferentHost(String,String)
     * @verifies return true when hosts differ
     */
    @Test
    void isDifferentHost_shouldReturnTrueWhenHostsDiffer() {
        Assertions.assertTrue(DataFileTools.isDifferentHost(
                "https://external.example/viewer/api/v1/", "localhost:8080/default-viewer/rest/"));
    }

    /**
     * @see DataFileTools#isDifferentHost(String,String)
     * @verifies return false when either host is null
     */
    @Test
    void isDifferentHost_shouldReturnFalseWhenEitherHostIsNull() {
        Assertions.assertFalse(DataFileTools.isDifferentHost(null, "localhost:8080/rest/"));
    }

    /**
     * @verifies throw record not found exception if pi not found
     * @see DataFileTools#loadMei(String, HttpServletRequest)
     */
    @Test
    void loadMei_shouldThrowRecordNotFoundExceptionIfPiNotFound() {
        Assertions.assertThrows(RecordNotFoundException.class, () -> DataFileTools.loadMei("no_such_pi", null));
    }

    /**
     * @throws IOException
     * @throws RecordNotFoundException
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @throws DAOException
     * @throws AccessDeniedException
     * @verifies return null if record has no mei
     * @see DataFileTools#loadMei(String, HttpServletRequest)
     */
    @Test
    void loadMei_shouldReturnNullIfRecordHasNoMei()
            throws AccessDeniedException, DAOException, IOException, IndexUnreachableException, PresentationException, RecordNotFoundException {
        String mei = DataFileTools.loadMei(AbstractSolrEnabledTest.PI_KLEIUNIV, null);
        Assertions.assertNull(mei);
    }

    /**
     * @see DataFileTools#isExternalContentSourceConfigured()
     * @verifies return true when iiif and rest urls have different hosts
     */
    @Test
    void isExternalContentSourceConfigured_shouldReturnTrueWhenIiifAndRestUrlsHaveDifferentHosts() {
        // Test config: urls/iiif=viewer.goobi.io, urls/rest=localhost:8080 -> different hosts.
        Assertions.assertTrue(DataFileTools.isExternalContentSourceConfigured());
    }

    /**
     * @see DataFileTools#isLoadAltoFromExternalSource()
     * @verifies return true when config flag is true and external source configured
     */
    @Test
    void isLoadAltoFromExternalSource_shouldReturnTrueWhenConfigFlagIsTrueAndExternalSourceConfigured() {
        // Test config has allowExternalSource defaulting to true and different iiif/rest hosts.
        Assertions.assertTrue(DataFileTools.isLoadAltoFromExternalSource());
    }

    /**
     * @see DataFileTools#isLoadFulltextFromExternalSource()
     * @verifies return true when config flag is true and external source configured
     */
    @Test
    void isLoadFulltextFromExternalSource_shouldReturnTrueWhenConfigFlagIsTrueAndExternalSourceConfigured() {
        // Test config has allowExternalSource defaulting to true and different iiif/rest hosts.
        Assertions.assertTrue(DataFileTools.isLoadFulltextFromExternalSource());
    }

    /**
     * @see DataFileTools#fetchAltoFromExternalSource(String,String)
     * @verifies return external alto content when remote call succeeds
     */
    @Test
    void fetchAltoFromExternalSource_shouldReturnExternalAltoContentWhenRemoteCallSucceeds() throws Exception {
        try (MockedStatic<NetTools> netTools = Mockito.mockStatic(NetTools.class, Mockito.CALLS_REAL_METHODS)) {
            netTools.when(() -> NetTools.getWebContentGET(Mockito.anyString())).thenReturn("<alto>external</alto>");
            StringPair result = DataFileTools.fetchAltoFromExternalSource("PPN123", "00000001.xml");
            Assertions.assertNotNull(result);
            Assertions.assertEquals("<alto>external</alto>", result.getOne());
        }
    }

    /**
     * @see DataFileTools#fetchAltoFromExternalSource(String,String)
     * @verifies throw FileNotFoundException when remote call fails
     */
    @Test
    void fetchAltoFromExternalSource_shouldThrowFileNotFoundExceptionWhenRemoteCallFails() {
        try (MockedStatic<NetTools> netTools = Mockito.mockStatic(NetTools.class, Mockito.CALLS_REAL_METHODS)) {
            netTools.when(() -> NetTools.getWebContentGET(Mockito.anyString()))
                    .thenThrow(new HTTPException(404, "not found"));
            Assertions.assertThrows(FileNotFoundException.class,
                    () -> DataFileTools.fetchAltoFromExternalSource("PPN123", "00000001.xml"));
        }
    }

    /**
     * @see DataFileTools#loadAlto(String)
     * @verifies fetch from external source when configured and local file missing
     */
    @Test
    void loadAlto_shouldFetchFromExternalSourceWhenConfiguredAndLocalFileMissing() throws Exception {
        // Test config has different iiif/rest hosts -> external source active. NetTools is mocked,
        // so no real network call occurs; this verifies the wiring loadAlto -> external fetch.
        try (MockedStatic<NetTools> netTools = Mockito.mockStatic(NetTools.class, Mockito.CALLS_REAL_METHODS)) {
            netTools.when(() -> NetTools.getWebContentGET(Mockito.anyString())).thenReturn("<alto>external</alto>");
            StringPair result = DataFileTools.loadAlto("PPN_NO_LOCAL_FILE/00000001.xml");
            Assertions.assertEquals("<alto>external</alto>", result.getOne());
        }
    }

    /**
     * @see DataFileTools#loadFulltext(String, String, boolean)
     * @verifies fetch fulltext from external source when configured and local file missing
     */
    @Test
    void loadFulltext_shouldFetchFulltextFromExternalSourceWhenConfiguredAndLocalFileMissing() throws Exception {
        // Test config has different iiif/rest hosts -> external source active. NetTools is mocked
        // so no real network call occurs; this verifies the wiring loadFulltext -> external fetch.
        try (MockedStatic<NetTools> netTools = Mockito.mockStatic(NetTools.class, Mockito.CALLS_REAL_METHODS)) {
            netTools.when(() -> NetTools.getWebContentGET(Mockito.anyString())).thenReturn("external plain text");
            String result = DataFileTools.loadFulltext(null, "fulltext/PPN_NO_LOCAL_FILE/00000001.txt", false);
            Assertions.assertEquals("external plain text", result);
        }
    }

    /**
     * @see DataFileTools#fetchFulltextFromExternalSource(String,String)
     * @verifies return external plaintext when remote call succeeds
     */
    @Test
    void fetchFulltextFromExternalSource_shouldReturnExternalPlaintextWhenRemoteCallSucceeds() throws Exception {
        try (MockedStatic<NetTools> netTools = Mockito.mockStatic(NetTools.class, Mockito.CALLS_REAL_METHODS)) {
            netTools.when(() -> NetTools.getWebContentGET(Mockito.anyString())).thenReturn("external plain text");
            String result = DataFileTools.fetchFulltextFromExternalSource("PPN123", "00000001.txt");
            Assertions.assertEquals("external plain text", result);
        }
    }
}
