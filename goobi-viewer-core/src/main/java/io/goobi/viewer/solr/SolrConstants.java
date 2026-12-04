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
package io.goobi.viewer.solr;

import java.util.Locale;

import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import io.goobi.viewer.messages.ViewerResourceBundle;

/**
 * Provides constants for Lucene in alphabetical order.
 */
public final class SolrConstants {

    /**
     * Enum representing values of the Solr field DOCTYPE.
     */
    public enum DocType {
        ACCESSDENIED,
        ARCHIVE, // EAD archive
        DOCSTRCT,
        PAGE,
        METADATA, // grouped metadata
        EVENT, // LIDO event
        UGC, // user-generated content
        ANNOTATION, // web annotation (file + Solr document)
        GROUP, // convolute/series
        DOWNLOAD_RESOURCE;

        /**
         *
         * @param name the string name to look up
         * @return {@link DocType} matching name
         * @should return correct type
         */
        public static DocType getByName(String name) {
            if (name != null) {
                for (DocType type : DocType.values()) {
                    if (type.name().equals(name)) {
                        return type;
                    }
                }
            }

            return null;
        }

        public String getLabel(Locale locale) {
            return ViewerResourceBundle.getTranslation(new StringBuilder("doctype_").append(name()).toString(), locale);
        }
    }

    /**
     * Enum representing values of the Solr field METADATATYPE.
     */
    public enum MetadataGroupType {
        PERSON,
        CORPORATION,
        CONFERENCE,
        LOCATION,
        SUBJECT,
        ORIGININFO,
        RECORD,
        SHAPE,
        CITATION,
        OTHER;

        /**
         *
         * @param name the string name to look up
         * @return {@link MetadataGroupType} matching name
         */
        public static MetadataGroupType getByName(String name) {
            if (name != null) {
                for (MetadataGroupType type : MetadataGroupType.values()) {
                    if (type.name().equals(name)) {
                        return type;
                    }
                }
            }

            return null;
        }
    }

