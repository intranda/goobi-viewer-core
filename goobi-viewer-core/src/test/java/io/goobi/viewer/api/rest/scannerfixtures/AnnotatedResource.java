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
package io.goobi.viewer.api.rest.scannerfixtures;

import jakarta.ws.rs.Path;
import jakarta.ws.rs.ext.Provider;

/**
 * Scanner fixture: a resource class with nested classes in every variant the scanner must handle.
 */
@Path("/fixture")
public class AnnotatedResource {

    /**
     * Scanner fixture: a public static nested provider.
     */
    @Provider
    public static class NestedProvider {
    }

    /**
     * Scanner fixture: a non static member class, which JAX-RS cannot instantiate.
     */
    @Path("/inner")
    public class InnerResource {
    }
}
