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
package io.goobi.viewer.model.security;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.jboss.weld.contexts.ContextNotActiveException;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import io.goobi.viewer.model.security.user.IpRange;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.security.user.UserGroup;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrConstants.MetadataGroupType;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Utility class providing methods to evaluate access conditions and licence restrictions for records, images, and metadata.
 */
public final class AccessConditionUtils {

    private static final Logger logger = LogManager.getLogger(AccessConditionUtils.class);

    /** Session attribute holding the identifier of the record whose permissions are currently cached. */
    private static final String SESSION_ATTRIBUTE_CURRENT_PI = "currentPi";

    /** Maximum number of identifiers per Solr terms query before chunking kicks in. */
    private static final int PERMISSION_BATCH_CHUNK_SIZE = 500;

    /** Pseudo LOGID returned by {@link #getLogIdsWithDeniedPages} if the page permissions could not be determined; denies every PDF. */
    static final String LOGID_ALL_PAGES_DENIED = "_ALL_PAGES_DENIED_";

    /**
     * Page-level permissions of a record, cached in the user session.
     *
     * @param knownLogIds LOGIDs of all structure elements of the record; empty if the record has no pages
     * @param deniedLogIds LOGIDs of structure elements containing at least one denied page; contains
     *            {@link AccessConditionUtils#LOGID_ALL_PAGES_DENIED} if the page permissions could not be determined
     */
    record StructurePagePermissions(Set<String> knownLogIds, Set<String> deniedLogIds) implements Serializable {

        private static final long serialVersionUID = 1L;

        /** Result for undeterminable page permissions; denies every PDF. */
        static final StructurePagePermissions ALL_DENIED =
                new StructurePagePermissions(Collections.emptySet(), Collections.singleton(LOGID_ALL_PAGES_DENIED));

        StructurePagePermissions {
            knownLogIds = Collections.unmodifiableSet(new HashSet<>(knownLogIds));
            deniedLogIds = Collections.unmodifiableSet(new HashSet<>(deniedLogIds));
        }
    }

    /** Extensions of image files that a group document (e.g. a podcast) may reference as its THUMBNAIL in a member record's media folder. */
    private static final Set<String> GROUP_THUMBNAIL_EXTENSIONS = Set.of("tif", "tiff", "jpg", "jpeg", "png", "gif", "jp2");

    /**
     * Private constructor to prevent instantiation.
     */
    private AccessConditionUtils() {
        //
    }

    /**
     * checkAccess.
     *
     * @param session HTTP session for caching permission results
     * @param action access action type (e.g. "image", "text", "pdf")
     * @param pi persistent identifier of the record
     * @param contentFileName name of the content file being accessed
     * @param ipAddress client IP address
     * @param isThumbnail true if the request is for a thumbnail image
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccess(HttpSession session, String action, String pi, String contentFileName, String ipAddress,
            boolean isThumbnail)
            throws IndexUnreachableException, DAOException {
        return checkAccess(session, action, pi, contentFileName, ipAddress, isThumbnail, null);
    }

    /**
     * checkAccess.
     *
     * @param session HTTP session for caching permission results
     * @param action access action type (e.g. "image", "text", "pdf")
     * @param pi persistent identifier of the record
     * @param contentFileName name of the content file being accessed
     * @param ipAddress client IP address
     * @param isThumbnail true if the request is for a thumbnail image
     * @param user the User requesting access. If null, it is fetched from the jsfContext if one exists
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccess(HttpSession session, String action, String pi, String contentFileName, String ipAddress,
            boolean isThumbnail, User user)
            throws IndexUnreachableException, DAOException {
        if (action == null) {
            throw new IllegalArgumentException("action may not be null");
        }
        if (pi == null) {
            throw new IllegalArgumentException("pi may not be null");
        }

        switch (action) {
            case "image":
            case "application":
                if (isThumbnail && !"pdf".equalsIgnoreCase(FilenameUtils.getExtension(contentFileName))) {
                    return checkAccessPermissionForThumbnail(session, pi, contentFileName, ipAddress);
                    // logger.trace("Checked thumbnail access: {}/{}: {}", pi, contentFileName, access); //NOSONAR Debug
                }
                return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName,
                        getRequiredPrivilegesForImageAction(contentFileName), ipAddress, user);
            // logger.trace("Checked image access: {}/{}: {}", pi, contentFileName, access); //NOSONAR Debug
            case "text":
            case "ocrdump":
                return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName, IPrivilegeHolder.PRIV_VIEW_FULLTEXT,
                        ipAddress, user);
            case "pdf":
            case "epub":
                return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName, IPrivilegeHolder.PRIV_DOWNLOAD_PDF,
                        ipAddress, user);
            case "video":
                return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName, IPrivilegeHolder.PRIV_VIEW_VIDEO,
                        ipAddress, user);
            case "audio":
                return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName, IPrivilegeHolder.PRIV_VIEW_AUDIO,
                        ipAddress, user);
            case "dimensions":
            case "version":
                // TODO is priv checking needed here?
                return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName, IPrivilegeHolder.PRIV_VIEW_IMAGES,
                        ipAddress, user);
            default: // nothing
                break;
        }

        return AccessPermission.denied();
    }

    /**
     * Privileges required by {@link #checkAccess(HttpSession, String, String, String, String, boolean, User)} for the actions "image" and
     * "application". Files listed in {@link DocType#DOWNLOAD_RESOURCE} documents always require
     * {@link IPrivilegeHolder#PRIV_DOWNLOAD_BORN_DIGITAL_FILES}, independent of their file type.
     *
     * @param contentFileName name of the requested content file
     * @return {@link RequiredPrivileges}
     * @should require born digital privilege for download resources
     * @should keep previous privileges for page files
     */
    static RequiredPrivileges getRequiredPrivilegesForImageAction(String contentFileName) {
        String pagePrivilege = "pdf".equalsIgnoreCase(FilenameUtils.getExtension(contentFileName)) ? IPrivilegeHolder.PRIV_DOWNLOAD_PDF
                : IPrivilegeHolder.PRIV_VIEW_IMAGES;
        return RequiredPrivileges.of(pagePrivilege).withDocType(DocType.DOWNLOAD_RESOURCE, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES);
    }

    /**
     *
     * @param identifier persistent identifier of the record
     * @param fileName content file name to build the query for
     * @return Constructed query
     * @should use correct field name for AV files
     * @should use correct file name for text files
     * @should use correct file name for pdf files
     * @should adapt basic alto file name
     * @should escape file name for wildcard search correctly
     * @should work correctly with urls
     * @should use correct field names for json files
     * @should use correct field names for vtt files
     * @should escape file name
     * @should build exactly escaped query for injection forms
     */
    static String generateAccessCheckQuery(String identifier, String fileName) {
        if (StringUtils.isEmpty(fileName)) {
            return null;
        }

        StringBuilder sbQuery = new StringBuilder();
        String useFileField = SolrConstants.FILENAME;
        sbQuery.append('+').append(SolrConstants.PI_TOPSTRUCT).append(':').append(escapeTerm(identifier));
        //if fileName is an absolute http(s) url, assume that the filename is exactly the entire url
        if (fileName.matches("https?:\\/\\/.*")) {
            sbQuery.append(" +").append(useFileField).append(':').append(phrase(fileName));
            return sbQuery.toString();
        }
        String simpleFileName = FileTools.getPathFromUrlString(fileName).getFileName().toString();
        String baseFileName = FilenameUtils.getBaseName(simpleFileName);
        // Different media types have the file name in different fields
        String extension = FilenameUtils.getExtension(fileName).toLowerCase();
        switch (extension) {
            case "webm":
            case "mp4":
            case "m4a":
            case "m4v":
            case "mp3":
            case "aac":
            case "flac":
            case "ogg":
            case "oga":
            case "opus":
            case "ogv":
            case "flv":
            case "wav":
            case "mov":
            case "mkv":
                sbQuery.append(" +").append(useFileField).append(':');
                // Escape whitespaces etc. for wildcard searches
                sbQuery.append(escapeTerm(baseFileName)).append(".*");
                break;
            case "txt":
                sbQuery.append(" +(")
                        .append(SolrConstants.FILENAME_FULLTEXT)
                        .append(':')
                        .append(phrase(fileName))
                        .append(' ')
                        .append(SolrConstants.FILENAME_FULLTEXT_SHORT)
                        .append(':')
                        .append(phrase(simpleFileName))
                        .append(')');
                break;
            case "xml":
                String altoFileName = phrase(fileName);
                if (!fileName.contains("/")) {
                    // Basic file name with no alto folder path received
                    altoFileName = "*\\/" + escapeTerm(identifier) + "\\/" + escapeTerm(fileName);
                }
                sbQuery.append(" +(")
                        .append(SolrConstants.FILENAME_ALTO)
                        .append(':')
                        .append(altoFileName)
                        .append(' ')
                        .append(SolrConstants.FILENAME_ALTO_SHORT)
                        .append(':')
                        .append(phrase(simpleFileName))
                        .append(')');
                break;
            case "tif", "tiff", "jpg", "jpeg", "png", "gif", "jp2":
                // Image files are usually listed in FILENAME, but records whose main file is not an image (e.g. podcast episodes with a cover
                // image) list them in the format specific field only
                sbQuery.append(" +(")
                        .append(useFileField)
                        .append(':')
                        .append(phrase(simpleFileName))
                        .append(' ')
                        .append(getImageFileNameField(extension))
                        .append(':')
                        .append(phrase(simpleFileName))
                        .append(')');
                break;
            case "json", "vtt":
                // Transcripts (e.g. of podcast episodes) are listed in FILENAME_JSON or FILENAME_VTT; FILENAME keeps the default behaviour
                sbQuery.append(" +(")
                        .append(useFileField)
                        .append(':')
                        .append(escapeTerm(simpleFileName))
                        .append(".* ")
                        .append(SolrConstants.FILENAME)
                        .append('_')
                        .append(extension.toUpperCase())
                        .append(':')
                        .append(phrase(simpleFileName))
                        .append(')');
                break;
            case "obj":
            case "gltf":
            case "glb":
            case "pdf":
            case "epub":
            case "warc":
            case "wacz":
                sbQuery.append(" +").append(useFileField).append(':').append(phrase(simpleFileName));
                break;

            default:
                // Escape whitespaces etc. for wildcard searches
                sbQuery.append(" +").append(useFileField).append(':').append(escapeTerm(simpleFileName)).append(".*");
                break;
        }

        return sbQuery.toString();
    }

    /**
     * Escapes a value for use as (part of) a Solr query term: query syntax characters and whitespace as by
     * {@link ClientUtils#escapeQueryChars(String)}, and <code>$</code>, since Solr expands <code>${...}</code> macros in query parameters before
     * parsing them.
     *
     * @param value raw value
     * @return escaped value
     */
    private static String escapeTerm(String value) {
        return ClientUtils.escapeQueryChars(value).replace("$", "\\$");
    }

    /**
     * Returns a value as quoted Solr phrase, with backslashes, quotes and <code>$</code> (macro expansion) escaped.
     *
     * @param value raw value
     * @return quoted and escaped value
     */
    private static String phrase(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + '"';
    }

    /**
     * Returns the Solr field that holds image files of the given format, e.g. FILENAME_PNG for png files.
     *
     * @param extension lower case file extension of an image file
     * @return name of the format specific file name field
     */
    public static String getImageFileNameField(String extension) {
        return switch (extension) {
            case "tif" -> SolrConstants.FILENAME + "_TIFF";
            case "jpg" -> SolrConstants.FILENAME + "_JPEG";
            default -> SolrConstants.FILENAME + "_" + extension.toUpperCase();
        };
    }

    /**
     * Builds the Solr query for the record-level {@link SolrConstants#THUMBNAIL THUMBNAIL} fallback used when a thumbnail access check finds no page
     * hit. The file name is wrapped in quotes so that thumbnail values which are absolute http(s) URLs (e.g. external AV player links) do not break
     * the Solr query parser on their colons.
     *
     * @param identifier Work identifier (PI).
     * @param fileName Thumbnail file name or URL.
     * @return Generated Solr query
     * @should build valid query for url file name
     * @should escape file name
     */
    static String generateThumbnailAccessCheckQuery(String identifier, String fileName) {
        return "+%s:%s +%s:%s".formatted(SolrConstants.PI, escapeTerm(identifier), SolrConstants.THUMBNAIL, phrase(fileName));
    }

    /**
     * Builds the Solr query for the access check of a content file. For image files, the query from {@link #generateAccessCheckQuery(String, String)}
     * is extended by {@link #generateGroupThumbnailAccessCheckClause(String, String)}, so that the image of a group (e.g. a podcast) that is located
     * in the media folder of a member record is found by the same single query.
     *
     * @param identifier Work identifier (PI).
     * @param fileName Content file name.
     * @return Generated Solr query
     * @should add group thumbnail clause for image files
     * @should not add group thumbnail clause for non image files
     */
    static String generateAccessCheckQueryWithGroupThumbnail(String identifier, String fileName) {
        String query = generateAccessCheckQuery(identifier, fileName);
        String groupThumbnailClause = generateGroupThumbnailAccessCheckClause(identifier, fileName);
        if (query == null || groupThumbnailClause == null) {
            return query;
        }

        return "(" + query + ") OR (" + groupThumbnailClause + ")";
    }

    /**
     * Builds a Solr query clause matching a group document whose {@link SolrConstants#THUMBNAIL THUMBNAIL} is the given image file in the media
     * folder of the given record (<code>&lt;identifier&gt;/&lt;file name&gt;</code>, as written by the indexer for images from the
     * <code>&lt;GROUPSUFFIX&gt;-TEASER</code> file group).
     *
     * @param identifier Work identifier (PI) of the record whose media folder contains the file.
     * @param fileName Image file name.
     * @return Generated Solr query clause; null if fileName is not a local image file
     * @should build clause for image file
     * @should return null for non image file
     * @should return null for url
     * @should escape file name
     */
    static String generateGroupThumbnailAccessCheckClause(String identifier, String fileName) {
        if (StringUtils.isEmpty(identifier) || StringUtils.isEmpty(fileName) || fileName.matches("https?:\\/\\/.*")) {
            return null;
        }
        if (!GROUP_THUMBNAIL_EXTENSIONS.contains(FilenameUtils.getExtension(fileName).toLowerCase())) {
            return null;
        }

        String simpleFileName = FileTools.getPathFromUrlString(fileName).getFileName().toString();
        return "+%s:%s +%s:%s".formatted(SolrConstants.DOCTYPE, DocType.GROUP.name(), SolrConstants.THUMBNAIL,
                phrase(identifier + "/" + simpleFileName));
    }

