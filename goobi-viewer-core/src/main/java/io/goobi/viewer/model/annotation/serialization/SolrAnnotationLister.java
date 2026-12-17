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
package io.goobi.viewer.model.annotation.serialization;

import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ACCESSCONDITION;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_CAMPAIGN_ID;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_CREATOR_ID;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_GENERATOR;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_ID;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_JSON;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_MOTIVATION;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_QUESTION_ID;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_STATUS;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ANNOTATION_TEXT;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.DATECREATED;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.DATEUPDATED;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.DOCTYPE;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.DOCTYPE_ANNOTATION;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.ORDER;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.PI_TOPSTRUCT;
import static de.intranda.api.annotation.wa.index.AnnotationIndexFields.STATUS_PUBLISHED;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.response.FacetField;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;

import com.fasterxml.jackson.core.JsonProcessingException;

import de.intranda.api.annotation.wa.WebAnnotation;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.AnnotationGenerators;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Lists annotations from the ANNOTATION documents of the search index. The annotation itself is read from the stored WebAnnotation JSON
 * ({@code ANNOTATION_JSON}).
 *
 * @param <T> the type of annotation to list
 */
public class SolrAnnotationLister<T extends PersistentAnnotation> implements AnnotationLister<T> {

    private static final Logger logger = LogManager.getLogger(SolrAnnotationLister.class);

    private static final List<String> FIELDS = List.of(ANNOTATION_JSON, PI_TOPSTRUCT, ORDER, ACCESSCONDITION);
    private static final String NULL_VALUE = "NULL";
    private static final String ASC = "asc";
    private static final String DESC = "desc";

    private final IndexAccess index;
    private final AnnotationConverter converter;
    private final Class<T> type;
    private final String baseQuery;
    private final boolean publishedOnly;
    private final boolean inheritAccessCondition;
    private IDAO dao;

    /**
     * @param index index access; null for unrestricted access to the index of the {@link DataManager}
     * @param converter converter used to read the stored annotations
     * @param type type of the listed annotations; annotations of other types are skipped
     * @param baseQuery query selecting the annotation documents to list
     * @param publishedOnly if true, only annotations with status PUBLISHED are listed
     */
    SolrAnnotationLister(IndexAccess index, AnnotationConverter converter, Class<T> type, String baseQuery, boolean publishedOnly) {
        this(index, converter, type, baseQuery, publishedOnly, false);
    }

    /**
     * @param index index access; null for unrestricted access to the index of the {@link DataManager}
     * @param converter converter used to read the stored annotations
     * @param type type of the listed annotations; annotations of other types are skipped
     * @param baseQuery query selecting the annotation documents to list
     * @param publishedOnly if true, only annotations with status PUBLISHED are listed
     * @param inheritAccessCondition if true, annotations without rights take the access condition of their index document (for display only,
     *            so that inherited conditions are not written back when annotations are edited)
     */
    SolrAnnotationLister(IndexAccess index, AnnotationConverter converter, Class<T> type, String baseQuery, boolean publishedOnly,
            boolean inheritAccessCondition) {
        this.index = index;
        this.converter = converter;
        this.type = type;
        this.baseQuery = baseQuery;
        this.publishedOnly = publishedOnly;
        this.inheritAccessCondition = inheritAccessCondition;
    }

    /**
     * @return a lister for all comments
     */
    public static SolrAnnotationLister<Comment> comments() {
        return new SolrAnnotationLister<>(null, new AnnotationConverter(), Comment.class, commentsQuery(), false);
    }

    /**
     * @return a lister for all campaign annotations
     */
    public static SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotations() {
        return new SolrAnnotationLister<>(null, new AnnotationConverter(), CrowdsourcingAnnotation.class, campaignAnnotationsQuery(), false);
    }

    /**
     * @return a lister for the annotations the viewer manages per user: campaign annotations and annotations of deleted campaign questions
     */
    public static SolrAnnotationLister<CrowdsourcingAnnotation> userContributions() {
        return new SolrAnnotationLister<>(null, new AnnotationConverter(), CrowdsourcingAnnotation.class, userContributionsQuery(), false);
    }

