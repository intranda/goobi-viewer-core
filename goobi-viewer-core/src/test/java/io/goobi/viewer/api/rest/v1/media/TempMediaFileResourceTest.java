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
package io.goobi.viewer.api.rest.v1.media;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class TempMediaFileResourceTest {

    /**
     * @see TempMediaFileResource#hasValidNames(String...)
     * @verifies reject traversal and escape sequences
     */
    @Test
    void hasValidNames_shouldRejectTraversalAndEscapeSequences() {
        for (String name : List.of("..", ".", "../x", "a\\b", "..U002Fx", "xU005Cy.jpg", "a:b.jpg", "a%b.jpg", "a$b.jpg", "")) {
            assertFalse(TempMediaFileResource.hasValidNames("4f1c2b6e-upload", name), name);
            assertFalse(TempMediaFileResource.hasValidNames(name), name);
        }
        assertFalse(TempMediaFileResource.hasValidNames((String) null));
    }

    /**
     * @see TempMediaFileResource#hasValidNames(String...)
     * @verifies accept upload folder and file names
     */
    @Test
    void hasValidNames_shouldAcceptUploadFolderAndFileNames() {
        assertTrue(TempMediaFileResource.hasValidNames("4f1c2b6e-8d3a-4f7e-9c11-0a2b3c4d5e6f", "Seite 01 (Titel).jpg"));
        assertTrue(TempMediaFileResource.hasValidNames("upload", "Nieder mit Spartakus!.tif"));
    }
}
