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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.validator.Validator;
import jakarta.faces.validator.ValidatorException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrSearchIndex;

class StatisticsFilterValidatorTest extends AbstractTest {

    private SolrSearchIndex previousIndex;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        previousIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex searchIndex = Mockito.mock(SolrSearchIndex.class);
        Mockito.when(searchIndex.getAllIndexFieldNames()).thenReturn(List.of("DC", "DOCSTRCT", "YEARPUBLISH", "PI"));
        DataManager.getInstance().injectSearchIndex(searchIndex);
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectSearchIndex(previousIndex);
    }

    /**
     * @see StatisticsFilterValidator#validate(String)
     * @verifies accept empty and allowlisted filters
     */
    @Test
    void validate_shouldAcceptEmptyAndAllowlistedFilters() {
        StatisticsFilterValidator validator = new StatisticsFilterValidator();
        assertTrue(validator.validate(null));
        assertTrue(validator.validate(""));
        assertTrue(validator.validate("DC:zeitschriften"));
        assertTrue(validator.validate("+DC:idxtest -DOCSTRCT:volume"));
        assertTrue(validator.validate("+DC:a.b* +YEARPUBLISH:[1800 TO *]"));
    }

    /**
     * @see StatisticsFilterValidator#validate(String)
     * @verifies reject filters outside the grammar
     */
    @Test
    void validate_shouldRejectFiltersOutsideTheGrammar() {
        StatisticsFilterValidator validator = new StatisticsFilterValidator();
        assertFalse(validator.validate("{!join from=PI_TOPSTRUCT to=PI}DOCTYPE:PAGE"));
        assertFalse(validator.validate("UNKNOWNFIELD:x"));
        assertFalse(validator.validate("DC:a DC:b"));
        assertFalse(validator.validate("*:*"));
    }

    /**
     * @see StatisticsFilterValidator#validate(jakarta.faces.context.FacesContext, jakarta.faces.component.UIComponent, String)
     * @verifies check hit count on rebuilt filter
     */
    @Test
    @SuppressWarnings("unchecked")
    void validate_shouldCheckHitCountOnRebuiltFilter() {
        Validator<String> hitCountValidator = mock(Validator.class);
        new StatisticsFilterValidator(hitCountValidator).validate(null, null, "PI:urn:nbn:de:1");
        verify(hitCountValidator).validate(any(), any(), eq("PI:urn\\:nbn\\:de\\:1"));
    }

    /**
     * @see StatisticsFilterValidator#validate(jakarta.faces.context.FacesContext, jakarta.faces.component.UIComponent, String)
     * @verifies reject filter outside the grammar with an error message
     */
    @Test
    @SuppressWarnings("unchecked")
    void validate_shouldRejectFilterOutsideTheGrammarWithAnErrorMessage() {
        Validator<String> hitCountValidator = mock(Validator.class);
        StatisticsFilterValidator validator = new StatisticsFilterValidator(hitCountValidator);
        ValidatorException e = assertThrows(ValidatorException.class, () -> validator.validate(null, null, "DC:a DC:b"));
        assertEquals(FacesMessage.SEVERITY_ERROR, e.getFacesMessage().getSeverity());
        verifyNoInteractions(hitCountValidator);
    }
}
