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
package io.goobi.viewer.api.rest.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

class MediaIndexLookupIT extends AbstractSolrEnabledTest {

    /** Record of the test index that lists its ALTO files only in FILENAME_ALTO, as <code>alto/&lt;pi&gt;/&lt;name&gt;</code>. */
    private static final String LEGACY_ALTO_PI = "PPN743674162";
    /** Record of the test index that lists its plain text files only in FILENAME_FULLTEXT, as <code>fulltext/&lt;pi&gt;/&lt;name&gt;</code>. */
    private static final String LEGACY_FULLTEXT_PI = "khi_escidoc_7101";

    private MediaIndexLookup lookup;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        lookup = new MediaIndexLookup(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP));
    }

    static Stream<String> openPageNames() {
        return Stream.concat(MediaTestRecords.OPEN_PAGE_NAMES.stream(), Stream.of(MediaTestRecords.NAME_MISSING_ON_DISK));
    }

    static Stream<MediaFileKind> indexedKinds() {
        return Stream.of(MediaFileKind.values()).filter(MediaFileKind::indexed);
    }

    private static boolean hasDocType(IndexMatch match, DocType docType) {
        return match.documents().stream().anyMatch(doc -> docType.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE)));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies match exact name for every real world character
     */
    @ParameterizedTest
    @MethodSource("openPageNames")
    void find_shouldMatchExactNameForEveryRealWorldCharacter(String name) throws Exception {
        Optional<IndexMatch> match = lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, name, false);
        assertTrue(match.isPresent(), name);
        assertEquals(name, match.get().indexedName());
        assertFalse(match.get().documents().isEmpty());
        for (SolrDocument doc : match.get().documents()) {
            assertEquals(MediaTestRecords.OPEN_PI, doc.getFirstValue(SolrConstants.PI_TOPSTRUCT));
        }
        assertTrue(hasDocType(match.get(), DocType.PAGE));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies not match name of other record
     */
    @Test
    void find_shouldNotMatchNameOfOtherRecord() throws Exception {
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_TIF, false).isPresent());
        assertTrue(lookup.find(MediaTestRecords.RESTRICTED_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_TIF, false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.RESTRICTED_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_TIF, true).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies not be injectable
     */
    @ParameterizedTest
    @ValueSource(strings = { "a\" ORDER:1 FILENAME:\"\\x.tif", "a\" * \"\\x.tif", "a * \\x.xml", "a {!terms f=PI_TOPSTRUCT}mediatest_open \\x.xml",
            "*", "?", "seite*", "x)) OR ((PI_TOPSTRUCT:*", "seite 01.*", "$fn", "${fn}", "${x:seite 01.jpg}", "${x:seite 01.xml}" })
    void find_shouldNotBeInjectable(String name) throws Exception {
        for (MediaFileKind kind : indexedKinds().toList()) {
            assertTrue(lookup.find(MediaTestRecords.OPEN_PI, kind, name, false).isEmpty(), kind + ": " + name);
            assertTrue(lookup.find(MediaTestRecords.OPEN_PI, kind, name, true).isEmpty(), kind + ": " + name);
        }
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies not use thumbnail field for image request
     */
    @Test
    void find_shouldNotUseThumbnailFieldForImageRequest() throws Exception {
        Optional<IndexMatch> match = lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false);
        assertTrue(match.isPresent());
        assertFalse(hasDocType(match.get(), DocType.DOCSTRCT));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies use work thumbnail for thumbnail request
     */
    @Test
    void find_shouldUseWorkThumbnailForThumbnailRequest() throws Exception {
        Optional<IndexMatch> match = lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, true);
        assertTrue(match.isPresent());
        assertTrue(hasDocType(match.get(), DocType.DOCSTRCT));
        assertTrue(hasDocType(match.get(), DocType.PAGE));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies use group thumbnail for image and thumbnail requests
     */
    @Test
    void find_shouldUseGroupThumbnailForImageAndThumbnailRequests() throws Exception {
        for (boolean thumbnailRequest : new boolean[] { true, false }) {
            Optional<IndexMatch> match = lookup.find(MediaTestRecords.GROUP_VOLUME_OPEN_PI, MediaFileKind.PAGE_IMAGE,
                    MediaTestRecords.NAME_GROUP_THUMBNAIL, thumbnailRequest);
            assertTrue(match.isPresent());
            assertEquals(MediaTestRecords.NAME_GROUP_THUMBNAIL, match.get().indexedName());
            SolrDocument group = match.get()
                    .documents()
                    .stream()
                    .filter(doc -> DocType.GROUP.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE)))
                    .findFirst()
                    .orElseThrow();
            assertEquals(MediaTestRecords.GROUP_PI, group.getFirstValue(SolrConstants.PI_TOPSTRUCT));
        }
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies not use group thumbnail of other record
     */
    @Test
    void find_shouldNotUseGroupThumbnailOfOtherRecord() throws Exception {
        // The group thumbnail lies in the media folder of the open volume only
        assertTrue(lookup.find(MediaTestRecords.GROUP_VOLUME_RESTRICTED_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_GROUP_THUMBNAIL, true)
                .isEmpty());
        assertTrue(lookup.find(MediaTestRecords.GROUP_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_GROUP_THUMBNAIL, true).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies require exact name for audio
     */
    @Test
    void find_shouldRequireExactNameForAudio() throws Exception {
        assertTrue(lookup.find(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, "ton.wav", false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, "ton", false).isEmpty());
        Optional<IndexMatch> mp3 = lookup.find(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_MP3, false);
        assertTrue(mp3.isPresent());
        assertEquals(MediaTestRecords.NAME_AUDIO_MP3, mp3.get().indexedName());
        assertTrue(lookup.find(MediaTestRecords.AV_PI, MediaFileKind.AUDIO, MediaTestRecords.NAME_AUDIO_OGG, false).isPresent());
        assertTrue(lookup.find(MediaTestRecords.AV_PI, MediaFileKind.VIDEO, MediaTestRecords.NAME_VIDEO_WEBM, false).isPresent());
        assertTrue(lookup.find(MediaTestRecords.AV_PI, MediaFileKind.VIDEO, "clip.ogv", false).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies match alto by exact name
     */
    @Test
    void find_shouldMatchAltoByExactName() throws Exception {
        Optional<IndexMatch> match = lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, "seite 01.xml", false);
        assertTrue(match.isPresent());
        assertEquals("seite 01.xml", match.get().indexedName());
        assertEquals(1, match.get().documents().size());
        assertEquals(1, match.get().documents().get(0).getFirstValue(SolrConstants.ORDER));
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, " 00000002.xml", false).isPresent());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, "seite 01", false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, "Seite 01.xml", false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, "alto/mediatest_open/seite 01.xml", false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, MediaTestRecords.NAME_SPACE, false).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies match alto path of record without short file name fields
     */
    @Test
    void find_shouldMatchAltoPathOfRecordWithoutShortFileNameFields() throws Exception {
        Optional<IndexMatch> match = lookup.find(LEGACY_ALTO_PI, MediaFileKind.ALTO, "00000010.xml", false);
        assertTrue(match.isPresent());
        assertEquals("00000010.xml", match.get().indexedName());
        assertEquals(1, match.get().documents().size());
        assertEquals(10, match.get().documents().get(0).getFirstValue(SolrConstants.ORDER));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies match plain text path of record without short file name fields
     */
    @Test
    void find_shouldMatchPlainTextPathOfRecordWithoutShortFileNameFields() throws Exception {
        Optional<IndexMatch> match = lookup.find(LEGACY_FULLTEXT_PI, MediaFileKind.PLAINTEXT, "flb000017_0001.txt", false);
        assertTrue(match.isPresent());
        assertEquals("flb000017_0001.txt", match.get().indexedName());
        assertEquals(1, match.get().documents().size());
        assertEquals(1, match.get().documents().get(0).getFirstValue(SolrConstants.ORDER));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies fall back to alto path for plain text of record without short file name fields
     */
    @Test
    void find_shouldFallBackToAltoPathForPlainTextOfRecordWithoutShortFileNameFields() throws Exception {
        Optional<IndexMatch> match = lookup.find(LEGACY_ALTO_PI, MediaFileKind.PLAINTEXT, "00000010.txt", false);
        assertTrue(match.isPresent());
        assertEquals("00000010.txt", match.get().indexedName());
        assertEquals(1, match.get().documents().size());
        assertEquals(10, match.get().documents().get(0).getFirstValue(SolrConstants.ORDER));
        assertTrue(MediaIndexLookup.listsAlto(match.get().documents().get(0), LEGACY_ALTO_PI, "00000010.xml"));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies not match path of other folder or record
     */
    @Test
    void find_shouldNotMatchPathOfOtherFolderOrRecord() throws Exception {
        assertTrue(lookup.find(LEGACY_FULLTEXT_PI, MediaFileKind.ALTO, "flb000017_0001.txt", false).isEmpty());
        assertTrue(lookup.find(LEGACY_FULLTEXT_PI, MediaFileKind.ALTO, "00000010.xml", false).isEmpty());
        assertTrue(lookup.find(LEGACY_FULLTEXT_PI, MediaFileKind.PLAINTEXT, "00000010.txt", false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, "00000010.xml", false).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies match plain text requested by alto name
     */
    @Test
    void find_shouldMatchPlainTextRequestedByAltoName() throws Exception {
        Optional<IndexMatch> match = lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, "seite 01.xml", false);
        assertTrue(match.isPresent());
        assertEquals("seite 01.xml", match.get().indexedName());
        assertEquals(1, match.get().documents().size());
        assertEquals(1, match.get().documents().get(0).getFirstValue(SolrConstants.ORDER));
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, ".xml", false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, "unbekannt_98.xml", false).isEmpty());
    }

    /**
     * @see MediaIndexLookup#findRecordFieldValue(String, String)
     * @verifies return value of top document
     */
    @Test
    void findRecordFieldValue_shouldReturnValueOfTopDocument() throws Exception {
        assertEquals(Optional.of(MediaTestRecords.OPEN_PI), lookup.findRecordFieldValue(MediaTestRecords.OPEN_PI, SolrConstants.PI));
        assertTrue(lookup.findRecordFieldValue(MediaTestRecords.OPEN_PI, SolrConstants.FILENAME_MEI).isEmpty());
        assertThrows(MediaFileNotFoundException.class, () -> lookup.findRecordFieldValue("mediatest_unbekannt", SolrConstants.PI));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies fall back to alto name for plain text
     */
    @Test
    void find_shouldFallBackToAltoNameForPlainText() throws Exception {
        Optional<IndexMatch> match = lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, "seite 01.txt", false);
        assertTrue(match.isPresent());
        assertEquals("seite 01.txt", match.get().indexedName());
        assertEquals(1, match.get().documents().size());
        assertEquals(1, match.get().documents().get(0).getFirstValue(SolrConstants.ORDER));
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, "seite 01", false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.RESTRICTED_PI, MediaFileKind.PLAINTEXT, "anim_13.txt", false).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies match download resource
     */
    @Test
    void find_shouldMatchDownloadResource() throws Exception {
        Optional<IndexMatch> match =
                lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.MEDIA_DOWNLOAD, MediaTestRecords.NAME_DOWNLOAD_RESOURCE, false);
        assertTrue(match.isPresent());
        assertTrue(hasDocType(match.get(), DocType.DOWNLOAD_RESOURCE));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies throw illegal argument exception for non indexed kind
     */
    @Test
    void find_shouldThrowIllegalArgumentExceptionForNonIndexedKind() {
        assertThrows(IllegalArgumentException.class, () -> lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, "mediatest_open_de.xml", false));
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies return empty if blank pi or name
     */
    @Test
    void find_shouldReturnEmptyIfBlankPiOrName() throws Exception {
        assertTrue(lookup.find("", MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isEmpty());
        assertTrue(lookup.find(null, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, "", false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, null, false).isEmpty());
        assertTrue(lookup.find(" ", MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, " ", false).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies return empty if pi or name contains path separator
     */
    @Test
    void find_shouldReturnEmptyIfPiOrNameContainsPathSeparator() throws Exception {
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isPresent());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI + "/", MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI + "\\x", MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, "x/" + MediaTestRecords.NAME_SPACE, false).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, "x\\" + MediaTestRecords.NAME_SPACE, false).isEmpty());
        // The group thumbnail value is built as pi/name; a name with a slash must not be able to reach another folder
        assertTrue(lookup.find("mediatest_group_v1", MediaFileKind.PAGE_IMAGE, "x/../" + MediaTestRecords.NAME_GROUP_THUMBNAIL, true).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies return empty if more than max hits
     */
    @Test
    void find_shouldReturnEmptyIfMoreThanMaxHits() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.PI_TOPSTRUCT, MediaTestRecords.OPEN_PI);
        doc.setField(SolrConstants.DOCTYPE, DocType.PAGE.name());
        doc.setField(SolrConstants.FILENAME, MediaTestRecords.NAME_SPACE);
        SolrDocumentList hits = new SolrDocumentList();
        hits.add(doc);
        hits.setNumFound(MediaIndexLookup.MAX_HITS + 1L);
        IndexAccess index = mock(IndexAccess.class);
        when(index.searchWithLocalParams(any(SolrQuery.class))).thenReturn(hits);
        MediaIndexLookup mockedLookup = new MediaIndexLookup(index);

        assertTrue(mockedLookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isEmpty());
        hits.setNumFound(MediaIndexLookup.MAX_HITS);
        assertTrue(mockedLookup.find(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isPresent());
    }

    /**
     * @see MediaIndexLookup#hasStructureElement(String, String)
     * @verifies find structure element of record
     */
    @Test
    void hasStructureElement_shouldFindStructureElementOfRecord() throws Exception {
        assertTrue(lookup.hasStructureElement(MediaTestRecords.OPEN_PI, "LOG_0000"));
    }

    /**
     * @see MediaIndexLookup#hasStructureElement(String, String)
     * @verifies not find structure element of other record or unknown id
     */
    @Test
    void hasStructureElement_shouldNotFindStructureElementOfOtherRecordOrUnknownId() throws Exception {
        assertFalse(lookup.hasStructureElement(MediaTestRecords.OPEN_PI, "LOG_9999"));
        assertFalse(lookup.hasStructureElement(MediaTestRecords.OPEN_PI, "LOG_*"));
        assertFalse(lookup.hasStructureElement(MediaTestRecords.OPEN_PI, "*"));
        assertFalse(lookup.hasStructureElement("*", "LOG_0000"));
        assertFalse(lookup.hasStructureElement("unbekannt_pi", "LOG_0000"));
        assertFalse(lookup.hasStructureElement(MediaTestRecords.OPEN_PI, " "));
    }

    /**
     * @see MediaIndexLookup#findFileNameByOrder(String, int)
     * @verifies return name of page
     */
    @Test
    void findFileNameByOrder_shouldReturnNameOfPage() throws Exception {
        assertEquals(Optional.of(MediaTestRecords.NAME_SPACE), lookup.findFileNameByOrder(MediaTestRecords.OPEN_PI, 1));
        assertEquals(Optional.of(MediaTestRecords.NAME_PARENS), lookup.findFileNameByOrder(MediaTestRecords.OPEN_PI, 4));
        assertEquals(Optional.of(MediaTestRecords.NAME_AUDIO_MP3), lookup.findFileNameByOrder(MediaTestRecords.AV_PI, 2));
        assertTrue(lookup.findFileNameByOrder(MediaTestRecords.OPEN_PI, 99).isEmpty());
        assertTrue(lookup.findFileNameByOrder(MediaTestRecords.OPEN_PI, -1).isEmpty());
        assertTrue(lookup.findFileNameByOrder("*", 1).isEmpty());
    }

    /**
     * @see MediaIndexLookup#findFileNameByBaseName(String, String)
     * @verifies return name of page with exact base name
     */
    @Test
    void findFileNameByBaseName_shouldReturnNameOfPageWithExactBaseName() throws Exception {
        assertEquals(Optional.of(MediaTestRecords.NAME_SPACE), lookup.findFileNameByBaseName(MediaTestRecords.OPEN_PI, "seite 01"));
        assertEquals(Optional.of(MediaTestRecords.NAME_DOTDOT), lookup.findFileNameByBaseName(MediaTestRecords.OPEN_PI, "00000012."));
        assertEquals(Optional.of(MediaTestRecords.NAME_PLUS), lookup.findFileNameByBaseName(MediaTestRecords.OPEN_PI, "03+04_11"));
        assertTrue(lookup.findFileNameByBaseName(MediaTestRecords.OPEN_PI, "00000012").isEmpty());
        assertTrue(lookup.findFileNameByBaseName(MediaTestRecords.OPEN_PI, "seite").isEmpty());
        assertTrue(lookup.findFileNameByBaseName(MediaTestRecords.OPEN_PI, "beilage").isEmpty());
        assertTrue(lookup.findFileNameByBaseName(MediaTestRecords.OPEN_PI, "").isEmpty());
    }

    /**
     * @see MediaIndexLookup#findRecordFileDocuments(String)
     * @verifies return file documents and group thumbnail documents of the record
     */
    @Test
    void findRecordFileDocuments_shouldReturnFileDocumentsAndGroupThumbnailDocumentsOfTheRecord() throws Exception {
        List<SolrDocument> open = lookup.findRecordFileDocuments(MediaTestRecords.OPEN_PI).orElseThrow();
        assertTrue(open.stream().allMatch(doc -> MediaTestRecords.OPEN_PI.equals(doc.getFirstValue(SolrConstants.PI_TOPSTRUCT))));
        assertTrue(open.stream().anyMatch(doc -> MediaTestRecords.NAME_SPACE.equals(doc.getFirstValue(SolrConstants.FILENAME))));
        // Dynamic format fields are stored and returned
        assertTrue(open.stream().anyMatch(doc -> MediaTestRecords.NAME_SPACE.equals(doc.getFirstValue("FILENAME_JPEG"))));
        assertTrue(open.stream().anyMatch(doc -> MediaTestRecords.NAME_DOWNLOAD_RESOURCE.equals(doc.getFirstValue("FILENAME_PDF"))));
        assertTrue(open.stream().allMatch(doc -> doc.getFirstValue(SolrConstants.IDDOC) != null));

        List<SolrDocument> volume = lookup.findRecordFileDocuments(MediaTestRecords.GROUP_VOLUME_OPEN_PI).orElseThrow();
        assertTrue(volume.stream().anyMatch(doc -> DocType.GROUP.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))));
        assertTrue(lookup.findRecordFileDocuments(MediaTestRecords.GROUP_VOLUME_RESTRICTED_PI)
                .orElseThrow()
                .stream()
                .noneMatch(doc -> DocType.GROUP.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))));
    }

    /**
     * @see MediaIndexLookup#findRecordFileDocuments(String)
     * @verifies not return structure elements other than the top document
     */
    @Test
    void findRecordFileDocuments_shouldNotReturnStructureElementsOtherThanTheTopDocument() throws Exception {
        List<SolrDocument> docs = lookup.findRecordFileDocuments(PI_KLEIUNIV).orElseThrow();
        assertEquals(1, docs.stream().filter(doc -> DocType.DOCSTRCT.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))).count());
        assertTrue(docs.stream()
                .allMatch(doc -> PI_KLEIUNIV.equals(doc.getFirstValue(SolrConstants.PI))
                        || DocType.PAGE.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))
                        || DocType.DOWNLOAD_RESOURCE.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))));
        assertTrue(docs.stream().anyMatch(doc -> DocType.PAGE.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))));
    }

    /**
     * @see MediaIndexLookup#findRecordFileDocuments(String)
     * @verifies return empty for blank pi or pi with path separator
     */
    @Test
    void findRecordFileDocuments_shouldReturnEmptyForBlankPiOrPiWithPathSeparator() throws Exception {
        for (String pi : new String[] { null, "", " ", "a/b", "a\\b" }) {
            assertTrue(lookup.findRecordFileDocuments(pi).isEmpty(), String.valueOf(pi));
        }
    }

    /**
     * @see MediaIndexLookup#findRecordFileDocuments(String)
     * @verifies return empty if more than max hits
     */
    @Test
    void findRecordFileDocuments_shouldReturnEmptyIfMoreThanMaxHits() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.PI_TOPSTRUCT, MediaTestRecords.OPEN_PI);
        doc.setField(SolrConstants.DOCTYPE, DocType.PAGE.name());
        doc.setField(SolrConstants.FILENAME, MediaTestRecords.NAME_SPACE);
        SolrDocumentList hits = new SolrDocumentList();
        hits.add(doc);
        hits.setNumFound(MediaIndexLookup.RECORD_FILES_MAX_HITS + 1L);
        IndexAccess index = mock(IndexAccess.class);
        when(index.searchWithLocalParams(any(SolrQuery.class))).thenReturn(hits);
        MediaIndexLookup mockedLookup = new MediaIndexLookup(index);

        assertTrue(mockedLookup.findRecordFileDocuments(MediaTestRecords.OPEN_PI).isEmpty());
        hits.setNumFound(MediaIndexLookup.RECORD_FILES_MAX_HITS);
        assertEquals(1, mockedLookup.findRecordFileDocuments(MediaTestRecords.OPEN_PI).orElseThrow().size());
    }

    /**
     * @see MediaIndexLookup#findFileNameByBaseName(String, String)
     * @verifies not be injectable
     */
    @ParameterizedTest
    @ValueSource(strings = { "seite*", "a\" OR \"b", "*", "?", "seite 0?", "{!terms f=PI_TOPSTRUCT}mediatest_open", "x)) OR ((PI_TOPSTRUCT:*",
            "${x:seite 01}", "${bn}" })
    void findFileNameByBaseName_shouldNotBeInjectable(String baseName) throws Exception {
        assertTrue(lookup.findFileNameByBaseName(MediaTestRecords.OPEN_PI, baseName).isEmpty());
        assertTrue(lookup.findFileNameByBaseName("*", baseName).isEmpty());
    }

    /**
     * @see MediaIndexLookup#find(String, MediaFileKind, String, boolean)
     * @verifies not accept wildcard pi
     */
    @Test
    void find_shouldNotAcceptWildcardPi() throws Exception {
        assertTrue(lookup.find("*", MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isEmpty());
        assertTrue(lookup.find("mediatest_*", MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, true).isEmpty());
        assertTrue(lookup.find(MediaTestRecords.OPEN_PI + " OR *", MediaFileKind.PAGE_IMAGE, MediaTestRecords.NAME_SPACE, false).isEmpty());
    }
}
