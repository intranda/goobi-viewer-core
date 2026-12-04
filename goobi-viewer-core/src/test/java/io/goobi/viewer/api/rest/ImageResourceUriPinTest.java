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
package io.goobi.viewer.api.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.cache.NoCacheConfiguration;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.api.rest.v1.authentication.UserAvatarResource;
import io.goobi.viewer.api.rest.v1.cms.CMSMediaImageResource;
import io.goobi.viewer.api.rest.v1.media.ExternalImageResource;
import io.goobi.viewer.api.rest.v1.media.TempMediaImageResource;
import io.goobi.viewer.api.rest.v1.records.media.RecordsFilesImageResource;
import io.goobi.viewer.api.rest.v2.cms.CMSMediaImageResource3;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;

/**
 * Pins the resource URI, the image URI and the info.json redirect location of all image resources, independent of any base class.
 * The v2 classes share their simple names with the v1 classes and are therefore referenced by their qualified names.
 *
 * <p>The record, external, CMS, temp and avatar image resources deliver the file or url that the media file resolution resolved for the
 * request, so they have no image URI of their own; the resource URI of the record image resources is built from the indexed file name.
 */
class ImageResourceUriPinTest extends AbstractTest {

    private static final String SIMPLE_FILE = "00000001.tif";
    private static final String SPECIAL_FILE = "IMG+2020 03.jpg";
    private static final String HTTP_URL = "https://example.org/images/image.jpg";
    private static final String FILE_URL = "file:///data/images/IMG 2020 03.jpg";

    @TempDir
    Path viewerHome;

    private final ContentServerCacheManager cacheManager = new ContentServerCacheManager(new NoCacheConfiguration());
    private final ContainerRequestContext context = Mockito.mock(ContainerRequestContext.class);
    private final ContainerRequestContext cmsContext = unscopedContext(MediaFileKind.CMS_MEDIA);
    private final ContainerRequestContext avatarContext = unscopedContext(MediaFileKind.AVATAR);
    private final HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
    private final ApiUrls urls = new ApiUrls("");
    private final io.goobi.viewer.api.rest.v2.ApiUrls urlsV2 = new io.goobi.viewer.api.rest.v2.ApiUrls("");

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        // CMS, temp and avatar files are resolved below the viewer home, which must not depend on the machine running the test
        Configuration config = Mockito.spy(new Configuration(TEST_CONFIG_PATH));
        Mockito.doReturn(viewerHome.toString()).when(config).getViewerHome();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * Pins the resource URI and the info.json redirect location of the v1 records image resource for a simple filename.
     */
    @Test
    void recordsFilesImageResourceV1_shouldPinUrisForSimpleFilename() throws ContentLibException {
        RecordsFilesImageResource resource = new RecordsFilesImageResource(resolvedContext(SIMPLE_FILE),
                request("/api/v1", "/records/PPN123/files/images/" + SIMPLE_FILE), response, "PPN123", SIMPLE_FILE, cacheManager);
        assertRecordPins(ImageDeliverySupport.recordImageURI(Version.v1, "PPN123", SIMPLE_FILE), resource.redirectToCanonicalImageInfo(),
                "https://viewer.goobi.io/api/v1/records/PPN123/files/images/00000001.tif");
    }

    /**
     * Pins the resource URI and the info.json redirect location of the v1 records image resource for an indexed filename with a plus sign and
     * a space, which are encoded like in the image urls of the viewer.
     */
    @Test
    void recordsFilesImageResourceV1_shouldPinUrisForSpecialFilename() throws ContentLibException {
        RecordsFilesImageResource resource = new RecordsFilesImageResource(resolvedContext(SPECIAL_FILE),
                request("/api/v1", "/records/PPN123/files/images/IMG%2B2020+03.jpg"), response, "PPN123", SPECIAL_FILE, cacheManager);
        assertRecordPins(ImageDeliverySupport.recordImageURI(Version.v1, "PPN123", SPECIAL_FILE), resource.redirectToCanonicalImageInfo(),
                "https://viewer.goobi.io/api/v1/records/PPN123/files/images/IMG%2B2020+03.jpg");
    }

