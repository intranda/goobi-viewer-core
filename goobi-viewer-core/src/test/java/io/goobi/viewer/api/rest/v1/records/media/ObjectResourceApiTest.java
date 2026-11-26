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
package io.goobi.viewer.api.rest.v1.records.media;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import jakarta.ws.rs.core.Response;

class ObjectResourceApiTest extends AbstractRestApiTest {

    /** Record without index entry: the access check cannot grant anything for it. */
    private static final String UNKNOWN_PI = "NOTINDEXED123";
    private static final String OPEN_PI = "PPN743674162";

    private String objectUrl(String pi, String filename) {
        return urls.path(ApiUrls.RECORDS_FILES_3D).params(pi, filename).build();
    }

    private int getStatus(String url) {
        try (Response response = target(url).request().get()) {
            return response.getStatus();
        }
    }

    /**
     * @see ObjectResource#getObject(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse)
     * @verifies return 403 if access to the file is denied
     */
    @Test
    void getObject_shouldReturn403IfAccessToTheFileIsDenied() {
        assertEquals(403, getStatus(objectUrl(UNKNOWN_PI, "00000001.tif")));
        assertEquals(403, getStatus(objectUrl(UNKNOWN_PI, "model.obj")));
    }

    /**
     * @see ObjectResource#getObject(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse)
     * @verifies return 404 for files that are no 3D objects
     */
    @Test
    void getObject_shouldReturn404ForFilesThatAreNo3DObjects() {
        assertEquals(404, getStatus(objectUrl(OPEN_PI, "00000001.tif")));
    }

    /**
     * @see ObjectResource#getInfo(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse)
     * @verifies return 403 if access to the file is denied
     */
    @Test
    void getInfo_shouldReturn403IfAccessToTheFileIsDenied() {
        assertEquals(403, getStatus(objectUrl(UNKNOWN_PI, "model.obj") + ApiUrls.RECORDS_FILES_3D_INFO));
    }

    /**
     * @see ObjectResource#getScene()
     * @verifies return 403 if access to the file is denied
     */
    @Test
    void getScene_shouldReturn403IfAccessToTheFileIsDenied() {
        assertEquals(403, getStatus(objectUrl(UNKNOWN_PI, "model.obj") + ApiUrls.RECORDS_FILES_3D_SCENE));
    }

    /**
     * @see ObjectResource#getObjectResource(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse, String, String,
     *      String)
     * @verifies return 403 if access to the file is denied
     */
    @Test
    void getObjectResource_shouldReturn403IfAccessToTheFileIsDenied() {
        assertEquals(403, getStatus(objectUrl(UNKNOWN_PI, "model.obj") + "/model/texture.jpg"));
        assertEquals(403, getStatus(objectUrl(UNKNOWN_PI, "model.obj") + "/model/sub/texture.jpg"));
    }

    /**
     * @see ObjectResource#getObjectResource(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse, String, String,
     *      String)
     * @verifies return 404 for folders other than the resource folder of the model
     */
    @Test
    void getObjectResource_shouldReturn404ForFoldersOtherThanTheResourceFolderOfTheModel() {
        assertEquals(404, getStatus(objectUrl(OPEN_PI, "00000001.tif") + "/00000001/texture.jpg"));
    }
}
