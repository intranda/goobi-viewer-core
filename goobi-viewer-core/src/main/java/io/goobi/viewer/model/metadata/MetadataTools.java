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
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
import io.goobi.viewer.model.seo.DateNormalizer;
import io.goobi.viewer.model.seo.MetadataRole;
import io.goobi.viewer.model.seo.MetadataRoleResolver;
import io.goobi.viewer.model.seo.NormalizedDate;
import io.goobi.viewer.model.seo.SeoValueFormatter;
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

    /** Maximum number of owner IDDOCs per SHAPE metadata query. */
    static final int SHAPE_OWNER_CHUNK_SIZE = 500;

    private static final String FIELD_MD_CREATOR = "MD_CREATOR";
    private static final String FIELD_MD_INFORMATION = "MD_INFORMATION";
    private static final String FIELD_MD_LANGUAGE = "MD_LANGUAGE";

    private static final String XML_ATTRIBUTE_LANG = " xml:lang=\"";
    private static final String XML_TAG_CLOSE = "\" />";
    private static final String SCHEME_DCTERMS_URI = " scheme=\"DCTERMS.URI\"";

    /**
     * Private constructor.
     */
    private MetadataTools() {
        //
    }

    /**
     * Returns the first value of the given field that is not the restricted-metadata marker.
     *
     * @param se structural element to read from
     * @param field Solr field name
     * @return first unrestricted value, or null if there is none
     */
    private static String getUnrestrictedValue(StructElement se, String field) {
        return getUnrestrictedValues(se, field).stream().findFirst().orElse(null);
    }

    /**
     * Returns all values of the given field except the restricted-metadata marker.
     *
     * @param se structural element to read from
     * @param field Solr field name
     * @return list of unrestricted values, never null
     */
    private static List<String> getUnrestrictedValues(StructElement se, String field) {
        List<String> values = se.getMetadataValues(field);
        if (values == null) {
            return new ArrayList<>();
        }
        return values.stream().filter(v -> !StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED.equals(v)).toList();
    }

    /**
     * Escapes a value for use inside an HTML attribute.
     *
     * @param value raw value, may be null
     * @return HTML-escaped value, empty string for null
     */
    private static String attr(String value) {
        return value == null ? "" : StringEscapeUtils.escapeHtml4(value);
    }

    /**
     * Generates the Dublin Core meta tags of a record from its metadata roles.
     *
     * @param structElement structural element whose metadata is rendered.
     * @param locale current language for language-specific metadata
     * @return String containing meta tags
     * @should skip restricted values
     * @should keep unrestricted creators
     * @should match reference output
     * @should start with line break
     * @should escape all attribute values
     * @should write one creator tag per person
     * @should build source from available parts
     * @should write normalized date with w3cdtf scheme
     * @should fall back to year for unparsable date
     * @should omit date if not normalizable
     * @should write date from date created
     * @should write abstract from other description field
     * @should use valid doi from second field
     * @should write doi url as identifier
     * @should write plain text abstract
     * @should prefer current language variant
     * @should write creator from author field
     */
    public static String generateDublinCoreMetaTags(StructElement structElement, Locale locale) {
        MetadataRoleResolver resolver = MetadataRoleResolver.fromConfiguration(DataManager.getInstance().getConfiguration());
        return generateDublinCoreMetaTags(structElement, locale, resolver);
    }

    /**
     * Generates the Dublin Core meta tags of a record using the given role resolver.
     *
     * @param structElement structural element whose metadata is rendered.
     * @param locale current language for language-specific metadata
     * @param resolver resolves metadata roles to values
     * @return String containing meta tags
     */
    static String generateDublinCoreMetaTags(StructElement structElement, Locale locale, MetadataRoleResolver resolver) {
        if (structElement == null) {
            return "";
        }

        StringBuilder result = new StringBuilder(100);
        result.append("\r\n<link rel=\"schema.DCTERMS\" href=\"http://purl.org/dc/terms/\" />");
        result.append("\r\n<link rel=\"schema.DC\" href=\"http://purl.org/dc/elements/1.1/\" />");

        String language = resolver.getFirstValue(structElement, MetadataRole.LANGUAGE, locale).orElse(null);
        String isoLanguage = language != null ? convertLanguageToIso2(language) : null;
        boolean hasIso2 = isoLanguage != null && isoLanguage.length() == 2;
        String langAttribute = hasIso2 ? XML_ATTRIBUTE_LANG + isoLanguage + '"' : "";

        String title = resolver.getFirstValue(structElement, MetadataRole.TITLE, locale).orElse(null);
        if (title != null) {
            appendMetaTag(result, "DC.title", title, langAttribute);
        }
        List<String> creators = resolver.getValues(structElement, MetadataRole.CREATOR, locale);
        for (String creator : creators) {
            appendMetaTag(result, "DC.creator", creator, langAttribute);
        }
        String publisher = resolver.getFirstValue(structElement, MetadataRole.PUBLISHER, locale).orElse(null);
        if (publisher != null) {
            appendMetaTag(result, "DC.publisher", publisher, langAttribute);
        }
        Optional<NormalizedDate> date = new DateNormalizer(resolver).normalize(structElement, locale);
        date.ifPresent(d -> appendMetaTag(result, "DC.date", d.toIso(), langAttribute + " scheme=\"W3CDTF\""));
        if (language != null) {
            if (language.length() != 2) {
                appendMetaTag(result, "DC.language", language, langAttribute);
            }
            if (hasIso2) {
                appendMetaTag(result, "DC.language", isoLanguage, langAttribute + " scheme=\"DCTERMS.RFC1766\"");
            }
        }
        resolver.getFirstValue(structElement, MetadataRole.URN, locale)
                .ifPresent(urn -> appendMetaTag(result, "DC.identifier", urn, SCHEME_DCTERMS_URI));
        resolver.getFirstValue(structElement, MetadataRole.DOI, locale, v -> SeoValueFormatter.toBareDoi(v).isPresent())
                .flatMap(SeoValueFormatter::toDoiUrl)
                .ifPresent(doiUrl -> appendMetaTag(result, "DC.identifier", doiUrl, SCHEME_DCTERMS_URI));
        resolver.getFirstValue(structElement, MetadataRole.DESCRIPTION, locale)
                .map(SeoValueFormatter::toPlainText)
                .filter(StringUtils::isNotEmpty)
                .ifPresent(text -> appendMetaTag(result, "DCTERMS.abstract", text, langAttribute));

        String source = buildDublinCoreSource(creators, title, resolver.getFirstValue(structElement, MetadataRole.PLACE, locale).orElse(null),
                publisher, date.map(NormalizedDate::toDisplay).orElse(null));
        if (source != null) {
            appendMetaTag(result, "DC.source", source, "");
        }

        resolver.getFirstValue(structElement, MetadataRole.RIGHTS, locale)
                .filter(rights -> !SolrConstants.OPEN_ACCESS_VALUE.equals(rights))
                .ifPresent(rights -> appendMetaTag(result, "DC.rights", rights, ""));

        return result.toString();
    }

    /**
     * Appends a meta tag whose content is escaped exactly once.
     *
     * @param result builder to append to
     * @param name value of the name attribute
     * @param content unescaped value of the content attribute
     * @param attributes further attributes, each with a leading space; must already be safe for HTML
     */
    private static void appendMetaTag(StringBuilder result, String name, String content, String attributes) {
        result.append("\r\n<meta name=\"").append(name).append("\" content=\"").append(attr(content)).append('"').append(attributes).append(" />");
    }

    /**
     * Builds the bibliographic citation for DC.source in the form "creators: title, place: publisher year.".
     *
     * <p>Missing parts are left out together with their separators.
     *
     * @param creators creator names
     * @param title title, may be null
     * @param place place of publication, may be null
     * @param publisher publisher, may be null
     * @param year year or year range, may be null
     * @return citation ending with a period; null if no part is present
     */
    private static String buildDublinCoreSource(List<String> creators, String title, String place, String publisher, String year) {
        String imprint = joinNonEmpty(" ", joinNonEmpty(": ", place, publisher), year);
        String body = joinNonEmpty(", ", title, imprint);
        String citation = joinNonEmpty(": ", String.join("; ", creators), body);
        return citation.isEmpty() ? null : citation + ".";
    }

    private static String joinNonEmpty(String separator, String... parts) {
        return Stream.of(parts).filter(StringUtils::isNotEmpty).collect(Collectors.joining(separator));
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
     * @should not write description tag
     * @should skip restricted values
     * @should skip restricted anchor title
     * @should match reference output
     * @should start with line break
     * @should escape all attribute values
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
        if (anchorElement != null && getUnrestrictedValue(anchorElement, SolrConstants.TITLE) != null) {
            title = attr(getUnrestrictedValue(anchorElement, SolrConstants.TITLE)) + ": ";
        }
        if (getUnrestrictedValue(structElement, SolrConstants.TITLE) != null) {
            title += attr(getUnrestrictedValue(structElement, SolrConstants.TITLE));
        }
        result.append("\r\n<meta name=\"citation_title\" content=\"").append(title).append(XML_TAG_CLOSE);

        // citation_author
        if (getUnrestrictedValue(structElement, FIELD_MD_CREATOR) != null) {
            for (String fieldValue : getUnrestrictedValues(structElement, FIELD_MD_CREATOR)) {
                String value = attr(fieldValue);
                result.append("\r\n<meta name=\"citation_author\" content=\"").append(value).append(XML_TAG_CLOSE);
            }
        }
        // citation_publication_date
        if (getUnrestrictedValue(structElement, SolrConstants.YEARPUBLISH) != null) {
            String value = getUnrestrictedValue(structElement, SolrConstants.YEARPUBLISH);
            List<String> normalizedValues = getUnrestrictedValues(structElement, SolrConstants.CALENDAR_YEAR);
            if (normalizedValues != null && !normalizedValues.isEmpty()) {
                for (String normalizedValue : normalizedValues) {
                    if (value.contains(normalizedValue)) {
                        result.append("\r\n<meta name=\"citation_publication_date\" content=\"").append(attr(normalizedValue)).append(XML_TAG_CLOSE);
                        break;
                    }
                }
            }
        }
        // citation_isbn
        if (getUnrestrictedValue(structElement, "MD_ISBN") != null) {
            String value = attr(getUnrestrictedValue(structElement, "MD_ISBN"));
            result.append("\r\n<meta name=\"citation_isbn\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        // citation_issn
        if (getUnrestrictedValue(structElement, "MD_ISSN") != null) {
            String value = attr(getUnrestrictedValue(structElement, "MD_ISSN"));
            result.append("\r\n<meta name=\"citation_issn\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        // citation_volume
        if (getUnrestrictedValue(structElement, SolrConstants.CURRENTNO) != null) {
            String value = attr(getUnrestrictedValue(structElement, SolrConstants.CURRENTNO));
            result.append("\r\n<meta name=\"citation_volume\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        // citation_language
        if (getUnrestrictedValue(structElement, FIELD_MD_LANGUAGE) != null) {
            String value = attr(convertLanguageToIso2(getUnrestrictedValue(structElement, FIELD_MD_LANGUAGE)));
            result.append("\r\n<meta name=\"citation_language\" content=\"").append(value).append(XML_TAG_CLOSE);
        }
        //  citation_pdf_url
        if (resources != null && !resources.isEmpty()) {
            for (PhysicalResource resource : resources) {
                if (resource == null) {
                    continue;
                }
                try {
                    String value = attr(resource.getUrl());
                    result.append("\r\n<meta name=\"citation_pdf_url\" content=\"").append(value).append(XML_TAG_CLOSE);
                } catch (IllegalRequestException e) {
                    logger.error("Error adding download resource {} to highwire press links", resource);
                }
            }
        }
        // abstract
        if (getUnrestrictedValue(structElement, FIELD_MD_INFORMATION) != null) {
            // citation_abstract_html_url
            result.append("\r\n<meta name=\"citation_abstract_html_url\" content=\"").append(attr(structElement.getMetadataUrl())).append(XML_TAG_CLOSE);
        }
        // citation_doi
        if (getUnrestrictedValue(structElement, "MD_PI_DOI_URL") != null) {
            String value = getUnrestrictedValue(structElement, "MD_PI_DOI_URL");
            result.append("\r\n<meta name=\"citation_doi\" content=\"").append(attr(value)).append("\" />");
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
     * 
     * @param url Authority data record URL
     * @return {@link Record} if found; null otherwise
     */
    public static Record getAuthorityDataRecord(String url) {
        if (StringUtils.isEmpty(url)) {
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
}