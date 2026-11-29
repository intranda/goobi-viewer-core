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
package io.goobi.viewer.api.rest.mediatest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrRequest;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.common.util.NamedList;
import org.glassfish.jersey.client.ClientProperties;
import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFileResolutionFilter;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.api.rest.v1.Application;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.SolrSearchIndex;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Runs {@link MediaFileResolutionFilter} in a Jersey application against a test-only resource bound with {@link MediaFileBinding}.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index and their files in the data repository
 * named by the index. Requests are made from localhost, so full access for localhost is switched off. The test resource lives in a package that
 * the applications do not scan, so that it is only registered here.
 */
class MediaFileResolutionFilterJerseyTest extends AbstractRestApiTest {

    private static final String BASE_PATH = "/mediatest/records/";
    /** Request header that makes {@link SessionStartingFilter} open an http session. */
    private static final String HEADER_START_SESSION = "X-Test-Start-Session";
    private static final String SESSION_COOKIE = "JSESSIONID";
    private static final int TILE_REQUESTS = 50;
    /** Solr requests the record image route issued for {@link #TILE_REQUESTS} tile requests in one session before the central resolution. */
    private static final int MAX_SOLR_REQUESTS_WITH_SESSION = 2;
    /** Solr requests the record image route issued for {@link #TILE_REQUESTS} tile requests without session before the central resolution. */
    private static final int MAX_SOLR_REQUESTS_WITHOUT_SESSION = 51;

    /**
     * Test-only routes bound to the media file resolution filter.
     */
    @Path("/mediatest/records/{pi}/files/images/{filename}")
    public static class TestMediaResource {

        @Context
        private ContainerRequestContext context;
        @Context
        private HttpServletRequest request;
        @Context
        private HttpServletResponse response;

        /**
         * Returns the indexed name of the resolved file.
         *
         * @return indexed name
         */
        @GET
        @Path("/{region}/{size}/{rotation}/{quality}.{format}")
        @Produces(MediaType.TEXT_PLAIN)
        @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
        public String tile() {
            return MediaFiles.require(context).indexedNames().get(0);
        }

        /**
         * Delivers a file next to the resolved one that does not exist, so that the content server answers 404 with its path.
         *
         * @return never
         * @throws ContentLibException always
         */
        @GET
        @Path("/missing/{region}/{size}/{rotation}/{quality}.{format}")
        @Produces("image/jpeg")
        @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
        public Response missing() throws ContentLibException {
            ResolvedMediaFile resolved = MediaFiles.require(context);
            ImageDeliverySupport support = new ImageDeliverySupport(request, response, context, ContentServerCacheManager.getInstance());
            return support.image(resolved.path().resolveSibling("does_not_exist.tif").toUri(),
                    new IiifImageParameters("full", "max", "0", "default", "jpg"));
        }

