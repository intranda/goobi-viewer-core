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

import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import de.intranda.api.iiif.IIIFUrlResolver;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotImplementedException;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageType.Colortype;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Region;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.RegionRequest;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Rotation;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.RestApiManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.cms.media.CMSMediaItem;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.cms.pages.content.PersistentCMSComponent;
import io.goobi.viewer.model.cms.pages.content.types.CMSMediaContent;
import io.goobi.viewer.model.viewer.MimeType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.pageloader.AbstractPageLoader;
import io.goobi.viewer.model.viewer.pageloader.IPageLoader;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrConstants.MetadataGroupType;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Delivers Thumbnail urls for pages and StructElements.
 *
 * @author Florian Alpers
 */
public class ThumbnailHandler {

    private static final String ANCHOR_THUMB = "multivolume_thumbnail.jpg";
    private static final String PDF_THUMB = "thumbnail_epub.jpg";
    private static final String EPUB_THUMB = "thumbnail_epub.jpg";
    private static final String PERSON_THUMB = "thumbnail_person.jpg";
    private static final String EVENT_THUMB = "thumbnail_event.jpg";
    private static final String VIDEO_THUMB = "thumbnail_video.jpg";
    private static final String AUDIO_THUMB = "thumbnail_audio.jpg";
    private static final String OBJECT_3D_THUMB = "thumbnail_3d.png";
    private static final String GROUP_THUMB = "thumbnail_group.jpg";
    private static final String MEI_THUMB = "thumbnail_mei.png";
    private static final String PODCAST_THUMB = "thumbnail_podcast.png";
    /** DOCSTRCT value of podcast group documents (lower-case GROUPID_PODCAST suffix). */
    private static final String DOCSTRCT_PODCAST = "podcast";

    /** Constant <code>REQUIRED_SOLR_FIELDS</code>. */
    public static final Set<String> REQUIRED_SOLR_FIELDS =
            Collections.unmodifiableSet(Set.of(SolrConstants.IDDOC, SolrConstants.PI, SolrConstants.PI_TOPSTRUCT, SolrConstants.MIMETYPE,
                    SolrConstants.THUMBNAIL, SolrConstants.THUMBPAGENO, SolrConstants.DOCTYPE, SolrConstants.METADATATYPE, SolrConstants.FILENAME,
                    SolrConstants.FILENAME_HTML_SANDBOXED));

    private final String staticImagesPath;

    private static final Logger logger = LogManager.getLogger(ThumbnailHandler.class);

    private final IIIFUrlHandler iiifUrlHandler;

    /**
     * Creates a new ThumbnailHandler instance.
     *
     * @param iiifUrlHandler handler used to build IIIF image URLs
     * @param staticImagesPath base path to the viewer's static image resources
     */
    public ThumbnailHandler(IIIFUrlHandler iiifUrlHandler, String staticImagesPath) {
        this.iiifUrlHandler = iiifUrlHandler;
        this.staticImagesPath = staticImagesPath;
    }

    public ThumbnailHandler(URI apiUrl, String staticImagesPath) {
        this(new IIIFUrlHandler(apiUrl), staticImagesPath);
    }

    /**
     * getThumbnailPath.
     *
     * @param filename file name to resolve against the static images path
     * @throws IllegalArgumentException if the given filename is empty or not a valid url string
     * @return the URI of the resolved static image path
     */
    public URI getThumbnailPath(String filename) throws IllegalArgumentException {
        if (StringUtils.isBlank(filename)) {
            throw new IllegalArgumentException("Cannot create URI from empty or null string");
        }
        URI uri;
        try {
            uri = new URI(staticImagesPath);
            uri = uri.resolve(filename);
            return uri;
        } catch (URISyntaxException e) {
            logger.error(e.toString(), e);
            throw new IllegalArgumentException("Cannot create URI: " + e.toString());
        }
    }

    /**
     * Returns a link to a small image representing the given page. The size depends on viewer configuration.
     *
     * @param page physical page element to render as thumbnail
     * @return the thumbnail image URL for the given page at the configured default size
     * @should return empty string
     * @should page
     * @should external iiif image url
     * @should external iiif image info url
     * @should thumbnail url
     * @should c ms media thumbnail url
     */
    public String getThumbnailUrl(PhysicalElement page) {
        return getThumbnailUrl(page, DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight());
    }

