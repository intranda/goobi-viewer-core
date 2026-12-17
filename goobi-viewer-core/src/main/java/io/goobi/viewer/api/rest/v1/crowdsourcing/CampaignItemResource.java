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
package io.goobi.viewer.api.rest.v1.crowdsourcing;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES_CANVAS;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;

import de.intranda.api.annotation.wa.Motivation;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.api.rest.bindings.CORSBinding;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.bindings.CrowdsourcingCampaignBinding;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.api.rest.filters.CrowdsourcingCampaignFilter;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.faces.validators.PIValidator;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.serialization.AnnotationConflictException;
import io.goobi.viewer.model.annotation.serialization.AnnotationRecordNotIndexedException;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.AnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationSaver;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign.StatisticMode;
import io.goobi.viewer.model.crowdsourcing.campaigns.CampaignItem;
import io.goobi.viewer.model.crowdsourcing.campaigns.CampaignRecordPageStatistic;
import io.goobi.viewer.model.crowdsourcing.campaigns.CrowdsourcingStatus;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.iiif.presentation.v2.builder.ManifestBuilder;
import io.goobi.viewer.model.log.LogMessage;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * REST resource for accessing crowdsourcing campaign items and submitting annotations.
 *
 * <p>The following api points are defined:
 * <ul>
 * <li>/crowdsourcing/campaigns/{campaignId}/{pi}/ <br/>
 * GET a {@link io.goobi.viewer.model.crowdsourcing.campaigns.CampaignItem} for the given campaignId and pi, or PUT the status for that
 * combination</li>
 * <li>/crowdsourcing/campaigns/{campaignId}/{pi}/annotations/ <br/>
 * GET a list of annotations for the given campaignId and pi, sorted by target, or PUT the annotations for this combination</li>
 * </ul>
 *
 * @author Florian Alpers
 */
@Hidden
@Path("/crowdsourcing/campaigns/{campaignId}")
@ViewerRestServiceBinding
@CrowdsourcingCampaignBinding
public class CampaignItemResource {

    private static final Logger logger = LogManager.getLogger(CampaignItemResource.class);

    protected AbstractApiUrlManager urls = DataManager.getInstance().getRestApiManager().getDataApiManager(Version.v1).orElse(null);

    private final Long campaignId;

    @Context
    private HttpServletRequest servletRequest;

    /** Lister for campaign annotations; null to use {@link SolrAnnotationLister#campaignAnnotations()}. */
    private SolrAnnotationLister<CrowdsourcingAnnotation> lister;
    /** Saver for annotations; null to use {@link FileAndSolrAnnotationSaver}. */
    private AnnotationSaver saver;
    /** Deleter for annotations; null to use {@link FileAndSolrAnnotationDeleter}. */
    private AnnotationDeleter deleter;

    /**
     * Creates a new CampaignItemResource instance.
     *
     * @param servletRequest incoming HTTP servlet request
     * @param campaignId campaign database ID used to look up the campaign
     */
    public CampaignItemResource(@Context HttpServletRequest servletRequest, @PathParam("campaignId") Long campaignId) {
        this.campaignId = campaignId;
        servletRequest.setAttribute(CrowdsourcingCampaignFilter.CAMPAIGN_ID_REQUEST_ATTRIBUTE, campaignId);
    }

