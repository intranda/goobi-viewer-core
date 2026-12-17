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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CMDI_LANG;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_TEI_LANG;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import de.intranda.api.annotation.oa.Motivation;
import de.intranda.api.iiif.IIIFUrlResolver;
import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.presentation.IPresentationModelElement;
import de.intranda.api.iiif.presentation.content.ImageContent;
import de.intranda.api.iiif.presentation.enums.AnnotationType;
import de.intranda.api.iiif.presentation.v2.AbstractPresentationModelElement2;
import de.intranda.api.iiif.presentation.v2.AnnotationList;
import de.intranda.api.iiif.presentation.v2.Canvas2;
import de.intranda.api.iiif.presentation.v2.Collection2;
import de.intranda.api.iiif.presentation.v2.Layer;
import de.intranda.api.iiif.presentation.v2.Manifest2;
import de.intranda.api.iiif.presentation.v2.Range2;
import de.intranda.api.iiif.presentation.v2.Sequence;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.iiif.presentation.v2.builder.BuildMode;
import io.goobi.viewer.model.iiif.presentation.v2.builder.CollectionBuilder;
import io.goobi.viewer.model.iiif.presentation.v2.builder.LayerBuilder;
import io.goobi.viewer.model.iiif.presentation.v2.builder.ManifestBuilder;
import io.goobi.viewer.model.iiif.presentation.v2.builder.OpenAnnotationBuilder;
import io.goobi.viewer.model.iiif.presentation.v2.builder.SequenceBuilder;
import io.goobi.viewer.model.iiif.presentation.v2.builder.StructureBuilder;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import jakarta.servlet.http.HttpServletRequest;

/**
 * @author Florian Alpers
 */
public class IIIFPresentation2ResourceBuilder {

    private static final Logger logger = LogManager.getLogger(IIIFPresentation2ResourceBuilder.class); //NOSONAR Debug

    private ManifestBuilder manifestBuilder;
    private StructureBuilder structureBuilder;
    private SequenceBuilder sequenceBuilder;
    private LayerBuilder layerBuilder;
    private CollectionBuilder collectionBuilder;
    private final AbstractApiUrlManager urls;
    private final HttpServletRequest request;

    public IIIFPresentation2ResourceBuilder(AbstractApiUrlManager urls, HttpServletRequest request) {
        this.urls = urls;
        this.request = request;
    }

    /**
     *
     * @param pi persistent identifier of the record to build
     * @param pagesToInclude list of page orders to include; empty means all pages
     * @param mode build mode controlling which resources are included
     * @return {@link IPresentationModelElement}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws ContentNotFoundException if the requested content cannot be found
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws DAOException if a database error occurs
     */
    public IPresentationModelElement getManifest(String pi, List<Integer> pagesToInclude, BuildMode mode)
            throws PresentationException, IndexUnreachableException, ContentNotFoundException, URISyntaxException, ViewerConfigurationException,
            DAOException {
        getManifestBuilder().setBuildMode(mode);
        getSequenceBuilder().setBuildMode(mode);
        List<StructElement> docs = BuildMode.IIIF.equals(mode) || BuildMode.THUMBS.equals(mode) || !pagesToInclude.isEmpty()
                ? getManifestBuilder().getDocumentWithChildren(pi) : Arrays.asList(getManifestBuilder().getDocument(pi));
        if (docs.isEmpty()) {
            throw new ContentNotFoundException("No document found for pi " + pi);
        }
        StructElement mainDoc = docs.get(0);
        IPresentationModelElement manifest = getManifestBuilder().generateManifest(mainDoc, pagesToInclude);

        if (manifest instanceof Collection2 col2 && docs.size() > 1) {
            getManifestBuilder().addVolumes(col2, docs.subList(1, docs.size()));
        } else if (manifest instanceof Manifest2 col2) {
            getManifestBuilder().addAnchor(col2, mainDoc.getMetadataValue(SolrConstants.PI_ANCHOR));
            getSequenceBuilder().addBaseSequence((Manifest2) manifest, mainDoc, manifest.getId().toString(), pagesToInclude, request);
            String topLogId = mainDoc.getMetadataValue(SolrConstants.LOGID);
            if (StringUtils.isNotBlank(topLogId) && BuildMode.IIIF.equals(mode) && pagesToInclude.isEmpty()) {
                List<Range2> ranges = getStructureBuilder().generateStructure(docs, pi, false);
                ranges.forEach(range -> ((Manifest2) manifest).addStructure(range));
            }
        }

        return manifest;
    }

