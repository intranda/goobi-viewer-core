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

import java.awt.Dimension;
import java.io.FileNotFoundException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.IIIFUrlResolver;
import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.image.ImageTile;
import de.intranda.api.iiif.image.v3.ImageInformation3;
import de.intranda.api.services.Service;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageManager;
import de.unigoettingen.sub.commons.util.PathConverter;
import de.unigoettingen.sub.commons.util.PublicHostPolicy;
import de.unigoettingen.sub.commons.util.datasource.media.PageSource;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.ApiPath;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.media.InvalidMediaFileNameException;
import io.goobi.viewer.api.rest.media.MediaFileName;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.api.rest.v2.auth.AuthorizationFlowTools;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.RestApiManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers.ExternalImageSource;
import io.goobi.viewer.controller.model.ViewAttributes;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StructElement;

/**
 * Provides urls to download pdfs, images and image footer.
 *
 * @author Florian Alpers
 */
public class ImageHandler {

    private static final Logger logger = LogManager.getLogger(ImageHandler.class);

    private static final Pattern HTTP_URL = Pattern.compile("(?is)https?:.*");

    private final AbstractApiUrlManager urls;

    public ImageHandler() {
        this.urls = null;
    }

    /**
     * @param contentUrlManager API URL manager for building content and image resource URLs
     */
    public ImageHandler(AbstractApiUrlManager contentUrlManager) {
        this.urls = contentUrlManager;
    }

    /**
     * Returns the image link for the given page and pageType. For external images, this links to the IIIF image information json+ls For external
     * images, this may either also be a IIIF image information or the image itself
     *
     * @param page physical page providing the image filename and PI
     * @param pageType viewer page type used to select the appropriate URL pattern
     * @return the IIIF image info URL for the given page and page type
     * @should return expected value for given input
     * @should encode special characters in pi and filename
     * @should return external url unmodified when filepath is absolute url with info json
     * @should proxy external url through internal api when filepath lacks info json
     */
    public String getImageUrl(PhysicalElement page, PageType pageType) {
        if (page == null) {
            throw new IllegalArgumentException("Cannot get image url: PhysicalElement is null");
        }
        if (pageType == null) {
            throw new IllegalArgumentException("Cannot get image url: PageType is null");
        }

        String pi = page.getPi();
        String filepath = page.getFilepath();
        String filename = page.getFileName();

        return getImageUrl(pageType, pi, filepath, filename);

    }

    public String getImageUrl(PageType pageType, String pi, String filepath) {
        Path path = Paths.get(filepath);
        return getImageUrl(pageType, pi, filepath, path.getFileName().toString());
    }

    /**
     * @param pageType viewer page type used to select the appropriate URL pattern
     * @param pi persistent identifier of the record
     * @param filepath relative or full path to the image file
     * @param filename image filename used for URL construction
     * @return Generated URL
     */
    public String getImageUrl(PageType pageType, String pi, String filepath, String filename) {
        String escPi = StringTools.encodeUrl(pi);
        String escFilename = StringTools.encodeUrl(filename);
        if (isRestrictedUrl(filepath)) {
            String escFilepath = StringTools.escapeCriticalUrlChracters(filepath, true);
            if (this.urls != null) {
                ApiPath path = this.urls.path(ApiUrls.EXTERNAL_IMAGES, "/info.json").params(escFilepath);
                if (pageType != null) {
                    path = path.query("pageType", pageType.name());
                }
                return path.build();
            }
            StringBuilder sb = new StringBuilder(DataManager.getInstance().getConfiguration().getIIIFApiUrl());
            sb.append("image/-/").append(escFilepath).append("/info.json");
            return sb.toString();
        } else if (isExternalUrl(filepath)) {
            return filepath;
        } else if (urls != null) {
            ApiPath path = this.urls.path(ApiUrls.RECORDS_FILES_IMAGE, ApiUrls.RECORDS_FILES_IMAGE_INFO).paramsEncoded(escPi, escFilename);
            if (pageType != null) {
                path = path.query("pageType", pageType.name());
            }
            return path.build();
        } else {
            StringBuilder sb = new StringBuilder(DataManager.getInstance().getConfiguration().getIIIFApiUrl());
            sb.append("image").append("/").append(escPi).append("/").append(escFilename).append("/info.json");
            return sb.toString();
        }
    }

    /**
     * Returns the image link for the given page. For external images, this links to the IIIF image information json+ls For external images, this may
     * either also be a IIIF image information or the image itself
     *
     * @param page physical page providing the image filename and PI
     * @return the IIIF image info URL for the given page using the default viewImage page type
     */
    public String getImageUrl(PhysicalElement page) {
        return getImageUrl(page, PageType.viewImage);
    }

    /**
     * getImageInformation.
     *
     * @param page physical page providing image dimensions and access permissions
     * @param pageType page type determining tile and zoom configuration
     * @return The image information for the image file of the given page
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws DAOException if a database error occurs
     * @should return expected value for given input
     * @should encode plus sign in filename
     */
    public ImageInformation getImageInformation(PhysicalElement page, PageType pageType)
            throws ContentLibException, ViewerConfigurationException, URISyntaxException, IndexUnreachableException, DAOException {
        return getImageInformation(page, null, pageType);
    }

