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
package io.goobi.viewer.api.rest.v1.records;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_ALTO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_ALTO_ZIP;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_ANNOTATIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CMDI_LANG;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_COMMENTS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_JSON;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LAYER;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LAYOUT_TAGS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_LAYOUT_TAGS_INDEX;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_MANIFEST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_MANIFEST_AUTOCOMPLETE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_MANIFEST_SEARCH;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_METADATA_SOURCE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_NER_TAGS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PLAINTEXT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PLAINTEXT_ZIP;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PODCAST_FEED;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PODLOVE_EPISODE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RIS_FILE;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RIS_TEXT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_TEI;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_TEI_LANG;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_TEI_ZIP;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_TOC;

import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Locale;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.jdom2.Document;
import org.json.JSONObject;

import de.intranda.api.annotation.IAnnotationCollection;
import de.intranda.api.annotation.wa.collection.AnnotationCollection;
import de.intranda.api.annotation.wa.collection.AnnotationPage;
import de.intranda.api.iiif.presentation.IPresentationModelElement;
import de.intranda.api.iiif.presentation.v2.AnnotationList;
import de.intranda.api.iiif.presentation.v2.Collection2;
import de.intranda.api.iiif.presentation.v2.Layer;
import de.intranda.api.iiif.presentation.v2.Manifest2;
import de.intranda.api.iiif.search.AutoSuggestResult;
import de.intranda.api.iiif.search.SearchResult;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.api.rest.bindings.AccessRightsBinding;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.ApiPath;
import io.goobi.viewer.api.rest.bindings.AuthorizationBinding;
import io.goobi.viewer.api.rest.bindings.IIIFPresentationBinding;
import io.goobi.viewer.api.rest.bindings.MediaFileBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.filters.FilterTools;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.model.LayoutTagIndex;
import io.goobi.viewer.api.rest.model.ner.DocumentReference;
import io.goobi.viewer.api.rest.resourcebuilders.AnnotationsResourceBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.IIIFPresentation2ResourceBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.LayoutTagBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.LayoutTagIndexBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.NERBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.PodcastFeedResourceBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.PodloveEpisodeResourceBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.RisResourceBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.TextResourceBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.TocResourceBuilder;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.IndexerTools;
import io.goobi.viewer.controller.JsonTools;
import io.goobi.viewer.controller.MetsFilter;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.XmlTools;
import io.goobi.viewer.controller.json.JsonMetadataConfiguration;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.iiif.presentation.v2.builder.BuildMode;
import io.goobi.viewer.model.iiif.presentation.v2.builder.OpenAnnotationBuilder;
import io.goobi.viewer.model.iiif.presentation.v2.builder.WebAnnotationBuilder;
import io.goobi.viewer.model.iiif.search.IIIFSearchBuilder;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.api.rest.filters.AuthorizationFilter;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * REST resource providing record metadata, IIIF manifests, full-text, and various export formats for digitized records.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(RECORDS_RECORD)
@ViewerRestServiceBinding
@CORSBinding
public class RecordResource {

    private static final Logger logger = LogManager.getLogger(RecordResource.class);
    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;
    @Context
    private ContainerRequestContext requestContext;
    @Inject
    private ApiUrls urls;

    private final String pi;
    private final TextResourceBuilder builder = new TextResourceBuilder();

    private static Thread deleteRecordThread = null;

    public RecordResource(@Context HttpServletRequest request,
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi) {
        // Reject PIs that contain characters illegal in file-system URI paths before any
        // file-system access occurs, to prevent ContentLib path injection (e.g. space, pipe,
        // null byte via double-encoding). BadRequestException (HTTP 400) is an unchecked
        // WebApplicationException that Jersey maps to 400 before invoking the endpoint.
        validatePi(pi);
        this.pi = pi;
        request.setAttribute(FilterTools.ATTRIBUTE_PI, pi);
    }

