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
package io.goobi.viewer.model.security.user;

import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;

/**
 * Gives tests outside of this package access to the comment storage used by {@link UserTools}.
 */
public final class UserToolsTestSupport {

    private UserToolsTestSupport() {
    }

    /**
     * Use the given comment storage in {@link UserTools}.
     *
     * @param lister comment lister
     * @param saver comment saver
     * @param deleter comment deleter
     */
    public static void setCommentStorage(SolrAnnotationLister<Comment> lister, AnnotationSaver saver, AnnotationDeleter deleter) {
        UserTools.setCommentLister(lister);
        UserTools.setCommentSaver(saver);
        UserTools.setCommentDeleter(deleter);
    }

    /**
     * Reset {@link UserTools} to the default comment storage.
     */
    public static void resetCommentStorage() {
        setCommentStorage(null, null, null);
    }
}
