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
package io.goobi.viewer.model.seo;

import java.util.Set;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;

/**
 * Determines the {@link SeoPageKind} of a request from the JSF view id and a few request flags.
 */
public final class SeoPageKindDetector {

    private static final String ERROR_VIEW = "error.xhtml";
    private static final String ERROR_HTTP_PREFIX = "errorHttp";
    private static final String CMS_VIEW = "cmsPage.xhtml";
    private static final int MIN_ERROR_STATUS = 400;
    private static final Set<String> RECORD_VIEWS = Set.of("viewObject.xhtml", "viewEpub.xhtml", "viewObjectFullscreen.xhtml",
            "viewThumbs.xhtml", "viewImmersive.xhtml", "viewToc.xhtml", "viewMirador.xhtml", "viewFulltext.xhtml", "viewMetadata.xhtml",
            "viewMEI.xhtml");

    private SeoPageKindDetector() {
    }

    /**
     * Determines the page kind of the current request.
     *
     * <p>Only the file name of the view id is evaluated, so theme overrides in other directories match as well.
     *
     * @param viewId JSF view id of the request
     * @param responseStatus HTTP status of the response
     * @param errorAttributeSet true if the servlet error status request attribute is set
     * @param cmsPageLoaded true if a current CMS page is set
     * @param relatedWorkLoaded true if the current CMS page has a loaded related record
     * @param recordLoaded true if a record is loaded in the active document bean
     * @return the detected {@link SeoPageKind}
     * @should return error for error view with status 200
     * @should return error for status 404
     * @should return cms for cms start page
     * @should return cms with work if related work loaded
     * @should return record for theme override view
     * @should return other for view download after record
     * @should return other for record view without loaded record
     * @should return other for login after cms page
     * @should return other for null or empty view id
     * @should return other for cms view without loaded cms page
     */
    public static SeoPageKind detect(String viewId, int responseStatus, boolean errorAttributeSet, boolean cmsPageLoaded,
            boolean relatedWorkLoaded, boolean recordLoaded) {
        String name = StringUtils.defaultString(FilenameUtils.getName(viewId));
        if (responseStatus >= MIN_ERROR_STATUS || errorAttributeSet || ERROR_VIEW.equals(name)
                || (name.startsWith(ERROR_HTTP_PREFIX) && name.endsWith(".xhtml"))) {
            return SeoPageKind.ERROR;
        }
        if (CMS_VIEW.equals(name) && cmsPageLoaded) {
            return relatedWorkLoaded ? SeoPageKind.CMS_WITH_WORK : SeoPageKind.CMS;
        }
        if (RECORD_VIEWS.contains(name) && recordLoaded) {
            return SeoPageKind.RECORD;
        }
        return SeoPageKind.OTHER;
    }
}
