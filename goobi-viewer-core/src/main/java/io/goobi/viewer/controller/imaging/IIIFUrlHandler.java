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

import static io.goobi.viewer.api.rest.v1.ApiUrls.EXTERNAL_IMAGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.EXTERNAL_IMAGES_IIIF;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_IMAGE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_IMAGE_IIIF;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.IIIFUrlResolver;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageType.Colortype;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.RegionRequest;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Rotation;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.media.InvalidMediaFileNameException;
import io.goobi.viewer.api.rest.media.MediaFileName;
import io.goobi.viewer.api.rest.v2.ApiUrls;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.faces.validators.PIValidator;

/**
 * Utility class for constructing and parsing IIIF Image API and Presentation API URLs.
 *
 * @author Florian Alpers
 */
public class IIIFUrlHandler {

    private static final Logger logger = LogManager.getLogger(IIIFUrlHandler.class);

    private final AbstractApiUrlManager urls;

    /**
     *
     * @param urls API URL manager used to build image resource URLs
     */
    public IIIFUrlHandler(AbstractApiUrlManager urls) {
        this.urls = urls;
    }

    public IIIFUrlHandler(URI apiUrl) {
        this.urls = new ApiUrls(apiUrl.toString());
    }

    public IIIFUrlHandler() {
        this.urls = null;
    }

    /**
     *
     * @param fileUrl file path or URL of the image resource
     * @param docStructIdentifier record identifier (PI) of the parent document
     * @param region IIIF region parameter
     * @param size IIIF size parameter
     * @param rotation IIIF rotation parameter
     * @param quality IIIF quality parameter
     * @param format IIIF format parameter
     * @return Generated URL
     * @should url from file
     * @should url from local url
     * @should url from external image url
     * @should url from external image url containing nested url
     * @should url from local file url
     * @should url from local file url with space
     * @should url from windows file url
     * @should pass direct image url unchanged
     * @should reject invalid url delivered through the external image endpoint
     */
    public String getIIIFImageUrl(String fileUrl, String docStructIdentifier, String region, String size, String rotation, String quality,
            String format) {
        String apiUrl = this.urls == null ? DataManager.getInstance().getConfiguration().getIIIFApiUrl() : this.urls.getApiUrl() + "/";
        return getIIIFImageUrl(apiUrl, fileUrl, docStructIdentifier, region, size, rotation,
                quality, format);
    }

