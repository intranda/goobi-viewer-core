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
package io.goobi.viewer.dao.update;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.dao.IDAO;

class MessageQueueUpdateTest {

    /**
     * @see MessageQueueUpdate#update(IDAO,CMSTemplateManager)
     * @verifies widen property value column if it is varchar
     */
    @Test
    void update_shouldWidenPropertyValueColumnIfItIsVarchar() throws Exception {
        IDAO dao = mockDao("varchar");

        Assertions.assertTrue(new MessageQueueUpdate().update(dao, null));
        verify(dao).executeUpdate("ALTER TABLE mq_message_properties MODIFY property_value TEXT");
    }

    /**
     * @see MessageQueueUpdate#update(IDAO,CMSTemplateManager)
     * @verifies not alter property value column if it is text
     */
    @Test
    void update_shouldNotAlterPropertyValueColumnIfItIsText() throws Exception {
        IDAO dao = mockDao("text");

        Assertions.assertFalse(new MessageQueueUpdate().update(dao, null));
        verify(dao, never()).executeUpdate(anyString());
    }

    private static IDAO mockDao(String propertyValueType) throws Exception {
        IDAO dao = mock(IDAO.class);
        when(dao.tableExists(MessageQueueUpdate.TABLE_NAME)).thenReturn(true);
        when(dao.columnIndexExists(MessageQueueUpdate.TABLE_NAME, MessageQueueUpdate.COLUMN_NAME)).thenReturn(true);
        when(dao.tableExists(MessageQueueUpdate.PROPERTIES_TABLE_NAME)).thenReturn(true);
        when(dao.getNativeQueryResults(startsWith("SELECT DATA_TYPE FROM information_schema.COLUMNS"))).thenReturn(List.of(propertyValueType));
        return dao;
    }
}
