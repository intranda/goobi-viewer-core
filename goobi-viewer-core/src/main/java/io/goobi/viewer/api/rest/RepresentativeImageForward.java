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
package io.goobi.viewer.api.rest;

import java.util.Collections;
import java.util.regex.Pattern;

import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.ws.rs.BadRequestException;

/**
 * Shared helpers for the representative-image endpoints ({@code /records/{pi}/representative/…}) of the v1 and v2 REST API, which resolve the
 * record's representative image and forward the request internally to the regular image resource.
 * <p>
 * The forward target is a path string that {@code ServletRequest#getRequestDispatcher(String)} splits at the first {@code ?} into path and
 * query string, and whose path it decodes once more. Client values must therefore never reach it unchecked: the IIIF parameters are validated
 * against a character whitelist, and {@link AbstractApiUrlManager.ApiPath#params(Object...)} percent-encodes all values.
 */
public final class RepresentativeImageForward {

    /** Characters allowed in the IIIF region and size parameters (e.g. {@code full}, {@code 0,0,100,100}, {@code pct:12.5}, {@code !200,200}). */
    static final Pattern REGION_SIZE_PATTERN = Pattern.compile("^(?!\\.+$)[A-Za-z0-9,.!:^-]{1,100}$");
    /** Allowed IIIF rotation values (e.g. {@code 0}, {@code 90.5}, {@code !180}). */
    static final Pattern ROTATION_PATTERN = Pattern.compile("^(?!\\.+$)[0-9.!-]{1,20}$");
    /** Allowed IIIF quality values (e.g. {@code default}, {@code gray}). */
    static final Pattern QUALITY_PATTERN = Pattern.compile("^[A-Za-z]{1,20}$");
    /** Allowed image format extensions (e.g. {@code jpg}, {@code png}). */
    static final Pattern FORMAT_PATTERN = Pattern.compile("^[A-Za-z0-9]{1,10}$");

    private RepresentativeImageForward() {
        // Static utility
    }

    /**
     * Checks the IIIF image request parameters before they are inserted into an internal forward URL.
     *
     * @param region IIIF region
     * @param size IIIF size
     * @param rotation IIIF rotation
     * @param quality IIIF quality
     * @param format image format
     * @throws BadRequestException (HTTP 400) if any parameter contains characters outside the IIIF parameter syntax
     * @should accept valid iiif parameters
     * @should throw BadRequestException if a parameter contains a query or path delimiter
     * @should throw BadRequestException if a parameter is a dot segment
     * @should throw BadRequestException if a parameter is null or empty
     */
    public static void requireValidImageParameters(String region, String size, String rotation, String quality, String format) {
        if (!matches(REGION_SIZE_PATTERN, region) || !matches(REGION_SIZE_PATTERN, size) || !matches(ROTATION_PATTERN, rotation)
                || !matches(QUALITY_PATTERN, quality) || !matches(FORMAT_PATTERN, format)) {
            throw new BadRequestException("Invalid IIIF image request parameters");
        }
    }

    private static boolean matches(Pattern pattern, String value) {
        return value != null && pattern.matcher(value).matches();
    }

    /**
     * Last line of defence before {@code getRequestDispatcher}: the forward URL must not contain a query string, fragment, path parameters or
     * dot segments, and must start with the expected prefix.
     *
     * @param forwardUrl internal forward URL
     * @param expectedPrefix path prefix the forward URL must start with
     * @return the unchanged forward URL
     * @throws BadRequestException if the forward URL could leave the intended resource
     * @should return forward url if safe
     * @should throw BadRequestException if forward url contains query string or dot segment
     * @should throw BadRequestException if forward url does not start with expected prefix
     */
    public static String requireSafeForwardUrl(String forwardUrl, String expectedPrefix) {
        if (forwardUrl == null || !forwardUrl.startsWith(expectedPrefix) || forwardUrl.indexOf('?') >= 0 || forwardUrl.indexOf('#') >= 0
                || forwardUrl.indexOf(';') >= 0 || forwardUrl.indexOf('\\') >= 0) {
            throw new BadRequestException("Invalid image request");
        }
        for (String segment : forwardUrl.split("/")) {
            if (".".equals(segment) || "..".equals(segment)) {
                throw new BadRequestException("Invalid image request");
            }
        }
        return forwardUrl;
    }

    /**
     * Returns the file name of the representative image of the given record: the Solr {@code THUMBNAIL} value of the record, or the file name of
     * its first page.
     *
     * @param pi persistent identifier of the record (already validated)
     * @return representative image file name; an empty string if the record has no pages
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws ContentNotFoundException if no record with the given identifier exists
     */
    public static String getRepresentativeFilename(String pi) throws PresentationException, IndexUnreachableException, ContentNotFoundException {
        // The image resource the request is forwarded to checks access to the image
        IndexAccess index = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP);
        SolrDocument doc = index.getDocumentByPI(pi);
        if (doc == null) {
            throw new ContentNotFoundException("No record found with identifier " + pi);
        }
        if (doc.containsKey(SolrConstants.THUMBNAIL)) {
            return (String) doc.getFieldValue(SolrConstants.THUMBNAIL);
        }
        SolrDocumentList docs = index.search("+" + SolrConstants.PI_TOPSTRUCT + ":" + ClientUtils.escapeQueryChars(pi) + " +" + SolrConstants.DOCTYPE
                + ":PAGE +" + SolrConstants.ORDER + ":1", Collections.singletonList(SolrConstants.FILENAME));
        if (docs != null && !docs.isEmpty()) {
            return (String) docs.get(0).getFieldValue(SolrConstants.FILENAME);
        }

        return "";
    }
}