    /** Constant <code>ACCESSCONDITION="ACCESSCONDITION"</code>. */
    public static final String ACCESSCONDITION = "ACCESSCONDITION";
    /** Constant <code>ACCESSCONDITION_CONCURRENTUSE="ACCESSCONDITION_CONCURRENTUSE"</code>. */
    public static final String ACCESSCONDITION_CONCURRENTUSE = "ACCESSCONDITION_CONCURRENTUSE";
    /** Constant <code>ACCESSCONDITION_PDF_PERCENTAGE_QUOTA="ACCESSCONDITION_PDF_PERCENTAGE_QUOTA"</code>. */
    public static final String ACCESSCONDITION_PDF_PERCENTAGE_QUOTA = "ACCESSCONDITION_PDF_PERCENTAGE_QUOTA";
    /** Constant <code>BOOKMARKS="BOOKMARKS"</code>. */
    public static final String BOOKMARKS = "BOOKMARKS"; // not an index field, just a constant
    /** Constant <code>CMS_TEXT_ALL="CMS_TEXT_ALL"</code>. */
    public static final String CMS_TEXT_ALL = "CMS_TEXT_ALL";
    /** Constant <code>CURRENTNO="CURRENTNO"</code>. */
    public static final String CURRENTNO = "CURRENTNO";
    /** Constant <code>CURRENTNOSORT="CURRENTNOSORT"</code>. */
    public static final String CURRENTNOSORT = "CURRENTNOSORT";
    /** Constant <code>DATAREPOSITORY="DATAREPOSITORY"</code>. */
    public static final String DATAREPOSITORY = "DATAREPOSITORY";
    /** Moving wall public release date. */
    public static final String DATE_PUBLICRELEASEDATE = "DATE_PUBLICRELEASEDATE";
    /** Constant <code>DATECREATED="DATECREATED"</code>. */
    public static final String DATECREATED = "DATECREATED";
    /** Constant <code>DATEDELETED="DATEDELETED"</code>. */
    public static final String DATEDELETED = "DATEDELETED";
    /** Constant <code>DATEINDEXED="DATEINDEXED"</code>. */
    public static final String DATEINDEXED = "DATEINDEXED";
    /** Constant <code>DATEUPDATED="DATEUPDATED"</code>. */
    public static final String DATEUPDATED = "DATEUPDATED";
    /** Constant <code>DEFAULT="DEFAULT"</code>. */
    public static final String DEFAULT = "DEFAULT";
    /** Constant <code>DC="DC"</code>. */
    public static final String DC = "DC";
    /** Reserved pseudo facet field for database-defined dynamic collections. Constant <code>DC_DYNAMIC="DC_DYNAMIC"</code>. */
    public static final String DC_DYNAMIC = "DC_DYNAMIC";
    /** Constant <code>DOCSTRCT="DOCSTRCT"</code>. */
    public static final String DOCSTRCT = "DOCSTRCT";
    /** Constant <code>DOCSTRCT_SUB="DOCSTRCT_SUB"</code>. */
    public static final String DOCSTRCT_SUB = "DOCSTRCT_SUB";
    /** Constant <code>DOCSTRCT_TOP="DOCSTRCT_TOP"</code>. */
    public static final String DOCSTRCT_TOP = "DOCSTRCT_TOP";
    /** Constant <code>DOCTYPE="DOCTYPE"</code>. */
    public static final String DOCTYPE = "DOCTYPE";
    /** Constant <code>DOWNLOAD_URL_EXTERNAL="MD2_DOWNLOAD_URL"</code>. */
    public static final String DOWNLOAD_URL_EXTERNAL = "MD2_DOWNLOAD_URL";
    /** Constant <code>EAD_NODE_ID="EAD_NODE_ID"</code>. */
    public static final String EAD_NODE_ID = "EAD_NODE_ID";
    /** Constant <code>EVENTDATE="EVENTDATE"</code>. */
    public static final String EVENTDATE = "EVENTDATE";
    /** Constant <code>EVENTDATESTART="EVENTDATESTART"</code>. */
    public static final String EVENTDATESTART = "EVENTDATESTART";
    /** Constant <code>EVENTDATEEND="EVENTDATEEND"</code>. */
    public static final String EVENTDATEEND = "EVENTDATEEND";
    /** Constant <code>EVENTTYPE="EVENTTYPE"</code>. */
    public static final String EVENTTYPE = "EVENTTYPE";
    /** Constant <code>IDDOC="IDDOC"</code>. */
    public static final String IDDOC = "IDDOC";
    /** Constant <code>IDDOC_OWNER="IDDOC_OWNER"</code>. */
    public static final String IDDOC_OWNER = "IDDOC_OWNER";
    /** Constant <code>IDDOC_PARENT="IDDOC_PARENT"</code>. */
    public static final String IDDOC_PARENT = "IDDOC_PARENT";
    /** Constant <code>IDDOC_TOPSTRUCT="IDDOC_TOPSTRUCT"</code>. */
    public static final String IDDOC_TOPSTRUCT = "IDDOC_TOPSTRUCT";
    /** Constant <code>FILEIDROOT="FILEIDROOT"</code>. */
    public static final String FILEIDROOT = "FILEIDROOT";
    /** Constant <code>FILENAME="FILENAME"</code>. */
    public static final String FILENAME = "FILENAME";
    /** Constant <code>FILENAME_ALTO="FILENAME_ALTO"</code>. */
    public static final String FILENAME_ALTO = "FILENAME_ALTO";
    /** Constant <code>FILENAME_ALTO_SHORT="FILENAME_ALTO_SHORT"</code>. */
    public static final String FILENAME_ALTO_SHORT = "FILENAME_ALTO_SHORT";
    /** Constant <code>FILENAME_FULLTEXT="FILENAME_FULLTEXT"</code>. */
    public static final String FILENAME_FULLTEXT = "FILENAME_FULLTEXT";
    /** Constant <code>FILENAME_FULLTEXT_SHORT="FILENAME_FULLTEXT_SHORT"</code>. */
    public static final String FILENAME_FULLTEXT_SHORT = "FILENAME_FULLTEXT_SHORT";
    /** Constant <code>FILENAME_HTML_SANDBOXED="FILENAME_HTML-SANDBOXED"</code>. */
    public static final String FILENAME_HTML_SANDBOXED = "FILENAME_HTML-SANDBOXED";
    /** Constant <code>FILENAME_MPEG="FILENAME_MPEG"</code>. */
    public static final String FILENAME_MPEG = "FILENAME_MPEG";
    /** Constant <code>FILENAME_MPEG3="FILENAME_MPEG3"</code>. */
    public static final String FILENAME_MPEG3 = "FILENAME_MPEG3";
    /** Constant <code>FILENAME_MP4="FILENAME_MP4"</code>. */
    public static final String FILENAME_MP4 = "FILENAME_MP4";
    /** Constant <code>FILENAME_OGG="FILENAME_OGG"</code>. */
    public static final String FILENAME_OGG = "FILENAME_OGG";
    /** Constant <code>FILENAME_MEI="FILENAME_MEI"</code>. */
    public static final String FILENAME_MEI = "FILENAME_MEI";
    /** Constant <code>FILENAME_JSON="FILENAME_JSON"</code>. File name of a JSON transcript (e.g. of a podcast episode). */
    public static final String FILENAME_JSON = "FILENAME_JSON";
    /** Constant <code>FILENAME_TEI="FILENAME_TEI"</code>. */
    public static final String FILENAME_TEI = "FILENAME_TEI";
    /** Constant <code>FILENAME_VTT="FILENAME_VTT"</code>. File name of a WebVTT transcript (e.g. of a podcast episode). */
    public static final String FILENAME_VTT = "FILENAME_VTT";
    /** Constant <code>FILENAME_WEBM="FILENAME_WEBM"</code>. */
    public static final String FILENAME_WEBM = "FILENAME_WEBM";
    /** Constant <code>FULLTEXT="FULLTEXT"</code>. */
    public static final String FULLTEXT = "FULLTEXT";
    /** Constant <code>FULLTEXTAVAILABLE="FULLTEXTAVAILABLE"</code>. */
    public static final String FULLTEXTAVAILABLE = "FULLTEXTAVAILABLE";
    /** Constant <code>GROUPFIELD="GROUPFIELD"</code>. */
    public static final String GROUPFIELD = "GROUPFIELD";
    /** Constant <code>GROUPTYPE="GROUPTYPE"</code>. */
    public static final String GROUPTYPE = "GROUPTYPE";
    /** Constant <code>HEIGHT="HEIGHT"</code>. */
    public static final String HEIGHT = "HEIGHT";
    /** Constant <code>IMAGEURN="IMAGEURN"</code>. */
    public static final String IMAGEURN = "IMAGEURN";
    /** Constant <code>IMAGEURN_OAI="IMAGEURN_OAI"</code>. */
    public static final String IMAGEURN_OAI = "IMAGEURN_OAI";
    /** Constant <code>ISANCHOR="ISANCHOR"</code>. */
    public static final String ISANCHOR = "ISANCHOR";
    /** Constant <code>ISWORK="ISWORK"</code>. */
    public static final String ISWORK = "ISWORK";
    /** Constant <code>LABEL="LABEL"</code>. */
    public static final String LABEL = "LABEL";
    /** Constant <code>LANGUAGE="LANGUAGE"</code>. */
    public static final String LANGUAGE = "LANGUAGE";
    /** Constant <code>LOGID="LOGID"</code>. */
    public static final String LOGID = "LOGID";
    /** Constant <code>MD_YEARPUBLISH="MD_YEARPUBLISH"</code>. */
    public static final String MD_YEARPUBLISH = "MD_YEARPUBLISH";
    /** Constant <code>METADATATYPE="METADATATYPE"</code>. */
    public static final String METADATATYPE = "METADATATYPE";
    /** Constant <code>MONTHDAY="MONTHDAY"</code>. */
    public static final String MONTHDAY = "MONTHDAY";
    /** Constant <code>NORMDATATERMS="NORMDATATERMS"</code>. */
    public static final String NORMDATATERMS = "NORMDATATERMS";
    /** Constant <code>MIMETYPE="MIMETYPE"</code>. */
    public static final String MIMETYPE = "MIMETYPE";
    /** Constant <code>NUMPAGES="NUMPAGES"</code>. */
    public static final String NUMPAGES = "NUMPAGES";
    /** Constant <code>NUMVOLUMES="NUMVOLUMES"</code>. */
    public static final String NUMVOLUMES = "NUMVOLUMES";
    /** Constant <code>OPACURL="OPACURL"</code>. */
    public static final String OPACURL = "OPACURL";
    /** Constant <code>ORDER="ORDER"</code>. */
    public static final String ORDER = "ORDER";
    /** Constant <code>ORDERLABEL="ORDERLABEL"</code>. */
    public static final String ORDERLABEL = "ORDERLABEL";
    /** Constant <code>PERSON_ONEFIELD="MD_CREATOR"</code>. */
    public static final String PERSON_ONEFIELD = "MD_CREATOR";
    /** Constant <code>PHYSID="PHYSID"</code>. */
    public static final String PHYSID = "PHYSID";
    /** Constant <code>PI="PI"</code>. */
    public static final String PI = "PI";
    /** Constant <code>PI_ANCHOR="PI_ANCHOR"</code>. */
    public static final String PI_ANCHOR = "PI_ANCHOR";
    /** Constant <code>PI_PARENT="PI_PARENT"</code>. */
    public static final String PI_PARENT = "PI_PARENT";
    /** Constant <code>PI_TOPSTRUCT="PI_TOPSTRUCT"</code>. */
    public static final String PI_TOPSTRUCT = "PI_TOPSTRUCT";
    /** Constant <code>PLACEPUBLISH="MD_PLACEPUBLISH"</code>. */
    public static final String PLACEPUBLISH = "MD_PLACEPUBLISH";
    /** Constant <code>PUBLISHER="MD_PUBLISHER"</code>. */
    public static final String PUBLISHER = "MD_PUBLISHER";
    /** Constant <code>RESOURCE="RESOURCE"</code>. */
    public static final String RESOURCE = "RESOURCE";
    /** Constant <code>SEARCHTERMS_ARCHIVE="SEARCHTERMS_ARCHIVE"</code>. */
    public static final String SEARCHTERMS_ARCHIVE = "SEARCHTERMS_ARCHIVE";
    /** Constant <code>SOURCEDOCFORMAT="SOURCEDOCFORMAT"</code>. */
    public static final String SOURCEDOCFORMAT = "SOURCEDOCFORMAT";
    /** Constant <code>SUBTITLE="SUBTITLE"</code>. */
    public static final String SUBTITLE = "SUBTITLE";
    /** Constant <code>SUPERDEFAULT="SUPERDEFAULT"</code>. */
    public static final String SUPERDEFAULT = "SUPERDEFAULT";
    /** Constant <code>SUPERFULLTEXT="SUPERFULLTEXT"</code>. */
    public static final String SUPERFULLTEXT = "SUPERFULLTEXT";
    /** Constant <code>SUPERSEARCHTERMS_ARCHIVE="SUPERSEARCHTERMS_ARCHIVE"</code>. */
    public static final String SUPERSEARCHTERMS_ARCHIVE = "SUPERSEARCHTERMS_ARCHIVE";
    /** Constant <code>SUPERUGCTERMS="SUPERUGCTERMS"</code>. */
    public static final String SUPERUGCTERMS = "SUPERUGCTERMS";
    /** Constant <code>TITLE="MD_TITLE"</code>. */
    public static final String TITLE = "MD_TITLE";
    /** Constant <code>THUMBNAIL="THUMBNAIL"</code>. */
    public static final String THUMBNAIL = "THUMBNAIL";
    /** Constant <code>THUMBPAGENO="THUMBPAGENO"</code>. */
    public static final String THUMBPAGENO = "THUMBPAGENO";
    /** Constant <code>THUMBPAGENOLABEL="THUMBPAGENOLABEL"</code>. */
    public static final String THUMBPAGENOLABEL = "THUMBPAGENOLABEL";
    /** Constant <code>UGCCOORDS="UGCCOORDS"</code>. */
    public static final String UGCCOORDS = "UGCCOORDS";
    /** Constant <code>UGCTERMS="UGCTERMS"</code>. */
    public static final String UGCTERMS = "UGCTERMS";
    /** Constant <code>UGCTYPE="UGCTYPE"</code>. */
    public static final String UGCTYPE = "UGCTYPE";
    /** Constant <code>URN="URN"</code>. */
    public static final String URN = "URN";
    /** Constant <code>WIDTH="WIDTH"</code>. */
    public static final String WIDTH = "WIDTH";
    /** Constant <code>YEARPUBLISH="MD_YEARPUBLISH"</code>. */
    public static final String YEARPUBLISH = "MD_YEARPUBLISH";

