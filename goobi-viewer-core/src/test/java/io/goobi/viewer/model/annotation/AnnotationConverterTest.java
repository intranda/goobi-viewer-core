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
package io.goobi.viewer.model.annotation;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.intranda.api.annotation.wa.WebAnnotation;
import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.model.annotation.comments.Comment;

/**
 * @author florian
 *
 */
class AnnotationConverterTest extends AbstractDatabaseEnabledTest {

    private static final String campaignAnnotation = "{\n"
            + "      \"id\": \"https://viewer.goobi.io/api/v1/annotations/annotation_2/\",\n"
            + "      \"type\": \"Annotation\",\n"
            + "      \"motivation\": \"describing\",\n"
            + "      \"body\": {\n"
            + "        \"type\": \"TextualBody\",\n"
            + "        \"format\": \"text/plain\",\n"
            + "        \"value\": \"Älterer Herr mit einem Zylinder auf dem Kopf und einem Stock in der Hand steht auf einer Straße und guckt selbige hinunter.\"\n"
            + "      },\n"
            + "      \"target\": {\n"
            + "        \"type\": \"SpecificResource\",\n"
            + "        \"selector\": {\n"
            + "          \"value\": \"xywh=1769,3423,271,584\",\n"
            + "          \"type\": \"FragmentSelector\"\n"
            + "        },\n"
            + "        \"source\": \"https://viewer.goobi.io/api/v1/records/mnha16210/pages/1/canvas/\"\n"
            + "      }\n"
            + "    }";

    private static final String commentAnnotation = "{\n"
            + "        \"id\": \"https://viewer.goobi.io/api/v1/annotations/comment_19/\",\n"
            + "        \"type\": \"Annotation\",\n"
            + "        \"motivation\": \"commenting\",\n"
            + "        \"body\": {\n"
            + "          \"type\": \"TextualBody\",\n"
            + "          \"format\": \"text/plain\",\n"
            + "          \"value\": \"Ein paar Wasserspeier\"\n"
            + "        },\n"
            + "        \"target\": {\n"
            + "          \"id\": \"https://viewer.goobi.io/api/v1/records/PPN615391702/pages/88/canvas/\",\n"
            + "          \"type\": \"Canvas\"\n"
            + "        },\n"
            + "        \"creator\": \"https://viewer.goobi.io/api/v1/users/5\",\n"
            + "        \"created\": \"2021-08-03T12:03Z\"\n"
            + "      }";

    private final AnnotationConverter converter;
    private final ObjectMapper mapper = new ObjectMapper();

