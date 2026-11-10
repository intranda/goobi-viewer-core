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

import io.goobi.viewer.controller.DataManager;

/**
 * Generator URIs that identify which part of the Goobi viewer created an annotation.
 * <p>
 * Comments carry the fixed {@link #COMMENTS} generator. Campaign annotations carry the URI of the question they were created with, which starts
 * with {@link #campaignGeneratorPrefix()}.
 */
public final class AnnotationGenerators {

    /** Generator of annotations created by the comment function. */
    public static final URI COMMENTS = URI.create("https://goobi.io/ns/annotation/generator/comments");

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
     * @return the prefix shared by the URIs of all campaign questions
     */
    public static String campaignGeneratorPrefix() {
        return DataManager.getInstance().getConfiguration().getRestApiUrl() + "crowdsourcing/campaigns/";
    }
}