    /**
     * Checks whether the client may access a content file (by PI + file name). The single access check query also returns the
     * {@link SolrConstants#DOCTYPE DOCTYPE} of each hit, so that the privileges can be chosen per document type (see {@link RequiredPrivileges})
     * without an additional query. Up to two hits are evaluated for a single file name, so that a file name indexed both as page and as download
     * resource is only accessible if the requirements for both are satisfied.
     *
     * @param identifier Work identifier (PI).
     * @param fileName Content file name. For all files of a record, use "*".
     * @param requiredPrivileges privileges to verify, optionally depending on the document type
     * @param ipAddress client IP address
     * @param session HTTP session for caching permission results
     * @param user currently logged-in user, or null for anonymous access
     * @return Map containing the {@link AccessPermission} for fileName; empty map if the file could not be found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    static Map<String, AccessPermission> checkAccessPermissionByIdentifierAndFileName(String identifier, String fileName,
            RequiredPrivileges requiredPrivileges, String ipAddress, HttpSession session, User user) throws IndexUnreachableException, DAOException {
        // logger.trace("checkAccessPermissionByIdentifierAndFileName({}, {}, {})", identifier, fileName, requiredPrivileges); //NOSONAR Debug
        if (StringUtils.isEmpty(identifier)) {
            return Collections.emptyMap();
        }

        String query = generateAccessCheckQueryWithGroupThumbnail(identifier, fileName);
        // logger.trace("query: {}", query); //NOSONAR Sonar considers this log msg a security issue, so leave it commented out when not needed
        try {
            List<String> fields = Arrays.asList(SolrConstants.ACCESSCONDITION, SolrConstants.DOCTYPE);
            SolrDocumentList results = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                    .search(query, "*".equals(fileName) ? IndexAccess.MAX_HITS : 2, null, fields);
            if (results == null) {
                return Collections.emptyMap();
            }
            if (results.isEmpty()) {
                //if thumbnail request, get hits for record THUMBNAIL
                if (requiredPrivileges.contains(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS)) {
                    query = generateThumbnailAccessCheckQuery(identifier, fileName);
                    results = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                            .search(query, 1, null, fields);
                }
                if (results.isEmpty()) {
                    logger.debug("No hits for permission check query: {}", query); //NOSONAR this will help identify index inconsistencies
                    return Collections.emptyMap();
                }
            }

            // Resolve user and license types once rather than per hit and privilege (expensive session attribute scans)
            User resolvedUser = user != null ? user : retrieveUserFromContext(session);
            List<LicenseType> licenseTypes = DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes();
            AccessPermission access = checkAccessPermissionForFileHits(results, requiredPrivileges, licenseTypes, resolvedUser, ipAddress,
                    ClientApplicationManager.getClientFromSession(session), query);
            return Collections.singletonMap(fileName, access);
        } catch (PresentationException e) {
            logger.debug(e.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * Evaluates the access permission for the Solr documents that list a content file. For each document, the privileges required for its
     * {@link SolrConstants#DOCTYPE DOCTYPE} are checked against its access conditions. Access is only granted if all privileges are granted for all
     * documents.
     *
     * @param hits Solr documents containing {@link SolrConstants#ACCESSCONDITION} and {@link SolrConstants#DOCTYPE}
     * @param requiredPrivileges privileges to verify, depending on the document type
     * @param licenseTypes all record license types
     * @param user user requesting access; may be null
     * @param ipAddress client IP address
     * @param client client application requesting access
     * @param query Solr query used to retrieve the hits (used for moving wall checks)
     * @return First denied {@link AccessPermission}; otherwise the first granted one, requiring a download ticket if any granted privilege requires
     *         one; denied if hits are empty
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws DAOException if a database error occurs
     * @should use default privileges for page hits
     * @should use mapped privileges for download resource hits
     * @should use default privileges if doc type missing
     * @should deny if any hit is denied
     * @should require all privileges
     * @should deny if no hits
     * @should require download ticket if any granted privilege requires one
     */
    public static AccessPermission checkAccessPermissionForFileHits(List<SolrDocument> hits, RequiredPrivileges requiredPrivileges,
            List<LicenseType> licenseTypes, User user, String ipAddress, Optional<ClientApplication> client, String query)
            throws IndexUnreachableException, PresentationException, DAOException {
        AccessPermission ret = null;
        boolean downloadTicketRequired = false;
        for (SolrDocument doc : hits) {
            Collection<Object> fieldValues = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
            if (fieldValues == null) {
                // Documents without access conditions are not considered accessible (checkAccessPermission would grant access)
                return AccessPermission.denied();
            }
            Set<String> accessConditions = HashSet.newHashSet(fieldValues.size());
            for (Object accessCondition : fieldValues) {
                accessConditions.add(accessCondition.toString());
            }
            DocType docType = DocType.getByName((String) doc.getFirstValue(SolrConstants.DOCTYPE));
            String[] privileges = requiredPrivileges.getPrivileges(docType);
            if (privileges.length == 0) {
                return AccessPermission.denied();
            }
            for (String privilege : privileges) {
                AccessPermission access = checkAccessPermission(licenseTypes, accessConditions, privilege, user, ipAddress, client, query);
                if (!access.isGranted()) {
                    return access;
                }
                if (ret == null) {
                    ret = access;
                }
                downloadTicketRequired |= access.isDownloadTicketRequired();
            }
        }

        return ret != null ? ret.setDownloadTicketRequired(downloadTicketRequired) : AccessPermission.denied();
    }

    /**
     * Central method to retrieve user from a HttpSession.
     * 
     * @param session The session in which the user data is stored
     * @return The user logged into the given session. May be null if no user is logged in
     * @should return null for null session
     * @should return user from direct session attribute
     * @should return null without session scan when cdi returns null user
     * @should return user via session scan when stored under non standard key
     * @should not look up user bean via cdi if no session exists
     * @should use session from faces context if given session is null
     */
    public static User retrieveUserFromContext(final HttpSession session) {
        HttpSession effectiveSession = session != null ? session : getExistingSessionFromFacesContext();
        if (effectiveSession == null) {
            // Without an http session there can be no logged-in user. Looking up the @SessionScoped UserBean via CDI here would make Weld
            // instantiate a new UserBean and thereby create a new http session (LazySessionBeanStore -> request.getSession(true)), e.g. for
            // every sessionless IIIF image or info.json request.
            return null;
        }
        try {
            UserBean userBean = BeanUtils.getUserBean(); //CDI lookup, faster than scanning session
            if (userBean != null) {
                // CDI is active and authoritative for the current session. Return the user directly,
                // even if null (anonymous). Falling through to the session scan for anonymous users
                // is redundant: CDI and the session share the same @SessionScoped UserBean instance,
                // so the scan cannot return a different result — only O(N) overhead over all session
                // attributes under potential lock contention from parallel request threads.
                return userBean.getUser();
            }
        } catch (ContextNotActiveException e) {
            // No CDI context (background thread) — fall through to session scan as the only option
        }
        return BeanUtils.getUserFromSession(effectiveSession); //expensive scan of whole session. Only as fallback
    }

    /**
     * Returns the http session of the current JSF request, if a JSF request is active and a session already exists. Never creates a session.
     *
     * @return the existing session of the current faces context; null if there is no faces context or no session
     */
    private static HttpSession getExistingSessionFromFacesContext() {
        try {
            FacesContext facesContext = FacesContext.getCurrentInstance();
            if (facesContext != null && facesContext.getExternalContext() != null) {
                return (HttpSession) facesContext.getExternalContext().getSession(false);
            }
        } catch (IllegalStateException e) {
            // Faces context already released
        }
        return null;
    }

    /**
     * Fetches and pre-evaluates access permissions for all pages of a record in a single batch Solr query, avoiding O(n) per-page Solr queries during
     * IIIF manifest generation.
     *
     * <p>
     * Steps:
     * <ol>
     * <li>One Solr query: {@code +PI_TOPSTRUCT:pi +DOCTYPE:PAGE} (fields: ORDER, ACCESSCONDITION)</li>
     * <li>One cache read: {@code getRecordLicenseTypes()}</li>
     * <li>One user + IP resolution from {@code request}</li>
     * <li>In-memory evaluation of VIEW_IMAGES, VIEW_THUMBNAILS, ZOOM_IMAGES, DOWNLOAD_IMAGES, VIEW_FULLTEXT, DOWNLOAD_PAGE_PDF per page</li>
     * </ol>
     *
     * @param pi persistent identifier of the record
     * @param request HTTP servlet request for user and client IP resolution; may be null
     * @return populated {@link PagePermissions}; {@link PagePermissions#EMPTY} when pi is blank, when no pages are found, or when a Solr/DAO error
     *         occurs (logged at WARN)
     * @should return granted permissions for open access record
     * @should return empty for blank pi
     * @should return empty for null pi
     * @should populate all six privilege maps for open access record
     */
    public static PagePermissions fetchPagePermissions(String pi, HttpServletRequest request) {
        if (StringUtils.isBlank(pi)) {
            return PagePermissions.EMPTY;
        }

        // Single Solr query for all pages of this record – avoids O(n) per-page queries
        String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi
                + " +" + SolrConstants.DOCTYPE + ":" + DocType.PAGE;
        try {
            SolrDocumentList pageDocs = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                    .search(query, IndexAccess.MAX_HITS, null,
                            Arrays.asList(SolrConstants.ORDER, SolrConstants.ACCESSCONDITION));
            if (pageDocs == null || pageDocs.isEmpty()) {
                return PagePermissions.EMPTY;
            }

            // Resolve shared context once – reused across all pages to avoid repeated lookups
            List<LicenseType> licenseTypes = DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes();
            User user = retrieveUserFromContext(request != null ? request.getSession(false) : null);
            String ipAddress = NetTools.getIpAddress(request);
            Optional<ClientApplication> client = ClientApplicationManager.getClientFromRequest(request);

            Map<Integer, AccessPermission> imageMap = HashMap.newHashMap(pageDocs.size());
            // One map per privilege, so that IIIF builders and PhysicalElement seeding can rely
            // on a single prefetch for every per-page privilege.
            Map<Integer, AccessPermission> thumbnailMap = HashMap.newHashMap(pageDocs.size());
            Map<Integer, AccessPermission> zoomMap = HashMap.newHashMap(pageDocs.size());
            Map<Integer, AccessPermission> downloadMap = HashMap.newHashMap(pageDocs.size());
            Map<Integer, AccessPermission> fulltextMap = HashMap.newHashMap(pageDocs.size());
            Map<Integer, AccessPermission> pdfMap = HashMap.newHashMap(pageDocs.size());

            for (SolrDocument doc : pageDocs) {
                Object orderObj = doc.getFieldValue(SolrConstants.ORDER);
                if (orderObj == null) {
                    continue;
                }
                int order = ((Number) orderObj).intValue();

                Collection<Object> acValues = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
                Set<String> accessConditions = acValues != null
                        ? acValues.stream().map(Object::toString).collect(Collectors.toSet())
                        : Collections.emptySet();

                // Evaluate all six privilege types against this page's access conditions; all
                // checks reuse the shared licenseTypes/user/IP/client resolved above – no
                // additional Solr/DAO calls are issued here.
                imageMap.put(order, checkAccessPermission(licenseTypes, accessConditions,
                        IPrivilegeHolder.PRIV_VIEW_IMAGES, user, ipAddress, client, query));
                thumbnailMap.put(order, checkAccessPermission(licenseTypes, accessConditions,
                        IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, user, ipAddress, client, query));
                zoomMap.put(order, checkAccessPermission(licenseTypes, accessConditions,
                        IPrivilegeHolder.PRIV_ZOOM_IMAGES, user, ipAddress, client, query));
                downloadMap.put(order, checkAccessPermission(licenseTypes, accessConditions,
                        IPrivilegeHolder.PRIV_DOWNLOAD_IMAGES, user, ipAddress, client, query));
                fulltextMap.put(order, checkAccessPermission(licenseTypes, accessConditions,
                        IPrivilegeHolder.PRIV_VIEW_FULLTEXT, user, ipAddress, client, query));
                pdfMap.put(order, checkAccessPermission(licenseTypes, accessConditions,
                        IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF, user, ipAddress, client, query));
            }

            return new PagePermissions(imageMap, thumbnailMap, zoomMap, downloadMap, fulltextMap, pdfMap);

        } catch (PresentationException | IndexUnreachableException | DAOException e) {
            logger.warn("Failed to prefetch page permissions for PI '{}': {}", pi, e.getMessage());
            return PagePermissions.EMPTY;
        }
    }

