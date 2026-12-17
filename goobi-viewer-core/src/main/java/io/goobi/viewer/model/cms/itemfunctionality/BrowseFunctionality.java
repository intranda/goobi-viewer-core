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
package io.goobi.viewer.model.cms.itemfunctionality;

import org.apache.commons.lang3.StringUtils;

import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RedirectException;
import io.goobi.viewer.managedbeans.TermBrowseBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;

/**
 * @author Florian Alpers
 */
public class BrowseFunctionality implements Functionality {

    // Looked up lazily: outside of JSF without session the lookup returns null, which must not stick to this instance
    private TermBrowseBean bean = null;

    private String browseField = "";

    /**
     * @param field Solr field to browse
     */
    public BrowseFunctionality(String field) {
        setBrowseField(field);
    }

    @Override
    public void setPageNo(int pageNo) {
        getBean().setCurrentPage(pageNo);
    }

    @Override
    public int getPageNo() {
        return getBean().getCurrentPage();
    }

    /**
     * Sets the SOLR field which to browse to create the list.
     *
     * @param field Solr field to browse for list creation
     */
    public void setBrowseField(String field) {
        this.browseField = field;
    }

    /**
     * Gets the SOLR field which to browse to create the list.
     *
     * @return the Solr field name used to browse and generate the list
     */
    public String getBrowseField() {
        return this.browseField;
    }

    /**
     * Sets an additional filter to restrict the list to a subset of all records.
     *
     * @param field Solr field name to filter by
     * @param value field value to restrict results to
     */
    public void setFilter(String field, String value) {
        if (StringUtils.isNoneBlank(field, value)) {
            getBean().setFilterQuery(field + ":" + value);
        } else {
            getBean().setFilterQuery("");
        }
    }

    /**
     * Sets the start character for which results should be displayed.
     *
     * @param start starting character to filter browse results by
     */
    public void setStartingCharacter(String start) {
        getBean().setCurrentStringFilter(start);
    }

    /**
     * Gets the start character for which results should be displayed.
     *
     * @return String
     */
    public String getStartingCharacter() {
        return getBean().getCurrentStringFilter();
    }

    /**
     *
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws RedirectException if a redirect to another URL is required
     */
    public void searchTerms() throws PresentationException, IndexUnreachableException, RedirectException {
        getBean().setBrowsingMenuField(getBrowseField());
        getBean().searchTerms();
    }

    /**
     * Resets the current browse page and the current string filter.
     */
    public void reset() {
        getBean().setCurrentStringFilter("");
        getBean().setFilterQuery("");
        getBean().setCurrentPage(1);
    }


    private TermBrowseBean getBean() {
        if (bean == null) {
            bean = BeanUtils.getTermBrowseBean();
        }
        return bean;
    }
}
