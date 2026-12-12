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
package io.goobi.viewer.exceptions;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.faces.convert.ConverterException;

import com.ocpsoft.pretty.PrettyException;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.faces.application.Application;
import jakarta.faces.application.NavigationHandler;
import jakarta.faces.context.ExceptionHandler;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.event.ExceptionQueuedEvent;
import jakarta.faces.event.ExceptionQueuedEventContext;
import jakarta.faces.event.PhaseId;
import jakarta.servlet.http.HttpSession;

import org.apache.solr.common.SolrException;
import org.apache.solr.common.SolrException.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import io.goobi.viewer.managedbeans.ContextMocker;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.managedbeans.utils.BeanUtils;

class MyExceptionHandlerTest {

    @AfterEach
    void tearDown() {
        FacesContext fc = FacesContext.getCurrentInstance();
        if (fc != null) {
            fc.release();
        }
    }

    /**
     * When the response is already committed, MyExceptionHandler must not access Flash at all.
     * Accessing flash.put() on a committed response causes Mojarra to attempt setting a Set-Cookie
     * header, triggering JSF1095 warnings.
     * @verifies not use flash when response committed
     */
    @Test
    void handle_shouldNotUseFlashWhenResponseCommitted() throws Exception {
        FacesContext mockFc = ContextMocker.mockFacesContext();
        ExternalContext mockEc = mockFc.getExternalContext();

        when(mockFc.getCurrentPhaseId()).thenReturn(PhaseId.INVOKE_APPLICATION);
        when(mockEc.isResponseCommitted()).thenReturn(true);
        when(mockEc.getRequestMap()).thenReturn(new HashMap<>());

        MyExceptionHandler handler = new MyExceptionHandler(buildWrappedHandlerWith(mockFc, new RuntimeException("test error")));
        handler.handle();

        verify(mockEc, never()).getFlash();
        verify(mockFc).responseComplete();
    }

    /**
     * When the response is not yet committed, session attributes must be set and a redirect must be triggered.
     * @verifies response not committed uses session
     */
    @Test
    void handle_shouldResponseNotCommittedUsesSession() throws Exception {
        FacesContext mockFc = ContextMocker.mockFacesContext();
        ExternalContext mockEc = mockFc.getExternalContext();
        HttpSession mockSession = mock(HttpSession.class);
        Application mockApp = mock(Application.class);
        NavigationHandler mockNav = mock(NavigationHandler.class);

        when(mockFc.getCurrentPhaseId()).thenReturn(PhaseId.INVOKE_APPLICATION);
        when(mockEc.isResponseCommitted()).thenReturn(false);
        when(mockEc.getRequestMap()).thenReturn(new HashMap<>());
        when(mockEc.getSession(true)).thenReturn(mockSession);
        when(mockFc.getApplication()).thenReturn(mockApp);
        when(mockApp.getNavigationHandler()).thenReturn(mockNav);

        MyExceptionHandler handler = new MyExceptionHandler(buildWrappedHandlerWith(mockFc, new RuntimeException("test error")));
        handler.handle();

        verify(mockEc, never()).getFlash();
        verify(mockSession).setAttribute(eq("errorType"), any());
        verify(mockSession).setAttribute(eq("errorDetails"), any());
    }

    /**
     * @verifies not throw if session invalidated during nav helper access
     * @see MyExceptionHandler#putNavigationState(Map<String, Object>, HttpSession)
     */
    @Test
    void putNavigationState_shouldNotThrowIfSessionInvalidatedDuringNavHelperAccess() {
        HttpSession mockSession = mock(HttpSession.class);
        NavigationHelper mockNav = mock(NavigationHelper.class);
        Map<String, Object> requestMap = new HashMap<>();

        // Simulate a Weld CDI proxy calling getAttribute() on an invalidated session
        when(mockNav.getCurrentUrl()).thenThrow(new IllegalStateException("getAttribute: Session already invalidated"));

        try (MockedStatic<BeanUtils> beanUtils = mockStatic(BeanUtils.class)) {
            beanUtils.when(BeanUtils::getNavigationHelper).thenReturn(mockNav);

            MyExceptionHandler handler = new MyExceptionHandler(mock(ExceptionHandler.class));
            assertDoesNotThrow(() -> handler.putNavigationState(requestMap, mockSession));
        }

        verify(mockSession, never()).setAttribute(eq("sourceUrl"), any());
        assertFalse(requestMap.containsKey("sourceUrl"));
    }