    /**
     * Returns a link to the representative image for the given pi. If the pi doesn't match an indexed item, null is returned.
     *
     * @param pi the persistent identifier of the work which representative we want
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getThumbnailUrl(String pi) throws IndexUnreachableException, PresentationException, ViewerConfigurationException {
        return getThumbnailUrl(pi, DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight());
    }

    /**
     * Returns a link to the representative image for the given pi with the given width and height. If the pi doesn't match an indexed item, null is
     * returned
     *
     * @param pi the persistent identifier of the work which representative we want
     * @param width the width of the image
     * @param height the height of the image
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getThumbnailUrl(String pi, int width, int height)
            throws IndexUnreachableException, PresentationException, ViewerConfigurationException {
        return getImageUrl(pi, width, height, "jpg");
    }

    /**
     * Returns a link to the representative image for the given pi with the given width and height. If the pi doesn't match an indexed item, null is
     * returned
     *
     * @param pi the persistent identifier of the work which representative we want
     * @param width the width of the image
     * @param height the height of the image
     * @param format the file extension of the desired format. Possible values are 'jpg', 'tif' and 'png'
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getImageUrl(String pi, int width, int height, String format)
            throws IndexUnreachableException, PresentationException, ViewerConfigurationException {

        if (iiifUrlHandler.getUrlManager() != null) {
            String size = "!" + width + "," + height;
            return iiifUrlHandler.getUrlManager()
                    .path(ApiUrls.RECORDS_RECORD, ApiUrls.RECORDS_IMAGE_IIIF)
                    .params(pi, "full", size, "0", StringConstants.DEFAULT, format)
                    .build();
        }

        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getDocumentByPI(pi);
        if (doc != null) {
            return getThumbnailUrl(doc, width, height);
        }
        return null;
    }

    /**
     * Returns a link to a square representative image for the given pi. If the pi doesn't match an indexed item, null is returned.
     *
     * @param pi the persistent identifier of the work which representative we want
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getSquareThumbnailUrl(String pi) throws IndexUnreachableException, PresentationException, ViewerConfigurationException {
        return getSquareThumbnailUrl(pi, DataManager.getInstance().getConfiguration().getThumbnailsWidth());
    }

    /**
     * Returns a link to a square representative image for the given pi. If the pi doesn't match an indexed item, null is returned.
     *
     * @param pi the persistent identifier of the work which representative we want
     * @param size the size (width and heigt) of the image
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getSquareThumbnailUrl(String pi, int size) throws IndexUnreachableException, PresentationException, ViewerConfigurationException {
        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getDocumentByPI(pi);
        if (doc != null) {
            return getSquareThumbnailUrl(doc, size);
        }
        return null;
    }

    /**
     * Returns a link to the image of the page of the given order (=page number) within the work with the given pi . If the pi doesn't match an
     * indexed work or the work desn't contain a page of the given order, null is returned.
     *
     * @param order the page number
     * @param pi the persistent identifier of the work which representative we want
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getThumbnailUrl(int order, String pi)
            throws IndexUnreachableException, PresentationException, DAOException, ViewerConfigurationException {
        return getThumbnailUrl(order, pi, DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight());
    }

    /**
     * Returns a link to the image of the page of the given order (=page number) within the work with the given pi of the given width and height. If
     * the pi doesn't match an indexed work or the work desn't contain a page of the given order, null is returned.
     *
     * @param order the page number
     * @param pi the persistent identifier of the work which representative we want
     * @param width the width of the image
     * @param height the height of the image
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getThumbnailUrl(int order, String pi, int width, int height)
            throws ViewerConfigurationException {
        try {
            PhysicalElement page = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getPage(pi, order);
            if (page != null) {
                return getThumbnailUrl(page, width, height);
            }
        } catch (IndexUnreachableException | PresentationException | DAOException e) {
            logger.error("Unable to load thumbnail for PI {} and page {}. Reason: {}", pi, order, e.toString());
        }
        return null;
    }

    /**
     * Returns a link to a square image of the page of the given order (=page number) within the work with the given pi. If the pi doesn't match an
     * indexed work or the work desn't contain a page of the given order, null is returned.
     *
     * @param order the page number
     * @param pi the persistent identifier of the work which representative we want
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getSquareThumbnailUrl(int order, String pi)
            throws IndexUnreachableException, PresentationException, DAOException, ViewerConfigurationException {
        return getSquareThumbnailUrl(order, pi, DataManager.getInstance().getConfiguration().getThumbnailsWidth());
    }

    /**
     * Returns a link to a square image of the page of the given order (=page number) within the work with the given pi of the given size. If the pi
     * doesn't match an indexed work or the work desn't contain a page of the given order, null is returned.
     *
     * @param order the page number
     * @param pi the persistent identifier of the work which representative we want
     * @param size the width and height of the image
     * @return The url string or null of no work is found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getSquareThumbnailUrl(int order, String pi, int size)
            throws IndexUnreachableException, PresentationException, DAOException, ViewerConfigurationException {
        PhysicalElement page = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getPage(pi, order);
        if (page != null) {
            return getSquareThumbnailUrl(page, size);
        }
        return null;
    }

    /**
     * getPage.
     *
     * @param pi persistent identifier of the parent work
     * @param order physical page order number within the work
     * @return the PhysicalElement at the given order position within the record, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static PhysicalElement getPage(String pi, int order) throws IndexUnreachableException, PresentationException, DAOException {
        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getDocumentByPI(pi);
        return getPage(doc, order);
    }

    /**
     * getPage.
     *
     * <p>
     * Variant that reuses an already-fetched record document instead of querying Solr for it again. Callers that have loaded the top-level record
     * document (e.g. when associating many collections with their representative works) should use this overload to avoid a redundant per-record
     * round-trip.
     *
     * @param recordDoc top-level Solr document of the record whose page to load; if null, null is returned
     * @param order physical page order number within the work
     * @return the PhysicalElement at the given order position within the record, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static PhysicalElement getPage(SolrDocument recordDoc, int order)
            throws IndexUnreachableException, PresentationException, DAOException {
        if (recordDoc != null) {
            // Only the pages of the record are needed here, so its SHAPE metadata is not loaded
            StructElement struct =
                    new StructElement((String) recordDoc.getFirstValue(SolrConstants.IDDOC), recordDoc, Collections.emptyList());
            // Pass List.of(order) so AbstractPageLoader.create() picks the LeanPageLoader and only
            // loads the single requested page. The previous create(struct) call passed an empty
            // pageNosToLoad list, which fell through to EagerPageLoader for any record below the
            // pageLoaderThreshold (default 1000) and loaded ALL pages of the work just to return
            // one. On a search results page this multiplied to ~6000 PhysicalElement constructions
            // and ~50 Solr round-trips per request, blowing up search latency from ~150 ms to 15 s.
            IPageLoader pageLoader = AbstractPageLoader.create(struct, List.of(order));
            return pageLoader.getPage(order);
        }

        return null;
    }

    /**
     * Returns a link to an image representing the given page of the given size (to be exact: the largest image size which fits within the given
     * bounds and keeps the image proportions.
     *
     * @param page physical page element to render as thumbnail
     * @param width maximum thumbnail width in pixels
     * @param height maximum thumbnail height in pixels
     * @return the thumbnail image URL for the given page scaled to fit within the given bounds
     */
    public String getThumbnailUrl(PhysicalElement page, int width, int height) {
        return getThumbnailUrl(page, getScale(width, height));
    }

    /**
     * Returns a link to an image representing the given page of the given size (to be exact: the largest image size which fits within the given
     * bounds and keeps the image proportions.
     *
     * @param page physical page element to render
     * @param width maximum image width in pixels
     * @param height maximum image height in pixels
     * @param format the file extension of the desiref format. Possible values are 'jpg', 'tif' and 'png'
     * @return the image URL for the given page scaled to fit within the given bounds in the specified format
     */
    public String getImageUrl(PhysicalElement page, int width, int height, String format) {
        return getImageUrl(page, getScale(width, height), getImageFileFormat(page, format));
    }

    public static ImageFileFormat getImageFileFormat(PhysicalElement page, String format) {
        if ("MASTER".equalsIgnoreCase(format) && page != null) {
            logger.trace("Fetching master image format via mime type: {}", page.getMimeType());
            ImageFileFormat iff = ImageFileFormat.getImageFileFormatFromMimeType(page.getMimeType());
            // Fall back to file extension if the mime type is not recognized (e.g. "image/tif" instead of "image/tiff")
            if (iff == null) {
                logger.trace("Mime type not recognized, falling back to file extension: {}", page.getFileNameExtension());
                iff = ImageFileFormat.getImageFileFormatFromFileExtension(page.getFileNameExtension());
            }
            return iff;
        }
        ImageFileFormat iff = ImageFileFormat.getImageFileFormatFromFileExtension(format);
        if (iff == null && page != null) {
            logger.trace("Fetching image format via file extension: {}", page.getFileNameExtension());
            return ImageFileFormat.getImageFileFormatFromFileExtension(page.getFileNameExtension());
        }

        return iff;
    }

