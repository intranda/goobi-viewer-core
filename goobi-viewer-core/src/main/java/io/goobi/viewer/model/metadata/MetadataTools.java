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
package io.goobi.viewer.model.metadata;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import de.intranda.digiverso.normdataimporter.NormDataImporter;
import de.intranda.digiverso.normdataimporter.model.Record;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.translations.language.Language;
import io.goobi.viewer.model.viewer.PhysicalResource;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrConstants.MetadataGroupType;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.SolrTools;

/**
 * Utility class providing helpers for processing, formatting, and normalising metadata values.
 */
public final class MetadataTools {

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(MetadataTools.class);

    /** Placeholder logged for authority data URLs without a parseable host. */
    static final String NO_HOST_FOR_LOGGING = "(no host)";

    /** Maximum number of owner IDDOCs per SHAPE metadata query. */
    static final int SHAPE_OWNER_CHUNK_SIZE = 500;

    private static final String FIELD_MD_CREATOR = "MD_CREATOR";
    private static final String FIELD_MD_INFORMATION = "MD_INFORMATION";
    private static final String FIELD_MD_LANGUAGE = "MD_LANGUAGE";

    private static final String XML_ATTRIBUTE_LANG = " xml:lang=\"";
    private static final String XML_TAG_CLOSE = "\" />";

    /**
     * Private constructor.
     */
    private MetadataTools() {
        //
    }