    /**
     * Annotations exported for a deleted campaign question have no campaign id; they are recognized by their generator.
     *
     * @return query selecting campaign annotations and annotations of deleted campaign questions
     * @should select campaign annotations and annotations of deleted campaign questions
     */
    public static String userContributionsQuery() {
        return "+" + DOCTYPE + ":" + DOCTYPE_ANNOTATION + " +(" + ANNOTATION_CAMPAIGN_ID + ":[* TO *] " + ANNOTATION_GENERATOR + ":"
                + quote(AnnotationGenerators.DELETED_CAMPAIGN_QUESTION.toString()) + ")";
    }

    /**
     * @return a lister for all annotations that are not comments, for display
     * @should list all non-comment annotations
     */
    public static SolrAnnotationLister<CrowdsourcingAnnotation> displayAnnotations() {
        return new SolrAnnotationLister<>(null, new AnnotationConverter(), CrowdsourcingAnnotation.class, displayAnnotationsQuery(), false, true);
    }

    /**
     * @return query selecting all annotation documents except comments
     * @should select all annotations except comments
     */
    public static String displayAnnotationsQuery() {
        return "+" + DOCTYPE + ":" + DOCTYPE_ANNOTATION + " -" + ANNOTATION_GENERATOR + ":" + quote(AnnotationGenerators.COMMENTS.toString());
    }

    /**
     * @return a copy of this lister which only lists published annotations
     */
    public SolrAnnotationLister<T> publishedOnly() {
        return new SolrAnnotationLister<>(index, converter, type, baseQuery, true, inheritAccessCondition).withDao(dao);
    }

    public String getBaseQuery() {
        return baseQuery;
    }

    Class<T> getAnnotationType() {
        return type;
    }

    boolean isInheritAccessCondition() {
        return inheritAccessCondition;
    }

    static String commentsQuery() {
        return "+" + DOCTYPE + ":" + DOCTYPE_ANNOTATION + " +" + ANNOTATION_GENERATOR + ":" + quote(AnnotationGenerators.COMMENTS.toString());
    }

    /**
     * Campaign annotations are recognized by their campaign id, which the indexer extracts from the generator URI. Comments have none.
     *
     * @return query selecting all campaign annotation documents
     */
    public static String campaignAnnotationsQuery() {
        return "+" + DOCTYPE + ":" + DOCTYPE_ANNOTATION + " +" + ANNOTATION_CAMPAIGN_ID + ":[* TO *]";
    }

    /**
     * Use the given DAO instead of the one of the {@link DataManager} (for campaign lookups by title).
     *
     * @param dao the DAO to use
     * @return this
     */
    SolrAnnotationLister<T> withDao(IDAO dao) {
        this.dao = dao;
        return this;
    }

    private IDAO getDao() throws DAOException {
        return dao != null ? dao : DataManager.getInstance().getDao();
    }

