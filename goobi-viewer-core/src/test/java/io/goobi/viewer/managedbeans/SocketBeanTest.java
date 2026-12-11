package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.Mockito;
import org.omnifaces.cdi.PushContext;

// close() shuts down the scheduler shared by all instances for good, so the test that calls it runs last
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SocketBeanTest {

    private static final String UPDATE = "update";
    private static final String TEST_MESSAGE = "Test Message";

    /**
     * @verifies forward update message via push context
     */
    @Test
    @Order(1)
    void send_shouldForwardUpdateMessageViaPushContext() {
        PushContext push = Mockito.spy(PushContext.class);
        SocketBean bean = new SocketBean(0, push);
        bean.send(TEST_MESSAGE);
        // The message is sent asynchronously by the shared scheduler thread, which may be delayed under load; wait for it instead of sleeping
        Mockito.verify(push, Mockito.timeout(5000).times(1)).send(UPDATE);
    }

    /**
     * Verifies that close() terminates the executor promptly even when a long idle period is configured.
     * With shutdownNow() the sleeping scheduled thread is interrupted immediately. With the old
     * service.close() / shutdown() approach the call would block until the next scheduled run.
     * @verifies terminate executor promptly
     */
    @Test
    @Order(2)
    void close_shouldTerminateExecutorPromptly() {
        PushContext push = Mockito.spy(PushContext.class);
        SocketBean bean = new SocketBean(30, push); // 30-second schedule

        long start = System.nanoTime();
        bean.close();
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(elapsedMs < 2000, "close() should return promptly, took " + elapsedMs + "ms");
    }

}