    /**
     * Gets the {@link io.goobi.viewer.model.crowdsourcing.campaigns.CampaignItem} for a campaign and work, containing the URL of the targeted
     * resource (IIIF manifest) and all information to create a GUI for the campaign's questions.
     *
     * @param persistentIdentifier persistent identifier of the target record
     * @param servletRequest incoming HTTP servlet request
     * @return a {@link io.goobi.viewer.model.crowdsourcing.campaigns.CampaignItem}
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if the campaign does not exist or the record is not
     *             one of its targets
     * @should reject record outside campaign targets
     * @should return item for target record
     */
    @GET
    @Path("/{pi}")
    @Produces({ MediaType.APPLICATION_JSON })
    @CORSBinding
    @Operation(tags = { "crowdsourcing" }, summary = "Get the campaign item for a given campaign and record")
    @ApiResponse(responseCode = "200", description = "Campaign item containing questions and status information")
    @ApiResponse(responseCode = "404", description = "Campaign or record not found for the given identifiers")
    public CampaignItem getItemForManifest(
            @Parameter(description = "Record persistent identifier") @PathParam("pi") final String persistentIdentifier,
            @Context HttpServletRequest servletRequest)
            throws URISyntaxException, DAOException, ContentNotFoundException {
        if (persistentIdentifier == null) {
            return null;
        }

        String pi = StringTools.stripPatternBreakingChars(persistentIdentifier);
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(campaignId);
        if (campaign == null) {
            throw new ContentNotFoundException("No campaign found with id " + campaignId);
        }
        // CrowdsourcingCampaignFilter admits only users allowed for the campaign, who may work on all of its targets regardless of record access
        IndexAccess targets = IndexAccess.unrestricted(UnrestrictedUse.CAMPAIGN_TARGETS);
        if (!isCampaignTarget(targets, campaign, pi)) {
            throw new ContentNotFoundException("Record not found: " + pi);
        }

        CampaignItem item = new CampaignItem();
        URI manifestURI = new ManifestBuilder(urls).getManifestURI(pi);
        item.setSource(manifestURI);
        item.setRecordIdentifier(pi);
        item.setCampaign(campaign);
        item.setPageStatisticMode(StatisticMode.PAGE.equals(campaign.getStatisticMode()));
        if (item.isPageStatisticMode() && campaign.getStatistics().get(pi) != null) {
            for (String key : campaign.getStatistics().get(pi).getPageStatistics().keySet()) {
                CampaignRecordPageStatistic pageStatistic = campaign.getStatistics().get(pi).getPageStatistics().get(key);
                if (pageStatistic.getPage() != null) {
                    item.getPageStatusMap().put(pageStatistic.getPage(), pageStatistic.getStatus().name());
                }
            }
            logger.debug("pageStatusMap set");
        }
        String herePi = pi;
        if (campaign.isShowLog()) {
            item.setLog(campaign.getLogMessages()
                    .stream()
                    .filter(m -> m.getPi().equals(herePi))
                    .map(clm -> new LogMessage(clm, servletRequest))
                    .collect(Collectors.toList()));
        }
        try {
            List<String> allMetadataFields =
                    campaign.getQuestions().stream().flatMap(q -> q.getMetadataFields().stream()).distinct().collect(Collectors.toList());
            String query = SolrConstants.PI + ":" + pi;
            SolrDocument doc = targets.getFirstDoc(query, allMetadataFields);
            if (doc == null) {
                throw new ContentNotFoundException("Record not found: " + pi);
            }
            Map<String, List<String>> fieldValueMap =
                    doc.getFieldNames().stream().collect(Collectors.toMap(field -> field, field -> getFieldValues(doc, field)));
            item.setMetadata(fieldValueMap);
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Error getting metadata valued for campaign item ", e);
        }

        return item;
    }

    /**
     * Returns whether the record with the given identifier is a target of the given campaign, i.e. a work with images matched by the campaign
     * query. Fails closed if the query cannot be executed.
     */
    private static boolean isCampaignTarget(IndexAccess targets, Campaign campaign, String pi) {
        StringBuilder query = new StringBuilder("+").append(SolrConstants.ISWORK)
                .append(":true +")
                .append(SolrConstants.BOOL_IMAGEAVAILABLE)
                .append(":true +")
                .append(SolrConstants.PI)
                .append(':')
                .append(ClientUtils.escapeQueryChars(pi));
        if (StringUtils.isNotBlank(campaign.getSolrQuery())) {
            query.append(" +(").append(campaign.getSolrQuery()).append(')');
        }
        try {
            return targets.getHitCount(query.toString()) > 0;
        } catch (IndexUnreachableException | PresentationException e) {
            logger.error("Target check of campaign {} failed: {}", campaign.getId(), e.getMessage());
            return false;
        }
    }

