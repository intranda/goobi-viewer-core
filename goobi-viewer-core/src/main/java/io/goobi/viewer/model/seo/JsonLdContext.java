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
 * Request-specific values the JSON-LD builder cannot derive from the record itself.
 *
 * @param url absolute URL of the record
 * @param imageUrl absolute URL of the image; null if there is none or it is not accessible
 * @param siteName name of the website
 * @param anchorUrl absolute URL of the anchor record; null if there is none
 * @param archiveParent archive node the record is part of; null if there is none or it may not be linked
 */
public record JsonLdContext(String url, String imageUrl, String siteName, String anchorUrl, ArchiveLink archiveParent) {
}
