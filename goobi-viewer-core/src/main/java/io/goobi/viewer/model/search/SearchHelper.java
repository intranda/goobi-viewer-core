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
package io.goobi.viewer.model.search;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.Writer;
import java.security.SecureRandom;
import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.xssf.streaming.SXSSFCell;
import org.apache.poi.xssf.streaming.SXSSFRow;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;
import org.apache.solr.client.solrj.response.FacetField;
import org.apache.solr.client.solrj.response.FacetField.Count;
import org.apache.solr.client.solrj.response.FieldStatsInfo;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.SolrException;
import org.apache.solr.common.params.ExpandParams;
import org.jsoup.Jsoup;

import com.fasterxml.jackson.databind.SequenceWriter;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;

import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DamerauLevenshtein;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.controller.sorting.AlphanumCollatorComparator;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.export.ExportFieldConfiguration;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.termbrowsing.BrowseTerm;
import io.goobi.viewer.model.termbrowsing.BrowseTermComparator;
import io.goobi.viewer.model.termbrowsing.BrowsingMenuFieldConfig;
import io.goobi.viewer.model.translations.language.LocaleComparator;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.servlets.IdentifierResolver;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.AccessFilter;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.SortInput;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Search utility class. Static methods only.
 */
public final class SearchHelper {

    private static final Logger logger = LogManager.getLogger(SearchHelper.class);

    /** Group identifier field name, e.g. GROUPID_PODCAST. */
    private static final Pattern PATTERN_GROUPID_FIELD = Pattern.compile(SolrConstants.PREFIX_GROUPID + "[A-Za-z0-9_]+");

    /**
     * Constant <code>PARAM_NAME_FILTER_QUERY_SUFFIX="filterQuerySuffix"</code>.
     *
     * @deprecated The access conditions are kept in the session attribute {@link io.goobi.viewer.solr.access.AccessFilter#SESSION_ATTRIBUTE};
     *             this attribute is no longer set.
     */
    @Deprecated(since = "26.12")
    public static final String PARAM_NAME_FILTER_QUERY_SUFFIX = "filterQuerySuffix";
    /** Constant <code>SEARCH_TERM_SPLIT_REGEX</code>. */
    public static final String SEARCH_QUERY_SPLIT_REGEX = "[ ,・]";
    /** Regex for splitting search values (including colons). */
    public static final String SEARCH_TERM_SPLIT_REGEX = "[ ,・:]";
    /** Constant <code>PLACEHOLDER_HIGHLIGHTING_START="##HLS##"</code>. */
    public static final String PLACEHOLDER_HIGHLIGHTING_START = "##ĦŁ$##";
    /** Constant <code>PLACEHOLDER_HIGHLIGHTING_END="##HLE##"</code>. */
    public static final String PLACEHOLDER_HIGHLIGHTING_END = "##ĦŁȄ##";
    /** Constant <code>SEARCH_TYPE_REGULAR=0</code>. */
    public static final int SEARCH_TYPE_REGULAR = 0;
    /** Constant <code>SEARCH_TYPE_ADVANCED=1</code>. */
    public static final int SEARCH_TYPE_ADVANCED = 1;
    /** Constant <code>SEARCH_TYPE_CALENDAR=3</code>. */
    public static final int SEARCH_TYPE_CALENDAR = 3;
    /** Constant <code>SEARCH_TYPE_TERMS=4</code>. */
    public static final int SEARCH_TYPE_TERMS = 4;
    /** Constant <code>SEARCH_FILTER_ALL</code>. */
    public static final SearchFilter SEARCH_FILTER_ALL = new SearchFilter("filter_ALL", "ALL", false);
    public static final String SEARCH_FILTER_ALL_FIELD = "ALL";
    public static final String TITLE_TERMS = "_TITLE_TERMS";
    /** Hides ANNOTATION documents that are not published. Appended as the first clause by {@link #getAllSuffixes}. */
    public static final String ANNOTATION_STATUS_FILTER_SUFFIX =
            " -(" + SolrConstants.DOCTYPE + ":" + AnnotationIndexFields.DOCTYPE_ANNOTATION + " -" + SolrConstants.ANNOTATION_STATUS + ":"
                    + AnnotationIndexFields.STATUS_PUBLISHED + ")";
    public static final String AGGREGATION_QUERY_PREFIX = IndexAccess.AGGREGATION_QUERY_PREFIX;
    /** Placeholder for the user's filter suffix inside the nested join of precise expand queries; replaced when the search is executed. */
    static final String PLACEHOLDER_NESTED_FILTER_SUFFIX = "_NESTED_FILTER_SUFFIX_";
    /** Start of the nested owner join of precise expand queries as they are generated and persisted, up to its escaped inner query. */
    private static final String PRECISE_OWNER_JOIN_START =
            "_query_:\"{!join from=" + SolrConstants.IDDOC + " to=" + SolrConstants.IDDOC_OWNERS + "}";
    /** End of the nested owner join of precise expand queries as they are generated and persisted, after its escaped inner query. */
    private static final String PRECISE_OWNER_JOIN_END = " " + PLACEHOLDER_NESTED_FILTER_SUFFIX + "\"";
    /** Per-field boost query template. {0}=escaped term query, {1}=boosted field name, {2}=effective boost value, {3}=condition clause. */
    public static final String BOOSTING_QUERY_TEMPLATE = "(+{3} +{1}:({0}))^{2}";
    public static final String EMBEDDED_QUERY_TEMPLATE = "_query_:\"{0}\"";
    /** CALENDAR_DAY value written by an advanced search date item: a range of yyyyMMdd dates or open bounds, or a single yyyyMMdd date. */
    private static final String DATE_ITEM_VALUE = "(\\[(?:\\d{8}|\\*) TO (?:\\d{8}|\\*)\\]|\\d{8})";
    /**
     * Date item condition in a search query. Not preceded by <code>}+</code>, so the inner side of a join added by
     * {@link #addOwnerJoinsToDateItems(String, IndexAccess, boolean)} is not expanded again, and not preceded by a backslash, so that text
     * inside a phrase protected by {@link #withDateItemsInPhrasesEscaped(String)} is not expanded.
     */
    private static final Pattern PATTERN_DATE_ITEM =
            Pattern.compile("(?<!\\}\\+)(?<!\\\\)\\(" + SolrConstants.CALENDAR_DAY + ":" + DATE_ITEM_VALUE + "\\)");
    /**
     * Accepts one fixed form that earlier versions wrote into search links and saved searches: a date item condition followed by a nested join
     * from the issues to the documents they own, with the same date condition on the inner side. Nothing else of the nested query may vary.
     */
    private static final Pattern PATTERN_LEGACY_DATE_ITEM =
            Pattern.compile("\\(" + SolrConstants.CALENDAR_DAY + ":" + DATE_ITEM_VALUE + " _query_:\"\\{!join from=IDDOC to=IDDOC_OWNER\\}"
                    + SolrConstants.CALENDAR_DAY + ":\\1\"\\)");
    /** Standard Solr query for all records and anchors. */
    public static final String ALL_RECORDS_QUERY = "+(ISWORK:true ISANCHOR:true)";
    /**
     * Default filter query for search results and collection listings: all records and anchors, but no volumes. Volumes are excluded via the stable
     * PI_PARENT: a volume's IDDOC_PARENT refers to the anchor across records and is missing or outdated if the anchor was not yet indexed or has been
     * re-indexed since (within a record, IDDOC_PARENT remains the reference to the parent node).
     */
    public static final String DEFAULT_DOCSTRCT_WHITELIST_FILTER_QUERY = ALL_RECORDS_QUERY + " -" + SolrConstants.PI_PARENT + ":*";
    /**
     * Constant <code>FUZZY_SEARCH_TERM_TEMPLATE_WITH_BOOST="String prefix, String suffix"</code>. {t} is the actual search term, {d} the maximal edit
     * distance to search. {p} and {s} are prefix and suffix to be applied to the search term.
     */
    public static final String FUZZY_SEARCH_TERM_TEMPLATE_WITH_BOOST = "{p}{t}{s} {t}~{d}";
    /**
     * Constant <code>FUZZY_SEARCH_TERM_TEMPLATE="String prefix, String suffix"</code>. {t} is the actual search term, {d} the maximal edit distance
     * to search.
     */
    public static final String FUZZY_SEARCH_TERM_TEMPLATE = "{t}~{d}";

    private static final Object LOCK = new Object();

    private static final Random RANDOM = new SecureRandom();

    /** One sort field of a sort string: optional "!" for descending, then a Solr field name. */
    /** Regex pattern for negations in brackets. */
    private static final Pattern PATTERN_NOT_BRACKETS = Pattern.compile("NOT\\([^()]*\\)");
    /** Regex pattern for negations not followed by brackets. */
    private static final Pattern PATTERN_NOT = Pattern.compile("NOT [a-zA-Z_]+:[a-zA-Z0-9\\*]+");
    /** Constant that matches strings enclosed by double quotes (and optional replacement tags @). May contain escaped double quotes. */
    public static final String REGEX_QUOTATION_MARKS = "@?+\"(?:[^()\"\\\\]|\\\\.)*\"@?+"; //NOSONAR Supposedly safe?
    /** Constant <code>PATTERN_FIELD_PHRASE</code>. */
    private static final Pattern PATTERN_FIELD_PHRASE = Pattern.compile("[\\w]++:" + REGEX_QUOTATION_MARKS); //NOSONAR Checked and fixed potential CB
    /** Constant <code>PATTERN_PHRASE</code>. */
    private static final Pattern PATTERN_PHRASE = Pattern.compile("^" + REGEX_QUOTATION_MARKS + "(~\\d+)?$");
    /** Constant <code>PATTERN_PROXIMITY_SEARCH_TOKEN</code>. */
    private static final Pattern PATTERN_PROXIMITY_SEARCH_TOKEN = Pattern.compile("(?<=\")~(\\d+)");
    /** Constant <code>PATTERN_YEAR_RANGE</code>. */
    private static final Pattern PATTERN_YEAR_RANGE = Pattern.compile("\\[\\d+ TO \\d+\\]");
    /** Constant <code>PATTERN_HYPHEN_LINK</code>. */
    private static final Pattern PATTERN_HYPHEN_LINK = Pattern.compile("(<a (?:(?!<\\/a>).)*<\\/a>)");

    //No danger of catastrophic backtracking, because the ':' separator is not matched by \w
    private static final Pattern PATTERN_FACET_STRING = Pattern.compile("(\\w+:\\w+);;"); //NOSONAR

    // Regex patterns for parsing advanced query items from query

    public static final Pattern PATTERN_ALL_ITEMS = Pattern.compile(
            "[+-]*\\((\\w+:\\\"[\\wäáàâöóòôüúùûëéèêßñ ]+\\\" *)+\\)|[+-]*\\(((\\w+:\\([\\wäáàâöóòôüúùûëéèêßñ ]+\\)) *)++\\)"
                    + "|[+-]*\\((\\w+:\\(\\[[\\wäáàâöóòôüúùûëéèêßñ]+ TO [\\wäáàâöóòôüúùûëéèêßñ]+\\]\\) *+)\\)");

    //No danger of catastrophic backtracking: the repetitions are separated by other characters and the overal repetition is possessive ('++')
    private static final Pattern PATTERN_REGULAR_ITEMS = Pattern.compile("([+-]*)\\(((\\w+:\\([\\wäáàâöóòôüúùûëéèêßñ ]+\\)) *)++\\)"); //NOSONAR
    //No danger of catastrophic backtracking: separator (':') between the repetition
    private static final Pattern PATTERN_REGULAR_PAIRS = Pattern.compile("(\\w+:\\([\\wäáàâöóòôüúùûëéèêßñ ()]+\\))"); //NOSONAR
    //No danger of catastrophic backtracking: inner repetition has a separator and outer repetition is possessive
    private static final Pattern PATTERN_PHRASE_ITEMS = Pattern.compile("([+-]*)\\((\\w+:\\\"[\\wäáàâöóòôüúùûëéèêßñ ]+\\\" *)++\\)"); //NOSONAR
    //No danger of catastrophic backtracking: separator (':\"') between the repetition
    private static final Pattern PATTERN_PHRASE_PAIRS = Pattern.compile("(\\w+:\"[\\wäáàâöóòôüúùûëéèêßñ ]+\")"); //NOSONAR
    //No danger of catastrophic backtracking: inner repetition has a separator and outer repetition is possessive
    private static final Pattern PATTERN_RANGE_ITEMS =
            Pattern.compile("([+-]*)\\((\\w+:\\(\\[[\\wäáàâöóòôüúùûëéèêßñ]+ TO [\\wäáàâöóòôüúùûëéèêßñ]+\\]\\) *+)\\)"); //NOSONAR
    //No danger of catastrophic backtracking: use possessive repetition
    private static final Pattern PATTERN_RANGE_PAIRS =
            Pattern.compile("(\\w++:\\(\\[[\\wäáàâöóòôüúùûëéèêßñ]++ TO [\\wäáàâöóòôüúùûëéèêßñ]++\\]\\))"); //NOSONAR

    private SearchHelper() {
        //
    }

    /**
     * Main search method for flat search.
     *
     * @param query Solr search query; merges full-text and metadata hits into their corresponding docstructs
     * @param first index of the first result (pagination)
     * @param rows number of results to return
     * @param sortFields list of sort field/direction pairs
     * @param resultFields Solr field names to include in results
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param exportFields field names to include in export metadata
     * @param locale language locale for translation
     * @param proximitySearchDistance word distance for proximity search
     * @return List of <code>StructElement</code>s containing the search hits.
     * @should return pages of accessible works only
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static List<SearchHit> searchWithFulltext(String query, int first, int rows, List<StringPair> sortFields, List<String> resultFields,
            List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, List<String> exportFields, Locale locale,
            int proximitySearchDistance)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        return searchWithFulltext(query, first, rows, sortFields, resultFields, filterQueries, params, searchTerms, exportFields, locale, false,
                proximitySearchDistance);
    }

    /**
     * Main search method for flat search.
     *
     * @param query Solr search query; merges full-text and metadata hits into their corresponding docstructs
     * @param first index of the first result (pagination)
     * @param rows number of results to return
     * @param sortFields list of sort field/direction pairs
     * @param resultFields Solr field names to include in results
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param exportFields field names to include in export metadata
     * @param locale language locale for translation
     * @param keepSolrDoc if true, the raw Solr document is retained in the search hit
     * @param proximitySearchDistance word distance for proximity search
     * @return List of <code>StructElement</code>s containing the search hits.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static List<SearchHit> searchWithFulltext(String query, int first, int rows, List<StringPair> sortFields, List<String> resultFields,
            List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, List<String> exportFields, Locale locale,
            boolean keepSolrDoc, int proximitySearchDistance) throws PresentationException, IndexUnreachableException, DAOException {
        return searchWithFulltext(query, first, rows, sortFields, resultFields, filterQueries, params, searchTerms, exportFields, locale, keepSolrDoc,
                proximitySearchDistance, null);
    }

    /**
     * Main search method for flat search.
     *
     * @param query Solr search query; merges full-text and metadata hits into their corresponding docstructs
     * @param first index of the first result (pagination)
     * @param rows number of results to return
     * @param sortFields list of sort field/direction pairs
     * @param resultFields Solr field names to include in results
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param exportFields field names to include in export metadata
     * @param locale language locale for translation
     * @param keepSolrDoc if true, the raw Solr document is retained in the search hit
     * @param proximitySearchDistance word distance for proximity search
     * @param user The user performing the search. Used for calculating thumbnail access conditions. If null, it is fetched from the jsfContext if one
     *            exists
     * @return List of <code>StructElement</code>s containing the search hits.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static List<SearchHit> searchWithFulltext(String query, int first, int rows, List<StringPair> sortFields, List<String> resultFields,
            List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, List<String> exportFields, Locale locale,
            boolean keepSolrDoc, int proximitySearchDistance, User user) throws PresentationException, IndexUnreachableException, DAOException {
        return searchWithFulltext(IndexAccess.filtered(), query, first, rows, sortFields, resultFields, filterQueries, params, searchTerms,
                exportFields, locale, keepSolrDoc, proximitySearchDistance, user);
    }

    /**
     * Main search method for flat search, querying the index through the given index access.
     *
     * @param index index access used for the search and the lookups of the hits
     * @param query Solr search query; merges full-text and metadata hits into their corresponding docstructs
     * @param first index of the first result (pagination)
     * @param rows number of results to return
     * @param sortFields list of sort field/direction pairs
     * @param resultFields Solr field names to include in results
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param exportFields field names to include in export metadata
     * @param locale language locale for translation
     * @param keepSolrDoc if true, the raw Solr document is retained in the search hit
     * @param proximitySearchDistance word distance for proximity search
     * @param user The user performing the search. Used for calculating thumbnail access conditions. If null, it is fetched from the jsfContext if one
     *            exists
     * @return List of <code>StructElement</code>s containing the search hits.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public static List<SearchHit> searchWithFulltext(IndexAccess index, String query, int first, int rows, List<StringPair> sortFields,
            List<String> resultFields, List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms,
            List<String> exportFields, Locale locale, boolean keepSolrDoc, int proximitySearchDistance, User user)
            throws PresentationException, IndexUnreachableException, DAOException {
        Map<String, SolrDocument> ownerDocs = new HashMap<>();
        QueryResponse resp = index.search(query, first, rows, sortFields, null, resultFields, filterQueries, params);
        if (resp.getResults() == null) {
            return Collections.emptyList();
        }
        if (params != null) {
            logger.trace("params: {}", params);
        }
        logger.trace("hits found: {}; results returned: {}", resp.getResults().getNumFound(), resp.getResults().size());

        List<SearchHit> ret = new ArrayList<>(resp.getResults().size());
        int count = first;
        ThumbnailHandler thumbs = BeanUtils.getImageDeliveryBean().getThumbs();
        SearchHitFactory factory = new SearchHitFactory(searchTerms, sortFields, exportFields, proximitySearchDistance, thumbs, locale).setUser(user)
                .setIndexAccess(index);
        for (SolrDocument doc : resp.getResults()) {
            logger.trace("result iddoc: {}", doc.getFieldValue(SolrConstants.IDDOC));
            String fulltext = null;
            SolrDocument ownerDoc = null;
            if (doc.containsKey(SolrConstants.IDDOC_OWNER)) {
                // This is a page, event or metadata. Look up the doc that contains the image owner docstruct.
                String ownerIddoc = (String) doc.getFieldValue(SolrConstants.IDDOC_OWNER);
                ownerDoc = ownerDocs.get(ownerIddoc);
                if (ownerDoc == null) {
                    // Supplies the display context of a hit that passed the access filter
                    ownerDoc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getDocumentByIddoc(ownerIddoc);
                    if (ownerDoc != null) {
                        ownerDocs.put(ownerIddoc, ownerDoc);
                    }
                }

                // Load full-text
                try {
                    String altoFilename = (String) doc.getFirstValue(SolrConstants.FILENAME_ALTO);
                    String plaintextFilename = (String) doc.getFirstValue(SolrConstants.FILENAME_FULLTEXT);
                    String pi = (String) doc.getFirstValue(SolrConstants.PI_TOPSTRUCT);
                    HttpServletRequest request = BeanUtils.getRequest();
                    if (StringUtils.isNotBlank(plaintextFilename)) {
                        boolean access = AccessConditionUtils
                                .checkAccess(request.getSession(false), "text", pi, plaintextFilename, NetTools.getIpAddress(request), false)
                                .isGranted();
                        if (access) {
                            fulltext = DataFileTools.loadFulltext(null, plaintextFilename, false);
                        } else {
                            fulltext = ViewerResourceBundle.getTranslation("fulltextAccessDenied", null);
                        }
                    } else if (StringUtils.isNotBlank(altoFilename)) {
                        boolean access =
                                AccessConditionUtils
                                        .checkAccess(request.getSession(false), "text", pi, altoFilename, NetTools.getIpAddress(request), false)
                                        .isGranted();
                        if (access) {
                            fulltext = DataFileTools.loadFulltext(altoFilename, null, false);
                        } else {
                            fulltext = ViewerResourceBundle.getTranslation("fulltextAccessDenied", null);
                        }
                    }
                } catch (FileNotFoundException e) {
                    logger.error(e.getMessage());
                } catch (IOException e) {
                    logger.error(e.getMessage(), e);
                }
            } else {
                // Add docstruct documents to the owner doc map, just in case
                ownerDocs.put((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
            }

            SearchHit hit = factory.createSearchHit(doc, ownerDoc, fulltext, null);
            if (keepSolrDoc) {
                hit.setSolrDoc(doc);
            }
            hit.setHitNumber(++count);
            ret.add(hit);
        }

        return ret;
    }

    /**
     * Main search method for aggregated search.
     *
     * @param query Solr search query; merges full-text and metadata hits into their corresponding docstructs
     * @param first index of the first result (pagination)
     * @param rows number of results to return
     * @param sortFields list of sort field/direction pairs
     * @param resultFields Solr field names to include in results
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param exportFields field names to include in export metadata
     * @param additionalMetadataListType Optional addtional metadata list type, to be used on alternative search hit views, etc.
     * @param locale language locale for translation
     * @param keepSolrDoc if true, the raw Solr document is retained in the search hit
     * @param proximitySearchDistance word distance for proximity search
     * @return List of <code>StructElement</code>s containing the search hits.
     * @should return all hits
     * @should return only accessible works
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static List<SearchHit> searchWithAggregation(String query, int first, int rows, List<StringPair> sortFields,
            List<String> resultFields, List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms,
            List<String> exportFields, String additionalMetadataListType, Locale locale, boolean keepSolrDoc, int proximitySearchDistance)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        return searchWithAggregation(query, first, rows, sortFields, resultFields, filterQueries, params, searchTerms, exportFields,
                additionalMetadataListType, locale, keepSolrDoc, proximitySearchDistance, null);
    }

    /**
     * Main search method for aggregated search.
     *
     * @param query Solr search query; merges full-text and metadata hits into their corresponding docstructs
     * @param first index of the first result (pagination)
     * @param rows number of results to return
     * @param sortFields list of sort field/direction pairs
     * @param resultFields Solr field names to include in results
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param exportFields field names to include in export metadata
     * @param additionalMetadataListType Optional addtional metadata list type, to be used on alternative search hit views, etc.
     * @param locale language locale for translation
     * @param keepSolrDoc if true, the raw Solr document is retained in the search hit
     * @param proximitySearchDistance word distance for proximity search
     * @param user The user performing the search. Used for calculating thumbnail access conditions. If null, it is fetched from the jsfContext if one
     *            exists
     * @return List of <code>StructElement</code>s containing the search hits.
     * @should return all hits
     * @should attach child hits of owner only
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static List<SearchHit> searchWithAggregation(String query, int first, int rows, List<StringPair> sortFields,
            List<String> resultFields, List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms,
            List<String> exportFields, String additionalMetadataListType, Locale locale, boolean keepSolrDoc, int proximitySearchDistance, User user)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        return searchWithAggregation(IndexAccess.filtered(), query, first, rows, sortFields, resultFields, filterQueries, params, searchTerms,
                exportFields, additionalMetadataListType, locale, keepSolrDoc, proximitySearchDistance, user);
    }

    /**
     * Main search method for aggregated search, querying the index through the given index access.
     *
     * <p>The lookups made while building the hits and their child hits use the same index access, so the search may run on a thread without
     * the request of the agent it is executed for (e.g. an export worker).
     *
     * @param index index access used for the search and the lookups of the hits
     * @param query Solr search query; merges full-text and metadata hits into their corresponding docstructs
     * @param first index of the first result (pagination)
     * @param rows number of results to return
     * @param sortFields list of sort field/direction pairs
     * @param resultFields Solr field names to include in results
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param exportFields field names to include in export metadata
     * @param additionalMetadataListType Optional addtional metadata list type, to be used on alternative search hit views, etc.
     * @param locale language locale for translation
     * @param keepSolrDoc if true, the raw Solr document is retained in the search hit
     * @param proximitySearchDistance word distance for proximity search
     * @param user The user performing the search. Used for calculating thumbnail access conditions. If null, it is fetched from the jsfContext if one
     *            exists
     * @return List of <code>StructElement</code>s containing the search hits.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static List<SearchHit> searchWithAggregation(IndexAccess index, String query, int first, int rows, List<StringPair> sortFields,
            List<String> resultFields, List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms,
            List<String> exportFields, String additionalMetadataListType, Locale locale, boolean keepSolrDoc, int proximitySearchDistance, User user)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        if (query != null) {
            String s = query.replaceAll("[\n\r]", "_");
            logger.trace("searchWithAggregation: {}", s);
        }
        logger.trace("hitsPerPage: {}", rows);
        QueryResponse resp = index.search(query, first, rows, sortFields, null, resultFields, filterQueries, params);
        if (resp.getResults() == null) {
            return new ArrayList<>();
        }
        logger.trace("hits found: {}; results returned: {}", resp.getResults().getNumFound(), resp.getResults().size());
        List<SearchHit> ret = new ArrayList<>(resp.getResults().size());
        ThumbnailHandler thumbs = BeanUtils.getImageDeliveryBean().getThumbs();

        SearchHitFactory factory =
                new SearchHitFactory(searchTerms, sortFields, exportFields, proximitySearchDistance, thumbs, locale).setIndexAccess(index);
        if (StringUtils.isNotBlank(additionalMetadataListType)) {
            factory.setAdditionalMetadataListType(additionalMetadataListType);
        }
        if (user != null) {
            factory.setUser(user);
        }
        factory.preloadShapeMetadata(resp.getResults()).preloadAnchorDocs(resp.getResults());

        int count = first;
        Map<String, SolrDocumentList> childDocsMap = resp.getExpandedResults();
        for (SolrDocument doc : resp.getResults()) {
            // logger.trace("result iddoc: {}", doc.getFieldValue(SolrConstants.IDDOC)); //NOSONAR Debug

            // Create main hit
            // logger.trace("Creating search hit from {}", doc); //NOSONAR Debug
            SearchHit hit = factory.createSearchHit(doc, null, null, null);
            if (keepSolrDoc) {
                hit.setSolrDoc(doc);
            }
            ret.add(hit);
            int populatedChildHits = hit.addCMSPageChildren();
            populatedChildHits += hit.addFulltextChild(doc, locale != null ? locale.getLanguage() : null);
            hit.setHitsPreloaded(populatedChildHits);
            // logger.trace("Added search hit {}", hit.getBrowseElement().getLabel()); //NOSONAR Debug
            // Collect Solr docs of child hits
            String pi = (String) doc.getFieldValue(SolrConstants.PI);
            String iddoc = SolrTools.getSingleFieldStringValue(doc, SolrConstants.IDDOC);
            if (pi != null && childDocsMap != null) {

                SolrDocumentList childDocs = childDocsMap.getOrDefault(pi, new SolrDocumentList());
                // logger.trace("{} child hits found for {}", childDocs.size(), pi);
                childDocs = filterChildDocs(childDocs, iddoc, searchTerms, factory);
                // logger.trace("{} child hits left after filtering.", childDocs.size());
                hit.setChildDocs(childDocs);

                // Check whether user may see full-text, before adding them to count
                boolean fulltextAccessGranted = false; // Initial value should be false to avoid counting page docs that don't have text
                if (Boolean.TRUE.equals(SolrTools.getAsBoolean(doc.getFieldValue(SolrConstants.FULLTEXTAVAILABLE)))) {
                    fulltextAccessGranted =
                            AccessConditionUtils.isPrivilegeGrantedForDoc(doc, IPrivilegeHolder.PRIV_VIEW_FULLTEXT, BeanUtils.getRequest());
                    logger.trace("Full-text access checked for {} and is: {}", pi, fulltextAccessGranted);
                }

                for (SolrDocument childDoc : childDocs) {
                    // if this is a metadata/docStruct hit directly in the top document, don't add to hit count
                    // It will simply be added to the metadata list of the main hit
                    HitType hitType = getHitType(childDoc);
                    if (hitType != null) {
                        switch (hitType) {
                            case METADATA:
                                break;
                            case PAGE:
                                if (fulltextAccessGranted) {
                                    int hitTypeCount = hit.getHitTypeCounts().get(hitType) != null ? hit.getHitTypeCounts().get(hitType) : 0;
                                    hit.getHitTypeCounts().put(hitType, hitTypeCount + 1);
                                }
                                break;
                            default:
                                int hitTypeCount = hit.getHitTypeCounts().get(hitType) != null ? hit.getHitTypeCounts().get(hitType) : 0;
                                hit.getHitTypeCounts().put(hitType, hitTypeCount + 1);
                                break;
                        }
                    }
                }
            }
            hit.setHitNumber(++count);
        }
        logger.trace("Return {} search hits", ret.size());
        return ret;
    }

    /**
     *
     * @param docs list of child Solr documents to filter
     * @param mainIdDoc IDDOC of the main parent document
     * @param searchTerms map of search terms per field
     * @param factory factory used for search hit creation and term matching
     * @return {@link SolrDocumentList}
     * @should keep DOCSTRCT child docs when search terms are empty
     * @should keep DOCSTRCT child docs when search terms are null
     * @should require search term match when search terms are present
     */
    static SolrDocumentList filterChildDocs(SolrDocumentList docs, String mainIdDoc, Map<String, Set<String>> searchTerms,
            SearchHitFactory factory) {
        SolrDocumentList filteredList = new SolrDocumentList();
        Map<String, SolrDocument> ownerDocs = new HashMap<>();
        // When the search has no text-highlightable term (e.g. a pure YEARMONTHDAY date-range
        // query from the calendar TocView, whose searchTerms map ends up only carrying structural
        // fields such as PI_ANCHOR / PI_TOPSTRUCT / TITLE_TERMS extracted from the query), the
        // term-based containment check can't mark DOCSTRCT children as relevant — they would all
        // be dropped, leaving the user with zero sub-hits even though the expand already returned
        // the matching issues. In that situation we trust the expand result and pass them through.
        boolean noTextSearchTerms = !hasTextSearchTerm(searchTerms);
        logger.debug("filterChildDocs: {} incoming child docs, noTextSearchTerms={}, searchTerms keys={}",
                docs.size(), noTextSearchTerms, searchTerms != null ? searchTerms.keySet() : "null");
        for (SolrDocument doc : docs) {
            HitType hitType = getHitType(doc);
            String ownerIDDoc = SolrTools.getSingleFieldStringValue(doc, SolrConstants.IDDOC_OWNER);
            String iddoc = SolrTools.getSingleFieldStringValue(doc, SolrConstants.IDDOC);
            if (hitType == HitType.METADATA && !Objects.equals(mainIdDoc, ownerIDDoc)) {
                //ignore metadata docs not in the main doc
                continue;
            }
            if (hitType == HitType.PAGE) {
                filteredList.add(doc);
            } else if (containsSearchTerms(doc, searchTerms, factory)) {
                filteredList.add(doc);
                if (hitType == HitType.DOCSTRCT) {
                    ownerDocs.remove(iddoc); //remove from owner map because it is already in result list
                } else if (!Objects.equals(mainIdDoc, ownerIDDoc)) {
                    if (ownerDocs.containsKey(ownerIDDoc)) {
                        SolrDocument ownerDoc = ownerDocs.get(ownerIDDoc);
                        if (ownerDoc != null) {
                            ownerDocs.remove(ownerIDDoc);
                            filteredList.add(ownerDoc);
                        }
                    } else {
                        ownerDocs.put(ownerIDDoc, null); //put an empty entry to mark that the owner doc needs to be added to result list
                    }
                }
            } else if (hitType == HitType.DOCSTRCT) {
                if (noTextSearchTerms) {
                    // Date-range or other non-text expand match: trust the expand result
                    filteredList.add(doc);
                } else if (ownerDocs.containsKey(iddoc)) {
                    ownerDocs.remove(iddoc);
                    filteredList.add(doc);
                } else {
                    ownerDocs.put(iddoc, doc);
                }
            }

        }
        filteredList.setNumFound(filteredList.size());
        logger.debug("filterChildDocs: {} docs passed the filter (from {} incoming)", filteredList.size(), docs.size());
        return filteredList;
    }