    /**
     *
     * @param pi persistent identifier of the record to search
     * @param logId logical struct ID identifying the target range
     * @return {@link Range2}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws ContentNotFoundException if the requested content cannot be found
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws DAOException if a database error occurs
     */
    public Range2 getRange(String pi, String logId) throws PresentationException, IndexUnreachableException,
            ContentNotFoundException, URISyntaxException, ViewerConfigurationException, DAOException {
        List<StructElement> docs = getStructureBuilder().getDocumentWithChildren(pi);

        if (docs.isEmpty()) {
            throw new ContentNotFoundException("Not document with PI = " + pi + " and logId = " + logId + " found");
        }
        List<Range2> ranges = getStructureBuilder().generateStructure(docs, pi, false);
        Optional<Range2> range = ranges.stream().filter(r -> r.getId().toString().contains(logId + "/")).findFirst();
        return range.orElseThrow(() -> new ContentNotFoundException("Not document with PI = " + pi + " and logId = " + logId + " found"));
    }

    /**
     *
     * @param pi persistent identifier of the record to build
     * @param buildMode build mode controlling which resources are included
     * @param preferedViewName name of the preferred page type for canvas links
     * @return {@link Sequence}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws DAOException if a database error occurs
     * @throws IllegalRequestException if the request is invalid
     * @throws ContentNotFoundException if the requested content cannot be found
     */
    public Sequence getBaseSequence(String pi, BuildMode buildMode, String preferedViewName)
            throws PresentationException, IndexUnreachableException, URISyntaxException,
            ViewerConfigurationException, DAOException, IllegalRequestException, ContentNotFoundException {

        StructElement doc = getManifestBuilder().getDocument(pi);
        PageType preferedView = getPreferedPageTypeForCanvas(preferedViewName);

        IPresentationModelElement manifest = new ManifestBuilder(urls).setBuildMode(buildMode).generateManifest(doc, Collections.emptyList());

        if (manifest instanceof Collection2) {
            throw new IllegalRequestException("Identifier refers to a collection which does not have a sequence");
        } else if (manifest instanceof Manifest2 manifest2) {
            new SequenceBuilder(urls).setBuildMode(buildMode)
                    .setPreferedView(preferedView)
                    .addBaseSequence(manifest2, doc, manifest.getId().toString(), Collections.emptyList(), request);
            return manifest2.getSequences().get(0);
        }
        throw new ContentNotFoundException("Not manifest with identifier " + pi + " found");

    }

    /**
     * @param preferredViewName view name string to resolve to a page type
     * @return Preferred {@link PageType} for given preferredViewName
     */
    public PageType getPreferedPageTypeForCanvas(String preferredViewName) {
        PageType preferedView = PageType.viewObject;
        if (StringUtils.isNotBlank(preferredViewName)) {
            preferedView = PageType.getByName(preferredViewName);
            if (preferedView == PageType.other) {
                preferedView = PageType.viewObject;
            }
        }
        return preferedView;
    }

