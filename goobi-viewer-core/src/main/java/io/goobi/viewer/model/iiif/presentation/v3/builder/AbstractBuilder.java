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

import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS_ANNOTATION;
import static io.goobi.viewer.api.rest.v2.ApiUrls.ANNOTATIONS_COMMENT;
import static io.goobi.viewer.api.rest.v2.ApiUrls.COLLECTIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.COLLECTIONS_COLLECTION;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_ANNOTATIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_IMAGE;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_MANIFEST;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_MANIFEST_AUTOCOMPLETE;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_MANIFEST_SEARCH;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_ANNOTATIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_CANVAS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_COMMENTS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_PAGES_TEXT;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_RECORD;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_SECTIONS;
import static io.goobi.viewer.api.rest.v2.ApiUrls.RECORDS_SECTIONS_RANGE;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import de.intranda.api.annotation.wa.ImageResource;
import de.intranda.api.iiif.IIIFUrlResolver;
import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.image.v3.ImageInformation3;
import de.intranda.api.iiif.presentation.enums.AnnotationType;
import de.intranda.api.iiif.presentation.enums.Format;
import de.intranda.api.iiif.presentation.enums.ViewingHint;
import de.intranda.api.iiif.presentation.v3.AbstractPresentationModelElement3;
import de.intranda.api.iiif.presentation.v3.Collection3;
import de.intranda.api.iiif.presentation.v3.IIIFAgent;
import de.intranda.api.iiif.presentation.v3.LabeledResource;
import de.intranda.api.iiif.presentation.v3.Manifest3;
import de.intranda.api.services.Service;
import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.Metadata;
import de.intranda.metadata.multilanguage.MultiLanguageMetadataValue;
import de.intranda.metadata.multilanguage.SimpleMetadataValue;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.util.PathConverter;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.ApiPath;
import io.goobi.viewer.api.rest.AbstractApiUrlManager.Version;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.api.rest.v2.auth.AuthorizationFlowTools;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.IIIFUrlHandler;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.controller.model.ProviderConfiguration;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.ImageDeliveryBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.variables.VariableReplacer;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.UriBuilder;

/**
 * Abstract base class for IIIF Presentation API v3 resource builders, providing shared URI construction and metadata helpers.
 *
 * @author Florian Alpers
 */
public abstract class AbstractBuilder {

    private static final Logger logger = LogManager.getLogger(AbstractBuilder.class);

    protected final AbstractApiUrlManager urls;

    private final List<Locale> translationLocales = DataManager.getInstance().getConfiguration().getIIIFTranslationLocales();

    protected final DataRetriever dataRetriever = new DataRetriever();

    private final ThumbnailHandler thumbs;
    protected final io.goobi.viewer.model.iiif.presentation.v2.builder.AbstractBuilder v1Builder;

    protected final int thumbWidth = DataManager.getInstance().getConfiguration().getThumbnailsWidth();
    protected final int thumbHeight = DataManager.getInstance().getConfiguration().getThumbnailsHeight();

    protected final Configuration config;
    protected final HttpServletRequest request;

    /**
     * Creates a new AbstractBuilder instance.
     *
     * @param apiUrlManager URL manager providing API endpoint paths
     * @param request current HTTP servlet request
     */
    protected AbstractBuilder(final AbstractApiUrlManager apiUrlManager, HttpServletRequest request) {
        this.request = request;
        this.config = DataManager.getInstance().getConfiguration();
        this.urls = apiUrlManager != null ? apiUrlManager : DataManager.getInstance().getRestApiManager().getDataApiManager(Version.v2).orElse(null);
        AbstractApiUrlManager contentUrls = DataManager.getInstance().getRestApiManager().getContentApiManager(Version.v2).orElse(this.urls);
        this.thumbs = new ThumbnailHandler(new IIIFUrlHandler(contentUrls),
                ImageDeliveryBean.getStaticImagesPath(this.urls != null ? this.urls.getApplicationUrl() : "",
                        this.config.getTheme()));

        AbstractApiUrlManager v1Urls = DataManager.getInstance().getRestApiManager().getDataApiManager(Version.v1).orElse(null);
        v1Builder = new io.goobi.viewer.model.iiif.presentation.v2.builder.AbstractBuilder(v1Urls) {
            //
        };
    }

