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
package io.goobi.viewer.model.iiif.presentation.v2.builder;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_ALTO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_PLAINTEXT;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.math3.exception.DimensionMismatchException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.JDOMException;

import de.intranda.api.annotation.AbstractAnnotation;
import de.intranda.api.annotation.SimpleResource;
import de.intranda.api.annotation.oa.FragmentSelector;
import de.intranda.api.annotation.oa.Motivation;
import de.intranda.api.annotation.oa.OpenAnnotation;
import de.intranda.api.annotation.oa.SpecificResource;
import de.intranda.api.annotation.oa.TextualResource;
import de.intranda.api.iiif.IIIFUrlResolver;
import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.presentation.content.ImageContent;
import de.intranda.api.iiif.presentation.content.LinkingContent;
import de.intranda.api.iiif.presentation.enums.AnnotationType;
import de.intranda.api.iiif.presentation.enums.DcType;
import de.intranda.api.iiif.presentation.enums.Format;
import de.intranda.api.iiif.presentation.v2.AnnotationList;
import de.intranda.api.iiif.presentation.v2.Canvas2;
import de.intranda.api.iiif.presentation.v2.Manifest2;
import de.intranda.api.iiif.presentation.v2.Sequence;
import de.intranda.api.services.Service;
import de.intranda.digiverso.ocr.alto.model.structureclasses.logical.AltoDocument;
import de.intranda.metadata.multilanguage.SimpleMetadataValue;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.resourcebuilders.TextResourceBuilder;
import io.goobi.viewer.api.rest.v2.auth.AuthorizationFlowTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.ImageDeliveryBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.annotation.AltoAnnotationBuilder;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.iiif.presentation.v2.builder.LinkingProperty.LinkingTarget;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.PagePermissions;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.pageloader.AbstractPageLoader;
import io.goobi.viewer.model.viewer.pageloader.IPageLoader;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Builds the Sequence and Canvas resources within a IIIF Presentation API v2 Manifest.
 *
 * @author Florian Alpers
 */
public class SequenceBuilder extends AbstractBuilder {

    private static final Logger logger = LogManager.getLogger(SequenceBuilder.class);

    protected ImageDeliveryBean imageDelivery = BeanUtils.getImageDeliveryBean();
    private BuildMode buildMode = BuildMode.IIIF;
    private PageType preferedView = PageType.viewObject;
    private PagePermissions pagePermissions = PagePermissions.EMPTY;
    // Cached page dimensions keyed by ORDER; populated in addBaseSequence() before the page loop.
    // Empty map means no batch data available — falls back to per-page disk I/O in getSize().
    private Map<Integer, Dimension> pageDimensions = Map.of();
    /** Lister for comments; {@link SolrAnnotationLister#publishedOnly()} is applied on every access. */
    private SolrAnnotationLister<Comment> commentLister = SolrAnnotationLister.comments().publishedOnly();

    /**
     * Injects pre-fetched page permissions; package-private to allow test injection without reflection.
     *
     * @param pagePermissions pre-fetched permissions to use instead of per-page Solr queries
     */
    void setPagePermissions(PagePermissions pagePermissions) {
        this.pagePermissions = pagePermissions;
    }

    /**
     * Injects pre-fetched page dimensions; package-private to allow test injection without reflection.
     *
     * @param pageDimensions map of page ORDER to Dimension, replacing the per-page disk I/O fallback
     */
    void setPageDimensions(Map<Integer, Dimension> pageDimensions) {
        this.pageDimensions = pageDimensions;
    }

    /**
     * Use the given lister for comments (for tests). Only published comments are read from it.
     *
     * @param commentLister the lister to use
     */
    void setCommentLister(SolrAnnotationLister<Comment> commentLister) {
        this.commentLister = commentLister;
    }

    /**
     * Creates a new SequenceBuilder instance.
     *
     * @param apiUrlManager API URL manager for building IIIF resource URIs
     */
    public SequenceBuilder(AbstractApiUrlManager apiUrlManager) {
        super(apiUrlManager);
    }