    private IndexAccess getIndex() {
        // Display paths check the privilege to view each listed annotation through AnnotationAccess
        return index != null ? index : IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP);
    }

    // ---------------------------------------------------------------------------------------------------------------------------------------------
    // Methods replacing the DAO queries

    public List<T> getAnnotationsForWork(String pi) {
        return list(query(clause(PI_TOPSTRUCT, pi)), 0, null, null, false);
    }

    public long getAnnotationCountForWork(String pi) {
        return count(query(clause(PI_TOPSTRUCT, pi)));
    }

    public List<T> getAnnotationsForTarget(String pi, Integer page) {
        return getAnnotationsForTarget(pi, page, null);
    }

    public List<T> getAnnotationsForTarget(String pi, Integer page, String motivation) {
        List<String> clauses = new ArrayList<>(targetClauses(pi, page));
        if (StringUtils.isNotBlank(motivation)) {
            clauses.add(clause(ANNOTATION_MOTIVATION, motivation));
        }
        return list(query(clauses), 0, null, null, false);
    }

    public long getAnnotationCountForTarget(String pi, Integer page) {
        return count(query(targetClauses(pi, page)));
    }

    /**
     * @param campaign campaign whose current questions select the annotations
     * @param pi record identifier
     * @return the annotations of the current questions of the campaign on the record
     * @should return empty for campaign without questions
     * @should not return annotations of removed questions
     */
    public List<T> getAnnotationsForCampaignAndWork(Campaign campaign, String pi) {
        return getAnnotationsForCampaignAndTarget(campaign, pi, false, null);
    }

    /**
     * @param campaign campaign whose current questions select the annotations
     * @param pi record identifier
     * @param page page order; null for annotations on the record itself
     * @return the annotations of the current questions of the campaign on the target
     * @should query question id of campaign
     * @should query ids of all current questions
     */
    public List<T> getAnnotationsForCampaignAndTarget(Campaign campaign, String pi, Integer page) {
        return getAnnotationsForCampaignAndTarget(campaign, pi, true, page);
    }

    /**
     * Lists the annotations of the current questions of the given campaign. Annotations of questions which were removed from the campaign are not
     * listed, so that callers synchronizing the annotations of a campaign item do not touch them.
     */
    private List<T> getAnnotationsForCampaignAndTarget(Campaign campaign, String pi, boolean pageLevel, Integer page) {
        List<Long> questionIds = getQuestionIds(campaign);
        if (questionIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> clauses = new ArrayList<>();
        clauses.add("+" + anyOfIds(ANNOTATION_QUESTION_ID, questionIds));
        clauses.addAll(pageLevel ? targetClauses(pi, page) : List.of(clause(PI_TOPSTRUCT, pi)));
        return list(query(clauses), 0, null, null, false);
    }

    /**
     * Lists all annotations created by the given user. Unlike the other methods, errors of the search index are not swallowed, so that callers
     * which must process all annotations of a user (deleting or anonymizing a user) can abort.
     *
     * @param userId id of the creator
     * @return all annotations created by the given user
     * @throws PresentationException if the search index rejects the query
     * @throws IndexUnreachableException if the search index cannot be reached
     */
    public List<T> getAllAnnotationsForUserStrict(Long userId) throws PresentationException, IndexUnreachableException {
        return listStrict(query(creatorClause(userId)), null, 0, null, null, false);
    }

    public List<T> getAnnotationsForUser(Long userId, Integer maxResults, String sortField, boolean descending) {
        return list(query(creatorClause(userId)), 0, maxResults, sortField, descending);
    }

    /**
     * Lists annotations matching the given filters. Filter semantics as in the former SQL implementation: a key consisting of several sub keys
     * joined by '_' matches if any of the sub keys matches, several filters must all match.
     *
     * @param first index of the first annotation to return
     * @param pageSize maximum number of annotations to return
     * @param sortField field to sort by
     * @param descending true to sort descending
     * @param filters filters as map of (combined) key to value
     * @param targetPIs if not empty, only annotations on these records are returned
     * @return the matching annotations
     */
    public List<T> getAnnotations(int first, int pageSize, String sortField, boolean descending, Map<String, String> filters,
            Set<String> targetPIs) {
        return filterClauses(filters, null).map(clauses -> list(query(clauses), targetPIsFilterQueries(targetPIs), first, pageSize, sortField,
                descending)).orElse(Collections.emptyList());
    }

    /**
     * Counts annotations matching the given filters, see {@link #getAnnotations(int, int, String, boolean, Map, Set)}.
     *
     * @param filters filters as map of (combined) key to value
     * @param creatorId if not null, only annotations created by this user are counted
     * @param targetPIs if not empty, only annotations on these records are counted
     * @return the number of matching annotations
     */
    public long getAnnotationCount(Map<String, String> filters, Long creatorId, Set<String> targetPIs) {
        return filterClauses(filters, creatorId).map(clauses -> count(query(clauses), targetPIsFilterQueries(targetPIs))).orElse(0L);
    }

    /**
     * Lists annotations restricted by an additional filter query, e.g. the access filter of a request. Paging is done by Solr.
     *
     * @param first index of the first annotation to return
     * @param rows maximum number of annotations to return
     * @param sortField field to sort by
     * @param descending true to sort descending
     * @param filterQuery additional Solr filter query; blank for none
     * @return the matching annotations
     * @should apply filter query
     */
    public List<T> getFilteredAnnotations(int first, int rows, String sortField, boolean descending, String filterQuery) {
        return list(query(List.of()), filterQueries(filterQuery), first, rows, sortField, descending);
    }

    /**
     * Counts annotations restricted by an additional filter query, see {@link #getFilteredAnnotations(int, int, String, boolean, String)}.
     *
     * @param filterQuery additional Solr filter query; blank for none
     * @return the number of matching annotations
     * @should apply filter query
     */
    public long getFilteredAnnotationCount(String filterQuery) {
        return count(query(List.of()), filterQueries(filterQuery));
    }

    private static List<String> filterQueries(String filterQuery) {
        return StringUtils.isBlank(filterQuery) ? null : List.of(filterQuery.trim());
    }

    public List<Integer> getPagesWithAnnotations(String pi) {
        String query = query(List.of(clause(PI_TOPSTRUCT, pi), "+" + ORDER + ":[* TO *]"));
        try {
            QueryResponse response = getIndex().search(query, 0, IndexAccess.MAX_HITS, null, null, List.of(ORDER), null, null);
            return response.getResults()
                    .stream()
                    .map(doc -> doc.getFirstValue(ORDER))
                    .filter(Objects::nonNull)
                    .map(o -> o instanceof Number n ? n.intValue() : Integer.parseInt(o.toString()))
                    .distinct()
                    .sorted()
                    .toList();
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Error listing pages with annotations of {}: {}", pi, e.toString());
            return Collections.emptyList();
        }
    }

    public long getNumRecordsWithAnnotations(Long userId) {
        String query = userId != null ? query(creatorClause(userId)) : query(List.of());
        try {
            QueryResponse response = getIndex().searchFacetsAndStatistics(query, null, List.of(PI_TOPSTRUCT), 1, false);
            FacetField facet = response.getFacetField(PI_TOPSTRUCT);
            return facet != null ? facet.getValueCount() : 0;
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Error counting records with annotations: {}", e.toString());
            return 0;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------------------------------------
    // AnnotationLister

    @Override
    public List<T> getAllAnnotations() {
        return list(query(List.of()), 0, null, null, false);
    }

    @Override
    public long getTotalAnnotationCount() {
        return count(query(List.of()));
    }

    @Override
    public List<T> getAnnotations(int firstIndex, int items, String textQuery, List<String> motivations, List<Long> generators, List<Long> creators,
            String targetPi, Integer targetPage, String sortField, boolean sortDescending) {
        return listerClauses(textQuery, motivations, generators, creators, targetPi, targetPage)
                .map(clauses -> list(query(clauses), firstIndex, items, sortField, sortDescending))
                .orElse(Collections.emptyList());
    }

    @Override
    public long getAnnotationCount(String textQuery, List<String> motivations, List<Long> generators, List<Long> creators, String targetPi,
            Integer targetPage) {
        return listerClauses(textQuery, motivations, generators, creators, targetPi, targetPage).map(clauses -> count(query(clauses))).orElse(0L);
    }

    @Override
    public Optional<T> getAnnotation(String id) {
        try {
            AnnotationFileStore.checkAnnotationId(id);
        } catch (IllegalArgumentException e) {
            logger.debug("Invalid annotation id: {}", id);
            return Optional.empty();
        }
        return list(query(clause(ANNOTATION_ID, id)), 0, 1, null, false).stream().findFirst();
    }

    // ---------------------------------------------------------------------------------------------------------------------------------------------
    // Query building

    private String query(String clause) {
        return query(List.of(clause));
    }

    private String query(Collection<String> clauses) {
        StringBuilder sb = new StringBuilder(baseQuery);
        if (publishedOnly) {
            sb.append(" +").append(ANNOTATION_STATUS).append(':').append(STATUS_PUBLISHED);
        }
        for (String clause : clauses) {
            sb.append(' ').append(clause);
        }
        return sb.toString();
    }

    /**
     * @return a required clause matching the exact value in the given field
     */
    private static String clause(String field, String value) {
        return "+" + field + ":" + quote(value);
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /**
     * @return a required clause matching annotations created by the given user (by id, independent of the host in the creator URI)
     */
    private static String creatorClause(Long userId) {
        return "+" + ANNOTATION_CREATOR_ID + ":" + Objects.requireNonNull(userId, "userId");
    }

    /**
     * @return a clause matching any of the given ids in the given numeric field
     */
    private static String anyOfIds(String field, Collection<Long> ids) {
        List<Long> values = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (values.size() == 1) {
            return field + ":" + values.get(0);
        }
        return field + ":(" + values.stream().map(String::valueOf).collect(Collectors.joining(" ")) + ")";
    }

    private static String anyOf(String field, Collection<String> values) {
        return field + ":(" + values.stream().map(SolrAnnotationLister::quote).collect(Collectors.joining(" ")) + ")";
    }

    private static String missing(String field) {
        // a purely negative sub query matches nothing, hence the *:*
        return "(*:* -" + field + ":[* TO *])";
    }

    private static List<String> targetClauses(String pi, Integer page) {
        return List.of(clause(PI_TOPSTRUCT, pi), page != null ? "+" + ORDER + ":" + page : "-" + ORDER + ":[* TO *]");
    }

    private static List<Long> getQuestionIds(Campaign campaign) {
        if (campaign == null || campaign.getQuestions() == null) {
            return Collections.emptyList();
        }
        return campaign.getQuestions().stream().filter(Objects::nonNull).map(Question::getId).filter(Objects::nonNull).toList();
    }

    /**
     * @return the clauses for the {@link AnnotationLister} parameters; empty if no annotation can match
     */
    private Optional<List<String>> listerClauses(String textQuery, List<String> motivations, List<Long> generators, List<Long> creators,
            String targetPi, Integer targetPage) {
        List<String> clauses = new ArrayList<>();
        if (StringUtils.isNotBlank(textQuery)) {
            clauses.add("+" + ANNOTATION_TEXT + ":(" + ClientUtils.escapeQueryChars(textQuery) + ")");
        }
        if (motivations != null && !motivations.isEmpty()) {
            clauses.add("+" + anyOf(ANNOTATION_MOTIVATION, motivations));
        }
        if (generators != null && !generators.isEmpty()) {
            // generators are question ids
            if (generators.stream().allMatch(Objects::isNull)) {
                return Optional.empty();
            }
            clauses.add("+" + anyOfIds(ANNOTATION_QUESTION_ID, generators));
        }
        if (creators != null && !creators.isEmpty()) {
            if (creators.stream().allMatch(Objects::isNull)) {
                return Optional.empty();
            }
            clauses.add("+" + anyOfIds(ANNOTATION_CREATOR_ID, creators));
        }
        if (StringUtils.isNotBlank(targetPi)) {
            clauses.add(clause(PI_TOPSTRUCT, targetPi));
        }
        if (targetPage != null) {
            clauses.add("+" + ORDER + ":" + targetPage);
        }
        return Optional.of(clauses);
    }

    /**
     * Builds the clauses for a filter map. See {@link #getAnnotations(int, int, String, boolean, Map, Set)}.
     *
     * @return the clauses; empty if no annotation can match
     */
    private Optional<List<String>> filterClauses(Map<String, String> filters, Long creatorId) {
        List<String> clauses = new ArrayList<>();
        if (filters != null) {
            for (Map.Entry<String, String> entry : filters.entrySet()) {
                if (StringUtils.isBlank(entry.getValue())) {
                    continue;
                }
                List<String> alternatives = new ArrayList<>();
                for (String subKey : entry.getKey().split("_")) {
                    filterClause(subKey, entry.getValue()).ifPresent(alternatives::add);
                }
                if (alternatives.isEmpty()) {
                    // no sub key can match
                    return Optional.empty();
                }
                clauses.add("+(" + String.join(" ", alternatives) + ")");
            }
        }
        if (creatorId != null) {
            clauses.add(creatorClause(creatorId));
        }
        return Optional.of(clauses);
    }

    /**
     * Builds the filter query restricting the results to the given records. Uses the terms query parser, because a boolean query with one clause
     * per record fails beyond Solr's maxBooleanClauses (default 1024), and comment groups may contain many more records. The terms parser separates
     * values by comma (only <code>{!terms f=PI_TOPSTRUCT}</code> without further local params passes {@link io.goobi.viewer.solr.SolrTools#cleanUpQuery(String)}),
     * so identifiers containing a comma are matched by an additional phrase clause.
     *
     * @param targetPIs record identifiers; null or empty for no restriction
     * @return the filter queries (empty list or a single filter query)
     */
    static List<String> targetPIsFilterQueries(Collection<String> targetPIs) {
        if (targetPIs == null || targetPIs.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> plain = targetPIs.stream().filter(pi -> !pi.contains(",")).toList();
        List<String> withComma = targetPIs.stream().filter(pi -> pi.contains(",")).toList();
        String terms = plain.isEmpty() ? null : "{!terms f=" + PI_TOPSTRUCT + "}" + String.join(",", plain);
        if (withComma.isEmpty()) {
            return List.of(terms);
        }
        String commaClause = anyOf(PI_TOPSTRUCT, withComma);
        if (terms == null) {
            return List.of(commaClause);
        }
        return List.of(commaClause + " OR _query_:" + quote(terms));
    }

    /**
     * @return the query clause for a single filter key; empty if the filter cannot match anything (or the key is unknown)
     */
    private Optional<String> filterClause(String key, String value) {
        boolean isNull = NULL_VALUE.equals(value);
        switch (key) {
            case "creatorId":
            case "reviewerId":
                // reviewers are not stored in annotations; reviewerId also filters by creator
                if (isNull) {
                    // means "not created by a viewer user": also matches external annotations and creator URIs not recognized as viewer users
                    return Optional.of(missing(ANNOTATION_CREATOR_ID));
                }
                try {
                    return Optional.of(ANNOTATION_CREATOR_ID + ":" + Long.parseLong(value));
                } catch (NumberFormatException e) {
                    return Optional.empty();
                }
            case "generatorId":
                if (isNull) {
                    // kept unchanged; practically never matches, since the base query already requires a generator or campaign id
                    return Optional.of(missing(ANNOTATION_GENERATOR));
                }
                // generatorId filters by campaign id
                try {
                    return Optional.of(ANNOTATION_CAMPAIGN_ID + ":" + Long.parseLong(value));
                } catch (NumberFormatException e) {
                    return Optional.empty();
                }
            case "campaign":
                try {
                    String search = value.toUpperCase(Locale.ROOT);
                    List<Long> campaignIds = new ArrayList<>();
                    for (Campaign campaign : getDao().getAllCampaigns()) {
                        boolean matches = campaign.getTranslations()
                                .stream()
                                .anyMatch(t -> "title".equals(t.getTag()) && t.getTranslationValue() != null
                                        && t.getTranslationValue().toUpperCase(Locale.ROOT).contains(search));
                        if (matches && campaign.getId() != null) {
                            campaignIds.add(campaign.getId());
                        }
                    }
                    return campaignIds.isEmpty() ? Optional.empty() : Optional.of(anyOfIds(ANNOTATION_CAMPAIGN_ID, campaignIds));
                } catch (DAOException e) {
                    logger.error("Error loading campaigns: {}", e.toString());
                    return Optional.empty();
                }
            case "motivation":
                return Optional.of(isNull ? missing(ANNOTATION_MOTIVATION) : ANNOTATION_MOTIVATION + ":" + quote(value));
            case "targetPI":
                return Optional.of(isNull ? missing(PI_TOPSTRUCT) : PI_TOPSTRUCT + ":*" + ClientUtils.escapeQueryChars(value) + "*");
            case "body":
                return Optional.of(isNull ? missing(ANNOTATION_TEXT) : ANNOTATION_TEXT + ":(" + ClientUtils.escapeQueryChars(value) + ")");
            default:
                logger.debug("Unsupported annotation filter key: {}", key);
                return Optional.empty();
        }
    }

    private static List<StringPair> sortFields(String sortField, boolean descending) {
        List<StringPair> ret = new ArrayList<>();
        if (StringUtils.isNotBlank(sortField)) {
            for (String field : sortField.split("_")) {
                String solrField = switch (field) {
                    case "annotationId" -> ANNOTATION_ID;
                    case "dateCreated" -> DATECREATED;
                    case "dateModified" -> DATEUPDATED;
                    case "targetPI" -> PI_TOPSTRUCT;
                    case "targetPageOrder" -> ORDER;
                    default -> null;
                };
                if (solrField != null) {
                    ret.add(new StringPair(solrField, descending ? DESC : ASC));
                }
            }
        }
        if (ret.isEmpty()) {
            ret.add(new StringPair(DATECREATED, ASC));
        }
        return ret;
    }

    // ---------------------------------------------------------------------------------------------------------------------------------------------
    // Query execution

    private List<T> list(String query, int first, Integer rows, String sortField, boolean descending) {
        return list(query, null, first, rows, sortField, descending);
    }

    private List<T> list(String query, List<String> filterQueries, int first, Integer rows, String sortField, boolean descending) {
        try {
            return listStrict(query, filterQueries, first, rows, sortField, descending);
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Error listing annotations with query {}: {}", query, e.toString());
            return Collections.emptyList();
        }
    }

    private List<T> listStrict(String query, List<String> filterQueries, int first, Integer rows, String sortField, boolean descending)
            throws PresentationException, IndexUnreachableException {
        int useRows = rows != null ? rows : IndexAccess.MAX_HITS;
        QueryResponse response = getIndex().search(query, first, useRows, sortFields(sortField, descending), null, FIELDS, filterQueries, null);
        List<T> ret = new ArrayList<>();
        for (SolrDocument doc : response.getResults()) {
            toAnnotation(doc).ifPresent(ret::add);
        }
        return ret;
    }

    private long count(String query) {
        return count(query, null);
    }

    private long count(String query, List<String> filterQueries) {
        try {
            return getIndex().search(query, 0, 0, null, null, List.of(ANNOTATION_ID), filterQueries, null).getResults().getNumFound();
        } catch (PresentationException | IndexUnreachableException e) {
            logger.error("Error counting annotations with query {}: {}", query, e.toString());
            return 0;
        }
    }

    private Optional<T> toAnnotation(SolrDocument doc) {
        Object json = doc.getFirstValue(ANNOTATION_JSON);
        String pi = (String) doc.getFirstValue(PI_TOPSTRUCT);
        Object order = doc.getFirstValue(ORDER);
        try {
            WebAnnotation wa = converter.getMapper().readValue(String.valueOf(json), WebAnnotation.class);
            Integer page = order instanceof Number n ? Integer.valueOf(n.intValue()) : null;
            PersistentAnnotation annotation = converter.getAsPersistentAnnotation(wa, pi, page);
            if (inheritAccessCondition && StringUtils.isBlank(annotation.getAccessCondition())) {
                // rights are not stored with annotations of the crowdsourcing module; the indexer sets the access condition from page or work
                Object accessCondition = doc.getFirstValue(ACCESSCONDITION);
                if (accessCondition != null) {
                    annotation.setAccessCondition(String.valueOf(accessCondition));
                }
            }
            if (type.isInstance(annotation)) {
                return Optional.of(type.cast(annotation));
            }
            logger.warn("Annotation {} of {} is a {}, expected {}. Skipping it.", annotation.getAnnotationId(), pi,
                    annotation.getClass().getSimpleName(), type.getSimpleName());
        } catch (JsonProcessingException | IllegalArgumentException e) {
            // a broken index document must not break the listing (errors of the resource deserializers are wrapped by Jackson; an id without
            // path segment throws IllegalArgumentException)
            logger.warn("Cannot read annotation document of {}: {}", pi, e.toString());
        }
        return Optional.empty();
    }
}
