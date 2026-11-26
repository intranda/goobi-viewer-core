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
package io.goobi.viewer.api.rest.v2.annotations;

import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Collections;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.security.user.User;

class AnnotationResourceTest extends AbstractRestApiTest {

    /**
     * @return JSON of an annotation with a plain text body on page 1 of a record
     */
    private static String annotationJson() {
        String canvas = DataManager.getInstance().getConfiguration().getRestApiUrl().replace("/api/v1/", "/api/v2/")
                + "records/PPN123/pages/1/canvas/";
        return "{\"type\":\"Annotation\",\"motivation\":\"commenting\",\"body\":{\"type\":\"TextualBody\",\"format\":\"text/plain\","
                + "\"value\":\"anonymous\"},\"target\":{\"id\":\"" + canvas + "\",\"type\":\"Canvas\"}}";
    }

    /**
     * @see AnnotationResource#addAnnotation(de.intranda.api.annotation.IncomingAnnotation)
     * @verifies return 401 for anonymous request
     */
    @Test
    void addAnnotation_shouldReturn401ForAnonymousRequest() {
        try (Response response = target(urls.path(ANNOTATIONS).build()).request().post(Entity.json(annotationJson()))) {
            assertEquals(401, response.getStatus(), response.readEntity(String.class));
        }
    }

    /**
     * @see AnnotationResource#addAnnotation(de.intranda.api.annotation.IncomingAnnotation)
     * @verifies not store annotation for anonymous request
     */
    @Test
    void addAnnotation_shouldNotStoreAnnotationForAnonymousRequest() throws Exception {
        long before = DataManager.getInstance().getDao().getAnnotationCount(Collections.emptyMap());
        try (Response response = target(urls.path(ANNOTATIONS).build()).request().post(Entity.json(annotationJson()))) {
            response.readEntity(String.class);
        }
        assertEquals(before, DataManager.getInstance().getDao().getAnnotationCount(Collections.emptyMap()));
    }

    /**
     * @see AnnotationResource#deleteAnnotation(Long)
     * @verifies delete annotation without creator for superuser
     */
    @Test
    void deleteAnnotation_shouldDeleteAnnotationWithoutCreatorForSuperuser() throws Exception {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setTargetPI("PPN123");
        anno.setTargetPageOrder(1);
        anno.setMotivation("commenting");
        anno.setBody("{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"no creator\"}");
        anno.setTarget("{\"id\":\"https://example.org/viewer/api/v2/records/PPN123/pages/1/canvas/\",\"type\":\"Canvas\"}");
        anno = DataManager.getInstance().getDao().addAnnotation(anno);

        User superuser = new User();
        superuser.setId(1001L);
        superuser.setSuperuser(true);
        AnnotationResource resource = Mockito.spy(new AnnotationResource());
        Mockito.doReturn(superuser).when(resource).getUser();

        resource.deleteAnnotation(anno.getId());
        assertNull(DataManager.getInstance().getDao().getAnnotation(anno.getId()));
    }
}