    /**
     * Returns a link to the actual image of the given page, delivered via IIIF api using the given parameters.
     *
     * @param apiUrl base URL of the IIIF image API
     * @param inFileUrl file path or URL of the image resource
     * @param docStructIdentifier record identifier (PI) of the parent document
     * @param region IIIF region parameter
     * @param size IIIF size parameter
     * @param rotation IIIF rotation parameter
     * @param quality IIIF quality parameter
     * @param format IIIF format parameter
     * @return Generated URL
     */
    public String getIIIFImageUrl(String apiUrl, final String inFileUrl, final String docStructIdentifier, String region, String size,
            String rotation, String quality, String format) {
        String fileUrl = inFileUrl;
        try {
            // http(s) URLs are never internal; skip PathConverter.isInternalUrl() for them because it converts the URL path into a file system
            // path, which fails on Windows for URLs whose path contains a ':' (e.g. CDN proxy URLs with a nested URL)
            boolean internalUrl = !ImageHandler.isExternalUrl(fileUrl) && PathConverter.isInternalUrl(fileUrl);
            if (internalUrl || ImageHandler.isRestrictedUrl(fileUrl)) {
                try {
                    URI uri = PathConverter.toURI(fileUrl);
                    if (StringUtils.isBlank(uri.getScheme())) {
                        uri = new URI("file", fileUrl, null);
                    }
                    fileUrl = uri.toString();
                } catch (URISyntaxException e) {
                    logger.warn("file url {} is not a valid url: {}", fileUrl, e.getMessage());
                }
                if (!isDeliverableExternalImageUrl(fileUrl)) {
                    return "";
                }
                if (urls != null) {
                    fileUrl = StringTools.escapeCriticalUrlChracters(fileUrl, false);
                    // fileUrl is already URI-encoded (uri.toString()) with critical characters escaped
                    return urls.path(EXTERNAL_IMAGES, EXTERNAL_IMAGES_IIIF)
                            .paramsEncoded(fileUrl, region, size, rotation, quality, format)
                            .toString();
                }
                StringBuilder sb = new StringBuilder(apiUrl);
                sb.append("images/external/").append(StringTools.escapeCriticalUrlChracters(fileUrl, false));
                return IIIFUrlResolver.getIIIFImageUrl(sb.toString(), region, size, rotation, quality, format);
            } else if (ImageHandler.isExternalUrl(fileUrl)) {
                fileUrl = fileUrl.replace(" ", "+"); // Hotfix for URIs that contain spaces in the image file name
                if (IIIFUrlResolver.isIIIFImageUrl(fileUrl)) {
                    return IIIFUrlResolver.getModifiedIIIFFUrl(fileUrl, region, size, rotation, quality, format);
                } else if (ImageHandler.isImageUrl(fileUrl, false)) {
                    // The browser loads the image directly; the server never fetches this url
                    return fileUrl;
                } else {
                    //assume its a iiif id
                    if (fileUrl.endsWith("info.json")) {
                        fileUrl = fileUrl.substring(0, fileUrl.length() - 9);
                    }
                    StringBuilder sb = new StringBuilder(StringTools.appendTrailingSlash(fileUrl));
                    sb.append(region).append("/");
                    sb.append(size).append("/");
                    sb.append(rotation).append("/");
                    sb.append("default.").append(format);
                    return sb.toString();
                }
            } else {
                String usedocStructIdentifier = docStructIdentifier;
                if (urls != null) {
                    //In the case of multivolume thumbnails in first-volume mode, a path consisting of both pi and filename is given.
                    //parse that path to get correct url for thumbnail
                    //TODO: find a more robust solution
                    Path filePath = Paths.get(fileUrl);
                    if (filePath.getNameCount() == 2) {
                        usedocStructIdentifier = filePath.getName(0).toString();
                        fileUrl = filePath.getName(1).toString();
                    }
                    if (!isValidRecordFile(usedocStructIdentifier, fileUrl)) {
                        return "";
                    }
                    return urls.path(RECORDS_FILES_IMAGE, RECORDS_FILES_IMAGE_IIIF)
                            .paramsEncoded(URLEncoder.encode(usedocStructIdentifier, StringTools.DEFAULT_ENCODING),
                                    URLEncoder.encode(fileUrl, StringTools.DEFAULT_ENCODING), region, size, rotation,
                                    "default", format)
                            .build();
                }
                //if the fileUrl contains a "/", then the part before that is the actual docStructIdentifier
                int separatorIndex = fileUrl.indexOf("/");
                if (separatorIndex > 0) {
                    usedocStructIdentifier = fileUrl.substring(0, separatorIndex);
                    fileUrl = fileUrl.substring(separatorIndex + 1);
                }
                if (!isValidRecordFile(usedocStructIdentifier, fileUrl)) {
                    return "";
                }

                StringBuilder sb = new StringBuilder(apiUrl);
                sb.append("image/{pi}/{filename}"
                        .replace("{pi}", URLEncoder.encode(usedocStructIdentifier, StringTools.DEFAULT_ENCODING))
                        .replace("{filename}",
                                URLEncoder.encode(fileUrl, StringTools.DEFAULT_ENCODING)))
                        .append("/");
                sb.append(region).append("/");
                sb.append(size).append("/");
                sb.append(rotation).append("/");
                sb.append("default.").append(format);
                //                thumbCompression.ifPresent(compr -> sb.append("?compression=").append(thumbCompression));
                return sb.toString();
            }
        } catch (URISyntaxException e) {
            logger.error("Not a valid URL: {} ({})", fileUrl, e.getMessage());
            return "";
        } catch (UnsupportedEncodingException e) {
            logger.error(e.getMessage());
            return "";
        }
    }