    private static boolean containsSearchTerms(SolrDocument doc, Map<String, Set<String>> searchTerms, SearchHitFactory factory) {
        return !factory
                .findAdditionalMetadataFieldsContainingSearchTerms(SolrTools.getFieldValueMap(doc), searchTerms, Collections.emptySet(), "", "")
                .isEmpty();
    }

    /**
     * Returns true if the given search terms map contains any entry that represents a user-entered text term worth highlighting (DEFAULT / FULLTEXT /
     * NORMDATATERMS / UGCTERMS / SEARCHTERMS_ARCHIVE / CMS_TEXT_ALL, or any explicit MD_* field term). Structural-only fields like PI_ANCHOR,
     * PI_TOPSTRUCT, DC, DOCSTRCT, DOCTYPE, TITLE_TERMS are ignored, because {@link #extractSearchTermsFromQuery(String, String)} adds those
     * automatically from the assembled query even when the user did not type anything.
     *
     * @param searchTerms map extracted from the current query
     * @return true if a text-highlightable term is present; false otherwise
     * @should return false for null map
     * @should return false when only structural fields are present
     * @should return true when DEFAULT field has values
     * @should return true when an MD_ field has values
     * @should return false when text field has only empty value set
     */
    static boolean hasTextSearchTerm(Map<String, Set<String>> searchTerms) {
        if (searchTerms == null || searchTerms.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, Set<String>> entry : searchTerms.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            String field = entry.getKey();
            switch (field) {
                case SolrConstants.DEFAULT:
                case SolrConstants.FULLTEXT:
                case SolrConstants.NORMDATATERMS:
                case SolrConstants.UGCTERMS:
                case SolrConstants.ANNOTATION_TEXT:
                case SolrConstants.SEARCHTERMS_ARCHIVE:
                case SolrConstants.CMS_TEXT_ALL:
                    return true;
                default:
                    if (field != null && field.startsWith("MD_")) {
                        return true;
                    }
                    break;
            }
        }
        return false;
    }

    /**
     * Applies the configured empty-search fallback sort. When a search has no textual/scoring terms and the user has not chosen an explicit sort
     * (relevance), the relevance sort is degenerate (uniform score, then Lucene docid order), so this substitutes a meaningful default sort (e.g.
     * newest-updated first) instead.
     *
     * @param allSortFields the assembled sort fields (static + user), as produced by {@code Search.getAllSortFields()}
     * @param userSortFields the user-chosen sort fields only (empty or a lone RELEVANCE means "no explicit sort")
     * @param hasTextSearchTerm whether the search carries textual/scoring terms
     * @param emptySearchSort the configured fallback sort field ('!' prefix = descending); empty disables the fallback
     * @return the effective sort fields to hand to the search index
     * @should return unchanged when text search term present
     * @should return unchanged when empty search sort not configured
     * @should return unchanged when user chose explicit sort
     * @should replace relevance with fallback sort when no text terms and no explicit sort
     */
    public static List<StringPair> applyEmptySearchSortFallback(List<StringPair> allSortFields, List<StringPair> userSortFields,
            boolean hasTextSearchTerm, String emptySearchSort) {
        if (hasTextSearchTerm || StringUtils.isEmpty(emptySearchSort)) {
            return allSortFields;
        }
        boolean noExplicitSort = userSortFields == null || userSortFields.isEmpty()
                || (userSortFields.size() == 1 && SolrConstants.SORT_RELEVANCE.equals(userSortFields.get(0).getOne()));
        if (!noExplicitSort) {
            return allSortFields;
        }
        List<StringPair> ret = new ArrayList<>(allSortFields);
        // Drop the RELEVANCE no-op entries; they would otherwise leave the sort empty (docid order)
        ret.removeIf(sortField -> SolrConstants.SORT_RELEVANCE.equals(sortField.getOne()));
        boolean descending = emptySearchSort.charAt(0) == '!';
        StringPair fallback = new StringPair(descending ? emptySearchSort.substring(1) : emptySearchSort, descending ? "desc" : "asc");
        ret.add(fallback);
        logger.debug("No scoring terms and no explicit sort; applying empty-search fallback sort: {} {}", fallback.getOne(),
                fallback.getTwo());
        return ret;
    }

    /**
     * Return the {@link HitType} matching the {@link io.goobi.viewer.solr.SolrConstants#DOCTYPE} of the given document. Documents of type
     * 'ANNOTATION' always yield {@link HitType#UGC}.
     *
     * @param doc Solr document to determine the hit type for
     * @return {@link HitType} for doc
     */
    public static HitType getHitType(SolrDocument doc) {
        // logger.trace("getHitType: {}", doc.getFieldValue(SolrConstants.IDDOC)); //NOSONAR Debug
        String docType = (String) doc.getFieldValue(SolrConstants.DOCTYPE);
        HitType hitType = HitType.getByName(docType);
        if (DocType.ANNOTATION.name().equals(docType)) {
            // Annotations count as user-generated content, regardless of motivation
            return HitType.UGC;
        }
        return hitType;
    }

    /**
     * Returns all suffixes relevant to search filtering.
     *
     * @return generated Solr query suffix string
     * @should add static suffix
     * @should not add static suffix if not requested
     * @should add collection blacklist suffix
     * @should add archive filter suffix
     */
    public static String getAllSuffixes() {
        return getAllSuffixes(BeanUtils.getRequest(), true, true);
    }

    /**
     * Returns all suffixes relevant to search filtering.
     *
     * @param request current HTTP servlet request
     * @param addStaticQuerySuffix if true, append the configured static query suffix
     * @param addCollectionBlacklistSuffix if true, append collection blacklist filter
     * @return Generated Solr query suffix
     * @should return non-empty suffix for anonymous external request
     * @should return different suffixes for anonymous external, ip range and licensed user requests
     * @should return no access filter for localhost with full access and for superuser
     */
    public static String getAllSuffixes(HttpServletRequest request, boolean addStaticQuerySuffix, boolean addCollectionBlacklistSuffix) {
        return getAllSuffixes(request, false, addStaticQuerySuffix, addCollectionBlacklistSuffix, IPrivilegeHolder.PRIV_LIST);
    }

    /**
     * 
     * @param request current HTTP servlet request
     * @param addStaticQuerySuffix if true, append the configured static query suffix
     * @param addCollectionBlacklistSuffix if true, append collection blacklist filter
     * @param privilege Privilege to check (Connector checks a different privilege)
     * @return Generated Solr query suffix
     */
    public static String getAllSuffixes(HttpServletRequest request, boolean addStaticQuerySuffix, boolean addCollectionBlacklistSuffix,
            String privilege) {
        return getAllSuffixes(request, false, addStaticQuerySuffix, addCollectionBlacklistSuffix, privilege);
    }

    /**
     * Returns all suffixes relevant to search filtering.
     *
     * @param request current HTTP servlet request
     * @param addArchiveFilterSuffix if true, append a filter excluding archive documents
     * @param addCollectionBlacklistSuffix if true, append collection blacklist filter
     * @param privilege Privilege to check (Connector checks a different privilege)
     * @param addStaticQuerySuffix if true, add the configured static query suffix to the query
     * @return Generated Solr query suffix
     * @should add archive filter suffix
     * @should add static suffix
     * @should not add static suffix if not requested
     * @should add collection blacklist suffix
     * @should add discriminator value suffix
     */
    public static String getAllSuffixes(HttpServletRequest request, boolean addArchiveFilterSuffix, boolean addStaticQuerySuffix,
            boolean addCollectionBlacklistSuffix, String privilege) {
        StringBuilder sbSuffix = new StringBuilder(getScopeSuffixes(addArchiveFilterSuffix, addStaticQuerySuffix, addCollectionBlacklistSuffix));
        String filterQuerySuffix = getFilterQuerySuffix(request, privilege);
        // logger.trace("filterQuerySuffix: {}", filterQuerySuffix); //NOSONAR Debug
        if (filterQuerySuffix != null) {
            sbSuffix.append(filterQuerySuffix);
        }

        return sbSuffix.toString();
    }

    /**
     * Returns the suffixes that limit the scope of a search, without the access condition of the caller.
     *
     * <p>Meant for queries sent through {@code IndexAccess.filtered()}, which adds the access condition itself. Annotations that are not
     * published are always hidden.
     *
     * @param addArchiveFilterSuffix if true, append a filter excluding archive documents
     * @param addStaticQuerySuffix if true, append the configured static query suffix
     * @param addCollectionBlacklistSuffix if true, append collection blacklist filter
     * @return Generated Solr query suffix
     * @should add archive filter suffix
     * @should add static suffix
     * @should add collection blacklist suffix
     * @should not add access condition
     * @should only hide unpublished annotations if nothing requested
     */
    public static String getScopeSuffixes(boolean addArchiveFilterSuffix, boolean addStaticQuerySuffix, boolean addCollectionBlacklistSuffix) {
        StringBuilder sbSuffix = new StringBuilder(ANNOTATION_STATUS_FILTER_SUFFIX);
        if (addArchiveFilterSuffix) {
            sbSuffix.append(" -").append(SolrConstants.DOCTYPE).append(':').append(DocType.ARCHIVE.toString());
        }
        if (addStaticQuerySuffix && StringUtils.isNotBlank(DataManager.getInstance().getConfiguration().getStaticQuerySuffix())) {
            String staticSuffix = DataManager.getInstance().getConfiguration().getStaticQuerySuffix();
            if (staticSuffix.charAt(0) != ' ') {
                sbSuffix.append(' ');
            }
            sbSuffix.append(staticSuffix);
        }
        if (addCollectionBlacklistSuffix) {
            sbSuffix.append(getCollectionBlacklistFilterSuffix(SolrConstants.DC));
        }

        return sbSuffix.toString();
    }

    /**
     * Returns the scope suffixes as filter queries for the works that an aggregated query returns.
     *
     * <p>Without boosting, an aggregated query consists of the join alone, so the scope suffixes appended by
     * {@link #buildFinalQuery(String, boolean, SearchAggregationType)} restrict only the documents that lead to a work. Callers that execute
     * such a query pass these filter queries as well, so that a work outside the scope (e.g. hidden) is not returned through one of its
     * documents.
     *
     * @param aggregationType aggregation of the query the filter queries are meant for
     * @return list with the scope suffixes as one filter query for aggregated queries; empty list otherwise or if no scope is configured
     * @should return scope suffixes for aggregated queries
     * @should return empty list without aggregation
     */
    public static List<String> getAggregationScopeFilterQueries(SearchAggregationType aggregationType) {
        if (!SearchAggregationType.AGGREGATE_TO_TOPSTRUCT.equals(aggregationType)) {
            return Collections.emptyList();
        }
        String scope = getScopeSuffixes(false, true, true).trim();
        return scope.isEmpty() ? Collections.emptyList() : List.of(scope);
    }

    /**
     * Returns all suffixes relevant to search filtering.
     *
     * @return generated Solr query suffix string without the collection blacklist filter
     */
    public static String getAllSuffixesExceptCollectionBlacklist() {
        return getAllSuffixes(BeanUtils.getRequest(), true, false);
    }

    /**
     * Returns the <code>BrowseElement</code> constructed from the search hit at <code>index</code> from the search hit list for the given
     * <code>query</code>.
     *
     * @param query Solr search query string
     * @param index zero-based index of the desired hit in the result list
     * @param sortFields list of sort field/direction pairs
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param locale language locale for translation
     * @param proximitySearchDistance word distance for proximity search
     * @should return correct hit for aggregated search
     * @param filterQueries Solr filter query strings
     * @return the BrowseElement for the search result at the given index, or null if no results are found
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static BrowseElement getBrowseElement(String query, int index, List<StringPair> sortFields, List<String> filterQueries,
            Map<String, String> params, Map<String, Set<String>> searchTerms, Locale locale, int proximitySearchDistance)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        String finalQuery = prepareQuery(query);
        // String termQuery = SearchHelper.buildTermQuery(searchTerms.get(SearchHelper.TITLE_TERMS));
        finalQuery = buildFinalQuery(finalQuery, true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        logger.trace("getBrowseElement final query: {}", finalQuery);
        List<SearchHit> hits =
                SearchHelper.searchWithAggregation(finalQuery, index, 1, sortFields, null, filterQueries, params, searchTerms, null,
                        Configuration.METADATA_LIST_TYPE_SEARCH_HIT, locale, false,
                        proximitySearchDistance);
        if (!hits.isEmpty()) {
            return hits.get(0).getBrowseElement();
        }

        return null;
    }

    /**
     * getFirstRecordMetadataWithFieldValue.
     *
     * @param luceneField Solr field name to search in
     * @param value field value to match
     * @param filterForWhitelist if true, restrict results to whitelisted document structures
     * @param filterForBlacklist if true, exclude blacklisted collection values
     * @param splittingChar character used to separate hierarchy levels in collection values
     * @return StringPair containing the PI and the target page type of the first record; null if the field is not a plain field name
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @should match the value literally
     * @should return null for field that is not a plain field name
     */
    public static StringPair getFirstRecordPiAndPageType(String luceneField, String value, boolean filterForWhitelist,
            boolean filterForBlacklist, final String splittingChar) throws IndexUnreachableException, PresentationException {
        // logger.trace("getFirstRecordPiAndPageType: {}:{}", luceneField, value); //NOSONAR Debug
        if (luceneField == null || value == null) {
            return null;
        }
        if (!luceneField.matches("[A-Za-z0-9_]+") || luceneField.startsWith("_")) {
            logger.warn("Collection field is not a plain field name, no record opened");
            return null;
        }

        String useSplittingChar = splittingChar;
        if (StringUtils.isEmpty(useSplittingChar)) {
            useSplittingChar = DataManager.getInstance().getConfiguration().getCollectionSplittingChar(luceneField);
        }

        StringBuilder sbQuery = new StringBuilder(SolrConstants.PI).append(":*");
        if (filterForWhitelist) {
            if (sbQuery.length() > 0) {
                sbQuery.append(SolrConstants.SOLR_QUERY_AND);
            }
            sbQuery.append('(').append(getDocstrctWhitelistFilterQuery()).append(')');
        }
        sbQuery.append(getScopeSuffixes(false, true, false));
        sbQuery.append(" AND (")
                .append(QueryInput.term(luceneField, value))
                .append(SolrConstants.SOLR_QUERY_OR)
                .append(QueryInput.term(luceneField, value + useSplittingChar))
                .append("*)");
        if (filterForBlacklist) {
            sbQuery.append(getCollectionBlacklistFilterSuffix(luceneField));
        }

        List<String> fields =
                Arrays.asList(SolrConstants.PI, SolrConstants.MIMETYPE, SolrConstants.DOCSTRCT, SolrConstants.THUMBNAIL, SolrConstants.ISANCHOR,
                        SolrConstants.ISWORK, SolrConstants.LOGID);
        logger.trace("first record query: {}", sbQuery);
        QueryResponse resp = IndexAccess.filtered().search(sbQuery.toString(), 0, 1, null, null, fields);

        if (resp.getResults().isEmpty()) {
            return null;
        }

        try {
            SolrDocument doc = resp.getResults().get(0);
            IdentifierResolver.constructUrl(doc, false);
            String pi = (String) doc.getFieldValue(SolrConstants.PI);
            if (!AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(pi, null, IPrivilegeHolder.PRIV_LIST,
                    BeanUtils.getRequest()).isGranted()) {
                // TODO check whether users with permissions still skip over such records
                logger.trace("Record '{}' does not allow listing, skipping...", pi);
                throw new RecordNotFoundException(pi);
            }

            boolean anchorOrGroup = SolrTools.isAnchor(doc) || SolrTools.isGroup(doc);
            PageType pageType =
                    PageType.determinePageType((String) doc.get(SolrConstants.DOCSTRCT), (String) doc.get(SolrConstants.MIMETYPE), anchorOrGroup,
                            doc.containsKey(SolrConstants.THUMBNAIL), false);
            return new StringPair(pi, pageType.name());
        } catch (RecordNotFoundException e) {
            //
        } catch (DAOException e) {
            logger.error("Failed to retrieve record", e);
        }

        return null;
    }

    /**
     * Returns a Map with hierarchical values from the given field and their respective record counts. Results are filtered by AccessConditions
     * available for current HttpRequest
     *
     * @param luceneField the SOLR field over which to build the collections (typically "DC")
     * @param groupingField optional Solr field used to group collection results
     * @param filterQuery An addition solr-query to filer collections by.
     * @param filterForWhitelist if true, restrict results to whitelisted document structures
     * @param filterForBlacklist if true, exclude blacklisted collection values
     * @param splittingChar Character used for separating collection hierarchy levels within a collection name (typically ".")
     * @return map of collection names to their aggregated result counts
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should find all collections
     * @should group collections by DC field and aggregate their docstruct facet values
     * @should count records in multiple subcollections only once for parent
     * @should omit blacklisted collections when grouping
     * @should count accessible works
     * @should omit blacklisted collection
     */
    public static Map<String, CollectionResult> findAllCollectionsFromField(String luceneField, String groupingField, String filterQuery,
            boolean filterForWhitelist, boolean filterForBlacklist, String splittingChar) throws IndexUnreachableException {
        logger.debug("findAllCollectionsFromField: {}", luceneField);
        if (StringUtils.isBlank(splittingChar)) {
            throw new IllegalArgumentException("Splitting char may not be empty. Check configuration for collection field " + luceneField);
        }
        try {
            String query = buildCollectionQuery(luceneField, filterQuery, filterForWhitelist, filterForBlacklist);
            logger.trace("Collection query: {}", query);

            FacetField facetResults = null;
            FacetField groupResults = null;
            List<String> facetFields = new ArrayList<>();
            String facetField = facetifyField(luceneField);
            facetFields.add(facetField);
            if (StringUtils.isNotBlank(groupingField)) {
                facetFields.add(groupingField);
            }
            // Created once: addGrouping queries from a parallel stream, whose worker threads have no request
            IndexAccess index = IndexAccess.filtered();
            QueryResponse response = index.searchFacetsAndStatistics(query, null, facetFields, 1, false);
            facetResults = response.getFacetField(facetField);
            groupResults = response.getFacetField(groupingField);

            Map<String, CollectionResult> ret = createCollectionResults(facetResults, splittingChar);
            applyDistinctParentCounts(index, ret, facetField, query, splittingChar);

            addGrouping(index, ret, luceneField, groupResults, query);
            // The blacklist filter in the query only excludes exact values, so subcollections of a blacklisted collection
            // would recreate it as a parent. Removal happens after addGrouping, which expects every ancestor to be present.
            if (filterForBlacklist) {
                List<String> blacklist = DataManager.getInstance().getConfiguration().getCollectionBlacklist(defacetifyField(luceneField));
                removeBlacklistedCollections(ret, blacklist, splittingChar);
            }

            logger.debug("{} collections found", ret.size());
            return ret;

        } catch (PresentationException e) {
            logger.debug(e.getMessage());
        }

        return Collections.emptyMap();
    }

    /**
     * Removes every collection that is blacklisted itself or is a subcollection of a blacklisted collection.
     *
     * @param collections collection results keyed by collection name; modified in place
     * @param blacklist blacklisted collection names; may be null
     * @param splittingChar character used to separate hierarchy levels in collection names
     * @should remove the blacklisted collection and its subcollections
     * @should keep collections that only share a prefix
     */
    static void removeBlacklistedCollections(Map<String, CollectionResult> collections, List<String> blacklist, String splittingChar) {
        if (blacklist == null || blacklist.isEmpty()) {
            return;
        }
        Set<String> blacklistSet = new HashSet<>(blacklist);
        collections.keySet().removeIf(key -> checkCollectionInBlacklist(key, blacklistSet, splittingChar));
    }

