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
package io.goobi.viewer.api.rest.media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Method;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.media.MediaAccessDecider.CachedResolution;
import io.goobi.viewer.api.rest.v1.records.RecordResource;
import io.goobi.viewer.api.rest.v1.records.media.RecordsFilesImageResource;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessContext;
import io.goobi.viewer.model.security.AccessDeniedInfoConfig;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpSession;

class MediaAccessDeciderIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String IP_ADDRESS = "192.0.2.1";
    private static final int UNZOOMED_MAX_WIDTH = 800;
    private static final int THUMBNAIL_MAX_WIDTH = 200;

    private MediaAccessDecider decider;
    private MediaIndexLookup lookup;
    private MediaFileResolver resolver;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
        decider = new MediaAccessDecider();
        lookup = new MediaIndexLookup(IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP));
        resolver = new MediaFileResolver(lookup, decider);
    }

    private static Configuration limitConfig(int unzoomedMaxWidth) {
        Configuration config = Mockito.mock(Configuration.class);
        Mockito.when(config.getUnzoomedImageAccessMaxWidth()).thenReturn(unzoomedMaxWidth);
        Mockito.when(config.getThumbnailImageAccessMaxWidth()).thenReturn(THUMBNAIL_MAX_WIDTH);
        return config;
    }

    private static Method imageMethod() throws NoSuchMethodException {
        return RecordsFilesImageResource.class.getMethod("getImage", String.class, String.class, String.class, String.class, String.class);
    }

    private static Method infoMethod() throws NoSuchMethodException {
        return RecordsFilesImageResource.class.getMethod("getInfoAsJson");
    }

    private static Method gifMethod() throws NoSuchMethodException {
        return RecordsFilesImageResource.class.getMethod("getGif");
    }

    private static Map<String, String> iiif(String region, String size) {
        return Map.of("region", region, "size", size, "rotation", "0", "quality", "default", "format", "jpg");
    }

    private static AccessContext anonymous(HttpSession session) {
        return new AccessContext(session, null, IP_ADDRESS, Optional.empty());
    }

    private static AccessContext superuser(HttpSession session) {
        User user = new User();
        user.setSuperuser(true);
        return new AccessContext(session, user, IP_ADDRESS, Optional.empty());
    }

    private static MediaRequest infoRequest(String pi, String name, AccessContext context) throws NoSuchMethodException {
        return new MediaRequest(pi, MediaFileKind.PAGE_IMAGE, URLEncoder.encode(name, StandardCharsets.UTF_8), Map.of(), infoMethod(), context);
    }

    private RequiredPrivileges infoPrivileges() throws NoSuchMethodException {
        return decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, infoMethod(), Map.of(), DataManager.getInstance().getConfiguration());
    }

    private IndexMatch find(String pi, String name) throws Exception {
        return lookup.find(pi, MediaFileKind.PAGE_IMAGE, name, false).orElseThrow();
    }

    private static IndexMatch combine(String name, IndexMatch... matches) {
        List<SolrDocument> docs = new ArrayList<>();
        for (IndexMatch match : matches) {
            docs.addAll(match.documents());
        }
        return new IndexMatch(name, docs);
    }

    private static String cacheKey(String pi, String name) throws NoSuchMethodException {
        return MediaAccessDecider.cacheKey(MediaFileKind.PAGE_IMAGE, new MediaAccessDecider().requiredPrivileges(MediaFileKind.PAGE_IMAGE,
                infoMethod(), Map.of(), DataManager.getInstance().getConfiguration()), pi, name);
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies require zoom when width unknown
     */
    @Test
    void requiredPrivileges_shouldRequireZoomWhenWidthUnknown() throws Exception {
        for (String size : List.of("pct:50", "max", "^max", ",300", "full", "invalid")) {
            RequiredPrivileges privileges = decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("full", size),
                    limitConfig(UNZOOMED_MAX_WIDTH));
            assertTrue(privileges.contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES), size);
            assertTrue(privileges.contains(IPrivilegeHolder.PRIV_VIEW_IMAGES), size);
        }
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies not require zoom for full region within limit
     */
    @Test
    void requiredPrivileges_shouldNotRequireZoomForFullRegionWithinLimit() throws Exception {
        for (Map<String, String> params : List.of(iiif("full", "800,"), iiif("square", "500,"), iiif("full", "!800,600"))) {
            RequiredPrivileges privileges = decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), params,
                    limitConfig(UNZOOMED_MAX_WIDTH));
            assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES }, privileges.getPrivileges(DocType.PAGE), params.toString());
        }
        assertTrue(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("full", "801,"), limitConfig(UNZOOMED_MAX_WIDTH))
                .contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies use decoded parameters not raw uri
     */
    @Test
    void requiredPrivileges_shouldUseDecodedParametersNotRawUri() throws Exception {
        // Raw region 0%2C0%2C10%2C10 arrives decoded; a small width must not turn a region request into an unzoomed one
        RequiredPrivileges privileges = decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("0,0,10,10", "100,"),
                limitConfig(UNZOOMED_MAX_WIDTH));
        assertTrue(privileges.contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
        assertFalse(privileges.contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies treat full gif as full resolution
     */
    @Test
    void requiredPrivileges_shouldTreatFullGifAsFullResolution() throws Exception {
        for (Map<String, String> params : List.of(Map.<String, String> of(), iiif("full", "100,"))) {
            RequiredPrivileges privileges =
                    decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, gifMethod(), params, limitConfig(UNZOOMED_MAX_WIDTH));
            assertTrue(privileges.contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
            assertTrue(privileges.contains(IPrivilegeHolder.PRIV_VIEW_IMAGES));
            assertFalse(privileges.contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
        }
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies not require zoom without configured limit
     */
    @Test
    void requiredPrivileges_shouldNotRequireZoomWithoutConfiguredLimit() throws Exception {
        RequiredPrivileges privileges = decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("0,0,10,10", "max"),
                limitConfig(0));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES }, privileges.getPrivileges(DocType.PAGE));
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies require thumbnail privilege for small full image
     */
    @Test
    void requiredPrivileges_shouldRequireThumbnailPrivilegeForSmallFullImage() throws Exception {
        RequiredPrivileges privileges = decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("full", "200,"),
                limitConfig(UNZOOMED_MAX_WIDTH));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_THUMBNAILS }, privileges.getPrivileges(DocType.PAGE));
        assertFalse(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("full", "201,"), limitConfig(UNZOOMED_MAX_WIDTH))
                .contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
        assertFalse(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("square", "100,"), limitConfig(UNZOOMED_MAX_WIDTH))
                .contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
    }

    /**
     * @see MediaAccessDecider#isThumbnailRequest(String, String, int)
     * @verifies accept full region up to max width
     */
    @Test
    void isThumbnailRequest_shouldAcceptFullRegionUpToMaxWidth() {
        assertTrue(MediaAccessDecider.isThumbnailRequest("full", "200,", 200));
        assertTrue(MediaAccessDecider.isThumbnailRequest("full", "!200,5000", 200));
        assertTrue(MediaAccessDecider.isThumbnailRequest("full", "^150,", 200));
        assertFalse(MediaAccessDecider.isThumbnailRequest("full", "201,", 200));
    }

    /**
     * @see MediaAccessDecider#isThumbnailRequest(String, String, int)
     * @verifies bound exact size by larger side
     */
    @Test
    void isThumbnailRequest_shouldBoundExactSizeByLargerSide() throws Exception {
        assertTrue(MediaAccessDecider.isThumbnailRequest("full", "200,150", 200));
        assertFalse(MediaAccessDecider.isThumbnailRequest("full", "100,5000", 200));
        assertFalse(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("full", "100,5000"), limitConfig(UNZOOMED_MAX_WIDTH))
                .contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
    }

    /**
     * @see MediaAccessDecider#isThumbnailRequest(String, String, int)
     * @verifies reject other regions and sizes without width
     */
    @Test
    void isThumbnailRequest_shouldRejectOtherRegionsAndSizesWithoutWidth() {
        for (String[] request : List.of(new String[] { "FULL", "100," }, new String[] { "square", "100," },
                new String[] { "0,0,10,10", "100," }, new String[] { null, "100," }, new String[] { "full", ",100" },
                new String[] { "full", "max" }, new String[] { "full", "pct:1" }, new String[] { "full", null },
                new String[] { "full", "" }, new String[] { "full", "nonsense" })) {
            assertFalse(MediaAccessDecider.isThumbnailRequest(request[0], request[1], 200), Arrays.toString(request));
        }
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies map download resources to born digital privilege
     */
    @Test
    void requiredPrivileges_shouldMapDownloadResourcesToBornDigitalPrivilege() throws Exception {
        String[] bornDigital = { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES };
        Configuration config = limitConfig(UNZOOMED_MAX_WIDTH);
        assertArrayEquals(bornDigital,
                decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, infoMethod(), Map.of(), config).getPrivileges(DocType.DOWNLOAD_RESOURCE));
        assertArrayEquals(bornDigital, decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), iiif("full", "max"), config)
                .getPrivileges(DocType.DOWNLOAD_RESOURCE));
        assertArrayEquals(bornDigital,
                decider.requiredPrivileges(MediaFileKind.PAGE_PDF, null, Map.of(), config).getPrivileges(DocType.DOWNLOAD_RESOURCE));
        assertArrayEquals(bornDigital,
                decider.requiredPrivileges(MediaFileKind.OBJECT_3D, null, Map.of(), config).getPrivileges(DocType.DOWNLOAD_RESOURCE));
        for (MediaFileKind kind : List.of(MediaFileKind.AUDIO, MediaFileKind.VIDEO, MediaFileKind.MEDIA_DOWNLOAD)) {
            assertArrayEquals(bornDigital, decider.requiredPrivileges(kind, null, Map.of(), config).getPrivileges(DocType.DOWNLOAD_RESOURCE),
                    kind.name());
        }
        assertArrayEquals(bornDigital, decider.mediaDownloadPrivileges("bild.jpg").getPrivileges(DocType.DOWNLOAD_RESOURCE));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_IMAGES },
                decider.mediaDownloadPrivileges("bild.jpg").getPrivileges(DocType.PAGE));
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies require privileges of the route for other kinds
     */
    @Test
    void requiredPrivileges_shouldRequirePrivilegesOfTheRouteForOtherKinds() {
        Configuration config = limitConfig(UNZOOMED_MAX_WIDTH);
        Map<MediaFileKind, String[]> expected = Map.ofEntries(
                Map.entry(MediaFileKind.PAGE_PDF, new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF }),
                Map.entry(MediaFileKind.ALTO, new String[] { IPrivilegeHolder.PRIV_VIEW_FULLTEXT }),
                Map.entry(MediaFileKind.PLAINTEXT, new String[] { IPrivilegeHolder.PRIV_VIEW_FULLTEXT }),
                Map.entry(MediaFileKind.TRANSCRIPT_JSON, new String[] { IPrivilegeHolder.PRIV_VIEW_FULLTEXT }),
                Map.entry(MediaFileKind.TRANSCRIPT_VTT, new String[] { IPrivilegeHolder.PRIV_VIEW_FULLTEXT }),
                Map.entry(MediaFileKind.TEI, new String[] { IPrivilegeHolder.PRIV_VIEW_FULLTEXT }),
                Map.entry(MediaFileKind.CMDI, new String[] { IPrivilegeHolder.PRIV_VIEW_FULLTEXT }),
                Map.entry(MediaFileKind.AUDIO, new String[] { IPrivilegeHolder.PRIV_VIEW_AUDIO }),
                Map.entry(MediaFileKind.VIDEO, new String[] { IPrivilegeHolder.PRIV_VIEW_VIDEO }),
                Map.entry(MediaFileKind.OBJECT_3D, new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES }),
                Map.entry(MediaFileKind.OBJECT_3D_AUX, new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES }),
                Map.entry(MediaFileKind.SOURCE, new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_ORIGINAL_CONTENT }),
                Map.entry(MediaFileKind.EXTERNAL_RESOURCE, new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES }),
                Map.entry(MediaFileKind.MEI, new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_METADATA }),
                Map.entry(MediaFileKind.CMS_MEDIA, new String[0]),
                Map.entry(MediaFileKind.TEMP_MEDIA, new String[0]),
                Map.entry(MediaFileKind.AVATAR, new String[0]));
        for (Map.Entry<MediaFileKind, String[]> entry : expected.entrySet()) {
            assertArrayEquals(entry.getValue(), decider.requiredPrivileges(entry.getKey(), null, Map.of(), config).getPrivileges(DocType.PAGE),
                    entry.getKey().name());
        }
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES },
                decider.requiredPrivileges(MediaFileKind.MEDIA_DOWNLOAD, null, Map.of("filename", "bild.jpg"), config).getPrivileges(null));
        assertThrows(IllegalArgumentException.class, () -> decider.requiredPrivileges(MediaFileKind.EXTERNAL_IMAGE, null, Map.of(), config));
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaFileKind, Method, Map, Configuration)
     * @verifies require zoom for image routes without region or size
     */
    @Test
    void requiredPrivileges_shouldRequireZoomForImageRoutesWithoutRegionOrSize() throws Exception {
        Configuration config = limitConfig(UNZOOMED_MAX_WIDTH);
        assertTrue(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), Map.of(), config).contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
        assertTrue(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, null, Map.of(), config).contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
        // A method without information binding counts as image route, even without @Path
        assertTrue(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, Object.class.getMethod("toString"), Map.of(), config)
                .contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
        assertTrue(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, imageMethod(), Map.of("region", "full"), config)
                .contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
        for (Method info : List.of(infoMethod(), RecordsFilesImageResource.class.getMethod("getInfoAsXml"),
                RecordsFilesImageResource.class.getMethod("redirectToCanonicalImageInfo"))) {
            assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES },
                    decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, info, Map.of(), config).getPrivileges(DocType.PAGE), info.getName());
        }
        assertFalse(decider.requiredPrivileges(MediaFileKind.PAGE_IMAGE, null, Map.of(), limitConfig(0)).contains(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
    }

    private static MediaRequest pageImageRequest(String rawName, Method method, Map<String, String> params) {
        return new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.PAGE_IMAGE, rawName, params, method, anonymous(null));
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaRequest, Configuration)
     * @verifies require image information privileges for image info request
     */
    @Test
    void requiredPrivileges_shouldRequireImageInformationPrivilegesForImageInfoRequest() {
        MediaRequest req = MediaRequest.forImageInfo(MediaTestRecords.OPEN_PI, "x", anonymous(null));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES },
                decider.requiredPrivileges(req, limitConfig(UNZOOMED_MAX_WIDTH)).getPrivileges(DocType.PAGE));
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaRequest, Configuration)
     * @verifies require same privileges for image info request as for info routes of both api versions
     */
    @Test
    void requiredPrivileges_shouldRequireSamePrivilegesForImageInfoRequestAsForInfoRoutesOfBothApiVersions() throws Exception {
        Configuration config = limitConfig(UNZOOMED_MAX_WIDTH);
        MediaRequest infoRequest = MediaRequest.forImageInfo(MediaTestRecords.OPEN_PI, "x", anonymous(null));
        // The simple name is taken by the v1 resource
        Method v2Info = io.goobi.viewer.api.rest.v2.records.media.RecordsFilesImageResource.class.getMethod("getInfoAsJson");
        for (Method info : List.of(infoMethod(), v2Info)) {
            assertTrue(info.isAnnotationPresent(ImageInfoBinding.class), info.getDeclaringClass().getName());
            assertEquals(decider.requiredPrivileges(pageImageRequest("x", info, Map.of()), config).getCacheKey(),
                    decider.requiredPrivileges(infoRequest, config).getCacheKey(), info.getDeclaringClass().getName());
        }
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaRequest, Configuration)
     * @verifies keep privileges independent of the file extension
     */
    @Test
    void requiredPrivileges_shouldKeepPrivilegesIndependentOfTheFileExtension() throws Exception {
        Configuration config = limitConfig(UNZOOMED_MAX_WIDTH);
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_THUMBNAILS },
                decider.requiredPrivileges(pageImageRequest("seite.pdf", imageMethod(), iiif("full", "200,")), config).getPrivileges(null));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES },
                decider.requiredPrivileges(pageImageRequest("seite.pdf", infoMethod(), Map.of()), config).getPrivileges(null));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES },
                decider.requiredPrivileges(MediaRequest.forImageInfo(MediaTestRecords.OPEN_PI, "seite.pdf", anonymous(null)), config)
                        .getPrivileges(null));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES },
                decider.requiredPrivileges(pageImageRequest("seite.pdf", imageMethod(), iiif("full", "max")), config).getPrivileges(null));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES },
                decider.requiredPrivileges(pageImageRequest("beilage.pdf", infoMethod(), Map.of()), config)
                        .getPrivileges(DocType.DOWNLOAD_RESOURCE));
        for (MediaFileKind kind : List.of(MediaFileKind.PAGE_IMAGE, MediaFileKind.PAGE_PDF, MediaFileKind.SOURCE, MediaFileKind.ALTO)) {
            for (String name : List.of("seite.jpg", "seite.pdf", "SEITE.PDF")) {
                MediaRequest req = new MediaRequest(MediaTestRecords.OPEN_PI, kind, name, iiif("full", "600,"), imageMethod(), anonymous(null));
                assertEquals(decider.requiredPrivileges(kind, imageMethod(), iiif("full", "600,"), config).getCacheKey(),
                        decider.requiredPrivileges(req, config).getCacheKey(), kind + " " + name);
            }
        }
    }

    /**
     * @see MediaAccessDecider#mediaDownloadPrivileges(String)
     * @verifies derive privilege from extension
     */
    @Test
    void mediaDownloadPrivileges_shouldDerivePrivilegeFromExtension() {
        for (String name : List.of("bild.jpg", "BILD.TIF", "scan.png", "grafik.svg")) {
            assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_IMAGES }, decider.mediaDownloadPrivileges(name).getPrivileges(null),
                    name);
        }
        for (String name : List.of("beilage.pdf", "archiv.wacz", "modell.obj", "ohne_endung", "bild.jpg.exe")) {
            assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES },
                    decider.mediaDownloadPrivileges(name).getPrivileges(null), name);
        }
    }

    /**
     * @see MediaAccessDecider#decide(MediaRequest, IndexMatch, RequiredPrivileges)
     * @verifies require all documents to grant
     */
    @Test
    void decide_shouldRequireAllDocumentsToGrant() throws Exception {
        IndexMatch open = find(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE);
        IndexMatch restricted = find(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE);
        MediaRequest req = infoRequest(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE, anonymous(null));
        RequiredPrivileges privileges = infoPrivileges();

        assertTrue(decider.decide(req, open, privileges).isGranted());
        assertFalse(decider.decide(req, restricted, privileges).isGranted());
        assertFalse(decider.decide(req, combine(MediaTestRecords.NAME_SPACE, open, restricted), privileges).isGranted());
        assertFalse(decider.decide(req, combine(MediaTestRecords.NAME_SPACE, restricted, open), privileges).isGranted());
        assertFalse(decider.decide(req, new IndexMatch(MediaTestRecords.NAME_SPACE, List.of()), privileges).isGranted());
    }

    /**
     * @see MediaAccessDecider#pagePdfPrivileges(String)
     * @verifies require page pdf privileges for image page
     */
    @Test
    void pagePdfPrivileges_shouldRequirePagePdfPrivilegesForImagePage() {
        RequiredPrivileges privileges = MediaAccessDecider.pagePdfPrivileges("00000001.tif");
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF },
                privileges.getPrivileges(DocType.PAGE));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES }, privileges.getPrivileges(DocType.DOWNLOAD_RESOURCE));
    }

    /**
     * @see MediaAccessDecider#pagePdfPrivileges(String)
     * @verifies require born digital privilege instead of page pdf privilege for pdf page
     */
    @Test
    void pagePdfPrivileges_shouldRequireBornDigitalPrivilegeInsteadOfPagePdfPrivilegeForPdfPage() {
        RequiredPrivileges privileges = MediaAccessDecider.pagePdfPrivileges("Anlage.PDF");
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES },
                privileges.getPrivileges(DocType.PAGE));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES }, privileges.getPrivileges(DocType.DOWNLOAD_RESOURCE));
    }

    /**
     * @see MediaAccessDecider#decide(MediaRequest, IndexMatch, RequiredPrivileges)
     * @verifies require download ticket if any document requires one
     */
    @Test
    void decide_shouldRequireDownloadTicketIfAnyDocumentRequiresOne() throws Exception {
        IndexMatch open = find(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE);
        IndexMatch match = combine(MediaTestRecords.NAME_SPACE, open, open);
        MediaRequest req = infoRequest(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE, anonymous(null));
        try (MockedStatic<AccessConditionUtils> utils = Mockito.mockStatic(AccessConditionUtils.class)) {
            utils.when(() -> AccessConditionUtils.checkAccessPermissionForFileHits(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
                    Mockito.any(), Mockito.any(), Mockito.any()))
                    .thenReturn(AccessPermission.granted(), AccessPermission.granted().setDownloadTicketRequired(true));

            AccessPermission access = decider.decide(req, match, infoPrivileges());

            assertTrue(access.isGranted());
            assertTrue(access.isDownloadTicketRequired());
        }
    }

    /**
     * @see MediaAccessDecider#decide(MediaRequest, IndexMatch, RequiredPrivileges)
     * @verifies not grant full image via work thumbnail
     */
    @Test
    void decide_shouldNotGrantFullImageViaWorkThumbnail() throws Exception {
        // The work document lists the first page as THUMBNAIL; it only counts for thumbnail requests
        IndexMatch imageMatch = find(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE);
        assertTrue(imageMatch.documents().stream().noneMatch(doc -> DocType.DOCSTRCT.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))));

        // An open group thumbnail document must not grant a restricted page that lists the same file
        IndexMatch groupThumbnail = find(MediaTestRecords.GROUP_VOLUME_OPEN_PI, MediaTestRecords.NAME_GROUP_THUMBNAIL);
        assertTrue(groupThumbnail.documents().stream().anyMatch(doc -> DocType.GROUP.name().equals(doc.getFirstValue(SolrConstants.DOCTYPE))));
        IndexMatch restrictedPage = find(MediaTestRecords.GROUP_VOLUME_RESTRICTED_PI, MediaTestRecords.NAME_SINGLE_PAGE);
        MediaRequest req = infoRequest(MediaTestRecords.GROUP_VOLUME_RESTRICTED_PI, MediaTestRecords.NAME_SINGLE_PAGE, anonymous(null));

        assertTrue(decider.decide(req, groupThumbnail, infoPrivileges()).isGranted());
        assertFalse(decider.decide(req, combine(MediaTestRecords.NAME_SINGLE_PAGE, groupThumbnail, restrictedPage), infoPrivileges()).isGranted());
    }

    /**
     * @see MediaAccessDecider#decide(MediaRequest, IndexMatch, RequiredPrivileges)
     * @verifies evaluate moving wall per record
     */
    @Test
    void decide_shouldEvaluateMovingWallPerRecord() throws Exception {
        IndexMatch expired = find(MediaTestRecords.MOVINGWALL_EXPIRED_PI, MediaTestRecords.NAME_SINGLE_PAGE);
        IndexMatch active = find(MediaTestRecords.MOVINGWALL_ACTIVE_PI, MediaTestRecords.NAME_SINGLE_PAGE);

        assertTrue(decider.decide(infoRequest(MediaTestRecords.MOVINGWALL_EXPIRED_PI, MediaTestRecords.NAME_SINGLE_PAGE, anonymous(null)),
                expired, infoPrivileges()).isGranted());
        assertFalse(decider.decide(infoRequest(MediaTestRecords.MOVINGWALL_ACTIVE_PI, MediaTestRecords.NAME_SINGLE_PAGE, anonymous(null)),
                active, infoPrivileges()).isGranted());
    }

    /**
     * @see MediaAccessDecider#decide(MediaRequest, IndexMatch, RequiredPrivileges)
     * @verifies check record for kinds without index entries
     */
    @Test
    void decide_shouldCheckRecordForKindsWithoutIndexEntries() throws Exception {
        RequiredPrivileges privileges = RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_FULLTEXT);
        assertTrue(decider.decide(new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.TEI, "x.xml", null, null, anonymous(null)), null,
                privileges).isGranted());
        assertFalse(decider.decide(new MediaRequest(MediaTestRecords.RESTRICTED_PI, MediaFileKind.TEI, "x.xml", null, null, anonymous(null)), null,
                privileges).isGranted());
        MediaRequest unknownRecord = new MediaRequest("mediatest_unknown", MediaFileKind.TEI, "x.xml", null, null, anonymous(null));
        assertThrows(MediaFileNotFoundException.class, () -> decider.decide(unknownRecord, null, privileges));
        MediaRequest indexedKind = new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, "x.xml", null, null, anonymous(null));
        assertThrows(IllegalArgumentException.class, () -> decider.decide(indexedKind, null, privileges));
    }

    /**
     * @see MediaAccessDecider#decideRecord(MediaRequest, RequiredPrivileges)
     * @verifies check record for routes that name no file
     */
    @Test
    void decideRecord_shouldCheckRecordForRoutesThatNameNoFile() throws Exception {
        RequiredPrivileges privileges = RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_FULLTEXT);
        assertTrue(decider.decideRecord(new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.ALTO, null, null, null, anonymous(null)),
                privileges).isGranted());
        assertFalse(decider.decideRecord(new MediaRequest(MediaTestRecords.RESTRICTED_PI, MediaFileKind.PLAINTEXT, null, null, null,
                anonymous(null)), privileges).isGranted());
        MediaRequest unknownRecord = new MediaRequest("mediatest_unknown", MediaFileKind.ALTO, null, null, null, anonymous(null));
        assertThrows(MediaFileNotFoundException.class, () -> decider.decideRecord(unknownRecord, privileges));
    }

    /**
     * @see MediaAccessDecider#decide(MediaRequest, IndexMatch, RequiredPrivileges)
     * @verifies use user of access context
     */
    @Test
    void decide_shouldUseUserOfAccessContext() throws Exception {
        IndexMatch restricted = find(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE);
        assertFalse(decider.decide(infoRequest(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE, anonymous(null)), restricted,
                infoPrivileges()).isGranted());
        assertTrue(decider.decide(infoRequest(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE, superuser(null)), restricted,
                infoPrivileges()).isGranted());
        MediaRequest tei = new MediaRequest(MediaTestRecords.RESTRICTED_PI, MediaFileKind.TEI, "x.xml", null, null, superuser(null));
        assertTrue(decider.decide(tei, null, RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_FULLTEXT)).isGranted());
    }

    /**
     * @see MediaAccessDecider#getCachedResolution(jakarta.servlet.http.HttpSession, String, String)
     * @verifies not reuse entry for other name
     */
    @Test
    void getCachedResolution_shouldNotReuseEntryForOtherName() throws Exception {
        HttpSession session = TestUtils.mockHttpSession();
        ResolvedMediaFile first = resolver.resolve(infoRequest(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE, anonymous(session)));
        ResolvedMediaFile second = resolver.resolve(infoRequest(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_COMMA, anonymous(session)));

        assertEquals(MediaTestRecords.NAME_SPACE, first.path().getFileName().toString());
        assertEquals(MediaTestRecords.NAME_COMMA, second.path().getFileName().toString());
        assertNotNull(session.getAttribute(cacheKey(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE)));
        assertNotNull(session.getAttribute(cacheKey(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_COMMA)));
    }

    /**
     * @see MediaAccessDecider#getCachedResolution(jakarta.servlet.http.HttpSession, String, String)
     * @verifies be cleared on record change
     */
    @Test
    void getCachedResolution_shouldBeClearedOnRecordChange() throws Exception {
        HttpSession session = TestUtils.mockHttpSession();
        resolver.resolve(infoRequest(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE, anonymous(session)));
        String openKey = cacheKey(MediaTestRecords.OPEN_PI, MediaTestRecords.NAME_SPACE);
        assertNotNull(session.getAttribute(openKey));

        resolver.resolve(infoRequest(MediaTestRecords.FALLBACK_PI, MediaTestRecords.NAME_FALLBACK_INDEXED, anonymous(session)));

        assertNull(session.getAttribute(openKey));
        assertNotNull(session.getAttribute(cacheKey(MediaTestRecords.FALLBACK_PI, MediaTestRecords.NAME_FALLBACK_INDEXED)));
    }

    /**
     * @see MediaAccessDecider#cacheKey(MediaFileKind, RequiredPrivileges, String, String)
     * @verifies not confuse pi and name boundaries
     */
    @Test
    void cacheKey_shouldNotConfusePiAndNameBoundaries() throws Exception {
        String shortPiKey = cacheKey("a", "b_c.jpg");
        String longPiKey = cacheKey("a_b", "c.jpg");
        assertNotEquals(shortPiKey, longPiKey);
        assertTrue(shortPiKey.startsWith(IPrivilegeHolder.PREFIX_PRIV));

        HttpSession session = TestUtils.mockHttpSession();
        CachedResolution resolution = new CachedResolution(List.of("x.jpg"), List.of("/x.jpg"), List.of("/"), AccessPermission.granted(), true);
        AccessConditionUtils.switchCurrentRecord(session, "a");
        decider.cacheResolution(session, shortPiKey, resolution);
        decider.cacheResolution(session, longPiKey, resolution);

        assertTrue(decider.getCachedResolution(session, "a_b", longPiKey).isPresent());
        assertNull(session.getAttribute(shortPiKey));
        assertNotNull(session.getAttribute(longPiKey));
    }

    /**
     * @see MediaAccessDecider#getCachedResolution(jakarta.servlet.http.HttpSession, String, String)
     * @verifies be cleared on login
     */
    @Test
    void getCachedResolution_shouldBeClearedOnLogin() throws Exception {
        HttpSession session = TestUtils.mockHttpSession();
        assertFalse(resolver.resolve(infoRequest(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE, anonymous(session))).granted());
        // Without clearing, the decision of the anonymous user is reused within the session
        assertFalse(resolver.resolve(infoRequest(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE, superuser(session))).granted());

        AccessConditionUtils.clearSessionPermissions(session);

        assertTrue(resolver.resolve(infoRequest(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.NAME_SPACE, superuser(session))).granted());
    }

    /**
     * @see MediaAccessDecider#cacheResolution(jakarta.servlet.http.HttpSession, String, CachedResolution)
     * @verifies store serializable value
     */
    @Test
    void cacheResolution_shouldStoreSerializableValue() throws Exception {
        HttpSession session = TestUtils.mockHttpSession();
        CachedResolution resolution = new CachedResolution(new ArrayList<>(List.of("a b.jpg")), List.of("/data/media/pi/a b.jpg"),
                List.of("/data/media/pi"), AccessPermission.denied(), false);
        decider.cacheResolution(session, "PRIV_MEDIA|key", resolution);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(session.getAttribute("PRIV_MEDIA|key"));
        }
        CachedResolution copy;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = (CachedResolution) in.readObject();
        }
        assertEquals(resolution.indexedNames(), copy.indexedNames());
        assertEquals(resolution.paths(), copy.paths());
        assertEquals(resolution.folders(), copy.folders());
        assertFalse(copy.access().isGranted());
        assertFalse(copy.zoomAllowed());
    }

    /**
     * @see MediaAccessDecider#cacheResolution(jakarta.servlet.http.HttpSession, String, CachedResolution)
     * @verifies store denied resolution with placeholder information serializable
     */
    @Test
    void cacheResolution_shouldStoreDeniedResolutionWithPlaceholderInformationSerializable() throws Exception {
        HttpSession session = TestUtils.mockHttpSession();
        AccessPermission denied = AccessPermission.denied().setAccessTicketRequired(true);
        denied.setAccessDeniedPlaceholderInfo(Map.of("en", new AccessDeniedInfoConfig("en", "https://example.org/denied.png", "Denied")));
        decider.cacheResolution(session, "PRIV_MEDIA|key",
                new CachedResolution(List.of("a.jpg"), List.of("/data/media/pi/a.jpg"), List.of("/data/media/pi"), denied, false));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(session.getAttribute("PRIV_MEDIA|key"));
        }
        CachedResolution copy;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = (CachedResolution) in.readObject();
        }
        assertFalse(copy.access().isGranted());
        assertTrue(copy.access().isAccessTicketRequired());
        assertTrue(copy.access().getAccessDeniedPlaceholderInfo().isEmpty());
    }

    /**
     * @see MediaAccessDecider#requiredPrivileges(MediaRequest, Configuration)
     * @verifies require only list privilege for record plain text of iiif presentation route
     */
    @Test
    void requiredPrivileges_shouldRequireOnlyListPrivilegeForRecordPlainTextOfIiifPresentationRoute() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        Method plaintext = RecordResource.class.getMethod("getPlaintext");
        Method plaintextZip = RecordResource.class.getMethod("getPlaintextAsZip");
        RequiredPrivileges list = decider.requiredPrivileges(
                new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, null, null, plaintext, anonymous(null)), config);
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_LIST }, list.getPrivileges(null));
        RequiredPrivileges zip = decider.requiredPrivileges(
                new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, null, null, plaintextZip, anonymous(null)), config);
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_FULLTEXT }, zip.getPrivileges(null));
        RequiredPrivileges page = decider.requiredPrivileges(
                new MediaRequest(MediaTestRecords.OPEN_PI, MediaFileKind.PLAINTEXT, "x.txt", null, plaintext, anonymous(null)), config);
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_FULLTEXT }, page.getPrivileges(null));
    }
}
