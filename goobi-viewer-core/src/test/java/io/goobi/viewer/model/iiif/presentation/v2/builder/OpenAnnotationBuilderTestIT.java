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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.intranda.api.annotation.IAnnotation;
import de.intranda.api.iiif.presentation.v2.AnnotationList;
import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.serialization.SolrAnnotationLister;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Tests for {@link OpenAnnotationBuilder}. The lister is mocked.
 */
class OpenAnnotationBuilderTestIT extends AbstractDatabaseEnabledTest {

    private static final String PI = "PI_1";
    private static final URI URI_COLLECTION = URI.create("https://example.com/annotations/");
    /** Access condition without a license type in the test database: only superusers may view annotations carrying it. */
    private static final String RESTRICTED = "restricted_by_page";

    @SuppressWarnings("unchecked")
    private static SolrAnnotationLister<CrowdsourcingAnnotation> listerMock() {
        return mock(SolrAnnotationLister.class);
    }

    private static CrowdsourcingAnnotation annotation(String id, String accessCondition) {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setAnnotationId(id);
        anno.setTargetPI(PI);
        anno.setTargetPageOrder(1);
        anno.setBody("{\"type\":\"TextualBody\",\"value\":\"text " + id + "\"}");
        anno.setPublicationStatus(PublicationStatus.PUBLISHED);
        anno.setAccessCondition(accessCondition);
        return anno;
    }

    /**
     * @return lister whose published-only variant lists an open and a restricted annotation of the record
     */
    private static SolrAnnotationLister<CrowdsourcingAnnotation> openAndRestrictedLister() {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = listerMock();
        SolrAnnotationLister<CrowdsourcingAnnotation> published = listerMock();
        when(lister.publishedOnly()).thenReturn(published);
        when(published.getAnnotationsForWork(PI)).thenReturn(List.of(annotation("open", "OPENACCESS"), annotation("restricted", RESTRICTED)));
        return lister;
    }

    private static HttpServletRequest anonymousRequest() {
        // no session: anonymous user
        return mock(HttpServletRequest.class);
    }

    private static HttpServletRequest superuserRequest() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(request.getSession(false)).thenReturn(session);
        User user = new User();
        user.setId(1L);
        user.setSuperuser(true);
        UserBean userBean = new UserBean();
        userBean.setUser(user);
        when(session.getAttribute("userBean")).thenReturn(userBean);
        return request;
    }

    private static List<String> ids(List<? extends IAnnotation> annotations) {
        // last path segment of the annotation id, without query and trailing slash
        return annotations.stream()
                .map(a -> a.getId().toString().replaceAll("\\?.*$", "").replaceAll("/$", ""))
                .map(s -> s.substring(s.lastIndexOf('/') + 1))
                .toList();
    }

    private static OpenAnnotationBuilder builder(SolrAnnotationLister<CrowdsourcingAnnotation> lister) {
        OpenAnnotationBuilder builder = new OpenAnnotationBuilder(new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl()));
        builder.setCampaignAnnotationLister(lister);
        return builder;
    }

    /**
     * @see OpenAnnotationBuilder#getCrowdsourcingAnnotations(String, boolean, HttpServletRequest)
     * @verifies omit annotations the request may not view
     */
    @Test
    void getCrowdsourcingAnnotations_shouldOmitAnnotationsTheRequestMayNotView() throws Exception {
        OpenAnnotationBuilder builder = builder(openAndRestrictedLister());
        HttpServletRequest request = anonymousRequest();

        assertEquals(List.of("open"), ids(builder.getCrowdsourcingAnnotations(PI, false, request).get(1)));
        AnnotationList list = (AnnotationList) builder.getCrowdsourcingAnnotationCollection(URI_COLLECTION, PI, false, request);
        assertEquals(List.of("open"), ids(list.getResources()));
        list = (AnnotationList) builder.getCrowdsourcingAnnotationCollection(URI_COLLECTION, PI, 1, false, request);
        assertEquals(List.of("open"), ids(list.getResources()));
    }

    /**
     * @see OpenAnnotationBuilder#getCrowdsourcingAnnotations(String, boolean, HttpServletRequest)
     * @verifies include restricted annotations the request may view
     */
    @Test
    void getCrowdsourcingAnnotations_shouldIncludeRestrictedAnnotationsTheRequestMayView() throws Exception {
        OpenAnnotationBuilder builder = builder(openAndRestrictedLister());

        assertEquals(List.of("open", "restricted"), ids(builder.getCrowdsourcingAnnotations(PI, false, superuserRequest()).get(1)));
    }
}