    /**
     * getThumbnailUrl.
     *
     * @param page physical page element to render as thumbnail
     * @param scale scaling parameters defining the output size
     * @return the thumbnail image URL for the given page at the given scale
     */
    public String getThumbnailUrl(PhysicalElement page, Scale scale) {
        // Guard against null page to avoid NPE when no page is loaded
        if (page == null) {
            return "";
        }
        ImageFileFormat format = ImageFileFormat.getImageFileFormatFromMimeType(page.getMimeType());
        if (format == null) {
            format = ImageFileFormat.JPG;
        }
        return getImageUrl(page, scale, ImageFileFormat.getMatchingTargetFormat(format));
    }

    /**
     * getThumbnailUrl.
     *
     * @param page physical page element to render
     * @param scale scaling parameters defining the output size
     * @param format the file extension of the desired format. Possible values are 'jpg', 'tif' and 'png'
     * @return the image URL for the given page at the given scale in the given format
     * @should return url for iiif image info path
     */
    public String getImageUrl(PhysicalElement page, Scale scale, ImageFileFormat format) {

        String path = getImagePath(page);
        if (path == null) {
            return "";
        }
        if (isStaticImageResource(path)) {
            return path;
        } else if (IIIFUrlResolver.isIIIFImageUrl(path)) {
            return iiifUrlHandler.getModifiedIIIFFUrl(path, null, scale, null, null, null);
        } else if (IIIFUrlResolver.isIIIFImageInfoUrl(path)) {
            return iiifUrlHandler.getIIIFImageUrl(IIIFUrlResolver.getIIIFImageBaseUrl(path), RegionRequest.FULL, scale, Rotation.NONE,
                    Colortype.DEFAULT, format);
        } else {
            // Reached only with a non-null page: every caller resolves the page through ImageDeliveryBean.getCurrentPageIfExists()
            return this.iiifUrlHandler.getIIIFImageUrl(path, page.getPi(), Region.FULL_IMAGE, scale.toString(), "0", //NOSONAR
                    StringConstants.DEFAULT, format.getFileExtension());
        }
    }

    /**
     * Returns a link the an image representing the given page. Its size depends on configuration. The image is always square and contains as much of
     * the actual image as is possible to fit into a square - the delivered square is always centered within the full image.
     *
     * @param page physical page element to render as square thumbnail
     * @return the square thumbnail image URL for the given page at the configured default size
     */
    public String getSquareThumbnailUrl(PhysicalElement page) {
        return getSquareThumbnailUrl(page, DataManager.getInstance().getConfiguration().getThumbnailsWidth());
    }

    /**
     * Returns a link the an image representing the given page of the given size. The image is always square and contains as much of the actual image
     * as is possible to fit into a square - the delivered square is always centered within the full image.
     *
     * @param page physical page element to render as square thumbnail
     * @param size width and height of the square image in pixels
     * @return the square thumbnail image URL for the given page at the given size
     */
    public String getSquareThumbnailUrl(PhysicalElement page, int size) {
        String path = getImagePath(page);
        if (path == null) {
            return "";
        }
        if (isStaticImageResource(path)) {
            return path;
        } else if (IIIFUrlResolver.isIIIFImageUrl(path)) {
            return IIIFUrlResolver.getModifiedIIIFFUrl(path, Region.SQUARE_IMAGE, getScale(size, size).toString(), null, null, null);
        } else if (IIIFUrlResolver.isIIIFImageInfoUrl(path)) {
            return IIIFUrlResolver.getIIIFImageUrl(IIIFUrlResolver.getIIIFImageBaseUrl(path), Region.SQUARE_IMAGE, getScale(size, size).toString(),
                    null, null, null);
        } else {
            // Reached only with a non-null page: every caller resolves the page through ImageDeliveryBean.getCurrentPageIfExists()
            return this.iiifUrlHandler.getIIIFImageUrl(path, page.getPi(), Region.SQUARE_IMAGE, size + ",", "0", //NOSONAR
                    StringConstants.DEFAULT, "jpg");
        }
    }

    /**
     * Returns a link to a small image representing the given document. The size depends on viewer configuration.
     *
     * @param doc struct element representing the document to thumbnail
     * @return the thumbnail image URL for the given document at the configured default size
     */
    public String getThumbnailUrl(StructElement doc) {
        return getThumbnailUrl(doc, DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight());

    }

    /**
     * Returns a link to a small image representing the given document with the given pi. The size depends on viewer configuration.
     *
     * @param doc struct element representing the document to thumbnail
     * @param pi persistent identifier used in the generated URL
     * @return the thumbnail image URL for the given document at the configured default size
     */
    public String getThumbnailUrl(StructElement doc, String pi) {
        return getThumbnailUrl(doc, pi, DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight());

    }

    /**
     * Returns a link to a small image representing the given document. The size depends on viewer configuration.
     *
     * @param doc Solr document representing the record to thumbnail
     * @return the thumbnail image URL for the given Solr document at the configured default size
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getThumbnailUrl(SolrDocument doc) throws ViewerConfigurationException {
        return getThumbnailUrl(getStructElement(doc), DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight());
    }

    /**
     * Returns a link to a small image representing the given document. The size depends on viewer configuration. The image may be cut at the longer
     * side to provide a square image.
     *
     * @param doc Solr document representing the record to thumbnail
     * @return the square thumbnail image URL for the given Solr document at the configured default size
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getSquareThumbnailUrl(SolrDocument doc) throws ViewerConfigurationException {
        return getSquareThumbnailUrl(getStructElement(doc), DataManager.getInstance().getConfiguration().getThumbnailsWidth());
    }

    /**
     * @param doc Solr document from which to construct a StructElement
     * @return {@link StructElement} constructed out of given doc
     */
    private static StructElement getStructElement(SolrDocument doc) {
        String value = (String) doc.getFirstValue(SolrConstants.IDDOC);
        String iddoc = value;
        try {
            return new StructElement(iddoc, doc);
        } catch (IndexUnreachableException e) {
            logger.error("Unable to create StructElement", e);
            return new StructElement();
        }
    }

    /**
     * Returns a link to an image representing the given page of the given size (to be exact: the largest image size which fits within the given
     * bounds and keeps the image proportions.
     *
     * @param doc Solr document representing the record to thumbnail
     * @param width maximum thumbnail width in pixels
     * @param height maximum thumbnail height in pixels
     * @return the thumbnail image URL for the given Solr document scaled to fit within the given bounds
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getThumbnailUrl(SolrDocument doc, int width, int height) throws ViewerConfigurationException {
        return getThumbnailUrl(getStructElement(doc), width, height);

    }

    /**
     * Returns a link to an image representing the given page of the given size. The image will be cut at the longer side to create a square image.
     *
     * @param doc Solr document representing the record to thumbnail
     * @param size width and height of the square image in pixels
     * @return the square thumbnail image URL for the given Solr document at the given size
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public String getSquareThumbnailUrl(SolrDocument doc, int size) throws ViewerConfigurationException {
        return getSquareThumbnailUrl(getStructElement(doc), size);

    }

    /**
     * Returns a link to an image representing the given document of the given size (to be exact: the largest image size which fits within the given
     * bounds and keeps the image proportions.
     *
     * @param se Needs to have the fields {@link io.goobi.viewer.solr.SolrConstants#MIMETYPE} and {@link io.goobi.viewer.solr.SolrConstants#THUMBNAIL}
     * @param width maximum thumbnail width in pixels
     * @param height maximum thumbnail height in pixels
     * @return the thumbnail image URL for the given struct element scaled to fit within the given bounds
     * @should return external url for group thumbnail containing nested url
     */
    public String getThumbnailUrl(StructElement se, int width, int height) {
        return getThumbnailUrl(se, se.getPi(), width, height);
    }

