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
package io.goobi.viewer.api.rest.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicReference;

import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.internal.inject.InjectionManager;
import org.glassfish.jersey.internal.inject.Injections;
import org.junit.jupiter.api.Test;

class ApplicationTest {

    /**
     * @see Application#bindApiUrls(AbstractBinder, java.util.function.Supplier)
     * @verifies inject api urls of current rest api url
     */
    @Test
    void bindApiUrls_shouldInjectApiUrlsOfCurrentRestApiUrl() {
        AtomicReference<String> restApiUrl = new AtomicReference<>("http://example.com/viewer/api/v1/");
        InjectionManager injectionManager = Injections.createInjectionManager(new AbstractBinder() {

            @Override
            protected void configure() {
                Application.bindApiUrls(this, restApiUrl::get);
            }
        });
        injectionManager.completeRegistration();
        try {
            assertEquals("http://example.com/viewer/api/v2", injectionManager.getInstance(ApiUrls.class).getApiUrl());

            restApiUrl.set("https://example.com/viewer/api/v1/");
            assertEquals("https://example.com/viewer/api/v2", injectionManager.getInstance(ApiUrls.class).getApiUrl());
        } finally {
            injectionManager.shutdown();
        }
    }

    /**
     * @see Application#toApiUrl(String)
     * @verifies replace rest and v1 path with v2 path
     */
    @Test
    void toApiUrl_shouldReplaceRestAndV1PathWithV2Path() {
        assertEquals("https://example.com/viewer/api/v2/", Application.toApiUrl("https://example.com/viewer/rest/"));
        assertEquals("https://example.com/viewer/api/v2/", Application.toApiUrl("https://example.com/viewer/api/v1/"));
        assertEquals("https://example.com/viewer/api/v2/", Application.toApiUrl("https://example.com/viewer/api/v2/"));
    }

    /**
     * @see Application.ApiUrlsSupplier#get()
     * @verifies read rest api url on every call
     */
    @Test
    void get_shouldReadRestApiUrlOnEveryCall() {
        AtomicReference<String> restApiUrl = new AtomicReference<>("http://example.com/viewer/api/v1/");
        Application.ApiUrlsSupplier supplier = new Application.ApiUrlsSupplier(restApiUrl::get);
        assertEquals("http://example.com/viewer/api/v2", supplier.get().getApiUrl());

        restApiUrl.set("https://example.com/viewer/api/v1/");
        assertEquals("https://example.com/viewer/api/v2", supplier.get().getApiUrl());
    }
}