        /**
         * Answers 500 with the path of the resolved file in body and Content-Location header.
         *
         * @return error response
         */
        @GET
        @Path("/broken/full.jpg")
        @Produces(MediaType.APPLICATION_JSON)
        @MediaFileBinding(kind = MediaFileKind.PAGE_IMAGE)
        public Response broken() {
            String path = MediaFiles.require(context).path().toString();
            return Response.serverError().header(HttpHeaders.CONTENT_LOCATION, "file://" + path).entity("{\"message\":\"" + path + "\"}").build();
        }
    }

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
    }

    @Override
    protected DeploymentContext configureDeployment() {
        AbstractBinder binder = new AbstractBinder() {

            @Override
            protected void configure() {
                bind(urls).to(AbstractApiUrlManager.class);
                bind(DataManager.getInstance().getConfiguration()).to(Configuration.class);
            }
        };
        ResourceConfig config = new Application(binder);
        config.register(TestMediaResource.class);
        return ServletDeploymentContext.forServlet(new ServletContainer(config))
                .addFilter(SessionStartingFilter.class, "sessionStartingFilter")
                .build();
    }

    private static String imagePath(String name, String suffix) {
        return BASE_PATH + MediaTestRecords.OPEN_PI + "/files/images/" + name + suffix;
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies hit session cache
     */
    @Test
    void noExtraSolrQueryPerTile_shouldHitSessionCache() throws IOException, PresentationException, IndexUnreachableException {
        int withSession = countSolrRequestsForTiles(true);
        int withoutSession = countSolrRequestsForTiles(false);
        assertTrue(withSession <= MAX_SOLR_REQUESTS_WITH_SESSION, "Solr requests with session: " + withSession);
        assertTrue(withoutSession <= MAX_SOLR_REQUESTS_WITHOUT_SESSION, "Solr requests without session: " + withoutSession);
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext, jakarta.ws.rs.container.ContainerResponseContext)
     * @verifies not disclose server paths
     */
    @Test
    void errorResponses_shouldNotDiscloseServerPaths() {
        String viewerHome = DataManager.getInstance().getConfiguration().getViewerHome();
        List<String> paths = List.of(imagePath(MediaTestRecords.NAME_TIF, "/missing/full/max/0/default.jpg"),
                imagePath("unbekannt_98.jpg", "/full/!6,6/0/default.jpg"), imagePath(MediaTestRecords.NAME_TIF, "/broken/full.jpg"));
        List<Integer> statuses = List.of(404, 404, 500);
        for (int i = 0; i < paths.size(); i++) {
            try (Response response = target(paths.get(i)).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get()) {
                String body = response.readEntity(String.class);
                assertEquals(statuses.get(i), response.getStatus(), paths.get(i) + ": " + body);
                assertNull(response.getHeaderString(HttpHeaders.CONTENT_LOCATION), paths.get(i));
                String headers = response.getStringHeaders().toString();
                for (String text : List.of(body, headers)) {
                    assertFalse(text.contains(viewerHome), paths.get(i) + ": " + text);
                    assertFalse(text.contains("/opt/"), paths.get(i) + ": " + text);
                    assertFalse(text.contains("file:"), paths.get(i) + ": " + text);
                    assertFalse(text.contains(MediaTestRecords.NAME_TIF), paths.get(i) + ": " + text);
                }
            }
        }
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies deliver resolved file to bound resource
     */
    @Test
    void filter_shouldDeliverResolvedFileToBoundResource() {
        try (Response response = target(imagePath(MediaTestRecords.NAME_TIF, "/full/!6,6/0/default.jpg")).request().get()) {
            assertEquals(200, response.getStatus());
            assertEquals(MediaTestRecords.NAME_TIF, response.readEntity(String.class));
        }
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies read raw not decoded path parameter
     */
    @Test
    void filter_shouldReadRawNotDecodedPathParameter() {
        try (Response response = target(imagePath("a%252F", "/full/!6,6/0/default.jpg")).request().get()) {
            assertEquals(400, response.getStatus());
        }
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies redirect page order to encoded indexed name
     */
    @Test
    void filter_shouldRedirectPageOrderToEncodedIndexedName() {
        try (Response response = target(imagePath("1", "/full/!6,6/0/default.jpg")).property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .get()) {
            assertEquals(302, response.getStatus());
            String location = response.getHeaderString(HttpHeaders.LOCATION);
            assertTrue(location.endsWith(imagePath("seite+01.jpg", "/full/!6,6/0/default.jpg")), location);
        }
    }

    /**
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies abort 404 if page order is unknown
     */
    @Test
    void filter_shouldAbort404IfPageOrderIsUnknown() {
        try (Response response = target(imagePath("99", "/full/!6,6/0/default.jpg")).property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .get()) {
            assertEquals(404, response.getStatus());
        }
    }

    /**
     * Requests a base name of an existing page, and a base name whose indexed file is missing on disk: the redirect is only sent if the file of
     * the indexed name can be resolved, so the missing file is answered with 404 without redirect.
     *
     * @see MediaFileResolutionFilter#filter(ContainerRequestContext)
     * @verifies redirect base name to indexed name
     */
    @Test
    void filter_shouldRedirectBaseNameToIndexedName() {
        try (Response response = target(imagePath("a%2Cb_03", "/full/!6,6/0/default.jpg")).property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .get()) {
            assertEquals(302, response.getStatus());
            String location = response.getHeaderString(HttpHeaders.LOCATION);
            assertTrue(location.endsWith(imagePath("a%2Cb_03.jpg", "/full/!6,6/0/default.jpg")), location);
        }
        try (Response response = target(imagePath("fehlt_99", "/full/!6,6/0/default.jpg")).property(ClientProperties.FOLLOW_REDIRECTS, false)
                .request()
                .get()) {
            assertEquals(404, response.getStatus());
            assertNull(response.getHeaderString(HttpHeaders.LOCATION));
        }
    }

    /**
     * Requests {@link #TILE_REQUESTS} tiles of an open image and counts the Solr requests the server issues meanwhile.
     *
     * <p>The data repository name of the record is copied into the counting index first: the application keeps one index instance whose
     * cache already holds it, whereas the counting index is new.
     *
     * @param withSession if true, all tile requests share one http session
     * @return number of Solr requests
     */
    private int countSolrRequestsForTiles(boolean withSession) throws IOException, PresentationException, IndexUnreachableException {
        SolrSearchIndex original = DataManager.getInstance().getSearchIndex();
        String dataRepository = original.findDataRepositoryName(MediaTestRecords.OPEN_PI);
        try (CountingSolrClient solr = new CountingSolrClient(SolrSearchIndex.getNewSolrClient())) {
            SolrSearchIndex counting = new SolrSearchIndex(solr);
            counting.updateDataRepositoryNames(MediaTestRecords.OPEN_PI, dataRepository);
            DataManager.getInstance().injectSearchIndex(counting);
            String sessionId = null;
            for (int i = 0; i < TILE_REQUESTS; i++) {
                Invocation.Builder builder = target(imagePath(MediaTestRecords.NAME_TIF, "/" + i + ",0,50,50/5,/0/default.jpg")).request();
                if (withSession && sessionId == null) {
                    builder.header(HEADER_START_SESSION, "true");
                } else if (withSession) {
                    builder.cookie(SESSION_COOKIE, sessionId);
                }
                try (Response response = builder.get()) {
                    assertEquals(200, response.getStatus());
                    if (withSession && sessionId == null) {
                        sessionId = response.getCookies().get(SESSION_COOKIE).getValue();
                    } else {
                        assertNull(response.getCookies().get(SESSION_COOKIE));
                    }
                }
            }
            if (withSession) {
                assertNotNull(sessionId);
            }
            return solr.getRequestCount();
        } finally {
            DataManager.getInstance().injectSearchIndex(original);
        }
    }

    /**
     * Opens an http session for requests carrying {@link MediaFileResolutionFilterJerseyTest#HEADER_START_SESSION}.
     */
    public static class SessionStartingFilter implements Filter {

        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
            HttpServletRequest httpRequest = (HttpServletRequest) request;
            if (httpRequest.getHeader(HEADER_START_SESSION) != null) {
                httpRequest.getSession(true);
            }
            chain.doFilter(request, response);
        }
    }

    /**
     * Counts the requests sent through the wrapped Solr client.
     */
    private static final class CountingSolrClient extends SolrClient {

        private static final long serialVersionUID = 1L;

        private final transient SolrClient delegate;
        private final AtomicInteger requestCount = new AtomicInteger();

        CountingSolrClient(SolrClient delegate) {
            this.delegate = delegate;
        }

        @Override
        public NamedList<Object> request(SolrRequest<?> request, String collection) throws SolrServerException, IOException {
            requestCount.incrementAndGet();
            return delegate.request(request, collection);
        }

        int getRequestCount() {
            return requestCount.get();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }
}