    /**
     * Fetches the list of filenames accessible to the current user for a given record and Solr filename field, using a single batch Solr query.
     * Permissions are evaluated in memory — no further Solr queries are issued per file.
     *
     * <p>
     * Steps:
     * <ol>
     * <li>One Solr query: {@code +PI_TOPSTRUCT:pi +DOCTYPE:PAGE +filenameField:[* TO *]}</li>
     * <li>One cache read: {@code getRecordLicenseTypes()}</li>
     * <li>One user + IP resolution from {@code request}</li>
     * <li>In-memory evaluation of {@code privilegeType} per page document</li>
     * </ol>
     *
     * <p>
     * Only bare filenames are returned (e.g. {@code 00000001.xml}), not full Solr paths (e.g. {@code alto/PI/00000001.xml}). Results are ordered by
     * page {@code ORDER}.
     *
     * @param pi persistent identifier of the record; blank input returns an empty list immediately
     * @param filenameField Solr field to query, e.g. {@code SolrConstants.FILENAME_ALTO}
     * @param privilegeType privilege to check, e.g. {@code IPrivilegeHolder.PRIV_VIEW_FULLTEXT}
     * @param request HTTP servlet request for user and IP resolution; {@code null} = anonymous
     * @return ordered list of accessible bare filenames; empty list on any error (fail-safe)
     * @should return empty list for blank pi
     * @should return empty list for null pi
     * @should return filenames for open access record
     * @should return empty list for record with no files indexed
     * @should return bare filenames not full paths
     * @should work for fulltext field
     * @should return empty list for restricted record anonymous
     */
    public static List<String> fetchAccessibleFileNames(String pi, String filenameField,
            String privilegeType, HttpServletRequest request) {
        if (StringUtils.isBlank(pi)) {
            return Collections.emptyList();
        }

        // Single Solr query for all pages that have a value in filenameField
        String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi
                + " +" + SolrConstants.DOCTYPE + ":" + DocType.PAGE
                + " +" + filenameField + ":[* TO *]";

        // Separate query for permission evaluation — omits the filename-field filter so that
        // moving-wall licence types are evaluated against the full page set, consistent with
        // the approach used in fetchPagePermissions.
        String permissionQuery = "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi
                + " +" + SolrConstants.DOCTYPE + ":" + DocType.PAGE;
        try {
            SolrDocumentList docs = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                    .search(query, IndexAccess.MAX_HITS, null,
                            Arrays.asList(filenameField, SolrConstants.ACCESSCONDITION,
                                    SolrConstants.ORDER));
            if (docs == null || docs.isEmpty()) {
                return Collections.emptyList();
            }

            // Resolve shared context once — reused for every page to avoid repeated lookups
            List<LicenseType> licenseTypes = DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes();
            User user = retrieveUserFromContext(request != null ? request.getSession(false) : null);
            String ipAddress = NetTools.getIpAddress(request);
            Optional<ClientApplication> client = ClientApplicationManager.getClientFromRequest(request);

            // Sort by ORDER to preserve canonical reading order; docs without ORDER are excluded
            // (consistent with fetchPagePermissions which skips null-ORDER documents)
            docs.sort((a, b) -> {
                Object ao = a.getFieldValue(SolrConstants.ORDER);
                Object bo = b.getFieldValue(SolrConstants.ORDER);
                if (ao == null && bo == null) {
                    return 0;
                }
                if (ao == null) {
                    return 1; // null sorts last, to be skipped
                }
                if (bo == null) {
                    return -1;
                }
                return Integer.compare(((Number) ao).intValue(), ((Number) bo).intValue());
            });

            List<String> result = new ArrayList<>();
            for (SolrDocument doc : docs) {
                if (doc.getFieldValue(SolrConstants.ORDER) == null) {
                    continue;
                }
                Object rawValue = doc.getFieldValue(filenameField);
                if (rawValue == null) {
                    continue;
                }
                // Strip any leading path component (e.g. "alto/PI/00000001.xml" → "00000001.xml")
                String bareFilename = FilenameUtils.getName(rawValue.toString());

                Collection<Object> acValues = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
                Set<String> accessConditions = acValues != null
                        ? acValues.stream().map(Object::toString).collect(Collectors.toSet())
                        : Collections.emptySet();

                // checkAccessPermission is a pure in-memory evaluation — no further Solr call.
                // permissionQuery (page-scoped, without filename-field filter) is used for
                // moving-wall licence-type evaluation, consistent with fetchPagePermissions.
                AccessPermission access = checkAccessPermission(licenseTypes, accessConditions,
                        privilegeType, user, ipAddress, client, permissionQuery);
                if (access.isGranted()) {
                    result.add(bareFilename);
                }
            }
            return result;

        } catch (PresentationException | IndexUnreachableException | DAOException e) {
            logger.warn("Failed to fetch accessible file names for PI '{}', field '{}': {}",
                    pi, filenameField, e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Builds the query for the PAGE document with the given page order. ANNOTATION documents carry PI_TOPSTRUCT and ORDER as well, so the doctype
     * restriction is required.
     *
     * @param pi identifier of the record
     * @param pageOrder order property of the page
     * @return Solr query for the page document
     * @should restrict to page documents
     */
    static String getPageQuery(String pi, int pageOrder) {
        return "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi + " +" + SolrConstants.ORDER + ":" + pageOrder + " +" + SolrConstants.DOCTYPE + ":"
                + DocType.PAGE.name();
    }

    /**
     * Checks whether a PDF (or EPUB) of the given record or structure element may be delivered with regard to the access conditions of the contained
     * pages. Such a PDF contains every page of the structure element and its descendants, and pages can be more restricted than the structure element
     * itself (e.g. pages containing a restricted area or chapter). The access conditions of the structure element itself are not checked here.
     *
     * @param pi persistent identifier of the record
     * @param logId LOGID of the structure element; blank or "-" for the entire record
     * @param request HTTP servlet request providing session and IP address (may be null)
     * @return true if {@link IPrivilegeHolder#PRIV_DOWNLOAD_PDF} is granted for all pages of the record or structure element; false otherwise
     * @should return true for open access record
     * @should return false for blank pi
     * @should return true for known logId of open access record
     * @should return false for unknown logId
     */
    public static boolean isAllPagesGrantedForPdf(String pi, String logId, HttpServletRequest request) {
        StructurePagePermissions permissions = getStructurePagePermissions(pi, IPrivilegeHolder.PRIV_DOWNLOAD_PDF, request);
        // An unknown LOGID must not pass just because it is not in the denied set
        return isKnownLogId(permissions.knownLogIds(), logId) && isAllPagesGranted(permissions.deniedLogIds(), logId);
    }

    /**
     * @param knownLogIds LOGIDs of all structure elements of a record (empty if the record has no pages)
     * @param logId LOGID of the structure element; blank or "-" for the entire record
     * @return true if logId refers to the entire record, or the record has no pages, or logId is contained in knownLogIds; false otherwise
     * @should return true for entire record
     * @should return true if no logIds known
     * @should return true for known logId
     * @should return false for unknown logId
     */
    static boolean isKnownLogId(Set<String> knownLogIds, String logId) {
        if (StringUtils.isBlank(logId) || "-".equals(logId) || knownLogIds.isEmpty()) {
            return true;
        }

        return knownLogIds.contains(logId);
    }

    /**
     * @param logIdsWithDeniedPages result of {@link #getLogIdsWithDeniedPages(String, String, HttpServletRequest)}
     * @param logId LOGID of the structure element; blank or "-" for the entire record
     * @return true if the record or structure element contains no denied pages; false otherwise
     * @should return true if no page is denied
     * @should return false for record if any page is denied
     * @should return false for structure element containing denied page
     * @should return true for structure element not containing denied page
     * @should return false if permissions could not be determined
     */
    public static boolean isAllPagesGranted(Set<String> logIdsWithDeniedPages, String logId) {
        if (logIdsWithDeniedPages.contains(LOGID_ALL_PAGES_DENIED)) {
            return false;
        }
        if (StringUtils.isBlank(logId) || "-".equals(logId)) {
            // Every denied page also marks the top structure element, so any entry means the record contains a denied page
            return logIdsWithDeniedPages.isEmpty();
        }

        return !logIdsWithDeniedPages.contains(logId);
    }

    /**
     * Determines the LOGIDs of all structure elements of the given record that contain at least one page for which the given privilege is not
     * granted. A page is mapped to its owning (lowest) structure element via IDDOC_OWNER and from there to all ancestors via IDDOC_PARENT. Structure
     * elements that are only mapped to an area (mets:area) of a page contain that page's image as well; they are found via the SHAPE metadata
     * documents, which carry the owning structure element and the page ORDER. The result is cached in the user session.
     *
     * @param pi persistent identifier of the record
     * @param privilegeName access privilege name to verify for each page
     * @param request HTTP servlet request providing session and IP address (may be null)
     * @return Set of LOGIDs; contains {@link #LOGID_ALL_PAGES_DENIED} if the page permissions could not be determined
     */
    public static Set<String> getLogIdsWithDeniedPages(String pi, String privilegeName, HttpServletRequest request) {
        return getStructurePagePermissions(pi, privilegeName, request).deniedLogIds();
    }

    /**
     * Determines the LOGIDs of all structure elements of the given record, and the LOGIDs of those that contain at least one page for which the given
     * privilege is not granted (see {@link #getLogIdsWithDeniedPages(String, String, HttpServletRequest)}). The result is cached in the user session.
     *
     * @param pi persistent identifier of the record
     * @param privilegeName access privilege name to verify for each page
     * @param request HTTP servlet request providing session and IP address (may be null)
     * @return {@link StructurePagePermissions}; its denied LOGIDs contain {@link #LOGID_ALL_PAGES_DENIED} if the page permissions could not be
     *         determined
     */
    static StructurePagePermissions getStructurePagePermissions(String pi, String privilegeName, HttpServletRequest request) {
        if (StringUtils.isBlank(pi)) {
            return StructurePagePermissions.ALL_DENIED;
        }

        String attributeName = IPrivilegeHolder.PREFIX_PRIV + "PAGES_" + privilegeName + "_" + pi;
        HttpSession session = request != null ? request.getSession(false) : null;
        if (getSessionPermission(attributeName, session) instanceof StructurePagePermissions cached) {
            return cached;
        }

        StructurePagePermissions ret;
        String pageQuery = "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi + " +" + SolrConstants.DOCTYPE + ":" + DocType.PAGE;
        try {
            SolrDocumentList pageDocs = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                    .search(pageQuery, IndexAccess.MAX_HITS, null,
                            Arrays.asList(SolrConstants.IDDOC_OWNER, SolrConstants.ACCESSCONDITION, SolrConstants.ORDER));
            if (pageDocs == null || pageDocs.isEmpty()) {
                ret = new StructurePagePermissions(new HashSet<>(), new HashSet<>());
            } else {
                SolrDocumentList docstructDocs = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                        .search("+" + SolrConstants.PI_TOPSTRUCT + ":" + pi + " +" + SolrConstants.DOCTYPE + ":" + DocType.DOCSTRCT,
                                IndexAccess.MAX_HITS, null, Arrays.asList(SolrConstants.IDDOC, SolrConstants.IDDOC_PARENT, SolrConstants.LOGID));

                // Evaluate each distinct combination of access conditions only once
                List<LicenseType> licenseTypes = DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes();
                User user = retrieveUserFromContext(session);
                String ipAddress = NetTools.getIpAddress(request);
                Optional<ClientApplication> client = ClientApplicationManager.getClientFromRequest(request);
                Map<Set<String>, Boolean> grantedMap = new HashMap<>();
                for (SolrDocument pageDoc : pageDocs) {
                    Set<String> accessConditions = getAccessConditions(pageDoc);
                    if (!grantedMap.containsKey(accessConditions)) {
                        grantedMap.put(accessConditions,
                                checkAccessPermission(licenseTypes, accessConditions, privilegeName, user, ipAddress, client, pageQuery).isGranted());
                    }
                }
                // Areas only matter if they lie on a denied page, so only load them in that case
                List<SolrDocument> shapeDocs = Collections.emptyList();
                if (grantedMap.containsValue(false)) {
                    shapeDocs = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                            .search("+" + SolrConstants.PI_TOPSTRUCT + ":" + pi + " +" + SolrConstants.DOCTYPE + ":" + DocType.METADATA + " +"
                                    + SolrConstants.METADATATYPE + ":" + MetadataGroupType.SHAPE, IndexAccess.MAX_HITS, null,
                                    Arrays.asList(SolrConstants.IDDOC_OWNER, SolrConstants.ORDER));
                }
                Set<String> knownLogIds = new HashSet<>();
                for (SolrDocument doc : docstructDocs) {
                    String docLogId = SolrTools.getSingleFieldStringValue(doc, SolrConstants.LOGID);
                    if (docLogId != null) {
                        knownLogIds.add(docLogId);
                    }
                }
                ret = new StructurePagePermissions(knownLogIds,
                        collectLogIdsWithDeniedPages(pageDocs, docstructDocs, shapeDocs, c -> Boolean.TRUE.equals(grantedMap.get(c))));
            }
        } catch (PresentationException | IndexUnreachableException | DAOException e) {
            logger.error("Failed to check page access conditions for PI '{}', denying access: {}", pi, e.getMessage());
            // Do not cache, so that the next request tries again
            return StructurePagePermissions.ALL_DENIED;
        }

        addSessionPermission(attributeName, ret, session);
        return ret;
    }

    /**
     * Collects the LOGIDs of all structure elements that own a denied page or an area on a denied page, either directly or via a descendant.
     *
     * @param pageDocs page documents with IDDOC_OWNER, ACCESSCONDITION and ORDER
     * @param docstructDocs structure element documents of the same record with IDDOC, IDDOC_PARENT and LOGID
     * @param shapeDocs SHAPE metadata documents of the same record with IDDOC_OWNER and ORDER (of the page containing the area)
     * @param granted returns true if the given set of access conditions is granted
     * @return Set of LOGIDs of structure elements containing denied pages
     * @should mark owner and all ancestors of denied page
     * @should not mark anything if all pages granted
     * @should mark top element for denied page without known owner
     * @should mark top element of volume for denied page without known owner
     * @should mark owner and all ancestors of area on denied page
     * @should not mark owner of area on granted page
     */
    static Set<String> collectLogIdsWithDeniedPages(List<SolrDocument> pageDocs, List<SolrDocument> docstructDocs, List<SolrDocument> shapeDocs,
            Predicate<Set<String>> granted) {
        Map<String, String> logIdMap = new HashMap<>();
        Map<String, String> parentMap = new HashMap<>();
        for (SolrDocument doc : docstructDocs) {
            String iddoc = SolrTools.getSingleFieldStringValue(doc, SolrConstants.IDDOC);
            if (iddoc == null) {
                continue;
            }
            logIdMap.put(iddoc, SolrTools.getSingleFieldStringValue(doc, SolrConstants.LOGID));
            String parentIddoc = SolrTools.getSingleFieldStringValue(doc, SolrConstants.IDDOC_PARENT);
            if (StringUtils.isNotEmpty(parentIddoc)) {
                parentMap.put(iddoc, parentIddoc);
            }
        }
        // Only parents within this record count: the top element of a volume refers to its anchor (a different record) via IDDOC_PARENT,
        // so a root is an element without a parent in this record rather than an element without IDDOC_PARENT
        parentMap.values().removeIf(parentIddoc -> !logIdMap.containsKey(parentIddoc));
        Set<String> rootIddocs = new HashSet<>(logIdMap.keySet());
        rootIddocs.removeAll(parentMap.keySet());

        // Owners of denied pages, plus owners of areas on denied pages (their PDF contains the image of the whole page)
        List<String> deniedOwnerIddocs = new ArrayList<>();
        Set<Integer> deniedOrders = new HashSet<>();
        for (SolrDocument pageDoc : pageDocs) {
            if (!granted.test(getAccessConditions(pageDoc))) {
                deniedOwnerIddocs.add(SolrTools.getSingleFieldStringValue(pageDoc, SolrConstants.IDDOC_OWNER));
                Integer order = SolrTools.getSingleFieldIntegerValue(pageDoc, SolrConstants.ORDER);
                if (order != null) {
                    deniedOrders.add(order);
                }
            }
        }
        for (SolrDocument shapeDoc : shapeDocs) {
            if (deniedOrders.contains(SolrTools.getSingleFieldIntegerValue(shapeDoc, SolrConstants.ORDER))) {
                deniedOwnerIddocs.add(SolrTools.getSingleFieldStringValue(shapeDoc, SolrConstants.IDDOC_OWNER));
            }
        }

        Set<String> ret = new HashSet<>();
        Set<String> markedIddocs = new HashSet<>();
        for (String ownerIddoc : deniedOwnerIddocs) {
            // Pages or areas without a known owner belong to the record as a whole
            Collection<String> startIddocs = ownerIddoc != null && logIdMap.containsKey(ownerIddoc) ? Collections.singleton(ownerIddoc) : rootIddocs;
            for (String startIddoc : startIddocs) {
                // Walk up to the top element; markedIddocs also guards against cycles
                String iddoc = startIddoc;
                while (iddoc != null && markedIddocs.add(iddoc)) {
                    String logId = logIdMap.get(iddoc);
                    if (logId != null) {
                        ret.add(logId);
                    }
                    iddoc = parentMap.get(iddoc);
                }
            }
        }

        return ret;
    }

    /**
     * @param doc Solr document
     * @return Set of ACCESSCONDITION values of the given doc; empty set if none
     */
    private static Set<String> getAccessConditions(SolrDocument doc) {
        Collection<Object> acValues = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
        return acValues != null ? acValues.stream().map(Object::toString).collect(Collectors.toSet()) : Collections.emptySet();
    }

    /**
     * Checks whether the client may access an image (by PI + file name).
     *
     * @param request Calling HttpServiceRequest.
     * @param page physical page element whose access conditions are checked
     * @param privilegeName access privilege name to verify
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionByIdentifierAndPageOrder(PhysicalElement page, String privilegeName,
            HttpServletRequest request) throws IndexUnreachableException, DAOException {
        if (page == null) {
            throw new IllegalArgumentException("page may not be null");
        }

        String query = getPageQuery(page.getPi(), page.getOrder());
        try {
            User user = retrieveUserFromContext(request != null ? request.getSession(false) : null);
            return checkAccessPermission(DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes(), page.getAccessConditions(),
                    privilegeName, user, NetTools.getIpAddress(request), ClientApplicationManager.getClientFromRequest(request), query);
        } catch (PresentationException e) {
            logger.debug(e.getMessage());
        }

        return AccessPermission.denied();

    }

    /**
     * Checks whether the client may access an image (by PI + file name).
     *
     * @param request Calling HttpServiceRequest.
     * @param pi identifier of the record
     * @param pageOrder order property of the page
     * @param privilegeName access privilege name to verify
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should check access conditions of page document
     * @should deny access if page not found
     */
    public static AccessPermission checkAccessPermissionByIdentifierAndPageOrder(String pi, Integer pageOrder, String privilegeName,
            HttpServletRequest request) throws IndexUnreachableException, DAOException {
        if (pageOrder == null) {
            throw new IllegalArgumentException("page order may not be null");
        }

        String query = getPageQuery(pi, pageOrder);

        try {
            User user = retrieveUserFromContext(request != null ? request.getSession(false) : null);

            SolrDocumentList results = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                    .search(query, 1, null, Collections.singletonList(SolrConstants.ACCESSCONDITION));
            if (results != null && !results.isEmpty()) {
                Collection<Object> acValues = results.getFirst().getFieldValues(SolrConstants.ACCESSCONDITION);
                Set<String> accessConditions = acValues != null
                        ? acValues.stream().map(Object::toString).collect(Collectors.toSet())
                        : Collections.emptySet();
                return checkAccessPermission(DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes(), accessConditions,
                        privilegeName, user, NetTools.getIpAddress(request), ClientApplicationManager.getClientFromRequest(request), query);
            }

        } catch (PresentationException e) {
            logger.debug(e.getMessage());
        }

        return AccessPermission.denied();

    }

    /**
     * Checks whether the current users has the given access permissions to the element with the given identifier and LOGID.
     *
     * @param identifier The PI to check.
     * @param logId The LOGID to check (optional).
     * @param privilegeName Particular privilege for which to check the permission.
     * @param request HTTP servlet request providing session and IP address
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws RecordNotFoundException if the record cannot be found in the index
     * @should escape identifier and logId in query
     * @should throw RecordNotFoundException if logId contains query syntax
     * @should deny access if more than one structure element matches
     */
    public static AccessPermission checkAccessPermissionByIdentifierAndLogId(String identifier, String logId, String privilegeName,
            HttpServletRequest request) throws IndexUnreachableException, DAOException, RecordNotFoundException {
        if (StringUtils.isEmpty(identifier)) {
            return AccessPermission.denied();
        }
        return checkAccessPermissionByIdentifierAndLogIdInContext(identifier, logId, privilegeName, AccessContext.of(request));
    }

    /**
     * Checks whether the user, client and IP address of the given access context have the given access permission to the element with the given
     * identifier and LOGID. The outcome is cached in the session of the context, under the same key as
     * {@link #checkAccessPermissionByIdentifierAndLogId(String, String, String, HttpServletRequest)}.
     *
     * @param identifier The PI to check.
     * @param logId The LOGID to check (optional).
     * @param privilegeName Particular privilege for which to check the permission.
     * @param context user, client, IP address and session on whose behalf the permission is checked
     * @return {@link AccessPermission}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if the license types cannot be loaded
     * @throws RecordNotFoundException if no element with the given identifier and LOGID exists
     * @should use user of context
     * @should throw RecordNotFoundException if record not found
     */
    public static AccessPermission checkAccessPermissionByIdentifierAndLogIdInContext(String identifier, String logId, String privilegeName,
            AccessContext context) throws IndexUnreachableException, DAOException, RecordNotFoundException {
        if (StringUtils.isEmpty(identifier)) {
            return AccessPermission.denied();
        }

        String attributeName = IPrivilegeHolder.PREFIX_PRIV + privilegeName + "_" + identifier + "_" + logId;
        if (getSessionPermission(attributeName, context.session()) instanceof AccessPermission cached) {
            return cached;
        }

        String query = buildAccessCheckQueryForIdentifierAndLogId(identifier, logId);
        // Fetch two rows so that an ambiguous LOGID can be detected
        int rows = StringUtils.isNotEmpty(logId) ? 2 : 1;
        try {
            SolrDocumentList results = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                    .search(query, rows, null, Collections.singletonList(SolrConstants.ACCESSCONDITION));
            if (results == null || results.isEmpty()) {
                throw new RecordNotFoundException(identifier);
            }
            if (results.size() > 1) {
                // A LOGID must identify exactly one structure element; never let an arbitrary match decide
                logger.warn("More than one structure element found for {}/{}, denying access.", StringTools.stripPatternBreakingChars(identifier),
                        StringTools.stripPatternBreakingChars(logId));
                return AccessPermission.denied();
            }

            AccessPermission ret = checkAccessPermission(DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes(),
                    getAccessConditions(results.get(0)), privilegeName, context.user(), context.ipAddress(), context.client(), query);
            addSessionPermission(attributeName, ret, context.session());
            return ret;
        } catch (PresentationException e) {
            logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
            return AccessPermission.denied();
        }
    }

    /**
     * Builds the query for {@link #checkAccessPermissionByIdentifierAndLogId(String, String, String, HttpServletRequest)}. Both values are escaped,
     * so that neither can change the structure of the query.
     *
     * @param identifier record identifier
     * @param logId LOGID of the structure element (optional)
     * @return Solr query matching the structure element with the given LOGID, or the top document if logId is empty
     */
    static String buildAccessCheckQueryForIdentifierAndLogId(String identifier, String logId) {
        if (StringUtils.isNotEmpty(logId)) {
            // Sub-docstruct
            return new StringBuilder("+").append(SolrConstants.PI_TOPSTRUCT)
                    .append(':')
                    .append(ClientUtils.escapeQueryChars(identifier))
                    .append(" +")
                    .append(SolrConstants.LOGID)
                    .append(':')
                    .append(ClientUtils.escapeQueryChars(logId))
                    .append(" +")
                    .append(SolrConstants.DOCTYPE)
                    .append(":(")
                    .append(DocType.DOCSTRCT.name())
                    .append(' ')
                    .append(DocType.ARCHIVE)
                    .append(')')
                    .toString();
        }

        // Top document
        return new StringBuilder("+").append(SolrConstants.PI).append(':').append(ClientUtils.escapeQueryChars(identifier)).toString();
    }

    /**
     *
     * @param doc Solr document whose access conditions are checked
     * @param originalQuery original Solr query used to retrieve the document
     * @param privilegeName access privilege name to verify
     * @param request HTTP servlet request providing session and IP address
     * @return {@link AccessPermission}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    public static AccessPermission checkAccessPermissionBySolrDoc(SolrDocument doc, String originalQuery, String privilegeName,
            HttpServletRequest request) throws IndexUnreachableException, DAOException {
        // logger.trace("checkAccessPermissionBySolrDoc({}, {})", originalQuery, privilegeName); //NOSONAR Debug
        if (doc == null) {
            return AccessPermission.denied();
        }

        try {
            Set<String> requiredAccessConditions = new HashSet<>();

            Collection<Object> fieldsAccessConddition = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
            if (fieldsAccessConddition != null) {
                for (Object accessCondition : fieldsAccessConddition) {
                    requiredAccessConditions.add((String) accessCondition);
                    // logger.trace("{}", accessCondition.toString()); //NOSONAR Debug
                }
            }

            User user = retrieveUserFromContext(request != null ? request.getSession(false) : null);
            return checkAccessPermission(DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes(), requiredAccessConditions,
                    privilegeName, user, NetTools.getIpAddress(request), ClientApplicationManager.getClientFromRequest(request), originalQuery);
        } catch (PresentationException e) {
            logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
        }

        return AccessPermission.denied();
    }

    /**
     * Checks whether the current users has the given access permissions each element of the record with the given identifier.
     *
     * @param identifier persistent identifier of the record
     * @param privilegeName access privilege name to verify
     * @param request HTTP servlet request providing session and IP address
     * @return Map with true/false for each LOGID
     * @should fill map completely
     * @should return empty map when identifier is blank
     * @should return empty map when identifier is null
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static Map<String, AccessPermission> checkAccessPermissionByIdentiferForAllLogids(String identifier, String privilegeName,
            HttpServletRequest request) throws IndexUnreachableException, DAOException {
        // Delegate to the batch method with a single-privilege set; returns either the resolved submap
        // or an empty map (never null) to preserve the legacy contract.
        Map<String, Map<String, AccessPermission>> result = checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(
                identifier, Collections.singleton(privilegeName), request);
        return result.getOrDefault(privilegeName, new HashMap<>());
    }

    /**
     * Checks whether the current user has the given access permissions for every LOGID of the record with the given identifier, evaluating multiple
     * privileges in a single Solr roundtrip.
     *
     * <p>
     * The Solr index is queried <strong>once</strong> for all DOCSTRCT documents of the given identifier; the returned access conditions are then
     * evaluated in-memory for each requested privilege. Per-privilege results are stored in the session cache using the same key scheme as
     * {@link #checkAccessPermissionByIdentiferForAllLogids(String, String, HttpServletRequest)}, so subsequent calls (single or batched) for any of
     * the privileges hit the cache.
     *
     * @param identifier persistent identifier of the record
     * @param privilegeNames set of access privilege names to verify; an empty or null set returns an empty map
     * @param request HTTP servlet request providing session and IP address (may be null)
     * @return Map keyed by privilege name; each value is a Map keyed by LOGID with the resolved permission
     * @should return empty map when privileges set is null
     * @should return empty map when privileges set is empty
     * @should return empty submap for each privilege when identifier is blank
     * @should return same result as single-privilege call for each privilege
     * @should handle three or more privileges in one batch
     * @should populate session cache per privilege so subsequent calls hit cache
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    public static Map<String, Map<String, AccessPermission>> checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(
            String identifier, Set<String> privilegeNames, HttpServletRequest request)
            throws IndexUnreachableException, DAOException {
        if (privilegeNames == null || privilegeNames.isEmpty()) {
            return new HashMap<>();
        }
        // Blank identifiers are filtered out by the cross-PI method (they pollute cache keys and break
        // the terms-query parser). Reproduce the Phase-B contract: return one empty submap per privilege.
        if (StringUtils.isBlank(identifier)) {
            Map<String, Map<String, AccessPermission>> empty = new HashMap<>();
            for (String privilege : privilegeNames) {
                empty.put(privilege, new HashMap<>());
            }
            return empty;
        }
        // Delegate to cross-PI method with a singleton identifier set; preserves Phase B contract.
        Map<String, Map<String, Map<String, AccessPermission>>> batch =
                checkAccessPermissionsForPisAndPrivileges(Collections.singleton(identifier), privilegeNames, request);
        return batch.getOrDefault(identifier, new HashMap<>());
    }

    /**
     * Checks access permissions for a set of identifiers and a set of privileges in one Solr roundtrip.
     *
     * <p>
     * Issues a single Solr query (or a chunked sequence for large identifier sets) using the <code>terms</code> query parser to fetch access
     * conditions for all docstructs of all given identifiers, then evaluates each requested privilege in-memory per identifier. Per-identifier
     * per-privilege results are stored in the session cache under the same key scheme as the legacy single-PI methods.
     *
     * <p>
     * <strong>Moving-Wall semantics:</strong> the inner <code>checkAccessPermission</code> receives a per-identifier query string of the form
     * <code>+PI_TOPSTRUCT:"&lt;id&gt;" +DOCTYPE:DOCSTRCT</code>, reconstructed inside the doc loop, so that
     * <code>LicenseType.isRestrictionsExpired</code> sees the same cache key as the legacy single-PI methods would have produced. The cross-PI
     * <code>terms</code> string is used only for the outer Solr fetch.
     *
     * @param identifiers persistent identifiers of records; null or empty returns an empty map
     * @param privilegeNames access privilege names to verify; null or empty returns an empty map
     * @param request HTTP servlet request providing session and IP address (may be null)
     * @return Map keyed by identifier; each value is a Map keyed by privilege name; each inner Map keyed by LOGID
     * @should return empty map when identifiers is null
     * @should return empty map when identifiers is empty
     * @should return empty map when privileges is null
     * @should return empty map when privileges is empty
     * @should return same result as per-identifier batch call
     * @should return same result as Phase B method for singleton identifier
     * @should populate session cache per identifier and privilege
     * @should hit session cache on subsequent call without additional Solr roundtrip
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Map<String, Map<String, AccessPermission>>> checkAccessPermissionsForPisAndPrivileges(
            Set<String> identifiers, Set<String> privilegeNames, HttpServletRequest request)
            throws IndexUnreachableException, DAOException {
        if (identifiers == null || identifiers.isEmpty() || privilegeNames == null || privilegeNames.isEmpty()) {
            return new HashMap<>();
        }
        // Filter out null/blank identifiers up-front. Avoids polluting cache keys (`_PRIV_<priv>_null`),
        // breaking the terms parser argument list, and causing behavior drift vs. the legacy methods which
        // skipped Solr entirely for empty identifiers.
        Set<String> validIdentifiers = new HashSet<>();
        for (String id : identifiers) {
            if (StringUtils.isNotBlank(id)) {
                validIdentifiers.add(id);
            }
        }
        if (validIdentifiers.isEmpty()) {
            return new HashMap<>();
        }
        logger.trace("checkAccessPermissionsForPisAndPrivileges({} ids, {} privs)", validIdentifiers.size(), privilegeNames.size());
        HttpSession session = request != null ? request.getSession(false) : null;

        // Step 1: session-cache lookup per (identifier, privilege)
        Map<String, Map<String, Map<String, AccessPermission>>> ret = new HashMap<>();
        Map<String, Set<String>> uncachedPerIdentifier = new HashMap<>();
        for (String identifier : validIdentifiers) {
            Map<String, Map<String, AccessPermission>> perPrivResult = new HashMap<>();
            for (String privilege : privilegeNames) {
                String attributeName = IPrivilegeHolder.PREFIX_PRIV + privilege + "_" + identifier;
                Map<String, AccessPermission> cached = (Map<String, AccessPermission>) getSessionPermission(attributeName, session);
                if (cached != null) {
                    perPrivResult.put(privilege, cached);
                } else {
                    uncachedPerIdentifier.computeIfAbsent(identifier, k -> new HashSet<>()).add(privilege);
                }
            }
            ret.put(identifier, perPrivResult);
        }
        if (uncachedPerIdentifier.isEmpty()) {
            return ret;
        }

        // Step 2: pre-initialize empty submaps for every uncached (id, priv) so the contract holds even if Solr returns nothing
        for (Map.Entry<String, Set<String>> entry : uncachedPerIdentifier.entrySet()) {
            for (String privilege : entry.getValue()) {
                ret.get(entry.getKey()).put(privilege, new HashMap<>());
            }
        }

        // Step 3: chunked Solr fetches via terms parser. Chunked at PERMISSION_BATCH_CHUNK_SIZE to bypass any
        // per-shard or HTTP limits on large terms-parser argument lists.
        List<String> uncachedIdentifiers = new ArrayList<>(uncachedPerIdentifier.keySet());
        List<LicenseType> nonOpenAccessLicenseTypes = DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes();
        User user = retrieveUserFromContext(session);
        for (int from = 0; from < uncachedIdentifiers.size(); from += PERMISSION_BATCH_CHUNK_SIZE) {
            int to = Math.min(from + PERMISSION_BATCH_CHUNK_SIZE, uncachedIdentifiers.size());
            List<String> chunk = uncachedIdentifiers.subList(from, to);
            String fetchQuery = buildTermsPermissionQuery(chunk);
            try {
                logger.trace(fetchQuery); //NOSONAR Debug
                SolrDocumentList results = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                        .search(fetchQuery, IndexAccess.MAX_HITS, null,
                                Arrays.asList(SolrConstants.LOGID, SolrConstants.ACCESSCONDITION, SolrConstants.PI_TOPSTRUCT));
                if (results == null) {
                    continue;
                }
                for (SolrDocument doc : results) {
                    String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
                    if (pi == null) {
                        continue;
                    }
                    Set<String> uncachedForThisPi = uncachedPerIdentifier.get(pi);
                    if (uncachedForThisPi == null) {
                        continue;
                    }
                    String logid = (String) doc.getFieldValue(SolrConstants.LOGID);
                    if (logid == null) {
                        continue;
                    }
                    Set<String> requiredAccessConditions = new HashSet<>();
                    Collection<Object> fieldsAccessCondition = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
                    if (fieldsAccessCondition != null) {
                        for (Object accessCondition : fieldsAccessCondition) {
                            requiredAccessConditions.add((String) accessCondition);
                        }
                    }
                    // INVARIANT (Risk #1, Moving-Wall): the `query` parameter passed to checkAccessPermission MUST be
                    // the per-identifier legacy format produced by buildSinglePiPermissionQuery. LicenseType uses it
                    // as a Map cache key in restrictionsExpired; the moving-wall hit-count check builds a Solr query
                    // around it. Passing the cross-PI terms string here would break per-volume embargo evaluation —
                    // see spec section 2 step 10 and the buildSinglePiPermissionQuery_shouldProduceLegacy... test.
                    String perIdentifierQuery = buildSinglePiPermissionQuery(pi);
                    String remoteAddress = NetTools.getIpAddress(request);
                    Optional<ClientApplication> client = ClientApplicationManager.getClientFromRequest(request);
                    for (String privilege : uncachedForThisPi) {
                        ret.get(pi)
                                .get(privilege)
                                .put(logid, checkAccessPermission(nonOpenAccessLicenseTypes, requiredAccessConditions,
                                        privilege, user, remoteAddress, client, perIdentifierQuery));
                    }
                }
            } catch (PresentationException e) {
                logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
            }
        }

        // Step 4: write per-(identifier, privilege) entries to session cache
        for (Map.Entry<String, Set<String>> entry : uncachedPerIdentifier.entrySet()) {
            for (String privilege : entry.getValue()) {
                String attributeName = IPrivilegeHolder.PREFIX_PRIV + privilege + "_" + entry.getKey();
                addSessionPermission(attributeName, ret.get(entry.getKey()).get(privilege), session);
            }
        }

        return ret;
    }

    /**
     * Builds the Solr fetch query using the terms query parser for a chunk of identifiers. Comma-separated values; PI_TOPSTRUCT values do not contain
     * commas, so no escaping needed. Caller must guarantee a non-empty {@code identifiers} collection — an empty terms list would yield a
     * syntactically invalid Solr query.
     */
    private static String buildTermsPermissionQuery(Collection<String> identifiers) {
        return new StringBuilder()
                .append("+{!terms f=")
                .append(SolrConstants.PI_TOPSTRUCT)
                .append('}')
                .append(String.join(",", identifiers))
                .append(" +")
                .append(SolrConstants.DOCTYPE)
                .append(':')
                .append(DocType.DOCSTRCT.name())
                .toString();
    }

    /**
     * Builds the legacy per-identifier query string used as the cache key for LicenseType.isRestrictionsExpired and as the basis for moving-wall
     * hit-count checks. Format must match the legacy single-PI methods byte-for-byte. Package-private so tests can verify the format directly.
     */
    static String buildSinglePiPermissionQuery(String identifier) {
        return new StringBuilder().append('+')
                .append(SolrConstants.PI_TOPSTRUCT)
                .append(":\"")
                .append(identifier)
                .append("\" +")
                .append(SolrConstants.DOCTYPE)
                .append(':')
                .append(DocType.DOCSTRCT.name())
                .toString();
    }

    /**
     * Checks if the record with the given identifier should allow access to the given request.
     *
     * @param identifier The PI of the work to check
     * @param request The HttpRequest which may provide a {@link jakarta.servlet.http.HttpSession} to store the access map
     * @return {@link AccessPermission}; denied if no permission could be determined
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should return denied permission if identifier empty
     */
    public static AccessPermission checkContentFileAccessPermission(String identifier, HttpServletRequest request)
            throws IndexUnreachableException, DAOException {
        // logger.trace("checkContentFileAccessPermission: {}", identifier); //NOSONAR Debug
        HttpSession session = request != null ? request.getSession(false) : null;
        String attributeName = IPrivilegeHolder.PREFIX_PRIV + IPrivilegeHolder.PRIV_DOWNLOAD_ORIGINAL_CONTENT + "_" + identifier;
        AccessPermission ret = (AccessPermission) getSessionPermission(attributeName, session);
        if (ret != null) {
            // logger.trace("Permission for '{}' already in session: {}", attributeName, ret.isGranted()); //NOSONAR Debug
            return ret;
        }

        if (StringUtils.isNotEmpty(identifier)) {
            try {
                Set<String> requiredAccessConditions = new HashSet<>();
                String query = "+" + SolrConstants.PI + ":" + identifier;
                SolrDocumentList results = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                        .search(query, 1, null, Arrays.asList(SolrConstants.ACCESSCONDITION));
                if (results != null) {
                    for (SolrDocument doc : results) {
                        Collection<Object> fieldsAccessConddition = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
                        if (fieldsAccessConddition != null) {
                            for (Object accessCondition : fieldsAccessConddition) {
                                requiredAccessConditions.add((String) accessCondition);
                                // logger.debug(accessCondition.toString()); //NOSONAR Debug
                            }
                        }
                    }
                }

                ret = checkAccessPermission(requiredAccessConditions, IPrivilegeHolder.PRIV_DOWNLOAD_ORIGINAL_CONTENT, query, request);
                logger.trace("Permission found for '{}': {}", identifier, ret.isGranted());

            } catch (PresentationException e) {
                logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
            }
        }

        // Fail closed if no permission could be determined (blank identifier or PresentationException while querying Solr). Callers
        // dereference the result directly, so returning null here caused a NullPointerException. The denial is deliberately not
        // written to the session, since a transient Solr failure must not deny access for the rest of the session.
        if (ret == null) {
            return AccessPermission.denied();
        }

        // Add permission check outcome to user session
        addSessionPermission(attributeName, ret, session);

        //return only the access status for the relevant files
        return ret;
    }

    /**
     * Checks whether the client may access an image (by image URN).
     *
     * @param imageUrn Image URN.
     * @param request Calling HttpServiceRequest.
     * @param privilegeName access privilege name to verify
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionByImageUrn(String imageUrn, String privilegeName, HttpServletRequest request)
            throws IndexUnreachableException, DAOException {
        logger.trace("checkAccessPermissionByImageUrn({}, {}, {}, {})", imageUrn, privilegeName,
                request != null ? request.getAttributeNames() : "null"); //NOSONAR Debug
        if (StringUtils.isEmpty(imageUrn)) {
            return AccessPermission.denied();
        }

        String query = new StringBuilder()
                .append('+')
                .append(SolrConstants.IMAGEURN)
                .append(':')
                .append(imageUrn.replace(":", "\\:"))
                .toString();
        try {
            Set<String> requiredAccessConditions = new HashSet<>();
            SolrDocumentList hits = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                    .search(query, 1, null, Arrays.asList(SolrConstants.ACCESSCONDITION, SolrConstants.PI_TOPSTRUCT));
            for (SolrDocument doc : hits) {
                Collection<Object> fieldsAccessConddition = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
                if (fieldsAccessConddition != null) {
                    for (Object accessCondition : fieldsAccessConddition) {
                        requiredAccessConditions.add((String) accessCondition);
                        // logger.debug((String) accessCondition); //NOSONAR Debug
                    }
                }
            }

            User user = retrieveUserFromContext(request != null ? request.getSession(false) : null);
            return checkAccessPermission(DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes(), requiredAccessConditions,
                    privilegeName, user, NetTools.getIpAddress(request), ClientApplicationManager.getClientFromRequest(request), query);
        } catch (PresentationException e) {
            logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
            return AccessPermission.denied();
        }
    }

    /**
     * checkAccessPermission.
     *
     * @param requiredAccessConditions set of access condition names to satisfy
     * @param privilegeName access privilege name to verify
     * @param query Solr query describing the resource in question
     * @param request HTTP servlet request providing session and IP address
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should return true if required access conditions empty
     * @should return true if ip range allows access
     * @should return true if required access conditions contain only open access
     * @should return true if all license types allow privilege by default
     * @should return false if not all license types allow privilege by default
     * @should return true if ip range allows access to all conditions
     * @should not return true if no ip range matches
     */
    public static AccessPermission checkAccessPermission(Set<String> requiredAccessConditions, String privilegeName, String query,
            HttpServletRequest request) throws IndexUnreachableException, PresentationException, DAOException {
        User user = retrieveUserFromContext(request != null ? request.getSession(false) : null);
        List<LicenseType> licenseTypes = DataManager.getInstance().getLicenseTypeCache().getRecordLicenseTypes();
        return checkAccessPermission(licenseTypes, requiredAccessConditions, privilegeName, user,
                NetTools.getIpAddress(request), ClientApplicationManager.getClientFromRequest(request), query);
    }

    /**
     * Checks access permission for the given image and puts the permission status into the corresponding session map.
     *
     * @param session HTTP session for caching permission results
     * @param pi persistent identifier of the record
     * @param contentFileName name of the image file to check
     * @param ipAddress client IP address
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionForImage(HttpSession session, String pi, String contentFileName, String ipAddress)
            throws IndexUnreachableException, DAOException {
        // logger.trace("checkAccessPermissionForImage: {}/{}", pi, contentFileName); //NOSONAR Debug
        return checkAccessPermissionForImage(session, pi, contentFileName, ipAddress, null);
    }

    /**
     * Checks access permission for the given image and puts the permission status into the corresponding session map.
     *
     * @param session HTTP session for caching permission results
     * @param pi persistent identifier of the record
     * @param contentFileName name of the image file to check
     * @param ipAddress client IP address
     * @param user the user requesting permission. If null, it is fetchted from the jsf context if it exists
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionForImage(HttpSession session, String pi, String contentFileName, String ipAddress, User user)
            throws IndexUnreachableException, DAOException {
        // logger.trace("checkAccessPermissionForImage: {}/{}", pi, contentFileName); //NOSONAR Debug
        return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName, IPrivilegeHolder.PRIV_VIEW_IMAGES, ipAddress,
                user);
    }

    /**
     * Checks access permission for the given thumbnail and puts the permission status into the corresponding session map.
     *
     * @param session HTTP session for caching permission results
     * @param pi persistent identifier of the record
     * @param contentFileName name of the thumbnail file to check
     * @param ipAddress client IP address
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionForThumbnail(HttpSession session, String pi, String contentFileName, String ipAddress)
            throws IndexUnreachableException, DAOException {
        return checkAccessPermissionForThumbnail(session, pi, contentFileName, ipAddress, null);
    }

    /**
     * Checks access permission for the given thumbnail and puts the permission status into the corresponding session map.
     *
     * @param session HTTP session for caching permission results
     * @param pi persistent identifier of the record
     * @param contentFileName name of the thumbnail file to check
     * @param ipAddress client IP address
     * @param user the user requesting permission. If null, it is fetchted from the jsf context if it exists
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionForThumbnail(HttpSession session, String pi, String contentFileName, String ipAddress,
            User user)
            throws IndexUnreachableException, DAOException {
        return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName,
                IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, ipAddress, user);
    }

    /**
     * Checks access permission for the given image and puts the permission status into the corresponding session map.
     *
     * @param request HTTP servlet request providing session and IP address
     * @param page physical page element to check PDF download permission for
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionForPagePdf(HttpServletRequest request, PhysicalElement page)
            throws IndexUnreachableException, DAOException {
        if (page == null) {
            throw new IllegalArgumentException("page may not be null");
        }
        // logger.trace("checkAccessPermissionForPagePdf: {}/{}", page.getPi(), page.getOrder()); //NOSONAR Debug
        return checkAccessPermissionByIdentifierAndPageOrder(page, IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF, request);
    }

    /**
     * checkAccessPermissionByIdentifierAndFilePathWithSessionMap.
     *
     * @param request HTTP servlet request providing session and IP address
     * @param filePath FILENAME_ALTO or FILENAME_FULLTEXT value
     * @param privilegeType access privilege type to verify
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionByIdentifierAndFilePathWithSessionMap(HttpServletRequest request, String filePath,
            String privilegeType) throws IndexUnreachableException, DAOException {
        return checkAccessPermissionByIdentifierAndFilePathWithSessionMap(request, filePath, privilegeType, null);
    }

    /**
     * checkAccessPermissionByIdentifierAndFilePathWithSessionMap.
     *
     * @param request HTTP servlet request providing session and IP address
     * @param filePath FILENAME_ALTO or FILENAME_FULLTEXT value
     * @param privilegeType access privilege type to verify
     * @param user the user requesting permission. If null, it is fetchted from the jsf context if it exists
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static AccessPermission checkAccessPermissionByIdentifierAndFilePathWithSessionMap(HttpServletRequest request, String filePath,
            String privilegeType, User user) throws IndexUnreachableException, DAOException {
        if (filePath == null) {
            throw new IllegalArgumentException("filePath may not be null");
        }
        String[] filePathSplit = filePath.split("/");
        if (filePathSplit.length != 3) {
            throw new IllegalArgumentException("Illegal filePath value: " + filePath);
        }

        return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(request != null ? request.getSession(false) : null, filePathSplit[1],
                filePathSplit[2], privilegeType, NetTools.getIpAddress(request), user);
    }

    /**
     * Checks access permission of the given privilege type for the given image and puts the permission status into the corresponding session map.
     *
     * @param session HTTP session for caching permission results
     * @param pi persistent identifier of the record
     * @param contentFileName name of the content file to check
     * @param privilegeType access privilege type to verify
     * @param ipAddress client IP address
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @SuppressWarnings("unchecked")
    public static AccessPermission checkAccessPermissionByIdentifierAndFileNameWithSessionMap(HttpSession session, String pi,
            String contentFileName, String privilegeType, String ipAddress) throws IndexUnreachableException, DAOException {
        return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName, privilegeType, ipAddress, null);
    }

    /**
     * Checks access permission of the given privilege type for the given image and puts the permission status into the corresponding session map.
     *
     * @param session HTTP session for caching permission results
     * @param pi persistent identifier of the record
     * @param contentFileName name of the content file to check
     * @param privilegeType access privilege type to verify
     * @param ipAddress client IP address
     * @param user the {@link User} requesting access. May be null in which case the the method will attempt to retrieve the user from the
     *            {@link UserBean}, given an existing jsfContext
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should remove PRIV_ attributes of the previous pi on pi change
     */
    public static AccessPermission checkAccessPermissionByIdentifierAndFileNameWithSessionMap(HttpSession session, String pi,
            String contentFileName, String privilegeType, String ipAddress, User user) throws IndexUnreachableException, DAOException {
        if (privilegeType == null) {
            throw new IllegalArgumentException("privilegeType may not be null");
        }
        return checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, contentFileName, RequiredPrivileges.of(privilegeType),
                ipAddress, user);
    }

    /**
     * Checks access permission for the given content file and puts the permission status into the corresponding session map. The required privileges
     * may depend on the {@link SolrConstants#DOCTYPE DOCTYPE} of the Solr document listing the file, which is determined by the same query that
     * retrieves the access conditions. All required privileges must be granted.
     *
     * @param session HTTP session for caching permission results
     * @param pi persistent identifier of the record
     * @param contentFileName name of the content file to check
     * @param requiredPrivileges privileges to verify, optionally depending on the document type
     * @param ipAddress client IP address
     * @param user the {@link User} requesting access. May be null in which case the the method will attempt to retrieve the user from the
     *            {@link UserBean}, given an existing jsfContext
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should grant access to open access page file and cache under combined key
     */
    @SuppressWarnings("unchecked")
    public static AccessPermission checkAccessPermissionByIdentifierAndFileNameWithSessionMap(HttpSession session, String pi,
            String contentFileName, RequiredPrivileges requiredPrivileges, String ipAddress, User user)
            throws IndexUnreachableException, DAOException {
        // logger.trace("checkAccessPermissionByIdentifierAndFileNameWithSessionMap: {}, {}, {}", //NOSONAR Debug
        //         pi, contentFileName, requiredPrivileges);
        if (requiredPrivileges == null) {
            throw new IllegalArgumentException("requiredPrivileges may not be null");
        }
        // logger.debug("session id: " + session.getId()); //NOSONAR Debug
        // Session persistent permission check: Servlet-local method.
        String attributeName = IPrivilegeHolder.PREFIX_PRIV + requiredPrivileges.getCacheKey() + "_" + pi + "_" + contentFileName;
        // logger.trace("Checking session attribute: {}", attributeName); //NOSONAR Debug
        Map<String, AccessPermission> permissions = (Map<String, AccessPermission>) getSessionPermission(attributeName, session);
        if (permissions == null) {
            permissions = new HashMap<>();
            // logger.trace("Session attribute not found, creating new"); //NOSONAR Debug
        }
        // logger.debug("Permissions found, " + permissions.size() + " items."); //NOSONAR Debug
        // new pi -> remove PRIV_ caches tied to the previous pi so they do not accumulate
        if (switchCurrentRecord(session, pi)) {
            session.removeAttribute(attributeName);
            permissions = new HashMap<>();
            // logger.trace("PI has changed, old-pi PRIV_ attributes purged."); //NOSONAR Debug
        }
        String key = new StringBuilder(pi).append('_').append(contentFileName).toString();
        // pi already checked -> look in the session
        // logger.debug("permissions key: {}: {}", key, permissions.get(key)); //NOSONAR Debug

        if (permissions.containsKey(key) && permissions.get(key) != null) {
            return permissions.get(key);
            // logger.trace("Access ({}) previously checked and is {} for '{}/{}' (Session ID {})", requiredPrivileges,
            // ret.isGranted(), pi, contentFileName, session.getId()); //NOSONAR Debug
        }
        // TODO check for all images and save to map
        Map<String, AccessPermission> accessMap =
                checkAccessPermissionByIdentifierAndFileName(pi, contentFileName, requiredPrivileges, ipAddress, session, user);
        for (Entry<String, AccessPermission> entry : accessMap.entrySet()) {
            String newKey = new StringBuilder(pi).append('_').append(entry.getKey()).toString();
            AccessPermission pageAccess = entry.getValue();
            permissions.put(newKey, pageAccess);
        }

        // Add permission check outcome to user session
        addSessionPermission(attributeName, permissions, session);

        return permissions.get(key) != null ? permissions.get(key) : AccessPermission.denied();
    }

    /**
     *
     * @param request HTTP servlet request providing session and IP address
     * @param page {@link CMSPage} to check
     * @return {@link AccessPermission}
     * @throws DAOException if a database error occurs
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public static AccessPermission checkAccessPermissionForCmsPage(HttpServletRequest request, CMSPage page)
            throws DAOException, IndexUnreachableException, PresentationException {
        if (page == null) {
            throw new IllegalArgumentException("page may not be null");
        }

        if (StringUtils.isEmpty(page.getAccessCondition())) {
            return AccessPermission.granted();
        }

        User user = retrieveUserFromContext(request != null ? request.getSession(false) : null);
        if (user != null && user.isSuperuser()) {
            logger.trace("Access granted to admin.");
            return AccessPermission.granted();
        }

        LicenseType licenseType = DataManager.getInstance().getLicenseTypeCache().getLicenseType(page.getAccessCondition());
        if (licenseType == null) {
            logger.trace("LicenseType '{}' not configured, access denied.", page.getAccessCondition());
            return AccessPermission.denied();
        }

        return checkAccessPermission(Collections.singletonList(licenseType), Collections.singleton(page.getAccessCondition()),
                IPrivilegeHolder.PRIV_VIEW_CMS, user, NetTools.getIpAddress(request), ClientApplicationManager.getClientFromRequest(request), null);
    }

    /**
     * Base method for checking access permissions of various types.
     *
     * @param allLicenseTypes all configured license types to evaluate
     * @param requiredAccessConditions Set of access condition names to satisfy (one suffices).
     * @param privilegeName The particular privilege to check.
     * @param user Logged in user.
     * @param remoteAddress client IP address string
     * @param client optional client application making the request
     * @param query Solr query describing the resource in question.
     * @return {@link AccessPermission}
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should return true if required access conditions empty
     * @should return true if required access conditions contain only open access
     * @should return true if all license types allow privilege by default
     * @should return false if not all license types allow privilege by default
     * @should return true if ip range allows access
     * @should not return true if no ip range matches
     * @should preserve ticket requirement
     * @should not require access ticket if user satisfies overriding license type
     * @should require access ticket if user does not satisfy overriding license type
     * @should keep public access ticket path if overriding license type present
     * @should deny public access if restrictive license type does not override
     * @should fall through to baseline grant if secondary access check invalidates licensee access
     * @should deny anonymous access on reciprocal override cycle
     * @should not require access ticket for overriding user when overridden type grants by default
     */
    public static AccessPermission checkAccessPermission(List<LicenseType> allLicenseTypes, final Set<String> requiredAccessConditions,
            String privilegeName, User user, String remoteAddress, Optional<ClientApplication> client, String query)
            throws IndexUnreachableException, PresentationException, DAOException {
        // logger.trace("checkAccessPermission({},{})", requiredAccessConditions, privilegeName); //NOSONAR Debug

        // If user is superuser, allow immediately
        if (user != null && user.isSuperuser()) {
            return AccessPermission.granted();
        }
        // If no access condition given, allow immediately (though this should never be the case)
        if (requiredAccessConditions.isEmpty()) {
            logger.trace("No required access conditions given, access granted.");
            return AccessPermission.granted();
        }
        // If OPENACCESS is the only condition, allow immediately
        if (isFreeOpenAccess(requiredAccessConditions, allLicenseTypes)) {
            return AccessPermission.granted();
        }
        // If no license types are configured or no privilege name is given, deny immediately
        if (allLicenseTypes == null || !StringUtils.isNotEmpty(privilegeName)) {
            logger.trace("No license types or no privilege name given.");
            return AccessPermission.denied();
        }

        List<LicenseType> relevantLicenseTypes = getRelevantLicenseTypesOnly(allLicenseTypes, requiredAccessConditions, query);
        // If no relevant license types found (configured), deny all
        if (relevantLicenseTypes.isEmpty()) {
            logger.trace("No relevant license types found.");
            return AccessPermission.denied();
        }

        Set<String> useAccessConditions = HashSet.newHashSet(relevantLicenseTypes.size());

        // If all relevant license types allow the requested privilege by default, allow access
        boolean licenseTypeAllowsPriv = true;
        // Tracks whether at least one non-overriding relevant license type grants the privilege by default. The public
        // baseline grant below requires this, so a cyclic/reciprocal override (where every relevant type is an overriding
        // type and thus skipped by the deny check) cannot leave licenseTypeAllowsPriv=true and fail open to anonymous callers.
        boolean baselineGrantsPriv = false;
        boolean accessTicketRequired = false;
        boolean redirect = false;
        String redirectUrl = null;
        List<LicenseType> licenseTypesWithCustomAccessDeniedInfo = new ArrayList<>();

        // License types that override another relevant license type provide an additional, licensee-specific access route
        // (consistent with getApplyingLicenses and SearchHelper#getPersonalFilterQuerySuffix). They must not, on their own,
        // deny the general public the baseline access granted by the type(s) they override, so they are excluded from the
        // "all license types allow the privilege by default" check below.
        Set<String> overridingConditionNames = HashSet.newHashSet(relevantLicenseTypes.size());
        for (LicenseType licenseType : relevantLicenseTypes) {
            for (LicenseType overriddenType : relevantLicenseTypes) {
                if (!overriddenType.equals(licenseType) && licenseType.getOverriddenLicenseTypes().contains(overriddenType)) {
                    overridingConditionNames.add(licenseType.getName());
                    break;
                }
            }
        }
        boolean hasOverridingLicenseTypes = !overridingConditionNames.isEmpty();

        // Check whether *all* relevant license types allow the requested privilege by default. As soon as one doesn't, set to false.
        for (LicenseType licenseType : relevantLicenseTypes) {
            useAccessConditions.add(licenseType.getName());
            if (licenseType.isHasCustomPlaceholderInfo()) {
                licenseTypesWithCustomAccessDeniedInfo.add(licenseType);
                // logger.trace("Considering access denied image URI map from LicenseType '{}'.", licenseType.getName());
            }
            if (licenseType.isRedirect()) {
                redirect = true;
                redirectUrl = licenseType.getRedirectUrl();
            }
            if (licenseType.isAccessTicketRequired()) {
                accessTicketRequired = true;
            }
            if (!overridingConditionNames.contains(licenseType.getName())) {
                if (licenseType.getPrivileges().contains(privilegeName) || licenseType.isOpenAccess()
                        || licenseType.isRestrictionsExpired(query)) {
                    // A non-overriding type that grants the privilege by default establishes the public baseline.
                    baselineGrantsPriv = true;
                } else {
                    logger.trace("LicenseType '{}' doesn't allow the action '{}' by default.", licenseType.getName(), privilegeName); //NOSONAR Debug
                    licenseTypeAllowsPriv = false;
                }
            }
        }
        // If every relevant license type allows the privilege by default and there are no overriding license types, grant
        // access immediately. When overriding types are present, the public grant is deferred until after the licensee-specific
        // checks below, so that a licensee matching an overriding type can receive a reduced (e.g. ticket-free) permission.
        if (licenseTypeAllowsPriv && baselineGrantsPriv && !hasOverridingLicenseTypes) {
            // logger.trace("Privilege '{}' is allowed by default in all license types.", privilegeName); //NOSONAR Debug
            return AccessPermission.granted()
                    .setRedirect(redirect)
                    .setRedirectUrl(redirectUrl)
                    .setAccessTicketRequired(accessTicketRequired);
        }
        if (isFreeOpenAccess(useAccessConditions, relevantLicenseTypes)) {
            logger.trace("Privilege '{}' is OpenAccess", privilegeName);
            return AccessPermission.granted().setRedirect(redirect).setRedirectUrl(redirectUrl).setAccessTicketRequired(accessTicketRequired);
        }

        // Check IP range
        IpRange useIpRange = null;
        if (StringUtils.isNotEmpty(remoteAddress)) {
            if (NetTools.isIpAddressLocalhost(remoteAddress)
                    && DataManager.getInstance().getConfiguration().isFullAccessForLocalhost()) {
                logger.trace("Access granted to localhost");
                return AccessPermission.granted();
            }
            // Check whether the requested privilege is allowed to this IP range (for all access conditions)
            for (IpRange ipRange : DataManager.getInstance().getIpRangeCache().getAllIpRanges()) {
                if (ipRange.matchIp(remoteAddress)) {
                    useIpRange = ipRange;
                    AccessPermission access = ipRange.canSatisfyAllAccessConditions(useAccessConditions, privilegeName, null);
                    if (access.isGranted()) {
                        logger.trace("Access granted to {} via IP range {}", remoteAddress, ipRange.getName());
                        access.setAccessTicketRequired(isAccessTicketRequiredForLicensee(relevantLicenseTypes, privilegeName,
                                conditions -> ipRange.canSatisfyAllAccessConditions(conditions, privilegeName, null)));
                        access.checkSecondaryAccessRequirement(useAccessConditions, privilegeName, user, ipRange,
                                client.orElse(null));
                        if (access.isGranted()) {
                            return access;
                        }
                    }
                }
            }
        }

        // If not within an allowed IP range, check the current user's satisfied access conditions
        if (user != null) {
            AccessPermission access = user.canSatisfyAllAccessConditions(useAccessConditions, privilegeName, null);
            if (access.isGranted()) {
                access.setAccessTicketRequired(isAccessTicketRequiredForLicensee(relevantLicenseTypes, privilegeName,
                        conditions -> user.canSatisfyAllAccessConditions(conditions, privilegeName, null)));
                access.checkSecondaryAccessRequirement(useAccessConditions, privilegeName, user, useIpRange, client.orElse(null));
                if (access.isGranted()) {
                    return access;
                }
            }
        }

        //check clientApplication
        if (client.map(c -> c.mayLogIn(remoteAddress)).orElse(false)) {
            //check if specific client matches access conditions
            if (client.isPresent()) {
                ClientApplication clientApplication = client.get();
                AccessPermission access = clientApplication.canSatisfyAllAccessConditions(useAccessConditions, privilegeName, null);
                if (access.isGranted()) {
                    access.setAccessTicketRequired(isAccessTicketRequiredForLicensee(relevantLicenseTypes, privilegeName,
                            conditions -> clientApplication.canSatisfyAllAccessConditions(conditions, privilegeName, null)));
                    access.checkSecondaryAccessRequirement(useAccessConditions, privilegeName, user, useIpRange, client.orElse(null));
                    if (access.isGranted()) {
                        return access;
                    }
                }
            }
            //check if access condition match for all clients
            ClientApplication allClients = DataManager.getInstance().getClientManager().getAllClientsFromDatabase();
            if (allClients != null) {
                AccessPermission access = allClients.canSatisfyAllAccessConditions(useAccessConditions, privilegeName, null);
                if (access.isGranted()) {
                    access.setAccessTicketRequired(isAccessTicketRequiredForLicensee(relevantLicenseTypes, privilegeName,
                            conditions -> allClients.canSatisfyAllAccessConditions(conditions, privilegeName, null)));
                    access.checkSecondaryAccessRequirement(useAccessConditions, privilegeName, user, useIpRange, client.orElse(null));
                    if (access.isGranted()) {
                        return access;
                    }
                }
            }
        }

        // General-public baseline grant: reached when no licensee-specific route matched. When a non-overriding license type
        // grants the privilege by default (possibly gated by an access ticket), the general public retains that access even
        // though an overriding license type is also present on the record. Requires baselineGrantsPriv so a cyclic override
        // configuration (no non-overriding type establishes a baseline) fails closed instead of open.
        if (licenseTypeAllowsPriv && baselineGrantsPriv) {
            return AccessPermission.granted()
                    .setRedirect(redirect)
                    .setRedirectUrl(redirectUrl)
                    .setAccessTicketRequired(accessTicketRequired);
        }

        // TODO Determine "best" set configuration, if several LicenseTypes contain custom config?
        Map<String, AccessDeniedInfoConfig> imagePlaceholders = null;
        if (!licenseTypesWithCustomAccessDeniedInfo.isEmpty()) {
            imagePlaceholders = licenseTypesWithCustomAccessDeniedInfo.get(0).getImagePlaceholdersAsMap();
            logger.trace("Using image placeholder configuration from LicenseType '{}'.", licenseTypesWithCustomAccessDeniedInfo.get(0).getName());
        }

        return AccessPermission.denied().setAccessDeniedPlaceholderInfo(imagePlaceholders);
    }

    /**
     * Evaluates whether a licensee satisfies a given set of access conditions for a privilege. Used to apply license-type overrides without coupling
     * {@link #isAccessTicketRequiredForLicensee} to a concrete licensee type.
     */
    @FunctionalInterface
    private interface AccessConditionEvaluator {
        AccessPermission evaluate(Set<String> conditions) throws IndexUnreachableException, PresentationException, DAOException;
    }

    /**
     * Determines whether an access ticket is required for a licensee that has already been granted access, honoring license-type overrides: a
     * ticket-requiring license type does not impose its ticket requirement on a licensee that satisfies another relevant license type which overrides
     * it. License types not subject to such an override still contribute their ticket requirement, preserving the "all access conditions must be
     * satisfied" semantics of the record for the general case.
     *
     * @param relevantLicenseTypes license types relevant for the record
     * @param privilegeName requested privilege
     * @param evaluator evaluates whether the licensee satisfies a given set of access conditions
     * @return true if an access ticket is required for this licensee
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     * @throws DAOException if any.
     */
    private static boolean isAccessTicketRequiredForLicensee(List<LicenseType> relevantLicenseTypes, String privilegeName,
            AccessConditionEvaluator evaluator) throws IndexUnreachableException, PresentationException, DAOException {
        boolean required = false;
        for (LicenseType licenseType : relevantLicenseTypes) {
            if (!licenseType.isAccessTicketRequired()) {
                continue;
            }
            // The ticket requirement is suppressed for this licensee if it satisfies another relevant license type that
            // overrides the ticket-requiring one.
            boolean overridden = false;
            for (LicenseType overridingType : relevantLicenseTypes) {
                if (!overridingType.equals(licenseType) && overridingType.getOverriddenLicenseTypes().contains(licenseType)
                        && evaluator.evaluate(Collections.singleton(overridingType.getName())).isGranted()) {
                    overridden = true;
                    break;
                }
            }
            if (!overridden) {
                required = true;
            }
        }
        return required;
    }

    /**
     * Check whether the requiredAccessConditions consist only of the {@link io.goobi.viewer.solr.SolrConstants#OPEN_ACCESS_VALUE OPENACCESS}
     * condition and OPENACCESS is not contained in allLicenseTypes. In this and only this case can we safely assume that everything is permitted. If
     * OPENACCESS is in the database then it likely contains some access restrictions which need to be checked
     *
     * @param requiredAccessConditions set of access condition names from the Solr document
     * @param allLicenseTypes all license types relevant for access. If null, the DAO is checked if it contains the OPENACCESS condition
     * @return true if we can savely assume that we have entirely open access
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static boolean isFreeOpenAccess(Set<String> requiredAccessConditions, Collection<LicenseType> allLicenseTypes) throws DAOException {
        if (requiredAccessConditions.size() != 1) {
            return false;
        }

        boolean containsOpenAccess =
                requiredAccessConditions.stream().anyMatch(SolrConstants.OPEN_ACCESS_VALUE::equalsIgnoreCase);
        boolean openAccessIsConfiguredLicenceType =
                allLicenseTypes == null ? DataManager.getInstance().getLicenseTypeCache().getLicenseType(SolrConstants.OPEN_ACCESS_VALUE) != null
                        : allLicenseTypes.stream().anyMatch(license -> SolrConstants.OPEN_ACCESS_VALUE.equalsIgnoreCase(license.getName()));
        return containsOpenAccess && !openAccessIsConfiguredLicenceType;
    }

    /**
     * Filters the given list of license types my removing those that have Solr query conditions that do not match the given identifier.
     *
     * @param allLicenseTypes all configured license types to filter
     * @param requiredAccessConditions set of required access condition names
     * @param query Solr query describing the resource, used for moving wall checks
     * @return {@code Map<String, List<LicenseType>>}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @should remove license types whose names do not match access conditions
     * @should not remove moving wall license types to open access if condition query excludes given pi
     */
    static List<LicenseType> getRelevantLicenseTypesOnly(List<LicenseType> allLicenseTypes, Set<String> requiredAccessConditions, String query)
            throws IndexUnreachableException, PresentationException {
        if (requiredAccessConditions == null || requiredAccessConditions.isEmpty()) {
            // return accessMap.keySet().stream().collect(Collectors.toMap(Function.identity(), key -> Collections.emptyList()));
            return Collections.emptyList();
        }

        // logger.trace("getRelevantLicenseTypesOnly: {} | {}", query, requiredAccessConditions); //NOSONAR Debug
        List<LicenseType> ret = new ArrayList<>();
        for (LicenseType licenseType : allLicenseTypes) {
            // logger.trace("{}, moving wall: {}", licenseType.getName(), licenseType.isMovingWall()); //NOSONAR Debug
            if (!requiredAccessConditions.contains(licenseType.getName())) {
                continue;
            }
            // Check whether the license type contains conditions that exclude the given record, in that case disregard this license type
            if (licenseType.isMovingWall() && StringUtils.isEmpty(query)) {
                logger.warn("License type '{}' is in 'moving wall' mode, but no query was passed to check for relevance.", licenseType.getName());
            }
            if (licenseType.isMovingWall() && StringUtils.isNotEmpty(query)
                    && !Boolean.TRUE.equals(licenseType.getRestrictionsExpired().get(query))) {
                StringBuilder sbQuery = new StringBuilder().append("+(")
                        .append(query)
                        .append(") +")
                        .append(licenseType.getFilterQueryPart().trim())
                        .append(" -(")
                        .append(SearchHelper.getMovingWallQuery())
                        .append(')');
                logger.trace("License relevance query: {}", //NOSONAR Debug
                        StringTools.stripPatternBreakingChars(StringTools.stripPatternBreakingChars(sbQuery.toString()))); //NOSONAR Debug
                if (IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION).getHitCount(sbQuery.toString()) == 0) {
                    // logger.trace("LicenseType '{}' does not apply to resource described by '{}' due to the moving wall condition.", //NOSONAR Debug
                    // licenseType.getName(), StringTools.stripPatternBreakingChars(query)); //NOSONAR Debug
                    if (licenseType.isMovingWall()) {
                        // Moving wall license type allow everything if the condition query doesn't match
                        // logger.trace(
                        // "License type '{}' is moving wall and its condition query doesn't match record query '{}'. All restrictions lifted.",
                        // licenseType.getName(), StringTools.stripPatternBreakingChars(query)); //NOSONAR Debug
                        licenseType.getRestrictionsExpired().put(query, true);
                    } else {
                        continue;
                    }
                }
                // logger.trace("LicenseType '{}' applies to resource '{}' due to moving wall restrictions.", licenseType.getName(), //NOSONAR Debug
                // StringTools.stripPatternBreakingChars(query)); //NOSONAR Debug
            }

            ret.add(licenseType);
        }

        return ret;

    }

    /**
     *
     * @param pi persistent identifier of the record
     * @return Number of allowed downloads for given pi; 100 of no value set
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     * @throws RecordNotFoundException if the record cannot be found in the index
     * @should throw RecordNotFoundException if record not found
     * @should return 100 if record has no quota value
     * @should return 100 if record open access
     */
    public static int getPdfDownloadQuotaForRecord(String pi)
            throws PresentationException, IndexUnreachableException, DAOException, RecordNotFoundException {
        if (StringUtils.isEmpty(pi)) {
            return 0;
        }

        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.ACCESS_DECISION)
                .getFirstDoc("+" + SolrConstants.PI + ":\"" + pi + '"',
                        Arrays.asList(SolrConstants.ACCESSCONDITION, SolrConstants.ACCESSCONDITION_PDF_PERCENTAGE_QUOTA));
        if (doc == null) {
            throw new RecordNotFoundException(pi + " not found in index");
        }
        if (!doc.containsKey(SolrConstants.ACCESSCONDITION_PDF_PERCENTAGE_QUOTA)) {
            logger.trace("Record '{}' has no field '{}'", pi, SolrConstants.ACCESSCONDITION_PDF_PERCENTAGE_QUOTA);
            return 100;
        }

        List<String> requiredAccessConditions = SolrTools.getMetadataValues(doc, SolrConstants.ACCESSCONDITION);
        // No relevant access condition values
        if (requiredAccessConditions == null || requiredAccessConditions.isEmpty()
                || requiredAccessConditions.get(0).equals(SolrConstants.OPEN_ACCESS_VALUE)) {
            logger.trace("Record '{}' is open access", pi);
            return 100;
        }

        List<LicenseType> relevantLicenseTypes = DataManager.getInstance().getLicenseTypeCache().getLicenseTypes(requiredAccessConditions);
        // Deny access if record's license types aren't configured
        if (relevantLicenseTypes.isEmpty()) {
            logger.trace("Record '{}' hsd access conditions that aren't configured in the database", pi);
            return 0;
        }
        // Check whether this record has an access condition that implements a PDF quota
        for (LicenseType licenseType : relevantLicenseTypes) {
            if (licenseType.isPdfDownloadQuota()) {
                try {
                    return Integer.valueOf((String) doc.getFieldValue(SolrConstants.ACCESSCONDITION_PDF_PERCENTAGE_QUOTA));
                } catch (NumberFormatException e) {
                    logger.error(e.getMessage());
                    return 0;
                }
            }
        }

        return 100;
    }

