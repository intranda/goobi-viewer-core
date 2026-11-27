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
package io.goobi.viewer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Serves canned HTTP responses on a free loopback port, standing in for external services in tests.
 *
 * <p>Requests are compared with the registered stubs in registration order; the first match answers with status 200.
 * A request no stub matches is answered with status 404.
 */
public class TestServlet implements AutoCloseable {

    private static final String HOST = "127.0.0.1";

    private final HttpServer server;
    private final List<Stub> stubs = new CopyOnWriteArrayList<>();

    /**
     * Creates a new TestServlet instance and starts it on a port chosen by the operating system.
     *
     * @throws IOException if the server cannot bind to the loopback interface
     */
    public TestServlet() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName(HOST), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    /**
     * Returns the base URL of the running server, without a trailing slash.
     *
     * @return base URL such as {@code http://127.0.0.1:41234}
     */
    public String getBaseUrl() {
        return "http://" + HOST + ":" + server.getAddress().getPort();
    }

    /**
     * Registers a response for all requests the given matcher accepts.
     *
     * @param matcher condition a request must fulfil
     * @param contentType value of the Content-Type response header
     * @param body response body
     */
    public void when(Predicate<Request> matcher, String contentType, String body) {
        when(matcher, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Registers a response for all requests the given matcher accepts.
     *
     * @param matcher condition a request must fulfil
     * @param contentType value of the Content-Type response header
     * @param body response body
     */
    public void when(Predicate<Request> matcher, String contentType, byte[] body) {
        stubs.add(new Stub(matcher, contentType, body));
    }

    /**
     * Stops the server immediately.
     */
    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange; InputStream in = exchange.getRequestBody()) {
            Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    parseQuery(exchange.getRequestURI().getRawQuery()), exchange.getRequestHeaders(),
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
            for (Stub stub : stubs) {
                if (stub.matcher().test(request)) {
                    exchange.getResponseHeaders().add("Content-Type", stub.contentType());
                    exchange.sendResponseHeaders(200, stub.body().length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(stub.body());
                    }
                    return;
                }
            }
            exchange.sendResponseHeaders(404, -1);
        }
    }

    private static Map<String, List<String>> parseQuery(String rawQuery) {
        Map<String, List<String>> ret = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return ret;
        }
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            String name = URLDecoder.decode(idx < 0 ? pair : pair.substring(0, idx), StandardCharsets.UTF_8);
            String value = idx < 0 ? "" : URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
            ret.computeIfAbsent(name, k -> new ArrayList<>()).add(value);
        }
        return ret;
    }

    /**
     * Incoming request as seen by a stub matcher.
     *
     * @param method HTTP method
     * @param path decoded request path
     * @param queryParameters decoded query parameters
     * @param headers request headers
     * @param body request body decoded as UTF-8
     */
    public record Request(String method, String path, Map<String, List<String>> queryParameters, Headers headers, String body) {

        /**
         * Checks whether the request carries the given query parameter with the given value.
         *
         * @param name parameter name
         * @param value expected value
         * @return true if one of the parameter's values equals the expected value
         */
        public boolean hasQueryParameter(String name, String value) {
            return queryParameters.getOrDefault(name, List.of()).contains(value);
        }

        /**
         * Checks whether the request carries the given header with the given value.
         *
         * @param name header name, case-insensitive
         * @param value expected value
         * @return true if one of the header's values equals the expected value
         */
        public boolean hasHeader(String name, String value) {
            List<String> values = headers.get(name);
            return values != null && values.contains(value);
        }
    }

    private record Stub(Predicate<Request> matcher, String contentType, byte[] body) {
    }
}