    /**
     * Creates a sequence from all pages within the given doc and appends it to manifest.
     *
     * @param manifest The manifest to include the sequence. May be null
     * @param doc structure element of the record whose pages are sequenced
     * @param manifestId URI string identifying the manifest this sequence belongs to
     * @param pagesToInclude list of physical page orders to include; empty means all pages
     * @param request the current HTTP servlet request, used for crowdsourcing annotation lookup
     * @return a map of annotation type to lists of annotation lists collected while building the sequence
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public Map<AnnotationType, List<AnnotationList>> addBaseSequence(Manifest2 manifest, StructElement doc, String manifestId,
            List<Integer> pagesToInclude, HttpServletRequest request)
            throws URISyntaxException, PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {

        Map<AnnotationType, List<AnnotationList>> annotationMap = new EnumMap<>(AnnotationType.class);

        Sequence sequence = new Sequence(getSequenceURI(doc.getPi(), null));

        sequence.addWithin(manifest);

        if (manifest != null) {
            manifest.setSequence(sequence);
        }

        if (BuildMode.IIIF.equals(buildMode) || BuildMode.THUMBS.equals(buildMode)) {
            IPageLoader pageLoader = AbstractPageLoader.create(doc, pagesToInclude);
            // Pre-fetch all page permissions and dimensions in one batch each before the loop,
            // avoiding O(n) Solr queries and O(n) disk reads during canvas construction.
            this.pagePermissions = AccessConditionUtils.fetchPagePermissions(doc.getPi(), request);
            this.pageDimensions = fetchPageDimensions(doc.getPi());

            Map<Integer, Canvas2> canvasMap = new HashMap<>();
            for (int i = pageLoader.getFirstPageOrder(); i <= pageLoader.getLastPageOrder(); ++i) {
                if (pagesToInclude.isEmpty() || pagesToInclude.contains(i)) {
                    PhysicalElement page = pageLoader.getPage(i);

                    Canvas2 canvas = generateCanvas(doc.getPi(), page);
                    if (canvas != null && getBuildMode().equals(BuildMode.IIIF)) {
                        addSeeAlsos(canvas, page);
                        Map<AnnotationType, AnnotationList> content = addOtherContent(doc, page, canvas, false);

                        merge(annotationMap, content);
                        canvasMap.put(i, canvas);
                    }
                    if (canvas != null) {
                        sequence.addCanvas(canvas);
                    }
                }
            }

            if (getBuildMode().equals(BuildMode.IIIF)) {
                try {
                    annotationMap.put(AnnotationType.COMMENT, addComments(canvasMap, doc.getPi(), false));
                } catch (DAOException e) {
                    logger.error(e.toString());
                }
                if (sequence.getCanvases() != null) {
                    OpenAnnotationBuilder annoBuilder = new OpenAnnotationBuilder(urls);
                    addCrowdourcingAnnotations(sequence.getCanvases(), annoBuilder.getCrowdsourcingAnnotations(doc.getPi(), false, request),
                            annotationMap);
                }
            }
        }

        return annotationMap;
    }

    /**
     * addSeeAlsos.
     *
     * @param canvas IIIF canvas to attach seeAlso links to
     * @param page physical page whose file names are used to resolve seeAlso URIs
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public void addSeeAlsos(Canvas2 canvas, PhysicalElement page) throws URISyntaxException, ViewerConfigurationException {

        this.getSeeAlsos().forEach(link -> {
            URI id = getCanvasLinkingPropertyUri(page, link.getTarget());
            if (id != null) {
                canvas.addSeeAlso(link.getLinkingContent(id));
            }
        });
    }

    /**
     * @param page the physical page whose file info is used to resolve rendering URIs
     * @param canvas the canvas to add rendering links to
     */
    public void addRenderings(PhysicalElement page, Canvas2 canvas) {

        this.getRenderings().forEach(link -> {
            URI id = getCanvasLinkingPropertyUri(page, link.getTarget());
            if (id != null) {
                canvas.addRendering(link.getLinkingContent(id));
            }
        });
    }

