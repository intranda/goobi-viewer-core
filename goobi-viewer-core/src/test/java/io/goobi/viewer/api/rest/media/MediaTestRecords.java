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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.imaging.IIIFUrlHandler;
import io.goobi.viewer.controller.imaging.ImageHandler;

/**
 * Holds the identifiers and file names of the synthetic media test records in the test index.
 *
 * <p>All records carry the otherwise unused collection <code>mediatest</code>. Their data files live under
 * <code>1/&lt;folder&gt;/&lt;pi&gt;/</code> of the test index data folders ({@link io.goobi.viewer.TestSolr#dataDir()}).
 */
public final class MediaTestRecords {

    /** Open access record with one page per special file name, ALTO, plain text, TEI, source file, transcripts and a download resource. */
    public static final String OPEN_PI = "mediatest_open";
    /** Record with the same structure as {@link #OPEN_PI} but three pages and an access condition anonymous users do not satisfy. */
    public static final String RESTRICTED_PI = "mediatest_restricted";
    /** Record whose indexed file name ({@link #NAME_FALLBACK_INDEXED}) differs from the file on disk ({@link #NAME_FALLBACK_DISK}). */
    public static final String FALLBACK_PI = "mediatest_fallback";
    /** Record with one video page (MP4, WebM) and one audio page (MP3, Ogg). */
    public static final String AV_PI = "mediatest_av";
    /** Record with one OBJ model page and its companion folder (material, texture). */
    public static final String OBJECT_PI = "mediatest_3d";
    /** Group (series) with an own group thumbnail; its second volume is restricted. */
    public static final String GROUP_PI = "mediatest_group";
    /** Open volume of {@link #GROUP_PI}; carries the group thumbnail {@link #NAME_GROUP_THUMBNAIL}. */
    public static final String GROUP_VOLUME_OPEN_PI = "mediatest_group_v1";
    /** Restricted volume of {@link #GROUP_PI}. */
    public static final String GROUP_VOLUME_RESTRICTED_PI = "mediatest_group_v2";
    /** Moving wall record whose public release date lies in the past. */
    public static final String MOVINGWALL_EXPIRED_PI = "mediatest_movingwall_a";
    /** Moving wall record whose public release date lies in the future. */
    public static final String MOVINGWALL_ACTIVE_PI = "mediatest_movingwall_b";

    /** Access condition of the restricted records; a licence type of the test database without privileges for anonymous users. */
    public static final String RESTRICTED_ACCESS_CONDITION = "license type 3 name";
    /** Access condition of the moving wall records; a moving wall licence type of the test database. */
    public static final String MOVINGWALL_ACCESS_CONDITION = "moving wall";

    public static final String NAME_SPACE = "seite 01.jpg";
    public static final String NAME_LEADING_SPACE = " 00000002.jpg";
    public static final String NAME_COMMA = "a,b_03.jpg";
    public static final String NAME_PARENS = "s (4).jpg";
    public static final String NAME_UMLAUT = "Übersicht_05.jpg";
    public static final String NAME_APOS = "l'image_06.jpg";
    public static final String NAME_AT = "x@7.jpg";
    public static final String NAME_EQ = "SF=08.jpg";
    public static final String NAME_BANG = "nein!_09.jpg";
    public static final String NAME_AMP = "a&b_10.jpg";
    public static final String NAME_PLUS = "03+04_11.jpg";
    public static final String NAME_DOTDOT = "00000012..jpg";
    /** Real animated GIF. */
    public static final String NAME_GIF = "anim_13.gif";
    /** JPEG content behind a .gif file name. */
    public static final String NAME_FAKE_GIF = "fake_14.gif";
    public static final String NAME_TIF = "00000015.tif";
    /** Name of page 16 of {@link #OPEN_PI}: listed in the METS and indexed, but without any file on disk. */
    public static final String NAME_MISSING_ON_DISK = "fehlt_99.jpg";

    /** File in the media folder of {@link #OPEN_PI} that is not listed in the index. */
    public static final String NAME_ON_DISK_NOT_INDEXED = "nicht_im_index.jpg";

