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
package io.goobi.viewer.controller.imaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.util.PublicHostPolicy;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.api.rest.media.MediaFileName;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers.ExternalImageSource;
import jakarta.servlet.http.HttpServletRequest;

class MediaDeliveryHandlersTest extends AbstractTest {

    private static final String SERVLET_PATH = "https://viewer.example.org/viewer";

    private Configuration config;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        config = Mockito.mock(Configuration.class);
        Mockito.when(config.getViewerHome()).thenReturn("/opt/digiverso/viewer/");
        Mockito.when(config.getCmsMediaFolder()).thenReturn("cms_media");
        Mockito.when(config.getTempMediaFolder()).thenReturn("temp_media");
        Mockito.when(config.getTheme()).thenReturn("mytheme");
    }

    /**
     * @see MediaDeliveryHandlers#isPublicUrl(String, Configuration)
     * @verifies return false for uri of unknown scheme
     */
    @Test
    void isPublicUrl_shouldReturnFalseForUriOfUnknownScheme() {
        assertFalse(MediaDeliveryHandlers.isPublicUrl("x:seite 01.jpg", config));
        assertFalse(MediaDeliveryHandlers.isPublicUrl("x:U005Cseite 01.jpg", config));
    }

    private static HttpServletRequest request() {
        HttpServletRequest request = TestUtils.mockHttpServletRequest();
        Mockito.when(request.getScheme()).thenReturn("https");
        Mockito.when(request.getServerName()).thenReturn("viewer.example.org");
        Mockito.when(request.getServerPort()).thenReturn(443);
        Mockito.when(request.getContextPath()).thenReturn("/viewer");
        return request;
    }

    /**
     * @see MediaDeliveryHandlers#forRequest(jakarta.servlet.http.HttpServletRequest)
     * @verifies not create session
     */
    @Test
    void forRequest_shouldNotCreateSession() {
        HttpServletRequest request = request();
        MediaDeliveryHandlers handlers = MediaDeliveryHandlers.forRequest(request);
        assertNotNull(handlers.getThumbs());
        assertNotNull(handlers.getMedia());
        assertNotNull(handlers.getPresentation());
        assertNull(request.getSession(false));
    }

    /**
     * @see MediaDeliveryHandlers#forRequest(jakarta.servlet.http.HttpServletRequest)
     * @verifies cache instance in request
     */
    @Test
    void forRequest_shouldCacheInstanceInRequest() {
        HttpServletRequest request = request();
        assertSame(MediaDeliveryHandlers.forRequest(request), MediaDeliveryHandlers.forRequest(request));
    }

    /**
     * @see MediaDeliveryHandlers#forRequest(jakarta.servlet.http.HttpServletRequest)
     * @verifies use servlet path of request
     */
    @Test
    void forRequest_shouldUseServletPathOfRequest() {
        MediaDeliveryHandlers handlers = MediaDeliveryHandlers.forRequest(request());
        assertEquals(SERVLET_PATH, handlers.getServletPath());
        assertTrue(handlers.getStaticImagesURI().startsWith(SERVLET_PATH + "/resources/"));
    }

    /**
     * @see MediaDeliveryHandlers#isExternalUrl(String, String)
     * @verifies return true for absolute http url of other host
     */
    @Test
    void isExternalUrl_shouldReturnTrueForAbsoluteHttpUrlOfOtherHost() {
        assertTrue(MediaDeliveryHandlers.isExternalUrl("https://other.example.org/image.jpg", SERVLET_PATH));
    }

    /**
     * @see MediaDeliveryHandlers#isExternalUrl(String, String)
     * @verifies return false for url within servlet path
     */
    @Test
    void isExternalUrl_shouldReturnFalseForUrlWithinServletPath() {
        assertFalse(MediaDeliveryHandlers.isExternalUrl(SERVLET_PATH + "/resources/images/foo.png", SERVLET_PATH));
    }

    /**
     * @see MediaDeliveryHandlers#isExternalUrl(String, String)
     * @verifies return false for file url
     */
    @Test
    void isExternalUrl_shouldReturnFalseForFileUrl() {
        assertFalse(MediaDeliveryHandlers.isExternalUrl("file:///opt/digiverso/viewer/cms_media/foo.jpg", SERVLET_PATH));
    }

    /**
     * @see MediaDeliveryHandlers#isExternalUrl(String, String)
     * @verifies return false for relative url
     */
    @Test
    void isExternalUrl_shouldReturnFalseForRelativeUrl() {
        assertFalse(MediaDeliveryHandlers.isExternalUrl("00000001.tif", SERVLET_PATH));
        assertFalse(MediaDeliveryHandlers.isExternalUrl(null, SERVLET_PATH));
    }

    /**
     * @see MediaDeliveryHandlers#isUnrestrictedUrl(String, String, Configuration)
     * @verifies return true for external url
     */
    @Test
    void isUnrestrictedUrl_shouldReturnTrueForExternalUrl() {
        assertTrue(MediaDeliveryHandlers.isUnrestrictedUrl("https://other.example.org/image.jpg", SERVLET_PATH, config));
        assertTrue(MediaDeliveryHandlers.isUnrestrictedUrl("file:///opt/digiverso/viewer/cms_media/foo.jpg", SERVLET_PATH, config));
    }

    /**
     * @see MediaDeliveryHandlers#isUnrestrictedUrl(String, String, Configuration)
     * @verifies return true for static image url
     */
    @Test
    void isUnrestrictedUrl_shouldReturnTrueForStaticImageUrl() {
        assertTrue(MediaDeliveryHandlers.isUnrestrictedUrl(SERVLET_PATH + "/resources/themes/mytheme/images/logo.png", SERVLET_PATH, config));
    }

    /**
     * @see MediaDeliveryHandlers#isUnrestrictedUrl(String, String, Configuration)
     * @verifies return false for record image file name
     */
    @Test
    void isUnrestrictedUrl_shouldReturnFalseForRecordImageFileName() {
        assertFalse(MediaDeliveryHandlers.isUnrestrictedUrl("00000001.tif", SERVLET_PATH, config));
        assertFalse(MediaDeliveryHandlers.isUnrestrictedUrl("file:///opt/digiverso/viewer/other/foo.jpg", SERVLET_PATH, config));
    }

    private Optional<URI> parse(String unescapedUrl) {
        return MediaDeliveryHandlers.checkExternalImageUrl(unescapedUrl, SERVLET_PATH, config).map(ExternalImageSource::uri);
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies allow http url of public host
     */
    @Test
    void checkExternalImageUrl_shouldAllowHttpUrlOfPublicHost() {
        assertEquals(Optional.of(URI.create("https://93.184.216.34/images/foo.jpg")), parse("https://93.184.216.34/images/foo.jpg"));
        assertEquals(Optional.of(URI.create("http://93.184.216.34:8080/images/foo.jpg")), parse("http://93.184.216.34:8080/images/foo.jpg"));
    }

    /**
     * @see MediaDeliveryHandlers#isAllowedExternalImageUrl(String, String, Configuration)
     * @verifies return true exactly for urls that check external image url allows
     */
    @Test
    void isAllowedExternalImageUrl_shouldReturnTrueExactlyForUrlsThatCheckExternalImageUrlAllows() {
        Mockito.when(config.getRestrictedImageUrls()).thenReturn(List.of("https?://10.0.0.6/restricted/.*"));
        for (String url : List.of("https://93.184.216.34/images/foo.jpg", "http://10.0.0.6/restricted/foo.jpg",
                SERVLET_PATH + "/resources/themes/mytheme/images/logo.png", "http://127.0.0.1/x.jpg", "http://10.0.0.6/other/foo.jpg",
                SERVLET_PATH + "/api/v1/records/PPN123/files/images/00000001.tif/full/max/0/default.jpg", "ftp://93.184.216.34/x.jpg")) {
            assertEquals(parse(url).isPresent(), MediaDeliveryHandlers.isAllowedExternalImageUrl(url, SERVLET_PATH, config), url);
        }
        assertTrue(MediaDeliveryHandlers.isAllowedExternalImageUrl("https://93.184.216.34/images/foo.jpg", SERVLET_PATH, config));
        assertFalse(MediaDeliveryHandlers.isAllowedExternalImageUrl("http://127.0.0.1/x.jpg", SERVLET_PATH, config));
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies not register any host with the content server
     */
    @Test
    void checkExternalImageUrl_shouldNotRegisterAnyHostWithTheContentServer() {
        assertTrue(parse("https://93.184.216.35/images/foo.jpg").isPresent());
        assertFalse(PublicHostPolicy.isPublicAddressRequired("93.184.216.35"));
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies require public addresses only for url of other public host
     */
    @Test
    void checkExternalImageUrl_shouldRequirePublicAddressesOnlyForUrlOfOtherPublicHost() {
        Optional<ExternalImageSource> source = MediaDeliveryHandlers.checkExternalImageUrl("https://93.184.216.35/images/foo.jpg", SERVLET_PATH,
                config);
        assertEquals(Optional.of(new ExternalImageSource(URI.create("https://93.184.216.35/images/foo.jpg"), true)), source);
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies not restrict configured url theme image and cms media file
     */
    @Test
    void checkExternalImageUrl_shouldNotRestrictConfiguredUrlThemeImageAndCmsMediaFile(@TempDir Path viewerHome) throws IOException {
        Mockito.when(config.getRestrictedImageUrls()).thenReturn(List.of("https?://10.0.0.6/restricted/.*"));
        Path cmsFolder = Files.createDirectories(viewerHome.resolve("cms_media"));
        Path cmsFile = Files.createFile(cmsFolder.resolve("public.jpg"));
        Mockito.when(config.getViewerHome()).thenReturn(viewerHome.toString());
        Mockito.when(config.getCmsMediaFolder()).thenReturn("cms_media");
        for (String url : List.of("http://10.0.0.6/restricted/foo.jpg", SERVLET_PATH + "/resources/themes/mytheme/images/logo.png",
                cmsFile.toUri().toString())) {
            Optional<ExternalImageSource> source = MediaDeliveryHandlers.checkExternalImageUrl(url, SERVLET_PATH, config);
            assertTrue(source.isPresent(), url);
            assertFalse(source.get().publicOnly(), url);
        }
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject loopback and private addresses
     */
    @Test
    void checkExternalImageUrl_shouldRejectLoopbackAndPrivateAddresses() {
        for (String url : List.of("http://localhost:8080/viewer/api/v1/records/PPN123/files/images/00000001.tif",
                "http://127.0.0.1/foo.jpg", "http://127.1.2.3/foo.jpg", "http://2130706433/foo.jpg", "http://0.0.0.0/foo.jpg",
                "http://[::1]/foo.jpg", "http://[::ffff:127.0.0.1]/foo.jpg", "http://10.0.0.5/foo.jpg", "http://192.168.1.1/foo.jpg",
                "http://172.16.0.1/foo.jpg", "http://169.254.169.254/latest/meta-data/foo.jpg", "http://[fe80::1]/foo.jpg",
                "http://224.0.0.1/foo.jpg", "http:U002FU002F127.0.0.1U002Ffoo.jpg", "http://100.64.0.1/foo.jpg", "http://[fd00::1]/foo.jpg",
                "http://10.0.0.1/x.jpg", "http://127.0.0.1:8080/x.jpg")) {
            assertTrue(parse(url).isEmpty(), url);
        }
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject url of own host
     */
    @Test
    void checkExternalImageUrl_shouldRejectUrlOfOwnHost() {
        assertTrue(parse(SERVLET_PATH + "/api/v1/records/PPN123/files/images/00000001.tif").isEmpty());
        assertTrue(parse("http://VIEWER.example.org:8080/foo.jpg").isEmpty());
    }

    /**
     * The own host is the configured base url; the static image prefix includes scheme, port and context path.
     *
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies allow static theme image of own host
     */
    @Test
    void checkExternalImageUrl_shouldAllowStaticThemeImageOfOwnHost() {
        assertEquals(Optional.of(URI.create(SERVLET_PATH + "/resources/themes/mytheme/images/logo%20klein.png")),
                parse(SERVLET_PATH + "/resources/themes/mytheme/images/logo klein.png"));
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject theme image path that leaves the theme image folder
     */
    @Test
    void checkExternalImageUrl_shouldRejectThemeImagePathThatLeavesTheThemeImageFolder() {
        String images = SERVLET_PATH + "/resources/themes/mytheme/images/";
        for (String url : List.of(images + "../../../../api/v1/records/PPN123/files/images/00000001.tif", images + "./logo.png",
                images + "..;/..;/..;/..;/api/v1/records/PPN123/files/images/00000001.tif", images + "..\\..\\api\\x.png",
                SERVLET_PATH + "/images/../../api/v1/records/PPN123/files/images/00000001.tif", images + "%2e%2e/x.png",
                "https://viewer.example.org:8443/viewer/resources/themes/mytheme/images/logo.png")) {
            assertTrue(parse(url).isEmpty(), url);
        }
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies allow configured restricted url even on internal host
     */
    @Test
    void checkExternalImageUrl_shouldAllowConfiguredRestrictedUrlEvenOnInternalHost() {
        Mockito.when(config.getRestrictedImageUrls()).thenReturn(List.of("https?://10.0.0.5/restricted/.*", "https?://images.internal/.*\\.tif"));
        assertEquals(Optional.of(URI.create("http://10.0.0.5/restricted/foo.jpg")), parse("http://10.0.0.5/restricted/foo.jpg"));
        assertTrue(parse(MediaFileName.canonicalizeUrl("http:U002FU002F10.0.0.5U002FrestrictedU002Ffoo.jpg")).isPresent());
        assertTrue(parse("https://images.internal/a/b/00000001.tif").isPresent());
        // other urls of the same internal host are still rejected
        assertTrue(parse("http://10.0.0.5/other/foo.jpg").isEmpty());
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject non http restricted url
     */
    @Test
    void checkExternalImageUrl_shouldRejectNonHttpRestrictedUrl() {
        Mockito.when(config.getRestrictedImageUrls()).thenReturn(List.of(".*\\.tif"));
        assertTrue(parse("file:///opt/digiverso/viewer/data/1/media/PPN123/00000001.tif").isEmpty());
        assertTrue(parse("s3://bucket/00000001.tif").isEmpty());
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies allow file url only for files in the cms media folder
     */
    @Test
    void checkExternalImageUrl_shouldAllowFileUrlOnlyForFilesInTheCmsMediaFolder(@TempDir Path viewerHome) throws IOException {
        Mockito.when(config.getViewerHome()).thenReturn(viewerHome.toString());
        Path cms = Files.createDirectories(viewerHome.resolve("cms_media"));
        Path temp = Files.createDirectories(viewerHome.resolve("temp_media"));
        Path outside = Files.createDirectories(viewerHome.resolve("data"));
        Files.writeString(cms.resolve("foo bar+1.jpg"), "x");
        Files.writeString(temp.resolve("foo.jpg"), "x");
        Files.writeString(outside.resolve("foo.jpg"), "x");
        Files.createSymbolicLink(cms.resolve("link.jpg"), outside.resolve("foo.jpg"));
        Files.writeString(Files.createDirectories(cms.resolve("sub")).resolve("foo.jpg"), "x");

        Optional<URI> uri = parse("file://" + cms.resolve("foo bar+1.jpg"));
        assertTrue(uri.isPresent());
        assertEquals(cms.resolve("foo bar+1.jpg").toUri(), uri.get());
        for (String url : List.of("file://" + temp.resolve("foo.jpg"), "file://" + outside.resolve("foo.jpg"), "file://" + cms.resolve("link.jpg"),
                "file://" + cms.resolve("fehlt.jpg"), "file://" + cms + "/../data/foo.jpg", "file://" + cms.resolve("sub").resolve("foo.jpg"),
                "file://" + cms + "/./foo bar+1.jpg", "file://localhost" + cms.resolve("foo bar+1.jpg"),
                "file://" + cms.resolve("foo bar+1.jpg") + "?x",
                outside.resolve("foo.jpg").toString(), "file:foo.jpg")) {
            assertTrue(parse(url).isEmpty(), url);
        }
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject other schemes and malformed urls
     */
    @Test
    void checkExternalImageUrl_shouldRejectOtherSchemesAndMalformedUrls() {
        for (String url : Arrays.asList(null, "", " ", "s3://bucket/foo.jpg", "jar:file:///opt/foo.jar!/foo.jpg", "ftp://93.184.216.34/foo.jpg",
                "http:///foo.jpg", "http://unresolvable-host.invalid/foo.jpg", "00000001.tif", "file:foo.jpg", "http:93.184.216.34/foo.jpg",
                "http://my_host/foo.jpg", "gopher://93.184.216.34/x", "http://[93.184.216.34/foo.jpg")) {
            assertTrue(parse(url).isEmpty(), String.valueOf(url));
        }
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject percent sign and user info
     */
    @Test
    void checkExternalImageUrl_shouldRejectPercentSignAndUserInfo() {
        for (String url : List.of("http://93.184.216.34/a%2Fb.jpg", "http://93.184.216.34/a%.jpg", "http://93.184.216.34%2F@127.0.0.1/a.jpg",
                "http://user@93.184.216.34/a.jpg", "http://93.184.216.34\\@127.0.0.1/a.jpg")) {
            assertTrue(parse(url).isEmpty(), url);
        }
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies encode characters not allowed in a uri
     */
    @Test
    void checkExternalImageUrl_shouldEncodeCharactersNotAllowedInAUri() {
        assertEquals(Optional.of(URI.create("https://93.184.216.34/Bild%20%C3%A4%7B1%7D%5E.jpg?a=%7C")),
                parse("https://93.184.216.34/Bild ä{1}^.jpg?a=|"));
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject dot segments path parameters and user info also in configured urls
     */
    @Test
    void checkExternalImageUrl_shouldRejectDotSegmentsPathParametersAndUserInfoAlsoInConfiguredUrls() {
        Mockito.when(config.getRestrictedImageUrls()).thenReturn(List.of("https?://external/restricted/.*", "https?://external.org.*"));
        assertTrue(parse("http://external/restricted/foo.jpg").isPresent());
        for (String url : List.of("http://external/restricted/../admin/x.jpg", "http://external/restricted/./x.jpg",
                "http://external/restricted/..;/admin/x.jpg", "http://external/restricted/x.jpg;jsessionid=1",
                "http://external/restricted/..\\admin\\x.jpg", "http://external.org@127.0.0.1/x.jpg", "http://external.org:x@127.0.0.1/x.jpg")) {
            assertTrue(parse(url).isEmpty(), url);
        }
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject addresses of special purpose ranges
     */
    @Test
    void checkExternalImageUrl_shouldRejectAddressesOfSpecialPurposeRanges() {
        for (String host : List.of("[64:ff9b::7f00:1]", "[64:ff9b::a00:1]", "[64:ff9b:1::a00:1]", "[2002:7f00:1::1]", "[2002:5db8:d822::1]",
                "[::127.0.0.1]", "[::a00:1]", "198.18.0.1", "198.19.255.254", "192.0.0.1", "192.0.0.170", "240.0.0.1", "255.255.255.255",
                "100.64.0.1", "100.127.255.254", "224.0.0.251", "239.255.255.250", "[ff02::1]", "[fc00::1]", "0.1.2.3")) {
            String url = "http://" + host + "/x.jpg";
            assertTrue(parse(url).isEmpty(), url);
        }
        // Neighbours of the ranges stay public
        for (String host : List.of("198.20.0.1", "192.0.1.1", "100.128.0.1", "223.0.0.1", "[2001:db9::1]")) {
            assertTrue(parse("http://" + host + "/x.jpg").isPresent(), host);
        }
    }

    /**
     * @see MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)
     * @verifies reject documentation and teredo addresses
     */
    @Test
    void checkExternalImageUrl_shouldRejectDocumentationAndTeredoAddresses() {
        for (String host : List.of("192.0.2.1", "192.0.2.255", "198.51.100.7", "203.0.113.9", "[2001:db8::1]", "[2001:db8:ffff::1]",
                "[2001:0:4136:e378:8000:63bf:3fff:fdd2]", "[2001::1]")) {
            String url = "http://" + host + "/x.jpg";
            assertTrue(parse(url).isEmpty(), url);
        }
        // Neighbours of the ranges stay public
        for (String host : List.of("192.0.3.1", "198.51.101.1", "198.52.100.1", "203.0.114.1", "[2001:db7::1]", "[2001:4860::1]")) {
            assertTrue(parse("http://" + host + "/x.jpg").isPresent(), host);
        }
    }

    /**
     * @see MediaDeliveryHandlers#isOwnHost(String, String)
     * @verifies ignore one trailing dot of the host
     */
    @Test
    void isOwnHost_shouldIgnoreOneTrailingDotOfTheHost() {
        assertTrue(MediaDeliveryHandlers.isOwnHost("viewer.example.org.", "https://viewer.example.org/viewer"));
        assertTrue(MediaDeliveryHandlers.isOwnHost("VIEWER.example.org", "https://viewer.example.org./viewer"));
        assertFalse(MediaDeliveryHandlers.isOwnHost("viewer.example.org..", "https://viewer.example.org/viewer"));
        assertFalse(MediaDeliveryHandlers.isOwnHost("other.example.org.", "https://viewer.example.org/viewer"));
        assertFalse(MediaDeliveryHandlers.isOwnHost(null, "https://viewer.example.org/viewer"));
    }
}