    private static List<String> getFieldValues(SolrDocument doc, String field) {
        return doc.getFieldValues(field).stream().map(SolrTools::getAsString).collect(Collectors.toList());
    }

    /**
     * Sets the {@link io.goobi.viewer.model.crowdsourcing.campaigns.CrowdsourcingStatus} for the given campaign and work and records the
     * {@link io.goobi.viewer.model.security.user.User} who made the change.
     *
     * @param item campaign item containing the new crowdsourcing status
     * @param persistentIdentifier persistent identifier of the target record
     * @param page page order number within the record
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should ignore creatorURI from body
     */
    @PUT
    @Path("/{pi}/{page}")
    @Consumes({ MediaType.APPLICATION_JSON })
    @CORSBinding
    @Operation(tags = { "crowdsourcing" }, summary = "Set the crowdsourcing status for a given campaign, record and page")
    @ApiResponse(responseCode = "204", description = "Status updated successfully")
    @ApiResponse(responseCode = "400", description = "Item or status is missing from the request body")
    @ApiResponse(responseCode = "409", description = "An annotation of the record or page was changed concurrently")
    public void setItemForManifest(CampaignItem item,
            @Parameter(description = "Record persistent identifier") @PathParam("pi") final String persistentIdentifier,
            @Parameter(description = "Page order number") @PathParam("page") int page)
            throws DAOException {
        if (item == null) {
            throw new IllegalArgumentException("item may not be null");
        }

        String pi = persistentIdentifier;
        if (pi != null) {
            pi = StringTools.stripPatternBreakingChars(pi);
        }
        // logger.debug("setItemForManifest: {}/{}", pi, page);
        CrowdsourcingStatus status = item.getRecordStatus();
        if (status == null) {
            logger.error("Status not found: {}", item.getRecordStatus());
            return;
        }
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(campaignId);
        if (campaign == null) {
            logger.error("Campaign not found: {}", campaignId);
            return;
        }

        // Resolve the user that "owns" the status update strictly from the authenticated session,
        // never from the request body: a body-supplied creatorURI would let any campaign
        // collaborator attribute updates to arbitrary other users.
        // The campaign-level @CrowdsourcingCampaignBinding has already validated that the caller
        // is allowed for this campaign - so the caller IS the rightful user. Same accessor as
        // the filter (CrowdsourcingCampaignFilter) to stay consistent.
        User user = BeanUtils.getUserBean() != null ? BeanUtils.getUserBean().getUser() : null;

        switch (campaign.getStatisticMode()) {
            case RECORD:
                campaign.setRecordStatus(pi, status, Optional.ofNullable(user));
                updateAnnotationStatusForRecord(campaign, pi, status);
                break;
            case PAGE:
                CrowdsourcingStatus pageStatus = CrowdsourcingStatus.forName(status.getName());
                campaign.setRecordPageStatus(pi, page, pageStatus, Optional.ofNullable(user));
                updateAnnotationStatusForPage(campaign, pi, page, pageStatus);
                break;
            default:
                logger.warn("Wrong campaign statistic mode: {}", campaign.getStatisticMode().name());
                break;
        }
        DataManager.getInstance().getDao().updateCampaign(campaign);
    }

    /**
     * Sets the publication status (and, if finished, the access condition) of all annotations of the campaign on the given page and saves them.
     *
     * @param campaign campaign whose annotations should be updated
     * @param pi persistent identifier of the record
     * @param page page order number within the record
     * @param crowdsourcingStatus new crowdsourcing status to apply to annotations
     */
    private void updateAnnotationStatusForPage(Campaign campaign, String pi, int page, CrowdsourcingStatus crowdsourcingStatus) {
        updateAnnotationStatus(campaign, getLister().getAnnotationsForCampaignAndTarget(campaign, pi, page), crowdsourcingStatus);
    }

