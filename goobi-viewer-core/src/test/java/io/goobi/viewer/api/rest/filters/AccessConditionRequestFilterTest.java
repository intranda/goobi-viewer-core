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
package io.goobi.viewer.api.rest.filters;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.reflections.Reflections;
import org.reflections.scanners.Scanners;
import org.springframework.mock.web.MockHttpServletRequest;

import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.bindings.AccessConditionBinding;
import io.goobi.viewer.api.rest.bindings.DeferredAccessConditionCheck;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.api.rest.v1.records.RecordResource;
import io.goobi.viewer.api.rest.v1.records.media.ObjectResource;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.solr.SolrConstants.DocType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Response;

class AccessConditionRequestFilterTest extends AbstractTest {

    private static final String PI = "PPN123";

    private static HttpServletRequest requestWithPrivilege(Object privilege) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getAttribute(AccessConditionRequestFilter.REQUIRED_PRIVILEGE)).thenReturn(privilege);
        return request;
    }

    /**
     * @see AccessConditionRequestFilter#getRequiredPrivilegeSet(HttpServletRequest)
     * @verifies return attribute if it is a required privileges instance
     */
    @Test
    void getRequiredPrivilegeSet_shouldReturnAttributeIfItIsARequiredPrivilegesInstance() {
        RequiredPrivileges required = RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES)
                .withDocType(DocType.DOWNLOAD_RESOURCE, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES);
        assertSame(required, AccessConditionRequestFilter.getRequiredPrivilegeSet(requestWithPrivilege(required)));
    }

    /**
     * @see AccessConditionRequestFilter#getRequiredPrivilegeSet(HttpServletRequest)
     * @verifies wrap plain privilege attributes
     */
    @Test
    void getRequiredPrivilegeSet_shouldWrapPlainPrivilegeAttributes() {
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES },
                AccessConditionRequestFilter.getRequiredPrivilegeSet(requestWithPrivilege(IPrivilegeHolder.PRIV_VIEW_IMAGES))
                        .getPrivileges(DocType.PAGE));
        String[] viewAndZoom = { IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES };
        assertArrayEquals(viewAndZoom,
                AccessConditionRequestFilter.getRequiredPrivilegeSet(requestWithPrivilege(viewAndZoom)).getPrivileges(DocType.PAGE));
    }

    /**
     * @see AccessConditionRequestFilter#getRequiredPrivilegeSet(HttpServletRequest)
     * @verifies fall back to list privilege if attribute missing
     */
    @Test
    void getRequiredPrivilegeSet_shouldFallBackToListPrivilegeIfAttributeMissing() {
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_LIST },
                AccessConditionRequestFilter.getRequiredPrivilegeSet(requestWithPrivilege(null)).getPrivileges(DocType.PAGE));
    }

    /**
     * <<<<<<< Upstream, based on branch 'develop' of git@gitea.intranda.com:goobi-viewer/goobi-viewer-core.git
     * 
     * @see AccessConditionRequestFilter#filterForAccessConditions(HttpServletRequest,String,String,String)
     * @verifies grant access to page range if all files granted
     */
    @Test
    void filterForAccessConditions_shouldGrantAccessToPageRangeIfAllFilesGranted() {
        HttpServletRequest request = requestWithPrivilege(IPrivilegeHolder.PRIV_VIEW_IMAGES);
        try (MockedStatic<AccessConditionUtils> utils = mockStatic(AccessConditionUtils.class)) {
            utils.when(() -> AccessConditionUtils.checkAccessPermissionByIdentifierAndFileNameWithSessionMap(any(), eq(PI), anyString(),
                    any(RequiredPrivileges.class), any(), any())).thenReturn(AccessPermission.granted());

            assertDoesNotThrow(() -> AccessConditionRequestFilter.filterForAccessConditions(request, PI, null, "00000001.tif$00000002.tif"));
            // Each file of the range is checked individually, not the entire file name list
            utils.verify(() -> AccessConditionUtils.checkAccessPermissionByIdentifierAndFileNameWithSessionMap(any(), eq(PI), eq("00000001.tif"),
                    any(RequiredPrivileges.class), any(), any()));
            utils.verify(() -> AccessConditionUtils.checkAccessPermissionByIdentifierAndFileNameWithSessionMap(any(), eq(PI), eq("00000002.tif"),
                    any(RequiredPrivileges.class), any(), any()));
        }
    }

    /**
     * @see AccessConditionRequestFilter#filterForAccessConditions(HttpServletRequest,String,String,String)
     * @verifies deny access to page range if any file denied
     */
    @Test
    void filterForAccessConditions_shouldDenyAccessToPageRangeIfAnyFileDenied() {
        HttpServletRequest request = requestWithPrivilege(IPrivilegeHolder.PRIV_VIEW_IMAGES);
        try (MockedStatic<AccessConditionUtils> utils = mockStatic(AccessConditionUtils.class)) {
            utils.when(() -> AccessConditionUtils.checkAccessPermissionByIdentifierAndFileNameWithSessionMap(any(), eq(PI), anyString(),
                    any(RequiredPrivileges.class), any(), any())).thenReturn(AccessPermission.granted());
            utils.when(() -> AccessConditionUtils.checkAccessPermissionByIdentifierAndFileNameWithSessionMap(any(), eq(PI), eq("00000002.tif"),
                    any(RequiredPrivileges.class), any(), any())).thenReturn(AccessPermission.denied());

            assertThrows(ServiceNotAllowedException.class,
                    () -> AccessConditionRequestFilter.filterForAccessConditions(request, PI, null, "00000001.tif$00000002.tif$00000003.tif"));
            assertThrows(ServiceNotAllowedException.class,
                    () -> AccessConditionRequestFilter.filterForAccessConditions(request, PI, null, "00000002.tif"));
        }
    }

    /**
     * @see AccessConditionRequestFilter#filterForAccessConditions(HttpServletRequest, String, String, String)
     * @verifies deny thumbnail request without pi
     */
    @Test
    void filterForAccessConditions_shouldDenyThumbnailRequestWithoutPi() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.getSession(true);
        request.setAttribute("iiif-region", "full");
        request.setAttribute("iiif-size", "1,");
        assertTrue(FilterTools.isThumbnail(request));
        assertThrows(ServiceNotAllowedException.class,
                () -> AccessConditionRequestFilter.filterForAccessConditions(request, null, null, "file:///opt/digiverso/viewer/data/foo.tif"));
    }

    private static ResourceInfo resourceInfo(Class<?> resourceClass, Method method) {
        ResourceInfo info = mock(ResourceInfo.class);
        doReturn(resourceClass).when(info).getResourceClass();
        doReturn(method).when(info).getResourceMethod();
        return info;
    }

    /**
     * @see AccessConditionRequestFilter#handleDenial(ContainerRequestContext, HttpServletRequest, ResourceInfo, ServiceNotAllowedException)
     * @verifies abort with 403 if resource does not defer access checks
     */
    @Test
    void handleDenial_shouldAbortWith403IfResourceDoesNotDeferAccessChecks() throws Exception {
        ContainerRequestContext context = mock(ContainerRequestContext.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        ServiceNotAllowedException e = new ServiceNotAllowedException("denied");

        AccessConditionRequestFilter.handleDenial(context, request,
                resourceInfo(ObjectResource.class, ObjectResource.class.getMethod("getScene")), e);

        ArgumentCaptor<Response> response = ArgumentCaptor.forClass(Response.class);
        verify(context).abortWith(response.capture());
        assertEquals(403, response.getValue().getStatus());
        verify(request, never()).setAttribute(ImageDeliverySupport.REQUEST_ATTRIBUTE_ERROR, e);
    }

    /**
     * @see AccessConditionRequestFilter#handleDenial(ContainerRequestContext, HttpServletRequest, ResourceInfo, ServiceNotAllowedException)
     * @verifies store denial in request attribute if resource class defers access checks
     */
    @Test
    void handleDenial_shouldStoreDenialInRequestAttributeIfResourceClassDefersAccessChecks() throws Exception {
        ContainerRequestContext context = mock(ContainerRequestContext.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        ServiceNotAllowedException e = new ServiceNotAllowedException("denied");

        AccessConditionRequestFilter.handleDenial(context, request,
                resourceInfo(DeferringResource.class, DeferringResource.class.getDeclaredMethod("getInfoAsJson")), e);

        verify(request).setAttribute(ImageDeliverySupport.REQUEST_ATTRIBUTE_ERROR, e);
        verify(context, never()).abortWith(any());
    }

    /**
     * Resource class that defers access checks; not public, so that package scanning of the application does not register it.
     */
    @DeferredAccessConditionCheck
    private static class DeferringResource {

        void getInfoAsJson() {
            // annotated fixture for handleDenial_shouldStoreDenialInRequestAttributeIfResourceClassDefersAccessChecks
        }
    }

    @DeferredAccessConditionCheck
    void deferredMethod() {
        // annotated fixture for handleDenial_shouldStoreDenialInRequestAttributeIfResourceMethodDefersAccessChecks
    }

    /**
     * @see AccessConditionRequestFilter#handleDenial(ContainerRequestContext, HttpServletRequest, ResourceInfo, ServiceNotAllowedException)
     * @verifies store denial in request attribute if resource method defers access checks
     */
    @Test
    void handleDenial_shouldStoreDenialInRequestAttributeIfResourceMethodDefersAccessChecks() throws Exception {
        ContainerRequestContext context = mock(ContainerRequestContext.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        ServiceNotAllowedException e = new ServiceNotAllowedException("denied");

        AccessConditionRequestFilter.handleDenial(context, request,
                resourceInfo(RecordResource.class, AccessConditionRequestFilterTest.class.getDeclaredMethod("deferredMethod")), e);

        verify(request).setAttribute(ImageDeliverySupport.REQUEST_ATTRIBUTE_ERROR, e);
        verify(context, never()).abortWith(any());
    }

    /**
     * @see AccessConditionRequestFilter#isDeferred(ResourceInfo)
     * @verifies only defer for image resources that evaluate the stored denial
     */
    @Test
    void isDeferred_shouldOnlyDeferForImageResourcesThatEvaluateTheStoredDenial() {
        Reflections reflections = new Reflections("io.goobi.viewer.api.rest", Scanners.TypesAnnotated, Scanners.MethodsAnnotated);
        Set<Class<?>> boundClasses = new HashSet<>(reflections.getTypesAnnotatedWith(AccessConditionBinding.class, true));
        reflections.getMethodsAnnotatedWith(AccessConditionBinding.class).forEach(m -> boundClasses.add(m.getDeclaringClass()));
        boundClasses.remove(AccessConditionRequestFilter.class);

        for (Class<?> boundClass : boundClasses) {
            boolean deferred = boundClass.isAnnotationPresent(DeferredAccessConditionCheck.class);
            for (Method method : boundClass.getDeclaredMethods()) {
                deferred |= method.isAnnotationPresent(DeferredAccessConditionCheck.class);
            }
            // A deferring resource that does not evaluate ImageDeliverySupport.REQUEST_ATTRIBUTE_ERROR would serve denied content. Resources
            // deliver through an ImageDeliverySupport field, which throws the stored denial before any content is read.
            boolean usesDeliverySupport = Arrays.stream(boundClass.getDeclaredFields())
                    .anyMatch(f -> ImageDeliverySupport.class.isAssignableFrom(f.getType()));
            assertTrue(!deferred || usesDeliverySupport,
                    boundClass.getName() + " defers access checks but does not deliver through ImageDeliverySupport");
        }
        assertFalse(AccessConditionRequestFilter.isDeferred(resourceInfo(ObjectResource.class, null)));
        assertTrue(AccessConditionRequestFilter.isDeferred(resourceInfo(DeferringResource.class, null)));
    }
}
