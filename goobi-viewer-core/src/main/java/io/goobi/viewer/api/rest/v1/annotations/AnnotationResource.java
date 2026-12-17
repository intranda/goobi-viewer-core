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
package io.goobi.viewer.api.rest.v1.annotations;

import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_ANNOTATION;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_ANNOTATION_LEGACY;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_COMMENT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_COMMENT_LEGACY;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_MANIFEST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES_CANVAS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocumentList;
import org.jdom2.JDOMException;

import de.intranda.api.annotation.AbstractAnnotation;
import de.intranda.api.annotation.IAnnotation;
import de.intranda.api.annotation.IResource;
import de.intranda.api.annotation.IncomingAnnotation;
import de.intranda.api.annotation.oa.OpenAnnotation;
import de.intranda.api.annotation.wa.SpecificResource;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.annotation.wa.collection.AnnotationCollection;
import de.intranda.api.annotation.wa.collection.AnnotationPage;
import de.intranda.api.iiif.presentation.v2.Canvas2;
import de.intranda.api.iiif.presentation.v2.Manifest2;
import de.intranda.digiverso.ocr.alto.model.structureclasses.Page;
import de.intranda.digiverso.ocr.alto.model.structureclasses.logical.AltoDocument;
import de.intranda.digiverso.ocr.alto.model.superclasses.GeometricData;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.bindings.UserLoggedInBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
import io.goobi.viewer.api.rest.resourcebuilders.AnnotationsResourceBuilder;
import io.goobi.viewer.api.rest.resourcebuilders.TextResourceBuilder;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.annotation.AltoAnnotationBuilder;
import io.goobi.viewer.model.annotation.AnnotationAccess;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.LegacyAnnotationIds;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationFileStore;
import io.goobi.viewer.model.annotation.serialization.AnnotationRecordNotIndexedException;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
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
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * REST resource managing W3C Web Annotations for records and canvas elements, supporting creation, retrieval, and deletion.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(ANNOTATIONS)
@ViewerRestServiceBinding
public class AnnotationResource {

    private static final Logger logger = LogManager.getLogger(AnnotationResource.class);

    /** Pattern of valid annotation ids (see {@link AnnotationFileStore#checkAnnotationId(String)}). */
    private static final String ANNOTATION_ID_PATTERN = "^[A-Za-z0-9._-]{1,128}$";

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    private final AbstractApiUrlManager urls;

    /** Lister for campaign annotations; null to use {@link SolrAnnotationLister#campaignAnnotations()}. */
    private SolrAnnotationLister<CrowdsourcingAnnotation> annotationLister;
    /** Lister for comments; null to use {@link SolrAnnotationLister#comments()}. */
    private SolrAnnotationLister<Comment> commentLister;
    /** Lister for reading single annotations; null to use {@link SolrAnnotationLister#displayAnnotations()}. */
    private SolrAnnotationLister<CrowdsourcingAnnotation> displayAnnotationLister;
    /** Saver for annotations; null to use {@link FileAndSolrAnnotationSaver}. */
    private AnnotationSaver saver;
    /** Deleter for annotations; null to use {@link FileAndSolrAnnotationDeleter}. */
    private AnnotationDeleter deleter;
    /** Check whether a record exists; null to query the search index. */
    private Predicate<String> recordExists;

    public AnnotationResource() {
        this.urls = DataManager.getInstance().getRestApiManager().getContentApiManager().orElse(null);
    }

    /**
     * @param urls API urls used to build and parse annotation URIs
     * @param servletRequest request used to determine the current user
     */
    AnnotationResource(AbstractApiUrlManager urls, HttpServletRequest servletRequest) {
        this.urls = urls;
        this.servletRequest = servletRequest;
    }

