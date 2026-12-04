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
package io.goobi.viewer.api.rest.v2.cms;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import java.nio.file.Path;
import java.util.List;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import io.goobi.viewer.api.rest.v2.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v2.ApiUrls;

/**
 * @author florian
 *
 */
class CMSMediaImageResourceTest extends AbstractRestApiTest {

    /**
     * @throws java.lang.Exception
     */
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @throws java.lang.Exception
     */
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * @verifies return 404 for uppercase file extension
     */
    @Test
    void getMediaFile_shouldReturn404ForUppercaseFileExtension() {
        String filename = "image4.JPG";
        String url = urls.path(ApiUrls.CMS_MEDIA, ApiUrls.CMS_MEDIA_FILES_FILE).params(filename).build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            String entity = response.readEntity(String.class);
            //since no file image4.JPG exists, 404 is returned. But that is ok as long as the method was called (otherwise 405 would be thrown)
            assertEquals(404, response.getStatus(), "Should return status 404; answer; " + entity);
        }
    }

    /**
     * @see CMSMediaImageResource3#CMSMediaImageResource3
     * @verifies not extend the content server image resource
     */
    @Test
    void cMSMediaImageResource3_shouldNotExtendTheContentServerImageResource() {
        assertEquals(Object.class, CMSMediaImageResource3.class.getSuperclass());
    }

    /**
     * @see CMSMediaImageResource3#redirectToCanonicalImageInfo()
     * @verifies redirect to info json with status 303
     */
    @Test
    void redirectToCanonicalImageInfo_shouldRedirectToInfoJsonWithStatus303() throws ContentLibException {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURL()).thenReturn(new StringBuffer("https://viewer.goobi.io/api/v2/cms/media/files/lorelai.gif/"));
        CMSMediaImageResource3 resource = new CMSMediaImageResource3(resolvedContext(), request,
                Mockito.mock(HttpServletResponse.class), urls, "lorelai.gif", null);
        Response redirect = resource.redirectToCanonicalImageInfo();
        assertEquals(303, redirect.getStatus());
        assertEquals("https://viewer.goobi.io/api/v2/cms/media/files/lorelai.gif/info.json", redirect.getLocation().toString());
    }

    /**
     * Returns a request context carrying the resolution of a CMS media image, as the media file resolution filter stores it.
     */
    private static ContainerRequestContext resolvedContext() {
        ContainerRequestContext ret = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(ret.getProperty(MediaFiles.PROPERTY)).thenReturn(new ResolvedMediaFile(null, MediaFileKind.CMS_MEDIA, List.of("lorelai.gif"),
                List.of(Path.of("/data/cms/lorelai.gif")), null, AccessPermission.granted(), RequiredPrivileges.of(), true));
        return ret;
    }
}
