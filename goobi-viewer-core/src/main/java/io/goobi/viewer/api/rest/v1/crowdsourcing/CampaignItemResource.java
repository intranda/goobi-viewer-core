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

import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_ANNOTATION;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES_CANVAS;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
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
     *
     * @param servletRequest incoming HTTP servlet request
     * @param urls API URL manager for building and parsing resource URLs
     * @param campaignId campaign database ID used to look up the campaign
     */
    public CampaignItemResource(@Context HttpServletRequest servletRequest, AbstractApiUrlManager urls, @PathParam("campaignId") Long campaignId) {
        this.urls = urls;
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
                updateAnnotationStatusForRecord(campaign, pi, status, Optional.ofNullable(user));
                break;
            case PAGE:
                CrowdsourcingStatus pageStatus = CrowdsourcingStatus.forName(status.getName());
                campaign.setRecordPageStatus(pi, page, pageStatus, Optional.ofNullable(user));
                updateAnnotationStatusForPage(campaign, pi, page, pageStatus, Optional.ofNullable(user));
                break;
            default:
                logger.warn("Wrong campaign statistic mode: {}", campaign.getStatisticMode().name());
                break;
        }
        DataManager.getInstance().getDao().updateCampaign(campaign);
    }

    /**
     *
     * @param campaign campaign whose annotations should be updated
     * @param pi persistent identifier of the record
     * @param page page order number within the record
     * @param crowdsourcingStatus new crowdsourcing status to apply to annotations
     * @param user optional user who triggered the status change
     * @throws DAOException
     */
    private static void updateAnnotationStatusForPage(Campaign campaign, String pi, int page, CrowdsourcingStatus crowdsourcingStatus,
            Optional<User> user) throws DAOException {
        List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForCampaignAndTarget(campaign, pi, page);
        for (CrowdsourcingAnnotation anno : annotations) {
            anno.setPublicationStatus(getPublicationStatus(crowdsourcingStatus));
            if (CrowdsourcingStatus.FINISHED.equals(crowdsourcingStatus)) {
                anno.setAccessCondition(getPublishedAccessCondition(campaign));
                if (campaign.isReviewModeActive() && user.isPresent()) {
                    anno.setReviewer(user.get());
                }
            }
            DataManager.getInstance().getDao().updateAnnotation(anno);
        }
    }

    private static String getPublishedAccessCondition(Campaign campaign) {
        return campaign.isRestrictAnnotationAccess() ? campaign.getAccessConditionValue() : SolrConstants.OPEN_ACCESS_VALUE;
    }

    /**
     *
     * @param campaign campaign whose annotations should be updated
     * @param pi persistent identifier of the record
     * @param crowdsourcingStatus new crowdsourcing status to apply to annotations
     * @param user optional user who triggered the status change
     * @throws DAOException
     */
    private static void updateAnnotationStatusForRecord(Campaign campaign, String pi, CrowdsourcingStatus crowdsourcingStatus,
            Optional<User> user) throws DAOException {
        List<CrowdsourcingAnnotation> annotations = DataManager.getInstance().getDao().getAnnotationsForCampaignAndWork(campaign, pi);
        for (CrowdsourcingAnnotation anno : annotations) {
            anno.setPublicationStatus(getPublicationStatus(crowdsourcingStatus));
            if (CrowdsourcingStatus.FINISHED.equals(crowdsourcingStatus)) {
                anno.setAccessCondition(getPublishedAccessCondition(campaign));
                if (campaign.isReviewModeActive() && user.isPresent()) {
                    anno.setReviewer(user.get());
                }
            }
            DataManager.getInstance().getDao().updateAnnotation(anno);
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
        List<CrowdsourcingAnnotation> annotations =
                DataManager.getInstance().getDao().getAnnotationsForCampaignAndWork(campaign, StringTools.stripPatternBreakingChars(pi));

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
     * @param pages list of annotation pages containing the new or updated annotations
     * @param pi persistent identifier of the annotated record
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should reject annotation id that belongs to a different campaign
     * @should reject annotation id that does not exist
     * @should update annotation that belongs to the same campaign and target
     */
    @PUT
    @Path("/{pi}/annotations")
    @Consumes({ MediaType.APPLICATION_JSON })
    @CORSBinding
    @Operation(tags = { "crowdsourcing", "annotations" },
            summary = "Replace all annotations for a given campaign and record with the ones provided in the request body")
    @ApiResponse(responseCode = "204", description = "Annotations updated successfully")
    @ApiResponse(responseCode = "400", description = "Invalid request body or missing required fields")
    @ApiResponse(responseCode = "403", description = "Forbidden - insufficient permissions for this campaign")
    public void setAnnotationsForManifest(List<AnnotationPage> pages,
            @Parameter(description = "Record persistent identifier") @PathParam("pi") final String pi)
            throws URISyntaxException, DAOException {
        // logger.debug("setAnnotationsForManifest: {}", pi);
        IDAO dao = DataManager.getInstance().getDao();
        Campaign campaign = dao.getCampaign(campaignId);

        String herePi = pi;
        for (AnnotationPage page : pages) {
            URI targetURI = URI.create(page.getId());
            String pageOrderString = urls.parseParameter(
                    urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).build(),
                    targetURI.toString(),
                    "{pageNo}");
            Integer pageOrder = StringUtils.isBlank(pageOrderString) ? null : Integer.parseInt(pageOrderString);

            List<CrowdsourcingAnnotation> existingAnnotations =
                    dao.getAnnotationsForCampaignAndTarget(campaign, StringTools.stripPatternBreakingChars(pi), pageOrder);
            List<CrowdsourcingAnnotation> newAnnotations =
                    page.annotations.stream().map(anno -> createPersistentAnnotation(herePi, pageOrder, anno)).collect(Collectors.toList());

            // Validate ownership for every body-supplied annotation id. Without this guard a
            // campaign collaborator could overwrite or delete annotations belonging to a
            // different campaign by sneaking their database ids into the request body
            // (cross-campaign manipulation, REST-6 / 2026-05-11 audit follow-up).
            //
            // DAOException from getAnnotation/getGenerator is allowed to propagate via the
            // existing `throws DAOException` on this method; we deliberately do not catch
            // or swallow — a permission check that errors out must NOT silently accept the
            // update.
            for (CrowdsourcingAnnotation anno : newAnnotations) {
                if (anno.getId() == null) {
                    continue;
                }
                CrowdsourcingAnnotation existing = dao.getAnnotation(anno.getId());
                if (existing == null) {
                    // Body claims an id that does not (yet) exist. Reject — em.merge() in
                    // updateAnnotation would otherwise be willing to create a row WITH the
                    // body-supplied id, giving a campaign collaborator id-injection.
                    throw new WebApplicationException(
                            "Annotation " + anno.getId() + " does not exist",
                            Response.Status.FORBIDDEN);
                }
                // The body's anno was built by createPersistentAnnotation(herePi, pageOrder, ...),
                // so anno.getTargetPI() == herePi and anno.getTargetPageOrder() == pageOrder.
                // The check below is therefore "existing must point at the URL pi+page".
                if (!Objects.equals(existing.getTargetPI(), anno.getTargetPI())
                        || !Objects.equals(existing.getTargetPageOrder(), anno.getTargetPageOrder())) {
                    throw new WebApplicationException(
                            "Annotation " + anno.getId() + " is not on the requested record/page",
                            Response.Status.FORBIDDEN);
                }
                Question generator = existing.getGenerator();
                if (generator == null || generator.getOwner() == null
                        || !Objects.equals(campaignId, generator.getOwner().getId())) {
                    // Objects.equals also guards against a null campaignId (degenerate path-param).
                    throw new WebApplicationException(
                            "Annotation " + anno.getId() + " does not belong to this campaign",
                            Response.Status.FORBIDDEN);
                }
            }

            //delete existing annotations not contained in response
            for (CrowdsourcingAnnotation anno : existingAnnotations) {
                if (newAnnotations.stream().noneMatch(annoNew -> anno.getId().equals(annoNew.getId()))) {
                    try {
                        dao.deleteAnnotation(anno);
                    } catch (DAOException e) {
                        logger.error("Error deleting annotation: {}", e.getMessage());
                    }
                }
            }

            //add new annotation and update existing ones
            for (CrowdsourcingAnnotation anno : newAnnotations) {
                anno.setAccessCondition(CrowdsourcingStatus.ANNOTATE.name());
                anno.setMotivation(Motivation.DESCRIBING);
                try {
                    if (anno.getId() == null) {
                        dao.addAnnotation(anno);
                    } else {
                        dao.updateAnnotation(anno);
                    }
                } catch (DAOException e) {
                    logger.error("Error persisting annotation: {}", e.getMessage());
                }
            }
        }
    }

    /**
     * @param pi persistent identifier of the annotated record
     * @param pageOrder page order number within the record, or null for record-level annotations
     * @param anno web annotation to convert to a persistent crowdsourcing annotation
     * @return a {@link CrowdsourcingAnnotation}. Either with an existing database id, or without id if ann doesn't has an empty id property
     */
    public CrowdsourcingAnnotation createPersistentAnnotation(String pi, Integer pageOrder, WebAnnotation anno) {
        Long id = null;
        if (anno.getId() != null) {
            String uri = anno.getId().toString();
            String idString = urls.parseParameter(urls.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION).build(), uri, "{id}");
            if (StringUtils.isNotBlank(idString)) {
                id = Long.parseLong(idString);
            }
        }
        return new CrowdsourcingAnnotation(anno, id, pi, pageOrder);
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
