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
package io.goobi.viewer.model.citation;

import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import de.undercouch.citeproc.CSL;
import de.undercouch.citeproc.csl.CSLItemData;
import de.undercouch.citeproc.csl.CSLType;
import de.undercouch.citeproc.output.Bibliography;

/**
 * Represents a formatted citation for a digitized record, wrapping a CSL citation processor with
 * item metadata to generate bibliography output in a given citation style.
 */
public class Citation {

    private static final Logger logger = LogManager.getLogger(Citation.class);

    private final String id;
    private final CSLType type;
    private final Map<String, List<String>> fields;
    private final CSL processor;
    private final CitationDataProvider itemDataProvider;

    /**
     * Constructor.
     *
     * @param id unique citation identifier
     * @param processor the CSL citation processor
     * @param itemDataProvider provider used to register item data
     * @param type the CSL document type
     * @param fields Map containing metadata fields
     */
    public Citation(String id, CSL processor, CitationDataProvider itemDataProvider, CSLType type, Map<String, List<String>> fields) {
        if (id == null) {
            throw new IllegalArgumentException("id may not be null");
        }
        if (processor == null) {
            throw new IllegalArgumentException("processor may not be null");
        }
        if (itemDataProvider == null) {
            throw new IllegalArgumentException("itemDataProvider may not be null");
        }
        if (type == null) {
            throw new IllegalArgumentException("type may not be null");
        }
        if (fields == null) {
            throw new IllegalArgumentException("fields may not be null");
        }

        this.id = id;
        this.processor = processor;
        this.itemDataProvider = itemDataProvider;
        this.type = type;
        this.fields = fields;
    }

    /**
     *
     * @param outputFormat the CSL output format (e.g. "html" or "text")
     * @param items citation item data to render
     * @return {@link Bibliography}
     */
    Bibliography makeAdhocBibliography(String outputFormat, CSLItemData... items) {
        // logger.trace("makeAdhocBibliography"); //NOSONAR Debug
        synchronized (processor) {
            processor.reset();
            processor.setOutputFormat(outputFormat);
            String[] ids = new String[items.length];
            for (int i = 0; i < items.length; ++i) {
                ids[i] = items[i].getId();
                // logger.trace("Item data id: {}", items[i].getId()); //NOSONAR Debug
            }
            try {
                processor.registerCitationItems(ids);
            } catch (IllegalArgumentException e) {
                logger.warn(e.getMessage());
            }

            return processor.makeBibliography();
        }
    }

    /**
     * @param outputFormat the CSL output format (e.g. "html" or "text")
     * @return Citation string
     * @should return APA-style HTML citation containing italic title and year
     * @should return APA-style plaintext citation with author, year, and title
     */
    public String getCitationString(String outputFormat) {
        CSLItemData itemData = itemDataProvider.addItemData(id, fields, type);
        return makeAdhocBibliography(outputFormat, itemData).makeString().trim();
    }
}