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
package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;

import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IDDOCNotFoundException;
import io.goobi.viewer.exceptions.IllegalUrlParameterException;
import io.goobi.viewer.exceptions.RecordDeletedException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.model.toc.TOC;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.ViewManager;
import io.goobi.viewer.model.viewer.record.relatedgroups.GroupMemberDetail;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;

class ActiveDocumentBeanIT extends AbstractDatabaseAndSolrEnabledTest {

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(ActiveDocumentBeanIT.class);

    private ActiveDocumentBean adb;
    private NavigationHelper navigationHelper;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();

        FacesContext facesContext = ContextMocker.mockFacesContext();
        ExternalContext externalContext = Mockito.mock(ExternalContext.class);
        //        ServletContext servletContext = Mockito.mock(ServletContext.class);
        //        UIViewRoot viewRoot = Mockito.mock(UIViewRoot.class);

        Mockito.when(facesContext.getExternalContext()).thenReturn(externalContext);
        //        Mockito.when(externalContext.getContext()).thenReturn(servletContext);
        //        Mockito.when(facesContext.getViewRoot()).thenReturn(viewRoot);
        //        Mockito.when(viewRoot.getLocale()).thenReturn(Locale.GERMAN);

        this.navigationHelper = Mockito.mock(NavigationHelper.class);
        Mockito.when(navigationHelper.getCurrentPage()).thenReturn("viewImage_value");
        Mockito.when(navigationHelper.getCurrentView()).thenReturn("viewImage_value");
        Mockito.when(navigationHelper.getPreferredView()).thenReturn("viewImage_value");

