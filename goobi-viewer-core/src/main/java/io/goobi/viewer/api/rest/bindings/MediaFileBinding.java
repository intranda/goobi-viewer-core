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
package io.goobi.viewer.api.rest.bindings;

import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import io.goobi.viewer.api.rest.media.MediaFileKind;
import jakarta.ws.rs.NameBinding;

/**
 * Binds the media file resolution filter to a resource class or method that delivers a file of the given kind.
 */
@NameBinding
@Retention(RUNTIME)
@Target({ TYPE, METHOD })
public @interface MediaFileBinding {

    /**
     * Value of {@link #param()} for routes that name no file: they deliver the files of their kind for the whole record, or for
     * {@link MediaFileKind#TEI}, {@link MediaFileKind#CMDI} and {@link MediaFileKind#MEI} the one file the record has of that kind.
     */
    String NO_FILE_NAME = "";

    /**
     * Returns the kind of file the bound resource delivers.
     *
     * @return the media file kind
     */
    MediaFileKind kind();

    /**
     * Returns the name of the path parameter that holds the file name.
     *
     * @return the path parameter name; {@link #NO_FILE_NAME} for routes that name no file
     */
    String param() default "filename";
}
