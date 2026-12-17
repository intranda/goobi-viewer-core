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
package io.goobi.viewer.model.job.download;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfDownloadJobTest {

    /**
     * @see PdfDownloadJob#removeFilesForRecord(String,Path)
     * @verifies delete only files of the given record
     */
    @Test
    void removeFilesForRecord_shouldDeleteOnlyFilesOfTheGivenRecord(@TempDir Path folder) throws IOException {
        Path own1 = Files.createFile(folder.resolve("PPN123_ignorePdfSources_default.pdf"));
        Path own2 = Files.createFile(folder.resolve("PPN123_LOG_0001_ignorePdfSources_default.pdf"));
        Path otherPrefix = Files.createFile(folder.resolve("PPN1234_ignorePdfSources_default.pdf"));
        Path otherRecord = Files.createFile(folder.resolve("PPN999_ignorePdfSources_default.pdf"));

        Assertions.assertEquals(2, PdfDownloadJob.removeFilesForRecord("PPN123", folder));
        Assertions.assertFalse(Files.exists(own1));
        Assertions.assertFalse(Files.exists(own2));
        Assertions.assertTrue(Files.exists(otherPrefix));
        Assertions.assertTrue(Files.exists(otherRecord));
    }

    /**
     * @see PdfDownloadJob#removeFilesForRecord(String,Path)
     * @verifies not delete locked files
     */
    @Test
    void removeFilesForRecord_shouldNotDeleteLockedFiles(@TempDir Path folder) throws IOException {
        Path locked = Files.createFile(folder.resolve("PPN123_ignorePdfSources_default.pdf"));
        Files.createFile(folder.resolve("PPN123_ignorePdfSources_default" + DownloadJob.FILE_EXTENSION_CREATING_LOCK));

        Assertions.assertEquals(0, PdfDownloadJob.removeFilesForRecord("PPN123", folder));
        Assertions.assertTrue(Files.exists(locked));
    }
}