    /**
     * getThumbnailUrl.
     *
     * @param doc struct element representing the document to thumbnail
     * @param pi persistent identifier used in the generated URL
     * @param width maximum thumbnail width in pixels
     * @param height maximum thumbnail height in pixels
     * @return the thumbnail image URL for the given struct element at the given PI and scaled to fit within the given bounds
     */
    public String getThumbnailUrl(StructElement doc, String pi, int width, int height) {
        if (doc == null) {
            return null;
        }

        ImageFileFormat format = ImageFileFormat.JPG;
        String mimetype = doc.getMetadataValue(SolrConstants.MIMETYPE);
        if (StringUtils.isNotBlank(mimetype)) {
            format = ImageFileFormat.getImageFileFormatFromMimeType(mimetype);
            if (format == null) {
                format = ImageFileFormat.JPG;
            }
        }

        String thumbnailUrl = getImagePath(doc);
        if (thumbnailUrl != null && isStaticImageResource(thumbnailUrl)) {
            return thumbnailUrl;
        } else if (IIIFUrlResolver.isIIIFImageUrl(thumbnailUrl)) {
            return IIIFUrlResolver.getModifiedIIIFFUrl(thumbnailUrl, null, getScale(width, height).toString(), null, null, null);

        } else if (thumbnailUrl != null) {
            String region = Region.FULL_IMAGE;

            if (!doc.isWork() && !doc.isAnchor() && !doc.isGroup() && doc.getShapeMetadata() != null && !doc.getShapeMetadata().isEmpty()) {
                region = doc.getShapeMetadata()
                        .stream()
                        .filter(shape -> shape.getPageNo() == doc.getImageNumber())
                        .map(shape -> shape.getCoords())
                        .findFirst()
                        .orElse(Region.FULL_IMAGE);
            }
            return this.iiifUrlHandler.getIIIFImageUrl(thumbnailUrl, pi, region, "!" + width + "," + height, "0", StringConstants.DEFAULT,
                    ImageFileFormat.getMatchingTargetFormat(format).getFileExtension());
        } else {
            return null;
        }
    }

    /**
     * getFullImageUrl.
     *
     * @param page a {)@link io.goobi.viewer.model.viewer.PhysicalElement} object.
     * @return the url of the entire, max-size image in the original format. If no Watermark needs to be included and forwarding images is allowed in
     *         contentServer, then this streams the original image file to the client
     * @should return expected value for given input
     * @should fall back to file extension
     */
    public String getFullImageUrl(PhysicalElement page) {
        return getFullImageUrl(page, Scale.MAX, "MASTER");
    }

    /**
     * getFullImageUrl.
     *
     * @param page physical page element to render at full size
     * @param scale scaling parameters applied to the full image
     * @param formatString file extension for the desired format. May also be 'master' to indicate that the format of the original file should be used
     * @return the full image URL for the given page at the given scale and format
     */
    public String getFullImageUrl(PhysicalElement page, Scale scale, String formatString) {

        String path = getImagePath(page);
        if (path == null) {
            return "";
        }
        ImageFileFormat format = getImageFileFormat(page, formatString);
        if (format == null) {
            logger.warn("Format not recognized for: {} (mime type: {}", path, page != null ? page.getMimeType() : "null");
            return "";

        }
        if (isStaticImageResource(path)) {
            return path;
        } else if (IIIFUrlResolver.isIIIFImageUrl(path)) {
            return iiifUrlHandler.getModifiedIIIFFUrl(path, RegionRequest.FULL, Scale.MAX, Rotation.NONE, Colortype.DEFAULT, format);
        } else if (IIIFUrlResolver.isIIIFImageInfoUrl(path)) {
            return iiifUrlHandler.getIIIFImageUrl(IIIFUrlResolver.getIIIFImageBaseUrl(path), RegionRequest.FULL, Scale.MAX, Rotation.NONE,
                    Colortype.DEFAULT, format);
        } else {
            return this.iiifUrlHandler.getIIIFImageUrl(path, page.getPi(), Region.FULL_IMAGE, scale.toString(), "0", StringConstants.DEFAULT,
                    format.getFileExtension());
        }
    }

    /**
     * Returns a link the an image representing the given document. Its size depends on configuration. The image is always square and contains as much
     * of the actual image as is possible to fit into a square - the delivered square is always centered within the full image.
     *
     * @param se struct element representing the document to thumbnail
     * @return the square thumbnail image URL for the given struct element at the configured default size
     */
    public String getSquareThumbnailUrl(StructElement se) {
        return getSquareThumbnailUrl(se, DataManager.getInstance().getConfiguration().getThumbnailsWidth());
    }

    /**
     * Returns a link the an image representing the given document of the given size. The image is always square and contains as much of the actual
     * image as is possible to fit into a square - the delivered square is always centered within the full image.
     *
     * @param se Needs to have the fields {@link io.goobi.viewer.solr.SolrConstants#MIMETYPE} and {@link io.goobi.viewer.solr.SolrConstants#THUMBNAIL}
     * @param size width and height of the square image in pixels
     * @return the square thumbnail image URL for the given struct element at the given size
     */
    public String getSquareThumbnailUrl(StructElement se, int size) {
        String thumbnailUrl = getImagePath(se);
        if (thumbnailUrl != null && StringUtils.isNotBlank(thumbnailUrl) && isStaticImageResource(thumbnailUrl)) {
            return thumbnailUrl;
        } else if (IIIFUrlResolver.isIIIFImageUrl(thumbnailUrl)) {
            return IIIFUrlResolver.getModifiedIIIFFUrl(thumbnailUrl, Region.SQUARE_IMAGE, getScale(size, size).toString(), null, null, null);
        } else if (IIIFUrlResolver.isIIIFImageInfoUrl(thumbnailUrl)) {
            return IIIFUrlResolver.getIIIFImageUrl(IIIFUrlResolver.getIIIFImageBaseUrl(thumbnailUrl), Region.SQUARE_IMAGE,
                    getScale(size, size).toString(), null, null, null);
        } else if (se != null) {
            return this.iiifUrlHandler.getIIIFImageUrl(thumbnailUrl, se.getPi(), Region.SQUARE_IMAGE, size + ",", "0", StringConstants.DEFAULT,
                    "jpg");
        } else {
            return "";
        }
    }