        adb = new ActiveDocumentBean();
    }

    /**
     * @see ActiveDocumentBean#update()
     * @verifies initialize ViewManager with matching PI and struct elements after update
     */
    @Test
    void update_shouldInitializeViewManagerWithMatchingPIAndStructElementsAfterUpdate() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("1");
        adb.update();
        Assertions.assertNotNull(adb.getViewManager());
        assertEquals(PI_KLEIUNIV, adb.getPersistentIdentifier());
        assertEquals(PI_KLEIUNIV, adb.getViewManager().getPi());
        assertEquals(iddocKleiuniv, adb.getTopDocumentIddoc());
        assertEquals(iddocKleiuniv, adb.getViewManager().getTopStructElementIddoc());
        Assertions.assertNotEquals(iddocKleiuniv, adb.getViewManager().getCurrentStructElementIddoc());
        Assertions.assertNotNull(adb.getViewManager().getTopStructElement());
        assertEquals(adb.getTopDocument(), adb.getViewManager().getTopStructElement());
        Assertions.assertNotNull(adb.getViewManager().getCurrentStructElement());
        assertEquals(adb.getCurrentElement(), adb.getViewManager().getCurrentStructElement());
        assertEquals("", adb.getViewManager().getLogId());
    }

    /**
     * Verifies the null-safe branch that guards against the TOCTOU race in setImageToShow: on a fresh
     * bean no record is loaded yet, so viewManager is null and setDropdownSelected must be skipped
     * without throwing. This mirrors the state during PrettyFaces path-param injection before update().
     *
     * @see ActiveDocumentBean#setImageToShow(String)
     * @verifies not throw when viewManager is null
     */
    @Test
    void setImageToShow_shouldNotThrowWhenViewManagerIsNull() throws Exception {
        Assertions.assertNull(adb.getViewManager());
        adb.setImageToShow("1039");
        assertEquals("1039", adb.getImageToShow());
    }

    /**
     * @see ActiveDocumentBean#update()
     * @verifies set toc on view manager after update
     */
    @Test
    void update_shouldSetTocOnViewManagerAfterUpdate() throws Exception {
        // TOC is now built outside the synchronized block (post-lock, via tocTarget).
        // Verify that the resulting TOC is published to the ViewManager before update() returns.
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("1");
        adb.update();
        Assertions.assertNotNull(adb.getViewManager());
        Assertions.assertNotNull(adb.getViewManager().getToc(),
                "ViewManager.getToc() must be non-null after update() completes");
    }

    /**
     * @verifies rebuild and cache toc when view manager toc is null
     * @see ActiveDocumentBean#getToc()
     */
    @Test
    void getToc_shouldRebuildAndCacheTocWhenViewManagerTocIsNull() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("1");
        adb.update();
        Assertions.assertNotNull(adb.getViewManager());

        // Simulate a state where the TOC was cleared (e.g. after a page-navigation
        // that does not trigger a full update()). The slow path in getToc() must
        // rebuild it via createTOC() without holding the ViewManager monitor.
        adb.getViewManager().setToc(null);

        TOC rebuilt = adb.getToc();
        Assertions.assertNotNull(rebuilt, "getToc() must rebuild a non-null TOC via the slow path");

        // Fast path: subsequent call must return the same cached instance (no rebuild)
        Assertions.assertSame(rebuilt, adb.getToc(), "getToc() must return the cached TOC on the second call");
    }

    /**
     * @see ActiveDocumentBean#update()
     * @verifies create new ViewManager instance when LOGID changes between updates
     */
    @Test
    void update_shouldCreateNewViewManagerInstanceWhenLOGIDChangesBetweenUpdates() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("1");
        adb.update();
        Assertions.assertNotEquals(iddocKleiuniv, adb.getViewManager().getCurrentStructElementIddoc());
        ViewManager oldViewManager = adb.getViewManager();
        Assertions.assertSame(oldViewManager, adb.getViewManager());

        adb.setLogid("LOG_0003");
        adb.update();
        assertEquals(PI_KLEIUNIV, adb.getViewManager().getPi());
        assertEquals(iddocKleiuniv, adb.getViewManager().getTopStructElementIddoc());
        Assertions.assertNotEquals(iddocKleiuniv, adb.getViewManager().getCurrentStructElementIddoc());
        // assertEquals("LOG_0003", adb.getViewManager().getLogId());
        Assertions.assertNotSame(oldViewManager, adb.getViewManager());
    }

    /**
     * @see ActiveDocumentBean#update()
     * @verifies not override topDocumentIddoc if LOGID has changed
     */
    @Test
    void update_shouldNotOverrideTopDocumentIddocIfLOGIDHasChanged() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("1");
        adb.update();

        adb.setLogid("LOG_0005");
        try {
            adb.update();
        } catch (IDDOCNotFoundException e) {
        }
        assertEquals(iddocKleiuniv, adb.topDocumentIddoc);
    }

    /**
     * @see ActiveDocumentBean#setPersistentIdentifier(String)
     * @verifies resolve topDocumentIddoc from Solr when PI is set
     */
    @Test
    void setPersistentIdentifier_shouldResolveTopDocumentIddocFromSolrWhenPIIsSet() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        assertEquals(iddocKleiuniv, adb.topDocumentIddoc);
    }

    /**
     * @see ActiveDocumentBean#setPersistentIdentifier(String)
     * @verifies preserve last received identifier when not found
     */
    @Test
    void setPersistentIdentifier_shouldPreserveLastReceivedIdentifierWhenNotFound() throws Exception {
        // When an unknown identifier is set, reset() is called internally.
        // lastReceivedIdentifier must be restored afterwards so that update() throws
        // RecordNotFoundException with the actual identifier instead of '???'.
        String unknownPi = "this_identifier_does_not_exist";
        adb.setPersistentIdentifier(unknownPi);
        assertNull(adb.topDocumentIddoc);
        RecordNotFoundException ex = org.junit.jupiter.api.Assertions.assertThrows(RecordNotFoundException.class, () -> adb.update());
        assertEquals(unknownPi, ex.getMessage());
    }

    /**
     * @see ActiveDocumentBean#getPageUrlRelativeToCurrentPage(int)
     * @verifies increase image number by given step
     */
    @Test
    void getPageUrlRelativeToCurrentPage_shouldIncreaseImageNumberByGivenStep() throws Exception {
        adb.setNavigationHelper(navigationHelper);
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("10");
        adb.update();
        assertEquals("/viewImage_value/PPN517154005/13/", adb.getPageUrlRelativeToCurrentPage(3));
    }

    /**
     * @see ActiveDocumentBean#getPageUrlRelativeToCurrentPage(int)
     * @verifies go no higher than last page
     */
    @Test
    void getPageUrlRelativeToCurrentPage_shouldGoNoHigherThanLastPage() throws Exception {
        adb.setNavigationHelper(navigationHelper);
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("15");
        adb.update();
        assertEquals("/viewImage_value/PPN517154005/" + adb.getViewManager().getPageLoader().getLastPageOrder() + "/",
                adb.getPageUrlRelativeToCurrentPage(3));
    }

    /**
     * @see ActiveDocumentBean#getPreviousPageUrl(int)
     * @verifies decrease image number by given step
     */
    @Test
    void getPreviousPageUrl_shouldDecreaseImageNumberByGivenStep() throws Exception {
        adb.setNavigationHelper(navigationHelper);
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("10");
        adb.update();
        assertEquals("/viewImage_value/PPN517154005/7/", adb.getPreviousPageUrl(3));
    }

    /**
     * @see ActiveDocumentBean#getPreviousPageUrl(int)
     * @verifies go no lower than first page order
     */
    @Test
    void getPreviousPageUrl_shouldGoNoLowerThanFirstPageOrder() throws Exception {
        adb.setNavigationHelper(navigationHelper);
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("2");
        try {
            adb.update();
        } catch (IDDOCNotFoundException e) {
        }
        assertEquals("/viewImage_value/PPN517154005/" + adb.getViewManager().getPageLoader().getFirstPageOrder() + "/",
                adb.getPreviousPageUrl(4));
    }

    /**
     * @see ActiveDocumentBean#getPageUrl(String)
     * @verifies construct url correctly
     */
    @Test
    void getPageUrl_shouldConstructUrlCorrectly() throws Exception {
        adb.setNavigationHelper(navigationHelper);
        navigationHelper.setLocaleString("en");
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("1");
        adb.update();
        assertEquals("/viewImage_value/PPN517154005/12/", adb.getPageUrl("12"));
    }

    /**
     * @see ActiveDocumentBean#update()
     * @verifies load records that have been released via moving wall
     */
    @Test
    void update_shouldLoadRecordsThatHaveBeenReleasedViaMovingWall() throws Exception {
        // Record has been unlocked via a moving wall functionality and should load withour throwing a RecordNotFoundException.
        // The public release year metadata is only available in docstruct and page Solr docs. Here, it is important that none of the
        // record's docs match the conditional query of the license type anyway.
        adb.setPersistentIdentifier("1045513032");
        adb.setImageToShow("1");

        // Override config setting so that localhost doesn't get full access
        DataManager.getInstance().getConfiguration().overrideValue("accessConditions.fullAccessForLocalhost", false);
        Assertions.assertFalse(DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());

        adb.update();
        assertTrue(adb.isRecordLoaded());
    }

    /**
     * @see ActiveDocumentBean#update()
     * @verifies throw RecordNotFoundException if listing not allowed by default
     */
    @Test
    void update_shouldThrowRecordNotFoundExceptionIfListingNotAllowedByDefault() throws Exception {
        // Record is released by a moving wall in 2099
        try {
            AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
            adb.setPersistentIdentifier(MediaTestRecords.MOVINGWALL_ACTIVE_PI);
            adb.setImageToShow("1");

            // Localhost must not get full access
            AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
            Assertions.assertFalse(DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());

            Assertions.assertThrows(RecordNotFoundException.class, () -> adb.update());

            // Positive control: an open record loads under the same scenario
            adb.setPersistentIdentifier(MediaTestRecords.OPEN_PI);
            adb.setImageToShow("1");
            adb.update();
            assertTrue(adb.isRecordLoaded());
        } finally {
            AccessScenarios.reset();
        }
    }

    /**
     * @see ActiveDocumentBean#update()
     * @verifies retrieve updated iddoc if cached iddoc no longer exists
     */
    @Test
    void update_shouldRetrieveUpdatedIddocIfCachedIddocNoLongerExists() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        // Simulate a record that has been re-indexed after its IDDOC was resolved
        adb.topDocumentIddoc = "nonexistent-iddoc";
        adb.setImageToShow("1");

        adb.update();
        Assertions.assertNotNull(adb.getViewManager());
        assertEquals(PI_KLEIUNIV, adb.getViewManager().getPi());
        assertEquals(iddocKleiuniv, adb.topDocumentIddoc);
        assertEquals(iddocKleiuniv, adb.getViewManager().getTopStructElementIddoc());
    }

    /**
     * @see ActiveDocumentBean#update()
     * @verifies throw RecordDeletedException if updated iddoc belongs to trace document
     */
    @Test
    void update_shouldThrowRecordDeletedExceptionIfUpdatedIddocBelongsToTraceDocument() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.topDocumentIddoc = "nonexistent-iddoc";
        adb.setImageToShow("1");

        SolrDocument traceDoc = new SolrDocument();
        traceDoc.setField(SolrConstants.IDDOC, "trace-iddoc");
        traceDoc.setField(SolrConstants.PI, PI_KLEIUNIV);
        traceDoc.setField(SolrConstants.DATEDELETED, System.currentTimeMillis());

        SolrSearchIndex originalIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex indexSpy = Mockito.spy(originalIndex);
        Mockito.doReturn("trace-iddoc").when(indexSpy).getIddocFromIdentifier(Mockito.eq(PI_KLEIUNIV), Mockito.any());
        Mockito.doReturn(traceDoc)
                .when(indexSpy)
                .getFirstDoc(Mockito.eq(SolrConstants.IDDOC + ":trace-iddoc"), Mockito.isNull(), Mockito.any(), Mockito.any());
        DataManager.getInstance().injectSearchIndex(indexSpy);
        try {
            Assertions.assertThrows(RecordDeletedException.class, () -> adb.update());
        } finally {
            DataManager.getInstance().injectSearchIndex(originalIndex);
        }
    }

    /**
     * @verifies return correct page in single page mode
     * @see ActiveDocumentBean#getPageUrl(final String, String)
     */
    @Test
    void getPageUrl_shouldReturnCorrectPageInSinglePageMode() throws Exception {
        adb.setPersistentIdentifier(AbstractSolrEnabledTest.PI_KLEIUNIV);
        adb.setImageToShow("2");
        adb.update();
        assertTrue(adb.isRecordLoaded());

        // Next page (2 -> 3)
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/3/",
                adb.getPageUrlRelativeToCurrentPage(1));
        // Previous page (2 -> 1)
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/1/",
                adb.getPageUrlRelativeToCurrentPage(-1));
    }

    /**
     * @verifies return correct range in double page mode if currently showing one page
     * @see ActiveDocumentBean#getPageUrl(final String, String)
     */
    @Test
    void getPageUrl_shouldReturnCorrectRangeInDoublePageModeIfCurrentlyShowingOnePage() throws Exception {
        adb.setPersistentIdentifier(AbstractSolrEnabledTest.PI_KLEIUNIV);

        adb.setImageToShow("1");
        adb.update();
        assertTrue(adb.isRecordLoaded());
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/2/",
                adb.getPageUrlRelativeToCurrentPage(1));

        // Next page (1 -> 2-3)
        adb.setImageToShow("1-1");
        adb.update();
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/2-3/",
                adb.getPageUrlRelativeToCurrentPage(1));

        // Previous page (16 -> 14-15)
        adb.setImageToShow("16");
        adb.update();
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/15/",
                adb.getPageUrlRelativeToCurrentPage(-1));

        // Same in right-to-left
        adb.getViewManager().getTopStructElement().setRtl(true);
        // Next page (1 -> 2-3)
        adb.setImageToShow("1-1");
        adb.update();
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/2-3/",
                adb.getPageUrlRelativeToCurrentPage(1));
        // Previous page (16 -> 14-15)
        adb.setImageToShow("16-17");
        adb.update();
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/14-15/",
                adb.getPageUrlRelativeToCurrentPage(-1));

    }

    /**
     * @verifies return correct range in double page mode if currently showing two pages
     * @see ActiveDocumentBean#getPageUrl(final String, String)
     */
    @Test
    void getPageUrl_shouldReturnCorrectRangeInDoublePageModeIfCurrentlyShowingTwoPages() throws Exception {
        adb.setPersistentIdentifier(AbstractSolrEnabledTest.PI_KLEIUNIV);
        adb.setImageToShow("4-5");
        adb.update();
        assertTrue(adb.isRecordLoaded());

        adb.getViewManager().setDoublePageMode(true);

        // Next page (4-5 -> 6-7)
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/6-7/",
                adb.getPageUrlRelativeToCurrentPage(1));
        // Previous page (4-5 -> 2-3)
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/2-3/",
                adb.getPageUrlRelativeToCurrentPage(-1));
    }

    /**
     * @verifies return correct range in double page mode if current page double image
     * @see ActiveDocumentBean#getPageUrl(final String, String)
     */
    @Test
    void getPageUrl_shouldReturnCorrectRangeInDoublePageModeIfCurrentPageDoubleImage() throws Exception {
        adb.setPersistentIdentifier(AbstractSolrEnabledTest.PI_KLEIUNIV);
        adb.setImageToShow("3");
        adb.update();
        assertTrue(adb.isRecordLoaded());

        adb.getViewManager().setDoublePageMode(true);
        adb.getViewManager().getCurrentPage().setDoubleImage(true);

        // Next page (3 -> 4-5)
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/4-5/",
                adb.getPageUrlRelativeToCurrentPage(1));
        // Previous page (3 -> 1-2)
        assertEquals("/" + PageType.viewObject.getName() + "/" + AbstractSolrEnabledTest.PI_KLEIUNIV + "/1-2/",
                adb.getPageUrlRelativeToCurrentPage(-1));
    }

    /**
     * @see ActiveDocumentBean#reset()
     * @verifies reset lastReceivedIdentifier
     */
    @Test
    void reset_shouldResetLastReceivedIdentifier() throws Exception {
        adb.setLastReceivedIdentifier("PPN123");
        assertEquals("PPN123", adb.getLastReceivedIdentifier());
        adb.reset();
        Assertions.assertNull(adb.getLastReceivedIdentifier());
    }

    /**
     * @see ActiveDocumentBean#getRelativeUrlTags()
     * @verifies return empty string if no record loaded
     */
    @Test
    void getRelativeUrlTags_shouldReturnEmptyStringIfNoRecordLoaded() throws Exception {
        assertEquals("", adb.getRelativeUrlTags());
    }

    /**
     * @see ActiveDocumentBean#getRelativeUrlTags()
     * @verifies return empty string if navigationHelper null
     */
    @Test
    void getRelativeUrlTags_shouldReturnEmptyStringIfNavigationHelperNull() throws Exception {
        adb.setPersistentIdentifier(AbstractSolrEnabledTest.PI_KLEIUNIV);
        adb.setImageToShow("3");
        adb.update();
        adb.setNavigationHelper(null);
        assertTrue(adb.isRecordLoaded());
        assertEquals("", adb.getRelativeUrlTags());
    }

    /**
     * @see ActiveDocumentBean#getRelativeUrlTags()
     * @verifies return non blank link tags when record is loaded
     */
    @Test
    void getRelativeUrlTags_shouldReturnNonBlankLinkTagsWhenRecordIsLoaded() throws Exception {
        adb.setPersistentIdentifier(AbstractSolrEnabledTest.PI_KLEIUNIV);
        adb.setImageToShow("3");
        adb.update();
        assertTrue(adb.isRecordLoaded());

        adb.setNavigationHelper(new NavigationHelper());

        String linkCanonical = "\n<link rel=\"canonical\" href=\"";
        String linkAlternate = "\n<link rel=\"alternate\" href=\"";

        String result = adb.getRelativeUrlTags();
        assertTrue(StringUtils.isNotBlank(result));
    }

    /**
     * @verifies return null when viewManager is null
     * @see ActiveDocumentBean#getToc()
     */
    @Test
    void getToc_shouldReturnNullWhenViewManagerIsNull() throws Exception {
        // Fresh bean has viewManager == null
        assertNull(adb.getToc());
    }

    /**
     * @see ActiveDocumentBean#createTOC()
     * @verifies return empty toc when view manager is null
     */
    @Test
    void createTOC_shouldReturnEmptyTocWhenViewManagerIsNull() throws Exception {
        // createTOC() reads this.viewManager once into a local variable (TOCTOU fix).
        // Before the fix, reset() on another thread could null out viewManager between
        // the null-check and getMimeType() access, causing an NPE.  We cannot reproduce
        // that race deterministically, but we verify the boundary condition: with
        // viewManager == null (as it would be after reset()), createTOC() must return a
        // non-null empty TOC rather than throw.
        java.lang.reflect.Method m = ActiveDocumentBean.class.getDeclaredMethod("createTOC");
        m.setAccessible(true);
        // viewManager is null on a fresh bean — the condition after a concurrent reset()
        Object result = m.invoke(adb);
        Assertions.assertNotNull(result, "createTOC() must return a non-null empty TOC when viewManager is null");
    }

    /**
     * @see ActiveDocumentBean#shouldDeferTocToCalendar(ViewManager)
     * @verifies return false for non-anchor and non-group records
     */
    @Test
    void shouldDeferTocToCalendar_shouldReturnFalseForNonAnchorAndNonGroupRecords() throws Exception {
        // Standalone records and volumes never render the calendar TOC view, so the issue-list
        // TOC must be built normally regardless of how many calendar years exist.
        ViewManager vm = Mockito.mock(ViewManager.class);
        StructElement top = Mockito.mock(StructElement.class);
        Mockito.when(vm.getTopStructElement()).thenReturn(top);
        Mockito.when(top.isAnchor()).thenReturn(false);
        Mockito.when(top.isGroup()).thenReturn(false);
        assertFalse(ActiveDocumentBean.shouldDeferTocToCalendar(vm));
        // CalendarView must not be queried when the structural pre-check already excludes deferral
        Mockito.verify(vm, Mockito.never()).getCalendarView();
    }

    /**
     * @see ActiveDocumentBean#shouldDeferTocToCalendar(ViewManager)
     * @verifies return false when only a single calendar year is indexed
     */
    @Test
    void shouldDeferTocToCalendar_shouldReturnFalseWhenOnlySingleCalendarYearIsIndexed() throws Exception {
        // With only one calendar year present the calendar branch may still render based on
        // hits within that year, but our cheap probe deliberately falls through to the
        // normal TOC build to avoid populating an entire year's day grid.
        ViewManager vm = Mockito.mock(ViewManager.class);
        StructElement top = Mockito.mock(StructElement.class);
        io.goobi.viewer.model.calendar.CalendarView cal = Mockito.mock(io.goobi.viewer.model.calendar.CalendarView.class);
        Mockito.when(vm.getTopStructElement()).thenReturn(top);
        Mockito.when(top.isAnchor()).thenReturn(true);
        // Docstruct must be in the test config's whitelist (Newspaper/Periodical) so we exercise
        // the year-count branch rather than short-circuiting on the docstruct gate.
        Mockito.when(top.getDocStructType()).thenReturn("Newspaper");
        Mockito.when(vm.getCalendarView()).thenReturn(cal);
        Mockito.when(cal.getVolumeYears()).thenReturn(java.util.Collections.singletonList("2024"));
        assertFalse(ActiveDocumentBean.shouldDeferTocToCalendar(vm));
    }

    /**
     * @see ActiveDocumentBean#shouldDeferTocToCalendar(ViewManager)
     * @verifies return true when more than one calendar year is indexed for an anchor or group
     */
    @Test
    void shouldDeferTocToCalendar_shouldReturnTrueWhenMoreThanOneCalendarYearIsIndexedForAnchorOrGroup() throws Exception {
        // Multi-year newspapers/periodicals: the calendar TOC view will render, so the
        // potentially huge issue-list TOC build must be skipped to avoid blocking the
        // request thread on hundreds of thousands of group members.
        ViewManager vm = Mockito.mock(ViewManager.class);
        StructElement top = Mockito.mock(StructElement.class);
        io.goobi.viewer.model.calendar.CalendarView cal = Mockito.mock(io.goobi.viewer.model.calendar.CalendarView.class);
        Mockito.when(vm.getTopStructElement()).thenReturn(top);
        Mockito.when(top.isAnchor()).thenReturn(false);
        Mockito.when(top.isGroup()).thenReturn(true);
        // Docstruct is in the test config whitelist, so the deferral fires for the multi-year case.
        Mockito.when(top.getDocStructType()).thenReturn("Periodical");
        Mockito.when(vm.getCalendarView()).thenReturn(cal);
        Mockito.when(cal.getVolumeYears()).thenReturn(java.util.Arrays.asList("2022", "2023", "2024"));
        assertTrue(ActiveDocumentBean.shouldDeferTocToCalendar(vm));
    }

    /**
     * @see ActiveDocumentBean#shouldDeferTocToCalendar(ViewManager)
     * @verifies return false when docstruct is not in calendar whitelist
     */
    @Test
    void shouldDeferTocToCalendar_shouldReturnFalseWhenDocstructIsNotInCalendarWhitelist() throws Exception {
        // Podcast anchor with 951 audio episodes spanning 2020-2022 (multi-year) — the year-count
        // probe alone would trigger deferral, but the calendar view does not apply to podcasts,
        // so the docstruct gate must short-circuit and let the normal TOC build run.
        ViewManager vm = Mockito.mock(ViewManager.class);
        StructElement top = Mockito.mock(StructElement.class);
        Mockito.when(vm.getTopStructElement()).thenReturn(top);
        Mockito.when(top.isAnchor()).thenReturn(true);
        Mockito.when(top.getDocStructType()).thenReturn("Podcast");
        assertFalse(ActiveDocumentBean.shouldDeferTocToCalendar(vm));
        // Year-count probe must not run when the docstruct gate already excludes deferral.
        Mockito.verify(vm, Mockito.never()).getCalendarView();
    }

    /**
     * @see ActiveDocumentBean#shouldDeferTocToCalendar(ViewManager)
     * @verifies return false when docstruct is null
     */
    @Test
    void shouldDeferTocToCalendar_shouldReturnFalseWhenDocstructIsNull() throws Exception {
        // Null docstruct must not be treated as "matches everything" against the whitelist —
        // when no docstruct is available the deferral cannot be justified.
        ViewManager vm = Mockito.mock(ViewManager.class);
        StructElement top = Mockito.mock(StructElement.class);
        Mockito.when(vm.getTopStructElement()).thenReturn(top);
        Mockito.when(top.isAnchor()).thenReturn(true);
        Mockito.when(top.getDocStructType()).thenReturn(null);
        assertFalse(ActiveDocumentBean.shouldDeferTocToCalendar(vm));
        Mockito.verify(vm, Mockito.never()).getCalendarView();
    }

    /**
     * @see ActiveDocumentBean#setTocCurrentPage(String)
     * @verifies throw illegal url parameter exception for non numeric value
     */
    @Test
    void setTocCurrentPage_shouldThrowIllegalUrlParameterExceptionForNonNumericValue() {
        // A record PI like "15849354_1940" (periodical volume) can end up in the
        // tocCurrentPage URL slot when a mismatched PrettyFaces pattern injects it.
        // The setter must reject it with IllegalUrlParameterException so that
        // MyExceptionHandler treats it as an invalid URL (WARN) rather than ERROR.
        Assertions.assertThrows(IllegalUrlParameterException.class, () -> adb.setTocCurrentPage("15849354_1940"));
        Assertions.assertThrows(IllegalUrlParameterException.class, () -> adb.setTocCurrentPage("15592719_2011_00"));
        Assertions.assertThrows(IllegalUrlParameterException.class, () -> adb.setTocCurrentPage("notANumber"));
    }

    /**
     * @verifies not throw NPE when current page is null
     * @see ActiveDocumentBean#getFullscreenImageUrl()
     */
    @Test
    void getFullscreenImageUrl_shouldNotThrowNPEWhenCurrentPageIsNull() throws Exception {
        // Simulate a ViewManager in double-page mode where the page loader hasn't
        // populated the current page yet (getCurrentPage() == null).
        ViewManager mockViewManager = Mockito.mock(ViewManager.class);
        Mockito.when(mockViewManager.isDoublePageMode()).thenReturn(true);
        Mockito.when(mockViewManager.getCurrentPage()).thenReturn(null);

        adb.setNavigationHelper(navigationHelper);
        // viewManager is private; inject via reflection
        java.lang.reflect.Field vmField = ActiveDocumentBean.class.getDeclaredField("viewManager");
        vmField.setAccessible(true);
        vmField.set(adb, mockViewManager);

        // Must not throw NullPointerException
        Assertions.assertDoesNotThrow(() -> adb.getFullscreenImageUrl());
    }

    /**
     * @verifies not throw NPE when viewManager is null
     * @see ActiveDocumentBean#getFullscreenImageUrl()
     */
    @Test
    void getFullscreenImageUrl_shouldNotThrowNPEWhenViewManagerIsNull() throws Exception {
        // The test config sets useImmersive="alto", so the immersive redirect check runs against a bean without a ViewManager
        adb.setNavigationHelper(navigationHelper);
        Assertions.assertDoesNotThrow(() -> adb.getFullscreenImageUrl());
    }

    /**
     * @verifies not throw NPE when current page is null
     */
    @Test
    void getPageUrlRelativeToCurrentPage_shouldNotThrowNPEWhenCurrentPageIsNull() throws Exception {
        // Simulate a ViewManager in double-page mode where the page loader hasn't populated
        // the current page yet (getCurrentPage() == null). This reproduces the TOCTOU scenario
        // where reset() nulls the pageLoader between the first and second getCurrentPage() calls.
        ViewManager mockViewManager = Mockito.mock(ViewManager.class);
        Mockito.when(mockViewManager.isDoublePageMode()).thenReturn(true);
        Mockito.when(mockViewManager.getCurrentPage()).thenReturn(null);
        StructElement mockStructElement = Mockito.mock(StructElement.class);
        Mockito.when(mockViewManager.getTopStructElement()).thenReturn(mockStructElement);
        Mockito.when(mockStructElement.isRtl()).thenReturn(false);
        Mockito.when(mockViewManager.getCurrentLeftPage()).thenReturn(java.util.Optional.empty());
        Mockito.when(mockViewManager.getCurrentRightPage()).thenReturn(java.util.Optional.empty());
        Mockito.when(mockViewManager.getCurrentImageOrder()).thenReturn(1);
        Mockito.when(mockViewManager.getPage(Mockito.anyInt())).thenReturn(java.util.Optional.empty());

        adb.setNavigationHelper(navigationHelper);
        java.lang.reflect.Field vmField = ActiveDocumentBean.class.getDeclaredField("viewManager");
        vmField.setAccessible(true);
        vmField.set(adb, mockViewManager);

        // Must not throw NullPointerException
        Assertions.assertDoesNotThrow(() -> adb.getPageUrlRelativeToCurrentPage(1));
    }

    /**
     * @see ActiveDocumentBean#getPageUrlRelativeToCurrentPage(int)
     * @verifies not throw NPE when viewManager is null
     */
    @Test
    void getPageUrlRelativeToCurrentPage_shouldNotThrowNPEWhenViewManagerIsNull() throws Exception {
        // A fresh bean has viewManager == null, which is the state after a concurrent reset().
        // Before the single-volatile-read fix, calling this method with a null viewManager
        // would either throw NPE (if no null-check existed) or still be racy (if the volatile
        // field was read twice: once for the null-check and once for field access).
        adb.setNavigationHelper(navigationHelper);
        // viewManager is null on a fresh bean — assert no NPE
        Assertions.assertDoesNotThrow(() -> adb.getPageUrlRelativeToCurrentPage(1));
    }

    /**
     * Verify that unsynchronized read-only getters do not throw under concurrent access
     * after a record has been loaded.
     *
     * @see ActiveDocumentBean#getPersistentIdentifier()
     * @see ActiveDocumentBean#getTocCurrentPage()
     * @see ActiveDocumentBean#getLogid()
     * @see ActiveDocumentBean#getAction()
     * @see ActiveDocumentBean#getCurrentThumbnailPage()
     * @verifies be thread safe after record load
     */
    @Test
    void getPersistentIdentifier_shouldBeThreadSafeAfterRecordLoad() throws Exception {
        adb.setNavigationHelper(navigationHelper);
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("1");
        adb.update();

        int threadCount = 10;
        java.util.concurrent.ExecutorService exec = java.util.concurrent.Executors.newFixedThreadPool(threadCount);
        java.util.List<java.util.concurrent.Future<String>> futures = new java.util.ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            futures.add(exec.submit(() -> {
                // These must all return consistent, non-null values concurrently
                String pi = adb.getPersistentIdentifier();
                String tocPage = adb.getTocCurrentPage();
                String logid = adb.getLogid();
                String action = adb.getAction();
                int thumbPage = adb.getCurrentThumbnailPage();
                return pi + "|" + tocPage + "|" + logid + "|" + action + "|" + thumbPage;
            }));
        }

        exec.shutdown();
        exec.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS);

        for (java.util.concurrent.Future<String> f : futures) {
            String result = f.get(); // propagates any exceptions thrown in reader threads
            Assertions.assertTrue(result.startsWith(PI_KLEIUNIV + "|"),
                    "getPersistentIdentifier() must return the loaded PI; got: " + result);
            Assertions.assertTrue(result.contains("|1|"),
                    "getTocCurrentPage() must return '1'; got: " + result);
        }
    }

    /**
     * @verifies return non null geo map when no record loaded
     * @see ActiveDocumentBean#getGeoMap()
     */
    @Test
    void getGeoMap_shouldReturnNonNullGeoMapWhenNoRecordLoaded() throws Exception {
        // Fresh bean has viewManager == null; getRecordGeoMap() returns an empty RecordGeoMap
        // whose getGeoMap() returns a new (empty) GeoMap — not null
        assertFalse(adb.isRecordLoaded());
        Assertions.assertNotNull(adb.getGeoMap());
    }

    /**
     * @verifies return GeoMap for loaded record
     * @see ActiveDocumentBean#getGeoMap()
     */
    @Test
    void getGeoMap_shouldReturnGeoMapForLoadedRecord() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.update();
        assertTrue(adb.isRecordLoaded());
        // GeoMap may be empty (no geo-coordinate fields configured in test), but must not be null
        Assertions.assertNotNull(adb.getGeoMap());
    }

    /**
     * @verifies cache result for same PI
     * @see ActiveDocumentBean#getRecordGeoMap()
     */
    @Test
    void getRecordGeoMap_shouldCacheResultForSamePI() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.update();
        assertTrue(adb.isRecordLoaded());
        // Two calls must return the same RecordGeoMap instance (cached after first build)
        io.goobi.viewer.model.maps.RecordGeoMap first = adb.getRecordGeoMap();
        io.goobi.viewer.model.maps.RecordGeoMap second = adb.getRecordGeoMap();
        Assertions.assertSame(first, second, "getRecordGeoMap() must return the cached instance on repeated calls");
    }

    /**
     * @verifies return false when no record loaded
     * @see ActiveDocumentBean#isAllowUserComments()
     */
    @Test
    void isAllowUserComments_shouldReturnFalseWhenNoRecordLoaded() throws Exception {
        assertFalse(adb.isRecordLoaded());
        assertFalse(adb.isAllowUserComments());
    }

    /**
     * @verifies return false when comments disabled globally
     * @see ActiveDocumentBean#isAllowUserComments()
     */
    @Test
    void isAllowUserComments_shouldReturnFalseWhenCommentsDisabledGlobally() throws Exception {
        // Test DB: core CommentGroup exists (core_type=1) but has enabled=0 → disabled globally
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.update();
        assertTrue(adb.isRecordLoaded());
        assertFalse(adb.isAllowUserComments());
    }

    /**
     * @verifies not throw NPE if allow user comments reset concurrently
     * @see ActiveDocumentBean#isAllowUserComments()
     */
    @Test
    void isAllowUserComments_shouldNotThrowNPEIfAllowUserCommentsResetConcurrently() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.update();
        assertTrue(adb.isRecordLoaded());
        // Prime the cache (returns false: comments globally disabled in test DB)
        assertFalse(adb.isAllowUserComments());
        // Simulate the race: resetAllowUserComments() sets allowUserComments back to null
        adb.resetAccess();
        // The next call must not throw NullPointerException (Boolean.TRUE.equals handles null).
        // Re-evaluates: still disabled globally → false.
        assertFalse(adb.isAllowUserComments());
    }

    /**
     * @verifies use default image when no identifier set
     * @see ActiveDocumentBean#setRepresentativeImage()
     */
    @Test
    void setRepresentativeImage_shouldUseDefaultImageWhenNoIdentifierSet() throws Exception {
        // lastReceivedIdentifier is null → skip Solr, image stays "1"
        Mockito.when(navigationHelper.getCurrentPageType()).thenReturn(io.goobi.viewer.model.viewer.PageType.viewImage);
        adb.setNavigationHelper(navigationHelper);
        adb.setRepresentativeImage();
        assertEquals("1", adb.getImageToShow());
    }

    /**
     * @verifies use default image when identifier is dash sentinel
     * @see ActiveDocumentBean#setRepresentativeImage()
     */
    @Test
    void setRepresentativeImage_shouldUseDefaultImageWhenIdentifierIsDashSentinel() throws Exception {
        // lastReceivedIdentifier == "-" is treated as "no record" → skip Solr, image stays "1"
        Mockito.when(navigationHelper.getCurrentPageType()).thenReturn(io.goobi.viewer.model.viewer.PageType.viewImage);
        adb.setNavigationHelper(navigationHelper);
        adb.setLastReceivedIdentifier("-");
        adb.setRepresentativeImage();
        assertEquals("1", adb.getImageToShow());
    }

    /**
     * @see ActiveDocumentBean#getRelativeUrlTags()
     * @verifies generate canonical without page number for first page
     */
    @Test
    void getRelativeUrlTags_shouldGenerateCanonicalWithoutPageNumberForFirstPage() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("1");
        adb.update();
        assertTrue(adb.isRecordLoaded());

        // Use a real NavigationHelper so getCurrentView() returns a consistent value
        NavigationHelper nh = new NavigationHelper();
        // viewImage page type; getName() returns the configured or raw name ("image")
        nh.setCurrentView(PageType.viewImage.getName());
        adb.setNavigationHelper(nh);

        String result = adb.getRelativeUrlTags();
        String linkCanonical = "\n<link rel=\"canonical\" href=\"";
        String linkEnd = "\" />";
        assertTrue(result.contains(linkCanonical), "Expected a canonical link tag in result, got: " + result);

        int start = result.indexOf(linkCanonical) + linkCanonical.length();
        int end = result.indexOf(linkEnd, start);
        String canonicalHref = result.substring(start, end);
        // Page 1 canonical must contain the PI but must not append the page number
        assertTrue(canonicalHref.contains(PI_KLEIUNIV), "Canonical URL must contain the PI");
        assertFalse(canonicalHref.endsWith("/1/"), "Canonical URL for page 1 must not end with /1/");
    }

    /**
     * @see ActiveDocumentBean#getRelativeUrlTags()
     * @verifies generate canonical with page number for non first page
     */
    @Test
    void getRelativeUrlTags_shouldGenerateCanonicalWithPageNumberForNonFirstPage() throws Exception {
        adb.setPersistentIdentifier(PI_KLEIUNIV);
        adb.setImageToShow("3");
        adb.update();
        assertTrue(adb.isRecordLoaded());

        NavigationHelper nh = new NavigationHelper();
        nh.setCurrentView(PageType.viewImage.getName());
        adb.setNavigationHelper(nh);

        String result = adb.getRelativeUrlTags();
        String linkCanonical = "\n<link rel=\"canonical\" href=\"";
        String linkEnd = "\" />";
        assertTrue(result.contains(linkCanonical), "Expected a canonical link tag in result, got: " + result);

        int start = result.indexOf(linkCanonical) + linkCanonical.length();
        int end = result.indexOf(linkEnd, start);
        String canonicalHref = result.substring(start, end);
        // Page 3 canonical must end with the page number
        assertTrue(canonicalHref.endsWith("/3/"), "Canonical URL for page 3 must end with /3/, got: " + canonicalHref);
    }

    /**
     * @see ActiveDocumentBean#getGroupMembershipDetails()
     * @verifies return empty list if viewManager is null
     */
    @Test
    void getGroupMembershipDetails_shouldReturnEmptyListIfViewManagerIsNull() throws Exception {
        assertNull(adb.getViewManager());
        assertTrue(adb.getGroupMembershipDetails().isEmpty());
    }

    /**
     * @see ActiveDocumentBean#getGroupMembershipDetails()
     * @verifies return group memberships and anchor details
     */
    @Test
    void getGroupMembershipDetails_shouldReturnGroupMembershipsAndAnchorDetails() throws Exception {
        adb.setPersistentIdentifier("AC16139576");
        adb.setImageToShow("1");
        adb.update();
        assertTrue(adb.isRecordLoaded());

        java.util.List<GroupMemberDetail> details = adb.getGroupMembershipDetails();
        Assertions.assertNotNull(details);
        Assertions.assertFalse(details.isEmpty(), "Expected at least one related group member");

        java.util.Set<String> pis = new java.util.HashSet<>();
        for (GroupMemberDetail d : details) {
            pis.add(d.getPi());
        }
        assertTrue(pis.contains("AC01131752"), "Expected series record (GROUPID_SERIES target) in results");
    }

    /**
     * @see ActiveDocumentBean#getGroupMembershipDetails()
     * @verifies return sibling volumes for anchor children
     */
    @Test
    void getGroupMembershipDetails_shouldReturnSiblingVolumesForAnchorChildren() throws Exception {
        adb.setPersistentIdentifier("168714434_1874");
        adb.setImageToShow("1");
        adb.update();
        assertTrue(adb.isRecordLoaded());
        assertTrue(adb.getViewManager().getTopStructElement().isAnchorChild());

        java.util.List<GroupMemberDetail> details = adb.getGroupMembershipDetails();
        Assertions.assertNotNull(details);
        Assertions.assertFalse(details.isEmpty(), "Expected at least one sibling volume");
        for (GroupMemberDetail d : details) {
            Assertions.assertNotEquals("168714434_1874", d.getPi(),
                    "Current record must be excluded from its own sibling list");
            Assertions.assertNotEquals("168714434", d.getPi(),
                    "Anchor record itself must not be returned as a sibling card");
        }
    }

    /**
     * @see ActiveDocumentBean#getGroupMembershipDetails()
     * @verifies invalidate cached details when record changes
     */
    @Test
    void getGroupMembershipDetails_shouldInvalidateCacheOnRecordChange() throws Exception {
        adb.setPersistentIdentifier("AC16139576");
        adb.setImageToShow("1");
        adb.update();
        java.util.List<GroupMemberDetail> first = adb.getGroupMembershipDetails();
        Assertions.assertNotNull(first);

        adb.reset();
        adb.setPersistentIdentifier("168714434_1874");
        adb.setImageToShow("1");
        adb.update();

        java.util.List<GroupMemberDetail> second = adb.getGroupMembershipDetails();
        Assertions.assertNotNull(second);
        Assertions.assertNotSame(first, second, "Cache must not be reused across different records");
    }

    /**
     * @see ActiveDocumentBean#getGroupMembershipDetails()
     * @verifies never throw when called before update
     */
    @Test
    void getGroupMembershipDetails_shouldNeverThrow() {
        Assertions.assertDoesNotThrow(() -> adb.getGroupMembershipDetails());
    }

    /**
     * @see ActiveDocumentBean#isAccessRestricted(List)
     * @verifies return false when list is null or empty
     */
    @Test
    void isAccessRestricted_shouldReturnFalseWhenListIsNullOrEmpty() {
        assertFalse(ActiveDocumentBean.isAccessRestricted(null));
        assertFalse(ActiveDocumentBean.isAccessRestricted(Collections.emptyList()));
    }

    /**
     * @see ActiveDocumentBean#isAccessRestricted(List)
     * @verifies return false when list contains only open access
     */
    @Test
    void isAccessRestricted_shouldReturnFalseWhenListContainsOnlyOpenAccess() {
        assertFalse(ActiveDocumentBean.isAccessRestricted(List.of(SolrConstants.OPEN_ACCESS_VALUE)));
    }

    /**
     * @see ActiveDocumentBean#isAccessRestricted(List)
     * @verifies return true when list contains a non open access condition
     */
    @Test
    void isAccessRestricted_shouldReturnTrueWhenListContainsANonOpenAccessCondition() {
        assertTrue(ActiveDocumentBean.isAccessRestricted(List.of("restricted")));
        // Mixed list with open access plus a restricting condition must still count as restricted
        assertTrue(ActiveDocumentBean.isAccessRestricted(List.of(SolrConstants.OPEN_ACCESS_VALUE, "restricted")));
    }

    /**
     * @see ActiveDocumentBean#getPIFromFieldValue(String, String)
     * @verifies match the value as a phrase
     */
    @Test
    void getPIFromFieldValue_shouldMatchTheValueAsAPhrase() throws Exception {
        ActiveDocumentBean bean = new ActiveDocumentBean();
        assertEquals(PI_KLEIUNIV, bean.getPIFromFieldValue(PI_KLEIUNIV, SolrConstants.PI));
        assertEquals(PI_KLEIUNIV, bean.getPIFromFieldValue("Universität und Technische Hochschule", "MD_TITLE"));
        // The same words in another order are no phrase match
        assertEquals("", bean.getPIFromFieldValue("Technische Hochschule Universität", "MD_TITLE"));
        assertEquals("", bean.getPIFromFieldValue("x\" OR PI:*", SolrConstants.PI));
        assertEquals("", bean.getPIFromFieldValue("*", SolrConstants.PI));
    }

    /**
     * @see ActiveDocumentBean#getPIFromFieldValue(String, String)
     * @verifies return empty string for unknown field
     */
    @Test
    void getPIFromFieldValue_shouldReturnEmptyStringForUnknownField() throws Exception {
        ActiveDocumentBean bean = new ActiveDocumentBean();
        assertEquals("", bean.getPIFromFieldValue("*", "PI:* OR PI"));
        assertEquals("", bean.getPIFromFieldValue(PI_KLEIUNIV, "MD_NOT_IN_INDEX"));
    }
}
