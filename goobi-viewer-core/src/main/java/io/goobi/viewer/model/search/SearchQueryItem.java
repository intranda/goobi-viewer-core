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
package io.goobi.viewer.model.search;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.util.ClientUtils;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.SearchBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.jsf.CheckboxSelectable;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import jakarta.faces.event.ValueChangeEvent;

/**
 * Field/operator/value tuple for the advanced search.
 */
public class SearchQueryItem implements Serializable {

    private static final long serialVersionUID = -367323410132252816L;

    /**
     * Enumerates the logical operators (AND, OR, NOT) available for combining values within a single search query item.
     */
    public enum SearchItemOperator {
        AND,
        OR,
        NOT;

        public String getLabel() {
            return ViewerResourceBundle.getTranslation("searchOperator_" + this.name(), null);
        }
    }

    private static final Logger logger = LogManager.getLogger(SearchQueryItem.class);

    private SearchBean searchBean;
    private final String template;
    /** Optional label message key, if different from field. */
    private String label;
    /** Index field to search. */
    private String field;

    /**
     * Lines of this query item.
     *
     * Uses CopyOnWriteArrayList to avoid ConcurrentModificationException during JSF
     * c:forEach iteration on searchAdvanced.xhtml: SearchBean is @SessionScoped, so
     * concurrent requests on the same session can mutate this list while another
     * thread iterates it. Writes (reset/add/remove) are rare and user-action driven.
     */
    private final List<SearchQueryItemLine> lines = new CopyOnWriteArrayList<>();

    private volatile boolean displaySelectItems = false;
    /** If >0, proximity search will be applied to phrase searches. */
    private int proximitySearchDistance = 0;
    /** Optional pre-selected value. */
    private String preselectValue;

    /**
     * Zero-argument constructor.
     */
    public SearchQueryItem() {
        this(null);

    }

    /**
     * @param template advanced search template name for field configuration lookup
     */
    public SearchQueryItem(String template) {
        this.template = template;
        this.lines.add(new SearchQueryItemLine());
    }

    @Override
    public int hashCode() {
        return Objects.hash(field, template, lines);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        SearchQueryItem other = (SearchQueryItem) obj;
        return Objects.equals(field, other.field) && Objects.equals(template, other.template)
                && Objects.equals(lines, other.lines);
    }

    /**
     * getAvailableOperators.
     *
     * @return a list of search item operators available for this query item (AND, OR, NOT)
     */
    public List<SearchItemOperator> getAvailableOperators() {
        return Arrays.asList(SearchItemOperator.AND, SearchItemOperator.OR, SearchItemOperator.NOT);
    }

    /**
     * getSelectItems.
     *
     * @param language locale language code for label translation.
     * @return a list of label-value pairs for the select dropdown of this query item's field
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<StringPair> getSelectItems(String language) throws PresentationException, IndexUnreachableException, DAOException {
        if (searchBean == null) {
            searchBean = BeanUtils.getSearchBean();
        }
        if (displaySelectItems && field != null) {
            List<StringPair> ret = searchBean.getAdvancedSearchSelectItems(field, language, isHierarchical());
            if (ret == null) {
                ret = new ArrayList<>();
                logger.warn("No values found for field: {}", field);
            }

            // Preselect configured value if it exists in the values list (only on first iteration)
            if (StringUtils.isNotEmpty(preselectValue)) {
                logger.trace("preselectValue found: {}", preselectValue);
                for (StringPair sp : ret) {
                    if (preselectValue.equalsIgnoreCase(sp.getOne())) {
                        if (!lines.isEmpty()) {
                            logger.trace("preselectValue set: {}", preselectValue);
                            lines.get(0).getValues().add(preselectValue);
                            preselectValue = null; // Remove after using
                        }
                        break;
                    }
                }
            }

            return ret;
        }

        return Collections.emptyList();
    }

    /**
     * 
     * @param language locale language code for label translation
     * @param additionalValues 0-n additional, manually added values
     * @return List&lt;CheckboxSelectable&lt;String&gt;&gt;
     * @throws DAOException if a database error occurs
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public List<CheckboxSelectable<String>> getCheckboxSelectables(String language, String... additionalValues)
            throws DAOException, PresentationException, IndexUnreachableException {
        List<CheckboxSelectable<String>> ret = this.getSelectItems(language)
                .stream()
                .map(item -> new CheckboxSelectable<String>(this.lines.get(0).getValues(), item.getOne(), s -> item.getTwo()))
                .collect(Collectors.toList());
        if (additionalValues != null && additionalValues.length > 0) {
            for (String additinalValue : additionalValues) {
                if (StringUtils.isNotEmpty(additinalValue)) {
                    ret.add(new CheckboxSelectable<>(this.lines.get(0).getValues(), additinalValue,
                            s -> ViewerResourceBundle.getTranslation(additinalValue, null)));
                }
            }
        }

        return ret;
    }

    /**
     * reset.
     */
    public void reset() {
        displaySelectItems = false;
        field = null;
        lines.clear();
        lines.add(new SearchQueryItemLine());
    }

