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
package io.goobi.viewer.model.annotation.serialization;

import java.io.IOException;

/**
 * Thrown when annotations are saved for a record that is not in the search index. Nothing is saved in that case: the annotations could not be
 * found in the index (e.g. when a user is deleted or anonymized) until the record is indexed again.
 */
public class AnnotationRecordNotIndexedException extends IOException {

    private static final long serialVersionUID = 4412387150930547214L;

    public AnnotationRecordNotIndexedException(String message) {
        super(message);
    }
}