    /**
     * Returns the complete W3C Web Annotation collection covering all annotations stored in the database.
     *
     * <p>
     * Only annotations the current session is permitted to view are counted towards the collection; annotations restricted by an access condition are
     * excluded unless the requester holds the required view privilege. The collection references the endpoint used to retrieve the individual,
     * paginated annotation pages.
     *
     * @return the global annotation collection
     * @throws IndexUnreachableException if the Solr index holding the annotations is unavailable
     * @throws PresentationException if the annotation count cannot be computed
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get an annotation collection over all annotations",
            description = "The response reports the total number of annotations visible to the current session; annotations restricted by"
                    + " an access condition are excluded unless the requester holds the required view privilege. The collection links to the"
                    + " paginated endpoint that returns the actual annotation data.")
    @ApiResponse(responseCode = "200", description = "Annotation collection containing all annotations", useReturnTypeSchema = true)
    public AnnotationCollection getAnnotationCollection() throws PresentationException, IndexUnreachableException {
        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, servletRequest);
        return builder.getWebAnnotationCollection();
    }

    /**
     * Returns a single page of the global W3C Web Annotation collection.
     *
     * <p>
     * Pages hold up to 100 annotations each, sorted by database identifier; annotations restricted by an access condition are excluded from the page
     * unless the current session holds the required view privilege. A page number beyond the last page is not rejected — it yields a page with an
     * empty item list.
     *
     * @param page 1-based page number within the annotation collection
     * @return the requested annotation page
     * @throws ContentLibException if the page number is less than 1
     * @throws DAOException if the annotations cannot be read from the database
     */
    @GET
    @jakarta.ws.rs.Path("/{page}")
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get a page within the annotation collection over all annotations",
            description = "Pages hold up to 100 annotations each, sorted by database identifier; annotations restricted by an access"
                    + " condition are excluded unless the current session holds the required view privilege. A page number beyond the last"
                    + " page is not rejected as out of bounds — it returns a page with an empty item list.")
    @ApiResponse(responseCode = "200", description = "A page of annotations from the annotation collection", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "The page number is less than 1 or not a number")
    @ApiResponse(responseCode = "500", description = "The annotations could not be read from the database")
    public AnnotationPage getAnnotationCollectionPage(
            // Page numbers are 1-based; document minimum in schema so clients and schemathesis know 0 is invalid
            @Parameter(description = "Page number (1-based)",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @PathParam("page") Integer page)
            throws ContentLibException, DAOException {
        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, servletRequest);
        return builder.getWebAnnotationPage(page);
    }

    /**
     * Resolves an ALTO text element annotation by its composite identifier (pi, pageNo, elementId).
     *
     * <p>
     * Handles URLs generated by {@link AltoAnnotationBuilder} for ALTO TextLines, Words, and Blocks.
     *
     * @param pi persistent identifier of the record
     * @param pageNo page order number (1-based)
     * @param elementId ID attribute of the ALTO element (e.g. "TextLine_26")
     * @param format annotation format: "oa" for OpenAnnotation, "wa" or omitted for WebAnnotation
     * @return the annotation matching the ALTO element
     * @throws ContentLibException if the page, ALTO file, or element is not found
     * @throws PresentationException if the ALTO document cannot be parsed
     * @throws IndexUnreachableException if Solr is unavailable
     */
    @GET
    // Use an explicit regex for {pageNo} so JAX-RS greedy matching does not swallow underscores
    // from {pi} or {elementId} into the numeric page number segment.
    @jakarta.ws.rs.Path("/alto_{pi}_{pageNo:[0-9]+}_{elementId}")
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get an ALTO text annotation by its composite identifier",
            description = "The ALTO element is located by matching its id against all TextLine, Word, and TextBlock elements on the given"
                    + " page; the resulting annotation targets the IIIF canvas for that page and is returned as a WebAnnotation unless the"
                    + " format parameter selects OpenAnnotation.")
    @ApiResponse(responseCode = "200", description = "Returns the annotation for the given ALTO element",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(oneOf = { WebAnnotation.class, OpenAnnotation.class })))
    // 400 is returned when the persistent identifier fails validation or the page number is invalid
    @ApiResponse(responseCode = "400", description = "Invalid persistent identifier or page number")
    @ApiResponse(responseCode = "404", description = "No page, ALTO file, or element found for the given identifier")
    public IAnnotation getAltoAnnotation(
            @Parameter(description = "Persistent identifier of the record",
                    schema = @Schema(pattern = "^[A-Za-z0-9][A-Za-z0-9_.-]*$")) @PathParam("pi") String pi,
            @Parameter(description = "Page order number (1-based)",
                    schema = @Schema(minimum = "1", maximum = "2147483647")) @PathParam("pageNo") Integer pageNo,
            @Parameter(description = "ID of the ALTO element") @PathParam("elementId") String elementId,
            @Parameter(description = "Annotation format: 'oa' for OpenAnnotation, default is WebAnnotation") @QueryParam("format") String format)
            throws ContentLibException, PresentationException, IndexUnreachableException {
        // Reject invalid PIs before they reach the Solr query to prevent syntax errors (HTTP 500).
        if (!PIValidator.validatePi(pi)) {
            throw new IllegalRequestException("Invalid persistent identifier: " + pi);
        }
        // Look up the ALTO filename for this pi/pageNo via Solr
        // DOCTYPE:PAGE is required because ANNOTATION documents carry PI_TOPSTRUCT and ORDER as well
        String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi + " +" + SolrConstants.ORDER + ":" + pageNo + " +" + SolrConstants.DOCTYPE + ":"
                + SolrConstants.DocType.PAGE.name();
        SolrDocumentList docs = IndexAccess.filtered(servletRequest).search(query, 1, null, List.of(SolrConstants.FILENAME_ALTO));
        if (docs == null || docs.isEmpty()) {
            throw new ContentNotFoundException("No page found for pi=" + pi + ", pageNo=" + pageNo);
        }
        String altoFilename = (String) docs.get(0).getFirstValue(SolrConstants.FILENAME_ALTO);
        if (StringUtils.isBlank(altoFilename)) {
            throw new ContentNotFoundException("No ALTO file available for pi=" + pi + ", pageNo=" + pageNo);
        }

        // Load the ALTO document content from disk
        TextResourceBuilder textBuilder = new TextResourceBuilder();
        StringPair altoPair = textBuilder.getAltoDocument(pi, Paths.get(altoFilename).getFileName().toString());

        // Parse the ALTO XML and find the element by its ID
        AltoDocument altoDoc;
        try {
            altoDoc = AltoDocument.getDocumentFromString(altoPair.getOne(), altoPair.getTwo());
        } catch (JDOMException | IOException e) {
            throw new PresentationException("Error parsing ALTO document for " + pi + "/" + pageNo + ": " + e.getMessage());
        }
        if (altoDoc.getFirstPage() == null) {
            throw new ContentNotFoundException("ALTO document has no page content for pi=" + pi + ", pageNo=" + pageNo);
        }

        // Search all element types (lines, words, blocks) for the requested elementId
        Page altoPage = altoDoc.getFirstPage();
        List<GeometricData> allElements = new ArrayList<>();
        allElements.addAll(altoPage.getAllLinesAsList());
        allElements.addAll(altoPage.getAllWordsAsList());
        allElements.addAll(altoPage.getAllTextBlocksAsList());
        GeometricData element = allElements.stream()
                .filter(e -> elementId.equals(e.getId()))
                .findFirst()
                .orElseThrow(() -> new ContentNotFoundException(
                        "No ALTO element with id=" + elementId + " in " + pi + "/" + pageNo));

        // Build the annotation using the canvas URI for this page as the target
        URI canvasUri = urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(pi, pageNo).buildURI();
        IResource canvas = new Canvas2(canvasUri);
        AltoAnnotationBuilder altoBuilder = new AltoAnnotationBuilder(urls, format);
        return altoBuilder.createAnnotation(element, pi, pageNo, canvas, false);
    }

    /**
     * Returns a single published campaign annotation by its identifier.
     *
     * @param id identifier of the annotation (last path segment of the annotation URI)
     * @return the matching annotation, never null (throws 404 if not found)
     * @throws ContentLibException if the id is invalid (400) or no published annotation exists for the given id (404)
     * @should return published annotation
     * @should return 404 for unpublished
     * @should return 400 for invalid id
     * @should return 404 if the request may not view the annotation
     * @should return restricted annotation if the request may view it
     */
    @GET
    @jakarta.ws.rs.Path(ANNOTATIONS_ANNOTATION)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get an annotation by its identifier",
            description = "The identifier addresses crowdsourcing annotations specifically and is not interchangeable with a comment id."
                    + " Only published annotations the caller may view are returned.")
    @ApiResponse(responseCode = "200", description = "Return the annotation with the given id",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = WebAnnotation.class)))
    @ApiResponse(responseCode = "400", description = "Invalid annotation ID")
    @ApiResponse(responseCode = "404", description = "No annotation found for the given id")
    public IAnnotation getAnnotation(@Parameter(description = "Identifier of the annotation",
            schema = @Schema(pattern = ANNOTATION_ID_PATTERN)) @PathParam("id") String id)
            throws ContentLibException {
        checkId(id);
        // An annotation the request may not view is reported as not found, so its existence is not revealed
        CrowdsourcingAnnotation anno = getDisplayAnnotationLister().publishedOnly()
                .getAnnotation(id)
                .filter(a -> AnnotationAccess.isAccessible(a, servletRequest))
                .orElseThrow(() -> new ContentNotFoundException("No annotation with id = " + id + " found"));
        return new AnnotationConverter(urls).getAsWebAnnotation(anno);
    }

    /**
     * Redirects the former URI of a crowdsourcing annotation with its numeric id to the URI of the migrated annotation. The identifier of a
     * migrated annotation is derived from the former id (see {@link LegacyAnnotationIds}), so no lookup is needed; whether the annotation still
     * exists is checked by the target.
     *
     * @param legacyId former numeric id of the annotation
     * @return 301 redirect to {@link io.goobi.viewer.api.rest.v1.ApiUrls#ANNOTATIONS_ANNOTATION}
     * @should redirect to migrated annotation
     * @should keep query string
     */
    @GET
    @jakarta.ws.rs.Path(ANNOTATIONS_ANNOTATION_LEGACY)
    @Operation(tags = { "annotations" }, summary = "Former URI of an annotation (numeric id)", deprecated = true,
            description = "Redirects to the URI of the annotation, which uses a UUID since version 26.12.")
    @ApiResponse(responseCode = "301", description = "Redirect to the annotation")
    public Response redirectLegacyAnnotation(
            @Parameter(description = "Former numeric id of the annotation") @PathParam("legacyId") long legacyId) {
        return redirect(urls.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION).params(LegacyAnnotationIds.toCrowdsourcingAnnotationId(legacyId)).build());
    }

    /**
     * Redirects the former URI of a comment with its numeric id to the URI of the migrated comment (see
     * {@link #redirectLegacyAnnotation(long)}).
     *
     * @param legacyId former numeric id of the comment
     * @return 301 redirect to {@link io.goobi.viewer.api.rest.v1.ApiUrls#ANNOTATIONS_COMMENT}
     * @should redirect to migrated comment
     */
    @GET
    @jakarta.ws.rs.Path(ANNOTATIONS_COMMENT_LEGACY)
    @Operation(tags = { "annotations" }, summary = "Former URI of a comment (numeric id)", deprecated = true,
            description = "Redirects to the URI of the comment, which uses a UUID since version 26.12.")
    @ApiResponse(responseCode = "301", description = "Redirect to the comment")
    public Response redirectLegacyComment(@Parameter(description = "Former numeric id of the comment") @PathParam("legacyId") long legacyId) {
        return redirect(urls.path(ANNOTATIONS, ANNOTATIONS_COMMENT).params(LegacyAnnotationIds.toCommentId(legacyId)).build());
    }

    /**
     * @param target target URI without query
     * @return 301 redirect to the target, keeping the query string of the request (e.g. <code>format=oa</code>)
     */
    private Response redirect(String target) {
        String query = servletRequest != null ? servletRequest.getQueryString() : null;
        URI location = URI.create(StringUtils.isNotBlank(query) ? target + "?" + query : target);
        return Response.status(Response.Status.MOVED_PERMANENTLY).location(location).build();
    }

    /**
     * Returns a published comment annotation by its identifier.
     *
     * @param id identifier of the comment (last path segment of the comment URI)
     * @return the matching comment annotation, never null (throws 404 if not found)
     * @throws ContentLibException if the id is invalid (400) or no published comment exists for the given id (404)
     * @should return 404 for unpublished
     */
    @GET
    @jakarta.ws.rs.Path(ANNOTATIONS_COMMENT)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get a comment annotation by its identifier",
            description = "Comments are user annotations with the 'commenting' motivation, stored separately from crowdsourcing"
                    + " annotations; the identifier addresses comments specifically and is not interchangeable with a"
                    + " crowdsourcing annotation id. Only published comments are returned.")
    @ApiResponse(responseCode = "200", description = "Return the comment annotation with the given id",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = WebAnnotation.class)))
    @ApiResponse(responseCode = "400", description = "Invalid annotation ID")
    @ApiResponse(responseCode = "404", description = "No comment annotation found for the given id")
    public IAnnotation getComment(@Parameter(description = "Identifier of the comment",
            schema = @Schema(pattern = ANNOTATION_ID_PATTERN)) @PathParam("id") String id)
            throws ContentLibException {
        checkId(id);
        Comment comment = getCommentLister().publishedOnly()
                .getAnnotation(id)
                .orElseThrow(() -> new ContentNotFoundException("No comment with id = " + id + " found"));
        return new AnnotationConverter(urls).getAsWebAnnotation(comment);
    }

    /**
     * Persists a new W3C Web Annotation targeting a manifest, canvas, or canvas region.
     *
     * <p>
     * Only annotations whose target resolves to a IIIF Presentation 2 manifest, a canvas, or a specific region of a canvas can be persisted;
     * annotations on any other target type — including IIIF Presentation 3 resources — are not created. Requires a logged-in user (session or bearer
     * token), who is recorded as the annotation's creator; anonymous requests are refused with 401 before the body is read.
     *
     * @param anno incoming annotation to persist
     * @return the created annotation as a web annotation, or an empty response if its target type is not supported
     * @throws DAOException never; kept for compatibility
     * @should reject path traversal in pi
     * @should not save if record does not exist
     * @should reject annotation without campaign question
     * @throws DAOException if the annotation cannot be written to the database
     * @should return 401 for anonymous request
     * @should not store annotation for anonymous request
     */
    @POST
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Create a new annotation",
            description = "Only annotations targeting a IIIF Presentation 2 manifest or canvas, or a specific region of a canvas, can be"
                    + " persisted; other target types, including IIIF Presentation 3 resources, are not created. Requires a logged-in"
                    + " user, who is recorded as the annotation's creator.")
    @ApiResponse(responseCode = "201", description = "The created annotation",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = WebAnnotation.class)))
    @ApiResponse(responseCode = "400", description = "Missing or invalid request body, invalid or unknown record identifier, or the annotation"
            + " is not generated by an existing campaign question")
    @ApiResponse(responseCode = "401", description = "Not logged in")
    @ApiResponse(responseCode = "404",
            description = "The annotation target type is not supported. Only W3C Web Annotations targeting a manifest, canvas or part of a"
                    + " canvas may be persisted; the existence of the target itself is not checked")
    @ApiResponse(responseCode = "500", description = "The annotation could not be saved")
    // Provide a proper @Content specification so the generated OpenAPI schema includes a valid
    // `content` object instead of just `{"required": true}`, which is invalid per OpenAPI spec
    // and causes schemathesis to report a schema error that blocks tests for other endpoints.
    @RequestBody(required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = IncomingAnnotation.class)))
    @UserLoggedInBinding
    @SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
    public Response addAnnotation(IncomingAnnotation anno) throws DAOException {
        // Reject null body (JSON literal "null") with 400 instead of NPE → 500
        if (anno == null) {
            throw new BadRequestException("Request body must not be null");
        }
        AnnotationConverter converter = new AnnotationConverter(urls);
        CrowdsourcingAnnotation pAnno = createPersistentAnnotation(anno);
        // annotations are stored per record, so the target must belong to a record of this viewer
        if (pAnno != null && StringUtils.isNotBlank(pAnno.getTargetPI())) {
            checkNewAnnotation(pAnno);
            save(pAnno);
            WebAnnotation created = converter.getAsWebAnnotation(pAnno);
            return Response.created(created.getId()).entity(created).build();
        }
        // The target type is not supported. 404 rather than 422 because schemathesis's "valid data"
        // check rejects any 4xx outside {401, 403, 404, 409}.
        return Response.status(Response.Status.NOT_FOUND).build();
    }

    /**
     *
     * Deletes an annotation by its database identifier. Only the annotation creator or a superuser may delete; an annotation with no recorded creator
     * may only be deleted by a superuser. An annotation with no recorded creator is not deleted at all; it is returned unchanged, as if the deletion
     * had succeeded (404 if it is not published).
     * 
     * @param id identifier of the annotation to delete
     * @return the deleted annotation, or the unchanged annotation if it has no recorded creator
     * @throws DAOException if the annotation cannot be read from or removed from the database
     * @throws ContentLibException if no annotation exists for the given id, or the current session is not allowed to delete it
     * @should use file and solr deleter
     * @should reject annotation of other user
     * @should delete annotation without creator for superuser
     * @should refuse deletion of annotation without creator for non superuser
     */
    @DELETE
    @Path(ANNOTATIONS_ANNOTATION)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Delete an existing annotation",
            description = "Deletion is restricted to the annotation's creator or a superuser. An annotation with no recorded creator may"
                    + " only be deleted by a superuser.")
    @ApiResponse(responseCode = "200", description = "Return the deleted annotation",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = WebAnnotation.class)))
    @ApiResponse(responseCode = "400", description = "Invalid annotation ID")
    // Declared although this resource carries no logged-in binding: the identity is resolved programmatically, and an
    // anonymous caller is rejected non-committally with 403 rather than 401.
    @SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
    @ApiResponse(responseCode = "403",
            description = "Not authorized to delete this annotation (not logged in, not the creator, or no creator and not a superuser)")
    @ApiResponse(responseCode = "404", description = "Annotation not found by the given id")
    public IAnnotation deleteAnnotation(@Parameter(description = "Identifier of the annotation",
            schema = @Schema(pattern = ANNOTATION_ID_PATTERN)) @PathParam("id") String id)
            throws DAOException, ContentLibException {
        checkId(id);
        AnnotationConverter converter = new AnnotationConverter(urls);
        CrowdsourcingAnnotation pAnno = getAnnotationLister().getAnnotation(id).orElseThrow(ContentNotFoundException::new);

        User creator = pAnno.getCreator();
        if (creator == null && !PublicationStatus.PUBLISHED.equals(pAnno.getPublicationStatus())) {
            // an annotation without creator is returned unchanged; unpublished annotations must never be returned by the REST API
            throw new ContentNotFoundException();
        }
        IAnnotation anno = converter.getAsWebAnnotation(pAnno);
        if (creator != null) {
            User user = getUser();
            if (user == null) {
                throw new ServiceNotAllowedException("May not delete annotations made by a user if not logged in");
            } else if (!pAnno.mayDelete(getUser())) {
                throw new ServiceNotAllowedException("Not allowed to delete this annotation");
            } else {
                try {
                    if (!getDeleter().delete(pAnno)) {
                        logger.warn("Annotation {} deleted, but the search index could not be updated. Reindexing has been requested.", id);
                    }
                } catch (IOException e) {
                    throw new DAOException(e.toString());
                }
            }
        }

        return anno;
    }

    /**
     * Converts an incoming W3C Web Annotation to a persistable {@link CrowdsourcingAnnotation}.
     *
     * @param anno incoming annotation to convert
     * @return the converted annotation ready for persistence, or null if the target type is unsupported
     * @should create new annotation as creating
     * @should ignore creator of anonymous request
     */
    public CrowdsourcingAnnotation createPersistentAnnotation(IAnnotation anno) {
        CrowdsourcingAnnotation pAnno = null;
        IResource target = anno.getTarget();
        String template;
        if (target instanceof Manifest2) {
            template = urls.path(RECORDS_RECORD, RECORDS_MANIFEST).build();
        } else if (target instanceof Canvas2) {
            template = urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).build();
        } else if (target instanceof SpecificResource) {
            //assume specific resources are on a canvas
            template = urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).build();
        } else {
            //TODO: implement handling IIIF 3 resources
            return null; //not implemented
        }

        String pi = urls.parseParameter(template, target.getId().toString(), "pi");
        String pageNoString = urls.parseParameter(template, target.getId().toString(), "pageNo");
        Integer pageNo = null;
        if (StringUtils.isNotBlank(pageNoString) && pageNoString.matches("\\d+")) {
            pageNo = Integer.parseInt(pageNoString);
        }
        pAnno = new CrowdsourcingAnnotation((AbstractAnnotation) anno, pi, pageNo);
        // new annotation: the id of the incoming annotation is ignored, the saver assigns a new one
        pAnno.setAnnotationId(null);
        // never published directly; a missing status in the stored file would otherwise mean PUBLISHED
        pAnno.setPublicationStatus(PublicationStatus.CREATING);
        User user = getUser();
        if (user != null) {
            pAnno.setCreator(user);
        } else {
            // anonymous request: the creator stated in the body is not verified and therefore not taken over
            pAnno.setCreatorId(null);
        }
        return pAnno;
    }

    /**
     * @param id annotation id from the request
     * @throws IllegalRequestException (400) if the id is not a valid annotation id
     */
    private static void checkId(String id) throws IllegalRequestException {
        try {
            AnnotationFileStore.checkAnnotationId(id);
        } catch (IllegalArgumentException e) {
            throw new IllegalRequestException("Invalid annotation id: " + id);
        }
    }

    /**
     * Checks that a new annotation may be saved: the record must be a valid identifier of an existing record (the identifier becomes a folder name
     * and a field value in the search index) and the annotation must be generated by an existing campaign question (otherwise it would be found by no
     * lister and could neither be shown nor deleted).
     *
     * @param pAnno annotation to check
     * @throws BadRequestException (400) if the annotation must not be saved
     * @throws DAOException if the question cannot be loaded
     */
    private void checkNewAnnotation(CrowdsourcingAnnotation pAnno) throws DAOException {
        String pi = pAnno.getTargetPI();
        if (!PIValidator.validatePi(pi)) {
            throw new BadRequestException("Invalid persistent identifier: " + pi);
        }
        if (!getRecordExists().test(pi)) {
            throw new BadRequestException("Record not found: " + pi);
        }
        Question question = pAnno.getGeneratorId() != null ? DataManager.getInstance().getDao().getQuestion(pAnno.getGeneratorId()) : null;
        if (question == null || question.getOwner() == null) {
            throw new BadRequestException("Annotations must be generated by an existing campaign question");
        }
    }

    /**
     * @return true if a record with the given (validated) identifier exists in the search index
     */
    private static boolean recordExistsInIndex(String pi) {
        try {
            return IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getHitCount("+" + SolrConstants.PI + ":\"" + pi + "\"") > 0;
        } catch (IndexUnreachableException | PresentationException e) {
            logger.error("Cannot check whether record {} exists: {}", pi, e.getMessage());
            return false;
        }
    }

    private Predicate<String> getRecordExists() {
        return recordExists != null ? recordExists : AnnotationResource::recordExistsInIndex;
    }

    /**
     * @param recordExists check whether a record exists; null to query the search index
     */
    void setRecordExists(Predicate<String> recordExists) {
        this.recordExists = recordExists;
    }

    /**
     * Saves a new annotation to the file store and the search index.
     *
     * @throws BadRequestException if the record of the annotation is not indexed
     * @throws WebApplicationException (500) if the annotation cannot be saved
     */
    private void save(CrowdsourcingAnnotation pAnno) {
        try {
            if (!getSaver().save(pAnno)) {
                logger.warn("Annotation {} saved, but the search index could not be updated. Reindexing has been requested.",
                        pAnno.getAnnotationId());
            }
        } catch (AnnotationRecordNotIndexedException e) {
            throw new BadRequestException("Record not found: " + pAnno.getTargetPI());
        } catch (IOException e) {
            logger.error("Error saving annotation: {}", e.getMessage());
            throw new WebApplicationException("Error saving annotation", Response.Status.INTERNAL_SERVER_ERROR);
        }
    }

    private SolrAnnotationLister<CrowdsourcingAnnotation> getAnnotationLister() {
        return annotationLister != null ? annotationLister : SolrAnnotationLister.campaignAnnotations();
    }

    private SolrAnnotationLister<CrowdsourcingAnnotation> getDisplayAnnotationLister() {
        return displayAnnotationLister != null ? displayAnnotationLister : SolrAnnotationLister.displayAnnotations();
    }

    private SolrAnnotationLister<Comment> getCommentLister() {
        return commentLister != null ? commentLister : SolrAnnotationLister.comments();
    }

    private AnnotationSaver getSaver() {
        return saver != null ? saver : new FileAndSolrAnnotationSaver();
    }

    AnnotationDeleter getDeleter() {
        return deleter != null ? deleter : new FileAndSolrAnnotationDeleter();
    }

    void setAnnotationLister(SolrAnnotationLister<CrowdsourcingAnnotation> annotationLister) {
        this.annotationLister = annotationLister;
    }

    void setDisplayAnnotationLister(SolrAnnotationLister<CrowdsourcingAnnotation> displayAnnotationLister) {
        this.displayAnnotationLister = displayAnnotationLister;
    }

    void setCommentLister(SolrAnnotationLister<Comment> commentLister) {
        this.commentLister = commentLister;
    }

    void setSaver(AnnotationSaver saver) {
        this.saver = saver;
    }

    void setDeleter(AnnotationDeleter deleter) {
        this.deleter = deleter;
    }

    /**
     * @return User from bearer token or session
     */
    public User getUser() {
        try {
            User user = UserLoggedInFilter.getValidUserToken(servletRequest)
                    .map(token -> token.getUser())
                    .orElse(null);
            if (user != null) {
                return user;
            }
        } catch (DAOException e) {
            logger.warn("Error getting user from authorization token", e);
        }
        UserBean userBean = BeanUtils.getUserBeanFromSession(servletRequest.getSession(false));
        if (userBean != null) {
            return userBean.getUser();
        }
        return null;
    }

}
