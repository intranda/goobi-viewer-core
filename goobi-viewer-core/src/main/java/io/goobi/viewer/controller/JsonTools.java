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
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.jboss.weld.exceptions.IllegalArgumentException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import de.intranda.metadata.multilanguage.IMetadataValue;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.controller.json.JsonMetadataConfiguration;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.servlets.utils.ServletUtils;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrTools;

/**
 * Utility class providing JSON serialisation and deserialisation helpers.
 */
public final class JsonTools {

    private static final Logger logger = LogManager.getLogger(JsonTools.class);

    private static ObjectMapper mapper = new ObjectMapper();

    static {
        mapper.enable(DeserializationFeature.READ_ENUMS_USING_TO_STRING);
        mapper.enable(SerializationFeature.WRITE_ENUMS_USING_TO_STRING);
        mapper.disable(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES);

    }

    public static final String KEY_MESSAGE = "message";
    public static final String KEY_STATUS = "status";

    /**
     * Private constructor.
     */
    private JsonTools() {
    }

    /**
     * Returns a <code>JSONArray</code> containing JSON objects for every <code>SolrDocument</code> in the given result. Order remains the same as in
     * the result list.
     *
     * @param result Solr result list to serialize as JSON
     * @param expanded map of expanded child documents keyed by PI
     * @param request HTTP request used for access permission checks
     * @param languageToTranslate BCP 47 language tag for translating field names and values
     * @return a JSON array of record objects built from the Solr result list
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static JSONArray getRecordJsonArray(SolrDocumentList result, Map<String, SolrDocumentList> expanded, HttpServletRequest request,
            String languageToTranslate) throws IndexUnreachableException, PresentationException, DAOException, ViewerConfigurationException {
        JSONArray jsonArray = new JSONArray();
        Locale locale = StringUtils.isBlank(languageToTranslate) ? null : Locale.forLanguageTag(languageToTranslate);
        ThumbnailHandler thumbs = BeanUtils.getImageDeliveryBean().getThumbs();

        for (SolrDocument doc : result) {
            String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);

            // If the user has no listing privilege for this record, skip it
            Collection<Object> requiredAccessConditions = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
            if (requiredAccessConditions != null && !requiredAccessConditions.isEmpty()) {
                Set<String> requiredAccessConditionSet = new HashSet<>();
                for (Object o : requiredAccessConditions) {
                    requiredAccessConditionSet.add((String) o);
                }
                boolean access = AccessConditionUtils.checkAccessPermission(requiredAccessConditionSet, IPrivilegeHolder.PRIV_LIST,
                        "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi, request).isGranted();
                if (!access) {
                    logger.trace("User may not list {}", pi);
                    continue;
                }
            }

            try {
                JSONObject object = getAsJson(doc, locale);

                if (expanded != null && expanded.containsKey(pi)) {
                    JSONArray array = new JSONArray();
                    for (SolrDocument childDoc : expanded.get(pi)) {
                        JSONObject child = getAsJson(childDoc, locale);
                        array.put(child);
                    }
                    object.put("children", array);
                }

                jsonArray.put(object);
            } catch (JsonProcessingException e) {
                logger.error("Error writing document to json", e);
                JSONObject jsonObj = getRecordJsonObject(doc, ServletUtils.getServletPathWithHostAsUrlFromRequest(request), thumbs);
                jsonArray.put(jsonObj);
            }

        }

        return jsonArray;
    }

    /**
     * @param doc Solr document to serialize
     * @param locale locale for translating field names and values, or null for no translation
     * @return Given Solr doc as {@link JSONObject}
     * @throws JsonProcessingException if JSON cannot be parsed or generated
     */
    public static JSONObject getAsJson(SolrDocument doc, Locale locale) throws JsonProcessingException {
        String json = mapper.writeValueAsString(doc);
        JSONObject object = new JSONObject(json);
        if (locale != null) {
            object = translateJSONObject(locale, object);
        }
        return object;
    }

