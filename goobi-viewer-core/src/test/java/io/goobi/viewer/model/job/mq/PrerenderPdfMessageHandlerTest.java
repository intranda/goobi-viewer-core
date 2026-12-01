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
package io.goobi.viewer.model.job.mq;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import javax.imageio.ImageIO;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfReader;

import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfiguration;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.ProcessDataResolver;
import io.goobi.viewer.controller.mq.MessageStatus;
import io.goobi.viewer.controller.mq.ViewerMessage;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.job.TaskType;

class PrerenderPdfMessageHandlerTest extends AbstractTest {

    Path imageFolder = Paths.get("src/test/resources/data/viewer/images/PPN615391702").toAbsolutePath();
    Path pdfFolder = Paths.get("src/test/resources/output/pdf").toAbsolutePath();
    Path contentServerConfigPath = Paths.get("src/test/resources/localConfig/config_contentServer_variants.xml").toAbsolutePath();
    String pi = "PPN615391702";

    /**
     * @verifies render pdfs for all images and return finish
     */
    @Test
    void call_shouldRenderPdfsForAllImagesAndReturnFinish() throws PresentationException, IndexUnreachableException, IOException {

        if (!Files.exists(pdfFolder)) {
            Files.createDirectories(pdfFolder);
        }
        List<Path> imageFiles = FileTools.listFiles(imageFolder, FileTools.IMAGE_NAME_FILTER);
        assertEquals(17, imageFiles.size());

        ContentServerConfiguration contentServerConfig = ContentServerConfiguration.getInstance();
        ProcessDataResolver processDataResolver = Mockito.mock(ProcessDataResolver.class);
        Mockito.when(processDataResolver.getDataFolders(pi, "media", "pdf", "alto")).thenReturn(Map.of("media", imageFolder, "pdf", pdfFolder));

        PrerenderPdfMessageHandler handler = new PrerenderPdfMessageHandler(processDataResolver, contentServerConfig);

        ViewerMessage ticket = new ViewerMessage(TaskType.PRERENDER_PDF.name());
        ticket.getProperties().put("pi", pi);
        ticket.getProperties().put("variant", "small");
        ticket.getProperties().put("force", "true");
        assertEquals(MessageStatus.FINISH, handler.call(ticket, null));

        List<Path> pdfFiles = FileTools.listFiles(pdfFolder, FileTools.PDF_NAME_FILTER);

        assertEquals(imageFiles.size(), pdfFiles.size());

    }

    /**
     * The {@link io.goobi.viewer.controller.mq.MessageQueueManager} creates its handlers while the servlet listeners are instantiated, before the
     * viewer installs the content server configuration.
     *
     * @verifies not require an installed content server configuration
     */
    @Test
    void constructor_shouldNotRequireAnInstalledContentServerConfiguration() throws Exception {
        withoutInstalledConfiguration(() -> assertDoesNotThrow(() -> new PrerenderPdfMessageHandler()));
    }

    /**
     * @verifies use the configuration installed when the message is handled
     */
    @Test
    void call_shouldUseTheConfigurationInstalledWhenTheMessageIsHandled() throws Exception {
        List<Path> imageFiles = FileTools.listFiles(imageFolder, FileTools.IMAGE_NAME_FILTER);
        ProcessDataResolver processDataResolver = Mockito.mock(ProcessDataResolver.class);
        Mockito.when(processDataResolver.getDataFolders(pi, "media", "pdf", "alto")).thenReturn(Map.of("media", imageFolder, "pdf", pdfFolder));

        // the test configuration declares the pdf variant 'small' used below
        ContentServerConfiguration testConfig = ContentServerConfiguration.getInstance();

        withoutInstalledConfiguration(() -> {
            PrerenderPdfMessageHandler handler = new PrerenderPdfMessageHandler(processDataResolver, ContentServerConfiguration::getInstance);
            ContentServerConfiguration.install(testConfig);

            assertEquals(MessageStatus.FINISH, handler.call(prerenderTicket(), null));
            assertEquals(imageFiles.size(), FileTools.listFiles(pdfFolder, FileTools.PDF_NAME_FILTER).size());
        });
    }