    /**
     * @param key message key used to look up translated label values
     * @return {@link IMetadataValue}
     */
    protected IMetadataValue getLabel(String key) {
        IMetadataValue value = ViewerResourceBundle.getTranslations(key, this.translationLocales, false);
        if (!value.getValue(MultiLanguageMetadataValue.DEFAULT_LANGUAGE).isPresent()) {
            value.setValue(key, MultiLanguageMetadataValue.DEFAULT_LANGUAGE);
        }
        return value;
    }

    /**
     * @param uri relative or absolute URI to resolve against the application base URL
     * @return {@link URI}
     */
    public URI absolutize(URI uri) {
        if (uri == null) {
            return null;
        }
        if (uri.isAbsolute()) {
            return uri;
        }
        try {
            return PathConverter.resolve(this.urls.getApplicationUrl(), uri.toString());
        } catch (URISyntaxException e) {
            logger.error(e.toString(), e);
            return uri;
        }
    }

    /**
     *
     * @param uri string form of a relative or absolute URI to resolve
     * @return {@link URI}
     */
    public URI absolutize(String uri) {
        return absolutize(URI.create(uri));
    }

    /**
     * getLocale.
     *
     * @param language BCP 47 language tag to convert
     * @return the Locale for the given language tag, defaulting to English if not resolvable
     */
    protected Locale getLocale(String language) {
        Locale locale = Locale.forLanguageTag(language);
        if (locale == null) {
            locale = Locale.ENGLISH;
        }
        return locale;
    }

    /**
     * getMetsResolverUrl.
     *
     * @param ele struct element whose PI is used for the METS URL
     * @return METS resolver link for the DFG Viewer
     */
    public URI getMetsResolverUrl(StructElement ele) {

        return UriBuilder.fromPath(urls.getApplicationUrl()).path("metsresolver").queryParam("id", ele.getPi()).build();
    }

    /**
     * getLidoResolverUrl.
     *
     * @param ele struct element whose PI is used for the LIDO URL
     * @return LIDO resolver link for the DFG Viewer
     */
    public URI getLidoResolverUrl(StructElement ele) {

        return UriBuilder.fromPath(urls.getApplicationUrl()).path("lidoresolver").queryParam("id", ele.getPi()).build();

    }

    /**
     * getViewUrl.
     *
     * @param ele physical page element providing the PURL part
     * @param pageType viewer page type determining the URL prefix
     * @return viewer url for the given page in the given {@link io.goobi.viewer.model.viewer.PageType}
     */
    public String getViewUrl(PhysicalElement ele, PageType pageType) {
        try {
            return urls.getApplicationUrl() + "/" + pageType.getName() + ele.getPurlPart();
        } catch (NullPointerException e) {
            logger.error("Could not get METS resolver URL for page {} + in {}.", ele.getOrder(), ele.getPi());
            Messages.error("errGetCurrUrl");
        }
        return urls.getApplicationUrl() + "/metsresolver?id=" + 0;
    }

    /**
     * Simple method to create a label for a {@link org.apache.solr.common.SolrDocument} from {@link io.goobi.viewer.solr.SolrConstants#LABEL},
     * {@link io.goobi.viewer.solr.SolrConstants#TITLE} or {@link io.goobi.viewer.solr.SolrConstants#DOCSTRCT}.
     *
     * @param solrDocument Solr document to extract label, title, or docstrct from
     * @return an Optional containing the label derived from LABEL, TITLE, or DOCSTRCT fields, or empty if none are present
     */
    public Optional<IMetadataValue> getLabelIfExists(SolrDocument solrDocument) {

        String label = (String) solrDocument.getFirstValue(SolrConstants.LABEL);
        String title = (String) solrDocument.getFirstValue(SolrConstants.TITLE);
        String docStruct = (String) solrDocument.getFirstValue(SolrConstants.DOCSTRCT);

        if (StringUtils.isNotBlank(label)) {
            return Optional.of(new SimpleMetadataValue(label));
        } else if (StringUtils.isNotBlank(title)) {
            return Optional.of(new SimpleMetadataValue(title));
        } else if (StringUtils.isNotBlank(docStruct)) {
            return Optional.of(getLabel(docStruct));
        } else {
            return Optional.empty();
        }
    }

