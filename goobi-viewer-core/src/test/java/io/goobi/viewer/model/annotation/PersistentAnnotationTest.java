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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Rectangle;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.intranda.api.annotation.AgentType;
import de.intranda.api.annotation.IResource;
import de.intranda.api.annotation.wa.Agent;
import de.intranda.api.annotation.wa.FragmentSelector;
import de.intranda.api.annotation.wa.SpecificResource;
import de.intranda.api.annotation.wa.TextualResource;
import de.intranda.api.annotation.wa.WebAnnotation;
import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.api.rest.resourcebuilders.AnnotationsResourceBuilder;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.crowdsourcing.questions.QuestionType;
import io.goobi.viewer.model.crowdsourcing.questions.TargetSelector;
import io.goobi.viewer.model.security.user.User;
import jakarta.ws.rs.core.UriBuilder;

/**
 * @author florian
 *
 */
class PersistentAnnotationTest extends AbstractDatabaseEnabledTest {

    private WebAnnotation annotation;
    private CrowdsourcingAnnotation daoAnno;
    private User creator;
    private Question generator;
    private IResource body;
    private IResource target;
    private URI targetCanvas;

    private static AbstractApiUrlManager urls;
    private static AnnotationsResourceBuilder annoBuilder;
    private static AnnotationConverter converter;

