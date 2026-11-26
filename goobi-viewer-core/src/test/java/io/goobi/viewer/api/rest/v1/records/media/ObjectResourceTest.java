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
package io.goobi.viewer.api.rest.v1.records.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import jakarta.ws.rs.NotFoundException;

class ObjectResourceTest {

    private static final Path MEDIA = Path.of("/opt/digiverso/viewer/data/1/media/PPN123");

    /**
     * @see ObjectResource#isModelFile(String)
     * @verifies return true for model extensions regardless of case
     */
    @Test
    void isModelFile_shouldReturnTrueForModelExtensionsRegardlessOfCase() {
        assertTrue(ObjectResource.isModelFile("model.obj"));
        assertTrue(ObjectResource.isModelFile("model.GLB"));
        assertTrue(ObjectResource.isModelFile("scan.x3d"));
    }

    /**
     * @see ObjectResource#isModelFile(String)
     * @verifies return false for image and document files
     */
    @Test
    void isModelFile_shouldReturnFalseForImageAndDocumentFiles() {
        assertFalse(ObjectResource.isModelFile("00000001.tif"));
        assertFalse(ObjectResource.isModelFile("document.pdf"));
        assertFalse(ObjectResource.isModelFile("video.mp4"));
        assertFalse(ObjectResource.isModelFile("obj"));
    }

    /**
     * @see ObjectResource#isModelFile(String)
     * @verifies return false for companion files
     */
    @Test
    void isModelFile_shouldReturnFalseForCompanionFiles() {
        assertFalse(ObjectResource.isModelFile("model.mtl"));
        assertFalse(ObjectResource.isModelFile("model.bin"));
    }

    /**
     * @see ObjectResource#isObjectFile(String)
     * @verifies return true for model and companion files
     */
    @Test
    void isObjectFile_shouldReturnTrueForModelAndCompanionFiles() {
        assertTrue(ObjectResource.isObjectFile("model.gltf"));
        assertTrue(ObjectResource.isObjectFile("model.mtl"));
        assertTrue(ObjectResource.isObjectFile("model.bin"));
    }

    /**
     * @see ObjectResource#isObjectFile(String)
     * @verifies return false for image and document files
     */
    @Test
    void isObjectFile_shouldReturnFalseForImageAndDocumentFiles() {
        assertFalse(ObjectResource.isObjectFile("00000001.tif"));
        assertFalse(ObjectResource.isObjectFile("SECRET-restricted-original.txt"));
        assertFalse(ObjectResource.isObjectFile("model.svx.json"));
    }

    /**
     * @see ObjectResource#isPlainFileName(String)
     * @verifies return false for blank names
     */
    @Test
    void isPlainFileName_shouldReturnFalseForBlankNames() {
        assertFalse(ObjectResource.isPlainFileName(null));
        assertFalse(ObjectResource.isPlainFileName(""));
        assertFalse(ObjectResource.isPlainFileName(" "));
    }

    /**
     * @see ObjectResource#isPlainFileName(String)
     * @verifies return false for dot segments
     */
    @Test
    void isPlainFileName_shouldReturnFalseForDotSegments() {
        assertFalse(ObjectResource.isPlainFileName("."));
        assertFalse(ObjectResource.isPlainFileName(".."));
    }

    /**
     * @see ObjectResource#isPlainFileName(String)
     * @verifies return false for names with path separators
     */
    @Test
    void isPlainFileName_shouldReturnFalseForNamesWithPathSeparators() {
        assertFalse(ObjectResource.isPlainFileName("../model.obj"));
        assertFalse(ObjectResource.isPlainFileName("sub/model.obj"));
        assertFalse(ObjectResource.isPlainFileName("..\\model.obj"));
        assertFalse(ObjectResource.isPlainFileName("model.obj\0.tif"));
    }

    /**
     * @see ObjectResource#isPlainFileName(String)
     * @verifies return true for plain names
     */
    @Test
    void isPlainFileName_shouldReturnTrueForPlainNames() {
        assertTrue(ObjectResource.isPlainFileName("model.obj"));
        assertTrue(ObjectResource.isPlainFileName("model..v2.obj"));
    }

    /**
     * @see ObjectResource#resolveWithin(Path, String[])
     * @verifies resolve plain names
     */
    @Test
    void resolveWithin_shouldResolvePlainNames() {
        assertEquals(MEDIA.resolve("model").resolve("texture.jpg"), ObjectResource.resolveWithin(MEDIA, "model", "texture.jpg"));
    }

    /**
     * @see ObjectResource#resolveWithin(Path, String[])
     * @verifies throw for parent directory segments
     */
    @Test
    void resolveWithin_shouldThrowForParentDirectorySegments() {
        assertThrows(NotFoundException.class, () -> ObjectResource.resolveWithin(MEDIA, "..", "PPN456", "00000001.tif"));
    }

    /**
     * @see ObjectResource#resolveWithin(Path, String[])
     * @verifies throw for names with path separators
     */
    @Test
    void resolveWithin_shouldThrowForNamesWithPathSeparators() {
        assertThrows(NotFoundException.class, () -> ObjectResource.resolveWithin(MEDIA, "../PPN456/00000001.tif"));
    }
}