    /**
     * A PrettyException wrapping a ConverterException (e.g. non-numeric page number in URL path)
     * must be handled as an invalid URL — downgraded to WARN, not logged as ERROR.
     * The handler must redirect to an error page rather than crashing.
     * @verifies pretty exception with converter exception treated as invalid url
     */
    @Test
    void handle_shouldPrettyExceptionWithConverterExceptionTreatedAsInvalidUrl() throws Exception {
        FacesContext mockFc = ContextMocker.mockFacesContext();
        ExternalContext mockEc = mockFc.getExternalContext();
        HttpSession mockSession = mock(HttpSession.class);
        Application mockApp = mock(Application.class);
        NavigationHandler mockNav = mock(NavigationHandler.class);

        Map<String, Object> requestMap = new HashMap<>();
        when(mockFc.getCurrentPhaseId()).thenReturn(PhaseId.RESTORE_VIEW);
        when(mockEc.isResponseCommitted()).thenReturn(false);
        when(mockEc.getRequestMap()).thenReturn(requestMap);
        when(mockEc.getSession(true)).thenReturn(mockSession);
        when(mockFc.getApplication()).thenReturn(mockApp);
        when(mockApp.getNavigationHandler()).thenReturn(mockNav);

        // Reproduce the exception chain caused by a non-integer URL segment like "+(foo)"
        NumberFormatException nfe = new NumberFormatException("For input string: \"+(foo)\"");
        ConverterException ce = new ConverterException("j_id2: '+(foo)' must be a number", nfe);
        PrettyException prettyEx = new PrettyException(
                "PrettyFaces: Exception occurred while processing <cmsOpenPage5:#{searchBean.currentPage}> for URL </cms/199/-/-/+(foo)/1/>",
                ce);

        MyExceptionHandler handler = new MyExceptionHandler(buildWrappedHandlerWith(mockFc, prettyEx));
        handler.handle();

        // Must redirect to error page — not crash with an unhandled exception
        verify(mockNav).handleNavigation(eq(mockFc), eq(null), any());
        // Must set errorType session attribute (handleError was called)
        verify(mockSession).setAttribute(eq("errorType"), any());
        // Must populate errMsg with the root cause message so it appears in technical details
        assertEquals("For input string: \"+(foo)\"", requestMap.get("errMsg"));
    }

    /**
     * A PrettyException wrapping a StringIndexOutOfBoundsException (e.g. a malformed facet value
     * in a CMS page URL) must be handled as an invalid URL — downgraded to WARN, not logged as ERROR.
     * The handler must redirect to an error page rather than crashing.
     * @verifies pretty exception with string index out of bounds exception treated as invalid url
     */
    @Test
    void handle_shouldPrettyExceptionWithStringIndexOutOfBoundsExceptionTreatedAsInvalidUrl() throws Exception {
        FacesContext mockFc = ContextMocker.mockFacesContext();
        ExternalContext mockEc = mockFc.getExternalContext();
        HttpSession mockSession = mock(HttpSession.class);
        Application mockApp = mock(Application.class);
        NavigationHandler mockNav = mock(NavigationHandler.class);

        Map<String, Object> requestMap = new HashMap<>();
        when(mockFc.getCurrentPhaseId()).thenReturn(PhaseId.RESTORE_VIEW);
        when(mockEc.isResponseCommitted()).thenReturn(false);
        when(mockEc.getRequestMap()).thenReturn(requestMap);
        when(mockEc.getSession(true)).thenReturn(mockSession);
        when(mockFc.getApplication()).thenReturn(mockApp);
        when(mockApp.getNavigationHandler()).thenReturn(mockNav);

        // Reproduce the exception chain caused by a crafted facet value that produces
        // an empty string after wildcard-stripping, triggering charAt(0) on empty string
        StringIndexOutOfBoundsException sioobe = new StringIndexOutOfBoundsException("String index out of range: 0");
        PrettyException prettyEx = new PrettyException(
                "PrettyFaces: Exception occurred while processing <cmsFacetedSearch:#{facetBean.currentFacets}> for URL </cms/search/*/>",
                sioobe);

        MyExceptionHandler handler = new MyExceptionHandler(buildWrappedHandlerWith(mockFc, prettyEx));
        handler.handle();

        // Must redirect to error page — not crash with an unhandled exception
        verify(mockNav).handleNavigation(eq(mockFc), eq(null), any());
        // Must set errorType session attribute (handleError was called)
        verify(mockSession).setAttribute(eq("errorType"), any());
        // errMsg must be null — this handler calls handleError(null, "general_no_url")
        assertEquals(null, requestMap.get("errMsg"));
    }

