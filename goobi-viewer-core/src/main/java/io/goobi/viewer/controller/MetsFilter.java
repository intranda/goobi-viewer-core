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
package io.goobi.viewer.controller;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Document;
import org.jdom2.JDOMException;
import org.jdom2.transform.XSLTransformException;
import org.jdom2.transform.XSLTransformer;

import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.enterprise.context.ContextNotActiveException;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Removes metadata that is not meant to leave the viewer from METS source files before they are delivered to users.
 * <p>
 * The rules are defined by the stylesheet {@value #STYLESHEET_FILE_NAME} in the local configuration folder (the shipped version removes all
 * elements marked {@code shareable="no"} and all references to the PRESENTATION file group). Every route that delivers record source files to
 * users must use this class, so that the routes apply the same rules.
 */
public final class MetsFilter {

    private static final Logger logger = LogManager.getLogger(MetsFilter.class);

    /** File name of the filter stylesheet in the local configuration folder. */
    public static final String STYLESHEET_FILE_NAME = "METS_filter.xsl";

    private MetsFilter() {
    }

    /**
     * Checks whether a source file of the given format must be filtered before it is delivered to the given user.
     * <p>
     * METS and METS_MARC files are filtered for everyone except superusers. A missing format counts as METS, because such records are served from
     * the METS folder.
     *
     * @param format source document format of the record ({@link SolrConstants#SOURCEDOCFORMAT}); may be null
     * @param user current user; may be null
     * @return true if the file must be filtered; false otherwise
     * @should return true for METS if user is null
     * @should return true for METS_MARC if user is not superuser
     * @should return true if format is blank or lower case
     * @should return false if user is superuser
     * @should return false for formats other than METS
     */
    public static boolean isFilterRequired(String format, User user) {
        if (user != null && user.isSuperuser()) {
            return false;
        }
        if (StringUtils.isBlank(format)) {
            return true;
        }
        String upperCaseFormat = format.trim().toUpperCase(Locale.ROOT);
        return SolrConstants.SOURCEDOCFORMAT_METS.equals(upperCaseFormat) || SolrConstants.SOURCEDOCFORMAT_METS_MARC.equals(upperCaseFormat);
    }

    /**
     * Checks whether a source file of the given format must be filtered before it is delivered to the user of the given request's session.
     *
     * @param format source document format of the record ({@link SolrConstants#SOURCEDOCFORMAT}); may be null
     * @param request current request; may be null
     * @return true if the file must be filtered; false otherwise
     * @see #isFilterRequired(String, User)
     */
    public static boolean isFilterRequired(String format, HttpServletRequest request) {
        return isFilterRequired(format, getSessionUser(request));
    }

    /**
     * Reads the given METS file and removes restricted metadata from it.
     * <p>
     * Fails closed: if the stylesheet is missing or the transformation fails, an exception is thrown. Callers must then deliver nothing, never the
     * unfiltered file.
     *
     * @param metsFile METS file to filter
     * @return filtered METS document
     * @throws IOException if the file or the stylesheet cannot be read, or the transformation fails
     * @should remove elements marked as not shareable
     * @should remove references to presentation files
     * @should throw IOException if stylesheet is missing
     */
    public static Document filter(Path metsFile) throws IOException {
        Document metsDoc;
        try {
            metsDoc = XmlTools.readXmlFile(metsFile);
        } catch (JDOMException e) {
            throw new IOException("Cannot parse METS file " + metsFile.getFileName() + ": " + e.getMessage(), e);
        }
        return filter(metsDoc);
    }

    /**
     * Removes restricted metadata from the given METS document.
     *
     * @param metsDoc METS document to filter
     * @return filtered METS document
     * @throws IOException if the stylesheet cannot be read or the transformation fails
     */
    static Document filter(Document metsDoc) throws IOException {
        Path stylesheet = Paths.get(DataManager.getInstance().getConfiguration().getConfigLocalPath(), STYLESHEET_FILE_NAME);
        try (InputStream in = Files.newInputStream(stylesheet)) {
            Document filtered = new XSLTransformer(in).transform(metsDoc);
            if (filtered == null) {
                throw new IOException("METS filter returned no document");
            }
            return filtered;
        } catch (XSLTransformException e) {
            throw new IOException("METS filter failed: " + e.getMessage(), e);
        }
    }

    /**
     * Returns the logged-in user of the given request's session, without creating a session.
     *
     * @param request current request; may be null
     * @return the logged-in user; null if there is none
     */
    static User getSessionUser(HttpServletRequest request) {
        User user = request != null ? BeanUtils.getUserFromSession(request.getSession(false)) : null;
        if (user == null) {
            try {
                UserBean userBean = BeanUtils.getUserBean();
                if (userBean != null) {
                    user = userBean.getUser();
                }
            } catch (ContextNotActiveException e) {
                logger.trace("Cannot access bean method from different thread: UserBean.getUser()");
            }
        }
        return user;
    }
}
