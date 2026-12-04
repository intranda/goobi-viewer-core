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

import java.io.Serializable;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import org.apache.commons.io.FilenameUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotImplementedException;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import io.goobi.viewer.api.rest.bindings.IIIFPresentationBinding;
import io.goobi.viewer.api.rest.bindings.ImageInfoBinding;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessContext;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.Path;

/**
 * Decides which privileges a media file request requires and whether they are granted.
 *
 * <p>Privileges per kind (files listed in {@link DocType#DOWNLOAD_RESOURCE} documents always require
 * {@link IPrivilegeHolder#PRIV_DOWNLOAD_BORN_DIGITAL_FILES} where marked with *):
 * <table>
 * <caption>Required privileges</caption>
 * <tr><th>Kind</th><th>Privileges</th><th>Checked against</th></tr>
 * <tr><td>PAGE_IMAGE: methods with {@link ImageInfoBinding} (info.json, info.xml, redirect to info.json)</td><td>VIEW_IMAGES*</td>
 * <td>every document listing the file</td></tr>
 * <tr><td>PAGE_IMAGE: any other method (IIIF image, full.gif, unknown)</td><td>VIEW_IMAGES*, plus ZOOM_IMAGES if a maximum unzoomed width is
 * configured and the region is not full/square or the width exceeds the limit or cannot be determined (also if region or size are missing);
 * full.gif counts as region full, size max</td>
 * <td>every document listing the file</td></tr>
 * <tr><td>PAGE_IMAGE: thumbnail (region full, width at most the thumbnail width)</td><td>VIEW_THUMBNAILS</td>
 * <td>every document listing the file, including the work thumbnail</td></tr>
 * <tr><td>PAGE_PDF</td><td>VIEW_IMAGES and DOWNLOAD_PAGE_PDF*</td><td>every document listing each page</td></tr>
 * <tr><td>ALTO, PLAINTEXT, TRANSCRIPT_JSON, TRANSCRIPT_VTT</td><td>VIEW_FULLTEXT</td><td>every document listing the file</td></tr>
 * <tr><td>ALTO, PLAINTEXT: routes that name no file (whole record)</td><td>VIEW_FULLTEXT</td><td>record; the route checks each page in
 * addition</td></tr>
 * <tr><td>PLAINTEXT: route that names no file and carries {@link IIIFPresentationBinding} (the plain text of the whole record as one
 * text)</td><td>LIST</td><td>record; the route includes only pages that grant VIEW_FULLTEXT, so a record whose top document denies the full
 * text still delivers the text of the pages that grant it</td></tr>
 * <tr><td>MEDIA_DOWNLOAD</td><td>DOWNLOAD_IMAGES* for image file names, otherwise DOWNLOAD_BORN_DIGITAL_FILES (see
 * {@link #mediaDownloadPrivileges(String)}; {@link #requiredPrivileges(MediaFileKind, Method, Map, Configuration)} returns the latter)</td>
 * <td>every document listing the file</td></tr>
 * <tr><td>AUDIO / VIDEO</td><td>VIEW_AUDIO* / VIEW_VIDEO*</td><td>every document listing the file</td></tr>
 * <tr><td>OBJECT_3D, OBJECT_3D_AUX</td><td>VIEW_IMAGES*</td><td>every document listing the model</td></tr>
 * <tr><td>TEI, CMDI</td><td>VIEW_FULLTEXT</td><td>record</td></tr>
 * <tr><td>SOURCE</td><td>DOWNLOAD_ORIGINAL_CONTENT</td><td>record</td></tr>
 * <tr><td>EXTERNAL_RESOURCE</td><td>DOWNLOAD_BORN_DIGITAL_FILES</td><td>record</td></tr>
 * <tr><td>MEI</td><td>DOWNLOAD_METADATA</td><td>record</td></tr>
 * <tr><td>CMS_MEDIA, CMS_MEDIA_FILE, TEMP_MEDIA, AVATAR</td><td>none</td><td>decided by the bindings of the route</td></tr>
 * </table>
 */
