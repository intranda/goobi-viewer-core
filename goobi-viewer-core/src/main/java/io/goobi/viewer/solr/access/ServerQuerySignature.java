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

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.ServerSecret;
import jakarta.persistence.PersistenceException;

/**
 * Signs Solr expressions that the server builds and hands to the browser, so that an endpoint can recognise them when the browser sends them
 * back.
 *
 * <p>A valid signature proves only that an instance of this application sharing the database built the expression. It is not an access
 * decision: the requester's access condition is still applied as a filter query, and an aggregation join is still rebuilt through
 * {@link IndexAccess}. Expressions without a valid signature are client input and go through {@link QueryInput#requireNoLocalParams(String)}.
 *
 * <p>The key is created randomly by the first instance that needs it and stored in the database, so that signatures stay valid across
 * restarts and between instances behind a load balancer. If the database cannot be used, the instance signs with a key of its own until it
 * is restarted; expressions signed by other instances or before a restart are then treated as client input.
 */
public final class ServerQuerySignature {

    private static final String ALGORITHM = "HmacSHA256";

    private static final int KEY_LENGTH = 32;

    /** Name of the key in the server secrets of the database. */
    static final String SECRET_NAME = "query_signature";

    private static final Logger logger = LogManager.getLogger(ServerQuerySignature.class);

    private ServerQuerySignature() {
    }

    /** Holds the key, loaded or created on first use. */
    private static final class KeyHolder {
        private static final SecretKeySpec KEY = new SecretKeySpec(loadOrCreateKey(), ALGORITHM);
    }

    /**
     * Returns the stored key, or stores a new random key if there is none yet.
     *
     * @return key bytes; a random key of this instance only if the database cannot be used
     * @should create and store a key if none is stored
     * @should return the stored key
     * @should use the key another instance stored first
     * @should return a random key if the database cannot be used
     */
    static byte[] loadOrCreateKey() {
        try {
            IDAO dao = DataManager.getInstance().getDao();
            byte[] stored = decode(dao.getServerSecret(SECRET_NAME));
            if (stored != null) {
                return stored;
            }
            byte[] key = randomKey();
            if (dao.addServerSecret(new ServerSecret(SECRET_NAME, Base64.getEncoder().encodeToString(key)))) {
                return key;
            }
            // Another instance stored its key first
            stored = decode(dao.getServerSecret(SECRET_NAME));
            if (stored != null) {
                return stored;
            }
        } catch (DAOException | PersistenceException e) {
            logger.warn("Signing key could not be read from or stored in the database: {}", e.getMessage());
        }
        logger.warn("Signing server-built queries with a key of this instance only; they become invalid on restart and on other instances.");
        return randomKey();
    }

    private static byte[] decode(ServerSecret secret) {
        if (secret == null || StringUtils.isBlank(secret.getValue())) {
            return null;
        }
        try {
            byte[] key = Base64.getDecoder().decode(secret.getValue());
            return key.length >= KEY_LENGTH ? key : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static byte[] randomKey() {
        byte[] key = new byte[KEY_LENGTH];
        new SecureRandom().nextBytes(key);
        return key;
    }

    /**
     * Returns the signature of the given server-built expression.
     *
     * @param expression Solr expression exactly as the endpoint will receive it after URL decoding
     * @return HMAC-SHA256 of the expression as URL-safe Base64 without padding
     * @should return url safe signature without padding
     */
    public static String sign(String expression) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac(expression));
    }

    /**
     * Checks whether the given signature belongs to the given expression.
     *
     * @param expression Solr expression as received
     * @param signature signature as received
     * @return true if signature was created by {@link #sign(String)} for expression with the current key; false otherwise
     * @should accept signature of the same expression
     * @should reject signature of another expression
     * @should return false for null or blank arguments
     */
    public static boolean isValid(String expression, String signature) {
        if (StringUtils.isBlank(expression) || StringUtils.isBlank(signature)) {
            return false;
        }
        byte[] received;
        try {
            received = Base64.getUrlDecoder().decode(signature);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(mac(expression), received);
    }

    private static byte[] mac(String expression) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(KeyHolder.KEY);
            return mac.doFinal(StringUtils.defaultString(expression).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            // Every Java platform must provide HmacSHA256, and the key is always valid for it
            throw new IllegalStateException(e);
        }
    }
}