    public static String getAsJson(Object object) throws JsonProcessingException {
        return mapper.writeValueAsString(object);
    }

    /**
     * Escapes serialized JSON so that it can be embedded in an HTML {@code <script>} element. JSON serializers such as Jackson do not escape
     * {@code <}, {@code >} or {@code /}, so a string value containing {@code </script>} would end the script element. The characters {@code &},
     * {@code <} and {@code >} and the line and paragraph separators U+2028 and U+2029 are replaced by their JSON unicode escape sequences, which
     * keeps the JSON value unchanged when the script parses it. HTML entities must not be used here, as they are not decoded inside a script
     * element.
     *
     * @param json serialized JSON
     * @return json with the characters above escaped; null if json is null
     * @should escape markup characters
     * @should escape line and paragraph separators
     * @should leave other content unchanged
     * @should return null if json is null
     */
    public static String escapeForScriptElement(String json) {
        if (json == null) {
            return null;
        }
        return json.replace("&", "\\u0026")
                .replace("<", "\\u003c")
                .replace(">", "\\u003e")
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029");
    }

    /**
     *
     * @param <T> target type to deserialize into
     * @param json JSON string to deserialize
     * @param clazz target class to deserialize into
     * @return T
     * @throws IOException if an I/O error occurs
     */
    public static <T> T getAsObject(String json, Class<T> clazz) throws IOException {
        try (JsonParser parser = mapper.createParser(json)) {
            return parser.readValueAs(clazz);
        }
    }