    /**
     *
     * @param accessConditions list of access condition strings to check
     * @return true if any license type for the given list of access conditions has concurrent views limit enabled; false otherwise
     * @throws DAOException if a database error occurs
     * @should return false if access conditions null or empty
     * @should return true if any license type has limit enabled
     */
    public static boolean isConcurrentViewsLimitEnabledForAnyAccessCondition(List<String> accessConditions) throws DAOException {
        if (accessConditions == null || accessConditions.isEmpty()) {
            return false;
        }

        List<LicenseType> licenseTypes = DataManager.getInstance().getLicenseTypeCache().getLicenseTypes(accessConditions);
        if (licenseTypes.isEmpty()) {
            return false;
        }

        for (LicenseType licenseType : licenseTypes) {
            if (licenseType.isConcurrentViewsLimit()) {
                return true;
            }
        }

        return false;
    }

    /**
     * 
     * @param doc The document containing access condition metadata
     * @param privilegeName The privilege to check
     * @param request The request trying to access the resource
     * @return true if granted; false otherwise
     */
    public static boolean isPrivilegeGrantedForDoc(SolrDocument doc, String privilegeName, HttpServletRequest request) {
        // Check whether user may see full-text, before adding them to count
        String pi = SolrTools.getSingleFieldStringValue(doc, SolrConstants.PI_TOPSTRUCT);
        Collection<Object> accessConditions = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
        if (!(accessConditions.size() == 1 && accessConditions.contains(SolrConstants.OPEN_ACCESS_VALUE))) {
            try {
                boolean ret = checkAccessPermissionByIdentifierAndLogId(pi, null, privilegeName, request).isGranted();
                logger.trace("{} access checked for {} and is: {}", privilegeName, pi, ret);
                return ret;
            } catch (IndexUnreachableException | DAOException | RecordNotFoundException e) {
                logger.error(e.getMessage());
            }
        }

        return true;
    }

