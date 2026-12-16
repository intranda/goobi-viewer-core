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
package io.goobi.viewer.model.viewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;

import java.awt.Dimension;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.solr.common.SolrDocument;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageType;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import de.unigoettingen.sub.commons.contentlib.servlet.model.SinglePdfRequest;
import de.unigoettingen.sub.commons.util.datasource.media.PageSource;
import de.unigoettingen.sub.commons.util.datasource.media.PageSource.IllegalPathSyntaxException;
import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.api.rest.media.InvalidMediaFileNameException;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileNotFoundException;
import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.api.rest.media.MediaRequest;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.toc.TOC;
import io.goobi.viewer.model.toc.TOCElement;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.controller.imaging.WatermarkHandler;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IDDOCNotFoundException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.ImageDeliveryBean;
import io.goobi.viewer.model.citation.CitationLink;
import io.goobi.viewer.model.citation.CitationLink.CitationLinkLevel;
import io.goobi.viewer.model.job.download.DownloadOption;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.CopyrightIndicatorLicense;
import io.goobi.viewer.model.security.CopyrightIndicatorStatus;
import io.goobi.viewer.model.security.CopyrightIndicatorStatus.Status;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.model.viewer.pageloader.AbstractPageLoader;
import io.goobi.viewer.model.viewer.pageloader.EagerPageLoader;
import io.goobi.viewer.model.viewer.pageloader.IPageLoader;
import io.goobi.viewer.model.viewer.pageloader.LeanPageLoader;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