    /** Page file names of {@link #OPEN_PI} with a file on disk, in page order (page 1 first); page 16 is {@link #NAME_MISSING_ON_DISK}. */
    public static final List<String> OPEN_PAGE_NAMES = List.of(NAME_SPACE, NAME_LEADING_SPACE, NAME_COMMA, NAME_PARENS, NAME_UMLAUT, NAME_APOS,
            NAME_AT, NAME_EQ, NAME_BANG, NAME_AMP, NAME_PLUS, NAME_DOTDOT, NAME_GIF, NAME_FAKE_GIF, NAME_TIF);
    /** Page file names of {@link #RESTRICTED_PI} in page order. */
    public static final List<String> RESTRICTED_PAGE_NAMES = List.of(NAME_SPACE, NAME_LEADING_SPACE, NAME_COMMA);

    /** Original file in the source folder of {@link #OPEN_PI} and {@link #RESTRICTED_PI}. */
    public static final String NAME_SOURCE_FILE = "original.pdf";
    /** Download resource in the media folder of {@link #OPEN_PI} and {@link #RESTRICTED_PI}. */
    public static final String NAME_DOWNLOAD_RESOURCE = "beilage.pdf";
    /** JSON transcript of page 1 of {@link #OPEN_PI} and {@link #RESTRICTED_PI}. */
    public static final String NAME_TRANSCRIPT_JSON = "00000001.json";
    /** WebVTT transcript of page 1 of {@link #OPEN_PI} and {@link #RESTRICTED_PI}. */
    public static final String NAME_TRANSCRIPT_VTT = "00000001.vtt";

    /** File name of {@link #FALLBACK_PI} as indexed. */
    public static final String NAME_FALLBACK_INDEXED = "00000001.tif";
    /** File name of {@link #FALLBACK_PI} on disk. */
    public static final String NAME_FALLBACK_DISK = "00000001.jpg";

    public static final String NAME_VIDEO_MP4 = "clip.mp4";
    public static final String NAME_VIDEO_WEBM = "clip.webm";
    public static final String NAME_AUDIO_MP3 = "ton.mp3";
    public static final String NAME_AUDIO_OGG = "ton.ogg";

    public static final String NAME_OBJECT = "modell.obj";
    /** Companion folder of {@link #NAME_OBJECT} inside the media folder. */
    public static final String NAME_OBJECT_FOLDER = "modell";
    public static final String NAME_OBJECT_MATERIAL = "modell.mtl";
    public static final String NAME_OBJECT_TEXTURE = "textur.jpg";

    /** Page image of the single page records (group volumes, moving wall records). */
    public static final String NAME_SINGLE_PAGE = "00000001.jpg";
    /** Group thumbnail in the media folder of {@link #GROUP_VOLUME_OPEN_PI}. */
    public static final String NAME_GROUP_THUMBNAIL = "gruppe.jpg";

    /** IIIF image request suffix: region, size, rotation, quality and format. */
    private static final Pattern IIIF_IMAGE_SUFFIX = Pattern.compile("^/([^/]+)/([^/]+)/([^/]+)/([^/.]+)\\.([^/.]+)$");

    private MediaTestRecords() {
    }

    /**
     * Builds the API url of a record image the way the viewer builds it, relative to the REST API root.
     *
     * <p>IIIF image requests are built by {@link IIIFUrlHandler}, everything else is appended to the image base url that {@link ImageHandler}
     * builds for the image information, so that url generation and url resolution are tested together.
     *
     * @param pi record identifier
     * @param name file name as indexed
     * @param suffix part after the image base url, e.g. <code>/info.json</code>, <code>/full/max/0/default.jpg</code>, <code>/full.pdf</code>
     *            or an empty string for the image base url itself
     * @return url path starting with <code>/records/</code>
     */
    public static String imageUrl(String pi, String name, String suffix) {
        ApiUrls urls = new ApiUrls("");
        Matcher iiif = IIIF_IMAGE_SUFFIX.matcher(suffix);
        if (iiif.matches()) {
            return new IIIFUrlHandler(urls).getIIIFImageUrl(name, pi, iiif.group(1), iiif.group(2), iiif.group(3), iiif.group(4), iiif.group(5));
        }
        String infoUrl = new ImageHandler(urls).getImageUrl(null, pi, name, name);
        return infoUrl.substring(0, infoUrl.length() - ApiUrls.RECORDS_FILES_IMAGE_INFO.length()) + suffix;
    }
}