    /**
     * Builds the Solr query that selects all records relevant for collection listings over the given field.
     *
     * @param luceneField the SOLR field over which to build the collections (typically "DC")
     * @param filterQuery An addition solr-query to filer collections by.
     * @param filterForWhitelist if true, restrict results to whitelisted document structures
     * @param filterForBlacklist if true, exclude blacklisted collection values
     * @return Solr query string
     */
    static String buildCollectionQuery(String luceneField, String filterQuery, boolean filterForWhitelist, boolean filterForBlacklist) {
        StringBuilder sbQuery = new StringBuilder();
        if (StringUtils.isNotBlank(filterQuery)) {
            sbQuery.append(filterQuery);
        }
        if (filterForWhitelist) {
            if (!sbQuery.isEmpty()) {
                sbQuery.append(SolrConstants.SOLR_QUERY_AND);
            }
            sbQuery.append("+(").append(getDocstrctWhitelistFilterQuery()).append(')');
        }
        sbQuery.append(getScopeSuffixes(false, true, false));
        if (filterForBlacklist) {
            sbQuery.append(getCollectionBlacklistFilterSuffix(luceneField));
        }

        return sbQuery.toString();
    }

    /**
     * Creates collection results from the given facet values. Facet counts of subcollections are added to all ancestor collections, so the counts of
     * parent collections are only upper bounds if records belong to multiple collections within the same subtree. These counts are corrected in
     * {@code applyDistinctParentCounts}.
     *
     * @param facetResults Solr facet field containing collection value counts
     * @param splittingChar character used to separate hierarchy levels in collection names
     * @return {@code Map<String, CollectionResult>}
     */
    private static Map<String, CollectionResult> createCollectionResults(FacetField facetResults, String splittingChar) {
        Map<String, CollectionResult> ret = new HashMap<>();

        if (facetResults == null) {
            return ret;
        }
        for (Count count : facetResults.getValues()) {
            String dc = count.getName();
            // Skip inverted values
            if (StringTools.checkValueEmptyOrInverted(dc)) {
                continue;
            }

            CollectionResult result = ret.computeIfAbsent(dc, k -> new CollectionResult(dc));
            result.incrementCount(count.getCount());

            if (dc.contains(splittingChar)) {
                String parent = dc;
                while (parent.lastIndexOf(splittingChar) != -1) {
                    parent = parent.substring(0, parent.lastIndexOf(splittingChar));
                    CollectionResult parentCollection = ret.get(parent);
                    if (parentCollection == null) {
                        parentCollection = new CollectionResult(parent);
                        ret.put(parent, parentCollection);
                    }
                    parentCollection.incrementCount(count.getCount());
                }
            }
        }

        return ret;
    }

    /**
     * Replaces the summed up counts of collections that have subcollections with the number of distinct records in each collection's subtree. Summing
     * up facet counts would count a record that belongs to several collections within the same subtree (e.g. "a.a" and "a.b") multiple times for the
     * common parent. All counts are retrieved via a single request using one facet query per parent collection.
     *
     * @param index index access used for the query
     * @param ret map of collection results whose parent collection counts are to be corrected
     * @param facetField Solr facet field containing the collection values
     * @param query Solr query used for retrieving the collection facets
     * @param splittingChar character used to separate hierarchy levels in collection names
     */
    private static void applyDistinctParentCounts(IndexAccess index, Map<String, CollectionResult> ret, String facetField, String query,
            String splittingChar) {
        Set<String> parents = new HashSet<>();
        for (String name : ret.keySet()) {
            String parent = name;
            while (parent.lastIndexOf(splittingChar) != -1) {
                parent = parent.substring(0, parent.lastIndexOf(splittingChar));
                parents.add(parent);
            }
        }
        if (parents.isEmpty()) {
            return;
        }

        Map<String, String> collectionsByFacetQuery = new HashMap<>(parents.size());
        for (String parent : parents) {
            String facetQuery = "+(" + facetField + ":\"" + parent.replace("\\", "\\\\").replace("\"", "\\\"") + "\" " + facetField + ":"
                    + ClientUtils.escapeQueryChars(parent + splittingChar) + "*)";
            collectionsByFacetQuery.put(SolrTools.cleanUpQuery(facetQuery), parent);
        }

        try {
            QueryResponse resp = index.search(query, 0, 0, null, null, new ArrayList<>(collectionsByFacetQuery.keySet()), null,
                    Collections.singletonList(SolrConstants.IDDOC), null, null);
            if (resp == null || resp.getFacetQuery() == null) {
                return;
            }
            for (Map.Entry<String, Integer> entry : resp.getFacetQuery().entrySet()) {
                String collectionName = collectionsByFacetQuery.get(entry.getKey());
                if (collectionName != null && entry.getValue() != null && ret.containsKey(collectionName)) {
                    ret.get(collectionName).setCount(entry.getValue().longValue());
                }
            }
        } catch (PresentationException | IndexUnreachableException e) {
            logger.warn("Could not determine distinct record counts for parent collections: {}", e.getMessage());
        }
    }

    /**
     *
     * @param index index access used for the queries
     * @param ret map of collection results to update with grouping information
     * @param luceneField Solr field used for collection values
     * @param groupResults Solr facet field containing grouping value counts
     * @param filterQuery Solr filter query applied when resolving group facets
     */
    private static void addGrouping(IndexAccess index, Map<String, CollectionResult> ret, String luceneField, FacetField groupResults,
            String filterQuery) {
        if (groupResults != null) {
            String groupField = groupResults.getName();
            groupResults.getValues()
                    .parallelStream()
                    .map(Count::getName)
                    .forEach(name -> {
                        try {
                            String query = filterQuery + " " + String.format("+%s:%s", groupField, name);
                            QueryResponse response =
                                    index.searchFacetsAndStatistics(query, null, Collections.singletonList(luceneField), 1, false);
                            FacetField facetField = response.getFacetField(luceneField);
                            for (Count count : facetField.getValues()) {
                                String collectionName = count.getName();
                                if (collectionName.startsWith("#1;") || collectionName.startsWith("\\u0001")
                                        || collectionName.startsWith("\u0001")) {
                                    continue;
                                }
                                getAllParentCollections(collectionName, ".", true).stream()
                                        .forEach(col -> {
                                            CollectionResult collectionResult = ret.get(col);
                                            collectionResult.addFacetValues(Collections.singletonList(name));
                                        });
                            }
                        } catch (PresentationException | IndexUnreachableException e) {
                            logger.error("Error applying grouping to collection: {}", e.toString());
                        }
                    });
        }
    }

    /**
     * @param collectionName collection name from which to derive all ancestor names
     * @param splittingChar character used to separate hierarchy levels in collection names
     * @param includeSelf if true, include the collection itself in the result
     * @return {@code Collection<String>}
     */
    private static Collection<String> getAllParentCollections(final String collectionName, String splittingChar, boolean includeSelf) {
        List<String> collections = new ArrayList<>();
        if (includeSelf) {
            collections.add(collectionName);
        }
        String colName = collectionName;
        while (StringUtils.isNotBlank(colName)) {
            int dotIndex = colName.lastIndexOf(splittingChar);
            if (dotIndex > -1) {
                colName = colName.substring(0, dotIndex);
                collections.add(colName);
            } else {
                break;
            }
        }
        Collections.reverse(collections);
        return collections;
    }

    /**
     * Matches given collection name against the given collection blacklist, including child collections of blacklisted collections.
     *
     * <p>
     * Wildcards are not resolved here; the Solr query suffix from {@link #generateCollectionBlacklistFilterSuffix(String)} excludes them.
     *
     * @param dc collection name to check
     * @param blacklist set of blacklisted collection name patterns
     * @param splittingChar character used to separate hierarchy levels in collection names
     * @should return true when a parent collection in the blacklist matches the subcollection path
     * @should throw IllegalArgumentException if dc is null
     * @should throw IllegalArgumentException if blacklist is null
     * @return true if dc matches any entry in the blacklist; false otherwise
     * @should return true for exact collection match and false for non matching collection
     */
    protected static boolean checkCollectionInBlacklist(String dc, Set<String> blacklist, String splittingChar) {
        if (dc == null) {
            throw new IllegalArgumentException("dc may not be null");
        }
        if (blacklist == null) {
            throw new IllegalArgumentException("blacklist may not be null");
        }
        if (splittingChar == null) {
            throw new IllegalArgumentException("splittingChar may not be null");
        }

        String collectionSplitRegex = new StringBuilder("[").append(splittingChar).append(']').toString();
        String[] dcSplit = dc.split(collectionSplitRegex);
        StringBuilder sbDc = new StringBuilder();
        for (String element : dcSplit) {
            if (sbDc.length() > 0) {
                sbDc.append(splittingChar);
            }
            sbDc.append(element);
            String current = sbDc.toString();
            if (blacklist.contains(current)) {
                return true;
            }
        }

        return false;
    }

    /**
     * searchCalendar.
     *
     * @param query Solr search query string
     * @param facetFields list of field names to facet on
     * @param facetMinCount minimum document count for a facet value to be included
     * @param getFieldStatistics if true, request field statistics in the response
     * @return Solr query response with facets and optional statistics
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static QueryResponse searchCalendar(String query, List<String> facetFields, int facetMinCount, boolean getFieldStatistics)
            throws PresentationException, IndexUnreachableException {
        logger.trace("searchCalendar: {}", query);
        StringBuilder sbQuery =
                new StringBuilder(query).append(getScopeSuffixes(false, true, true));
        return IndexAccess.filtered().searchFacetsAndStatistics(sbQuery.toString(), null, facetFields, facetMinCount, getFieldStatistics);
    }

    /**
     * getMinMaxYears.
     *
     * @param subQuery optional additional Solr query to filter results
     * @return int[]
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static int[] getMinMaxYears(String subQuery) throws PresentationException, IndexUnreachableException {
        int[] ret = { -1, -1 };

        String searchString = String.format("+%s:*", SolrConstants.CALENDAR_YEAR);
        if (StringUtils.isNotBlank(subQuery)) {
            searchString += " " + subQuery;
        }

        // logger.debug("searchString: {}", searchString);
        QueryResponse resp = searchCalendar(searchString, Collections.singletonList(SolrConstants.CALENDAR_YEAR), 0, true);

        FieldStatsInfo info = resp.getFieldStatsInfo().get(SolrConstants.CALENDAR_YEAR);
        Object min = info.getMin();
        if (min instanceof Long || min instanceof Integer) {
            ret[0] = (int) min;
        } else if (min instanceof Double d) {
            ret[0] = d.intValue();
        }
        Object max = info.getMax();
        if (max instanceof Long || max instanceof Integer) {
            ret[1] = (int) max;
        } else if (max instanceof Double d) {
            ret[1] = d.intValue();
        }

        logger.trace("Min year: {}, max year: {}", ret[0], ret[1]);
        return ret;
    }

    /**
     * Search method for auto suggestion.
     *
     * <p>
     * <li>First search in field "DEFAULT" and analyze values tokenized, check with startsWith</li>
     * <li>Then search in field "TITLE" and check with contains</li>
     *
     * @param suggest the search string to suggest completions for
     * @param currentFacets active facet items used to narrow the suggestion scope
     * @return list of matching suggestion strings
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return non-empty suggestion list for a matching search prefix
     * @should return empty list when filtered by a non-matching collection facet
     * @should return empty list when filtered by a non-matching title facet
     * @should suggest term of open work
     * @should not suggest term of inaccessible work
     */
    public static List<String> searchAutosuggestion(final String suggest, List<IFacetItem> currentFacets) throws IndexUnreachableException {
        if (suggest.contains(" ")) {
            return Collections.emptyList();
        }

        List<String> ret = new ArrayList<>();
        try {
            String suggestLower = suggest.toLowerCase();
            StringBuilder sbQuery = new StringBuilder();
            sbQuery.append("+").append(SolrConstants.DEFAULT).append(':').append(ClientUtils.escapeQueryChars(suggestLower)).append('*');
            if (currentFacets != null && !currentFacets.isEmpty()) {
                for (IFacetItem facetItem : currentFacets) {
                    if (sbQuery.length() > 0) {
                        sbQuery.append(SolrConstants.SOLR_QUERY_AND);
                    }
                    sbQuery.append(facetItem.getQueryEscapedLink());
                    logger.trace("Added  facet: {}", facetItem.getQueryEscapedLink());
                }
            }
            sbQuery.append(getScopeSuffixes(false, true, true));
            logger.debug("Autocomplete query: {}", sbQuery);

            QueryResponse response = IndexAccess.filtered()
                    .searchFacetsAndStatistics(sbQuery.toString(), null,
                            Collections.singletonList(SolrConstants.PREFIX_FACET + SolrConstants.DEFAULT), 1, null, false);
            FacetField facetField = response.getFacetFields().get(0);

            logger.trace(facetField.getValues().size());
            ret = facetField.getValues()
                    .stream()
                    .filter(count -> count.getName().toLowerCase().startsWith(suggestLower))
                    .sorted((c1, c2) -> Long.compare(c2.getCount(), c1.getCount()))
                    .map(Count::getName)
                    .distinct()
                    .toList();
        } catch (PresentationException e) {
            logger.debug(StringConstants.LOG_PRESENTATION_EXCEPTION_THROWN_HERE, e.getMessage());
        }

        logger.trace("Autocomplete size: {}", ret.size());
        return ret;
    }

    /**
     * @return Filter query for record listing
     */
    static String getDocstrctWhitelistFilterQuery() {
        return DataManager.getInstance().getConfiguration().getDocstrctWhitelistFilterQuery();
    }

    /**
     * Returns a Solr query suffix that filters out collections defined in the collection blacklist.
     *
     * @param field Solr field name whose blacklisted values should be filtered
     * @return Solr query suffix excluding blacklisted values
     */
    public static String getCollectionBlacklistFilterSuffix(String field) {
        return generateCollectionBlacklistFilterSuffix(field);
    }

    /**
     * Generates a Solr query suffix that filters out values for the given field that are configured as blacklisted. This isn't an expensive method,
     * so the suffix is generated anew upon every call and not persisted.
     *
     * @param field Solr field name whose blacklisted values should be filtered
     * @should return negated DC filter clauses for each blacklisted collection
     * @should resolve facetified field to configured blacklist
     * @return Solr query suffix excluding blacklisted values for the given field
     */
    protected static String generateCollectionBlacklistFilterSuffix(String field) {
        // logger.trace("Generating blacklist suffix for field '{}'...", field); //NOSONAR Debug
        StringBuilder sbQuery = new StringBuilder();
        // The config blacklist is keyed by the raw (non-facetified) collection field, but callers may pass a
        // facetified field (e.g. FACET_DC) - normalize before lookup so the blacklist is applied for server-side
        // collection listings too.
        String configField = defacetifyField(field);
        List<String> list = DataManager.getInstance().getConfiguration().getCollectionBlacklist(configField);
        if (list != null && !list.isEmpty()) {
            for (String s : list) {
                if (StringUtils.isNotBlank(s)) {
                    sbQuery.append(" -").append(configField).append(':').append(s.trim());
                }
            }
        }

        return sbQuery.toString();
    }

    /**
     * getDiscriminatorFieldFilterSuffix.
     *
     * @param discriminatorField Solr field name used as the sub-theme discriminator
     * @should return empty string if discriminator value is empty or hyphen
     * @param nh navigation helper used to retrieve the current discriminator value
     * @return Solr query suffix restricting results to the current discriminator value
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return field value filter suffix when discriminator value is set
     */
    public static String getDiscriminatorFieldFilterSuffix(NavigationHelper nh, String discriminatorField) throws IndexUnreachableException {
        // logger.trace("nh null? {}", nh == null); //NOSONAR Debug
        logger.trace("discriminatorField: {}", discriminatorField);
        if (StringUtils.isNotEmpty(discriminatorField) && nh != null) {
            String discriminatorValue = nh.getSubThemeDiscriminatorValue();
            logger.trace("discriminatorValue: {}", discriminatorValue);
            if (StringUtils.isNotEmpty(discriminatorValue) && !"-".equals(discriminatorValue)) {
                StringBuilder sbSuffix = new StringBuilder();
                sbSuffix.append(" +").append(discriminatorField).append(':').append(discriminatorValue);
                logger.trace("Discriminator field suffix: {}", sbSuffix);
                return sbSuffix.toString();
            }
        }

        return "";
    }

    /**
     * Drops the access conditions cached in the calling agent's session and computes the condition for the given privilege anew.
     *
     * <p>Failures are not propagated; the condition then admits open access records only and is computed again on next use.
     *
     * @param request current HTTP servlet request whose session is updated
     * @param privilege Privilege to check (Connector checks a different privilege)
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should recompute cached conditions of all privileges after user change
     */
    public static void updateFilterQuerySuffix(HttpServletRequest request, String privilege)
            throws IndexUnreachableException, PresentationException, DAOException {
        AccessFilter.invalidate(request != null ? request.getSession(false) : null);
        AccessFilter.condition(request, privilege);
    }

    /**
     * Computes the personal access-filter suffix for the given privilege and request <b>freshly</b>, i.e. without reading or writing the
     * session cache.
     *
     * @param request current HTTP servlet request (may be null)
     * @param privilege privilege to check
     * @return the Solr filter suffix restricting results to records the caller may access for the privilege (never null)
     * @throws IndexUnreachableException if the Solr index is unreachable
     * @throws PresentationException if the access condition query cannot be built
     * @throws DAOException if license types cannot be loaded
     * @should include license type access condition for licensed user
     */
    public static String getPersonalFilterQuerySuffixForPrivilege(HttpServletRequest request, String privilege)
            throws IndexUnreachableException, PresentationException, DAOException {
        return AccessFilter.compute(request, privilege);
    }

    /**
     * Constructs a personal search query filter suffix for the given user and IP address.
     *
     * @param licenseTypes list of all configured license types to evaluate
     * @param user the currently authenticated user, or null for anonymous access
     * @param ipAddress IP address of the requesting client
     * @param client optional client application making the request
     * @param privilege Privilege to check (Connector checks a different privilege)
     * @return Solr query suffix restricting results to records the user may access
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @should construct filter suffix with access conditions including moving wall query
     * @should include access condition for license type when user has listing privilege
     * @should return empty suffix for localhost and include access conditions for regular IP range with listing privilege
     * @should include OPENACCESS and moving wall query in suffix when no user or IP is given
     * @should exclude license type from suffix for LIST privilege but include it for DOWNLOAD_METADATA privilege
     * @should limit to open access if licenseTypes empty
     */
    public static String getPersonalFilterQuerySuffix(List<LicenseType> licenseTypes, User user, String ipAddress, Optional<ClientApplication> client,
            String privilege) throws IndexUnreachableException, PresentationException, DAOException {
        logger.trace("getPersonalFilterQuerySuffix: {}", ipAddress);
        if (privilege == null) {
            throw new IllegalArgumentException("privilege may not be null");
        }

        // No restrictions for admins
        if (user != null && user.isSuperuser()) {
            return "";
        }

        // No restrictions for localhost, if so configured
        if (NetTools.isIpAddressLocalhost(ipAddress) && DataManager.getInstance().getConfiguration().isFullAccessForLocalhost()) {
            return "";
        }

        StringBuilder query = new StringBuilder();
        query.append(" +(").append(SolrConstants.ACCESSCONDITION).append(":\"").append(SolrConstants.OPEN_ACCESS_VALUE).append('"');

        // No configured LicenseTypes - OPENACCESS only
        if (licenseTypes == null || licenseTypes.isEmpty()) {
            query.append(')');
            return query.toString();
        }

        Set<String> usedLicenseTypes = new HashSet<>();
        for (LicenseType licenseType : licenseTypes) {
            if (usedLicenseTypes.contains(licenseType.getName())) {
                continue;
            }

            // Moving wall license type, use negated filter query
            if (licenseType.isMovingWall()) {
                logger.trace("License type '{}' is a moving wall", licenseType.getName());
                query.append(licenseType.getMovingWallFilterQueryPart());
                // Do not continue; with the next license type here because the user may have full access to the moving wall license,
                // in which case it should also be added without a date restriction
            }

            // Open access, license type privileges and explicit privileges
            if (licenseType.isOpenAccess()
                    || licenseType.getPrivileges().contains(privilege) || AccessConditionUtils
                            .checkAccessPermission(Collections.singletonList(licenseType),
                                    new HashSet<>(Collections.singletonList(licenseType.getName())), privilege, user, ipAddress,
                                    client, null)
                            .isGranted()) {
                logger.trace("User has listing privilege for license type '{}'.", licenseType.getName());
                query.append(licenseType.getFilterQueryPart());
                usedLicenseTypes.add(licenseType.getName());

                // If the current license type overrides other license types, add permissions for those as well
                for (LicenseType overridingLicenseType : licenseType.getOverriddenLicenseTypes()) {
                    if (!usedLicenseTypes.contains(overridingLicenseType.getName())) {
                        query.append(overridingLicenseType.getFilterQueryPart());
                        usedLicenseTypes.add(overridingLicenseType.getName());
                        logger.trace("User has additional listing privilege for license type '{}' due to '{}' overriding it.",
                                overridingLicenseType.getName(), licenseType.getName());
                    }
                }
            }

        }
        query.append(')');

        return query.toString();
    }

    /**
     *
     * @return Solr query for the moving wall date range
     */
    public static String getMovingWallQuery() {
        return SolrConstants.DATE_PUBLICRELEASEDATE + ":[* TO NOW/DATE]";
    }

    /**
     * TODO This method might be quite expensive.
     *
     * @param searchTerms set of terms to find and highlight in the full-text
     * @param inFulltext complete full-text string to extract fragments from
     * @param targetFragmentLength Desired (approximate) length of the text fragment.
     * @param firstMatchOnly If true, only the fragment for the first match will be returned
     * @param addFragmentIfNoMatches If true, a fragment will be added even if no term was matched
     * @param proximitySearchDistance word distance for proximity search
     * @return list of text fragments with highlighted search term occurrences
     * @should not add prefix and suffix to text
     * @should truncate string to 200 chars if no terms are given
     * @should truncate string to 200 chars if no term has been found
     * @should make terms bold if found in text
     * @should remove unclosed HTML tags
     * @should return separate highlighted fragments for each match occurrence in the fulltext
     * @should replace line breaks with spaces
     * @should highlight multi word terms while removing stopwords
     */
    public static List<String> truncateFulltext(Set<String> searchTerms, final String inFulltext, int targetFragmentLength, boolean firstMatchOnly,
            boolean addFragmentIfNoMatches, int proximitySearchDistance) {
        // logger.trace("truncateFulltext"); //NOSONAR Debug
        if (inFulltext == null) {
            throw new IllegalArgumentException("fulltext may not be null");
        }
        // Remove HTML breaks
        String fulltext = Jsoup.parse(inFulltext).text();
        List<String> ret = new ArrayList<>();
        if (searchTerms != null && !searchTerms.isEmpty()) {
            for (final String term : searchTerms) {
                if (term.isEmpty()) {
                    continue;
                }
                String searchTerm = SearchHelper.removeTruncation(term);
                searchTerm = StringTools.removeQuotations(searchTerm);
                // Un-escape Solr-escaped characters (e.g. "\-" -> "-") so the term matches the
                // unescaped fulltext; extraction keeps the escaped form for the Solr expand query.
                searchTerm = searchTerm.replaceAll("\\\\(.)", "$1");
                // logger.trace("term: {}", searchTerm); //NOSONAR Debug
                // Stopwords do not get pre-filtered out when doing a phrase search
                if (searchTerm.contains(" ")) {
                    for (String stopword : DataManager.getInstance().getConfiguration().getStopwords()) {
                        if (searchTerm.startsWith(stopword + " ") || searchTerm.endsWith(" " + stopword)) {
                            logger.trace("filtered out stopword '{}' from term '{}'", stopword, searchTerm);
                            searchTerm = searchTerm.replace(stopword, "").trim();
                        }
                    }
                }
                if (searchTerm.length() > 1 && searchTerm.endsWith("*") || searchTerm.endsWith("?")) {
                    searchTerm = searchTerm.substring(0, searchTerm.length() - 1);
                }
                if (searchTerm.length() > 1 && searchTerm.charAt(0) == '*' || searchTerm.charAt(0) == '?') {
                    searchTerm = searchTerm.substring(1);
                }
                if (searchTerm.contains("*") || searchTerm.contains("?")) {
                    break;
                }
                if (FuzzySearchTerm.isFuzzyTerm(searchTerm)) {
                    // Fuzzy search
                    FuzzySearchTerm fuzzySearchTerm = new FuzzySearchTerm(searchTerm);
                    Matcher m = Pattern.compile(FuzzySearchTerm.WORD_PATTERN).matcher(fulltext.toLowerCase());
                    int lastIndex = -1;
                    while (m.find()) {
                        String word = m.group();
                        if (fuzzySearchTerm.matches(word)) {
                            if (lastIndex != -1 && m.start() <= lastIndex + searchTerm.length()) {
                                continue;
                            }
                            lastIndex = createFulltextFragment(m, fulltext, word, targetFragmentLength, ret);
                            if (firstMatchOnly) {
                                break;
                            }
                        }
                    }
                } else if (proximitySearchDistance > 0 && searchTerm.contains(" ")) {
                    // Proximity search
                    String regex = buildProximitySearchRegexPattern(searchTerm, proximitySearchDistance);
                    if (regex != null) {
                        Matcher m = Pattern.compile(regex).matcher(fulltext.toLowerCase());
                        // logger.trace(fulltext.toLowerCase()); //NOSONAR Debug
                        int lastIndex = -1;
                        while (m.find()) {
                            // Skip match if it follows right after the last match
                            if (lastIndex != -1 && m.start() <= lastIndex + searchTerm.length()) {
                                continue;
                            }
                            String fragment = fulltext.substring(m.start(), m.end());
                            logger.trace("fragment: {}", fragment);
                            lastIndex = createFulltextFragment(m, fulltext, fragment, targetFragmentLength, ret);
                            if (firstMatchOnly) {
                                break;
                            }
                        }
                    }
                } else {
                    // Use Pattern.quote() to treat the search term as a literal string, preventing
                    // PatternSyntaxException when user input contains regex special characters (e.g. backslash).
                    Matcher m = Pattern.compile(Pattern.quote(searchTerm.toLowerCase())).matcher(fulltext.toLowerCase());
                    int lastIndex = -1;
                    while (m.find()) {
                        // Skip match if it follows right after the last match
                        if (lastIndex != -1 && m.start() <= lastIndex + searchTerm.length()) {
                            continue;
                        }
                        lastIndex = createFulltextFragment(m, fulltext, searchTerm, targetFragmentLength, ret);
                        if (firstMatchOnly) {
                            break;
                        }
                    }
                }
            }

            // If no search term has been found (i.e. when searching for a phrase), make sure no empty string gets delivered
            if (addFragmentIfNoMatches && ret.isEmpty()) {
                String fulltextFragment;
                if (fulltext.length() > 200) {
                    fulltextFragment = fulltext.substring(0, 200);
                } else {
                    fulltextFragment = fulltext;
                }
                fulltextFragment = fulltextFragment.replace("<br>", " ");
                ret.add(fulltextFragment);
            }
        } else {
            String fulltextFragment;
            if (fulltext.length() > 200) {
                fulltextFragment = fulltext.substring(0, 200);
            } else {
                fulltextFragment = fulltext;
            }
            if (StringUtils.isNotBlank(fulltextFragment)) {
                // Check for unclosed HTML tags
                int lastIndexOfLT = fulltextFragment.lastIndexOf('<');
                int lastIndexOfGT = fulltextFragment.lastIndexOf('>');
                if (lastIndexOfLT != -1 && lastIndexOfLT > lastIndexOfGT) {
                    fulltextFragment = fulltextFragment.substring(0, lastIndexOfLT).trim();
                }
                fulltextFragment = fulltextFragment.replace("<br>", " ");
                ret.add(fulltextFragment);
            }
        }

        return ret;
    }

