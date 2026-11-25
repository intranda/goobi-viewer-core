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
package io.goobi.viewer.api.rest.v1.cms;

import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_BY_CATEGORY;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE_AUDIO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE_HTML;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE_ICO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE_PDF;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE_SVG;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE_VIDEO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_FILES_FILE_WEBP;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_ITEM_BY_FILE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.CMS_MEDIA_ITEM_BY_ID;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.glassfish.jersey.media.multipart.FormDataContentDisposition;
import org.glassfish.jersey.media.multipart.FormDataParam;

import de.unigoettingen.sub.commons.cache.CacheUtils;
import de.unigoettingen.sub.commons.cache.ContentServerCacheManager;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.servlet.rest.CORSBinding;
import io.goobi.viewer.api.rest.bindings.AuthorizationBinding;
import io.goobi.viewer.api.rest.bindings.CSRFGuarded;
import io.goobi.viewer.api.rest.bindings.MediaResourceBinding;
import io.goobi.viewer.api.rest.bindings.UserLoggedInBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.model.MediaDeliveryService;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.AccessDeniedException;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.CmsBean;
import io.goobi.viewer.managedbeans.CmsMediaBean;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.cms.CMSCategory;
import io.goobi.viewer.model.cms.media.CMSMediaItem;
import io.goobi.viewer.model.cms.media.CMSMediaItemMetadata;
import io.goobi.viewer.model.cms.media.CMSMediaLister;
import io.goobi.viewer.model.cms.media.MediaItem;
import io.goobi.viewer.model.cms.media.MediaList;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.api.rest.filters.AuthorizationFilter;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * REST resource for accessing CMS media files with filtering by category and type.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(CMS_MEDIA)
@ViewerRestServiceBinding
public class CMSMediaResource {

    private static final Logger logger = LogManager.getLogger(CMSMediaResource.class);
    private static final String HEADER_CONTENT_SECURITY_POLICY = "Content-Security-Policy";
    private static final String HEADER_X_CONTENT_TYPE_OPTIONS = "X-Content-Type-Options";
    private static final String CSP_SANDBOX = "sandbox";
    private static final String NOSNIFF = "nosniff";
    @Context
    protected HttpServletRequest servletRequest;
    @Context
    protected HttpServletResponse servletResponse;
    @Context
    private IDAO dao;
    @Context
    private ContentServerCacheManager cacheManager;

    public CMSMediaResource() {

    }

    public CMSMediaResource(IDAO dao) {
        this.dao = dao;
    }