    /**
     * @verifies return error if no configuration is installed
     */
    @Test
    void call_shouldReturnErrorIfNoConfigurationIsInstalled() throws Exception {
        ProcessDataResolver processDataResolver = Mockito.mock(ProcessDataResolver.class);
        withoutInstalledConfiguration(() -> {
            PrerenderPdfMessageHandler handler = new PrerenderPdfMessageHandler(processDataResolver, ContentServerConfiguration::getInstance);
            assertEquals(MessageStatus.ERROR, handler.call(prerenderTicket(), null));
            Mockito.verifyNoInteractions(processDataResolver);
        });
    }

    /**
     * Each image with <code>%</code> or <code>#</code> in its name has a lookalike with the name a second decoding would produce; all images
     * have different aspect ratios, which survive the scaling of the pdf variant.
     *
     * @see PrerenderPdfMessageHandler#call(ViewerMessage, io.goobi.viewer.controller.mq.MessageQueueManager)
     * @verifies render exactly the image file whose name contains percent or hash
     */
    @Test
    void call_shouldRenderExactlyTheImageFileWhoseNameContainsPercentOrHash(@TempDir Path tempDir) throws Exception {
        Path images = Files.createDirectories(tempDir.resolve("media"));
        Path pdfs = tempDir.resolve("pdf");
        writeImage(images.resolve("x#1.jpg"), 60, 20);
        writeImage(images.resolve("x.jpg"), 20, 60);
        writeImage(images.resolve("100%.jpg"), 50, 20);
        writeImage(images.resolve("a%20b.jpg"), 100, 20);
        writeImage(images.resolve("a b.jpg"), 20, 100);
        ProcessDataResolver processDataResolver = Mockito.mock(ProcessDataResolver.class);
        Mockito.when(processDataResolver.getDataFolders(pi, "media", "pdf", "alto")).thenReturn(Map.of("media", images, "pdf", pdfs));
        PrerenderPdfMessageHandler handler = new PrerenderPdfMessageHandler(processDataResolver, ContentServerConfiguration.getInstance());

        assertEquals(MessageStatus.FINISH, handler.call(prerenderTicket(), null));
        assertEquals(List.of("3:1"), imageRatios(pdfs.resolve("x#1.pdf")));
        assertEquals(List.of("5:2"), imageRatios(pdfs.resolve("100%.pdf")));
        assertEquals(List.of("5:1"), imageRatios(pdfs.resolve("a%20b.pdf")));
    }

    private static void writeImage(Path file, int width, int height) throws IOException {
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpg", file.toFile());
    }

    private static List<String> imageRatios(Path pdf) throws IOException {
        List<String> ratios = new ArrayList<>();
        PdfReader reader = new PdfReader(Files.readAllBytes(pdf));
        try {
            for (int i = 1; i <= reader.getNumberOfPages(); i++) {
                PdfDictionary xObjects = reader.getPageN(i).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT);
                for (PdfName name : xObjects.getKeys()) {
                    PdfDictionary xObject = (PdfDictionary) PdfReader.getPdfObject(xObjects.get(name));
                    if (PdfName.IMAGE.equals(xObject.getAsName(PdfName.SUBTYPE))) {
                        int width = xObject.getAsNumber(PdfName.WIDTH).intValue();
                        int height = xObject.getAsNumber(PdfName.HEIGHT).intValue();
                        int gcd = BigInteger.valueOf(width).gcd(BigInteger.valueOf(height)).intValue();
                        ratios.add(width / gcd + ":" + height / gcd);
                    }
                }
            }
        } finally {
            reader.close();
        }
        return ratios;
    }

    private ViewerMessage prerenderTicket() {
        ViewerMessage ticket = new ViewerMessage(TaskType.PRERENDER_PDF.name());
        ticket.getProperties().put("pi", pi);
        ticket.getProperties().put("variant", "small");
        ticket.getProperties().put("force", "true");
        return ticket;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    /**
     * Runs the given code with no content server configuration installed, as at the start of the web application, and restores the previous one
     * afterwards. ICS offers no way to uninstall a configuration, hence the reflection.
     */
    @SuppressWarnings("unchecked")
    private static void withoutInstalledConfiguration(ThrowingRunnable code) throws Exception {
        Field field = ContentServerConfiguration.class.getDeclaredField("INSTANCE");
        field.setAccessible(true);
        AtomicReference<ContentServerConfiguration> instance = (AtomicReference<ContentServerConfiguration>) field.get(null);
        ContentServerConfiguration previous = instance.getAndSet(null);
        try {
            code.run();
        } finally {
            instance.set(previous);
        }
    }

    @AfterEach
    void cleanup() throws IOException {
        FileUtils.deleteDirectory(pdfFolder.toFile());
    }

}
