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

package io.goobi.viewer.controller.mq;

import java.time.LocalDateTime;

import org.apache.activemq.ActiveMQConnection;
import org.apache.activemq.ActiveMQPrefetchPolicy;
import org.apache.activemq.RedeliveryPolicy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import org.json.JSONException;

import com.fasterxml.jackson.core.JsonProcessingException;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.controller.DateTools;
import jakarta.jms.BytesMessage;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;

/**
 * Background listener that continuously polls an ActiveMQ queue and dispatches incoming messages
 * to the appropriate message handler. Runs on a dedicated daemon thread and supports graceful
 * shutdown as well as configurable redelivery policies.
 */
public class DefaultQueueListener {

    private static final Logger log = LogManager.getLogger(DefaultQueueListener.class);

    private final Object lock = new Object();
    private final MessageQueueManager messageBroker;
    private Thread thread = null;
    private volatile boolean shouldStop = false;
    private volatile LocalDateTime lastLoopCircle = DateTools.now();
    private final String queueType;
    private ActiveMQConnection conn = null;

    /**
     *
     * @param messageBroker message queue manager used to obtain connections and handle messages
     * @param queueType name of the ActiveMQ queue to listen on
     */
    public DefaultQueueListener(MessageQueueManager messageBroker, String queueType) {
        this.messageBroker = messageBroker;
        this.queueType = queueType;
    }

    public void register() throws JMSException {
        if (this.thread != null) {
            throw new IllegalStateException("Listener is already registered");
        }
        this.conn = this.messageBroker.getConnection();
        ActiveMQPrefetchPolicy prefetchPolicy = new ActiveMQPrefetchPolicy();
        prefetchPolicy.setAll(0);
        this.conn.setPrefetchPolicy(prefetchPolicy);
        RedeliveryPolicy policy = this.conn.getRedeliveryPolicy();
        policy.setMaximumRedeliveries(0);
        thread = new Thread(() -> startMessageLoop(queueType, this.conn));
        thread.setDaemon(true);
        thread.start();
    }

    /**
     *
     * @param queueType name of the ActiveMQ queue to listen on
     * @param conn active ActiveMQ connection used to start the listener
     */
    void startMessageLoop(String queueType, ActiveMQConnection conn) {
        try {
            conn.start();
            startListener(queueType, conn);
            log.info("Exiting listener thread for message queue {}: ", queueType);
        } catch (JMSException e) {
            if (!shouldStop && !conn.isTransportFailed()) {
                log.error("Error starting listener for queue {}. Aborting listener startup", queueType, e);
            }
        }
    }

    /**
     *
     * @param queueType name of the ActiveMQ queue to consume messages from
     * @param conn active ActiveMQ connection from which to create a session
     * @throws JMSException if a JMS error occurs
     */
    void startListener(String queueType, ActiveMQConnection conn) throws JMSException {
        try (Session sess = conn.createSession(false, Session.CLIENT_ACKNOWLEDGE);
                MessageConsumer consumer = sess.createConsumer(sess.createQueue(queueType));) {
            while (!shouldStop && !conn.isTransportFailed()) {
                lastLoopCircle = DateTools.now();
                waitForMessage(sess, consumer);
                if (Thread.interrupted()) {
                    log.info("Queue listener for queue {} interrupted: Resuming loop", queueType);
                    //The interrupted state should probably not simply be cleared here. 
                    //This was introduced to enable restarting the queue, but looks like it could lead to zombie threads
                    //We should test if restarting can be done while closing these threads
                }
            }
        }
    }

    /**
     *
     * @param sess JMS session used to recover on error or wait
     * @param consumer message consumer to poll for the next message
     */
    void waitForMessage(Session sess, MessageConsumer consumer) {
        try {
            Message message = consumer.receive(1000);
            if (message == null) {
                return;
            }
            ViewerMessage ticket = null;
            if (message instanceof TextMessage tm) {
                ticket = ViewerMessage.parseJSON(tm.getText());
            }
            if (message instanceof BytesMessage bm) {
                byte[] bytes = new byte[(int) bm.getBodyLength()];
                bm.readBytes(bytes);
                ticket = ViewerMessage.parseJSON(new String(bytes));
            }
            if (ticket != null) {
                handleTicket(sess, message, ticket);
            }
        } catch (JMSException | JsonProcessingException | JSONException e) {
            if (!shouldStop && (conn == null || !conn.isTransportFailed())) {
                // back off a little bit, maybe we have a problem with the connection or we are shutting down
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e1) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (!shouldStop && (conn == null || !conn.isTransportFailed())) {
                    log.error("Message listener {} has encountered an error. Attempting to resume listener", this, e);
                }
            }
        }
    }

    public boolean isShouldStop() {
        return this.shouldStop;
    }

    public LocalDateTime getLastLoopCircle() {
        return this.lastLoopCircle;
    }

    public void restartLoop() throws JMSException {
        close();
        this.thread = null;
        this.conn = null;
        this.shouldStop = false;
        this.register();
    }

    public String getQueueType() {
        return queueType;
    }

    /**
     *
     * @param sess JMS session used to acknowledge or recover the message
     * @param message raw JMS message to acknowledge or recover after processing
     * @param inTicket parsed viewer message containing the task to handle
     * @throws JMSException if a JMS error occurs
     */
    void handleTicket(final Session sess, Message message, final ViewerMessage inTicket) throws JMSException {
        log.debug("Handling ticket {}", inTicket);
        ViewerMessage ticket = inTicket;
        try {
            ViewerMessage retry = DataManager.getInstance().getDao().getViewerMessageByMessageID(message.getJMSMessageID());
            if (retry != null) {
                ticket = retry;
                ticket.setRetryCount(ticket.getRetryCount() + 1);
            }
        } catch (DAOException e) {
            log.error(e);
        }

        ticket.setMessageId(message.getJMSMessageID());

        try {
            MessageStatus result = messageBroker.handle(ticket);

            if (result != MessageStatus.ERROR && result != MessageStatus.WAIT) {
                //acknowledge message, it is done
                message.acknowledge();
            } else if (ticket.shouldRetry()) {
                //error or wait => put back to queue and retry by redeliveryPolicy
                sess.recover();
            } else {
                //error, but don't retry
                message.acknowledge();
            }
        } catch (JMSException | NullPointerException | IllegalArgumentException | JSONException t) {
            // During shutdown the connection/consumer is closed before the listener thread
            // exits, so acknowledge/recover will throw IllegalStateException (a JMSException
            // subclass). Suppress these expected errors to avoid noisy ERROR log entries.
            if (!shouldStop) {
                log.error("Error handling ticket {}: ", message.getJMSMessageID(), t);
                sess.recover();
            }
        } finally {
            MessageQueueManager.notifyMessageQueueStateUpdate();
        }
    }

    public void interruptTask() {

    }

    public void close() {
        this.shouldStop = true;
        log.info("Stopping MessageQueue listener {}...", this);
        if (this.conn != null) {
            try {
                this.conn.close();
            } catch (JMSException e) {
                // During shutdown the ActiveMQ transport may already be closed (EOFException /
                // TransportDisposedIOException) before the JMS client gets to send a close frame.
                // This is a known race condition and harmless — the connection is gone either way.
                if (this.conn.isTransportFailed()) {
                    log.debug("Connection for queue listener {} was already disposed at shutdown", queueType);
                } else {
                    log.warn("Error closing connection for queue listener {}", queueType, e);
                }
            }
        }
        if (this.thread != null) {
            this.thread.interrupt();
        }
        try {
            if (this.thread != null) {
                this.thread.join(5000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}
