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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.model.ErrorMessage;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.core.UriInfo;

class MediaFileResolutionFilterTest extends AbstractTest {

    private static final String PI = "mediatest_open";
    private static final String BASE_URI = "http://localhost/api/v1/";
    private static final String SERVER_PATH = "/opt/digiverso/viewer/data/1/media/mediatest_open/x.jpg";
    private static final String SOLR_QUERY = "+PI_TOPSTRUCT:mediatest_open +FILENAME:x.jpg";

    private HttpServletRequest servletRequest;
    private ResourceInfo resourceInfo;
    private MediaFileResolver resolver;
    private MediaIndexLookup lookup;
    private boolean viewLimitAllows;
    private MediaFileResolutionFilter filter;
    private ContainerRequestContext ctx;
    private Map<String, Object> properties;
    private MultivaluedMap<String, String> rawParams;
    private MultivaluedMap<String, String> decodedParams;

    /**
     * Resource whose methods stand for bound routes. Not public, so that package scanning of the application does not register it.
     */
    @jakarta.ws.rs.Path("/records/{pi}/files/images/{filename}")
    private static class TestImageResource {

        @GET
        @jakarta.ws.rs.Path("/{region}/{size}/{rotation}/{quality}.{format}")
        @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
        String image() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/info.json")
        @Produces({ "application/ld+json", MediaType.APPLICATION_JSON })
        @ImageInfoBinding
        @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
        String info() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/info.xml")
        @Produces(MediaType.APPLICATION_XML)
        @ImageInfoBinding
        @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
        String infoXml() {
            return "";
        }

        @GET
        @Produces(MediaType.APPLICATION_JSON)
        @ImageInfoBinding
        @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
        String root() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/full.pdf")
        @MediaFileBinding(kind = MediaFileKind.PAGE_PDF)
        String pdf() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/media")
        @MediaFileBinding(kind = MediaFileKind.MEDIA_DOWNLOAD)
        String media() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/source")
        @MediaFileBinding(kind = MediaFileKind.SOURCE)
        String source() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/resources/{taskId}")
        @MediaFileBinding(kind = MediaFileKind.EXTERNAL_RESOURCE)
        String resource() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/audio")
        @MediaFileBinding(kind = MediaFileKind.AUDIO)
        String audio() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/{subfolder}/{auxfilename}")
        @MediaFileBinding(kind = MediaFileKind.OBJECT_3D_AUX)
        String companion() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/alto")
        @MediaFileBinding(kind = MediaFileKind.ALTO)
        String alto() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/alto.zip")
        @MediaFileBinding(kind = MediaFileKind.ALTO, param = MediaFileBinding.NO_FILE_NAME)
        String recordAlto() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/tei/{lang}")
        @MediaFileBinding(kind = MediaFileKind.TEI, param = MediaFileBinding.NO_FILE_NAME)
        String recordTei() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/cmdi")
        @MediaFileBinding(kind = MediaFileKind.CMDI)
        String cmdi() {
            return "";
        }

        @GET
        @jakarta.ws.rs.Path("/external/info.json")
        @Produces({ "application/ld+json", MediaType.APPLICATION_JSON })
        @ImageInfoBinding
        @MediaFileBinding(kind = MediaFileKind.EXTERNAL_IMAGE)
        String externalInfo() {
            return "";
        }
    }

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        servletRequest = TestUtils.mockHttpServletRequest();
        resourceInfo = mock(ResourceInfo.class);
        resolver = mock(MediaFileResolver.class);
        lookup = mock(MediaIndexLookup.class);
        viewLimitAllows = true;
        filter = new MediaFileResolutionFilter(servletRequest, resourceInfo, resolver, lookup, (pi, request) -> viewLimitAllows);
        properties = new HashMap<>();
        rawParams = new MultivaluedHashMap<>();
        decodedParams = new MultivaluedHashMap<>();

        UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getPathParameters(false)).thenReturn(rawParams);
        when(uriInfo.getPathParameters(true)).thenReturn(decodedParams);
        when(uriInfo.getPathParameters()).thenReturn(decodedParams);
        when(uriInfo.getBaseUriBuilder()).thenAnswer(invocation -> UriBuilder.fromUri(BASE_URI));
        when(uriInfo.getRequestUri()).thenAnswer(invocation -> URI.create(BASE_URI + "records/" + PI + "/files/images/"
                + rawParams.getFirst("filename") + "/full/max/0/default.jpg?iiif_version=3"));
        ctx = mock(ContainerRequestContext.class);
        when(ctx.getUriInfo()).thenReturn(uriInfo);
        when(ctx.getProperty(any())).thenAnswer(invocation -> properties.get(invocation.getArgument(0, String.class)));
        doAnswer(invocation -> properties.put(invocation.getArgument(0), invocation.getArgument(1)))
                .when(ctx)
                .setProperty(any(), any());
    }

    private void route(String methodName) throws NoSuchMethodException {
        Method method = TestImageResource.class.getDeclaredMethod(methodName);
        when(resourceInfo.getResourceMethod()).thenReturn(method);
        doReturn(TestImageResource.class).when(resourceInfo).getResourceClass();
    }

    private void imageRequest(String rawName, String decodedName, String region, String size) throws NoSuchMethodException {
        route("image");
        param("pi", PI, PI);
        param("filename", rawName, decodedName);
        param("region", region, region);
        param("size", size, size);
        param("rotation", "0", "0");
        param("quality", "default", "default");
        param("format", "jpg", "jpg");
    }

    private void param(String name, String raw, String decoded) {
        rawParams.putSingle(name, raw);
        decodedParams.putSingle(name, decoded);
    }

    private static ResolvedMediaFile resolved(MediaFileKind kind, String name, AccessPermission access) {
        return new ResolvedMediaFile(PI, kind, List.of(name), List.of(Path.of(SERVER_PATH)), null, access, RequiredPrivileges.of(), true);
    }

    private Response abortResponse() {
        ArgumentCaptor<Response> captor = ArgumentCaptor.forClass(Response.class);
        verify(ctx).abortWith(captor.capture());
        return captor.getValue();
    }

    private static void assertGenericError(Response response, int status) {
        assertEquals(status, response.getStatus());
        assertNull(response.getHeaderString(HttpHeaders.CONTENT_LOCATION));
        ErrorMessage body = assertInstanceOf(ErrorMessage.class, response.getEntity());
        assertEquals(status, body.getStatus());
        assertNotNull(body.getMessage());
        assertFalse(body.getMessage().contains("/"), body.getMessage());
        assertFalse(body.getMessage().contains("PI_TOPSTRUCT"), body.getMessage());
        assertFalse(body.getMessage().contains(PI), body.getMessage());
        assertNull(body.getStackTrace());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 400 for invalid name
     */
    @Test
    void filter_shouldAbort400ForInvalidName() throws Exception {
        imageRequest("a%2F..", "a/..", "full", "max");
        when(resolver.resolve(any())).thenThrow(new InvalidMediaFileNameException("File name contains a forbidden character: " + SERVER_PATH));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 400);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 404 for not found
     */
    @Test
    void filter_shouldAbort404ForNotFound() throws Exception {
        imageRequest("x.jpg", "x.jpg", "full", "max");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException(SERVER_PATH + " " + SOLR_QUERY));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 404);
        assertNull(properties.get(MediaFiles.PROPERTY));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 403 for denied
     */
    @Test
    void filter_shouldAbort403ForDenied() throws Exception {
        imageRequest("x.jpg", "x.jpg", "full", "max");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.denied()));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 403);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 503 when index unreachable
     */
    @Test
    void filter_shouldAbort503WhenIndexUnreachable() throws Exception {
        imageRequest("x.jpg", "x.jpg", "full", "max");
        when(resolver.resolve(any())).thenThrow(new IndexUnreachableException("http://localhost:8983/solr " + SOLR_QUERY));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 503);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 500 without message for io exception
     */
    @Test
    void filter_shouldAbort500WithoutMessageForIoException() throws Exception {
        imageRequest("x.jpg", "x.jpg", "full", "max");
        when(resolver.resolve(any())).thenThrow(new IOException(SERVER_PATH));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 500);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 400 for invalid pi
     */
    @Test
    void filter_shouldAbort400ForInvalidPi() throws Exception {
        imageRequest("x.jpg", "x.jpg", "full", "max");
        param("pi", "a%2F..", "a/..");
        filter.filter(ctx);
        assertGenericError(abortResponse(), 400);
        verify(resolver, never()).resolve(any());
    }

    private void infoRequest(String methodName, String rawName) throws NoSuchMethodException {
        route(methodName);
        param("pi", PI, PI);
        param("filename", rawName, rawName);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies pass denied info json to resource
     */
    @Test
    void filter_shouldPassDeniedInfoJsonToResource() throws Exception {
        infoRequest("info", "x.jpg");
        ResolvedMediaFile denied = resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.denied());
        when(resolver.resolve(any())).thenReturn(denied);
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
        assertSame(denied, properties.get(MediaFiles.PROPERTY));
        assertSame(denied, MediaFiles.requireForInfo(ctx));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies resolve external image without the host of the request
     */
    @Test
    void filter_shouldResolveExternalImageWithoutTheHostOfTheRequest() throws Exception {
        route("externalInfo");
        param("filename", "http:U002FU002Fexample.orgU002Fa%20b.jpg", "http:U002FU002Fexample.orgU002Fa b.jpg");
        when(servletRequest.getScheme()).thenReturn("https");
        when(servletRequest.getServerName()).thenReturn("attacker.example");
        when(servletRequest.getServerPort()).thenReturn(443);
        when(servletRequest.getContextPath()).thenReturn("/viewer");
        URI url = URI.create("http://example.org/a%20b.jpg");
        ResolvedMediaFile granted = new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE, List.of(url.toString()), List.of(), url,
                AccessPermission.granted(), RequiredPrivileges.of(), true);
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);
        when(resolver.resolveExternalImage(captor.capture())).thenReturn(granted);
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
        verify(resolver, never()).resolve(any());
        assertEquals("http:U002FU002Fexample.orgU002Fa%20b.jpg", captor.getValue().rawParam());
        assertSame(granted, MediaFiles.require(ctx));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 403 for denied external image info json
     */
    @Test
    void filter_shouldAbort403ForDeniedExternalImageInfoJson() throws Exception {
        route("externalInfo");
        param("filename", "http:U002FU002F127.0.0.1U002Fx.jpg", "http:U002FU002F127.0.0.1U002Fx.jpg");
        when(resolver.resolveExternalImage(any())).thenReturn(new ResolvedMediaFile(null, MediaFileKind.EXTERNAL_IMAGE, List.of(),
                List.of(), null, AccessPermission.denied(), RequiredPrivileges.of(), true));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 403);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 403 for denied info xml
     */
    @Test
    void filter_shouldAbort403ForDeniedInfoXml() throws Exception {
        infoRequest("infoXml", "x.jpg");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.denied()));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 403);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies not deny root redirect
     */
    @Test
    void filter_shouldNotDenyRootRedirect() throws Exception {
        infoRequest("root", "x.jpg");
        viewLimitAllows = false;
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.denied()));
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 400 for invalid name of root redirect
     */
    @Test
    void filter_shouldAbort400ForInvalidNameOfRootRedirect() throws Exception {
        infoRequest("root", "a%252F");
        when(resolver.resolve(any())).thenThrow(new InvalidMediaFileNameException("File name contains a forbidden character"));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 400);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies not apply view limit to info routes
     */
    @Test
    void filter_shouldNotApplyViewLimitToInfoRoutes() throws Exception {
        viewLimitAllows = false;
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.granted()));
        for (String methodName : List.of("info", "infoXml", "root")) {
            infoRequest(methodName, "x.jpg");
            filter.filter(ctx);
        }
        verify(ctx, never()).abortWith(any());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 403 when concurrent view limit reached
     */
    @Test
    void filter_shouldAbort403WhenConcurrentViewLimitReached() throws Exception {
        imageRequest("x.jpg", "x.jpg", "full", "max");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.granted()));
        viewLimitAllows = false;
        filter.filter(ctx);
        assertGenericError(abortResponse(), 403);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 403 for page pdf without required download ticket
     */
    @Test
    void filter_shouldAbort403ForPagePdfWithoutRequiredDownloadTicket() throws Exception {
        pdfRequest();
        when(resolver.resolve(any()))
                .thenReturn(resolved(MediaFileKind.PAGE_PDF, "x.jpg", AccessPermission.granted().setDownloadTicketRequired(true)));
        // A ticket for another record does not count
        AccessConditionUtils.addDownloadTicketToSession("OTHER", servletRequest.getSession(true));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 403);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies pass page pdf with required download ticket
     */
    @Test
    void filter_shouldPassPagePdfWithRequiredDownloadTicket() throws Exception {
        pdfRequest();
        when(resolver.resolve(any()))
                .thenReturn(resolved(MediaFileKind.PAGE_PDF, "x.jpg", AccessPermission.granted().setDownloadTicketRequired(true)));
        AccessConditionUtils.addDownloadTicketToSession(PI, servletRequest.getSession(true));
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
        assertNotNull(properties.get(MediaFiles.PROPERTY));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 403 for every download kind without required download ticket
     */
    @Test
    void filter_shouldAbort403ForEveryDownloadKindWithoutRequiredDownloadTicket() throws Exception {
        Map<String, MediaFileKind> routes =
                Map.of("media", MediaFileKind.MEDIA_DOWNLOAD, "source", MediaFileKind.SOURCE, "resource", MediaFileKind.EXTERNAL_RESOURCE);
        for (Map.Entry<String, MediaFileKind> entry : routes.entrySet()) {
            setUp();
            route(entry.getKey());
            param("pi", PI, PI);
            param("filename", "x.pdf", "x.pdf");
            param("taskId", "task1", "task1");
            when(resolver.resolve(any()))
                    .thenReturn(resolved(entry.getValue(), "x.pdf", AccessPermission.granted().setDownloadTicketRequired(true)));
            AccessConditionUtils.addDownloadTicketToSession("OTHER", servletRequest.getSession(true));
            filter.filter(ctx);
            assertGenericError(abortResponse(), 403);
        }
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies pass media download with required download ticket
     */
    @Test
    void filter_shouldPassMediaDownloadWithRequiredDownloadTicket() throws Exception {
        route("media");
        param("pi", PI, PI);
        param("filename", "x.pdf", "x.pdf");
        when(resolver.resolve(any()))
                .thenReturn(resolved(MediaFileKind.MEDIA_DOWNLOAD, "x.pdf", AccessPermission.granted().setDownloadTicketRequired(true)));
        AccessConditionUtils.addDownloadTicketToSession(PI, servletRequest.getSession(true));
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
        assertNotNull(properties.get(MediaFiles.PROPERTY));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies not require download ticket for viewed kinds
     */
    @Test
    void filter_shouldNotRequireDownloadTicketForViewedKinds() throws Exception {
        route("audio");
        param("pi", PI, PI);
        param("filename", "x.mp3", "x.mp3");
        when(resolver.resolve(any()))
                .thenReturn(resolved(MediaFileKind.AUDIO, "x.mp3", AccessPermission.granted().setDownloadTicketRequired(true)));
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());

        setUp();
        imageRequest("x.jpg", "x.jpg", "full", "max");
        when(resolver.resolve(any()))
                .thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.granted().setDownloadTicketRequired(true)));
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
    }

    private void pdfRequest() throws NoSuchMethodException {
        route("pdf");
        param("pi", PI, PI);
        param("filename", "x.jpg", "x.jpg");
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies redirect page order to encoded indexed name
     */
    @Test
    void filter_shouldRedirectPageOrderToEncodedIndexedName() throws Exception {
        imageRequest("1", "1", "full", "max");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"))
                .thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "seite 01.jpg", AccessPermission.granted()));
        when(lookup.findFileNameByOrder(PI, 1)).thenReturn(Optional.of("seite 01.jpg"));
        filter.filter(ctx);
        Response response = abortResponse();
        assertEquals(302, response.getStatus());
        String location = response.getLocation().toString();
        assertEquals(BASE_URI + "records/" + PI + "/files/images/seite+01.jpg/full/max/0/default.jpg?iiif_version=3", location);
        assertFalse(location.contains(" "));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies redirect base name to indexed name
     */
    @Test
    void filter_shouldRedirectBaseNameToIndexedName() throws Exception {
        imageRequest("seite+01", "seite+01", "full", "max");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"))
                .thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "seite 01.jpg", AccessPermission.granted()));
        when(lookup.findFileNameByBaseName(PI, "seite 01")).thenReturn(Optional.of("seite 01.jpg"));
        filter.filter(ctx);
        Response response = abortResponse();
        assertEquals(302, response.getStatus());
        assertTrue(response.getLocation().toString().contains("/files/images/seite+01.jpg/full/max/0/default.jpg"));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 404 if page order is unknown
     */
    @Test
    void filter_shouldAbort404IfPageOrderIsUnknown() throws Exception {
        imageRequest("99", "99", "full", "max");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"));
        when(lookup.findFileNameByOrder(PI, 99)).thenReturn(Optional.empty());
        filter.filter(ctx);
        assertGenericError(abortResponse(), 404);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 403 without location for page order of denied page
     */
    @Test
    void filter_shouldAbort403WithoutLocationForPageOrderOfDeniedPage() throws Exception {
        for (String route : List.of("image", "info", "root", "pdf")) {
            setUp();
            route(route);
            param("pi", PI, PI);
            param("filename", "1", "1");
            param("region", "full", "full");
            param("size", "max", "max");
            param("rotation", "0", "0");
            param("quality", "default", "default");
            param("format", "jpg", "jpg");
            when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"))
                    .thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "seite 01.jpg", AccessPermission.denied()));
            when(lookup.findFileNameByOrder(PI, 1)).thenReturn(Optional.of("seite 01.jpg"));
            filter.filter(ctx);
            Response response = abortResponse();
            assertGenericError(response, 403);
            assertNull(response.getLocation(), route);
            assertNull(response.getHeaderString(HttpHeaders.LOCATION), route);
        }
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies resolve redirect target with indexed name and same request
     */
    @Test
    void filter_shouldResolveRedirectTargetWithIndexedNameAndSameRequest() throws Exception {
        imageRequest("1", "1", "full", "max");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"))
                .thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "seite 01.jpg", AccessPermission.granted()));
        when(lookup.findFileNameByOrder(PI, 1)).thenReturn(Optional.of("seite 01.jpg"));
        filter.filter(ctx);
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);
        verify(resolver, times(2)).resolve(captor.capture());
        MediaRequest requested = captor.getAllValues().get(0);
        MediaRequest target = captor.getAllValues().get(1);
        assertEquals("seite+01.jpg", target.rawParam());
        assertEquals(requested.pi(), target.pi());
        assertEquals(requested.kind(), target.kind());
        assertEquals(requested.decodedPathParams(), target.decodedPathParams());
        assertEquals(requested.resourceMethod(), target.resourceMethod());
        assertSame(requested.access(), target.access());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 404 if redirect target equals requested name
     */
    @Test
    void filter_shouldAbort404IfRedirectTargetEqualsRequestedName() throws Exception {
        imageRequest("1", "1", "full", "max");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"));
        when(lookup.findFileNameByOrder(PI, 1)).thenReturn(Optional.of("1"));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 404);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 404 if redirect uri cannot be built
     */
    @Test
    void filter_shouldAbort404IfRedirectUriCannotBeBuilt() throws Exception {
        imageRequest("1", "1", "full", "max");
        rawParams.remove("quality");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"))
                .thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "seite 01.jpg", AccessPermission.granted()));
        when(lookup.findFileNameByOrder(PI, 1)).thenReturn(Optional.of("seite 01.jpg"));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 404);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 404 if indexed name of redirect target is invalid
     */
    @Test
    void filter_shouldAbort404IfIndexedNameOfRedirectTargetIsInvalid() throws Exception {
        imageRequest("1", "1", "full", "max");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"))
                .thenThrow(new InvalidMediaFileNameException("File name contains a forbidden character"));
        when(lookup.findFileNameByOrder(PI, 1)).thenReturn(Optional.of("seite:01.jpg"));
        filter.filter(ctx);
        Response response = abortResponse();
        assertGenericError(response, 404);
        assertNull(response.getLocation());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies serve indexed name without extension without redirect
     */
    @Test
    void filter_shouldServeIndexedNameWithoutExtensionWithoutRedirect() throws Exception {
        imageRequest("1", "1", "full", "max");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "1", AccessPermission.granted()));
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
        verify(lookup, never()).findFileNameByOrder(any(), anyInt());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies not redirect kinds other than page image and pdf
     */
    @Test
    void filter_shouldNotRedirectKindsOtherThanPageImageAndPdf() throws Exception {
        route("alto");
        param("pi", PI, PI);
        param("filename", "1", "1");
        when(resolver.resolve(any())).thenThrow(new MediaFileNotFoundException("not found"));
        filter.filter(ctx);
        assertGenericError(abortResponse(), 404);
        verify(lookup, never()).findFileNameByOrder(any(), anyInt());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies store resolved file as property
     */
    @Test
    void filter_shouldStoreResolvedFileAsProperty() throws Exception {
        imageRequest("seite+01.jpg", "seite+01.jpg", "full", "max");
        ResolvedMediaFile granted = resolved(MediaFileKind.PAGE_IMAGE, "seite 01.jpg", AccessPermission.granted());
        when(resolver.resolve(any())).thenReturn(granted);
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
        assertSame(granted, properties.get(MediaFiles.PROPERTY));
        assertSame(granted, MediaFiles.require(ctx));
        assertEquals(PI, servletRequest.getAttribute(FilterTools.ATTRIBUTE_PI));
        assertEquals("seite 01.jpg", servletRequest.getAttribute(FilterTools.ATTRIBUTE_FILENAME));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies never disclose content location
     */
    @Test
    void filter_shouldNeverDiscloseContentLocation() throws Exception {
        imageRequest("seite+01.jpg", "seite+01.jpg", "full", "max");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "seite 01.jpg", AccessPermission.granted()));
        filter.filter(ctx);
        assertEquals("false", properties.get(MediaFileResolutionFilter.PROPERTY_DISCLOSE_CONTENT_LOCATION));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies read raw not decoded path parameter
     */
    @Test
    void filter_shouldReadRawNotDecodedPathParameter() throws Exception {
        imageRequest("a%252F", "a%2F", "full", "max");
        when(resolver.resolve(any())).thenAnswer(invocation -> {
            MediaRequest req = invocation.getArgument(0);
            if ("a%252F".equals(req.rawParam())) {
                throw new InvalidMediaFileNameException("File name contains a forbidden character");
            }
            return resolved(MediaFileKind.PAGE_IMAGE, "a%2F", AccessPermission.granted());
        });
        filter.filter(ctx);
        assertGenericError(abortResponse(), 400);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies pass decoded path parameters and resource method
     */
    @Test
    void filter_shouldPassDecodedPathParametersAndResourceMethod() throws Exception {
        imageRequest("x.jpg", "x.jpg", "0,0,50,50", "5,");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.granted()));
        filter.filter(ctx);
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);
        verify(resolver).resolve(captor.capture());
        MediaRequest req = captor.getValue();
        assertEquals(PI, req.pi());
        assertEquals(MediaFileKind.PAGE_IMAGE, req.kind());
        assertEquals("0,0,50,50", req.decodedPathParams().get("region"));
        assertEquals("5,", req.decodedPathParams().get("size"));
        assertEquals(TestImageResource.class.getDeclaredMethod("image"), req.resourceMethod());
        assertNotNull(req.access());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies assemble raw path of multi segment kinds
     */
    @Test
    void filter_shouldAssembleRawPathOfMultiSegmentKinds() throws Exception {
        route("companion");
        param("pi", PI, PI);
        param("filename", "modell+1.glb", "modell+1.glb");
        param("subfolder", "tex%2520", "tex%20");
        param("auxfilename", "a%2Fb.png", "a/b.png");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.OBJECT_3D_AUX, "modell 1.glb", AccessPermission.granted()));
        filter.filter(ctx);
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);
        verify(resolver).resolve(captor.capture());
        assertEquals("modell+1.glb/tex%2520/a%2Fb.png", captor.getValue().rawParam());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies set iiif attributes and thumbnail compression
     */
    @Test
    void filter_shouldSetIiifAttributesAndThumbnailCompression() throws Exception {
        imageRequest("x.jpg", "x.jpg", "full", "1,");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.granted()));
        filter.filter(ctx);
        assertEquals("full", servletRequest.getAttribute("iiif-region"));
        assertEquals("1,", servletRequest.getAttribute("iiif-size"));
        assertEquals("0", servletRequest.getAttribute("iiif-rotation"));
        assertEquals("jpg", servletRequest.getAttribute("iiif-format"));
        assertEquals("85", properties.get("param:compression"));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies not set thumbnail compression for larger images
     */
    @Test
    void filter_shouldNotSetThumbnailCompressionForLargerImages() throws Exception {
        imageRequest("x.jpg", "x.jpg", "full", "600,");
        when(resolver.resolve(any())).thenReturn(resolved(MediaFileKind.PAGE_IMAGE, "x.jpg", AccessPermission.granted()));
        filter.filter(ctx);
        assertNull(properties.get("param:compression"));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies replace error body and remove content location
     */
    @Test
    void filter_shouldReplaceErrorBodyAndRemoveContentLocation() {
        ContainerResponseContext response = mock(ContainerResponseContext.class);
        MultivaluedMap<String, Object> headers = new MultivaluedHashMap<>();
        headers.putSingle(HttpHeaders.CONTENT_LOCATION, "file://" + SERVER_PATH);
        when(response.getStatus()).thenReturn(404);
        when(response.getHeaders()).thenReturn(headers);
        filter.filter(ctx, response);
        assertFalse(headers.containsKey(HttpHeaders.CONTENT_LOCATION));
        ArgumentCaptor<Object> entity = ArgumentCaptor.forClass(Object.class);
        verify(response).setEntity(entity.capture(), any(), eq(MediaType.APPLICATION_JSON_TYPE));
        ErrorMessage body = assertInstanceOf(ErrorMessage.class, entity.getValue());
        assertEquals(404, body.getStatus());
        assertFalse(body.getMessage().contains("/"));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies keep info json with auth services and sanitize its errors
     */
    @Test
    void filter_shouldKeepInfoJsonWithAuthServicesAndSanitizeItsErrors() throws Exception {
        route("info");
        ContainerResponseContext denied = mock(ContainerResponseContext.class);
        when(denied.getStatus()).thenReturn(200);
        filter.filter(ctx, denied);
        verify(denied, never()).setEntity(any(), any(), any());
        verify(denied, never()).getHeaders();

        for (int status : new int[] { 404, 500 }) {
            ContainerResponseContext error = mock(ContainerResponseContext.class);
            MultivaluedMap<String, Object> headers = new MultivaluedHashMap<>();
            headers.putSingle(HttpHeaders.CONTENT_LOCATION, "file://" + SERVER_PATH);
            when(error.getStatus()).thenReturn(status);
            when(error.getHeaders()).thenReturn(headers);
            filter.filter(ctx, error);
            assertFalse(headers.containsKey(HttpHeaders.CONTENT_LOCATION));
            ArgumentCaptor<Object> entity = ArgumentCaptor.forClass(Object.class);
            verify(error).setEntity(entity.capture(), any(), eq(MediaType.APPLICATION_JSON_TYPE));
            ErrorMessage body = assertInstanceOf(ErrorMessage.class, entity.getValue());
            assertEquals(status, body.getStatus());
            assertFalse(body.getMessage().contains("/"));
        }
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies keep successful responses
     */
    @Test
    void filter_shouldKeepSuccessfulResponses() {
        ContainerResponseContext response = mock(ContainerResponseContext.class);
        when(response.getStatus()).thenReturn(200);
        filter.filter(ctx, response);
        verify(response, never()).setEntity(any(), any(), any());
        verify(response, never()).getHeaders();
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies pass no file name for routes that name no file
     */
    @Test
    void filter_shouldPassNoFileNameForRoutesThatNameNoFile() throws Exception {
        route("recordAlto");
        param("pi", PI, PI);
        param("filename", "x.xml", "x.xml");
        when(resolver.resolve(any())).thenReturn(
                new ResolvedMediaFile(PI, MediaFileKind.ALTO, List.of(), List.of(), null, AccessPermission.granted(), RequiredPrivileges.of(), true));
        filter.filter(ctx);
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);
        verify(resolver).resolve(captor.capture());
        assertNull(captor.getValue().rawParam());
        assertNull(captor.getValue().language());
        verify(ctx, never()).abortWith(any());
        assertNotNull(properties.get(MediaFiles.PROPERTY));
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 400 if file name parameter is missing
     */
    @Test
    void filter_shouldAbort400IfFileNameParameterIsMissing() throws Exception {
        route("alto");
        param("pi", PI, PI);
        filter.filter(ctx);
        assertGenericError(abortResponse(), 400);
        verify(resolver, never()).resolve(any());
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies take language from path then query then locale
     */
    @Test
    void filter_shouldTakeLanguageFromPathThenQueryThenLocale() throws Exception {
        MultivaluedMap<String, String> queryParams = new MultivaluedHashMap<>();
        when(ctx.getUriInfo().getQueryParameters(true)).thenReturn(queryParams);
        when(servletRequest.getLocale()).thenReturn(Locale.FRENCH);
        when(resolver.resolve(any())).thenReturn(
                new ResolvedMediaFile(PI, MediaFileKind.TEI, List.of(), List.of(), null, AccessPermission.granted(), RequiredPrivileges.of(), true));
        ArgumentCaptor<MediaRequest> captor = ArgumentCaptor.forClass(MediaRequest.class);

        route("recordTei");
        param("pi", PI, PI);
        param("lang", "de", "de");
        queryParams.putSingle("lang", "en");
        filter.filter(ctx);
        decodedParams.remove("lang");
        rawParams.remove("lang");
        filter.filter(ctx);
        queryParams.clear();
        filter.filter(ctx);

        route("cmdi");
        param("filename", "x_de.xml", "x_de.xml");
        filter.filter(ctx);
        verify(resolver, times(4)).resolve(captor.capture());
        // File routes fall back to the viewer locale of the session instead of the request locale
        assertEquals(List.of("de", "en", "fr", BeanUtils.getLocale().getLanguage()),
                captor.getAllValues().stream().map(MediaRequest::language).toList());
        assertEquals("x_de.xml", captor.getAllValues().get(3).rawParam());
    }
}
