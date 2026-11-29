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
package io.goobi.viewer.controller.imaging;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.unigoettingen.sub.commons.util.PathConverter;
import de.unigoettingen.sub.commons.util.PublicHostPolicy;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.media.InvalidMediaFileNameException;
import io.goobi.viewer.api.rest.media.MediaFileName;
import io.goobi.viewer.api.rest.media.MediaPaths;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.servlets.utils.ServletUtils;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Session independent bundle of the URL handlers used for media delivery (thumbnails, images, PDFs, watermarks, IIIF, ...) together with the URL
 * classification checks (external/CMS/temp/static image URL).
 *
 * <p>
 * Unlike the session scoped {@link io.goobi.viewer.managedbeans.ImageDeliveryBean}, this class does not depend on an HTTP session and can safely be
 * used from REST resources, servlets and filters without causing a session to be created. All handlers only depend on the configuration, the REST API
 * URL managers and the servlet path (scheme, host and context path) of the request.
 */
public class MediaDeliveryHandlers {

    private static final Logger logger = LogManager.getLogger(MediaDeliveryHandlers.class);

    /** Request attribute under which {@link #forRequest(HttpServletRequest)} caches its instance for the duration of a request. */
    static final String REQUEST_ATTRIBUTE = MediaDeliveryHandlers.class.getName();

    private final Configuration config;
    private final String servletPath;
    private final String staticImagesURI;
    private final IIIFUrlHandler iiif;
    private final ImageHandler images;
    private final ThumbnailHandler thumbs;
    private final PdfHandler pdf;
    private final WatermarkHandler footer;
    private final MediaHandler media;
    private final Object3DHandler objects3d;
    private final IIIFPresentationAPIHandler presentation;

    /**
     * Constructor.
     *
     * @param servletPath servlet path including scheme, host and context path; may be empty if unknown
     * @param config viewer configuration to read settings from
     * @param dataUrlManager URL manager for data (IIIF) API endpoints
     * @param contentUrlManager URL manager for content delivery endpoints; may be null
     */
    public MediaDeliveryHandlers(String servletPath, Configuration config, AbstractApiUrlManager dataUrlManager,
            AbstractApiUrlManager contentUrlManager) {
        this.config = config;
        this.servletPath = servletPath == null ? "" : servletPath;
        this.staticImagesURI = getStaticImagesPath(this.servletPath, config.getTheme());

        this.iiif = new IIIFUrlHandler(contentUrlManager);
        this.images = new ImageHandler(contentUrlManager);
        this.objects3d = contentUrlManager != null ? new Object3DHandler(contentUrlManager) : new Object3DHandler(config);
        this.footer = new WatermarkHandler(config, config.getIIIFApiUrl());
        this.thumbs = new ThumbnailHandler(iiif, this.staticImagesURI);
        this.pdf = contentUrlManager != null ? new PdfHandler(footer, contentUrlManager) : new PdfHandler(footer, config);
        this.media = new MediaHandler(contentUrlManager);
        IIIFPresentationAPIHandler presentationHandler = null;
        try {
            presentationHandler = new IIIFPresentationAPIHandler(dataUrlManager, config);
        } catch (URISyntaxException e) {
            logger.error("Failed to initalize presentation api handler {}", e.getMessage());
        }
        this.presentation = presentationHandler;
    }

    /**
     * Creates handlers for the given servlet path, using configuration and REST API URL managers from the {@link DataManager}.
     *
     * @param servletPath servlet path including scheme, host and context path; may be empty if unknown
     * @return a new instance
     */
    public static MediaDeliveryHandlers create(String servletPath) {
        DataManager dm = DataManager.getInstance();
        return new MediaDeliveryHandlers(servletPath, dm.getConfiguration(), dm.getRestApiManager().getIIIFDataApiManager(),
                dm.getRestApiManager().getContentApiManager().orElse(null));
    }