    /**
     * Returns the CMS media items associated with the given category tags.
     *
     * <p>Requires at least one non-blank category tag: a blank or missing {@code tags} value returns an empty list rather than
     * falling back to all media items, unlike {@link #getAllMedia}. Category names are matched case-insensitively.
     *
     * @param tags category name(s) separated by '...'
     * @param maxItems maximum number of items to return
     * @param prioritySlots number of high-priority items guaranteed in result
     * @param random if true, return items in random order
     * @return a MediaList containing the CMS media items matching the given category tags
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(
            tags = { "media" },
            summary = "Get a list of CMS-Media Items of one or more categories",
            description = "Requires at least one non-blank tag: a blank or missing tags value returns an empty list instead of all media"
                    + " items, unlike GET /cms/media. Category names are matched case-insensitively.")
    @ApiResponse(responseCode = "200", description = "List of CMS media items matching the given categories", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid parameter value (e.g. negative max or prioritySlots)")
    @ApiResponse(responseCode = "403", description = "Access to CMS media is restricted")
    // 404 is returned by the underlying framework when the path cannot be resolved (e.g. special chars in tags)
    @ApiResponse(responseCode = "404", description = "Category not found or path cannot be resolved")
    @ApiResponse(responseCode = "500", description = "Internal server error - e.g. database unavailable")
    @jakarta.ws.rs.Path(CMS_MEDIA_BY_CATEGORY)
    public MediaList getMediaOfCategories(
            @Parameter(description = "tag specifying the category the delivered media items must be associated with."
                    + " Multiple categories can be listed using '...' as separator") @PathParam("tags") String tags,
            @Parameter(description = "Maximum number of items to return",
                    schema = @Schema(minimum = "0", maximum = "2147483647")) @QueryParam("max") Integer maxItems,
            @Parameter(description = "Number of media items marks as 'important' that must be included in the result",
                    schema = @Schema(minimum = "0", maximum = "2147483647")) @QueryParam("prioritySlots") Integer prioritySlots,
            @Parameter(description = "Set to 'true' to return random items for each call."
                    + " Otherwise the items will be ordererd by their upload date") @QueryParam("random") Boolean random)
            throws DAOException, IllegalRequestException {
        // Reject negative values to avoid undefined behaviour in PriorityComparator
        // and Stream.limit(), which would cause unexpected results or an HTTP 500.
        if (maxItems != null && maxItems < 0) {
            throw new IllegalRequestException("Parameter 'max' must not be negative, got: " + maxItems);
        }
        if (prioritySlots != null && prioritySlots < 0) {
            throw new IllegalRequestException("Parameter 'prioritySlots' must not be negative, got: " + prioritySlots);
        }
        List<String> tagList = new ArrayList<>();
        if (StringUtils.isNotBlank(tags)) {
            tagList.addAll(Arrays.stream(StringUtils.split(tags, "...")).map(String::toLowerCase).collect(Collectors.toList()));
            List<CMSMediaItem> items = new CMSMediaLister(dao).getMediaItems(tagList, maxItems, prioritySlots, Boolean.TRUE.equals(random));
            return new MediaList(items, servletRequest);
        }
        return new MediaList(Collections.emptyList(), servletRequest);
    }

    /**
     * Returns all CMS media items, optionally filtered by the given category tags.
     *
     * <p>The comma-separated {@code tags} parameter is optional: a blank or missing value returns all media items instead of an
     * empty list, unlike {@link #getMediaOfCategories}. Unlike that endpoint, this operation also requires a valid
     * {@code webapi.authorization.token} sent in the {@code token} request header.
     *
     * @param tags comma-separated list of category tag names
     * @param maxItems maximum number of items to return
     * @param prioritySlots number of high-priority items guaranteed in result
     * @param random if true, return items in random order
     * @return a MediaList containing all CMS media items optionally filtered by the given tags
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(
            tags = { "media" },
            summary = "Get a list of CMS-Media Items",
            description = "Comma-separated tags are optional: a blank or missing value returns all media items instead of an empty list,"
                    + " unlike GET /cms/media/category/{tags}. Unlike that endpoint, this operation also requires a valid"
                    + " webapi.authorization.token sent in the token request header.")
    @ApiResponse(responseCode = "200", description = "List of CMS media items", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "Not authorized")
    @ApiResponse(responseCode = "500", description = "Internal server error - e.g. database unavailable")
    @AuthorizationBinding
    @SecurityRequirement(name = AuthorizationFilter.SECURITY_SCHEME_TOKEN)
    public MediaList getAllMedia(
            @Parameter(description = "Comma separated list of tags. Only media items with any of these tags"
                    + " will be included") @QueryParam("tags") String tags,
            @Parameter(description = "Maximum number of items to return") @QueryParam("max") Integer maxItems,
            @Parameter(description = "Number of media items marks as 'important' that must be included"
                    + " in the result") @QueryParam("prioritySlots") Integer prioritySlots,
            @Parameter(description = "Set to 'true' to return random items for each call."
                    + " Otherwise the items will be ordererd by their upload date") @QueryParam("random") Boolean random)
            throws DAOException {
        List<String> tagList = new ArrayList<>();
        if (StringUtils.isNotBlank(tags)) {
            tagList.addAll(Arrays.stream(StringUtils.split(tags, ",")).map(String::toLowerCase).collect(Collectors.toList()));
        }
        List<CMSMediaItem> items = new CMSMediaLister(dao).getMediaItems(tagList, maxItems, prioritySlots, Boolean.TRUE.equals(random));
        return new MediaList(items, servletRequest);
    }

    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_ITEM_BY_ID)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "cms" }, summary = "Get a CMS media item by its database id")
    @ApiResponse(responseCode = "200", description = "CMS media item information")
    @ApiResponse(responseCode = "404", description = "No CMS media item found for the given id")
    @ApiResponse(responseCode = "500", description = "Internal server error")
    public MediaItem getMediaItem(@PathParam("id") Long id) throws DAOException, ContentNotFoundException {
        CMSMediaItem item = DataManager.getInstance().getDao().getCMSMediaItem(id);
        // Return 404 instead of NPE when no item exists for the given id
        if (item == null) {
            throw new ContentNotFoundException("No CMS media item found with id: " + id);
        }
        return new MediaItem(item, servletRequest);
    }

    /**
     * getPDFMediaItemContent.
     *
     * @param filename name of the PDF file to serve
     * @param response HTTP response used to set headers
     * @return File contents as HTML
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE_PDF)
    @Produces("application/pdf")
    @CORSBinding
    @Operation(tags = { "cms" }, summary = "Serve a CMS media PDF file by filename")
    @ApiResponse(responseCode = "200", description = "PDF file content",
            content = @Content(mediaType = "application/pdf"))
    @ApiResponse(responseCode = "404", description = "File not found")
    @MediaResourceBinding
    public static StreamingOutput getPDFMediaItemContent(@PathParam("filename") String filename, @Context HttpServletResponse response)
            throws ContentNotFoundException {
        String decFilename = StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename));
        Path path = Paths.get(
                DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder(),
                decFilename);
        if (Files.exists(path)) {
            return new StreamingOutput() {

                @Override
                public void write(OutputStream out) throws IOException, WebApplicationException {
                    try (InputStream in = Files.newInputStream(path)) {
                        IOUtils.copy(in, out);
                    }
                }
            };
        }
        throw new ContentNotFoundException("File " + path + " not found in file system");
    }

    /**
     * Serves a CMS media SVG file.
     *
     * @param filename name of the SVG file to serve
     * @param response servlet response that receives the sandboxing headers
     * @return the unchanged file content
     * @throws ContentNotFoundException if the file does not exist
     * @should set sandbox and nosniff headers
     */
    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE_SVG)
    @Produces("image/svg+xml")
    @CORSBinding
    @Operation(tags = { "cms" }, summary = "Serve a CMS media SVG file by filename")
    @ApiResponse(responseCode = "200", description = "SVG image content",
            content = @Content(mediaType = "image/svg+xml"))
    @ApiResponse(responseCode = "404", description = "File not found")
    @MediaResourceBinding
    public static StreamingOutput getSvgContent(@PathParam("filename") String filename, @Context HttpServletResponse response)
            throws ContentNotFoundException {
        String decFilename = StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename));
        Path path = Paths.get(
                DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder(),
                decFilename);
        if (Files.exists(path)) {
            // Uploaded SVG may contain script; opened as a top-level document it must not run in the viewer origin
            response.setHeader(HEADER_CONTENT_SECURITY_POLICY, CSP_SANDBOX);
            response.setHeader(HEADER_X_CONTENT_TYPE_OPTIONS, NOSNIFF);
            return new StreamingOutput() {

                @Override
                public void write(OutputStream out) throws IOException, WebApplicationException {
                    try (InputStream in = Files.newInputStream(path)) {
                        IOUtils.copy(in, out);
                    }
                }
            };
        }
        throw new ContentNotFoundException("File " + path + " not found in file system");
    }

    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE_ICO)
    @Produces("image/x-icon")
    @CORSBinding
    @Operation(tags = { "cms" }, summary = "Serve a CMS media ICO file by filename")
    @ApiResponse(responseCode = "200", description = "ICO image content",
            content = @Content(mediaType = "image/x-icon"))
    @ApiResponse(responseCode = "404", description = "File not found")
    @MediaResourceBinding
    public static StreamingOutput getIcoContent(@PathParam("filename") String filename, @Context HttpServletResponse response)
            throws ContentNotFoundException {
        String decFilename = StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename));
        Path path = Paths.get(
                DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder(),
                decFilename);
        if (Files.exists(path)) {
            return new StreamingOutput() {

                @Override
                public void write(OutputStream out) throws IOException, WebApplicationException {
                    try (InputStream in = Files.newInputStream(path)) {
                        IOUtils.copy(in, out);
                    }
                }
            };
        }
        throw new ContentNotFoundException("File " + path + " not found in file system");
    }

    /**
     * Serves a CMS media WebP file as-is. WebP is not supported by the IIIF image server, so these files bypass
     * {@link CMSMediaImageResource}.
     *
     * @param filename name of the WebP file in the CMS media folder
     * @param response servlet response
     * @return {@link StreamingOutput} writing the file content
     * @throws ContentNotFoundException if the file does not exist
     */
    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE_WEBP)
    @Produces("image/webp")
    @CORSBinding
    @Operation(tags = { "cms" }, summary = "Serve a CMS media WebP file by filename")
    @ApiResponse(responseCode = "200", description = "WebP image content",
            content = @Content(mediaType = "image/webp"))
    @ApiResponse(responseCode = "404", description = "File not found")
    @MediaResourceBinding
    public static StreamingOutput getWebpContent(@PathParam("filename") String filename, @Context HttpServletResponse response)
            throws ContentNotFoundException {
        String decFilename = StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename));
        Path path = Paths.get(
                DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder(),
                decFilename);
        if (Files.exists(path)) {
            return new StreamingOutput() {

                @Override
                public void write(OutputStream out) throws IOException, WebApplicationException {
                    try (InputStream in = Files.newInputStream(path)) {
                        IOUtils.copy(in, out);
                    }
                }
            };
        }
        throw new ContentNotFoundException("File " + path + " not found in file system");
    }

    // MediaDeliveryService streams the payload directly onto the injected HttpServletResponse,
    // so this method returns void: Jersey must not write an extra (empty) String body on top of
    // the already-committed response.
    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE_VIDEO)
    @Operation(tags = { "cms" }, summary = "Serve a CMS media video file by filename")
    @ApiResponse(responseCode = "200", description = "Video content streamed via HTTP range requests")
    @ApiResponse(responseCode = "404", description = "Video file not found")
    @ApiResponse(responseCode = "500", description = "Error accessing the media resource")
    public void serveVideoContent(@PathParam("filename") String filename)
            throws PresentationException, WebApplicationException {
        Path cmsMediaFolder = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder());
        Path file = cmsMediaFolder.resolve(StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename)));
        serveMediaContent("video", file);
    }

    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE_AUDIO)
    @Operation(tags = { "cms" }, summary = "Serve a CMS media audio file by filename")
    @ApiResponse(responseCode = "200", description = "Audio content streamed via HTTP range requests")
    @ApiResponse(responseCode = "404", description = "Audio file not found")
    @ApiResponse(responseCode = "500", description = "Error accessing the media resource")
    public void serveAudioContent(@PathParam("filename") String filename)
            throws PresentationException, WebApplicationException {
        Path cmsMediaFolder = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder());
        Path file = cmsMediaFolder.resolve(StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename)));
        serveMediaContent("audio", file);
    }

    /**
     * getMediaItemContent.
     *
     * @param filename name of the HTML file to serve
     * @param response servlet response that receives the sandboxing headers
     * @return File contents as HTML
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should set sandbox and nosniff headers
     */
    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE_HTML)
    @Produces({ MediaType.TEXT_HTML })
    @Operation(tags = { "cms" }, summary = "Serve a CMS media HTML file by filename")
    @ApiResponse(responseCode = "200", description = "HTML file content",
            content = @Content(mediaType = MediaType.TEXT_HTML))
    @ApiResponse(responseCode = "404", description = "File not found")
    @ApiResponse(responseCode = "500", description = "Error reading the file")
    public static String getMediaItemContent(@PathParam("filename") String filename, @Context HttpServletResponse response)
            throws ContentNotFoundException {

        String decFilename = StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename));
        decFilename = Paths.get(decFilename).getFileName().toString(); // Make sure filename doesn't inject a path traversal
        Path cmsMediaFolder = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder());
        Path path = Paths.get(cmsMediaFolder.toAbsolutePath().toString(), decFilename);

        try {
            if (Files.isRegularFile(path) && FileUtils.directoryContains(cmsMediaFolder.toFile(), path.toFile())) {
                // Uploaded HTML may contain script; opened as a top-level document it must not run in the viewer origin.
                // fetch() consumers that embed the fragment are not affected by the sandbox.
                response.setHeader(HEADER_CONTENT_SECURITY_POLICY, CSP_SANDBOX);
                response.setHeader(HEADER_X_CONTENT_TYPE_OPTIONS, NOSNIFF);
                String encoding = "windows-1252";
                String ret = FileTools.getStringFromFile(path.toFile(), encoding, StringTools.DEFAULT_ENCODING);
                return StringTools.renameIncompatibleCSSClasses(ret);

            }
        } catch (FileNotFoundException e) {
            logger.debug(e.getMessage());
        } catch (IOException e) {
            logger.error(e.getMessage(), e);
        }
        throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
    }

    /**
     * Return the media item for the given filename. If no matching media item exists, return a not-found status code
     *
     * @param filename name of the CMS media file to look up
     * @return an HTTP response containing the CMS media item metadata as JSON, or a 404 response if no item was found for the given filename
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_ITEM_BY_FILE)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(tags = { "cms" }, summary = "Get the CMS media item associated with the given filename")
    @ApiResponse(responseCode = "200", description = "Media item found for the given filename")
    @ApiResponse(responseCode = "404", description = "No media item found for the given filename")
    public Response validateUploadMediaFiles(@PathParam("filename") String filename) throws DAOException {

        CMSMediaItem item =
                DataManager.getInstance().getDao().getCMSMediaItemByFilename(StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename)));
        if (item != null) {
            MediaItem jsonItem = new MediaItem(item, servletRequest);
            return Response.status(Status.OK).entity(jsonItem).build();
        }
        return Response.status(Status.NOT_FOUND).entity("{}").build();
    }

    /**
     * List all uploaded media files, optionally paginated.
     *
     * <p>The default values keep the endpoint backwards-compatible with existing consumers that
     * fetched the unbounded list: when no parameters are supplied, the full list is returned.
     * Clients that opt in by sending {@code first} / {@code count} get a paginated slice.
     *
     * <p><b>Note:</b> {@link Files#list(Path)} returns entries in an undefined order, so a slice
     * is not guaranteed to be stable across calls. The pagination here protects against
     * unbounded responses, not against ordering changes.
     *
     * @param first zero-based index of the first entry to return; must be {@code >= 0}
     * @param count maximum number of entries to return; must be {@code >= 0}
     * @return paginated list of CMS media file names
     * @throws PresentationException when the media folder cannot be read
     * @should reject negative first
     * @should reject negative count
     */
    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(tags = { "cms" }, summary = "List all uploaded CMS media files",
            description = "Optional 'first' and 'count' query parameters paginate the response;"
                    + " omitting both returns the full list. File order is filesystem-dependent.")
    @ApiResponse(responseCode = "200", description = "List of CMS media filenames")
    @ApiResponse(responseCode = "400", description = "Negative pagination parameter")
    @ApiResponse(responseCode = "401", description = "Not authorized")
    @ApiResponse(responseCode = "500", description = "Error reading the media folder")
    @UserLoggedInBinding
    @SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
    public List<String> getAllFiles(
            @Parameter(description = "Zero-based index of the first entry to return.",
                    schema = @Schema(minimum = "0", defaultValue = "0")) @QueryParam("first") @DefaultValue("0") int first,
            // "2147483647" == Integer.MAX_VALUE; annotation values must be compile-time
            // constants. Keep both occurrences in sync.
            @Parameter(description = "Maximum number of entries to return. Defaults to Integer.MAX_VALUE to preserve"
                    + " the historic unbounded behavior; clients that paginate should set an explicit count.",
                    schema = @Schema(minimum = "0", defaultValue = "2147483647")) @QueryParam("count") @DefaultValue("2147483647") int count)
            throws PresentationException {
        if (first < 0) {
            throw new BadRequestException("first must be >= 0 but was " + first);
        }
        if (count < 0) {
            throw new BadRequestException("count must be >= 0 but was " + count);
        }
        Path cmsMediaFolder = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder());
        try {
            return listMediaFilenames(cmsMediaFolder, first, count);
        } catch (IOException e) {
            throw new PresentationException("Failed to read uploaded files: " + e.toString());
        }
    }

    /**
     * Lists regular file names in {@code folder}, applying {@code first}/{@code count} pagination
     * over the (filesystem-order) entries.
     *
     * <p>{@link Files#list(Path)} is lazy; {@code skip}/{@code limit} short-circuit the stream so
     * large folders do not need to be materialized when a small page is requested.
     *
     * @param folder directory to list
     * @param first zero-based index of the first entry to return
     * @param count maximum number of entries to return
     * @return filenames as a list (filesystem order)
     * @throws IOException if the directory cannot be opened
     * @should respect first and count parameters
     * @should return empty list when count is zero
     */
    static List<String> listMediaFilenames(Path folder, int first, int count) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(Files::isRegularFile)
                    .skip(first)
                    .limit(count)
                    .map(Path::getFileName)
                    .map(Path::toString)
                    .collect(Collectors.toList());
        }
    }

    @Hidden
    @DELETE
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(tags = { "cms" }, summary = "Delete all CMS media files (not supported)")
    @ApiResponse(responseCode = "400", description = "Operation not supported")
    @ApiResponse(responseCode = "401", description = "Not authorized")
    @AuthorizationBinding
    @SecurityRequirement(name = AuthorizationFilter.SECURITY_SCHEME_TOKEN)
    public void deleteAllFiles() throws IllegalRequestException {
        throw new IllegalRequestException("Deleting cms media files is not supported via REST");
    }

    @Hidden
    @DELETE
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(tags = { "cms" }, summary = "Delete a CMS media file by filename (not supported)")
    @ApiResponse(responseCode = "400", description = "Operation not supported")
    @ApiResponse(responseCode = "401", description = "Not authorized")
    @AuthorizationBinding
    @SecurityRequirement(name = AuthorizationFilter.SECURITY_SCHEME_TOKEN)
    public void deleteFile() throws IllegalRequestException {
        throw new IllegalRequestException("Deleting cms media files is not supported via REST");
    }

    /**
     * Fallback GET handler for filenames that do NOT match the image extension pattern handled by
     * {@link CMSMediaImageResource}. CMSMediaImageResource only matches filenames with image
     * extensions (jpg, png, tif, gif, jp2); any other filename reaches this handler.
     *
     * <p>Returns 400 so that schemathesis receives the correct error code instead of 405 Method Not
     * Allowed (which JAX-RS would return if no GET handler existed for this path).
     *
     * @param filename the requested filename
     * @return never returns normally; always throws {@link IllegalRequestException}
     */
    @Hidden
    @GET
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES_FILE)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(hidden = true)
    public jakarta.ws.rs.core.Response getInvalidFilename(
            @PathParam("filename") String filename) throws IllegalRequestException {
        throw new IllegalRequestException("Invalid filename: must be an image file with a supported extension (jpg, png, tif, gif, jp2, webp)");
    }

    /**
     * May receive a file from a multipart form and saves the file in the cms media folder.
     *
     * @param enabled whether the uploaded media item should be enabled
     * @param filename target filename for the uploaded file
     * @param uploadedInputStream input stream carrying the file content
     * @param fileDetail multipart form metadata for the uploaded file
     * @return an ACCEPTED response if the upload was successful, a FORBIDDEN response if no user is registered in the html session or the user does
     *         not have rights to upload media, or a CONFLICT response if a file of the same name already exists in the cms media foler
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should refuse upload by user without cms rights
     * @should refuse upload without user
     * @should reject file types outside the media filter
     */
    @Hidden
    @POST
    @jakarta.ws.rs.Path(CMS_MEDIA_FILES)
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    // CSRF protection: multipart/form-data is a CORS "simple request" and bypasses preflight,
    // so the Origin/Referer allowlist filter (CSRFRequestFilter) is the only browser-side guard
    // available when webapi.csrf is enabled. Existing 403 already covers the rejection code.
    @CSRFGuarded
    @Operation(tags = { "cms" }, summary = "Upload a CMS media file")
    @RequestBody(content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA))
    @ApiResponse(responseCode = "200", description = "File uploaded successfully")
    @ApiResponse(responseCode = "401", description = "Not authorized")
    @ApiResponse(responseCode = "403",
            description = "User does not have permission to upload media files, or CSRF protection violated (when webapi.csrf is enabled)")
    @ApiResponse(responseCode = "415", description = "File extension is not an accepted CMS media type")
    @ApiResponse(responseCode = "500", description = "Error saving the uploaded file")
    @UserLoggedInBinding
    @SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
    public Response
            uploadMediaFiles(@DefaultValue("true") @FormDataParam("enabled") boolean enabled, @FormDataParam("filename") String filename,
                    @FormDataParam("file") InputStream uploadedInputStream, @FormDataParam("file") FormDataContentDisposition fileDetail)
                    throws DAOException {

        if (uploadedInputStream == null) {
            return Response.status(Status.NOT_ACCEPTABLE).entity("Upload stream is null").build();
        }
        Path cmsMediaFolder = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder());
        // Sanitize to ASCII so that non-ASCII characters (e.g. en-dash) do not end up in the
        // Content-Location HTTP header, where Tomcat would reject them with IllegalArgumentException
        Path mediaFile = cmsMediaFolder.resolve(
                StringTools.sanitizeFilenameToAscii(StringTools.cleanUserGeneratedData(StringTools.decodeUrl(filename))));
        if (!CmsMediaBean.isSupportedMediaFileName(mediaFile.getFileName().toString())) {
            return Response.status(Status.UNSUPPORTED_MEDIA_TYPE).entity("Unsupported media file type").build();
        }
        try {
            User user = UserLoggedInFilter.getCurrentUser(servletRequest).orElse(null);
            Optional<CMSCategory> requiredCategory = getRequiredCategoryForUser(user);

            // Idempotent and atomic; replaces previous exists()+createDirectory() pattern
            // and additionally creates missing intermediate directories.
            Files.createDirectories(cmsMediaFolder);

            CMSMediaItem item = null;
            if (Files.exists(mediaFile)) {
                //re-uploading existing file. Replace file in existing MediaItem
                item = DataManager.getInstance().getDao().getCMSMediaItemByFilename(mediaFile.getFileName().toString());
                checkMayReplace(user, item, mediaFile);
            }
            // Defense-in-depth (CWE-59): use OS-enforced NOFOLLOW open via the helper.
            // The previous Files.copy(...) call followed symlinks at the target and could
            // be abused to overwrite files outside the CMS media folder if an attacker had
            // write access to the configured media folder path.
            FileTools.copyRejectingSymlinks(uploadedInputStream, mediaFile);

            if (Files.exists(mediaFile) && Files.size(mediaFile) > 0) {
                logger.debug("Successfully downloaded file {}", mediaFile);
                //upload successful. TODO: check file integrity?
                if (item == null) {
                    item = createMediaItem(mediaFile);
                    requiredCategory.ifPresent(item::addCategory);
                    DataManager.getInstance().getDao().addCMSMediaItem(item);
                } else {
                    item.setFileName(mediaFile.getFileName().toString());
                    DataManager.getInstance().getDao().updateCMSMediaItem(item);
                    removeFromImageCache(item, cacheManager);
                }
                MediaItem jsonItem = new MediaItem(item, servletRequest);
                return Response.status(Status.OK).entity(jsonItem).build();
            }
            String message = Messages.translate("admin__media_upload_error", servletRequest.getLocale(), mediaFile.getFileName().toString());
            // CWE-367: atomic single-syscall delete replaces previous exists()+delete() TOCTOU.
            Files.deleteIfExists(mediaFile);
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity(message).build();
        } catch (AccessDeniedException e) {
            return Response.status(Status.FORBIDDEN).entity(e.getMessage()).build();
        } catch (FileAlreadyExistsException e) {
            String message =
                    Messages.translate("admin__media_upload_error_exists", servletRequest.getLocale(), mediaFile.getFileName().toString());
            return Response.status(Status.CONFLICT).entity(message).build();
        } catch (IOException | DAOException e) {
            logger.error("Error uploading media file", e);
            String message = Messages.translate("admin__media_upload_error", servletRequest.getLocale(), mediaFile.getFileName().toString(),
                    e.getMessage());
            return Response.status(Status.INTERNAL_SERVER_ERROR).entity(message).build();
        }
    }

    /**
     * @param item the CMS media item to evict from cache
     * @param cacheManager the content server cache manager to use
     */
    public static void removeFromImageCache(CMSMediaItem item, ContentServerCacheManager cacheManager) {
        String identifier =
                DataManager.getInstance().getConfiguration().getCmsMediaFolder() + "_" + item.getFileName().replace(".", "-").replaceAll("\\s", "");
        new CacheUtils(cacheManager).deleteFromCache(identifier, true, true);
    }

    /**
     * Return an Optional containing a {@link CMSCategory} for which the user has access rights if the user in a CmsAdmin but has limited category
     * rights If the user has unlimited category rights, return an empty optional.
     *
     * @param user the logged-in user to check category rights for; may be null
     * @return Optional<CMSCategory>
     * @throws DAOException
     * @throws AccessDeniedException if there is no user, the user has no CMS rights or is not allowed to use any categories whatsoever
     */
    private static Optional<CMSCategory> getRequiredCategoryForUser(User user) throws DAOException, AccessDeniedException {
        if (user == null) {
            throw new AccessDeniedException("No user found; media files may only be uploaded by logged-in CMS users");
        }
        if (!user.isCmsAdmin()) {
            throw new AccessDeniedException("The user " + user + " has no permission to upload media files");
        }
        if (!user.hasPrivilegeForAllCategories()) {
            List<CMSCategory> allowedCategories = user.getAllowedCategories(DataManager.getInstance().getDao().getAllCategories());
            if (!allowedCategories.isEmpty()) {
                return Optional.of(allowedCategories.get(0));
            }
            throw new AccessDeniedException("The user " + user + " has no rights to any categories and may therefore not upload any media files");
        }
        return Optional.empty();
    }

    /**
     * Checks whether the given user may replace an existing media file: the existing media item must belong to a category of the user, and a
     * file without media item may only be replaced by users with rights for all categories.
     *
     * @param user current user (a CMS user, see {@link #getRequiredCategoryForUser(User)})
     * @param item existing media item of the file; null if the file has no media item
     * @param mediaFile existing media file
     * @throws DAOException if the categories cannot be loaded
     * @throws AccessDeniedException if the user may not replace the file
     */
    private static void checkMayReplace(User user, CMSMediaItem item, Path mediaFile) throws DAOException, AccessDeniedException {
        if (item == null) {
            logger.warn("Found existing media file without media item entry in database: {}", mediaFile.getFileName());
            if (!user.hasPrivilegeForAllCategories()) {
                throw new AccessDeniedException("The user " + user + " may not replace the file " + mediaFile.getFileName());
            }
        } else if (!item.mayBeReplacedBy(user)) {
            throw new AccessDeniedException("The user " + user + " may not replace the media item " + item.getId());
        }
    }

    /**
     * createMediaItem.
     *
     * @param filePath path to the uploaded media file
     * @return a new CMSMediaItem initialized with the filename and empty metadata for all configured locales
     */
    public CMSMediaItem createMediaItem(Path filePath) {
        CMSMediaItem item = new CMSMediaItem();
        item.setFileName(filePath.getFileName().toString());
        for (Locale locale : CmsBean.getAllLocales()) {
            CMSMediaItemMetadata metadata = new CMSMediaItemMetadata();
            metadata.setLanguage(locale.getLanguage());
            item.addMetadata(metadata);
        }
        return item;
    }

    private void serveMediaContent(String type, Path file) throws PresentationException, WebApplicationException {
        String mimeType = type + "/" + FilenameUtils.getExtension(file.getFileName().toString());

        if (Files.isRegularFile(file)) {
            logger.debug("Video file: {} ({} bytes)", file.toAbsolutePath(), file.toFile().length());
            try {
                new MediaDeliveryService().processRequest(servletRequest, servletResponse, file.toAbsolutePath().toString(), mimeType);
            } catch (IOException e) {
                throw new PresentationException("Error accessing media resource", e);
            }
        } else {
            logger.error("File '{}' not found.", file.toAbsolutePath());
            throw new NotFoundException();
        }
    }

}
