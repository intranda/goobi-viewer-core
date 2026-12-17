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
package io.goobi.viewer;

import java.lang.reflect.Field;

import org.mockito.Mockito;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrSearchIndex;

/**
 * Installs a Mockito mock as the search index of the {@link DataManager}, so that tests need no reachable Solr (not even for the ping in
 * {@link DataManager#getSearchIndex()}). {@link #restore()} puts the previous instance back.
 */
public final class MockedSearchIndex {

    private final SolrSearchIndex previous;
    private final SolrSearchIndex mock = Mockito.mock(SolrSearchIndex.class);

    private MockedSearchIndex() {
        previous = (SolrSearchIndex) set(null, false);
        set(mock, true);
    }

    public static MockedSearchIndex install() {
        return new MockedSearchIndex();
    }

    public SolrSearchIndex getMock() {
        return mock;
    }

    public void restore() {
        set(previous, true);
    }

    private static Object set(SolrSearchIndex value, boolean write) {
        try {
            Field field = DataManager.class.getDeclaredField("searchIndex");
            field.setAccessible(true);
            Object old = field.get(DataManager.getInstance());
            if (write) {
                field.set(DataManager.getInstance(), value);
            }
            return old;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
