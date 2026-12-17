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

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_ALTO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_ALTO;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_FILES_PLAINTEXT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PLAINTEXT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map.Entry;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.iiif.IIIFUrlResolver;
import de.intranda.api.iiif.image.ImageInformation;
import de.intranda.api.iiif.presentation.IPresentationModelElement;
import de.intranda.api.iiif.presentation.content.ImageContent;
import de.intranda.api.iiif.presentation.content.LinkingContent;
import de.intranda.api.iiif.presentation.enums.Format;
import de.intranda.api.iiif.presentation.enums.ViewingHint;
import de.intranda.api.iiif.presentation.v2.AbstractPresentationModelElement2;
import de.intranda.api.iiif.presentation.v2.Collection2;
import de.intranda.api.iiif.presentation.v2.Manifest2;
import de.intranda.api.iiif.search.AutoSuggestService;
import de.intranda.api.iiif.search.SearchService;
import de.intranda.api.services.Service;
import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.SimpleMetadataValue;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageType.Colortype;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.RegionRequest;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Rotation;
import de.unigoettingen.sub.commons.contentlib.imagelib.transform.Scale;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.v2.auth.AuthorizationFlowTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.controller.model.ManifestLinkConfiguration;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.ImageDeliveryBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.iiif.presentation.v2.builder.LinkingProperty.LinkingTarget;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessDeniedInfoConfig;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.variables.VariableReplacer;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.PhysicalElement;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Builds IIIF Presentation API v2 Manifest resources from Solr index data and content files.
 *
 * @author Florian Alpers
 */
public class ManifestBuilder extends AbstractBuilder {

    private static final Logger logger = LogManager.getLogger(ManifestBuilder.class);
    protected ImageDeliveryBean imageDelivery = BeanUtils.getImageDeliveryBean();
    private BuildMode buildMode = BuildMode.IIIF;

    /**
     * Creates a new ManifestBuilder instance.
     *
     * @param apiUrlManager API URL manager for building IIIF resource URIs
     */
    public ManifestBuilder(AbstractApiUrlManager apiUrlManager) {
        super(apiUrlManager);
    }

    /**
     * generateManifest.
     *
     * @param ele top-level structure element of the record
     * @param pagesToInclude list of physical page orders to include; empty means all pages
     * @return the generated IIIF Manifest or Collection for the given structure element
     * @throws java.net.URISyntaxException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should build non-blank manifest json
     */
    public AbstractPresentationModelElement2 generateManifest(StructElement ele, List<Integer> pagesToInclude)
            throws URISyntaxException, PresentationException, IndexUnreachableException, ViewerConfigurationException, DAOException {
        final AbstractPresentationModelElement2 manifest;

        if (ele.isAnchor()) {
            manifest = new Collection2(getManifestURI(ele.getPi()), ele.getPi());
            manifest.addViewingHint(ViewingHint.multipart);

            StructElement firstVolume = ele.getFirstVolume(new ArrayList<>(ThumbnailHandler.REQUIRED_SOLR_FIELDS));
            if (firstVolume != null) {
                String thumbnailPi = firstVolume.getPi();
                logger.trace("Using first volume for thumbnail: {}", thumbnailPi);
                String thumbPageNo = firstVolume.getMetadataValue(SolrConstants.THUMBPAGENO);
                PhysicalElement pe = ThumbnailHandler.getPage(thumbnailPi, StringUtils.isNotBlank(thumbPageNo) ? Integer.parseInt(thumbPageNo) : 1);
                if (pe != null) {
                    AccessPermission accessPermission = pe.getAccessPermission(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);
                    if (accessPermission != null && accessPermission.getAccessDeniedPlaceholderInfo() != null) {
                        for (Entry<String, AccessDeniedInfoConfig> entry : accessPermission.getAccessDeniedPlaceholderInfo().entrySet()) {
                            manifest.getAccessDeniedThumbnailUris().put(entry.getKey(), entry.getValue().getImageUri());
                        }
                    }
                }
            }
        } else {
            ele.setImageNumber(1);
            manifest = new Manifest2(getManifestURI(ele.getPi()));
            SearchService search = new SearchService(getSearchServiceURI(ele.getPi()));
            AutoSuggestService autoComplete = new AutoSuggestService(getAutoCompleteServiceURI(ele.getPi()));
            search.addService(autoComplete);
            manifest.addService(search);

            List<String> accessConditions = ele.getMetadataFields().get(SolrConstants.ACCESSCONDITION);
            if (accessConditions != null && accessConditions.isEmpty()
                    && !(accessConditions.size() == 1 && SolrConstants.OPEN_ACCESS_VALUE.equals(accessConditions.get(0)))) {
                String fileName = ele.getFirstPageFieldValue(SolrConstants.THUMBNAIL);
                AccessPermission accessPermission =
                        AccessConditionUtils.getAccessPermission(ele.getPi(), fileName, IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);
                if (accessPermission != null && accessPermission.getAccessDeniedPlaceholderInfo() != null) {
                    for (Entry<String, AccessDeniedInfoConfig> entry : accessPermission.getAccessDeniedPlaceholderInfo().entrySet()) {
                        manifest.getAccessDeniedThumbnailUris().put(entry.getKey(), entry.getValue().getImageUri());
                    }
                }
            }
        }

        List<PhysicalElement> pages = pagesToInclude.stream().map(pageNo -> getPhysicalElement(pageNo, ele)).toList();
        populate(ele, manifest, pages);

        return manifest;
    }

