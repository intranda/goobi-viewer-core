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
package io.goobi.viewer.model.iiif.presentation.v3.builder;

import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_ALTO;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_ANNOTATIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_ALTO;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_IMAGE;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_IMAGE_PDF;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_FILES_PLAINTEXT;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PDF;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PLAINTEXT;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_RECORD;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import de.intranda.api.annotation.wa.collection.AnnotationPage;
import de.intranda.api.iiif.presentation.IPresentationModelElement;
import de.intranda.api.iiif.presentation.enums.Format;
import de.intranda.api.iiif.presentation.enums.ViewingHint;
import de.intranda.api.iiif.presentation.v3.AbstractPresentationModelElement3;
import de.intranda.api.iiif.presentation.v3.Canvas3;
import de.intranda.api.iiif.presentation.v3.Collection3;
import de.intranda.api.iiif.presentation.v3.IPresentationModelElement3;
import de.intranda.api.iiif.presentation.v3.LabeledResource;
import de.intranda.api.iiif.presentation.v3.Manifest3;
import de.intranda.api.iiif.presentation.v3.Range3;
import de.intranda.api.iiif.search.AutoSuggestService;
import de.intranda.api.iiif.search.SearchService;
import de.intranda.api.services.Service;
import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.SimpleMetadataValue;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.ApiPath;
import io.goobi.viewer.api.rest.resourcebuilders.AnnotationsResourceBuilder;
import io.goobi.viewer.api.rest.v2.auth.AuthorizationFlowTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.model.ManifestLinkConfiguration;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.iiif.presentation.v3.builder.LinkingProperty.LinkingTarget;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.variables.VariableReplacer;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.pageloader.AbstractPageLoader;
import io.goobi.viewer.model.viewer.pageloader.IPageLoader;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.UriBuilder;

/**
 * Builds IIIF Presentation API v3 Manifest resources from Solr index data and content files.
 *
 * @author Florian Alpers
 */
public class ManifestBuilder extends AbstractBuilder {

    private static final Logger logger = LogManager.getLogger(ManifestBuilder.class);

    private final CanvasBuilder canvasBuilder;

    /**
     * Creates a new ManifestBuilder instance.
     *
     * @param apiUrlManager URL manager providing API endpoint paths
     * @param request current HTTP servlet request
     */
    public ManifestBuilder(AbstractApiUrlManager apiUrlManager, HttpServletRequest request) {
        super(apiUrlManager, request);
        this.canvasBuilder = new CanvasBuilder(urls, request);

    }

    /**
     *
     * @param pi persistent identifier of the record to build
     * @return {@link IPresentationModelElement3}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws ContentLibException if the requested content cannot be processed
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws DAOException if a database error occurs
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @should throw ContentNotFoundException if no document found
     */
    public IPresentationModelElement3 build(String pi)
            throws PresentationException, IndexUnreachableException, ContentLibException, URISyntaxException, DAOException {

        List<StructElement> documents = this.dataRetriever.getDocumentWithChildren(pi);
        if (documents.isEmpty()) {
            throw new ContentNotFoundException("No document found for pi " + pi);
        }

        StructElement mainDocument = documents.get(0);
        List<StructElement> childDocuments = documents.subList(1, documents.size());

        AbstractPresentationModelElement3 manifest = generateManifest(mainDocument, Optional.empty());

        if (manifest instanceof Manifest3 manifest3) {
            addAnchor(manifest3, mainDocument.getMetadataValue(SolrConstants.PI_ANCHOR));
            addPages(mainDocument, manifest3);
            addStructures(mainDocument, childDocuments, manifest3);
            addAnnotations(mainDocument.getPi(), (Manifest3) manifest, request);
        } else if (manifest instanceof Collection3 col3) {
            addVolumes(childDocuments, col3);
        }

        return manifest;
    }

