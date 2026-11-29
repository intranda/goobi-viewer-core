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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.solr.SolrConstants.DocType;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.core.Response;

class RecordsFilesImageResourceTest extends AbstractRestApiTest {

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
    }

    @AfterEach
    @Override
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * @see RecordsFilesImageResource#redirectToCanonicalImageInfo()
     * @verifies redirect to info json with status 303
     */
    @Test
    void redirectToCanonicalImageInfo_shouldRedirectToInfoJsonWithStatus303() {
        String url = urls.path(ApiUrls.RECORDS_FILES_IMAGE).params(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_TIF).build();
        try (Response response = target(url).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get()) {
            assertEquals(Response.Status.SEE_OTHER.getStatusCode(), response.getStatus());
            assertEquals("https://viewer.goobi.io/api/v1/records/" + MediaTestRecords.OPEN_PI + "/files/images/" + MediaTestRecords.NAME_TIF
                    + "/info.json",
                    response.getLocation().toString());
        }
    }

    /**
     * @verifies reject illegal chars
     * @see RecordsFilesImageResource#requireValidPi
     */
    @Test
    void requireValidPi_shouldRejectIllegalChars() {
        // Characters that cause ImageResource to throw ContentLibException (HTTP 500)
        // when building file:// URIs from the PI as folder name
        assertThrows(BadRequestException.class, () -> RecordsFilesImageResource.requireValidPi(" "));
        assertThrows(BadRequestException.class, () -> RecordsFilesImageResource.requireValidPi("|"));
        assertThrows(BadRequestException.class, () -> RecordsFilesImageResource.requireValidPi("<xml>"));
        assertThrows(BadRequestException.class, () -> RecordsFilesImageResource.requireValidPi("%00"));
    }

    /**
     * @verifies require born digital privilege for download resources
     * @see RecordsFilesImageResource#getRequiredPrivileges
     */
    @Test
    void getRequiredPrivileges_shouldRequireBornDigitalPrivilegeForDownloadResources() {
        RequiredPrivileges required = RecordsFilesImageResource.getRequiredPrivileges(IPrivilegeHolder.PRIV_VIEW_IMAGES);
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES }, required.getPrivileges(DocType.DOWNLOAD_RESOURCE));
    }

    /**
     * @verifies require given privileges for pages
     * @see RecordsFilesImageResource#getRequiredPrivileges
     */
    @Test
    void getRequiredPrivileges_shouldRequireGivenPrivilegesForPages() {
        String[] viewAndZoom = { IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES };
        assertArrayEquals(viewAndZoom, RecordsFilesImageResource.getRequiredPrivileges(viewAndZoom).getPrivileges(DocType.PAGE));
    }

    /**
     * @see RecordsFilesImageResource#RecordsFilesImageResource
     * @verifies not extend the content server image resource
     */
    @Test
    void recordsFilesImageResource_shouldNotExtendTheContentServerImageResource() {
        assertEquals(Object.class, RecordsFilesImageResource.class.getSuperclass());
    }

    /**
     * @see ImageDeliverySupport#recordImageURI(Version, String, String)
     * @verifies encode file name like the viewer
     */
    @Test
    void recordImageURI_shouldEncodeFileNameLikeTheViewer() throws IllegalRequestException {
        assertEquals("https://viewer.goobi.io/api/v1/records/PPN123/files/images/IMG%2B2020+03%2Ca.jpg",
                ImageDeliverySupport.recordImageURI(Version.v1, "PPN123", "IMG+2020 03,a.jpg").toString());
    }
}
