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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import javax.imageio.IIOException;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.cache.NoCacheConfiguration;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ImageInterpreterException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ImageManagerException;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.media.CountingHttpServer;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers.ExternalImageSource;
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

    private static final Path DEFAULT_CONTENT_SERVER_CONFIG = Path.of("src/test/resources/config_contentServer.xml");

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
        AbstractTest.installContentServerConfiguration(DEFAULT_CONTENT_SERVER_CONFIG);
        Path file = tempDir.resolve("sample.tif");
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "tiff", file.toFile());
        sample = file.toUri();
        Path wideFile = tempDir.resolve("wide.tif");
        ImageIO.write(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "tiff", wideFile.toFile());
        wideSample = wideFile.toUri();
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
                        new String[] { "text" }, "watermarkId", new String[] { "footer" }));
        Mockito.when(context.getPropertyNames()).thenReturn(List.of());

        Map<String, String> parameters = new ImageDeliverySupport(request, context, noCache).parameters();
        assertEquals(Map.of("pageType", "viewImage"), parameters);

        Map<String, String> footer =
                new ImageDeliverySupport(request, null, context, noCache, IcsParameterAllowlistRequest.FOOTER_PARAMETERS).parameters();
        assertEquals(Map.of("pageType", "viewImage", "watermarkText", "text", "watermarkId", "footer"), footer);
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
     * Each requested file has a lookalike with the name the content server would produce by decoding the name once more; all images have
     * different sizes.
     *
     * @see ImageDeliverySupport#pdf(ResolvedMediaFile)
     * @verifies render exactly the resolved files
     */
    @Test
    void pdf_shouldRenderExactlyTheResolvedFiles() throws Exception {
        Path folder = Files.createDirectories(tempDir.resolve("media/PPN123"));
        writeImage(folder.resolve("a%20b.jpg"), 60, 20, "jpg");
        writeImage(folder.resolve("a b.jpg"), 20, 60, "jpg");
        writeImage(folder.resolve("x#1.jpg"), 70, 20, "jpg");
        writeImage(folder.resolve("x.jpg"), 20, 70, "jpg");
        writeImage(folder.resolve("100%.jpg"), 80, 20, "jpg");
        writeImage(folder.resolve("seite 01.jpg"), 90, 20, "jpg");
        writeImage(folder.resolve("Übersicht.jpg"), 100, 20, "jpg");
        writeImage(folder.resolve("l'image (4);x?.jpg"), 110, 20, "jpg");
        List<Path> paths =
                Stream.of("a%20b.jpg", "x#1.jpg", "100%.jpg", "seite 01.jpg", "Übersicht.jpg", "l'image (4);x?.jpg").map(folder::resolve).toList();
        useImageSource(tempDir.resolve("media"));

        StreamingOutput output = new ImageDeliverySupport(request, context, noCache).pdf(pagePdf(paths));
        assertEquals(List.of("60x20", "70x20", "80x20", "90x20", "100x20", "110x20"), imageSizes(render(output)));
    }

    /**
     * The files the content server would read for a name split at <code>$</code> or with <code>+</code> read as a space lie next to the
     * requested files.
     *
     * @see ImageDeliverySupport#pdf(ResolvedMediaFile)
     * @verifies render files with plus and dollar sign in their path
     */
    @Test
    void pdf_shouldRenderFilesWithPlusAndDollarSignInTheirPath() throws Exception {
        Path folder = Files.createDirectories(tempDir.resolve("media/PPN$123"));
        writeImage(folder.resolve("03+04_11.jpg"), 60, 20, "jpg");
        writeImage(folder.resolve("03 04_11.jpg"), 20, 60, "jpg");
        writeImage(folder.resolve("a$b.jpg"), 70, 20, "jpg");
        writeImage(folder.resolve("b.jpg"), 20, 70, "jpg");
        writeImage(Files.createDirectories(tempDir.resolve("media/PPN")).resolve("b.jpg"), 30, 30, "jpg");
        useImageSource(tempDir.resolve("media"));

        StreamingOutput output = new ImageDeliverySupport(request, context, noCache)
                .pdf(pagePdf(List.of(folder.resolve("03+04_11.jpg"), folder.resolve("a$b.jpg"))));
        assertEquals(List.of("60x20", "70x20"), imageSizes(render(output)));
    }

    /**
     * @see ImageDeliverySupport#pdf(ResolvedMediaFile)
     * @verifies render a file listed twice on two pages
     */
    @Test
    void pdf_shouldRenderAFileListedTwiceOnTwoPages() throws Exception {
        Path folder = Files.createDirectories(tempDir.resolve("media/PPN123"));
        writeImage(folder.resolve("00000001.jpg"), 60, 20, "jpg");
        writeImage(folder.resolve("00000002.jpg"), 70, 20, "jpg");
        useImageSource(tempDir.resolve("media"));

        StreamingOutput output = new ImageDeliverySupport(request, context, noCache)
                .pdf(pagePdf(List.of(folder.resolve("00000001.jpg"), folder.resolve("00000002.jpg"), folder.resolve("00000001.jpg"))));
        assertEquals(List.of("60x20", "70x20", "60x20"), imageSizes(render(output)));
    }

    private void useImageSource(Path folder) {
        Mockito.when(context.getPropertyNames()).thenReturn(List.of("param:imageSource"));
        Mockito.when(context.getProperty("param:imageSource")).thenReturn(folder.toUri().toString());
    }

    /**
     * The content server derives the ALTO file from the image path relative to the image source, so the logical path through the folder link
     * must be passed, not the real path of the linked folder.
     *
     * @see ImageDeliverySupport#pdf(ResolvedMediaFile)
     * @verifies include the alto text of a page in a linked record folder
     */
    @Test
    void pdf_shouldIncludeTheAltoTextOfAPageInALinkedRecordFolder() throws Exception {
        Path media = Files.createDirectories(tempDir.resolve("media"));
        writeImage(Files.createDirectories(media.resolve("PPN123")).resolve("00000001.jpg"), 300, 200, "jpg");
        Files.createSymbolicLink(media.resolve("PPN123_001"), Path.of("PPN123"));
        Path alto = tempDir.resolve("alto");
        writeAlto(Files.createDirectories(alto.resolve("PPN123_001")).resolve("00000001.xml"), "Verknuepft");
        writeAlto(Files.createDirectories(alto.resolve("PPN123")).resolve("00000001.xml"), "Eigen");
        Path serverConfig = tempDir.resolve("config_contentServer.xml");
        Files.writeString(serverConfig, Files.readString(DEFAULT_CONTENT_SERVER_CONFIG, StandardCharsets.UTF_8)
                .replace("<defaultRepositoryPathAlto value=\"file:///opt/digiverso/viewer/alto/\" usage=\"false\"/>",
                        "<defaultRepositoryPathAlto value=\"file:///opt/digiverso/viewer/alto/\" usage=\"true\"/>"),
                StandardCharsets.UTF_8);
        AbstractTest.installContentServerConfiguration(serverConfig);
        try {
            Mockito.when(context.getPropertyNames()).thenReturn(List.of("param:imageSource", "param:altoSource"));
            Mockito.when(context.getProperty("param:imageSource")).thenReturn(media.toUri().toString());
            Mockito.when(context.getProperty("param:altoSource")).thenReturn(alto.toUri().toString());
            ResolvedMediaFile page = pagePdf(List.of(media.resolve("PPN123_001/00000001.jpg")));

            PdfReader reader = new PdfReader(render(new ImageDeliverySupport(request, context, noCache).pdf(page)));
            try {
                String text = new PdfTextExtractor(reader).getTextFromPage(1);
                assertTrue(text.contains("Verknuepft"), text);
                assertFalse(text.contains("Eigen"), text);
            } finally {
                reader.close();
            }
        } finally {
            AbstractTest.installContentServerConfiguration(DEFAULT_CONTENT_SERVER_CONFIG);
        }
    }

    private static ResolvedMediaFile pagePdf(List<Path> paths) {
        return new ResolvedMediaFile("PPN123", MediaFileKind.PAGE_PDF, paths.stream().map(path -> path.getFileName().toString()).toList(), paths,
                null, AccessPermission.granted(), RequiredPrivileges.of(), true);
    }

    private static void writeImage(Path file, int width, int height, String format) throws IOException {
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, file.toFile());
    }

    private static void writeAlto(Path file, String word) throws IOException {
        Files.writeString(file, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<alto xmlns=\"http://www.loc.gov/standards/alto/ns-v2#\">"
                + "<Layout><Page ID=\"p1\" WIDTH=\"300\" HEIGHT=\"200\" PHYSICAL_IMG_NR=\"1\"><PrintSpace HPOS=\"0\" VPOS=\"0\" WIDTH=\"300\""
                + " HEIGHT=\"200\"><TextBlock ID=\"b1\" HPOS=\"10\" VPOS=\"10\" WIDTH=\"280\" HEIGHT=\"50\"><TextLine ID=\"l1\" HPOS=\"10\""
                + " VPOS=\"10\" WIDTH=\"280\" HEIGHT=\"50\"><String ID=\"s1\" CONTENT=\"" + word + "\" HPOS=\"10\" VPOS=\"10\" WIDTH=\"280\""
                + " HEIGHT=\"50\"/></TextLine></TextBlock></PrintSpace></Page></Layout></alto>\n", StandardCharsets.UTF_8);
    }

    private static List<String> imageSizes(byte[] pdfBytes) throws IOException {
        List<String> sizes = new ArrayList<>();
        PdfReader reader = new PdfReader(pdfBytes);
        try {
            for (int i = 1; i <= reader.getNumberOfPages(); i++) {
                PdfDictionary xObjects = reader.getPageN(i).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT);
                for (PdfName name : xObjects.getKeys()) {
                    PdfDictionary xObject = (PdfDictionary) PdfReader.getPdfObject(xObjects.get(name));
                    if (PdfName.IMAGE.equals(xObject.getAsName(PdfName.SUBTYPE))) {
                        sizes.add(xObject.getAsNumber(PdfName.WIDTH).intValue() + "x" + xObject.getAsNumber(PdfName.HEIGHT).intValue());
                    }
                }
            }
        } finally {
            reader.close();
        }
        return sizes;
    }

    private static byte[] render(StreamingOutput output) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            output.write(out);
            return out.toByteArray();
        }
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
        assertEquals("file:///data/media/PPN123/03+04%2011.jpg", uri.toString());
        assertEquals(Path.of("/data/media/PPN123/03+04 11.jpg"), Path.of(uri));
    }

    /**
     * Each requested file has a lookalike with the name a second decoding of the uri would produce; all images have different sizes.
     *
     * @see ImageDeliverySupport#imageSourceURI(ResolvedMediaFile)
     * @verifies let the content server open exactly the resolved file
     */
    @Test
    void imageSourceURI_shouldLetTheContentServerOpenExactlyTheResolvedFile() throws Exception {
        Path folder = Files.createDirectories(tempDir.resolve("media/PPN123"));
        writeImage(folder.resolve("03+04_11.jpg"), 100, 20, "jpg");
        writeImage(folder.resolve("03 04_11.jpg"), 20, 100, "jpg");
        writeImage(folder.resolve("a%20b.jpg"), 110, 20, "jpg");
        writeImage(folder.resolve("a b.jpg"), 20, 110, "jpg");
        writeImage(folder.resolve("x#1.jpg"), 120, 20, "jpg");
        writeImage(folder.resolve("x.jpg"), 20, 120, "jpg");
        writeImage(folder.resolve("100%.jpg"), 130, 20, "jpg");
        writeImage(folder.resolve("seite 01.jpg"), 140, 20, "jpg");
        useImageSource(tempDir.resolve("media"));
        Map<String, Integer> widths = Map.of("03+04_11.jpg", 100, "a%20b.jpg", 110, "x#1.jpg", 120, "100%.jpg", 130, "seite 01.jpg", 140);
        ImageDeliverySupport support = new ImageDeliverySupport(request, context, noCache);
        for (Map.Entry<String, Integer> entry : widths.entrySet()) {
            Path file = folder.resolve(entry.getKey());
            URI source = ImageDeliverySupport.imageSourceURI(resolved(file));
            IiifImageParameters full = new IiifImageParameters("full", "max", "0", "default", "png");
            for (Response response : List.of(support.image(source, full), support.externalImage(new ExternalImageSource(source, false), full))) {
                BufferedImage image = ImageIO.read(new ByteArrayInputStream(render((StreamingOutput) response.getEntity())));
                assertEquals(entry.getValue(), image.getWidth(), entry.getKey());
            }
            assertArrayEquals(Files.readAllBytes(file), render(support.originalFile(source)), entry.getKey());
        }
    }

    private static ResolvedMediaFile resolvedPage() {
        return new ResolvedMediaFile("PPN123", MediaFileKind.PAGE_IMAGE, List.of("00000001.tif"), List.of(Path.of("/data/00000001.tif")), null,
                AccessPermission.granted(), RequiredPrivileges.of(), true);
    }

    private static URI closedPortUri() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return URI.create("http://127.0.0.1:" + socket.getLocalPort() + "/x.jpg");
        }
    }

    private ImageDeliverySupport externalSupport() {
        return new ImageDeliverySupport(request, response, context, noCache);
    }

    /**
     * @see ImageDeliverySupport#externalImage(ExternalImageSource, IiifImageParameters)
     * @verifies answer remote source that cannot be reached with not found
     */
    @Test
    void externalImage_shouldAnswerRemoteSourceThatCannotBeReachedWithNotFound() throws Exception {
        URI closed = closedPortUri();
        IiifImageParameters params = new IiifImageParameters("full", "max", "0", "default", "jpg");
        WebApplicationException e = assertThrows(WebApplicationException.class, () -> {
            Response rendered = externalSupport().externalImage(new ExternalImageSource(closed, false), params);
            ((StreamingOutput) rendered.getEntity()).write(new ByteArrayOutputStream());
        });
        assertInstanceOf(ContentNotFoundException.class, e.getCause());
        assertEquals("External image source not available", e.getCause().getMessage());
    }

    /**
     * @see ImageDeliverySupport#externalImageInformation(ExternalImageSource, URI)
     * @verifies answer remote source that cannot be reached with not found
     */
    @Test
    void externalImageInformation_shouldAnswerRemoteSourceThatCannotBeReachedWithNotFound() throws Exception {
        URI closed = closedPortUri();
        ContentNotFoundException e = assertThrows(ContentNotFoundException.class,
                () -> externalSupport().externalImageInformation(new ExternalImageSource(closed, false),
                        URI.create("https://viewer.example.org/id")));
        assertEquals("External image source not available", e.getMessage());
        Mockito.verify(response).setHeader("Cache-Control", "no-store");
    }

    /**
     * @see ImageDeliverySupport#externalImageInformationForXml(ExternalImageSource, URI)
     * @verifies answer remote source that cannot be reached with not found
     */
    @Test
    void externalImageInformationForXml_shouldAnswerRemoteSourceThatCannotBeReachedWithNotFound() throws Exception {
        URI closed = closedPortUri();
        ContentNotFoundException e = assertThrows(ContentNotFoundException.class,
                () -> externalSupport().externalImageInformationForXml(new ExternalImageSource(closed, false),
                        URI.create("https://viewer.example.org/id")));
        assertEquals("External image source not available", e.getMessage());
    }

    /**
     * @see ImageDeliverySupport#externalImage(ExternalImageSource, IiifImageParameters)
     * @verifies fetch public only source only from public addresses
     */
    @Test
    void externalImage_shouldFetchPublicOnlySourceOnlyFromPublicAddresses() throws Exception {
        IiifImageParameters params = new IiifImageParameters("full", "max", "0", "default", "jpg");
        try (CountingHttpServer internal = CountingHttpServer.serving()) {
            URI source = URI.create("http://127.0.0.1:" + internal.port() + "/image.jpg");
            WebApplicationException e = assertThrows(WebApplicationException.class, () -> {
                Response rendered = externalSupport().externalImage(new ExternalImageSource(source, true), params);
                ((StreamingOutput) rendered.getEntity()).write(new ByteArrayOutputStream());
            });
            assertInstanceOf(ContentNotFoundException.class, e.getCause());
            assertEquals(0, internal.hits());
            // Without the restriction the same source is fetched; the test server answers with text, so rendering fails afterwards
            assertThrows(Exception.class, () -> {
                Response rendered = externalSupport().externalImage(new ExternalImageSource(source, false), params);
                ((StreamingOutput) rendered.getEntity()).write(new ByteArrayOutputStream());
            });
            assertTrue(internal.hits() > 0);
        }
    }

    /**
     * @see ImageDeliverySupport#externalImageInformation(ExternalImageSource, URI)
     * @verifies fetch public only source only from public addresses
     */
    @Test
    void externalImageInformation_shouldFetchPublicOnlySourceOnlyFromPublicAddresses() throws Exception {
        URI id = URI.create("https://viewer.example.org/id");
        try (CountingHttpServer internal = CountingHttpServer.serving()) {
            URI source = URI.create("http://127.0.0.1:" + internal.port() + "/info.jpg");
            assertThrows(ContentNotFoundException.class, () -> externalSupport().externalImageInformation(new ExternalImageSource(source, true), id));
            assertEquals(0, internal.hits());
            assertThrows(Exception.class, () -> externalSupport().externalImageInformation(new ExternalImageSource(source, false), id));
            assertTrue(internal.hits() > 0);
        }
    }

    /**
     * @see ImageDeliverySupport#externalImageInformationForXml(ExternalImageSource, URI)
     * @verifies fetch public only source only from public addresses
     */
    @Test
    void externalImageInformationForXml_shouldFetchPublicOnlySourceOnlyFromPublicAddresses() throws Exception {
        URI id = URI.create("https://viewer.example.org/id");
        try (CountingHttpServer internal = CountingHttpServer.serving()) {
            URI source = URI.create("http://127.0.0.1:" + internal.port() + "/xml.jpg");
            ExternalImageSource publicOnly = new ExternalImageSource(source, true);
            assertThrows(ContentNotFoundException.class, () -> externalSupport().externalImageInformationForXml(publicOnly, id));
            assertEquals(0, internal.hits());
            assertThrows(Exception.class, () -> externalSupport().externalImageInformationForXml(new ExternalImageSource(source, false), id));
            assertTrue(internal.hits() > 0);
        }
    }

    /**
     * @see ImageDeliverySupport#refusedSourceToNotFound(URI, ContentLibException)
     * @verifies translate failure of remote source to not found without cause
     */
    @Test
    void refusedSourceToNotFound_shouldTranslateFailureOfRemoteSourceToNotFoundWithoutCause() {
        ContentLibException failure = new ImageManagerException(new UnknownHostException("secret.example"));
        ContentLibException result = externalSupport().refusedSourceToNotFound(URI.create("https://example.org/x.jpg"), failure);
        assertInstanceOf(ContentNotFoundException.class, result);
        assertNull(result.getCause());
        assertEquals("External image source not available", result.getMessage());
        ContentLibException hostWithWriting = new ImageManagerException(new UnknownHostException("handwriting.example.org"));
        assertInstanceOf(ContentNotFoundException.class,
                externalSupport().refusedSourceToNotFound(URI.create("https://handwriting.example.org/x.jpg"), hostWithWriting));
        ContentLibException notFound = new ContentNotFoundException("Unable to find resource: https://example.org/x.jpg");
        assertEquals("External image source not available",
                externalSupport().refusedSourceToNotFound(URI.create("https://example.org/x.jpg"), notFound).getMessage());
    }

    /**
     * @see ImageDeliverySupport#refusedSourceToNotFound(URI, ContentLibException)
     * @verifies keep failure of local source
     */
    @Test
    void refusedSourceToNotFound_shouldKeepFailureOfLocalSource() {
        ContentLibException failure = new ImageManagerException(new EOFException("truncated"));
        assertSame(failure, externalSupport().refusedSourceToNotFound(URI.create("file:///data/cms_media/x.jpg"), failure));
        assertSame(failure, externalSupport().refusedSourceToNotFound(URI.create("ftp://example.org/x.jpg"), failure));
    }

    /**
     * @see ImageDeliverySupport#refusedSourceToNotFound(URI, ContentLibException)
     * @verifies keep failure of writing to the client
     */
    @Test
    void refusedSourceToNotFound_shouldKeepFailureOfWritingToTheClient() {
        ContentLibException failure = new ImageInterpreterException("Error writing image", new IOException("stream reset"));
        assertSame(failure, externalSupport().refusedSourceToNotFound(URI.create("https://example.org/x.jpg"), failure));
    }

    /**
     * @see ImageDeliverySupport#refusedSourceToNotFound(URI, ContentLibException)
     * @verifies keep decoding failure of remote source
     */
    @Test
    void refusedSourceToNotFound_shouldKeepDecodingFailureOfRemoteSource() {
        ContentLibException failure = new ImageManagerException(new IIOException("bad image"));
        assertSame(failure, externalSupport().refusedSourceToNotFound(URI.create("https://example.org/x.jpg"), failure));
    }

    /**
     * @see ImageDeliverySupport#pagePdfFileName(String, List)
     * @verifies name single page after its base name
     */
    @Test
    void pagePdfFileName_shouldNameSinglePageAfterItsBaseName() {
        assertEquals("PPN123_00000001.pdf", ImageDeliverySupport.pagePdfFileName("PPN123", List.of("00000001.tif")));
    }

    /**
     * @see ImageDeliverySupport#pagePdfFileName(String, List)
     * @verifies name page range after first and last page
     */
    @Test
    void pagePdfFileName_shouldNamePageRangeAfterFirstAndLastPage() {
        assertEquals("PPN123_seite 01_00000015.pdf",
                ImageDeliverySupport.pagePdfFileName("PPN123", List.of("seite 01.jpg", "00000002.jpg", "00000015.tif")));
    }
}
