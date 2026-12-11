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
package io.goobi.viewer.model.statistics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;

/**
 * Characterizes the records the moving wall statistics count for a year.
 */
@Tag("characterization")
@ResourceLock("DataManager")
class MovingWallAnnualStatisticsCharacterizationIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String MOVING_WALL_RECORD = "mediatest_movingwall_a";

    /**
     * @see MovingWallAnnualStatistics#exportAsCSV(String)
     * @verifies count expired moving wall record
     */
    @Test
    void exportAsCSV_shouldCountExpiredMovingWallRecord() throws Exception {
        String csv = new MovingWallAnnualStatistics(2001).exportAsCSV(";");

        assertTrue(csv.lines().anyMatch(line -> line.contains(";" + MOVING_WALL_RECORD + ";")), "No row for " + MOVING_WALL_RECORD + ": " + csv);
    }
}
