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
package io.goobi.viewer.api.rest.resourcebuilders;

import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;

import de.intranda.api.annotation.IAnnotation;
import de.intranda.api.annotation.IAnnotationCollection;
import de.intranda.api.annotation.wa.collection.AnnotationCollection;
import de.intranda.api.annotation.wa.collection.AnnotationCollectionBuilder;
import de.intranda.api.annotation.wa.collection.AnnotationPage;
import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import de.intranda.api.iiif.presentation.v2.AnnotationList;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.iiif.presentation.v3.builder.InternalAnnotationPage;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import jakarta.servlet.http.HttpServletRequest;

/**
 * @author Florian Alpers
 */
public class AnnotationsResourceBuilder {

    private final AbstractApiUrlManager urls;
    private final HttpServletRequest request;
    private final AnnotationConverter converter;

    /** Lister for campaign annotations; {@link SolrAnnotationLister#publishedOnly()} is applied on every access. */
    private SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotationLister = SolrAnnotationLister.campaignAnnotations().publishedOnly();
    /** Lister for comments; {@link SolrAnnotationLister#publishedOnly()} is applied on every access. */
    private SolrAnnotationLister<Comment> commentLister = SolrAnnotationLister.comments().publishedOnly();

    private static final Logger logger = LogManager.getLogger(AnnotationsResourceBuilder.class);

    private static final int MAX_ANNOTATIONS_PER_PAGE = 100;

    /**
     * Default constructor.
     *
     * @param urls TheApiUrlManager handling the creation of annotation urls/ids
     * @param request Used to check access to restricted annotations. May be null, which prevents delivering any annotations with accessconditions
     *            other than OPENACCESS
     */
    public AnnotationsResourceBuilder(AbstractApiUrlManager urls, HttpServletRequest request) {
        if (urls == null) {
            throw new IllegalArgumentException("ApiUrlManager must not be null. Configure a rest api with a current ('/api/v1') endpoint");
        }
        this.urls = urls;
        this.request = request;
        converter = new AnnotationConverter(urls);
    }

