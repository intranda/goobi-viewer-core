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

import java.sql.SQLException;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.cms.pages.CMSTemplateManager;

/**
 * Brings the message queue tables of existing databases up to date.
 *
 * <p>Adds an index on <code>mq_messages.last_update_time</code>. Old finished messages are deleted by this column
 * (see {@link io.goobi.viewer.managedbeans.MessageQueueBean}); without an index, every such deletion scans and locks the entire table, which
 * with hundreds of thousands of messages blocked the message queue and every request that queued a task.
 *
 * <p>Widens <code>mq_message_properties.property_value</code> from VARCHAR(255) to TEXT. The schema generator creates new columns but never
 * changes the type of existing ones, so long property values such as error messages failed with "Data too long for column".
 */
public class MessageQueueUpdate implements IModelUpdate {

    private static final Logger logger = LogManager.getLogger(MessageQueueUpdate.class);

    static final String TABLE_NAME = "mq_messages";
    static final String COLUMN_NAME = "last_update_time";
    static final String INDEX_NAME = "idx_mq_messages_last_update_time";
    static final String PROPERTIES_TABLE_NAME = "mq_message_properties";
    static final String PROPERTY_VALUE_COLUMN_NAME = "property_value";

    /**
     * {@inheritDoc}
     *
     * @should widen property value column if it is varchar
     * @should not alter property value column if it is text
     */
    @Override
    public boolean update(IDAO dao, CMSTemplateManager templateManager) throws DAOException, SQLException {
        boolean indexAdded = addLastUpdateTimeIndex(dao);
        boolean columnWidened = widenPropertyValueColumn(dao);
        return indexAdded || columnWidened;
    }

    private static boolean addLastUpdateTimeIndex(IDAO dao) throws DAOException, SQLException {
        if (!dao.tableExists(TABLE_NAME) || dao.columnIndexExists(TABLE_NAME, COLUMN_NAME)) {
            return false;
        }
        dao.executeUpdate("CREATE INDEX " + INDEX_NAME + " ON " + TABLE_NAME + " (" + COLUMN_NAME + ")");
        logger.info("Added index {} on {}.{}", INDEX_NAME, TABLE_NAME, COLUMN_NAME);
        return true;
    }

    @SuppressWarnings("unchecked")
    private static boolean widenPropertyValueColumn(IDAO dao) throws DAOException, SQLException {
        if (!dao.tableExists(PROPERTIES_TABLE_NAME)) {
            return false;
        }
        List<Object> types = dao.getNativeQueryResults("SELECT DATA_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()"
                + " AND TABLE_NAME = '" + PROPERTIES_TABLE_NAME + "' AND COLUMN_NAME = '" + PROPERTY_VALUE_COLUMN_NAME + "'");
        if (types.stream().noneMatch(type -> "varchar".equalsIgnoreCase(String.valueOf(type)))) {
            return false;
        }
        dao.executeUpdate("ALTER TABLE " + PROPERTIES_TABLE_NAME + " MODIFY " + PROPERTY_VALUE_COLUMN_NAME + " TEXT");
        logger.info("Changed {}.{} to TEXT", PROPERTIES_TABLE_NAME, PROPERTY_VALUE_COLUMN_NAME);
        return true;
    }
}
