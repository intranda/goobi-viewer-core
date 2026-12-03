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

/**
 * Limits the number of results that a single request to a public interface (REST API, RSS servlet) may return or process.
 *
 * <p>The upper limit is {@link Configuration#getWebApiMaxResultRows()}. A client-supplied row count above it is reduced to the limit;
 * a missing or negative count falls back to the given default, which is itself subject to the limit.
 */
public final class ResultRowLimits {

    private ResultRowLimits() {
        // utility class
    }

    /**
     * Returns the number of rows to fetch for a client-supplied row count, limited to the configured maximum.
     *
     * @param requested row count from the request; may be null
     * @param defaultRows row count to use when {@code requested} is null or negative
     * @return the row count to use, between 0 and {@link Configuration#getWebApiMaxResultRows()}
     */
    public static int clamp(Integer requested, int defaultRows) {
        return clamp(requested, defaultRows, DataManager.getInstance().getConfiguration().getWebApiMaxResultRows());
    }

    /**
     * Returns the number of rows to fetch for a client-supplied row count, limited to {@code maxRows}.
     *
     * @param requested row count from the request; may be null
     * @param defaultRows row count to use when {@code requested} is null or negative
     * @param maxRows upper limit
     * @return the row count to use, between 0 and {@code maxRows}
     * @should return default if requested is null
     * @should return default if requested is negative
     * @should return requested if within limit
     * @should return max if requested exceeds limit
     * @should limit default to max
     * @should return zero for negative default
     */
    static int clamp(Integer requested, int defaultRows, int maxRows) {
        int rows = requested == null || requested < 0 ? defaultRows : requested;
        return Math.max(0, Math.min(rows, maxRows));
    }

    /**
     * @return the configured maximum number of result rows per request
     */
    public static int getMaxRows() {
        return DataManager.getInstance().getConfiguration().getWebApiMaxResultRows();
    }
}