    /**
     * Adds a comment annotation to all cavases which contain comments.
     *
     * @param canvases All canvases which may get comments, mapped by their page order
     * @param pi The pi of the work containing the pages
     * @param populate if true, the actual annotations will be included in the resources property
     * @return a map with the list of all annotationlists (one list per page)
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public List<AnnotationList> addComments(Map<Integer, Canvas2> canvases, String pi, boolean populate)
            throws DAOException, URISyntaxException, ViewerConfigurationException {
        List<AnnotationList> list = new ArrayList<>();
        List<Integer> pages = commentLister.publishedOnly().getPagesWithAnnotations(pi);
        for (Integer order : pages) {
            Canvas2 canvas = canvases.get(order);
            if (canvas != null) {
                AnnotationList annoList = new AnnotationList(getAnnotationListURI(pi, order, AnnotationType.COMMENT, true));
                annoList.setLabel(ViewerResourceBundle.getTranslations(AnnotationType.COMMENT.name()));
                if (populate) {
                    List<Comment> comments = commentLister.publishedOnly().getAnnotationsForTarget(pi, order);
                    for (Comment comment : comments) {
                        OpenAnnotation anno = new OpenAnnotation(getCommentAnnotationURI(comment.getAnnotationId()));
                        anno.setMotivation(Motivation.COMMENTING);
                        anno.setTarget(createSpecificResource(canvas, 0, 0, canvas.getWidth(), canvas.getHeight()));
                        TextualResource body = new TextualResource(comment.getContentString());
                        anno.setBody(body);
                        annoList.addResource(anno);
                    }
                }
                canvas.addOtherContent(annoList);
                list.add(annoList);
            }
        }
        return list;
    }

    /**
     * @param canvas the canvas that is the source of the specific resource
     * @param x left edge of the region in canvas coordinates
     * @param y top edge of the region in canvas coordinates
     * @param width width of the region in canvas coordinates
     * @param height height of the region in canvas coordinates
     * @return {@link SpecificResource}
     */
    private static SpecificResource createSpecificResource(Canvas2 canvas, int x, int y, int width, int height) {
        return new SpecificResource(canvas.getId(), new FragmentSelector(new Rectangle(x, y, width, height)));
    }

    /**
     * merge.
     *
     * @param annotationMap accumulator map to merge content into
     * @param content single-canvas annotation map to merge into annotationMap
     */
    public void merge(Map<AnnotationType, List<AnnotationList>> annotationMap, Map<AnnotationType, AnnotationList> content) {
        for (Entry<AnnotationType, AnnotationList> entry : content.entrySet()) {
            List<AnnotationList> list = annotationMap.computeIfAbsent(entry.getKey(), k -> new ArrayList<>());
            list.add(entry.getValue());
        }
    }

