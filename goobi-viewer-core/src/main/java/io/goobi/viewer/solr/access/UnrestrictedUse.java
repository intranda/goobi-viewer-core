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
package io.goobi.viewer.solr.access;

/**
 * Names the reason why an index call runs without the access filter of the calling agent.
 *
 * <p>Every call through {@link IndexAccess#unrestricted(UnrestrictedUse)} states one of these reasons, so that each unfiltered index access in
 * the code base is visible and can be reviewed by its reason.
 */
public enum UnrestrictedUse {

    /**
     * The access decision itself: the call reads access conditions or licences in order to decide whether something may be accessed.
     */
    ACCESS_DECISION,

    /**
     * Lookup of one known record or page whose access the caller checks, or has checked, with the matching privilege (e.g. viewing images,
     * downloading a PDF or reading the full text), which may differ from listing.
     */
    RECORD_LOOKUP,

    /**
     * Index maintenance: data repositories, callbacks of the indexer and background jobs.
     */
    INDEX_MAINTENANCE,

    /**
     * Administration backend and validators used by administrators.
     */
    ADMINISTRATION,

    /**
     * Schema information and the state of the index: field names, ping and server URL.
     */
    SCHEMA,

    /**
     * Target selection of a crowdsourcing campaign from the query an administrator configured for the campaign; opening a target checks access
     * as usual.
     */
    CAMPAIGN_TARGETS
}
