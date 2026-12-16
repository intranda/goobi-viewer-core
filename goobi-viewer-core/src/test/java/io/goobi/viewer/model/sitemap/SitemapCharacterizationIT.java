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
package io.goobi.viewer.model.sitemap;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RANK_TITLE;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Characterizes which records the sitemap generator lists.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class SitemapCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String ROOT_URL = "https://viewer.example.org/viewer/";

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, RANK_TITLE));
    }

    /**
     * @see Sitemap#generate(String, String)
     * @verifies contain urls of open works
     */
    @Test
    void generate_shouldContainUrlsOfOpenWorks(@TempDir Path outputDir) throws Exception {
        List<File> files = new Sitemap().generate(ROOT_URL, outputDir.toString());

        StringBuilder content = new StringBuilder();
        for (File file : files) {
            content.append(read(file));
        }
        String sitemap = content.toString();
        assertTrue(sitemap.contains("/" + OPEN + "/"), "Sitemap does not contain " + OPEN);
        assertTrue(sitemap.contains("/" + RANK_TITLE + "/"), "Sitemap does not contain " + RANK_TITLE);
    }

    private static String read(File file) throws IOException {
        if (file.getName().endsWith(".gz")) {
            try (InputStream in = new GZIPInputStream(Files.newInputStream(file.toPath()))) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return Files.readString(file.toPath(), StandardCharsets.UTF_8);
    }
}
