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
package io.goobi.viewer.model.security;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Holds a secret that all instances of the application sharing this database use, such as a signing key.
 */
@Entity
@Table(name = "server_secrets")
public class ServerSecret implements Serializable {

    private static final long serialVersionUID = 6391185622360113024L;

    @Id
    @Column(name = "secret_name", length = 64)
    private String name;

    @Column(name = "secret_value", nullable = false, length = 255)
    private String value;

    /**
     * Creates a new ServerSecret instance for JPA.
     */
    public ServerSecret() {
        // JPA
    }

    /**
     * Creates a new ServerSecret instance.
     *
     * @param name name of the secret
     * @param value value of the secret
     */
    public ServerSecret(String name, String value) {
        this.name = name;
        this.value = value;
    }

    public String getName() {
        return name;
    }

    public String getValue() {
        return value;
    }
}