    /**
     * Sets the publication status (and, if finished, the access condition) of all annotations of the campaign on the given record and saves
     * them.
     *
     * @param campaign campaign whose annotations should be updated
     * @param pi persistent identifier of the record
     * @param crowdsourcingStatus new crowdsourcing status to apply to annotations
     */
    private void updateAnnotationStatusForRecord(Campaign campaign, String pi, CrowdsourcingStatus crowdsourcingStatus) {
        updateAnnotationStatus(campaign, getLister().getAnnotationsForCampaignAndWork(campaign, pi), crowdsourcingStatus);
    }

    /**
     * Reviewers are no longer recorded in the annotation; they are kept in the campaign statistics.
     */
    private void updateAnnotationStatus(Campaign campaign, List<CrowdsourcingAnnotation> annotations, CrowdsourcingStatus crowdsourcingStatus) {
        if (annotations.isEmpty()) {
            return;
        }
        for (CrowdsourcingAnnotation anno : annotations) {
            anno.setPublicationStatus(getPublicationStatus(crowdsourcingStatus));
            if (CrowdsourcingStatus.FINISHED.equals(crowdsourcingStatus)) {
                anno.setAccessCondition(getPublishedAccessCondition(campaign));
            }
        }
        save(annotations);
    }

    private static String getPublishedAccessCondition(Campaign campaign) {
        return campaign.isRestrictAnnotationAccess() ? campaign.getAccessConditionValue() : SolrConstants.OPEN_ACCESS_VALUE;
    }