    /**
     * @param se struct element to read the field value from
     * @param field Solr field name whose value to retrieve
     * @return {@link StringIndexOutOfBoundsException} value of field in se, if fond
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private static String getFieldValue(StructElement se, String field) {
        String imagePath = se.getMetadataValue(field);
        try {
            if (StringUtils.isBlank(imagePath) && !se.isWork()) {
                if (se.isAnchor() || se.isGroup()) {
                    imagePath = se.getFirstVolumeFieldValue(field);
                } else if (se.getTopStruct() != null) {
                    imagePath = se.getTopStruct().getMetadataValue(field);
                }
            }
        } catch (IndexUnreachableException | PresentationException e) {
            logger.warn(e.toString());
        }
        return imagePath;
    }

    /**
     * @param page physical page element whose image path to resolve
     * @return Constructed path
     * @should return image thumbnail path correctly
     * @should return audio thumbnail path correctly
     * @should return video thumbnail path correctly
     * @should return pdf thumbnail path correctly
     * @should return 3d object thumbnail path correctly
     */
    String getImagePath(PhysicalElement page) {
        if (page == null) {
            return "";
        }

        String thumbnailUrl = null;

        MimeType mediaType = page.getMediaType();
        if (mediaType.isAllowsImageView()) {
            thumbnailUrl = page.getFilepath();
        } else if (mediaType.isVideo() || mediaType.isSandboxedHtml()) {
            thumbnailUrl = page.getImageFilepath();
            if (StringUtils.isEmpty(thumbnailUrl)) {
                thumbnailUrl = getThumbnailPath(VIDEO_THUMB).toString();
            }
        } else if (mediaType.isAudio()) {
            thumbnailUrl = page.getImageFilepath();
            if (StringUtils.isEmpty(thumbnailUrl)) {
                thumbnailUrl = getThumbnailPath(AUDIO_THUMB).toString();
            }
        } else if (mediaType.is3DModel()) {
            thumbnailUrl = getThumbnailPath(OBJECT_3D_THUMB).toString();
        }

        return thumbnailUrl;
    }

    /**
     * @param doc Needs to have the fields {@link io.goobi.viewer.solr.SolrConstants#MIMETYPE} and
     *            {@link io.goobi.viewer.solr.SolrConstants#THUMBNAIL}
     * @return The representative thumbnail url for the given doc, or a replacement image url if no representative thumbnail url is applicable (born
     *         digital material and - depending on configuration - anchors)
     * @should return own thumbnail url for group
     * @should return first volume thumbnail for group without own thumbnail
     * @should ignore relative own thumbnail for group
     */
    String getImagePath(StructElement doc) {
        if (doc == null) {
            return null;
        }
        // logger.trace("getImagePath: {}", doc.getPi()); //NOSONAR Debug

        String thumbnailUrl = null;
        String anchorThumbnailMode = DataManager.getInstance().getConfiguration().getAnchorThumbnailMode();

        if (doc.isCmsPage() && doc.getPi().startsWith("CMS")) {
            thumbnailUrl = getCMSPageImagePath(doc, thumbnailUrl);

        } else if (doc.isAnchor() || doc.isGroup()) {
            // Groups (e.g. podcasts) may carry their own thumbnail; otherwise treat them like anchors
            String groupImagePath = doc.isGroup() ? getGroupImagePath(doc) : null;
            thumbnailUrl = groupImagePath != null ? groupImagePath : getAnchorImagePath(doc, thumbnailUrl, anchorThumbnailMode);
        } else {
            thumbnailUrl = getDocumentImagePath(doc, thumbnailUrl);
        }
        return thumbnailUrl;
    }

    /**
     *
     * @param doc struct element whose image path to resolve
     * @param thumbnailUrl fallback thumbnail URL if no specific path is determined
     * @return String
     */
    public String getDocumentImagePath(StructElement doc, final String thumbnailUrl) {
        String ret = thumbnailUrl;
        DocType docType = getDocType(doc).orElse(DocType.DOCSTRCT);
        switch (docType) {
            case EVENT:
                ret = getThumbnailPath(EVENT_THUMB).toString();
                break;
            case GROUP:
                ret = getThumbnailPath(GROUP_THUMB).toString();
                break;
            case METADATA:
                MetadataGroupType metadataGroupType = getMetadataGroupType(doc).orElse(MetadataGroupType.SUBJECT);
                if (MetadataGroupType.PERSON.equals(metadataGroupType)) {
                    ret = getThumbnailPath(PERSON_THUMB).toString();
                }
                break;
            case ARCHIVE, DOCSTRCT, PAGE:
            default:
                ret = getDocStructImagePath(doc, ret);
                break;
        }

        return ret;
    }

    /**
     * Returns the value of the solr field {@link SolrConstants#THUMBNAIL} if present. Otherwise a placeholder file path depending on the mimetype of
     * the document is returned If no replacement is known for the mimetype, the given thumbnailUrl is returned
     * 
     *
     * @param doc struct element whose docstrct image path to resolve
     * @param thumbnailUrl fallback thumbnail URL if no specific path is determined
     * @return {@link String}
     */
    public String getDocStructImagePath(StructElement doc, final String thumbnailUrl) {

        String ret = getFieldValue(doc, SolrConstants.THUMBNAIL);
        String mimeType = getMimeType(doc).orElse("unknown");
        MimeType mediaType = new MimeType(mimeType);

        if (StringUtils.isEmpty(ret) || !isImageMimeType(ret)) {
            if (mediaType.isVideo() || mediaType.isSandboxedHtml()) {
                ret = getThumbnailPath(VIDEO_THUMB).toString();
            } else if (mediaType.isAudio()) {
                ret = getThumbnailPath(AUDIO_THUMB).toString();
            } else if (mediaType.isPdf()) {
                ret = getThumbnailPath(PDF_THUMB).toString();
            } else if (mediaType.isEpub()) {
                ret = getThumbnailPath(EPUB_THUMB).toString();
            } else if (mediaType.isMEI() || StringUtils.isNotBlank(doc.getMetadataValue(SolrConstants.FILENAME_MEI))) {
                ret = getThumbnailPath(MEI_THUMB).toString();
            } else {
                if (logger.isWarnEnabled()) {
                    logger.warn("Mime type of '{}' (file: {}) not supported: {}", doc.getPi(), getFilename(doc).orElse("unknown"), mimeType);
                }
            }
        }

        return ret;

    }

