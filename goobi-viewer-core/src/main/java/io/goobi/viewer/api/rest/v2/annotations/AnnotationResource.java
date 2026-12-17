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
package io.goobi.viewer.api.rest.v2.annotations;

import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS_ANNOTATION;
import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS_ANNOTATION_LEGACY;
import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS_COMMENT;
import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS_COMMENT_LEGACY;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_MANIFEST;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_CANVAS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_RECORD;

import java.io.IOException;
import java.net.URI;
import java.util.function.Predicate;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.annotation.AbstractAnnotation;
import de.intranda.api.annotation.IAnnotation;
import de.intranda.api.annotation.IResource;
import de.intranda.api.annotation.IncomingAnnotation;
import de.intranda.api.annotation.wa.SpecificResource;
import de.intranda.api.annotation.wa.collection.AnnotationCollection;
import de.intranda.api.annotation.wa.collection.AnnotationPage;
import de.intranda.api.iiif.presentation.v2.Canvas2;
import de.intranda.api.iiif.presentation.v2.Manifest2;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.bindings.UserLoggedInBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
import io.goobi.viewer.api.rest.resourcebuilders.AnnotationsResourceBuilder;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.NotImplementedException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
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
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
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
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * REST resource managing W3C Web Annotations for IIIF v3 resources with full CRUD support.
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
        this.urls = DataManager.getInstance().getRestApiManager().getContentApiManager(Version.v2).orElse(null);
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
     *
     * @return {@link AnnotationCollection}
     * @throws DAOException if a database error occurs
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    @GET
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get an annotation collection over all annotations")
    @ApiResponse(responseCode = "200", description = "W3C Web Annotation collection containing all annotations")
    public AnnotationCollection getAnnotationCollection() throws PresentationException, IndexUnreachableException {
        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, servletRequest);
        return builder.getWebAnnotationCollection();
    }

    /**
     *
     * @param page 1-based page number within the annotation collection
     * @return {@link AnnotationPage}
     * @throws DAOException if a database error occurs
     * @throws ContentLibException if the requested content cannot be processed
     */
    @GET
    @jakarta.ws.rs.Path("/{page}")
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get a page within the annotation collection over all annotations")
    @ApiResponse(responseCode = "200", description = "A page of annotations from the annotation collection")
    @ApiResponse(responseCode = "400", description = "The page number is less than 1 or not a number")
    @ApiResponse(responseCode = "500", description = "The annotations could not be read from the database")
    public AnnotationPage getAnnotationCollectionPage(@PathParam("page") Integer page)
            throws ContentLibException, DAOException {
        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, servletRequest);
        return builder.getWebAnnotationPage(page);
    }

    /**
     *
     * @param id identifier of the annotation (only published annotations are returned)
     * @return {@link IAnnotation}
     * @throws DAOException if a database error occurs
     * @throws ContentLibException if the requested content cannot be processed
     * @should return 404 if the request may not view the annotation
     * @should return restricted annotation if the request may view it
     */
    @GET
    @jakarta.ws.rs.Path(ANNOTATIONS_ANNOTATION)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get an annotation by its identifier")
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
     * @return 301 redirect to {@link io.goobi.viewer.api.rest.v2.ApiUrls#ANNOTATIONS_ANNOTATION}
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
     * @return 301 redirect to {@link io.goobi.viewer.api.rest.v2.ApiUrls#ANNOTATIONS_COMMENT}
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
     *
     * @param id identifier of the comment (only published comments are returned)
     * @return {@link IAnnotation}
     * @throws DAOException if a database error occurs
     * @throws ContentLibException if the requested content cannot be processed
     */
    @GET
    @jakarta.ws.rs.Path(ANNOTATIONS_COMMENT)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get an annotation by its identifier")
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
     * Persists an incoming annotation. Requires a logged-in user (session or bearer token), who is recorded as the annotation's creator; anonymous
     * requests are refused with 401 before the body is read.
     *
     * @param anno incoming annotation to persist
     * @return {@link IAnnotation}
     * @throws DAOException if a database error occurs
     * @should return 401 for anonymous request
     * @should not store annotation for anonymous request
     */
    @POST
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Create a new annotation",
            description = "Requires a logged-in user, who is recorded as the annotation's creator.")
    @ApiResponse(responseCode = "200", description = "The created annotation")
    @ApiResponse(responseCode = "400",
            description = "Invalid or unknown record identifier, or the annotation is not generated by an existing campaign question")
    @ApiResponse(responseCode = "401", description = "Not logged in")
    @ApiResponse(responseCode = "501",
            description = "Persisting this kind of annotation or its target is not implemented."
                    + " Only W3C Web Annotations targeting a manifest, canvas or part of a canvas may be persisted")
    @UserLoggedInBinding
    @SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
    public IAnnotation addAnnotation(IncomingAnnotation anno) throws DAOException {
        AnnotationConverter converter = new AnnotationConverter(urls);
        CrowdsourcingAnnotation pAnno = createPersistentAnnotation(anno);
        // annotations are stored per record, so the target must belong to a record of this viewer
        if (pAnno != null && StringUtils.isNotBlank(pAnno.getTargetPI())) {
            checkNewAnnotation(pAnno);
            save(pAnno);
            return converter.getAsWebAnnotation(pAnno);
        }
        // Wrapped so the mapper can classify it; a bare NotImplementedException has no mapper and surfaces as 500.
        throw new WebApplicationException(new NotImplementedException());
    }

    /**
     * Deletes an annotation. Only the annotation creator or a superuser may delete; an annotation with no recorded creator may only be deleted by a
     * superuser.
     *
     * @param id identifier of the annotation to delete
     * @return {@link IAnnotation}
     * @throws DAOException if a database error occurs
     * @throws ContentLibException if the requested content cannot be processed
     * @should delete annotation without creator for superuser
     */
    @DELETE
    @Path(ANNOTATIONS_ANNOTATION)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Delete an existing annotation")
    @ApiResponse(responseCode = "200", description = "Return the deleted annotation")
    @ApiResponse(responseCode = "403",
            description = "Not allowed to delete this annotation (not logged in, not the creator, or no creator and not a superuser)")
    @ApiResponse(responseCode = "404", description = "Annotation not found by the given id")
    public IAnnotation deleteAnnotation(@Parameter(description = "Identifier of the annotation",
            schema = @Schema(pattern = ANNOTATION_ID_PATTERN)) @PathParam("id") String id)
            throws DAOException, ContentLibException {
        checkId(id);
        AnnotationConverter converter = new AnnotationConverter(urls);
        CrowdsourcingAnnotation pAnno = getAnnotationLister().getAnnotation(id).orElseThrow(ContentNotFoundException::new);

        IAnnotation anno = converter.getAsWebAnnotation(pAnno);
        User creator = pAnno.getCreator();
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
            return anno;
        }
        return anno;
    }

    /**
     *
     * @param anno incoming annotation whose target determines the persistent representation
     * @return {@link CrowdsourcingAnnotation}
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
