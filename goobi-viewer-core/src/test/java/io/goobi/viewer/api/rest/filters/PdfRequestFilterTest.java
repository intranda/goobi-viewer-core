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
package io.goobi.viewer.api.rest.filters;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.MediaIndexLookup;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.container.ContainerRequestContext;

class PdfRequestFilterTest extends AbstractDatabaseAndSolrEnabledTest {

    /** Record whose pages are all open access. */
    private static final String OPEN_ACCESS_PI = "PPN517154005";
    /** Record whose only page (00000001.tif) is restricted. */
    private static final String RESTRICTED_PI = "PPNsas1_2_194";

    /**
     * @see PdfRequestFilter#getNumAllowedPages(int,int)
     * @verifies return 0 if percentage 0
     */
    @Test
    void getNumAllowedPages_shouldReturn0IfPercentage0() throws Exception {
        Assertions.assertEquals(0, PdfRequestFilter.getNumAllowedPages(0, 10));
    }

    /**
     * @see PdfRequestFilter#getNumAllowedPages(int,int)
     * @verifies return 0 if number of pages 0
     */
    @Test
    void getNumAllowedPages_shouldReturn0IfNumberOfPages0() throws Exception {
        Assertions.assertEquals(0, PdfRequestFilter.getNumAllowedPages(50, 0));
    }

    /**
     * @see PdfRequestFilter#getNumAllowedPages(int,int)
     * @verifies return number of pages if percentage 100
     */
    @Test
    void getNumAllowedPages_shouldReturnNumberOfPagesIfPercentage100() throws Exception {
        Assertions.assertEquals(10, PdfRequestFilter.getNumAllowedPages(100, 10));
    }

    /**
     * @see PdfRequestFilter#getNumAllowedPages(int,int)
     * @verifies calculate number correctly
     */
    @Test
    void getNumAllowedPages_shouldCalculateNumberCorrectly() throws Exception {
        Assertions.assertEquals(35, PdfRequestFilter.getNumAllowedPages(35, 100));
        Assertions.assertEquals(3, PdfRequestFilter.getNumAllowedPages(35, 10));
        Assertions.assertEquals(1, PdfRequestFilter.getNumAllowedPages(19, 10));
        Assertions.assertEquals(0, PdfRequestFilter.getNumAllowedPages(9, 10));
    }

    /**
     * @verifies grant access
     */
    @Test
    void filter_shouldGrantAccess() throws IOException, PresentationException, IndexUnreachableException {
        String pi = "3550404786";

        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttributeNames()).thenReturn(Collections.enumeration(List.of("pi")));
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(session);
        Mockito.when(request.getAttribute("pi"))
                .thenReturn(pi);
        ContainerRequestContext context = Mockito.spy(ContainerRequestContext.class);

        PdfRequestFilter filter = new PdfRequestFilter(request);
        filter.filter(context);