class ViewManagerIT extends AbstractDatabaseAndSolrEnabledTest {

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();

    }

    /**
     * Creates a view manager for a synthetic work that is not in the index.
     */
    private static ViewManager syntheticViewManager(String pi, Map<String, String> fields) throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, pi + "-iddoc");
        doc.setField(SolrConstants.PI, pi);
        doc.setField(SolrConstants.ISWORK, true);
        doc.setField(SolrConstants.DOCTYPE, "DOCSTRCT");
        fields.forEach(doc::setField);
        StructElement se = new StructElement(pi + "-iddoc", doc, Collections.emptyList());
        return new ViewManager(se, null, se.getLuceneId(), null, null, null);
    }

    private static SolrDocument versionDoc(String pi, String field, String nextPi) {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.PI, pi);
        if (nextPi != null) {
            doc.setField(field, nextPi);
        }
        return doc;
    }

    /**
     * @see ViewManager#getVersionHistory()
     * @verifies skip versions that may not be listed and continue behind them
     */
    @Test
    void getVersionHistory_shouldSkipVersionsThatMayNotBeListedAndContinueBehindThem() throws Exception {
        String nextField = DataManager.getInstance().getConfiguration().getNextVersionIdentifierField();
        ViewManager viewManager = syntheticViewManager("version_a", Map.of(nextField, "version_b"));
        IndexAccess listable = Mockito.mock(IndexAccess.class);
        IndexAccess chain = Mockito.mock(IndexAccess.class);
        // version_b may not be listed; version_c behind it may
        Mockito.when(chain.getFirstDoc(Mockito.eq("PI:version_b"), any())).thenReturn(versionDoc("version_b", nextField, "version_c"));
        Mockito.when(listable.getFirstDoc(Mockito.eq("PI:version_c"), any())).thenReturn(versionDoc("version_c", nextField, null));

        List<String> history = historyWith(viewManager, listable, chain);

        assertEquals(2, history.size(), history.toString());
        assertTrue(history.get(0).contains("version_c"), history.toString());
        assertTrue(history.get(1).contains("version_a"), history.toString());
        assertFalse(history.toString().contains("version_b"), history.toString());
    }

    /**
     * @see ViewManager#getVersionHistory()
     * @verifies stop on cyclic version references
     */
    @Test
    void getVersionHistory_shouldStopOnCyclicVersionReferences() throws Exception {
        String nextField = DataManager.getInstance().getConfiguration().getNextVersionIdentifierField();
        ViewManager viewManager = syntheticViewManager("version_a", Map.of(nextField, "version_b"));
        IndexAccess listable = Mockito.mock(IndexAccess.class);
        IndexAccess chain = Mockito.mock(IndexAccess.class);
        Mockito.when(listable.getFirstDoc(Mockito.eq("PI:version_b"), any())).thenReturn(versionDoc("version_b", nextField, "version_c"));
        Mockito.when(listable.getFirstDoc(Mockito.eq("PI:version_c"), any())).thenReturn(versionDoc("version_c", nextField, "version_b"));

        List<String> history = historyWith(viewManager, listable, chain);

        assertEquals(3, history.size(), history.toString());
    }

    /**
     * Returns the version history with the given index access for listing and for following the chain. The static mock is opened in the thread
     * that runs the history, so that a regression that loops ends with a timeout.
     */
    private static List<String> historyWith(ViewManager viewManager, IndexAccess listable, IndexAccess chain) {
        return assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
            try (MockedStatic<IndexAccess> access = Mockito.mockStatic(IndexAccess.class)) {
                access.when(IndexAccess::filtered).thenReturn(listable);
                access.when(() -> IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)).thenReturn(chain);
                return viewManager.getVersionHistory();
            }
        });
    }

    /**
     * Returns the title hierarchy of the given view manager without the anchor in the title breadcrumbs.
     */
    private static List<StructElementStub> hierarchyWithoutAnchorSetting(ViewManager viewManager) throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        boolean original = config.getIncludeAnchorInTitleBreadcrumbs();
        config.overrideValue("webGuiDisplay.displayTitleBreadcrumbs[@includeAnchor]", false);
        try {
            return viewManager.getCurrentDocumentHierarchy();
        } finally {
            config.overrideValue("webGuiDisplay.displayTitleBreadcrumbs[@includeAnchor]", original);
        }
    }

    /**
     * @see ViewManager#getCurrentDocumentHierarchy()
     * @verifies drop the work of a monograph without anchor
     */
    @Test
    void getCurrentDocumentHierarchy_shouldDropTheWorkOfAMonographWithoutAnchor() throws Exception {
        ViewManager viewManager = syntheticViewManager("hierarchy_monograph", Map.of());

        assertTrue(hierarchyWithoutAnchorSetting(viewManager).isEmpty());
    }

    /**
     * @see ViewManager#getCurrentDocumentHierarchy()
     * @verifies keep the volume if its anchor is missing from the hierarchy
     */
    @Test
    void getCurrentDocumentHierarchy_shouldKeepTheVolumeIfItsAnchorIsMissingFromTheHierarchy() throws Exception {
        // The anchor PI points to no document, as for an anchor the request may not list
        ViewManager viewManager = syntheticViewManager("hierarchy_volume", Map.of(SolrConstants.PI_PARENT, "hierarchy_missing_anchor"));

        List<StructElementStub> hierarchy = hierarchyWithoutAnchorSetting(viewManager);

        assertEquals(1, hierarchy.size());
        assertEquals("hierarchy_volume", hierarchy.get(0).getPi());
    }

    /**
     * @verifies return correct page
     */
    @Test
    void getPage_shouldReturnCorrectPage() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        PhysicalElement pe = viewManager.getPage(3).orElse(null);
        Assertions.assertNotNull(pe);
        Assertions.assertEquals(3, pe.getOrder());
    }

    /**
     * @verifies return null if order less than zero
     */
    @Test
    void getPage_shouldReturnNullIfOrderLessThanZero() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        PhysicalElement pe = viewManager.getPage(-1).orElse(null);
        Assertions.assertNull(pe);
    }

    /**
     * @verifies return null if order larger than number of pages
     */
    @Test
    void getPage_shouldReturnNullIfOrderLargerThanNumberOfPages() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        PhysicalElement pe = viewManager.getPage(17).orElse(null);
        Assertions.assertNull(pe);
    }

    /**
     * @verifies return null if pageLoader is null
     */
    @Test
    void getPage_shouldReturnNullIfPageLoaderIsNull() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, null, se.getLuceneId(), null, null, null);
        PhysicalElement pe = viewManager.getPage(0).orElse(null);
        Assertions.assertNull(pe);
    }

    /**
     * @verifies return correct PhysicalElements for a thumbnail page
     */
    @Test
    void getImagesSection_shouldReturnCorrectPhysicalElementsForAThumbnailPage() throws Exception {
        int thumbnailsPerPage = 10;

        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        Assertions.assertEquals(16, viewManager.getImagesCount());

        viewManager.setCurrentThumbnailPage(1);
        List<PhysicalElement> pages = viewManager.getImagesSection(thumbnailsPerPage);
        Assertions.assertEquals(10, pages.size());
        Assertions.assertEquals(1, pages.get(0).getOrder());
        Assertions.assertEquals(10, pages.get(9).getOrder());

        viewManager.setCurrentThumbnailPage(2);
        pages = viewManager.getImagesSection(thumbnailsPerPage);
        Assertions.assertEquals(6, pages.size());
        Assertions.assertEquals(11, pages.get(0).getOrder());
        Assertions.assertEquals(15, pages.get(4).getOrder());
    }

    /**
     * @verifies return correct physical elements for a thumbnail page with start page two
     */
    @Test
    void getImagesSection_shouldReturnCorrectPhysicalElementsForAThumbnailPageWithStartPageTwo() throws Exception {
        int thumbnailsPerPage = 30;

        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);

        IPageLoader pageLoader = Mockito.mock(IPageLoader.class);
        Mockito.when(pageLoader.getFirstPageOrder()).thenReturn(2);
        Mockito.when(pageLoader.getLastPageOrder()).thenReturn(181);
        Mockito.when(pageLoader.getNumPages()).thenReturn(180);
        Mockito.when(pageLoader.getPage(Mockito.anyInt())).thenAnswer(i -> {
            int pageNo = i.getArgument(0);
            PhysicalElement page = new PhysicalElement("" + pageNo, "" + pageNo, pageNo, "" + pageNo, "", "", "", "", "");
            return page;
        });

        ViewManager viewManager = new ViewManager(se, pageLoader, se.getLuceneId(), null, null, null);
        Assertions.assertEquals(180, viewManager.getImagesCount());

        viewManager.setCurrentThumbnailPage(1);
        List<PhysicalElement> pages = viewManager.getImagesSection(thumbnailsPerPage);
        Assertions.assertEquals(30, pages.size());
        Assertions.assertEquals(2, pages.get(0).getOrder());
        Assertions.assertEquals(31, pages.get(pages.size() - 1).getOrder());

        viewManager.setCurrentThumbnailPage(2);
        pages = viewManager.getImagesSection(thumbnailsPerPage);
        Assertions.assertEquals(30, pages.size());
        Assertions.assertEquals(32, pages.get(0).getOrder());
        Assertions.assertEquals(61, pages.get(pages.size() - 1).getOrder());

        viewManager.setCurrentThumbnailPage(6);
        pages = viewManager.getImagesSection(thumbnailsPerPage);
        Assertions.assertEquals(30, pages.size());
        Assertions.assertEquals(152, pages.get(0).getOrder());
        Assertions.assertEquals(181, pages.get(pages.size() - 1).getOrder());
    }

    /**
     * @see ViewManager#getHighwirePressMetaTags(Locale)
     * @verifies return cached tags for same language
     */
    @Test
    void getHighwirePressMetaTags_shouldReturnCachedTagsForSameLanguage() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);

        String first = viewManager.getHighwirePressMetaTags(Locale.GERMAN);
        Assertions.assertSame(first, viewManager.getHighwirePressMetaTags(Locale.GERMAN));
    }

    /**
     * @see ViewManager#getHighwirePressMetaTags(Locale)
     * @verifies return empty string if access ticket required
     */
    @Test
    void getHighwirePressMetaTags_shouldReturnEmptyStringIfAccessTicketRequired() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        viewManager.setRecordAccessTicketRequired(true);

        Assertions.assertEquals("", viewManager.getHighwirePressMetaTags(Locale.GERMAN));
    }

    /**
     * @see ViewManager#getHighwirePressMetaTags(Locale)
     * @verifies not serve cached tags while access ticket required
     */
    @Test
    void getHighwirePressMetaTags_shouldNotServeCachedTagsWhileAccessTicketRequired() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);

        Assertions.assertFalse(viewManager.getHighwirePressMetaTags(Locale.GERMAN).isEmpty());
        viewManager.setRecordAccessTicketRequired(true);
        Assertions.assertEquals("", viewManager.getHighwirePressMetaTags(Locale.GERMAN));
    }

    /**
     * @see ViewManager#getDublinCoreMetaTags()
     * @verifies return empty string if access ticket required
     */
    @Test
    void getDublinCoreMetaTags_shouldReturnEmptyStringIfAccessTicketRequired() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        Assertions.assertFalse(viewManager.getDublinCoreMetaTags().isEmpty());
        viewManager.setRecordAccessTicketRequired(true);

        Assertions.assertEquals("", viewManager.getDublinCoreMetaTags());
    }

    /**
     * @see ViewManager#getHighwirePressMetaTags(Locale)
     * @verifies recompute after language change
     */
    @Test
    void getHighwirePressMetaTags_shouldRecomputeAfterLanguageChange() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        viewManager.getTopStructElement().getMetadataFields().put("MD_TITLE_LANG_DE", List.of("Deutscher Titel"));
        viewManager.getTopStructElement().getMetadataFields().put("MD_TITLE_LANG_EN", List.of("English title"));

        String german = viewManager.getHighwirePressMetaTags(Locale.GERMAN);
        Assertions.assertTrue(german.contains("Deutscher Titel"), german);
        String english = viewManager.getHighwirePressMetaTags(Locale.ENGLISH);
        Assertions.assertTrue(english.contains("English title"), english);
        Assertions.assertFalse(english.contains("Deutscher Titel"), english);
    }

    /**
     * @verifies reset rotation
     */
    @Test
    void resetImage_shouldResetRotation() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        Assertions.assertEquals(0, viewManager.getCurrentRotate());
        viewManager.rotateRight();
        Assertions.assertEquals(90, viewManager.getCurrentRotate());
        viewManager.resetImage();
        Assertions.assertEquals(0, viewManager.getCurrentRotate());
    }

    /**
     * @verifies decrement rotation by 90 degrees and wrap from 0 to 270
     */
    @Test
    void rotateLeft_shouldDecrementRotationBy90DegreesAndWrapFrom0To270() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        Assertions.assertEquals(0, viewManager.getCurrentRotate());
        viewManager.rotateLeft();
        Assertions.assertEquals(270, viewManager.getCurrentRotate());
        viewManager.rotateLeft();
        Assertions.assertEquals(180, viewManager.getCurrentRotate());
        viewManager.rotateLeft();
        Assertions.assertEquals(90, viewManager.getCurrentRotate());
        viewManager.rotateLeft();
        Assertions.assertEquals(0, viewManager.getCurrentRotate());
    }

    /**
     * @verifies increment rotation by 90 degrees and wrap from 270 to 0
     */
    @Test
    void rotateRight_shouldIncrementRotationBy90DegreesAndWrapFrom270To0() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        Assertions.assertEquals(0, viewManager.getCurrentRotate());
        viewManager.rotateRight();
        Assertions.assertEquals(90, viewManager.getCurrentRotate());
        viewManager.rotateRight();
        Assertions.assertEquals(180, viewManager.getCurrentRotate());
        viewManager.rotateRight();
        Assertions.assertEquals(270, viewManager.getCurrentRotate());
        viewManager.rotateRight();
        Assertions.assertEquals(0, viewManager.getCurrentRotate());
    }

    /**
     * @verifies include dollar separated filenames for selected page range in p d f u r l
     */
    @Test
    void getPdfPartDownloadLink_shouldIncludeDollarSeparatedFilenamesForSelectedPageRangeInPDFURL() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        Assertions.assertEquals(16, viewManager.getImagesCount());

        viewManager.setFirstPdfPage("14");
        viewManager.setLastPdfPage("16");
        String url = viewManager.getPdfPartDownloadLink();
        String expect = "records/" + PI_KLEIUNIV + "/files/images/00000014.tif$00000015.tif$00000016.tif/full.pdf";
        Assertions.assertTrue(url.contains(expect), "Expeted URL to contain '" + expect + "' but was: " + url);
    }

    /**
     * @see ViewManager#getCiteLinkDocstruct()
     * @verifies return correct url
     */
    @Test
    void getCiteLinkDocstruct_shouldReturnCorrectUrl() throws Exception {
        ViewManager viewManager = ViewManager.createViewManager(PI_KLEIUNIV, true);
        viewManager.setCurrentImageOrder(10);

        String purl = viewManager.getCiteLinkDocstruct();
        Assertions.assertEquals("/object/" + PI_KLEIUNIV + "/5/LOG_0003/", purl);
    }

    /**
     * @see ViewManager#getCiteLinkPage()
     * @verifies return correct url
     */
    @Test
    void getCiteLinkPage_shouldReturnCorrectUrl() throws Exception {
        ViewManager viewManager = ViewManager.createViewManager(PI_KLEIUNIV, true);
        viewManager.setCurrentImageOrder(2);

        String purl = viewManager.getCiteLinkPage();
        Assertions.assertEquals("/object/" + PI_KLEIUNIV + "/2/", purl);
    }

    /**
     * @verifies return correct url
     */
    @Test
    void getCiteLinkWork_shouldReturnCorrectUrl() throws Exception {
        String pi = "PPN123";
        String docstructType = "Catalogue";

        StructElement se = new StructElement("123");
        se.setDocStructType(docstructType);
        se.getMetadataFields().put(SolrConstants.PI_TOPSTRUCT, Collections.singletonList(pi));

        ViewManager viewManager = ViewManager.createViewManager(PI_KLEIUNIV, true);

        String purl = viewManager.getCiteLinkWork();
        Assertions.assertEquals("/object/" + PI_KLEIUNIV + "/1/", purl);
    }

    /**
     * @verifies return true if there are no pages
     */
    @Test
    void isBelowFulltextThreshold_shouldReturnTrueIfThereAreNoPages() throws Exception {
        String pi = "PPN123";
        String docstructType = "Catalogue";

        StructElement se = new StructElement("123");
        se.setDocStructType(docstructType);
        se.getMetadataFields().put(SolrConstants.PI_TOPSTRUCT, Collections.singletonList(pi));

        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        Assertions.assertTrue(viewManager.isBelowFulltextThreshold(0));
    }

    /**
     * @verifies display download widget
     */
    @Test
    void isDisplayContentDownloadMenu_shouldDisplayDownloadWidget() throws IndexUnreachableException, PresentationException, DAOException {
        String pi = "PPN123";
        String docstructType = "Catalogue";

        StructElement se = new StructElement("123");
        se.setDocStructType(docstructType);
        se.getMetadataFields().put(SolrConstants.PI_TOPSTRUCT, Collections.singletonList(pi));

        FacesContext context = TestUtils.mockFacesContext();

        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        boolean display = viewManager.isDisplayContentDownloadMenu();
        Assertions.assertTrue(display);
    }

    /**
     * @verifies list download links for work
     */
    @Test
    void getContentDownloadLinksForWork_shouldListDownloadLinksForWork()
            throws IndexUnreachableException, PresentationException, DAOException, IOException {
        String pi = "PPN123";
        String docstructType = "Catalogue";

        StructElement se = new StructElement("123");
        se.setDocStructType(docstructType);
        se.getMetadataFields().put(SolrConstants.PI_TOPSTRUCT, Collections.singletonList(pi));

        FacesContext context = TestUtils.mockFacesContext();

        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        List<LabeledLink> links = viewManager.getContentDownloadLinksForWork();
        Assertions.assertEquals(2, links.size());
    }

    /**
     * @verifies return expected value for given input
     */
    @Test
    void getPageDownloadUrl_shouldReturnExpectedValueForGivenInput()
            throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException {

        String pi = "PPN123";
        String docstructType = "Catalogue";
        String filename = "00000001.tif";

        ViewManager viewManager = createViewManager(pi, docstructType, filename, "image/tiff");

        String baseUrl = DataManager.getInstance().getRestApiManager().getContentApiUrl()
                + "records/" + pi + "/files/images/" + filename;

        DownloadOption maxSizeTiff = new DownloadOption("Master", "master", "max");
        String masterTiffUrl = baseUrl + "/full/max/0/default.tif";
        assertEquals(masterTiffUrl, viewManager.getPageDownloadUrl(maxSizeTiff, viewManager.getCurrentPage()).replaceAll("\\?.*", "")); //ignore query params

        DownloadOption scaledJpeg = new DownloadOption("Thumbnail", "jpg", new Dimension(800, 1200));
        String thumbnailUrl = baseUrl + "/full/!800,1200/0/default.jpg";
        assertEquals(thumbnailUrl, viewManager.getPageDownloadUrl(scaledJpeg, viewManager.getCurrentPage()).replaceAll("\\?.*", "")); //ignore query params

    }

    /**
     * @verifies return empty string if page is null
     * @see ViewManager#getPageDownloadUrl
     */
    @Test
    void getPageDownloadUrl_shouldReturnEmptyStringIfPageIsNull()
            throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException {

        String pi = "PPN123";
        String docstructType = "Catalogue";
        String filename = "00000001.tif";

        ViewManager viewManager = createViewManager(pi, docstructType, filename, "image/tiff");

        DownloadOption maxSizeTiff = new DownloadOption("Master", "master", "max");
        assertEquals("", viewManager.getPageDownloadUrl(maxSizeTiff, null));
    }

    /**
     * @verifies return correct url for external iiif resource
     * @see ViewManager#getPageDownloadUrl(final DownloadOption, PhysicalElement)
     */
    @Test
    void getPageDownloadUrl_shouldReturnCorrectUrlForExternalIiifResource()
            throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException {

        String pi = "PPN123";
        String docstructType = "Catalogue";
        String filename = "https://example.com/iiif/00000001/info.json";

        ViewManager viewManager = createViewManager(pi, docstructType, filename, "image/tiff");

        String baseUrl = "https://example.com/iiif/00000001";

        DownloadOption maxSizeTiff = new DownloadOption("Master", "master", "max");
        String masterTiffUrl = baseUrl + "/full/max/0/default.tif";
        assertEquals(masterTiffUrl, viewManager.getPageDownloadUrl(maxSizeTiff, viewManager.getCurrentPage()).replaceAll("\\?.*", "")); //ignore query params

        DownloadOption scaledJpeg = new DownloadOption("Thumbnail", "jpg", new Dimension(800, 1200));
        String thumbnailUrl = baseUrl + "/full/!800,1200/0/default.jpg";
        assertEquals(thumbnailUrl, viewManager.getPageDownloadUrl(scaledJpeg, viewManager.getCurrentPage()).replaceAll("\\?.*", "")); //ignore query params

    }

    /**
     * @verifies return non null result
     */
    @Test
    void getDownloadOptionsForImage_shouldReturnNonNullResult() {

        DownloadOption tooLarge = new DownloadOption("", "master", new Dimension(10000, 10000));
        DownloadOption master = new DownloadOption("", "master", DownloadOption.MAX);
        DownloadOption thumb = new DownloadOption("", "jpg", "600");
        DownloadOption largeThumb = new DownloadOption("", "jpg", "2000");
        DownloadOption empty = new DownloadOption("", "jpg", DownloadOption.NONE);
        List<DownloadOption> configuredOptions = Arrays.asList(tooLarge, master, largeThumb, thumb, empty);

        Dimension maxSize = new Dimension(20000, 5000);
        Dimension imageSize = new Dimension(1000, 2000);

        List<DownloadOption> options = ViewManager.getDownloadOptionsForImage(configuredOptions, imageSize, maxSize, "00000001.tif");
        assertEquals(2, options.size());

        DownloadOption masterOption = options.stream().filter(o -> o.getFormat().equalsIgnoreCase("tiff")).findFirst().orElse(null);
        assertNotNull(masterOption);
        assertEquals(DownloadOption.MAX, masterOption.getBoxSizeInPixel());

        DownloadOption thumbOption = options.stream().filter(o -> o.getFormat().equalsIgnoreCase("jpg")).findFirst().orElse(null);
        assertNotNull(thumbOption);
        assertEquals(new Dimension(1000 * 600 / 2000, 600), thumbOption.getBoxSizeInPixel());

    }

    /**
     * @verifies return non null result
     */
    @Test
    void setCurrentImageOrderString_shouldReturnNonNullResult()
            throws IndexUnreachableException, PresentationException, IDDOCNotFoundException, DAOException {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        {
            viewManager.setCurrentImageOrderString(null);
            assertEquals(1, viewManager.getCurrentImageOrder());
        }
        {
            viewManager.setCurrentImageOrderString("");
            assertEquals(1, viewManager.getCurrentImageOrder());
        }
        {
            viewManager.setCurrentImageOrderString("\"\"");
            assertEquals(1, viewManager.getCurrentImageOrder());
        }
        {
            viewManager.setCurrentImageOrderString("fgsdfgdf");
            assertEquals(1, viewManager.getCurrentImageOrder());
        }
        {
            viewManager.setCurrentImageOrderString("12");
            assertEquals(12, viewManager.getCurrentImageOrder());
        }
        {
            viewManager.setCurrentImageOrderString("5-8");
            assertEquals(5, viewManager.getCurrentImageOrder());
        }
        {
            viewManager.setCurrentImageOrderString("235674");
            assertEquals(viewManager.getPageLoader().getLastPageOrder(), viewManager.getCurrentImageOrder());
        }
        {
            viewManager.setCurrentImageOrderString("-8");
            assertEquals(viewManager.getPageLoader().getFirstPageOrder(), viewManager.getCurrentImageOrder());
        }
    }

    private static ViewManager createViewManager(String pi, String docstructType, String pageFilename, String mimeType)
            throws IndexUnreachableException, PresentationException {
        StructElement se = new StructElement("123");
        se.setDocStructType(docstructType);
        se.getMetadataFields().put(SolrConstants.PI_TOPSTRUCT, Collections.singletonList(pi));
        PhysicalElement page = Mockito.mock(PhysicalElement.class);
        Mockito.when(page.getFirstFileName()).thenReturn(pageFilename);
        if (URI.create(pageFilename).isAbsolute() || Path.of(pageFilename).isAbsolute()) {
            Mockito.when(page.getFilepath()).thenReturn(pageFilename);
        } else {
            Mockito.when(page.getFilepath()).thenReturn(pi + "/" + pageFilename);
        }
        Mockito.when(page.getMimeType()).thenReturn(mimeType);
        Mockito.when(page.getMediaType()).thenReturn(new MimeType(mimeType));
        Mockito.when(page.getImageType()).thenReturn(new ImageType(ImageFileFormat.getImageFileFormatFromMimeType(mimeType)));

        IPageLoader pageLoader = Mockito.mock(EagerPageLoader.class);
        Mockito.when(pageLoader.getPage(Mockito.anyInt())).thenReturn(page);

        return new ViewManager(se, pageLoader, se.getLuceneId(), null, null, new ImageDeliveryBean());
    }

    /**
     * @verifies get elements around page
     */
    @Test
    void getPageRangeAroundPage_shouldGetElementsAroundPage() throws IndexUnreachableException, PresentationException, DAOException {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        assertEquals(16, viewManager.getAllPages().size());
        assertEquals(1, viewManager.getFirstPageOrder());
        assertEquals(16, viewManager.getLastPageOrder());

        {
            List<Integer> pages = viewManager.getPageRangeAroundPage(3, 2, false);
            assertEquals(5, pages.size());
            assertEquals(1, pages.get(0).intValue());
            assertEquals(5, pages.get(4).intValue());
        }
        {
            List<Integer> pages = viewManager.getPageRangeAroundPage(1, 2, false);
            assertEquals(5, pages.size());
            assertEquals(1, pages.get(0).intValue());
            assertEquals(5, pages.get(4).intValue());
        }
        {
            List<Integer> pages = viewManager.getPageRangeAroundPage(3, 3, false);
            assertEquals(7, pages.size());
            assertEquals(1, pages.get(0).intValue());
            assertEquals(7, pages.get(6).intValue());
        }
        {
            List<Integer> pages = viewManager.getPageRangeAroundPage(16, 2, false);
            assertEquals(5, pages.size());
            assertEquals(12, pages.get(0).intValue());
            assertEquals(16, pages.get(4).intValue());
        }
        {
            List<Integer> pages = viewManager.getPageRangeAroundPage(15, 2, false);
            assertEquals(5, pages.size());
            assertEquals(12, pages.get(0).intValue());
            assertEquals(16, pages.get(4).intValue());
        }
        {
            List<Integer> pages = viewManager.getPageRangeAroundPage(10, 3, false);
            assertEquals(7, pages.size());
            assertEquals(7, pages.get(0).intValue());
            assertEquals(13, pages.get(6).intValue());
        }

        {
            List<Integer> pages = viewManager.getPageRangeAroundPage(1, 8, false);
            assertEquals(16, pages.size());
            assertEquals(1, pages.get(0).intValue());
            assertEquals(16, pages.get(15).intValue());
        }

        {
            List<Integer> pages = viewManager.getPageRangeAroundPage(1, 8, true);
            assertEquals(17, pages.size());
            assertEquals(1, pages.get(0).intValue());
            assertEquals(17, pages.get(16).intValue());
        }

    }

    /**
     * @verifies return non null result
     */
    @Test
    void getPdfDownloadLink_shouldReturnNonNullResult()
            throws IndexUnreachableException, PresentationException, DAOException, ViewerConfigurationException, URISyntaxException {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        String test = String.format("%srecords/%s/pdf/", DataManager.getInstance().getConfiguration().getIIIFApiUrl(), se.getPi());
        String link = viewManager.getPdfDownloadLink();
        assertEquals(test, link);
    }

    /**
     * @verifies append query params to url
     */
    @Test
    void getPdfDownloadLink_shouldAppendQueryParamsToUrl()
            throws IndexUnreachableException, PresentationException, DAOException, ViewerConfigurationException, URISyntaxException {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        String test = String.format("%srecords/%s/pdf/?%s=%s",
                DataManager.getInstance().getConfiguration().getIIIFApiUrl(), se.getPi(), "usePdfSource", "true");
        String link = viewManager.getPdfDownloadLink(List.of(List.of("usePdfSource", "true")));
        assertEquals(test, link);

        String test2 = String.format(test + "&%s=%s&%s=%s", "queryA", "a", "queryB", "b");
        String link2 = viewManager.getPdfDownloadLink(List.of(List.of("usePdfSource", "true"), List.of("queryA", "a"), List.of("queryB", "b")));
        assertEquals(test2, link2);
    }

    /**
     * @verifies return DFG viewer link using default source file URL when no custom field set
     */
    @Test
    void getLinkForDFGViewer_shouldReturnDFGViewerLinkUsingDefaultSourceFileURLWhenNoCustomFieldSet() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        Assertions.assertEquals("dfg-viewer_valuesourcefile_valuePPN517154005&set[image]=-1", viewManager.getLinkForDFGViewer());
    }

    /**
     * @see ViewManager#getLinkForDFGViewer()
     * @verifies return d f g viewer link using URL encoded m d 2 d f g v i e w e r URL field value
     */
    @Test
    void getLinkForDFGViewer_shouldReturnDFGViewerLinkUsingURLEncodedMD2DFGVIEWERURLFieldValue() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put("MD2_DFGVIEWERURL", Collections.singletonList("https://foo.bar/PPN517154004.xml"));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        Assertions.assertEquals("dfg-viewer_valuehttps%3A%2F%2Ffoo.bar%2FPPN517154004.xml&set[image]=-1", viewManager.getLinkForDFGViewer());
    }

    /**
     * @verifies return correct value
     */
    @Test
    void getExternalDownloadUrl_shouldReturnCorrectValue() throws Exception {
        String url = "https://example.com/download";
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put(SolrConstants.DOWNLOAD_URL_EXTERNAL, Collections.singletonList(url));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        Assertions.assertEquals(url, viewManager.getExternalDownloadUrl());
    }

    /**
     * @verifies set displayArchivesWidget to false if no ead node id exists
     */
    @Test
    void isDisplayArchivesWidget_shouldSetDisplayArchivesWidgetToFalseIfNoEadNodeIdExists() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        Assertions.assertFalse(viewManager.isDisplayArchivesWidget());
    }

    /**
     * @verifies set displayArchivesWidget to false if no archive node with id found in index
     */
    @Test
    void isDisplayArchivesWidget_shouldSetDisplayArchivesWidgetToFalseIfNoArchiveNodeWithIdFoundInIndex() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put(SolrConstants.EAD_NODE_ID, Collections.singletonList("EAD_123"));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        Assertions.assertEquals("EAD_123", viewManager.getArchiveEntryIdentifier());
        Assertions.assertFalse(viewManager.isDisplayArchivesWidget());
    }

    /**
     * @verifies set displayArchivesWidget to true if both id and archive node exist
     */
    @Test
    void isDisplayArchivesWidget_shouldSetDisplayArchivesWidgetToTrueIfBothIdAndArchiveNodeExist() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put(SolrConstants.EAD_NODE_ID, Collections.singletonList("A91x16199082136154120181205135958491"));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        Assertions.assertEquals("A91x16199082136154120181205135958491", viewManager.getArchiveEntryIdentifier());
        Assertions.assertTrue(viewManager.isDisplayArchivesWidget());
    }

    /**
     * @verifies return locked status if locked most restrictive status found
     */
    @Test
    void getCopyrightIndicatorStatusName_shouldReturnLockedStatusIfLockedMostRestrictiveStatusFound() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put("MD_ACCESSCONDITION", Arrays.asList("Freier Zugang", "Eingeschränker Zugang", "Gesperrter Zugang"));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        Assertions.assertEquals(Status.LOCKED.name(), viewManager.getCopyrightIndicatorStatusName());
    }

    /**
     * @verifies return partial status if partial most restrictive status found
     */
    @Test
    void getCopyrightIndicatorStatusName_shouldReturnPartialStatusIfPartialMostRestrictiveStatusFound() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put("MD_ACCESSCONDITION", Arrays.asList("Freier Zugang", "Eingeschränker Zugang"));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        Assertions.assertEquals(Status.PARTIAL.name(), viewManager.getCopyrightIndicatorStatusName());
    }

    /**
     * @verifies return open status if no restrictive statuses found
     */
    @Test
    void getCopyrightIndicatorStatusName_shouldReturnOpenStatusIfNoRestrictiveStatusesFound() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put("MD_ACCESSCONDITION", Arrays.asList("Freier Zugang"));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        Assertions.assertEquals(Status.OPEN.name(), viewManager.getCopyrightIndicatorStatusName());
    }

    /**
     * @verifies return correct statuses
     */
    @Test
    void getCopyrightIndicatorStatuses_shouldReturnCorrectStatuses() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put("MD_ACCESSCONDITION", Arrays.asList("Eingeschränker Zugang", "Gesperrter Zugang"));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        List<CopyrightIndicatorStatus> result = viewManager.getCopyrightIndicatorStatuses();
        assertEquals(2, result.size());
    }

    /**
     * @verifies return locked status if no statuses found
     */
    @Test
    void getCopyrightIndicatorStatuses_shouldReturnLockedStatusIfNoStatusesFound() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        List<CopyrightIndicatorStatus> result = viewManager.getCopyrightIndicatorStatuses();
        assertEquals(1, result.size());
        assertEquals(Status.LOCKED, result.get(0).getStatus());
    }

    /**
     * @verifies return correct license
     */
    @Test
    void getCopyrightIndicatorLicense_shouldReturnCorrectLicense() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        se.metadataFields.put("MD_ACCESSCONDITIONCOPYRIGHT", Arrays.asList("VGWORT"));
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        CopyrightIndicatorLicense license = viewManager.getCopyrightIndicatorLicense();
        assertNotNull(license);
        assertEquals("COPYRIGHT_DESCRIPTION_VGWORT", license.getDescription());
    }

    /**
     * @verifies return default license if no licenses found
     */
    @Test
    void getCopyrightIndicatorLicense_shouldReturnDefaultLicenseIfNoLicensesFound() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        CopyrightIndicatorLicense license = viewManager.getCopyrightIndicatorLicense();
        assertNotNull(license);
        assertEquals("", license.getDescription());
    }

    /**
     * @verifies return true for given input
     */
    @Test
    void getLinkToDownloadFile_shouldReturnTrueForGivenInput() throws IndexUnreachableException, PresentationException, DAOException {
        String filename = "INN 2_Gutenzell.pdf";
        String filenameEncoded = "INN%202_Gutenzell.pdf";

        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        LabeledLink link = viewManager.getLinkToDownloadFile(filename);
        assertTrue(link.getUrl().endsWith(filenameEncoded));

    }

    /**
     * @see ViewManager#getLinkToDownloadFile(String)
     * @verifies encode file name as single path segment
     */
    @Test
    void getLinkToDownloadFile_shouldEncodeFileNameAsSinglePathSegment() throws IndexUnreachableException, PresentationException, DAOException {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());

        LabeledLink link = viewManager.getLinkToDownloadFile("a+b 50%/ü.pdf");
        assertTrue(link.getUrl().endsWith("/source/a%2Bb%2050%25%2F%C3%BC.pdf"), link.getUrl());
        assertEquals("a+b 50%/ü.pdf", link.getName());
    }

    /**
     * @verifies return empty JSON if current page is null
     */
    @Test
    void getImageInfosAsJson_shouldReturnEmptyJsonIfCurrentPageIsNull() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        // pageLoader returns empty Optional for any order → getCurrentPage() returns null
        IPageLoader pageLoader = Mockito.mock(IPageLoader.class);
        Mockito.when(pageLoader.getPage(Mockito.anyInt())).thenReturn(null);
        ViewManager viewManager = new ViewManager(se, pageLoader, se.getLuceneId(), null, null, new ImageDeliveryBean());
        // currentImageOrder defaults to -1, so getCurrentPage() == null
        String result = viewManager.getImageInfosAsJson(PageType.viewImage);
        Assertions.assertNotNull(result);
        Assertions.assertEquals("{}", result);
    }

    /**
     * @verifies update cite links on page change
     */
    @Test
    void getSidebarWidgetUsageCitationLinksForLevel_shouldUpdateCiteLinksOnPageChange()
            throws IndexUnreachableException, PresentationException, DAOException, IDDOCNotFoundException {
        String linkPattern = "https://nbn-resolving.org/{value}/fragment/page={page}";
        String linkValue = "http://resolver.sub.uni-goettingen.de/purl?PPN517154005";
        int page1 = 10;
        int page2 = 15;
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        viewManager.setCurrentImageOrder(page1);
        List<CitationLink> citeLinks = viewManager.getSidebarWidgetUsageCitationLinksForLevel(CitationLinkLevel.IMAGE.name());
        Assertions.assertFalse(citeLinks.isEmpty());
        CitationLink link = citeLinks.stream().filter(l -> l.getLabel().equals("LINK")).findAny().orElse(null);
        Assertions.assertNotNull(link);
        Assertions.assertEquals(linkPattern.replace("{value}", linkValue).replace("{page}", Integer.toString(page1)), link.getValue());

        viewManager.setCurrentImageOrder(page2);
        citeLinks = viewManager.getSidebarWidgetUsageCitationLinksForLevel(CitationLinkLevel.IMAGE.name());
        Assertions.assertFalse(citeLinks.isEmpty());
        link = citeLinks.stream().filter(l -> l.getLabel().equals("LINK")).findAny().orElse(null);
        Assertions.assertNotNull(link);
        Assertions.assertEquals(linkPattern.replace("{value}", linkValue).replace("{page}", Integer.toString(page2)), link.getValue());
    }

    /**
     * @see ViewManager#getMasterImageUrl(Scale, PhysicalElement)
     * @verifies request the footer without watermark parameters
     */
    @Test
    void getMasterImageUrl_shouldRequestTheFooterWithoutWatermarkParameters() throws Exception {
        StructElement se = new StructElement("test_watermark_encoding");
        se.getMetadataFields().put(SolrConstants.PI_TOPSTRUCT, Collections.singletonList("TEST_PI"));

        WatermarkHandler watermarkHandler = Mockito.mock(WatermarkHandler.class);
        Mockito.when(watermarkHandler.getWatermarkTextIfExists(Mockito.any(PhysicalElement.class))).thenReturn(Optional.of("Text"));
        Mockito.when(watermarkHandler.getFooterIdIfExists(Mockito.any(StructElement.class)))
                .thenReturn(Optional.of("Universitätsbibliothek Stuttgart"));

        ThumbnailHandler thumbsHandler = Mockito.mock(ThumbnailHandler.class);
        Mockito.when(thumbsHandler.getFullImageUrl(Mockito.any(), Mockito.any(), Mockito.anyString()))
                .thenReturn("https://example.com/api/v1/records/TEST_PI/files/images/test.tif/full/max/0/default.tif");

        ImageDeliveryBean imageDeliveryBean = Mockito.mock(ImageDeliveryBean.class);
        Mockito.when(imageDeliveryBean.getThumbs()).thenReturn(thumbsHandler);
        Mockito.when(imageDeliveryBean.getFooter()).thenReturn(watermarkHandler);

        PhysicalElement page = Mockito.mock(PhysicalElement.class);
        ViewManager viewManager = new ViewManager(se, null, se.getLuceneId(), null, null, imageDeliveryBean);

        String url = viewManager.getMasterImageUrl(Scale.MAX, page);

        // The test configuration has a footer for the default page type
        Assertions.assertEquals("https://example.com/api/v1/records/TEST_PI/files/images/test.tif/full/max/0/default.tif?footer=true", url);
        Assertions.assertDoesNotThrow(() -> new URI(url));
    }

    /**
     * @verifies return empty string if current page is null
     */
    @Test
    void getTeiUrl_shouldReturnEmptyStringIfCurrentPageIsNull() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        // currentImageOrder defaults to -1, so getCurrentPage() returns null
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        Assertions.assertEquals("", viewManager.getTeiUrl());
    }

    /**
     * @verifies return empty string if current page is null
     */
    @Test
    void getFulltextUrl_shouldReturnEmptyStringIfCurrentPageIsNull() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        // currentImageOrder defaults to -1, so getCurrentPage() returns null
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        Assertions.assertEquals("", viewManager.getFulltextUrl());
    }

    /**
     * @see ViewManager#isFilesOnly()
     * @verifies return true if mimeType is application
     */
    @Test
    void isFilesOnly_shouldReturnTrueIfMimeTypeIsApplication() throws Exception {
        // Verify that isFilesOnly returns true when the ViewManager's mimeType is "application"
        StructElement se = new StructElement("123");
        IPageLoader pageLoader = Mockito.mock(EagerPageLoader.class);
        ViewManager viewManager = new ViewManager(se, pageLoader, se.getLuceneId(), null, "application", null);
        Assertions.assertTrue(viewManager.isFilesOnly());
    }

    /**
     * @see ViewManager#isFilesOnly()
     * @verifies return false if mimeType is not application
     */
    @Test
    void isFilesOnly_shouldReturnFalseIfMimeTypeIsNotApplication() throws Exception {
        // Verify that isFilesOnly returns false when the ViewManager's mimeType is not "application"
        StructElement se = new StructElement("123");
        IPageLoader pageLoader = Mockito.mock(EagerPageLoader.class);
        ViewManager viewManager = new ViewManager(se, pageLoader, se.getLuceneId(), null, "image", null);
        Assertions.assertFalse(viewManager.isFilesOnly());
    }

    /**
     * @verifies return true for application mime type
     */
    @Test
    void isFilesOnly_shouldReturnTrueForApplicationMimeType() throws Exception {
        StructElement se = new StructElement("123");
        IPageLoader pageLoader = Mockito.mock(EagerPageLoader.class);
        ViewManager viewManager = new ViewManager(se, pageLoader, se.getLuceneId(), null, "application", null);
        Assertions.assertTrue(viewManager.isFilesOnly());
    }

    /**
     * @verifies return false for image mime type
     */
    @Test
    void isFilesOnly_shouldReturnFalseForImageMimeType() throws Exception {
        StructElement se = new StructElement("123");
        IPageLoader pageLoader = Mockito.mock(EagerPageLoader.class);
        ViewManager viewManager = new ViewManager(se, pageLoader, se.getLuceneId(), null, "image/tiff", null);
        Assertions.assertFalse(viewManager.isFilesOnly());
    }

    /**
     * @verifies return empty map if lean page loader returns null
     */
    @Test
    void getMimeTypesForLoadedPages_shouldReturnEmptyMapIfLeanPageLoaderReturnsNull() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        // Mock a LeanPageLoader that returns null (simulates out-of-range pageOrder or failed page load)
        IPageLoader pageLoader = Mockito.mock(LeanPageLoader.class);
        Mockito.when(pageLoader.getPage(Mockito.anyInt())).thenReturn(null);
        ViewManager viewManager = new ViewManager(se, pageLoader, se.getLuceneId(), null, null, null);

        Map<Integer, String> result = viewManager.getMimeTypesForLoadedPages();
        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.isEmpty());
    }

    /**
     * Verifies that the SEQUENCE navigation branch of {@link ViewManager#getImageInfos(PageType)} batch-prefetches and seeds the five per-page
     * privileges on every {@link PhysicalElement}. The open-access kleiuniv fixture must come back granted for every page after the call.
     *
     * @see ViewManager#getImageInfos(io.goobi.viewer.model.viewer.PageType)
     * @verifies seed all five privileges on all pages in sequence mode
     */
    @Test
    void getImageInfos_shouldSeedAllFivePrivilegesOnAllPagesInSequenceMode() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        viewManager.setPageNavigation(PageNavigation.SEQUENCE);

        // Directly verify the batch path is invoked in SEQUENCE mode. Without this MockedStatic
        // probe, the post-call assertions would pass even without the production change, because
        // PhysicalElement.getAccessPermission has a lazy fallback that populates the map on a
        // miss — green assertions alone cannot distinguish "seeded" from "lazily resolved".
        try (MockedStatic<AccessConditionUtils> acu =
                Mockito.mockStatic(AccessConditionUtils.class, Mockito.CALLS_REAL_METHODS)) {
            viewManager.getImageInfos(PageType.viewObject);
            acu.verify(() -> AccessConditionUtils.fetchPagePermissions(anyString(), any()), times(1));
        }

        List<PhysicalElement> pages = viewManager.getAllPages();
        assertFalse(pages.isEmpty(), "fixture must supply at least one page");
        for (PhysicalElement page : pages) {
            // Every privilege must be accessible; the batch prefetch must have either seeded
            // the value or left the PhysicalElement in a state where the fallback still resolves.
            assertNotNull(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES));
            assertNotNull(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
            assertNotNull(page.getAccessPermission(IPrivilegeHolder.PRIV_ZOOM_IMAGES));
            assertNotNull(page.getAccessPermission(IPrivilegeHolder.PRIV_DOWNLOAD_IMAGES));
            assertNotNull(page.getAccessPermission(IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF));
            assertTrue(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES).isGranted(),
                    "open-access fixture must be granted for page " + page.getOrder());
        }
    }

    /**
     * Verifies that SINGLE page navigation does NOT trigger the batch-prefetch path. Guards against an accidental prefetch in single-page mode, where
     * it would be wasted work.
     *
     * @see ViewManager#getImageInfos(io.goobi.viewer.model.viewer.PageType)
     * @verifies not batch prefetch in single page mode
     */
    @Test
    void getImageInfos_shouldNotBatchPrefetchInSinglePageMode() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        Assertions.assertNotNull(se);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
        viewManager.setPageNavigation(PageNavigation.SINGLE);

        try (MockedStatic<AccessConditionUtils> acu =
                Mockito.mockStatic(AccessConditionUtils.class, Mockito.CALLS_REAL_METHODS)) {
            viewManager.getImageInfos(PageType.viewObject);
            acu.verify(() -> AccessConditionUtils.fetchPagePermissions(anyString(), any()), times(0));
        }
    }

    /**
     * Non-regression: a record with restrictive access conditions must still come back as denied after the batch prefetch. Guards against the risk
     * that the batch query (page-scoped, no per-file filter) silently grants access where the per-file path would deny it.
     *
     * @see ViewManager#getImageInfos(io.goobi.viewer.model.viewer.PageType)
     * @verifies preserve denied decision for restricted record in sequence mode
     */
    @Test
    void getImageInfos_shouldPreserveDeniedDecisionForRestrictedRecordInSequenceMode() throws Exception {
        String restrictedIddoc = DataManager.getInstance().getSearchIndex().getIddocFromIdentifier(MediaTestRecords.GROUP_VOLUME_RESTRICTED_PI);
        assertNotNull(restrictedIddoc, "restricted fixture must exist in the test index");

        try {
            AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
            // Disable the localhost full-access shortcut; otherwise the fallback would grant access
            // from the loopback IP regardless of any license rule.
            AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
            Assertions.assertFalse(DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());

            StructElement se = new StructElement(restrictedIddoc);
            Assertions.assertNotNull(se);
            ViewManager viewManager =
                    new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, new ImageDeliveryBean());
            viewManager.setPageNavigation(PageNavigation.SEQUENCE);

            viewManager.getImageInfos(PageType.viewObject);

            List<PhysicalElement> pages = viewManager.getAllPages();
            assertFalse(pages.isEmpty(), "restricted fixture must have pages in the test index");
            for (PhysicalElement page : pages) {
                AccessPermission imagePerm = page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES);
                assertNotNull(imagePerm, "prefetch must seed every page, even restricted ones");
                assertFalse(imagePerm.isGranted(),
                        "restricted fixture must stay denied for page " + page.getOrder());
            }

            // Positive control: pages of an open record are granted under the same scenario
            String openIddoc = DataManager.getInstance().getSearchIndex().getIddocFromIdentifier(MediaTestRecords.GROUP_VOLUME_OPEN_PI);
            assertNotNull(openIddoc);
            StructElement openElement = new StructElement(openIddoc);
            ViewManager openManager =
                    new ViewManager(openElement, AbstractPageLoader.create(openElement), openElement.getLuceneId(), null, null,
                            new ImageDeliveryBean());
            openManager.setPageNavigation(PageNavigation.SEQUENCE);
            openManager.getImageInfos(PageType.viewObject);
            assertFalse(openManager.getAllPages().isEmpty());
            for (PhysicalElement page : openManager.getAllPages()) {
                assertTrue(page.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_IMAGES).isGranted(),
                        "open record must be granted for page " + page.getOrder());
            }
        } finally {
            AccessScenarios.reset();
        }
    }

    // -----------------------------------------------------------------------
    // getContainedStructElements
    // -----------------------------------------------------------------------

    /**
     * In SEQUENCE mode the implementation issues at most two Solr queries regardless of how many pages the record has: one for the SHAPE documents
     * and, only when shapes exist, one for the owning DOCSTRCT documents. The old THUMBPAGENO-based per-page path must never be taken.
     *
     * @verifies issue at most two search calls in sequence mode
     */
    @Test
    void getContainedStructElements_shouldIssueAtMostTwoSearchCallsInSequenceMode() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        viewManager.setPageNavigation(PageNavigation.SEQUENCE);

        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        viewManager.getContainedStructElements();

        // At most 2 top-level search calls (SHAPE query + optional DOCSTRCT query).
        Mockito.verify(spy, Mockito.atMost(2)).search(Mockito.anyString(), Mockito.any(), Mockito.any());
        // The old per-page THUMBPAGENO path must not be used.
        Mockito.verify(spy, Mockito.never()).search(Mockito.contains(SolrConstants.THUMBPAGENO), Mockito.any(), Mockito.any());
    }

    /**
     * The first SEQUENCE-mode call seeds every page's cache. A subsequent call must not issue any additional Solr queries — all results are served
     * from the per-page cache.
     *
     * @verifies not issue additional solr queries on second call in sequence mode
     */
    @Test
    void getContainedStructElements_shouldNotIssueAdditionalSolrQueriesOnSecondCallInSequenceMode() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        viewManager.setPageNavigation(PageNavigation.SEQUENCE);

        // Prime the caches on the first call (real Solr, no spy yet).
        viewManager.getContainedStructElements();

        // Now install the spy and call again — zero new queries expected.
        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        viewManager.getContainedStructElements();

        Mockito.verify(spy, Mockito.never()).search(Mockito.anyString(), Mockito.any(), Mockito.any());
    }

    /**
     * In SINGLE mode the batch-prefetch path must not be taken. Instead the existing per-page THUMBPAGENO query is issued for the current page.
     *
     * @verifies not use batch query in single mode
     */
    @Test
    void getContainedStructElements_shouldNotUseBatchQueryInSingleMode() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        viewManager.setPageNavigation(PageNavigation.SINGLE);
        viewManager.setCurrentImageOrder(1);

        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        viewManager.getContainedStructElements();

        // No batch SHAPE query.
        Mockito.verify(spy, Mockito.never()).search(Mockito.contains("METADATATYPE:SHAPE"), Mockito.any(), Mockito.any());
        // Per-page THUMBPAGENO query is used instead.
        Mockito.verify(spy, Mockito.atLeastOnce()).search(Mockito.contains(SolrConstants.THUMBPAGENO), Mockito.any(), Mockito.any());
    }

    /**
     * In DOUBLE mode, like SINGLE, the per-page THUMBPAGENO path is used and the batch SHAPE query must not be issued.
     *
     * @verifies not use batch query in double mode
     */
    @Test
    void getContainedStructElements_shouldNotUseBatchQueryInDoubleMode() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        viewManager.setPageNavigation(PageNavigation.DOUBLE);
        viewManager.setCurrentImageOrder(1);

        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        viewManager.getContainedStructElements();

        Mockito.verify(spy, Mockito.never()).search(Mockito.contains("METADATATYPE:SHAPE"), Mockito.any(), Mockito.any());
        Mockito.verify(spy, Mockito.atLeastOnce()).search(Mockito.contains(SolrConstants.THUMBPAGENO), Mockito.any(), Mockito.any());
    }

    /**
     * @see ViewManager#resolveCalendarDocStructType(StructElement,StructElement)
     * @verifies return anchor docstruct type when anchor struct element is given
     */
    @Test
    void resolveCalendarDocStructType_shouldReturnAnchorDocstructTypeWhenAnchorStructElementIsGiven() throws Exception {
        StructElement top = Mockito.mock(StructElement.class);
        Mockito.when(top.getDocStructType()).thenReturn("issue");
        StructElement anchor = Mockito.mock(StructElement.class);
        Mockito.when(anchor.getDocStructType()).thenReturn("newspaper");

        Assertions.assertEquals("newspaper", ViewManager.resolveCalendarDocStructType(top, anchor));
    }

    /**
     * @see ViewManager#resolveCalendarDocStructType(StructElement,StructElement)
     * @verifies return group docstruct type for group members without anchor
     */
    @Test
    void resolveCalendarDocStructType_shouldReturnGroupDocstructTypeForGroupMembersWithoutAnchor() throws Exception {
        StructElement top = Mockito.mock(StructElement.class);
        Mockito.when(top.getDocStructType()).thenReturn("issue");
        Mockito.when(top.isGroupMember()).thenReturn(true);
        Mockito.when(top.getGroupMemberships()).thenReturn(Collections.singletonMap("GROUPID_NEWSPAPER", "301877785"));
        Mockito.when(top.getGroupDocStructType("301877785")).thenReturn("newspaper");

        Assertions.assertEquals("newspaper", ViewManager.resolveCalendarDocStructType(top, null));
    }

    /**
     * @see ViewManager#resolveCalendarDocStructType(StructElement,StructElement)
     * @verifies return own docstruct type if group record cannot be resolved
     */
    @Test
    void resolveCalendarDocStructType_shouldReturnOwnDocstructTypeIfGroupRecordCannotBeResolved() throws Exception {
        StructElement top = Mockito.mock(StructElement.class);
        Mockito.when(top.getDocStructType()).thenReturn("issue");
        Mockito.when(top.isGroupMember()).thenReturn(true);
        Mockito.when(top.getGroupMemberships()).thenReturn(Collections.singletonMap("GROUPID_NEWSPAPER", "301877785"));
        Mockito.when(top.getGroupDocStructType("301877785")).thenReturn(null);

        Assertions.assertEquals("issue", ViewManager.resolveCalendarDocStructType(top, null));
    }

    /**
     * @see ViewManager#resolveCalendarDocStructType(StructElement,StructElement)
     * @verifies return own docstruct type for group records themselves
     */
    @Test
    void resolveCalendarDocStructType_shouldReturnOwnDocstructTypeForGroupRecordsThemselves() throws Exception {
        StructElement top = Mockito.mock(StructElement.class);
        Mockito.when(top.getDocStructType()).thenReturn("newspaper");
        Mockito.when(top.isGroup()).thenReturn(true);

        Assertions.assertEquals("newspaper", ViewManager.resolveCalendarDocStructType(top, null));
        Mockito.verify(top, Mockito.never()).getGroupDocStructType(Mockito.anyString());
    }


    private static ViewManager createViewManagerForGroupMember() throws Exception {
        SolrDocument doc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc("+GROUPID_CONVOLUTE:287831965_F75a +ISWORK:true", null);
        Assertions.assertNotNull(doc, "test index must contain a member of group 287831965_F75a");
        StructElement se = new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
        return new ViewManager(se, null, se.getLuceneId(), null, null, null);
    }

    /**
     * @see ViewManager#getGroupToc(String)
     * @verifies return toc of group for member
     */
    @Test
    void getGroupToc_shouldReturnTocOfGroupForMember() throws Exception {
        ViewManager viewManager = createViewManagerForGroupMember();
        TOC toc = viewManager.getGroupToc("GROUPID_CONVOLUTE");
        Assertions.assertNotNull(toc);
        List<TOCElement> elements = toc.getTocElements();
        Assertions.assertFalse(elements.isEmpty());
        Assertions.assertEquals("287831965_F75a", elements.get(0).getTopStructPi());
        String memberPi = viewManager.getPi();
        Assertions.assertTrue(elements.stream().anyMatch(e -> memberPi.equals(e.getTopStructPi())),
                "current record must be listed among the group members");
        // The record's own TOC is not affected
        Assertions.assertNotSame(toc, viewManager.getToc());
    }

    /**
     * @see ViewManager#getGroupToc(String)
     * @verifies return null if record is no member
     */
    @Test
    void getGroupToc_shouldReturnNullIfRecordIsNoMember() throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, null, se.getLuceneId(), null, null, null);
        Assertions.assertNull(viewManager.getGroupToc("GROUPID_CONVOLUTE"));
        Assertions.assertNull(viewManager.getGroupToc(null));
    }

    /**
     * @see ViewManager#getGroupToc(String)
     * @verifies return cached toc
     */
    @Test
    void getGroupToc_shouldReturnCachedToc() throws Exception {
        ViewManager viewManager = createViewManagerForGroupMember();
        Assertions.assertSame(viewManager.getGroupToc("GROUPID_CONVOLUTE"), viewManager.getGroupToc("GROUPID_CONVOLUTE"));
    }

    private static ViewManager viewManagerWithNeighbours(Optional<String> left, Optional<String> right) throws Exception {
        StructElement se = new StructElement(iddocKleiuniv);
        ViewManager viewManager = new ViewManager(se, AbstractPageLoader.create(se), se.getLuceneId(), null, null, null);
        Field field = ViewManager.class.getDeclaredField("archiveTreeNeighbours");
        field.setAccessible(true);
        field.set(viewManager, Pair.of(left, right));
        return viewManager;
    }

    /**
     * @see ViewManager#getArchiveTreeNeighbourLeft()
     * @verifies return null when no neighbour exists
     */
    @Test
    void getArchiveTreeNeighbourLeft_shouldReturnNullWhenNoNeighbourExists() throws Exception {
        Assertions.assertNull(viewManagerWithNeighbours(Optional.empty(), Optional.empty()).getArchiveTreeNeighbourLeft());
    }

    /**
     * @see ViewManager#getArchiveTreeNeighbourLeft()
     * @verifies return neighbour PI when present
     */
    @Test
    void getArchiveTreeNeighbourLeft_shouldReturnNeighbourPIWhenPresent() throws Exception {
        assertEquals("PI1", viewManagerWithNeighbours(Optional.of("PI1"), Optional.empty()).getArchiveTreeNeighbourLeft());
    }

    /**
     * @see ViewManager#getArchiveTreeNeighbourLeft()
     * @verifies return null when neighbour is blank
     */
    @Test
    void getArchiveTreeNeighbourLeft_shouldReturnNullWhenNeighbourIsBlank() throws Exception {
        Assertions.assertNull(viewManagerWithNeighbours(Optional.of(" "), Optional.empty()).getArchiveTreeNeighbourLeft());
    }

    /**
     * @see ViewManager#getArchiveTreeNeighbourRight()
     * @verifies return null when no neighbour exists
     */
    @Test
    void getArchiveTreeNeighbourRight_shouldReturnNullWhenNoNeighbourExists() throws Exception {
        Assertions.assertNull(viewManagerWithNeighbours(Optional.empty(), Optional.empty()).getArchiveTreeNeighbourRight());
    }

    /**
     * @see ViewManager#getArchiveTreeNeighbourRight()
     * @verifies return neighbour PI when present
     */
    @Test
    void getArchiveTreeNeighbourRight_shouldReturnNeighbourPIWhenPresent() throws Exception {
        assertEquals("PI2", viewManagerWithNeighbours(Optional.empty(), Optional.of("PI2")).getArchiveTreeNeighbourRight());
    }

    /**
     * @see ViewManager#getArchiveTreeNeighbourRight()
     * @verifies return null when neighbour is blank
     */
    @Test
    void getArchiveTreeNeighbourRight_shouldReturnNullWhenNeighbourIsBlank() throws Exception {
        Assertions.assertNull(viewManagerWithNeighbours(Optional.empty(), Optional.of("")).getArchiveTreeNeighbourRight());
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies grant if every page is granted
     */
    @Test
    void resolveGrantedPagePdf_shouldGrantIfEveryPageIsGranted() throws Exception {
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        ResolvedMediaFile resolved = pagePdf(AccessPermission.granted());
        Mockito.when(resolver.resolve(any())).thenReturn(resolved);
        assertEquals(Optional.of(resolved), ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("00000001.tif", "00000002.tif"), resolver,
                anonymousRequest()));
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies deny if a page is denied
     */
    @Test
    void resolveGrantedPagePdf_shouldDenyIfAPageIsDenied() throws Exception {
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(any())).thenReturn(pagePdf(AccessPermission.denied()));
        assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("00000001.tif", "00000002.tif"), resolver, anonymousRequest())
                .isEmpty());
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies deny unknown or invalid file names
     */
    @Test
    void resolveGrantedPagePdf_shouldDenyUnknownOrInvalidFileNames() throws Exception {
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"));
        assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("fehlt.tif"), resolver, anonymousRequest()).isEmpty());
        Mockito.reset(resolver);
        Mockito.when(resolver.resolve(any())).thenThrow(new InvalidMediaFileNameException("invalid"));
        assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("../x.tif"), resolver, anonymousRequest()).isEmpty());
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies deny empty page range
     */
    @Test
    void resolveGrantedPagePdf_shouldDenyEmptyPageRange() throws Exception {
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(any())).thenReturn(pagePdf(AccessPermission.granted()));
        assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of(), resolver, anonymousRequest()).isEmpty());
        Mockito.verifyNoInteractions(resolver);
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies deny without request
     */
    @Test
    void resolveGrantedPagePdf_shouldDenyWithoutRequest() throws Exception {
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(any())).thenReturn(pagePdf(AccessPermission.granted()));
        assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("00000001.tif"), resolver, null).isEmpty());
        Mockito.verifyNoInteractions(resolver);
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies deny without required download ticket
     */
    @Test
    void resolveGrantedPagePdf_shouldDenyWithoutRequiredDownloadTicket() throws Exception {
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(any())).thenReturn(pagePdf(AccessPermission.granted().setDownloadTicketRequired(true)));
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttributeNames()).thenReturn(Collections.emptyEnumeration());
        HttpServletRequest request = anonymousRequest();
        Mockito.when(request.getSession(false)).thenReturn(session);
        assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("00000001.tif"), resolver, request).isEmpty());

        Mockito.when(session.getAttribute(IPrivilegeHolder.PREFIX_TICKET + PI_KLEIUNIV)).thenReturn(true);
        assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("00000001.tif"), resolver, request).isPresent());
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies pass encoded file names joined with dollar
     */
    @Test
    void resolveGrantedPagePdf_shouldPassEncodedFileNamesJoinedWithDollar() throws Exception {
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(any())).thenReturn(pagePdf(AccessPermission.granted()));
        ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("seite 01.jpg", "a&b_10.jpg", "03+04.jpg"), resolver, anonymousRequest());
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);
        Mockito.verify(resolver).resolve(captor.capture());
        assertEquals(PI_KLEIUNIV, captor.getValue().pi());
        assertEquals(MediaFileKind.PAGE_PDF, captor.getValue().kind());
        assertEquals("seite+01.jpg$a%26b_10.jpg$03%2B04.jpg", captor.getValue().rawParam());
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies decide with the licenses of the record
     */
    @Test
    void resolveGrantedPagePdf_shouldDecideWithTheLicensesOfTheRecord() throws Exception {
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
        Optional<ResolvedMediaFile> open = ViewManager.resolveGrantedPagePdf(MediaTestRecords.OPEN_PI,
                List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_COMMA), new MediaFileResolver(), anonymousRequest());
        assertTrue(open.isPresent());
        assertEquals(List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_COMMA), open.get().indexedNames());
        assertTrue(ViewManager.resolveGrantedPagePdf(MediaTestRecords.RESTRICTED_PI, MediaTestRecords.RESTRICTED_PAGE_NAMES,
                new MediaFileResolver(), anonymousRequest()).isEmpty());
        assertTrue(ViewManager.resolveGrantedPagePdf(MediaTestRecords.OPEN_PI, List.of(MediaTestRecords.NAME_SPACE, "fehlt_99.jpg"),
                new MediaFileResolver(), anonymousRequest()).isEmpty());
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies deny if pdf api is disabled
     */
    @Test
    void resolveGrantedPagePdf_shouldDenyIfPdfApiIsDisabled() throws Exception {
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(true).when(config).isPdfApiDisabled();
        DataManager.getInstance().injectConfiguration(config);
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(any())).thenReturn(pagePdf(AccessPermission.granted()));
        assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("00000001.tif"), resolver, anonymousRequest()).isEmpty());
        Mockito.verifyNoInteractions(resolver);
    }

    /**
     * @see ViewManager#resolveGrantedPagePdf(String, List, MediaFileResolver, HttpServletRequest)
     * @verifies deny if pdf download quota is exhausted
     */
    @Test
    void resolveGrantedPagePdf_shouldDenyIfPdfDownloadQuotaIsExhausted() throws Exception {
        MediaFileResolver resolver = Mockito.mock(MediaFileResolver.class);
        Mockito.when(resolver.resolve(any())).thenReturn(pagePdf(AccessPermission.granted()));
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttributeNames()).thenReturn(Collections.emptyEnumeration());
        HttpServletRequest request = anonymousRequest();
        Mockito.when(request.getSession(false)).thenReturn(session);
        try (MockedStatic<AccessConditionUtils> utils = Mockito.mockStatic(AccessConditionUtils.class, Mockito.CALLS_REAL_METHODS)) {
            utils.when(() -> AccessConditionUtils.getPdfDownloadQuotaForRecord(PI_KLEIUNIV)).thenReturn(0);
            assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("00000001.tif"), resolver, request).isEmpty());

            // A page that already counts towards the quota of the session is delivered again
            Map<String, Set<String>> quota = new HashMap<>(Map.of(PI_KLEIUNIV, new HashSet<>(Set.of("00000001.tif"))));
            Mockito.when(session.getAttribute("pdf_quota")).thenReturn(quota);
            assertTrue(ViewManager.resolveGrantedPagePdf(PI_KLEIUNIV, List.of("00000001.tif"), resolver, request).isPresent());
        }
    }

    /**
     * @see ViewManager#pagePdfRequest(ResolvedMediaFile, Map)
     * @verifies render exactly the resolved pages in their order
     */
    @Test
    void pagePdfRequest_shouldRenderExactlyTheResolvedPagesInTheirOrder(@TempDir Path folder) throws Exception {
        // Sorted by name, the folder reads 1.tif, 10.tif, 1a.tif, 2.tif: 10.tif sorts between the selected pages, 1a.tif is not indexed
        for (String name : List.of("1.tif", "10.tif", "1a.tif", "2.tif")) {
            Files.writeString(folder.resolve(name), "x");
        }
        List<Path> pages = List.of(folder.resolve("2.tif"), folder.resolve("1.tif"));
        SinglePdfRequest request = ViewManager.pagePdfRequest(resolvedPages(pages), Map.of("imageSource", folder.toString()));
        assertEquals(List.of(pages.get(0).toUri(), pages.get(1).toUri()), imageUris(request));
    }

    /**
     * @see ViewManager#pagePdfRequest(ResolvedMediaFile, Map)
     * @verifies hand over paths with percent hash plus and dollar sign unchanged
     */
    @Test
    void pagePdfRequest_shouldHandOverPathsWithPercentHashPlusAndDollarSignUnchanged(@TempDir Path tempDir) throws Exception {
        Path folder = Files.createDirectories(tempDir.resolve("PPN$1"));
        List<Path> pages = List.of(folder.resolve("seite%2001.tif"), folder.resolve("a#b.tif"), folder.resolve("03+04 11.tif"),
                folder.resolve("a$b.tif"), folder.resolve("seite%2001.tif"));
        for (Path page : pages) {
            Files.writeString(page, "x");
        }
        SinglePdfRequest request = ViewManager.pagePdfRequest(resolvedPages(pages), Map.of());
        assertEquals(pages.stream().map(Path::toUri).toList(), imageUris(request));
    }

    /**
     * @see ViewManager#writePdf(ViewManager.PdfWriter, java.io.OutputStream)
     * @verifies close output when writing fails
     */
    @Test
    void writePdf_shouldCloseOutputWhenWritingFails() throws Exception {
        PipedInputStream in = new PipedInputStream();
        PipedOutputStream out = new PipedOutputStream(in);
        Thread writer = new Thread(() -> ViewManager.writePdf(target -> {
            target.write(1);
            throw new ContentLibException("pdf cannot be created");
        }, out));
        writer.start();
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            assertEquals(1, in.read());
            assertEquals(-1, in.read());
        });
        writer.join();

        OutputStream failing = Mockito.mock(OutputStream.class);
        assertThrows(IllegalStateException.class, () -> ViewManager.writePdf(target -> {
            throw new IllegalStateException("unexpected");
        }, failing));
        Mockito.verify(failing).close();
    }

    /**
     * @see ViewManager#writePdf(ViewManager.PdfWriter, java.io.OutputStream)
     * @verifies close output after writing
     */
    @Test
    void writePdf_shouldCloseOutputAfterWriting() throws Exception {
        OutputStream out = Mockito.mock(OutputStream.class);
        ViewManager.writePdf(target -> target.write(1), out);
        Mockito.verify(out).write(1);
        Mockito.verify(out).close();
    }

    private static List<URI> imageUris(SinglePdfRequest request) throws IllegalPathSyntaxException {
        List<URI> ret = new ArrayList<>();
        for (PageSource source : request.getPageSources()) {
            ret.add(source.getImageUri());
        }
        return ret;
    }

    private static ResolvedMediaFile resolvedPages(List<Path> paths) {
        return new ResolvedMediaFile(PI_KLEIUNIV, MediaFileKind.PAGE_PDF, paths.stream().map(p -> p.getFileName().toString()).toList(), paths,
                null, AccessPermission.granted(), RequiredPrivileges.of(), true);
    }

    private static HttpServletRequest anonymousRequest() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRemoteAddr()).thenReturn("192.0.2.1");
        return request;
    }

    private static ResolvedMediaFile pagePdf(AccessPermission access) {
        return new ResolvedMediaFile(PI_KLEIUNIV, MediaFileKind.PAGE_PDF, List.of("00000001.tif"), List.of(), null, access, RequiredPrivileges.of(),
                true);
    }
}
