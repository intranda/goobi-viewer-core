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

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/**
 * Local HTTP server for tests that counts the requests it receives. It answers every request either with a small body or with a redirect.
 */
public final class CountingHttpServer implements AutoCloseable {

    private final HttpServer server;
    private final AtomicInteger hits = new AtomicInteger();

    private CountingHttpServer(String redirectLocation) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            if (redirectLocation != null) {
                exchange.getResponseHeaders().add("Location", redirectLocation);
                exchange.sendResponseHeaders(302, -1);
            } else {
                byte[] body = "internal".getBytes();
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
            exchange.close();
        });
        server.start();
    }

    /**
     * Starts a server on the loopback address that answers every request with status 200.
     *
     * @return the started server
     * @throws IOException if the server cannot be started
     */
    public static CountingHttpServer serving() throws IOException {
        return new CountingHttpServer(null);
    }

    /**
     * Starts a server on the loopback address that redirects every request to the given location.
     *
     * @param location redirect target
     * @return the started server
     * @throws IOException if the server cannot be started
     */
    public static CountingHttpServer redirectingTo(String location) throws IOException {
        return new CountingHttpServer(location);
    }

    /**
     * Returns the port the server listens on.
     *
     * @return the port
     */
    public int port() {
        return server.getAddress().getPort();
    }

    /**
     * Returns the number of requests the server has received.
     *
     * @return the number of requests
     */
    public int hits() {
        return hits.get();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
