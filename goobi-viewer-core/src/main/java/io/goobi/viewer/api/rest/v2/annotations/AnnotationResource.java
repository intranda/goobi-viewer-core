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
import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS_COMMENT;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_MANIFEST;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_CANVAS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_RECORD;

import java.io.IOException;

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
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.serialization.SqlAnnotationDeleter;
import io.goobi.viewer.model.security.user.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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

/**
 * REST resource managing W3C Web Annotations for IIIF v3 resources with full CRUD support.
 *
 * @author Florian Alpers
 */
@jakarta.ws.rs.Path(ANNOTATIONS)
@ViewerRestServiceBinding
public class AnnotationResource {

    private static final Logger logger = LogManager.getLogger(AnnotationResource.class);

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;

    private final AbstractApiUrlManager urls;

    public AnnotationResource() {
        this.urls = DataManager.getInstance().getRestApiManager().getContentApiManager(Version.v2).orElse(null);
    }

    /**
     *
     * @return {@link AnnotationCollection}
     * @throws DAOException
     * @throws IndexUnreachableException
     * @throws PresentationException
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
     * @throws DAOException
     * @throws ContentLibException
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
     * @param id database identifier of the annotation
     * @return {@link IAnnotation}
     * @throws DAOException
     * @throws ContentLibException
     */
    @GET
    @jakarta.ws.rs.Path(ANNOTATIONS_ANNOTATION)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get an annotation by its identifier")
    @ApiResponse(responseCode = "404", description = "No annotation found for the given id")
    public IAnnotation getAnnotation(@Parameter(description = "Identifier of the annotation") @PathParam("id") Long id)
            throws DAOException, ContentLibException {
        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, servletRequest);
        return builder.getWebAnnotation(id).orElseThrow(() -> new ContentNotFoundException("Not annotation with id = " + id + "found"));
    }

    /**
     *
     * @param id database identifier of the comment annotation
     * @return {@link IAnnotation}
     * @throws DAOException
     * @throws ContentLibException
     */
    @GET
    @jakarta.ws.rs.Path(ANNOTATIONS_COMMENT)
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Get an annotation by its identifier")
    @ApiResponse(responseCode = "404", description = "No comment annotation found for the given id")
    public IAnnotation getComment(@Parameter(description = "Identifier of the annotation") @PathParam("id") Long id)
            throws DAOException, ContentLibException {
        AnnotationsResourceBuilder builder = new AnnotationsResourceBuilder(urls, servletRequest);
        return builder.getCommentWebAnnotation(id).orElseThrow(() -> new ContentNotFoundException("Not annotation with id = " + id + "found"));
    }

    /**
     * Persists an incoming annotation. Requires a logged-in user (session or bearer token), who is recorded as the annotation's creator;
     * anonymous requests are refused with 401 before the body is read.
     *
     * @param anno incoming annotation to persist
     * @return {@link IAnnotation}
     * @throws DAOException
     * @should return 401 for anonymous request
     * @should not store annotation for anonymous request
     */
    @POST
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "annotations" }, summary = "Create a new annotation",
            description = "Requires a logged-in user, who is recorded as the annotation's creator.")
    @ApiResponse(responseCode = "200", description = "The created annotation")
    @ApiResponse(responseCode = "401", description = "Not logged in")
    @ApiResponse(responseCode = "501",
            description = "Persisting this kind of annotation or its target is not implemented."
                    + " Only W3C Web Annotations targeting a manifest, canvas or part of a canvas may be persisted")
    @UserLoggedInBinding
    @SecurityRequirement(name = UserLoggedInFilter.SECURITY_SCHEME_BEARER)
    public IAnnotation addAnnotation(IncomingAnnotation anno) throws DAOException {
        AnnotationConverter converter = new AnnotationConverter(urls);
        CrowdsourcingAnnotation pAnno = createPersistentAnnotation(anno);
        if (pAnno != null) {
            DataManager.getInstance().getDao().addAnnotation(pAnno);
            return converter.getAsWebAnnotation(pAnno);
        }
        // Wrapped so the mapper can classify it; a bare NotImplementedException has no mapper and surfaces as 500.
        throw new WebApplicationException(new NotImplementedException());
    }

    /**
     * Deletes an annotation. Only the annotation creator or a superuser may delete; an annotation with no recorded creator may only be
     * deleted by a superuser.
     *
     * @param id database identifier of the annotation to delete
     * @return {@link IAnnotation}
     * @throws DAOException
     * @throws ContentLibException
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
    public IAnnotation deleteAnnotation(@Parameter(description = "Identifier of the annotation") @PathParam("id") Long id)
            throws DAOException, ContentLibException {
        AnnotationConverter converter = new AnnotationConverter(urls);
        CrowdsourcingAnnotation pAnno = DataManager.getInstance().getDao().getAnnotation(id);
        if (pAnno == null) {
            throw new ContentNotFoundException();
        }

        IAnnotation anno = converter.getAsWebAnnotation(pAnno);
        if (!pAnno.mayDelete(getUser())) {
            throw new ServiceNotAllowedException("Not allowed to delete this annotation");
        }
        try {
            new SqlAnnotationDeleter(DataManager.getInstance().getDao()).delete(pAnno);
        } catch (IOException e) {
            throw new DAOException(e.toString());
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
        pAnno = new CrowdsourcingAnnotation((AbstractAnnotation) anno, null, pi, pageNo);
        User user = getUser();
        if (user != null) {
            pAnno.setCreator(user);
        }
        return pAnno;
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