    /**
     * getPage.
     *
     * @param doc structure element that provides the record context for the loader
     * @param order physical page order number to retrieve
     * @return the PhysicalElement at the given page order, or null if not found
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public PhysicalElement getPage(StructElement doc, int order) throws IndexUnreachableException, DAOException, PresentationException {
        IPageLoader loader = AbstractPageLoader.create(doc, List.of(order));
        return loader.getPage(order);
    }

    /**
     * generateCanvas.
     *
     * @param pi Record identifier
     * @param page physical page to generate the canvas from
     * @return the IIIF Canvas for the given page, or null if pi or page is null
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws DAOException if a database error occurs
     * @should return 1200 for given input
     * @should generate canvas for given input
     */
    public Canvas2 generateCanvas(String pi, PhysicalElement page)
            throws URISyntaxException, ViewerConfigurationException, IndexUnreachableException, PresentationException, DAOException {
        if (pi == null || page == null) {
            return null;
        }
        URI canvasId = getCanvasURI(pi, page.getOrder());
        Canvas2 canvas = new Canvas2(canvasId);
        canvas.setLabel(new SimpleMetadataValue(page.getOrderLabel()));
        canvas.addThumbnail(new ImageContent(new URI(imageDelivery.getThumbs().getThumbnailUrl(page))));

        Sequence parent = new Sequence(getSequenceURI(pi, null));
        canvas.addWithin(parent);

        addRenderings(page, canvas);

        if (!getBuildMode().equals(BuildMode.THUMBS)) {
            Dimension size = getSize(page);
            if (size.getWidth() * size.getHeight() > 0) {
                canvas.setWidth(size.width);
                canvas.setHeight(size.height);
            }

            if (page.getMediaType().isAllowsImageView() && StringUtils.isNotBlank(page.getFileName())) {
                String thumbnailUrl = page.getThumbnailUrl();
                ImageContent resource = new ImageContent(new URI(thumbnailUrl));
                if (size.getWidth() * size.getHeight() > 0) {
                    resource.setWidth(size.width);
                    resource.setHeight(size.height);
                    if (IIIFUrlResolver.isIIIFImageUrl(thumbnailUrl)) {
                        URI imageInfoURI = new URI(IIIFUrlResolver.getIIIFImageBaseUrl(thumbnailUrl));
                        ImageInformation imageInfo = new ImageInformation(imageInfoURI.toString());
                        // Use pre-fetched permissions if available; fall back to per-page Solr query otherwise.
                        if (!(pagePermissions.isEmpty() ? page.isAccessPermissionImage()
                                : pagePermissions.isImageGranted(page.getOrder()))) {
                            for (Service service : AuthorizationFlowTools.getAuthServices(page.getPi(), page.getFileName())) {
                                imageInfo.addService(service);
                            }
                        }
                        resource.setService(imageInfo);
                    }
                } else {
                    try {
                        ImageInformation imageInfo = imageDelivery.getImages().getImageInformation(page);
                        resource.setService(imageInfo);
                    } catch (NoClassDefFoundError | ContentLibException e) {
                        logger.error("Error reading image information from {}: {}", thumbnailUrl, e.toString());
                        resource.setWidth(size.width);
                        resource.setHeight(size.height);
                        if (IIIFUrlResolver.isIIIFImageUrl(thumbnailUrl)) {
                            URI imageInfoURI = new URI(IIIFUrlResolver.getIIIFImageBaseUrl(thumbnailUrl));
                            resource.setService(new ImageInformation(imageInfoURI.toString()));
                        }
                    }
                }
                resource.setFormat(Format.fromMimeType(page.getDisplayMimeType()));

                OpenAnnotation imageAnnotation = new OpenAnnotation(getImageAnnotationURI(page.getPi(), page.getOrder()));
                imageAnnotation.setMotivation(Motivation.PAINTING);
                imageAnnotation.setTarget(new SimpleResource(canvas.getId()));
                imageAnnotation.setBody(resource);
                canvas.addImage(imageAnnotation);
            }

        }
        return canvas;
    }

    /**
     * @param page physical page whose linked resource URI is built
     * @param target linking target type (PLAINTEXT, ALTO, PDF, etc.)
     * @return {@link URI}
     */
    private URI getCanvasLinkingPropertyUri(PhysicalElement page, LinkingProperty.LinkingTarget target) {
        if (target.equals(LinkingTarget.PLAINTEXT) && StringUtils.isAllBlank(page.getFulltextFileName(), page.getAltoFileName())) {
            return null;
        }
        if (target.equals(LinkingTarget.ALTO) && StringUtils.isBlank(page.getAltoFileName())) {
            return null;
        }
        if (target.equals(LinkingTarget.PDF) && !(page.getMediaType().isImage())) {
            return null;
        }

        URI uri = null;
        switch (target) {
            case VIEWER:
                uri = URI.create(getViewUrl(page, getPreferedView()));
                break;
            case ALTO:
                uri = this.urls.path(RECORDS_FILES, RECORDS_FILES_ALTO)
                        .paramsEncoded(page.getPi(), URLEncoder.encode(page.getFileName("xml"), StandardCharsets.UTF_8))
                        .buildURI();
                break;
            case PLAINTEXT:
                if (StringUtils.isBlank(page.getFulltextFileName())) {
                    //create for alto file
                    uri = this.urls.path(RECORDS_FILES, RECORDS_FILES_PLAINTEXT)
                            .paramsEncoded(page.getPi(),
                                    URLEncoder.encode(Path.of(page.getAltoFileName()).getFileName().toString(), StandardCharsets.UTF_8))
                            .buildURI();
                } else {
                    //create for txt file
                    uri = this.urls.path(RECORDS_FILES, RECORDS_FILES_PLAINTEXT)
                            .paramsEncoded(page.getPi(),
                                    URLEncoder.encode(Path.of(page.getFulltextFileName()).getFileName().toString(), StandardCharsets.UTF_8))
                            .buildURI();
                }
                break;
            case PDF:
                uri = URI.create(imageDelivery.getPdf().getPdfUrl(null, page));
                break;
            default:
                break;
        }
        return uri;
    }

