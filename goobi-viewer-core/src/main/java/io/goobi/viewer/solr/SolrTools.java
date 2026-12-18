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

import java.io.IOException;
import java.io.StringReader;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Random;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.http.client.ClientProtocolException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.impl.BinaryRequestWriter;
import org.apache.solr.client.solrj.impl.Http2SolrClient;
import org.apache.solr.client.solrj.response.FacetField;
import org.apache.solr.client.solrj.response.FacetField.Count;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrException;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.JDOMException;

import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.MultiLanguageMetadataValue;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.XmlTools;
import io.goobi.viewer.exceptions.HTTPException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.metadata.MetadataContainer;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.access.IndexAccess;

/**
 * Utility class providing static helpers for constructing Solr queries, parsing responses, and field value extraction.
 */
public final class SolrTools {

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(SolrTools.class);

    private static final int MIN_SCHEMA_VERSION = 20260903;
    private static final String SCHEMA_VERSION_PREFIX = "goobi_viewer-";

    private static final String MULTILANGUAGE_FIELD_REGEX = "(\\w+)_LANG_(\\w{2,3})";
    private static final String SUFFIX_LANGUAGE_REGEX = SolrConstants.MIDFIX_LANG + "([A-Z]{2,3})$";
    // Pre-compiled patterns for language-field detection to avoid per-call Pattern.compile() overhead
    private static final Pattern MULTILANGUAGE_FIELD_PATTERN = Pattern.compile(MULTILANGUAGE_FIELD_REGEX);
    private static final Pattern SUFFIX_LANGUAGE_PATTERN = Pattern.compile(SUFFIX_LANGUAGE_REGEX);
    private static final Pattern LANG_SUFFIX_PATTERN = Pattern.compile("_LANG_\\w{2,3}");

    /** Reusable Random object. */
    private static Random random = new SecureRandom();

    /**
     * Prevents instantiation of this utility class.
     */
    private SolrTools() {
        //
    }

    /**
     * Creates a new {@link Http2SolrClient} for the given URL with the specified timeout.
     *
     * @param solrUrl Solr base URL
     * @param timeoutMillis idle and connection timeout in milliseconds
     * @return configured {@link SolrClient}
     */
    public static SolrClient newSolrClient(String solrUrl, int timeoutMillis) {
        return new Http2SolrClient.Builder(solrUrl)
                .withIdleTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
                .withConnectionTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
                .withFollowRedirects(false)
                .withRequestWriter(new BinaryRequestWriter())
                .build();
    }

    /**
     * Returns the comma-separated sorting fields in <code>solrSortFields</code> as a List<StringPair>.
     *
     * @param solrSortFields comma-separated Solr sort field string to parse
     * @param splitFieldsBy String by which the individual field configurations are split
     * @param splitNameOrderBy String by which the field name and sorting order are split
     * @should split multiple sort fields with directions and default to asc when direction omitted
     * @should parse single sort field with direction and trim surrounding whitespace
     * @should throw IllegalArgumentException if solrSortFields is null
     * @should throw IllegalArgumentException if splitFieldsBy is null
     * @should throw IllegalArgumentException if splitNameOrderBy is null
     * @return a list of field name/sort order pairs parsed from the given sort field string
     */
    public static List<StringPair> getSolrSortFieldsAsList(String solrSortFields, String splitFieldsBy, String splitNameOrderBy) {
        if (solrSortFields == null) {
            throw new IllegalArgumentException("solrSortFields may not be null");
        }
        if (splitFieldsBy == null) {
            throw new IllegalArgumentException("splitFieldsBy may not be null");
        }
        if (splitNameOrderBy == null) {
            throw new IllegalArgumentException("splitNameOrderBy may not be null");
        }

        if (StringUtils.isNotEmpty(solrSortFields)) {
            String[] solrSortFieldsSplit = solrSortFields.split(splitFieldsBy);
            List<StringPair> ret = new ArrayList<>(solrSortFieldsSplit.length);
            for (String fieldConfig : solrSortFieldsSplit) {
                if (StringUtils.isNotBlank(fieldConfig)) {
                    String[] fieldConfigSplit = fieldConfig.split(splitNameOrderBy);
                    switch (fieldConfigSplit.length) {
                        case 1:
                            ret.add(new StringPair(fieldConfigSplit[0].trim(), "asc"));
                            break;
                        case 2:
                            ret.add(new StringPair(fieldConfigSplit[0].trim(), fieldConfigSplit[1].trim()));
                            break;
                        default:
                            logger.warn("Cannot parse sorting field configuration");
                            break;
                    }

                }
            }
            return ret;
        }

        return Collections.emptyList();
    }

    /**
     * Parses a Solr-Field value in order to return it as String.
     *
     * @param fieldValue Solr field value to convert
     * @return the string representation of the given Solr field value
     */
    public static String getAsString(Object fieldValue) {
        return getAsString(fieldValue, "\n");
    }

    /**
     *
     * @param fieldValue Solr field value to convert
     * @return Boolean
     */
    public static Boolean getAsBoolean(Object fieldValue) {
        if (fieldValue instanceof Boolean bool) {
            return bool;
        } else if (fieldValue != null) {
            return Boolean.parseBoolean(getAsString(fieldValue));
        } else {
            return Boolean.FALSE;
        }
    }