    /**
     * 
     * @param lineIndex zero-based index of the line to check
     * @return true if multiple items are allowed and the given line is the last one, false otherwise
     */
    public boolean isDisplayAddNewItemButton(int lineIndex) {
        return isAllowMultipleItems() && isLastLine(lineIndex);
    }

    /**
     *
     * @param lineIndex zero-based index of the line to check
     * @return true if given line is first in list; false otherwise
     */
    public boolean isFirstLine(int lineIndex) {
        return lineIndex == 0;
    }

    /**
     *
     * @param lineIndex zero-based index of the line to check
     * @return true if given line is last in list; false otherwise
     */
    public boolean isLastLine(int lineIndex) {
        return lineIndex == lines.size() - 1;
    }

    /**
     *
     * @param afterIndex index after which to insert the new line; -1 to append
     * @return true if new line successfully added; false otherwise
     */
    public boolean addNewLine(int afterIndex) {
        if (afterIndex >= 0) {
            SearchQueryItemLine newLine = new SearchQueryItemLine();
            newLine.setOperator(SearchItemOperator.OR);
            SearchQueryItemLine precedingLine = lines.get(afterIndex);
            if (afterIndex == 0) {
                // Set operator to OR because it's usually not selectable in the first row
                precedingLine.setOperator(SearchItemOperator.OR);
            }
            lines.add(afterIndex + 1, newLine);
            return true;
        }

        return lines.add(new SearchQueryItemLine());
    }

    /**
     * removeLine.
     *
     * @param line query item line to remove from this item.
     * @should remove line correctly
     * @should not remove last remaining line
     * @return true if the line was removed successfully, false if it could not be removed (e.g. it is the last remaining line)
     */
    public boolean removeLine(SearchQueryItemLine line) {
        if (lines.size() > 1) {
            return lines.remove(line);
        }

        return false;
    }

    /**
     * isHierarchical.
     *
     * @return true or false
     */
    public boolean isHierarchical() {
        return DataManager.getInstance().getConfiguration().isAdvancedSearchFieldHierarchical(field, template, true);
    }

    /**
     * isRange.
     *
     * @return true or false
     */
    public boolean isRange() {
        return DataManager.getInstance().getConfiguration().isAdvancedSearchFieldRange(field, template, true);
    }

    /**
     * @return true if datepicker should be used for this field's range inputs
     */
    public boolean isDatepicker() {
        return DataManager.getInstance().getConfiguration().isAdvancedSearchFieldDatepicker(field, template, true);
    }

    /**
     * Checks whether the first line of this item will be searched as a range. Mirrors the conditions in
     * {@link #generateQuery(Set, boolean, boolean)}: both bounds must be set and the field must be configured as a range or datepicker
     * field, or be {@link SolrConstants#CALENDAR_DAY}.
     *
     * @return true if this item's first line represents a range search; false otherwise
     * @should return true for CALENDAR_DAY field with both values set
     * @should return false if value2 blank
     * @should return false if field not range datepicker or CALENDAR_DAY
     */
    public boolean isRangeQuery() {
        if (StringUtils.isBlank(getValue()) || StringUtils.isBlank(getValue2())) {
            return false;
        }
        return isRange() || isDatepicker() || SolrConstants.CALENDAR_DAY.equals(field);
    }

    /**
     * isUntokenizeForPhraseSearch.
     *
     * @return true or false
     */
    public boolean isUntokenizeForPhraseSearch() {
        return DataManager.getInstance().getConfiguration().isAdvancedSearchFieldUntokenizeForPhraseSearch(field, template, true);
    }

    /**
     * @return true if multiple search values are allowed for this query item, false otherwise
     */
    public boolean isAllowMultipleItems() {
        return DataManager.getInstance().getConfiguration().isAdvancedSearchFieldAllowMultipleItems(field, template, false);
    }

