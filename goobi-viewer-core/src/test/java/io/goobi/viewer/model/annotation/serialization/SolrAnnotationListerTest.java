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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import de.intranda.api.annotation.AgentType;
import de.intranda.api.annotation.wa.Agent;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.annotation.wa.index.AnnotationIndexFields;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.AnnotationGenerators;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.SolrTools;

class SolrAnnotationListerTest extends AbstractTest {

    private SolrSearchIndex index;
    private AnnotationConverter converter;
    private SolrAnnotationLister<Comment> comments;
    private SolrAnnotationLister<CrowdsourcingAnnotation> campaignAnnotations;
    private SolrDocumentList results;

    @BeforeEach
    void setUpLister() throws Exception {
        index = mock(SolrSearchIndex.class);
        converter = new AnnotationConverter(new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl()));
        comments = new SolrAnnotationLister<>(index, converter, Comment.class, SolrAnnotationLister.commentsQuery(), false);
        campaignAnnotations =
                new SolrAnnotationLister<>(index, converter, CrowdsourcingAnnotation.class, SolrAnnotationLister.campaignAnnotationsQuery(), false);
        results = new SolrDocumentList();
        QueryResponse response = mock(QueryResponse.class);
        when(response.getResults()).thenReturn(results);
        when(index.search(anyString(), anyInt(), anyInt(), any(), any(), anyList(), any(), any())).thenReturn(response);
    }

    private String capturedQuery() throws Exception {
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(index).search(query.capture(), anyInt(), anyInt(), any(), any(), anyList(), any(), any());
        return query.getValue();
    }

    private static Question question(long campaignId, long questionId) {
        Campaign campaign = new Campaign(Locale.ENGLISH);
        campaign.setId(campaignId);
        Question question = new Question(campaign);
        question.setId(questionId);
        return question;
    }

    private SolrDocument commentDoc(String text) throws Exception {
        Comment comment = new Comment();
        comment.setAnnotationId("c-" + text.replace(' ', '-'));
        comment.setText(text);
        comment.setTarget(DataManager.getInstance().getConfiguration().getRestApiUrl() + "records/PPN1/pages/2/canvas/");
        comment.setTargetPI("PPN1");
        comment.setTargetPageOrder(2);
        comment.setPublicationStatus(PublicationStatus.PUBLISHED);
        SolrDocument doc = new SolrDocument();
        doc.setField(AnnotationIndexFields.ANNOTATION_JSON, converter.getMapper().writeValueAsString(converter.getAsWebAnnotation(comment)));
        doc.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        doc.setField(AnnotationIndexFields.ORDER, 2);
        return doc;
    }

    /**
     * @verifies query generator pi and order
     */
    @Test
    void comments_getAnnotationsForTarget_shouldQueryGeneratorPiAndOrder() throws Exception {
        comments.getAnnotationsForTarget("PPN1", 2);
        String query = capturedQuery();
        assertTrue(query.contains("+DOCTYPE:ANNOTATION"), query);
        assertTrue(query.contains("ANNOTATION_GENERATOR:\"https://goobi.io/ns/annotation/generator/comments\""), query);
        assertTrue(query.contains("PI_TOPSTRUCT:\"PPN1\""), query);
        assertTrue(query.contains("ORDER:2"), query);
    }

    /**
     * @verifies query missing order for null page
     */
    @Test
    void getAnnotationsForTarget_shouldQueryMissingOrderForNullPage() throws Exception {
        comments.getAnnotationsForTarget("PPN1", null);
        String query = capturedQuery();
        assertTrue(query.contains("-ORDER:[* TO *]"), query);
    }

    /**
     * @verifies add status clause
     */
    @Test
    void publishedOnly_shouldAddStatusClause() throws Exception {
        comments.getAnnotationsForWork("PPN1");
        comments.publishedOnly().getAnnotationsForWork("PPN1");

        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(index, times(2)).search(query.capture(), anyInt(), anyInt(), any(), any(), anyList(), any(), any());
        assertFalse(query.getAllValues().get(0).contains(AnnotationIndexFields.ANNOTATION_STATUS), query.getAllValues().get(0));
        assertTrue(query.getAllValues().get(1).contains("+ANNOTATION_STATUS:PUBLISHED"), query.getAllValues().get(1));
    }

    /**
     * @verifies or combined filter keys
     */
    @Test
    void getAnnotations_shouldOrCombinedFilterKeys() throws Exception {
        campaignAnnotations.getAnnotations(0, 10, null, false, Map.of("targetPI_body", "x"), null);
        String query = capturedQuery();
        assertTrue(query.contains("+(PI_TOPSTRUCT:*x* ANNOTATION_TEXT:(x))"), query);
    }

    /**
     * @verifies combine several filters with and and map null values to missing fields
     */
    @Test
    void getAnnotations_shouldAndSeveralFiltersAndMapNullToMissingField() throws Exception {
        campaignAnnotations.getAnnotations(0, 10, null, false, Map.of("motivation", "NULL", "creatorId", "7"), java.util.Set.of("PPN1"));
        String query = capturedQuery();
        assertTrue(query.contains("-ANNOTATION_MOTIVATION:[* TO *]"), query);
        assertTrue(query.contains("+(ANNOTATION_CREATOR_ID:7)"), query);
        assertFalse(query.contains("ANNOTATION_CREATOR:"), query);
        assertFalse(query.contains("PI_TOPSTRUCT:(\"PPN1\")"), query);
        assertEquals(List.of("{!terms f=PI_TOPSTRUCT}PPN1"), capturedFilterQueries());
    }

    @SuppressWarnings("unchecked")
    private List<String> capturedFilterQueries() throws Exception {
        ArgumentCaptor<List<String>> fqs = ArgumentCaptor.forClass(List.class);
        verify(index).search(anyString(), anyInt(), anyInt(), any(), any(), anyList(), fqs.capture(), any());
        return fqs.getValue();
    }

    /**
     * @verifies use terms filter query for many target pis
     */
    @Test
    void getAnnotations_shouldUseTermsFilterQueryForManyTargetPis() throws Exception {
        Set<String> pis = new LinkedHashSet<>();
        for (int i = 0; i < 2000; i++) {
            pis.add("PPN" + i);
        }
        comments.getAnnotations(0, 10, null, false, null, pis);
        String query = capturedQuery();
        assertFalse(query.contains("PPN1999"), query);
        List<String> fqs = capturedFilterQueries();
        assertEquals(1, fqs.size());
        assertTrue(fqs.get(0).startsWith("{!terms f=PI_TOPSTRUCT}PPN0,PPN1,"), fqs.get(0));
        assertTrue(fqs.get(0).endsWith(",PPN1999"), fqs.get(0));
        assertFalse(fqs.get(0).contains("\""), "no OR clauses expected");
        assertEquals(fqs.get(0), SolrTools.cleanUpQuery(fqs.get(0)), "filter query must survive cleanUpQuery");
    }

    /**
     * @verifies use terms filter query for counting
     */
    @Test
    void getAnnotationCount_shouldUseTermsFilterQuery() throws Exception {
        comments.getAnnotationCount(null, null, Set.of("PPN1"));
        assertEquals(List.of("{!terms f=PI_TOPSTRUCT}PPN1"), capturedFilterQueries());
    }

    /**
     * @verifies match pis containing commas separately
     */
    @Test
    void targetPIsFilterQueries_shouldMatchPisContainingCommasSeparately() {
        List<String> plain = new ArrayList<>(List.of("A,B"));
        assertEquals(List.of("PI_TOPSTRUCT:(\"A,B\")"), SolrAnnotationLister.targetPIsFilterQueries(plain));
        List<String> mixed = new ArrayList<>(List.of("PPN1", "A,B", "PPN2"));
        assertEquals(List.of("PI_TOPSTRUCT:(\"A,B\") OR _query_:\"{!terms f=PI_TOPSTRUCT}PPN1,PPN2\""),
                SolrAnnotationLister.targetPIsFilterQueries(mixed));
        assertTrue(SolrAnnotationLister.targetPIsFilterQueries(null).isEmpty());
    }

    /**
     * @verifies throw index errors
     */
    @Test
    void getAllAnnotationsForUserStrict_shouldThrowIndexErrors() throws Exception {
        when(index.search(anyString(), anyInt(), anyInt(), any(), any(), anyList(), any(), any()))
                .thenThrow(new IndexUnreachableException("down"));
        assertThrows(IndexUnreachableException.class, () -> comments.getAllAnnotationsForUserStrict(7L));
        assertTrue(comments.getAnnotationsForUser(7L, null, null, false).isEmpty());
    }

    /**
     * @verifies map campaign id to campaign id field
     */
    @Test
    void getAnnotations_shouldMapCampaignIdToCampaignIdField() throws Exception {
        campaignAnnotations.getAnnotations(0, 10, null, false, Map.of("generatorId", "5"), null);

        String query = capturedQuery();
        assertTrue(query.contains("+(ANNOTATION_CAMPAIGN_ID:5)"), query);
        assertFalse(query.contains("ANNOTATION_GENERATOR"), query);
    }

    /**
     * @verifies map campaign title to campaign id field
     */
    @Test
    void getAnnotations_shouldMapCampaignTitleToCampaignIdField() throws Exception {
        Campaign match = new Campaign(Locale.ENGLISH);
        match.setId(5L);
        match.setTitle("Transkription Briefe");
        Campaign other = new Campaign(Locale.ENGLISH);
        other.setId(6L);
        other.setTitle("Andere");
        Campaign match2 = new Campaign(Locale.ENGLISH);
        match2.setId(7L);
        match2.setTitle("Briefe II");
        IDAO dao = mock(IDAO.class);
        when(dao.getAllCampaigns()).thenReturn(List.of(match, other, match2));

        campaignAnnotations.withDao(dao).getAnnotations(0, 10, null, false, Map.of("campaign", "briefe"), null);

        String query = capturedQuery();
        assertTrue(query.contains("+(ANNOTATION_CAMPAIGN_ID:(5 7))"), query);
        assertFalse(query.contains("ANNOTATION_GENERATOR"), query);
    }

    /**
     * @verifies map null creator to missing creator id
     */
    @Test
    void getAnnotations_shouldMapNullCreatorToMissingCreatorId() throws Exception {
        comments.getAnnotations(0, 10, null, false, Map.of("creatorId", "NULL"), null);
        String query = capturedQuery();
        assertTrue(query.contains("-ANNOTATION_CREATOR_ID:[* TO *]"), query);
        assertFalse(query.contains("ANNOTATION_CREATOR:"), query);
    }

    /**
     * @verifies query question and creator id fields
     */
    @Test
    void getAnnotations_shouldQueryQuestionAndCreatorIdFields() throws Exception {
        campaignAnnotations.getAnnotations(0, 10, null, List.of(), List.of(11L), List.of(42L), null, null, null, false);
        String query = capturedQuery();
        assertTrue(query.contains("+ANNOTATION_QUESTION_ID:11"), query);
        assertTrue(query.contains("+ANNOTATION_CREATOR_ID:42"), query);
        assertFalse(query.contains("ANNOTATION_GENERATOR"), query);
        assertFalse(query.contains("ANNOTATION_CREATOR:"), query);
    }

    /**
     * @verifies combine several question and creator ids
     */
    @Test
    void getAnnotationCount_shouldCombineSeveralQuestionAndCreatorIds() throws Exception {
        campaignAnnotations.getAnnotationCount(null, null, List.of(11L, 12L), List.of(42L, 43L), null, null);
        String query = capturedQuery();
        assertTrue(query.contains("+ANNOTATION_QUESTION_ID:(11 12)"), query);
        assertTrue(query.contains("+ANNOTATION_CREATOR_ID:(42 43)"), query);
    }

    /**
     * @verifies query campaign id field
     */
    @Test
    void campaignAnnotationsQuery_shouldQueryCampaignIdField() {
        assertEquals("+DOCTYPE:ANNOTATION +ANNOTATION_CAMPAIGN_ID:[* TO *]", SolrAnnotationLister.campaignAnnotationsQuery());
    }

    /**
     * @verifies return empty for campaign without questions
     */
    @Test
    void getAnnotationsForCampaignAndWork_shouldReturnEmptyForCampaignWithoutQuestions() throws Exception {
        Campaign campaign = new Campaign(Locale.ENGLISH);
        campaign.setId(5L);
        assertEquals(List.of(), campaignAnnotations.getAnnotationsForCampaignAndWork(campaign, "PPN1"));
        assertEquals(List.of(), campaignAnnotations.getAnnotationsForCampaignAndTarget(campaign, "PPN1", 3));
        // questions without id do not count either
        campaign.setQuestions(new ArrayList<>(List.of(new Question(campaign))));
        assertEquals(List.of(), campaignAnnotations.getAnnotationsForCampaignAndWork(campaign, "PPN1"));
        verifyNoInteractions(index);
    }

    /**
     * @verifies not return annotations of questions removed from the campaign
     */
    @Test
    void getAnnotationsForCampaignAndWork_shouldNotReturnAnnotationsOfRemovedQuestions() throws Exception {
        Question q11 = question(5, 11);
        Campaign campaign = q11.getOwner();
        campaign.setQuestions(new ArrayList<>(List.of(q11)));
        // annotation of question 12 of the same campaign; question 12 no longer belongs to the campaign
        Comment source = new Comment();
        source.setAnnotationId("orphan");
        source.setText("verwaist");
        source.setTarget(DataManager.getInstance().getConfiguration().getRestApiUrl() + "records/PPN1/");
        source.setTargetPI("PPN1");
        WebAnnotation wa = converter.getAsWebAnnotation(source);
        wa.setGenerator(new Agent(question(5, 12).getIdAsURI(), AgentType.SOFTWARE, null));
        SolrDocument doc = new SolrDocument();
        doc.setField(AnnotationIndexFields.ANNOTATION_JSON, converter.getMapper().writeValueAsString(wa));
        doc.setField(AnnotationIndexFields.ANNOTATION_CAMPAIGN_ID, 5L);
        doc.setField(AnnotationIndexFields.ANNOTATION_QUESTION_ID, 12L);
        doc.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        SolrDocumentList hits = new SolrDocumentList();
        hits.add(doc);
        QueryResponse hitResponse = mock(QueryResponse.class);
        when(hitResponse.getResults()).thenReturn(hits);
        // the index delivers the document to every query that does not restrict the question id
        when(index.search(argThat(q -> q != null && !q.contains("ANNOTATION_QUESTION_ID:")), anyInt(), anyInt(), any(), any(), anyList(), any(),
                any())).thenReturn(hitResponse);

        List<CrowdsourcingAnnotation> list = campaignAnnotations.getAnnotationsForCampaignAndWork(campaign, "PPN1");

        assertTrue(list.isEmpty(), "annotation of removed question must not be listed: " + list);
        String query = capturedQuery();
        assertTrue(query.contains("+ANNOTATION_QUESTION_ID:11"), query);
    }

    /**
     * @verifies query ids of all current questions
     */
    @Test
    void getAnnotationsForCampaignAndTarget_shouldQueryIdsOfAllCurrentQuestions() throws Exception {
        Question q11 = question(5, 11);
        Campaign campaign = q11.getOwner();
        Question q12 = new Question(campaign);
        q12.setId(12L);
        campaign.setQuestions(new ArrayList<>(List.of(q11, new Question(campaign), q12)));
        campaignAnnotations.getAnnotationsForCampaignAndTarget(campaign, "PPN1", 3);
        String query = capturedQuery();
        assertTrue(query.contains("+ANNOTATION_QUESTION_ID:(11 12)"), query);
        assertTrue(query.contains("+ORDER:3"), query);
    }

    /**
     * @verifies return empty for campaign without id
     */
    @Test
    void getAnnotationsForCampaignAndWork_shouldReturnEmptyForCampaignWithoutId() throws Exception {
        Campaign campaign = new Campaign(Locale.ENGLISH);
        assertEquals(List.of(), campaignAnnotations.getAnnotationsForCampaignAndWork(campaign, "PPN1"));
        assertEquals(List.of(), campaignAnnotations.getAnnotationsForCampaignAndWork(null, "PPN1"));
        verifyNoInteractions(index);
    }

    /**
     * @verifies query question id of campaign
     */
    @Test
    void getAnnotationsForCampaignAndTarget_shouldQueryQuestionId() throws Exception {
        Question q = question(5, 11);
        q.getOwner().setQuestions(new ArrayList<>(List.of(q)));
        campaignAnnotations.getAnnotationsForCampaignAndTarget(q.getOwner(), "PPN1", 3);
        String query = capturedQuery();
        assertTrue(query.contains("+ANNOTATION_QUESTION_ID:11"), query);
        assertFalse(query.contains("ANNOTATION_GENERATOR"), query);
        assertTrue(query.contains("+ORDER:3"), query);
    }

    /**
     * @verifies find annotations of user with creator uri of other host
     */
    @Test
    void getAllAnnotationsForUserStrict_shouldFindAnnotationsWithCreatorUriOfOtherHost() throws Exception {
        Comment comment = new Comment();
        comment.setAnnotationId("c-foreign");
        comment.setText("fremd");
        comment.setTarget(DataManager.getInstance().getConfiguration().getRestApiUrl() + "records/PPN1/pages/2/canvas/");
        comment.setTargetPI("PPN1");
        WebAnnotation wa = converter.getAsWebAnnotation(comment);
        wa.setCreator(new Agent(URI.create("https://other-host.example.org/viewer/api/v1/users/42/"), AgentType.PERSON, null));
        SolrDocument doc = new SolrDocument();
        doc.setField(AnnotationIndexFields.ANNOTATION_JSON, converter.getMapper().writeValueAsString(wa));
        doc.setField(AnnotationIndexFields.ANNOTATION_CREATOR_ID, 42L);
        doc.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        SolrDocumentList hits = new SolrDocumentList();
        hits.add(doc);
        QueryResponse hitResponse = mock(QueryResponse.class);
        when(hitResponse.getResults()).thenReturn(hits);
        // the index only answers the query on the creator id
        when(index.search(contains("+ANNOTATION_CREATOR_ID:42"), anyInt(), anyInt(), any(), any(), anyList(), any(), any())).thenReturn(hitResponse);

        List<Comment> list = comments.getAllAnnotationsForUserStrict(42L);

        assertEquals(1, list.size());
        assertEquals("fremd", list.get(0).getText());
        assertFalse(capturedQuery().contains("ANNOTATION_CREATOR:"));
    }

    /**
     * @verifies query creator id
     */
    @Test
    void getNumRecordsWithAnnotations_shouldQueryCreatorId() throws Exception {
        when(index.searchFacetsAndStatistics(anyString(), any(), anyList(), anyInt(), any(Boolean.class))).thenReturn(mock(QueryResponse.class));
        comments.getNumRecordsWithAnnotations(42L);
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(index).searchFacetsAndStatistics(query.capture(), any(), anyList(), eq(1), eq(false));
        assertTrue(query.getValue().contains("+ANNOTATION_CREATOR_ID:42"), query.getValue());
        assertFalse(query.getValue().contains("ANNOTATION_CREATOR:"), query.getValue());
    }

    /**
     * @verifies deserialize annotation json
     */
    @Test
    void shouldDeserializeAnnotationJson() throws Exception {
        results.add(commentDoc("Hallo Welt"));

        List<Comment> list = comments.getAnnotationsForWork("PPN1");

        assertEquals(1, list.size());
        Comment comment = list.get(0);
        assertEquals("PPN1", comment.getTargetPI());
        assertEquals(Integer.valueOf(2), comment.getTargetPageOrder());
        assertEquals("Hallo Welt", comment.getText());
        assertEquals("c-Hallo-Welt", comment.getAnnotationId());
    }

    /**
     * @verifies skip unreadable json
     */
    @Test
    void shouldSkipUnreadableJson() throws Exception {
        SolrDocument broken = new SolrDocument();
        broken.setField(AnnotationIndexFields.ANNOTATION_JSON, "{not json");
        broken.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        results.add(broken);
        results.add(commentDoc("ok"));

        assertEquals(1, comments.getAnnotationsForWork("PPN1").size());
        // a comment is not a campaign annotation
        assertEquals(0, campaignAnnotations.getAnnotationsForWork("PPN1").size());
    }

    /**
     * @verifies skip documents the resource deserializers cannot read
     */
    @Test
    void shouldSkipDocumentsTheResourceDeserializersCannotRead() throws Exception {
        // textual body without value and an id without path segment: errors of the deserializers and of the id parsing
        SolrDocument noValue = new SolrDocument();
        noValue.setField(AnnotationIndexFields.ANNOTATION_JSON,
                "{\"id\":\"https://example.org/a/x1\",\"type\":\"Annotation\",\"body\":{\"type\":\"TextualBody\"}}");
        noValue.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        results.add(noValue);
        SolrDocument noPath = new SolrDocument();
        noPath.setField(AnnotationIndexFields.ANNOTATION_JSON, "{\"id\":\"urn:x\",\"type\":\"Annotation\"}");
        noPath.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        results.add(noPath);
        results.add(commentDoc("ok"));

        assertEquals(1, comments.getAnnotationsForWork("PPN1").size());
    }

    /**
     * @verifies query annotation id
     */
    @Test
    void getAnnotation_shouldQueryAnnotationId() throws Exception {
        results.add(commentDoc("x"));
        Optional<Comment> comment = comments.getAnnotation("c-x");
        assertTrue(comment.isPresent());
        assertTrue(capturedQuery().contains("+ANNOTATION_ID:\"c-x\""));
    }

    /**
     * @verifies map sort fields
     */
    @Test
    void getAnnotationsForUser_shouldMapSortFieldAndCreator() throws Exception {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StringPair>> sort = ArgumentCaptor.forClass(List.class);
        comments.getAnnotationsForUser(3L, 5, "dateModified", true);
        verify(index).search(anyString(), eq(0), eq(5), sort.capture(), any(), anyList(), any(), any());
        assertEquals("DATEUPDATED", sort.getValue().get(0).getOne());
        assertEquals("desc", sort.getValue().get(0).getTwo());
        String query = capturedQuery();
        assertTrue(query.contains("+ANNOTATION_CREATOR_ID:3"), query);
        assertFalse(query.contains("ANNOTATION_CREATOR:"), query);
    }

    /**
     * @verifies map annotationId sort field
     */
    @Test
    void getAnnotationsForUser_shouldMapAnnotationIdSortField() throws Exception {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StringPair>> sort = ArgumentCaptor.forClass(List.class);
        comments.getAnnotationsForUser(3L, 5, "annotationId", false);
        verify(index).search(anyString(), eq(0), eq(5), sort.capture(), any(), anyList(), any(), any());
        assertEquals(AnnotationIndexFields.ANNOTATION_ID, sort.getValue().get(0).getOne());
        assertEquals("asc", sort.getValue().get(0).getTwo());
    }

    private SolrDocument docWithGenerator(String id, URI generator, String rights, String accessCondition) throws Exception {
        Comment source = new Comment();
        source.setAnnotationId(id);
        source.setText("text " + id);
        source.setTarget(DataManager.getInstance().getConfiguration().getRestApiUrl() + "records/PPN1/");
        source.setTargetPI("PPN1");
        WebAnnotation wa = converter.getAsWebAnnotation(source);
        wa.setGenerator(generator != null ? new Agent(generator, AgentType.SOFTWARE, null) : null);
        wa.setRights(rights);
        SolrDocument doc = new SolrDocument();
        doc.setField(AnnotationIndexFields.ANNOTATION_JSON, converter.getMapper().writeValueAsString(wa));
        doc.setField(AnnotationIndexFields.PI_TOPSTRUCT, "PPN1");
        if (accessCondition != null) {
            doc.setField(AnnotationIndexFields.ACCESSCONDITION, List.of(accessCondition));
        }
        return doc;
    }

    /**
     * @verifies select all annotations except comments
     */
    @Test
    void displayAnnotationsQuery_shouldSelectAllAnnotationsExceptComments() {
        assertEquals("+DOCTYPE:ANNOTATION -ANNOTATION_GENERATOR:\"https://goobi.io/ns/annotation/generator/comments\"",
                SolrAnnotationLister.displayAnnotationsQuery());
    }

    /**
     * @verifies list all non-comment annotations
     */
    @Test
    void getAnnotationsForWork_shouldReturnAllNonCommentAnnotationsForDisplayLister() throws Exception {
        results.add(docWithGenerator("campaign", question(5, 12).getIdAsURI(), null, null));
        results.add(docWithGenerator("module", AnnotationGenerators.CROWDSOURCING_MODULE, null, null));
        results.add(docWithGenerator("foreign", null, null, null));
        results.add(docWithGenerator("unknown", URI.create("https://example.org/some/generator"), null, null));
        SolrAnnotationLister<CrowdsourcingAnnotation> display = displayLister();

        List<CrowdsourcingAnnotation> list = display.getAnnotationsForWork("PPN1");

        assertEquals(4, list.size());
        assertTrue(capturedQuery().startsWith(SolrAnnotationLister.displayAnnotationsQuery()), capturedQuery());
    }

    private SolrAnnotationLister<CrowdsourcingAnnotation> displayLister() {
        return new SolrAnnotationLister<>(index, converter, CrowdsourcingAnnotation.class, SolrAnnotationLister.displayAnnotationsQuery(), false,
                true);
    }

    /**
     * @verifies take access condition from index if rights missing
     */
    @Test
    void toAnnotation_shouldTakeAccessConditionFromIndexIfRightsMissing() throws Exception {
        results.add(docWithGenerator("a", null, null, "restricted"));
        results.add(docWithGenerator("b", null, "open", "restricted"));
        results.add(docWithGenerator("c", null, "", "restricted"));
        results.add(docWithGenerator("d", null, null, null));
        SolrDocument multi = docWithGenerator("e", null, null, "first");
        multi.setField(AnnotationIndexFields.ACCESSCONDITION, List.of("first", "second"));
        results.add(multi);

        List<CrowdsourcingAnnotation> list = displayLister().getAnnotationsForWork("PPN1");

        assertEquals("restricted", list.get(0).getAccessCondition());
        assertEquals("open", list.get(1).getAccessCondition());
        assertEquals("restricted", list.get(2).getAccessCondition());
        assertNull(list.get(3).getAccessCondition());
        assertEquals("first", list.get(4).getAccessCondition());
    }

    /**
     * @verifies not inherit access condition for campaign and comment listers
     */
    @Test
    void toAnnotation_shouldNotInheritAccessConditionForCampaignAndCommentListers() throws Exception {
        results.add(docWithGenerator("a", question(5, 12).getIdAsURI(), null, "restricted"));
        assertNull(campaignAnnotations.getAnnotationsForWork("PPN1").get(0).getAccessCondition());
        results.clear();
        results.add(docWithGenerator("b", AnnotationGenerators.COMMENTS, null, "restricted"));
        assertNull(comments.getAnnotationsForWork("PPN1").get(0).getAccessCondition());
        assertFalse(campaignAnnotations.isInheritAccessCondition());
        assertFalse(comments.isInheritAccessCondition());
    }

    /**
     * @verifies keep inherit access condition flag
     */
    @Test
    void publishedOnly_shouldKeepInheritAccessCondition() {
        assertTrue(displayLister().publishedOnly().isInheritAccessCondition());
        assertFalse(campaignAnnotations.publishedOnly().isInheritAccessCondition());
    }

    /**
     * @verifies create display lister for non-comment annotations
     */
    @Test
    void displayAnnotations_shouldCreateListerForNonCommentAnnotations() {
        SolrAnnotationLister<CrowdsourcingAnnotation> lister = SolrAnnotationLister.displayAnnotations();
        assertEquals(CrowdsourcingAnnotation.class, lister.getAnnotationType());
        assertEquals(SolrAnnotationLister.displayAnnotationsQuery(), lister.getBaseQuery());
        assertTrue(lister.isInheritAccessCondition());
    }

    /**
     * @see SolrAnnotationLister#userContributionsQuery()
     * @verifies select campaign annotations and annotations of deleted campaign questions
     */
    @Test
    void userContributionsQuery_shouldSelectCampaignAnnotationsAndAnnotationsOfDeletedCampaignQuestions() {
        assertEquals("+DOCTYPE:ANNOTATION +(ANNOTATION_CAMPAIGN_ID:[* TO *]"
                + " ANNOTATION_GENERATOR:\"https://goobi.io/ns/annotation/generator/deleted-campaign-question\")",
                SolrAnnotationLister.userContributionsQuery());
        assertEquals(SolrAnnotationLister.userContributionsQuery(), SolrAnnotationLister.userContributions().getBaseQuery());
    }

    /**
     * @see SolrAnnotationLister#getFilteredAnnotations(int, int, String, boolean, String)
     * @verifies apply filter query
     */
    @Test
    void getFilteredAnnotations_shouldApplyFilterQuery() throws Exception {
        campaignAnnotations.getFilteredAnnotations(200, 100, "annotationId", false, " +(ACCESSCONDITION:\"OPENACCESS\")");
        assertEquals(List.of("+(ACCESSCONDITION:\"OPENACCESS\")"), capturedFilterQueries());
        verify(index).search(anyString(), eq(200), eq(100), any(), any(), anyList(), any(), any());
    }

    /**
     * @see SolrAnnotationLister#getFilteredAnnotationCount(String)
     * @verifies apply filter query
     */
    @Test
    void getFilteredAnnotationCount_shouldApplyFilterQuery() throws Exception {
        campaignAnnotations.getFilteredAnnotationCount("+ACCESSCONDITION:\"OPENACCESS\"");
        assertEquals(List.of("+ACCESSCONDITION:\"OPENACCESS\""), capturedFilterQueries());

        // blank: no filter query (e.g. superuser)
        org.mockito.Mockito.clearInvocations(index);
        campaignAnnotations.getFilteredAnnotationCount("");
        assertEquals(null, capturedFilterQueries());
    }
}