    /**
     * getImageInformation.
     *
     * @param page physical page providing image dimensions and access permissions
     * @param docStruct top struct element of the record the page belongs to
     * @param pageType page type determining tile and zoom configuration
     * @return The image information for the image file of the given page
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws DAOException if a database error occurs
     * @should return expected value for given input
     */
    public ImageInformation getImageInformation(PhysicalElement page, StructElement docStruct, PageType pageType)
            throws ContentLibException, ViewerConfigurationException, URISyntaxException, IndexUnreachableException, DAOException {
        URI fileUri = PathConverter.toURI(getIIIFBaseUrl(page.getFilepath()));
        int width = page.getImageWidth(); //0 if width is not known
        int height = page.getImageHeight(); //0 if height is not known

        URI apiUri;
        if (StringUtils.isNotBlank(fileUri.getScheme()) && !"file".equals(fileUri.getScheme())) {
            if (width * height == 0) {
                //no internal size information. return external url
                return new ImageInformation(fileUri);
            }
            //use external url as if for internal imageInformation
            apiUri = fileUri;
        } else {
            //create internal imageInformation uri
            // URLEncoder writes a space as '+'; %20 keeps the identifier readable, and a literal '+' is already %2B
            String fileName = Paths.get(page.getFilepath()).getFileName().toString();
            String encodedName = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
            apiUri = urls.path(ApiUrls.RECORDS_FILES_IMAGE).paramsEncoded(StringTools.encodeUrl(page.getPi()), encodedName).buildURI();
        }

        ViewAttributes viewAttributes = new ViewAttributes(page, docStruct, pageType);
        boolean useTiles = DataManager.getInstance().getConfiguration().useTiles(viewAttributes);
        Map<Integer, List<Integer>> tileSizes = DataManager.getInstance().getConfiguration().getTileSizes(viewAttributes);
        List<Integer> sizes = DataManager.getInstance()
                .getConfiguration()
                .getImageViewZoomScales(viewAttributes)
                .stream()
                .map(s -> {
                    if ("max".equalsIgnoreCase(s)) {
                        return Integer.valueOf(width).toString();
                    } else {
                        return s;
                    }
                })
                .filter(s -> s.matches("\\d{1,9}"))
                .map(Integer::parseInt)
                .toList();

        boolean access = page.isAccessPermissionImage();
        ImageInformation info =
                (Version.v2 == RestApiManager.getVersionToUseForIIIF()) ? new ImageInformation3(apiUri) : new ImageInformation(apiUri);
        info.setWidth(width);
        info.setHeight(height);

        //when using tiles, include tileSizes with scaleFactors and matching image sizes 
        //so OSD doesn't stumble over a bug resulting in illegal tile sizes for some combinations of sizes and scaleFactors
        if (useTiles) {
            info.setTiles(tileSizes.entrySet()
                    .stream()
                    .sorted((e1, e2) -> Integer.compare(e1.getKey(), e2.getKey()))
                    .map(entry -> new ImageTile(entry.getKey(), entry.getKey(), entry.getValue()))
                    .collect(Collectors.toList()));
            info.setSizesFromDimensions(tileSizes.values()
                    .stream()
                    .flatMap(List::stream)
                    .map(tileSize -> new Dimension((int) Math.ceil((double) width / (double) tileSize),
                            (int) Math.ceil((double) height / (double) tileSize)))
                    .collect(Collectors.toList()));

        } else {
            //otherwise, only pass the configured image sizes and no tile information
            info.setSizesFromDimensions(
                    sizes.stream()
                            .sorted()
                            .map(scale -> new Dimension(scale, (int) (scale * height / (double) width)))
                            .collect(Collectors.toList()));
        }

        if (!access) {
            for (Service service : AuthorizationFlowTools.getAuthServices(page.getPi(), page.getFileName())) {
                info.addService(service);
            }
        }

        return info;
    }

    /**
     * Get the IIIF base url (resource id) from an iiif info.json url or a iiif image url. If the given url does not match a iiif image resource
     * pattern, return the unchanged url
     * 
     * @param url IIIF image info.json or image URL to extract the base URL from
     * @return the base url/id of the given iiif image resource.
     */
    public static String getIIIFBaseUrl(String url) {
        return IIIFUrlResolver.getIIIFImageBaseUrl(url).replaceAll("\\/info\\.json\\/?", "");
    }

