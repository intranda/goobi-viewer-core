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
package io.goobi.viewer.api.rest.media;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Describes the kinds of files the viewer delivers, together with the Solr fields that list their names and the folders they are stored in.
 */
public enum MediaFileKind {

    PAGE_IMAGE(imageFields(), single(Configuration::getMediaFolder), true, false, false, true),
    PAGE_PDF(imageFields(), single(Configuration::getMediaFolder), true, true, false, true),
    ALTO(List.of(SolrConstants.FILENAME_ALTO_SHORT), c -> List.of(c.getAltoCrowdsourcingFolder(), c.getAltoFolder()), true, false, false, true),
    PLAINTEXT(List.of(SolrConstants.FILENAME_FULLTEXT_SHORT, SolrConstants.FILENAME_FULLTEXT),
            c -> List.of(c.getFulltextCrowdsourcingFolder(), c.getFulltextFolder()), true, false, false, true),
    TEI(List.of(), single(Configuration::getTeiFolder), false, false, false, true),
    CMDI(List.of(), single(Configuration::getCmdiFolder), false, false, false, true),
    TRANSCRIPT_JSON(List.of(SolrConstants.FILENAME_JSON), single(Configuration::getTranscriptFolder), true, false, false, true),
    TRANSCRIPT_VTT(List.of(SolrConstants.FILENAME_VTT), single(Configuration::getVttFolder), true, false, false, true),
    SOURCE(List.of(), single(Configuration::getOrigContentFolder), false, false, false, true),
    /**
     * Media file offered for download: the main file of a document or one of its image, audio and video format files. The sandboxed html
     * file is left out: it is only shown in a sandbox and must not be delivered as a page of the viewer's own origin.
     */
    MEDIA_DOWNLOAD(Stream.concat(imageFields().stream(), Stream.of(SolrConstants.FILENAME_MPEG, SolrConstants.FILENAME_MPEG3,
            SolrConstants.FILENAME_OGG, SolrConstants.FILENAME_MP4, SolrConstants.FILENAME_WEBM)).toList(), single(Configuration::getMediaFolder),
            true, false, false, true),
    AUDIO(List.of(SolrConstants.FILENAME, SolrConstants.FILENAME_MPEG, SolrConstants.FILENAME_MPEG3,
            SolrConstants.FILENAME_OGG), single(Configuration::getMediaFolder),
            true, false, false, true),
    VIDEO(List.of(SolrConstants.FILENAME, SolrConstants.FILENAME_MP4, SolrConstants.FILENAME_WEBM, SolrConstants.FILENAME_OGG),
            single(Configuration::getMediaFolder), true, false, false, true),
    OBJECT_3D(List.of(SolrConstants.FILENAME), single(Configuration::getMediaFolder), true, false, false, true),
    OBJECT_3D_AUX(List.of(), single(Configuration::getMediaFolder), false, false, true, true),
    EXTERNAL_RESOURCE(List.of(), c -> List.of(c.getDownloadFolder("resource")), false, false, true, true),
    MEI(List.of(), c -> List.of("mei"), false, false, false, true),
    /** CMS media image handed to the content server. */
    CMS_MEDIA(List.of(), single(Configuration::getCmsMediaFolder), false, false, false, false),
    /** CMS media file the viewer streams itself (pdf, svg, ico, webp, html, audio and video); stored in the same folder as {@link #CMS_MEDIA}. */
    CMS_MEDIA_FILE(List.of(), single(Configuration::getCmsMediaFolder), false, false, false, false),
    TEMP_MEDIA(List.of(), single(Configuration::getTempMediaFolder), false, false, false, false),
    /** Avatar image of a user; the request names the user id, not the file (see {@link MediaFileResolver#resolve(MediaRequest)}). */
    AVATAR(List.of(), single(Configuration::getUserAvatarFolder), false, false, false, false),
    EXTERNAL_IMAGE(List.of(), c -> List.of(), false, false, false, false);

    private final List<String> indexFields;
    private final Function<Configuration, List<String>> folders;
    private final boolean indexed;
    private final boolean multiFile;
    private final boolean multiSegment;
    private final boolean recordScoped;

    MediaFileKind(List<String> indexFields, Function<Configuration, List<String>> folders, boolean indexed, boolean multiFile,
            boolean multiSegment, boolean recordScoped) {
        this.indexFields = indexFields;
        this.folders = folders;
        this.indexed = indexed;
        this.multiFile = multiFile;
        this.multiSegment = multiSegment;
        this.recordScoped = recordScoped;
    }

    private static Function<Configuration, List<String>> single(Function<Configuration, String> folder) {
        return c -> List.of(folder.apply(c));
    }

    private static List<String> imageFields() {
        return Stream.concat(Stream.of(SolrConstants.FILENAME),
                Stream.of("tif", "jpg", "png", "gif", "jp2").map(AccessConditionUtils::getImageFileNameField)).toList();
    }

    /**
     * Returns whether the file names of this kind are listed in the Solr index.
     *
     * @return true if the names of files of this kind can be looked up in the index
     */
    public boolean indexed() {
        return indexed;
    }

    /**
     * Returns whether one request for this kind can be answered by several files.
     *
     * @return true for kinds that deliver more than one file per file name
     */
    public boolean multiFile() {
        return multiFile;
    }

    /**
     * Returns whether the file name of this kind can consist of several path segments.
     *
     * @return true if the file name may contain subfolders
     */
    public boolean multiSegment() {
        return multiSegment;
    }

    /**
     * Returns the Solr fields that list the file names of this kind.
     *
     * @return the index fields; empty if the kind is not indexed
     * @should list fields from indexer for each indexed kind
     * @should be empty for non indexed kinds
     */
    public List<String> indexFields() {
        return indexFields;
    }

    /**
     * Returns the names of the data folders that contain files of this kind, in search order.
     *
     * @param config the viewer configuration that provides the folder names
     * @return the folder names, the preferred folder first
     * @should return configured folders in order
     */
    public List<String> folderNames(Configuration config) {
        return folders.apply(config);
    }

    /**
     * Returns the rules client-supplied names of this kind are canonicalized with.
     *
     * @return {@link MediaFileName.Profile#STRICT} for kinds whose files are handed to the content server (images and page pdfs);
     *         {@link MediaFileName.Profile#FILE} for kinds whose files the viewer reads and delivers itself
     * @should be strict only for kinds delivered through the content server
     */
    public MediaFileName.Profile canonicalizationProfile() {
        return switch (this) {
            case PAGE_IMAGE, PAGE_PDF, CMS_MEDIA, TEMP_MEDIA, AVATAR, EXTERNAL_IMAGE -> MediaFileName.Profile.STRICT;
            default -> MediaFileName.Profile.FILE;
        };
    }

    /**
     * Returns whether files of this kind belong to a record.
     *
     * @return false for kinds that are not stored below a record identifier
     */
    public boolean recordScoped() {
        return recordScoped;
    }
}
