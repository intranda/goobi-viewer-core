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

import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_ANNOTATION;
import static io.goobi.viewer.api.rest.v1.ApiUrls.ANNOTATIONS_COMMENT;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_MANIFEST;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_PAGES_CANVAS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_RECORD;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_SECTIONS;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_SECTIONS_RANGE;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDateTime;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONObject;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import de.intranda.api.annotation.AgentType;
import de.intranda.api.annotation.GeoLocation;
import de.intranda.api.annotation.IResource;
import de.intranda.api.annotation.ISelector;
import de.intranda.api.annotation.SimpleResource;
import de.intranda.api.annotation.oa.OpenAnnotation;
import de.intranda.api.annotation.wa.Agent;
import de.intranda.api.annotation.wa.Dataset;
import de.intranda.api.annotation.wa.FragmentSelector;
import de.intranda.api.annotation.wa.SpecificResource;
import de.intranda.api.annotation.wa.TextualResource;
import de.intranda.api.annotation.wa.TypedResource;
import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.annotation.wa.index.AnnotationTargets;
import de.intranda.api.deserializer.ResourceDeserializer;
import io.goobi.viewer.api.rest.AbstractApiUrlManager;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.AnnotationFileStore;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.model.security.user.User;

/**
 * @author Florian Alpers
 */
public class AnnotationConverter {

    private static final Logger logger = LogManager.getLogger(AnnotationConverter.class);

    private static final String COMMENTS_GENERATOR_NAME = "Goobi viewer comments";

    private final AbstractApiUrlManager urls;
    private final ObjectMapper mapper;

    public AnnotationConverter() {
        this(DataManager.getInstance()
                .getRestApiManager()
                .getDataApiManager()
                .orElseThrow(() -> new IllegalStateException("No api manager available")));
    }

    public AnnotationConverter(AbstractApiUrlManager urls) {
        this.urls = urls;
        this.mapper = createMapper();
    }

