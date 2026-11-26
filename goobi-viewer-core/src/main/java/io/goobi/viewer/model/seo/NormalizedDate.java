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
package io.goobi.viewer.model.seo;

/**
 * Represents a normalized publication date, either a single date of varying precision or a range of years.
 *
 * @param startYear year of the date or the beginning of the range
 * @param startMonth month of the start date; null if unknown
 * @param startDay day of the start date; null if unknown
 * @param endYear last year of a range; null if the value is not a range
 */
public record NormalizedDate(int startYear, Integer startMonth, Integer startDay, Integer endYear) {

    /**
     * Checks whether this date is a range of years.
     *
     * @return true if an end year is set; false otherwise
     */
    public boolean isRange() {
        return endYear != null;
    }

    /**
     * Returns the date in ISO 8601 form as accepted by schema.org.
     *
     * @return {@code YYYY-MM-DD}, {@code YYYY-MM} or {@code YYYY}; only the start year for ranges
     */
    public String toSchemaOrg() {
        StringBuilder sb = new StringBuilder(String.format("%04d", startYear));
        if (!isRange() && startMonth != null) {
            sb.append('-').append(String.format("%02d", startMonth));
            if (startDay != null) {
                sb.append('-').append(String.format("%02d", startDay));
            }
        }
        return sb.toString();
    }

    /**
     * Returns the date in ISO 8601 form, with ranges written as an interval.
     *
     * @return {@code YYYY-MM-DD}, {@code YYYY-MM}, {@code YYYY} or {@code YYYY/YYYY} for ranges
     * @should write range with slash
     * @should keep month precision
     */
    public String toIso() {
        if (isRange()) {
            return String.format("%04d/%04d", startYear, endYear);
        }
        return toSchemaOrg();
    }

    /**
     * Returns the date in the form expected by Highwire Press tags.
     *
     * @return {@code YYYY/MM/DD} for day precision; {@code YYYY} otherwise, for ranges the start year only
     * @should write full date with slashes
     * @should write year for month precision
     * @should write start year for range
     */
    public String toHighwire() {
        if (!isRange() && startMonth != null && startDay != null) {
            return String.format("%04d/%02d/%02d", startYear, startMonth, startDay);
        }
        return String.format("%04d", startYear);
    }

    /**
     * Returns the date in the form shown to humans.
     *
     * @return {@code YYYY} or {@code YYYY–YYYY} for ranges
     */
    public String toDisplay() {
        String start = String.format("%04d", startYear);
        return isRange() ? start + "–" + String.format("%04d", endYear) : start;
    }
}