    /**
     * addOtherContent.
     *
     * @param doc structure element providing the record PI for text lookups
     * @param page physical page whose full-text, audio, and video resources are added
     * @param canvas IIIF canvas to attach annotation lists to
     * @param populate if true, annotation bodies are fully resolved; otherwise only list stubs are created
     * @return a map of annotation type to annotation list for all content types found on the given page
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should return true for given input
     */
    public Map<AnnotationType, AnnotationList> addOtherContent(StructElement doc, PhysicalElement page, Canvas2 canvas, boolean populate)
            throws URISyntaxException, IndexUnreachableException, ViewerConfigurationException {
        return addOtherContent(doc, page, canvas, populate, AltoAnnotationBuilder.Granularity.LINE);
    }

    /**
     * Same as {@link #addOtherContent(StructElement, PhysicalElement, Canvas2, boolean)}, but ALTO-based text annotations are created at the
     * given granularity.
     *
     * @param doc structure element providing the record PI for text lookups
     * @param page physical page whose full-text, audio, and video resources are added
     * @param canvas IIIF canvas to attach annotation lists to
     * @param populate if true, annotation bodies are fully resolved; otherwise only list stubs are created
     * @param altoGranularity granularity of the annotations created from an ALTO document
     * @return a map of annotation type to annotation list for all content types found on the given page
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public Map<AnnotationType, AnnotationList> addOtherContent(StructElement doc, PhysicalElement page, Canvas2 canvas, boolean populate,
            AltoAnnotationBuilder.Granularity altoGranularity) throws URISyntaxException, IndexUnreachableException, ViewerConfigurationException {

        Map<AnnotationType, AnnotationList> annotationMap = new EnumMap<>(AnnotationType.class);
        TextResourceBuilder builder = new TextResourceBuilder();

        if (StringUtils.isNotBlank(page.getFulltextFileName()) || StringUtils.isNotBlank(page.getAltoFileName())) {
            AnnotationList annoList = new AnnotationList(getAnnotationListURI(page.getPi(), page.getOrder(), AnnotationType.FULLTEXT, true));
            annoList.setLabel(ViewerResourceBundle.getTranslations(AnnotationType.FULLTEXT.name()));
            annotationMap.put(AnnotationType.FULLTEXT, annoList);
            if (populate) {
                if (StringUtils.isNotBlank(page.getAltoFileName())) {
                    try {
                        String altoFilename = Paths.get(page.getAltoFileName()).getFileName().toString();
                        StringPair altoPair = builder.getAltoDocument(doc.getPi(), altoFilename);
                        AltoDocument alto = AltoDocument.getDocumentFromString(altoPair.getOne(), altoPair.getTwo());
                        if (alto.getFirstPage() != null && StringUtils.isNotBlank(alto.getFirstPage().getContent())) {
                            List<AbstractAnnotation> annos =
                                    new AltoAnnotationBuilder(urls, "oa").createAnnotations(alto.getFirstPage(), doc.getPi(), page.getOrder(), canvas,
                                            altoGranularity, false);
                            for (AbstractAnnotation annotation : annos) {
                                annoList.addResource(annotation);
                            }
                        }
                    } catch (ContentNotFoundException e) {
                        logger.trace("No alto file found: {}", page.getAltoFileName());
                    } catch (PresentationException | IOException | JDOMException e) {
                        logger.error("Error loading alto text from {}", page.getAltoFileName(), e);
                    }

                } else if (StringUtils.isNotBlank(page.getFulltextFileName())) {
                    try {
                        OpenAnnotation anno = new OpenAnnotation(URI.create(annoList.getId().toString() + "/text"));
                        anno.setMotivation(Motivation.PAINTING);
                        anno.setTarget(createSpecificResource(canvas, 0, 0, canvas.getWidth(), canvas.getHeight()));
                        String fulltextFilename = Paths.get(page.getFulltextFileName()).getFileName().toString();
                        String fulltext = builder.getFulltext(doc.getPi(), fulltextFilename);
                        TextualResource body = new TextualResource(fulltext);
                        anno.setBody(body);
                        annoList.addResource(anno);
                    } catch (ContentNotFoundException e) {
                        logger.error("Fulltext resource not found: {}", page.getFulltextFileName());
                    } catch (PresentationException e) {
                        logger.error("Error loading fulltext from {}", page.getFulltextFileName(), e);

                    }
                }
            }
        }

        if (page.getMediaType().isAudio()) {
            AnnotationList annoList = new AnnotationList(getAnnotationListURI(page.getPi(), page.getOrder(), AnnotationType.AUDIO, true));
            annoList.setLabel(ViewerResourceBundle.getTranslations(AnnotationType.AUDIO.name()));
            OpenAnnotation annotation = new OpenAnnotation(getAnnotationURI(page.getPi(), page.getOrder(), AnnotationType.AUDIO, 1));
            annotation.setMotivation(Motivation.PAINTING);
            annotation.setTarget(canvas);
            annoList.addResource(annotation);
            annotationMap.put(AnnotationType.AUDIO, annoList);
            if (populate) {
                String url = page.getMediaUrl(page.getFileNames().keySet().stream().findFirst().orElse(""));
                Format format = Format.fromFilename(url);
                LinkingContent audioLink = new LinkingContent(new URI(url));
                audioLink.setFormat(format);
                audioLink.setType(DcType.SOUND.getLabel());
                audioLink.setLabel(ViewerResourceBundle.getTranslations("AUDIO"));
                annotation.setBody(audioLink);
            }

        }

        AnnotationList videoList = new AnnotationList(getAnnotationListURI(page.getPi(), page.getOrder(), AnnotationType.VIDEO, true));
        videoList.setLabel(ViewerResourceBundle.getTranslations(AnnotationType.VIDEO.name()));
        if (page.getMediaType().isVideo()) {
            OpenAnnotation annotation = new OpenAnnotation(getAnnotationURI(page.getPi(), page.getOrder(), AnnotationType.VIDEO, 1));
            annotation.setMotivation(Motivation.PAINTING);
            annotation.setTarget(canvas);
            videoList.addResource(annotation);
            if (populate) {
                String url = page.getMediaUrl(page.getFileNames().keySet().stream().findFirst().orElse(""));
                Format format = Format.fromFilename(url);
                LinkingContent link = new LinkingContent(new URI(url));
                link.setFormat(format);
                link.setType(DcType.MOVING_IMAGE.getLabel());
                link.setLabel(ViewerResourceBundle.getTranslations("VIDEO"));
                annotation.setBody(link);
            }

        }
        if (page.getMediaType().isSandboxedHtml()) {
            try {
                OpenAnnotation annotation = new OpenAnnotation(getAnnotationURI(page.getPi(), page.getOrder(), AnnotationType.VIDEO, 1));
                annotation.setMotivation(Motivation.PAINTING);
                annotation.setTarget(canvas);
                videoList.addResource(annotation);
                if (populate) {
                    String url = page.getUrl();
                    if (url.startsWith("//")) {
                        url = "http:" + url;
                    }

                    LinkingContent link = new LinkingContent(new URI(url));
                    link.setFormat(Format.TEXT_HTML);
                    link.setType(DcType.MOVING_IMAGE.getLabel());
                    link.setLabel(ViewerResourceBundle.getTranslations("VIDEO"));
                    annotation.setBody(link);
                }
            } catch (ViewerConfigurationException e) {
                logger.error(e.toString(), e);
            }
        }
        if (videoList.getResources() != null) {
            annotationMap.put(AnnotationType.VIDEO, videoList);
        }

        //        addCrowdsourcingAnnotations(page, populate, annotationMap);

        for (AnnotationType type : annotationMap.keySet()) {
            canvas.addOtherContent(annotationMap.get(type));
        }
        return annotationMap;
    }

    /**
     * @param page physical page whose image dimensions are retrieved
     * @return {@link DimensionMismatchException}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private Dimension getSize(PhysicalElement page) throws PresentationException, IndexUnreachableException {
        Dimension size = new Dimension(0, 0);
        if (page.getMediaType().isVideo() || page.getMediaType().isSandboxedHtml()) {
            size.setSize(page.getVideoWidth(), page.getVideoHeight());
        } else if (page.getMediaType().isAllowsImageView()) {
            if (page.hasIndividualSize()) {
                size.setSize(page.getImageWidth(), page.getImageHeight());
            } else {
                // Use pre-fetched dimension cache before falling back to per-page disk I/O.
                // The cache is populated by fetchPageDimensions() before the sequence page loop.
                Dimension cached = pageDimensions.get(page.getOrder());
                if (cached != null) {
                    size.setSize(cached.width, cached.height);
                } else {
                    try {
                        ImageInformation info = imageDelivery.getImages().getImageInformation(page);
                        size.setSize(info.getWidth(), info.getHeight());
                        /*
                         * Catch NoClassDefFoundError which occurs if imageio-libs are missing.
                         * Currently this is true in a testing environment, so we just catch it here to pass the tests
                         */
                    } catch (NoClassDefFoundError | ContentLibException | URISyntaxException e) {
                        logger.error("Unable to retrieve image size for {}: {}", page, e.toString());
                    }
                }
            }
        }
        return size;
    }

    /**
     * Fetches image dimensions (WIDTH, HEIGHT) for all pages of the given record in one Solr
     * query. Called once before the page loop in addBaseSequence() to avoid O(n) disk reads
     * via ImageHandler.getImageInformation() in getSize().
     *
     * @param pi persistent identifier of the record whose page dimensions to fetch
     * @return map of page ORDER to Dimension; empty map on error or if no dimension data indexed
     */
    private Map<Integer, Dimension> fetchPageDimensions(String pi) {
        if (org.apache.commons.lang3.StringUtils.isBlank(pi)) {
            return Map.of();
        }
        String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi
                + " +" + SolrConstants.DOCTYPE + ":" + DocType.PAGE;
        try {
            org.apache.solr.common.SolrDocumentList docs = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP)
                    .search(query, IndexAccess.MAX_HITS, null,
                            List.of(SolrConstants.ORDER, SolrConstants.WIDTH, SolrConstants.HEIGHT));
            if (docs == null || docs.isEmpty()) {
                return Map.of();
            }
            Map<Integer, Dimension> map = new HashMap<>();
            for (org.apache.solr.common.SolrDocument doc : docs) {
                Object orderObj = doc.getFieldValue(SolrConstants.ORDER);
                Object widthObj = doc.getFieldValue(SolrConstants.WIDTH);
                Object heightObj = doc.getFieldValue(SolrConstants.HEIGHT);
                if (orderObj == null || widthObj == null || heightObj == null) {
                    continue;
                }
                int w = ((Number) widthObj).intValue();
                int h = ((Number) heightObj).intValue();
                if (w > 0 && h > 0) {
                    map.put(((Number) orderObj).intValue(), new Dimension(w, h));
                }
            }
            return map;
        } catch (IndexUnreachableException | PresentationException e) {
            logger.warn("Failed to pre-fetch page dimensions for {}: {}", pi, e.getMessage());
            return Map.of();
        }
    }

    /**
     * Getter for the field <code>buildMode</code>.
     *
     * @return the build mode controlling whether full IIIF or thumbnail-only canvases are built
     */
    public BuildMode getBuildMode() {
        return buildMode;
    }

    /**
     * Setter for the field <code>buildMode</code>.
     *
     * @param buildMode controls whether full IIIF or thumbnail-only canvases are built
     * @return this SequenceBuilder instance for method chaining
     */
    public SequenceBuilder setBuildMode(BuildMode buildMode) {
        this.buildMode = buildMode;
        return this;
    }

    /**
     * Getter for the field <code>preferredView</code>.
     *
     * @return the page type used when constructing viewer links for canvas renderings
     */
    public PageType getPreferedView() {
        return preferedView;
    }

    /**
     * Setter for the field <code>preferredView</code>.
     *
     * @param preferredView page type used when constructing viewer links for canvas renderings
     * @return this SequenceBuilder instance for method chaining
     */
    public SequenceBuilder setPreferedView(PageType preferredView) {
        this.preferedView = preferredView;
        return this;
    }

}