    /**
     *
     * @param pi persistent identifier of the record
     * @param typeName annotation type name used to select the layer content
     * @return {@link Layer}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws DAOException if a database error occurs
     * @throws ContentNotFoundException if the requested content cannot be found
     * @throws IllegalRequestException if the request is invalid
     * @throws IOException if an I/O error occurs
     */
    public Layer getLayer(String pi, String typeName) throws PresentationException, IndexUnreachableException,
            URISyntaxException, ViewerConfigurationException, DAOException, ContentNotFoundException, IllegalRequestException, IOException {
        StructElement doc = getStructureBuilder().getDocument(pi);
        AnnotationType type = AnnotationType.valueOf(typeName.toUpperCase());
        if (type == null) {
            throw new IllegalRequestException("No valid annotation type: " + typeName);
        }
        if (doc == null) {
            throw new ContentNotFoundException("Not document with PI = " + pi + " found");
        } else if (AnnotationType.TEI.equals(type)) {
            return getLayerBuilder().createAnnotationLayer(pi, type, Motivation.PAINTING, (id, repo) -> new TextResourceBuilder().getTEIFiles(id),
                    (id, lang) -> urls.path(RECORDS_RECORD, RECORDS_TEI_LANG).params(id, lang).buildURI());
        } else if (AnnotationType.CMDI.equals(type)) {
            return getLayerBuilder().createAnnotationLayer(pi, type, Motivation.DESCRIBING, (id, repo) -> new TextResourceBuilder().getCMDIFiles(id),
                    (id, lang) -> urls.path(RECORDS_RECORD, RECORDS_CMDI_LANG).params(id, lang).buildURI());

        } else {
            Map<AnnotationType, List<AnnotationList>> annoLists =
                    getSequenceBuilder().addBaseSequence(null, doc, "", Collections.emptyList(), request);
            return getLayerBuilder().generateLayer(pi, annoLists, type);
        }
    }

    /**
     * @param pi persistent identifier of the record
     * @param pageNo physical page number of the canvas to retrieve
     * @return {@link IPresentationModelElement}
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws ContentNotFoundException if the requested content cannot be found
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws DAOException if a database error occurs
     */
    public IPresentationModelElement getCanvas(String pi, Integer pageNo) throws URISyntaxException, ViewerConfigurationException,
            ContentNotFoundException, PresentationException, IndexUnreachableException, DAOException {
        StructElement doc = getManifestBuilder().getDocument(pi);
        if (doc != null) {
            PhysicalElement page = getSequenceBuilder().getPage(doc, pageNo);
            Canvas2 canvas = getSequenceBuilder().generateCanvas(doc.getPi(), page);
            if (canvas != null) {
                getSequenceBuilder().addSeeAlsos(canvas, page);
                getSequenceBuilder().addOtherContent(doc, page, canvas, false);
                getSequenceBuilder().addCrowdourcingAnnotations(Collections.singletonList(canvas),
                        new OpenAnnotationBuilder(urls).getCrowdsourcingAnnotations(pi, false, request), null);
                return canvas;
            }
        }
        throw new ContentNotFoundException("No page found with order= " + pageNo + " and pi = " + pi);
    }

    private StructureBuilder getStructureBuilder() {
        if (this.structureBuilder == null) {
            this.structureBuilder = new StructureBuilder(urls);
        }
        return this.structureBuilder;
    }

    /**
     * Getter for the field <code>manifestBuilder</code>.
     *
     * @return the ManifestBuilder used to construct IIIF manifests
     */
    public ManifestBuilder getManifestBuilder() {
        if (this.manifestBuilder == null) {
            this.manifestBuilder = new ManifestBuilder(urls);
        }
        return manifestBuilder;
    }

    /**
     * Getter for the field <code>sequenceBuilder</code>.
     *
     * @return the SequenceBuilder used to construct IIIF sequences of canvases
     */
    public SequenceBuilder getSequenceBuilder() {
        if (this.sequenceBuilder == null) {
            this.sequenceBuilder = new SequenceBuilder(urls);
        }
        return sequenceBuilder;
    }

    /**
     * Getter for the field <code>layerBuilder</code>.
     *
     * @return the LayerBuilder used to construct IIIF annotation layers
     */
    public LayerBuilder getLayerBuilder() {
        if (this.layerBuilder == null) {
            this.layerBuilder = new LayerBuilder(urls);
        }
        return layerBuilder;
    }