    /**
     *
     * @param value object to convert to a JSON-compatible type
     * @return {@link Object}
     */
    public static Object getAsObjectForJson(final Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String) {
            return value;
        } else if (value instanceof IMetadataValue metadataValue && metadataValue.getNumberOfUniqueTranslations() == 1) {
            return metadataValue.getValue().map(v -> escapeHtml(v)).orElse("");
        } else {
            Object val = value;
            try {
                if (val instanceof String) {
                    val = escapeHtml((String) val);
                }
                String s = getAsJson(value);
                if (StringUtils.isBlank(s)) {
                    return null;
                } else if (s.startsWith("{")) {
                    return new JSONObject(s);
                } else if (s.matches("(?i)true|false")) {
                    return Boolean.parseBoolean(s);
                } else if (s.matches("\\d+")) {
                    return Long.parseLong(s);
                } else if (s.matches("[\\d.]+")) {
                    return Double.parseDouble(s);
                } else {
                    return s;
                }
            } catch (JsonProcessingException e) {
                return val.toString();
            }
        }
    }

    private static String escapeHtml(String s) {
        return s.replace("'", "&#39;").replace("\"", "&quot;");

    }

    /**
     * @param locale locale to translate field names and string values to
     * @param object JSON object whose keys and string values to translate
     * @return object translated to locale
     */
    public static JSONObject translateJSONObject(Locale locale, final JSONObject object) {
        JSONObject trObject = new JSONObject();
        String[] names = JSONObject.getNames(object);
        for (String name : names) {
            Object value = object.get(name);
            String trName = Messages.translate(name, locale);
            Object trValue;
            if (value instanceof String s) {
                trValue = Messages.translate(s, locale);
            } else {
                trValue = value;
            }
            trObject.put(trName, trValue);
        }

        return trObject;
    }

    /**
     * JSON array of records grouped by their import date.
     *
     * @param result Solr result list to group by import date
     * @param request HTTP request used for access permission checks
     * @return a JSON array of record objects grouped by import date
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static JSONArray getDateCentricRecordJsonArray(SolrDocumentList result, HttpServletRequest request)
            throws IndexUnreachableException, PresentationException, DAOException, ViewerConfigurationException {
        JSONArray jsonArray = new JSONArray();

        JSONArray jsonArrayUngrouped = new JSONArray();
        ThumbnailHandler thumbs = BeanUtils.getImageDeliveryBean().getThumbs();
        for (SolrDocument doc : result) {
            String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);

            // If the user has no listing privilege for this record, skip it
            Collection<Object> requiredAccessConditions = doc.getFieldValues(SolrConstants.ACCESSCONDITION);
            if (requiredAccessConditions != null && !requiredAccessConditions.isEmpty()) {
                Set<String> requiredAccessConditionSet = new HashSet<>();
                for (Object o : requiredAccessConditions) {
                    requiredAccessConditionSet.add((String) o);
                }
                boolean access = AccessConditionUtils.checkAccessPermission(requiredAccessConditionSet, IPrivilegeHolder.PRIV_LIST,
                        "+" + SolrConstants.PI_TOPSTRUCT + ":" + pi, request).isGranted();
                if (!access) {
                    logger.debug("User may not list {}", pi);
                    continue;
                }
            }

            JSONObject jsonObj = getRecordJsonObject(doc, ServletUtils.getServletPathWithHostAsUrlFromRequest(request), thumbs);
            jsonArrayUngrouped.put(jsonObj);
        }

        // Group records by their import date
        String currentDateString = null;
        JSONObject currentDateJsonObject = null;
        for (int i = 0; i < jsonArrayUngrouped.length(); ++i) {
            JSONObject jsonObject = (JSONObject) jsonArrayUngrouped.get(i);
            //            logger.debug(jsonObject.toString());
            try {
                Long dateCreatedTimestamp = (Long) jsonObject.get("dateCreated");
                String dateString =
                        DateTools.format(DateTools.getLocalDateTimeFromMillis(dateCreatedTimestamp, false), DateTools.FORMATTERISO8601DATE, false);
                if (currentDateJsonObject == null || !dateString.equals(currentDateString)) {
                    currentDateString = dateString;
                    currentDateJsonObject = new JSONObject();
                    currentDateJsonObject.put("date", dateString);
                    jsonArray.put(currentDateJsonObject);
                }
                currentDateJsonObject.put("entry" + i, jsonObject);
            } catch (JSONException e) {
                logger.warn("{} has no {} value.", jsonObject.get("id"), SolrConstants.DATECREATED);
            }
        }

        return jsonArray;
    }

    /**
     * Creates a single <code>JSONObject</code> with metadata for the given record <code>SolrDocument</code>.
     *
     * @param doc Solr document containing record metadata
     * @param rootUrl base URL used to construct the record page URL
     * @param thumbs handler for generating thumbnail URLs
     * @return a JSON object containing metadata for the given Solr document
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should add all metadata
     */
    public static JSONObject getRecordJsonObject(SolrDocument doc, String rootUrl, ThumbnailHandler thumbs) throws ViewerConfigurationException {
        return getRecordJsonObject(doc, rootUrl, null, thumbs);
    }

    /**
     * Creates a single <code>JSONObject</code> with metadata for the given record <code>SolrDocument</code>.
     *
     * @param doc Solr document containing record metadata
     * @param rootUrl base URL used to construct the record page URL
     * @param language language code for title field selection
     * @param thumbs handler for generating thumbnail URLs
     * @return a JSON object containing metadata for the given Solr document
     * @should add all metadata
     */
    public static JSONObject getRecordJsonObject(SolrDocument doc, String rootUrl, String language, ThumbnailHandler thumbs) {
        JSONObject jsonObj = new JSONObject();

        String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
        String fileName = (String) doc.getFieldValue(SolrConstants.THUMBNAIL);
        String docStructType = (String) doc.getFieldValue(SolrConstants.DOCSTRCT);
        StringBuilder sbThumbnailUrl = new StringBuilder(250);
        StringBuilder sbMediumImage = new StringBuilder(250);
        try {
            StructElement ele = new StructElement("dummy", doc);
            if (thumbs != null) {
                sbThumbnailUrl.append(thumbs.getThumbnailUrl(ele, 100, 120));
                sbMediumImage.append(thumbs.getThumbnailUrl(ele, 600, 500));
            }
        } catch (IndexUnreachableException e) {
            logger.error("Unable to reach index for thumbnail creation");
        }

        jsonObj.put("id", pi);
        Object title = doc.getFieldValue(SolrConstants.TITLE);
        if (title == null && StringUtils.isNotEmpty(language)) {
            title = doc.getFieldValue(SolrConstants.TITLE + SolrConstants.MIDFIX_LANG + language.toUpperCase());
        }
        if (title == null) {
            title = doc.getFieldValue(SolrConstants.LABEL);
        }
        jsonObj.put("title", title);
        jsonObj.put("dateCreated", doc.getFirstValue(SolrConstants.DATECREATED));
        jsonObj.put("collection", doc.getFieldValue(SolrConstants.DC));
        if (StringUtils.isNotEmpty(fileName)) {
            jsonObj.put("thumbnailUrl", sbThumbnailUrl.toString());
            jsonObj.put("mediumimage", sbMediumImage.toString());
        }

        String docType = (String) doc.getFieldValue(SolrConstants.DOCTYPE);
        boolean isAnchor = SolrTools.isAnchor(doc);
        PageType pageType = PageType.determinePageType(docStructType, (String) doc.getFieldValue(SolrConstants.MIMETYPE),
                isAnchor || DocType.GROUP.name().equals(docType), StringUtils.isNotEmpty(fileName), false);

        String url = new StringBuilder().append(rootUrl)
                .append('/')
                .append(DataManager.getInstance().getUrlBuilder().buildPageUrl(pi, 1, "LOG_0000", pageType, true))
                .toString();
        jsonObj.put("url", url);

        // Load remaining fields from config
        JsonMetadataConfiguration config = DataManager.getInstance().getConfiguration().getWebApiFields("_DEFAULT");
        if (config != null) {
            for (Map<String, String> fieldConfig : config.getFields()) {
                if (StringUtils.isEmpty(fieldConfig.get("jsonField")) || StringUtils.isEmpty(fieldConfig.get("solrField"))) {
                    continue;
                }
                if ("true".equals(fieldConfig.get("multivalue"))) {
                    Collection<Object> values = doc.getFieldValues(fieldConfig.get("solrField"));
                    if (values != null) {
                        jsonObj.put(fieldConfig.get("jsonField"), values);
                    }
                } else {
                    jsonObj.put(fieldConfig.get("jsonField"), doc.getFirstValue(fieldConfig.get("solrField")));
                }
            }
        }

        // logger.trace("jsonObject of pi " + pi + " : " +jsonObj); //NOSONAR Debug
        return jsonObj;
    }

    /**
     *
     * @param json JSON string
     * @return Version information as a single line string
     * @should return notAvailableKey if json invalid
     * @should concatenate application version build date and git revision from JSON into single line
     */
    public static String formatVersionString(String json) {
        final String notAvailableKey = "admin__dashboard_versions_not_available";

        if (StringUtils.isEmpty(json)) {
            return notAvailableKey;
        }

        try {
            JSONObject jsonObj = new JSONObject(json);
            return jsonObj.getString("application") + " " + jsonObj.getString("version")
                    + " " + jsonObj.getString("build-date")
                    + " " + jsonObj.getString("git-revision");
        } catch (JSONException e) {
            logger.warn(e.getMessage());
            return notAvailableKey;
        }
    }

    /**
     *
     * @param json JSON string
     * @return Only version number and git hash as a single line string
     * @should return notAvailableKey if json invalid
     * @should return version and git revision in short format from JSON
     */
    public static String shortFormatVersionString(String json) {
        final String notAvailableKey = "admin__dashboard_versions_not_available";

        if (StringUtils.isEmpty(json)) {
            return notAvailableKey;
        }

        try {
            JSONObject jsonObj = new JSONObject(json);
            return jsonObj.getString("version") + " (" + jsonObj.getString("git-revision") + ")";
        } catch (JSONException e) {
            logger.warn(e.getMessage());
            return notAvailableKey;
        }
    }

    /**
     *
     * @param json JSON version string from a component endpoint
     * @return {@link String} containing value of "version" from json
     */
    public static String getVersion(String json) {
        return getValue(json, "version");
    }

    /**
     *
     * @param json JSON version string from a component endpoint
     * @return {@link String} containing value of "git-revision" from json
     */
    public static String getGitRevision(String json) {
        return getValue(json, "git-revision");
    }

    /**
     *
     * @param json JSON version string from a component endpoint
     * @param field key to look up in the JSON object
     * @return {@link String} containg value of field form json
     */
    static String getValue(String json, String field) {
        final String notAvailableKey = "admin__dashboard_versions_not_available";

        if (StringUtils.isEmpty(json)) {
            return notAvailableKey;
        }

        try {
            JSONObject jsonObj = new JSONObject(json);
            return jsonObj.getString(field);
        } catch (JSONException e) {
            logger.warn(e.getMessage());
            return notAvailableKey;
        }
    }

    /**
     * Returns the string value of the given key in the json object or within another json object nested somewhere within the original object. If the
     * key is not found anywhere within the object, an empty string is returned. If the value to the key is anything other than a string, a
     * stringified version of the object is returned. This method cannot parse arrays within array. If the key is within that, an empty string is also
     * returned
     * 
     * @param json The json object to parse
     * @param key the key to find
     * @return a {@link String}. May be empty if the key is not found
     * @should return gotcha for given input
     */
    public static String getNestedValue(JSONObject json, String key) {
        boolean found = json.has(key);
        Iterator<String> keys;
        String nextKey;
        if (!found) {
            keys = json.keys();
            while (keys.hasNext()) {
                nextKey = (String) keys.next();
                if (json.get(nextKey) instanceof JSONObject) {
                    String foundValue = getNestedValue(json.getJSONObject(nextKey), key);
                    if (StringUtils.isNotBlank(foundValue)) {
                        return foundValue;
                    }
                } else if (json.get(nextKey) instanceof JSONArray) {
                    JSONArray jsonArray = json.getJSONArray(nextKey);
                    for (Object entry : jsonArray) {
                        if (entry instanceof JSONObject object) {
                            String foundValue = getNestedValue(object, key);
                            if (StringUtils.isNotBlank(foundValue)) {
                                return foundValue;
                            }
                        }
                    }
                }
            }
            return "";
        }
        return json.get(key).toString();
    }

    /**
     * 
     * @param doc Solr doc containing the source metadata
     * @param fields Field mappings
     * @return {@link JSONObject}
     * @should map Solr fields and constant values to JSON object according to field mapping config
     * @should throw IllegalArgumentException if args missing
     */
    public static JSONObject createJsonObjectFromSolrDoc(SolrDocument doc, List<Map<String, String>> fields) {
        if (doc == null) {
            throw new IllegalArgumentException("doc may not be null");
        }
        if (fields == null) {
            throw new IllegalArgumentException("fields may not be null");
        }

        JSONObject ret = new JSONObject();
        for (Map<String, String> fieldConfig : fields) {
            if (StringUtils.isEmpty(fieldConfig.get("jsonField"))) {
                logger.warn("jsonField attribute missing!");
                continue;
            }
            if (StringUtils.isNotEmpty(fieldConfig.get("constantValue"))) {
                ret.put(fieldConfig.get("jsonField"), fieldConfig.get("constantValue"));
            } else if ("true".equals(fieldConfig.get("multivalue"))) {
                Collection<Object> values = doc.getFieldValues(fieldConfig.get("solrField"));
                if (values != null) {
                    ret.put(fieldConfig.get("jsonField"), values);
                }
            } else {
                Object value = doc.getFirstValue(fieldConfig.get("solrField"));
                if (value != null) {
                    ret.put(fieldConfig.get("jsonField"), value);
                }
            }
        }

        return ret;
    }
}