    /**
     * List all licenses ("rights") that the given user and ipAddress is entitled to, either because they are directly given to the user, a group the
     * user belongs to or to the given ipAddress, whether or not the given user exists.
     * 
     * @param user optional logged-in user to match against licenses
     * @param ipAddress client IP address used for IP range matching
     * @param type license type to query licenses for
     * @param dao DAO instance used to retrieve licenses and IP ranges
     * @return {@code List<License>}
     * @throws DAOException if a database error occurs
     * @should return empty collection for given input
     */
    public static List<License> getApplyingLicenses(Optional<User> user, String ipAddress, LicenseType type, IDAO dao) throws DAOException {
        List<License> licenses = dao.getLicenses(type);
        List<UserGroup> userGroups = user.map(User::getAllUserGroups).orElse(Collections.emptyList());
        // Use the injected DAO here (not the cache) to preserve testability via mock injection
        List<IpRange> ipRangesApplyingToGivenIp =
                dao.getAllIpRanges().stream().filter(range -> range.matchIp(ipAddress)).toList();

        List<License> applyingLicenses = licenses.stream()
                .filter(license -> {
                    return user.map(u -> u.equals(license.getUser())).orElse(false)
                            || userGroups.contains(license.getUserGroup())
                            || ipRangesApplyingToGivenIp.stream().anyMatch(r -> r.getSubnetMask().equals(license.getIpRange().getSubnetMask()));
                })
                .toList();

        return applyingLicenses.stream()
                .filter(l -> {
                    return applyingLicenses.stream()
                            .filter(ol -> !ol.equals(l))
                            .noneMatch(ol -> l.getLicenseType().getOverriddenLicenseTypes().contains(ol.getLicenseType()));
                })
                .toList();
    }