    /**
     * Pins the resource URI and the info.json redirect location of the v2 records image resource for a simple filename.
     */
    @Test
    void recordsFilesImageResourceV2_shouldPinUrisForSimpleFilename() throws ContentLibException {
        var resource = new io.goobi.viewer.api.rest.v2.records.media.RecordsFilesImageResource(resolvedContext(SIMPLE_FILE),
                request("/api/v2", "/records/PPN123/files/images/" + SIMPLE_FILE), response, "PPN123", SIMPLE_FILE, cacheManager);
        assertRecordPins(ImageDeliverySupport.recordImageURI(Version.v2, "PPN123", SIMPLE_FILE), resource.redirectToCanonicalImageInfo(),
                "https://viewer.goobi.io/api/v2/records/PPN123/files/images/00000001.tif");
    }

    /**
     * Pins the resource URI and the info.json redirect location of the v2 records image resource for an indexed filename with a plus sign and
     * a space, which are encoded like in the image urls of the viewer.
     */
    @Test
    void recordsFilesImageResourceV2_shouldPinUrisForSpecialFilename() throws ContentLibException {
        var resource = new io.goobi.viewer.api.rest.v2.records.media.RecordsFilesImageResource(resolvedContext(SPECIAL_FILE),
                request("/api/v2", "/records/PPN123/files/images/IMG%2B2020+03.jpg"), response, "PPN123", SPECIAL_FILE, cacheManager);
        assertRecordPins(ImageDeliverySupport.recordImageURI(Version.v2, "PPN123", SPECIAL_FILE), resource.redirectToCanonicalImageInfo(),
                "https://viewer.goobi.io/api/v2/records/PPN123/files/images/IMG%2B2020+03.jpg");
    }

