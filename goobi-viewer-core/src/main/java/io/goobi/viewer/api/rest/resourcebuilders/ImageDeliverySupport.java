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
package io.goobi.viewer.api.rest.resourcebuilders;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_IMAGE;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

import javax.imageio.IIOException;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.ProtocolException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.jaxrs.DeliveryOptions;
import de.unigoettingen.sub.commons.contentlib.jaxrs.IiifDelivery;
import de.unigoettingen.sub.commons.contentlib.service.ContentErrors;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.media.MediaPaths;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers;
import io.goobi.viewer.controller.imaging.WatermarkHandler;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Connects the image resources of the viewer to the shared {@link IiifDelivery} of the content server.
 *
 * <p>
 * Adds what only the viewer knows: the {@code param:*} properties of the filters and the requested IIIF version; access is decided by the
 * request filters, not here. Jersey creates a resource before the post-match filters run, so these are only visible once a resource
 * method is called; this class therefore builds the {@link DeliveryOptions} anew on every call. The services are created on first use, so a
 * missing cache manager only fails where a service actually needs it.
 */
public class ImageDeliverySupport {

    private static final Logger logger = LogManager.getLogger(ImageDeliverySupport.class);

    /** Request parameter or attribute that selects the IIIF Image API version. */
    public static final String IIIF_VERSION = "iiif_version";

    /** Separator of the page files of a page range pdf, in the file name segment and towards the content server. */
    public static final String MULTI_FILE_SEPARATOR = "$";

    private static final String PROPERTY_PREFIX_PARAMETER = "param:";
    private static final String PROPERTY_IGNORE_WATERMARK = PROPERTY_PREFIX_PARAMETER + "ignoreWatermark";

    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final ContainerRequestContext context;
    private final ContentServerCacheManager cacheManager;
    private final Set<String> allowedParameters;

    private IiifDelivery delivery;

    /**
     * Creates a new ImageDeliverySupport instance without a servlet response.
     *
     * <p>
     * Stores the request objects only; reads nothing from them until a method is called. Without a servlet response, the Content-Location header of
     * image information, pdf and redirect responses and the early Content-Type header of image responses are not written.
     *
     * @param request servlet request, may be null
     * @param context JAX-RS request context
     * @param cacheManager content server cache manager, may be null as long as no service needs it
     * @should defer the use of a missing cache manager until a service is needed
     */
    public ImageDeliverySupport(HttpServletRequest request, ContainerRequestContext context, ContentServerCacheManager cacheManager) {
        this(request, null, context, cacheManager);
    }

    /**
     * Creates a new ImageDeliverySupport instance that also writes headers to the servlet response.
     *
     * <p>
     * Stores the request objects only; reads nothing from them until a method is called. Only the request parameters in
     * {@link IcsParameterAllowlistRequest#IMAGE_AND_PDF_PARAMETERS} reach the content server.
     *
     * @param request servlet request, may be null
     * @param response servlet response for headers of methods that do not return a {@link Response}, may be null
     * @param context JAX-RS request context
     * @param cacheManager content server cache manager, may be null as long as no service needs it
     */
    public ImageDeliverySupport(HttpServletRequest request, HttpServletResponse response, ContainerRequestContext context,
            ContentServerCacheManager cacheManager) {
        this(request, response, context, cacheManager, IcsParameterAllowlistRequest.IMAGE_AND_PDF_PARAMETERS);
    }

    /**
     * Creates a new ImageDeliverySupport instance that passes only the given request parameters to the content server.
     *
     * <p>
     * Stores the request objects only; reads nothing from them until a method is called.
     *
     * @param request servlet request, may be null
     * @param response servlet response for headers of methods that do not return a {@link Response}, may be null
     * @param context JAX-RS request context
     * @param cacheManager content server cache manager, may be null as long as no service needs it
     * @param allowedParameters names of the request parameters the content server may read; see {@link IcsParameterAllowlistRequest}
     */
    public ImageDeliverySupport(HttpServletRequest request, HttpServletResponse response, ContainerRequestContext context,
            ContentServerCacheManager cacheManager, Set<String> allowedParameters) {
        this.request = request;
        this.response = response;
        this.context = context;
        this.cacheManager = cacheManager;
        this.allowedParameters = Set.copyOf(allowedParameters);
    }