    /**
     * Tests whether the given url would be delivered by the external images endpoint, so no urls are generated which are rejected there.
     *
     * @param url the image url to deliver
     * @return true if {@link MediaDeliveryHandlers#parseAllowedExternalImageUrl(String, String, Configuration)} allows the url in the form in which
     *         the endpoint receives it
     */
    private static boolean isDeliverableExternalImageUrl(String url) {
        Configuration config = DataManager.getInstance().getConfiguration();
        try {
            if (MediaDeliveryHandlers.parseAllowedExternalImageUrl(MediaFileName.canonicalizeUrl(url), config.getViewerBaseUrl(), config)
                    .isPresent()) {
                return true;
            }
        } catch (InvalidMediaFileNameException e) {
            logger.debug("Not creating IIIF url for malformed image url {}", url);
            return false;
        }
        logger.debug("Not creating IIIF url for image url {} which may not be delivered as external image", url);
        return false;
    }

    /**
     * Tests whether pi and filename identify a record file the records files endpoint can deliver.
     *
     * @param pi record identifier
     * @param filename name of the image file within the record media folder
     * @return true if the pi is valid and the filename contains no path separators or dot segments
     */
    private static boolean isValidRecordFile(String pi, String filename) {
        if (!PIValidator.validatePi(pi)) {
            logger.debug("Not creating IIIF url for file {} of invalid record identifier {}", filename, pi);
            return false;
        }
        if (!isValidRecordFileName(filename)) {
            logger.debug("Not creating IIIF url for invalid file name {} of record {}", filename, pi);
            return false;
        }
        return true;
    }

    /**
     * Checks whether a file name can name a file inside the record's media folder. The escape sequences {@code U002F}, {@code U005C},
     * {@code U003F} and {@code U0025} count as the characters they stand for.
     *
     * @param filename name of the image file
     * @return false if the filename is blank, contains path separators or percent signs (also escaped) or is a dot segment
     * @should reject path separators and dot segments
     * @should accept regular filenames
     */
    static boolean isValidRecordFileName(String filename) {
        if (StringUtils.isBlank(filename)) {
            return false;
        }
        String unescaped = filename.replace("U002F", "/").replace("U005C", "\\").replace("U003F", "?").replace("U0025", "%");
        String trimmed = unescaped.trim();
        return !(unescaped.contains("/") || unescaped.contains("\\") || unescaped.contains("%") || unescaped.indexOf('\0') >= 0
                || ".".equals(trimmed) || "..".equals(trimmed));
    }

    /**
     * Appends image request parameter paths to the given baseUrl.
     *
     * @param baseUrl base IIIF image identifier URL
     * @param region image region to extract
     * @param size scaling specification for the image
     * @param rotation rotation angle for the image
     * @param quality color type/quality for the image
     * @param format output image file format
     * @return the complete IIIF image request URL
     */
    public String getIIIFImageUrl(final String baseUrl, RegionRequest region, Scale size, Rotation rotation, Colortype quality,
            ImageFileFormat format) {
        StringBuilder url = new StringBuilder(StringTools.appendTrailingSlash(baseUrl));
        url.append(region).append("/");
        url.append(size).append("/");
        url.append(Math.round(rotation.getRotation())).append("/");
        url.append(quality.getLabel()).append(".");
        url.append(format.getFileExtension());

        return url.toString();
    }

    /**
     * Replaces the image request parameters in an IIIF URL with the given ones.
     *
     * @param url existing IIIF image URL to modify
     * @should replace dimensions correctly
     * @should do nothing if not iiif url
     * @param region replacement image region parameter
     * @param size replacement scaling parameter
     * @param rotation replacement rotation parameter
     * @param quality replacement color type/quality parameter
     * @param format replacement output image file format
     * @return the IIIF image URL with the specified parameters replaced
     */
    public String getModifiedIIIFFUrl(String url, RegionRequest region, Scale size, Rotation rotation, Colortype quality, ImageFileFormat format) {
        return IIIFUrlResolver.getModifiedIIIFFUrl(url, region == null ? null : region.toString(), size == null ? null : size.toString(),
                rotation == null ? null : rotation.toString(), quality == null ? null : quality.toString(),
                format == null ? null : format.getFileExtension());
    }

    public AbstractApiUrlManager getUrlManager() {
        return urls;
    }

    public boolean isIIIFUrl(String url) {
        try {
            URI uri = PathConverter.toURI(url);
            return uri.getScheme() != null && uri.getScheme().matches("https?") && uri.getPath() != null && uri.getPath().endsWith("/info.json");
        } catch (URISyntaxException e) {
            logger.error("No valid url: " + url);
            return false;
        }
    }

}