    public AnnotationConverterTest() {
        converter = new AnnotationConverter(new ApiUrls(API));
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mapper.configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, true);
    }

    /**
     * @verifies deserialize web annotation JSON to object
     * @see WebAnnotation
     */
    @Test
    void deserializeWebAnnotation_shouldDeserializeWebAnnotationJsonToObject() throws JsonMappingException, JsonProcessingException {
        WebAnnotation webAnno = mapper.readValue(campaignAnnotation, WebAnnotation.class);
        assertEquals("https://viewer.goobi.io/api/v1/annotations/annotation_2/", webAnno.getId().toString());
    }


    private static final String API = "https://viewer.goobi.io/api/v1/";
    private static final String CANVAS_PPN1_3 = API + "records/PPN1/pages/3/canvas/";

    private static CrowdsourcingAnnotation createCampaignAnnotation(String body) {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setAnnotationId(UUID.randomUUID().toString());
        anno.setBody(body);
        anno.setTarget("{\"type\":\"SpecificResource\",\"source\":\"" + CANVAS_PPN1_3
                + "\",\"selector\":{\"type\":\"FragmentSelector\",\"value\":\"xywh=1,2,3,4\"}}");
        anno.setTargetPI("PPN1");
        anno.setTargetPageOrder(3);
        anno.setMotivation("describing");
        anno.setCreatorId(2L);
        anno.setGeneratorId(1L);
        anno.setAccessCondition("OPENACCESS");
        anno.setPublicationStatus(PublicationStatus.REVIEW);
        anno.setDateCreated(LocalDateTime.of(2026, 1, 1, 10, 0, 0));
        anno.setDateModified(LocalDateTime.of(2026, 1, 2, 11, 30, 15));
        return anno;
    }

    private static Comment createComment() {
        Comment comment = new Comment();
        comment.setAnnotationId(UUID.randomUUID().toString());
        comment.setText("Ein Kommentar");
        comment.setTarget(CANVAS_PPN1_3);
        comment.setTargetPI("PPN1");
        comment.setTargetPageOrder(3);
        comment.setMotivation("commenting");
        comment.setPublicationStatus(PublicationStatus.PUBLISHED);
        return comment;
    }

    /**
     * @verifies use uuid uri
     */
    @Test
    void getAsWebAnnotation_shouldUseUuidUri() {
        CrowdsourcingAnnotation anno = createCampaignAnnotation("{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"x\"}");
        WebAnnotation wa = converter.getAsWebAnnotation(anno);
        assertTrue(wa.getId().toString().replaceAll("/$", "").endsWith("/annotations/annotation/" + anno.getAnnotationId()), wa.getId().toString());

        Comment comment = createComment();
        WebAnnotation waComment = converter.getAsWebAnnotation(comment);
        assertTrue(waComment.getId().toString().replaceAll("/$", "").endsWith("/annotations/comment/" + comment.getAnnotationId()),
                waComment.getId().toString());
    }

    /**
     * @verifies throw IllegalStateException without any id
     */
    @Test
    void getAsWebAnnotation_shouldThrowWithoutAnnotationId() {
        Comment comment = createComment();
        comment.setAnnotationId(null);
        assertThrows(IllegalStateException.class, () -> converter.getAsWebAnnotation(comment));
    }

    /**
     * @verifies write creator uri without name
     */
    @Test
    void getAsWebAnnotation_shouldWriteCreatorUriWithoutName() throws Exception {
        CrowdsourcingAnnotation anno = createCampaignAnnotation("{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"x\"}");
        io.goobi.viewer.model.security.user.User user = new io.goobi.viewer.model.security.user.User();
        user.setId(2L);
        user.setNickName("nick");
        user.setEmail("nick@example.com");
        anno.setCreator(user);

        WebAnnotation wa = converter.getAsWebAnnotation(anno);
        assertEquals(io.goobi.viewer.model.security.user.User.getIdAsURI(2L), wa.getCreator().getId());
        assertNull(wa.getCreator().getName());
        String json = converter.getMapper().writeValueAsString(wa);
        assertFalse(json.contains("nick"), json);
    }

    /**
     * @verifies write status
     */
    @Test
    void getAsWebAnnotation_shouldWriteStatus() {
        CrowdsourcingAnnotation anno = createCampaignAnnotation("{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"x\"}");
        assertEquals("REVIEW", converter.getAsWebAnnotation(anno).getStatus());
    }

    /**
     * @verifies set comments generator
     */
    @Test
    void getAsWebAnnotation_shouldSetCommentsGenerator() {
        WebAnnotation wa = converter.getAsWebAnnotation(createComment());
        assertNotNull(wa.getGenerator());
        assertEquals(AnnotationGenerators.COMMENTS, wa.getGenerator().getId());
        assertEquals(PublicationStatus.PUBLISHED.name(), wa.getStatus());
        // comment target must carry the canvas id so the index writer can determine the page
        assertEquals(URI.create(CANVAS_PPN1_3), wa.getTarget().getId());
    }

    /**
     * @verifies preserve bodies
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"Älterer Herr mit Zylinder\"}",
            "{\"type\":\"Feature\",\"format\":\"application/json\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[10.5,50.25]},"
                    + "\"properties\":{\"name\":\"Göttingen\"},\"view\":{\"zoom\":7.0,\"center\":[10.5,50.25]}}",
            "{\"type\":\"Dataset\",\"format\":\"goobi-viewer-index\",\"data\":{\"MD_NAME\":[\"Müller\"],\"MD_ROLE\":[\"Autor\",\"Drucker\"]}}",
            "{\"type\":\"AuthorityResource\",\"id\":\"https://d-nb.info/gnd/118540238\"}" })
    void roundTrip_shouldPreserveBodies(String body) throws Exception {
        CrowdsourcingAnnotation anno = createCampaignAnnotation(body);

        WebAnnotation wa = converter.getAsWebAnnotation(anno);
        String json = converter.getMapper().writeValueAsString(wa);
        WebAnnotation read = converter.getMapper().readValue(json, WebAnnotation.class);
        PersistentAnnotation result = converter.getAsPersistentAnnotation(read, "PPN1", 3);

        assertInstanceOf(CrowdsourcingAnnotation.class, result);
        assertEquals(mapper.readTree(body), mapper.readTree(result.getBody()), json);
        assertEquals(PublicationStatus.REVIEW, result.getPublicationStatus());
        assertEquals(anno.getAnnotationId(), result.getAnnotationId());
        assertEquals(Long.valueOf(2), result.getCreatorId());
        assertEquals(Long.valueOf(1), result.getGeneratorId());
        assertEquals("OPENACCESS", result.getAccessCondition());
        assertEquals("PPN1", result.getTargetPI());
        assertEquals(Integer.valueOf(3), result.getTargetPageOrder());
        assertEquals(anno.getDateCreated(), result.getDateCreated());
        assertEquals(anno.getDateModified(), result.getDateModified());
        assertEquals(anno.getDateModified(), result.getLoadedVersion());
        assertEquals("describing", result.getMotivation());
    }

    /**
     * @verifies map missing status to published
     */
    @Test
    void getAsPersistentAnnotation_shouldMapMissingStatusToPublished() throws Exception {
        WebAnnotation wa = converter.getMapper().readValue(commentJson(null), WebAnnotation.class);
        assertEquals(PublicationStatus.PUBLISHED, converter.getAsPersistentAnnotation(wa, "PPN1", 3).getPublicationStatus());
    }

    /**
     * @verifies map unknown status to private
     */
    @Test
    void getAsPersistentAnnotation_shouldMapUnknownStatusToPrivate() throws Exception {
        WebAnnotation wa = converter.getMapper().readValue(commentJson("NO_SUCH_STATUS"), WebAnnotation.class);
        assertEquals(PublicationStatus.PRIVATE, converter.getAsPersistentAnnotation(wa, "PPN1", 3).getPublicationStatus());
    }

    /**
     * @verifies create comment for comments generator
     */
    @Test
    void getAsPersistentAnnotation_shouldCreateCommentForCommentsGenerator() throws Exception {
        WebAnnotation wa = converter.getMapper().readValue(commentJson("PUBLISHED"), WebAnnotation.class);
        PersistentAnnotation anno = converter.getAsPersistentAnnotation(wa, "PPN1", 3);
        assertInstanceOf(Comment.class, anno);
        assertEquals("Ein paar Wasserspeier", ((Comment) anno).getText());
        assertEquals("0f0e5d3c-1111-4222-8333-944455556666", anno.getAnnotationId());
        assertEquals(Long.valueOf(5), anno.getCreatorId());
        assertNull(anno.getGeneratorId());
        assertEquals(LocalDateTime.of(2021, 8, 3, 12, 3, 0), anno.getDateCreated());
        assertEquals(LocalDateTime.of(2021, 8, 3, 12, 3, 0), anno.getLoadedVersion());
    }

    /**
     * @verifies take pi and page from target
     */
    @Test
    void getAsPersistentAnnotation_shouldTakePiAndPageFromTarget() throws Exception {
        WebAnnotation wa = converter.getMapper().readValue(commentJson("PUBLISHED"), WebAnnotation.class);
        PersistentAnnotation anno = converter.getAsPersistentAnnotation(wa);
        assertEquals("PPN615391702", anno.getTargetPI());
        assertEquals(Integer.valueOf(88), anno.getTargetPageOrder());
    }

    /**
     * @verifies reject foreign and invalid ids
     */
    @Test
    void parseAnnotationId_shouldRejectForeignAndInvalidIds() {
        assertEquals(Optional.of("abc-123"), converter.parseAnnotationId(URI.create(API + "annotations/annotation/abc-123/")));
        assertEquals(Optional.of("abc-123"), converter.parseAnnotationId(URI.create(API + "annotations/annotation/abc-123")));
        assertEquals(Optional.of("abc-123"), converter.parseAnnotationId(URI.create(API + "annotations/comment/abc-123/")));
        assertEquals(Optional.empty(), converter.parseAnnotationId(URI.create("https://example.com/api/v1/annotations/annotation/abc-123/")));
        assertEquals(Optional.empty(), converter.parseAnnotationId(URI.create(API + "records/PPN1/pages/3/canvas/")));
        assertEquals(Optional.empty(), converter.parseAnnotationId(null));
        assertThrows(IllegalArgumentException.class, () -> converter.parseAnnotationId(URI.create(API + "annotations/annotation/../")));
        assertThrows(IllegalArgumentException.class,
                () -> converter.parseAnnotationId(URI.create(API + "annotations/annotation/..%2F..%2Fconfig/")));
        assertThrows(IllegalArgumentException.class, () -> converter.parseAnnotationId(URI.create(API + "annotations/annotation/a/b/")));
    }

    /**
     * @verifies fail strictly for unknown question and unreadable body but stay tolerant otherwise
     */
    @Test
    void getAsWebAnnotationStrict_shouldThrowIfGeneratorOrBodyCannotBeResolved() throws Exception {
        CrowdsourcingAnnotation unknownQuestion =
                createCampaignAnnotation("{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"x\"}");
        unknownQuestion.setGeneratorId(999L);
        assertThrows(java.io.IOException.class, () -> converter.getAsWebAnnotationStrict(unknownQuestion));
        assertNull(converter.getAsWebAnnotation(unknownQuestion).getGenerator());

        CrowdsourcingAnnotation badBody = createCampaignAnnotation("{\"type\":\"AuthorityResource\"}");
        assertThrows(java.io.IOException.class, () -> converter.getAsWebAnnotationStrict(badBody));
        assertNull(converter.getAsWebAnnotation(badBody).getBody());

        CrowdsourcingAnnotation badTarget = createCampaignAnnotation("{\"type\":\"TextualBody\",\"value\":\"x\"}");
        badTarget.setTarget("{\"type\":\"SpecificResource\"}");
        assertThrows(java.io.IOException.class, () -> converter.getAsWebAnnotationStrict(badTarget));

        CrowdsourcingAnnotation ok = createCampaignAnnotation("{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"x\"}");
        assertNotNull(converter.getAsWebAnnotationStrict(ok).getGenerator());
    }

    private static String commentJson(String status) {
        return "{\n"
                + "  \"id\": \"" + API + "annotations/comment/0f0e5d3c-1111-4222-8333-944455556666/\",\n"
                + "  \"type\": \"Annotation\",\n"
                + "  \"motivation\": \"commenting\",\n"
                + (status != null ? "  \"status\": \"" + status + "\",\n" : "")
                + "  \"body\": {\"type\": \"TextualBody\", \"format\": \"text/plain\", \"value\": \"Ein paar Wasserspeier\"},\n"
                + "  \"target\": {\"id\": \"" + API + "records/PPN615391702/pages/88/canvas/\", \"type\": \"Canvas\"},\n"
                + "  \"creator\": {\"id\": \"" + API + "users/5\", \"type\": \"Person\"},\n"
                + "  \"generator\": {\"id\": \"" + AnnotationGenerators.COMMENTS + "\", \"type\": \"Software\"},\n"
                + "  \"created\": \"2021-08-03T12:03:00Z\"\n"
                + "}";
    }


    /**
     * @verifies keep deleted campaign question generator
     */
    @Test
    void getAsPersistentAnnotation_shouldKeepDeletedCampaignQuestionGenerator() throws Exception {
        WebAnnotation wa = converter.getMapper().readValue(campaignAnnotation, WebAnnotation.class);
        wa.setGenerator(new de.intranda.api.annotation.wa.Agent(AnnotationGenerators.DELETED_CAMPAIGN_QUESTION,
                de.intranda.api.annotation.AgentType.SOFTWARE, "Deleted campaign question 7"));
        PersistentAnnotation anno = converter.getAsPersistentAnnotation(wa, "mnha16210", 1);
        assertInstanceOf(CrowdsourcingAnnotation.class, anno);
        assertNull(anno.getGeneratorId());

        WebAnnotation written = converter.getAsWebAnnotationStrict(anno);
        assertEquals(AnnotationGenerators.DELETED_CAMPAIGN_QUESTION, written.getGenerator().getId());
        assertEquals("Deleted campaign question 7", written.getGenerator().getName());
    }
}