    public AnnotationCollection getWebAnnotationCollection() throws PresentationException, IndexUnreachableException {
        long count = annotations().getAllAnnotations().stream().filter(anno -> isAccessible(anno, request)).count();
        URI uri = URI.create(urls.path(ANNOTATIONS).build());
        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, count);
        return builder.setItemsPerPage(MAX_ANNOTATIONS_PER_PAGE).buildCollection();
    }

    /**
     *
     * @param page 1-based page number within the annotation collection
     * @return {@link AnnotationPage}
     * @throws IllegalRequestException
     * @throws DAOException
     */
    public AnnotationPage getWebAnnotationPage(Integer page) throws IllegalRequestException, DAOException {
        if (page == null || page < 1) {
            throw new IllegalRequestException("Page number must be at least 1");
        }
        // Use long arithmetic to prevent integer overflow when page is large (e.g. Integer.MAX_VALUE).
        // Stream.skip() accepts long, so this is safe.
        long first = (long) (page - 1) * MAX_ANNOTATIONS_PER_PAGE;
        String sortField = "annotationId";

        List<IAnnotation> annotations = annotations()
                .getAnnotations(0, SolrSearchIndex.MAX_HITS, sortField, false, null, null)
                .stream()
                .filter(anno -> isAccessible(anno, request))
                .skip(first)
                .limit(MAX_ANNOTATIONS_PER_PAGE)
                .map(converter::getAsWebAnnotation)
                .collect(Collectors.toList());

        URI uri = URI.create(urls.path(ANNOTATIONS).build());
        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, annotations.size());
        return builder.setItemsPerPage(MAX_ANNOTATIONS_PER_PAGE).buildPage(annotations, page);
    }

    /**
     * @param anno the annotation to check access for
     * @param request the current HTTP request carrying session/user context
     * @return true if session has access permission to given annotation; false otherwise
     */
    private boolean isAccessible(CrowdsourcingAnnotation anno, HttpServletRequest request) {

        if (StringUtils.isBlank(anno.getAccessCondition()) || anno.getAccessCondition().equals(SolrConstants.OPEN_ACCESS_VALUE)) {
            return true;
        }
        String query = "+" + AnnotationIndexFields.IDDOC + ":"
                + ClientUtils.escapeQueryChars(AnnotationIndexFields.iddoc(anno.getTargetPI(), anno.getAnnotationId()));
        try {
            return AccessConditionUtils.checkAccessPermission(Collections.singleton(anno.getAccessCondition()),
                    IPrivilegeHolder.PRIV_VIEW_UGC, query, request).isGranted();
        } catch (IndexUnreachableException | PresentationException | DAOException e) {
            logger.error("Error ckecking access conditions for annotation {}: {}", anno.getAnnotationId(), e.toString());
            return false;
        }
    }

    /**
     * @param pi persistent identifier of the record
     * @param uri base URI for the annotation collection
     * @return {@link AnnotationCollection}
     * @throws DAOException
     */
    public AnnotationCollection getWebAnnotationCollectionForRecord(String pi, URI uri) throws DAOException {
        long count = annotations().getAnnotationCountForWork(pi);
        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, count);
        AnnotationCollection collection = builder.setItemsPerPage((int) count).buildCollection();
        if (count > 0) {
            try {
                collection.setFirst(new InternalAnnotationPage(getWebAnnotationPageForRecord(pi, uri, 1)));
            } catch (IllegalRequestException e) {
                //no items
            }
        }
        return collection;
    }

    public long countWebAnnotationsForRecord(String pi) throws DAOException {
        return annotations().getAnnotationCountForWork(pi);
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param pageNo physical page number within the record
     * @param uri base URI for the annotation collection
     * @return {@link AnnotationCollection}
     * @throws DAOException
     */
    public AnnotationCollection getWebAnnotationCollectionForPage(String pi, Integer pageNo, URI uri) throws DAOException {
        long count = annotations().getAnnotationCountForTarget(pi, pageNo);
        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, count);
        AnnotationCollection collection = builder.setItemsPerPage((int) count).buildCollection();
        if (count > 0) {
            try {
                collection.setFirst(new InternalAnnotationPage(getWebAnnotationPageForPage(pi, pageNo, uri, 1)));
            } catch (IllegalRequestException e) {
                //no items
            }
        }
        return collection;
    }

    public long countWebAnnotationsForPage(String pi, Integer pageNo) throws DAOException {
        return annotations().getAnnotationCountForTarget(pi, pageNo);
    }

    /**
     * @param pi persistent identifier of the record
     * @param uri base URI for the annotation list
     * @return {@link AnnotationList}
     * @throws DAOException
     */
    public AnnotationList getOAnnotationListForRecord(String pi, URI uri) throws DAOException {
        List<CrowdsourcingAnnotation> data = annotations().getAnnotationsForWork(pi);
        AnnotationList list = new AnnotationList(uri);
        data.stream().map(converter::getAsOpenAnnotation).forEach(list::addResource);
        return list;
    }

    /**
     * @param pi persistent identifier of the record
     * @param pageNo physical page number within the record
     * @param uri base URI for the annotation list
     * @return {@link IAnnotationCollection}
     * @throws DAOException
     */
    public IAnnotationCollection getOAnnotationListForPage(String pi, Integer pageNo, URI uri) throws DAOException {
        List<CrowdsourcingAnnotation> data = annotations().getAnnotationsForTarget(pi, pageNo);
        AnnotationList list = new AnnotationList(uri);
        data.stream().map(converter::getAsOpenAnnotation).forEach(list::addResource);
        return list;
    }

    /**
     * @param pi persistent identifier of the record
     * @param uri base URI for the annotation collection
     * @param page 1-based page number within the annotation collection
     * @return {@link AnnotationPage}
     * @throws DAOException
     * @throws IllegalRequestException
     */
    public AnnotationPage getWebAnnotationPageForRecord(String pi, URI uri, Integer page) throws DAOException, IllegalRequestException {
        if (page == null || page < 1) {
            throw new IllegalRequestException("Page number must be at least 1");
        }
        List<CrowdsourcingAnnotation> data = annotations().getAnnotationsForWork(pi);
        if (data.isEmpty()) {
            throw new IllegalRequestException("Page number is out of bounds");
        }
        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, data.size());
        List<IAnnotation> annos = data.stream().map(converter::getAsWebAnnotation).collect(Collectors.toList());
        return builder.setItemsPerPage(annos.size()).buildPage(annos, page);
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param pageNo physical page number within the record
     * @param uri base URI for the annotation collection
     * @param page 1-based page number within the annotation collection
     * @return {@link AnnotationPage}
     * @throws DAOException
     * @throws IllegalRequestException
     */
    public AnnotationPage getWebAnnotationPageForPage(String pi, Integer pageNo, URI uri, Integer page) throws DAOException, IllegalRequestException {
        if (page == null || page < 1) {
            throw new IllegalRequestException("Page number must be at least 1");
        }
        List<CrowdsourcingAnnotation> data = annotations().getAnnotationsForTarget(pi, pageNo);
        if (data.isEmpty()) {
            throw new IllegalRequestException("Page number is out of bounds");
        }
        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, data.size());
        List<IAnnotation> annos = data.stream().map(converter::getAsWebAnnotation).collect(Collectors.toList());
        return builder.setItemsPerPage(annos.size()).buildPage(annos, page);
    }

    /**
     * @param pi persistent identifier of the record
     * @param uri base URI for the annotation collection
     * @return {@link AnnotationCollection}
     * @throws DAOException
     */
    public AnnotationCollection getWebAnnotationCollectionForRecordComments(String pi, URI uri) throws DAOException {
        List<Comment> data = comments().getAnnotationsForWork(pi);

        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, data.size());
        AnnotationCollection collection = builder.setItemsPerPage(data.size()).buildCollection();
        if (!data.isEmpty()) {
            try {
                collection.setFirst(getWebAnnotationPageForRecordComments(pi, uri, 1));
            } catch (IllegalRequestException | ContentNotFoundException e) {
                //no items
            }
        }
        return collection;
    }

    public long countWebAnnotationsforRecordComments(String pi) throws DAOException {
        return comments().getAnnotationCountForWork(pi);
    }

    /**
     * @param pi persistent identifier of the record
     * @param pageNo physical page number within the record
     * @param uri base URI for the annotation collection
     * @return {@link AnnotationCollection}
     * @throws DAOException
     */
    public AnnotationCollection getWebAnnotationCollectionForPageComments(String pi, int pageNo, URI uri) throws DAOException {
        List<Comment> data = comments().getAnnotationsForTarget(pi, pageNo);

        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, data.size());
        AnnotationCollection collection = builder.setItemsPerPage(data.size()).buildCollection();
        if (!data.isEmpty()) {
            try {
                collection.setFirst(getWebAnnotationPageForPageComments(pi, uri, pageNo, 1));
            } catch (IllegalRequestException e) {
                //no items
            }
        }
        return collection;
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param uri base URI for the annotation collection
     * @param page 1-based page number within the annotation collection
     * @return {@link AnnotationPage}
     * @throws DAOException
     * @throws IllegalRequestException
     */
    public AnnotationPage getWebAnnotationPageForRecordComments(String pi, URI uri, Integer page)
            throws DAOException, IllegalRequestException, ContentNotFoundException {
        if (page == null || page < 1) {
            throw new IllegalRequestException("Page number must be at least 1");
        }
        List<Comment> data = comments().getAnnotationsForWork(pi);
        if (data.isEmpty()) {
            // Record doesn't exist or has no comments; return 404 rather than 400 so that
            // schema-valid requests (syntactically correct pi + page) are not rejected with 400.
            throw new ContentNotFoundException("No comments found for record: " + pi);
        }
        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, data.size());
        return builder.setItemsPerPage(data.size())
                .buildPage(
                        data.stream()
                                .map(converter::getAsWebAnnotation)
                                .collect(Collectors.toList()),
                        page);
    }

    public AnnotationPage getWebAnnotationPageForPageComments(String pi, URI uri, Integer pageNo, Integer collectionPage)
            throws DAOException, IllegalRequestException {
        if (collectionPage == null || collectionPage < 1) {
            throw new IllegalRequestException("Page number must be at least 1");
        }
        List<Comment> data = comments().getAnnotationsForTarget(pi, pageNo);
        if (data.isEmpty()) {
            throw new IllegalRequestException("Page number is out of bounds");
        }
        AnnotationCollectionBuilder builder = new AnnotationCollectionBuilder(uri, data.size());
        return builder.setItemsPerPage(data.size())
                .buildPage(
                        data.stream()
                                .map(converter::getAsWebAnnotation)
                                .collect(Collectors.toList()),
                        collectionPage);
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param uri base URI for the annotation list
     * @return {@link AnnotationList}
     * @throws DAOException
     */
    public AnnotationList getOAnnotationListForRecordComments(String pi, URI uri) throws DAOException {
        List<Comment> data = comments().getAnnotationsForWork(pi);

        AnnotationList list = new AnnotationList(uri);
        data.stream().map(converter::getAsOpenAnnotation).forEach(list::addResource);
        return list;
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param pageNo physical page number within the record
     * @param uri base URI for the annotation list
     * @return {@link AnnotationList}
     * @throws DAOException
     */
    public AnnotationList getOAnnotationListForPageComments(String pi, Integer pageNo, URI uri) throws DAOException {
        List<Comment> data = comments().getAnnotationsForTarget(pi, pageNo);

        AnnotationList list = new AnnotationList(uri);
        data.stream().map(converter::getAsOpenAnnotation).forEach(list::addResource);
        return list;
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param pageNo physical page number within the record
     * @param uri base URI for the annotation page
     * @return {@link AnnotationPage}
     * @throws DAOException
     */
    public AnnotationPage getWebAnnotationPageForPageComments(String pi, Integer pageNo, URI uri) throws DAOException {
        List<Comment> data = comments().getAnnotationsForTarget(pi, pageNo);
        AnnotationPage page = new AnnotationPage(uri);
        data.stream()
                .map(converter::getAsWebAnnotation)
                .collect(Collectors.toList())
                .forEach(c -> page.addItem(c));

        return page;
    }

    private SolrAnnotationLister<CrowdsourcingAnnotation> annotations() {
        return campaignAnnotationLister.publishedOnly();
    }

    private SolrAnnotationLister<Comment> comments() {
        return commentLister.publishedOnly();
    }

    /**
     * Use the given lister for campaign annotations (for tests). Only published annotations are read from it.
     *
     * @param campaignAnnotationLister the lister to use
     */
    void setCampaignAnnotationLister(SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotationLister) {
        this.campaignAnnotationLister = campaignAnnotationLister;
    }

    /**
     * Use the given lister for comments (for tests). Only published comments are read from it.
     *
     * @param commentLister the lister to use
     */
    void setCommentLister(SolrAnnotationLister<Comment> commentLister) {
        this.commentLister = commentLister;
    }
}
