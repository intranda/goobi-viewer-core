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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.Configuration;

class MediaFileKindTest extends AbstractTest {

    private static final Set<MediaFileKind> NOT_INDEXED = Set.of(MediaFileKind.TEI, MediaFileKind.CMDI, MediaFileKind.MEI, MediaFileKind.SOURCE,
            MediaFileKind.OBJECT_3D_AUX, MediaFileKind.EXTERNAL_RESOURCE, MediaFileKind.CMS_MEDIA, MediaFileKind.CMS_MEDIA_FILE,
            MediaFileKind.TEMP_MEDIA, MediaFileKind.AVATAR, MediaFileKind.EXTERNAL_IMAGE);

    /**
     * @see MediaFileKind#indexFields()
     * @verifies list fields from indexer for each indexed kind
     */
    @Test
    void indexFields_shouldListFieldsFromIndexerForEachIndexedKind() {
        List<String> images = List.of("FILENAME", "FILENAME_TIFF", "FILENAME_JPEG", "FILENAME_PNG", "FILENAME_GIF", "FILENAME_JP2");
        assertEquals(images, MediaFileKind.PAGE_IMAGE.indexFields());
        assertEquals(images, MediaFileKind.PAGE_PDF.indexFields());
        assertEquals(List.of("FILENAME_ALTO_SHORT"), MediaFileKind.ALTO.indexFields());
        assertEquals(List.of("FILENAME_FULLTEXT_SHORT", "FILENAME_FULLTEXT"), MediaFileKind.PLAINTEXT.indexFields());
        assertEquals(List.of("FILENAME_JSON"), MediaFileKind.TRANSCRIPT_JSON.indexFields());
        assertEquals(List.of("FILENAME_VTT"), MediaFileKind.TRANSCRIPT_VTT.indexFields());
        List<String> downloads = new ArrayList<>(images);
        downloads.addAll(List.of("FILENAME_MPEG", "FILENAME_MPEG3", "FILENAME_OGG", "FILENAME_MP4", "FILENAME_WEBM"));
        assertEquals(downloads, MediaFileKind.MEDIA_DOWNLOAD.indexFields());
        assertFalse(MediaFileKind.MEDIA_DOWNLOAD.indexFields().contains("FILENAME_HTML-SANDBOXED"));
        assertEquals(List.of("FILENAME", "FILENAME_MPEG", "FILENAME_MPEG3", "FILENAME_OGG"), MediaFileKind.AUDIO.indexFields());
        assertEquals(List.of("FILENAME", "FILENAME_MP4", "FILENAME_WEBM", "FILENAME_OGG"), MediaFileKind.VIDEO.indexFields());
        assertEquals(List.of("FILENAME"), MediaFileKind.OBJECT_3D.indexFields());
    }

    /**
     * @see MediaFileKind#indexFields()
     * @verifies be empty for non indexed kinds
     */
    @Test
    void indexFields_shouldBeEmptyForNonIndexedKinds() {
        for (MediaFileKind kind : MediaFileKind.values()) {
            assertEquals(NOT_INDEXED.contains(kind), !kind.indexed(), kind.name());
            assertEquals(NOT_INDEXED.contains(kind), kind.indexFields().isEmpty(), kind.name());
        }
    }

    @Test
    void multiFile_shouldOnlyBeTrueForPagePdf() {
        for (MediaFileKind kind : MediaFileKind.values()) {
            assertEquals(kind == MediaFileKind.PAGE_PDF, kind.multiFile(), kind.name());
        }
    }

    @Test
    void multiSegment_shouldOnlyBeTrueForObject3dAuxAndExternalResource() {
        for (MediaFileKind kind : MediaFileKind.values()) {
            assertEquals(kind == MediaFileKind.OBJECT_3D_AUX || kind == MediaFileKind.EXTERNAL_RESOURCE, kind.multiSegment(), kind.name());
        }
    }

    @Test
    void recordScoped_shouldBeFalseOnlyForCmsTempAvatarAndExternalImage() {
        Set<MediaFileKind> global = Set.of(MediaFileKind.CMS_MEDIA, MediaFileKind.CMS_MEDIA_FILE, MediaFileKind.TEMP_MEDIA, MediaFileKind.AVATAR,
                MediaFileKind.EXTERNAL_IMAGE);
        for (MediaFileKind kind : MediaFileKind.values()) {
            assertEquals(!global.contains(kind), kind.recordScoped(), kind.name());
        }
    }

    /**
     * @see MediaFileKind#folderNames(Configuration)
     * @verifies return configured folders in order
     */
    @Test
    void folderNames_shouldReturnConfiguredFoldersInOrder() {
        Configuration config = new Configuration(TEST_CONFIG_PATH);
        assertEquals(List.of("alto_crowd", "alto"), MediaFileKind.ALTO.folderNames(config));
        assertEquals(List.of("fulltext_crowd", "fulltext"), MediaFileKind.PLAINTEXT.folderNames(config));
        assertEquals(List.of("media"), MediaFileKind.PAGE_IMAGE.folderNames(config));
        assertEquals(List.of("media"), MediaFileKind.OBJECT_3D_AUX.folderNames(config));
        assertEquals(List.of("source"), MediaFileKind.SOURCE.folderNames(config));
        assertEquals(List.of("tei"), MediaFileKind.TEI.folderNames(config));
        assertEquals(List.of("cmdi"), MediaFileKind.CMDI.folderNames(config));
        assertEquals(List.of("transcript"), MediaFileKind.TRANSCRIPT_JSON.folderNames(config));
        assertEquals(List.of(config.getVttFolder()), MediaFileKind.TRANSCRIPT_VTT.folderNames(config));
        assertEquals(List.of(config.getDownloadFolder("resource")), MediaFileKind.EXTERNAL_RESOURCE.folderNames(config));
        assertEquals(List.of("cmsMediaFolder_value"), MediaFileKind.CMS_MEDIA.folderNames(config));
        assertEquals(List.of("cmsMediaFolder_value"), MediaFileKind.CMS_MEDIA_FILE.folderNames(config));
        assertEquals(List.of(config.getTempMediaFolder()), MediaFileKind.TEMP_MEDIA.folderNames(config));
        assertEquals(List.of(config.getUserAvatarFolder()), MediaFileKind.AVATAR.folderNames(config));
        assertTrue(MediaFileKind.EXTERNAL_IMAGE.folderNames(config).isEmpty());
        assertFalse(MediaFileKind.AUDIO.folderNames(config).isEmpty());
    }

    /**
     * @see MediaFileKind#canonicalizationProfile()
     * @verifies be strict only for kinds delivered through the content server
     */
    @Test
    void canonicalizationProfile_shouldBeStrictOnlyForKindsDeliveredThroughTheContentServer() {
        Set<MediaFileKind> strict = Set.of(MediaFileKind.PAGE_IMAGE, MediaFileKind.PAGE_PDF, MediaFileKind.CMS_MEDIA, MediaFileKind.TEMP_MEDIA,
                MediaFileKind.AVATAR, MediaFileKind.EXTERNAL_IMAGE);
        for (MediaFileKind kind : MediaFileKind.values()) {
            assertEquals(strict.contains(kind) ? MediaFileName.Profile.STRICT : MediaFileName.Profile.FILE, kind.canonicalizationProfile(),
                    kind.name());
        }
    }
}