    /**
     * Returns the query parameters of the request merged with the {@code param:*} properties set by request filters.
     *
     * <p>Only the allowed request parameters are visible. The content server ignores client parameters that select sources, templates,
     * watermarks or limits unless the delivery options or its configuration name them; the delivery options name the allowed request
     * parameters, so the footer route keeps <code>watermarkText</code> and <code>watermarkId</code> of the client.
     *
     * @return a new map; without a servlet request only the filter properties
     * @should read filter properties set after construction
     * @should pass only allowed request parameters
     */
    public Map<String, String> parameters() {
        return new HashMap<>(delivery().parameters(options()));
    }

    /**
     * Checks whether the request asks for the IIIF Image API 3, first by request parameter, then by request attribute {@value #IIIF_VERSION}.
     *
     * @return true if the requested version starts with "3"
     * @should read the iiif version from the request parameter before the request attribute
     */
    public boolean isIiif3() {
        return isIiif3(request);
    }

    /**
     * Checks whether a request asks for the IIIF Image API 3, first by request parameter, then by request attribute {@value #IIIF_VERSION}.
     *
     * @param request servlet request, may be null
     * @return true if the requested version starts with "3"
     */
    public static boolean isIiif3(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String version = request.getParameter(IIIF_VERSION);
        if (StringUtils.isBlank(version)) {
            version = (String) request.getAttribute(IIIF_VERSION);
        }
        return StringUtils.isNotBlank(version) && version.startsWith("3");
    }

    /**
     * Redirects to the info.json below the given resource uri.
     *
     * @param resourceUri public uri of the image
     * @return a 303 response
     */
    public Response redirectToInfo(URI resourceUri) {
        return delivery().redirectToInfo(resourceUri);
    }

    /**
     * Renders an image transformation described by IIIF path parameters; see {@link IiifDelivery#image(URI, IiifImageParameters, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param iiif IIIF path parameters
     * @return a 200 response streaming the image, or a 304 response
     * @throws ContentLibException if a parameter is invalid or the source does not exist
     * @should use filter properties and attributes set after construction
     */
    public Response image(URI imageUri, IiifImageParameters iiif) throws ContentLibException {
        return delivery().image(imageUri, iiif, options());
    }

    /**
     * Renders an image transformation of an external image like {@link #image(URI, IiifImageParameters)}, but answers a source that the content
     * server refuses or cannot reach with a not found error instead of a server error.
     *
     * @param imageUri external image uri
     * @param iiif IIIF path parameters
     * @return a 200 response streaming the image, or a 304 response
     * @throws ContentLibException if a parameter is invalid or the source does not exist or cannot be reached
     * @should answer remote source that cannot be reached with not found
     */
    public Response externalImage(URI imageUri, IiifImageParameters iiif) throws ContentLibException {
        Response rendered;
        try {
            rendered = image(imageUri, iiif);
        } catch (ContentLibException e) {
            throw refusedSourceToNotFound(imageUri, e);
        }
        if (!(rendered.getEntity() instanceof StreamingOutput streaming)) {
            return rendered;
        }
        StreamingOutput guarded = out -> {
            try {
                streaming.write(out);
            } catch (WebApplicationException e) {
                if (e.getCause() instanceof ContentLibException cause) {
                    throw new WebApplicationException(refusedSourceToNotFound(imageUri, cause));
                }
                throw e;
            }
        };
        return Response.fromResponse(rendered).entity(guarded).build();
    }

    /**
     * Returns the image information of an external image like {@link #imageInformation(URI, URI)}, but answers a source that the content server
     * refuses or cannot reach with a not found error instead of a server error.
     *
     * @param imageUri external image uri
     * @param resourceUri public uri of the image, used as id
     * @return the image information
     * @throws ContentLibException if the source does not exist or cannot be read
     * @should answer remote source that cannot be reached with not found
     */
    public ImageInformation externalImageInformation(URI imageUri, URI resourceUri) throws ContentLibException {
        try {
            return imageInformation(imageUri, resourceUri);
        } catch (ContentLibException e) {
            throw refusedSourceToNotFound(imageUri, e);
        }
    }

