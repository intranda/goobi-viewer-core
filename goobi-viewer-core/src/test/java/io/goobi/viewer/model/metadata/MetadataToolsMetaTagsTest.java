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
package io.goobi.viewer.model.metadata;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.model.viewer.StructElement;

/**
 * Pins the Dublin Core and Highwire Press output of {@link MetadataTools} against reference files.
 */
class MetadataToolsMetaTagsTest extends AbstractTest {

    private static final String REFERENCE_DIR = "/seo/metatags/";

    static Stream<String> fixtureNames() {
        return MetaTagFixtures.all().keySet().stream();
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement)
     * @verifies match reference output
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtureNames")
    void generateDublinCoreMetaTags_shouldMatchReferenceOutput(String fixtureName) throws Exception {
        StructElement se = MetaTagFixtures.all().get(fixtureName).get();
        Assertions.assertEquals(normalize(readReference(fixtureName + "-dc.txt")), normalize(MetadataTools.generateDublinCoreMetaTags(se)));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, java.util.List)
     * @verifies match reference output
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtureNames")
    void generateHighwirePressMetaTags_shouldMatchReferenceOutput(String fixtureName) throws Exception {
        StructElement se = MetaTagFixtures.all().get(fixtureName).get();
        String actual = MetadataTools.generateHighwirePressMetaTags(se, MetaTagFixtures.resources(fixtureName));
        Assertions.assertEquals(normalize(readReference(fixtureName + "-highwire.txt")), normalize(actual));
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement)
     * @verifies start with line break
     */
    @Test
    void generateDublinCoreMetaTags_shouldStartWithLineBreak() {
        Assertions.assertTrue(MetadataTools.generateDublinCoreMetaTags(MetaTagFixtures.monograph()).startsWith("\r\n<"));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, java.util.List)
     * @verifies start with line break
     */
    @Test
    void generateHighwirePressMetaTags_shouldStartWithLineBreak() throws Exception {
        Assertions.assertTrue(MetadataTools.generateHighwirePressMetaTags(MetaTagFixtures.monograph(), MetaTagFixtures.resources("monograph"))
                .startsWith("\r\n<"));
    }

    private static String readReference(String fileName) throws IOException {
        try (InputStream in = MetadataToolsMetaTagsTest.class.getResourceAsStream(REFERENCE_DIR + fileName)) {
            Assertions.assertNotNull(in, "Missing reference file " + fileName);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n").stripTrailing();
    }
}
