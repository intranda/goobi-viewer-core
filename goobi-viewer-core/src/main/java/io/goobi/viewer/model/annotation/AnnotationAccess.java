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
package io.goobi.viewer.model.annotation;

import java.util.Collections;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;

import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Checks whether the current request may view displayed annotations. An annotation is shown only if its access condition grants the
 * privilege {@link IPrivilegeHolder#PRIV_VIEW_UGC}. Annotations read through {@code SolrAnnotationLister.displayAnnotations()} carry the access
 * condition of their index document if they have no rights of their own, so the condition of a restricted page applies to them.
 * <p>
 * Used by every display path: work view, IIIF and REST.
 */
public final class AnnotationAccess {

    private static final Logger logger = LogManager.getLogger(AnnotationAccess.class);

    private AnnotationAccess() {
    }

    /**
     * Builds the query selecting the annotation index document that carries the access condition of an annotation.
     *
     * @param pi identifier of the record the annotation belongs to
     * @param annotationId identifier of the annotation
     * @return Solr query; null if pi or annotationId is blank
     * @should return null if pi or id blank
     */
    public static String getAccessQuery(String pi, String annotationId) {
        if (StringUtils.isAnyBlank(pi, annotationId)) {
            return null;
        }
        return "+" + SolrConstants.IDDOC + ":" + ClientUtils.escapeQueryChars(AnnotationIndexFields.iddoc(pi, annotationId));
    }

    /**
     * @param annotation the annotation to check
     * @param request the current request; null for background jobs (no user, no ip address)
     * @return true if the request may view the annotation; false otherwise
     * @should deny restricted annotation without view ugc privilege
     * @should grant restricted annotation with view ugc privilege
     * @should grant open access and annotations without access condition
     */
    public static boolean isAccessible(PersistentAnnotation annotation, HttpServletRequest request) {
        return isAccessible(annotation.getAccessCondition(), annotation.getTargetPI(), annotation.getAnnotationId(), request);
    }

    /**
     * Checks the privilege {@link IPrivilegeHolder#PRIV_VIEW_UGC} for the given access condition. A blank access condition means no restriction.
     * If the check fails, access is denied.
     *
     * @param accessCondition access condition of the annotation
     * @param pi identifier of the record the annotation belongs to
     * @param annotationId identifier of the annotation
     * @param request the current request; null for background jobs (no user, no ip address)
     * @return true if the request may view an annotation with the given access condition; false otherwise
     */
    public static boolean isAccessible(String accessCondition, String pi, String annotationId, HttpServletRequest request) {
        if (StringUtils.isBlank(accessCondition)) {
            return true;
        }
        try {
            if (AccessConditionUtils.checkAccessPermission(Collections.singleton(accessCondition), IPrivilegeHolder.PRIV_VIEW_UGC,
                    getAccessQuery(pi, annotationId), request).isGranted()) {
                return true;
            }
            logger.trace("User may not view annotation {}", annotationId);
            return false;
        } catch (IndexUnreachableException | PresentationException | DAOException e) {
            logger.error("Error checking permissions for annotation {}. Deny permission. Reason: {}", annotationId, e.toString());
            return false;
        }
    }

    /**
     * @param annotations the annotations to filter; may be null
     * @param request the current request; null for background jobs (no user, no ip address)
     * @param <T> annotation type
     * @return the annotations the request may view, in their original order; never null
     * @should keep only accessible annotations in order
     */
    public static <T extends PersistentAnnotation> List<T> filterAccessible(List<T> annotations, HttpServletRequest request) {
        if (annotations == null) {
            return Collections.emptyList();
        }
        return annotations.stream().filter(a -> isAccessible(a, request)).toList();
    }
}