    private static ObjectMapper createMapper() {
        ObjectMapper m = new ObjectMapper();
        m.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        m.configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, true);
        m.registerModule(new JavaTimeModule());
        // Bodies and targets are read as generic resources (TextualBody, GeoJSON Feature, Dataset, authority resource, ...)
        m.registerModule(new SimpleModule().addDeserializer(IResource.class, new ResourceDeserializer()));
        return m;
    }

    /**
     * The mapper used to read and write annotation bodies, targets and {@link WebAnnotation} JSON.
     *
     * @return the configured {@link ObjectMapper}
     */
    public ObjectMapper getMapper() {
        return mapper;
    }

    /**
     * Identifier used in the annotation URI: the annotationId.
     *
     * @throws IllegalStateException if the annotation has no annotationId
     */
    private static String getUriId(PersistentAnnotation anno) {
        if (StringUtils.isNotBlank(anno.getAnnotationId())) {
            return anno.getAnnotationId();
        }
        throw new IllegalStateException("Annotation has no annotationId: " + anno);
    }

    private URI getWebAnnotationURI(String id) {
        return URI.create(this.urls.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION).params(id).build());
    }

    private URI getOpenAnnotationURI(String id) {
        return URI.create(this.urls.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION).params(id).query("format", "oa").build());
    }

    private URI getWebAnnotationCommentURI(String id) {
        return URI.create(urls.path(ANNOTATIONS, ANNOTATIONS_COMMENT).params(id).build());
    }

    /**
     * Reads the annotation id (last path segment) from an annotation or comment URI of this viewer.
     *
     * @param id URI of an annotation
     * @return the annotation id; empty if the URI is null or not an annotation/comment URI of this viewer
     * @throws IllegalArgumentException if the URI is an annotation URI of this viewer but the id is not a valid annotation id
     */
    public Optional<String> parseAnnotationId(URI id) {
        if (id == null) {
            return Optional.empty();
        }
        String uri = id.toString();
        int queryStart = uri.indexOf('?');
        if (queryStart >= 0) {
            uri = uri.substring(0, queryStart);
        }
        for (String template : new String[] { urls.path(ANNOTATIONS, ANNOTATIONS_ANNOTATION).build(),
                urls.path(ANNOTATIONS, ANNOTATIONS_COMMENT).build() }) {
            String prefix = template.substring(0, template.indexOf("{id}"));
            if (uri.startsWith(prefix)) {
                String rest = uri.substring(prefix.length());
                if (rest.endsWith("/")) {
                    rest = rest.substring(0, rest.length() - 1);
                }
                return Optional.of(AnnotationFileStore.checkAnnotationId(rest));
            }
        }
        return Optional.empty();
    }

    /**
     * Parses a stored body or target string. JSON is read as {@link IResource} via {@link ResourceDeserializer}, a bare absolute URI becomes a
     * {@link SimpleResource}, any other text a {@link TextualResource}.
     */
    private IResource parseResource(String value, boolean strict) throws IOException {
        String trimmed = value.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("\"")) {
            try {
                return mapper.readValue(trimmed, IResource.class);
            } catch (JsonProcessingException e) {
                if (strict) {
                    throw e;
                }
                logger.trace("Error reading '{}' as resource: {}", value, e.toString());
                return new TextualResource(value);
            }
        }
        try {
            URI uri = new URI(trimmed);
            if (uri.isAbsolute()) {
                return new SimpleResource(uri);
            }
        } catch (URISyntaxException e) {
            // not a URI
        }
        return new TextualResource(value);
    }

    /**
     * Gets the annotation target as an WebAnnotation {@link de.intranda.api.annotation.IResource} java object.
     *
     * @param anno the annotation whose target is to be resolved
     * @return the annotation target as a WebAnnotation resource, or null if no target is set
     * @throws java.io.IOException if any.
     */
    public IResource getTargetAsResource(PersistentAnnotation anno) throws IOException {
        return getTargetAsResource(anno, false);
    }

    private IResource getTargetAsResource(PersistentAnnotation anno, boolean strict) throws IOException {
        if (StringUtils.isBlank(anno.getTarget())) {
            return null;
        }
        IResource resource = parseResource(anno.getTarget(), strict);
        URI targetURI = getTargetURI(anno);
        if (targetURI == null) {
            return resource;
        }
        // Normalize the target URI to the canonical canvas/manifest URI of this viewer
        if (resource instanceof SpecificResource specificResource) {
            return new SpecificResource(targetURI, specificResource.getSelector());
        } else if (resource instanceof TypedResource typedResource && !(resource instanceof TextualResource)) {
            return new TypedResource(targetURI, typedResource.getType(), typedResource.getFormat(), typedResource.getProfile());
        } else {
            return new SimpleResource(targetURI);
        }
    }

    private URI getTargetURI(PersistentAnnotation anno) {
        if (StringUtils.isNotBlank(anno.getTargetPI()) && anno.getTargetPageOrder() != null) {
            return URI.create(this.urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).params(anno.getTargetPI(), anno.getTargetPageOrder()).build());
        } else if (StringUtils.isNotBlank(anno.getTargetPI())) {
            return URI.create(this.urls.path(RECORDS_RECORD, RECORDS_MANIFEST).params(anno.getTargetPI()).build());
        } else {
            return null;
        }
    }

    /**
     * Gets the annotation target as an OpenAnnotation {@link de.intranda.api.annotation.IResource} java object.
     *
     * @param anno the annotation whose target is to be resolved
     * @return the annotation target as an OpenAnnotation resource, or null if no target is set
     * @throws java.io.IOException if any.
     */
    public IResource getTargetAsOAResource(PersistentAnnotation anno) throws IOException {
        IResource resource = getTargetAsResource(anno);
        if (resource != null) {
            if (resource instanceof SpecificResource && ((SpecificResource) resource).getSelector() instanceof FragmentSelector) {
                FragmentSelector selector = (FragmentSelector) ((SpecificResource) resource).getSelector();
                ISelector oaSelector = new de.intranda.api.annotation.oa.FragmentSelector(selector.getFragment());
                return new de.intranda.api.annotation.oa.SpecificResource(resource.getId(), oaSelector);
            }
            return resource;
        }
        return null;

    }

    /**
     * Gets the body of the given annotation as a resource.
     *
     * @param anno the annotation whose body is to be resolved
     * @return the annotation body as a resource, or null if no body is set
     * @throws java.io.IOException if any.
     */
    public IResource getBodyAsResource(PersistentAnnotation anno) throws IOException {
        if (StringUtils.isBlank(anno.getBody())) {
            return null;
        }
        String body = anno.getBody().trim();
        if (body.startsWith("{")) {
            return mapper.readValue(body, IResource.class);
        }
        return new TextualResource(anno.getBody());
    }

    /**
     * getBodyAsOAResource.
     *
     * @param anno the annotation whose body is to be resolved as OA resource
     * @return the annotation body as an OpenAnnotation resource, or null if no body is set
     * @throws java.io.IOException if any.
     */
    public IResource getBodyAsOAResource(PersistentAnnotation anno) throws IOException {
        if (anno.getBody() != null && anno.getBody().startsWith("{")) {
            ObjectMapper mapper = new ObjectMapper();
            mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
            mapper.configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, true);
            mapper.registerModule(new JavaTimeModule());

            JSONObject json = new JSONObject(anno.getBody());
            String annoType = Optional.ofNullable(json.getString("type")).orElse("TextualResource");

            switch (annoType) {
                case "Feature":
                    return mapper.readValue(anno.getBody(), GeoLocation.class);
                case "AuthorityResource":
                    return mapper.readValue(anno.getBody(), TypedResource.class);
                case "Dataset":
                    return mapper.readValue(anno.getBody(), Dataset.class);
                case "TextualBody":
                default:
                    return getBodyAsTextualResource(anno.getBody(), mapper);
            }

        } else if (StringUtils.isNotBlank(anno.getBody())) {
            return new TextualResource(anno.getBody());
        }
        return null;
    }

    /**
     * getBodyAsOAResource.
     *
     * @param bodyString the annotation body JSON string to parse as a textual resource
     * @param mapper Jackson ObjectMapper used for JSON deserialization
     * @return the annotation body as an OpenAnnotation textual resource
     * @throws java.io.IOException if any.
     */
    private IResource getBodyAsTextualResource(String bodyString, ObjectMapper mapper) throws IOException {
        try {
            TextualResource body =
                    mapper.readValue(bodyString, TextualResource.class);
            de.intranda.api.annotation.oa.TextualResource oaBody = new de.intranda.api.annotation.oa.TextualResource(body.getText());
            return oaBody;
        } catch (ClassCastException e) {
            //in case the annotation is already an oa resource
            de.intranda.api.annotation.oa.TextualResource body =
                    mapper.readValue(bodyString, de.intranda.api.annotation.oa.TextualResource.class);
            return body;
        }
    }

    /**
     * Gets the annotation as an {@link de.intranda.api.annotation.wa.WebAnnotation} java object.
     *
     * @param anno the persistent annotation to convert
     * @return the WebAnnotation representation of the given persistent annotation
     * @throws DAOException if a database error occurs
     */
    public WebAnnotation getAsWebAnnotation(PersistentAnnotation anno) {
        try {
            return getAsWebAnnotation(anno, false);
        } catch (IOException e) {
            // cannot happen in tolerant mode
            throw new IllegalStateException(e);
        }
    }

    /**
     * Strict variant of {@link #getAsWebAnnotation(PersistentAnnotation)} for writing annotations to their primary storage: instead of omitting
     * parts that cannot be converted, it fails.
     *
     * @param anno the persistent annotation to convert
     * @return the WebAnnotation representation of the given persistent annotation
     * @throws IOException if the generator (question and campaign), the body or the target cannot be resolved
     */
    public WebAnnotation getAsWebAnnotationStrict(PersistentAnnotation anno) throws IOException {
        return getAsWebAnnotation(anno, true);
    }

    private WebAnnotation getAsWebAnnotation(PersistentAnnotation anno, boolean strict) throws IOException {
        String id = getUriId(anno);
        URI uri;
        if (anno instanceof Comment) {
            uri = getWebAnnotationCommentURI(id);
        } else {
            uri = getWebAnnotationURI(id);
        }
        WebAnnotation annotation = new WebAnnotation(uri);
        annotation.setCreated(anno.getDateCreated());
        annotation.setModified(anno.getDateModified());
        annotation.setMotivation(anno.getMotivation());
        annotation.setRights(anno.getAccessCondition());
        if (anno.getPublicationStatus() != null) {
            annotation.setStatus(anno.getPublicationStatus().name());
        }
        if (anno.getCreatorId() != null) {
            // Only the URI: a stored name would outlive the user account and may contain the e-mail address. Names are resolved from the
            // user id when displayed.
            annotation.setCreator(new Agent(User.getIdAsURI(anno.getCreatorId()), AgentType.PERSON, null));
        }
        if (anno instanceof Comment) {
            annotation.setGenerator(new Agent(AnnotationGenerators.COMMENTS, AgentType.SOFTWARE, COMMENTS_GENERATOR_NAME));
        } else if (anno.getGeneratorId() != null) {
            try {
                annotation.setGenerator(getGeneratorAgent(anno));
            } catch (IOException e) {
                if (strict) {
                    throw e;
                }
                logger.error("Error getting generator of web annotation for {}: {}", anno, e.getMessage());
            }
        } else if (anno.getRetainedGenerator() != null) {
            // e.g. annotations of a deleted campaign question: keep their generator
            annotation.setGenerator(anno.getRetainedGenerator());
        }
        try {
            annotation.setBody(getBodyAsResource(anno));
        } catch (IOException | RuntimeException e) {
            if (strict) {
                throw new IOException("Cannot read body of annotation " + anno.getAnnotationId() + ": " + e.getMessage(), e);
            }
            logger.error("Error reading body of annotation {}", anno, e);
        }
        try {
            annotation.setTarget(getTargetAsResource(anno, strict));
        } catch (IOException | RuntimeException e) {
            if (strict) {
                throw new IOException("Cannot read target of annotation " + anno.getAnnotationId() + ": " + e.getMessage(), e);
            }
            logger.error("Error reading target of annotation {}", anno, e);
        }
        return annotation;
    }

    private static Agent getGeneratorAgent(PersistentAnnotation anno) throws IOException {
        Question generator;
        try {
            generator = anno.getGenerator();
        } catch (DAOException e) {
            throw new IOException("Cannot load question " + anno.getGeneratorId() + ": " + e.getMessage(), e);
        }
        if (generator == null) {
            throw new IOException("Question " + anno.getGeneratorId() + " not found");
        }
        if (generator.getOwner() == null || generator.getOwner().getId() == null) {
            throw new IOException("Question " + anno.getGeneratorId() + " has no campaign");
        }
        return new Agent(generator.getIdAsURI(), AgentType.SOFTWARE, generator.getOwner().getTitle());
    }

    /**
     * Gets the annotation as an {@link de.intranda.api.annotation.oa.OpenAnnotation} java object.
     *
     * @param anno persistent annotation to convert to an OpenAnnotation object
     * @return the OpenAnnotation representation of the given persistent annotation
     * @throws com.fasterxml.jackson.core.JsonParseException if any.
     * @throws com.fasterxml.jackson.databind.JsonMappingException if any.
     * @throws java.io.IOException if any.
     */
    public OpenAnnotation getAsOpenAnnotation(PersistentAnnotation anno) {
        URI uri = getOpenAnnotationURI(getUriId(anno));
        OpenAnnotation annotation = new OpenAnnotation(uri);
        try {
            annotation.setBody(getBodyAsOAResource(anno));
            annotation.setTarget(getTargetAsOAResource(anno));
            annotation.setMotivation(anno.getMotivation());
        } catch (IOException e) {
            logger.error("Error creating open annotation from " + anno, e);
        }

        return annotation;
    }

    /**
     * Converts a web annotation to a {@link PersistentAnnotation}, taking record and page from the annotation target.
     *
     * @param anno the web annotation to convert
     * @return {@link PersistentAnnotation}
     */
    public PersistentAnnotation getAsPersistentAnnotation(WebAnnotation anno) {
        return getAsPersistentAnnotation(anno, getPI(anno.getTarget()).orElse(null), getPageNo(anno.getTarget()).orElse(null));
    }

    /**
     * Converts a web annotation to a {@link PersistentAnnotation}. Annotations generated by the comment function become {@link Comment}s, all
     * others {@link CrowdsourcingAnnotation}s.
     * <p>
     * Note: Annotations with the generator {@link AnnotationGenerators#CROWDSOURCING_MODULE} belong to the crowdsourcing module. They must not be
     * edited via the viewer savers/deleters, and listers must exclude them with their base query.
     *
     * @param anno the web annotation to convert
     * @param pi persistent identifier of the target record
     * @param pageOrder order of the target page; null for record level annotations
     * @return {@link PersistentAnnotation}
     * @should keep deleted campaign question generator
     */
    public PersistentAnnotation getAsPersistentAnnotation(WebAnnotation anno, String pi, Integer pageOrder) {
        URI generator = anno.getGenerator() != null ? anno.getGenerator().getId() : null;
        boolean comment = AnnotationGenerators.isComments(generator);
        PersistentAnnotation ret = comment ? new Comment() : new CrowdsourcingAnnotation();
        if (anno.getId() != null) {
            ret.setAnnotationId(AnnotationTargets.annotationId(anno.getId()));
        }
        ret.setPublicationStatus(parseStatus(anno.getStatus(), anno.getId()));
        if (anno.getCreator() != null && anno.getCreator().getId() != null) {
            try {
                ret.setCreatorId(User.getId(anno.getCreator().getId()));
            } catch (NumberFormatException e) {
                logger.warn("Cannot read creator id of annotation {}: {}", anno.getId(), anno.getCreator().getId());
            }
        }
        if (AnnotationGenerators.DELETED_CAMPAIGN_QUESTION.equals(generator)) {
            // no campaign question to refer to; the generator must survive saving (e.g. anonymization)
            ret.setRetainedGenerator(anno.getGenerator());
        } else if (!comment && generator != null) {
            try {
                ret.setGeneratorId(Question.getQuestionId(generator));
            } catch (NumberFormatException e) {
                logger.warn("Cannot read generator id of annotation {}: {}", anno.getId(), generator);
            }
        }
        ret.setMotivation(anno.getMotivation());
        ret.setAccessCondition(anno.getRights());
        ret.setBody(writeResource(anno.getBody()));
        ret.setTarget(writeResource(anno.getTarget()));
        ret.setDateCreated(anno.getCreated());
        ret.setDateModified(anno.getModified());
        LocalDateTime version = anno.getModified() != null ? anno.getModified() : anno.getCreated();
        ret.setLoadedVersion(version);
        ret.setTargetPI(pi);
        ret.setTargetPageOrder(pageOrder);
        return ret;
    }

    private static PublicationStatus parseStatus(String status, URI annotationId) {
        if (StringUtils.isBlank(status)) {
            return PublicationStatus.PUBLISHED;
        }
        try {
            return PublicationStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            logger.warn("Unknown publication status '{}' of annotation {}, treating it as {}", status, annotationId, PublicationStatus.PRIVATE);
            return PublicationStatus.PRIVATE;
        }
    }

    private String writeResource(IResource resource) {
        if (resource == null) {
            return null;
        }
        try {
            return mapper.writeValueAsString(resource);
        } catch (JsonProcessingException e) {
            logger.error("Error writing resource {} to string.", resource, e);
            return null;
        }
    }

    /**
     * @param target annotation target resource to extract PI from
     * @return Optional<String>
     */
    private Optional<String> getPI(IResource target) {
        if (target.getId() != null) {
            String uri = target.getId().toString();

            String pi = urls.parseParameter(urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).build(), uri, "{pi}");
            if (StringUtils.isNotBlank(pi)) {
                return Optional.of(pi);
            }

            pi = urls.parseParameter(urls.path(RECORDS_RECORD, RECORDS_MANIFEST).build(), uri, "{pi}");
            if (StringUtils.isNotBlank(pi)) {
                return Optional.of(pi);
            }

            pi = urls.parseParameter(urls.path(RECORDS_SECTIONS, RECORDS_SECTIONS_RANGE).build(), uri, "{pi}");
            if (StringUtils.isNotBlank(pi)) {
                return Optional.of(pi);
            }

        }
        return Optional.empty();
    }

    private Optional<String> getDivId(IResource target) {
        if (target.getId() != null) {
            String uri = target.getId().toString();

            String id = urls.parseParameter(urls.path(RECORDS_SECTIONS, RECORDS_SECTIONS_RANGE).build(), uri, "{divId}");
            if (StringUtils.isNotBlank(id)) {
                return Optional.of(id);
            }

        }
        return Optional.empty();
    }

    /**
     * @param target annotation target resource to extract page number from
     * @return Optional<Integer>
     */
    private Optional<Integer> getPageNo(IResource target) {
        if (target.getId() != null) {
            String uri = target.getId().toString();
            String pageNo = urls.parseParameter(urls.path(RECORDS_PAGES, RECORDS_PAGES_CANVAS).build(), uri, "{pageNo}");
            if (StringUtils.isNotBlank(pageNo) && pageNo.matches("\\d+")) {
                return Optional.of(Integer.parseInt(pageNo));
            }
        }
        return Optional.empty();
    }
}