    /**
     * Pins the URIs of the v1 external image resource for an http URL: the resource URI is the request url up to the escaped image url.
     */
    @Test
    void externalImageResourceV1_shouldPinUrisForHttpUrl() throws ContentLibException {
        ExternalImageResource resource = new ExternalImageResource(externalContext(HTTP_URL),
                request("/api/v1", "/images/external/" + escape(HTTP_URL) + "/info.json"), response, urls, escape(HTTP_URL), cacheManager);
        assertRecordPins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "https://viewer.example.org/viewer/api/v1/images/external/https:U002FU002Fexample.orgU002FimagesU002Fimage.jpg");
    }

    /**
     * Pins the URIs of the v1 external image resource for a file URL containing spaces, which stay encoded as in the request url.
     */
    @Test
    void externalImageResourceV1_shouldPinUrisForFileUrlWithSpaces() throws ContentLibException {
        ExternalImageResource resource = new ExternalImageResource(externalContext(FILE_URL),
                request("/api/v1", "/images/external/" + escape(FILE_URL)), response, urls, escape(FILE_URL), cacheManager);
        assertRecordPins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "https://viewer.example.org/viewer/api/v1/images/external/file:U002FU002FU002FdataU002FimagesU002FIMG%202020%2003.jpg");
    }

    /**
     * Pins the URIs of the v2 external image resource for an http URL: the resource URI is the request url up to the escaped image url.
     */
    @Test
    void externalImageResourceV2_shouldPinUrisForHttpUrl() throws ContentLibException {
        var resource = new io.goobi.viewer.api.rest.v2.media.ExternalImageResource(externalContext(HTTP_URL),
                request("/api/v2", "/images/external/" + escape(HTTP_URL) + "/full/max/0/default.jpg"), response, urlsV2, escape(HTTP_URL),
                cacheManager);
        assertRecordPins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "https://viewer.example.org/viewer/api/v2/images/external/https:U002FU002Fexample.orgU002FimagesU002Fimage.jpg");
    }

    /**
     * Pins the URIs of the v2 external image resource for a file URL containing spaces, which stay encoded as in the request url.
     */
    @Test
    void externalImageResourceV2_shouldPinUrisForFileUrlWithSpaces() throws ContentLibException {
        var resource = new io.goobi.viewer.api.rest.v2.media.ExternalImageResource(externalContext(FILE_URL),
                request("/api/v2", "/images/external/" + escape(FILE_URL)), response, urlsV2, escape(FILE_URL), cacheManager);
        assertRecordPins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "https://viewer.example.org/viewer/api/v2/images/external/file:U002FU002FU002FdataU002FimagesU002FIMG%202020%2003.jpg");
    }

    /**
     * Pins the URIs of the v1 CMS media image resource for a simple filename.
     */
    @Test
    void cmsMediaImageResourceV1_shouldPinUrisForSimpleFilename() throws ContentLibException {
        var resource = new CMSMediaImageResource(cmsContext, request("/api/v1", "/cms/media/files/" + SIMPLE_FILE), response, urls,
                SIMPLE_FILE, cacheManager);
        assertResourcePins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "https://viewer.example.org/viewer/api/v1/cms/media/files/00000001.tif",
                "https://viewer.example.org/viewer/api/v1/cms/media/files/00000001.tif/info.json");
    }

    /**
     * Pins the URIs of the v1 CMS media image resource for a filename with a plus sign and a space.
     */
    @Test
    void cmsMediaImageResourceV1_shouldPinUrisForSpecialFilename() throws ContentLibException {
        var resource = new CMSMediaImageResource(cmsContext, request("/api/v1", "/cms/media/files/IMG+2020%2003.jpg"), response, urls,
                SPECIAL_FILE, cacheManager);
        assertResourcePins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "https://viewer.example.org/viewer/api/v1/cms/media/files/IMG+2020%2003.jpg",
                "https://viewer.example.org/viewer/api/v1/cms/media/files/IMG+2020%2003.jpg/info.json");
    }

    /**
     * Pins the URIs of the v2 CMS media image resource for a simple filename.
     */
    @Test
    void cmsMediaImageResourceV2_shouldPinUrisForSimpleFilename() throws ContentLibException {
        var resource = new CMSMediaImageResource3(cmsContext, request("/api/v2", "/cms/media/files/" + SIMPLE_FILE), response, urlsV2,
                SIMPLE_FILE, cacheManager);
        assertResourcePins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "https://viewer.example.org/viewer/api/v2/cms/media/files/00000001.tif",
                "https://viewer.example.org/viewer/api/v2/cms/media/files/00000001.tif/info.json");
    }

    /**
     * Pins the URIs of the v2 CMS media image resource for a filename with a plus sign and a space.
     */
    @Test
    void cmsMediaImageResourceV2_shouldPinUrisForSpecialFilename() throws ContentLibException {
        var resource = new CMSMediaImageResource3(cmsContext, request("/api/v2", "/cms/media/files/IMG+2020%2003.jpg"), response, urlsV2,
                SPECIAL_FILE, cacheManager);
        assertResourcePins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "https://viewer.example.org/viewer/api/v2/cms/media/files/IMG+2020%2003.jpg",
                "https://viewer.example.org/viewer/api/v2/cms/media/files/IMG+2020%2003.jpg/info.json");
    }

    /**
     * Pins the URIs of the temp media image resource for a simple filename.
     */
    @Test
    void tempMediaImageResource_shouldPinUrisForSimpleFilename() throws ContentLibException {
        TempMediaImageResource resource = new TempMediaImageResource(tempContext(SIMPLE_FILE),
                request("/api/v1", "/temp/files/folder1/" + SIMPLE_FILE), response,
                "folder1", SIMPLE_FILE, cacheManager);
        assertResourcePins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "http://localhost:8080/viewer/api/v1/temp/files/folder1/00000001.tif",
                "http://localhost:8080/viewer/api/v1/temp/files/folder1/00000001.tif/info.json");
    }

    /**
     * Pins the URIs of the temp media image resource for a filename with a plus sign and a space. The resource URI is built from the resolved
     * file name, encoded as a path segment: the space becomes %20 and the plus sign %2B, which the media file resolution decodes back to the
     * name.
     *
     * @see TempMediaImageResource#getResourceURI()
     * @verifies build uri from resolved folder and file name
     */
    @Test
    void getResourceURI_shouldBuildUriFromResolvedFolderAndFileName() throws ContentLibException {
        TempMediaImageResource resource = new TempMediaImageResource(tempContext(SPECIAL_FILE),
                request("/api/v1", "/temp/files/folder1/IMG+2020%2003.jpg"),
                response, "folder1", SPECIAL_FILE, cacheManager);
        assertResourcePins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "http://localhost:8080/viewer/api/v1/temp/files/folder1/IMG%2B2020%2003.jpg",
                "http://localhost:8080/viewer/api/v1/temp/files/folder1/IMG%2B2020%2003.jpg/info.json");
    }

    /**
     * Pins the URIs of the user avatar resource. The resource URI ends with a slash.
     */
    @Test
    void userAvatarResource_shouldPinUris() throws ContentLibException, ViewerConfigurationException {
        UserAvatarResource resource = new UserAvatarResource(avatarContext, request("/api/v1", "/users/7/avatar"), response, 7L, cacheManager);
        assertResourcePins(resource.getResourceURI(), resource.redirectToCanonicalImageInfo(),
                "http://localhost:8080/viewer/api/v1/users/7/avatar/",
                "http://localhost:8080/viewer/api/v1/users/7/avatar/info.json");
    }

    private static void assertResourcePins(URI actualResourceUri, Response redirect, String resourceUri, String location) {
        assertEquals(resourceUri, actualResourceUri.toString());
        assertEquals(location, redirect.getLocation().toString());
    }

    private static void assertRecordPins(URI actualResourceUri, Response redirect, String resourceUri) {
        assertEquals(resourceUri, actualResourceUri.toString());
        assertEquals(resourceUri + "/info.json", redirect.getLocation().toString());
    }

    /**
     * Returns a request context carrying the resolution of the given record image, as the media file resolution filter stores it.
     */
    private static ContainerRequestContext resolvedContext(String indexedName) {
        ContainerRequestContext ret = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(ret.getProperty(MediaFiles.PROPERTY)).thenReturn(new ResolvedMediaFile("PPN123", MediaFileKind.PAGE_IMAGE, List.of(indexedName),
                List.of(Path.of("/data/media/PPN123", indexedName)), null, AccessPermission.granted(), RequiredPrivileges.of(), true));
        return ret;
    }

    /**
     * Returns a request context carrying a granted resolution of a file that belongs to no record, as the media file resolution filter stores
     * it.
     */
    private static ContainerRequestContext unscopedContext(MediaFileKind kind) {
        ContainerRequestContext ret = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(ret.getProperty(MediaFiles.PROPERTY)).thenReturn(new ResolvedMediaFile(null, kind, List.of(SIMPLE_FILE),
                List.of(Path.of("/data", SIMPLE_FILE)), null, AccessPermission.granted(), RequiredPrivileges.of(), true));
        return ret;
    }

    /**
     * Returns a request context carrying the resolution of a temp media file in the folder <code>folder1</code>.
     */
    private static ContainerRequestContext tempContext(String fileName) {
        ContainerRequestContext ret = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(ret.getProperty(MediaFiles.PROPERTY)).thenReturn(new ResolvedMediaFile(null, MediaFileKind.TEMP_MEDIA,
                List.of("folder1/" + fileName), List.of(Path.of("/data/folder1", fileName)), null, AccessPermission.granted(),
                RequiredPrivileges.of(), true));
        return ret;
    }

    /**
     * Returns a request context carrying the resolution of the given external image url.
     */
    private static ContainerRequestContext externalContext(String url) {
        URI uri = URI.create(url.replace(" ", "%20"));
        ContainerRequestContext ret = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(ret.getProperty(MediaFiles.PROPERTY)).thenReturn(new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE,
                List.of(uri.toString()), List.of(), uri, AccessPermission.granted(), RequiredPrivileges.of(), true));
        return ret;
    }

    /**
     * Escapes an image url like the viewer does in external image urls, with its spaces percent-encoded.
     */
    private static String escape(String url) {
        return StringTools.escapeCriticalUrlChracters(url, false).replace(" ", "%20");
    }

    private static HttpServletRequest request(String servletPath, String path) {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRequestURL()).thenReturn(new StringBuffer("https://viewer.example.org/viewer" + servletPath + path));
        Mockito.when(request.getRequestURI()).thenReturn("/viewer" + servletPath + path);
        Mockito.when(request.getScheme()).thenReturn("https");
        Mockito.when(request.getServerName()).thenReturn("viewer.example.org");
        Mockito.when(request.getServerPort()).thenReturn(443);
        Mockito.when(request.getContextPath()).thenReturn("/viewer");
        Mockito.when(request.getServletPath()).thenReturn(servletPath);
        return request;
    }
}