        Mockito.verify(context, Mockito.never()).abortWith(Mockito.any());
    }

    /**
     * @verifies refuse access
     */
    @Test
    void filter_shouldRefuseAccess() throws IOException, PresentationException, IndexUnreachableException {
        String pi = "PPNsas1_2_194";

        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttributeNames()).thenReturn(Collections.enumeration(List.of("pi")));
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(session);
        Mockito.when(request.getAttribute("pi"))
                .thenReturn(pi);
        ContainerRequestContext context = Mockito.spy(ContainerRequestContext.class);

        PdfRequestFilter filter = new PdfRequestFilter(request);
        filter.filter(context);

        Mockito.verify(context).abortWith(Mockito.any());
    }

    /**
     * @see PdfRequestFilter#filterForAccessConditions(String,String,String)
     * @verifies not change the cached access permission when the download ticket is missing
     */
    @Test
    void filterForAccessConditions_shouldNotChangeTheCachedAccessPermissionWhenTheDownloadTicketIsMissing() throws Exception {
        HttpSession session = Mockito.mock(HttpSession.class);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(session);
        AccessPermission cached = AccessPermission.granted().setDownloadTicketRequired(true);

        try (MockedStatic<AccessConditionUtils> acu = Mockito.mockStatic(AccessConditionUtils.class)) {
            String priv = IPrivilegeHolder.PRIV_DOWNLOAD_PDF;
            acu.when(() -> AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId("PPN123", null, priv, request)).thenReturn(cached);
            acu.when(() -> AccessConditionUtils.isHasDownloadTicket("PPN123", session)).thenReturn(false);

            PdfRequestFilter filter = new PdfRequestFilter(request);
            Assertions.assertThrows(ServiceNotAllowedException.class, () -> filter.filterForAccessConditions("PPN123", null, priv));
            Assertions.assertTrue(cached.isGranted());
        }
    }

    /**
     * @see PdfRequestFilter#checkPageAllowed(String, String, int, int, HttpServletRequest)
     * @verifies return false if session unavailable
     */
    @Test
    void checkPageAllowed_shouldReturnFalseIfSessionUnavailable() throws Exception {
        // Request with null session should return false
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(null);

        Assertions.assertFalse(PdfRequestFilter.checkPageAllowed("PPN123", "00000001.tif", 50, 10, request));

        // Null request should also return false
        Assertions.assertFalse(PdfRequestFilter.checkPageAllowed("PPN123", "00000001.tif", 50, 10, null));
    }

    /**
     * @see PdfRequestFilter#checkPageAllowed(String, String, int, int, HttpServletRequest)
     * @verifies return false if no session attribute exists yet
     */
    @Test
    void checkPageAllowed_shouldReturnFalseIfNoSessionAttributeExistsYet() throws Exception {
        // Session exists but has no pdf_quota attribute yet; the method initializes it and then
        // checks whether the quota allows the requested page. With a 0% quota (0 pages allowed),
        // even the first page request must be rejected.
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute("pdf_quota")).thenReturn(null);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(session);

        // 0% quota means 0 allowed pages, so even with empty quota map the page is rejected
        Assertions.assertFalse(PdfRequestFilter.checkPageAllowed("PPN123", "00000001.tif", 0, 10, request));
    }

    /**
     * @see PdfRequestFilter#checkPageAllowed(String, String, int, int, HttpServletRequest)
     * @verifies return true if page already part of quota
     */
    @Test
    void checkPageAllowed_shouldReturnTrueIfPageAlreadyPartOfQuota() throws Exception {
        // Pre-populate the quota map with the requested page so the method recognizes it
        Map<String, Set<String>> quotaMap = new HashMap<>();
        Set<String> pages = new HashSet<>();
        pages.add("00000001.tif");
        quotaMap.put("PPN123", pages);

        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute("pdf_quota")).thenReturn(quotaMap);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(session);

        // Page is already in the quota set, so it should be allowed regardless of percentage
        Assertions.assertTrue(PdfRequestFilter.checkPageAllowed("PPN123", "00000001.tif", 10, 10, request));
    }

    /**
     * @see PdfRequestFilter#checkPageAllowed(String, String, int, int, HttpServletRequest)
     * @verifies return false if quota already filled
     */
    @Test
    void checkPageAllowed_shouldReturnFalseIfQuotaAlreadyFilled() throws Exception {
        // Pre-populate the quota with the maximum allowed pages (1 page at 10% of 10 total)
        Map<String, Set<String>> quotaMap = new HashMap<>();
        Set<String> pages = new HashSet<>();
        pages.add("00000001.tif");
        quotaMap.put("PPN123", pages);

        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute("pdf_quota")).thenReturn(quotaMap);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(session);

        // 10% of 10 = 1 allowed page, and 1 page is already in the set, so a new page must be rejected
        Assertions.assertFalse(PdfRequestFilter.checkPageAllowed("PPN123", "00000002.tif", 10, 10, request));
    }

    /**
     * @see PdfRequestFilter#checkPageAllowed(String, String, int, int, HttpServletRequest)
     * @verifies return true and add page to map if quota not yet filled
     */
    @Test
    void checkPageAllowed_shouldReturnTrueAndAddPageToMapIfQuotaNotYetFilled() throws Exception {
        // Start with an empty quota map so the method can add the first page
        Map<String, Set<String>> quotaMap = new HashMap<>();

        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute("pdf_quota")).thenReturn(quotaMap);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(session);

        // 50% of 10 = 5 allowed pages; quota is empty, so the page should be accepted and added
        Assertions.assertTrue(PdfRequestFilter.checkPageAllowed("PPN123", "00000001.tif", 50, 10, request));
        // Verify the page was actually added to the quota map
        Assertions.assertNotNull(quotaMap.get("PPN123"));
        Assertions.assertTrue(quotaMap.get("PPN123").contains("00000001.tif"));
    }

    /**
     * @see PdfRequestFilter#filterForDownloadQuota(String, String, List, HttpServletRequest)
     * @verifies add each page of a page pdf to the session quota
     */
    @Test
    void filterForDownloadQuota_shouldAddEachPageOfAPagePdfToTheSessionQuota() throws Exception {
        Map<String, Set<String>> quotaMap = new HashMap<>();
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute("pdf_quota")).thenReturn(quotaMap);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(session);
        try (MockedStatic<AccessConditionUtils> utils = Mockito.mockStatic(AccessConditionUtils.class, Mockito.CALLS_REAL_METHODS)) {
            // 25 percent of the 16 pages of the record
            utils.when(() -> AccessConditionUtils.getPdfDownloadQuotaForRecord(OPEN_ACCESS_PI)).thenReturn(25);
            List<String> range = List.of("00000001.tif", "00000002.tif", "00000003.tif");
            PdfRequestFilter.filterForDownloadQuota(OPEN_ACCESS_PI, null, range, request);
            Assertions.assertEquals(Set.copyOf(range), quotaMap.get(OPEN_ACCESS_PI));

            List<String> exceeding = List.of("00000004.tif", "00000005.tif");
            Assertions.assertThrows(ServiceNotAllowedException.class,
                    () -> PdfRequestFilter.filterForDownloadQuota(OPEN_ACCESS_PI, null, exceeding, request));
            PdfRequestFilter.filterForDownloadQuota(OPEN_ACCESS_PI, null, range, request);
        }
    }

    /**
     * @see PdfRequestFilter#filterForDownloadQuota(String, String, List, HttpServletRequest)
     * @verifies deny record pdf below full quota
     */
    @Test
    void filterForDownloadQuota_shouldDenyRecordPdfBelowFullQuota() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        try (MockedStatic<AccessConditionUtils> utils = Mockito.mockStatic(AccessConditionUtils.class, Mockito.CALLS_REAL_METHODS)) {
            utils.when(() -> AccessConditionUtils.getPdfDownloadQuotaForRecord(OPEN_ACCESS_PI)).thenReturn(99);
            List<String> none = List.of();
            Assertions.assertThrows(ServiceNotAllowedException.class,
                    () -> PdfRequestFilter.filterForDownloadQuota(OPEN_ACCESS_PI, null, none, request));
        }
    }

    /**
     * @see PdfRequestFilter#filter(ContainerRequestContext)
     * @verifies not decide access to page pdf resolved by the resolution filter
     */
    @Test
    void filter_shouldNotDecideAccessToPagePdfResolvedByTheResolutionFilter() throws IOException {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        // The only page of this record does not grant the page pdf privilege; the resolution filter decided otherwise
        ContainerRequestContext context = pagePdfContext(resolvedPages(RESTRICTED_PI, AccessPermission.granted(), "00000001.tif"));

        new PdfRequestFilter(request).filter(context);

        Mockito.verify(context, Mockito.never()).abortWith(Mockito.any());
    }

    /**
     * @see PdfRequestFilter#filter(ContainerRequestContext)
     * @verifies read pages of page pdf from resolution instead of request attribute
     */
    @Test
    void filter_shouldReadPagesOfPagePdfFromResolutionInsteadOfRequestAttribute() throws IOException {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_PI)).thenReturn(RESTRICTED_PI);
        Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_FILENAME)).thenReturn("unbekannt.tif$00000001.tif");
        ContainerRequestContext context =
                pagePdfContext(resolvedPages(OPEN_ACCESS_PI, AccessPermission.granted(), "00000002.tif", "00000003.tif"));

        new PdfRequestFilter(request).filter(context);

        Mockito.verify(context, Mockito.never()).abortWith(Mockito.any());
        ArgumentCaptor<Object> metsFile = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(context).setProperty(Mockito.eq("param:metsFile"), metsFile.capture());
        Assertions.assertTrue(metsFile.getValue().toString().endsWith("/" + OPEN_ACCESS_PI + ".xml"), metsFile.getValue().toString());
    }

    /**
     * @see PdfRequestFilter#filter(ContainerRequestContext)
     * @verifies refuse page pdf whose resolution is not granted
     */
    @Test
    void filter_shouldRefusePagePdfWhoseResolutionIsNotGranted() throws IOException {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        ContainerRequestContext context = pagePdfContext(resolvedPages(OPEN_ACCESS_PI, AccessPermission.denied(), "00000001.tif"));

        new PdfRequestFilter(request).filter(context);

        Mockito.verify(context).abortWith(Mockito.any());
    }

    private static ResolvedMediaFile resolvedPages(String pi, AccessPermission access, String... names) {
        List<Path> paths = Arrays.stream(names).map(name -> Path.of("/data/media", pi, name)).toList();
        return new ResolvedMediaFile(pi, MediaFileKind.PAGE_PDF, List.of(names), paths, null, access, RequiredPrivileges.of(), true);
    }

    private static ContainerRequestContext pagePdfContext(ResolvedMediaFile resolved) {
        ContainerRequestContext context = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(context.getProperty(MediaFiles.PROPERTY)).thenReturn(resolved);
        return context;
    }

    private static ContainerRequestContext propertyContext(Map<String, Object> properties) {
        ContainerRequestContext context = Mockito.mock(ContainerRequestContext.class);
        Mockito.doAnswer(invocation -> properties.put(invocation.getArgument(0), invocation.getArgument(1)))
                .when(context)
                .setProperty(Mockito.anyString(), Mockito.any());
        return context;
    }

    /**
     * @see PdfRequestFilter#addPagePdfParameters(String, HttpServletRequest, ContainerRequestContext, MediaIndexLookup)
     * @verifies pass division of record
     */
    @Test
    void addPagePdfParameters_shouldPassDivisionOfRecord() throws Exception {
        MediaIndexLookup lookup = Mockito.mock(MediaIndexLookup.class);
        Mockito.when(lookup.hasStructureElement("PPN1", "LOG_0003")).thenReturn(true);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getParameter(PdfRequestFilter.PARAM_DIVISION)).thenReturn("LOG_0003");
        Map<String, Object> properties = new HashMap<>();

        PdfRequestFilter.addPagePdfParameters("PPN1", request, propertyContext(properties), lookup);
        Assertions.assertEquals("LOG_0003", properties.get(PdfRequestFilter.PROPERTY_DIVISION));
    }

    /**
     * @see PdfRequestFilter#addPagePdfParameters(String, HttpServletRequest, ContainerRequestContext, MediaIndexLookup)
     * @verifies drop unknown or injected division
     */
    @Test
    void addPagePdfParameters_shouldDropUnknownOrInjectedDivision() throws Exception {
        MediaIndexLookup lookup = Mockito.mock(MediaIndexLookup.class);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        for (String division : new String[] { "LOG_9999", "LOG_0003\" OR PI:*", "../../x", "" }) {
            Mockito.when(request.getParameter(PdfRequestFilter.PARAM_DIVISION)).thenReturn(division);
            Map<String, Object> properties = new HashMap<>();
            PdfRequestFilter.addPagePdfParameters("PPN1", request, propertyContext(properties), lookup);
            Assertions.assertFalse(properties.containsKey(PdfRequestFilter.PROPERTY_DIVISION), division);
        }
    }

    /**
     * @see PdfRequestFilter#addPagePdfParameters(String, HttpServletRequest, ContainerRequestContext, MediaIndexLookup)
     * @verifies set pdf source use from configuration
     */
    @Test
    void addPagePdfParameters_shouldSetPdfSourceUseFromConfiguration() throws Exception {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        for (String value : new String[] { null, "junk", "1", "" }) {
            Mockito.when(request.getParameter("usePdfSource")).thenReturn(value);
            Map<String, Object> properties = new HashMap<>();
            PdfRequestFilter.addPagePdfParameters("PPN1", request, propertyContext(properties), Mockito.mock(MediaIndexLookup.class));
            Assertions.assertEquals(Boolean.toString(DataManager.getInstance().getConfiguration().isUsePdfSourceForPagePdfs()),
                    properties.get(PdfRequestFilter.PROPERTY_USE_PDF_SOURCE), value);
        }
    }

    /**
     * @see PdfRequestFilter#addPagePdfParameters(String, HttpServletRequest, ContainerRequestContext, MediaIndexLookup)
     * @verifies set pdf source use from strictly parsed request parameter
     */
    @Test
    void addPagePdfParameters_shouldSetPdfSourceUseFromStrictlyParsedRequestParameter() throws Exception {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        for (String value : new String[] { "true", "FALSE" }) {
            Mockito.when(request.getParameter("usePdfSource")).thenReturn(value);
            Map<String, Object> properties = new HashMap<>();
            PdfRequestFilter.addPagePdfParameters("PPN1", request, propertyContext(properties), Mockito.mock(MediaIndexLookup.class));
            Assertions.assertEquals(value.toLowerCase(), properties.get(PdfRequestFilter.PROPERTY_USE_PDF_SOURCE));
        }
    }

    /**
     * @see PdfRequestFilter#parseUsePdfSource(String, boolean)
     * @verifies parse true and false
     */
    @Test
    void parseUsePdfSource_shouldParseTrueAndFalse() {
        Assertions.assertTrue(PdfRequestFilter.parseUsePdfSource("true", false));
        Assertions.assertTrue(PdfRequestFilter.parseUsePdfSource("TRUE", false));
        Assertions.assertFalse(PdfRequestFilter.parseUsePdfSource("false", true));
    }

    /**
     * @see PdfRequestFilter#parseUsePdfSource(String, boolean)
     * @verifies return default for missing or other value
     */
    @Test
    void parseUsePdfSource_shouldReturnDefaultForMissingOrOtherValue() {
        for (String value : new String[] { null, "", "junk", "yes", "1", "true ", "file:///etc" }) {
            Assertions.assertTrue(PdfRequestFilter.parseUsePdfSource(value, true), value);
            Assertions.assertFalse(PdfRequestFilter.parseUsePdfSource(value, false), value);
        }
    }
}
