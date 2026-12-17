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
package io.goobi.viewer.dao.impl;

import java.io.IOException;
import java.io.InputStream;

import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;

/**
 * Loads the shared database test fixture from the class path, so that it is reachable from other modules through the test jar.
 */
public final class TestDataset {

    private static final String RESOURCE = "/test_db_dataset.xml";

    private TestDataset() {
    }

    /**
     * Sets the shared fixture as the data set of the given tester.
     *
     * @param tester database tester that inserts the data set on setup
     * @throws IOException if the fixture cannot be read
     * @throws DataSetException if the fixture is not a valid data set
     */
    public static void load(MariaDbJdbcDatabaseTester tester) throws IOException, DataSetException {
        try (InputStream is = TestDataset.class.getResourceAsStream(RESOURCE)) {
            if (is == null) {
                throw new IOException("Test data set not found on the class path: " + RESOURCE);
            }
            tester.setDataSet(new FlatXmlDataSetBuilder().setColumnSensing(true).build(is));
        }
    }
}