    /**
     * 
     * @param pi Record identifier
     * @param session {@link HttpSession} that contains permission attributes
     * @return true if given <code>session</code> contains permission for <code>pi</code>; false otherwise
     */
    public static boolean isHasDownloadTicket(String pi, HttpSession session) {
        if (pi == null || session == null) {
            return false;
        }

        String attributeName = IPrivilegeHolder.PREFIX_TICKET + pi;
        Boolean hasTicket = (Boolean) session.getAttribute(attributeName);

        return hasTicket != null && hasTicket;
    }

    public static boolean addDownloadTicketToSession(String pi, HttpSession session) {
        if (pi == null || session == null) {
            return false;
        }

        String attributeName = IPrivilegeHolder.PREFIX_TICKET + pi;
        session.setAttribute(attributeName, true);
        return true;
    }

    /**
     * 
     * @param attributeName session attribute key for the permission entry
     * @param session HTTP session to look up the attribute in
     * @return Object found in session; null otherwise
     */
    public static Object getSessionPermission(String attributeName, HttpSession session) {
        if (session == null) {
            return null;
        }

        return session.getAttribute(attributeName);
    }

    /**
     * 
     * @param attributeName session attribute key under which the value is stored
     * @param attributeValue permission value to store in the session
     * @param session HTTP session to store the attribute in
     * @return true if successful; false otherwise
     * @should return false for given input
     */
    public static boolean addSessionPermission(String attributeName, Object attributeValue, HttpSession session) {
        // logger.trace("addSessionPermission: {}", attributeName); //NOSONAR Debug
        if (session == null) {
            return false;
        }

        // Guard against sessions that were invalidated concurrently (e.g. session timeout during TOC build)
        try {
            session.setAttribute(attributeName, attributeValue);
        } catch (IllegalStateException e) {
            logger.debug("Cannot store session permission '{}': session has already been invalidated", attributeName);
            return false;
        }
        return true;
    }