    /**
     * generateDublinCoreMetaTags.
     *
     * @param structElement structural element whose metadata is rendered.
     * @return String containing meta tags
     */
    public static String generateDublinCoreMetaTags(StructElement structElement) {
        if (structElement == null) {
            return "";
        }

        StringBuilder result = new StringBuilder(100);

        String title = "-";
        String creators = "-";
        String publisher = "-";
        String yearpublish = "-";
        String placepublish = "-";
        String date = null;
        String identifier = null;
        String rights = null;
        String language = null;
        String isoLanguage = null;

        // schema
        result.append("\r\n<link rel=\"schema.DCTERMS\" href=\"http://purl.org/dc/terms/\" />");
        result.append("\r\n<link rel=\"schema.DC\" href=\"http://purl.org/dc/elements/1.1/\" />");

        // Determine language and ISO-2 language code
        if (structElement.getMetadataValue(FIELD_MD_LANGUAGE) != null) {
            language = structElement.getMetadataValue(FIELD_MD_LANGUAGE);
            isoLanguage = convertLanguageToIso2(language);
        }

        if (structElement.getMetadataValue(SolrConstants.TITLE) != null) {
            title = structElement.getMetadataValues(SolrConstants.TITLE).iterator().next();
            result.append("\r\n<meta name=\"DC.title\" content=\"").append(title).append("\"");
            if (isoLanguage != null && isoLanguage.length() == 2) {
                result.append(XML_ATTRIBUTE_LANG).append(isoLanguage).append('"');
            }
            result.append(" />");
        }

        if (structElement.getMetadataValue(FIELD_MD_CREATOR) != null) {
            for (String fieldValue : structElement.getMetadataValues(FIELD_MD_CREATOR)) {
                if (StringUtils.isEmpty(creators)) {
                    creators = fieldValue;
                } else {
                    creators = new StringBuilder(creators).append(", ").append(fieldValue).toString();
                }
            }
            result.append("\r\n<meta name=\"DC.creator\" content=\"").append(creators).append("\"");
            if (isoLanguage != null && isoLanguage.length() == 2) {
                result.append(XML_ATTRIBUTE_LANG).append(isoLanguage).append('"');
            }
            result.append(" />");
        }
        // DC.publisher
        if (structElement.getMetadataValue(SolrConstants.PUBLISHER) != null) {
            publisher = structElement.getMetadataValue(SolrConstants.PUBLISHER);
            result.append("\r\n<meta name=\"DC.publisher\" content=\"").append(publisher).append("\"");
            if (isoLanguage != null && isoLanguage.length() == 2) {
                result.append(XML_ATTRIBUTE_LANG).append(isoLanguage).append('"');
            }
            result.append(" />");
        }
        // DC.date
        if (structElement.getMetadataValue(SolrConstants.MD_YEARPUBLISH) != null) {
            date = structElement.getMetadataValue(SolrConstants.MD_YEARPUBLISH);
            result.append("\r\n<meta name=\"DC.date\" content=\"").append(date).append("\"");
            if (isoLanguage != null && isoLanguage.length() == 2) {
                result.append(XML_ATTRIBUTE_LANG).append(isoLanguage).append('"');
            }
            result.append(" scheme=\"W3CTF\" />");
        }
        // DC.language
        if (language != null) {
            if (language.length() != 2) {
                // non-iso2
                result.append("\r\n<meta name=\"DC.language\" content=\"").append(language).append("\"");
                if (isoLanguage != null && isoLanguage.length() == 2) {
                    result.append(XML_ATTRIBUTE_LANG).append(isoLanguage).append('"');
                }
                result.append(" />");
            }
            if (isoLanguage != null && isoLanguage.length() == 2) {
                // iso2
                result.append("\r\n<meta name=\"DC.language\" content=\"")
                        .append(isoLanguage)
                        .append('"')
                        .append(XML_ATTRIBUTE_LANG)
                        .append(isoLanguage)
                        .append("\" scheme=\"DCTERMS.RFC1766\" />");
            }

        }
        // DC.identifier
        if (structElement.getMetadataValue(SolrConstants.URN) != null) {
            identifier = structElement.getMetadataValue(SolrConstants.URN);
            result.append("\r\n<meta name=\"DC.identifier\" content=\"").append(identifier).append("\" scheme=\"DCTERMS.URI\" />");
        }
        if (structElement.getMetadataValue("MD_PI_DOI_URL") != null) {
            identifier = structElement.getMetadataValue("MD_PI_DOI_URL");
            result.append("\r\n<meta name=\"DC.identifier\" content=\"").append(identifier).append("\" scheme=\"DCTERMS.URI\" />");
        }
        // DCTERMS.abstract
        if (structElement.getMetadataValue(FIELD_MD_INFORMATION) != null) {
            String value = structElement.getMetadataValue(FIELD_MD_INFORMATION);
            result.append("\r\n<meta name=\"DCTERMS.abstract\" content=\"").append(StringEscapeUtils.escapeHtml4(value)).append("\"");
            if (isoLanguage != null && isoLanguage.length() == 2) {
                result.append(XML_ATTRIBUTE_LANG).append(isoLanguage).append('"');
            }
            result.append(" />");
        }

        String sourceString = new StringBuilder(creators).append(": ")
                .append(title)
                .append(", ")
                .append(placepublish)
                .append(": ")
                .append(publisher)
                .append(' ')
                .append(yearpublish)
                .append('.')
                .toString();

        result.append("\r\n<meta name=\"DC.source\" content=\"").append(sourceString).append(XML_TAG_CLOSE);

        if (structElement.getMetadataValue(SolrConstants.ACCESSCONDITION) != null) {
            rights = structElement.getMetadataValue(SolrConstants.ACCESSCONDITION);
            if (!SolrConstants.OPEN_ACCESS_VALUE.equals(rights)) {
                result.append("\r\n<meta name=\"DC.rights\" content=\"").append(rights).append(XML_TAG_CLOSE);
            }
        }

        return result.toString();
    }