    /**
     * Returns the RIS citation for the record as a downloadable file attachment.
     *
     * <p>The response carries a {@code Content-Disposition} header naming the file {@code <pi>_<logid>.ris}; the citation
     * text itself is identical to that returned by {@link #getRISAsText()}. Records whose access conditions deny the list
     * privilege are reported as not found rather than forbidden.
     *
     * @return the RIS citation for the record as plain text
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no record exists for the given identifier, or the
     *             caller lacks the list privilege for it
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_RIS_FILE)
    @Produces({ MediaType.TEXT_PLAIN })
    @Operation(tags = { "records" }, summary = "Download ris as file",
            description = "The response sets a Content-Disposition header so the RIS citation downloads as an attachment named"
                    + " <pi>_<logid>.ris; the citation text is otherwise identical to that returned by /ris.txt. Records whose access"
                    + " conditions deny the list privilege are reported as not found rather than forbidden.")
    @ApiResponse(responseCode = "200", description = "RIS citation downloaded as plain text file", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    public String getRISAsFile()
            throws PresentationException, IndexUnreachableException, DAOException, ContentLibException {

        StructElement se = getStructElement(pi);
        String fileName = se.getPi() + "_" + se.getLogid() + ".ris";
        servletResponse.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + fileName + "\"");
        return new RisResourceBuilder(servletRequest, servletResponse).getRIS(se);
    }

    /**
     * Returns the RIS citation for the record as plain text, without triggering a browser download.
     *
     * <p>The citation content is produced by the same builder as {@link #getRISAsFile()}; this endpoint merely omits the
     * {@code Content-Disposition} attachment header set by the file variant. Records whose access conditions deny the
     * list privilege are reported as not found rather than forbidden.
     *
     * @return the RIS citation for the record as plain text
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no record exists for the given identifier, or the
     *             caller lacks the list privilege for it
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should return non null result
     * @should return 404 for given input
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_RIS_TEXT)
    @Produces({ MediaType.TEXT_PLAIN })
    @Operation(tags = { "records" }, summary = "Get ris as text",
            description = "The citation content is produced by the same builder as the file-download variant at /ris; this operation merely"
                    + " omits the Content-Disposition header. Records whose access conditions deny the list privilege are reported as not"
                    + " found rather than forbidden.")
    @ApiResponse(responseCode = "200", description = "RIS citation as plain text", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    public String getRISAsText()
            throws PresentationException, IndexUnreachableException, ContentNotFoundException, DAOException {
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        StructElement se = getStructElement(pi);
        return new RisResourceBuilder(servletRequest, servletResponse).getRIS(se);
    }

    /**
     * Returns the table of contents of the record as an indented plain-text tree.
     *
     * <p>Generating the table of contents requires the metadata-download privilege for the record; each hierarchy level
     * in the returned text is indented by five characters.
     *
     * @return the table of contents as indented plain text
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the record does not exist or access to it is denied
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_TOC)
    @Produces({ MediaType.TEXT_PLAIN })
    @Operation(tags = { "records" }, summary = "Get table of contents of records",
            description = "Access requires the metadata-download privilege for the record; each hierarchy level in the returned text is"
                    + " indented by five characters.")
    @ApiResponse(responseCode = "200", description = "Table of contents as plain text", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    public String getTOCAsText()
            throws PresentationException, IndexUnreachableException, ContentNotFoundException, DAOException, ViewerConfigurationException {
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        return new TocResourceBuilder(servletRequest, servletResponse).getToc(pi);
    }

    /**
     * Returns all crowdsourcing annotations attached to any page of the record, combined into a single collection.
     *
     * <p>Annotations are collected across every page of the record and returned as one flat, unpaginated list. The
     * {@code format} parameter selects the serialization: Open Annotation when it is {@code oa}, W3C Web Annotation
     * otherwise.
     *
     * @param format annotation format of the response. If it is 'oa' the comments will be delivered as OpenAnnotations, otherwise as
     *            W3C-Webannotations
     * @return the annotation collection or list for the record, in the requested format
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_ANNOTATIONS)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records", "annotations" }, summary = "List annotations for a record",
            description = "Annotations are collected across every page of the record and returned as one combined, unpaginated list. The"
                    + " format query parameter switches between the W3C Web Annotation and Open Annotation serializations of the same data.")
    @ApiResponse(responseCode = "200", description = "Annotation collection for the record",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(oneOf = { AnnotationList.class, AnnotationPage.class })))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    public IAnnotationCollection getAnnotationsForRecord(
            @Parameter(
                    description = "annotation format of the response. If it is 'oa' the comments will be delivered as OpenAnnotations,"
                            + " otherwise as W3C-Webannotations") @QueryParam("format") String format)
            throws DAOException {

        ApiPath apiPath = urls.path(RECORDS_RECORD, RECORDS_ANNOTATIONS).params(pi);
        if ("oa".equalsIgnoreCase(format)) {
            URI uri = URI.create(apiPath.query("format", "oa").build());
            return new OpenAnnotationBuilder(urls).getCrowdsourcingAnnotationCollection(uri, pi, false, servletRequest);
        }
        URI uri = URI.create(apiPath.build());
        return new WebAnnotationBuilder(urls).getCrowdsourcingAnnotationCollection(uri, pi, false, servletRequest);
    }

    /**
     * Returns the user comments for the record as an annotation collection or list.
     *
     * <p>Comments are stored separately from crowdsourcing annotations. Both formats return every comment for the
     * record: the default W3C Web Annotation format wraps them in an {@code AnnotationCollection} whose first (and only)
     * {@code AnnotationPage} already contains all of them, while the Open Annotation format ({@code format=oa}) returns
     * them directly as a flat {@code AnnotationList} with no paging envelope.
     *
     * @param format annotation format of the response. If it is 'oa' the comments will be delivered as OpenAnnotations, otherwise as
     *            W3C-Webannotations
     * @return the comment collection or list for the record, in the requested format
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_COMMENTS)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records", "annotations" }, summary = "List comments for a record",
            description = "Comments are stored separately from crowdsourcing annotations. Both formats return every comment for the"
                    + " record: the default W3C format wraps them in a collection whose first page already contains all of them, while the"
                    + " Open Annotation format (format=oa) returns them directly as a flat list with no paging envelope.")
    @ApiResponse(responseCode = "200", description = "Annotation collection of comments for the record",
            content = @Content(mediaType = MediaType.APPLICATION_JSON,
                    schema = @Schema(oneOf = { AnnotationList.class, AnnotationCollection.class })))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    public IAnnotationCollection getCommentsForRecord(
            @Parameter(
                    description = "annotation format of the response. If it is 'oa' the comments will be delivered as OpenAnnotations,"
                            + " otherwise as W3C-Webannotations") @QueryParam("format") String format)
            throws DAOException {

        ApiPath apiPath = urls.path(RECORDS_RECORD, RECORDS_COMMENTS).params(pi);
        if ("oa".equalsIgnoreCase(format)) {
            URI uri = URI.create(apiPath.query("format", "oa").build());
            return new AnnotationsResourceBuilder(urls, servletRequest).getOAnnotationListForRecordComments(pi, uri);
        }

        URI uri = URI.create(apiPath.build());
        return new AnnotationsResourceBuilder(urls, servletRequest).getWebAnnotationCollectionForRecordComments(pi, uri);
    }

    /**
     * Returns one page of the paginated Web Annotation collection of comments for the record.
     *
     * <p>Page numbers are 1-based. A record with no comments at all is reported as not found, since there is then no
     * valid page to return.
     *
     * @param page Page number (1-based)
     * @return the requested page of the comment collection
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException if the page number is less than 1
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the record has no comments
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_COMMENTS + "/{page}")
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Get a page of comments for a record", tags = { "records", "annotations" },
            description = "A record with no comments at all is reported as not found (404), since there is then no valid page to return;"
                    + " requesting a page number below 1 is rejected with 400.")
    @ApiResponse(responseCode = "200", description = "Annotation page containing comments", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "If the page number is less than 1")
    @ApiResponse(responseCode = "404", description = "No record found or no comments for the given identifier")
    public AnnotationPage getCommentPageForRecord(
            // Page numbers are 1-based; document minimum in schema so clients and schemathesis know 0 is invalid
            @Parameter(description = "Page number (1-based)",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @PathParam("page") Integer page)
            throws DAOException, IllegalRequestException, ContentNotFoundException {

        URI uri = URI.create(urls.path(RECORDS_RECORD, RECORDS_COMMENTS).params(pi).build());
        return new AnnotationsResourceBuilder(urls, servletRequest).getWebAnnotationPageForRecordComments(pi, uri, page);
    }

    /**
     * Returns the record's metadata source file (e.g. METS or LIDO) as originally delivered to the indexer.
     *
     * <p>The source format is taken from the record's indexed metadata and defaults to METS if none is set; the file is
     * read from the record's data repository on disk rather than regenerated from the index. The caller needs the metadata download privilege
     * for the record ({@link AccessRightsBinding}). METS files are filtered with {@link MetsFilter} for everyone except superusers, as in
     * {@link io.goobi.viewer.servlets.MetsResolver}.
     *
     * @return the source file content as XML
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no record is indexed for the given identifier,
     *             or if no source file exists on disk for the record
     * @throws PresentationException if the METS file cannot be filtered
     * @should return non null result
     * @should return 403 if metadata download is not allowed
     * @should filter METS for non superuser
     * @should return 500 if METS filter fails
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_METADATA_SOURCE)
    @Produces({ MediaType.TEXT_XML })
    @AccessRightsBinding({ IPrivilegeHolder.PRIV_DOWNLOAD_METADATA })
    @Operation(tags = { "records" }, summary = "Get record metadata source file",
            description = "The source format (e.g. METS or LIDO) is read from the record's indexed metadata and defaults to METS when"
                    + " unset; the file is served from the record's data repository on disk rather than regenerated from the index."
                    + " Requires the metadata download privilege for the record. METS files are delivered without the metadata that the"
                    + " installation's METS filter removes, unless the caller is a superuser.")
    @ApiResponse(responseCode = "200", description = "Metadata source file content",
            content = @Content(mediaType = MediaType.TEXT_XML, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "403", description = "Metadata download not allowed for the record, or no record found for the given identifier")
    @ApiResponse(responseCode = "404", description = "No source file found for the given record")
    @ApiResponse(responseCode = "500", description = "The METS file could not be filtered")
    public StreamingOutput getSource() throws ContentNotFoundException, PresentationException, IndexUnreachableException {

        StructElement se = getStructElement(pi);

        String format = StringUtils.isNotBlank(se.getSourceDocFormat()) ? se.getSourceDocFormat().toUpperCase(Locale.ROOT)
                : SolrConstants.SOURCEDOCFORMAT_METS;
        String dataRepository = se.getDataRepository();

        Path path = Paths.get(DataFileTools.getSourceFilePath(pi + ".xml", dataRepository, format));
        if (!Files.isRegularFile(path)) {
            throw new ContentNotFoundException("No source file found for " + pi);
        }

        if (MetsFilter.isFilterRequired(format, servletRequest)) {
            // Filter before the response starts, so that a failure delivers nothing instead of the unfiltered file
            Document filtered;
            try {
                filtered = MetsFilter.filter(path);
            } catch (IOException e) {
                logger.error("Cannot filter the METS file of record {}: {}", pi, e.getMessage());
                throw new PresentationException("Cannot deliver the source file of " + pi);
            }
            return out -> {
                try {
                    XmlTools.getXMLOutputter().output(filtered, out);
                } catch (IOException e) {
                    logger.trace(e.getMessage(), e);
                } finally {
                    out.flush();
                    out.close();
                }
            };
        }

        return out -> {
            try (FileInputStream in = new FileInputStream(path.toFile())) {
                FileTools.copyStream(out, in);
            } catch (IOException e) {
                logger.trace(e.getMessage(), e);
            } finally {
                out.flush();
                out.close();
            }
        };
    }

    /**
     * Returns the IIIF Presentation 2.1.1 manifest (or collection, for anchor records) for the record.
     *
     * <p>When the full manifest is requested and the record is configured to delegate to an external IIIF service, the
     * response is instead an HTTP redirect to that service's manifest URL rather than a locally generated manifest.
     *
     * @param mode Build mode for manifest to select type of resources to include. Default is 'iiif' which returns the full IIIF manifest
     *            with all resources. 'thumbs' Does not read width and height of canvas resources and 'iiif_simple' ignores all resources
     *            from files
     * @return the generated manifest or collection, or {@code null} when a redirect to an external manifest was issued instead
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no document exists for the given identifier
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_MANIFEST)
    @Produces({ MediaType.APPLICATION_JSON })
    @ApiResponse(responseCode = "200", description = "IIIF 2.1.1 manifest for the record",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(oneOf = { Manifest2.class, Collection2.class })))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    // 403 is returned by IIIFPresentationRequestFilter when the record is not found in the Solr index
    @ApiResponse(responseCode = "403", description = "Access denied or record not accessible (e.g. record not found in index)")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @Operation(tags = { "records", "iiif" }, summary = "Get IIIF 2.1.1 manifest for record",
            description = "When the record is configured to delegate to an external IIIF service, requesting the default build mode"
                    + " redirects to that service's manifest instead of returning one generated locally. Anchor records (the parent record"
                    + " of a multi-volume work) return a IIIF collection with the volumes added as manifests, rather than a manifest.")
    @IIIFPresentationBinding
    public IPresentationModelElement getManifest(
            @Parameter(
                    description = "Build mode for manifest to select type of resources to include. Default is 'iiif' which returns the full"
                            + " IIIF manifest with all resources. 'thumbs' Does not read width and height of canvas resources and 'iiif_simple'"
                            + " ignores all resources from files") @QueryParam("mode") String mode)
            throws ContentNotFoundException, PresentationException, IndexUnreachableException, URISyntaxException, ViewerConfigurationException,
            DAOException {
        IIIFPresentation2ResourceBuilder b = new IIIFPresentation2ResourceBuilder(urls, servletRequest);
        BuildMode buildMode = getBuildeMode(mode);
        if (BuildMode.IIIF == buildMode) {
            try {
                Optional<URI> forwardURI = b.getManifestBuilder().getExternalManifestURI(pi);
                if (forwardURI.isPresent()) {
                    servletResponse.sendRedirect(forwardURI.get().toString());
                    return null;
                }
            } catch (IOException e) {
                logger.error("Error forwarding manifest url", e);
            }
        }
        return b.getManifest(pi, Collections.emptyList(), buildMode);
    }

    /**
     * Returns a single IIIF annotation layer of the record for the given annotation type.
     *
     * <p>For the layer names {@code tei} and {@code cmdi}, the layer is built directly from the record's TEI or CMDI
     * files; every other name is resolved against the page sequence's annotation lists (e.g. fulltext, ALTO), built the
     * same way as when generating the full manifest. An unrecognized layer name is not validated up front and results in
     * an unmapped server error rather than a client error response.
     *
     * @param layerName Name of the manifest layer
     * @param mode Build mode for manifest to select type of resources to include. Default is 'iiif' which returns the full IIIF manifest
     *            with all resources. 'thumbs' Does not read width and height of canvas resources and 'iiif_simple' ignores all resources
     *            from files
     * @return the IIIF layer for the given record and layer name
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no document exists for the given identifier
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_LAYER)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records", "iiif" }, summary = "Get a layer within a IIIF 2.1.1 manifest",
            description = "The layer name selects the annotation type to return: 'tei' and 'cmdi' are built directly from the record's TEI"
                    + " or CMDI files, while every other name is resolved against the same per-page annotation lists used when generating"
                    + " the full manifest. An unrecognized layer name is not validated and results in an unmapped server error rather than a"
                    + " client error response.")
    @ApiResponse(responseCode = "200", description = "IIIF layer for the given record and layer name",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Layer.class)))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    // 403 is returned by IIIFPresentationRequestFilter when the record is not found in the Solr index
    @ApiResponse(responseCode = "403", description = "Access denied or record not accessible (e.g. record not found in index)")
    @ApiResponse(responseCode = "404", description = "No record or layer found for the given identifiers")
    @IIIFPresentationBinding
    public IPresentationModelElement getLayer(
            @Parameter(description = "Name of the manifest layer") @PathParam("name") String layerName,
            @Parameter(
                    description = "Build mode for manifest to select type of resources to include. Default is 'iiif' which returns the full"
                            + " IIIF manifest with all resources. 'thumbs' Does not read width and height of canvas resources and 'iiif_simple'"
                            + " ignores all resources from files") @QueryParam("mode") String mode)
            throws ContentNotFoundException, PresentationException, IndexUnreachableException, URISyntaxException, ViewerConfigurationException,
            DAOException, IllegalRequestException, IOException {
        IIIFPresentation2ResourceBuilder b = new IIIFPresentation2ResourceBuilder(urls, servletRequest);
        return b.getLayer(pi, layerName);
    }

    /**
     * Returns named-entity tags extracted from the record's ALTO files, grouped into page ranges.
     *
     * <p>Tags are extracted per page from ALTO and grouped into consecutive ranges of {@code stepSize} pages each; pages the
     * requester has no fulltext access to are silently skipped rather than causing an error, but still count towards the
     * page ranges.
     *
     * @param start First page to get tags for
     * @param end Last page to get tags for
     * @param stepSize Number of pages to combine into each group
     * @param type Tag type to consider (person, corporation, event or location)
     * @return the NER tags for the record, grouped by page range
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_NER_TAGS)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records" }, summary = "Get NER tags for a record",
            description = "Tags are extracted from each page's ALTO file and grouped into consecutive ranges of the given step size; pages"
                    + " the requester has no fulltext access to are silently skipped rather than causing an error, but still count towards"
                    + " the page ranges.")
    @ApiResponse(responseCode = "200", description = "NER tags for the given record", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or start, end or step below 1")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public DocumentReference getNERTags(
            @Parameter(description = "First page to get tags for",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @QueryParam("start") Integer start,
            @Parameter(description = "Last page to get tags for",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @QueryParam("end") Integer end,
            @Parameter(description = "Number of pages to combine into each group",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @QueryParam("step") Integer stepSize,
            @Parameter(description = "Tag type to consider (person, corporation, event or location)") @QueryParam("type") String type)
            throws PresentationException, IndexUnreachableException {
        requirePositive("start", start);
        requirePositive("end", end);
        requirePositive("step", stepSize);
        NERBuilder b = new NERBuilder();
        return b.getNERTags(pi, type, start, end, stepSize == null ? 1 : stepSize, servletRequest);
    }

    /**
     * Returns the ALTO layout tags (handwritten annotations, underlines, strikes, marks) of the record, grouped into consecutive page
     * ranges of the given step size; pages the requester has no fulltext access to are skipped but still count towards the ranges.
     *
     * @param start first page order (inclusive), or null
     * @param end last page order (inclusive), or null
     * @param stepSize number of pages per group, at least 1 (default 1)
     * @param label layout-tag LABEL to filter by; null returns all labels
     * @return the layout tags for the record, grouped by page range
     * @should return tag groups for record
     * @should return 400 for step below one
     * @should return 400 for start or end below one
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_LAYOUT_TAGS)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records" }, summary = "Get ALTO layout tags for a record",
            description = "Layout tags (handwritten annotations, underlines, strikes, marks) are read from each page's ALTO file and"
                    + " grouped into consecutive ranges of the given step size; pages the requester has no fulltext access to are"
                    + " skipped but still count towards the page ranges.")
    @ApiResponse(responseCode = "200",
            description = "Layout tags for the given record; an unknown identifier or an empty page range yields an empty document",
            useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or start, end or step below 1")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public DocumentReference getLayoutTags(
            @Parameter(description = "First page to get tags for",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @QueryParam("start") Integer start,
            @Parameter(description = "Last page to get tags for",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @QueryParam("end") Integer end,
            @Parameter(description = "Number of pages to combine into each group",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @QueryParam("step") Integer stepSize,
            @Parameter(description = "Layout-tag label to filter by; omit for all labels") @QueryParam("type") String label)
            throws PresentationException, IndexUnreachableException {
        requirePositive("start", start);
        requirePositive("end", end);
        requirePositive("step", stepSize);
        LayoutTagBuilder b = new LayoutTagBuilder();
        return b.getLayoutTags(pi, label, start, end, stepSize == null ? 1 : stepSize, servletRequest);
    }

    private static void requirePositive(String name, Integer value) {
        if (value != null && value < 1) {
            throw new BadRequestException(name + " must be at least 1, got: " + value);
        }
    }

    /**
     * @return the record-wide layout-tag index
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     * @throws ContentNotFoundException if no record exists for the given identifier
     * @param language language code for the tag names; null resolves to the current locale
     * @should return index with page count
     * @should return 404 for unknown record
     * @should return 404 if record may not be listed
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_LAYOUT_TAGS_INDEX)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records" }, summary = "Get the record-wide index of ALTO layout tags (which tag occurs on which pages)",
            description = "Built from the layout-tag values indexed for each page, so it needs no ALTO parsing. Every tag carries its"
                    + " display name, style class, group and the list of pages it occurs on; the total page count of the record is"
                    + " included so clients can render a page-range overview.")
    @ApiResponse(responseCode = "200", description = "Layout-tag index for the given record (empty tag list without VIEW_FULLTEXT access)",
            useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public LayoutTagIndex getLayoutTagIndex(
            @Parameter(description = "Language of the returned tag names (optional)") @QueryParam("lang") String language)
            throws PresentationException, IndexUnreachableException, DAOException, ContentNotFoundException {
        // A record the request may not list is answered like an unknown one
        SolrDocument doc = IndexAccess.filtered(servletRequest).getFirstDoc("+" + SolrConstants.PI + ":" + ClientUtils.escapeQueryChars(pi), null);
        if (doc == null) {
            throw new ContentNotFoundException("No record found for PI: " + pi);
        }
        StructElement se = new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
        Locale locale = StringUtils.isNotBlank(language) ? Locale.forLanguageTag(language) : null;
        return new LayoutTagIndexBuilder(DataManager.getInstance().getConfiguration(), locale).getLayoutTagIndex(se, servletRequest);
    }

    /**
     * Returns the plain-text transcription of every page of the record within a single text file.
     *
     * <p>Text is assembled from plaintext files where available, falling back to text extracted from ALTO for pages
     * without one. The aggregate size is capped by a configured maximum; a request whose combined text would exceed it is
     * rejected in favor of {@link #getPlaintextAsZip()}. Access requires the list permission for the record; only pages whose own fulltext
     * view permission is granted are included.
     *
     * @return the concatenated plaintext of the record
     * @throws ContentLibException if the aggregate plaintext size exceeds the configured limit
     * @should deliver text of pages with at sign in file name
     * @should return 403 for restricted record
     * @should deliver text of pages that grant the full text when the record denies it
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_PLAINTEXT)
    @MediaFileBinding(kind = MediaFileKind.PLAINTEXT, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ MediaType.TEXT_PLAIN })
    @Operation(tags = { "records" }, summary = "Get entire plaintext of record within a single text file",
            description = "Text is assembled from plaintext files where available, falling back to ALTO-derived text for pages without"
                    + " one. The aggregate size is capped by a configured maximum, beyond which the request is rejected in favor of"
                    + " /plaintext.zip.")
    @ApiResponse(responseCode = "200", description = "Full plaintext of the record", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400",
            description = "Invalid record identifier, or aggregate response would exceed the configured size limit"
                    + " (use /plaintext.zip instead)")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    @CORSBinding
    @IIIFPresentationBinding
    public String getPlaintext() throws PresentationException, IndexUnreachableException, IOException, ContentLibException {
        // Declares ContentLibException so IllegalRequestException raised by the aggregate-size
        // guard in TextResourceBuilder.getFulltext propagates to ContentExceptionMapper (HTTP 400).
        MediaFiles.require(requestContext);
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        TextResourceBuilder b = new TextResourceBuilder();
        return b.getFulltext(pi, servletRequest);
    }

    /**
     * Returns the plain-text transcription of the record as a ZIP archive containing one text file per page.
     *
     * <p>Unlike {@link #getPlaintext()}, there is no aggregate size limit here since each page is written to its own
     * file inside the archive. Access requires the fulltext view permission for the record; only pages whose own fulltext view permission is
     * granted are included.
     *
     * @return a streaming ZIP archive of one text file per page
     * @throws ContentLibException if no text file is found or the archive cannot be written
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_PLAINTEXT_ZIP)
    @MediaFileBinding(kind = MediaFileKind.PLAINTEXT, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ "application/zip" })
    @Operation(tags = { "records" }, summary = "Get entire plaintext of record as a zip archive of text files per page",
            description = "Unlike /plaintext, this endpoint has no aggregate size limit because each page is written to its own file"
                    + " inside the archive.")
    @ApiResponse(responseCode = "200", description = "ZIP archive containing one text file per page",
            content = @Content(mediaType = "application/zip", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public StreamingOutput getPlaintextAsZip()
            throws PresentationException, IndexUnreachableException, IOException, ContentLibException {
        logger.trace("getPlaintextAsZip: {}", pi);
        MediaFiles.require(requestContext);
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
            String filename = pi + "_plaintext.zip";
            servletResponse.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + filename + "\"");
        }

        return builder.getFulltextAsZip(pi, servletRequest);
    }

    /**
     * Returns the concatenated ALTO XML of every page of the record as a single document.
     *
     * <p>The result is not well-formed XML because it repeats the XML declaration and root element once per page; use
     * {@link #getAltoAsZip()} for parsable per-page files. The aggregate size is capped by a configured maximum, beyond
     * which the request is rejected in favor of that endpoint. Access requires the fulltext view permission for the record; only pages whose own
     * fulltext view permission is granted are included.
     *
     * @return the concatenated ALTO document
     * @throws ContentLibException if the aggregate ALTO size exceeds the configured limit
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_ALTO)
    @MediaFileBinding(kind = MediaFileKind.ALTO, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ MediaType.TEXT_XML })
    @Operation(tags = { "records" }, summary = "Get entire alto document for record",
            description = "The response concatenates the ALTO XML of every page, which is not well-formed XML since the declaration and"
                    + " root element repeat once per page; use /alto.zip for parsable per-page files. The aggregate size is capped by a"
                    + " configured maximum, beyond which the request is rejected in favor of that endpoint.")
    @ApiResponse(responseCode = "200", description = "ALTO XML document for the full record", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400",
            description = "Invalid record identifier, or aggregate response would exceed the configured size limit"
                    + " (use /alto.zip instead)")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getAlto() throws PresentationException, IndexUnreachableException, IOException, ContentLibException {
        MediaFiles.require(requestContext);
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }
        return builder.getAltoDocument(pi, servletRequest);
    }

    /**
     * Returns the ALTO XML of the record as a ZIP archive containing one well-formed file per page.
     *
     * <p>Unlike {@link #getAlto()}, there is no aggregate size limit here since each page is written to its own file in
     * the archive. Access requires the fulltext view permission for the record; only pages whose own fulltext view permission is granted are
     * included.
     *
     * @return a streaming ZIP archive of one ALTO file per page
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if no ALTO files exist for the record
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_ALTO_ZIP)
    @MediaFileBinding(kind = MediaFileKind.ALTO, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ "application/zip" })
    @Operation(tags = { "records" }, summary = "Get a zip archive of alto documents per page",
            description = "Unlike /alto, this endpoint has no aggregate size limit because each page is written to its own well-formed"
                    + " ALTO file inside the archive.")
    @ApiResponse(responseCode = "200", description = "ZIP archive containing one ALTO file per page",
            content = @Content(mediaType = "application/zip", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public StreamingOutput getAltoAsZip() throws PresentationException, IndexUnreachableException, IOException, ContentLibException {
        MediaFiles.require(requestContext);
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
            String filename = pi + "_alto.zip";
            servletResponse.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + filename + "\"");
        }

        return builder.getAltoAsZip(pi, servletRequest);
    }

    /**
     * Returns the CMDI document of the record in the requested language.
     *
     * <p>The language must be a configured language code. The file is resolved by the media file resolution (see
     * {@link io.goobi.viewer.api.rest.media.MediaFileResolver#resolve(io.goobi.viewer.api.rest.media.MediaRequest)}); access requires the fulltext
     * view permission for the record.
     *
     * @param language language code
     * @return the CMDI document
     * @throws ContentNotFoundException if the resolved file cannot be read
     * @should return 400 for unknown language
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_CMDI_LANG)
    @MediaFileBinding(kind = MediaFileKind.CMDI, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ MediaType.TEXT_XML })
    @Operation(tags = { "records" }, summary = "Get CMDI record file in the requested language.",
            description = "If possible, directly read a CMDI file associated with the record")
    @ApiResponse(responseCode = "200", description = "CMDI record file in the requested language", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or language code")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No CMDI file found for the given record")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getCmdiLanguage(
            @Parameter(description = "preferred language for the TEI file, in ISO-639 format") @PathParam("lang") final String language)
            throws ContentNotFoundException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }

        return builder.getCmdiDocument(file);
    }

    /**
     * Returns the TEI document of the record in the requested language, or the full texts of its pages converted to TEI if it has none.
     *
     * <p>The language must be a configured language code. The file is resolved by the media file resolution (see
     * {@link io.goobi.viewer.api.rest.media.MediaFileResolver#resolve(io.goobi.viewer.api.rest.media.MediaRequest)}); access requires the fulltext
     * view permission for the record, and converted pages are only included if their own fulltext view permission is granted.
     *
     * @param language language code
     * @return the TEI document
     * @throws PresentationException if the index rejects a query
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws IOException if the full texts cannot be read
     * @throws ContentLibException if no text is found
     * @should return 400 for unknown language
     * @should return 403 for restricted record
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_TEI_LANG)
    @MediaFileBinding(kind = MediaFileKind.TEI, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ MediaType.TEXT_XML })
    @Operation(tags = { "records" }, summary = "Get TEI record file in the requested language.",
            description = "If possible, directly read a TEI file associated with the record, otherwise convert all fulltexts to TEI documents")
    @ApiResponse(responseCode = "200", description = "TEI record file in the requested language", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or language code")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No TEI file found for the given record")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getTeiLanguage(
            @Parameter(description = "preferred language for the TEI file, in ISO-639 format") @PathParam("lang") final String language)
            throws PresentationException, IndexUnreachableException, IOException, ContentLibException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }

        return builder.getTeiDocument(pi, file, servletRequest);
    }

    /**
     * Returns the TEI document of the record in the language of the request locale; see {@link #getTeiLanguage(String)}.
     *
     * @return the TEI document
     * @throws PresentationException if the index rejects a query
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws IOException if the full texts cannot be read
     * @throws ContentLibException if no text is found
     * @should return 403 for restricted record
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_TEI)
    @MediaFileBinding(kind = MediaFileKind.TEI, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ MediaType.TEXT_XML })
    @Operation(tags = { "records" }, summary = "Get text of record in TEI format.",
            description = "If possible, directly read a TEI file associated with the record, otherwise convert all fulltexts to TEI documents")
    @ApiResponse(responseCode = "200", description = "Record text in TEI format", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public String getTei() throws PresentationException, IndexUnreachableException, IOException, ContentLibException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
        }

        return builder.getTeiDocument(pi, file, servletRequest);
    }

    /**
     * Returns the TEI document of the record in the requested language as zip archive; see {@link #getTeiLanguage(String)}.
     *
     * @param language language code; the language of the request locale if missing
     * @return the zip archive
     * @throws PresentationException if the index rejects a query
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws IOException if the full texts cannot be read
     * @throws ContentLibException if no text is found or the archive cannot be written
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_TEI_ZIP)
    @MediaFileBinding(kind = MediaFileKind.TEI, param = MediaFileBinding.NO_FILE_NAME)
    @Produces({ "application/zip" })
    @Operation(tags = { "records" }, summary = "Get text of record in TEI format as a zip file.",
            description = "If possible, directly read a TEI file associated with the record, otherwise convert all fulltexts to TEI documents")
    @ApiResponse(responseCode = "200", description = "ZIP archive of TEI files",
            content = @Content(mediaType = "application/zip", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or language code")
    @ApiResponse(responseCode = "403", description = "Access to this record is restricted")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier")
    @ApiResponse(responseCode = "503", description = MediaFiles.DESCRIPTION_INDEX_UNREACHABLE)
    public StreamingOutput getTeiAsZip(
            @Parameter(description = "preferred language for the TEI file, in ISO-639 format") @QueryParam("lang") final String language)
            throws PresentationException, IndexUnreachableException, IOException, ContentLibException {
        Path file = MediaFiles.require(requestContext).path();
        if (servletResponse != null) {
            servletResponse.setCharacterEncoding(StringTools.DEFAULT_ENCODING);
            String filename = pi + "_tei.zip";
            servletResponse.addHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + filename + "\"");
        }

        return builder.getTeiAsZip(pi, file, servletRequest);
    }

    /**
     * Serves the IIIF Search API of the record's manifest.
     *
     * <p>Depending on the given motivation parameter, fulltext (motivation=painting) and/or crowdsourcing annotations, indexed metadata and
     * user comments together (motivation=non-painting or motivation=describing) may be searched; omitting the parameter searches
     * everything. Fulltext is only searched if the fulltext view permission is granted for the record.
     *
     * @param query The search query; a list of space separated terms. The search is for all complete words which match any of the query terms. Terms
     *            may contain the wildcard character '*' to represent an arbitrary number of characters within the word
     * @param motivation a space separated list of motivations of annotations to search for. Search for the following motivations is implemented:
     *            <ul>
     *            <li>painting: fulltext resources, searched only if the fulltext view permission is granted</li>
     *            <li>non-painting or describing: crowdsourcing annotations, indexed metadata and user comments</li>
     *            </ul>
     * @param date not supported. If this parameter is given, its name is listed in the 'ignored' property of the 'within' property of the answer
     * @param user not supported. If this parameter is given, its name is listed in the 'ignored' property of the 'within' property of the answer
     * @param page the page number for paged result sets. if this is empty, page=1 is assumed
     * @param scope 'annotations' restricts the search to the fulltext of handwritten annotation blocks (configured annotation layout tags); other
     *            values are listed in the 'ignored' property
     * @return a {@link de.intranda.api.iiif.search.SearchResult} containing all annotations matching the query in the 'resources' property
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_MANIFEST_SEARCH)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Search within a IIIF manifest", tags = { "records", "iiif" },
            description = "The motivation parameter selects which resource types are searched: 'painting' searches fulltext, but only"
                    + " if the fulltext view permission is granted for the record, while 'non-painting' or 'describing' together search"
                    + " crowdsourcing annotations, indexed metadata and user comments; omitting the parameter searches everything. The date"
                    + " and user parameters are accepted for IIIF Search API"
                    + " compatibility but are not evaluated; only their names are listed in the response's 'within' object under its 'ignored'"
                    + " property instead. scope=annotations restricts the search to the fulltext of handwritten annotation blocks.")
    @ApiResponse(responseCode = "200", description = "IIIF search result", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or query")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public SearchResult searchInManifest(
            @Parameter(description = "Search query string") @QueryParam("q") String query,
            @Parameter(description = "Space- or plus-separated list of annotation motivations to search")
                    @QueryParam("motivation") String motivation,
            @Parameter(description = "Date filter (not supported; included in 'ignored' property if given)") @QueryParam("date") String date,
            @Parameter(description = "User filter (not supported; included in 'ignored' property if given)") @QueryParam("user") String user,
            @Parameter(description = "Page number for paged result sets (default: 1)") @QueryParam("page") Integer page,
            @Parameter(description = "'annotations' searches only the fulltext of handwritten annotation blocks")
            @QueryParam("scope") String scope)
            throws IndexUnreachableException, PresentationException {
        return new IIIFSearchBuilder(urls, query, pi, servletRequest).setMotivation(motivation)
                .setDate(date)
                .setUser(user)
                .setPage(page)
                .setScope(scope)
                .build();
    }

    /**
     * Returns auto-complete suggestions for search terms within a IIIF manifest.
     *
     * @param query partial query string for auto-completion
     * @param motivation space-separated list of annotation motivations to filter
     * @param date date filter (not supported; passed to 'ignored' property)
     * @param user user filter (not supported; passed to 'ignored' property)
     * @param page page number; not supported for auto-completion, the full term list is always returned
     * @return the IIIF AutoSuggest result containing auto-completion candidates for the given query
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_MANIFEST_AUTOCOMPLETE)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Auto-complete suggestions for searching within a IIIF manifest", tags = { "records", "iiif" },
            description = "Unlike the manifest search endpoint, this operation ignores the page parameter and always returns the complete"
                    + " list of matching terms in one response. The date and user parameters are accepted for compatibility but are not"
                    + " evaluated; only their names are listed in the 'ignored' property instead.")
    @ApiResponse(responseCode = "200", description = "IIIF auto-suggest result", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid record identifier or query")
    @ApiResponse(responseCode = "500", description = "Solr index unreachable")
    public AutoSuggestResult autoCompleteInManifest(
            @Parameter(description = "Partial search query string for auto-completion") @QueryParam("q") String query,
            @Parameter(description = "Space- or plus-separated list of annotation motivations to search")
                    @QueryParam("motivation") String motivation,
            @Parameter(description = "Date filter (not supported; included in 'ignored' property if given)") @QueryParam("date") String date,
            @Parameter(description = "User filter (not supported; included in 'ignored' property if given)") @QueryParam("user") String user,
            @Parameter(description = "Page number; not supported for auto-completion, the full term list is always returned")
                    @QueryParam("page") Integer page) throws IndexUnreachableException, PresentationException {
        return new IIIFSearchBuilder(urls, query, pi, servletRequest).setMotivation(motivation)
                .setDate(date)
                .setUser(user)
                .setPage(page)
                .buildAutoSuggest();
    }

    /**
     * @param mode build mode string (e.g. "simple", "thumbs", "iiif")
     * @return {@link BuildMode}
     */
    public static BuildMode getBuildeMode(String mode) {
        if (StringUtils.isNotBlank(mode)) {
            switch (mode.toLowerCase()) {
                case "iiif-simple":
                case "iiif_simple":
                case "simple":
                    return BuildMode.IIIF_SIMPLE;
                case "iiif-thumbs":
                case "iiif_thumbs":
                case "thumbs":
                case "thumbnails":
                    return BuildMode.THUMBS;
                default:
                    return BuildMode.IIIF;
            }
        }
        return BuildMode.IIIF;
    }