    /**
     * A ConcurrentModificationException anywhere in the cause chain must be recognised by the
     * dedicated diagnostic branch: it must still redirect to the generic error page but the
     * diagnostic context helper must run without throwing.
     * @verifies handle concurrent modification exception and redirect to error page
     */
    @Test
    void handle_shouldHandleConcurrentModificationExceptionAndRedirectToErrorPage() throws Exception {
        FacesContext mockFc = ContextMocker.mockFacesContext();
        ExternalContext mockEc = mockFc.getExternalContext();
        HttpSession mockSession = mock(HttpSession.class);
        Application mockApp = mock(Application.class);
        NavigationHandler mockNav = mock(NavigationHandler.class);

        Map<String, Object> requestMap = new HashMap<>();
        when(mockFc.getCurrentPhaseId()).thenReturn(PhaseId.RENDER_RESPONSE);
        when(mockEc.isResponseCommitted()).thenReturn(false);
        when(mockEc.getRequestMap()).thenReturn(requestMap);
        when(mockEc.getSession(true)).thenReturn(mockSession);
        when(mockFc.getApplication()).thenReturn(mockApp);
        when(mockApp.getNavigationHandler()).thenReturn(mockNav);

        ConcurrentModificationException cme = new ConcurrentModificationException();
        MyExceptionHandler handler = new MyExceptionHandler(buildWrappedHandlerWith(mockFc, cme));
        handler.handle();

        verify(mockNav).handleNavigation(eq(mockFc), eq(null), any());
        verify(mockSession).setAttribute(eq("errorType"), eq("general"));
        assertEquals("ConcurrentModificationException: null", requestMap.get("errMsg"));
    }

    /**
     * A generic exception (e.g. an NPE surfacing from third-party rendering code) must still be
     * handled by the catch-all branch: it must redirect to the generic error page and the
     * diagnostic context helper attached to its log line must run without throwing, even against
     * a bare mock FacesContext that stubs none of the diagnostic accessors.
     * @verifies handle generic exception with diagnostic context and redirect to error page
     */
    @Test
    void handle_shouldHandleGenericExceptionWithDiagnosticContextAndRedirectToErrorPage() throws Exception {
        FacesContext mockFc = ContextMocker.mockFacesContext();
        ExternalContext mockEc = mockFc.getExternalContext();
        HttpSession mockSession = mock(HttpSession.class);
        Application mockApp = mock(Application.class);
        NavigationHandler mockNav = mock(NavigationHandler.class);

        Map<String, Object> requestMap = new HashMap<>();
        when(mockFc.getCurrentPhaseId()).thenReturn(PhaseId.RENDER_RESPONSE);
        when(mockEc.isResponseCommitted()).thenReturn(false);
        when(mockEc.getRequestMap()).thenReturn(requestMap);
        when(mockEc.getSession(true)).thenReturn(mockSession);
        when(mockFc.getApplication()).thenReturn(mockApp);
        when(mockApp.getNavigationHandler()).thenReturn(mockNav);

        // Reproduce a message-less NPE, as thrown by Mojarra's AjaxBehaviorRenderer
        NullPointerException npe = new NullPointerException();
        MyExceptionHandler handler = new MyExceptionHandler(buildWrappedHandlerWith(mockFc, npe));
        assertDoesNotThrow(handler::handle);

        verify(mockNav).handleNavigation(eq(mockFc), eq(null), any());
        verify(mockSession).setAttribute(eq("errorType"), eq("general"));
        assertEquals("NullPointerException: null", requestMap.get("errMsg"));
    }

