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
package io.goobi.viewer.model.annotation;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Identifiers of annotations that were migrated from the former database tables. The migration derives the new identifier from the table and
 * the numeric id of the row, so URIs with the old numeric id (e.g. <code>/annotations/annotation_123</code>) can be redirected to the new ones
 * without a lookup.
 */
public final class LegacyAnnotationIds {

    /** Former table of crowdsourcing (campaign) annotations. */
    public static final String TABLE_CROWDSOURCING = "annotations_crowdsourcing";
    /** Former table of comments. */
    public static final String TABLE_COMMENTS = "annotations_comments";

    private LegacyAnnotationIds() {
    }

    /**
     * @param table former table of the annotation
     * @param legacyId numeric id of the annotation in that table
     * @return identifier of the migrated annotation (name based UUID of table and id)
     * @should return name based uuid of table and id
     */
    public static String toAnnotationId(String table, long legacyId) {
        return UUID.nameUUIDFromBytes((table + ":" + legacyId).getBytes(StandardCharsets.UTF_8)).toString();
    }

    /**
     * @param legacyId numeric id of a former crowdsourcing annotation
     * @return identifier of the migrated annotation
     */
    public static String toCrowdsourcingAnnotationId(long legacyId) {
        return toAnnotationId(TABLE_CROWDSOURCING, legacyId);
    }

    /**
     * @param legacyId numeric id of a former comment
     * @return identifier of the migrated comment
     */
    public static String toCommentId(long legacyId) {
        return toAnnotationId(TABLE_COMMENTS, legacyId);
    }
}