    /**
     * deleteRecord.
     *
     * @param createTraceDocument if true, a trace document is written after deletion
     * @return Short summary of files deleted
     */
    @DELETE
    @Produces({ MediaType.APPLICATION_JSON })
    @Consumes({ MediaType.APPLICATION_JSON })
    @CORSBinding
    @AuthorizationBinding
    @SecurityRequirement(name = AuthorizationFilter.SECURITY_SCHEME_TOKEN)
    @ApiResponse(responseCode = "200", description = "Record deletion accepted",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "401", description = "No authorization token provided or token is invalid")
    @Operation(tags = { "records" }, summary = "Delete the record from the Solr database",
            description = "Requires an authentication token. This operation may take a while, depending on the indexer queue. If the request"
                    + " aborts before deletion is complete, further deletion requests will be disallowed until the operation completes."
                    + " The outcome of the deletion is reported as a status field inside the JSON response body, not as the HTTP status:"
                    + " child volumes still present and a deletion already in progress are both reported as 403 in that field, a failed"
                    + " deletion as 500, while the HTTP status stays 200")
    public String deleteRecord(
            @Parameter(description = "set true to create a trace document of the delete action") @QueryParam("trace") Boolean createTraceDocument) {

        JSONObject ret = new JSONObject();

        if (deleteRecordThread == null || !deleteRecordThread.isAlive()) {
            deleteRecordThread = new Thread(new Runnable() {

                @Override
                public void run() {
                    try {
                        if (IndexAccess.unrestricted(UnrestrictedUse.INDEX_MAINTENANCE).getHitCount(SolrConstants.PI_PARENT + ":" + pi) > 0) {
                            ret.put(JsonTools.KEY_STATUS, HttpServletResponse.SC_FORBIDDEN);
                            ret.put(JsonTools.KEY_MESSAGE, ViewerResourceBundle.getTranslation("deleteRecord_failure_volumes_present", null));
                        }
                        if (IndexerTools.deleteRecord(pi, createTraceDocument != null && createTraceDocument,
                                Paths.get(DataManager.getInstance().getConfiguration().getHotfolder()))) {
                            ret.put(JsonTools.KEY_STATUS, HttpServletResponse.SC_OK);
                            ret.put(JsonTools.KEY_MESSAGE, ViewerResourceBundle.getTranslation("deleteRecord_success", null));
                        } else {
                            ret.put(JsonTools.KEY_STATUS, HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                            ret.put(JsonTools.KEY_MESSAGE, ViewerResourceBundle.getTranslation("deleteRecord_failure", null));
                        }
                    } catch (IOException e) {
                        logger.error(e.getMessage(), e);
                        ret.put(JsonTools.KEY_STATUS, HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                        ret.put(JsonTools.KEY_MESSAGE, e.getMessage());
                    } catch (IndexUnreachableException e) {
                        logger.debug("IndexUnreachableException thrown here: {}", e.getMessage());
                        ret.put(JsonTools.KEY_STATUS, HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                        ret.put(JsonTools.KEY_MESSAGE, e.getMessage());
                    } catch (PresentationException e) {
                        logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
                        ret.put(JsonTools.KEY_STATUS, HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                        ret.put(JsonTools.KEY_MESSAGE, e.getMessage());
                    }
                }
            });

            deleteRecordThread.start();
            try {
                deleteRecordThread.join();
            } catch (InterruptedException e) {
                deleteRecordThread.interrupt();
                logger.error(e.getMessage(), e);
            }
        } else {
            ret.put(JsonTools.KEY_STATUS, HttpServletResponse.SC_FORBIDDEN);
            ret.put(JsonTools.KEY_MESSAGE, "Record deletion currently in progress");
        }

        return ret.toString();
    }

    /**
     * Returns selected metadata of the record as a JSON object, mapped according to a named configuration template.
     *
     * <p>The template must match a {@code <template>} configured under {@code webapi.json.template} in the
     * configuration, which defines the Solr-field-to-JSON-field mapping applied to this record; the template's own query
     * restriction, if any, is not used here since only the record's own Solr document is queried. A syntactically valid
     * template name for which no such configuration exists is reported as not found, the same as when the record itself
     * does not exist.
     *
     * @param template JSON configuration template name
     * @return {@link Response}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_JSON)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records", "json" }, summary = "List record metadata as JSON. Solr query and field mapping are configured statically.",
            description = "The template name must match a <template> configured under webapi.json.template in the configuration, which"
                    + " defines the Solr-field-to-JSON-field mapping applied to this record; the template's own query restriction, if any,"
                    + " is not used here. A template name for which no such configuration exists is reported as not found, the same as when"
                    + " the record itself does not exist.")
    @ApiResponse(responseCode = "200", description = "Record metadata as JSON",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "400", description = "Missing record identifier")
    @ApiResponse(responseCode = "404", description = "No record found for the given identifier or template configuration not found")
    public Response getRecordMetadataAsJson(
            @Parameter(description = "Template name for the JSON configuration") @PathParam("template") String template)
            throws IndexUnreachableException, PresentationException {
        logger.trace("getRecordMetadataAsJson: {}/{}", pi, template);
        if (StringUtils.isEmpty(pi)) {
            return Response.status(Response.Status.BAD_REQUEST.getStatusCode(), "pi missing").build();
        }
        JsonMetadataConfiguration config = DataManager.getInstance().getConfiguration().getWebApiFields(template);
        if (config == null) {
            // Template name is syntactically valid but no such configuration exists → 404 (not 400)
            return Response.status(Response.Status.NOT_FOUND.getStatusCode(), "Template not found: " + template).build();
        }

        String query = "+" + SolrConstants.PI + ":\"" + pi + "\"";
        logger.trace(query);
        SolrDocumentList docs =
                IndexAccess.filtered(servletRequest)
                        .search(SearchHelper.buildFinalQuery(query, false, servletRequest, null), config.getFieldNames());
        logger.trace("{} hits.", docs.size());
        if (docs.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND.getStatusCode()).build();
        }

        JSONObject jsonObj = JsonTools.createJsonObjectFromSolrDoc(docs.get(0), config.getFields());

        return Response.ok(jsonObj.toString(), MediaType.APPLICATION_JSON).build();
    }

    /**
     * Returns the episode configuration for the Podlove Web Player of an audio record.
     *
     * <p>The configuration contains the episode metadata, the audio sources of the first page, the chapters of the record and, if the
     * record belongs to a series (GROUPID_SERIES), the series as podcast show.
     *
     * @return Podlove episode configuration as JSON
     * @throws ContentNotFoundException if the record does not exist, is not visible to the caller or has no audio
     * @throws ServiceNotAllowedException if the caller may not listen to the audio of the record
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_PODLOVE_EPISODE)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "records" }, summary = "Get Podlove Web Player episode configuration for an audio record",
            description = "Returns the episode configuration (version 5) for the Podlove Web Player. Audio sources point to the media"
                    + " delivery endpoints of the record; chapters are read from structure elements carrying a start time. Download files"
                    + " are only included if the caller may download the audio.")
    @ApiResponse(responseCode = "200", description = "Podlove episode configuration",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "400", description = "Invalid record identifier")
    @ApiResponse(responseCode = "403", description = "Listening to the audio of this record is not allowed")
    @ApiResponse(responseCode = "404", description = "No audio record found for the given identifier")
    public String getPodloveEpisode()
            throws ContentNotFoundException, ServiceNotAllowedException, PresentationException, IndexUnreachableException, DAOException {
        return new PodloveEpisodeResourceBuilder(urls, servletRequest).build(pi).toString();
    }

    /**
     * Returns the RSS feed (with iTunes elements) of a podcast show. The feed serves the legal deposit mandate and is blocked from podcast
     * directories.
     *
     * <p>No access binding: the show is a GROUP document without pages; access is checked by the builder.
     *
     * @return RSS 2.0 feed
     * @throws ContentNotFoundException if no podcast show with this PI exists
     * @throws ServiceNotAllowedException if the show is not accessible for the request
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    @GET
    @jakarta.ws.rs.Path(RECORDS_PODCAST_FEED)
    @Produces({ PodcastFeedResourceBuilder.MEDIA_TYPE_RSS })
    @Operation(tags = { "records" }, summary = "Get the RSS feed of a podcast show",
            description = "Returns an RSS 2.0 feed with iTunes elements containing all episodes of the podcast show the caller may listen to."
                    + " The feed is blocked from podcast directories (itunes:block, podcast:block).")
    @ApiResponse(responseCode = "200", description = "RSS feed",
            content = @Content(mediaType = PodcastFeedResourceBuilder.MEDIA_TYPE_RSS, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "403", description = "Access to this podcast is not allowed")
    @ApiResponse(responseCode = "404", description = "No podcast show found for the given identifier")
    public Response getPodcastFeed()
            throws ContentNotFoundException, ServiceNotAllowedException, PresentationException, IndexUnreachableException, DAOException {
        String feedUrl = urls.path(RECORDS_RECORD, RECORDS_PODCAST_FEED).params(pi).build();
        String xml = new PodcastFeedResourceBuilder(urls, servletRequest).build(pi, feedUrl);
        return Response.ok(xml, PodcastFeedResourceBuilder.MEDIA_TYPE_RSS + "; charset=UTF-8").build();
    }

    /**
     * @param pi persistent identifier of the record
     * @return {@link StructElement} constructed out of given pi
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws ContentNotFoundException if no Solr document is found for the given PI
     */
    private static StructElement getStructElement(String pi) throws PresentationException, IndexUnreachableException, ContentNotFoundException {
        // logger.trace("getStructElement: {}", pi); //NOSONAR Debug
        // Each endpoint checks access with its own privilege (access binding or resource builder)
        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getFirstDoc("PI:" + pi, null);
        // Guard against missing records: getFirstDoc() returns null when no document matches.
        // Without this check the subsequent field access would throw a NullPointerException
        // and surface as an unhandled HTTP 500.
        if (doc == null) {
            throw new ContentNotFoundException("No record found for PI: " + pi);
        }
        return new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
    }

    /**
     * Validates the PI path parameter using {@link PIValidator#validatePi(String)}.
     *
     * <p>Delegates to the central PI validator to keep validation logic in one place.
     * Throws BadRequestException (HTTP 400, unchecked WebApplicationException) so that
     * Jersey maps it to a 400 response regardless of where it is thrown (constructor or method).
     *
     * @param pi the persistent identifier to validate; null or blank is rejected
     * @throws BadRequestException if the PI is null, blank, or contains illegal characters
     */
    static void validatePi(String pi) {
        if (!PIValidator.validatePi(pi)) {
            throw new BadRequestException("Invalid record identifier: " + pi);
        }
    }
}
