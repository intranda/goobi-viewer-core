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
package io.goobi.viewer.modules.interfaces;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.model.ViewAttributes;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.search.BrowseElement;
import io.goobi.viewer.model.translations.language.Language;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.solr.SolrConstants.DocType;

/**
 * Default implementation of the URL builder interface, constructing standard viewer page URLs.
 *
 * @author Florian Alpers
 */
public class DefaultURLBuilder implements IURLBuilder {

    private static final Logger logger = LogManager.getLogger(DefaultURLBuilder.class);

    /**
     * {@inheritDoc}
     * 
     * @should only add page if not topStruct or page greater than one
     * @should only add logId if not topStruct
     * @should ignore page greated than one in toc view
     */
    @Override
    public String generateURL(BrowseElement ele) {
        String url = "";
        boolean topstruct = ele.isWork() || ele.isAnchor() || ele.isGroup();
        if (ele.getMetadataGroupType() != null) {
            switch (ele.getMetadataGroupType()) {
                // For aggregated person search hits, start another search (label contains the person's name in this case)
                case PERSON:
                case CORPORATION:
                case LOCATION:
                case SUBJECT:
                case ORIGININFO:
                case OTHER:
                    // Person metadata search hit ==> execute search for that person
                    // TODO not for aggregated hits?
                    url = buildSearchUrl(ele.getOriginalFieldName(), ele.getLabel());
                    break;
                default:
                    PageType pageType = getPageType(ele);
                    url = buildPageUrl(ele.getPi(), ele.getImageNo(), ele.getLogId(), pageType, topstruct);
                    break;
            }
        } else if (ele.isCmsPage() && ele.getPi().startsWith("CMS")) {
            // CMS page
            url = "cms/" + ele.getPi().substring(3) + "/";
        } else if (ele.isArchive()) {
            // Archive
            url = "archives/" + ele.getPi() + "/";
        } else {
            // Regular record
            PageType pageType = getPageType(ele);
            logger.trace("page type: " + pageType);
            if (PageType.viewFulltext.equals(pageType) && ele.isHasTeiFiles()) {
                // Add language to the URL if record has TEI full-text
                Language lang = DataManager.getInstance().getLanguageHelper().getLanguage(BeanUtils.getLocale().getLanguage());
                url = new StringBuilder().append(pageType.getName())
                        .append('/')
                        .append(ele.getPi())
                        .append('/')
                        .append(ele.getImageNo())
                        .append('/')
                        .append(lang != null ? lang.getIsoCode() : "eng")
                        .append("/")
                        .toString();
            } else if (PageType.viewToc.equals(pageType)) {
                url = buildPageUrl(ele.getPi(), 1, ele.getLogId(), pageType, topstruct);
            } else {
                url = buildPageUrl(ele.getPi(), ele.getImageNo(), ele.getLogId(), pageType, topstruct);
            }
        }

        // logger.trace("generateUrl: {}", url); //NOSONAR Debug
        return url;

    }

    /**
     * {@inheritDoc}
     * 
     * @should return archive view url if page type archive
     * @should only add page if not topStruct or page greater than one
     * @should only add logId if not topStruct
     */
    @Override
    public String buildPageUrl(String pi, int imageNo, String logId, PageType pageType, boolean topStruct) {
        // Archive view
        if (PageType.archive.equals(pageType)) {
            return "archives/" + pi + "/";
        }

        // Check for CMS page as the default view for this record; do not override page-specific URLs
        if (topStruct && StringUtils.isNotEmpty(pi)) {
            try {
                CMSPage cmsPage = DataManager.getInstance().getDao().getCMSPageDefaultViewForRecord(pi);
                if (cmsPage != null) {
                    logger.trace("CMS default view page found: {}", cmsPage.getId());
                    return cmsPage.getRelativeUrlPath();
                }
            } catch (DAOException e) {
                logger.error(e.getMessage());
            }
        }

        StringBuilder sb = new StringBuilder();
        String view = pageType.getName();
        sb.append(view)
                .append('/')
                .append(pi)
                .append('/');
        if (!topStruct || imageNo > 1) {
            try {
                if (!DataManager.getInstance().getConfiguration().isSequencePageNavigationEnabled(new ViewAttributes(pageType))
                        && DataManager.getInstance().getConfiguration().isDoublePageNavigationDefault(new ViewAttributes(pageType))) {
                    sb.append(imageNo).append("-").append(imageNo).append("/");
                } else {
                    sb.append(imageNo)
                            .append('/');
                }
            } catch (ViewerConfigurationException e) {
                logger.error("Error setting page number in url: {}", e.toString());
            }
        }
        if (!topStruct) {
            sb.append(StringUtils.isNotEmpty(logId) ? logId : '-')
                    .append('/');
        }

        return sb.toString();
    }

    /**
     * getPageType.
     *
     * @param ele browse element whose page type to determine
     * @return the PageType appropriate for the given browse element, adjusted for UGC and TEI records
     * @should return view object for annotation
     */
    protected PageType getPageType(BrowseElement ele) {
        PageType pageType = ele.determinePageType();
        // Hack for linking TEI full-text hits to the full-text page
        if (DocType.UGC.equals(ele.getDocType()) || DocType.ANNOTATION.equals(ele.getDocType())) {
            pageType = PageType.viewObject;
        } else if ("TEI".equals(ele.getLabel())) {
            pageType = PageType.viewFulltext;
        }
        return pageType;
    }

    /**
     * buildSearchUrl.
     *
     * @param fieldName Solr field name to search in
     * @param fieldValue field value to search for
     * @return the viewer search URL for the given Solr field and value
     */
    protected String buildSearchUrl(String fieldName, String fieldValue) {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append(PageType.search.getName())
                    .append("/-/")
                    .append(fieldName)
                    .append(":\"")
                    .append(URLEncoder.encode(fieldValue, SearchBean.URL_ENCODING))
                    .append("\"/1/-/-/");
        } catch (UnsupportedEncodingException e) {
            logger.error("{}: {}", e.getMessage(), fieldValue);
            sb = new StringBuilder();
            sb.append('/').append(PageType.search.getName()).append("/-/").append(fieldName).append(":\"").append(fieldValue).append("\"/1/-/-/");
        }
        return sb.toString();
    }

}