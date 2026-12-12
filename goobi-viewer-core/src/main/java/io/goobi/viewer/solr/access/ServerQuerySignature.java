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

/**
 * Signs Solr expressions that the server builds and hands to the browser, so that an endpoint can recognise them when the browser sends them
 * back.
 *
 * <p>A valid signature proves only that this server built the expression since the application started (the key is random per start). It is
 * not an access decision: the requester's access condition is still applied as a filter query, and an aggregation join is still rebuilt
 * through {@link IndexAccess}. Expressions without a valid signature are client input and go through
 * {@link QueryInput#requireNoLocalParams(String)}.
 *
 * <p>Since the key exists only in this JVM, a page rendered before a restart, or by another instance behind the same load balancer, sends
 * expressions whose signature is not valid here. They are treated as client input: an expression with a server-built join is then answered
 * as a bad request until the page is reloaded from this instance. Instances behind a load balancer need sticky sessions for the map pages.
 */
public final class ServerQuerySignature {

    private static final String ALGORITHM = "HmacSHA256";

    private static final int KEY_LENGTH = 32;

    private ServerQuerySignature() {
    }

    /** Holds the key, created on first use. */
    private static final class KeyHolder {
        private static final SecretKeySpec KEY = createKey();

        private static SecretKeySpec createKey() {
            byte[] key = new byte[KEY_LENGTH];
            new SecureRandom().nextBytes(key);
            return new SecretKeySpec(key, ALGORITHM);
        }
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
     * @return true if signature was created by {@link #sign(String)} for expression since the application started; false otherwise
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