    /**
     * Builds regex for proximity search full-text snippets.
     *
     * @param searchTerm Search term containing multiple words
     * @param proximitySearchDistance Maximum distance between word
     * @return Regex pattern for given term and distance
     * @should build regex correctly
     */
    static String buildProximitySearchRegexPattern(String searchTerm, int proximitySearchDistance) {
        if (StringUtils.isEmpty(searchTerm)) {
            return null;
        }
        String[] searchTermSplit = searchTerm.toLowerCase().split(" ");
        StringBuilder sbPattern = new StringBuilder("\\b(?:");
        for (int i = 0; i < searchTermSplit.length; ++i) {
            if (i > 0) {
                sbPattern.append("\\W+(?:\\p{L}+\\W+){0,").append(proximitySearchDistance).append("}?");
            }
            for (int j = 0; j < searchTermSplit[i].length(); ++j) {
                // Allow space within term (remnant of line breaks)
                if (j > 0) {
                    sbPattern.append("(| )");
                }
                sbPattern.append(searchTermSplit[i].charAt(j));

            }
        }
        sbPattern.append('|');

        // Reverser order
        for (int i = searchTermSplit.length - 1; i >= 0; --i) {
            if (i < searchTermSplit.length - 1) {
                sbPattern.append("\\W+(?:\\p{L}+\\W+){0,").append(proximitySearchDistance).append("}?");
            }
            for (int j = 0; j < searchTermSplit[i].length(); ++j) {
                if (j > 0) {
                    sbPattern.append("(| )");
                }
                sbPattern.append(searchTermSplit[i].charAt(j));

            }
        }
        sbPattern.append(")\\b");

        return sbPattern.toString();
    }

    /**
     *
     * @param m regex matcher positioned at the current match
     * @param fulltext complete full-text string
     * @param searchTerm matched search term used for highlighting
     * @param targetFragmentLength desired approximate length of the text fragment
     * @param ret list to add the generated fragment to
     * @return Last index of text fragment
     */
    private static int createFulltextFragment(Matcher m, String fulltext, String searchTerm, int targetFragmentLength, List<String> ret) {
        int indexOfTerm = m.start();
        int lastIndex = m.start();

        // fulltextFragment = getTextFragmentFromLine(fulltext, searchTerm, indexOfTerm, targetFragmentLength);
        String fragment = getTextFragmentRandomized(fulltext, searchTerm, indexOfTerm, targetFragmentLength);
        // fulltextFragment = getTextFragmentStatic(fulltext, targetFragmentLength, fulltextFragment, searchTerm,
        // indexOfTerm);

        indexOfTerm = fragment.toLowerCase().indexOf(searchTerm.toLowerCase());
        int indexOfSpace = fragment.indexOf(' ');
        if (indexOfTerm > indexOfSpace && indexOfSpace >= 0) {
            fragment = fragment.substring(indexOfSpace, fragment.length());
        }

        indexOfTerm = fragment.toLowerCase().indexOf(searchTerm.toLowerCase());

        if (indexOfTerm < fragment.lastIndexOf(' ')) {
            fragment = fragment.substring(0, fragment.lastIndexOf(' '));
        }

        indexOfTerm = fragment.toLowerCase().indexOf(searchTerm.toLowerCase());
        if (indexOfTerm >= 0) {
            fragment = applyHighlightingToPhrase(fragment, searchTerm);
            fragment = replaceHighlightingPlaceholders(fragment);
        }
        if (StringUtils.isNotBlank(fragment)) {
            // Check for unclosed HTML tags
            int lastIndexOfLT = fragment.lastIndexOf('<');
            int lastIndexOfGT = fragment.lastIndexOf('>');
            if (lastIndexOfLT != -1 && lastIndexOfLT > lastIndexOfGT) {
                fragment = fragment.substring(0, lastIndexOfLT).trim();
            }
            // fulltextFragment = fulltextFragment.replaceAll("[\\t\\n\\r]+", " ");
            // fulltextFragment = fulltextFragment.replace("<br>", " ");
            ret.add(fragment);
        }
        return lastIndex;
    }

    /**
     * Adds highlighting markup for all given terms to the phrase.
     *
     * @param phrase text to apply highlighting to
     * @param terms set of search terms to highlight within the phrase
     * @return phrase with highlighting markup around all matched terms
     * @should apply highlighting for all terms
     * @should skip single character terms
     */
    public static String applyHighlightingToPhrase(String phrase, Set<String> terms) {
        if (phrase == null) {
            throw new IllegalArgumentException("phrase may not be null");
        }
        if (terms == null) {
            throw new IllegalArgumentException("terms may not be null");
        }

        String highlightedValue = phrase;
        for (final String t : terms) {
            // Remove quotation
            String term = StringTools.removeQuotations(t);
            //remove fuzzy search suffix
            FuzzySearchTerm fuzzyTerm = new FuzzySearchTerm(term);
            term = fuzzyTerm.getTerm();
            // Highlighting single-character terms can take a long time, so skip them
            if (term.length() < 2) { //NOSONAR Debug
                continue;
            }
            term = SearchHelper.removeTruncation(term);
            // Un-escape Solr-escaped characters (e.g. "\-" -> "-") so the term matches the
            // unescaped metadata value; extraction keeps the escaped form for the Solr expand query.
            term = term.replaceAll("\\\\(.)", "$1");
            String normalizedPhrase = normalizeString(phrase);
            String normalizedTerm = normalizeString(term);
            if (contains(normalizedPhrase, normalizedTerm, fuzzyTerm.getMaxDistance())) {
                highlightedValue = SearchHelper.applyHighlightingToPhrase(highlightedValue, term);
                // logger.trace("highlighted value: {}", highlightedValue);  //NOSONAR Debug
            }
        }

        return highlightedValue;
    }

    /**
     * if maxDistance &lt;= 0, or either phrase or term is blank, simply return {@link StringUtils#contains(phrase, term)}. Otherwise check if the
     * phrase contains a word which has a Damerau-Levenshtein distance of at most maxDistance to the term
     *
     * @param phrase text to search within
     * @param term search term to look for in the phrase
     * @param maxDistance maximum allowed Damerau-Levenshtein edit distance (0 = exact match)
     * @return true if phrase contains term within maxDistance; false otherwise
     */
    public static boolean contains(String phrase, String term, int maxDistance) {
        if (maxDistance > 0 && StringUtils.isNoneBlank(phrase, term)) {
            Matcher matcher = Pattern.compile("[\\w-]+").matcher(phrase);
            while (matcher.find()) {
                String word = matcher.group();
                if (Math.abs(word.length() - term.length()) <= maxDistance) {
                    int distance = new DamerauLevenshtein(word, term).getSimilarity();
                    if (distance <= maxDistance) {
                        return true;
                    }
                }
            }
            return false;
        }

        return Strings.CS.contains(phrase, term);
    }

    /**
     * Recursively adds highlighting markup to all occurrences of the given term in the given phrase.
     *
     * @param phrase text to apply highlighting to
     * @param term search term to highlight within the phrase
     * @return phrase with highlighting markup around term
     * @should apply highlighting to all occurrences of term
     * @should ignore special characters
     * @should skip single character terms
     * @should not add highlighting to hyperlink urls
     */
    static String applyHighlightingToPhrase(String phrase, String term) {
        if (phrase == null) {
            throw new IllegalArgumentException("phrase may not be null");
        }
        if (term == null) {
            throw new IllegalArgumentException("term may not be null");
        }

        // Highlighting single-character terms can take a long time, so skip them
        if (term.length() < 2 || phrase.length() < 2) {
            return phrase;
        }

        StringBuilder sb = new StringBuilder();
        String normalizedPhrase = normalizeString(phrase);
        String normalizedTerm = normalizeString(term);
        int startIndex = normalizedPhrase.indexOf(normalizedTerm);
        if (startIndex == -1) {
            return phrase;
        }
        int endIndex = startIndex + term.length();
        String before = phrase.substring(0, startIndex);

        String highlightedTerm = applyHighlightingToTerm(phrase.substring(startIndex, endIndex));
        // logger.trace("highlighted term: {}", highlightedTerm); //NOSONAR Debug
        String after = phrase.substring(endIndex);

        return sb.append(applyHighlightingToPhrase(before, term)).append(highlightedTerm).append(applyHighlightingToPhrase(after, term)).toString();
    }

    /**
     * Remove any diacritic characters and replace any non.letter and non-digit characters with space.
     *
     * @param string input string to normalize
     * @return Normalized string
     * @should preserve digits
     * @should preserve latin chars
     * @should preserve hebrew chars
     * @should remove hyperlink html elements including terms
     */
    static String normalizeString(final String string) {
        if (string == null) {
            return null;
        }

        String ret = string;

        // Replace entire hyperink elements with spaces
        Matcher m = PATTERN_HYPHEN_LINK.matcher(ret);
        while (m.find()) {
            StringBuilder sb = new StringBuilder();
            sb.append(ret.substring(0, m.start()));
            for (int i = m.start(); i < m.end(); ++i) {
                sb.append(' ');
            }
            sb.append(ret.substring(m.end()));
            ret = sb.toString();
        }

        ret = Normalizer.normalize(ret, Normalizer.Form.NFD);

        // string = string.replaceAll(patternHyperlink.pattern(), " ");
        ret = ret.toLowerCase().replaceAll("\\p{M}", "").replaceAll("[^\\p{L}0-9#]", " ");
        ret = Normalizer.normalize(ret, Normalizer.Form.NFC);

        return ret;
    }

    /**
     *
     * @param term text to wrap with highlighting placeholder markup
     * @return term with highlighting markup
     * @should add span correctly
     */
    static String applyHighlightingToTerm(String term) {
        return new StringBuilder(PLACEHOLDER_HIGHLIGHTING_START).append(term).append(PLACEHOLDER_HIGHLIGHTING_END).toString();
    }

    /**
     * replaceHighlightingPlaceholders.
     *
     * @param phrase text containing highlighting placeholder markup
     * @return phrase with placeholders replaced by HTML mark tags
     * @should replace placeholders with html tags
     */
    public static String replaceHighlightingPlaceholders(String phrase) {
        return phrase.replace(PLACEHOLDER_HIGHLIGHTING_START, "<mark class=\"search-list--highlight\">")
                .replace(PLACEHOLDER_HIGHLIGHTING_END, "</mark>");
    }

    /**
     *
     * @param phrase text containing highlighting placeholder markup
     * @return phrase without highlighting placeholders
     * @should replace placeholders with empty strings
     */
    public static String removeHighlightingPlaceholders(String phrase) {
        return phrase.replace(PLACEHOLDER_HIGHLIGHTING_START, "").replace(PLACEHOLDER_HIGHLIGHTING_END, "");
    }

    /**
     * @param fulltext complete full-text string
     * @param targetFragmentLength desired approximate length of the text fragment
     * @param fulltextFragment current fragment; returns unmodified if non-empty
     * @param searchTerm matched search term
     * @param indexOfTerm character index of the matched term in the full-text
     * @return Text fragment
     */
    @SuppressWarnings("unused")
    private static String getTextFragmentStatic(String fulltext, int targetFragmentLength, final String fulltextFragment, String searchTerm,
            int indexOfTerm) {
        if (fulltextFragment.length() == 0) {
            int start = 0;
            int end = fulltext.toLowerCase().length();
            int halfLength = targetFragmentLength / 2;
            // Use the position first found search term to determine the displayed fulltext fragment
            if (indexOfTerm > halfLength) {
                start = indexOfTerm - halfLength;
            }
            if (end - (indexOfTerm + searchTerm.length()) > halfLength) {
                end = indexOfTerm + searchTerm.length() + halfLength;
            }
            return fulltext.substring(start, end);
        }
        return fulltextFragment;
    }

    /**
     * @param fulltext complete full-text string
     * @param searchTerm matched search term used to anchor the fragment
     * @param indexOfTerm character index of the matched term in the full-text
     * @param fragmentLength desired length of the returned text fragment
     * @return Text fragment
     */
    private static String getTextFragmentRandomized(String fulltext, String searchTerm, int indexOfTerm, int fragmentLength) {

        int minDistanceFromEdge = 10;

        int fragmentStartIndexFloor = Math.max(0, indexOfTerm + minDistanceFromEdge - (fragmentLength - searchTerm.length()));
        int fragmentStartIndexCeil = Math.max(0, indexOfTerm - minDistanceFromEdge);

        int fragmentStartIndex = fragmentStartIndexFloor + RANDOM.nextInt(Math.max(1, fragmentStartIndexCeil - fragmentStartIndexFloor));
        int fragmentEndIndex = Math.min(fulltext.length(), fragmentStartIndex + fragmentLength);

        return fulltext.substring(fragmentStartIndex, fragmentEndIndex);
    }

    /**
     * @param fulltext complete full-text string
     * @param searchTerm matched search term used to anchor the fragment
     * @param indexOfTerm character index of the matched term in the full-text
     * @param fragmentLength desired length of the returned text fragment
     * @return Text fragment
     */
    @SuppressWarnings("unused")
    private static String getTextFragmentFromLine(String fulltext, String searchTerm, int indexOfTerm, int fragmentLength) {
        String fulltextFragment;
        String stringBefore = fulltext.substring(0, indexOfTerm);
        String stringAfter = fulltext.substring(indexOfTerm + searchTerm.length());
        int halfLength = fragmentLength / 2;

        int lineStartIndex = Math.max(0, Math.max(indexOfTerm - halfLength, stringBefore.lastIndexOf(System.lineSeparator())));
        int lineEndIndex = Math.min(fulltext.length(),
                Math.min(indexOfTerm + halfLength, indexOfTerm + searchTerm.length() + stringAfter.indexOf(System.lineSeparator())));

        fulltextFragment = fulltext.substring(lineStartIndex, lineEndIndex);
        return fulltextFragment;
    }

    /**
     * Returns the live number of volumes belonging to the given anchor, i.e. the current count of ISWORK records that reference it via PI_PARENT.
     * Computed at query time rather than read from the anchor's stored NUMVOLUMES field, so it reflects volumes added or removed since the anchor was
     * last (re-)indexed.
     *
     * @param anchorPi PI of the anchor record
     * @return the current number of volumes
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static long getVolumeCount(String anchorPi) throws PresentationException, IndexUnreachableException {
        return IndexAccess.filtered()
                .getHitCount(new StringBuilder(SolrConstants.PI_PARENT).append(":\"")
                        .append(anchorPi)
                        .append("\" AND ")
                        .append(SolrConstants.ISWORK)
                        .append(":true")
                        .toString());
    }

    /**
     * Returns the live number of members of the given group (e.g. the episodes of a podcast), i.e. the current count of ISWORK records that reference
     * it via the given GROUPID_* field. Computed at query time, so it reflects members added or removed since the group was last indexed.
     *
     * @param groupIdField Group identifier field of the group (value of its GROUPTYPE field), e.g. GROUPID_PODCAST
     * @param groupPi PI of the group record
     * @return the current number of group members; 0 if groupIdField is not a GROUPID_* field or groupPi is blank
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return correct count
     * @should return zero if group id field invalid
     */
    public static long getGroupMemberCount(String groupIdField, String groupPi) throws PresentationException, IndexUnreachableException {
        if (StringUtils.isBlank(groupPi) || groupIdField == null || !PATTERN_GROUPID_FIELD.matcher(groupIdField).matches()) {
            return 0;
        }
        return IndexAccess.filtered()
                .getHitCount(new StringBuilder("+").append(groupIdField)
                        .append(':')
                        .append(ClientUtils.escapeQueryChars(groupPi))
                        .append(" +")
                        .append(SolrConstants.ISWORK)
                        .append(":true")
                        .toString());
    }

    /**
     * Returns a list of values for a given facet field and the given query.
     *
     * @param query Solr search query string
     * @param facetFieldName Solr field name to collect facet values from
     * @param facetMinCount minimum document count for a facet value to be included
     * @return list of facet value strings
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return correct values via json response
     */
    public static List<String> getFacetValues(String query, String facetFieldName, int facetMinCount)
            throws PresentationException, IndexUnreachableException {
        return getFacetValues(IndexAccess.filtered(), query, facetFieldName, facetMinCount);
    }

    /**
     * Returns a list of values for a given facet field and the given query, queried through the given index access.
     *
     * @param index index access used for the query
     * @param query Solr search query string
     * @param facetFieldName Solr field name to collect facet values from
     * @param facetMinCount minimum document count for a facet value to be included
     * @return list of facet value strings
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static List<String> getFacetValues(IndexAccess index, String query, String facetFieldName, int facetMinCount)
            throws PresentationException, IndexUnreachableException {
        // logger.trace("getFacetValues: {} / {}", query, facetFieldName);
        return getFacetValues(index, query, facetifyField(facetFieldName), null, facetMinCount, null);
    }

    /**
     * Returns a list of values for a given facet field and the given query.
     *
     * @param query Solr search query string
     * @param facetFieldName Solr field name to collect facet values from
     * @param facetPrefix The facet field value must start with these characters. Ignored if null or blank
     * @param facetMinCount minimum document count for a facet value to be included
     * @param params additional Solr query parameters
     * @return list of facet value strings
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return correct values via json response
     */
    public static List<String> getFacetValues(String query, final String facetFieldName, String facetPrefix, int facetMinCount,
            Map<String, String> params) throws PresentationException, IndexUnreachableException {
        return getFacetValues(IndexAccess.filtered(), query, facetFieldName, facetPrefix, facetMinCount, params);
    }

    /**
     * Returns a list of values for a given facet field and the given query, queried through the given index access.
     *
     * @param index index access used for the query
     * @param query Solr search query string
     * @param facetFieldName Solr field name to collect facet values from
     * @param facetPrefix The facet field value must start with these characters. Ignored if null or blank
     * @param facetMinCount minimum document count for a facet value to be included
     * @param params additional Solr query parameters
     * @return list of facet value strings
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static List<String> getFacetValues(IndexAccess index, String query, final String facetFieldName, String facetPrefix,
            int facetMinCount, Map<String, String> params) throws PresentationException, IndexUnreachableException {
        // logger.trace("getFacetValues: {}", query); //NOSONAR Debug
        if (StringUtils.isEmpty(query)) {
            throw new IllegalArgumentException("query may not be null or empty");
        }
        if (StringUtils.isEmpty(facetFieldName)) {
            throw new IllegalArgumentException("facetFieldName may not be null or empty");
        }

        String useFacetFieldName = facetFieldName;
        boolean json = false;
        List<String> facetFieldNames = new ArrayList<>(1);
        if (useFacetFieldName.startsWith("json:")) {
            json = true;
            useFacetFieldName = useFacetFieldName.substring(5);
        } else {
            facetFieldNames.add(useFacetFieldName);
        }
        try {
            QueryResponse resp = index.searchFacetsAndStatistics(query, null, facetFieldNames, facetMinCount, facetPrefix, params, false);

            if (resp == null) {
                logger.warn("Query '{}' to SOLR returned null response");
                return Collections.emptyList();
            }

            FacetField facetField = resp.getFacetField(useFacetFieldName);

            if (json && resp.getJsonFacetingResponse() != null && resp.getJsonFacetingResponse().getStatValue(useFacetFieldName) != null) {
                return Collections.singletonList(String.valueOf(resp.getJsonFacetingResponse().getStatValue(useFacetFieldName)));
            }

            if (facetField == null) {
                return Collections.emptyList();
            }

            List<String> ret = new ArrayList<>(facetField.getValueCount());
            for (Count count : facetField.getValues()) {
                if (StringUtils.isNotEmpty(count.getName()) && count.getCount() >= facetMinCount) {
                    if (count.getName().startsWith("\\u0001")) {
                        continue;
                    }
                    ret.add(count.getName());
                }
            }
            return ret;
        } catch (SolrException e) {
            throw new IndexUnreachableException("Error communication with solr: " + e.toString());
        }
    }

    /**
     *
     * @param bmfc browsing menu field configuration to query
     * @param startsWith optional prefix to filter terms by first character(s)
     * @param filterQuery optional additional Solr filter query
     * @param language language code for language-specific fields
     * @return Number of found terms
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public static int getFilteredTermsCount(BrowsingMenuFieldConfig bmfc, String startsWith, String filterQuery, String language)
            throws PresentationException, IndexUnreachableException {
        if (bmfc == null) {
            throw new IllegalArgumentException("bmfc may not be null");
        }

        String mainField = bmfc.getFieldForLanguage(language);
        if (logger.isTraceEnabled()) {
            logger.trace("getFilteredTermsCount: {} ({})", mainField, startsWith);
        }
        List<StringPair> sortFields =
                StringUtils.isEmpty(bmfc.getSortField()) ? null : Collections.singletonList(new StringPair(bmfc.getSortField(), "asc"));
        QueryResponse resp = getFilteredTermsFromIndex(bmfc, startsWith, filterQuery, sortFields, 0, 0, language);
        logger.trace("getFilteredTermsCount hits: {}", resp.getResults().getNumFound());

        if (bmfc.getField() == null) {
            return 0;
        }

        int ret = 0;
        String facetField =
                StringUtils.isNotEmpty(bmfc.getSortField()) ? SearchHelper.facetifyField(bmfc.getSortField())
                        : SearchHelper.facetifyField(mainField);
        if (resp.getFacetField(facetField) != null) {
            for (Count count : resp.getFacetField(facetField).getValues()) {
                if (count.getCount() == 0
                        || (StringUtils.isNotEmpty(startsWith) && !Strings.CI.startsWith(count.getName(), startsWith.toLowerCase()))) {
                    continue;
                }
                ret++;
            }
        }
        logger.debug("getFilteredTermsCount result: {}", ret);
        return ret;
    }

    /**
     * Generates starting character filters for term browsing, using facets.
     * 
     * @param bmfc browsing menu field configuration to query
     * @param filterQuery optional additional Solr filter query
     * @param locale locale used to select language-specific fields
     * @return {@code List<String>}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public static List<String> collectAvailableTermFilters(BrowsingMenuFieldConfig bmfc, String filterQuery, Locale locale)
            throws PresentationException, IndexUnreachableException {
        StringBuilder sbQuery = new StringBuilder("+");
        String facetMainField = SearchHelper.facetifyField(bmfc.getFieldForLanguage(locale.getLanguage()));
        if (StringUtils.isNotEmpty(bmfc.getSortField())) {
            // TODO language-specific sort field
            sbQuery.append(bmfc.getSortField());
        } else {
            sbQuery.append(bmfc.getFieldForLanguage(locale.getLanguage()));
        }
        sbQuery.append(":[* TO *] ");
        if (bmfc.isRecordsAndAnchorsOnly()) {
            sbQuery.append(ALL_RECORDS_QUERY);
        }

        // Add passed filter queries
        List<String> filterQueries = new ArrayList<>();
        if (StringUtils.isNotEmpty(filterQuery)) {
            filterQueries.add(filterQuery);
        }

        // Add configured filter queries
        if (!bmfc.getFilterQueries().isEmpty()) {
            filterQueries.addAll(bmfc.getFilterQueries());
        }

        String query = buildFinalQuery(sbQuery.toString(), false, SearchAggregationType.NO_AGGREGATION);
        String facetSortField = null;
        if (StringUtils.isNotEmpty(bmfc.getSortField())) {
            facetSortField = SearchHelper.facetifyField(bmfc.getSortField());
        }
        List<String> facetFields = Collections.singletonList(facetMainField);
        if (StringUtils.isNotEmpty(facetSortField)) {
            // Add facetified sort field to facet fields (SORT_ fields don't work for faceting)
            facetFields = new ArrayList<>(facetFields);
            facetFields.add(facetSortField);
        }

        QueryResponse qr = IndexAccess.filtered().searchFacetsAndStatistics(query, filterQueries, facetFields, 1, null, null, false);

        String useField = null;
        if (qr.getFacetField(facetSortField) != null) {
            // Prefer facets from sort field
            useField = facetSortField;
        } else if (qr.getFacetField(facetMainField) != null) {
            // main field fallback
            useField = facetMainField;
        }

        Set<String> alreadyAdded = new HashSet<>();
        List<String> ret = new ArrayList<>();
        if (useField != null) {
            boolean ignoreLeadingChars =
                    StringUtils.isNotEmpty(DataManager.getInstance().getConfiguration().getBrowsingMenuSortingIgnoreLeadingChars());
            for (Count count : qr.getFacetField(useField).getValues()) {
                String firstChar;
                if (ignoreLeadingChars) {
                    // Exclude leading characters from filters explicitly configured to be ignored
                    firstChar = BrowseTermComparator.normalizeString(count.getName(),
                            DataManager.getInstance().getConfiguration().getBrowsingMenuSortingIgnoreLeadingChars())
                            .trim()
                            .substring(0, 1)
                            .toUpperCase();
                } else {
                    firstChar = count.getName().substring(0, 1).toUpperCase();
                }
                if (!alreadyAdded.contains(firstChar)) {
                    ret.add(firstChar);
                    alreadyAdded.add(firstChar);
                }
            }
            Collections.sort(ret, new AlphanumCollatorComparator(Collator.getInstance(locale)));
        }

        return ret;
    }

    /**
     * Returns a list of index terms for the given field name. This method uses the slower doc search instead of term search, but can be filtered with
     * a query.
     *
     * @param bmfc browsing menu field configuration defining the field to browse
     * @param startsWith optional prefix to filter terms by first character(s)
     * @param filterQuery optional additional Solr filter query
     * @param start index of the first result (pagination)
     * @param rows maximum number of results to return
     * @param comparator comparator used to sort the resulting browse terms
     * @param language language code for language-specific fields
     * @return list of browse terms matching the given criteria
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should be thread safe when counting terms
     * @should list terms of accessible works
     */
    public static List<BrowseTerm> getFilteredTerms(BrowsingMenuFieldConfig bmfc, String startsWith, String filterQuery, int start, final int rows,
            Comparator<BrowseTerm> comparator, String language) throws PresentationException, IndexUnreachableException {
        if (bmfc == null) {
            throw new IllegalArgumentException("bmfc may not be null");
        }

        String mainField = bmfc.getFieldForLanguage(language);
        if (logger.isTraceEnabled()) {
            logger.trace("getFilteredTerms: {} ({})", mainField, startsWith);
        }
        List<BrowseTerm> ret = new ArrayList<>();
        ConcurrentMap<String, BrowseTerm> terms = new ConcurrentHashMap<>();

        // If only browsing top level documents, use faceting for faster performance
        int returnRows = rows;
        if (bmfc.isRecordsAndAnchorsOnly()) {
            returnRows = 0;
        }

        List<StringPair> sortFields =
                StringUtils.isEmpty(bmfc.getSortField()) ? null : Collections.singletonList(new StringPair(bmfc.getSortField(), "asc"));
        QueryResponse resp = getFilteredTermsFromIndex(bmfc, startsWith, filterQuery, sortFields, start, returnRows, language);
        logger.debug("getFilteredTerms hits: {}", resp.getResults().getNumFound());
        String facetMainField = SearchHelper.facetifyField(mainField);
        String facetSortField = null;
        if (StringUtils.isNotEmpty(bmfc.getSortField())) {
            facetSortField = SearchHelper.facetifyField(bmfc.getSortField());
        }
        if (resp.getResults().isEmpty()) {
            // If only browsing records and anchors, use faceting
            String useField = null;
            if (resp.getFacetField(facetSortField) != null) {
                // Prefer facets from sort field
                useField = facetSortField;
            } else if (resp.getFacetField(facetMainField) != null) {
                // main field fallback
                useField = facetMainField;
            }
            if (useField != null) {
                for (Count count : resp.getFacetField(useField).getValues()) {
                    if (StringUtils.isNotEmpty(startsWith) && !"-".equals(startsWith)
                            && !Strings.CI.startsWith(count.getName(), startsWith)) {
                        // logger.trace("Skipping term: {}, compareTerm: {}, sortTerm: {}, translate: {}", //NOSONAR Debug
                        // term, compareTerm, sortTerm, bmfc.isTranslate());
                        continue;
                    }
                    terms.put(count.getName(),
                            new BrowseTerm(count.getName(), null,
                                    bmfc.isTranslate() ? ViewerResourceBundle.getTranslations(count.getName()) : null)
                                            .setHitCount(count.getCount()));
                }
            }
        } else {
            // Without filtering or using alphabetical filtering
            // Parallel processing of hits (if sorting field is provided), requires compiler level 1.8
            //                ((List<SolrDocument>) resp.getResults()).parallelStream()
            //                        .forEach(doc -> processSolrResult(doc, bmfc, startsWith, terms, true, language));

            // Sequential processing (doesn't break the sorting done by Solr)
            for (SolrDocument doc : resp.getResults()) {
                processSolrResult(doc, bmfc, startsWith, terms, true, language);
            }
        }

        if (!terms.isEmpty()) {
            ret = new ArrayList<>(terms.values());
            if (comparator != null) {
                Collections.sort(ret, comparator);
            }
        }

        logger.debug("getFilteredTerms end: {} terms found.", ret.size());
        return ret;
    }

