package io.goobi.viewer.api.rest.filters;

import java.io.IOException;
import java.net.URI;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import org.springframework.mock.web.MockHttpServletRequest;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.v1.records.media.RecordsFilesImageResource;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.SolrSearchIndex;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Response;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageRequestFilterTest {

    private final static String PI = "12345";
    private final static String FILENAME = "12345";
    private final static String REQUEST_URL = "/api/v1/records/" + PI + "/files/images/" + FILENAME + "/full/max/0/default.jpg";
    private final static String FORWARD_URL = "/api/v1/records/" + PI + "/files/images/" + FILENAME + ".tif/full/max/0/default.jpg";

    /**
     * @verifies forward to canonical url
     */
    @Test
    void filter_shouldForwardToCanonicalUrl() throws IOException, PresentationException, IndexUnreachableException {

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        SolrSearchIndex searchIndex = Mockito.mock(SolrSearchIndex.class);
        ImageRequestFilter filter = new ImageRequestFilter(request, searchIndex);

        ContainerRequestContext requestContext = Mockito.mock(ContainerRequestContext.class);

        Mockito.when(searchIndex.getFilename(PI, FILENAME)).thenReturn(Optional.of(FILENAME + ".tif"));
        Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_PI)).thenReturn(PI);
        Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_FILENAME)).thenReturn(FILENAME);
        Mockito.when(request.getRequestURI()).thenReturn(REQUEST_URL);

        filter.filter(requestContext);

        ArgumentCaptor<Response> responseCaptor = ArgumentCaptor.forClass(Response.class);
        Mockito.verify(requestContext, Mockito.times(1)).abortWith(responseCaptor.capture());
        assertEquals(Response.Status.FOUND.getStatusCode(), responseCaptor.getValue().getStatus());
        assertEquals(URI.create(FORWARD_URL), responseCaptor.getValue().getLocation());
    }

    /**
     * @see ImageRequestFilter#filter(ContainerRequestContext)
     * @verifies abort with 302 and resolved filename when filename is a page number
     */
    @Test
    void filter_shouldAbortWith302AndResolvedFilenameWhenFilenameIsAPageNumber()
            throws IOException, PresentationException, IndexUnreachableException {
        String pageNumber = "2";
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        SolrSearchIndex searchIndex = Mockito.mock(SolrSearchIndex.class);
        ImageRequestFilter filter = new ImageRequestFilter(request, searchIndex);
        ContainerRequestContext requestContext = Mockito.mock(ContainerRequestContext.class);

        Mockito.when(searchIndex.getFilename(PI, pageNumber)).thenReturn(Optional.of("00000002.tif"));
        Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_PI)).thenReturn(PI);
        Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_FILENAME)).thenReturn(pageNumber);
        Mockito.when(request.getRequestURI()).thenReturn("/api/v1/records/" + PI + "/files/images/2/full/max/0/default.jpg");

        filter.filter(requestContext);

        ArgumentCaptor<Response> responseCaptor = ArgumentCaptor.forClass(Response.class);
        Mockito.verify(requestContext, Mockito.times(1)).abortWith(responseCaptor.capture());
        assertEquals(302, responseCaptor.getValue().getStatus());
        assertEquals(URI.create("/api/v1/records/12345/files/images/00000002.tif/full/max/0/default.jpg"),
                responseCaptor.getValue().getLocation());
        Mockito.verify(request).setAttribute(FilterTools.ATTRIBUTE_FILENAME, "00000002.tif");
    }

    /**
     * Regression guard: real production logs showed crawler hits with 13-digit numeric "image
     * orders" (ms-epoch-shaped) like 1563951015211. The \d+ regex lets them through, but
     * Integer.parseInt overflows. The catch must swallow the NumberFormatException and return
     * null instead of bubbling up.
     *
     * @see ImageRequestFilter#forwardToCanonicalUrl(String, String, HttpServletRequest)
     * @verifies return null and not throw when numeric image order exceeds Integer range
     */
    @Test
    void forwardToCanonicalUrl_shouldReturnNullAndNotThrowWhenNumericImageOrderExceedsIntegerRange()
            throws IOException, PresentationException, IndexUnreachableException {

        String oversizedOrder = "1563951015211";

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        SolrSearchIndex searchIndex = Mockito.mock(SolrSearchIndex.class);
        ImageRequestFilter filter = new ImageRequestFilter(request, searchIndex);

        // First lookup (by filename) yields nothing, falling through to the numeric branch
        // where Integer.parseInt will overflow.
        Mockito.when(searchIndex.getFilename(PI, oversizedOrder)).thenReturn(Optional.empty());

        String result = filter.forwardToCanonicalUrl(PI, oversizedOrder, request);

        assertNull(result);
        // Numeric overload must never be invoked because the parse fails before that point.
        Mockito.verify(searchIndex, Mockito.never()).getFilename(Mockito.eq(PI), Mockito.anyInt());
    }

    /**
     * @see ImageRequestFilter#isRemoteSource(String)
     * @verifies accept http urls only
     */
    @Test
    void isRemoteSource_shouldAcceptHttpUrlsOnly() {
        assertTrue(ImageRequestFilter.isRemoteSource("https://example.org/image.jpg"));
        assertTrue(ImageRequestFilter.isRemoteSource("HTTP:U002FU002Fexample.orgU002Fimage.jpg"));
        assertFalse(ImageRequestFilter.isRemoteSource("00000001.tif"));
        assertFalse(ImageRequestFilter.isRemoteSource("file:///opt/digiverso/viewer/data/1/media/PPN123/00000001.tif"));
        assertFalse(ImageRequestFilter.isRemoteSource(null));
    }

    /**
     * @see ImageRequestFilter#filter(ContainerRequestContext)
     * @verifies not look up names of media file routes
     */
    @Test
    void filter_shouldNotLookUpNamesOfMediaFileRoutes() throws Exception {
        DataManager.getInstance().injectConfiguration(new Configuration(AbstractTest.TEST_CONFIG_PATH));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(FilterTools.ATTRIBUTE_PI, PI);
        request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, "x OR PI_TOPSTRUCT:*");
        SolrSearchIndex searchIndex = Mockito.mock(SolrSearchIndex.class);
        ResourceInfo resourceInfo = Mockito.mock(ResourceInfo.class);
        Mockito.when(resourceInfo.getResourceMethod()).thenReturn(RecordsFilesImageResource.class.getMethod("getImage", String.class,
                String.class, String.class, String.class, String.class));
        ContainerRequestContext requestContext = Mockito.mock(ContainerRequestContext.class);

        new ImageRequestFilter(request, resourceInfo, searchIndex).filter(requestContext);

        Mockito.verifyNoInteractions(searchIndex);
        Mockito.verify(requestContext, Mockito.never()).abortWith(Mockito.any());
    }

    /**
     * @see ImageRequestFilter#filter(ContainerRequestContext)
     * @verifies never disclose content location of local files
     */
    @Test
    void filter_shouldNeverDiscloseContentLocationOfLocalFiles() throws Exception {
        DataManager.getInstance().injectConfiguration(new Configuration(AbstractTest.TEST_CONFIG_PATH));
        assertTrue(DataManager.getInstance().getConfiguration().isDiscloseImageContentLocation());
        for (String imageName : new String[] { "00000001.tif", "file:///opt/digiverso/viewer/cms_media/x.jpg", null }) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setAttribute(FilterTools.ATTRIBUTE_FILENAME, imageName);
            ContainerRequestContext requestContext = Mockito.mock(ContainerRequestContext.class);
            new ImageRequestFilter(request, null, Mockito.mock(SolrSearchIndex.class)).filter(requestContext);
            Mockito.verify(requestContext).setProperty("param:disclose-content-location", "false");
        }
    }
}