    /**
     * Saves the given annotations with a single call of the saver.
     *
     * @throws WebApplicationException 409 if an annotation was changed since it was loaded, 400 if the record of an annotation is not indexed,
     *             500 if the annotations cannot be saved
     */
    private void save(List<CrowdsourcingAnnotation> annotations) {
        try {
            if (!getSaver().save(annotations.toArray(new PersistentAnnotation[0]))) {
                logger.warn("Annotations saved, but the search index could not be updated. Reindexing has been requested.");
            }
        } catch (AnnotationConflictException e) {
            throw new WebApplicationException(e.getMessage(), Response.Status.CONFLICT);
        } catch (AnnotationRecordNotIndexedException e) {
            throw new WebApplicationException(e.getMessage(), Response.Status.BAD_REQUEST);
        } catch (IOException e) {
            logger.error("Error saving annotations: {}", e.getMessage());
            throw new WebApplicationException("Error saving annotations", Response.Status.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     *
     * @param crowdsourcingStatus crowdsourcing workflow status to convert
     * @return {@link PublicationStatus}
     */
    private static PublicationStatus getPublicationStatus(CrowdsourcingStatus crowdsourcingStatus) {
        switch (crowdsourcingStatus) {
            case ANNOTATE:
                return PublicationStatus.CREATING;
            case REVIEW:
                return PublicationStatus.REVIEW;
            case FINISHED:
                return PublicationStatus.PUBLISHED;
            default:
                return PublicationStatus.CREATING;
        }

    }

    /**
     * Gets all annotations for the given campaign and work, sorted by target.
     *
     * @param pi persistent identifier of the record to query annotations for
     * @param request incoming HTTP servlet request
     * @return A map of target URIs (manifest or canvas) mapped to a submap of question URIs mapped to questions
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    @GET
    @Path("/{pi}/annotations")
    @Produces({ MediaType.APPLICATION_JSON })
    @CORSBinding
    @Operation(tags = { "crowdsourcing", "annotations" }, summary = "Get all annotations for a given campaign and record")
    @ApiResponse(responseCode = "200", description = "List of W3C Web Annotations for the given campaign and record")
    public List<WebAnnotation> getAnnotationsForManifest(
            @Parameter(description = "Record persistent identifier") @PathParam("pi") final String pi, @Context HttpServletRequest request)
            throws URISyntaxException, DAOException {
        // logger.debug("getAnnotationsForManifest: {}", pi);
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(campaignId);
        List<CrowdsourcingAnnotation> annotations = getLister().getAnnotationsForCampaignAndWork(campaign, StringTools.stripPatternBreakingChars(pi));

        List<WebAnnotation> webAnnotations = new ArrayList<>();
        for (CrowdsourcingAnnotation anno : annotations) {
            if (StringUtils.isNotBlank(anno.getBody())) {
                WebAnnotation webAnno = new AnnotationConverter(urls).getAsWebAnnotation(anno);
                webAnnotations.add(webAnno);
            }
        }

        return webAnnotations;
    }

    /**
     * Takes a map of annotation target (canvas/manifest) ids and replaces all annotations for the given campaign, pi and targeted pages if target is
     * canvas) with the ones contained in the map.
     *
     * <p>
     * All annotations are checked before anything is written. Existing annotations missing from the request are deleted with a single call of the
     * deleter, all others are saved with a single call of the saver. Annotations sent by the client are never published by this request: their
     * status is always {@link PublicationStatus#CREATING}; it is changed by {@link #setItemForManifest(CampaignItem, String, int)}. There is no
     * conflict check for these annotations (last write wins), because the campaign client overwrites {@code modified} itself.
     *
     * @param pages list of annotation pages containing the new or updated annotations
     * @param pi persistent identifier of the annotated record
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should reject annotation id that belongs to a different campaign
     * @should reject annotation id that does not exist
     * @should reject annotation on other record or page
     * @should reject new annotation with generator of other campaign
     * @should delete missing and save rest in one call
     * @should never publish client input
     * @should return 409 on conflict
     * @should save edited annotation without conflict check
     * @should return 400 for invalid id
     * @should return 400 for invalid pi
     */
    @PUT
    @Path("/{pi}/annotations")
    @Consumes({ MediaType.APPLICATION_JSON })
    @CORSBinding
    @Operation(tags = { "crowdsourcing", "annotations" },
            summary = "Replace all annotations for a given campaign and record with the ones provided in the request body")
    @ApiResponse(responseCode = "204", description = "Annotations updated successfully")
    @ApiResponse(responseCode = "400", description = "Invalid request body, invalid annotation id or missing generator")
    @ApiResponse(responseCode = "403", description = "Forbidden - an annotation belongs to another campaign, record or page")
    @ApiResponse(responseCode = "409", description = "An annotation was changed by someone else since it was loaded")
    public void setAnnotationsForManifest(List<AnnotationPage> pages,
            @Parameter(description = "Record persistent identifier") @PathParam("pi") final String pi)
            throws URISyntaxException, DAOException {
        if (pages == null) {
            throw new WebApplicationException("Request body must not be null", Response.Status.BAD_REQUEST);
        }
        Campaign campaign = DataManager.getInstance().getDao().getCampaign(campaignId);
        if (campaign == null) {
            throw new WebApplicationException("No campaign found with id " + campaignId, Response.Status.NOT_FOUND);
        }
        String strippedPi = StringTools.stripPatternBreakingChars(pi);
        // the identifier becomes a folder name and a field value in the search index
        if (!PIValidator.validatePi(strippedPi)) {
            throw new WebApplicationException("Invalid persistent identifier: " + strippedPi, Response.Status.BAD_REQUEST);
        }
        Set<Long> questionIds = campaign.getQuestions() == null ? Collections.emptySet()
                : campaign.getQuestions().stream().map(Question::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        AnnotationConverter converter = new AnnotationConverter(urls);

        // Check everything before writing anything
        List<CrowdsourcingAnnotation> toDelete = new ArrayList<>();
        List<CrowdsourcingAnnotation> toSave = new ArrayList<>();
        for (AnnotationPage page : pages) {
            if (page == null || page.getId() == null || page.getAnnotations() == null) {
                throw new WebApplicationException("Annotation page without id or annotations", Response.Status.BAD_REQUEST);
            }
            URI targetURI = URI.create(page.getId());
            String pageOrderString = urls.parseParameter(
                    urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).build(),
                    targetURI.toString(),
                    "{pageNo}");
            Integer pageOrder = StringUtils.isBlank(pageOrderString) ? null : Integer.parseInt(pageOrderString);

            List<CrowdsourcingAnnotation> newAnnotations = new ArrayList<>();
            for (WebAnnotation webAnno : page.getAnnotations()) {
                newAnnotations.add(createPersistentAnnotation(converter, webAnno, strippedPi, pageOrder, questionIds));
            }

            // existing annotations not contained in the request are deleted
            Set<String> keptIds = newAnnotations.stream()
                    .map(PersistentAnnotation::getAnnotationId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            getLister().getAnnotationsForCampaignAndTarget(campaign, strippedPi, pageOrder)
                    .stream()
                    .filter(anno -> !keptIds.contains(anno.getAnnotationId()))
                    .forEach(toDelete::add);

            for (CrowdsourcingAnnotation anno : newAnnotations) {
                anno.setAccessCondition(CrowdsourcingStatus.ANNOTATE.name());
                anno.setMotivation(Motivation.DESCRIBING);
                toSave.add(anno);
            }
        }

        // Save first: if an annotation was changed concurrently, nothing is deleted
        if (!toSave.isEmpty()) {
            save(toSave);
        }
        if (!toDelete.isEmpty()) {
            try {
                if (!getDeleter().delete(toDelete.toArray(new PersistentAnnotation[0]))) {
                    logger.warn("Annotations deleted, but the search index could not be updated. Reindexing has been requested.");
                }
            } catch (IOException e) {
                logger.error("Error deleting annotations: {}", e.getMessage());
                throw new WebApplicationException("Error deleting annotations", Response.Status.INTERNAL_SERVER_ERROR);
            }
        }
    }

    /**
     * Converts an annotation sent by the campaign client and checks that it may be written by this campaign.
     *
     * <p>
     * The annotation id is read exclusively via {@link AnnotationConverter#parseAnnotationId(URI)}: a URI that is not an annotation URI of this
     * viewer, or contains an invalid id, is rejected (400). Without id, a new annotation is created. With id, the stored annotation must exist,
     * belong to this campaign and target the requested record and page (otherwise 403). The version stamp is not set (no conflict check). The
     * generator must be a question of this campaign (403; 400 if missing). The publication status is always
     * {@link PublicationStatus#CREATING}, regardless of the status sent by the client.
     *
     * @param converter converter for the configured API urls
     * @param webAnno annotation sent by the client
     * @param pi persistent identifier of the record of the request
     * @param pageOrder page of the request; null for record level annotations
     * @param questionIds ids of the questions of this campaign
     * @return the annotation to save; without annotationId if it is new
     * @throws WebApplicationException if the annotation is invalid (400) or must not be written by this campaign (403)
     */
    CrowdsourcingAnnotation createPersistentAnnotation(AnnotationConverter converter, WebAnnotation webAnno, String pi, Integer pageOrder,
            Set<Long> questionIds) {
        if (webAnno == null) {
            throw new WebApplicationException("Annotation must not be null", Response.Status.BAD_REQUEST);
        }
        Optional<String> annotationId;
        try {
            annotationId = converter.parseAnnotationId(webAnno.getId());
        } catch (IllegalArgumentException e) {
            throw new WebApplicationException("Invalid annotation id: " + webAnno.getId(), Response.Status.BAD_REQUEST);
        }
        if (webAnno.getId() != null && annotationId.isEmpty()) {
            throw new WebApplicationException("Not an annotation URI of this viewer: " + webAnno.getId(), Response.Status.BAD_REQUEST);
        }

        CrowdsourcingAnnotation existing = null;
        if (annotationId.isPresent()) {
            // Validate ownership for every body-supplied annotation id. Without this guard a campaign collaborator could overwrite or delete
            // annotations belonging to a different campaign by sneaking their ids into the request body (REST-6 / 2026-05-11 audit follow-up).
            existing = getLister().getAnnotation(annotationId.get())
                    .orElseThrow(() -> new WebApplicationException("Annotation " + annotationId.get() + " does not exist",
                            Response.Status.FORBIDDEN));
            if (!Objects.equals(existing.getTargetPI(), pi) || !Objects.equals(existing.getTargetPageOrder(), pageOrder)) {
                throw new WebApplicationException("Annotation " + annotationId.get() + " is not on the requested record/page",
                        Response.Status.FORBIDDEN);
            }
            if (existing.getGeneratorId() == null || !questionIds.contains(existing.getGeneratorId())) {
                throw new WebApplicationException("Annotation " + annotationId.get() + " does not belong to this campaign",
                        Response.Status.FORBIDDEN);
            }
        }

        PersistentAnnotation converted = converter.getAsPersistentAnnotation(webAnno, pi, pageOrder);
        if (!(converted instanceof CrowdsourcingAnnotation)) {
            throw new WebApplicationException("Not a campaign annotation: " + webAnno.getId(), Response.Status.BAD_REQUEST);
        }
        CrowdsourcingAnnotation anno = (CrowdsourcingAnnotation) converted;
        if (anno.getGeneratorId() == null) {
            throw new WebApplicationException("Annotation without question", Response.Status.BAD_REQUEST);
        }
        if (!questionIds.contains(anno.getGeneratorId())) {
            throw new WebApplicationException("Question of annotation does not belong to this campaign", Response.Status.FORBIDDEN);
        }
        // the converter takes the last path segment of any URI; only the checked id is used
        anno.setAnnotationId(annotationId.orElse(null));
        // the converter treats a missing status as PUBLISHED; client input must never be published directly
        anno.setPublicationStatus(PublicationStatus.CREATING);
        // No conflict check for campaign annotations (last write wins, as before): the campaign client overwrites "modified" with its own
        // clock whenever the text changes (Crowdsourcing.Annotation.Plaintext/Richtext/AuthorityResource.js: setModified(new Date())), so
        // the sent value is no version stamp of the stored annotation and would cause a false conflict on every edit
        anno.setLoadedVersion(null);
        if (existing != null && anno.getDateCreated() == null) {
            anno.setDateCreated(existing.getDateCreated());
        }
        return anno;
    }

    private SolrAnnotationLister<CrowdsourcingAnnotation> getLister() {
        return lister != null ? lister : SolrAnnotationLister.campaignAnnotations();
    }

    private AnnotationSaver getSaver() {
        return saver != null ? saver : new FileAndSolrAnnotationSaver();
    }

    private AnnotationDeleter getDeleter() {
        return deleter != null ? deleter : new FileAndSolrAnnotationDeleter();
    }

    /**
     * @param lister lister for campaign annotations; null for {@link SolrAnnotationLister#campaignAnnotations()}
     */
    void setLister(SolrAnnotationLister<CrowdsourcingAnnotation> lister) {
        this.lister = lister;
    }

    /**
     * @param saver saver for annotations; null for {@link FileAndSolrAnnotationSaver}
     */
    void setSaver(AnnotationSaver saver) {
        this.saver = saver;
    }

    /**
     * @param deleter deleter for annotations; null for {@link FileAndSolrAnnotationDeleter}
     */
    void setDeleter(AnnotationDeleter deleter) {
        this.deleter = deleter;
    }

    /**
     * Used to create or read a list of WebAnnotations sorted by their target (a iiif manifest or canvas).
     *
     * @author Florian Alpers
     */
    public static class AnnotationPage {
        private String id;
        private List<WebAnnotation> annotations;

        
        public String getId() {
            return id;
        }

        
        public void setId(String id) {
            this.id = id;
        }

        
        public List<WebAnnotation> getAnnotations() {
            return annotations;
        }

        
        public void setAnnotations(List<WebAnnotation> annotations) {
            this.annotations = annotations;
        }
    }

}