    /**
     *
     * @param bmfc browsing menu field configuration to query
     * @param startsWith optional prefix to filter terms by first character(s)
     * @param filterQuery optional additional Solr filter query
     * @param sortFields list of sort field/order pairs
     * @param start index of the first result (pagination)
     * @param rows maximum number of results to return
     * @param language language code for language-specific fields
     * @return {@link QueryResponse}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should contain facets for the main field
     * @should contain facets for the sort field
     * @should not throw exception when startsWith contains special solr characters
     */
    static QueryResponse getFilteredTermsFromIndex(BrowsingMenuFieldConfig bmfc, String startsWith, String filterQuery, List<StringPair> sortFields,
            int start, int rows, String language) throws PresentationException, IndexUnreachableException {
        String mainField = bmfc.getFieldForLanguage(language);
        if (logger.isTraceEnabled()) {
            logger.trace("getFilteredTermsFromIndex: {} ({})", mainField, startsWith);
        }

        List<String> fields = new ArrayList<>(3);
        fields.add(SolrConstants.PI_TOPSTRUCT);
        fields.add(mainField);

        StringBuilder sbQuery = new StringBuilder();
        sbQuery.append('+');
        // TODO language-specific sort field
        if (StringUtils.isNotEmpty(bmfc.getSortField())) {
            sbQuery.append(bmfc.getSortField());
            fields.add(bmfc.getSortField());
            fields.add(SearchHelper.facetifyField(bmfc.getSortField()));
            fields.add(SearchHelper.facetifyField(mainField));
        } else {
            sbQuery.append(mainField);
        }
        sbQuery.append(":[* TO *] ");
        if (bmfc.isRecordsAndAnchorsOnly()) {
            sbQuery.append(ALL_RECORDS_QUERY);
        }

        List<String> filterQueries = new ArrayList<>();
        if (StringUtils.isNotEmpty(filterQuery)) {
            filterQueries.add(filterQuery);
        }

        // If no separate sorting field is configured, add startsWith to the filter queries
        if (StringUtils.isEmpty(bmfc.getSortField()) && StringUtils.isNotEmpty(startsWith)) {
            // Escape special Solr characters in startsWith to prevent syntax errors (e.g. parentheses)
            filterQueries.add(mainField + ":" + ClientUtils.escapeQueryChars(startsWith) + "*");
        }

        // Add configured filter queries
        if (!bmfc.getFilterQueries().isEmpty()) {
            filterQueries.addAll(bmfc.getFilterQueries());
        }

        // logger.trace("getFilteredTermsFromIndex startsWith: {}", startsWith); //NOSONAR Debug
        String query = buildFinalQuery(sbQuery.toString(), false, SearchAggregationType.NO_AGGREGATION);
        logger.trace("getFilteredTermsFromIndex query: {}", query);
        if (logger.isTraceEnabled()) {
            for (String fq : filterQueries) {
                logger.trace("getFilteredTermsFromIndex filter query: {}", fq);
            }
        }

        List<String> facetFields = Collections.singletonList(SearchHelper.facetifyField(mainField));
        if (StringUtils.isNotEmpty(bmfc.getSortField())) {
            // Add facetified sort field to facet fields (SORT_ fields don't work for faceting)
            facetFields = new ArrayList<>(facetFields);
            facetFields.add(SearchHelper.facetifyField(bmfc.getSortField()));
        }
        Map<String, String> params = new HashMap<>();
        IndexAccess index = IndexAccess.filtered();
        long hitCount = index.getHitCount(query, filterQueries);
        logger.trace("row count: {}", hitCount);

        // Faceting (no rows requested or expected row count too high)
        if ((rows == 0 || hitCount > DataManager.getInstance().getConfiguration().getBrowsingMenuIndexSizeThreshold())
                && StringUtils.isEmpty(bmfc.getSortField())) {
            logger.trace("Using facets");
            // params.put("facet.sort", "index");
            // params.put("facet.offset", String.valueOf(start));
            // if (rows > 0) {
            //     params.put("facet.limit", String.valueOf(rows));
            // }
            if (StringUtils.isNotEmpty(startsWith)) {
                params.put("facet.prefix", startsWith);
            }
            return index.searchFacetsAndStatistics(query, filterQueries, facetFields, 1, startsWith, params, false);
        }

        // Docs (required for correct mapping of sorting vs displayed term names, but may time out if doc count is too high)
        return index.search(query, start, rows, sortFields, facetFields, fields, filterQueries, params);
    }

    /**
     * Extracts terms from the given Solr document and adds them to the terms map, if applicable. Can be executed in parallel, provided
     * <code>terms</code> and <code>usedTerms</code> are synchronized.
     *
     * @param doc Solr document to extract browse terms from
     * @param bmfc browsing menu field configuration defining the field to extract
     * @param startsWith optional prefix to filter terms by first character(s)
     * @param terms Map of terms collected so far.
     * @param aggregateHits if true, count each record only once per term
     * @param language language code for language-specific fields
     */
    private static void processSolrResult(SolrDocument doc, BrowsingMenuFieldConfig bmfc, String startsWith,
            ConcurrentMap<String, BrowseTerm> terms, boolean aggregateHits, String language) {
        // logger.trace("processSolrResult thread {}", Thread.currentThread().getId()); //NOSONAR Debug
        List<String> termList = SolrTools.getMetadataValues(doc, bmfc.getFieldForLanguage(language));
        if (termList.isEmpty()) {
            return;
        }

        String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
        Set<String> usedTermsInCurrentDoc = new HashSet<>();
        int count = -1;
        //        Collections.sort(termList);
        for (String term : termList) {
            count++;
            if (StringUtils.isEmpty(term)) {
                continue;
            }

            // Only add to hit count if the same string is not in the same doc
            if (usedTermsInCurrentDoc.contains(term)) {
                continue;
            }

            // Sort field value should only represent the first term instance
            String sortTerm = count == 0 ? SolrTools.getSingleFieldStringValue(doc, bmfc.getSortField()) : null;
            String compareTerm = term;
            if (StringUtils.isNotEmpty(sortTerm)) {
                compareTerm = sortTerm;
            } else if (bmfc.getSortField() != null) {
                // Only the first term will have a matching sort field, so attempt a fallback to a facetified variant
                List<String> facetifiedSortTermValues = SolrTools.getMetadataValues(doc, SearchHelper.facetifyField(bmfc.getSortField()));
                String bestMatch = null;
                // Look for exact match
                for (String val : facetifiedSortTermValues) {
                    if (Strings.CI.equals(val, term)) {
                        bestMatch = val;
                        break;
                    }
                }
                // Look for most similar value
                if (StringUtils.isEmpty(bestMatch)) {
                    bestMatch = StringTools.findBestMatch(term, facetifiedSortTermValues, language);
                }
                if (StringUtils.isNotEmpty(bestMatch)) {
                    compareTerm = bestMatch;
                    sortTerm = bestMatch;
                }
            }
            if (StringUtils.isNotEmpty(DataManager.getInstance().getConfiguration().getBrowsingMenuSortingIgnoreLeadingChars())) {
                // Exclude leading characters from filters explicitly configured to be ignored
                compareTerm = BrowseTermComparator.normalizeString(compareTerm,
                        DataManager.getInstance().getConfiguration().getBrowsingMenuSortingIgnoreLeadingChars()).trim();
            }
            if (StringUtils.isNotEmpty(startsWith) && !"-".equals(startsWith) && !Strings.CI.startsWith(compareTerm, startsWith)) {
                // logger.trace("Skipping term: {}, compareTerm: {}, sortTerm: {}, translate: {}", //NOSONAR Debug
                // term, compareTerm, sortTerm, bmfc.isTranslate()); //NOSONAR Debug
                continue;
            }

            BrowseTerm browseTerm = terms.get(term);
            if (browseTerm == null) {
                synchronized (LOCK) {
                    // Another thread may have added this term by now
                    if (!terms.containsKey(term)) {
                        // logger.trace("Adding term: {}, compareTerm: {}, sortTerm: {}, translate: {}", //NOSONAR Debug
                        // term, compareTerm, sortTerm, bmfc.isTranslate()); //NOSONAR Debug
                        terms.put(term, new BrowseTerm(term, sortTerm, bmfc.isTranslate() ? ViewerResourceBundle.getTranslations(term) : null));
                    }
                }
                browseTerm = terms.get(term);
            }

            // If using aggregated search, do not count instances of records that already have been counted
            if (aggregateHits && browseTerm.getPiList().contains(pi)) {
                continue;
            }

            browseTerm.addToHitCount(1);
            browseTerm.getPiList().add(pi);
            usedTermsInCurrentDoc.add(term);
        }
    }

    /**
     * Parses the given Solr query for field values and returns them as a set of strings.
     *
     * @param query Solr query string to parse for field:value pairs
     * @param discriminatorValue current sub-theme discriminator value to exclude from terms
     * @return map of Solr field names to sets of extracted search terms
     * @should extract all values from query except from NOT blocks
     * @should extract separate term sets per field when query contains multiple phrase clauses
     * @should preserve escaped double quotes within extracted phrase terms
     * @should skip discriminator value
     * @should not remove truncation
     * @should throw IllegalArgumentException if query is null
     * @should add title terms field
     * @should remove proximity search tokens
     * @should remove fuzzy search tokens
     * @should remove range values
     * @should remove operators from field names
     * @should extract a valid closed phrase when value contains escaped parentheses
     */
    public static Map<String, Set<String>> extractSearchTermsFromQuery(final String query, String discriminatorValue) {
        logger.trace("extractSearchTermsFromQuery:{}", query);
        if (query == null) {
            throw new IllegalArgumentException("query may not be null");
        }

        String q = query;
        Set<String> stopwords = DataManager.getInstance().getConfiguration().getStopwords();
        // Do not extract a currently set discriminator value
        if (StringUtils.isNotEmpty(discriminatorValue)) {
            stopwords.add(discriminatorValue);
        }
        // Remove all NOT(*) parts
        Matcher mNot = PATTERN_NOT_BRACKETS.matcher(q);
        while (mNot.find()) {
            q = q.replace(q.substring(mNot.start(), mNot.end()), "");
        }
        mNot = PATTERN_NOT.matcher(q);
        while (mNot.find()) {
            q = q.replace(q.substring(mNot.start(), mNot.end()), "");
        }

        // Remove parentheses, ANDs and ORs
        q = q.replace("(", "@").replace(")", "@").replace(SolrConstants.SOLR_QUERY_AND, " ").replace(SolrConstants.SOLR_QUERY_OR, " ");

        Map<String, Set<String>> ret = new HashMap<>();
        ret.put(TITLE_TERMS, new HashSet<>());

        // Drop proximity search tokens
        q = q.replaceAll(PATTERN_PROXIMITY_SEARCH_TOKEN.pattern(), "");

        // Drop year ranges
        q = q.replaceAll(PATTERN_YEAR_RANGE.pattern(), "");

        // Use a copy of the query because the original query gets shortened after every match, causing an IOOBE eventually
        String queryCopy = q;

        // Extract phrases and add them directly
        logger.trace("checking for phrases in: {}", queryCopy);
        Matcher mPhrases = PATTERN_FIELD_PHRASE.matcher(queryCopy);
        while (mPhrases.find()) {
            String phrase = queryCopy.substring(mPhrases.start(), mPhrases.end());
            // logger.trace("phrase: {}", phrase);
            String[] phraseSplit = phrase.split(":", 2);
            String field = phraseSplit[0];
            switch (field) {
                case SolrConstants.SUPERDEFAULT:
                    field = SolrConstants.DEFAULT;
                    break;
                case SolrConstants.SUPERFULLTEXT:
                    field = SolrConstants.FULLTEXT;
                    break;
                case SolrConstants.SUPERUGCTERMS:
                    field = SolrConstants.UGCTERMS;
                    break;
                case SolrConstants.SUPERSEARCHTERMS_ARCHIVE:
                    field = SolrConstants.SEARCHTERMS_ARCHIVE;
                    break;
                default:
                    if (field.endsWith(SolrConstants.SUFFIX_UNTOKENIZED)) {
                        field = field.substring(0, field.length() - SolrConstants.SUFFIX_UNTOKENIZED.length());
                    }
                    break;
            }

            // Remove Solr-escaped paren markers (\@ came from \( or \)) before removing plain @,
            // so the backslash is not left dangling and the phrase term remains valid Solr syntax
            String phraseWithoutQuotation = phraseSplit[1].replace("\\@", "").replace("@", "");
            phraseWithoutQuotation = unquoteValue(phraseWithoutQuotation, true); // remove outer double quotes
            if (!phraseWithoutQuotation.isEmpty() && !stopwords.contains(phraseWithoutQuotation)) {
                if (ret.get(field) == null) {
                    ret.put(field, new HashSet<>());
                }
                // logger.trace("term: {}:{}", field, phraseWithoutQuotation); //NOSONAR Debug
                // TODO Check why quotes were removed here, they're needed for the expand query
                ret.get(field).add("\"" + phraseWithoutQuotation + "\"");
            }
            q = q.replace(phrase, "");
            ret.get(TITLE_TERMS).add("\"" + phraseWithoutQuotation + "\"");
        }

        // Split into FIELD:value pairs
        String[] querySplit = q.split(SEARCH_QUERY_SPLIT_REGEX);
        String currentField = null;
        for (final String queryPart : querySplit) {
            String s = queryPart.replace("@", " ").trim();
            // logger.error("term: {}", s); //NOSONAR Debug
            // Extract the value part
            if (s.contains(":") && !s.startsWith(":")) {
                int split = s.indexOf(':');
                String field = s.substring(0, split);
                String value = s.length() > split ? s.substring(split + 1) : null;
                if (StringUtils.isNotBlank(value)) {
                    if (value.trim().equals("+")) {
                        continue;
                    }
                    currentField = field;
                    value = value.trim();

                    // Remove operators before field name
                    if (currentField.charAt(0) == '+' || currentField.charAt(0) == '-') {
                        currentField = currentField.substring(1).trim();
                    }

                    switch (currentField) {
                        case SolrConstants.SUPERDEFAULT:
                            currentField = SolrConstants.DEFAULT;
                            break;
                        case SolrConstants.SUPERFULLTEXT:
                            currentField = SolrConstants.FULLTEXT;
                            break;
                        case SolrConstants.SUPERUGCTERMS:
                            currentField = SolrConstants.UGCTERMS;
                            break;
                        case SolrConstants.SUPERSEARCHTERMS_ARCHIVE:
                            currentField = SolrConstants.SEARCHTERMS_ARCHIVE;
                            break;
                        default:
                            break;
                    }
                    if (currentField.endsWith(SolrConstants.SUFFIX_UNTOKENIZED)) {
                        currentField = currentField.substring(0, currentField.length() - SolrConstants.SUFFIX_UNTOKENIZED.length());
                    }
                    // Remove quotation marks from phrases
                    if (value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"') {
                        value = value.replace("\"", "");
                    }
                    // Skip values in stopwords and duplicates for fuzzy search
                    if (!value.isEmpty() && !stopwords.contains(value) && !value.matches(".*~[1-2]$")) {
                        if (ret.get(currentField) == null) {
                            ret.put(currentField, new HashSet<>());
                        }
                        ret.get(currentField).add(value);
                        switch (currentField) {
                            // Do not add values to title terms for certain fields (expand as necessary)
                            case SolrConstants.ACCESSCONDITION:
                            case SolrConstants.DC:
                            case SolrConstants.DOCSTRCT:
                            case SolrConstants.DOCTYPE:
                            case SolrConstants.IDDOC:
                                break;
                            default:
                                if (!"true".equals(value.trim())) {
                                    ret.get(TITLE_TERMS).add("(" + value + ")");
                                }
                                break;
                        }
                    }
                }
            } else if (!s.isEmpty() && !stopwords.contains(s)) {
                // single values w/o a field

                // Skip duplicates for fuzzy search
                if (s.trim().equals("+") || s.matches(".*~[1-2]$")) {
                    continue;
                }
                if (currentField == null) {
                    currentField = SolrConstants.DEFAULT;
                } else if (currentField.endsWith(SolrConstants.SUFFIX_UNTOKENIZED)) {
                    currentField = currentField.substring(0, currentField.length() - SolrConstants.SUFFIX_UNTOKENIZED.length());
                }
                if (ret.get(currentField) == null) {
                    ret.put(currentField, new HashSet<>());
                }
                ret.get(currentField).add(s);
                ret.get(TITLE_TERMS).add("(" + s + ")");
            }
        }

        return ret;
    }

    /**
     * Removes outer double quotes from the given value.
     * 
     * @param value the string value to unquote
     * @param containsEscapedDoubleQuotes Use true if inner double quotes are already backslash-escaped, false otherwise
     * @return value without surrounding quotation marks
     * @should return value if blank
     * @should return value if not in quotes
     * @should remove outer quotes and proximity suffix while preserving inner escaped quotes
     */
    public static String unquoteValue(String value, boolean containsEscapedDoubleQuotes) {
        if (StringUtils.isNotBlank(value)) {
            int start = 0;
            int end = value.length();
            int tildeIndex = value.lastIndexOf('~');
            if (tildeIndex > 0 && value.substring(tildeIndex + 1).matches("\\d+")) {
                end = tildeIndex;
            }

            if (end - start >= 2 && value.charAt(start) == '"' && value.charAt(end - 1) == '"') {
                return value.substring(start + 1, end - 1);
            }
        }

        return value;
    }

