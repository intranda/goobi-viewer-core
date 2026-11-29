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
package io.goobi.viewer.api.rest;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.collections4.iterators.ArrayIterator;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.glassfish.jersey.client.ClientProperties;
import org.glassfish.jersey.uri.UriComponent;

import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.core.MediaType;

/**
 * @author Florian Alpers
 */
public abstract class AbstractApiUrlManager {

    private static final Logger logger = LogManager.getLogger(AbstractApiUrlManager.class);

    /**
     * @return The base url to the api without trailing slashes
     */
    public abstract String getApiUrl();

    /**
     * @return The base url of the viewer application
     */
    public abstract String getApplicationUrl();

    public static String subPath(String url, String within) {
        if (url.startsWith(within)) {
            return url.substring(within.length());
        }
        return url;
    }

    public String parseParameter(String template, String url, final String param) {
        if (StringUtils.isAnyBlank(url, param)) {
            return "";
        }

        String parameter = param;
        if (!parameter.matches("\\{.*\\}")) {
            parameter = "{" + parameter + "}";
        }
        int paramStart = template.indexOf(parameter);
        if (paramStart < 0) {
            return ""; //not found
        }
        int paramEnd = paramStart + parameter.length();
        String before = template.substring(0, paramStart);
        String after = template.substring(paramEnd);
        if (before.contains("}")) {
            int lastBracketIndex = before.lastIndexOf("}") + 1;
            before = before.substring(lastBracketIndex);
        }
        if (after.contains("{")) {
            int firstBracketIndex = after.indexOf("{");
            after = after.substring(0, firstBracketIndex);
        }
        if (url.contains(before) && url.contains(after)) {
            int urlBeforeEnd = url.indexOf(before) + before.length();
            int urlAfterStartIfNotEmpty = after.length() > 1 ? url.indexOf(after) : url.length() - 1;
            int urlAfterStart = after.length() > 0 ? urlAfterStartIfNotEmpty : url.length();
            return url.substring(urlBeforeEnd, urlAfterStart);
        }

        return "";
    }

    /**
     * @return the path part of the {@link #getApiUrl()}
     */
    public String getApiPath() {
        URI uri = URI.create(getApiUrl());
        return uri.getPath();
    }

    /**
     * @param paths additional path segments appended to the API base URL
     * @return {@link ApiPath}
     */
    public ApiPath path(String... paths) {
        String[] array = ArrayUtils.addAll(new String[] { getApiUrl() }, paths);
        return new ApiPath(array);
    }

    public static class ApiPath {

        private final String[] paths;

        public ApiPath(String[] paths) {
            this.paths = paths;
        }

        /**
         * Fills the path placeholders with the given values. Each value is percent-encoded as a single path segment, so that it can neither add a
         * query string or fragment ({@code ?}, {@code #}) nor change the path ({@code /}, {@code ;}, {@code %}); see GVC-2026-33.
         *
         * @param params raw (unencoded) values for the placeholders, in order
         * @return {@link ApiPathParams}
         * @should encode values when query parameters are added
         */
        public ApiPathParams params(Object... params) {
            return new ApiPathParams(this, params, true);
        }

        /**
         * Fills the path placeholders with the given values without encoding them. Only for values that the caller has already encoded for use in
         * a URL path (e.g. with {@link URLEncoder} or {@link URI#toString()}), or that deliberately span several path segments. Never pass raw
         * request or index values to this method; use {@link #params(Object...)} instead.
         *
         * @param params already encoded values for the placeholders, in order
         * @return {@link ApiPathParams}
         * @should insert values unchanged
         */
        public ApiPathParams paramsEncoded(Object... params) {
            return new ApiPathParams(this, params, false);
        }

        public ApiPathQueries query(String key, Object value) {
            return new ApiPathQueries(this).query(key, value);
        }

        public String build() {
            String path = String.join("", this.paths);
            if (!this.paths[this.paths.length - 1].contains(".")) {
                path += "/";
            }
            return path;
        }

        public URI buildURI() {
            return URI.create(this.build());
        }

    }

    public static class ApiPathParams extends ApiPath {

        private final Object[] params;
        /** If true, each parameter value is percent-encoded as a path segment before it is inserted. */
        private final boolean encode;

        /**
         * @param path path template
         * @param params raw values for the placeholders; they are percent-encoded as path segments
         */
        public ApiPathParams(ApiPath path, Object[] params) {
            this(path, params, true);
        }

        /**
         * @param path path template
         * @param params values for the placeholders
         * @param encode if true, the values are percent-encoded as path segments; if false, they are inserted unchanged and must already be
         *            encoded
         */
        public ApiPathParams(ApiPath path, Object[] params, boolean encode) {
            super(path.paths);
            this.params = params;
            this.encode = encode;
        }

        @Override
        public String build() {
            return replacePathParams(super.build(), this.params, this.encode);
        }

        @Override
        public String toString() {
            return build();
        }

