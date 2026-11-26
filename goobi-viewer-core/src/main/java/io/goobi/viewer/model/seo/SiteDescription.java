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

import java.util.Optional;

import org.apache.commons.lang3.StringUtils;

/**
 * Prepares the website description that administrators maintain in the theme settings.
 */
public final class SiteDescription {

    private SiteDescription() {
    }

    /**
     * Prepares the website description for output.
     *
     * @param value description as entered in the theme settings; may be null
     * @return plain text of at most 160 characters; empty if the value is null or blank
     * @should return empty if value null
     * @should return empty if value blank
     * @should return truncated plain text
     */
    public static Optional<String> read(String value) {
        return Optional.ofNullable(value)
                .map(SeoValueFormatter::toPlainText)
                .filter(StringUtils::isNotBlank)
                .map(text -> SeoValueFormatter.truncate(text, DescriptionResolver.MAX_LENGTH));
    }
}