    /**
     * 
     * @return true if selected field is "all fields"; false otherwise
     */
    public boolean isAllFields() {
        return SearchHelper.SEARCH_FILTER_ALL.getField().equals(field);
    }

    /**
     *
     * @return Configured threshold for displayed select items
     */
    public int getDisplaySelectItemsThreshold() {
        return DataManager.getInstance().getConfiguration().getAdvancedSearchFieldDisplaySelectItemsThreshold(field, template, false);
    }

    
    public String getSelectType() {
        return DataManager.getInstance().getConfiguration().getAdvancedSearchFieldSelectType(field, template, false);
    }

    
    public String getReplaceRegex() {
        return DataManager.getInstance().getConfiguration().getAdvancedSearchFieldReplaceRegex(field, template, false);
    }

    
    public String getReplaceWith() {
        return DataManager.getInstance().getConfiguration().getAdvancedSearchFieldReplaceWith(field, template, false);
    }

    /**
     * @return the display label for this search query item, or the field name if no label is set
     * @should return field if label empty
     */
    public String getLabel() {
        if (StringUtils.isEmpty(label)) {
            return field;
        }

        return label;
    }

    /**
     * @param label the display label for this search query item
     * @return this
     */
    public SearchQueryItem setLabel(String label) {
        this.label = label;
        return this;
    }

    /**
     * Getter for the field <code>field</code>.
     *
     * @return the Solr field name to search in for this query item
     */
    public String getField() {
        return field;
    }

    /**
     * Setter for the field <code>field</code>.
     *
     * @param field the Solr field name to search in for this query item
     */
    public void setField(String field) {
        this.field = field;
        toggleDisplaySelectItems();
    }

    /**
     * @return the list of {@link SearchQueryItemLine}s for this query item
     * @should allow safe iteration during concurrent modification
     */
    public List<SearchQueryItemLine> getLines() {
        return lines;
    }

    /**
     * Convenience getter.
     * 
     * @return Operator of the first line
     */
    public SearchItemOperator getOperator() {
        return lines.get(0).getOperator();
    }

    /**
     * Convenience setter.
     *
     * @param operator operator to set on the first line
     */
    public void setOperator(SearchItemOperator operator) {
        lines.get(0).setOperator(operator);
    }

    /**
     * Backwards compatibility getter.
     *
     * @return the search value of the first query line, or null if no lines exist
     */
    public String getValue() {
        if (!lines.isEmpty()) {
            return lines.get(0).getValue();
        }

        return null;
    }

    /**
     * Backwards compatibility setter.
     *
     * @param value the search value to set on the first query line
     */
    public void setValue(final String value) {
        // logger.trace("setValue: {}", value); //NOSONAR Debug
        if (!lines.isEmpty()) {
            lines.get(0).setValue(value);
        }
    }

    /**
     * Backwards compatibility method.
     *
     * @param value value to look up in the first line's values list
     * @return true if values contains given value; false otherwise
     */
    public boolean isValueSet(String value) {
        return !lines.isEmpty() && lines.get(0).isValueSet(value);
    }

    /**
     * Backwards compatibility method.
     * 
     * @param value Value to set/unset
     * @should set values correctly
     * @should unset values correctly
     */
    public void toggleValue(final String value) {
        if (!lines.isEmpty()) {
            lines.get(0).toggleValue(value);
        }
    }

    /**
     * Backwards compatibility method.
     *
     * @return the upper bound value of the first query line for range searches, or null if no lines exist
     */
    public String getValue2() {
        return !lines.isEmpty() ? lines.get(0).getValue2() : null;
    }

    /**
     * Backwards compatibility method.
     *
     * @param value2 the upper bound value to set on the first query line (used for range searches)
     */
    public void setValue2(final String value2) {
        if (!lines.isEmpty()) {
            lines.get(0).setValue2(value2);
        }
    }

    /**
     * isDisplaySelectItems.
     *
     * @return true if the field should display a select list instead of a free-text input, false otherwise
     */
    public boolean isDisplaySelectItems() {
        return displaySelectItems;
    }

    /**
     * Setter for unit tets.
     *
     * @param displaySelectItems true if the field should show a select list instead of a free-text input; false otherwise
     */
    public void setDisplaySelectItems(boolean displaySelectItems) {
        this.displaySelectItems = displaySelectItems;
    }

    /**
     * This is called after <code>setField</code>, so no point in calling <code>toggleDisplaySelectItems</code> here.
     *
     * @param ev JSF value change event from the field selector.
     */
    public void selectOneMenuListener(ValueChangeEvent ev) {
        //
    }