    /**
     * addMetadata.
     *
     * @param manifest presentation element to add the metadata entries to
     * @param ele struct element providing the Solr metadata fields
     */
    public void addMetadata(AbstractPresentationModelElement3 manifest, StructElement ele) {
        List<String> displayFields = this.config.getIIIFMetadataFields();
        List<String> eventFields = this.config.getIIIFEventFields();
        displayFields.addAll(eventFields);

        for (String field : getMetadataFields(ele)) {
            // Use SolrTools.isLanguageCodedField() instead of per-call Pattern.compile() via String.matches()
            if (contained(field, displayFields) && !field.endsWith(SolrConstants.SUFFIX_UNTOKENIZED) && !SolrTools.isLanguageCodedField(field)) {
                String configuredLabel = this.config.getIIIFMetadataLabel(field);
                String label = StringUtils.isNotBlank(configuredLabel) ? configuredLabel
                        : (field.contains("/") ? field.substring(field.indexOf("/") + 1) : field);
                SolrTools.getTranslations(field, ele, this.translationLocales, (s1, s2) -> s1 + "; " + s2)
                        .filter(value -> !StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED.equals(value.getValue().get()))
                        .map(value -> new Metadata(getLabel(label), value))
                        .ifPresent(manifest::addMetadata);
            }
        }
    }

    /**
     * @param ele struct element to read the Solr field value from
     * @param fieldName name of the Solr field to retrieve
     * @return Optional<String>
     */
    protected Optional<String> getSolrFieldValue(StructElement ele, String fieldName) {
        if (StringUtils.isNotBlank(fieldName)) {
            String value = ele.getMetadataValue(fieldName);
            return Optional.ofNullable(value);
        }
        return Optional.empty();
    }

    /**
     *
     * @param ele struct element providing the rights field value
     * @return Optional<URI>
     */
    protected Optional<URI> getRightsStatement(StructElement ele) {
        VariableReplacer vr = new VariableReplacer(ele);
        return Optional.ofNullable(vr.replaceFirst(this.config.getIIIFRightsField()))
                .filter(StringUtils::isNotBlank)
                .map(value -> {
                    try {
                        return new URI(value);
                    } catch (URISyntaxException e) {
                        logger.error(e.toString());
                        return null;
                    }
                });
    }

    /**
     * Return true if the field is contained in displayFields, accounting for wildcard characters.
     *
     * @param field Solr field name to test for inclusion
     * @param displayFields list of configured display field patterns to match against
     * @return true if the given field name matches any entry in the display fields list, false otherwise
     */
    protected boolean contained(String field, List<String> displayFields) {
        return displayFields.stream().anyMatch(displayField -> matches(field, displayField));
    }

    /**
     *
     * @param field Solr field name to test
     * @param template display field pattern, may start or end with wildcard
     * @return true if the field name (stripped of language suffixes) matches the template pattern, false otherwise
     */
    private static boolean matches(String field, String template) {

        String cleanedTemplate = template.replace("*", "");
        String cleanedField = field.replaceAll("_LANG_\\w{2,3}", "");
        if (template.startsWith("*") && template.endsWith("*")) {
            return cleanedField.contains(cleanedTemplate);
        } else if (template.startsWith("*")) {
            return cleanedField.endsWith(cleanedTemplate);
        } else if (template.endsWith("*")) {
            return cleanedField.startsWith(cleanedTemplate);
        } else {
            return Objects.equals(cleanedTemplate, cleanedField);
        }
    }

    /**
     * @param ele struct element whose metadata field names are collected
     * @return List<String>
     */
    private static List<String> getMetadataFields(StructElement ele) {
        Set<String> fields = ele.getMetadataFields().keySet();
        return fields.stream().map(field -> field.replaceAll("_LANG_\\w{2,3}$", "")).distinct().collect(Collectors.toList());
    }

    /**
     * Gets the attribution text configured in webapi.iiif.attribution and returns all translations if any are found, or the configured string itself
     * otherwise.
     *
     * @return the configured attribution
     */
    protected List<IMetadataValue> getAttributions() {
        return DataManager.getInstance()
                .getConfiguration()
                .getIIIFAttribution()
                .stream()
                .map(this::getLabel)
                .collect(Collectors.toList());
    }

