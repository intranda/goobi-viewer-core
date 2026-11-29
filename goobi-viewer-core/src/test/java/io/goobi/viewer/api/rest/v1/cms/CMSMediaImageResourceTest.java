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
package io.goobi.viewer.api.rest.v1.cms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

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
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.imaging.IIIFUrlHandler;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.model.cms.media.CMSMediaItem;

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
     * @verifies route request when filename has uppercase suffix
     */
    @Test
    void getMediaFile_shouldRouteRequestWhenFilenameHasUppercaseSuffix() {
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
     * @verifies return original url for gif file
     */
    @Test
    void getResourceURI_shouldReturnOriginalUrlForGifFile() {
        String filename = "lorelai.gif";
        String url = "https://viewer.goobi.io/api/v1/cms/media/files/" + filename;
        ContainerRequestContext context = Mockito.mock(ContainerRequestContext.class);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURL()).thenReturn(new StringBuffer(url));
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        CMSMediaImageResource resource = new CMSMediaImageResource(context, request, response, urls, filename, null);
        String resourceURI = resource.getResourceURI().toString();
        assertEquals(url, resourceURI);
    }

    /**
     * @verifies contain url-encoded filename with special characters
     */
    @Test
    void getResourceURI_shouldContainUrlEncodedFilenameWithSpecialCharacters() throws UnsupportedEncodingException {
        String filename = "ä (b) c";
        String filenameEnc = URLEncoder.encode(filename, "utf-8");
        CMSMediaItem media = new CMSMediaItem();
        media.setFileName(filename);
        String apiUrl = urls.getApiUrl();
        ThumbnailHandler thumbs = new ThumbnailHandler(new IIIFUrlHandler(urls), null);
        String imageUrl = thumbs.getThumbnailUrl(media, 100, 200);
        //System.out.println(imageUrl);
        assertTrue(imageUrl.startsWith(apiUrl));
        assertTrue(imageUrl.contains(filenameEnc), imageUrl + " should contain " + filenameEnc);

        ContainerRequestContext context = Mockito.mock(ContainerRequestContext.class);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURL()).thenReturn(new StringBuffer(imageUrl));
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        CMSMediaImageResource resource = new CMSMediaImageResource(context, request, response, urls, filename, null);
        String resourceURI = resource.getResourceURI().toString();
        assertTrue(resourceURI.startsWith(apiUrl));
        assertTrue(resourceURI.contains(filenameEnc), resourceURI + " should contain " + filenameEnc);
    }

    /**
     * @see CMSMediaImageResource#CMSMediaImageResource
     * @verifies not extend the content server image resource
     */
    @Test
    void cMSMediaImageResource_shouldNotExtendTheContentServerImageResource() {
        assertEquals(Object.class, CMSMediaImageResource.class.getSuperclass());
    }

    /**
     * @see CMSMediaImageResource#redirectToCanonicalImageInfo()
     * @verifies redirect to info json with status 303
     */
    @Test
    void redirectToCanonicalImageInfo_shouldRedirectToInfoJsonWithStatus303() throws ContentLibException {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURL()).thenReturn(new StringBuffer("https://viewer.goobi.io/api/v1/cms/media/files/lorelai.gif"));
        CMSMediaImageResource resource = new CMSMediaImageResource(resolvedContext(), request,
                Mockito.mock(HttpServletResponse.class), urls, "lorelai.gif", null);
        Response redirect = resource.redirectToCanonicalImageInfo();
        assertEquals(303, redirect.getStatus());
        assertEquals("https://viewer.goobi.io/api/v1/cms/media/files/lorelai.gif/info.json", redirect.getLocation().toString());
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
