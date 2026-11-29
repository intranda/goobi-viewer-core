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
package io.goobi.viewer.model.search;

import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.annotation.JsonIgnore;

import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.MultiLanguageMetadataValue;
import de.intranda.metadata.multilanguage.SimpleMetadataValue;
import de.undercouch.citeproc.CSL;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.HtmlSanitizer;
import io.goobi.viewer.controller.ProcessDataResolver;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.IIIFUrlHandler;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.ImageDeliveryBean;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.citation.Citation;
import io.goobi.viewer.model.citation.CitationLink;
import io.goobi.viewer.model.citation.CitationLink.CitationLinkLevel;
import io.goobi.viewer.model.citation.CitationLink.CitationLinkType;
import io.goobi.viewer.model.citation.CitationProcessorWrapper;
import io.goobi.viewer.model.citation.CitationTools;
import io.goobi.viewer.model.crowdsourcing.DisplayUserGeneratedContent;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.metadata.MetadataParameter;
import io.goobi.viewer.model.metadata.MetadataParameter.MetadataParameterType;
import io.goobi.viewer.model.metadata.MetadataTools;
import io.goobi.viewer.model.metadata.MetadataValue;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessDeniedInfoConfig;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IAccessDeniedThumbnailOutput;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.viewer.EventElement;
import io.goobi.viewer.model.viewer.MimeType;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.StructElementStub;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrConstants.MetadataGroupType;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Representation of a search hit.
 */
public class BrowseElement implements IAccessDeniedThumbnailOutput, Serializable {

    private static final long serialVersionUID = 6621169815560734613L;

    private static final Logger logger = LogManager.getLogger(BrowseElement.class);

    @JsonIgnore
    private String fulltext;
    private String fulltextForHtml;
    /** Element label (usually the title). */
    private final IMetadataValue label;
    /** Truncated and highlighted variant of the label. */
    private IMetadataValue labelShort = new SimpleMetadataValue();
    /** Type of the index document. */
    private DocType docType;
    /** Type of grouped metadata document (person, etc.). */
    @JsonIgnore
    private MetadataGroupType metadataGroupType = null;
    /** Name of the grouped metadata field. */
    @JsonIgnore
    private String originalFieldName = null;
    /** Type of the docstruct. */
    private String docStructType;
    private String iddoc;
    private String thumbnailUrl;
    private int imageNo;
    @JsonIgnore
    private String volumeNo = null;
    /** StructElementStubs for hierarchy URLs. */
    @JsonIgnore
    private final List<StructElementStub> structElements = new ArrayList<>();
    @JsonIgnore
    private List<EventElement> events;
    @JsonIgnore
    private String defaultCitationLinkUrl = null;
    @JsonIgnore
    private boolean defaultCitationLinkUrlResolved = false;
    @JsonIgnore
    private boolean work = false;
    @JsonIgnore
    private boolean anchor = false;
    @JsonIgnore
    private boolean cmsPage = false;
    @JsonIgnore
    private boolean hasImages = false;
    @JsonIgnore
    private boolean hasMedia = false;
    @JsonIgnore
    private boolean hasMeiFile = false;
    @JsonIgnore
    private boolean hasTeiFiles = false;
    @JsonIgnore
    private long numVolumes = 0;
    /** True once the live volume count has been computed for this (anchor) element. */
    @JsonIgnore
    private boolean numVolumesComputed = false;
    private String pi;
    private String logId;
    @JsonIgnore
    private NavigationHelper navigationHelper;
    /** Map containing metadata lists for this search hit. */
    @JsonIgnore
    private Map<String, List<Metadata>> metadataListMap = Collections.emptyMap();
    @JsonIgnore
    private final Set<String> existingMetadataFields = new HashSet<>();
    /** List metadata fields that are not explicitly configured for display, but contain search terms. */
    @JsonIgnore
    private final List<Metadata> foundMetadataList = new ArrayList<>();
    @JsonIgnore
    private String mimeType = "";
    @JsonIgnore
    private String contextObject;
    private String url;
    @JsonIgnore
    private String risExport;
    @JsonIgnore
    private String sidebarPrevUrl;
    @JsonIgnore
    private String sidebarNextUrl;
    @JsonIgnore
    private final Locale locale;
    @JsonIgnore
    private final String dataRepository;
    @JsonIgnore
    private AccessPermission accessPermissionThumbnail = null;
    @JsonIgnore
    private Boolean downloadPdfAllowed = null;
    @JsonIgnore
    private Boolean hasPrerenderedPagePdfs = null;
    @JsonIgnore
    private String citationStringPlain;

    private List<String> recordLanguages;

    /**
     * Creates a new unit tests and special instances instance.
     *
     * @param pi persistent identifier of the record
     * @param imageNo representative image page number
     * @param label display label for the element
     * @param fulltext full-text content for the element
     * @param locale locale for translations
     * @param dataRepository data repository name for the record
     * @param url Injected URL, overrides URL generation
     *
     * @should build overview page url correctly
     */
    public BrowseElement(String pi, int imageNo, String label, String fulltext, Locale locale, String dataRepository, String url) {
        this.pi = pi;
        this.imageNo = imageNo;
        this.label = new SimpleMetadataValue(label);
        this.fulltext = fulltext;
        this.locale = locale;
        this.metadataListMap = HashMap.newHashMap(1);
        this.metadataListMap.put(Configuration.METADATA_LIST_TYPE_SEARCH_HIT, new ArrayList<>());
        this.url = url;
        if (this.url == null) {
            this.url = generateUrl();
        }
        this.dataRepository = dataRepository;
    }

    /**
     * Constructor.
     *
     * @param structElement {@link StructElement}
     * @param metadataListMap map of metadata list type names to metadata lists
     * @param locale locale for translations
     * @param fulltext full-text content for the element
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param thumbs thumbnail handler for generating thumbnail URLs
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @throws DAOException
     * @throws ViewerConfigurationException
     */
    BrowseElement(StructElement structElement, Map<String, List<Metadata>> metadataListMap, Locale locale, String fulltext,
            Map<String, Set<String>> searchTerms, ThumbnailHandler thumbs) throws PresentationException, IndexUnreachableException, DAOException {
        this(structElement, metadataListMap, locale, fulltext, searchTerms, thumbs, null);
    }

    /**
     * Constructor.
     *
     * @param structElement {@link StructElement}
     * @param metadataListMap map of metadata list type names to metadata lists
     * @param locale locale for translations
     * @param fulltext full-text content for the element
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param thumbs thumbnail handler for generating thumbnail URLs
     * @param user The user for whom the thumbnail accessCondition is calculated. If null, it is fetched from the jsfContext if one exists
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @throws DAOException
     * @throws ViewerConfigurationException
     * @should skip thumbnail access check if no placeholder image is configured
     * @should check thumbnail access if a placeholder image is configured
     */
    BrowseElement(StructElement structElement, Map<String, List<Metadata>> metadataListMap, Locale locale, String fulltext,
            Map<String, Set<String>> searchTerms, ThumbnailHandler thumbs, User user)
            throws PresentationException, IndexUnreachableException, DAOException {
        this(structElement, metadataListMap, locale, fulltext, searchTerms, thumbs, user, new CitationProcessorWrapper());
    }