    /**
     * getDescription.
     *
     * @param ele struct element to read description fields from
     * @return an Optional containing the description metadata value, or empty if no configured field has a value
     */
    protected Optional<IMetadataValue> getDescription(StructElement ele) {
        List<String> fields = this.config.getIIIFDescriptionFields();
        for (String field : fields) {
            Optional<IMetadataValue> optional = SolrTools.getTranslations(field, ele, (s1, s2) -> s1 + "; " + s2).map(md -> {
                md.removeTranslation(MultiLanguageMetadataValue.DEFAULT_LANGUAGE);
                return md;
            });
            if (optional.isPresent()) {
                return optional;
            }
        }
        return Optional.empty();
    }

    /**
     * getLabel.
     *
     * @param ele struct element to read label fields from
     * @return an Optional containing the label metadata value, or empty if no configured field has a value
     */
    protected Optional<IMetadataValue> getLabel(StructElement ele) {
        List<String> fields = this.config.getIIIFLabelFields();
        for (String field : fields) {
            Optional<IMetadataValue> optional = SolrTools.getTranslations(field, ele, (s1, s2) -> s1 + "; " + s2).map(md -> {
                md.removeTranslation(MultiLanguageMetadataValue.DEFAULT_LANGUAGE);
                return md;
            });
            if (optional.isPresent()) {
                return optional;
            }
        }
        return Optional.empty();
    }

    /**
     * getCollectionURI.
     *
     * @param collectionField Solr field name used to group collection entries
     * @param baseCollectionName top-level collection name, or blank for root collection
     * @return the URI identifying the IIIF collection resource
     */
    public URI getCollectionURI(String collectionField, final String baseCollectionName) {
        String urlString;
        if (StringUtils.isNotBlank(baseCollectionName)) {
            urlString =
                    this.urls.path(COLLECTIONS, COLLECTIONS_COLLECTION)
                            .paramsEncoded(collectionField, StringTools.encodeUrl(baseCollectionName))
                            .build();
        } else {
            urlString = this.urls.path(COLLECTIONS).params(collectionField).build();
        }
        return URI.create(urlString);
    }

    /**
     * getRangeURI.
     *
     * @param pi persistent identifier of the record
     * @param logId logical structure element ID within the record
     * @return the IIIF v3 range URI for the given record and logical structure element
     */
    public URI getRangeURI(String pi, String logId) {
        String urlString = this.urls.path(RECORDS_SECTIONS, RECORDS_SECTIONS_RANGE).params(pi, logId).build();
        return URI.create(urlString);
    }

    /**
     * getCanvasURI.
     *
     * @param pi persistent identifier of the record
     * @param pageNo 1-based physical page order number
     * @return the IIIF v3 canvas URI for the given record and page number
     */
    public URI getCanvasURI(String pi, int pageNo) {
        String urlString = this.urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(pi, pageNo).build();
        return URI.create(urlString);
    }

    /**
     * Get the page order (1-based) from a canavs URI. That is the number in the last path parameter after '/canvas/' If the URI doesn't match a
     * canvas URI, null is returned
     *
     * @param uri canvas URI to extract the page order from
     * @return the 1-based page order number extracted from the canvas URI, or null if the URI does not match
     */
    public Integer getPageOrderFromCanvasURI(URI uri) {
        String regex = "/pages/(\\d+)/canvas";
        Matcher matcher = Pattern.compile(regex).matcher(uri.toString());
        if (matcher.find()) {
            return Integer.parseInt(matcher.group(1));
        }

        return null;
    }

    /**
     * Get the persistent identifier from a canvas URI. This is the URI path param between '/iiif/manifests/' and '/canvas/'
     *
     * @param uri canvas URI to extract the persistent identifier from
     * @return The pi, or null if the URI doesn't match a iiif canvas URI
     */
    public String getPIFromCanvasURI(URI uri) {
        String regex = "/records/([\\w\\-\\s]+)/pages/(\\d+)/canvas";
        Matcher matcher = Pattern.compile(regex).matcher(uri.toString());
        if (matcher.find()) {
            return matcher.group(1);
        }

        return null;
    }