    /** Constant <code>OPEN_ACCESS_VALUE="OPENACCESS"</code>. */
    public static final String OPEN_ACCESS_VALUE = "OPENACCESS";

    /** Constant <code>PREFIX_BOOL="BOOL_"</code>. */
    public static final String PREFIX_BOOL = "BOOL_";
    /** Constant <code>PREFIX_BOOST="BOOST_"</code>. */
    public static final String PREFIX_BOOST = "BOOST_";
    /** Constant <code>PREFIX_FACET="FACET_"</code>. */
    public static final String PREFIX_FACET = "FACET_";
    /** Constant <code>PREFIX_MDNUM="MDNUM_"</code>. */
    public static final String PREFIX_MDNUM = "MDNUM_";
    /** Constant <code>PREFIX_GROUPID="GROUPID_"</code>. */
    public static final String PREFIX_GROUPID = "GROUPID_";
    /** Constant <code>PREFIX_GROUPORDER="GROUPORDER_"</code>. */
    public static final String PREFIX_GROUPORDER = "GROUPORDER_";
    /** Constant <code>PREFIX_SORT="SORT_"</code>. */
    public static final String PREFIX_SORT = "SORT_";
    /** Constant <code>MIDFIX_LANG="_LANG_"</code>. */
    public static final String MIDFIX_LANG = "_LANG_";
    /** Constant <code>SUFFIX_UNTOKENIZED="_UNTOKENIZED"</code>. */
    public static final String SUFFIX_UNTOKENIZED = "_UNTOKENIZED";
    /** Constant <code>SUFFIX_DD="_DD"</code>. */
    public static final String SUFFIX_DD = "_DD";
    /** Constant <code>SOURCEDOCFORMAT_METS="METS"</code>. */
    public static final String SOURCEDOCFORMAT_METS = "METS";
    /** Constant <code>SOURCEDOCFORMAT_METS_MARC="METS_MARC"</code>. */
    public static final String SOURCEDOCFORMAT_METS_MARC = "METS_MARC";
    /** Constant <code>SOURCEDOCFORMAT_LIDO="LIDO"</code>. */
    public static final String SOURCEDOCFORMAT_LIDO = "LIDO";
    /** Constant <code>SOURCEDOCFORMAT_DENKXWEB="DENKXWEB"</code> */
    /** Constant <code>SOURCEDOCFORMAT_EAD="EAD"</code>. */
    public static final String SOURCEDOCFORMAT_EAD = "EAD";
    public static final String SOURCEDOCFORMAT_DENKXWEB = "DENKXWEB";
    /** Constant <code>SOURCEDOCFORMAT_DUBLINCORE="DUBLINCORE"</code>. */
    public static final String SOURCEDOCFORMAT_DUBLINCORE = "DUBLINCORE";
    /** Constant <code>SOURCEDOCFORMAT_WORLDVIEWS="WORLDVIEWS"</code>. */
    public static final String SOURCEDOCFORMAT_WORLDVIEWS = "WORLDVIEWS";

