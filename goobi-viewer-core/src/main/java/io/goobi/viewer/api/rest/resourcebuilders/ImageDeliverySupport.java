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

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.commons.lang3.StringUtils;

import de.intranda.api.iiif.image.ImageInformation;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotImplementedException;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import de.unigoettingen.sub.commons.contentlib.service.ContentWriter;
import de.unigoettingen.sub.commons.contentlib.service.EntityTags;
import de.unigoettingen.sub.commons.contentlib.service.IiifImageParameters;
import de.unigoettingen.sub.commons.contentlib.service.ImageRequestOptions;
import de.unigoettingen.sub.commons.contentlib.service.ImageService;
import de.unigoettingen.sub.commons.contentlib.service.PdfService;
import de.unigoettingen.sub.commons.contentlib.service.RequestParameters;
import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfiguration;
import de.unigoettingen.sub.commons.contentlib.servlet.model.ImageRequest;
import de.unigoettingen.sub.commons.contentlib.servlet.model.SinglePdfRequest;
import de.unigoettingen.sub.commons.util.PathConverter;
import de.unigoettingen.sub.commons.util.datasource.media.PageSource;
import de.unigoettingen.sub.commons.util.datasource.media.PageSource.IllegalPathSyntaxException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.UriBuilder;

/**
 * Translates between the HTTP layer of an image resource and the content server services for one request.
 *
 * <p>Jersey creates a resource before the post-match filters run, so request attributes and filter properties such as {@code error} or
 * {@code param:*} are only visible once a resource method is called. This class therefore stores the request objects only and reads them anew on
 * every method call. The services are created on first use, so a missing cache manager only fails where a service actually needs it.
 */
public class ImageDeliverySupport {

    /** Request attribute in which request filters store an access error. */
    public static final String REQUEST_ATTRIBUTE_ERROR = "error";

    /** Request parameter or attribute that selects the IIIF Image API version. */
    public static final String IIIF_VERSION = "iiif_version";

    private static final String PROPERTY_PREFIX_PARAMETER = "param:";
    private static final String ATTRIBUTE_THUMBNAIL_SCALE = "thumbnailScale";
    private static final String HEADER_CONTENT_TYPE = "Content-Type";
    private static final String HEADER_CONTENT_LOCATION = "Content-Location";
    private static final String HEADER_ETAG = "ETag";
    private static final String HEADER_IF_NONE_MATCH = "If-None-Match";
    private static final String INFO_JSON = "info.json";

    /** Identifies requests in the log statements and throttle keys of the content server. */
    private static final AtomicLong REQUEST_IDS = new AtomicLong();

    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final ContainerRequestContext context;
    private final ContentServerCacheManager cacheManager;

    private ImageService imageService;
    private PdfService pdfService;

    /**
     * Creates a new ImageDeliverySupport instance without a servlet response.
     *
     * <p>Stores the request objects only; reads nothing from them until a method is called. Without a servlet response, the Content-Location
     * header of image information, pdf and redirect responses and the early Content-Type header of image responses are not written.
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
     * <p>Stores the request objects only; reads nothing from them until a method is called.
     *
     * @param request servlet request, may be null
     * @param response servlet response for headers of methods that do not return a {@link Response}, may be null
     * @param context JAX-RS request context
     * @param cacheManager content server cache manager, may be null as long as no service needs it
     */
    public ImageDeliverySupport(HttpServletRequest request, HttpServletResponse response, ContainerRequestContext context,
            ContentServerCacheManager cacheManager) {
        this.request = request;
        this.response = response;
        this.context = context;
        this.cacheManager = cacheManager;
    }

    /**
     * Returns the query parameters of the request merged with the {@code param:*} properties set by request filters.
     *
     * @return a new modifiable map; empty without a servlet request
     * @should read filter properties set after construction
     */
    public Map<String, String> parameters() {
        if (request == null) {
            return new HashMap<>();
        }
        Map<String, Object> overrides = new HashMap<>();
        if (context != null) {
            for (String name : context.getPropertyNames()) {
                if (name.startsWith(PROPERTY_PREFIX_PARAMETER)) {
                    overrides.put(name.replace(PROPERTY_PREFIX_PARAMETER, ""), context.getProperty(name));
                }
            }
        }
        return RequestParameters.merge(request.getParameterMap(), overrides);
    }

    /**
     * Throws the access error a request filter stored in the request attribute {@value #REQUEST_ATTRIBUTE_ERROR}, if any.
     *
     * @throws ContentLibException the stored exception itself, or a ContentLibException wrapping or describing any other stored value
     * @should wrap an access error that is not a content library exception
     */
    public void throwAccessError() throws ContentLibException {
        Object error = request == null ? null : request.getAttribute(REQUEST_ATTRIBUTE_ERROR);
        if (error instanceof ContentLibException e) {
            throw e;
        } else if (error instanceof Throwable t) {
            throw new ContentLibException(t);
        } else if (error != null) {
            throw new ContentLibException(error.toString());
        }
    }