    /**
     * generateHighwirePressMetaTags.
     *
     * @param structElement structural element whose metadata is rendered.
     * @param resources list of physical resources for citation_pdf_url tags.
     * @return String containing meta tags
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public static String generateHighwirePressMetaTags(StructElement structElement, List<PhysicalResource> resources)
            throws IndexUnreachableException, ViewerConfigurationException, PresentationException {
        if (structElement == null) {
            return "";
        }

        StructElement anchorElement = structElement.getParent();
        StringBuilder result = new StringBuilder(100);

        // citation_title
        String title = "";
        if (anchorElement != null && anchorElement.getMetadataValue(SolrConstants.TITLE) != null) {
            title = StringEscapeUtils.escapeHtml4(anchorElement.getMetadataValue(SolrConstants.TITLE)) + ": ";
        }
        if (structElement.getMetadataValue(SolrConstants.TITLE) != null) {
            title += StringEscapeUtils.escapeHtml4(structElement.getMetadataValue(SolrConstants.TITLE));
        }
        result.append("\r\n<meta name=\"citation_title\" content=\"").append(title).append(XML_TAG_CLOSE);

        // citation_author
        if (structElement.getMetadataValue(FIELD_MD_CREATOR) != null) {
            for (String fieldValue : structElement.getMetadataValues(FIELD_MD_CREATOR)) {
                String value = StringEscapeUtils.escapeHtml4(fieldValue);
                result.append("\r\n<meta name=\"citation_author\" content=\"").append(value).append(XML_TAG_CLOSE);
            }
        }
        // citation_publication_date
        if (structElement.getMetadataValue(SolrConstants.YEARPUBLISH) != null) {
            String value = structElement.getMetadataValue(SolrConstants.YEARPUBLISH);
            List<String> normalizedValues = structElement.getMetadataValues(SolrConstants.CALENDAR_YEAR);
            if (normalizedValues != null && !normalizedValues.isEmpty()) {
                for (String normalizedValue : normalizedValues) {
                    if (value.contains(normalizedValue)) {
                        result.append("\r\n<meta name=\"citation_publication_date\" content=\"").append(normalizedValue).append(XML_TAG_CLOSE);
                        break;
                    }
                }
            }
        }
        // citation_isbn
        if (structElement.getMetadataValue("MD_ISBN") != null) {
            String value = StringEscapeUtils.escapeHtml4(structElement.getMetadataValue("MD_ISBN"));
            result.append("\r\n<meta name=\"citation_isbn\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        // citation_issn
        if (structElement.getMetadataValue("MD_ISSN") != null) {
            String value = StringEscapeUtils.escapeHtml4(structElement.getMetadataValue("MD_ISSN"));
            result.append("\r\n<meta name=\"citation_issn\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        // citation_volume
        if (structElement.getMetadataValue(SolrConstants.CURRENTNO) != null) {
            String value = StringEscapeUtils.escapeHtml4(structElement.getMetadataValue(SolrConstants.CURRENTNO));
            result.append("\r\n<meta name=\"citation_volume\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        // citation_language
        if (structElement.getMetadataValue(FIELD_MD_LANGUAGE) != null) {
            String value = StringEscapeUtils.escapeHtml4(structElement.getMetadataValue(FIELD_MD_LANGUAGE));
            value = convertLanguageToIso2(value);
            result.append("\r\n<meta name=\"citation_language\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        //  citation_pdf_url
        if (resources != null && !resources.isEmpty()) {
            for (PhysicalResource resource : resources) {
                if (resource == null) {
                    continue;
                }
                try {
                    String value = StringEscapeUtils.escapeHtml4(resource.getUrl());
                    result.append("\r\n<meta name=\"citation_pdf_url\" content=\"").append(value).append(XML_TAG_CLOSE);
                } catch (IllegalRequestException e) {
                    logger.error("Error adding download resource {} to highwire press links", resource);
                }
            }
        }
        // abstract
        if (structElement.getMetadataValue(FIELD_MD_INFORMATION) != null) {
            // citation_abstract_html_url
            result.append("\r\n<meta name=\"citation_abstract_html_url\" content=\"").append(structElement.getMetadataUrl()).append(XML_TAG_CLOSE);

            // description (non-highwire)
            String value = StringEscapeUtils.escapeHtml4(structElement.getMetadataValue(FIELD_MD_INFORMATION));
            result.append("\r\n<meta name=\"description\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        // citation_doi
        if (structElement.getMetadataValue("MD_PI_DOI_URL") != null) {
            String value = structElement.getMetadataValue("MD_PI_DOI_URL");
            result.append("\r\n<meta name=\"citation_doi\" content=\"").append(value).append("\" />");
        }

        return result.toString();
    }

    /**
     * generateRIS. For anchors, the number of volumes (NV) is the live count of the anchor's volumes rather than the stored NUMVOLUMES field, so it
     * is current even if the anchor has not been re-indexed since a volume was added or removed.
     *
     * @param se structural element to generate RIS output for.
     * @return the RIS-formatted bibliographic reference string for the given structure element, or null if se is null
     * @should use live volume count for anchors
     */
    public static String generateRIS(StructElement se) {
        if (se == null) {
            return null;
        }

        Long numVolumes = null;
        if (se.isAnchor()) {
            try {
                numVolumes = SearchHelper.getVolumeCount(se.getPi());
            } catch (PresentationException | IndexUnreachableException e) {
                logger.warn("Could not count volumes for anchor '{}', omitting NV from RIS export: {}", se.getPi(), e.getMessage());
            }
        }

        return generateRIS(se.getDocStructType(), se.getMetadataFields(), numVolumes);
    }

