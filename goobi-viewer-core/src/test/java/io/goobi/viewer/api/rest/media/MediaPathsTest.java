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
 */
package io.goobi.viewer.api.rest.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MediaPathsTest {

    private static final byte[] GIF_BYTES = "GIF89a\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] JPEG_BYTES = new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10 };

    @TempDir
    Path tmp;

    /**
     * @see MediaPaths#confine(Path, List)
     * @verifies return logical path of a file inside the folder
     */
    @Test
    void confine_shouldReturnLogicalPathOfAFileInsideTheFolder() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        Files.writeString(folder.resolve("a.txt"), "x");
        Optional<Path> result = MediaPaths.confine(folder, List.of("a.txt"));
        assertTrue(result.isPresent());
        assertEquals(folder.resolve("a.txt"), result.get());
    }

    /**
     * @see MediaPaths#confine(Path, List)
     * @verifies return logical path for multi-segment lists
     */
    @Test
    void confine_shouldReturnLogicalPathForMultiSegmentLists() throws IOException {
        Path folder = Files.createDirectories(tmp.resolve("pi/model"));
        Files.writeString(folder.resolve("m.bin"), "x");
        Optional<Path> result = MediaPaths.confine(tmp.resolve("pi"), List.of("model", "m.bin"));
        assertEquals(Optional.of(folder.resolve("m.bin")), result);
    }

    /**
     * @see MediaPaths#confine(Path, List)
     * @verifies allow a folder that is a symlink
     */
    @Test
    void confine_shouldAllowAFolderThatIsASymlink() throws IOException {
        Path media = Files.createDirectory(tmp.resolve("media"));
        Path pi = Files.createDirectory(media.resolve("pi"));
        Files.writeString(pi.resolve("a.txt"), "x");
        Files.createSymbolicLink(media.resolve("pi_001"), Path.of("pi"));
        Optional<Path> result = MediaPaths.confine(media.resolve("pi_001"), List.of("a.txt"));
        assertEquals(Optional.of(media.resolve("pi_001").resolve("a.txt")), result);
    }

    /**
     * @see MediaPaths#confine(Path, List)
     * @verifies allow a media root on another mount
     */
    @Test
    void confine_shouldAllowAMediaRootOnAnotherMount() throws IOException {
        Path other = Files.createDirectory(tmp.resolve("other"));
        Files.writeString(other.resolve("a.txt"), "x");
        Path root = Files.createSymbolicLink(tmp.resolve("root"), other);
        assertTrue(MediaPaths.confine(root, List.of("a.txt")).isPresent());
    }

    /**
     * @see MediaPaths#confine(Path, List)
     * @verifies reject a file symlink leaving the folder
     */
    @Test
    void confine_shouldRejectAFileSymlinkLeavingTheFolder() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        Path secret = Files.writeString(tmp.resolve("secret.txt"), "x");
        Files.createSymbolicLink(folder.resolve("a.txt"), secret);
        assertTrue(MediaPaths.confine(folder, List.of("a.txt")).isEmpty());
    }

    /**
     * @see MediaPaths#confine(Path, List)
     * @verifies reject a symlinked subdirectory leaving the folder
     */
    @Test
    void confine_shouldRejectASymlinkedSubdirectoryLeavingTheFolder() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        Path outside = Files.createDirectory(tmp.resolve("outside"));
        Files.writeString(outside.resolve("m.bin"), "x");
        Files.createSymbolicLink(folder.resolve("model"), outside);
        assertTrue(MediaPaths.confine(folder, List.of("model", "m.bin")).isEmpty());
    }

    /**
     * @see MediaPaths#confine(Path, List)
     * @verifies reject a missing file
     */
    @Test
    void confine_shouldRejectAMissingFile() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        assertTrue(MediaPaths.confine(folder, List.of("missing.txt")).isEmpty());
        assertTrue(MediaPaths.confine(tmp.resolve("nofolder"), List.of("a.txt")).isEmpty());
    }

    /**
     * @see MediaPaths#confine(Path, List)
     * @verifies reject a directory
     */
    @Test
    void confine_shouldRejectADirectory() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        Files.createDirectory(folder.resolve("sub"));
        assertTrue(MediaPaths.confine(folder, List.of("sub")).isEmpty());
    }

    /**
     * @see MediaPaths#baseNameCandidates(Path, String, Set)
     * @verifies list same named images sorted
     */
    @Test
    void baseNameCandidates_shouldListSameNamedImagesSorted() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        for (String name : List.of("1.tif", "1.png", "1.JPG", "1.xml", "10.jpg")) {
            Files.writeString(folder.resolve(name), "x");
        }
        assertEquals(List.of("1.JPG", "1.png"), MediaPaths.baseNameCandidates(folder, "1.tif", MediaPaths.IMAGE_EXTENSIONS));
        assertEquals(List.of(), MediaPaths.baseNameCandidates(tmp.resolve("missing"), "1.tif", MediaPaths.IMAGE_EXTENSIONS));
    }

    /**
     * @see MediaPaths#confineWithBaseNameFallback(Path, String, Set)
     * @verifies find a jpg for an indexed tif
     */
    @Test
    void confineWithBaseNameFallback_shouldFindAJpgForAnIndexedTif() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        Files.writeString(folder.resolve("00000001.jpg"), "x");
        Optional<Path> result = MediaPaths.confineWithBaseNameFallback(folder, "00000001.tif", MediaPaths.IMAGE_EXTENSIONS);
        assertEquals(Optional.of(folder.resolve("00000001.jpg")), result);
    }

    /**
     * @see MediaPaths#confineWithBaseNameFallback(Path, String, Set)
     * @verifies prefer the exact name
     */
    @Test
    void confineWithBaseNameFallback_shouldPreferTheExactName() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        Files.writeString(folder.resolve("1.jpg"), "x");
        Files.writeString(folder.resolve("1.tif"), "x");
        Optional<Path> result = MediaPaths.confineWithBaseNameFallback(folder, "1.tif", MediaPaths.IMAGE_EXTENSIONS);
        assertEquals(Optional.of(folder.resolve("1.tif")), result);
    }

    /**
     * @see MediaPaths#confineWithBaseNameFallback(Path, String, Set)
     * @verifies skip a directory named like an image
     */
    @Test
    void confineWithBaseNameFallback_shouldSkipADirectoryNamedLikeAnImage() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        Files.createDirectory(folder.resolve("00000001.jpg"));
        Files.writeString(folder.resolve("00000001.png"), "x");
        Optional<Path> result = MediaPaths.confineWithBaseNameFallback(folder, "00000001.tif", MediaPaths.IMAGE_EXTENSIONS);
        assertEquals(Optional.of(folder.resolve("00000001.png")), result);
    }

    /**
     * @see MediaPaths#confineWithBaseNameFallback(Path, String, Set)
     * @verifies ignore non-image extensions
     */
    @Test
    void confineWithBaseNameFallback_shouldIgnoreNonImageExtensions() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        Files.writeString(folder.resolve("1.xml"), "x");
        Files.writeString(folder.resolve("1.txt"), "x");
        assertTrue(MediaPaths.confineWithBaseNameFallback(folder, "1.tif", MediaPaths.IMAGE_EXTENSIONS).isEmpty());
    }

    /**
     * @see MediaPaths#confineWithBaseNameFallback(Path, String, Set)
     * @verifies be deterministic with several candidates
     */
    @Test
    void confineWithBaseNameFallback_shouldBeDeterministicWithSeveralCandidates() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("pi"));
        for (String name : List.of("1.png", "1.jpg", "1.webp")) {
            Files.writeString(folder.resolve(name), "x");
        }
        for (int i = 0; i < 5; i++) {
            Optional<Path> result = MediaPaths.confineWithBaseNameFallback(folder, "1.tif", MediaPaths.IMAGE_EXTENSIONS);
            assertEquals(Optional.of(folder.resolve("1.jpg")), result);
        }
    }

    /**
     * @see MediaPaths#firstNameWithSuffix(Path, List)
     * @verifies prefer earlier suffix and sort names
     */
    @Test
    void firstNameWithSuffix_shouldPreferEarlierSuffixAndSortNames() throws IOException {
        Files.writeString(tmp.resolve("b_de.xml"), "x");
        Files.writeString(tmp.resolve("a_de.xml"), "x");
        Files.writeString(tmp.resolve("z_ger.xml"), "x");
        assertEquals(Optional.of("z_ger.xml"), MediaPaths.firstNameWithSuffix(tmp, List.of("_ger.xml", "_de.xml")));
        assertEquals(Optional.of("a_de.xml"), MediaPaths.firstNameWithSuffix(tmp, List.of("_de.xml")));
        assertEquals(Optional.empty(), MediaPaths.firstNameWithSuffix(tmp, List.of("_fre.xml", "_fr.xml")));
    }

    /**
     * @see MediaPaths#firstNameWithSuffix(Path, List)
     * @verifies return empty for missing folder
     */
    @Test
    void firstNameWithSuffix_shouldReturnEmptyForMissingFolder() throws IOException {
        assertEquals(Optional.empty(), MediaPaths.firstNameWithSuffix(tmp.resolve("fehlt"), List.of("_de.xml")));
    }

    /**
     * @see MediaPaths#openNoFollow(Path)
     * @verifies open file in linked folder
     */
    @Test
    void openNoFollow_shouldOpenFileInLinkedFolder() throws IOException {
        Path real = Files.createDirectories(tmp.resolve("pi_real"));
        Files.writeString(real.resolve("a.txt"), "content");
        Path linked = Files.createSymbolicLink(tmp.resolve("pi"), Path.of("pi_real"));
        try (InputStream in = MediaPaths.openNoFollow(linked.resolve("a.txt"))) {
            assertEquals("content", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /**
     * @see MediaPaths#openNoFollow(Path)
     * @verifies refuse file that is a symbolic link
     */
    @Test
    void openNoFollow_shouldRefuseFileThatIsASymbolicLink() throws IOException {
        Path target = Files.writeString(tmp.resolve("a.txt"), "content");
        Path link = Files.createSymbolicLink(tmp.resolve("link.txt"), target);
        assertThrows(IOException.class, () -> MediaPaths.openNoFollow(link).close());
    }

    /**
     * @see MediaPaths#listNames(Path)
     * @verifies list names sorted and return empty for missing folder
     */
    @Test
    void listNames_shouldListNamesSortedAndReturnEmptyForMissingFolder() throws IOException {
        Files.writeString(tmp.resolve("b.mtl"), "x");
        Files.createDirectories(tmp.resolve("c"));
        Files.writeString(tmp.resolve("a.jpg"), "x");
        assertEquals(List.of("a.jpg", "b.mtl", "c"), MediaPaths.listNames(tmp));
        assertEquals(List.of(), MediaPaths.listNames(tmp.resolve("fehlt")));
        assertEquals(List.of(), MediaPaths.listNames(tmp.resolve("a.jpg")));
    }

    /**
     * @see MediaPaths#isGif(Path)
     * @verifies require extension and signature
     */
    @Test
    void isGif_shouldRequireExtensionAndSignature() throws IOException {
        Path gif = Files.write(tmp.resolve("a.gif"), GIF_BYTES);
        Path upper = Files.write(tmp.resolve("b.GIF"), GIF_BYTES);
        Path fakeGif = Files.write(tmp.resolve("c.gif"), JPEG_BYTES);
        Path renamed = Files.write(tmp.resolve("d.jpg"), GIF_BYTES);
        Path tiny = Files.write(tmp.resolve("e.gif"), new byte[] { 'G' });
        assertTrue(MediaPaths.isGif(gif));
        assertTrue(MediaPaths.isGif(upper));
        assertFalse(MediaPaths.isGif(fakeGif));
        assertFalse(MediaPaths.isGif(renamed));
        assertFalse(MediaPaths.isGif(tiny));
    }

    /**
     * @see MediaPaths#isPageFileName(String)
     * @verifies accept page images including jpe and pdf files
     */
    @Test
    void isPageFileName_shouldAcceptPageImagesIncludingJpeAndPdfFiles() {
        for (String name : List.of("1.tif", "1.JPG", "1.jpe", "1.jp2", "1.jpx", "1.j2k", "1.bmp", "1.webp", "1.pdf", "1.PDF")) {
            assertTrue(MediaPaths.isPageFileName(name), name);
        }
    }

    /**
     * @see MediaPaths#isPageFileName(String)
     * @verifies reject other files
     */
    @Test
    void isPageFileName_shouldRejectOtherFiles() {
        for (String name : List.of("1.xml", "1.svg", "1.mp3", "1.obj", "1", "1.html")) {
            assertFalse(MediaPaths.isPageFileName(name), name);
        }
    }

    /**
     * @see MediaPaths#isCompanionFileName(String)
     * @verifies accept material buffer image and texture files
     */
    @Test
    void isCompanionFileName_shouldAcceptMaterialBufferImageAndTextureFiles() {
        for (String name : List.of("m.mtl", "m.bin", "t.jpg", "t.PNG", "t.webp", "t.bmp", "t.tga", "t.dds", "t.ktx", "t.KTX2", "t.hdr", "t.exr",
                "t.basis")) {
            assertTrue(MediaPaths.isCompanionFileName(name), name);
        }
    }

    /**
     * @see MediaPaths#isCompanionFileName(String)
     * @verifies reject active content and other files
     */
    @Test
    void isCompanionFileName_shouldRejectActiveContentAndOtherFiles() {
        for (String name : List.of("t.svg", "t.html", "t.htm", "t.xml", "t.xhtml", "m.obj", "m.svx.json", "d.pdf", "notiz.txt", "ohne")) {
            assertFalse(MediaPaths.isCompanionFileName(name), name);
        }
    }
}