    /**
     *
     * @param fieldValue Solr field value to convert
     * @param separator string used to join multiple values
     * @return String
     */
    @SuppressWarnings("unchecked")
    public static String getAsString(Object fieldValue, String separator) {
        if (fieldValue == null) {
            return null;
        }
        if (fieldValue instanceof String s) {
            return s;
        } else if (fieldValue instanceof List) {
            StringBuilder sb = new StringBuilder();
            List<Object> list = (List<Object>) fieldValue;
            for (Object object : list) {
                sb.append(separator).append(getAsString(object));
            }
            return sb.toString().trim();
        } else {
            return fieldValue.toString();
        }
    }

    /**
     * getAsInt.
     *
     * @param fieldValue Solr field value to convert
     * @return the integer value, or null if the input is null or cannot be parsed
     * @should return int value correctly
     * @should parse int from string correctly
     */
    public static Integer getAsInt(Object fieldValue) {
        if (fieldValue == null) {
            return null;
        }
        if (fieldValue instanceof Integer integer) {
            return integer;
        }
        try {
            return Integer.parseInt(fieldValue.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * getAsLong.
     *
     * @param fieldValue Solr field value to convert
     * @return the long value, or null if the input is null or cannot be parsed
     * @should return long value correctly
     * @should parse long from string correctly
     */
    public static Long getAsLong(Object fieldValue) {
        if (fieldValue == null) {
            return null;
        }
        if (fieldValue instanceof Long l) {
            return l;
        }
        try {
            return Long.parseLong(fieldValue.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * getSingleFieldValue.
     *
     * @param doc Solr document to read from
     * @param field Solr field name to retrieve
     * @return the first value for the given field in the document, or null if not present
     */
    public static Object getSingleFieldValue(SolrDocument doc, String field) {
        if (doc == null) {
            throw new IllegalArgumentException("doc may not be null");
        }
        if (field == null) {
            return null;
        }

        Collection<Object> valueList = doc.getFieldValues(field);
        if (valueList != null && !valueList.isEmpty()) {
            return valueList.iterator().next();
        }

        return null;
    }

    /**
     * getSingleFieldStringValue.
     *
     * @param doc Solr document to read from
     * @param field Solr field name to retrieve
     * @should convert numeric field value to its string representation
     * @should not return null as string if value is null
     * @return the string value of the given Solr field, or null if the field is absent or its value is null
     */
    public static String getSingleFieldStringValue(SolrDocument doc, String field) {
        Object val = getSingleFieldValue(doc, field);
        return val != null ? String.valueOf(val) : null;
    }

    /**
     * getSingleFieldIntegerValue.
     *
     * @param doc Solr document to read from
     * @param field Solr field name to retrieve
     * @return the integer value of the field, or null if not present or not parseable
     */
    public static Integer getSingleFieldIntegerValue(SolrDocument doc, String field) {
        Object val = getSingleFieldValue(doc, field);
        return SolrTools.getAsInt(val);
    }

    /**
     * getSingleFieldLongValue.
     *
     * @param doc Solr document to read from
     * @param field Solr field name to retrieve
     * @return the long value of the field, or null if not present or not parseable
     */
    public static Long getSingleFieldLongValue(SolrDocument doc, String field) {
        Object val = getSingleFieldValue(doc, field);
        return SolrTools.getAsLong(val);
    }

    /**
     * getSingleFieldBooleanValue.
     *
     * @param doc Solr document to read from
     * @param field Solr field name to retrieve
     * @return the boolean value of the field, or false if not present or not a boolean
     */
    public static boolean getSingleFieldBooleanValue(SolrDocument doc, String field) {
        Object val = getSingleFieldValue(doc, field);
        if (val == null) {
            return false;
        } else if (val instanceof Boolean bool) {
            return bool;
        } else if (val instanceof String s) {
            return Boolean.valueOf(s);
        } else {
            return false;
        }
    }

    /**
     * Returns a list with all (string) values for the given field name in the given SolrDocument.
     *
     * @param doc Solr document to read from
     * @param fieldName Solr field name to retrieve values for
     * @return a list of all string values for the given field in the given Solr document
     * @should return all values for the given field
     * @should return date field values as ISO 8601 formatted strings
     */
    public static List<String> getMetadataValues(SolrDocument doc, String fieldName) {
        if (doc == null) {
            return Collections.emptyList();
        }

        Collection<Object> values = doc.getFieldValues(fieldName);
        if (values == null) {
            return Collections.emptyList();
        }

        List<String> ret = new ArrayList<>(values.size());
        for (Object value : values) {
            switch (value) {
                case String s -> ret.add(s);
                case Date date -> ret.add(DateTools.FORMATTERISO8601FULL
                        .format(DateTools.convertDateToLocalDateTimeViaInstant(date)));
                default -> ret.add(String.valueOf(value));
            }
        }

        return ret;
    }

    /**
     * Converts the given SolrDocument to a value map. IMAGEURN_OAI and PAGEURNS are not returned because they have no relevance in this application
     * and can get quite large.
     *
     * @param doc Solr document to convert to a value map
     * @return a map of field names to their string values, excluding IMAGEURN_OAI and PAGEURNS
     * @should return all fields in the given doc except page urns
     */
    public static Map<String, List<String>> getFieldValueMap(SolrDocument doc) {
        Map<String, List<String>> ret = new HashMap<>();

        for (String fieldName : doc.getFieldNames()) {
            switch (fieldName) {
                case SolrConstants.IMAGEURN_OAI:
                case "PAGEURNS":
                    break;
                default:
                    List<String> values = getMetadataValues(doc, fieldName);
                    ret.put(fieldName, values);
                    break;
            }
        }

        return ret;
    }

    /**
     * Converts the given SolrDocument to a value map. IMAGEURN_OAI and PAGEURNS are not returned because they have no relevance in this application
     * and can get quite large.
     *
     * @param doc Solr document to convert to a multi-language value map
     * @return a map of field names to their multi-language metadata values, excluding IMAGEURN_OAI and PAGEURNS
     * @should return 2 for given input
     */
    public static Map<String, List<IMetadataValue>> getMultiLanguageFieldValueMap(SolrDocument doc) {
        Map<String, List<IMetadataValue>> ret = new HashMap<>();

        for (String fieldName : doc.getFieldNames()) {
            switch (fieldName) {
                case SolrConstants.IMAGEURN_OAI:
                case "PAGEURNS":
                    break;
                default:
                    if (isLanguageCodedField(fieldName)) {
                        break;
                    }
                    Map<String, List<String>> mdValues = getMetadataValuesForLanguage(doc, fieldName);
                    List<IMetadataValue> values = getMultiLanguageMetadata(mdValues);
                    ret.put(fieldName, values);
            }
        }

        return ret;
    }

    /**
     * getMultiLanguageMetadata.
     *
     * @param mdValues map of language codes to string value lists
     * @return a list of multi-language metadata values built from the given language-to-values map
     */
    public static List<IMetadataValue> getMultiLanguageMetadata(Map<String, List<String>> mdValues) {
        List<IMetadataValue> values = new ArrayList<>();
        int numValues = mdValues.values().stream().mapToInt(Collection::size).max().orElse(0);
        for (int i = 0; i < numValues; i++) {
            MultiLanguageMetadataValue value = new MultiLanguageMetadataValue();
            for (Entry<String, List<String>> entry : mdValues.entrySet()) {
                List<String> stringValues = entry.getValue();
                if (i < stringValues.size()) {
                    value.setValue(stringValues.get(i), entry.getKey());
                }
            }
            values.add(value);
        }
        return values;
    }

    /**
     * getMetadataValuesForLanguage.
     *
     * @param doc The document containing the metadata
     * @param key the metadata key without the '_LANG_...' suffix
     * @return A map with keys for each language and lists of all found metadata values for this language. Metadata that match the given key but have
     *         no language information are listed as language {@code _DEFAULT}
     * @should return collection with 1 element
     */
    public static Map<String, List<String>> getMetadataValuesForLanguage(SolrDocument doc, String key) {
        if (doc == null) {
            throw new IllegalArgumentException("doc may not be null");
        }
        if (key == null) {
            throw new IllegalArgumentException("key may not be null");
        }

        List<String> fieldNames =
                doc.getFieldNames()
                        .stream()
                        // Use pre-compiled LANG_SUFFIX_PATTERN instead of String.matches() to avoid per-call Pattern.compile()
                        .filter(field -> field.equals(key)
                                || (field.startsWith(key + "_LANG_") && LANG_SUFFIX_PATTERN.matcher(field.substring(key.length())).matches()))
                        .collect(Collectors.toList());
        Map<String, List<String>> map = new HashMap<>(fieldNames.size());
        for (String languageField : fieldNames) {
            String locale = null;
            if (languageField.startsWith(key + SolrConstants.MIDFIX_LANG)) {
                locale = languageField.substring(languageField.lastIndexOf(SolrConstants.MIDFIX_LANG) + 6).toLowerCase();
            } else {
                locale = MultiLanguageMetadataValue.DEFAULT_LANGUAGE;
            }
            Collection<Object> languageValues = doc.getFieldValues(languageField);
            if (languageValues != null) {
                List<String> values = languageValues.stream().map(String::valueOf).collect(Collectors.toList());
                map.put(locale, values);
            }
        }

        return map;
    }

    /**
     * getMetadataValuesForLanguage.
     *
     * @param doc The document containing the metadata
     * @param key the metadata key without the '_LANG_...' suffix
     * @return A map with keys for each language and lists of all found metadata values for this language. Metadata that match the given key but have
     *         no language information are listed as language {@code _DEFAULT}
     */
    public static Map<String, List<String>> getMetadataValuesForLanguage(StructElement doc, String key) {
        Map<String, List<String>> map = new HashMap<>();
        if (doc != null) {
            List<String> fieldNames = doc.getMetadataFields()
                    .keySet()
                    .stream()
                    .filter(field -> field.equals(key) || field.startsWith(key + SolrConstants.MIDFIX_LANG))
                    .toList();
            for (String languageField : fieldNames) {
                String locale = null;
                // Use pre-compiled LANG_SUFFIX_PATTERN instead of String.matches() to avoid per-call Pattern.compile()
                if (languageField.startsWith(key + "_LANG_") && LANG_SUFFIX_PATTERN.matcher(languageField.substring(key.length())).matches()) {
                    locale = languageField.substring(languageField.lastIndexOf(SolrConstants.MIDFIX_LANG) + 6).toLowerCase();
                } else {
                    locale = MultiLanguageMetadataValue.DEFAULT_LANGUAGE;
                }
                Collection<String> languageValues = doc.getMetadataValues(languageField);
                if (languageValues != null) {
                    List<String> values = languageValues.stream().map(String::valueOf).collect(Collectors.toList());
                    map.put(locale, values);
                }
            }
        }
        return map;
    }

    /**
     *
     * @param doc Solr document to inspect
     * @return true if doc contains DOCTYPE:GROUP; false otherwise
     */
    public static boolean isGroup(SolrDocument doc) {
        if (doc == null) {
            return false;
        }

        return DocType.GROUP.toString().equals(doc.getFieldValue(SolrConstants.DOCTYPE));
    }

    /**
     *
     * @param doc metadata container to inspect
     * @return true if doc contains DOCTYPE:GROUP; false otherwise
     */
    public static boolean isGroup(MetadataContainer doc) {
        if (doc == null) {
            return false;
        }

        return DocType.GROUP.toString().equals(doc.getFirstValue(SolrConstants.DOCTYPE));
    }

    /**
     *
     * @param doc Solr document to inspect
     * @return true if doc contains ISANCHOR:true; false otherwise
     */
    public static boolean isAnchor(SolrDocument doc) {
        if (doc == null) {
            return false;
        }

        return doc.containsKey(SolrConstants.ISANCHOR) && (Boolean) doc.getFieldValue(SolrConstants.ISANCHOR);
    }

    /**
     *
     * @param doc metadata container to inspect
     * @return true if doc contains ISANCHOR:true; false otherwise
     */
    public static boolean isAnchor(MetadataContainer doc) {
        if (doc == null) {
            return false;
        }

        // getFirstBooleanValue() returns a Boolean that may be null; Boolean.TRUE.equals avoids an unboxing NullPointerException (java:S2259)
        return doc.containsField(SolrConstants.ISANCHOR) && Boolean.TRUE.equals(doc.getFirstBooleanValue(SolrConstants.ISANCHOR));
    }

    /**
     *
     * @param doc Solr document to inspect
     * @return true if doc contains ISWORK:true; false otherwise
     */
    public static boolean isWork(SolrDocument doc) {
        if (doc == null) {
            return false;
        }

        return doc.containsKey(SolrConstants.ISWORK) && (Boolean) doc.getFieldValue(SolrConstants.ISWORK);
    }

    /**
     *
     * @param doc metadata container to inspect
     * @return true if doc contains ISWORK:true; false otherwise
     */
    public static boolean isWork(MetadataContainer doc) {
        if (doc == null) {
            return false;
        }

        // getFirstBooleanValue() returns a Boolean that may be null; Boolean.TRUE.equals avoids an unboxing NullPointerException (java:S2259)
        return doc.containsField(SolrConstants.ISWORK) && Boolean.TRUE.equals(doc.getFirstBooleanValue(SolrConstants.ISWORK));
    }

    /**
     * @param fieldName Solr field name to check for language encoding
     * @return true if fieldName contains _LANG_; false otherwise
     * @should return true for language-coded field names
     * @should return false for non-language-coded field names
     */
    public static boolean isLanguageCodedField(String fieldName) {
        // Use pre-compiled pattern instead of String.matches() to avoid per-call Pattern.compile()
        return StringUtils.isNotBlank(fieldName) && MULTILANGUAGE_FIELD_PATTERN.matcher(fieldName).matches();
    }

    /**
     *
     * @param field Solr field name potentially containing a language suffix
     * @param language two- or three-letter language code to compare against
     * @return true if language code different
     * @should return true if language code different
     * @should return false if language code same
     * @should return false if no language code
     */
    public static boolean isHasWrongLanguageCode(String field, String language) {
        if (field == null) {
            throw new IllegalArgumentException("field may not be null");
        }
        if (language == null) {
            throw new IllegalArgumentException("language may not be null");
        }

        return field.contains(SolrConstants.MIDFIX_LANG) && !field.endsWith(SolrConstants.MIDFIX_LANG + language.toUpperCase());
    }

    /**
     * isQuerySyntaxError.
     *
     * @param e exception thrown by Solr to inspect
     * @return true if the exception indicates a Solr query syntax or validation error (HTTP 400), false otherwise
     * @should return true for known syntax error messages
     * @should return false for non syntax errors
     * @should return true for syntax error of the cause
     */
    public static boolean isQuerySyntaxError(Exception e) {
        // Check for known Solr query/parameter validation error messages.
        // These indicate invalid input (HTTP 400), not server/auth failures (HTTP 403/500).
        for (Throwable t : ExceptionUtils.getThrowableList(e)) {
            String message = t.getMessage();
            if (message != null && (message.startsWith("org.apache.solr.search.SyntaxError")
                    || message.contains("Cannot parse")
                    || message.contains("Invalid Number")
                    || message.contains("undefined field")
                    || message.contains("field can't be found")
                    || message.contains("can not sort on multivalued field")
                    || message.contains("parameter cannot be negative")
                    || message.contains("expected ']'")
                    || message.contains("SyntaxError"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether the given exception or one of its causes reports a field the index does not have.
     *
     * @param e exception thrown by Solr or wrapping such an exception
     * @return true if a message in the cause chain names an undefined field
     * @should return true for undefined field of the cause
     */
    public static boolean isUndefinedFieldError(Exception e) {
        return ExceptionUtils.getThrowableList(e)
                .stream()
                .map(Throwable::getMessage)
                .anyMatch(m -> m != null && (m.contains("undefined field") || m.contains("field can't be found")));
    }

    /**
     *
     * @param exceptionMessage raw exception message string to parse
     * @return Extracted message
     * @should return empty string if exceptionMessage empty
     * @should return exceptionMessage if no pattern match found
     * @should extract text between title tags from HTML string
     */
    public static String extractExceptionMessageHtmlTitle(String exceptionMessage) {
        if (StringUtils.isEmpty(exceptionMessage)) {
            return "";
        }

        Pattern p = Pattern.compile("<title>(.*)</title>");
        Matcher m = p.matcher(exceptionMessage);
        if (m.find()) {
            return m.group(1);
        }

        return exceptionMessage;
    }

    /**
     * getTranslations.
     *
     * @param fieldName Solr field name to look up translations for
     * @param doc Solr document containing the field values
     * @return an Optional containing the translations for the field, or empty if no values are found
     */
    public static Optional<IMetadataValue> getTranslations(String fieldName, SolrDocument doc) {
        Map<String, List<String>> translations = getMetadataValuesForLanguage(doc, fieldName);
        if (translations.size() > 1) {
            return Optional.of(new MultiLanguageMetadataValue(translations));
        } else if (translations.size() == 1) {
            return Optional.of(ViewerResourceBundle.getTranslations(translations.values().iterator().next().stream().findFirst().orElse("")));
        } else {
            return Optional.empty();
        }
    }

    /**
     * getTranslations.
     *
     * @param fieldName Solr field name to look up translations for
     * @param doc Solr document containing the field values
     * @param combiner function to merge multiple string values into one
     * @return an Optional containing the combined translations for the field, or empty if no values are found
     */
    public static Optional<IMetadataValue> getTranslations(String fieldName, SolrDocument doc, BinaryOperator<String> combiner) {
        Map<String, List<String>> translations = getMetadataValuesForLanguage(doc, fieldName);
        if (translations.size() > 1) {
            return Optional.of(new MultiLanguageMetadataValue(translations, combiner));
        } else if (translations.size() == 1) {
            return Optional.of(ViewerResourceBundle.getTranslations(translations.values().iterator().next().stream().findFirst().orElse("")));
        } else {
            return Optional.empty();
        }
    }

    /**
     * getTranslations.
     *
     * @param fieldName Solr field name to look up translations for
     * @param doc structure element containing the field values
     * @param combiner function to merge multiple string values into one
     * @return an Optional containing the combined translations for the field, or empty if no values are found
     */
    public static Optional<IMetadataValue> getTranslations(String fieldName, StructElement doc, BinaryOperator<String> combiner) {
        return getTranslations(fieldName, doc, ViewerResourceBundle.getAllLocales(), combiner);
    }

    /**
     * getTranslations.
     *
     * @param fieldName Solr field name to look up translations for
     * @param doc structure element containing the field values
     * @param translationLocales list of locales to use for translation lookup
     * @param combiner function to merge multiple string values into one
     * @return an Optional containing the combined translations for the field using the specified locales, or empty if no values are found
     */
    public static Optional<IMetadataValue> getTranslations(String fieldName, StructElement doc, List<Locale> translationLocales,
            BinaryOperator<String> combiner) {
        Map<String, List<String>> translations = getMetadataValuesForLanguage(doc, fieldName);
        if (translations.size() > 1) {
            return Optional.of(new MultiLanguageMetadataValue(translations, combiner));
        } else if (!translations.isEmpty()) {
            String value = translations.values().iterator().next().stream().reduce(combiner::apply).orElse("");
            return Optional.ofNullable(ViewerResourceBundle
                    .getTranslations(value, translationLocales, false));
        } else {
            return Optional.empty();
        }
    }

    /**
     * isHasImages.
     *
     * @param doc Solr document to check; needs to contain metadata fields
     *            {@link io.goobi.viewer.solr.SolrConstants#FILENAME} and {@link io.goobi.viewer.solr.SolrConstants#THUMBNAIL}
     * @return true if record described by doc has images; false otherwise
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return correct value for page docs
     * @should return correct value for docsctrct docs
     * @should return correct value for iiif manifests in file name
     */
    public static boolean isHasImages(SolrDocument doc) throws IndexUnreachableException {
        StructElement structElement = new StructElement("dummy", doc);
        String fileExtension = "";

        String filename = structElement.getMetadataValue(SolrConstants.FILENAME);
        if (StringUtils.isEmpty(filename)) {
            filename = structElement.getMetadataValue(SolrConstants.THUMBNAIL);
        }
        if (filename != null) {
            if (filename.endsWith("/info.json")) {
                return true;
            }
            fileExtension = FilenameUtils.getExtension(filename).toLowerCase();
        }

        return fileExtension != null && fileExtension.toLowerCase().matches("(tiff?|jpe?g|png|jp2|gif)");
    }

    /**
     *
     * @param conditions raw Solr condition string to process
     * @return conditions with NOW/YEAR replaced by current year
     */
    public static String getProcessedConditions(final String conditions) {
        if (conditions == null) {
            return null;
        }

        String c = conditions;
        if (c.contains("NOW/YEAR") && !c.contains("DATE_")) {
            // Hack for getting the current year as a number for non-date Solr fields
            c = c.replace("NOW/YEAR", String.valueOf(Calendar.getInstance().get(Calendar.YEAR)));
        }

        return c.trim();
    }

    /**
     * getAvailableValuesForField.
     *
     * @param field Solr field name to retrieve facet values for
     * @param filterQuery Solr filter query to restrict the search
     * @return List of facet values for the given field and query
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return all existing values for the given field
     * @should return all entire values
     */
    public static List<String> getAvailableValuesForField(final String field, final String filterQuery)
            throws PresentationException, IndexUnreachableException {
        return getAvailableValuesForField(field, filterQuery, true);
    }

    /**
     * getAvailableValuesForField.
     *
     * @param field Solr field name to retrieve facet values for
     * @param filterQuery Solr filter query to restrict the search
     * @param useFacetField If true, "FACET_" field variant is used for the actual search; Only use false for single-token values
     * @return List of facet values for the given field and query
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return all existing values for the given field
     */
    public static List<String> getAvailableValuesForField(final String field, final String filterQuery, boolean useFacetField)
            throws PresentationException, IndexUnreachableException {
        if (field == null) {
            throw new IllegalArgumentException("field may not be null");
        }
        if (filterQuery == null) {
            throw new IllegalArgumentException("filterQuery may not be null");
        }
        try {
            String facettifiedField = useFacetField ? SearchHelper.facetifyField(field) : field;
            String fq = SearchHelper.buildFinalQuery(filterQuery, false, SearchAggregationType.NO_AGGREGATION);
            QueryResponse qr = IndexAccess.filtered().searchFacetsAndStatistics(fq, null, Collections.singletonList(facettifiedField), 1, false);
            if (qr != null) {
                FacetField facet = qr.getFacetField(facettifiedField);
                if (facet != null) {
                    List<String> ret = new ArrayList<>(facet.getValueCount());
                    for (Count count : facet.getValues()) {
                        // Skip inverted values
                        if (!StringTools.checkValueEmptyOrInverted(count.getName())) {
                            ret.add(count.getName());
                            // logger.trace(count.getName()); //NOSONAR Debug
                        }
                    }
                    return ret;
                }
            }
        } catch (SolrException e) {
            throw new IndexUnreachableException("Error communication with solr :" + e.toString());
        }

        return Collections.emptyList();
    }

    /**
     *
     * @return List of existing values for the configured subtheme discriminator field
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should return correct values
     */
    public static List<String> getExistingSubthemes() throws PresentationException, IndexUnreachableException {
        String subthemeDiscriminatorField = DataManager.getInstance().getConfiguration().getSubthemeDiscriminatorField();
        if (StringUtils.isEmpty(subthemeDiscriminatorField)) {
            return Collections.emptyList();
        }

        return getAvailableValuesForField(subthemeDiscriminatorField, SolrConstants.PI + ":*", true);
    }

    /**
     * Solr supports dynamic random_* sorting fields. Each value represents one particular order, so a random number is required.
     *
     * @return Randomized sorting field
     */
    public static String generateRandomSortField() {
        return "random_" + random.nextInt(Integer.MAX_VALUE);
    }

    /**
     * checkSolrSchemaName.
     *
     * @return an array of {@link java.lang.String} objects.
     */
    public static String[] checkSolrSchemaName() {
        String[] ret = { "200", "" };
        Document doc = getSolrSchemaDocument();
        if (doc != null) {
            Element eleRoot = doc.getRootElement();
            if (eleRoot != null) {
                String schemaName = eleRoot.getAttributeValue("name");
                if (StringUtils.isNotEmpty(schemaName)) {
                    try {
                        if (schemaName.length() > SCHEMA_VERSION_PREFIX.length()
                                && Integer.parseInt(schemaName.substring(SCHEMA_VERSION_PREFIX.length())) >= MIN_SCHEMA_VERSION) {
                            String msg = "Solr schema is up to date: " + SCHEMA_VERSION_PREFIX + MIN_SCHEMA_VERSION;
                            logger.trace(msg);
                            ret[0] = "200";
                            ret[1] = msg;
                            return ret;
                        }
                    } catch (NumberFormatException e) {
                        logger.error("Schema version must contain a number.");
                    }
                    String msg = "Solr schema is not up to date; required: " + SCHEMA_VERSION_PREFIX + MIN_SCHEMA_VERSION + ", found: " + schemaName;
                    logger.error(msg);
                    ret[0] = "417";
                    ret[1] = msg;
                }
            }
        } else {
            String msg = "Could not read the Solr schema name.";
            logger.error(msg);
            ret[0] = "500";
            ret[1] = msg;
        }

        return ret;
    }

    /**
     *
     * @return JDOM2 Document containing the Solr schema XML
     */
    private static Document getSolrSchemaDocument() {
        try {
            NetTools.getWebContentGET(
                    DataManager.getInstance().getConfiguration().getSolrUrl() + "/admin/file/?contentType=text/xml;charset=utf-8&file=schema.xml");
            String responseBody = NetTools.getWebContentGET(
                    DataManager.getInstance().getConfiguration().getSolrUrl() + "/admin/file/?contentType=text/xml;charset=utf-8&file=schema.xml");
            try (StringReader sr = new StringReader(responseBody)) {
                return XmlTools.getSAXBuilder().build(sr);
            }
        } catch (ClientProtocolException | JDOMException | HTTPException e) {
            logger.error(e.getMessage(), e);
        } catch (IOException e) {
            logger.error(e.getMessage());
        }

        return null;
    }

    /**
     * Escapes all special characters used by SOLR. Details here:
     * https://solr.apache.org/guide/7_3/the-standard-query-parser.html#escaping-special-characters as well as the characters '&lt;' and '&gt;' by
     * adding a '\' before them. Special characters which already are escaped by '\' are not escaped any further making this method idempotent.
     *
     * @param string the string to escape
     * @return the escaped string. if the original string is null, null is also returned
     * @should return expected value for given input
     */
    public static String escapeSpecialCharacters(String string) {
        if (StringUtils.isNotBlank(string)) {
            return string.replaceAll("(?<!\\\\)([<>+\\-&|!(){}\\[\\]^\"~*?:/])", "\\\\$1");
        }
        return string;
    }

    /**
     * Reverts the operation of {@link #escapeSpecialCharacters(String)}.
     *
     * @param string the string to unescape
     * @return the unescaped string
     * @should return expected value for given input
     */
    public static String unescapeSpecialCharacters(String string) {
        if (StringUtils.isNotBlank(string)) {
            return string.replaceAll("\\\\([<>+\\-&|!(){}\\[\\]^\\\"~*?:\\/])", "$1");
        }
        return string;
    }

    private static final Pattern INNERMOST_BRACE_BLOCK = Pattern.compile("\\{([^{}]*)\\}");

    private static final String PLACEHOLDER_PREFIX = " WLP";

    // Counterpart of the join forms QueryForms accepts; {!join from=IDDOC to=IDDOC_OWNERS} is missing on purpose, because only expand.q
    // carries it and expand.q is not cleaned up. Keep both lists in step when a form is added.
    private static final String[] WHITELISTED_LOCAL_PARAMS = {
            "{!join from=PI_TOPSTRUCT to=PI}",
            "{!join from=IDDOC to=IDDOC_OWNER}",
            "{!terms f=PI_TOPSTRUCT}" };

    /**
     *
     * @param query Solr query string to clean up
     * @return cleaned up query
     * @should remove brace pairs
     * @should keep join parameter
     * @should remove archive node join parameter
     * @should keep single braces
     * @should preserve nested solr local params
     * @should not double wrap already wrapped join parameter
     * @should strip single brace local param
     * @should strip double brace local param
     * @should strip double wrapped block join injection
     * @should keep terms local param
     * @should strip function query injection
     * @should strip graph local param
     * @should still strip local params
     */
    public static String cleanUpQuery(String query) {
        if (StringUtils.isBlank(query)) {
            return query;
        }

        // Replace each whitelisted internal Solr local param with an opaque placeholder, then strip
        // every remaining brace-delimited block. Any "{...}" pair that still surrounds a placeholder
        // after substitution is, by construction, an attacker-supplied wrapper (e.g. the
        // "{{!join from=PI_TOPSTRUCT to=PI}}" double-brace bypass) and gets stripped together with
        // its contents. The strip loop works on the innermost brace pair at each step so arbitrary
        // wrapping depth is handled. Whitelisted local params are restored at the end.
        String result = query;
        for (int i = 0; i < WHITELISTED_LOCAL_PARAMS.length; i++) {
            result = result.replace(WHITELISTED_LOCAL_PARAMS[i], placeholderFor(i));
        }
        String previous;
        do {
            previous = result;
            result = stripBraceBlocks(result);
        } while (!result.equals(previous));
        for (int i = 0; i < WHITELISTED_LOCAL_PARAMS.length; i++) {
            result = result.replace(placeholderFor(i), WHITELISTED_LOCAL_PARAMS[i]);
        }
        return result;
    }

    private static String placeholderFor(int index) {
        return PLACEHOLDER_PREFIX + index + "\u0000";
    }

    private static String stripBraceBlocks(String s) {
        Matcher m = INNERMOST_BRACE_BLOCK.matcher(s);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            sb.append(s, last, m.start());
            String inner = m.group(1);
            // Drop injected Solr local params ("!...") and any block that still contains a
            // placeholder (an attacker-supplied wrapper around a whitelisted internal block).
            // Other "{foo:bar}" style groups have their braces stripped but the content preserved.
            if (!inner.startsWith("!") && !inner.contains(PLACEHOLDER_PREFIX)) {
                sb.append(inner);
            }
            last = m.end();
        }
        sb.append(s, last, s.length());
        return sb.toString();
    }

    /**
     *
     * @param fieldName Solr field name possibly containing a language suffix
     * @return fieldName without language suffix
     * @should strip language suffix
     * @should return field name unchanged if no language suffix present
     */
    public static String getBaseFieldName(String fieldName) {
        if (StringUtils.isNotBlank(fieldName)) {
            // Use pre-compiled pattern instead of String.replaceAll() to avoid per-call Pattern.compile()
            return SUFFIX_LANGUAGE_PATTERN.matcher(fieldName).replaceAll("");
        }
        return fieldName;
    }

    /**
     *
     * @param fieldName Solr field name from which to extract the language code
     * @return language part of fieldName
     * @should return language code from field name
     * @should return null if no language suffix present
     */
    public static String getLanguage(String fieldName) {
        if (StringUtils.isNotBlank(fieldName)) {
            // Use pre-compiled pattern instead of Pattern.compile() on every call
            Matcher matcher = SUFFIX_LANGUAGE_PATTERN.matcher(fieldName);
            if (matcher.find()) {
                return matcher.group(1);
            }
            return null;
        }
        return null;
    }

    /**
     *
     * @param fieldName Solr field name from which to derive the locale
     * @return Locale based on the language part of fieldName
     */
    public static Locale getLocale(String fieldName) {
        String language = getLanguage(fieldName);
        if (StringUtils.isNotBlank(language)) {
            return Locale.forLanguageTag(language.toLowerCase()); //NOSONAR language is guaranteed non-null inside the StringUtils.isNotBlank guard
        }
        return null;
    }

    /**
     *
     * @param doc Solr document to extract metadata from
     * @param fieldNameFilter predicate to select which field names to include
     * @return Map
     */
    public static Map<String, List<IMetadataValue>> getTranslatedMetadata(SolrDocument doc, Function<String, Boolean> fieldNameFilter) {
        return getTranslatedMetadata(doc, new HashMap<>(), null, fieldNameFilter);
    }

    /**
     *
     * @param doc Solr document to extract metadata from
     * @param metadata existing metadata map to merge results into
     * @param documentLocale default locale to assign to non-language-coded fields
     * @param fieldNameFilter predicate to select which field names to include
     * @return Map
     */
    public static Map<String, List<IMetadataValue>> getTranslatedMetadata(SolrDocument doc, Map<String, List<IMetadataValue>> metadata,
            Locale documentLocale, Function<String, Boolean> fieldNameFilter) {
        // Every caller passes a document taken from a Solr response, which is never null
        List<String> fieldNames = doc.getFieldNames().stream().filter(fieldNameFilter::apply).toList(); //NOSONAR - doc is never null
        String docType = SolrTools.getBaseFieldName(SolrTools.getSingleFieldStringValue(doc, SolrConstants.LABEL));

        for (String fieldName : fieldNames) {
            List<String> values = SolrTools.getMetadataValues(doc, fieldName);
            String baseFieldName = fieldName;
            Locale locale = documentLocale;
            if (SolrTools.isLanguageCodedField(fieldName)) {
                baseFieldName = SolrTools.getBaseFieldName(fieldName);
                locale = SolrTools.getLocale(fieldName);
            } else if ("MD_VALUE".equals(fieldName)) {
                baseFieldName = docType;
                metadata.put("METADATA_TYPE", Collections.singletonList(ViewerResourceBundle.getTranslations(baseFieldName, true)));
            }
            for (String strValue : values) {
                int valueIndex = values.indexOf(strValue);
                List<IMetadataValue> existingValues = metadata.get(baseFieldName);
                IMetadataValue existingValue = existingValues == null || existingValues.size() <= valueIndex ? null : existingValues.get(valueIndex);
                if (existingValue == null) {
                    if (locale == null) {
                        IMetadataValue value =
                                new MultiLanguageMetadataValue(new HashMap<>(Map.of(MultiLanguageMetadataValue.DEFAULT_LANGUAGE, strValue)));
                        metadata.computeIfAbsent(baseFieldName, l -> new ArrayList<>()).add(value);
                    } else {
                        IMetadataValue value = new MultiLanguageMetadataValue(new HashMap<>(Map.of(locale.getLanguage(), strValue)));
                        metadata.computeIfAbsent(baseFieldName, l -> new ArrayList<>()).add(value);
                    }
                } else {
                    if (locale == null) {
                        existingValue.setValue(strValue);
                    } else {
                        existingValue.setValue(strValue, locale);
                    }
                }
            }
        }
        if (StringUtils.isNotBlank(docType) && metadata.containsKey(docType)) {
            metadata.put("MD_VALUE", metadata.get(docType));
        }
        return metadata;
    }

    /**
     *
     * @param doc Solr document from which to read the reference ID
     * @return Value of MD_REFID in doc, if available
     */
    public static String getReferenceId(SolrDocument doc) {
        String refId = getSingleFieldStringValue(doc, "MD_REFID");
        if (StringUtils.isBlank(refId)) {
            return getSingleFieldStringValue(doc, SolrConstants.IDDOC);
        }

        return refId;
    }
}