    /**
     * Generates RIS without a number of volumes (NV) entry.
     *
     * @param docstructType logical document structure type (e.g. "monograph", "article")
     * @param metadataFields map of metadata field names to their values
     * @return Generated RIS string; null of no docstructType given
     */
    public static String generateRIS(String docstructType, Map<String, List<String>> metadataFields) {
        return generateRIS(docstructType, metadataFields, null);
    }

    /**
     * Generates RIS from the given metadata fields. The stored NUMVOLUMES field is ignored; the number of volumes (NV) is taken from
     * <code>numVolumes</code> instead, which callers compute live for anchors.
     *
     * @param docstructType logical document structure type (e.g. "monograph", "article")
     * @param metadataFields map of metadata field names to their values
     * @param numVolumes number of volumes to export as NV; null to omit NV
     * @return Generated RIS string; null of no docstructType given
     * @should ignore stored NUMVOLUMES field
     * @should add NV entry for given volume count
     */
    public static String generateRIS(String docstructType, Map<String, List<String>> metadataFields, Long numVolumes) {
        if (docstructType == null) {
            return null;
        }

        StringBuilder result = new StringBuilder(100);
        result.append("TY  - ").append(getRISTypeMapping(docstructType)).append("\r\n");
        for (Entry<String, List<String>> entry : metadataFields.entrySet()) {
            List<String> values = entry.getValue();
            if (values == null || values.isEmpty()) {
                continue;
            }
            String risTag = null;
            switch (entry.getKey()) {
                case "CURRENTNO":
                    risTag = "VL";
                    break;
                case "MD_ABSTRACT":
                case FIELD_MD_INFORMATION:
                    risTag = "AB";
                    break;
                case "MD_ALTERNATETITLE":
                    risTag = "J2";
                    break;
                case "MD_AUTHOR":
                    risTag = "AU";
                    break;
                case "MD_EDITION":
                    risTag = "ET";
                    break;
                case "MD_EDITOR":
                    risTag = "ED";
                    break;
                case "MD_GEOKEYWORD":
                case "MD_PERSONKEYWORD":
                case "MD_WORKKEYWORD":
                    risTag = "KW";
                    break;
                case "MD_ISBN":
                case "MD_ISSN":
                    risTag = "SN";
                    break;
                case FIELD_MD_LANGUAGE:
                    risTag = "LA";
                    break;
                case "MD_NOTE":
                    risTag = "N1";
                    break;
                case SolrConstants.PLACEPUBLISH:
                    risTag = "CY";
                    break;
                case SolrConstants.PUBLISHER:
                    risTag = "PB";
                    break;
                case SolrConstants.TITLE:
                    risTag = "TI";
                    break;
                case SolrConstants.MD_YEARPUBLISH:
                    risTag = "PY";
                    break;
                case "NUMPAGES":
                    risTag = "SP";
                    break;
                case "PI_TOPSTRUCT":
                    risTag = "CN";
                    break;
                default:
                    break;
            }
            if (risTag == null) {
                continue;
            }
            int count = 1;
            Set<String> usedValues = new HashSet<>(values.size());
            for (String value : values) {
                if (usedValues.contains(value) || StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED.equals(value)) {
                    continue;
                }
                String useRisTag = risTag;
                if (useRisTag.length() == 1) {
                    useRisTag += count;
                    count++;
                }
                result.append(useRisTag).append("  - ").append(value).append("\r\n");
                usedValues.add(value);
            }

        }

        if (numVolumes != null) {
            result.append("NV  - ").append(numVolumes).append("\r\n");
        }
        result.append("ER  - \r\n");

        return result.toString();
    }

