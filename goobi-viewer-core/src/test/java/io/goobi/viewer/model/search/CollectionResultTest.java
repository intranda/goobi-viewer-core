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
package io.goobi.viewer.model.search;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class CollectionResultTest {

    /**
     * @see CollectionResult#addFacetValues(Collection)
     * @verifies keep every value when called concurrently
     */
    @Test
    void addFacetValues_shouldKeepEveryValueWhenCalledConcurrently() {
        CollectionResult result = new CollectionResult("a");
        IntStream.range(0, 20_000).parallel().forEach(i -> result.addFacetValues(List.of("v" + i)));
        assertEquals(20_000, new ArrayList<>(result.getFacetValues()).size());
    }
}
