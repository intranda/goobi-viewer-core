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
import java.util.stream.Collectors;



import de.intranda.api.annotation.IAnnotation;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.annotation.wa.collection.AnnotationPage;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.AnnotationAccess;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import jakarta.servlet.http.HttpServletRequest;

/**
 * @author Florian Alpers
 */
public class WebAnnotationBuilder extends AbstractAnnotationBuilder {

    /**
     * @param apiUrlManager API URL manager for building IIIF resource URIs
     */
    public WebAnnotationBuilder(AbstractApiUrlManager apiUrlManager) {
        super(apiUrlManager);
    }

    /**
     * Gets all published annotations of the given PI that the request may view, sorted by page number. The annotations are read from the
     * ANNOTATION documents of the search index and converted to WebAnnotations here
     *
     * @param pi The persistent identifier of the work to query
     * @param urlOnlyTarget if true, use URI-only annotation targets
     * @param request the current HTTP servlet request, used to check access to the annotations; may be null
     * @return A map of page numbers (1-based) mapped to a list of associated annotations
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws DAOException if a database error occurs
     * @should omit annotations the request may not view
     * @should include restricted annotations the request may view
     */
    public Map<Integer, List<WebAnnotation>> getCrowdsourcingAnnotations(String pi, boolean urlOnlyTarget, HttpServletRequest request)
            throws DAOException {
        List<CrowdsourcingAnnotation> annotations =
                AnnotationAccess.filterAccessible(getCampaignAnnotationLister().getAnnotationsForWork(pi), request);
        Map<Integer, List<WebAnnotation>> annoMap = new HashMap<>();
        if (annotations != null) {
            for (CrowdsourcingAnnotation persAnno : annotations) {
                WebAnnotation anno = new AnnotationConverter().getAsWebAnnotation(persAnno);
                Integer page = Optional.ofNullable(persAnno).map(p -> p.getTargetPageOrder()).orElse(null);
                List<WebAnnotation> annoList = annoMap.computeIfAbsent(page, k -> new ArrayList<>());

                annoList.add(anno);
            }
        }
        return annoMap;
    }

    /**
     * @param uri the URI to use as the ID of the returned annotation page
     * @param pi persistent identifier of the work to collect annotations for
     * @param urlsOnly if true, annotation targets are represented as URL-only resources
     * @param request the current HTTP servlet request, used to check access to the annotations; may be null
     * @return {@link AnnotationPage}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws DAOException if a database error occurs
     */
    public AnnotationPage getCrowdsourcingAnnotationCollection(URI uri, String pi, boolean urlsOnly, HttpServletRequest request)
            throws DAOException {
        List<IAnnotation> annos =
                getCrowdsourcingAnnotations(pi, urlsOnly, request).values().stream().flatMap(List::stream).collect(Collectors.toList());
        AnnotationPage page = new AnnotationPage(uri);
        page.setItems(annos);
        return page;
    }

    /**
     *
     * @param uri the URI to use as the ID of the returned annotation page
     * @param pi persistent identifier of the work to collect annotations for
     * @param pageNo 1-based page order to filter annotations by; null returns all pages
     * @param urlsOnly if true, annotation targets are represented as URL-only resources
     * @param request the current HTTP servlet request, used to check access to the annotations; may be null
     * @return {@link AnnotationPage}
     * @throws DAOException if a database error occurs
     */
    public AnnotationPage getCrowdsourcingAnnotationCollection(URI uri, String pi, Integer pageNo, boolean urlsOnly, HttpServletRequest request)
            throws DAOException {
        List<IAnnotation> annos = getCrowdsourcingAnnotations(pi, urlsOnly, request).entrySet()
                .stream()
                .filter(entry -> Objects.equals(pageNo, entry.getKey()))
                .map(Entry::getValue)
                .flatMap(List::stream)
                .collect(Collectors.toList());
        AnnotationPage page = new AnnotationPage(uri);
        page.setItems(annos);
        return page;
    }

}