    /**
     * Returns a iiif collection of all collections from the given solr-field. The response includes the metadata and subcollections of the topmost
     * collections. Child collections may be accessed following the links in the @id properties in the member-collections Requires passing a language
     * to set the language for all metadata values
     *
     * @param collectionField Solr field name that holds the collection values
     * @param ignore list of collection names to exclude from the result
     * @return the IIIF Presentation v2 Collection containing all top-level collections for the given Solr field
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public Collection2 getCollections(String collectionField, List<String> ignore)
            throws PresentationException, IndexUnreachableException, URISyntaxException, ViewerConfigurationException, IllegalRequestException {
        return getCollectionBuilder().generateCollection(collectionField, null, null,
                DataManager.getInstance().getConfiguration().getCollectionSplittingChar(collectionField), ignore);
    }

    /**
     * Returns a iiif collection of all collections from the given solr-field. The response includes the metadata and subcollections of the topmost
     * collections. Child collections may be accessed following the links in the @id properties in the member-collections Requires passing a language
     * to set the language for all metadata values
     *
     * @param collectionField Solr field name that holds the collection values
     * @param ignore list of collection names to exclude from the result
     * @param groupingField Solr field used to group collections within the response
     * @return the IIIF Presentation v2 Collection containing all top-level collections grouped by the given Solr field
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public Collection2 getCollectionsWithGrouping(String collectionField, List<String> ignore, String groupingField)
            throws PresentationException, IndexUnreachableException, URISyntaxException, ViewerConfigurationException, IllegalRequestException {

        Collection2 collection = getCollectionBuilder().generateCollection(collectionField, null, groupingField,
                DataManager.getInstance().getConfiguration().getCollectionSplittingChar(collectionField), ignore);

        getCollectionBuilder().addTagListService(collection, collectionField, groupingField, "grouping");

        return collection;

    }

    /**
     * Returns a iiif collection of the given topCollection for the give collection field. The response includes the metadata and subcollections of
     * the direct child collections. Collections further down the hierarchy may be accessed following the links in the @id properties in the
     * member-collections Requires passing a language to set the language for all metadata values
     *
     * @param collectionField Solr field name that holds the collection values
     * @param topElement name of the root collection to use as the response root
     * @param ignore list of collection names to exclude from the result
     * @return the IIIF Presentation v2 Collection rooted at the given top-level collection element
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws IllegalRequestException If the topElement is not a collection
     */
    public Collection2 getCollection(String collectionField, String topElement, List<String> ignore)
            throws IndexUnreachableException, URISyntaxException, PresentationException, ViewerConfigurationException, IllegalRequestException {
        return getCollectionBuilder().generateCollection(collectionField, topElement, null,
                DataManager.getInstance().getConfiguration().getCollectionSplittingChar(collectionField), ignore);
    }