    /**
     * toggleDisplaySelectItems.
     *
     * @should set displaySelectItems false if searching in all fields
     * @should set displaySelectItems false if searching in fulltext
     * @should set displaySelectItems true if value count below threshold
     * @should set displaySelectItems false if value count above threshold
     * @should set displaySelectItems false if value count zero
     */
    protected void toggleDisplaySelectItems() {
        if (field == null) {
            return;
        }

        if (isHierarchical()) {
            displaySelectItems = true;
            return;
        }
        switch (field) {
            case SolrConstants.DOCSTRCT:
            case SolrConstants.DOCSTRCT_TOP:
            case SolrConstants.DOCSTRCT_SUB:
            case SolrConstants.BOOKMARKS:
                displaySelectItems = true;
                break;
            case SearchHelper.SEARCH_FILTER_ALL_FIELD:
            case SolrConstants.FULLTEXT:
                displaySelectItems = false;
                break;
            default:
                try {
                    // Fields containing less values than the threshold for this field should be displayed as a drop-down
                    String facetField = SearchHelper.facetifyField(field); // use FACET_ to exclude reversed values from the count
                    String suffix = SearchHelper.getScopeSuffixes(false, true, true);

                    // Via unique()
                    Map<String, String> params = Collections.singletonMap("json.facet", "{uniqueCount : \"unique(" + facetField + ")\"}");
                    List<String> vals = SearchHelper.getFacetValues(facetField + ":[* TO *]" + suffix, "json:uniqueCount", null, 1, params);
                    int size = !vals.isEmpty() ? Integer.valueOf(vals.get(0)) : 0;

                    if (size > 0 && size < getDisplaySelectItemsThreshold()) {
                        displaySelectItems = true;
                    } else {
                        displaySelectItems = false;
                    }
                } catch (PresentationException | IndexUnreachableException e) {
                    logger.error(SolrTools.extractExceptionMessageHtmlTitle(e.getMessage()));
                    displaySelectItems = false;
                }
        }
        //            logger.trace("toggleDisplaySelectItems: {}:{}", field, displaySelectItems); //NOSONAR Debug
    }

