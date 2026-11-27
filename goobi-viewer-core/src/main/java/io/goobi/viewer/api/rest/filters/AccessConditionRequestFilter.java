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

import java.io.IOException;
import java.lang.reflect.Method;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.intranda.api.annotation.oa.ImageResource;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.api.rest.bindings.AccessConditionBinding;
import io.goobi.viewer.api.rest.bindings.DeferredAccessConditionCheck;
import io.goobi.viewer.api.rest.model.ErrorMessage;
import io.goobi.viewer.api.rest.resourcebuilders.ImageDeliverySupport;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.MediaDeliveryHandlers;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.servlets.utils.ServletUtils;
import jakarta.annotation.Priority;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.ext.Provider;

/**
 * JAX-RS request filter that checks access conditions for image and IIIF endpoints.
 * <p>
 * Requests must have set the request attribute {@link FilterTools#ATTRIBUTE_PI} and {@link #REQUIRED_PRIVILEGE} to appropriate values for the filter
 * to work properly. Additionally {@link FilterTools#ATTRIBUTE_LOGID} and {@link FilterTools#ATTRIBUTE_FILENAME} may be set in the request to check
 * access to specific files or child documents.
 *
 * <p>
 * A denied request is answered with 403, unless the matched resource class or method carries {@link DeferredAccessConditionCheck}: then the denial is
 * stored in the request attribute {@link ImageResource#REQUEST_ATTRIBUTE_ERROR} for the resource to evaluate.
 */
@Provider
@AccessConditionBinding
@Priority(Priorities.AUTHORIZATION)
public class AccessConditionRequestFilter implements ContainerRequestFilter {

    /**
     * Privilege name required for accessing a resource.
     */
    public static final String REQUIRED_PRIVILEGE = "requiredPrivilege";

    private static final Logger logger = LogManager.getLogger(AccessConditionRequestFilter.class);

    @Context
    private HttpServletRequest servletRequest;
    @Context
    private HttpServletResponse servletResponse;
    @Context
    private ResourceInfo resourceInfo;

    /** {@inheritDoc} */
    @Override
    public void filter(ContainerRequestContext request) throws IOException {

        try {
            String pi = (String) servletRequest.getAttribute(FilterTools.ATTRIBUTE_PI);
            String logid = (String) servletRequest.getAttribute(FilterTools.ATTRIBUTE_LOGID);
            String filename = (String) servletRequest.getAttribute(FilterTools.ATTRIBUTE_FILENAME);

            // Use the session independent checks: going through the session scoped ImageDeliveryBean would create a session per request
            if (StringUtils.isBlank(filename)
                    || !MediaDeliveryHandlers.isUnrestrictedUrl(filename, ServletUtils.getServletPathWithHostAsUrlFromRequest(servletRequest),
                            DataManager.getInstance().getConfiguration())) {
                filterForAccessConditions(servletRequest, pi, logid, filename);
                if (!FilterTools.checkForConcurrentViewLimit(pi, servletRequest)) {
                    throw new ServiceNotAllowedException("Serving resource not allowed: View limit exceeded for pi " + pi);
                }
            }
        } catch (ServiceNotAllowedException e) {
            handleDenial(request, servletRequest, resourceInfo, e);
        }
    }