    /**
     *
     * @param query Solr query string to select matching records
     * @param sortFields comma-separated Solr sort field expressions
     * @param first zero-based offset of the first result to return
     * @param rows maximum number of results to return
     * @return List<IPresentationModelElement>
     * @throws DAOException if a database error occurs
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    public List<IPresentationModelElement> getManifestsForQuery(String query, String sortFields, int first, int rows)
            throws DAOException, PresentationException, IndexUnreachableException, URISyntaxException, ViewerConfigurationException {

        IndexAccess index = IndexAccess.filtered(request);
        String finalQuery = SearchHelper.buildFinalQuery(index, query, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);

        List<StringPair> sortFieldList = SolrTools.getSolrSortFieldsAsList(sortFields == null ? "" : sortFields, ",", " ");
        SolrDocumentList queryResults = index
                .search(finalQuery, first, rows, sortFieldList, null, getContainedRecordsFieldList(),
                        SearchHelper.getAggregationScopeFilterQueries(SearchAggregationType.AGGREGATE_TO_TOPSTRUCT), null)
                .getResults();

        List<IPresentationModelElement> manifests = new ArrayList<>(queryResults.size());
        ManifestBuilder builder = new ManifestBuilder(urls);
        for (SolrDocument doc : queryResults) {
            String luceneId = (String) doc.getFirstValue(SolrConstants.IDDOC);
            StructElement ele = new StructElement(luceneId, doc);
            // Wrap per-record processing so that a single problematic record (e.g. one
            // with an invalid configured URI or a missing logo) cannot abort the entire
            // list response.  The record is skipped with a warning instead.
            try {
                AbstractPresentationModelElement2 manifest = builder.generateManifest(ele, Collections.emptyList());

                if (this.urls != null && manifest.getThumbnails().isEmpty()) {
                    int thumbsWidth = DataManager.getInstance().getConfiguration().getThumbnailsWidth();
                    int thumbsHeight = DataManager.getInstance().getConfiguration().getThumbnailsHeight();
                    String thumbnailUrl = BeanUtils.getImageDeliveryBean().getThumbs().getThumbnailUrl(ele.getPi(), thumbsWidth, thumbsHeight);
                    // Thumbnail URLs may contain spaces or other characters that are illegal in a
                    // java.net.URI. Guard against IllegalArgumentException / NPE so a single bad
                    // record does not abort the entire list response.
                    try {
                        ImageContent thumbnail = new ImageContent(URI.create(thumbnailUrl));
                        String imageInfoURI = IIIFUrlResolver.getIIIFImageBaseUrl(thumbnailUrl);
                        thumbnail.setService(new ImageInformation(imageInfoURI));
                        manifest.addThumbnail(thumbnail);
                    } catch (IllegalArgumentException | NullPointerException e) {
                        logger.warn("Could not create thumbnail URI for record {}: {}", ele.getPi(), e.getMessage());
                    }
                }

                manifests.add(manifest);
            } catch (URISyntaxException | PresentationException | IndexUnreachableException
                    | ViewerConfigurationException | DAOException e) {
                logger.warn("Skipping record {} in list response due to manifest generation error: {}",
                        luceneId, e.getMessage());
            } catch (IllegalArgumentException e) {
                // URI.create() throws IllegalArgumentException (wrapping URISyntaxException) when
                // a record's PI is null or blank, causing the {pi} URL placeholder to remain
                // unsubstituted. Skip the record instead of aborting the entire list response.
                logger.warn("Skipping record {} in list response due to invalid URI: {}",
                        luceneId, e.getMessage());
            }
        }

        return manifests;

    }

    private static List<String> getContainedRecordsFieldList() {
        List<String> list = new ArrayList<>(Arrays.asList(CollectionBuilder.CONTAINED_WORKS_QUERY_FIELDS));
        list.add(SolrConstants.ACCESSCONDITION);
        list.add(SolrConstants.BOOL_IMAGEAVAILABLE);
        list.add(SolrConstants.THUMBNAIL);
        list.add(SolrConstants.THUMBPAGENO);
        return list;
    }

    /**
     * Returns a iiif collection of the given topCollection for the give collection field The response includes the metadata and subcollections of the
     * direct child collections. Collections further down the hierarchy may be accessed following the links in the @id properties in the
     * member-collections Requires passing a language to set the language for all metadata values
     *
     * @param collectionField Solr field name that holds the collection values
     * @param topElement name of the root collection to use as the response root
     * @param facetField Solr field used for grouping/faceting within the collection
     * @param ignore list of collection names to exclude from the result
     * @return the IIIF Presentation v2 Collection rooted at the given top-level element, with sub-collections grouped by the facet field
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws IllegalRequestException if the topElement is not a collection
     */
    public Collection2 getCollectionWithGrouping(String collectionField, String topElement, String facetField, List<String> ignore)
            throws IndexUnreachableException, URISyntaxException, PresentationException, ViewerConfigurationException, IllegalRequestException {

        Collection2 collection = getCollectionBuilder().generateCollection(collectionField, topElement, facetField,
                DataManager.getInstance().getConfiguration().getCollectionSplittingChar(collectionField), ignore);

        getCollectionBuilder().addTagListService(collection, collectionField, facetField, "grouping");

        return collection;

    }

    /**
     * Getter for the field <code>collectionBuilder</code>.
     *
     * @return the {@link CollectionBuilder} instance used to build IIIF collection responses
     */
    public CollectionBuilder getCollectionBuilder() {
        if (this.collectionBuilder == null) {
            try {
                this.collectionBuilder = new CollectionBuilder(urls);
            } catch (URISyntaxException e) {
                throw new IllegalStateException(e);
            }
        }
        return collectionBuilder;
    }

}