public class MediaAccessDecider {

    private static final Logger logger = LogManager.getLogger(MediaAccessDecider.class);

    /** Prefix of the session attributes that cache media file resolutions. */
    static final String CACHE_KEY_PREFIX = IPrivilegeHolder.PREFIX_PRIV + "MEDIA|";

    static final String PARAM_REGION = "region";
    static final String PARAM_SIZE = "size";

    private static final String REGION_FULL = "full";
    private static final String REGION_SQUARE = "square";
    private static final String SIZE_MAX = "max";
    private static final String GIF_RESOURCE_PATH = "/full.gif";
    private static final String PDF_SUFFIX = ".pdf";
    /** Extensions of files that the media download route delivers with the image download privilege. */
    private static final Set<String> DOWNLOAD_IMAGE_EXTENSIONS =
            Set.of("tif", "tiff", "jpg", "jpeg", "jpe", "png", "jp2", "jpx", "j2k", "gif", "webp", "bmp", "svg");
    private static final String QUERY_PREFIX_IDDOC = SolrConstants.IDDOC + ":";

    /**
     * Holds a cached resolution in the session. Contains only serializable values, so that sessions can be persisted: the access decision is
     * kept without its placeholder information for denied access and without a pending check of a further licensee, which the delivery of
     * media files does not read.
     *
     * @param indexedNames file names as listed in the index
     * @param paths logical, confined paths as strings
     * @param folders folder each path was confined to, as strings
     * @param access access decision, without placeholder information and pending licensee check
     * @param zoomAllowed true if zooming is allowed
     * @param mediaType MIME type of an audio or video file; null for other kinds
     */
    record CachedResolution(List<String> indexedNames, List<String> paths, List<String> folders, AccessPermission access, boolean zoomAllowed,
            String mediaType) implements Serializable {

        private static final long serialVersionUID = -4120396342869935702L;

        /**
         * Creates a new CachedResolution instance with unmodifiable copies of the lists and a serializable copy of the access decision.
         *
         * @param indexedNames file names as listed in the index
         * @param paths logical, confined paths as strings
         * @param folders folder each path was confined to, as strings
         * @param access access decision
         * @param zoomAllowed true if zooming is allowed
         * @param mediaType MIME type of an audio or video file
         */
        CachedResolution {
            indexedNames = List.copyOf(indexedNames);
            paths = List.copyOf(paths);
            folders = List.copyOf(folders);
            if (access != null) {
                access = new AccessPermission().setGranted(access.isGranted())
                        .setAccessTicketRequired(access.isAccessTicketRequired())
                        .setDownloadTicketRequired(access.isDownloadTicketRequired())
                        .setRedirect(access.isRedirect())
                        .setRedirectUrl(access.getRedirectUrl());
            }
        }

        /**
         * Creates a new CachedResolution instance without MIME type.
         *
         * @param indexedNames file names as listed in the index
         * @param paths logical, confined paths as strings
         * @param folders folder each path was confined to, as strings
         * @param access access decision
         * @param zoomAllowed true if zooming is allowed
         */
        CachedResolution(List<String> indexedNames, List<String> paths, List<String> folders, AccessPermission access, boolean zoomAllowed) {
            this(indexedNames, paths, folders, access, zoomAllowed, null);
        }
    }