    /**
     * @see MyExceptionHandler#handle()
     * @verifies not show index error message on error page
     */
    @Test
    void handle_shouldNotShowIndexErrorMessageOnErrorPage() throws Exception {
        FacesContext mockFc = ContextMocker.mockFacesContext();
        ExternalContext mockEc = mockFc.getExternalContext();
        HttpSession mockSession = mock(HttpSession.class);
        Application mockApp = mock(Application.class);
        NavigationHandler mockNav = mock(NavigationHandler.class);

        Map<String, Object> requestMap = new HashMap<>();
        when(mockFc.getCurrentPhaseId()).thenReturn(PhaseId.RENDER_RESPONSE);
        when(mockEc.isResponseCommitted()).thenReturn(false);
        when(mockEc.getRequestMap()).thenReturn(requestMap);
        when(mockEc.getSession(true)).thenReturn(mockSession);
        when(mockFc.getApplication()).thenReturn(mockApp);
        when(mockApp.getNavigationHandler()).thenReturn(mockNav);

        SolrException solrError = new SolrException(ErrorCode.BAD_REQUEST, "Error from server at http://solr.example:8983/solr/current/select");
        PresentationException e = new PresentationException("Bad query.", solrError);
        MyExceptionHandler handler = new MyExceptionHandler(buildWrappedHandlerWith(mockFc, e));
        assertDoesNotThrow(handler::handle);

        verify(mockNav).handleNavigation(eq(mockFc), eq(null), any());
        verify(mockSession).setAttribute(eq("errorType"), eq("general"));
        verify(mockSession).setAttribute(eq("errorDetails"), eq(null));
        assertNull(requestMap.get("errMsg"));
    }

    /**
     * When no Facelet-derived exception is present in the cause chain, the helper must return
     * {@code null} rather than guessing or throwing.
     *
     * <p>Note: a positive test is not feasible against the public Jakarta Faces API — neither
     * {@link jakarta.faces.view.facelets.TagException} nor
     * {@link jakarta.faces.view.facelets.FaceletException} expose a public {@code getLocation()}
     * method. The helper targets Mojarra-internal exception types (e.g.
     * {@code com.sun.faces.facelets.tag.TagAttributeException}) that expose it via reflection;
     * those live in the runtime artifact, not on the test classpath.</p>
     *
     * @verifies return null when no facelet exception present
     * @see MyExceptionHandler#findFaceletLocation(Throwable)
     */
    @Test
    void findFaceletLocation_shouldReturnNullWhenNoFaceletExceptionPresent() {
        Throwable chain = new RuntimeException("outer", new IllegalStateException("inner",
                new ConcurrentModificationException()));
        assertNull(MyExceptionHandler.findFaceletLocation(chain));
    }

    private static ExceptionHandler buildWrappedHandlerWith(FacesContext facesContext, Throwable throwable) {
        ExceptionQueuedEventContext eventContext = new ExceptionQueuedEventContext(facesContext, throwable);
        ExceptionQueuedEvent event = new ExceptionQueuedEvent(facesContext, eventContext);
        List<ExceptionQueuedEvent> queue = new ArrayList<>(List.of(event));

        ExceptionHandler wrappedHandler = mock(ExceptionHandler.class);
        when(wrappedHandler.getUnhandledExceptionQueuedEvents()).thenReturn(queue);
        return wrappedHandler;
    }
}