    /**
     * getAnnotationListURI.
     *
     * @param pi persistent identifier of the record
     * @param pageNo 1-based physical page order number
     * @param type annotation type determining the URL path segment
     * @param openAnnotation true to request the Open Annotation format via query parameter
     * @return the annotation list URI for the given record page and annotation type
     */
    public URI getAnnotationListURI(String pi, int pageNo, AnnotationType type, boolean openAnnotation) {
        ApiPath url;
        switch (type) {
            case COMMENT:
                url = this.urls.path(RECORDS_PAGES, RECORDS_PAGES_COMMENTS).params(pi, pageNo);
                break;
            case CROWDSOURCING:
                url = this.urls.path(RECORDS_PAGES, RECORDS_PAGES_ANNOTATIONS).params(pi, pageNo);
                break;
            default:
                url = this.urls.path(RECORDS_PAGES, RECORDS_PAGES_TEXT).params(pi, pageNo);
        }

        if (openAnnotation) {
            url = url.query("format", "oa");
        }

        return URI.create(url.build());
    }

    /**
     * getAnnotationListURI.
     *
     * @param pi persistent identifier of the record
     * @param type annotation type appended as query parameter
     * @return the annotation list URI for the given record and annotation type
     */
    public URI getAnnotationListURI(String pi, AnnotationType type) {
        String urlString = this.urls.path(RECORDS_RECORD, RECORDS_ANNOTATIONS).params(pi).query("type", type.name()).build();

        return URI.create(urlString);
    }

    /**
     * getCommentAnnotationURI.
     *
     * @param id identifier of the comment annotation
     * @return the REST API URI for the comment annotation with the given ID
     */
    public URI getCommentAnnotationURI(String id) {
        String urlString = this.urls.path(ANNOTATIONS, ANNOTATIONS_COMMENT).params(id).build();

        return URI.create(urlString);
    }

    /**
     * getImageAnnotationURI.
     *
     * @param pi persistent identifier of the record
     * @param order 1-based physical page order number
     * @return the image annotation URI for the given record page
     */
    public URI getImageAnnotationURI(String pi, int order) {
        String urlString = this.urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(pi, order).build() + "image/1/";
        return URI.create(urlString);
    }

    /**
     * getAnnotationURI.
     *
     * @param pi persistent identifier of the record
     * @param order 1-based physical page order number
     * @param type annotation type used as URL path segment
     * @param annoNum 1-based index of the annotation within the page
     * @return the URI for the specific annotation at the given position on the given page
     * @throws java.net.URISyntaxException if any.
     */
    public URI getAnnotationURI(String pi, int order, AnnotationType type, int annoNum) throws URISyntaxException {
        String urlString = this.urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(pi, order).build() + type.name() + "/" + annoNum + "/";
        return URI.create(urlString);
    }