    /**
     * Returns the IIIF 2 image information of an external image like {@link #imageInformationForXml(URI, URI)}, but answers a source that the
     * content server refuses or cannot reach with a not found error instead of a server error.
     *
     * @param imageUri external image uri
     * @param resourceUri public uri of the image, used as id
     * @return the image information
     * @throws ContentLibException if the source does not exist or cannot be read
     * @should answer remote source that cannot be reached with not found
     */
    public ImageInformation externalImageInformationForXml(URI imageUri, URI resourceUri) throws ContentLibException {
        try {
            return imageInformationForXml(imageUri, resourceUri);
        } catch (ContentLibException e) {
            throw refusedSourceToNotFound(imageUri, e);
        }
    }

    /**
     * Returns a not found exception without cause if the content server failed to fetch a remote source because it refused or could not reach
     * it, and the given exception otherwise.
     *
     * <p>Only http and https sources are translated, and only failures that would otherwise be answered with a server error: fetching fails with
     * an {@link IOException} (refused connection, refused redirect, timeout, status other than 2xx) or a {@link ProtocolException} below the
     * content server exception. An {@link IIOException} means the source was fetched but cannot be decoded, and a failure to write to the client
     * (the exact message "Error writing image" of the content server) is no source failure; both stay server errors, as does every
     * failure of a local source. A not found error of the content server names the url and is replaced as well. The cause is only logged at
     * debug level, so that neither urls nor paths reach the client or the log.
     *
     * @param source uri of the source
     * @param e exception of the content server
     * @return the exception to throw
     * @should translate failure of remote source to not found without cause
     * @should keep failure of local source
     * @should keep failure of writing to the client
     * @should keep decoding failure of remote source
     */
    ContentLibException refusedSourceToNotFound(URI source, ContentLibException e) {
        if (source == null || !("http".equalsIgnoreCase(source.getScheme()) || "https".equalsIgnoreCase(source.getScheme()))) {
            return e;
        }
        if (e instanceof ContentNotFoundException) {
            return sourceNotAvailable();
        }
        if (ContentErrors.httpStatus(e) != HttpServletResponse.SC_INTERNAL_SERVER_ERROR
                || "Error writing image".equals(e.getMessage())) {
            return e;
        }
        for (Throwable cause = e.getCause(); cause != null && cause != cause.getCause(); cause = cause.getCause()) {
            if (cause instanceof IIOException) {
                return e;
            }
            if (cause instanceof IOException || cause instanceof ProtocolException) {
                logger.debug("External image source refused or unreachable: {}", cause.getClass().getSimpleName());
                return sourceNotAvailable();
            }
        }
        return e;
    }

    /** Failures of remote sources are transient, so the answer must not be cached. */
    private ContentLibException sourceNotAvailable() {
        if (response != null && !response.isCommitted()) {
            response.setHeader("Cache-Control", "no-store");
        }
        return new ContentNotFoundException("External image source not available");
    }

    /**
     * Returns the image information of an image in the requested IIIF version; see
     * {@link IiifDelivery#imageInformation(URI, URI, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param resourceUri public uri of the image, used as id
     * @return the image information
     * @throws ContentLibException if the source does not exist or cannot be read
     */
    public ImageInformation imageInformation(URI imageUri, URI resourceUri) throws ContentLibException {
        return delivery().imageInformation(imageUri, resourceUri, options());
    }

    /**
     * Returns the IIIF 2 image information of an image for info.xml; see {@link IiifDelivery#imageInformationForXml(URI, URI, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param resourceUri public uri of the image, used as id
     * @return the image information
     * @throws ContentLibException if the source does not exist or cannot be read
     */
    public ImageInformation imageInformationForXml(URI imageUri, URI resourceUri) throws ContentLibException {
        return delivery().imageInformationForXml(imageUri, resourceUri, options());
    }

    /**
     * Renders an image as a one page pdf; see {@link IiifDelivery#pdf(URI, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @return streaming output that renders the pdf when it is written
     * @throws ContentLibException if the request is invalid or the sources do not exist
     * @should render exactly the files of the page pdf source
     * @should include the alto text of a page in a linked record folder
     */
    public StreamingOutput pdf(URI imageUri) throws ContentLibException {
        return delivery().pdf(imageUri, options());
    }

