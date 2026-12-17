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
package io.goobi.viewer.managedbeans;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.annotation.PostConstruct;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider.SortOrder;
import io.goobi.viewer.managedbeans.tabledata.TableDataSource;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.export.AnnotationSheetWriter;
import io.goobi.viewer.model.annotation.serialization.AnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.FileAndSolrAnnotationDeleter;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.misc.SelectionManager;

/**
 * @author Florian Alpers
 */
@Named
@ViewScoped
public class AnnotationBean implements Serializable {

    private static final long serialVersionUID = 8377250065305331020L;

    private static final Logger logger = LogManager.getLogger(AnnotationBean.class);

    private static final int DEFAULT_ROWS_PER_PAGE = 15;

    @Inject
    protected CrowdsourcingBean crowdsourcingBean;

    private TableDataProvider<CrowdsourcingAnnotation> lazyModelAnnotations;

    private SelectionManager<String> exportSelection = new SelectionManager<>();

    /** Lister for campaign annotations; null to use {@link SolrAnnotationLister#campaignAnnotations()}. */
    private transient SolrAnnotationLister<CrowdsourcingAnnotation> lister;
    /** Deleter for annotations; null to use {@link FileAndSolrAnnotationDeleter}. */
    private transient AnnotationDeleter deleter;

    private String ownerCampaignId = "";

    private String targetRecordPI = "";

    @PostConstruct
    public void init() {
        if (lazyModelAnnotations == null) {
            lazyModelAnnotations = new TableDataProvider<>(new TableDataSource<CrowdsourcingAnnotation>() {

                private Optional<Long> numCreatedPages = Optional.empty();

                @Override
                public List<CrowdsourcingAnnotation> getEntries(int first, int pageSize, final String sortField, final SortOrder sortOrder,
                        Map<String, String> filters) {
                    String useSortField = sortField;
                    SortOrder useSortOrder = sortOrder;
                    if (StringUtils.isBlank(useSortField)) {
                        // annotation ids are UUIDs, so sort by creation date to show the newest annotations first
                        useSortField = "dateCreated";
                        useSortOrder = SortOrder.DESCENDING;
                    }
                    filters.putAll(getFilters());
                    List<CrowdsourcingAnnotation> ret =
                            getLister().getAnnotations(first, pageSize, useSortField, useSortOrder.asBoolean(), filters, null);
                    exportSelection =
                            new SelectionManager<>(ret.stream().map(CrowdsourcingAnnotation::getAnnotationId).collect(Collectors.toList()));
                    return ret;
                }

                /**
                 * @return map of filter field names to their values
                 */
                public Map<String, String> getFilters() {
                    Map<String, String> filters = new HashMap<>();
                    if (StringUtils.isNotEmpty(getOwnerCampaignId())) {
                        filters.put("generatorId", getOwnerCampaignId());
                    }
                    if (StringUtils.isNotEmpty(getTargetRecordPI())) {
                        filters.put("targetPI", getTargetRecordPI());
                    }

                    return filters;
                }

                @Override
                public long getTotalNumberOfRecords(Map<String, String> filters) {
                    if (!numCreatedPages.isPresent()) {
                        filters.putAll(getFilters());
                        numCreatedPages = Optional.of(getLister().getAnnotationCount(filters, null, null));
                    }
                    return numCreatedPages.orElse(0L);
                }

                @Override
                public void resetTotalNumberOfRecords() {
                    numCreatedPages = Optional.empty();
                }

            });
            lazyModelAnnotations.setEntriesPerPage(DEFAULT_ROWS_PER_PAGE);
            lazyModelAnnotations.getFilter("targetPI_body");
        }
    }

    /**
     * Getter for the field <code>lazyModelAnnotations</code>.
     *
     * @return the {@link io.goobi.viewer.managedbeans.tabledata.TableDataProvider} used for paginated annotation listing in the admin interface
     * @should get all configured annotations
     * @should get all annotations of campaign
     * @should get all annotations of record
     */
    public TableDataProvider<CrowdsourcingAnnotation> getLazyModelAnnotations() {
        return lazyModelAnnotations;
    }

    
    public String getOwnerCampaignId() {
        return ownerCampaignId;
    }

    
    public void setOwnerCampaignId(String ownerCampaignId) {
        this.ownerCampaignId = ownerCampaignId;
    }

    
    public String getTargetRecordPI() {
        return targetRecordPI;
    }

    
    public void setTargetRecordPI(String targetRecordPI) {
        this.targetRecordPI = targetRecordPI;
    }

    
    public SelectionManager<String> getExportSelection() {
        return exportSelection;
    }