    /**
     * getAnnotationURI.
     *
     * @param id annotation identifier used as URL path parameter
     * @return the REST API URI for the annotation with the given identifier
     */
    public URI getAnnotationURI(String id) {
        String urlString = this.urls.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION).params(id).build();
        return URI.create(urlString);
    }

    /**
     * Get URL to search service from {@link ApiUrls}.
     *
     * @param pi The persistent identifier of the work to search
     * @return the service URI
     */
    public URI getSearchServiceURI(String pi) {
        return URI.create(urls.path(RECORDS_RECORD, RECORDS_MANIFEST_SEARCH).params(pi).build());
    }

    /**
     * Get URL to auto complete service from {@link ApiUrls}.
     *
     * @param pi The persistent identifier of the work to search for autocomplete
     * @return the service URI
     */
    public URI getAutoCompleteServiceURI(String pi) {
        return URI.create(urls.path(RECORDS_RECORD, RECORDS_MANIFEST_AUTOCOMPLETE).params(pi).build());
    }

    /**
     * getSearchURI.
     *
     * @param pi persistent identifier of the record to search
     * @param query search query string appended as q parameter
     * @param motivation list of motivation values to filter by
     * @return the IIIF search URI for the given record, query, and motivation filters
     */
    public URI getSearchURI(String pi, String query, List<String> motivation) {
        String uri = getSearchServiceURI(pi).toString();
        uri += ("?q=" + query);
        if (!motivation.isEmpty()) {
            uri += ("&motivation=" + StringUtils.join(motivation, "+"));
        }
        return URI.create(uri);
    }

    /**
     * getAutoSuggestURI.
     *
     * @param pi persistent identifier of the record to autocomplete
     * @param query partial query string; skips query params if blank
     * @param motivation list of motivation values to filter by
     * @return the IIIF auto-suggest URI for the given record, partial query, and motivation filters
     */
    public URI getAutoSuggestURI(String pi, String query, List<String> motivation) {
        String uri = getAutoCompleteServiceURI(pi).toString();
        if (StringUtils.isNotBlank(query)) {
            uri += ("?q=" + query);
            if (!motivation.isEmpty()) {
                uri += ("&motivation=" + StringUtils.join(motivation, "+"));
            }
        }
        return URI.create(uri);
    }

    /**
     *
     * @param rec struct element representing the record to link to
     * @return {@link Manifest3}
     */
    protected Manifest3 createRecordLink(StructElement rec) {
        URI id = urls.path(RECORDS_RECORD, RECORDS_MANIFEST).params(rec.getPi()).buildURI();
        Manifest3 manifest = new Manifest3(id);
        try {
            manifest.addThumbnail(getThumbnail(rec.getPi()));
        } catch (IndexUnreachableException | PresentationException | ViewerConfigurationException e) {
            logger.error("Error creating thumbnail for record {}", rec.getPi());
        }
        manifest.setLabel(rec.getMultiLanguageDisplayLabel());
        return manifest;
    }

    /**
     *
     * @param rec struct element representing the anchor record to link to
     * @return {@link Collection3}
     */
    protected Collection3 createAnchorLink(StructElement rec) {
        URI id = urls.path(RECORDS_RECORD, RECORDS_MANIFEST).params(rec.getPi()).buildURI();
        Collection3 manifest = new Collection3(id, null);
        manifest.addBehavior(ViewingHint.multipart);
        manifest.addThumbnail(getThumbnail(rec));
        manifest.setLabel(rec.getMultiLanguageDisplayLabel());
        return manifest;
    }

    protected Metadata getRequiredStatement() {
        Metadata requiredStatement = null;

        String label = this.config.getIIIFRequiredLabel();
        String value = this.config.getIIIFRequiredValue();
        if (StringUtils.isNoneBlank(label, value)) {
            IMetadataValue attributionLabel = ViewerResourceBundle.getTranslations(label, false);
            IMetadataValue attributionValue = ViewerResourceBundle.getTranslations(value, false);
            requiredStatement = new Metadata(attributionLabel, attributionValue);

        }

        return requiredStatement;
    }

    /**
     * @param providerConfig configuration object describing the IIIF provider agent
     * @return {@link IIIFAgent}
     */
    protected IIIFAgent getProvider(ProviderConfiguration providerConfig) {
        IIIFAgent provider = new IIIFAgent(providerConfig.getUri(), ViewerResourceBundle.getTranslations(providerConfig.getLabel(), false));

        providerConfig.getHomepages().forEach(homepageConfig -> {
            IMetadataValue label = ViewerResourceBundle.getTranslations(homepageConfig.getLabel(), false);
            provider.addHomepage(new LabeledResource(homepageConfig.getUri(), "Text", Format.TEXT_HTML.getLabel(), label));
        });

        providerConfig.getLogos()
                .forEach(
                        uri -> provider
                                .addLogo(new ImageResource(uri, ImageFileFormat.getImageFileFormatFromFileExtension(uri.toString()).getMimeType())));

        return provider;
    }

    private static IIIFAgent getProvider(ProviderConfiguration providerConfig, VariableReplacer variableReplacer) {
        IIIFAgent provider = new IIIFAgent(providerConfig.getUri(), ViewerResourceBundle.getTranslations(providerConfig.getLabel(), false));

        providerConfig.getHomepages().forEach(homepageConfig -> {
            IMetadataValue label = ViewerResourceBundle.getTranslations(homepageConfig.getLabel(), false);
            provider.addHomepage(new LabeledResource(homepageConfig.getUri(), "Text", Format.TEXT_HTML.getLabel(), label));
        });

        providerConfig.getLogos()
                .forEach(
                        uri -> provider
                                .addLogo(new ImageResource(uri, ImageFileFormat.getImageFileFormatFromFileExtension(uri.toString()).getMimeType())));

        return provider;
    }

    /**
     *
     * @param pi persistent identifier of the record whose thumbnail to load
     * @return {@link ImageResource}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    protected ImageResource getThumbnail(String pi) throws IndexUnreachableException, PresentationException, ViewerConfigurationException {
        ImageResource thumb;
        AbstractApiUrlManager um = DataManager.getInstance().getRestApiManager().getContentApiManager(Version.v2).orElse(null);
        if (um != null) {
            // TODO Check permissions?
            thumb = new ImageResource(urls.path(RECORDS_RECORD, RECORDS_IMAGE).params(pi).build(), thumbWidth, thumbHeight);
        } else {
            thumb = new ImageResource(URI.create(BeanUtils.getImageDeliveryBean().getThumbs().getThumbnailUrl(pi)));
        }
        return thumb;
    }

    /**
     * Thumbnail (record).
     *
     * @param ele struct element used to resolve the thumbnail URL
     * @return {@link ImageResource}
     */
    protected ImageResource getThumbnail(StructElement ele) {
        try {
            int imageNo = ele.getImageNumber();
            String thumbUrl = this.thumbs.getThumbnailUrl(ele);
            if (StringUtils.isNotBlank(thumbUrl)) {
                ImageResource resource = new ImageResource(new URI(thumbUrl), getFormat(thumbUrl), getImageInfoIfIIIF(thumbUrl));
                // Add auth services
                if (!isAccessGranted(ele, IPrivilegeHolder.PRIV_VIEW_THUMBNAILS)) { // TODO Check access
                    for (ImageInformation ii : resource.getServices()) {
                        logger.trace("adding auth services to thumbnail");
                        for (Service service : AuthorizationFlowTools.getAuthServices(ele.getPi(), ele.getMetadataValue(SolrConstants.THUMBNAIL))) {
                            ii.addService(service);
                        }
                    }
                }
                return resource;
            }
        } catch (URISyntaxException e) {
            logger.warn("Unable to retrieve thumbnail url", e);
        } catch (PresentationException e) {
            logger.warn("Unable to check access for thumbnail", e);
        }
        return null;
    }

    private static String getFormat(String thumbUrl) {
        return ImageFileFormat.getImageFileFormatFromFileExtension(thumbUrl).getMimeType();
    }

    private static Optional<ImageInformation> getImageInfoIfIIIF(String thumbUrl) {
        if (IIIFUrlResolver.isIIIFImageUrl(thumbUrl)) {
            String imageInfoURI = IIIFUrlResolver.getIIIFImageBaseUrl(thumbUrl);
            return Optional.of(new ImageInformation3(imageInfoURI));
        }
        return Optional.empty();
    }

    /**
     * Thumbnail (page manifest).
     *
     * @param ele struct element of the parent record
     * @param pageNo physical page number whose thumbnail to retrieve
     * @return {@link ImageResource}
     */
    protected ImageResource getThumbnail(StructElement ele, int pageNo) {
        try {
            PhysicalElement page = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getPage(ele.getPi(), pageNo);
            if (page != null) {
                String thumbUrl = this.thumbs.getThumbnailUrl(page);
                if (StringUtils.isNotBlank(thumbUrl)) {
                    ImageResource resource = new ImageResource(new URI(thumbUrl), getFormat(thumbUrl), getImageInfoIfIIIF(thumbUrl));
                    // Add auth services
                    if (!page.isAccessPermissionImage()) {
                        for (ImageInformation ii : resource.getServices()) {
                            logger.trace("adding auth services to thumbnail");
                            for (Service service : AuthorizationFlowTools.getAuthServices(ele.getPi(), page.getFileName())) {
                                ii.addService(service);
                            }
                        }
                    }
                    return resource;
                }
            }
        } catch (URISyntaxException | IndexUnreachableException | PresentationException | DAOException e) {
            logger.warn("Unable to retrieve thumbnail url", e);
        }
        return null;
    }

    /**
     * Thumbnail (individual pages of a record manifest).
     *
     * @param page physical page element whose thumbnail URL to resolve
     * @return {@link ImageResource}
     */
    protected ImageResource getThumbnail(PhysicalElement page) {
        try {
            String thumbUrl = this.thumbs.getThumbnailUrl(page);
            if (StringUtils.isNotBlank(thumbUrl)) {
                ImageResource resource = new ImageResource(new URI(thumbUrl), getFormat(thumbUrl), getImageInfoIfIIIF(thumbUrl));
                // Add auth services
                if (!page.isAccessPermissionImage()) {
                    for (ImageInformation ii : resource.getServices()) {
                        logger.trace("adding auth services to thumbnail");
                        for (Service service : AuthorizationFlowTools.getAuthServices(page.getPi(), page.getFileName())) {
                            ii.addService(service);
                        }
                    }
                }
                return resource;
            }
        } catch (URISyntaxException | IndexUnreachableException | DAOException e) {
            logger.warn("Unable to retrieve thumbnail url", e);
        }
        return null;
    }

    /**
     * @param text plain string to wrap as a metadata value label
     * @return a simple metadata value with the given text, or null if text is blank
     */
    protected IMetadataValue createLabel(String text) {
        if (StringUtils.isBlank(text)) {
            return null;
        }
        return new SimpleMetadataValue(text);
    }

    /**
     *
     * @param path file system path or filename string to extract the file name from
     * @return File name
     */
    protected String getFilename(String path) {
        if (StringUtils.isBlank(path)) {
            return null;
        }
        return StringTools.encodeUrl(Paths.get(path).getFileName().toString());
    }

    /**
     * getManifestURI.
     *
     * @param pi persistent identifier of the record
     * @return the IIIF v3 manifest URI for the given record, using an external URI if configured
     */
    public URI getManifestURI(String pi) {

        String urlString = this.urls.path(RECORDS_RECORD, RECORDS_MANIFEST).params(pi).build();
        return getExternalManifestURI(pi).orElse(URI.create(urlString));
    }

    public Optional<URI> getExternalManifestURI(String pi) {
        if (this.config.useExternalManifestUrls()) {
            try {
                return readURIFromSolr(pi);
            } catch (PresentationException | IndexUnreachableException e) {
                logger.warn("Error reading manifest url from for PI {}", pi);
            } catch (URISyntaxException e) {
                logger.warn("Error reading external manifest uri from record {}: {}", pi, e.toString());
            }
        }
        return Optional.empty();
    }

    private Optional<URI> readURIFromSolr(String pi) throws URISyntaxException, PresentationException, IndexUnreachableException {
        String solrField = this.config.getExternalManifestSolrField();
        if (StringUtils.isNotBlank(solrField)) {
            SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getFirstDoc(String.format("PI:%s", pi), List.of(solrField));
            if (doc != null && doc.containsKey(solrField)) {
                String uriString = SolrTools.getMetadataValues(doc, solrField).stream().findAny().orElse("");
                if (StringUtils.isNotBlank(uriString)) {
                    return Optional.of(new URI(uriString));
                }
            }
            return Optional.empty();
        }
        throw new PresentationException("No solr field configured containing external manifest urls");
    }

    protected String escapeURI(String uri) {
        try {
            // logger.trace("Encoding param: {}", replacement); //NOSONAR Debug
            return URLEncoder.encode(uri, StringTools.DEFAULT_ENCODING);
        } catch (UnsupportedEncodingException | NullPointerException e) {
            return uri;
        }
    }

    protected boolean isAccessGranted(StructElement ele, String privilege) throws PresentationException {
        try {
            return AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(ele.getPi(), ele.getLogid(), privilege,
                    request).isGranted();
        } catch (IndexUnreachableException | DAOException | RecordNotFoundException e) {
            throw new PresentationException("Cannot determine access conditions for metadata", e);
        }
    }

    protected boolean isAccessGranted(String pi, String privilege) throws PresentationException {
        try {
            return AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(pi, "", privilege,
                    request).isGranted();
        } catch (IndexUnreachableException | DAOException | RecordNotFoundException e) {
            throw new PresentationException("Cannot determine access conditions for metadata", e);
        }
    }

}
