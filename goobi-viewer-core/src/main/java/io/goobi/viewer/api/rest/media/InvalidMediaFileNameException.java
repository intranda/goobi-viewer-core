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
package io.goobi.viewer.api.rest.media;

/**
 * Signals that a client-supplied media file name violates the canonicalization rules.
 */
public class InvalidMediaFileNameException extends RuntimeException {

    private static final long serialVersionUID = 4116372051853233281L;

    /**
     * Creates a new exception.
     *
     * @param message reason for the rejection; must not contain the rejected name
     */
    public InvalidMediaFileNameException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with a cause.
     *
     * @param message reason for the rejection; must not contain the rejected name
     * @param cause underlying exception
     */
    public InvalidMediaFileNameException(String message, Throwable cause) {
        super(message, cause);
    }
}
