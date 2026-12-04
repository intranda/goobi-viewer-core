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
package io.goobi.viewer.exceptions;

import java.io.Serializable;

/**
 * Thrown when the Solr search index cannot be reached or is unavailable.
 */
public class IndexUnreachableException extends Exception implements Serializable {

    private static final long serialVersionUID = -5840484445206784670L;

    /**
     * Creates a new IndexUnreachableException instance.
     *
     * @param string {@link java.lang.String}
     */
    public IndexUnreachableException(String string) {
        super(string);
    }

    /**
     * Creates a new IndexUnreachableException instance with a cause.
     *
     * @param string {@link java.lang.String}
     * @param cause the underlying exception
     */
    public IndexUnreachableException(String string, Throwable cause) {
        super(string, cause);
    }

}
