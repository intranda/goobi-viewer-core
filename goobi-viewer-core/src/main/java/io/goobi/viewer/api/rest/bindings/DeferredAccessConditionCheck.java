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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import io.goobi.viewer.api.rest.filters.AccessConditionRequestFilter;

/**
 * Marks a resource class or method whose access denials {@link AccessConditionRequestFilter} hands on to the resource instead of rejecting the
 * request itself.
 *
 * <p>The filter then stores the denial in the request attribute {@code ImageDeliverySupport.REQUEST_ATTRIBUTE_ERROR}, so that the resource can
 * report a missing file (404) before a denied one (403). Only resources that evaluate this attribute on every request may carry this annotation;
 * resources that deliver through {@code ImageDeliverySupport} do so, because it throws the stored denial before any content is delivered. Without
 * it the filter answers a denied request with 403.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.TYPE, ElementType.METHOD })
public @interface DeferredAccessConditionCheck {

}