    /**
     * Deletes given annotation.
     *
     * @param annotation a {@link io.goobi.viewer.model.annotation.CrowdsourcingAnnotation} object.
     * @return empty string
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String deleteAnnotationAction(CrowdsourcingAnnotation annotation) throws DAOException {
        if (annotation == null) {
            return "";
        }

        try {
            if (getDeleter().delete(annotation)) {
                Messages.info("admin__crowdsoucing_annotation_deleteSuccess");
            } else {
                Messages.info("annotations__saved_index_pending");
            }
            crowdsourcingBean.getLazyModelCampaigns().update();
        } catch (IOException e) {
            logger.error(e.getMessage());
            Messages.error(e.getMessage());
        }

        return "";
    }

    public Optional<Campaign> getOwningCampaign(CrowdsourcingAnnotation anno) {
        try {
            IDAO dao = DataManager.getInstance().getDao();
            if (anno.getGeneratorId() != null) {
                Question question = dao.getQuestion(anno.getGeneratorId());
                if (question != null) {
                    return Optional.ofNullable(question.getOwner());
                }
            }
        } catch (DAOException e) {
            logger.error(e.toString(), e);
        }
        return Optional.empty();
    }

    /**
     * Setter for {@link SelectionManager#setSelectAll(boolean) exportSelection#setSelectAll(boolean)} is placed here to avoid jsf confusing it with
     * setting a value of the map.
     *
     * @param select if true, selects all annotations; if false, deselects all
     */
    public void setSelectAll(boolean select) {
        this.exportSelection.setSelectAll(select);
    }

    /**
     * Getter for {@link SelectionManager#isSelectAll() exportSelection#isSelectAll()} is placed here to avoid jsf confusing it with getting a value
     * of the map.
     *
     * @return always false to deselect the select all button when loading the page
     */
    public boolean isSelectAll() {
        return false;
        //this.exportSelection.isSelectAll();
    }

    public void downloadAllAnnotations() throws IOException, DAOException {
        downloadAnnotations(getLister().getAllAnnotations());
    }

    /**
     * Creates an excel sheet and write it to download stream.
     *
     * @throws IOException if an I/O error occurs
     */
    public void downloadSelectedAnnotations() throws IOException {
        List<CrowdsourcingAnnotation> selectedAnnos = this.exportSelection.getAllSelected()
                .stream()
                .map(this::getAnnotationById)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());
        logger.debug("Selected {} annotations for excel download", selectedAnnos.size());
        downloadAnnotations(selectedAnnos);
    }

    /**
     * 
     * @param annotations the list of annotations to export
     * @throws IOException if an I/O error occurs
     */
    public void downloadAnnotations(List<CrowdsourcingAnnotation> annotations) throws IOException {
        String fileName = "annotations.xlsx";

        FacesContext fc = FacesContext.getCurrentInstance();
        ExternalContext ec = fc.getExternalContext();
        // Some JSF component library or some Filter might have set some headers in the buffer beforehand.
        // We want to get rid of them, else it may collide.
        ec.responseReset();
        ec.setResponseContentType("application/msexcel");
        ec.setResponseHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + fileName + "\"");
        OutputStream os = ec.getResponseOutputStream();
        AnnotationSheetWriter writer = new AnnotationSheetWriter();
        writer.createExcelSheet(os, annotations);
        // Important! Otherwise JSF will attempt to render the response which obviously
        // will fail since it's already written with a file and closed.
        fc.responseComplete();
    }

    /**
     * @param id annotation id
     * @return the annotation with the given id on the current page of the annotation list
     * @should find annotation of current page by annotation id
     */
    public Optional<CrowdsourcingAnnotation> getAnnotationById(String id) {
        return this.lazyModelAnnotations.getPaginatorList().stream().filter(anno -> Objects.equals(id, anno.getAnnotationId())).findFirst();
    }

    private SolrAnnotationLister<CrowdsourcingAnnotation> getLister() {
        return lister != null ? lister : SolrAnnotationLister.campaignAnnotations();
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
     * @param deleter deleter for annotations; null for {@link FileAndSolrAnnotationDeleter}
     */
    void setDeleter(AnnotationDeleter deleter) {
        this.deleter = deleter;
    }

}