    /**
     * Returns the group document's own {@link SolrConstants#THUMBNAIL} value (e.g. a podcast image), if it is an absolute URI or a file in the
     * media folder of a member record, given as <code>&lt;record PI&gt;/&lt;file name&gt;</code> (the indexer uses the latter for images from the
     * <code>&lt;GROUPSUFFIX&gt;-TEASER</code> file group). Plain file names are ignored because group documents have no media folder of their own.
     *
     * @param doc group struct element
     * @return Absolute thumbnail URI or record-relative file path of the group document; null if none is set
     * @should return record relative file path
     * @should return absolute url
     * @should return null for plain file name
     */
    static String getGroupImagePath(StructElement doc) {
        String thumbnail = doc.getMetadataValue(SolrConstants.THUMBNAIL);
        if (StringUtils.isBlank(thumbnail)) {
            return null;
        }
        if (isRecordRelativeFilePath(thumbnail)) {
            return thumbnail;
        }
        try {
            if (PathConverter.toURI(thumbnail).isAbsolute()) {
                return thumbnail;
            }
        } catch (URISyntaxException e) {
            logger.warn("Invalid thumbnail URI for group {}: {}", doc.getPi(), thumbnail);
        }

        return null;
    }

    /**
     * @param value thumbnail value to check
     * @return true if value has the form <code>&lt;record PI&gt;/&lt;file name&gt;</code>; false otherwise
     */
    private static boolean isRecordRelativeFilePath(String value) {
        String[] parts = value.split("/", -1);
        return parts.length == 2 && StringUtils.isNotBlank(parts[0]) && StringUtils.isNotBlank(parts[1]) && !parts[0].endsWith(":");
    }

    /**
     * @param doc struct element to check
     * @return true if doc is a podcast group document; false otherwise
     */
    static boolean isPodcast(StructElement doc) {
        return doc.isGroup() && DOCSTRCT_PODCAST.equals(doc.getDocStructType());
    }

    /**
     *
     * @param doc anchor or group struct element whose image path to resolve
     * @param thumbnailUrl fallback thumbnail URL if no specific path is determined
     * @param anchorThumbnailMode configured mode for selecting the anchor thumbnail
     * @return {@link String}
     * @should return podcast thumbnail for podcast group in generic mode
     * @should return podcast thumbnail for podcast group without episodes in first volume mode
     * @should return anchor thumbnail for non podcast group in generic mode
     */
    public String getAnchorImagePath(StructElement doc, final String thumbnailUrl, String anchorThumbnailMode) {
        String ret = thumbnailUrl;
        String genericThumb = isPodcast(doc) ? PODCAST_THUMB : ANCHOR_THUMB;

        // Anchor
        if (StringConstants.ANCHOR_THUMBNAIL_MODE_GENERIC.equals(anchorThumbnailMode)) {
            ret = getThumbnailPath(genericThumb).toString();
        } else if (StringConstants.ANCHOR_THUMBNAIL_MODE_FIRSTVOLUME.equals(anchorThumbnailMode)) {
            try {
                //if possible, find volumes with thumbnail
                StructElement volume = doc.getFirstVolume(new ArrayList<>(REQUIRED_SOLR_FIELDS), List.of(SolrConstants.THUMBNAIL));
                if (volume == null) {
                    volume = doc.getFirstVolume(new ArrayList<>(REQUIRED_SOLR_FIELDS));
                }
                if (volume != null) {
                    String volumeImagePath = getImagePath(volume);
                    if (StringUtils.isNotBlank(volumeImagePath)) {
                        if (PathConverter.toURI(volumeImagePath).isAbsolute()) {
                            ret = volumeImagePath;
                        } else {
                            ret = volume.getPi() + "/" + volumeImagePath;
                        }
                    } else {
                        ret = getThumbnailPath(genericThumb).toString();
                    }
                } else {
                    ret = getThumbnailPath(genericThumb).toString();
                }
            } catch (PresentationException | IndexUnreachableException | URISyntaxException e) {
                logger.error("Unable to retrieve first volume of {} from index", doc, e);
            }
        } else {
            logger.error("Unknown value in viewer.anchorThumbnailMode: {}. No thumbnail can be rendered for {}", anchorThumbnailMode, doc);
        }

        return ret;
    }

    /**
     *
     * @param doc CMS page struct element whose representative image path to resolve
     * @param thumbnailUrl fallback thumbnail URL if no CMS media item is found
     * @return String
     */
    public String getCMSPageImagePath(StructElement doc, final String thumbnailUrl) {
        // CMS page
        int id = Integer.parseInt(doc.getPi().substring(3));
        try {
            CMSPage page = DataManager.getInstance().getDao().getCMSPage(id);
            if (page != null) {
                CMSMediaContent item = page.getPersistentComponents()
                        .stream()
                        .map(PersistentCMSComponent::getContentItems)
                        .flatMap(List::stream)
                        .filter(CMSMediaContent.class::isInstance)
                        .map(CMSMediaContent.class::cast)
                        .findFirst()
                        .orElse(null);
                if (item != null) {
                    return item.getUrl();
                }
            } else {
                logger.warn("CMS page not found: {}", id);
            }
        } catch (DAOException | UnsupportedEncodingException e) {
            logger.error(e.getMessage());
        }

        return thumbnailUrl;
    }

    /**
     * @param thumbnailUrl URL or file path to check for an image extension
     * @return true if thumbnailUrl points to an image resource; false otherwise
     */
    private static boolean isImageMimeType(String thumbnailUrl) {
        ImageFileFormat format = ImageFileFormat.getImageFileFormatFromFileExtension(thumbnailUrl);
        return format != null;
    }

    /**
     *
     * @param structElement struct element whose document type to retrieve
     * @return Optional&lt;DocType&gt;
     */
    private static Optional<DocType> getDocType(StructElement structElement) {
        DocType docType = DocType.getByName(structElement.getMetadataValue(SolrConstants.DOCTYPE));
        return Optional.ofNullable(docType);
    }

    /**
     *
     * @param structElement struct element whose metadata group type to retrieve
     * @return Optional&lt;MetadataGroupType&gt;
     */
    private static Optional<MetadataGroupType> getMetadataGroupType(StructElement structElement) {
        MetadataGroupType type = MetadataGroupType.getByName(structElement.getMetadataValue(SolrConstants.METADATATYPE));
        return Optional.ofNullable(type);
    }

    /**
     *
     * @param structElement struct element whose filename to retrieve
     * @return Optional&lt;String&gt;
     */
    private static Optional<String> getFilename(StructElement structElement) {
        String filename = structElement.getMetadataValue(SolrConstants.FILENAME);
        if (StringUtils.isEmpty(filename)) {
            filename = structElement.getMetadataValue(SolrConstants.THUMBNAIL);
        }
        if (StringUtils.isEmpty(filename)) {
            try {
                filename = structElement.getFirstPageFieldValue(SolrConstants.FILENAME_HTML_SANDBOXED);
            } catch (PresentationException | IndexUnreachableException e) {
                logger.warn("Unable to retrieve first page of structElement from index");
            }
        }

        return Optional.ofNullable(filename).filter(StringUtils::isNotBlank);
    }