    /**
     * Returns handlers for the given request. The instance is cached as a request attribute so repeated calls within the same request don't rebuild
     * the handlers. Never touches the HTTP session.
     *
     * @param request current request; may be null, in which case an instance with empty servlet path is returned
     * @return handlers for the given request
     * @should cache instance in request
     * @should not create session
     * @should use servlet path of request
     */
    public static MediaDeliveryHandlers forRequest(HttpServletRequest request) {
        if (request == null) {
            return create("");
        }
        Object cached = request.getAttribute(REQUEST_ATTRIBUTE);
        if (cached instanceof MediaDeliveryHandlers handlers) {
            return handlers;
        }
        MediaDeliveryHandlers handlers = create(ServletUtils.getServletPathWithHostAsUrlFromRequest(request));
        request.setAttribute(REQUEST_ATTRIBUTE, handlers);
        return handlers;
    }

    /**
     * Retrieves the url path to the viewer image resource folder. If the theme is given, the image resource folder within the theme is returned.
     *
     * @param servletPath base servlet path including host
     * @param theme The name of the theme housing the images. If this is null or empty, the images are taken from the viewer core
     * @return The url to the images folder in resources (possibly in the given theme)
     */
    public static String getStaticImagesPath(String servletPath, String theme) {
        StringBuilder sb = new StringBuilder(servletPath == null ? "" : servletPath);
        if (!sb.toString().endsWith("/")) {
            sb.append("/");
        }
        sb.append("resources").append("/");
        if (StringUtils.isNotBlank(theme)) {
            sb.append("themes").append("/").append(theme).append("/");
        }
        sb.append("images").append("/");
        return sb.toString();
    }

    /**
     * Returns true if the given String denotes an absolute url that is not a file url and does not start with the given servlet path.
     *
     * @param url the string to test
     * @param servletPath servlet path including scheme, host and context path
     * @return whether the given string denotes to an external url resource
     * @should return true for absolute http url of other host
     * @should return false for url within servlet path
     * @should return false for file url
     * @should return false for relative url
     */
    public static boolean isExternalUrl(String url, String servletPath) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = new URI(url);
            if (uri.isAbsolute() && !uri.getScheme().toLowerCase().startsWith("file")) {
                return !url.startsWith(servletPath == null ? "" : servletPath);
            }
            return false;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /**
     * Tests whether the given url points to a cms media file - i.e. any file within the configured cms media path.
     *
     * @param url The url to test
     * @param config viewer configuration
     * @return true if the url points to a cms media file
     */
    public static boolean isCmsUrl(String url, Configuration config) {
        return isInFolder(url, config.getViewerHome() + config.getCmsMediaFolder());
    }

    /**
     * Tests whether the given url points to a temporary media file - i.e. any file within the configured temp media path.
     *
     * @param url The url to test
     * @param config viewer configuration
     * @return true if the url points to a temp media file
     */
    public static boolean isTempUrl(String url, Configuration config) {
        return isInFolder(url, config.getViewerHome() + config.getTempMediaFolder());
    }

    /**
     * @param url URL to test
     * @param config viewer configuration
     * @return true if given url is cms or temp url; false otherwise
     * @should return false for uri of unknown scheme
     */
    public static boolean isPublicUrl(String url, Configuration config) {
        return isCmsUrl(url, config) || isTempUrl(url, config);
    }

    /**
     * Tests whether the given url points to a static image resource within the configured theme.
     *
     * @param url the url to test
     * @param viewerBaseUrl base url of this viewer instance including scheme, host, port and context path
     * @param config viewer configuration
     * @return true if the url points to a static image resource within the current theme
     */
    public static boolean isStaticImageUrl(String url, String viewerBaseUrl, Configuration config) {
        return url != null && url.startsWith(getStaticImagesPath(viewerBaseUrl, config.getTheme()));
    }

    /**
     * Tests whether the given url points to a resource that is not subject to record access conditions: an external url, a cms or temp media file or
     * a static image of the theme.
     *
     * @param url the url to test
     * @param servletPath servlet path including scheme, host and context path
     * @param config viewer configuration
     * @return true if access to the given url is not restricted by access conditions
     * @should return true for external url
     * @should return true for static image url
     * @should return false for record image file name
     */
    public static boolean isUnrestrictedUrl(String url, String servletPath, Configuration config) {
        return isExternalUrl(url, servletPath) || isPublicUrl(url, config) || isStaticImageUrl(url, servletPath, config);
    }