    /**
     * Rejects the request with 403, or hands the denial on to the resource if it defers access checks.
     *
     * @param request JAX-RS request context to abort
     * @param servletRequest HTTP servlet request to store a deferred denial in
     * @param resourceInfo matched resource class and method
     * @param e the denial
     * @should abort with 403 if resource does not defer access checks
     * @should store denial in request attribute if resource class defers access checks
     * @should store denial in request attribute if resource method defers access checks
     */
    static void handleDenial(ContainerRequestContext request, HttpServletRequest servletRequest, ResourceInfo resourceInfo,
            ServiceNotAllowedException e) {
        if (isDeferred(resourceInfo)) {
            servletRequest.setAttribute(ImageDeliverySupport.REQUEST_ATTRIBUTE_ERROR, e);
        } else {
            request.abortWith(Response.status(Status.FORBIDDEN)
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ErrorMessage(Status.FORBIDDEN.getStatusCode(), e))
                    .build());
        }
    }

    /**
     * Checks whether the matched resource class or method carries {@link DeferredAccessConditionCheck}.
     *
     * @param resourceInfo matched resource class and method; may be null
     * @return true if the resource evaluates access denials itself; false otherwise
     * @should only defer for image resources that evaluate the stored denial
     */
    static boolean isDeferred(ResourceInfo resourceInfo) {
        if (resourceInfo == null) {
            return false;
        }
        Method method = resourceInfo.getResourceMethod();
        if (method != null && method.isAnnotationPresent(DeferredAccessConditionCheck.class)) {
            return true;
        }
        Class<?> resourceClass = resourceInfo.getResourceClass();
        return resourceClass != null && resourceClass.isAnnotationPresent(DeferredAccessConditionCheck.class);
    }

    /**
     * @param request HTTP servlet request
     * @param pi persistent identifier of the record
     * @param logid logical structure ID of the element
     * @param inContentFileName content file name to check access for; may contain several file names separated by
     *            {@link FilterTools#FILE_NAME_SEPARATOR}, all of which must be accessible
     * @throws ServiceNotAllowedException
     * @should grant access to page range if all files granted
     * @should deny access to page range if any file denied
     */
    static void filterForAccessConditions(HttpServletRequest request, String pi, String logid, final String inContentFileName)
            throws ServiceNotAllowedException {
        // logger.trace("filterForAccessConditions: {}", request.getSession().getId()); //NOSONAR Debug
        String contentFileName = StringTools.decodeUrl(inContentFileName);
        if (StringUtils.isNotBlank(contentFileName) && contentFileName.endsWith(FilenameUtils.EXTENSION_SEPARATOR_STR)) {
            contentFileName = contentFileName.substring(0, contentFileName.length() - FilenameUtils.EXTENSION_SEPARATOR_STR.length());
        }
        // Without a record identifier no access condition can be checked: deny (also for thumbnails) instead of failing with a NPE
        if (StringUtils.isBlank(pi)) {
            throw new ServiceNotAllowedException("Serving this resource is currently impossible Because no persistent identifier is given");
        }
        boolean access = false;
        try {
            if (FilterTools.isThumbnail(request)) {
                access = AccessConditionUtils
                        .checkAccessPermissionForThumbnail(request.getSession(false), pi, contentFileName, NetTools.getIpAddress(request))
                        .isGranted();
                // logger.trace("Checked thumbnail access: {}/{}: {}", pi, contentFileName, access); //NOSONAR Debug
            } else {
                RequiredPrivileges requiredPrivileges = getRequiredPrivilegeSet(request);
                if (StringUtils.isBlank(pi)) {
                    throw new ServiceNotAllowedException("Serving this resource is currently impossible Because no persistent identifier is given");
                } else if (StringUtils.isNotBlank(contentFileName)) {
                    // Privileges may depend on the DOCTYPE of the document listing the file, which is resolved by the access check query itself.
                    // Page range PDFs request several files at once, all of which must be accessible.
                    HttpSession session = request.getSession(false);
                    String ipAddress = NetTools.getIpAddress(request);
                    access = FilterTools.isGrantedForAllFiles(FilterTools.splitFileNames(contentFileName),
                            fileName -> AccessConditionUtils.checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, pi, fileName,
                                    requiredPrivileges, ipAddress, null));
                } else {
                    // No file, so the record's (or logical element's) default privileges apply
                    access = FilterTools.isGrantedForAllPrivileges(requiredPrivileges.getPrivileges(null),
                            privilege -> AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(pi, logid, privilege, request));
                }
            }
        } catch (IndexUnreachableException | DAOException e) {
            throw new ServiceNotAllowedException("Serving this resource is currently impossible due to " + e.toString());
        } catch (RecordNotFoundException e) {
            throw new ServiceNotAllowedException("Serving this resource is currently impossible because the record could not be found");
        }
        if (!access) {
            throw new ServiceNotAllowedException("Serving this resource is restricted due to access conditions");
        }
    }

    /**
     * Reads attribute {@link #REQUIRED_PRIVILEGE} from request and return it as String array. If the attribute doesn't exist, return an empty array.
     * If the attribute is a {@link RequiredPrivileges} instance, its default privileges are returned.
     *
     * @param request HTTP servlet request carrying the privilege attribute
     * @return Required privileges as {@link String}[]
     */
    public static String[] getRequiredPrivileges(HttpServletRequest request) {
        Object privileges = request.getAttribute(REQUIRED_PRIVILEGE);
        if (privileges == null) {
            return new String[0];
        } else if (privileges instanceof RequiredPrivileges requiredPrivileges) {
            return requiredPrivileges.getPrivileges(null);
        } else if (privileges.getClass().isArray()) {
            return (String[]) privileges;
        } else {
            return new String[] { privileges.toString() };
        }
    }

    /**
     * Reads attribute {@link #REQUIRED_PRIVILEGE} from request. The attribute may either be a {@link RequiredPrivileges} instance (if the required
     * privileges depend on the document type of the requested file), a String array or a single privilege name.
     *
     * @param request HTTP servlet request carrying the privilege attribute
     * @return {@link RequiredPrivileges}; requiring {@link IPrivilegeHolder#PRIV_LIST} if the attribute doesn't exist
     * @should return attribute if it is a required privileges instance
     * @should wrap plain privilege attributes
     * @should fall back to list privilege if attribute missing
     */
    public static RequiredPrivileges getRequiredPrivilegeSet(HttpServletRequest request) {
        if (request.getAttribute(REQUIRED_PRIVILEGE) instanceof RequiredPrivileges requiredPrivileges) {
            return requiredPrivileges;
        }
        String[] privileges = getRequiredPrivileges(request);
        return RequiredPrivileges.of(privileges.length > 0 ? privileges : new String[] { IPrivilegeHolder.PRIV_LIST });
    }

}
