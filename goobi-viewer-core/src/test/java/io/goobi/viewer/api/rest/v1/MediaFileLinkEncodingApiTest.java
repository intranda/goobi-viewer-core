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
package io.goobi.viewer.api.rest.v1;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.io.FilenameUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.CmsMediaApiChecks;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.ImageHandler;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.managedbeans.CmsMediaBean;
import io.goobi.viewer.model.cms.media.CMSMediaItem;
import io.goobi.viewer.model.cms.pages.content.types.CMSMediaContent;
import io.goobi.viewer.model.viewer.PageType;

/**
 * Checks that the links the viewer builds for media file routes encode the file name exactly once, so that the single decoding of the media file
 * resolution finds the file: each builder family is used for names with space, parentheses, comma, ampersand, apostrophe, plus sign and
 * umlaut, and each generated link must be answered with 200.
 *
 * <p>Builder families: values passed raw to {@link io.goobi.viewer.api.rest.AbstractApiUrlManager.ApiPath#params(Object...)} (CMS media
 * content, collection thumbnails, pdf, media and 3D handlers, text links of the view manager and the v2 manifest, representative image
 * forwards, temp media list); values encoded with {@link java.net.URLEncoder} and passed to
 * {@link io.goobi.viewer.api.rest.AbstractApiUrlManager.ApiPath#paramsEncoded(Object...)} (CMS thumbnails, image handler, IIIF url handler,
 * page pdf links, v3 canvas and manifest links, DFG viewer, source file links).
 */
class MediaFileLinkEncodingApiTest extends AbstractRestApiTest {

    private static final List<String> CMS_BASE_NAMES = List.of("Bericht (final), a&b 'x'+ü", "a b+c");
    private static final String SMALL_IMAGE = "/full/!6,6/0/default.jpg";
    private static final String API_V1 = "/api/v1";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * Checks links to CMS media files from the CMS media content, the CMS thumbnail handler and raw path parameters.
     *
     * @see CMSMediaContent#getUrl(String, String)
     * @verifies build link that resolves through the cms media route
     */
    @Test
    void getUrl_shouldBuildLinkThatResolvesThroughTheCmsMediaRoute() throws Exception {
        Path folder = CmsMediaApiChecks.cmsMediaFolder();
        List<Path> created = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        try {
            for (String base : CMS_BASE_NAMES) {
                created.add(Files.copy(folder.resolve("mediatest.jpg"), folder.resolve(base + ".jpg")));
                created.add(Files.copy(folder.resolve("mediatest.pdf"), folder.resolve(base + ".pdf")));
                CMSMediaItem pdf = new CMSMediaItem();
                pdf.setFileName(base + ".pdf");
                CMSMediaContent content = new CMSMediaContent();
                content.setMediaItem(pdf);
                check(local(content.getUrl()), failures);
                check(local(CmsMediaBean.getMediaUrl(pdf)), failures);
                check(local(ThumbnailHandler.getCMSMediaImageApiUrl(base + ".jpg")) + SMALL_IMAGE, failures);
                check(new ApiUrls("").path(ApiUrls.CMS_MEDIA, ApiUrls.CMS_MEDIA_FILES_FILE).params(base + ".jpg").build() + SMALL_IMAGE, failures);
                check(new ApiUrls("").path(ApiUrls.CMS_MEDIA, ApiUrls.CMS_MEDIA_FILES_FILE).params(base + ".pdf").build(), failures);
            }
        } finally {
            for (Path path : created) {
                Files.deleteIfExists(path);
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /**
     * Checks links to record images and texts from raw path parameters, the image handler and URL-encoded path parameters.
     *
     * @see io.goobi.viewer.api.rest.AbstractApiUrlManager#encodePathSegment(String)
     * @verifies produce links that the media file routes resolve
     */
    @Test
    void encodePathSegment_shouldProduceLinksThatTheMediaFileRoutesResolve() throws Exception {
        List<String> failures = new ArrayList<>();
        String pi = MediaTestRecords.OPEN_PI;
        ApiUrls urls = new ApiUrls("");
        ImageHandler images = new ImageHandler(DataManager.getInstance().getRestApiManager().getContentApiManager().orElseThrow());
        for (String name : MediaTestRecords.OPEN_PAGE_NAMES) {
            String text = FilenameUtils.getBaseName(name) + ".txt";
            // The content server cannot read the JPEG content behind the gif name of the fake gif page
            if (!MediaTestRecords.NAME_FAKE_GIF.equals(name)) {
                check(urls.path(ApiUrls.RECORDS_FILES_IMAGE, ApiUrls.RECORDS_FILES_IMAGE_IIIF).params(pi, name, "full", "!6,6", "0", "default", "jpg")
                        .build(), failures);
            }
            check(urls.path(ApiUrls.RECORDS_FILES, ApiUrls.RECORDS_FILES_PLAINTEXT).params(pi, text).build(), failures);
            check(local(images.getImageUrl(PageType.viewImage, pi, name, name)), failures);
            check(urls.path(ApiUrls.RECORDS_FILES, ApiUrls.RECORDS_FILES_PLAINTEXT)
                    .paramsEncoded(pi, StringTools.encodeUrl(Paths.get("fulltext", pi, text).getFileName().toString()))
                    .build(), failures);
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    private void check(String path, List<String> failures) throws IOException, InterruptedException {
        int status = RecordImageApiChecks.get(getBaseUri(), path).status();
        if (status != 200) {
            failures.add(status + " " + path);
        }
    }

    /**
     * Returns the path of a link below the v1 API url.
     */
    private static String local(String url) {
        int index = url.indexOf(API_V1);
        assertTrue(index >= 0, url);
        return url.substring(index + API_V1.length());
    }
}
