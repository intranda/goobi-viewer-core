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

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;


import de.intranda.api.annotation.IAnnotationCollection;
import de.intranda.api.annotation.oa.Motivation;
import de.intranda.api.annotation.oa.OpenAnnotation;
import de.intranda.api.iiif.presentation.v2.AnnotationList;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.AnnotationAccess;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.StringUtils;

/**
 * @author Florian Alpers
 */
public class OpenAnnotationBuilder extends AbstractAnnotationBuilder {

    private static final String OA_MOTAVATION_REGEX = "(sc|oa):\\w+";

    /**
     * @param apiUrlManager the URL manager for building API paths
     */
    public OpenAnnotationBuilder(AbstractApiUrlManager apiUrlManager) {
        super(apiUrlManager);
    }

    /**
     * Gets all published annotations of the given PI that the request may view, sorted by page number. The annotations are read from the
     * ANNOTATION documents of the search index and converted to OpenAnnotations here
     *
     * @param pi The persistent identifier of the work to query
     * @param urlOnlyTarget if true, use URI-only annotation targets
     * @param request the current HTTP servlet request
     * @return A map of page numbers (1-based) mapped to a list of associated annotations
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should omit annotations the request may not view
     * @should include restricted annotations the request may view
     */
    public Map<Integer, List<OpenAnnotation>> getCrowdsourcingAnnotations(String pi, boolean urlOnlyTarget, HttpServletRequest request)
            throws DAOException {
        List<CrowdsourcingAnnotation> pAnnos =
                AnnotationAccess.filterAccessible(getCampaignAnnotationLister().getAnnotationsForWork(pi), request);
        Map<Integer, List<OpenAnnotation>> annoMap = new HashMap<>();
        if (pAnnos != null) {
            for (CrowdsourcingAnnotation pAnno : pAnnos) {
                OpenAnnotation anno = toOpenAnnotation(new AnnotationConverter(), pAnno);
                Integer page = Optional.ofNullable(pAnno).map(CrowdsourcingAnnotation::getTargetPageOrder).orElse(null);
                List<OpenAnnotation> annoList = annoMap.computeIfAbsent(page, k -> new ArrayList<>());
                annoList.add(anno);
            }
        }
        return annoMap;
    }

    /**
     * Converts the given annotation to an {@link OpenAnnotation}, turning its web annotation motivation into an open annotation motivation.
     *
     * @param converter the converter to use
     * @param pAnno the annotation to convert; its motivation is adjusted
     * @return the open annotation
     */
    public static OpenAnnotation toOpenAnnotation(AnnotationConverter converter, PersistentAnnotation pAnno) {
        if (StringUtils.isBlank(pAnno.getMotivation())) {
            pAnno.setMotivation(Motivation.DESCRIBING);
        } else if (!pAnno.getMotivation().matches(OA_MOTAVATION_REGEX)) {
            pAnno.setMotivation(Motivation.convertFromWebAnnotationMotivation(pAnno.getMotivation()));
        }
        return converter.getAsOpenAnnotation(pAnno);
    }

    /**
     * @param uri the URI to assign to the annotation collection
     * @param pi persistent identifier of the work
     * @param urlsOnly if true, annotation targets are URL-only resources
     * @param request the current HTTP servlet request
     * @return {@link IAnnotationCollection}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public IAnnotationCollection getCrowdsourcingAnnotationCollection(URI uri, String pi, boolean urlsOnly, HttpServletRequest request)
            throws DAOException {
        AnnotationList list = new AnnotationList(uri);
        getCrowdsourcingAnnotations(pi, urlsOnly, request).values().stream().flatMap(List::stream).forEach(list::addResource);
        return list;
    }

    /**
     *
     * @param uri the URI to assign to the annotation collection
     * @param pi persistent identifier of the work
     * @param page physical page number to filter annotations by
     * @param urlsOnly if true, annotation targets are URL-only resources
     * @param request the current HTTP servlet request
     * @return {@link IAnnotationCollection}
     * @throws DAOException if a database error occurs
     */
    public IAnnotationCollection getCrowdsourcingAnnotationCollection(URI uri, String pi, Integer page, boolean urlsOnly, HttpServletRequest request)
            throws DAOException {
        AnnotationList list = new AnnotationList(uri);
        getCrowdsourcingAnnotations(pi, urlsOnly, request).entrySet()
                .stream()
                .filter(entry -> Objects.equals(page, entry.getKey()))
                .map(Entry::getValue)
                .flatMap(List::stream)
                .forEach(list::addResource);
        return list;
    }

}