    /**
     * Parses the plain url of an external image and checks whether the external image endpoint may fetch and deliver it without any record
     * access check. Allowed are
     * <ul>
     * <li>http(s) urls matching one of the configured restricted urls ({@code viewer.externalContent.restrictedUrls}), regardless of the host,</li>
     * <li>static theme images of this viewer instance,</li>
     * <li>other http(s) urls of hosts which resolve exclusively to public addresses; the host is registered with the content server's
     * {@link PublicHostPolicy}, so that the connection, which resolves the host again, and every redirect it follows only reach public
     * addresses as well, and</li>
     * <li>file urls of a file directly in the cms media folder.</li>
     * </ul>
     * Everything else (loopback, private or link-local addresses, other urls of this viewer instance, other file urls, other schemes) is rejected, so
     * the endpoint cannot be used to bypass access conditions or to reach internal services. Http(s) urls with user info, dot segments, path
     * parameters (<code>;</code>) or backslashes are rejected before any other check, also configured ones, since the fetching client would
     * resolve them to another url than the one checked.
     *
     * <p>The own instance is identified by the given base url, which must come from the configuration: a host taken from the request could be
     * chosen by the client.
     *
     * <p>Residual risk: the own instance is only recognized by the host of the configured base url. If it has public addresses, it remains
     * reachable through aliases, IP literals or redirects of external hosts, and such urls are fetched. The protection of the own content
     * therefore relies on a correctly configured base url.
     *
     * <p>The url must be given exactly once decoded and with the escape sequences of the viewer resolved (see
     * {@link MediaFileName#canonicalizeUrl(String)}); it is not decoded again. The returned uri is the one to fetch:
     * characters that are not allowed in a uri are percent-encoded, a file url is the uri of the confined file.
     *
     * @param unescapedUrl the plain image url
     * @param viewerBaseUrl configured base url of this viewer instance including scheme, host, port and context path
     * @param config viewer configuration
     * @return the checked uri to fetch; empty if the url may not be delivered via the external image endpoint
     * @should allow http url of public host
     * @should register public host with the content server
     * @should reject loopback and private addresses
     * @should reject url of own host
     * @should allow static theme image of own host
     * @should reject theme image path that leaves the theme image folder
     * @should allow configured restricted url even on internal host
     * @should reject non http restricted url
     * @should allow file url only for files in the cms media folder
     * @should reject other schemes and malformed urls
     * @should reject percent sign and user info
     * @should reject dot segments path parameters and user info also in configured urls
     * @should reject addresses of special purpose ranges
     * @should reject documentation and teredo addresses
     * @should encode characters not allowed in a uri
     * @should keep redirects of registered hosts off internal addresses
     * @should refuse registered host that resolves to an internal address at connection time
     */
    public static Optional<URI> parseAllowedExternalImageUrl(String unescapedUrl, String viewerBaseUrl, Configuration config) {
        if (StringUtils.isBlank(unescapedUrl) || unescapedUrl.indexOf('%') >= 0) {
            return Optional.empty();
        }
        URI uri;
        try {
            uri = new URI(encodeIllegalUriCharacters(unescapedUrl));
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
        if (!uri.isAbsolute() || uri.isOpaque()) {
            return Optional.empty();
        }
        switch (uri.getScheme().toLowerCase(Locale.ROOT)) {
            case "file":
                return cmsMediaFileUri(uri, config);
            case "http":
            case "https":
                break;
            default:
                return Optional.empty();
        }
        String host = uri.getHost();
        if (StringUtils.isBlank(host)) {
            return Optional.empty();
        }
        if (uri.getRawUserInfo() != null || unescapedUrl.indexOf(';') >= 0 || unescapedUrl.indexOf('\\') >= 0
                || containsDotSegments(uri.getPath())) {
            return Optional.empty();
        }
        // Configured restricted urls are explicitly meant to be delivered through this endpoint, possibly from internal hosts.
        // Require both the given and the parsed form to match, so the url actually fetched is the one the pattern was meant for
        if (isRestrictedUrl(unescapedUrl, config) && isRestrictedUrl(uri.toString(), config)) {
            return Optional.of(uri);
        }
        if (isOwnHost(host, viewerBaseUrl)) {
            // The own host is not registered as public only: behind a reverse proxy it may resolve to an internal address
            return isStaticImageUrl(uri.normalize().toString(), viewerBaseUrl, config) ? Optional.of(uri) : Optional.empty();
        }
        if (!resolvesToPublicAddressesOnly(host) || !PublicHostPolicy.requirePublicAddresses(host)) {
            return Optional.empty();
        }
        return Optional.of(uri);
    }

    /**
     * @param url the url to test
     * @param config viewer configuration
     * @return true if the url matches one of the configured restricted external image urls
     */
    static boolean isRestrictedUrl(String url, Configuration config) {
        if (url == null || config.getRestrictedImageUrls() == null) {
            return false;
        }
        return config.getRestrictedImageUrls().stream().anyMatch(regex -> Pattern.compile(regex).matcher(url).matches());
    }

    /**
     * Percent-encodes the characters of a plain url that a uri must not contain; the url contains no percent sign.
     */
    private static String encodeIllegalUriCharacters(String url) {
        StringBuilder sb = new StringBuilder(url.length());
        for (byte b : url.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if (c <= 0x20 || c >= 0x7f || "\"<>\\^`{|}".indexOf(c) >= 0) {
                sb.append('%').append(String.format("%02X", c));
            } else {
                sb.append((char) c);
            }
        }
        return sb.toString();
    }

    /**
     * Returns the uri of the file a file url names, if the file lies directly in the cms media folder and has a valid cms media file name.
     */
    private static Optional<URI> cmsMediaFileUri(URI uri, Configuration config) {
        if (StringUtils.isNotEmpty(uri.getRawAuthority()) || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            return Optional.empty();
        }
        Path folder = Paths.get(config.getViewerHome(), config.getCmsMediaFolder()).toAbsolutePath();
        Path requested = Paths.get(uri.getPath());
        Path fileName = requested.getFileName();
        if (fileName == null || !requested.isAbsolute() || !folder.equals(requested.getParent())) {
            return Optional.empty();
        }
        try {
            String name = MediaFileName.requireValid(fileName.toString(), MediaFileName.Profile.STRICT);
            // The content server decodes the uri string once more, which would turn a '+' into a space
            return MediaPaths.confine(folder, List.of(name)).map(path -> URI.create(path.toUri().toString().replace("+", "%2B")));
        } catch (InvalidMediaFileNameException e) {
            return Optional.empty();
        } catch (IOException e) {
            logger.warn("Cms media file of external image url cannot be checked: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Checks whether a host is the host of this viewer instance. One trailing dot of a fully qualified host name is ignored on both sides, since
     * it names the same host.
     *
     * @param host host of the url to check
     * @param viewerBaseUrl configured base url of this viewer instance
     * @return true if the host is the host of the base url
     * @should ignore one trailing dot of the host
     */
    static boolean isOwnHost(String host, String viewerBaseUrl) {
        if (StringUtils.isBlank(viewerBaseUrl) || host == null) {
            return false;
        }
        try {
            String ownHost = new URI(viewerBaseUrl).getHost();
            return ownHost != null && Strings.CS.removeEnd(ownHost, ".").equalsIgnoreCase(Strings.CS.removeEnd(host, "."));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static boolean containsDotSegments(String path) {
        if (path == null) {
            return false;
        }
        for (String segment : path.split("[/\\\\]")) {
            if (".".equals(segment) || "..".equals(segment)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves the host and checks that none of its addresses is a loopback, wildcard, link-local, site-local, unique-local, carrier-grade NAT or
     * multicast address or an address of this machine. Unresolvable hosts are rejected.
     */
    private static boolean resolvesToPublicAddressesOnly(String host) {
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException | SecurityException e) {
            return false;
        }
        if (addresses.length == 0) {
            return false;
        }
        for (InetAddress address : addresses) {
            if (!isPublicAddress(address)) {
                logger.warn("Rejecting external image url with non-public host {} ({})", host, address.getHostAddress());
                return false;
            }
        }
        return true;
    }

    /**
     * Checks that an address is a global unicast address that is neither of a special purpose range nor an address of this machine. IPv6
     * addresses that embed an IPv4 address (IPv4-compatible, NAT64 and 6to4) are rejected, since they reach the embedded address.
     */
    private static boolean isPublicAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet6Address && isNonPublicIpv6(bytes) || address instanceof Inet4Address && isNonPublicIpv4(bytes)) {
            return false;
        }
        try {
            // Addresses of this machine's network interfaces (e.g. its public ip)
            return NetworkInterface.getByInetAddress(address) == null;
        } catch (SocketException e) {
            return false;
        }
    }

    /**
     * Checks the IPv4 ranges that {@link InetAddress} does not classify: 0.0.0.0/8, carrier-grade NAT 100.64.0.0/10, IETF protocol assignments
     * 192.0.0.0/24, benchmarking 198.18.0.0/15, the documentation ranges 192.0.2.0/24, 198.51.100.0/24 and 203.0.113.0/24, and the reserved
     * 240.0.0.0/4 including the broadcast address.
     */
    private static boolean isNonPublicIpv4(byte[] bytes) {
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        int third = bytes[2] & 0xff;
        return first == 0 || first == 100 && (second & 0xc0) == 64 || first == 192 && second == 0 && (third == 0 || third == 2)
                || first == 198 && (second & 0xfe) == 18 || first == 198 && second == 51 && third == 100
                || first == 203 && second == 0 && third == 113 || first >= 240;
    }

    /**
     * Checks the IPv6 ranges that {@link InetAddress} does not classify: unique local fc00::/7, IPv4-compatible ::/96, NAT64 64:ff9b::/32
     * (covering 64:ff9b::/96 and 64:ff9b:1::/48), Teredo 2001::/32, documentation 2001:db8::/32 and 6to4 2002::/16.
     */
    private static boolean isNonPublicIpv6(byte[] bytes) {
        if ((bytes[0] & 0xfe) == 0xfc) {
            return true;
        }
        boolean ipv4Compatible = true;
        for (int i = 0; i < 12; ++i) {
            ipv4Compatible &= bytes[i] == 0;
        }
        int prefix = (bytes[0] & 0xff) << 8 | bytes[1] & 0xff;
        int second = (bytes[2] & 0xff) << 8 | bytes[3] & 0xff;
        return ipv4Compatible || prefix == 0x0064 && second == 0xff9b || prefix == 0x2001 && (second == 0x0000 || second == 0x0db8)
                || prefix == 0x2002;
    }

    private static boolean isInFolder(final String url, String folder) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = PathConverter.toURI(StringTools.decodeUrl(url));
            if (uri.isOpaque()) {
                // An opaque uri such as "x:name.jpg" has no path that could lie in a folder
                return false;
            }
            Path path = PathConverter.getPath(uri);
            if (path.isAbsolute()) {
                return path.normalize().startsWith(Paths.get(folder));
            }
        } catch (URISyntaxException e) {
            logger.trace(e.toString());
        }
        return false;
    }

    /**
     * @param url the url to test
     * @return true if the url is external with respect to this instance's servlet path
     * @see #isExternalUrl(String, String)
     */
    public boolean isExternalUrl(String url) {
        return isExternalUrl(url, servletPath);
    }

    /**
     * @param url the url to test
     * @return true if the url points to a cms media file
     * @see #isCmsUrl(String, Configuration)
     */
    public boolean isCmsUrl(String url) {
        return isCmsUrl(url, config);
    }

    /**
     * @param url the url to test
     * @return true if the url points to a temp media file
     * @see #isTempUrl(String, Configuration)
     */
    public boolean isTempUrl(String url) {
        return isTempUrl(url, config);
    }

    /**
     * @param url the url to test
     * @return true if the url points to a cms or temp media file
     * @see #isPublicUrl(String, Configuration)
     */
    public boolean isPublicUrl(String url) {
        return isPublicUrl(url, config);
    }

    /**
     * @param url the url to test
     * @return true if the url points to a static image resource of the theme
     */
    public boolean isStaticImageUrl(String url) {
        return url != null && url.startsWith(staticImagesURI);
    }

    public String getServletPath() {
        return servletPath;
    }

    public String getStaticImagesURI() {
        return staticImagesURI;
    }

    public IIIFUrlHandler getIiif() {
        return iiif;
    }

    public ImageHandler getImages() {
        return images;
    }

    public ThumbnailHandler getThumbs() {
        return thumbs;
    }

    public PdfHandler getPdf() {
        return pdf;
    }

    public WatermarkHandler getFooter() {
        return footer;
    }

    public MediaHandler getMedia() {
        return media;
    }

    public Object3DHandler getObjects3D() {
        return objects3d;
    }

    /**
     * @return the presentation API handler; may be null if it could not be initialized
     */
    public IIIFPresentationAPIHandler getPresentation() {
        return presentation;
    }
}