    /**
     * Generates the advanced query part for this item.
     *
     * @param searchTerms set collecting all search terms encountered during query building.
     * @param aggregateHits if true, SUPER fields are included for aggregated hit results.
     * @param allowFuzzySearch If true, search terms will be augmented by fuzzy search tokens
     * @return the Solr query string generated from this advanced search query item
     * @should escape reserved characters
     * @should always use OR operator if searching in all fields
     * @should preserve truncation
     * @should build range query with trimmed boundary values including negative numbers
     * @should append proximity search distance to FULLTEXT phrase query
     * @should build solr queries for o r a n d phrase search multi value and multi line item configurations
     * @should add fuzzy search operator with hyphen
     * @should normalize CALENDAR_DAY value to yyyyMMdd when given as locale date
     * @should emit single day match when datepicker value2 is blank
     * @should normalize CALENDAR_DAY range boundary values to yyyyMMdd
     * @should build CALENDAR_DAY range when both values are set even without datepicker config
     * @should emit nested IDDOC join so page fulltext hits honor the CALENDAR_DAY range
     */
    public String generateQuery(Set<String> searchTerms, boolean aggregateHits, boolean allowFuzzySearch) {
        StringBuilder sbItem = new StringBuilder();
        if (lines.size() > 1) {
            sbItem.append("+(");
        }
        int count = 0;
        for (SearchQueryItemLine line : lines) {
            if (line.getValues().isEmpty() || StringUtils.isBlank(line.getValue())) {
                continue;
            }
            this.proximitySearchDistance = 0;
            List<String> fields = new ArrayList<>();
            if (SearchHelper.SEARCH_FILTER_ALL.getField().equals(this.field)) {
                // Search everywhere
                if (aggregateHits) {
                    // When doing an aggregated search, make sure to include both SUPER and regular fields (pages and most sub-elements
                    // don't have the SUPER fields; sub-elements only get SUPERFULLTEXT if init.aggregateFulltextToDocstructs is enabled
                    // in the indexer)
                    fields.add(SolrConstants.SUPERDEFAULT);
                    fields.add(SolrConstants.SUPERFULLTEXT);
                    fields.add(SolrConstants.SUPERUGCTERMS);
                    fields.add(SolrConstants.SUPERSEARCHTERMS_ARCHIVE);
                }
                fields.add(SolrConstants.DEFAULT);
                fields.add(SolrConstants.FULLTEXT);
                fields.add(SolrConstants.NORMDATATERMS);
                fields.add(SolrConstants.UGCTERMS);
                fields.add(SolrConstants.ANNOTATION_TEXT);
                fields.add(SolrConstants.SEARCHTERMS_ARCHIVE);
                fields.add(SolrConstants.CMS_TEXT_ALL);
            } else if (SolrConstants.SUPERDEFAULT.equals(field) || SolrConstants.DEFAULT.equals(field)) {
                if (aggregateHits) {
                    fields.add(SolrConstants.SUPERDEFAULT);
                }
                fields.add(SolrConstants.DEFAULT);
            } else if (SolrConstants.SUPERFULLTEXT.equals(field) || SolrConstants.FULLTEXT.equals(field)) {
                if (aggregateHits) {
                    fields.add(SolrConstants.SUPERFULLTEXT);
                }
                fields.add(SolrConstants.FULLTEXT);
            } else if (SolrConstants.SUPERUGCTERMS.equals(field) || SolrConstants.UGCTERMS.equals(field)) {
                if (aggregateHits) {
                    fields.add(SolrConstants.SUPERUGCTERMS);
                }
                fields.add(SolrConstants.UGCTERMS);
            } else if (SolrConstants.SUPERSEARCHTERMS_ARCHIVE.equals(field) || SolrConstants.SEARCHTERMS_ARCHIVE.equals(field)) {
                if (aggregateHits) {
                    fields.add(SolrConstants.SUPERSEARCHTERMS_ARCHIVE);
                }
                fields.add(SolrConstants.SEARCHTERMS_ARCHIVE);
            } else {
                fields.add(field);
            }

            // Detect implicit phrase search
            boolean phrase = false;
            if (SearchHelper.isPhrase(line.getValues().get(0).trim())) {
                logger.trace("Phrase detected, changing operator.");
                phrase = true;
            }

            if (count > 0) {
                sbItem.append(' ');
            }
            switch (line.getOperator()) {
                case AND:
                    sbItem.append('+');
                    break;
                case NOT:
                    sbItem.append('-');
                    break;
                default:
                    break;
            }
            sbItem.append('(');

            // Datepicker / YEARMONTHDAY: convert locale-dependent dates to yyyyMMdd and build
            // a range or single-day query. Triggered when the field is configured as a datepicker
            // OR when the queried field is CALENDAR_DAY directly (e.g. searchInRecord(piField, piValue,
            // date1, date2), where the queryItem is built programmatically and may not have the
            // datepicker/range flags set in the field config — without this, value2 would be silently
            // dropped and only the start date would reach Solr.
            if ((isDatepicker() || SolrConstants.CALENDAR_DAY.equals(field))
                    && !line.getValues().isEmpty() && StringUtils.isNotBlank(line.getValues().get(0))) {
                String val1 = convertDatepickerValueToSolrDate(line.getValues().get(0).trim());
                String dateClause;
                if (line.getValues().size() > 1 && StringUtils.isNotBlank(line.getValues().get(1))) {
                    String val2 = convertDatepickerValueToSolrDate(line.getValues().get(1).trim());
                    logger.debug("generateQuery: CALENDAR_DAY range branch, val1={}, val2={} (field={}, isDatepicker={})",
                            val1, val2, field, isDatepicker());
                    dateClause = SolrConstants.CALENDAR_DAY + ":[" + val1 + " TO " + val2 + ']';
                } else {
                    logger.debug("generateQuery: CALENDAR_DAY single-day branch, val1={} (field={}, isDatepicker={})",
                            val1, field, isDatepicker());
                    dateClause = SolrConstants.CALENDAR_DAY + ':' + val1;
                }
                // YEARMONTHDAY is only indexed on the docstruct that actually carries a date
                // metadata (typically an Issue/volume level doc), never on PAGE docs. Without
                // help, an inner query like +(FULLTEXT:vaduz) +(YEARMONTHDAY:[...]) can never
                // match a page — pages have FULLTEXT but no YEARMONTHDAY, so newspaper-style
                // "word + date range" searches would silently drop every page hit.
                //
                // The nested Solr join below makes page docs eligible by linking them to their
                // parent issue via IDDOC / IDDOC_OWNER: {!join from=IDDOC to=IDDOC_OWNER}
                // finds the issue docs whose YEARMONTHDAY is in range, grabs each issue IDDOC,
                // then matches any doc whose IDDOC_OWNER points at that IDDOC — those are the
                // pages of the matching issues. Combining the two with OR keeps the direct
                // issue match (so metadata sub-hits at the docstruct level still appear) and
                // adds the page-level fulltext matches on top. Calendar widget / REST queries
                // bypass generateQuery() and keep hitting the raw YEARMONTHDAY field, so the
                // calendar heatmap counts stay on issue level.
                sbItem.append(dateClause)
                        .append(" _query_:\"{!join from=")
                        .append(SolrConstants.IDDOC)
                        .append(" to=")
                        .append(SolrConstants.IDDOC_OWNER)
                        .append('}')
                        .append(dateClause)
                        .append('"');
            }
            // Phrase search operator: just the whole value in quotation marks
            else if (phrase || isDisplaySelectItems()) {
                boolean additionalField = false;
                for (final String f : fields) {
                    if (additionalField) {
                        sbItem.append(" ");
                    }
                    // Use _UNTOKENIZED field for phrase searches if the field is configured for that. In that case, only complete field value
                    // matches are possible; contained exact matches within a string won't be found (e.g. "foo bar" in DEFAULT:"bla foo bar blup")
                    String useField = f;
                    if (isUntokenizeForPhraseSearch() && !f.endsWith(SolrConstants.SUFFIX_UNTOKENIZED)) {
                        useField += SolrConstants.SUFFIX_UNTOKENIZED;
                    }

                    boolean additionalValue = false;
                    for (String value : line.getValues()) {
                        if (StringUtils.isEmpty(value)) {
                            continue;
                        }
                        if (additionalValue) {
                            // TODO AND-option?
                            sbItem.append(' ');
                        }
                        String useValue = value.trim();
                        this.proximitySearchDistance = SearchHelper.extractProximitySearchDistanceFromQuery(useValue);
                        // logger.trace("proximity distance: {}", proximitySearchDistance); //NOSONAR Debug
                        sbItem.append(useField).append(':');

                        String unquoteValue = SearchHelper.unquoteValue(useValue, false);
                        // Value already enclosed in double quotes, optionally followed by a tilde and a number
                        boolean valueAlreadyInQuotes = !unquoteValue.equals(useValue);
                        if (!valueAlreadyInQuotes) {
                            sbItem.append('"');
                        }
                        if (valueAlreadyInQuotes && useValue.length() > 2) {
                            sbItem.append('"').append(unquoteValue.replace("\"", "\\\"")).append('"');
                            if (proximitySearchDistance > 0) {
                                sbItem.append("~").append(proximitySearchDistance);
                            }
                        } else {
                            sbItem.append(useValue.replace("\"", "\\\""));
                        }
                        if (!valueAlreadyInQuotes && proximitySearchDistance == 0) {
                            sbItem.append('"');
                        }
                        if (SolrConstants.FULLTEXT.equals(useField) || SolrConstants.SUPERFULLTEXT.equals(useField)) {
                            // Remove quotation marks to add to search terms
                            String val = useValue.replace("\"", "");
                            if (!val.isEmpty()) {
                                searchTerms.add(val);
                            }
                        }
                        additionalField = true;
                        additionalValue = true;
                    }
                }
            }
            // AND/OR: e.g. '(FIELD:value1 AND/OR FIELD:"value2" AND/OR -FIELD:value3)' for each query item
            else {
                if (!line.getValues().get(0).trim().isEmpty()) {
                    String value = line.getValues().get(0).trim();
                    if (getReplaceRegex() != null && getReplaceWith() != null) {
                        // logger.trace("Replacing '{}' with '{}'", getReplaceRegex(), getReplaceWith()); //NOSONAR Debug
                        value = value.replaceAll(getReplaceRegex(), getReplaceWith());
                    }
                    String[] valueSplit = value.split(SearchHelper.SEARCH_TERM_SPLIT_REGEX);
                    boolean moreThanOneField = false;
                    for (final String f : fields) {
                        if (moreThanOneField) {
                            sbItem.append(" ");
                        }
                        String useField = f;
                        sbItem.append(useField).append(':');
                        sbItem.append('(');
                        boolean moreThanOneValue = false;
                        for (final String v : valueSplit) {
                            String val = v.trim();
                            if (val.isEmpty()) {
                                continue;
                            }
                            if (val.charAt(0) == '"') {
                                if (val.charAt(val.length() - 1) != '"') {
                                    // Do not allow " being only on the left
                                    val = val.substring(1);
                                }
                            } else if (val.charAt(val.length() - 1) == '"' && val.charAt(0) != '"') {
                                // Do not allow " being only on the right
                                val = val.substring(0, val.length() - 1);
                            }

                            if (val.charAt(0) == '-' && val.length() > 1 && !isRange()) {
                                // negation
                                sbItem.append(" -");
                                val = val.substring(1);
                            } else if (moreThanOneValue) {
                                if (SearchHelper.SEARCH_FILTER_ALL.getField().equals(this.field)) {
                                    sbItem.append(' ');
                                } else {
                                    sbItem.append(SolrConstants.SOLR_QUERY_AND);
                                }
                            }
                            // Lowercase the search term for certain fields
                            switch (useField) {
                                case SolrConstants.DEFAULT:
                                case SolrConstants.SUPERDEFAULT:
                                case SolrConstants.FULLTEXT:
                                case SolrConstants.SUPERFULLTEXT:
                                case SolrConstants.NORMDATATERMS:
                                case SolrConstants.SUPERUGCTERMS:
                                case SolrConstants.UGCTERMS:
                                case SolrConstants.ANNOTATION_TEXT:
                                case SolrConstants.SEARCHTERMS_ARCHIVE:
                                case SolrConstants.CMS_TEXT_ALL:
                                    val = val.toLowerCase();
                                    break;
                                default:
                                    if (field.startsWith("MD_")) {
                                        val = val.toLowerCase();
                                    }
                                    break;
                            }
                            // Defensive normalization: YEARMONTHDAY is a numeric Solr field expecting yyyyMMdd.
                            // If the user (or a bookmarked URL) supplies a locale-dependent date like
                            // "11.01.1995" or "1/11/1995", convert it here so Solr doesn't reject the query.
                            // Covers paths where the datepicker range branch isn't taken
                            // (non-datepicker config, single-value entry, URL-based deep links).
                            if (SolrConstants.CALENDAR_DAY.equals(field)) {
                                val = convertDatepickerValueToSolrDate(val);
                            }

                            if (val.contains("-") && !isRange()) {
                                if (allowFuzzySearch) {
                                    //remove wildcards; they don't work with search containing hyphen
                                    String tempValue = SearchHelper.getWildcardsTokens(val)[1];
                                    tempValue = ClientUtils.escapeQueryChars(tempValue);
                                    tempValue = SearchHelper.addFuzzySearchToken(tempValue, "", "");
                                    sbItem.append("(").append(tempValue).append(")");
                                } else {
                                    // Hack to enable fuzzy searching for terms that contain hyphens
                                    sbItem.append('"').append(ClientUtils.escapeQueryChars(val)).append('"');
                                }
                            } else {
                                // Preserve truncation before escaping
                                String prefix = "";
                                String useValue = val;
                                String suffix = "";
                                if (useValue.startsWith("*")) {
                                    prefix = "*";
                                    useValue = useValue.substring(1);
                                }
                                if (useValue.endsWith("*")) {
                                    suffix = "*";
                                    useValue = useValue.substring(0, useValue.length() - 1);
                                }
                                if (isRange() && line.getValues().size() > 1 && StringUtils.isNotBlank(line.getValues().get(1))) {
                                    // Range search
                                    String val1 = ClientUtils.escapeQueryChars(useValue).replace("\\-", "-");
                                    // For CALENDAR_DAY normalize val2 the same way val was normalized above
                                    // so ranges like "11.01.1995 TO 31.12.1995" become "19950111 TO 19951231".
                                    String rawVal2 = line.getValues().get(1).trim();
                                    if (SolrConstants.CALENDAR_DAY.equals(field)) {
                                        rawVal2 = convertDatepickerValueToSolrDate(rawVal2);
                                    }
                                    String val2 = ClientUtils.escapeQueryChars(rawVal2).replace("\\-", "-");
                                    if (SolrConstants.YEAR.equals(field) || field.startsWith(SolrConstants.PREFIX_MDNUM)) {
                                        // Prevent exception if not a number
                                        if (StringTools.parseInt(val1).isEmpty()) {
                                            val1 = "0";
                                            line.getValues().remove(0);
                                            line.getValues().add(0, "NaN");
                                        }
                                        if (StringTools.parseInt(val2).isEmpty()) {
                                            val2 = "0";
                                            line.getValues().remove(1);
                                            line.getValues().add("NaN");
                                        }
                                    }
                                    sbItem.append('[')
                                            .append(val1)
                                            .append(" TO ")
                                            .append(val2)
                                            .append("]");
                                } else {
                                    // Regular search
                                    String escValue = ClientUtils.escapeQueryChars(useValue);
                                    if (allowFuzzySearch) {
                                        escValue = SearchHelper.addFuzzySearchToken(escValue, prefix, suffix);
                                        sbItem.append("(").append(escValue).append(")");
                                    } else {
                                        sbItem.append(prefix).append(ClientUtils.escapeQueryChars(useValue)).append(suffix);
                                    }
                                }
                            }
                            if (SolrConstants.FULLTEXT.equals(useField) || SolrConstants.SUPERFULLTEXT.equals(useField)) {
                                String v2 = val.replace("\"", "");
                                if (!v2.isEmpty()) {
                                    searchTerms.add(v2);
                                    // TODO do not add negated terms
                                }
                            }
                            if (valueSplit.length > 1 || line.getValues().size() < 2 || StringUtils.isBlank(line.getValues().get(1))) {
                                moreThanOneValue = true;
                            }

                        }
                        sbItem.append(')');
                        moreThanOneField = true;
                    }
                }
            }
            sbItem.append(')');
            count++;
        }

        if (lines.size() > 1) {
            sbItem.append(')');
        }

        return sbItem.toString().replace("\\~", "~");
    }

