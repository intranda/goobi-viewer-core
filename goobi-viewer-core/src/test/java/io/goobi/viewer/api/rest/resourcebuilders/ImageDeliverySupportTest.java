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
package io.goobi.viewer.api.rest.resourcebuilders;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.net.URLDecoder;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.cache.NoCacheConfiguration;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.imaging.WatermarkHandler;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.UriInfo;

class ImageDeliverySupportTest {

    @TempDir
    Path tempDir;

    private final HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
    private final HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
    private final ContainerRequestContext context = Mockito.mock(ContainerRequestContext.class);
    private final ContentServerCacheManager noCache = new ContentServerCacheManager(new NoCacheConfiguration());

    private URI sample;

    /** ImageManager#getImageInformation fails for images narrower than 64 pixels, so the info tests need a wider image. */
    private URI wideSample;

    @BeforeEach
    void setUp() throws IOException {
        Path file = tempDir.resolve("sample.tif");
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "tiff", file.toFile());
        sample = file.toUri();
        Path wideFile = tempDir.resolve("wide.tif");
        ImageIO.write(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "tiff", wideFile.toFile());
        wideSample = wideFile.toUri();
    }

    /**
     * @see ImageDeliverySupport#image(URI, IiifImageParameters)
     * @verifies throw an access error set by a filter after construction before checking that the image exists
     */
    @Test
    void image_shouldThrowAnAccessErrorSetByAFilterAfterConstructionBeforeCheckingThatTheImageExists() {
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, noCache);
        Mockito.when(request.getAttribute("error")).thenReturn(new ServiceNotAllowedException("denied"));
        assertThrows(ServiceNotAllowedException.class,
                () -> support.image(tempDir.resolve("missing.tif").toUri(), new IiifImageParameters("full", "max", "0", "default", "jpg")));
    }

    /**
     * @see ImageDeliverySupport#parameters()
     * @verifies read filter properties set after construction
     */
    @Test
    void parameters_shouldReadFilterPropertiesSetAfterConstruction() {
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, noCache);
        Mockito.when(request.getParameterMap()).thenReturn(Map.of("maxWidth", new String[] { "100" }));
        Mockito.when(context.getPropertyNames()).thenReturn(List.of("param:maxWidth"));
        Mockito.when(context.getProperty("param:maxWidth")).thenReturn("800");
        assertEquals("800", support.parameters().get("maxWidth"));
    }

    /**
     * @see ImageDeliverySupport#parameters()
     * @verifies pass only allowed request parameters
     */
    @Test
    void parameters_shouldPassOnlyAllowedRequestParameters() {
        Mockito.when(request.getParameterMap())
                .thenReturn(Map.of("pageType", new String[] { "viewImage" }, "imageSource", new String[] { "file:///etc/" }, "watermarkText",
                        new String[] { "text" }));
        Mockito.when(context.getPropertyNames()).thenReturn(List.of());

        Map<String, String> parameters = new ImageDeliverySupport(request, context, noCache).parameters();
        assertEquals(Map.of("pageType", "viewImage"), parameters);

        Map<String, String> footer =
                new ImageDeliverySupport(request, null, context, noCache, IcsParameterAllowlistRequest.FOOTER_PARAMETERS).parameters();
        assertEquals(Map.of("pageType", "viewImage", "watermarkText", "text"), footer);
    }

    /**
     * @see ImageDeliverySupport#imageInformation(URI, URI)
     * @verifies throw a stored access error
     */
    @Test
    void imageInformation_shouldThrowAStoredAccessError() {
        Mockito.when(request.getAttribute("error")).thenReturn(new ServiceNotAllowedException("denied"));
        assertThrows(ServiceNotAllowedException.class,
                () -> new ImageDeliverySupport(request, context, noCache).imageInformation(sample, URI.create("https://x/y")));
    }

    /**
     * @see ImageDeliverySupport#throwAccessError()
     * @verifies wrap an access error that is not a content library exception
     */
    @Test
    void throwAccessError_shouldWrapAnAccessErrorThatIsNotAContentLibraryException() {
        Mockito.when(request.getAttribute("error")).thenReturn("denied");
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, noCache);
        ContentLibException e = assertThrows(ContentLibException.class, support::throwAccessError);
        assertEquals("denied", e.getMessage());
    }

    /**
     * @see ImageDeliverySupport#isIiif3()
     * @verifies read the iiif version from the request parameter before the request attribute
     */
    @Test
    void isIiif3_shouldReadTheIiifVersionFromTheRequestParameterBeforeTheRequestAttribute() {
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, noCache);
        assertFalse(support.isIiif3());
        Mockito.when(request.getAttribute("iiif_version")).thenReturn("3.0");
        assertTrue(support.isIiif3());
        Mockito.when(request.getParameter("iiif_version")).thenReturn("2.1");
        assertFalse(support.isIiif3());
    }

    /**
     * @see ImageDeliverySupport#ImageDeliverySupport(HttpServletRequest, ContainerRequestContext, ContentServerCacheManager)
     * @verifies defer the use of a missing cache manager until a service is needed
     */
    @Test
    void imageDeliverySupport_shouldDeferTheUseOfAMissingCacheManagerUntilAServiceIsNeeded() {
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, null);
        assertTrue(support.parameters().isEmpty());
        assertEquals(303, support.redirectToInfo(URI.create("https://x/y/")).getStatus());
    }

    /**
     * @see ImageDeliverySupport#requestedWidth(String)
     * @verifies return the explicit width of a valid size and empty otherwise
     */
    @Test
    void requestedWidth_shouldReturnTheExplicitWidthOfAValidSizeAndEmptyOtherwise() {
        assertEquals(Optional.of(300), ImageDeliverySupport.requestedWidth("300,"));
        assertEquals(Optional.of(5), ImageDeliverySupport.requestedWidth("!5,5"));
        assertEquals(Optional.empty(), ImageDeliverySupport.requestedWidth("max"));
        assertEquals(Optional.empty(), ImageDeliverySupport.requestedWidth("nonsense"));
    }

    /**
     * @see ImageDeliverySupport#image(URI, IiifImageParameters)
     * @verifies use filter properties and attributes set after construction
     */
    @Test
    void image_shouldUseFilterPropertiesAndAttributesSetAfterConstruction() throws Exception {
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, noCache);
        Mockito.when(context.getPropertyNames()).thenReturn(List.of("param:imageSource"));
        Mockito.when(context.getProperty("param:imageSource")).thenReturn(tempDir.toUri().toString());
        Mockito.when(request.getAttribute("iiif_version")).thenReturn("3.0");
        Response response = support.image(URI.create("sample.tif"), new IiifImageParameters("full", "10,", "0", "default", "jpg"));
        assertEquals(200, response.getStatus());
    }

    /**
     * @see ImageDeliverySupport#addPageFooter(ResolvedMediaFile, WatermarkHandler)
     * @verifies set footer parameters from the index when requested
     */
    @Test
    void addPageFooter_shouldSetFooterParametersFromTheIndexWhenRequested() throws Exception {
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, noCache);
        Mockito.when(request.getParameter(WatermarkHandler.PARAM_FOOTER)).thenReturn("true");
        Mockito.when(request.getParameter(WatermarkHandler.PARAM_WATERMARK_TEXT)).thenReturn("client text");
        Mockito.when(request.getParameterMap())
                .thenReturn(Map.of(WatermarkHandler.PARAM_WATERMARK_TEXT, new String[] { "client text" }, "ignoreWatermark",
                        new String[] { "true" }));
        WatermarkHandler footer = Mockito.mock(WatermarkHandler.class);
        Mockito.when(footer.getFooterParameters("PPN123", "00000001.tif"))
                .thenReturn(Map.of(WatermarkHandler.PARAM_WATERMARK_ID, "footer id", WatermarkHandler.PARAM_WATERMARK_TEXT, "index text"));
        Map<String, Object> properties = new HashMap<>();
        Mockito.doAnswer(invocation -> properties.put(invocation.getArgument(0), invocation.getArgument(1)))
                .when(context)
                .setProperty(Mockito.anyString(), Mockito.any());
        Mockito.when(context.getPropertyNames()).thenAnswer(invocation -> List.copyOf(properties.keySet()));
        Mockito.when(context.getProperty(Mockito.anyString())).thenAnswer(invocation -> properties.get(invocation.getArgument(0)));

        support.addPageFooter(resolvedPage(), footer);

        Map<String, String> parameters = support.parameters();
        assertEquals("footer id", parameters.get(WatermarkHandler.PARAM_WATERMARK_ID));
        assertEquals("index text", parameters.get(WatermarkHandler.PARAM_WATERMARK_TEXT));
        assertEquals("false", parameters.get("ignoreWatermark"));
    }

    /**
     * @see ImageDeliverySupport#addPageFooter(ResolvedMediaFile, WatermarkHandler)
     * @verifies not set footer parameters without request
     */
    @Test
    void addPageFooter_shouldNotSetFooterParametersWithoutRequest() throws Exception {
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, noCache);
        WatermarkHandler footer = Mockito.mock(WatermarkHandler.class);
        Mockito.when(request.getParameterMap()).thenReturn(Map.of("ignoreWatermark", new String[] { "false" }));
        support.addPageFooter(resolvedPage(), footer);
        Mockito.verifyNoInteractions(footer);
        Mockito.verify(context, Mockito.never()).setProperty(Mockito.anyString(), Mockito.any());
        assertFalse(support.parameters().containsKey("ignoreWatermark"));
    }

    /**
     * @see ImageDeliverySupport#requireGif(ResolvedMediaFile)
     * @verifies accept gif file
     */
    @Test
    void requireGif_shouldAcceptGifFile() throws Exception {
        Path gif = tempDir.resolve("anim.gif");
        Files.write(gif, "GIF89a-content".getBytes(StandardCharsets.US_ASCII));
        assertDoesNotThrow(() -> ImageDeliverySupport.requireGif(resolved(gif)));
    }

    /**
     * @see ImageDeliverySupport#requireGif(ResolvedMediaFile)
     * @verifies throw not found for other file with gif extension
     */
    @Test
    void requireGif_shouldThrowNotFoundForOtherFileWithGifExtension() throws Exception {
        Path fake = tempDir.resolve("fake.gif");
        Files.write(fake, new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10 });
        assertThrows(NotFoundException.class, () -> ImageDeliverySupport.requireGif(resolved(fake)));
        Path tif = tempDir.resolve("sample.tif");
        assertThrows(NotFoundException.class, () -> ImageDeliverySupport.requireGif(resolved(tif)));
    }

    private static ResolvedMediaFile resolved(Path path) {
        return new ResolvedMediaFile("PPN123", MediaFileKind.PAGE_IMAGE, List.of(path.getFileName().toString()), List.of(path), null,
                AccessPermission.granted(), RequiredPrivileges.of(), true);
    }

    /**
     * @see ImageDeliverySupport#pdfSourceURI(ResolvedMediaFile)
     * @verifies join all resolved pages
     */
    @Test
    void pdfSourceURI_shouldJoinAllResolvedPages() {
        ResolvedMediaFile resolved = new ResolvedMediaFile("PPN123", MediaFileKind.PAGE_PDF, List.of("x y.jpg", "z.tif"),
                List.of(Paths.get("/data/media/PPN123/x y.jpg"), Paths.get("/data/media/PPN123/z.tif")), null, AccessPermission.granted(),
                RequiredPrivileges.of(), true);
        assertEquals("/data/media/PPN123/x y.jpg$/data/media/PPN123/z.tif",
                PathConverter.getPath(ImageDeliverySupport.pdfSourceURI(resolved)).toString());
    }

    /**
     * @see ImageDeliverySupport#imageSourceURI(ResolvedMediaFile)
     * @verifies keep plus sign of file name
     */
    @Test
    void imageSourceURI_shouldKeepPlusSignOfFileName() {
        ResolvedMediaFile resolved = new ResolvedMediaFile("PPN123", MediaFileKind.PAGE_IMAGE, List.of("03+04 11.jpg"),
                List.of(Paths.get("/data/media/PPN123/03+04 11.jpg")), null, AccessPermission.granted(), RequiredPrivileges.of(), true);
        URI uri = ImageDeliverySupport.imageSourceURI(resolved);
        assertEquals("file:///data/media/PPN123/03%2B04%2011.jpg", uri.toString());
        assertEquals("/data/media/PPN123/03+04 11.jpg", URLDecoder.decode(uri.getRawPath(), StandardCharsets.UTF_8));
    }

    private static ResolvedMediaFile resolvedPage() {
        return new ResolvedMediaFile("PPN123", MediaFileKind.PAGE_IMAGE, List.of("00000001.tif"), List.of(Path.of("/data/00000001.tif")), null,
                AccessPermission.granted(), RequiredPrivileges.of(), true);
    }
}