    public IPresentationModelElement build(String pi, Integer pageNo) throws PresentationException,
            IndexUnreachableException, ContentLibException, URISyntaxException, DAOException {
        StructElement mainDocument = this.dataRetriever.getDocument(pi);

        AbstractPresentationModelElement3 manifest = generateManifest(mainDocument, Optional.ofNullable(pageNo));

        if (manifest instanceof Manifest3 manifest3) {
            addAnchor(manifest3, mainDocument.getMetadataValue(SolrConstants.PI_ANCHOR));
            addPage(manifest3, mainDocument, pageNo);
            addAnnotations(mainDocument.getPi(), pageNo, manifest3, this.request);
        } else if (manifest instanceof Collection3) {
            throw new IllegalRequestException("Cannot build a page manifest: PI refers to an anchor record without pages");
        }

        return manifest;
    }

    /**
     * Adds the anchor record to the given volume manifest as <code>partOf</code>, if the request may list the anchor.
     *
     * @param manifest volume manifest to add the anchor reference to
     * @param anchorPI persistent identifier of the anchor record
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should add anchor if it may be listed
     * @should omit anchor if it may not be listed
     */
    public void addAnchor(Manifest3 manifest, String anchorPI)
            throws PresentationException, IndexUnreachableException, URISyntaxException, DAOException {

        /*ANCHOR*/
        if (StringUtils.isNotBlank(anchorPI)) {
            // The anchor is a different record, so it is shown only if the request may list it
            SolrDocument anchorDoc = IndexAccess.filtered(request)
                    .getFirstDoc(SolrConstants.PI + ":\"" + anchorPI + '"', List.of(SolrConstants.LABEL));
            if (anchorDoc == null) {
                return;
            }
            Collection3 anchor = new Collection3(getManifestURI(anchorPI), anchorPI);
            String anchorTitle = Optional.ofNullable(SolrTools.getSingleFieldValue(anchorDoc, SolrConstants.LABEL))
                    .map(Object::toString)
                    .orElse(null);
            if (StringUtils.isNotBlank(anchorTitle)) {
                anchor.setLabel(new SimpleMetadataValue(anchorTitle));
            }
            manifest.addWithin(anchor);
        }

    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param manifest IIIF manifest to add annotations to
     * @param request current HTTP servlet request
     */
    private void addAnnotations(String pi, Manifest3 manifest, HttpServletRequest request) {
        try {
            ApiPath apiPath = urls.path(RECORDS_RECORD, RECORDS_ANNOTATIONS).params(pi);
            URI uri = URI.create(apiPath.build());

            boolean accessGranted = isAccessGranted(pi, IPrivilegeHolder.PRIV_VIEW_UGC);

            AnnotationPage crowdAnnos = new AnnotationsResourceBuilder(urls, request).getWebAnnotationCollectionForRecord(pi, uri).getFirst();
            if (crowdAnnos != null && !crowdAnnos.getItems().isEmpty()) {

                InternalAnnotationPage annoPage = new InternalAnnotationPage(crowdAnnos);
                if (!accessGranted) {
                    annoPage.setItems(Collections.emptyList());
                    for (Service service : AuthorizationFlowTools.getAuthServicesRecord(pi, IPrivilegeHolder.PRIV_VIEW_UGC)) {
                        annoPage.addService(service);
                    }
                }
                manifest.addAnnotations(annoPage);
            }
            AnnotationPage comments = new AnnotationsResourceBuilder(urls, request).getWebAnnotationCollectionForRecordComments(pi, uri).getFirst();
            if (comments != null && !comments.getItems().isEmpty()) {

                InternalAnnotationPage annoPage = new InternalAnnotationPage(comments);
                if (!accessGranted) {
                    annoPage.setItems(Collections.emptyList());
                    for (Service service : AuthorizationFlowTools.getAuthServicesRecord(pi, IPrivilegeHolder.PRIV_VIEW_UGC)) {
                        annoPage.addService(service);
                    }
                }
                manifest.addAnnotations(annoPage);
            }
        } catch (DAOException e) {
            logger.error("Error adding annotations to manifest: {}", e.toString(), e);
        } catch (PresentationException e) {
            logger.error("Error checking access conditions for annotations to manifest: {}", e.toString(), e);
        }
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param pageNo physical page number to filter annotations by
     * @param manifest IIIF manifest to add annotations to
     * @param request current HTTP servlet request
     */
    private void addAnnotations(String pi, int pageNo, Manifest3 manifest, HttpServletRequest request) {
        try {
            ApiPath apiPath = urls.path(RECORDS_RECORD, RECORDS_ANNOTATIONS).params(pi);
            URI uri = URI.create(apiPath.build());
            AnnotationPage crowdAnnos = new AnnotationsResourceBuilder(urls, request).getWebAnnotationCollectionForPage(pi, pageNo, uri).getFirst();
            if (crowdAnnos != null && !crowdAnnos.getItems().isEmpty()) {
                manifest.addAnnotations(new InternalAnnotationPage(crowdAnnos));
            }
            AnnotationPage comments =
                    new AnnotationsResourceBuilder(urls, request).getWebAnnotationCollectionForPageComments(pi, pageNo, uri).getFirst();
            if (comments != null && !comments.getItems().isEmpty()) {
                manifest.addAnnotations(new InternalAnnotationPage(comments));
            }
        } catch (DAOException e) {
            logger.error("Error adding annotations to manifest: {}", e.toString(), e);
        }
    }

    /**
     * @param childDocuments list of volume struct elements to add as items
     * @param manifest IIIF collection manifest to add volumes to
     */
    private void addVolumes(List<StructElement> childDocuments, Collection3 manifest) {
        for (StructElement volume : childDocuments) {
            try {
                IPresentationModelElement child = generateManifest(volume, Optional.empty());
                if (child instanceof Manifest3 manifest3) {
                    manifest.addItem(manifest3);
                }
            } catch (PresentationException e) {
                logger.error("Error creating child manigest for {}", volume);
            }
        }
    }

    /**
     * @param mainDocument top structure element of the record
     * @param childDocuments list of child struct elements for range building
     * @param manifest IIIF manifest to add ranges to
     * @throws ContentNotFoundException if the requested content cannot be found
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private void addStructures(StructElement mainDocument, List<StructElement> childDocuments, Manifest3 manifest)
            throws ContentNotFoundException, PresentationException {
        RangeBuilder rangeBuilder = new RangeBuilder(urls, this.request);
        Range3 topRange = rangeBuilder.build(mainDocument, childDocuments, null);
        topRange.getItems()
                .stream()
                .filter(Range3.class::isInstance)
                .map(Range3.class::cast)
                .forEach(manifest::addRange);
    }

    /**
     * generateManifest.
     *
     * @param ele a {@link io.goobi.viewer.model.viewer.StructElement} object.
     * @param pageNo optional 1-based page number to pre-select in the manifest viewer
     * @return the generated IIIF v3 Manifest or Collection for the given structure element
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private AbstractPresentationModelElement3 generateManifest(StructElement ele, Optional<Integer> pageNo) throws PresentationException {

        final AbstractPresentationModelElement3 manifest;

        if (ele.isAnchor()) {
            manifest = new Collection3(getManifestURI(ele.getPi()), ele.getPi());
            manifest.addBehavior(ViewingHint.multipart);
        } else {
            ele.setImageNumber(1);
            manifest = new Manifest3(getManifestURI(ele.getPi()));
            SearchService search = new SearchService(this.getSearchServiceURI(ele.getPi()));
            AutoSuggestService autoComplete = new AutoSuggestService(this.getAutoCompleteServiceURI(ele.getPi()));
            search.addService(autoComplete);
            manifest.addService(search);
        }

        populateData(ele, manifest, pageNo);

        return manifest;
    }

    /**
     * @param ele top structure element whose pages to load
     * @param manifest IIIF manifest to add canvas items to
     * @throws DAOException if a database error occurs
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws ContentLibException if the requested content cannot be processed
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private void addPages(StructElement ele, Manifest3 manifest) throws PresentationException, IndexUnreachableException,
            ContentLibException, URISyntaxException, DAOException {

        IPageLoader pageLoader = AbstractPageLoader.create(ele);
        // Pre-fetch all page permissions and dimensions in one batch each before the loop,
        // avoiding O(n) Solr queries and O(n) disk reads during canvas construction.
        canvasBuilder.preparePagePermissions(ele.getPi());
        canvasBuilder.preparePageDimensions(ele.getPi());
        for (int order = pageLoader.getFirstPageOrder(); order <= pageLoader.getLastPageOrder(); order++) {
            PhysicalElement page = pageLoader.getPage(order);
            addPage(manifest, page);
        }
    }

    public void addPage(Manifest3 manifest, StructElement ele, int pageNo)
            throws IndexUnreachableException, ContentLibException, URISyntaxException, PresentationException, DAOException {
        IPageLoader pageLoader = AbstractPageLoader.create(ele, List.of(pageNo));
        PhysicalElement page = pageLoader.getPage(pageNo);
        if (page != null) {
            Canvas3 canvas = canvasBuilder.build(page);
            manifest.addItem(canvas);
        }
    }

    public void addPage(Manifest3 manifest, PhysicalElement page)
            throws IndexUnreachableException, ContentLibException, URISyntaxException, PresentationException, DAOException {
        if (page != null) {
            Canvas3 canvas = canvasBuilder.build(page);
            manifest.addItem(canvas);
        }
    }

    /**
     * populate.
     *
     * @param ele a {@link io.goobi.viewer.model.viewer.StructElement} object.
     * @param manifest a {@link de.intranda.api.iiif.presentation.AbstractPresentationModelElement} object.
     * @param pageNo optional 1-based page number to pre-select in the manifest viewer
     * @return {@link AbstractPresentationModelElement3}
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private AbstractPresentationModelElement3 populateData(StructElement ele, final AbstractPresentationModelElement3 manifest,
            Optional<Integer> pageNo) throws PresentationException {

        VariableReplacer variableReplacer = new VariableReplacer(ele);

        IMetadataValue label = getLabel(ele).orElse(ele.getMultiLanguageDisplayLabel());
        manifest.setLabel(label);
        getDescription(ele).ifPresent(manifest::setDescription);

        manifest.addThumbnail(pageNo.map(p -> getThumbnail(ele, p)).orElse(getThumbnail(ele)));

        de.intranda.metadata.multilanguage.Metadata requiredStatement = variableReplacer.replace(getRequiredStatement());
        if (!requiredStatement.getValue().isEmpty()) {
            manifest.setRequiredStatement(requiredStatement);
        }
        manifest.setRights(getRightsStatement(ele).orElse(null));
        manifest.setNavDate(getNavDate(ele));
        manifest.addBehavior(getViewingBehavior(ele));
        //TODO: add provider from config
        DataManager.getInstance()
                .getConfiguration()
                .getIIIFProvider(variableReplacer)
                .forEach(providerConfig -> manifest.addProvider(getProvider(providerConfig)));

        if (isAccessGranted(ele, IPrivilegeHolder.PRIV_VIEW_METADATA)) {
            addMetadata(manifest, ele);
        }

        pageNo
                .map(no -> {
                    try {
                        return IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getPage(ele.getPi(), no);
                    } catch (IndexUnreachableException | PresentationException | DAOException e) {
                        logger.error("Error retrieving page from solr: {}", e.toString());
                        return null;
                    }
                })
                .ifPresentOrElse(
                        page -> {
                            try {
                                addRelatedResources(manifest, ele, page);
                            } catch (IndexUnreachableException | DAOException e) {
                                logger.error(e.toString());
                            }
                        },
                        () -> addRelatedResources(manifest, ele));

        return manifest;
    }

    /**
     * @param manifest IIIF manifest to attach linking properties to
     * @param ele struct element providing record-level metadata
     */
    private void addRelatedResources(AbstractPresentationModelElement3 manifest, StructElement ele) {
        logger.trace("addRelatedResources (record)");
        // metadata document
        if (ele.isLidoRecord() && DataManager.getInstance().getConfiguration().isVisibleIIIFSeeAlsoLido()) {
            IMetadataValue label = getLabel(DataManager.getInstance().getConfiguration().getLabelIIIFSeeAlsoLido());
            LabeledResource resolver =
                    new LabeledResource(getLidoResolverUrl(ele), "Dataset", Format.TEXT_XML.getLabel(), "http://www.lido-schema.org", label);
            manifest.addSeeAlso(resolver);
        } else if (DataManager.getInstance().getConfiguration().isVisibleIIIFSeeAlsoMets()) {
            IMetadataValue label = getLabel(DataManager.getInstance().getConfiguration().getLabelIIIFSeeAlsoMets());
            LabeledResource resolver =
                    new LabeledResource(getMetsResolverUrl(ele), "Dataset", Format.TEXT_XML.getLabel(), "http://www.loc.gov/METS/", label);
            manifest.addSeeAlso(resolver);
        }

        if (DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingViewer()) {
            PageType pageType = PageType.viewMetadata;
            if (ele.isHasImages()) {
                pageType = PageType.viewImage;
            } else if (ele.isAnchor()) {
                pageType = PageType.viewToc;
            }
            URI recordURI = UriBuilder.fromPath(urls.getApplicationUrl()).path("{pageType}").path("{pi}").build(pageType.getName(), ele.getPi());
            LinkingProperty homepage = new LinkingProperty(LinkingTarget.VIEWER,
                    createLabel(DataManager.getInstance().getConfiguration().getLabelIIIFRenderingViewer()));
            manifest.addHomepage(homepage.getResource(recordURI));

            getCmsPageLinks(ele.getPi()).forEach(manifest::addHomepage);
        }

        if (DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingPDF() && ele.isHasImages()) {
            URI uri = urls.path(RECORDS_RECORD, RECORDS_PDF).params(ele.getPi()).buildURI();
            LinkingProperty pdf =
                    new LinkingProperty(LinkingTarget.PDF, createLabel(DataManager.getInstance().getConfiguration().getLabelIIIFRenderingPDF()));
            manifest.addRendering(pdf.getResource(uri));
        }

        try {
            if (DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingAlto() && ele.isAltoAvailable()) {
                URI uri = urls.path(RECORDS_RECORD, RECORDS_ALTO).params(ele.getPi()).buildURI();
                LinkingProperty alto =
                        new LinkingProperty(LinkingTarget.ALTO,
                                createLabel(DataManager.getInstance().getConfiguration().getLabelIIIFRenderingAlto()));
                manifest.addSeeAlso(alto.getResource(uri));
            }
        } catch (IndexUnreachableException | PresentationException e) {
            logger.error("Unable to check existence of ALTO for {}. Reason: {}", ele.getPi(), e.toString());
        }

        if (DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingPlaintext() && ele.isFulltextAvailable()) {
            URI uri = urls.path(RECORDS_RECORD, RECORDS_PLAINTEXT).params(ele.getPi()).buildURI();
            LinkingProperty text = new LinkingProperty(LinkingTarget.PLAINTEXT,
                    createLabel(DataManager.getInstance().getConfiguration().getLabelIIIFRenderingPlaintext()));
            manifest.addRendering(text.getResource(uri));
        }

        List<ManifestLinkConfiguration> linkConfigurations = DataManager.getInstance().getConfiguration().getIIIFSeeAlsoMetadataConfigurations();
        for (ManifestLinkConfiguration config : linkConfigurations) {
            try {
                Metadata md = config.getMetadata();
                md.populate(ele, "", null, null);
                String label = config.getLabel();
                String format = config.getFormat();
                String value = md.getCombinedValue(", ");
                if (StringUtils.isNotBlank(value)) {
                    IMetadataValue translations = ViewerResourceBundle.getTranslations(label, false);
                    LabeledResource seeAlso = new LabeledResource(new URI(value), getType(format), format, translations);
                    manifest.addSeeAlso(seeAlso);
                }
            } catch (IndexUnreachableException | PresentationException | URISyntaxException e) {
                logger.error("Unable to create seeAlso link for {}", config.getLabel(), e);
            }
        }

    }

    /**
     * Page manifest resources.
     *
     * @param manifest IIIF manifest to attach page-level linking properties to
     * @param ele struct element providing record-level metadata
     * @param page physical page element for page-specific resources
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    private void addRelatedResources(AbstractPresentationModelElement3 manifest, StructElement ele, PhysicalElement page)
            throws IndexUnreachableException, DAOException {
        logger.trace("addRelatedResources (page)");

        // metadata document
        if (ele.isLidoRecord() && DataManager.getInstance().getConfiguration().isVisibleIIIFSeeAlsoLido()) {
            IMetadataValue label = getLabel(DataManager.getInstance().getConfiguration().getLabelIIIFSeeAlsoLido());
            LabeledResource resolver =
                    new LabeledResource(getLidoResolverUrl(ele), "Dataset", Format.TEXT_XML.getLabel(), "http://www.lido-schema.org", label);
            if (!ele.isAccessPermissionDownloadMetadata(this.request)) {
                // Add auth services
                for (Service service : AuthorizationFlowTools.getAuthServices(page.getPi(), page.getAltoFileName())) {
                    resolver.addService(service);
                }
            }
            manifest.addSeeAlso(resolver);
        } else if (DataManager.getInstance().getConfiguration().isVisibleIIIFSeeAlsoMets()) {
            IMetadataValue label = getLabel(DataManager.getInstance().getConfiguration().getLabelIIIFSeeAlsoMets());
            LabeledResource resolver =
                    new LabeledResource(getMetsResolverUrl(ele), "Dataset", Format.TEXT_XML.getLabel(), "http://www.loc.gov/METS/", label);
            if (!ele.isAccessPermissionDownloadMetadata(this.request)) {
                // Add auth services
                for (Service service : AuthorizationFlowTools.getAuthServices(page.getPi(), page.getAltoFileName())) {
                    resolver.addService(service);
                }
            }
            manifest.addSeeAlso(resolver);
        }

        if (DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingViewer()) {
            PageType pageType = PageType.viewMetadata;
            if (ele.isHasImages()) {
                pageType = PageType.viewImage;
            } else if (ele.isAnchor()) {
                pageType = PageType.viewToc;
            }
            URI pageURI = UriBuilder.fromPath(urls.getApplicationUrl())
                    .path("{pageType}")
                    .path("{pi}")
                    .path("{pageNo}")
                    .build(pageType.getName(), ele.getPi(), page.getOrder());
            LinkingProperty homepage = new LinkingProperty(LinkingTarget.VIEWER,
                    createLabel(DataManager.getInstance().getConfiguration().getLabelIIIFRenderingViewer()));
            manifest.addHomepage(homepage.getResource(pageURI));

            getCmsPageLinks(ele.getPi()).forEach(manifest::addHomepage);
        }

        if (DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingPDF()) {
            URI uri = urls.path(RECORDS_FILES_IMAGE, RECORDS_FILES_IMAGE_PDF).paramsEncoded(ele.getPi(), escapeURI(page.getFileName())).buildURI();
            LinkingProperty pdf =
                    new LinkingProperty(LinkingTarget.PDF, createLabel(DataManager.getInstance().getConfiguration().getLabelIIIFRenderingPDF()));
            LabeledResource resource = pdf.getResource(uri);
            if (!page.isAccessPermissionPdf()) {
                resource.addService(AuthorizationFlowTools.getAuthServices("/pdf/" + ele.getPi() + "/" + page.getImageToPdfUrl() + "/").get(0));
                logger.trace("Added auth services for PDF.");
            }
            manifest.addRendering(resource);
        }

        if (DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingAlto() && page.isAltoAvailable()) {
            URI uri = urls.path(RECORDS_FILES, RECORDS_FILES_ALTO)
                    .paramsEncoded(ele.getPi(), getFilename(page.getAltoFileName()))
                    .buildURI();
            LinkingProperty alto =
                    new LinkingProperty(LinkingTarget.ALTO, createLabel(DataManager.getInstance().getConfiguration().getLabelIIIFRenderingAlto()));
            LabeledResource resource = alto.getResource(uri);
            if (!page.isAccessPermissionFulltext()) {
                // Add auth services
                for (Service service : AuthorizationFlowTools.getAuthServices(page.getPi(), page.getAltoFileName())) {
                    resource.addService(service);
                }
            }
            manifest.addSeeAlso(resource);
        }

        if (DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingPlaintext() && page.isFulltextAvailable()) {
            // The full-text file name is a raw value and is encoded by params(); the ALTO fallback is already encoded by getFilename()
            URI uri = page.getFulltextFileName() != null
                    ? urls.path(RECORDS_FILES, RECORDS_FILES_PLAINTEXT)
                            .params(ele.getPi(), Path.of(page.getFulltextFileName()).getFileName())
                            .buildURI()
                    : urls.path(RECORDS_FILES, RECORDS_FILES_PLAINTEXT)
                            .paramsEncoded(ele.getPi(), getFilename(page.getAltoFileName()))
                            .buildURI();
            LinkingProperty text = new LinkingProperty(LinkingTarget.PLAINTEXT,
                    createLabel(DataManager.getInstance().getConfiguration().getLabelIIIFRenderingPlaintext()));
            LabeledResource resource = text.getResource(uri);
            if (!page.isAccessPermissionFulltext()) {
                // Add auth services
                for (Service service : AuthorizationFlowTools.getAuthServices(page.getPi(), page.getAltoFileName())) {
                    resource.addService(service);
                }
            }
            manifest.addRendering(resource);
        }

        List<ManifestLinkConfiguration> linkConfigurations = DataManager.getInstance().getConfiguration().getIIIFSeeAlsoMetadataConfigurations();
        for (ManifestLinkConfiguration config : linkConfigurations) {
            try {
                Metadata md = config.getMetadata();
                md.populate(ele, "", null, null);
                String label = config.getLabel();
                String format = config.getFormat();
                String value = md.getCombinedValue(", ");
                if (StringUtils.isNotBlank(value)) {
                    IMetadataValue translations = ViewerResourceBundle.getTranslations(label, false);
                    LabeledResource seeAlso = new LabeledResource(new URI(value), getType(format), format, translations);
                    manifest.addSeeAlso(seeAlso);
                }
            } catch (IndexUnreachableException | PresentationException | URISyntaxException e) {
                logger.error("Unable to create seeAlso link for {}", config.getLabel(), e);
            }
        }

    }

    /**
     *
     * @param format MIME type string to map to an IIIF type label
     * @return {@link String}
     */
    private static String getType(String format) {
        if (StringUtils.isBlank(format)) {
            return "";
        }
        String typeString = format.replaceAll("\\/.*", "").toLowerCase();
        switch (typeString) {
            case "image":
                return "Image";
            case "object":
                return "Model";
            case "video":
                return "Video";
            case "audio":
                return "Sound";
            case "text":
                return "Text";
            default:
                return "Dataset";
        }
    }

    /**
     * TODO: config for docStruct types that should be presented as "paged".
     *
     * @param ele struct element whose doc-struct type determines the viewing hint
     * @return {@link ViewingHint}
     */
    private static ViewingHint getViewingBehavior(StructElement ele) {
        String docStructType = ele.getDocStructType().toLowerCase();
        switch (docStructType) {
            case "monograph":
            case "volume":
            case "newspaper_volume":
            case "periodical_volume":
                return ViewingHint.paged;
            default:
                return ViewingHint.individuals;
        }
    }

    /**
     *
     * @param ele struct element containing the navigation date metadata field
     * @return {@link LocalDateTime}
     */
    private static LocalDateTime getNavDate(StructElement ele) {
        String navDateField = DataManager.getInstance().getConfiguration().getIIIFNavDateField();
        String eleValue = ele.getMetadataValue(navDateField);
        if (StringUtils.isNotBlank(navDateField) && StringUtils.isNotBlank(eleValue)) {
            try {
                LocalDate date = LocalDate.parse(eleValue);
                return date.atStartOfDay();
            } catch (NullPointerException | DateTimeParseException e) {
                // TODO accept year-only values (e.g. "1849") and parse them as January 1st of that year
                //      so IIIF navDate can still be populated for records with partial date metadata
                // Log format adjusted to include PI and source field for easier debugging of manifest
                // generation warnings across many records
                logger.warn("PI: '{}', unable to parse '{}' from field '{}' as date", ele.getPi(), eleValue, navDateField);
            }
        }
        return null;
    }

    /**
     *
     * @param pi persistent identifier used to look up associated CMS pages
     * @return List<LabeledResource>
     */
    private static List<LabeledResource> getCmsPageLinks(String pi) {
        try {
            return DataManager.getInstance()
                    .getDao()
                    .getCMSPagesForRecord(pi, null)
                    .stream()
                    .filter(CMSPage::isPublished)
                    .map(page -> {
                        LinkingProperty cmsPageLink = new LinkingProperty(LinkingTarget.VIEWER, page.getTitleTranslations());
                        URI uri = URI.create(page.getUrl());
                        if (!uri.isAbsolute()) {
                            uri = UriBuilder.fromUri(uri).path(page.getUrl()).build();
                        }
                        return cmsPageLink.getResource(uri);
                    })
                    .toList();
        } catch (DAOException e) {
            logger.warn(e.toString());
            return Collections.emptyList();
        }
    }

}
