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
package io.goobi.viewer.model.annotation.serialization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnnotationFileStoreTest {

    @TempDir
    Path tmp;

    private AnnotationFileStore store;

    @BeforeEach
    void setUp() {
        store = new AnnotationFileStore(pi -> tmp.resolve("annotations").resolve(pi));
    }

    @Test
    void write_shouldCreateFolderAndFile() throws IOException {
        store.write("PPN1", "abc", "{\"a\":\"ä\"}");
        Path file = tmp.resolve("annotations").resolve("PPN1").resolve("abc.json");
        assertTrue(Files.isRegularFile(file));
        assertEquals("{\"a\":\"ä\"}", Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(file, store.getFile("PPN1", "abc"));
    }

    @Test
    void write_shouldReplaceExistingFile() throws IOException {
        store.write("PPN1", "abc", "{\"v\":1}");
        store.write("PPN1", "abc", "{\"v\":2}");
        Path folder = tmp.resolve("annotations").resolve("PPN1");
        assertEquals("{\"v\":2}", Files.readString(folder.resolve("abc.json"), StandardCharsets.UTF_8));
        try (Stream<Path> files = Files.list(folder)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void read_shouldReturnWrittenContent() throws IOException {
        store.write("PPN1", "abc", "{\"v\":1}");
        assertEquals("{\"v\":1}", store.read("PPN1", "abc").orElseThrow());
    }

    @Test
    void read_shouldReturnEmptyIfMissing() throws IOException {
        assertTrue(store.read("PPN1", "abc").isEmpty());
    }

    @Test
    void delete_shouldRemoveFileAndEmptyFolder() throws IOException {
        store.write("PPN1", "abc", "{}");
        assertTrue(store.delete("PPN1", "abc"));
        assertFalse(Files.exists(tmp.resolve("annotations").resolve("PPN1")));
    }

    @Test
    void delete_shouldReturnFalseIfMissing() throws IOException {
        assertFalse(store.delete("PPN1", "abc"));
    }

    @Test
    void delete_shouldKeepFolderWithOtherFiles() throws IOException {
        store.write("PPN1", "abc", "{}");
        store.write("PPN1", "def", "{}");
        assertTrue(store.delete("PPN1", "abc"));
        assertTrue(Files.isRegularFile(tmp.resolve("annotations").resolve("PPN1").resolve("def.json")));
    }

    @Test
    void checkAnnotationId_shouldRejectPathTraversal() {
        for (String id : new String[] { "../x", "a/b", "..", ".", "", null, "a".repeat(129) }) {
            assertThrows(IllegalArgumentException.class, () -> AnnotationFileStore.checkAnnotationId(id), String.valueOf(id));
        }
        String uuid = "6f1c2b3a-1111-2222-3333-444455556666";
        assertEquals(uuid, AnnotationFileStore.checkAnnotationId(uuid));
        assertEquals("geo", AnnotationFileStore.checkAnnotationId("geo"));
    }

    @Test
    void write_shouldRejectInvalidId() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> store.write("PPN1", "../evil", "{}"));
        try (Stream<Path> files = Files.walk(tmp)) {
            assertEquals(0, files.filter(Files::isRegularFile).count());
        }
    }

    @Test
    void write_shouldRejectInvalidPi() throws IOException {
        for (String pi : new String[] { "..", ".", "", " ", null, "a/b", "../PPN1", "a\\b" }) {
            assertThrows(IllegalArgumentException.class, () -> store.write(pi, "abc", "{}"), String.valueOf(pi));
        }
        try (Stream<Path> files = Files.walk(tmp)) {
            assertEquals(0, files.filter(Files::isRegularFile).count());
        }
    }

    @Test
    void write_shouldRejectFolderNotNamedLikePi() throws IOException {
        AnnotationFileStore misresolving = new AnnotationFileStore(pi -> tmp.resolve("annotations").resolve(pi).resolve(".."));
        assertThrows(IllegalArgumentException.class, () -> misresolving.write("PPN1", "abc", "{}"));
        try (Stream<Path> files = Files.walk(tmp)) {
            assertEquals(0, files.filter(Files::isRegularFile).count());
        }
    }
}