    /**
     * Removes privileges saved in the user session.
     *
     * @param session HTTP session whose permission attributes are cleared
     * @return Number of removed session attributes
     */
    public static int clearSessionPermissions(HttpSession session) {
        if (session == null) {
            return 0;
        }

        // Guard against sessions that were invalidated concurrently
        Enumeration<String> attributeNames;
        try {
            attributeNames = session.getAttributeNames();
        } catch (IllegalStateException e) {
            logger.debug("Cannot clear session permissions: session has already been invalidated");
            return 0;
        }

        Set<String> attributesToRemove = new HashSet<>();
        while (attributeNames.hasMoreElements()) {
            String attribute = attributeNames.nextElement();
            if (attribute.startsWith(IPrivilegeHolder.PREFIX_PRIV)) {
                attributesToRemove.add(attribute);
            }
        }

        int ret = 0;
        if (!attributesToRemove.isEmpty()) {
            for (String attribute : attributesToRemove) {
                try {
                    session.removeAttribute(attribute);
                    ret++;
                    logger.trace("Removed session attribute: {}", attribute);
                } catch (IllegalStateException e) {
                    logger.debug("Cannot remove session attribute '{}': session has already been invalidated", attribute);
                }
            }
        }

        return ret;
    }

    /**
     * Stores the given pi as the current record of the session and removes the cached permissions of the previous record if the record changed.
     *
     * <p>
     * Only the PRIV_ keys that refer to the previous pi are removed. Keeping them would let stale entries accumulate in the session; removing all
     * PRIV_ keys would cost multi-tab users a Solr roundtrip on every tab switch.
     *
     * @param session HTTP session; may be null
     * @param pi persistent identifier of the record that is accessed now
     * @return true if the current record of the session changed; false otherwise
     * @should remove permissions of previous record on change
     * @should keep permissions if record unchanged
     */
    public static boolean switchCurrentRecord(HttpSession session, String pi) {
        if (session == null || pi == null || pi.equals(session.getAttribute(SESSION_ATTRIBUTE_CURRENT_PI))) {
            return false;
        }
        String oldPi = (String) session.getAttribute(SESSION_ATTRIBUTE_CURRENT_PI);
        session.setAttribute(SESSION_ATTRIBUTE_CURRENT_PI, pi);
        if (oldPi != null) {
            removePrivAttributesForPi(session, oldPi);
        }
        return true;
    }