    /**
     *
     * @param query Solr search query string to parse
     * @param facetString serialized facet selection string
     * @param template Advanced search fields template
     * @param language language code for field labels
     * @return Parsed {@link SearchQueryGroup}
     * @should parse regular search query and recognize NOT operator for negated subquery
     * @should parse range query into item with value and value2 bounds
     * @should parse facet string into query items with correct fields and AND operators
     * @should parse phrase search query into group with a n d operator and correct field value pairs
     * @should parse mixed query with phrase regular range and facet items into six query items
     */
    public static SearchQueryGroup parseSearchQueryGroupFromQuery(final String query, String facetString, String template, String language) {
        logger.trace("parseSearchQueryGroupFromQuery: {}", query);
        SearchQueryGroup ret =
                new SearchQueryGroup(DataManager.getInstance().getConfiguration().getAdvancedSearchFields(template, true, language), template);

        List<List<StringPair>> allPairs = new ArrayList<>();
        List<Set<String>> allFieldNames = new ArrayList<>();
        List<SearchItemOperator> operators = new ArrayList<>();
        String q = query;

        // Remove outer parentheses
        if (q.startsWith("((") && q.endsWith("))")) {
            q = q.substring(1, q.length() - 1);
        }

        String queryRemainder = q;
        Matcher mAllItems = PATTERN_ALL_ITEMS.matcher(q);
        while (mAllItems.find()) {
            String itemQuery = mAllItems.group();
            logger.trace("item query: {}", itemQuery);
            queryRemainder = queryRemainder.replace(itemQuery, "");

            Matcher mPhraseItem = PATTERN_PHRASE_ITEMS.matcher(itemQuery);

            Matcher mRegularItem = PATTERN_REGULAR_ITEMS.matcher(itemQuery);

            Matcher mRangeItem = PATTERN_RANGE_ITEMS.matcher(itemQuery);

            if (mPhraseItem.find()) {
                // Phrase search
                logger.trace("phrase item: {}", itemQuery);
                String op = mPhraseItem.group(1);
                SearchItemOperator operator = SearchItemOperator.OR;
                if (StringUtils.isNotEmpty(op)) {
                    switch (op) {
                        case "+":
                            operator = SearchItemOperator.AND;
                            break;
                        case "-":
                            operator = SearchItemOperator.NOT;
                            break;
                        default:
                            break;
                    }
                }

                Matcher mPairs = PATTERN_PHRASE_PAIRS.matcher(itemQuery);
                Set<String> fieldNames = new HashSet<>();
                List<StringPair> pairs = new ArrayList<>();
                while (mPairs.find()) {
                    String pair = mPairs.group(1);
                    logger.trace("pair: {}", pair);
                    String[] pairSplit = pair.split(":");
                    if (pairSplit.length == 2) {
                        pairs.add(new StringPair(pairSplit[0], pairSplit[1].replace("\"", "").trim()));
                        fieldNames.add(pairSplit[0]);
                    }
                }
                if (!pairs.isEmpty()) {
                    allPairs.add(pairs);
                    allFieldNames.add(fieldNames);
                    operators.add(operator);
                }
            } else if (mRangeItem.find()) {
                // Range search
                logger.trace("range item: {}", itemQuery);
                String op = mRangeItem.group(1);
                SearchItemOperator operator = SearchItemOperator.OR;
                if (StringUtils.isNotEmpty(op)) {
                    switch (op) {
                        case "+":
                            operator = SearchItemOperator.AND;
                            break;
                        case "-":
                            operator = SearchItemOperator.NOT;
                            break;
                        default:
                            break;
                    }
                }

                Matcher mPairs = PATTERN_RANGE_PAIRS.matcher(itemQuery);

                Set<String> fieldNames = new HashSet<>();
                List<StringPair> pairs = new ArrayList<>();
                while (mPairs.find()) {
                    String pair = mPairs.group(1);
                    logger.trace("pair: {}", pair);
                    String[] pairSplit = pair.split(":");
                    if (pairSplit.length == 2) {
                        pairs.add(new StringPair(pairSplit[0],
                                pairSplit[1].substring(2, pairSplit[1].length() - 2).trim()));
                        fieldNames.add(pairSplit[0]);
                    }
                }
                if (!pairs.isEmpty()) {
                    allPairs.add(pairs);
                    allFieldNames.add(fieldNames);
                    operators.add(operator);
                }
            } else if (mRegularItem.find()) {
                // Regular search
                logger.trace("regular item: {}", itemQuery);
                String op = mRegularItem.group(1);
                SearchItemOperator operator = SearchItemOperator.OR;
                if (StringUtils.isNotEmpty(op)) {
                    switch (op) {
                        case "+":
                            operator = SearchItemOperator.AND;
                            break;
                        case "-":
                            operator = SearchItemOperator.NOT;
                            break;
                        default:
                            break;
                    }
                }

                Matcher mPairs = PATTERN_REGULAR_PAIRS.matcher(itemQuery);

                Set<String> fieldNames = new HashSet<>();
                List<StringPair> pairs = new ArrayList<>();
                while (mPairs.find()) {
                    String pair = mPairs.group(1);
                    logger.trace("pair: {}", pair);
                    String[] pairSplit = pair.split(":");
                    if (pairSplit.length == 2) {
                        pairs.add(new StringPair(pairSplit[0],
                                pairSplit[1]
                                        .replace("(", "")
                                        .replace(")", "")
                                        .replace(" OR", "")
                                        .replace(" AND", "")
                                        .trim()));
                        fieldNames.add(pairSplit[0]);
                    }
                }
                if (!pairs.isEmpty()) {
                    allPairs.add(pairs);
                    allFieldNames.add(fieldNames);
                    operators.add(operator);
                }
            }
        }

        // Parse facet string
        if (StringUtils.isNotEmpty(facetString)) {

            Matcher mFacetString = PATTERN_FACET_STRING.matcher(facetString);

            Set<String> fieldNames = new HashSet<>();
            while (mFacetString.find()) {
                String pair = mFacetString.group(1);
                logger.trace("pair: {}", pair);
                String[] pairSplit = pair.split(":");
                if (pairSplit.length == 2) {
                    fieldNames.add(pairSplit[0]);
                    allPairs.add(Collections.singletonList(new StringPair(pairSplit[0],
                            pairSplit[1].replace("(", "").replace(")", "").trim())));
                    allFieldNames.add(fieldNames);
                    operators.add(SearchItemOperator.AND);
                }
            }
        }

        // Add/reassign query items out of collected fields
        for (int i = 0; i < allPairs.size(); ++i) {
            List<StringPair> pairs = allPairs.get(i);
            Set<String> fieldNames = allFieldNames.get(i);
            SearchItemOperator operator = operators.get(i);
            SearchQueryItem item;
            if (ret.getQueryItems().size() > i) {
                // Re-use existing all-fields item, if available
                item = ret.getQueryItems().get(i);
            } else {
                item = new SearchQueryItem();
                ret.getQueryItems().add(item);
            }
            if (fieldNames.contains(SolrConstants.DEFAULT) && fieldNames.contains(SolrConstants.FULLTEXT)
                    && fieldNames.contains(SolrConstants.NORMDATATERMS) && fieldNames.contains(SolrConstants.UGCTERMS)
                    && fieldNames.contains(SolrConstants.SEARCHTERMS_ARCHIVE) && fieldNames.contains(SolrConstants.CMS_TEXT_ALL)) {
                // All fields
                item.getLines().get(0).setOperator(operator);
                item.setLabel(SearchHelper.SEARCH_FILTER_ALL.getLabel());
                item.setField(SearchHelper.SEARCH_FILTER_ALL.getField());
                item.setValue(pairs.get(0).getTwo());
                logger.trace("added item: {}:{}", SearchHelper.SEARCH_FILTER_ALL.getLabel(), pairs.get(0).getTwo());
            } else {
                for (StringPair pair : pairs) {
                    switch (pair.getOne()) {
                        case SolrConstants.SUPERDEFAULT:
                        case SolrConstants.SUPERFULLTEXT:
                        case SolrConstants.SUPERUGCTERMS:
                        case SolrConstants.SUPERSEARCHTERMS_ARCHIVE:
                            break;
                        default:
                            item.getLines().get(0).setOperator(operator);
                            item.setField(pair.getOne());
                            if (DataManager.getInstance().getConfiguration().isAdvancedSearchFieldRange(pair.getOne(), template, true)) {
                                String[] valueSplit = pair.getTwo().split(" TO ");
                                item.setValue(valueSplit[0]);
                                item.setValue2(valueSplit[1]);
                            } else {
                                item.setValue(pair.getTwo());
                            }
                            logger.trace("added item: {}", pair);
                    }
                }
            }
        }

        return ret;
    }

    /**
     * Removes '*' at the start or end of the given value.
     *
     * @param value search term possibly containing leading or trailing wildcards
     * @return value without truncation
     */
    public static String removeTruncation(final String value) {
        if (StringUtils.isEmpty(value)) {
            return value;
        }

        String ret = value;

        // Remove left truncation
        if (ret.charAt(0) == '*' && ret.length() > 1) {
            ret = ret.substring(1);
        }
        // Remove right truncation
        if (ret.charAt(ret.length() - 1) == '*' && ret.length() > 1) {
            ret = ret.substring(0, ret.length() - 1);
        }

        return ret;
    }

    /**
     * generateQueryParams.
     *
     * @param termQuery term query used to construct the boost query
     * @return map of Solr query parameters including the boost query
     * @should build boost query from configured fields and factor
     * @should not add boost query for empty term query
     */
    public static Map<String, String> generateQueryParams(String termQuery) {
        Map<String, String> params = new HashMap<>();
        // Add a boost query to promote anchors and works to the top of the list (Extended DisMax query parser is required for this)
        params.put("defType", "edismax");
        params.put("uf", "* _query_");
        if (StringUtils.isNotEmpty(termQuery) && DataManager.getInstance().getConfiguration().isSearchBoostingEnabled()) {
            List<SearchBoostFieldConfiguration> boostFields = DataManager.getInstance().getConfiguration().getSearchBoostFields();
            float factor = DataManager.getInstance().getConfiguration().getSearchBoostFactor();
            String escapedTermQuery = ClientUtils.escapeQueryChars(termQuery);
            StringBuilder sbBoostQuery = new StringBuilder();
            for (SearchBoostFieldConfiguration boostField : boostFields) {
                if (sbBoostQuery.length() > 0) {
                    sbBoostQuery.append(' ');
                }
                // Map a configured MD_ field to its norm-free BOOST_ twin (created via copyField); non-MD_ fields pass through unchanged.
                // Replace condition, field and factor first, term query last, so escaped term content is never re-interpreted as a placeholder
                sbBoostQuery.append(BOOSTING_QUERY_TEMPLATE
                        .replace("{3}", boostField.getCondition())
                        .replace("{1}", boostifyField(boostField.getField()))
                        .replace("{2}", Float.toString(boostField.getWeight() * factor))
                        .replace("{0}", escapedTermQuery));
            }
            if (sbBoostQuery.length() > 0) {
                String bq = sbBoostQuery.toString();
                params.put("bq", bq);
                logger.trace("bq: {}", bq);
            }
        }

        return params;
    }

    /**
     * Builds an additive boost query that rewards records whose advanced-search terms co-occur within a single metadata group. Grouped metadata is
     * indexed as separate {@code DOCTYPE:METADATA} documents that hold all of a group's subfields together (linked to the record via
     * {@code PI_TOPSTRUCT}); a join over those docs therefore matches only records where one group doc satisfies all the combined field terms. Built
     * from the required (AND) items on specific {@code MD_} fields, and only when at least two such items are present.
     *
     * <p>The join is built by {@link IndexAccess#joinQuery(String, String, String)} of the given index access, which places its access
     * condition on the side of the metadata documents, so that only groups the agent may list raise the score of a record. The query must be
     * executed through an index access with the same access condition.
     *
     * @param index index access whose access condition applies to the metadata documents
     * @param items the advanced-search query items
     * @param weight the additive boost weight
     * @return the {@code _query_:"{!join …}+(+DOCTYPE:METADATA …) <condition>"^weight} boost query, or an empty string if fewer than two
     *         qualifying items are present
     * @should build join boost query for multiple metadata group fields
     * @should return empty string for fewer than two metadata fields
     * @should put access condition inside the join
     */
    public static String buildGroupCooccurrenceBoostQuery(IndexAccess index, List<SearchQueryItem> items, float weight) {
        if (items == null) {
            return "";
        }
        List<String> clauses = new ArrayList<>();
        for (SearchQueryItem item : items) {
            if (item.isHierarchical() || item.getOperator() != SearchQueryItem.SearchItemOperator.AND) {
                continue;
            }
            String field = item.getField();
            if (StringUtils.isEmpty(field) || !field.startsWith("MD_") || StringUtils.isBlank(item.getValue())) {
                continue;
            }
            // Reuse the item's own query generation (aggregateHits=false to keep the raw MD_ field, no SUPER rollup)
            String clause = item.generateQuery(new HashSet<>(), false, false);
            if (StringUtils.isNotBlank(clause)) {
                clauses.add(clause);
            }
        }
        if (clauses.size() < 2) {
            return "";
        }
        StringBuilder sbGroup = new StringBuilder("+")
                .append(SolrConstants.DOCTYPE)
                .append(':')
                .append(SolrConstants.DocType.METADATA.name());
        for (String clause : clauses) {
            sbGroup.append(' ').append(clause);
        }
        return index.joinQuery(SolrConstants.PI_TOPSTRUCT, SolrConstants.PI, sbGroup.toString()) + "^" + weight;
    }

    /**
     * facetifyList.
     *
     * @param sourceList list of Solr field names to convert to facet field names
     * @return list of facetified field names
     * @should convert each field in the list to its FACET_ prefixed equivalent
     * @should return modifiable list if source list is null
     */
    public static List<String> facetifyList(List<String> sourceList) {
        if (sourceList == null) {
            return new ArrayList<>();
        }

        List<String> ret = new ArrayList<>(sourceList.size());
        for (String s : sourceList) {
            String fieldName = facetifyField(s);
            if (fieldName != null) {
                ret.add(fieldName);
            }
        }

        return ret;
    }

    /**
     * facetifyField.
     *
     * @param fieldName Solr field name to convert to a facet field name
     * @return field name with the FACET_ prefix applied
     * @should add FACET_ prefix and strip UNTOKENIZED suffix while leaving MDNUM fields unchanged
     * @should leave bool fields unaltered
     * @should leave year month day fields unaltered
     */
    public static String facetifyField(String fieldName) {
        if (fieldName == null) {
            throw new IllegalArgumentException("fieldNamemae not be null");
        }

        if (fieldName.startsWith(SolrConstants.PREFIX_BOOL) || fieldName.startsWith(SolrConstants.PREFIX_MDNUM)
                || fieldName.equals(SolrConstants.CALENDAR_YEAR) || fieldName.equals(SolrConstants.CALENDAR_MONTH)
                || fieldName.equals(SolrConstants.CALENDAR_DAY)) {
            return fieldName;
        }
        return adaptField(fieldName, SolrConstants.PREFIX_FACET);
    }

    /**
     * sortifyField.
     *
     * @param fieldName Solr field name to convert to a sort field name
     * @return field name with the SORT_ prefix applied
     * @should convert field names to SORT_ or SORTNUM_ prefixed equivalents
     */
    public static String sortifyField(String fieldName) {
        return adaptField(fieldName, SolrConstants.PREFIX_SORT);
    }

    /**
     * boolifyField.
     *
     * @param fieldName Solr field name to convert to a boolean field name
     * @return field name with the BOOL_ prefix applied
     */
    public static String boolifyField(String fieldName) {
        return adaptField(fieldName, SolrConstants.PREFIX_BOOL);
    }

    /**
     * boostifyField.
     *
     * @param fieldName Solr field name to convert to its norm-free boost field name
     * @return field name with the BOOST_ prefix applied (e.g. MD_TITLE to BOOST_TITLE); non-MD_ fields are returned unchanged
     * @should convert MD field to BOOST field
     * @should leave non MD field unchanged
     */
    public static String boostifyField(String fieldName) {
        return adaptField(fieldName, SolrConstants.PREFIX_BOOST);
    }

    /**
     *
     * @param fieldName Solr field name to normalize by removing known prefixes and suffixes
     * @return Normalized fieldName
     * @should strip _UNTOKENIZED suffix from field name
     */
    public static String normalizeField(String fieldName) {
        return adaptField(fieldName, null);
    }

    /**
     *
     * @param fieldName Solr field name to adapt
     * @param prefix target prefix to apply (e.g. "FACET_", "SORT_")
     * @return modified field name
     * @should apply prefix correctly
     * @should not apply prefix to regular fields if empty
     * @should not apply facet prefix to calendar fields
     * @should remove untokenized correctly
     */
    static String adaptField(final String fieldName, final String prefix) {
        if (fieldName == null) {
            return null;
        }

        String usePrefix = prefix;
        if (usePrefix == null) {
            usePrefix = "";
        }

        switch (fieldName) {
            case SolrConstants.DC:
            case SolrConstants.DOCSTRCT:
            case SolrConstants.DOCSTRCT_SUB:
            case SolrConstants.DOCSTRCT_TOP:
                return usePrefix + fieldName;
            case SolrConstants.CALENDAR_YEAR:
            case SolrConstants.CALENDAR_MONTH:
            case SolrConstants.CALENDAR_DAY:
                if (SolrConstants.PREFIX_SORT.equals(usePrefix)) {
                    return "SORTNUM_" + fieldName;
                }
                String ret = applyPrefix(fieldName, usePrefix);
                ret = ret.replace(SolrConstants.SUFFIX_UNTOKENIZED, "");
                return ret;
            default:
                ret = applyPrefix(fieldName, usePrefix);
                ret = ret.replace(SolrConstants.SUFFIX_UNTOKENIZED, "");
                return ret;
        }
    }

    /**
     *
     * @param fieldName Solr field name to modify
     * @param prefix prefix to apply by replacing the existing field type prefix
     * @return fieldName with prefix
     * @should apply prefix correctly
     */
    static String applyPrefix(final String fieldName, String prefix) {
        if (StringUtils.isEmpty(fieldName)) {
            return fieldName;
        }
        if (StringUtils.isEmpty(prefix)) {
            return fieldName;
        }

        String ret = fieldName;
        if (ret.startsWith("MD_")) {
            ret = ret.replace("MD_", prefix);
        } else if (ret.startsWith("MD2_")) {
            if (SolrConstants.PREFIX_FACET.equals(prefix)) {
                ret = SolrConstants.PREFIX_FACET + ret;
            } else {
                ret = ret.replace("MD2_", prefix);
            }
        } else if (ret.startsWith(SolrConstants.PREFIX_MDNUM)) {
            if (SolrConstants.PREFIX_SORT.equals(prefix)) {
                ret = ret.replace(SolrConstants.PREFIX_MDNUM, "SORTNUM_");
            } else if (SolrConstants.PREFIX_FACET.equals(prefix)) {
                ret = SolrConstants.PREFIX_FACET + ret;
            } else {
                ret = ret.replace(SolrConstants.PREFIX_MDNUM, prefix);
            }
        } else if (ret.startsWith("NE_")) {
            if (SolrConstants.PREFIX_FACET.equals(prefix)) {
                ret = SolrConstants.PREFIX_FACET + ret;
            } else {
                ret = ret.replace("NE_", prefix);
            }
        } else if (ret.startsWith(SolrConstants.PREFIX_BOOL)) {
            ret = ret.replace(SolrConstants.PREFIX_BOOL, prefix);
        } else if (ret.startsWith(SolrConstants.PREFIX_SORT)) {
            ret = ret.replace(SolrConstants.PREFIX_SORT, prefix);
        }

        return ret;
    }

    /**
     * defacetifyField.
     *
     * @param fieldName facetified Solr field name to convert back to its base field name
     * @return base field name without the FACET_ prefix
     * @should strip FACET_ prefix and map to original Solr field names including date fields
     */
    public static String defacetifyField(String fieldName) {
        if (fieldName == null) {
            return null;
        }

        // If the given fieldname is a facetified version of a configured facet field, return the configured field
        for (String field : DataManager.getInstance().getConfiguration().getAllFacetFields()) {
            String facetField = facetifyField(field);
            if (fieldName.equals(facetField)) {
                return field;
            }
        }

        switch (fieldName) {
            case SolrConstants.FACET_DC:
            case SolrConstants.PREFIX_FACET + SolrConstants.DOCSTRCT:
            case SolrConstants.PREFIX_FACET + SolrConstants.DOCSTRCT_SUB:
            case SolrConstants.PREFIX_FACET + SolrConstants.DOCSTRCT_TOP:
            case SolrConstants.PREFIX_FACET + SolrConstants.CALENDAR_YEAR:
            case SolrConstants.PREFIX_FACET + SolrConstants.CALENDAR_MONTH:
            case SolrConstants.PREFIX_FACET + SolrConstants.CALENDAR_DAY:
                return fieldName.substring(6);
            default:
                if (fieldName.startsWith(SolrConstants.PREFIX_FACET)) {
                    if (fieldName.startsWith(SolrConstants.PREFIX_FACET + "MD2_")
                            || fieldName.startsWith(SolrConstants.PREFIX_FACET + SolrConstants.PREFIX_MDNUM)) {
                        return fieldName.substring(6);
                    }
                    return fieldName.replace(SolrConstants.PREFIX_FACET, "MD_");
                }
                return fieldName;
        }
    }

    /**
     * Creates a Solr expand query string out of lists of fields and terms.
     *
     * @param fields list of Solr field names to include in the expand query
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param proximitySearchDistance word distance for proximity search
     * @return Solr expand query string
     * @should combine search terms from multiple fields with OR into a single expand query string
     * @should return empty string if no fields match
     * @should skip reserved fields
     * @should escape reserved characters
     * @should not escape asterisks
     * @should not escape truncation
     * @should append proximity search distance to phrase terms in FULLTEXT field
     */
    public static String generateExpandQuery(List<String> fields, Map<String, Set<String>> searchTerms, int proximitySearchDistance) {
        logger.trace("generateExpandQuery");
        if (searchTerms.isEmpty()) {
            return "";
        }

        StringBuilder sbOuter = new StringBuilder();
        logger.trace("fields: {}", fields);
        logger.trace("searchTerms: {}", searchTerms);
        boolean moreThanOne = false;
        for (final String field : fields) {
            // Skip fields that exist in all child docs (e.g. PI_TOPSTRUCT) so that searches within a record don't return every single doc
            switch (field) {
                case SolrConstants.PI_TOPSTRUCT:
                case SolrConstants.PI_ANCHOR:
                case SolrConstants.DC:
                case SolrConstants.DOCSTRCT:
                    continue;
                default:
                    if (field.startsWith(SolrConstants.PREFIX_GROUPID)) {
                        continue;
                    }
            }
            Set<String> terms = searchTerms.get(field);
            if (terms == null || terms.isEmpty()) {
                continue;
            }
            if (sbOuter.length() == 0) {
                sbOuter.append(" +(");
            }
            if (moreThanOne) {
                sbOuter.append(SolrConstants.SOLR_QUERY_OR);
            }
            StringBuilder sbInner = new StringBuilder();
            boolean multipleTerms = false;
            for (final String t : terms) {
                if (sbInner.length() > 0) {
                    sbInner.append(SolrConstants.SOLR_QUERY_OR);
                    multipleTerms = true;
                }
                String term = t;
                if (!"*".equals(term)) {
                    boolean quotationMarksApplied = false;
                    if ((term.startsWith("\"") && term.endsWith("\""))) {
                        quotationMarksApplied = true;
                    }
                    if (!quotationMarksApplied) {
                        term = ClientUtils.escapeQueryChars(term);
                    }
                    term = term.replace("\\*", "*");
                    //unescape fuzzy search token
                    term = term.replaceAll("\\\\~(\\d)", "~$1");
                    // logger.trace("term: {}", term); //NOSONAR Debug
                    //                    if (phraseSearch && !quotationMarksApplied) {
                    //                        term = '"' + term + '"';
                    //                    }
                }
                if (SolrConstants.FULLTEXT.equals(field) && proximitySearchDistance > 0) {
                    term = term.replace("\\\"", "\""); // unescape quotation marks
                    term = addProximitySearchToken(term, proximitySearchDistance);
                }
                // logger.trace("term: {}", term); //NOSONAR Debug
                sbInner.append(term);
            }
            sbOuter.append(field).append(":");
            if (multipleTerms) {
                sbOuter.append('(');
            }
            sbOuter.append(sbInner.toString());
            if (multipleTerms) {
                sbOuter.append(')');
            }
            moreThanOne = true;
        }
        if (sbOuter.length() > 0) {
            sbOuter.append(')');
        }

        logger.trace("expand query generated: {}", sbOuter);
        return sbOuter.toString();
    }

