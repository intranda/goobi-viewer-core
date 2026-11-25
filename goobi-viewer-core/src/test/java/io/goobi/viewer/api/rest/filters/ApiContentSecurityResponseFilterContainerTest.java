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

import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.servlet.ServletContainer;
import org.glassfish.jersey.test.DeploymentContext;
import org.glassfish.jersey.test.JerseyTest;
import org.glassfish.jersey.test.ServletDeploymentContext;
import org.glassfish.jersey.test.grizzly.GrizzlyWebTestContainerFactory;
import org.glassfish.jersey.test.spi.TestContainerFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Runs the filter in a container, because the media type a JAX-RS response filter sees for a negotiated response depends on Jersey.
 */
class ApiContentSecurityResponseFilterContainerTest extends JerseyTest {

    @Path("/t")
    public static class TestResource {

        /** Mirrors an endpoint that echoes a path value in an error without declaring a type. */
        @GET
        @Path("/echo/{value}")
        public Response echo(@PathParam("value") String value) {
            return Response.status(Response.Status.NOT_FOUND).entity("Unknown: " + value).build();
        }

        @GET
        @Path("/jsonerror")
        @Produces(MediaType.APPLICATION_JSON)
        public Response jsonError() {
            return Response.status(Response.Status.BAD_REQUEST).entity("{\"message\":\"x\"}").type(MediaType.APPLICATION_JSON_TYPE).build();
        }

        @GET
        @Path("/html")
        @Produces(MediaType.TEXT_HTML)
        public Response html() {
            return Response.ok("<p>x</p>").build();
        }

        @GET
        @Path("/xml")
        @Produces(MediaType.APPLICATION_XML)
        public Response xml() {
            return Response.ok("<a/>").build();
        }

        @GET
        @Path("/owncsp")
        @Produces(MediaType.TEXT_HTML)
        public Response ownCsp() {
            return Response.ok("<script>parent.postMessage(1,'*')</script>").header("Content-Security-Policy", "frame-ancestors 'self'").build();
        }

        @GET
        @Path("/json")
        @Produces(MediaType.APPLICATION_JSON)
        public Response json() {
            return Response.ok("{}").build();
        }
    }

    @Override
    protected TestContainerFactory getTestContainerFactory() {
        return new GrizzlyWebTestContainerFactory();
    }

    @Override
    protected DeploymentContext configureDeployment() {
        return ServletDeploymentContext.forServlet(new ServletContainer(
                new ResourceConfig(TestResource.class, ApiContentSecurityResponseFilter.class))).build();
    }

    /**
     * @see ApiContentSecurityResponseFilter#filter(jakarta.ws.rs.container.ContainerRequestContext,
     *      jakarta.ws.rs.container.ContainerResponseContext)
     * @verifies set nosniff on every response
     */
    @Test
    void filter_shouldSetNosniffOnEveryResponse() {
        for (String path : new String[] { "/t/json", "/t/html", "/t/echo/x", "/t/jsonerror" }) {
            Response response = target(path).request().get();
            Assertions.assertEquals("nosniff", response.getHeaderString("X-Content-Type-Options"), path);
        }
    }

    /**
     * @see ApiContentSecurityResponseFilter#filter(jakarta.ws.rs.container.ContainerRequestContext,
     *      jakarta.ws.rs.container.ContainerResponseContext)
     * @verifies deliver a text error as plain text when html is accepted
     */
    @Test
    void filter_shouldDeliverATextErrorAsPlainTextWhenHtmlIsAccepted() {
        Response response = target("/t/echo/%3Cimg%20src=x%3E").request("text/html,application/xhtml+xml").get();
        Assertions.assertEquals(404, response.getStatus());
        Assertions.assertTrue(response.getMediaType().isCompatible(MediaType.TEXT_PLAIN_TYPE), String.valueOf(response.getMediaType()));
    }

    /**
     * @see ApiContentSecurityResponseFilter#filter(jakarta.ws.rs.container.ContainerRequestContext,
     *      jakarta.ws.rs.container.ContainerResponseContext)
     * @verifies keep json error responses
     */
    @Test
    void filter_shouldKeepJsonErrorResponses() {
        Response response = target("/t/jsonerror").request().get();
        Assertions.assertEquals(400, response.getStatus());
        Assertions.assertTrue(response.getMediaType().isCompatible(MediaType.APPLICATION_JSON_TYPE));
    }

    /**
     * @see ApiContentSecurityResponseFilter#filter(jakarta.ws.rs.container.ContainerRequestContext,
     *      jakarta.ws.rs.container.ContainerResponseContext)
     * @verifies sandbox html and xml responses
     */
    @Test
    void filter_shouldSandboxHtmlAndXmlResponses() {
        Assertions.assertEquals(ApiContentSecurityResponseFilter.CSP_SANDBOX, target("/t/html").request().get().getHeaderString("Content-Security-Policy"));
        Assertions.assertEquals(ApiContentSecurityResponseFilter.CSP_SANDBOX, target("/t/xml").request().get().getHeaderString("Content-Security-Policy"));
    }

    /**
     * @see ApiContentSecurityResponseFilter#filter(jakarta.ws.rs.container.ContainerRequestContext,
     *      jakarta.ws.rs.container.ContainerResponseContext)
     * @verifies keep an existing content security policy
     */
    @Test
    void filter_shouldKeepAnExistingContentSecurityPolicy() {
        Response response = target("/t/owncsp").request().get();
        Assertions.assertEquals("frame-ancestors 'self'", response.getHeaderString("Content-Security-Policy"));
    }

    /**
     * @see ApiContentSecurityResponseFilter#filter(jakarta.ws.rs.container.ContainerRequestContext,
     *      jakarta.ws.rs.container.ContainerResponseContext)
     * @verifies not sandbox json responses
     */
    @Test
    void filter_shouldNotSandboxJsonResponses() {
        Assertions.assertNull(target("/t/json").request().get().getHeaderString("Content-Security-Policy"));
    }
}