    /** Constant <code>CALENDAR_YEAR="YEAR"</code>. */
    public static final String CALENDAR_YEAR = "YEAR";
    /** Constant <code>CALENDAR_MONTH="YEARMONTH"</code>. */
    public static final String CALENDAR_MONTH = "YEARMONTH";
    /** Constant <code>CALENDAR_DAY="YEARMONTHDAY"</code>. */
    public static final String CALENDAR_DAY = "YEARMONTHDAY";

    /** Constant <code>MDNUM_FILESIZE="MDNUM_FILESIZE"</code>. */
    public static final String MDNUM_FILESIZE = "MDNUM_FILESIZE";

    /** Constant <code>FACET_DC="FACET_DC"</code>. */
    public static final String FACET_DC = "FACET_DC";

    /** Constant <code>ANNOTATION_ID</code>. */
    public static final String ANNOTATION_ID = AnnotationIndexFields.ANNOTATION_ID;
    /** Constant <code>ANNOTATION_STATUS</code>. */
    public static final String ANNOTATION_STATUS = AnnotationIndexFields.ANNOTATION_STATUS;
    /** Constant <code>ANNOTATION_MOTIVATION</code>. */
    public static final String ANNOTATION_MOTIVATION = AnnotationIndexFields.ANNOTATION_MOTIVATION;
    /** Constant <code>ANNOTATION_GENERATOR</code>. */
    public static final String ANNOTATION_GENERATOR = AnnotationIndexFields.ANNOTATION_GENERATOR;
    /** Constant <code>ANNOTATION_CREATOR</code>. */
    public static final String ANNOTATION_CREATOR = AnnotationIndexFields.ANNOTATION_CREATOR;
    /** Constant <code>ANNOTATION_CREATOR_ID</code>. */
    public static final String ANNOTATION_CREATOR_ID = AnnotationIndexFields.ANNOTATION_CREATOR_ID;
    /** Constant <code>ANNOTATION_CAMPAIGN_ID</code>. */
    public static final String ANNOTATION_CAMPAIGN_ID = AnnotationIndexFields.ANNOTATION_CAMPAIGN_ID;
    /** Constant <code>ANNOTATION_QUESTION_ID</code>. */
    public static final String ANNOTATION_QUESTION_ID = AnnotationIndexFields.ANNOTATION_QUESTION_ID;
    /** Constant <code>ANNOTATION_TEXT</code>. */
    public static final String ANNOTATION_TEXT = AnnotationIndexFields.ANNOTATION_TEXT;
    /** Constant <code>ANNOTATION_COORDS</code>. */
    public static final String ANNOTATION_COORDS = AnnotationIndexFields.ANNOTATION_COORDS;
    /** Constant <code>ANNOTATION_JSON</code>. */
    public static final String ANNOTATION_JSON = AnnotationIndexFields.ANNOTATION_JSON;
    /** Multi-valued field holding the ALTO layout-tag LABELs occurring on a page. */
    public static final String MD_LAYOUTTAG = "MD_LAYOUTTAG";
    /** Constant <code>MD_TEXT="MD_TEXT"</code>. */
    public static final String MD_TEXT = "MD_TEXT"; //content of UGC docs
    /** Constant <code>MD_BODY="MD_BODY"</code>. */
    public static final String MD_BODY = "MD_BODY"; //body of UGC docs from json annotations
    /** Field containing true if a page contains a double image. */
    public static final String BOOL_DOUBLE_IMAGE = "BOOL_DOUBLE_IMAGE";
    /** Field containing true if a record has a right-to-left reading direction. */
    public static final String BOOL_DIRECTION_RTL = "BOOL_DIRECTION_RTL";
    /** Field containing true if a page or any of the record's pages has an image. */
    public static final String BOOL_IMAGEAVAILABLE = "BOOL_IMAGEAVAILABLE";
    /** Field containing a list of dates as year. */
    public static final String YEAR = "YEAR";
    /** Single field containing a date as year for sorting. */
    public static final String SORTNUM_YEAR = "SORTNUM_YEAR";
    /** Constant <code>WKT_COORDS="WKT_COORDS"</code>. */
    public static final String WKT_COORDS = "WKT_COORDS";
    /** Constant <code>BOOL_WKT_COORDS="BOOL_WKT_COORDS"</code>. */
    public static final String BOOL_WKT_COORDS = "BOOL_WKT_COORDS";
    /** Constant <code>MD_ANNOTATION_ID="MD_ANNOTATION_ID"</code>. */
    public static final String MD_ANNOTATION_ID = "MD_ANNOTATION_ID";
    /** Constant <code>MD_WEBARCHIVE_IDENTIFIER="MD_WEBARCHIVE_IDENTIFIER"</code>. */
    public static final String MD_WEBARCHIVE_IDENTIFIER = "MD_WEBARCHIVE_IDENTIFIER";

    public static final String SORT_RANDOM = "RANDOM";
    public static final String SORT_RELEVANCE = "RELEVANCE";

    public static final String SOLR_QUERY_AND = " AND ";
    public static final String SOLR_QUERY_OR = " OR ";
    public static final String SOLR_QUERY_TRUE = ":true";
    public static final String MD_VALUE = "MD_VALUE";
    public static final String CALENDAR_CENTURY = "CENTURY";
    public static final String MD_DATECREATED = "MD_DATECREATED";

    /**
     * Private constructor.
     */
    private SolrConstants() {

    }
}
