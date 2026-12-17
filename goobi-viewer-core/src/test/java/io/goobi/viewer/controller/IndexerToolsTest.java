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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;

class IndexerToolsTest extends AbstractTest {

    /**
     * @verifies create delete file in hotfolder when trace flag is true
     */
    @Test
    void deleteRecord_shouldCreateDeleteFileInHotfolderWhenTraceFlagIsTrue() throws Exception {
        Path hotfolder = Paths.get(DataManager.getInstance().getConfiguration().getHotfolder());
        if (!Files.isDirectory(hotfolder)) {
            Files.createDirectory(hotfolder);
        }
        Path file = Paths.get(hotfolder.toAbsolutePath().toString(), "PPN123.delete");
        try {
            Assertions.assertTrue(IndexerTools.deleteRecord("PPN123", true, hotfolder));
            Assertions.assertTrue(Files.isRegularFile(file));
        } finally {
            if (Files.isRegularFile(file)) {
                Files.delete(file);
            }
            if (!Files.isDirectory(hotfolder)) {
                Files.delete(hotfolder);
            }
        }
    }

    /**
     * @verifies create purge file in hotfolder when trace flag is false
     */
    @Test
    void deleteRecord_shouldCreatePurgeFileInHotfolderWhenTraceFlagIsFalse() throws Exception {
        Path hotfolder = Paths.get(DataManager.getInstance().getConfiguration().getHotfolder());
        if (!Files.isDirectory(hotfolder)) {
            Files.createDirectory(hotfolder);
        }
        Path file = Paths.get(hotfolder.toAbsolutePath().toString(), "PPN123.purge");
        try {
            Assertions.assertTrue(IndexerTools.deleteRecord("PPN123", false, hotfolder));
            Assertions.assertTrue(Files.isRegularFile(file));
        } finally {
            if (Files.isRegularFile(file)) {
                Files.delete(file);
            }
            if (!Files.isDirectory(hotfolder)) {
                Files.delete(hotfolder);
            }
        }
    }

    /**
     * @verifies return original baseName if no files exist
     */
    @Test
    void findNamingScheme_shouldReturnOriginalBaseNameIfNoFilesExist() throws Exception {
        Path hotfolder = Paths.get(DataManager.getInstance().getConfiguration().getHotfolder());
        try {
            if (!Files.exists(hotfolder)) {
                Files.createDirectory(hotfolder);
            }
            Assertions.assertTrue(Files.isDirectory(hotfolder));

            Assertions.assertEquals("foo", IndexerTools.findNamingScheme("foo", "xml"));
        } finally {
            FileUtils.deleteDirectory(hotfolder.toFile());
        }
    }

    /**
     * @verifies return alternative naming scheme if initial name already exists
     */
    @Test
    void findNamingScheme_shouldReturnAlternativeNamingSchemeIfInitialNameAlreadyExists() throws Exception {
        Path hotfolder = Paths.get(DataManager.getInstance().getConfiguration().getHotfolder());
        try {
            if (!Files.exists(hotfolder)) {
                Files.createDirectory(hotfolder);
            }
            Assertions.assertTrue(Files.isDirectory(hotfolder));

            Path dataFolder = Paths.get(hotfolder.toAbsolutePath().toString(), "foo_data");
            Files.createDirectory(dataFolder);
            Assertions.assertTrue(Files.isDirectory(dataFolder));

            Assertions.assertTrue(IndexerTools.findNamingScheme("foo", "xml", dataFolder.toFile()).startsWith("foo#"));
        } finally {
            FileUtils.deleteDirectory(hotfolder.toFile());
        }
    }

    /**
     * @verifies return alternative naming scheme if annotations folder exists
     */
    @Test
    void findNamingScheme_shouldReturnAlternativeNamingSchemeIfAnnotationsFolderExists() throws Exception {
        Path hotfolder = Paths.get(DataManager.getInstance().getConfiguration().getHotfolder());
        try {
            if (!Files.exists(hotfolder)) {
                Files.createDirectory(hotfolder);
            }
            Path webAnnotationsDir = Files.createDirectory(hotfolder.resolve("foo" + IndexerTools.SUFFIX_ANNOTATIONS));
            Assertions.assertEquals("foo", IndexerTools.findNamingScheme("foo", "xml"));
            Assertions.assertTrue(IndexerTools.findNamingScheme("foo", "xml", webAnnotationsDir.toFile()).startsWith("foo#"));
        } finally {
            FileUtils.deleteDirectory(hotfolder.toFile());
        }
    }

    /**
     * @verifies complete without exception
     * @see IndexerTools#shutdown()
     */
    @Test
    void shutdown_shouldCompleteWithoutException() {
        // Verifies the executor shuts down cleanly even without any submitted tasks
        Assertions.assertDoesNotThrow(IndexerTools::shutdown);
    }
}