    /**
     * Constructor.
     *
     * @param structElement {@link StructElement}
     * @param metadataListMap map of metadata list type names to metadata lists
     * @param locale locale for translations
     * @param fulltext full-text content for the element
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param thumbs thumbnail handler for generating thumbnail URLs
     * @param user The user for whom the thumbnail accessCondition is calculated. If null, it is fetched from the jsfContext if one exists
     * @param citationProcessorWrapper citation processors to reuse across the elements of one search
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @throws DAOException
     */
    BrowseElement(StructElement structElement, Map<String, List<Metadata>> metadataListMap, Locale locale, String fulltext,
            Map<String, Set<String>> searchTerms, ThumbnailHandler thumbs, User user, CitationProcessorWrapper citationProcessorWrapper)
            throws PresentationException, IndexUnreachableException, DAOException {
        if (structElement == null) {
            throw new IllegalArgumentException("structElement may not be null");
        }

        this.metadataListMap = metadataListMap;
        if (this.metadataListMap == null || this.metadataListMap.isEmpty()) {
            this.metadataListMap = HashMap.newHashMap(1);
            this.metadataListMap.put(Configuration.METADATA_LIST_TYPE_SEARCH_HIT, new ArrayList<>());
        }
        this.locale = locale;
        this.fulltext = fulltext;

        HierarchyResult hierarchy = initDocstructHierarchy(structElement);
        initDocType(structElement);
        hierarchy = initAnchorLabel(structElement, hierarchy);
        populateAllMetadata(structElement, hierarchy, searchTerms);

        if (navigationHelper == null) {
            try {
                navigationHelper = BeanUtils.getNavigationHelper();
            } catch (NullPointerException e) {
                // logger.trace("No navigationHelper available"); //NOSONAR Debug
            }
        }

        dataRepository = structElement.getMetadataValue(SolrConstants.DATAREPOSITORY);
        label = createMultiLanguageLabel(structElement);
        if (!initCoreFields(structElement)) {
            return;
        }

        resolveMimeType(structElement);
        resolveImageNo(structElement);
        initThumbnail(structElement, thumbs, user);
        initMediaFlags(structElement);

        this.url = generateUrl();
        sidebarPrevUrl = generateSidebarUrl("prevHit");
        sidebarNextUrl = generateSidebarUrl("nextHit");

        initCitationString(hierarchy.top(), citationProcessorWrapper);

        Collections.reverse(structElements);
    }

    private record HierarchyResult(StructElement top, StructElement anchor) {
    }

    /**
     * Walks up the parent chain to collect the docstruct hierarchy and find the top-level struct element.
     */
    private HierarchyResult initDocstructHierarchy(StructElement structElement) throws IndexUnreachableException, PresentationException {
        StructElement topStructElement = null;
        StructElement tempElement = structElement;
        while (tempElement != null && !tempElement.isWork()) {
            structElements.add(tempElement.createStub());
            tempElement = tempElement.getParent();
        }
        if (tempElement != null) {
            structElements.add(tempElement.createStub());
            topStructElement = tempElement;
        }
        return new HierarchyResult(topStructElement, null);
    }

    /**
     * Determines Solr document type, metadata group type, and original field name. Must happen before label generation.
     */
    private void initDocType(StructElement structElement) {
        docType = DocType.getByName(structElement.getMetadataValue(SolrConstants.DOCTYPE));
        if (DocType.METADATA.equals(docType)) {
            metadataGroupType = MetadataGroupType.getByName(structElement.getMetadataValue(SolrConstants.METADATATYPE));
            originalFieldName = structElement.getMetadataValue(SolrConstants.LABEL);
        }
    }

    /**
     * If the struct element is a volume or subelement, adds the anchor element to the hierarchy.
     */
    private HierarchyResult initAnchorLabel(StructElement structElement, HierarchyResult hierarchy)
            throws IndexUnreachableException, PresentationException {
        StructElement anchorStructElement = null;
        if (!structElement.isAnchor() && hierarchy.top() != null) {
            anchorStructElement = hierarchy.top().getParent();
            if (anchorStructElement != null) {
                structElements.add(anchorStructElement.createStub());
            }
        }
        return new HierarchyResult(hierarchy.top(), anchorStructElement);
    }