        /**
         *
         * @param url URL template containing `{placeholder}` path parameters
         * @param pathParams values to substitute for the placeholders in order
         * @param encode if true, each value is percent-encoded as a single path segment before it is inserted
         * @return urlSting with replacements
         */
        static String replacePathParams(final String url, Object[] pathParams, boolean encode) {
            Matcher matcher = Pattern.compile("\\{\\w+\\}").matcher(url);
            Iterator<Object> i = new ArrayIterator<>(pathParams);
            String urlString = url;
            while (matcher.find()) {
                String group = matcher.group();
                if (i.hasNext()) {
                    Object o = i.next();
                    if (o != null) {
                        String replacement = encode ? encodePathSegment(o.toString()) : o.toString();
                        urlString = urlString.replace(group, replacement);
                    }
                } else {
                    //no further params. Cannot keep replacing
                    break;
                }
            }

            //remove trailing slash if the url contains a dot in the last path segment
            if (urlString.matches(".*\\.\\w+\\/")) {
                urlString = urlString.substring(0, urlString.length() - 1);
            }

            return urlString;
        }
    }

    /**
     * Calls the identical method inside the inline class ApiPathParams. For testing purposes.
     *
     * @param urlString URL template containing placeholders
     * @param pathParams values to substitute for placeholders
     * @return urlString with replacements
     * @should remove trailing slash if file name contains period
     * @should encode query fragment and path delimiters
     * @should leave regular values unchanged
     */
    static String replaceApiPathParams(String urlString, Object[] pathParams) {
        return ApiPathParams.replacePathParams(urlString, pathParams, true);
    }

    /**
     * Percent-encodes a value as a single URL path segment. Encodes {@code ?}, {@code #}, {@code /}, {@code ;}, {@code %}, {@code +}, whitespace
     * and non-ASCII characters; keeps the other characters that are legal in a path segment, such as {@code !}, {@code ,}, {@code :} and
     * {@code $}, so that IIIF parameters like {@code !200,200} stay readable.
     *
     * <p>The plus sign is encoded because the media file routes decode their file name parameter once like a form value, which reads a literal
     * {@code +} as a space; JAX-RS decodes {@code %2B} of other path parameters to the same {@code +}.
     *
     * @param value raw value
     * @return the encoded value
     * @should encode query fragment and path delimiters
     * @should keep iiif parameter syntax
     * @should encode plus sign
     * @should produce links that the media file routes resolve
     */
    public static String encodePathSegment(String value) {
        return UriComponent.encode(value, UriComponent.Type.PATH_SEGMENT).replace("+", "%2B");
    }

    public static class ApiPathQueries extends ApiPathParams {

        private final Map<String, Object> queries;

        public ApiPathQueries(ApiPath path) {

            super(path, initParams(path), initEncode(path));
            this.queries = new LinkedHashMap<>();
        }

        private static boolean initEncode(ApiPath path) {
            return !(path instanceof ApiPathParams) || ((ApiPathParams) path).encode;
        }

        private static Object[] initParams(ApiPath path) {
            Object[] params = new Object[0];
            if (path instanceof ApiPathParams) {
                params = ((ApiPathParams) path).params;
            }
            return params;
        }

        @Override
        public ApiPathQueries query(String key, Object value) {
            if (value != null) {
                this.queries.put(key, value);
            }
            return this;
        }

        @Override
        public String toString() {
            return build();
        }

        @Override
        public String build() {
            StringBuilder sbPath = new StringBuilder(super.build());
            String querySeparator = "?";
            for (Entry<String, Object> entry : queries.entrySet()) {
                String value = entry.getValue().toString();
                try {
                    value = URLEncoder.encode(value, StandardCharsets.UTF_8.name());
                } catch (UnsupportedEncodingException e) {
                    logger.error(e.getMessage());
                }
                sbPath.append(querySeparator).append(entry.getKey()).append('=').append(value);
                querySeparator = "&";
            }

            return sbPath.toString();
        }
    }

    public static class ApiInfo {
        private final String name;
        private final String version;
        private final String specification;

        public ApiInfo() {
            this("", "", "");
        }

        /**
         *
         * @param name API name
         * @param version API version string
         * @param specification URL or identifier of the API specification
         */
        public ApiInfo(String name, String version, String specification) {
            this.name = name;
            this.version = version;
            this.specification = specification;
        }

        
        public String getName() {
            return name;
        }

        
        public String getSpecification() {
            return specification;
        }

        
        public String getVersion() {
            return version;
        }
    }

    /**
     * Calls the {@link #getApiUrl()} and returns a {@link ApiInfo} object if a valid response is returned. Otherwise an object with empty properties
     * is returned Timeout after a maximum of 3 seconds.
     * 
     * @return {@link ApiInfo}
     */
    public ApiInfo getInfo() {
        try (Client client = ClientBuilder.newClient()) {
            client.property(ClientProperties.CONNECT_TIMEOUT, 5000);
            client.property(ClientProperties.READ_TIMEOUT, 5000);
            return client
                    .target(getApiUrl() + "/")
                    .request(MediaType.APPLICATION_JSON)
                    .get(ApiInfo.class);
        } catch (IllegalArgumentException | NullPointerException e) {
            logger.error(e.getMessage());
            return new ApiInfo();
        }
    }

    /**
     * Enumerates the supported REST API versions exposed by the Goobi viewer.
     */
    public enum Version {
        v1,
        v2;
    }

}
