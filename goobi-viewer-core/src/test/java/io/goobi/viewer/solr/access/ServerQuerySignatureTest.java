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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.ServerSecret;

class ServerQuerySignatureTest {

    private static final byte[] STORED_KEY = new byte[32];

    static {
        STORED_KEY[0] = 7;
    }

    private static final String EXPRESSION = "{!join from=PI_TOPSTRUCT to=PI}+(DEFAULT:foo) _query_:\"{!join from=IDDOC to=IDDOC_OWNER}x\"";

    /**
     * @see ServerQuerySignature#sign(String)
     * @verifies return url safe signature without padding
     */
    @Test
    void sign_shouldReturnUrlSafeSignatureWithoutPadding() {
        String signature = ServerQuerySignature.sign(EXPRESSION);
        assertTrue(signature.matches("[A-Za-z0-9_-]{43}"), signature);
        assertEquals(signature, ServerQuerySignature.sign(EXPRESSION));
    }

    /**
     * @see ServerQuerySignature#isValid(String, String)
     * @verifies accept signature of the same expression
     */
    @Test
    void isValid_shouldAcceptSignatureOfTheSameExpression() {
        assertTrue(ServerQuerySignature.isValid(EXPRESSION, ServerQuerySignature.sign(EXPRESSION)));
    }

    /**
     * @see ServerQuerySignature#isValid(String, String)
     * @verifies reject signature of another expression
     */
    @Test
    void isValid_shouldRejectSignatureOfAnotherExpression() {
        String signature = ServerQuerySignature.sign(EXPRESSION);
        assertFalse(ServerQuerySignature.isValid(EXPRESSION + " OR *:*", signature));
        assertFalse(ServerQuerySignature.isValid(EXPRESSION, signature.substring(1)));
        assertFalse(ServerQuerySignature.isValid(EXPRESSION, "!!not base64!!"));
    }

    /**
     * @see ServerQuerySignature#isValid(String, String)
     * @verifies return false for null or blank arguments
     */
    @Test
    void isValid_shouldReturnFalseForNullOrBlankArguments() {
        String signature = ServerQuerySignature.sign(EXPRESSION);
        assertFalse(ServerQuerySignature.isValid(null, signature));
        assertFalse(ServerQuerySignature.isValid(" ", ServerQuerySignature.sign(" ")));
        assertFalse(ServerQuerySignature.isValid(EXPRESSION, null));
        assertFalse(ServerQuerySignature.isValid(EXPRESSION, ""));
    }

    @AfterEach
    void tearDown() {
        DataManager.getInstance().injectDao(null);
    }

    private static IDAO injectDao() {
        IDAO dao = Mockito.mock(IDAO.class);
        DataManager.getInstance().injectDao(dao);
        return dao;
    }

    private static ServerSecret stored(byte[] key) {
        return new ServerSecret(ServerQuerySignature.SECRET_NAME, Base64.getEncoder().encodeToString(key));
    }

    /**
     * @see ServerQuerySignature#loadOrCreateKey()
     * @verifies create and store a key if none is stored
     */
    @Test
    void loadOrCreateKey_shouldCreateAndStoreAKeyIfNoneIsStored() throws Exception {
        IDAO dao = injectDao();
        Mockito.when(dao.addServerSecret(Mockito.any())).thenReturn(true);

        byte[] key = ServerQuerySignature.loadOrCreateKey();

        ArgumentCaptor<ServerSecret> captor = ArgumentCaptor.forClass(ServerSecret.class);
        Mockito.verify(dao).addServerSecret(captor.capture());
        assertEquals(ServerQuerySignature.SECRET_NAME, captor.getValue().getName());
        assertArrayEquals(key, Base64.getDecoder().decode(captor.getValue().getValue()));
        assertEquals(32, key.length);
    }

    /**
     * @see ServerQuerySignature#loadOrCreateKey()
     * @verifies return the stored key
     */
    @Test
    void loadOrCreateKey_shouldReturnTheStoredKey() throws Exception {
        IDAO dao = injectDao();
        Mockito.when(dao.getServerSecret(ServerQuerySignature.SECRET_NAME)).thenReturn(stored(STORED_KEY));

        assertArrayEquals(STORED_KEY, ServerQuerySignature.loadOrCreateKey());
        Mockito.verify(dao, Mockito.never()).addServerSecret(Mockito.any());
    }

    /**
     * @see ServerQuerySignature#loadOrCreateKey()
     * @verifies use the key another instance stored first
     */
    @Test
    void loadOrCreateKey_shouldUseTheKeyAnotherInstanceStoredFirst() throws Exception {
        IDAO dao = injectDao();
        Mockito.when(dao.getServerSecret(ServerQuerySignature.SECRET_NAME)).thenReturn(null, stored(STORED_KEY));
        Mockito.when(dao.addServerSecret(Mockito.any())).thenReturn(false);

        assertArrayEquals(STORED_KEY, ServerQuerySignature.loadOrCreateKey());
    }

    /**
     * @see ServerQuerySignature#loadOrCreateKey()
     * @verifies return a random key if the database cannot be used
     */
    @Test
    void loadOrCreateKey_shouldReturnARandomKeyIfTheDatabaseCannotBeUsed() throws Exception {
        IDAO dao = injectDao();
        Mockito.when(dao.getServerSecret(Mockito.any())).thenThrow(new DAOException("unreachable"));

        byte[] key = ServerQuerySignature.loadOrCreateKey();

        assertEquals(32, key.length);
        assertFalse(Arrays.equals(key, ServerQuerySignature.loadOrCreateKey()));
    }
}
