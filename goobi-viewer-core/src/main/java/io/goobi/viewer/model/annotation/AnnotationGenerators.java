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

import java.net.URI;

/**
 * Generator URIs that identify which part of the Goobi viewer created an annotation.
 * <p>
 * Comments carry the fixed {@link #COMMENTS} generator. Campaign annotations carry the URI of the question they were created with; the index
 * stores the campaign and question ids extracted from it.
 */
public final class AnnotationGenerators {

    /** Generator of annotations created by the comment function. */
    public static final URI COMMENTS = URI.create("https://goobi.io/ns/annotation/generator/comments");

    /** Generator of annotations created by the crowdsourcing module from user generated content. */
    public static final URI CROWDSOURCING_MODULE = URI.create("https://goobi.io/ns/annotation/generator/crowdsourcing-module");

    /** Generator of annotations exported from crowdsourcing annotations whose campaign question no longer exists. */
    public static final URI DELETED_CAMPAIGN_QUESTION = URI.create("https://goobi.io/ns/annotation/generator/deleted-campaign-question");

    private AnnotationGenerators() {
    }

    /**
     * @param generator generator URI of an annotation, may be null
     * @return true if the generator is the comment function
     */
    public static boolean isComments(URI generator) {
        return COMMENTS.equals(generator);
    }

    /**
     * @param generator generator URI of an annotation, may be null
     * @return true if the generator is the crowdsourcing module
     * @should recognize module generator
     */
    public static boolean isCrowdsourcingModule(URI generator) {
        return CROWDSOURCING_MODULE.equals(generator);
    }
}