    /**
     * Copies the original file of an image; see {@link IiifDelivery#originalFile(URI, DeliveryOptions)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @return streaming output that copies the file when it is written
     * @throws ContentLibException if the uri is invalid or the file does not exist
     */
    public StreamingOutput originalFile(URI imageUri) throws ContentLibException {
        return delivery().originalFile(imageUri, options());
    }

    /**
     * Returns the public uri of a record image, which is also its IIIF identifier.
     *
     * <p>Identifier and file name are URL-encoded like in the image urls the viewer builds, the space as <code>+</code>.
     *
     * @param version API version
     * @param pi record identifier
     * @param indexedName file name as listed in the index
     * @return the resource uri
     * @throws IllegalRequestException if no API url is available for the version
     * @should encode file name like the viewer
     */
    public static URI recordImageURI(Version version, String pi, String indexedName) throws IllegalRequestException {
        AbstractApiUrlManager urls = DataManager.getInstance().getRestApiManager().getCMSMediaImageApiManager(version);
        if (urls == null) {
            // No API manager exists while a legacy REST URL is configured
            throw new IllegalRequestException("Image API is not available for the configured REST API URL");
        }
        return URI.create(urls.getApiUrl()
                + RECORDS_FILES_IMAGE.replace("{pi}", URLEncoder.encode(pi, StandardCharsets.UTF_8))
                        .replace("{filename}", URLEncoder.encode(indexedName, StandardCharsets.UTF_8)));
    }

    /**
     * Returns the uri under which the content server reads a resolved image file.
     *
     * <p>The content server decodes a file uri once and keeps a literal <code>+</code>; it is percent-encoded nevertheless, so that no reader
     * of the uri can take it for an encoded space.
     *
     * @param resolved resolved image file
     * @return the file uri of the logical path
     * @should keep plus sign of file name
     */
    public static URI imageSourceURI(ResolvedMediaFile resolved) {
        return URI.create(resolved.path().toUri().toString().replace("+", "%2B"));
    }

    /**
     * Returns the source of a page pdf for the content server: the absolute logical paths of the resolved page files in request order,
     * separated by <code>$</code>.
     *
     * <p>The content server decodes the uri to a path string, splits it at <code>$</code> and percent-decodes every part once more, which would
     * turn a <code>%xx</code> sequence into a character and cut a part at <code>#</code>; a literal <code>+</code> stays a plus sign.
     * Therefore <code>%</code>, <code>+</code> and <code>#</code> of each path are percent-encoded before the uri is built, so that the
     * content server opens exactly the resolved file.
     *
     * @param resolved resolved page files
     * @return the file uri of the joined paths
     * @throws IllegalArgumentException if a path contains the separator <code>$</code>
     * @should join all resolved pages
     * @should encode percent plus and hash of each path
     * @should reject path containing separator
     * @should keep plus sign for the content server
     */
    public static URI pdfSourceURI(ResolvedMediaFile resolved) {
        StringJoiner joined = new StringJoiner(MULTI_FILE_SEPARATOR);
        for (Path path : resolved.paths()) {
            String absolute = path.toAbsolutePath().toString();
            if (absolute.contains(MULTI_FILE_SEPARATOR)) {
                throw new IllegalArgumentException("Page file path contains the page separator");
            }
            joined.add(absolute.replace("%", "%25").replace("+", "%2B").replace("#", "%23"));
        }
        try {
            return new URI("file", null, joined.toString(), null);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Page file paths cannot be converted to a uri", e);
        }
    }

    /**
     * Rejects files that are not gif files, so that the original file route cannot deliver other images in full resolution.
     *
     * @param resolved resolved image
     * @throws ContentLibException if the file cannot be read
     * @throws NotFoundException if the file is no gif file
     * @should accept gif file
     * @should throw not found for other file with gif extension
     */
    public static void requireGif(ResolvedMediaFile resolved) throws ContentLibException {
        try {
            if (!MediaPaths.isGif(resolved.path())) {
                throw new NotFoundException("Not a gif file");
            }
        } catch (IOException e) {
            throw new ContentLibException("Image file cannot be read", e);
        }
    }

