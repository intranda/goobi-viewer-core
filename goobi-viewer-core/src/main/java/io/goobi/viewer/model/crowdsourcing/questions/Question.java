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
package io.goobi.viewer.model.crowdsourcing.questions;

import java.io.IOException;
import java.io.Serializable;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import org.apache.commons.lang3.StringUtils;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.eclipse.persistence.annotations.Mutable;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.converter.StringListConverter;
import io.goobi.viewer.dao.converter.TranslatedTextConverter;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.normdata.NormdataAuthority;
import io.goobi.viewer.model.translations.IPolyglott;
import io.goobi.viewer.model.translations.TranslatedText;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * An annotation generator to create a specific type of annotation for a specific question. One or more of these may be contained within a
 * {@link io.goobi.viewer.model.crowdsourcing.campaigns.Campaign}
 *
 * @author Florian Alpers
 */
@Entity
@Table(name = "cs_questions")
@JsonInclude(Include.NON_EMPTY)
public class Question implements Serializable {

    private static final long serialVersionUID = 1230983333894006339L;

    private static final Logger logger = LogManager.getLogger(Question.class);

    private static final String URI_ID_TEMPLATE =
            DataManager.getInstance().getConfiguration().getRestApiUrl() + "crowdsourcing/campaigns/{campaignId}/questions/{questionId}";
    private static final String URI_ID_REGEX = "/crowdsourcing/campaigns/(\\d{1,19})/questions/(\\d{1,19})/?$";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "question_id")
    private Long id;

    @ManyToOne
    @JoinColumn(name = "owner_id")
    @JsonIgnore
    private Campaign owner;

    @Column(name = "text", nullable = true, columnDefinition = "LONGTEXT")
    @Convert(converter = TranslatedTextConverter.class)
    @Mutable
    private TranslatedText text;

    @Enumerated(EnumType.STRING)
    @Column(name = "question_type", nullable = false)
    private QuestionType questionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_selector", nullable = false)
    private TargetSelector targetSelector;

    @Column(name = "target_frequency", nullable = false)
    private int targetFrequency;

    @Column(name = "metadata_fields", nullable = true, columnDefinition = "LONGTEXT")
    @Convert(converter = StringListConverter.class)
    @Mutable
    private List<String> metadataFields = new ArrayList<>();

    @Transient
    private Map<String, Boolean> metadataFieldSelection = null;

    /**
     * Empty constructor.
     */
    public Question() {
        text = new TranslatedText();
    }

    /**
     * Constructor setting the owning campaign.
     *
     * @param owner campaign that owns this question
     */
    public Question(Campaign owner) {
        this();
        this.owner = owner;
    }

    /**
     *
     * Constructor setting the owning campaign as well as the type of annotation to be generated.
     *
     * @param questionType type of annotation this question generates
     * @param targetSelector scope selector for annotation targets
     * @param targetFrequency how often this question may be answered per target
     * @param owner campaign that owns this question
     */
    public Question(QuestionType questionType, TargetSelector targetSelector, int targetFrequency, Campaign owner) {
        this(owner);
        this.questionType = questionType;
        this.targetSelector = targetSelector;
        this.targetFrequency = targetFrequency;
    }

    /**
     * 
     * @param orig question to copy
     */
    public Question(Question orig) {
        this.id = orig.id;
        this.owner = orig.owner;
        this.questionType = orig.questionType;
        this.targetFrequency = orig.targetFrequency;
        this.targetSelector = orig.targetSelector;
        this.text = new TranslatedText(orig.text, IPolyglott.getLocalesStatic(), IPolyglott.getCurrentLocale());
        this.metadataFields = new ArrayList<>(orig.metadataFields);
    }

    /**
     * Creates a clone of the given question with the given campaign as owner.
     *
     * @param orig question to copy
     * @param campaign crowdsourcing campaign to set as owner
     */
    public Question(Question orig, Campaign campaign) {
        this(orig);
        this.owner = campaign;
    }

    /**
     * Call when metadata list changes.
     */
    public void serializeMetadataFields() {
        if (QuestionType.METADATA.equals(getQuestionType())) {
            this.metadataFields =
                    getMetadataFieldSelection().entrySet().stream().filter(Entry::getValue).map(Entry::getKey).collect(Collectors.toList());
        }
    }

    /**
     * getAvailableQuestionTypes.
     *
     * @return available values of the QuestionType enum
     */
    @JsonIgnore
    public List<QuestionType> getAvailableQuestionTypes() {
        return Arrays.asList(QuestionType.values());
    }

    /**
     * getAvailableTargetSelectors.
     *
     * @return available values of the TargetSelector enum
     */
    @JsonIgnore
    public List<TargetSelector> getAvailableTargetSelectors() {
        return Arrays.asList(TargetSelector.values());
    }

    /**
     * Getter for the field <code>id</code>.
     *
     * @return the database primary key of this question
     */
    @JsonIgnore
    public Long getId() {
        return id;
    }

    /**
     * Setter for the field <code>id</code>.
     *
     * @param id the database primary key to set
     */
    public void setId(Long id) {
        this.id = id;
    }

    /**
     * Getter for the field <code>owner</code>.
     *
     * @return the campaign this question belongs to
     */
    public Campaign getOwner() {
        return owner;
    }

    /**
     * Setter for the field <code>owner</code>.
     *
     * @param owner the campaign this question belongs to
     */
    public void setOwner(Campaign owner) {
        this.owner = owner;
    }

    
    public TranslatedText getText() {
        return text;
    }

    /**
     * Getter for the field <code>questionType</code>.
     *
     * @return the type of annotation this question requests from contributors
     */
    public QuestionType getQuestionType() {
        return questionType;
    }

    /**
     * Setter for the field <code>questionType</code>.
     *
     * @param questionType the type of annotation this question requests from contributors
     */
    public void setQuestionType(QuestionType questionType) {
        this.questionType = questionType;
    }

    /**
     * Getter for the field <code>targetSelector</code>.
     *
     * @return the selector defining which part of the record this question targets
     */
    public TargetSelector getTargetSelector() {
        return targetSelector;
    }

    /**
     * Setter for the field <code>targetSelector</code>.
     *
     * @param targetSelector the selector defining which part of the record this question targets
     */
    public void setTargetSelector(TargetSelector targetSelector) {
        this.targetSelector = targetSelector;
    }

    /**
     * Getter for the field <code>targetFrequency</code>.
     *
     * @return the number of times this question should be answered per target
     */
    public int getTargetFrequency() {
        return targetFrequency;
    }

    
    public List<String> getMetadataFields() {
        return metadataFields;
    }

    
    public void setMetadataFields(List<String> metadataFields) {
        this.metadataFields = new ArrayList<>(metadataFields);
    }

    public void addMetadataField(String field) {
        this.metadataFields.add(field);
    }

    public void removeMetadataField(String field) {
        this.metadataFields.remove(field);
    }

    
    public void setMetadataToAdd(String metadataToAdd) {
        if (StringUtils.isNotBlank(metadataToAdd)) {
            addMetadataField(metadataToAdd);
        }
    }

    
    public String getMetadataToAdd() {
        return "";
    }

    /**
     *
     * @return a list of all "MD_" fields from solr
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     */
    @JsonIgnore
    public List<String> getAvailableMetadataFields() throws IndexUnreachableException {
        Locale locale = BeanUtils.getLocale();
        return IndexAccess.unrestricted(UnrestrictedUse.SCHEMA)
                .getAllFieldNames()
                .stream()
                .filter(field -> field.startsWith("MD_"))
                .filter(field -> !field.endsWith("_UNTOKENIZED"))
                .map(field -> field.replaceAll("_LANG_.*", ""))
                //        .filter(field -> !this.metadataFields.contains(field))
                .distinct()
                .sorted((f1, f2) -> Messages.translate(f1, locale).compareToIgnoreCase(Messages.translate(f2, locale)))
                .collect(Collectors.toList());
    }

    /**
     * Setter for the field <code>targetFrequency</code>.
     *
     * @param targetFrequency the number of times this question should be answered per target resource
     */
    public void setTargetFrequency(int targetFrequency) {
        this.targetFrequency = targetFrequency;
    }

    /**
     * Get the {@link #id} of a question from an URI identifier.
     *
     * @param idAsURI URI identifier containing the question ID
     * @return the numeric question ID extracted from the URI, or null if not found
     * @should extract question ID from crowdsourcing question URI path
     */
    public static Long getQuestionId(URI idAsURI) {
        Matcher matcher = Pattern.compile(URI_ID_REGEX).matcher(idAsURI.toString());
        if (matcher.find()) {
            String idString = matcher.group(2);
            return Long.parseLong(idString);
        }

        return null;
    }

    /**
     * Get the {@link io.goobi.viewer.model.crowdsourcing.campaigns.Campaign#id} of the owning campaign from an URI identifier of a question.
     *
     * @param idAsURI URI identifier containing the campaign ID segment
     * @return the numeric campaign ID extracted from the URI, or null if not found
     * @should extract campaign ID from crowdsourcing campaign URI path
     */
    public static Long getCampaignId(URI idAsURI) {
        Matcher matcher = Pattern.compile(URI_ID_REGEX).matcher(idAsURI.toString());
        if (matcher.find()) {
            String idString = matcher.group(1);
            return Long.parseLong(idString);
        }

        return null;
    }

    /**
     * getIdAsURI.
     *
     * @return The URI identifier for this question from the question and campaign id
     */
    @JsonProperty("id")
    public URI getIdAsURI() {
        return URI
                .create(URI_ID_TEMPLATE.replace("{campaignId}", this.getOwner().getId().toString()).replace("{questionId}", this.getId().toString()));
    }

    /**
     * Currently only returns GND authority data.
     *
     * @return Normdata authority data if the question type is NORMDATA, otherwise null
     */
    @JsonProperty("authorityData")
    public NormdataAuthority getAuthorityData() {
        if (QuestionType.NORMDATA.equals(getQuestionType())) {
            return NormdataAuthority.GND;
        }

        return null;
    }

    /**
     * @return a map of all available metadata fields to a boolean indicating whether each field is selected for this question
     * @throws IOException if an I/O error occurs
     * @throws SolrServerException if the Solr server returns an error
     */
    public Map<String, Boolean> getMetadataFieldSelection() {
        if (this.metadataFieldSelection == null) {
            try {
                this.metadataFieldSelection =
                        getAvailableMetadataFields().stream().collect(Collectors.toMap(field -> field, field -> this.metadataFields.contains(field)));
            } catch (IndexUnreachableException e) {
                //If the possible fields cannot be retrieved from solr, just show the already selected ones
                logger.error("Failed to load all possible metadata fields: {}", e.getMessage());
                this.metadataFieldSelection = this.metadataFields.stream().collect(Collectors.toMap(field -> field, field -> Boolean.TRUE));
            }
        }
        return metadataFieldSelection;
    }

    public List<String> getSelectedMetadataFields() {
        return this.getMetadataFieldSelection().entrySet().stream().filter(Entry::getValue).map(Entry::getKey).collect(Collectors.toList());
    }

}