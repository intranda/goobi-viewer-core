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
package io.goobi.viewer.solr.characterization;

/**
 * Describes how a client reaches the viewer: remote address, logged-in user and whether localhost is granted full access.
 */
public enum AccessScenario {

    ANONYMOUS_EXTERNAL("203.0.113.10", null, false),
    IP_RANGE("1.2.3.10", null, false),
    USER_LICENSED("203.0.113.10", 2L, false),
    SUPERUSER("203.0.113.10", 1L, false),
    LOCALHOST("127.0.0.1", null, true);

    private final String remoteAddress;
    private final Long userId;
    private final boolean fullAccessForLocalhost;

    AccessScenario(String remoteAddress, Long userId, boolean fullAccessForLocalhost) {
        this.remoteAddress = remoteAddress;
        this.userId = userId;
        this.fullAccessForLocalhost = fullAccessForLocalhost;
    }

    /**
     * Returns the remote address of the client.
     *
     * @return remote address
     */
    public String remoteAddress() {
        return remoteAddress;
    }

    /**
     * Returns the id of the logged-in user.
     *
     * @return user id; null if nobody is logged in
     */
    public Long userId() {
        return userId;
    }

    /**
     * Returns the value of the configuration switch for full access from localhost in this scenario.
     *
     * @return true if localhost is granted full access
     */
    public boolean fullAccessForLocalhost() {
        return fullAccessForLocalhost;
    }
}
