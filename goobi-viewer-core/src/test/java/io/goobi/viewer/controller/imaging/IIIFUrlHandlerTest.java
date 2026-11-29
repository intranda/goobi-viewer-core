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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageType.Colortype;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.RegionRequest;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Rotation;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;

/**
 * @author Florian Alpers
 *
 */
class IIIFUrlHandlerTest extends AbstractTest {

    IIIFUrlHandler handler;
    String fileUrl = "filename.tif";
    String pi = "1234";
    String region = "full";
    String size = "max";
    String rotation = "0";
    String quality = "default";
    String format = "jpg";

    /**
     * @throws java.lang.Exception
     */
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        ApiUrls urls = new ApiUrls(ApiUrls.API);
        handler = new IIIFUrlHandler(urls);
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies url from file
     */
    @Test
    void getIIIFImageUrl_shouldUrlFromFile() {
        String url = handler.getIIIFImageUrl(fileUrl, pi, region, size, rotation, quality, format);
        Assertions.assertEquals("/api/v1/records/1234/files/images/filename.tif/full/max/0/default.jpg", url);
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies pass direct image url unchanged
     */
    @Test
    void getIIIFImageUrl_shouldPassDirectImageUrlUnchanged() {
        for (String url : Arrays.asList("http://localhost/image/filename.tif", "http://127.0.0.1/image/filename.jpg",
                "http://10.0.0.5/image/filename.jpg", "http://[::1]/image/filename.jpg",
                "https://viewer.goobi.io/viewer/api/v1/records/PPN123/files/source/00000001.tif",
                "https://example.com/images/100%25_scan.jpg", "https://example.com/images/a%C3%28b.jpg")) {
            Assertions.assertEquals(url, handler.getIIIFImageUrl(url, pi, region, size, rotation, quality, format), url);
        }
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies reject invalid url delivered through the external image endpoint
     */
    @Test
    void getIIIFImageUrl_shouldRejectInvalidUrlDeliveredThroughTheExternalImageEndpoint() {
        for (String url : Arrays.asList("http://exteral/restricted/100%25_scan.tif", "http://exteral/restricted/a%C3%28b.tif",
                "http://exteral/restricted/../secret.tif", "file:///etc/filename.tif")) {
            Assertions.assertEquals("", handler.getIIIFImageUrl(url, pi, region, size, rotation, quality, format), url);
        }
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies url from public external image url
     */
    @Test
    void getIIIFImageUrl_shouldDeliverOriginalUrlFromPublicExternalImageUrl() {
        fileUrl = "http://93.184.216.34/image/filename.tif";
        String url = handler.getIIIFImageUrl(fileUrl, pi, region, size, rotation, quality, format);
        Assertions.assertEquals("http://93.184.216.34/image/filename.tif",
                url);
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies url from configured restricted url
     */
    @Test
    void getIIIFImageUrl_shouldUrlFromConfiguredRestrictedUrl() {
        fileUrl = "http://exteral/restricted/filename.tif";
        String url = handler.getIIIFImageUrl(fileUrl, pi, region, size, rotation, quality, format);
        Assertions.assertEquals("/api/v1/images/external/http:U002FU002FexteralU002FrestrictedU002Ffilename.tif/full/max/0/default.jpg",
                url);
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies url from external image url
     */
    @Test
    void getIIIFImageUrl_shouldUrlFromExternalImageUrl() {
        fileUrl = "http://rosdok.uni-rostock.de/iiif/image-api/rosdok%252Fppn740913301%252Fphys_0001/full/full/0/native.jpg";
        String url = handler.getIIIFImageUrl(fileUrl, pi, region, size, rotation, quality, format);
        Assertions.assertEquals("http://rosdok.uni-rostock.de/iiif/image-api/rosdok%252Fppn740913301%252Fphys_0001/full/max/0/default.jpg", url);
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies url from local file url
     */
    @Test
    void getIIIFImageUrl_shouldUrlFromLocalFileUrl() throws IOException {
        fileUrl = cmsMediaFileUrl("filename.tif");
        Path file = createCmsMediaFile("filename.tif");
        try {
            String url = handler.getIIIFImageUrl(fileUrl, pi, region, size, rotation, quality, format);
            Assertions.assertEquals(
                    "/api/v1/images/external/" + StringTools.escapeCriticalUrlChracters(fileUrl, false) + "/full/max/0/default.jpg", url);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies url from local file url with space
     */
    @Test
    void getIIIFImageUrl_shouldUrlFromLocalFileUrlWithSpace() throws IOException {
        fileUrl = cmsMediaFileUrl("filename 01.tif");
        Path file = createCmsMediaFile("filename 01.tif");
        try {
            String url = handler.getIIIFImageUrl(fileUrl, pi, region, size, rotation, quality, format);
            Assertions.assertTrue(url.startsWith("/api/v1/images/external/file:U002FU002FU002F"), url);
            Assertions.assertTrue(url.endsWith("U002Ffilename%2001.tif/full/max/0/default.jpg"), url);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies return empty string for file url outside public media folders
     */
    @Test
    void getIIIFImageUrl_shouldReturnEmptyStringForFileUrlOutsidePublicMediaFolders() {
        for (String url : Arrays.asList("file:///image/filename.tif", "file:///C:/opt/digiverso/viewer/data/1/media/PPN123/filename.tif",
                "/opt/digiverso/viewer/data/1/media/PPN123/00000001.tif", cmsMediaFileUrl("../data/1/media/PPN123/00000001.tif"))) {
            Assertions.assertEquals("", handler.getIIIFImageUrl(url, pi, region, size, rotation, quality, format), url);
        }
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies return empty string for record file without valid pi
     */
    @Test
    void getIIIFImageUrl_shouldReturnEmptyStringForRecordFileWithoutValidPi() {
        for (String identifier : Arrays.asList(null, "", " ", "-", "../PPN123")) {
            Assertions.assertEquals("", handler.getIIIFImageUrl(fileUrl, identifier, region, size, rotation, quality, format), identifier);
        }
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies url from pi and file name in file url
     */
    @Test
    void getIIIFImageUrl_shouldUrlFromPiAndFileNameInFileUrl() {
        String url = handler.getIIIFImageUrl("PPN123/filename.tif", "-", region, size, rotation, quality, format);
        Assertions.assertEquals("/api/v1/records/PPN123/files/images/filename.tif/full/max/0/default.jpg", url);
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String)
     * @verifies return empty string for invalid record file name
     */
    @Test
    void getIIIFImageUrl_shouldReturnEmptyStringForInvalidRecordFileName() {
        for (String file : Arrays.asList("..", "PPN123/../filename.tif", "a/b/filename.tif", "PPN123/..", "filenameU002F..U002Fx.tif")) {
            Assertions.assertEquals("", handler.getIIIFImageUrl(file, pi, region, size, rotation, quality, format), file);
        }
    }

    /**
     * @see IIIFUrlHandler#getIIIFImageUrl(String, String, String, String, String, String, String, String)
     * @verifies validate urls without url manager
     */
    @Test
    void getIIIFImageUrl_shouldValidateUrlsWithoutUrlManager() {
        IIIFUrlHandler plain = new IIIFUrlHandler();
        String api = "https://viewer.goobi.io/viewer/rest/";
        Assertions.assertEquals("https://viewer.goobi.io/viewer/rest/image/1234/filename.tif/full/max/0/default.jpg",
                plain.getIIIFImageUrl(api, fileUrl, pi, region, size, rotation, quality, format));
        Assertions.assertEquals("", plain.getIIIFImageUrl(api, fileUrl, "-", region, size, rotation, quality, format));
        Assertions.assertEquals("http://127.0.0.1/filename.jpg",
                plain.getIIIFImageUrl(api, "http://127.0.0.1/filename.jpg", pi, region, size, rotation, quality, format));
        Assertions.assertEquals("", plain.getIIIFImageUrl(api, "file:///etc/filename.tif", pi, region, size, rotation, quality, format));
    }

    /**
     * Creates a file in the CMS media folder; only files that exist there are delivered as external images.
     */
    private static Path createCmsMediaFile(String fileName) throws IOException {
        Configuration config = DataManager.getInstance().getConfiguration();
        return Files.writeString(Paths.get(config.getViewerHome(), config.getCmsMediaFolder(), fileName), "x");
    }

    private static String cmsMediaFileUrl(String fileName) {
        Configuration config = DataManager.getInstance().getConfiguration();
        return StringTools.appendTrailingSlash(Paths.get(config.getViewerHome(), config.getCmsMediaFolder()).toAbsolutePath().toUri().toString())
                + fileName.replace(" ", "%20");
    }

    /**
     * @verifies return false for given input
     * @see IIIFUrlHandler#isIIIFUrl
     */
    @Test
    void isIIIFUrl_shouldReturnFalseForGivenInput() {
        fileUrl = "Eine Abrechnung mit den Rechtssozialisten_0018.tif";
        Assertions.assertFalse(handler.isIIIFUrl(fileUrl));
    }

    /**
     * @see IIIFUrlHandler#getModifiedIIIFFUrl(String,RegionRequest,Scale,Rotation,Colortype,ImageFileFormat)
     * @verifies replace dimensions correctly
     */
    @Test
    void getModifiedIIIFFUrl_shouldReplaceDimensionsCorrectly() throws Exception {
        // Valid IIIF image URL with full/max/0/default.jpg parameters
        String iiifUrl = "https://example.com/image/full/max/0/default.jpg";
        // Replace region to square and format to png; pass null for unchanged parameters
        String result = handler.getModifiedIIIFFUrl(iiifUrl, RegionRequest.SQUARE, null, null, null, ImageFileFormat.PNG);
        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.contains("square"), "Region should be replaced to square");
        Assertions.assertTrue(result.contains(".png"), "Format should be replaced to png");
        // Size, rotation, and quality remain unchanged
        Assertions.assertTrue(result.contains("/max/"), "Size should remain unchanged");
        Assertions.assertTrue(result.contains("/0/"), "Rotation should remain unchanged");
    }

    /**
     * @see IIIFUrlHandler#getModifiedIIIFFUrl(String,RegionRequest,Scale,Rotation,Colortype,ImageFileFormat)
     * @verifies do nothing if not iiif url
     */
    @Test
    void getModifiedIIIFFUrl_shouldDoNothingIfNotIiifUrl() throws Exception {
        // Non-IIIF URL should be returned unchanged
        String nonIiifUrl = "https://example.com/images/photo.jpg";
        String result = handler.getModifiedIIIFFUrl(nonIiifUrl, RegionRequest.FULL, Scale.MAX, Rotation.NONE, Colortype.DEFAULT, ImageFileFormat.JPG);
        Assertions.assertEquals(nonIiifUrl, result);
    }

    /**
     * @see IIIFUrlHandler#isValidRecordFileName(String)
     * @verifies reject path separators and dot segments
     */
    @Test
    void isValidRecordFileName_shouldRejectPathSeparatorsAndDotSegments() {
        for (String filename : new String[] { "..U002FPPN_CLOSEDU002F00000001.tif", "..U002F..U002FetcU002Fx.jpg", "U002FetcU002Fx.jpg",
                "..U005Cx.jpg", "../x.jpg", "a/b.jpg", "a\\b.jpg", "..", ".", "http:U002FU002F127.0.0.1U002Fx.jpg",
                "U0025U0032eU0025U0032eU002Fx.jpg", "%2e%2e%2fx.jpg", "a:b.jpg", "a$b.jpg", "aU007Cb.jpg", "", " ", null }) {
            Assertions.assertFalse(IIIFUrlHandler.isValidRecordFileName(filename), String.valueOf(filename));
        }
    }

    /**
     * @see IIIFUrlHandler#isValidRecordFileName(String)
     * @verifies accept regular filenames
     */
    @Test
    void isValidRecordFileName_shouldAcceptRegularFilenames() {
        for (String filename : new String[] { "00000001.tif", "IMG+20200322+144253.jpg", "file name with spaces.jpg", "a..b.jpg",
                "00000001" }) {
            Assertions.assertTrue(IIIFUrlHandler.isValidRecordFileName(filename), filename);
        }
    }
}