    /**
     *
     * @param docstructType logical document structure type to map to a RIS type
     * @return Mapped RIS type or default value "GEN"
     */
    static String getRISTypeMapping(String docstructType) {
        if (docstructType == null) {
            return null;
        }

        switch (docstructType.toLowerCase()) {
            case "abstract":
                return "ABST";
            case "article":
                return "MGZN";
            case "audio":
                return "AUDIO";
            case "chapter":
                return "CHAP";
            case "figure":
            case "picture":
                return "FIGURE";
            case "manuscript":
                return "MANSCPT";
            case "monograph":
                return "BOOK";
            case "map":
                return "MAP";
            case "mutivolumework":
            case "multivolume_work":
                return "SER";
            case "periodical":
                return "JFULL";
            case "periodicalvolume":
            case "periodical_volume":
                return "JOUR";
            case "sheetmusic":
                return "MUSIC";
            case "video":
                return "VIDEO";
            default:
                return "GEN";
        }
    }

    /**
     * Converts given language name or ISO-3 code to ISO-2, if possible.
     *
     * @param language language name or ISO-3 code to convert.
     * @return ISO-2 representation; original string if none found
     * @should return original value if language not found
     */
    public static String convertLanguageToIso2(String language) {
        if (language == null) {
            return null;
        }

        if (language.length() == 3) {
            Language lang = null;
            try {
                lang = DataManager.getInstance().getLanguageHelper().getLanguage(language);
            } catch (IllegalArgumentException e) {
                logger.warn("No language found for {}", lang);
            }
            if (lang != null) {
                return lang.getIsoCodeOld();
            }
        }

        // dirty ISO-2 conversion
        switch (language.toLowerCase()) {
            case "english":
                return "en";
            case "deutsch":
            case "deu":
            case "ger":
                return "de";
            case "französisch":
            case "franz.":
            case "fra":
            case "fre":
                return "fr";
            default:
                break;
        }

        return language;
    }

    /**
     * applyReplaceRules.
     *
     * @param value Metadata value to modify
     * @param replaceRules List of <code>MetadataReplaceRule</code> objects
     * @param pi Record identifier to whose context the value belongs; used for checking conditions
     * @return the metadata value after all applicable replace rules have been applied
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @should apply conditional replace rule only when PI matches the condition
     * @should apply char string and regex replace rules to transform the input value
     */
    public static String applyReplaceRules(String value, List<MetadataReplaceRule> replaceRules, String pi)
            throws IndexUnreachableException, PresentationException {
        if (value == null) {
            return null;
        }
        if (replaceRules == null) {
            return value;
        }

        String ret = value;
        for (MetadataReplaceRule replaceRule : replaceRules) {
            // Skip rules that have non-matching conditions
            if (StringUtils.isNotEmpty(replaceRule.getConditions()) && StringUtils.isNotEmpty(pi)) {
                String conditions = SolrTools.getProcessedConditions(replaceRule.getConditions());
                String query = "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi + " +(" + conditions + ")";
                long count = DataManager.getInstance().getSearchIndex().getHitCount(query);
                if (count == 0) {
                    continue;
                }
            }

            switch (replaceRule.getType()) {
                case CHAR:
                    StringBuilder sb = new StringBuilder();
                    sb.append(replaceRule.getKey());
                    ret = ret.replace(sb.toString(), replaceRule.getReplacement());
                    break;
                case STRING:
                    ret = ret.replace((String) replaceRule.getKey(), replaceRule.getReplacement());
                    break;
                case REGEX:
                    ret = ret.replaceAll(((String) replaceRule.getKey()), replaceRule.getReplacement());
                    break;
                default:
                    logger.error("Unknown replacement key type of '{}: {}", replaceRule.getKey(), replaceRule.getKey().getClass().getName());
                    break;
            }
        }

        return ret;
    }