    /**
     * Escapes the given query for embedding inside a <code>_query_:"..."</code> string literal: backslashes first, then double quotes.
     *
     * @param query query to escape
     * @return escaped query; empty string if query is null
     * @should escape backslashes and quotation marks
     * @should return empty string if query null
     */
    public static String escapeForNestedQuery(String query) {
        if (query == null) {
            return "";
        }
        return query.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * Creates a Solr expand query string out of advanced search query item groups.
     *
     * @param group advanced search query group containing the query items
     * @param allowFuzzySearch if true, fuzzy search tokens are included in the query
     * @return Solr expand query string
     * @should skip reserved fields
     * @should switch to OR operator on fulltext items
     * @should generate a n d combined expand query from advanced search group items
     * @should put item sequences with same field into common parentheses
     */
    public static String generateAdvancedExpandQuery(SearchQueryGroup group, boolean allowFuzzySearch) {
        // Check the switch first; only ask the index for the IDDOC_OWNERS field if the group qualifies for a precise expand query
        boolean preciseChildHitsAvailable = group != null && DataManager.getInstance().getConfiguration().isSearchAdvancedPreciseChildHits()
                && isPreciseExpandQueryApplicable(group) && isIddocOwnersFieldAvailable();
        return generateAdvancedExpandQuery(group, allowFuzzySearch, preciseChildHitsAvailable);
    }

    /**
     * Creates a Solr expand query string out of advanced search query item groups.
     *
     * @param group advanced search query group containing the query items
     * @param allowFuzzySearch if true, fuzzy search tokens are included in the query
     * @param preciseChildHitsAvailable if true, groups combining full-text and metadata items get a precise expand query
     * @return Solr expand query string
     * @should generate precise expand query for metadata and fulltext items
     * @should escape phrase inside nested join query
     * @should keep not operator in precise expand query
     * @should fall back to or operator if precise child hits unavailable
     * @should fall back to or operator if all fields item present
     * @should fall back to or operator if only fulltext items present
     */
    static String generateAdvancedExpandQuery(SearchQueryGroup group, boolean allowFuzzySearch, boolean preciseChildHitsAvailable) {
        logger.trace("generateAdvancedExpandQuery");
        if (group == null) {
            return "";
        }
        if (preciseChildHitsAvailable && isPreciseExpandQueryApplicable(group)) {
            String preciseExpandQuery = generatePreciseAdvancedExpandQuery(group, allowFuzzySearch);
            if (!preciseExpandQuery.isEmpty()) {
                return preciseExpandQuery;
            }
        }
        StringBuilder sbGroup = new StringBuilder();

        // Identify any fields that only exist in page or annotation docs and enable the page search mode
        boolean orMode = false;
        for (SearchQueryItem item : group.getQueryItems()) {
            if (item.getField() == null) {
                continue;
            }
            switch (item.getField()) {
                case SolrConstants.FULLTEXT:
                case SolrConstants.UGCTERMS:
                case SolrConstants.ANNOTATION_TEXT:
                case SolrConstants.SEARCHTERMS_ARCHIVE:
                case SEARCH_FILTER_ALL_FIELD:
                    orMode = true;
                    break;
                default:
                    break;
            }
        }

        //        StringBuilder sbSameFieldGroup = new StringBuilder();
        for (SearchQueryItem item : group.getQueryItems()) {
            if (item.getField() == null || isSkippedInExpandQuery(item.getField())) {
                continue;
            }
            // logger.trace("item field: {}", item.getField()); //NOSONAR Debug
            String itemQuery = item.generateQuery(new HashSet<>(), false, allowFuzzySearch);
            //            if (item.isSameFieldGroupStart() || item.isSameFieldGroupCopy()) {
            //                // Put a group of same-field items into a single query
            //                if (item.isSameFieldGroupStart()) {
            //                    sbSameFieldGroup.append(orMode ? "-" : "+").append('(');
            //                }
            //                if (StringUtils.isNotEmpty(itemQuery)) {
            //                    if (sbSameFieldGroup.length() > 2) {
            //                        sbSameFieldGroup.append(' ');
            //                    }
            //                    // Hack for allowing OR-searches if AND is configured as the item's operator
            //                    // (fields won't work properly if OR is configured and only one item exists)
            //                    sbSameFieldGroup.append(itemQuery.startsWith("+") ? itemQuery.substring(1) : itemQuery);
            //                }
            //                if (item.isSameFieldGroupEnd()) {
            //                    sbSameFieldGroup.append(")");
            //                    if (!sbGroup.isEmpty()) {
            //                        sbGroup.append(' ');
            //                    }
            //                    sbGroup.append(sbSameFieldGroup);
            //                    sbSameFieldGroup = new StringBuilder();
            //                }
            //            } else {
            // Single item query
            if (StringUtils.isNotEmpty(itemQuery)) {
                if (orMode && itemQuery.charAt(0) == '+') {
                    itemQuery = itemQuery.substring(1);
                }
                if (!sbGroup.isEmpty()) {
                    sbGroup.append(' ');
                }
                sbGroup.append(itemQuery);
            }
            //            }
        }

        if (!sbGroup.isEmpty())

        {
            return " +(" + sbGroup.toString() + ')';
        }

        return "";
    }

    /**
     * Checks whether query items with the given field are left out of advanced search expand queries.
     *
     * @param field query item field
     * @return true if items with the given field are not part of the expand query; false otherwise
     */
    private static boolean isSkippedInExpandQuery(String field) {
        // Skip fields that exist in all child docs (e.g. PI_TOPSTRUCT) so that searches within a record don't return every single doc.
        // CALENDAR_DAY is also skipped: the date filter is already enforced on the parent-level search, and the date join that
        // buildFinalQuery adds when the query is executed would, in the OR-mode expand context used for search-in-record, match every
        // page of a matching issue, producing sub-hits for pages that don't contain the actual search term.
        switch (field) {
            case SolrConstants.PI_TOPSTRUCT:
            case SolrConstants.PI_ANCHOR:
            case SolrConstants.DC:
            case SolrConstants.DOCSTRCT:
            case SolrConstants.BOOKMARKS:
            case SolrConstants.CALENDAR_DAY:
                return true;
            default:
                return field.startsWith(SolrConstants.PREFIX_GROUPID);
        }
    }

    /**
     * Checks whether the given group qualifies for a precise expand query: at least one AND line on FULLTEXT, at least one AND line on
     * another (non-hierarchical) field and no items on all fields, UGC terms or archive search terms. Items without a value are ignored.
     *
     * @param group advanced search query group
     * @return true if a precise expand query can be generated for the given group; false otherwise
     * @should return true for and metadata and and fulltext items
     * @should return false if no metadata item
     * @should return false if fulltext item not and
     * @should return false if all fields item present
     * @should ignore items without value
     */
    static boolean isPreciseExpandQueryApplicable(SearchQueryGroup group) {
        boolean andFulltext = false;
        boolean andOther = false;
        for (SearchQueryItem item : group.getQueryItems()) {
            if (item.getField() == null || isSkippedInExpandQuery(item.getField())
                    || item.getLines().stream().allMatch(line -> StringUtils.isBlank(line.getValue()))) {
                continue;
            }
            switch (item.getField()) {
                case SolrConstants.UGCTERMS:
                case SolrConstants.SEARCHTERMS_ARCHIVE:
                case SEARCH_FILTER_ALL_FIELD:
                    return false;
                default:
                    break;
            }
            // Hierarchical items are applied as record-level facet filters by the main query
            if (item.isHierarchical()) {
                continue;
            }
            boolean andLine = item.getLines()
                    .stream()
                    .anyMatch(line -> SearchItemOperator.AND == line.getOperator() && StringUtils.isNotBlank(line.getValue()));
            if (SolrConstants.FULLTEXT.equals(item.getField())) {
                andFulltext |= andLine;
            } else {
                andOther |= andLine;
            }
        }

        return andFulltext && andOther;
    }

    /**
     * Checks whether the index contains IDDOC_OWNERS values (cached field list), which precise expand queries depend on.
     *
     * @return true if the index contains the IDDOC_OWNERS field; false otherwise
     */
    private static boolean isIddocOwnersFieldAvailable() {
        try {
            if (IndexAccess.unrestricted(UnrestrictedUse.SCHEMA).getAllFieldNames().contains(SolrConstants.IDDOC_OWNERS)) {
                return true;
            }
            logger.debug("Precise child hits are enabled, but the index contains no {} values.", SolrConstants.IDDOC_OWNERS);
        } catch (IndexUnreachableException e) {
            logger.warn("Could not check for {} field: {}", SolrConstants.IDDOC_OWNERS, e.getMessage());
        }

        return false;
    }

    /**
     * Replaces the nested owner join of a precise expand query, as {@link #generatePreciseAdvancedExpandQuery(SearchQueryGroup, boolean)} writes
     * it with {@link #PLACEHOLDER_NESTED_FILTER_SUFFIX}, by the join the given index access builds. The join then restricts its structure
     * elements to those the agent may list, like every other join, and keeps the scope of the search (hidden documents, static suffix,
     * collection blacklist). This is done when the search is executed rather than when the expand query is generated, because expand queries
     * are persisted with saved searches and must not contain agent-specific filters.
     *
     * @param index index access of the agent the search is executed for
     * @param expandQuery expand query, possibly containing the placeholder
     * @return expand query with the owner join built by the index access; expandQuery unchanged if it contains no placeholder; empty string
     *         if the placeholder is not part of exactly one owner join
     * @should build owner join with access condition of index
     * @should keep scope suffixes inside owner join
     * @should return empty string if placeholder outside owner join
     * @should return query unchanged if no placeholder
     */
    static String applyOwnerJoin(IndexAccess index, String expandQuery) {
        if (expandQuery == null || !expandQuery.contains(PLACEHOLDER_NESTED_FILTER_SUFFIX)) {
            return expandQuery;
        }
        int start = expandQuery.indexOf(PRECISE_OWNER_JOIN_START);
        int end = start < 0 ? -1 : expandQuery.indexOf(PRECISE_OWNER_JOIN_END, start);
        if (end < 0 || expandQuery.indexOf(PLACEHOLDER_NESTED_FILTER_SUFFIX) < start
                || expandQuery.indexOf(PLACEHOLDER_NESTED_FILTER_SUFFIX, end + PRECISE_OWNER_JOIN_END.length()) >= 0) {
            logger.warn("Precise expand query has an unexpected form. Child hits will not be listed.");
            return "";
        }
        String innerQuery = unescapeNestedQuery(expandQuery.substring(start + PRECISE_OWNER_JOIN_START.length(), end));
        return expandQuery.substring(0, start)
                + index.joinQuery(SolrConstants.IDDOC, SolrConstants.IDDOC_OWNERS, innerQuery + getScopeSuffixes(false, true, true))
                + expandQuery.substring(end + PRECISE_OWNER_JOIN_END.length());
    }

    /**
     * Removes the escaping of {@link #escapeForNestedQuery(String)}: a backslash followed by a backslash or a quotation mark stands for that
     * character.
     */
    private static String unescapeNestedQuery(String escaped) {
        StringBuilder sb = new StringBuilder(escaped.length());
        int i = 0;
        while (i < escaped.length()) {
            char c = escaped.charAt(i);
            if (c == '\\' && i + 1 < escaped.length() && (escaped.charAt(i + 1) == '\\' || escaped.charAt(i + 1) == '"')) {
                c = escaped.charAt(i + 1);
                i++;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /**
     * Prepares the given expand query for execution: precise expand queries get their owner join built by the given index access (see
     * {@link #applyOwnerJoin(IndexAccess, String)}). If the index contains no IDDOC_OWNERS field (anymore), e.g. when a saved precise search is
     * executed on an index with an older schema, no expand query is used (no child hits) instead of letting the search fail on an undefined
     * field. Other expand queries are returned unchanged, without any index or session lookups.
     *
     * @param index index access of the agent the search is executed for
     * @param expandQuery raw expand query
     * @return expand query to execute; empty string if a precise expand query cannot be executed on the current index
     * @should return query unchanged if no placeholder
     */
    public static String prepareExpandQuery(IndexAccess index, String expandQuery) {
        if (expandQuery == null || !expandQuery.contains(PLACEHOLDER_NESTED_FILTER_SUFFIX)) {
            return expandQuery;
        }
        if (!isIddocOwnersFieldAvailable()) {
            logger.warn("Precise expand query requires the {} field, which the index does not contain. Child hits will not be listed.",
                    SolrConstants.IDDOC_OWNERS);
            return "";
        }
        return applyOwnerJoin(index, expandQuery);
    }

    /**
     * Generates an expand query that only returns structure elements matching all items (full-text items via their SUPERFULLTEXT) and
     * those pages matching the full-text items that belong to the page range of one of these structure elements (IDDOC_OWNERS). The nested
     * join contains {@link #PLACEHOLDER_NESTED_FILTER_SUFFIX}; the join is built by the index access of the agent before execution (see
     * {@link #prepareExpandQuery(IndexAccess, String)}).
     *
     * @param group advanced search query group
     * @param allowFuzzySearch if true, fuzzy search tokens are included in the query
     * @return Solr expand query string; empty string if no structure element or page clause could be generated
     */
    private static String generatePreciseAdvancedExpandQuery(SearchQueryGroup group, boolean allowFuzzySearch) {
        StringBuilder sbDocstruct = new StringBuilder();
        StringBuilder sbPage = new StringBuilder();
        for (SearchQueryItem item : group.getQueryItems()) {
            if (item.getField() == null || isSkippedInExpandQuery(item.getField()) || item.isHierarchical()) {
                continue;
            }
            // Operators are kept as generated so that the structure element has to match all AND items
            String docstructItemQuery = item.generateQuery(new HashSet<>(), true, allowFuzzySearch);
            if (StringUtils.isNotEmpty(docstructItemQuery)) {
                sbDocstruct.append(' ').append(docstructItemQuery);
            }
            if (SolrConstants.FULLTEXT.equals(item.getField())) {
                String pageItemQuery = item.generateQuery(new HashSet<>(), false, allowFuzzySearch);
                if (StringUtils.isNotEmpty(pageItemQuery)) {
                    sbPage.append(pageItemQuery).append(' ');
                }
            }
        }
        if (sbDocstruct.isEmpty() || sbPage.isEmpty()) {
            return "";
        }

        String docstructQuery = "+" + SolrConstants.DOCTYPE + ":" + DocType.DOCSTRCT.name() + sbDocstruct;
        String ret = new StringBuilder(" +((").append(docstructQuery)
                .append(") (")
                .append(sbPage)
                .append("+_query_:\"{!join from=")
                .append(SolrConstants.IDDOC)
                .append(" to=")
                .append(SolrConstants.IDDOC_OWNERS)
                .append('}')
                .append(escapeForNestedQuery(docstructQuery))
                .append(' ')
                .append(PLACEHOLDER_NESTED_FILTER_SUFFIX)
                .append("\"))")
                .toString();
        logger.trace("precise expand query generated: {}", ret);
        return ret;
    }

    /**
     * getExpandQueryFieldList.
     *
     * @param searchType integer constant identifying the search type (regular, advanced, calendar, etc.)
     * @param searchFilter active search filter determining which fields to expand into
     * @param queryGroup advanced search query group containing the query items
     * @param additionalFields optional additional fields to append to the result
     * @return list of Solr field names to use in the expand query
     */
    public static List<String> getExpandQueryFieldList(int searchType, SearchFilter searchFilter, SearchQueryGroup queryGroup,
            List<String> additionalFields) {
        List<String> ret = new ArrayList<>();
        // logger.trace("searchType: {}", searchType); //NOSONAR Debug
        switch (searchType) {
            case SearchHelper.SEARCH_TYPE_ADVANCED:
                if (queryGroup != null) {
                    for (SearchQueryItem item : queryGroup.getQueryItems()) {
                        if (SEARCH_FILTER_ALL_FIELD.equals(item.getField())) {
                            if (!ret.contains(SolrConstants.DEFAULT)) {
                                ret.add(SolrConstants.DEFAULT);
                            }
                            if (!ret.contains(SolrConstants.FULLTEXT)) {
                                ret.add(SolrConstants.FULLTEXT);
                            }
                            if (!ret.contains(SolrConstants.NORMDATATERMS)) {
                                ret.add(SolrConstants.NORMDATATERMS);
                            }
                            if (!ret.contains(SolrConstants.UGCTERMS)) {
                                ret.add(SolrConstants.UGCTERMS);
                            }
                            if (!ret.contains(SolrConstants.ANNOTATION_TEXT)) {
                                ret.add(SolrConstants.ANNOTATION_TEXT);
                            }
                            if (!ret.contains(SolrConstants.SEARCHTERMS_ARCHIVE)) {
                                ret.add(SolrConstants.SEARCHTERMS_ARCHIVE);
                            }
                            if (!ret.contains(SolrConstants.CMS_TEXT_ALL)) {
                                ret.add(SolrConstants.CMS_TEXT_ALL);
                            }
                        } else if (SolrConstants.DEFAULT.equals(item.getField())
                                || SolrConstants.SUPERDEFAULT.equals(item.getField()) && !ret.contains(SolrConstants.DEFAULT)) {
                            ret.add(SolrConstants.DEFAULT);
                        } else if (SolrConstants.FULLTEXT.equals(item.getField())
                                || SolrConstants.SUPERFULLTEXT.equals(item.getField()) && !ret.contains(SolrConstants.FULLTEXT)) {
                            ret.add(SolrConstants.FULLTEXT);
                        } else if (SolrConstants.UGCTERMS.equals(item.getField())
                                || SolrConstants.SUPERUGCTERMS.equals(item.getField()) && !ret.contains(SolrConstants.UGCTERMS)) {
                            ret.add(SolrConstants.UGCTERMS);
                        } else if (SolrConstants.SEARCHTERMS_ARCHIVE.equals(item.getField())
                                || SolrConstants.SUPERSEARCHTERMS_ARCHIVE.equals(item.getField())
                                        && !ret.contains(SolrConstants.SEARCHTERMS_ARCHIVE)) {
                            ret.add(SolrConstants.UGCTERMS);
                        } else if (SolrConstants.CMS_TEXT_ALL.equals(item.getField()) && !ret.contains(SolrConstants.CMS_TEXT_ALL)) {
                            ret.add(SolrConstants.CMS_TEXT_ALL);
                        } else if (!ret.contains(item.getField())) {
                            ret.add(item.getField());
                        }
                    }
                }
                break;
            case SearchHelper.SEARCH_TYPE_CALENDAR:
                ret.add(SolrConstants.CALENDAR_DAY);
                ret.add(SolrConstants.CALENDAR_MONTH);
                ret.add(SolrConstants.CALENDAR_YEAR);
                break;
            default:
                if (searchFilter == null || searchFilter.equals(SEARCH_FILTER_ALL)) {
                    // No filters defined or ALL: use DEFAULT + FULLTEXT + UGCTERMS
                    ret.add(SolrConstants.DEFAULT);
                    ret.add(SolrConstants.FULLTEXT);
                    ret.add(SolrConstants.NORMDATATERMS);
                    ret.add(SolrConstants.UGCTERMS);
                    ret.add(SolrConstants.ANNOTATION_TEXT);
                    ret.add(SolrConstants.SEARCHTERMS_ARCHIVE);
                    ret.add(SolrConstants.CMS_TEXT_ALL);
                    ret.add(SolrConstants.CALENDAR_DAY);
                } else {
                    ret.add(searchFilter.getField());
                }
                break;
        }

        if (additionalFields != null) {
            for (String field : additionalFields) {
                if (!ret.contains(field)) {
                    ret.add(field);
                }
            }
        }

        return ret;
    }

    /**
     * prepareQuery.
     *
     * @param query raw search query string to prepare
     * @return prepared query string wrapped in parentheses, or a fallback record-listing query
     * @should wrap query correctly
     * @should return discriminator query when input query is null and fall back to default when both are empty
     * @should wrap field:value query in +() notation
     * @should wrap non-null query in parentheses
     * @should wrap field value query in plus paren notation
     */
    public static String prepareQuery(String query) {
        StringBuilder sbQuery = new StringBuilder();
        if (StringUtils.isNotEmpty(query)) {
            sbQuery.append("+(").append(query).append(')');
        } else {
            // Collection browsing (no search query)
            String docstructWhitelistFilterQuery = getDocstrctWhitelistFilterQuery();
            if (StringUtils.isNotEmpty(docstructWhitelistFilterQuery)) {
                sbQuery.append(docstructWhitelistFilterQuery);
            } else {
                sbQuery.append(ALL_RECORDS_QUERY);
            }

        }

        return sbQuery.toString();
    }

    /**
     * Puts non-empty queries into parentheses and replaces empty queries with a top level record-only query (for collection listing).
     *
     * @param query raw search query string to prepare
     * @param docstructWhitelistFilterQuery fallback filter query for record listing when query is empty
     * @return prepared query string wrapped in parentheses, or the whitelist filter query
     * @should prepare non-empty queries correctly
     * @should prepare empty queries correctly
     */
    public static String prepareQuery(String query, String docstructWhitelistFilterQuery) {
        StringBuilder sbQuery = new StringBuilder();
        if (StringUtils.isNotEmpty(query)) {
            sbQuery.append('(').append(query).append(')');
        } else {
            // Collection browsing (no search query)
            if (StringUtils.isNotEmpty(docstructWhitelistFilterQuery)) {
                sbQuery.append(docstructWhitelistFilterQuery);
            } else {
                sbQuery.append(SearchHelper.ALL_RECORDS_QUERY);
            }

        }

        return sbQuery.toString();
    }

    /**
     *
     * @param searchTerms collection of search terms to combine into a query
     * @return Term query from searchTerms
     */
    public static String buildTermQuery(Collection<String> searchTerms) {
        return buildTermQuery(searchTerms, true);
    }

    /**
     *
     * @param searchTerms collection of search terms to combine into a query
     * @param addOperators if true, AND operators are inserted between terms
     * @return Term query from searchTerms
     */
    public static String buildTermQuery(Collection<String> searchTerms, boolean addOperators) {
        if (searchTerms == null || searchTerms.isEmpty()) {
            return "";
        }

        // Construct inner query part
        StringBuilder sbInner = new StringBuilder();
        for (String term : searchTerms) {
            // logger.trace("term: {}", term);
            if (!sbInner.isEmpty()) {
                if (addOperators) {
                    sbInner.append(SolrConstants.SOLR_QUERY_AND);
                } else {
                    sbInner.append(' ');
                }
            }
            if (!term.contains(SolrConstants.SOLR_QUERY_OR)) {
                sbInner.append(term);
            } else {
                sbInner.append('(').append(term).append(')');
            }
        }

        return sbInner.toString();
    }

    /**
     * Constructs the complete query using the raw query and adding the scope suffixes.
     *
     * <p>The access condition of the current request is placed inside an aggregation join; the query must be executed through
     * {@link IndexAccess#filtered()}, which filters the returned documents.
     * Callers that execute an aggregated query also pass {@link #getAggregationScopeFilterQueries(SearchAggregationType)} as filter queries.
     *
     * @param rawQuery raw search query string before suffixes are applied
     * @param boostTopLevelDocstructs If true, query elements for boosting will be added
     * @param aggregationType {@link SearchAggregationType}
     * @return complete Solr query string with all suffixes
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return collection with 71 elements
     * @should add join statement if aggregateHits true
     * @should not add join statement if aggregateHits false
     * @should remove existing join statement
     * @should add embedded query template if boostTopLevelDocstructs true
     * @should escape quotation marks in embedded query
     */
    public static String buildFinalQuery(String rawQuery, boolean boostTopLevelDocstructs, SearchAggregationType aggregationType) {
        return buildFinalQuery(rawQuery, boostTopLevelDocstructs, null, aggregationType);
    }

    /**
     * Constructs the complete query using the raw query and adding the scope suffixes.
     *
     * <p>The access condition of the given request is placed inside an aggregation join; the query must be executed through
     * {@link IndexAccess#filtered(HttpServletRequest)} with the same request, which filters the returned documents.
     * Callers that execute an aggregated query also pass {@link #getAggregationScopeFilterQueries(SearchAggregationType)} as filter queries.
     *
     * @param rawQuery raw search query string before suffixes are applied
     * @param boostTopLevelDocstructs If true, query elements for boosting will be added
     * @param request HTTP servlet request whose access condition applies to the aggregated documents; if null, the request of the current thread
     * @param aggregationType {@link SearchAggregationType}
     * @return complete Solr query string with all suffixes
     * @should add embedded query template if boostTopLevelDocstructs true
     * @should add query prefix if boostTopLevelDocstructs true and termQuery not empty
     * @should escape quotation marks in embedded query
     * @should add join statement if aggregateHits true
     * @should not add join statement if aggregateHits false
     * @should remove existing join statement
     */
    public static String buildFinalQuery(final String rawQuery, boolean boostTopLevelDocstructs, HttpServletRequest request,
            SearchAggregationType aggregationType) {
        if (rawQuery == null) {
            throw new IllegalArgumentException("rawQuery may not be null");
        }
        IndexAccess index = SearchAggregationType.AGGREGATE_TO_TOPSTRUCT.equals(aggregationType)
                || PATTERN_DATE_ITEM.matcher(withoutLegacyDateItemJoins(rawQuery)).find() ? IndexAccess.filtered(request) : null;
        return buildFinalQuery(index, rawQuery, boostTopLevelDocstructs, aggregationType);
    }

    /**
     * Constructs the complete query using the raw query and adding the scope suffixes.
     *
     * <p>An aggregation join is built by {@link IndexAccess#aggregatedQuery(String, boolean)} of the given index access, which places its access
     * condition inside the join; the query must be executed through the same index access, which filters the returned documents. The scope
     * suffixes (static query suffix, collection blacklist) are appended. Callers that execute an aggregated query also pass
     * {@link #getAggregationScopeFilterQueries(SearchAggregationType)} as filter queries.
     *
     * <p>Date item conditions get a join to the documents owned by the matching documents, with the access condition on the inner side (see
     * {@link #addOwnerJoinsToDateItems(String, IndexAccess, boolean)}); date item conditions in the form of earlier versions are rewritten
     * first (see {@link #withoutLegacyDateItemJoins(String)}). A date condition in the form of a date item gets the join also when it is
     * written by hand in a search string. Apart from these joins, the access condition is never part of a query that is not aggregated.
     *
     * @param index index access whose access condition applies to the aggregated documents and to the inner side of date item joins; if null
     *            for a query that is not aggregated, the index access of the current request is used for date item joins
     * @param inRawQuery raw search query string before suffixes are applied
     * @param boostTopLevelDocstructs If true, query elements for boosting will be added
     * @param aggregationType {@link SearchAggregationType}
     * @return complete Solr query string with all suffixes
     * @throws IllegalArgumentException if rawQuery is null, or index is null for an aggregated query
     * @should put access condition of given index access inside join
     * @should not add access condition without aggregation
     * @should remove join prefixes nested into each other without aggregation
     * @should add date item joins with access condition
     * @should leave date item text inside phrases without join
     * @should replace line breaks and other space characters of the client query by plain spaces
     * @should find no works for aggregated query whose terms analyse to nothing
     */
    public static String buildFinalQuery(IndexAccess index, final String inRawQuery, boolean boostTopLevelDocstructs,
            SearchAggregationType aggregationType) {
        if (inRawQuery == null) {
            throw new IllegalArgumentException("rawQuery may not be null");
        }
        // Client query text may span several lines; the index access rejects line breaks outside phrases and other space characters in ranges
        String rawQuery = withDateItemsInPhrasesEscaped(withoutLegacyDateItemJoins(QueryInput.withPlainSpaces(inRawQuery)));

        // logger.trace("rawQuery: {}", rawQuery); //NOSONAR Debug
        StringBuilder sbQuery = new StringBuilder();
        if (SearchAggregationType.AGGREGATE_TO_TOPSTRUCT.equals(aggregationType)) {
            if (index == null) {
                throw new IllegalArgumentException("index may not be null for an aggregated query");
            }
            // The status filter must be part of the join, otherwise unpublished annotations make their record findable
            String innerQuery = StringUtils.isBlank(rawQuery) ? rawQuery
                    : "+(" + IndexAccess.withoutAggregationPrefix(rawQuery) + ")" + ANNOTATION_STATUS_FILTER_SUFFIX;
            sbQuery.append(index.aggregatedQuery(innerQuery, boostTopLevelDocstructs));
        } else {
            if (StringUtils.isNotBlank(rawQuery)) {
                sbQuery.append("+(").append(IndexAccess.withoutAggregationPrefix(rawQuery)).append(")");
            }
            if (boostTopLevelDocstructs) {
                sbQuery = new StringBuilder("+(" + IndexAccess.embeddedQuery(sbQuery.toString()) + ")");
            }
        }
        String query = sbQuery.toString();
        if (PATTERN_DATE_ITEM.matcher(query).find()) {
            // Both branches embed the query into a nested query string if boosting, so the joins are added one level deeper then
            query = addOwnerJoinsToDateItems(query, index != null ? index : IndexAccess.filtered(), boostTopLevelDocstructs);
        }

        return query + getScopeSuffixes(false, true, true);
    }

    /**
     * Adds to every date item condition in the given query a join to the documents owned by the matching documents, so that the pages of an
     * issue in the date range match as well.
     *
     * <p>The joins are built by {@link IndexAccess#joinQuery(String, String, String)} of the given index access, which places its access
     * condition on the inner side. A condition that already carries such a join is left as it is.
     *
     * @param query query containing date item conditions such as <code>(YEARMONTHDAY:[19010301 TO 19010304])</code>
     * @param index index access whose access condition applies to the inner side of the joins
     * @param embedded true if the date item conditions are inside a nested query string, so that the joins are escaped once more
     * @return query with joins
     * @should add join with access condition to date item
     * @should add join to single day date item
     * @should escape join inside nested query string
     * @should not expand date item twice
     * @should leave other date conditions unchanged
     */
    static String addOwnerJoinsToDateItems(String query, IndexAccess index, boolean embedded) {
        Matcher m = PATTERN_DATE_ITEM.matcher(query);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String condition = SolrConstants.CALENDAR_DAY + ":" + m.group(1);
            String join = index.joinQuery(SolrConstants.IDDOC, SolrConstants.IDDOC_OWNER, condition);
            if (embedded) {
                join = IndexAccess.escapeForNestedQuery(join);
            }
            m.appendReplacement(sb, Matcher.quoteReplacement("(" + condition + " " + join + ")"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Escapes the opening parenthesis of date item text inside quoted phrases, so that no join is added to it.
     *
     * <p>Inside a phrase the escaped parenthesis is the same text for Solr, so the phrase keeps its meaning.
     *
     * @param query raw search query
     * @return query with date item text inside phrases escaped
     * @should escape date item inside phrase
     * @should leave date item outside phrase unchanged
     */
    static String withDateItemsInPhrasesEscaped(String query) {
        if (query.indexOf('"') == -1) {
            return query;
        }
        Matcher m = PATTERN_DATE_ITEM.matcher(query);
        StringBuilder sb = new StringBuilder();
        int pos = 0;
        boolean inPhrase = false;
        while (m.find()) {
            while (pos < m.start()) {
                char c = query.charAt(pos);
                if (c == '\\') {
                    pos++;
                } else if (c == '"') {
                    inPhrase = !inPhrase;
                }
                pos++;
            }
            if (inPhrase) {
                m.appendReplacement(sb, Matcher.quoteReplacement("\\" + m.group()));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Rewrites date item conditions that earlier versions wrote with a nested join into the current form without local parameters.
     *
     * <p>Search links and saved searches of earlier versions carry the join; the current form gets its join from
     * {@link #buildFinalQuery(IndexAccess, String, boolean, SearchAggregationType)} when the query is executed. Only the exact form written by
     * earlier versions is rewritten; any other local parameter stays and is rejected by the caller's input check.
     *
     * @param query query from a search link or saved search; may be null
     * @return query with legacy date item conditions rewritten; null if query is null
     * @should rewrite legacy date range item
     * @should rewrite legacy single day item
     * @should rewrite legacy date item with open bound
     * @should leave altered legacy forms unchanged
     */
    public static String withoutLegacyDateItemJoins(String query) {
        if (query == null) {
            return null;
        }
        return PATTERN_LEGACY_DATE_ITEM.matcher(query)
                .replaceAll(m -> Matcher.quoteReplacement("(" + SolrConstants.CALENDAR_DAY + ":" + m.group(1) + ")"));
    }

    /**
     * Returns the access condition of the calling agent for the given privilege.
     *
     * @param request HTTP servlet request whose session holds the cached condition; if null, the request of the current thread is used
     * @param privilege Privilege to check (Connector checks a different privilege)
     * @return Filter query suffix; empty if the caller is unrestricted
     * @see AccessFilter#condition(HttpServletRequest, String)
     * @should compute personal filter suffix on the fly when no session is available
     */
    static String getFilterQuerySuffix(final HttpServletRequest request, String privilege) {
        return AccessFilter.condition(request, privilege);
    }

    /**
     * exportSearchAsExcel.
     *
     * @param wb {@link SXSSFWorkbook} to populate
     * @param finalQuery Complete query with suffixes.
     * @param exportQuery Query constructed from the user's input, without any secret suffixes.
     * @param sortFields list of sort field/direction pairs
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param locale language locale for column header translation
     * @param proximitySearchDistance word distance for proximity search
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should create workbook with query header row and PI/label columns for matching records
     * @should write one row per work of the final query
     */
    public static void exportSearchAsExcel(SXSSFWorkbook wb, String finalQuery, String exportQuery, List<StringPair> sortFields,
            List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, Locale locale, int proximitySearchDistance)
            throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException {
        exportSearchAsExcel(IndexAccess.filtered(), wb, finalQuery, exportQuery, sortFields, filterQueries, params, searchTerms, locale,
                proximitySearchDistance);
    }

    /**
     * Exports the given search results as an Excel workbook, querying the index through the given index access.
     *
     * @param index index access used for the queries; must carry the access filter of the requester
     * @param wb {@link SXSSFWorkbook} to populate
     * @param finalQuery Complete query with suffixes.
     * @param exportQuery Query constructed from the user's input, without any secret suffixes.
     * @param sortFields list of sort field/direction pairs
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param locale language locale for column header translation
     * @param proximitySearchDistance word distance for proximity search
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static void exportSearchAsExcel(IndexAccess index, SXSSFWorkbook wb, String finalQuery, String exportQuery,
            List<StringPair> sortFields, List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, Locale locale,
            int proximitySearchDistance) throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException {
        exportSearchAsExcel(index, wb, finalQuery, exportQuery, sortFields, filterQueries, params, searchTerms, locale, proximitySearchDistance,
                Long.MAX_VALUE);
    }

    /**
     * Exports at most the given number of search results as an Excel workbook, querying the index through the given index access.
     *
     * @param index index access used for the queries; must carry the access filter of the requester
     * @param wb {@link SXSSFWorkbook} to populate
     * @param finalQuery Complete query with suffixes.
     * @param exportQuery Query constructed from the user's input, without any secret suffixes.
     * @param sortFields list of sort field/direction pairs
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param locale language locale for column header translation
     * @param proximitySearchDistance word distance for proximity search
     * @param maxRows maximum number of result rows to write
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should write at most max rows
     */
    public static void exportSearchAsExcel(IndexAccess index, SXSSFWorkbook wb, String finalQuery, String exportQuery,
            List<StringPair> sortFields, List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, Locale locale,
            int proximitySearchDistance, long maxRows)
            throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException {
        if (wb == null) {
            throw new IllegalArgumentException("wb may not be null");
        }

        SXSSFSheet currentSheet = wb.createSheet("Goobi_viewer_search");
        CellStyle styleBold = wb.createCellStyle();
        Font font2 = wb.createFont();
        font2.setFontHeightInPoints((short) 10);
        font2.setBold(true);
        styleBold.setFont(font2);

        int currentRowIndex = 0;
        int currentCellIndex = 0;

        // Query row
        SXSSFRow qRow = currentSheet.createRow(currentRowIndex++);
        SXSSFCell qCell = qRow.createCell(currentCellIndex++);
        qCell.setCellStyle(styleBold);
        qCell.setCellValue(new XSSFRichTextString("Query:"));
        qCell = qRow.createCell(currentCellIndex);
        qCell.setCellValue(new XSSFRichTextString(exportQuery));
        currentCellIndex = 0;

        // Title row
        SXSSFRow row = currentSheet.createRow(currentRowIndex++);
        for (ExportFieldConfiguration field : DataManager.getInstance().getConfiguration().getSearchExcelExportFields()) {
            SXSSFCell cell = row.createCell(currentCellIndex++);
            cell.setCellStyle(styleBold);
            cell.setCellValue(new XSSFRichTextString(ViewerResourceBundle.getTranslation(field.getField(), locale)));
        }

        List<ExportFieldConfiguration> exportFields = DataManager.getInstance().getConfiguration().getSearchExcelExportFields();
        List<String> exportFieldNames = new ArrayList<>(exportFields.size());
        for (ExportFieldConfiguration field : exportFields) {
            exportFieldNames.add(field.getField());
        }
        long totalHits = Math.min(index.getHitCount(finalQuery, filterQueries), maxRows);
        int batchSize = 100;
        int totalBatches = (int) Math.ceil((double) totalHits / batchSize);
        for (int i = 0; i < totalBatches; ++i) {
            int first = i * batchSize;
            int max = first + batchSize - 1;
            if (max >= totalHits) {
                max = (int) (totalHits - 1);
                batchSize = (int) (totalHits - first);
            }
            logger.trace("Fetching search hits {}-{} out of {}", first, max, totalHits);
            List<SearchHit> batch =
                    searchWithAggregation(index, finalQuery, first, batchSize, sortFields, null, filterQueries, params, searchTerms, exportFieldNames,
                            Configuration.METADATA_LIST_TYPE_SEARCH_HIT, locale, false, proximitySearchDistance, null);

            for (SearchHit hit : batch) {
                // Create row
                currentCellIndex = 0;
                row = currentSheet.createRow(currentRowIndex++);
                for (ExportFieldConfiguration field : exportFields) {
                    SXSSFCell cell = row.createCell(currentCellIndex++);
                    String value = hit.getExportMetadata().get(field.getField());
                    cell.setCellValue(new XSSFRichTextString(value != null ? value : ""));
                }
            }
        }
    }

    /**
     * Exports the given search results as CSV, one row per record. Columns are the fields configured under {@code <export><format name="csv">}.
     * Mirrors {@link #exportSearchAsExcel} but writes RFC-4180 CSV via Jackson.
     *
     * @param writer output writer to receive the CSV
     * @param finalQuery Complete query with suffixes.
     * @param exportQuery Query constructed from the user's input, without any secret suffixes.
     * @param sortFields list of sort field/direction pairs
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param locale language locale for column header translation
     * @param proximitySearchDistance word distance for proximity search
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws java.io.IOException if writing the CSV fails
     * @should create csv with header row and one row per record
     * @should escape values containing separators and quotes
     * @should write one row per work of the final query
     */
    public static void exportSearchAsCsv(Writer writer, String finalQuery, String exportQuery, List<StringPair> sortFields,
            List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, Locale locale,
            int proximitySearchDistance)
            throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException, IOException {
        exportSearchAsCsv(IndexAccess.filtered(), writer, finalQuery, exportQuery, sortFields, filterQueries, params, searchTerms, locale,
                proximitySearchDistance);
    }

    /**
     * Exports the given search results as CSV, querying the index through the given index access.
     *
     * @param index index access used for the queries; must carry the access filter of the requester
     * @param writer output writer to receive the CSV
     * @param finalQuery Complete query with suffixes.
     * @param exportQuery Query constructed from the user's input, without any secret suffixes.
     * @param sortFields list of sort field/direction pairs
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param locale language locale for column header translation
     * @param proximitySearchDistance word distance for proximity search
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws java.io.IOException if writing the CSV fails
     * @should write rows the given index access may list
     */
    public static void exportSearchAsCsv(IndexAccess index, Writer writer, String finalQuery, String exportQuery, List<StringPair> sortFields,
            List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, Locale locale,
            int proximitySearchDistance)
            throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException, IOException {
        exportSearchAsCsv(index, writer, finalQuery, exportQuery, sortFields, filterQueries, params, searchTerms, locale, proximitySearchDistance,
                Long.MAX_VALUE);
    }

    /**
     * Exports at most the given number of search results as CSV, querying the index through the given index access.
     *
     * @param index index access used for the queries; must carry the access filter of the requester
     * @param writer output writer to receive the CSV
     * @param finalQuery Complete query with suffixes.
     * @param exportQuery Query constructed from the user's input, without any secret suffixes.
     * @param sortFields list of sort field/direction pairs
     * @param filterQueries Solr filter query strings
     * @param params additional Solr query parameters
     * @param searchTerms map of field names to sets of search terms for highlighting
     * @param locale language locale for column header translation
     * @param proximitySearchDistance word distance for proximity search
     * @param maxRows maximum number of result rows to write
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws java.io.IOException if writing the CSV fails
     * @should write at most max rows
     */
    public static void exportSearchAsCsv(IndexAccess index, Writer writer, String finalQuery, String exportQuery, List<StringPair> sortFields,
            List<String> filterQueries, Map<String, String> params, Map<String, Set<String>> searchTerms, Locale locale,
            int proximitySearchDistance, long maxRows)
            throws IndexUnreachableException, DAOException, PresentationException, ViewerConfigurationException, IOException {
        if (writer == null) {
            throw new IllegalArgumentException("writer may not be null");
        }

        List<ExportFieldConfiguration> exportFields = DataManager.getInstance().getConfiguration().getSearchCsvExportFields();
        List<String> exportFieldNames = new ArrayList<>(exportFields.size());
        CsvSchema.Builder schemaBuilder = CsvSchema.builder();
        for (ExportFieldConfiguration field : exportFields) {
            exportFieldNames.add(field.getField());
            // Header cell uses the translated field label, matching the Excel export
            schemaBuilder.addColumn(ViewerResourceBundle.getTranslation(field.getField(), locale));
        }
        CsvSchema schema = schemaBuilder.setUseHeader(true).build();

        CsvMapper mapper = new CsvMapper();
        try (SequenceWriter sequenceWriter = mapper.writer(schema).writeValues(writer)) {
            long totalHits = Math.min(index.getHitCount(finalQuery, filterQueries), maxRows);
            int batchSize = 100;
            for (long first = 0; first < totalHits; first += batchSize) {
                logger.trace("Fetching search hits {}-{} out of {}", first, first + batchSize - 1, totalHits);
                List<SearchHit> batch =
                        searchWithAggregation(index, finalQuery, (int) first, (int) Math.min(batchSize, totalHits - first), sortFields, null,
                                filterQueries, params, searchTerms, exportFieldNames, Configuration.METADATA_LIST_TYPE_SEARCH_HIT, locale, false,
                                proximitySearchDistance, null);
                for (SearchHit hit : batch) {
                    List<String> csvRow = new ArrayList<>(exportFields.size());
                    for (ExportFieldConfiguration field : exportFields) {
                        String value = hit.getExportMetadata().get(field.getField());
                        csvRow.add(guardCsvInjection(value != null ? value : ""));
                    }
                    sequenceWriter.write(csvRow);
                }
            }
        }
    }

    /**
     * Guards against CSV/formula injection by prefixing a value with a single quote when it starts with a character that spreadsheet applications may
     * interpret as the beginning of a formula.
     *
     * @param value the raw cell value (never null)
     * @return the value, prefixed with {@code '} if it begins with a risky character
     */
    private static String guardCsvInjection(String value) {
        if (!value.isEmpty()) {
            char first = value.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                return "'" + value;
            }
        }
        return value;
    }

    /**
     * Encodes a sort string for use as a URL path segment. The ";" separating multiple sort fields is percent-encoded (%3B) because Tomcat treats an
     * unencoded ";" in the path as the start of a path parameter, and web servers in front of the viewer may reject such requests.
     *
     * @param sortString semicolon-separated sort field string
     * @return sortString with ";" replaced by "%3B"; null if sortString is null
     * @should encode semicolons
     * @should leave values without semicolons unchanged
     */
    public static String encodeSortStringForUrl(String sortString) {
        if (sortString == null) {
            return null;
        }
        return sortString.replace(";", "%3B");
    }

    /**
     * Checks whether the given sort string consists only of field names, separated by ";" and each optionally prefixed with "!" for descending order.
     * Sort strings come from the URL; anything else (e.g. Solr function sorts with quoted literals) is rejected.
     *
     * @param sortString semicolon-separated sort field string
     * @return true if every sort field is a plain field name; false otherwise
     * @should accept field names
     * @should accept descending prefix
     * @should accept multiple fields
     * @should accept relevance and random seed
     * @should reject function sorts
     * @should reject quotes and markup
     * @should reject empty fields
     */
    public static boolean isValidSortString(String sortString) {
        if (StringUtils.isEmpty(sortString)) {
            return false;
        }
        try {
            SortInput.parseSearchUrlSort(sortString);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * parseSortString.
     *
     * @param sortString semicolon-separated sort field string, prefix '!' for descending
     * @param navigationHelper navigation helper used to resolve language-specific sort fields
     * @return list of sort field/direction pairs
     * @should parse semicolon-separated sort string into list of sort fields
     */
    public static List<StringPair> parseSortString(String sortString, NavigationHelper navigationHelper) {
        List<StringPair> fields;
        try {
            fields = SortInput.parseSearchUrlSort(sortString);
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid sort string ignored: {}", sortString.replaceAll("[\n\r]", "_"));
            return Collections.emptyList();
        }

        List<StringPair> ret = new ArrayList<>();
        for (StringPair field : fields) {
            ret.add(field);
            logger.trace("Added sort field: {}", field.getOne());
            // add translated sort fields
            if (navigationHelper != null && field.getOne().startsWith(SolrConstants.PREFIX_SORT)) {
                Iterable<Locale> locales = navigationHelper::getSupportedLocales;
                StreamSupport.stream(locales.spliterator(), false)
                        .sorted(new LocaleComparator(BeanUtils.getLocale()))
                        .map(locale -> field.getOne() + SolrConstants.MIDFIX_LANG + locale.getLanguage().toUpperCase())
                        .peek(language -> logger.trace("Adding sort field: {}", language))
                        .forEach(language -> ret.add(new StringPair(language, field.getTwo())));
            }
        }

        return ret;
    }

    /**
     * @param expandQuery the query used to filter the expanded hits
     * @return Map&lt;String, String&gt;
     */
    public static Map<String, String> getExpandQueryParams(String expandQuery) {
        return getExpandQueryParams(expandQuery, IndexAccess.MAX_HITS_EXPANDED);
    }

    /**
     * @param expandQuery the query used to filter the expanded hits
     * @param maxHits maximum number of expanded hits per main hits
     * @return Map&lt;String, String&gt;
     */
    public static Map<String, String> getExpandQueryParams(String expandQuery, Integer maxHits) {
        Map<String, String> params = new HashMap<>();
        params.put(ExpandParams.EXPAND, "true");
        params.put(ExpandParams.EXPAND_Q, expandQuery);
        params.put(ExpandParams.EXPAND_FIELD, SolrConstants.PI_TOPSTRUCT);
        if (maxHits != null) {
            params.put(ExpandParams.EXPAND_ROWS, String.valueOf(maxHits));
        }
        params.put(ExpandParams.EXPAND_SORT, SolrConstants.ORDER + " asc");
        // The caller's filter queries select works and must not apply to child hits; IndexAccess adds its access condition to this filter
        params.put(ExpandParams.EXPAND_FQ, "");
        return params;
    }

    /**
     * Removes illegal characters from an individual search term. Do not use on whole queries!
     *
     * @param term The term to clean up.
     * @return Cleaned up term.
     * @should strip parentheses from the search term
     * @should remove trailing punctuation
     * @should preserve truncation
     * @should preserve negation
     */
    public static String cleanUpSearchTerm(final String term) {
        String s = term == null ? "" : term;
        if (StringUtils.isNotEmpty(s)) {
            boolean addNegation = false;
            boolean addLeftTruncation = false;
            boolean addRightTruncation = false;
            if (s.charAt(0) == '-') {
                addNegation = true;
                s = s.substring(1);
            } else if (s.charAt(0) == '*') {
                addLeftTruncation = true;
            }
            if (s.endsWith("*")) {
                addRightTruncation = true;
            }
            s = s.replace("*", "");
            // s = s.replace(".", "");
            s = s.replace("(", "");
            s = s.replace(")", "");

            // Remove trailing punctuation
            boolean done = false;
            while (s.length() > 1) {
                if (done) {
                    break;
                }
                char last = s.charAt(s.length() - 1);
                switch (last) {
                    case '.':
                    case ',':
                    case ':':
                    case ';':
                        s = s.substring(0, s.length() - 1);
                        break;
                    default:
                        done = true;
                        break;
                }

            }

            if (addNegation) {
                s = '-' + s;
            } else if (addLeftTruncation) {
                s = '*' + s;
            }
            if (addRightTruncation) {
                s += '*';
            }
        }

        return s;
    }

    /**
     *
     * @param accessCondition access condition value to query for
     * @param escapeAccessCondition if true, special URL characters in the value are escaped
     * @return Constructed Solr query
     * @should build query with unescaped slashes in access condition value when escaping is disabled
     * @should build query with slash escaped access condition value when escaping is enabled
     */
    public static String getQueryForAccessCondition(final String accessCondition, boolean escapeAccessCondition) {
        String ac = escapeAccessCondition ? BeanUtils.escapeCriticalUrlChracters(accessCondition) : accessCondition;
        return "+(" + SolrConstants.ISWORK + ":true " + SolrConstants.ISANCHOR + ":true " + SolrConstants.DOCTYPE
                + ":(" + DocType.ANNOTATION.name() + " " + DocType.METADATA.name() + " " + DocType.ARCHIVE.name() + ")) +"
                + SolrConstants.ACCESSCONDITION + ":\"" + ac + "\"";
    }

    /**
     * Adds a fuzzy search token to the given term. The maximal Damerau-Levenshtein is calculated from term length
     *
     * @param term the search term
     * @param prefix string to prepend to the term in the fuzzy template
     * @param suffix string to append to the term in the fuzzy template
     * @return the given term with a fuzzy search token appended
     */
    public static String addFuzzySearchToken(String term, String prefix, String suffix) {
        int distance = FuzzySearchTerm.calculateOptimalDistance(term);
        return addFuzzySearchToken(term, distance, prefix, suffix);
    }

    /**
     * @param term the search term. Must be a single word
     * @param distance the maximum Damerau-Levenshtein distance to a matching word. Must be from 0 to 2, where 0 means no fuzzy search
     * @param prefix string to prepend to the term in the fuzzy template
     * @param suffix string to append to the term in the fuzzy template
     * @return term with fuzzy search token
     */
    public static String addFuzzySearchToken(String term, int distance, String prefix, String suffix) {
        if (distance < 0 || distance > 2) {
            throw new IllegalArgumentException("Edit distance in fuzzy search must be in the range from 0 to 2. The given distance is " + distance);
        } else if (distance == 0) {
            return prefix + term + suffix;
        } else if (StringUtils.isBlank(term) || term.contains(" ")) {
            throw new IllegalArgumentException(
                    "For fuzzy search, term must not be empty and must consist only of a single word. The given term is " + term);
        } else {
            return FUZZY_SEARCH_TERM_TEMPLATE_WITH_BOOST
                    .replace("{t}", term)
                    .replace("{d}", Integer.toString(distance))
                    .replace("{p}", StringUtils.isBlank(prefix) ? "" : prefix)
                    .replace("{s}", StringUtils.isBlank(suffix) ? "" : suffix);
        }
    }

    /**
     *
     * @param term search phrase to append the proximity token to
     * @param distance maximum word distance between terms in a proximity search
     * @return {@link String}
     * @should wrap terms in quotes with proximity operator and strip existing quotes
     */
    public static String addProximitySearchToken(String term, int distance) {
        if (StringUtils.isEmpty(term)) {
            return term;
        }

        boolean addQuotationMarks = false;
        if (!term.startsWith("\"") && !term.endsWith("\"")) {
            addQuotationMarks = true;
        }

        StringBuilder sb = new StringBuilder();
        if (addQuotationMarks) {
            sb.append('"');
        }
        sb.append(term);
        if (addQuotationMarks) {
            sb.append('"');
        }
        sb.append('~');
        sb.append(distance);

        return sb.toString();
    }

    /**
     *
     * @param term Search term containing proximity search token
     * @return term without proximity search token
     * @should strip the proximity distance suffix from a quoted phrase
     * @should return unmodified term if no token found
     */
    public static String removeProximitySearchToken(String term) {
        if (StringUtils.isEmpty(term) || !term.contains("\"~")) {
            return term;
        }

        Matcher m = SearchHelper.PATTERN_PROXIMITY_SEARCH_TOKEN.matcher(term);
        if (m.find()) {
            String num = m.group(1);
            if (StringUtils.isNotBlank(num)) {
                return term.replace("~" + num, "");
            }
        }

        return term;
    }

    /**
     *
     * @param query Solr query string possibly containing a proximity search token
     * @return Extracted search distance
     * @should return 0 if query empty
     * @should return 0 if query does not contain token
     * @should return 0 if query not phrase search
     * @should return the numeric distance value from a proximity search token
     */
    public static int extractProximitySearchDistanceFromQuery(String query) {
        if (StringUtils.isEmpty(query) || !query.contains("\"~")) {
            return 0;
        }

        int ret = 0;
        Matcher m = PATTERN_PROXIMITY_SEARCH_TOKEN.matcher(query);
        if (m.find()) {
            String num = m.group(1);
            if (StringUtils.isNotBlank(num)) {
                try {
                    ret = Integer.valueOf(num);
                    logger.trace("Extracted proximity search distance: {}", ret);
                } catch (NumberFormatException e) {
                    logger.warn(e.getMessage());
                }
            }
        }

        return ret;
    }

    /**
     * Determines whether the given string is a quoted search phrase, optionally with a proximity distance.
     *
     * @param s Search terms
     * @return true if phrase; false otherwise
     * @should return true for quoted phrase with proximity suffix and false for unquoted text with tilde
     * @should return true for double quoted strings and false for unquoted strings
     */
    public static boolean isPhrase(String s) {
        if (StringUtils.isBlank(s)) {
            return false;
        }

        String phraseCheckUnquoteValue = SearchHelper.unquoteValue(s, false);
        if (!phraseCheckUnquoteValue.equals(s)) {
            phraseCheckUnquoteValue = '"' + phraseCheckUnquoteValue.replace("\"", "\\\"") + '"'; // escape double quotes
        }
        Matcher m = PATTERN_PHRASE.matcher(phraseCheckUnquoteValue);
        return m.find();
    }

    /**
     * Separate leading and trailing wildcard token ('*') from the actual term and return an array of length 3 with the values [leadingWildCard,
     * tokenWithoutWildcards, trailingWildcard] If leading/trailing wildcards are missing, the corresponding array entries are empty strings.
     *
     * @param term search term possibly containing leading and/or trailing wildcard characters
     * @return array of prefix, token, suffix
     * @should get wildcards
     */
    public static String[] getWildcardsTokens(String term) {
        String prefix = term.startsWith("*") ? "*" : "";
        String suffix = term.endsWith("*") ? "*" : "";
        String cleanedTerm = term.substring(prefix.length(), term.length() - suffix.length());
        return new String[] { prefix, cleanedTerm, suffix };
    }

    /**
     * Constructs an expand query from given facet queries. Constrains the query to DOCSTRCT doc types only.
     *
     * @param allFacetQueries list of facet query strings to include in the expand query
     * @param allowedFacetQueryRegexes Optional list containing regexes for allowed facet queries
     * @return Expand query
     * @should return empty string if list null or empty
     * @should only use queries that match allowed regex
     * @should return empty string of no query allowed
     * @should combine facet clauses with d o c t y p e d o c s t r c t filter into expand query
     */
    public static String buildExpandQueryFromFacets(List<String> allFacetQueries, List<String> allowedFacetQueryRegexes) {
        if (allFacetQueries == null || allFacetQueries.isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        for (String q : allFacetQueries) {
            if (StringUtils.isBlank(q)) {
                continue;
            }
            if (allowedFacetQueryRegexes == null || allowedFacetQueryRegexes.isEmpty()) {
                sb.append(" +").append(q);
            } else {
                for (String allowedFacetQuery : allowedFacetQueryRegexes) {
                    Pattern p = Pattern.compile(allowedFacetQuery);
                    Matcher m = p.matcher(q);
                    if (m.matches()) {
                        sb.append(" +").append(q);
                    }
                }
            }
        }
        if (sb.length() > 0) {
            sb.append(" +").append(SolrConstants.DOCTYPE).append(':').append(DocType.DOCSTRCT.name());
        }

        return sb.toString().trim();
    }
}