    private static ObjectMapper mapper;

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractDatabaseEnabledTest.setUpClass();
        urls = new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl());
        annoBuilder = new AnnotationsResourceBuilder(urls, null);
        converter = new AnnotationConverter(urls);

        mapper = new ObjectMapper();
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();

        creator = DataManager.getInstance().getDao().getUser(2);

        Campaign campaign = new Campaign();
        campaign.setId(5l);
        generator = new Question(campaign);
        generator.setId(4l);
        generator.setQuestionType(QuestionType.PLAINTEXT);
        generator.setTargetFrequency(0);
        generator.setTargetSelector(TargetSelector.WHOLE_PAGE);

        annotation = new WebAnnotation(URI.create("http://www.example.com/anno/1"));
        annotation.setCreated(LocalDateTime.of(2019, 01, 22, 12, 54));
        annotation.setModified(LocalDateTime.of(2019, 8, 11, 17, 13));
        annotation.setCreator(new Agent(URI.create(creator.getId().toString()), AgentType.PERSON, creator.getNickName()));
        annotation.setGenerator(new Agent(URI.create(generator.getId().toString()), AgentType.SOFTWARE, ""));

        targetCanvas = UriBuilder.fromUri(urls.getApiUrl()).path("records/{pi}/pages/{order}/canvas/").build("7", "10");
        body = new TextualResource("annotation text");
        target = new SpecificResource(targetCanvas, new FragmentSelector(new Rectangle(10, 20, 100, 200)));

        annotation.setBody(body);
        annotation.setTarget(target);

        daoAnno = new CrowdsourcingAnnotation(annotation, "7", 10);
    }

    /**
     * @throws java.lang.Exception
     */
    @Override
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * @verifies serialize
     * @see PersistentAnnotation#getBody
     */
    @Test
    void getBody_shouldSerialize() throws JsonParseException, JsonMappingException, IOException {

        String bodyString = daoAnno.getBody();
        Assertions.assertEquals("{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"annotation text\"}", bodyString);

        String targetString = daoAnno.getTarget();
        Assertions.assertEquals(
                "{\"type\":\"SpecificResource\",\"selector\":{\"value\":\"xywh=10,20,100,200\",\"type\":\"FragmentSelector\"},\"source\":\"{sourceUri}\"}"
                        .replace("{sourceUri}", targetCanvas.toString()),
                targetString);

        IResource retrievedBody = converter.getBodyAsResource(daoAnno);
        Assertions.assertEquals(body, retrievedBody);

        IResource retrievedTarget = converter.getTargetAsResource(daoAnno);
        Assertions.assertEquals(target, retrievedTarget);

    }

    /**
     * @verifies get content from oa
     * @see PersistentAnnotation#getContentString
     */
    @Test
    void getContentString_shouldGetContentFromOa() {
        String content = "{\n" +
                "        \"@type\": \"cnt:ContentAsText\",\n" +
                "        \"format\": \"text/plain\",\n" +
                "        \"chars\": \"GROSHERZOGLICH\"\n" +
                "    }";
        CrowdsourcingAnnotation pAnno = new CrowdsourcingAnnotation();
        pAnno.setBody(content);
        assertEquals("GROSHERZOGLICH", pAnno.getContentString());
    }

    /**
     * @verifies get content from wa
     * @see PersistentAnnotation#getContentString
     */
    @Test
    void getContentString_shouldGetContentFromWa() {
        String content = "{\n" +
                "        \"type\": \"TextualBody\",\n" +
                "        \"format\": \"text/plain\",\n" +
                "        \"value\": \"GROSHERZOGLICH\"\n" +
                "    }";
        CrowdsourcingAnnotation pAnno = new CrowdsourcingAnnotation();
        pAnno.setBody(content);
        assertEquals("GROSHERZOGLICH", pAnno.getContentString());
    }


    /**
     * @see PersistentAnnotation#hashCode()
     * @verifies return same hash code for equal instances with different ids
     */
    @Test
    void hashCode_shouldReturnSameHashCodeForEqualInstancesWithDifferentIds() {
        CrowdsourcingAnnotation one = new CrowdsourcingAnnotation();
        one.setAnnotationId("a");
        one.setBody("{\"value\": \"foo\"}");
        one.setTargetPI("PI_1");

        CrowdsourcingAnnotation other = new CrowdsourcingAnnotation();
        other.setAnnotationId("b");
        other.setBody("{\"value\": \"foo\"}");
        other.setTargetPI("PI_1");

        assertEquals(one, other);
        assertEquals(one.hashCode(), other.hashCode());
    }

    /**
     * @param creatorId id of the annotation's creator; null for an annotation without creator
     * @return annotation with the given creator
     */
    private static CrowdsourcingAnnotation annotationWithCreator(Long creatorId) {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        if (creatorId != null) {
            User owner = new User();
            owner.setId(creatorId);
            anno.setCreator(owner);
        }
        return anno;
    }

    /**
     * @param id user id
     * @param superuser whether the user is a superuser
     * @return user
     */
    private static User user(Long id, boolean superuser) {
        User user = new User();
        user.setId(id);
        user.setSuperuser(superuser);
        return user;
    }

    /**
     * @see PersistentAnnotation#mayDelete(User)
     * @verifies return true for creator
     */
    @Test
    void mayDelete_shouldReturnTrueForCreator() {
        Assertions.assertTrue(annotationWithCreator(11L).mayDelete(user(11L, false)));
    }

    /**
     * @see PersistentAnnotation#mayDelete(User)
     * @verifies return true for superuser if annotation has no creator
     */
    @Test
    void mayDelete_shouldReturnTrueForSuperuserIfAnnotationHasNoCreator() {
        Assertions.assertTrue(annotationWithCreator(null).mayDelete(user(12L, true)));
    }

    /**
     * @see PersistentAnnotation#mayDelete(User)
     * @verifies return false for other user if annotation has no creator
     */
    @Test
    void mayDelete_shouldReturnFalseForOtherUserIfAnnotationHasNoCreator() {
        Assertions.assertFalse(annotationWithCreator(null).mayDelete(user(12L, false)));
    }

    /**
     * @see PersistentAnnotation#mayDelete(User)
     * @verifies return false for other user
     */
    @Test
    void mayDelete_shouldReturnFalseForOtherUser() {
        Assertions.assertFalse(annotationWithCreator(11L).mayDelete(user(12L, false)));
    }

    /**
     * @see PersistentAnnotation#mayDelete(User)
     * @verifies return false if user is null
     */
    @Test
    void mayDelete_shouldReturnFalseIfUserIsNull() {
        Assertions.assertFalse(annotationWithCreator(11L).mayDelete(null));
        Assertions.assertFalse(annotationWithCreator(null).mayDelete(null));
    }
}