    /**
     * findMetadataGroupType.
     *
     * @param type gndspec type code to look up.
     * @return MetadataGroupType value corresponding to the given gndspec type
     * @should map GND type codes and named types to the corresponding MetadataGroupType
     */
    public static String findMetadataGroupType(String type) {
        if (type == null) {
            return null;
        }

        String ret = null;
        if (type.length() == 3) {
            switch (type.substring(0, 2)) {
                case "gi":
                    ret = MetadataGroupType.LOCATION.name();
                    break;
                case "ki":
                    ret = MetadataGroupType.CORPORATION.name();
                    break;
                case "pi":
                    ret = MetadataGroupType.PERSON.name();
                    break;
                case "sa":
                    ret = MetadataGroupType.SUBJECT.name();
                    break;
                case "vi":
                    ret = MetadataGroupType.CONFERENCE.name();
                    break;
                case "wi":
                    ret = MetadataGroupType.RECORD.name();
                    break;
                default:
                    break;
            }
            if (ret != null) {
                // logger.trace("Authority data type determined from 075$b (gndspec): {}", ret);
                return ret;
            }
        } else {
            switch (type.toLowerCase()) {
                case "place":
                    ret = MetadataGroupType.LOCATION.name();
                    break;
                case "person":
                    ret = MetadataGroupType.PERSON.name();
                    break;
                default:
                    break;
            }
            if (ret != null) {
                logger.trace("Authority data type determined from 075$b (gndspec): {}", ret);
                return ret;
            }
        }

        logger.trace("Authority data type could not be determined for '{}'.", type);
        return null;
    }

    /**
     *
     * @param ownerIddoc owner IDDOC
     * @param subQuery Optional additional subQuery for filtering
     * @param sortFields Optional field/order pairs for sorting
     * @return SolrDocumentList
     * @throws IndexUnreachableException
     * @throws PresentationException
     * @should return grouped metadata docs correctly
     */
    public static SolrDocumentList getGroupedMetadata(String ownerIddoc, String subQuery, List<StringPair> sortFields)
            throws PresentationException, IndexUnreachableException {
        if (StringUtils.isEmpty(ownerIddoc)) {
            throw new IllegalArgumentException("ownerIddoc may not be null or empty");
        }

        StringBuilder sbQuery = new StringBuilder();
        sbQuery.append('+')
                .append(SolrConstants.IDDOC_OWNER)
                .append(":\"")
                .append(ownerIddoc)
                .append("\" +")
                .append(SolrConstants.DOCTYPE)
                .append(':')
                .append(DocType.METADATA.name());
        if (StringUtils.isNotEmpty(subQuery)) {
            sbQuery.append(' ').append(subQuery);
        }

        // logger.trace("getGroupedMetadata query: {}", sbQuery.toString()); //NOSONAR Debug
        return DataManager.getInstance().getSearchIndex().search(sbQuery.toString(), SolrSearchIndex.MAX_HITS, sortFields, null);
    }