    /**
     * Populates metadata lists, LIDO event metadata, and RIS export.
     */
    private void populateAllMetadata(StructElement structElement, HierarchyResult hierarchy, Map<String, Set<String>> searchTerms)
            throws PresentationException, IndexUnreachableException, DAOException {
        int length = DataManager.getInstance().getConfiguration().getSearchHitMetadataValueLength();
        for (Entry<String, List<Metadata>> entry : this.metadataListMap.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                populateMetadataList(entry.getValue(), structElement, hierarchy.anchor(), searchTerms, length, locale);
            }
        }
        if (hierarchy.top() != null && hierarchy.top().isLidoRecord()) {
            populateEvents(hierarchy.top(), searchTerms);
        }
        if (DataManager.getInstance().getConfiguration().isSearchRisExportEnabled()) {
            // This runs before initCoreFields() sets anchor/pi, so getNumVolumes() can't be used yet. Count from the struct element and pre-fill
            // the numVolumes cache, so a later getNumVolumes() call for display reuses this query.
            Long liveNumVolumes = null;
            if (structElement.isAnchor()) {
                try {
                    liveNumVolumes = SearchHelper.getVolumeCount(structElement.getPi());
                    numVolumes = liveNumVolumes;
                    numVolumesComputed = true;
                } catch (IndexUnreachableException | PresentationException e) {
                    logger.warn("Could not count volumes for anchor '{}', omitting NV from RIS export: {}", structElement.getPi(), e.getMessage());
                }
            }
            risExport = MetadataTools.generateRIS(structElement.getDocStructType(), structElement.getMetadataFields(), liveNumVolumes);
        }
    }

    /**
     * Copies core identification fields from the struct element. Returns false if PI is missing (caller should return early).
     */
    private boolean initCoreFields(StructElement structElement) {
        work = structElement.isWork();
        anchor = structElement.isAnchor();
        cmsPage = structElement.isCmsPage();
        // numVolumes is computed live on demand (see getNumVolumes()), not read from the stored NUMVOLUMES field, so
        // search hits show the current volume count even if the anchor has not yet been re-indexed after a change.
        docStructType = structElement.getDocStructType();

        pi = structElement.getPi();
        if (pi == null) {
            logger.warn("Index document {} has no PI_TOPSTRUCT field. Please re-index.", structElement.getLuceneId());
            return false;
        }
        pi = StringTools.intern(pi);
        iddoc = structElement.getLuceneId();
        logId = StringTools.intern(structElement.getMetadataValue(SolrConstants.LOGID));
        volumeNo = structElement.getVolumeNo();
        if (StringUtils.isEmpty(volumeNo)) {
            volumeNo = structElement.getVolumeNoSort();
        }
        return true;
    }

    /**
     * Resolves the MIME type from the struct element, falling back to the file extension if needed.
     */
    private void resolveMimeType(StructElement structElement) throws IndexUnreachableException, PresentationException {
        String filename = structElement.getMetadataValue(SolrConstants.FILENAME);
        if (StringUtils.isEmpty(filename)) {
            filename = structElement.getMetadataValue(SolrConstants.THUMBNAIL);
        }
        if (StringUtils.isEmpty(filename)) {
            filename = structElement.getFirstPageFieldValue(SolrConstants.FILENAME_HTML_SANDBOXED);
        }
        if (anchor || DocType.GROUP.equals(docType)) {
            mimeType = structElement.getFirstVolumeFieldValue(SolrConstants.MIMETYPE);
        } else {
            mimeType = structElement.getMetadataValue(SolrConstants.MIMETYPE);
        }
        if (mimeType == null && filename != null) {
            mimeType = getMimeTypeFromExtension(filename);
        }
        if (mimeType == null) {
            mimeType = "";
        }
    }

    /**
     * Returns the file name of the page that represents the given element as thumbnail.
     *
     * <p>Page documents carry their own FILENAME; structure elements name their representative page in THUMBNAIL. Documents with a FILENAME but
     * no ORDER are not covered, because their page number is derived from the file name.
     *
     * @param structElement hit document or first volume
     * @return thumbnail file name; null if it cannot be determined from the document fields
     * @should return FILENAME for page documents
     * @should return THUMBNAIL for structure elements
     * @should return null if FILENAME present without ORDER
     */
    static String getThumbnailFileName(StructElement structElement) {
        if (StringUtils.isNotEmpty(structElement.getMetadataValue(SolrConstants.ORDER))) {
            return structElement.getMetadataValue(SolrConstants.FILENAME);
        }
        if (StringUtils.isEmpty(structElement.getMetadataValue(SolrConstants.FILENAME))) {
            return structElement.getMetadataValue(SolrConstants.THUMBNAIL);
        }
        return null;
    }

    /**
     * Determines the image/page number from ORDER, FILENAME, or THUMBPAGENO fields.
     */
    private void resolveImageNo(StructElement structElement) {
        String imageNoStr = structElement.getMetadataValue(SolrConstants.ORDER);
        if (StringUtils.isNotEmpty(imageNoStr)) {
            try {
                imageNo = Integer.parseInt(imageNoStr);
            } catch (NumberFormatException e) {
                logger.debug("No valid image number found for IDDOC {}, make a 1 here", iddoc);
                imageNo = 0;
            }
        } else {
            imageNoStr = structElement.getMetadataValue(SolrConstants.FILENAME);
            if (StringUtils.isNotEmpty(imageNoStr)) {
                imageNoStr = imageNoStr.substring(0, imageNoStr.indexOf('.'));
            } else {
                imageNoStr = structElement.getMetadataValue(SolrConstants.THUMBPAGENO);
            }
            if (StringUtils.isNotBlank(imageNoStr)) {
                try {
                    imageNo = Integer.parseInt(imageNoStr);
                } catch (NumberFormatException e) {
                    logger.debug("No valid image number found for IDDOC {}, make a 1 here", iddoc);
                    imageNo = 0;
                }
            } else {
                imageNo = 1;
            }
        }
    }

    /**
     * Resolves the thumbnail URL and, if access denied placeholder images are configured, checks thumbnail access permissions.
     */
    private void initThumbnail(StructElement structElement, ThumbnailHandler thumbs, User user)
            throws IndexUnreachableException, PresentationException, DAOException {
        if (thumbs == null) {
            return;
        }

        String thumbUrl = thumbs.getThumbnailUrl(structElement);
        if (thumbUrl != null && !thumbUrl.isEmpty()) {
            thumbnailUrl = StringTools.intern(thumbUrl);
        }

        String thumbnailPi = pi;
        StructElement thumbnailSource = structElement;
        if ((isAnchor() || isGroup()) && StringConstants.ANCHOR_THUMBNAIL_MODE_FIRSTVOLUME
                .equals(DataManager.getInstance().getConfiguration().getAnchorThumbnailMode())) {
            StructElement firstVolume = structElement.getFirstVolume(new ArrayList<>(ThumbnailHandler.REQUIRED_SOLR_FIELDS));
            if (firstVolume != null) {
                thumbnailPi = firstVolume.getPi();
                thumbnailSource = firstVolume;
                logger.trace("Using first volume for thumbnail: {}", thumbnailPi);
                String thumbPageNo = firstVolume.getMetadataValue(SolrConstants.THUMBPAGENO);
                imageNo = StringUtils.isNotBlank(thumbPageNo) ? Integer.parseInt(thumbPageNo) : 1;
            }
        }

        // The permission only selects a custom access denied placeholder image (see getAccessDeniedThumbnailUrl); access itself is
        // enforced when the image is requested. Without any placeholder image, the check per hit would have no effect.
        if (!DataManager.getInstance().getLicenseTypeCache().hasImagePlaceholders()) {
            return;
        }

        // The access check only needs PI and file name; loading the page document would cost several Solr queries per hit
        String thumbnailFileName = getThumbnailFileName(thumbnailSource);
        if (StringUtils.isNotBlank(thumbnailFileName)) {
            accessPermissionThumbnail =
                    AccessConditionUtils.getAccessPermission(thumbnailPi, thumbnailFileName, IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, user);
            return;
        }

        PhysicalElement pe = ThumbnailHandler.getPage(thumbnailPi, imageNo);
        if (pe != null) {
            accessPermissionThumbnail = pe.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, user);
        }
    }

    /**
     * Determines content type flags (images, media, MEI, TEI) and record languages.
     */
    private void initMediaFlags(StructElement structElement) {
        MimeType mimeType = new MimeType(this.mimeType);
        hasImages = !isAnchor() && !isGroup() && (mimeType.isImage() || structElement.isHasImages());
        hasMedia = !hasImages && !isAnchor() && !isGroup()
                && (mimeType.isAudio() || mimeType.isVideo() || mimeType.isSandboxedHtml() || mimeType.is3DModel() || mimeType.isWebArchive());
        hasMeiFile = StringUtils.isNotEmpty(structElement.getMetadataValue(SolrConstants.FILENAME_MEI));
        hasTeiFiles = structElement.getMetadataFields().keySet().stream().filter(k -> k.startsWith(SolrConstants.FILENAME_TEI)).count() > 0;
        this.recordLanguages = structElement.getMetadataValues(SolrConstants.LANGUAGE);
    }

    /**
     *
     * @param metadataList list of metadata objects to populate
     * @param structElement structure element to read metadata values from
     * @param anchorStructElement parent anchor structure element, or null
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param length maximum length of individual metadata values
     * @param locale locale for translations
     * @throws IndexUnreachableException
     * @throws PresentationException
     */
    void populateMetadataList(List<Metadata> metadataList, StructElement structElement, StructElement anchorStructElement,
            Map<String, Set<String>> searchTerms, int length, Locale locale) throws IndexUnreachableException, PresentationException {
        if (metadataList == null) {
            throw new IllegalArgumentException("metadataList may not be null");
        }

        for (Metadata md : metadataList) {
            md.populate(structElement, anchorStructElement, String.valueOf(structElement.getLuceneId()), md.getSortFields(), searchTerms, length,
                    locale);
        }
    }

    /**
     * Looks up LIDO events and search hit metadata for the given record topstruct element. Applies search hit value highlighting, if search terms are
     * provided.
     *
     * @param topStructElement Top structure element of the LIDO record
     * @param searchTerms Map containing all generated search terms
     * @throws IndexUnreachableException
     */
    private void populateEvents(StructElement topStructElement, Map<String, Set<String>> searchTerms) throws IndexUnreachableException {
        if (topStructElement == null || !topStructElement.isLidoRecord()) {
            return;
        }
        logger.trace("populateEvents: {}, {}", topStructElement.getLabel(), searchTerms);

        this.events = topStructElement.generateEventElements(locale, true);
        if (this.events.isEmpty()) {
            return;
        }

        Collections.sort(this.events);

        // Value highlighting
        if (searchTerms == null) {
            return;
        }
        for (EventElement event : events) {
            for (Metadata md : event.getSearchHitMetadata()) {
                for (MetadataParameter param : md.getParams()) {
                    for (MetadataValue mdValue : md.getValues()) {
                        if (searchTerms.get(md.getLabel()) != null) {
                            mdValue.applyHighlightingToParamValue(md.getParams().indexOf(param), searchTerms.get(md.getLabel()));
                        } else if (searchTerms.get(SolrConstants.DEFAULT) != null) {
                            mdValue.applyHighlightingToParamValue(md.getParams().indexOf(param), searchTerms.get(SolrConstants.DEFAULT));
                        }
                    }
                }
            }
        }
    }

    /**
     * createMultiLanguageLabel.
     *
     * @param structElement structure element to generate the label from
     * @return the multilingual label derived from the structure element's metadata fields
     * @should return Mein Titel for given input
     */
    public IMetadataValue createMultiLanguageLabel(StructElement structElement) {
        MultiLanguageMetadataValue value = new MultiLanguageMetadataValue();
        List<Locale> usedLocales = Optional.ofNullable(ViewerResourceBundle.getAllLocales())
                .filter(l -> !l.isEmpty())
                .orElse(Collections.singletonList(Locale.ENGLISH));
        for (Locale loc : usedLocales) {
            // logger.trace("Used locale: {}", loc.getLanguage()); //NOSONAR Debug
            StringBuilder sbLabel = new StringBuilder(generateLabel(structElement, loc));
            String subtitle = structElement.getMetadataValueForLanguage(SolrConstants.SUBTITLE, loc.getLanguage());
            if (StringUtils.isNotEmpty(subtitle)) {
                sbLabel.append(" : ").append(subtitle);
            }
            value.setValue(sbLabel.toString(), loc);
        }

        return value;
    }

    /**
     *
     * @param structElement structure element to read sort field values from
     * @param sortFields If manual sorting was used, display the sorting fields
     * @param ignoreFields Fields to be skipped
     * @should add sort fields correctly
     * @should not add fields on ignore list
     * @should not add fields already in the list
     */
    void addSortFieldsToMetadata(StructElement structElement, List<StringPair> sortFields, Set<String> ignoreFields) {
        if (sortFields == null || sortFields.isEmpty()) {
            return;
        }

        for (StringPair sortField : sortFields) {
            // Skip fields that are in the ignore list
            if (ignoreFields != null && ignoreFields.contains(sortField.getOne())) {
                continue;
            }
            // Title is already in the header
            if ("SORT_TITLE".equals(sortField.getOne())) {
                continue;
            }
            // Skip fields that are already in the list
            boolean skip = false;

            for (Entry<String, List<Metadata>> entry : this.metadataListMap.entrySet()) {
                for (Metadata md : entry.getValue()) {
                    if (md.getLabel().equals(sortField.getOne().replace("SORT_", "MD_"))) {
                        skip = true;
                        break;
                    }
                }
                if (skip) {
                    continue;
                }
                // Look up the exact field name in the Solr doc and add its values that contain any of the terms for that field
                if (!skip && structElement.getMetadataFields().containsKey(sortField.getOne())) {
                    List<String> fieldValues = structElement.getMetadataFields().get(sortField.getOne());
                    for (String fieldValue : fieldValues) {
                        MetadataParameterType type;
                        switch (sortField.getOne()) {
                            case SolrConstants.DATECREATED:
                            case SolrConstants.DATEINDEXED:
                            case SolrConstants.DATEUPDATED:
                                type = MetadataParameterType.MILLISFIELD;
                                break;
                            default:
                                type = MetadataParameterType.FIELD;
                                break;
                        }

                        Metadata md = new Metadata(String.valueOf(structElement.getLuceneId()), sortField.getOne(), "",
                                new MetadataParameter().setType(type), fieldValue, locale);

                        entry.getValue().add(md);
                        foundMetadataList.add(md);
                    }
                }
            }
        }
    }

    /**
     * @param filename file name whose extension is used to determine the MIME type
     * @return Mime type for the given filename
     * @should return empty string for unknown file extensions
     */
    static String getMimeTypeFromExtension(String filename) {
        ImageFileFormat format = ImageFileFormat.getImageFileFormatFromFileExtension(filename);
        if (format != null) {
            return format.getMimeType();
        }

        return "";
    }

    /**
     *
     * @param se structure element to generate the label for
     * @param locale locale for translations
     * @return Generated label
     */
    private String generateLabel(StructElement se, Locale locale) {
        String ret = "";

        if (docType != null) {
            switch (docType) {
                case METADATA:
                    // Grouped metadata
                    if (metadataGroupType != null) {
                        switch (metadataGroupType) {
                            case PERSON:
                            case CORPORATION:
                            case LOCATION:
                            case SUBJECT:
                            case ORIGININFO:
                            case OTHER:
                                if (se.getMetadataValue("NORM_NAME") != null) {
                                    ret = se.getMetadataValue("NORM_NAME");
                                } else {
                                    ret = se.getMetadataValue("MD_VALUE");
                                }
                                if (ret == null) {
                                    ret = se.getMetadataValue(SolrConstants.LABEL);
                                }
                                break;
                            default:
                                ret = se.getMetadataValue(SolrConstants.LABEL);
                                break;
                        }
                    } else {
                        ret = se.getMetadataValue(SolrConstants.LABEL);
                    }
                    ret = ViewerResourceBundle.getTranslation(ret, locale);
                    break;
                case EVENT:
                    // Try to use the event name or type (optionally with dates), otherwise use LABEL
                    ret = se.getMetadataValue("MD_EVENTNAME");
                    if (StringUtils.isEmpty(ret)) {
                        ret = se.getMetadataValue(SolrConstants.EVENTTYPE);
                    }
                    if (StringUtils.isNotEmpty(ret)) {
                        String eventDate = se.getMetadataValue(SolrConstants.EVENTDATE);
                        String eventDateStart = se.getMetadataValue(SolrConstants.EVENTDATESTART);
                        String eventDateEnd = se.getMetadataValue(SolrConstants.EVENTDATESTART);
                        if (StringUtils.isNotEmpty(eventDateStart) && StringUtils.isNotEmpty(eventDateEnd) && !eventDateStart.equals(eventDateEnd)) {
                            ret += " (" + eventDateStart + " - " + eventDateEnd + ")";
                        } else if (StringUtils.isNotEmpty(eventDate)) {
                            ret += " (" + eventDate + ")";
                        }
                    } else {
                        ret = se.getMetadataValue(SolrConstants.LABEL);
                    }
                    ret = ViewerResourceBundle.getTranslation(ret, locale);
                    break;
                case UGC:
                    // User-generated content
                    ret = DisplayUserGeneratedContent.generateUgcLabel(se);
                    ret = ViewerResourceBundle.getTranslation(ret, locale);
                    break;
                default:
                    ret = generateDefaultLabel(se, locale);
                    break;
            }
        } else {
            logger.warn("{} field seems to be missing on Solr document {}", SolrConstants.DOCTYPE, se.getLuceneId());
            ret = generateDefaultLabel(se, locale);
        }

        if (ret == null) {
            ret = "";
            logger.error("Index document {}, has no LABEL, MD_TITLE or DOCSTRUCT fields. Perhaps there is no connection to the owner doc?",
                    se.getLuceneId());
        }

        return ret;
    }

    /**
     *
     * @param se structure element to generate the label for
     * @param locale locale for translations
     * @return Generated label
     * @should translate docstruct label
     */
    static String generateDefaultLabel(StructElement se, Locale locale) {
        String ret = null;
        if (locale != null) {
            // Prefer localized title
            String englishTitle = null;
            String germanTitle = null;
            String anyTitle = null;
            for (String key : se.getMetadataFields().keySet()) {
                if (key.equals(SolrConstants.TITLE + SolrConstants.MIDFIX_LANG + locale.getLanguage().toUpperCase())) {
                    ret = se.getMetadataValue(key);
                    break;
                } else if (key.equals(SolrConstants.TITLE + SolrConstants.MIDFIX_LANG + "DE")) {
                    germanTitle = se.getMetadataValue(key);
                } else if (key.equals(SolrConstants.TITLE + SolrConstants.MIDFIX_LANG + "EN")) {
                    englishTitle = se.getMetadataValue(key);
                } else if (key.matches(SolrConstants.TITLE + SolrConstants.MIDFIX_LANG + "[A-Z][A-Z]")) {
                    anyTitle = se.getMetadataValue(key);
                }
            }
            if (StringUtils.isBlank(ret)) {
                if (StringUtils.isNotBlank(englishTitle)) {
                    ret = englishTitle;
                } else if (StringUtils.isNotBlank(germanTitle)) {
                    ret = germanTitle;
                } else {
                    ret = anyTitle;
                }
            }
        }
        // Fallback to LABEL or TITLE
        if (StringUtils.isEmpty(ret)) {
            ret = se.getMetadataValue(SolrConstants.LABEL);
            if (StringUtils.isEmpty(ret)) {
                ret = se.getMetadataValue(SolrConstants.TITLE);
            }
            // Fallback to DOCSTRCT
            if (StringUtils.isEmpty(ret)) {
                ret = ViewerResourceBundle.getTranslation(se.getDocStructType(), locale);
                // Fallback to DOCTYPE
                if (StringUtils.isEmpty(ret)) {
                    ret = ViewerResourceBundle.getTranslation("doctype_" + se.getMetadataValue(SolrConstants.DOCTYPE), locale);
                }
            }
        }

        return ret;

    }

    /**
     * Getter for the field <code>label</code>.
     *
     * @return the translated label for the current locale, falling back to the default value or an empty string
     */
    public String getLabel() {
        return label.getValue(BeanUtils.getLocale()).orElse(label.getValue().orElse(""));
    }

    /**
     * Getter for the field <code>label</code>.
     *
     * @param locale locale used to select the translated label
     * @return the display label for this search result in the given locale
     */
    public String getLabel(Locale locale) {
        return label.getValue(locale).orElse("");
    }

    /**
     * getLabelAsMetadataValue.
     *
     * @return the multilingual label of this browse element
     */
    public IMetadataValue getLabelAsMetadataValue() {
        return label;
    }

    /**
     * Getter for the field <code>labelShort</code>.
     *
     * @return the abbreviated label for the current locale, falling back to the default value or an empty string
     */
    public String getLabelShort() {
        return labelShort.getValue(BeanUtils.getLocale()).orElse(labelShort.getValue().orElse(""));
    }

    /**
     * Setter for the field <code>labelShort</code>.
     *
     * @param labelShort the abbreviated label value to display in compact search result views
     */
    public void setLabelShort(IMetadataValue labelShort) {
        this.labelShort = labelShort;
    }

    /**
     * Getter for the field <code>docStructType</code>.
     *
     * @return the document structure type identifier (e.g. "monograph", "chapter") for this browse element
     */
    public String getDocStructType() {
        return docStructType;
    }

    /**
     * Getter for the field <code>iddoc</code>.
     *
     * @return the internal Solr document ID for this browse element
     */
    public String getIddoc() {
        return iddoc;
    }

    /**
     * Getter for the field <code>thumbnailUrl</code>.
     *
     * @return the URL of the thumbnail image for this browse element
     */
    public String getThumbnailUrl() {
        //        logger.trace("thumbnailUrl {}", thumbnailUrl); //NOSONAR Debug
        return thumbnailUrl;
    }

    /**
     * Called from HTML.
     *
     * @param width desired thumbnail width in pixels
     * @param height desired thumbnail height in pixels
     * @return the thumbnail URL for this search result scaled to the given dimensions
     */
    public String getThumbnailUrl(String width, String height) {
        synchronized (this) {
            String thumbUrl = getThumbnailUrl();
            return new IIIFUrlHandler().getModifiedIIIFFUrl(thumbUrl, null,
                    new Scale.ScaleToBox(Integer.parseInt(width), Integer.parseInt(height)), null, null, null);
        }
    }

    @Override
    public String getAccessDeniedThumbnailUrl(Locale locale) {
        logger.trace("getAccessDeniedThumbnailUrl: locale: {}, PI: {}", locale, pi);
        if (accessPermissionThumbnail != null && accessPermissionThumbnail.getAccessDeniedPlaceholderInfo() != null) {
            AccessDeniedInfoConfig placeholderInfo = accessPermissionThumbnail.getAccessDeniedPlaceholderInfo().get(locale.getLanguage());
            if (placeholderInfo != null && StringUtils.isNotEmpty(placeholderInfo.getImageUri())) {
                logger.trace("returning custom image: {}", placeholderInfo.getImageUri());
                return placeholderInfo.getImageUri();
            }
        }

        return null;
    }

    /**
     * Getter for the field <code>imageNo</code>.
     *
     * @return a int.
     */
    public int getImageNo() {
        return imageNo;
    }

    public void setImageNo(int imageNo) {
        this.imageNo = imageNo;
    }

    /**
     * Getter for the field <code>structElements</code>.
     *
     * @return the list of structure element stubs from the record hierarchy (outermost first)
     */
    public List<StructElementStub> getStructElements() {
        return structElements;
    }

    /**
     * Returns the lowest <code>StructElementStub</code> in the list.
     *
     * @return last StructElementStub in the list
     */
    public StructElementStub getBottomStructElement() {
        if (structElements.isEmpty()) {
            return null;
        }

        return structElements.get(structElements.size() - 1);
    }

    /**
     * Returns the URL for the configured default citation link (default="true" in config), or null if:
     * <ul>
     * <li>no citation link is marked as default</li>
     * <li>the default link is not at record level</li>
     * <li>the required Solr field has no value for this record</li>
     * </ul>
     * Result is cached after the first call.
     *
     * @return resolved citation link URL, or null
     */
    public String getDefaultCitationLinkUrl() {
        if (!defaultCitationLinkUrlResolved) {
            defaultCitationLinkUrlResolved = true;
            defaultCitationLinkUrl = resolveDefaultCitationLinkUrl();
        }
        return defaultCitationLinkUrl;
    }

    private String resolveDefaultCitationLinkUrl() {
        CitationLink defaultLink = DataManager.getInstance()
                .getConfiguration()
                .getSidebarWidgetCitationCitationLinks()
                .stream()
                .filter(CitationLink::isDefaultLink)
                .findFirst()
                .orElse(null);
        if (defaultLink == null || !CitationLinkLevel.RECORD.equals(defaultLink.getLevel())) {
            return null;
        }

        if (CitationLinkType.INTERNAL.equals(defaultLink.getType())) {
            NavigationHelper nh = BeanUtils.getNavigationHelper();
            if (nh == null) {
                return null;
            }
            return nh.getApplicationUrl() + this.url;
        }

        // URL type — resolve field value from Solr document
        if (StringUtils.isBlank(defaultLink.getField())) {
            return null;
        }
        StructElementStub element = getBottomStructElement();
        if (element == null) {
            return null;
        }
        String value = element.getMetadataValue(defaultLink.getField());
        if (StringUtils.isBlank(value)) {
            return null;
        }
        String pattern = StringUtils.isNotBlank(defaultLink.getPattern()) ? defaultLink.getPattern() : "{value}";
        return pattern.replace("{value}", value);
    }

    public List<EventElement> getEvents() {
        return events;
    }

    /**
     * Setter for the field <code>fulltext</code>.
     *
     * @param fulltext the full-text content associated with this browse element
     */
    public void setFulltext(String fulltext) {
        this.fulltext = fulltext;
    }

    /**
     * Getter for the field <code>fulltext</code>.
     *
     * @return the full-text content associated with this browse element
     */
    public String getFulltext() {
        return fulltext;
    }

    /**
     * Returns a relevant full-text fragment for displaying in the search hit box, sanitized to the snippet profile (only {@code <mark class="…">}
     * survives, all other tags and attributes are stripped).
     *
     * @return Full-text fragment sans any line breaks; only Solr-highlight markup is preserved
     * @should remove any line breaks
     * @should remove any JS
     * @should preserve mark highlight tag and strip event handler attributes
     */
    public String getFulltextForHtml() {
        if (fulltextForHtml == null) {
            if (fulltext != null) {
                fulltextForHtml = HtmlSanitizer.cleanFulltextSnippet(fulltext).replace("\n", " ");
            } else {
                fulltextForHtml = "";
            }
        }

        return fulltextForHtml;
    }

    /**
     * Getter for the field <code>volumeNo</code>.
     *
     * @return the volume number string for this browse element
     */
    public String getVolumeNo() {
        return volumeNo;
    }

    /**
     * Setter for the field <code>volumeNo</code>.
     *
     * @param volumeNo the volume number string for this browse element
     */
    public void setVolumeNo(String volumeNo) {
        this.volumeNo = volumeNo;
    }

    /**
     * Checks whether the search hit should identify itself as a group document when being displayed.
     * 
     * @return true if group and not newspaper; false otherwise
     */
    public boolean isDisplayGroupStatus() {
        return isGroup() && !"newspaper".equalsIgnoreCase(getDocStructType());
    }

    /**
     *
     * @return true if doctype is GROUP; false otherwise
     */
    public boolean isGroup() {
        return DocType.GROUP.equals(docType);
    }

    /**
     * 
     * @return true if doctype is ARCHIVE; false otherwise
     */
    public boolean isArchive() {
        return DocType.ARCHIVE.equals(docType);
    }

    public boolean isCmsPage() {
        return cmsPage;
    }

    public void setCmsPage(boolean cmsPage) {
        this.cmsPage = cmsPage;
    }

    public boolean isWork() {
        return work;
    }

    public void setWork(boolean work) {
        this.work = work;
    }

    /**
     * isAnchor.
     *
     * @return true if this element represents an anchor document, false otherwise
     */
    public boolean isAnchor() {
        return anchor;
    }

    /**
     * Setter for the field <code>anchor</code>.
     *
     * @param anchor true if this element represents an anchor document; false otherwise
     */
    public void setAnchor(boolean anchor) {
        this.anchor = anchor;
    }

    /**
     * isHasImages.
     *
     * @return true if this element has associated image content, false otherwise
     */
    public boolean isHasImages() {
        return hasImages;
    }

    /**
     * Setter for the field <code>hasImages</code>.
     *
     * @param hasImages true if this element has associated image content; false otherwise
     */
    public void setHasImages(boolean hasImages) {
        this.hasImages = hasImages;
    }

    public boolean isHasTeiFiles() {
        return hasTeiFiles;
    }

    public void setHasTeiFiles(boolean hasTeiFiles) {
        this.hasTeiFiles = hasTeiFiles;
    }

    /**
     * 
     * @return true if either criterion for thumbnail display is fulfilled; false otherwise
     */
    public boolean isShowThumbnail() {
        return StringUtils.isNotBlank(thumbnailUrl) || hasImages || hasMedia || isAnchor() || isGroup() || cmsPage || hasMeiFile;
    }

    /**
     * Returns the number of volumes contained in this anchor record. The value is computed live (a Solr count of the anchor's volumes) rather than
     * read from the stored NUMVOLUMES field, so the figure shown in search hits is current even if the anchor has not yet been re-indexed after a
     * volume was added or removed. The result is cached per BrowseElement instance. Non-anchor elements always return 0.
     *
     * @return the number of volumes contained in this anchor record
     */
    public long getNumVolumes() {
        if (anchor && !numVolumesComputed) {
            numVolumes = countVolumes();
            numVolumesComputed = true;
        }
        return numVolumes;
    }

    /**
     * Counts the currently indexed volumes of this anchor (ISWORK records linked to it via the stable PI_PARENT).
     *
     * @return the live volume count, or the previously known value if the count query fails
     */
    private long countVolumes() {
        try {
            return SearchHelper.getVolumeCount(pi);
        } catch (IndexUnreachableException | PresentationException e) {
            logger.warn("Could not count volumes for anchor '{}': {}", pi, e.getMessage());
            return numVolumes;
        }
    }

    /**
     * Setter for the field <code>pi</code>.
     *
     * @param pi the persistent identifier of the record associated with this browse element
     */
    public void setPi(String pi) {
        this.pi = pi;
    }

    /**
     * Getter for the field <code>pi</code>.
     *
     * @return the persistent identifier of the record associated with this browse element
     */
    public String getPi() {
        return pi;
    }

    /**
     * Returns the search hint URL (without the application root!).
     *
     * @return the relative URL for this browse element's detail page
     */
    public String getUrl() {
        return url;
    }

    /**
     * Getter for the field <code>sidebarPrevUrl</code>.
     *
     * @return the URL for navigating to the previous search hit in the sidebar
     */
    public String getSidebarPrevUrl() {
        return sidebarPrevUrl;
    }

    /**
     * Getter for the field <code>sidebarNextUrl</code>.
     *
     * @return the URL for navigating to the next search hit in the sidebar
     */
    public String getSidebarNextUrl() {
        return sidebarNextUrl;
    }

    /**
     *
     * @return Generated URL
     */
    private String generateUrl() {
        return DataManager.getInstance().getUrlBuilder().generateURL(this);
    }

    /**
     * Important: hits have to have 4 Pretty parameters (e.g. /image/nextHit/PPN123/1/LOG_0001/)
     *
     * @param type navigation type token used in the URL (e.g. "prevHit", "nextHit")
     * @return Generated URL
     */
    private String generateSidebarUrl(String type) {
        PageType configuredPageType = PageType.getPageTypeForDocStructType(docStructType);

        StringBuilder sb = new StringBuilder();
        if (anchor) {
            if (navigationHelper != null && PageType.viewMetadata.getName().equals(navigationHelper.getCurrentView())) {
                // Use the preferred view, if set and allowed for multivolumes
                String view = StringUtils.isNotEmpty(navigationHelper.getPreferredView()) ? navigationHelper.getPreferredView()
                        : PageType.viewToc.getName();
                if (!view.equals(PageType.viewToc.getName()) && !view.equals(PageType.viewMetadata.getName())) {
                    view = PageType.viewToc.getName();
                }
                sb.append(BeanUtils.getServletPathWithHostAsUrlFromJsfContext())
                        .append('/')
                        .append(view)
                        .append('/')
                        .append(type)
                        .append('/')
                        .append(pi)
                        .append('/')
                        .append(imageNo)
                        .append('/')
                        .append(StringUtils.isNotEmpty(logId) ? logId : '-')
                        .append('/');
            } else {
                sb.append(BeanUtils.getServletPathWithHostAsUrlFromJsfContext())
                        .append('/')
                        .append(PageType.viewToc.getName())
                        .append('/')
                        .append(type)
                        .append('/')
                        .append(pi)
                        .append('/')
                        .append(imageNo)
                        .append('/')
                        .append(StringUtils.isNotEmpty(logId) ? logId : '-')
                        .append('/');
            }
        } else if (navigationHelper != null && StringUtils.isNotEmpty(navigationHelper.getPreferredView())) {
            // Use the preferred view, if set
            sb.append(BeanUtils.getServletPathWithHostAsUrlFromJsfContext())
                    .append('/')
                    .append(navigationHelper.getPreferredView())
                    .append('/')
                    .append(type)
                    .append('/')
                    .append(pi)
                    .append('/')
                    .append(imageNo)
                    .append('/')
                    .append(StringUtils.isNotEmpty(logId) ? logId : '-')
                    .append('/');
        } else if (configuredPageType != null) {
            // logger.trace("Found configured page type: {}", configuredPageType.getName()); //NOSONAR Debug
            sb.append(BeanUtils.getServletPathWithHostAsUrlFromJsfContext())
                    .append('/')
                    .append(configuredPageType.getName())
                    .append('/')
                    .append(type)
                    .append('/')
                    .append(pi)
                    .append('/')
                    .append(imageNo)
                    .append('/')
                    .append(StringUtils.isNotEmpty(logId) ? logId : '-')
                    .append('/');
        } else if (hasImages || hasMedia) {
            // Regular image view
            sb.append(BeanUtils.getServletPathWithHostAsUrlFromJsfContext())
                    .append('/')
                    .append(PageType.viewObject.getName())
                    .append('/')
                    .append(type)
                    .append('/')
                    .append(pi)
                    .append('/')
                    .append(imageNo)
                    .append('/')
                    .append(StringUtils.isNotEmpty(logId) ? logId : '-')
                    .append('/');
        } else {
            // Metadata view for elements without a thumbnail
            sb.append(BeanUtils.getServletPathWithHostAsUrlFromJsfContext())
                    .append('/')
                    .append(PageType.viewMetadata.getName())
                    .append('/')
                    .append(type)
                    .append('/')
                    .append(pi)
                    .append('/')
                    .append(imageNo)
                    .append('/')
                    .append(StringUtils.isNotEmpty(logId) ? logId : '-')
                    .append('/');
        }

        return sb.toString();
    }

    public String getRisExport() {
        return risExport;
    }

    /**
     * 
     * @return List of field names in the metadata list
     */
    public Set<String> getMetadataFieldNames() {
        Set<String> ret = new HashSet<>(getMetadataList().size());
        for (Metadata md : getMetadataList()) {
            ret.add(md.getLabel());
        }

        return ret;
    }

    /**
     * Getter for the field <code>metadataList</code>.
     *
     * @return a list of metadata entries configured for the search hit display
     */
    public List<Metadata> getMetadataList() {
        return metadataListMap.get(Configuration.METADATA_LIST_TYPE_SEARCH_HIT);
    }

    public List<String> getMetadataValues(String field) {
        return getMetadataListForLocale(field, BeanUtils.getLocale()).stream()
                .flatMap(md -> md.getValues().stream())
                .map(MetadataValue::getCombinedValue)
                .toList();
    }

    public String getFirstMetadataValue(String field) {
        return getMetadataListForLocale(field, BeanUtils.getLocale()).stream()
                .flatMap(md -> md.getValues().stream())
                .findFirst()
                .map(MetadataValue::getCombinedValue)
                .orElse("");
    }

    /**
     *
     * @param field metadata field name to filter by
     * @param locale locale for language-specific filtering
     * @return List<Metadata>
     */
    public List<Metadata> getMetadataListForLocale(String field, Locale locale) {
        return Metadata.filterMetadata(this.metadataListMap.get(Configuration.METADATA_LIST_TYPE_SEARCH_HIT),
                locale != null ? locale.getLanguage() : null, field);
    }

    /**
     *
     * @param field Requested field name
     * @param locale Requested locale
     * @param metadataListType key of the metadata list to query (e.g. search hit or secondary)
     * @return List<Metadata>
     */
    public List<Metadata> getMetadataListForLocale(String field, Locale locale, String metadataListType) {
        return Metadata.filterMetadata(this.metadataListMap.get(metadataListType), locale != null ? locale.getLanguage() : null, field);
    }

    /**
     * getMetadataListForLocale.
     *
     * @param locale locale used to filter language-specific metadata
     * @return a list of metadata entries for the search hit display filtered to the given locale
     */
    public List<Metadata> getMetadataListForLocale(Locale locale) {
        return getMetadataListForLocale(locale, Configuration.METADATA_LIST_TYPE_SEARCH_HIT);
    }

    /**
     *
     * @param locale locale for language-specific filtering
     * @param metadataListType key of the metadata list to query (e.g. search hit or secondary)
     * @return List<Metadata>
     */
    public List<Metadata> getMetadataListForLocale(Locale locale, String metadataListType) {
        return Metadata.filterMetadata(this.metadataListMap.get(metadataListType), locale != null ? locale.getLanguage() : null, null);
    }

    /**
     * getMetadataListForCurrentLocale.
     *
     * @return a list of metadata entries for the search hit display filtered to the current request locale
     */
    public List<Metadata> getMetadataListForCurrentLocale() {
        return getMetadataListForLocale(BeanUtils.getLocale());
    }

    /**
     * Returns the non-blank search hit metadata that are displayed in the icon line below the regular search hit metadata list.
     *
     * @return non-blank search hit metadata with a configured icon, filtered to the current request locale
     * @see Metadata#isShowInIconLine()
     */
    public List<Metadata> getIconMetadataListForCurrentLocale() {
        return getIconMetadataListForLocale(BeanUtils.getLocale());
    }

    /**
     * Returns the non-blank search hit metadata that are displayed in the icon line below the regular search hit metadata list.
     *
     * @param locale locale used to filter language-specific metadata
     * @return non-blank search hit metadata with a configured icon, filtered to the given locale
     * @see Metadata#isShowInIconLine()
     * @should return only non blank icon line metadata
     */
    public List<Metadata> getIconMetadataListForLocale(Locale locale) {
        return Metadata.filterIconLineMetadata(getMetadataListForLocale(locale));
    }

    /**
     * 
     * @return First metadata list in metadataListMap that's not the default search metadata list configuration; empty list if not found
     */
    public List<Metadata> getSecondaryMetadataListForCurrentLocale() {
        if (this.metadataListMap.size() > 1) {
            for (Entry<String, List<Metadata>> entry : this.metadataListMap.entrySet()) {
                if (!Configuration.METADATA_LIST_TYPE_SEARCH_HIT.equals(entry.getKey())) {
                    return entry.getValue();
                }
            }
        }

        return Collections.emptyList();
    }

    public Set<String> getExistingMetadataFields() {
        return existingMetadataFields;
    }

    /**
     * Getter for the field <code>metadataGroupType</code>.
     *
     * @return the metadata group type classifying the kind of grouped metadata this element represents
     */
    public MetadataGroupType getMetadataGroupType() {
        return metadataGroupType;
    }

    /**
     * Getter for the field <code>metadataList</code>.
     *
     * @param metadataLabel label key to filter metadata entries by
     * @return a list of metadata entries from the search hit list whose label matches the given key
     */
    public List<Metadata> getMetadataList(String metadataLabel) {
        List<Metadata> list = new ArrayList<>();
        for (Metadata metadata : getMetadataList()) {
            if (metadata.getLabel().equals(metadataLabel)) {
                list.add(metadata);
            }
        }
        return list;
    }

    /**
     * Getter for the field <code>foundMetadataList</code>.
     *
     * @return the list of metadata entries that matched the search query
     */
    public List<Metadata> getFoundMetadataList() {
        return foundMetadataList;
    }

    /**
     * Getter for the field <code>dataRepository</code>.
     *
     * @return the name of the data repository storing the content files for this record
     */
    public String getDataRepository() {
        return dataRepository;
    }

    public AccessPermission getAccessPermissionThumbnail() {
        return accessPermissionThumbnail;
    }

    public void setAccessPermissionThumbnail(AccessPermission accessPermissionThumbnail) {
        this.accessPermissionThumbnail = accessPermissionThumbnail;
    }

    public boolean isDownloadPdfAllowed() {
        if (downloadPdfAllowed == null) {
            if (anchor || DocType.GROUP.equals(docType)) {
                downloadPdfAllowed = false;
                return downloadPdfAllowed;
            }
            HttpServletRequest request = BeanUtils.getRequest();
            if (request == null) {
                downloadPdfAllowed = false;
                return downloadPdfAllowed;
            }
            try {
                // The record PDF contains all pages, which can be more restricted than the record itself
                downloadPdfAllowed = AccessConditionUtils
                        .checkAccessPermissionByIdentifierAndLogId(pi, null, IPrivilegeHolder.PRIV_DOWNLOAD_PDF, request)
                        .isGranted()
                        && AccessConditionUtils.isAllPagesGrantedForPdf(pi, null, request);
            } catch (IndexUnreachableException | DAOException | RecordNotFoundException e) {
                logger.error(e.getMessage());
                downloadPdfAllowed = false;
            }
        }
        return downloadPdfAllowed;
    }

    public boolean isHasPrerenderedPagePdfs() {
        if (hasPrerenderedPagePdfs == null) {
            try {
                Path pdfFolder = new ProcessDataResolver().getDataFolders(pi, "pdf").get("pdf");
                hasPrerenderedPagePdfs = pdfFolder != null && Files.exists(pdfFolder) && !FileTools.isFolderEmpty(pdfFolder);
            } catch (IndexUnreachableException | PresentationException | IOException e) {
                logger.error(e.getMessage());
                hasPrerenderedPagePdfs = false;
            }
        }
        return hasPrerenderedPagePdfs;
    }

    public String getPdfDownloadLink() {
        ImageDeliveryBean imageDelivery = BeanUtils.getImageDeliveryBean();
        if (imageDelivery == null) {
            return "";
        }
        return imageDelivery.getPdf().getPdfUrl(pi, Optional.empty(), Optional.empty());
    }

    /**
     * Returns the pdf download link of the small variant; the pdf source is taken from the configuration, so it equals
     * {@link #getPdfDownloadLink()}.
     *
     * @return the pdf download link
     */
    public String getPdfDownloadLinkSmall() {
        return getPdfDownloadLink();
    }

    /**
     * Returns the pdf download link of the full variant; the pdf source is taken from the configuration, so it equals
     * {@link #getPdfDownloadLink()}.
     *
     * @return the pdf download link
     */
    public String getPdfDownloadLinkFull() {
        return getPdfDownloadLink();
    }

    private void initCitationString(StructElement topStructElement, CitationProcessorWrapper wrapper) {
        citationStringPlain = "";
        Configuration config = DataManager.getInstance().getConfiguration();
        if (!config.isDisplaySidebarWidgetCitationCitationRecommendation()) {
            return;
        }
        if (topStructElement == null) {
            return;
        }
        List<String> availableStyles = config.getSidebarWidgetCitationCitationRecommendationStyles();
        if (availableStyles.isEmpty()) {
            return;
        }
        try {
            CSL processor = wrapper.getCitationProcessor(availableStyles.get(0));
            Metadata md = config.getSidebarWidgetCitationCitationRecommendationSource();
            if (md == null) {
                return;
            }
            md.populate(topStructElement, String.valueOf(topStructElement.getLuceneId()), null, locale);
            for (MetadataValue val : md.getValues()) {
                if (!val.getCitationValues().isEmpty()) {
                    Citation citation = new Citation(pi, processor, wrapper.getCitationItemDataProvider(),
                            CitationTools.getCSLTypeForDocstrct(topStructElement.getDocStructType(),
                                    topStructElement.getDocStructType()),
                            val.getCitationValues());
                    citationStringPlain = citation.getCitationString("text");
                    return;
                }
            }
        } catch (IOException | IndexUnreachableException | PresentationException | DateTimeException e) {
            logger.error("Failed to generate citation string for {}: {}", pi, e.getMessage());
        }
    }

    public String getCitationStringPlain() {
        return citationStringPlain != null ? citationStringPlain : "";
    }

    /**
     * Returns the ContextObject value for a COinS element using the docstruct hierarchy for this search hit.
     *
     * @return the COinS context object string for embedding bibliographic metadata in a &lt;span&gt; element
     */
    public String getContextObject() {
        if (contextObject == null && !structElements.isEmpty()) {
            StructElementStub topStruct = structElements.get(structElements.size() - 1);
            if (topStruct.isAnchor() && structElements.size() > 1) {
                topStruct = structElements.get(structElements.size() - 2);
            }
            try {
                contextObject = structElements.get(0).generateContextObject(getUrl(), topStruct);
            } catch (PresentationException e) {
                logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
            }
        }

        return contextObject;
    }

    /**
     * Getter for the field <code>recordLanguages</code>.
     *
     * @return the list of language codes in which the record content is available
     */
    public List<String> getRecordLanguages() {
        return recordLanguages;
    }

    /**
     * Setter for the field <code>hasMedia</code>.
     *
     * @param hasMedia true if this element has associated non-image media content; false otherwise
     */
    public void setHasMedia(boolean hasMedia) {
        this.hasMedia = hasMedia;
    }

    /**
     * isHasMedia.
     *
     * @return true if this element has associated non-image media content, false otherwise
     */
    public boolean isHasMedia() {
        return hasMedia;
    }

    /**
     * Getter for the field <code>originalFieldName</code>.
     *
     * @return the original Solr field name from which this browse element's label was derived
     */
    public String getOriginalFieldName() {
        return originalFieldName;
    }

    /**
     * determinePageType.
     *
     * @return the PageType appropriate for this browse element based on its document structure and MIME type
     * @should return metadata page type for pdf mime type without images
     * @should return object page type for pdf mime type with images
     * @should return object page type for audio mime type
     * @should return object page type for video mime type
     * @should return metadata for pdf without images
     * @should return object for pdf with images
     * @should return object for audio
     * @should return object for video
     */
    public PageType determinePageType() {
        return PageType.determinePageType(docStructType, mimeType, anchor || DocType.GROUP.equals(docType), hasImages || hasMedia, false);
    }

    /**
     * Getter for the field <code>logId</code>.
     *
     * @return the logical structure element ID (LOG_ID) of the record associated with this browse element
     */
    public String getLogId() {
        return logId;
    }

    public void setLogId(String logId) {
        this.logId = logId;
    }

    /**
     * Getter for the field <code>docType</code>.
     *
     * @return the document type of this browse element (e.g. DOCSTRCT, UGC, CMS)
     */
    public DocType getDocType() {
        return docType;
    }

    public void setThumbnailUrl(String thumbnailUrl) {
        this.thumbnailUrl = thumbnailUrl;
    }

}