    /**
     * getImageInformation.
     *
     * @param page physical page whose image file is read
     * @return The image information for the image file of the given page
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public ImageInformation getImageInformation(PhysicalElement page)
            throws ContentLibException, URISyntaxException, PresentationException, IndexUnreachableException {
        String path = page.getFilepath();
        String url = null;
        if (isExternalUrl(path)) {
            url = path;
            // An external url may carry credentials or point at an internal host, so only the page is named
            logger.warn("Image dimensions not found in Solr index for PI='{}', page {} — reading the external image", page.getPi(),
                    page.getOrder());
        } else {
            url = DataFileTools.getDataFilePath(page.getPi(), DataManager.getInstance().getConfiguration().getMediaFolder(), null, page.getFilepath())
                    .toUri()
                    .toString();
            logger.warn("Image dimensions not found in Solr index for PI='{}', file='{}' — falling back to disk read", page.getPi(),
                    page.getFilepath());
        }
        logger.trace(url);
        return getImageInformation(url);
    }

    /**
     * Reads the image information of an image file or url.
     *
     * <p>An http(s) url is only fetched if {@link MediaDeliveryHandlers#checkExternalImageUrl(String, String, Configuration)} allows it
     * (configured restricted urls, static theme images of this instance, hosts with public addresses only); the uri that check returns is
     * fetched, for hosts with public addresses within a {@link PublicHostPolicy#publicOnly()} scope, so that neither the connection nor a
     * redirect reaches an internal address. Index or cms values could otherwise make the server request internal addresses.
     *
     * @param url IIIF image or info.json URL to retrieve image information from
     * @return the IIIF ImageInformation for the resolved image URL
     * @throws java.net.URISyntaxException if any.
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException if the image cannot be read or the url may not be fetched
     * @should not fetch url of internal host
     * @should fetch configured external url
     * @should keep redirects of public host off internal addresses
     */
    public ImageInformation getImageInformation(final String url) throws URISyntaxException, ContentLibException {
        String imageUrl = url.replace("info.json", "full/max/0/default.jpg");
        // Scheme compared ignoring case, as the content server does when it opens the uri
        if (!HTTP_URL.matcher(imageUrl).matches()) {
            return readImageInformation(new PageSource(0, imageUrl, Collections.emptyMap()).getImageUri(), imageUrl);
        }
        ExternalImageSource source = getFetchableExternalSource(imageUrl);
        if (!source.publicOnly()) {
            return readImageInformation(source.uri(), imageUrl);
        }
        try (PublicHostPolicy.Scope scope = PublicHostPolicy.publicOnly()) {
            return readImageInformation(source.uri(), imageUrl);
        }
    }

    private static ImageInformation readImageInformation(URI imageUri, String imageUrl) throws URISyntaxException, ContentLibException {
        try (ImageManager manager = new ImageManager(imageUri)) {
            return manager.getImageInformation(new URI(""));
        } catch (FileNotFoundException e) {
            throw new ContentLibException("Cannot resolve url " + imageUrl + " to existing resource");
        }
    }

    /**
     * Returns the source under which the server may fetch an external image url.
     *
     * @param url http(s) url as stored in the index or configuration
     * @return the checked source
     * @throws ContentLibException if the url may not be fetched by the server
     */
    private static ExternalImageSource getFetchableExternalSource(String url) throws ContentLibException {
        Configuration config = DataManager.getInstance().getConfiguration();
        try {
            Optional<ExternalImageSource> source =
                    MediaDeliveryHandlers.checkExternalImageUrl(MediaFileName.canonicalizeUrl(url), config.getViewerBaseUrl(), config);
            if (source.isPresent()) {
                return source.get();
            }
        } catch (InvalidMediaFileNameException e) {
            logger.debug("Malformed external image url: {}", e.getMessage());
        }
        // The url itself is not logged, since it may carry credentials or tokens
        logger.warn("Image information of an external image is not read: its url may not be fetched by the server");
        throw new ContentLibException("External image url may not be fetched");
    }

    /**
     * isExternalUrl.
     *
     * @param path file path or URL to test
     * @return true exactly if the given path starts with {@code http://} or {@code https://}
     */
    public static boolean isExternalUrl(String path) {
        return path != null && (path.startsWith("http://") || path.startsWith("https://"));
    }

    /**
     * isImageUrl.
     *
     * @param displayableTypesOnly if true, the method only returns true for images that can be directly displayed in a browser (jpg and png)
     * @param url a {@link java.lang.String} object.
     * @return true if the url ends with an image file suffix
     */
    public static boolean isImageUrl(String url, boolean displayableTypesOnly) {
        String extension = FilenameUtils.getExtension(StringTools.removeTrailingSlashes(url).toLowerCase());
        switch (extension) {
            case "jpg":
            case "jpeg":
            case "png":
                return true;
            case "tif":
            case "tiff":
            case "jp2":
                return !displayableTypesOnly;
            default:
                return false;
        }
    }

    /**
     * isRestrictedUrl.
     *
     * @param path file path or URL to test against configured restricted patterns
     * @return true if the path is an external url which has restricted access and must therefore be delivered via the contenetServer
     */
    public static boolean isRestrictedUrl(String path) {
        return DataManager.getInstance()
                .getConfiguration()
                .getRestrictedImageUrls()
                .stream()
                .anyMatch(regex -> Pattern.compile(regex).matcher(path).matches());
    }

}