    /**
     * Returns the privileges required for a request; see the class documentation.
     *
     * @param kind kind of the requested file
     * @param resourceMethod matched resource method; may be null
     * @param decodedPathParams decoded path parameters of the matched route
     * @param config viewer configuration
     * @return the required privileges
     * @throws IllegalArgumentException for {@link MediaFileKind#EXTERNAL_IMAGE}
     * @should require zoom when width unknown
     * @should not require zoom for full region within limit
     * @should use decoded parameters not raw uri
     * @should treat full gif as full resolution
     * @should not require zoom without configured limit
     * @should require thumbnail privilege for small full image
     * @should map download resources to born digital privilege
     * @should require privileges of the route for other kinds
     * @should require zoom for image routes without region or size
     */
    public RequiredPrivileges requiredPrivileges(MediaFileKind kind, Method resourceMethod, Map<String, String> decodedPathParams,
            Configuration config) {
        Map<String, String> params = decodedPathParams != null ? decodedPathParams : Map.of();
        return switch (kind) {
            case PAGE_IMAGE -> imagePrivileges(isInfoMethod(resourceMethod), resourceMethod, params, config);
            case PAGE_PDF -> pagePdfPrivileges(null);
            case ALTO, PLAINTEXT, TRANSCRIPT_JSON, TRANSCRIPT_VTT, TEI, CMDI -> RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_FULLTEXT);
            case MEDIA_DOWNLOAD -> withBornDigitalResources(RequiredPrivileges.of(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES));
            case AUDIO -> withBornDigitalResources(RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_AUDIO));
            case VIDEO -> withBornDigitalResources(RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_VIDEO));
            case OBJECT_3D, OBJECT_3D_AUX -> withBornDigitalResources(RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES));
            case SOURCE -> RequiredPrivileges.of(IPrivilegeHolder.PRIV_DOWNLOAD_ORIGINAL_CONTENT);
            case EXTERNAL_RESOURCE -> RequiredPrivileges.of(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES);
            case MEI -> RequiredPrivileges.of(IPrivilegeHolder.PRIV_DOWNLOAD_METADATA);
            case CMS_MEDIA, CMS_MEDIA_FILE, TEMP_MEDIA, AVATAR -> RequiredPrivileges.of();
            case EXTERNAL_IMAGE -> throw new IllegalArgumentException("External images are not resolved by the media file resolver");
        };
    }

    /**
     * Returns the privileges required for a request; see the class documentation. A request marked as image information request requires the
     * privileges of the image information routes, whatever its resource method.
     *
     * @param req media request
     * @param config viewer configuration
     * @return the required privileges
     * @throws IllegalArgumentException for {@link MediaFileKind#EXTERNAL_IMAGE}
     * @should require image information privileges for image info request
     * @should require same privileges for image info request as for info routes of both api versions
     * @should keep privileges independent of the file extension
     * @should require only list privilege for record plain text of iiif presentation route
     */
    public RequiredPrivileges requiredPrivileges(MediaRequest req, Configuration config) {
        if (req.kind() == MediaFileKind.PAGE_IMAGE && req.imageInfo()) {
            return imagePrivileges(true, req.resourceMethod(), req.decodedPathParams(), config);
        }
        if (req.kind() == MediaFileKind.PLAINTEXT && req.rawParam() == null && req.resourceMethod() != null
                && req.resourceMethod().isAnnotationPresent(IIIFPresentationBinding.class)) {
            return RequiredPrivileges.of(IPrivilegeHolder.PRIV_LIST);
        }
        return requiredPrivileges(req.kind(), req.resourceMethod(), req.decodedPathParams(), config);
    }

    private static RequiredPrivileges imagePrivileges(boolean info, Method resourceMethod, Map<String, String> params, Configuration config) {
        if (info) {
            return withBornDigitalResources(RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES));
        }
        String region = params.get(PARAM_REGION);
        String size = params.get(PARAM_SIZE);
        if (isGifMethod(resourceMethod)) {
            region = REGION_FULL;
            size = SIZE_MAX;
        }

        if (isThumbnailRequest(region, size, config.getThumbnailImageAccessMaxWidth())) {
            return RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);
        }
        OptionalInt width = requestedWidth(size);
        int maxUnzoomedWidth = config.getUnzoomedImageAccessMaxWidth();
        if (maxUnzoomedWidth > 0 && (!(REGION_FULL.equals(region) || REGION_SQUARE.equals(region)) || width.isEmpty()
                || width.getAsInt() > maxUnzoomedWidth)) {
            return withBornDigitalResources(RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES));
        }
        return withBornDigitalResources(RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES));
    }

    /**
     * Checks whether the resource method delivers image information instead of image data. Information routes carry
     * {@link ImageInfoBinding}.
     *
     * @param resourceMethod matched resource method; may be null
     * @return true for information routes; false otherwise, including an unknown method
     */
    private static boolean isInfoMethod(Method resourceMethod) {
        return resourceMethod != null && resourceMethod.isAnnotationPresent(ImageInfoBinding.class);
    }

    private static boolean isGifMethod(Method resourceMethod) {
        if (resourceMethod == null) {
            return false;
        }
        Path path = resourceMethod.getAnnotation(Path.class);
        return path != null && GIF_RESOURCE_PATH.equals(path.value());
    }

    /**
     * Checks whether a IIIF image request asks for a thumbnail: the full region at a size not larger than the given bound.
     *
     * <p>The size bounds the width; an exact size <code>w,h</code>, which may distort the image, is bounded by the larger of both values.
     * The region is compared case-sensitively, as the image server reads it.
     *
     * @param region decoded IIIF region parameter; may be null
     * @param size decoded IIIF size parameter; may be null
     * @param maxSize largest width (or, for an exact size, largest side) of a thumbnail in pixels
     * @return true if the request is a thumbnail request
     * @should accept full region up to max width
     * @should bound exact size by larger side
     * @should reject other regions and sizes without width
     */
    public static boolean isThumbnailRequest(String region, String size, int maxSize) {
        if (!REGION_FULL.equals(region) || size == null) {
            return false;
        }
        try {
            Scale scale = Scale.getScaleMethod(size);
            int bound = Integer.parseInt(scale.getWidth());
            if (scale instanceof Scale.ScaleExact) {
                bound = Math.max(bound, Integer.parseInt(scale.getHeight()));
            }
            return bound <= maxSize;
        } catch (NumberFormatException | IllegalRequestException | ServiceNotImplementedException e) {
            return false;
        }
    }

    /**
     * Returns the width in pixels requested by a IIIF size parameter.
     *
     * @param size decoded IIIF size parameter
     * @return the width; empty if the size does not determine a width (e.g. <code>max</code>, <code>pct:n</code>, <code>,h</code>) or is invalid
     */
    static OptionalInt requestedWidth(String size) {
        if (size == null) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(Integer.parseInt(Scale.getScaleMethod(size).getWidth()));
        } catch (NumberFormatException | IllegalRequestException | ServiceNotImplementedException e) {
            return OptionalInt.empty();
        }
    }

    /**
     * Returns the privileges for the media download route, which depend on the type of the requested file.
     *
     * @param canonicalName canonical requested file name, which equals the indexed name
     * @return {@link IPrivilegeHolder#PRIV_DOWNLOAD_IMAGES} for image file names, otherwise {@link IPrivilegeHolder#PRIV_DOWNLOAD_BORN_DIGITAL_FILES}
     * @should derive privilege from extension
     */
    public RequiredPrivileges mediaDownloadPrivileges(String canonicalName) {
        return withBornDigitalResources(
                RequiredPrivileges.of(DOWNLOAD_IMAGE_EXTENSIONS.contains(FilenameUtils.getExtension(canonicalName).toLowerCase(Locale.ROOT))
                        ? IPrivilegeHolder.PRIV_DOWNLOAD_IMAGES : IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES));
    }

    /**
     * Returns the privileges one page of a page or page range pdf requires.
     *
     * <p>Every page requires {@link IPrivilegeHolder#PRIV_VIEW_IMAGES}. An image page also requires {@link IPrivilegeHolder#PRIV_DOWNLOAD_PAGE_PDF};
     * a page whose file is a pdf file (born-digital) requires {@link IPrivilegeHolder#PRIV_DOWNLOAD_BORN_DIGITAL_FILES} instead. Documents of
     * download resources require {@link IPrivilegeHolder#PRIV_DOWNLOAD_BORN_DIGITAL_FILES} in either case.
     *
     * @param indexedName indexed file name of the page
     * @return the required privileges
     * @should require page pdf privileges for image page
     * @should require born digital privilege instead of page pdf privilege for pdf page
     */
    public static RequiredPrivileges pagePdfPrivileges(String indexedName) {
        if (indexedName != null && indexedName.toLowerCase(Locale.ROOT).endsWith(PDF_SUFFIX)) {
            return withBornDigitalResources(
                    RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES));
        }
        return withBornDigitalResources(RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF));
    }

    private static RequiredPrivileges withBornDigitalResources(RequiredPrivileges privileges) {
        return privileges.withDocType(DocType.DOWNLOAD_RESOURCE, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES);
    }

    /**
     * Decides whether the requested file may be accessed with the given privileges.
     *
     * <p>If <code>match</code> is given, every one of its documents must grant all privileges required for its document type. Each document is
     * checked with the query <code>IDDOC:&lt;iddoc&gt;</code>, so that moving wall licenses are evaluated for that document. Without a match,
     * all privileges must be granted for the record. Kinds that do not belong to a record are always granted here; their routes check access
     * themselves.
     *
     * @param req media request carrying the access context
     * @param match index documents that list the file; null for kinds without index entries
     * @param privileges required privileges
     * @return the first denied permission; otherwise the first granted one
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @throws DAOException if the license types cannot be loaded
     * @throws MediaFileNotFoundException if a record without index entries for its files does not exist
     * @should require all documents to grant
     * @should require download ticket if any document requires one
     * @should not grant full image via work thumbnail
     * @should evaluate moving wall per record
     * @should check record for kinds without index entries
     * @should use user of access context
     */
    public AccessPermission decide(MediaRequest req, IndexMatch match, RequiredPrivileges privileges)
            throws IndexUnreachableException, PresentationException, DAOException {
        if (!req.kind().recordScoped()) {
            return AccessPermission.granted();
        }
        if (match != null) {
            return decideForDocuments(req.access(), match.documents(), privileges);
        }
        if (req.kind().indexed()) {
            throw new IllegalArgumentException("Files of kind " + req.kind() + " must be decided by their index documents");
        }
        return decideForRecord(req.pi(), req.access(), privileges);
    }

    /**
     * Decides whether the privileges are granted for the record of the request, whatever the kind; for routes that name no file and for the
     * language dependent kinds.
     *
     * @param req media request carrying the record identifier and the access context
     * @param privileges required privileges
     * @return the first denied permission; otherwise the first granted one
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if the license types cannot be loaded
     * @throws MediaFileNotFoundException if the record does not exist
     * @should check record for routes that name no file
     */
    public AccessPermission decideRecord(MediaRequest req, RequiredPrivileges privileges) throws IndexUnreachableException, DAOException {
        return decideForRecord(req.pi(), req.access(), privileges);
    }

    /**
     * Decides whether zooming is allowed for the documents of the given match.
     *
     * @param req media request carrying the access context
     * @param match index documents that list the image
     * @return true if every document grants {@link IPrivilegeHolder#PRIV_ZOOM_IMAGES}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if the index rejects a query
     * @throws DAOException if the license types cannot be loaded
     */
    public boolean isZoomAllowed(MediaRequest req, IndexMatch match) throws IndexUnreachableException, PresentationException, DAOException {
        return decideForDocuments(req.access(), match.documents(), RequiredPrivileges.of(IPrivilegeHolder.PRIV_ZOOM_IMAGES)).isGranted();
    }

    private static AccessPermission decideForDocuments(AccessContext context, List<SolrDocument> documents, RequiredPrivileges privileges)
            throws IndexUnreachableException, PresentationException, DAOException {
        List<LicenseType> licenseTypes = DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes();
        AccessPermission ret = null;
        boolean downloadTicketRequired = false;
        for (SolrDocument doc : documents) {
            Object iddoc = doc.getFirstValue(SolrConstants.IDDOC);
            if (iddoc == null) {
                // The moving wall check needs a query that identifies exactly this document
                return AccessPermission.denied();
            }
            AccessPermission access = AccessConditionUtils.checkAccessPermissionForFileHits(List.of(doc), privileges, licenseTypes, context.user(),
                    context.ipAddress(), context.client(), QUERY_PREFIX_IDDOC + iddoc);
            if (!access.isGranted()) {
                return access;
            }
            if (ret == null) {
                ret = access;
            }
            downloadTicketRequired |= access.isDownloadTicketRequired();
        }
        return ret != null ? ret.setDownloadTicketRequired(downloadTicketRequired) : AccessPermission.denied();
    }

    private static AccessPermission decideForRecord(String pi, AccessContext context, RequiredPrivileges privileges)
            throws IndexUnreachableException, DAOException {
        String[] required = privileges.getPrivileges(null);
        if (required.length == 0) {
            return AccessPermission.denied();
        }
        AccessPermission ret = null;
        try {
            for (String privilege : required) {
                AccessPermission access = AccessConditionUtils.checkAccessPermissionByIdentifierAndLogIdInContext(pi, null, privilege, context);
                if (!access.isGranted()) {
                    return access;
                }
                if (ret == null) {
                    ret = access;
                }
            }
        } catch (RecordNotFoundException e) {
            logger.debug("Media file requested for a record that is not in the index.");
            throw new MediaFileNotFoundException("Record not found");
        }
        return ret;
    }

    /**
     * Returns the session attribute name under which the resolution of a request is cached.
     *
     * <p>The identifier is prefixed by its length, so that no pair of identifier and file name can produce the key of another pair.
     *
     * @param kind kind of the requested file
     * @param privileges required privileges
     * @param pi record identifier
     * @param canonicalName canonical requested name; several names or segments joined
     * @return the attribute name, starting with {@link IPrivilegeHolder#PREFIX_PRIV}
     * @should not confuse pi and name boundaries
     */
    static String cacheKey(MediaFileKind kind, RequiredPrivileges privileges, String pi, String canonicalName) {
        return CACHE_KEY_PREFIX + kind + "|" + privileges.getCacheKey() + "|" + pi.length() + ":" + pi + "|" + canonicalName;
    }

    /**
     * Returns the cached resolution for the given key. The session switches to the given record first, which removes the cached permissions
     * of the previous record.
     *
     * @param session HTTP session; may be null
     * @param pi record identifier of the request
     * @param key cache key from {@link #cacheKey(MediaFileKind, RequiredPrivileges, String, String)}
     * @return the cached resolution; empty if there is none or no session
     * @should not reuse entry for other name
     * @should be cleared on record change
     * @should be cleared on login
     */
    Optional<CachedResolution> getCachedResolution(HttpSession session, String pi, String key) {
        if (session == null) {
            return Optional.empty();
        }
        AccessConditionUtils.switchCurrentRecord(session, pi);
        if (AccessConditionUtils.getSessionPermission(key, session) instanceof CachedResolution cached) {
            return Optional.of(cached);
        }
        return Optional.empty();
    }

    /**
     * Stores a resolution in the session.
     *
     * @param session HTTP session; may be null
     * @param key cache key from {@link #cacheKey(MediaFileKind, RequiredPrivileges, String, String)}
     * @param resolution resolution to cache
     * @should store serializable value
     * @should store denied resolution with placeholder information serializable
     */
    void cacheResolution(HttpSession session, String key, CachedResolution resolution) {
        AccessConditionUtils.addSessionPermission(key, resolution, session);
    }
}