    /**
     * Loads the SHAPE metadata documents of several owner documents with a single Solr query.
     *
     * @param ownerIddocs IDDOC values of the owner documents
     * @return map of owner IDDOC to its SHAPE documents; owners without shapes map to an empty list
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @should map shape docs to their owners
     * @should map owners without shapes to empty list
     * @should return empty map for empty input
     * @should split large owner lists into several queries
     */
    public static Map<String, List<SolrDocument>> getShapeMetadataByOwner(Collection<String> ownerIddocs)
            throws PresentationException, IndexUnreachableException {
        Map<String, List<SolrDocument>> ret = new HashMap<>();
        if (ownerIddocs == null || ownerIddocs.isEmpty()) {
            return ret;
        }
        for (String iddoc : ownerIddocs) {
            ret.put(iddoc, new ArrayList<>());
        }
        // Chunked to stay below Solr's maxBooleanClauses limit (default 1024)
        List<String> owners = new ArrayList<>(ret.keySet());
        for (int from = 0; from < owners.size(); from += SHAPE_OWNER_CHUNK_SIZE) {
            List<String> chunk = owners.subList(from, Math.min(from + SHAPE_OWNER_CHUNK_SIZE, owners.size()));
            String query = "+" + SolrConstants.DOCTYPE + ':' + DocType.METADATA.name() + " +" + SolrConstants.METADATATYPE + ':'
                    + MetadataGroupType.SHAPE.name() + " +" + SolrConstants.IDDOC_OWNER + ":("
                    + chunk.stream().map(iddoc -> '"' + iddoc + '"').collect(Collectors.joining(" OR ")) + ')';
            for (SolrDocument doc : DataManager.getInstance().getSearchIndex().search(query, SolrSearchIndex.MAX_HITS, null, null)) {
                List<SolrDocument> shapeDocs = ret.get(String.valueOf(doc.getFirstValue(SolrConstants.IDDOC_OWNER)));
                if (shapeDocs != null) {
                    shapeDocs.add(doc);
                }
            }
        }
        return ret;
    }

    /**
     * Retrieves authority data record from the given URL, using proxy configuration, if configured.
     * <p>
     * Only URLs whose host is in {@link io.goobi.viewer.controller.Configuration#getAuthorityDataAllowedHosts()} are fetched, so that the URL
     * (which may come from a request) cannot make the server send requests to internal services (GVC-2026-41).
     *
     * @param url Authority data record URL
     * @return {@link Record} if found; null if not found or if the URL is not an allowed authority data URL
     * @should return null and not fetch if url not allowed
     */
    public static Record getAuthorityDataRecord(String url) {
        if (StringUtils.isEmpty(url)) {
            return null;
        }
        if (!isAuthorityDataUrlAllowed(url)) {
            logger.warn("Refusing to fetch authority data from host '{}', which is not in metadata.authorityData.allowedHosts.",
                    getAuthorityDataUrlHostForLogging(url));
            return null;
        }

        String proxyUrl = null;
        int proxyPort = 0;
        try {
            if (DataManager.getInstance().getConfiguration().isProxyEnabled()
                    && !DataManager.getInstance().getConfiguration().isHostProxyWhitelisted(url)) {
                proxyUrl = DataManager.getInstance().getConfiguration().getProxyUrl();
                proxyPort = DataManager.getInstance().getConfiguration().getProxyPort();
            }
        } catch (MalformedURLException | URISyntaxException e) {
            logger.error(e.getMessage());
        }

        return NormDataImporter.getSingleRecord(url, proxyUrl, proxyPort);
    }

    /**
     * Checks whether the given URL may be fetched as an authority data record, using the configured authority data hosts.
     *
     * @param url Authority data record URL
     * @return true if the URL is an http(s) URL on the default port whose host is a configured authority data host; false otherwise
     * @see #isAuthorityDataUrlAllowed(String, Collection)
     */
    public static boolean isAuthorityDataUrlAllowed(String url) {
        return isAuthorityDataUrlAllowed(url, DataManager.getInstance().getConfiguration().getAuthorityDataAllowedHosts());
    }