    /**
     * Checks whether the request asks for the IIIF Image API 3, first by request parameter, then by request attribute {@value #IIIF_VERSION}.
     *
     * @return true if the requested version starts with "3"
     * @should read the iiif version from the request parameter before the request attribute
     */
    public boolean isIiif3() {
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
     * @should redirect to the info json below the resource uri
     */
    public Response redirectToInfo(URI resourceUri) {
        ResponseBuilder builder = Response.seeOther(UriBuilder.fromUri(resourceUri).path(INFO_JSON).build());
        if (response != null) {
            builder.header(HEADER_CONTENT_TYPE, response.getContentType());
        }
        return builder.build();
    }

    /**
     * Renders an image transformation described by IIIF path parameters.
     *
     * <p>The access error is thrown before the existence of the source is checked, so a denied request never reveals whether the image exists.
     * The answer is 304 if the If-None-Match header matches the entity tag; otherwise the body renders the image only when it is written. Both
     * answers carry the weak entity tag and, if it may be disclosed, the Content-Location of the source.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param iiif IIIF path parameters
     * @return a 200 response streaming the image, or a 304 response
     * @throws ContentLibException if access is denied, a parameter is invalid or the source does not exist
     * @should throw an access error set by a filter after construction before checking that the image exists
     * @should answer not modified with the unchanged weak entity tag
     * @should resolve a relative image uri against the image source property
     * @should stream the image with content type and content location headers
     * @should omit the content location when the parameters forbid disclosing it
     * @should fail writing an unreadable image with a WebApplicationException caused by a ContentLibException
     * @should throw ContentNotFoundException for a missing image without access error
     */
    public Response image(URI imageUri, IiifImageParameters iiif) throws ContentLibException {
        boolean iiif3 = isIiif3();
        ImageFileFormat fileFormat = ImageFileFormat.getImageFileFormatFromFileExtension(iiif.format());
        // set first so that error responses for invalid IIIF parameters carry it as well; mirrors the checks of createImageRequest
        if (response != null && fileFormat != null && !(iiif3 && Scale.FULL_SIZE.equals(iiif.size()))) {
            response.setHeader(HEADER_CONTENT_TYPE, fileFormat.getMimeType());
        }
        throwAccessError();

        Map<String, String> parameters = parameters();
        ImageService service = imageService();
        ImageRequestOptions options = new ImageRequestOptions(iiif3, thumbnailScale());
        ImageRequest imageRequest = service.createImageRequest(REQUEST_IDS.incrementAndGet(), imageUri, iiif, parameters, options);
        service.checkSourceExists(imageRequest);
        Optional<URI> location = service.contentLocation(Optional.ofNullable(imageRequest.getImageSource()).orElse(imageUri), parameters);

        // the date is read once: with the current-time fallback, a second read could produce a different entity tag
        long date = service.getCachedDate(imageRequest, service.getCache(imageRequest));
        boolean notModified = request != null && EntityTags.matches(request.getHeader(HEADER_IF_NONE_MATCH), date);
        ResponseBuilder builder;
        if (notModified) {
            builder = Response.notModified();
        } else {
            builder = Response.ok(renderedOutput(service.imageWriter(imageRequest))).header(HEADER_CONTENT_TYPE, fileFormat.getMimeType());
        }
        // a header, not ResponseBuilder#tag, which would turn the weak entity tag into a strong one
        builder.header(HEADER_ETAG, EntityTags.build(date));
        location.ifPresent(uri -> builder.header(HEADER_CONTENT_LOCATION, uri.toString()));
        return builder.build();
    }

    /**
     * Returns the IIIF image information of an image for info.json.
     *
     * <p>Checks access first, then the existence of the source. The base uri of the request is used to advertise additional services.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param resourceUri public uri of the image, used as id
     * @return IIIF 3 information if requested, otherwise IIIF 2 information
     * @throws ContentLibException if access is denied, the source does not exist or cannot be read
     * @should throw a stored access error
     * @should throw the access error before checking that the image exists
     * @should return the information with the resource uri as id and disclose the content location
     */
    public ImageInformation imageInformation(URI imageUri, URI resourceUri) throws ContentLibException {
        throwAccessError();
        Map<String, String> parameters = parameters();
        imageService().checkSourceExists(imageUri, parameters);
        addContentLocation(imageService().resolveImageSource(imageUri, parameters), imageUri, parameters);
        return imageService().getImageInformation(imageUri, resourceUri, context.getUriInfo().getBaseUri(), isIiif3(), parameters);
    }

    /**
     * Returns the IIIF 2 image information of an image for info.xml; same access and existence checks as
     * {@link #imageInformation(URI, URI)}.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @param resourceUri public uri of the image, used as id
     * @return image information
     * @throws ContentLibException if access is denied, the source does not exist or cannot be read
     * @should throw the access error before checking that the image exists
     * @should throw ContentNotFoundException for a missing image
     */
    public ImageInformation imageInformationForXml(URI imageUri, URI resourceUri) throws ContentLibException {
        throwAccessError();
        Map<String, String> parameters = parameters();
        imageService().checkSourceExists(imageUri, parameters);
        addContentLocation(imageService().resolveImageSource(imageUri, parameters), imageUri, parameters);
        return imageService().getImageInformationForXml(imageUri, resourceUri, parameters);
    }

    /**
     * Renders an image as a single page pdf.
     *
     * <p>Checks access first, then whether the image or the pdf source of each page exists. The Content-Location is the pdf source if the content
     * server is configured to use pdf sources, otherwise the image source.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @return output that renders the pdf when it is written
     * @throws ContentLibException if access is denied, the request is invalid or no source of a page exists
     * @should throw the access error before checking that the image exists
     * @should throw ContentNotFoundException for a missing image
     */
    public StreamingOutput pdf(URI imageUri) throws ContentLibException {
        throwAccessError();
        Map<String, String> parameters = parameters();
        long requestId = REQUEST_IDS.incrementAndGet();
        try {
            SinglePdfRequest pdfRequest = new SinglePdfRequest(requestId, PathConverter.getPath(imageUri).toString(), parameters);
            for (PageSource pageSource : pdfRequest.getPageSources()) {
                ImageService.checkAnyLocalSourceExists(pageSource.getImageUri(), pageSource.getPdfUrl());
            }
            boolean usePdf = ContentServerConfiguration.getInstance().getUsePdf();
            addContentLocation(usePdf ? pdfRequest.getPdfSource() : pdfRequest.getImageSource(), imageUri, parameters);
            return renderedOutput(pdfService().singleImagePdfWriter(requestId, imageUri, parameters));
        } catch (URISyntaxException e) {
            throw new IllegalRequestException(e.toString());
        }
    }

    /**
     * Delivers the source file of an image without any transformation.
     *
     * @param imageUri image uri, absolute or relative to the "imageSource" parameter
     * @return output that copies the file when it is written
     * @throws ContentLibException if access is denied, the uri cannot be resolved or the source does not exist
     * @should throw the access error before checking that the image exists
     * @should copy the source file unchanged
     */
    public StreamingOutput originalFile(URI imageUri) throws ContentLibException {
        throwAccessError();
        try {
            Map<String, String> parameters = parameters();
            imageService().checkSourceExists(imageUri, parameters);
            ContentWriter writer = imageService().originalFileWriter(imageUri, parameters);
            return out -> {
                try {
                    writer.writeTo(out);
                } catch (ContentLibException e) {
                    throw new WebApplicationException(e);
                }
            };
        } catch (IllegalPathSyntaxException e) {
            throw new IllegalRequestException(e);
        }
    }

    /**
     * Returns the explicit width the IIIF size parameter asks for.
     *
     * @param size IIIF size parameter
     * @return the width, or empty if the size is invalid or does not name a width
     * @should return the explicit width of a valid size and empty otherwise
     */
    public static Optional<Integer> requestedWidth(String size) {
        Scale scale;
        try {
            scale = Scale.getScaleMethod(size);
        } catch (IllegalRequestException | ServiceNotImplementedException e) {
            return Optional.empty();
        }
        String width = scale.getWidth();
        if (width == null || !width.matches("\\d+")) {
            return Optional.empty();
        }
        try {
            return Optional.of(Integer.parseInt(width));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private ImageService imageService() {
        if (imageService == null) {
            imageService = new ImageService(cacheManager);
        }
        return imageService;
    }

    private PdfService pdfService() {
        if (pdfService == null) {
            pdfService = new PdfService(cacheManager);
        }
        return pdfService;
    }

    private String thumbnailScale() {
        Object scale = request == null ? null : request.getAttribute(ATTRIBUTE_THUMBNAIL_SCALE);
        if (scale instanceof Float f) {
            return Float.toString(f);
        }
        return (String) scale;
    }

    private void addContentLocation(URI source, URI imageUri, Map<String, String> parameters) {
        if (response != null) {
            imageService().contentLocation(Optional.ofNullable(source).orElse(imageUri), parameters)
                    .ifPresent(uri -> response.addHeader(HEADER_CONTENT_LOCATION, uri.toString()));
        }
    }

    private static StreamingOutput renderedOutput(ContentWriter writer) {
        return out -> {
            try {
                writer.writeTo(out);
                // CHECKSTYLE:OFF
            } catch (Throwable e) { //NOSONAR
                // Throwable: overload, timeout and errors raised by native image codecs or the pdf renderer must all reach the
                // exception mappers as WebApplicationException
                throw new WebApplicationException(e);
            }
            // CHECKSTYLE:ON
        };
    }
}