    public int getProximitySearchDistance() {
        return proximitySearchDistance;
    }

    
    public String getPreselectValue() {
        return preselectValue;
    }

    
    public void setPreselectValue(String preselectValue) {
        this.preselectValue = preselectValue;
    }

    /**
     * Converts a locale-dependent datepicker value (DE: "dd.MM.yyyy", EN: "MM/dd/yyyy") to Solr's yyyyMMdd format.
     * <p>
     * Values that are already in the expected 8-digit yyyyMMdd format are passed through silently.
     * Values that look like a locale date attempt (contain "." or "/") but fail to parse are returned
     * unchanged and logged at WARN level. Any other input (plain words, partial years, ...) is returned
     * as-is without logging, since this method is also called defensively on arbitrary query item values.
     *
     * @param value Date string from Flatpickr, a plain text input, or a URL-encoded bookmark value
     * @return Date formatted as yyyyMMdd, or the original value if parsing fails
     * @should convert german dates correctly
     * @should convert english dates correctly
     * @should return value if it could not be parsed
     * @should pass through already converted values silently
     */
    static String convertDatepickerValueToSolrDate(String value) {
        if (StringUtils.isBlank(value)) {
            return value;
        }
        // Already in Solr yyyyMMdd format (e.g. "19950111") — return unchanged, no log noise.
        if (value.length() == 8 && value.chars().allMatch(Character::isDigit)) {
            return value;
        }
        // Flatpickr sends locale-dependent formats without zero-padding:
        // DE: "d.m.Y" (e.g. "15.3.2024"), EN: "m/d/Y" (e.g. "3/15/2024")
        if (value.contains(".")) {
            // German format: d.m.yyyy
            String[] parts = value.split("\\.");
            if (parts.length == 3) {
                try {
                    int day = Integer.parseInt(parts[0].trim());
                    int month = Integer.parseInt(parts[1].trim());
                    int year = Integer.parseInt(parts[2].trim());
                    return LocalDate.of(year, month, day).format(DateTools.FORMATTERISO8601BASICDATE);
                } catch (NumberFormatException | java.time.DateTimeException e) {
                    logger.warn("Unable to parse DE datepicker value: {}", value);
                }
            } else {
                logger.warn("Unable to parse DE datepicker value: {}", value);
            }
        } else if (value.contains("/")) {
            // English format: m/d/yyyy
            String[] parts = value.split("/");
            if (parts.length == 3) {
                try {
                    int month = Integer.parseInt(parts[0].trim());
                    int day = Integer.parseInt(parts[1].trim());
                    int year = Integer.parseInt(parts[2].trim());
                    return LocalDate.of(year, month, day).format(DateTools.FORMATTERISO8601BASICDATE);
                } catch (NumberFormatException | java.time.DateTimeException e) {
                    logger.warn("Unable to parse EN datepicker value: {}", value);
                }
            } else {
                logger.warn("Unable to parse EN datepicker value: {}", value);
            }
        }
        // Non-date-like input: return unchanged without logging (defensive call path).
        return value;
    }
}