    /**
     * Checks whether the given URL may be fetched as an authority data record. The URL must use http or https, must not contain user info,
     * must use the scheme's default port and its host must equal (case-insensitively) one of the given host names. Subdomains, IP addresses
     * and hosts that merely contain an allowed name are refused.
     * <p>
     * Characters that are illegal in URIs but occur in authority URLs (e.g. {@code |} in VIAF source IDs) are percent-encoded before parsing, as
     * the HTTP client would otherwise reject the URL; this does not change the host.
     *
     * @param url Authority data record URL
     * @param allowedHosts host names from which authority data may be fetched
     * @return true if the URL may be fetched; false otherwise
     * @should accept allowed gnd viaf and geonames urls
     * @should accept url with query string
     * @should accept host case insensitively
     * @should reject internal hosts
     * @should reject user info
     * @should reject host suffix and prefix variants
     * @should reject non default port
     * @should reject non http schemes
     * @should reject allowed host in path or query
     * @should reject unparseable urls
     * @should reject everything if no hosts allowed
     */
    public static boolean isAuthorityDataUrlAllowed(String url, Collection<String> allowedHosts) {
        if (StringUtils.isBlank(url) || allowedHosts == null || allowedHosts.isEmpty()) {
            return false;
        }
        URI uri;
        try {
            uri = new URI(encodeIllegalUriCharacters(url.trim()));
        } catch (URISyntaxException e) {
            return false;
        }
        String scheme = uri.getScheme();
        boolean https = "https".equalsIgnoreCase(scheme);
        if (!https && !"http".equalsIgnoreCase(scheme)) {
            return false;
        }
        // getHost() is null for registry-based authorities (e.g. "127.0.0.1_x:8983"), which the HTTP client might still resolve
        if (uri.getHost() == null || uri.getRawUserInfo() != null) {
            return false;
        }
        int port = uri.getPort();
        if (port != -1 && port != (https ? 443 : 80)) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        for (String allowedHost : allowedHosts) {
            if (allowedHost != null && host.equals(allowedHost.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }

        return false;
    }

    /**
     * Returns the host (and the port, if one is given) of the given authority data URL for log messages, so that administrators can see which
     * host to add to {@code metadata.authorityData.allowedHosts}. Only the host parsed by {@link URI} is returned, never the raw input, so the
     * result cannot contain line breaks or other characters that could forge log entries.
     *
     * @param url Authority data record URL
     * @return lower-case host, followed by {@code :port} if the URL has an explicit port; {@code (no host)} if no host can be parsed
     * @should return host and port
     * @should return no host placeholder for unparseable urls
     * @should not return control characters
     */
    public static String getAuthorityDataUrlHostForLogging(String url) {
        if (StringUtils.isBlank(url)) {
            return NO_HOST_FOR_LOGGING;
        }
        URI uri;
        try {
            uri = new URI(encodeIllegalUriCharacters(url.trim()));
        } catch (URISyntaxException e) {
            return NO_HOST_FOR_LOGGING;
        }
        if (uri.getHost() == null) {
            return NO_HOST_FOR_LOGGING;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return uri.getPort() == -1 ? host : host + ":" + uri.getPort();
    }

    /**
     * Percent-encodes characters that are not allowed anywhere in a URI, so that {@link URI} can parse authority URLs that contain them.
     *
     * @param url URL to encode
     * @return url with control characters, space, {@code "}, {@code <}, {@code >}, backslash, {@code ^}, {@code `}, braces and {@code |}
     *         percent-encoded
     */
    private static String encodeIllegalUriCharacters(String url) {
        StringBuilder sb = new StringBuilder(url.length());
        for (char c : url.toCharArray()) {
            if (c <= 0x20 || c == 0x7F || "\"<>\\^`{|}".indexOf(c) >= 0) {
                sb.append('%').append(String.format("%02X", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}