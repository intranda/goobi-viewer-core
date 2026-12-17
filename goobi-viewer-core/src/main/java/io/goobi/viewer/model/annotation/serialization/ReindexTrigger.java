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

import java.io.IOException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.IndexerTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;

/**
 * Requests a reindexing of a record or page. Used as fallback if annotations could not be written to the search index directly.
 */
@FunctionalInterface
public interface ReindexTrigger {

    /**
     * Reindexes the given page via {@link IndexerTools#reIndexPage(String, int)}; falls back to reindexing the whole record if that fails or no
     * page is given.
     */
    ReindexTrigger DEFAULT = new ReindexTrigger() {

        private final Logger logger = LogManager.getLogger(ReindexTrigger.class);

        @Override
        public void reindex(String pi, Integer pageOrder) {
            if (pageOrder != null) {
                try {
                    IndexerTools.reIndexPage(pi, pageOrder);
                    return;
                } catch (DAOException | PresentationException | IndexUnreachableException | IOException e) {
                    logger.warn("Error reindexing page {} of {}, reindexing entire record: {}", pageOrder, pi, e.toString());
                }
            }
            IndexerTools.triggerReIndexRecord(pi);
        }
    };

    /**
     * @param pi persistent identifier of the record to reindex
     * @param pageOrder order of the page to reindex; null to reindex the whole record
     */
    void reindex(String pi, Integer pageOrder);
}