    /**
     * Removes all PRIV_* session attributes whose key references the given pi. The key schemes used in this class are
     * <ul>
     * <li>{@code PRIV_<privilegeType>_<pi>_<fileName>} (see line 1113),</li>
     * <li>{@code PRIV_<privilegeName>_<identifier>} (see line 756),</li>
     * <li>{@code PRIV_DOWNLOAD_ORIGINAL_CONTENT_<identifier>} (see line 828),</li>
     * <li>{@code PRIV_MEDIA|<kind>|<privileges>|<pi length>:<pi>|<fileName>} (media file resolutions).</li>
     * </ul>
     * The middle-match catches the first scheme, the suffix-match the second and third, the length-prefixed match the last.
     *
     * <p>
     * Package-private so the unit test can exercise it in isolation from the Solr/DB-backed permission pipeline.
     *
     * @param session HTTP session whose attribute table is inspected
     * @param pi persistent identifier whose cached PRIV_* attributes should be removed
     * @return number of attributes removed
     * @should remove only PRIV_ attributes of the given pi
     * @should remove media resolutions of the given pi only
     */
    static int removePrivAttributesForPi(HttpSession session, String pi) {
        if (session == null || pi == null) {
            return 0;
        }
        Enumeration<String> attributeNames;
        try {
            attributeNames = session.getAttributeNames();
        } catch (IllegalStateException e) {
            return 0;
        }
        Set<String> toRemove = new HashSet<>();
        String middle = "_" + pi + "_";
        String suffix = "_" + pi;
        String lengthPrefixed = "|" + pi.length() + ":" + pi + "|";
        while (attributeNames.hasMoreElements()) {
            String name = attributeNames.nextElement();
            if (name.startsWith(IPrivilegeHolder.PREFIX_PRIV)
                    && (name.contains(middle) || name.endsWith(suffix) || name.contains(lengthPrefixed))) {
                toRemove.add(name);
            }
        }
        for (String name : toRemove) {
            try {
                session.removeAttribute(name);
            } catch (IllegalStateException e) {
                logger.debug("Cannot remove session attribute '{}': session has already been invalidated", name);
            }
        }
        return toRemove.size();
    }

    /**
     * @param pi persistent identifier of the record
     * @param fileName content file name to check access for
     * @param privilegeName access privilege name to verify
     * @return {@link AccessPermission}
     * @throws DAOException if a database error occurs
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public static AccessPermission getAccessPermission(String pi, String fileName, String privilegeName)
            throws IndexUnreachableException, DAOException {
        return getAccessPermission(pi, fileName, privilegeName, null);
    }

    /**
     * @param pi persistent identifier of the record
     * @param fileName content file name to check access for
     * @param privilegeName access privilege name to verify
     * @param user The user requesting access. If null it is retrieved from the jsfContext if available
     * @return {@link AccessPermission}
     * @throws DAOException if a database error occurs
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public static AccessPermission getAccessPermission(String pi, String fileName, String privilegeName, User user)
            throws IndexUnreachableException, DAOException {
        HttpServletRequest request = null;
        if (FacesContext.getCurrentInstance() != null && FacesContext.getCurrentInstance().getExternalContext() != null) {
            request = (HttpServletRequest) FacesContext.getCurrentInstance().getExternalContext().getRequest();
        }
        return AccessConditionUtils
                .checkAccessPermissionByIdentifierAndFileNameWithSessionMap(request != null ? request.getSession(false) : null, pi, fileName,
                        privilegeName, NetTools.getIpAddress(request), user);
    }
}