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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.ws.rs.core.Response;

/**
 * Checks the access decisions of the v1 3D object routes.
 *
 * <p>Access to the open access 3D media test record is restricted by a licence type for the open access condition that grants no image
 * privilege; requests are made from localhost, so full access for localhost is switched off.
 */
class ObjectResourceApiTest extends AbstractRestApiTest {

    private static final String RESTRICTED_PI = MediaTestRecords.OBJECT_PI;
    private static final String MODEL = MediaTestRecords.NAME_OBJECT;
    private static final String OPEN_PI = "PPN743674162";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
        LicenseType openAccess = new LicenseType(SolrConstants.OPEN_ACCESS_VALUE);
        openAccess.getPrivileges().add(IPrivilegeHolder.PRIV_LIST);
        DataManager.getInstance().getDao().addLicenseType(openAccess);
    }

    @AfterEach
    @Override
    public void tearDown() throws Exception {
        DataManager.getInstance().getDao().deleteLicenseType(DataManager.getInstance().getDao().getLicenseType(SolrConstants.OPEN_ACCESS_VALUE));
        super.tearDown();
    }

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
        assertEquals(403, getStatus(objectUrl(RESTRICTED_PI, MODEL)));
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
        assertEquals(403, getStatus(objectUrl(RESTRICTED_PI, MODEL) + ApiUrls.RECORDS_FILES_3D_INFO));
    }

    /**
     * @see ObjectResource#getScene()
     * @verifies return 403 if access to the file is denied
     */
    @Test
    void getScene_shouldReturn403IfAccessToTheFileIsDenied() {
        assertEquals(403, getStatus(objectUrl(RESTRICTED_PI, MODEL) + ApiUrls.RECORDS_FILES_3D_SCENE));
    }

    /**
     * @see ObjectResource#getObjectResource(jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse, String, String,
     *      String)
     * @verifies return 403 if access to the file is denied
     */
    @Test
    void getObjectResource_shouldReturn403IfAccessToTheFileIsDenied() {
        assertEquals(403, getStatus(objectUrl(RESTRICTED_PI, MODEL) + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/"
                + MediaTestRecords.NAME_OBJECT_TEXTURE));
        assertEquals(403, getStatus(objectUrl(RESTRICTED_PI, MODEL) + "/" + MediaTestRecords.NAME_OBJECT_FOLDER + "/"
                + MediaTestRecords.NAME_OBJECT_MATERIAL));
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
