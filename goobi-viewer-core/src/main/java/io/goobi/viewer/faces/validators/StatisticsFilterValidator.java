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
package io.goobi.viewer.faces.validators;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.FacesValidator;
import jakarta.faces.validator.Validator;
import jakarta.faces.validator.ValidatorException;

import org.apache.commons.lang3.StringUtils;

import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.solr.access.FilterInput;

/**
 * Validates the filter of a CMS statistics chart against the grammar of {@link FilterInput#parse(String)}, then checks syntax and hit
 * count like {@link SolrQueryValidator}.
 */
@FacesValidator("statisticsFilterValidator")
public class StatisticsFilterValidator implements Validator<String> {

    private final Validator<String> hitCountValidator;

    /**
     * Creates a new StatisticsFilterValidator instance that checks hit counts with {@link SolrQueryValidator}.
     */
    public StatisticsFilterValidator() {
        this(new SolrQueryValidator());
    }

    /**
     * Creates a new StatisticsFilterValidator instance with the given hit count validator.
     *
     * @param hitCountValidator validator that receives the rebuilt filter
     */
    StatisticsFilterValidator(Validator<String> hitCountValidator) {
        this.hitCountValidator = hitCountValidator;
    }

    /**
     * {@inheritDoc}
     *
     * <p>The hit count is checked on the filter as {@link FilterInput#parse(String)} rebuilds it, which is the form the statistics
     * endpoints send to Solr.
     *
     * @should check hit count on rebuilt filter
     * @should reject filter outside the grammar with an error message
     */
    @Override
    public void validate(FacesContext context, UIComponent component, String value) throws ValidatorException {
        if (StringUtils.isEmpty(value)) {
            return;
        }
        String parsed;
        try {
            parsed = FilterInput.parse(value);
        } catch (IllegalArgumentException e) {
            FacesMessage msg = new FacesMessage(ViewerResourceBundle.getTranslation("cms_component__chart_filter_invalid", null), "");
            msg.setSeverity(FacesMessage.SEVERITY_ERROR);
            throw new ValidatorException(msg);
        }
        hitCountValidator.validate(context, component, parsed);
    }

    /**
     * Checks whether the given filter is empty or in the grammar of {@link FilterInput#parse(String)}.
     *
     * @param value filter to check
     * @return true if the filter is empty or accepted; false otherwise
     * @should accept empty and allowlisted filters
     * @should reject filters outside the grammar
     */
    public boolean validate(String value) {
        if (StringUtils.isEmpty(value)) {
            return true;
        }
        try {
            FilterInput.parse(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