    /**
     *
     * @param structElement struct element whose MIME type to determine
     * @return Optional<String>
     * @should return mime type correctly
     */
    static Optional<String> getMimeType(StructElement structElement) {
        Optional<String> mimeType = Optional.empty();
        if (structElement.isAnchor() || structElement.isGroup()) {
            try {
                mimeType = Optional.ofNullable(structElement.getFirstVolumeFieldValue(SolrConstants.MIMETYPE));
            } catch (PresentationException | IndexUnreachableException e) {
                logger.warn("Unable to retrieve first page of structElement from index");
            }
        } else {
            mimeType = Optional.ofNullable(structElement.getMetadataValue(SolrConstants.MIMETYPE));
        }
        if (!mimeType.isPresent()) {
            mimeType = getFilename(structElement)
                    .map(ImageFileFormat::getImageFileFormatFromFileExtension)
                    .map(ImageFileFormat::getMimeType);
        }

        return mimeType;
    }

    /**
     * Return the url to the image of the given {@link io.goobi.viewer.model.cms.media.CMSMediaItem}, fit into a box of the default width and height.
     *
     * @param item optional CMS media item to render as thumbnail
     * @return the thumbnail image URL for the given CMS media item at the configured default size
     */
    public String getThumbnailUrl(Optional<CMSMediaItem> item) {
        return getThumbnailUrl(item, DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight());
    }

    /**
     * Return the url to the image of the given {@link io.goobi.viewer.model.cms.media.CMSMediaItem}, fit into a box of the default width and height.
     *
     * @param item CMS media item to render as thumbnail
     * @return the thumbnail image URL for the given CMS media item at the configured default size
     */
    public String getThumbnailUrl(CMSMediaItem item) {
        return getThumbnailUrl(Optional.ofNullable(item), DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight());
    }

    /**
     * Return the url to the image of the given {@link io.goobi.viewer.model.cms.media.CMSMediaItem}, fit into a box of the given width and height.
     *
     * @param optional optional CMS media item to render as thumbnail
     * @param width maximum thumbnail width in pixels
     * @param height maximum thumbnail height in pixels
     * @return the thumbnail image URL for the given CMS media item scaled to fit within the given bounds
     * @should return plain file url for webp
     */
    public String getThumbnailUrl(Optional<CMSMediaItem> optional, int width, int height) {
        return optional.map(item -> {
            try {
                String contentType = item.getContentType();
                String filename = item.getFileName();
                String imageApiUrl = getCMSMediaImageApiUrl(filename);
                switch (contentType) {
                    case CMSMediaItem.CONTENT_TYPE_VIDEO, CMSMediaItem.CONTENT_TYPE_AUDIO, CMSMediaItem.CONTENT_TYPE_PDF:
                    case CMSMediaItem.CONTENT_TYPE_XML, CMSMediaItem.CONTENT_TYPE_SVG, CMSMediaItem.CONTENT_TYPE_ICO:
                    case CMSMediaItem.CONTENT_TYPE_WEBP:
                        // WebP is not supported by the image server; deliver the original file
                        return imageApiUrl;
                    case CMSMediaItem.CONTENT_TYPE_GIF:
                        return imageApiUrl + "/full.gif";
                    default:
                        String size = getSize(width, height);
                        ImageFileFormat format = ImageFileFormat.JPG;
                        ImageFileFormat formatType = ImageFileFormat.getImageFileFormatFromFileExtension(filename);
                        //match any image-mimetype except jpg and png
                        if (formatType != null && !formatType.getMimeType().matches("(?i)(image\\/(?!png|jpg|gif).*)")) {
                            format = formatType;
                        }
                        String url = this.iiifUrlHandler.getIIIFImageUrl(imageApiUrl, RegionRequest.FULL, Scale.getScaleMethod(size), Rotation.NONE,
                                Colortype.DEFAULT, format);
                        url += "?updated=" + item.getLastModifiedTime();
                        return url;
                }
            } catch (IllegalRequestException | ServiceNotImplementedException e) {
                logger.error(e.toString(), e);
                return "";
            }
        }).orElse("");
    }

    /**
     * Get the thumbnailUrl for a IIIF image identifier with default size.
     *
     * @param baseUri IIIF image identifier
     * @return Generated URL
     */
    public String getThumbnailUrl(URI baseUri) {
        return getThumbnailUrl(baseUri, DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsHeight(), false);
    }

    /**
     * Get the thumbnailUrl for a IIIF image identifier.
     *
     * @param baseUri IIIF image identifier
     * @param width thumbnail width
     * @param height thumbnail height
     * @return Generated URL
     */
    public String getThumbnailUrl(URI baseUri, int width, int height) {
        return getThumbnailUrl(baseUri, width, height, false);
    }

    /**
     * Get the square thumbnailUrl for a IIIF image identifier with default size.
     *
     * @param baseUri IIIF image identifier
     * @return Generated URL
     */
    public String getSquareThumbnailUrl(URI baseUri) {
        return getThumbnailUrl(baseUri, DataManager.getInstance().getConfiguration().getThumbnailsWidth(),
                DataManager.getInstance().getConfiguration().getThumbnailsWidth(), true);
    }

    /**
     * Get the square thumbnailUrl for a IIIF image identifier.
     *
     * @param baseUri IIIF image identifier
     * @param size thumbnail size
     * @return Generated URL
     */
    public String getSquareThumbnailUrl(URI baseUri, int size) {
        return getThumbnailUrl(baseUri, size, size, true);
    }

    /**
     * Get the thumbnailUrl for a IIIF image identifier.
     *
     * @param baseUri IIIF image identifier
     * @param width thumbnail width
     * @param height thumbnail height
     * @param square true to deliver a square image
     * @return Generated URL
     */
    public String getThumbnailUrl(URI baseUri, int width, int height, boolean square) {
        String size = getSize(width, height);
        ImageFileFormat format = ImageFileFormat.JPG;
        ImageFileFormat formatType = ImageFileFormat.getImageFileFormatFromFileExtension(baseUri.getPath());
        if (formatType != null && !formatType.getMimeType().matches("(?i)(image\\/(?!png|jpg).*)")) { //match any image-mimetype except jpg and png
            format = formatType;
        }
        RegionRequest region = square ? RegionRequest.SQUARE : RegionRequest.FULL;
        try {
            return this.iiifUrlHandler.getIIIFImageUrl(baseUri.toString(), region, Scale.getScaleMethod(size), Rotation.NONE, Colortype.DEFAULT,
                    format);
        } catch (IllegalRequestException | ServiceNotImplementedException e) {
            logger.error("Error creating thumbnail url", e);
            return "";
        }
    }

