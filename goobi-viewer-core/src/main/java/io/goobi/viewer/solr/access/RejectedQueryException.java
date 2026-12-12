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
 * Signals that the index access refused to send a query because it carries a local parameter form, nested query or join the application does not
 * build, or a join without the access condition of the sending instance.
 *
 * <p>The message is always {@value QueryInput#MESSAGE}; it never repeats the query. The REST interface answers with status 400, the web
 * interface shows the neutral error page.
 */
public class RejectedQueryException extends IllegalArgumentException {

    private static final long serialVersionUID = 2954213896174361025L;

    /**
     * Creates a new RejectedQueryException instance.
     */
    public RejectedQueryException() {
        super(QueryInput.MESSAGE);
    }
}