    /**
     * Sets the watermark footer of a record page as content server parameters if the request asks for it with
     * {@value WatermarkHandler#PARAM_FOOTER}<code>=true</code>.
     *
     * <p>The client only chooses whether the footer of the page is wanted. Without the flag, the content server draws no footer on images.
     * Footer variant and text are taken from the index; the request parameters that would choose them, or switch the watermark off, never
     * reach the content server.
     *
     * @param resolved resolved page image
     */
    public void addPageFooter(ResolvedMediaFile resolved) {
        addPageFooter(resolved, MediaDeliveryHandlers.forRequest(request).getFooter());
    }

    /**
     * Sets the watermark footer of a record page as content server parameters; see {@link #addPageFooter(ResolvedMediaFile)}.
     *
     * @param resolved resolved page image
     * @param footer watermark handler that reads footer variant and text
     * @should set footer parameters from the index when requested
     * @should not set footer parameters without request
     */
    void addPageFooter(ResolvedMediaFile resolved, WatermarkHandler footer) {
        if (request == null || context == null || !Boolean.parseBoolean(request.getParameter(WatermarkHandler.PARAM_FOOTER))) {
            return;
        }
        // The content server skips the footer of images unless this parameter is given
        context.setProperty(PROPERTY_IGNORE_WATERMARK, Boolean.FALSE.toString());
        try {
            footer.getFooterParameters(resolved.pi(), resolved.indexedNames().get(0))
                    .forEach((name, value) -> context.setProperty(PROPERTY_PREFIX_PARAMETER + name, value));
        } catch (IndexUnreachableException | PresentationException | DAOException e) {
            // Without variant and text the content server draws its default footer
            logger.warn("Watermark footer of the page cannot be determined: {}", e.getMessage());
        }
    }

    /**
     * Returns the name of the pdf file of one or more page files: <code>{pi}_{basename}.pdf</code> for a single page, and for a page range
     * <code>{pi}_{first}_{last}.pdf</code> with the base names of its first and last page file.
     *
     * @param pi record identifier
     * @param indexedNames indexed names of the page files in page order
     * @return the file name
     * @should name single page after its base name
     * @should name page range after first and last page
     */
    public static String pagePdfFileName(String pi, List<String> indexedNames) {
        String first = FilenameUtils.getBaseName(indexedNames.get(0));
        if (indexedNames.size() == 1) {
            return pi + "_" + first + ".pdf";
        }
        return pi + "_" + first + "_" + FilenameUtils.getBaseName(indexedNames.get(indexedNames.size() - 1)) + ".pdf";
    }

    /**
     * Returns the explicitly requested width of an IIIF size parameter.
     *
     * @param size IIIF size parameter
     * @return the width, or empty if the size is invalid or does not name a width
     * @should return the explicit width of a valid size and empty otherwise
     */
    public static Optional<Integer> requestedWidth(String size) {
        return IiifDelivery.requestedWidth(size);
    }

    private IiifDelivery delivery() {
        if (delivery == null) {
            HttpServletRequest allowlisted = request == null ? null : new IcsParameterAllowlistRequest(request, allowedParameters);
            delivery = new IiifDelivery(allowlisted, response, context == null ? null : context.getUriInfo(), cacheManager);
        }
        return delivery;
    }

    /**
     * Built on every call, because filters set the properties and attributes after this instance is created. The allowed request parameters
     * are named as client parameters, so that the content server keeps those it would otherwise ignore as sensitive.
     */
    private DeliveryOptions options() {
        return new DeliveryOptions(isIiif3(), null, filterParameters()).withClientParameters(allowedParameters);
    }

    private Map<String, String> filterParameters() {
        Map<String, String> parameters = new HashMap<>();
        if (context != null) {
            for (String name : context.getPropertyNames()) {
                if (name.startsWith(PROPERTY_PREFIX_PARAMETER) && context.getProperty(name) instanceof String value) {
                    parameters.put(name.substring(PROPERTY_PREFIX_PARAMETER.length()), value);
                }
            }
        }
        return parameters;
    }
}