    /**
     * @param filename CMS media file name for which to build the API URL
     * @return Generated URL
     * @should return non null result
     * @should return expected value for given input
     */
    public static String getCMSMediaImageApiUrl(String filename) {
        if (DataManager.getInstance().getConfiguration().isUseIIIFApiUrlForCmsMediaUrls()) {
            return getCMSMediaImageApiUrl(filename, DataManager.getInstance().getRestApiManager().getIIIFContentApiUrl());
        }
        return getCMSMediaImageApiUrl(filename, DataManager.getInstance().getRestApiManager().getIIIFDataApiUrl());
    }

    public static String getCMSMediaImageApiUrl(String filename, String restApiUrl) {
        if (RestApiManager.isLegacyUrl(restApiUrl)) {
            return buildLegacyCMSMediaUrl(restApiUrl, filename);
        }
        AbstractApiUrlManager urls = new ApiUrls(restApiUrl);
        return urls.path(CMS_MEDIA, CMS_MEDIA_FILES_FILE).paramsEncoded(StringTools.encodeUrl(filename)).build();
    }

    /**
     * @param contentApiUrl base URL of the legacy content API
     * @param filename CMS media file name to append to the URL
     * @return Generated URL
     */
    private static String buildLegacyCMSMediaUrl(String contentApiUrl, String filename) {
        String viewerHomePath = DataManager.getInstance().getConfiguration().getViewerHome();
        String cmsMediaFolder = DataManager.getInstance().getConfiguration().getCmsMediaFolder();
        viewerHomePath = StringTools.appendTrailingSlash(viewerHomePath);
        cmsMediaFolder = StringTools.appendTrailingSlash(cmsMediaFolder);
        try {
            String fileUrl = "file://" + viewerHomePath + cmsMediaFolder + filename;
            String encFilePath = BeanUtils.escapeCriticalUrlChracters(fileUrl);
            encFilePath = URLEncoder.encode(encFilePath, "utf-8");
            return contentApiUrl + "image/-/" + encFilePath;
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
    }

    /**
     * Return the url to the image of the given {@link io.goobi.viewer.model.cms.media.CMSMediaItem}, fit into a box of the given width and height.
     *
     * @param media CMS media item to render as thumbnail
     * @param width maximum thumbnail width in pixels
     * @param height maximum thumbnail height in pixels
     * @return the thumbnail image URL for the given CMS media item scaled to fit within the given bounds
     */
    public String getThumbnailUrl(CMSMediaItem media, int width, int height) {
        return getThumbnailUrl(Optional.ofNullable(media), width, height);
    }

    /**
     * Return the url to the image of the given {@link io.goobi.viewer.model.cms.media.CMSMediaItem} of the given size. The image is always square and
     * contains as much of the actual image as is possible to fit into a square - the delivered square is always centered within the full image.
     *
     * @param optional optional CMS media item to render as square thumbnail
     * @param size width and height of the square image in pixels
     * @return the square thumbnail image URL for the given CMS media item at the given size
     */
    public String getSquareThumbnailUrl(Optional<CMSMediaItem> optional, int size) {
        return optional.map(item -> {
            String imagePath = item.getImageURI();
            String format = "jpg";
            if (imagePath.toLowerCase().endsWith(".png")) {
                format = "png";
            }
            String url = this.iiifUrlHandler.getIIIFImageUrl(imagePath, "-", Region.SQUARE_IMAGE, size + ",", "0", StringConstants.DEFAULT, format);
            url += "?updated=" + item.getLastModifiedTime();
            return url;
        }).orElse("");
    }

    /**
     * Return the url to the image of the given {@link io.goobi.viewer.model.cms.media.CMSMediaItem} of the given size. The image is always square and
     * contains as much of the actual image as is possible to fit into a square - the delivered square is always centered within the full image.
     *
     * @param media CMS media item to render as square thumbnail
     * @param size width and height of the square image in pixels
     * @return the square thumbnail image URL for the given CMS media item at the given size
     */
    public String getSquareThumbnailUrl(CMSMediaItem media, int size) {
        return getSquareThumbnailUrl(Optional.ofNullable(media), size);
    }

    /**
     * Return the url to the image of the given {@link io.goobi.viewer.model.cms.media.CMSMediaItem} of the default size. The image is always square
     * and contains as much of the actual image as is possible to fit into a square - the delivered square is always centered within the full image.n
     *
     * @param item optional CMS media item to render as square thumbnail
     * @return the square thumbnail image URL for the given CMS media item at the configured default size
     */
    public String getSquareThumbnailUrl(Optional<CMSMediaItem> item) {
        return getSquareThumbnailUrl(item, DataManager.getInstance().getConfiguration().getThumbnailsWidth());
    }

    /**
     * Return the url to the image of the given {@link io.goobi.viewer.model.cms.media.CMSMediaItem} of the default size. The image is always square
     * and contains as much of the actual image as is possible to fit into a square - the delivered square is always centered within the full image.
     *
     * @param item CMS media item to render as square thumbnail
     * @return the square thumbnail image URL for the given CMS media item at the configured default size
     */
    public String getSquareThumbnailUrl(CMSMediaItem item) {
        return getSquareThumbnailUrl(Optional.ofNullable(item));
    }

    /**
     * @param width desired image width in pixels
     * @param height desired image height in pixels
     * @return Given width and height in a {@link String} format
     * @should use width only if height null or zero
     * @should use height only if width null or zero
     * @should use width and height if both non zero
     * @should return max if both zero
     */
    static String getSize(Integer width, Integer height) {
        String size = "max";
        if (width == null && height == null) {
            return size;
        } else if (height == null || (height.equals(0) && width != null && !width.equals(0))) {
            size = width + ",";
        } else if ((width == null || (width.equals(0)) && !height.equals(0))) {
            size = "," + height;
        } else if (!width.equals(0)) {
            size = "!" + width + "," + height;
        }
        return size;
    }

    /**
     * Tests whether the given url refers to an image within the viewer image resource folder.
     *
     * @param thumbnailUrl URL to test against the static images path
     * @return true if the url starts with the viewer url path to image resources
     */
    public boolean isStaticImageResource(String thumbnailUrl) {
        if (thumbnailUrl == null) {
            throw new IllegalArgumentException("thumbnailUrl may not be null");
        }
        return thumbnailUrl.contains(staticImagesPath);
    }

    /**
     * Creates a {@link Scale} representing the given width and height. If both values are greater than 0, a scale is returned which scaled the image
     * to fit a box of the given size. If just of width and height is greater than 0, a scale is returned to that value; if both values are 0 or less,
     * the full (max) image scale is returned.
     *
     * @param width desired bounding box width in pixels
     * @param height desired bounding box height in pixels
     * @return An instance of {@link Scale} which represents the given values for width and height
     */
    private static Scale getScale(int width, int height) {
        if (width > 0 && height > 0) {
            return new Scale.ScaleToBox(width, height);
        } else if (width > 0) {
            return new Scale.ScaleToWidth(width);
        } else if (height > 0) {
            return new Scale.ScaleToHeight(height);
        } else {
            return Scale.MAX;
        }
    }
}