    private static PhysicalElement getPhysicalElement(Integer pageNo, StructElement struct) {
        if (pageNo != null && struct != null) {
            try {
                return IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getPage(struct, pageNo);
            } catch (IndexUnreachableException | PresentationException | DAOException e) {
                logger.error("error loading page no {} in {}: {}", pageNo, struct.getPi(), e.toString());
                return null;
            }
        }
        return null;
    }

    /**
     * populate.
     *
     * @param ele structure element providing metadata and hierarchy
     * @param manifest IIIF presentation element to populate with data
     * @param pages resolved physical pages used for thumbnail and rendering links
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public void populate(StructElement ele, final AbstractPresentationModelElement2 manifest, List<PhysicalElement> pages)
            throws ViewerConfigurationException, IndexUnreachableException, DAOException, PresentationException {
        VariableReplacer vr = new VariableReplacer(ele);
        this.getAttributions().stream().map(vr::replace).forEach(manifest::addAttribution);
        IMetadataValue label = getLabel(ele).orElse(new SimpleMetadataValue(ele.getLabel()));
        manifest.setLabel(label);
        getDescription(ele).ifPresent(manifest::setDescription);

        addMetadata(manifest, ele);

        addThumbnail(ele, manifest, pages.stream().findFirst());

        addLogo(ele, manifest);
        addLicences(ele, manifest);
        addNavDate(ele, manifest);
        addSeeAlsos(manifest, ele);
        if (pages.isEmpty()) {
            addRenderings(manifest, ele, Optional.empty());
        } else if (pages.size() == 1) {
            addRenderings(manifest, ele, Optional.ofNullable(pages.get(0)));
        }

        if (getBuildMode().equals(BuildMode.IIIF)) {
            addCmsPages(ele, manifest);
        }
    }

    private void addThumbnail(StructElement ele, final AbstractPresentationModelElement2 manifest, Optional<PhysicalElement> page) {
        try {
            String thumbUrl = page
                    .map(p -> imageDelivery.getThumbs().getThumbnailUrl(p))
                    .orElse(imageDelivery.getThumbs().getThumbnailUrl(ele));
            if (StringUtils.isNotBlank(thumbUrl)) {
                ImageContent thumb = new ImageContent(new URI(thumbUrl));
                manifest.addThumbnail(thumb);
                if (IIIFUrlResolver.isIIIFImageUrl(thumbUrl)) {
                    String imageInfoURI = IIIFUrlResolver.getIIIFImageBaseUrl(thumbUrl);
                    thumb.setService(new ImageInformation(imageInfoURI));
                }
            }
        } catch (URISyntaxException e) {
            logger.warn("Unable to retrieve thumbnail url", e);
        }
    }

    private void addCmsPages(StructElement ele, final AbstractPresentationModelElement2 manifest) {
        try {
            DataManager.getInstance()
                    .getDao()
                    .getCMSPagesForRecord(ele.getPi(), null)
                    .stream()
                    .filter(CMSPage::isPublished)
                    .forEach(page -> {
                        try {
                            LinkingContent cmsPage = new LinkingContent(new URI(this.urls.getApplicationUrl() + "/" + page.getUrl()));
                            cmsPage.setLabel(new SimpleMetadataValue(page.getTitle()));
                            cmsPage.setFormat(Format.TEXT_HTML);
                            manifest.addRelated(cmsPage);
                        } catch (URISyntaxException e) {
                            logger.error("Unable to retrieve viewer url for {}", ele);
                        }
                    });
        } catch (DAOException e) {
            logger.warn(e.toString());
        }
    }

    private static void addNavDate(StructElement ele, final AbstractPresentationModelElement2 manifest) {
        String navDateField = DataManager.getInstance().getConfiguration().getIIIFNavDateField();
        if (StringUtils.isNotBlank(navDateField) && StringUtils.isNotBlank(ele.getMetadataValue(navDateField))) {
            try {
                String eleValue = ele.getMetadataValue(navDateField);
                LocalDate date = LocalDate.parse(eleValue);
                manifest.setNavDate(date.atStartOfDay());
            } catch (NullPointerException | DateTimeParseException e) {
                logger.warn("Unable to parse {} as Date", ele.getMetadataValue(navDateField));
            }
        }
    }

    private static void addLicences(StructElement ele, final AbstractPresentationModelElement2 manifest) {
        VariableReplacer vr = new VariableReplacer(ele);
        for (String license : DataManager.getInstance().getConfiguration().getIIIFLicenses()) {
            String licenseReplaced = vr.replaceFirst(license);
            try {
                URI uri = new URI(licenseReplaced);
                manifest.addLicense(uri);
            } catch (URISyntaxException e) {
                logger.error("Configured license '{}' is not a URI", license);
            }
        }
    }

    private void addLogo(StructElement ele, final AbstractPresentationModelElement2 manifest)
            throws ViewerConfigurationException, IndexUnreachableException, DAOException {
        List<String> logoUrl = getLogoUrl();
        if (logoUrl.isEmpty()) {
            Optional<String> url =
                    BeanUtils.getImageDeliveryBean().getFooter().getWatermarkUrl(Optional.empty(), Optional.ofNullable(ele), Optional.empty());
            url.ifPresent(logoUrl::add);
        }
        for (String url : logoUrl) {
            ImageContent logo;
            try {
                logo = new ImageContent(new URI(url));
                manifest.addLogo(logo);
            } catch (URISyntaxException e) {
                logger.error("Error adding manifest logo from {}", url, e);
            }
        }
    }

    public void addSeeAlsos(AbstractPresentationModelElement2 manifest, StructElement ele) {

        if (ele.isLidoRecord() && DataManager.getInstance().getConfiguration().isVisibleIIIFSeeAlsoLido()) {
            /*LIDO*/
            try {
                LinkingContent resolver = new LinkingContent(new URI(getLidoResolverUrl(ele)));
                resolver.setFormat(Format.TEXT_XML);
                IMetadataValue label = getLabel(DataManager.getInstance().getConfiguration().getLabelIIIFSeeAlsoLido());
                resolver.setLabel(label);
                manifest.addSeeAlso(resolver);
            } catch (URISyntaxException e) {
                logger.error("Unable to retrieve lido resolver url for {}", ele);
            }
        } else if (DataManager.getInstance().getConfiguration().isVisibleIIIFSeeAlsoMets()) {
            /*METS/MODS*/
            try {
                LinkingContent metsResolver = new LinkingContent(new URI(getMetsResolverUrl(ele)));
                metsResolver.setFormat(Format.TEXT_XML);
                IMetadataValue label = getLabel(DataManager.getInstance().getConfiguration().getLabelIIIFSeeAlsoMets());
                metsResolver.setLabel(label);
                manifest.addSeeAlso(metsResolver);
            } catch (URISyntaxException e) {
                logger.error("Unable to retrieve mets resolver url for {}", ele);
            }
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
                    LinkingContent seeAlso = new LinkingContent(new URI(value));
                    seeAlso.setFormat(Format.fromMimeType(format));
                    seeAlso.setLabel(ViewerResourceBundle.getTranslations(label, true));
                    manifest.addSeeAlso(seeAlso);
                }
            } catch (IndexUnreachableException | PresentationException | URISyntaxException e) {
                logger.error("Unable to create seeAlso link for {}", config.getLabel(), e);
            }

        }
    }

    /**
     * @param manifest the manifest to add rendering links to
     * @param ele the top-level structure element of the record
     * @param page optional single page; if present, page-level rendering URLs are used
     * @throws URISyntaxException if a URI cannot be parsed
     * @should add viewer rendering with correct url
     */
    public void addRenderings(AbstractPresentationModelElement2 manifest, StructElement ele, Optional<PhysicalElement> page) {

        this.getRenderings().forEach(link -> {
            try {
                URI id = page.map(p -> getLinkingPropertyUri(p, link.getTarget())).orElse(getLinkingPropertyUri(ele, link.getTarget()));
                if (id != null) {
                    LinkingContent content = link.getLinkingContent(id);
                    List<Service> authServices = getAuthServicesIfResourceRestricted(page, link.getTarget());
                    for (Service authService : authServices) {
                        content.addService(authService);
                    }
                    manifest.addRendering(content);
                }
            } catch (URISyntaxException | PresentationException | IndexUnreachableException | DAOException e) {
                logger.error("Error building linking property url", e);
            }
        });
    }

    protected boolean isPlaintextAvailable(StructElement ele, Optional<PhysicalElement> page) {
        return page.map(PhysicalElement::isFulltextAvailable).orElse(ele.isFulltextAvailable());
    }

    protected boolean isAltoAvailable(StructElement ele, Optional<PhysicalElement> page) {
        try {
            return page.map(PhysicalElement::isAltoAvailable).orElse(ele.isAltoAvailable());
        } catch (IndexUnreachableException | PresentationException e) {
            return false;
        }
    }

    protected boolean isHasPages(StructElement ele, Optional<PhysicalElement> page) {
        return page.map(p -> true).orElse(ele.getNumPages() > 0);
    }

    /**
     *
     * @param page the physical page for which to build the URI
     * @param target the type of linking resource to resolve
     * @return {@link URI}
     */
    private URI getLinkingPropertyUri(PhysicalElement page, LinkingTarget target) {

        URI uri = null;
        switch (target) {
            case VIEWER:
                uri = URI.create(getViewUrl(page, PageType.viewObject));
                break;
            case ALTO:
                if (!page.isAltoAvailable()) {
                    return null;
                }
                uri = this.urls.path(RECORDS_FILES, RECORDS_FILES_ALTO)
                        .params(page.getPi(), Path.of(Optional.ofNullable(page.getAltoFileName()).orElse("-")).getFileName())
                        .buildURI();
                break;
            case PLAINTEXT:
                if (!page.isFulltextAvailable()) {
                    return null;
                }
                uri = this.urls.path(RECORDS_FILES, RECORDS_FILES_PLAINTEXT)
                        .params(page.getPi(),
                                Path.of(Optional.ofNullable(page.getFulltextFileName())
                                        .orElse(Optional.ofNullable(page.getAltoFileName()).orElse("-"))).getFileName())
                        .buildURI();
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
     * 
     * @param page optional physical page to check access restrictions for
     * @param target linking target type determining which resource is checked
     * @return AuthProbeService2 (and other auth services) if access to resource is restricted; empty list otherwise
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     */
    private static List<Service> getAuthServicesIfResourceRestricted(Optional<PhysicalElement> page, LinkingTarget target)
            throws IndexUnreachableException, DAOException {
        if (page.isEmpty() || target == null) {
            return Collections.emptyList();
        }

        switch (target) {
            case VIEWER:
                if (!page.get().isAccessPermissionObject()) {
                    return AuthorizationFlowTools.getAuthServices(page.get().getPi(), page.get().getFileName());
                }
                break;
            case ALTO:
                if (page.get().isAltoAvailable() && !page.get().isAccessPermissionFulltext()) {
                    return AuthorizationFlowTools.getAuthServices(page.get().getPi(), page.get().getAltoFileName());
                }
                break;
            case PLAINTEXT:
                if (page.get().isFulltextAvailable() && !page.get().isAccessPermissionFulltext()) {
                    return AuthorizationFlowTools.getAuthServices(page.get().getPi(), page.get().getFulltextFileName());
                }
                break;
            case PDF:
                if (!page.get().isAccessPermissionPdf()) {
                    return AuthorizationFlowTools.getAuthServices("/pdf/" + page.get().getPi() + "/" + page.get().getOrder() + "/");
                }
                break;
            default:
                break;
        }

        return Collections.emptyList();
    }

    /**
     *
     * @param ele the structure element for which to build the URI
     * @param target the type of linking resource to resolve
     * @return {@link URISyntaxException}
     * @throws URISyntaxException if a URI cannot be parsed
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    private URI getLinkingPropertyUri(StructElement ele, LinkingTarget target)
            throws URISyntaxException, PresentationException, IndexUnreachableException {

        if (!LinkingTarget.VIEWER.equals(target) && ele.isAnchor()) {
            return null;
        }
        if (target.equals(LinkingTarget.PDF) && !ele.isHasImages()) {
            return null;
        }

        URI uri = null;
        switch (target) {
            case VIEWER:
                String pageUrl = ele.getUrl(getMatchingPageType(ele));
                uri = URI.create(pageUrl);
                if (!uri.isAbsolute()) {
                    uri = URI.create(this.urls.getApplicationUrl() + pageUrl);
                }
                break;
            case ALTO:
                if (!ele.isAltoAvailable()) {
                    return null;
                }
                uri = this.urls.path(RECORDS_RECORD, RECORDS_ALTO).params(ele.getPi()).buildURI();
                break;
            case PLAINTEXT:
                if (!ele.isFulltextAvailable()) {
                    return null;
                }
                uri = this.urls.path(RECORDS_RECORD, RECORDS_PLAINTEXT).params(ele.getPi()).buildURI();
                break;
            case PDF:
                if (ele.getNumPages() < 1) {
                    return null;
                }
                String pdfDownloadUrl = BeanUtils.getImageDeliveryBean().getPdf().getPdfUrl(ele, ele.getLabel());
                uri = URI.create(pdfDownloadUrl);
                break;
            case METS:
                uri = new URI(getMetsResolverUrl(ele));
                break;
            case LIDO:
                uri = new URI(getLidoResolverUrl(ele));
                break;
            default:
                break;
        }
        return uri;
    }

    /**
     * 
     * @param ele {@link StructElement}
     * @return {@link PageType}
     */
    private static PageType getMatchingPageType(StructElement ele) {
        //        PageType pageType = PageType.viewMetadata;
        //        if (ele.isHasImages()) {
        //            pageType = PageType.viewImage;
        //        } else if (ele.isAnchor()) {
        //            pageType = PageType.viewToc;
        //        }
        //        return pageType;

        return PageType.determinePageType(ele.getDocStructType(), ele.getMetadataValue(SolrConstants.MIMETYPE), ele.isAnchor() || ele.isGroup(),
                ele.isHasImages(),
                false);
    }

    /**
     * addVolumes.
     *
     * @param anchor IIIF collection representing the anchor record
     * @param volumes list of volume structure elements to add as manifests
     */
    public void addVolumes(Collection2 anchor, List<StructElement> volumes) {
        for (StructElement volume : volumes) {
            try {
                IPresentationModelElement child = generateManifest(volume, Collections.emptyList());
                if (child instanceof Manifest2 manifest2) {
                    anchor.addManifest(manifest2);
                }
            } catch (ViewerConfigurationException | URISyntaxException | PresentationException | IndexUnreachableException | DAOException e) {
                logger.error("Error creating child manigest for {}", volume);
            }

        }
    }

    /**
     * Adds the anchor record to the given volume manifest as <code>within</code>, if the request may list the anchor.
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
    public void addAnchor(Manifest2 manifest, String anchorPI)
            throws PresentationException, IndexUnreachableException, URISyntaxException, DAOException {

        /*ANCHOR*/
        // The anchor is a different record, so it is shown only if the request may list it
        if (StringUtils.isNotBlank(anchorPI)
                && IndexAccess.filtered().getHitCount(SolrConstants.PI + ":\"" + anchorPI + '"') > 0) {
            manifest.addWithin(new Collection2(getManifestURI(anchorPI), anchorPI));
        }

    }

    /**
     * @param volume the volume struct element whose sort number to read
     * @return {@link Integer}
     */
    private static Integer getSortingNumber(StructElement volume) {
        String numSort = volume.getVolumeNoSort();
        if (StringUtils.isNotBlank(numSort)) {
            try {
                return Integer.parseInt(numSort);
            } catch (NumberFormatException e) {
                logger.error("Cannot read integer value from {}", numSort);
            }
        }
        return -1;
    }

    /**
     * Retrieves the logo url configured in webapi.iiif.logo. If the configured value is an absulute http(s) url, this url will be returned. If it is
     * any other absolute url a contentserver link to that url will be returned. If it is a non-absolute url, it will be considered a filepath within
     * the static images folder of the viewer theme and the appropriate url will be returned.
     *
     * @return An optional containing the configured logo url, or an empty optional if no logo was configured
     * @throws ViewerConfigurationException if an essential configuration element is missing
     */
    private List<String> getLogoUrl() throws ViewerConfigurationException {
        List<String> urlStrings = DataManager.getInstance().getConfiguration().getIIIFLogo();
        List<String> logos = new ArrayList<>();
        for (final String urlString : urlStrings) {
            try {
                URI url = new URI(urlString);
                if (url.isAbsolute() && url.getScheme().toLowerCase().startsWith("http")) {
                    logos.add(urlString);
                } else if (url.isAbsolute()) {
                    try {
                        String logo = imageDelivery.getIiif()
                                .getIIIFImageUrl(urlString, "-", RegionRequest.FULL.toString(), Scale.MAX.toString(), Rotation.NONE.toString(),
                                        Colortype.DEFAULT.toString(),
                                        ImageFileFormat.getMatchingTargetFormat(ImageFileFormat.getImageFileFormatFromFileExtension(url.getPath()))
                                                .toString());
                        logos.add(logo);
                    } catch (NullPointerException e) {
                        logger.error("Value '{}' configured in webapi.iiif.logo is not a valid uri", urlString);
                    }
                } else if (!StringUtils.isBlank(urlString)) {
                    logos.add(imageDelivery.getThumbs().getThumbnailPath(urlString).toString());
                }
            } catch (URISyntaxException | IllegalArgumentException e) {
                logger.error("Value '{}' configured in webapi.iiif.logo is not a valid uri", urlString);
            }

        }
        return logos;
    }

    /**
     * Getter for the field <code>buildMode</code>.
     *
     * @return the build mode controlling which parts of the manifest are generated
     */
    public BuildMode getBuildMode() {
        return buildMode;
    }

    /**
     * Setter for the field <code>buildMode</code>.
     *
     * @param buildMode the build mode controlling which parts of the manifest are generated
     * @return this ManifestBuilder instance for method chaining
     */
    public ManifestBuilder setBuildMode(BuildMode buildMode) {
        this.buildMode = buildMode;
        return this;
    }

}
