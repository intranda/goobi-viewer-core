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

import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import org.apache.http.config.RegistryBuilder;
import org.apache.http.conn.DnsResolver;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.util.PathConverter;
import de.unigoettingen.sub.commons.util.PublicHostPolicy;
import de.unigoettingen.sub.commons.util.StreamUtils;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.media.CountingHttpServer;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.PhysicalElementBuilder;

/**
 * @author Florian Alpers
 *
 */
class ImageHandlerTest extends AbstractTest {

    ImageHandler handler;

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        AbstractApiUrlManager urls = new ApiUrls(TestUtils.APPLICATION_ROOT_URL + "api/v1/");
        handler = new ImageHandler(urls);
    }

    //    @Test
    void testGetImageInformation() throws URISyntaxException, ContentLibException {
        String url1 = "http://localhost:8081/ics/iiif/image/18979459-1830/00375666.png/info.json";
        String url2 = "18979459-1830/00375666.png";

        ImageInformation info = handler.getImageInformation(url1);
        Assertions.assertNotNull(info);

        info = handler.getImageInformation(url2);
        Assertions.assertNotNull(info);

    }

    /**
     * @verifies return expected value for given input
     * @see ImageHandler#getImageUrl
     */
    @Test
    void getImageUrl_shouldReturnExpectedValueForGivenInput() {
        PhysicalElement page = new PhysicalElementBuilder().setPi("1234")
                .setPhysId("PHYS_0001")
                .setFilePath("00000001.tif")
                .setOrder(1)
                .setOrderLabel("Seite 1")
                .setUrn("urn:234235:3423")
                .setPurlPart("http://purl")
                .setMimeType("image/tiff")
                .setDataRepository(null)
                .build();

        String url = handler.getImageUrl(page);
        Assertions.assertEquals(TestUtils.APPLICATION_ROOT_URL + "api/v1/records/1234/files/images/00000001.tif/info.json?pageType=viewImage", url);
    }

    /**
     * @verifies encode special characters in pi and filename
     */
    @Test
    void getImageUrl_shouldEncodeSpecialCharactersInPiAndFilename() {
        PhysicalElement page = new PhysicalElementBuilder().setPi("PI 1234")
                .setPhysId("PHYS_0001")
                .setFilePath("ab 00000001.tif")
                .setOrder(1)
                .setOrderLabel("Seite 1")
                .setUrn("urn:234235:3423")
                .setPurlPart("http://purl")
                .setMimeType("image/tiff")
                .setDataRepository(null)
                .build();

        String url = handler.getImageUrl(page);
        URI uri = URI.create(url);
        Assertions.assertEquals(TestUtils.APPLICATION_ROOT_URL + "api/v1/records/PI+1234/files/images/ab+00000001.tif/info.json?pageType=viewImage",
                url);
        Assertions.assertEquals(url, uri.toString());

    }

    /**
     * @verifies return external url unmodified when filepath is absolute url with info json
     * @see ImageHandler#getImageUrl(PhysicalElement, PageType)
     */
    @Test
    void getImageUrl_shouldReturnExternalUrlUnmodifiedWhenFilepathIsAbsoluteUrlWithInfoJson() {
        PhysicalElement page = new PhysicalElementBuilder().setPi("1234")
                .setPhysId("PHYS_0001")
                .setFilePath("http://otherServer/images/00000001.tif/info.json")
                .setOrder(1)
                .setOrderLabel("Seite 1")
                .setUrn("urn:234235:3423")
                .setPurlPart("http://purl")
                .setMimeType("image/tiff")
                .setDataRepository(null)
                .build();

        String url = handler.getImageUrl(page);
        Assertions.assertEquals("http://otherServer/images/00000001.tif/info.json", url);
    }

    /**
     * @verifies proxy external url through internal api when filepath lacks info json
     * @see ImageHandler#getImageUrl(PhysicalElement, PageType)
     */
    @Test
    void getImageUrl_shouldProxyExternalUrlThroughInternalApiWhenFilepathLacksInfoJson() {
        PhysicalElement page = new PhysicalElementBuilder().setPi("1234")
                .setPhysId("PHYS_0001")
                .setFilePath("http://exteral/restricted/images/00000001.tif")
                .setOrder(1)
                .setOrderLabel("Seite 1")
                .setUrn("urn:234235:3423")
                .setPurlPart("http://purl")
                .setMimeType("image/tiff")
                .setDataRepository(null)
                .build();

        String url = handler.getImageUrl(page);
        Assertions.assertEquals(
                TestUtils.APPLICATION_ROOT_URL
                        + "api/v1/images/external/http:U002FU002FexteralU002FrestrictedU002FimagesU002F00000001.tif/info.json?pageType=viewImage",
                url);
    }

    /**
     * @verifies return expected value for given input
     * @see ImageHandler#getImageInformation
     */
    @Test
    void getImageInformation_shouldReturnExpectedValueForGivenInput()
            throws URISyntaxException, ContentLibException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        PhysicalElement page = Mockito.mock(PhysicalElement.class);
        Mockito.when(page.getFilepath()).thenReturn("00000318.tif");
        Mockito.when(page.getImageWidth()).thenReturn(800);
        Mockito.when(page.getImageHeight()).thenReturn(1200);
        Mockito.when(page.getMimeType()).thenReturn("image/tiff");
        Mockito.when(page.getPi()).thenReturn("PPN1234");

        {
            //tiled image
            ImageInformation info = handler.getImageInformation(page, PageType.viewObject);
            Assertions.assertEquals(TestUtils.APPLICATION_ROOT_URL + "api/v1/records/PPN1234/files/images/00000318.tif", info.getId().toString());
            Assertions.assertEquals(page.getImageWidth(), info.getWidth());
            Assertions.assertEquals(page.getImageHeight(), info.getHeight());
            Assertions.assertEquals(3, info.getSizes().size());
            Assertions.assertEquals(267, info.getSizes().get(0).getWidth());
            Assertions.assertEquals(400, info.getSizes().get(1).getWidth());
            Assertions.assertEquals(800, info.getSizes().get(2).getWidth());
            Assertions.assertEquals(512, info.getTiles().get(0).getWidth());
            Assertions.assertEquals(3, info.getTiles().get(0).getScaleFactors().get(2));
        }

        {
            //untiled image
            ImageInformation info = handler.getImageInformation(page, PageType.editOcr);
            Assertions.assertEquals(TestUtils.APPLICATION_ROOT_URL + "api/v1/records/PPN1234/files/images/00000318.tif", info.getId().toString());
            Assertions.assertEquals(page.getImageWidth(), info.getWidth());
            Assertions.assertEquals(page.getImageHeight(), info.getHeight());
            Assertions.assertEquals(3, info.getSizes().size());
            Assertions.assertEquals(200, info.getSizes().get(0).getWidth());
            Assertions.assertEquals(300, info.getSizes().get(1).getWidth());
            Assertions.assertEquals(400, info.getSizes().get(2).getWidth());
            Assertions.assertEquals(0, info.getTiles().size());
        }
    }

    /**
     * @verifies encode special characters and resolve back to paths
     */
    @Test
    void toURI_shouldEncodeSpecialCharactersAndResolveBackToPaths() throws URISyntaxException {
        String stringExternal = "https://localhost:8080/a/b/c d";
        String stringInternal = "file:/a/b/c d#yxwg=123,52,564,213";
        String stringRelative = "a/b/c d [1]-falls.jpg";

        URI uriExternal = PathConverter.toURI(stringExternal);
        Assertions.assertEquals("https://localhost:8080/a/b/c%20d", uriExternal.toString());
        URI uriInternal = PathConverter.toURI(stringInternal);
        Assertions.assertEquals("file:///a/b/c%20d#yxwg=123,52,564,213", uriInternal.toString());
        URI uriRelative = PathConverter.toURI(stringRelative);
        Assertions.assertEquals("a/b/c%20d%20%5B1%5D-falls.jpg", uriRelative.toString());

        Path pathExternal = PathConverter.getPath(uriExternal);
        Assertions.assertEquals("/a/b/c d", pathExternal.toString());
        Path pathInternal = PathConverter.getPath(uriInternal);
        Assertions.assertEquals("/a/b/c d", pathInternal.toString());
        Path pathRelative = PathConverter.getPath(uriRelative);
        Assertions.assertEquals("a/b/c d [1]-falls.jpg", pathRelative.toString());

    }

    /**
     * @verifies encode spaces in filename
     */
    @Test
    void getImageInformation_shouldEncodeSpacesInFilename()
            throws URISyntaxException, ContentLibException, IndexUnreachableException, ViewerConfigurationException, DAOException,
            UnsupportedEncodingException {
        PhysicalElement page = Mockito.mock(PhysicalElement.class);
        Mockito.when(page.getFilepath()).thenReturn("image with spaces.tif");
        Mockito.when(page.getImageWidth()).thenReturn(800);
        Mockito.when(page.getImageHeight()).thenReturn(1200);
        Mockito.when(page.getMimeType()).thenReturn("image/tiff");
        Mockito.when(page.getPi()).thenReturn("PPN1234");

        ImageInformation info = handler.getImageInformation(page, PageType.viewObject);
        String filenameEncoded = PathConverter.toURI("image with spaces.tif").toString();
        Assertions.assertEquals(
                TestUtils.APPLICATION_ROOT_URL + "api/v1/records/PPN1234/files/images/" + filenameEncoded,
                info.getId().toString());
        Assertions.assertEquals(page.getImageWidth(), info.getWidth());
        Assertions.assertEquals(page.getImageHeight(), info.getHeight());
    }

    /**
     * @see ImageHandler#getImageInformation(PhysicalElement, PageType)
     * @verifies encode plus sign in filename
     */
    @Test
    void getImageInformation_shouldEncodePlusSignInFilename()
            throws URISyntaxException, ContentLibException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        PhysicalElement page = Mockito.mock(PhysicalElement.class);
        Mockito.when(page.getFilepath()).thenReturn("IMG+2020 03.tif");
        Mockito.when(page.getImageWidth()).thenReturn(800);
        Mockito.when(page.getImageHeight()).thenReturn(1200);
        Mockito.when(page.getMimeType()).thenReturn("image/tiff");
        Mockito.when(page.getPi()).thenReturn("PPN1234");

        ImageInformation info = handler.getImageInformation(page, PageType.viewObject);
        Assertions.assertEquals(TestUtils.APPLICATION_ROOT_URL + "api/v1/records/PPN1234/files/images/IMG%2B2020%2003.tif", info.getId().toString());
    }

    /**
     * @verifies encode umlauts in filename
     */
    @Test
    void getImageInformation_shouldEncodeUmlautsInFilename()
            throws URISyntaxException, ContentLibException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        PhysicalElement page = Mockito.mock(PhysicalElement.class);
        Mockito.when(page.getFilepath()).thenReturn("unrühmliches-Bild.tif");
        Mockito.when(page.getImageWidth()).thenReturn(800);
        Mockito.when(page.getImageHeight()).thenReturn(1200);
        Mockito.when(page.getMimeType()).thenReturn("image/tiff");
        Mockito.when(page.getPi()).thenReturn("PPN1234");

        ImageInformation info = handler.getImageInformation(page, PageType.viewObject);
        Assertions.assertEquals(
                TestUtils.APPLICATION_ROOT_URL + "api/v1/records/PPN1234/files/images/unrühmliches-Bild.tif",
                StringTools.decodeUrl(info.getId().toString()));
        Assertions.assertEquals(page.getImageWidth(), info.getWidth());
        Assertions.assertEquals(page.getImageHeight(), info.getHeight());
    }

    /**
     * @verifies use external url as id when filepath is absolute url
     */
    @Test
    void getImageInformation_shouldUseExternalUrlAsIdWhenFilepathIsAbsoluteUrl()
            throws URISyntaxException, ContentLibException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        PhysicalElement page = Mockito.mock(PhysicalElement.class);
        Mockito.when(page.getFilepath()).thenReturn("https://other-site/iiif/unrühmliches-Bild.tif");
        Mockito.when(page.getImageWidth()).thenReturn(800);
        Mockito.when(page.getImageHeight()).thenReturn(1200);
        Mockito.when(page.getMimeType()).thenReturn("image/tiff");
        Mockito.when(page.getPi()).thenReturn("PPN1234");

        ImageInformation info = handler.getImageInformation(page, PageType.viewObject);
        Assertions.assertEquals("https://other-site/iiif/unrühmliches-Bild.tif",
                StringTools.decodeUrl(info.getId().toString()));
        Assertions.assertEquals(page.getImageWidth(), info.getWidth());
        Assertions.assertEquals(page.getImageHeight(), info.getHeight());
    }


    /**
     * @see ImageHandler#getImageInformation(String)
     * @verifies not fetch url of internal host
     */
    @Test
    void getImageInformation_shouldNotFetchUrlOfInternalHost() throws Exception {
        try (CountingHttpServer internal = CountingHttpServer.serving()) {
            String url = "http://127.0.0.1:" + internal.port() + "/x.jpg";
            Assertions.assertThrows(ContentLibException.class, () -> handler.getImageInformation(url));
            Assertions.assertThrows(ContentLibException.class,
                    () -> handler.getImageInformation("HTTP://127.0.0.1:" + internal.port() + "/x.jpg"));
            Assertions.assertThrows(ContentLibException.class,
                    () -> handler.getImageInformation("http://localhost:" + internal.port() + "/iiif/x/info.json"));
            PhysicalElement page = Mockito.mock(PhysicalElement.class);
            Mockito.when(page.getFilepath()).thenReturn(url);
            Mockito.when(page.getPi()).thenReturn("PPN123");
            Assertions.assertThrows(ContentLibException.class, () -> handler.getImageInformation(page));
            Assertions.assertEquals(0, internal.hits());
        }
        for (String url : List.of("http://169.254.169.254/latest/meta-data/x.jpg", "http://[::1]/x.jpg", "http://10.0.0.5/x.jpg")) {
            Assertions.assertThrows(ContentLibException.class, () -> handler.getImageInformation(url), url);
        }
    }

    /**
     * @see ImageHandler#getImageInformation(String)
     * @verifies fetch configured external url
     */
    @Test
    void getImageInformation_shouldFetchConfiguredExternalUrl() throws Exception {
        Configuration original = DataManager.getInstance().getConfiguration();
        try (CountingHttpServer configured = CountingHttpServer.serving()) {
            Configuration config = Mockito.spy(original);
            Mockito.when(config.getRestrictedImageUrls()).thenReturn(List.of("http://127\\.0\\.0\\.1:" + configured.port() + "/.*"));
            DataManager.getInstance().injectConfiguration(config);
            // The test server answers with text and without content type, so the content server fails after the request was made
            Assertions.assertThrows(Exception.class,
                    () -> handler.getImageInformation("http://127.0.0.1:" + configured.port() + "/x.jpg"));
            Assertions.assertTrue(configured.hits() > 0);
        } finally {
            DataManager.getInstance().injectConfiguration(original);
        }
    }

    /**
     * The public address literal of the allowed url is connected to the loopback address by a resolver installed in the connection pool of the
     * content server.
     *
     * @see ImageHandler#getImageInformation(String)
     * @verifies keep redirects of public host off internal addresses
     */
    @Test
    void getImageInformation_shouldKeepRedirectsOfPublicHostOffInternalAddresses() throws Exception {
        String publicLiteral = "93.184.216.43";
        Field poolField = StreamUtils.class.getDeclaredField("connectionManager");
        poolField.setAccessible(true);
        Object original = poolField.get(null);
        DnsResolver resolver = host -> publicLiteral.equals(host) ? new InetAddress[] { InetAddress.getByAddress(host, new byte[] { 127, 0, 0, 1 }) }
                : PublicHostPolicy.DNS_RESOLVER.resolve(host);
        PoolingHttpClientConnectionManager pool = new PoolingHttpClientConnectionManager(
                RegistryBuilder.<ConnectionSocketFactory> create().register("http", PlainConnectionSocketFactory.getSocketFactory()).build(), null,
                resolver);
        poolField.set(null, pool);
        try (CountingHttpServer internal = CountingHttpServer.serving();
                CountingHttpServer allowed = CountingHttpServer.redirectingTo("http://127.0.0.1:" + internal.port() + "/x.jpg")) {
            Assertions.assertThrows(ContentLibException.class,
                    () -> handler.getImageInformation("http://" + publicLiteral + ":" + allowed.port() + "/x.jpg"));
            Assertions.assertTrue(allowed.hits() > 0);
            Assertions.assertEquals(0, internal.hits());
            Assertions.assertFalse(PublicHostPolicy.isPublicAddressRequired(publicLiteral));
            // The restriction ends with the lookup: a later fetch of this thread is not restricted
            try (InputStream in = StreamUtils.getInputStreamFromUri(URI.create("http://127.0.0.1:" + internal.port() + "/x.jpg"), null, null, null,
                    null, null, 2000)) {
                Assertions.assertEquals("internal", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } finally {
            poolField.set(null, original);
            pool.close();
        }
    }
}
